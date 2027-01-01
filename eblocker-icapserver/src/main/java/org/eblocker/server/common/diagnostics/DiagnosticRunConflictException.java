package org.eblocker.server.common.diagnostics;

import org.eblocker.server.http.web.exception.ConflictException;

public class DiagnosticRunConflictException extends ConflictException {

    private final String activeRunId;
    private final String reason;

    public DiagnosticRunConflictException(String message, String activeRunId, String reason) {
        super(message);
        this.activeRunId = activeRunId;
        this.reason = reason;
    }

    public String getActiveRunId() {
        return activeRunId;
    }

    public String getReason() {
        return reason;
    }
}
