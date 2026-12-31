package org.eblocker.server.common.data.wireguard;

/**
 * Persisted experiment mode of the developer-only WireGuard server.
 *
 * {@code AUS} is the default fully off state. {@code LITE} is the IPv4-only
 * server experiment implemented in Phase 1; {@code FULL} is reserved for the
 * dual-stack phase and is rejected by Phase 1 transitions and preflight.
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
