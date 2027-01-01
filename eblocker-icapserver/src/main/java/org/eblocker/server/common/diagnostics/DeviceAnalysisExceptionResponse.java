package org.eblocker.server.common.diagnostics;

/**
 * Response for exception state/mutations: the refreshed run plus the
 * exception (banner data: target, deviceId, endsAt) and resolved device name.
 */
public class DeviceAnalysisExceptionResponse {

    private DiagnosticRun run;
    private DeviceAnalysisException exception;
    private String deviceName;

    public DeviceAnalysisExceptionResponse() {
    }

    public DeviceAnalysisExceptionResponse(DiagnosticRun run, DeviceAnalysisException exception, String deviceName) {
        this.run = run;
        this.exception = exception;
        this.deviceName = deviceName;
    }

    public DiagnosticRun getRun() {
        return run;
    }

    public void setRun(DiagnosticRun run) {
        this.run = run;
    }

    public DeviceAnalysisException getException() {
        return exception;
    }

    public void setException(DeviceAnalysisException exception) {
        this.exception = exception;
    }

    public String getDeviceName() {
        return deviceName;
    }

    public void setDeviceName(String deviceName) {
        this.deviceName = deviceName;
    }
}
