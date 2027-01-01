package org.eblocker.server.common.developer;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.system.ScriptRunner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Runs the privileged developer-mode helper scripts.
 *
 * Commands without output or stdin go through {@link ScriptRunner} (which
 * logs helper output). Password, SSH key and output-returning commands use a
 * direct {@link ProcessBuilder} invocation of the script wrapper so that their
 * stdin/stdout never reach the logger.
 */
@Singleton
public class DeveloperPrivilegedService {

    private static final Logger log = LoggerFactory.getLogger(DeveloperPrivilegedService.class);

    private static final String SCRIPT_ROOT_PASSWORD = "developer_root_password";
    private static final String SCRIPT_ROOT_LOCK = "developer_root_lock";
    private static final String SCRIPT_SSH = "developer_ssh";
    private static final String SCRIPT_SSH_KEYS = "developer_ssh_keys";
    private static final String SCRIPT_LOGS = "developer_logs";
    private static final String SCRIPT_SERVICES = "developer_services";
    private static final String SCRIPT_DEBUG = "developer_debug";
    private static final String SCRIPT_DIAG = "developer_diag";

    private static final Set<String> LOG_SOURCES = Set.of(
            "system", "squid", "coredns", "unbound", "icapserver",
            "tls-forwarder", "quic-proxy", "certvalidator", "journal");

    private static final Set<String> SERVICE_UNITS = Set.of(
            "icapserver", "squid", "eblocker-coredns", "unbound",
            "certvalidator", "eblocker-tls-forwarder", "eblocker-quic-proxy");

    // Helper-script spellings in fixed teardown order.
    private static final List<String> DEBUG_SCRIPT_SERVICES = List.of(
            "squid", "unbound", "tls-forwarder", "quic-proxy");
    private static final Set<String> DEBUG_SCRIPTS = Set.copyOf(DEBUG_SCRIPT_SERVICES);
    private static final Map<String, String> DEBUG_SERVICE_ALIASES = Map.of(
            "squid", "squid",
            "unbound", "unbound",
            "tls-forwarder", "tls-forwarder",
            "tlsForwarder", "tls-forwarder",
            "quic-proxy", "quic-proxy",
            "quicProxy", "quic-proxy");

    private static final Set<String> DIAG_KINDS = Set.of("ping", "traceroute");
    private static final Pattern HOST_PATTERN = Pattern.compile("[A-Za-z0-9.-]{1,253}");

    private static final int MIN_LOG_LINES = 50;
    private static final int MAX_LOG_LINES = 500;
    private static final int MIN_PASSWORD_LENGTH = 8;
    private static final int MAX_PASSWORD_LENGTH = 256;
    private static final int MAX_OUTPUT_BYTES = 64 * 1024;
    private static final int MAX_SSH_KEYS = 100;
    private static final int MAX_SSH_KEY_BYTES = 64 * 1024;

    private static final long DEFAULT_TIMEOUT_SECONDS = 15;
    private static final long STATUS_TIMEOUT_SECONDS = 10;
    private static final long MIN_DIAG_TIMEOUT_SECONDS = 1;
    private static final long MAX_DIAG_TIMEOUT_SECONDS = 120;

    private final ScriptRunner scriptRunner;
    private final String scriptWrapperPath;
    private final DeveloperDebugSettings debugSettings;

    @Inject
    public DeveloperPrivilegedService(ScriptRunner scriptRunner,
                                      @Named("script.wrapper.path") String scriptWrapperPath,
                                      DeveloperDebugSettings debugSettings) {
        this.scriptRunner = scriptRunner;
        this.scriptWrapperPath = scriptWrapperPath;
        this.debugSettings = debugSettings;
    }

    public void setRootPassword(char[] password) {
        if (password == null) {
            throw new IllegalArgumentException("Password must not be null");
        }
        byte[] stdin = null;
        try {
            validatePassword(password);
            stdin = encodePassword(password);
            runWrapperExpectSuccess(SCRIPT_ROOT_PASSWORD, List.of(), stdin, STATUS_TIMEOUT_SECONDS);
        } finally {
            Arrays.fill(password, '\0');
            if (stdin != null) {
                Arrays.fill(stdin, (byte) 0);
            }
        }
    }

    private static void validatePassword(char[] password) {
        if (password.length < MIN_PASSWORD_LENGTH || password.length > MAX_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("Invalid password length");
        }
        for (char c : password) {
            if (c == ':' || c < 0x20 || c == 0x7f) {
                throw new IllegalArgumentException("Invalid password character");
            }
        }
    }

    private static byte[] encodePassword(char[] password) {
        CharsetEncoder encoder = StandardCharsets.UTF_8.newEncoder();
        ByteBuffer encoded;
        try {
            encoded = encoder.encode(CharBuffer.wrap(password));
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("Invalid password encoding");
        }
        byte[] stdin = new byte[encoded.remaining() + 1];
        encoded.get(stdin, 0, encoded.remaining());
        stdin[stdin.length - 1] = (byte) '\n';
        return stdin;
    }

