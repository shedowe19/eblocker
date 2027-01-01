package org.eblocker.server.common.data.wireguard;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.eblocker.crypto.json.JsonEncrypt;

import java.util.ArrayList;
import java.util.List;

/**
 * Persisted WireGuard peer. Private and preshared keys are encrypted at rest
 * through the application ObjectMapper's {@link JsonEncrypt} support and are
 * never returned by secret-free API views.
 *
 * {@code tunnelMode} defaults to FULL_TUNNEL and {@code customAllowedIps} to
 * an empty list for peers persisted before Phase 2a (migration default).
 */
public class WireGuardPeer {

    private int id;
    private String name;

    private String privateKey;
    private String publicKey;
    private String presharedKey;

    private String allowedIp;

    /**
     * Full mode IPv6 tunnel address ({@code <ula>::n/128}); persisted when
     * the peer is provisioned in Full and kept inactive in Lite.
     */
    private String allowedIp6;

    /**
     * Optional association with an eBlocker device (seam for a later phase;
     * Phase 1 never sets or authorizes by device).
     */
    private String deviceId;

    private boolean allowLanAccess;

    private WireGuardTunnelMode tunnelMode = WireGuardTunnelMode.FULL_TUNNEL;

    private List<String> customAllowedIps = new ArrayList<>();

    public WireGuardPeer() {
    }

    public int getId() {
        return id;
    }

    public void setId(int id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    @JsonProperty
    @JsonEncrypt
    public String getPrivateKey() {
        return privateKey;
    }

    public void setPrivateKey(String privateKey) {
        this.privateKey = privateKey;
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

    public String getAllowedIp() {
        return allowedIp;
    }

    public void setAllowedIp(String allowedIp) {
        this.allowedIp = allowedIp;
    }

    public String getAllowedIp6() {
        return allowedIp6;
    }

    public void setAllowedIp6(String allowedIp6) {
        this.allowedIp6 = allowedIp6;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }

    public boolean isAllowLanAccess() {
        return allowLanAccess;
    }

    public void setAllowLanAccess(boolean allowLanAccess) {
        this.allowLanAccess = allowLanAccess;
    }

    public WireGuardTunnelMode getTunnelMode() {
        return tunnelMode == null ? WireGuardTunnelMode.FULL_TUNNEL : tunnelMode;
    }

    public void setTunnelMode(WireGuardTunnelMode tunnelMode) {
        this.tunnelMode = tunnelMode == null ? WireGuardTunnelMode.FULL_TUNNEL : tunnelMode;
    }

    public List<String> getCustomAllowedIps() {
        return customAllowedIps == null ? new ArrayList<>() : new ArrayList<>(customAllowedIps);
    }

    public void setCustomAllowedIps(List<String> customAllowedIps) {
        this.customAllowedIps = customAllowedIps == null ? new ArrayList<>() : new ArrayList<>(customAllowedIps);
    }
}
