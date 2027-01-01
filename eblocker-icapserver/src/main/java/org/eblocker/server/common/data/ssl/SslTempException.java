package org.eblocker.server.common.data.ssl;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SslTempException {
    public enum Scope { ALL_DEVICES, DEVICES }
    public enum State { ACTIVE, EXPIRED, REVOKED }

    private String id;
    private String host;
    private Scope scope = Scope.ALL_DEVICES;
    private List<String> deviceIds = new ArrayList<>();
    private Instant createdAt;
    private Instant expiresAt;
    private State state = State.ACTIVE;
    private String source;
    private String createdBy;
    private Instant revokedAt;
    private String auditId;

    public SslTempException() {
    }

    public SslTempException copy() {
        SslTempException copy = new SslTempException();
        copy.id = id;
        copy.host = host;
        copy.scope = scope;
        copy.deviceIds = deviceIds == null ? new ArrayList<>() : new ArrayList<>(deviceIds);
        copy.createdAt = createdAt;
        copy.expiresAt = expiresAt;
        copy.state = state;
        copy.source = source;
        copy.createdBy = createdBy;
        copy.revokedAt = revokedAt;
        copy.auditId = auditId;
        return copy;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getHost() { return host; }
    public void setHost(String host) { this.host = host; }
    public Scope getScope() { return scope; }
    public void setScope(Scope scope) { this.scope = scope == null ? Scope.ALL_DEVICES : scope; }
    public List<String> getDeviceIds() { return deviceIds == null ? new ArrayList<>() : new ArrayList<>(deviceIds); }
    public void setDeviceIds(List<String> deviceIds) { this.deviceIds = deviceIds == null ? new ArrayList<>() : new ArrayList<>(deviceIds); }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
    public State getState() { return state; }
    public void setState(State state) { this.state = state == null ? State.ACTIVE : state; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
    public Instant getRevokedAt() { return revokedAt; }
    public void setRevokedAt(Instant revokedAt) { this.revokedAt = revokedAt; }
    public String getAuditId() { return auditId; }
    public void setAuditId(String auditId) { this.auditId = auditId; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SslTempException that)) return false;
        return scope == that.scope && state == that.state && Objects.equals(id, that.id)
                && Objects.equals(host, that.host) && Objects.equals(deviceIds, that.deviceIds)
                && Objects.equals(createdAt, that.createdAt) && Objects.equals(expiresAt, that.expiresAt)
                && Objects.equals(source, that.source) && Objects.equals(createdBy, that.createdBy)
                && Objects.equals(revokedAt, that.revokedAt) && Objects.equals(auditId, that.auditId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, host, scope, deviceIds, createdAt, expiresAt, state, source,
                createdBy, revokedAt, auditId);
    }
}
