package org.eblocker.server.http.server;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.eblocker.server.common.data.DataSource;
import org.eblocker.server.common.data.ssl.SslExactException;
import org.eblocker.server.common.data.ssl.SslExceptionAuditEntry;
import org.eblocker.server.common.data.ssl.SslTempException;
import org.eblocker.server.common.network.BaseURLs;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.eblocker.server.common.page.PageContextStore;
import org.eblocker.server.common.session.SessionStore;
import org.eblocker.server.common.ssl.SslCertificateClientInstallationTracker;
import org.eblocker.server.common.ssl.SslService;
import org.eblocker.server.common.squid.SquidWarningService;
import org.eblocker.server.common.status.StartupStatusReporter;
import org.eblocker.server.common.system.FatalErrorHandler;
import org.eblocker.server.http.controller.*;
import org.eblocker.server.http.controller.boot.DiagnosticsReportController;
import org.eblocker.server.http.controller.boot.SystemStatusController;
import org.eblocker.server.http.controller.impl.SSLControllerImpl;
import org.eblocker.server.http.model.SslExceptionPreviewView;
import org.eblocker.server.http.model.SslExceptionsOverview;
import org.eblocker.server.http.model.SslExactExceptionResult;
import org.eblocker.server.http.model.SslTempExceptionRequest;
import org.eblocker.server.http.model.SslTempExceptionResult;
import org.eblocker.server.http.model.SslUndoResponse;
import org.eblocker.server.http.ssl.SslDomainSuggestion;
import org.eblocker.server.http.ssl.SslExistingRule;
import org.eblocker.server.http.ssl.SslSuggestionDevice;
import org.eblocker.server.http.ssl.Suggestions;
import org.eblocker.server.common.squid.FailedConnection;
import java.util.LinkedHashMap;
import java.util.Map;
import org.eblocker.server.http.security.AppContext;
import org.eblocker.server.http.security.DashboardAuthorizationProcessor;
import org.eblocker.server.http.security.JsonWebTokenHandler;
import org.eblocker.server.http.security.SecurityProcessor;
import org.eblocker.server.http.security.TokenInfo;
import org.eblocker.server.http.security.TokenRevocationService;
import org.eblocker.server.http.service.AutoTrustAppService;
import org.eblocker.server.http.service.DeveloperConsoleService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.FailedConnectionSuggestionService;
import org.eblocker.server.http.service.ParentalControlService;
import org.eblocker.server.http.service.SSLWhitelistService;
import org.eblocker.server.http.service.SslExceptionService;
import org.eblocker.server.http.service.UserAgentService;
import org.eblocker.server.http.service.UserService;
import org.eblocker.server.http.web.Route;
import org.eblocker.server.http.web.RouteMapping;
import org.eblocker.server.http.web.WebServer;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ConflictException;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.eblocker.server.http.web.exception.ServiceException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.lang.reflect.Field;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

class SslExceptionsHttpTest {
    private static final String BASE = "/api/adminconsole/ssl";
    private static final String TOKEN = "test-admin-token";

    private SslExceptionService exceptionService;
    private FailedConnectionSuggestionService failedConnectionSuggestionService;
    private EblockerHttpsServer server;
    private int httpPort;