    public void lockRoot() {
        runScriptExpectSuccess(SCRIPT_ROOT_LOCK);
    }

    public boolean isSshEnabled() {
        return "1".equals(readSshStatus().get("enabled"));
    }

    public boolean isSshRunning() {
        Map<String, String> status = readSshStatus();
        return "1".equals(status.get("running")) || "1".equals(status.get("listening"));
    }

    public boolean isRootPasswordSet() {
        return "1".equals(readSshStatus().get("rootPasswordSet"));
    }

    private Map<String, String> readSshStatus() {
        Map<String, String> status = new LinkedHashMap<>();
        try {
            CommandResult result = runWrapper(SCRIPT_SSH, List.of("status"), null, STATUS_TIMEOUT_SECONDS);
            if (result.exitCode != 0) {
                return status;
            }
            for (String line : result.stdout.split("\\R")) {
                int separator = line.indexOf('=');
                if (separator > 0) {
                    status.put(line.substring(0, separator), line.substring(separator + 1));
                }
            }
        } catch (RuntimeException e) {
            log.debug("Could not read developer SSH status", e);
        }
        return status;
    }

    public void enableSsh() {
        runScriptExpectSuccess(SCRIPT_SSH, "enable");
    }

    public void disableSsh() {
        runScriptExpectSuccess(SCRIPT_SSH, "disable");
    }

