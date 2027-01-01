package org.eblocker.server.http.ssl;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.Objects;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SslSuggestionDevice {
    private String id;
    private String name;
    private boolean sslEnabled;
    private boolean sslRecordErrorsEnabled;

    public SslSuggestionDevice() {
    }

    public SslSuggestionDevice(String id, String name, boolean sslEnabled, boolean sslRecordErrorsEnabled) {
        this.id = id;
        this.name = name;
        this.sslEnabled = sslEnabled;
        this.sslRecordErrorsEnabled = sslRecordErrorsEnabled;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public boolean isSslEnabled() { return sslEnabled; }
    public void setSslEnabled(boolean sslEnabled) { this.sslEnabled = sslEnabled; }
    public boolean isSslRecordErrorsEnabled() { return sslRecordErrorsEnabled; }
    public void setSslRecordErrorsEnabled(boolean sslRecordErrorsEnabled) { this.sslRecordErrorsEnabled = sslRecordErrorsEnabled; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SslSuggestionDevice that)) return false;
        return sslEnabled == that.sslEnabled && sslRecordErrorsEnabled == that.sslRecordErrorsEnabled
                && Objects.equals(id, that.id) && Objects.equals(name, that.name);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, name, sslEnabled, sslRecordErrorsEnabled);
    }
}
