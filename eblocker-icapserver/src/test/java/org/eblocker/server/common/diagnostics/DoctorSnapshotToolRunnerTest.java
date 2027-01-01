package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.eblocker.server.common.TestRedisServer;
import org.eblocker.server.common.analysis.AnalysisWindow;
import org.eblocker.server.common.data.DoctorDiagnosisResult;
import org.eblocker.server.common.data.DoctorDiagnosisResult.Audience;
import org.eblocker.server.common.data.DoctorDiagnosisResult.Severity;
import org.eblocker.server.common.data.DoctorDiagnosisResult.Tag;
import org.eblocker.server.common.developer.DeveloperSystemInfo;
import org.eblocker.server.common.squid.SquidWarningService;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.DoctorService;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DoctorSnapshotToolRunnerTest {

    private static final Set<String> DEVICES = Set.of("device-1");
    private static TestRedisServer redisServer;
    private static JedisPool pool;

    private MutableClock clock;
    private DiagnosticRunStore store;
    private DiagnosticAuditStore auditStore;
    private DiagnosticRunService runService;
    private DoctorService doctorService;
    private SquidWarningService squidWarningService;
    private ExecutorService executor;
    private AtomicBoolean sslEnabled;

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
        DeviceService deviceService = mock(DeviceService.class);
        when(deviceService.getDeviceById(anyString())).thenAnswer(invocation ->
                DEVICES.contains(invocation.getArgument(0)) ? new org.eblocker.server.common.data.Device() : null);
        DeveloperModeService modeService = mock(DeveloperModeService.class);
        when(modeService.isActive()).thenReturn(true);
        doAnswer(invocation -> null).when(modeService).addTeardownListener(any(Runnable.class));
        DiagnosticToolRegistry registry = new DiagnosticToolRegistry();
        AnalysisWindow analysisWindow = new AnalysisWindow(clock, () -> ZoneId.of("Europe/Berlin"),
                now -> now.minus(Duration.ofDays(7)),
                () -> clock.instant().minus(Duration.ofDays(3)),
                DEVICES::contains);
        runService = new DiagnosticRunService(registry, store, analysisWindow,
                deviceService, modeService, new DiagnosticRunAuditLog(), auditStore, null, clock,
                3600L, 2, 30L, 20, 120L, mock(java.util.concurrent.ScheduledExecutorService.class));
        doctorService = mock(DoctorService.class);
        squidWarningService = mock(SquidWarningService.class);
        sslEnabled = new AtomicBoolean(true);
        when(squidWarningService.isEnabled()).thenAnswer(invocation -> sslEnabled.get());
        executor = Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "doctor-snapshot-test");
            thread.setDaemon(true);
            return thread;
        });
        DoctorSnapshotToolRunner runner = new DoctorSnapshotToolRunner(runService, doctorService,
                squidWarningService, () -> new DeveloperSystemInfo(123.5, 0.25, 4,
                8000L, 4000L, 2000L, "/", 100000L, 50000L,
                List.of(new DeveloperSystemInfo.NetworkInterfaceInfo("eth0", "Ethernet", true, false,
                        List.of("192.0.2.10"))),
                List.of(new DeveloperSystemInfo.RouteEntry("eth0", "0.0.0.0", "192.0.2.1", "0.0.0.0", 1, 100))),
                clock, executor);
        runService.registerRunner(DiagnosticToolRegistry.SYSTEM_INFO, runner);
        runService.registerRunner(DiagnosticToolRegistry.DOCTOR_DIAGNOSIS, runner);
        runService.registerRunner(DiagnosticToolRegistry.SSL_ERROR_RECORDING, runner);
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

    @Test
    void systemInfoSnapshotIncludesDataAndSystemLink() throws Exception {
        DiagnosticRun run = awaitTerminal(runService.startRun(
                new DiagnosticRunRequest("SYSTEM_INFO", null, null, null), DiagnosticActor.adminconsole()).getId());
        assertEquals(DiagnosticRunState.COMPLETED, run.getState());
        assertEquals("SYSTEM_INFO", run.getResultType());
        assertEquals(Boolean.FALSE, run.getEndSupported());
        assertEquals(Boolean.TRUE, run.getResultAvailable());
        @SuppressWarnings("unchecked")
        Map<String, Object> result = run.getResult();
        assertEquals(123.5, ((Number) result.get("uptimeSeconds")).doubleValue());
        assertEquals(4, ((Number) result.get("processors")).intValue());
        assertEquals(8000L, ((Number) result.get("memoryTotalBytes")).longValue());
        assertEquals("/", result.get("diskPath"));
        assertTrue(result.containsKey("capturedAt"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> interfaces = (List<Map<String, Object>>) result.get("interfaces");
        assertEquals(1, interfaces.size());
        assertEquals("eth0", interfaces.get(0).get("name"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> routes = (List<Map<String, Object>>) result.get("routes");
        assertEquals(1, routes.size());
        assertEquals("192.0.2.1", routes.get(0).get("gateway"));
        assertEquals(DoctorSnapshotToolRunner.SYSTEM_LINK, run.getResultLinks().get("system"));
    }

    @Test
    void doctorDiagnosisRunStoresDiagnosisList() throws Exception {
        when(doctorService.runDiagnosis()).thenReturn(List.of(
                new DoctorDiagnosisResult(Severity.GOOD, Audience.EVERYONE, Tag.ALL_DNS_SERVERS_GOOD, "ok")));
        DiagnosticRun run = awaitTerminal(runService.startRun(
                new DiagnosticRunRequest("DOCTOR_DIAGNOSIS", null, null, null), DiagnosticActor.adminconsole()).getId());
        assertEquals(DiagnosticRunState.COMPLETED, run.getState());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> diagnoses = (List<Map<String, Object>>) run.getResult().get("diagnoses");
        assertEquals(1, diagnoses.size());
        assertEquals("GOOD", diagnoses.get(0).get("severity"));
        assertEquals("ALL_DNS_SERVERS_GOOD", diagnoses.get(0).get("tag"));
        assertEquals("ok", diagnoses.get(0).get("dynamicInfo"));
        assertEquals(DoctorSnapshotToolRunner.DOCTOR_LINK, run.getResultLinks().get("doctor"));
        assertTrue(auditStore.list(20).stream().anyMatch(e -> "END".equals(e.getAction())));
    }

    @Test
    void sslErrorRecordingIsReadOnlyStateSnapshot() throws Exception {
        sslEnabled.set(false);
        DiagnosticRun run = awaitTerminal(runService.startRun(
                new DiagnosticRunRequest("SSL_ERROR_RECORDING", null, null, null), DiagnosticActor.adminconsole()).getId());
        assertEquals(DiagnosticRunState.COMPLETED, run.getState());
        assertEquals(Boolean.TRUE, run.getRunsUntilDisabled());
        assertEquals(Boolean.FALSE, run.getResult().get("enabled"));
        assertEquals(Boolean.TRUE, run.getResult().get("global"));
        assertEquals(Boolean.TRUE, run.getResult().get("unbounded"));
        assertEquals(Boolean.TRUE, run.getResult().get("runsUntilDisabled"));
        assertEquals(DoctorSnapshotToolRunner.SSL_RECORDING_ENDPOINT, run.getResult().get("toggleEndpoint"));
        assertEquals(DoctorSnapshotToolRunner.SSL_RECORDING_ENDPOINT, run.getResultLinks().get("toggle"));
        verify(squidWarningService, never()).setRecordingFailedConnectionsEnabled(org.mockito.ArgumentMatchers.anyBoolean());
    }

    private DiagnosticRun awaitTerminal(String runId) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            DiagnosticRun run = runService.getRun(runId);
            if (run.getState().isTerminal()) {
                return run;
            }
            Thread.sleep(5);
        }
        throw new AssertionError("run did not finish");
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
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
