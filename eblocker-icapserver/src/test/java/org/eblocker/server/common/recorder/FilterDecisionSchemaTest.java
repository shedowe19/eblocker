package org.eblocker.server.common.recorder;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FilterDecisionSchemaTest {

    private static final Set<String> ALLOWED_FIELDS = Set.of(
            "v", "seq", "ts", "deviceId", "target", "layer", "source", "decision", "rule", "ruleScope", "kind");
    private static final Set<String> NORMAL_FIELDS = Set.of(
            "v", "seq", "ts", "deviceId", "target", "layer", "source", "decision", "rule", "ruleScope");
    private static final Set<String> ALLOWED_RULE_FIELDS = Set.of("type", "ruleId", "listId", "listName", "profileId");
    private static final Set<String> FORBIDDEN_HINTS = Set.of(
            "url", "path", "query", "header", "cookie", "body", "content", "payload",
            "certificate", "cert", "key", "packet", "capture", "ip", "answer");

    @Test
    void serializedEventContainsOnlyAllowlistedMetadataFields() throws Exception {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        FilterDecisionEvent event = new FilterDecisionEvent(1, 1042L,
                Instant.parse("2027-01-01T09:42:10.412Z"), "device:bc24116fd8d3",
                "music.amazon.de", "PATTERN", "pattern", "blocked",
                new DeviceEventRule("pattern", "||ads.example^", 7, "Test pattern list", 3), null);

        JsonNode json = mapper.readTree(mapper.writeValueAsString(event));
        assertEquals(NORMAL_FIELDS, fieldNames(json));
        assertFalse(fieldNames(json).contains("kind"));
        assertEquals(ALLOWED_RULE_FIELDS, fieldNames(json.get("rule")));
        assertEquals(1, json.get("v").asInt());
        assertEquals(1042L, json.get("seq").asLong());
        assertEquals("2027-01-01T09:42:10.412Z", json.get("ts").asText());
        assertEquals("device:bc24116fd8d3", json.get("deviceId").asText());
        assertEquals("music.amazon.de", json.get("target").asText());
        assertEquals("PATTERN", json.get("layer").asText());
        assertEquals("pattern", json.get("source").asText());
        assertEquals("blocked", json.get("decision").asText());
        assertEquals("pattern", json.get("rule").get("type").asText());
        assertEquals("||ads.example^", json.get("rule").get("ruleId").asText());
        assertEquals(7, json.get("rule").get("listId").asInt());
        assertEquals("Test pattern list", json.get("rule").get("listName").asText());
        assertEquals(3, json.get("rule").get("profileId").asInt());

        FilterDecisionEvent roundtrip = mapper.readValue(mapper.writeValueAsString(event), FilterDecisionEvent.class);
        assertEquals(event.getSeq(), roundtrip.getSeq());
        assertEquals(event.getTarget(), roundtrip.getTarget());
        assertEquals(event.getLayer(), roundtrip.getLayer());
        assertEquals(event.getRule().getRuleId(), roundtrip.getRule().getRuleId());
        assertNull(roundtrip.getKind());
        assertFalse(roundtrip.isConnection());
    }

    @Test
    void connectionKindIsOptionalVersionOneCompatibleAndBounded() throws Exception {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        FilterDecisionEvent connection = new FilterDecisionEvent(1, 7L,
                Instant.parse("2027-01-01T09:42:10.412Z"), "device:010203040506",
                "music.amazon.de", "QUIC", "sink-quic", "allowed",
                new DeviceEventRule("none", null, null, null, null), null, "CONNECTION");
        assertEquals(FilterDecisionEvent.KIND_CONNECTION, connection.getKind());
        assertTrue(connection.isConnection());
        JsonNode json = mapper.readTree(mapper.writeValueAsString(connection));
        assertEquals(ALLOWED_FIELDS, fieldNames(json));
        assertEquals("connection", json.get("kind").asText());
        FilterDecisionEvent roundtrip = mapper.readValue(mapper.writeValueAsString(connection),
                FilterDecisionEvent.class);
        assertEquals("connection", roundtrip.getKind());
        assertTrue(roundtrip.isConnection());
        assertEquals(1, roundtrip.getV());

        // v1 rows persisted before the optional kind field remain readable.
        String legacy = "{\"v\":1,\"seq\":3,\"ts\":\"2027-01-01T09:00:00Z\","
                + "\"deviceId\":\"device:010203040506\",\"target\":\"example.com\","
                + "\"layer\":\"PATTERN\",\"source\":\"pattern\",\"decision\":\"allowed\","
                + "\"rule\":{\"type\":\"none\",\"ruleId\":null,\"listId\":null,"
                + "\"listName\":null,\"profileId\":2},\"ruleScope\":null}";
        FilterDecisionEvent legacyEvent = mapper.readValue(legacy, FilterDecisionEvent.class);
        assertNull(legacyEvent.getKind());
        assertFalse(legacyEvent.isConnection());

        Instant ts = Instant.parse("2027-01-01T09:00:00Z");
        assertThrows(IllegalArgumentException.class, () -> new FilterDecisionEvent(1, 1L, ts,
                "device:1", "example.com", "QUIC", "sink-quic", "allowed", null, null, "bogus"));
        assertThrows(IllegalArgumentException.class, () -> new FilterDecisionEvent(1, 1L, ts,
                "device:1", "example.com", "QUIC", "sink-quic", "allowed", null, null, "bad kind"));
    }

    @Test
    void classHasNoContentOrPathFieldsAndAllFieldsAreFinal() {
        for (Field field : FilterDecisionEvent.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            assertTrue(ALLOWED_FIELDS.contains(field.getName()), "unexpected field " + field.getName());
            assertTrue(Modifier.isFinal(field.getModifiers()), "field must be final: " + field.getName());
            for (String hint : FORBIDDEN_HINTS) {
                assertFalse(field.getName().toLowerCase().contains(hint),
                        "forbidden field hint " + hint + " in " + field.getName());
            }
        }
    }

    @Test
    void sanitizerStripsPathQueryCredentialsFromTargetAndRejectsOversizedOrUnsafeValues() {
        FilterDecisionEvent sanitized = new FilterDecisionEvent(1, 1L,
                Instant.parse("2027-01-01T09:00:00Z"), "device:010203040506",
                "https://user:SECRET@tracker.example:8443/secret/path?token=SECRET_QUERY#frag",
                "dns", "request-handler", "blocked",
                new DeviceEventRule("list", null, 7, "List", 2), null);
        assertEquals("tracker.example", sanitized.getTarget());
        assertEquals("DNS", sanitized.getLayer());
        assertNull(sanitized.getRuleScope());

        FilterDecisionEvent dotted = new FilterDecisionEvent(1, 2L,
                Instant.parse("2027-01-01T09:00:00Z"), "device:010203040506",
                ".list-alpha.example", "DNS", "request-handler", "blocked",
                new DeviceEventRule("list", null, 7, "List", 2), null);
        assertEquals("list-alpha.example", dotted.getTarget());

        Instant ts = Instant.parse("2027-01-01T09:00:00Z");
        assertThrows(IllegalArgumentException.class, () -> new FilterDecisionEvent(2, 1L, ts,
                "device:1", "example.com", "DNS", "src", "blocked", null, null));
        assertThrows(IllegalArgumentException.class, () -> new FilterDecisionEvent(1, 1L, ts,
                "device:1", "example.com", "DNS", "src", "failed", null, null));
        assertThrows(IllegalArgumentException.class, () -> new FilterDecisionEvent(1, 1L, ts,
                "device:1", "example.com", "BOGUS", "src", "blocked", null, null));
        assertThrows(IllegalArgumentException.class, () -> new FilterDecisionEvent(1, 1L, ts,
                "device:1", "example.com", "DNS", "src", "blocked",
                new DeviceEventRule("bogus", null, null, null, null), null));
        assertThrows(IllegalArgumentException.class, () -> new FilterDecisionEvent(1, 1L, ts,
                "device:1", "example.com", "DNS", "src", "blocked", null, "GLOBAL"));
        assertThrows(IllegalArgumentException.class, () -> new FilterDecisionEvent(1, 1L, ts,
                "device:1", "a".repeat(254), "DNS", "src", "blocked", null, null));
        assertThrows(IllegalArgumentException.class, () -> new FilterDecisionEvent(1, 1L, ts,
                "device:1", "example.com", "DNS", "s".repeat(65), "blocked", null, null));
        assertThrows(IllegalArgumentException.class, () -> new FilterDecisionEvent(1, 1L, ts,
                "device:" + "a".repeat(130), "example.com", "DNS", "src", "blocked", null, null));
        assertThrows(IllegalArgumentException.class, () -> new FilterDecisionEvent(1, 0L, ts,
                "device:1", "example.com", "DNS", "src", "blocked", null, null));
        assertThrows(IllegalArgumentException.class, () -> new FilterDecisionEvent(1, 1L, null,
                "device:1", "example.com", "DNS", "src", "blocked", null, null));
        assertThrows(IllegalArgumentException.class, () -> new FilterDecisionEvent(1, 1L, ts,
                "bad device id", "example.com", "DNS", "src", "blocked", null, null));
    }

    @Test
    void legacyPersistedEventWithLeadingDotTargetIsNormalizedOnDeserialization() throws Exception {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        String legacy = "{\"v\":1,\"seq\":3,\"ts\":\"2027-01-01T09:00:00Z\","
                + "\"deviceId\":\"device:010203040506\",\"target\":\".list-alpha.example\","
                + "\"layer\":\"DNS\",\"source\":\"request-handler\",\"decision\":\"blocked\","
                + "\"rule\":{\"type\":\"list\",\"ruleId\":null,\"listId\":7,"
                + "\"listName\":\"List\",\"profileId\":2},\"ruleScope\":null}";
        FilterDecisionEvent event = mapper.readValue(legacy, FilterDecisionEvent.class);
        assertEquals("list-alpha.example", event.getTarget());
        assertEquals(7, event.getRule().getListId());
        assertNull(event.getKind());
    }

    @Test
    void nullRuleNormalizesToTypeNoneAndCentralScopeIsBounded() {
        Instant ts = Instant.parse("2027-01-01T09:00:00Z");
        FilterDecisionEvent allowed = new FilterDecisionEvent(1, 1L, ts,
                "device:1", "example.com", "ACL", "request-handler", "allowed", null, null);
        assertEquals("none", allowed.getRule().getType());
        FilterDecisionEvent central = new FilterDecisionEvent(1, 2L, ts,
                "device:1", "example.com", "DNS", "request-handler", "blocked",
                new DeviceEventRule("central", "example.com", null, null, null), "device");
        assertEquals("DEVICE", central.getRuleScope());
    }

    private static Set<String> fieldNames(JsonNode node) {
        Set<String> names = new HashSet<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }
}
