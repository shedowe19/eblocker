package org.eblocker.server.common.data.wireguard;

/**
 * Persistent WireGuard endpoint selection. The port is fixed to UDP/51820
 * by the Phase 1 runtime and firewall contract.
 */
public class WireGuardEndpointConfig {

    private WireGuardEndpointType type;
    private String host;

    public WireGuardEndpointConfig() {
    }

    public WireGuardEndpointConfig(WireGuardEndpointType type, String host) {
        this.type = type;
        this.host = host;
    }

    public WireGuardEndpointType getType() {
        return type;
    }

    public void setType(WireGuardEndpointType type) {
        this.type = type;
    }

    public String getHost() {
        return host;
    }

    public void setHost(String host) {
        this.host = host;
    }
}
