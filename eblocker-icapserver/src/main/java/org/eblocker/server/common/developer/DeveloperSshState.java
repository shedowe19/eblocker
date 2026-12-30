package org.eblocker.server.common.developer;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

public class DeveloperSshState {

    private final Boolean enabled;

    public DeveloperSshState(boolean enabled) {
        this(Boolean.valueOf(enabled));
    }

    @JsonCreator
    public DeveloperSshState(@JsonProperty("enabled") Boolean enabled) {
        this.enabled = enabled;
    }

    public Boolean getEnabled() {
        return enabled;
    }

    public boolean isEnabled() {
        return Boolean.TRUE.equals(enabled);
    }
}
