package org.eblocker.server.common.developer;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

public class DeveloperToolRequest {

    private final String host;
    private final String name;
    private final String type;

    @JsonCreator
    public DeveloperToolRequest(@JsonProperty("host") String host,
                                @JsonProperty("name") String name,
                                @JsonProperty("type") String type) {
        this.host = host;
        this.name = name;
        this.type = type;
    }

    public String getHost() {
        return host;
    }

    public String getName() {
        return name;
    }

    public String getType() {
        return type;
    }
}
