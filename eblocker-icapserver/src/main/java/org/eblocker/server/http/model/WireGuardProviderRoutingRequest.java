package org.eblocker.server.http.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Request body for {@code PUT /provider/profiles/{id}/routing}.
 */
public class WireGuardProviderRoutingRequest {

    private String routingMode;
    private List<String> customAllowedIps = new ArrayList<>();

    public String getRoutingMode() {
        return routingMode;
    }

    public void setRoutingMode(String routingMode) {
        this.routingMode = routingMode;
    }

    public List<String> getCustomAllowedIps() {
        return customAllowedIps == null ? new ArrayList<>() : new ArrayList<>(customAllowedIps);
    }

    public void setCustomAllowedIps(List<String> customAllowedIps) {
        this.customAllowedIps = customAllowedIps == null ? new ArrayList<>() : new ArrayList<>(customAllowedIps);
    }
}
