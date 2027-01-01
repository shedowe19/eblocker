package org.eblocker.server.common.analysis;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;
import java.util.Objects;

/**
 * Availability descriptor for one data source included in an analysis response.
 */
public class AnalysisSource {

    public static final String STATUS_MEASURED = "measured";
    public static final String STATUS_MISSING = "missing";

    private String id;
    private String status;
    private String reason;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant captureStart;

    public AnalysisSource() {
    }

    public AnalysisSource(String id, String status, String reason, Instant captureStart) {
        this.id = id;
        this.status = status;
        this.reason = reason;
        this.captureStart = captureStart;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public Instant getCaptureStart() {
        return captureStart;
    }

    public void setCaptureStart(Instant captureStart) {
        this.captureStart = captureStart;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof AnalysisSource)) {
            return false;
        }
        AnalysisSource that = (AnalysisSource) o;
        return Objects.equals(id, that.id)
                && Objects.equals(status, that.status)
                && Objects.equals(reason, that.reason)
                && Objects.equals(captureStart, that.captureStart);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, status, reason, captureStart);
    }
}
