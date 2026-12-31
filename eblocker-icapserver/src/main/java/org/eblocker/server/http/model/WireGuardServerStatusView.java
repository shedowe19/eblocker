package org.eblocker.server.http.model;

/**
 * Combined experiment mode, observed runtime state and read-only IPv6 facts.
 * Contains no private or preshared keys.
 */
public class WireGuardServerStatusView {

    private boolean enabled;
    private String mode;
    private WireGuardStatus runtime;
    private String serverPublicKey;
    private int peerCount;
    private String lastError;
    private WireGuardIpv6Status ipv6 = new WireGuardIpv6Status();
    private WireGuardCapabilities capabilities = new WireGuardCapabilities();

    public WireGuardServerStatusView() {
    }

    public WireGuardServerStatusView(boolean enabled, WireGuardStatus runtime) {
        this.enabled = enabled;
        this.runtime = runtime;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public WireGuardStatus getRuntime() {
        return runtime;
    }

    public void setRuntime(WireGuardStatus runtime) {
        this.runtime = runtime;
    }

    public String getServerPublicKey() {
        return serverPublicKey;
    }

    public void setServerPublicKey(String serverPublicKey) {
        this.serverPublicKey = serverPublicKey;
    }

    public int getPeerCount() {
        return peerCount;
    }

    public void setPeerCount(int peerCount) {
        this.peerCount = peerCount;
    }

    public String getLastError() {
        return lastError;
    }

    public void setLastError(String lastError) {
        this.lastError = lastError;
    }

    public WireGuardIpv6Status getIpv6() {
        return ipv6;
    }

    public void setIpv6(WireGuardIpv6Status ipv6) {
        this.ipv6 = ipv6 == null ? new WireGuardIpv6Status() : ipv6;
    }

    public WireGuardCapabilities getCapabilities() {
        return capabilities;
    }

    public void setCapabilities(WireGuardCapabilities capabilities) {
        this.capabilities = capabilities == null ? new WireGuardCapabilities() : capabilities;
    }
}
