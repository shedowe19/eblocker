package org.eblocker.server.http.service.diagnostics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class PreviewResponse {
    private final String jobId;
    private final DiagnosticsProfile profile;
    private final DiagnosticsJobState state;
    private final long sizeBytes;
    private final int fileCount;
    private final DiagnosticsManifest manifest;
    private final List<PreviewSnippet> snippets;
    private final List<String> warnings;

    public PreviewResponse(String jobId, DiagnosticsProfile profile, DiagnosticsJobState state,
                           long sizeBytes, int fileCount, DiagnosticsManifest manifest,
                           List<PreviewSnippet> snippets, List<String> warnings) {
        this.jobId = jobId;
        this.profile = profile;
        this.state = state;
        this.sizeBytes = sizeBytes;
        this.fileCount = fileCount;
        this.manifest = manifest;
        this.snippets = snippets == null ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(snippets));
        this.warnings = warnings == null ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(warnings));
    }

    public String getJobId() {
        return jobId;
    }

    public DiagnosticsProfile getProfile() {
        return profile;
    }

    public DiagnosticsJobState getState() {
        return state;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public int getFileCount() {
        return fileCount;
    }

    public DiagnosticsManifest getManifest() {
        return manifest;
    }

    public List<PreviewSnippet> getSnippets() {
        return snippets;
    }

    public List<String> getWarnings() {
        return warnings;
    }
}