    public List<DeveloperSshKey> listSshKeys() {
        String output = runWrapperExpectSuccess(SCRIPT_SSH_KEYS, List.of("list"), null, STATUS_TIMEOUT_SECONDS);
        List<DeveloperSshKey> keys = new ArrayList<>();
        for (String line : output.split("\\R")) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            try {
                keys.add(DeveloperSshKey.fromLine(line));
            } catch (IllegalArgumentException e) {
                log.warn("Ignoring invalid line in authorized_keys");
            }
        }
        return keys;
    }

    public void setSshKeys(List<String> keys) {
        if (keys == null) {
            throw new IllegalArgumentException("SSH keys must not be null");
        }
        if (keys.size() > MAX_SSH_KEYS) {
            throw new IllegalArgumentException("Too many SSH keys");
        }
        List<String> normalized = new ArrayList<>(keys.size());
        int totalBytes = 0;
        for (String key : keys) {
            DeveloperSshKey parsed;
            try {
                parsed = DeveloperSshKey.fromLine(key);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Invalid SSH key");
            }
            String line = parsed.getKey();
            totalBytes += line.length() + 1;
            if (totalBytes > MAX_SSH_KEY_BYTES) {
                throw new IllegalArgumentException("SSH keys exceed size limit");
            }
            normalized.add(line);
        }
        byte[] stdin = normalized.isEmpty()
                ? new byte[0]
                : (String.join("\n", normalized) + "\n").getBytes(StandardCharsets.UTF_8);
        runWrapperExpectSuccess(SCRIPT_SSH_KEYS, List.of("set"), stdin, STATUS_TIMEOUT_SECONDS);
    }

    public String getLogs(String source, int lines) {
        if (source == null || !LOG_SOURCES.contains(source)) {
            throw new IllegalArgumentException("Invalid log source");
        }
        int clamped = Math.max(MIN_LOG_LINES, Math.min(MAX_LOG_LINES, lines));
        return runWrapperExpectSuccess(SCRIPT_LOGS,
                List.of(source, Integer.toString(clamped)), null, DEFAULT_TIMEOUT_SECONDS);
    }

    public List<DeveloperServiceStatus> getServices() {
        String output = runWrapperExpectSuccess(SCRIPT_SERVICES, List.of("status"), null, DEFAULT_TIMEOUT_SECONDS);
        List<DeveloperServiceStatus> services = new ArrayList<>();
        for (String line : output.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            String[] parts = line.split("\t", -1);
            if (parts.length < 4) {
                continue;
            }
            int restarts = 0;
            try {
                restarts = Integer.parseInt(parts[3].trim());
            } catch (NumberFormatException e) {
                restarts = 0;
            }
            services.add(new DeveloperServiceStatus(parts[0], parts[1], parts[2], restarts));
        }
        return services;
    }

    public void restartService(String unit) {
        if (unit == null || !SERVICE_UNITS.contains(unit)) {
            throw new IllegalArgumentException("Invalid service unit");
        }
        runScriptExpectSuccess(SCRIPT_SERVICES, "restart", unit);
    }

    public void applyDebug(String service, boolean on) {
        String scriptService = normalizeDebugService(service);
        if (scriptService == null || !DEBUG_SCRIPTS.contains(scriptService)) {
            throw new IllegalArgumentException("Invalid debug service");
        }
        runScriptExpectSuccess(SCRIPT_DEBUG, scriptService, on ? "on" : "off");
    }

    private static String normalizeDebugService(String service) {
        return service == null ? null : DEBUG_SERVICE_ALIASES.get(service);
    }

    /**
     * Strict hostname / IPv4 validation shared by the developer tools and the
     * #98 Doctor command runs. Rejects shell/option injection shapes.
     */
    public static boolean isValidDiagHost(String host) {
        return host != null && !host.startsWith("-") && HOST_PATTERN.matcher(host).matches();
    }

    public String runDiag(String kind, String host) {
        validateDiagArguments(kind, host);
        CommandResult result = runWrapper(SCRIPT_DIAG, List.of(kind, host), null, DEFAULT_TIMEOUT_SECONDS);
        if (result.exitCode != 0 && result.stdout.isEmpty()) {
            throw new IllegalStateException("Developer helper failed: " + SCRIPT_DIAG
                    + " (exit " + result.exitCode + ")");
        }
        return result.stdout;
    }

    /**
     * Runs ping/traceroute with an explicit timeout budget passed to the
     * helper script and exposes the started process so a run cancellation can
     * abort it.
     */
    public DiagResult runDiagControlled(String kind, String host, long timeoutSeconds,
                                        java.util.function.Consumer<Process> processObserver) {
        validateDiagArguments(kind, host);
        if (timeoutSeconds < MIN_DIAG_TIMEOUT_SECONDS || timeoutSeconds > MAX_DIAG_TIMEOUT_SECONDS) {
            throw new IllegalArgumentException("Invalid diagnostic timeout");
        }
        RawResult result = executeWrapper(SCRIPT_DIAG,
                List.of(kind, host, Long.toString(timeoutSeconds)), null, timeoutSeconds, processObserver);
        // GNU timeout exits 124 when the script's timeout fired; treat that
        // deterministically as timed out even if the Java waitFor returned just
        // after the process exited.
        boolean timedOut = result.timedOut || result.exitCode == 124;
        return new DiagResult(result.stdout, result.exitCode, timedOut, result.truncated);
    }

    private static void validateDiagArguments(String kind, String host) {
        if (kind == null || !DIAG_KINDS.contains(kind)) {
            throw new IllegalArgumentException("Invalid diagnostic type");
        }
        if (!isValidDiagHost(host)) {
            throw new IllegalArgumentException("Invalid host");
        }
    }

    /**
     * Destroys a helper process and its descendants (best effort, non-blocking).
     */
    public static void destroyProcessTree(Process process) {
        if (process == null) {
            return;
        }
        try (java.util.stream.Stream<ProcessHandle> descendants = process.descendants()) {
            descendants.forEach(handle -> {
                try {
                    handle.destroyForcibly();
                } catch (RuntimeException ignored) {
                    // process already gone
                }
            });
        } catch (RuntimeException ignored) {
            // descendant enumeration unsupported or failed
        }
        try {
            process.destroyForcibly();
        } catch (RuntimeException ignored) {
            // process already gone
        }
    }

    /**
     * Result of a controlled diagnostic helper invocation.
     */
    public static final class DiagResult {
        private final String stdout;
        private final int exitCode;
        private final boolean timedOut;
        private final boolean truncated;

        public DiagResult(String stdout, int exitCode, boolean timedOut, boolean truncated) {
            this.stdout = stdout == null ? "" : stdout;
            this.exitCode = exitCode;
            this.timedOut = timedOut;
            this.truncated = truncated;
        }

        public String getStdout() {
            return stdout;
        }

        public int getExitCode() {
            return exitCode;
        }

        public boolean isTimedOut() {
            return timedOut;
        }

        public boolean isTruncated() {
            return truncated;
        }
    }

    public void teardown() {
        try {
            disableSsh();
        } catch (RuntimeException e) {
            log.warn("Could not disable SSH during developer teardown", e);
        }
        try {
            lockRoot();
        } catch (RuntimeException e) {
            log.warn("Could not lock root password during developer teardown", e);
        }
        try {
            setSshKeys(Collections.emptyList());
        } catch (RuntimeException e) {
            log.warn("Could not remove authorized keys during developer teardown", e);
        }
        for (String service : DEBUG_SCRIPT_SERVICES) {
            try {
                applyDebug(service, false);
            } catch (RuntimeException e) {
                log.warn("Could not disable developer debug for {}", service, e);
            }
        }
        try {
            debugSettings.clear();
        } catch (RuntimeException e) {
            log.warn("Could not clear developer debug settings", e);
        }
    }

    private void runScriptExpectSuccess(String scriptName, String... arguments) {
        try {
            int exitCode = scriptRunner.runScript(scriptName, arguments);
            if (exitCode != 0) {
                throw new IllegalStateException("Developer helper failed: " + scriptName
                        + " (exit " + exitCode + ")");
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not run developer helper " + scriptName, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while running developer helper " + scriptName);
        }
    }

    private String runWrapperExpectSuccess(String scriptName, List<String> arguments,
                                           byte[] stdin, long timeoutSeconds) {
        CommandResult result = runWrapper(scriptName, arguments, stdin, timeoutSeconds);
        if (result.exitCode != 0) {
            throw new IllegalStateException("Developer helper failed: " + scriptName
                    + " (exit " + result.exitCode + ")");
        }
        return result.stdout;
    }

    private CommandResult runWrapper(String scriptName, List<String> arguments,
                                     byte[] stdin, long timeoutSeconds) {
        RawResult result = executeWrapper(scriptName, arguments, stdin, timeoutSeconds, null);
        if (result.timedOut) {
            throw new IllegalStateException("Developer helper timed out: " + scriptName);
        }
        return new CommandResult(result.exitCode, result.stdout);
    }

    private RawResult executeWrapper(String scriptName, List<String> arguments,
                                     byte[] stdin, long timeoutSeconds,
                                     java.util.function.Consumer<Process> processObserver) {
        List<String> command = new ArrayList<>(arguments.size() + 2);
        command.add(scriptWrapperPath);
        command.add(scriptName);
        command.addAll(arguments);

        Process process;
        try {
            process = new ProcessBuilder(command).start();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not start developer helper " + scriptName, e);
        }
        try {
            try (OutputStream outputStream = process.getOutputStream()) {
                if (stdin != null && stdin.length > 0) {
                    outputStream.write(stdin);
                }
            } catch (IOException e) {
                destroyProcessTree(process);
                throw new UncheckedIOException("Could not write developer helper input", e);
            }

            StreamCollector stdoutCollector = new StreamCollector(process.getInputStream(), MAX_OUTPUT_BYTES);
            StreamCollector stderrCollector = new StreamCollector(process.getErrorStream(), MAX_OUTPUT_BYTES);
            Thread stdoutThread = new Thread(stdoutCollector, "developer-helper-stdout");
            Thread stderrThread = new Thread(stderrCollector, "developer-helper-stderr");
            stdoutThread.setDaemon(true);
            stderrThread.setDaemon(true);
            stdoutThread.start();
            stderrThread.start();
            if (processObserver != null) {
                try {
                    processObserver.accept(process);
                } catch (RuntimeException ignored) {
                    // observer failures must not leak helper processes
                }
            }

            boolean finished;
            try {
                finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
                if (!finished) {
                    destroyProcessTree(process);
                    try {
                        process.waitFor(1, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                stdoutThread.join(TimeUnit.SECONDS.toMillis(5));
                stderrThread.join(TimeUnit.SECONDS.toMillis(5));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                destroyProcessTree(process);
                throw new IllegalStateException("Interrupted while running developer helper " + scriptName);
            }
            String stdout = new String(stdoutCollector.toByteArray(), StandardCharsets.UTF_8);
            int exitCode = finished ? process.exitValue() : -1;
            return new RawResult(exitCode, stdout, !finished, stdoutCollector.isTruncated());
        } finally {
            if (process.isAlive()) {
                destroyProcessTree(process);
            }
        }
    }

    private static final class CommandResult {
        private final int exitCode;
        private final String stdout;

        private CommandResult(int exitCode, String stdout) {
            this.exitCode = exitCode;
            this.stdout = stdout;
        }
    }

    private static final class RawResult {
        private final int exitCode;
        private final String stdout;
        private final boolean timedOut;
        private final boolean truncated;

        private RawResult(int exitCode, String stdout, boolean timedOut, boolean truncated) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.timedOut = timedOut;
            this.truncated = truncated;
        }
    }

    private static final class StreamCollector implements Runnable {
        private final InputStream inputStream;
        private final int maxBytes;
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        private volatile boolean truncated;

        private StreamCollector(InputStream inputStream, int maxBytes) {
            this.inputStream = inputStream;
            this.maxBytes = maxBytes;
        }

        @Override
        public void run() {
            byte[] chunk = new byte[4096];
            try (InputStream stream = inputStream) {
                int read;
                while ((read = stream.read(chunk)) != -1) {
                    int keep = Math.min(read, maxBytes - buffer.size());
                    if (keep < read) {
                        truncated = true;
                    }
                    if (keep > 0) {
                        buffer.write(chunk, 0, keep);
                    }
                }
            } catch (IOException ignored) {
                // stream closed while destroying the process
            }
        }

        private byte[] toByteArray() {
            return buffer.toByteArray();
        }

        private boolean isTruncated() {
            return truncated;
        }
    }
}
