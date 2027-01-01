package org.eblocker.server.common.analysis;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnalysisWindowTest {

    private static final Instant NOW = Instant.parse("2026-12-31T10:00:00Z");
    private static final Instant BOOT = Instant.parse("2026-12-28T03:11:00Z");
    private static final Set<String> DEVICES = Set.of("device-1", "device:010203040506");

    private static AnalysisWindow window(Instant now, ZoneId zone) {
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        return new AnalysisWindow(clock, () -> zone,
                t -> t.minus(Duration.ofDays(7)),
                () -> BOOT,
                DEVICES::contains);
    }

    private static AnalysisWindow window() {
        return window(NOW, ZoneId.of("Europe/Berlin"));
    }

    @Test
    void resolvesAllPresetsWithDefaultComparisonAndAutoBuckets() {
        Map<String, Duration> expected = Map.of(
                "15m", Duration.ofMinutes(15),
                "1h", Duration.ofHours(1),
                "6h", Duration.ofHours(6),
                "24h", Duration.ofHours(24),
                "7d", Duration.ofDays(7));
        AnalysisWindow window = window();
        for (Map.Entry<String, Duration> entry : expected.entrySet()) {
            Map<String, String> query = Map.of("preset", entry.getKey());
            AnalysisContext context = window.resolve(query);

            assertEquals(NOW.minus(entry.getValue()), context.getFrom(), entry.getKey());
            assertEquals(NOW, context.getTo(), entry.getKey());
            assertEquals(context.getFrom(), context.getCompareTo(), entry.getKey());
            assertEquals(context.getFrom().minus(entry.getValue()), context.getCompareFrom(), entry.getKey());
            assertEquals("Europe/Berlin", context.getTimezone());
            assertNull(context.getDeviceId());
            assertEquals(NOW.minus(Duration.ofDays(7)), context.getCaptureStart());
            assertEquals(BOOT, context.getBootTime());
            assertEquals("window", context.getScope());
            long rangeSeconds = Duration.between(context.getFrom(), context.getTo()).getSeconds();
            assertTrue(context.getBucketSeconds() >= Math.ceil(rangeSeconds / 240.0),
                    "bucket too small for " + entry.getKey());
            long buckets = (long) Math.ceil(rangeSeconds / (double) context.getBucketSeconds());
            assertTrue(buckets <= 240, "more than 240 buckets for " + entry.getKey());
        }
    }

    @Test
    void defaultsToLastHourWhenNoRangeIsGiven() {
        AnalysisContext context = window().resolve(new AnalysisContextRequest());
        assertEquals(NOW.minus(Duration.ofHours(1)), context.getFrom());
        assertEquals(NOW, context.getTo());
        assertEquals(15L, context.getBucketSeconds());
        assertEquals("window", context.getScope());
    }

    @Test
    void resolvesCustomRangeWithDeviceAndComparisonModes() {
        AnalysisWindow window = window();
        AnalysisContextRequest request = new AnalysisContextRequest();
        request.setFrom("2026-12-31T08:00:00Z");
        request.setTo("2026-12-31T09:30:00Z");
        request.setCompare("none");
        request.setUnit("hour");
        request.setDeviceId("device-1");

        AnalysisContext context = window.resolve(request);

        assertEquals(Instant.parse("2026-12-31T08:00:00Z"), context.getFrom());
        assertEquals(Instant.parse("2026-12-31T09:30:00Z"), context.getTo());
        assertNull(context.getCompareFrom());
        assertNull(context.getCompareTo());
        assertEquals(3600L, context.getBucketSeconds());
        assertEquals("device-1", context.getDeviceId());

        AnalysisContextRequest previous = new AnalysisContextRequest();
        previous.setFrom("2026-12-31T08:00:00Z");
        previous.setTo("2026-12-31T09:30:00Z");
        AnalysisContext previousContext = window.resolve(previous);
        assertEquals(Instant.parse("2026-12-31T06:30:00Z"), previousContext.getCompareFrom());
        assertEquals(Instant.parse("2026-12-31T08:00:00Z"), previousContext.getCompareTo());
    }

    @Test
    void comparisonModesComputePreviousYesterdayAndLastWeekWindows() {
        AnalysisWindow window = window();
        AnalysisContextRequest request = new AnalysisContextRequest();
        request.setFrom("2026-12-31T08:00:00Z");
        request.setTo("2026-12-31T10:00:00Z");
        request.setCompare("sameTimeYesterday");
        AnalysisContext yesterday = window.resolve(request);
        assertEquals(Instant.parse("2026-12-30T08:00:00Z"), yesterday.getCompareFrom());
        assertEquals(Instant.parse("2026-12-30T10:00:00Z"), yesterday.getCompareTo());

        request.setCompare("sameTimeLastWeek");
        AnalysisContext lastWeek = window.resolve(request);
        assertEquals(Instant.parse("2026-12-24T08:00:00Z"), lastWeek.getCompareFrom());
        assertEquals(Instant.parse("2026-12-24T10:00:00Z"), lastWeek.getCompareTo());
    }

    @Test
    void sameTimeComparisonPreservesLocalWallTimeAcrossDst() {
        // Europe/Berlin switches to CEST on 2026-03-29.
        Instant summerNow = Instant.parse("2026-03-30T12:00:00Z");
        AnalysisWindow window = window(summerNow, ZoneId.of("Europe/Berlin"));
        AnalysisContextRequest request = new AnalysisContextRequest();
        request.setFrom("2026-03-29T10:00:00Z");
        request.setTo("2026-03-29T12:00:00Z");
        request.setCompare("sameTimeYesterday");

        AnalysisContext context = window.resolve(request);
        // 12:00 CEST on 2026-03-29 equals 12:00 CET on 2026-03-28 (23 hours earlier).
        assertEquals(Instant.parse("2026-03-28T11:00:00Z"), context.getCompareFrom());
        assertEquals(Instant.parse("2026-03-28T13:00:00Z"), context.getCompareTo());
        assertEquals(Duration.ofHours(23), Duration.between(context.getCompareFrom(), context.getFrom()));
    }

    @Test
    void clampsRequestedRangeToCaptureStartAndNow() {
        AnalysisContextRequest request = new AnalysisContextRequest();
        request.setFrom("2026-12-01T00:00:00Z");
        request.setTo("2027-01-01T00:00:00Z");

        AnalysisContext context = window().resolve(request);

        assertEquals(NOW.minus(Duration.ofDays(7)), context.getFrom());
        assertEquals(NOW, context.getTo());
        assertEquals(context.getCaptureStart(), context.getFrom());
    }

    @Test
    void rejectsRangeEntirelyBeforeCaptureStart() {
        AnalysisContextRequest request = new AnalysisContextRequest();
        request.setFrom("2026-12-01T00:00:00Z");
        request.setTo("2026-12-10T00:00:00Z");

        BadRequestException exception = assertThrows(BadRequestException.class, () -> window().resolve(request));
        assertEquals(AnalysisWindow.ERROR_RANGE_UNAVAILABLE, exception.getMessage());
    }

    @Test
    void rejectsInvalidRangesAndParameters() {
        AnalysisWindow window = window();
        String[][] invalid = {
                { "from", "2026-12-31T09:00:00Z" },
                { "to", "2026-12-31T09:00:00Z" },
                { "from", "not-a-date", "to", "2026-12-31T09:00:00Z" },
                { "from", "2026-12-31T10:00:00Z", "to", "2026-12-31T09:00:00Z" },
                { "from", "2026-12-31T09:00:00Z", "to", "2026-12-31T09:00:00Z" },
                { "preset", "30d" },
                { "preset", "" + "bogus" },
                { "compare", "yesterday" },
                { "unit", "week" }
        };
        for (String[] params : invalid) {
            Map<String, String> query = new HashMap<>();
            for (int i = 0; i < params.length; i += 2) {
                query.put(params[i], params[i + 1]);
            }
            assertThrows(BadRequestException.class, () -> window.resolve(query),
                    "expected rejection for " + query);
        }
    }

    @Test
    void validatesDeviceIdAndAcceptsAllOmitted() {
        AnalysisWindow window = window();
        assertEquals("device:010203040506", window.resolve(Map.of("deviceId", "device:010203040506")).getDeviceId());
        assertNull(window.resolve(Map.of("deviceId", "all")).getDeviceId());
        assertNull(window.resolve(Map.of("deviceId", "ALL")).getDeviceId());
        assertNull(window.resolve(Map.of("deviceId", "  ")).getDeviceId());
        assertNull(window.resolve(new HashMap<>()).getDeviceId());

        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> window.resolve(Map.of("deviceId", "missing-device")));
        assertEquals(AnalysisWindow.ERROR_INVALID_DEVICE, exception.getMessage());
    }

    @Test
    void computesExplicitUnitsAndAutoBuckets() {
        AnalysisWindow window = window();
        AnalysisContextRequest request = new AnalysisContextRequest();
        request.setFrom("2026-12-31T09:00:00Z");
        request.setTo("2026-12-31T10:00:00Z");

        request.setUnit("minute");
        assertEquals(60L, window.resolve(request).getBucketSeconds());
        request.setUnit("day");
        assertEquals(86400L, window.resolve(request).getBucketSeconds());
        request.setUnit("auto");
        assertEquals(15L, window.resolve(request).getBucketSeconds());

        AnalysisContextRequest quarterHour = new AnalysisContextRequest();
        quarterHour.setFrom("2026-12-31T09:45:00Z");
        quarterHour.setTo("2026-12-31T10:00:00Z");
        assertEquals(4L, window.resolve(quarterHour).getBucketSeconds());

        // Custom range without unit defaults to auto.
        request.setUnit(null);
        assertEquals(15L, window.resolve(request).getBucketSeconds());
    }

    @Test
    void serializesEnvelopeFieldsAsIsoStrings() throws Exception {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        AnalysisContext context = window().resolve(Map.of("preset", "1h", "deviceId", "device-1"));

        JsonNode node = mapper.readTree(mapper.writeValueAsString(context));

        assertEquals(11, node.size());
        assertTrue(node.get("sources").isArray());
        assertEquals(0, node.get("sources").size());
        assertEquals("2026-12-31T09:00:00Z", node.get("from").asText());
        assertEquals("2026-12-31T10:00:00Z", node.get("to").asText());
        assertEquals("2026-12-31T08:00:00Z", node.get("compareFrom").asText());
        assertEquals("2026-12-31T09:00:00Z", node.get("compareTo").asText());
        assertEquals(15, node.get("bucketSeconds").asLong());
        assertEquals("Europe/Berlin", node.get("timezone").asText());
        assertEquals("device-1", node.get("deviceId").asText());
        assertEquals("2026-12-24T10:00:00Z", node.get("captureStart").asText());
        assertEquals("2026-12-28T03:11:00Z", node.get("bootTime").asText());
        assertEquals("window", node.get("scope").asText());
        assertNotNull(node.get("from").textValue());
    }

    @Test
    void nestedJsonContractRoundTripsWithRangeAndMarker() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        String json = "{\"range\":{\"from\":\"2026-12-31T08:00:00Z\",\"to\":\"2026-12-31T09:30:00Z\","
                + "\"preset\":\"1h\"},\"compare\":\"none\",\"unit\":\"hour\","
                + "\"deviceId\":\"device-1\",\"marker\":{\"at\":\"2026-12-31T09:42:10Z\","
                + "\"label\":\"Wiedergabestart\"}}";

        AnalysisContextRequest request = mapper.readValue(json, AnalysisContextRequest.class);
        assertEquals("2026-12-31T08:00:00Z", request.getFrom());
        assertEquals("2026-12-31T09:30:00Z", request.getTo());
        assertEquals("none", request.getCompare());
        assertEquals("hour", request.getUnit());
        assertEquals("device-1", request.getDeviceId());
        assertEquals("2026-12-31T09:42:10Z", request.getMarker().getAt());
        assertEquals("Wiedergabestart", request.getMarker().getLabel());

        AnalysisContext context = window().resolve(request);
        assertEquals(Instant.parse("2026-12-31T08:00:00Z"), context.getFrom());
        assertEquals(Instant.parse("2026-12-31T09:30:00Z"), context.getTo());
        assertNull(context.getCompareFrom());
        assertEquals(3600L, context.getBucketSeconds());

        JsonNode serialized = mapper.readTree(mapper.writeValueAsString(request));
        assertEquals("1h", serialized.get("range").get("preset").asText());
        assertEquals("Wiedergabestart", serialized.get("marker").get("label").asText());
        assertFalse(serialized.has("from"));
        assertFalse(serialized.has("to"));
        assertFalse(serialized.has("preset"));
    }

    @Test
    void acceptsAndValidatesMarkerInQueryAndRequest() {
        AnalysisWindow window = window();
        Map<String, String> query = Map.of(
                "preset", "1h",
                "deviceId", "device-1",
                "markerAt", "2026-12-31T09:42:10Z",
                "markerLabel", "Wiedergabestart");
        AnalysisContext context = window.resolve(query);
        assertEquals("device-1", context.getDeviceId());

        AnalysisContextRequest request = AnalysisContextRequest.fromQuery(query);
        assertNotNull(request.getMarker());
        assertEquals("Wiedergabestart", request.getMarker().getLabel());

        String[][] invalidMarkers = {
                { "markerAt", "not-a-date", "markerLabel", "x" },
                { "markerAt", "2027-01-01T00:00:00Z", "markerLabel", "future" },
                { "markerAt", "2026-12-01T00:00:00Z", "markerLabel", "beforeCapture" },
                { "markerAt", "2026-12-31T09:42:10Z", "markerLabel", "x".repeat(201) },
                { "markerAt", "2026-12-31T09:42:10Z", "markerLabel", "bad\nlabel" },
                { "markerLabel", "missingAt" }
        };
        for (String[] params : invalidMarkers) {
            Map<String, String> invalid = new HashMap<>();
            for (int i = 0; i < params.length; i += 2) {
                invalid.put(params[i], params[i + 1]);
            }
            assertThrows(BadRequestException.class, () -> window.resolve(invalid),
                    "expected marker rejection for " + invalid);
        }
    }

    @Test
    void populatesSourcesCaptureDescriptorsOnEcho() throws Exception {
        AnalysisSource dns = new AnalysisSource("dns", AnalysisSource.STATUS_MEASURED, null,
                Instant.parse("2026-12-30T14:02:00Z"));
        AnalysisSource quic = new AnalysisSource("quic", AnalysisSource.STATUS_MISSING, "not_instrumented", null);
        AnalysisContext context = window().resolve(Map.of("preset", "1h"), List.of(dns, quic));

        assertEquals(List.of(dns, quic), context.getSources());
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        JsonNode node = mapper.readTree(mapper.writeValueAsString(context));
        JsonNode sources = node.get("sources");
        assertEquals(2, sources.size());
        assertEquals("dns", sources.get(0).get("id").asText());
        assertEquals("measured", sources.get(0).get("status").asText());
        assertEquals("2026-12-30T14:02:00Z", sources.get(0).get("captureStart").asText());
        assertEquals("quic", sources.get(1).get("id").asText());
        assertEquals("missing", sources.get(1).get("status").asText());
        assertEquals("not_instrumented", sources.get(1).get("reason").asText());
    }

    @Test
    void resolveSinceBootUsesBootReferenceAndMarksScope() {
        AnalysisWindow window = window();
        AnalysisContext context = window.resolveSinceBoot(AnalysisContextRequest.fromQuery(
                Map.of("deviceId", "device-1", "compare", "previous")));

        assertEquals(AnalysisContext.SCOPE_SINCE_BOOT, context.getScope());
        assertTrue(context.isSinceBoot());
        assertFalse(context.isWindow());
        assertEquals(BOOT, context.getFrom());
        assertEquals(NOW, context.getTo());
        assertNull(context.getCompareFrom());
        assertNull(context.getCompareTo());
        assertEquals("device-1", context.getDeviceId());
        assertEquals(BOOT, context.getBootTime());
        assertEquals(NOW.minus(Duration.ofDays(7)), context.getCaptureStart());
        assertTrue(context.getBucketSeconds() >= Math.ceil(
                Duration.between(BOOT, NOW).getSeconds() / 240.0));
    }

    @Test
    void nullOrInvalidTimezoneFallsBackToUtc() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        AnalysisWindow nullZone = new AnalysisWindow(clock, () -> null,
                t -> t.minus(Duration.ofDays(7)), () -> BOOT, DEVICES::contains);
        assertEquals("UTC", nullZone.resolve(Map.of("preset", "1h")).getTimezone());

        AnalysisWindow invalidZone = new AnalysisWindow(clock, () -> {
            throw new IllegalArgumentException("invalid timezone");
        }, t -> t.minus(Duration.ofDays(7)), () -> BOOT, DEVICES::contains);
        assertEquals("UTC", invalidZone.resolve(Map.of("preset", "1h")).getTimezone());
    }

    @Test
    void deviceIdLengthAndNestedRangeValidationAreEnforced() {
        AnalysisWindow window = window();
        assertThrows(BadRequestException.class,
                () -> window.resolve(Map.of("deviceId", "d".repeat(129))));

        AnalysisContextRequest request = new AnalysisContextRequest();
        AnalysisRange range = new AnalysisRange();
        range.setFrom("2026-12-31T08:00:00Z");
        range.setTo("2026-12-31T10:00:00Z");
        range.setPreset("bogus");
        request.setRange(range);
        AnalysisContext context = window.resolve(request);
        assertEquals(Instant.parse("2026-12-31T08:00:00Z"), context.getFrom());
        assertEquals(Instant.parse("2026-12-31T10:00:00Z"), context.getTo());
    }
}
