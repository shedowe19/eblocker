package org.eblocker.server.http.model;

/**
 * Capabilities of the running backend phase. The UI hides or disables
 * controls based on these flags instead of guessing from the mode string.
 *
 * Phase 2a reports {@code phase = 2}, {@code routingApi = (mode == FULL)},
 * {@code ipv6Tunnel = false} and {@code dnsPush = false} (IPv6 tunnel and DNS
 * push are Phase 2b).
 */
public class WireGuardCapabilities {

    private boolean routingApi;
    private boolean ipv6Tunnel;
    private boolean dnsPush;
    private int phase = 1;

    public boolean isRoutingApi() {
        return routingApi;
    }

    public void setRoutingApi(boolean routingApi) {
        this.routingApi = routingApi;
    }

    public boolean isIpv6Tunnel() {
        return ipv6Tunnel;
    }

    public void setIpv6Tunnel(boolean ipv6Tunnel) {
        this.ipv6Tunnel = ipv6Tunnel;
    }

    public boolean isDnsPush() {
        return dnsPush;
    }

    public void setDnsPush(boolean dnsPush) {
        this.dnsPush = dnsPush;
    }

    public int getPhase() {
        return phase;
    }

    public void setPhase(int phase) {
        this.phase = phase;
    }
}
