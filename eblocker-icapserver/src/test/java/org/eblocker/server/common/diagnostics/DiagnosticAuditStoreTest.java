package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.eblocker.server.common.TestRedisServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiagnosticAuditStoreTest {

    private static TestRedisServer redisServer;
    private static JedisPool pool;
    private MutableClock clock;
    private DiagnosticAuditStore store;

    @BeforeAll
    static void startRedis() {
        redisServer = new TestRedisServer();
        redisServer.start();
        pool = redisServer.getPool();
    }

    @AfterAll
    static void stopRedis() {
        pool.close();
        redisServer.stop();
    }

    @BeforeEach
    void setUp() {
        try (Jedis jedis = pool.getResource()) {
            jedis.flushAll();
        }
        clock = new MutableClock(Instant.parse("2026-12-31T10:00:00Z"));
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        store = new DiagnosticAuditStore(pool, mapper, clock, 3, 3600L);
    }

    @AfterEach
    void tearDown() {
        try (Jedis jedis = pool.getResource()) {
            jedis.flushAll();
        }
    }

    @Test
    void retainsOnlyNewestEntriesUpToCapWithTtl() {
        for (int i = 1; i <= 5; i++) {
            clock.advanceSeconds(1);
            store.record(new DiagnosticAuditEntry(clock.instant(), "START", "run-" + i,
                    "DEVICE_ANALYSIS", "device-1", "user:7", "session-1"));
        }

        List<DiagnosticAuditEntry> entries = store.list(10);
        assertEquals(3, entries.size());
        assertEquals("run-5", entries.get(0).getRunId());
        assertEquals("run-4", entries.get(1).getRunId());
        assertEquals("run-3", entries.get(2).getRunId());
        assertEquals(3600L, store.getTtlSeconds());

        try (Jedis jedis = pool.getResource()) {
            assertEquals(3, jedis.llen(DiagnosticAuditStore.AUDIT_KEY));
            long ttl = jedis.ttl(DiagnosticAuditStore.AUDIT_KEY);
            assertTrue(ttl > 0 && ttl <= 3600L, "unexpected audit ttl " + ttl);
            String raw = jedis.lindex(DiagnosticAuditStore.AUDIT_KEY, 0);
            assertNotNull(raw);
            assertFalse(raw.contains("domain"));
            assertFalse(raw.contains("127.0.0.1"));
        }
    }

    @Test
    void listFiltersEntriesOlderThanTtlAndRespectsLimit() {
        Instant base = clock.instant();
        store.record(new DiagnosticAuditEntry(base.minusSeconds(4000), "START", "run-old",
                "PING", null, "admin", "adminconsole"));
        store.record(new DiagnosticAuditEntry(base.minusSeconds(10), "END", "run-new",
                "PING", null, "admin", "adminconsole"));

        List<DiagnosticAuditEntry> entries = store.list(1);
        assertEquals(1, entries.size());
        assertEquals("run-new", entries.get(0).getRunId());
        assertTrue(store.list(10).stream().noneMatch(e -> "run-old".equals(e.getRunId())));
    }

    @Test
    void clampsLimitsAndClearsKey() {
        assertEquals(DiagnosticAuditStore.DEFAULT_MAX_ENTRIES,
                DiagnosticAuditStore.clampMaxEntries(0));
        assertEquals(DiagnosticAuditStore.DEFAULT_MAX_ENTRIES,
                DiagnosticAuditStore.clampMaxEntries(-1));
        assertEquals(DiagnosticAuditStore.MAX_ENTRIES_LIMIT,
                DiagnosticAuditStore.clampMaxEntries(999999));
        assertEquals(DiagnosticAuditStore.DEFAULT_TTL_SECONDS,
                DiagnosticAuditStore.clampTtl(0));
        assertEquals(DiagnosticAuditStore.MAX_TTL_SECONDS,
                DiagnosticAuditStore.clampTtl(Long.MAX_VALUE));

        store.record(new DiagnosticAuditEntry(clock.instant(), "MARKER", "run-1",
                "DEVICE_ANALYSIS", "device-1", "admin", "adminconsole"));
        assertFalse(store.list(10).isEmpty());
        store.clear();
        assertTrue(store.list(10).isEmpty());
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        void advanceSeconds(long seconds) {
            instant = instant.plusSeconds(seconds);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
