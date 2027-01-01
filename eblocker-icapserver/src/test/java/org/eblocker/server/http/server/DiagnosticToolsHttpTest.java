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
import org.eblocker.server.common.recorder.DeviceEventRecorder;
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

class DiagnosticToolsHttpTest {

    private static final String BASE = "/api/adminconsole/diagnostic-tools";
    private static final String TOKEN = "admin-token";
    private static final Set<String> DEVICES = Set.of("device-1", "device-2", "device-3");

    private static TestRedisServer redisServer;
    private static JedisPool pool;

    private Instant now;
    private MutableClock clock;
    private AtomicBoolean developerModeActive;
    private DiagnosticToolRegistry registry;
    private DiagnosticRunService runService;
    private DeviceEventRecorder eventRecorder;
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
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        DiagnosticRunStore store = new DiagnosticRunStore(pool, mapper);
        DiagnosticAuditStore auditStore = new DiagnosticAuditStore(pool, mapper, clock, 200, 86400L);
        DeviceService deviceService = mock(DeviceService.class);
        when(deviceService.getDeviceById(anyString())).thenAnswer(invocation ->
                DEVICES.contains(invocation.getArgument(0)) ? new Device() : null);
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
        DiagnosticToolsController controller = new DiagnosticToolsControllerImpl(
                modeService, registry, runService);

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

    @Test
    void routesAreRegisteredBeforeStaticCatchAllAndMethodBound() {
        RouteMapping mapping = server.getWebServer().buildRouteMapping();
        List<Route> getRoutes = mapping.getRoutesFor(HttpMethod.GET);
        assertFalse(getRoutes.isEmpty());
        assertEquals("static.route", getRoutes.get(getRoutes.size() - 1).getName());

        List<String> diagnosticGetNames = List.of(
                "adminconsole.diagnosticTools.tools.route",
                "adminconsole.diagnosticTools.runs.get.route",
                "adminconsole.diagnosticTools.runs.one.route",
                "adminconsole.diagnosticTools.runs.markers.get.route",
                "adminconsole.diagnosticTools.runs.events.route",
                "adminconsole.diagnosticTools.audit.route");
        int staticIndex = getRoutes.size() - 1;
        for (String name : diagnosticGetNames) {
            Route route = mapping.getNamedRoute(name, HttpMethod.GET);
            assertNotNull(route, "missing route " + name);
            assertTrue(getRoutes.indexOf(route) >= 0 && getRoutes.indexOf(route) < staticIndex,
                    "route must be registered before static catch-all: " + name);
        }
        assertNotNull(mapping.getNamedRoute("adminconsole.diagnosticTools.runs.start.route", HttpMethod.POST));
        assertNotNull(mapping.getNamedRoute("adminconsole.diagnosticTools.runs.end.route", HttpMethod.POST));
        assertNotNull(mapping.getNamedRoute("adminconsole.diagnosticTools.runs.cancel.route", HttpMethod.POST));
        assertNotNull(mapping.getNamedRoute("adminconsole.diagnosticTools.runs.markers.add.route", HttpMethod.POST));

        assertEquals("/api/adminconsole/diagnostic-tools/runs/{id}/markers",
                mapping.getNamedRoute("adminconsole.diagnosticTools.runs.markers.add.route", HttpMethod.POST)
                        .getPattern());
        assertEquals("/api/adminconsole/diagnostic-tools/audit",
                mapping.getNamedRoute("adminconsole.diagnosticTools.audit.route", HttpMethod.GET).getPattern());

        assertEquals(List.of(HttpMethod.GET, HttpMethod.POST),
                mapping.getAllowedMethods(BASE + "/runs"));
        assertEquals(List.of(HttpMethod.POST),
                mapping.getAllowedMethods(BASE + "/runs/run-1/end"));
        assertEquals(List.of(HttpMethod.POST),
                mapping.getAllowedMethods(BASE + "/runs/run-1/cancel"));
        assertEquals(List.of(HttpMethod.GET, HttpMethod.POST),
                mapping.getAllowedMethods(BASE + "/runs/run-1/markers"));
        assertEquals(List.of(HttpMethod.GET), mapping.getAllowedMethods(BASE + "/runs/run-1/events"));
        assertEquals("/api/adminconsole/diagnostic-tools/runs/{id}/events",
                mapping.getNamedRoute("adminconsole.diagnosticTools.runs.events.route", HttpMethod.GET)
                        .getPattern());
        assertEquals(List.of(HttpMethod.GET), mapping.getAllowedMethods(BASE + "/audit"));
        assertFalse(mapping.getAllowedMethods(BASE + "/runs").contains(HttpMethod.DELETE));
        assertFalse(mapping.getAllowedMethods(BASE + "/audit").contains(HttpMethod.POST));
    }

