package org.eblocker.server.common.data.dns;

import java.util.Objects;

public class LocalDnsZone {
    private boolean enabled;
    private String zone;
    private String targetAddress;
    private int port = 53;
    private String description;
    private String interfaceName;
    private boolean allowTor;
    private boolean allowVpn;

    public LocalDnsZone() {
    }

    public LocalDnsZone(boolean enabled, String zone, String targetAddress, int port,
                        String description, String interfaceName, boolean allowTor, boolean allowVpn) {
        this.enabled = enabled;
        this.zone = zone;
        this.targetAddress = targetAddress;
        this.port = port;
        this.description = description;
        this.interfaceName = interfaceName;
        this.allowTor = allowTor;
        this.allowVpn = allowVpn;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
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

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getInterfaceName() {
        return interfaceName;
    }

    public void setInterfaceName(String interfaceName) {
        this.interfaceName = interfaceName;
    }

    public boolean isAllowTor() {
        return allowTor;
    }

    public void setAllowTor(boolean allowTor) {
        this.allowTor = allowTor;
    }

    public boolean isAllowVpn() {
        return allowVpn;
    }

    public void setAllowVpn(boolean allowVpn) {
        this.allowVpn = allowVpn;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof LocalDnsZone)) {
            return false;
        }
        LocalDnsZone that = (LocalDnsZone) o;
        return enabled == that.enabled
                && port == that.port
                && allowTor == that.allowTor
                && allowVpn == that.allowVpn
                && Objects.equals(zone, that.zone)
                && Objects.equals(targetAddress, that.targetAddress)
                && Objects.equals(description, that.description)
                && Objects.equals(interfaceName, that.interfaceName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(enabled, zone, targetAddress, port, description, interfaceName, allowTor, allowVpn);
    }
}
