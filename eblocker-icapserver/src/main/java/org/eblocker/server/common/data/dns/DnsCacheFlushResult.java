package org.eblocker.server.common.data.dns;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Result of a DNS cache flush request. Publishing the flush command only requests the flush;
 * the DNS service confirms it asynchronously, so the HTTP response must not claim success
 * until a confirmed result is returned.
 */
public class DnsCacheFlushResult {
    private final boolean requested;
    private final boolean confirmed;

    @JsonCreator
    public DnsCacheFlushResult(@JsonProperty("requested") boolean requested,
                               @JsonProperty("confirmed") boolean confirmed) {
        this.requested = requested;
        this.confirmed = confirmed;
    }

    public static DnsCacheFlushResult requested() {
        return new DnsCacheFlushResult(true, false);
    }

    public static DnsCacheFlushResult confirmed() {
        return new DnsCacheFlushResult(true, true);
    }

    public boolean isRequested() {
        return requested;
    }

    public boolean isConfirmed() {
        return confirmed;
    }
}
