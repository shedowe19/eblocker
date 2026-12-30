package org.eblocker.server.common.data.dns;

import org.eblocker.server.common.TestRedisServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalDnsZoneStatsDataSourceTest {
    private static TestRedisServer redisServer;
    private static JedisPool pool;
    private JedisDnsDataSource dataSource;

    @BeforeAll
    static void startRedis() {
        redisServer = new TestRedisServer();
        redisServer.start();
        pool = redisServer.getPool();
    }

    @AfterAll
    static void stopRedis() {
        redisServer.stop();
    }

    @BeforeEach
    void setUp() {
        dataSource = new JedisDnsDataSource(pool);
    }

    @AfterEach
    void clear() {
        try (Jedis jedis = pool.getResource()) {
            jedis.flushAll();
        }
    }

    @Test
    void readsAndClearsLocalZoneStats() {
        try (Jedis jedis = pool.getResource()) {
            String key = "dns_localzone_stats:fritz.box.";
            jedis.hset(key, "hits", "7");
            jedis.hset(key, "errors", "2");
            jedis.hset(key, "latency_ms_sum", "105");
            jedis.hset(key, "latency_count", "9");
            jedis.hset(key, "last_error", "timeout");
            jedis.hset(key, "last_error_unix", "1700000000");
            jedis.hset("dns_localzone_stats:lan.example.", "hits", "1");
        }

        Map<String, LocalDnsZoneStats> stats = dataSource.getLocalDnsZoneStats();
        assertEquals(2, stats.size());
        LocalDnsZoneStats fritz = stats.get("fritz.box.");
        assertNotNull(fritz);
        assertEquals(7, fritz.getHits());
        assertEquals(2, fritz.getErrors());
        assertEquals(9, fritz.getLatencyCount());
        assertEquals(105, fritz.getLatencyMsSum());
        assertEquals(105.0 / 9, fritz.getLatencyMsAvg(), 0.0001);
        assertEquals("timeout", fritz.getLastError());
        assertEquals(1700000000L, fritz.getLastErrorUnix());
        LocalDnsZoneStats lan = stats.get("lan.example.");
        assertNotNull(lan);
        assertEquals(1, lan.getHits());
        assertEquals(0, lan.getErrors());
        assertEquals(0.0, lan.getLatencyMsAvg());
        assertNull(lan.getLastError());

        dataSource.clearLocalDnsZoneStats();
        assertTrue(dataSource.getLocalDnsZoneStats().isEmpty());
    }

    @Test
    void ignoresMalformedCounters() {
        try (Jedis jedis = pool.getResource()) {
            jedis.hset("dns_localzone_stats:broken.", "hits", "not-a-number");
        }
        LocalDnsZoneStats stats = dataSource.getLocalDnsZoneStats().get("broken.");
        assertNotNull(stats);
        assertEquals(0, stats.getHits());
    }
}
