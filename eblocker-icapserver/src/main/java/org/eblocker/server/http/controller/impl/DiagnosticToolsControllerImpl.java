package org.eblocker.server.http.controller.impl;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.inject.Inject;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.eblocker.server.common.diagnostics.DeviceAnalysisComparisonResponse;
import org.eblocker.server.common.diagnostics.DeviceAnalysisExceptionRequest;
import org.eblocker.server.common.diagnostics.DeviceAnalysisExceptionResponse;
import org.eblocker.server.common.diagnostics.DeviceAnalysisService;
import org.eblocker.server.common.diagnostics.DeviceAnalysisSummary;
import org.eblocker.server.common.diagnostics.DeviceAnalysisTimelineResponse;
import org.eblocker.server.common.diagnostics.DiagnosticActor;
import org.eblocker.server.common.diagnostics.DiagnosticAuditResponse;
import org.eblocker.server.common.diagnostics.DiagnosticEventQuery;
import org.eblocker.server.common.diagnostics.DiagnosticEventsResponse;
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
import org.eblocker.server.common.recorder.DeviceEventSanitizer;
import org.eblocker.server.common.recorder.DeviceEventStage;
import org.eblocker.server.http.controller.DiagnosticToolsController;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ForbiddenException;
import org.eblocker.server.http.web.exception.ServiceException;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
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
    private static final Set<String> TOOL_TEXT_PARAM_KEYS =
            Set.of("host", "name", "type", "profile", "mode");
    private static final String CONFIRM_PARAM = "confirm";
    private static final Set<String> EVENT_QUERY_KEYS = Set.of("afterSeq", "stage", "domain", "limit");
    private static final String DURATION_PARAM = "durationSeconds";
    private static final String SIZE_LIMIT_PARAM = "sizeLimit";

    private static final String ERROR_INVALID_EXCEPTION = "adminconsole.diagnostics.error.invalidException";
    private static final Set<String> TIMELINE_QUERY_KEYS = Set.of("proximityMs");
    private static final Set<String> COMPARISON_QUERY_KEYS = Set.of("split", "beforeSeconds");
    private static final Set<String> EXCEPTION_BODY_KEYS = Set.of("target", "eventSeq", "durationSeconds");

    private final DeveloperModeService modeService;
    private final DiagnosticToolRegistry registry;
    private final DiagnosticRunService runService;
    private final DeviceAnalysisService deviceAnalysisService;

    public DiagnosticToolsControllerImpl(DeveloperModeService modeService,
                                         DiagnosticToolRegistry registry,
                                         DiagnosticRunService runService) {
        this(modeService, registry, runService, null);
    }

    @Inject
    public DiagnosticToolsControllerImpl(DeveloperModeService modeService,
                                         DiagnosticToolRegistry registry,
                                         DiagnosticRunService runService,
                                         DeviceAnalysisService deviceAnalysisService) {
        this.modeService = modeService;
        this.registry = registry;
        this.runService = runService;
        this.deviceAnalysisService = deviceAnalysisService;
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
        rejectUnknownFields(body, Set.of("tool", "deviceId", "params", "origin"), ERROR_INVALID_REQUEST);
        String tool = requireText(body, "tool", DiagnosticRunService.ERROR_INVALID_TOOL);
        String deviceId = optionalText(body, "deviceId", DiagnosticRunService.ERROR_INVALID_DEVICE);
        Map<String, Object> params = readParams(body);
        DiagnosticRunOrigin origin = readOrigin(body);
        return startRunInternal(request, response, tool, deviceId, params, origin);
    }

    /**
     * Reserved P0 alias endpoint {@code POST /api/adminconsole/doctor/tools/tor-probe}
     * equivalent to {@code POST /runs {"tool":"TOR_PROBE"}}. The optional
     * {@code tool} field must be {@code TOR_PROBE} when present; all other
     * strict body rules, Developer Mode gating and 409 conflict handling match.
     */
    @Override
    public Object startTorProbeRun(Request request, Response response) {
        JsonNode body = readJsonObjectBody(request);
        rejectUnknownFields(body, Set.of("tool", "deviceId", "params", "origin"), ERROR_INVALID_REQUEST);
        String tool = optionalText(body, "tool", DiagnosticRunService.ERROR_INVALID_TOOL);
        if (tool != null && !DiagnosticToolRegistry.TOR_PROBE.equals(tool.trim())) {
            throw new BadRequestException(DiagnosticRunService.ERROR_INVALID_TOOL);
        }
        String deviceId = optionalText(body, "deviceId", DiagnosticRunService.ERROR_INVALID_DEVICE);
        Map<String, Object> params = readParams(body);
        DiagnosticRunOrigin origin = readOrigin(body);
        return startRunInternal(request, response, DiagnosticToolRegistry.TOR_PROBE, deviceId, params, origin);
    }

    private Object startRunInternal(Request request, Response response, String tool, String deviceId,
                                    Map<String, Object> params, DiagnosticRunOrigin origin) {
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
    public DiagnosticRun returnRun(Request request, Response response) {
        rejectOversizedBody(request);
        return runService.recordReturn(request.getHeader("id"), resolveActor(request));
    }

    @Override
    public DiagnosticMarkersResponse getMarkers(Request request, Response response) {
        return runService.listMarkers(request.getHeader("id"));
    }

    @Override
    public DiagnosticMarkersResponse addMarker(Request request, Response response) {
        JsonNode body = readJsonObjectBody(request);
        rejectUnknownFields(body, Set.of("at", "label"), ERROR_INVALID_REQUEST);
        String at = optionalText(body, "at", DiagnosticRunService.ERROR_INVALID_MARKER);
        String label = optionalText(body, "label", DiagnosticRunService.ERROR_INVALID_MARKER);
        return runService.addMarker(request.getHeader("id"),
                new DiagnosticMarkerRequest(at, label), resolveActor(request));
    }

    @Override
    public DiagnosticEventsResponse getEvents(Request request, Response response) {
        rejectDuplicateQueryKeys(request);
        Map<String, String> query = request != null ? request.getQueryStringMap() : null;
        long afterSeq = 0L;
        DeviceEventStage stage = null;
        String domain = null;
        int limit = DiagnosticEventQuery.DEFAULT_LIMIT;
        if (query != null) {
            for (String key : query.keySet()) {
                if (!EVENT_QUERY_KEYS.contains(key)) {
                    throw new BadRequestException(ERROR_INVALID_REQUEST);
                }
            }
            if (query.containsKey("afterSeq")) {
                String raw = query.get("afterSeq");
                if (raw == null || raw.trim().isEmpty() || !raw.trim().matches("[0-9]+")) {
                    throw new BadRequestException(ERROR_INVALID_REQUEST);
                }
                try {
                    afterSeq = Long.parseLong(raw.trim());
                } catch (NumberFormatException e) {
                    throw new BadRequestException(ERROR_INVALID_REQUEST, e);
                }
                if (afterSeq < 0) {
                    throw new BadRequestException(ERROR_INVALID_REQUEST);
                }
            }
            if (query.containsKey("stage")) {
                String raw = query.get("stage");
                if (raw == null || raw.trim().isEmpty()) {
                    throw new BadRequestException(ERROR_INVALID_REQUEST);
                }
                try {
                    stage = DeviceEventStage.valueOf(raw.trim());
                } catch (IllegalArgumentException e) {
                    throw new BadRequestException(ERROR_INVALID_REQUEST, e);
                }
            }
            if (query.containsKey("domain")) {
                String raw = query.get("domain");
                if (raw == null) {
                    throw new BadRequestException(ERROR_INVALID_REQUEST);
                }
                String trimmed = raw.trim();
                if (trimmed.isEmpty() || trimmed.length() > 253
                        || trimmed.indexOf('/') >= 0 || trimmed.indexOf('?') >= 0 || trimmed.indexOf('#') >= 0
                        || trimmed.indexOf('@') >= 0) {
                    throw new BadRequestException(ERROR_INVALID_REQUEST);
                }
                domain = DeviceEventSanitizer.normalizeDomain(trimmed);
                if (domain == null) {
                    throw new BadRequestException(ERROR_INVALID_REQUEST);
                }
            }
            if (query.containsKey("limit")) {
                String raw = query.get("limit");
                if (raw == null || raw.trim().isEmpty() || !raw.trim().matches("[0-9]+")) {
                    throw new BadRequestException(ERROR_INVALID_REQUEST);
                }
                try {
                    limit = Integer.parseInt(raw.trim());
                } catch (NumberFormatException e) {
                    throw new BadRequestException(ERROR_INVALID_REQUEST, e);
                }
                if (limit <= 0 || limit > DiagnosticEventQuery.MAX_LIMIT) {
                    throw new BadRequestException(ERROR_INVALID_REQUEST);
                }
            }
        }
        return runService.listEvents(request != null ? request.getHeader("id") : null,
                new DiagnosticEventQuery(afterSeq, stage, domain, limit));
    }

    private void rejectDuplicateQueryKeys(Request request) {
        if (request == null) {
            return;
        }
        String path = request.getPath();
        if (path == null) {
            return;
        }
        int queryStart = path.indexOf('?');
        if (queryStart < 0) {
            return;
        }
        String query = path.substring(queryStart + 1);
        int fragment = query.indexOf('#');
        if (fragment >= 0) {
            query = query.substring(0, fragment);
        }
        if (query.isEmpty()) {
            return;
        }
        Set<String> seen = new HashSet<>();
        for (String pair : query.split("&", -1)) {
            if (pair.isEmpty()) {
                continue;
            }
            int equals = pair.indexOf('=');
            String rawKey = equals >= 0 ? pair.substring(0, equals) : pair;
            String key;
            try {
                key = URLDecoder.decode(rawKey, StandardCharsets.UTF_8);
            } catch (IllegalArgumentException e) {
                throw new BadRequestException(ERROR_INVALID_REQUEST, e);
            }
            if (!seen.add(key)) {
                throw new BadRequestException(ERROR_INVALID_REQUEST);
            }
        }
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
            try (JsonParser parser = mapper.getFactory().createParser(bytes)) {
                parser.enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
                node = mapper.readTree(parser);
                if (parser.nextToken() != null) {
                    throw new BadRequestException(ERROR_INVALID_REQUEST);
                }
            }
        } catch (BadRequestException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new BadRequestException(ERROR_INVALID_REQUEST, e);
        }
        if (node == null || node.isMissingNode() || node.isNull() || !node.isObject()) {
            throw new BadRequestException(ERROR_INVALID_REQUEST);
        }
        return node;
    }

    private void rejectUnknownFields(JsonNode body, Set<String> allowed, String errorKey) {
        Iterator<String> names = body.fieldNames();
        while (names.hasNext()) {
            if (!allowed.contains(names.next())) {
                throw new BadRequestException(errorKey);
            }
        }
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
            if (DURATION_PARAM.equals(key) || SIZE_LIMIT_PARAM.equals(key)) {
                if (value.isIntegralNumber()) {
                    params.put(key, value.longValue());
                } else if (value.isTextual()) {
                    params.put(key, value.textValue());
                } else {
                    throw new BadRequestException(DiagnosticRunService.ERROR_INVALID_PARAMS);
                }
            } else if (CONFIRM_PARAM.equals(key)) {
                if (value.isBoolean()) {
                    params.put(key, value.booleanValue());
                } else {
                    throw new BadRequestException(DiagnosticRunService.ERROR_INVALID_PARAMS);
                }
            } else if (CONTEXT_PARAM_KEYS.contains(key) || TOOL_TEXT_PARAM_KEYS.contains(key)) {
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
        rejectUnknownFields(originNode, Set.of("view", "url"), DiagnosticRunService.ERROR_INVALID_ORIGIN);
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
        // The admin-console JWT carries no user or session claim, and device sessions
        // are not admin identities: record the app-context actor only.
        return DiagnosticActor.adminconsole();
    }

    @Override
    public DeviceAnalysisTimelineResponse getTimeline(Request request, Response response) {
        rejectDuplicateQueryKeys(request);
        rejectUnknownQueryKeys(request, TIMELINE_QUERY_KEYS);
        long proximityMs = DeviceAnalysisService.DEFAULT_PROXIMITY_MS;
        Map<String, String> query = request != null ? request.getQueryStringMap() : null;
        if (query != null && query.containsKey("proximityMs")) {
            proximityMs = parseDigitsLong(query.get("proximityMs"), DeviceAnalysisService.MIN_PROXIMITY_MS,
                    DeviceAnalysisService.MAX_PROXIMITY_MS);
        }
        return requireDeviceAnalysisService().getTimeline(request != null ? request.getHeader("id") : null,
                proximityMs);
    }

    @Override
    public DeviceAnalysisSummary getSummary(Request request, Response response) {
        rejectDuplicateQueryKeys(request);
        rejectUnknownQueryKeys(request, Set.of());
        return requireDeviceAnalysisService().getSummary(request != null ? request.getHeader("id") : null);
    }

    @Override
    public DeviceAnalysisComparisonResponse getComparison(Request request, Response response) {
        rejectDuplicateQueryKeys(request);
        rejectUnknownQueryKeys(request, COMPARISON_QUERY_KEYS);
        String split = "auto";
        int beforeSeconds = DeviceAnalysisService.DEFAULT_BEFORE_SECONDS;
        Map<String, String> query = request != null ? request.getQueryStringMap() : null;
        if (query != null && query.containsKey("split")) {
            String raw = query.get("split");
            if (raw == null || !(raw.equals("auto") || raw.equals("exception") || raw.equals("marker"))) {
                throw new BadRequestException(ERROR_INVALID_REQUEST);
            }
            split = raw;
        }
        if (query != null && query.containsKey("beforeSeconds")) {
            long parsed = parseDigitsLong(query.get("beforeSeconds"),
                    DeviceAnalysisService.MIN_BEFORE_SECONDS, DeviceAnalysisService.MAX_BEFORE_SECONDS);
            beforeSeconds = (int) parsed;
        }
        return requireDeviceAnalysisService().getComparison(
                request != null ? request.getHeader("id") : null, split, beforeSeconds);
    }

    @Override
    public DeviceAnalysisExceptionResponse getException(Request request, Response response) {
        rejectDuplicateQueryKeys(request);
        rejectUnknownQueryKeys(request, Set.of());
        return requireDeviceAnalysisService().getException(request != null ? request.getHeader("id") : null);
    }

    @Override
    public DeviceAnalysisExceptionResponse createException(Request request, Response response) {
        JsonNode body = readJsonObjectBody(request);
        rejectUnknownFields(body, EXCEPTION_BODY_KEYS, ERROR_INVALID_REQUEST);
        String target = requireText(body, "target", ERROR_INVALID_EXCEPTION);
        long eventSeq = requireIntegralLong(body, "eventSeq", ERROR_INVALID_EXCEPTION);
        long durationSeconds = DeviceAnalysisService.DEFAULT_EXCEPTION_DURATION_SECONDS;
        if (body.has("durationSeconds")) {
            JsonNode node = body.get("durationSeconds");
            if (node == null || node.isNull()) {
                throw new BadRequestException(ERROR_INVALID_EXCEPTION);
            }
            durationSeconds = parseIntegralLongNode(node, ERROR_INVALID_EXCEPTION);
            if (durationSeconds <= 0) {
                throw new BadRequestException(ERROR_INVALID_EXCEPTION);
            }
        }
        return requireDeviceAnalysisService().createException(
                request != null ? request.getHeader("id") : null,
                new DeviceAnalysisExceptionRequest(target, eventSeq, durationSeconds),
                resolveActor(request));
    }

    @Override
    public DeviceAnalysisExceptionResponse deleteException(Request request, Response response) {
        rejectOversizedBody(request);
        String id = request != null ? request.getHeader("id") : null;
        String exceptionId = request != null ? request.getHeader("exceptionId") : null;
        return requireDeviceAnalysisService().endException(id, exceptionId, resolveActor(request));
    }

    @Override
    public DeviceAnalysisExceptionResponse deleteExceptionByExceptionId(Request request, Response response) {
        rejectOversizedBody(request);
        String exceptionId = request != null ? request.getHeader("exceptionId") : null;
        return requireDeviceAnalysisService().endExceptionByExceptionId(exceptionId, resolveActor(request));
    }

    @Override
    public DiagnosticMarkersResponse renameMarker(Request request, Response response) {
        JsonNode body = readJsonObjectBody(request);
        rejectUnknownFields(body, Set.of("label"), ERROR_INVALID_REQUEST);
        String label = optionalText(body, "label", DiagnosticRunService.ERROR_INVALID_MARKER);
        return runService.renameMarker(request != null ? request.getHeader("id") : null,
                request != null ? request.getHeader("markerId") : null, label, resolveActor(request));
    }

    @Override
    public DiagnosticMarkersResponse removeMarker(Request request, Response response) {
        rejectOversizedBody(request);
        return runService.removeMarker(request != null ? request.getHeader("id") : null,
                request != null ? request.getHeader("markerId") : null, resolveActor(request));
    }

    @Override
    public DiagnosticMarkersResponse setReferenceMarker(Request request, Response response) {
        rejectOversizedBody(request);
        return runService.setReferenceMarker(request != null ? request.getHeader("id") : null,
                request != null ? request.getHeader("markerId") : null, resolveActor(request));
    }

    @Override
    public ByteBuf downloadRun(Request request, Response response) {
        rejectDuplicateQueryKeys(request);
        rejectUnknownQueryKeys(request, Set.of());
        DeviceAnalysisService.ExportPayload payload = requireDeviceAnalysisService()
                .export(request != null ? request.getHeader("id") : null);
        response.addHeader("Content-Type", "application/json; charset=utf-8");
        response.addHeader("Content-Disposition", "attachment; filename=\"" + payload.getFilename() + "\"");
        response.addHeader("Cache-Control", "no-store");
        response.addHeader("X-Content-Type-Options", "nosniff");
        response.addHeader("X-Export-Truncated", Boolean.toString(payload.isTruncated()));
        return Unpooled.wrappedBuffer(payload.getBody());
    }

    @Override
    public void deleteRun(Request request, Response response) {
        rejectOversizedBody(request);
        runService.deleteRun(request != null ? request.getHeader("id") : null, resolveActor(request));
        response.setResponseNoContent();
    }

    private DeviceAnalysisService requireDeviceAnalysisService() {
        if (deviceAnalysisService == null) {
            throw new ServiceException(HttpResponseStatus.NOT_FOUND, DiagnosticRunService.ERROR_NOT_FOUND);
        }
        return deviceAnalysisService;
    }

    private void rejectUnknownQueryKeys(Request request, Set<String> allowed) {
        if (request == null) {
            return;
        }
        Map<String, String> query = request.getQueryStringMap();
        if (query == null) {
            return;
        }
        for (String key : query.keySet()) {
            if (!allowed.contains(key)) {
                throw new BadRequestException(ERROR_INVALID_REQUEST);
            }
        }
    }

    private long parseDigitsLong(String raw, long min, long max) {
        if (raw == null || raw.trim().isEmpty() || !raw.trim().matches("[0-9]{1,9}")) {
            throw new BadRequestException(ERROR_INVALID_REQUEST);
        }
        long value;
        try {
            value = Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            throw new BadRequestException(ERROR_INVALID_REQUEST, e);
        }
        if (value < min || value > max) {
            throw new BadRequestException(ERROR_INVALID_REQUEST);
        }
        return value;
    }

    private long requireIntegralLong(JsonNode body, String field, String errorKey) {
        if (!body.has(field)) {
            throw new BadRequestException(errorKey);
        }
        JsonNode node = body.get(field);
        if (node == null || node.isNull()) {
            throw new BadRequestException(errorKey);
        }
        return parseIntegralLongNode(node, errorKey);
    }

    private long parseIntegralLongNode(JsonNode node, String errorKey) {
        if (node.isIntegralNumber()) {
            return node.longValue();
        }
        throw new BadRequestException(errorKey);
    }
}
