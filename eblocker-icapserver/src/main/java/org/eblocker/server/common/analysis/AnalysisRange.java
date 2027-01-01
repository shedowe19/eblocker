package org.eblocker.server.common.analysis;

import java.util.Objects;

/**
 * Requested analysis range: either a preset or an explicit from/to pair.
 */
public class AnalysisRange {

    private String from;
    private String to;
    private String preset;

    public AnalysisRange() {
    }

    public AnalysisRange(String from, String to, String preset) {
        this.from = from;
        this.to = to;
        this.preset = preset;
    }

    public String getFrom() {
        return from;
    }

    public void setFrom(String from) {
        this.from = from;
    }

    public String getTo() {
        return to;
    }

    public void setTo(String to) {
        this.to = to;
    }

    public String getPreset() {
        return preset;
    }

    public void setPreset(String preset) {
        this.preset = preset;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof AnalysisRange)) {
            return false;
        }
        AnalysisRange that = (AnalysisRange) o;
        return Objects.equals(from, that.from)
                && Objects.equals(to, that.to)
                && Objects.equals(preset, that.preset);
    }

    @Override
    public int hashCode() {
        return Objects.hash(from, to, preset);
    }
}
