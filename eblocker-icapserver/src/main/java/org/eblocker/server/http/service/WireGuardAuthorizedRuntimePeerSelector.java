package org.eblocker.server.http.service;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.http.model.WireGuardPeerAuthorization;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Shared authorization-aware runtime projection.
 *
 * The global WireGuard server state is intentionally not evaluated here:
 * startup reconciles peers before persisting the enabled state. Unbound
 * legacy/admin peers remain eligible; bound peers with a missing device fail
 * closed; bound device/user grants follow WireGuardAuthorizationService.
 */
@Singleton
public class WireGuardAuthorizedRuntimePeerSelector {

    private final DeviceService deviceService;
    private final WireGuardAuthorizationService authorizationService;

    @Inject
    public WireGuardAuthorizedRuntimePeerSelector(DeviceService deviceService,
                                                  WireGuardAuthorizationService authorizationService) {
        this.deviceService = deviceService;
        this.authorizationService = authorizationService;
    }

    public List<WireGuardPeer> select(Collection<WireGuardPeer> peers) {
        List<WireGuardPeer> allowedPeers = new ArrayList<>();
        if (peers == null) {
            return allowedPeers;
        }
        for (WireGuardPeer peer : peers) {
            if (peer == null) {
                continue;
            }
            WireGuardPeerAuthorization authorization = evaluate(peer);
            if (authorization.isAuthorized()) {
                allowedPeers.add(peer);
            }
        }
        return allowedPeers;
    }

    public WireGuardPeerAuthorization evaluate(WireGuardPeer peer) {
        if (peer == null) {
            return null;
        }
        String deviceId = normalizeDeviceId(peer.getDeviceId());
        if (deviceId == null) {
            return WireGuardPeerAuthorization.unbound(peer);
        }
        Device device = deviceService == null ? null : deviceService.getDeviceById(deviceId);
        if (device == null) {
            return WireGuardPeerAuthorization.missingDevice(peer, deviceId);
        }
        WireGuardAuthorizationService.Decision decision =
                authorizationService.evaluateDevicePolicy(device);
        return WireGuardPeerAuthorization.fromDecision(peer, deviceId,
                device.isWireGuardEnabled(), decision);
    }

    public boolean isAuthorized(WireGuardPeer peer) {
        WireGuardPeerAuthorization authorization = evaluate(peer);
        return authorization != null && authorization.isAuthorized();
    }

    public static String normalizeDeviceId(String deviceId) {
        if (deviceId == null) {
            return null;
        }
        String normalized = deviceId.trim();
        return normalized.isEmpty() ? null : normalized;
    }
}
