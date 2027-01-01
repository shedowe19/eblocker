package org.eblocker.server.common.diagnostics;

import org.eblocker.server.common.recorder.DeviceEventRecorder;
import org.eblocker.server.common.tor.ProbeControl;
import org.eblocker.server.common.tor.TorControlClient;
import org.eblocker.server.common.tor.TorProbeExecution;
import org.eblocker.server.common.tor.TorProbeService;
import org.eblocker.server.http.web.exception.BadRequestException;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;

/**
 * P3 (#92) TOR_PROBE runner. Executes a bounded (≤30 s) path check or the
 * confirmation-gated strict-mode abort check on a worker thread, supports
 * cancel/end/expire via cooperative abort, keeps partial results after
 * abort/timeout and records a content-free TOR summary event when a
 * DEVICE_ANALYSIS capture is active for the device. The strict abort check
 * restores runtime Tor state inside its own finally guard; this runner does
 * not block callbacks while holding the run-service lock.
 */
class TorProbeToolRunner implements DiagnosticToolRunnerV2 {

    private static final String SOURCE = "tor-probe";

    private final DiagnosticRunService runService;
    private final TorProbeService probeService;
    private final DeviceEventRecorder eventRecorder;
    private final Clock clock;
    private final Executor executor;
    private final ConcurrentHashMap<String, Session> sessions = new ConcurrentHashMap<>();
    private final AtomicReference<String> activeStrictAbortRunId = new AtomicReference<>();

    TorProbeToolRunner(DiagnosticRunService runService,
                       TorProbeService probeService,
                       DeviceEventRecorder eventRecorder,
                       Clock clock,
                       Executor executor) {
        this.runService = runService;
        this.probeService = probeService;
        this.eventRecorder = eventRecorder;
        this.clock = clock;
        this.executor = executor;
    }

