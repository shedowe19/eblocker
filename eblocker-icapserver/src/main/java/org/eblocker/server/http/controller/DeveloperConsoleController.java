package org.eblocker.server.http.controller;

import org.eblocker.server.common.developer.DeveloperConsoleTicket;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;

public interface DeveloperConsoleController {

    DeveloperConsoleTicket issueTicket(Request request, Response response);
}
