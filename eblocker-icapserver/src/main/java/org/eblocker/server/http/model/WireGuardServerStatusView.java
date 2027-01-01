package org.eblocker.server.http.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Combined experiment mode, observed runtime state, read-only IPv6 facts and
 * effective DNS/MTU fields. Contains no private or preshared keys.
 *
 * In Phase 2b Full reports {@code mtu = 1280}, {@code dnsPushed} plus
 * {@code dnsServers = [<ula>::1, 10.13.13.1]}; Lite keeps {@code mtu = 1420},
 * {@code dnsPushed = false} and empty {@code dnsServers}.
 */
public class WireGuardServerStatusView {

    private boolean enabled;
    private String mode;
    private WireGuardStatus runtime;
    private String serverPublicKey;
    private int peerCount;
    private int authorizedPeerCount;
    private int deniedPeerCount;
    private String lastError;
    private WireGuardIpv6Status ipv6 = new WireGuardIpv6Status();
    private WireGuardCapabilities capabilities = new WireGuardCapabilities();
    private int mtu = 1420;
    private boolean dnsPushed;
    private List<String> dnsServers = new ArrayList<>();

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

    public int getAuthorizedPeerCount() {
        return authorizedPeerCount;
    }

    public void setAuthorizedPeerCount(int authorizedPeerCount) {
        this.authorizedPeerCount = authorizedPeerCount;
    }

    public int getDeniedPeerCount() {
        return deniedPeerCount;
    }

    public void setDeniedPeerCount(int deniedPeerCount) {
        this.deniedPeerCount = deniedPeerCount;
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

    public int getMtu() {
        return mtu;
    }

    public void setMtu(int mtu) {
        this.mtu = mtu;
    }

    public boolean isDnsPushed() {
        return dnsPushed;
    }

    public void setDnsPushed(boolean dnsPushed) {
        this.dnsPushed = dnsPushed;
    }

    public List<String> getDnsServers() {
        return new ArrayList<>(dnsServers);
    }

    public void setDnsServers(List<String> dnsServers) {
        this.dnsServers = dnsServers == null ? new ArrayList<>() : new ArrayList<>(dnsServers);
    }
}
