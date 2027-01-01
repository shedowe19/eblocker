package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.annotation.JsonFormat;
import org.eblocker.server.common.recorder.DeviceEventStageAvailability;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Summary of a DEVICE_ANALYSIS run: per-stage counts, first error/abort/block
 * after the reference marker, missing measurement sources and dropped count.
 */
public class DeviceAnalysisSummary {

    private String runId;
    private String state;
    private String deviceId;
    private int eventCount;
    private int dropped;
    private Map<String, Integer> countsByStage = new LinkedHashMap<>();
    private List<DeviceAnalysisSource> sources = new ArrayList<>();
    private List<DeviceEventStageAvailability> availability = new ArrayList<>();
    private List<DiagnosticRunMarker> markers = new ArrayList<>();
    private String referenceMarkerId;
    private DiagnosticRunMarker referenceMarker;
    private DeviceAnalysisException exception;
    private Map<String, Object> firstErrorAfterMarker;
    private Map<String, Object> firstBlockAfterMarker;
    private Map<String, Object> firstIssueAfterMarker;
    private boolean noMeasurement;
    private String noMeasurementKey;
    private boolean preRollSupported;
    private String preRollReason;
    private long preRollSeconds;
    private int preRollMaxEvents;
    private int preRollEventCount;
    private int preRollDropped;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant generatedAt;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant expiresAt;

    public String getRunId() { return runId; }
    public void setRunId(String runId) { this.runId = runId; }
    public String getState() { return state; }
    public void setState(String state) { this.state = state; }
    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }
    public int getEventCount() { return eventCount; }
    public void setEventCount(int eventCount) { this.eventCount = eventCount; }
    public int getDropped() { return dropped; }
    public void setDropped(int dropped) { this.dropped = dropped; }
    public Map<String, Integer> getCountsByStage() { return countsByStage; }
    public void setCountsByStage(Map<String, Integer> countsByStage) { this.countsByStage = countsByStage; }
    public List<DeviceAnalysisSource> getSources() { return sources; }
    public void setSources(List<DeviceAnalysisSource> sources) { this.sources = sources; }
    public List<DeviceEventStageAvailability> getAvailability() { return availability; }
    public void setAvailability(List<DeviceEventStageAvailability> availability) { this.availability = availability; }
    public List<DiagnosticRunMarker> getMarkers() { return markers; }
    public void setMarkers(List<DiagnosticRunMarker> markers) { this.markers = markers; }
    public String getReferenceMarkerId() { return referenceMarkerId; }
    public void setReferenceMarkerId(String referenceMarkerId) { this.referenceMarkerId = referenceMarkerId; }
    public DiagnosticRunMarker getReferenceMarker() { return referenceMarker; }
    public void setReferenceMarker(DiagnosticRunMarker referenceMarker) { this.referenceMarker = referenceMarker; }
    public DeviceAnalysisException getException() { return exception; }
    public void setException(DeviceAnalysisException exception) { this.exception = exception; }
    public Map<String, Object> getFirstErrorAfterMarker() { return firstErrorAfterMarker; }
    public void setFirstErrorAfterMarker(Map<String, Object> firstErrorAfterMarker) { this.firstErrorAfterMarker = firstErrorAfterMarker; }
    public Map<String, Object> getFirstBlockAfterMarker() { return firstBlockAfterMarker; }
    public void setFirstBlockAfterMarker(Map<String, Object> firstBlockAfterMarker) { this.firstBlockAfterMarker = firstBlockAfterMarker; }
    public Map<String, Object> getFirstIssueAfterMarker() { return firstIssueAfterMarker; }
    public void setFirstIssueAfterMarker(Map<String, Object> firstIssueAfterMarker) { this.firstIssueAfterMarker = firstIssueAfterMarker; }
    public boolean isNoMeasurement() { return noMeasurement; }
    public void setNoMeasurement(boolean noMeasurement) { this.noMeasurement = noMeasurement; }
    public String getNoMeasurementKey() { return noMeasurementKey; }
    public void setNoMeasurementKey(String noMeasurementKey) { this.noMeasurementKey = noMeasurementKey; }
    public boolean isPreRollSupported() { return preRollSupported; }
    public void setPreRollSupported(boolean preRollSupported) { this.preRollSupported = preRollSupported; }
    public String getPreRollReason() { return preRollReason; }
    public void setPreRollReason(String preRollReason) { this.preRollReason = preRollReason; }
    public long getPreRollSeconds() { return preRollSeconds; }
    public void setPreRollSeconds(long preRollSeconds) { this.preRollSeconds = preRollSeconds; }
    public int getPreRollMaxEvents() { return preRollMaxEvents; }
    public void setPreRollMaxEvents(int preRollMaxEvents) { this.preRollMaxEvents = preRollMaxEvents; }
    public int getPreRollEventCount() { return preRollEventCount; }
    public void setPreRollEventCount(int preRollEventCount) { this.preRollEventCount = preRollEventCount; }
    public int getPreRollDropped() { return preRollDropped; }
    public void setPreRollDropped(int preRollDropped) { this.preRollDropped = preRollDropped; }
    public Instant getGeneratedAt() { return generatedAt; }
    public void setGeneratedAt(Instant generatedAt) { this.generatedAt = generatedAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
}
