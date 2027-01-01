package org.eblocker.server.common.recorder;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.common.data.IpAddress;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Trust-boundary validator for the local Unix-socket event sink. Never trusts
 * the Go sender to sanitize: rejects unknown/content-like fields, URL paths,
 * queries, credentials, oversized payloads, wrong types, invalid stages,
 * decisions or transports, and unsupported sources. Error messages only name
 * a rejection category and never include payload values.
 */
public final class DeviceEventSinkValidator {

    public static final int MAX_MESSAGE_BYTES = 65536;
    public static final int MAX_EVENTS_PER_MESSAGE = 32;
    public static final int MAX_DROPPED_REPORT = 100000;
    public static final long CLOCK_SKEW_SECONDS = 300L;

    private static final Pattern TOKEN_PATTERN = Pattern.compile("[A-Za-z0-9._:-]{1,128}");
    private static final Pattern HOST_LABEL_PATTERN = Pattern.compile("[a-z0-9_-]{1,63}");

    private static final Set<String> ROOT_FIELDS = Set.of(
            "v", "source", "type", "deviceId", "clientIp", "dropped", "events");
    private static final Set<String> EVENT_FIELDS = Set.of(
            "ts", "stage", "domain", "port", "transport", "latencyMs", "decision");
    private static final Set<String> TLS_DECISIONS = Set.of("ok", "failed", "timeout", "blocked");
    private static final Set<String> QUIC_DECISIONS = Set.of("allowed", "blocked", "fallback", "error", "unsupported");

    private final ObjectMapper objectMapper;

