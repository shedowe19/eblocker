package org.eblocker.server.http.model;

/**
 * Request body for PUT /api/adminconsole/developer/wireguard/mode.
 * confirmWarnings acknowledges preflight WARN results (e.g. IPv6 leak
 * warning on IPv6-active networks).
 */
public class WireGuardModeRequest {

    private String mode;
    private Boolean confirmWarnings;

    public WireGuardModeRequest() {
    }

    public WireGuardModeRequest(String mode, Boolean confirmWarnings) {
        this.mode = mode;
        this.confirmWarnings = confirmWarnings;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public Boolean getConfirmWarnings() {
        return confirmWarnings;
    }

    public void setConfirmWarnings(Boolean confirmWarnings) {
        this.confirmWarnings = confirmWarnings;
    }
}
