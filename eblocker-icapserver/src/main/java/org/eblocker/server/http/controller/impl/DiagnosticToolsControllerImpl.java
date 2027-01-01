package org.eblocker.server.http.controller.impl;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.eblocker.server.common.diagnostics.DiagnosticActor;
import org.eblocker.server.common.diagnostics.DiagnosticAuditResponse;
import org.eblocker.server.common.diagnostics.DiagnosticMarkerRequest;
import org.eblocker.server.common.diagnostics.DiagnosticMarkersResponse;
import org.eblocker.server.common.diagnostics.DiagnosticRun;
import org.eblocker.server.common.diagnostics.DiagnosticRunConflictException;
import org.eblocker.server.common.diagnostics.DiagnosticRunConflictResponse;
import org.eblocker.server.common.diagnostics.DiagnosticRunOrigin;
import org.eblocker.server.common.diagnostics.DiagnosticRunRequest;
import org.eblocker.server.common.diagnostics.DiagnosticRunService;
import org.eblocker.server.common.diagnostics.DiagnosticRunsResponse;
import org.eblocker.server.common.diagnostics.DiagnosticToolDescriptor;
import org.eblocker.server.common.diagnostics.DiagnosticToolGating;
import org.eblocker.server.common.diagnostics.DiagnosticToolRegistry;
import org.eblocker.server.common.session.Session;
import org.eblocker.server.common.session.SessionStore;
import org.eblocker.server.common.transaction.TransactionIdentifier;
import org.eblocker.server.http.controller.DiagnosticToolsController;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ForbiddenException;
import org.eblocker.server.http.web.exception.ServiceException;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class DiagnosticToolsControllerImpl implements DiagnosticToolsController {

    public static final String ERROR_INVALID_REQUEST = "adminconsole.diagnostics.error.invalidRequest";
    public static final String ERROR_BODY_TOO_LARGE = "adminconsole.diagnostics.error.bodyTooLarge";

    private static final int MAX_BODY_BYTES = 64 * 1024;
    private static final int MAX_RUNS_LIMIT = 100;
    private static final int MAX_AUDIT_LIMIT = 500;
    private static final String ERROR_INACTIVE = "adminconsole.developer.error.inactive";
    private static final Set<String> CONTEXT_PARAM_KEYS =
            Set.of("preset", "from", "to", "compare", "unit", "markerAt", "markerLabel");
    private static final String DURATION_PARAM = "durationSeconds";

    private final DeveloperModeService modeService;
    private final DiagnosticToolRegistry registry;
    private final DiagnosticRunService runService;
    private final SessionStore sessionStore;

    @Inject
    public DiagnosticToolsControllerImpl(DeveloperModeService modeService,
                                         DiagnosticToolRegistry registry,
                                         DiagnosticRunService runService,
                                         SessionStore sessionStore) {
        this.modeService = modeService;
        this.registry = registry;
        this.runService = runService;
        this.sessionStore = sessionStore;
    }

    @Override
    public List<DiagnosticToolDescriptor> getTools(Request request, Response response) {
        return registry.getDescriptors();
    }

    @Override
    public DiagnosticRunsResponse getRuns(Request request, Response response) {
        Map<String, String> query = request.getQueryStringMap();
        boolean activeOnly = false;
        int limit = 0;
        if (query != null) {
            String active = query.get("active");
            if (active != null && !active.trim().isEmpty()) {
                String normalized = active.trim();
                if ("true".equalsIgnoreCase(normalized)) {
                    activeOnly = true;
                } else if (!"false".equalsIgnoreCase(normalized)) {
                    throw new BadRequestException(ERROR_INVALID_REQUEST);
                }
            }
            String rawLimit = query.get("limit");
            if (rawLimit != null && !rawLimit.trim().isEmpty()) {
                try {
                    limit = Integer.parseInt(rawLimit.trim());
                } catch (NumberFormatException e) {
                    throw new BadRequestException(ERROR_INVALID_REQUEST, e);
                }
                if (limit <= 0 || limit > MAX_RUNS_LIMIT) {
                    throw new BadRequestException(ERROR_INVALID_REQUEST);
                }
            }
        }
        return runService.listRuns(activeOnly, limit);
    }

    @Override
    public Object startRun(Request request, Response response) {
        JsonNode body = readJsonObjectBody(request);
        String tool = requireText(body, "tool", DiagnosticRunService.ERROR_INVALID_TOOL);
        String deviceId = optionalText(body, "deviceId", DiagnosticRunService.ERROR_INVALID_DEVICE);
        Map<String, Object> params = readParams(body);
        DiagnosticRunOrigin origin = readOrigin(body);

        DiagnosticToolDescriptor descriptor = registry.find(tool).orElse(null);
        if (descriptor != null
                && descriptor.getGating() == DiagnosticToolGating.DEVELOPER_MODE
                && !isDeveloperModeActive()) {
            throw new ForbiddenException(ERROR_INACTIVE);
        }

        DiagnosticRunRequest runRequest = new DiagnosticRunRequest(tool, deviceId, params, origin);
        try {
            return runService.startRun(runRequest, resolveActor(request));
        } catch (DiagnosticRunConflictException e) {
            response.setResponseStatus(HttpResponseStatus.CONFLICT);
            return new DiagnosticRunConflictResponse(e.getMessage(), e.getActiveRunId(), e.getReason());
        }
    }

    @Override
    public DiagnosticRun getRun(Request request, Response response) {
        return runService.getRun(request.getHeader("id"));
    }

    @Override
    public DiagnosticRun endRun(Request request, Response response) {
        rejectOversizedBody(request);
        return runService.endRun(request.getHeader("id"), resolveActor(request));
    }

    @Override
    public DiagnosticRun cancelRun(Request request, Response response) {
        rejectOversizedBody(request);
        return runService.cancelRun(request.getHeader("id"), resolveActor(request));
    }

    @Override
    public DiagnosticMarkersResponse getMarkers(Request request, Response response) {
        return runService.listMarkers(request.getHeader("id"));
    }

    @Override
    public DiagnosticMarkersResponse addMarker(Request request, Response response) {
        JsonNode body = readJsonObjectBody(request);
        String at = optionalText(body, "at", DiagnosticRunService.ERROR_INVALID_MARKER);
        String label = optionalText(body, "label", DiagnosticRunService.ERROR_INVALID_MARKER);
        return runService.addMarker(request.getHeader("id"),
                new DiagnosticMarkerRequest(at, label), resolveActor(request));
    }

    @Override
    public DiagnosticAuditResponse getAudit(Request request, Response response) {
        requireActive();
        Map<String, String> query = request.getQueryStringMap();
        int limit = 0;
        if (query != null && query.get("limit") != null && !query.get("limit").trim().isEmpty()) {
            try {
                limit = Integer.parseInt(query.get("limit").trim());
            } catch (NumberFormatException e) {
                throw new BadRequestException(ERROR_INVALID_REQUEST, e);
            }
            if (limit <= 0 || limit > MAX_AUDIT_LIMIT) {
                throw new BadRequestException(ERROR_INVALID_REQUEST);
            }
        }
        return runService.listAudit(limit);
    }

    private boolean isDeveloperModeActive() {
        return modeService != null && modeService.isActive();
    }

    private void requireActive() {
        if (!isDeveloperModeActive()) {
            throw new ForbiddenException(ERROR_INACTIVE);
        }
    }

    private JsonNode readJsonObjectBody(Request request) {
        if (request == null) {
            throw new BadRequestException(ERROR_INVALID_REQUEST);
        }
        rejectOversizedBody(request);
        byte[] bytes = bodyBytes(request);
        if (bytes.length == 0) {
            throw new BadRequestException(ERROR_INVALID_REQUEST);
        }
        JsonNode node;
        try {
            ObjectMapper mapper = request.getSerializer() != null
                    ? request.getSerializer().getMapper()
                    : new ObjectMapper();
            node = mapper.reader()
                    .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readTree(bytes);
        } catch (IOException | RuntimeException e) {
            throw new BadRequestException(ERROR_INVALID_REQUEST, e);
        }
        if (node == null || node.isMissingNode() || node.isNull() || !node.isObject()) {
            throw new BadRequestException(ERROR_INVALID_REQUEST);
        }
        return node;
    }

    private String requireText(JsonNode body, String field, String errorKey) {
        if (!body.has(field)) {
            throw new BadRequestException(errorKey);
        }
        JsonNode node = body.get(field);
        if (node == null || node.isNull() || !node.isTextual()) {
            throw new BadRequestException(errorKey);
        }
        String value = node.textValue();
        if (value == null || value.trim().isEmpty()) {
            throw new BadRequestException(errorKey);
        }
        return value.trim();
    }

    private String optionalText(JsonNode body, String field, String errorKey) {
        if (!body.has(field)) {
            return null;
        }
        JsonNode node = body.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isTextual()) {
            throw new BadRequestException(errorKey);
        }
        return node.textValue();
    }

    private Map<String, Object> readParams(JsonNode body) {
        if (!body.has("params")) {
            return null;
        }
        JsonNode paramsNode = body.get("params");
        if (paramsNode == null || paramsNode.isNull()) {
            return null;
        }
        if (!paramsNode.isObject()) {
            throw new BadRequestException(DiagnosticRunService.ERROR_INVALID_PARAMS);
        }
        Map<String, Object> params = new HashMap<>();
        java.util.Iterator<Map.Entry<String, JsonNode>> fields = paramsNode.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            String key = entry.getKey();
            JsonNode value = entry.getValue();
            if (value == null || value.isNull()) {
                continue;
            }
            if (DURATION_PARAM.equals(key)) {
                if (value.isIntegralNumber()) {
                    params.put(key, value.longValue());
                } else if (value.isTextual()) {
                    params.put(key, value.textValue());
                } else {
                    throw new BadRequestException(DiagnosticRunService.ERROR_INVALID_PARAMS);
                }
            } else if (CONTEXT_PARAM_KEYS.contains(key)) {
                if (!value.isTextual()) {
                    throw new BadRequestException(DiagnosticRunService.ERROR_INVALID_PARAMS);
                }
                params.put(key, value.textValue());
            } else {
                throw new BadRequestException(DiagnosticRunService.ERROR_INVALID_PARAMS);
            }
        }
        return params;
    }

    private DiagnosticRunOrigin readOrigin(JsonNode body) {
        if (!body.has("origin")) {
            return null;
        }
        JsonNode originNode = body.get("origin");
        if (originNode == null || originNode.isNull()) {
            return null;
        }
        if (!originNode.isObject()) {
            throw new BadRequestException(DiagnosticRunService.ERROR_INVALID_ORIGIN);
        }
        String view = requireText(originNode, "view", DiagnosticRunService.ERROR_INVALID_ORIGIN);
        String url = optionalText(originNode, "url", DiagnosticRunService.ERROR_INVALID_ORIGIN);
        return new DiagnosticRunOrigin(view, url);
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
        return request != null && request.getBody() != null
                && request.getBody().readableBytes() > MAX_BODY_BYTES;
    }

    private void rejectOversizedBody(Request request) {
        if (isBodyTooLarge(request)) {
            throw new ServiceException(HttpResponseStatus.REQUEST_ENTITY_TOO_LARGE, ERROR_BODY_TOO_LARGE);
        }
    }

    private DiagnosticActor resolveActor(Request request) {
        try {
            Object attachment = request.getAttachment("transactionIdentifier");
            if (attachment instanceof TransactionIdentifier && sessionStore != null) {
                Session session = sessionStore.getSession((TransactionIdentifier) attachment);
                if (session != null) {
                    String user = session.getUserId() != null ? "user:" + session.getUserId() : "admin";
                    return new DiagnosticActor(user, session.getShortId());
                }
            }
        } catch (RuntimeException ignored) {
            // Synthetic admin requests (or unknown devices) fall back to the app context actor.
        }
        return DiagnosticActor.adminconsole();
    }
}
