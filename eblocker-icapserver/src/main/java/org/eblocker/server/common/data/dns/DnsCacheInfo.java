package org.eblocker.server.common.data.dns;

import java.util.List;

public class DnsCacheInfo {
    private final boolean available;
    private final long hits;
    private final long misses;
    private final long totalLookups;
    private final Double hitRate;
    private final Long windowStart;
    private final Long windowEnd;
    private final Long lastFlush;
    private final Long lastRestart;
    private final long restarts;
    private final long flushes;
    private final List<LocalDnsZoneStats> localZones;
    private final ResolverStats upstream;

    public DnsCacheInfo(boolean available, long hits, long misses, Double hitRate,
                        Long windowStart, Long windowEnd, Long lastFlush, Long lastRestart,
                        long restarts, long flushes,
                        List<LocalDnsZoneStats> localZones, ResolverStats upstream) {
        this.available = available;
        this.hits = hits;
        this.misses = misses;
        this.totalLookups = hits + misses;
        this.hitRate = hitRate;
        this.windowStart = windowStart;
        this.windowEnd = windowEnd;
        this.lastFlush = lastFlush;
        this.lastRestart = lastRestart;
        this.restarts = restarts;
        this.flushes = flushes;
        this.localZones = localZones;
        this.upstream = upstream;
    }

    public static DnsCacheInfo unavailable(List<LocalDnsZoneStats> localZones, ResolverStats upstream) {
        return new DnsCacheInfo(false, 0, 0, null, null, null, null, null, 0, 0, localZones, upstream);
    }

    public boolean isAvailable() {
        return available;
    }

    public long getHits() {
        return hits;
    }

    public long getMisses() {
        return misses;
    }

    public long getTotalLookups() {
        return totalLookups;
    }

    public Double getHitRate() {
        return hitRate;
    }

    public Long getWindowStart() {
        return windowStart;
    }

    public Long getWindowEnd() {
        return windowEnd;
    }

    public Long getLastFlush() {
        return lastFlush;
    }

    public Long getLastRestart() {
        return lastRestart;
    }

    public long getRestarts() {
        return restarts;
    }

    public long getFlushes() {
        return flushes;
    }

    public List<LocalDnsZoneStats> getLocalZones() {
        return localZones;
    }

    public ResolverStats getUpstream() {
        return upstream;
    }
}
