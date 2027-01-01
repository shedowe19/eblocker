package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Descriptive before/after comparison for a DEVICE_ANALYSIS run, split at
 * exception activation or the reference marker. Deliberately not a causal
 * proof; includes insufficient-data and missing-source markers.
 */
public class DeviceAnalysisComparisonResponse {

    private String runId;
    private boolean available;
    private String reason;
    private String reasonKey;
    private Map<String, Object> split;
    private Map<String, Object> before;
    private Map<String, Object> during;
    private Map<String, Object> metrics = new LinkedHashMap<>();
    private boolean insufficientData;
    private String insufficientDataKey;
    private List<Map<String, Object>> missing = new ArrayList<>();
    private int dropped;
    private List<DeviceAnalysisSource> sources = new ArrayList<>();
    private boolean descriptiveOnly = true;
    private String caveatKey;
    private DiagnosticRunMarker referenceMarker;
    private DeviceAnalysisException exception;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant generatedAt;

    public String getRunId() { return runId; }
    public void setRunId(String runId) { this.runId = runId; }
    public boolean isAvailable() { return available; }
    public void setAvailable(boolean available) { this.available = available; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getReasonKey() { return reasonKey; }
    public void setReasonKey(String reasonKey) { this.reasonKey = reasonKey; }
    public Map<String, Object> getSplit() { return split; }
    public void setSplit(Map<String, Object> split) { this.split = split; }
    public Map<String, Object> getBefore() { return before; }
    public void setBefore(Map<String, Object> before) { this.before = before; }
    public Map<String, Object> getDuring() { return during; }
    public void setDuring(Map<String, Object> during) { this.during = during; }
    public Map<String, Object> getMetrics() { return metrics; }
    public void setMetrics(Map<String, Object> metrics) { this.metrics = metrics; }
    public boolean isInsufficientData() { return insufficientData; }
    public void setInsufficientData(boolean insufficientData) { this.insufficientData = insufficientData; }
    public String getInsufficientDataKey() { return insufficientDataKey; }
    public void setInsufficientDataKey(String insufficientDataKey) { this.insufficientDataKey = insufficientDataKey; }
    public List<Map<String, Object>> getMissing() { return missing; }
    public void setMissing(List<Map<String, Object>> missing) { this.missing = missing; }
    public int getDropped() { return dropped; }
    public void setDropped(int dropped) { this.dropped = dropped; }
    public List<DeviceAnalysisSource> getSources() { return sources; }
    public void setSources(List<DeviceAnalysisSource> sources) { this.sources = sources; }
    public boolean isDescriptiveOnly() { return descriptiveOnly; }
    public void setDescriptiveOnly(boolean descriptiveOnly) { this.descriptiveOnly = descriptiveOnly; }
    public String getCaveatKey() { return caveatKey; }
    public void setCaveatKey(String caveatKey) { this.caveatKey = caveatKey; }
    public DiagnosticRunMarker getReferenceMarker() { return referenceMarker; }
    public void setReferenceMarker(DiagnosticRunMarker referenceMarker) { this.referenceMarker = referenceMarker; }
    public DeviceAnalysisException getException() { return exception; }
    public void setException(DeviceAnalysisException exception) { this.exception = exception; }
    public Instant getGeneratedAt() { return generatedAt; }
    public void setGeneratedAt(Instant generatedAt) { this.generatedAt = generatedAt; }
}
