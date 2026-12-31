package org.eblocker.server.http.model;

import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.data.wireguard.WireGuardTunnelMode;
import org.eblocker.server.http.service.WireGuardClientRouteResolver;

import java.util.ArrayList;
import java.util.List;

/**
 * Secret-free representation of a WireGuard peer. Private and preshared keys
 * intentionally do not exist in this type.
 *
 * {@code tunnelMode} and {@code customAllowedIps} are the persisted routing
 * policy (invalid legacy values read as FULL_TUNNEL); {@code resolvedAllowedIps}
 * are the currently active client AllowedIPs (IPv4 only in Phase 2a, and
 * always 0.0.0.0/0 while the experiment mode is LITE).
 */
public class WireGuardPeerView {

    private int id;
    private String name;
    private String publicKey;
    private String allowedIp;
    private String deviceId;
    private boolean allowLanAccess;
    private WireGuardTunnelMode tunnelMode = WireGuardTunnelMode.FULL_TUNNEL;
    private List<String> customAllowedIps = new ArrayList<>();
    private List<String> resolvedAllowedIps = new ArrayList<>();

    public WireGuardPeerView() {
    }

    public static WireGuardPeerView fromPeer(WireGuardPeer peer) {
        return fromPeer(peer, WireGuardClientRouteResolver.resolveAllowedIpsForPeer(peer, true));
    }

    public static WireGuardPeerView fromPeer(WireGuardPeer peer, List<String> resolvedAllowedIps) {
        WireGuardPeerView view = new WireGuardPeerView();
        view.setId(peer.getId());
        view.setName(peer.getName());
        view.setPublicKey(peer.getPublicKey());
        view.setAllowedIp(peer.getAllowedIp());
        view.setDeviceId(peer.getDeviceId());
        view.setAllowLanAccess(peer.isAllowLanAccess());
        view.setTunnelMode(WireGuardClientRouteResolver.effectiveMode(
                peer.getTunnelMode(), peer.getCustomAllowedIps()));
        view.setCustomAllowedIps(WireGuardClientRouteResolver.effectiveCustomAllowedIps(
                peer.getTunnelMode(), peer.getCustomAllowedIps()));
        view.setResolvedAllowedIps(resolvedAllowedIps == null
                ? new ArrayList<>() : new ArrayList<>(resolvedAllowedIps));
        return view;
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

    public String getPublicKey() {
        return publicKey;
    }

    public void setPublicKey(String publicKey) {
        this.publicKey = publicKey;
    }

    public String getAllowedIp() {
        return allowedIp;
    }

    public void setAllowedIp(String allowedIp) {
        this.allowedIp = allowedIp;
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
        return new ArrayList<>(customAllowedIps);
    }

    public void setCustomAllowedIps(List<String> customAllowedIps) {
        this.customAllowedIps = customAllowedIps == null ? new ArrayList<>() : new ArrayList<>(customAllowedIps);
    }

    public List<String> getResolvedAllowedIps() {
        return new ArrayList<>(resolvedAllowedIps);
    }

    public void setResolvedAllowedIps(List<String> resolvedAllowedIps) {
        this.resolvedAllowedIps = resolvedAllowedIps == null
                ? new ArrayList<>() : new ArrayList<>(resolvedAllowedIps);
    }
}
