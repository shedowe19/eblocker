package org.eblocker.server.common.tor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.server.common.data.Ip4Address;
import org.eblocker.server.common.data.Ip6Address;
import org.eblocker.server.common.data.systemstatus.SubSystem;
import org.eblocker.server.common.startup.SubSystemInit;
import org.eblocker.server.common.startup.SubSystemService;
import org.eblocker.server.common.startup.SubSystemShutdown;
import org.eblocker.server.common.system.LoggingProcess;
import org.eblocker.server.common.system.ScriptRunner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Client for the root helper {@code eblocker-tor-probe} (invoked through the
 * existing sudo script wrapper/ScriptRunner). The helper creates a dedicated
 * network namespace with a veth pair once, self-tests it and injects
 * device-bound probe packets without packet capture. Setup is lazy and cached;
 * helper failures are reported as explicit result/error tokens, never as
 * fabricated connectivity results.
 */
@Singleton
@SubSystemService(value = SubSystem.BACKGROUND_TASKS, initPriority = -6, allowUninitializedCalls = true)
public class TorDeviceProbeService {

    private static final Logger log = LoggerFactory.getLogger(TorDeviceProbeService.class);

    public static final String SCRIPT_NAME = "eblocker-tor-probe";
    public static final String CMD_SETUP = "setup";
    public static final String CMD_TEARDOWN = "teardown";
    public static final String CMD_PROBE_V4 = "probe-v4";
    public static final String CMD_PROBE_V6 = "probe-v6";
    public static final String MODE_DNS = "dns";
    public static final String MODE_TCP = "tcp";

    public static final long SETUP_TIMEOUT_MILLIS = 5000L;
    public static final long TEARDOWN_TIMEOUT_MILLIS = 5000L;
    public static final int MIN_PROBE_TIMEOUT_MILLIS = 50;
    public static final int MAX_PROBE_TIMEOUT_MILLIS = 30000;
    private static final int PROCESS_GRACE_MILLIS = 2000;
    private static final long POLL_INTERVAL_MILLIS = 20L;

    public static final Set<String> VALID_OUTCOMES = new HashSet<>(Arrays.asList(
            "connected", "refused", "timeout", "no_route", "send_failed",
            "answer", "refused_dns", "servfail", "timeout_dns",
            "unexpected_answer", "unexpected_response"));

    public enum State {
        UNINITIALIZED, READY, UNAVAILABLE
    }

    public static final class HelperResult {
        public final String outcome;
        public final Long latencyMs;
        public final List<String> addresses;
        public final String error;
        public final boolean timedOut;
        public final int exitCode;

        public HelperResult(String outcome, Long latencyMs, List<String> addresses,
                            String error, boolean timedOut, int exitCode) {
            this.outcome = outcome;
            this.latencyMs = latencyMs;
            this.addresses = addresses != null ? addresses : new ArrayList<>();
            this.error = error;
            this.timedOut = timedOut;
            this.exitCode = exitCode;
        }

        public boolean isSuccess() {
            return error == null && outcome != null;
        }

        public static HelperResult error(String error, boolean timedOut, int exitCode) {
            return new HelperResult(null, null, null, error, timedOut, exitCode);
        }
    }

    private final ScriptRunner scriptRunner;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Object lock = new Object();
    private State state = State.UNINITIALIZED;

    @Inject
    public TorDeviceProbeService(ScriptRunner scriptRunner) {
        this.scriptRunner = scriptRunner;
    }

    public boolean ensureReady() {
        synchronized (lock) {
            if (state == State.READY) {
                return true;
            }
            // Setup failures are not sticky: a transient failure is retried
            // on the next explicit use (TOR_PROBE / probe).
            HelperResult result = runHelper(commandWithArgs(CMD_SETUP), SETUP_TIMEOUT_MILLIS);
            if (result.isSuccess() && "setup_ok".equals(result.outcome)) {
                state = State.READY;
                return true;
            }
            state = State.UNAVAILABLE;
            log.warn("Device-bound Tor probe helper unavailable: {}",
                    result.error != null ? result.error : "setup_failed");
            return false;
        }
    }

