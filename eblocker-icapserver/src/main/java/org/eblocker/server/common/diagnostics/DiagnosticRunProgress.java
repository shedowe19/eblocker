package org.eblocker.server.common.diagnostics;

public class DiagnosticRunProgress {

    private int events;
    private int dropped;

    public DiagnosticRunProgress() {
    }

    public DiagnosticRunProgress(int events, int dropped) {
        this.events = events;
        this.dropped = dropped;
    }

    public int getEvents() {
        return events;
    }

    public void setEvents(int events) {
        this.events = events;
    }

    public int getDropped() {
        return dropped;
    }

    public void setDropped(int dropped) {
        this.dropped = dropped;
    }
}
