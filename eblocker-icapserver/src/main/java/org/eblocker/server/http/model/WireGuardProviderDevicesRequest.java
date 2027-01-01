package org.eblocker.server.http.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Request body for {@code PUT /provider/profiles/{id}/devices}.
 */
public class WireGuardProviderDevicesRequest {

    private List<String> deviceIds = new ArrayList<>();
    private boolean force;

    public List<String> getDeviceIds() {
        return deviceIds == null ? new ArrayList<>() : new ArrayList<>(deviceIds);
    }

    public void setDeviceIds(List<String> deviceIds) {
        this.deviceIds = deviceIds == null ? new ArrayList<>() : new ArrayList<>(deviceIds);
    }

    public boolean isForce() {
        return force;
    }

    public void setForce(boolean force) {
        this.force = force;
    }
}
