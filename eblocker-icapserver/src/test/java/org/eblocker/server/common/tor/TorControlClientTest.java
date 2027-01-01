package org.eblocker.server.common.tor;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TorControlClientTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2027-01-01T10:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path tempDir;

    private Path cookieFile;
    private byte[] cookie;
    private FakeTorServer server;
    private TorControlClient client;

    @BeforeEach
    void setUp() throws Exception {
        cookieFile = tempDir.resolve("control.authcookie");
        cookie = new byte[32];
        for (int i = 0; i < cookie.length; i++) {
            cookie[i] = (byte) (i + 1);
        }
        Files.write(cookieFile, cookie);
        server = new FakeTorServer();
        server.start();
    }

    @AfterEach
    void tearDown() throws Exception {
        if (client != null) {
            client.shutdown();
        }
        if (server != null) {
            server.close();
        }
    }

    private TorControlClient newClient(int readTimeout, int maxLineLength) {
        return new TorControlClient("127.0.0.1", server.port(), cookieFile.toString(), CLOCK,
                500, readTimeout, maxLineLength, 20L);
    }

    @Test
    void authenticatesAndParsesTypedCommandsWithFraming() throws Exception {
        server.state.put("DisableNetwork", "0");
        client = newClient(2000, 65536);

        TorBootstrapPhase phase = client.getBootstrapPhase().orElseThrow();
        assertEquals("done", phase.getTag());
        assertEquals(100, phase.getPercentage());
        assertEquals("Done", phase.getSummary());
        assertEquals(HexFormat.of().formatHex(cookie), server.authCommands.get(0));

        assertEquals(Boolean.TRUE, client.isCircuitEstablished().orElseThrow());
        List<TorCircuitInfo> circuits = client.getCircuits();
        assertEquals(1, circuits.size());
        assertEquals("12", circuits.get(0).getId());
        assertEquals("BUILT", circuits.get(0).getStatus());
        assertEquals("ABCDEF0123456789ABCDEF0123456789ABCDEF01", circuits.get(0).getExitFingerprint());
        assertEquals("exit1", circuits.get(0).getExitNickname());

        List<TorStreamInfo> streams = client.getStreams();
        assertEquals(1, streams.size());
        assertEquals("1", streams.get(0).getId());
        assertEquals("SUCCEEDED", streams.get(0).getStatus());

        assertEquals(12345L, client.getTrafficRead().orElseThrow());
        assertEquals(67890L, client.getTrafficWritten().orElseThrow());

        TorControlClient.ConfResult strict = client.getConf("StrictNodes");
        assertTrue(strict.isSuccess());
        assertTrue(strict.isPresent());
        assertEquals("1", strict.getValue());
        Map<String, String> conf = client.getConf("ExitNodes", "StrictNodes");
        assertEquals("{de},{nl}", conf.get("ExitNodes"));
        assertEquals("1", conf.get("StrictNodes"));

        TorRelayInfo relay = client.getRelayInfo("ABCDEF0123456789ABCDEF0123456789ABCDEF01").orElseThrow();
        assertEquals("exit1", relay.getNickname());
        assertEquals("203.0.113.10", relay.getAddress());
        assertEquals("ABCDEF0123456789ABCDEF0123456789ABCDEF01", relay.getFingerprint());

        assertTrue(client.setConfValue("DisableNetwork", "1"));
        assertEquals("1", server.state.get("DisableNetwork"));
        assertTrue(client.resetConf("DisableNetwork"));
        assertFalse(server.state.containsKey("DisableNetwork"));
        assertTrue(client.signal("NEWNYM"));
        assertTrue(client.closeCircuit("12"));
    }

    @Test
    void parsesMultiLineAndDataRepliesAndSkipsInterleavedEvents() throws Exception {
        server.asyncBeforeCommand.put("GETINFO status/bootstrap-phase",
                List.of("650 STATUS_CLIENT NOTICE CIRCUIT_ESTABLISHED",
                        "650-STATUS_CLIENT NOTICE BOOTSTRAP",
                        "650 PROGRESS=100 TAG=done"));
        server.customReplies.put("GETINFO status/bootstrap-phase",
                List.of("250-NOTE=hello",
                        "250-WARN=value=with=equals",
                        "250 status/bootstrap-phase=NOTICE BOOTSTRAP PROGRESS=100 TAG=done SUMMARY=\"Done\""));
        server.customReplies.put("GETINFO data",
                List.of("250+data=", "line1", "..leading-dot", "line3", ".", "250 OK"));
        client = newClient(2000, 65536);

        TorControlReply reply = client.execute("GETINFO data");
        assertTrue(reply.isOk());
        assertEquals("line1\n.leading-dot\nline3", reply.getValue("data"));
        assertTrue(reply.getLines().contains(".leading-dot"));

        TorControlReply multi = client.execute("GETINFO status/bootstrap-phase");
        assertTrue(multi.isOk());
        assertEquals("hello", multi.getValue("NOTE"));
        assertEquals("value=with=equals", multi.getValue("WARN"));
        assertNotNull(multi.getValue("status/bootstrap-phase"));
    }

    @Test
    void serialisesConcurrentRequestsOnSharedConnection() throws Exception {
        server.commandDelayMillis = 80L;
        client = newClient(3000, 65536);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            Future<TorControlReply> first = pool.submit(() -> {
                start.await();
                return client.execute("GETINFO key1");
            });
            Future<TorControlReply> second = pool.submit(() -> {
                start.await();
                return client.execute("GETINFO key2");
            });
            start.countDown();
            TorControlReply r1 = first.get(5, TimeUnit.SECONDS);
            TorControlReply r2 = second.get(5, TimeUnit.SECONDS);
            assertEquals("value1", r1.getValue("key1"));
            assertEquals("value2", r2.getValue("key2"));
            assertTrue(server.authentications.get() == 1, "shared request connection must be reused");
            assertTrue(server.maxConcurrentCommands.get() <= 1, "requests must not interleave");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void timesOutAndRetriesOnceAfterReconnect() throws Exception {
        server.commandDelayMillis = 500L;
        client = newClient(150, 65536);
        long start = System.nanoTime();
        TorControlReply reply = client.execute("GETINFO slow");
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        assertEquals(TorControlReply.TRANSPORT_FAILURE, reply.getCode());
        assertEquals(TorControlClient.ERROR_TIMEOUT, reply.getErrorKey());
        assertTrue(elapsedMillis >= 250 && elapsedMillis < 2000, "bounded timeout/reconnect: " + elapsedMillis);
        assertEquals(TorControlClient.ERROR_TIMEOUT, client.getConnectionState().getLastError());
        assertNotNull(client.getConnectionState().getLastReconnectFailureAt());
    }

    @Test
    void reconnectsWithFreshRotatedCookieAfterConnectionLoss() throws Exception {
        server.closeAfterFirstCommand = true;
        client = newClient(2000, 65536);
        assertTrue(client.execute("GETINFO key1").isOk());
        assertTrue(server.firstCommandClosed.await(3, TimeUnit.SECONDS),
                "first connection must be closed before rotating the cookie");
        assertEquals(1, server.authCommands.size());

        byte[] rotated = new byte[32];
        for (int i = 0; i < rotated.length; i++) {
            rotated[i] = (byte) (0x80 + i);
        }
        Files.write(cookieFile, rotated);
        server.closeAfterFirstCommand = false;

        TorControlReply reply = client.execute("GETINFO key1");
        assertTrue(reply.isOk(), "request must succeed after reconnect");
        assertTrue(server.authCommands.size() >= 2);
        assertEquals(HexFormat.of().formatHex(rotated), server.authCommands.get(server.authCommands.size() - 1));
    }

    @Test
    void rejectsProtocolGarbageAndWrongCookieLength() throws Exception {
        client = newClient(1000, 1024);
        server.customReplies.put("GETINFO bad", List.of("garbage"));
        TorControlReply reply = client.execute("GETINFO bad");
        assertEquals(TorControlReply.TRANSPORT_FAILURE, reply.getCode());
        assertEquals(TorControlClient.ERROR_PROTOCOL, reply.getErrorKey());

        Files.write(cookieFile, new byte[]{1, 2, 3});
        TorControlClient badCookieClient = newClient(1000, 1024);
        try {
            TorControlReply failed = badCookieClient.execute("GETINFO key1");
            assertEquals(TorControlReply.TRANSPORT_FAILURE, failed.getCode());
            assertEquals(TorControlClient.ERROR_COOKIE_UNAVAILABLE, failed.getErrorKey());
        } finally {
            badCookieClient.shutdown();
        }
    }

    @Test
    void eventMonitorReceivesAsyncEventsAndRecordsReconnectFailure() throws Exception {
        client = newClient(1000, 65536);
        List<TorDisturbanceEvent> events = new CopyOnWriteArrayList<>();
        CountDownLatch received = new CountDownLatch(3);
        client.startEventMonitor(event -> {
            events.add(event);
            received.countDown();
        });
        server.awaitEventSubscriber(3, TimeUnit.SECONDS);
        server.sendEvent("650 STATUS_CLIENT NOTICE CIRCUIT_ESTABLISHED");
        server.sendEvent("650 WARN BOOTSTRAP PROBLEM SUMMARY=\"relay slow\"");
        server.sendEvent("650-STATUS_CLIENT NOTICE GUARD\n650 DOWN");
        assertTrue(received.await(3, TimeUnit.SECONDS), "events: " + events);
        assertEquals(3, events.size());
        TorDisturbanceEvent first = events.stream().filter(e -> "CIRCUIT_ESTABLISHED".equals(e.getEvent())).findFirst().orElseThrow();
        assertEquals("NOTICE", first.getLevel());
        assertTrue(first.getMessage().contains("STATUS_CLIENT"));
        TorDisturbanceEvent warn = events.stream().filter(e -> "WARN".equals(e.getLevel())).findFirst().orElseThrow();
        assertTrue(warn.getMessage().contains("relay slow"));
        TorDisturbanceEvent multi = events.stream().filter(e -> "GUARD".equals(e.getEvent())).findFirst().orElseThrow();
        assertTrue(multi.getMessage().contains("DOWN"));

        server.dropEventConnection();
        long deadline = System.currentTimeMillis() + 3000;
        while (client.getConnectionState().getLastReconnectFailureAt() == null && System.currentTimeMillis() < deadline) {
            Thread.sleep(20);
        }
        assertNotNull(client.getConnectionState().getLastReconnectFailureAt());
        assertNotNull(client.getConnectionState().getLastReconnectFailureReason());
        assertTrue(client.getConnectionState().getLastReconnectFailureAt() != null);
    }

    @Test
    void rejectsOversizedLineWhileReadingWithoutWaitingForNewline() {
        client = newClient(2000, 1024);
        long start = System.nanoTime();
        TorControlReply reply = client.execute("GETINFO huge");
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        assertEquals(TorControlReply.TRANSPORT_FAILURE, reply.getCode());
        assertEquals(TorControlClient.ERROR_PROTOCOL, reply.getErrorKey());
        assertTrue(elapsedMillis < 1500, "bounded reader must abort without waiting for CRLF: " + elapsedMillis);
    }

    @Test
    void deadlineCapsConnectAndReadBudgetWithoutExtendingOnRetry() {
        server.commandDelayMillis = 500L;
        client = newClient(2000, 65536);
        long start = System.nanoTime();
        TorControlReply reply = TorControlClient.withDeadlineNanos(
                System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(180), () -> client.execute("GETINFO slow"));
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        assertEquals(TorControlReply.TRANSPORT_FAILURE, reply.getCode());
        assertEquals(TorControlClient.ERROR_TIMEOUT, reply.getErrorKey());
        assertTrue(elapsedMillis < 450, "deadline must cap each stage and total attempt+retry: " + elapsedMillis);
    }

    @Test
    void extractsRealV3RouterStatusAddressAndNeverUsesDigestOrDate() {
        String a = String.join(" ", "r", "exit1", "identityB64", "digestB64",
                "2027-01-01", "00:00:00", "203.0.113.10", "9001", "0");
        assertEquals("203.0.113.10", TorControlClient.extractRelayAddress(a.split("\\s+")));
        String spaced = "r  exit1   identityB64   digestB64   2027-01-01   00:00:00   198.51.100.7   9001   0";
        assertEquals("198.51.100.7", TorControlClient.extractRelayAddress(spaced.trim().split("\\s+")));
        assertEquals(null, TorControlClient.extractRelayAddress(
                "r exit1 identityB64 digestB64 2027-01-01 00:00:00 not-an-ip 9001 0".split("\\s+")));
        assertEquals("203.0.113.9", TorControlClient.extractRelayAddress(
                "r exit1 AAAA 203.0.113.9 9001 0".split("\\s+")));
    }

    @Test
    void bootstrapPhaseParsingHandlesWarningsAndUnknown() {
        TorBootstrapPhase phase = TorControlClient.parseBootstrapPhase(
                "NOTICE BOOTSTRAP PROGRESS=45 TAG=requesting_descriptors SUMMARY=\"Requesting relay descriptors\" WARNING=\"slow\"").orElseThrow();
        assertEquals("requesting_descriptors", phase.getTag());
        assertEquals(45, phase.getPercentage());
        assertEquals("slow", phase.getWarning());
        assertTrue(TorControlClient.parseBootstrapPhase("").isEmpty());
        assertTrue(TorControlClient.parseBootstrapPhase("unparseable garbage").isEmpty());
    }

    @Test
    void sanitizesEventMessagesWithoutControlCharacters() {
        String sanitized = TorControlClient.sanitizeMessage("A\r\nB\t\tC " + "x".repeat(400));
        assertFalse(sanitized.contains("\n"));
        assertFalse(sanitized.contains("\r"));
        assertTrue(sanitized.length() <= TorDisturbanceEvent.MAX_MESSAGE_LENGTH);
    }

    /**
     * Minimal fake Tor control port server speaking control-spec framing.
     */
    static final class FakeTorServer {
        private ServerSocket serverSocket;
        private Thread acceptThread;
        private final List<Socket> sockets = new CopyOnWriteArrayList<>();
        private final List<Thread> handlers = new CopyOnWriteArrayList<>();
        final List<String> authCommands = new CopyOnWriteArrayList<>();
        final AtomicInteger authentications = new AtomicInteger();
        final AtomicInteger maxConcurrentCommands = new AtomicInteger();
        final AtomicInteger activeCommands = new AtomicInteger();
        final Map<String, String> state = new java.util.concurrent.ConcurrentHashMap<>();
        final Map<String, List<String>> customReplies = new java.util.concurrent.ConcurrentHashMap<>();
        final Map<String, List<String>> asyncBeforeCommand = new java.util.concurrent.ConcurrentHashMap<>();
        volatile long commandDelayMillis;
        volatile boolean closeAfterFirstCommand;
        private final AtomicBoolean firstCommandHandled = new AtomicBoolean();
        final CountDownLatch firstCommandClosed = new CountDownLatch(1);
        private volatile Socket eventConnection;
        private volatile BufferedWriter eventWriter;
        private final CountDownLatch eventSubscribed = new CountDownLatch(1);

        void start() throws IOException {
            serverSocket = new ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"));
            acceptThread = new Thread(this::acceptLoop, "fake-tor-accept");
            acceptThread.setDaemon(true);
            acceptThread.start();
        }

        int port() {
            return serverSocket.getLocalPort();
        }

        private void acceptLoop() {
            while (!serverSocket.isClosed()) {
                try {
                    Socket socket = serverSocket.accept();
                    sockets.add(socket);
                    Thread handler = new Thread(() -> handle(socket), "fake-tor-client");
                    handler.setDaemon(true);
                    handlers.add(handler);
                    handler.start();
                } catch (IOException e) {
                    return;
                }
            }
        }

        private void handle(Socket socket) {
            try (Socket s = socket;
                 BufferedReader reader = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                 BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8))) {
                String line;
                boolean authenticated = false;
                while ((line = reader.readLine()) != null) {
                    if (line.regionMatches(true, 0, "AUTHENTICATE ", 0, "AUTHENTICATE ".length())) {
                        authCommands.add(line.substring("AUTHENTICATE ".length()).trim());
                        authentications.incrementAndGet();
                        authenticated = true;
                        write(writer, "250 OK");
                        continue;
                    }
                    if (!authenticated) {
                        write(writer, "514 Authentication required.");
                        continue;
                    }
                    if (line.regionMatches(true, 0, "SETEVENTS", 0, 9)) {
                        write(writer, "250 OK");
                        eventConnection = s;
                        eventWriter = writer;
                        eventSubscribed.countDown();
                        // Keep reading until socket closed; do not close writer.
                        while (reader.readLine() != null) {
                            // ignore extra commands on event connection
                        }
                        return;
                    }
                    activeCommands.incrementAndGet();
                    maxConcurrentCommands.accumulateAndGet(activeCommands.get(), Math::max);
                    List<String> async = asyncBeforeCommand.get(line);
                    if (async != null) {
                        for (String eventLine : async) {
                            write(writer, eventLine);
                        }
                    }
                    if (commandDelayMillis > 0) {
                        try {
                            Thread.sleep(commandDelayMillis);
                        } catch (InterruptedException ignored) {
                        }
                    }
                    List<String> custom = customReplies.get(line);
                    if (custom != null) {
                        for (String replyLine : custom) {
                            write(writer, replyLine);
                        }
                    } else if (!handleBuiltIn(line, writer)) {
                        write(writer, "552 Unrecognized command");
                    }
                    activeCommands.decrementAndGet();
                    if (closeAfterFirstCommand && firstCommandHandled.compareAndSet(false, true)) {
                        try {
                            s.close();
                        } catch (IOException ignored) {
                        }
                        firstCommandClosed.countDown();
                        return;
                    }
                }
            } catch (IOException ignored) {
            }
        }

        private boolean handleBuiltIn(String line, BufferedWriter writer) throws IOException {
            String lower = line.toLowerCase(Locale.ROOT);
            if (lower.startsWith("getinfo ")) {
                String key = line.substring("GETINFO ".length()).trim();
                switch (key) {
                    case "status/bootstrap-phase":
                        write(writer, "250 status/bootstrap-phase=NOTICE BOOTSTRAP PROGRESS=100 TAG=done SUMMARY=\"Done\"");
                        return true;
                    case "status/circuit-established":
                        write(writer, "250 status/circuit-established=1");
                        return true;
                    case "circuit-status":
                        write(writer, "250+circuit-status=");
                        write(writer, "12 BUILT $1111111111111111111111111111111111111111~guard,$ABCDEF0123456789ABCDEF0123456789ABCDEF01~exit1 BUILD_FLAGS=NEED_CAPACITY PURPOSE=GENERAL TIME_CREATED=2027-01-01T00:00:00.000000");
                        write(writer, ".");
                        write(writer, "250 OK");
                        return true;
                    case "stream-status":
                        write(writer, "250-stream-status=1 SUCCEEDED 12 example.com:443");
                        write(writer, "250 OK");
                        return true;
                    case "traffic/read":
                        write(writer, "250 traffic/read=12345");
                        return true;
                    case "traffic/written":
                        write(writer, "250 traffic/written=67890");
                        return true;
                    default:
                        if (key.startsWith("ns/id/")) {
                            String fp = key.substring("ns/id/".length());
                            String ip = "ABCDEF0123456789ABCDEF0123456789ABCDEF01".equals(fp)
                                    ? "203.0.113.10" : "203.0.113.11";
                            write(writer, "250+ns/id/" + fp + "=");
                            write(writer, "r exit1 AAAAidentity AAAAidentitydigest 2027-01-01 00:00:00 " + ip + " 9001 0");
                            write(writer, "a [2001:db8::1]:9001");
                            write(writer, "s Fast Guard Exit");
                            write(writer, "v 0.4.9.18");
                            write(writer, "w Bandwidth=1000");
                            write(writer, "p accept 1-65535");
                            write(writer, "id ed25519 AAAA");
                            write(writer, ".");
                            write(writer, "250 OK");
                            return true;
                        }
                        if ("huge".equals(key)) {
                            writer.write("250 huge=" + "a".repeat(200_000));
                            writer.flush();
                            try {
                                Thread.sleep(1500);
                            } catch (InterruptedException ignored) {
                            }
                            return true;
                        }
                        if (key.startsWith("key")) {
                            write(writer, "250 " + key + "=value" + key.substring(3));
                            return true;
                        }
                        write(writer, "552 Unrecognized key");
                        return true;
                }
            }
            if (lower.startsWith("getconf ")) {
                String[] keys = line.substring("GETCONF ".length()).trim().split("\\s+");
                for (int i = 0; i < keys.length; i++) {
                    String key = keys[i];
                    String value;
                    if ("StrictNodes".equalsIgnoreCase(key)) {
                        value = "1";
                    } else if ("ExitNodes".equalsIgnoreCase(key)) {
                        value = "{de},{nl}";
                    } else if ("DisableNetwork".equalsIgnoreCase(key)) {
                        value = state.get("DisableNetwork");
                    } else {
                        value = state.get(key);
                    }
                    String prefix = i == keys.length - 1 ? "250 " : "250-";
                    if (value == null) {
                        write(writer, "250-" + key);
                    } else {
                        write(writer, "250-" + key + "=" + value);
                    }
                    if (i == keys.length - 1) {
                        write(writer, "250 OK");
                    }
                }
                return true;
            }
            if (lower.startsWith("setconf ")) {
                String assignment = line.substring("SETCONF ".length()).trim();
                int eq = assignment.indexOf('=');
                if (eq > 0) {
                    state.put(assignment.substring(0, eq), assignment.substring(eq + 1));
                }
                write(writer, "250 OK");
                return true;
            }
            if (lower.startsWith("resetconf ")) {
                for (String key : line.substring("RESETCONF ".length()).trim().split("\\s+")) {
                    state.remove(key);
                }
                write(writer, "250 OK");
                return true;
            }
            if (lower.startsWith("signal ") || lower.startsWith("closecircuit ")) {
                write(writer, "250 OK");
                return true;
            }
            return false;
        }

        private void write(BufferedWriter writer, String line) throws IOException {
            writer.write(line);
            writer.write("\r\n");
            writer.flush();
        }

        void awaitEventSubscriber(long timeout, TimeUnit unit) throws InterruptedException {
            eventSubscribed.await(timeout, unit);
        }

        void sendEvent(String line) throws IOException {
            sendRawEvent(line + "\r\n");
        }

        void sendRawEvent(String raw) throws IOException {
            BufferedWriter writer = eventWriter;
            if (writer == null) {
                throw new IOException("No event subscriber");
            }
            writer.write(raw);
            writer.flush();
        }

        void dropEventConnection() {
            Socket socket = eventConnection;
            if (socket != null) {
                try {
                    socket.close();
                } catch (IOException ignored) {
                }
            }
        }

        void close() {
            try {
                if (serverSocket != null) {
                    serverSocket.close();
                }
            } catch (IOException ignored) {
            }
            for (Socket socket : sockets) {
                try {
                    socket.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    @Test
    void realisticCircuitStatusDataReplyWithTrailingStatusKeepsPersistentConnectionInSync() throws Exception {
        java.net.ServerSocket rawServer = new java.net.ServerSocket(0, 5,
                InetAddress.getByName("127.0.0.1"));
        List<String> seenCommands = new CopyOnWriteArrayList<>();
        int[] setConf = new int[1];
        Thread accept = new Thread(() -> {
            try (Socket socket = rawServer.accept()) {
                java.io.InputStream in = socket.getInputStream();
                java.io.OutputStream out = socket.getOutputStream();
                java.io.BufferedReader reader = new java.io.BufferedReader(
                        new java.io.InputStreamReader(in, StandardCharsets.UTF_8));
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("AUTHENTICATE ")) {
                        writeRawChunked(out, "250 OK\r\n", 3);
                        continue;
                    }
                    seenCommands.add(line);
                    if ("GETINFO circuit-status".equals(line)) {
                        String body = "250+circuit-status=\r\n"
                                + "0 BUILT $1111111111111111111111111111111111111111~guard,"
                                + "$ABCDEF0123456789ABCDEF0123456789ABCDEF01~exit1 "
                                + "BUILD_FLAGS=NEED_CAPACITY PURPOSE=GENERAL "
                                + "TIME_CREATED=2027-01-01T00:00:00.000000\r\n"
                                + ".\r\n250 OK\r\n";
                        writeRawChunked(out, body, 7);
                    } else if ("GETINFO status/bootstrap-phase".equals(line)) {
                        writeRawChunked(out,
                                "250 status/bootstrap-phase=NOTICE BOOTSTRAP PROGRESS=100 TAG=done SUMMARY=\"Done\"\r\n",
                                5);
                    } else if ("GETINFO status/circuit-established".equals(line)) {
                        out.write("250 status/circuit-established=1\r\n".getBytes(StandardCharsets.UTF_8));
                        out.flush();
                    } else if ("GETINFO stream-status".equals(line)) {
                        writeRawChunked(out,
                                "250-stream-status=1 SUCCEEDED 12 example.com:443\r\n250 OK\r\n", 4);
                    } else if (line.startsWith("SETCONF DisableNetwork=")) {
                        setConf[0] = line.endsWith("=1") ? 1 : 0;
                        out.write("250 OK\r\n".getBytes(StandardCharsets.UTF_8));
                        out.flush();
                    } else if ("GETCONF DisableNetwork".equals(line)) {
                        out.write(("250 DisableNetwork=" + setConf[0] + "\r\n").getBytes(StandardCharsets.UTF_8));
                        out.flush();
                    } else if ("GETINFO bad-key".equals(line)) {
                        out.write("552 Unrecognized key\r\n".getBytes(StandardCharsets.UTF_8));
                        out.flush();
                    } else {
                        out.write("552 Unrecognized command\r\n".getBytes(StandardCharsets.UTF_8));
                        out.flush();
                    }
                }
            } catch (IOException ignored) {
            }
        }, "raw-tor-control");
        accept.setDaemon(true);
        accept.start();
        try {
            TorControlClient rawClient = new TorControlClient("127.0.0.1", rawServer.getLocalPort(),
                    cookieFile.toString(), CLOCK, 500, 2000, 65536, 20L);
            try {
                List<TorCircuitInfo> circuits = rawClient.getCircuits();
                assertEquals(1, circuits.size());
                assertEquals("0", circuits.get(0).getId());
                assertEquals("BUILT", circuits.get(0).getStatus());
                assertEquals(Boolean.TRUE, rawClient.isCircuitEstablished().orElseThrow());
                assertEquals("done", rawClient.getBootstrapPhase().orElseThrow().getTag());
                assertEquals(1, rawClient.getStreams().size());
                assertTrue(rawClient.setConfValue("DisableNetwork", "1"));
                assertEquals("1", rawClient.getConf("DisableNetwork").getValue());
                TorControlReply error = rawClient.execute("GETINFO bad-key");
                assertFalse(error.isOk());
                assertEquals(552, error.getCode());
                assertEquals(1, rawClient.getCircuits().size());
                assertEquals(List.of("GETINFO circuit-status", "GETINFO status/circuit-established",
                                "GETINFO status/bootstrap-phase", "GETINFO stream-status",
                                "SETCONF DisableNetwork=1", "GETCONF DisableNetwork",
                                "GETINFO bad-key", "GETINFO circuit-status"),
                        seenCommands, "sequential commands must not desync: " + seenCommands);
            } finally {
                rawClient.shutdown();
            }
        } finally {
            rawServer.close();
            accept.join(2000);
        }
    }

    private static void writeRawChunked(java.io.OutputStream out, String text, int chunk) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i < bytes.length; i += chunk) {
            out.write(bytes, i, Math.min(chunk, bytes.length - i));
            out.flush();
        }
    }

    @Test
    void malformedAndTruncatedDataOrMultilineRepliesReturnProtocolErrors() throws Exception {
        // Wrong trailing status code after a data block.
        TorControlReply wrongTrailing = runSingleReplyServer(List.of(
                "250+data=", "value", ".", "251 OK"), "GETINFO data");
        assertEquals(TorControlClient.ERROR_PROTOCOL, wrongTrailing.getErrorKey());

        // Missing trailing status line after a data block (EOF).
        TorControlReply missingTrailing = runSingleReplyServer(List.of(
                "250+data=", "value", "."), "GETINFO data");
        assertEquals(TorControlClient.ERROR_EOF, missingTrailing.getErrorKey());

        // Multiline continuation with mismatched code.
        TorControlReply mismatchedMultiline = runSingleReplyServer(List.of(
                "250-NOTE=a", "251 OK"), "GETINFO data");
        assertEquals(TorControlClient.ERROR_PROTOCOL, mismatchedMultiline.getErrorKey());

        // Multiline continuation without final status line (EOF).
        TorControlReply truncatedMultiline = runSingleReplyServer(List.of(
                "250-NOTE=a"), "GETINFO data");
        assertEquals(TorControlClient.ERROR_EOF, truncatedMultiline.getErrorKey());

        // Data block with a malformed trailing line.
        TorControlReply malformedTrailing = runSingleReplyServer(List.of(
                "250+data=", "value", ".", "garbage"), "GETINFO data");
        assertEquals(TorControlClient.ERROR_PROTOCOL, malformedTrailing.getErrorKey());
    }

    private TorControlReply runSingleReplyServer(List<String> replyLines, String command) throws Exception {
        java.net.ServerSocket rawServer = new java.net.ServerSocket(0, 5,
                InetAddress.getByName("127.0.0.1"));
        Thread accept = new Thread(() -> {
            while (!rawServer.isClosed()) {
                try (Socket socket = rawServer.accept()) {
                    java.io.BufferedReader reader = new java.io.BufferedReader(
                            new java.io.InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                    java.io.OutputStream out = socket.getOutputStream();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (line.startsWith("AUTHENTICATE ")) {
                            out.write("250 OK\r\n".getBytes(StandardCharsets.UTF_8));
                            out.flush();
                            continue;
                        }
                        StringBuilder raw = new StringBuilder();
                        for (String replyLine : replyLines) {
                            raw.append(replyLine).append("\r\n");
                        }
                        out.write(raw.toString().getBytes(StandardCharsets.UTF_8));
                        out.flush();
                        if (replyLines.size() > 0 && (".".equals(replyLines.get(replyLines.size() - 1))
                                || replyLines.get(replyLines.size() - 1).startsWith("250-"))) {
                            socket.close();
                            break;
                        }
                    }
                } catch (IOException ignored) {
                }
            }
        }, "raw-bad-tor-control");
        accept.setDaemon(true);
        accept.start();
        TorControlClient rawClient = new TorControlClient("127.0.0.1", rawServer.getLocalPort(),
                cookieFile.toString(), CLOCK, 500, 1000, 65536, 20L);
        try {
            return rawClient.execute(command);
        } finally {
            rawClient.shutdown();
            rawServer.close();
            accept.join(2000);
        }
    }

    @Test
    void eventDataBlockWithTrailingStatusDoesNotDesyncEventStream() throws Exception {
        client = newClient(2000, 65536);
        List<String> events = new CopyOnWriteArrayList<>();
        CountDownLatch gotTwo = new CountDownLatch(2);
        client.startEventMonitor(event -> {
            events.add(event.getEvent() + ":" + event.getMessage());
            gotTwo.countDown();
        });
        server.awaitEventSubscriber(2, TimeUnit.SECONDS);
        server.sendRawEvent("650+STATUS_CLIENT\r\ndata-line\r\n.\r\n650 OK\r\n"
                + "650 STATUS_CLIENT NOTICE CIRCUIT_ESTABLISHED\r\n");
        assertTrue(gotTwo.await(2, TimeUnit.SECONDS), events.toString());
        assertTrue(events.stream().anyMatch(e -> e.contains("CIRCUIT_ESTABLISHED")), events.toString());
        assertTrue(events.stream().anyMatch(e -> e.contains("data-line")), events.toString());
    }


    @Test
    void boundsInterleavedEventSkippingOnCommandAndTrailingStatusLoops() throws Exception {
        List<String> manyEvents = new ArrayList<>();
        for (int i = 0; i < 65; i++) {
            manyEvents.add("650 STATUS_CLIENT NOTICE EVENT_" + i);
        }
        List<String> beforeReply = new ArrayList<>(manyEvents);
        beforeReply.add("250 OK");
        TorControlReply overflowFirst = runSingleReplyServer(beforeReply, "GETINFO key");
        assertEquals(TorControlClient.ERROR_PROTOCOL, overflowFirst.getErrorKey());

        List<String> beforeTrailing = new ArrayList<>();
        beforeTrailing.add("250+data=");
        beforeTrailing.add("value");
        beforeTrailing.add(".");
        beforeTrailing.addAll(manyEvents);
        beforeTrailing.add("250 OK");
        TorControlReply overflowTrailing = runSingleReplyServer(beforeTrailing, "GETINFO data");
        assertEquals(TorControlClient.ERROR_PROTOCOL, overflowTrailing.getErrorKey());
    }

}
