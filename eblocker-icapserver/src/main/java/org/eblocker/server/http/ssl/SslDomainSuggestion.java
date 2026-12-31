package org.eblocker.server.http.ssl;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.eblocker.server.common.squid.FailedConnection;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Additive suggestion metadata for a domain/IP entry. Inherits all legacy
 * FailedConnection getters (deviceIds, domains, raw errors, occurrences,
 * lastOccurrence) so existing Java callers keep working.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SslDomainSuggestion extends FailedConnection {
    private String domain;
    private String kind;
    private List<SslSuggestionDevice> devices = new ArrayList<>();
    private List<String> errorCategories = new ArrayList<>();
    private int windowDays = 7;
    private List<SslExistingRule> existingRules = new ArrayList<>();
    private SslActiveTest activeTest;
    private boolean dismissed;

    public SslDomainSuggestion(List<String> deviceIds,
                               List<String> domains,
                               List<String> errors,
                               Instant lastOccurrence,
                               List<Instant> occurrences,
                               Integer totalCount,
                               Instant firstOccurrence,
                               String domain,
                               String kind,
                               List<SslSuggestionDevice> devices,
                               List<String> errorCategories,
                               List<SslExistingRule> existingRules,
                               SslActiveTest activeTest,
                               boolean dismissed) {
        super(deviceIds, domains, errors, lastOccurrence, occurrences, totalCount, firstOccurrence);
        this.domain = domain;
        this.kind = kind;
        this.devices = devices == null ? new ArrayList<>() : new ArrayList<>(devices);
        this.errorCategories = errorCategories == null ? new ArrayList<>() : new ArrayList<>(errorCategories);
        this.existingRules = existingRules == null ? new ArrayList<>() : new ArrayList<>(existingRules);
        this.activeTest = activeTest;
        this.dismissed = dismissed;
    }

    public String getDomain() { return domain; }
    public String getKind() { return kind; }
    public List<SslSuggestionDevice> getDevices() { return devices == null ? new ArrayList<>() : devices; }
    @JsonProperty("errors")
    public List<String> getErrorCategories() { return errorCategories == null ? new ArrayList<>() : errorCategories; }
    @JsonProperty("rawErrors")
    public List<String> getRawErrors() { return super.getErrors(); }
    @JsonProperty("occurrenceCount")
    public int getOccurrenceCount() { return getTotalCount(); }
    @Override
    @JsonIgnore
    public List<String> getErrors() { return super.getErrors(); }
    public int getWindowDays() { return windowDays; }
    public List<SslExistingRule> getExistingRules() { return existingRules == null ? new ArrayList<>() : existingRules; }
    public SslActiveTest getActiveTest() { return activeTest; }
    public boolean isDismissed() { return dismissed; }
}
