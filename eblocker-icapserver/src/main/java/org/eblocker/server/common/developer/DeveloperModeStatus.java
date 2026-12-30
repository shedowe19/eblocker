package org.eblocker.server.common.developer;

public class DeveloperModeStatus {

    private final boolean active;
    private final Long activatedAt;
    private final String deviceId;
    private final String serverUrl;

    public DeveloperModeStatus(boolean active, Long activatedAt, String deviceId, String serverUrl) {
        this.active = active;
        this.activatedAt = activatedAt;
        this.deviceId = deviceId;
        this.serverUrl = serverUrl;
    }

    public boolean isActive() {
        return active;
    }

    public Long getActivatedAt() {
        return activatedAt;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public String getServerUrl() {
        return serverUrl;
    }
}
