package org.eblocker.server.common.recorder;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.Locale;
import java.util.Set;

/**
 * Immutable, schema-versioned personal-firewall filter decision event (v1).
 *
 * <p>Only the allowlisted metadata fields below exist: timestamp, device id,
 * normalized target hostname, enforcement layer, source token, decision and
 * rule/list reference with optional central-rule scope. There is no field for
 * URL paths/queries, headers, cookies, bodies, client IPs, DNS answers, TLS
 * payloads or packet data. All values are sanitized and bounded on
 * construction; invalid or oversized mandatory fields are rejected.</p>
 */
@JsonIgnoreProperties(ignoreUnknown = false)
public final class FilterDecisionEvent {

    public static final int SCHEMA_VERSION = 1;
    public static final int MAX_DEVICE_ID_LENGTH = 128;
    public static final int MAX_TARGET_LENGTH = 253;
    public static final int MAX_SOURCE_LENGTH = 64;
    public static final int MAX_SCOPE_LENGTH = 16;
    public static final int MAX_KIND_LENGTH = 32;

    public static final String LAYER_DNS = "DNS";
    public static final String LAYER_ACL = "ACL";
    public static final String LAYER_PATTERN = "PATTERN";
    public static final String LAYER_TLS = "TLS";
    public static final String LAYER_QUIC = "QUIC";

    public static final String DECISION_ALLOWED = "allowed";
    public static final String DECISION_BLOCKED = "blocked";

    public static final String RULE_TYPE_LIST = "list";
    public static final String RULE_TYPE_PATTERN = "pattern";
    public static final String RULE_TYPE_CENTRAL = "central";
    public static final String RULE_TYPE_EXCEPTION = "exception";
    public static final String RULE_TYPE_WHITELIST = "whitelist";
    public static final String RULE_TYPE_HTTPS_EXCEPTION = "https_exception";
    public static final String RULE_TYPE_NONE = "none";

    public static final String KIND_CONNECTION = "connection";

    public static final Set<String> LAYERS = Set.of(LAYER_DNS, LAYER_ACL, LAYER_PATTERN, LAYER_TLS, LAYER_QUIC);
    public static final Set<String> DECISIONS = Set.of(DECISION_ALLOWED, DECISION_BLOCKED);
    public static final Set<String> RULE_TYPES = Set.of(RULE_TYPE_LIST, RULE_TYPE_PATTERN, RULE_TYPE_CENTRAL,
            RULE_TYPE_EXCEPTION, RULE_TYPE_WHITELIST, RULE_TYPE_HTTPS_EXCEPTION, RULE_TYPE_NONE);
    public static final Set<String> RULE_SCOPES = Set.of("DEVICE", "USER");

    private final int v;
    private final long seq;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private final Instant ts;

    private final String deviceId;
    private final String target;
    private final String layer;
    private final String source;
    private final String decision;
    private final DeviceEventRule rule;
    private final String ruleScope;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final String kind;

    public FilterDecisionEvent(int v, long seq, Instant ts, String deviceId, String target,
                               String layer, String source, String decision,
                               DeviceEventRule rule, String ruleScope) {
        this(v, seq, ts, deviceId, target, layer, source, decision, rule, ruleScope, null);
    }

