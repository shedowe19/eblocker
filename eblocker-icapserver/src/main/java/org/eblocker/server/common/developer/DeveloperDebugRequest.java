package org.eblocker.server.common.developer;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

public class DeveloperDebugRequest {

    private final Boolean icapserver;
    private final Boolean squid;
    private final Boolean unbound;
    private final Boolean tlsForwarder;
    private final Boolean quicProxy;

    @JsonCreator
    public DeveloperDebugRequest(@JsonProperty("icapserver") Boolean icapserver,
                                 @JsonProperty("squid") Boolean squid,
                                 @JsonProperty("unbound") Boolean unbound,
                                 @JsonProperty("tlsForwarder") Boolean tlsForwarder,
                                 @JsonProperty("quicProxy") Boolean quicProxy) {
        this.icapserver = icapserver;
        this.squid = squid;
        this.unbound = unbound;
        this.tlsForwarder = tlsForwarder;
        this.quicProxy = quicProxy;
    }

    public Boolean getIcapserver() {
        return icapserver;
    }

    public Boolean getSquid() {
        return squid;
    }

    public Boolean getUnbound() {
        return unbound;
    }

    public Boolean getTlsForwarder() {
        return tlsForwarder;
    }

    public Boolean getQuicProxy() {
        return quicProxy;
    }
}
