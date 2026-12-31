package org.eblocker.server.http.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SslUndoResponse {
    private String auditId;
    private String action;
    private String targetId;
    private boolean undone;

    public SslUndoResponse() {
    }

    public SslUndoResponse(String auditId, String action, String targetId, boolean undone) {
        this.auditId = auditId;
        this.action = action;
        this.targetId = targetId;
        this.undone = undone;
    }

    public String getAuditId() { return auditId; }
    public void setAuditId(String auditId) { this.auditId = auditId; }
    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }
    public String getTargetId() { return targetId; }
    public void setTargetId(String targetId) { this.targetId = targetId; }
    public boolean isUndone() { return undone; }
    public void setUndone(boolean undone) { this.undone = undone; }
}
