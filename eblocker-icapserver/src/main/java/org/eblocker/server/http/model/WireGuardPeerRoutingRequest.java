package org.eblocker.server.http.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Request body for PUT /api/adminconsole/developer/wireguard/peers/{id}/routing.
 * Only available while the experiment mode is FULL (404 in LITE/AUS).
 */
public class WireGuardPeerRoutingRequest {

    private String tunnelMode;
    private List<String> customAllowedIps = new ArrayList<>();

    public WireGuardPeerRoutingRequest() {
    }

    public String getTunnelMode() {
        return tunnelMode;
    }

    public void setTunnelMode(String tunnelMode) {
        this.tunnelMode = tunnelMode;
    }

    public List<String> getCustomAllowedIps() {
        return new ArrayList<>(customAllowedIps);
    }

    public void setCustomAllowedIps(List<String> customAllowedIps) {
        this.customAllowedIps = customAllowedIps == null ? new ArrayList<>() : new ArrayList<>(customAllowedIps);
    }
}
