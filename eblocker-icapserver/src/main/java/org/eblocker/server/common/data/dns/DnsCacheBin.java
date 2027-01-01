package org.eblocker.server.common.data.dns;

/**
 * One UTC minute bucket of DNS cache hit/miss counters published by the
 * CoreDNS cachestats plugin in the dns_cache_bins Redis hash.
 */
public class DnsCacheBin {

    public static final long BIN_MILLIS = 60_000L;

    private final long startEpochMillis;
    private final long hits;
    private final long misses;

    public DnsCacheBin(long startEpochMillis, long hits, long misses) {
        this.startEpochMillis = startEpochMillis;
        this.hits = hits;
        this.misses = misses;
    }

    public long getStartEpochMillis() {
        return startEpochMillis;
    }

    public long getEndEpochMillis() {
        return startEpochMillis + BIN_MILLIS;
    }

    public long getHits() {
        return hits;
    }

    public long getMisses() {
        return misses;
    }
}
