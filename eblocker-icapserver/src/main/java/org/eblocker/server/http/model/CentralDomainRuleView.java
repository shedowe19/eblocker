package org.eblocker.server.http.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class CentralDomainRuleView {

    private CentralDomainRule rule;
    private List<CentralDomainRulePreview.AffectedDevice> affectedDevices = new ArrayList<>();
    private List<CentralDomainRulePreview.Conflict> conflicts = new ArrayList<>();
    private boolean canUndo;

    public CentralDomainRuleView() {
    }

    public CentralDomainRuleView(CentralDomainRule rule,
                                 List<CentralDomainRulePreview.AffectedDevice> affectedDevices,
                                 List<CentralDomainRulePreview.Conflict> conflicts,
                                 boolean canUndo) {
        this.rule = rule;
        this.affectedDevices = affectedDevices == null ? new ArrayList<>() : new ArrayList<>(affectedDevices);
        this.conflicts = conflicts == null ? new ArrayList<>() : new ArrayList<>(conflicts);
        this.canUndo = canUndo;
    }

    public CentralDomainRule getRule() {
        return rule;
    }

    public void setRule(CentralDomainRule rule) {
        this.rule = rule;
    }

    public List<CentralDomainRulePreview.AffectedDevice> getAffectedDevices() {
        return affectedDevices;
    }

    public void setAffectedDevices(List<CentralDomainRulePreview.AffectedDevice> affectedDevices) {
        this.affectedDevices = affectedDevices == null ? new ArrayList<>() : new ArrayList<>(affectedDevices);
    }

    public List<CentralDomainRulePreview.Conflict> getConflicts() {
        return conflicts;
    }

    public void setConflicts(List<CentralDomainRulePreview.Conflict> conflicts) {
        this.conflicts = conflicts == null ? new ArrayList<>() : new ArrayList<>(conflicts);
    }

    public boolean isCanUndo() {
        return canUndo;
    }

    public void setCanUndo(boolean canUndo) {
        this.canUndo = canUndo;
    }
}
