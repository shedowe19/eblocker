package org.eblocker.server.http.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public class CentralDomainRuleRequest {

    private String domain;
    private CentralDomainRule.Action action;
    private boolean includeSubdomains;
    private CentralDomainRule.Scope scope;
    private String deviceId;
    private Integer userId;
    private boolean confirmConflict;

    public CentralDomainRuleRequest() {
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

    public boolean isConfirmConflict() {
        return confirmConflict;
    }

    public void setConfirmConflict(boolean confirmConflict) {
        this.confirmConflict = confirmConflict;
    }
}
