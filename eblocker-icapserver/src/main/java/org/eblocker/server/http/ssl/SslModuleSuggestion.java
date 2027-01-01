package org.eblocker.server.http.ssl;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.eblocker.server.common.squid.FailedConnection;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SslModuleSuggestion extends FailedConnection {
    private Integer id;
    private String name;
    private boolean enabled;
    private List<SslSuggestionDevice> devices = new ArrayList<>();
    private List<String> errorCategories = new ArrayList<>();
    private List<SslExistingRule> existingRules = new ArrayList<>();
    private boolean dismissed;

    public SslModuleSuggestion(List<String> deviceIds,
                               List<String> domains,
                               List<String> errors,
                               Instant lastOccurrence,
                               List<Instant> occurrences,
                               Integer totalCount,
                               Instant firstOccurrence,
                               Integer id,
                               String name,
                               boolean enabled,
                               List<SslSuggestionDevice> devices,
                               List<String> errorCategories,
                               List<SslExistingRule> existingRules,
                               boolean dismissed) {
        super(deviceIds, domains, errors, lastOccurrence, occurrences, totalCount, firstOccurrence);
        this.id = id;
        this.name = name;
        this.enabled = enabled;
        this.devices = devices == null ? new ArrayList<>() : new ArrayList<>(devices);
        this.errorCategories = errorCategories == null ? new ArrayList<>() : errorCategories;
        this.existingRules = existingRules == null ? new ArrayList<>() : existingRules;
        this.dismissed = dismissed;
    }

    public Integer getId() { return id; }
    public String getName() { return name; }
    public boolean isEnabled() { return enabled; }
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
    public List<SslExistingRule> getExistingRules() { return existingRules == null ? new ArrayList<>() : existingRules; }
    public boolean isDismissed() { return dismissed; }
}
