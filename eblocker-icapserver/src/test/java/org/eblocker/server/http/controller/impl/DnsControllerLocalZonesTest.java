package org.eblocker.server.http.controller.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.eblocker.server.common.data.dns.LocalDnsZone;
import org.eblocker.server.common.data.dns.LocalDnsZoneStats;
import org.eblocker.server.common.data.dns.LocalDnsZoneTestRequest;
import org.eblocker.server.common.data.dns.LocalDnsZoneTestResult;
import org.eblocker.server.common.data.dns.LocalDnsZoneValidationException;
import org.eblocker.server.http.service.DnsServerTestService;
import org.eblocker.server.http.service.DnsService;
import org.eblocker.server.http.web.Request;
import org.eblocker.server.http.web.Response;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DnsControllerLocalZonesTest {
    private DnsService dnsService;
    private DnsControllerImpl controller;
    private Request request;
    private Response response;

    @BeforeEach
    void setUp() {
        dnsService = Mockito.mock(DnsService.class);
        DnsServerTestService serverTestService = Mockito.mock(DnsServerTestService.class);
        controller = new DnsControllerImpl(new ObjectMapper(), dnsService, serverTestService);
        request = Mockito.mock(Request.class);
        response = new Response();
    }

    @Test
    void getLocalDnsZonesDelegates() {
        List<LocalDnsZone> zones = List.of(new LocalDnsZone());
        when(dnsService.getLocalDnsZones()).thenReturn(zones);
        assertSame(zones, controller.getLocalDnsZones(request, response));
    }

    @Test
    void setLocalDnsZonesParsesNormalizesAndDelegates() {
        String body = "[{\"enabled\":true,\"zone\":\"fritz.box\",\"targetAddress\":\"192.168.1.1\",\"port\":53}]";
        when(request.getBodyAsStream()).thenReturn(new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)));
        List<LocalDnsZone> saved = List.of(new LocalDnsZone(true, "fritz.box.", "192.168.1.1", 53, null, null, false, false));
        when(dnsService.setLocalDnsZones(any())).thenReturn(saved);

        List<LocalDnsZone> result = controller.setLocalDnsZones(request, response);
        assertSame(saved, result);
        verify(dnsService).setLocalDnsZones(any());
    }

    @Test
    void setLocalDnsZonesRejectsMalformedBody() {
        when(request.getBodyAsStream()).thenReturn(new ByteArrayInputStream("{".getBytes(StandardCharsets.UTF_8)));
        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> controller.setLocalDnsZones(request, response));
        assertEquals(400, exception.getHttpStatus().code());
        assertTrue(exception.getMessage().startsWith("LOCAL_ZONE_INVALID_REQUEST"));
    }

    @Test
    void setLocalDnsZonesMapsValidationExceptionToBadRequest() {
        when(request.getBodyAsStream()).thenReturn(new ByteArrayInputStream("[]".getBytes(StandardCharsets.UTF_8)));
        when(dnsService.setLocalDnsZones(any())).thenThrow(
                new LocalDnsZoneValidationException("LOCAL_ZONE_INVALID_ZONE", "zone is required"));
        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> controller.setLocalDnsZones(request, response));
        assertEquals(400, exception.getHttpStatus().code());
        assertTrue(exception.getMessage().startsWith("LOCAL_ZONE_INVALID_ZONE:"));
    }

    @Test
    void getLocalDnsZoneStatsDelegates() {
        List<LocalDnsZoneStats> stats = List.of(new LocalDnsZoneStats());
        when(dnsService.getLocalDnsZoneStats()).thenReturn(stats);
        assertSame(stats, controller.getLocalDnsZoneStats(request, response));
    }

    @Test
    void getLocalDnsZoneRouterDelegates() {
        var suggestion = new org.eblocker.server.common.data.dns.LocalDnsZoneRouterSuggestion(true, "192.168.1.1", 53, null);
        when(dnsService.suggestLocalDnsZoneRouter()).thenReturn(suggestion);
        assertSame(suggestion, controller.getLocalDnsZoneRouter(request, response));
    }

    @Test
    void testLocalDnsZoneRejectsMissingBody() {
        when(request.getBodyAs(LocalDnsZoneTestRequest.class)).thenReturn(null);
        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> controller.testLocalDnsZone(request, response));
        assertEquals(400, exception.getHttpStatus().code());
        verify(dnsService, Mockito.never()).testLocalDnsZone(any());
    }

    @Test
    void testLocalDnsZoneDelegatesValidRequest() {
        LocalDnsZoneTestRequest testRequest = new LocalDnsZoneTestRequest(
                "fritz.box", "192.168.1.1", 53, null, "device.fritz.box", "A");
        LocalDnsZoneTestResult expected = new LocalDnsZoneTestResult();
        when(request.getBodyAs(LocalDnsZoneTestRequest.class)).thenReturn(testRequest);
        when(dnsService.testLocalDnsZone(testRequest)).thenReturn(expected);
        assertSame(expected, controller.testLocalDnsZone(request, response));
    }

    @Test
    void testLocalDnsZoneMapsValidationExceptionToBadRequest() {
        LocalDnsZoneTestRequest testRequest = new LocalDnsZoneTestRequest();
        when(request.getBodyAs(LocalDnsZoneTestRequest.class)).thenReturn(testRequest);
        when(dnsService.testLocalDnsZone(testRequest)).thenThrow(
                new LocalDnsZoneValidationException("LOCAL_ZONE_INVALID_TARGET", "public target"));
        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> controller.testLocalDnsZone(request, response));
        assertEquals(400, exception.getHttpStatus().code());
        assertTrue(exception.getMessage().startsWith("LOCAL_ZONE_INVALID_TARGET:"));
    }
}
