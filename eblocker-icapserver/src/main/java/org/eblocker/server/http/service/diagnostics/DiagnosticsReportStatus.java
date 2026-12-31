package org.eblocker.server.http.service.diagnostics;

public final class DiagnosticsReportStatus {
    private final String jobId;
    private final DiagnosticsProfile profile;
    private final DiagnosticsJobState state;
    private final String error;

    public DiagnosticsReportStatus(String jobId, DiagnosticsProfile profile, DiagnosticsJobState state, String error) {
        this.jobId = jobId;
        this.profile = profile;
        this.state = state;
        this.error = error;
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

    public String getError() {
        return error;
    }
}
