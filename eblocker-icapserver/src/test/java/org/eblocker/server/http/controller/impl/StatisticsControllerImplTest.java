package org.eblocker.server.http.controller.impl;

import io.netty.buffer.Unpooled;
import org.eblocker.server.common.statistics.DecisionQueryService;
import org.eblocker.server.common.statistics.DevicesResponse;
import org.eblocker.server.common.statistics.FirewallDecisionsResponse;
import org.eblocker.server.common.statistics.DnsResponse;
import org.eblocker.server.common.statistics.FirewallResponse;
import org.eblocker.server.common.statistics.HttpsResponse;
import org.eblocker.server.common.statistics.OverviewResponse;
import org.eblocker.server.common.statistics.StatisticsHubService;
import org.eblocker.server.common.statistics.SystemResponse;
import org.eblocker.server.common.statistics.VpnTorResponse;
import org.eblocker.server.http.service.DeveloperModeService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.eblocker.server.http.web.exception.ForbiddenException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class StatisticsControllerImplTest {

    private DeveloperModeService modeService;
    private StatisticsHubService hubService;
    private DecisionQueryService decisionQueryService;
    private StatisticsControllerImpl controller;

    @BeforeEach
    void setUp() {
        modeService = mock(DeveloperModeService.class);
        hubService = mock(StatisticsHubService.class);
        decisionQueryService = mock(DecisionQueryService.class);
        when(modeService.isActive()).thenReturn(true);
        controller = new StatisticsControllerImpl(modeService, hubService, decisionQueryService);
    }

    @Test
    void inactiveDeveloperModeReturns403KeyForEveryEndpoint() {
        when(modeService.isActive()).thenReturn(false);
        Request request = request("/api/adminconsole/developer/statistics/overview?preset=1h");
        Response response = new Response();
        ForbiddenException overview = assertThrows(ForbiddenException.class,
                () -> controller.getOverview(request, response));
        assertEquals("adminconsole.developer.error.inactive", overview.getMessage());
        assertEquals("adminconsole.developer.error.inactive",
                assertThrows(ForbiddenException.class, () -> controller.getDevices(request, response)).getMessage());
        assertEquals("adminconsole.developer.error.inactive",
                assertThrows(ForbiddenException.class, () -> controller.getDns(request, response)).getMessage());
        assertEquals("adminconsole.developer.error.inactive",
                assertThrows(ForbiddenException.class, () -> controller.getFirewall(request, response)).getMessage());
        assertEquals("adminconsole.developer.error.inactive",
                assertThrows(ForbiddenException.class, () -> controller.getHttps(request, response)).getMessage());
        assertEquals("adminconsole.developer.error.inactive",
                assertThrows(ForbiddenException.class, () -> controller.getVpnTor(request, response)).getMessage());
        assertEquals("adminconsole.developer.error.inactive",
                assertThrows(ForbiddenException.class, () -> controller.getSystem(request, response)).getMessage());
        assertEquals("adminconsole.developer.error.inactive",
                assertThrows(ForbiddenException.class,
                        () -> controller.getFirewallDecisions(request, response)).getMessage());
        verifyNoInteractions(hubService);
        verifyNoInteractions(decisionQueryService);
    }

    @Test
    void activeDeveloperModeDelegatesWithValidatedContextQuery() {
        Request request = request("/api/adminconsole/developer/statistics/dns?preset=6h&compare=none&unit=hour&deviceId=device-1");
        Response response = new Response();
        Map<String, String> expected = Map.of("preset", "6h", "compare", "none", "unit", "hour", "deviceId", "device-1");

        DnsResponse dns = new DnsResponse();
        when(hubService.getDns(expected)).thenReturn(dns);
        assertSame(dns, controller.getDns(request, response));

        OverviewResponse overview = new OverviewResponse();
        when(hubService.getOverview(any())).thenReturn(overview);
        assertSame(overview, controller.getOverview(request, response));

        DevicesResponse devices = new DevicesResponse();
        when(hubService.getDevices(any())).thenReturn(devices);
        assertSame(devices, controller.getDevices(request, response));

        FirewallResponse firewall = new FirewallResponse();
        when(hubService.getFirewall(any())).thenReturn(firewall);
        assertSame(firewall, controller.getFirewall(request, response));

        HttpsResponse https = new HttpsResponse();
        when(hubService.getHttps(any())).thenReturn(https);
        assertSame(https, controller.getHttps(request, response));

        VpnTorResponse vpnTor = new VpnTorResponse();
        when(hubService.getVpnTor(any())).thenReturn(vpnTor);
        assertSame(vpnTor, controller.getVpnTor(request, response));

        SystemResponse system = new SystemResponse();
        when(hubService.getSystem(any())).thenReturn(system);
        assertSame(system, controller.getSystem(request, response));

        verify(hubService).getDns(expected);
    }

    @Test
    void strictQueryErrorsAreRejectedBeforeCallingService() {
        Request bad = request("/api/adminconsole/developer/statistics/overview?preset=1h&extra=1");
        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> controller.getOverview(bad, new Response()));
        assertEquals("adminconsole.statistics.error.invalidRequest", exception.getMessage());
        verify(hubService, never()).getOverview(any());
    }

    @Test
    void firewallDecisionsDelegatesWithStrictDecisionQueryAndNoStore() {
        Request request = request("/api/adminconsole/developer/statistics/firewall/decisions"
                + "?preset=1h&deviceId=device-1&view=partial&target=example.com&layer=DNS"
                + "&decision=blocked&limit=25&cursor=abc");
        Response response = new Response();
        FirewallDecisionsResponse expected = new FirewallDecisionsResponse();
        when(decisionQueryService.query(any())).thenReturn(expected);

        FirewallDecisionsResponse actual = controller.getFirewallDecisions(request, response);

        assertSame(expected, actual);
        verify(decisionQueryService).query(Map.of(
                "preset", "1h", "deviceId", "device-1", "view", "partial",
                "target", "example.com", "layer", "DNS", "decision", "blocked",
                "limit", "25", "cursor", "abc"));
        assertEquals("no-store", response.getHeader("Cache-Control"));
        verifyNoInteractions(hubService);
    }

    @Test
    void firewallDecisionsRejectsUnknownOrDuplicateQueryBeforeService() {
        BadRequestException unknown = assertThrows(BadRequestException.class, () ->
                controller.getFirewallDecisions(request("/api/adminconsole/developer/statistics/firewall/decisions?preset=1h&extra=1"),
                        new Response()));
        assertEquals("adminconsole.statistics.error.invalidRequest", unknown.getMessage());
        BadRequestException duplicate = assertThrows(BadRequestException.class, () ->
                controller.getFirewallDecisions(request("/api/adminconsole/developer/statistics/firewall/decisions?preset=1h&preset=6h"),
                        new Response()));
        assertEquals("adminconsole.statistics.error.invalidRequest", duplicate.getMessage());
        verifyNoInteractions(decisionQueryService);
    }

    private static Request request(String path) {
        Request request = mock(Request.class);
        when(request.getPath()).thenReturn(path);
        when(request.getBody()).thenReturn(Unpooled.EMPTY_BUFFER);
        return request;
    }
}
