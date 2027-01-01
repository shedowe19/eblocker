package org.eblocker.server.common.tor;

import java.time.Instant;

/**
 * One bounded, secret-free Tor control event (STATUS_CLIENT / NOTICE / WARN /
 * ERR) stored in the Redis disturbance ring. Only allowlisted sanitized text is
 * kept; control secrets and authentication data never enter this type.
 */
public final class TorDisturbanceEvent {

    public static final int SCHEMA_VERSION = 1;
    public static final int MAX_MESSAGE_LENGTH = 300;

    private final int v;
    private final Instant at;
    private final String level;
    private final String event;
    private final String message;
    private final Instant processStartAt;

    public TorDisturbanceEvent(int v, Instant at, String level, String event, String message, Instant processStartAt) {
        this.v = v;
        this.at = at;
        this.level = level;
        this.event = event;
        this.message = message;
        this.processStartAt = processStartAt;
    }

    public TorDisturbanceEvent(Instant at, String level, String event, String message, Instant processStartAt) {
        this(SCHEMA_VERSION, at, level, event, message, processStartAt);
    }

    public int getV() {
        return v;
    }

    public Instant getAt() {
        return at;
    }

    public String getLevel() {
        return level;
    }

    public String getEvent() {
        return event;
    }

    public String getMessage() {
        return message;
    }

    public Instant getProcessStartAt() {
        return processStartAt;
    }
}
