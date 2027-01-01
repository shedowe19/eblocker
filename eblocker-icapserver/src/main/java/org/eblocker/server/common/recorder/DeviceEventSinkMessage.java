package org.eblocker.server.common.recorder;

import org.eblocker.server.common.data.IpAddress;

import java.time.Instant;
import java.util.Collections;
import java.util.List;

/**
 * Strictly validated, metadata-only local sink message. Envelopes carry
 * either a device id (tls-forwarder) or a client IP (quic-proxy, resolved to
 * a device id at ingest and never persisted) plus allowlisted event fields.
 */
public final class DeviceEventSinkMessage {

    private final String source;
    private final boolean heartbeat;
    private final String deviceId;
    private final IpAddress clientIp;
    private final int dropped;
    private final List<Event> events;

    DeviceEventSinkMessage(String source, boolean heartbeat, String deviceId, IpAddress clientIp,
                           int dropped, List<Event> events) {
        this.source = source;
        this.heartbeat = heartbeat;
        this.deviceId = deviceId;
        this.clientIp = clientIp;
        this.dropped = dropped;
        this.events = events == null ? Collections.emptyList() : Collections.unmodifiableList(events);
    }

    public String getSource() {
        return source;
    }

    public boolean isHeartbeat() {
        return heartbeat;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public IpAddress getClientIp() {
        return clientIp;
    }

    public int getDropped() {
        return dropped;
    }

    public List<Event> getEvents() {
        return events;
    }

    public static final class Event {
        private final Instant ts;
        private final DeviceEventStage stage;
        private final String domain;
        private final int port;
        private final String transport;
        private final Long latencyMs;
        private final String decision;

        Event(Instant ts, DeviceEventStage stage, String domain, int port, String transport,
              Long latencyMs, String decision) {
            this.ts = ts;
            this.stage = stage;
            this.domain = domain;
            this.port = port;
            this.transport = transport;
            this.latencyMs = latencyMs;
            this.decision = decision;
        }

        public Instant getTs() {
            return ts;
        }

        public DeviceEventStage getStage() {
            return stage;
        }

        public String getDomain() {
            return domain;
        }

        public int getPort() {
            return port;
        }

        public String getTransport() {
            return transport;
        }

        public Long getLatencyMs() {
            return latencyMs;
        }

        public String getDecision() {
            return decision;
        }
    }
}
