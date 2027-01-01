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

    private TorAbortGuardStore previousProcessStore() {
        return new TorAbortGuardStore(pool, new ObjectMapper(), CLOCK, "previous-process");
    }

    @Test
    void retriesWithBackoffWhileControlIsDownRefreshesTtlAndRecoversWhenUp() throws Exception {
        assertTrue(previousProcessStore().begin("run-r", "device-1", new TorControlClient.ConfResult(true, false, null)));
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
        assertTrue(previousProcessStore().begin("run-t", "device-1", new TorControlClient.ConfResult(true, false, null)));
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
    void monitorStartsRecoveryAndRestartsItOnReactivationAndStopsOnShutdown() {
        TorControlClient control = org.mockito.Mockito.mock(TorControlClient.class);
        TorDisturbanceRing ring = org.mockito.Mockito.mock(TorDisturbanceRing.class);
        TorAbortGuardStore guardStore = org.mockito.Mockito.mock(TorAbortGuardStore.class);
        TorAbortGuardRecovery recovery = org.mockito.Mockito.mock(TorAbortGuardRecovery.class);
        org.eblocker.server.http.service.DeveloperModeService modeService =
                org.mockito.Mockito.mock(org.eblocker.server.http.service.DeveloperModeService.class);
        java.util.concurrent.atomic.AtomicReference<Runnable> teardown = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicReference<Runnable> activation = new java.util.concurrent.atomic.AtomicReference<>();
        org.mockito.Mockito.doAnswer(invocation -> {
            teardown.set(invocation.getArgument(0));
            return null;
        }).when(modeService).addTeardownListener(org.mockito.ArgumentMatchers.any(Runnable.class));
        org.mockito.Mockito.doAnswer(invocation -> {
            activation.set(invocation.getArgument(0));
            return null;
        }).when(modeService).addActivationListener(org.mockito.ArgumentMatchers.any(Runnable.class));
        TorDisturbanceMonitor monitor = new TorDisturbanceMonitor(control, ring, guardStore, recovery, modeService);
        monitor.init();
        org.mockito.Mockito.verify(recovery, org.mockito.Mockito.times(1)).start();
        org.mockito.Mockito.verify(control).startEventMonitor(org.mockito.ArgumentMatchers.any());
        teardown.get().run();
        org.mockito.Mockito.verify(recovery, org.mockito.Mockito.never()).attemptOnce();
        org.mockito.Mockito.verify(recovery).stop();
        activation.get().run();
        org.mockito.Mockito.verify(recovery, org.mockito.Mockito.times(2)).start();
        monitor.shutdown();
        org.mockito.Mockito.verify(control).shutdown();
        org.mockito.Mockito.verify(recovery, org.mockito.Mockito.times(2)).stop();
    }

    @Test
    void monitorForwardsTorEventsToStrictModeService() {
        TorControlClient control = org.mockito.Mockito.mock(TorControlClient.class);
        TorDisturbanceRing ring = org.mockito.Mockito.mock(TorDisturbanceRing.class);
        TorAbortGuardStore guardStore = org.mockito.Mockito.mock(TorAbortGuardStore.class);
        TorAbortGuardRecovery recovery = org.mockito.Mockito.mock(TorAbortGuardRecovery.class);
        org.eblocker.server.http.service.DeveloperModeService modeService =
                org.mockito.Mockito.mock(org.eblocker.server.http.service.DeveloperModeService.class);
        java.util.concurrent.atomic.AtomicReference<java.util.function.Consumer<TorDisturbanceEvent>> consumer =
                new java.util.concurrent.atomic.AtomicReference<>();
        org.mockito.Mockito.doAnswer(inv -> {
            consumer.set(inv.getArgument(0));
            return null;
        }).when(control).startEventMonitor(org.mockito.ArgumentMatchers.any());
        TorStrictModeService strict = org.mockito.Mockito.mock(TorStrictModeService.class);
        TorDisturbanceMonitor monitor = new TorDisturbanceMonitor(control, ring, guardStore, recovery, modeService);
        monitor.setTorStrictModeService(strict);
        monitor.init();
        TorDisturbanceEvent event = new TorDisturbanceEvent(CLOCK.instant(), "WARN",
                "CIRCUIT_NOT_ESTABLISHED", "circuit not established", CLOCK.instant());
        consumer.get().accept(event);
        org.mockito.Mockito.verify(ring).record(event);
        org.mockito.Mockito.verify(strict).onTorEvent(event);
    }

    @Test
    void realRecoveryRestartsAfterDeveloperModeReactivationAndRecoversGuard() throws Exception {
        assertTrue(previousProcessStore().begin("run-re", "device-1", new TorControlClient.ConfResult(true, false, null)));
        FakeControl control = new FakeControl(CLOCK);
        control.present = true;
        control.value = "1";
        control.failAll = true;
        TorAbortGuardRecovery recovery = new TorAbortGuardRecovery(store, control, 25, 50);
        org.eblocker.server.http.service.DeveloperModeService modeService =
                org.mockito.Mockito.mock(org.eblocker.server.http.service.DeveloperModeService.class);
        java.util.concurrent.atomic.AtomicReference<Runnable> teardown = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicReference<Runnable> activation = new java.util.concurrent.atomic.AtomicReference<>();
        org.mockito.Mockito.doAnswer(inv -> {
            teardown.set(inv.getArgument(0));
            return null;
        }).when(modeService).addTeardownListener(org.mockito.ArgumentMatchers.any(Runnable.class));
        org.mockito.Mockito.doAnswer(inv -> {
            activation.set(inv.getArgument(0));
            return null;
        }).when(modeService).addActivationListener(org.mockito.ArgumentMatchers.any(Runnable.class));
        TorDisturbanceMonitor monitor = new TorDisturbanceMonitor(
                org.mockito.Mockito.mock(TorControlClient.class),
                org.mockito.Mockito.mock(TorDisturbanceRing.class), store, recovery, modeService);
        monitor.init();
        try {
            long deadline = System.currentTimeMillis() + 2000;
            while (recovery.getAttempts() < 1 && System.currentTimeMillis() < deadline) {
                Thread.sleep(15);
            }
            assertTrue(recovery.getAttempts() >= 1);
            Thread.sleep(50);
            teardown.get().run();
            long attemptsStopped = recovery.getAttempts();
            Thread.sleep(150);
            assertEquals(attemptsStopped, recovery.getAttempts(), "recovery must stay stopped after deactivation");
            assertTrue(store.hasPendingGuard());
            assertTrue(control.present);
            control.failAll = false;
            Thread.sleep(100);
            assertEquals(attemptsStopped, recovery.getAttempts(), "stopped recovery must not attempt even when Tor is reachable");
            assertTrue(store.hasPendingGuard());

            activation.get().run();
            deadline = System.currentTimeMillis() + 3000;
            while (store.hasPendingGuard() && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
            }
            assertFalse(store.hasPendingGuard(), "reactivated recovery must restore and clear stale guard");
            assertFalse(control.present);
        } finally {
            monitor.shutdown();
        }
    }

    @Test
    void activeStrictAbortProbeGuardIsNotRestoredOrClearedByRecoveryLoop() throws Exception {
        FakeControl control = new FakeControl(CLOCK);
        control.present = false;
        java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        TorPathProbeService blockingProbe = new TorPathProbeService((name, type, timeout) -> {
            entered.countDown();
            try {
                release.await(3, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return "error: timeout";
        }, (target, port, family, timeout) -> new TorPathProbeService.TcpProbeResult(false, "blocked", "timeout"),
                () -> true, 500, CLOCK, "ipv4.eblocker.org", "ipv6.eblocker.org");
        TorStrictAbortVerifier verifier = new TorStrictAbortVerifier(control, blockingProbe, store);
        ProbeControl probeControl = new ProbeControl(CLOCK, CLOCK.millis() + 30_000);
        java.util.concurrent.atomic.AtomicReference<TorProbeExecution.StrictAbortOutcome> outcome =
                new java.util.concurrent.atomic.AtomicReference<>();
        Thread verifierThread = new Thread(() -> outcome.set(verifier.verify("run-active", "device-1", probeControl, true)));
        verifierThread.start();
        assertTrue(entered.await(3, TimeUnit.SECONDS));
        assertTrue(control.present);
        assertEquals("1", control.value);
        assertTrue(store.hasPendingGuard());

        TorAbortGuardRecovery recovery = new TorAbortGuardRecovery(store, control, 25, 50);
        recovery.start();
        try {
            long deadline = System.currentTimeMillis() + 2000;
            while (recovery.getAttempts() < 3 && System.currentTimeMillis() < deadline) {
                Thread.sleep(15);
            }
            assertTrue(recovery.getAttempts() >= 3);
            assertTrue(control.present, "recovery must not re-enable Tor mid-probe");
            assertEquals("1", control.value);
            assertTrue(store.hasPendingGuard(), "recovery must not clear active probe guard");
            assertEquals(TorAbortGuardStore.RecoveryStatus.SKIPPED_ACTIVE, store.recoverStaleStatus(control));
        } finally {
            release.countDown();
            verifierThread.join(3000);
            recovery.stop();
        }
        assertFalse(control.present, "verifier finally restore must restore Tor");
        assertFalse(store.hasPendingGuard(), "verifier must clear its own guard after verified restore");
        assertTrue(outcome.get().restored);
        assertTrue(outcome.get().restoreVerified);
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
