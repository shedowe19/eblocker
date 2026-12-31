package org.eblocker.server.http.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class CentralDomainRulePreview {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class AffectedDevice {
        private String id;
        private String name;
        private Integer assignedUser;
        private Integer operatingUser;
        private boolean enabled;
        private boolean paused;
        private String filterMode;
        private boolean filterAdsEnabled;
        private boolean filterTrackersEnabled;
        private boolean malwareFilterEnabled;
        private boolean sslEnabled;
        private List<String> matchedBy = new ArrayList<>();

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public Integer getAssignedUser() {
            return assignedUser;
        }

        public void setAssignedUser(Integer assignedUser) {
            this.assignedUser = assignedUser;
        }

        public Integer getOperatingUser() {
            return operatingUser;
        }

        public void setOperatingUser(Integer operatingUser) {
            this.operatingUser = operatingUser;
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public boolean isPaused() {
            return paused;
        }

        public void setPaused(boolean paused) {
            this.paused = paused;
        }

        public String getFilterMode() {
            return filterMode;
        }

        public void setFilterMode(String filterMode) {
            this.filterMode = filterMode;
        }

        public boolean isFilterAdsEnabled() {
            return filterAdsEnabled;
        }

        public void setFilterAdsEnabled(boolean filterAdsEnabled) {
            this.filterAdsEnabled = filterAdsEnabled;
        }

        public boolean isFilterTrackersEnabled() {
            return filterTrackersEnabled;
        }

        public void setFilterTrackersEnabled(boolean filterTrackersEnabled) {
            this.filterTrackersEnabled = filterTrackersEnabled;
        }

        public boolean isMalwareFilterEnabled() {
            return malwareFilterEnabled;
        }

        public void setMalwareFilterEnabled(boolean malwareFilterEnabled) {
            this.malwareFilterEnabled = malwareFilterEnabled;
        }

        public boolean isSslEnabled() {
            return sslEnabled;
        }

        public void setSslEnabled(boolean sslEnabled) {
            this.sslEnabled = sslEnabled;
        }

        public List<String> getMatchedBy() {
            return matchedBy;
        }

        public void setMatchedBy(List<String> matchedBy) {
            this.matchedBy = matchedBy == null ? new ArrayList<>() : new ArrayList<>(matchedBy);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Conflict {
        public enum Type {
            DUPLICATE,
            OPPOSITE_CENTRAL,
            SAME_ACTION_OVERLAP,
            LOCAL_ALLOW,
            LOCAL_BLOCK
        }

        private Type type;
        private String domain;
        private CentralDomainRule.Action action;
        private Integer ruleId;
        private CentralDomainRule.Scope scope;
        private String deviceId;
        private Integer userId;
        private Integer localUserId;
        private String localUserName;
        private boolean requiresConfirmation;
        private boolean blocking;
        private List<String> deviceIds = new ArrayList<>();

        public Conflict() {
        }

        public Conflict(Type type,
                        String domain,
                        CentralDomainRule.Action action,
                        Integer ruleId,
                        CentralDomainRule.Scope scope,
                        String deviceId,
                        Integer userId,
                        Integer localUserId,
                        String localUserName,
                        boolean requiresConfirmation,
                        boolean blocking,
                        List<String> deviceIds) {
            this.type = type;
            this.domain = domain;
            this.action = action;
            this.ruleId = ruleId;
            this.scope = scope;
            this.deviceId = deviceId;
            this.userId = userId;
            this.localUserId = localUserId;
            this.localUserName = localUserName;
            this.requiresConfirmation = requiresConfirmation;
            this.blocking = blocking;
            this.deviceIds = deviceIds == null ? new ArrayList<>() : new ArrayList<>(deviceIds);
        }

        public Type getType() {
            return type;
        }

        public void setType(Type type) {
            this.type = type;
        }

        public String getDomain() {
            return domain;
        }

        public void setDomain(String domain) {
            this.domain = domain;
        }

        public CentralDomainRule.Action getAction() {
            return action;
        }

        public void setAction(CentralDomainRule.Action action) {
            this.action = action;
        }

        public Integer getRuleId() {
            return ruleId;
        }

        public void setRuleId(Integer ruleId) {
            this.ruleId = ruleId;
        }

        public CentralDomainRule.Scope getScope() {
            return scope;
        }

        public void setScope(CentralDomainRule.Scope scope) {
            this.scope = scope;
        }

        public String getDeviceId() {
            return deviceId;
        }

        public void setDeviceId(String deviceId) {
            this.deviceId = deviceId;
        }

        public Integer getUserId() {
            return userId;
        }

        public void setUserId(Integer userId) {
            this.userId = userId;
        }

        public Integer getLocalUserId() {
            return localUserId;
        }

        public void setLocalUserId(Integer localUserId) {
            this.localUserId = localUserId;
        }

        public String getLocalUserName() {
            return localUserName;
        }

        public void setLocalUserName(String localUserName) {
            this.localUserName = localUserName;
        }

        public boolean isRequiresConfirmation() {
            return requiresConfirmation;
        }

        public void setRequiresConfirmation(boolean requiresConfirmation) {
            this.requiresConfirmation = requiresConfirmation;
        }

        public boolean isBlocking() {
            return blocking;
        }

        public void setBlocking(boolean blocking) {
            this.blocking = blocking;
        }

        public List<String> getDeviceIds() {
            return deviceIds;
        }

        public void setDeviceIds(List<String> deviceIds) {
            this.deviceIds = deviceIds == null ? new ArrayList<>() : new ArrayList<>(deviceIds);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ProtectionRequirement {
        private String code;
        private String deviceId;
        private String deviceName;

        public ProtectionRequirement() {
        }

        public ProtectionRequirement(String code, String deviceId, String deviceName) {
            this.code = code;
            this.deviceId = deviceId;
            this.deviceName = deviceName;
        }

        public String getCode() {
            return code;
        }

        public void setCode(String code) {
            this.code = code;
        }

        public String getDeviceId() {
            return deviceId;
        }

        public void setDeviceId(String deviceId) {
            this.deviceId = deviceId;
        }

        public String getDeviceName() {
            return deviceName;
        }

        public void setDeviceName(String deviceName) {
            this.deviceName = deviceName;
        }
    }

    private String domain;
    private CentralDomainRule.Action action;
    private boolean includeSubdomains;
    private CentralDomainRule.Scope scope;
    private String deviceId;
    private Integer userId;
    private List<AffectedDevice> affectedDevices = new ArrayList<>();
    private List<Conflict> conflicts = new ArrayList<>();
    private List<ProtectionRequirement> protectionRequirements = new ArrayList<>();
    private boolean requiresConfirmation;
    private boolean blocked;

    public String getDomain() {
        return domain;
    }

    public void setDomain(String domain) {
        this.domain = domain;
    }

    public CentralDomainRule.Action getAction() {
        return action;
    }

    public void setAction(CentralDomainRule.Action action) {
        this.action = action;
    }

    public boolean isIncludeSubdomains() {
        return includeSubdomains;
    }

    public void setIncludeSubdomains(boolean includeSubdomains) {
        this.includeSubdomains = includeSubdomains;
    }

    public CentralDomainRule.Scope getScope() {
        return scope;
    }

    public void setScope(CentralDomainRule.Scope scope) {
        this.scope = scope;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }

    public Integer getUserId() {
        return userId;
    }

    public void setUserId(Integer userId) {
        this.userId = userId;
    }

    public List<AffectedDevice> getAffectedDevices() {
        return affectedDevices;
    }

    public void setAffectedDevices(List<AffectedDevice> affectedDevices) {
        this.affectedDevices = affectedDevices == null ? new ArrayList<>() : new ArrayList<>(affectedDevices);
    }

    public List<Conflict> getConflicts() {
        return conflicts;
    }

    public void setConflicts(List<Conflict> conflicts) {
        this.conflicts = conflicts == null ? new ArrayList<>() : new ArrayList<>(conflicts);
    }

    public List<ProtectionRequirement> getProtectionRequirements() {
        return protectionRequirements;
    }

    public void setProtectionRequirements(List<ProtectionRequirement> protectionRequirements) {
        this.protectionRequirements = protectionRequirements == null ? new ArrayList<>() : new ArrayList<>(protectionRequirements);
    }

    public boolean isRequiresConfirmation() {
        return requiresConfirmation;
    }

    public void setRequiresConfirmation(boolean requiresConfirmation) {
        this.requiresConfirmation = requiresConfirmation;
    }

    public boolean isBlocked() {
        return blocked;
    }

    public void setBlocked(boolean blocked) {
        this.blocked = blocked;
    }
}
