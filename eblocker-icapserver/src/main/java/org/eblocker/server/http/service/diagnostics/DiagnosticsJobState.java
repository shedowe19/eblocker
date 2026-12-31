package org.eblocker.server.http.service.diagnostics;

public enum DiagnosticsJobState {
    NOT_STARTED,
    RUNNING,
    FINISHED,
    FAILED,
    CANCELLED,
    EXPIRED
}
