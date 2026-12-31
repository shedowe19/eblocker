package org.eblocker.server.common.data.wireguard;

/**
 * Client-side WireGuard routing intent.
 *
 * Phase 1 Lite only renders and accepts {@link #FULL_TUNNEL}; the other
 * values are kept in the persisted model as a seam for Phase 2.
 */
public enum WireGuardTunnelMode {
    FULL_TUNNEL,
    LAN_ONLY,
    CUSTOM
}
