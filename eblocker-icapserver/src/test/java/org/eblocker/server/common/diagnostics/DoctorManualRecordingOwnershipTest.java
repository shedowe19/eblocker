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

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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
    private DataSource dataSource;
    private AppModuleService appModuleService;
    private TextLineProvider lineProvider;
    private Path recordingFile;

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
        clock = new MutableClock(Instant.parse("2030-01-01T10:00:00Z"));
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

        dataSource = mock(DataSource.class);
        when(dataSource.getDevice("device-1")).thenReturn(device);
        scriptRunner = mock(ScriptRunner.class);
        when(scriptRunner.runScript(eq("recording_start"), eq(HARDWARE_ADDRESS), anyString(), anyString())).thenReturn(0);
        when(scriptRunner.runScript(eq("recording_stop"), eq(""))).thenReturn(0);
        when(scriptRunner.runScript(eq("recording_status"))).thenReturn(0);
        appModuleService = mock(AppModuleService.class);
        doAnswer(invocation -> null).when(appModuleService)
                .storeAndActivateEnabledState(anyInt(), anyBoolean());
        lineProvider = mock(TextLineProvider.class);
        recordingFile = tempDir.resolve("recording.pcap");
        recordingService = new RecordingService(100, 100,
                recordingFile.toString(),
                tempDir.resolve("handshakes").toString(),
                tempDir.resolve("data").toString(),
                dataSource, scriptRunner, appModuleService, lineProvider, clock);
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
        verify(scriptRunner, times(1)).runScript("recording_start", HARDWARE_ADDRESS, "600", "100");
        verify(scriptRunner, times(1)).runScript("recording_start", HARDWARE_ADDRESS, "10", "100");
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

    @Test
    void restartOrphanRecordingIsStoppedDuringInterruptRecovery() throws Exception {
        DiagnosticRun run = startManual(null);
        String oldRecordingId = (String) run.getResult().get("recordingId");
        assertNotNull(oldRecordingId);

        // Fresh RecordingService instance simulates icapserver restart: its
        // in-memory state is empty, while the detached recording process may
        // still be running (/var/run/recording.pid).
        ScriptRunner freshScriptRunner = mock(ScriptRunner.class);
        when(freshScriptRunner.runScript(eq("recording_status"))).thenReturn(0);
        when(freshScriptRunner.runScript(eq("recording_stop"), eq(""))).thenReturn(0);
        RecordingService freshRecordingService = new RecordingService(100, 100,
                recordingFile.toString(),
                tempDir.resolve("handshakes").toString(),
                tempDir.resolve("data").toString(),
                dataSource, freshScriptRunner, appModuleService, lineProvider, clock);
        assertFalse(freshRecordingService.getRecordingSnapshot().isActive());
        runService.registerRunner(DiagnosticToolRegistry.MANUAL_RECORDING,
                new DoctorManualRecordingToolRunner(freshRecordingService, clock, 100));

        runService.recoverInterruptedRuns();

        DiagnosticRun interrupted = runService.getRun(run.getId());
        assertEquals(DiagnosticRunState.INTERRUPTED, interrupted.getState());
        assertEquals(oldRecordingId, interrupted.getResult().get("recordingId"));
        assertEquals("interrupt", interrupted.getResult().get("stopReason"));
        assertEquals(Boolean.TRUE, interrupted.getResult().get("interrupted"));
        assertEquals(Boolean.TRUE, interrupted.getResult().get("stopped"));
        assertEquals(Boolean.TRUE, interrupted.getResult().get("stopAttempted"));
        assertEquals(Boolean.TRUE, interrupted.getResult().get("orphanCleanup"));
        verify(freshScriptRunner, times(1)).runScript("recording_status");
        verify(freshScriptRunner, times(1)).runScript("recording_stop", "");
        assertFalse(freshRecordingService.getRecordingSnapshot().isActive());
    }

    @Test
    void sizeLimitStopsDoctorRunWithoutLegacyStatusPolling() throws Exception {
        DiagnosticRun run = startManual(Map.of("durationSeconds", 600, "sizeLimit", 1));
        assertEquals(DiagnosticRunState.RUNNING, run.getState());
        assertTrue(recordingService.getRecordingSnapshot().isActive());

        Files.write(recordingFile, new byte[1024 * 1024]);
        DiagnosticRun completed = runService.getRun(run.getId());

        assertEquals(DiagnosticRunState.COMPLETED, completed.getState());
        assertEquals("stopped", completed.getResult().get("state"));
        assertEquals(Boolean.FALSE, completed.getResult().get("recordingActive"));
        assertEquals(Boolean.TRUE, completed.getResult().get("stopped"));
        assertEquals(Boolean.TRUE, completed.getResult().get("stopAttempted"));
        assertEquals("limit", completed.getResult().get("stopReason"));
        assertEquals(Boolean.TRUE, completed.getResult().get("limitReached"));
        assertEquals("size", completed.getResult().get("limitReason"));
        assertFalse(recordingService.getRecordingSnapshot().isActive());
        verify(scriptRunner, times(1)).runScript("recording_stop", "");
        verify(scriptRunner, never()).runScript("recording_status");
    }

    @Test
    void timeLimitIsEnforcedWithoutLegacyStatusPolling() throws Exception {
        RecordingService.RecordingSnapshot started = recordingService.startRecording(
                new StartRecordingRequestData("start", "device-1", 5, 100));
        assertNotNull(started);
        assertTrue(started.isActive());
        assertNotNull(started.getRecordingId());
        clock.advanceSeconds(6);

        assertEquals("time", recordingService.enforceRecordingLimit());
        assertFalse(recordingService.getRecordingSnapshot().isActive());
        verify(scriptRunner, times(1)).runScript("recording_stop", "");
        verify(scriptRunner, never()).runScript("recording_status");

        DiagnosticRun run = startManual(Map.of("durationSeconds", 5));
        clock.advanceSeconds(6);
        DiagnosticRun expired = runService.getRun(run.getId());
        assertEquals(DiagnosticRunState.EXPIRED, expired.getState());
        assertEquals("expire", expired.getResult().get("stopReason"));
        assertEquals(Boolean.TRUE, expired.getResult().get("stopped"));
        assertEquals(Boolean.TRUE, expired.getResult().get("expired"));
        assertFalse(recordingService.getRecordingSnapshot().isActive());
        verify(scriptRunner, times(2)).runScript("recording_stop", "");
    }

    @Test
    void concurrentStopRecordingIfMatchesStopsOnlyOnce() throws Exception {
        RecordingService.RecordingSnapshot snapshot = recordingService.startRecording(
                new StartRecordingRequestData("start", "device-1", 600, 100));
        assertNotNull(snapshot);
        String recordingId = snapshot.getRecordingId();
        assertNotNull(recordingId);
        assertNull(recordingService.startRecording(new StartRecordingRequestData("start", "device-1", 600, 100)));

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<Boolean> task = () -> {
                ready.countDown();
                assertTrue(go.await(5, TimeUnit.SECONDS));
                return recordingService.stopRecordingIfMatches(recordingId);
            };
            Future<Boolean> first = executor.submit(task);
            Future<Boolean> second = executor.submit(task);
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            go.countDown();
            List<Boolean> results = new ArrayList<>();
            results.add(first.get(5, TimeUnit.SECONDS));
            results.add(second.get(5, TimeUnit.SECONDS));
            assertEquals(1, results.stream().filter(Boolean::booleanValue).count());
            assertEquals(1, results.stream().filter(value -> !value).count());
            assertFalse(recordingService.getRecordingSnapshot().isActive());
            verify(scriptRunner, times(1)).runScript("recording_stop", "");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void startRecordingReturnsBoundIdentityAtomically() {
        RecordingService.RecordingSnapshot snapshot = recordingService.startRecording(
                new StartRecordingRequestData("start", "device-1", 300, 200));
        assertNotNull(snapshot);
        assertTrue(snapshot.isActive());
        assertNotNull(snapshot.getRecordingId());
        assertEquals("device-1", snapshot.getTargetId());
        assertEquals(300, snapshot.getTimeLimitSeconds());
        assertEquals(200, snapshot.getSizeLimitMb());
        assertEquals(snapshot.getRecordingId(), recordingService.getRecordingSnapshot().getRecordingId());
        assertNull(recordingService.startRecording(new StartRecordingRequestData("start", "device-1", 300, 200)));
        assertTrue(recordingService.stopRecordingIfMatches(snapshot.getRecordingId()));
        assertFalse(recordingService.getRecordingSnapshot().isActive());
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
