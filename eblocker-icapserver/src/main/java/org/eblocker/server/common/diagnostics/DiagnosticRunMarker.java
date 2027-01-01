package org.eblocker.server.common.diagnostics;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;
import java.util.Objects;

/**
 * Playback marker stored under {@code analysis:run:{id}:markers}. Markers
 * carry only a timestamp and an optional user label; they never contain
 * domains, URLs or other traffic content.
 */
public class DiagnosticRunMarker {

    private String id;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant at;

    private String label;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private Instant createdAt;

    /**
     * Computed on read: marker used as the comparison/reference split
     * (first marker by time unless another marker was selected).
     */
    private Boolean reference;

    public DiagnosticRunMarker() {
    }

    public DiagnosticRunMarker(String id, Instant at, String label, Instant createdAt) {
        this.id = id;
        this.at = at;
        this.label = label;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public Instant getAt() {
        return at;
    }

    public void setAt(Instant at) {
        this.at = at;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Boolean getReference() {
        return reference;
    }

    public void setReference(Boolean reference) {
        this.reference = reference;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof DiagnosticRunMarker)) {
            return false;
        }
        DiagnosticRunMarker that = (DiagnosticRunMarker) o;
        return Objects.equals(id, that.id)
                && Objects.equals(at, that.at)
                && Objects.equals(label, that.label)
                && Objects.equals(createdAt, that.createdAt);

    }

    @Override
    public int hashCode() {
        return Objects.hash(id, at, label, createdAt);
    }
}
