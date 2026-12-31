package org.eblocker.server.common.data.wireguard;

/**
 * Persisted experiment mode of the developer-only WireGuard server.
 *
 * {@code AUS} is the default fully off state. {@code LITE} is the IPv4-only
 * full-tunnel server experiment; {@code FULL} adds per-peer routing and the
 * dual-stack IPv6 tunnel (ULA, NAT66, DNS push, MTU 1280).
 */
public enum WireGuardExperimentMode {
    AUS,
    LITE,
    FULL;

    public static WireGuardExperimentMode parse(String value) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("WireGuard mode is required.");
        }
        try {
            return WireGuardExperimentMode.valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid WireGuard mode.");
        }
    }
}
