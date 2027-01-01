package org.eblocker.server.common.tor;

/**
 * Global Tor path health state used for strict-mode enforcement. {@code
 * UNKNOWN} at boot is treated fail-closed exactly like {@code OUTAGE}.
 */
public enum TorPathState {
    UNKNOWN,
    ACTIVE,
    OUTAGE;

    public String token() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    public static TorPathState fromToken(String token) {
        if (token != null) {
            for (TorPathState state : values()) {
                if (state.token().equalsIgnoreCase(token.trim())) {
                    return state;
                }
            }
        }
        return UNKNOWN;
    }
}
