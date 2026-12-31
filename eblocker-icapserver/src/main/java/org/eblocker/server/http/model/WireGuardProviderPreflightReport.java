package org.eblocker.server.http.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Read-only provider preflight report. Phase 3a checks server-mode exclusion,
 * profile validation, endpoint resolution/WAN route, kernel/tools/helper,
 * fwmark availability, stale wg1, device conflicts, DNS/IPv6 deferred notices
 * and MTU. IPv6/DNS runtime readiness checks activate in Phase 3b.
 */
public class WireGuardProviderPreflightReport {

    private Integer profileId;
    private boolean passed;
    private boolean blocked;
    private boolean requiresConfirmation;
    private int warnings;
    private String error;
    private List<WireGuardPreflightCheck> checks = new ArrayList<>();

    public Integer getProfileId() {
        return profileId;
    }

    public void setProfileId(Integer profileId) {
        this.profileId = profileId;
    }

    public boolean isPassed() {
        return passed;
    }

    public void setPassed(boolean passed) {
        this.passed = passed;
    }

    public boolean isBlocked() {
        return blocked;
    }

    public void setBlocked(boolean blocked) {
        this.blocked = blocked;
    }

    public boolean isRequiresConfirmation() {
        return requiresConfirmation;
    }

    public void setRequiresConfirmation(boolean requiresConfirmation) {
        this.requiresConfirmation = requiresConfirmation;
    }

    public int getWarnings() {
        return warnings;
    }

    public void setWarnings(int warnings) {
        this.warnings = warnings;
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }

    public List<WireGuardPreflightCheck> getChecks() {
        return checks == null ? new ArrayList<>() : new ArrayList<>(checks);
    }

    public void setChecks(List<WireGuardPreflightCheck> checks) {
        this.checks = checks == null ? new ArrayList<>() : new ArrayList<>(checks);
    }
}
