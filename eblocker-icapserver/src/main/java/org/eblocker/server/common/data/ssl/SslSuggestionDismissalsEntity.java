package org.eblocker.server.common.data.ssl;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SslSuggestionDismissalsEntity {
    private List<SslSuggestionDismissal> dismissals = new ArrayList<>();

    public SslSuggestionDismissalsEntity() {
    }

    public SslSuggestionDismissalsEntity(List<SslSuggestionDismissal> dismissals) {
        this.dismissals = dismissals == null ? new ArrayList<>() : new ArrayList<>(dismissals);
    }

    public List<SslSuggestionDismissal> getDismissals() { return dismissals == null ? new ArrayList<>() : dismissals; }
    public void setDismissals(List<SslSuggestionDismissal> dismissals) { this.dismissals = dismissals == null ? new ArrayList<>() : dismissals; }
}
