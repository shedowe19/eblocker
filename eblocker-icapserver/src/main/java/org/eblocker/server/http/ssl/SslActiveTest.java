package org.eblocker.server.http.ssl;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.eblocker.server.common.data.ssl.SslTempException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public class SslActiveTest {
    private String id;
    private Instant expiresAt;
    private SslTempException.Scope scope;
    private List<String> deviceIds = new ArrayList<>();

    public SslActiveTest() {
    }

    public SslActiveTest(SslTempException exception) {
        this.id = exception.getId();
        this.expiresAt = exception.getExpiresAt();
        this.scope = exception.getScope();
        this.deviceIds = exception.getDeviceIds();
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
    public SslTempException.Scope getScope() { return scope; }
    public void setScope(SslTempException.Scope scope) { this.scope = scope; }
    public List<String> getDeviceIds() { return deviceIds == null ? new ArrayList<>() : new ArrayList<>(deviceIds); }
    public void setDeviceIds(List<String> deviceIds) { this.deviceIds = deviceIds == null ? new ArrayList<>() : new ArrayList<>(deviceIds); }
}