    @Test
    void unauthenticatedRequestsReturn401ForAllRoutes() throws Exception {
        String[][] routes = {
                { "GET", BASE + "/tools" },
                { "GET", BASE + "/runs" },
                { "POST", BASE + "/runs" },
                { "GET", BASE + "/runs/run-000000000000000000000000" },
                { "POST", BASE + "/runs/run-000000000000000000000000/end" },
                { "POST", BASE + "/runs/run-000000000000000000000000/cancel" },
                { "GET", BASE + "/runs/run-000000000000000000000000/markers" },
                { "POST", BASE + "/runs/run-000000000000000000000000/markers" },
                { "GET", BASE + "/runs/run-000000000000000000000000/events" },
                { "GET", BASE + "/audit" }
        };
        for (String[] route : routes) {
            HttpResult result = send(route[0], route[1], "POST".equals(route[0]) ? "{}" : null, null);
            assertEquals(401, result.status, route[0] + " " + route[1] + " -> " + result.body());
            assertTrue(result.body().contains("error.token.none"), result.body());
        }
    }

    @Test
    void developerModeInactiveAllowsRegistryAndEveryoneToolsButBlocksDeveloperTools() throws Exception {
        developerModeActive.set(false);

        HttpResult tools = send("GET", BASE + "/tools", null, TOKEN);
        assertEquals(200, tools.status, tools.body());
        assertTrue(tools.body().contains("\"DEVICE_ANALYSIS\""), tools.body());
        assertTrue(tools.body().contains("\"DOCTOR_DIAGNOSIS\""), tools.body());

        HttpResult runs = send("GET", BASE + "/runs?active=true", null, TOKEN);
        assertEquals(200, runs.status, runs.body());
        assertTrue(runs.body().contains("\"active\""), runs.body());

        HttpResult audit = send("GET", BASE + "/audit", null, TOKEN);
        assertEquals(403, audit.status, audit.body());
        assertTrue(audit.body().contains("adminconsole.developer.error.inactive"), audit.body());

        for (String tool : List.of("DEVICE_ANALYSIS", "TOR_PROBE", "PING", "SYSTEM_INFO")) {
            String body = "{\"tool\":\"" + tool + "\""
                    + ("DEVICE_ANALYSIS".equals(tool) || "TOR_PROBE".equals(tool) ? ",\"deviceId\":\"device-1\"" : "")
                    + "}";
            HttpResult result = send("POST", BASE + "/runs", body, TOKEN);
            assertEquals(403, result.status, tool + " -> " + result.body());
            assertTrue(result.body().contains("adminconsole.developer.error.inactive"), result.body());
        }

        HttpResult doctor = send("POST", BASE + "/runs", "{\"tool\":\"DOCTOR_DIAGNOSIS\"}", TOKEN);
        assertEquals(200, doctor.status, doctor.body());
        JsonNode doctorJson = new ObjectMapper().readTree(doctor.body());
        String doctorId = doctorJson.get("id").asText();
        assertEquals("RUNNING", doctorJson.get("state").asText());
        assertEquals("DOCTOR_DIAGNOSIS", doctorJson.get("tool").asText());
        assertEquals(30L, doctorJson.get("maxDuration").asLong());

        assertEquals(200, send("GET", BASE + "/runs/" + doctorId, null, TOKEN).status);
        assertEquals(200, send("POST", BASE + "/runs/" + doctorId + "/end", null, TOKEN).status);
        HttpResult marker = send("POST", BASE + "/runs/" + doctorId + "/markers", "{\"label\":\"playback\"}", TOKEN);
        assertEquals(200, marker.status, marker.body());
        assertEquals(200, send("GET", BASE + "/runs/" + doctorId + "/markers", null, TOKEN).status);
    }

