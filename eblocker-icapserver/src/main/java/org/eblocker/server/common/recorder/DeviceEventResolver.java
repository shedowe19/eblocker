package org.eblocker.server.common.recorder;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Resolver metadata attached to a device event. Only identifiers and
 * protocol names are allowed; resolver payloads are never recorded.
 */
public final class DeviceEventResolver {

    private final String id;
    private final String proto;

    @JsonCreator
    public DeviceEventResolver(@JsonProperty("id") String id,
                               @JsonProperty("proto") String proto) {
        this.id = DeviceEventSanitizer.token(id, 32);
        this.proto = DeviceEventSanitizer.token(proto, 32);
    }

    public String getId() {
        return id;
    }

    public String getProto() {
        return proto;
    }
}
