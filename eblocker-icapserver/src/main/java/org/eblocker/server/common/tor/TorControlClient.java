package org.eblocker.server.common.tor;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedWriter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tor control-protocol client on the existing control port/cookie
 * authentication (control-spec 2.3).
 *
 * <p>Framing: multi-line replies ({@code 250-}/{@code 250 }), data replies
 * ({@code 250+key=} + data until a line containing only {@code .} followed by
 * the same-code final status line, e.g. {@code 250 OK}) and asynchronous
 * {@code 650} events (including {@code 650-}/{@code 650+}/{@code 650 OK}).
 * Code and terminator mismatches are rejected as {@code protocol_error}.
 * Requests on the shared request connection are fully serialised; a separate
 * persistent event connection subscribes to
 * {@code SETEVENTS STATUS_CLIENT NOTICE WARN ERR} and reconnects with bounded
 * backoff. Socket connect/read timeouts are enforced and a failed request is
 * retried once after reconnecting with a freshly read cookie.</p>
 *
 * <p>Neither the cookie, the AUTHENTICATE line, nor raw command payloads are
 * ever logged or put into error messages. Error keys are stable tokens.</p>
 */
@Singleton
public class TorControlClient {

    private static final Logger log = LoggerFactory.getLogger(TorControlClient.class);

    public static final String ERROR_CONTROL_UNAVAILABLE = "control_unavailable";
    public static final String ERROR_COOKIE_UNAVAILABLE = "cookie_unavailable";
    public static final String ERROR_AUTH_FAILED = "auth_failed";
    public static final String ERROR_TIMEOUT = "timeout";
    public static final String ERROR_EOF = "eof";
    public static final String ERROR_PROTOCOL = "protocol_error";
    public static final String ERROR_SETEVENTS_FAILED = "setevents_failed";

    public static final String EVENT_COMMAND = "SETEVENTS STATUS_CLIENT NOTICE WARN ERR";

    private static final int COOKIE_LENGTH_BYTES = 32;
    private static final int DEFAULT_CONNECT_TIMEOUT_MILLIS = 2000;
    private static final int DEFAULT_READ_TIMEOUT_MILLIS = 3000;
    private static final int DEFAULT_MAX_LINE_LENGTH = 64 * 1024;
    private static final int MAX_COMMAND_LENGTH = 2048;
    private static final int MAX_EVENT_LINES = 64;
    private static final int MAX_SKIPPED_EVENTS = 64;
    private static final int MAX_DATA_BLOCK_BYTES = 4 * 1024 * 1024;
    private static final ThreadLocal<Long> DEADLINE_NANOS = new ThreadLocal<>();
    private static final long DEFAULT_RECONNECT_DELAY_MILLIS = 1000L;
    private static final long MAX_RECONNECT_DELAY_MILLIS = 5000L;

    private static final Pattern PROGRESS_PATTERN = Pattern.compile("(?i)\\bPROGRESS=(\\d{1,3})\\b");
    private static final Pattern TAG_PATTERN = Pattern.compile("(?i)\\bTAG=([A-Za-z0-9_]+)");
    private static final Pattern SUMMARY_PATTERN = Pattern.compile("(?i)\\bSUMMARY=\"((?:[^\"\\\\]|\\\\.)*)\"");
    private static final Pattern WARNING_PATTERN = Pattern.compile("(?i)\\bWARNING=\"((?:[^\"\\\\]|\\\\.)*)\"");
    private static final Pattern FINGERPRINT_PATTERN = Pattern.compile("^[0-9A-Fa-f]{40}$|^[0-9A-Fa-f]{64}$");
    private static final Pattern CONF_KEY_PATTERN = Pattern.compile("^[A-Za-z0-9_]+$");
    private static final Pattern INFO_KEY_PATTERN = Pattern.compile("^[A-Za-z0-9_./-]+$");
    private static final Pattern CONF_VALUE_PATTERN = Pattern.compile("^[A-Za-z0-9_.:+-]{0,256}$");
    private static final Pattern SIGNAL_PATTERN = Pattern.compile("^[A-Za-z]{1,32}$");
    private static final Pattern CIRCUIT_ID_PATTERN = Pattern.compile("^[0-9]{1,20}$");
    private static final Set<String> EVENT_LEVELS = Set.of("DEBUG", "INFO", "NOTICE", "WARN", "ERR");

    private final String host;
    private final int port;
    private final String cookiePath;
    private final Clock clock;
    private final int connectTimeoutMillis;
    private final int readTimeoutMillis;
    private final int maxLineLength;
    private final long reconnectDelayMillis;

    private final Object requestLock = new Object();
    private final Object eventLock = new Object();
    private final AtomicBoolean stopped = new AtomicBoolean(false);

    private Connection requestConnection;
    private Connection eventConnection;
    private Thread eventThread;
    private volatile boolean eventMonitorStarted;
    private volatile Consumer<TorDisturbanceEvent> eventConsumer;

    private volatile boolean requestConnected;
    private volatile boolean eventConnected;
    private volatile Instant lastAttemptAt;
    private volatile Instant lastConnectedAt;
    private volatile Instant eventLastConnectedAt;
    private volatile String lastError;
    private volatile Instant lastErrorAt;
    private volatile Instant lastReconnectFailureAt;
    private volatile String lastReconnectFailureReason;

    @Inject
    public TorControlClient(@Named("tor.telnet.control.port") int torControlPort,
                            @Named("tor.control.cookie.path") String cookiePath,
                            Clock clock) {
        this("localhost", torControlPort, cookiePath, clock,
                DEFAULT_CONNECT_TIMEOUT_MILLIS, DEFAULT_READ_TIMEOUT_MILLIS,
                DEFAULT_MAX_LINE_LENGTH, DEFAULT_RECONNECT_DELAY_MILLIS);
    }

