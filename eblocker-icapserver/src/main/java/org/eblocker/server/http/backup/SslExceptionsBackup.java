package org.eblocker.server.http.backup;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.eblocker.crypto.json.JsonEncrypt;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Root payload of the v7 HTTPS exception backup entry. Hosts and other
 * personal references are encrypted per value with the backup password via
 * {@code @JsonEncrypt}; only metadata and allowlisted snapshot fields are
 * stored, never Squid ACL artifacts or secrets.
 */
public class SslExceptionsBackup {
    public static final String BACKUP_FORMAT = "shedowe-ssl-exceptions-backup-v1";
    public static final int SCHEMA_VERSION = 1;

    private String format = BACKUP_FORMAT;
    private Integer schemaVersion = SCHEMA_VERSION;
    private List<ExactExceptionBackup> exactExceptions = new ArrayList<>();
    private List<TempExceptionBackup> tempExceptions = new ArrayList<>();
    private List<DismissalBackup> dismissals = new ArrayList<>();
    private List<AuditEntryBackup> auditEntries = new ArrayList<>();

    public String getFormat() {
        return format;
    }

    public void setFormat(String format) {
        this.format = format;
    }

    public Integer getSchemaVersion() {
        return schemaVersion;
    }

    public void setSchemaVersion(Integer schemaVersion) {
        this.schemaVersion = schemaVersion;
    }

    public List<ExactExceptionBackup> getExactExceptions() {
        return exactExceptions == null ? new ArrayList<>() : exactExceptions;
    }

    public void setExactExceptions(List<ExactExceptionBackup> exactExceptions) {
        this.exactExceptions = exactExceptions == null ? new ArrayList<>() : new ArrayList<>(exactExceptions);
    }

    public List<TempExceptionBackup> getTempExceptions() {
        return tempExceptions == null ? new ArrayList<>() : tempExceptions;
    }

    public void setTempExceptions(List<TempExceptionBackup> tempExceptions) {
        this.tempExceptions = tempExceptions == null ? new ArrayList<>() : new ArrayList<>(tempExceptions);
    }

    public List<DismissalBackup> getDismissals() {
        return dismissals == null ? new ArrayList<>() : dismissals;
    }

    public void setDismissals(List<DismissalBackup> dismissals) {
        this.dismissals = dismissals == null ? new ArrayList<>() : new ArrayList<>(dismissals);
    }

    public List<AuditEntryBackup> getAuditEntries() {
        return auditEntries == null ? new ArrayList<>() : auditEntries;
    }

    public void setAuditEntries(List<AuditEntryBackup> auditEntries) {
        this.auditEntries = auditEntries == null ? new ArrayList<>() : new ArrayList<>(auditEntries);
    }

    public static class ExactExceptionBackup {
        private String id;
        private String host;
        private String label;
        private String createdBy;
        private Instant createdAt;
        private boolean enabled = true;
        private String auditId;

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        @JsonProperty
        @JsonEncrypt
        public String getHost() {
            return host;
        }

        public void setHost(String host) {
            this.host = host;
        }

        @JsonProperty
        @JsonEncrypt
        public String getLabel() {
            return label;
        }

        public void setLabel(String label) {
            this.label = label;
        }

        @JsonProperty
        @JsonEncrypt
        public String getCreatedBy() {
            return createdBy;
        }

        public void setCreatedBy(String createdBy) {
            this.createdBy = createdBy;
        }

        public Instant getCreatedAt() {
            return createdAt;
        }

        public void setCreatedAt(Instant createdAt) {
            this.createdAt = createdAt;
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getAuditId() {
            return auditId;
        }

        public void setAuditId(String auditId) {
            this.auditId = auditId;
        }
    }

    public static class TempExceptionBackup {
        private String id;
        private String host;
        private String scope;
        private List<String> deviceIds = new ArrayList<>();
        private Instant createdAt;
        private Instant expiresAt;
        private String state;
        private String source;
        private String createdBy;
        private Instant revokedAt;
        private String auditId;

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        @JsonProperty
        @JsonEncrypt
        public String getHost() {
            return host;
        }

