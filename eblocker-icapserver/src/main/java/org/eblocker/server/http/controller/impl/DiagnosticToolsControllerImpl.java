package org.eblocker.server.http.controller.impl;

import com.google.inject.Inject;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.eblocker.server.common.diagnostics.DiagnosticActor;
import org.eblocker.server.common.diagnostics.DiagnosticRun;
import org.eblocker.server.common.diagnostics.DiagnosticRunConflictException;
import org.eblocker.server.common.diagnostics.DiagnosticRunConflictResponse;
import org.eblocker.server.common.diagnostics.DiagnosticRunRequest;
import org.eblocker.server.common.diagnostics.DiagnosticRunService;
import org.eblocker.server.common.diagnostics.DiagnosticRunsResponse;
import org.eblocker.server.common.diagnostics.DiagnosticToolDescriptor;
import org.eblocker.server.common.diagnostics.DiagnosticToolRegistry;
import org.eblocker.server.common.session.Session;
import org.eblocker.server.common.session.SessionStore;
import org.eblocker.server.common.transaction.TransactionIdentifier;
import org.eblocker.server.http.controller.DiagnosticToolsController;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ForbiddenException;

import java.util.List;
import java.util.Map;

public class DiagnosticToolsControllerImpl implements DiagnosticToolsController {

    private static final String ERROR_INVALID_REQUEST = "adminconsole.diagnostics.error.invalidRequest";
    private static final String ERROR_INACTIVE = "adminconsole.developer.error.inactive";

    private final DeveloperModeService modeService;
    private final DiagnosticToolRegistry registry;
    private final DiagnosticRunService runService;
    private final SessionStore sessionStore;

    @Inject
    public DiagnosticToolsControllerImpl(DeveloperModeService modeService,
                                         DiagnosticToolRegistry registry,
                                         DiagnosticRunService runService,
                                         SessionStore sessionStore) {
        this.modeService = modeService;
        this.registry = registry;
        this.runService = runService;
        this.sessionStore = sessionStore;
    }

    @Override
    public List<DiagnosticToolDescriptor> getTools(Request request, Response response) {
        requireActive();
        return registry.getDescriptors();
    }

    @Override
    public DiagnosticRunsResponse getRuns(Request request, Response response) {
        requireActive();
        Map<String, String> query = request.getQueryStringMap();
        boolean activeOnly = query != null && "true".equalsIgnoreCase(query.get("active"));
        int limit = 0;
        if (query != null && query.get("limit") != null && !query.get("limit").trim().isEmpty()) {
            try {
                limit = Integer.parseInt(query.get("limit").trim());
            } catch (NumberFormatException e) {
                throw new BadRequestException(ERROR_INVALID_REQUEST, e);
            }
            if (limit <= 0) {
                throw new BadRequestException(ERROR_INVALID_REQUEST);
            }
        }
        return runService.listRuns(activeOnly, limit);
    }

    @Override
    public Object startRun(Request request, Response response) {
        requireActive();
        DiagnosticRunRequest runRequest = request.getBodyAs(DiagnosticRunRequest.class);
        if (runRequest == null) {
            throw new BadRequestException(ERROR_INVALID_REQUEST);
        }
        try {
            return runService.startRun(runRequest, resolveActor(request));
        } catch (DiagnosticRunConflictException e) {
            response.setResponseStatus(HttpResponseStatus.CONFLICT);
            return new DiagnosticRunConflictResponse(e.getMessage(), e.getActiveRunId(), e.getReason());
        }
    }

    @Override
    public DiagnosticRun getRun(Request request, Response response) {
        requireActive();
        return runService.getRun(request.getHeader("id"));
    }

    @Override
    public DiagnosticRun endRun(Request request, Response response) {
        requireActive();
        return runService.endRun(request.getHeader("id"), resolveActor(request));
    }

    @Override
    public DiagnosticRun cancelRun(Request request, Response response) {
        requireActive();
        return runService.cancelRun(request.getHeader("id"), resolveActor(request));
    }

    private void requireActive() {
        if (!modeService.isActive()) {
            throw new ForbiddenException(ERROR_INACTIVE);
        }
    }

    private DiagnosticActor resolveActor(Request request) {
        try {
            Object attachment = request.getAttachment("transactionIdentifier");
            if (attachment instanceof TransactionIdentifier && sessionStore != null) {
                Session session = sessionStore.getSession((TransactionIdentifier) attachment);
                if (session != null) {
                    String user = session.getUserId() != null ? "user:" + session.getUserId() : "admin";
                    return new DiagnosticActor(user, session.getShortId());
                }
            }
        } catch (RuntimeException ignored) {
            // Synthetic admin requests (or unknown devices) fall back to the app context actor.
        }
        return DiagnosticActor.adminconsole();
    }
}
