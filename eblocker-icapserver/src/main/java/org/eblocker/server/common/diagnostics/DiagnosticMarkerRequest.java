package org.eblocker.server.common.diagnostics;

/**
 * Request body for creating a playback marker: {@code {at?, label?}}.
 */
public class DiagnosticMarkerRequest {

    private String at;
    private String label;

    public DiagnosticMarkerRequest() {
    }

    public DiagnosticMarkerRequest(String at, String label) {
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
}
