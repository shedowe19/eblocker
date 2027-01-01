package org.eblocker.server.http.server;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.netty.handler.codec.http.HttpMethod;
import org.eblocker.server.common.TestRedisServer;
import org.eblocker.server.common.analysis.AnalysisWindow;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.DoctorDiagnosisResult;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.network.TorController;
import org.eblocker.server.common.network.unix.EblockerDnsServer;
import org.eblocker.server.common.recorder.DeviceEventRecorder;
import org.eblocker.server.common.recorder.DomainRequestRecorder;
import org.eblocker.server.common.squid.SquidWarningService;
import org.eblocker.server.common.status.StartupStatusReporter;
import org.eblocker.server.common.tor.TorControlClient;
import org.eblocker.server.common.tor.TorDeviceLeakProbeService;
import org.eblocker.server.common.tor.TorDisturbanceRing;
import org.eblocker.server.common.tor.TorGeoIpDatabase;
import org.eblocker.server.common.tor.TorPathProbeService;
import org.eblocker.server.common.tor.TorProbeHistory;
import org.eblocker.server.common.tor.TorProbeService;
import org.eblocker.server.common.tor.TorStatusResponse;
import org.eblocker.server.common.tor.TorStatusService;
import org.eblocker.server.common.tor.TorStrictAbortVerifier;
import org.eblocker.server.common.tor.TorStrictModeService;
import org.eblocker.server.common.tor.TorTcpEgressProbeService;
import org.eblocker.server.common.tor.TorPathState;
import org.eblocker.server.http.controller.impl.AnonymousControllerImpl;
import org.eblocker.server.common.session.SessionStore;
import org.eblocker.server.common.page.PageContextStore;
import org.eblocker.server.common.service.FeatureServicePublisher;
import org.eblocker.server.http.service.AnonymousService;
import org.eblocker.server.http.controller.*;
import org.eblocker.server.http.controller.boot.DiagnosticsReportController;
import org.eblocker.server.http.controller.boot.SystemStatusController;
import org.eblocker.server.http.controller.impl.DiagnosticToolsControllerImpl;
import org.eblocker.server.http.controller.impl.DoctorControllerImpl;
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
import org.eblocker.server.http.web.RouteMapping;
import org.eblocker.server.http.web.WebServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TorDoctorHttpTest {

    private static final String STATUS = "/api/adminconsole/doctor/tor/status";
    private static final String PROBE_ALIAS = "/api/adminconsole/doctor/tools/tor-probe";
    private static final String RUNS = "/api/adminconsole/diagnostic-tools/runs";
    private static final String TOKEN = "admin-token";
    private static final Set<String> DEVICES = Set.of("device-1", "device-2");
    private static final ObjectMapper JSON = new ObjectMapper().registerModule(new JavaTimeModule());

    private static TestRedisServer redisServer;
    private static JedisPool pool;

    @TempDir
    Path tempDir;

    private MutableClock clock;
    private AtomicBoolean developerModeActive;
    private DeviceService deviceService;
    private TorControlClient torControl;
    private TorController torController;
    private EblockerDnsServer dnsServer;
    private TorDisturbanceRing ring;
    private TorStatusService torStatusService;
    private TorStrictModeService strictModeService;
    private TorTcpEgressProbeService tcpEgressProbeService;
    private TorDeviceLeakProbeService deviceLeakProbeService;
    private org.eblocker.server.common.diagnostics.DiagnosticRunService runService;
    private org.eblocker.server.common.diagnostics.DiagnosticAuditStore auditStore;
    private DoctorController doctorController;
    private DiagnosticToolsController diagnosticToolsController;
    private EblockerHttpsServer server;
    private WebServer.BoundConnector connector;
    private int port;
    private ExecutorService executor;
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
    void setUp() throws Exception {
        try (Jedis jedis = pool.getResource()) {
            jedis.flushAll();
        }
        clock = new MutableClock(Instant.parse("2037-01-01T10:00:00Z"));
        developerModeActive = new AtomicBoolean(true);
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        org.eblocker.server.common.diagnostics.DiagnosticRunStore store =
                new org.eblocker.server.common.diagnostics.DiagnosticRunStore(pool, mapper);
        auditStore = new org.eblocker.server.common.diagnostics.DiagnosticAuditStore(pool, mapper, clock, 200, 86400L);
        org.eblocker.server.common.diagnostics.DiagnosticToolRegistry registry =
                new org.eblocker.server.common.diagnostics.DiagnosticToolRegistry();
        device = new Device();
        device.setId("device-1");
        device.setName("Laptop");
        device.setEnabled(true);
        device.setUseAnonymizationService(true);
        device.setRouteThroughTor(true);
        deviceService = mock(DeviceService.class);
        when(deviceService.getDeviceById(anyString())).thenAnswer(invocation ->
                DEVICES.contains(invocation.getArgument(0)) ? device : null);
        DeveloperModeService modeService = mock(DeveloperModeService.class);
        when(modeService.isActive()).thenAnswer(inv -> developerModeActive.get());
        doAnswer(inv -> null).when(modeService).addTeardownListener(any(Runnable.class));
        AnalysisWindow analysisWindow = new AnalysisWindow(clock, () -> ZoneId.of("Europe/Berlin"),
                now -> now.minus(Duration.ofDays(7)),
                () -> clock.instant().minus(Duration.ofDays(3)),
                DEVICES::contains);
        runService = new org.eblocker.server.common.diagnostics.DiagnosticRunService(registry, store, analysisWindow,
                deviceService, modeService,
                new org.eblocker.server.common.diagnostics.DiagnosticRunAuditLog(), auditStore, null, clock,
                3600L, 2, 30L, 20, 120L, mock(java.util.concurrent.ScheduledExecutorService.class));

        torControl = mock(TorControlClient.class);
        torController = mock(TorController.class);
        dnsServer = mock(EblockerDnsServer.class);
        ring = mock(TorDisturbanceRing.class);
        Path v4 = tempDir.resolve("geoip");
        Files.writeString(v4, "3405803776,3405804031,DE\n");
        Path v6 = tempDir.resolve("geoip6");
        Files.writeString(v6, "2a02:8100::,2a02:8100:ffff:ffff:ffff:ffff:ffff:ffff,DE\n");
        TorGeoIpDatabase geoIp = new TorGeoIpDatabase(v4, v6);
        when(torControl.getConnectionState()).thenReturn(new org.eblocker.server.common.tor.TorControlConnectionState(
                true, true, clock.instant(), clock.instant(), clock.instant(), null, null, null, null));
        when(torControl.getBootstrapPhase()).thenReturn(Optional.of(
                new org.eblocker.server.common.tor.TorBootstrapPhase(
                        "NOTICE BOOTSTRAP PROGRESS=100 TAG=done SUMMARY=\"Done\"", "done", 100, "Done", null)));
        when(torControl.isCircuitEstablished()).thenReturn(Optional.of(Boolean.TRUE));
        when(torControl.getConf("StrictNodes")).thenReturn(
                new TorControlClient.ConfResult(true, true, "1"));
        when(torControl.getConf("ExitNodes")).thenReturn(
                new TorControlClient.ConfResult(true, true, "{de}"));
        when(torControl.getCircuits()).thenReturn(List.of(new org.eblocker.server.common.tor.TorCircuitInfo(
                "12", "BUILT", "$ABCDEF0123456789ABCDEF0123456789ABCDEF01~exit1",
                "ABCDEF0123456789ABCDEF0123456789ABCDEF01", "exit1", "GENERAL")));
        when(torControl.getRelayInfo("ABCDEF0123456789ABCDEF0123456789ABCDEF01")).thenReturn(Optional.of(
                new org.eblocker.server.common.tor.TorRelayInfo("exit1",
                        "ABCDEF0123456789ABCDEF0123456789ABCDEF01", "203.0.113.10")));
        when(torController.getCurrentExitNodeCountries()).thenReturn(Set.of("de"));
        when(dnsServer.getAssignedResolver("device-1")).thenReturn(null);
        when(dnsServer.getDefaultResolver()).thenReturn("tor");
        when(dnsServer.isEnabled()).thenReturn(true);
        when(ring.listRecent()).thenReturn(List.of());
        when(ring.getProcessStartAt()).thenReturn(Instant.parse("2037-01-01T09:00:00Z"));
        strictModeService = mock(TorStrictModeService.class);
        when(strictModeService.isReady()).thenReturn(true);
        when(strictModeService.getState()).thenReturn(TorPathState.ACTIVE);
        when(strictModeService.getAppliedState()).thenReturn(TorPathState.ACTIVE);
        when(strictModeService.isEnforcedFor("device-1")).thenReturn(false);
        when(strictModeService.getGeneration()).thenReturn(0L);
        when(strictModeService.isApplyFailed()).thenReturn(false);
        doAnswer(inv -> {
            Device target = inv.getArgument(0);
            boolean enabled = inv.getArgument(1);
            target.setTorStrictMode(enabled);
            when(strictModeService.isEnforcedFor(target.getId())).thenReturn(enabled
                    && target.isEnabled() && target.isUseAnonymizationService() && target.isRoutedThroughTor());
            return null;
        }).when(strictModeService).setStrictMode(any(Device.class), anyBoolean());
        tcpEgressProbeService = mock(TorTcpEgressProbeService.class);
        when(tcpEgressProbeService.isAvailable()).thenReturn(true);
        deviceLeakProbeService = mock(TorDeviceLeakProbeService.class);
        torStatusService = new TorStatusService(torControl, torController, geoIp, deviceService, dnsServer,
                ring, new TorProbeHistory(), clock, 3L, 9053, strictModeService,
                tcpEgressProbeService, deviceLeakProbeService);

        TorPathProbeService pathProbe = new TorPathProbeService(
                (name, type, timeout) -> "error: timeout",
                (target, p, family, timeout) -> "ipv4".equals(family)
                        ? new TorPathProbeService.TcpProbeResult(true, "direct", null)
                        : new TorPathProbeService.TcpProbeResult(false, "blocked", "refused"),
                (target, p, timeout) -> new TorPathProbeService.TcpProbeResult(false, "blocked", "timeout"),
                () -> true, 500, clock, "ipv4.eblocker.org", "ipv6.eblocker.org");
        TorStrictAbortVerifier verifier = new TorStrictAbortVerifier(new HttpFakeControl(clock), pathProbe, null,
                strictModeService, deviceLeakProbeService);
        TorProbeService probeService = new TorProbeService(torStatusService, pathProbe, verifier,
                new TorProbeHistory(), deviceService, clock, strictModeService, deviceLeakProbeService,
                tcpEgressProbeService);
        executor = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "tor-doctor-http-test");
            t.setDaemon(true);
            return t;
        });
        DeviceEventRecorder eventRecorder = mock(DeviceEventRecorder.class);
        DoctorService doctorService = mock(DoctorService.class);
        when(doctorService.runDiagnosis()).thenReturn(List.of(new DoctorDiagnosisResult(
                DoctorDiagnosisResult.Severity.GOOD, DoctorDiagnosisResult.Audience.EVERYONE,
                DoctorDiagnosisResult.Tag.ALL_DNS_SERVERS_GOOD, "ok")));
        org.eblocker.server.common.diagnostics.DoctorToolRunnerRegistrar registrar =
                new org.eblocker.server.common.diagnostics.DoctorToolRunnerRegistrar(
                        runService, mock(org.eblocker.server.common.developer.DeveloperPrivilegedService.class),
                        mock(org.eblocker.server.common.developer.DeveloperDnsQueryService.class), doctorService,
                        mock(DiagnosticsReportService.class), mock(RecordingService.class), deviceService,
                        mock(DomainRequestRecorder.class), mock(SquidWarningService.class), clock, 100, executor,
                        probeService, eventRecorder);
        registrar.init();

        diagnosticToolsController = new DiagnosticToolsControllerImpl(modeService, registry, runService);
        doctorController = new DoctorControllerImpl(doctorService, torStatusService);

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
                new AnonymousControllerImpl(mock(SessionStore.class), mock(PageContextStore.class),
                        deviceService, torController, mock(FeatureServicePublisher.class),
                        mock(AnonymousService.class), strictModeService, torStatusService),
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
                doctorController,
                diagnosticToolsController,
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
        if (executor != null) {
            executor.shutdownNow();
        }
        try (Jedis jedis = pool.getResource()) {
            jedis.flushAll();
        }
    }

    @Test
    void statusRouteIsGetOnlyBeforeCatchAllRequiresAuthValidatesQueryAndIgnoresDeveloperMode() throws Exception {
        RouteMapping mapping = server.getWebServer().buildRouteMapping();
        assertEquals(List.of(HttpMethod.GET), mapping.getAllowedMethods(STATUS));
        assertNotNull(mapping.getNamedRoute("adminconsole.doctor.tor.status.get", HttpMethod.GET));

        HttpResult unauth = send("GET", STATUS + "?deviceId=device-1", null, null);
        assertEquals(401, unauth.status, unauth.body());
        assertTrue(unauth.body().contains("error.token.none"));

        HttpResult missing = send("GET", STATUS, null, TOKEN);
        assertEquals(400, missing.status, missing.body());
        assertTrue(missing.body().contains("adminconsole.doctor.tor.error.invalidRequest"));

        for (String bad : List.of("?deviceId=device-1&unknown=1", "?deviceId=device-1&deviceId=device-2",
                "?deviceId=device%0A1")) {
            HttpResult result = send("GET", STATUS + bad, null, TOKEN);
            assertEquals(400, result.status, bad + " -> " + result.body());
            assertTrue(result.body().contains("adminconsole.doctor.tor.error.invalidRequest"), result.body());
        }
        HttpResult unknown = send("GET", STATUS + "?deviceId=device-x", null, TOKEN);
        assertEquals(400, unknown.status, unknown.body());
        assertTrue(unknown.body().contains("adminconsole.diagnostics.error.invalidDevice"));
        HttpResult badSyntax = send("GET", STATUS + "?deviceId=bad%2Fid", null, TOKEN);
        assertEquals(400, badSyntax.status, badSyntax.body());
        assertTrue(badSyntax.body().contains("adminconsole.diagnostics.error.invalidDevice"));

        developerModeActive.set(false);
        HttpResult ok = send("GET", STATUS + "?deviceId=device-1", null, TOKEN);
        assertEquals(200, ok.status, ok.body());
        JsonNode json = JSON.readTree(ok.body());
        assertEquals("device-1", json.get("deviceId").asText());
        assertEquals("ready", json.get("status").asText());
        assertTrue(json.get("device").get("usesTor").asBoolean());
        assertEquals("done", json.get("bootstrap").get("tag").asText());
        assertEquals(100, json.get("bootstrap").get("percentage").asInt());
        assertTrue(json.get("circuitEstablished").asBoolean());
        assertEquals("DE", json.get("exitNodes").get("actual").get("country").asText());
        assertEquals("local_geoip", json.get("exitNodes").get("actual").get("countrySource").asText());
        assertFalse(json.get("exitNodes").get("mismatch").asBoolean());
        assertFalse(json.get("latency").get("measured").asBoolean());
        assertEquals("adminconsole.doctor.tor.latency.notMeasured", json.get("latency").get("messageKey").asText());
        assertFalse(json.get("disturbance").get("hasDisturbance").asBoolean());
        assertEquals("sinceRestart", json.get("disturbance").get("sinceLabel").asText());
        assertEquals("tor", json.get("dnsPath").get("resolver").asText());
        assertTrue(json.get("dnsPath").get("overTor").asBoolean());
        assertEquals("tor_dns_port", json.get("dnsPath").get("steps").get(3).get("id").asText());
        assertFalse(json.get("strictMode").get("enforced").asBoolean());
        assertTrue(json.get("strictMode").get("supported").asBoolean());
        assertEquals("strict_disabled", json.get("strictMode").get("reason").asText());
        assertEquals("disabled", json.get("strictMode").get("state").asText());
        assertTrue(json.get("strictMode").get("plannedBlocks").isArray());
        assertEquals(0, json.get("strictMode").get("plannedBlocks").size());
        assertTrue(json.get("capabilities").get("strictModeEnforcement").asBoolean());
        assertFalse(json.get("capabilities").get("deviceBoundLeakProbe").asBoolean());
        assertTrue(json.get("capabilities").get("torTcpEgressProbe").asBoolean());
        assertTrue(json.get("notes").toString().contains("device_bound_probe_unavailable"));
        assertTrue(ok.body().contains("\"notes\":[\"tls_quic_bypass_not_inspected\",\"ipv6_not_carried_by_tor\",\"probes_host_scope_only\",\"device_bound_probe_unavailable\""));
        assertFalse(ok.body().contains("cookie"));
        assertFalse(ok.body().contains("AUTHENTICATE"));
    }

    @Test
    void statusForNonRoutedOrDisabledDeviceKeepsHonestActualReasonAndConfiguredIntent() throws Exception {
        device.setUseAnonymizationService(false);
        HttpResult disabled = send("GET", STATUS + "?deviceId=device-1", null, TOKEN);
        assertEquals(200, disabled.status, disabled.body());
        JsonNode disabledJson = JSON.readTree(disabled.body());
        assertEquals("tor_disabled", disabledJson.get("status").asText());
        JsonNode disabledExit = disabledJson.get("exitNodes");
        assertEquals("tor_disabled", disabledExit.get("actual").get("reason").asText(),
                "exitNodes.actual must not be overwritten to {} for disabled devices");
        assertFalse(disabledExit.get("actual").has("country"));
        assertFalse(disabledExit.get("actual").has("circuitId"));
        assertFalse(disabledExit.get("actual").has("exitAddress"));
        assertEquals("de", disabledExit.get("configuredCountries").get(0).asText(),
                "configured exit-country intent is still shown");
        assertFalse(disabledExit.has("mismatch"));
        assertTrue(disabledJson.get("warnings").toString().contains("tor_disabled"));

        device.setUseAnonymizationService(true);
        device.setRouteThroughTor(false);
        TorStatusService freshStatus = new TorStatusService(torControl, torController,
                new TorGeoIpDatabase(tempDir.resolve("missing-v4"), tempDir.resolve("missing-v6")),
                deviceService, dnsServer, ring, new TorProbeHistory(), clock, 3L, 9053);
        TorStatusResponse notRouted = freshStatus.getStatus("device-1");
        assertEquals("not_routed", notRouted.status);
        assertEquals("not_routed", notRouted.exitNodes.actual.reason);
        assertNull(notRouted.exitNodes.actual.circuitId);
        assertNull(notRouted.exitNodes.actual.country);
        assertEquals(java.util.List.of("de"), notRouted.exitNodes.configuredCountries);
        assertTrue(notRouted.warnings.contains("device_not_routed_through_tor"));
    }

    @Test
    void probeAliasRouteIsPostOnlyBeforeCatchAllGatedAndValidated() throws Exception {
        RouteMapping mapping = server.getWebServer().buildRouteMapping();
        assertEquals(List.of(HttpMethod.POST), mapping.getAllowedMethods(PROBE_ALIAS));
        assertNotNull(mapping.getNamedRoute("adminconsole.doctor.tools.torProbe.route", HttpMethod.POST));

        assertEquals(401, send("POST", PROBE_ALIAS, "{}", null).status);

        developerModeActive.set(false);
        HttpResult inactive = send("POST", PROBE_ALIAS, "{\"deviceId\":\"device-1\"}", TOKEN);
        assertEquals(403, inactive.status, inactive.body());
        assertTrue(inactive.body().contains("adminconsole.developer.error.inactive"));

        developerModeActive.set(true);
        for (String body : List.of(
                "not-json",
                "{\"deviceId\":\"device-1\",\"unknown\":1}",
                "{\"tool\":\"PING\",\"deviceId\":\"device-1\"}",
                "{\"deviceId\":\"device-1\",\"params\":{\"mode\":\"strict-abort\"}}",
                "{\"deviceId\":\"device-1\",\"params\":{\"mode\":\"strict-abort\",\"confirm\":false}}",
                "{\"deviceId\":\"device-1\",\"params\":{\"mode\":\"strict-abort\",\"confirm\":\"true\"}}",
                "{\"deviceId\":\"device-1\",\"params\":{\"mode\":\"path\",\"confirm\":true}}",
                "{\"deviceId\":\"device-1\",\"params\":{\"mode\":\"bogus\"}}")) {
            HttpResult bad = send("POST", PROBE_ALIAS, body, TOKEN);
            assertEquals(400, bad.status, body + " -> " + bad.body());
            assertFalse(bad.body().contains("Exception"), bad.body());
        }

        HttpResult started = send("POST", PROBE_ALIAS,
                "{\"deviceId\":\"device-1\",\"params\":{\"mode\":\"path\"}}", TOKEN);
        assertEquals(200, started.status, started.body());
        JsonNode startedJson = JSON.readTree(started.body());
        assertEquals("TOR_PROBE", startedJson.get("tool").asText());
        assertEquals("available", startedJson.get("availability").asText());
        String runId = startedJson.get("id").asText();
        JsonNode finished = awaitTerminal(runId);
        assertEquals("COMPLETED", finished.get("state").asText(), finished.toString());
        assertEquals("tor-probe", finished.get("result").get("kind").asText());
        assertEquals("TOR", finished.get("result").get("torEvent").get("stage").asText());
        assertTrue(finished.get("result").get("latency").get("measured").asBoolean());
        assertTrue(finished.get("resultLinks").get("tor").asText().contains("deviceId=device-1"));
        assertEquals("device-1", finished.get("result").get("device").get("id").asText());
        assertTrue(finished.get("result").get("device").get("usesTor").asBoolean());
        assertEquals("routed", finished.get("result").get("device").get("state").asText());

        HttpResult strict = send("POST", PROBE_ALIAS,
                "{\"deviceId\":\"device-1\",\"params\":{\"mode\":\"strict-abort\",\"confirm\":true}}", TOKEN);
        assertEquals(200, strict.status, strict.body());
        JsonNode strictDone = awaitTerminal(JSON.readTree(strict.body()).get("id").asText());
        assertEquals("COMPLETED", strictDone.get("state").asText(), strictDone.toString());
        JsonNode strictAbort = strictDone.get("result").get("strictAbort");
        assertFalse(strictAbort.get("executed").asBoolean());
        assertFalse(strictAbort.get("interrupted").asBoolean());
        assertFalse(strictAbort.get("restored").asBoolean());
        assertFalse(strictAbort.get("restoreVerified").asBoolean());
        assertFalse(strictAbort.get("strictModeEnforced").asBoolean());
        assertFalse(strictAbort.get("passed").asBoolean());
        assertEquals("strict_mode_not_enabled", strictAbort.get("result").asText());
        assertFalse(strictAbort.has("interruptScope"));
        boolean hasGlobalNote = false;
        for (JsonNode note : strictDone.get("result").get("notes")) {
            if ("strict_abort_interrupts_tor_globally".equals(note.asText())) {
                hasGlobalNote = true;
            }
        }
        assertTrue(hasGlobalNote);

        String oversized = "{\"deviceId\":\"" + "a".repeat(70 * 1024) + "\"}";
        HttpResult tooLarge = send("POST", PROBE_ALIAS, oversized, TOKEN);
        assertEquals(413, tooLarge.status, tooLarge.body());
        assertTrue(tooLarge.body().contains("adminconsole.diagnostics.error.bodyTooLarge"));

        // Tool starts through the normal runs endpoint remain equivalent.
        HttpResult viaRuns = send("POST", RUNS,
                "{\"tool\":\"TOR_PROBE\",\"deviceId\":\"device-1\",\"params\":{\"mode\":\"path\"}}", TOKEN);
        assertEquals(200, viaRuns.status, viaRuns.body());
        JsonNode viaRunsDone = awaitTerminal(JSON.readTree(viaRuns.body()).get("id").asText());
        assertEquals("COMPLETED", viaRunsDone.get("state").asText());
    }

    @Test
    void strictModeStatusReflectsActiveAndOutageFromRealService() throws Exception {
        device.setTorStrictMode(true);
        when(strictModeService.isEnforcedFor("device-1")).thenReturn(true);
        when(strictModeService.getState()).thenReturn(TorPathState.ACTIVE);
        when(strictModeService.getAppliedState()).thenReturn(TorPathState.ACTIVE);
        when(strictModeService.getGeneration()).thenReturn(4L);
        when(strictModeService.getAppliedAt()).thenReturn(clock.instant());
        when(strictModeService.getLastTransitionAt()).thenReturn(clock.instant());
        torStatusService.invalidate("device-1");
        HttpResult active = send("GET", STATUS + "?deviceId=device-1", null, TOKEN);
        assertEquals(200, active.status, active.body());
        JsonNode activeJson = JSON.readTree(active.body());
        JsonNode activeStrict = activeJson.get("strictMode");
        assertTrue(activeStrict.get("supported").asBoolean());
        assertTrue(activeStrict.get("enabled").asBoolean());
        assertTrue(activeStrict.get("enforced").asBoolean());
        assertTrue(activeStrict.get("failClosed").asBoolean());
        assertEquals("active", activeStrict.get("state").asText());
        assertFalse(activeStrict.has("reason"));
        assertEquals(4L, activeStrict.get("generation").asLong());
        assertFalse(activeStrict.get("blocks").get("ipv4").asBoolean());
        assertTrue(activeStrict.get("blocks").get("ipv6").asBoolean());
        assertTrue(activeStrict.get("blocks").get("quic").asBoolean());
        assertFalse(activeStrict.get("blocks").get("lan").asBoolean());
        assertTrue(activeJson.get("capabilities").get("strictModeEnforcement").asBoolean());
        assertFalse(activeJson.get("capabilities").get("deviceBoundLeakProbe").asBoolean());
        assertTrue(activeJson.get("capabilities").get("torTcpEgressProbe").asBoolean());
        assertTrue(activeJson.get("notes").toString().contains("device_bound_probe_unavailable"));

        when(strictModeService.getState()).thenReturn(TorPathState.OUTAGE);
        when(strictModeService.getAppliedState()).thenReturn(TorPathState.OUTAGE);
        when(strictModeService.getOutageSince()).thenReturn(clock.instant());
        when(strictModeService.getGeneration()).thenReturn(5L);
        torStatusService.invalidate("device-1");
        HttpResult outage = send("GET", STATUS + "?deviceId=device-1", null, TOKEN);
        JsonNode outageJson = JSON.readTree(outage.body());
        JsonNode outageStrict = outageJson.get("strictMode");
        assertEquals("outage", outageStrict.get("state").asText());
        assertTrue(outageStrict.get("enforced").asBoolean());
        assertTrue(outageStrict.get("blocks").get("ipv4").asBoolean());
        assertTrue(outageStrict.get("blocks").get("ipv6").asBoolean());
        assertTrue(outageStrict.get("blocks").get("quic").asBoolean());
        assertTrue(outageStrict.get("blocks").get("lan").asBoolean());
        assertTrue(outageStrict.get("outageSince").asText().length() > 0);
        assertEquals(5L, outageStrict.get("generation").asLong());
    }

    @Test
    void strictEndpointValidatesConfirmRouteStateAndAuditContract() throws Exception {
        String strictPath = "/api/adminconsole/tor/strict/device-1";
        RouteMapping mapping = server.getWebServer().buildRouteMapping();
        assertEquals(List.of(HttpMethod.PUT), mapping.getAllowedMethods(strictPath));
        assertNotNull(mapping.getNamedRoute("adminconsole.tor.strict.set", HttpMethod.PUT));
        assertEquals(401, send("PUT", strictPath, "{\"enabled\":true,\"confirm\":true}", null).status);

        assertEquals(404, send("PUT", "/api/adminconsole/tor/strict/device-x",
                "{\"enabled\":true,\"confirm\":true}", TOKEN).status);

        for (String body : List.of("not-json", "{}", "{\"enabled\":\"true\"}",
                "{\"enabled\":true,\"confirm\":\"true\"}",
                "{\"enabled\":true,\"confirm\":true,\"extra\":1}",
                "{\"enabled\":true,\"enabled\":false,\"confirm\":true}")) {
            HttpResult bad = send("PUT", strictPath, body, TOKEN);
            assertEquals(400, bad.status, body + " -> " + bad.body());
            assertTrue(bad.body().contains("adminconsole.tor.strict.error.invalidRequest"), bad.body());
        }

        HttpResult noConfirm = send("PUT", strictPath, "{\"enabled\":true}", TOKEN);
        assertEquals(400, noConfirm.status, noConfirm.body());
        assertTrue(noConfirm.body().contains("adminconsole.tor.strict.error.confirmationRequired"));
        assertFalse(device.isTorStrictMode());

        device.setEnabled(false);
        HttpResult disabledDevice = send("PUT", strictPath, "{\"enabled\":true,\"confirm\":true}", TOKEN);
        assertEquals(400, disabledDevice.status, disabledDevice.body());
        assertTrue(disabledDevice.body().contains("adminconsole.tor.strict.error.deviceDisabled"));
        device.setEnabled(true);

        device.setUseAnonymizationService(false);
        HttpResult notRouted = send("PUT", strictPath, "{\"enabled\":true,\"confirm\":true}", TOKEN);
        assertEquals(400, notRouted.status, notRouted.body());
        assertTrue(notRouted.body().contains("adminconsole.tor.strict.error.notRouted"));
        device.setUseAnonymizationService(true);

        HttpResult enabled = send("PUT", strictPath, "{\"enabled\":true,\"confirm\":true}", TOKEN);
        assertEquals(200, enabled.status, enabled.body());
        JsonNode enabledJson = JSON.readTree(enabled.body());
        assertTrue(enabledJson.get("device").get("torStrictMode").asBoolean());
        assertTrue(enabledJson.get("strictMode").get("enabled").asBoolean());
        assertTrue(device.isTorStrictMode());
        org.mockito.Mockito.verify(strictModeService).setStrictMode(device, true);
        assertFalse(enabled.body().contains("cookie"));

        HttpResult tooLarge = send("PUT", strictPath,
                "{\"enabled\":false,\"pad\":\"" + "a".repeat(70 * 1024) + "\"}", TOKEN);
        assertEquals(413, tooLarge.status, tooLarge.body());
        assertTrue(tooLarge.body().contains("adminconsole.tor.strict.error.requestTooLarge"));

        HttpResult disabled = send("PUT", strictPath, "{\"enabled\":false}", TOKEN);
        assertEquals(200, disabled.status, disabled.body());
        JsonNode disabledJson = JSON.readTree(disabled.body());
        assertFalse(disabledJson.get("device").get("torStrictMode").asBoolean());
        assertFalse(disabledJson.get("strictMode").get("enabled").asBoolean());
        assertFalse(device.isTorStrictMode());
        org.mockito.Mockito.verify(strictModeService).setStrictMode(device, false);
    }

    @Test
    void torProbeStrictAbortPassesOnlyWhenRealStrictServiceIsEnforced() throws Exception {
        java.util.concurrent.atomic.AtomicReference<TorPathState> state =
                new java.util.concurrent.atomic.AtomicReference<>(TorPathState.ACTIVE);
        when(strictModeService.getState()).thenAnswer(inv -> state.get());
        when(strictModeService.getAppliedState()).thenAnswer(inv -> state.get());
        when(strictModeService.isStrictModeEnabled("device-1")).thenReturn(true);
        when(strictModeService.isEnforcedFor("device-1")).thenReturn(true);
        when(strictModeService.isStrictModeEnforced("device-1")).thenReturn(true);
        doAnswer(inv -> {
            String trigger = inv.getArgument(0);
            if ("strict_abort".equals(trigger)) {
                state.set(TorPathState.OUTAGE);
            } else if ("strict_abort_restore".equals(trigger)) {
                state.set(TorPathState.ACTIVE);
            }
            return null;
        }).when(strictModeService).evaluateNow(anyString());
        when(deviceLeakProbeService.isAvailable()).thenReturn(true);
        TorDeviceLeakProbeService.ProbeOutcome deviceOutcome = new TorDeviceLeakProbeService.ProbeOutcome();
        deviceOutcome.available = true;
        for (String family : new String[]{"ipv4", "ipv6"}) {
            for (String method : new String[]{"device_dns", "device_tcp"}) {
                org.eblocker.server.common.tor.TorProbeRow row = new org.eblocker.server.common.tor.TorProbeRow();
                row.phase = "strict_abort";
                row.family = family;
                row.target = "ipv4".equals(family) ? "ipv4.eblocker.org" : "ipv6.eblocker.org";
                row.method = method;
                row.scope = "device";
                row.outcome = "blocked";
                row.reason = "timeout";
                row.directAnswer = false;
                row.at = clock.instant().toString();
                deviceOutcome.rows.add(row);
            }
        }
        when(deviceLeakProbeService.probe(anyString(), anyString(), any())).thenReturn(deviceOutcome);
        torStatusService.invalidate("device-1");
        HttpResult strict = send("POST", PROBE_ALIAS,
                "{\"deviceId\":\"device-1\",\"params\":{\"mode\":\"strict-abort\",\"confirm\":true}}", TOKEN);
        assertEquals(200, strict.status, strict.body());
        JsonNode strictDone = awaitTerminal(JSON.readTree(strict.body()).get("id").asText());
        assertEquals("COMPLETED", strictDone.get("state").asText(), strictDone.toString());
        JsonNode strictAbort = strictDone.get("result").get("strictAbort");
        assertTrue(strictAbort.get("strictModeEnforced").asBoolean());
        assertTrue(strictAbort.get("passed").asBoolean(), strictDone.toString());
        assertEquals("passed", strictAbort.get("result").asText());
        assertTrue(strictAbort.get("restored").asBoolean());
        assertTrue(strictAbort.get("restoreVerified").asBoolean());
        assertTrue(strictAbort.get("deviceBoundLeakProbe").asBoolean());
        assertTrue(strictDone.get("result").get("capabilities").get("deviceBoundLeakProbe").asBoolean());
        assertTrue(strictDone.get("result").get("capabilities").get("torTcpEgressProbe").asBoolean());
        boolean hasDeviceRow = false;
        boolean hasTorTransportRow = false;
        for (JsonNode row : strictDone.get("result").get("rows")) {
            if ("device".equals(row.get("scope").asText())
                    && ("device_dns".equals(row.get("method").asText()) || "device_tcp".equals(row.get("method").asText()))) {
                hasDeviceRow = true;
            }
            if ("tor_transport".equals(row.get("method").asText()) && "tor_path".equals(row.get("scope").asText())) {
                hasTorTransportRow = true;
            }
        }
        assertTrue(hasDeviceRow);
        assertTrue(hasTorTransportRow);
    }

    @Test
    void statusCapabilitiesFlipOnlyWhenProbeHelpersAreReady() throws Exception {
        when(deviceLeakProbeService.isAvailable()).thenReturn(true);
        torStatusService.invalidate("device-1");
        HttpResult ok = send("GET", STATUS + "?deviceId=device-1", null, TOKEN);
        assertEquals(200, ok.status, ok.body());
        JsonNode json = JSON.readTree(ok.body());
        assertTrue(json.get("capabilities").get("deviceBoundLeakProbe").asBoolean());
        assertTrue(json.get("capabilities").get("torTcpEgressProbe").asBoolean());
        String notes = json.get("notes").toString();
        assertFalse(notes.contains("probes_host_scope_only"));
        assertFalse(notes.contains("device_bound_probe_unavailable"));
        assertTrue(notes.contains("strict_mode_enforced"));
    }

    private JsonNode awaitTerminal(String runId) throws Exception {
        long deadline = System.currentTimeMillis() + 4000;
        while (System.currentTimeMillis() < deadline) {
            HttpResult result = send("GET", RUNS + "/" + runId, null, TOKEN);
            assertEquals(200, result.status, result.body());
            JsonNode json = JSON.readTree(result.body());
            String state = json.get("state").asText();
            if (!"RUNNING".equals(state) && !"PENDING".equals(state)) {
                return json;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("Run did not finish: " + runId);
    }

    private HttpResult send(String method, String path, String body, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            builder.header("Content-Type", "application/json");
            builder.method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        HttpResponse<String> response = HttpClient.newHttpClient().send(builder.build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return new HttpResult(response.statusCode(), response.body());
    }

    private static final class HttpResult {
        private final int status;
        private final String body;

        private HttpResult(int status, String body) {
            this.status = status;
            this.body = body;
        }

        private String body() {
            return body;
        }
    }

    private static final class HttpFakeControl extends TorControlClient {
        private boolean present;
        private String value;

        private HttpFakeControl(Clock clock) {
            super("127.0.0.1", 1, "missing-cookie", clock, 100, 100, 1024, 10);
        }

        @Override
        public ConfResult getConf(String key) {
            return new ConfResult(true, present, value);
        }

        @Override
        public boolean setConfValue(String key, String value) {
            present = true;
            this.value = value;
            return true;
        }

        @Override
        public boolean resetConf(String... keys) {
            present = false;
            value = null;
            return true;
        }
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        private MutableClock(Instant now) {
            this.now = now;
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
            return now;
        }
    }
}
