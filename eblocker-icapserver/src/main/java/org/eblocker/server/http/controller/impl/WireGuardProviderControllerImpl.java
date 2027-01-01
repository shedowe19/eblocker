package org.eblocker.server.http.controller.impl;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.eblocker.server.http.controller.WireGuardProviderController;
import org.eblocker.server.http.model.WireGuardProviderClientConfigView;
import org.eblocker.server.http.model.WireGuardProviderErrorResponse;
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

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Developer-gated provider API. Every route calls {@code requireActive()}
 * (403 when Developer Mode is inactive). Bodies are limited to 64 KiB;
 * profile responses are secret-free, while client-config/qrcode exports are
 * explicit sensitive endpoints served with {@code Cache-Control: no-store}.
 */
public class WireGuardProviderControllerImpl implements WireGuardProviderController {

    private static final int MAX_BODY_BYTES = 64 * 1024;
    private static final String INVALID_REQUEST_KEY =
            "adminconsole.developer.error.wireguardProviderInvalidRequest";

    private final DeveloperModeService developerModeService;
    private final WireGuardProviderService providerService;

    @Inject
    public WireGuardProviderControllerImpl(DeveloperModeService developerModeService,
                                           WireGuardProviderService providerService) {
        this.developerModeService = developerModeService;
        this.providerService = providerService;
    }

    @Override
    public WireGuardProviderStatusView getStatus(Request request, Response response) {
        requireActive();
        return providerService.getStatus();
    }

    @Override
    public List<WireGuardProviderProfileView> getProfiles(Request request, Response response) {
        requireActive();
        return providerService.listProfiles();
    }

    @Override
    public Object createProfile(Request request, Response response) {
        requireActive();
        if (isBodyTooLarge(request)) {
            return rejectTooLarge(response);
        }
        try {
            WireGuardProviderProfileView view = providerService.createProfile(bodyBytes(request), false);
            response.setResponseCode(HttpResponseStatus.CREATED.code());
            return view;
        } catch (WireGuardProviderValidationException e) {
            return validationError(response, e);
        } catch (WireGuardProviderConflictException e) {
            return conflict(response, e);
        }
    }

