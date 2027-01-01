package org.eblocker.server.common.diagnostics;

import java.util.ArrayList;
import java.util.List;

public class DiagnosticAuditResponse {

    private List<DiagnosticAuditEntry> entries = new ArrayList<>();

    public DiagnosticAuditResponse() {
    }

    public DiagnosticAuditResponse(List<DiagnosticAuditEntry> entries) {
        setEntries(entries);
    }

    public List<DiagnosticAuditEntry> getEntries() {
        return entries;
    }

    public void setEntries(List<DiagnosticAuditEntry> entries) {
        this.entries = entries != null ? new ArrayList<>(entries) : new ArrayList<>();
    }
}
