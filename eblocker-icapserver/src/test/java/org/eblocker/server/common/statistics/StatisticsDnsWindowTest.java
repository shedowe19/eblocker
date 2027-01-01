package org.eblocker.server.common.statistics;

import org.eblocker.server.common.analysis.AnalysisWindow;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.FilterStats;
import org.eblocker.server.common.data.dns.DnsCacheInfo;
import org.eblocker.server.common.data.dns.DnsDataSource;
import org.eblocker.server.common.data.dns.DnsResolvers;
import org.eblocker.server.common.data.dns.ResolverEvent;
import org.eblocker.server.common.data.dns.ResolverStats;
import org.eblocker.server.common.developer.DeveloperPrivilegedService;
import org.eblocker.server.common.developer.DeveloperSystemInfo;
import org.eblocker.server.common.network.TorController;
import org.eblocker.server.common.openvpn.OpenVpnService;
import org.eblocker.server.common.openvpn.server.VpnServerStatus;
import org.eblocker.server.common.recorder.DomainRequestRecorder;
import org.eblocker.server.common.service.FilterStatisticsService;
import org.eblocker.server.common.squid.SquidWarningService;
import org.eblocker.server.common.update.SystemUpdater;
import org.eblocker.server.http.service.AppModuleService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.DnsService;
import org.eblocker.server.http.service.DnsStatisticsService;
import org.eblocker.server.http.service.EventService;
import org.eblocker.server.http.service.OpenVpnServerService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Regression tests for DNS window/compare bucket bounds using the real
 * {@link DnsStatisticsService} with synthetic resolver events. They cover
 * coarse units, custom unaligned ranges, auto buckets, boundary events, DST
 * comparison windows and sameTime* comparisons.
 */
class StatisticsDnsWindowTest {

    private static final Instant NOW = Instant.parse("2027-01-01T10:00:00Z");
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");

    private MutableClock clock;
    private DeviceService deviceService;
    private FilterStatisticsService filterStatisticsService;
    private DnsService dnsService;
    private DnsResolvers dnsResolvers;
    private SquidWarningService squidWarningService;
    private AppModuleService appModuleService;
    private TorController torController;
    private OpenVpnService openVpnService;
    private OpenVpnServerService openVpnServerService;
    private DeveloperPrivilegedService developerPrivilegedService;
    private SystemUpdater systemUpdater;
    private EventService eventService;
    private AnalysisWindow analysisWindow;
    private DeveloperSystemInfo systemInfo;