    @BeforeEach
    void setUp() throws Throwable {
        exceptionService = Mockito.mock(SslExceptionService.class);

        SslExceptionsOverview overview = new SslExceptionsOverview();
        SslTempException temp = new SslTempException();
        temp.setId("tmp-1");
        temp.setHost("api.example.com");
        temp.setScope(SslTempException.Scope.ALL_DEVICES);
        temp.setState(SslTempException.State.ACTIVE);
        temp.setCreatedAt(Instant.ofEpochSecond(1_700_000_000L));
        temp.setExpiresAt(Instant.ofEpochSecond(1_700_000_600L));
        overview.setTempExceptions(List.of(temp));
        SslExactException exact = new SslExactException();
        exact.setId("exact-1");
        exact.setHost("exact.example.com");
        exact.setEnabled(true);
        overview.setExactExceptions(List.of(exact));
        SslExceptionAuditEntry audit = new SslExceptionAuditEntry();
        audit.setId("audit-1");
        audit.setAction("TEMP_CREATE");
        audit.setTargetId("tmp-1");
        overview.setAudit(List.of(audit));
        when(exceptionService.getOverview()).thenReturn(overview);

        SslTempExceptionResult tempResult = new SslTempExceptionResult(temp, "audit-1",
                "TLS inspection disabled for exact host api.example.com");
        when(exceptionService.createTemporary(any(), anyString())).thenReturn(tempResult);
        when(exceptionService.revokeTemporary(Mockito.eq("tmp-1"), anyString())).thenReturn(temp);
        SslExactException exactModel = exact;
        when(exceptionService.createExact(any(), anyString()))
                .thenReturn(new SslExactExceptionResult(exactModel, "audit-2"));
        when(exceptionService.deleteExact(Mockito.eq("exact-1"), anyString())).thenReturn(exactModel);
        when(exceptionService.undo(Mockito.eq("audit-1"), anyString()))
                .thenReturn(new SslUndoResponse("audit-1", "TEMP_CREATE", "tmp-1", true));
        SslExceptionPreviewView preview = new SslExceptionPreviewView();
        preview.setEffect("TLS inspection disabled for exact host preview.example.com");
        when(exceptionService.preview(any())).thenReturn(preview);

        failedConnectionSuggestionService = Mockito.mock(FailedConnectionSuggestionService.class);
        ObjectMapper objectMapper = new ObjectMapper();
        SSLControllerImpl controller = new SSLControllerImpl(
                Mockito.mock(SslService.class),
                Mockito.mock(SSLWhitelistService.class),
                Mockito.mock(SslCertificateClientInstallationTracker.class),
                Mockito.mock(DeviceService.class),
                Mockito.mock(SessionStore.class),
                Mockito.mock(PageContextStore.class),
                Mockito.mock(UserService.class),
                Mockito.mock(ParentalControlService.class),
                Mockito.mock(SquidWarningService.class),
                failedConnectionSuggestionService,
                Mockito.mock(NetworkStateMachine.class),
                objectMapper,
                Mockito.mock(UserAgentService.class),
                Mockito.mock(AutoTrustAppService.class));
        controller.setSslExceptionService(exceptionService);

        JsonWebTokenHandler tokenHandler = Mockito.mock(JsonWebTokenHandler.class);
        when(tokenHandler.verifyToken(TOKEN))
                .thenReturn(new TokenInfo(AppContext.ADMINCONSOLE, Long.MAX_VALUE, 3600, true, 0));
        SecurityProcessor securityProcessor = new SecurityProcessor(tokenHandler,
                new TokenRevocationService(Mockito.mock(DataSource.class)));

        server = new EblockerHttpsServer(
                0, 0, false, 1024 * 1024,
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
                controller,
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
                Mockito.mock(WireGuardProviderController.class),
                FatalErrorHandler.noOp());

        RouteMapping mapping = server.getWebServer().buildRouteMapping();
        List<Route> getRoutes = mapping.getRoutesFor(HttpMethod.GET);
        assertFalse(getRoutes.isEmpty());
        assertEquals("static.route", getRoutes.get(getRoutes.size() - 1).getName());
        assertNotNull(mapping.getNamedRoute("adminconsole.ssl.exceptions.get", HttpMethod.GET));
        assertEquals(HttpMethod.GET, mapping.getNamedRoute("adminconsole.ssl.exceptions.get", HttpMethod.GET).getMethod());
        assertFalse(mapping.getAllowedMethods(BASE + "/exceptions/temporary").contains(HttpMethod.GET));
        assertFalse(mapping.getAllowedMethods(BASE + "/exceptions/exact").contains(HttpMethod.GET));
        assertFalse(mapping.getAllowedMethods(BASE + "/exceptions/undo/audit-1").contains(HttpMethod.GET));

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
    void overviewRequiresJwtAndReturnsStructuredPayload() throws Exception {
        HttpResponse<String> unauth = send("GET", BASE + "/exceptions", null, null);
        assertEquals(401, unauth.statusCode(), unauth.body());
        assertTrue(unauth.body().contains("error.token.none"), unauth.body());

        HttpResponse<String> response = send("GET", BASE + "/exceptions", null, TOKEN);
        assertEquals(200, response.statusCode(), response.body());
        assertTrue(response.body().contains("\"tempExceptions\""), response.body());
        assertTrue(response.body().contains("\"exactExceptions\""), response.body());
        assertTrue(response.body().contains("\"audit\""), response.body());
        assertTrue(response.body().contains("\"tmp-1\""), response.body());
        assertTrue(response.body().contains("\"exact-1\""), response.body());
    }

    @Test
    void temporaryAndExactMutationsMapBodiesIdsAndErrors() throws Exception {
        String tempBody = "{\"host\":\"api.example.com\",\"deviceIds\":[\"device:1\"],\"durationMinutes\":10,\"unknown\":true}";
        HttpResponse<String> createTemp = send("POST", BASE + "/exceptions/temporary", tempBody, TOKEN);
        assertEquals(200, createTemp.statusCode(), createTemp.body());
        assertTrue(createTemp.body().contains("\"auditId\":\"audit-1\""), createTemp.body());
        assertTrue(createTemp.body().contains("\"effect\":"), createTemp.body());
        ArgumentCaptor<SslTempExceptionRequest> requestCaptor = ArgumentCaptor.forClass(SslTempExceptionRequest.class);
        Mockito.verify(exceptionService).createTemporary(requestCaptor.capture(), Mockito.eq("adminconsole"));
        assertEquals("api.example.com", requestCaptor.getValue().getHost());
        assertEquals(List.of("device:1"), requestCaptor.getValue().getDeviceIds());
        assertEquals(10, requestCaptor.getValue().getDurationMinutes());

        HttpResponse<String> revoke = send("DELETE", BASE + "/exceptions/temporary/tmp-1", null, TOKEN);
        assertEquals(200, revoke.statusCode(), revoke.body());
        assertTrue(revoke.body().contains("\"id\":\"tmp-1\""), revoke.body());

        String exactBody = "{\"host\":\"exact.example.com\",\"label\":\"Exact\"}";
        HttpResponse<String> createExact = send("POST", BASE + "/exceptions/exact", exactBody, TOKEN);
        assertEquals(200, createExact.statusCode(), createExact.body());
        assertTrue(createExact.body().contains("\"auditId\":\"audit-2\""), createExact.body());

        HttpResponse<String> deleteExact = send("DELETE", BASE + "/exceptions/exact/exact-1", null, TOKEN);
        assertEquals(200, deleteExact.statusCode(), deleteExact.body());
        assertTrue(deleteExact.body().contains("\"host\":\"exact.example.com\""), deleteExact.body());

        HttpResponse<String> dismiss = send("POST", BASE + "/suggestions/dismiss",
                "{\"key\":\"api.example.com\"}", TOKEN);
        assertEquals(204, dismiss.statusCode(), dismiss.body());
        Mockito.verify(exceptionService).dismissSuggestion("api.example.com", "adminconsole");

        HttpResponse<String> undismiss = send("DELETE", BASE + "/suggestions/dismiss?key=api.example.com",
                null, TOKEN);
        assertEquals(204, undismiss.statusCode(), undismiss.body());
        Mockito.verify(exceptionService).undismissSuggestion("api.example.com", "adminconsole");

        HttpResponse<String> undo = send("POST", BASE + "/exceptions/undo/audit-1", null, TOKEN);
        assertEquals(200, undo.statusCode(), undo.body());
        assertTrue(undo.body().contains("\"undone\":true"), undo.body());

        HttpResponse<String> preview = send("POST", BASE + "/exceptions/preview",
                "{\"action\":\"TEMP\",\"host\":\"preview.example.com\"}", TOKEN);
        assertEquals(200, preview.statusCode(), preview.body());
        assertTrue(preview.body().contains("\"effect\":"), preview.body());
    }

    @Test
    void sslErrorsEndpointAddsSuggestionMetadataWhileKeepingLegacyMaps() throws Exception {
        Instant first = Instant.ofEpochSecond(1_700_000_000L);
        Instant last = Instant.ofEpochSecond(1_700_000_100L);
        SslSuggestionDevice device = new SslSuggestionDevice("device:1", "Laptop", true, true);
        SslExistingRule rule = new SslExistingRule(SslExistingRule.HTTPS_EXACT, "exact-1", "Exact",
                true, false, Map.of("state", "sslexceptions", "id", "exact-1"));
        SslDomainSuggestion domain = new SslDomainSuggestion(
                List.of("device:1"), List.of("api.example.com"), List.of("crtvd:27:X509_V_ERR_CERT_UNTRUSTED"),
                last, List.of(first, last), 12, first, "api.example.com", "HOST", List.of(device),
                List.of("CERT_ERROR"), List.of(rule), null, false);
        Map<String, FailedConnection> domains = new LinkedHashMap<>();
        domains.put("api.example.com", domain);
        when(failedConnectionSuggestionService.getFailedConnectionsByAppModules())
                .thenReturn(new Suggestions(domains, Map.of()));

        HttpResponse<String> response = send("GET", BASE + "/errors", null, TOKEN);
        assertEquals(200, response.statusCode(), response.body());
        assertTrue(response.body().contains("\"domains\""), response.body());
        assertTrue(response.body().contains("\"api.example.com\""), response.body());
        assertTrue(response.body().contains("\"errors\":[\"CERT_ERROR\"]"), response.body());
        assertTrue(response.body().contains("\"rawErrors\":[\"crtvd:27:X509_V_ERR_CERT_UNTRUSTED\"]"), response.body());
        assertTrue(response.body().contains("\"kind\":\"HOST\""), response.body());
        assertTrue(response.body().contains("\"totalCount\":12"), response.body());
        assertTrue(response.body().contains("\"occurrenceCount\":12"), response.body());
        assertTrue(response.body().contains("\"windowDays\":7"), response.body());
        assertTrue(response.body().contains("\"existingRules\""), response.body());
        assertTrue(response.body().contains("\"devices\""), response.body());
        assertTrue(response.body().contains("\"deviceIds\":[\"device:1\"]"), response.body());
        assertTrue(response.body().contains("\"lastOccurrence\""), response.body());
    }

    @Test
    void errorStatusesAndBodyLimitsAreMapped() throws Exception {
        when(exceptionService.createTemporary(any(), anyString()))
                .thenThrow(new BadRequestException("HOST_REQUIRED"));
        HttpResponse<String> bad = send("POST", BASE + "/exceptions/temporary", "{}", TOKEN);
        assertEquals(400, bad.statusCode(), bad.body());
        assertTrue(bad.body().contains("HOST_REQUIRED"), bad.body());

        when(exceptionService.revokeTemporary(Mockito.eq("missing"), anyString()))
                .thenThrow(new NotFoundException("TEMP_EXCEPTION_NOT_FOUND"));
        HttpResponse<String> notFound = send("DELETE", BASE + "/exceptions/temporary/missing", null, TOKEN);
        assertEquals(404, notFound.statusCode(), notFound.body());

        when(exceptionService.revokeTemporary(Mockito.eq("expired"), anyString()))
                .thenThrow(new ServiceException(HttpResponseStatus.GONE, "TEMP_EXCEPTION_EXPIRED"));
        HttpResponse<String> gone = send("DELETE", BASE + "/exceptions/temporary/expired", null, TOKEN);
        assertEquals(410, gone.statusCode(), gone.body());

        when(exceptionService.undo(Mockito.eq("conflict"), anyString()))
                .thenThrow(new ConflictException("UNDO_CONFLICT"));
        HttpResponse<String> conflict = send("POST", BASE + "/exceptions/undo/conflict", null, TOKEN);
        assertEquals(409, conflict.statusCode(), conflict.body());
        assertTrue(conflict.body().contains("UNDO_CONFLICT"), conflict.body());

        HttpResponse<String> halfBody = send("POST", BASE + "/exceptions/temporary", null, TOKEN);
        assertEquals(400, halfBody.statusCode(), halfBody.body());

        String large = "{\"host\":\"" + "a".repeat(70_000) + ".example.com\"}";
        HttpResponse<String> tooLarge = send("POST", BASE + "/exceptions/exact", large, TOKEN);
        assertEquals(400, tooLarge.statusCode(), tooLarge.body());
        assertTrue(tooLarge.body().contains("BODY_TOO_LARGE"), tooLarge.body());

        // GET is not a mutation route for POST/DELETE-only paths and never reaches the service.
        Mockito.clearInvocations(exceptionService);
        HttpResponse<String> getMutation = send("GET", BASE + "/exceptions/temporary", null, TOKEN);
        assertTrue(getMutation.body() == null || !getMutation.body().contains("auditId"), getMutation.body());
        Mockito.verifyNoInteractions(exceptionService);
    }

    private HttpResponse<String> send(String method, String path, String body, String token) throws Exception {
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
        return HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
