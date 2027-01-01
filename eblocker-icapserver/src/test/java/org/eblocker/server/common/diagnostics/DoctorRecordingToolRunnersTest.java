package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.eblocker.server.common.TestRedisServer;
import org.eblocker.server.common.analysis.AnalysisWindow;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.recorder.DomainRequestRecorder;
import org.eblocker.server.common.util.StartRecordingRequestData;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.RecordingService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DoctorRecordingToolRunnersTest {

    private static final Set<String> DEVICES = Set.of("device-1", "device-2");
    private static TestRedisServer redisServer;
    private static JedisPool pool;

    private MutableClock clock;
    private Instant recordingStart;
    private Instant recordingEnd;
    private DiagnosticRunStore store;
    private DiagnosticAuditStore auditStore;
    private DiagnosticRunService runService;
    private RecordingService recordingService;
    private DeviceService deviceService;
    private Device device;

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
        device = new Device();
        device.setDomainRecordingEnabled(false);
        deviceService = mock(DeviceService.class);
        when(deviceService.getDeviceById(anyString())).thenAnswer(invocation ->
                DEVICES.contains(invocation.getArgument(0)) ? device : null);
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
        recordingService = mock(RecordingService.class);
        when(recordingService.recordingStartStop(any())).thenReturn(true);
        when(recordingService.getRecordingStatus()).thenReturn(false);
        when(recordingService.startRecording(any())).thenAnswer(invocation -> {
            StartRecordingRequestData request = invocation.getArgument(0);
            return new RecordingService.RecordingSnapshot(true, "rec-test", request.getTargetID(),
                    clock.instant(), request.getTimeLimit(), request.getSizeLimit());
        });
        DomainRequestRecorder recorder = mock(DomainRequestRecorder.class);
        recordingStart = clock.instant().minusSeconds(600);
        recordingEnd = clock.instant().plusSeconds(6600);
        when(recorder.getRecordingStart("device-1")).thenReturn(recordingStart);
        when(recorder.getRecordingEnd("device-1")).thenReturn(recordingEnd);

        runService.registerRunner(DiagnosticToolRegistry.MANUAL_RECORDING,
                new DoctorManualRecordingToolRunner(recordingService, clock, 100));
        runService.registerRunner(DiagnosticToolRegistry.PF_DOMAIN_RECORDING,
                new DoctorPfRecordingToolRunner(deviceService, recorder, clock));
    }

    @AfterEach
    void tearDown() {
        try (Jedis jedis = pool.getResource()) {
            jedis.flushAll();
        }
    }

    @Test
    void manualRecordingRunPassesExistingLimitsAndStopsOnEndCancelExpire() {
        DiagnosticRun run = runService.startRun(new DiagnosticRunRequest("MANUAL_RECORDING", "device-1",
                Map.of("durationSeconds", 300, "sizeLimit", 200), null), DiagnosticActor.adminconsole());
        assertEquals(DiagnosticRunState.RUNNING, run.getState());
        assertEquals("recording", run.getResult().get("state"));
        assertEquals(Boolean.TRUE, run.getResult().get("recordingActive"));
        assertEquals("device-1", run.getResult().get("deviceId"));
        assertEquals(300, run.getResult().get("timeLimitSeconds"));
        assertEquals(200, run.getResult().get("sizeLimitMb"));
        assertEquals("/api/adminconsole/recording/status", run.getResultLinks().get("status"));
        assertEquals("/api/adminconsole/recording/result", run.getResultLinks().get("result"));
        assertEquals("rec-test", run.getResult().get("recordingId"));
        ArgumentCaptor<StartRecordingRequestData> startCaptor =
                ArgumentCaptor.forClass(StartRecordingRequestData.class);
        verify(recordingService).startRecording(startCaptor.capture());
        assertEquals("start", startCaptor.getValue().getRecordingStatus());
        assertEquals("device-1", startCaptor.getValue().getTargetID());
        assertEquals(300, startCaptor.getValue().getTimeLimit());
        assertEquals(200, startCaptor.getValue().getSizeLimit());

        DiagnosticRunConflictException conflict = assertThrows(DiagnosticRunConflictException.class,
                () -> runService.startRun(new DiagnosticRunRequest("MANUAL_RECORDING", "device-2",
                        null, null), DiagnosticActor.adminconsole()));
        assertEquals("manualRecording", conflict.getReason());
        assertEquals(run.getId(), conflict.getActiveRunId());

        DiagnosticRun ended = runService.endRun(run.getId(), DiagnosticActor.adminconsole());
        assertEquals(DiagnosticRunState.COMPLETED, ended.getState());
        assertEquals("stopped", ended.getResult().get("state"));
        assertEquals("end", ended.getResult().get("stopReason"));
        assertEquals(Boolean.FALSE, ended.getResult().get("recordingActive"));
        assertEquals("device-1", ended.getResult().get("deviceId"));
        ArgumentCaptor<StartRecordingRequestData> stopCaptor =
                ArgumentCaptor.forClass(StartRecordingRequestData.class);
        verify(recordingService).recordingStartStop(stopCaptor.capture());
        assertEquals("stop", stopCaptor.getValue().getRecordingStatus());
        assertTrue(auditStore.list(20).stream().anyMatch(e -> "END".equals(e.getAction())));
    }

    @Test
    void manualRecordingCancelExpireAndInterruptMapToStop() {
        DiagnosticRun first = runService.startRun(new DiagnosticRunRequest("MANUAL_RECORDING", "device-1",
                Map.of("durationSeconds", 120), null), DiagnosticActor.adminconsole());
        DiagnosticRun cancelled = runService.cancelRun(first.getId(), DiagnosticActor.adminconsole());
        assertEquals(DiagnosticRunState.CANCELLED, cancelled.getState());
        assertEquals("cancel", cancelled.getResult().get("stopReason"));
        assertEquals(Boolean.TRUE, cancelled.getResult().get("aborted"));
        assertEquals(Boolean.TRUE, cancelled.getResult().get("incomplete"));

        DiagnosticRun second = runService.startRun(new DiagnosticRunRequest("MANUAL_RECORDING", "device-1",
                Map.of("durationSeconds", 5), null), DiagnosticActor.adminconsole());
        clock.advanceSeconds(6);
        DiagnosticRun expired = runService.getRun(second.getId());
        assertEquals(DiagnosticRunState.EXPIRED, expired.getState());
        assertEquals("expire", expired.getResult().get("stopReason"));
        assertEquals(Boolean.TRUE, expired.getResult().get("expired"));

        DiagnosticRun third = runService.startRun(new DiagnosticRunRequest("MANUAL_RECORDING", "device-1",
                null, null), DiagnosticActor.adminconsole());
        runService.recoverInterruptedRuns();
        DiagnosticRun interrupted = runService.getRun(third.getId());
        assertEquals(DiagnosticRunState.INTERRUPTED, interrupted.getState());
        assertEquals("interrupt", interrupted.getResult().get("stopReason"));
        assertEquals(Boolean.TRUE, interrupted.getResult().get("interrupted"));
        long stopCalls = org.mockito.Mockito.mockingDetails(recordingService).getInvocations().stream()
                .filter(inv -> "recordingStartStop".equals(inv.getMethod().getName()))
                .map(inv -> (StartRecordingRequestData) inv.getArgument(0))
                .filter(req -> "stop".equals(req.getRecordingStatus()))
                .count();
        assertTrue(stopCalls >= 3, "expected stop calls for cancel/expire/interrupt, got " + stopCalls);
    }

    @Test
    void manualRecordingConflictWhenLegacyRecordingAlreadyActive() {
        org.mockito.Mockito.doReturn(null).when(recordingService).startRecording(any());
        when(recordingService.getRecordingStatus()).thenReturn(true);
        DiagnosticRunConflictException conflict = assertThrows(DiagnosticRunConflictException.class,
                () -> runService.startRun(new DiagnosticRunRequest("MANUAL_RECORDING", "device-1",
                        null, null), DiagnosticActor.adminconsole()));
        assertEquals(DiagnosticRunService.ERROR_CONFLICT_MANUAL_RECORDING, conflict.getMessage());
        assertEquals("manualRecording", conflict.getReason());
        assertTrue(store.findAll().isEmpty());
    }

    @Test
    void pfRecordingEnablesStopsAndAdoptsDeviceToggle() {
        DiagnosticRun run = runService.startRun(new DiagnosticRunRequest("PF_DOMAIN_RECORDING", "device-1",
                null, null), DiagnosticActor.adminconsole());
        assertTrue(device.isDomainRecordingEnabled());
        verify(deviceService).updateDevice(device);
        assertEquals(Boolean.TRUE, run.getRunsUntilDisabled());
        assertEquals(DiagnosticRunState.RUNNING, run.getState());
        assertEquals(Boolean.TRUE, run.getResult().get("enabled"));
        assertEquals(Boolean.TRUE, run.getResult().get("recordingActive"));
        assertEquals(Boolean.FALSE, run.getResult().get("adopted"));
        assertEquals(Boolean.TRUE, run.getResult().get("unbounded"));
        assertEquals(Boolean.TRUE, run.getResult().get("runsUntilDisabled"));
        assertEquals("until_disabled", run.getResult().get("unboundedReason"));
        assertEquals(recordingStart.toString(), run.getResult().get("recordingStart"));
        assertEquals(recordingEnd.toString(), run.getResult().get("recordingEnd"));

        DiagnosticRunConflictException conflict = assertThrows(DiagnosticRunConflictException.class,
                () -> runService.startRun(new DiagnosticRunRequest("PF_DOMAIN_RECORDING", "device-1",
                        null, null), DiagnosticActor.adminconsole()));
        assertEquals("device", conflict.getReason());
        assertEquals(run.getId(), conflict.getActiveRunId());

        DiagnosticRun ended = runService.endRun(run.getId(), DiagnosticActor.adminconsole());
        assertEquals(DiagnosticRunState.COMPLETED, ended.getState());
        assertFalse(device.isDomainRecordingEnabled());
        assertEquals(Boolean.FALSE, ended.getResult().get("enabled"));
        assertEquals("end", ended.getResult().get("stopReason"));
        assertEquals(Boolean.TRUE, ended.getResult().get("unbounded"));
        assertEquals(Boolean.TRUE, ended.getResult().get("runsUntilDisabled"));
        verify(deviceService, times(2)).updateDevice(device);
    }

    @Test
    void pfRecordingAdoptsExistingEnabledStateAndStopsOnCancel() {
        device.setDomainRecordingEnabled(true);
        DiagnosticRun run = runService.startRun(new DiagnosticRunRequest("PF_DOMAIN_RECORDING", "device-1",
                null, null), DiagnosticActor.adminconsole());
        assertEquals(Boolean.TRUE, run.getResult().get("adopted"));
        verify(deviceService, never()).updateDevice(any(Device.class));
        DiagnosticRun cancelled = runService.cancelRun(run.getId(), DiagnosticActor.adminconsole());
        assertEquals(DiagnosticRunState.CANCELLED, cancelled.getState());
        assertFalse(device.isDomainRecordingEnabled());
        assertEquals(Boolean.TRUE, cancelled.getResult().get("aborted"));
        assertEquals("cancel", cancelled.getResult().get("stopReason"));
        verify(deviceService).updateDevice(device);
    }

    @Test
    void pfRecordingSyncsExternalToggleOffAndKeepsUnboundedRecordingOnExpiry() {
        DiagnosticRun external = runService.startRun(new DiagnosticRunRequest("PF_DOMAIN_RECORDING", "device-1",
                null, null), DiagnosticActor.adminconsole());
        device.setDomainRecordingEnabled(false);
        DiagnosticRun synced = runService.getRun(external.getId());
        assertEquals(DiagnosticRunState.COMPLETED, synced.getState());
        assertEquals(Boolean.TRUE, synced.getResult().get("stoppedExternally"));
        assertEquals(Boolean.FALSE, synced.getResult().get("enabled"));
        assertTrue(auditStore.list(20).stream().anyMatch(e -> "END".equals(e.getAction())));

        device.setDomainRecordingEnabled(false);
        DiagnosticRun expiring = runService.startRun(new DiagnosticRunRequest("PF_DOMAIN_RECORDING", "device-1",
                Map.of("durationSeconds", 5), null), DiagnosticActor.adminconsole());
        assertTrue(device.isDomainRecordingEnabled());
        clock.advanceSeconds(6);
        DiagnosticRun expired = runService.getRun(expiring.getId());
        assertEquals(DiagnosticRunState.EXPIRED, expired.getState());
        assertTrue(device.isDomainRecordingEnabled(), "expiry must not toggle the unbounded legacy setting off");
        assertEquals(Boolean.TRUE, expired.getResult().get("stillEnabled"));
        assertEquals(Boolean.TRUE, expired.getResult().get("runExpired"));
        assertEquals(Boolean.TRUE, expired.getResult().get("unbounded"));
        assertEquals(Boolean.TRUE, expired.getResult().get("runsUntilDisabled"));
        assertEquals(Boolean.TRUE, expired.getResult().get("enabled"));
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        private void advanceSeconds(long seconds) {
            instant = instant.plusSeconds(seconds);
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
