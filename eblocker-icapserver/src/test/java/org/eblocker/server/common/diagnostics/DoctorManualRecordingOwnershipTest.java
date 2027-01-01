package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.eblocker.server.common.TestRedisServer;
import org.eblocker.server.common.analysis.AnalysisWindow;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.TestDeviceFactory;
import org.eblocker.server.common.system.ScriptRunner;
import org.eblocker.server.common.util.StartRecordingRequestData;
import org.eblocker.server.common.util.TextLineProvider;
import org.eblocker.server.http.service.AppModuleService;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.RecordingService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DoctorManualRecordingOwnershipTest {

    private static final Set<String> DEVICES = Set.of("device-1", "device-2");
    private static final String HARDWARE_ADDRESS = "ab:cd:ef:01:23:45";
    private static TestRedisServer redisServer;
    private static JedisPool pool;

    @TempDir
    Path tempDir;

    private MutableClock clock;
    private DiagnosticRunStore store;
    private DiagnosticAuditStore auditStore;
    private DiagnosticRunService runService;
    private RecordingService recordingService;
    private ScriptRunner scriptRunner;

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
    void setUp() throws Exception {
        try (Jedis jedis = pool.getResource()) {
            jedis.flushAll();
        }
        clock = new MutableClock(Instant.parse("2027-01-01T10:00:00Z"));
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        store = new DiagnosticRunStore(pool, mapper);
        auditStore = new DiagnosticAuditStore(pool, mapper, clock, 200, 86400L);
        DeviceService deviceService = mock(DeviceService.class);
        Device device = TestDeviceFactory.createDevice("abcdef012345", "1.2.3.4", true);
        when(deviceService.getDeviceById(anyString())).thenAnswer(invocation ->
                DEVICES.contains(invocation.getArgument(0)) ? device : null);
        DeveloperModeService modeService = mock(DeveloperModeService.class);
        when(modeService.isActive()).thenReturn(true);
        doAnswer(invocation -> null).when(modeService).addTeardownListener(any(Runnable.class));
        DiagnosticToolRegistry registry = new DiagnosticToolRegistry();
        AnalysisWindow analysisWindow = new AnalysisWindow(clock, () -> ZoneId.of("Europe/Berlin"),
                now -> clock.instant().minus(Duration.ofDays(7)),
                () -> clock.instant().minus(Duration.ofDays(3)),
                DEVICES::contains);
        runService = new DiagnosticRunService(registry, store, analysisWindow, deviceService, modeService,
                new DiagnosticRunAuditLog(), auditStore, null, clock,
                3600L, 2, 30L, 20, 120L, mock(java.util.concurrent.ScheduledExecutorService.class));

        DataSource dataSource = mock(DataSource.class);
        when(dataSource.getDevice("device-1")).thenReturn(device);
        scriptRunner = mock(ScriptRunner.class);
        when(scriptRunner.runScript(eq("recording_start"), eq(HARDWARE_ADDRESS))).thenReturn(0);
        when(scriptRunner.runScript(eq("recording_stop"), eq(""))).thenReturn(0);
        when(scriptRunner.runScript(eq("recording_status"))).thenReturn(0);
        AppModuleService appModuleService = mock(AppModuleService.class);
        doAnswer(invocation -> null).when(appModuleService)
                .storeAndActivateEnabledState(anyInt(), anyBoolean());
        recordingService = new RecordingService(100, 100,
                tempDir.resolve("recording.pcap").toString(),
                tempDir.resolve("handshakes").toString(),
                tempDir.resolve("data").toString(),
                dataSource, scriptRunner, appModuleService, mock(TextLineProvider.class), clock);
        runService.registerRunner(DiagnosticToolRegistry.MANUAL_RECORDING,
                new DoctorManualRecordingToolRunner(recordingService, clock, 100));
    }

    @AfterEach
    void tearDown() {
        try (Jedis jedis = pool.getResource()) {
            jedis.flushAll();
        }
    }

    @Test
    void legacyStopReconcilesRunningRunWithoutKillingAnything() throws Exception {
        DiagnosticRun run = startManual(null);
        String recordingId = (String) run.getResult().get("recordingId");
        assertNotNull(recordingId);
        assertEquals(recordingId, recordingService.getRecordingSnapshot().getRecordingId());

        // Legacy stop through the shared RecordingService.
        recordingService.recordingStartStop(new StartRecordingRequestData("stop", "device-1", 0, 0));
        DiagnosticRun reconciled = runService.getRun(run.getId());
        assertEquals(DiagnosticRunState.COMPLETED, reconciled.getState());
        assertEquals("stopped", reconciled.getResult().get("state"));
        assertEquals(Boolean.FALSE, reconciled.getResult().get("recordingActive"));
        assertEquals(Boolean.FALSE, reconciled.getResult().get("stopped"));
        assertEquals(Boolean.TRUE, reconciled.getResult().get("stoppedExternally"));
        assertEquals("external", reconciled.getResult().get("stopReason"));
        assertFalse(recordingService.getRecordingSnapshot().isActive());
        verify(scriptRunner, times(1)).runScript("recording_stop", "");
    }

    @Test
    void externalStopAndNewLegacyRecordingSupersedeOldRunWithoutKillingNewRecording() throws Exception {
        DiagnosticRun run = startManual(null);
        String oldRecordingId = (String) run.getResult().get("recordingId");
        recordingService.recordingStartStop(new StartRecordingRequestData("stop", "device-1", 0, 0));
        assertTrue(recordingService.recordingStartStop(
                new StartRecordingRequestData("start", "device-1", 10, 100)));
        RecordingService.RecordingSnapshot newer = recordingService.getRecordingSnapshot();
        assertTrue(newer.isActive());
        assertNotNull(newer.getRecordingId());
        assertFalse(oldRecordingId.equals(newer.getRecordingId()));

        DiagnosticRun superseded = runService.getRun(run.getId());
        assertEquals(DiagnosticRunState.COMPLETED, superseded.getState());
        assertEquals(Boolean.TRUE, superseded.getResult().get("stoppedExternally"));
        assertEquals(Boolean.TRUE, superseded.getResult().get("superseded"));
        assertEquals(Boolean.TRUE, superseded.getResult().get("otherRecordingActive"));
        assertEquals(Boolean.FALSE, superseded.getResult().get("stopped"));
        assertTrue(recordingService.getRecordingSnapshot().isActive());
        assertEquals(newer.getRecordingId(), recordingService.getRecordingSnapshot().getRecordingId());
        verify(scriptRunner, times(1)).runScript("recording_stop", "");
        verify(scriptRunner, times(2)).runScript("recording_start", HARDWARE_ADDRESS);
    }

    @Test
    void oldRunCancelDoesNotStopNewerRecording() throws Exception {
        DiagnosticRun run = startManual(null);
        recordingService.recordingStartStop(new StartRecordingRequestData("stop", "device-1", 0, 0));
        assertTrue(recordingService.recordingStartStop(
                new StartRecordingRequestData("start", "device-1", 10, 100)));
        String newerId = recordingService.getRecordingSnapshot().getRecordingId();

        DiagnosticRun cancelled = runService.cancelRun(run.getId(), DiagnosticActor.adminconsole());
        assertEquals(DiagnosticRunState.CANCELLED, cancelled.getState());
        assertEquals(Boolean.FALSE, cancelled.getResult().get("stopped"));
        assertEquals(Boolean.TRUE, cancelled.getResult().get("stopSkipped"));
        assertEquals("ownership_mismatch", cancelled.getResult().get("stopSkippedReason"));
        assertEquals(Boolean.TRUE, cancelled.getResult().get("otherRecordingActive"));
        assertEquals(Boolean.TRUE, cancelled.getResult().get("aborted"));
        assertTrue(recordingService.getRecordingSnapshot().isActive());
        assertEquals(newerId, recordingService.getRecordingSnapshot().getRecordingId());
        verify(scriptRunner, times(1)).runScript("recording_stop", "");
    }

    @Test
    void oldRunExpiryDoesNotStopNewerRecording() throws Exception {
        DiagnosticRun run = startManual(Map.of("durationSeconds", 5));
        recordingService.recordingStartStop(new StartRecordingRequestData("stop", "device-1", 0, 0));
        assertTrue(recordingService.recordingStartStop(
                new StartRecordingRequestData("start", "device-1", 10, 100)));
        String newerId = recordingService.getRecordingSnapshot().getRecordingId();
        clock.advanceSeconds(6);

        DiagnosticRun expired = runService.getRun(run.getId());
        assertEquals(DiagnosticRunState.EXPIRED, expired.getState());
        assertEquals(Boolean.TRUE, expired.getResult().get("expired"));
        assertEquals(Boolean.FALSE, expired.getResult().get("stopped"));
        assertEquals(Boolean.TRUE, expired.getResult().get("stopSkipped"));
        assertEquals("ownership_mismatch", expired.getResult().get("stopSkippedReason"));
        assertEquals(Boolean.TRUE, expired.getResult().get("otherRecordingActive"));
        assertTrue(recordingService.getRecordingSnapshot().isActive());
        assertEquals(newerId, recordingService.getRecordingSnapshot().getRecordingId());
        verify(scriptRunner, times(1)).runScript("recording_stop", "");
    }

    @Test
    void ownedCancelStopsOnlyOwnedRecording() throws Exception {
        DiagnosticRun run = startManual(null);
        assertTrue(recordingService.getRecordingSnapshot().isActive());
        DiagnosticRun cancelled = runService.cancelRun(run.getId(), DiagnosticActor.adminconsole());
        assertEquals(DiagnosticRunState.CANCELLED, cancelled.getState());
        assertEquals(Boolean.TRUE, cancelled.getResult().get("stopped"));
        assertEquals(Boolean.TRUE, cancelled.getResult().get("stopAttempted"));
        assertEquals("cancel", cancelled.getResult().get("stopReason"));
        assertFalse(recordingService.getRecordingSnapshot().isActive());
        verify(scriptRunner, times(1)).runScript("recording_stop", "");
        verify(scriptRunner, never()).runScript("recording_start", "other");
    }

    private DiagnosticRun startManual(Map<String, Object> extraParams) {
        Map<String, Object> params = extraParams == null ? Map.of() : extraParams;
        return runService.startRun(new DiagnosticRunRequest("MANUAL_RECORDING", "device-1",
                params, null), DiagnosticActor.adminconsole());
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
