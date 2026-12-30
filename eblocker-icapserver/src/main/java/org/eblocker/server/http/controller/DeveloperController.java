package org.eblocker.server.http.controller;

import org.eblocker.server.common.developer.DeveloperSshKey;
import org.eblocker.server.common.developer.DeveloperSshState;
import org.eblocker.server.common.developer.DeveloperStatus;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;

import java.util.List;

public interface DeveloperController {

    DeveloperStatus status(Request request, Response response);

    DeveloperStatus activate(Request request, Response response);

    DeveloperStatus deactivate(Request request, Response response);

    void setRootPassword(Request request, Response response);

    DeveloperSshState getSshState(Request request, Response response);

    DeveloperSshState setSshState(Request request, Response response);

    List<DeveloperSshKey> getSshKeys(Request request, Response response);

    List<DeveloperSshKey> setSshKeys(Request request, Response response);
}
