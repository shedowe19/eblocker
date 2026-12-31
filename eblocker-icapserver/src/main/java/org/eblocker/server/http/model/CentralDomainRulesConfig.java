package org.eblocker.server.http.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class CentralDomainRulesConfig {

    private List<CentralDomainRule> rules = new ArrayList<>();
    private int nextRuleId = 1;

    public CentralDomainRulesConfig() {
    }

    public CentralDomainRulesConfig(List<CentralDomainRule> rules, int nextRuleId) {
        this.rules = rules == null ? new ArrayList<>() : new ArrayList<>(rules);
        this.nextRuleId = nextRuleId;
    }

    public List<CentralDomainRule> getRules() {
        return rules;
    }

    public void setRules(List<CentralDomainRule> rules) {
        this.rules = rules == null ? new ArrayList<>() : new ArrayList<>(rules);
    }

    public int getNextRuleId() {
        return nextRuleId;
    }

    public void setNextRuleId(int nextRuleId) {
        this.nextRuleId = nextRuleId;
    }

    public CentralDomainRulesConfig copy() {
        List<CentralDomainRule> copies = new ArrayList<>();
        for (CentralDomainRule rule : rules) {
            copies.add(rule.copyWithHistory());
        }
        return new CentralDomainRulesConfig(copies, nextRuleId);
    }
}
