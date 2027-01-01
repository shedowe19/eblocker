package org.eblocker.server.http.controller;

import org.eblocker.server.common.developer.DeveloperCertificateInfo;
import org.eblocker.server.common.developer.DeveloperDebugRequest;
import org.eblocker.server.common.developer.DeveloperLogsResponse;
import org.eblocker.server.common.developer.DeveloperServiceStatus;
import org.eblocker.server.common.developer.DeveloperSshKey;
import org.eblocker.server.common.developer.DeveloperSshState;
import org.eblocker.server.common.developer.DeveloperStatus;
import org.eblocker.server.common.developer.DeveloperSystemInfo;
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

    DeveloperLogsResponse getLogs(Request request, Response response);

    DeveloperDebugRequest getDebugLogging(Request request, Response response);

    DeveloperDebugRequest setDebugLogging(Request request, Response response);

    List<DeveloperServiceStatus> getServices(Request request, Response response);

    void restartService(Request request, Response response);

    DeveloperCertificateInfo getCertificates(Request request, Response response);

    DeveloperCertificateInfo regenerateCa(Request request, Response response);

    void clearCertificateCache(Request request, Response response);

    java.util.Map<String, Object> historySettings(Request request, Response response);

    java.util.Map<String, Object> configureHistory(Request request, Response response);

    void purgeFirewallHistory(Request request, Response response);

    void purgeHistory(Request request, Response response);

    String ping(Request request, Response response);

    String traceroute(Request request, Response response);

    String dnsQuery(Request request, Response response);

    DeveloperSystemInfo getSystemInfo(Request request, Response response);
}
