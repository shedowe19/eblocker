package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.eblocker.server.common.TestRedisServer;
import org.eblocker.server.common.analysis.AnalysisWindow;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.DiagnosticsReportService;
import org.eblocker.server.http.service.diagnostics.DiagnosticsJobState;
import org.eblocker.server.http.service.diagnostics.DiagnosticsProfile;
import org.eblocker.server.http.service.diagnostics.DiagnosticsReportStatus;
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
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DoctorReportToolRunnerTest {

    private static final Set<String> DEVICES = Set.of("device-1");
    private static TestRedisServer redisServer;
    private static JedisPool pool;

    private MutableClock clock;
    private DiagnosticRunStore store;
    private DiagnosticAuditStore auditStore;
    private DiagnosticRunService runService;
    private DiagnosticsReportService reportService;
    private AtomicReference<DiagnosticsReportStatus> status;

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
        DiagnosticToolRegistry registry = new DiagnosticToolRegistry();
        AnalysisWindow analysisWindow = new AnalysisWindow(clock, () -> ZoneId.of("Europe/Berlin"),
                now -> now.minus(Duration.ofDays(7)),
                () -> clock.instant().minus(Duration.ofDays(3)),
                DEVICES::contains);
        runService = new DiagnosticRunService(registry, store, analysisWindow,
                deviceService, modeService, new DiagnosticRunAuditLog(), auditStore, null, clock,
                3600L, 2, 30L, 20, 120L, mock(java.util.concurrent.ScheduledExecutorService.class));
        reportService = mock(DiagnosticsReportService.class);
        status = new AtomicReference<>(new DiagnosticsReportStatus(null, null,
                DiagnosticsJobState.NOT_STARTED, null));
        when(reportService.getStatus()).thenAnswer(invocation -> status.get());
        try {
            when(reportService.startGeneration(any(DiagnosticsProfile.class))).thenAnswer(invocation ->
                    new DiagnosticsReportStatus("job-" + (1 + Math.abs(System.nanoTime() % 10000)),
                            invocation.getArgument(0), DiagnosticsJobState.RUNNING, null));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        runService.registerRunner(DiagnosticToolRegistry.DIAGNOSTICS_REPORT,
                new DoctorReportToolRunner(runService, reportService));
    }

    @AfterEach
    void tearDown() {
        try (Jedis jedis = pool.getResource()) {
            jedis.flushAll();
        }
    }

    @Test
    void startCreatesRunningRunWithJobStatusAndDownloadLinkAfterFinish() throws Exception {
        when(reportService.startGeneration(any(DiagnosticsProfile.class)))
                .thenReturn(new DiagnosticsReportStatus("job-1", DiagnosticsProfile.SHORT,
                        DiagnosticsJobState.RUNNING, null));
        DiagnosticRun started = runService.startRun(new DiagnosticRunRequest("DIAGNOSTICS_REPORT", null,
                Map.of("profile", "short"), null), DiagnosticActor.adminconsole());
        assertEquals(DiagnosticRunState.RUNNING, started.getState());
        assertEquals("job-1", started.getResult().get("jobId"));
        assertEquals("SHORT", started.getResult().get("profile"));
        assertEquals("RUNNING", started.getResult().get("state"));
        assertEquals(Boolean.TRUE, started.getResultAvailable());
        assertEquals("/api/adminconsole/diagnostics/report", started.getResultLinks().get("status"));
        assertEquals("/api/adminconsole/diagnostics/preview", started.getResultLinks().get("preview"));
        assertEquals(null, started.getResultLinks().get("download"));
        verify(reportService).startGeneration(DiagnosticsProfile.SHORT);

        status.set(new DiagnosticsReportStatus("job-1", DiagnosticsProfile.SHORT,
                DiagnosticsJobState.FINISHED, null));
        DiagnosticRun finished = runService.getRun(started.getId());
        assertEquals(DiagnosticRunState.COMPLETED, finished.getState());
        assertEquals("FINISHED", finished.getResult().get("state"));
        assertEquals(Boolean.TRUE, finished.getResult().get("downloadAvailable"));
        assertEquals("/api/adminconsole/diagnostics/download?jobId=job-1",
                finished.getResultLinks().get("download"));
        assertEquals(DoctorReportToolRunner.STATUS_PATH, finished.getResultLinks().get("status"));
        assertTrue(auditStore.list(20).stream().anyMatch(e -> "END".equals(e.getAction())));
        verify(reportService, never()).cancelIfJob(anyString());
    }

    @Test
    void failedAndLostReportJobsMapToFailedRun() throws Exception {
        when(reportService.startGeneration(any(DiagnosticsProfile.class)))
                .thenReturn(new DiagnosticsReportStatus("job-1", DiagnosticsProfile.SHORT,
                        DiagnosticsJobState.RUNNING, null));
        DiagnosticRun run = runService.startRun(new DiagnosticRunRequest("DIAGNOSTICS_REPORT", null,
                Map.of("profile", "SHORT"), null), DiagnosticActor.adminconsole());
        status.set(new DiagnosticsReportStatus("job-1", DiagnosticsProfile.SHORT,
                DiagnosticsJobState.FAILED, "generation_failed"));
        DiagnosticRun failed = runService.getRun(run.getId());
        assertEquals(DiagnosticRunState.FAILED, failed.getState());
        assertEquals(DiagnosticRunService.ERROR_FAILED, failed.getError());
        assertEquals("FAILED", failed.getResult().get("state"));
        assertEquals("generation_failed", failed.getResult().get("reportError"));

        when(reportService.startGeneration(any(DiagnosticsProfile.class)))
                .thenReturn(new DiagnosticsReportStatus("job-2", DiagnosticsProfile.SHORT,
                        DiagnosticsJobState.RUNNING, null));
        status.set(new DiagnosticsReportStatus(null, null, DiagnosticsJobState.NOT_STARTED, null));
        DiagnosticRun second = runService.startRun(new DiagnosticRunRequest("DIAGNOSTICS_REPORT", null,
                null, null), DiagnosticActor.adminconsole());
        status.set(new DiagnosticsReportStatus("other-job", DiagnosticsProfile.SHORT,
                DiagnosticsJobState.RUNNING, null));
        DiagnosticRun lost = runService.getRun(second.getId());
        assertEquals(DiagnosticRunState.FAILED, lost.getState());
        assertEquals("UNAVAILABLE", lost.getResult().get("state"));
    }

    @Test
    void cancelEndAndExpiryCancelOnlyTheMatchingReportJob() throws Exception {
        when(reportService.startGeneration(any(DiagnosticsProfile.class)))
                .thenReturn(new DiagnosticsReportStatus("job-cancel", DiagnosticsProfile.SHORT,
                        DiagnosticsJobState.RUNNING, null));
        DiagnosticRun run = runService.startRun(new DiagnosticRunRequest("DIAGNOSTICS_REPORT", null, null, null),
                DiagnosticActor.adminconsole());
        status.set(new DiagnosticsReportStatus("job-cancel", DiagnosticsProfile.SHORT,
                DiagnosticsJobState.RUNNING, null));
        DiagnosticRun cancelled = runService.cancelRun(run.getId(), DiagnosticActor.adminconsole());
        assertEquals(DiagnosticRunState.CANCELLED, cancelled.getState());
        assertEquals("CANCELLED", cancelled.getResult().get("state"));
        assertEquals(Boolean.TRUE, cancelled.getResult().get("aborted"));
        assertEquals(Boolean.TRUE, cancelled.getResult().get("incomplete"));
        verify(reportService).cancelIfJob("job-cancel");

        when(reportService.startGeneration(any(DiagnosticsProfile.class)))
                .thenReturn(new DiagnosticsReportStatus("job-end", DiagnosticsProfile.SHORT,
                        DiagnosticsJobState.RUNNING, null));
        status.set(new DiagnosticsReportStatus(null, null, DiagnosticsJobState.NOT_STARTED, null));
        DiagnosticRun endRun = runService.startRun(new DiagnosticRunRequest("DIAGNOSTICS_REPORT", null, null, null),
                DiagnosticActor.adminconsole());
        status.set(new DiagnosticsReportStatus("job-end", DiagnosticsProfile.SHORT,
                DiagnosticsJobState.RUNNING, null));
        DiagnosticRun ended = runService.endRun(endRun.getId(), DiagnosticActor.adminconsole());
        assertEquals(DiagnosticRunState.COMPLETED, ended.getState());
        assertEquals("CANCELLED", ended.getResult().get("state"));
        assertEquals(Boolean.TRUE, ended.getResult().get("aborted"));
        verify(reportService).cancelIfJob("job-end");

        when(reportService.startGeneration(any(DiagnosticsProfile.class)))
                .thenReturn(new DiagnosticsReportStatus("job-expire", DiagnosticsProfile.SHORT,
                        DiagnosticsJobState.RUNNING, null));
        status.set(new DiagnosticsReportStatus(null, null, DiagnosticsJobState.NOT_STARTED, null));
        DiagnosticRun expiring = runService.startRun(new DiagnosticRunRequest("DIAGNOSTICS_REPORT", null,
                Map.of("durationSeconds", 5), null), DiagnosticActor.adminconsole());
        status.set(new DiagnosticsReportStatus("job-expire", DiagnosticsProfile.SHORT,
                DiagnosticsJobState.RUNNING, null));
        clock.advanceSeconds(6);
        DiagnosticRun expired = runService.getRun(expiring.getId());
        assertEquals(DiagnosticRunState.EXPIRED, expired.getState());
        assertEquals("EXPIRED", expired.getResult().get("state"));
        assertEquals(Boolean.TRUE, expired.getResult().get("aborted"));
        verify(reportService).cancelIfJob("job-expire");
    }

    @Test
    void runningReportConflictMapsToConflictWithoutLeavingRun() throws Exception {
        status.set(new DiagnosticsReportStatus("legacy-job", DiagnosticsProfile.SHORT,
                DiagnosticsJobState.RUNNING, null));
        DiagnosticRunConflictException conflict = assertThrows(DiagnosticRunConflictException.class,
                () -> runService.startRun(new DiagnosticRunRequest("DIAGNOSTICS_REPORT", null, null, null),
                        DiagnosticActor.adminconsole()));
        assertEquals(DiagnosticRunService.ERROR_CONFLICT_REPORT, conflict.getMessage());
        assertEquals("diagnosticsReport", conflict.getReason());
        assertTrue(store.findAll().isEmpty());
        verify(reportService, never()).startGeneration(any(DiagnosticsProfile.class));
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
