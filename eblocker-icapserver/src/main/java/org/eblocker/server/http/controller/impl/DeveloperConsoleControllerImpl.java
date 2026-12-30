package org.eblocker.server.http.controller.impl;

import com.google.inject.Inject;
import org.eblocker.server.common.developer.DeveloperConsoleTicket;
import org.eblocker.server.http.controller.DeveloperConsoleController;
import org.eblocker.server.http.security.AppContext;
import org.eblocker.server.http.security.SecurityProcessor;
import org.eblocker.server.http.service.DeveloperConsoleService;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.ForbiddenException;

public class DeveloperConsoleControllerImpl implements DeveloperConsoleController {

    private final DeveloperModeService modeService;
    private final DeveloperConsoleService consoleService;

    @Inject
    public DeveloperConsoleControllerImpl(DeveloperModeService modeService,
                                          DeveloperConsoleService consoleService) {
        this.modeService = modeService;
        this.consoleService = consoleService;
    }

    @Override
    public DeveloperConsoleTicket issueTicket(Request request, Response response) {
        if (!modeService.isActive()) {
            throw new ForbiddenException("adminconsole.developer.error.inactive");
        }
        AppContext appContext = (AppContext) request.getAttachment(
                SecurityProcessor.APP_CONTEXT_ATTACHMENT);
        if (appContext != AppContext.ADMINCONSOLE) {
            throw new ForbiddenException("error.token.invalidContext");
        }
        return consoleService.issueTicket(appContext);
    }
}