    public DeviceEventSinkValidator(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public static final class InvalidSinkMessageException extends RuntimeException {
        public InvalidSinkMessageException(String category) {
            super(category);
        }
    }

    public DeviceEventSinkMessage parse(byte[] payload, Instant now) {
        if (payload == null || payload.length == 0) {
            throw new InvalidSinkMessageException("empty");
        }
        if (payload.length > MAX_MESSAGE_BYTES) {
            throw new InvalidSinkMessageException("too_large");
        }
        Instant reference = now != null ? now : Instant.now();
        String text = decodeUtf8(payload);
        JsonNode root = parseStrictJson(text);
        if (root == null || !root.isObject()) {
            throw new InvalidSinkMessageException("not_object");
        }
        Iterator<String> fieldNames = root.fieldNames();
        while (fieldNames.hasNext()) {
            if (!ROOT_FIELDS.contains(fieldNames.next())) {
                throw new InvalidSinkMessageException("unknown_field");
            }
        }
        JsonNode version = root.get("v");
        if (version == null || !version.isIntegralNumber() || !version.canConvertToInt() || version.intValue() != 1) {
            throw new InvalidSinkMessageException("bad_version");
        }
        String source = requiredText(root, "source");
        if (!DeviceEventInstrumentationRegistry.isKnownSource(source)) {
            throw new InvalidSinkMessageException("unknown_source");
        }
        JsonNode type = root.get("type");
        if (type != null && !type.isNull()) {
            if (!type.isTextual() || !"heartbeat".equals(type.textValue())) {
                throw new InvalidSinkMessageException("unknown_type");
            }
            if (root.has("deviceId") || root.has("clientIp") || root.has("dropped") || root.has("events")) {
                throw new InvalidSinkMessageException("heartbeat_extra_fields");
            }
            return new DeviceEventSinkMessage(source, true, null, null, 0, List.of());
        }

        String deviceId = null;
        IpAddress clientIp = null;
        if (DeviceEventInstrumentationRegistry.SOURCE_TLS_FORWARDER.equals(source)) {
            if (root.has("clientIp")) {
                throw new InvalidSinkMessageException("unexpected_attribution");
            }
            deviceId = requiredText(root, "deviceId");
            if (!TOKEN_PATTERN.matcher(deviceId).matches()) {
                throw new InvalidSinkMessageException("invalid_device_id");
            }
        } else {
            if (root.has("deviceId")) {
                throw new InvalidSinkMessageException("unexpected_attribution");
            }
            String rawIp = requiredText(root, "clientIp");
            clientIp = parseIpLiteral(rawIp);
        }

        int dropped = 0;
        JsonNode droppedNode = root.get("dropped");
        if (droppedNode != null && !droppedNode.isNull()) {
            if (!droppedNode.isIntegralNumber() || !droppedNode.canConvertToInt()) {
                throw new InvalidSinkMessageException("invalid_dropped");
            }
            dropped = droppedNode.intValue();
            if (dropped < 0 || dropped > MAX_DROPPED_REPORT) {
                throw new InvalidSinkMessageException("invalid_dropped");
            }
        }

        JsonNode eventsNode = root.get("events");
        if (eventsNode == null || !eventsNode.isArray()
                || eventsNode.size() < 1 || eventsNode.size() > MAX_EVENTS_PER_MESSAGE) {
            throw new InvalidSinkMessageException("invalid_events");
        }
        List<DeviceEventSinkMessage.Event> events = new ArrayList<>(eventsNode.size());
        for (JsonNode eventNode : eventsNode) {
            events.add(parseEvent(eventNode, source, reference));
        }
        return new DeviceEventSinkMessage(source, false, deviceId, clientIp, dropped, events);
    }

    private DeviceEventSinkMessage.Event parseEvent(JsonNode node, String source, Instant now) {
        if (node == null || !node.isObject()) {
            throw new InvalidSinkMessageException("event_not_object");
        }
        Iterator<String> names = node.fieldNames();
        while (names.hasNext()) {
            if (!EVENT_FIELDS.contains(names.next())) {
                throw new InvalidSinkMessageException("event_unknown_field");
            }
        }
        String stageText = requiredText(node, "stage");
        DeviceEventStage stage;
        try {
            stage = DeviceEventStage.valueOf(stageText);
        } catch (IllegalArgumentException e) {
            throw new InvalidSinkMessageException("invalid_stage");
        }
        if (stage != DeviceEventStage.TLS_HANDSHAKE && stage != DeviceEventStage.QUIC) {
            throw new InvalidSinkMessageException("invalid_stage");
        }
        if (DeviceEventInstrumentationRegistry.SOURCE_TLS_FORWARDER.equals(source)
                && stage != DeviceEventStage.TLS_HANDSHAKE) {
            throw new InvalidSinkMessageException("stage_source_mismatch");
        }

        String tsText = requiredText(node, "ts");
        Instant ts;
        try {
            ts = Instant.parse(tsText);
        } catch (RuntimeException e) {
            throw new InvalidSinkMessageException("invalid_ts");
        }
        if (ts.isBefore(now.minusSeconds(CLOCK_SKEW_SECONDS))
                || ts.isAfter(now.plusSeconds(CLOCK_SKEW_SECONDS))) {
            throw new InvalidSinkMessageException("stale_ts");
        }

        String domain = null;
        JsonNode domainNode = node.get("domain");
        if (domainNode != null && !domainNode.isNull()) {
            if (!domainNode.isTextual()) {
                throw new InvalidSinkMessageException("invalid_domain");
            }
            domain = validateHostOnly(domainNode.textValue());
        }

        int port = requiredInt(node, "port");
        if (port < 1 || port > 65535) {
            throw new InvalidSinkMessageException("invalid_port");
        }

        String transport = requiredText(node, "transport");
        if (stage == DeviceEventStage.TLS_HANDSHAKE) {
            if (!"tcp".equals(transport) && !"quic".equals(transport)) {
                throw new InvalidSinkMessageException("invalid_transport");
            }
            if (DeviceEventInstrumentationRegistry.SOURCE_TLS_FORWARDER.equals(source)
                    && !"tcp".equals(transport)) {
                throw new InvalidSinkMessageException("invalid_transport");
            }
        } else {
            if (!"quic".equals(transport) && !"udp".equals(transport)) {
                throw new InvalidSinkMessageException("invalid_transport");
            }
            if (DeviceEventInstrumentationRegistry.SOURCE_QUIC_PROXY.equals(source)
                    && !"quic".equals(transport)) {
                throw new InvalidSinkMessageException("invalid_transport");
            }
        }

        Long latencyMs = null;
        JsonNode latencyNode = node.get("latencyMs");
        if (latencyNode != null && !latencyNode.isNull()) {
            if (!latencyNode.isIntegralNumber() || !latencyNode.canConvertToLong()) {
                throw new InvalidSinkMessageException("invalid_latency");
            }
            latencyMs = latencyNode.longValue();
            if (latencyMs < 0 || latencyMs > 86_400_000L) {
                throw new InvalidSinkMessageException("invalid_latency");
            }
        }

        String decision = requiredText(node, "decision");
        Set<String> allowed = stage == DeviceEventStage.TLS_HANDSHAKE ? TLS_DECISIONS : QUIC_DECISIONS;
        if (!allowed.contains(decision)) {
            throw new InvalidSinkMessageException("invalid_decision");
        }
        return new DeviceEventSinkMessage.Event(ts, stage, domain, port, transport, latencyMs, decision);
    }

    static String validateHostOnly(String raw) {
        if (raw == null || raw.isEmpty() || raw.length() > 253) {
            throw new InvalidSinkMessageException("invalid_domain");
        }
        String lower = raw.toLowerCase(Locale.ROOT);
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '.' || c == '-' || c == '_';
            if (!ok) {
                throw new InvalidSinkMessageException("invalid_domain");
            }
        }
        String[] labels = lower.split("\\.", -1);
        if (labels.length == 0) {
            throw new InvalidSinkMessageException("invalid_domain");
        }
        for (String label : labels) {
            if (!HOST_LABEL_PATTERN.matcher(label).matches()) {
                throw new InvalidSinkMessageException("invalid_domain");
            }
        }
        String normalized = DeviceEventSanitizer.normalizeDomain(lower);
        if (normalized == null || !normalized.equals(lower)) {
            throw new InvalidSinkMessageException("invalid_domain");
        }
        return normalized;
    }

