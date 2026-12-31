package org.eblocker.server.http.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Routing view of a provider profile: routing mode, custom CIDRs, derived
 * effective AllowedIPs and effective MTU.
 */
public class WireGuardProviderRoutingView {

    private int profileId;
    private String routingMode;
    private List<String> customAllowedIps = new ArrayList<>();
    private List<String> effectiveAllowedIps = new ArrayList<>();
    private int effectiveMtu;

    public int getProfileId() {
        return profileId;
    }

    public void setProfileId(int profileId) {
        this.profileId = profileId;
    }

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

    public List<String> getEffectiveAllowedIps() {
        return effectiveAllowedIps == null ? new ArrayList<>() : new ArrayList<>(effectiveAllowedIps);
    }

    public void setEffectiveAllowedIps(List<String> effectiveAllowedIps) {
        this.effectiveAllowedIps = effectiveAllowedIps == null ? new ArrayList<>() : new ArrayList<>(effectiveAllowedIps);
    }

    public int getEffectiveMtu() {
        return effectiveMtu;
    }

    public void setEffectiveMtu(int effectiveMtu) {
        this.effectiveMtu = effectiveMtu;
    }
}
