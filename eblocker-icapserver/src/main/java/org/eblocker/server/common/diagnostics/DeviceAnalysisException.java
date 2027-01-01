package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;

import java.time.Instant;

/**
 * Bounded temporary exception for one target on the run's device. Stored in
 * the run metadata under the run TTL; never persisted in lists, profiles,
 * rules or whitelists. Contains only the target domain, identifiers and
 * validity timestamps (metadata, no content).
 */
public class DeviceAnalysisException {

    private String id;
    private String runId;
    private String deviceId;
    private String target;
    private long eventSeq;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant createdAt;

    private long requestedDurationSeconds;
    private long durationSeconds;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant endsAt;

    private DeviceAnalysisExceptionStatus status = DeviceAnalysisExceptionStatus.ACTIVE;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant endedAt;

    private String endReason;

    public DeviceAnalysisException() {
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getRunId() {
        return runId;
    }

    public void setRunId(String runId) {
        this.runId = runId;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }

    public String getTarget() {
        return target;
    }

    public void setTarget(String target) {
        this.target = target;
    }

    public long getEventSeq() {
        return eventSeq;
    }

    public void setEventSeq(long eventSeq) {
        this.eventSeq = eventSeq;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public long getRequestedDurationSeconds() {
        return requestedDurationSeconds;
    }

    public void setRequestedDurationSeconds(long requestedDurationSeconds) {
        this.requestedDurationSeconds = requestedDurationSeconds;
    }

    public long getDurationSeconds() {
        return durationSeconds;
    }

    public void setDurationSeconds(long durationSeconds) {
        this.durationSeconds = durationSeconds;
    }

    public Instant getEndsAt() {
        return endsAt;
    }

    public void setEndsAt(Instant endsAt) {
        this.endsAt = endsAt;
    }

    public DeviceAnalysisExceptionStatus getStatus() {
        return status;
    }

    public void setStatus(DeviceAnalysisExceptionStatus status) {
        this.status = status != null ? status : DeviceAnalysisExceptionStatus.ACTIVE;
    }

    @JsonIgnore
    public boolean isActive() {
        return status == DeviceAnalysisExceptionStatus.ACTIVE;
    }

    public Instant getEndedAt() {
        return endedAt;
    }

    public void setEndedAt(Instant endedAt) {
        this.endedAt = endedAt;
    }

    public String getEndReason() {
        return endReason;
    }

    public void setEndReason(String endReason) {
        this.endReason = endReason;
    }
}
