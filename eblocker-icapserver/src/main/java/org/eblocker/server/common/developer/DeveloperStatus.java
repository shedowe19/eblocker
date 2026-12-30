package org.eblocker.server.common.developer;

/**
 * Status of Developer Mode and its privileged access settings.
 *
 * {@code activatedAt} is the activation time in epoch milliseconds (UTC) or
 * {@code null} when inactive. The HTTP JSON serializer omits null fields, so
 * the key is absent while inactive. No secrets are included.
 */
public class DeveloperStatus {

    private final boolean active;
    private final Long activatedAt;
    private final String deviceId;
    private final String serverUrl;
    private final boolean sshEnabled;
    private final boolean sshRunning;
    private final boolean rootPasswordSet;
    private final int sshKeyCount;

    public DeveloperStatus(boolean active, Long activatedAt, String deviceId, String serverUrl,
                           boolean sshEnabled, boolean sshRunning, boolean rootPasswordSet, int sshKeyCount) {
        this.active = active;
        this.activatedAt = activatedAt;
        this.deviceId = deviceId;
        this.serverUrl = serverUrl;
        this.sshEnabled = sshEnabled;
        this.sshRunning = sshRunning;
        this.rootPasswordSet = rootPasswordSet;
        this.sshKeyCount = sshKeyCount;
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

    public boolean isSshEnabled() {
        return sshEnabled;
    }

    public boolean isSshRunning() {
        return sshRunning;
    }

    public boolean isRootPasswordSet() {
        return rootPasswordSet;
    }

    public int getSshKeyCount() {
        return sshKeyCount;
    }
}
