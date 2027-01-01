package org.eblocker.server.common.diagnostics;

public enum DiagnosticRunState {
    PENDING,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED,
    EXPIRED,
    INTERRUPTED;

    public boolean isActive() {
        return this == PENDING || this == RUNNING;
    }

    public boolean isTerminal() {
        return !isActive();
    }
}
