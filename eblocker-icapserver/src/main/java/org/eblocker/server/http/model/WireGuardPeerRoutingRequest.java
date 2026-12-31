package org.eblocker.server.http.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Request DTO kept as an API seam for Phase 2 per-peer routing. In Phase 1
 * Lite the routing route always answers 404.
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
