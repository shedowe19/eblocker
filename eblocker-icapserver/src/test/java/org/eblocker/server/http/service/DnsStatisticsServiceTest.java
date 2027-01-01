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

import org.eblocker.server.common.TestClock;
import org.eblocker.server.common.data.dns.DnsCacheBin;
import org.eblocker.server.common.data.dns.DnsCacheBins;
import org.eblocker.server.common.data.dns.DnsDataSource;
import org.eblocker.server.common.data.dns.DnsDataSourceDnsResponse;
import org.eblocker.server.common.data.dns.DnsRating;
import org.eblocker.server.common.data.dns.DnsReliabilityRating;
import org.eblocker.server.common.data.dns.DnsResponse;
import org.eblocker.server.common.data.dns.DnsResponseTimeRating;
import org.eblocker.server.common.data.dns.NameServerStats;
import org.eblocker.server.common.data.dns.ResolverEvent;
import org.eblocker.server.common.data.dns.ResolverStats;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class DnsStatisticsServiceTest {

    private static final int DAYS = 3;

    private TestClock testClock;
    private DnsDataSource dnsDataSource;
    private DnsStatisticsService dnsStatisticsService;

    @BeforeEach
    public void setUp() {
        testClock = new TestClock(ZonedDateTime.now());
        dnsDataSource = Mockito.mock(DnsDataSource.class);
        dnsStatisticsService = new DnsStatisticsService(DAYS, testClock, dnsDataSource);
    }

    @Test
    public void testDeletingOldEvents() {
        dnsStatisticsService.update();

        Instant t = LocalDate.now(testClock).atStartOfDay(ZoneId.systemDefault()).minus(DAYS, ChronoUnit.DAYS).toInstant();
        Mockito.verify(dnsDataSource).deleteEventsBefore(t);
    }

    @Test
    public void testCacheBinsDelegatesAndFailsOpen() {
        DnsCacheBins bins = DnsCacheBins.ok(List.of(new DnsCacheBin(1767000000000L, 4, 2)));
        Mockito.when(dnsDataSource.getCacheStatsBins()).thenReturn(bins);
        DnsCacheBins result = dnsStatisticsService.getCacheBins();
        Assertions.assertSame(bins, result);

        Mockito.when(dnsDataSource.getCacheStatsBins()).thenReturn(null);
        DnsCacheBins empty = dnsStatisticsService.getCacheBins();
        Assertions.assertTrue(empty.isReadOk());
        Assertions.assertTrue(empty.getBins().isEmpty());

        Mockito.when(dnsDataSource.getCacheStatsBins()).thenThrow(new RuntimeException("redis down"));
        DnsCacheBins failed = dnsStatisticsService.getCacheBins();
        Assertions.assertFalse(failed.isReadOk());
        Assertions.assertTrue(failed.getBins().isEmpty());
    }

    @Test
    public void testResolverStatistics() {
        // setup events
        List<ResolverEvent> events = new ArrayList<>();
        events.add(new ResolverEvent(instantOf(2017, 11, 20, 12, 0, 0, 0), "8.8.8.8", "valid", 10L));
        events.add(new ResolverEvent(instantOf(2017, 11, 20, 12, 1, 0, 0), "8.8.8.8", "valid", 20L));
        events.add(new ResolverEvent(instantOf(2017, 11, 20, 12, 2, 0, 0), "8.8.8.8", "valid", 30L));
        events.add(new ResolverEvent(instantOf(2017, 11, 20, 12, 3, 0, 0), "8.8.8.8", "valid", 60L));
        events.add(new ResolverEvent(instantOf(2017, 11, 20, 12, 4, 0, 0), "8.8.8.8", "invalid", null));
        events.add(new ResolverEvent(instantOf(2017, 11, 20, 12, 5, 0, 0), "8.8.8.8", "invalid", null));
        events.add(new ResolverEvent(instantOf(2017, 11, 20, 12, 6, 0, 0), "8.8.8.8", "invalid", null));
        events.add(new ResolverEvent(instantOf(2017, 11, 20, 12, 7, 0, 0), "8.8.8.8", "timeout", null));
        events.add(new ResolverEvent(instantOf(2017, 11, 20, 12, 8, 0, 0), "8.8.8.8", "timeout", null));
        events.add(new ResolverEvent(instantOf(2017, 11, 20, 12, 9, 0, 0), "8.8.8.8", "error", null));
        events.add(new ResolverEvent(instantOf(2017, 11, 20, 12, 10, 0, 0), "8.8.4.4", "valid", 20L));
        events.add(new ResolverEvent(instantOf(2017, 11, 20, 12, 11, 0, 0), "9.9.9.9", "valid", 30L));
        events.add(new ResolverEvent(instantOf(2017, 11, 20, 12, 12, 0, 0), "10.10.10.10", "timeout", null));
        events.add(new ResolverEvent(instantOf(2017, 11, 20, 12, 13, 0, 0), "10.10.10.10", "timeout", null));
        Mockito.when(dnsDataSource.getEventsByResolver("test")).thenReturn(events);

        testClock.setInstant(instantOf(2017, 11, 20, 12, 12, 0, 0));

        // retrieve stats with 5-minute interval
        List<ResolverStats> stats = dnsStatisticsService.getResolverStatistics("test", instantOf(2017, 11, 20, 12, 0, 0, 0).minus(DAYS, ChronoUnit.DAYS), 5, ChronoUnit.MINUTES);

        // check stats size
        Assertions.assertEquals(DAYS * 24 * 12 + 3, stats.size());

        // check first interval
        Assertions.assertEquals(instantOf(2017, 11, 17, 12, 0, 0, 0), stats.get(0).getFrom());
        Assertions.assertEquals(instantOf(2017, 11, 17, 12, 5, 0, 0), stats.get(0).getTo());
        Assertions.assertTrue(stats.get(0).getNameServerStats().isEmpty());

        // check last interval
        int len = stats.size();
        Assertions.assertEquals(instantOf(2017, 11, 20, 12, 10, 0, 0), stats.get(len - 1).getFrom());
        Assertions.assertEquals(instantOf(2017, 11, 20, 12, 15, 0, 0), stats.get(len - 1).getTo());

        // check created stats (first interval with data)
        ResolverStats resolverStats = stats.get(len - 3);
        Assertions.assertEquals(instantOf(2017, 11, 20, 12, 0, 0, 0), resolverStats.getFrom());
        Assertions.assertEquals(instantOf(2017, 11, 20, 12, 5, 0, 0), resolverStats.getTo());
        Assertions.assertEquals(1, resolverStats.getNameServerStats().size());
        NameServerStats nameServerStats = resolverStats.getNameServerStats().get(0);
        assertNameServerStat(4, 1, 0, 0, nameServerStats);
        Assertions.assertEquals(10L, nameServerStats.getResponseTimeMin());
        Assertions.assertEquals(60L, nameServerStats.getResponseTimeMax());
        Assertions.assertEquals(30L, nameServerStats.getResponseTimeAverage());
        Assertions.assertEquals(25L, nameServerStats.getResponseTimeMedian());

        // check created stats (second interval with data)
        resolverStats = stats.get(len - 2);
        Assertions.assertEquals(instantOf(2017, 11, 20, 12, 5, 0, 0), resolverStats.getFrom());
        Assertions.assertEquals(instantOf(2017, 11, 20, 12, 10, 0, 0), resolverStats.getTo());
        Assertions.assertEquals(1, resolverStats.getNameServerStats().size());
        nameServerStats = resolverStats.getNameServerStats().get(0);
        assertNameServerStat(0, 2, 2, 1, nameServerStats);
        Assertions.assertEquals(0, nameServerStats.getResponseTimeMin());
        Assertions.assertEquals(0, nameServerStats.getResponseTimeMax());
        Assertions.assertEquals(0, nameServerStats.getResponseTimeAverage());
        Assertions.assertEquals(0, nameServerStats.getResponseTimeMedian());

        // check created stats (third interval with data)
        resolverStats = stats.get(len - 1);
        Assertions.assertEquals(instantOf(2017, 11, 20, 12, 10, 0, 0), resolverStats.getFrom());
        Assertions.assertEquals(instantOf(2017, 11, 20, 12, 15, 0, 0), resolverStats.getTo());
        Assertions.assertEquals(3, resolverStats.getNameServerStats().size());

        Map<String, NameServerStats> nameServerStatsByNameServer = resolverStats.getNameServerStats().stream().collect(Collectors.toMap(NameServerStats::getNameServer, Function.identity()));
        nameServerStats = nameServerStatsByNameServer.get("8.8.4.4");
        assertNameServerStat(1, 0, 0, 0, nameServerStats);
        Assertions.assertEquals(20, nameServerStats.getResponseTimeMin());
        Assertions.assertEquals(20, nameServerStats.getResponseTimeMax());
        Assertions.assertEquals(20, nameServerStats.getResponseTimeAverage());
        Assertions.assertEquals(20, nameServerStats.getResponseTimeMedian());
        nameServerStats = nameServerStatsByNameServer.get("9.9.9.9");
        assertNameServerStat(1, 0, 0, 0, nameServerStats);
        Assertions.assertEquals(30, nameServerStats.getResponseTimeMin());
        Assertions.assertEquals(30, nameServerStats.getResponseTimeMax());
        Assertions.assertEquals(30, nameServerStats.getResponseTimeAverage());
        Assertions.assertEquals(30, nameServerStats.getResponseTimeMedian());

        //Test unavailable name server
        nameServerStats = nameServerStatsByNameServer.get("10.10.10.10");
        assertEquals(DnsRating.BAD, nameServerStats.getRating());
        assertEquals(DnsReliabilityRating.UNAVAILABLE, nameServerStats.getReliabilityRating());
        assertEquals(DnsResponseTimeRating.UNAVAILABLE, nameServerStats.getResponseTimeRating());
        assertNameServerStat(0, 0, 2, 0, nameServerStats);

    }

    @Test
    public void testOddSampleReturnsMiddleSortedValueAsMedian() {
        List<ResolverEvent> events = new ArrayList<>();
        events.add(new ResolverEvent(instantOf(2017, 11, 20, 12, 0, 0, 0), "2001:db8::1", "valid", 100L));
        events.add(new ResolverEvent(instantOf(2017, 11, 20, 12, 1, 0, 0), "2001:db8::1", "valid", 20L));
        events.add(new ResolverEvent(instantOf(2017, 11, 20, 12, 2, 0, 0), "2001:db8::1", "valid", 30L));
        Mockito.when(dnsDataSource.getEventsByResolver("v6")).thenReturn(events);
        testClock.setInstant(instantOf(2017, 11, 20, 12, 10, 0, 0));

        ResolverStats stats = dnsStatisticsService.getResolverStatistics("v6", instantOf(2017, 11, 20, 11, 0, 0, 0));

        Assertions.assertEquals(1, stats.getNameServerStats().size());
        NameServerStats nameServerStats = stats.getNameServerStats().get(0);
        Assertions.assertEquals("2001:db8::1", nameServerStats.getNameServer());
        Assertions.assertEquals(30L, nameServerStats.getResponseTimeMedian());
    }

    @Test
    public void testCustomIntervalReturnsExactRequestedWindows() {
        List<ResolverEvent> events = new ArrayList<>();
        events.add(new ResolverEvent(instantOf(2017, 11, 20, 12, 2, 0, 0), "8.8.8.8", "valid", 10L));
        events.add(new ResolverEvent(instantOf(2017, 11, 20, 12, 6, 0, 0), "8.8.8.8", "valid", 20L));
        events.add(new ResolverEvent(instantOf(2017, 11, 20, 12, 7, 0, 0), "8.8.8.8", "valid", 30L));
        events.add(new ResolverEvent(instantOf(2017, 11, 20, 12, 12, 0, 0), "8.8.8.8", "valid", 40L));
        Mockito.when(dnsDataSource.getEventsByResolver("test")).thenReturn(events);
        testClock.setInstant(instantOf(2017, 11, 20, 12, 12, 0, 0));

        List<ResolverStats> stats = dnsStatisticsService.getResolverStatistics("test",
                instantOf(2017, 11, 20, 12, 2, 0, 0), 5, ChronoUnit.MINUTES);

        Assertions.assertEquals(2, stats.size());
        Assertions.assertEquals(instantOf(2017, 11, 20, 12, 2, 0, 0), stats.get(0).getFrom());
        Assertions.assertEquals(instantOf(2017, 11, 20, 12, 7, 0, 0), stats.get(0).getTo());
        Assertions.assertEquals(instantOf(2017, 11, 20, 12, 7, 0, 0), stats.get(1).getFrom());
        Assertions.assertEquals(instantOf(2017, 11, 20, 12, 12, 0, 0), stats.get(1).getTo());
        Assertions.assertEquals(2, stats.get(0).getNameServerStats().get(0).getValid());
        Assertions.assertEquals(1, stats.get(1).getNameServerStats().get(0).getValid());
    }

    private void assertNameServerStat(int valid, int invalid, int timeout, int error, NameServerStats stats) {
        Assertions.assertEquals(valid, stats.getValid());
        Assertions.assertEquals(invalid, stats.getInvalid());
        Assertions.assertEquals(timeout, stats.getTimeout());
        Assertions.assertEquals(error, stats.getError());
    }

    private Instant instantOf(int year, int month, int dayOfMonth, int hour, int minute, int second, int nanoOfSecond) {
        return ZonedDateTime.of(year, month, dayOfMonth, hour, minute, second, nanoOfSecond, ZoneId.systemDefault()).toInstant();
    }

}
