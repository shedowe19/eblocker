package org.eblocker.server.common.statistics;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StatisticsCacheTest {

    @Test
    void keysAreCanonicalAndSeparatedByEndpointAndContext() {
        Map<String, String> a = new LinkedHashMap<>();
        a.put("unit", "auto");
        a.put("preset", "1h");
        a.put("deviceId", "all");
        Map<String, String> b = new LinkedHashMap<>();
        b.put("preset", "1h");
        b.put("deviceId", "");
        b.put("unit", "auto");
        assertEquals(StatisticsCache.cacheKey("dns", a), StatisticsCache.cacheKey("dns", b));
        assertTrue(!StatisticsCache.cacheKey("dns", a).equals(StatisticsCache.cacheKey("firewall", a)));
        assertTrue(!StatisticsCache.cacheKey("dns", a).equals(StatisticsCache.cacheKey("dns", Map.of("preset", "1h"))));
        assertTrue(!StatisticsCache.cacheKey("dns", a).equals(StatisticsCache.cacheKey("dns",
                Map.of("preset", "1h", "unit", "auto", "deviceId", "device-1"))));
        assertTrue(!StatisticsCache.cacheKey("dns", Map.of("compare", "previous"))
                .equals(StatisticsCache.cacheKey("dns", Map.of("compare", "none"))));
        assertNotNull(StatisticsCache.cacheKey("x", null));
    }

    @Test
    void entriesExpireAfterTtlAndBoundedCapacityEvictsLru() {
        MutableClock clock = new MutableClock(Instant.parse("2027-01-01T10:00:00Z"));
        StatisticsCache cache = new StatisticsCache(clock, Duration.ofSeconds(10), 2);
        cache.put("a", "A");
        assertEquals("A", cache.get("a"));
        assertEquals(1, cache.getHits());
        clock.advanceSeconds(9);
        assertEquals("A", cache.get("a"));
        clock.advanceSeconds(2);
        assertNull(cache.get("a"));
        assertEquals(0, cache.size());

        cache.put("one", 1);
        cache.put("two", 2);
        assertEquals(1, cache.get("one"));
        cache.put("three", 3);
        assertEquals(2, cache.size());
        assertNotNull(cache.get("one"));
        assertNull(cache.get("two"));
        assertEquals(1, cache.getEvictions());
        cache.clear();
        assertEquals(0, cache.size());
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        private void advanceSeconds(long seconds) {
            instant = instant.plusSeconds(seconds);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
