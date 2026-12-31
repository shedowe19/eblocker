package org.eblocker.server.common.diagnostics;

public class DiagnosticRunConflictResponse {

    private String error;
    private String activeRunId;
    private String reason;

    public DiagnosticRunConflictResponse() {
    }

    public DiagnosticRunConflictResponse(String error, String activeRunId, String reason) {
        this.error = error;
        this.activeRunId = activeRunId;
        this.reason = reason;
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }

    public String getActiveRunId() {
        return activeRunId;
    }

    public void setActiveRunId(String activeRunId) {
        this.activeRunId = activeRunId;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }
}
