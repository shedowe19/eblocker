package org.eblocker.server.http.controller.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.eblocker.server.common.developer.DeveloperActivationError;
import org.eblocker.server.common.developer.DeveloperActivationException;
import org.eblocker.server.common.developer.DeveloperDebugSettings;
import org.eblocker.server.common.developer.DeveloperDnsQueryService;
import org.eblocker.server.common.developer.DeveloperModeStatus;
import org.eblocker.server.common.developer.DeveloperPrivilegedService;
import org.eblocker.server.common.developer.DeveloperSshKey;
import org.eblocker.server.common.developer.DeveloperStatus;
import org.eblocker.server.common.developer.DeveloperTokenException;
import org.eblocker.server.common.squid.SquidConfigController;
import org.eblocker.server.common.ssl.SslService;
import org.eblocker.server.common.system.ScriptRunner;
import org.eblocker.server.common.data.statistic.BlockedDomainsStatisticService;
import org.eblocker.server.common.service.FilterStatisticsService;
import org.eblocker.server.common.squid.SquidWarningService;
import org.eblocker.server.http.service.EventService;
import org.eblocker.server.common.recorder.DomainRequestRecorder;
import org.eblocker.server.http.security.AppContext;
import org.eblocker.server.http.security.SecurityProcessor;
import org.eblocker.server.http.security.SecurityService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ConflictException;
import org.eblocker.server.http.web.exception.ForbiddenException;
import org.eblocker.server.http.web.serialization.JsonHttpSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class DeveloperControllerImplTest {

    private static final String DEVICE_ID = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";
    private static final String SERVER_URL = "https://apt-eblocker.clawsucht.eu/license";
    private static final String KEY = "ABCD2345";
    private static final String SSH_KEY_LINE = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIExample root@test";

    private DeveloperModeService modeService;
    private DeveloperPrivilegedService privilegedService;
    private DeveloperControllerImpl controller;
    private final SecurityService security = Mockito.mock(SecurityService.class);
    private final DeviceService devices = Mockito.mock(DeviceService.class);
    private final EventService events = Mockito.mock(EventService.class);
    private final FilterStatisticsService filters = Mockito.mock(FilterStatisticsService.class);
    private final BlockedDomainsStatisticService blockedDomains = Mockito.mock(BlockedDomainsStatisticService.class);
    private final SquidWarningService warnings = Mockito.mock(SquidWarningService.class);
    private final DomainRequestRecorder recorder = Mockito.mock(DomainRequestRecorder.class);

    @BeforeEach
    void setUp() {
        modeService = Mockito.mock(DeveloperModeService.class);
        privilegedService = Mockito.mock(DeveloperPrivilegedService.class);
        controller = new DeveloperControllerImpl(modeService, privilegedService,
                Mockito.mock(DeveloperDebugSettings.class),
                Mockito.mock(SquidConfigController.class),
                Mockito.mock(SslService.class),
                Mockito.mock(ScriptRunner.class),
                Mockito.mock(DeveloperDnsQueryService.class), security, devices, recorder, events, filters, blockedDomains, warnings);
    }

    private static Request request(HttpMethod method, String body) {
        return ControllerTestUtils.createRequest(body, method, "/api/adminconsole/developer/test");
    }

    private Request purgeRequest(AppContext context, String deviceId, String confirmation) {
        Request request = request(HttpMethod.POST, """
                {"deviceId":"%s","confirmedDeviceId":"%s"}
                """.formatted(deviceId, confirmation));
        request.putAttachment(SecurityProcessor.APP_CONTEXT_ATTACHMENT, context);
        return request;
    }

    @Test
    void purgeRequiresActiveDeveloperModeAndPasswordProtectedAdminConsole() {
        String id = "device:001122334455";
        Request admin = purgeRequest(AppContext.ADMINCONSOLE, id, id);
        assertThrows(ForbiddenException.class, () -> controller.purgeFirewallHistory(admin, new Response()));
        when(modeService.isActive()).thenReturn(true);
        assertThrows(ForbiddenException.class, () -> controller.purgeFirewallHistory(admin, new Response()));
        when(security.isPasswordRequired()).thenReturn(true);
        for (AppContext context : AppContext.values()) {
            if (context != AppContext.ADMINCONSOLE) {
                Request other = purgeRequest(context, id, id);
                assertThrows(ForbiddenException.class, () -> controller.purgeFirewallHistory(other, new Response()));
            }
        }
        verifyNoInteractions(devices, recorder);
    }

    @Test
    void purgeRejectsUnknownDevicesWildcardsAndMismatchedConfirmation() {
        when(modeService.isActive()).thenReturn(true);
        when(security.isPasswordRequired()).thenReturn(true);
        String id = "device:001122334455";
        for (Request bad : List.of(
                purgeRequest(AppContext.ADMINCONSOLE, "device:*", "device:*"),
                purgeRequest(AppContext.ADMINCONSOLE, id, "device:001122334456"),
                purgeRequest(AppContext.ADMINCONSOLE, id, id))) {
            assertThrows(BadRequestException.class, () -> controller.purgeFirewallHistory(bad, new Response()));
        }
        verifyNoInteractions(recorder);
    }

    @Test
    void purgeRemovesOnlyTheConfirmedDevice() {
        String id = "device:001122334455";
        when(modeService.isActive()).thenReturn(true);
        when(security.isPasswordRequired()).thenReturn(true);
        when(devices.getDeviceById(id)).thenReturn(Mockito.mock(Device.class));
        Response response = new Response();
        controller.purgeFirewallHistory(purgeRequest(AppContext.ADMINCONSOLE, id, id), response);
        verify(recorder).purgeHistory(id);
        Mockito.verifyNoMoreInteractions(recorder);
        assertEquals(HttpResponseStatus.NO_CONTENT, response.getResponseStatus());
    }

    private Request historyRequest(AppContext context, String body) {
        Request request = request(HttpMethod.POST, body);
        request.putAttachment(SecurityProcessor.APP_CONTEXT_ATTACHMENT, context);
        return request;
    }

    @Test
    void historySettingsRequireDeveloperAndProtectedAdmin() throws Exception {
        Request valid = historyRequest(AppContext.ADMINCONSOLE, """
                {"firewall":1,"events":6,"dns":12,"filter":24,"https":168,"usage":720,"reserveMiB":1024}
                """);
        assertThrows(ForbiddenException.class, () -> controller.historySettings(valid, new Response()));
        when(modeService.isActive()).thenReturn(true);
        assertThrows(ForbiddenException.class, () -> controller.configureHistory(valid, new Response()));
        when(security.isPasswordRequired()).thenReturn(true);
        for (AppContext context : AppContext.values()) {
            if (context == AppContext.ADMINCONSOLE) continue;
            Request other = historyRequest(context, "{}");
            assertThrows(ForbiddenException.class, () -> controller.configureHistory(other, new Response()));
        }
        var archive = Mockito.mock(org.eblocker.server.common.data.HistoryArchive.class);
        var field = DeveloperControllerImpl.class.getDeclaredField("history");
        field.setAccessible(true);
        field.set(controller, archive);
        controller.configureHistory(valid, new Response());
        verify(archive).configure(java.util.Map.of("firewall",1,"events",6,"dns",12,"filter",24,"https",168,"usage",720,"reserveMiB",1024));
        assertThrows(BadRequestException.class, () -> controller.configureHistory(
                historyRequest(AppContext.ADMINCONSOLE, "{\"firewall\":true}"), new Response()));
    }

    @Test
    void refusesHistoryPurgeOutsideProtectedDeveloperSettings() {
        String body = """
                {"scope":"EVENTS","confirmedScope":"EVENTS"}
                """;
        Request admin = historyRequest(AppContext.ADMINCONSOLE, body);
        assertThrows(ForbiddenException.class, () -> controller.purgeHistory(admin, new Response()));
        when(modeService.isActive()).thenReturn(true);
        assertThrows(ForbiddenException.class, () -> controller.purgeHistory(admin, new Response()));
        when(security.isPasswordRequired()).thenReturn(true);
        for (AppContext context : AppContext.values()) {
            if (context != AppContext.ADMINCONSOLE) {
                Request other = historyRequest(context, body);
                assertThrows(ForbiddenException.class, () -> controller.purgeHistory(other, new Response()));
            }
        }
        for (String invalid : List.of("{}", "{'scope':'HTTPS'}", "{'scope':'HTTPS','confirmedScope':'EVENTS'}",
                "{'scope':'ALL','confirmedScope':'ALL'}", "{'scope':'DEVICE','confirmedScope':'DEVICE'}",
                "{'scope':'TOTALS','confirmedScope':'TOTALS','deviceId':'device:001122334455'}")) {
            Request bad = historyRequest(AppContext.ADMINCONSOLE, invalid.replace("'", "\""));
            assertThrows(BadRequestException.class, () -> controller.purgeHistory(bad, new Response()));
        }
        verifyNoInteractions(events, warnings, filters, blockedDomains, recorder);
    }

    @Test
    void handlesOnlyTheConfirmedScope() {
        when(modeService.isActive()).thenReturn(true);
        when(security.isPasswordRequired()).thenReturn(true);
        String id = "device:001122334455";
        when(devices.getDeviceById(id)).thenReturn(Mockito.mock(Device.class));
        Request scoped = historyRequest(AppContext.ADMINCONSOLE, """
                {"scope":"DEVICE","confirmedScope":"DEVICE","deviceId":"%s","confirmedDeviceId":"%s"}
                """.formatted(id, id));
        controller.purgeHistory(scoped, new Response());
        verify(blockedDomains).resetStats(id);
        Mockito.verifyNoMoreInteractions(blockedDomains);
        verifyNoInteractions(filters, warnings, events, recorder);
        for (String scope : List.of("HTTPS", "EVENTS", "TOTALS")) {
            Response response = new Response();
            controller.purgeHistory(historyRequest(AppContext.ADMINCONSOLE, """
                    {"scope":"%s","confirmedScope":"%s"}
                    """.formatted(scope, scope)), response);
            assertEquals(HttpResponseStatus.NO_CONTENT, response.getResponseStatus());
        }
        verify(filters).resetTotalStatistics();
        verify(blockedDomains).resetStats();
        verify(events).deleteAllEvents();
        verify(warnings).clearFailedConnections();
        Mockito.verifyNoMoreInteractions(events, filters, blockedDomains, warnings, recorder);
    }

    @Test
    void legacyHistoryDeleteActionsAlwaysRefuse() {
        EventControllerImpl eventController = new EventControllerImpl(events);
        FilterStatisticsControllerImpl stats = new FilterStatisticsControllerImpl(blockedDomains, devices, filters, null);
        SSLControllerImpl sslController = Mockito.mock(SSLControllerImpl.class, Mockito.CALLS_REAL_METHODS);
        Request request = emptyRequest();
        Response response = new Response();
        assertThrows(ForbiddenException.class, () -> eventController.deleteSeveralEvents(request, response));
        assertThrows(ForbiddenException.class, () -> stats.resetTotalStats(request, response));
        assertThrows(ForbiddenException.class, () -> stats.resetBlockedDomainsStats(request, response));
        assertThrows(ForbiddenException.class, () -> sslController.clearFailedConnections(request, response));
        verifyNoInteractions(events, filters, blockedDomains, warnings);
    }

    private static Request emptyRequest() {
        return ControllerTestUtils.createRequest("", HttpMethod.GET, "/api/adminconsole/developer/test");
    }

    private void stubActivePrivilegedState(boolean sshEnabled, boolean sshRunning,
                                            boolean rootPasswordSet, List<DeveloperSshKey> keys) {
        when(privilegedService.isSshEnabled()).thenReturn(sshEnabled);
        when(privilegedService.isSshRunning()).thenReturn(sshRunning);
        when(privilegedService.isRootPasswordSet()).thenReturn(rootPasswordSet);
        when(privilegedService.listSshKeys()).thenReturn(keys);
    }

    @Test
    void statusWhenInactiveReturnsSafeValuesWithoutPrivilegedCalls() {
        DeveloperModeStatus inactive = new DeveloperModeStatus(false, null, DEVICE_ID, SERVER_URL);
        when(modeService.getStatus()).thenReturn(inactive);
        when(modeService.isActive()).thenReturn(false);

        DeveloperStatus status = controller.status(emptyRequest(), new Response());

        assertFalse(status.isActive());
        assertNull(status.getActivatedAt());
        assertEquals(DEVICE_ID, status.getDeviceId());
        assertEquals(SERVER_URL, status.getServerUrl());
        assertFalse(status.isSshEnabled());
        assertFalse(status.isSshRunning());
        assertFalse(status.isRootPasswordSet());
        assertEquals(0, status.getSshKeyCount());
        verifyNoInteractions(privilegedService);
    }

    @Test
    void statusWhenActiveIncludesPrivilegedState() {
        long activatedAt = 1767225600000L;
        DeveloperModeStatus active = new DeveloperModeStatus(true, activatedAt, DEVICE_ID, SERVER_URL);
        when(modeService.getStatus()).thenReturn(active);
        when(modeService.isActive()).thenReturn(true);
        List<DeveloperSshKey> keys = List.of(
                new DeveloperSshKey("ssh-ed25519", "one", "SHA256:one", SSH_KEY_LINE),
                new DeveloperSshKey("ssh-ed25519", "two", "SHA256:two", SSH_KEY_LINE));
        stubActivePrivilegedState(true, true, true, keys);

        DeveloperStatus status = controller.status(emptyRequest(), new Response());

        assertTrue(status.isActive());
        assertEquals(activatedAt, status.getActivatedAt());
        assertEquals(DEVICE_ID, status.getDeviceId());
        assertEquals(SERVER_URL, status.getServerUrl());
        assertTrue(status.isSshEnabled());
        assertTrue(status.isSshRunning());
        assertTrue(status.isRootPasswordSet());
        assertEquals(2, status.getSshKeyCount());
    }

    @Test
    void statusSerializesExpectedJsonFields() throws Exception {
        long activatedAt = 1767225600000L;
        DeveloperStatus status = new DeveloperStatus(true, activatedAt, DEVICE_ID, SERVER_URL,
                true, false, true, 2);

        byte[] json = JsonHttpSerializer.getDefault().serialize(status);
        JsonNode node = new ObjectMapper().readTree(new String(json, StandardCharsets.UTF_8));

        assertEquals(8, node.size());
        assertTrue(node.get("active").asBoolean());
        assertEquals(activatedAt, node.get("activatedAt").asLong());
        assertEquals(DEVICE_ID, node.get("deviceId").asText());
        assertEquals(SERVER_URL, node.get("serverUrl").asText());
        assertTrue(node.get("sshEnabled").asBoolean());
        assertFalse(node.get("sshRunning").asBoolean());
        assertTrue(node.get("rootPasswordSet").asBoolean());
        assertEquals(2, node.get("sshKeyCount").asInt());
    }

    @Test
    void activateCallsServiceAndReturnsActiveStatus() {
        long activatedAt = 1767225600000L;
        DeveloperModeStatus active = new DeveloperModeStatus(true, activatedAt, DEVICE_ID, SERVER_URL);
        when(modeService.activate(KEY)).thenReturn(active);
        when(modeService.getStatus()).thenReturn(active);
        when(modeService.isActive()).thenReturn(true);
        stubActivePrivilegedState(false, false, false, Collections.emptyList());

        DeveloperStatus status = controller.activate(
                request(HttpMethod.POST, "{\"key\":\"" + KEY + "\"}"), new Response());

        assertTrue(status.isActive());
        assertEquals(activatedAt, status.getActivatedAt());
        assertEquals(DEVICE_ID, status.getDeviceId());
        assertEquals(SERVER_URL, status.getServerUrl());
        verify(modeService).activate(KEY);
    }

    @Test
    void activateRejectsMissingOrBlankKey() {
        String[] bodies = { "{}", "{\"key\":\"\"}", "{\"key\":\"   \"}", "" };
        for (String body : bodies) {
            BadRequestException exception = assertThrows(BadRequestException.class,
                    () -> controller.activate(request(HttpMethod.POST, body), new Response()),
                    "expected rejection for body " + body);
            assertEquals("adminconsole.developer.error.invalidKey", exception.getMessage());
        }
        verifyNoInteractions(modeService, privilegedService);
    }

    @Test
    void activateMapsAllActivationErrors() {
        Map<DeveloperActivationError, String> expectedKeys = new LinkedHashMap<>();
        expectedKeys.put(DeveloperActivationError.INVALID_KEY, "adminconsole.developer.error.invalidKey");
        expectedKeys.put(DeveloperActivationError.RATE_LIMITED, "adminconsole.developer.error.rateLimited");
        expectedKeys.put(DeveloperActivationError.SERVER_UNREACHABLE, "adminconsole.developer.error.serverUnreachable");
        expectedKeys.put(DeveloperActivationError.SERVER_ERROR, "adminconsole.developer.error.serverError");
        expectedKeys.put(DeveloperActivationError.INVALID_RESPONSE, "adminconsole.developer.error.invalidResponse");

        for (Map.Entry<DeveloperActivationError, String> entry : expectedKeys.entrySet()) {
            Mockito.reset(modeService, privilegedService);
            when(modeService.activate(KEY))
                    .thenThrow(new DeveloperActivationException(entry.getKey(), "activation failed"));

            BadRequestException exception = assertThrows(BadRequestException.class,
                    () -> controller.activate(
                            request(HttpMethod.POST, "{\"key\":\"" + KEY + "\"}"), new Response()));

            assertEquals(entry.getValue(), exception.getMessage(), "wrong key for " + entry.getKey());
            verifyNoInteractions(privilegedService);
        }
    }

    @Test
    void activateMapsTokenException() {
        when(modeService.activate(KEY)).thenThrow(new DeveloperTokenException("Invalid token"));

        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> controller.activate(
                        request(HttpMethod.POST, "{\"key\":\"" + KEY + "\"}"), new Response()));

        assertEquals("adminconsole.developer.error.invalidToken", exception.getMessage());
        verifyNoInteractions(privilegedService);
    }

    @Test
    void guardedRoutesThrowForbiddenWhenInactive() {
        when(modeService.isActive()).thenReturn(false);

        assertForbidden(() -> controller.deactivate(emptyRequest(), new Response()));
        assertForbidden(() -> controller.setRootPassword(
                request(HttpMethod.POST, "{\"password\":\"Secret123!\"}"), new Response()));
        assertForbidden(() -> controller.getSshState(emptyRequest(), new Response()));
        assertForbidden(() -> controller.setSshState(
                request(HttpMethod.PUT, "{\"enabled\":true}"), new Response()));
        assertForbidden(() -> controller.getSshKeys(emptyRequest(), new Response()));
        assertForbidden(() -> controller.setSshKeys(
                request(HttpMethod.PUT, "{\"keys\":[]}"), new Response()));

        verifyNoInteractions(privilegedService);
        verify(modeService, never()).deactivate();
    }

    private static void assertForbidden(org.junit.jupiter.api.function.Executable executable) {
        ForbiddenException exception = assertThrows(ForbiddenException.class, executable);
        assertEquals("adminconsole.developer.error.inactive", exception.getMessage());
    }

    @Test
    void rootPasswordTooShortIsRejected() {
        when(modeService.isActive()).thenReturn(true);
        String[] shortPasswords = { "", "1", "1234567" };

        for (String password : shortPasswords) {
            BadRequestException exception = assertThrows(BadRequestException.class,
                    () -> controller.setRootPassword(
                            request(HttpMethod.POST, "{\"password\":\"" + password + "\"}"), new Response()));
            assertEquals("adminconsole.developer.error.passwordTooShort", exception.getMessage());
        }
        assertThrows(BadRequestException.class,
                () -> controller.setRootPassword(request(HttpMethod.POST, "{}"), new Response()));
        verifyNoInteractions(privilegedService);
    }

    @Test
    void rootPasswordDelegatesAndWipesCharArray() {
        when(modeService.isActive()).thenReturn(true);
        Response response = new Response();
        char[][] received = new char[1][];
        org.mockito.Mockito.doAnswer(invocation -> {
            received[0] = ((char[]) invocation.getArgument(0)).clone();
            return null;
        }).when(privilegedService).setRootPassword(any(char[].class));

        controller.setRootPassword(
                request(HttpMethod.POST, "{\"password\":\"Secret123!\"}"), response);

        assertArrayEquals("Secret123!".toCharArray(), received[0]);
        ArgumentCaptor<char[]> captor = ArgumentCaptor.forClass(char[].class);
        verify(privilegedService).setRootPassword(captor.capture());
        assertArrayEquals(new char["Secret123!".length()], captor.getValue());
        assertEquals(HttpResponseStatus.NO_CONTENT, response.getResponseStatus());
    }

    @Test
    void getSshStateReturnsCurrentState() {
        when(modeService.isActive()).thenReturn(true);
        when(privilegedService.isSshEnabled()).thenReturn(true);

        var state = controller.getSshState(emptyRequest(), new Response());

        assertTrue(state.isEnabled());
    }

    @Test
    void sshEnableRequiresRootPasswordOrAuthorizedKey() {
        when(modeService.isActive()).thenReturn(true);
        when(privilegedService.isRootPasswordSet()).thenReturn(false);
        when(privilegedService.listSshKeys()).thenReturn(Collections.emptyList());

        ConflictException exception = assertThrows(ConflictException.class,
                () -> controller.setSshState(request(HttpMethod.PUT, "{\"enabled\":true}"), new Response()));

        assertEquals("adminconsole.developer.error.credentialsRequired", exception.getMessage());
        verify(privilegedService, never()).enableSsh();
    }

    @Test
    void sshEnableWithRootPasswordDelegates() {
        when(modeService.isActive()).thenReturn(true);
        when(privilegedService.isRootPasswordSet()).thenReturn(true);
        when(privilegedService.isSshEnabled()).thenReturn(true);

        var state = controller.setSshState(request(HttpMethod.PUT, "{\"enabled\":true}"), new Response());

        assertTrue(state.isEnabled());
        verify(privilegedService).enableSsh();
        verify(privilegedService, never()).listSshKeys();
    }

    @Test
    void sshEnableWithAuthorizedKeyDelegates() {
        when(modeService.isActive()).thenReturn(true);
        when(privilegedService.isRootPasswordSet()).thenReturn(false);
        List<DeveloperSshKey> keys = List.of(
                new DeveloperSshKey("ssh-ed25519", "one", "SHA256:one", SSH_KEY_LINE));
        when(privilegedService.listSshKeys()).thenReturn(keys);
        when(privilegedService.isSshEnabled()).thenReturn(true);

        var state = controller.setSshState(request(HttpMethod.PUT, "{\"enabled\":true}"), new Response());

        assertTrue(state.isEnabled());
        verify(privilegedService).enableSsh();
    }

    @Test
    void sshDisableDelegatesWithoutCredentialCheck() {
        when(modeService.isActive()).thenReturn(true);
        when(privilegedService.isSshEnabled()).thenReturn(false);

        var state = controller.setSshState(request(HttpMethod.PUT, "{\"enabled\":false}"), new Response());

        assertFalse(state.isEnabled());
        verify(privilegedService).disableSsh();
        verify(privilegedService, never()).enableSsh();
        verify(privilegedService, never()).isRootPasswordSet();
        verify(privilegedService, never()).listSshKeys();
    }

    @Test
    void setSshStateRejectsMissingBody() {
        when(modeService.isActive()).thenReturn(true);

        assertThrows(BadRequestException.class,
                () -> controller.setSshState(request(HttpMethod.PUT, ""), new Response()));
        verifyNoInteractions(privilegedService);
    }

    @Test
    void getSshKeysDelegates() {
        when(modeService.isActive()).thenReturn(true);
        List<DeveloperSshKey> keys = List.of(
                new DeveloperSshKey("ssh-ed25519", "one", "SHA256:one", SSH_KEY_LINE));
        when(privilegedService.listSshKeys()).thenReturn(keys);

        List<DeveloperSshKey> result = controller.getSshKeys(emptyRequest(), new Response());

        assertEquals(keys, result);
        verify(privilegedService).listSshKeys();
    }

    @Test
    void setSshKeysDelegatesListAndReturnsStoredKeys() {
        when(modeService.isActive()).thenReturn(true);
        List<String> requestedKeys = List.of(SSH_KEY_LINE);
        List<DeveloperSshKey> storedKeys = List.of(
                new DeveloperSshKey("ssh-ed25519", "root@test", "SHA256:abc", SSH_KEY_LINE));
        when(privilegedService.listSshKeys()).thenReturn(storedKeys);

        List<DeveloperSshKey> result = controller.setSshKeys(
                request(HttpMethod.PUT, "{\"keys\":[\"" + SSH_KEY_LINE + "\"]}"), new Response());

        verify(privilegedService).setSshKeys(requestedKeys);
        assertEquals(storedKeys, result);
    }

    @Test
    void setSshKeysRejectsMissingList() {
        when(modeService.isActive()).thenReturn(true);

        assertThrows(BadRequestException.class,
                () -> controller.setSshKeys(request(HttpMethod.PUT, "{}"), new Response()));
        verify(privilegedService, never()).setSshKeys(anyList());
    }

    @Test
    void setSshKeysMapsValidationErrorsToBadRequest() {
        when(modeService.isActive()).thenReturn(true);
        org.mockito.Mockito.doThrow(new IllegalArgumentException("Invalid SSH key"))
                .when(privilegedService).setSshKeys(anyList());

        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> controller.setSshKeys(
                        request(HttpMethod.PUT, "{\"keys\":[\"not-a-key\"]}"), new Response()));

        assertEquals("adminconsole.developer.error.invalidSshKey", exception.getMessage());
    }

    @Test
    void deactivateDelegatesAndReturnsInactiveStatus() {
        DeveloperModeStatus inactive = new DeveloperModeStatus(false, null, DEVICE_ID, SERVER_URL);
        when(modeService.isActive()).thenReturn(true, false);
        when(modeService.deactivate()).thenReturn(inactive);
        when(modeService.getStatus()).thenReturn(inactive);

        DeveloperStatus status = controller.deactivate(emptyRequest(), new Response());

        assertFalse(status.isActive());
        assertNull(status.getActivatedAt());
        assertEquals(0, status.getSshKeyCount());
        assertEquals(DEVICE_ID, status.getDeviceId());
        verify(modeService).deactivate();
        verifyNoInteractions(privilegedService);
    }
}
