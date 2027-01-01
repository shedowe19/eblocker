package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.eblocker.server.common.TestRedisServer;
import org.eblocker.server.common.analysis.AnalysisContext;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiagnosticRunStoreTest {

    private static TestRedisServer redisServer;
    private static JedisPool pool;
    private DiagnosticRunStore store;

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
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        store = new DiagnosticRunStore(pool, mapper);
        try (Jedis jedis = pool.getResource()) {
            jedis.flushAll();
        }
    }

    @AfterEach
    void tearDown() {
        try (Jedis jedis = pool.getResource()) {
            jedis.flushAll();
        }
    }

    @Test
    void savesFindsAndIndexesRunWithTtl() throws Exception {
        Instant started = Instant.now().minusSeconds(10).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        DiagnosticRun run = run("run-abc", DiagnosticRunState.RUNNING, started);
        run.setExpiresAt(Instant.now().plusSeconds(3600).truncatedTo(java.time.temporal.ChronoUnit.SECONDS));

        store.save(run);

        Optional<DiagnosticRun> loaded = store.find("run-abc");
        assertTrue(loaded.isPresent());
        DiagnosticRun found = loaded.get();
        assertEquals("run-abc", found.getId());
        assertEquals("DEVICE_ANALYSIS", found.getTool());
        assertEquals(DiagnosticRunState.RUNNING, found.getState());
        assertEquals("device-1", found.getDeviceId());
        assertEquals(started, found.getStartedAt());
        assertEquals(run.getEndsAt(), found.getEndsAt());
        assertEquals(run.getExpiresAt(), found.getExpiresAt());
        assertEquals(0, found.getProgress().getEvents());
        assertEquals(0, found.getProgress().getDropped());
        assertEquals("2026-12-31T09:00:00Z", found.getContext().getFrom().toString());
        assertEquals("/developer?tab=statistics&view=dns", found.getOrigin().getUrl());
        assertTrue(store.getIndexedIds().contains("run-abc"));

        try (Jedis jedis = pool.getResource()) {
            String json = jedis.get("analysis:run:run-abc");
            assertNotNull(json);
            JsonNode node = new ObjectMapper().readTree(json);
            assertEquals("2026-12-31T09:00:00Z", node.get("context").get("from").asText());
            assertEquals(run.getExpiresAt().toString(), node.get("expiresAt").asText());
            long ttl = jedis.pttl("analysis:run:run-abc");
            assertTrue(ttl > 0 && ttl <= 3600_000L, "unexpected ttl " + ttl);
        }
    }

    @Test
    void findReturnsEmptyForMissingAndCorruptEntries() {
        assertTrue(store.find("missing").isEmpty());
        assertTrue(store.find(null).isEmpty());
        try (Jedis jedis = pool.getResource()) {
            jedis.set("analysis:run:corrupt", "{not-json");
        }
        assertTrue(store.find("corrupt").isEmpty());
    }

    @Test
    void removeDeletesKeyIndexEntryAndRunSubKeysButNotOtherRunsOrKeys() {
        Instant now = Instant.now();
        store.save(run("run-1", DiagnosticRunState.RUNNING, now));
        store.save(run("run-2", DiagnosticRunState.COMPLETED, now));
        try (Jedis jedis = pool.getResource()) {
            jedis.set("analysis:run:run-1:events", "[]");
            jedis.set("analysis:run:run-1:markers", "[]");
            jedis.set("analysis:run:run-2:events", "[1]");
            jedis.set("analysis:other:key", "keep");
        }

        List<DiagnosticRun> all = store.findAll();
        assertEquals(2, all.size());
        assertTrue(all.stream().anyMatch(r -> r.getId().equals("run-1")));
        assertTrue(all.stream().anyMatch(r -> r.getId().equals("run-2")));

        store.remove("run-1");
        assertTrue(store.find("run-1").isEmpty());
        assertFalse(store.getIndexedIds().contains("run-1"));
        assertTrue(store.find("run-2").isPresent());
        try (Jedis jedis = pool.getResource()) {
            assertNull(jedis.get("analysis:run:run-1:events"));
            assertNull(jedis.get("analysis:run:run-1:markers"));
            assertNotNull(jedis.get("analysis:run:run-2:events"));
            assertNotNull(jedis.get("analysis:other:key"));
        }
    }

    @Test
    void removeIndexEntryAndDeleteAllCleanUpIndexAndRunSubKeys() {
        Instant now = Instant.now();
        store.save(run("run-1", DiagnosticRunState.COMPLETED, now));
        store.save(run("run-2", DiagnosticRunState.COMPLETED, now));
        try (Jedis jedis = pool.getResource()) {
            jedis.set("analysis:run:run-1:events", "[]");
            jedis.set("analysis:run:run-1:exceptions", "[]");
            jedis.set("analysis:run:run-2:markers", "[]");
            jedis.set("analysis:audit", "[]");
            jedis.set("recording:analysis:key", "keep");
        }
        store.removeIndexEntry("run-1");
        assertEquals(1, store.getIndexedIds().size());

        store.deleteAll();
        assertTrue(store.findAll().isEmpty());
        assertTrue(store.getIndexedIds().isEmpty());
        assertTrue(store.find("run-2").isEmpty());
        try (Jedis jedis = pool.getResource()) {
            assertNull(jedis.get("analysis:run:run-1:events"));
            assertNull(jedis.get("analysis:run:run-1:exceptions"));
            assertNull(jedis.get("analysis:run:run-2:markers"));
            assertNull(jedis.get("analysis:audit"));
            assertNotNull(jedis.get("recording:analysis:key"));
        }
    }

    @Test
    void markersAreStoredCappedWithTtlAndReadBackOrdered() {
        Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        Instant expiresAt = now.plusSeconds(3600);
        DiagnosticRunMarker first = new DiagnosticRunMarker("marker-1", now.plusSeconds(20), "second",
                now.plusSeconds(5));
        DiagnosticRunMarker second = new DiagnosticRunMarker("marker-2", now.plusSeconds(10), "first",
                now.plusSeconds(4));
        DiagnosticRunMarker third = new DiagnosticRunMarker("marker-3", now.plusSeconds(30), null,
                now.plusSeconds(6));
        store.addMarker("run-abc", first, 2, expiresAt);
        store.addMarker("run-abc", second, 2, expiresAt);
        store.addMarker("run-abc", third, 2, expiresAt);

        List<DiagnosticRunMarker> markers = store.listMarkers("run-abc");
        assertEquals(2, markers.size());
        assertEquals("marker-2", markers.get(0).getId());
        assertEquals("marker-3", markers.get(1).getId());
        assertEquals(2, store.markerCount("run-abc"));
        try (Jedis jedis = pool.getResource()) {
            long ttl = jedis.pttl("analysis:run:run-abc:markers");
            assertTrue(ttl > 0 && ttl <= 3600_000L, "unexpected marker ttl " + ttl);
            assertEquals(2, jedis.llen("analysis:run:run-abc:markers"));
        }
        assertTrue(store.listMarkers("run-missing").isEmpty());
    }

    @Test
    void eventsAreAppendedTrimmedWithTtlReadBackOrderedAndOrphansPurged() {
        Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        Instant expiresAt = now.plusSeconds(3600);
        store.appendEvent("run-events", "{\"seq\":1}", 2, expiresAt);
        store.appendEvent("run-events", "{\"seq\":2}", 2, expiresAt);
        store.appendEvent("run-events", "{\"seq\":3}", 2, expiresAt);

        assertEquals(List.of("{\"seq\":2}", "{\"seq\":3}"), store.listEventJson("run-events"));
        assertEquals(2, store.eventCount("run-events"));
        try (Jedis jedis = pool.getResource()) {
            long ttl = jedis.pttl("analysis:run:run-events:events");
            assertTrue(ttl > 0 && ttl <= 3600_000L, "unexpected events ttl " + ttl);
        }

        try (Jedis jedis = pool.getResource()) {
            jedis.rpush("analysis:run:run-orphan:events", "[]");
            jedis.set("analysis:run:run-orphan:markers", "[]");
            jedis.set("analysis:run:run-events:markers", "keep-with-existing-run");
            jedis.set("unrelated:key", "keep");
        }
        store.save(run("run-events", DiagnosticRunState.COMPLETED, now));
        assertEquals(2, store.purgeOrphanRunSubKeys());
        try (Jedis jedis = pool.getResource()) {
            assertNull(jedis.get("analysis:run:run-orphan:events"));
            assertNull(jedis.get("analysis:run:run-orphan:markers"));
            assertEquals("keep-with-existing-run", jedis.get("analysis:run:run-events:markers"));
            assertEquals("keep", jedis.get("unrelated:key"));
        }
    }

    @Test
    void eventsBatchAppendAndReplaceAreOrderedTrimmedAndSetTtl() {
        Instant expiresAt = Instant.now().plusSeconds(3600).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        store.appendEvents("run-batch", List.of("{\"seq\":1}", "{\"seq\":2}", "{\"seq\":3}"), 2, expiresAt);
        assertEquals(List.of("{\"seq\":2}", "{\"seq\":3}"), store.listEventJson("run-batch"));
        try (Jedis jedis = pool.getResource()) {
            long ttl = jedis.pttl("analysis:run:run-batch:events");
            assertTrue(ttl > 0 && ttl <= 3600_000L, "unexpected ttl " + ttl);
        }

        store.replaceEvents("run-batch", List.of("{\"seq\":4}", "{\"seq\":5}"), expiresAt);
        assertEquals(List.of("{\"seq\":4}", "{\"seq\":5}"), store.listEventJson("run-batch"));
        try (Jedis jedis = pool.getResource()) {
            long ttl = jedis.pttl("analysis:run:run-batch:events");
            assertTrue(ttl > 0 && ttl <= 3600_000L, "unexpected ttl " + ttl);
        }

        store.replaceEvents("run-batch", List.of(), expiresAt);
        assertTrue(store.listEventJson("run-batch").isEmpty());
        try (Jedis jedis = pool.getResource()) {
            assertNull(jedis.get("analysis:run:run-batch:events"));
        }
    }

    @Test
    void reservedEventsKeyIsRemovedWithRunAndDeleteAllOnlyTouchesAnalysisKeys() {
        Instant now = Instant.now();
        DiagnosticRun run = run("run-1", DiagnosticRunState.COMPLETED, now);
        store.save(run);
        try (Jedis jedis = pool.getResource()) {
            jedis.rpush(DiagnosticRunStore.eventsKey("run-1"), "{}");
            jedis.set("other:key", "keep");
            jedis.set("recording:analysis:key", "keep");
        }
        assertEquals("analysis:run:run-1:events", DiagnosticRunStore.eventsKey("run-1"));
        assertEquals("analysis:run:run-1:markers", DiagnosticRunStore.markersKey("run-1"));
        store.remove("run-1");
        try (Jedis jedis = pool.getResource()) {
            assertNull(jedis.get(DiagnosticRunStore.eventsKey("run-1")));
            assertNotNull(jedis.get("other:key"));
            assertNotNull(jedis.get("recording:analysis:key"));
        }
        store.save(run);
        store.deleteAll();
        try (Jedis jedis = pool.getResource()) {
            assertNotNull(jedis.get("other:key"));
            assertNotNull(jedis.get("recording:analysis:key"));
        }
    }

    private static DiagnosticRun run(String id, DiagnosticRunState state, Instant now) {
        DiagnosticRun run = new DiagnosticRun();
        run.setId(id);
        run.setTool("DEVICE_ANALYSIS");
        run.setState(state);
        run.setDeviceId("device-1");
        run.setStartedAt(now);
        run.setEndsAt(now.plusSeconds(1800));
        run.setFinishedAt(state.isTerminal() ? now : null);
        run.setExpiresAt(Instant.now().plusSeconds(3600).truncatedTo(java.time.temporal.ChronoUnit.SECONDS));
        run.setProgress(new DiagnosticRunProgress(0, 0));
        run.setContext(new AnalysisContext(
                Instant.parse("2026-12-31T09:00:00Z"), Instant.parse("2026-12-31T10:00:00Z"),
                Instant.parse("2026-12-31T08:00:00Z"), Instant.parse("2026-12-31T09:00:00Z"),
                15L, "Europe/Berlin", "device-1",
                Instant.parse("2026-12-24T10:00:00Z"), Instant.parse("2026-12-28T03:11:00Z"), "window"));
        run.setOrigin(new DiagnosticRunOrigin("statistics:dns", "/developer?tab=statistics&view=dns"));
        return run;
    }
}