    @JsonCreator
    public FilterDecisionEvent(@JsonProperty("v") int v,
                               @JsonProperty("seq") long seq,
                               @JsonProperty("ts") Instant ts,
                               @JsonProperty("deviceId") String deviceId,
                               @JsonProperty("target") String target,
                               @JsonProperty("layer") String layer,
                               @JsonProperty("source") String source,
                               @JsonProperty("decision") String decision,
                               @JsonProperty("rule") DeviceEventRule rule,
                               @JsonProperty("ruleScope") String ruleScope,
                               @JsonProperty("kind") String kind) {
        if (v != SCHEMA_VERSION) {
            throw new IllegalArgumentException("Unsupported decision event schema version");
        }
        if (seq <= 0) {
            throw new IllegalArgumentException("Decision event sequence must be positive");
        }
        if (ts == null) {
            throw new IllegalArgumentException("Decision event timestamp is required");
        }
        String sanitizedDeviceId = DeviceEventSanitizer.token(deviceId, MAX_DEVICE_ID_LENGTH);
        if (sanitizedDeviceId == null) {
            throw new IllegalArgumentException("Invalid decision event device id");
        }
        String sanitizedTarget = DeviceEventSanitizer.normalizeDomain(target);
        if (sanitizedTarget == null || sanitizedTarget.length() > MAX_TARGET_LENGTH) {
            throw new IllegalArgumentException("Invalid decision event target");
        }
        String sanitizedLayer = normalizeLayer(layer);
        if (sanitizedLayer == null) {
            throw new IllegalArgumentException("Invalid decision event layer");
        }
        String sanitizedSource = DeviceEventSanitizer.token(source, MAX_SOURCE_LENGTH);
        if (sanitizedSource == null) {
            throw new IllegalArgumentException("Invalid decision event source");
        }
        String sanitizedDecision = DeviceEventSanitizer.normalizeDecision(decision);
        if (sanitizedDecision == null || !DECISIONS.contains(sanitizedDecision)) {
            throw new IllegalArgumentException("Invalid decision event decision");
        }
        DeviceEventRule inputRule = rule != null ? rule
                : new DeviceEventRule(RULE_TYPE_NONE, null, null, null, null);
        String ruleType = inputRule.getType() != null
                ? inputRule.getType().toLowerCase(Locale.ROOT) : RULE_TYPE_NONE;
        if (!RULE_TYPES.contains(ruleType)) {
            throw new IllegalArgumentException("Invalid decision event rule type");
        }
        DeviceEventRule sanitizedRule = new DeviceEventRule(ruleType, inputRule.getRuleId(),
                inputRule.getListId(), inputRule.getListName(), inputRule.getProfileId());
        String sanitizedScope = normalizeScope(ruleScope);
        if (ruleScope != null && sanitizedScope == null) {
            throw new IllegalArgumentException("Invalid decision event rule scope");
        }
        String sanitizedKind = normalizeKind(kind);
        if (kind != null && sanitizedKind == null) {
            throw new IllegalArgumentException("Invalid decision event kind");
        }
        this.v = v;
        this.seq = seq;
        this.ts = ts;
        this.deviceId = sanitizedDeviceId;
        this.target = sanitizedTarget;
        this.layer = sanitizedLayer;
        this.source = sanitizedSource;
        this.decision = sanitizedDecision;
        this.rule = sanitizedRule;
        this.ruleScope = sanitizedScope;
        this.kind = sanitizedKind;
    }

    public static String normalizeLayer(String value) {
        String token = DeviceEventSanitizer.token(value, 16);
        if (token == null) {
            return null;
        }
        String upper = token.toUpperCase(Locale.ROOT);
        return LAYERS.contains(upper) ? upper : null;
    }

    public static String normalizeScope(String value) {
        String token = DeviceEventSanitizer.token(value, MAX_SCOPE_LENGTH);
        if (token == null) {
            return null;
        }
        String upper = token.toUpperCase(Locale.ROOT);
        return RULE_SCOPES.contains(upper) ? upper : null;
    }

    public static String normalizeKind(String value) {
        String token = DeviceEventSanitizer.token(value, MAX_KIND_LENGTH);
        if (token == null) {
            return null;
        }
        String lower = token.toLowerCase(Locale.ROOT);
        return KIND_CONNECTION.equals(lower) ? KIND_CONNECTION : null;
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

    public String getDeviceId() {
        return deviceId;
    }

    public String getTarget() {
        return target;
    }

    public String getLayer() {
        return layer;
    }

    public String getSource() {
        return source;
    }

    public String getDecision() {
        return decision;
    }

    public DeviceEventRule getRule() {
        return rule;
    }

    public String getRuleScope() {
        return ruleScope;
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public String getKind() {
        return kind;
    }

    @JsonIgnore
    public boolean isConnection() {
        return KIND_CONNECTION.equals(kind);
    }
}
