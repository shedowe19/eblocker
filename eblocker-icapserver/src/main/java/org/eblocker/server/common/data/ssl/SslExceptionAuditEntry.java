package org.eblocker.server.common.data.ssl;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SslExceptionAuditEntry {
    private String id;
    private String action;
    private String targetId;
    private String host;
    private List<String> deviceIds = new ArrayList<>();
    private Instant createdAt;
    private String actorRef;
    private Map<String, Object> before;
    private boolean undone;
    private Instant undoneAt;
    private Instant expiresAt;

    public SslExceptionAuditEntry() {
    }

    public SslExceptionAuditEntry copy() {
        SslExceptionAuditEntry copy = new SslExceptionAuditEntry();
        copy.id = id;
        copy.action = action;
        copy.targetId = targetId;
        copy.host = host;
        copy.deviceIds = deviceIds == null ? new ArrayList<>() : new ArrayList<>(deviceIds);
        copy.createdAt = createdAt;
        copy.actorRef = actorRef;
        copy.before = before == null ? null : new LinkedHashMap<>(before);
        copy.undone = undone;
        copy.undoneAt = undoneAt;
        copy.expiresAt = expiresAt;
        return copy;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }
    public String getTargetId() { return targetId; }
    public void setTargetId(String targetId) { this.targetId = targetId; }
    public String getHost() { return host; }
    public void setHost(String host) { this.host = host; }
    public List<String> getDeviceIds() { return deviceIds == null ? new ArrayList<>() : new ArrayList<>(deviceIds); }
    public void setDeviceIds(List<String> deviceIds) { this.deviceIds = deviceIds == null ? new ArrayList<>() : new ArrayList<>(deviceIds); }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public String getActorRef() { return actorRef; }
    public void setActorRef(String actorRef) { this.actorRef = actorRef; }
    public Map<String, Object> getBefore() { return before; }
    public void setBefore(Map<String, Object> before) { this.before = before; }
    public boolean isUndone() { return undone; }
    public void setUndone(boolean undone) { this.undone = undone; }
    public Instant getUndoneAt() { return undoneAt; }
    public void setUndoneAt(Instant undoneAt) { this.undoneAt = undoneAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
}
