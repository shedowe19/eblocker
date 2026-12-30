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

    @BeforeEach
    void setUp() {
        modeService = Mockito.mock(DeveloperModeService.class);
        privilegedService = Mockito.mock(DeveloperPrivilegedService.class);
        controller = new DeveloperControllerImpl(modeService, privilegedService,
                Mockito.mock(DeveloperDebugSettings.class),
                Mockito.mock(SquidConfigController.class),
                Mockito.mock(SslService.class),
                Mockito.mock(ScriptRunner.class),
                Mockito.mock(DeveloperDnsQueryService.class));
    }

    private static Request request(HttpMethod method, String body) {
        return ControllerTestUtils.createRequest(body, method, "/api/adminconsole/developer/test");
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
