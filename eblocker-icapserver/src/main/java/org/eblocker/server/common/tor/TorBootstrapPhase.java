package org.eblocker.server.common.tor;

/**
 * Parsed {@code GETINFO status/bootstrap-phase} value.
 */
public final class TorBootstrapPhase {

    private final String raw;
    private final String tag;
    private final Integer percentage;
    private final String summary;
    private final String warning;

    public TorBootstrapPhase(String raw, String tag, Integer percentage, String summary, String warning) {
        this.raw = raw;
        this.tag = tag;
        this.percentage = percentage;
        this.summary = summary;
        this.warning = warning;
    }

    public String getRaw() {
        return raw;
    }

    public String getTag() {
        return tag;
    }

    public Integer getPercentage() {
        return percentage;
    }

    public String getSummary() {
        return summary;
    }

    public String getWarning() {
        return warning;
    }
}
