package org.eblocker.server.common.tor;

import java.time.Clock;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Cancellation/timeout control shared by the TOR_PROBE runner and the
 * probe/strict-abort execution. Callbacks from the run lifecycle only set
 * flags; the worker thread observes them and performs bounded work/restore.
 */
public final class ProbeControl {

    private final Clock clock;
    private final long deadlineEpochMillis;
    private final AtomicBoolean aborted = new AtomicBoolean(false);
    private final AtomicBoolean timedOut = new AtomicBoolean(false);
    private volatile String abortReason;

    public ProbeControl(Clock clock, long deadlineEpochMillis) {
        this.clock = clock;
        this.deadlineEpochMillis = deadlineEpochMillis;
    }

    public void requestAbort(String reason) {
        if (abortReason == null) {
            abortReason = reason != null ? reason : "cancel";
        }
        aborted.set(true);
    }

    public boolean isAborted() {
        return aborted.get();
    }

    public String getAbortReason() {
        return abortReason;
    }

    public boolean isTimedOut() {
        if (timedOut.get()) {
            return true;
        }
        if (clock.millis() >= deadlineEpochMillis) {
            timedOut.set(true);
            return true;
        }
        return false;
    }

    public void markTimedOut() {
        timedOut.set(true);
    }

    public boolean shouldStop() {
        return isAborted() || isTimedOut();
    }

    public String stopReason() {
        if (isAborted()) {
            return "aborted";
        }
        if (isTimedOut()) {
            return "timeout";
        }
        return null;
    }

    public long remainingMillis() {
        long remaining = deadlineEpochMillis - clock.millis();
        return Math.max(0L, remaining);
    }
}