    @Test
    void validRunLifecycleMarkersConflictAndAuditApi() throws Exception {
        HttpResult tools = send("GET", BASE + "/tools", null, TOKEN);
        assertEquals(200, tools.status, tools.body());
        JsonNode toolsJson = new ObjectMapper().readTree(tools.body());
        assertEquals(11, toolsJson.size());
        assertTrue(tools.body().contains("adminconsole.diagnostics.tools.deviceAnalysis.name"), tools.body());

        String startBody = "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\","
                + "\"params\":{\"preset\":\"1h\",\"compare\":\"previous\",\"unit\":\"auto\"},"
                + "\"origin\":{\"view\":\"statistics:dns\","
                + "\"url\":\"/developer?tab=statistics&view=dns&preset=1h\"}}";
        HttpResult start = send("POST", BASE + "/runs", startBody, TOKEN);
        assertEquals(200, start.status, start.body());
        assertNoRawJackson(start.body());
        JsonNode run = new ObjectMapper().readTree(start.body());
        String runId = run.get("id").asText();
        assertTrue(runId.matches("run-[0-9a-f]{24}"), runId);
        assertEquals("DEVICE_ANALYSIS", run.get("tool").asText());
        assertEquals("RUNNING", run.get("state").asText());
        assertEquals("device-1", run.get("deviceId").asText());
        assertEquals(1800L, run.get("maxDuration").asLong());
        assertEquals(now.plusSeconds(600).toString(), run.get("endsAt").asText());
        assertEquals(0, run.get("progress").get("events").asInt());
        assertEquals(0, run.get("progress").get("dropped").asInt());
        JsonNode context = run.get("context");
        assertEquals(now.minus(Duration.ofHours(1)).toString(), context.get("from").asText());
        assertEquals(now.toString(), context.get("to").asText());
        assertEquals(now.minus(Duration.ofHours(2)).toString(), context.get("compareFrom").asText());
        assertEquals(now.minus(Duration.ofHours(1)).toString(), context.get("compareTo").asText());
        assertEquals(15L, context.get("bucketSeconds").asLong());
        assertEquals("Europe/Berlin", context.get("timezone").asText());
        assertEquals("device-1", context.get("deviceId").asText());
        assertEquals(now.minus(Duration.ofDays(7)).toString(), context.get("captureStart").asText());
        assertEquals(now.minus(Duration.ofDays(3)).toString(), context.get("bootTime").asText());
        assertEquals("window", context.get("scope").asText());
        assertTrue(context.get("sources").isArray());
        assertEquals(0, context.get("sources").size());
        assertEquals("statistics:dns", run.get("origin").get("view").asText());
        assertEquals("/developer?tab=statistics&view=dns&preset=1h", run.get("origin").get("url").asText());

        HttpResult active = send("GET", BASE + "/runs?active=true", null, TOKEN);
        assertEquals(200, active.status, active.body());
        assertTrue(active.body().contains(runId), active.body());
        HttpResult fetched = send("GET", BASE + "/runs/" + runId, null, TOKEN);
        assertEquals(200, fetched.status, fetched.body());
        assertEquals(runId, new ObjectMapper().readTree(fetched.body()).get("id").asText());

        HttpResult conflict = send("POST", BASE + "/runs",
                "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\"}", TOKEN);
        assertEquals(409, conflict.status, conflict.body());
        JsonNode conflictJson = new ObjectMapper().readTree(conflict.body());
        assertEquals("adminconsole.diagnostics.error.conflictActiveDevice", conflictJson.get("error").asText());
        assertEquals(runId, conflictJson.get("activeRunId").asText());
        assertEquals("device", conflictJson.get("reason").asText());

        HttpResult marker = send("POST", BASE + "/runs/" + runId + "/markers",
                "{\"label\":\"SECRETMARKERLABEL\"}", TOKEN);
        assertEquals(200, marker.status, marker.body());
        JsonNode markerJson = new ObjectMapper().readTree(marker.body());
        assertEquals(runId, markerJson.get("run").get("id").asText());
        assertEquals(1, markerJson.get("markers").size());
        assertEquals("SECRETMARKERLABEL", markerJson.get("markers").get(0).get("label").asText());
        assertEquals(now.toString(), markerJson.get("markers").get(0).get("at").asText());

        HttpResult outOfRangeMarker = send("POST", BASE + "/runs/" + runId + "/markers",
                "{\"at\":\"" + now.minusSeconds(121).toString() + "\"}", TOKEN);
        assertEquals(400, outOfRangeMarker.status, outOfRangeMarker.body());
        assertTrue(outOfRangeMarker.body().contains("adminconsole.diagnostics.error.invalidMarker"),
                outOfRangeMarker.body());
        assertNoRawJackson(outOfRangeMarker.body());

        HttpResult listedMarkers = send("GET", BASE + "/runs/" + runId + "/markers", null, TOKEN);
        assertEquals(200, listedMarkers.status, listedMarkers.body());
        assertEquals(1, new ObjectMapper().readTree(listedMarkers.body()).get("markers").size());

        HttpResult ended = send("POST", BASE + "/runs/" + runId + "/end", null, TOKEN);
        assertEquals(200, ended.status, ended.body());
        assertEquals("COMPLETED", new ObjectMapper().readTree(ended.body()).get("state").asText());
        HttpResult cancelAfterEnd = send("POST", BASE + "/runs/" + runId + "/cancel", null, TOKEN);
        assertEquals(409, cancelAfterEnd.status, cancelAfterEnd.body());
        assertTrue(cancelAfterEnd.body().contains("adminconsole.diagnostics.error.invalidState"),
                cancelAfterEnd.body());

        HttpResult second = send("POST", BASE + "/runs",
                "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-2\"}", TOKEN);
        assertEquals(200, second.status, second.body());
        String secondId = new ObjectMapper().readTree(second.body()).get("id").asText();
        HttpResult cancelled = send("POST", BASE + "/runs/" + secondId + "/cancel", null, TOKEN);
        assertEquals(200, cancelled.status, cancelled.body());
        assertEquals("CANCELLED", new ObjectMapper().readTree(cancelled.body()).get("state").asText());

        HttpResult audit = send("GET", BASE + "/audit?limit=20", null, TOKEN);
        assertEquals(200, audit.status, audit.body());
        assertNoRawJackson(audit.body());
        JsonNode entries = new ObjectMapper().readTree(audit.body()).get("entries");
        assertTrue(entries.size() >= 5, audit.body());
        assertTrue(audit.body().contains("\"START\""), audit.body());
        assertTrue(audit.body().contains("\"MARKER\""), audit.body());
        assertTrue(audit.body().contains("\"END\""), audit.body());
        assertTrue(audit.body().contains("\"CANCEL\""), audit.body());
        assertTrue(audit.body().contains("\"admin\""), audit.body());
        assertTrue(audit.body().contains("\"adminconsole\""), audit.body());
        assertFalse(audit.body().contains("SECRETMARKERLABEL"), audit.body());
        assertFalse(audit.body().contains("/developer"), audit.body());
        assertFalse(audit.body().contains("preset"), audit.body());
        assertFalse(audit.body().contains("Europe/Berlin"), audit.body());
        assertFalse(audit.body().contains("127.0.0.1"), audit.body());
    }

