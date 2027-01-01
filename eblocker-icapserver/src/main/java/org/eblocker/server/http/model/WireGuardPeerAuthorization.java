package org.eblocker.server.http.model;

import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.http.service.WireGuardAuthorizationService;

/**
 * Effective authorization of one persisted WireGuard server peer. Unbound
 * peers (no deviceId) remain eligible for backward compatibility with
 * admin-created peers; bound peers require the bound device/user policy.
 */
public class WireGuardPeerAuthorization {

    public static final String REASON_UNBOUND = "UNBOUND";

    private final WireGuardPeer peer;
    private final boolean authorized;
    private final String reason;
    private final String deviceId;
    private final boolean deviceWireGuardEnabled;
    private final Integer assignedUserId;
    private final boolean userPermissionRequired;

    private WireGuardPeerAuthorization(WireGuardPeer peer, boolean authorized, String reason,
                                       String deviceId, boolean deviceWireGuardEnabled,
                                       Integer assignedUserId, boolean userPermissionRequired) {
        this.peer = peer;
        this.authorized = authorized;
        this.reason = reason;
        this.deviceId = deviceId;
        this.deviceWireGuardEnabled = deviceWireGuardEnabled;
        this.assignedUserId = assignedUserId;
        this.userPermissionRequired = userPermissionRequired;
    }

    public static WireGuardPeerAuthorization unbound(WireGuardPeer peer) {
        return new WireGuardPeerAuthorization(peer, true, REASON_UNBOUND, null, false, null, false);
    }

    public static WireGuardPeerAuthorization fromDecision(WireGuardPeer peer,
                                                          String deviceId,
                                                          boolean deviceWireGuardEnabled,
                                                          WireGuardAuthorizationService.Decision decision) {
        return new WireGuardPeerAuthorization(peer, decision.isAllowed(),
                decision.getReason().name(), deviceId, deviceWireGuardEnabled,
                decision.getAssignedUserId(), decision.isUserPermissionRequired());
    }

    public static WireGuardPeerAuthorization missingDevice(WireGuardPeer peer, String deviceId) {
        return new WireGuardPeerAuthorization(peer, false,
                WireGuardAuthorizationService.Reason.DEVICE_NOT_FOUND.name(),
                deviceId, false, null, false);
    }

    public WireGuardPeer getPeer() {
        return peer;
    }

    public boolean isAuthorized() {
        return authorized;
    }

    public String getReason() {
        return reason;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public boolean isDeviceWireGuardEnabled() {
        return deviceWireGuardEnabled;
    }

    public Integer getAssignedUserId() {
        return assignedUserId;
    }

    public boolean isUserPermissionRequired() {
        return userPermissionRequired;
    }
}
