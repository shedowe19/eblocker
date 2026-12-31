package org.eblocker.server.common.data.ssl;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SslSuggestionDismissal {
    private String key;
    private Instant dismissedAt;

    public SslSuggestionDismissal() {
    }

    public SslSuggestionDismissal(String key, Instant dismissedAt) {
        this.key = key;
        this.dismissedAt = dismissedAt;
    }

    public SslSuggestionDismissal copy() {
        return new SslSuggestionDismissal(key, dismissedAt);
    }

    public String getKey() { return key; }
    public void setKey(String key) { this.key = key; }
    public Instant getDismissedAt() { return dismissedAt; }
    public void setDismissedAt(Instant dismissedAt) { this.dismissedAt = dismissedAt; }
}
