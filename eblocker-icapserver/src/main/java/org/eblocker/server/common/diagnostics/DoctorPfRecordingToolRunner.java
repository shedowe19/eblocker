package org.eblocker.server.common.diagnostics;

import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.recorder.DomainRequestRecorder;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.web.exception.BadRequestException;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * P2 (#98) active-state backing for the per-device personal firewall domain
 * recording. The existing per-device toggle (Device.domainRecordingEnabled) is
 * preserved: starting a run enables or adopts it, ending/cancelling a run
 * switches it off, and the unbounded nature is flagged explicitly.
 *
 * <p>Expiry of the bounded F3 run window deliberately does not toggle the
 * legacy setting off (the recording "runs until switched off"); the run result
 * reports {@code stillEnabled}, {@code unbounded=true} and
 * {@code runsUntilDisabled=true}.
 */
class DoctorPfRecordingToolRunner implements DiagnosticToolRunnerV2 {

    private final DeviceService deviceService;
    private final DomainRequestRecorder recorder;
    private final Clock clock;
    private final ConcurrentHashMap<String, PfSession> sessions = new ConcurrentHashMap<>();

    DoctorPfRecordingToolRunner(DeviceService deviceService,
                                DomainRequestRecorder recorder,
                                Clock clock) {
        this.deviceService = deviceService;
        this.recorder = recorder;
        this.clock = clock;
    }

    @Override
    public void onStartWithParams(DiagnosticRun run, Map<String, Object> params) {
        String deviceId = run.getDeviceId();
        if (deviceId == null || deviceId.trim().isEmpty()) {
            throw new BadRequestException(DiagnosticRunService.ERROR_DEVICE_REQUIRED);
        }
        Device device = deviceService.getDeviceById(deviceId);
        if (device == null) {
            throw new BadRequestException(DiagnosticRunService.ERROR_INVALID_DEVICE);
        }
        boolean adopted = device.isDomainRecordingEnabled();
        if (!adopted) {
            device.setDomainRecordingEnabled(true);
            deviceService.updateDevice(device);
        }
        PfSession session = new PfSession(deviceId, adopted);
        sessions.put(run.getId(), session);
        Map<String, Object> result = baseResult(session);
        result.put("enabled", true);
        result.put("recordingActive", true);
        result.put("state", "recording");
        result.put("adopted", adopted);
        result.put("unbounded", true);
        result.put("runsUntilDisabled", true);
        result.put("unboundedReason", "until_disabled");
        result.put("abortSupported", false);
        result.put("startedAt", run.getStartedAt() != null ? run.getStartedAt().toString()
                : clock.instant().toString());
        putRecordingRange(result, deviceId);
        run.setResult(result);
        run.setResultAvailable(true);
    }

    @Override
    public void onSync(DiagnosticRun run, DiagnosticRunControl control) {
        PfSession session = sessions.get(run.getId());
        if (session == null) {
            return;
        }
        Device device = deviceService.getDeviceById(session.deviceId);
        if (device == null || !device.isDomainRecordingEnabled()) {
            sessions.remove(run.getId(), session);
            Map<String, Object> result = merge(run.getResult(), baseResult(session));
            result.put("enabled", false);
            result.put("recordingActive", false);
            result.put("stoppedExternally", true);
            result.put("stoppedAt", clock.instant().toString());
            result.put("unbounded", true);
            result.put("runsUntilDisabled", true);
            result.put("unboundedReason", "until_disabled");
            control.complete(result, null);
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
        PfSession session = sessions.remove(run.getId());
        String deviceId = session != null ? session.deviceId : run.getDeviceId();
        Device device = deviceId != null ? deviceService.getDeviceById(deviceId) : null;
        boolean stillEnabled = device != null && device.isDomainRecordingEnabled();
        Map<String, Object> result = baseResult(session, deviceId);
        result = merge(run.getResult(), result);
        result.put("enabled", stillEnabled);
        result.put("recordingActive", stillEnabled);
        result.put("stillEnabled", stillEnabled);
        result.put("runExpired", true);
        result.put("unbounded", true);
        result.put("runsUntilDisabled", true);
        result.put("unboundedReason", "until_disabled");
        result.put("abortSupported", false);
        if (stillEnabled) {
            putRecordingRange(result, deviceId);
        }
        run.setResult(result);
        run.setResultAvailable(true);
    }

    @Override
    public void onInterrupt(DiagnosticRun run) {
        PfSession session = sessions.remove(run.getId());
        String deviceId = session != null ? session.deviceId : run.getDeviceId();
        Device device = deviceId != null ? deviceService.getDeviceById(deviceId) : null;
        boolean stillEnabled = device != null && device.isDomainRecordingEnabled();
        Map<String, Object> result = merge(run.getResult(), baseResult(session, deviceId));
        result.put("enabled", stillEnabled);
        result.put("recordingActive", stillEnabled);
        result.put("stillEnabled", stillEnabled);
        result.put("interrupted", true);
        result.put("unbounded", true);
        result.put("runsUntilDisabled", true);
        result.put("unboundedReason", "until_disabled");
        result.put("abortSupported", false);
        run.setResult(result);
        run.setResultAvailable(true);
    }

    private void stop(DiagnosticRun run, String reason) {
        PfSession session = sessions.remove(run.getId());
        String deviceId = session != null ? session.deviceId : run.getDeviceId();
        Device device = deviceId != null ? deviceService.getDeviceById(deviceId) : null;
        boolean stopped = false;
        if (device != null && device.isDomainRecordingEnabled()) {
            device.setDomainRecordingEnabled(false);
            deviceService.updateDevice(device);
            stopped = true;
        }
        Map<String, Object> result = merge(run.getResult(), baseResult(session, deviceId));
        result.put("enabled", false);
        result.put("recordingActive", false);
        result.put("stopped", stopped);
        result.put("stopReason", reason);
        result.put("stoppedAt", clock.instant().toString());
        result.put("unbounded", true);
        result.put("runsUntilDisabled", true);
        result.put("unboundedReason", "until_disabled");
        result.put("abortSupported", false);
        if ("cancel".equals(reason)) {
            result.put("aborted", true);
            result.put("incomplete", true);
        } else if ("expire".equals(reason)) {
            result.put("expired", true);
        }
        run.setResult(result);
        run.setResultAvailable(true);
    }

    private void putRecordingRange(Map<String, Object> result, String deviceId) {
        if (recorder == null || deviceId == null) {
            return;
        }
        try {
            java.time.Instant start = recorder.getRecordingStart(deviceId);
            java.time.Instant end = recorder.getRecordingEnd(deviceId);
            if (start != null) {
                result.put("recordingStart", start.toString());
            }
            if (end != null) {
                result.put("recordingEnd", end.toString());
            }
        } catch (RuntimeException ignored) {
            // active-state metadata is best effort; do not fail the run
        }
    }

    private static Map<String, Object> baseResult(PfSession session) {
        return baseResult(session, session != null ? session.deviceId : null);
    }

    private static Map<String, Object> baseResult(PfSession session, String deviceId) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (deviceId != null) {
            result.put("deviceId", deviceId);
        }
        if (session != null) {
            result.put("adopted", session.adopted);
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

    private static final class PfSession {
        private final String deviceId;
        private final boolean adopted;

        private PfSession(String deviceId, boolean adopted) {
            this.deviceId = deviceId;
            this.adopted = adopted;
        }
    }
}
