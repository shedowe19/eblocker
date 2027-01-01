package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.annotation.JsonFormat;
import org.eblocker.server.common.recorder.DeviceEvent;
import org.eblocker.server.common.recorder.DeviceEventAvailability;
import org.eblocker.server.common.recorder.DeviceEventResolver;
import org.eblocker.server.common.recorder.DeviceEventRule;
import org.eblocker.server.common.recorder.DeviceEventStage;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Read-time view of a DeviceEvent (schema v1 fields unchanged) plus
 * {@code ruleResolution}: list/rule names resolved from existing services at
 * read time, with an explicit removed marker when the list/rule is gone.
 */
public class DeviceAnalysisEventView {

    private final int v;
    private final long seq;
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
    private final Map<String, Object> ruleResolution;

    public DeviceAnalysisEventView(DeviceEvent event, Map<String, Object> ruleResolution) {
        this.v = event.getV();
        this.seq = event.getSeq();
        this.ts = event.getTs();
        this.runId = event.getRunId();
        this.deviceId = event.getDeviceId();
        this.stage = event.getStage();
        this.domain = event.getDomain();
        this.qtype = event.getQtype();
        this.cname = event.getCname();
        this.resolver = event.getResolver();
        this.ipVersion = event.getIpVersion();
        this.answers = event.getAnswers();
        this.port = event.getPort();
        this.transport = event.getTransport();
        this.latencyMs = event.getLatencyMs();
        this.decision = event.getDecision();
        DeviceEventRule sourceRule = event.getRule();
        this.rule = sourceRule != null
                ? new DeviceEventRule(sourceRule.getType(), sourceRule.getRuleId(), sourceRule.getListId(),
                null, sourceRule.getProfileId())
                : null;
        this.source = event.getSource();
        this.availability = event.getAvailability();
        this.ruleResolution = ruleResolution;
    }

    public int getV() { return v; }
    public long getSeq() { return seq; }
    @JsonFormat(shape = JsonFormat.Shape.STRING)
    public Instant getTs() { return ts; }
    public String getRunId() { return runId; }
    public String getDeviceId() { return deviceId; }
    public DeviceEventStage getStage() { return stage; }
    public String getDomain() { return domain; }
    public String getQtype() { return qtype; }
    public String getCname() { return cname; }
    public DeviceEventResolver getResolver() { return resolver; }
    public Integer getIpVersion() { return ipVersion; }
    public List<String> getAnswers() { return answers; }
    public Integer getPort() { return port; }
    public String getTransport() { return transport; }
    public Long getLatencyMs() { return latencyMs; }
    public String getDecision() { return decision; }
    public DeviceEventRule getRule() { return rule; }
    public String getSource() { return source; }
    public DeviceEventAvailability getAvailability() { return availability; }
    public Map<String, Object> getRuleResolution() { return ruleResolution; }
}
