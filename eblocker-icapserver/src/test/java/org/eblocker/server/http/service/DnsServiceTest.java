/*
 * Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.server.http.service;

import org.eblocker.server.common.data.Ip4Address;
import org.eblocker.server.common.data.NetworkConfiguration;
import org.eblocker.server.common.data.dns.DnsCacheFlushResult;
import org.eblocker.server.common.data.dns.DnsResolvers;
import org.eblocker.server.common.data.dns.LocalDnsRecord;
import org.eblocker.server.common.data.dns.NameServerStats;
import org.eblocker.server.common.network.NetworkServices;
import org.eblocker.server.common.network.NetworkStateMachine;
import org.eblocker.server.common.network.unix.EblockerDnsServer;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class DnsServiceTest {

    private NetworkServices networkServices;
    private NetworkStateMachine networkStateMachine;
    private EblockerDnsServer dnsServer;
    private DnsStatisticsService dnsStatisticsService;

    @BeforeEach
    public void setup() {
        networkServices = Mockito.mock(NetworkServices.class);
        networkStateMachine = Mockito.mock(NetworkStateMachine.class);
        dnsServer = Mockito.mock(EblockerDnsServer.class);
        dnsStatisticsService = Mockito.mock(DnsStatisticsService.class);
    }

    @Test
    public void testSetStatusActivate() {
        NetworkConfiguration networkConfig = Mockito.mock(NetworkConfiguration.class);

        Mockito.when(networkServices.getCurrentNetworkConfiguration()).thenReturn(networkConfig);
        Mockito.when(dnsServer.isEnabled()).thenReturn(true);

        DnsService service = new DnsService(networkServices, networkStateMachine, dnsServer, dnsStatisticsService);

        boolean result = service.setStatus(true);
        Assertions.assertTrue(result);
        Mockito.verify(networkServices).getCurrentNetworkConfiguration();
        Mockito.verify(networkConfig).setDnsServer(true);
        Mockito.verify(networkStateMachine).updateConfiguration(Mockito.eq(networkConfig));
        Mockito.verify(dnsServer).isEnabled();
    }

    @Test
    public void testSetStatusDeactivate() {
        NetworkConfiguration networkConfig = Mockito.mock(NetworkConfiguration.class);

        Mockito.when(networkServices.getCurrentNetworkConfiguration()).thenReturn(networkConfig);
        Mockito.when(dnsServer.isEnabled()).thenReturn(false);

        DnsService service = new DnsService(networkServices, networkStateMachine, dnsServer, dnsStatisticsService);

        boolean result = service.setStatus(false);
        Assertions.assertFalse(result);
        Mockito.verify(networkServices).getCurrentNetworkConfiguration();
        Mockito.verify(networkConfig).setDnsServer(false);
        Mockito.verify(networkStateMachine).updateConfiguration(Mockito.eq(networkConfig));
        Mockito.verify(dnsServer).isEnabled();
    }

    @Test
    public void testGetDnsResolvers() {
        DnsResolvers expected = new DnsResolvers();
        Mockito.when(dnsServer.getDnsResolvers()).thenReturn(expected);

        DnsService service = new DnsService(networkServices, networkStateMachine, dnsServer, dnsStatisticsService);
        DnsResolvers result = service.getDnsResolvers();

        Assertions.assertEquals(expected, result);
    }

    @Test
    public void testSetDnsResolvers() {
        DnsResolvers param = new DnsResolvers();

        DnsService service = new DnsService(networkServices, networkStateMachine, dnsServer, dnsStatisticsService);
        service.setDnsResolvers(param);

        Mockito.verify(dnsServer).setDnsResolvers(Mockito.eq(param));
    }

    @Test
    public void testGetLocalDnsRecords() {
        List<LocalDnsRecord> recList = new ArrayList<>();
        LocalDnsRecord lRecA = new LocalDnsRecord("a", true, true, Ip4Address.parse("1.2.3.4"), null, null, null);
        LocalDnsRecord lRecB = new LocalDnsRecord("b", true, false, Ip4Address.parse("5.6.7.8"), null, null, null);
        recList.add(lRecA);
        recList.add(lRecB);

        Mockito.when(dnsServer.getLocalDnsRecords()).thenReturn(recList);

        DnsService service = new DnsService(networkServices, networkStateMachine, dnsServer, dnsStatisticsService);
        List<LocalDnsRecord> result = service.getLocalDnsRecords();

        Assertions.assertEquals(1, result.size());
    }

    @Test
    public void testSetLocalDnsRecords() {
        List<LocalDnsRecord> recList = new ArrayList<>();

        DnsService service = new DnsService(networkServices, networkStateMachine, dnsServer, dnsStatisticsService);
        service.setLocalDnsRecords(recList);

        Mockito.verify(dnsServer).setLocalDnsRecords(Mockito.eq(recList));
    }

    @Test
    public void testIsEnabled() {
        Mockito.when(dnsServer.isEnabled()).thenReturn(false, true);
        DnsService service = new DnsService(networkServices, networkStateMachine, dnsServer, dnsStatisticsService);

        Assertions.assertEquals(false, service.isEnabled());
        Assertions.assertEquals(true, service.isEnabled());

    }

    @Test
    public void testFlushCache() {
        DnsService service = new DnsService(networkServices, networkStateMachine, dnsServer, dnsStatisticsService);
        DnsCacheFlushResult result = service.flushCache();

        Mockito.verify(dnsServer).flushCache();
        Assertions.assertTrue(result.isRequested());
        Assertions.assertFalse(result.isConfirmed());
    }

    @Test
    public void testGetCacheInfoParsesCountersAndSeparatesLocalZonesAndUpstream() {
        DnsResolvers resolvers = new DnsResolvers();
        resolvers.setDefaultResolver("dhcp");
        Mockito.when(dnsServer.getDnsResolvers()).thenReturn(resolvers);
        java.util.Map<String, String> raw = new java.util.HashMap<>();
        raw.put("hits", "80");
        raw.put("misses", "20");
        raw.put("restarts", "3");
        raw.put("flushes", "2");
        raw.put("window_start", "1767000000000");
        raw.put("window_end", "1767003600000");
        raw.put("last_flush", "1767001000000");
        raw.put("last_restart", "1766990000000");
        Mockito.when(dnsStatisticsService.getCacheStats()).thenReturn(raw);
        Mockito.when(dnsStatisticsService.getLocalDnsZoneStats()).thenReturn(java.util.Collections.emptyMap());
        Mockito.when(dnsServer.getLocalDnsZones()).thenReturn(java.util.Collections.emptyList());
        Mockito.when(dnsStatisticsService.getResolverStatistics(Mockito.eq("dhcp"), Mockito.any(Instant.class)))
                .thenReturn(new org.eblocker.server.common.data.dns.ResolverStats(
                        Instant.now().minusSeconds(3600), Instant.now(), java.util.Collections.emptyList()));

        DnsService service = new DnsService(networkServices, networkStateMachine, dnsServer, dnsStatisticsService);
        org.eblocker.server.common.data.dns.DnsCacheInfo info = service.getCacheInfo();

        Assertions.assertTrue(info.isAvailable());
        Assertions.assertEquals(80, info.getHits());
        Assertions.assertEquals(20, info.getMisses());
        Assertions.assertEquals(100, info.getTotalLookups());
        Assertions.assertEquals(80.0, info.getHitRate(), 0.001);
        Assertions.assertEquals(3, info.getRestarts());
        Assertions.assertEquals(2, info.getFlushes());
        Assertions.assertEquals(1767000000000L, info.getWindowStart());
        Assertions.assertEquals(1767003600000L, info.getWindowEnd());
        Assertions.assertEquals(1767001000000L, info.getLastFlush());
        Assertions.assertEquals(1766990000000L, info.getLastRestart());
        Assertions.assertNotNull(info.getLocalZones());
        Assertions.assertNotNull(info.getUpstream());
    }

    @Test
    public void testGetCacheInfoWithoutLookupsIsUnavailable() {
        DnsResolvers resolvers = new DnsResolvers();
        resolvers.setDefaultResolver("dhcp");
        Mockito.when(dnsServer.getDnsResolvers()).thenReturn(resolvers);
        Mockito.when(dnsStatisticsService.getCacheStats()).thenReturn(java.util.Collections.emptyMap());
        Mockito.when(dnsStatisticsService.getLocalDnsZoneStats()).thenReturn(java.util.Collections.emptyMap());
        Mockito.when(dnsServer.getLocalDnsZones()).thenReturn(java.util.Collections.emptyList());

        DnsService service = new DnsService(networkServices, networkStateMachine, dnsServer, dnsStatisticsService);
        org.eblocker.server.common.data.dns.DnsCacheInfo info = service.getCacheInfo();

        Assertions.assertFalse(info.isAvailable());
        Assertions.assertEquals(0, info.getTotalLookups());
        Assertions.assertNull(info.getHitRate());
    }

    @Test
    public void testGetResolverStats() {
        String resolver = "resolver";
        int hours = 10;
        String lengthValue = "11";

        DnsService service = new DnsService(networkServices, networkStateMachine, dnsServer, dnsStatisticsService);
        Instant before = Instant.now().minus(hours, ChronoUnit.HOURS);
        service.getResolverStats(resolver, hours, lengthValue);
        Instant after = Instant.now().minus(hours, ChronoUnit.HOURS);

        org.mockito.ArgumentCaptor<Instant> startCaptor = org.mockito.ArgumentCaptor.forClass(Instant.class);
        Mockito.verify(dnsStatisticsService).getResolverStatistics(Mockito.eq(resolver), startCaptor.capture(),
                Mockito.eq(Long.parseLong(lengthValue)), Mockito.eq(ChronoUnit.MINUTES));
        Assertions.assertFalse(startCaptor.getValue().isBefore(before.minus(java.time.Duration.ofMinutes(1))));
        Assertions.assertFalse(startCaptor.getValue().isAfter(after));
    }

}
