package org.eblocker.server.common.data.wireguard;

import java.util.Locale;

/**
 * Provider runtime states. Phase 3b implements all transitions: DISABLED,
 * STARTING, CONNECTED, DEGRADED (health/retry/kill switch), SWITCHING
 * (profile A to B with rollback), ERROR and STOPPING.
 */
public enum WireGuardProviderState {
    DISABLED,
    STARTING,
    CONNECTED,
    DEGRADED,
    SWITCHING,
    ERROR,
    STOPPING;

    public static WireGuardProviderState parse(String value) {
        if (value == null || value.trim().isEmpty()) {
            return DISABLED;
        }
        try {
            return WireGuardProviderState.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return ERROR;
        }
    }
}
