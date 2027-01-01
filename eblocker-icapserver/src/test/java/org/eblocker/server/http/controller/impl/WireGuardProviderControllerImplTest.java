package org.eblocker.server.http.controller.impl;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.eblocker.server.http.model.WireGuardProviderClientConfigView;
import org.eblocker.server.http.model.WireGuardProviderErrorResponse;
import org.eblocker.server.http.model.WireGuardProviderFieldError;
import org.eblocker.server.http.model.WireGuardProviderImportResult;
import org.eblocker.server.http.model.WireGuardProviderKeypairResponse;
import org.eblocker.server.http.model.WireGuardProviderPreflightReport;
import org.eblocker.server.http.model.WireGuardProviderProfileView;
import org.eblocker.server.http.model.WireGuardProviderRoutingRequest;
import org.eblocker.server.http.model.WireGuardProviderRoutingView;
import org.eblocker.server.http.model.WireGuardProviderStatusView;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.service.WireGuardProviderConflictException;
import org.eblocker.server.http.service.WireGuardProviderService;
import org.eblocker.server.http.service.WireGuardProviderValidationException;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ForbiddenException;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class WireGuardProviderControllerImplTest {

    private static final String BASE = "/api/adminconsole/developer/wireguard/provider";

    private DeveloperModeService modeService;
    private WireGuardProviderService providerService;
    private WireGuardProviderControllerImpl controller;

    @BeforeEach
    void setUp() {
        modeService = Mockito.mock(DeveloperModeService.class);
        providerService = Mockito.mock(WireGuardProviderService.class);
        controller = new WireGuardProviderControllerImpl(modeService, providerService);
        when(modeService.isActive()).thenReturn(true);
    }

    private Request request(String body, HttpMethod method, String path, String id) {
        Request request = ControllerTestUtils.createRequest(body, method, path);
        if (id != null) {
            request.addHeader("id", id);
        }
        return request;
    }

    @Test
    void allEndpointsRequireActiveDeveloperMode() {
        when(modeService.isActive()).thenReturn(false);
        Response response = new Response();
        Request plain = request("", HttpMethod.GET, BASE + "/status", null);
        Request withId = request("{}", HttpMethod.GET, BASE + "/profiles/7", "7");
        Request post = request("{}", HttpMethod.POST, BASE + "/profiles", null);
        Request put = request("{\"enabled\":true}", HttpMethod.PUT, BASE + "/profiles/7/enabled", "7");

        for (Runnable call : List.<Runnable>of(
                () -> controller.getStatus(plain, response),
                () -> controller.getProfiles(plain, response),
                () -> controller.createProfile(post, response),
                () -> controller.importProfile(post, response),
                () -> controller.getProfile(withId, response),
                () -> controller.updateProfile(withId, response),
                () -> controller.deleteProfile(withId, response),
                () -> controller.generateKeypair(withId, response),
                () -> controller.getRouting(withId, response),
                () -> controller.updateRouting(withId, response),
                () -> controller.setDevices(withId, response),
                () -> controller.setEnabled(put, response),
                () -> controller.getPreflight(plain, response),
                () -> controller.reset(plain, response),
                () -> controller.getClientConfig(withId, response),
                () -> controller.getQrCode(withId, response))) {
            ForbiddenException exception = assertThrows(ForbiddenException.class, call::run);
            assertEquals("adminconsole.developer.error.inactive", exception.getMessage());
            assertEquals(403, exception.getHttpStatus().code());
        }
        verifyNoInteractions(providerService);
    }

    @Test
    void statusProfilesRoutingPreflightAndResetMapToService() {
        WireGuardProviderStatusView status = new WireGuardProviderStatusView();
        when(providerService.getStatus()).thenReturn(status);
        when(providerService.reset()).thenReturn(status);
        WireGuardProviderProfileView profile = new WireGuardProviderProfileView();
        when(providerService.listProfiles()).thenReturn(List.of(profile));
        when(providerService.getProfileView(7)).thenReturn(profile);
        WireGuardProviderRoutingView routing = new WireGuardProviderRoutingView();
        when(providerService.getRouting(7)).thenReturn(routing);
        WireGuardProviderPreflightReport report = new WireGuardProviderPreflightReport();
        when(providerService.getPreflight(7)).thenReturn(report);
        when(providerService.getPreflight(null)).thenReturn(report);

        assertEquals(status, controller.getStatus(request("", HttpMethod.GET, BASE + "/status", null), new Response()));
        assertEquals(List.of(profile), controller.getProfiles(
                request("", HttpMethod.GET, BASE + "/profiles", null), new Response()));
        assertEquals(profile, controller.getProfile(
                request("", HttpMethod.GET, BASE + "/profiles/7", "7"), new Response()));
        assertEquals(routing, controller.getRouting(
                request("", HttpMethod.GET, BASE + "/profiles/7/routing", "7"), new Response()));
        assertEquals(report, controller.getPreflight(
                request("", HttpMethod.GET, BASE + "/preflight?profileId=7", null), new Response()));
        assertEquals(report, controller.getPreflight(
                request("", HttpMethod.GET, BASE + "/preflight", null), new Response()));
        assertEquals(status, controller.reset(request("", HttpMethod.POST, BASE + "/reset", null), new Response()));
        assertThrows(BadRequestException.class, () -> controller.getPreflight(
                request("", HttpMethod.GET, BASE + "/preflight?profileId=abc", null), new Response()));
        assertThrows(BadRequestException.class, () -> controller.getProfile(
                request("", HttpMethod.GET, BASE + "/profiles/x", "x"), new Response()));
    }

    @Test
    void createAndUpdateReturn201AndStructured400AndMapConflicts() {
        WireGuardProviderProfileView view = new WireGuardProviderProfileView();
        when(providerService.createProfile(any(), eq(false))).thenReturn(view);
        Response created = new Response();
        assertEquals(view, controller.createProfile(
                request("{\"name\":\"Work\"}", HttpMethod.POST, BASE + "/profiles", null), created));
        assertEquals(201, created.getResponseStatus().code());

        Mockito.doThrow(new WireGuardProviderValidationException(
                List.of(new WireGuardProviderFieldError("name", null, "name_required", "Profile name is required."))))
                .when(providerService).createProfile(any(), eq(false));
        Response invalid = new Response();
        Object invalidBody = controller.createProfile(
                request("{}", HttpMethod.POST, BASE + "/profiles", null), invalid);
        assertEquals(400, invalid.getResponseStatus().code());
        WireGuardProviderErrorResponse error = assertInstanceOf(WireGuardProviderErrorResponse.class, invalidBody);
        assertEquals("profile_invalid", error.getError());
        assertEquals("adminconsole.developer.error.wireguardProviderInvalidProfile", error.getMessageKey());
        assertEquals("name_required", error.getErrors().get(0).getCode());

        WireGuardProviderErrorResponse conflictBody = new WireGuardProviderErrorResponse(
                "device_conflict", "adminconsole.developer.error.wireguardProviderDeviceConflict");
        Mockito.doThrow(new WireGuardProviderConflictException(409, conflictBody))
                .when(providerService).createProfile(any(), eq(false));
        Response conflict = new Response();
        Object conflictResult = controller.createProfile(
                request("{}", HttpMethod.POST, BASE + "/profiles", null), conflict);
        assertEquals(409, conflict.getResponseStatus().code());
        assertEquals(conflictBody, conflictResult);

        when(providerService.updateProfile(eq(7), any(), eq(false))).thenReturn(view);
        Response updated = new Response();
        assertEquals(view, controller.updateProfile(
                request("{\"name\":\"Work\"}", HttpMethod.PUT, BASE + "/profiles/7", "7"), updated));
        assertEquals(200, updated.getResponseStatus().code());
    }

    @Test
    void importPreviewCommitContentTypeAndSizeLimits() {
        WireGuardProviderImportResult valid = new WireGuardProviderImportResult();
        valid.setValid(true);
        when(providerService.importConf(any(), eq("Name"), eq(false))).thenReturn(valid);
        Response previewResponse = new Response();
        Request previewRequest = request("[Interface]\n", HttpMethod.POST,
                BASE + "/profiles/import?name=Name", null);
        previewRequest.addHeader("Content-Type", "text/plain; charset=utf-8");
        assertEquals(valid, controller.importProfile(previewRequest, previewResponse));
        assertEquals(200, previewResponse.getResponseStatus().code());

        WireGuardProviderImportResult invalid = new WireGuardProviderImportResult();
        invalid.setValid(false);
        when(providerService.importConf(any(), eq(null), eq(true))).thenReturn(invalid);
        Response badResponse = new Response();
        assertEquals(invalid, controller.importProfile(
                request("bad", HttpMethod.POST, BASE + "/profiles/import?commit=true", null), badResponse));
        assertEquals(400, badResponse.getResponseStatus().code());

        WireGuardProviderImportResult committed = new WireGuardProviderImportResult();
        committed.setValid(true);
        committed.setCommitted(true);
        when(providerService.importConf(any(), eq(null), eq(true))).thenReturn(committed);
        Response createdResponse = new Response();
        assertEquals(committed, controller.importProfile(
                request("ok", HttpMethod.POST, BASE + "/profiles/import?commit=true", null), createdResponse));
        assertEquals(201, createdResponse.getResponseStatus().code());

        Request wrongType = request("ok", HttpMethod.POST, BASE + "/profiles/import", null);
        wrongType.addHeader("Content-Type", "application/json");
        assertThrows(BadRequestException.class, () -> controller.importProfile(wrongType, new Response()));

        String large = "x".repeat(64 * 1024 + 1);
        Response tooLarge = new Response();
        controller.createProfile(request(large, HttpMethod.POST, BASE + "/profiles", null), tooLarge);
        assertEquals(HttpResponseStatus.REQUEST_ENTITY_TOO_LARGE.code(), tooLarge.getResponseStatus().code());
        Response importTooLarge = new Response();
        controller.importProfile(request(large, HttpMethod.POST, BASE + "/profiles/import", null), importTooLarge);
        assertEquals(HttpResponseStatus.REQUEST_ENTITY_TOO_LARGE.code(), importTooLarge.getResponseStatus().code());
    }

    @Test
    void deleteKeypairDevicesEnabledAndRoutingHandleNotFoundAndConflicts() {
        when(providerService.deleteProfile(7)).thenReturn(false);
        assertThrows(NotFoundException.class, () -> controller.deleteProfile(
                request("", HttpMethod.DELETE, BASE + "/profiles/7", "7"), new Response()));
        when(providerService.deleteProfile(7)).thenReturn(true);
        assertEquals(true, controller.deleteProfile(
                request("", HttpMethod.DELETE, BASE + "/profiles/7", "7"), new Response()));

        WireGuardProviderKeypairResponse keypair = new WireGuardProviderKeypairResponse(7, "pub");
        when(providerService.generateKeypair(7, true)).thenReturn(keypair);
        assertEquals(keypair, controller.generateKeypair(
                request("", HttpMethod.POST, BASE + "/profiles/7/keypair?confirm=true", "7"), new Response()));
        WireGuardProviderErrorResponse confirmError = new WireGuardProviderErrorResponse(
                "confirmation_required", "adminconsole.developer.error.wireguardProviderConfirmationRequired");
        Mockito.doThrow(new WireGuardProviderConflictException(409, confirmError))
                .when(providerService).generateKeypair(7, false);
        Response confirmResponse = new Response();
        assertEquals(confirmError, controller.generateKeypair(
                request("", HttpMethod.POST, BASE + "/profiles/7/keypair", "7"), confirmResponse));
        assertEquals(409, confirmResponse.getResponseStatus().code());

        WireGuardProviderProfileView profileView = new WireGuardProviderProfileView();
        when(providerService.setDevices(eq(7), any(), eq(true))).thenReturn(profileView);
        assertEquals(profileView, controller.setDevices(
                request("{\"deviceIds\":[\"dev1\"],\"force\":true}", HttpMethod.PUT,
                        BASE + "/profiles/7/devices", "7"), new Response()));

        WireGuardProviderRoutingView routingView = new WireGuardProviderRoutingView();
        when(providerService.updateRouting(eq(7), any(WireGuardProviderRoutingRequest.class))).thenReturn(routingView);
        assertEquals(routingView, controller.updateRouting(
                request("{\"routingMode\":\"LAN_ONLY\",\"customAllowedIps\":[]}", HttpMethod.PUT,
                        BASE + "/profiles/7/routing", "7"), new Response()));

        WireGuardProviderStatusView status = new WireGuardProviderStatusView();
        when(providerService.enableProfile(7)).thenReturn(status);
        when(providerService.disableProfile(7)).thenReturn(status);
        assertEquals(status, controller.setEnabled(
                request("{\"enabled\":true}", HttpMethod.PUT, BASE + "/profiles/7/enabled", "7"), new Response()));
        assertEquals(status, controller.setEnabled(
                request("{\"enabled\":false}", HttpMethod.PUT, BASE + "/profiles/7/enabled", "7"), new Response()));
        assertThrows(BadRequestException.class, () -> controller.setEnabled(
                request("{}", HttpMethod.PUT, BASE + "/profiles/7/enabled", "7"), new Response()));

        WireGuardProviderErrorResponse serverActive = new WireGuardProviderErrorResponse(
                "wireguard_server_active", "adminconsole.developer.error.wireguardProviderServerActive");
        Mockito.doThrow(new WireGuardProviderConflictException(409, serverActive))
                .when(providerService).enableProfile(8);
        Response conflictResponse = new Response();
        assertEquals(serverActive, controller.setEnabled(
                request("{\"enabled\":true}", HttpMethod.PUT, BASE + "/profiles/8/enabled", "8"), conflictResponse));
        assertEquals(409, conflictResponse.getResponseStatus().code());
    }

    @Test
    void clientConfigAndQrSetNoStoreHeaders() {
        when(providerService.getClientConfig(7))
                .thenReturn(new WireGuardProviderClientConfigView(7, "[Interface]\n"));
        Response configResponse = new Response();
        WireGuardProviderClientConfigView config = (WireGuardProviderClientConfigView) controller.getClientConfig(
                request("", HttpMethod.GET, BASE + "/profiles/7/client-config", "7"), configResponse);
        assertEquals(7, config.getProfileId());
        assertEquals("no-store", configResponse.getHeader("Cache-Control"));
        assertEquals("no-cache", configResponse.getHeader("Pragma"));

        byte[] png = new byte[]{(byte) 0x89, 'P', 'N', 'G'};
        when(providerService.renderQrPng(7)).thenReturn(png);
        Response qrResponse = new Response();
        ByteBuf qr = controller.getQrCode(
                request("", HttpMethod.GET, BASE + "/profiles/7/qrcode", "7"), qrResponse);
        assertEquals("image/png", qrResponse.getContentType());
        assertEquals("no-store", qrResponse.getHeader("Cache-Control"));
        assertEquals("no-cache", qrResponse.getHeader("Pragma"));
        assertNotNull(qrResponse.getHeader("Content-Disposition"));
        assertEquals("iVBORw==", java.util.Base64.getEncoder().encodeToString(ByteBufUtil.getBytes(qr)));
        ArgumentCaptor<Request> ignored = ArgumentCaptor.forClass(Request.class);
        verify(providerService).renderQrPng(7);
    }

    @Test
    void bodyEndpointsRejectMalformedTrailingNonObjectAndWrongTypedJson() {
        String[] routingBodies = {"{bad", "[]", "\"true\"", "null", "",
                "{\"routingMode\":\"LAN_ONLY\"} trailing",
                "{\"routingMode\":123}",
                "{\"customAllowedIps\":\"not-an-array\"}",
                "{\"customAllowedIps\":[\"ok\",1]}"};
        for (String body : routingBodies) {
            assertProviderInvalidRequest(() -> controller.updateRouting(
                    request(body, HttpMethod.PUT, BASE + "/profiles/7/routing", "7"), new Response()), body);
        }

        String[] devicesBodies = {"{bad", "[]", "\"true\"", "null", "",
                "{\"deviceIds\":[\"dev1\"]} trailing",
                "{\"deviceIds\":\"dev1\"}",
                "{\"deviceIds\":[1]}",
                "{\"force\":\"true\"}",
                "{\"force\":1}"};
        for (String body : devicesBodies) {
            assertProviderInvalidRequest(() -> controller.setDevices(
                    request(body, HttpMethod.PUT, BASE + "/profiles/7/devices", "7"), new Response()), body);
        }

        String[] enabledBodies = {"{bad", "[]", "\"true\"", "null", "",
                "{\"enabled\":true} trailing",
                "{}",
                "{\"enabled\":\"true\"}",
                "{\"enabled\":1}",
                "{\"enabled\":[]}",
                "{\"enabled\":null}"};
        for (String body : enabledBodies) {
            assertProviderInvalidRequest(() -> controller.setEnabled(
                    request(body, HttpMethod.PUT, BASE + "/profiles/7/enabled", "7"), new Response()), body);
        }
        verifyNoInteractions(providerService);
    }

    private void assertProviderInvalidRequest(org.junit.jupiter.api.function.Executable call, String body) {
        BadRequestException exception = assertThrows(BadRequestException.class, call, body);
        assertEquals("adminconsole.developer.error.wireguardProviderInvalidRequest",
                exception.getMessage(), body);
    }
}
