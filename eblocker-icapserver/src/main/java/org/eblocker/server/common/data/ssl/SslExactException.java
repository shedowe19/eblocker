package org.eblocker.server.common.data.ssl;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.Objects;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SslExactException {
    private String id;
    private String host;
    private String label;
    private String createdBy;
    private Instant createdAt;
    private boolean enabled = true;
    private String auditId;

    public SslExactException() {
    }

    public SslExactException copy() {
        SslExactException copy = new SslExactException();
        copy.id = id;
        copy.host = host;
        copy.label = label;
        copy.createdBy = createdBy;
        copy.createdAt = createdAt;
        copy.enabled = enabled;
        copy.auditId = auditId;
        return copy;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getHost() { return host; }
    public void setHost(String host) { this.host = host; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getAuditId() { return auditId; }
    public void setAuditId(String auditId) { this.auditId = auditId; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SslExactException that)) return false;
        return enabled == that.enabled && Objects.equals(id, that.id) && Objects.equals(host, that.host)
                && Objects.equals(label, that.label) && Objects.equals(createdBy, that.createdBy)
                && Objects.equals(createdAt, that.createdAt) && Objects.equals(auditId, that.auditId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, host, label, createdBy, createdAt, enabled, auditId);
    }
}