    @BeforeEach
    void setUp() throws Exception {
        clock = new MutableClock(NOW);
        deviceService = mock(DeviceService.class);
        when(deviceService.getDevices(false)).thenReturn(new ArrayList<>());
        when(deviceService.getDeviceById(anyString())).thenReturn(null);

        DomainRequestRecorder recorder = mock(DomainRequestRecorder.class);
        when(recorder.getRecordedDomainRequests(anyString())).thenReturn(Map.of());
        when(recorder.getRecordingStart(anyString())).thenReturn(null);
        when(recorder.getRecordingEnd(anyString())).thenReturn(null);

        filterStatisticsService = mock(FilterStatisticsService.class);
        when(filterStatisticsService.getStatistics(any(), any(), anyInt(), any(), any())).thenAnswer(inv -> {
            Instant from = inv.getArgument(0);
            Instant to = inv.getArgument(1);
            if (!(from instanceof Instant) || !(to instanceof Instant)) {
                return null;
            }
            FilterStats.Bin summary = new FilterStats.Bin(from, to);
            return new FilterStats(from, to, summary, List.of(summary));
        });

        dnsService = mock(DnsService.class);
        dnsResolvers = new DnsResolvers();
        dnsResolvers.setDefaultResolver("unbound");
        when(dnsService.getDnsResolvers()).thenReturn(dnsResolvers);
        when(dnsService.getCacheInfo()).thenReturn(DnsCacheInfo.unavailable(List.of(), null));
        when(dnsService.getLocalDnsZoneStats()).thenReturn(List.of());

        squidWarningService = mock(SquidWarningService.class);
        when(squidWarningService.isEnabled()).thenReturn(false);
        when(squidWarningService.updatedFailedConnections()).thenReturn(List.of());

        appModuleService = mock(AppModuleService.class);
        when(appModuleService.getAll()).thenReturn(List.of());

        torController = mock(TorController.class);
        when(torController.isControlConnectionAvailable()).thenReturn(false);
        when(torController.getCurrentExitNodeCountries()).thenReturn(Set.of());

        openVpnService = mock(OpenVpnService.class);
        when(openVpnService.getVpnProfiles()).thenReturn(List.of());
        openVpnServerService = mock(OpenVpnServerService.class);
        when(openVpnServerService.getOpenVpnServerStatus()).thenReturn(null);

        developerPrivilegedService = mock(DeveloperPrivilegedService.class);
        when(developerPrivilegedService.getServices()).thenReturn(List.of());

        systemUpdater = mock(SystemUpdater.class);
        when(systemUpdater.getUpdatingStatus()).thenReturn(null);
        when(systemUpdater.getLastUpdateTime()).thenReturn(null);

        eventService = mock(EventService.class);
        when(eventService.getEvents()).thenReturn(List.of());

        analysisWindow = new AnalysisWindow(clock, () -> ZONE,
                now -> now.minus(Duration.ofDays(7)),
                () -> clock.instant().minus(Duration.ofDays(3)),
                id -> false);
        systemInfo = new DeveloperSystemInfo(1000.0, 0.1, 2,
                1_000_000L, 500_000L, 250_000L, "/", 1_000_000L, 500_000L, List.of(), List.of());
        this.recorder = recorder;
    }

    private DomainRequestRecorder recorder;

    private StatisticsHubService serviceWithEvents(List<ResolverEvent> events) {
        DnsDataSource dataSource = mock(DnsDataSource.class);
        when(dataSource.getEventsByResolver("unbound")).thenReturn(events);
        DnsStatisticsService dnsStatisticsService = new DnsStatisticsService(7, clock, dataSource);
        return new StatisticsHubService(clock, analysisWindow, deviceService, recorder,
                filterStatisticsService, dnsStatisticsService, dnsService, squidWarningService, appModuleService,
                torController, openVpnService, openVpnServerService, developerPrivilegedService, systemUpdater,
                eventService, () -> systemInfo,
                new StatisticsCache(clock, Duration.ofSeconds(10), 64));
    }

    private static ResolverEvent event(Instant instant) {
        return new ResolverEvent(instant, "9.9.9.9", "valid", 10L);
    }

    @Test
    void fifteenMinutesWithHourUnitClipsWindowAndCompareExactly() {
        Instant compareFrom = NOW.minus(Duration.ofMinutes(30));
        Instant from = NOW.minus(Duration.ofMinutes(15));
        List<ResolverEvent> events = List.of(
                event(NOW.minus(Duration.ofMinutes(25))), // compare
                event(NOW.minus(Duration.ofMinutes(20))), // compare
                event(NOW.minus(Duration.ofMinutes(10)))); // current
        StatisticsHubService service = serviceWithEvents(events);

        DnsResponse response = service.getDns(Map.of("preset", "15m", "unit", "hour"));
        assertEquals(from, response.context.getFrom());
        assertEquals(NOW, response.context.getTo());
        assertEquals(compareFrom, response.context.getCompareFrom());
        assertEquals(from, response.context.getCompareTo());
        assertEquals(3600L, response.context.getBucketSeconds());

        DnsResponse.ResolverEntry resolver = response.resolvers.get(0);
        assertEquals("unbound", resolver.id);
        assertEquals(1L, resolver.summary.total);
        assertEquals("ok", resolver.aggregateComparison.status);
        assertEquals(2L, ((Number) resolver.aggregateComparison.compareValue).longValue());
        assertEquals(-1L, ((Number) resolver.aggregateComparison.delta).longValue());
        assertEquals(-50.0, resolver.aggregateComparison.deltaPercent);

        StatisticsEnvelope.Series series = response.series.get(0);
        assertEquals(3600L, series.resolutionSeconds);
        assertEquals(1, series.points.size());
        assertEquals(from.toString(), series.points.get(0).get("from"));
        assertEquals(NOW.toString(), series.points.get(0).get("to"));
        assertEquals(1, series.points.get(0).get("valid"));
        assertEquals(1, series.comparePoints.size());
        assertEquals(compareFrom.toString(), series.comparePoints.get(0).get("from"));
        assertEquals(from.toString(), series.comparePoints.get(0).get("to"));
        assertEquals(2, series.comparePoints.get(0).get("valid"));
        assertPointsBounded(response);

        // Overview uses the same resolver data/bucket math.
        OverviewResponse overview = service.getOverview(Map.of("preset", "15m", "unit", "hour"));
        OverviewResponse.KpiCard dnsQueries = overview.kpis.stream()
                .filter(k -> "dns.queries".equals(k.id)).findFirst().orElseThrow();
        assertEquals(1L, dnsQueries.value);
        assertEquals("ok", dnsQueries.comparison.status);
        assertEquals(2L, ((Number) dnsQueries.comparison.compareValue).longValue());
        assertEquals(-1L, ((Number) dnsQueries.comparison.delta).longValue());
    }