    public TorControlClient(String host,
                            int port,
                            String cookiePath,
                            Clock clock,
                            int connectTimeoutMillis,
                            int readTimeoutMillis,
                            int maxLineLength,
                            long reconnectDelayMillis) {
        this.host = host != null && !host.trim().isEmpty() ? host.trim() : "localhost";
        this.port = port;
        this.cookiePath = cookiePath;
        this.clock = clock;
        this.connectTimeoutMillis = Math.max(100, connectTimeoutMillis);
        this.readTimeoutMillis = Math.max(100, readTimeoutMillis);
        this.maxLineLength = Math.max(1024, maxLineLength);
        this.reconnectDelayMillis = Math.max(10L, reconnectDelayMillis);
    }

    /**
     * Runs an action with a hard monotonic control-command deadline. Nested
     * {@link #execute(String)} calls on this thread cap each connect/auth/read
     * stage and retry to the remaining budget (non-extendable total).
     */
    public static <T> T withDeadlineNanos(long deadlineNanos, java.util.function.Supplier<T> action) {
        Long previous = DEADLINE_NANOS.get();
        DEADLINE_NANOS.set(deadlineNanos);
        try {
            return action.get();
        } finally {
            if (previous == null) {
                DEADLINE_NANOS.remove();
            } else {
                DEADLINE_NANOS.set(previous);
            }
        }
    }

    /**
     * Runs an action without the probe deadline. Kept for callers that need
     * to clear the thread-local deadline explicitly; the strict-abort restore
     * uses its own bounded restore deadline via {@link #withDeadlineNanos}.
     */
    public static void runWithoutDeadline(Runnable action) {
        Long previous = DEADLINE_NANOS.get();
        DEADLINE_NANOS.remove();
        try {
            action.run();
        } finally {
            if (previous != null) {
                DEADLINE_NANOS.set(previous);
            }
        }
    }

    private static long remainingDeadlineMillis() {
        Long deadline = DEADLINE_NANOS.get();
        if (deadline == null) {
            return -1L;
        }
        long remainingNanos = deadline - System.nanoTime();
        return remainingNanos <= 0 ? 0L : Math.max(1L, java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(remainingNanos));
    }

    /**
     * Executes a single command on the shared request connection. The command
     * is sent synchronised and a transport failure is retried once after
     * reconnecting. A server error reply (5xx) is returned as-is.
     */
    public TorControlReply execute(String command) {
        validateCommand(command);
        synchronized (requestLock) {
            long remaining = remainingDeadlineMillis();
            if (remaining == 0L) {
                Instant now = clock.instant();
                lastError = ERROR_TIMEOUT;
                lastErrorAt = now;
                recordReconnectFailure(ERROR_TIMEOUT, now);
                return TorControlReply.failure(ERROR_TIMEOUT);
            }
            TorControlReply reply = remaining > 0L
                    ? tryExecuteLocked(command, remaining)
                    : tryExecuteLocked(command, null);
            if (reply.getCode() != TorControlReply.TRANSPORT_FAILURE) {
                return reply;
            }
            long retryRemaining = remainingDeadlineMillis();
            if (retryRemaining == 0L) {
                return TorControlReply.failure(ERROR_TIMEOUT);
            }
            closeRequestConnectionLocked();
            return retryRemaining > 0L
                    ? tryExecuteLocked(command, retryRemaining)
                    : tryExecuteLocked(command, null);
        }
    }

    private TorControlReply tryExecuteLocked(String command, Long budgetMillis) {
        Instant now = clock.instant();
        lastAttemptAt = now;
        try {
            if (requestConnection == null || !requestConnection.isUsable()) {
                long stage = stageBudgetMillis(budgetMillis);
                if (stage == 0L) {
                    throw new TorControlException(ERROR_TIMEOUT);
                }
                closeRequestConnectionLocked();
                requestConnection = openAuthenticatedConnection(stage > 0L ? stage : null);
                requestConnected = true;
                lastConnectedAt = now;
                lastError = null;
            }
            long stage = stageBudgetMillis(budgetMillis);
            if (stage == 0L) {
                throw new TorControlException(ERROR_TIMEOUT);
            }
            int readTimeout = readTimeoutMillis;
            if (stage > 0L) {
                readTimeout = (int) Math.max(1L, Math.min((long) readTimeoutMillis, stage));
            }
            TorControlReply reply = requestConnection.request(command, readTimeout);
            requestConnected = true;
            lastError = null;
            return reply;
        } catch (IOException | RuntimeException e) {
            String reason = errorKey(e);
            requestConnected = false;
            lastError = reason;
            lastErrorAt = now;
            recordReconnectFailure(reason, now);
            closeRequestConnectionLocked();
            return TorControlReply.failure(reason);
        }
    }

    private long stageBudgetMillis(Long budgetMillis) {
        long remaining = remainingDeadlineMillis();
        if (remaining == 0L) {
            return 0L;
        }
        if (budgetMillis == null) {
            return remaining;
        }
        if (remaining > 0L) {
            return Math.min(budgetMillis, remaining);
        }
        return budgetMillis;
    }

    private Connection openAuthenticatedConnection(Long budgetMillis) throws IOException {
        long connectStage = stageBudgetMillis(budgetMillis);
        if (connectStage == 0L) {
            throw new TorControlException(ERROR_TIMEOUT);
        }
        int connectBudget = connectTimeoutMillis;
        if (connectStage > 0L) {
            connectBudget = (int) Math.max(1L, Math.min((long) connectTimeoutMillis, connectStage));
        }
        byte[] cookie = readCookie();
        Connection connection = new Connection(host, port, connectBudget, readTimeoutMillis, maxLineLength);
        try {
            connection.connect();
            long authStage = stageBudgetMillis(budgetMillis);
            if (authStage == 0L) {
                throw new TorControlException(ERROR_TIMEOUT);
            }
            int readBudget = readTimeoutMillis;
            if (authStage > 0L) {
                readBudget = (int) Math.max(1L, Math.min((long) readTimeoutMillis, authStage));
            }
            TorControlReply authReply = connection.authenticate(cookie, readBudget);
            if (authReply.getCode() != 250) {
                throw new TorControlException(ERROR_AUTH_FAILED);
            }
            return connection;
        } catch (IOException | RuntimeException e) {
            connection.closeQuietly();
            throw e;
        } finally {
            java.util.Arrays.fill(cookie, (byte) 0);
        }
    }

