package org.eblocker.server.common.diagnostics;

/**
 * Request payload for {@code POST /runs/{id}/exceptions}.
 */
public class DeviceAnalysisExceptionRequest {

    private String target;
    private long eventSeq;
    private long durationSeconds = 300L;

    public DeviceAnalysisExceptionRequest() {
    }

    public DeviceAnalysisExceptionRequest(String target, long eventSeq, long durationSeconds) {
        this.target = target;
        this.eventSeq = eventSeq;
        this.durationSeconds = durationSeconds;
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

    public long getDurationSeconds() {
        return durationSeconds;
    }

    public void setDurationSeconds(long durationSeconds) {
        this.durationSeconds = durationSeconds;
    }
}
