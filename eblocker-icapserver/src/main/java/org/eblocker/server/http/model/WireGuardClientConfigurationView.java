package org.eblocker.server.http.model;

/**
 * Sensitive response containing a rendered WireGuard client configuration.
 * It includes the peer private/preshared keys and is only returned through
 * explicit authenticated requests with Cache-Control: no-store.
 */
public class WireGuardClientConfigurationView {

    private int peerId;
    private String configuration;

    public WireGuardClientConfigurationView() {
    }

    public WireGuardClientConfigurationView(int peerId, String configuration) {
        this.peerId = peerId;
        this.configuration = configuration;
    }

    public int getPeerId() {
        return peerId;
    }

    public void setPeerId(int peerId) {
        this.peerId = peerId;
    }

    public String getConfiguration() {
        return configuration;
    }

    public void setConfiguration(String configuration) {
        this.configuration = configuration;
    }
}
