package org.eblocker.server.http.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SslTempExceptionRequest {
    private String host;
    private List<String> deviceIds;
    private Integer durationMinutes;
    private String source;

    public String getHost() { return host; }
    public void setHost(String host) { this.host = host; }
    public List<String> getDeviceIds() { return deviceIds; }
    public void setDeviceIds(List<String> deviceIds) { this.deviceIds = deviceIds; }
    public Integer getDurationMinutes() { return durationMinutes; }
    public void setDurationMinutes(Integer durationMinutes) { this.durationMinutes = durationMinutes; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
}