    private byte[] readCookie() throws TorControlException {
        if (cookiePath == null || cookiePath.trim().isEmpty()) {
            throw new TorControlException(ERROR_COOKIE_UNAVAILABLE);
        }
        try {
            Path path = Paths.get(cookiePath);
            byte[] cookie = Files.readAllBytes(path);
            if (cookie.length != COOKIE_LENGTH_BYTES) {
                java.util.Arrays.fill(cookie, (byte) 0);
                throw new TorControlException(ERROR_COOKIE_UNAVAILABLE);
            }
            return cookie;
        } catch (TorControlException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new TorControlException(ERROR_COOKIE_UNAVAILABLE);
        }
    }

    private void closeRequestConnectionLocked() {
        if (requestConnection != null) {
            requestConnection.closeQuietly();
            requestConnection = null;
        }
        requestConnected = false;
    }

    public TorControlConnectionState getConnectionState() {
        return new TorControlConnectionState(
                requestConnected,
                eventConnected,
                lastAttemptAt,
                lastConnectedAt,
                eventLastConnectedAt,
                lastError,
                lastErrorAt,
                lastReconnectFailureAt,
                lastReconnectFailureReason);
    }

    public boolean isEventMonitorStarted() {
        return eventMonitorStarted;
    }

    /**
     * Starts the persistent SETEVENTS connection. Received 650 events are
     * passed to the consumer; reconnect failures update the connection state.
     */
    public void startEventMonitor(Consumer<TorDisturbanceEvent> consumer) {
        if (consumer == null) {
            throw new IllegalArgumentException("Event consumer must not be null");
        }
        synchronized (eventLock) {
            this.eventConsumer = consumer;
            if (eventMonitorStarted || stopped.get()) {
                return;
            }
            eventMonitorStarted = true;
            Thread thread = new Thread(this::eventLoop, "tor-control-events");
            thread.setDaemon(true);
            eventThread = thread;
            thread.start();
        }
    }

    private void eventLoop() {
        long backoff = reconnectDelayMillis;
        while (!stopped.get()) {
            Connection connection = null;
            try {
                Instant now = clock.instant();
                lastAttemptAt = now;
                byte[] cookie = readCookie();
                connection = new Connection(host, port, connectTimeoutMillis,
                        readTimeoutMillis, maxLineLength);
                try {
                    connection.connect();
                    TorControlReply authReply = connection.authenticate(cookie, readTimeoutMillis);
                    if (authReply.getCode() != 250) {
                        throw new TorControlException(ERROR_AUTH_FAILED);
                    }
                } finally {
                    java.util.Arrays.fill(cookie, (byte) 0);
                }
                TorControlReply setEvents = connection.request(EVENT_COMMAND, readTimeoutMillis);
                if (!setEvents.isOk()) {
                    throw new TorControlException(ERROR_SETEVENTS_FAILED);
                }
                synchronized (eventLock) {
                    eventConnection = connection;
                }
                eventConnected = true;
                eventLastConnectedAt = clock.instant();
                lastConnectedAt = eventLastConnectedAt;
                lastError = null;
                backoff = reconnectDelayMillis;
                connection.setReadTimeout(0);
                readEventStream(connection);
                if (!stopped.get()) {
                    throw new TorControlException(ERROR_EOF);
                }
            } catch (Exception e) {
                String reason = errorKey(e);
                Instant now = clock.instant();
                eventConnected = false;
                lastError = reason;
                lastErrorAt = now;
                recordReconnectFailure(reason, now);
                if (connection != null) {
                    connection.closeQuietly();
                }
                synchronized (eventLock) {
                    if (eventConnection == connection) {
                        eventConnection = null;
                    }
                }
                if (stopped.get()) {
                    break;
                }
                try {
                    Thread.sleep(backoff);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
                backoff = Math.min(backoff * 2L, MAX_RECONNECT_DELAY_MILLIS);
            }
        }
    }

    private void readEventStream(Connection connection) throws IOException {
        while (!stopped.get()) {
            String raw = connection.readLine();
            if (raw == null) {
                throw new TorControlException(ERROR_EOF);
            }
            ParsedLine line = parseLine(raw);
            if (line.code != 650) {
                throw new TorControlException(ERROR_PROTOCOL);
            }
            List<String> content = readContinuation(connection, line);
            dispatchEvent(content);
        }
    }

    private List<String> readContinuation(Connection connection, ParsedLine first) throws IOException {
        List<String> content = new ArrayList<>();
        if (first.separator == ' ') {
            content.add(first.rest);
            return content;
        }
        if (first.separator == '+') {
            content.add(first.rest);
            content.addAll(readDataBlock(connection));
            consumeTrailingStatusLine(connection, first.code);
            return content;
        }
        content.add(first.rest);
        ParsedLine current = first;
        int guard = 0;
        while (current.separator == '-') {
            if (guard++ >= MAX_EVENT_LINES) {
                throw new TorControlException(ERROR_PROTOCOL);
            }
            String raw = connection.readLine();
            if (raw == null) {
                throw new TorControlException(ERROR_EOF);
            }
            ParsedLine next = parseLine(raw);
            if (next.code != first.code) {
                throw new TorControlException(ERROR_PROTOCOL);
            }
            if (next.separator == '+') {
                content.add(next.rest);
                content.addAll(readDataBlock(connection));
                consumeTrailingStatusLine(connection, first.code);
                return content;
            }
            content.add(next.rest);
            if (next.separator == ' ') {
                return content;
            }
            current = next;
        }
        throw new TorControlException(ERROR_PROTOCOL);
    }

    private void dispatchEvent(List<String> content) {
        if (content == null || content.isEmpty()) {
            return;
        }
        String joined = String.join(" ", content).trim();
        if (joined.isEmpty() || "OK".equalsIgnoreCase(joined)) {
            return;
        }
        TorDisturbanceEvent event = toDisturbanceEvent(joined);
        Consumer<TorDisturbanceEvent> consumer = eventConsumer;
        if (consumer != null) {
            try {
                consumer.accept(event);
            } catch (RuntimeException e) {
                log.debug("Tor event consumer failed: {}", e.getClass().getSimpleName());
            }
        }
    }

    private TorDisturbanceEvent toDisturbanceEvent(String content) {
        String sanitized = sanitizeMessage(content);
        String level = null;
        String eventName = null;
        String[] tokens = sanitized.split("\\s+");
        for (int i = 0; i < tokens.length; i++) {
            String upper = tokens[i].toUpperCase(Locale.ROOT);
            if (EVENT_LEVELS.contains(upper)) {
                level = upper;
                if (i + 1 < tokens.length) {
                    eventName = tokens[i + 1].toUpperCase(Locale.ROOT);
                }
                break;
            }
        }
        if (eventName == null) {
            for (String token : tokens) {
                if (!"STATUS_CLIENT".equalsIgnoreCase(token) && !EVENT_LEVELS.contains(token.toUpperCase(Locale.ROOT))) {
                    eventName = token.toUpperCase(Locale.ROOT);
                    break;
                }
            }
        }
        if (eventName != null) {
            eventName = eventName.replaceAll("[^A-Z0-9_]", "_");
            if (eventName.length() > 64) {
                eventName = eventName.substring(0, 64);
            }
        }
        return new TorDisturbanceEvent(clock.instant(), level != null ? level : "NOTICE",
                eventName, sanitized, null);
    }

    public static String sanitizeMessage(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(Math.min(value.length(), TorDisturbanceEvent.MAX_MESSAGE_LENGTH));
        boolean lastSpace = false;
        for (int i = 0; i < value.length() && sb.length() < TorDisturbanceEvent.MAX_MESSAGE_LENGTH; i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c == 0x7f) {
                c = ' ';
            }
            if (c == ' ' || c == '\t') {
                if (lastSpace) {
                    continue;
                }
                lastSpace = true;
            } else {
                lastSpace = false;
            }
            sb.append(c);
        }
        return sb.toString().trim();
    }

