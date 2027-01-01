package org.eblocker.server.common.diagnostics;

import org.eblocker.server.http.service.DiagnosticsReportService;
import org.eblocker.server.http.service.diagnostics.DiagnosticsJobState;
import org.eblocker.server.http.service.diagnostics.DiagnosticsProfile;
import org.eblocker.server.http.service.diagnostics.DiagnosticsReportStatus;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ConflictException;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * P2 (#98) runs for the existing diagnostics report service: start, status
 * polling, download link exposure and safe job-scoped cancel.
 */
class DoctorReportToolRunner implements DiagnosticToolRunnerV2 {

    static final String STATUS_PATH = "/api/adminconsole/diagnostics/report";
    static final String PREVIEW_PATH = "/api/adminconsole/diagnostics/preview";
    static final String DOWNLOAD_PATH = "/api/adminconsole/diagnostics/download";

    private final DiagnosticRunService runService;
    private final DiagnosticsReportService reportService;
    private final ConcurrentHashMap<String, ReportSession> sessions = new ConcurrentHashMap<>();

    DoctorReportToolRunner(DiagnosticRunService runService,
                           DiagnosticsReportService reportService) {
        this.runService = runService;
        this.reportService = reportService;
    }

    @Override
    public void onStartWithParams(DiagnosticRun run, Map<String, Object> params) {
        Object profileValue = params == null ? null : params.get(DiagnosticToolParams.PROFILE);
        DiagnosticsProfile profile;
        if (profileValue == null) {
            profile = DiagnosticsProfile.getDefault();
        } else {
            if (!(profileValue instanceof String)) {
                throw new BadRequestException(DiagnosticRunService.ERROR_INVALID_PARAMS);
            }
            profile = DiagnosticsProfile.parseOrNull((String) profileValue);
            if (profile == null) {
                throw new BadRequestException(DiagnosticRunService.ERROR_INVALID_PARAMS);
            }
        }
        DiagnosticsReportStatus existing = reportService.getStatus();
        if (existing != null && existing.getState() == DiagnosticsJobState.RUNNING) {
            throw new DiagnosticRunConflictException(DiagnosticRunService.ERROR_CONFLICT_REPORT, null,
                    "diagnosticsReport");
        }
        DiagnosticsReportStatus started;
        try {
            started = reportService.startGeneration(profile);
        } catch (IOException e) {
            throw new IllegalStateException("Could not start diagnostics report", e);
        } catch (ConflictException e) {
            throw new DiagnosticRunConflictException(DiagnosticRunService.ERROR_CONFLICT_REPORT, null,
                    "diagnosticsReport");
        }
        if (started == null || started.getJobId() == null) {
            throw new IllegalStateException("Diagnostics report did not return a job id");
        }
        ReportSession session = new ReportSession(started.getJobId(), profile);
        sessions.put(run.getId(), session);
        Map<String, Object> result = result(session, started);
        run.setResult(result);
        run.setResultLinks(links(session.jobId, false));
        run.setResultAvailable(true);
    }

    @Override
    public void onSync(DiagnosticRun run, DiagnosticRunControl control) {
        ReportSession session = sessions.get(run.getId());
        if (session == null) {
            return;
        }
        DiagnosticsReportStatus status = reportService.getStatus();
        if (status == null || status.getJobId() == null || !status.getJobId().equals(session.jobId)) {
            sessions.remove(run.getId(), session);
            control.fail(DiagnosticRunService.ERROR_FAILED,
                    lostResult(session), links(session.jobId, false));
            return;
        }
        DiagnosticsJobState state = status.getState();
        if (state == DiagnosticsJobState.RUNNING) {
            Map<String, Object> result = result(session, status);
            Map<String, String> links = links(session.jobId, false);
            if (!Objects.equals(run.getResult(), result) || !Objects.equals(run.getResultLinks(), links)) {
                control.updateResult(result, links);
            }
            return;
        }
        sessions.remove(run.getId(), session);
        switch (state) {
            case FINISHED:
                control.complete(result(session, status), links(session.jobId, true));
                break;
            case FAILED:
                control.fail(DiagnosticRunService.ERROR_FAILED, result(session, status),
                        links(session.jobId, false));
                break;
            case CANCELLED:
                control.cancel(result(session, status), links(session.jobId, false));
                break;
            case EXPIRED:
                control.expire(result(session, status), links(session.jobId, false));
                break;
            default:
                control.fail(DiagnosticRunService.ERROR_FAILED, lostResult(session),
                        links(session.jobId, false));
                break;
        }
    }

    @Override
    public void onEnd(DiagnosticRun run) {
        ReportSession session = sessions.remove(run.getId());
        if (session == null) {
            return;
        }
        DiagnosticsReportStatus status = reportService.getStatus();
        boolean matches = status != null && session.jobId.equals(status.getJobId());
        boolean wasRunning = matches && status.getState() == DiagnosticsJobState.RUNNING;
        boolean finished = matches && status.getState() == DiagnosticsJobState.FINISHED;
        if (wasRunning) {
            reportService.cancelIfJob(session.jobId);
        }
        Map<String, Object> result = matches ? result(session, status)
                : lostResult(session);
        if (wasRunning) {
            result.put("state", DiagnosticsJobState.CANCELLED.name());
            result.put("aborted", true);
            result.put("incomplete", true);
        }
        run.setResult(merge(run.getResult(), result));
        run.setResultLinks(links(session.jobId, finished));
        run.setResultAvailable(true);
    }

    @Override
    public void onCancel(DiagnosticRun run) {
        ReportSession session = sessions.remove(run.getId());
        if (session == null) {
            return;
        }
        reportService.cancelIfJob(session.jobId);
        Map<String, Object> result = base(session);
        result.put("state", DiagnosticsJobState.CANCELLED.name());
        result.put("aborted", true);
        result.put("incomplete", true);
        run.setResult(merge(run.getResult(), result));
        run.setResultLinks(links(session.jobId, false));
        run.setResultAvailable(true);
    }

    @Override
    public void onExpire(DiagnosticRun run) {
        ReportSession session = sessions.remove(run.getId());
        if (session == null) {
            return;
        }
        reportService.cancelIfJob(session.jobId);
        Map<String, Object> result = base(session);
        result.put("state", DiagnosticsJobState.EXPIRED.name());
        result.put("aborted", true);
        result.put("incomplete", true);
        run.setResult(merge(run.getResult(), result));
        run.setResultLinks(links(session.jobId, false));
        run.setResultAvailable(true);
    }

    private static Map<String, Object> base(ReportSession session) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("jobId", session.jobId);
        result.put("profile", session.profile.name());
        return result;
    }

    private static Map<String, Object> result(ReportSession session, DiagnosticsReportStatus status) {
        Map<String, Object> result = base(session);
        result.put("state", status.getState() != null ? status.getState().name() : null);
        result.put("downloadAvailable", status.getState() == DiagnosticsJobState.FINISHED);
        if (status.getError() != null) {
            result.put("reportError", status.getError());
        }
        return result;
    }

    private static Map<String, Object> lostResult(ReportSession session) {
        Map<String, Object> result = base(session);
        result.put("state", "UNAVAILABLE");
        result.put("downloadAvailable", false);
        return result;
    }

    private static Map<String, String> links(String jobId, boolean downloadAvailable) {
        Map<String, String> links = new LinkedHashMap<>();
        links.put("status", STATUS_PATH);
        links.put("preview", PREVIEW_PATH);
        if (downloadAvailable) {
            links.put("download", DOWNLOAD_PATH + "?jobId=" + jobId);
        }
        return links;
    }

    private static Map<String, Object> merge(Map<String, Object> existing, Map<String, Object> update) {
        Map<String, Object> merged = new LinkedHashMap<>();
        if (existing != null) {
            merged.putAll(existing);
        }
        merged.putAll(update);
        return merged;
    }

    private static final class ReportSession {
        private final String jobId;
        private final DiagnosticsProfile profile;

        private ReportSession(String jobId, DiagnosticsProfile profile) {
            this.jobId = jobId;
            this.profile = profile;
        }
    }
}
