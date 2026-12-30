package org.eblocker.server.common.developer;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

public class DeveloperActivationRequest {

    private final String key;

    @JsonCreator
    public DeveloperActivationRequest(@JsonProperty("key") String key) {
        this.key = key;
    }

    public String getKey() {
        return key;
    }
}
