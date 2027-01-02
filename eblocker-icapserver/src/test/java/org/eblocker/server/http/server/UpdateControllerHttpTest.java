package org.eblocker.server.http.server;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.scheduler.BlockerUpdateScheduler;
import org.eblocker.server.common.status.StartupStatusReporter;
import org.eblocker.server.common.update.AutomaticUpdater;
import org.eblocker.server.common.update.SystemUpdater;
import org.eblocker.server.common.update.SystemUpdater.State;
import org.eblocker.server.common.data.UpdatingStatus;
import org.eblocker.server.http.controller.*;
import org.eblocker.server.http.controller.boot.DiagnosticsReportController;
import org.eblocker.server.http.controller.boot.SystemStatusController;
import org.eblocker.server.http.controller.impl.UpdateControllerImpl;
import org.eblocker.server.http.security.AppContext;
import org.eblocker.server.http.security.DashboardAuthorizationProcessor;
import org.eblocker.server.http.security.JsonWebTokenHandler;
import org.eblocker.server.http.security.SecurityProcessor;
import org.eblocker.server.http.security.TokenInfo;
import org.eblocker.server.http.security.TokenRevocationService;
import org.eblocker.server.http.service.DeveloperConsoleService;
import org.eblocker.server.http.service.ProductInfoService;
import org.eblocker.server.http.service.RegistrationService;
import org.eblocker.server.http.service.SystemStatusService;
import org.eblocker.server.http.web.WebServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UpdateControllerHttpTest {

    private static final String STATUS_PATH = "/api/adminconsole/updates/status";
    private static final String TOKEN = "admin-token";

    private SystemUpdater systemUpdater;
    private EblockerHttpsServer httpsServer;
    private WebServer.BoundConnector connector;
    private int port;

    @BeforeEach
    void setUp() throws Exception {
        systemUpdater = mock(SystemUpdater.class);
        when(systemUpdater.getUpdateStatus()).thenReturn(State.IDLING);
        when(systemUpdater.getUpdatingStatus()).thenReturn(new UpdatingStatus());

        BlockerUpdateScheduler blockerUpdateScheduler = mock(BlockerUpdateScheduler.class);
        UpdateController controller = new UpdateControllerImpl(
                systemUpdater,
                mock(AutomaticUpdater.class),
                mock(RegistrationService.class),
                mock(SystemStatusService.class),
                mock(ProductInfoService.class),
                60,
                blockerUpdateScheduler);

        JsonWebTokenHandler tokenHandler = mock(JsonWebTokenHandler.class);
        when(tokenHandler.verifyToken(TOKEN)).thenReturn(
                new TokenInfo(AppContext.ADMINCONSOLE, Long.MAX_VALUE, Long.MAX_VALUE, true));
        SecurityProcessor securityProcessor = new SecurityProcessor(tokenHandler, new TokenRevocationService(null));

        httpsServer = new EblockerHttpsServer(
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
                controller,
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
                mock(DiagnosticToolsController.class),
                mock(org.eblocker.server.http.controller.StatisticsController.class),
                mock(WireGuardServerController.class));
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
    void recoveryRequestDuringPendingRebootReturns409WithoutStartingRecovery() throws Exception {
        UpdatingStatus current = new UpdatingStatus();
        current.setRebootPending(true);
        current.setDrainState("waiting");
        when(systemUpdater.getUpdatingStatus()).thenReturn(current);

        HttpResult result = send("POST", STATUS_PATH, "{\"recovering\":true}", TOKEN);

        assertEquals(409, result.status, result.body);
        assertTrue(result.body.contains(UpdateControllerImpl.ERROR_RECOVERY_BLOCKED_BY_PENDING_REBOOT),
                result.body);
        assertFalse(result.body.toLowerCase().contains("exception"), result.body);
        verify(systemUpdater, never()).startUpdateRecovery();
    }

    @Test
    void recoveryRequestWithoutPendingRebootStartsRecovery() throws Exception {
        HttpResult result = send("POST", STATUS_PATH, "{\"recovering\":true}", TOKEN);

        assertEquals(200, result.status, result.body);
        JsonNode json = new ObjectMapper().readTree(result.body);
        assertTrue(json.get("recovering").asBoolean(), result.body);
        verify(systemUpdater).startUpdateRecovery();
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
}
