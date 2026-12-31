package org.eblocker.server.http.model;

/**
 * Explicit sensitive export of a provider profile as a canonical wg-quick
 * configuration including private/preshared keys. Only served with
 * {@code Cache-Control: no-store} and never logged.
 */
public class WireGuardProviderClientConfigView {

    private int profileId;
    private String configuration;

    public WireGuardProviderClientConfigView() {
    }

    public WireGuardProviderClientConfigView(int profileId, String configuration) {
        this.profileId = profileId;
        this.configuration = configuration;
    }

    public int getProfileId() {
        return profileId;
    }

    public void setProfileId(int profileId) {
        this.profileId = profileId;
    }

    public String getConfiguration() {
        return configuration;
    }

    public void setConfiguration(String configuration) {
        this.configuration = configuration;
    }
}