    @Test
    void oneHourWithDayUnitClipsBothWindowsAndKeepsBoundaryEventInCurrent() {
        List<ResolverEvent> events = List.of(
                event(Instant.parse("2027-01-01T08:10:00Z")),
                event(Instant.parse("2027-01-01T08:20:00Z")),
                event(Instant.parse("2027-01-01T08:59:00Z")),
                event(Instant.parse("2027-01-01T09:00:00Z")), // boundary -> current
                event(Instant.parse("2027-01-01T09:05:00Z")),
                event(Instant.parse("2027-01-01T09:55:00Z")));
        DnsResponse response = serviceWithEvents(events).getDns(Map.of("preset", "1h", "unit", "day"));
        assertEquals(86400L, response.context.getBucketSeconds());

        DnsResponse.ResolverEntry resolver = response.resolvers.get(0);
        assertEquals(3L, resolver.summary.total);
        assertEquals("ok", resolver.aggregateComparison.status);
        assertEquals(3L, ((Number) resolver.aggregateComparison.compareValue).longValue());
        assertEquals(0L, ((Number) resolver.aggregateComparison.delta).longValue());

        StatisticsEnvelope.Series series = response.series.get(0);
        assertEquals(1, series.points.size());
        assertEquals("2027-01-01T09:00:00Z", series.points.get(0).get("from"));
        assertEquals("2027-01-01T10:00:00Z", series.points.get(0).get("to"));
        assertEquals(3, series.points.get(0).get("valid"));
        assertEquals(1, series.comparePoints.size());
        assertEquals("2027-01-01T08:00:00Z", series.comparePoints.get(0).get("from"));
        assertEquals("2027-01-01T09:00:00Z", series.comparePoints.get(0).get("to"));
        assertEquals(3, series.comparePoints.get(0).get("valid"));
        assertPointsBounded(response);
    }

    @Test
    void fifteenMinutesAutoProducesExactBucketCountsAndBounds() {
        List<ResolverEvent> events = List.of(
                event(Instant.parse("2027-01-01T09:31:00Z")), // compare
                event(Instant.parse("2027-01-01T09:44:59Z")), // compare
                event(Instant.parse("2027-01-01T09:45:00Z")), // boundary -> current
                event(Instant.parse("2027-01-01T09:59:59Z"))); // current
        DnsResponse response = serviceWithEvents(events).getDns(Map.of("preset", "15m"));
        assertEquals(4L, response.context.getBucketSeconds());

        DnsResponse.ResolverEntry resolver = response.resolvers.get(0);
        assertEquals(2L, resolver.summary.total);
        assertEquals("ok", resolver.aggregateComparison.status);
        assertEquals(2L, ((Number) resolver.aggregateComparison.compareValue).longValue());

        StatisticsEnvelope.Series series = response.series.get(0);
        assertEquals(225, series.points.size());
        assertEquals(225, series.comparePoints.size());
        assertEquals("2027-01-01T09:45:00Z", series.points.get(0).get("from"));
        assertEquals("2027-01-01T10:00:00Z", series.points.get(series.points.size() - 1).get("to"));
        assertEquals("2027-01-01T09:30:00Z", series.comparePoints.get(0).get("from"));
        assertEquals("2027-01-01T09:45:00Z", series.comparePoints.get(series.comparePoints.size() - 1).get("to"));
        assertPointsBounded(response);
    }