    private void recordReconnectFailure(String reason, Instant at) {
        lastReconnectFailureAt = at;
        lastReconnectFailureReason = reason;
    }

    public void shutdown() {
        stopped.set(true);
        synchronized (requestLock) {
            closeRequestConnectionLocked();
        }
        synchronized (eventLock) {
            if (eventConnection != null) {
                eventConnection.closeQuietly();
                eventConnection = null;
            }
            eventConnected = false;
            eventMonitorStarted = false;
            if (eventThread != null) {
                eventThread.interrupt();
                eventThread = null;
            }
        }
    }

    // ------------------------------------------------------------------
    // Typed commands
    // ------------------------------------------------------------------

    public Optional<TorBootstrapPhase> getBootstrapPhase() {
        TorControlReply reply = execute("GETINFO status/bootstrap-phase");
        if (!reply.isOk()) {
            return Optional.empty();
        }
        String raw = reply.getValue("status/bootstrap-phase");
        if (raw == null || raw.trim().isEmpty()) {
            return Optional.empty();
        }
        return parseBootstrapPhase(raw.trim());
    }

    public static Optional<TorBootstrapPhase> parseBootstrapPhase(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return Optional.empty();
        }
        String value = raw.trim();
        Integer percentage = null;
        Matcher progress = PROGRESS_PATTERN.matcher(value);
        if (progress.find()) {
            try {
                int parsed = Integer.parseInt(progress.group(1));
                percentage = Math.max(0, Math.min(100, parsed));
            } catch (NumberFormatException ignored) {
                percentage = null;
            }
        }
        String tag = null;
        Matcher tagMatcher = TAG_PATTERN.matcher(value);
        if (tagMatcher.find()) {
            tag = tagMatcher.group(1).toLowerCase(Locale.ROOT);
        }
        String summary = matchQuoted(SUMMARY_PATTERN, value);
        String warning = matchQuoted(WARNING_PATTERN, value);
        if (tag == null && percentage == null && summary == null) {
            return Optional.empty();
        }
        return Optional.of(new TorBootstrapPhase(sanitizeMessage(value), tag, percentage, summary, warning));
    }

    private static String matchQuoted(Pattern pattern, String value) {
        Matcher matcher = pattern.matcher(value);
        if (!matcher.find()) {
            return null;
        }
        String matched = matcher.group(1);
        if (matched == null) {
            return null;
        }
        return sanitizeMessage(matched.replace("\\\"", "\"").replace("\\\\", "\\"));
    }

    public Optional<Boolean> isCircuitEstablished() {
        Optional<String> value = getInfoValue("status/circuit-established");
        if (value.isEmpty()) {
            return Optional.empty();
        }
        String trimmed = value.get().trim();
        if ("1".equals(trimmed)) {
            return Optional.of(Boolean.TRUE);
        }
        if ("0".equals(trimmed)) {
            return Optional.of(Boolean.FALSE);
        }
        return Optional.empty();
    }

    private Optional<String> getInfoValue(String key) {
        TorControlReply reply = execute("GETINFO " + key);
        if (!reply.isOk()) {
            return Optional.empty();
        }
        String value = reply.getValue(key);
        if (value != null) {
            return Optional.of(value);
        }
        for (String line : reply.getLines()) {
            if (line == null) {
                continue;
            }
            int equals = line.indexOf('=');
            if (equals > 0 && line.substring(0, equals).equalsIgnoreCase(key)) {
                return Optional.of(line.substring(equals + 1));
            }
        }
        return Optional.empty();
    }

    public List<TorCircuitInfo> getCircuits() {
        TorControlReply reply = execute("GETINFO circuit-status");
        if (!reply.isOk()) {
            return List.of();
        }
        String data = reply.getValue("circuit-status");
        List<String> lines = data != null ? splitLines(data) : reply.getLines();
        return parseCircuits(lines);
    }

    static List<TorCircuitInfo> parseCircuits(List<String> lines) {
        List<TorCircuitInfo> circuits = new ArrayList<>();
        if (lines == null) {
            return circuits;
        }
        for (String raw : lines) {
            if (raw == null) {
                continue;
            }
            String line = raw.trim();
            if (line.isEmpty() || "OK".equalsIgnoreCase(line)) {
                continue;
            }
            String[] tokens = line.split("\\s+");
            if (tokens.length < 2) {
                continue;
            }
            String id = tokens[0];
            String status = tokens[1];
            String path = null;
            String exitFingerprint = null;
            String exitNickname = null;
            String purpose = null;
            if (tokens.length >= 3 && (tokens[2].startsWith("$") || tokens[2].contains("$"))) {
                path = tokens[2];
                String[] hops = path.split(",");
                if (hops.length > 0) {
                    String exit = hops[hops.length - 1];
                    int dollar = exit.indexOf('$');
                    if (dollar >= 0) {
                        String rest = exit.substring(dollar + 1);
                        int marker = indexOfAny(rest, '~', '=', '@');
                        String fp = marker >= 0 ? rest.substring(0, marker) : rest;
                        String nick = marker >= 0 && rest.charAt(marker) == '~'
                                ? rest.substring(marker + 1) : null;
                        if (FINGERPRINT_PATTERN.matcher(fp).matches()) {
                            exitFingerprint = fp.toUpperCase(Locale.ROOT);
                            exitNickname = sanitizeToken(nick);
                        }
                    }
                }
            }
            for (String token : tokens) {
                if (token.toUpperCase(Locale.ROOT).startsWith("PURPOSE=")) {
                    purpose = sanitizeToken(token.substring(token.indexOf('=') + 1));
                }
            }
            // Real Tor always emits PURPOSE=<PURPOSE> as a key=value token.
            circuits.add(new TorCircuitInfo(sanitizeToken(id), sanitizeToken(status), sanitizeToken(path),
                    exitFingerprint, exitNickname, purpose));
        }
        return circuits;
    }

    private static int indexOfAny(String value, char... chars) {
        int result = -1;
        for (char c : chars) {
            int idx = value.indexOf(c);
            if (idx >= 0 && (result < 0 || idx < result)) {
                result = idx;
            }
        }
        return result;
    }

    public List<TorStreamInfo> getStreams() {
        TorControlReply reply = execute("GETINFO stream-status");
        if (!reply.isOk()) {
            return List.of();
        }
        String data = reply.getValue("stream-status");
        List<String> lines = data != null ? splitLines(data) : reply.getLines();
        return parseStreams(lines);
    }

    static List<TorStreamInfo> parseStreams(List<String> lines) {
        List<TorStreamInfo> streams = new ArrayList<>();
        if (lines == null) {
            return streams;
        }
        for (String raw : lines) {
            if (raw == null) {
                continue;
            }
            String line = raw.trim();
            if (line.isEmpty() || "OK".equalsIgnoreCase(line)) {
                continue;
            }
            String[] tokens = line.split("\\s+");
            if (tokens.length < 4) {
                continue;
            }
            String purpose = null;
            for (String token : tokens) {
                if (token.toUpperCase(Locale.ROOT).startsWith("PURPOSE=")) {
                    purpose = sanitizeToken(token.substring(token.indexOf('=') + 1));
                }
            }
            streams.add(new TorStreamInfo(sanitizeToken(tokens[0]), sanitizeToken(tokens[1]),
                    sanitizeToken(tokens[2]), sanitizeToken(tokens[3]), purpose));
        }
        return streams;
    }

    private static List<String> splitLines(String data) {
        List<String> lines = new ArrayList<>();
        for (String line : data.split("\\r?\\n")) {
            if (!line.trim().isEmpty()) {
                lines.add(line);
            }
        }
        return lines;
    }

    public Optional<Long> getTrafficRead() {
        return parseNonNegativeLong(getInfoValue("traffic/read"));
    }

    public Optional<Long> getTrafficWritten() {
        return parseNonNegativeLong(getInfoValue("traffic/written"));
    }

    private static Optional<Long> parseNonNegativeLong(Optional<String> value) {
        if (value == null || value.isEmpty()) {
            return Optional.empty();
        }
        try {
            long parsed = Long.parseLong(value.get().trim());
            return parsed >= 0 ? Optional.of(parsed) : Optional.empty();
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /**
     * Reads one or more configuration keys with {@code GETCONF}. Values are
     * returned keyed by the requested key in canonical case-insensitive form;
     * a bare key without '=' means the option is unset ("") in Tor.
     */
    public ConfResult getConf(String key) {
        if (key == null || !CONF_KEY_PATTERN.matcher(key).matches()) {
            throw new IllegalArgumentException("Invalid Tor config key");
        }
        TorControlReply reply = execute("GETCONF " + key);
        if (!reply.isOk()) {
            return new ConfResult(false, false, null);
        }
        for (Map.Entry<String, String> entry : reply.getValues().entrySet()) {
            if (entry.getKey().equalsIgnoreCase(key)) {
                return new ConfResult(true, true, entry.getValue());
            }
        }
        for (String line : reply.getLines()) {
            if (line.equalsIgnoreCase(key)) {
                return new ConfResult(true, true, "");
            }
            int equals = line.indexOf('=');
            if (equals > 0 && line.substring(0, equals).equalsIgnoreCase(key)) {
                return new ConfResult(true, true, line.substring(equals + 1));
            }
        }
        return new ConfResult(true, false, null);
    }

    public Map<String, String> getConf(String... keys) {
        Map<String, String> result = new LinkedHashMap<>();
        if (keys == null) {
            return result;
        }
        for (String key : keys) {
            if (key == null || !CONF_KEY_PATTERN.matcher(key).matches()) {
                throw new IllegalArgumentException("Invalid Tor config key");
            }
        }
        if (keys.length == 0) {
            return result;
        }
        TorControlReply reply = execute("GETCONF " + String.join(" ", keys));
        if (!reply.isOk()) {
            return result;
        }
        for (String key : keys) {
            result.put(key, replyConfValue(reply, key));
        }
        return result;
    }

    private static String replyConfValue(TorControlReply reply, String key) {
        for (Map.Entry<String, String> entry : reply.getValues().entrySet()) {
            if (entry.getKey().equalsIgnoreCase(key)) {
                return entry.getValue();
            }
        }
        for (String line : reply.getLines()) {
            if (line.equalsIgnoreCase(key)) {
                return "";
            }
            int equals = line.indexOf('=');
            if (equals > 0 && line.substring(0, equals).equalsIgnoreCase(key)) {
                return line.substring(equals + 1);
            }
        }
        return null;
    }

    public boolean setConfValue(String key, String value) {
        if (key == null || !CONF_KEY_PATTERN.matcher(key).matches()) {
            throw new IllegalArgumentException("Invalid Tor config key");
        }
        if (value == null || !CONF_VALUE_PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid Tor config value");
        }
        TorControlReply reply = execute("SETCONF " + key + "=" + value);
        return reply.isOk();
    }

    public boolean resetConf(String... keys) {
        if (keys == null || keys.length == 0) {
            return false;
        }
        for (String key : keys) {
            if (key == null || !CONF_KEY_PATTERN.matcher(key).matches()) {
                throw new IllegalArgumentException("Invalid Tor config key");
            }
        }
        TorControlReply reply = execute("RESETCONF " + String.join(" ", keys));
        return reply.isOk();
    }

    public boolean signal(String signal) {
        if (signal == null || !SIGNAL_PATTERN.matcher(signal).matches()) {
            throw new IllegalArgumentException("Invalid Tor signal");
        }
        TorControlReply reply = execute("SIGNAL " + signal);
        return reply.isOk();
    }

    public boolean closeCircuit(String circuitId) {
        if (circuitId == null || !CIRCUIT_ID_PATTERN.matcher(circuitId).matches()) {
            throw new IllegalArgumentException("Invalid Tor circuit id");
        }
        TorControlReply reply = execute("CLOSECIRCUIT " + circuitId);
        return reply.isOk();
    }

    public Optional<TorRelayInfo> getRelayInfo(String fingerprint) {
        if (fingerprint == null || !FINGERPRINT_PATTERN.matcher(fingerprint.trim()).matches()) {
            return Optional.empty();
        }
        String normalized = fingerprint.trim().toUpperCase(Locale.ROOT);
        TorControlReply reply = execute("GETINFO ns/id/" + normalized);
        if (!reply.isOk()) {
            return Optional.empty();
        }
        String nickname = null;
        String fp = null;
        String address = null;
        String valueNick = reply.getValue("nickname");
        if (valueNick != null) {
            nickname = sanitizeToken(valueNick);
        }
        String valueFp = reply.getValue("fingerprint");
        if (valueFp != null && FINGERPRINT_PATTERN.matcher(valueFp).matches()) {
            fp = valueFp.toUpperCase(Locale.ROOT);
        }
        String valueAddress = reply.getValue("address");
        if (valueAddress != null) {
            address = sanitizeToken(valueAddress);
        }
        for (String line : reply.getLines()) {
            String trimmed = line == null ? "" : line.trim();
            if (trimmed.startsWith("r ") || trimmed.startsWith("r\t")) {
                String[] tokens = trimmed.split("\\s+");
                if (tokens.length >= 2 && nickname == null) {
                    nickname = sanitizeToken(tokens[1]);
                }
                if (address == null) {
                    address = extractRelayAddress(tokens);
                }
            } else if (trimmed.startsWith("a ")) {
                // IPv6 OR address; not needed for country lookup (IPv4 r-line IP is used).
            }
        }
        if (fp == null) {
            fp = normalized;
        }
        if (nickname == null && address == null) {
            return Optional.empty();
        }
        return Optional.of(new TorRelayInfo(nickname, fp, address));
    }

    /**
     * Real dir-spec v3 router-status line:
     * {@code r <nickname> <identity> <digest> <YYYY-MM-DD> <HH:MM:SS> <IP> <ORPort> <DirPort>}.
     * Token 6 is the IPv4 address; older/short variants may omit the digest,
     * so fall back to the first valid IP literal while never treating the
     * date/time or digest as an address.
     */
    static String extractRelayAddress(String[] tokens) {
        if (tokens == null) {
            return null;
        }
        if (tokens.length > 6 && isIpLiteral(tokens[6])) {
            return sanitizeToken(tokens[6]);
        }
        for (int i = 2; i < tokens.length; i++) {
            if (isIpLiteral(tokens[i])) {
                return sanitizeToken(tokens[i]);
            }
        }
        return null;
    }

    private static boolean isIpLiteral(String value) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        if (value.indexOf('.') >= 0) {
            return TorGeoIpDatabase.parseIpv4(value) != null;
        }
        if (value.indexOf(':') >= 0) {
            return TorGeoIpDatabase.parseIpv6(value) != null;
        }
        return false;
    }

    private static String sanitizeToken(String value) {
        return DeviceToken.sanitize(value);
    }

    private static String errorKey(Throwable e) {
        if (e instanceof TorControlException) {
            String key = ((TorControlException) e).getErrorKey();
            return key != null ? key : ERROR_CONTROL_UNAVAILABLE;
        }
        if (e instanceof SocketTimeoutException) {
            return ERROR_TIMEOUT;
        }
        if (e instanceof IOException) {
            String message = e.getMessage();
            if (message != null && message.toLowerCase(Locale.ROOT).contains("timed out")) {
                return ERROR_TIMEOUT;
            }
            return ERROR_CONTROL_UNAVAILABLE;
        }
        return ERROR_CONTROL_UNAVAILABLE;
    }

    private void validateCommand(String command) {
        if (command == null) {
            throw new IllegalArgumentException("Tor control command must not be null");
        }
        String trimmed = command.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_COMMAND_LENGTH
                || trimmed.indexOf('\r') >= 0 || trimmed.indexOf('\n') >= 0) {
            throw new IllegalArgumentException("Invalid Tor control command");
        }
    }

    private ParsedLine parseLine(String raw) throws TorControlException {
        if (raw == null) {
            throw new TorControlException(ERROR_EOF);
        }
        if (raw.length() > maxLineLength) {
            throw new TorControlException(ERROR_PROTOCOL);
        }
        if (raw.length() < 4) {
            throw new TorControlException(ERROR_PROTOCOL);
        }
        int c0 = raw.charAt(0) - '0';
        int c1 = raw.charAt(1) - '0';
        int c2 = raw.charAt(2) - '0';
        if (c0 < 0 || c0 > 9 || c1 < 0 || c1 > 9 || c2 < 0 || c2 > 9) {
            throw new TorControlException(ERROR_PROTOCOL);
        }
        char separator = raw.charAt(3);
        if (separator != ' ' && separator != '-' && separator != '+') {
            throw new TorControlException(ERROR_PROTOCOL);
        }
        int code = c0 * 100 + c1 * 10 + c2;
        return new ParsedLine(code, separator, raw.substring(4));
    }

    private void consumeTrailingStatusLine(Connection connection, int expectedCode) throws IOException {
        int skippedEvents = 0;
        while (true) {
            String raw = connection.readLine();
            if (raw == null) {
                throw new TorControlException(ERROR_EOF);
            }
            ParsedLine line = parseLine(raw);
            if (line.code == 650 && expectedCode != 650) {
                if (++skippedEvents > MAX_SKIPPED_EVENTS) {
                    throw new TorControlException(ERROR_PROTOCOL);
                }
                readContinuation(connection, line);
                continue;
            }
            if (line.code != expectedCode || line.separator != ' ') {
                throw new TorControlException(ERROR_PROTOCOL);
            }
            return;
        }
    }

    private List<String> readDataBlock(Connection connection) throws IOException {
        List<String> data = new ArrayList<>();
        int guard = 0;
        long totalBytes = 0L;
        while (true) {
            String line = connection.readLine();
            if (line == null) {
                throw new TorControlException(ERROR_EOF);
            }
            if (".".equals(line)) {
                return data;
            }
            if (guard++ > 10000) {
                throw new TorControlException(ERROR_PROTOCOL);
            }
            totalBytes += line.length() + 1L;
            if (totalBytes > MAX_DATA_BLOCK_BYTES) {
                throw new TorControlException(ERROR_PROTOCOL);
            }
            // Unescape a leading dot per control-spec CmdData.
            if (line.startsWith("..")) {
                line = line.substring(1);
            }
            data.add(line);
        }
    }

    /**
     * Bounded byte-oriented line reader: enforces the maximum line length
     * while reading (before materializing the line) so a misbehaving control
     * server cannot force unbounded allocation.
     */
    private static final class LineReader {
        private final InputStream in;
        private final int maxLineBytes;
        private final byte[] buffer = new byte[8192];
        private int position;
        private int limit;

        private LineReader(InputStream in, int maxLineBytes) {
            this.in = in;
            this.maxLineBytes = Math.max(1, maxLineBytes);
        }

        private String readLine() throws IOException {
            ByteArrayOutputStream line = new ByteArrayOutputStream(128);
            int count = 0;
            while (true) {
                int b = readByte();
                if (b == -1) {
                    if (count == 0) {
                        return null;
                    }
                    break;
                }
                if (b == '\n') {
                    break;
                }
                if (b != '\r') {
                    if (count >= maxLineBytes) {
                        throw new TorControlException(ERROR_PROTOCOL);
                    }
                    line.write(b);
                    count++;
                }
            }
            byte[] bytes = line.toByteArray();
            return new String(bytes, StandardCharsets.UTF_8);
        }

        private void close() throws IOException {
            in.close();
        }

        private int readByte() throws IOException {
            if (position >= limit) {
                limit = in.read(buffer);
                position = 0;
                if (limit <= 0) {
                    return -1;
                }
            }
            return buffer[position++] & 0xff;
        }
    }

    private static final class ParsedLine {
        private final int code;
        private final char separator;
        private final String rest;

        private ParsedLine(int code, char separator, String rest) {
            this.code = code;
            this.separator = separator;
            this.rest = rest;
        }
    }

    public static final class ConfResult {
        private final boolean success;
        private final boolean present;
        private final String value;

        public ConfResult(boolean success, boolean present, String value) {
            this.success = success;
            this.present = present;
            this.value = value;
        }

        public boolean isSuccess() {
            return success;
        }

        public boolean isPresent() {
            return present;
        }

        public String getValue() {
            return value;
        }
    }

    /**
     * One authenticated control-port connection. All request calls must be
     * serialised by the owner (or happen on the dedicated event thread).
     */
    private final class Connection {
        private final String connectionHost;
        private final int connectionPort;
        private final int connectTimeout;
        private final int readTimeout;
        private Socket socket;
        private LineReader reader;
        private BufferedWriter writer;

        private Connection(String host, int port, int connectTimeout, int readTimeout, int maxLineLength) {
            this.connectionHost = host;
            this.connectionPort = port;
            this.connectTimeout = connectTimeout;
            this.readTimeout = readTimeout;
        }

        private void connect() throws IOException {
            Socket s = new Socket();
            try {
                s.connect(new InetSocketAddress(connectionHost, connectionPort), connectTimeout);
                s.setSoTimeout(readTimeout);
                s.setKeepAlive(true);
                s.setTcpNoDelay(true);
                socket = s;
                reader = new LineReader(s.getInputStream(), maxLineLength);
                writer = new BufferedWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8));
            } catch (IOException e) {
                try {
                    s.close();
                } catch (IOException ignored) {
                }
                throw e;
            }
        }

        private void setReadTimeout(int timeoutMillis) throws IOException {
            if (socket != null) {
                socket.setSoTimeout(timeoutMillis);
            }
        }

        private boolean isUsable() {
            return socket != null && socket.isConnected() && !socket.isClosed()
                    && reader != null && writer != null;
        }

        private TorControlReply authenticate(byte[] cookie, int timeoutMillis) throws IOException {
            String hex = java.util.HexFormat.of().formatHex(cookie);
            String command = "AUTHENTICATE " + hex;
            return requestRaw(command, "AUTHENTICATE <redacted>", timeoutMillis);
        }

        private TorControlReply request(String command, int timeoutMillis) throws IOException {
            return requestRaw(command, command, timeoutMillis);
        }

        private TorControlReply requestRaw(String command, String loggableCommand, int timeoutMillis) throws IOException {
            if (writer == null || reader == null || socket == null) {
                throw new TorControlException(ERROR_CONTROL_UNAVAILABLE);
            }
            try {
                socket.setSoTimeout(Math.max(1, timeoutMillis));
                writer.write(command);
                writer.write("\r\n");
                writer.flush();
            } catch (IOException e) {
                throw new TorControlException(ERROR_CONTROL_UNAVAILABLE);
            }
            log.debug("Tor control request: {}", loggableCommand);
            return readCommandReply();
        }

        private TorControlReply readCommandReply() throws IOException {
            List<String> lines = new ArrayList<>();
            Map<String, String> values = new LinkedHashMap<>();
            ParsedLine first = readNonEventLine();
            int code = first.code;
            if (first.separator == ' ') {
                addContentLine(lines, values, first.rest);
                return new TorControlReply(code, lines, values, null);
            }
            if (first.separator == '+') {
                List<String> data = readDataBlock(this);
                consumeTrailingStatusLine(this, code);
                addDataReply(lines, values, first.rest, data);
                return new TorControlReply(code, lines, values, null);
            }
            addContentLine(lines, values, first.rest);
            ParsedLine current = first;
            int guard = 0;
            while (current.separator == '-') {
                if (guard++ >= MAX_EVENT_LINES) {
                    throw new TorControlException(ERROR_PROTOCOL);
                }
                ParsedLine next = readNonEventLine();
                if (next.code != code) {
                    throw new TorControlException(ERROR_PROTOCOL);
                }
                if (next.separator == ' ') {
                    addContentLine(lines, values, next.rest);
                    return new TorControlReply(code, lines, values, null);
                }
                if (next.separator == '+') {
                    List<String> data = readDataBlock(this);
                    consumeTrailingStatusLine(this, code);
                    addDataReply(lines, values, next.rest, data);
                    return new TorControlReply(code, lines, values, null);
                }
                addContentLine(lines, values, next.rest);
                current = next;
            }
            throw new TorControlException(ERROR_PROTOCOL);
        }

        private ParsedLine readNonEventLine() throws IOException {
            int skippedEvents = 0;
            while (true) {
                ParsedLine line = readParsedLine();
                if (line.code != 650) {
                    return line;
                }
                if (++skippedEvents > MAX_SKIPPED_EVENTS) {
                    throw new TorControlException(ERROR_PROTOCOL);
                }
                // Asynchronous event on the request connection: consume its
                // full framing (including trailing data terminator) and discard.
                readContinuation(this, line);
            }
        }

        private ParsedLine readParsedLine() throws IOException {
            String raw = readLine();
            if (raw == null) {
                throw new TorControlException(ERROR_EOF);
            }
            return parseLine(raw);
        }

        private String readLine() throws IOException {
            try {
                return reader.readLine();
            } catch (TorControlException e) {
                throw e;
            } catch (SocketTimeoutException e) {
                throw new TorControlException(ERROR_TIMEOUT);
            } catch (IOException e) {
                throw new TorControlException(ERROR_CONTROL_UNAVAILABLE);
            }
        }

        private void closeQuietly() {
            try {
                if (socket != null) {
                    socket.close();
                }
            } catch (IOException ignored) {
            }
            try {
                if (reader != null) {
                    reader.close();
                }
            } catch (IOException ignored) {
            }
            try {
                if (writer != null) {
                    writer.close();
                }
            } catch (IOException ignored) {
            }
            socket = null;
            reader = null;
            writer = null;
        }
    }

    private static void addContentLine(List<String> lines, Map<String, String> values, String content) {
        if (content == null) {
            return;
        }
        lines.add(content);
        int equals = content.indexOf('=');
        if (equals > 0) {
            String key = content.substring(0, equals);
            if (INFO_KEY_PATTERN.matcher(key).matches()) {
                values.put(key, content.substring(equals + 1));
            }
        }
    }

    private static void addDataReply(List<String> lines, Map<String, String> values,
                                     String header, List<String> data) {
        String joinedData = String.join("\n", data == null ? Collections.emptyList() : data);
        if (header != null && !header.isEmpty()) {
            int equals = header.indexOf('=');
            if (equals > 0) {
                String key = header.substring(0, equals);
                String inlineValue = header.substring(equals + 1);
                String combined = inlineValue.isEmpty() ? joinedData
                        : (joinedData.isEmpty() ? inlineValue : inlineValue + "\n" + joinedData);
                if (INFO_KEY_PATTERN.matcher(key).matches()) {
                    values.put(key, combined);
                }
            } else {
                lines.add(header);
            }
        }
        if (data != null) {
            lines.addAll(data);
        }
    }

    /**
     * Small token sanitizer kept local to avoid a dependency on the event
     * recorder package for control-port parsing.
     */
    private static final class DeviceToken {
        private static String sanitize(String value) {
            if (value == null) {
                return null;
            }
            String trimmed = value.trim();
            if (trimmed.isEmpty() || trimmed.length() > 128) {
                return null;
            }
            for (int i = 0; i < trimmed.length(); i++) {
                char c = trimmed.charAt(i);
                boolean allowed = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                        || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-' || c == ':';
                if (!allowed) {
                    return null;
                }
            }
            return trimmed;
        }
    }
}
