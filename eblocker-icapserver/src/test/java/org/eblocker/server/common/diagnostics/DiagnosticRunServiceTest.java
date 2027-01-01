package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.eblocker.server.common.TestRedisServer;
import org.eblocker.server.common.analysis.AnalysisWindow;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ConflictException;
import org.eblocker.server.http.web.exception.ForbiddenException;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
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
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DiagnosticRunServiceTest {

    private static final Set<String> DEVICES = Set.of("device-1", "device-2", "device-3");
    private static final long TTL = 3600L;

    private static TestRedisServer redisServer;
    private static JedisPool pool;

    private MutableClock clock;
    private DiagnosticRunStore store;
    private DiagnosticAuditStore auditStore;
    private DeviceService deviceService;
    private DeveloperModeService modeService;
    private AtomicBoolean developerModeActive;
    private DiagnosticToolRegistry registry;
    private AnalysisWindow analysisWindow;
    private DiagnosticRunAuditLog auditLog;
    private ScheduledExecutorService scheduler;
    private AtomicReference<Runnable> teardownListener;
    private DiagnosticRunService service;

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
        auditStore = new DiagnosticAuditStore(pool, mapper, clock, 50, 3600L);
        deviceService = mock(DeviceService.class);
        when(deviceService.getDeviceById(anyString())).thenAnswer(invocation ->
                DEVICES.contains(invocation.getArgument(0)) ? new Device() : null);
        developerModeActive = new AtomicBoolean(true);
        modeService = mock(DeveloperModeService.class);
        when(modeService.isActive()).thenAnswer(invocation -> developerModeActive.get());
        teardownListener = new AtomicReference<>();
        doAnswer(invocation -> {
            teardownListener.set(invocation.getArgument(0));
            return null;
        }).when(modeService).addTeardownListener(any(Runnable.class));
        registry = new DiagnosticToolRegistry();
        analysisWindow = new AnalysisWindow(clock, () -> ZoneId.of("Europe/Berlin"),
                now -> now.minus(Duration.ofDays(7)),
                () -> clock.instant().minus(Duration.ofDays(3)),
                DEVICES::contains);
        auditLog = new DiagnosticRunAuditLog();
        scheduler = mock(ScheduledExecutorService.class);
        service = createService(TTL, 2);
    }

    @AfterEach
    void tearDown() {
        try (Jedis jedis = pool.getResource()) {
            jedis.flushAll();
        }
    }

    private DiagnosticRunService createService(long ttl, int maxConcurrent) {
        return createService(ttl, maxConcurrent, 20, 120);
    }

    private DiagnosticRunService createService(long ttl, int maxConcurrent, int maxMarkers, long preRollSeconds) {
        return new DiagnosticRunService(registry, store, analysisWindow, deviceService, modeService,
                auditLog, auditStore, clock, ttl, maxConcurrent, 30, maxMarkers, preRollSeconds, scheduler);
    }

    private static DiagnosticRunRequest deviceAnalysisRequest(String deviceId, String originUrl) {
        return new DiagnosticRunRequest("DEVICE_ANALYSIS", deviceId,
                Map.of("preset", "1h"), new DiagnosticRunOrigin("statistics:dns", originUrl));
    }

    @Test
    void startRunCreatesPersistentRunningRunWithContext() {
        DiagnosticRun run = service.startRun(
                deviceAnalysisRequest("device-1", "/developer?tab=statistics&view=dns&preset=1h"),
                new DiagnosticActor("user:7", "session-1"));

        assertTrue(run.getId().startsWith("run-"));
        assertTrue(run.getId().length() > 10);
        assertEquals("DEVICE_ANALYSIS", run.getTool());
        assertEquals(DiagnosticRunState.RUNNING, run.getState());
        assertEquals("device-1", run.getDeviceId());
        assertEquals(clock.instant(), run.getStartedAt());
        assertEquals(clock.instant().plusSeconds(600), run.getEndsAt());
        assertEquals(1800L, run.getMaxDuration());
        assertEquals(run.getEndsAt().plusSeconds(TTL), run.getExpiresAt());
        assertNull(run.getFinishedAt());
        assertNull(run.getError());
        assertNull(run.getResult());
        assertEquals(0, run.getProgress().getEvents());
        assertEquals(0, run.getProgress().getDropped());
        assertNotNull(run.getContext());
        assertTrue(run.getContext().getSources().isEmpty());
        assertEquals(clock.instant().minus(Duration.ofHours(1)), run.getContext().getFrom());
        assertEquals(clock.instant(), run.getContext().getTo());
        assertEquals(clock.instant().minus(Duration.ofHours(2)), run.getContext().getCompareFrom());
        assertEquals(clock.instant().minus(Duration.ofHours(1)), run.getContext().getCompareTo());
        assertEquals("device-1", run.getContext().getDeviceId());
        assertEquals("Europe/Berlin", run.getContext().getTimezone());
        assertEquals("window", run.getContext().getScope());
        assertEquals("statistics:dns", run.getOrigin().getView());
        assertEquals("/developer?tab=statistics&view=dns&preset=1h", run.getOrigin().getUrl());

        DiagnosticRun persisted = store.find(run.getId()).orElseThrow();
        assertEquals(DiagnosticRunState.RUNNING, persisted.getState());
        assertEquals("device-1", persisted.getDeviceId());
        assertEquals(run.getContext(), persisted.getContext());
        assertEquals(1800L, persisted.getMaxDuration());
        assertTrue(store.getIndexedIds().contains(run.getId()));

        List<DiagnosticAuditEntry> audit = auditStore.list(10);
        assertEquals(1, audit.size());
        assertEquals("START", audit.get(0).getAction());
        assertEquals(run.getId(), audit.get(0).getRunId());
        assertEquals("user:7", audit.get(0).getAdminUser());
        assertEquals("session-1", audit.get(0).getAdminSession());
    }

    @Test
    void startRunAcceptsOptionalOriginAndEmptyParamsWithToolDefaults() {
        DiagnosticRun run = service.startRun(new DiagnosticRunRequest("TOR_PROBE", "device-1", null, null),
                DiagnosticActor.adminconsole());
        assertEquals("TOR_PROBE", run.getTool());
        assertEquals(clock.instant().plusSeconds(30), run.getEndsAt());
        assertEquals(30L, run.getMaxDuration());
        assertNull(run.getOrigin());
        assertEquals(0, run.getProgress().getEvents());
        assertEquals(2, auditStore.list(10).size());
        assertEquals("START", auditStore.list(10).get(1).getAction());
        assertEquals("PROBE", auditStore.list(10).get(0).getAction());
    }

    @Test
    void rejectsInvalidToolDeviceParamsOriginAndDuration() {
        DiagnosticRunRequest[] invalid = {
                new DiagnosticRunRequest(null, "device-1", null, null),
                new DiagnosticRunRequest("  ", "device-1", null, null),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", null, null, null),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "all", null, null),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "missing", null, null),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", Map.of("unknown", "x"), null),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", Map.of("preset", 42), null),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", Map.of("preset", "30d"), null),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", Map.of("markerAt", "bad"), null),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", Map.of("durationSeconds", 0), null),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", Map.of("durationSeconds", 1801), null),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", Map.of("durationSeconds", "abc"), null),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", Map.of("durationSeconds", 1.5), null),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", null,
                        new DiagnosticRunOrigin("statistics:dns", "https://evil.example/")),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", null,
                        new DiagnosticRunOrigin("statistics:dns", "//evil.example/")),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", null,
                        new DiagnosticRunOrigin("statistics:dns", "/developer/../admin")),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", null,
                        new DiagnosticRunOrigin("bad view", "/developer")),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", null,
                        new DiagnosticRunOrigin("statistics:dns", "javascript:alert(1)")),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", null,
                        new DiagnosticRunOrigin("statistics:dns", "/developer?token=secret")),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", null,
                        new DiagnosticRunOrigin("statistics:dns", "/developer?deviceId=bad%20id")),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", null,
                        new DiagnosticRunOrigin("statistics:dns", "/developer?preset=30d")),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", null,
                        new DiagnosticRunOrigin("statistics:dns", "/developer?from=not-a-date"))
        };
        for (DiagnosticRunRequest request : invalid) {
            assertThrows(BadRequestException.class, () -> service.startRun(request, DiagnosticActor.adminconsole()),
                    "expected rejection for " + request.getTool() + "/" + request.getDeviceId() + "/" + request.getParams());
        }
        NotFoundException unknown = assertThrows(NotFoundException.class,
                () -> service.startRun(new DiagnosticRunRequest("UNKNOWN", "device-1", null, null),
                        DiagnosticActor.adminconsole()));
        assertEquals(DiagnosticRunService.ERROR_TOOL_NOT_FOUND, unknown.getMessage());
        assertTrue(store.findAll().isEmpty());
    }

    @Test
    void durationParamOverridesDefaultWithinDescriptorMax() {
        DiagnosticRun run = service.startRun(new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1",
                Map.of("preset", "1h", "durationSeconds", 300), null), DiagnosticActor.adminconsole());
        assertEquals(clock.instant().plusSeconds(300), run.getEndsAt());
        assertEquals(1800L, run.getMaxDuration());

        DiagnosticRun stringDuration = service.startRun(new DiagnosticRunRequest("PING", null,
                Map.of("host", "example.com", "durationSeconds", "5"), null), DiagnosticActor.adminconsole());
        assertEquals(clock.instant().plusSeconds(5), stringDuration.getEndsAt());
        assertEquals(15L, stringDuration.getMaxDuration());
    }

    @Test
    void developerModeGatingIsPerToolAndAlsoGuardsExistingDeveloperRuns() {
        developerModeActive.set(false);
        ForbiddenException deviceAnalysis = assertThrows(ForbiddenException.class,
                () -> service.startRun(deviceAnalysisRequest("device-1", "/developer"), DiagnosticActor.adminconsole()));
        assertEquals("adminconsole.developer.error.inactive", deviceAnalysis.getMessage());
        assertThrows(ForbiddenException.class, () -> service.startRun(
                new DiagnosticRunRequest("TOR_PROBE", "device-1", null, null), DiagnosticActor.adminconsole()));
        assertThrows(ForbiddenException.class, () -> service.startRun(
                new DiagnosticRunRequest("PING", null, null, null), DiagnosticActor.adminconsole()));
        assertTrue(store.findAll().isEmpty());
        assertTrue(auditStore.list(10).isEmpty());

        DiagnosticRun everyoneRun = service.startRun(
                new DiagnosticRunRequest("DOCTOR_DIAGNOSIS", null, null, null), DiagnosticActor.adminconsole());
        assertEquals(DiagnosticRunState.RUNNING, everyoneRun.getState());
        assertEquals(everyoneRun.getId(), service.getRun(everyoneRun.getId()).getId());

        developerModeActive.set(true);
        DiagnosticRun devRun = service.startRun(deviceAnalysisRequest("device-1", "/developer"),
                DiagnosticActor.adminconsole());
        developerModeActive.set(false);
        assertThrows(ForbiddenException.class, () -> service.getRun(devRun.getId()));
        assertThrows(ForbiddenException.class, () -> service.endRun(devRun.getId(), DiagnosticActor.adminconsole()));
        assertThrows(ForbiddenException.class, () -> service.cancelRun(devRun.getId(), DiagnosticActor.adminconsole()));
        assertThrows(ForbiddenException.class, () -> service.addMarker(devRun.getId(),
                new DiagnosticMarkerRequest(null, "x"), DiagnosticActor.adminconsole()));
        assertThrows(ForbiddenException.class, () -> service.listMarkers(devRun.getId()));
        DiagnosticRunsResponse list = service.listRuns(false, 10);
        assertTrue(list.getActive().stream().noneMatch(r -> r.getId().equals(devRun.getId())));
        assertTrue(list.getActive().stream().anyMatch(r -> r.getId().equals(everyoneRun.getId())));

        developerModeActive.set(true);
        assertEquals(DiagnosticRunState.RUNNING, service.getRun(devRun.getId()).getState());
    }

    @Test
    void enforcesOneDeviceAnalysisPerDeviceManualRecordingAndConcurrencyLimit() {
        DiagnosticRun first = service.startRun(deviceAnalysisRequest("device-1", "/developer"), DiagnosticActor.adminconsole());
        DiagnosticRunConflictException deviceConflict = assertThrows(DiagnosticRunConflictException.class,
                () -> service.startRun(deviceAnalysisRequest("device-1", "/developer"), DiagnosticActor.adminconsole()));
        assertEquals("device", deviceConflict.getReason());
        assertEquals(first.getId(), deviceConflict.getActiveRunId());
        assertEquals("adminconsole.diagnostics.error.conflictActiveDevice", deviceConflict.getMessage());

        clock.advanceSeconds(1);
        DiagnosticRun second = service.startRun(new DiagnosticRunRequest("TOR_PROBE", "device-2", null, null),
                DiagnosticActor.adminconsole());
        clock.advanceSeconds(1);
        DiagnosticRunConflictException limitConflict = assertThrows(DiagnosticRunConflictException.class,
                () -> service.startRun(deviceAnalysisRequest("device-3", "/developer"), DiagnosticActor.adminconsole()));
        assertEquals("maxConcurrent", limitConflict.getReason());
        assertEquals(first.getId(), limitConflict.getActiveRunId());
        assertEquals("adminconsole.diagnostics.error.conflictMaxConcurrent", limitConflict.getMessage());

        service.endRun(first.getId(), DiagnosticActor.adminconsole());
        DiagnosticRun third = service.startRun(deviceAnalysisRequest("device-3", "/developer"), DiagnosticActor.adminconsole());
        assertEquals(DiagnosticRunState.RUNNING, third.getState());
        assertEquals(second.getId(), service.listRuns(true, 10).getActive().stream()
                .filter(r -> r.getId().equals(second.getId())).findFirst().orElseThrow().getId());

        service.endRun(second.getId(), DiagnosticActor.adminconsole());
        service.endRun(third.getId(), DiagnosticActor.adminconsole());
        DiagnosticRun manual = service.startRun(new DiagnosticRunRequest("MANUAL_RECORDING", "device-1", null, null),
                DiagnosticActor.adminconsole());
        DiagnosticRunConflictException manualConflict = assertThrows(DiagnosticRunConflictException.class,
                () -> service.startRun(new DiagnosticRunRequest("MANUAL_RECORDING", "device-2", null, null),
                        DiagnosticActor.adminconsole()));
        assertEquals("manualRecording", manualConflict.getReason());
        assertEquals(manual.getId(), manualConflict.getActiveRunId());
        assertEquals("adminconsole.diagnostics.error.conflictActiveManualRecording", manualConflict.getMessage());
    }

    @Test
    void maxConcurrentIsConfigurable() {
        DiagnosticRunService single = createService(TTL, 1);
        single.startRun(deviceAnalysisRequest("device-1", "/developer"), DiagnosticActor.adminconsole());
        DiagnosticRunConflictException conflict = assertThrows(DiagnosticRunConflictException.class,
                () -> single.startRun(deviceAnalysisRequest("device-2", "/developer"), DiagnosticActor.adminconsole()));
        assertEquals("maxConcurrent", conflict.getReason());
        DiagnosticRunService zero = createService(TTL, 0);
        assertEquals(1, zero.getMaxConcurrentRuns());
    }

    @Test
    void endAndCancelAreIdempotentAndGuardInvalidTransitions() {
        DiagnosticToolRunner runner = mock(DiagnosticToolRunner.class);
        service.registerRunner("DEVICE_ANALYSIS", runner);

        DiagnosticRun run = service.startRun(deviceAnalysisRequest("device-1", "/developer"), DiagnosticActor.adminconsole());
        verify(runner).onStart(run);

        DiagnosticRun ended = service.endRun(run.getId(), DiagnosticActor.adminconsole());
        assertEquals(DiagnosticRunState.COMPLETED, ended.getState());
        assertEquals(clock.instant(), ended.getFinishedAt());
        assertEquals(clock.instant().plusSeconds(TTL), ended.getExpiresAt());
        ArgumentCaptor<DiagnosticRun> endedCaptor = ArgumentCaptor.forClass(DiagnosticRun.class);
        verify(runner).onEnd(endedCaptor.capture());
        assertEquals(DiagnosticRunState.COMPLETED, endedCaptor.getValue().getState());
        assertEquals(run.getId(), endedCaptor.getValue().getId());
        DiagnosticRun endedAgain = service.endRun(run.getId(), DiagnosticActor.adminconsole());
        assertEquals(DiagnosticRunState.COMPLETED, endedAgain.getState());
        verify(runner, times(1)).onEnd(any(DiagnosticRun.class));
        assertThrows(ConflictException.class, () -> service.cancelRun(run.getId(), DiagnosticActor.adminconsole()));

        DiagnosticRun second = service.startRun(deviceAnalysisRequest("device-2", "/developer"), DiagnosticActor.adminconsole());
        DiagnosticRun cancelled = service.cancelRun(second.getId(), DiagnosticActor.adminconsole());
        assertEquals(DiagnosticRunState.CANCELLED, cancelled.getState());
        assertEquals(clock.instant(), cancelled.getFinishedAt());
        ArgumentCaptor<DiagnosticRun> cancelledCaptor = ArgumentCaptor.forClass(DiagnosticRun.class);
        verify(runner).onCancel(cancelledCaptor.capture());
        assertEquals(DiagnosticRunState.CANCELLED, cancelledCaptor.getValue().getState());
        DiagnosticRun cancelledAgain = service.cancelRun(second.getId(), DiagnosticActor.adminconsole());
        assertEquals(DiagnosticRunState.CANCELLED, cancelledAgain.getState());
        verify(runner, times(1)).onCancel(any(DiagnosticRun.class));
        assertThrows(ConflictException.class, () -> service.endRun(second.getId(), DiagnosticActor.adminconsole()));

        assertThrows(NotFoundException.class, () -> service.getRun("run-missing"));
        assertThrows(NotFoundException.class, () -> service.endRun("run-missing", DiagnosticActor.adminconsole()));
        assertThrows(NotFoundException.class, () -> service.cancelRun("run-missing", DiagnosticActor.adminconsole()));
    }

    @Test
    void timerExpiresRunKeepsResultUntilTtlThenCleanupRemovesIt() {
        DiagnosticToolRunner runner = mock(DiagnosticToolRunner.class);
        service.registerRunner("DEVICE_ANALYSIS", runner);
        DiagnosticRun run = service.startRun(deviceAnalysisRequest("device-1", "/developer"), DiagnosticActor.adminconsole());

        clock.advanceSeconds(600);
        DiagnosticRun expired = service.getRun(run.getId());
        assertEquals(DiagnosticRunState.EXPIRED, expired.getState());
        assertEquals(run.getEndsAt(), expired.getFinishedAt());
        assertEquals(run.getEndsAt().plusSeconds(TTL), expired.getExpiresAt());
        ArgumentCaptor<DiagnosticRun> expiredCaptor = ArgumentCaptor.forClass(DiagnosticRun.class);
        verify(runner).onExpire(expiredCaptor.capture());
        assertEquals(DiagnosticRunState.EXPIRED, expiredCaptor.getValue().getState());
        assertTrue(auditStore.list(10).stream().anyMatch(e -> "EXPIRE".equals(e.getAction())));

        DiagnosticRunsResponse active = service.listRuns(true, 10);
        assertTrue(active.getActive().isEmpty());
        assertTrue(active.getRecent().isEmpty());
        DiagnosticRunsResponse all = service.listRuns(false, 10);
        assertEquals(1, all.getRecent().size());
        assertEquals(run.getId(), all.getRecent().get(0).getId());
        assertThrows(ConflictException.class, () -> service.endRun(run.getId(), DiagnosticActor.adminconsole()));
        assertThrows(ConflictException.class, () -> service.cancelRun(run.getId(), DiagnosticActor.adminconsole()));

        clock.advanceSeconds(TTL);
        service.runMaintenance();
        assertTrue(store.find(run.getId()).isEmpty());
        assertFalse(store.getIndexedIds().contains(run.getId()));
    }

    @Test
    void listRunsExpiresDueRunsLazilyAndLimitsRecent() {
        DiagnosticRun first = service.startRun(deviceAnalysisRequest("device-1", "/developer"), DiagnosticActor.adminconsole());
        clock.advanceSeconds(10);
        DiagnosticRun second = service.startRun(new DiagnosticRunRequest("TOR_PROBE", "device-2", null, null),
                DiagnosticActor.adminconsole());
        clock.advanceSeconds(31);
        DiagnosticRun third = service.startRun(new DiagnosticRunRequest("TOR_PROBE", "device-3", null, null),
                DiagnosticActor.adminconsole());
        clock.advanceSeconds(40);

        DiagnosticRunsResponse response = service.listRuns(false, 2);
        assertEquals(1, response.getActive().size());
        assertEquals(first.getId(), response.getActive().get(0).getId());
        assertEquals(2, response.getRecent().size());
        assertEquals(third.getId(), response.getRecent().get(0).getId());
        assertEquals(second.getId(), response.getRecent().get(1).getId());
        assertEquals(DiagnosticRunState.EXPIRED, store.find(second.getId()).orElseThrow().getState());
        assertEquals(DiagnosticRunState.EXPIRED, store.find(third.getId()).orElseThrow().getState());
    }

    @Test
    void markersCanBeAddedRetroactivelyWithinPreRollAndAreBounded() {
        DiagnosticRunService limited = createService(TTL, 2, 2, 120);
        DiagnosticRun run = limited.startRun(deviceAnalysisRequest("device-1", "/developer"),
                DiagnosticActor.adminconsole());
        clock.advanceSeconds(30);

        DiagnosticMarkersResponse created = limited.addMarker(run.getId(),
                new DiagnosticMarkerRequest(null, "Wiedergabestart"), new DiagnosticActor("user:7", "session-1"));
        assertEquals(1, created.getMarkers().size());
        assertEquals(clock.instant(), created.getMarkers().get(0).getAt());
        assertEquals("Wiedergabestart", created.getMarkers().get(0).getLabel());
        assertEquals(run.getId(), created.getRun().getId());

        Instant preRollEdge = run.getStartedAt().minusSeconds(120);
        DiagnosticMarkersResponse retro = limited.addMarker(run.getId(),
                new DiagnosticMarkerRequest(preRollEdge.toString(), "retro"), DiagnosticActor.adminconsole());
        assertEquals(2, retro.getMarkers().size());
        assertEquals(preRollEdge, retro.getMarkers().get(0).getAt());

        assertThrows(BadRequestException.class, () -> limited.addMarker(run.getId(),
                new DiagnosticMarkerRequest(run.getStartedAt().minusSeconds(121).toString(), "tooEarly"),
                DiagnosticActor.adminconsole()));
        assertThrows(BadRequestException.class, () -> limited.addMarker(run.getId(),
                new DiagnosticMarkerRequest(clock.instant().plusSeconds(1).toString(), "future"),
                DiagnosticActor.adminconsole()));
        assertThrows(BadRequestException.class, () -> limited.addMarker(run.getId(),
                new DiagnosticMarkerRequest("not-a-date", null), DiagnosticActor.adminconsole()));
        assertThrows(BadRequestException.class, () -> limited.addMarker(run.getId(),
                new DiagnosticMarkerRequest(null, "x".repeat(201)), DiagnosticActor.adminconsole()));
        assertThrows(BadRequestException.class, () -> limited.addMarker(run.getId(),
                new DiagnosticMarkerRequest(null, "bad\nlabel"), DiagnosticActor.adminconsole()));

        ConflictException limit = assertThrows(ConflictException.class, () -> limited.addMarker(run.getId(),
                new DiagnosticMarkerRequest(null, "third"), DiagnosticActor.adminconsole()));
        assertEquals(DiagnosticRunService.ERROR_MARKER_LIMIT, limit.getMessage());

        DiagnosticMarkersResponse listed = limited.listMarkers(run.getId());
        assertEquals(2, listed.getMarkers().size());
        assertTrue(auditStore.list(20).stream().anyMatch(e -> "MARKER".equals(e.getAction())));
        assertTrue(auditStore.list(20).stream().noneMatch(e -> e.getRunId() == null));
        assertThrows(NotFoundException.class, () -> limited.listMarkers("run-missing"));
    }

    @Test
    void markersForOtherToolsDoNotUseDeviceAnalysisPreRollAndWorkAfterFinish() {
        DiagnosticRunService limited = createService(TTL, 2, 20, 120);
        DiagnosticRun run = limited.startRun(new DiagnosticRunRequest("TOR_PROBE", "device-1", null, null),
                DiagnosticActor.adminconsole());
        clock.advanceSeconds(5);
        assertThrows(BadRequestException.class, () -> limited.addMarker(run.getId(),
                new DiagnosticMarkerRequest(run.getStartedAt().minusSeconds(1).toString(), "preRoll"),
                DiagnosticActor.adminconsole()));

        DiagnosticRun ended = limited.endRun(run.getId(), DiagnosticActor.adminconsole());
        clock.advanceSeconds(10);
        DiagnosticMarkersResponse retro = limited.addMarker(run.getId(),
                new DiagnosticMarkerRequest(ended.getStartedAt().plusSeconds(2).toString(), "retro"),
                DiagnosticActor.adminconsole());
        assertEquals(1, retro.getMarkers().size());
        assertEquals(ended.getStartedAt().plusSeconds(2), retro.getMarkers().get(0).getAt());
        assertThrows(BadRequestException.class, () -> limited.addMarker(run.getId(),
                new DiagnosticMarkerRequest(clock.instant().toString(), "afterFinish"),
                DiagnosticActor.adminconsole()));

        clock.advanceSeconds(TTL + 31);
        assertThrows(NotFoundException.class, () -> limited.listMarkers(run.getId()));
    }

    @Test
    void runSurvivesReloadAndRecoveryMarksActiveRunsInterrupted() {
        DiagnosticRun run = service.startRun(deviceAnalysisRequest("device-1", "/developer"), DiagnosticActor.adminconsole());
        DiagnosticRunService reloaded = createService(TTL, 2);
        DiagnosticRun loaded = reloaded.getRun(run.getId());
        assertEquals(DiagnosticRunState.RUNNING, loaded.getState());
        assertEquals(run.getContext(), loaded.getContext());

        Instant now = clock.instant();
        DiagnosticRun pending = seedRun("run-" + "2".repeat(24), DiagnosticRunState.PENDING, now);
        DiagnosticRun completed = seedRun("run-" + "1".repeat(24), DiagnosticRunState.COMPLETED, now);
        DiagnosticToolRunner runner = mock(DiagnosticToolRunner.class);
        reloaded.registerRunner("DEVICE_ANALYSIS", runner);

        reloaded.recoverInterruptedRuns();

        DiagnosticRun recovered = store.find(run.getId()).orElseThrow();
        assertEquals(DiagnosticRunState.INTERRUPTED, recovered.getState());
        assertEquals(now, recovered.getFinishedAt());
        assertEquals(now.plusSeconds(TTL), recovered.getExpiresAt());
        assertEquals(DiagnosticRunService.ERROR_INTERRUPTED, recovered.getError());
        DiagnosticRun recoveredPending = store.find(pending.getId()).orElseThrow();
        assertEquals(DiagnosticRunState.INTERRUPTED, recoveredPending.getState());
        assertEquals(DiagnosticRunService.ERROR_INTERRUPTED, recoveredPending.getError());
        assertEquals(DiagnosticRunState.COMPLETED, store.find(completed.getId()).orElseThrow().getState());
        verify(runner, times(2)).onInterrupt(any(DiagnosticRun.class));
        assertTrue(auditStore.list(20).stream().anyMatch(e -> "INTERRUPT".equals(e.getAction())));
    }

    @Test
    void ttlMarkerAndPreRollConfigurationAreClampedAndInitSchedulesMaintenance() {
        assertEquals(86400L, createService(999_999L, 2).getRunTtlSeconds());
        assertEquals(3600L, createService(0L, 2).getRunTtlSeconds());
        assertEquals(10L, createService(10L, 2).getRunTtlSeconds());
        assertEquals(20, createService(TTL, 2, 0, -1).getMaxMarkers());
        assertEquals(100, createService(TTL, 2, 999, 9999).getMaxMarkers());
        assertEquals(120L, createService(TTL, 2, 0, -1).getPreRollSeconds());
        assertEquals(120L, createService(TTL, 2, 0, 0).getPreRollSeconds());
        assertEquals(600L, createService(TTL, 2, 20, 9999).getPreRollSeconds());

        DiagnosticRunService shortTtl = createService(10L, 2);
        shortTtl.init();
        verify(scheduler).scheduleWithFixedDelay(any(Runnable.class), Mockito.eq(30L), Mockito.eq(30L),
                Mockito.eq(TimeUnit.SECONDS));
        shortTtl.init();
        verify(scheduler, times(1)).scheduleWithFixedDelay(any(Runnable.class), Mockito.anyLong(),
                Mockito.anyLong(), Mockito.eq(TimeUnit.SECONDS));
        DiagnosticRun run = shortTtl.startRun(deviceAnalysisRequest("device-1", "/developer"), DiagnosticActor.adminconsole());
        DiagnosticRun ended = shortTtl.endRun(run.getId(), DiagnosticActor.adminconsole());
        assertEquals(Duration.ofSeconds(10), Duration.between(ended.getFinishedAt(), ended.getExpiresAt()));
    }

    @Test
    void developerModeDeactivationReleasesRunsAndDeletesAllAnalysisKeysOnly() {
        DiagnosticToolRunner runner = mock(DiagnosticToolRunner.class);
        service.registerRunner("DEVICE_ANALYSIS", runner);
        DiagnosticRun run = service.startRun(deviceAnalysisRequest("device-1", "/developer"), DiagnosticActor.adminconsole());
        service.addMarker(run.getId(), new DiagnosticMarkerRequest(null, "marker"), DiagnosticActor.adminconsole());
        assertNotNull(teardownListener.get());
        try (Jedis jedis = pool.getResource()) {
            jedis.rpush(DiagnosticRunStore.eventsKey(run.getId()), "{}");
            jedis.set("recording:analysis:keep", "keep");
            jedis.set("other:key", "keep");
            jedis.rpush("pf:decisions:device-1", "{\"v\":1}");
            jedis.set("pf:decisions:device-1:meta", "{}");
        }
        assertFalse(auditStore.list(10).isEmpty());

        teardownListener.get().run();

        ArgumentCaptor<DiagnosticRun> cancelledCaptor = ArgumentCaptor.forClass(DiagnosticRun.class);
        verify(runner).onCancel(cancelledCaptor.capture());
        assertEquals(DiagnosticRunState.CANCELLED, cancelledCaptor.getValue().getState());
        assertTrue(store.findAll().isEmpty());
        assertTrue(store.getIndexedIds().isEmpty());
        assertTrue(store.find(run.getId()).isEmpty());
        assertTrue(auditStore.list(10).isEmpty());
        try (Jedis jedis = pool.getResource()) {
            assertNull(jedis.get(DiagnosticRunStore.markersKey(run.getId())));
            assertNull(jedis.get(DiagnosticRunStore.eventsKey(run.getId())));
            assertNull(jedis.get(DiagnosticAuditStore.AUDIT_KEY));
            assertEquals("keep", jedis.get("recording:analysis:keep"));
            assertEquals("keep", jedis.get("other:key"));
            assertEquals(1L, jedis.llen("pf:decisions:device-1"));
            assertEquals("{}", jedis.get("pf:decisions:device-1:meta"));
        }
    }

    @Test
    void auditEntriesContainIdentifiersButNoContentOriginMarkerLabelOrClientIp() {
        CapturingAppender appender = attachAuditAppender();
        try {
            DiagnosticActor actor = new DiagnosticActor("user:7", "abc12345");
            DiagnosticRun first = service.startRun(
                    deviceAnalysisRequest("device-1", "/developer?tab=statistics&view=dns&preset=1h&deviceId=SECRETVALUE"),
                    actor);
            service.addMarker(first.getId(), new DiagnosticMarkerRequest(null, "SECRETLABEL"), actor);
            service.endRun(first.getId(), actor);
            DiagnosticRun second = service.startRun(
                    deviceAnalysisRequest("device-2", "/developer?view=dns&markerLabel=hidden"),
                    actor);
            service.cancelRun(second.getId(), actor);
            assertThrows(NotFoundException.class, () -> service.endRun("run-missing", actor));
        } finally {
            detachAuditAppender(appender);
        }

        List<String> lines = appender.messages;
        assertEquals(5, lines.size(), "expected two start, marker, end and cancel audit lines: " + lines);
        assertTrue(lines.stream().anyMatch(l -> l.contains("event=diagnostic_run_start")));
        assertTrue(lines.stream().anyMatch(l -> l.contains("event=diagnostic_run_marker")));
        assertTrue(lines.stream().anyMatch(l -> l.contains("event=diagnostic_run_end")));
        assertTrue(lines.stream().anyMatch(l -> l.contains("event=diagnostic_run_cancel")));
        for (String line : lines) {
            assertTrue(line.contains("runId=run-"));
            assertTrue(line.contains("tool=DEVICE_ANALYSIS"));
            assertTrue(line.contains("deviceId=device-"));
            assertTrue(line.contains("adminUser=user:7"));
            assertTrue(line.contains("adminSession=abc12345"));
            assertFalse(line.contains("SECRETVALUE"));
            assertFalse(line.contains("SECRETLABEL"));
            assertFalse(line.contains("hidden"));
            assertFalse(line.contains("token"));
            assertFalse(line.contains("statistics"));
            assertFalse(line.contains("/developer"));
            assertFalse(line.contains("preset"));
            assertFalse(line.contains("Europe/Berlin"));
            assertFalse(line.contains("127.0.0.1"));
            assertFalse(line.contains("192.168."));
        }

        List<DiagnosticAuditEntry> entries = auditStore.list(50);
        assertEquals(5, entries.size());
        assertTrue(entries.stream().anyMatch(e -> "MARKER".equals(e.getAction())));
        assertTrue(entries.stream().anyMatch(e -> "END".equals(e.getAction())));
        assertTrue(entries.stream().anyMatch(e -> "CANCEL".equals(e.getAction())));
        for (DiagnosticAuditEntry entry : entries) {
            assertNotNull(entry.getAt());
            assertTrue(entry.getRunId().startsWith("run-"));
            assertNotNull(entry.getTool());
            assertNotNull(entry.getAdminUser());
            assertNotNull(entry.getAdminSession());
            String json = entry.getAction() + entry.getRunId() + entry.getTool()
                    + entry.getDeviceId() + entry.getAdminUser() + entry.getAdminSession();
            assertFalse(json.contains("SECRETVALUE"));
            assertFalse(json.contains("SECRETLABEL"));
            assertFalse(json.contains("hidden"));
            assertFalse(json.contains("/developer"));
            assertFalse(json.contains("127.0.0.1"));
            assertFalse(json.contains("statistics"));
        }
    }

    @Test
    void corruptRunStateAndInvalidIdAreHandledAsNotFoundWithoutNpe() {
        assertThrows(NotFoundException.class, () -> service.getRun("run-1"));
        assertThrows(NotFoundException.class, () -> service.getRun("run-000000000000000000000000:events"));
        assertThrows(NotFoundException.class, () -> service.getRun(null));

        DiagnosticRun corrupt = seedRun("run-" + "a".repeat(24), DiagnosticRunState.RUNNING, clock.instant());
        corrupt.setState(null);
        store.save(corrupt);
        assertThrows(NotFoundException.class, () -> service.getRun(corrupt.getId()));
        assertTrue(store.find(corrupt.getId()).isEmpty());

        DiagnosticRun corruptList = seedRun("run-" + "b".repeat(24), DiagnosticRunState.COMPLETED, clock.instant());
        corruptList.setState(null);
        store.save(corruptList);
        DiagnosticRunsResponse list = service.listRuns(false, 10);
        assertTrue(list.getActive().isEmpty());
        assertTrue(list.getRecent().isEmpty());
        assertTrue(store.find(corruptList.getId()).isEmpty());

        DiagnosticRun corruptEnd = seedRun("run-" + "c".repeat(24), DiagnosticRunState.RUNNING, clock.instant());
        corruptEnd.setState(null);
        store.save(corruptEnd);
        assertThrows(NotFoundException.class, () -> service.endRun(corruptEnd.getId(), DiagnosticActor.adminconsole()));
        assertTrue(store.find(corruptEnd.getId()).isEmpty());

        DiagnosticRun corruptCancel = seedRun("run-" + "d".repeat(24), DiagnosticRunState.RUNNING, clock.instant());
        corruptCancel.setState(null);
        store.save(corruptCancel);
        assertThrows(NotFoundException.class, () -> service.cancelRun(corruptCancel.getId(), DiagnosticActor.adminconsole()));
        assertTrue(store.find(corruptCancel.getId()).isEmpty());
    }

    @Test
    void runnerCallbackFailuresAreIsolatedAndDeactivationCancelsInTerminalState() {
        List<DiagnosticRunState> cancelledStates = new ArrayList<>();
        DiagnosticToolRunner runner = new DiagnosticToolRunner() {
            @Override
            public void onEnd(DiagnosticRun run) {
                throw new IllegalStateException("end callback failure");
            }

            @Override
            public void onCancel(DiagnosticRun run) {
                cancelledStates.add(run.getState());
                throw new IllegalStateException("cancel callback failure");
            }
        };
        service.registerRunner("DEVICE_ANALYSIS", runner);

        DiagnosticRun first = service.startRun(deviceAnalysisRequest("device-1", "/developer"), DiagnosticActor.adminconsole());
        DiagnosticRun ended = service.endRun(first.getId(), DiagnosticActor.adminconsole());
        assertEquals(DiagnosticRunState.COMPLETED, ended.getState());

        DiagnosticRun second = service.startRun(deviceAnalysisRequest("device-2", "/developer"), DiagnosticActor.adminconsole());
        DiagnosticRun cancelled = service.cancelRun(second.getId(), DiagnosticActor.adminconsole());
        assertEquals(DiagnosticRunState.CANCELLED, cancelled.getState());
        assertEquals(List.of(DiagnosticRunState.CANCELLED), cancelledStates);

        service.startRun(deviceAnalysisRequest("device-3", "/developer"), DiagnosticActor.adminconsole());
        teardownListener.get().run();
        assertEquals(2, cancelledStates.size());
        assertTrue(cancelledStates.stream().allMatch(state -> state == DiagnosticRunState.CANCELLED));
        assertTrue(store.findAll().isEmpty());
    }

    @Test
    void failedRunnerMarksRunFailedWithErrorKey() {
        service.registerRunner("TOR_PROBE", new DiagnosticToolRunner() {
            @Override
            public void onStart(DiagnosticRun run) {
                throw new IllegalStateException("boom");
            }
        });
        assertThrows(IllegalStateException.class, () -> service.startRun(
                new DiagnosticRunRequest("TOR_PROBE", "device-1", null, null), DiagnosticActor.adminconsole()));
        List<DiagnosticRun> runs = store.findAll();
        assertEquals(1, runs.size());
        assertEquals(DiagnosticRunState.FAILED, runs.get(0).getState());
        assertNotNull(runs.get(0).getFinishedAt());
        assertNotNull(runs.get(0).getError());
        assertNotEquals(null, runs.get(0).getExpiresAt());
        assertTrue(auditStore.list(20).stream().anyMatch(e -> "FAILED".equals(e.getAction())));
    }

    @Test
    void auditApiLimitIsClampedToServiceMaximum() {
        for (int i = 0; i < 60; i++) {
            auditStore.record(new DiagnosticAuditEntry(clock.instant(), "START", "run-" + i,
                    "PING", null, "admin", "adminconsole"));
        }
        assertEquals(50, service.listAudit(0).getEntries().size());
        assertEquals(5, service.listAudit(5).getEntries().size());
        assertEquals(50, service.listAudit(9999).getEntries().size());
    }

    @Test
    void developerModeDeactivationDuringValidationCannotCreateRunOrAudit() throws Exception {
        CountDownLatch inValidation = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(deviceService.getDeviceById("device-1")).thenAnswer(invocation -> {
            inValidation.countDown();
            if (!release.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("validation latch timed out");
            }
            return new Device();
        });
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<DiagnosticRun> future = executor.submit(() ->
                    service.startRun(deviceAnalysisRequest("device-1", "/developer"), DiagnosticActor.adminconsole()));
            assertTrue(inValidation.await(5, TimeUnit.SECONDS));

            developerModeActive.set(false);
            teardownListener.get().run();
            release.countDown();

            ExecutionException exception = assertThrows(ExecutionException.class,
                    () -> future.get(5, TimeUnit.SECONDS));
            assertTrue(exception.getCause() instanceof ForbiddenException,
                    String.valueOf(exception.getCause()));
            assertEquals(DiagnosticRunService.ERROR_INACTIVE, exception.getCause().getMessage());
            assertTrue(store.findAll().isEmpty());
            assertTrue(store.getIndexedIds().isEmpty());
            assertTrue(auditStore.list(50).isEmpty());
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void listMarkersExpiresActiveRunsLazilyAtEndsAt() {
        DiagnosticToolRunner runner = mock(DiagnosticToolRunner.class);
        service.registerRunner("DEVICE_ANALYSIS", runner);
        DiagnosticRun run = service.startRun(deviceAnalysisRequest("device-1", "/developer"),
                DiagnosticActor.adminconsole());

        clock.advanceSeconds(601);
        DiagnosticMarkersResponse markers = service.listMarkers(run.getId());

        assertEquals(DiagnosticRunState.EXPIRED, markers.getRun().getState());
        assertEquals(run.getEndsAt(), markers.getRun().getFinishedAt());
        assertEquals(run.getEndsAt().plusSeconds(TTL), markers.getRun().getExpiresAt());
        verify(runner).onExpire(any(DiagnosticRun.class));
        assertEquals(DiagnosticRunState.EXPIRED, service.getRun(run.getId()).getState());
        assertEquals(1, auditStore.list(20).stream().filter(e -> "EXPIRE".equals(e.getAction())).count());
    }

    @Test
    void finishedRunsPastTtlReturn404AndAreRemovedOnAllAccessPaths() {
        Instant now = clock.instant();
        String[] ids = {
                "run-" + "1".repeat(24), "run-" + "2".repeat(24), "run-" + "3".repeat(24),
                "run-" + "4".repeat(24), "run-" + "5".repeat(24), "run-" + "6".repeat(24)
        };
        for (String id : ids) {
            seedRun(id, DiagnosticRunState.COMPLETED, now);
        }
        clock.advanceSeconds(TTL + 1);

        assertThrows(NotFoundException.class, () -> service.getRun(ids[0]));
        assertTrue(store.find(ids[0]).isEmpty());
        assertThrows(NotFoundException.class, () -> service.endRun(ids[1], DiagnosticActor.adminconsole()));
        assertTrue(store.find(ids[1]).isEmpty());
        assertThrows(NotFoundException.class, () -> service.cancelRun(ids[2], DiagnosticActor.adminconsole()));
        assertTrue(store.find(ids[2]).isEmpty());
        assertThrows(NotFoundException.class, () -> service.listMarkers(ids[3]));
        assertTrue(store.find(ids[3]).isEmpty());
        assertThrows(NotFoundException.class, () -> service.addMarker(ids[4],
                new DiagnosticMarkerRequest(null, "marker"), DiagnosticActor.adminconsole()));
        assertTrue(store.find(ids[4]).isEmpty());

        DiagnosticRunsResponse listed = service.listRuns(false, 10);
        assertTrue(listed.getRecent().isEmpty());
        assertTrue(store.find(ids[5]).isEmpty());
        assertFalse(store.getIndexedIds().contains(ids[5]));

        DiagnosticRun ended = service.startRun(
                new DiagnosticRunRequest("DOCTOR_DIAGNOSIS", null, null, null), DiagnosticActor.adminconsole());
        service.endRun(ended.getId(), DiagnosticActor.adminconsole());
        clock.advanceSeconds(TTL + 1);
        assertThrows(NotFoundException.class, () -> service.getRun(ended.getId()));
        assertTrue(store.find(ended.getId()).isEmpty());
    }

    @Test
    void originQueryAllowlistAcceptsContextRoutes() {
        DiagnosticRun run = service.startRun(new DiagnosticRunRequest("DOCTOR_DIAGNOSIS", null, null,
                new DiagnosticRunOrigin("statistics:dns",
                        "/developer?tab=statistics&view=dns&preset=1h&compare=previous&unit=auto"
                                + "&deviceId=device-1&returnTo=%2Fdeveloper%3Fview%3Ddns")),
                DiagnosticActor.adminconsole());
        assertEquals("/developer?tab=statistics&view=dns&preset=1h&compare=previous&unit=auto"
                + "&deviceId=device-1&returnTo=%2Fdeveloper%3Fview%3Ddns", run.getOrigin().getUrl());
    }

    @Test
    void unknownToolRunsFailClosedWhileDeveloperModeInactive() {
        Instant now = clock.instant();
        DiagnosticRun legacy = new DiagnosticRun();
        legacy.setId("run-" + "f".repeat(24));
        legacy.setTool("LEGACY_UNKNOWN");
        legacy.setState(DiagnosticRunState.RUNNING);
        legacy.setDeviceId("device-1");
        legacy.setStartedAt(now);
        legacy.setEndsAt(now.plusSeconds(60));
        legacy.setMaxDuration(60L);
        legacy.setProgress(new DiagnosticRunProgress(0, 0));
        legacy.setExpiresAt(now.plusSeconds(TTL));
        store.save(legacy);

        developerModeActive.set(false);
        assertThrows(ForbiddenException.class, () -> service.getRun(legacy.getId()));
        assertTrue(service.listRuns(false, 10).getActive().isEmpty());

        developerModeActive.set(true);
        assertEquals(legacy.getId(), service.getRun(legacy.getId()).getId());
    }

    private DiagnosticRun seedRun(String id, DiagnosticRunState state, Instant now) {
        DiagnosticRun run = new DiagnosticRun();
        run.setId(id);
        run.setTool("DEVICE_ANALYSIS");
        run.setState(state);
        run.setDeviceId("device-1");
        run.setStartedAt(now.minusSeconds(10));
        run.setEndsAt(now.plusSeconds(1800));
        run.setMaxDuration(1800L);
        run.setFinishedAt(state.isTerminal() ? now.minusSeconds(5) : null);
        run.setExpiresAt(now.plusSeconds(TTL));
        run.setProgress(new DiagnosticRunProgress(0, 0));
        run.setContext(analysisWindow.resolve(Map.of("preset", "1h", "deviceId", "device-1")));
        run.setOrigin(new DiagnosticRunOrigin("statistics:dns", "/developer"));
        store.save(run);
        return run;
    }

    private static CapturingAppender attachAuditAppender() {
        Logger logger = (Logger) LogManager.getLogger(DiagnosticRunAuditLog.LOGGER_NAME);
        Configuration configuration = logger.getContext().getConfiguration();
        LoggerConfig loggerConfig = configuration.getLoggerConfig(logger.getName());
        CapturingAppender appender = new CapturingAppender();
        appender.start();
        appender.previousLevel = loggerConfig.getLevel();
        appender.loggerConfig = loggerConfig;
        loggerConfig.addAppender(appender, Level.INFO, null);
        loggerConfig.setLevel(Level.INFO);
        logger.getContext().updateLoggers();
        return appender;
    }

    private static void detachAuditAppender(CapturingAppender appender) {
        appender.loggerConfig.removeAppender(appender.getName());
        appender.loggerConfig.setLevel(appender.previousLevel);
        appender.stop();
        Logger logger = (Logger) LogManager.getLogger(DiagnosticRunAuditLog.LOGGER_NAME);
        logger.getContext().updateLoggers();
    }

    private static final class CapturingAppender extends AbstractAppender {
        private final List<String> messages = new ArrayList<>();
        private LoggerConfig loggerConfig;
        private Level previousLevel;

        private CapturingAppender() {
            super("diagnostic-audit-capturing", null,
                    PatternLayout.newBuilder().withPattern("%m").build(), true, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(LogEvent event) {
            if (DiagnosticRunAuditLog.LOGGER_NAME.equals(event.getLoggerName())) {
                messages.add(event.getMessage().getFormattedMessage());
            }
        }
    }

    static final class MutableClock extends Clock {
        private Instant instant;
        private final ZoneId zone;

        MutableClock(Instant instant) {
            this(instant, ZoneOffset.UTC);
        }

        MutableClock(Instant instant, ZoneId zone) {
            this.instant = instant;
            this.zone = zone;
        }

        void advanceSeconds(long seconds) {
            instant = instant.plusSeconds(seconds);
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return new MutableClock(instant, zone);
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
