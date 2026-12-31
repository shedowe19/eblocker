package org.eblocker.server.http.model;

public class WireGuardPeerCreateRequest {

    private String name;
    private String deviceId;

    public WireGuardPeerCreateRequest() {
    }

    public WireGuardPeerCreateRequest(String name) {
        this.name = name;
    }

    public WireGuardPeerCreateRequest(String name, String deviceId) {
        this.name = name;
        this.deviceId = deviceId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }
}
