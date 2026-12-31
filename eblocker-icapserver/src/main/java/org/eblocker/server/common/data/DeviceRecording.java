package org.eblocker.server.common.data;

import org.eblocker.server.common.recorder.RecordedDomainCounter;

import java.time.Instant;
import java.util.Map;

public class DeviceRecording {
    private final String deviceId;
    private final boolean enabled;
    private final Instant from;
    private final Instant to;
    private final Map<String, RecordedDomainCounter> domains;

    public DeviceRecording(String deviceId, boolean enabled, Instant from, Instant to,
                           Map<String, RecordedDomainCounter> domains) {
        this.deviceId = deviceId;
        this.enabled = enabled;
        this.from = from;
        this.to = to;
        this.domains = domains;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public Instant getFrom() {
        return from;
    }

    public Instant getTo() {
        return to;
    }

    public Map<String, RecordedDomainCounter> getDomains() {
        return domains;
    }
}
