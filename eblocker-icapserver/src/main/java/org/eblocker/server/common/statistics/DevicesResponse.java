package org.eblocker.server.common.statistics;

import java.util.ArrayList;
import java.util.List;

public class DevicesResponse extends StatisticsEnvelope {

    public List<DeviceRow> devices = new ArrayList<>();
    public boolean truncated;

    public static class DeviceRow {
        public String deviceId;
        public String name;
        public List<String> ips = new ArrayList<>();
        public boolean enabled;
        public boolean online;
        public String lastSeen;
        public String lastSeenStatus;
        public String lastSeenReason;

        public Long requests;
        public Long blocked;
        public Long allowed;
        public Long partiallyBlocked;
        public String partiallyBlockedStatus;
        public String partiallyBlockedReason;
        public String windowStatus;
        public String windowReason;
        public String captureStart;
        public StatisticsEnvelope.Comparison comparison;

        public RecordingInfo recording = new RecordingInfo();
        public DomainSummary domains = new DomainSummary();
        public RoutingInfo routing = new RoutingInfo();
        public StatisticsEnvelope.LinkHint link;
    }

    public static class RecordingInfo {
        public boolean enabled;
        public String start;
        public String end;
        public String status;
        public String reason;
    }

    public static class DomainSummary {
        public long allowed;
        public long partiallyBlocked;
        public long blocked;
        public long total;
        public long dnsRequests;
        public long patternDecisions;
        public String status;
        public String reason;
        public String recordingStart;
        public String recordingEnd;
    }

    public static class RoutingInfo {
        public boolean tor;
        public boolean torEffective;
        public Integer vpnProfileId;
        public boolean vpn;
        public boolean vpnEffective;
    }
}