    public boolean isAvailable() {
        synchronized (lock) {
            return state == State.READY;
        }
    }

    public State getState() {
        synchronized (lock) {
            return state;
        }
    }

    public HelperResult probeV4(String srcIp, String dstIp, int port, int timeoutMillis, String mode) {
        return probe("v4", srcIp, dstIp, port, timeoutMillis, mode);
    }

    public HelperResult probeV6(String srcIp, String dstIp, int port, int timeoutMillis, String mode) {
        return probe("v6", srcIp, dstIp, port, timeoutMillis, mode);
    }

    private HelperResult probe(String family, String srcIp, String dstIp, int port,
                               int timeoutMillis, String mode) {
        synchronized (lock) {
            if (!validProbeArguments(family, srcIp, dstIp, port, timeoutMillis, mode)) {
                return HelperResult.error("invalid_arguments", false, 2);
            }
            if (!ensureReady()) {
                return HelperResult.error("helper_unavailable", false, -1);
            }
            String command = "v4".equals(family) ? CMD_PROBE_V4 : CMD_PROBE_V6;
            String[] args = { command, srcIp, dstIp, Integer.toString(port),
                    Integer.toString(timeoutMillis), mode };
            HelperResult raw = runHelper(args, timeoutMillis + PROCESS_GRACE_MILLIS);
            if (raw.error != null) {
                return raw;
            }
            if ("setup_ok".equals(raw.outcome)) {
                return HelperResult.error("invalid_output", false, raw.exitCode);
            }
            return raw;
        }
    }

    public void teardown() {
        synchronized (lock) {
            try {
                runHelper(commandWithArgs(CMD_TEARDOWN), TEARDOWN_TIMEOUT_MILLIS);
            } catch (RuntimeException e) {
                log.warn("Device-bound Tor probe teardown failed: {}", e.getClass().getSimpleName());
            } finally {
                state = State.UNINITIALIZED;
            }
        }
    }

    @SubSystemInit
    public void init() {
        // Reconcile stale netns/veth/route/neighbor artifacts from a crashed
        // previous process at startup (best effort; setup remains lazy).
        synchronized (lock) {
            try {
                runHelper(commandWithArgs(CMD_TEARDOWN), TEARDOWN_TIMEOUT_MILLIS);
            } catch (RuntimeException ignored) {
                // Missing helper must not fail subsystem startup.
            }
            state = State.UNINITIALIZED;
        }
    }

    @SubSystemShutdown
    public void shutdown() {
        teardown();
    }

