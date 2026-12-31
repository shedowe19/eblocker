package org.eblocker.server.http.service.diagnostics;

public final class WithheldEntry {
    private final String sectionId;
    private final String entryPath;
    private final String reason;

    public WithheldEntry(String sectionId, String entryPath, String reason) {
        this.sectionId = sectionId;
        this.entryPath = entryPath;
        this.reason = reason;
    }

    public String getSectionId() {
        return sectionId;
    }

    public String getEntryPath() {
        return entryPath;
    }

    public String getReason() {
        return reason;
    }
}
