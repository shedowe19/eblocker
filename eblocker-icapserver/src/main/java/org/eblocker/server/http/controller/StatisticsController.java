package org.eblocker.server.http.controller;

import org.eblocker.server.common.statistics.DevicesResponse;
import org.eblocker.server.common.statistics.DnsResponse;
import org.eblocker.server.common.statistics.FirewallDecisionsResponse;
import org.eblocker.server.common.statistics.FirewallResponse;
import org.eblocker.server.common.statistics.HttpsResponse;
import org.eblocker.server.common.statistics.OverviewResponse;
import org.eblocker.server.common.statistics.SystemResponse;
import org.eblocker.server.common.statistics.VpnTorResponse;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;

public interface StatisticsController {

    OverviewResponse getOverview(Request request, Response response);

    DevicesResponse getDevices(Request request, Response response);

    DnsResponse getDns(Request request, Response response);

    FirewallResponse getFirewall(Request request, Response response);

    FirewallDecisionsResponse getFirewallDecisions(Request request, Response response);

    HttpsResponse getHttps(Request request, Response response);

    VpnTorResponse getVpnTor(Request request, Response response);

    SystemResponse getSystem(Request request, Response response);
}
