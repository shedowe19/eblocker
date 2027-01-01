package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;
import java.util.Objects;

/**
 * One bounded diagnostic audit record. Contains only action, identifiers and
 * the admin actor reference plus timestamp — never params, labels, origin
 * URLs, domains, content or client IP addresses.
 */
public class DiagnosticAuditEntry {

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant at;

    private String action;
    private String runId;
    private String tool;
    private String deviceId;
    private String adminUser;
    private String adminSession;

    public DiagnosticAuditEntry() {
    }

    public DiagnosticAuditEntry(Instant at, String action, String runId, String tool, String deviceId,
                                String adminUser, String adminSession) {
        this.at = at;
        this.action = action;
        this.runId = runId;
        this.tool = tool;
        this.deviceId = deviceId;
        this.adminUser = adminUser;
        this.adminSession = adminSession;
    }

    public Instant getAt() {
        return at;
    }

    public void setAt(Instant at) {
        this.at = at;
    }

    public String getAction() {
        return action;
    }

    public void setAction(String action) {
        this.action = action;
    }

    public String getRunId() {
        return runId;
    }

    public void setRunId(String runId) {
        this.runId = runId;
    }

    public String getTool() {
        return tool;
    }

    public void setTool(String tool) {
        this.tool = tool;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }

    public String getAdminUser() {
        return adminUser;
    }

    public void setAdminUser(String adminUser) {
        this.adminUser = adminUser;
    }

    public String getAdminSession() {
        return adminSession;
    }

    public void setAdminSession(String adminSession) {
        this.adminSession = adminSession;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof DiagnosticAuditEntry)) {
            return false;
        }
        DiagnosticAuditEntry that = (DiagnosticAuditEntry) o;
        return Objects.equals(at, that.at)
                && Objects.equals(action, that.action)
                && Objects.equals(runId, that.runId)
                && Objects.equals(tool, that.tool)
                && Objects.equals(deviceId, that.deviceId)
                && Objects.equals(adminUser, that.adminUser)
                && Objects.equals(adminSession, that.adminSession);
    }

    @Override
    public int hashCode() {
        return Objects.hash(at, action, runId, tool, deviceId, adminUser, adminSession);
    }
}
