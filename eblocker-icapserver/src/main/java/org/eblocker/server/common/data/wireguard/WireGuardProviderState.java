package org.eblocker.server.common.data.wireguard;

import java.util.Locale;

/**
 * Provider runtime states. Phase 3a actively implements DISABLED, STARTING
 * and CONNECTED (plus ERROR after a failed first start and STOPPING during
 * disable); DEGRADED and full SWITCHING rollback semantics follow in 3b.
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
