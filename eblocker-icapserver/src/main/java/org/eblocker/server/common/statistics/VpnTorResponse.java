package org.eblocker.server.common.statistics;

import java.util.ArrayList;
import java.util.List;

public class VpnTorResponse extends StatisticsEnvelope {

    public TorBlock tor = new TorBlock();
    public List<RoutedDevice> routedDevices = new ArrayList<>();
    public boolean routedDevicesTruncated;
    public List<VpnProfileEntry> vpnProfiles = new ArrayList<>();
    public boolean vpnProfilesTruncated;
    public List<ActiveVpnRouting> activeVpnRouting = new ArrayList<>();
    public VpnServerBlock vpnServer = new VpnServerBlock();
    public List<StatisticsEnvelope.LinkHint> links = new ArrayList<>();
    public List<MissingField> missingData = new ArrayList<>();
    public StatisticsEnvelope.Comparison comparison;

    public static class TorBlock {
        public String state;
        public Boolean controlConnectionAvailable;
        public boolean enabled;
        public int routedDeviceCount;
        public List<String> exitNodeCountries = new ArrayList<>();
        public String status;
        public String reason;
        public List<MissingField> missing = new ArrayList<>();
    }

    public static class MissingField {
        public String id;
        public String status;
        public String reason;
    }

    public static class RoutedDevice {
        public String deviceId;
        public String name;
        public boolean enabled;
        public boolean tor;
        public boolean torEffective;
        public Integer vpnProfileId;
        public boolean vpn;
        public boolean vpnEffective;
        public String dnsPath;
    }

    public static class VpnProfileEntry {
        public Integer id;
        public String name;
        public boolean enabled;
        public boolean temporary;
        public String status;
        public String reason;
        public VpnStatusBlock runtime = new VpnStatusBlock();
    }

    public static class VpnStatusBlock {
        public Boolean active;
        public Boolean up;
        public Integer exitStatus;
        public List<String> devices = new ArrayList<>();
    }

    public static class ActiveVpnRouting {
        public Integer profileId;
        public String name;
        public boolean up;
        public List<String> devices = new ArrayList<>();
    }

    public static class VpnServerBlock {
        public String status;
        public String reason;
        public Boolean running;
        public Boolean firstStart;
        public String host;
        public Integer mappedPort;
        public String externalAddressType;
        public String portForwardingMode;
    }
}