        public void setHost(String host) {
            this.host = host;
        }

        public String getScope() {
            return scope;
        }

        public void setScope(String scope) {
            this.scope = scope;
        }

        @JsonProperty
        @JsonEncrypt
        public List<String> getDeviceIds() {
            return deviceIds == null ? new ArrayList<>() : deviceIds;
        }

        public void setDeviceIds(List<String> deviceIds) {
            this.deviceIds = deviceIds == null ? new ArrayList<>() : new ArrayList<>(deviceIds);
        }

        public Instant getCreatedAt() {
            return createdAt;
        }

        public void setCreatedAt(Instant createdAt) {
            this.createdAt = createdAt;
        }

        public Instant getExpiresAt() {
            return expiresAt;
        }

        public void setExpiresAt(Instant expiresAt) {
            this.expiresAt = expiresAt;
        }

        public String getState() {
            return state;
        }

        public void setState(String state) {
            this.state = state;
        }

        public String getSource() {
            return source;
        }

        public void setSource(String source) {
            this.source = source;
        }

        @JsonProperty
        @JsonEncrypt
        public String getCreatedBy() {
            return createdBy;
        }

        public void setCreatedBy(String createdBy) {
            this.createdBy = createdBy;
        }

        public Instant getRevokedAt() {
            return revokedAt;
        }

        public void setRevokedAt(Instant revokedAt) {
            this.revokedAt = revokedAt;
        }

        public String getAuditId() {
            return auditId;
        }

        public void setAuditId(String auditId) {
            this.auditId = auditId;
        }
    }

    public static class DismissalBackup {
        private String key;
        private Instant dismissedAt;

        @JsonProperty
        @JsonEncrypt
        public String getKey() {
            return key;
        }

        public void setKey(String key) {
            this.key = key;
        }

        public Instant getDismissedAt() {
            return dismissedAt;
        }

        public void setDismissedAt(Instant dismissedAt) {
            this.dismissedAt = dismissedAt;
        }
    }

    public static class AuditEntryBackup {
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

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public String getAction() {
            return action;
        }

        public void setAction(String action) {
            this.action = action;
        }

        @JsonProperty
        @JsonEncrypt
        public String getTargetId() {
            return targetId;
        }

        public void setTargetId(String targetId) {
            this.targetId = targetId;
        }

        @JsonProperty
        @JsonEncrypt
        public String getHost() {
            return host;
        }

        public void setHost(String host) {
            this.host = host;
        }

        @JsonProperty
        @JsonEncrypt
        public List<String> getDeviceIds() {
            return deviceIds == null ? new ArrayList<>() : deviceIds;
        }

        public void setDeviceIds(List<String> deviceIds) {
            this.deviceIds = deviceIds == null ? new ArrayList<>() : new ArrayList<>(deviceIds);
        }

        public Instant getCreatedAt() {
            return createdAt;
        }

        public void setCreatedAt(Instant createdAt) {
            this.createdAt = createdAt;
        }

        @JsonProperty
        @JsonEncrypt
        public String getActorRef() {
            return actorRef;
        }

        public void setActorRef(String actorRef) {
            this.actorRef = actorRef;
        }

        @JsonProperty
        @JsonEncrypt
        public Map<String, Object> getBefore() {
            return before == null ? null : new LinkedHashMap<>(before);
        }

        public void setBefore(Map<String, Object> before) {
            this.before = before == null ? null : new LinkedHashMap<>(before);
        }

        public boolean isUndone() {
            return undone;
        }

        public void setUndone(boolean undone) {
            this.undone = undone;
        }

        public Instant getUndoneAt() {
            return undoneAt;
        }

        public void setUndoneAt(Instant undoneAt) {
            this.undoneAt = undoneAt;
        }

        public Instant getExpiresAt() {
            return expiresAt;
        }

        public void setExpiresAt(Instant expiresAt) {
            this.expiresAt = expiresAt;
        }
    }
}
