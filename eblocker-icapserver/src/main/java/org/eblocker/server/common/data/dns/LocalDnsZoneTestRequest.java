package org.eblocker.server.common.data.dns;

public class LocalDnsZoneTestRequest {
    private String zone;
    private String targetAddress;
    private int port = 53;
    private String interfaceName;
    private String name;
    private String type = "A";

    public LocalDnsZoneTestRequest() {
    }

    public LocalDnsZoneTestRequest(String zone, String targetAddress, int port, String interfaceName, String name, String type) {
        this.zone = zone;
        this.targetAddress = targetAddress;
        this.port = port;
        this.interfaceName = interfaceName;
        this.name = name;
        this.type = type;
    }

    public String getZone() {
        return zone;
    }

    public void setZone(String zone) {
        this.zone = zone;
    }

    public String getTargetAddress() {
        return targetAddress;
    }

    public void setTargetAddress(String targetAddress) {
        this.targetAddress = targetAddress;
    }

    public int getPort() {
        return port;
    }

    public void setPort(int port) {
        this.port = port;
    }

    public String getInterfaceName() {
        return interfaceName;
    }

    public void setInterfaceName(String interfaceName) {
        this.interfaceName = interfaceName;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }
}
