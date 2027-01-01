package org.eblocker.server.http.model;

/**
 * Read-only IPv6 facts surfaced in status/preflight. In Full the ULA tunnel
 * is active ({@code prefix}, {@code dnsPushed}, {@code routingApi}); Lite
 * remains IPv4-only and reports {@code leakWarning} on IPv6-active networks.
 */
public class WireGuardIpv6Status {

    private boolean available;
    private boolean featureEnabled;
    private boolean globalAddressPresent;
    private boolean forwardingEnabled;
    private boolean natAvailable;
    private String prefix;
    private boolean dnsPushed;
    private boolean routingApi;
    private boolean leakWarning;

    public boolean isAvailable() {
        return available;
    }

    public void setAvailable(boolean available) {
        this.available = available;
    }

    public boolean isFeatureEnabled() {
        return featureEnabled;
    }

    public void setFeatureEnabled(boolean featureEnabled) {
        this.featureEnabled = featureEnabled;
    }

    public boolean isGlobalAddressPresent() {
        return globalAddressPresent;
    }

    public void setGlobalAddressPresent(boolean globalAddressPresent) {
        this.globalAddressPresent = globalAddressPresent;
    }

    public boolean isForwardingEnabled() {
        return forwardingEnabled;
    }

    public void setForwardingEnabled(boolean forwardingEnabled) {
        this.forwardingEnabled = forwardingEnabled;
    }

    public boolean isNatAvailable() {
        return natAvailable;
    }

    public void setNatAvailable(boolean natAvailable) {
        this.natAvailable = natAvailable;
    }

    public String getPrefix() {
        return prefix;
    }

    public void setPrefix(String prefix) {
        this.prefix = prefix;
    }

    public boolean isDnsPushed() {
        return dnsPushed;
    }

    public void setDnsPushed(boolean dnsPushed) {
        this.dnsPushed = dnsPushed;
    }

    public boolean isRoutingApi() {
        return routingApi;
    }

    public void setRoutingApi(boolean routingApi) {
        this.routingApi = routingApi;
    }

    public boolean isLeakWarning() {
        return leakWarning;
    }

    public void setLeakWarning(boolean leakWarning) {
        this.leakWarning = leakWarning;
    }
}
