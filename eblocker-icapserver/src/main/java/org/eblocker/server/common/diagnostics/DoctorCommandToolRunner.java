package org.eblocker.server.common.diagnostics;

import org.eblocker.server.common.developer.DeveloperDnsQueryService;
import org.eblocker.server.common.developer.DeveloperPrivilegedService;
import org.eblocker.server.http.web.exception.BadRequestException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * P2 (#98) execution backing for PING, TRACEROUTE and DNS_QUERY runs.
 * Reuses the existing Developer Mode helpers (no shell interpolation, strict
 * target validation, bounded output) and exposes explicit abort capability
 * markers. Command output remains in run metadata only, never in audit/logs.
 */
class DoctorCommandToolRunner implements DiagnosticToolRunnerV2 {

    static final String ABORT_UNAVAILABLE_MESSAGE_KEY = "adminconsole.diagnostics.abortUnavailable";
    static final int MAX_OUTPUT_CHARS = 64 * 1024;
    private static final long MIN_TIMEOUT_SECONDS = 1L;
    private static final long MAX_TIMEOUT_SECONDS = 120L;

    private final DiagnosticRunService runService;
    private final DeveloperPrivilegedService privilegedService;
    private final DeveloperDnsQueryService dnsQueryService;
    private final Executor executor;
    private final Clock clock;
    private final ConcurrentHashMap<String, Session> sessions = new ConcurrentHashMap<>();

    DoctorCommandToolRunner(DiagnosticRunService runService,
                            DeveloperPrivilegedService privilegedService,
                            DeveloperDnsQueryService dnsQueryService,
                            Executor executor,
                            Clock clock) {
        this.runService = runService;
        this.privilegedService = privilegedService;
        this.dnsQueryService = dnsQueryService;
        this.executor = executor;
        this.clock = clock;
    }

    @Override
    public void onStartWithParams(DiagnosticRun run, Map<String, Object> params) {
        Session session;
        if (DiagnosticToolRegistry.PING.equals(run.getTool())) {
            session = new Session(run, "ping", stringParam(params, DiagnosticToolParams.HOST), null, true);
        } else if (DiagnosticToolRegistry.TRACEROUTE.equals(run.getTool())) {
            session = new Session(run, "traceroute", stringParam(params, DiagnosticToolParams.HOST), null, true);
        } else if (DiagnosticToolRegistry.DNS_QUERY.equals(run.getTool())) {
            String name = stringParam(params, DiagnosticToolParams.NAME);
            Object typeParam = params == null ? null : params.get(DiagnosticToolParams.TYPE);
            String type = DiagnosticToolParams.normalizeDnsType(
                    typeParam instanceof String ? (String) typeParam : null);
            session = new Session(run, "dns", name, type, false);
        } else {
            throw new IllegalArgumentException("Unsupported command tool: " + run.getTool());
        }
        sessions.put(run.getId(), session);
        try {
            executor.execute(() -> execute(session));
        } catch (RuntimeException e) {
            sessions.remove(run.getId(), session);
            throw e;
        }
    }

    @Override
    public void onEnd(DiagnosticRun run) {
        stop(run, "end");
    }

    @Override
    public void onCancel(DiagnosticRun run) {
        stop(run, "cancel");
    }

    @Override
    public void onExpire(DiagnosticRun run) {
        stop(run, "expire");
    }

    private void stop(DiagnosticRun run, String reason) {
        Session session = sessions.get(run.getId());
        if (session == null) {
            return;
        }
        session.abortReason = reason;
        session.stopRequested.set(true);
        if (session.abortSupported) {
            Process process = session.process.get();
            if (process != null) {
                DeveloperPrivilegedService.destroyProcessTree(process);
            }
        }
        Map<String, Object> partial = baseResult(session);
        putAbortFields(partial, session);
        putResult(run, partial);
    }

    private void execute(Session session) {
        DiagnosticRun run = session.run;
        try {
            if (session.stopRequested.get()) {
                Map<String, Object> result = baseResult(session);
                result.put("executed", false);
                putAbortFields(result, session);
                finishAttached(session, result);
                return;
            }
            if ("dns".equals(session.kind)) {
                executeDns(session);
            } else {
                executeCommand(session);
            }
        } finally {
            sessions.remove(run.getId(), session);
        }
    }

    private void executeCommand(Session session) {
        DiagnosticRun run = session.run;
        long timeoutSeconds = effectiveDurationSeconds(run);
        long startedNanos = System.nanoTime();
        DeveloperPrivilegedService.DiagResult diagResult;
        try {
            diagResult = privilegedService.runDiagControlled(session.kind, session.target, timeoutSeconds,
                    process -> {
                        session.process.set(process);
                        if (session.stopRequested.get()) {
                            DeveloperPrivilegedService.destroyProcessTree(process);
                        }
                    });
        } catch (RuntimeException e) {
            Map<String, Object> result = baseResult(session);
            result.put("executed", true);
            result.put("durationMs", elapsedMillis(startedNanos));
            result.put("success", false);
            if (session.stopRequested.get()) {
                putAbortFields(result, session);
                finishAttached(session, result);
            } else {
                result.put("error", "execution_failed");
                finishFailed(session, DiagnosticRunService.ERROR_FAILED, result);
            }
            return;
        }
        String rawOutput = diagResult.getStdout();
        boolean truncated = diagResult.isTruncated() || rawOutput.length() > MAX_OUTPUT_CHARS;
        boolean timedOut = diagResult.isTimedOut() || diagResult.getExitCode() == 124;
        boolean stopped = session.stopRequested.get();
        Map<String, Object> result = baseResult(session);
        result.put("executed", true);
        result.put("output", bound(rawOutput));
        result.put("truncated", truncated);
        result.put("exitCode", diagResult.getExitCode());
        result.put("timedOut", timedOut);
        result.put("durationMs", elapsedMillis(startedNanos));
        result.put("abortSupported", session.abortSupported);
        result.put("abortUnavailable", false);
        result.put("aborted", stopped);
        if (stopped) {
            putAbortFields(result, session);
            finishAttached(session, result);
        } else if (timedOut) {
            result.put("success", false);
            finishFailed(session, DiagnosticRunService.ERROR_TIMEOUT, result);
        } else if (diagResult.getExitCode() != 0 && rawOutput.isEmpty()) {
            result.put("success", false);
            result.put("error", "execution_failed");
            finishFailed(session, DiagnosticRunService.ERROR_FAILED, result);
        } else {
            result.put("success", diagResult.getExitCode() == 0);
            finishCompleted(session, result);
        }
    }

    private void executeDns(Session session) {
        DiagnosticRun run = session.run;
        long startedNanos = System.nanoTime();
        try {
            String rawOutput = dnsQueryService.query(session.target, session.type);
            boolean truncated = rawOutput != null && rawOutput.length() > MAX_OUTPUT_CHARS;
            String output = bound(rawOutput);
            boolean stopped = session.stopRequested.get();
            Map<String, Object> result = baseResult(session);
            result.put("executed", true);
            result.put("output", output);
            result.put("truncated", truncated);
            result.put("success", !stopped && !output.startsWith("error:"));
            result.put("durationMs", elapsedMillis(startedNanos));
            result.put("abortSupported", false);
            result.put("aborted", stopped);
            if (stopped) {
                putAbortFields(result, session);
                finishAttached(session, result);
            } else {
                result.put("abortUnavailable", false);
                finishCompleted(session, result);
            }
        } catch (IllegalArgumentException e) {
            finishDnsFailure(session, startedNanos);
        } catch (RuntimeException e) {
            finishDnsFailure(session, startedNanos);
        }
    }

    private void finishDnsFailure(Session session, long startedNanos) {
        Map<String, Object> result = baseResult(session);
        result.put("executed", true);
        result.put("success", false);
        result.put("durationMs", elapsedMillis(startedNanos));
        result.put("abortSupported", false);
        result.put("abortUnavailable", false);
        result.put("aborted", session.stopRequested.get());
        if (session.stopRequested.get()) {
            putAbortFields(result, session);
            finishAttached(session, result);
        } else {
            result.put("error", "execution_failed");
            finishFailed(session, DiagnosticRunService.ERROR_FAILED, result);
        }
    }

    private void finishCompleted(Session session, Map<String, Object> result) {
        runService.completeRunAsync(session.run.getId(), result, null);
        reconcileStopAfterCallback(session);
    }

    private void finishFailed(Session session, String errorKey, Map<String, Object> result) {
        runService.failRunAsync(session.run.getId(), errorKey, result, null);
        reconcileStopAfterCallback(session);
    }

    private void finishAttached(Session session, Map<String, Object> result) {
        runService.attachResultToFinishedRun(session.run.getId(), result, null);
        reconcileStopAfterCallback(session);
    }

    /**
     * If an end/cancel/expire raced with a completion callback, keep the
     * terminal run's abort marker consistent with the abort reason instead of
     * letting the late completion overwrite {@code aborted}/{@code success}.
     */
    private void reconcileStopAfterCallback(Session session) {
        if (!session.stopRequested.get()) {
            return;
        }
        Map<String, Object> abortFields = new LinkedHashMap<>();
        putAbortFields(abortFields, session);
        runService.attachResultToFinishedRun(session.run.getId(), abortFields, null);
    }

    private static Map<String, Object> baseResult(Session session) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("kind", session.kind);
        if ("dns".equals(session.kind)) {
            result.put("name", session.target);
            result.put("type", session.type);
        } else {
            result.put("host", session.target);
        }
        return result;
    }

    private static void putAbortFields(Map<String, Object> result, Session session) {
        result.put("aborted", true);
        result.put("success", false);
        result.put("abortSupported", session.abortSupported);
        result.put("abortReason", session.abortReason);
        if (session.abortSupported) {
            result.put("abortUnavailable", false);
        } else {
            result.put("abortUnavailable", true);
            result.put("abortMessageKey", ABORT_UNAVAILABLE_MESSAGE_KEY);
        }
    }

    private static void putResult(DiagnosticRun run, Map<String, Object> partial) {
        Map<String, Object> merged = new LinkedHashMap<>();
        if (run.getResult() != null) {
            merged.putAll(run.getResult());
        }
        merged.putAll(partial);
        run.setResult(merged);
        run.setResultAvailable(true);
    }

    private long effectiveDurationSeconds(DiagnosticRun run) {
        if (run.getStartedAt() == null || run.getEndsAt() == null) {
            return MIN_TIMEOUT_SECONDS;
        }
        long seconds = Duration.between(run.getStartedAt(), run.getEndsAt()).getSeconds();
        return Math.max(MIN_TIMEOUT_SECONDS, Math.min(MAX_TIMEOUT_SECONDS, seconds));
    }

    private long elapsedMillis(long startedNanos) {
        return Math.max(0L, (System.nanoTime() - startedNanos) / 1_000_000L);
    }

    private static String bound(String value) {
        if (value == null) {
            return "";
        }
        if (value.length() <= MAX_OUTPUT_CHARS) {
            return value;
        }
        return value.substring(0, MAX_OUTPUT_CHARS);
    }

    private static String stringParam(Map<String, Object> params, String key) {
        Object value = params == null ? null : params.get(key);
        if (!(value instanceof String) || ((String) value).trim().isEmpty()) {
            throw new BadRequestException(DiagnosticRunService.ERROR_INVALID_PARAMS);
        }
        return ((String) value).trim();
    }

    private static final class Session {
        private final DiagnosticRun run;
        private final String kind;
        private final String target;
        private final String type;
        private final boolean abortSupported;
        private final AtomicReference<Process> process = new AtomicReference<>();
        private final AtomicBoolean stopRequested = new AtomicBoolean(false);
        private volatile String abortReason;

        private Session(DiagnosticRun run, String kind, String target, String type, boolean abortSupported) {
            this.run = run;
            this.kind = kind;
            this.target = target;
            this.type = type;
            this.abortSupported = abortSupported;
        }
    }
}
