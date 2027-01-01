package org.eblocker.server.http.model;

import java.util.ArrayList;
import java.util.List;

public class WireGuardAuthorizationOverviewView {

    private final boolean globalEnabled;
    private final List<WireGuardAuthorizationView> devices;

    public WireGuardAuthorizationOverviewView(boolean globalEnabled,
                                              List<WireGuardAuthorizationView> devices) {
        this.globalEnabled = globalEnabled;
        this.devices = devices == null ? new ArrayList<>() : new ArrayList<>(devices);
    }

    public boolean isGlobalEnabled() {
        return globalEnabled;
    }

    public List<WireGuardAuthorizationView> getDevices() {
        return new ArrayList<>(devices);
    }
}
