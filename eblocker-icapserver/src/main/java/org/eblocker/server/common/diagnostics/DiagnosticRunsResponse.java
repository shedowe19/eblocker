package org.eblocker.server.common.diagnostics;

import java.util.ArrayList;
import java.util.List;

public class DiagnosticRunsResponse {

    private List<DiagnosticRun> active = new ArrayList<>();
    private List<DiagnosticRun> recent = new ArrayList<>();

    public DiagnosticRunsResponse() {
    }

    public DiagnosticRunsResponse(List<DiagnosticRun> active, List<DiagnosticRun> recent) {
        this.active = active != null ? active : new ArrayList<>();
        this.recent = recent != null ? recent : new ArrayList<>();
    }

    public List<DiagnosticRun> getActive() {
        return active;
    }

    public void setActive(List<DiagnosticRun> active) {
        this.active = active != null ? active : new ArrayList<>();
    }

    public List<DiagnosticRun> getRecent() {
        return recent;
    }

    public void setRecent(List<DiagnosticRun> recent) {
        this.recent = recent != null ? recent : new ArrayList<>();
    }
}
