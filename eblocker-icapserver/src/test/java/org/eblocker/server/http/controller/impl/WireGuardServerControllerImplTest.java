package org.eblocker.server.http.controller.impl;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointConfig;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointType;
import org.eblocker.server.common.data.wireguard.WireGuardExperimentMode;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.http.model.WireGuardAuthorizationOverviewView;
import org.eblocker.server.http.model.WireGuardAuthorizationView;
import org.eblocker.server.http.model.WireGuardClientConfigurationView;
import org.eblocker.server.http.model.WireGuardPeerAuthorization;
import org.eblocker.server.http.model.WireGuardPeerView;
import org.eblocker.server.http.model.WireGuardPreflightCheck;
import org.eblocker.server.http.model.WireGuardPreflightReport;
import org.eblocker.server.http.model.WireGuardServerStatusView;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.service.WireGuardAuthorizationManagementService;
import org.eblocker.server.http.service.WireGuardClientConfigurationService;
import org.eblocker.server.http.service.WireGuardModeConflictException;
import org.eblocker.server.http.service.WireGuardPeerService;
import org.eblocker.server.http.service.WireGuardServerService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ConflictException;
import org.eblocker.server.http.web.exception.ForbiddenException;
import org.eblocker.server.http.web.exception.NotFoundException;
import org.eblocker.server.http.web.exception.ServiceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class WireGuardServerControllerImplTest {

    private static final String BASE = "/api/adminconsole/developer/wireguard";

    private DeveloperModeService modeService;
    private WireGuardServerService serverService;
    private WireGuardPeerService peerService;
    private WireGuardClientConfigurationService clientConfigService;
    private WireGuardServerControllerImpl controller;

    @BeforeEach
    void setUp() {
        modeService = Mockito.mock(DeveloperModeService.class);
        serverService = Mockito.mock(WireGuardServerService.class);
        peerService = Mockito.mock(WireGuardPeerService.class);
        clientConfigService = Mockito.mock(WireGuardClientConfigurationService.class);
        controller = new WireGuardServerControllerImpl(modeService, serverService, peerService, clientConfigService);
        when(modeService.isActive()).thenReturn(true);
        when(serverService.getMode()).thenReturn(WireGuardExperimentMode.LITE);
    }

    @Test
    void allEndpointsRequireActiveDeveloperMode() {
        when(modeService.isActive()).thenReturn(false);
        Request empty = ControllerTestUtils.createRequest("", HttpMethod.GET, BASE + "/status");
        Response response = new Response();

        assertThrows(ForbiddenException.class, () -> controller.getStatus(empty, response));
        assertThrows(ForbiddenException.class, () -> controller.setMode(empty, response));
        assertThrows(ForbiddenException.class, () -> controller.getPreflight(empty, response));
        assertThrows(ForbiddenException.class, () -> controller.getEndpointConfig(empty, response));
        assertThrows(ForbiddenException.class, () -> controller.setEndpointConfig(empty, response));
        assertThrows(ForbiddenException.class, () -> controller.getPeers(empty, response));
        assertThrows(ForbiddenException.class, () -> controller.createPeer(empty, response));
        assertThrows(ForbiddenException.class, () -> controller.deletePeer(empty, response));
        assertThrows(ForbiddenException.class, () -> controller.setLanAccess(empty, response));
        assertThrows(ForbiddenException.class, () -> controller.setPeerDevice(empty, response));
        assertThrows(ForbiddenException.class, () -> controller.setRouting(empty, response));
        assertThrows(ForbiddenException.class, () -> controller.getDeviceAuthorizations(empty, response));
        assertThrows(ForbiddenException.class, () -> controller.getDeviceAuthorization(empty, response));
        assertThrows(ForbiddenException.class, () -> controller.setDeviceAuthorization(empty, response));
        assertThrows(ForbiddenException.class, () -> controller.setUserAuthorization(empty, response));
        assertThrows(ForbiddenException.class, () -> controller.getClientConfig(empty, response));
        assertThrows(ForbiddenException.class, () -> controller.getPeerQrCode(empty, response));
        assertThrows(ForbiddenException.class, () -> controller.reset(empty, response));
        verifyNoInteractions(serverService, peerService, clientConfigService);
    }

    @Test
    void ausRejectsLiteOnlyEndpointsWith409AndNoSideEffects() {
        when(serverService.getMode()).thenReturn(WireGuardExperimentMode.AUS);
        Request empty = ControllerTestUtils.createRequest("", HttpMethod.GET, BASE + "/endpoint");
        Request idRequest = ControllerTestUtils.createRequest("", HttpMethod.DELETE, BASE + "/peers/7");
        idRequest.addHeader("id", "7");
        Request clientConfigRequest = ControllerTestUtils.createRequest("", HttpMethod.GET,
                BASE + "/peers/7/client-config");
        clientConfigRequest.addHeader("id", "7");
        Request qrRequest = ControllerTestUtils.createRequest("", HttpMethod.GET, BASE + "/peers/7/qrcode");
        qrRequest.addHeader("id", "7");
        Request createRequest = ControllerTestUtils.createRequest("{\"name\":\"Phone\"}",
                HttpMethod.POST, BASE + "/peers");
        Request lanRequest = ControllerTestUtils.createRequest("true", HttpMethod.PUT,
                BASE + "/peers/7/lan-access");
        lanRequest.addHeader("id", "7");

        for (Runnable call : List.<Runnable>of(
                () -> controller.getEndpointConfig(empty, new Response()),
                () -> controller.setEndpointConfig(empty, new Response()),
                () -> controller.getPeers(empty, new Response()),
                () -> controller.createPeer(createRequest, new Response()),
                () -> controller.deletePeer(idRequest, new Response()),
                () -> controller.setLanAccess(lanRequest, new Response()),
                () -> controller.getClientConfig(clientConfigRequest, new Response()),
                () -> controller.getPeerQrCode(qrRequest, new Response()))) {
            ConflictException exception = assertThrows(ConflictException.class, call::run);
            assertEquals("adminconsole.developer.error.wireguardModeInactive", exception.getMessage());
            assertEquals(409, exception.getHttpStatus().code());
        }
        verifyNoInteractions(peerService, clientConfigService);
        verify(serverService, never()).reset();
    }

    @Test
    void ausKeepsStatusPreflightModeResetAndRouting404() {
        when(serverService.getMode()).thenReturn(WireGuardExperimentMode.AUS);
        WireGuardServerStatusView status = new WireGuardServerStatusView();
        when(serverService.getStatus()).thenReturn(status);
        WireGuardPreflightReport report = new WireGuardPreflightReport();
        when(serverService.getPreflight(WireGuardExperimentMode.LITE)).thenReturn(report);
        WireGuardServerStatusView resetStatus = new WireGuardServerStatusView();
        when(serverService.reset()).thenReturn(resetStatus);
        when(serverService.applyMode(WireGuardExperimentMode.LITE, true)).thenReturn(status);

        assertEquals(status, controller.getStatus(
                ControllerTestUtils.createRequest("", HttpMethod.GET, BASE + "/status"), new Response()));
        assertEquals(report, controller.getPreflight(
                ControllerTestUtils.createRequest("", HttpMethod.GET, BASE + "/preflight?targetMode=LITE"),
                new Response()));
        assertEquals(status, controller.setMode(ControllerTestUtils.createRequest(
                "{\"mode\":\"LITE\",\"confirmWarnings\":true}", HttpMethod.PUT, BASE + "/mode"), new Response()));
        assertEquals(resetStatus, controller.reset(
                ControllerTestUtils.createRequest("", HttpMethod.POST, BASE + "/reset"), new Response()));

        when(serverService.isRoutingApiAvailable()).thenReturn(false);
        Request routing = ControllerTestUtils.createRequest("{\"tunnelMode\":\"FULL_TUNNEL\"}",
                HttpMethod.PUT, BASE + "/peers/7/routing");
        routing.addHeader("id", "7");
        assertThrows(NotFoundException.class, () -> controller.setRouting(routing, new Response()));
    }

    @Test
    void endpointSaveFailureReturnsSafe500Key() {
        when(clientConfigService.setEndpointConfig(Mockito.any()))
                .thenThrow(new IllegalStateException("redis down"));
        ServiceException exception = assertThrows(ServiceException.class,
                () -> controller.setEndpointConfig(ControllerTestUtils.createRequest(
                        "{\"type\":\"FIXED_IP\",\"host\":\"203.0.113.42\"}",
                        HttpMethod.PUT, BASE + "/endpoint"), new Response()));
        assertEquals("adminconsole.developer.error.wireguardEndpointSaveFailed", exception.getMessage());
        assertEquals(500, exception.getHttpStatus().code());
    }

    @Test
    void statusReturnsServiceStatus() {
        WireGuardServerStatusView expected = new WireGuardServerStatusView();
        expected.setMode("LITE");
        when(serverService.getStatus()).thenReturn(expected);
        assertEquals(expected, controller.getStatus(
                ControllerTestUtils.createRequest("", HttpMethod.GET, BASE + "/status"), new Response()));
    }

    @Test
    void setModeAppliesModeAndMapsConflictReport() {
        WireGuardServerStatusView status = new WireGuardServerStatusView();
        status.setMode("LITE");
        when(serverService.applyMode(WireGuardExperimentMode.LITE, true)).thenReturn(status);
        Response okResponse = new Response();
        Object result = controller.setMode(ControllerTestUtils.createRequest(
                "{\"mode\":\"LITE\",\"confirmWarnings\":true}", HttpMethod.PUT, BASE + "/mode"), okResponse);
        assertEquals(status, result);
        assertEquals(HttpResponseStatus.OK, okResponse.getResponseStatus());

        WireGuardPreflightReport report = new WireGuardPreflightReport();
        report.setError("openvpn_server_active");
        report.setBlocked(true);
        when(serverService.applyMode(WireGuardExperimentMode.LITE, false))
                .thenThrow(new WireGuardModeConflictException("openvpn_server_active", report));
        Response conflictResponse = new Response();
        Object conflict = controller.setMode(ControllerTestUtils.createRequest(
                "{\"mode\":\"LITE\"}", HttpMethod.PUT, BASE + "/mode"), conflictResponse);
        assertEquals(report, conflict);
        assertEquals(HttpResponseStatus.CONFLICT, conflictResponse.getResponseStatus());
    }

    @Test
    void setModeRejectsMissingAndInvalidMode() {
        assertThrows(BadRequestException.class, () -> controller.setMode(
                ControllerTestUtils.createRequest("{}", HttpMethod.PUT, BASE + "/mode"), new Response()));
        assertThrows(BadRequestException.class, () -> controller.setMode(
                ControllerTestUtils.createRequest("{\"mode\":\"NOPE\"}", HttpMethod.PUT, BASE + "/mode"),
                new Response()));
        verifyNoInteractions(serverService);
    }

    @Test
    void modeEndpointAndRoutingRejectMalformedTrailingAndNonObjectBodies() {
        String[] bodies = {"{bad", "{\"mode\":\"LITE\"} trailing", "[]", "null", "\"LITE\""};
        for (String body : bodies) {
            BadRequestException mode = assertThrows(BadRequestException.class,
                    () -> controller.setMode(ControllerTestUtils.createRequest(
                            body, HttpMethod.PUT, BASE + "/mode"), new Response()));
            assertEquals("adminconsole.developer.error.invalidRequest", mode.getMessage(), body);
            BadRequestException endpoint = assertThrows(BadRequestException.class,
                    () -> controller.setEndpointConfig(ControllerTestUtils.createRequest(
                            body, HttpMethod.PUT, BASE + "/endpoint"), new Response()));
            assertEquals("adminconsole.developer.error.wireguardInvalidEndpoint", endpoint.getMessage(), body);
        }
        verify(serverService, never()).applyMode(Mockito.any(), anyBoolean());
        verify(clientConfigService, never()).setEndpointConfig(Mockito.any());

        when(serverService.getMode()).thenReturn(WireGuardExperimentMode.FULL);
        when(serverService.isRoutingApiAvailable()).thenReturn(true);
        String[] routingBodies = {"{bad", "{\"tunnelMode\":\"FULL_TUNNEL\"} trailing", "[]", "null",
                "{\"tunnelMode\":\"FULL_TUNNEL\",\"customAllowedIps\":\"not-an-array\"}"};
        for (String body : routingBodies) {
            Request routing = ControllerTestUtils.createRequest(
                    body, HttpMethod.PUT, BASE + "/peers/7/routing");
            routing.addHeader("id", "7");
            BadRequestException exception = assertThrows(BadRequestException.class,
                    () -> controller.setRouting(routing, new Response()));
            assertEquals("adminconsole.developer.error.invalidRequest", exception.getMessage(), body);
        }
        verify(peerService, never()).setRouting(anyInt(), Mockito.any(), Mockito.anyList());
    }

    @Test
    void preflightUsesQueryTargetModeAndValidatesInput() {
        WireGuardPreflightReport report = new WireGuardPreflightReport();
        when(serverService.getPreflight(WireGuardExperimentMode.LITE)).thenReturn(report);
        Response response = new Response();
        assertEquals(report, controller.getPreflight(
                ControllerTestUtils.createRequest("", HttpMethod.GET, BASE + "/preflight?targetMode=LITE"),
                response));
        assertThrows(BadRequestException.class, () -> controller.getPreflight(
                ControllerTestUtils.createRequest("", HttpMethod.GET, BASE + "/preflight"), new Response()));
        assertThrows(BadRequestException.class, () -> controller.getPreflight(
                ControllerTestUtils.createRequest("", HttpMethod.GET, BASE + "/preflight?targetMode=NOPE"),
                new Response()));
    }

    @Test
    void endpointGetAndPutValidate() {
        WireGuardEndpointConfig config = new WireGuardEndpointConfig(WireGuardEndpointType.FIXED_IP, "203.0.113.42");
        when(clientConfigService.getEndpointConfig()).thenReturn(config);
        assertEquals(config, controller.getEndpointConfig(
                ControllerTestUtils.createRequest("", HttpMethod.GET, BASE + "/endpoint"), new Response()));

        when(clientConfigService.setEndpointConfig(Mockito.any())).thenReturn(config);
        assertEquals(config, controller.setEndpointConfig(ControllerTestUtils.createRequest(
                "{\"type\":\"FIXED_IP\",\"host\":\"203.0.113.42\"}", HttpMethod.PUT, BASE + "/endpoint"),
                new Response()));

        when(clientConfigService.setEndpointConfig(Mockito.argThat(c -> c != null && "bad".equals(c.getHost()))))
                .thenThrow(new IllegalArgumentException("invalid"));
        assertThrows(BadRequestException.class, () -> controller.setEndpointConfig(ControllerTestUtils.createRequest(
                "{\"type\":\"FIXED_IP\",\"host\":\"bad\"}", HttpMethod.PUT, BASE + "/endpoint"), new Response()));
    }

    @Test
    void peersListCreateDeleteAndLanAccess() {
        WireGuardPeer peer = peer(7, true);
        when(peerService.getPeers()).thenReturn(List.of(peer));
        List<?> peers = controller.getPeers(
                ControllerTestUtils.createRequest("", HttpMethod.GET, BASE + "/peers"), new Response());
        assertEquals(1, peers.size());

        when(peerService.createPeer("Phone", WireGuardExperimentMode.LITE)).thenReturn(peer);
        Response createResponse = new Response();
        Object created = controller.createPeer(ControllerTestUtils.createRequest(
                "{\"name\":\"Phone\"}", HttpMethod.POST, BASE + "/peers"), createResponse);
        assertEquals(HttpResponseStatus.CREATED, createResponse.getResponseStatus());
        assertEquals(7, ((org.eblocker.server.http.model.WireGuardPeerView) created).getId());
        verify(peerService).createPeer("Phone", WireGuardExperimentMode.LITE);

        when(serverService.getMode()).thenReturn(WireGuardExperimentMode.FULL);
        when(peerService.createPeer("FullPhone", WireGuardExperimentMode.FULL)).thenReturn(peer);
        Response fullResponse = new Response();
        Object fullCreated = controller.createPeer(ControllerTestUtils.createRequest(
                "{\"name\":\"FullPhone\"}", HttpMethod.POST, BASE + "/peers"), fullResponse);
        assertEquals(HttpResponseStatus.CREATED, fullResponse.getResponseStatus());
        assertEquals(7, ((org.eblocker.server.http.model.WireGuardPeerView) fullCreated).getId());
        verify(peerService).createPeer("FullPhone", WireGuardExperimentMode.FULL);
        when(serverService.getMode()).thenReturn(WireGuardExperimentMode.LITE);

        assertThrows(BadRequestException.class, () -> controller.createPeer(ControllerTestUtils.createRequest(
                "{\"name\":\" \"}", HttpMethod.POST, BASE + "/peers"), new Response()));

        Request deleteRequest = ControllerTestUtils.createRequest("", HttpMethod.DELETE, BASE + "/peers/7");
        deleteRequest.addHeader("id", "7");
        when(peerService.deletePeer(7)).thenReturn(true);
        assertTrue(controller.deletePeer(deleteRequest, new Response()));
        when(peerService.deletePeer(404)).thenReturn(false);
        Request missingDelete = ControllerTestUtils.createRequest("", HttpMethod.DELETE, BASE + "/peers/404");
        missingDelete.addHeader("id", "404");
        assertThrows(NotFoundException.class, () -> controller.deletePeer(missingDelete, new Response()));

        Request lanRequest = ControllerTestUtils.createRequest("true", HttpMethod.PUT, BASE + "/peers/7/lan-access");
        lanRequest.addHeader("id", "7");
        when(peerService.setLanAccess(7, true)).thenReturn(true);
        when(peerService.getPeer(7)).thenReturn(peer);
        Object lanUpdated = controller.setLanAccess(lanRequest, new Response());
        assertTrue(((org.eblocker.server.http.model.WireGuardPeerView) lanUpdated).isAllowLanAccess());
    }

    @Test
    void invalidPeerIdIsRejected() {
        Request request = ControllerTestUtils.createRequest("", HttpMethod.DELETE, BASE + "/peers/bad");
        request.addHeader("id", "bad");
        assertThrows(BadRequestException.class, () -> controller.deletePeer(request, new Response()));
        Request missing = ControllerTestUtils.createRequest("", HttpMethod.DELETE, BASE + "/peers/");
        assertThrows(BadRequestException.class, () -> controller.deletePeer(missing, new Response()));
        Request negative = ControllerTestUtils.createRequest("", HttpMethod.DELETE, BASE + "/peers/0");
        negative.addHeader("id", "0");
        assertThrows(BadRequestException.class, () -> controller.deletePeer(negative, new Response()));
    }

    @Test
    void routingReturns404InLiteAndAusWithoutSideEffects() {
        for (WireGuardExperimentMode mode : List.of(WireGuardExperimentMode.LITE, WireGuardExperimentMode.AUS)) {
            when(serverService.getMode()).thenReturn(mode);
            when(serverService.isRoutingApiAvailable()).thenReturn(false);
            Request request = ControllerTestUtils.createRequest(
                    "{\"tunnelMode\":\"FULL_TUNNEL\"}", HttpMethod.PUT, BASE + "/peers/7/routing");
            request.addHeader("id", "7");
            NotFoundException exception = assertThrows(NotFoundException.class,
                    () -> controller.setRouting(request, new Response()));
            assertEquals("adminconsole.developer.error.wireguardRoutingUnavailable", exception.getMessage());
        }
        verify(peerService, never()).setRouting(anyInt(), Mockito.any(), Mockito.anyList());
        verify(peerService, never()).setLanAccess(anyInt(), anyBoolean());
    }

    @Test
    void routingInFullValidatesPersistsAndReturnsResolvedViewWithoutSecrets() throws Exception {
        when(serverService.getMode()).thenReturn(WireGuardExperimentMode.FULL);
        when(serverService.isRoutingApiAvailable()).thenReturn(true);
        WireGuardPeer peer = peer(7, false);
        peer.setTunnelMode(org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.CUSTOM);
        peer.setCustomAllowedIps(List.of("10.0.0.0/8", "fd00:0:0:1::/64"));
        when(peerService.setRouting(eq(7),
                eq(org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.CUSTOM),
                eq(List.of("10.1.2.3/8", "fd00:0:0:1::5/64", "10.0.0.0/8")))).thenReturn(true);
        when(peerService.getPeer(7)).thenReturn(peer);
        when(clientConfigService.resolveAllowedIps(peer)).thenReturn(List.of("10.0.0.0/8"));
        Request request = ControllerTestUtils.createRequest(
                "{\"tunnelMode\":\"custom\",\"customAllowedIps\":[\"10.1.2.3/8\",\"fd00:0:0:1::5/64\",\"10.0.0.0/8\"]}",
                HttpMethod.PUT, BASE + "/peers/7/routing");
        request.addHeader("id", "7");

        WireGuardPeerView view = controller.setRouting(request, new Response());

        assertEquals(7, view.getId());
        assertEquals(org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.CUSTOM, view.getTunnelMode());
        assertEquals(List.of("10.0.0.0/8", "fd00:0:0:1::/64"), view.getCustomAllowedIps());
        assertEquals(List.of("10.0.0.0/8"), view.getResolvedAllowedIps());
        String json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(view);
        assertFalse(json.contains("privateKey"));
        assertFalse(json.contains("presharedKey"));
        assertFalse(json.contains("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="));
    }

    @Test
    void routingInFullAcceptsLanOnlyAndFullTunnel() {
        when(serverService.getMode()).thenReturn(WireGuardExperimentMode.FULL);
        when(serverService.isRoutingApiAvailable()).thenReturn(true);
        WireGuardPeer peer = peer(7, false);

        when(peerService.setRouting(eq(7),
                eq(org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.LAN_ONLY), eq(List.of())))
                .thenReturn(true);
        when(peerService.getPeer(7)).thenReturn(peer);
        Request lanOnly = ControllerTestUtils.createRequest(
                "{\"tunnelMode\":\"LAN_ONLY\"}", HttpMethod.PUT, BASE + "/peers/7/routing");
        lanOnly.addHeader("id", "7");
        assertEquals(7, controller.setRouting(lanOnly, new Response()).getId());

        when(peerService.setRouting(eq(7),
                eq(org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.FULL_TUNNEL), eq(List.of())))
                .thenReturn(true);
        Request full = ControllerTestUtils.createRequest(
                "{\"tunnelMode\":\"FULL_TUNNEL\",\"customAllowedIps\":[]}",
                HttpMethod.PUT, BASE + "/peers/7/routing");
        full.addHeader("id", "7");
        assertEquals(7, controller.setRouting(full, new Response()).getId());
    }

    @Test
    void routingInFullRejectsInvalidBodyUnknownPeerAndPersistenceFailure() {
        when(serverService.getMode()).thenReturn(WireGuardExperimentMode.FULL);
        when(serverService.isRoutingApiAvailable()).thenReturn(true);

        Request missingMode = ControllerTestUtils.createRequest("{}", HttpMethod.PUT, BASE + "/peers/7/routing");
        missingMode.addHeader("id", "7");
        BadRequestException missing = assertThrows(BadRequestException.class,
                () -> controller.setRouting(missingMode, new Response()));
        assertEquals("adminconsole.developer.error.invalidRequest", missing.getMessage());

        Request invalidMode = ControllerTestUtils.createRequest(
                "{\"tunnelMode\":\"NOPE\"}", HttpMethod.PUT, BASE + "/peers/7/routing");
        invalidMode.addHeader("id", "7");
        BadRequestException modeException = assertThrows(BadRequestException.class,
                () -> controller.setRouting(invalidMode, new Response()));
        assertEquals("adminconsole.developer.error.wireguardInvalidTunnelMode", modeException.getMessage());

        Request invalidCustom = ControllerTestUtils.createRequest(
                "{\"tunnelMode\":\"CUSTOM\",\"customAllowedIps\":[\"bad\"]}",
                HttpMethod.PUT, BASE + "/peers/7/routing");
        invalidCustom.addHeader("id", "7");
        when(peerService.setRouting(eq(7),
                eq(org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.CUSTOM), Mockito.anyList()))
                .thenThrow(new IllegalArgumentException("invalid"));
        BadRequestException customException = assertThrows(BadRequestException.class,
                () -> controller.setRouting(invalidCustom, new Response()));
        assertEquals("adminconsole.developer.error.wireguardInvalidCustomRoutes", customException.getMessage());

        Request missingPeer = ControllerTestUtils.createRequest(
                "{\"tunnelMode\":\"FULL_TUNNEL\"}", HttpMethod.PUT, BASE + "/peers/404/routing");
        missingPeer.addHeader("id", "404");
        when(peerService.setRouting(eq(404),
                eq(org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.FULL_TUNNEL), eq(List.of())))
                .thenReturn(false);
        NotFoundException notFound = assertThrows(NotFoundException.class,
                () -> controller.setRouting(missingPeer, new Response()));
        assertEquals("adminconsole.developer.error.wireguardPeerNotFound", notFound.getMessage());

        Request failingSave = ControllerTestUtils.createRequest(
                "{\"tunnelMode\":\"FULL_TUNNEL\"}", HttpMethod.PUT, BASE + "/peers/7/routing");
        failingSave.addHeader("id", "7");
        when(peerService.setRouting(eq(7),
                eq(org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.FULL_TUNNEL), eq(List.of())))
                .thenThrow(new IllegalStateException("redis down"));
        ConflictException conflict = assertThrows(ConflictException.class,
                () -> controller.setRouting(failingSave, new Response()));
        assertEquals("adminconsole.developer.error.wireguardPeerUpdateFailed", conflict.getMessage());

        Request badId = ControllerTestUtils.createRequest(
                "{\"tunnelMode\":\"FULL_TUNNEL\"}", HttpMethod.PUT, BASE + "/peers/x/routing");
        badId.addHeader("id", "x");
        assertThrows(BadRequestException.class, () -> controller.setRouting(badId, new Response()));
    }

    @Test
    void peerViewsIncludeResolvedAllowedIpsFromCurrentMode() {
        WireGuardPeer peer = peer(7, false);
        peer.setTunnelMode(org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.LAN_ONLY);
        when(peerService.getPeers()).thenReturn(List.of(peer));
        when(clientConfigService.resolveAllowedIps(peer))
                .thenReturn(List.of("192.168.0.0/16", "10.0.0.0/8"));
        List<?> views = controller.getPeers(
                ControllerTestUtils.createRequest("", HttpMethod.GET, BASE + "/peers"), new Response());
        WireGuardPeerView view = (WireGuardPeerView) views.get(0);
        assertEquals(List.of("192.168.0.0/16", "10.0.0.0/8"), view.getResolvedAllowedIps());
        assertEquals(org.eblocker.server.common.data.wireguard.WireGuardTunnelMode.LAN_ONLY, view.getTunnelMode());
        assertTrue(view.getCustomAllowedIps().isEmpty());
    }

    @Test
    void clientConfigHasNoStoreAndRejectsUnknownPeer() {
        WireGuardPeer peer = peer(7, false);
        when(peerService.getPeer(7)).thenReturn(peer);
        String configuration = "[Interface]\nPrivateKey = SECRET\n";
        when(clientConfigService.renderClientConfig(7)).thenReturn(configuration);
        Request request = ControllerTestUtils.createRequest("", HttpMethod.GET, BASE + "/peers/7/client-config");
        request.addHeader("id", "7");
        Response response = new Response();

        WireGuardClientConfigurationView view = controller.getClientConfig(request, response);
        assertEquals(7, view.getPeerId());
        assertEquals(configuration, view.getConfiguration());
        assertEquals("no-store", response.getHeader("Cache-Control"));
        assertEquals("no-cache", response.getHeader("Pragma"));

        when(peerService.getPeer(404)).thenReturn(null);
        Request missing = ControllerTestUtils.createRequest("", HttpMethod.GET, BASE + "/peers/404/client-config");
        missing.addHeader("id", "404");
        assertThrows(NotFoundException.class, () -> controller.getClientConfig(missing, new Response()));
    }

    @Test
    void clientConfigFailureDoesNotLeakSecrets() {
        WireGuardPeer peer = peer(7, false);
        when(peerService.getPeer(7)).thenReturn(peer);
        when(clientConfigService.renderClientConfig(7))
                .thenThrow(new IllegalStateException("WireGuard peer private key is invalid."));
        Request request = ControllerTestUtils.createRequest("", HttpMethod.GET, BASE + "/peers/7/client-config");
        request.addHeader("id", "7");
        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> controller.getClientConfig(request, new Response()));
        assertEquals("adminconsole.developer.error.wireguardClientConfigUnavailable", exception.getMessage());
    }

    @Test
    void qrcodeReturnsPngWithNoStoreHeaders() {
        WireGuardPeer peer = peer(7, false);
        when(peerService.getPeer(7)).thenReturn(peer);
        byte[] png = new byte[]{(byte) 0x89, 0x50, 0x4e, 0x47, 1, 2, 3};
        when(clientConfigService.renderClientConfigQrPng(7)).thenReturn(png);
        Request request = ControllerTestUtils.createRequest("", HttpMethod.GET, BASE + "/peers/7/qrcode");
        request.addHeader("id", "7");
        Response response = new Response();

        ByteBuf buf = controller.getPeerQrCode(request, response);
        try {
            assertEquals("image/png", response.getContentType());
            assertEquals("no-store", response.getHeader("Cache-Control"));
            assertTrue(response.getHeader("Content-Disposition").contains("wireguard-7.png"));
            assertTrue(java.util.Arrays.equals(png, ByteBufUtil.getBytes(buf)));
        } finally {
            buf.release();
        }
    }

    @Test
    void resetReturnsWipedStatus() {
        WireGuardServerStatusView status = new WireGuardServerStatusView();
        status.setMode("AUS");
        when(serverService.reset()).thenReturn(status);
        assertEquals(status, controller.reset(
                ControllerTestUtils.createRequest("", HttpMethod.POST, BASE + "/reset"), new Response()));
    }

    @Test
    void peerDeviceBindingAndAuthorizationEndpointsDelegateAndMapErrors() {
        WireGuardAuthorizationManagementService management =
                Mockito.mock(WireGuardAuthorizationManagementService.class);
        WireGuardServerControllerImpl authController = new WireGuardServerControllerImpl(
                modeService, serverService, peerService, clientConfigService, management);
        WireGuardPeer peer = peer(7, false);
        when(peerService.setDeviceBinding(7, "device:abc")).thenReturn(true);
        when(peerService.getPeer(7)).thenReturn(peer);
        when(management.getPeerAuthorization(peer)).thenReturn(WireGuardPeerAuthorization.unbound(peer));
        Request bind = ControllerTestUtils.createRequest("{\"deviceId\":\"device:abc\"}",
                HttpMethod.PUT, BASE + "/peers/7/device");
        bind.addHeader("id", "7");
        WireGuardPeerView boundView = authController.setPeerDevice(bind, new Response());
        assertEquals(7, boundView.getId());
        assertTrue(boundView.isAuthorized());
        verify(peerService).setDeviceBinding(7, "device:abc");

        when(peerService.setDeviceBinding(7, "device:missing"))
                .thenThrow(new IllegalArgumentException("not found"));
        Request badDevice = ControllerTestUtils.createRequest("{\"deviceId\":\"device:missing\"}",
                HttpMethod.PUT, BASE + "/peers/7/device");
        badDevice.addHeader("id", "7");
        BadRequestException badRequest = assertThrows(BadRequestException.class,
                () -> authController.setPeerDevice(badDevice, new Response()));
        assertEquals("adminconsole.developer.error.wireguardInvalidDevice", badRequest.getMessage());

        when(peerService.setDeviceBinding(7, "device:other"))
                .thenThrow(new IllegalStateException("already bound"));
        Request conflictBind = ControllerTestUtils.createRequest("{\"deviceId\":\"device:other\"}",
                HttpMethod.PUT, BASE + "/peers/7/device");
        conflictBind.addHeader("id", "7");
        ConflictException conflict = assertThrows(ConflictException.class,
                () -> authController.setPeerDevice(conflictBind, new Response()));
        assertEquals("adminconsole.developer.error.wireguardPeerUpdateFailed", conflict.getMessage());

        WireGuardAuthorizationOverviewView overview =
                new WireGuardAuthorizationOverviewView(true, List.of());
        when(management.getDeviceAuthorizations()).thenReturn(overview);
        assertEquals(overview, authController.getDeviceAuthorizations(
                ControllerTestUtils.createRequest("", HttpMethod.GET,
                        BASE + "/authorization/devices"), new Response()));

        WireGuardAuthorizationView deviceView = new WireGuardAuthorizationView(
                "device:abc", true, true, true, 10, true, true, true, "ALLOWED");
        when(management.getDeviceAuthorization("device:abc")).thenReturn(deviceView);
        Request getDevice = ControllerTestUtils.createRequest("", HttpMethod.GET,
                BASE + "/authorization/devices/device:abc");
        getDevice.addHeader("deviceId", "device:abc");
        assertEquals(deviceView, authController.getDeviceAuthorization(getDevice, new Response()));

        Request noBody = ControllerTestUtils.createRequest("", HttpMethod.PUT,
                BASE + "/authorization/devices/device:abc");
        noBody.addHeader("deviceId", "device:abc");
        assertThrows(BadRequestException.class,
                () -> authController.setDeviceAuthorization(noBody, new Response()));

        when(management.setDeviceAuthorization("device:abc", true)).thenReturn(true);
        Request putDevice = ControllerTestUtils.createRequest("true", HttpMethod.PUT,
                BASE + "/authorization/devices/device:abc");
        putDevice.addHeader("deviceId", "device:abc");
        assertEquals(deviceView, authController.setDeviceAuthorization(putDevice, new Response()));

        when(management.getDeviceAuthorization("device:missing")).thenReturn(null);
        Request missingGet = ControllerTestUtils.createRequest("", HttpMethod.GET,
                BASE + "/authorization/devices/device:missing");
        missingGet.addHeader("deviceId", "device:missing");
        assertThrows(NotFoundException.class,
                () -> authController.getDeviceAuthorization(missingGet, new Response()));

        when(management.setUserAuthorization(20, true)).thenReturn(true);
        Request putUser = ControllerTestUtils.createRequest("true", HttpMethod.PUT,
                BASE + "/authorization/users/20");
        putUser.addHeader("userId", "20");
        assertTrue(authController.setUserAuthorization(putUser, new Response()));

        when(management.setUserAuthorization(10, true))
                .thenThrow(new IllegalArgumentException("built-in system users"));
        Request systemUser = ControllerTestUtils.createRequest("true", HttpMethod.PUT,
                BASE + "/authorization/users/10");
        systemUser.addHeader("userId", "10");
        BadRequestException systemError = assertThrows(BadRequestException.class,
                () -> authController.setUserAuthorization(systemUser, new Response()));
        assertEquals("adminconsole.developer.error.wireguardUserSystemNotAllowed", systemError.getMessage());

        when(management.setUserAuthorization(99, true))
                .thenThrow(new IllegalArgumentException("WireGuard user not found."));
        Request missingUser = ControllerTestUtils.createRequest("true", HttpMethod.PUT,
                BASE + "/authorization/users/99");
        missingUser.addHeader("userId", "99");
        BadRequestException missingError = assertThrows(BadRequestException.class,
                () -> authController.setUserAuthorization(missingUser, new Response()));
        assertEquals("adminconsole.developer.error.wireguardUserNotFound", missingError.getMessage());

        Request negativeUser = ControllerTestUtils.createRequest("true", HttpMethod.PUT,
                BASE + "/authorization/users/-1");
        negativeUser.addHeader("userId", "-1");
        assertThrows(BadRequestException.class,
                () -> authController.setUserAuthorization(negativeUser, new Response()));
    }

    @Test
    void peerViewsCarryAuthorizationStateAndIds() {
        WireGuardAuthorizationManagementService management =
                Mockito.mock(WireGuardAuthorizationManagementService.class);
        WireGuardServerControllerImpl authController = new WireGuardServerControllerImpl(
                modeService, serverService, peerService, clientConfigService, management);
        WireGuardPeer peer = peer(7, false);
        peer.setDeviceId("device:abc");
        when(peerService.getPeers()).thenReturn(List.of(peer));
        when(clientConfigService.resolveAllowedIps(peer)).thenReturn(List.of("0.0.0.0/0"));
        WireGuardPeerAuthorization denied = WireGuardPeerAuthorization.missingDevice(peer, "device:abc");
        when(management.getPeerAuthorization(peer)).thenReturn(denied);
        List<?> views = authController.getPeers(
                ControllerTestUtils.createRequest("", HttpMethod.GET, BASE + "/peers"), new Response());
        WireGuardPeerView view = (WireGuardPeerView) views.get(0);
        assertFalse(view.isAuthorized());
        assertEquals("DEVICE_NOT_FOUND", view.getAuthorizationReason());
    }

    @Test
    void authorizationPutsRejectNonBooleanAndMalformedJsonWithBadRequestKey() {
        WireGuardAuthorizationManagementService management =
                Mockito.mock(WireGuardAuthorizationManagementService.class);
        WireGuardServerControllerImpl authController = new WireGuardServerControllerImpl(
                modeService, serverService, peerService, clientConfigService, management);
        List<String> invalidBodies = List.of(
                "{}",
                "{\"a\":1}",
                "\"true\"",
                "\"false\"",
                "1",
                "0",
                "[]",
                "null",
                "{bad",
                "",
                "   ",
                "true false",
                "true \"junk\"");
        for (String body : invalidBodies) {
            Request deviceRequest = ControllerTestUtils.createRequest(body, HttpMethod.PUT,
                    BASE + "/authorization/devices/device:abc");
            deviceRequest.addHeader("deviceId", "device:abc");
            BadRequestException deviceError = assertThrows(BadRequestException.class,
                    () -> authController.setDeviceAuthorization(deviceRequest, new Response()), body);
            assertEquals(HttpResponseStatus.BAD_REQUEST, deviceError.getHttpStatus());
            assertEquals("adminconsole.developer.error.wireguardInvalidAuthorization",
                    deviceError.getMessage(), body);
            assertFalse(deviceError.getMessage().contains("Cannot deserialize"), body);
            assertFalse(deviceError.getMessage().contains("java.lang"), body);

            Request userRequest = ControllerTestUtils.createRequest(body, HttpMethod.PUT,
                    BASE + "/authorization/users/20");
            userRequest.addHeader("userId", "20");
            BadRequestException userError = assertThrows(BadRequestException.class,
                    () -> authController.setUserAuthorization(userRequest, new Response()), body);
            assertEquals(HttpResponseStatus.BAD_REQUEST, userError.getHttpStatus());
            assertEquals("adminconsole.developer.error.wireguardInvalidAuthorization",
                    userError.getMessage(), body);
            assertFalse(userError.getMessage().contains("Cannot deserialize"), body);
        }
        verifyNoInteractions(management);
    }

    @Test
    void peerDevicePutRejectsMalformedOrWrongTypedBodiesWithInvalidDeviceKey() {
        List<String> invalidBodies = List.of(
                "{}",
                "{\"deviceId\":123}",
                "{\"deviceId\":true}",
                "{\"deviceId\":[]}",
                "{\"deviceId\":{}}",
                "{\"deviceId\":\"\"}",
                "{\"deviceId\":\"   \"}",
                "\"device:abc\"",
                "[]",
                "null",
                "{bad",
                "",
                "{\"deviceId\":\"device:abc\"} trailing");
        for (String body : invalidBodies) {
            Request request = ControllerTestUtils.createRequest(body, HttpMethod.PUT,
                    BASE + "/peers/7/device");
            request.addHeader("id", "7");
            BadRequestException error = assertThrows(BadRequestException.class,
                    () -> controller.setPeerDevice(request, new Response()), body);
            assertEquals(HttpResponseStatus.BAD_REQUEST, error.getHttpStatus());
            assertEquals("adminconsole.developer.error.wireguardInvalidDevice", error.getMessage(), body);
            assertFalse(error.getMessage().contains("Cannot deserialize"), body);
        }
        verifyNoInteractions(peerService);

        WireGuardPeer peer = peer(7, false);
        when(peerService.setDeviceBinding(7, null)).thenReturn(true);
        when(peerService.getPeer(7)).thenReturn(peer);
        Request unbind = ControllerTestUtils.createRequest("{\"deviceId\":null}",
                HttpMethod.PUT, BASE + "/peers/7/device");
        unbind.addHeader("id", "7");
        assertEquals(7, controller.setPeerDevice(unbind, new Response()).getId());
        verify(peerService).setDeviceBinding(7, null);
    }

    @Test
    void createPeerMapsInvalidDeviceAndDuplicateBindingDistinctlyFromNameErrors() {
        WireGuardPeer peer = peer(7, false);
        when(peerService.createPeer("Phone", WireGuardExperimentMode.LITE, "device:missing"))
                .thenThrow(new WireGuardPeerService.InvalidDeviceException("not found"));
        BadRequestException invalidDevice = assertThrows(BadRequestException.class,
                () -> controller.createPeer(ControllerTestUtils.createRequest(
                        "{\"name\":\"Phone\",\"deviceId\":\"device:missing\"}",
                        HttpMethod.POST, BASE + "/peers"), new Response()));
        assertEquals(HttpResponseStatus.BAD_REQUEST, invalidDevice.getHttpStatus());
        assertEquals("adminconsole.developer.error.wireguardInvalidDevice", invalidDevice.getMessage());

        when(peerService.createPeer("Phone", WireGuardExperimentMode.LITE, "device:bound"))
                .thenThrow(new WireGuardPeerService.DeviceAlreadyBoundException("already bound"));
        ConflictException alreadyBound = assertThrows(ConflictException.class,
                () -> controller.createPeer(ControllerTestUtils.createRequest(
                        "{\"name\":\"Phone\",\"deviceId\":\"device:bound\"}",
                        HttpMethod.POST, BASE + "/peers"), new Response()));
        assertEquals(HttpResponseStatus.CONFLICT, alreadyBound.getHttpStatus());
        assertEquals("adminconsole.developer.error.wireguardPeerUpdateFailed", alreadyBound.getMessage());

        when(peerService.createPeer("Phone", WireGuardExperimentMode.LITE, "device:abc")).thenReturn(peer);
        Response createdResponse = new Response();
        WireGuardPeerView created = controller.createPeer(ControllerTestUtils.createRequest(
                "{\"name\":\"Phone\",\"deviceId\":\"device:abc\"}",
                HttpMethod.POST, BASE + "/peers"), createdResponse);
        assertEquals(HttpResponseStatus.CREATED, createdResponse.getResponseStatus());
        assertEquals(7, created.getId());
        verify(peerService).createPeer("Phone", WireGuardExperimentMode.LITE, "device:abc");

        for (String body : List.of("{\"name\":\"Phone\",\"deviceId\":123}",
                "{\"name\":\"Phone\",\"deviceId\":[]}",
                "{\"name\":\"Phone\",\"deviceId\":\"\"}")) {
            BadRequestException badDeviceType = assertThrows(BadRequestException.class,
                    () -> controller.createPeer(ControllerTestUtils.createRequest(body,
                            HttpMethod.POST, BASE + "/peers"), new Response()), body);
            assertEquals("adminconsole.developer.error.wireguardInvalidDevice",
                    badDeviceType.getMessage(), body);
        }

        for (String body : List.of("{}", "{\"name\":\" \"}", "{\"name\":123}")) {
            BadRequestException badName = assertThrows(BadRequestException.class,
                    () -> controller.createPeer(ControllerTestUtils.createRequest(body,
                            HttpMethod.POST, BASE + "/peers"), new Response()), body);
            assertEquals("adminconsole.developer.error.wireguardInvalidPeerName",
                    badName.getMessage(), body);
        }

        for (String body : List.of("{bad", "[]", "\"x\"", "null", "", "{\"name\":\"x\"} trailing")) {
            BadRequestException malformed = assertThrows(BadRequestException.class,
                    () -> controller.createPeer(ControllerTestUtils.createRequest(body,
                            HttpMethod.POST, BASE + "/peers"), new Response()), body);
            assertEquals(HttpResponseStatus.BAD_REQUEST, malformed.getHttpStatus());
            assertEquals("adminconsole.developer.error.invalidRequest", malformed.getMessage(), body);
            assertFalse(malformed.getMessage().contains("Cannot deserialize"), body);
        }
    }

    @Test
    void lanAccessPutRejectsNonBooleanJsonWithBadRequestKey() {
        for (String body : List.of("{}", "{\"a\":1}", "\"true\"", "1", "[]", "null", "{bad")) {
            Request request = ControllerTestUtils.createRequest(body, HttpMethod.PUT,
                    BASE + "/peers/7/lan-access");
            request.addHeader("id", "7");
            BadRequestException error = assertThrows(BadRequestException.class,
                    () -> controller.setLanAccess(request, new Response()), body);
            assertEquals("adminconsole.developer.error.invalidRequest", error.getMessage(), body);
            assertFalse(error.getMessage().contains("Cannot deserialize"), body);
        }
        verify(peerService, never()).setLanAccess(anyInt(), anyBoolean());
    }

    private WireGuardPeer peer(int id, boolean lanAccess) {
        WireGuardPeer peer = new WireGuardPeer();
        peer.setId(id);
        peer.setName("Phone");
        peer.setAllowedIp("10.13.13.2/32");
        peer.setPrivateKey("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");
        peer.setPublicKey("BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=");
        peer.setPresharedKey("CCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC=");
        peer.setAllowLanAccess(lanAccess);
        return peer;
    }
}
