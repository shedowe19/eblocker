package org.eblocker.server.http.model;

/**
 * Request body for {@code PUT /provider/profiles/{id}/enabled}.
 */
public class WireGuardProviderEnabledRequest {

    private Boolean enabled;

    public Boolean getEnabled() {
        return enabled;
    }

    public void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }
}
