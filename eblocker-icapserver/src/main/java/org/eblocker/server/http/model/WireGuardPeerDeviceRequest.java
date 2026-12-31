package org.eblocker.server.http.model;

/**
 * Request body for binding/unbinding a WireGuard server peer to an eBlocker
 * device. A null or blank deviceId explicitly unbinds the peer.
 */
public class WireGuardPeerDeviceRequest {

    private String deviceId;

    public WireGuardPeerDeviceRequest() {
    }

    public WireGuardPeerDeviceRequest(String deviceId) {
        this.deviceId = deviceId;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }
}
