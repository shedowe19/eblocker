package org.eblocker.server.http.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SslExceptionPreviewRequest {
    private String action;
    private String host;
    private List<String> deviceIds;
    private Integer durationMinutes;

    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }
    public String getHost() { return host; }
    public void setHost(String host) { this.host = host; }
    public List<String> getDeviceIds() { return deviceIds; }
    public void setDeviceIds(List<String> deviceIds) { this.deviceIds = deviceIds; }
    public Integer getDurationMinutes() { return durationMinutes; }
    public void setDurationMinutes(Integer durationMinutes) { this.durationMinutes = durationMinutes; }
}
