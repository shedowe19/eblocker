package org.eblocker.server.common.recorder;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeviceEventSinkValidatorTest {

    private static final Instant NOW = Instant.parse("2027-01-01T12:00:00.000Z");
    private final DeviceEventSinkValidator validator = new DeviceEventSinkValidator(new ObjectMapper());

    private DeviceEventSinkMessage parse(String json) {
        return validator.parse(json.getBytes(StandardCharsets.UTF_8), NOW);
    }

    @Test
    void acceptsTlsAndQuicMetadataAndHeartbeats() {
        DeviceEventSinkMessage tls = parse("{"
                + "\"v\":1,\"source\":\"tls-forwarder\",\"deviceId\":\"device-1\",\"dropped\":2,"
                + "\"events\":[{\"ts\":\"2027-01-01T11:59:59.000Z\",\"stage\":\"TLS_HANDSHAKE\","
                + "\"domain\":\"Example.COM\",\"port\":443,\"transport\":\"tcp\",\"latencyMs\":41,"
                + "\"decision\":\"ok\"}]}");
        assertFalse(tls.isHeartbeat());
        assertEquals("tls-forwarder", tls.getSource());
        assertEquals("device-1", tls.getDeviceId());
        assertEquals(2, tls.getDropped());
        assertEquals(1, tls.getEvents().size());
        DeviceEventSinkMessage.Event tlsEvent = tls.getEvents().get(0);
        assertEquals(DeviceEventStage.TLS_HANDSHAKE, tlsEvent.getStage());
        assertEquals("example.com", tlsEvent.getDomain());
        assertEquals(443, tlsEvent.getPort());
        assertEquals("tcp", tlsEvent.getTransport());
        assertEquals(41L, tlsEvent.getLatencyMs());
        assertEquals("ok", tlsEvent.getDecision());

        DeviceEventSinkMessage quic = parse("{"
                + "\"v\":1,\"source\":\"quic-proxy\",\"clientIp\":\"203.0.113.5\","
                + "\"events\":[{\"ts\":\"2027-01-01T12:00:00.000Z\",\"stage\":\"QUIC\","
                + "\"domain\":\"music.example\",\"port\":443,\"transport\":\"quic\","
                + "\"decision\":\"allowed\"},{\"ts\":\"2027-01-01T12:00:00.000Z\","
                + "\"stage\":\"TLS_HANDSHAKE\",\"port\":443,\"transport\":\"quic\","
                + "\"decision\":\"ok\"}]}");
        assertNotNull(quic.getClientIp());
        assertEquals("203.0.113.5", quic.getClientIp().toString());
        assertEquals(2, quic.getEvents().size());
        assertEquals(null, quic.getEvents().get(1).getDomain());

        DeviceEventSinkMessage heartbeat = parse(
                "{\"v\":1,\"source\":\"quic-proxy\",\"type\":\"heartbeat\"}");
        assertTrue(heartbeat.isHeartbeat());
        assertTrue(heartbeat.getEvents().isEmpty());
    }

    @Test
    void rejectsContentLikeUnknownAndOversizedFields() {
        String baseTls = "{\"v\":1,\"source\":\"tls-forwarder\",\"deviceId\":\"device-1\",\"events\":["
                + "{\"ts\":\"2027-01-01T12:00:00.000Z\",\"stage\":\"TLS_HANDSHAKE\",\"domain\":\"example.com\","
                + "\"port\":443,\"transport\":\"tcp\",\"decision\":\"ok\"";
        String[] bad = {
                baseTls + ",\"path\":\"/secret\"}]}",
                baseTls.replace("example.com", "example.com/secret?token=1") + "}]}",
                baseTls.replace("example.com", "https://example.com/secret") + "}]}",
                baseTls.replace("example.com", "user:pass@example.com") + "}]}",
                baseTls + ",\"availability\":\"measured\"}]}",
                baseTls.replace("\"decision\":\"ok\"", "\"decision\":\"ok\",\"dropped\":1") + "}]}",
                "{\"v\":1,\"source\":\"tls-forwarder\",\"deviceId\":\"device-1\",\"headers\":{\"cookie\":\"x\"},"
                        + "\"events\":[" + baseTls.substring(baseTls.indexOf("{")) + "}]}",
                "{\"v\":2,\"source\":\"tls-forwarder\",\"deviceId\":\"device-1\",\"events\":[]}",
                "{\"v\":1,\"source\":\"other-service\",\"deviceId\":\"device-1\",\"events\":[]}",
                "{\"v\":1,\"source\":\"tls-forwarder\",\"deviceId\":\"device-1\",\"events\":[]}",
                "{\"v\":1,\"source\":\"tls-forwarder\",\"deviceId\":\"device-1\",\"events\":["
                        + "{\"ts\":\"2027-01-01T12:00:00.000Z\",\"stage\":\"TLS_HANDSHAKE\",\"domain\":\"example.com\","
                        + "\"port\":443,\"transport\":\"tcp\",\"decision\":\"timeout\"}"
                        + "],\"events\":[]}",
                "{\"v\":1,\"source\":\"tls-forwarder\",\"deviceId\":\"device-1\",\"events\":["
                        + "{\"ts\":\"2027-01-01T12:00:00.000Z\",\"stage\":\"QUIC\",\"domain\":\"example.com\","
                        + "\"port\":443,\"transport\":\"tcp\",\"decision\":\"allowed\"}]}",
                "{\"v\":1,\"source\":\"tls-forwarder\",\"deviceId\":\"device-1\",\"events\":["
                        + "{\"ts\":\"2027-01-01T12:00:00.000Z\",\"stage\":\"TLS_HANDSHAKE\",\"domain\":\"example.com\","
                        + "\"port\":443,\"transport\":\"tcp\",\"decision\":\"allowed\"}]}",
                "{\"v\":1,\"source\":\"quic-proxy\",\"clientIp\":\"203.0.113.5\",\"events\":["
                        + "{\"ts\":\"2027-01-01T12:00:00.000Z\",\"stage\":\"QUIC\",\"domain\":\"example.com\","
                        + "\"port\":443,\"transport\":\"quic\",\"decision\":\"fallback\"}]}",
                "{\"v\":1,\"source\":\"quic-proxy\",\"clientIp\":\"not-an-ip\",\"events\":["
                        + "{\"ts\":\"2027-01-01T12:00:00.000Z\",\"stage\":\"QUIC\",\"domain\":\"example.com\","
                        + "\"port\":443,\"transport\":\"quic\",\"decision\":\"allowed\"}]}",
                "{\"v\":1,\"source\":\"tls-forwarder\",\"deviceId\":\"device/../1\",\"events\":["
                        + "{\"ts\":\"2027-01-01T12:00:00.000Z\",\"stage\":\"TLS_HANDSHAKE\",\"domain\":\"example.com\","
                        + "\"port\":443,\"transport\":\"tcp\",\"decision\":\"ok\"}]}",
                "{\"v\":1,\"source\":\"tls-forwarder\",\"deviceId\":\"device-1\",\"type\":\"heartbeat\"}",
                "{\"v\":1,\"source\":\"tls-forwarder\",\"deviceId\":\"device-1\",\"events\":["
                        + "{\"ts\":\"2026-12-01T12:00:00.000Z\",\"stage\":\"TLS_HANDSHAKE\",\"domain\":\"example.com\","
                        + "\"port\":443,\"transport\":\"tcp\",\"decision\":\"ok\"}]}",
                "{\"v\":1,\"source\":\"tls-forwarder\",\"deviceId\":\"device-1\",\"events\":["
                        + "{\"ts\":\"2027-01-01T12:00:00.000Z\",\"stage\":\"TLS_HANDSHAKE\",\"domain\":\"example.com\","
                        + "\"port\":443,\"transport\":\"tcp\",\"decision\":\"ok\"}]} trailing",
        };
        for (String json : bad) {
            assertThrows(DeviceEventSinkValidator.InvalidSinkMessageException.class, () -> parse(json), json);
        }
        byte[] huge = new byte[DeviceEventSinkValidator.MAX_MESSAGE_BYTES + 1];
        assertThrows(DeviceEventSinkValidator.InvalidSinkMessageException.class,
                () -> validator.parse(huge, NOW));
        assertThrows(DeviceEventSinkValidator.InvalidSinkMessageException.class,
                () -> validator.parse("not json".getBytes(StandardCharsets.UTF_8), NOW));
    }

    @Test
    void rejectionMessagesNeverContainPayloadValues() {
        String secret = "super-secret-token-123";
        String json = "{\"v\":1,\"source\":\"tls-forwarder\",\"deviceId\":\"device-1\",\"events\":["
                + "{\"ts\":\"2027-01-01T12:00:00.000Z\",\"stage\":\"TLS_HANDSHAKE\","
                + "\"domain\":\"example.com/" + secret + "\",\"port\":443,\"transport\":\"tcp\","
                + "\"decision\":\"ok\"}]}";
        DeviceEventSinkValidator.InvalidSinkMessageException error =
                assertThrows(DeviceEventSinkValidator.InvalidSinkMessageException.class, () -> parse(json));
        assertFalse(error.getMessage().contains(secret));
        assertFalse(error.getMessage().contains("example.com"));
    }

    @Test
    void rejectsTooManyEventsAndOversizedDropped() {
        StringBuilder events = new StringBuilder();
        for (int i = 0; i < DeviceEventSinkValidator.MAX_EVENTS_PER_MESSAGE + 1; i++) {
            if (i > 0) {
                events.append(',');
            }
            events.append("{\"ts\":\"2027-01-01T12:00:00.000Z\",\"stage\":\"QUIC\",\"port\":443,")
                    .append("\"transport\":\"quic\",\"decision\":\"allowed\"}");
        }
        String tooMany = "{\"v\":1,\"source\":\"quic-proxy\",\"clientIp\":\"203.0.113.5\",\"events\":["
                + events + "]}";
        assertThrows(DeviceEventSinkValidator.InvalidSinkMessageException.class, () -> parse(tooMany));

        String dropped = "{\"v\":1,\"source\":\"quic-proxy\",\"clientIp\":\"203.0.113.5\",\"dropped\":999999,"
                + "\"events\":[{\"ts\":\"2027-01-01T12:00:00.000Z\",\"stage\":\"QUIC\",\"port\":443,"
                + "\"transport\":\"quic\",\"decision\":\"allowed\"}]}";
        assertThrows(DeviceEventSinkValidator.InvalidSinkMessageException.class, () -> parse(dropped));
    }
}
