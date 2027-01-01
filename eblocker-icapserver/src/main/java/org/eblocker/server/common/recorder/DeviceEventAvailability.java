package org.eblocker.server.common.recorder;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * Availability of a stage in the bounded device event layer.
 */
public enum DeviceEventAvailability {
    MEASURED("measured"),
    NOT_INSTRUMENTED("not_instrumented"),
    NO_DATA("no_data"),
    DROPPED("dropped"),
    EXPIRED("expired"),
    PRIVACY_DISABLED("privacy_disabled");

    private final String value;

    DeviceEventAvailability(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static DeviceEventAvailability fromValue(String value) {
        if (value == null) {
            return null;
        }
        for (DeviceEventAvailability availability : values()) {
            if (availability.value.equalsIgnoreCase(value)) {
                return availability;
            }
        }
        throw new IllegalArgumentException("Unknown event availability");
    }
}