    @Test
    void concurrencyLimitReturns409WithActiveRunId() throws Exception {
        HttpResult first = send("POST", BASE + "/runs",
                "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\"}", TOKEN);
        assertEquals(200, first.status, first.body());
        String firstId = new ObjectMapper().readTree(first.body()).get("id").asText();
        clock.advanceSeconds(1);
        HttpResult second = send("POST", BASE + "/runs",
                "{\"tool\":\"TOR_PROBE\",\"deviceId\":\"device-2\"}", TOKEN);
        assertEquals(200, second.status, second.body());
        HttpResult third = send("POST", BASE + "/runs",
                "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-3\"}", TOKEN);
        assertEquals(409, third.status, third.body());
        JsonNode conflict = new ObjectMapper().readTree(third.body());
        assertEquals("adminconsole.diagnostics.error.conflictMaxConcurrent", conflict.get("error").asText());
        assertEquals(firstId, conflict.get("activeRunId").asText());
        assertEquals("maxConcurrent", conflict.get("reason").asText());
    }

    @Test
    void strictJsonErrorsUnknownRunsAndBodyLimitAreMappedWithoutRawJackson() throws Exception {
        String[][] invalidStartBodies = {
                { "", "adminconsole.diagnostics.error.invalidRequest" },
                { "{bad", "adminconsole.diagnostics.error.invalidRequest" },
                { "[]", "adminconsole.diagnostics.error.invalidRequest" },
                { "null", "adminconsole.diagnostics.error.invalidRequest" },
                { "\"text\"", "adminconsole.diagnostics.error.invalidRequest" },
                { "{\"tool\":\"DEVICE_ANALYSIS\"} trailing", "adminconsole.diagnostics.error.invalidRequest" },
                { "{}", "adminconsole.diagnostics.error.invalidTool" },
                { "{\"tool\":123}", "adminconsole.diagnostics.error.invalidTool" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":123}", "adminconsole.diagnostics.error.invalidDevice" },
                { "{\"tool\":\"DEVICE_ANALYSIS\"}", "adminconsole.diagnostics.error.deviceRequired" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"missing\"}", "adminconsole.diagnostics.error.invalidDevice" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\",\"params\":[]}",
                        "adminconsole.diagnostics.error.invalidParams" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\",\"params\":{\"preset\":42}}",
                        "adminconsole.diagnostics.error.invalidParams" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\",\"params\":{\"preset\":\"30d\"}}",
                        "adminconsole.diagnostics.error.invalidContext" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\",\"params\":{\"durationSeconds\":1801}}",
                        "adminconsole.diagnostics.error.invalidParams" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\",\"origin\":[]}",
                        "adminconsole.diagnostics.error.invalidOrigin" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\",\"origin\":{\"view\":123}}",
                        "adminconsole.diagnostics.error.invalidOrigin" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\",\"origin\":{\"view\":\"statistics:dns\",\"url\":\"https://evil.example/\"}}",
                        "adminconsole.diagnostics.error.invalidOrigin" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\",\"origin\":{\"view\":\"statistics:dns\",\"url\":\"/developer/../admin\"}}",
                        "adminconsole.diagnostics.error.invalidOrigin" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\",\"unknown\":true}",
                        "adminconsole.diagnostics.error.invalidRequest" },
                { "{\"tool\":\"DOCTOR_DIAGNOSIS\",\"tool\":\"PING\"}",
                        "adminconsole.diagnostics.error.invalidRequest" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\",\"origin\":{\"view\":\"statistics:dns\",\"extra\":1}}",
                        "adminconsole.diagnostics.error.invalidOrigin" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\",\"origin\":{\"view\":\"statistics:dns\",\"view\":\"other\"}}",
                        "adminconsole.diagnostics.error.invalidRequest" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\",\"origin\":{\"view\":\"statistics:dns\",\"url\":\"/developer?token=secret\"}}",
                        "adminconsole.diagnostics.error.invalidOrigin" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\",\"origin\":{\"view\":\"statistics:dns\",\"url\":\"/developer?deviceId=bad%20id\"}}",
                        "adminconsole.diagnostics.error.invalidOrigin" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\",\"origin\":{\"view\":\"statistics:dns\",\"url\":\"/developer?preset=30d\"}}",
                        "adminconsole.diagnostics.error.invalidOrigin" },
                { "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\",\"origin\":{\"view\":\"statistics:dns\",\"url\":\"/developer?from=not-a-date\"}}",
                        "adminconsole.diagnostics.error.invalidOrigin" }
        };
        for (String[] entry : invalidStartBodies) {
            HttpResult result = send("POST", BASE + "/runs", entry[0], TOKEN);
            assertEquals(400, result.status, entry[0] + " -> " + result.body());
            assertTrue(result.body().contains(entry[1]), entry[0] + " -> " + result.body());
            assertNoRawJackson(result.body());
        }

        HttpResult unknownTool = send("POST", BASE + "/runs", "{\"tool\":\"UNKNOWN\"}", TOKEN);
        assertEquals(404, unknownTool.status, unknownTool.body());
        assertTrue(unknownTool.body().contains("adminconsole.diagnostics.error.toolNotFound"), unknownTool.body());
        assertNoRawJackson(unknownTool.body());

        HttpResult unknownRun = send("GET", BASE + "/runs/run-000000000000000000000000", null, TOKEN);
        assertEquals(404, unknownRun.status, unknownRun.body());
        assertTrue(unknownRun.body().contains("adminconsole.diagnostics.error.notFound"), unknownRun.body());
        HttpResult invalidRunId = send("GET", BASE + "/runs/not-a-run", null, TOKEN);
        assertEquals(404, invalidRunId.status, invalidRunId.body());
        assertNoRawJackson(invalidRunId.body());
        HttpResult unknownRunEnd = send("POST", BASE + "/runs/run-000000000000000000000000/end", null, TOKEN);
        assertEquals(404, unknownRunEnd.status, unknownRunEnd.body());
        HttpResult unknownRunMarkers = send("GET", BASE + "/runs/run-000000000000000000000000/markers", null, TOKEN);
        assertEquals(404, unknownRunMarkers.status, unknownRunMarkers.body());

        HttpResult validRun = send("POST", BASE + "/runs",
                "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\"}", TOKEN);
        assertEquals(200, validRun.status, validRun.body());
        String runId = new ObjectMapper().readTree(validRun.body()).get("id").asText();
        String[][] invalidMarkerBodies = {
                { "", "adminconsole.diagnostics.error.invalidRequest" },
                { "{bad", "adminconsole.diagnostics.error.invalidRequest" },
                { "[]", "adminconsole.diagnostics.error.invalidRequest" },
                { "{\"at\":\"2026-12-31T09:00:00Z\"} trailing", "adminconsole.diagnostics.error.invalidRequest" },
                { "{\"at\":123}", "adminconsole.diagnostics.error.invalidMarker" },
                { "{\"label\":123}", "adminconsole.diagnostics.error.invalidMarker" },
                { "{\"at\":\"not-a-date\"}", "adminconsole.diagnostics.error.invalidMarker" },
                { "{\"at\":\"2027-01-01T00:00:00Z\"}", "adminconsole.diagnostics.error.invalidMarker" },
                { "{\"label\":\"x\",\"extra\":1}", "adminconsole.diagnostics.error.invalidRequest" },
                { "{\"label\":\"a\",\"label\":\"b\"}", "adminconsole.diagnostics.error.invalidRequest" }
        };
        for (String[] entry : invalidMarkerBodies) {
            HttpResult result = send("POST", BASE + "/runs/" + runId + "/markers", entry[0], TOKEN);
            assertEquals(400, result.status, entry[0] + " -> " + result.body());
            assertTrue(result.body().contains(entry[1]), entry[0] + " -> " + result.body());
            assertNoRawJackson(result.body());
        }

        String largeBody = "{\"tool\":\"DOCTOR_DIAGNOSIS\",\"padding\":\"" + "a".repeat(70_000) + "\"}";
        HttpResult tooLarge = send("POST", BASE + "/runs", largeBody, TOKEN);
        assertEquals(413, tooLarge.status, tooLarge.body());
        assertTrue(tooLarge.body().contains("adminconsole.diagnostics.error.bodyTooLarge"), tooLarge.body());
        assertNoRawJackson(tooLarge.body());

        HttpResult invalidQuery = send("GET", BASE + "/runs?limit=abc", null, TOKEN);
        assertEquals(400, invalidQuery.status, invalidQuery.body());
        assertTrue(invalidQuery.body().contains("adminconsole.diagnostics.error.invalidRequest"), invalidQuery.body());
        assertNoRawJackson(invalidQuery.body());
    }

