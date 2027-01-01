package org.eblocker.server.http.server;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.netty.handler.codec.http.HttpMethod;
import org.eblocker.server.common.analysis.AnalysisWindow;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.FilterStats;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.UpdatingStatus;
import org.eblocker.server.common.data.dns.DnsCacheBin;
import org.eblocker.server.common.data.dns.DnsCacheBins;
import org.eblocker.server.common.data.dns.DnsCacheInfo;
import org.eblocker.server.common.data.dns.DnsRating;
import org.eblocker.server.common.data.dns.DnsReliabilityRating;
import org.eblocker.server.common.data.dns.DnsResolvers;
import org.eblocker.server.common.data.dns.DnsResponseTimeRating;
import org.eblocker.server.common.data.dns.NameServerStats;
import org.eblocker.server.common.data.dns.ResolverStats;
import org.eblocker.server.common.data.events.Event;
import org.eblocker.server.common.data.events.EventType;
import org.eblocker.server.common.data.openvpn.OpenVpnProfile;
import org.eblocker.server.common.data.openvpn.VpnProfile;
import org.eblocker.server.common.data.openvpn.VpnStatus;
import org.eblocker.server.common.developer.DeveloperPrivilegedService;
import org.eblocker.server.common.developer.DeveloperServiceStatus;
import org.eblocker.server.common.developer.DeveloperSystemInfo;
import org.eblocker.server.common.network.TorController;
import org.eblocker.server.common.openvpn.OpenVpnService;
import org.eblocker.server.common.openvpn.server.VpnServerStatus;
import org.eblocker.server.common.recorder.DomainRequestRecorder;
import org.eblocker.server.common.recorder.RecordedDomainBin;
import org.eblocker.server.common.recorder.RecordedDomainCounter;
import org.eblocker.server.common.service.FilterStatisticsService;
import org.eblocker.server.common.squid.FailedConnection;
import org.eblocker.server.common.squid.SquidWarningService;
import org.eblocker.server.common.statistics.DecisionQueryService;
import org.eblocker.server.common.statistics.FirewallDecisionsResponse;
import org.eblocker.server.common.statistics.StatisticsCache;
import org.eblocker.server.common.statistics.StatisticsHubService;
import org.eblocker.server.common.status.StartupStatusReporter;
import org.eblocker.server.common.update.SystemUpdater;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.http.controller.*;
import org.eblocker.server.http.controller.boot.DiagnosticsReportController;
import org.eblocker.server.http.controller.boot.SystemStatusController;
import org.eblocker.server.http.controller.impl.DomainRecorderControllerImpl;
import org.eblocker.server.http.controller.impl.StatisticsControllerImpl;
import org.eblocker.server.http.security.AppContext;
import org.eblocker.server.http.security.DashboardAuthorizationProcessor;
import org.eblocker.server.http.security.JsonWebTokenHandler;
import org.eblocker.server.http.security.SecurityProcessor;
import org.eblocker.server.http.security.TokenInfo;
import org.eblocker.server.http.security.TokenRevocationService;
import org.eblocker.server.http.service.AppModuleService;
import org.eblocker.server.http.service.DeveloperConsoleService;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.DnsService;
import org.eblocker.server.http.service.DnsStatisticsService;
import org.eblocker.server.http.service.EventService;
import org.eblocker.server.http.service.OpenVpnServerService;
import org.eblocker.server.http.ssl.AppWhitelistModule;
import org.eblocker.server.http.web.Route;
import org.eblocker.server.http.web.RouteMapping;
import org.eblocker.server.http.web.WebServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StatisticsHttpTest {

    private static final String BASE = "/api/adminconsole/developer/statistics";
    private static final String TOKEN = "admin-token";
    private static final String DASHBOARD_TOKEN = "dashboard-token";
    private static final Instant NOW = Instant.parse("2027-01-01T10:00:00Z");

    private MutableClock clock;
    private AtomicBoolean developerModeActive;
    private Map<String, Device> devices;
    private DeviceService deviceService;
    private DomainRequestRecorder domainRequestRecorder;
    private FilterStatisticsService filterStatisticsService;
    private DnsStatisticsService dnsStatisticsService;
    private DnsService dnsService;
    private SquidWarningService squidWarningService;
    private AppModuleService appModuleService;
    private TorController torController;
    private OpenVpnService openVpnService;
    private OpenVpnServerService openVpnServerService;
    private DeveloperPrivilegedService developerPrivilegedService;
    private SystemUpdater systemUpdater;
    private EventService eventService;
    private DecisionQueryService decisionQueryService;
    private EblockerHttpsServer server;
    private WebServer.BoundConnector connector;
    private int port;

    @BeforeEach
    void setUp() throws Exception {
        clock = new MutableClock(NOW);
        developerModeActive = new AtomicBoolean(true);
        devices = new LinkedHashMap<>();
        Device device = new Device();
        device.setId("device-1");
        device.setName("Living Room");
        device.setIpAddresses(List.of(IpAddress.parse("192.168.1.10")));
        device.setDomainRecordingEnabled(true);
        device.setLastSeen(NOW.minusSeconds(30));
        device.setUseAnonymizationService(true);
        device.setRouteThroughTor(true);
        devices.put(device.getId(), device);

        deviceService = mock(DeviceService.class);
        when(deviceService.getDevices(false)).thenReturn(new ArrayList<>(devices.values()));
        when(deviceService.getDeviceById(anyString())).thenAnswer(inv -> devices.get(inv.getArgument(0)));

        domainRequestRecorder = mock(DomainRequestRecorder.class);
        RecordedDomainCounter counter = new RecordedDomainCounter();
        counter.update(true, false);
        when(domainRequestRecorder.getRecordedDomainRequests("device-1")).thenReturn(Map.of("blocked.example", counter));
        RecordedDomainBin recordedBin = new RecordedDomainBin(NOW.minus(Duration.ofHours(1)), NOW);
        recordedBin.update("blocked.example", true, false);
        when(domainRequestRecorder.getRecordedDomainBins("device-1")).thenReturn(List.of(recordedBin));
        when(domainRequestRecorder.getRecordingStart("device-1")).thenReturn(NOW.minus(Duration.ofMinutes(20)));
        when(domainRequestRecorder.getRecordingEnd("device-1")).thenReturn(NOW);

        filterStatisticsService = mock(FilterStatisticsService.class);
        when(filterStatisticsService.getStatistics(any(), any(), anyInt(), any(), any())).thenAnswer(inv -> {
            Instant from = inv.getArgument(0);
            Instant to = inv.getArgument(1);
            if (!(from instanceof Instant) || !(to instanceof Instant)) {
                return null;
            }
            boolean compare = from.equals(NOW.minus(Duration.ofHours(2)));
            FilterStats.Bin summary = new FilterStats.Bin(from, to);
            summary.setQueries(compare ? 10 : 25);
            summary.setBlockedQueries(compare ? 2 : 5);
            FilterStats.Bin bin = new FilterStats.Bin(from, to);
            bin.setQueries(summary.getQueries());
            bin.setBlockedQueries(summary.getBlockedQueries());
            return new FilterStats(from, to, summary, List.of(bin));
        });
        when(filterStatisticsService.getTotalStatistics(any())).thenReturn(
                filterStats(NOW.minus(Duration.ofDays(2)), NOW, 400, 80));

        dnsStatisticsService = mock(DnsStatisticsService.class);
        Instant from = NOW.minus(Duration.ofHours(1));
        Instant compareFrom = NOW.minus(Duration.ofHours(2));
        when(dnsStatisticsService.getResolverStatistics(eq("unbound"), any(Instant.class), anyLong(), eq(ChronoUnit.SECONDS)))
                .thenAnswer(inv -> {
                    Instant start = inv.getArgument(1);
                    if (!(start instanceof Instant)) {
                        return List.of();
                    }
                    if (start.equals(from)) {
                        return List.of(new ResolverStats(from, from.plusSeconds(15), List.of(
                                ns("9.9.9.9", 8, 1, 1, 1, 40, 45, 10, 90))));
                    }
                    if (start.equals(compareFrom)) {
                        return List.of(new ResolverStats(compareFrom, compareFrom.plusSeconds(15), List.of(
                                ns("9.9.9.9", 4, 0, 0, 1, 38, 42, 10, 80))));
                    }
                    return List.of();
                });
        when(dnsStatisticsService.getResolverStatistics(eq("unbound"), eq(from)))
                .thenReturn(new ResolverStats(from, NOW, List.of(ns("9.9.9.9", 8, 1, 1, 1, 40, 45, 10, 90))));

        dnsService = mock(DnsService.class);
        DnsResolvers resolvers = new DnsResolvers();
        resolvers.setDefaultResolver("unbound");
        when(dnsService.getDnsResolvers()).thenReturn(resolvers);
        when(dnsService.getCacheInfo()).thenReturn(new DnsCacheInfo(true, 70, 30, 70.0,
                1767000000000L, 1767003600000L, 1767001000000L, 1766990000000L, 2, 1, List.of(), null));
        when(dnsService.getLocalDnsZoneStats()).thenReturn(List.of());

        squidWarningService = mock(SquidWarningService.class);
        when(squidWarningService.isEnabled()).thenReturn(true);
        when(squidWarningService.updatedFailedConnections()).thenReturn(List.of(new FailedConnection(
                List.of("device-1"), List.of("cert.example"),
                List.of("crtvd:18:X509_V_ERR_DEPTH_ZERO_SELF_SIGNED_CERT"),
                NOW.minus(Duration.ofMinutes(10)),
                List.of(NOW.minus(Duration.ofMinutes(90)), NOW.minus(Duration.ofMinutes(10))), 2,
                NOW.minus(Duration.ofMinutes(90)))));

        appModuleService = mock(AppModuleService.class);
        AppWhitelistModule module = mock(AppWhitelistModule.class);
        when(module.getId()).thenReturn(1);
        when(module.getName()).thenReturn("Music App");
        when(module.getWhitelistedDomains()).thenReturn(List.of("cert.example"));
        when(appModuleService.getAll()).thenReturn(List.of(module));

        torController = mock(TorController.class);
        when(torController.isControlConnectionAvailable()).thenReturn(true);
        when(torController.getCurrentExitNodeCountries()).thenReturn(Set.of("DE"));

        openVpnService = mock(OpenVpnService.class);
        OpenVpnProfile profile = new OpenVpnProfile(7, "Work VPN");
        profile.setEnabled(true);
        when(openVpnService.getVpnProfiles()).thenReturn(List.<VpnProfile>of(profile));
        VpnStatus vpnStatus = new VpnStatus();
        vpnStatus.setProfileId(7);
        vpnStatus.setActive(true);
        vpnStatus.setUp(true);
        vpnStatus.setDevices(new LinkedHashSet<>(Set.of("device-1")));
        when(openVpnService.getStatus(profile)).thenReturn(vpnStatus);
        openVpnServerService = mock(OpenVpnServerService.class);
        VpnServerStatus serverStatus = new VpnServerStatus();
        serverStatus.setRunning(true);
        serverStatus.setHost("vpn.example.test");
        serverStatus.setMappedPort(1194);
        when(openVpnServerService.getOpenVpnServerStatus()).thenReturn(serverStatus);

        developerPrivilegedService = mock(DeveloperPrivilegedService.class);
        when(developerPrivilegedService.getServices()).thenReturn(List.of(
                new DeveloperServiceStatus("eblocker-icapserver.service", "active", "running", 0)));

        systemUpdater = mock(SystemUpdater.class);
        UpdatingStatus updatingStatus = new UpdatingStatus();
        updatingStatus.setUpdatesAvailable(true);
        updatingStatus.setProjectVersion("4.6.14");
        when(systemUpdater.getUpdatingStatus()).thenReturn(updatingStatus);
        when(systemUpdater.getLastUpdateTime()).thenReturn(LocalDateTime.of(2027, 1, 1, 9, 0));

        eventService = mock(EventService.class);
        Event event = new Event();
        event.setType(EventType.POWER_FAILURE);
        event.setTimestamp(NOW.minus(Duration.ofMinutes(5)));
        event.setEventDetails(Map.of("secret", "SECRET-EVENT-DETAIL"));
        when(eventService.getEvents()).thenReturn(List.of(event));

        DeveloperSystemInfo systemInfo = new DeveloperSystemInfo(1000.0, 0.25, 4,
                8_000_000_000L, 5_000_000_000L, 2_000_000_000L,
                "/", 100_000_000_000L, 40_000_000_000L,
                List.of(new DeveloperSystemInfo.NetworkInterfaceInfo("eth0", "Ethernet", true, false,
                        List.of("192.168.1.1"))),
                List.of(new DeveloperSystemInfo.RouteEntry("eth0", "00000000", "192.168.1.254", "00000000", 3, 0)));

        AnalysisWindow analysisWindow = new AnalysisWindow(clock, () -> ZoneId.of("Europe/Berlin"),
                now -> now.minus(Duration.ofDays(7)),
                () -> clock.instant().minus(Duration.ofDays(3)),
                id -> devices.containsKey(id));
        StatisticsHubService hubService = new StatisticsHubService(clock, analysisWindow, deviceService,
                domainRequestRecorder, filterStatisticsService, dnsStatisticsService, dnsService, squidWarningService,
                appModuleService, torController, openVpnService, openVpnServerService, developerPrivilegedService,
                systemUpdater, eventService, () -> systemInfo,
                new StatisticsCache(clock, Duration.ofSeconds(10), 64));

        DeveloperModeService modeService = mock(DeveloperModeService.class);
        when(modeService.isActive()).thenAnswer(inv -> developerModeActive.get());
        decisionQueryService = mock(DecisionQueryService.class);
        when(decisionQueryService.query(any())).thenReturn(sampleDecisionResponse());
        when(decisionQueryService.queryForDevice(anyString(), any())).thenReturn(sampleDecisionResponse());
        StatisticsController statisticsController = new StatisticsControllerImpl(
                modeService, hubService, decisionQueryService);
        DomainRecorderController domainRecorderController = new DomainRecorderControllerImpl(
                domainRequestRecorder, deviceService, decisionQueryService);

        JsonWebTokenHandler tokenHandler = mock(JsonWebTokenHandler.class);
        when(tokenHandler.verifyToken(TOKEN)).thenReturn(
                new TokenInfo(AppContext.ADMINCONSOLE, Long.MAX_VALUE, Long.MAX_VALUE, true));
        when(tokenHandler.verifyToken(DASHBOARD_TOKEN)).thenReturn(
                new TokenInfo(AppContext.DASHBOARD, Long.MAX_VALUE, Long.MAX_VALUE, true));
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
                domainRecorderController,
                mock(DoctorController.class),
                mock(DiagnosticToolsController.class),
                statisticsController,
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
    }

    @Test
    void routesAreRegisteredBeforeStaticCatchAllAndGetOnly() {
        RouteMapping mapping = server.getWebServer().buildRouteMapping();
        List<Route> getRoutes = mapping.getRoutesFor(HttpMethod.GET);
        assertFalse(getRoutes.isEmpty());
        assertEquals("static.route", getRoutes.get(getRoutes.size() - 1).getName());
        int staticIndex = getRoutes.size() - 1;
        Map<String, String> named = new LinkedHashMap<>();
        named.put("adminconsole.statistics.overview.route", "/overview");
        named.put("adminconsole.statistics.devices.route", "/devices");
        named.put("adminconsole.statistics.dns.route", "/dns");
        named.put("adminconsole.statistics.firewall.route", "/firewall");
        named.put("adminconsole.statistics.firewallDecisions.route", "/firewall/decisions");
        named.put("adminconsole.statistics.https.route", "/https");
        named.put("adminconsole.statistics.vpnTor.route", "/vpn-tor");
        named.put("adminconsole.statistics.system.route", "/system");
        for (Map.Entry<String, String> entry : named.entrySet()) {
            Route route = mapping.getNamedRoute(entry.getKey(), HttpMethod.GET);
            assertNotNull(route, "missing route " + entry.getKey());
            assertTrue(getRoutes.indexOf(route) >= 0 && getRoutes.indexOf(route) < staticIndex,
                    "route must precede static catch-all: " + entry.getKey());
            assertEquals(BASE + entry.getValue(), route.getPattern());
            assertEquals(List.of(HttpMethod.GET), mapping.getAllowedMethods(BASE + entry.getValue()));
        }
        Route deviceDecisions = mapping.getNamedRoute(
                "adminconsole.deviceRecorder.decisions.route", HttpMethod.GET);
        assertNotNull(deviceDecisions, "missing device decisions route");
        assertTrue(getRoutes.indexOf(deviceDecisions) >= 0 && getRoutes.indexOf(deviceDecisions) < staticIndex,
                "device decisions route must precede static catch-all");
        assertEquals("/api/adminconsole/device-recorder/{deviceId}/decisions", deviceDecisions.getPattern());
        assertEquals(List.of(HttpMethod.GET),
                mapping.getAllowedMethods("/api/adminconsole/device-recorder/device-1/decisions"));
    }

    @Test
    void unauthenticatedAndNonAdminRequestsReturn401() throws Exception {
        for (String path : List.of("/overview", "/devices", "/dns", "/firewall", "/https", "/vpn-tor", "/system")) {
            HttpResult none = send("GET", BASE + path, null, null);
            assertEquals(401, none.status, path + " -> " + none.body());
            assertTrue(none.body().contains("error.token.none"), none.body());

            HttpResult nonAdmin = send("GET", BASE + path, null, DASHBOARD_TOKEN);
            assertEquals(401, nonAdmin.status, path + " -> " + nonAdmin.body());
            assertTrue(nonAdmin.body().contains("error.token.invalidContext"), nonAdmin.body());
        }
    }

    @Test
    void inactiveDeveloperModeReturns403ForAllEndpoints() throws Exception {
        developerModeActive.set(false);
        for (String path : List.of("/overview", "/devices", "/dns", "/firewall", "/https", "/vpn-tor", "/system")) {
            HttpResult result = send("GET", BASE + path + "?preset=1h", null, TOKEN);
            assertEquals(403, result.status, path + " -> " + result.body());
            assertTrue(result.body().contains("adminconsole.developer.error.inactive"), result.body());
            assertNoRawJackson(result.body());
        }
    }

    @Test
    void strictQueryValidationReturns400WithStableKeysAndNoRawJackson() throws Exception {
        String[][] cases = {
                { "/dns?preset=1h&unknown=1", "adminconsole.statistics.error.invalidRequest" },
                { "/dns?preset=1h&preset=6h", "adminconsole.statistics.error.invalidRequest" },
                { "/dns?deviceId=abc%0Adef", "adminconsole.statistics.error.invalidRequest" },
                { "/overview?preset=30d", "adminconsole.diagnostics.error.invalidContext" },
                { "/overview?from=not-a-date&to=2027-01-01T10:00:00Z", "adminconsole.diagnostics.error.invalidContext" },
                { "/overview?from=2027-01-01T10:00:00Z&to=2027-01-01T10:00:00Z", "adminconsole.diagnostics.error.invalidContext" },
                { "/overview?from=2026-12-01T00:00:00Z&to=2026-12-02T00:00:00Z", "adminconsole.diagnostics.error.rangeUnavailable" },
                { "/devices?deviceId=missing-device", "adminconsole.diagnostics.error.invalidDevice" },
                { "/devices?deviceId=" + "a".repeat(129), "adminconsole.diagnostics.error.invalidDevice" },
                { "/dns?unit=week", "adminconsole.diagnostics.error.invalidContext" },
                { "/dns?compare=bogus", "adminconsole.diagnostics.error.invalidContext" }
        };
        for (String[] entry : cases) {
            HttpResult result = send("GET", BASE + entry[0], null, TOKEN);
            assertEquals(400, result.status, entry[0] + " -> " + result.body());
            assertTrue(result.body().contains(entry[1]), entry[0] + " -> " + result.body());
            assertNoRawJackson(result.body());
        }
    }

    @Test
    void oversizedGetBodyReturns413StableKey() throws Exception {
        HttpResult result = send("GET", BASE + "/dns?preset=1h", "x".repeat(70_000), TOKEN);
        assertEquals(413, result.status, result.body());
        assertTrue(result.body().contains("adminconsole.statistics.error.requestTooLarge"), result.body());
        assertNoRawJackson(result.body());
    }

    @Test
    void postIsNotAllowed() throws Exception {
        HttpResult result = send("POST", BASE + "/overview", "{}", TOKEN);
        assertEquals(405, result.status, result.body());
    }

    @Test
    void representativeJsonShapesForAllEndpoints() throws Exception {
        String query = "?preset=1h&compare=previous&unit=auto&deviceId=all";
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());

        for (String endpoint : List.of("overview", "devices", "dns", "firewall", "https", "vpn-tor", "system")) {
            HttpResult result = send("GET", BASE + "/" + endpoint + query, null, TOKEN);
            assertEquals(200, result.status, endpoint + " -> " + result.body());
            assertNoRawJackson(result.body());
            JsonNode root = mapper.readTree(result.body());
            assertEnvelope(root, endpoint);
            switch (endpoint) {
                case "overview" -> assertOverview(root);
                case "devices" -> assertDevices(root);
                case "dns" -> assertDns(root);
                case "firewall" -> assertFirewall(root);
                case "https" -> assertHttps(root);
                case "vpn-tor" -> assertVpnTor(root);
                case "system" -> assertSystem(root, result.body(), mapper);
                default -> throw new IllegalStateException(endpoint);
            }
        }
    }

    @Test
    void dnsCacheWindowedCountersJsonContract() throws Exception {
        when(dnsService.getCacheInfo()).thenReturn(new DnsCacheInfo(true, 70, 30, 70.0,
                1767000000000L, NOW.toEpochMilli(), 1767001000000L, 1766990000000L, 2, 1, List.of(), null));
        when(dnsStatisticsService.getCacheBins()).thenReturn(DnsCacheBins.ok(List.of(
                new DnsCacheBin(Instant.parse("2027-01-01T08:30:00Z").toEpochMilli(), 1, 1),
                new DnsCacheBin(Instant.parse("2027-01-01T09:00:00Z").toEpochMilli(), 3, 1))));
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        HttpResult result = send("GET", BASE + "/dns?preset=1h&compare=previous", null, TOKEN);
        assertEquals(200, result.status, result.body());
        assertNoRawJackson(result.body());
        JsonNode cache = mapper.readTree(result.body()).get("cache");

        // Legacy snapshot fields stay unchanged.
        assertEquals(70L, cache.get("hits").asLong());
        assertEquals(30L, cache.get("misses").asLong());
        assertEquals("partial", cache.get("status").asText());
        assertEquals("not_window_scoped", cache.get("reason").asText());
        assertTrue(cache.get("windowScoped").asBoolean());
        assertFalse(cache.has("windowScopedReason"));

        JsonNode window = cache.get("windowCounters");
        assertEquals("measured", window.get("status").asText());
        assertEquals("measured", window.get("binsStatus").asText());
        assertEquals(60L, window.get("resolutionSeconds").asLong());
        assertEquals(86400L, window.get("retentionSeconds").asLong());
        assertEquals("2027-01-01T08:30:00Z", window.get("firstBin").asText());
        assertEquals("2027-01-01T09:01:00Z", window.get("lastBin").asText());
        assertEquals("2027-01-01T09:00:00Z", window.get("coveredFrom").asText());
        assertEquals("2027-01-01T09:01:00Z", window.get("coveredTo").asText());
        assertEquals(1, window.get("binsIncluded").asInt());
        assertEquals(0, window.get("boundaryBins").asInt());
        assertFalse(window.get("boundaryPartial").asBoolean());
        assertFalse(window.get("coveragePartial").asBoolean());
        assertFalse(window.get("retentionTruncated").asBoolean());
        assertEquals(3L, window.get("hits").asLong());
        assertEquals(1L, window.get("misses").asLong());
        assertEquals(4L, window.get("totalLookups").asLong());
        assertEquals(75.0, window.get("hitRate").asDouble());
        assertEquals("measured", window.get("hitRateStatus").asText());
        assertFalse(window.has("hitRateReason"));
        assertEquals(1L, window.get("compareHits").asLong());
        assertEquals(1L, window.get("compareMisses").asLong());
        assertEquals(2L, window.get("compareTotalLookups").asLong());
        assertEquals(50.0, window.get("compareHitRate").asDouble());
        assertEquals("ok", window.get("comparison").get("status").asText());
        assertEquals(2L, window.get("comparison").get("delta").asLong());
        assertEquals(100.0, window.get("comparison").get("deltaPercent").asDouble());
        assertEquals("ok", window.get("hitsComparison").get("status").asText());
        assertEquals(2L, window.get("hitsComparison").get("delta").asLong());
        assertEquals(200.0, window.get("hitsComparison").get("deltaPercent").asDouble());
        assertEquals("ok", window.get("missesComparison").get("status").asText());
        assertEquals(0L, window.get("missesComparison").get("delta").asLong());
        assertEquals(0.0, window.get("missesComparison").get("deltaPercent").asDouble());
        assertEquals("ok", window.get("hitRateComparison").get("status").asText());
        assertEquals(25.0, window.get("hitRateComparison").get("delta").asDouble());
        assertEquals(50.0, window.get("hitRateComparison").get("deltaPercent").asDouble());
    }

    @Test
    void deviceFilterIsEchoedAndHonestWhenUnsupported() throws Exception {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        for (String endpoint : List.of("dns", "system")) {
            HttpResult result = send("GET", BASE + "/" + endpoint + "?preset=1h&deviceId=device-1", null, TOKEN);
            assertEquals(200, result.status, result.body());
            JsonNode root = mapper.readTree(result.body());
            assertEquals("device-1", root.get("context").get("deviceId").asText());
            JsonNode filter = root.get("deviceFilter");
            assertEquals("device-1", filter.get("requested").asText());
            assertFalse(filter.get("supported").asBoolean());
            assertFalse(filter.get("applied").asBoolean());
            assertEquals("unsupported_device_filter", filter.get("reason").asText());
            boolean found = false;
            for (JsonNode source : root.get("sources")) {
                if ("deviceFilter".equals(source.path("id").asText())) {
                    found = true;
                    assertEquals("missing", source.get("status").asText());
                    assertEquals("unsupported_device_filter", source.get("reason").asText());
                }
            }
            assertTrue(found, endpoint + " must list unsupported device filter source");
        }

        HttpResult devicesResult = send("GET", BASE + "/devices?preset=1h&deviceId=device-1", null, TOKEN);
        assertEquals(200, devicesResult.status, devicesResult.body());
        JsonNode devicesRoot = mapper.readTree(devicesResult.body());
        assertEquals("device-1", devicesRoot.get("deviceFilter").get("requested").asText());
        assertTrue(devicesRoot.get("deviceFilter").get("supported").asBoolean());
        assertTrue(devicesRoot.get("deviceFilter").get("applied").asBoolean());
        assertEquals(1, devicesRoot.get("devices").size());
    }

    @Test
    void firewallDecisionsEndpointRequiresDeveloperModeAdminAndCachesNoStore() throws Exception {
        String path = BASE + "/firewall/decisions?preset=1h&deviceId=device-1&view=partial"
                + "&target=blocked.example&layer=DNS&decision=blocked&limit=25";
        HttpResult result = send("GET", path, null, TOKEN);
        assertEquals(200, result.status, result.body());
        assertEquals("no-store", result.cacheControl());
        assertNoRawJackson(result.body());
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        JsonNode root = mapper.readTree(result.body());
        assertEquals("device-1", root.get("context").get("deviceId").asText());
        assertEquals(128L, root.get("summary").get("attempts").asLong());
        assertEquals("partiallyBlocked", root.get("items").get(0).get("targetClass").asText());
        assertEquals("mixedTime", root.get("items").get(0).get("partialReasons").get(0).asText());
        assertEquals("filterList", root.get("items").get(0).get("jump").get("kind").asText());
        assertTrue(root.get("coverage").has("decisionStart"));
        assertTrue(root.get("coverage").has("layers"));
        verify(decisionQueryService).query(Map.of(
                "preset", "1h", "deviceId", "device-1", "view", "partial",
                "target", "blocked.example", "layer", "DNS", "decision", "blocked", "limit", "25"));

        HttpResult none = send("GET", path, null, null);
        assertEquals(401, none.status, none.body());
        HttpResult dashboard = send("GET", path, null, DASHBOARD_TOKEN);
        assertEquals(401, dashboard.status, dashboard.body());
        developerModeActive.set(false);
        HttpResult inactive = send("GET", path, null, TOKEN);
        assertEquals(403, inactive.status, inactive.body());
        assertTrue(inactive.body().contains("adminconsole.developer.error.inactive"), inactive.body());
    }

    @Test
    void firewallDecisionsEndpointValidatesQueryStrictlyAndRejectsPost() throws Exception {
        HttpResult unknown = send("GET", BASE + "/firewall/decisions?preset=1h&unknown=1", null, TOKEN);
        assertEquals(400, unknown.status, unknown.body());
        assertTrue(unknown.body().contains("adminconsole.statistics.error.invalidRequest"), unknown.body());
        HttpResult duplicate = send("GET", BASE + "/firewall/decisions?preset=1h&preset=6h", null, TOKEN);
        assertEquals(400, duplicate.status, duplicate.body());
        assertTrue(duplicate.body().contains("adminconsole.statistics.error.invalidRequest"), duplicate.body());
        HttpResult post = send("POST", BASE + "/firewall/decisions", "{}", TOKEN);
        assertEquals(405, post.status, post.body());
    }

    @Test
    void deviceDecisionsEndpointRequiresAdminRejectsDashboardAndReturnsNoStore() throws Exception {
        String path = "/api/adminconsole/device-recorder/device-1/decisions?preset=1h&view=partial";
        HttpResult result = send("GET", path, null, TOKEN);
        assertEquals(200, result.status, result.body());
        assertEquals("no-store", result.cacheControl());
        assertNoRawJackson(result.body());
        verify(decisionQueryService).queryForDevice("device-1", Map.of("preset", "1h", "view", "partial"));

        HttpResult none = send("GET", path, null, null);
        assertEquals(401, none.status, none.body());
        HttpResult dashboard = send("GET", path, null, DASHBOARD_TOKEN);
        assertEquals(401, dashboard.status, dashboard.body());

        HttpResult unknown = send("GET",
                "/api/adminconsole/device-recorder/device-unknown/decisions?preset=1h", null, TOKEN);
        assertEquals(404, unknown.status, unknown.body());
        HttpResult malformed = send("GET",
                "/api/adminconsole/device-recorder/bad%20id/decisions?preset=1h", null, TOKEN);
        assertEquals(400, malformed.status, malformed.body());
        assertTrue(malformed.body().contains("adminconsole.statistics.error.invalidRequest"), malformed.body());
        HttpResult oversized = send("GET",
                "/api/adminconsole/device-recorder/" + "a".repeat(129) + "/decisions?preset=1h", null, TOKEN);
        assertEquals(400, oversized.status, oversized.body());
        assertTrue(oversized.body().contains("adminconsole.statistics.error.invalidRequest"), oversized.body());
        HttpResult badParam = send("GET",
                "/api/adminconsole/device-recorder/device-1/decisions?preset=1h&deviceId=device-1", null, TOKEN);
        assertEquals(400, badParam.status, badParam.body());
        assertTrue(badParam.body().contains("adminconsole.statistics.error.invalidRequest"), badParam.body());
        HttpResult post = send("POST", path, "{}", TOKEN);
        assertEquals(405, post.status, post.body());
    }

    private static FirewallDecisionsResponse sampleDecisionResponse() {
        FirewallDecisionsResponse response = new FirewallDecisionsResponse();
        response.context.from = NOW.minus(Duration.ofHours(1));
        response.context.to = NOW;
        response.context.timezone = "Europe/Berlin";
        response.context.deviceId = "device-1";
        response.context.retentionStart = NOW.minus(Duration.ofHours(24));
        response.coverage.decisionStart = NOW.minus(Duration.ofHours(2));
        response.coverage.recordingEnabled = true;
        response.coverage.layers.add(new FirewallDecisionsResponse.LayerCoverage());
        response.summary.attempts = 128;
        response.summary.allowed = 84;
        response.summary.blocked = 44;
        response.summary.targets = 19;
        response.summary.partialTargets = 2;
        response.summary.stageMixTargets = 3;
        FirewallDecisionsResponse.Item item = new FirewallDecisionsResponse.Item();
        item.id = "device-1:1042";
        item.ts = NOW.minus(Duration.ofMinutes(1));
        item.device.id = "device-1";
        item.device.name = "Living Room";
        item.target = "blocked.example";
        item.layer = "DNS";
        item.source = "request-handler";
        item.decision = "blocked";
        item.rule.type = "list";
        item.rule.listId = 7;
        item.rule.listName = "Test domain list";
        item.ruleState = "active";
        item.targetClass = "partiallyBlocked";
        item.partialReasons = List.of("mixedTime");
        item.jump.kind = "filterList";
        item.jump.listId = 7;
        item.jump.highlight = "blocked.example";
        response.items.add(item);
        response.page.limit = 50;
        response.page.scanned = 64;
        return response;
    }

    private void assertEnvelope(JsonNode root, String endpoint) {
        JsonNode context = root.get("context");
        assertNotNull(context, endpoint);
        for (String field : List.of("from", "to", "compareFrom", "compareTo", "bucketSeconds", "timezone",
                "captureStart", "bootTime", "scope", "sources")) {
            assertTrue(context.has(field), endpoint + " context missing " + field + ": " + root);
        }
        assertEquals(NOW.minus(Duration.ofHours(1)).toString(), context.get("from").asText());
        assertEquals(NOW.toString(), context.get("to").asText());
        assertEquals(NOW.minus(Duration.ofHours(2)).toString(), context.get("compareFrom").asText());
        assertEquals(NOW.minus(Duration.ofHours(1)).toString(), context.get("compareTo").asText());
        assertEquals("Europe/Berlin", context.get("timezone").asText());
        assertEquals("window", context.get("scope").asText());
        assertTrue(root.get("sources").isArray());
        assertTrue(root.get("sources").size() > 0);
        assertTrue(root.has("sinceBoot"), endpoint + " missing sinceBoot");
        for (JsonNode item : root.get("sinceBoot")) {
            assertEquals("sinceBoot", item.get("scope").asText());
            assertTrue(item.has("reference"), "sinceBoot item missing reference: " + item);
        }
    }

    private void assertOverview(JsonNode root) {
        JsonNode kpis = root.get("kpis");
        assertTrue(kpis.isArray() && kpis.size() >= 9, root.toString());
        boolean dnsQuerySeen = false;
        boolean blockedSeen = false;
        for (JsonNode card : kpis) {
            assertTrue(card.has("id"));
            assertTrue(card.has("labelKey"));
            assertTrue(card.has("unit"));
            assertTrue(card.has("status"));
            assertTrue(card.has("comparison"));
            assertTrue(card.has("captureStart"));
            assertTrue(card.has("link"));
            if ("dns.queries".equals(card.get("id").asText())) {
                dnsQuerySeen = true;
                assertEquals(11L, card.get("value").asLong());
                assertEquals("ok", card.get("comparison").get("status").asText());
                assertEquals(5L, card.get("comparison").get("compareValue").asLong());
                assertEquals(6L, card.get("comparison").get("delta").asLong());
                assertEquals(120.0, card.get("comparison").get("deltaPercent").asDouble());
            }
            if ("filter.blocked".equals(card.get("id").asText())) {
                blockedSeen = true;
                assertEquals(5L, card.get("value").asLong());
                assertEquals(2L, card.get("comparison").get("compareValue").asLong());
                assertEquals(150.0, card.get("comparison").get("deltaPercent").asDouble());
            }
            if ("tor.state".equals(card.get("id").asText())) {
                assertEquals("active", card.get("value").asText());
                assertEquals("unavailable", card.get("comparison").get("status").asText());
                assertEquals("snapshot_only", card.get("comparison").get("reason").asText());
            }
        }
        assertTrue(dnsQuerySeen);
        assertTrue(blockedSeen);
    }

    private void assertDevices(JsonNode root) {
        JsonNode devices = root.get("devices");
        assertEquals(1, devices.size());
        JsonNode row = devices.get(0);
        assertEquals("device-1", row.get("deviceId").asText());
        assertEquals("Living Room", row.get("name").asText());
        assertEquals(25L, row.get("requests").asLong());
        assertEquals(5L, row.get("blocked").asLong());
        assertEquals(20L, row.get("allowed").asLong());
        assertTrue(row.get("recording").get("enabled").asBoolean());
        assertEquals("measured", row.get("recording").get("status").asText());
        assertTrue(row.get("routing").get("torEffective").asBoolean());
        assertEquals("device-analysis", row.get("link").get("target").asText());
    }

    private void assertDns(JsonNode root) {
        assertEquals(2, root.get("resolvers").size());
        JsonNode resolver = null;
        JsonNode torResolver = null;
        for (JsonNode entry : root.get("resolvers")) {
            if ("unbound".equals(entry.get("id").asText())) {
                resolver = entry;
            } else if ("tor".equals(entry.get("id").asText())) {
                torResolver = entry;
            }
        }
        assertNotNull(resolver);
        assertNotNull(torResolver);
        assertEquals("missing", torResolver.get("status").asText());
        assertEquals("no_data", torResolver.get("reason").asText());
        assertEquals("unbound", resolver.get("id").asText());
        assertEquals(11L, resolver.get("summary").get("total").asLong());
        assertEquals(1, resolver.get("nameservers").size());
        JsonNode ns = resolver.get("nameservers").get(0);
        assertEquals("9.9.9.9", ns.get("name").asText());
        assertEquals(40L, ns.get("summary").get("medianMs").asLong());
        assertTrue(root.get("series").isArray());
        assertEquals(1, root.get("series").size());
        JsonNode series = root.get("series").get(0);
        assertNotNull(series.get("id"));
        assertTrue(series.get("points").isArray());
        assertTrue(series.get("points").size() <= 240);
        assertEquals("ok", series.get("compareStatus").asText());
        assertEquals(11L, series.get("points").get(0).get("total").asLong());
        assertEquals(9.09, series.get("points").get(0).get("timeoutRatePercent").asDouble());
        assertEquals(5L, series.get("comparePoints").get(0).get("total").asLong());
        assertEquals(20.0, series.get("comparePoints").get(0).get("timeoutRatePercent").asDouble());

        // P1.5 (#96): timeout breakdown + aligned compareSeries.
        JsonNode timeouts = resolver.get("timeouts");
        assertEquals(1L, timeouts.get("count").asLong());
        assertEquals(11L, timeouts.get("total").asLong());
        assertEquals(9.09, timeouts.get("ratePercent").asDouble());
        assertEquals("measured", timeouts.get("rateStatus").asText());
        assertEquals(1L, timeouts.get("compareCount").asLong());
        assertEquals(5L, timeouts.get("compareTotal").asLong());
        assertEquals(20.0, timeouts.get("compareRatePercent").asDouble());
        assertEquals("ok", timeouts.get("comparison").get("status").asText());
        assertEquals("ok", timeouts.get("rateComparison").get("status").asText());
        assertEquals(1L, ns.get("timeouts").get("count").asLong());
        assertEquals(9.09, ns.get("timeouts").get("ratePercent").asDouble());
        assertTrue(root.get("compareSeries").isArray());
        assertEquals(1, root.get("compareSeries").size());
        JsonNode compareSeries = root.get("compareSeries").get(0);
        assertEquals("dns.compare.unbound.9.9.9.9", compareSeries.get("id").asText());
        assertEquals(series.get("id").asText(), compareSeries.get("windowSeriesId").asText());
        assertEquals(ns.get("compareSeriesId").asText(), compareSeries.get("id").asText());
        assertEquals("compare", compareSeries.get("scope").asText());
        assertEquals("ok", compareSeries.get("status").asText());
        assertEquals("2027-01-01T08:00:00Z", compareSeries.get("from").asText());
        assertEquals("2027-01-01T09:00:00Z", compareSeries.get("to").asText());
        assertEquals(15L, compareSeries.get("resolutionSeconds").asLong());
        assertEquals(1, compareSeries.get("points").size());
        assertEquals(5L, compareSeries.get("points").get(0).get("total").asLong());
        assertEquals(20.0, compareSeries.get("points").get(0).get("timeoutRatePercent").asDouble());

        assertEquals(70L, root.get("cache").get("hits").asLong());
        assertEquals(30L, root.get("cache").get("misses").asLong());
        assertEquals(70.0, root.get("cache").get("hitRate").asDouble());
        assertEquals("partial", root.get("cache").get("status").asText());
        assertEquals("not_window_scoped", root.get("cache").get("reason").asText());
        assertEquals("insufficientData", root.get("cache").get("comparison").get("status").asText());
        assertFalse(root.get("cache").get("windowScoped").asBoolean());
        assertEquals("no_time_dimension", root.get("cache").get("windowScopedReason").asText());
        assertTrue(root.get("cache").get("windowScopedNote").asText().contains("dns_cache_stats"));
        assertEquals("missing", root.get("cache").get("windowCounters").get("status").asText());
        assertEquals("no_time_dimension", root.get("cache").get("windowCounters").get("reason").asText());
        assertEquals("2027-01-01T09:00:00Z", root.get("cache").get("windowCounters").get("from").asText());
        assertFalse(root.get("cache").get("windowCounters").has("hits"));
        assertEquals("insufficientData",
                root.get("cache").get("windowCounters").get("comparison").get("status").asText());
        assertEquals("not_window_scoped",
                root.get("cache").get("windowCounters").get("comparison").get("reason").asText());
    }

    private void assertFirewall(JsonNode root) {
        assertEquals(400L, findSinceBootValue(root, "firewall.total.queries"));
        assertEquals(25L, root.get("totals").get("queries").asLong());
        assertEquals(5L, root.get("totals").get("blocked").asLong());
        assertEquals(20L, root.get("totals").get("allowed").asLong());
        assertEquals("partial", root.get("domains").get("status").asText());
        assertEquals("no_time_resolution", root.get("domains").get("reason").asText());
        assertEquals(1, root.get("topDomains").size());
        assertEquals("blocked.example", root.get("topDomains").get(0).get("domain").asText());
        assertEquals("blocked", root.get("topDomains").get(0).get("status").asText());
        assertEquals("measured", root.get("series").get(0).get("status").asText());
        assertTrue(root.get("recording").get("enabled").asBoolean());

        // P1.5 (#96): bin-windowed domain aggregate from recorder bins.
        JsonNode windowDomains = root.get("windowDomains");
        assertEquals("partial", windowDomains.get("status").asText());
        assertEquals("bin_resolution", windowDomains.get("reason").asText());
        assertEquals(3600L, windowDomains.get("resolutionSeconds").asLong());
        assertEquals(1, windowDomains.get("binsIncluded").asInt());
        assertEquals(0, windowDomains.get("boundaryBins").asInt());
        assertFalse(windowDomains.get("boundaryPartial").asBoolean());
        assertEquals("2027-01-01T09:00:00Z", windowDomains.get("coveredFrom").asText());
        assertEquals("2027-01-01T10:00:00Z", windowDomains.get("coveredTo").asText());
        assertEquals(1L, windowDomains.get("domains").get("total").asLong());
        assertEquals(1L, windowDomains.get("domains").get("blocked").asLong());
        assertEquals(1, windowDomains.get("topDomains").size());
        assertEquals("blocked.example", windowDomains.get("topDomains").get(0).get("domain").asText());
        assertEquals("blocked", windowDomains.get("topDomains").get(0).get("status").asText());
        JsonNode windowSource = null;
        for (JsonNode source : root.get("sources")) {
            if ("domain.recorder.window".equals(source.path("id").asText())) {
                windowSource = source;
            }
        }
        assertNotNull(windowSource);
        assertEquals("partial", windowSource.get("status").asText());
        assertEquals("bin_resolution", windowSource.get("reason").asText());
    }

    private long findSinceBootValue(JsonNode root, String id) {
        for (JsonNode item : root.get("sinceBoot")) {
            if (id.equals(item.get("id").asText())) {
                return item.get("value").asLong();
            }
        }
        return -1L;
    }

    private void assertHttps(JsonNode root) {
        assertTrue(root.get("recording").get("enabled").asBoolean());
        assertEquals("measured", root.get("recording").get("status").asText());
        assertEquals(1L, root.get("windowErrorCount").asLong());
        assertEquals(1, root.get("failures").size());
        assertEquals("cert.example", root.get("failures").get(0).get("domain").asText());
        assertEquals("CERT_ERROR", root.get("failures").get(0).get("categories").get(0).asText());
        assertEquals(1, root.get("apps").size());
        assertEquals("Music App", root.get("apps").get(0).get("name").asText());
        assertEquals(3, root.get("categories").size());
        assertEquals("ok", root.get("comparison").get("status").asText());
        assertEquals(2, root.get("links").size());
        assertTrue(root.get("snapshotOnlyFields").isArray());

        // P1.5 (#96): bucketed window/compare failure series.
        assertEquals(1, root.get("series").size());
        JsonNode series = root.get("series").get(0);
        assertEquals("https.failures", series.get("id").asText());
        assertEquals("window", series.get("scope").asText());
        assertEquals("measured", series.get("status").asText());
        assertEquals(15L, series.get("resolutionSeconds").asLong());
        assertEquals(240, series.get("points").size());
        assertEquals(240, series.get("comparePoints").size());
        assertEquals("ok", series.get("compareStatus").asText());
        assertEquals("2027-01-01T09:00:00Z", series.get("points").get(0).get("from").asText());
        assertEquals("2027-01-01T09:00:15Z", series.get("points").get(0).get("to").asText());
        assertEquals("2027-01-01T10:00:00Z", series.get("points").get(239).get("to").asText());
        long count = 0;
        long cert = 0;
        for (JsonNode point : series.get("points")) {
            count += point.get("count").asLong();
            cert += point.get("certError").asLong();
        }
        assertEquals(1L, count);
        assertEquals(1L, cert);
        assertEquals(1L, series.get("comparePoints").findValues("count").stream()
                .mapToLong(JsonNode::asLong).sum());
    }

    private void assertVpnTor(JsonNode root) {
        assertEquals("active", root.get("tor").get("state").asText());
        assertEquals("measured", root.get("tor").get("status").asText());
        assertTrue(root.get("tor").get("missing").size() >= 5);
        assertEquals(1, root.get("routedDevices").size());
        assertEquals("device-1", root.get("routedDevices").get(0).get("deviceId").asText());
        assertEquals(1, root.get("vpnProfiles").size());
        assertEquals("Work VPN", root.get("vpnProfiles").get(0).get("name").asText());
        assertEquals(1, root.get("activeVpnRouting").size());
        assertTrue(root.get("vpnServer").get("running").asBoolean());
        assertEquals(3, root.get("links").size());
        assertEquals("unavailable", root.get("comparison").get("status").asText());
        assertEquals("snapshot_only", root.get("comparison").get("reason").asText());
    }

    private void assertSystem(JsonNode root, String body, ObjectMapper mapper) {
        assertFalse(body.contains("SECRET-EVENT-DETAIL"), body);
        assertEquals("measured", root.get("system").get("status").asText());
        assertEquals(1000.0, root.get("system").get("uptimeSeconds").asDouble());
        assertEquals(1, root.get("system").get("interfaces").size());
        assertEquals(1, root.get("system").get("routes").size());
        assertEquals(1, root.get("services").size());
        assertEquals("idle", root.get("update").get("state").asText());
        assertEquals("2027-01-01T08:00:00Z", root.get("update").get("lastUpdateTime").asText());
        assertEquals(1, root.get("events").size());
        assertEquals("POWER_FAILURE", root.get("events").get(0).get("type").asText());
        assertFalse(root.get("events").get(0).has("eventDetails"));
        assertEquals("unavailable", root.get("comparison").get("status").asText());
        assertEquals("no_time_series", root.get("comparison").get("reason").asText());
    }

    private void assertNoRawJackson(String body) {
        assertFalse(body.contains("Cannot deserialize"), body);
        assertFalse(body.contains("java.lang"), body);
        assertFalse(body.contains("Jackson"), body);
        assertFalse(body.contains("StreamReadFeature"), body);
        assertFalse(body.contains("Unrecognized token"), body);
        assertFalse(body.contains("Unexpected character"), body);
        assertFalse(body.contains("MismatchedInputException"), body);
    }

    private static FilterStats filterStats(Instant from, Instant to, int queries, int blocked) {
        FilterStats.Bin summary = new FilterStats.Bin(from, to);
        summary.setQueries(queries);
        summary.setBlockedQueries(blocked);
        FilterStats.Bin bin = new FilterStats.Bin(from, to);
        bin.setQueries(queries);
        bin.setBlockedQueries(blocked);
        return new FilterStats(from, to, summary, List.of(bin));
    }

    private static NameServerStats ns(String name, int valid, int invalid, int error, int timeout,
                                      long median, long average, long min, long max) {
        return new NameServerStats(name, valid, invalid, error, timeout, average, median, min, max,
                DnsRating.GOOD, DnsReliabilityRating.HIGH, DnsResponseTimeRating.FAST);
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
        return new HttpResult(response.statusCode(), response.body(),
                response.headers().firstValue("Cache-Control").orElse(null));
    }

    private record HttpResult(int status, String body, String cacheControl) {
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
