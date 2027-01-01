package org.eblocker.server.common.analysis;

import java.util.Objects;

/**
 * Analysis playback marker from the shared context contract (#99). It is
 * accepted and validated by the context helper but only used by the device
 * analysis phase.
 */
public class AnalysisMarker {

    private String at;
    private String label;

    public AnalysisMarker() {
    }

    public AnalysisMarker(String at, String label) {
        this.at = at;
        this.label = label;
    }

    public String getAt() {
        return at;
    }

    public void setAt(String at) {
        this.at = at;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof AnalysisMarker)) {
            return false;
        }
        AnalysisMarker that = (AnalysisMarker) o;
        return Objects.equals(at, that.at)
                && Objects.equals(label, that.label);
    }

    @Override
    public int hashCode() {
        return Objects.hash(at, label);
    }
}
