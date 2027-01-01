package org.eblocker.server.common.diagnostics;

import org.eblocker.server.common.util.StartRecordingRequestData;
import org.eblocker.server.http.service.RecordingService;
import org.eblocker.server.http.web.exception.BadRequestException;

import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * P2 (#98) adapter of the existing manual recording (pcap) feature to the F3
 * run lifecycle. Real time/size limits are passed to RecordingService
 * unchanged; Beenden/Abbrechen/expiry stop the recording through the existing
 * single-active-recording lifecycle (one MANUAL_RECORDING run globally).
 *
 * <p>The run is bound to the recording identity returned by
 * {@link RecordingService#getRecordingSnapshot()} at start. Stops only affect
 * that owned recording ({@link RecordingService#stopRecordingIfMatches(String)}),
 * and a legacy/external stop or a newer recording causes the RUNNING run to
 * reconcile to COMPLETED/stoppedExternally on read without touching the newer
 * recording.
 */
class DoctorManualRecordingToolRunner implements DiagnosticToolRunnerV2 {

    static final String STATUS_PATH = "/api/adminconsole/recording/status";
    static final String RESULT_PATH = "/api/adminconsole/recording/result";
    private static final int MAX_SIZE_LIMIT_MB = DiagnosticToolParams.MAX_SIZE_LIMIT_MB;

    private final RecordingService recordingService;
    private final Clock clock;
    private final int defaultSizeLimitMb;
    private final ConcurrentHashMap<String, RecordingSession> sessions = new ConcurrentHashMap<>();

    DoctorManualRecordingToolRunner(RecordingService recordingService,
                                    Clock clock,
                                    int defaultSizeLimitMb) {
        this.recordingService = recordingService;
        this.clock = clock;
        int safeDefault = defaultSizeLimitMb > 0 ? defaultSizeLimitMb : 100;
        this.defaultSizeLimitMb = Math.max(1, Math.min(MAX_SIZE_LIMIT_MB, safeDefault));
    }

    @Override
    public void onStartWithParams(DiagnosticRun run, Map<String, Object> params) {
        String deviceId = run.getDeviceId();
        if (deviceId == null || deviceId.trim().isEmpty()) {
            throw new BadRequestException(DiagnosticRunService.ERROR_DEVICE_REQUIRED);
        }
        long durationSeconds = durationSeconds(run);
        int timeLimit = (int) Math.max(1L, Math.min(Integer.MAX_VALUE, durationSeconds));
        int sizeLimit = defaultSizeLimitMb;
        if (params != null && params.containsKey(DiagnosticToolParams.SIZE_LIMIT)) {
            sizeLimit = DiagnosticToolParams.parseSizeLimit(params.get(DiagnosticToolParams.SIZE_LIMIT),
                    defaultSizeLimitMb);
        }
        // Start and identity binding happen in one synchronized service call;
        // a legacy stop/start cannot interleave and adopt a newer recording.
        RecordingService.RecordingSnapshot snapshot = recordingService.startRecording(
                new StartRecordingRequestData("start", deviceId, timeLimit, sizeLimit));
        if (snapshot == null) {
            if (recordingService.getRecordingStatus()) {
                throw new DiagnosticRunConflictException(
                        DiagnosticRunService.ERROR_CONFLICT_MANUAL_RECORDING, null, "manualRecording");
            }
            throw new IllegalStateException("Manual recording could not be started");
        }
        String recordingId = snapshot.isActive() ? snapshot.getRecordingId() : null;
        RecordingSession session = new RecordingSession(deviceId, timeLimit, sizeLimit, recordingId);
        sessions.put(run.getId(), session);
        Map<String, Object> result = baseResult(session);
        result.put("state", "recording");
        result.put("recordingActive", true);
        result.put("startedAt", run.getStartedAt() != null ? run.getStartedAt().toString()
                : clock.instant().toString());
        result.put("abortSupported", false);
        if (recordingId != null) {
            result.put("recordingId", recordingId);
        }
        run.setResult(result);
        run.setResultLinks(links());
        run.setResultAvailable(true);
    }

    @Override
    public void onSync(DiagnosticRun run, DiagnosticRunControl control) {
        RecordingSession session = sessions.get(run.getId());
        if (session == null) {
            return;
        }
        RecordingService.RecordingSnapshot snapshot = safeSnapshot();
        if (snapshot == null) {
            return;
        }
        if (!snapshot.isActive()) {
            sessions.remove(run.getId(), session);
            Map<String, Object> result = merge(run.getResult(), baseResult(session));
            result.put("state", "stopped");
            result.put("recordingActive", false);
            result.put("stopped", false);
            result.put("stoppedExternally", true);
            result.put("stopReason", "external");
            result.put("stoppedAt", clock.instant().toString());
            result.put("abortSupported", false);
            control.complete(result, links());
            return;
        }
        if (session.recordingId != null && !session.recordingId.equals(snapshot.getRecordingId())) {
            sessions.remove(run.getId(), session);
            Map<String, Object> result = merge(run.getResult(), baseResult(session));
            result.put("state", "stopped");
            result.put("recordingActive", false);
            result.put("stopped", false);
            result.put("stoppedExternally", true);
            result.put("superseded", true);
            result.put("otherRecordingActive", true);
            result.put("stopReason", "external");
            result.put("stoppedAt", clock.instant().toString());
            result.put("abortSupported", false);
            control.complete(result, links());
            return;
        }
        // Enforce recording time/size limits during the run without relying on
        // legacy /recording/status polling.
        String limit;
        try {
            limit = recordingService.enforceRecordingLimit();
        } catch (RuntimeException e) {
            limit = null;
        }
        if (limit != null) {
            sessions.remove(run.getId(), session);
            Map<String, Object> result = merge(run.getResult(), baseResult(session));
            result.put("state", "stopped");
            result.put("recordingActive", false);
            result.put("stopped", true);
            result.put("stopAttempted", true);
            result.put("stopReason", "limit");
            result.put("limitReached", true);
            result.put("limitReason", limit);
            result.put("stoppedAt", clock.instant().toString());
            result.put("abortSupported", false);
            control.complete(result, links());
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
        // Only stop an interrupted recording when it still matches the run's
        // recorded identity; never kill a newer recording after a restart.
        stop(run, "interrupt");
    }

    private void stop(DiagnosticRun run, String reason) {
        RecordingSession session = sessions.remove(run.getId());
        Map<String, Object> result = new LinkedHashMap<>();
        if (run.getResult() != null) {
            result.putAll(run.getResult());
        }
        if (session != null) {
            result.putAll(baseResult(session));
        } else if (run.getDeviceId() != null) {
            result.put("deviceId", run.getDeviceId());
        }
        String expectedRecordingId = session != null && session.recordingId != null
                ? session.recordingId : stringResult(run.getResult(), "recordingId");
        RecordingService.RecordingSnapshot snapshot = safeSnapshot();
        boolean stopAttempted = false;
        boolean stopped = false;
        boolean skipped = false;
        String skipReason = null;
        if (snapshot == null) {
            // Compatibility path for services without ownership API (test mocks):
            // best-effort stop when this run had an active session.
            if (session != null && !Boolean.FALSE.equals(run.getResult() == null
                    ? null : run.getResult().get("recordingActive"))) {
                recordingService.recordingStartStop(
                        new StartRecordingRequestData("stop", run.getDeviceId(), 0, 0));
                stopAttempted = true;
                stopped = true;
            }
        } else if (!snapshot.isActive()) {
            if ("interrupt".equals(reason)) {
                // Startup recovery after an icapserver restart: the fresh
                // RecordingService state is empty, but a detached recording
                // process may still be running (/var/run/recording.pid).
                // Detect it via recording_status and stop it (safe/idempotent).
                boolean orphanRunning;
                try {
                    orphanRunning = recordingService.getRecordingStatus();
                } catch (RuntimeException e) {
                    orphanRunning = false;
                }
                if (orphanRunning) {
                    recordingService.recordingStartStop(
                            new StartRecordingRequestData("stop", run.getDeviceId(), 0, 0));
                    stopAttempted = true;
                    stopped = true;
                    result.put("orphanCleanup", true);
                } else {
                    skipped = true;
                    skipReason = "already_stopped";
                    result.put("stoppedExternally", true);
                }
            } else {
                skipped = true;
                skipReason = "already_stopped";
                result.put("stoppedExternally", true);
            }
        } else if (expectedRecordingId != null && expectedRecordingId.equals(snapshot.getRecordingId())) {
            stopAttempted = true;
            stopped = recordingService.stopRecordingIfMatches(expectedRecordingId);
            if (!stopped) {
                RecordingService.RecordingSnapshot after = safeSnapshot();
                if (after == null || !after.isActive()
                        || !expectedRecordingId.equals(after.getRecordingId())) {
                    skipped = true;
                    skipReason = "already_stopped";
                    result.put("stoppedExternally", true);
                } else {
                    skipped = true;
                    skipReason = "stop_failed";
                }
            }
        } else {
            skipped = true;
            if (expectedRecordingId == null) {
                skipReason = "ownership_unknown";
            } else {
                skipReason = "ownership_mismatch";
                result.put("otherRecordingActive", true);
            }
        }
        result.put("state", "stopped");
        result.put("recordingActive", false);
        result.put("stopped", stopped);
        if (stopAttempted) {
            result.put("stopAttempted", true);
        }
        if (skipped) {
            result.put("stopSkipped", true);
            result.put("stopSkippedReason", skipReason);
        }
        result.put("stopReason", reason);
        result.put("stoppedAt", clock.instant().toString());
        result.put("abortSupported", false);
        if ("cancel".equals(reason)) {
            result.put("aborted", true);
            result.put("incomplete", true);
        } else if ("expire".equals(reason)) {
            result.put("expired", true);
        } else if ("interrupt".equals(reason)) {
            result.put("interrupted", true);
        }
        run.setResult(result);
        run.setResultLinks(links());
        run.setResultAvailable(true);
    }

    private RecordingService.RecordingSnapshot safeSnapshot() {
        try {
            return recordingService.getRecordingSnapshot();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String stringResult(Map<String, Object> result, String key) {
        if (result == null) {
            return null;
        }
        Object value = result.get(key);
        return value instanceof String && !((String) value).trim().isEmpty() ? (String) value : null;
    }

    private static long durationSeconds(DiagnosticRun run) {
        if (run.getStartedAt() == null || run.getEndsAt() == null) {
            return 1L;
        }
        return Math.max(1L, Duration.between(run.getStartedAt(), run.getEndsAt()).getSeconds());
    }

    private static Map<String, Object> baseResult(RecordingSession session) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("deviceId", session.deviceId);
        result.put("timeLimitSeconds", session.timeLimitSeconds);
        result.put("sizeLimitMb", session.sizeLimitMb);
        if (session.recordingId != null) {
            result.put("recordingId", session.recordingId);
        }
        return result;
    }

    private static Map<String, Object> merge(Map<String, Object> existing, Map<String, Object> update) {
        Map<String, Object> merged = new LinkedHashMap<>();
        if (existing != null) {
            merged.putAll(existing);
        }
        if (update != null) {
            merged.putAll(update);
        }
        return merged;
    }

    private static Map<String, String> links() {
        Map<String, String> links = new LinkedHashMap<>();
        links.put("status", STATUS_PATH);
        links.put("result", RESULT_PATH);
        return links;
    }

    private static final class RecordingSession {
        private final String deviceId;
        private final int timeLimitSeconds;
        private final int sizeLimitMb;
        private final String recordingId;

        private RecordingSession(String deviceId, int timeLimitSeconds, int sizeLimitMb, String recordingId) {
            this.deviceId = deviceId;
            this.timeLimitSeconds = timeLimitSeconds;
            this.sizeLimitMb = sizeLimitMb;
            this.recordingId = recordingId;
        }
    }
}
