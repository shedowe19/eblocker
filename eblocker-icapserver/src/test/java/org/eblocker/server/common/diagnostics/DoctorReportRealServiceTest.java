package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.eblocker.server.common.TestRedisServer;
import org.eblocker.server.common.analysis.AnalysisWindow;
import org.eblocker.server.common.blocker.ExternalDefinition;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.system.unix.ScriptRunnerUnix;
import org.eblocker.server.http.security.AppContext;
import org.eblocker.server.http.security.JsonWebToken;
import org.eblocker.server.http.security.JsonWebTokenHandler;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.DiagnosticsReportService;
import org.eblocker.server.http.service.EventService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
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
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Exercises the REAL DiagnosticsReportService + REAL ScriptRunnerUnix path
 * (no report-service mock) with a null client address as used by Doctor tool
 * runs. This caught the production null-argv NPE before the fix.
 */
class DoctorReportRealServiceTest {

    private static final Set<String> DEVICES = Set.of("device-1");
    private static TestRedisServer redisServer;
    private static JedisPool pool;

    @TempDir
    Path tempDir;

    private MutableClock clock;
    private DiagnosticRunService runService;
    private DiagnosticsReportService reportService;
    private ScheduledExecutorService reportExecutor;
    private ExecutorService loggerExecutor;
    private Path argLog;
    private Path wrapper;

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
        clock = new MutableClock(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS));
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        DiagnosticRunStore store = new DiagnosticRunStore(pool, mapper);
        DiagnosticAuditStore auditStore = new DiagnosticAuditStore(pool, mapper, clock, 200, 86400L);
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
                3600L, 2, 30L, 20, 120L, mock(ScheduledExecutorService.class));

        Path tmpDir = Files.createDirectories(tempDir.resolve("tmp"));
        Path systemLog = tempDir.resolve("system.log");
        Files.writeString(systemLog, "2027-01-01 INFO test\n", StandardCharsets.UTF_8);
        argLog = tempDir.resolve("args.log");
        wrapper = tempDir.resolve("fake-wrapper");
        String wrapperContent = "#!/bin/bash\n"
                + "set -u\n"
                + "script=\"$1\"; shift\n"
                + "outdir=\"$1\"; token=\"$2\"; client=\"$3\"\n"
                + "printf '%s|%s|%s|%s\\n' \"$script\" \"$outdir\" \"$token\" \"$client\" > '"
                + argLog.toString().replace("'", "'\\''") + "'\n"
                + "echo \"Created by: $client\" > \"$outdir/eblocker-status.log\"\n"
                + "exit 0\n";
        Files.writeString(wrapper, wrapperContent, StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(wrapper, PosixFilePermissions.fromString("rwx------"));
        loggerExecutor = Executors.newFixedThreadPool(2, r -> {
            Thread thread = new Thread(r, "report-script-logger-test");
            thread.setDaemon(true);
            return thread;
        });
        reportExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "report-job-test");
            thread.setDaemon(true);
            return thread;
        });
        ScriptRunnerUnix scriptRunner = new ScriptRunnerUnix(wrapper.toString(), "/bin/true", loggerExecutor);
        JsonWebTokenHandler tokenHandler = mock(JsonWebTokenHandler.class);
        when(tokenHandler.generateSystemToken()).thenReturn(
                new JsonWebToken("TESTTOKEN", AppContext.ADMINCONSOLE, 0L, false));
        EventService eventService = mock(EventService.class);
        when(eventService.getEvents()).thenReturn(List.of());
        DataSource dataSource = mock(DataSource.class);
        when(dataSource.getAll(ExternalDefinition.class)).thenReturn(List.of());
        reportService = new DiagnosticsReportService("eblocker-diagnostics-report.zip",
                "diagnostics-report", reportExecutor, scriptRunner, tokenHandler,
                tmpDir.toString(), systemLog.toString(), eventService, dataSource);
        runService.registerRunner(DiagnosticToolRegistry.DIAGNOSTICS_REPORT,
                new DoctorReportToolRunner(runService, reportService));
    }

    @AfterEach
    void tearDown() {
        if (reportExecutor != null) {
            reportExecutor.shutdownNow();
        }
        if (loggerExecutor != null) {
            loggerExecutor.shutdownNow();
        }
        try (Jedis jedis = pool.getResource()) {
            jedis.flushAll();
        }
    }

    @Test
    void doctorReportRunCompletesAgainstRealReportServiceWithNullClientAddress() throws Exception {
        DiagnosticRun run = runService.startRun(new DiagnosticRunRequest("DIAGNOSTICS_REPORT", null,
                Map.of("profile", "SHORT"), null), DiagnosticActor.adminconsole());
        DiagnosticRun finished = awaitTerminal(run.getId());

        assertEquals(DiagnosticRunState.COMPLETED, finished.getState(), String.valueOf(finished.getResult()));
        assertEquals("FINISHED", finished.getResult().get("state"));
        assertEquals(Boolean.TRUE, finished.getResult().get("downloadAvailable"));
        String jobId = (String) finished.getResult().get("jobId");
        assertNotNull(jobId);
        assertTrue(finished.getResultLinks().get("download").endsWith("?jobId=" + jobId));
        assertEquals(jobId, reportService.getStatus().getJobId());
        assertEquals("FINISHED", reportService.getStatus().getState().name());
        assertNotNull(reportService.getPreview());

        assertTrue(Files.exists(argLog));
        List<String> args = Files.readAllLines(argLog, StandardCharsets.UTF_8);
        assertEquals(1, args.size());
        String[] parts = args.get(0).split("\\|", -1);
        assertEquals("diagnostics-report", parts[0]);
        assertEquals("TESTTOKEN", parts[2]);
        assertEquals(4, parts.length);
        assertEquals("", parts[3], "null client address must be passed as an explicit empty argv element");
    }

    private DiagnosticRun awaitTerminal(String runId) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            DiagnosticRun run = runService.getRun(runId);
            if (run.getState().isTerminal()) {
                return run;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("report run did not finish");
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
