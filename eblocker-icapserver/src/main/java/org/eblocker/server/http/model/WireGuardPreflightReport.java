package org.eblocker.server.http.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Preflight result returned by GET /preflight and as the 409 body when
 * PUT /mode is blocked or requires warning confirmation.
 */
public class WireGuardPreflightReport {

    private String targetMode;
    private String currentMode;
    private boolean passed;
    private boolean blocked;
    private boolean requiresConfirmation;
    private int warnings;
    private String error;
    private List<WireGuardPreflightCheck> checks = new ArrayList<>();

    public String getTargetMode() {
        return targetMode;
    }

    public void setTargetMode(String targetMode) {
        this.targetMode = targetMode;
    }

    public String getCurrentMode() {
        return currentMode;
    }

    public void setCurrentMode(String currentMode) {
        this.currentMode = currentMode;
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
        return checks;
    }

    public void setChecks(List<WireGuardPreflightCheck> checks) {
        this.checks = checks == null ? new ArrayList<>() : checks;
    }
}
