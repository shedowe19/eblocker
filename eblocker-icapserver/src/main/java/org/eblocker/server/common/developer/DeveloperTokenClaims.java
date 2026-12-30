package org.eblocker.server.common.developer;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class DeveloperTokenClaims {

    private final int v;
    private final String kid;
    private final String deviceId;
    private final long iat;
    private final String jti;

    @JsonCreator
    public DeveloperTokenClaims(@JsonProperty("v") int v,
                                @JsonProperty("kid") String kid,
                                @JsonProperty("deviceId") String deviceId,
                                @JsonProperty("iat") long iat,
                                @JsonProperty("jti") String jti) {
        this.v = v;
        this.kid = kid;
        this.deviceId = deviceId;
        this.iat = iat;
        this.jti = jti;
    }

    @JsonProperty("v")
    public int getV() {
        return v;
    }

    @JsonProperty("kid")
    public String getKid() {
        return kid;
    }

    @JsonProperty("deviceId")
    public String getDeviceId() {
        return deviceId;
    }

    @JsonProperty("iat")
    public long getIat() {
        return iat;
    }

    @JsonProperty("jti")
    public String getJti() {
        return jti;
    }
}
