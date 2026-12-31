package org.eblocker.server.common.diagnostics;

/**
 * Hook for tool-specific run resources. Later phases register a runner per
 * tool id; the P0 skeleton uses no-op implementations.
 */
public interface DiagnosticToolRunner {

    default void onStart(DiagnosticRun run) {
    }

    default void onEnd(DiagnosticRun run) {
    }

    default void onCancel(DiagnosticRun run) {
    }

    default void onExpire(DiagnosticRun run) {
    }

    default void onInterrupt(DiagnosticRun run) {
    }
}
