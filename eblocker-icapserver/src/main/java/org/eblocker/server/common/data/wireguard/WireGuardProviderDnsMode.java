package org.eblocker.server.common.data.wireguard;

import java.util.Locale;

/**
 * Provider DNS mode: {@code PROFILE} resolves through the profile's DNS
 * servers via the tunnel (resolver bound to the wg1 tunnel address),
 * {@code DEFAULT} uses the eBlocker default resolver over WAN.
 */
public enum WireGuardProviderDnsMode {
    PROFILE,
    DEFAULT;

    public static WireGuardProviderDnsMode parse(String value) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("WireGuard provider DNS mode is required.");
        }
        try {
            return WireGuardProviderDnsMode.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid WireGuard provider DNS mode.");
        }
    }
}
