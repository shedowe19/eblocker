package org.eblocker.server.http.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SslExactExceptionRequest {
    private String host;
    private String label;

    public String getHost() { return host; }
    public void setHost(String host) { this.host = host; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
}
