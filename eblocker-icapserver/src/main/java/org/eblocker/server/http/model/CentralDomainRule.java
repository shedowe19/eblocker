package org.eblocker.server.http.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@JsonIgnoreProperties(ignoreUnknown = true)
public class CentralDomainRule {

    public enum Action {
        ALLOW,
        BLOCK
    }

    public enum Scope {
        DEVICE,
        USER
    }

    private Integer id;
    private String domain;
    private Action action;
    private boolean includeSubdomains;
    private Scope scope;
    private String deviceId;
    private Integer userId;
    private String createdAt;
    private List<CentralDomainRule> replacedRules = new ArrayList<>();

    public CentralDomainRule() {
    }

    public CentralDomainRule(Integer id,
                             String domain,
                             Action action,
                             boolean includeSubdomains,
                             Scope scope,
                             String deviceId,
                             Integer userId,
                             String createdAt) {
        this.id = id;
        this.domain = domain;
        this.action = action;
        this.includeSubdomains = includeSubdomains;
        this.scope = scope;
        this.deviceId = deviceId;
        this.userId = userId;
        this.createdAt = createdAt;
    }

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public String getDomain() {
        return domain;
    }

    public void setDomain(String domain) {
        this.domain = domain;
    }

    public Action getAction() {
        return action;
    }

    public void setAction(Action action) {
        this.action = action;
    }

    public boolean isIncludeSubdomains() {
        return includeSubdomains;
    }

    public void setIncludeSubdomains(boolean includeSubdomains) {
        this.includeSubdomains = includeSubdomains;
    }

    public Scope getScope() {
        return scope;
    }

    public void setScope(Scope scope) {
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

    public String getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(String createdAt) {
        this.createdAt = createdAt;
    }

    public List<CentralDomainRule> getReplacedRules() {
        return replacedRules;
    }

    public void setReplacedRules(List<CentralDomainRule> replacedRules) {
        this.replacedRules = replacedRules == null ? new ArrayList<>() : new ArrayList<>(replacedRules);
    }

    public CentralDomainRule snapshotWithoutHistory() {
        return new CentralDomainRule(id, domain, action, includeSubdomains, scope, deviceId, userId, createdAt);
    }

    public CentralDomainRule copyWithHistory() {
        CentralDomainRule copy = snapshotWithoutHistory();
        List<CentralDomainRule> history = new ArrayList<>();
        for (CentralDomainRule replaced : replacedRules) {
            history.add(replaced.snapshotWithoutHistory());
        }
        copy.setReplacedRules(history);
        return copy;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof CentralDomainRule that)) {
            return false;
        }
        return includeSubdomains == that.includeSubdomains
                && Objects.equals(id, that.id)
                && Objects.equals(domain, that.domain)
                && action == that.action
                && scope == that.scope
                && Objects.equals(deviceId, that.deviceId)
                && Objects.equals(userId, that.userId)
                && Objects.equals(createdAt, that.createdAt)
                && Objects.equals(replacedRules, that.replacedRules);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, domain, action, includeSubdomains, scope, deviceId, userId, createdAt, replacedRules);
    }
}
