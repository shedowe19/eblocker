package org.eblocker.server.http.model;

/**
 * A tracked device in a provider assignment request that is currently routed
 * through Tor or a VPN Connect profile and would be reassigned.
 */
public class WireGuardProviderDeviceConflict {

    public static final String TOR = "TOR";
    public static final String VPN_CONNECT = "VPN_CONNECT";
    public static final String WIREGUARD_PROVIDER = "WIREGUARD_PROVIDER";

    private String deviceId;
    private String deviceName;
    private String reason;

    public WireGuardProviderDeviceConflict() {
    }

    public WireGuardProviderDeviceConflict(String deviceId, String deviceName, String reason) {
        this.deviceId = deviceId;
        this.deviceName = deviceName;
        this.reason = reason;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }

    public String getDeviceName() {
        return deviceName;
    }

    public void setDeviceName(String deviceName) {
        this.deviceName = deviceName;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }
}
