package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.eblocker.server.common.TestRedisServer;
import org.eblocker.server.common.analysis.AnalysisWindow;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.recorder.DeviceEventRecorder;
import org.eblocker.server.common.tor.ProbeControl;
import org.eblocker.server.common.tor.TorControlClient;
import org.eblocker.server.common.tor.TorPathProbeService;
import org.eblocker.server.common.tor.TorProbeExecution;
import org.eblocker.server.common.tor.TorProbeHistory;
import org.eblocker.server.common.tor.TorProbeService;
import org.eblocker.server.common.tor.TorStatusResponse;
import org.eblocker.server.common.tor.TorStatusService;
import org.eblocker.server.common.tor.TorStrictAbortVerifier;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TorProbeToolRunnerTest {

    private static final Set<String> DEVICES = Set.of("device-1", "device-2");
    private static TestRedisServer redisServer;
    private static JedisPool pool;

    private MutableClock clock;
    private DiagnosticRunStore store;
    private DiagnosticAuditStore auditStore;
    private DiagnosticRunService runService;
    private DeviceService deviceService;
    private TorStatusService statusService;
    private TorProbeHistory history;
    private DeviceEventRecorder eventRecorder;
    private ExecutorService executor;
    private TorProbeService probeService;
    private TorProbeToolRunner runner;
    private AtomicLong nowMillis;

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
        clock = new MutableClock(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS));
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        store = new DiagnosticRunStore(pool, mapper);
        auditStore = new DiagnosticAuditStore(pool, mapper, clock, 200, 86400L);
        DiagnosticToolRegistry registry = new DiagnosticToolRegistry();
        deviceService = mock(DeviceService.class);
        when(deviceService.getDeviceById(anyString())).thenAnswer(invocation -> {
            String id = invocation.getArgument(0);
            if (!DEVICES.contains(id)) {
                return null;
            }
            Device device = new Device();
            device.setId(id);
            device.setName("Device " + id);
            device.setEnabled(true);
            device.setUseAnonymizationService(true);
            device.setRouteThroughTor(true);
            return device;
        });
        DeveloperModeService modeService = mock(DeveloperModeService.class);
        when(modeService.isActive()).thenReturn(true);
        doAnswer(inv -> null).when(modeService).addTeardownListener(any(Runnable.class));
        AnalysisWindow analysisWindow = new AnalysisWindow(clock, () -> ZoneId.of("Europe/Berlin"),
                now -> now.minus(Duration.ofDays(7)),
                () -> clock.instant().minus(Duration.ofDays(3)),
                DEVICES::contains);
        runService = new DiagnosticRunService(registry, store, analysisWindow, deviceService, modeService,
                new DiagnosticRunAuditLog(), auditStore, null, clock,
                3600L, 2, 30L, 20, 120L, mock(java.util.concurrent.ScheduledExecutorService.class));

        statusService = mock(TorStatusService.class);
        when(statusService.getStatus(anyString())).thenAnswer(inv -> status());
        history = new TorProbeHistory();
        eventRecorder = mock(DeviceEventRecorder.class);
        executor = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "tor-probe-test");
            t.setDaemon(true);
            return t;
        });
    }

    @AfterEach
    void tearDown() {
        if (executor != null) {
            executor.shutdownNow();
        }
        try (Jedis jedis = pool.getResource()) {
            jedis.flushAll();
        }
    }

    private TorStatusResponse status() {
        TorStatusResponse response = new TorStatusResponse();
        response.deviceId = "device-1";
        response.status = "ready";
        response.strictMode.supported = false;
        response.strictMode.enforced = false;
        response.strictMode.reason = "strict_mode_enforcement_deferred";
        response.capabilities.pathProbe = true;
        response.capabilities.strictAbortProbe = true;
        response.capabilities.localGeoIp = true;
        response.capabilities.controlProtocol = true;
        response.capabilities.deviceBoundLeakProbe = false;
        response.capabilities.torTcpEgressProbe = false;
        response.capabilities.strictModeEnforcement = false;
        response.notes.add("tls_quic_bypass_not_inspected");
        response.latency.measured = false;
        response.latency.messageKey = "adminconsole.doctor.tor.latency.notMeasured";
        return response;
    }

    private void registerService(TorPathProbeService pathProbe, TorStrictAbortVerifier verifier) {
        probeService = new TorProbeService(statusService, pathProbe, verifier, history, deviceService, clock, true);
        runner = new TorProbeToolRunner(runService, probeService, eventRecorder, clock, executor);
        runService.registerRunner(DiagnosticToolRegistry.TOR_PROBE, runner);
    }

    private TorPathProbeService pathProbe(String ipv4Answer, String ipv6Answer,
                                          TorPathProbeService.TcpProbe tcp, boolean ipv6Available) {
        return new TorPathProbeService((name, type, timeout) -> "A".equals(type) ? ipv4Answer : ipv6Answer,
                tcp, () -> ipv6Available, 500, clock, "ipv4.eblocker.org", "ipv6.eblocker.org");
    }

    private TorPathProbeService.TcpProbe tcpProbe(boolean ipv4Direct, boolean ipv6Direct) {
        return (target, port, family, timeout) -> {
            boolean direct = "ipv4".equals(family) ? ipv4Direct : ipv6Direct;
            return direct
                    ? new TorPathProbeService.TcpProbeResult(true, "direct", null)
                    : new TorPathProbeService.TcpProbeResult(false, "blocked", "refused");
        };
    }

    private DiagnosticRun awaitState(String runId, String state, long timeoutMillis) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        DiagnosticRun last = null;
        while (System.currentTimeMillis() < deadline) {
            last = runService.getRun(runId);
            if (state.equals(last.getState().name())) {
                return last;
            }
            Thread.sleep(20);
        }
        return last;
    }

    private DiagnosticRun awaitResult(String runId, long timeoutMillis) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        DiagnosticRun last = null;
        while (System.currentTimeMillis() < deadline) {
            last = runService.getRun(runId);
            if (last.getResult() != null) {
                return last;
            }
            Thread.sleep(20);
        }
        return last;
    }

    @Test
    void pathProbeCompletesWithResultLatencyHistoryTorEventAuditAndLink() throws Exception {
        TorPathProbeService pathProbe = pathProbe("ipv4.eblocker.org. 60 IN A 192.0.2.10\n", "error: timeout",
                tcpProbe(true, false), true);
        registerService(pathProbe, null);

        DiagnosticRun started = runService.startRun(new DiagnosticRunRequest("TOR_PROBE", "device-1", Map.of(), null),
                DiagnosticActor.adminconsole());
        assertEquals("RUNNING", started.getState().name());
        DiagnosticRun finished = awaitState(started.getId(), "COMPLETED", 3000);
        assertEquals("COMPLETED", finished.getState().name(), String.valueOf(finished.getResult()));
        assertEquals("available", finished.getAvailability());
        assertTrue(finished.getResultAvailable());
        assertNull(finished.getError());
        assertEquals("tor-probe", finished.getResult().get("kind"));
        assertEquals("path", finished.getResult().get("mode"));
        assertFalse((Boolean) finished.getResult().get("aborted"));
        assertFalse((Boolean) finished.getResult().get("timedOut"));
        assertEquals("adminconsole.doctor.tor.note.tlsQuicBypass", finished.getResult().get("tlsQuicBypassNoteKey"));
        Map<String, Object> deviceInfo = (Map<String, Object>) finished.getResult().get("device");
        assertEquals("device-1", deviceInfo.get("id"));
        assertEquals(Boolean.TRUE, deviceInfo.get("usesTor"));
        assertEquals("routed", deviceInfo.get("state"));
        List<Map<String, Object>> rows = (List<Map<String, Object>>) finished.getResult().get("rows");
        assertEquals(4, rows.size());
        assertEquals("over_tor", rows.get(0).get("outcome"));
        assertEquals("direct", rows.get(1).get("outcome"));
        assertEquals("failed", rows.get(2).get("outcome"));
        assertEquals("blocked", rows.get(3).get("outcome"));
        Map<String, Object> latency = (Map<String, Object>) finished.getResult().get("latency");
        assertEquals(true, latency.get("measured"));
        Map<String, Object> lastProbe = (Map<String, Object>) latency.get("lastProbe");
        assertEquals("ipv4.eblocker.org", lastProbe.get("target"));
        assertEquals("over_tor", lastProbe.get("outcome"));
        assertEquals(started.getId(), lastProbe.get("runId"));
        Map<String, Object> torEvent = (Map<String, Object>) finished.getResult().get("torEvent");
        assertEquals("TOR", torEvent.get("stage"));
        assertEquals("probe_ipv4_over_tor_ipv6_failed", torEvent.get("decision"));
        Map<String, String> links = finished.getResultLinks();
        assertTrue(links.get("tor").contains("deviceId=device-1"));

        assertNotNull(history.getLast("device-1"));
        assertEquals("ipv4.eblocker.org", history.getLast("device-1").target);
        verify(statusService).invalidate("device-1");
        verify(eventRecorder).recordTorSummary(eq("device-1"), eq("probe_ipv4_over_tor_ipv6_failed"), anyLong(), eq("tor-probe"));

        List<DiagnosticAuditEntry> audit = auditStore.list(20);
        assertTrue(audit.stream().anyMatch(e -> "START".equals(e.getAction()) && "TOR_PROBE".equals(e.getTool())));
        assertTrue(audit.stream().anyMatch(e -> "PROBE".equals(e.getAction())));
        assertTrue(audit.stream().anyMatch(e -> "END".equals(e.getAction())));
        String auditJson = new ObjectMapper().registerModule(new JavaTimeModule()).writeValueAsString(audit);
        assertFalse(auditJson.contains("ipv4.eblocker.org"));
        assertFalse(auditJson.contains("192.0.2.10"));
        assertFalse(auditJson.toLowerCase().contains("cookie"));
    }

    @Test
    void strictAbortRequiresConfirmationRunsSingleSlotRestoresOnCancelAndAttachesPartial() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        FakeControl control = new FakeControl(clock);
        TorPathProbeService blocking = new TorPathProbeService((name, type, timeout) -> {
            entered.countDown();
            try {
                release.await(3, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return "error: timeout";
        }, (target, port, family, timeout) -> new TorPathProbeService.TcpProbeResult(false, "blocked", "timeout"),
                () -> true, 500, clock, "ipv4.eblocker.org", "ipv6.eblocker.org");
        TorStrictAbortVerifier verifier = new TorStrictAbortVerifier(control, blocking, null);
        registerService(blocking, verifier);

        // Confirmation-gated: strict-abort without confirm / false is rejected.
        assertThrows(BadRequestException.class, () -> runService.startRun(new DiagnosticRunRequest("TOR_PROBE",
                        "device-1", Map.of("mode", "strict-abort"), null), DiagnosticActor.adminconsole()));
        assertThrows(BadRequestException.class, () -> runService.startRun(new DiagnosticRunRequest("TOR_PROBE",
                        "device-1", Map.of("mode", "strict-abort", "confirm", false), null), DiagnosticActor.adminconsole()));
        assertThrows(BadRequestException.class, () -> runService.startRun(new DiagnosticRunRequest("TOR_PROBE",
                        "device-1", Map.of("mode", "path", "confirm", true), null), DiagnosticActor.adminconsole()));

        DiagnosticRun strict = runService.startRun(new DiagnosticRunRequest("TOR_PROBE", "device-1",
                Map.of("mode", "strict-abort", "confirm", true), null), DiagnosticActor.adminconsole());
        assertTrue(entered.await(3, TimeUnit.SECONDS));
        assertEquals("1", control.value);
        assertTrue(control.present);

        DiagnosticRunConflictException conflict = assertThrows(DiagnosticRunConflictException.class,
                () -> runService.startRun(new DiagnosticRunRequest("TOR_PROBE", "device-2",
                        Map.of("mode", "strict-abort", "confirm", true), null), DiagnosticActor.adminconsole()));
        assertEquals(DiagnosticRunService.ERROR_CONFLICT_TOR_PROBE, conflict.getMessage());
        assertEquals("torProbe", conflict.getReason());
        assertEquals(strict.getId(), conflict.getActiveRunId());
        assertEquals(1, store.findAll().size(), "conflicting strict probe must not leave a run");

        DiagnosticRun cancelled = runService.cancelRun(strict.getId(), DiagnosticActor.adminconsole());
        assertEquals("CANCELLED", cancelled.getState().name());
        release.countDown();
        DiagnosticRun withResult = awaitResult(strict.getId(), 3000);
        assertEquals("CANCELLED", withResult.getState().name());
        assertNotNull(withResult.getResult(), "worker must attach partial result after cancel");
        assertEquals(Boolean.TRUE, withResult.getResult().get("aborted"));
        assertEquals("cancel", withResult.getResult().get("abortReason"));
        Map<String, Object> strictAbort = (Map<String, Object>) withResult.getResult().get("strictAbort");
        assertEquals(Boolean.TRUE, strictAbort.get("interrupted"));
        assertEquals(Boolean.TRUE, strictAbort.get("restored"));
        assertEquals(Boolean.TRUE, strictAbort.get("restoreVerified"));
        assertEquals("global", strictAbort.get("interruptScope"));
        assertTrue(((List<?>) withResult.getResult().get("notes")).contains("strict_abort_interrupts_tor_globally"));
        assertFalse(control.present, "DisableNetwork must be restored");
        for (String command : control.commands) {
            assertTrue(command.contains("DisableNetwork") || command.startsWith("GETCONF DisableNetwork"),
                    "strict abort must only touch runtime DisableNetwork: " + command);
        }
        List<DiagnosticAuditEntry> audit = auditStore.list(20);
        assertTrue(audit.stream().anyMatch(e -> "CANCEL".equals(e.getAction())));
    }

    @Test
    void timeoutFailsRunWithTimeoutErrorAndPartialResult() throws Exception {
        AtomicLong deltaApplied = new AtomicLong();
        TorPathProbeService slow = new TorPathProbeService((name, type, timeout) -> {
            if (deltaApplied.compareAndSet(0, 1)) {
                clock.advanceMillis(5000);
            }
            return "error: timeout";
        }, (target, port, family, timeout) -> new TorPathProbeService.TcpProbeResult(false, "blocked", "timeout"),
                () -> true, 500, clock, "ipv4.eblocker.org", "ipv6.eblocker.org");
        registerService(slow, null);

        DiagnosticRun started = runService.startRun(new DiagnosticRunRequest("TOR_PROBE", "device-1",
                Map.of("durationSeconds", 1), null), DiagnosticActor.adminconsole());
        long deadline = System.currentTimeMillis() + 3000;
        DiagnosticRun stored = null;
        while (System.currentTimeMillis() < deadline) {
            stored = store.find(started.getId()).orElse(null);
            if (stored != null && stored.getState() == DiagnosticRunState.FAILED) {
                break;
            }
            Thread.sleep(20);
        }
        assertNotNull(stored);
        assertEquals(DiagnosticRunState.FAILED, stored.getState(), String.valueOf(stored.getResult()));
        DiagnosticRun failed = runService.getRun(started.getId());
        assertEquals("FAILED", failed.getState().name(), String.valueOf(failed.getResult()));
        assertEquals(DiagnosticRunService.ERROR_TIMEOUT, failed.getError());
        assertNotNull(failed.getResult());
        assertEquals(Boolean.TRUE, failed.getResult().get("timedOut"));
        assertEquals("tor-probe", failed.getResult().get("kind"));
        List<Map<String, Object>> rows = (List<Map<String, Object>>) failed.getResult().get("rows");
        assertFalse(rows.isEmpty());
        List<DiagnosticAuditEntry> audit = auditStore.list(20);
        assertTrue(audit.stream().anyMatch(e -> "FAILED".equals(e.getAction())));
        assertTrue(audit.stream().noneMatch(e -> "END".equals(e.getAction())));
    }

    @Test
    void endCallbackAbortsRunningStrictProbeAndRestores() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        FakeControl control = new FakeControl(clock);
        TorPathProbeService blocking = new TorPathProbeService((name, type, timeout) -> {
            entered.countDown();
            try {
                release.await(3, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return "error: timeout";
        }, (target, port, family, timeout) -> new TorPathProbeService.TcpProbeResult(false, "blocked", "timeout"),
                () -> true, 500, clock, "ipv4.eblocker.org", "ipv6.eblocker.org");
        TorStrictAbortVerifier verifier = new TorStrictAbortVerifier(control, blocking, null);
        registerService(blocking, verifier);

        DiagnosticRun run = runService.startRun(new DiagnosticRunRequest("TOR_PROBE", "device-1",
                Map.of("mode", "strict-abort", "confirm", true), null), DiagnosticActor.adminconsole());
        assertTrue(entered.await(3, TimeUnit.SECONDS));
        DiagnosticRun ended = runService.endRun(run.getId(), DiagnosticActor.adminconsole());
        assertEquals("COMPLETED", ended.getState().name());
        release.countDown();
        DiagnosticRun done = awaitResult(run.getId(), 3000);
        assertEquals("COMPLETED", done.getState().name());
        assertEquals(Boolean.TRUE, done.getResult().get("aborted"));
        assertEquals("end", done.getResult().get("abortReason"));
        assertFalse(control.present);
    }

    @Test
    void strictAbortHardDeadlineRestoresBeforeReleasingSlot() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        FakeControl control = new FakeControl(clock);
        TorPathProbeService slowOnce = new TorPathProbeService((name, type, timeout) -> {
            if (calls.getAndIncrement() == 0) {
                try {
                    Thread.sleep(1500);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return "error: timeout";
        }, (target, port, family, timeout) -> new TorPathProbeService.TcpProbeResult(false, "blocked", "timeout"),
                () -> true, 2000, clock, "ipv4.eblocker.org", "ipv6.eblocker.org");
        TorStrictAbortVerifier verifier = new TorStrictAbortVerifier(control, slowOnce, null);
        registerService(slowOnce, verifier);

        long start = System.nanoTime();
        DiagnosticRun first = runService.startRun(new DiagnosticRunRequest("TOR_PROBE", "device-1",
                Map.of("mode", "strict-abort", "confirm", true, "durationSeconds", 1), null),
                DiagnosticActor.adminconsole());
        DiagnosticRun failed = awaitState(first.getId(), "FAILED", 4000);
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        assertEquals("FAILED", failed.getState().name(), String.valueOf(failed.getResult()));
        assertEquals(DiagnosticRunService.ERROR_TIMEOUT, failed.getError());
        assertNotNull(failed.getResult());
        assertEquals(Boolean.TRUE, failed.getResult().get("timedOut"));
        Map<String, Object> strictAbort = (Map<String, Object>) failed.getResult().get("strictAbort");
        assertEquals(Boolean.TRUE, strictAbort.get("restored"));
        assertEquals(Boolean.TRUE, strictAbort.get("restoreVerified"));
        assertFalse(control.present, "restore must complete before the strict slot is released");
        assertTrue(elapsedMillis < 3500, "hard deadline must bound probe/restore total: " + elapsedMillis);
        Thread.sleep(100);

        DiagnosticRun second = runService.startRun(new DiagnosticRunRequest("TOR_PROBE", "device-2",
                Map.of("mode", "strict-abort", "confirm", true), null), DiagnosticActor.adminconsole());
        DiagnosticRun secondDone = awaitState(second.getId(), "COMPLETED", 3000);
        assertEquals("COMPLETED", secondDone.getState().name(), String.valueOf(secondDone.getResult()));
    }

    static final class FakeControl extends TorControlClient {
        boolean present;
        String value;
        final List<String> commands = new ArrayList<>();

        FakeControl(Clock clock) {
            super("127.0.0.1", 1, "missing-cookie", clock, 100, 100, 1024, 10);
        }

        @Override
        public ConfResult getConf(String key) {
            commands.add("GETCONF " + key);
            return new ConfResult(true, present, value);
        }

        @Override
        public boolean setConfValue(String key, String value) {
            commands.add("SETCONF " + key + "=" + value);
            if ("DisableNetwork".equals(key) && "1".equals(value)) {
                present = true;
                this.value = value;
            } else {
                present = true;
                this.value = value;
            }
            return true;
        }

        @Override
        public boolean resetConf(String... keys) {
            commands.add("RESETCONF " + String.join(" ", keys));
            present = false;
            value = null;
            return true;
        }
    }

    static final class MutableClock extends Clock {
        private final AtomicLong millis;

        MutableClock(Instant start) {
            this.millis = new AtomicLong(start.toEpochMilli());
        }

        void advanceMillis(long delta) {
            millis.addAndGet(delta);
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
            return Instant.ofEpochMilli(millis.get());
        }
    }
}
