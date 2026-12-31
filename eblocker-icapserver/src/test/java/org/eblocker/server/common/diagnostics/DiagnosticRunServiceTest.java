package org.eblocker.server.common.diagnostics;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.apache.logging.log4j.core.config.Property;
import org.eblocker.server.common.TestRedisServer;
import org.eblocker.server.common.analysis.AnalysisWindow;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ConflictException;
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
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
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
    private DeviceService deviceService;
    private DeveloperModeService modeService;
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
        store = new DiagnosticRunStore(pool, new com.fasterxml.jackson.databind.ObjectMapper()
                .registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule()));
        deviceService = mock(DeviceService.class);
        when(deviceService.getDeviceById(anyString())).thenAnswer(invocation ->
                DEVICES.contains(invocation.getArgument(0)) ? new Device() : null);
        modeService = mock(DeveloperModeService.class);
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
        return new DiagnosticRunService(registry, store, analysisWindow, deviceService, modeService,
                auditLog, clock, ttl, maxConcurrent, 30, scheduler);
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
        assertEquals(clock.instant().plusSeconds(1800), run.getEndsAt());
        assertEquals(run.getEndsAt().plusSeconds(TTL), run.getExpiresAt());
        assertNull(run.getFinishedAt());
        assertEquals(0, run.getProgress().getEvents());
        assertEquals(0, run.getProgress().getDropped());
        assertNotNull(run.getContext());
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
        assertTrue(store.getIndexedIds().contains(run.getId()));
    }

    @Test
    void startRunAcceptsOptionalOriginAndEmptyParams() {
        DiagnosticRun run = service.startRun(new DiagnosticRunRequest("TOR_PROBE", "device-1", null, null),
                DiagnosticActor.adminconsole());
        assertEquals("TOR_PROBE", run.getTool());
        assertEquals(clock.instant().plusSeconds(60), run.getEndsAt());
        assertNull(run.getOrigin());
        assertEquals(0, run.getProgress().getEvents());
    }

    @Test
    void rejectsInvalidToolDeviceParamsAndOrigin() {
        DiagnosticRunRequest[] invalid = {
                new DiagnosticRunRequest(null, "device-1", null, null),
                new DiagnosticRunRequest("UNKNOWN", "device-1", null, null),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", null, null, null),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "all", null, null),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "missing", null, null),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", Map.of("unknown", "x"), null),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", Map.of("preset", 42), null),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", Map.of("preset", "30d"), null),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", null,
                        new DiagnosticRunOrigin("statistics:dns", "https://evil.example/")),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", null,
                        new DiagnosticRunOrigin("statistics:dns", "//evil.example/")),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", null,
                        new DiagnosticRunOrigin("statistics:dns", "/developer/../admin")),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", null,
                        new DiagnosticRunOrigin("bad view", "/developer")),
                new DiagnosticRunRequest("DEVICE_ANALYSIS", "device-1", null,
                        new DiagnosticRunOrigin("statistics:dns", "javascript:alert(1)"))
        };
        for (DiagnosticRunRequest request : invalid) {
            assertThrows(BadRequestException.class, () -> service.startRun(request, DiagnosticActor.adminconsole()),
                    "expected rejection for " + request.getTool() + "/" + request.getDeviceId());
        }
        assertTrue(store.findAll().isEmpty());
    }

    @Test
    void enforcesOneDeviceAnalysisPerDeviceAndConcurrencyLimit() {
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

        clock.advanceSeconds(1800);
        DiagnosticRun expired = service.getRun(run.getId());
        assertEquals(DiagnosticRunState.EXPIRED, expired.getState());
        assertEquals(run.getEndsAt(), expired.getFinishedAt());
        assertEquals(run.getEndsAt().plusSeconds(TTL), expired.getExpiresAt());
        ArgumentCaptor<DiagnosticRun> expiredCaptor = ArgumentCaptor.forClass(DiagnosticRun.class);
        verify(runner).onExpire(expiredCaptor.capture());
        assertEquals(DiagnosticRunState.EXPIRED, expiredCaptor.getValue().getState());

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
        clock.advanceSeconds(61);
        DiagnosticRun third = service.startRun(new DiagnosticRunRequest("TOR_PROBE", "device-3", null, null),
                DiagnosticActor.adminconsole());
        clock.advanceSeconds(120);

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
    void startupRecoveryMarksActiveRunsInterrupted() {
        Instant now = clock.instant();
        DiagnosticRun running = seedRun("run-running", DiagnosticRunState.RUNNING, now);
        DiagnosticRun pending = seedRun("run-pending", DiagnosticRunState.PENDING, now);
        DiagnosticRun completed = seedRun("run-completed", DiagnosticRunState.COMPLETED, now);
        DiagnosticToolRunner runner = mock(DiagnosticToolRunner.class);
        service.registerRunner("DEVICE_ANALYSIS", runner);

        service.recoverInterruptedRuns();

        DiagnosticRun recoveredRunning = store.find(running.getId()).orElseThrow();
        assertEquals(DiagnosticRunState.INTERRUPTED, recoveredRunning.getState());
        assertEquals(now, recoveredRunning.getFinishedAt());
        assertEquals(now.plusSeconds(TTL), recoveredRunning.getExpiresAt());
        assertEquals(DiagnosticRunState.INTERRUPTED, store.find(pending.getId()).orElseThrow().getState());
        assertEquals(DiagnosticRunState.COMPLETED, store.find(completed.getId()).orElseThrow().getState());
        verify(runner, times(2)).onInterrupt(any(DiagnosticRun.class));
    }

    @Test
    void ttlAndMaintenanceAreClampedAndInitSchedulesMaintenance() {
        assertEquals(86400L, createService(999_999L, 2).getRunTtlSeconds());
        assertEquals(3600L, createService(0L, 2).getRunTtlSeconds());
        assertEquals(10L, createService(10L, 2).getRunTtlSeconds());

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
    void developerModeDeactivationReleasesAndDeletesRuns() {
        DiagnosticToolRunner runner = mock(DiagnosticToolRunner.class);
        service.registerRunner("DEVICE_ANALYSIS", runner);
        DiagnosticRun run = service.startRun(deviceAnalysisRequest("device-1", "/developer"), DiagnosticActor.adminconsole());
        assertNotNull(teardownListener.get());

        teardownListener.get().run();

        ArgumentCaptor<DiagnosticRun> cancelledCaptor = ArgumentCaptor.forClass(DiagnosticRun.class);
        verify(runner).onCancel(cancelledCaptor.capture());
        assertEquals(DiagnosticRunState.CANCELLED, cancelledCaptor.getValue().getState());
        assertTrue(store.findAll().isEmpty());
        assertTrue(store.getIndexedIds().isEmpty());
        assertTrue(store.find(run.getId()).isEmpty());
    }

    @Test
    void auditEntriesContainIdentifiersButNoContentOriginOrClientIp() {
        CapturingAppender appender = attachAuditAppender();
        try {
            DiagnosticActor actor = new DiagnosticActor("user:7", "abc12345");
            DiagnosticRun first = service.startRun(
                    deviceAnalysisRequest("device-1", "/developer?tab=statistics&token=SECRETVALUE"),
                    actor);
            service.endRun(first.getId(), actor);
            DiagnosticRun second = service.startRun(
                    deviceAnalysisRequest("device-2", "/developer?view=dns&content=hidden"),
                    actor);
            service.cancelRun(second.getId(), actor);
            assertThrows(NotFoundException.class, () -> service.endRun("run-missing", actor));
        } finally {
            detachAuditAppender(appender);
        }

        List<String> lines = appender.messages;
        assertEquals(4, lines.size(), "expected two start, one end and one cancel audit lines: " + lines);
        assertTrue(lines.stream().anyMatch(l -> l.contains("event=diagnostic_run_start")));
        assertTrue(lines.stream().anyMatch(l -> l.contains("event=diagnostic_run_end")));
        assertTrue(lines.stream().anyMatch(l -> l.contains("event=diagnostic_run_cancel")));
        for (String line : lines) {
            assertTrue(line.contains("runId=run-"));
            assertTrue(line.contains("tool=DEVICE_ANALYSIS"));
            assertTrue(line.contains("deviceId=device-"));
            assertTrue(line.contains("adminUser=user:7"));
            assertTrue(line.contains("adminSession=abc12345"));
            assertFalse(line.contains("SECRETVALUE"));
            assertFalse(line.contains("hidden"));
            assertFalse(line.contains("token"));
            assertFalse(line.contains("statistics"));
            assertFalse(line.contains("/developer"));
            assertFalse(line.contains("preset"));
            assertFalse(line.contains("Europe/Berlin"));
            assertFalse(line.contains("127.0.0.1"));
            assertFalse(line.contains("192.168."));
            assertFalse(line.contains("token="));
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
    void failedRunnerMarksRunFailed() {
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
        assertNotEquals(null, runs.get(0).getExpiresAt());
    }

    private DiagnosticRun seedRun(String id, DiagnosticRunState state, Instant now) {
        DiagnosticRun run = new DiagnosticRun();
        run.setId(id);
        run.setTool("DEVICE_ANALYSIS");
        run.setState(state);
        run.setDeviceId("device-1");
        run.setStartedAt(now.minusSeconds(10));
        run.setEndsAt(now.plusSeconds(1800));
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
