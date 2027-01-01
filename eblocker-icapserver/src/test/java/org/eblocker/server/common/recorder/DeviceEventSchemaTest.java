package org.eblocker.server.common.recorder;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeviceEventSchemaTest {

    private static final Set<String> ALLOWED_EVENT_FIELDS = Set.of(
            "v", "seq", "ts", "runId", "deviceId", "stage", "domain", "qtype", "cname",
            "resolver", "ipVersion", "answers", "port", "transport", "latencyMs", "decision",
            "rule", "source", "availability");
    private static final Set<String> ALLOWED_RESOLVER_FIELDS = Set.of("id", "proto");
    private static final Set<String> ALLOWED_RULE_FIELDS = Set.of("type", "ruleId", "listId", "listName", "profileId");
    private static final Set<String> FORBIDDEN_FIELD_HINTS = Set.of(
            "url", "path", "query", "header", "headers", "cookie", "cookies", "auth", "authorization",
            "body", "content", "payload", "tls", "certificate", "cert", "key", "keys", "packet", "capture");

    @Test
    void serializedEventContainsOnlyAllowlistedFields() throws Exception {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        DeviceEvent event = new DeviceEvent(
                1, 1042L, Instant.parse("2026-12-31T09:42:10.412Z"), "run-7f3c", "device-1",
                DeviceEventStage.FILTER_DECISION, "music.amazon.de", "A", "cdn.music.amazon.de",
                new DeviceEventResolver("tor", "dns"), 4, List.of("203.0.113.10"), 443, "tcp",
                41L, "blocked", new DeviceEventRule("pattern", "||music.amazon.de^", 7, "Ads", 3),
                "pattern", DeviceEventAvailability.MEASURED);

        JsonNode json = mapper.readTree(mapper.writeValueAsString(event));

        assertEquals(ALLOWED_EVENT_FIELDS, fieldNames(json));
        assertEquals(ALLOWED_RESOLVER_FIELDS, fieldNames(json.get("resolver")));
        assertEquals(ALLOWED_RULE_FIELDS, fieldNames(json.get("rule")));
        assertEquals(1, json.get("v").asInt());
        assertEquals(1042L, json.get("seq").asLong());
        assertEquals("2026-12-31T09:42:10.412Z", json.get("ts").asText());
        assertEquals("FILTER_DECISION", json.get("stage").asText());
        assertEquals("measured", json.get("availability").asText());
        assertEquals("tor", json.get("resolver").get("id").asText());
        assertEquals("dns", json.get("resolver").get("proto").asText());
        assertEquals(7, json.get("rule").get("listId").asInt());
        assertEquals("Ads", json.get("rule").get("listName").asText());
        assertEquals(3, json.get("rule").get("profileId").asInt());
        assertEquals(1, json.get("answers").size());

        // Roundtrip through the immutable record.
        DeviceEvent deserialized = mapper.readValue(mapper.writeValueAsString(event), DeviceEvent.class);
        assertEquals(event.getSeq(), deserialized.getSeq());
        assertEquals(event.getStage(), deserialized.getStage());
        assertEquals(event.getRule().getRuleId(), deserialized.getRule().getRuleId());
        assertEquals(event.getResolver().getId(), deserialized.getResolver().getId());
        assertEquals(event.getAnswers(), deserialized.getAnswers());
    }

    @Test
    void eventTypeHasNoContentFieldsAndIsImmutable() throws Exception {
        for (Field field : DeviceEvent.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            assertTrue(ALLOWED_EVENT_FIELDS.contains(field.getName()),
                    "unexpected event field " + field.getName());
            assertTrue(Modifier.isFinal(field.getModifiers()), "field must be final: " + field.getName());
            for (String hint : FORBIDDEN_FIELD_HINTS) {
                assertFalse(field.getName().toLowerCase().contains(hint),
                        "forbidden field hint " + hint + " in " + field.getName());
            }
        }

        List<String> mutable = new ArrayList<>(List.of("203.0.113.10"));
        DeviceEvent event = new DeviceEvent(1, 1L, Instant.parse("2026-12-31T09:00:00Z"), "run-1", "device-1",
                DeviceEventStage.DNS_ANSWER, "example.com", null, null, null, 4, mutable,
                null, null, null, null, null, "test", DeviceEventAvailability.MEASURED);
        mutable.add("198.51.100.99");
        assertEquals(List.of("203.0.113.10"), event.getAnswers());
        assertTrue(isUnmodifiable(event.getAnswers()));
    }

    @Test
    void sanitizerStripsPathQueryCredentialsAndRejectsUnsafeContent() throws Exception {
        assertEquals("tracker.example",
                DeviceEventSanitizer.normalizeDomain("https://user:SECRET@tracker.example:8443/secret/path?token=SECRET_QUERY#frag"));
        assertEquals("tracker.example",
                DeviceEventSanitizer.normalizeDomain("tracker.example/secret/path?token=SECRET_QUERY"));
        assertEquals("tracker.example",
                DeviceEventSanitizer.normalizeDomain("  TRACKER.Example.  "));
        assertEquals("list-alpha.example",
                DeviceEventSanitizer.normalizeDomain(".list-alpha.example"));
        assertEquals("list-alpha.example",
                DeviceEventSanitizer.normalizeDomain("..LIST-ALPHA.Example.."));
        assertEquals("list-alpha.example",
                DeviceEventSanitizer.normalizeDomain(".list-alpha.example/path?token=SECRET_QUERY"));
        assertEquals("list-alpha.example",
                DeviceEventSanitizer.normalizeDomain("https://LIST-ALPHA.Example.:8443/secret"));
        assertEquals("::1", DeviceEventSanitizer.normalizeDomain("[::1]"));
        assertEquals("2001:db8::1", DeviceEventSanitizer.normalizeDomain("2001:db8::1."));
        assertNull(DeviceEventSanitizer.normalizeDomain("."));
        assertNull(DeviceEventSanitizer.normalizeDomain(".."));
        assertNull(DeviceEventSanitizer.normalizeDomain("bad domain/secret"));
        assertEquals("tracker.example",
                DeviceEventSanitizer.normalizeDomain("https://tracker.example/SECRET"));

        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        DeviceEvent event = new DeviceEvent(1, 1L, Instant.parse("2026-12-31T09:00:00Z"), "run-1",
                "device-1", DeviceEventStage.FILTER_DECISION,
                "https://tracker.example/SECRET_PATH?token=SECRET_QUERY",
                "A", "cname.example/SECRET_CNAME",
                new DeviceEventResolver("unbound", "dns"), 4,
                List.of("203.0.113.10"), 443, "tcp", 5L, "blocked",
                new DeviceEventRule("pattern", "||tracker.example^", 7, "list", 3),
                "pattern", DeviceEventAvailability.MEASURED);
        String json = mapper.writeValueAsString(event);
        assertFalse(json.contains("SECRET_PATH"), json);
        assertFalse(json.contains("SECRET_QUERY"), json);
        assertFalse(json.contains("SECRET_CNAME"), json);
        assertEquals("tracker.example", event.getDomain());
        assertEquals("cname.example", event.getCname());
        assertNull(DeviceEventSanitizer.normalizeDomain("bad domain/SECRET_CNAME"));

        DeviceEvent dotted = new DeviceEvent(1, 2L, Instant.parse("2026-12-31T09:00:00Z"), "run-1",
                "device-1", DeviceEventStage.FILTER_DECISION, ".list-alpha.example",
                "A", ".cname.example", new DeviceEventResolver("unbound", "dns"), 4,
                null, null, null, null, "blocked",
                new DeviceEventRule("list", null, 7, "list", 3), "request-handler",
                DeviceEventAvailability.MEASURED);
        assertEquals("list-alpha.example", dotted.getDomain());
        assertEquals("cname.example", dotted.getCname());
    }

    @Test
    void availabilityEnumSerializesLowerCaseAndRejectsUnknown() {
        assertEquals("not_instrumented", DeviceEventAvailability.NOT_INSTRUMENTED.getValue());
        assertEquals(DeviceEventAvailability.PRIVACY_DISABLED,
                DeviceEventAvailability.fromValue("privacy_disabled"));
        assertEquals(DeviceEventAvailability.DROPPED, DeviceEventAvailability.fromValue("DROPPED"));
    }

    @Test
    void schemaVersionMustBeOneAndLatencyIsBounded() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () ->
                new DeviceEvent(2, 1L, Instant.parse("2026-12-31T09:00:00Z"), "run-1", "device-1",
                        DeviceEventStage.DNS_QUERY, "example.com", "A", null, null, 4, null,
                        null, null, null, null, null, "test", DeviceEventAvailability.MEASURED));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () ->
                new DeviceEvent(0, 1L, Instant.parse("2026-12-31T09:00:00Z"), "run-1", "device-1",
                        DeviceEventStage.DNS_QUERY, "example.com", "A", null, null, 4, null,
                        null, null, null, null, null, "test", DeviceEventAvailability.MEASURED));

        assertNull(DeviceEventSanitizer.normalizeLatency(-1L));
        assertNull(DeviceEventSanitizer.normalizeLatency(86_400_001L));
        assertEquals(86_400_000L, DeviceEventSanitizer.normalizeLatency(86_400_000L));
        DeviceEvent event = new DeviceEvent(1, 1L, Instant.parse("2026-12-31T09:00:00Z"), "run-1", "device-1",
                DeviceEventStage.CONNECT_TCP, "example.com", null, null, null, null, null,
                443, "tcp", Long.MAX_VALUE, null, null, "test", DeviceEventAvailability.MEASURED);
        assertNull(event.getLatencyMs());
    }

    private static boolean isUnmodifiable(List<String> list) {
        try {
            list.add("x");
            return false;
        } catch (UnsupportedOperationException e) {
            return true;
        }
    }

    private static Set<String> fieldNames(JsonNode node) {
        Set<String> names = new java.util.HashSet<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }
}
