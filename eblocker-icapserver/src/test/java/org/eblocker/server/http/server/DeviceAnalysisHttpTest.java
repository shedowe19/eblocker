package org.eblocker.server.http.server;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.netty.handler.codec.http.HttpMethod;
import org.eblocker.server.common.TestRedisServer;
import org.eblocker.server.common.analysis.AnalysisWindow;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.diagnostics.DiagnosticAuditStore;
import org.eblocker.server.common.diagnostics.DiagnosticRunAuditLog;
import org.eblocker.server.common.diagnostics.DiagnosticRunService;
import org.eblocker.server.common.diagnostics.DiagnosticRunStore;
import org.eblocker.server.common.diagnostics.DiagnosticToolRegistry;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.blacklist.DomainBlacklistService;
import org.eblocker.server.common.diagnostics.DeviceAnalysisService;
import org.eblocker.server.common.diagnostics.TemporaryExceptionService;
import org.eblocker.server.common.recorder.DeviceEventRecorder;
import org.eblocker.server.icap.filter.FilterManager;
import org.eblocker.server.common.status.StartupStatusReporter;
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
import org.eblocker.server.http.web.Route;
import org.eblocker.server.http.web.RouteMapping;
import org.eblocker.server.http.web.WebServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.nio.charset.StandardCharsets;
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
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DeviceAnalysisHttpTest {

    private static final String BASE = "/api/adminconsole/diagnostic-tools";
    private static final String TOKEN = "admin-token";
    private static final Set<String> DEVICES = Set.of("device-1", "device-2", "device-3");

    private static TestRedisServer redisServer;
    private static JedisPool pool;

    private Instant now;
    private ObjectMapper mapper;
    private MutableClock clock;
    private AtomicBoolean developerModeActive;
    private DiagnosticToolRegistry registry;
    private DiagnosticRunService runService;
    private DeviceAnalysisService deviceAnalysisService;
    private TemporaryExceptionService temporaryExceptionService;
    private FilterManager filterManager;
    private DomainBlacklistService domainBlacklistService;
    private DeviceEventRecorder eventRecorder;
    private ControllableExecutor preparationExecutor;
    private ExecutorService recorderExecutor;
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
        now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
        clock = new MutableClock(now);
        developerModeActive = new AtomicBoolean(true);
        mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        DiagnosticRunStore store = new DiagnosticRunStore(pool, mapper);
        DiagnosticAuditStore auditStore = new DiagnosticAuditStore(pool, mapper, clock, 200, 86400L);
        DeviceService deviceService = mock(DeviceService.class);
        when(deviceService.getDeviceById(anyString())).thenAnswer(invocation -> {
            if (!DEVICES.contains(invocation.getArgument(0))) {
                return null;
            }
            Device device = new Device();
            device.setId(invocation.getArgument(0));
            device.setName("Device " + invocation.getArgument(0));
            return device;
        });
        DeveloperModeService modeService = mock(DeveloperModeService.class);
        when(modeService.isActive()).thenAnswer(invocation -> developerModeActive.get());
        doAnswer(invocation -> null).when(modeService).addTeardownListener(any(Runnable.class));
        registry = new DiagnosticToolRegistry();
        AnalysisWindow analysisWindow = new AnalysisWindow(clock, () -> ZoneId.of("Europe/Berlin"),
                now -> now.minus(Duration.ofDays(7)),
                () -> clock.instant().minus(Duration.ofDays(3)),
                DEVICES::contains);
        ScheduledExecutorService scheduler = mock(ScheduledExecutorService.class);
        recorderExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "diagnostic-tools-http-recorder-test");
            t.setDaemon(true);
            return t;
        });
        eventRecorder = new DeviceEventRecorder(store, mapper, clock, recorderExecutor,
                5000, 2097152L, 500, 120L);
        runService = new DiagnosticRunService(registry, store, analysisWindow, deviceService, modeService,
                new DiagnosticRunAuditLog(), auditStore, eventRecorder, clock, 3600L, 2, 30L, 20, 120L, scheduler);
        temporaryExceptionService = new TemporaryExceptionService(clock);
        filterManager = mock(FilterManager.class);
        domainBlacklistService = mock(DomainBlacklistService.class);
        preparationExecutor = new ControllableExecutor();
        deviceAnalysisService = new DeviceAnalysisService(runService, store, eventRecorder, temporaryExceptionService,
                deviceService, filterManager, domainBlacklistService, new DiagnosticRunAuditLog(), auditStore, clock,
                mapper, 500, preparationExecutor);
        DiagnosticToolsController controller = new DiagnosticToolsControllerImpl(
                modeService, registry, runService, deviceAnalysisService);

        JsonWebTokenHandler tokenHandler = mock(JsonWebTokenHandler.class);
        when(tokenHandler.verifyToken(TOKEN)).thenReturn(
                new TokenInfo(AppContext.ADMINCONSOLE, Long.MAX_VALUE, Long.MAX_VALUE, true));
        SecurityProcessor securityProcessor = new SecurityProcessor(tokenHandler, new TokenRevocationService(null));

        server = new EblockerHttpsServer(
                0,
                0,
                false,
                1024 * 1024,
                securityProcessor,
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
                mock(org.eblocker.server.http.controller.StatisticsController.class),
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
        if (eventRecorder != null) {
            eventRecorder.shutdown();
        }
        if (recorderExecutor != null) {
            recorderExecutor.shutdownNow();
        }
    }

    private String startRun(int durationSeconds) throws Exception {
        HttpResult result = send("POST", BASE + "/runs",
                "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\",\"params\":{\"durationSeconds\":"
                        + durationSeconds + "}}", TOKEN);
        assertEquals(200, result.status(), result.body());
        return mapper.readTree(result.body()).get("id").asText();
    }

    private String startDefaultRun() throws Exception {
        HttpResult result = send("POST", BASE + "/runs",
                "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\"}", TOKEN);
        assertEquals(200, result.status(), result.body());
        return mapper.readTree(result.body()).get("id").asText();
    }

    @Test
    void p4RoutesRegisteredBeforeStaticCatchAllAndRequireAuth() throws Exception {
        RouteMapping mapping = server.getWebServer().buildRouteMapping();
        assertNotNull(mapping.getNamedRoute("adminconsole.diagnosticTools.runs.timeline.route", HttpMethod.GET));
        assertNotNull(mapping.getNamedRoute("adminconsole.diagnosticTools.runs.summary.route", HttpMethod.GET));
        assertNotNull(mapping.getNamedRoute("adminconsole.diagnosticTools.runs.comparison.route", HttpMethod.GET));
        assertNotNull(mapping.getNamedRoute("adminconsole.diagnosticTools.runs.exceptions.create.route", HttpMethod.POST));
        assertNotNull(mapping.getNamedRoute("adminconsole.diagnosticTools.runs.exceptions.delete.route", HttpMethod.DELETE));
        assertNotNull(mapping.getNamedRoute("adminconsole.diagnosticTools.runs.markers.rename.route", HttpMethod.POST));
        assertNotNull(mapping.getNamedRoute("adminconsole.diagnosticTools.runs.markers.reference.route", HttpMethod.POST));
        assertNotNull(mapping.getNamedRoute("adminconsole.diagnosticTools.runs.markers.remove.route", HttpMethod.DELETE));
        assertNotNull(mapping.getNamedRoute("adminconsole.diagnosticTools.runs.download.route", HttpMethod.GET));
        assertNotNull(mapping.getNamedRoute("adminconsole.diagnosticTools.runs.delete.route", HttpMethod.DELETE));
        String run = "run-000000000000000000000001";
        String[][] routes = {
                { "GET", BASE + "/runs/" + run + "/timeline" },
                { "GET", BASE + "/runs/" + run + "/summary" },
                { "GET", BASE + "/runs/" + run + "/comparison" },
                { "GET", BASE + "/runs/" + run + "/exceptions" },
                { "POST", BASE + "/runs/" + run + "/exceptions" },
                { "DELETE", BASE + "/runs/" + run + "/exceptions/exc-0000000000000000" },
                { "POST", BASE + "/runs/" + run + "/markers/marker-0000000000000000/rename" },
                { "POST", BASE + "/runs/" + run + "/markers/marker-0000000000000000/reference" },
                { "DELETE", BASE + "/runs/" + run + "/markers/marker-0000000000000000" },
                { "GET", BASE + "/runs/" + run + "/download" },
                { "DELETE", BASE + "/runs/" + run }
        };
        for (String[] route : routes) {
            HttpResult result = send(route[0], route[1], "POST".equals(route[0]) ? "{}" : null, null);
            assertEquals(401, result.status(), route[0] + " " + route[1] + " -> " + result.body());
            if (!route[1].endsWith("/download")) {
                assertTrue(result.body().contains("error.token.none"), route[0] + " " + route[1] + " -> " + result.body());
            }
        }
    }

    @Test
    void descriptorHttpExposesAvailableDeviceAnalysisAndStartDurations() throws Exception {
        HttpResult tools = send("GET", BASE + "/tools", null, TOKEN);
        assertEquals(200, tools.status(), tools.body());
        JsonNode descriptor = null;
        for (JsonNode node : mapper.readTree(tools.body())) {
            if ("DEVICE_ANALYSIS".equals(node.path("id").asText())) {
                descriptor = node;
            }
        }
        assertNotNull(descriptor);
        assertEquals("available", descriptor.path("availability").asText());
        assertTrue(descriptor.path("availabilityReason").isMissingNode() || descriptor.path("availabilityReason").isNull());
        assertEquals("adminconsole.diagnostics.tools.deviceAnalysis.privacyNote",
                descriptor.path("privacyNoteKey").asText());
        assertEquals("adminconsole.diagnostics.tools.deviceAnalysis.notRecordedNote",
                descriptor.path("notRecordedNoteKey").asText());
        assertTrue(descriptor.path("preRollSupported").asBoolean());
        assertTrue(descriptor.path("preRollReason").isMissingNode() || descriptor.path("preRollReason").isNull());
        assertTrue(descriptor.path("exceptionSupported").asBoolean());
        java.util.List<String> layers = new java.util.ArrayList<>();
        descriptor.path("exceptionLayers").forEach(node -> layers.add(node.asText()));
        assertEquals(List.of("dns", "pattern", "https", "pf"), layers);
        assertTrue(descriptor.path("exceptionDeferredLayers").isArray());
        assertEquals(0, descriptor.path("exceptionDeferredLayers").size());

        assertEquals(400, send("POST", BASE + "/runs",
                "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\",\"params\":{\"durationSeconds\":60}}",
                TOKEN).status());
        assertEquals(400, send("POST", BASE + "/runs",
                "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\",\"params\":{\"durationSeconds\":1801}}",
                TOKEN).status());
        String run = startDefaultRun();
        JsonNode runJson = mapper.readTree(send("GET", BASE + "/runs/" + run, null, TOKEN).body());
        assertEquals(600, java.time.Duration.between(
                java.time.Instant.parse(runJson.path("startedAt").asText()),
                java.time.Instant.parse(runJson.path("endsAt").asText())).getSeconds());
        assertEquals("available", runJson.path("availability").asText());
        assertTrue(runJson.path("resultLinks").has("timeline"));
    }

    @Test
    void timelineSummaryAndComparisonEndpointsReturnFactsAndValidateStrictly() throws Exception {
        String run = startDefaultRun();
        assertEquals(200, send("POST", BASE + "/runs/" + run + "/markers",
                "{\"label\":\"Wiedergabestart\"}", TOKEN).status());
        clock.advanceSeconds(2);
        eventRecorder.recordDnsQuery("device-1", "music.amazon.de", "A", "request-handler");
        clock.advanceSeconds(1);
        eventRecorder.recordFilterDecision("device-1", "music.amazon.de", "blocked", "pattern",
                "||music.amazon.de^", 7, "Ads", 3, null, "pattern");
        clock.advanceSeconds(1);
        eventRecorder.recordAbort("device-1", "music.amazon.de", "blocked", "pattern");

        HttpResult timeline = send("GET", BASE + "/runs/" + run + "/timeline", null, TOKEN);
        assertEquals(200, timeline.status(), timeline.body());
        JsonNode timelineJson = mapper.readTree(timeline.body());
        assertEquals(1, timelineJson.path("groups").size());
        assertEquals("music.amazon.de", timelineJson.path("groups").get(0).path("domain").asText());
        assertEquals(3, timelineJson.path("groups").get(0).path("eventCount").asInt());
        boolean markerInTimeline = false;
        for (JsonNode entry : timelineJson.path("timeline")) {
            if ("PLAYBACK_MARKER".equals(entry.path("event").path("stage").asText())) {
                markerInTimeline = true;
            }
        }
        assertTrue(markerInTimeline);
        assertEquals(1, timelineJson.path("markers").size());
        assertEquals("Wiedergabestart", timelineJson.path("markers").get(0).path("label").asText());
        assertFalse(timeline.body().contains("cause"));

        HttpResult summary = send("GET", BASE + "/runs/" + run + "/summary", null, TOKEN);
        assertEquals(200, summary.status(), summary.body());
        JsonNode summaryJson = mapper.readTree(summary.body());
        assertEquals("measured", stageSource(summaryJson, "FILTER_DECISION").path("status").asText());
        assertEquals("missing", stageSource(summaryJson, "QUIC").path("status").asText());
        assertEquals("not_instrumented", stageSource(summaryJson, "QUIC").path("reason").asText());
        assertEquals("missing", stageSource(summaryJson, "TOR").path("status").asText());
        assertEquals("device_not_routed", stageSource(summaryJson, "TOR").path("reason").asText());
        assertEquals(1, summaryJson.path("countsByStage").path("FILTER_DECISION").asInt());
        assertTrue(summaryJson.path("firstBlockAfterMarker").isObject());
        assertFalse(summaryJson.path("noMeasurement").asBoolean());

        HttpResult comparison = send("GET", BASE + "/runs/" + run + "/comparison?beforeSeconds=60&split=marker", null, TOKEN);
        assertEquals(200, comparison.status(), comparison.body());
        JsonNode comparisonJson = mapper.readTree(comparison.body());
        assertEquals("marker", comparisonJson.path("split").path("source").asText());
        assertTrue(comparisonJson.path("descriptiveOnly").asBoolean());
        assertEquals("missing", comparisonJson.path("metrics").path("tls").path("status").asText());
        assertTrue(comparisonJson.path("missing").isArray());

        // strict query validation and duplicate keys
        assertEquals(400, send("GET", BASE + "/runs/" + run + "/timeline?unknown=1", null, TOKEN).status());
        assertEquals(400, send("GET", BASE + "/runs/" + run + "/timeline?proximityMs=abc", null, TOKEN).status());
        assertEquals(400, send("GET", BASE + "/runs/" + run + "/timeline?proximityMs=0", null, TOKEN).status());
        assertEquals(400, send("GET", BASE + "/runs/" + run + "/timeline?proximityMs=10&proximityMs=20", null, TOKEN).status());
        assertEquals(400, send("GET", BASE + "/runs/" + run + "/summary?x=1", null, TOKEN).status());
        assertEquals(400, send("GET", BASE + "/runs/" + run + "/comparison?split=other", null, TOKEN).status());
        assertEquals(400, send("GET", BASE + "/runs/" + run + "/comparison?beforeSeconds=0", null, TOKEN).status());
        assertEquals(400, send("GET", BASE + "/runs/" + run + "/comparison?beforeSeconds=301", null, TOKEN).status());
        assertEquals(400, send("GET", BASE + "/runs/" + run + "/comparison?unknown=1", null, TOKEN).status());
        assertEquals(404, send("GET", BASE + "/runs/run-00000000000000000000ffff/summary", null, TOKEN).status());
        assertEquals(404, send("GET", BASE + "/runs/not-a-run/summary", null, TOKEN).status());

        // non-device-analysis run -> 400 invalidTool
        String otherToolRun = "run-00000000000000000000abcd";
        org.eblocker.server.common.diagnostics.DiagnosticRun other =
                new org.eblocker.server.common.diagnostics.DiagnosticRun();
        other.setId(otherToolRun);
        other.setTool("SYSTEM_INFO");
        other.setState(org.eblocker.server.common.diagnostics.DiagnosticRunState.COMPLETED);
        other.setStartedAt(clock.instant());
        other.setEndsAt(clock.instant().plusSeconds(10));
        other.setFinishedAt(clock.instant());
        other.setExpiresAt(clock.instant().plusSeconds(3600));
        new DiagnosticRunStore(pool, mapper).save(other);
        HttpResult wrongTool = send("GET", BASE + "/runs/" + otherToolRun + "/summary", null, TOKEN);
        assertEquals(400, wrongTool.status(), wrongTool.body());
        assertTrue(wrongTool.body().contains("adminconsole.diagnostics.error.invalidTool"));
    }

    private JsonNode stageSource(JsonNode summaryJson, String stage) {
        for (JsonNode node : summaryJson.path("sources")) {
            if (stage.equals(node.path("stage").asText())) {
                return node;
            }
        }
        throw new AssertionError("missing source " + stage);
    }

    @Test
    void preparingRunReturnsPendingCapturesPreRollOverHttpAndMergesOnRunning() throws Exception {
        preparationExecutor.hold(true);
        HttpResult start = send("POST", BASE + "/runs",
                "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\"}", TOKEN);
        assertEquals(200, start.status(), start.body());
        JsonNode startedJson = mapper.readTree(start.body());
        String runId = startedJson.path("id").asText();
        assertEquals("PENDING", startedJson.path("state").asText());
        assertTrue(startedJson.path("startedAt").isNull() || startedJson.path("startedAt").isMissingNode());
        assertFalse(startedJson.path("endsAt").asText().isEmpty());
        assertEquals(1, preparationExecutor.queuedCount());

        clock.advanceSeconds(2);
        eventRecorder.recordDnsQuery("device-1", "preroll-http.example", "A", "request-handler");
        HttpResult pendingEvents = send("GET", BASE + "/runs/" + runId + "/events", null, TOKEN);
        assertEquals(200, pendingEvents.status(), pendingEvents.body());
        assertEquals(1, mapper.readTree(pendingEvents.body()).path("events").size());

        clock.advanceSeconds(2);
        Instant startedAt = clock.instant();
        preparationExecutor.runAll();
        JsonNode runningJson = mapper.readTree(send("GET", BASE + "/runs/" + runId, null, TOKEN).body());
        assertEquals("RUNNING", runningJson.path("state").asText());
        assertEquals(startedAt.toString(), runningJson.path("startedAt").asText());
        HttpResult events = send("GET", BASE + "/runs/" + runId + "/events", null, TOKEN);
        assertEquals(200, events.status(), events.body());
        JsonNode eventJson = mapper.readTree(events.body()).path("events").get(0);
        assertEquals(1, eventJson.path("seq").asInt());
        assertEquals("preroll-http.example", eventJson.path("domain").asText());
        assertTrue(Instant.parse(eventJson.path("ts").asText()).isBefore(startedAt));

        HttpResult summary = send("GET", BASE + "/runs/" + runId + "/summary", null, TOKEN);
        assertEquals(200, summary.status(), summary.body());
        JsonNode summaryJson = mapper.readTree(summary.body());
        assertTrue(summaryJson.path("preRollSupported").asBoolean());
        assertTrue(summaryJson.path("preRollReason").isNull() || summaryJson.path("preRollReason").isMissingNode());
        assertEquals(1, summaryJson.path("preRollEventCount").asInt());
        assertEquals(0, summaryJson.path("preRollDropped").asInt());
        assertEquals(1, summaryJson.path("eventCount").asInt());
    }

    @Test
    void endAndCancelDuringPendingAreAcceptedAndLatePreparationIsIgnored() throws Exception {
        preparationExecutor.hold(true);
        HttpResult start = send("POST", BASE + "/runs",
                "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\"}", TOKEN);
        assertEquals(200, start.status(), start.body());
        String runId = mapper.readTree(start.body()).path("id").asText();
        assertEquals("PENDING", mapper.readTree(start.body()).path("state").asText());
        clock.advanceSeconds(1);
        eventRecorder.recordDnsQuery("device-1", "end-pending.example", "A", "request-handler");

        HttpResult ended = send("POST", BASE + "/runs/" + runId + "/end", null, TOKEN);
        assertEquals(200, ended.status(), ended.body());
        JsonNode endedJson = mapper.readTree(ended.body());
        assertEquals("COMPLETED", endedJson.path("state").asText());
        assertTrue(endedJson.path("startedAt").isNull() || endedJson.path("startedAt").isMissingNode());
        assertEquals(0, endedJson.path("result").path("eventCount").asInt());
        assertEquals(0, endedJson.path("result").path("preRollEventCount").asInt());
        assertTrue(endedJson.path("result").path("preRollSupported").asBoolean());
        assertFalse(eventRecorder.isCapturingDevice("device-1"));
        assertEquals(0, mapper.readTree(send("GET", BASE + "/runs/" + runId + "/events", null, TOKEN).body())
                .path("events").size());
        assertEquals(0, mapper.readTree(send("GET", BASE + "/runs/" + runId + "/summary", null, TOKEN).body())
                .path("eventCount").asInt());

        preparationExecutor.runAll();
        JsonNode reloaded = mapper.readTree(send("GET", BASE + "/runs/" + runId, null, TOKEN).body());
        assertEquals("COMPLETED", reloaded.path("state").asText());
        assertTrue(reloaded.path("startedAt").isNull() || reloaded.path("startedAt").isMissingNode());
        assertFalse(eventRecorder.isCapturingDevice("device-1"));

        // cancel during PENDING still works and also ignores late preparation
        preparationExecutor.hold(true);
        HttpResult startSecond = send("POST", BASE + "/runs",
                "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-2\"}", TOKEN);
        assertEquals(200, startSecond.status(), startSecond.body());
        String secondId = mapper.readTree(startSecond.body()).path("id").asText();
        assertEquals("PENDING", mapper.readTree(startSecond.body()).path("state").asText());
        HttpResult cancelled = send("POST", BASE + "/runs/" + secondId + "/cancel", null, TOKEN);
        assertEquals(200, cancelled.status(), cancelled.body());
        assertEquals("CANCELLED", mapper.readTree(cancelled.body()).path("state").asText());
        preparationExecutor.runAll();
        assertEquals("CANCELLED", mapper.readTree(send("GET", BASE + "/runs/" + secondId, null, TOKEN).body())
                .path("state").asText());
        assertFalse(eventRecorder.isCapturingDevice("device-2"));
    }

    @Test
    void markerRenameReferenceRemoveHttpAndStrictValidation() throws Exception {
        String run = startDefaultRun();
        clock.advanceSeconds(2);
        HttpResult added = send("POST", BASE + "/runs/" + run + "/markers",
                "{\"label\":\"Start\"}", TOKEN);
        assertEquals(200, added.status(), added.body());
        JsonNode addedJson = mapper.readTree(added.body());
        String m1 = addedJson.path("markers").get(0).path("id").asText();
        assertTrue(addedJson.path("markers").get(0).path("reference").asBoolean());
        clock.advanceSeconds(2);
        HttpResult added2 = send("POST", BASE + "/runs/" + run + "/markers",
                "{\"label\":\"Zwei\"}", TOKEN);
        String m2 = null;
        for (JsonNode marker : mapper.readTree(added2.body()).path("markers")) {
            if (!m1.equals(marker.path("id").asText())) {
                m2 = marker.path("id").asText();
            }
        }
        assertNotNull(m2);
        HttpResult referenced = send("POST", BASE + "/runs/" + run + "/markers/" + m2 + "/reference", null, TOKEN);
        assertEquals(200, referenced.status(), referenced.body());
        assertTrue(mapper.readTree(referenced.body()).path("markers").get(1).path("reference").asBoolean());
        HttpResult renamed = send("POST", BASE + "/runs/" + run + "/markers/" + m1 + "/rename",
                "{\"label\":\"Neu\"}", TOKEN);
        assertEquals(200, renamed.status(), renamed.body());
        assertTrue(renamed.body().contains("Neu"));

        assertEquals(400, send("POST", BASE + "/runs/" + run + "/markers/" + m1 + "/rename",
                "{\"label\":\"x\",\"extra\":1}", TOKEN).status());
        assertEquals(400, send("POST", BASE + "/runs/" + run + "/markers/" + m1 + "/rename",
                "{\"label\":\"x\"} trailing", TOKEN).status());
        assertEquals(400, send("POST", BASE + "/runs/" + run + "/markers/" + m1 + "/rename",
                "{\"label\":123}", TOKEN).status());
        assertEquals(404, send("POST", BASE + "/runs/" + run + "/markers/marker-0000000000000000/rename",
                "{\"label\":\"x\"}", TOKEN).status());
        String large = "{\"label\":\"" + "a".repeat(70_000) + "\"}";
        HttpResult oversized = send("POST", BASE + "/runs/" + run + "/markers/" + m1 + "/rename", large, TOKEN);
        assertEquals(413, oversized.status(), oversized.body());
        assertTrue(oversized.body().contains("bodyTooLarge"));

        HttpResult removed = send("DELETE", BASE + "/runs/" + run + "/markers/" + m2, null, TOKEN);
        assertEquals(200, removed.status(), removed.body());
        assertEquals(1, mapper.readTree(removed.body()).path("markers").size());
        assertTrue(mapper.readTree(removed.body()).path("markers").get(0).path("reference").asBoolean());
        assertEquals(404, send("DELETE", BASE + "/runs/" + run + "/markers/" + m2, null, TOKEN).status());
    }

    @Test
    void exceptionCreateDeleteBannerAndStrictValidationHttp() throws Exception {
        String run = startDefaultRun();
        clock.advanceSeconds(2);
        eventRecorder.recordFilterDecision("device-1", "music.amazon.de", "blocked", "pattern",
                "||music.amazon.de^", 7, "Ads", 3, null, "pattern");
        eventRecorder.recordDnsQuery("device-1", "allowed.example", "A", "request-handler");

        assertEquals(400, send("POST", BASE + "/runs/" + run + "/exceptions",
                "{\"target\":\"https://music.amazon.de/path\",\"eventSeq\":1}", TOKEN).status());
        assertEquals(400, send("POST", BASE + "/runs/" + run + "/exceptions",
                "{\"target\":\"music.amazon.de\",\"eventSeq\":2}", TOKEN).status());
        assertEquals(400, send("POST", BASE + "/runs/" + run + "/exceptions",
                "{\"target\":\"music.amazon.de\",\"eventSeq\":1,\"durationSeconds\":120}", TOKEN).status());
        assertEquals(400, send("POST", BASE + "/runs/" + run + "/exceptions",
                "{\"target\":\"music.amazon.de\",\"eventSeq\":1,\"durationSeconds\":3600}", TOKEN).status());
        assertEquals(400, send("POST", BASE + "/runs/" + run + "/exceptions",
                "{\"target\":\"music.amazon.de\",\"eventSeq\":1,\"extra\":true}", TOKEN).status());
        assertEquals(400, send("POST", BASE + "/runs/" + run + "/exceptions",
                "{\"target\":\"music.amazon.de\",\"eventSeq\":1} trailing", TOKEN).status());
        assertEquals(400, send("POST", BASE + "/runs/" + run + "/exceptions",
                "{\"target\":123,\"eventSeq\":1}", TOKEN).status());
        assertEquals(400, send("POST", BASE + "/runs/" + run + "/exceptions",
                "{\"target\":\"music.amazon.de\",\"eventSeq\":\"abc\"}", TOKEN).status());
        assertNoRawJackson(send("POST", BASE + "/runs/" + run + "/exceptions",
                "{\"target\":", TOKEN).body());
        String large = "{\"target\":\"" + "a".repeat(70_000) + "\",\"eventSeq\":1}";
        HttpResult oversized = send("POST", BASE + "/runs/" + run + "/exceptions", large, TOKEN);
        assertEquals(413, oversized.status(), oversized.body());
        assertTrue(oversized.body().contains("bodyTooLarge"));

        HttpResult created = send("POST", BASE + "/runs/" + run + "/exceptions",
                "{\"target\":\"music.amazon.de\",\"eventSeq\":1,\"durationSeconds\":300}", TOKEN);
        assertEquals(200, created.status(), created.body());
        JsonNode createdJson = mapper.readTree(created.body());
        assertEquals("ACTIVE", createdJson.path("exception").path("status").asText());
        assertEquals("music.amazon.de", createdJson.path("exception").path("target").asText());
        assertEquals("device-1", createdJson.path("exception").path("deviceId").asText());
        assertFalse(createdJson.path("exception").path("endsAt").asText().isEmpty());
        assertFalse(createdJson.path("deviceName").asText().isEmpty());
        assertEquals("ACTIVE", createdJson.path("run").path("exception").path("status").asText());
        assertTrue(temporaryExceptionService.isExempt("device-1", "music.amazon.de"));
        String exceptionId = createdJson.path("exception").path("id").asText();

        HttpResult second = send("POST", BASE + "/runs/" + run + "/exceptions",
                "{\"target\":\"music.amazon.de\",\"eventSeq\":1}", TOKEN);
        assertEquals(409, second.status(), second.body());
        assertTrue(second.body().contains("conflictActiveException"));

        HttpResult state = send("GET", BASE + "/runs/" + run + "/exceptions", null, TOKEN);
        assertEquals(200, state.status(), state.body());
        assertEquals(exceptionId, mapper.readTree(state.body()).path("exception").path("id").asText());

        assertEquals(404, send("DELETE", BASE + "/runs/" + run + "/exceptions/exc-0000000000000000", null, TOKEN).status());
        HttpResult ended = send("DELETE", BASE + "/runs/" + run + "/exceptions/" + exceptionId, null, TOKEN);
        assertEquals(200, ended.status(), ended.body());
        assertEquals("ENDED", mapper.readTree(ended.body()).path("exception").path("status").asText());
        assertEquals("manual", mapper.readTree(ended.body()).path("exception").path("endReason").asText());
        assertFalse(temporaryExceptionService.isExempt("device-1", "music.amazon.de"));
        HttpResult oversizedDelete = send("DELETE", BASE + "/runs/" + run + "/exceptions/" + exceptionId, large, TOKEN);
        assertEquals(413, oversizedDelete.status(), oversizedDelete.body());
        // audit stays content-free
        String audit = send("GET", BASE + "/audit?limit=200", null, TOKEN).body();
        assertTrue(audit.contains("EXCEPTION"));
        assertFalse(audit.contains("music.amazon.de"));
        // no traffic content fields in exception or run state
        String createdBody = created.body();
        assertFalse(createdBody.contains("token") || createdBody.contains("SECRET") || createdBody.contains("path"));
    }

    @Test
    void comparisonHttpCreateExceptionAndReadBeforeDuringAndExpiryGating() throws Exception {
        String run = startDefaultRun();
        clock.advanceSeconds(30);
        eventRecorder.recordFilterDecision("device-1", "music.amazon.de", "blocked", "pattern",
                "r", 7, "Ads", 3, null, "pattern");
        clock.advanceSeconds(10);
        eventRecorder.recordFilterDecision("device-1", "music.amazon.de", "blocked", "pattern",
                "r", 7, "Ads", 3, null, "pattern");
        clock.advanceSeconds(10);
        eventRecorder.recordFilterDecision("device-1", "music.amazon.de", "blocked", "pattern",
                "r", 7, "Ads", 3, null, "pattern");
        clock.advanceSeconds(40);
        HttpResult created = send("POST", BASE + "/runs/" + run + "/exceptions",
                "{\"target\":\"music.amazon.de\",\"eventSeq\":1,\"durationSeconds\":300}", TOKEN);
        assertEquals(200, created.status(), created.body());
        clock.advanceSeconds(10);
        eventRecorder.recordFilterDecision("device-1", "music.amazon.de", "allowed", "pattern",
                "r", 7, "Ads", 3, null, "pattern");
        clock.advanceSeconds(10);
        eventRecorder.recordFilterDecision("device-1", "music.amazon.de", "allowed", "pattern",
                "r", 7, "Ads", 3, null, "pattern");
        clock.advanceSeconds(10);
        eventRecorder.recordFilterDecision("device-1", "music.amazon.de", "allowed", "pattern",
                "r", 7, "Ads", 3, null, "pattern");

        HttpResult comparison = send("GET", BASE + "/runs/" + run + "/comparison?split=exception&beforeSeconds=60",
                null, TOKEN);
        assertEquals(200, comparison.status(), comparison.body());
        JsonNode json = mapper.readTree(comparison.body());
        assertEquals("exception", json.path("split").path("source").asText());
        assertEquals("measured", json.path("metrics").path("decisions").path("status").asText());
        assertEquals(3, json.path("metrics").path("decisions").path("before").path("blocked").asInt());
        assertEquals(3, json.path("metrics").path("decisions").path("during").path("allowed").asInt());
        assertEquals(-3, json.path("metrics").path("decisions").path("delta").path("blocked").asInt());
        assertTrue(json.path("insufficientData").asBoolean());
        assertEquals("adminconsole.diagnostics.deviceAnalysis.comparison.insufficientData",
                json.path("insufficientDataKey").asText());

        developerModeActive.set(false);
        assertEquals(403, send("GET", BASE + "/runs/" + run + "/comparison", null, TOKEN).status());
        assertEquals(403, send("GET", BASE + "/runs/" + run + "/timeline", null, TOKEN).status());
        assertEquals(403, send("GET", BASE + "/runs/" + run + "/summary", null, TOKEN).status());
        assertEquals(403, send("GET", BASE + "/runs/" + run + "/download", null, TOKEN).status());
        assertEquals(403, send("POST", BASE + "/runs/" + run + "/exceptions",
                "{\"target\":\"music.amazon.de\",\"eventSeq\":1}", TOKEN).status());
        developerModeActive.set(true);
    }

    @Test
    void downloadEndpointIsBoundedAuthenticatedNoStoreAndDeleteRunCleansUp() throws Exception {
        String run = startDefaultRun();
        clock.advanceSeconds(2);
        eventRecorder.recordDnsQuery("device-1", "music.amazon.de", "A", "request-handler");
        eventRecorder.recordFilterDecision("device-1", "music.amazon.de", "blocked", "pattern",
                "||music.amazon.de^", 7, "Ads", 3, null, "pattern");
        HttpResult added = send("POST", BASE + "/runs/" + run + "/markers",
                "{\"label\":\"Wiedergabestart\"}", TOKEN);
        assertEquals(200, added.status(), added.body());

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + BASE + "/runs/" + run + "/download"))
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer " + TOKEN)
                .GET()
                .build();
        HttpResponse<byte[]> response = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()
                .send(request, HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, response.statusCode());
        assertEquals("application/json; charset=utf-8", response.headers().firstValue("Content-Type").orElse(""));
        assertTrue(response.headers().firstValue("Content-Disposition").orElse("").startsWith("attachment; filename=\"device-analysis-"));
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElse(""));
        assertEquals("nosniff", response.headers().firstValue("X-Content-Type-Options").orElse(""));
        assertTrue(response.body().length <= DeviceAnalysisService.MAX_EXPORT_BYTES);
        JsonNode doc = mapper.readTree(response.body());
        assertEquals("eblocker-device-analysis", doc.path("format").asText());
        assertEquals(3, doc.path("includedEventCount").asInt());
        assertTrue(doc.path("events").isArray());
        assertEquals(400, send("GET", BASE + "/runs/" + run + "/download?x=1", null, TOKEN).status());
        assertEquals(404, send("GET", BASE + "/runs/run-00000000000000000000ffff/download", null, TOKEN).status());

        HttpResult deleted = send("DELETE", BASE + "/runs/" + run, null, TOKEN);
        assertEquals(204, deleted.status(), deleted.body());
        assertEquals(404, send("GET", BASE + "/runs/" + run, null, TOKEN).status());
        assertEquals(404, send("GET", BASE + "/runs/" + run + "/timeline", null, TOKEN).status());
        try (Jedis jedis = pool.getResource()) {
            assertNull(jedis.get("analysis:run:" + run));
            assertNull(jedis.get("analysis:run:" + run + ":events"));
            assertNull(jedis.get("analysis:run:" + run + ":markers"));
        }
        String audit = send("GET", BASE + "/audit?limit=200", null, TOKEN).body();
        assertTrue(audit.contains("DELETE"));
        assertFalse(audit.contains("music.amazon.de"));

        // delete is size-guarded
        String run2 = startDefaultRun();
        HttpResult oversizedDelete = send("DELETE", BASE + "/runs/" + run2,
                "{\"x\":\"" + "a".repeat(70_000) + "\"}", TOKEN);
        assertEquals(413, oversizedDelete.status(), oversizedDelete.body());
    }

    @Test
    void deleteRejectsOtherToolsWhileActiveOrFinishedAndKeepsTheirJobTracked() throws Exception {
        HttpResult started = send("POST", BASE + "/runs", "{\"tool\":\"SYSTEM_INFO\"}", TOKEN);
        assertEquals(200, started.status(), started.body());
        String runId = mapper.readTree(started.body()).path("id").asText();
        HttpResult rejected = send("DELETE", BASE + "/runs/" + runId, null, TOKEN);
        assertEquals(400, rejected.status(), rejected.body());
        assertTrue(rejected.body().contains("adminconsole.diagnostics.error.invalidTool"));
        HttpResult stillThere = send("GET", BASE + "/runs/" + runId, null, TOKEN);
        assertEquals(200, stillThere.status(), stillThere.body());
        assertEquals("RUNNING", mapper.readTree(stillThere.body()).path("state").asText());
        assertEquals(200, send("POST", BASE + "/runs/" + runId + "/cancel", null, TOKEN).status());
        HttpResult finishedRejected = send("DELETE", BASE + "/runs/" + runId, null, TOKEN);
        assertEquals(400, finishedRejected.status(), finishedRejected.body());
        assertTrue(finishedRejected.body().contains("adminconsole.diagnostics.error.invalidTool"));
        assertEquals("CANCELLED", mapper.readTree(send("GET", BASE + "/runs/" + runId, null, TOKEN).body())
                .path("state").asText());
    }

    @Test
    void expiredRunTtlReturns404ForNewEndpointsAndRemovesSubKeys() throws Exception {
        String run = startDefaultRun();
        clock.advanceSeconds(2);
        eventRecorder.recordDnsQuery("device-1", "music.amazon.de", "A", "request-handler");
        assertEquals(200, send("POST", BASE + "/runs/" + run + "/end", null, TOKEN).status());
        clock.advanceSeconds(3600 + 600 + 10);
        assertEquals(404, send("GET", BASE + "/runs/" + run + "/timeline", null, TOKEN).status());
        assertEquals(404, send("GET", BASE + "/runs/" + run + "/summary", null, TOKEN).status());
        assertEquals(404, send("GET", BASE + "/runs/" + run + "/comparison", null, TOKEN).status());
        assertEquals(404, send("DELETE", BASE + "/runs/" + run, null, TOKEN).status());
        try (Jedis jedis = pool.getResource()) {
            assertNull(jedis.get("analysis:run:" + run));
            assertNull(jedis.get("analysis:run:" + run + ":events"));
        }
    }

    private void assertNoRawJackson(String body) {
        assertFalse(body.contains("Cannot deserialize"), body);
        assertFalse(body.contains("java.lang"), body);
        assertFalse(body.contains("Jackson"), body);
        assertFalse(body.contains("StreamReadFeature"), body);
        assertFalse(body.contains("line: 1"), body);
        assertFalse(body.contains("Unrecognized token"), body);
        assertFalse(body.contains("Unexpected character"), body);
        assertFalse(body.contains("Trailing token"), body);
        assertFalse(body.contains("MismatchedInputException"), body);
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

    private static final class ControllableExecutor implements java.util.concurrent.Executor {
        private boolean hold;
        private final List<Runnable> queue = new java.util.ArrayList<>();

        void hold(boolean hold) {
            this.hold = hold;
        }

        int queuedCount() {
            return queue.size();
        }

        void runAll() {
            while (!queue.isEmpty()) {
                queue.remove(0).run();
            }
        }

        @Override
        public void execute(Runnable command) {
            if (hold) {
                queue.add(command);
            } else {
                command.run();
            }
        }
    }
}
