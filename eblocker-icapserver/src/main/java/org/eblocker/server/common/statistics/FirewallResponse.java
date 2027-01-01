package org.eblocker.server.common.statistics;

import java.util.ArrayList;
import java.util.List;

public class FirewallResponse extends StatisticsEnvelope {

    public WindowTotals totals = new WindowTotals();
    public DomainTotals domains = new DomainTotals();
    public List<TopDomain> topDomains = new ArrayList<>();
    public long totalDomains;
    public boolean topDomainsTruncated;
    public RecordingBlock recording = new RecordingBlock();
    public StatisticsEnvelope.Comparison comparison;

    public static class WindowTotals {
        public Long queries;
        public Long blocked;
        public Long allowed;
        public String status;
        public String reason;
        public String captureStart;
        public String source;
    }

    public static class DomainTotals {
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

    public static class TopDomain {
        public String domain;
        public String status;
        public long requests;
        public long dnsRequests;
        public long patternDecisions;
        public long blockedRequests;
        public long allowedRequests;
        public long patternBlocked;
        public long patternPassed;
        public List<String> deviceIds = new ArrayList<>();
    }

    public static class RecordingBlock {
        public Boolean enabled;
        public String start;
        public String end;
        public String captureStart;
        public String status;
        public String reason;
    }
}
