package org.eblocker.server.common.data.wireguard;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.eblocker.crypto.json.JsonEncrypt;

/**
 * Persisted WireGuard provider peer (remote endpoint). The optional preshared
 * key is encrypted at rest through the application ObjectMapper's
 * {@link JsonEncrypt} support and is never returned by secret-free views.
 */
public class WireGuardProviderPeer {

    private String publicKey;

    private String presharedKey;

    /** Endpoint host (IPv4 literal, canonical IPv6 literal or lower-case DNS name). */
    private String endpoint;

    private int port;

    /** 0..65535 seconds; default 25 on manual create, 0 when absent on import. */
    private int persistentKeepalive = 25;

    public WireGuardProviderPeer() {
    }

    public String getPublicKey() {
        return publicKey;
    }

    public void setPublicKey(String publicKey) {
        this.publicKey = publicKey;
    }

    @JsonProperty
    @JsonEncrypt
    public String getPresharedKey() {
        return presharedKey;
    }

    public void setPresharedKey(String presharedKey) {
        this.presharedKey = presharedKey;
    }

    public String getEndpoint() {
        return endpoint;
    }

    public void setEndpoint(String endpoint) {
        this.endpoint = endpoint;
    }

    public int getPort() {
        return port;
    }

    public void setPort(int port) {
        this.port = port;
    }

    public int getPersistentKeepalive() {
        return persistentKeepalive;
    }

    public void setPersistentKeepalive(int persistentKeepalive) {
        this.persistentKeepalive = persistentKeepalive;
    }
}
