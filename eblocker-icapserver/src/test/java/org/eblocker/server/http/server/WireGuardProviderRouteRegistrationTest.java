package org.eblocker.server.http.server;

import io.netty.handler.codec.http.HttpMethod;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.status.StartupStatusReporter;
import org.eblocker.server.common.system.FatalErrorHandler;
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
import org.eblocker.server.http.controller.WireGuardServerController;
import org.eblocker.server.http.controller.boot.DiagnosticsReportController;
import org.eblocker.server.http.controller.boot.SystemStatusController;
import org.eblocker.server.http.controller.impl.WireGuardProviderControllerImpl;
import org.eblocker.server.http.model.WireGuardProviderClientConfigView;
import org.eblocker.server.http.model.WireGuardProviderImportResult;
import org.eblocker.server.http.model.WireGuardProviderPreflightReport;
import org.eblocker.server.http.model.WireGuardProviderProfileView;
import org.eblocker.server.http.model.WireGuardProviderRoutingRequest;
import org.eblocker.server.http.model.WireGuardProviderRoutingView;
import org.eblocker.server.http.model.WireGuardProviderStatusView;
import org.eblocker.server.http.security.AppContext;
import org.eblocker.server.http.security.DashboardAuthorizationProcessor;
import org.eblocker.server.http.security.JsonWebTokenHandler;
import org.eblocker.server.http.security.SecurityProcessor;
import org.eblocker.server.http.security.TokenInfo;
import org.eblocker.server.http.security.TokenRevocationService;
import org.eblocker.server.http.service.DeveloperConsoleService;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.service.WireGuardProviderService;
import org.eblocker.server.http.service.WireGuardProviderValidator;
import org.eblocker.server.http.web.RouteMapping;
import org.eblocker.server.http.web.WebServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.lang.reflect.Field;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

class WireGuardProviderRouteRegistrationTest {

    private static final String PROVIDER_BASE = "/api/adminconsole/developer/wireguard/provider";
    private static final String TOKEN = "test-admin-token";

    private DeveloperModeService developerModeService;
    private WireGuardProviderService providerService;
    private EblockerHttpsServer server;
    private int httpPort;

