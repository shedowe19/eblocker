package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.eblocker.server.common.TestRedisServer;
import org.eblocker.server.common.analysis.AnalysisWindow;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.NotFoundException;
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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DoctorToolContractTest {

    private static final Set<String> DEVICES = Set.of("device-1", "device-2");
    private static TestRedisServer redisServer;
    private static JedisPool pool;

    private MutableClock clock;
    private DiagnosticRunStore store;
    private DiagnosticAuditStore auditStore;
    private DiagnosticRunService runService;
    private DiagnosticToolRegistry registry;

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
                DEVICES.contains(invocation.getArgument(0)) ? new Device() : null);
        DeveloperModeService modeService = mock(DeveloperModeService.class);
        when(modeService.isActive()).thenReturn(true);
        doAnswer(invocation -> null).when(modeService).addTeardownListener(any(Runnable.class));
        registry = new DiagnosticToolRegistry();
        AnalysisWindow analysisWindow = new AnalysisWindow(clock, () -> ZoneId.of("Europe/Berlin"),
                now -> now.minus(Duration.ofDays(7)),
                () -> clock.instant().minus(Duration.ofDays(3)),
                DEVICES::contains);
        runService = new DiagnosticRunService(registry, store, analysisWindow,
                deviceService, modeService, new DiagnosticRunAuditLog(), auditStore, null, clock,
                3600L, 2, 30L, 20, 120L, mock(java.util.concurrent.ScheduledExecutorService.class));
    }

    @AfterEach
    void tearDown() {
        try (Jedis jedis = pool.getResource()) {
            jedis.flushAll();
        }
    }

    @Test
    void registryExposesCapabilitiesAvailabilityAndDeferredPlaceholders() {
        DiagnosticToolDescriptor ping = registry.find("PING").orElseThrow();
        assertTrue(ping.isAbortSupported());
        assertTrue(ping.isCancelSupported());
        assertTrue(ping.isEndSupported());
        assertFalse(ping.isRunsUntilDisabled());
        assertEquals("available", ping.getAvailability());
        assertNull(ping.getAvailabilityReason());

        assertEquals(List.of("host"), ping.getParamFields());
        DiagnosticToolDescriptor dns = registry.find("DNS_QUERY").orElseThrow();
        assertFalse(dns.isAbortSupported());
        assertEquals(List.of("name", "type"), dns.getParamFields());
        assertEquals(List.of("profile"), registry.find("DIAGNOSTICS_REPORT").orElseThrow().getParamFields());
        assertEquals(List.of("sizeLimit"), registry.find("MANUAL_RECORDING").orElseThrow().getParamFields());
        assertTrue(registry.find("SYSTEM_INFO").orElseThrow().getParamFields().isEmpty());

        DiagnosticToolDescriptor system = registry.find("SYSTEM_INFO").orElseThrow();
        assertFalse(system.isEndSupported());
        assertFalse(system.isCancelSupported());
        assertFalse(system.isAbortSupported());

        DiagnosticToolDescriptor doctor = registry.find("DOCTOR_DIAGNOSIS").orElseThrow();
        assertFalse(doctor.isEndSupported());
        assertFalse(doctor.isCancelSupported());

        assertTrue(registry.find("PF_DOMAIN_RECORDING").orElseThrow().isRunsUntilDisabled());
        assertTrue(registry.find("SSL_ERROR_RECORDING").orElseThrow().isRunsUntilDisabled());
        assertFalse(registry.find("MANUAL_RECORDING").orElseThrow().isRunsUntilDisabled());
        assertTrue(registry.find("DIAGNOSTICS_REPORT").orElseThrow().isCancelSupported());

        DiagnosticToolDescriptor tor = registry.find("TOR_PROBE").orElseThrow();
        assertEquals("available", tor.getAvailability());
        assertNull(tor.getAvailabilityReason());
        assertTrue(tor.isAbortSupported());
        assertEquals(List.of("mode", "confirm"), tor.getParamFields());
        DiagnosticToolDescriptor analysis = registry.find("DEVICE_ANALYSIS").orElseThrow();
        assertEquals("available", analysis.getAvailability());
        assertNull(analysis.getAvailabilityReason());
        assertEquals(List.of("dns", "pattern", "https", "pf"), analysis.getExceptionLayers());
        assertTrue(analysis.getExceptionDeferredLayers().isEmpty());
    }

    @Test
    void runsExposeDescriptorMetadataCapabilitiesAndRemainPlaceholderForDeferredTools() {
        DiagnosticRun tor = runService.startRun(new DiagnosticRunRequest("TOR_PROBE", "device-1",
                null, null), DiagnosticActor.adminconsole());
        assertEquals("adminconsole.diagnostics.tools.torProbe.name", tor.getToolNameKey());
        assertEquals("adminconsole.diagnostics.tools.torProbe.description", tor.getToolDescriptionKey());
        assertEquals("PROBE_RESULT", tor.getResultType());
        assertEquals("available", tor.getAvailability());
        assertNull(tor.getAvailabilityReason());
        assertEquals(Boolean.TRUE, tor.getCancelSupported());
        assertEquals(Boolean.TRUE, tor.getEndSupported());
        assertEquals(Boolean.TRUE, tor.getAbortSupported());
        assertEquals(Boolean.FALSE, tor.getResultAvailable());
        assertNull(tor.getResult());
        runService.endRun(tor.getId(), DiagnosticActor.adminconsole());

        DiagnosticRun analysis = runService.startRun(new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1",
                null, null), DiagnosticActor.adminconsole());
        assertEquals("available", analysis.getAvailability());
        assertNull(analysis.getAvailabilityReason());
        assertNull(analysis.getResult());
        assertEquals(Boolean.FALSE, analysis.getResultAvailable());
        // No runner is registered in this contract test for DEVICE_ANALYSIS: no fabricated result.
        assertEquals(analysis.getState(), runService.getRun(analysis.getId()).getState());
        assertNull(runService.getRun(analysis.getId()).getResult());
        runService.endRun(analysis.getId(), DiagnosticActor.adminconsole());

        DiagnosticRun ping = runService.startRun(new DiagnosticRunRequest("PING", null,
                Map.of("host", "example.com"), null), DiagnosticActor.adminconsole());
        assertEquals("adminconsole.diagnostics.tools.ping.name", ping.getToolNameKey());
        assertEquals("TOOL_OUTPUT", ping.getResultType());
        assertEquals("available", ping.getAvailability());
        assertEquals(Boolean.TRUE, ping.getAbortSupported());
        assertEquals(Boolean.TRUE, ping.getCancelSupported());
        assertEquals(Boolean.TRUE, ping.getEndSupported());
        assertEquals(Boolean.FALSE, ping.getRunsUntilDisabled());
    }

    @Test
    void validatesNewToolParamsStrictly() {
        String[][] invalid = {
                { "DIAGNOSTICS_REPORT", "{\"profile\":\"FULL\"}" },
                { "MANUAL_RECORDING", "{\"sizeLimit\":0}" },
                { "MANUAL_RECORDING", "{\"sizeLimit\":1025}" },
                { "MANUAL_RECORDING", "{\"sizeLimit\":\"abc\"}" },
                { "SYSTEM_INFO", "{\"host\":\"example.com\"}" },
                { "DOCTOR_DIAGNOSIS", "{\"profile\":\"SHORT\"}" },
                { "TOR_PROBE", "{\"host\":\"example.com\"}" },
                { "TOR_PROBE", "{\"mode\":\"strict-abort\"}" },
                { "TOR_PROBE", "{\"mode\":\"strict-abort\",\"confirm\":false}" },
                { "TOR_PROBE", "{\"mode\":\"path\",\"confirm\":true}" },
                { "TOR_PROBE", "{\"mode\":\"bogus\"}" },
                { "PING", "{\"host\":\"example.com\",\"sizeLimit\":\"100\"}" }
        };
        for (String[] entry : invalid) {
            String deviceId = "TOR_PROBE".equals(entry[0]) || "MANUAL_RECORDING".equals(entry[0])
                    ? "device-1" : null;
            BadRequestException exception = assertThrows(BadRequestException.class,
                    () -> runService.startRun(new DiagnosticRunRequest(entry[0], deviceId,
                            parseParams(entry[1]), null), DiagnosticActor.adminconsole()),
                    entry[0] + " " + entry[1]);
            assertEquals(DiagnosticRunService.ERROR_INVALID_PARAMS, exception.getMessage());
        }
        assertTrue(store.findAll().isEmpty());

        DiagnosticRun report = runService.startRun(new DiagnosticRunRequest("DIAGNOSTICS_REPORT", null,
                Map.of("profile", "support"), null), DiagnosticActor.adminconsole());
        assertNotNull(report);
        DiagnosticRun manual = runService.startRun(new DiagnosticRunRequest("MANUAL_RECORDING", "device-1",
                Map.of("sizeLimit", "200"), null), DiagnosticActor.adminconsole());
        assertNotNull(manual);
    }

    @Test
    void originReturnToRemainsValidatedAndPersistedAcrossReload() {
        DiagnosticRunOrigin origin = new DiagnosticRunOrigin("statistics:firewall",
                "/developer?tab=statistics&view=firewall&preset=1h&deviceId=device-1&returnTo=%2Fdeveloper%3Ftab%3Dstatistics");
        DiagnosticRun run = runService.startRun(new DiagnosticRunRequest("TOR_PROBE", "device-1",
                null, origin), DiagnosticActor.adminconsole());
        assertEquals(origin.getUrl(), run.getOrigin().getUrl());
        assertTrue(store.find(run.getId()).orElseThrow().getOrigin().getUrl().contains("returnTo="));

        for (String badUrl : List.of(
                "/developer?returnTo=https%3A%2F%2Fevil.example",
                "/developer?returnTo=%2F%2Fevil.example",
                "/developer?returnTo=%252F%252Fevil.example",
                "/developer?returnTo=%2Fdeveloper%2F..%2Fadmin",
                "https://evil.example/returnTo=/developer",
                "/developer?token=secret")) {
            BadRequestException exception = assertThrows(BadRequestException.class,
                    () -> runService.startRun(new DiagnosticRunRequest("TOR_PROBE", "device-1", null,
                            new DiagnosticRunOrigin("statistics:firewall", badUrl)), DiagnosticActor.adminconsole()),
                    badUrl);
            assertEquals(DiagnosticRunService.ERROR_INVALID_ORIGIN, exception.getMessage());
        }
    }

    @Test
    void returnActionAuditsContentFreeAndKeepsOrigin() throws Exception {
        DiagnosticRunOrigin origin = new DiagnosticRunOrigin("statistics:dns",
                "/developer?tab=statistics&view=dns&preset=1h&deviceId=device-1");
        DiagnosticRun run = runService.startRun(new DiagnosticRunRequest("TOR_PROBE", "device-1",
                null, origin), DiagnosticActor.adminconsole());
        DiagnosticRun returned = runService.recordReturn(run.getId(), new DiagnosticActor("user:7", "session-1"));
        assertEquals(run.getId(), returned.getId());
        assertEquals("statistics:dns", returned.getOrigin().getView());
        assertEquals(origin.getUrl(), returned.getOrigin().getUrl());

        List<DiagnosticAuditEntry> audit = auditStore.list(20);
        DiagnosticAuditEntry returnEntry = audit.stream()
                .filter(e -> "RETURN".equals(e.getAction()))
                .findFirst().orElseThrow();
        assertEquals(run.getId(), returnEntry.getRunId());
        assertEquals("TOR_PROBE", returnEntry.getTool());
        assertEquals("device-1", returnEntry.getDeviceId());
        assertEquals("user:7", returnEntry.getAdminUser());
        assertEquals("session-1", returnEntry.getAdminSession());
        String json = new ObjectMapper().registerModule(new JavaTimeModule()).writeValueAsString(audit);
        assertFalse(json.contains("statistics"), json);
        assertFalse(json.contains("/developer"), json);
        assertFalse(json.contains("preset"), json);
        assertFalse(json.contains("127.0.0.1"), json);

        // Return remains available after reload and for finished runs.
        runService.endRun(run.getId(), DiagnosticActor.adminconsole());
        assertEquals("RETURN", runService.recordReturn(run.getId(), DiagnosticActor.adminconsole()) != null
                ? auditStore.list(20).get(0).getAction() : null);
        assertThrows(NotFoundException.class, () -> runService.recordReturn("run-000000000000000000000000",
                DiagnosticActor.adminconsole()));
    }

    @Test
    void parameterAwareRunnerGetsParamsAndSyncControlTransitionsRun() {
        List<Map<String, Object>> capturedParams = new ArrayList<>();
        AtomicBoolean finishOnSync = new AtomicBoolean(false);
        runService.registerRunner("SYSTEM_INFO", new DiagnosticToolRunnerV2() {
            @Override
            public void onStartWithParams(DiagnosticRun run, Map<String, Object> params) {
                capturedParams.add(params);
            }

            @Override
            public void onSync(DiagnosticRun run, DiagnosticRunControl control) {
                if (finishOnSync.get()) {
                    control.complete(Map.of("ok", true), Map.of("system", "/settings/#!/developer"));
                }
            }
        });
        DiagnosticRun run = runService.startRun(new DiagnosticRunRequest("SYSTEM_INFO", null,
                Map.of("durationSeconds", 5), null), DiagnosticActor.adminconsole());
        assertEquals(1, capturedParams.size());
        assertEquals("5", String.valueOf(capturedParams.get(0).get("durationSeconds")));
        assertEquals(DiagnosticRunState.RUNNING, runService.getRun(run.getId()).getState());

        finishOnSync.set(true);
        DiagnosticRun completed = runService.getRun(run.getId());
        assertEquals(DiagnosticRunState.COMPLETED, completed.getState());
        assertEquals(Boolean.TRUE, completed.getResult().get("ok"));
        assertEquals(Boolean.TRUE, completed.getResultAvailable());
        assertEquals("/settings/#!/developer", completed.getResultLinks().get("system"));
        assertTrue(auditStore.list(20).stream().anyMatch(e -> "END".equals(e.getAction())));
    }

    @Test
    void parameterAwareRunnerConflictLeavesNoRunOrAudit() {
        runService.registerRunner("SYSTEM_INFO", new DiagnosticToolRunnerV2() {
            @Override
            public void onStartWithParams(DiagnosticRun run, Map<String, Object> params) {
                throw new DiagnosticRunConflictException(DiagnosticRunService.ERROR_CONFLICT_LIMIT, "run-x",
                        "maxConcurrent");
            }
        });
        DiagnosticRunConflictException conflict = assertThrows(DiagnosticRunConflictException.class,
                () -> runService.startRun(new DiagnosticRunRequest("SYSTEM_INFO", null, null, null),
                        DiagnosticActor.adminconsole()));
        assertEquals(DiagnosticRunService.ERROR_CONFLICT_LIMIT, conflict.getMessage());
        assertTrue(store.findAll().isEmpty());
        assertTrue(store.getIndexedIds().isEmpty());
        assertTrue(auditStore.list(20).isEmpty());
    }

    @Test
    void registrarRegistersRealRunnersOnceAndLeavesDeferredToolsUnregistered() {
        DiagnosticRunService mockedRunService = mock(DiagnosticRunService.class);
        java.util.concurrent.Executor direct = Runnable::run;
        DoctorToolRunnerRegistrar registrar = new DoctorToolRunnerRegistrar(
                mockedRunService,
                mock(org.eblocker.server.common.developer.DeveloperPrivilegedService.class),
                mock(org.eblocker.server.common.developer.DeveloperDnsQueryService.class),
                mock(org.eblocker.server.http.service.DoctorService.class),
                mock(org.eblocker.server.http.service.DiagnosticsReportService.class),
                mock(org.eblocker.server.http.service.RecordingService.class),
                mock(DeviceService.class),
                mock(org.eblocker.server.common.recorder.DomainRequestRecorder.class),
                mock(org.eblocker.server.common.squid.SquidWarningService.class),
                clock, 100, direct);
        registrar.init();
        registrar.init();
        for (String tool : List.of("PING", "TRACEROUTE", "DNS_QUERY", "SYSTEM_INFO",
                "DOCTOR_DIAGNOSIS", "SSL_ERROR_RECORDING", "DIAGNOSTICS_REPORT",
                "MANUAL_RECORDING", "PF_DOMAIN_RECORDING")) {
            org.mockito.Mockito.verify(mockedRunService).registerRunner(org.mockito.ArgumentMatchers.eq(tool),
                    any(DiagnosticToolRunner.class));
        }
        org.mockito.Mockito.verify(mockedRunService, org.mockito.Mockito.times(9))
                .registerRunner(anyString(), any(DiagnosticToolRunner.class));
        org.mockito.Mockito.verify(mockedRunService, org.mockito.Mockito.never())
                .registerRunner(org.mockito.ArgumentMatchers.eq("TOR_PROBE"), any(DiagnosticToolRunner.class));
        org.mockito.Mockito.verify(mockedRunService, org.mockito.Mockito.never())
                .registerRunner(org.mockito.ArgumentMatchers.eq("DEVICE_ANALYSIS"), any(DiagnosticToolRunner.class));
    }

    @Test
    void asyncCallbacksTransitionActiveRunsAndAttachPartialResultsToTerminalRuns() {
        DiagnosticRun running = runService.startRun(new DiagnosticRunRequest("TOR_PROBE", "device-1",
                null, null), DiagnosticActor.adminconsole());
        DiagnosticRun completed = runService.completeRunAsync(running.getId(),
                Map.of("a", "1"), Map.of("status", "/x"));
        assertEquals(DiagnosticRunState.COMPLETED, completed.getState());
        assertEquals(Boolean.TRUE, completed.getResultAvailable());
        assertEquals("1", completed.getResult().get("a"));
        assertEquals("/x", completed.getResultLinks().get("status"));
        assertTrue(auditStore.list(20).stream().anyMatch(e -> "END".equals(e.getAction())
                && "system".equals(e.getAdminUser())));

        DiagnosticRun failing = runService.startRun(new DiagnosticRunRequest("TOR_PROBE", "device-2",
                null, null), DiagnosticActor.adminconsole());
        DiagnosticRun failed = runService.failRunAsync(failing.getId(), DiagnosticRunService.ERROR_TIMEOUT,
                Map.of("timedOut", true), null);
        assertEquals(DiagnosticRunState.FAILED, failed.getState());
        assertEquals(DiagnosticRunService.ERROR_TIMEOUT, failed.getError());
        assertEquals(Boolean.TRUE, failed.getResult().get("timedOut"));
        assertTrue(auditStore.list(20).stream().anyMatch(e -> "FAILED".equals(e.getAction())
                && "system".equals(e.getAdminUser())));

        DiagnosticRun cancelled = runService.startRun(new DiagnosticRunRequest("DOCTOR_DIAGNOSIS", null,
                null, null), DiagnosticActor.adminconsole());
        runService.cancelRun(cancelled.getId(), DiagnosticActor.adminconsole());
        DiagnosticRun attached = runService.attachResultToFinishedRun(cancelled.getId(),
                Map.of("partial", true), null);
        assertEquals(DiagnosticRunState.CANCELLED, attached.getState());
        assertEquals(Boolean.TRUE, attached.getResult().get("partial"));
        assertEquals(Boolean.TRUE, attached.getResultAvailable());

        assertNull(runService.completeRunAsync("run-000000000000000000000000", Map.of("x", 1), null));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parseParams(String json) {
        try {
            return new ObjectMapper().readValue(json, Map.class);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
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
