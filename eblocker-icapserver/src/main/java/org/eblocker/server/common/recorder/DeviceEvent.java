package org.eblocker.server.common.recorder;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;

/**
 * Immutable, schema-versioned device event record (v1).
 *
 * <p>Only the allowlisted metadata fields below exist. The type has no field
 * for URL paths/queries, headers, cookies, authentication data, bodies, TLS
 * payloads/keys/certificates, DNS payloads beyond qname/qtype/answers or
 * packet captures. Hooks pass metadata only.</p>
 */
@JsonIgnoreProperties(ignoreUnknown = false)
public final class DeviceEvent {

    public static final int SCHEMA_VERSION = 1;

    private final int v;
    private final long seq;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private final Instant ts;

    private final String runId;
    private final String deviceId;
    private final DeviceEventStage stage;
    private final String domain;
    private final String qtype;
    private final String cname;
    private final DeviceEventResolver resolver;
    private final Integer ipVersion;
    private final List<String> answers;
    private final Integer port;
    private final String transport;
    private final Long latencyMs;
    private final String decision;
    private final DeviceEventRule rule;
    private final String source;
    private final DeviceEventAvailability availability;

    @JsonCreator
    public DeviceEvent(@JsonProperty("v") int v,
                       @JsonProperty("seq") long seq,
                       @JsonProperty("ts") Instant ts,
                       @JsonProperty("runId") String runId,
                       @JsonProperty("deviceId") String deviceId,
                       @JsonProperty("stage") DeviceEventStage stage,
                       @JsonProperty("domain") String domain,
                       @JsonProperty("qtype") String qtype,
                       @JsonProperty("cname") String cname,
                       @JsonProperty("resolver") DeviceEventResolver resolver,
                       @JsonProperty("ipVersion") Integer ipVersion,
                       @JsonProperty("answers") List<String> answers,
                       @JsonProperty("port") Integer port,
                       @JsonProperty("transport") String transport,
                       @JsonProperty("latencyMs") Long latencyMs,
                       @JsonProperty("decision") String decision,
                       @JsonProperty("rule") DeviceEventRule rule,
                       @JsonProperty("source") String source,
                       @JsonProperty("availability") DeviceEventAvailability availability) {
        if (v != SCHEMA_VERSION) {
            throw new IllegalArgumentException("Unsupported event schema version");
        }
        this.v = v;
        this.seq = seq;
        this.ts = ts;
        this.runId = runId;
        this.deviceId = deviceId;
        this.stage = stage;
        this.domain = DeviceEventSanitizer.normalizeDomain(domain);
        this.qtype = DeviceEventSanitizer.normalizeQtype(qtype);
        this.cname = DeviceEventSanitizer.normalizeDomain(cname);
        this.resolver = resolver;
        this.ipVersion = DeviceEventSanitizer.normalizeIpVersion(ipVersion);
        this.answers = DeviceEventSanitizer.normalizeAnswers(answers);
        this.port = DeviceEventSanitizer.normalizePort(port);
        this.transport = DeviceEventSanitizer.normalizeTransport(transport);
        this.latencyMs = DeviceEventSanitizer.normalizeLatency(latencyMs);
        this.decision = DeviceEventSanitizer.normalizeDecision(decision);
        this.rule = rule;
        this.source = DeviceEventSanitizer.token(source, 64);
        this.availability = availability != null ? availability : DeviceEventAvailability.MEASURED;
    }

    public int getV() {
        return v;
    }

    public long getSeq() {
        return seq;
    }

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    public Instant getTs() {
        return ts;
    }

    public String getRunId() {
        return runId;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public DeviceEventStage getStage() {
        return stage;
    }

    public String getDomain() {
        return domain;
    }

    public String getQtype() {
        return qtype;
    }

    public String getCname() {
        return cname;
    }

    public DeviceEventResolver getResolver() {
        return resolver;
    }

    public Integer getIpVersion() {
        return ipVersion;
    }

    public List<String> getAnswers() {
        return answers;
    }

    public Integer getPort() {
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

    public DeviceEventRule getRule() {
        return rule;
    }

    public String getSource() {
        return source;
    }

    public DeviceEventAvailability getAvailability() {
        return availability;
    }
}
