package org.eblocker.server.common.tor;

import java.time.Instant;

/**
 * Secret-free snapshot of the control connection state for the Tor read model.
 */
public final class TorControlConnectionState {

    private final boolean requestConnected;
    private final boolean eventConnected;
    private final Instant lastAttemptAt;
    private final Instant lastConnectedAt;
    private final Instant eventLastConnectedAt;
    private final String lastError;
    private final Instant lastErrorAt;
    private final Instant lastReconnectFailureAt;
    private final String lastReconnectFailureReason;

    public TorControlConnectionState(boolean requestConnected,
                                     boolean eventConnected,
                                     Instant lastAttemptAt,
                                     Instant lastConnectedAt,
                                     Instant eventLastConnectedAt,
                                     String lastError,
                                     Instant lastErrorAt,
                                     Instant lastReconnectFailureAt,
                                     String lastReconnectFailureReason) {
        this.requestConnected = requestConnected;
        this.eventConnected = eventConnected;
        this.lastAttemptAt = lastAttemptAt;
        this.lastConnectedAt = lastConnectedAt;
        this.eventLastConnectedAt = eventLastConnectedAt;
        this.lastError = lastError;
        this.lastErrorAt = lastErrorAt;
        this.lastReconnectFailureAt = lastReconnectFailureAt;
        this.lastReconnectFailureReason = lastReconnectFailureReason;
    }

    public boolean isRequestConnected() {
        return requestConnected;
    }

    public boolean isEventConnected() {
        return eventConnected;
    }

    public Instant getLastAttemptAt() {
        return lastAttemptAt;
    }

    public Instant getLastConnectedAt() {
        return lastConnectedAt;
    }

    public Instant getEventLastConnectedAt() {
        return eventLastConnectedAt;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getLastErrorAt() {
        return lastErrorAt;
    }

    public Instant getLastReconnectFailureAt() {
        return lastReconnectFailureAt;
    }

    public String getLastReconnectFailureReason() {
        return lastReconnectFailureReason;
    }
}
