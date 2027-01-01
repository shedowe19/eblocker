package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.annotation.JsonFormat;
import org.eblocker.server.common.analysis.AnalysisContext;
import org.eblocker.server.common.recorder.DeviceEventStageAvailability;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Grouped "Vorgaenge" timeline response for
 * {@code GET /runs/{id}/timeline}. Groups events by device + domain + time
 * proximity (default 2 s), ordered by seq/ts; facts only, no cause verdicts.
 */
public class DeviceAnalysisTimelineResponse {

    private String runId;
    private String tool;
    private String state;
    private String deviceId;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant startedAt;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant endsAt;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant finishedAt;

    private AnalysisContext context;
    private DiagnosticRunProgress progress;
    private DeviceAnalysisException exception;
    private List<DiagnosticRunMarker> markers = new ArrayList<>();
    private String referenceMarkerId;
    private DeviceAnalysisSummary summary;
    private List<DeviceEventStageAvailability> availability = new ArrayList<>();
    private int dropped;
    private long proximityMs;
    private List<Object> timeline = new ArrayList<>();
    private List<Object> groups = new ArrayList<>();

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant generatedAt;

    public String getRunId() { return runId; }
    public void setRunId(String runId) { this.runId = runId; }
    public String getTool() { return tool; }
    public void setTool(String tool) { this.tool = tool; }
    public String getState() { return state; }
    public void setState(String state) { this.state = state; }
    public String getDeviceId() { return deviceId; }
    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }
    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }
    public Instant getEndsAt() { return endsAt; }
    public void setEndsAt(Instant endsAt) { this.endsAt = endsAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public void setFinishedAt(Instant finishedAt) { this.finishedAt = finishedAt; }
    public AnalysisContext getContext() { return context; }
    public void setContext(AnalysisContext context) { this.context = context; }
    public DiagnosticRunProgress getProgress() { return progress; }
    public void setProgress(DiagnosticRunProgress progress) { this.progress = progress; }
    public DeviceAnalysisException getException() { return exception; }
    public void setException(DeviceAnalysisException exception) { this.exception = exception; }
    public List<DiagnosticRunMarker> getMarkers() { return markers; }
    public void setMarkers(List<DiagnosticRunMarker> markers) { this.markers = markers; }
    public String getReferenceMarkerId() { return referenceMarkerId; }
    public void setReferenceMarkerId(String referenceMarkerId) { this.referenceMarkerId = referenceMarkerId; }
    public DeviceAnalysisSummary getSummary() { return summary; }
    public void setSummary(DeviceAnalysisSummary summary) { this.summary = summary; }
    public List<DeviceEventStageAvailability> getAvailability() { return availability; }
    public void setAvailability(List<DeviceEventStageAvailability> availability) { this.availability = availability; }
    public int getDropped() { return dropped; }
    public void setDropped(int dropped) { this.dropped = dropped; }
    public long getProximityMs() { return proximityMs; }
    public void setProximityMs(long proximityMs) { this.proximityMs = proximityMs; }
    public List<Object> getTimeline() { return timeline; }
    public void setTimeline(List<Object> timeline) { this.timeline = timeline; }
    public List<Object> getGroups() { return groups; }
    public void setGroups(List<Object> groups) { this.groups = groups; }
    public Instant getGeneratedAt() { return generatedAt; }
    public void setGeneratedAt(Instant generatedAt) { this.generatedAt = generatedAt; }
}