    @Test
    void sixHoursWithDayUnitClipsBothWindows() {
        List<ResolverEvent> events = List.of(
                event(Instant.parse("2026-12-31T23:00:00Z")), // compare
                event(Instant.parse("2027-01-01T03:00:00Z")), // compare
                event(Instant.parse("2027-01-01T05:00:00Z")), // current
                event(Instant.parse("2027-01-01T09:30:00Z"))); // current
        DnsResponse response = serviceWithEvents(events).getDns(Map.of("preset", "6h", "unit", "day"));
        DnsResponse.ResolverEntry resolver = response.resolvers.get(0);
        assertEquals(2L, resolver.summary.total);
        assertEquals("ok", resolver.aggregateComparison.status);
        assertEquals(2L, ((Number) resolver.aggregateComparison.compareValue).longValue());
        StatisticsEnvelope.Series series = response.series.get(0);
        assertEquals(1, series.points.size());
        assertEquals("2027-01-01T04:00:00Z", series.points.get(0).get("from"));
        assertEquals("2027-01-01T10:00:00Z", series.points.get(0).get("to"));
        assertEquals(2, series.points.get(0).get("valid"));
        assertEquals(1, series.comparePoints.size());
        assertEquals("2026-12-31T22:00:00Z", series.comparePoints.get(0).get("from"));
        assertEquals("2027-01-01T04:00:00Z", series.comparePoints.get(0).get("to"));
        assertEquals(2, series.comparePoints.get(0).get("valid"));
        assertPointsBounded(response);
    }

    @Test
    void customUnalignedRangeClipsLastPartialBucketExactly() {
        Instant from = Instant.parse("2027-01-01T09:37:11Z");
        Instant to = Instant.parse("2027-01-01T09:52:24Z");
        Instant compareFrom = Instant.parse("2027-01-01T09:21:58Z");
        Instant compareTo = from;
        List<ResolverEvent> events = List.of(
                event(Instant.parse("2027-01-01T09:21:57Z")), // before compare window
                event(Instant.parse("2027-01-01T09:21:58Z")), // compare start inclusive
                event(Instant.parse("2027-01-01T09:37:10.500Z")), // compare clipped tail
                event(Instant.parse("2027-01-01T09:37:11Z")), // current start inclusive
                event(Instant.parse("2027-01-01T09:52:23.500Z")), // current clipped tail
                event(Instant.parse("2027-01-01T09:52:24Z")), // current end exclusive
                event(Instant.parse("2027-01-01T09:53:00Z"))); // after window
        DnsResponse response = serviceWithEvents(events).getDns(Map.of(
                "from", from.toString(), "to", to.toString()));
        assertEquals(from, response.context.getFrom());
        assertEquals(to, response.context.getTo());
        assertEquals(compareFrom, response.context.getCompareFrom());
        assertEquals(compareTo, response.context.getCompareTo());
        assertEquals(4L, response.context.getBucketSeconds()); // ceil(913s / 240)

        DnsResponse.ResolverEntry resolver = response.resolvers.get(0);
        assertEquals(2L, resolver.summary.total);
        assertEquals("ok", resolver.aggregateComparison.status);
        assertEquals(2L, ((Number) resolver.aggregateComparison.compareValue).longValue());
        assertEquals(0L, ((Number) resolver.aggregateComparison.delta).longValue());

        StatisticsEnvelope.Series series = response.series.get(0);
        assertEquals(229, series.points.size()); // 228 full 4s buckets + 1s clipped tail
        assertEquals(229, series.comparePoints.size());
        assertEquals(from.toString(), series.points.get(0).get("from"));
        assertEquals(to.toString(), series.points.get(series.points.size() - 1).get("to"));
        assertEquals(compareFrom.toString(), series.comparePoints.get(0).get("from"));
        assertEquals(compareTo.toString(), series.comparePoints.get(series.comparePoints.size() - 1).get("to"));
        Map<String, Object> lastCurrent = series.points.get(series.points.size() - 1);
        assertEquals("2027-01-01T09:52:23Z", lastCurrent.get("from"));
        assertEquals(1, lastCurrent.get("valid"));
        assertPointsBounded(response);
    }

