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
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TorAbortGuardRecoveryTest {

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
    void retriesWithBackoffWhileControlIsDownRefreshesTtlAndRecoversWhenUp() throws Exception {
        assertTrue(store.begin("run-r", "device-1", new TorControlClient.ConfResult(true, false, null)));
        FakeControl control = new FakeControl(CLOCK);
        control.present = true;
        control.value = "1";
        control.failAll = true;
        TorAbortGuardRecovery recovery = new TorAbortGuardRecovery(store, control, 25, 50);
        recovery.start();
        try {
            long deadline = System.currentTimeMillis() + 3000;
            while (recovery.getAttempts() < 2 && System.currentTimeMillis() < deadline) {
                Thread.sleep(15);
            }
            assertTrue(recovery.getAttempts() >= 2, "recovery must retry while control is down");
            assertTrue(store.hasPendingGuard(), "guard must remain while recovery is unconfirmed");
            assertEquals("1", control.value);
            try (Jedis jedis = pool.getResource()) {
                long ttl = jedis.ttl(TorAbortGuardStore.KEY);
                assertTrue(ttl > 0, "guard TTL must be refreshed by recovery retries: " + ttl);
            }

            control.failAll = false;
            deadline = System.currentTimeMillis() + 3000;
            while (store.hasPendingGuard() && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
            }
            assertFalse(store.hasPendingGuard(), "recovery must clear guard after verified restore");
            assertFalse(control.present, "DisableNetwork must be restored once Tor control is reachable");
            assertTrue(control.commands.contains("RESETCONF DisableNetwork"));
        } finally {
            recovery.stop();
        }
        long attemptsAfterStop = recovery.getAttempts();
        Thread.sleep(120);
        assertEquals(attemptsAfterStop, recovery.getAttempts(), "stopped recovery loop must not keep polling");
    }

    @Test
    void failedAttemptRefreshesExpiringGuardTtlSoMarkerCannotSilentlyExpire() {
        assertTrue(store.begin("run-t", "device-1", new TorControlClient.ConfResult(true, false, null)));
        try (Jedis jedis = pool.getResource()) {
            jedis.expire(TorAbortGuardStore.KEY, 5);
            assertTrue(jedis.ttl(TorAbortGuardStore.KEY) <= 5);
        }
        FakeControl control = new FakeControl(CLOCK);
        control.present = true;
        control.value = "1";
        control.failAll = true;
        TorAbortGuardRecovery recovery = new TorAbortGuardRecovery(store, control, 25, 50);
        assertFalse(recovery.attemptOnce());
        try (Jedis jedis = pool.getResource()) {
            long ttl = jedis.ttl(TorAbortGuardStore.KEY);
            assertTrue(ttl > 5, "failed recovery must extend the guard TTL: " + ttl);
            assertTrue(ttl <= TorAbortGuardStore.TTL_SECONDS);
        }
    }

    @Test
    void monitorStartsRecoveryLoopAndStopsItOnDeactivationAndShutdown() {
        TorControlClient control = org.mockito.Mockito.mock(TorControlClient.class);
        TorDisturbanceRing ring = org.mockito.Mockito.mock(TorDisturbanceRing.class);
        TorAbortGuardStore guardStore = org.mockito.Mockito.mock(TorAbortGuardStore.class);
        TorAbortGuardRecovery recovery = org.mockito.Mockito.mock(TorAbortGuardRecovery.class);
        org.eblocker.server.http.service.DeveloperModeService modeService =
                org.mockito.Mockito.mock(org.eblocker.server.http.service.DeveloperModeService.class);
        java.util.concurrent.atomic.AtomicReference<Runnable> listener = new java.util.concurrent.atomic.AtomicReference<>();
        org.mockito.Mockito.doAnswer(invocation -> {
            listener.set(invocation.getArgument(0));
            return null;
        }).when(modeService).addTeardownListener(org.mockito.ArgumentMatchers.any(Runnable.class));
        TorDisturbanceMonitor monitor = new TorDisturbanceMonitor(control, ring, guardStore, recovery, modeService);
        monitor.init();
        org.mockito.Mockito.verify(recovery).start();
        org.mockito.Mockito.verify(control).startEventMonitor(org.mockito.ArgumentMatchers.any());
        listener.get().run();
        org.mockito.Mockito.verify(recovery, org.mockito.Mockito.never()).attemptOnce();
        org.mockito.Mockito.verify(recovery).stop();
        monitor.shutdown();
        org.mockito.Mockito.verify(control).shutdown();
    }

    static final class FakeControl extends TorControlClient {
        boolean present;
        String value;
        boolean failAll;
        final java.util.List<String> commands = new java.util.ArrayList<>();

        FakeControl(Clock clock) {
            super("127.0.0.1", 1, "missing-cookie", clock, 100, 100, 1024, 10);
        }

        @Override
        public ConfResult getConf(String key) {
            commands.add("GETCONF " + key);
            if (failAll) {
                return new ConfResult(false, false, null);
            }
            return new ConfResult(true, present, value);
        }

        @Override
        public boolean setConfValue(String key, String value) {
            commands.add("SETCONF " + key + "=" + value);
            if (failAll) {
                return false;
            }
            present = true;
            this.value = value;
            return true;
        }

        @Override
        public boolean resetConf(String... keys) {
            commands.add("RESETCONF " + String.join(" ", keys));
            if (failAll) {
                return false;
            }
            present = false;
            value = null;
            return true;
        }
    }
}
