package org.eblocker.server.common.diagnostics;

import java.util.Map;

/**
 * Parameter-aware extension of {@link DiagnosticToolRunner} used by tools with
 * real execution/state backing (P2, #98). It is a separate sub-interface so
 * existing P0 runners keep receiving the plain {@code onStart(run)} callback.
 */
public interface DiagnosticToolRunnerV2 extends DiagnosticToolRunner {

    /**
     * Starts the tool execution using the validated request params. Called
     * while the run service lock is held, so implementations must only
     * schedule work and must not call back into the run service synchronously.
     */
    void onStartWithParams(DiagnosticRun run, Map<String, Object> params);

    /**
     * Polls non-blocking in-memory state while the run service lock is held
     * (read/list/maintenance). Implementations use {@code control} to finish
     * or update the run; they must not block or perform process I/O.
     */
    default void onSync(DiagnosticRun run, DiagnosticRunControl control) {
    }
}