    @Test
    void sameTimeYesterdayAcrossDstStaysBoundedAndCapsPoints() {
        // Europe/Berlin DST starts on 2027-03-28 at 02:00 local. At 03:30 local
        // (01:30Z) the current 1h window spans the skipped hour and "same wall
        // time yesterday" is a 2h window in absolute time.
        clock.set(Instant.parse("2027-03-28T01:30:00Z"));
        List<ResolverEvent> events = List.of(
                event(Instant.parse("2027-03-27T00:40:00Z")), // compare
                event(Instant.parse("2027-03-27T02:20:00Z")), // compare
                event(Instant.parse("2027-03-28T01:20:00Z"))); // current
        DnsResponse response = serviceWithEvents(events).getDns(
                Map.of("preset", "1h", "compare", "sameTimeYesterday"));
        assertEquals(Instant.parse("2027-03-28T00:30:00Z"), response.context.getFrom());
        assertEquals(Instant.parse("2027-03-28T01:30:00Z"), response.context.getTo());
        assertEquals(Instant.parse("2027-03-27T00:30:00Z"), response.context.getCompareFrom());
        assertEquals(Instant.parse("2027-03-27T02:30:00Z"), response.context.getCompareTo());
        assertEquals(Duration.ofHours(2), Duration.between(response.context.getCompareFrom(), response.context.getCompareTo()));
        assertEquals(15L, response.context.getBucketSeconds());

        DnsResponse.ResolverEntry resolver = response.resolvers.get(0);
        assertEquals(1L, resolver.summary.total);
        assertEquals("ok", resolver.aggregateComparison.status);
        assertEquals(2L, ((Number) resolver.aggregateComparison.compareValue).longValue());
        StatisticsEnvelope.Series series = response.series.get(0);
        assertEquals(30L, series.resolutionSeconds);
        assertEquals(120, series.points.size());
        assertEquals(240, series.comparePoints.size());
        assertEquals(response.context.getTo().toString(),
                series.points.get(series.points.size() - 1).get("to"));
        assertEquals(response.context.getCompareTo().toString(),
                series.comparePoints.get(series.comparePoints.size() - 1).get("to"));
        assertPointsBounded(response);
    }

    @Test
    void sameTimeLastWeekAcrossDstStaysBoundedAndExact() {
        // Europe/Berlin DST starts on 2027-03-28 at 01:00Z. Current 24h window ends
        // after the jump; the same local wall time one week earlier is a 25h window.
        clock.set(Instant.parse("2027-03-28T01:30:00Z"));
        List<ResolverEvent> events = List.of(
                event(Instant.parse("2027-03-20T02:00:00Z")), // compare
                event(Instant.parse("2027-03-20T02:20:00Z")), // compare
                event(Instant.parse("2027-03-28T01:20:00Z"))); // current
        DnsResponse response = serviceWithEvents(events).getDns(
                Map.of("preset", "24h", "compare", "sameTimeLastWeek"));
        assertEquals(Instant.parse("2027-03-27T01:30:00Z"), response.context.getFrom());
        assertEquals(Instant.parse("2027-03-28T01:30:00Z"), response.context.getTo());
        assertEquals(Instant.parse("2027-03-20T01:30:00Z"), response.context.getCompareFrom());
        assertEquals(Instant.parse("2027-03-21T02:30:00Z"), response.context.getCompareTo());
        assertEquals(Duration.ofHours(25),
                Duration.between(response.context.getCompareFrom(), response.context.getCompareTo()));

        DnsResponse.ResolverEntry resolver = response.resolvers.get(0);
        assertEquals(1L, resolver.summary.total);
        assertEquals("ok", resolver.aggregateComparison.status);
        assertEquals(2L, ((Number) resolver.aggregateComparison.compareValue).longValue());
        StatisticsEnvelope.Series series = response.series.get(0);
        assertEquals(375L, series.resolutionSeconds); // ceil(25h / 240), capped for compare window
        assertEquals(231, series.points.size());
        assertEquals(240, series.comparePoints.size());
        assertEquals(response.context.getTo().toString(),
                series.points.get(series.points.size() - 1).get("to"));
        assertEquals(response.context.getCompareTo().toString(),
                series.comparePoints.get(series.comparePoints.size() - 1).get("to"));
        assertPointsBounded(response);
    }

