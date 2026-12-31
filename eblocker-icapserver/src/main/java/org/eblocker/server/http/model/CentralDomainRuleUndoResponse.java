package org.eblocker.server.http.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class CentralDomainRuleUndoResponse {

    private Integer removedRuleId;
    private List<CentralDomainRuleView> restoredRules = new ArrayList<>();

    public CentralDomainRuleUndoResponse() {
    }

    public CentralDomainRuleUndoResponse(Integer removedRuleId, List<CentralDomainRuleView> restoredRules) {
        this.removedRuleId = removedRuleId;
        this.restoredRules = restoredRules == null ? new ArrayList<>() : new ArrayList<>(restoredRules);
    }

    public Integer getRemovedRuleId() {
        return removedRuleId;
    }

    public void setRemovedRuleId(Integer removedRuleId) {
        this.removedRuleId = removedRuleId;
    }

    public List<CentralDomainRuleView> getRestoredRules() {
        return restoredRules;
    }

    public void setRestoredRules(List<CentralDomainRuleView> restoredRules) {
        this.restoredRules = restoredRules == null ? new ArrayList<>() : new ArrayList<>(restoredRules);
    }
}
