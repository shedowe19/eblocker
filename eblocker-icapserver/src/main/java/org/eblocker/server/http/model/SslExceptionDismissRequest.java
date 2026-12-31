package org.eblocker.server.http.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SslExceptionDismissRequest {
    private String key;

    public String getKey() { return key; }
    public void setKey(String key) { this.key = key; }
}
