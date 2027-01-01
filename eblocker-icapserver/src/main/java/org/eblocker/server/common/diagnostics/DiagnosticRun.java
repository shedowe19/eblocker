package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.annotation.JsonFormat;
import org.eblocker.server.common.analysis.AnalysisContext;

import java.time.Instant;
import java.util.Map;

public class DiagnosticRun {

    private String id;
    private String tool;
    private DiagnosticRunState state;
    private String deviceId;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant createdAt;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant startedAt;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant endsAt;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant finishedAt;

    private DiagnosticRunProgress progress = new DiagnosticRunProgress();
    private AnalysisContext context;
    private DiagnosticRunOrigin origin;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant expiresAt;

    private long maxDuration;
    private String error;
    private Map<String, Object> result;

    // Additive P2 (#98) descriptor metadata / capability and result visibility fields.
    private String toolNameKey;
    private String toolDescriptionKey;
    private String resultType;
    private String availability;
    private String availabilityReason;
    private Boolean endSupported;
    private Boolean cancelSupported;
    private Boolean abortSupported;
    private Boolean runsUntilDisabled;
    private Boolean resultAvailable;
    private Map<String, String> resultLinks;

    // Additive P4 (#99) device analysis state: bounded temporary exception and
    // reference marker selection (banner data is part of exception).
    private DeviceAnalysisException exception;
    private String referenceMarkerId;

    public DiagnosticRun() {
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getTool() {
        return tool;
    }

    public void setTool(String tool) {
        this.tool = tool;
    }

    public DiagnosticRunState getState() {
        return state;
    }

    public void setState(DiagnosticRunState state) {
        this.state = state;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(Instant startedAt) {
        this.startedAt = startedAt;
    }

    public Instant getEndsAt() {
        return endsAt;
    }

    public void setEndsAt(Instant endsAt) {
        this.endsAt = endsAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public void setFinishedAt(Instant finishedAt) {
        this.finishedAt = finishedAt;
    }

    public DiagnosticRunProgress getProgress() {
        return progress;
    }

    public void setProgress(DiagnosticRunProgress progress) {
        this.progress = progress != null ? progress : new DiagnosticRunProgress();
    }

    public AnalysisContext getContext() {
        return context;
    }

    public void setContext(AnalysisContext context) {
        this.context = context;
    }

    public DiagnosticRunOrigin getOrigin() {
        return origin;
    }

    public void setOrigin(DiagnosticRunOrigin origin) {
        this.origin = origin;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    public long getMaxDuration() {
        return maxDuration;
    }

    public void setMaxDuration(long maxDuration) {
        this.maxDuration = maxDuration;
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }

    public Map<String, Object> getResult() {
        return result;
    }

    public void setResult(Map<String, Object> result) {
        this.result = result;
    }

    public String getToolNameKey() {
        return toolNameKey;
    }

    public void setToolNameKey(String toolNameKey) {
        this.toolNameKey = toolNameKey;
    }

    public String getToolDescriptionKey() {
        return toolDescriptionKey;
    }

    public void setToolDescriptionKey(String toolDescriptionKey) {
        this.toolDescriptionKey = toolDescriptionKey;
    }

    public String getResultType() {
        return resultType;
    }

    public void setResultType(String resultType) {
        this.resultType = resultType;
    }

    public String getAvailability() {
        return availability;
    }

    public void setAvailability(String availability) {
        this.availability = availability;
    }

    public String getAvailabilityReason() {
        return availabilityReason;
    }

    public void setAvailabilityReason(String availabilityReason) {
        this.availabilityReason = availabilityReason;
    }

    public Boolean getEndSupported() {
        return endSupported;
    }

    public void setEndSupported(Boolean endSupported) {
        this.endSupported = endSupported;
    }

    public Boolean getCancelSupported() {
        return cancelSupported;
    }

    public void setCancelSupported(Boolean cancelSupported) {
        this.cancelSupported = cancelSupported;
    }

    public Boolean getAbortSupported() {
        return abortSupported;
    }

    public void setAbortSupported(Boolean abortSupported) {
        this.abortSupported = abortSupported;
    }

    public Boolean getRunsUntilDisabled() {
        return runsUntilDisabled;
    }

    public void setRunsUntilDisabled(Boolean runsUntilDisabled) {
        this.runsUntilDisabled = runsUntilDisabled;
    }

    public Boolean getResultAvailable() {
        return resultAvailable;
    }

    public void setResultAvailable(Boolean resultAvailable) {
        this.resultAvailable = resultAvailable;
    }

    public Map<String, String> getResultLinks() {
        return resultLinks;
    }

    public void setResultLinks(Map<String, String> resultLinks) {
        this.resultLinks = resultLinks;
    }

    public DeviceAnalysisException getException() {
        return exception;
    }

    public void setException(DeviceAnalysisException exception) {
        this.exception = exception;
    }

    public String getReferenceMarkerId() {
        return referenceMarkerId;
    }

    public void setReferenceMarkerId(String referenceMarkerId) {
        this.referenceMarkerId = referenceMarkerId;
    }
}