    @Test
    void eventsEndpointPagesFiltersReportsMissingStagesAndEnforcesErrors() throws Exception {
        HttpResult start = send("POST", BASE + "/runs",
                "{\"tool\":\"DEVICE_ANALYSIS\",\"deviceId\":\"device-1\"}", TOKEN);
        assertEquals(200, start.status, start.body());
        String runId = new ObjectMapper().readTree(start.body()).get("id").asText();

        eventRecorder.recordDnsQuery("device-1", "Example.COM", "A", "request-handler");
        eventRecorder.recordFilterDecision("device-1", "example.com", "blocked", "pattern",
                "||example.com^", 7, "Ads", 3, null, "pattern");
        eventRecorder.recordDnsQuery("device-2", "unrelated.example", "A", "request-handler");
        eventRecorder.recordAbort("device-1", "example.com", "timeout", "icap");
        HttpResult marker = send("POST", BASE + "/runs/" + runId + "/markers",
                "{\"label\":\"SECRET_MARKER_LABEL\"}", TOKEN);
        assertEquals(200, marker.status, marker.body());

        HttpResult progress = send("GET", BASE + "/runs/" + runId, null, TOKEN);
        assertEquals(200, progress.status, progress.body());
        JsonNode progressJson = new ObjectMapper().readTree(progress.body()).get("progress");
        assertEquals(4, progressJson.get("events").asInt());
        assertEquals(0, progressJson.get("dropped").asInt());

        HttpResult page1 = send("GET", BASE + "/runs/" + runId + "/events?limit=2", null, TOKEN);
        assertEquals(200, page1.status, page1.body());
        assertNoRawJackson(page1.body());
        JsonNode page1Json = new ObjectMapper().readTree(page1.body());
        assertEquals(runId, page1Json.get("runId").asText());
        assertNotNull(page1Json.get("context"));
        assertEquals(2, page1Json.get("events").size());
        assertTrue(page1Json.get("hasMore").asBoolean());
        assertEquals(2L, page1Json.get("nextAfterSeq").asLong());
        assertEquals(0, page1Json.get("dropped").asInt());
        assertEquals(1L, page1Json.get("events").get(0).get("seq").asLong());
        assertTrue(page1Json.get("events").get(0).get("ts").isTextual());
        assertTrue(page1Json.get("events").get(0).get("ts").asText().endsWith("Z"));
        assertEquals("DNS_QUERY", page1Json.get("events").get(0).get("stage").asText());
        assertEquals("example.com", page1Json.get("events").get(0).get("domain").asText());
        assertFalse(page1.body().contains("SECRET_MARKER_LABEL"), page1.body());
        assertFalse(page1.body().contains("unrelated.example"), page1.body());
        assertFalse(page1.body().contains("https://"), page1.body());

        Map<String, String> availability = new java.util.HashMap<>();
        for (JsonNode entry : page1Json.get("availability")) {
            availability.put(entry.get("stage").asText(), entry.get("availability").asText());
        }
        assertEquals("measured", availability.get("DNS_QUERY"));
        assertEquals("measured", availability.get("FILTER_DECISION"));
        assertEquals("not_instrumented", availability.get("DNS_CNAME"));
        assertEquals("not_instrumented", availability.get("QUIC"));
        assertEquals("not_instrumented", availability.get("TLS_HANDSHAKE"));

        HttpResult page2 = send("GET", BASE + "/runs/" + runId + "/events?afterSeq=2&limit=2", null, TOKEN);
        assertEquals(200, page2.status, page2.body());
        JsonNode page2Json = new ObjectMapper().readTree(page2.body());
        assertEquals(2, page2Json.get("events").size());
        assertEquals(3L, page2Json.get("events").get(0).get("seq").asLong());
        assertEquals(4L, page2Json.get("events").get(1).get("seq").asLong());
        assertFalse(page2Json.get("hasMore").asBoolean());
        assertFalse(page2Json.has("nextAfterSeq"));

        HttpResult decisions = send("GET", BASE + "/runs/" + runId + "/events?stage=FILTER_DECISION", null, TOKEN);
        assertEquals(200, decisions.status, decisions.body());
        JsonNode decisionsJson = new ObjectMapper().readTree(decisions.body());
        assertEquals(1, decisionsJson.get("events").size());
        JsonNode rule = decisionsJson.get("events").get(0).get("rule");
        assertEquals("||example.com^", rule.get("ruleId").asText());
        assertEquals(7, rule.get("listId").asInt());
        assertEquals(3, rule.get("profileId").asInt());

        HttpResult domainFilter = send("GET", BASE + "/runs/" + runId + "/events?domain=EXAMPLE.COM", null, TOKEN);
        assertEquals(200, domainFilter.status, domainFilter.body());
        assertEquals(3, new ObjectMapper().readTree(domainFilter.body()).get("events").size());

        HttpResult unknown = send("GET", BASE + "/runs/run-000000000000000000000000/events", null, TOKEN);
        assertEquals(404, unknown.status, unknown.body());
        assertTrue(unknown.body().contains("adminconsole.diagnostics.error.notFound"), unknown.body());

        String[][] invalidQueries = {
                { "unknown=1" },
                { "afterSeq=abc" }, { "afterSeq=-1" }, { "afterSeq=" },
                { "afterSeq=1&afterSeq=2" }, { "afterSeq=%2B1" },
                { "stage=UNKNOWN" }, { "stage=" }, { "stage=dns_query" },
                { "stage=DNS_QUERY&stage=ABORT" },
                { "domain=" }, { "domain=bad%20domain" }, { "domain=https%3A%2F%2Fexample.com" },
                { "limit=0" }, { "limit=501" }, { "limit=abc" }, { "limit=" },
                { "limit=1&limit=2" }, { "limit=%2B5" }
        };
        for (String[] query : invalidQueries) {
            HttpResult bad = send("GET", BASE + "/runs/" + runId + "/events?" + query[0], null, TOKEN);
            assertEquals(400, bad.status, query[0] + " -> " + bad.body());
            assertTrue(bad.body().contains("adminconsole.diagnostics.error.invalidRequest"), bad.body());
            assertNoRawJackson(bad.body());
        }

        developerModeActive.set(false);
        HttpResult inactive = send("GET", BASE + "/runs/" + runId + "/events", null, TOKEN);
        assertEquals(403, inactive.status, inactive.body());
        assertTrue(inactive.body().contains("adminconsole.developer.error.inactive"), inactive.body());
        developerModeActive.set(true);

        HttpResult doctor = send("POST", BASE + "/runs", "{\"tool\":\"DOCTOR_DIAGNOSIS\"}", TOKEN);
        assertEquals(200, doctor.status, doctor.body());
        String doctorId = new ObjectMapper().readTree(doctor.body()).get("id").asText();
        HttpResult doctorMarker = send("POST", BASE + "/runs/" + doctorId + "/markers",
                "{\"label\":\"ignored-for-events\"}", TOKEN);
        assertEquals(200, doctorMarker.status, doctorMarker.body());
        HttpResult doctorRun = send("GET", BASE + "/runs/" + doctorId, null, TOKEN);
        assertEquals(0, new ObjectMapper().readTree(doctorRun.body()).get("progress").get("events").asInt());
        HttpResult doctorEvents = send("GET", BASE + "/runs/" + doctorId + "/events", null, TOKEN);
        assertEquals(200, doctorEvents.status, doctorEvents.body());
        JsonNode doctorJson = new ObjectMapper().readTree(doctorEvents.body());
        assertEquals(0, doctorJson.get("events").size());
        assertEquals(0, doctorJson.get("availability").size());
        assertEquals(0, doctorJson.get("dropped").asInt());
        try (Jedis jedis = pool.getResource()) {
            assertNull(jedis.get("analysis:run:" + doctorId + ":events"));
        }

        clock.advanceSeconds(5000);
        HttpResult pastTtl = send("GET", BASE + "/runs/" + runId + "/events", null, TOKEN);
        assertEquals(404, pastTtl.status, pastTtl.body());
        assertTrue(pastTtl.body().contains("adminconsole.diagnostics.error.notFound"), pastTtl.body());
        try (Jedis jedis = pool.getResource()) {
            assertNull(jedis.get("analysis:run:" + runId + ":events"));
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
}
