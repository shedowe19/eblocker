package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.annotation.JsonFormat;
import org.eblocker.server.common.analysis.AnalysisContext;

import java.time.Instant;

public class DiagnosticRun {

    private String id;
    private String tool;
    private DiagnosticRunState state;
    private String deviceId;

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
}
