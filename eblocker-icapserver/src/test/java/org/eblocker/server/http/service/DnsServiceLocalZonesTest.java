package org.eblocker.server.http.service;

import org.eblocker.server.common.data.dns.LocalDnsZone;
import org.eblocker.server.common.data.dns.LocalDnsZoneStats;
import org.eblocker.server.common.data.dns.LocalDnsZoneTestRequest;
import org.eblocker.server.common.data.dns.LocalDnsZoneTestResult;
import org.eblocker.server.common.data.dns.LocalDnsZoneTestService;
import org.eblocker.server.common.data.dns.LocalDnsZoneValidationException;
import org.eblocker.server.common.data.dns.LocalDnsZoneValidator;
import org.eblocker.server.common.network.NetworkServices;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.eblocker.server.common.network.unix.EblockerDnsServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DnsServiceLocalZonesTest {
    private NetworkServices networkServices;
    private NetworkStateMachine networkStateMachine;
    private EblockerDnsServer dnsServer;
    private DnsStatisticsService dnsStatisticsService;
    private LocalDnsZoneTestService testService;
    private DnsService service;

    @BeforeEach
    void setUp() {
        networkServices = Mockito.mock(NetworkServices.class);
        networkStateMachine = Mockito.mock(NetworkStateMachine.class);
        dnsServer = Mockito.mock(EblockerDnsServer.class);
        dnsStatisticsService = Mockito.mock(DnsStatisticsService.class);
        testService = Mockito.mock(LocalDnsZoneTestService.class);
        service = new DnsService(networkServices, networkStateMachine, dnsServer, dnsStatisticsService, testService);
        when(dnsServer.getOwnIpAddresses()).thenReturn(Set.of("192.168.1.2", "fd00::2"));
    }

    private static LocalDnsZone zone(String name, String target) {
        LocalDnsZone zone = new LocalDnsZone();
        zone.setEnabled(true);
        zone.setZone(name);
        zone.setTargetAddress(target);
        return zone;
    }

    @Test
    void setLocalDnsZonesValidatesNormalizesAndResetsStats() {
        LocalDnsZone input = zone("FRITZ.BOX", "192.168.1.1");
        List<LocalDnsZone> before = Collections.emptyList();
        when(dnsServer.getLocalDnsZones()).thenReturn(before);
        when(dnsServer.setLocalDnsZones(anyList())).thenAnswer(invocation -> invocation.getArgument(0));

        List<LocalDnsZone> result = service.setLocalDnsZones(List.of(input));

        ArgumentCaptor<List<LocalDnsZone>> captor = ArgumentCaptor.forClass(List.class);
        verify(dnsServer).setLocalDnsZones(captor.capture());
        assertEquals("fritz.box.", captor.getValue().get(0).getZone());
        assertEquals("fritz.box.", result.get(0).getZone());
        verify(dnsStatisticsService).clearLocalDnsZoneStats();
    }

    @Test
    void setLocalDnsZonesRejectsInvalidWithoutSavingOrClearingStats() {
        when(dnsServer.getLocalDnsZones()).thenReturn(Collections.emptyList());
        LocalDnsZone invalid = zone("fritz.box", "8.8.8.8");
        LocalDnsZoneValidationException e = assertThrows(LocalDnsZoneValidationException.class,
                () -> service.setLocalDnsZones(List.of(invalid)));
        assertEquals(LocalDnsZoneValidator.ERROR_TARGET_NOT_ALLOWED, e.getCode());
        verify(dnsServer, never()).setLocalDnsZones(anyList());
        verify(dnsStatisticsService, never()).clearLocalDnsZoneStats();
    }

    @Test
    void setLocalDnsZonesUnchangedDoesNotResetStats() {
        LocalDnsZone stored = zone("fritz.box", "192.168.1.1");
        stored.setZone("fritz.box.");
        when(dnsServer.getLocalDnsZones()).thenReturn(List.of(stored));
        when(dnsServer.setLocalDnsZones(anyList())).thenAnswer(invocation -> invocation.getArgument(0));
        service.setLocalDnsZones(List.of(zone("fritz.box", "192.168.1.1")));
        verify(dnsStatisticsService, never()).clearLocalDnsZoneStats();
    }

    @Test
    void getLocalDnsZoneStatsMergesConfiguredZonesWithRedisStats() {
        when(dnsServer.getLocalDnsZones()).thenReturn(List.of(
                zone("fritz.box.", "192.168.1.1"),
                zone("lan.example.", "192.168.1.3")));
        LocalDnsZoneStats cached = new LocalDnsZoneStats("fritz.box.", 5, 1, 5, 50, 10.0, "timeout", 123L);
        when(dnsStatisticsService.getLocalDnsZoneStats()).thenReturn(Map.of("fritz.box.", cached));

        List<LocalDnsZoneStats> stats = service.getLocalDnsZoneStats();
        assertEquals(2, stats.size());
        assertEquals("fritz.box.", stats.get(0).getZone());
        assertEquals(5, stats.get(0).getHits());
        assertEquals(10.0, stats.get(0).getLatencyMsAvg());
        assertEquals("lan.example.", stats.get(1).getZone());
        assertEquals(0, stats.get(1).getHits());
        assertEquals(0, stats.get(1).getLatencyMsAvg());
    }

    @Test
    void testLocalDnsZoneUsesRequestedRuleFields() {
        LocalDnsZoneTestResult expected = new LocalDnsZoneTestResult();
        when(testService.test(any(), any(), any())).thenReturn(expected);
        LocalDnsZoneTestRequest request = new LocalDnsZoneTestRequest(
                "FRITZ.BOX", "192.168.1.1", 53, null, "Device.Fritz.Box", "a");

        LocalDnsZoneTestResult result = service.testLocalDnsZone(request);
        assertSame(expected, result);
        ArgumentCaptor<LocalDnsZone> ruleCaptor = ArgumentCaptor.forClass(LocalDnsZone.class);
        verify(testService).test(ruleCaptor.capture(), Mockito.eq("device.fritz.box."), Mockito.eq("a"));
        assertEquals("fritz.box.", ruleCaptor.getValue().getZone());
        assertEquals("192.168.1.1", ruleCaptor.getValue().getTargetAddress());
        assertEquals(53, ruleCaptor.getValue().getPort());
    }

    @Test
    void testLocalDnsZoneFallsBackToStoredRule() {
        when(dnsServer.getLocalDnsZones()).thenReturn(List.of(zone("fritz.box.", "192.168.1.5")));
        LocalDnsZoneTestResult expected = new LocalDnsZoneTestResult();
        when(testService.test(any(), any(), any())).thenReturn(expected);
        LocalDnsZoneTestRequest request = new LocalDnsZoneTestRequest();
        request.setZone("fritz.box");
        request.setName("device.fritz.box");
        request.setType(null);

        assertSame(expected, service.testLocalDnsZone(request));
        ArgumentCaptor<LocalDnsZone> ruleCaptor = ArgumentCaptor.forClass(LocalDnsZone.class);
        verify(testService).test(ruleCaptor.capture(), Mockito.eq("device.fritz.box."), Mockito.eq("A"));
        assertEquals("192.168.1.5", ruleCaptor.getValue().getTargetAddress());
    }

    @Test
    void testLocalDnsZoneValidatorErrorsArePropagatedBeforeQuery() {
        LocalDnsZoneTestRequest outside = new LocalDnsZoneTestRequest(
                "fritz.box", "192.168.1.1", 53, null, "www.example.org", "A");
        LocalDnsZoneValidationException nameError = assertThrows(LocalDnsZoneValidationException.class,
                () -> service.testLocalDnsZone(outside));
        assertEquals(LocalDnsZoneValidator.ERROR_INVALID_QUERY_NAME, nameError.getCode());
        verify(testService, never()).test(any(), any(), any());

        LocalDnsZoneTestRequest publicTarget = new LocalDnsZoneTestRequest(
                "fritz.box", "8.8.8.8", 53, null, "device.fritz.box", "A");
        LocalDnsZoneValidationException targetError = assertThrows(LocalDnsZoneValidationException.class,
                () -> service.testLocalDnsZone(publicTarget));
        assertEquals(LocalDnsZoneValidator.ERROR_TARGET_NOT_ALLOWED, targetError.getCode());

        LocalDnsZoneTestRequest missing = new LocalDnsZoneTestRequest();
        missing.setZone("unknown.example");
        missing.setName("host.unknown.example");
        when(dnsServer.getLocalDnsZones()).thenReturn(Collections.emptyList());
        LocalDnsZoneValidationException notFound = assertThrows(LocalDnsZoneValidationException.class,
                () -> service.testLocalDnsZone(missing));
        assertEquals(LocalDnsZoneValidator.ERROR_NOT_FOUND, notFound.getCode());
        assertFalse(notFound.getMessage().isEmpty());
    }

    @Test
    void testLocalDnsZoneRejectsNullRequest() {
        LocalDnsZoneValidationException e = assertThrows(LocalDnsZoneValidationException.class,
                () -> service.testLocalDnsZone(null));
        assertEquals(LocalDnsZoneValidator.ERROR_INVALID_REQUEST, e.getCode());
    }

    @Test
    void suggestsDhcpRouterWhenAvailableAndValid() {
        when(dnsServer.getDhcpRouterAddress()).thenReturn("192.168.1.1");
        var suggestion = service.suggestLocalDnsZoneRouter();
        assertTrue(suggestion.isAvailable());
        assertEquals("192.168.1.1", suggestion.getAddress());
        assertEquals(53, suggestion.getPort());
        assertEquals(null, suggestion.getError());

        when(dnsServer.getDhcpRouterAddress()).thenReturn(null);
        var unavailable = service.suggestLocalDnsZoneRouter();
        assertFalse(unavailable.isAvailable());
        assertTrue(unavailable.getError().startsWith("LOCAL_ZONE_ROUTER_UNAVAILABLE"));

        when(dnsServer.getDhcpRouterAddress()).thenReturn("8.8.8.8");
        var invalid = service.suggestLocalDnsZoneRouter();
        assertFalse(invalid.isAvailable());
        assertTrue(invalid.getError().startsWith("LOCAL_ZONE_TARGET_NOT_ALLOWED"));
    }

    @Test
    void validateLocalDnsZonesUsesDnsServerOwnAddresses() {
        when(dnsServer.getOwnIpAddresses()).thenReturn(Set.of("192.168.1.2"));
        LocalDnsZoneValidationException e = assertThrows(LocalDnsZoneValidationException.class,
                () -> service.validateLocalDnsZones(List.of(zone("fritz.box", "192.168.1.2"))));
        assertEquals(LocalDnsZoneValidator.ERROR_TARGET_OWN_ADDRESS, e.getCode());
        assertTrue(service.validateLocalDnsZones(Collections.emptyList()).isEmpty());
    }
}
