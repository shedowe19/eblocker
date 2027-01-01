package org.eblocker.server.http.controller;

import org.eblocker.server.common.data.backup.FactoryResetVerificationResult;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;

import java.io.IOException;

public interface FactoryResetController {
    FactoryResetVerificationResult verifyFactoryReset(Request request, Response response) throws IOException;
    void revokeFactoryResetVerification(Request request, Response response) throws IOException;
    void restoreHistory(Request request, Response response);
    void factoryReset(Request request, Response response) throws IOException, InterruptedException;
}