    public static boolean validProbeArguments(String family, String srcIp, String dstIp,
                                              int port, int timeoutMillis, String mode) {
        if (!"v4".equals(family) && !"v6".equals(family)) {
            return false;
        }
        if (port < 1 || port > 65535) {
            return false;
        }
        if (timeoutMillis < MIN_PROBE_TIMEOUT_MILLIS || timeoutMillis > MAX_PROBE_TIMEOUT_MILLIS) {
            return false;
        }
        if (!MODE_DNS.equals(mode) && !MODE_TCP.equals(mode)) {
            return false;
        }
        if (MODE_DNS.equals(mode) && port != 53) {
            return false;
        }
        if (MODE_TCP.equals(mode) && port != 443) {
            return false;
        }
        if (srcIp == null || dstIp == null) {
            return false;
        }
        try {
            if ("v4".equals(family)) {
                Ip4Address.parse(srcIp);
                Ip4Address.parse(dstIp);
            } else {
                Ip6Address.parse(srcIp);
                Ip6Address.parse(dstIp);
            }
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static String[] commandWithArgs(String... args) {
        return args;
    }

    private HelperResult runHelper(String[] args, long timeoutMillis) {
        long deadline = System.nanoTime()
                + Math.max(1L, timeoutMillis) * 1_000_000L;
        LoggingProcess process = null;
        try {
            process = scriptRunner.startScript(SCRIPT_NAME, args);
            while (process.isAlive()) {
                if (System.nanoTime() >= deadline) {
                    stopProcess(process);
                    return HelperResult.error("timeout", true, -1);
                }
                try {
                    Thread.sleep(POLL_INTERVAL_MILLIS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    stopProcess(process);
                    return HelperResult.error("interrupted", true, -1);
                }
            }
            int exitCode = process.waitFor();
            List<String> lines = drainStdout(process);
            JsonNode json = parseLastJsonLine(lines);
            if (json == null) {
                if (exitCode == 124 || exitCode == 137) {
                    return HelperResult.error("timeout", true, exitCode);
                }
                return HelperResult.error(exitCode != 0 ? "helper_failed" : "invalid_output", false, exitCode);
            }
            if (CMD_SETUP.equals(args[0])) {
                if (exitCode == 0 && json.path("ok").asBoolean(false)
                        && json.path("selftest").asBoolean(false)) {
                    return new HelperResult("setup_ok", null, null, null, false, exitCode);
                }
                return HelperResult.error(errorToken(json, "setup_failed"), exitCode == 124, exitCode);
            }
            if (CMD_TEARDOWN.equals(args[0])) {
                if (exitCode == 0 && json.path("ok").asBoolean(false)) {
                    return new HelperResult("teardown_ok", null, null, null, false, exitCode);
                }
                return HelperResult.error(errorToken(json, "teardown_failed"), false, exitCode);
            }
            String outcome = json.path("result").asText(null);
            if (outcome != null && VALID_OUTCOMES.contains(outcome) && !json.has("error")) {
                Long latency = json.has("latencyMs") && json.get("latencyMs").isNumber()
                        ? json.get("latencyMs").asLong() : null;
                List<String> addresses = new ArrayList<>();
                if (json.has("addresses") && json.get("addresses").isArray()) {
                    for (JsonNode address : json.get("addresses")) {
                        if (address.isTextual() && address.asText().length() <= 64) {
                            addresses.add(address.asText());
                        }
                    }
                }
                return new HelperResult(outcome, latency, addresses, null, false, exitCode);
            }
            if (exitCode == 124 || exitCode == 137) {
                return HelperResult.error("timeout", true, exitCode);
            }
            if (json.has("error")) {
                return HelperResult.error(errorToken(json, "helper_failed"), false, exitCode);
            }
            return HelperResult.error("invalid_output", false, exitCode);
        } catch (IOException e) {
            return HelperResult.error("helper_unavailable", false, -1);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (process != null) {
                stopProcess(process);
            }
            return HelperResult.error("interrupted", true, -1);
        } catch (RuntimeException e) {
            if (process != null) {
                stopProcess(process);
            }
            log.warn("Device-bound Tor probe helper failure: {}", e.getClass().getSimpleName());
            return HelperResult.error("helper_failed", false, -1);
        }
    }

    private void stopProcess(LoggingProcess process) {
        try {
            scriptRunner.stopScript(process);
        } catch (IOException | InterruptedException | RuntimeException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn("Could not stop device-bound Tor probe helper: {}", e.getClass().getSimpleName());
        }
    }

    private static List<String> drainStdout(LoggingProcess process) {
        List<String> lines = new ArrayList<>();
        String line;
        int guard = 0;
        while ((line = process.pollStdout()) != null && guard++ < 64) {
            if (!line.trim().isEmpty()) {
                lines.add(line.trim());
            }
        }
        return lines;
    }

    private JsonNode parseLastJsonLine(List<String> lines) {
        for (int i = lines.size() - 1; i >= 0; i--) {
            String line = lines.get(i);
            if (!line.startsWith("{")) {
                continue;
            }
            try {
                JsonNode node = objectMapper.readTree(line);
                if (node != null && node.isObject()) {
                    return node;
                }
            } catch (IOException ignored) {
                // try earlier line
            }
        }
        return null;
    }

    private static String errorToken(JsonNode json, String fallback) {
        String raw = json != null ? json.path("error").asText(null) : null;
        if (raw == null || raw.isEmpty()) {
            return fallback;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
        if (normalized.length() > 40) {
            normalized = normalized.substring(0, 40);
        }
        return normalized.isEmpty() ? fallback : normalized;
    }
}
