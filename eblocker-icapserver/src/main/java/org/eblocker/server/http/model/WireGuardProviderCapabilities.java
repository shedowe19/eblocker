package org.eblocker.server.http.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Truthful capability flags of the provider backend. Phase 3a activates the
 * IPv4 tunnel core only; fields for IPv6 runtime, DNS resolver attachment,
 * degraded retry/kill-switch policy and profile switching remain false until
 * Phase 3b implements them.
 */
public class WireGuardProviderCapabilities {

    private String phase = "3a";
    private boolean ipv4Tunnel = true;
    private boolean ipv6Tunnel;
    private boolean dnsResolver;
    private boolean dnsLeakValidation;
    private boolean killSwitchPolicy;
    private boolean degradedRetry;
    private boolean profileSwitching;
    private boolean deviceAssignment = true;
    private boolean clientConfigExport = true;
    private List<String> deferred = new ArrayList<>();

    public WireGuardProviderCapabilities() {
        deferred.add("ipv6_tunnel");
        deferred.add("dns_resolver");
        deferred.add("dns_leak_validation");
        deferred.add("kill_switch_degraded");
        deferred.add("degraded_retry");
        deferred.add("profile_switching");
    }

    public String getPhase() {
        return phase;
    }

    public void setPhase(String phase) {
        this.phase = phase;
    }

    public boolean isIpv4Tunnel() {
        return ipv4Tunnel;
    }

    public void setIpv4Tunnel(boolean ipv4Tunnel) {
        this.ipv4Tunnel = ipv4Tunnel;
    }

    public boolean isIpv6Tunnel() {
        return ipv6Tunnel;
    }

    public void setIpv6Tunnel(boolean ipv6Tunnel) {
        this.ipv6Tunnel = ipv6Tunnel;
    }

    public boolean isDnsResolver() {
        return dnsResolver;
    }

    public void setDnsResolver(boolean dnsResolver) {
        this.dnsResolver = dnsResolver;
    }

    public boolean isDnsLeakValidation() {
        return dnsLeakValidation;
    }

    public void setDnsLeakValidation(boolean dnsLeakValidation) {
        this.dnsLeakValidation = dnsLeakValidation;
    }

    public boolean isKillSwitchPolicy() {
        return killSwitchPolicy;
    }

    public void setKillSwitchPolicy(boolean killSwitchPolicy) {
        this.killSwitchPolicy = killSwitchPolicy;
    }

    public boolean isDegradedRetry() {
        return degradedRetry;
    }

    public void setDegradedRetry(boolean degradedRetry) {
        this.degradedRetry = degradedRetry;
    }

    public boolean isProfileSwitching() {
        return profileSwitching;
    }

    public void setProfileSwitching(boolean profileSwitching) {
        this.profileSwitching = profileSwitching;
    }

    public boolean isDeviceAssignment() {
        return deviceAssignment;
    }

    public void setDeviceAssignment(boolean deviceAssignment) {
        this.deviceAssignment = deviceAssignment;
    }

    public boolean isClientConfigExport() {
        return clientConfigExport;
    }

    public void setClientConfigExport(boolean clientConfigExport) {
        this.clientConfigExport = clientConfigExport;
    }

    public List<String> getDeferred() {
        return deferred == null ? new ArrayList<>() : new ArrayList<>(deferred);
    }

    public void setDeferred(List<String> deferred) {
        this.deferred = deferred == null ? new ArrayList<>() : new ArrayList<>(deferred);
    }
}