    @Test
    void sameTimeLastWeekDoubleDayComparisonStaysBounded() {
        List<ResolverEvent> events = List.of(
                event(Instant.parse("2026-12-24T12:00:00Z")), // compare
                event(Instant.parse("2026-12-25T09:59:00Z")), // compare
                event(Instant.parse("2027-01-01T09:00:00Z"))); // current
        DnsResponse response = serviceWithEvents(events).getDns(
                Map.of("preset", "24h", "compare", "sameTimeLastWeek"));
        assertEquals(Instant.parse("2026-12-31T10:00:00Z"), response.context.getFrom());
        assertEquals(Instant.parse("2027-01-01T10:00:00Z"), response.context.getTo());
        assertEquals(Instant.parse("2026-12-24T10:00:00Z"), response.context.getCompareFrom());
        assertEquals(Instant.parse("2026-12-25T10:00:00Z"), response.context.getCompareTo());

        DnsResponse.ResolverEntry resolver = response.resolvers.get(0);
        assertEquals(1L, resolver.summary.total);
        assertEquals("ok", resolver.aggregateComparison.status);
        assertEquals(2L, ((Number) resolver.aggregateComparison.compareValue).longValue());
        StatisticsEnvelope.Series series = response.series.get(0);
        assertEquals(360L, series.resolutionSeconds);
        assertEquals(240, series.points.size());
        assertEquals(240, series.comparePoints.size());
        assertEquals(response.context.getTo().toString(),
                series.points.get(series.points.size() - 1).get("to"));
        assertEquals(response.context.getCompareTo().toString(),
                series.comparePoints.get(series.comparePoints.size() - 1).get("to"));
        assertPointsBounded(response);
    }

    private static void assertPointsBounded(DnsResponse response) {
        assertNotNull(response.context);
        Instant from = response.context.getFrom();
        Instant to = response.context.getTo();
        Instant compareFrom = response.context.getCompareFrom();
        Instant compareTo = response.context.getCompareTo();
        for (StatisticsEnvelope.Series series : response.series) {
            assertTrue(series.points.size() <= 240, "too many points: " + series.points.size());
            assertTrue(series.comparePoints.size() <= 240, "too many compare points: " + series.comparePoints.size());
            assertPointsBounded(series.points, from, to, series.id);
            if (compareFrom != null && compareTo != null) {
                assertPointsBounded(series.comparePoints, compareFrom, compareTo, series.id + ".compare");
            }
        }
    }

    private static void assertPointsBounded(List<Map<String, Object>> points, Instant from, Instant to, String id) {
        assertFalse(points.isEmpty(), "no points for " + id);
        for (Map<String, Object> point : points) {
            Instant pointFrom = Instant.parse((String) point.get("from"));
            Instant pointTo = Instant.parse((String) point.get("to"));
            assertFalse(pointFrom.isBefore(from), id + " point starts before window: " + pointFrom + " < " + from);
            assertFalse(pointTo.isAfter(to), id + " point extends past window: " + pointTo + " > " + to);
            assertTrue(pointFrom.isBefore(pointTo), id + " non-positive point: " + pointFrom + ".." + pointTo);
        }
        assertEquals(to.toString(), points.get(points.size() - 1).get("to"), id + " last point must end at window end");
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        private void set(Instant instant) {
            this.instant = instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
