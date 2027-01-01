package org.eblocker.server.http.controller.impl;

import com.google.inject.Inject;
import org.eblocker.server.common.statistics.DevicesResponse;
import org.eblocker.server.common.statistics.DnsResponse;
import org.eblocker.server.common.statistics.DecisionQueryService;
import org.eblocker.server.common.statistics.FirewallDecisionsResponse;
import org.eblocker.server.common.statistics.FirewallResponse;
import org.eblocker.server.common.statistics.HttpsResponse;
import org.eblocker.server.common.statistics.OverviewResponse;
import org.eblocker.server.common.statistics.StatisticsHubService;
import org.eblocker.server.common.statistics.StatisticsQueryValidator;
import org.eblocker.server.common.statistics.SystemResponse;
import org.eblocker.server.common.statistics.VpnTorResponse;
import org.eblocker.server.http.controller.StatisticsController;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.ForbiddenException;

import java.util.Map;

/**
 * Admin-console controller for the read-only developer statistics hub.
 * Every endpoint requires an authenticated admin-console JWT (enforced by
 * the route name and security processor) and an active Developer Mode.
 */
public class StatisticsControllerImpl implements StatisticsController {

    public static final String ERROR_INACTIVE = "adminconsole.developer.error.inactive";

    private final DeveloperModeService modeService;
    private final StatisticsHubService hubService;
    private final DecisionQueryService decisionQueryService;

    public StatisticsControllerImpl(DeveloperModeService modeService, StatisticsHubService hubService) {
        this(modeService, hubService, null);
    }

    @Inject
    public StatisticsControllerImpl(DeveloperModeService modeService, StatisticsHubService hubService,
                                    DecisionQueryService decisionQueryService) {
        this.modeService = modeService;
        this.hubService = hubService;
        this.decisionQueryService = decisionQueryService;
    }

    @Override
    public OverviewResponse getOverview(Request request, Response response) {
        requireActive();
        return hubService.getOverview(readQuery(request));
    }

    @Override
    public DevicesResponse getDevices(Request request, Response response) {
        requireActive();
        return hubService.getDevices(readQuery(request));
    }

    @Override
    public DnsResponse getDns(Request request, Response response) {
        requireActive();
        return hubService.getDns(readQuery(request));
    }

    @Override
    public FirewallResponse getFirewall(Request request, Response response) {
        requireActive();
        return hubService.getFirewall(readQuery(request));
    }

    @Override
    public FirewallDecisionsResponse getFirewallDecisions(Request request, Response response) {
        requireActive();
        Map<String, String> query = StatisticsQueryValidator.validate(request,
                StatisticsQueryValidator.DECISION_QUERY_KEYS);
        if (response != null) {
            response.setHeader("Cache-Control", "no-store");
        }
        if (decisionQueryService == null) {
            throw new IllegalStateException("Decision query service unavailable");
        }
        return decisionQueryService.query(query);
    }

    @Override
    public HttpsResponse getHttps(Request request, Response response) {
        requireActive();
        return hubService.getHttps(readQuery(request));
    }

    @Override
    public VpnTorResponse getVpnTor(Request request, Response response) {
        requireActive();
        return hubService.getVpnTor(readQuery(request));
    }

    @Override
    public SystemResponse getSystem(Request request, Response response) {
        requireActive();
        return hubService.getSystem(readQuery(request));
    }

    private Map<String, String> readQuery(Request request) {
        return StatisticsQueryValidator.validate(request);
    }

    private void requireActive() {
        if (modeService == null || !modeService.isActive()) {
            throw new ForbiddenException(ERROR_INACTIVE);
        }
    }
}