    @BeforeEach
    void setUp() throws Throwable {
        developerModeService = Mockito.mock(DeveloperModeService.class);
        when(developerModeService.isActive()).thenReturn(false);
        providerService = Mockito.mock(WireGuardProviderService.class);

        WireGuardProviderStatusView status = new WireGuardProviderStatusView();
        status.setState("CONNECTED");
        status.setInterfaceName("wg1");
        when(providerService.getStatus()).thenReturn(status);
        WireGuardProviderProfileView profile = new WireGuardProviderProfileView();
        profile.setId(1);
        profile.setName("Work");
        when(providerService.listProfiles()).thenReturn(List.of(profile));
        when(providerService.getProfileView(1)).thenReturn(profile);
        when(providerService.createProfile(any(), eq(false))).thenReturn(profile);
        when(providerService.updateProfile(eq(1), any(), eq(false))).thenReturn(profile);
        when(providerService.deleteProfile(1)).thenReturn(true);
        when(providerService.enableProfile(1)).thenReturn(status);
        WireGuardProviderRoutingView routing = new WireGuardProviderRoutingView();
        routing.setProfileId(1);
        routing.setRoutingMode("FULL_TUNNEL");
        when(providerService.getRouting(1)).thenReturn(routing);
        WireGuardProviderPreflightReport report = new WireGuardProviderPreflightReport();
        report.setPassed(true);
        when(providerService.getPreflight(any())).thenReturn(report);
        when(providerService.getClientConfig(1)).thenReturn(
                new WireGuardProviderClientConfigView(1, "[Interface]\nPrivateKey = test-placeholder\n"));
        when(providerService.renderQrPng(1)).thenReturn(new byte[]{0x01, 0x02, 0x03});

        WireGuardProviderControllerImpl providerController = new WireGuardProviderControllerImpl(
                developerModeService, providerService);

        JsonWebTokenHandler tokenHandler = Mockito.mock(JsonWebTokenHandler.class);
        when(tokenHandler.verifyToken(TOKEN))
                .thenReturn(new TokenInfo(AppContext.ADMINCONSOLE, Long.MAX_VALUE, 3600, true, 0));
        SecurityProcessor securityProcessor = new SecurityProcessor(tokenHandler,
                new TokenRevocationService(Mockito.mock(DataSource.class)));

        server = new EblockerHttpsServer(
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
                Mockito.mock(WireGuardServerController.class),
                providerController,
                FatalErrorHandler.noOp());
        RouteMapping mapping = server.getWebServer().buildRouteMapping();
        List<org.eblocker.server.http.web.Route> getRoutes = mapping.getRoutesFor(HttpMethod.GET);
        assertFalse(getRoutes.isEmpty());
        assertEquals("static.route", getRoutes.get(getRoutes.size() - 1).getName(),
                "static-file catch-all must remain the last GET route");
        server.run();
        Field httpChannelField = EblockerHttpsServer.class.getDeclaredField("httpChannel");
        httpChannelField.setAccessible(true);
        WebServer.BoundConnector httpChannel = (WebServer.BoundConnector) httpChannelField.get(server);
        assertNotNull(httpChannel);
        httpPort = httpChannel.getLocalPort();
        assertTrue(httpPort > 0);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    @Test
    void providerGetRoutesReturnJsonInsteadOfStaticFile404WithAuthGating() throws Exception {
        HttpResponse<String> unauth = send("GET", PROVIDER_BASE + "/status", null, null);
        assertEquals(401, unauth.statusCode(), unauth.body());
        assertTrue(unauth.body().contains("error.token.none"), unauth.body());

        HttpResponse<String> inactive = send("GET", PROVIDER_BASE + "/status", null, TOKEN);
        assertEquals(403, inactive.statusCode(), inactive.body());
        assertTrue(inactive.body().contains("adminconsole.developer.error.inactive"), inactive.body());

        when(developerModeService.isActive()).thenReturn(true);

        HttpResponse<String> status = send("GET", PROVIDER_BASE + "/status", null, TOKEN);
        assertEquals(200, status.statusCode(), status.body());
        assertTrue(status.body().contains("\"state\":\"CONNECTED\""), status.body());
        assertTrue(status.body().contains("\"interfaceName\":\"wg1\""), status.body());

        HttpResponse<String> profiles = send("GET", PROVIDER_BASE + "/profiles", null, TOKEN);
        assertEquals(200, profiles.statusCode(), profiles.body());
        assertTrue(profiles.body().contains("\"id\":1"), profiles.body());
        assertTrue(profiles.body().contains("\"name\":\"Work\""), profiles.body());

        HttpResponse<String> profile = send("GET", PROVIDER_BASE + "/profiles/1", null, TOKEN);
        assertEquals(200, profile.statusCode(), profile.body());
        assertTrue(profile.body().contains("\"name\":\"Work\""), profile.body());

        HttpResponse<String> routing = send("GET", PROVIDER_BASE + "/profiles/1/routing", null, TOKEN);
        assertEquals(200, routing.statusCode(), routing.body());
        assertTrue(routing.body().contains("\"routingMode\":\"FULL_TUNNEL\""), routing.body());

        HttpResponse<String> preflight = send("GET", PROVIDER_BASE + "/preflight?profileId=1", null, TOKEN);
        assertEquals(200, preflight.statusCode(), preflight.body());
        assertTrue(preflight.body().contains("\"passed\":true"), preflight.body());

        HttpResponse<String> clientConfig = send("GET",
                PROVIDER_BASE + "/profiles/1/client-config", null, TOKEN);
        assertEquals(200, clientConfig.statusCode(), clientConfig.body());
        assertTrue(clientConfig.body().contains("test-placeholder"), clientConfig.body());
        assertTrue(header(clientConfig, "cache-control").contains("no-store"),
                String.valueOf(header(clientConfig, "cache-control")));

        HttpResponse<byte[]> qr = sendBytes("GET", PROVIDER_BASE + "/profiles/1/qrcode", null, TOKEN);
        assertEquals(200, qr.statusCode());
        assertTrue(header(qr, "content-type").startsWith("image/png"), header(qr, "content-type"));
        assertTrue(header(qr, "cache-control").contains("no-store"),
                String.valueOf(header(qr, "cache-control")));
        assertTrue(qr.body().length > 0);
    }

    @Test
    void providerMutatingRoutesStillWorkWithAuthentication() throws Exception {
        when(developerModeService.isActive()).thenReturn(true);

        HttpResponse<String> unauthDelete = send("DELETE", PROVIDER_BASE + "/profiles/1", null, null);
        assertEquals(401, unauthDelete.statusCode(), unauthDelete.body());

        HttpResponse<String> create = send("POST", PROVIDER_BASE + "/profiles", "{}", TOKEN);
        assertEquals(201, create.statusCode(), create.body());
        assertTrue(create.body().contains("\"name\":\"Work\""), create.body());

        HttpResponse<String> update = send("PUT", PROVIDER_BASE + "/profiles/1", "{}", TOKEN);
        assertEquals(200, update.statusCode(), update.body());
        assertTrue(update.body().contains("\"name\":\"Work\""), update.body());

        HttpResponse<String> enable = send("PUT", PROVIDER_BASE + "/profiles/1/enabled",
                "{\"enabled\":true}", TOKEN);
        assertEquals(200, enable.statusCode(), enable.body());
        assertTrue(enable.body().contains("\"state\":\"CONNECTED\""), enable.body());

        HttpResponse<String> delete = send("DELETE", PROVIDER_BASE + "/profiles/1", null, TOKEN);
        assertEquals(200, delete.statusCode(), delete.body());
        assertTrue(delete.body().contains("true"), delete.body());

        Mockito.verify(providerService).createProfile(any(byte[].class), eq(false));
        Mockito.verify(providerService).updateProfile(eq(1), any(byte[].class), eq(false));
        Mockito.verify(providerService).enableProfile(1);
        Mockito.verify(providerService).deleteProfile(1);
    }

    @Test
    void providerMutatingBodyEndpointsRejectMalformedTrailingAndWrongTypedJson() throws Exception {
        when(developerModeService.isActive()).thenReturn(true);
        WireGuardProviderValidator validator = new WireGuardProviderValidator();
        WireGuardProviderProfileView profileView = new WireGuardProviderProfileView();
        profileView.setId(1);
        profileView.setName("Work");
        when(providerService.createProfile(any(), eq(false))).thenAnswer(invocation -> {
            validator.parseProfileJson(invocation.getArgument(0), null);
            return profileView;
        });
        when(providerService.updateProfile(eq(1), any(), eq(false))).thenAnswer(invocation -> {
            validator.parseProfileJson(invocation.getArgument(1), null);
            return profileView;
        });

        String validProfile = "{\"name\":\"Work\",\"addresses\":[\"10.99.0.2/32\"],"
                + "\"peers\":[{\"publicKey\":\"BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=\","
                + "\"endpoint\":\"vpn.example.com\",\"port\":51820}]}";
        String[] invalidProfileBodies = {"{bad", "[]", "\"text\"", "null", "",
                validProfile + " trailing"};
        for (String body : invalidProfileBodies) {
            HttpResponse<String> create = send("POST", PROVIDER_BASE + "/profiles", body, TOKEN);
            assertEquals(400, create.statusCode(), body + " -> " + create.body());
            assertTrue(create.body().contains("profile_invalid"), create.body());
            assertTrue(create.body().contains("adminconsole.developer.error.wireguardProviderInvalidProfile"),
                    create.body());
            assertTrue(create.body().contains("invalid_json") || create.body().contains("body_empty"),
                    create.body());
            assertNoRawJackson(create.body());

            HttpResponse<String> update = send("PUT", PROVIDER_BASE + "/profiles/1", body, TOKEN);
            assertEquals(400, update.statusCode(), body + " -> " + update.body());
            assertTrue(update.body().contains("profile_invalid"), update.body());
            assertTrue(update.body().contains("adminconsole.developer.error.wireguardProviderInvalidProfile"),
                    update.body());
            assertNoRawJackson(update.body());
        }
        HttpResponse<String> createOk = send("POST", PROVIDER_BASE + "/profiles", validProfile, TOKEN);
        assertEquals(201, createOk.statusCode(), createOk.body());
        HttpResponse<String> updateOk = send("PUT", PROVIDER_BASE + "/profiles/1", validProfile, TOKEN);
        assertEquals(200, updateOk.statusCode(), updateOk.body());

        WireGuardProviderRoutingView routingView = new WireGuardProviderRoutingView();
        routingView.setProfileId(1);
        routingView.setRoutingMode("LAN_ONLY");
        when(providerService.updateRouting(eq(1), any(WireGuardProviderRoutingRequest.class)))
                .thenReturn(routingView);
        String[] invalidRoutingBodies = {"{bad", "[]", "\"text\"", "null", "",
                "{\"routingMode\":\"LAN_ONLY\"} trailing",
                "{\"routingMode\":123}",
                "{\"customAllowedIps\":\"not-an-array\"}"};
        assertProviderBadRequestBodies(PROVIDER_BASE + "/profiles/1/routing", invalidRoutingBodies);
        HttpResponse<String> routingOk = send("PUT", PROVIDER_BASE + "/profiles/1/routing",
                "{\"routingMode\":\"LAN_ONLY\",\"customAllowedIps\":[]}", TOKEN);
        assertEquals(200, routingOk.statusCode(), routingOk.body());
        assertTrue(routingOk.body().contains("\"routingMode\":\"LAN_ONLY\""), routingOk.body());

        WireGuardProviderProfileView devicesView = new WireGuardProviderProfileView();
        devicesView.setId(1);
        when(providerService.setDevices(eq(1), Mockito.anyList(), eq(true))).thenReturn(devicesView);
        String[] invalidDevicesBodies = {"{bad", "[]", "\"text\"", "null", "",
                "{\"deviceIds\":[\"dev1\"]} trailing",
                "{\"deviceIds\":\"dev1\"}",
                "{\"deviceIds\":[1]}",
                "{\"force\":\"true\"}",
                "{\"force\":1}"};
        assertProviderBadRequestBodies(PROVIDER_BASE + "/profiles/1/devices", invalidDevicesBodies);
        HttpResponse<String> devicesOk = send("PUT", PROVIDER_BASE + "/profiles/1/devices",
                "{\"deviceIds\":[\"dev1\"],\"force\":true}", TOKEN);
        assertEquals(200, devicesOk.statusCode(), devicesOk.body());

        String[] invalidEnabledBodies = {"{bad", "[]", "\"true\"", "null", "",
                "{\"enabled\":true} trailing",
                "{}",
                "{\"enabled\":\"true\"}",
                "{\"enabled\":1}",
                "{\"enabled\":[]}"};
        assertProviderBadRequestBodies(PROVIDER_BASE + "/profiles/1/enabled", invalidEnabledBodies);
        HttpResponse<String> enabledOk = send("PUT", PROVIDER_BASE + "/profiles/1/enabled",
                "{\"enabled\":true}", TOKEN);
        assertEquals(200, enabledOk.statusCode(), enabledOk.body());
        assertTrue(enabledOk.body().contains("\"state\":\"CONNECTED\""), enabledOk.body());

        WireGuardProviderImportResult importResult = new WireGuardProviderImportResult();
        importResult.setValid(true);
        when(providerService.importConf(any(), eq(null), eq(false))).thenReturn(importResult);
        HttpResponse<String> importPreview = sendWithContentType("POST",
                PROVIDER_BASE + "/profiles/import", "[Interface]\n", TOKEN, "text/plain; charset=utf-8");
        assertEquals(200, importPreview.statusCode(), importPreview.body());
        Mockito.verify(providerService).importConf(any(), eq(null), eq(false));
        HttpResponse<String> importWrongType = send("POST",
                PROVIDER_BASE + "/profiles/import", "[Interface]\n", TOKEN);
        assertEquals(400, importWrongType.statusCode(), importWrongType.body());
        assertTrue(importWrongType.body().contains("adminconsole.developer.error.invalidRequest"),
                importWrongType.body());
        assertNoRawJackson(importWrongType.body());
    }

    private void assertProviderBadRequestBodies(String path, String[] bodies) throws Exception {
        for (String body : bodies) {
            HttpResponse<String> response = send("PUT", path, body, TOKEN);
            assertEquals(400, response.statusCode(), path + " " + body + " -> " + response.body());
            assertTrue(response.body().contains("adminconsole.developer.error.wireguardProviderInvalidRequest"),
                    response.body());
            assertNoRawJackson(response.body());
        }
    }

    private static void assertNoRawJackson(String body) {
        assertFalse(body.contains("Cannot deserialize"), body);
        assertFalse(body.contains("java.lang"), body);
        assertFalse(body.contains("Jackson"), body);
        assertFalse(body.contains("StreamReadFeature"), body);
        assertFalse(body.contains("line: 1"), body);
    }

    private HttpResponse<String> send(String method, String path, String body, String token) throws Exception {
        return sendWithContentType(method, path, body, token, "application/json");
    }

    private HttpResponse<String> sendWithContentType(String method, String path, String body, String token,
                                                     String contentType) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + httpPort + path))
                .timeout(Duration.ofSeconds(10));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            builder.header("Content-Type", contentType)
                    .method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<byte[]> sendBytes(String method, String path, String body, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + httpPort + path))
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
        return HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private static String header(HttpResponse<?> response, String name) {
        return response.headers().firstValue(name).orElse("");
    }
}
