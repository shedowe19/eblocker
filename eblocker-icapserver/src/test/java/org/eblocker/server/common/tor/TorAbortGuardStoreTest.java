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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TorAbortGuardStoreTest {

    private static TestRedisServer redisServer;
    private static JedisPool pool;
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2027-01-01T10:00:00Z"), ZoneOffset.UTC);

    private TorAbortGuardStore store;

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
        store = new TorAbortGuardStore(pool, new ObjectMapper(), CLOCK);
    }

    @AfterEach
    void flush() {
        try (Jedis jedis = pool.getResource()) {
            jedis.del(TorAbortGuardStore.KEY);
        }
    }

    @Test
    void recordsTtlAndRecoversInterruptedRuntimeStateAfterRestart() {
        assertTrue(store.begin("run-1", "device-1", new TorControlClient.ConfResult(true, false, null)));
        assertTrue(store.hasPendingGuard());
        try (Jedis jedis = pool.getResource()) {
            long ttl = jedis.ttl(TorAbortGuardStore.KEY);
            assertTrue(ttl > 0 && ttl <= TorAbortGuardStore.TTL_SECONDS, "ttl=" + ttl);
            String raw = jedis.get(TorAbortGuardStore.KEY);
            assertFalse(raw.contains("cookie"));
            assertFalse(raw.toLowerCase().contains("authenticate"));
        }

        // Simulate an icapserver crash while DisableNetwork=1 was active: a new
        // process instance recovers the previous process's guard.
        TorStrictAbortVerifierTest.FakeControl control = new TorStrictAbortVerifierTest.FakeControl(CLOCK);
        control.present = true;
        control.value = "1";
        TorAbortGuardStore restarted = new TorAbortGuardStore(pool, new ObjectMapper(), CLOCK);
        assertTrue(restarted.recoverStale(control));
        assertFalse(control.present, "stale guard must reset runtime DisableNetwork");
        assertFalse(restarted.hasPendingGuard());
        assertTrue(control.commands.contains("RESETCONF DisableNetwork"));
    }

    @Test
    void refreshTtlExtendsPendingGuardAndRejectsOtherRun() {
        assertTrue(store.begin("run-ttl", "device-1", new TorControlClient.ConfResult(true, false, null)));
        try (Jedis jedis = pool.getResource()) {
            jedis.expire(TorAbortGuardStore.KEY, 4);
            assertTrue(jedis.ttl(TorAbortGuardStore.KEY) <= 4);
        }
        assertFalse(store.refreshTtl("other-run"));
        try (Jedis jedis = pool.getResource()) {
            assertTrue(jedis.ttl(TorAbortGuardStore.KEY) <= 4);
        }
        assertTrue(store.refreshTtl("run-ttl"));
        try (Jedis jedis = pool.getResource()) {
            long ttl = jedis.ttl(TorAbortGuardStore.KEY);
            assertTrue(ttl > 4 && ttl <= TorAbortGuardStore.TTL_SECONDS, "ttl=" + ttl);
        }
    }

    @Test
    void activeGuardOfSameProcessIsNeverRecoveredUntilRunEnds() {
        assertTrue(store.begin("run-active", "device-1", new TorControlClient.ConfResult(true, false, null)));
        TorStrictAbortVerifierTest.FakeControl control = new TorStrictAbortVerifierTest.FakeControl(CLOCK);
        control.present = true;
        control.value = "1";
        assertEquals(TorAbortGuardStore.RecoveryStatus.SKIPPED_ACTIVE, store.recoverStaleStatus(control));
        assertTrue(control.present, "active guard must not be restored");
        assertTrue(store.hasPendingGuard(), "active guard must not be cleared");
        assertTrue(control.commands.isEmpty());

        store.endActiveRun("run-active");
        assertEquals(TorAbortGuardStore.RecoveryStatus.RECOVERED, store.recoverStaleStatus(control));
        assertFalse(control.present);
        assertFalse(store.hasPendingGuard());
    }

    @Test
    void malformedGuardIsNotRefreshedAndDiscardedAfterBoundedAttempts() throws Exception {
        try (Jedis jedis = pool.getResource()) {
            jedis.setex(TorAbortGuardStore.KEY, 30, "not-json");
        }
        TorAbortGuardRecovery recovery = new TorAbortGuardRecovery(
                store, new TorStrictAbortVerifierTest.FakeControl(CLOCK), 25, 50);
        for (int i = 1; i <= TorAbortGuardRecovery.MAX_MALFORMED_ATTEMPTS; i++) {
            assertEquals(TorAbortGuardStore.RecoveryStatus.MALFORMED, recovery.attemptOnceStatus());
        }
        assertFalse(store.hasPendingGuard(), "malformed guard must be removed after bounded attempts");
    }

    @Test
    void recoversPreviousZeroValueAndClearOnlyDeletesMatchingRun() {
        assertTrue(store.begin("run-2", "device-1", new TorControlClient.ConfResult(true, true, "0")));
        store.clear("other-run");
        assertTrue(store.hasPendingGuard());
        TorStrictAbortVerifierTest.FakeControl control = new TorStrictAbortVerifierTest.FakeControl(CLOCK);
        control.present = true;
        control.value = "1";
        TorAbortGuardStore restarted = new TorAbortGuardStore(pool, new ObjectMapper(), CLOCK);
        assertTrue(restarted.recoverStale(control));
        assertTrue(control.commands.contains("SETCONF DisableNetwork=0"));
        assertFalse(restarted.hasPendingGuard());
    }
}