    @Override
    public void onStartWithParams(DiagnosticRun run, Map<String, Object> params) {
        String mode = TorProbeService.normalizeMode(stringParam(params, DiagnosticToolParams.MODE));
        boolean strict = TorProbeService.MODE_STRICT_ABORT.equals(mode);
        if (strict && !Boolean.TRUE.equals(params == null ? null : params.get(DiagnosticToolParams.CONFIRM))) {
            throw new BadRequestException(DiagnosticRunService.ERROR_INVALID_PARAMS);
        }
        if (strict) {
            String active = activeStrictAbortRunId.get();
            if (active != null || !activeStrictAbortRunId.compareAndSet(null, run.getId())) {
                throw new DiagnosticRunConflictException(DiagnosticRunService.ERROR_CONFLICT_TOR_PROBE,
                        active, "torProbe");
            }
        }
        long deadline = run.getEndsAt() != null
                ? run.getEndsAt().toEpochMilli()
                : clock.millis() + 30_000L;
        ProbeControl control = new ProbeControl(clock, deadline);
        Session session = new Session(run, mode, control, strict);
        sessions.put(run.getId(), session);
        try {
            executor.execute(() -> execute(session));
        } catch (RuntimeException e) {
            sessions.remove(run.getId(), session);
            if (strict) {
                activeStrictAbortRunId.compareAndSet(run.getId(), null);
            }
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

    @Override
    public void onInterrupt(DiagnosticRun run) {
        stop(run, "interrupt");
    }

    private void stop(DiagnosticRun run, String reason) {
        if (run == null || run.getId() == null) {
            return;
        }
        Session session = sessions.get(run.getId());
        if (session == null) {
            return;
        }
        session.control.requestAbort(reason);
        Thread worker = session.workerThread.get();
        if (worker != null && worker != Thread.currentThread()) {
            worker.interrupt();
        }
    }

    private void execute(Session session) {
        session.workerThread.set(Thread.currentThread());
        TorProbeExecution execution = null;
        try {
            TorProbeExecution[] holder = new TorProbeExecution[1];
            TorControlClient.withDeadlineNanos(session.control.getHardDeadlineNanos(), () -> {
                holder[0] = probeService.run(session.runId, session.deviceId, session.mode, session.control);
                return null;
            });
            execution = holder[0];
            Map<String, Object> result = probeService.toResultMap(execution);
            applyAbortFields(session, execution, result);
            recordTorEvent(session, execution);
            Map<String, String> links = links(session.deviceId);
            if (session.control.isAborted()) {
                runService.attachResultToFinishedRun(session.runId, result, links);
            } else if (execution.timedOut || session.control.isTimedOut()) {
                result.put("timedOut", true);
                runService.failRunAsync(session.runId, DiagnosticRunService.ERROR_TIMEOUT, result, links);
            } else if (execution.error != null) {
                runService.failRunAsync(session.runId, DiagnosticRunService.ERROR_FAILED, result, links);
            } else {
                runService.completeRunAsync(session.runId, result, links);
            }
        } catch (Throwable t) {
            Map<String, Object> partial = execution != null
                    ? probeService.toResultMap(execution) : new LinkedHashMap<>();
            partial.put("kind", "tor-probe");
            partial.put("mode", session.mode);
            partial.put("deviceId", session.deviceId);
            partial.put("aborted", session.control.isAborted());
            if (session.control.getAbortReason() != null) {
                partial.put("abortReason", session.control.getAbortReason());
            }
            partial.put("abortSupported", true);
            partial.put("timedOut", session.control.isTimedOut());
            partial.put("error", "execution_failed");
            Map<String, String> links = links(session.deviceId);
            if (session.control.isAborted()) {
                runService.attachResultToFinishedRun(session.runId, partial, links);
            } else if (session.control.isTimedOut()) {
                runService.failRunAsync(session.runId, DiagnosticRunService.ERROR_TIMEOUT, partial, links);
            } else {
                runService.failRunAsync(session.runId, DiagnosticRunService.ERROR_FAILED, partial, links);
            }
        } finally {
            sessions.remove(session.runId, session);
            if (session.strict) {
                activeStrictAbortRunId.compareAndSet(session.runId, null);
            }
            Thread.interrupted();
        }
    }

    private void applyAbortFields(Session session, TorProbeExecution execution, Map<String, Object> result) {
        if (session.control.isAborted()) {
            result.put("aborted", true);
            result.put("abortReason", session.control.getAbortReason());
            result.put("abortSupported", true);
            result.put("incomplete", true);
        }
        if (session.control.isTimedOut() && !session.control.isAborted()) {
            result.put("timedOut", true);
            result.put("aborted", false);
        }
        if (execution != null && execution.error != null) {
            result.put("error", execution.error);
        }
    }

    private void recordTorEvent(Session session, TorProbeExecution execution) {
        if (eventRecorder == null || execution == null || execution.torEventDecision == null) {
            return;
        }
        try {
            eventRecorder.recordTorSummary(session.deviceId, execution.torEventDecision,
                    execution.torEventLatencyMs, SOURCE);
        } catch (RuntimeException ignored) {
            // Event recording is fail-open and must never break the probe result.
        }
    }

    private Map<String, String> links(String deviceId) {
        Map<String, String> links = new LinkedHashMap<>();
        String encoded = deviceId != null
                ? URLEncoder.encode(deviceId, StandardCharsets.UTF_8) : "";
        links.put("tor", TorProbeService.LINK_DOCTOR_TOR_PREFIX + encoded);
        return links;
    }

    private static String stringParam(Map<String, Object> params, String key) {
        Object value = params != null ? params.get(key) : null;
        return value instanceof String ? (String) value : null;
    }

    private static final class Session {
        private final String runId;
        private final String deviceId;
        private final String mode;
        private final ProbeControl control;
        private final boolean strict;
        private final AtomicReference<Thread> workerThread = new AtomicReference<>();

        private Session(DiagnosticRun run, String mode, ProbeControl control, boolean strict) {
            this.runId = run.getId();
            this.deviceId = run.getDeviceId();
            this.mode = mode;
            this.control = control;
            this.strict = strict;
        }
    }
}
