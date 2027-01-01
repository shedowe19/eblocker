package org.eblocker.server.common.tor;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

class TorDisturbanceRingTest {

    private static TestRedisServer redisServer;
    private static JedisPool pool;
    private static final Instant PROCESS_START = Instant.parse("2027-01-01T09:00:00Z");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2027-01-01T10:00:00Z"), ZoneOffset.UTC);

    private TorDisturbanceRing ring;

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
        ring = new TorDisturbanceRing(pool, new ObjectMapper(), CLOCK, PROCESS_START);
    }

    @AfterEach
    void flush() {
        try (Jedis jedis = pool.getResource()) {
            jedis.del(TorDisturbanceRing.KEY);
        }
    }

    @Test
    void capsRingAtTwentyNewestFirstAndSetsTtl() {
        for (int i = 0; i < 25; i++) {
            TorDisturbanceEvent event = new TorDisturbanceEvent(
                    Instant.parse("2027-01-01T09:10:00Z").plusSeconds(i),
                    i % 2 == 0 ? "NOTICE" : "WARN",
                    "EVENT_" + i,
                    "message " + i, PROCESS_START);
            assertTrue(ring.record(event));
        }
        List<TorDisturbanceEvent> events = ring.listRecent();
        assertEquals(20, events.size());
        assertEquals("EVENT_24", events.get(0).getEvent());
        assertEquals("EVENT_5", events.get(19).getEvent());
        try (Jedis jedis = pool.getResource()) {
            assertEquals(20L, jedis.llen(TorDisturbanceRing.KEY));
            long ttl = jedis.ttl(TorDisturbanceRing.KEY);
            assertTrue(ttl > 0 && ttl <= TorDisturbanceRing.TTL_SECONDS, "ttl=" + ttl);
        }
    }

    @Test
    void sanitizesMessagesBoundsLengthAndStoresNoSecrets() throws Exception {
        String longMessage = "A\r\nB\tC " + "0123456789abcdef".repeat(40);
        TorDisturbanceEvent event = new TorDisturbanceEvent(CLOCK.instant(), "WARN",
                "BAD EVENT NAME", longMessage, PROCESS_START);
        assertTrue(ring.record(event));
        try (Jedis jedis = pool.getResource()) {
            String raw = jedis.lindex(TorDisturbanceRing.KEY, 0);
            assertFalse(raw.contains("\n"));
            assertFalse(raw.contains("\r"));
            assertFalse(raw.toLowerCase().contains("auth"));
            assertTrue(raw.length() < longMessage.length() + 300);
            assertTrue(raw.contains("\"processStartAt\":\"2027-01-01T09:00:00Z\""));
        }
        TorDisturbanceEvent stored = ring.listRecent().get(0);
        assertEquals("WARN", stored.getLevel());
        assertEquals("BAD_EVENT_NAME", stored.getEvent());
        assertTrue(stored.getMessage().length() <= TorDisturbanceEvent.MAX_MESSAGE_LENGTH);
        assertEquals(PROCESS_START, stored.getProcessStartAt());
    }

    @Test
    void toleratesMalformedEntriesAndRedisUnavailable() {
        try (Jedis jedis = pool.getResource()) {
            jedis.lpush(TorDisturbanceRing.KEY, "not-json");
            jedis.lpush(TorDisturbanceRing.KEY, "{\"v\":1,\"at\":\"2027-01-01T09:30:00Z\",\"level\":\"NOTICE\",\"event\":\"OK_EVENT\",\"message\":\"ok\"}");
        }
        List<TorDisturbanceEvent> events = ring.listRecent();
        assertEquals(1, events.size());
        assertEquals("OK_EVENT", events.get(0).getEvent());

        TorDisturbanceRing noRedis = new TorDisturbanceRing(null, new ObjectMapper(), CLOCK, PROCESS_START);
        assertFalse(noRedis.record(new TorDisturbanceEvent(CLOCK.instant(), "WARN", "X", "y", PROCESS_START)));
        assertTrue(noRedis.listRecent().isEmpty());
    }
}
