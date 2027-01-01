package org.eblocker.server.common.diagnostics;

import java.util.Map;

/**
 * Two-phase tool start extension: the run service creates a PENDING run,
 * arms capture/pre-roll where supported, then asks the runner to prepare the
 * tool asynchronously (a short capture-arming handoff, typically milliseconds
 * in production; deterministic tests may hold it). The run transitions to
 * RUNNING only after {@link PreparationControl#complete()} is invoked (or
 * fails on {@link PreparationControl#fail(String)} or the bounded preparing
 * timeout). Ending a PENDING run cancels the handoff and discards pre-roll.
 */
public interface PreparableDiagnosticToolRunner extends DiagnosticToolRunner {

    /**
     * Called while the run service lock is held. Implementations must not
     * block; they schedule preparation and report completion asynchronously.
     */
    void onPrepare(DiagnosticRun run, Map<String, Object> params, PreparationControl preparation);

    interface PreparationControl {
        void complete();

        void fail(String errorKey);
    }
}
