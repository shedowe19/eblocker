package org.eblocker.server.common.analysis;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Effective analysis window returned by new diagnostics/statistics endpoints
 * as part of their response envelope. All times are clamped to the available
 * capture window and returned as ISO-8601 strings.
 */
public class AnalysisContext {

    public static final String SCOPE_WINDOW = "window";
    public static final String SCOPE_SINCE_BOOT = "sinceBoot";

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant from;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant to;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant compareFrom;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant compareTo;

    private long bucketSeconds;
    private String timezone;
    private String deviceId;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant captureStart;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant bootTime;

    private String scope;
    private List<AnalysisSource> sources = new ArrayList<>();

    public AnalysisContext() {
    }

    public AnalysisContext(Instant from, Instant to, Instant compareFrom, Instant compareTo,
                           long bucketSeconds, String timezone, String deviceId,
                           Instant captureStart, Instant bootTime, String scope) {
        this(from, to, compareFrom, compareTo, bucketSeconds, timezone, deviceId,
                captureStart, bootTime, scope, null);
    }

    public AnalysisContext(Instant from, Instant to, Instant compareFrom, Instant compareTo,
                           long bucketSeconds, String timezone, String deviceId,
                           Instant captureStart, Instant bootTime, String scope,
                           List<AnalysisSource> sources) {
        this.from = from;
        this.to = to;
        this.compareFrom = compareFrom;
        this.compareTo = compareTo;
        this.bucketSeconds = bucketSeconds;
        this.timezone = timezone;
        this.deviceId = deviceId;
        this.captureStart = captureStart;
        this.bootTime = bootTime;
        this.scope = scope;
        setSources(sources);
    }

    public Instant getFrom() {
        return from;
    }

    public void setFrom(Instant from) {
        this.from = from;
    }

    public Instant getTo() {
        return to;
    }

    public void setTo(Instant to) {
        this.to = to;
    }

    public Instant getCompareFrom() {
        return compareFrom;
    }

    public void setCompareFrom(Instant compareFrom) {
        this.compareFrom = compareFrom;
    }

    public Instant getCompareTo() {
        return compareTo;
    }

    public void setCompareTo(Instant compareTo) {
        this.compareTo = compareTo;
    }

    public long getBucketSeconds() {
        return bucketSeconds;
    }

    public void setBucketSeconds(long bucketSeconds) {
        this.bucketSeconds = bucketSeconds;
    }

    public String getTimezone() {
        return timezone;
    }

    public void setTimezone(String timezone) {
        this.timezone = timezone;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }

    public Instant getCaptureStart() {
        return captureStart;
    }

    public void setCaptureStart(Instant captureStart) {
        this.captureStart = captureStart;
    }

    public Instant getBootTime() {
        return bootTime;
    }

    public void setBootTime(Instant bootTime) {
        this.bootTime = bootTime;
    }

    public String getScope() {
        return scope;
    }

    public void setScope(String scope) {
        this.scope = scope;
    }

    @JsonIgnore
    public boolean isSinceBoot() {
        return SCOPE_SINCE_BOOT.equals(scope);
    }

    @JsonIgnore
    public boolean isWindow() {
        return SCOPE_WINDOW.equals(scope);
    }

    public List<AnalysisSource> getSources() {
        return sources == null ? Collections.emptyList() : Collections.unmodifiableList(sources);
    }

    public void setSources(List<AnalysisSource> sources) {
        this.sources = sources == null ? new ArrayList<>() : new ArrayList<>(sources);
    }

    public AnalysisContext withSources(List<AnalysisSource> sources) {
        setSources(sources);
        return this;
    }

    public AnalysisContext withScope(String scope) {
        this.scope = scope;
        return this;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof AnalysisContext)) {
            return false;
        }
        AnalysisContext that = (AnalysisContext) o;
        return bucketSeconds == that.bucketSeconds
                && Objects.equals(from, that.from)
                && Objects.equals(to, that.to)
                && Objects.equals(compareFrom, that.compareFrom)
                && Objects.equals(compareTo, that.compareTo)
                && Objects.equals(timezone, that.timezone)
                && Objects.equals(deviceId, that.deviceId)
                && Objects.equals(captureStart, that.captureStart)
                && Objects.equals(bootTime, that.bootTime)
                && Objects.equals(scope, that.scope)
                && Objects.equals(getSources(), that.getSources());
    }

    @Override
    public int hashCode() {
        return Objects.hash(from, to, compareFrom, compareTo, bucketSeconds, timezone, deviceId,
                captureStart, bootTime, scope, getSources());
    }
}