    private static IpAddress parseIpLiteral(String raw) {
        if (raw == null || raw.isEmpty() || raw.length() > 64) {
            throw new InvalidSinkMessageException("invalid_client_ip");
        }
        boolean ipv4 = raw.indexOf('.') >= 0;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            boolean ok;
            if (ipv4) {
                ok = (c >= '0' && c <= '9') || c == '.';
            } else {
                ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F') || c == ':';
            }
            if (!ok) {
                throw new InvalidSinkMessageException("invalid_client_ip");
            }
        }
        try {
            return IpAddress.parse(raw);
        } catch (RuntimeException e) {
            throw new InvalidSinkMessageException("invalid_client_ip");
        }
    }

    private String decodeUtf8(byte[] payload) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(payload))
                    .toString();
        } catch (CharacterCodingException e) {
            throw new InvalidSinkMessageException("invalid_utf8");
        }
    }

    private JsonNode parseStrictJson(String text) {
        try (JsonParser parser = objectMapper.getFactory().createParser(text)) {
            parser.enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
            JsonNode root = objectMapper.readTree(parser);
            if (parser.nextToken() != null) {
                throw new InvalidSinkMessageException("trailing_tokens");
            }
            return root;
        } catch (InvalidSinkMessageException e) {
            throw e;
        } catch (Exception e) {
            throw new InvalidSinkMessageException("invalid_json");
        }
    }

    private static String requiredText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.textValue().isEmpty()) {
            throw new InvalidSinkMessageException("missing_" + field);
        }
        return value.textValue();
    }

    private static int requiredInt(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()) {
            throw new InvalidSinkMessageException("invalid_" + field);
        }
        return value.intValue();
    }
}
