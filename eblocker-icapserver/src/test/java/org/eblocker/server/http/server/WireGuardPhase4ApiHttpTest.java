package org.eblocker.server.http.server;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointConfig;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointType;
import org.eblocker.server.common.data.wireguard.WireGuardExperimentMode;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.data.wireguard.WireGuardTunnelMode;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.status.StartupStatusReporter;
import org.eblocker.server.http.controller.AnonymousController;
import org.eblocker.server.http.controller.AppWhitelistModuleController;
import org.eblocker.server.http.controller.AuthenticationController;
import org.eblocker.server.http.controller.BlockerController;
import org.eblocker.server.http.controller.CentralDomainRuleController;
import org.eblocker.server.http.controller.ConfigurationBackupController;
import org.eblocker.server.http.controller.ConnectionCheckController;
import org.eblocker.server.http.controller.ControlBarController;
import org.eblocker.server.http.controller.CustomDomainFilterConfigController;
import org.eblocker.server.http.controller.CustomerInfoController;
import org.eblocker.server.http.controller.DashboardCardController;
import org.eblocker.server.http.controller.DeveloperConsoleController;
import org.eblocker.server.http.controller.DeveloperController;
import org.eblocker.server.http.controller.DeviceController;
import org.eblocker.server.http.controller.DeviceRegistrationController;
import org.eblocker.server.http.controller.DiagnosticToolsController;
import org.eblocker.server.http.controller.DnsController;
import org.eblocker.server.http.controller.DoctorController;
import org.eblocker.server.http.controller.DomainRecorderController;
import org.eblocker.server.http.controller.DomainWhiteListController;
import org.eblocker.server.http.controller.EventController;
import org.eblocker.server.http.controller.FactoryResetController;
import org.eblocker.server.http.controller.FeatureController;
import org.eblocker.server.http.controller.FeatureToggleController;
import org.eblocker.server.http.controller.FilterController;
import org.eblocker.server.http.controller.FilterStatisticsController;
import org.eblocker.server.http.controller.MessageCenterController;
import org.eblocker.server.http.controller.MobileConnectionCheckController;
import org.eblocker.server.http.controller.MobileDnsCheckController;
import org.eblocker.server.http.controller.NetworkController;
import org.eblocker.server.http.controller.OpenVpnController;
import org.eblocker.server.http.controller.OpenVpnServerController;
import org.eblocker.server.http.controller.PageContextController;
import org.eblocker.server.http.controller.ParentalControlController;
import org.eblocker.server.http.controller.ParentalControlFilterListsController;
import org.eblocker.server.http.controller.ProductMigrationController;
import org.eblocker.server.http.controller.RecordingController;
import org.eblocker.server.http.controller.RedirectController;
import org.eblocker.server.http.controller.ReminderController;
import org.eblocker.server.http.controller.RestoreFromBackupController;
import org.eblocker.server.http.controller.SSLController;
import org.eblocker.server.http.controller.SettingsController;
import org.eblocker.server.http.controller.SetupWizardController;
import org.eblocker.server.http.controller.SplashController;
import org.eblocker.server.http.controller.TasksController;
import org.eblocker.server.http.controller.TimestampController;
import org.eblocker.server.http.controller.TimezoneController;
import org.eblocker.server.http.controller.TosController;
import org.eblocker.server.http.controller.TransactionRecorderController;
import org.eblocker.server.http.controller.UpdateController;
import org.eblocker.server.http.controller.UserAgentController;
import org.eblocker.server.http.controller.UserController;
import org.eblocker.server.http.controller.boot.DiagnosticsReportController;
import org.eblocker.server.http.controller.boot.SystemStatusController;
import org.eblocker.server.http.controller.impl.WireGuardServerControllerImpl;
import org.eblocker.server.http.model.WireGuardAuthorizationView;
import org.eblocker.server.http.model.WireGuardPeerAuthorization;
import org.eblocker.server.http.model.WireGuardServerStatusView;
import org.eblocker.server.http.security.AppContext;
import org.eblocker.server.http.security.DashboardAuthorizationProcessor;
import org.eblocker.server.http.security.JsonWebTokenHandler;
import org.eblocker.server.http.security.SecurityProcessor;
import org.eblocker.server.http.security.TokenInfo;
import org.eblocker.server.http.security.TokenRevocationService;
import org.eblocker.server.http.service.DeveloperConsoleService;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.service.WireGuardAuthorizationManagementService;
import org.eblocker.server.http.service.WireGuardClientConfigurationService;
import org.eblocker.server.http.service.WireGuardPeerService;
import org.eblocker.server.http.service.WireGuardServerService;
import org.eblocker.server.http.web.WebServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireGuardPhase4ApiHttpTest {

    private EblockerHttpsServer httpsServer;
    private WebServer.BoundConnector connector;
    private int port;

    @BeforeEach
    void setUp() throws Exception {
        httpsServer = createServer();
        connector = httpsServer.getWebServer().bindHttp(0);
        port = connector.getLocalPort();
        assertTrue(port > 0);
    }

    @AfterEach
    void tearDown() {
        if (connector != null) {
            connector.close();
        }
        if (httpsServer != null) {
            httpsServer.stop();
        }
    }

    @Test
    void authorizationPutsReturn400ForNonBooleanJsonWithoutRawJacksonMessage() throws Exception {
        String[] bodies = {"{}", "{\"a\":1}", "\"true\"", "1", "[]", "null", "{bad", "true false"};
        for (String body : bodies) {
            HttpResult device = send("PUT",
                    "/api/adminconsole/developer/wireguard/authorization/devices/device%3Aabc",
                    body, "admin-token");
            assertEquals(400, device.status, body + " -> " + device.bodyText());
            assertTrue(device.bodyText().contains("adminconsole.developer.error.wireguardInvalidAuthorization"),
                    device.bodyText());
            assertNoRawJackson(device.bodyText());

            HttpResult user = send("PUT",
                    "/api/adminconsole/developer/wireguard/authorization/users/20",
                    body, "admin-token");
            assertEquals(400, user.status, body + " -> " + user.bodyText());
            assertTrue(user.bodyText().contains("adminconsole.developer.error.wireguardInvalidAuthorization"),
                    user.bodyText());
            assertNoRawJackson(user.bodyText());
        }
    }

    @Test
    void peerDeviceAndCreatePeerReturnStable400KeysWithoutRawJackson() throws Exception {
        String[] badBodies = {"{}", "{\"deviceId\":123}", "\"true\"", "[]", "null", "{bad", ""};
        for (String body : badBodies) {
            HttpResult bind = send("PUT",
                    "/api/adminconsole/developer/wireguard/peers/7/device", body, "admin-token");
            assertEquals(400, bind.status, body + " -> " + bind.bodyText());
            assertTrue(bind.bodyText().contains("adminconsole.developer.error.wireguardInvalidDevice"),
                    bind.bodyText());
            assertNoRawJackson(bind.bodyText());
        }

        HttpResult bindOk = send("PUT",
                "/api/adminconsole/developer/wireguard/peers/7/device",
                "{\"deviceId\":\"device:abc\"}", "admin-token");
        assertEquals(200, bindOk.status, bindOk.bodyText());

        HttpResult badDevice = send("POST",
                "/api/adminconsole/developer/wireguard/peers",
                "{\"name\":\"bad-dev-peer\",\"deviceId\":\"device:nope\"}", "admin-token");
        assertEquals(400, badDevice.status, badDevice.bodyText());
        assertTrue(badDevice.bodyText().contains("adminconsole.developer.error.wireguardInvalidDevice"),
                badDevice.bodyText());
        assertFalse(badDevice.bodyText().contains("wireguardInvalidPeerName"), badDevice.bodyText());
        assertNoRawJackson(badDevice.bodyText());

        HttpResult badType = send("POST",
                "/api/adminconsole/developer/wireguard/peers",
                "{\"name\":\"bad-dev-peer\",\"deviceId\":123}", "admin-token");
        assertEquals(400, badType.status, badType.bodyText());
        assertTrue(badType.bodyText().contains("adminconsole.developer.error.wireguardInvalidDevice"),
                badType.bodyText());
        assertNoRawJackson(badType.bodyText());

        HttpResult duplicate = send("POST",
                "/api/adminconsole/developer/wireguard/peers",
                "{\"name\":\"dup-peer\",\"deviceId\":\"device:bound\"}", "admin-token");
        assertEquals(409, duplicate.status, duplicate.bodyText());
        assertTrue(duplicate.bodyText().contains("adminconsole.developer.error.wireguardPeerUpdateFailed"),
                duplicate.bodyText());

        HttpResult createOk = send("POST",
                "/api/adminconsole/developer/wireguard/peers",
                "{\"name\":\"ok-peer\",\"deviceId\":\"device:abc\"}", "admin-token");
        assertEquals(201, createOk.status, createOk.bodyText());
        assertTrue(createOk.bodyText().contains("\"id\":7"), createOk.bodyText());

        HttpResult malformedCreate = send("POST",
                "/api/adminconsole/developer/wireguard/peers", "{bad", "admin-token");
        assertEquals(400, malformedCreate.status, malformedCreate.bodyText());
        assertTrue(malformedCreate.bodyText().contains("adminconsole.developer.error.invalidRequest"),
                malformedCreate.bodyText());
        assertNoRawJackson(malformedCreate.bodyText());
    }

    @Test
    void modeEndpointAndRoutingRejectMalformedTrailingAndNonObjectBodies() throws Exception {
        String[] badBodies = {"{bad", "[]", "null", "\"AUS\""};
        for (String body : badBodies) {
            HttpResult mode = send("PUT", "/api/adminconsole/developer/wireguard/mode", body, "admin-token");
            assertEquals(400, mode.status, body + " -> " + mode.bodyText());
            assertTrue(mode.bodyText().contains("adminconsole.developer.error.invalidRequest"),
                    mode.bodyText());
            assertNoRawJackson(mode.bodyText());

            HttpResult endpoint = send("PUT", "/api/adminconsole/developer/wireguard/endpoint",
                    body, "admin-token");
            assertEquals(400, endpoint.status, body + " -> " + endpoint.bodyText());
            assertTrue(endpoint.bodyText().contains("adminconsole.developer.error.wireguardInvalidEndpoint"),
                    endpoint.bodyText());
            assertNoRawJackson(endpoint.bodyText());

            HttpResult routing = send("PUT", "/api/adminconsole/developer/wireguard/peers/7/routing",
                    body, "admin-token");
            assertEquals(400, routing.status, body + " -> " + routing.bodyText());
            assertTrue(routing.bodyText().contains("adminconsole.developer.error.invalidRequest"),
                    routing.bodyText());
            assertNoRawJackson(routing.bodyText());
        }

        String[] trailingBodies = {
                "{\"mode\":\"LITE\"} trailing",
                "{\"type\":\"FIXED_IP\",\"host\":\"203.0.113.42\"} trailing",
                "{\"tunnelMode\":\"FULL_TUNNEL\"} trailing"};
        String[] paths = {
                "/api/adminconsole/developer/wireguard/mode",
                "/api/adminconsole/developer/wireguard/endpoint",
                "/api/adminconsole/developer/wireguard/peers/7/routing"};
        String[] keys = {
                "adminconsole.developer.error.invalidRequest",
                "adminconsole.developer.error.wireguardInvalidEndpoint",
                "adminconsole.developer.error.invalidRequest"};
        for (int i = 0; i < trailingBodies.length; i++) {
            HttpResult result = send("PUT", paths[i], trailingBodies[i], "admin-token");
            assertEquals(400, result.status, trailingBodies[i] + " -> " + result.bodyText());
            assertTrue(result.bodyText().contains(keys[i]), result.bodyText());
            assertNoRawJackson(result.bodyText());
        }

        HttpResult modeOk = send("PUT", "/api/adminconsole/developer/wireguard/mode",
                "{\"mode\":\"LITE\"}", "admin-token");
        assertEquals(200, modeOk.status, modeOk.bodyText());
        HttpResult endpointOk = send("PUT", "/api/adminconsole/developer/wireguard/endpoint",
                "{\"type\":\"FIXED_IP\",\"host\":\"203.0.113.42\"}", "admin-token");
        assertEquals(200, endpointOk.status, endpointOk.bodyText());
        assertTrue(endpointOk.bodyText().contains("203.0.113.42"), endpointOk.bodyText());
        HttpResult routingOk = send("PUT", "/api/adminconsole/developer/wireguard/peers/7/routing",
                "{\"tunnelMode\":\"FULL_TUNNEL\"}", "admin-token");
        assertEquals(200, routingOk.status, routingOk.bodyText());
    }

    private void assertNoRawJackson(String body) {
        assertFalse(body.contains("Cannot deserialize"), body);
        assertFalse(body.contains("java.lang"), body);
        assertFalse(body.contains("Jackson"), body);
        assertFalse(body.contains("StreamReadFeature"), body);
        assertFalse(body.contains("line: 1"), body);
    }

    private HttpResult send(String method, String path, String body, String token) throws Exception {
        URI uri = URI.create("http://127.0.0.1:" + port + path);
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10));
        if (body == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            builder.header("Content-Type", "application/json");
            builder.method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        }
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        HttpResponse<byte[]> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
        return new HttpResult(response.statusCode(), response.headers().map(), response.body());
    }

    private static final class HttpResult {
        private final int status;
        private final Map<String, List<String>> headers;
        private final byte[] body;

        private HttpResult(int status, Map<String, List<String>> headers, byte[] body) {
            this.status = status;
            this.headers = headers;
            this.body = body;
        }

        private String bodyText() {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    private EblockerHttpsServer createServer() {
        DeveloperModeService developerModeService = Mockito.mock(DeveloperModeService.class);
        Mockito.when(developerModeService.isActive()).thenReturn(true);
        WireGuardServerService serverService = Mockito.mock(WireGuardServerService.class);
        Mockito.when(serverService.getMode()).thenReturn(WireGuardExperimentMode.LITE);
        WireGuardAuthorizationManagementService management =
                Mockito.mock(WireGuardAuthorizationManagementService.class);
        WireGuardPeer peer = new WireGuardPeer();
        peer.setId(7);
        peer.setName("Phone");
        peer.setAllowedIp("10.13.13.2/32");
        peer.setAllowLanAccess(false);
        Mockito.when(management.getPeerAuthorization(peer))
                .thenReturn(WireGuardPeerAuthorization.unbound(peer));
        Mockito.when(management.getDeviceAuthorization("device:abc"))
                .thenReturn(new WireGuardAuthorizationView("device:abc", true, true, true, 10,
                        true, true, true, "ALLOWED"));
        Mockito.when(management.setDeviceAuthorization(Mockito.anyString(), Mockito.anyBoolean()))
                .thenReturn(true);
        Mockito.when(management.setUserAuthorization(Mockito.anyInt(), Mockito.anyBoolean()))
                .thenReturn(true);
        WireGuardPeerService peerService = Mockito.mock(WireGuardPeerService.class);
        Mockito.when(peerService.setDeviceBinding(7, "device:abc")).thenReturn(true);
        Mockito.when(peerService.getPeer(7)).thenReturn(peer);
        Mockito.when(peerService.createPeer("ok-peer", WireGuardExperimentMode.LITE, "device:abc"))
                .thenReturn(peer);
        Mockito.when(peerService.createPeer("bad-dev-peer", WireGuardExperimentMode.LITE, "device:nope"))
                .thenThrow(new WireGuardPeerService.InvalidDeviceException("WireGuard target device not found."));
        Mockito.when(peerService.createPeer("dup-peer", WireGuardExperimentMode.LITE, "device:bound"))
                .thenThrow(new WireGuardPeerService.DeviceAlreadyBoundException("Device is already bound to another WireGuard peer."));
        WireGuardServerStatusView status = new WireGuardServerStatusView();
        status.setMode("LITE");
        Mockito.when(serverService.getStatus()).thenReturn(status);
        Mockito.when(serverService.applyMode(Mockito.any(), Mockito.anyBoolean())).thenReturn(status);
        Mockito.when(serverService.isRoutingApiAvailable()).thenReturn(true);
        Mockito.when(peerService.setRouting(Mockito.eq(7),
                Mockito.eq(WireGuardTunnelMode.FULL_TUNNEL), Mockito.eq(List.of()))).thenReturn(true);
        WireGuardClientConfigurationService clientConfigService =
                Mockito.mock(WireGuardClientConfigurationService.class);
        Mockito.when(clientConfigService.resolveAllowedIps(peer)).thenReturn(List.of("0.0.0.0/0"));
        WireGuardEndpointConfig endpointConfig =
                new WireGuardEndpointConfig(WireGuardEndpointType.FIXED_IP, "203.0.113.42");
        Mockito.when(clientConfigService.getEndpointConfig()).thenReturn(endpointConfig);
        Mockito.when(clientConfigService.setEndpointConfig(Mockito.any())).thenReturn(endpointConfig);
        WireGuardServerControllerImpl wireGuardController = new WireGuardServerControllerImpl(
                developerModeService, serverService, peerService, clientConfigService, management);

        JsonWebTokenHandler tokenHandler = Mockito.mock(JsonWebTokenHandler.class);
        Mockito.when(tokenHandler.verifyToken("admin-token")).thenReturn(
                new TokenInfo(AppContext.ADMINCONSOLE, Long.MAX_VALUE, Long.MAX_VALUE, true));
        SecurityProcessor securityProcessor = new SecurityProcessor(tokenHandler, new TokenRevocationService(null));

        return new EblockerHttpsServer(
                0,
                0,
                false,
                1024 * 1024,
                securityProcessor,
                Mockito.mock(DashboardAuthorizationProcessor.class),
                Mockito.mock(StartupStatusReporter.class),
                Mockito.mock(BaseURLs.class),
                Mockito.mock(StaticFileController.class),
                Mockito.mock(DiagnosticsReportController.class),
                Mockito.mock(SystemStatusController.class),
                Mockito.mock(SSLContextHandler.class),
                Mockito.mock(AnonymousController.class),
                Mockito.mock(AppWhitelistModuleController.class),
                Mockito.mock(AuthenticationController.class),
                Mockito.mock(ControlBarController.class),
                Mockito.mock(SplashController.class),
                Mockito.mock(DeviceController.class),
                Mockito.mock(DeviceRegistrationController.class),
                Mockito.mock(DeveloperController.class),
                Mockito.mock(DeveloperConsoleController.class),
                Mockito.mock(DeveloperConsoleService.class),
                Mockito.mock(DnsController.class),
                Mockito.mock(DomainWhiteListController.class),
                Mockito.mock(EventController.class),
                Mockito.mock(FactoryResetController.class),
                Mockito.mock(FeatureToggleController.class),
                Mockito.mock(FilterController.class),
                Mockito.mock(MessageCenterController.class),
                Mockito.mock(NetworkController.class),
                Mockito.mock(OpenVpnController.class),
                Mockito.mock(OpenVpnServerController.class),
                Mockito.mock(PageContextController.class),
                Mockito.mock(ParentalControlController.class),
                Mockito.mock(ParentalControlFilterListsController.class),
                Mockito.mock(RecordingController.class),
                Mockito.mock(RedirectController.class),
                Mockito.mock(ReminderController.class),
                Mockito.mock(RestoreFromBackupController.class),
                Mockito.mock(SSLController.class),
                Mockito.mock(SettingsController.class),
                Mockito.mock(SetupWizardController.class),
                Mockito.mock(TimestampController.class),
                Mockito.mock(TimezoneController.class),
                Mockito.mock(TransactionRecorderController.class),
                Mockito.mock(UpdateController.class),
                Mockito.mock(UserAgentController.class),
                Mockito.mock(UserController.class),
                Mockito.mock(ProductMigrationController.class),
                Mockito.mock(DashboardCardController.class),
                Mockito.mock(CustomerInfoController.class),
                Mockito.mock(FeatureController.class),
                Mockito.mock(MobileConnectionCheckController.class),
                Mockito.mock(MobileDnsCheckController.class),
                Mockito.mock(TosController.class),
                Mockito.mock(FilterStatisticsController.class),
                Mockito.mock(ConfigurationBackupController.class),
                Mockito.mock(CustomDomainFilterConfigController.class),
                Mockito.mock(CentralDomainRuleController.class),
                Mockito.mock(TasksController.class),
                Mockito.mock(ConnectionCheckController.class),
                Mockito.mock(BlockerController.class),
                Mockito.mock(DomainRecorderController.class),
                Mockito.mock(DoctorController.class),
                Mockito.mock(DiagnosticToolsController.class),
                Mockito.mock(org.eblocker.server.http.controller.StatisticsController.class),
                wireGuardController
        );
    }
}
