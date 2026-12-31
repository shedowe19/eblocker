package org.eblocker.server.http.ssl;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.LinkedHashMap;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SslExistingRule {
    public static final String HTTPS_EXACT = "HTTPS_EXACT";
    public static final String HTTPS_TRUSTED_WEBSITE = "HTTPS_TRUSTED_WEBSITE";
    public static final String HTTPS_APP = "HTTPS_APP";
    public static final String DNS_CENTRAL_ALLOW = "DNS_CENTRAL_ALLOW";
    public static final String DNS_LOCAL_ALLOW = "DNS_LOCAL_ALLOW";

    private String type;
    private Object id;
    private String name;
    private boolean enabled;
    private Boolean includesSubdomains;
    private boolean hidden;
    private Map<String, Object> openTarget = new LinkedHashMap<>();

    public SslExistingRule() {
    }

    public SslExistingRule(String type, Object id, String name, boolean enabled,
                           Boolean includesSubdomains, Map<String, Object> openTarget) {
        this.type = type;
        this.id = id;
        this.name = name;
        this.enabled = enabled;
        this.includesSubdomains = includesSubdomains;
        this.openTarget = openTarget == null ? new LinkedHashMap<>() : new LinkedHashMap<>(openTarget);
    }

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public Object getId() { return id; }
    public void setId(Object id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public Boolean getIncludesSubdomains() { return includesSubdomains; }
    public void setIncludesSubdomains(Boolean includesSubdomains) { this.includesSubdomains = includesSubdomains; }
    public boolean isHidden() { return hidden; }
    public void setHidden(boolean hidden) { this.hidden = hidden; }
    public Map<String, Object> getOpenTarget() { return openTarget == null ? new LinkedHashMap<>() : openTarget; }
    public void setOpenTarget(Map<String, Object> openTarget) { this.openTarget = openTarget == null ? new LinkedHashMap<>() : openTarget; }
}