    @Override
    public WireGuardProviderImportResult importProfile(Request request, Response response) {
        requireActive();
        if (isBodyTooLarge(request)) {
            rejectTooLarge(response);
            return null;
        }
        String contentType = request.getHeader("Content-Type");
        if (contentType != null && !contentType.trim().isEmpty()
                && !contentType.toLowerCase(Locale.ROOT).startsWith("text/plain")) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest");
        }
        Map<String, String> query = request.getQueryStringMap();
        boolean commit = query != null && "true".equalsIgnoreCase(String.valueOf(query.get("commit")));
        String name = query == null ? null : query.get("name");
        WireGuardProviderImportResult result = providerService.importConf(
                bodyBytes(request), name, commit);
        if (!result.isValid()) {
            response.setResponseStatus(HttpResponseStatus.BAD_REQUEST);
        } else if (result.isCommitted()) {
            response.setResponseCode(HttpResponseStatus.CREATED.code());
        }
        return result;
    }

    @Override
    public WireGuardProviderProfileView getProfile(Request request, Response response) {
        requireActive();
        int id = parseProfileId(request);
        WireGuardProviderProfileView view = providerService.getProfileView(id);
        if (view == null) {
            throw new NotFoundException("adminconsole.developer.error.wireguardProviderNotFound");
        }
        return view;
    }

    @Override
    public Object updateProfile(Request request, Response response) {
        requireActive();
        int id = parseProfileId(request);
        if (isBodyTooLarge(request)) {
            return rejectTooLarge(response);
        }
        try {
            return providerService.updateProfile(id, bodyBytes(request), false);
        } catch (WireGuardProviderValidationException e) {
            return validationError(response, e);
        } catch (WireGuardProviderConflictException e) {
            return conflict(response, e);
        }
    }

    @Override
    public Object deleteProfile(Request request, Response response) {
        requireActive();
        int id = parseProfileId(request);
        if (!providerService.deleteProfile(id)) {
            throw new NotFoundException("adminconsole.developer.error.wireguardProviderNotFound");
        }
        return true;
    }

    @Override
    public Object generateKeypair(Request request, Response response) {
        requireActive();
        int id = parseProfileId(request);
        Map<String, String> query = request.getQueryStringMap();
        String confirmValue = query == null ? null : query.get("confirm");
        if (confirmValue == null) {
            confirmValue = request.getHeader("confirm");
        }
        boolean confirm = "true".equalsIgnoreCase(confirmValue);
        try {
            return providerService.generateKeypair(id, confirm);
        } catch (WireGuardProviderValidationException e) {
            return validationError(response, e);
        } catch (WireGuardProviderConflictException e) {
            return conflict(response, e);
        }
    }

    @Override
    public WireGuardProviderRoutingView getRouting(Request request, Response response) {
        requireActive();
        return providerService.getRouting(parseProfileId(request));
    }

    @Override
    public Object updateRouting(Request request, Response response) {
        requireActive();
        int id = parseProfileId(request);
        if (isBodyTooLarge(request)) {
            return rejectTooLarge(response);
        }
        JsonNode body = readJsonObjectBody(request, INVALID_REQUEST_KEY);
        WireGuardProviderRoutingRequest routingRequest = new WireGuardProviderRoutingRequest();
        routingRequest.setRoutingMode(optionalText(body, "routingMode", INVALID_REQUEST_KEY));
        routingRequest.setCustomAllowedIps(
                optionalStringList(body, "customAllowedIps", INVALID_REQUEST_KEY));
        try {
            return providerService.updateRouting(id, routingRequest);
        } catch (WireGuardProviderValidationException e) {
            return validationError(response, e);
        } catch (WireGuardProviderConflictException e) {
            return conflict(response, e);
        }
    }

    @Override
    public Object setDevices(Request request, Response response) {
        requireActive();
        int id = parseProfileId(request);
        if (isBodyTooLarge(request)) {
            return rejectTooLarge(response);
        }
        JsonNode body = readJsonObjectBody(request, INVALID_REQUEST_KEY);
        List<String> deviceIds = optionalStringList(body, "deviceIds", INVALID_REQUEST_KEY);
        boolean force = optionalBoolean(body, "force", false, INVALID_REQUEST_KEY);
        try {
            return providerService.setDevices(id, deviceIds, force);
        } catch (WireGuardProviderValidationException e) {
            return validationError(response, e);
        } catch (WireGuardProviderConflictException e) {
            return conflict(response, e);
        }
    }

    @Override
    public Object setEnabled(Request request, Response response) {
        requireActive();
        int id = parseProfileId(request);
        if (isBodyTooLarge(request)) {
            return rejectTooLarge(response);
        }
        JsonNode body = readJsonObjectBody(request, INVALID_REQUEST_KEY);
        boolean enabled = requireBoolean(body, "enabled", INVALID_REQUEST_KEY);
        try {
            if (enabled) {
                return providerService.enableProfile(id);
            }
            return providerService.disableProfile(id);
        } catch (WireGuardProviderValidationException e) {
            return validationError(response, e);
        } catch (WireGuardProviderConflictException e) {
            return conflict(response, e);
        }
    }

    @Override
    public WireGuardProviderPreflightReport getPreflight(Request request, Response response) {
        requireActive();
        Map<String, String> query = request.getQueryStringMap();
        Integer profileId = null;
        if (query != null && query.get("profileId") != null && !query.get("profileId").trim().isEmpty()) {
            try {
                int parsed = Integer.parseInt(query.get("profileId").trim());
                if (parsed <= 0) {
                    throw new NumberFormatException("non-positive");
                }
                profileId = parsed;
            } catch (NumberFormatException e) {
                throw new BadRequestException("adminconsole.developer.error.invalidRequest", e);
            }
        }
        return providerService.getPreflight(profileId);
    }

    @Override
    public WireGuardProviderStatusView reset(Request request, Response response) {
        requireActive();
        return providerService.reset();
    }

    @Override
    public WireGuardProviderClientConfigView getClientConfig(Request request, Response response) {
        requireActive();
        int id = parseProfileId(request);
        WireGuardProviderClientConfigView view = providerService.getClientConfig(id);
        response.setHeader("Cache-Control", "no-store");
        response.addHeader("Pragma", "no-cache");
        return view;
    }

    @Override
    public ByteBuf getQrCode(Request request, Response response) {
        requireActive();
        int id = parseProfileId(request);
        byte[] png = providerService.renderQrPng(id);
        response.setContentType("image/png");
        response.setHeader("Cache-Control", "no-store");
        response.addHeader("Pragma", "no-cache");
        response.addHeader("Content-Disposition", "inline; filename=\"wireguard-provider-" + id + ".png\"");
        return Unpooled.wrappedBuffer(png);
    }

    private WireGuardProviderErrorResponse conflict(Response response, WireGuardProviderConflictException e) {
        response.setResponseStatus(HttpResponseStatus.valueOf(e.getHttpStatus()));
        return e.getResponse();
    }

    private WireGuardProviderErrorResponse validationError(Response response,
                                                          WireGuardProviderValidationException e) {
        response.setResponseStatus(HttpResponseStatus.BAD_REQUEST);
        WireGuardProviderErrorResponse error = new WireGuardProviderErrorResponse(
                "profile_invalid", "adminconsole.developer.error.wireguardProviderInvalidProfile");
        error.setErrors(e.getErrors());
        return error;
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
            byte[] body = bodyBytes(request);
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

    private String optionalText(JsonNode body, String field, String errorKey) {
        if (!body.has(field)) {
            return null;
        }
        JsonNode node = body.get(field);
        if (node.isNull()) {
            return null;
        }
        if (!node.isTextual()) {
            throw new BadRequestException(errorKey);
        }
        return node.textValue();
    }

    private boolean optionalBoolean(JsonNode body, String field, boolean defaultValue, String errorKey) {
        if (!body.has(field)) {
            return defaultValue;
        }
        JsonNode node = body.get(field);
        if (node.isNull()) {
            return defaultValue;
        }
        if (!node.isBoolean()) {
            throw new BadRequestException(errorKey);
        }
        return node.booleanValue();
    }

    private boolean requireBoolean(JsonNode body, String field, String errorKey) {
        if (!body.has(field)) {
            throw new BadRequestException(errorKey);
        }
        JsonNode node = body.get(field);
        if (node == null || node.isNull() || !node.isBoolean()) {
            throw new BadRequestException(errorKey);
        }
        return node.booleanValue();
    }

    private List<String> optionalStringList(JsonNode body, String field, String errorKey) {
        List<String> result = new ArrayList<>();
        if (!body.has(field)) {
            return result;
        }
        JsonNode node = body.get(field);
        if (node.isNull()) {
            return result;
        }
        if (!node.isArray()) {
            throw new BadRequestException(errorKey);
        }
        for (JsonNode element : node) {
            if (element == null || !element.isTextual() || element.textValue() == null) {
                throw new BadRequestException(errorKey);
            }
            result.add(element.textValue());
        }
        return result;
    }

    private byte[] bodyBytes(Request request) {
        ByteBuf body = request.getBody();
        if (body == null) {
            return new byte[0];
        }
        byte[] bytes = new byte[body.readableBytes()];
        body.getBytes(body.readerIndex(), bytes);
        return bytes;
    }

    private boolean isBodyTooLarge(Request request) {
        return request.getBody() != null && request.getBody().readableBytes() > MAX_BODY_BYTES;
    }

    private <T> T rejectTooLarge(Response response) {
        response.setResponseStatus(HttpResponseStatus.REQUEST_ENTITY_TOO_LARGE);
        WireGuardProviderErrorResponse error = new WireGuardProviderErrorResponse(
                "body_too_large", "adminconsole.developer.error.wireguardProviderInvalidProfile");
        return (T) error;
    }

    private int parseProfileId(Request request) {
        String value = request.getHeader("id");
        if (value == null || value.trim().isEmpty()) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest");
        }
        try {
            int id = Integer.parseInt(value.trim());
            if (id <= 0) {
                throw new NumberFormatException("non-positive");
            }
            return id;
        } catch (NumberFormatException e) {
            throw new BadRequestException("adminconsole.developer.error.invalidRequest", e);
        }
    }

    private void requireActive() {
        if (developerModeService == null || !developerModeService.isActive()) {
            throw new ForbiddenException("adminconsole.developer.error.inactive");
        }
    }
}
