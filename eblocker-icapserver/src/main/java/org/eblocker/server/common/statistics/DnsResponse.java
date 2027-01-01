package org.eblocker.server.common.statistics;

import java.util.ArrayList;
import java.util.List;

public class DnsResponse extends StatisticsEnvelope {

    public List<ResolverEntry> resolvers = new ArrayList<>();
    public CacheBlock cache = new CacheBlock();
    public List<LocalZoneEntry> localZones = new ArrayList<>();
    public boolean localZonesTruncated;

    public static class ResolverEntry {
        public String id;
        public String name;
        public String status;
        public String reason;
        public String captureStart;
        public ResolverSummary summary = new ResolverSummary();
        public StatisticsEnvelope.Comparison aggregateComparison;
        public List<NameServerEntry> nameservers = new ArrayList<>();
    }

    public static class ResolverSummary {
        public long valid;
        public long invalid;
        public long timeout;
        public long error;
        public long total;
        public Long medianMs;
        public Long averageMs;
        public Long minMs;
        public Long maxMs;
        public String rating;
        public String reliabilityRating;
        public String responseTimeRating;
        public String status;
        public String reason;
    }

    public static class NameServerEntry {
        public String name;
        public ResolverSummary summary = new ResolverSummary();
        public ComparisonSummary comparison = new ComparisonSummary();
        public String seriesId;
        public String status;
        public String reason;
    }

    public static class ComparisonSummary {
        public String status;
        public String reason;
        public ResolverSummary summary;
        public String compareFrom;
        public String compareTo;
    }

    public static class CacheBlock {
        public String status;
        public String reason;
        public String captureStart;
        public String note;
        public boolean available;
        public Long hits;
        public Long misses;
        public Long totalLookups;
        public Double hitRate;
        public String hitRateStatus;
        public String hitRateReason;
        public String windowStart;
        public String windowEnd;
        public String windowStatus;
        public String windowReason;
        public StatisticsEnvelope.Comparison comparison;
        public CacheSinceBoot sinceBoot = new CacheSinceBoot();
    }

    public static class CacheSinceBoot {
        public Long restarts;
        public Long flushes;
        public String lastFlush;
        public String lastRestart;
        public String reference;
        public String referenceKind;
        public String scope = "sinceBoot";
        public String status;
        public String reason;
    }

    public static class LocalZoneEntry {
        public String zone;
        public long hits;
        public long errors;
        public double latencyMsAvg;
        public long latencyCount;
    }
}
