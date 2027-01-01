package org.eblocker.server.common.statistics;

import java.util.ArrayList;
import java.util.List;

public class SystemResponse extends StatisticsEnvelope {

    public SystemSnapshot system = new SystemSnapshot();
    public List<ServiceEntry> services = new ArrayList<>();
    public boolean servicesTruncated;
    public String servicesStatus;
    public String servicesReason;
    public UpdateInfo update = new UpdateInfo();
    public List<EventEntry> events = new ArrayList<>();
    public boolean eventsTruncated;
    public StatisticsEnvelope.Comparison comparison;

    public static class SystemSnapshot {
        public String status;
        public String reason;
        public boolean snapshotOnly = true;
        public String captureStart;
        public Double uptimeSeconds;
        public Double loadAverage;
        public Integer processors;
        public Long memoryTotalBytes;
        public Long memoryAvailableBytes;
        public Long memoryFreeBytes;
        public String diskPath;
        public Long diskTotalBytes;
        public Long diskUsableBytes;
        public List<InterfaceEntry> interfaces = new ArrayList<>();
        public List<RouteEntry> routes = new ArrayList<>();
        public boolean interfacesTruncated;
        public boolean routesTruncated;
    }

    public static class InterfaceEntry {
        public String name;
        public String displayName;
        public boolean up;
        public boolean loopback;
        public List<String> addresses = new ArrayList<>();
    }

    public static class RouteEntry {
        public String interfaceName;
        public String destination;
        public String gateway;
        public String mask;
        public int flags;
        public int metric;
    }

    public static class ServiceEntry {
        public String unit;
        public String activeState;
        public String subState;
        public int restarts;
    }

    public static class UpdateInfo {
        public String status;
        public String reason;
        public boolean snapshotOnly = true;
        public String state;
        public Boolean updating;
        public Boolean downloading;
        public Boolean checking;
        public Boolean recovering;
        public Boolean updatesAvailable;
        public Boolean automaticUpdatesActivated;
        public Boolean automaticUpdatesAllowed;
        public Boolean disabled;
        public Boolean lastUpdateAttemptFailed;
        public String lastAutomaticUpdate;
        public String nextAutomaticUpdate;
        public String projectVersion;
        public String listsPacketVersion;
        public String lastUpdateTime;
        public List<String> updateablePackages = new ArrayList<>();
        public boolean updateablePackagesTruncated;
    }

    public static class EventEntry {
        public String type;
        public String timestamp;
    }
}
