package org.eblocker.server.common.diagnostics;

import java.util.ArrayList;
import java.util.List;

public class DiagnosticMarkersResponse {

    private DiagnosticRun run;
    private List<DiagnosticRunMarker> markers = new ArrayList<>();

    public DiagnosticMarkersResponse() {
    }

    public DiagnosticMarkersResponse(DiagnosticRun run, List<DiagnosticRunMarker> markers) {
        this.run = run;
        this.markers = markers != null ? new ArrayList<>(markers) : new ArrayList<>();
    }

    public DiagnosticRun getRun() {
        return run;
    }

    public void setRun(DiagnosticRun run) {
        this.run = run;
    }

    public List<DiagnosticRunMarker> getMarkers() {
        return markers;
    }

    public void setMarkers(List<DiagnosticRunMarker> markers) {
        this.markers = markers != null ? new ArrayList<>(markers) : new ArrayList<>();
    }
}
