package org.eblocker.server.common.statistics;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * Small bounded in-memory response cache keyed by endpoint and the canonical
 * context query. Entries expire after a short TTL and the least recently used
 * entry is evicted when the capacity is exceeded.
 */
public class StatisticsCache {

    private final Clock clock;
    private final Duration ttl;
    private final int maxEntries;
    private final Map<String, Entry> entries = new LinkedHashMap<>(16, 0.75f, true);
    private long hits;
    private long misses;
    private long evictions;

    public StatisticsCache(Clock clock, Duration ttl, int maxEntries) {
        this.clock = clock != null ? clock : Clock.systemUTC();
        this.ttl = ttl != null ? ttl : Duration.ofSeconds(10);
        this.maxEntries = Math.max(1, maxEntries);
    }

    public static String cacheKey(String endpoint, Map<String, String> query) {
        StringBuilder key = new StringBuilder();
        key.append(endpoint == null ? "" : endpoint);
        if (query != null && !query.isEmpty()) {
            Map<String, String> sorted = new TreeMap<>();
            for (Map.Entry<String, String> entry : query.entrySet()) {
                if (entry.getKey() == null) {
                    continue;
                }
                String value = entry.getValue() == null ? "" : entry.getValue().trim();
                if ("deviceId".equals(entry.getKey()) && "all".equalsIgnoreCase(value)) {
                    value = "";
                }
                sorted.put(entry.getKey(), value);
            }
            for (Map.Entry<String, String> entry : sorted.entrySet()) {
                key.append('|').append(entry.getKey()).append('=').append(entry.getValue());
            }
        }
        return key.toString();
    }

    public synchronized Object get(String key) {
        Entry entry = entries.get(key);
        Instant now = clock.instant();
        if (entry == null) {
            misses++;
            return null;
        }
        if (!now.isBefore(entry.expiresAt)) {
            entries.remove(key);
            misses++;
            return null;
        }
        hits++;
        return entry.value;
    }

    public synchronized void put(String key, Object value) {
        if (key == null || value == null) {
            return;
        }
        Instant now = clock.instant();
        purgeExpired(now);
        entries.put(key, new Entry(value, now.plus(ttl)));
        while (entries.size() > maxEntries) {
            Iterator<String> iterator = entries.keySet().iterator();
            if (!iterator.hasNext()) {
                break;
            }
            iterator.next();
            iterator.remove();
            evictions++;
        }
    }

    public synchronized void clear() {
        entries.clear();
    }

    public synchronized int size() {
        purgeExpired(clock.instant());
        return entries.size();
    }

    public synchronized long getHits() {
        return hits;
    }

    public synchronized long getMisses() {
        return misses;
    }

    public synchronized long getEvictions() {
        return evictions;
    }

    private void purgeExpired(Instant now) {
        Iterator<Map.Entry<String, Entry>> iterator = entries.entrySet().iterator();
        while (iterator.hasNext()) {
            if (!now.isBefore(iterator.next().getValue().expiresAt)) {
                iterator.remove();
            }
        }
    }

    private static final class Entry {
        private final Object value;
        private final Instant expiresAt;

        private Entry(Object value, Instant expiresAt) {
            this.value = value;
            this.expiresAt = expiresAt;
        }
    }
}
