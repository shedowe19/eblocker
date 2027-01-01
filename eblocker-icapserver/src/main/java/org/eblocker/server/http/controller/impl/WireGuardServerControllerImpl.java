package org.eblocker.server.http.controller.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.eblocker.server.common.data.wireguard.WireGuardEndpointConfig;
import org.eblocker.server.common.data.wireguard.WireGuardExperimentMode;
import org.eblocker.server.common.data.wireguard.WireGuardPeer;
import org.eblocker.server.common.data.wireguard.WireGuardTunnelMode;
import org.eblocker.server.http.controller.WireGuardServerController;
import org.eblocker.server.http.model.WireGuardAuthorizationOverviewView;
import org.eblocker.server.http.model.WireGuardAuthorizationView;
import org.eblocker.server.http.model.WireGuardClientConfigurationView;
import org.eblocker.server.http.model.WireGuardModeRequest;
import org.eblocker.server.http.model.WireGuardPeerAuthorization;
import org.eblocker.server.http.model.WireGuardPeerRoutingRequest;
import org.eblocker.server.http.model.WireGuardPeerView;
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

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Developer-gated WireGuard server API (Phase 2a: AUS/LITE/FULL).
 *
 * All routes live under /api/adminconsole/developer/wireguard and require an
 * active Developer Mode. Secret-free views are returned by GET operations;
 * client-config and qrcode are explicit sensitive endpoints with
 * Cache-Control: no-store. Per-peer routing is only served in FULL and
 * returns 404 in LITE/AUS.
 */
public class WireGuardServerControllerImpl implements WireGuardServerController {

    private final DeveloperModeService developerModeService;
    private final WireGuardServerService serverService;
    private final WireGuardPeerService peerService;
    private final WireGuardClientConfigurationService clientConfigurationService;
    private final WireGuardAuthorizationManagementService authorizationManagementService;

    @Inject
    public WireGuardServerControllerImpl(DeveloperModeService developerModeService,
                                         WireGuardServerService serverService,
                                         WireGuardPeerService peerService,
                                         WireGuardClientConfigurationService clientConfigurationService,
                                         WireGuardAuthorizationManagementService authorizationManagementService) {
        this.developerModeService = developerModeService;
        this.serverService = serverService;
        this.peerService = peerService;
        this.clientConfigurationService = clientConfigurationService;
        this.authorizationManagementService = authorizationManagementService;
    }

    public WireGuardServerControllerImpl(DeveloperModeService developerModeService,
                                         WireGuardServerService serverService,
                                         WireGuardPeerService peerService,
                                         WireGuardClientConfigurationService clientConfigurationService) {
        this(developerModeService, serverService, peerService, clientConfigurationService, null);
    }

    @Override
    public WireGuardServerStatusView getStatus(Request request, Response response) {
        requireActive();
        return serverService.getStatus();
    }

