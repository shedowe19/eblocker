package org.eblocker.server.common.statistics;

import java.util.ArrayList;
import java.util.List;

public class DnsResponse extends StatisticsEnvelope {

    public List<ResolverEntry> resolvers = new ArrayList<>();
    public List<CompareSeries> compareSeries = new ArrayList<>();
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
        public TimeoutBreakdown timeouts = new TimeoutBreakdown();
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
        public TimeoutBreakdown timeouts = new TimeoutBreakdown();
        public String seriesId;
        public String compareSeriesId;
        public String status;
        public String reason;
    }

    /**
     * Additive P1.5 (#96) timeout breakdown for a resolver or nameserver.
     * Counts/rates are derived from the existing NameServerStats timeout and
     * total counters; rates are only emitted with a known denominator.
     */
    public static class TimeoutBreakdown {
        public Long count;
        public Long total;
        public Double ratePercent;
        public String rateStatus;
        public String rateReason;
        public Long compareCount;
        public Long compareTotal;
        public Double compareRatePercent;
        public StatisticsEnvelope.Comparison comparison;
        public StatisticsEnvelope.Comparison rateComparison;
    }

    /**
     * Additive P1.5 (#96) aligned comparison series for a nameserver. Points
     * mirror the existing series.comparePoints structure and stay within
     * [compareFrom, compareTo] (≤240 points).
     */
    public static class CompareSeries {
        public String id;
        public String windowSeriesId;
        public String resolver;
        public String nameServer;
        public String unit;
        public String scope = "compare";
        public String status;
        public String reason;
        public String from;
        public String to;
        public String captureStart;
        public Long resolutionSeconds;
        public List<java.util.Map<String, Object>> points = new ArrayList<>();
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
        public Boolean windowScoped;
        public String windowScopedReason;
        public String windowScopedNote;
        public WindowCacheCounters windowCounters = new WindowCacheCounters();
    }

    /**
     * Additive P1.5 (#96) UI model for analysis-window filtered cache counters.
     * Built from CoreDNS cachestats 1-minute time bins (dns_cache_bins Redis
     * hash) clipped to the requested and comparison windows. When no bins are
     * available (legacy CoreDNS/source) the block falls back to the honest
     * missing/no_time_dimension model.
     */
    public static class WindowCacheCounters {
        public String status;
        public String reason;
        public String captureStart;
        public String from;
        public String to;
        public String binsStatus;
        public String binsReason;
        public Long resolutionSeconds;
        public Long retentionSeconds;
        public Long flushIntervalSeconds;
        public String coverageNote;
        public String firstBin;
        public String lastBin;
        public String coveredFrom;
        public String coveredTo;
        public int binsIncluded;
        public int boundaryBins;
        public boolean boundaryPartial;
        public boolean coveragePartial;
        public boolean retentionTruncated;
        public int compareBinsIncluded;
        public int compareBoundaryBins;
        public boolean compareBoundaryPartial;
        public boolean compareCoveragePartial;
        public boolean compareRetentionTruncated;
        public String compareCoveredFrom;
        public String compareCoveredTo;
        public Long hits;
        public Long misses;
        public Long totalLookups;
        public Double hitRate;
        public String hitRateStatus;
        public String hitRateReason;
        public Long compareHits;
        public Long compareMisses;
        public Long compareTotalLookups;
        public Double compareHitRate;
        public String compareHitRateStatus;
        public String compareHitRateReason;
        public StatisticsEnvelope.Comparison comparison;
        public StatisticsEnvelope.Comparison hitsComparison;
        public StatisticsEnvelope.Comparison missesComparison;
        public StatisticsEnvelope.Comparison hitRateComparison;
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
