package org.eblocker.server.common.data.wireguard;

import java.util.Locale;

/**
 * Per-peer client routing intent resolved into the generated client config
 * AllowedIPs. Phase 2a exposes all values only while the experiment mode is
 * FULL; Lite keeps rendering IPv4 FULL_TUNNEL and hides the routing API.
 */
public enum WireGuardTunnelMode {
    FULL_TUNNEL,
    LAN_ONLY,
    CUSTOM;

    public static WireGuardTunnelMode parse(String value) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("WireGuard tunnel mode is required.");
        }
        try {
            return WireGuardTunnelMode.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid WireGuard tunnel mode.");
        }
    }
}
