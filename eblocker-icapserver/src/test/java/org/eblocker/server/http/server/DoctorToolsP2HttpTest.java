package org.eblocker.server.http.server;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.netty.handler.codec.http.HttpMethod;
import org.eblocker.server.common.TestRedisServer;
import org.eblocker.server.common.analysis.AnalysisWindow;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.DoctorDiagnosisResult;
import org.eblocker.server.common.data.DoctorDiagnosisResult.Audience;
import org.eblocker.server.common.data.DoctorDiagnosisResult.Severity;
import org.eblocker.server.common.data.DoctorDiagnosisResult.Tag;
import org.eblocker.server.common.developer.DeveloperDnsQueryService;
import org.eblocker.server.common.developer.DeveloperPrivilegedService;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.recorder.DomainRequestRecorder;
import org.eblocker.server.common.squid.SquidWarningService;
import org.eblocker.server.common.status.StartupStatusReporter;
import org.eblocker.server.common.util.StartRecordingRequestData;
import org.eblocker.server.http.controller.*;
import org.eblocker.server.http.controller.boot.DiagnosticsReportController;
import org.eblocker.server.http.controller.boot.SystemStatusController;
import org.eblocker.server.http.controller.impl.DiagnosticToolsControllerImpl;
import org.eblocker.server.http.security.AppContext;
import org.eblocker.server.http.security.DashboardAuthorizationProcessor;
import org.eblocker.server.http.security.JsonWebTokenHandler;
import org.eblocker.server.http.security.SecurityProcessor;
import org.eblocker.server.http.security.TokenInfo;
import org.eblocker.server.http.security.TokenRevocationService;
import org.eblocker.server.http.service.DeveloperConsoleService;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.DiagnosticsReportService;
import org.eblocker.server.http.service.DoctorService;
import org.eblocker.server.http.service.RecordingService;
import org.eblocker.server.http.service.diagnostics.DiagnosticsJobState;
import org.eblocker.server.http.service.diagnostics.DiagnosticsProfile;
import org.eblocker.server.http.service.diagnostics.DiagnosticsReportStatus;
import org.eblocker.server.http.web.RouteMapping;
import org.eblocker.server.http.web.WebServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DoctorToolsP2HttpTest {

    private static final String BASE = "/api/adminconsole/diagnostic-tools";
    private static final String TOKEN = "admin-token";
    private static final Set<String> DEVICES = Set.of("device-1", "device-2");
    private static final ObjectMapper JSON = new ObjectMapper().registerModule(new JavaTimeModule());

    private static TestRedisServer redisServer;
    private static JedisPool pool;

    private MutableClock clock;
    private AtomicBoolean developerModeActive;
    private DeviceService deviceService;
    private DeveloperPrivilegedService privilegedService;
    private DeveloperDnsQueryService dnsQueryService;
    private DoctorService doctorService;
    private DiagnosticsReportService reportService;
    private RecordingService recordingService;
    private SquidWarningService squidWarningService;
    private Device device;
    private AtomicReference<DiagnosticsReportStatus> reportStatus;
    private AtomicInteger jobCounter;
    private ExecutorService toolExecutor;
    private EblockerHttpsServer server;
    private WebServer.BoundConnector connector;
    private int port;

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
        developerModeActive = new AtomicBoolean(true);
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        // Build real run service and runners.
        org.eblocker.server.common.diagnostics.DiagnosticRunStore store =
                new org.eblocker.server.common.diagnostics.DiagnosticRunStore(pool, mapper);
        org.eblocker.server.common.diagnostics.DiagnosticAuditStore auditStore =
                new org.eblocker.server.common.diagnostics.DiagnosticAuditStore(pool, mapper, clock, 200, 86400L);
        device = new Device();
        device.setDomainRecordingEnabled(false);
        deviceService = mock(DeviceService.class);
        when(deviceService.getDeviceById(anyString())).thenAnswer(invocation ->
                DEVICES.contains(invocation.getArgument(0)) ? device : null);
        DeveloperModeService modeService = mock(DeveloperModeService.class);
        when(modeService.isActive()).thenAnswer(invocation -> developerModeActive.get());
        doAnswer(invocation -> null).when(modeService).addTeardownListener(any(Runnable.class));
        org.eblocker.server.common.diagnostics.DiagnosticToolRegistry registry =
                new org.eblocker.server.common.diagnostics.DiagnosticToolRegistry();
        AnalysisWindow analysisWindow = new AnalysisWindow(clock, () -> ZoneId.of("Europe/Berlin"),
                now -> now.minus(Duration.ofDays(7)),
                () -> clock.instant().minus(Duration.ofDays(3)),
                DEVICES::contains);
        org.eblocker.server.common.diagnostics.DiagnosticRunService runService =
                new org.eblocker.server.common.diagnostics.DiagnosticRunService(registry, store, analysisWindow,
                        deviceService, modeService,
                        new org.eblocker.server.common.diagnostics.DiagnosticRunAuditLog(), auditStore, null, clock,
                        3600L, 2, 30L, 20, 120L, mock(java.util.concurrent.ScheduledExecutorService.class));
        privilegedService = mock(DeveloperPrivilegedService.class);
        when(privilegedService.runDiagControlled(eq("ping"), eq("example.com"), anyLong(), any()))
                .thenReturn(new DeveloperPrivilegedService.DiagResult("PING example.com 192.0.2.1\n", 0, false, false));
        when(privilegedService.runDiagControlled(eq("traceroute"), eq("example.com"), anyLong(), any()))
                .thenReturn(new DeveloperPrivilegedService.DiagResult(" 1  192.0.2.1\n", 0, false, false));
        dnsQueryService = mock(DeveloperDnsQueryService.class);
        when(dnsQueryService.query("example.com", "A"))
                .thenReturn("example.com. 300 IN A 192.0.2.1\n");
        doctorService = mock(DoctorService.class);
        when(doctorService.runDiagnosis()).thenReturn(List.of(
                new DoctorDiagnosisResult(Severity.GOOD, Audience.EVERYONE, Tag.ALL_DNS_SERVERS_GOOD, "ok")));
        reportService = mock(DiagnosticsReportService.class);
        reportStatus = new AtomicReference<>(new DiagnosticsReportStatus(null, null,
                DiagnosticsJobState.NOT_STARTED, null));
        jobCounter = new AtomicInteger();
        when(reportService.getStatus()).thenAnswer(invocation -> reportStatus.get());
        try {
            when(reportService.startGeneration(any(DiagnosticsProfile.class))).thenAnswer(invocation -> {
                String jobId = "job-" + jobCounter.incrementAndGet();
                DiagnosticsReportStatus status = new DiagnosticsReportStatus(jobId, invocation.getArgument(0),
                        DiagnosticsJobState.RUNNING, null);
                reportStatus.set(status);
                return status;
            });
            when(reportService.cancelIfJob(anyString())).thenAnswer(invocation -> {
                DiagnosticsReportStatus current = reportStatus.get();
                if (current != null && invocation.getArgument(0).equals(current.getJobId())) {
                    reportStatus.set(new DiagnosticsReportStatus(current.getJobId(), current.getProfile(),
                            DiagnosticsJobState.CANCELLED, null));
                    return true;
                }
                return false;
            });
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        recordingService = mock(RecordingService.class);
        when(recordingService.recordingStartStop(any())).thenReturn(true);
        when(recordingService.getRecordingStatus()).thenReturn(false);
        when(recordingService.startRecording(any())).thenAnswer(invocation -> {
            StartRecordingRequestData request = invocation.getArgument(0);
            return new RecordingService.RecordingSnapshot(true, "rec-http", request.getTargetID(),
                    clock.instant(), request.getTimeLimit(), request.getSizeLimit());
        });
        squidWarningService = mock(SquidWarningService.class);
        when(squidWarningService.isEnabled()).thenReturn(true);
        DomainRequestRecorder recorder = mock(DomainRequestRecorder.class);
        toolExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "doctor-tools-http-test");
            thread.setDaemon(true);
            return thread;
        });
        org.eblocker.server.common.diagnostics.DoctorToolRunnerRegistrar registrar =
                new org.eblocker.server.common.diagnostics.DoctorToolRunnerRegistrar(
                        runService, privilegedService, dnsQueryService, doctorService, reportService,
                        recordingService, deviceService, recorder, squidWarningService, clock, 100, toolExecutor);
        registrar.init();
        DiagnosticToolsController controller = new DiagnosticToolsControllerImpl(modeService, registry, runService);

        JsonWebTokenHandler tokenHandler = mock(JsonWebTokenHandler.class);
        when(tokenHandler.verifyToken(TOKEN)).thenReturn(
                new TokenInfo(AppContext.ADMINCONSOLE, Long.MAX_VALUE, Long.MAX_VALUE, true));
        SecurityProcessor securityProcessor = new SecurityProcessor(tokenHandler, new TokenRevocationService(null));
        server = new EblockerHttpsServer(
                0, 0, false, 1024 * 1024, securityProcessor,
                mock(DashboardAuthorizationProcessor.class),
                mock(StartupStatusReporter.class),
                mock(BaseURLs.class),
                mock(StaticFileController.class),
                mock(DiagnosticsReportController.class),
                mock(SystemStatusController.class),
                mock(SSLContextHandler.class),
                mock(AnonymousController.class),
                mock(AppWhitelistModuleController.class),
                mock(AuthenticationController.class),
                mock(ControlBarController.class),
                mock(SplashController.class),
                mock(DeviceController.class),
                mock(DeviceRegistrationController.class),
                mock(DeveloperController.class),
                mock(DeveloperConsoleController.class),
                mock(DeveloperConsoleService.class),
                mock(DnsController.class),
                mock(DomainWhiteListController.class),
                mock(EventController.class),
                mock(FactoryResetController.class),
                mock(FeatureToggleController.class),
                mock(FilterController.class),
                mock(MessageCenterController.class),
                mock(NetworkController.class),
                mock(OpenVpnController.class),
                mock(OpenVpnServerController.class),
                mock(PageContextController.class),
                mock(ParentalControlController.class),
                mock(ParentalControlFilterListsController.class),
                mock(RecordingController.class),
                mock(RedirectController.class),
                mock(ReminderController.class),
                mock(RestoreFromBackupController.class),
                mock(SSLController.class),
                mock(SettingsController.class),
                mock(SetupWizardController.class),
                mock(TimestampController.class),
                mock(TimezoneController.class),
                mock(TransactionRecorderController.class),
                mock(UpdateController.class),
                mock(UserAgentController.class),
                mock(UserController.class),
                mock(ProductMigrationController.class),
                mock(DashboardCardController.class),
                mock(CustomerInfoController.class),
                mock(FeatureController.class),
                mock(MobileConnectionCheckController.class),
                mock(MobileDnsCheckController.class),
                mock(TosController.class),
                mock(FilterStatisticsController.class),
                mock(ConfigurationBackupController.class),
                mock(CustomDomainFilterConfigController.class),
                mock(CentralDomainRuleController.class),
                mock(TasksController.class),
                mock(ConnectionCheckController.class),
                mock(BlockerController.class),
                mock(DomainRecorderController.class),
                mock(DoctorController.class),
                controller,
                mock(StatisticsController.class),
                mock(WireGuardServerController.class));
        connector = server.getWebServer().bindHttp(0);
        port = connector.getLocalPort();
        assertTrue(port > 0);
    }

    @AfterEach
    void tearDown() {
        if (connector != null) {
            connector.close();
        }
        if (server != null) {
            server.stop();
        }
        if (toolExecutor != null) {
            toolExecutor.shutdownNow();
        }
        try (Jedis jedis = pool.getResource()) {
            jedis.flushAll();
        }
    }

    @Test
    void toolsExposeCapabilitiesAvailabilityAndDeferredPlaceholders() throws Exception {
        HttpResult tools = send("GET", BASE + "/tools", null, TOKEN);
        assertEquals(200, tools.status, tools.body());
        JsonNode array = JSON.readTree(tools.body());
        JsonNode ping = findTool(array, "PING");
        assertTrue(ping.get("abortSupported").asBoolean());
        assertTrue(ping.get("cancelSupported").asBoolean());
        assertTrue(ping.get("endSupported").asBoolean());
        assertFalse(ping.get("runsUntilDisabled").asBoolean());
        assertEquals("available", ping.get("availability").asText());
        assertFalse(findTool(array, "DNS_QUERY").get("abortSupported").asBoolean());
        assertTrue(findTool(array, "PF_DOMAIN_RECORDING").get("runsUntilDisabled").asBoolean());
        assertTrue(findTool(array, "SSL_ERROR_RECORDING").get("runsUntilDisabled").asBoolean());
        JsonNode tor = findTool(array, "TOR_PROBE");
        assertEquals("available", tor.get("availability").asText());
        assertTrue(tor.get("availabilityReason") == null || tor.get("availabilityReason").isNull());
        JsonNode analysis = findTool(array, "DEVICE_ANALYSIS");
        assertEquals("available", analysis.get("availability").asText());
        assertTrue(analysis.get("availabilityReason") == null || analysis.get("availabilityReason").isNull());
    }

    @Test
    void returnRouteIsPostOnlyBeforeStaticCatchAllAndRequiresAuth() throws Exception {
        RouteMapping mapping = server.getWebServer().buildRouteMapping();
        assertEquals(List.of(HttpMethod.POST),
                mapping.getAllowedMethods(BASE + "/runs/run-1/return"));
        assertNotNull(mapping.getNamedRoute("adminconsole.diagnosticTools.runs.return.route", HttpMethod.POST));
        HttpResult unauth = send("POST", BASE + "/runs/run-000000000000000000000000/return", null, null);
        assertEquals(401, unauth.status, unauth.body());
        assertTrue(unauth.body().contains("error.token.none"), unauth.body());
    }

    @Test
    void pingRunCompletesWithResultReturnAuditAndStrictErrors() throws Exception {
        String startBody = "{\"tool\":\"PING\",\"params\":{\"host\":\"example.com\"},"
                + "\"origin\":{\"view\":\"statistics:dns\","
                + "\"url\":\"/developer?tab=statistics&view=dns&preset=1h&returnTo=%2Fdeveloper%3Ftab%3Dstatistics\"}}";
        HttpResult start = send("POST", BASE + "/runs", startBody, TOKEN);
        assertEquals(200, start.status, start.body());
        JsonNode created = JSON.readTree(start.body());
        String runId = created.get("id").asText();
        assertEquals("RUNNING", created.get("state").asText());
        assertEquals("adminconsole.diagnostics.tools.ping.name", created.get("toolNameKey").asText());
        assertEquals("TOOL_OUTPUT", created.get("resultType").asText());
        assertTrue(created.get("abortSupported").asBoolean());
        assertEquals("statistics:dns", created.get("origin").get("view").asText());

        JsonNode finished = awaitTerminal(runId);
        assertEquals("COMPLETED", finished.get("state").asText());
        assertEquals("ping", finished.get("result").get("kind").asText());
        assertEquals("example.com", finished.get("result").get("host").asText());
        assertEquals("PING example.com 192.0.2.1\n", finished.get("result").get("output").asText());
        assertTrue(finished.get("result").get("abortSupported").asBoolean());
        assertTrue(finished.get("resultAvailable").asBoolean());
        assertTrue(finished.get("availability").asText().equals("available"));

        HttpResult returned = send("POST", BASE + "/runs/" + runId + "/return", null, TOKEN);
        assertEquals(200, returned.status, returned.body());
        assertEquals("/developer?tab=statistics&view=dns&preset=1h&returnTo=%2Fdeveloper%3Ftab%3Dstatistics",
                JSON.readTree(returned.body()).get("origin").get("url").asText());

        HttpResult audit = send("GET", BASE + "/audit?limit=20", null, TOKEN);
        assertEquals(200, audit.status, audit.body());
        JsonNode entries = JSON.readTree(audit.body()).get("entries");
        boolean sawStart = false;
        boolean sawEnd = false;
        boolean sawReturn = false;
        for (JsonNode entry : entries) {
            String action = entry.get("action").asText();
            sawStart |= "START".equals(action);
            sawEnd |= "END".equals(action);
            sawReturn |= "RETURN".equals(action);
        }
        assertTrue(sawStart && sawEnd && sawReturn, audit.body());
        assertFalse(audit.body().contains("example.com"), audit.body());
        assertFalse(audit.body().contains("PING example.com"), audit.body());
        assertFalse(audit.body().contains("/developer"), audit.body());
        assertFalse(audit.body().contains("preset"), audit.body());

        HttpResult oversizedReturn = send("POST", BASE + "/runs/" + runId + "/return",
                "{\"padding\":\"" + "a".repeat(70_000) + "\"}", TOKEN);
        assertEquals(413, oversizedReturn.status, oversizedReturn.body());
        assertTrue(oversizedReturn.body().contains("adminconsole.diagnostics.error.bodyTooLarge"),
                oversizedReturn.body());

        String[][] invalidStarts = {
                { "{\"tool\":\"PING\",\"params\":{\"host\":\"x; id\"}}", "adminconsole.diagnostics.error.invalidParams" },
                { "{\"tool\":\"PING\",\"params\":{\"host\":\"-f\"}}", "adminconsole.diagnostics.error.invalidParams" },
                { "{\"tool\":\"PING\",\"params\":{}}", "adminconsole.diagnostics.error.invalidParams" },
                { "{\"tool\":\"PING\",\"params\":{\"host\":\"example.com\",\"unknown\":\"x\"}}",
                        "adminconsole.diagnostics.error.invalidParams" },
                { "{\"tool\":\"DNS_QUERY\",\"params\":{\"name\":\"example.com\",\"type\":\"SOA\"}}",
                        "adminconsole.diagnostics.error.invalidParams" },
                { "{\"tool\":\"DIAGNOSTICS_REPORT\",\"params\":{\"profile\":\"FULL\"}}",
                        "adminconsole.diagnostics.error.invalidParams" },
                { "{\"tool\":\"PING\",\"params\":{\"host\":\"example.com\"},\"origin\":{\"view\":\"statistics:dns\","
                        + "\"url\":\"/developer?returnTo=https%3A%2F%2Fevil.example\"}}",
                        "adminconsole.diagnostics.error.invalidOrigin" }
        };
        for (String[] entry : invalidStarts) {
            HttpResult bad = send("POST", BASE + "/runs", entry[0], TOKEN);
            assertEquals(400, bad.status, entry[0] + " -> " + bad.body());
            assertTrue(bad.body().contains(entry[1]), entry[0] + " -> " + bad.body());
            assertFalse(bad.body().contains("Cannot deserialize"), bad.body());
            assertFalse(bad.body().contains("java.lang"), bad.body());
        }
        HttpResult tooLarge = send("POST", BASE + "/runs",
                "{\"tool\":\"PING\",\"params\":{\"host\":\"example.com\"},\"padding\":\"" + "a".repeat(70_000) + "\"}",
                TOKEN);
        assertEquals(413, tooLarge.status, tooLarge.body());
    }

    @Test
    void snapshotsReportRecordingAndPfToolsWorkThroughHttp() throws Exception {
        JsonNode system = awaitTerminal(startRun("{\"tool\":\"SYSTEM_INFO\"}").get("id").asText());
        assertEquals("COMPLETED", system.get("state").asText());
        assertEquals("/settings/#!/developer?tab=statistics&view=system",
                system.get("resultLinks").get("system").asText());
        assertTrue(system.get("result").has("capturedAt"));

        JsonNode diagnosis = awaitTerminal(startRun("{\"tool\":\"DOCTOR_DIAGNOSIS\"}").get("id").asText());
        assertEquals("COMPLETED", diagnosis.get("state").asText());
        assertEquals("ALL_DNS_SERVERS_GOOD",
                diagnosis.get("result").get("diagnoses").get(0).get("tag").asText());

        JsonNode ssl = awaitTerminal(startRun("{\"tool\":\"SSL_ERROR_RECORDING\"}").get("id").asText());
        assertEquals("COMPLETED", ssl.get("state").asText());
        assertTrue(ssl.get("result").get("enabled").asBoolean());
        assertTrue(ssl.get("result").get("global").asBoolean());
        assertTrue(ssl.get("result").get("unbounded").asBoolean());
        assertTrue(ssl.get("result").get("runsUntilDisabled").asBoolean());
        assertEquals("/api/adminconsole/ssl/errors/recording",
                ssl.get("resultLinks").get("toggle").asText());
        verify(squidWarningService, org.mockito.Mockito.never())
                .setRecordingFailedConnectionsEnabled(org.mockito.ArgumentMatchers.anyBoolean());

        // Report run: start, running link, finish via status poll, download link.
        JsonNode report = startRun("{\"tool\":\"DIAGNOSTICS_REPORT\",\"params\":{\"profile\":\"SHORT\"}}");
        assertTrue(report.get("state").asText().equals("RUNNING"));
        String jobId = report.get("result").get("jobId").asText();
        assertEquals("/api/adminconsole/diagnostics/report", report.get("resultLinks").get("status").asText());
        reportStatus.set(new DiagnosticsReportStatus(jobId, DiagnosticsProfile.SHORT,
                DiagnosticsJobState.RUNNING, null));
        JsonNode reportStill = awaitState(report.get("id").asText(), "RUNNING");
        assertEquals("RUNNING", reportStill.get("result").get("state").asText());
        reportStatus.set(new DiagnosticsReportStatus(jobId, DiagnosticsProfile.SHORT,
                DiagnosticsJobState.FINISHED, null));
        JsonNode reportDone = awaitTerminal(report.get("id").asText());
        assertEquals("COMPLETED", reportDone.get("state").asText());
        assertEquals("/api/adminconsole/diagnostics/download?jobId=" + jobId,
                reportDone.get("resultLinks").get("download").asText());

        reportStatus.set(new DiagnosticsReportStatus(null, null, DiagnosticsJobState.NOT_STARTED, null));
        JsonNode secondReport = startRun("{\"tool\":\"DIAGNOSTICS_REPORT\"}");
        String cancelReportId = secondReport.get("id").asText();
        HttpResult cancelledReport = send("POST", BASE + "/runs/" + cancelReportId + "/cancel", null, TOKEN);
        assertEquals(200, cancelledReport.status, cancelledReport.body());
        assertEquals("CANCELLED", JSON.readTree(cancelledReport.body()).get("state").asText());
        verify(reportService).cancelIfJob(anyString());

        // Manual recording run: start passes limits, stop via /end maps to RecordingService.
        JsonNode manual = startRun("{\"tool\":\"MANUAL_RECORDING\",\"deviceId\":\"device-1\","
                + "\"params\":{\"durationSeconds\":300,\"sizeLimit\":100}}");
        String manualId = manual.get("id").asText();
        assertTrue(manual.get("result").get("recordingActive").asBoolean());
        HttpResult manualConflict = send("POST", BASE + "/runs",
                "{\"tool\":\"MANUAL_RECORDING\",\"deviceId\":\"device-2\"}", TOKEN);
        assertEquals(409, manualConflict.status, manualConflict.body());
        JsonNode manualConflictJson = JSON.readTree(manualConflict.body());
        assertEquals("manualRecording", manualConflictJson.get("reason").asText());
        assertEquals("adminconsole.diagnostics.error.conflictActiveManualRecording",
                manualConflictJson.get("error").asText());
        assertEquals(manualId, manualConflictJson.get("activeRunId").asText());
        HttpResult manualEnded = send("POST", BASE + "/runs/" + manualId + "/end", null, TOKEN);
        assertEquals(200, manualEnded.status, manualEnded.body());
        JsonNode manualEndedJson = JSON.readTree(manualEnded.body());
        assertEquals("COMPLETED", manualEndedJson.get("state").asText());
        assertEquals("stopped", manualEndedJson.get("result").get("state").asText());
        assertEquals("end", manualEndedJson.get("result").get("stopReason").asText());
        verify(recordingService).startRecording(any(StartRecordingRequestData.class));
        verify(recordingService).recordingStartStop(any(StartRecordingRequestData.class));

        // PF domain recording: enable, per-device conflict, stop via /cancel; unbounded flagged.
        JsonNode pf = startRun("{\"tool\":\"PF_DOMAIN_RECORDING\",\"deviceId\":\"device-1\"}");
        String pfId = pf.get("id").asText();
        assertTrue(device.isDomainRecordingEnabled());
        assertTrue(pf.get("result").get("unbounded").asBoolean());
        assertTrue(pf.get("result").get("runsUntilDisabled").asBoolean());
        assertEquals("until_disabled", pf.get("result").get("unboundedReason").asText());
        HttpResult pfConflict = send("POST", BASE + "/runs",
                "{\"tool\":\"PF_DOMAIN_RECORDING\",\"deviceId\":\"device-1\"}", TOKEN);
        assertEquals(409, pfConflict.status, pfConflict.body());
        JsonNode pfConflictJson = JSON.readTree(pfConflict.body());
        assertEquals("adminconsole.diagnostics.error.conflictActiveDevice",
                pfConflictJson.get("error").asText());
        assertEquals("device", pfConflictJson.get("reason").asText());
        assertEquals(pfId, pfConflictJson.get("activeRunId").asText());
        HttpResult pfCancelled = send("POST", BASE + "/runs/" + pfId + "/cancel", null, TOKEN);
        assertEquals(200, pfCancelled.status, pfCancelled.body());
        JsonNode pfCancelledJson = JSON.readTree(pfCancelled.body());
        assertEquals("CANCELLED", pfCancelledJson.get("state").asText());
        assertFalse(device.isDomainRecordingEnabled());
        assertEquals("cancel", pfCancelledJson.get("result").get("stopReason").asText());
    }

    @Test
    void placeholdersStayHonestAndInactiveDeveloperModeBlocksDeveloperTools() throws Exception {
        JsonNode torRun = startRun("{\"tool\":\"TOR_PROBE\",\"deviceId\":\"device-1\"}");
        String torId = torRun.get("id").asText();
        assertEquals("RUNNING", torRun.get("state").asText());
        assertEquals("available", torRun.get("availability").asText());
        assertTrue(torRun.get("availabilityReason") == null || torRun.get("availabilityReason").isNull());
        assertTrue(torRun.get("result") == null || torRun.get("result").isNull());
        JsonNode analysis = startRun("{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-2\"}");
        String analysisId = analysis.get("id").asText();
        assertEquals("available", analysis.get("availability").asText());
        Thread.sleep(100);
        JsonNode torLater = JSON.readTree(send("GET", BASE + "/runs/" + torId, null, TOKEN).body());
        assertEquals("RUNNING", torLater.get("state").asText());
        assertTrue(torLater.get("result") == null || torLater.get("result").isNull());
        JsonNode analysisLater = JSON.readTree(send("GET", BASE + "/runs/" + analysisId, null, TOKEN).body());
        assertEquals("RUNNING", analysisLater.get("state").asText());
        assertTrue(analysisLater.get("result") == null || analysisLater.get("result").isNull());
        send("POST", BASE + "/runs/" + torId + "/cancel", null, TOKEN);
        send("POST", BASE + "/runs/" + analysisId + "/cancel", null, TOKEN);

        developerModeActive.set(false);
        assertEquals(200, send("GET", BASE + "/tools", null, TOKEN).status);
        for (String body : List.of(
                "{\"tool\":\"PING\",\"params\":{\"host\":\"example.com\"}}",
                "{\"tool\":\"SYSTEM_INFO\"}",
                "{\"tool\":\"DNS_QUERY\",\"params\":{\"name\":\"example.com\"}}",
                "{\"tool\":\"TOR_PROBE\",\"deviceId\":\"device-1\"}",
                "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\"}")) {
            HttpResult forbidden = send("POST", BASE + "/runs", body, TOKEN);
            assertEquals(403, forbidden.status, body + " -> " + forbidden.body());
            assertTrue(forbidden.body().contains("adminconsole.developer.error.inactive"), forbidden.body());
        }
        assertEquals(403, send("GET", BASE + "/audit", null, TOKEN).status);
        JsonNode doctor = awaitTerminal(startRun("{\"tool\":\"DOCTOR_DIAGNOSIS\"}").get("id").asText());
        assertEquals("COMPLETED", doctor.get("state").asText());
        JsonNode ssl = awaitTerminal(startRun("{\"tool\":\"SSL_ERROR_RECORDING\"}").get("id").asText());
        assertEquals("COMPLETED", ssl.get("state").asText());
    }

    @Test
    void reportConflictReturnsStructured409() throws Exception {
        reportStatus.set(new DiagnosticsReportStatus("legacy", DiagnosticsProfile.SHORT,
                DiagnosticsJobState.RUNNING, null));
        HttpResult conflict = send("POST", BASE + "/runs", "{\"tool\":\"DIAGNOSTICS_REPORT\"}", TOKEN);
        assertEquals(409, conflict.status, conflict.body());
        JsonNode json = JSON.readTree(conflict.body());
        assertEquals("adminconsole.diagnostics.error.conflictActiveDiagnosticsReport", json.get("error").asText());
        assertEquals("diagnosticsReport", json.get("reason").asText());
        String active = send("GET", BASE + "/runs?active=true", null, TOKEN).body();
        assertFalse(active.contains("DIAGNOSTICS_REPORT"), active);
    }

    private JsonNode startRun(String body) throws Exception {
        HttpResult result = send("POST", BASE + "/runs", body, TOKEN);
        assertEquals(200, result.status, body + " -> " + result.body());
        return JSON.readTree(result.body());
    }

    private JsonNode awaitTerminal(String runId) throws Exception {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            JsonNode run = JSON.readTree(send("GET", BASE + "/runs/" + runId, null, TOKEN).body());
            String state = run.get("state").asText();
            if (!"RUNNING".equals(state) && !"PENDING".equals(state)) {
                return run;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("run did not finish: " + runId);
    }

    private JsonNode awaitState(String runId, String expected) throws Exception {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            JsonNode run = JSON.readTree(send("GET", BASE + "/runs/" + runId, null, TOKEN).body());
            if (expected.equals(run.get("state").asText())) {
                return run;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("run did not reach " + expected);
    }

    private static JsonNode findTool(JsonNode array, String id) {
        for (JsonNode tool : array) {
            if (id.equals(tool.get("id").asText())) {
                return tool;
            }
        }
        throw new AssertionError("tool not found: " + id);
    }

    private HttpResult send(String method, String path, String body, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            builder.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        HttpResponse<String> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        return new HttpResult(response.statusCode(), response.body());
    }

    private record HttpResult(int status, String body) {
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
