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
        boolean started = recordingService.recordingStartStop(
                new StartRecordingRequestData("start", deviceId, timeLimit, sizeLimit));
        if (!started) {
            if (recordingService.getRecordingStatus()) {
                throw new DiagnosticRunConflictException(
                        DiagnosticRunService.ERROR_CONFLICT_MANUAL_RECORDING, null, "manualRecording");
            }
            throw new IllegalStateException("Manual recording could not be started");
        }
        RecordingSession session = new RecordingSession(deviceId, timeLimit, sizeLimit);
        sessions.put(run.getId(), session);
        Map<String, Object> result = baseResult(session);
        result.put("state", "recording");
        result.put("recordingActive", true);
        result.put("startedAt", run.getStartedAt() != null ? run.getStartedAt().toString()
                : clock.instant().toString());
        result.put("abortSupported", false);
        run.setResult(result);
        run.setResultLinks(links());
        run.setResultAvailable(true);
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
        // After an icapserver restart an interrupted manual recording run must
        // not leave an orphan capture process behind.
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
        } else {
            result.put("deviceId", run.getDeviceId());
        }
        boolean wasRecording = session != null || result.get("recordingActive") != Boolean.FALSE;
        if (wasRecording) {
            recordingService.recordingStartStop(
                    new StartRecordingRequestData("stop", run.getDeviceId(), 0, 0));
        }
        result.put("state", "stopped");
        result.put("recordingActive", false);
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
        return result;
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

        private RecordingSession(String deviceId, int timeLimitSeconds, int sizeLimitMb) {
            this.deviceId = deviceId;
            this.timeLimitSeconds = timeLimitSeconds;
            this.sizeLimitMb = sizeLimitMb;
        }
    }
}
