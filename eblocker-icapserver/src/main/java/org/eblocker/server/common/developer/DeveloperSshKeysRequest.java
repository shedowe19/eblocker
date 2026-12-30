package org.eblocker.server.common.developer;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

public class DeveloperSshKeysRequest {

    private final List<String> keys;

    @JsonCreator
    public DeveloperSshKeysRequest(@JsonProperty("keys") List<String> keys) {
        this.keys = keys;
    }

    public List<String> getKeys() {
        return keys;
    }
}
