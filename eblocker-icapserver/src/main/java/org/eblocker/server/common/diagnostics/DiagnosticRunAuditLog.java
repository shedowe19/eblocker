package org.eblocker.server.common.diagnostics;

import com.google.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Audit trail for diagnostic run lifecycle events. Only identifiers and the
 * admin actor are logged; run params, context, origin URLs and client IP
 * addresses never appear here.
 */
@Singleton
public class DiagnosticRunAuditLog {

    public static final String LOGGER_NAME = "AUDIT";
    private static final Logger AUDIT = LoggerFactory.getLogger(LOGGER_NAME);
    private static final int MAX_FIELD_LENGTH = 128;

    public void started(DiagnosticRun run, DiagnosticActor actor) {
        log("diagnostic_run_start", run, actor);
    }

    public void completed(DiagnosticRun run, DiagnosticActor actor) {
        log("diagnostic_run_end", run, actor);
    }

    public void cancelled(DiagnosticRun run, DiagnosticActor actor) {
        log("diagnostic_run_cancel", run, actor);
    }

    public void failed(DiagnosticRun run, DiagnosticActor actor) {
        log("diagnostic_run_failed", run, actor);
    }

    public void expired(DiagnosticRun run, DiagnosticActor actor) {
        log("diagnostic_run_expire", run, actor);
    }

    public void interrupted(DiagnosticRun run, DiagnosticActor actor) {
        log("diagnostic_run_interrupt", run, actor);
    }

    public void marker(DiagnosticRun run, DiagnosticActor actor) {
        log("diagnostic_run_marker", run, actor);
    }

    public void probe(DiagnosticRun run, DiagnosticActor actor) {
        log("diagnostic_run_probe", run, actor);
    }

    public void returned(DiagnosticRun run, DiagnosticActor actor) {
        log("diagnostic_run_return", run, actor);
    }

    public void markerRenamed(DiagnosticRun run, DiagnosticActor actor) {
        log("diagnostic_run_marker_rename", run, actor);
    }

    public void markerRemoved(DiagnosticRun run, DiagnosticActor actor) {
        log("diagnostic_run_marker_remove", run, actor);
    }

    public void markerReference(DiagnosticRun run, DiagnosticActor actor) {
        log("diagnostic_run_marker_reference", run, actor);
    }

    public void exceptionCreated(DiagnosticRun run, DiagnosticActor actor) {
        log("diagnostic_run_exception_create", run, actor);
    }

    public void exceptionEnded(DiagnosticRun run, DiagnosticActor actor) {
        log("diagnostic_run_exception_end", run, actor);
    }

    public void exceptionExpired(DiagnosticRun run, DiagnosticActor actor) {
        log("diagnostic_run_exception_expire", run, actor);
    }

    public void deleted(DiagnosticRun run, DiagnosticActor actor) {
        log("diagnostic_run_delete", run, actor);
    }

    private void log(String event, DiagnosticRun run, DiagnosticActor actor) {
        if (run == null) {
            return;
        }
        String adminUser = actor != null ? actor.getUser() : null;
        String adminSession = actor != null ? actor.getSession() : null;
        AUDIT.info("event={} runId={} tool={} deviceId={} adminUser={} adminSession={} state={}",
                event,
                clean(run.getId()),
                clean(run.getTool()),
                clean(run.getDeviceId()),
                clean(adminUser),
                clean(adminSession),
                run.getState() != null ? run.getState().name() : "UNKNOWN");
    }

    static String clean(String value) {
        if (value == null) {
            return "-";
        }
        StringBuilder result = new StringBuilder(Math.min(value.length(), MAX_FIELD_LENGTH));
        for (int i = 0; i < value.length() && result.length() < MAX_FIELD_LENGTH; i++) {
            char c = value.charAt(i);
            boolean allowed = (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '.' || c == '_' || c == '-' || c == ':' || c == '@' || c == '/';
            result.append(allowed ? c : '_');
        }
        return result.length() == 0 ? "-" : result.toString();
    }
}
