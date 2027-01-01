package org.eblocker.server.common.data.wireguard;

import java.util.Locale;

/**
 * Provider-side routing mode for outgoing tunnel traffic. Kept separate from
 * the server peer {@link WireGuardTunnelMode} on purpose so outgoing provider
 * policy and inbound server peer policy are never conflated in persistence,
 * API fields or UI labels.
 */
public enum WireGuardProviderRoutingMode {
    FULL_TUNNEL,
    LAN_ONLY,
    CUSTOM;

    public static WireGuardProviderRoutingMode parse(String value) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("WireGuard provider routing mode is required.");
        }
        try {
            return WireGuardProviderRoutingMode.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid WireGuard provider routing mode.");
        }
    }
}