    @Override
    public Object setMode(Request request, Response response) {
        requireActive();
        WireGuardModeRequest body = readJsonBodyAs(request, WireGuardModeRequest.class,
                "adminconsole.developer.error.invalidRequest");
        if (body == null || body.getMode() == null || body.getMode().trim().isEmpty()) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest");
        }
        final WireGuardExperimentMode target;
        try {
            target = WireGuardExperimentMode.parse(body.getMode());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("adminconsole.developer.error.wireguardInvalidMode", e);
        }
        try {
            return serverService.applyMode(target, Boolean.TRUE.equals(body.getConfirmWarnings()));
        } catch (WireGuardModeConflictException e) {
            response.setResponseStatus(HttpResponseStatus.CONFLICT);
            return e.getReport();
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest", e);
        }
    }

    @Override
    public WireGuardPreflightReport getPreflight(Request request, Response response) {
        requireActive();
        String targetValue = null;
        Map<String, String> query = request.getQueryStringMap();
        if (query != null) {
            targetValue = query.get("targetMode");
        }
        if (targetValue == null || targetValue.trim().isEmpty()) {
            targetValue = request.getHeader("targetMode");
        }
        if (targetValue == null || targetValue.trim().isEmpty()) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest");
        }
        try {
            return serverService.getPreflight(WireGuardExperimentMode.parse(targetValue));
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("adminconsole.developer.error.wireguardInvalidMode", e);
        }
    }

    @Override
    public WireGuardEndpointConfig getEndpointConfig(Request request, Response response) {
        requireActive();
        requireLiteOrFullMode();
        return clientConfigurationService.getEndpointConfig();
    }

    @Override
    public WireGuardEndpointConfig setEndpointConfig(Request request, Response response) {
        requireActive();
        requireLiteOrFullMode();
        WireGuardEndpointConfig config = readJsonBodyAs(request, WireGuardEndpointConfig.class,
                "adminconsole.developer.error.wireguardInvalidEndpoint");
        try {
            return clientConfigurationService.setEndpointConfig(config);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("adminconsole.developer.error.wireguardInvalidEndpoint", e);
        } catch (IllegalStateException e) {
            throw new ServiceException("adminconsole.developer.error.wireguardEndpointSaveFailed", e);
        }
    }

    @Override
    public List<WireGuardPeerView> getPeers(Request request, Response response) {
        requireActive();
        requireLiteOrFullMode();
        return peerService.getPeers().stream().map(this::toPeerView).collect(Collectors.toList());
    }

    @Override
    public WireGuardPeerView createPeer(Request request, Response response) {
        requireActive();
        requireLiteOrFullMode();
        JsonNode body = readJsonObjectBody(request, "adminconsole.developer.error.invalidRequest");
        JsonNode nameNode = body.get("name");
        if (nameNode == null || !nameNode.isTextual() || nameNode.textValue().trim().isEmpty()) {
            throw new BadRequestException("adminconsole.developer.error.wireguardInvalidPeerName");
        }
        String name = nameNode.textValue();
        String deviceId = null;
        if (body.has("deviceId")) {
            JsonNode deviceNode = body.get("deviceId");
            if (!deviceNode.isNull()) {
                if (!deviceNode.isTextual()) {
                    throw new BadRequestException("adminconsole.developer.error.wireguardInvalidDevice");
                }
                deviceId = deviceNode.textValue();
                if (deviceId == null || deviceId.trim().isEmpty()) {
                    throw new BadRequestException("adminconsole.developer.error.wireguardInvalidDevice");
                }
                deviceId = deviceId.trim();
            }
        }
        try {
            WireGuardPeer peer = deviceId != null
                    ? peerService.createPeer(name, serverService.getMode(), deviceId)
                    : peerService.createPeer(name, serverService.getMode());
            response.setResponseCode(HttpResponseStatus.CREATED.code());
            return toPeerView(peer);
        } catch (WireGuardPeerService.InvalidDeviceException e) {
            throw new BadRequestException("adminconsole.developer.error.wireguardInvalidDevice", e);
        } catch (WireGuardPeerService.DeviceAlreadyBoundException e) {
            throw new ConflictException("adminconsole.developer.error.wireguardPeerUpdateFailed", e);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("adminconsole.developer.error.wireguardInvalidPeerName", e);
        } catch (IllegalStateException e) {
            throw new ConflictException("adminconsole.developer.error.wireguardPeerCreateFailed", e);
        }
    }

    @Override
    public boolean deletePeer(Request request, Response response) {
        requireActive();
        requireLiteOrFullMode();
        int id = parsePeerId(request);
        try {
            if (!peerService.deletePeer(id)) {
                throw new NotFoundException("adminconsole.developer.error.wireguardPeerNotFound");
            }
            return true;
        } catch (IllegalStateException e) {
            throw new ConflictException("adminconsole.developer.error.wireguardPeerDeleteFailed", e);
        }
    }

    @Override
    public WireGuardPeerView setLanAccess(Request request, Response response) {
        requireActive();
        requireLiteOrFullMode();
        int id = parsePeerId(request);
        boolean allowLanAccess = readStrictBooleanBody(request, "adminconsole.developer.error.invalidRequest");
        try {
            if (!peerService.setLanAccess(id, allowLanAccess)) {
                throw new NotFoundException("adminconsole.developer.error.wireguardPeerNotFound");
            }
        } catch (IllegalStateException e) {
            throw new ConflictException("adminconsole.developer.error.wireguardPeerUpdateFailed", e);
        }
        WireGuardPeer peer = peerService.getPeer(id);
        if (peer == null) {
            throw new NotFoundException("adminconsole.developer.error.wireguardPeerNotFound");
        }
        return toPeerView(peer);
    }

    @Override
    public WireGuardPeerView setPeerDevice(Request request, Response response) {
        requireActive();
        requireLiteOrFullMode();
        int id = parsePeerId(request);
        JsonNode body = readJsonObjectBody(request, "adminconsole.developer.error.wireguardInvalidDevice");
        if (!body.has("deviceId")) {
            throw new BadRequestException("adminconsole.developer.error.wireguardInvalidDevice");
        }
        JsonNode deviceNode = body.get("deviceId");
        String deviceId;
        if (deviceNode.isNull()) {
            deviceId = null;
        } else if (deviceNode.isTextual()) {
            deviceId = deviceNode.textValue();
            if (deviceId == null || deviceId.trim().isEmpty()) {
                throw new BadRequestException("adminconsole.developer.error.wireguardInvalidDevice");
            }
            deviceId = deviceId.trim();
        } else {
            throw new BadRequestException("adminconsole.developer.error.wireguardInvalidDevice");
        }
        try {
            if (!peerService.setDeviceBinding(id, deviceId)) {
                throw new NotFoundException("adminconsole.developer.error.wireguardPeerNotFound");
            }
        } catch (WireGuardPeerService.InvalidDeviceException e) {
            throw new BadRequestException("adminconsole.developer.error.wireguardInvalidDevice", e);
        } catch (WireGuardPeerService.DeviceAlreadyBoundException e) {
            throw new ConflictException("adminconsole.developer.error.wireguardPeerUpdateFailed", e);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("adminconsole.developer.error.wireguardInvalidDevice", e);
        } catch (IllegalStateException e) {
            throw new ConflictException("adminconsole.developer.error.wireguardPeerUpdateFailed", e);
        }
        WireGuardPeer peer = peerService.getPeer(id);
        if (peer == null) {
            throw new NotFoundException("adminconsole.developer.error.wireguardPeerNotFound");
        }
        return toPeerView(peer);
    }

    @Override
    public WireGuardAuthorizationOverviewView getDeviceAuthorizations(Request request, Response response) {
        requireActive();
        if (authorizationManagementService == null) {
            throw new ServiceException("adminconsole.developer.error.wireguardAuthorizationFailed");
        }
        return authorizationManagementService.getDeviceAuthorizations();
    }

    @Override
    public WireGuardAuthorizationView getDeviceAuthorization(Request request, Response response) {
        requireActive();
        if (authorizationManagementService == null) {
            throw new ServiceException("adminconsole.developer.error.wireguardAuthorizationFailed");
        }
        String deviceId = requireTextHeader(request, "deviceId",
                "adminconsole.developer.error.wireguardInvalidDevice");
        WireGuardAuthorizationView view = authorizationManagementService.getDeviceAuthorization(deviceId);
        if (view == null) {
            throw new NotFoundException("adminconsole.developer.error.wireguardDeviceNotFound");
        }
        return view;
    }

    @Override
    public WireGuardAuthorizationView setDeviceAuthorization(Request request, Response response) {
        requireActive();
        if (authorizationManagementService == null) {
            throw new ServiceException("adminconsole.developer.error.wireguardAuthorizationFailed");
        }
        String deviceId = requireTextHeader(request, "deviceId",
                "adminconsole.developer.error.wireguardInvalidDevice");
        boolean enabled = readStrictBooleanBody(request,
                "adminconsole.developer.error.wireguardInvalidAuthorization");
        try {
            if (!authorizationManagementService.setDeviceAuthorization(deviceId, enabled)) {
                throw new NotFoundException("adminconsole.developer.error.wireguardDeviceNotFound");
            }
        } catch (IllegalStateException e) {
            throw new ConflictException("adminconsole.developer.error.wireguardAuthorizationFailed", e);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("adminconsole.developer.error.wireguardInvalidDevice", e);
        }
        return authorizationManagementService.getDeviceAuthorization(deviceId);
    }

    @Override
    public boolean setUserAuthorization(Request request, Response response) {
        requireActive();
        if (authorizationManagementService == null) {
            throw new ServiceException("adminconsole.developer.error.wireguardAuthorizationFailed");
        }
        String value = requireTextHeader(request, "userId",
                "adminconsole.developer.error.wireguardInvalidAuthorization");
        int userId;
        try {
            userId = Integer.parseInt(value.trim());
            if (userId < 0) {
                throw new NumberFormatException("negative user id");
            }
        } catch (NumberFormatException e) {
            throw new BadRequestException("adminconsole.developer.error.wireguardInvalidAuthorization", e);
        }
        boolean enabled = readStrictBooleanBody(request,
                "adminconsole.developer.error.wireguardInvalidAuthorization");
        try {
            return authorizationManagementService.setUserAuthorization(userId, enabled);
        } catch (IllegalArgumentException e) {
            String message = e.getMessage() == null ? "" : e.getMessage();
            if (message.contains("system")) {
                throw new BadRequestException("adminconsole.developer.error.wireguardUserSystemNotAllowed", e);
            }
            throw new BadRequestException("adminconsole.developer.error.wireguardUserNotFound", e);
        } catch (IllegalStateException e) {
            throw new ConflictException("adminconsole.developer.error.wireguardAuthorizationFailed", e);
        }
    }

    @Override
    public WireGuardPeerView setRouting(Request request, Response response) {
        requireActive();
        if (!serverService.isRoutingApiAvailable()) {
            throw new NotFoundException("adminconsole.developer.error.wireguardRoutingUnavailable");
        }
        int id = parsePeerId(request);
        WireGuardPeerRoutingRequest body = readJsonBodyAs(request, WireGuardPeerRoutingRequest.class,
                "adminconsole.developer.error.invalidRequest");
        if (body == null || body.getTunnelMode() == null || body.getTunnelMode().trim().isEmpty()) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest");
        }
        final WireGuardTunnelMode tunnelMode;
        try {
            tunnelMode = WireGuardTunnelMode.parse(body.getTunnelMode());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("adminconsole.developer.error.wireguardInvalidTunnelMode", e);
        }
        try {
            if (!peerService.setRouting(id, tunnelMode, body.getCustomAllowedIps())) {
                throw new NotFoundException("adminconsole.developer.error.wireguardPeerNotFound");
            }
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("adminconsole.developer.error.wireguardInvalidCustomRoutes", e);
        } catch (IllegalStateException e) {
            throw new ConflictException("adminconsole.developer.error.wireguardPeerUpdateFailed", e);
        }
        WireGuardPeer peer = peerService.getPeer(id);
        if (peer == null) {
            throw new NotFoundException("adminconsole.developer.error.wireguardPeerNotFound");
        }
        return toPeerView(peer);
    }

    @Override
    public WireGuardClientConfigurationView getClientConfig(Request request, Response response) {
        requireActive();
        requireLiteOrFullMode();
        int id = parsePeerId(request);
        if (peerService.getPeer(id) == null) {
            throw new NotFoundException("adminconsole.developer.error.wireguardPeerNotFound");
        }
        String configuration;
        try {
            configuration = clientConfigurationService.renderClientConfig(id);
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new BadRequestException("adminconsole.developer.error.wireguardClientConfigUnavailable", e);
        }
        response.setHeader("Cache-Control", "no-store");
        response.addHeader("Pragma", "no-cache");
        return new WireGuardClientConfigurationView(id, configuration);
    }

    @Override
    public ByteBuf getPeerQrCode(Request request, Response response) {
        requireActive();
        requireLiteOrFullMode();
        int id = parsePeerId(request);
        if (peerService.getPeer(id) == null) {
            throw new NotFoundException("adminconsole.developer.error.wireguardPeerNotFound");
        }
        byte[] png;
        try {
            png = clientConfigurationService.renderClientConfigQrPng(id);
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new BadRequestException("adminconsole.developer.error.wireguardClientConfigUnavailable", e);
        }
        response.setContentType("image/png");
        response.setHeader("Cache-Control", "no-store");
        response.addHeader("Pragma", "no-cache");
        response.addHeader("Content-Disposition", "inline; filename=\"wireguard-" + id + ".png\"");
        return Unpooled.wrappedBuffer(png);
    }

    @Override
    public WireGuardServerStatusView reset(Request request, Response response) {
        requireActive();
        return serverService.reset();
    }

    private WireGuardPeerView toPeerView(WireGuardPeer peer) {
        WireGuardPeerView view = WireGuardPeerView.fromPeer(peer,
                clientConfigurationService.resolveAllowedIps(peer));
        if (authorizationManagementService != null) {
            WireGuardPeerAuthorization authorization =
                    authorizationManagementService.getPeerAuthorization(peer);
            if (authorization != null) {
                view.applyAuthorization(authorization.isAuthorized(), authorization.getReason(),
                        authorization.getAssignedUserId());
            }
        }
        return view;
    }

    private <T> T readJsonBodyAs(Request request, Class<T> type, String errorKey) {
        JsonNode node = readJsonObjectBody(request, errorKey);
        try {
            return request.getSerializer().getMapper().treeToValue(node, type);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw new BadRequestException(errorKey, e);
        }
    }

    private JsonNode readJsonObjectBody(Request request, String errorKey) {
        JsonNode node = readJsonBody(request, errorKey);
        if (!node.isObject()) {
            throw new BadRequestException(errorKey);
        }
        return node;
    }

    private JsonNode readJsonBody(Request request, String errorKey) {
        JsonNode node;
        try {
            byte[] body = request.getBodyAsBytes();
            if (body == null || body.length == 0) {
                throw new BadRequestException(errorKey);
            }
            ObjectMapper mapper = request.getSerializer().getMapper();
            node = mapper.reader()
                    .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readTree(body);
        } catch (BadRequestException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new BadRequestException(errorKey, e);
        }
        if (node == null || node.isMissingNode() || node.isNull()) {
            throw new BadRequestException(errorKey);
        }
        return node;
    }

    private boolean readStrictBooleanBody(Request request, String errorKey) {
        JsonNode node = readJsonBody(request, errorKey);
        if (!node.isBoolean()) {
            throw new BadRequestException(errorKey);
        }
        return node.booleanValue();
    }

    private String requireTextHeader(Request request, String headerName, String errorKey) {
        String value = request.getHeader(headerName);
        if (value == null || value.trim().isEmpty()) {
            throw new BadRequestException(errorKey);
        }
        return value.trim();
    }

    private void requireActive() {
        if (developerModeService == null || !developerModeService.isActive()) {
            throw new ForbiddenException("adminconsole.developer.error.inactive");
        }
    }

    /**
     * Design state table: endpoint, peers, LAN access, client config and QR
     * are only served in LITE/FULL. In AUS they return 409 without generating
     * keys, touching helper configuration or mutating persisted state.
     */
    private void requireLiteOrFullMode() {
        WireGuardExperimentMode mode = serverService.getMode();
        if (mode == null || mode == WireGuardExperimentMode.AUS) {
            throw new ConflictException("adminconsole.developer.error.wireguardModeInactive");
        }
    }

    private int parsePeerId(Request request) {
        String value = request.getHeader("id");
        if (value == null || value.trim().isEmpty()) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest");
        }
        try {
            int id = Integer.parseInt(value.trim());
            if (id <= 0) {
                throw new NumberFormatException("non-positive id");
            }
            return id;
        } catch (NumberFormatException e) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest", e);
        }
    }
}
