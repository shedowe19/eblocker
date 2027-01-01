package org.eblocker.server.common.statistics;

import org.eblocker.server.common.analysis.AnalysisSource;
import org.eblocker.server.common.analysis.AnalysisWindow;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.FilterStats;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.dns.DnsCacheInfo;
import org.eblocker.server.common.data.dns.DnsRating;
import org.eblocker.server.common.data.dns.DnsReliabilityRating;
import org.eblocker.server.common.data.dns.DnsResolvers;
import org.eblocker.server.common.data.dns.DnsResponseTimeRating;
import org.eblocker.server.common.data.dns.NameServerStats;
import org.eblocker.server.common.data.dns.ResolverStats;
import org.eblocker.server.common.developer.DeveloperPrivilegedService;
import org.eblocker.server.common.developer.DeveloperSystemInfo;
import org.eblocker.server.common.network.TorController;
import org.eblocker.server.common.openvpn.OpenVpnService;
import org.eblocker.server.common.openvpn.server.VpnServerStatus;
import org.eblocker.server.common.recorder.DomainRequestRecorder;
import org.eblocker.server.common.recorder.RecordedDomainBin;
import org.eblocker.server.common.recorder.RecordedDomainCounter;
import org.eblocker.server.common.service.FilterStatisticsService;
import org.eblocker.server.common.squid.FailedConnection;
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
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * P1.5 (#96) additive contract tests: DNS timeout breakdown/compareSeries,
 * cache windowScoped honesty model, firewall bin-windowed domains and HTTPS
 * failure series.
 */
class StatisticsP15Test {

    private static final Instant NOW = Instant.parse("2027-01-01T10:00:00Z");
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final String CERT_ERROR = "crtvd:18:X509_V_ERR_DEPTH_ZERO_SELF_SIGNED_CERT";
    private static final String TLS_RESET = "SQUID_TLS_ERR_ACCEPT+TLS_IO_ERR=5+errno=104:system call failure";

    private MutableClock clock;
    private Map<String, Device> devices;
    private DeviceService deviceService;
    private DomainRequestRecorder domainRequestRecorder;
    private FilterStatisticsService filterStatisticsService;
    private DnsStatisticsService dnsStatisticsService;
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
    private DnsCacheInfo cacheInfo;

    @BeforeEach
    void setUp() throws Exception {
        clock = new MutableClock(NOW);
        devices = new LinkedHashMap<>();
        Device device1 = device("device-1", "Living Room", "192.168.1.10");
        device1.setDomainRecordingEnabled(true);
        Device device2 = device("device-2", "Office", "192.168.1.11");
        device2.setDomainRecordingEnabled(true);
        devices.put(device1.getId(), device1);
        devices.put(device2.getId(), device2);

        deviceService = mock(DeviceService.class);
        when(deviceService.getDevices(false)).thenReturn(new ArrayList<>(devices.values()));
        when(deviceService.getDeviceById(anyString())).thenAnswer(inv -> devices.get(inv.getArgument(0)));

        domainRequestRecorder = mock(DomainRequestRecorder.class);
        when(domainRequestRecorder.getRecordedDomainRequests(anyString())).thenReturn(Map.of());
        when(domainRequestRecorder.getRecordedDomainBins(anyString())).thenReturn(List.of());
        when(domainRequestRecorder.getRecordingStart(anyString())).thenReturn(null);
        when(domainRequestRecorder.getRecordingEnd(anyString())).thenReturn(null);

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

        dnsStatisticsService = mock(DnsStatisticsService.class);
        dnsService = mock(DnsService.class);
        dnsResolvers = new DnsResolvers();
        dnsResolvers.setDefaultResolver("unbound");
        when(dnsService.getDnsResolvers()).thenReturn(dnsResolvers);
        cacheInfo = DnsCacheInfo.unavailable(List.of(), null);
        when(dnsService.getCacheInfo()).thenAnswer(inv -> cacheInfo);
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
                id -> devices.containsKey(id));
        systemInfo = new DeveloperSystemInfo(1000.0, 0.1, 2,
                1_000_000L, 500_000L, 250_000L, "/", 1_000_000L, 500_000L, List.of(), List.of());
    }

    private StatisticsHubService newService() {
        return new StatisticsHubService(clock, analysisWindow, deviceService, domainRequestRecorder,
                filterStatisticsService, dnsStatisticsService, dnsService, squidWarningService, appModuleService,
                torController, openVpnService, openVpnServerService, developerPrivilegedService, systemUpdater,
                eventService, () -> systemInfo,
                new StatisticsCache(clock, Duration.ofSeconds(10), 64));
    }

    private static Device device(String id, String name, String ip) {
        Device device = new Device();
        device.setId(id);
        device.setName(name);
        IpAddress parsed = IpAddress.parse(ip);
        device.setIpAddresses(parsed != null ? List.of(parsed) : List.of());
        return device;
    }

    private static NameServerStats ns(String name, int valid, int invalid, int error, int timeout,
                                      long median, long average, long min, long max) {
        return new NameServerStats(name, valid, invalid, error, timeout, average, median, min, max,
                DnsRating.GOOD, DnsReliabilityRating.HIGH, DnsResponseTimeRating.FAST);
    }

    private static ResolverStats bucket(Instant from, Instant to, NameServerStats... stats) {
        return new ResolverStats(from, to, List.of(stats));
    }

    private static RecordedDomainCounter counter(boolean blocked, boolean pattern) {
        RecordedDomainCounter counter = new RecordedDomainCounter();
        counter.update(blocked, pattern);
        return counter;
    }

    // ------------------------------------------------------------------
    // DNS #96: timeout breakdown + compareSeries + per-point timeout fields
    // ------------------------------------------------------------------

    @Test
    void dnsTimeoutBreakdownAndCompareSeriesAreAligned() throws Exception {
        Instant from = NOW.minus(Duration.ofHours(1));
        Instant compareFrom = NOW.minus(Duration.ofHours(2));
        when(dnsStatisticsService.getResolverStatistics(eq("unbound"), any(Instant.class), anyLong(), eq(ChronoUnit.SECONDS)))
                .thenAnswer(inv -> {
                    Instant start = inv.getArgument(1);
                    if (!(start instanceof Instant)) {
                        return List.of();
                    }
                    if (start.equals(from)) {
                        return List.of(
                                bucket(from, from.plusSeconds(15), ns("9.9.9.9", 3, 1, 1, 1, 20, 25, 10, 40)),
                                bucket(from.plusSeconds(15), from.plusSeconds(30), ns("9.9.9.9", 2, 0, 0, 1, 20, 25, 10, 40)));
                    }
                    if (start.equals(compareFrom)) {
                        return List.of(bucket(compareFrom, compareFrom.plusSeconds(15),
                                ns("9.9.9.9", 4, 0, 0, 0, 20, 25, 10, 40)));
                    }
                    return List.of();
                });
        when(dnsStatisticsService.getResolverStatistics(eq("unbound"), eq(from)))
                .thenReturn(new ResolverStats(from, NOW, List.of(
                        ns("9.9.9.9", 5, 1, 1, 2, 20, 25, 10, 40))));

        DnsResponse response = newService().getDns(Map.of("preset", "1h"));
        DnsResponse.ResolverEntry resolver = response.resolvers.get(0);
        DnsResponse.NameServerEntry nameserver = resolver.nameservers.get(0);

        DnsResponse.TimeoutBreakdown resolverTimeouts = resolver.timeouts;
        assertNotNull(resolverTimeouts);
        assertEquals(2L, resolverTimeouts.count);
        assertEquals(9L, resolverTimeouts.total);
        assertEquals(22.22, resolverTimeouts.ratePercent);
        assertEquals("measured", resolverTimeouts.rateStatus);
        assertEquals(0L, resolverTimeouts.compareCount);
        assertEquals(4L, resolverTimeouts.compareTotal);
        assertEquals(0.0, resolverTimeouts.compareRatePercent);
        assertEquals("ok", resolverTimeouts.comparison.status);
        assertEquals(0L, ((Number) resolverTimeouts.comparison.compareValue).longValue());
        assertEquals(2L, ((Number) resolverTimeouts.comparison.delta).longValue());
        assertNull(resolverTimeouts.comparison.deltaPercent);
        assertEquals("ok", resolverTimeouts.rateComparison.status);
        assertEquals(0.0, resolverTimeouts.rateComparison.compareValue);
        assertEquals(22.22, ((Number) resolverTimeouts.rateComparison.delta).doubleValue());
        assertNull(resolverTimeouts.rateComparison.deltaPercent);

        assertEquals(2L, nameserver.timeouts.count);
        assertEquals(9L, nameserver.timeouts.total);
        assertEquals(22.22, nameserver.timeouts.ratePercent);
        assertEquals("ok", nameserver.timeouts.comparison.status);
        assertEquals(0L, nameserver.timeouts.compareCount);
        assertEquals(4L, nameserver.timeouts.compareTotal);
        assertEquals(0.0, nameserver.timeouts.rateComparison.compareValue);

        StatisticsEnvelope.Series series = response.series.get(0);
        assertEquals(2, series.points.size());
        assertEquals(6L, series.points.get(0).get("total"));
        assertEquals(16.67, series.points.get(0).get("timeoutRatePercent"));
        assertEquals(3L, series.points.get(1).get("total"));
        assertEquals(33.33, series.points.get(1).get("timeoutRatePercent"));
        assertEquals(4L, series.comparePoints.get(0).get("total"));
        assertEquals(0.0, series.comparePoints.get(0).get("timeoutRatePercent"));

        assertEquals(1, response.compareSeries.size());
        DnsResponse.CompareSeries compareSeries = response.compareSeries.get(0);
        assertEquals("dns.compare.unbound.9.9.9.9", compareSeries.id);
        assertEquals(series.id, compareSeries.windowSeriesId);
        assertEquals("unbound", compareSeries.resolver);
        assertEquals("9.9.9.9", compareSeries.nameServer);
        assertEquals("compare", compareSeries.scope);
        assertEquals("ok", compareSeries.status);
        assertEquals(compareFrom.toString(), compareSeries.from);
        assertEquals(from.toString(), compareSeries.to);
        assertEquals(15L, compareSeries.resolutionSeconds);
        assertEquals(1, compareSeries.points.size());
        assertEquals(series.comparePoints.get(0), compareSeries.points.get(0));
        assertEquals(compareSeries.id, nameserver.compareSeriesId);

        // compare=none keeps the model shape with honest unavailable markers.
        when(dnsStatisticsService.getResolverStatistics(eq("unbound"), any(Instant.class), anyLong(), eq(ChronoUnit.SECONDS)))
                .thenAnswer(inv -> {
                    Instant start = inv.getArgument(1);
                    if (start instanceof Instant && start.equals(from)) {
                        return List.of(bucket(from, from.plusSeconds(15), ns("9.9.9.9", 3, 0, 0, 1, 20, 25, 10, 40)));
                    }
                    return List.of();
                });
        DnsResponse noCompare = newService().getDns(Map.of("preset", "1h", "compare", "none"));
        DnsResponse.ResolverEntry noCompareResolver = noCompare.resolvers.get(0);
        assertEquals("unavailable", noCompareResolver.timeouts.comparison.status);
        assertEquals("no_comparison", noCompareResolver.timeouts.comparison.reason);
        assertEquals("unavailable", noCompareResolver.timeouts.rateComparison.status);
        assertEquals("no_comparison", noCompareResolver.timeouts.rateComparison.reason);
        assertNull(noCompareResolver.timeouts.compareCount);
        assertEquals(1, noCompare.compareSeries.size());
        assertEquals("unavailable", noCompare.compareSeries.get(0).status);
        assertEquals("no_comparison", noCompare.compareSeries.get(0).reason);
        assertNull(noCompare.compareSeries.get(0).from);
        assertTrue(noCompare.compareSeries.get(0).points.isEmpty());

        // compare fetch failure propagates unavailable/source_unavailable consistently.
        when(dnsStatisticsService.getResolverStatistics(eq("unbound"), any(Instant.class), anyLong(), eq(ChronoUnit.SECONDS)))
                .thenAnswer(inv -> {
                    Instant start = inv.getArgument(1);
                    if (!(start instanceof Instant)) {
                        return List.of();
                    }
                    if (start.equals(from)) {
                        return List.of(bucket(from, from.plusSeconds(15), ns("9.9.9.9", 3, 0, 0, 1, 20, 25, 10, 40)));
                    }
                    if (start.equals(compareFrom)) {
                        throw new RuntimeException("compare down");
                    }
                    return List.of();
                });
        DnsResponse failedCompare = newService().getDns(Map.of("preset", "1h"));
        DnsResponse.ResolverEntry failedResolver = failedCompare.resolvers.get(0);
        assertEquals("unavailable", failedResolver.aggregateComparison.status);
        assertEquals("source_unavailable", failedResolver.aggregateComparison.reason);
        assertEquals("unavailable", failedResolver.timeouts.comparison.status);
        assertEquals("source_unavailable", failedResolver.timeouts.comparison.reason);
        assertEquals("unavailable", failedResolver.timeouts.rateComparison.status);
        assertEquals("source_unavailable", failedResolver.timeouts.rateComparison.reason);
        assertEquals(1, failedCompare.compareSeries.size());
        assertEquals("unavailable", failedCompare.compareSeries.get(0).status);
        assertEquals("source_unavailable", failedCompare.compareSeries.get(0).reason);
        assertTrue(failedCompare.compareSeries.get(0).points.isEmpty());
        assertEquals("unavailable", failedResolver.nameservers.get(0).timeouts.comparison.status);
        assertEquals("source_unavailable", failedResolver.nameservers.get(0).timeouts.comparison.reason);
    }

    @Test
    void dnsTimeoutBreakdownEmptyWindowUsesSourceReasonAndInsufficientData() throws Exception {
        when(dnsStatisticsService.getResolverStatistics(eq("unbound"), any(Instant.class), anyLong(), eq(ChronoUnit.SECONDS)))
                .thenReturn(List.of());
        DnsResponse response = newService().getDns(Map.of("preset", "1h"));
        DnsResponse.ResolverEntry resolver = response.resolvers.get(0);
        assertEquals("missing", resolver.status);
        assertNotNull(resolver.timeouts);
        assertEquals(0L, resolver.timeouts.count);
        assertEquals(0L, resolver.timeouts.total);
        assertNull(resolver.timeouts.ratePercent);
        assertEquals("missing", resolver.timeouts.rateStatus);
        assertEquals("no_data", resolver.timeouts.rateReason);
        assertEquals("insufficientData", resolver.timeouts.comparison.status);
        assertEquals("no_data", resolver.timeouts.comparison.reason);
        assertEquals("insufficientData", resolver.timeouts.rateComparison.status);
        assertEquals("no_data", resolver.timeouts.rateComparison.reason);
        assertTrue(response.compareSeries.isEmpty());

        // Timeout-only window reports a 100% timeout rate with known denominator.
        Instant from = NOW.minus(Duration.ofHours(1));
        when(dnsStatisticsService.getResolverStatistics(eq("unbound"), any(Instant.class), anyLong(), eq(ChronoUnit.SECONDS)))
                .thenAnswer(inv -> {
                    Instant start = inv.getArgument(1);
                    if (start instanceof Instant && start.equals(from)) {
                        return List.of(bucket(from, from.plusSeconds(15), ns("9.9.9.9", 0, 0, 0, 3, 0, 0, 0, 0)));
                    }
                    return List.of();
                });
        when(dnsStatisticsService.getResolverStatistics(eq("unbound"), eq(from)))
                .thenReturn(new ResolverStats(from, NOW, List.of(
                        ns("9.9.9.9", 0, 0, 0, 3, 0, 0, 0, 0))));
        DnsResponse timeoutOnly = newService().getDns(Map.of("preset", "1h", "compare", "none"));
        DnsResponse.ResolverEntry timeoutResolver = timeoutOnly.resolvers.get(0);
        assertEquals(3L, timeoutResolver.timeouts.count);
        assertEquals(3L, timeoutResolver.timeouts.total);
        assertEquals(100.0, timeoutResolver.timeouts.ratePercent);
        assertEquals("measured", timeoutResolver.timeouts.rateStatus);
        assertEquals(100.0, timeoutOnly.series.get(0).points.get(0).get("timeoutRatePercent"));
    }

    // ------------------------------------------------------------------
    // DNS cache window/since-boot split (#96 honest deferral)
    // ------------------------------------------------------------------

    @Test
    void cacheWindowScopedIsHonestlyMarkedUnavailableWhileLegacySnapshotStaysStable() throws Exception {
        cacheInfo = new DnsCacheInfo(true, 75, 25, 75.0, 1767000000000L, 1767003600000L,
                1767001000000L, 1766990000000L, 3, 2, List.of(), null);
        DnsResponse response = newService().getDns(Map.of("preset", "1h"));
        DnsResponse.CacheBlock cache = response.cache;

        // Legacy snapshot fields keep their exact prior semantics.
        assertEquals("partial", cache.status);
        assertEquals("not_window_scoped", cache.reason);
        assertEquals(75L, cache.hits);
        assertEquals(25L, cache.misses);
        assertEquals(100L, cache.totalLookups);
        assertEquals(75.0, cache.hitRate);
        assertEquals("measured", cache.hitRateStatus);
        assertEquals("partial", cache.windowStatus);
        assertEquals("not_window_scoped", cache.windowReason);
        assertEquals("insufficientData", cache.comparison.status);
        assertEquals("not_window_scoped", cache.comparison.reason);
        assertEquals(3L, cache.sinceBoot.restarts);
        assertEquals(2L, cache.sinceBoot.flushes);

        // New window-scoped model is explicitly unavailable (no time dimension).
        assertEquals(Boolean.FALSE, cache.windowScoped);
        assertEquals("no_time_dimension", cache.windowScopedReason);
        assertNotNull(cache.windowScopedNote);
        assertTrue(cache.windowScopedNote.contains("dns_cache_stats"));
        assertNotNull(cache.windowCounters);
        assertEquals("missing", cache.windowCounters.status);
        assertEquals("no_time_dimension", cache.windowCounters.reason);
        assertEquals(response.context.getFrom().toString(), cache.windowCounters.from);
        assertEquals(response.context.getTo().toString(), cache.windowCounters.to);
        assertEquals(response.context.getCaptureStart().toString(), cache.windowCounters.captureStart);
        assertNull(cache.windowCounters.hits);
        assertNull(cache.windowCounters.misses);
        assertNull(cache.windowCounters.totalLookups);
        assertNull(cache.windowCounters.hitRate);
        assertEquals("missing", cache.windowCounters.hitRateStatus);
        assertEquals("no_time_dimension", cache.windowCounters.hitRateReason);
        assertEquals("insufficientData", cache.windowCounters.comparison.status);
        assertEquals("not_window_scoped", cache.windowCounters.comparison.reason);
        assertEquals(response.context.getCompareFrom().toString(), cache.windowCounters.comparison.compareFrom);
        assertEquals(response.context.getCompareTo().toString(), cache.windowCounters.comparison.compareTo);

        DnsResponse noCompare = newService().getDns(Map.of("preset", "1h", "compare", "none"));
        assertEquals("unavailable", noCompare.cache.windowCounters.comparison.status);
        assertEquals("no_comparison", noCompare.cache.windowCounters.comparison.reason);
        assertEquals(Boolean.FALSE, noCompare.cache.windowScoped);
        assertEquals("no_time_dimension", noCompare.cache.windowScopedReason);

        cacheInfo = DnsCacheInfo.unavailable(List.of(), null);
        DnsResponse unavailable = newService().getDns(Map.of("preset", "1h"));
        assertEquals("missing", unavailable.cache.status);
        assertEquals("no_data", unavailable.cache.reason);
        assertEquals(Boolean.FALSE, unavailable.cache.windowScoped);
        assertEquals("no_time_dimension", unavailable.cache.windowScopedReason);
        assertEquals("missing", unavailable.cache.windowCounters.status);
        assertEquals("no_data", unavailable.cache.windowCounters.reason);
    }

    // ------------------------------------------------------------------
    // Firewall windowed domain aggregates from recorder bins (#96)
    // ------------------------------------------------------------------

    @Test
    void firewallWindowDomainsAggregateUniqueDomainsFromBinsAndKeepLegacyFields() throws Exception {
        Instant windowFrom = NOW.minus(Duration.ofHours(1));
        RecordedDomainBin before = new RecordedDomainBin(NOW.minus(Duration.ofHours(2)), windowFrom);
        before.update("old.example", false, false);
        RecordedDomainBin inside1 = new RecordedDomainBin(windowFrom, NOW);
        inside1.update("blocked.example", true, false);
        inside1.update("blocked.example", true, false);
        inside1.update("patternmix.example", true, true);
        inside1.update("patternmix.example", false, true);
        RecordedDomainBin boundary = new RecordedDomainBin(NOW.minus(Duration.ofMinutes(30)), NOW.plus(Duration.ofMinutes(30)));
        boundary.update("boundary.example", false, false);
        RecordedDomainBin after = new RecordedDomainBin(NOW, NOW.plus(Duration.ofHours(1)));
        after.update("future.example", false, false);
        RecordedDomainBin inside2 = new RecordedDomainBin(windowFrom, NOW);
        inside2.update("blocked.example", false, false);
        inside2.update("allowed2.example", false, false);
        when(domainRequestRecorder.getRecordedDomainBins("device-1"))
                .thenReturn(List.of(before, boundary, inside1, after));
        when(domainRequestRecorder.getRecordedDomainBins("device-2"))
                .thenReturn(List.of(inside2));

        FirewallResponse response = newService().getFirewall(Map.of("preset", "1h"));
        // Legacy fields remain unchanged (recorder request map is empty -> missing/no_data).
        assertEquals("missing", response.domains.status);
        assertEquals("no_data", response.domains.reason);
        assertTrue(response.topDomains.isEmpty());
        assertEquals(0, response.totalDomains);

        FirewallResponse.WindowDomainAggregate window = response.windowDomains;
        assertNotNull(window);
        assertEquals("partial", window.status);
        assertEquals("bin_resolution", window.reason);
        assertEquals("2027-01-01T09:00:00Z", window.from);
        assertEquals("2027-01-01T10:00:00Z", window.to);
        assertEquals("2027-01-01T09:00:00Z", window.coveredFrom);
        assertEquals("2027-01-01T10:30:00Z", window.coveredTo);
        assertEquals(3600L, window.resolutionSeconds);
        assertEquals(3, window.binsIncluded);
        assertEquals(1, window.boundaryBins);
        assertTrue(window.boundaryPartial);
        assertEquals(4L, window.domains.total);
        assertEquals(4, window.totalDomains);
        assertEquals(2L, window.domains.partiallyBlocked);
        assertEquals(2L, window.domains.allowed);
        assertEquals(0L, window.domains.blocked);
        assertEquals(5L, window.domains.dnsRequests);
        assertEquals(2L, window.domains.patternDecisions);
        assertEquals("partial", window.domains.status);
        assertEquals("bin_resolution", window.domains.reason);
        assertEquals(4, window.topDomains.size());
        Map<String, FirewallResponse.TopDomain> topByDomain = new LinkedHashMap<>();
        for (FirewallResponse.TopDomain top : window.topDomains) {
            topByDomain.put(top.domain, top);
        }
        assertEquals("partiallyBlocked", topByDomain.get("blocked.example").status);
        assertEquals(3L, topByDomain.get("blocked.example").requests);
        assertEquals(2L, topByDomain.get("blocked.example").blockedRequests);
        assertEquals(1L, topByDomain.get("blocked.example").allowedRequests);
        assertEquals("partiallyBlocked", topByDomain.get("patternmix.example").status);
        assertEquals("allowed", topByDomain.get("allowed2.example").status);
        assertEquals("allowed", topByDomain.get("boundary.example").status);
        assertFalse(topByDomain.containsKey("old.example"));
        assertFalse(topByDomain.containsKey("future.example"));

        AnalysisSource windowSource = response.sources.stream()
                .filter(s -> "domain.recorder.window".equals(s.getId())).findFirst().orElseThrow();
        assertEquals("partial", windowSource.getStatus());
        assertEquals("bin_resolution", windowSource.getReason());
        assertEquals(windowFrom, windowSource.getCaptureStart());

        // Device filter restricts window bins to the selected device.
        FirewallResponse filtered = newService().getFirewall(Map.of("preset", "1h", "deviceId", "device-1"));
        assertEquals(3L, filtered.windowDomains.totalDomains);
        assertEquals(1L, filtered.windowDomains.domains.blocked);
        assertEquals(1L, filtered.windowDomains.domains.partiallyBlocked);
        assertEquals(1L, filtered.windowDomains.domains.allowed);
        assertEquals(3L, filtered.windowDomains.domains.dnsRequests);
        assertTrue(filtered.deviceFilter.supported);
        assertTrue(filtered.deviceFilter.applied);
        assertFalse(filtered.windowDomains.topDomains.stream().anyMatch(t -> "allowed2.example".equals(t.domain)));
    }

    @Test
    void firewallWindowDomainsReportMissingNoDataAndSourceUnavailable() throws Exception {
        when(domainRequestRecorder.getRecordedDomainBins(anyString())).thenReturn(List.of());
        FirewallResponse empty = newService().getFirewall(Map.of("preset", "1h"));
        assertEquals("missing", empty.windowDomains.status);
        assertEquals("no_data", empty.windowDomains.reason);
        assertEquals(0, empty.windowDomains.binsIncluded);
        assertEquals(0L, empty.windowDomains.totalDomains);
        assertEquals("missing", empty.sources.stream().filter(s -> "domain.recorder.window".equals(s.getId()))
                .findFirst().orElseThrow().getStatus());
        assertEquals("no_data", empty.sources.stream().filter(s -> "domain.recorder.window".equals(s.getId()))
                .findFirst().orElseThrow().getReason());

        when(domainRequestRecorder.getRecordedDomainBins(anyString())).thenThrow(new RuntimeException("bins down"));
        FirewallResponse failed = newService().getFirewall(Map.of("preset", "1h"));
        assertEquals("missing", failed.windowDomains.status);
        assertEquals("source_unavailable", failed.windowDomains.reason);
        assertEquals("source_unavailable", failed.sources.stream()
                .filter(s -> "domain.recorder.window".equals(s.getId())).findFirst().orElseThrow().getReason());
    }

    // ------------------------------------------------------------------
    // HTTPS windowed failure series (#96)
    // ------------------------------------------------------------------

    @Test
    void httpsFailureSeriesBucketsOccurrencesWithinWindowAndCompare() throws Exception {
        when(squidWarningService.isEnabled()).thenReturn(true);
        FailedConnection cert = new FailedConnection(List.of("device-1"), List.of("cert.example"),
                List.of(CERT_ERROR), NOW.minus(Duration.ofMinutes(10)),
                List.of(NOW.minus(Duration.ofMinutes(80)), NOW.minus(Duration.ofMinutes(50)), NOW.minus(Duration.ofMinutes(10))),
                3, NOW.minus(Duration.ofMinutes(80)));
        FailedConnection reset = new FailedConnection(List.of("device-1"), List.of("reset.example"),
                List.of(TLS_RESET), NOW.minus(Duration.ofMinutes(30)),
                List.of(NOW.minus(Duration.ofMinutes(30))), 1, NOW.minus(Duration.ofMinutes(30)));
        FailedConnection other = new FailedConnection(List.of("device-1"), List.of("other.example"),
                List.of("weird failure"), NOW.minus(Duration.ofMinutes(5)),
                List.of(NOW.minus(Duration.ofMinutes(5))), 1, NOW.minus(Duration.ofMinutes(5)));
        when(squidWarningService.updatedFailedConnections()).thenReturn(List.of(cert, reset, other));

        HttpsResponse response = newService().getHttps(Map.of("preset", "1h"));
        assertEquals(4L, response.windowErrorCount);
        assertEquals(1, response.series.size());
        StatisticsEnvelope.Series series = response.series.get(0);
        assertEquals("https.failures", series.id);
        assertEquals("window", series.scope);
        assertEquals("count", series.unit);
        assertEquals("measured", series.status);
        assertEquals(15L, series.resolutionSeconds);
        assertEquals(response.captureStart, series.captureStart);
        assertEquals(240, series.points.size());
        assertEquals(240, series.comparePoints.size());
        assertEquals("ok", series.compareStatus);
        assertNull(series.compareReason);
        assertPointsBounded(series.points, response.context.getFrom(), response.context.getTo());
        assertPointsBounded(series.comparePoints, response.context.getCompareFrom(), response.context.getCompareTo());
        assertEquals("2027-01-01T09:00:00Z", series.points.get(0).get("from"));
        assertEquals("2027-01-01T09:00:15Z", series.points.get(0).get("to"));
        assertEquals("2027-01-01T10:00:00Z", series.points.get(239).get("to"));
        assertEquals(4L, sum(series.points, "count"));
        assertEquals(2L, sum(series.points, "certError"));
        assertEquals(1L, sum(series.points, "tlsReset"));
        assertEquals(1L, sum(series.points, "other"));
        assertEquals(1L, sum(series.comparePoints, "count"));
        assertEquals(1L, sum(series.comparePoints, "certError"));
        Map<String, Object> certPoint = pointAt(series.points, NOW.minus(Duration.ofMinutes(10)));
        assertEquals(1L, certPoint.get("count"));
        assertEquals(1L, certPoint.get("certError"));
        assertEquals(0L, certPoint.get("tlsReset"));
        assertEquals(0L, certPoint.get("other"));

        // compare=none keeps the series and marks comparison unavailable.
        HttpsResponse noCompare = newService().getHttps(Map.of("preset", "1h", "compare", "none"));
        assertEquals("unavailable", noCompare.series.get(0).compareStatus);
        assertEquals("no_comparison", noCompare.series.get(0).compareReason);
        assertTrue(noCompare.series.get(0).comparePoints.isEmpty());

        // Untimed connections stay out of buckets and mark source/series partial.
        FailedConnection untimed = new FailedConnection(List.of("device-1"), List.of("untimed.example"),
                List.of("weird failure"), null, null, 0, null);
        when(squidWarningService.updatedFailedConnections()).thenReturn(List.of(cert, reset, other, untimed));
        HttpsResponse partial = newService().getHttps(Map.of("preset", "1h"));
        assertEquals(1L, partial.untimedConnections);
        assertEquals(4L, sum(partial.series.get(0).points, "count"));
        assertEquals("partial", partial.series.get(0).status);
        assertEquals("missing_timestamps", partial.series.get(0).reason);

        // Device filter partial status propagates to the series.
        FailedConnection device2 = new FailedConnection(List.of("device-2"), List.of("device2.example"),
                List.of("weird failure"), NOW.minus(Duration.ofMinutes(20)),
                List.of(NOW.minus(Duration.ofMinutes(20))), 1, NOW.minus(Duration.ofMinutes(20)));
        when(squidWarningService.updatedFailedConnections()).thenReturn(List.of(cert, reset, other, device2));
        HttpsResponse filtered = newService().getHttps(Map.of("preset", "1h", "deviceId", "device-2"));
        assertEquals(1L, filtered.windowErrorCount);
        assertEquals(1L, sum(filtered.series.get(0).points, "count"));
        assertEquals("partial", filtered.series.get(0).status);
        assertEquals("device_filter_partial", filtered.series.get(0).reason);
        assertTrue(filtered.deviceFilter.partial);

        // Empty data still yields a valid zeroed series with insufficientData compare.
        when(squidWarningService.updatedFailedConnections()).thenReturn(List.of());
        HttpsResponse empty = newService().getHttps(Map.of("preset", "1h"));
        assertEquals("https.failures", empty.series.get(0).id);
        assertEquals(0L, sum(empty.series.get(0).points, "count"));
        assertEquals(240, empty.series.get(0).points.size());
        assertEquals("insufficientData", empty.series.get(0).compareStatus);
        assertEquals("no_data", empty.series.get(0).compareReason);

        // Source failure marks the series missing and returns no fabricated points.
        when(squidWarningService.updatedFailedConnections()).thenThrow(new RuntimeException("squid down"));
        HttpsResponse failed = newService().getHttps(Map.of("preset", "1h"));
        StatisticsEnvelope.Series failedSeries = failed.series.get(0);
        assertEquals("missing", failedSeries.status);
        assertEquals("source_unavailable", failedSeries.reason);
        assertTrue(failedSeries.points.isEmpty());
        assertTrue(failedSeries.comparePoints.isEmpty());
        assertEquals("unavailable", failedSeries.compareStatus);
        assertEquals("source_unavailable", failedSeries.compareReason);
    }

    @Test
    void httpsFailureSeriesHandlesUnalignedCustomRangesAndDstComparison() throws Exception {
        Instant from = Instant.parse("2027-01-01T09:37:11Z");
        Instant to = Instant.parse("2027-01-01T09:52:24Z");
        when(squidWarningService.isEnabled()).thenReturn(true);
        FailedConnection connection = new FailedConnection(List.of("device-1"), List.of("cert.example"),
                List.of(CERT_ERROR), Instant.parse("2027-01-01T09:52:23.500Z"),
                List.of(Instant.parse("2027-01-01T09:21:58Z"), Instant.parse("2027-01-01T09:37:10.500Z"),
                        Instant.parse("2027-01-01T09:37:11Z"), Instant.parse("2027-01-01T09:52:23.500Z"),
                        Instant.parse("2027-01-01T09:52:24Z"), Instant.parse("2027-01-01T09:53:00Z")),
                6, Instant.parse("2027-01-01T09:21:58Z"));
        when(squidWarningService.updatedFailedConnections()).thenReturn(List.of(connection));

        HttpsResponse custom = newService().getHttps(Map.of("from", from.toString(), "to", to.toString()));
        StatisticsEnvelope.Series customSeries = custom.series.get(0);
        assertEquals(4L, customSeries.resolutionSeconds);
        assertEquals(229, customSeries.points.size());
        assertEquals(229, customSeries.comparePoints.size());
        assertEquals(2L, sum(customSeries.points, "count")); // start inclusive + clipped tail; end exclusive
        assertEquals(2L, sum(customSeries.comparePoints, "count"));
        assertEquals(from.toString(), customSeries.points.get(0).get("from"));
        assertEquals(to.toString(), customSeries.points.get(228).get("to"));
        assertEquals(custom.context.getCompareFrom().toString(), customSeries.comparePoints.get(0).get("from"));
        assertEquals(custom.context.getCompareTo().toString(), customSeries.comparePoints.get(228).get("to"));
        assertPointsBounded(customSeries.points, custom.context.getFrom(), custom.context.getTo());
        assertPointsBounded(customSeries.comparePoints, custom.context.getCompareFrom(), custom.context.getCompareTo());

        // sameTimeYesterday across DST is bounded to ≤240 points and aligned to both windows.
        clock.set(Instant.parse("2027-03-28T01:30:00Z"));
        FailedConnection compare = new FailedConnection(List.of("device-1"), List.of("cert.example"),
                List.of(CERT_ERROR), Instant.parse("2027-03-27T02:20:00Z"),
                List.of(Instant.parse("2027-03-27T00:40:00Z"), Instant.parse("2027-03-27T02:20:00Z"),
                        Instant.parse("2027-03-28T01:20:00Z")),
                3, Instant.parse("2027-03-27T00:40:00Z"));
        when(squidWarningService.updatedFailedConnections()).thenReturn(List.of(compare));
        HttpsResponse dst = newService().getHttps(Map.of("preset", "1h", "compare", "sameTimeYesterday"));
        StatisticsEnvelope.Series dstSeries = dst.series.get(0);
        assertEquals(30L, dstSeries.resolutionSeconds);
        assertEquals(120, dstSeries.points.size());
        assertEquals(240, dstSeries.comparePoints.size());
        assertEquals(1L, sum(dstSeries.points, "count"));
        assertEquals(2L, sum(dstSeries.comparePoints, "count"));
        assertEquals(dst.context.getTo().toString(), dstSeries.points.get(119).get("to"));
        assertEquals(dst.context.getCompareTo().toString(), dstSeries.comparePoints.get(239).get("to"));
        assertPointsBounded(dstSeries.points, dst.context.getFrom(), dst.context.getTo());
        assertPointsBounded(dstSeries.comparePoints, dst.context.getCompareFrom(), dst.context.getCompareTo());
    }

    @Test
    void dnsTimeoutBreakdownSourceUnavailableUsesSourceReason() throws Exception {
        Instant from = NOW.minus(Duration.ofHours(1));
        when(dnsStatisticsService.getResolverStatistics(eq("unbound"), any(Instant.class), anyLong(), eq(ChronoUnit.SECONDS)))
                .thenAnswer(inv -> {
                    Instant start = inv.getArgument(1);
                    if (start instanceof Instant && start.equals(from)) {
                        throw new RuntimeException("current source down");
                    }
                    return List.of();
                });
        DnsResponse response = newService().getDns(Map.of("preset", "1h"));
        DnsResponse.ResolverEntry resolver = response.resolvers.get(0);
        assertEquals("missing", resolver.status);
        assertEquals("source_unavailable", resolver.reason);
        assertEquals("missing", resolver.timeouts.rateStatus);
        assertEquals("source_unavailable", resolver.timeouts.rateReason);
        assertEquals("unavailable", resolver.timeouts.comparison.status);
        assertEquals("source_unavailable", resolver.timeouts.comparison.reason);
        assertEquals("unavailable", resolver.timeouts.rateComparison.status);
        assertEquals("source_unavailable", resolver.timeouts.rateComparison.reason);
    }

    @Test
    void firewallWindowDomainsNullRecorderAlignsWithLegacySourceUnavailable() throws Exception {
        StatisticsHubService serviceWithNullRecorder = new StatisticsHubService(clock, analysisWindow,
                deviceService, null, filterStatisticsService, dnsStatisticsService, dnsService,
                squidWarningService, appModuleService, torController, openVpnService, openVpnServerService,
                developerPrivilegedService, systemUpdater, eventService, () -> systemInfo,
                new StatisticsCache(clock, Duration.ofSeconds(10), 64));
        FirewallResponse response = serviceWithNullRecorder.getFirewall(Map.of("preset", "1h"));
        assertEquals("missing", response.domains.status);
        assertEquals("source_unavailable", response.domains.reason);
        assertEquals("missing", response.windowDomains.status);
        assertEquals("source_unavailable", response.windowDomains.reason);
        assertEquals("missing", response.sources.stream().filter(s -> "domain.recorder".equals(s.getId()))
                .findFirst().orElseThrow().getStatus());
        assertEquals("source_unavailable", response.sources.stream().filter(s -> "domain.recorder".equals(s.getId()))
                .findFirst().orElseThrow().getReason());
        assertEquals("missing", response.sources.stream().filter(s -> "domain.recorder.window".equals(s.getId()))
                .findFirst().orElseThrow().getStatus());
        assertEquals("source_unavailable", response.sources.stream().filter(s -> "domain.recorder.window".equals(s.getId()))
                .findFirst().orElseThrow().getReason());
    }

    @Test
    void httpsFailureSeriesOnePassMatchesBruteForceBuckets() throws Exception {
        when(squidWarningService.isEnabled()).thenReturn(true);
        Instant from = Instant.parse("2027-01-01T09:37:11Z");
        Instant to = Instant.parse("2027-01-01T09:52:24Z");
        FailedConnection cert = new FailedConnection(List.of("device-1"), List.of("cert.example"),
                List.of(CERT_ERROR), Instant.parse("2027-01-01T09:50:00Z"),
                List.of(Instant.parse("2027-01-01T09:21:58Z"), Instant.parse("2027-01-01T09:37:11Z"),
                        Instant.parse("2027-01-01T09:37:15Z"), Instant.parse("2027-01-01T09:40:00Z"),
                        Instant.parse("2027-01-01T09:52:23.999Z")),
                5, Instant.parse("2027-01-01T09:21:58Z"));
        FailedConnection reset = new FailedConnection(List.of("device-1"), List.of("reset.example"),
                List.of(TLS_RESET), Instant.parse("2027-01-01T09:45:00Z"),
                List.of(Instant.parse("2027-01-01T09:24:00Z"), Instant.parse("2027-01-01T09:45:00Z")),
                2, Instant.parse("2027-01-01T09:24:00Z"));
        FailedConnection other = new FailedConnection(List.of("device-1"), List.of("other.example"),
                List.of("weird failure", CERT_ERROR), Instant.parse("2027-01-01T09:49:00Z"),
                List.of(Instant.parse("2027-01-01T09:36:00Z"), Instant.parse("2027-01-01T09:49:00Z")),
                2, Instant.parse("2027-01-01T09:36:00Z"));
        when(squidWarningService.updatedFailedConnections()).thenReturn(List.of(cert, reset, other));

        HttpsResponse response = newService().getHttps(Map.of("from", from.toString(), "to", to.toString()));
        StatisticsEnvelope.Series series = response.series.get(0);
        assertEquals(4L, series.resolutionSeconds);
        assertEquals(229, series.points.size());
        assertEquals(229, series.comparePoints.size());

        // Independent brute-force reference over the same occurrences (P1 semantics).
        List<TimedOccurrence> windowOccurrences = List.of(
                new TimedOccurrence(Instant.parse("2027-01-01T09:37:11Z"), List.of(CERT_ERROR)),
                new TimedOccurrence(Instant.parse("2027-01-01T09:37:15Z"), List.of(CERT_ERROR)),
                new TimedOccurrence(Instant.parse("2027-01-01T09:40:00Z"), List.of(CERT_ERROR)),
                new TimedOccurrence(Instant.parse("2027-01-01T09:45:00Z"), List.of(TLS_RESET)),
                new TimedOccurrence(Instant.parse("2027-01-01T09:49:00Z"), List.of("OTHER", CERT_ERROR)),
                new TimedOccurrence(Instant.parse("2027-01-01T09:52:23.999Z"), List.of(CERT_ERROR)));
        // "OTHER" normalized to OTHER category by production mapping; brute force uses same categories.
        assertBucketsEqual(series.points, from, to, 4, windowOccurrences);
        List<TimedOccurrence> compareOccurrences = List.of(
                new TimedOccurrence(Instant.parse("2027-01-01T09:21:58Z"), List.of(CERT_ERROR)),
                new TimedOccurrence(Instant.parse("2027-01-01T09:24:00Z"), List.of(TLS_RESET)),
                new TimedOccurrence(Instant.parse("2027-01-01T09:36:00Z"), List.of("OTHER", CERT_ERROR)));
        assertBucketsEqual(series.comparePoints, response.context.getCompareFrom(), response.context.getCompareTo(),
                4, compareOccurrences);
        assertEquals(6L, sum(series.points, "count"));
        assertEquals(5L, sum(series.points, "certError"));
        assertEquals(1L, sum(series.points, "tlsReset"));
        assertEquals(1L, sum(series.points, "other"));
        assertEquals(3L, sum(series.comparePoints, "count"));
        assertEquals(2L, sum(series.comparePoints, "certError"));
        assertEquals(1L, sum(series.comparePoints, "tlsReset"));
        assertEquals(1L, sum(series.comparePoints, "other"));
        assertPointsBounded(series.points, from, to);
        assertPointsBounded(series.comparePoints, response.context.getCompareFrom(), response.context.getCompareTo());
    }

    private static void assertBucketsEqual(List<Map<String, Object>> points, Instant from, Instant to,
                                           long stepSeconds, List<TimedOccurrence> occurrences) {
        long rangeMillis = Duration.between(from, to).toMillis();
        long stepMillis = stepSeconds * 1000L;
        int expectedCount = (int) ((rangeMillis + stepMillis - 1) / stepMillis);
        assertEquals(expectedCount, points.size());
        for (int i = 0; i < expectedCount; i++) {
            Instant cursor = from.plusSeconds(stepSeconds * i);
            Instant next = from.plusSeconds(stepSeconds * (i + 1L));
            if (next.isAfter(to)) {
                next = to;
            }
            long count = 0;
            long cert = 0;
            long reset = 0;
            long other = 0;
            for (TimedOccurrence occurrence : occurrences) {
                if (!occurrence.at.isBefore(cursor) && occurrence.at.isBefore(next)) {
                    count++;
                    for (String category : occurrence.categories) {
                        if (CERT_ERROR.equals(category)) {
                            cert++;
                        } else if (TLS_RESET.equals(category)) {
                            reset++;
                        } else {
                            other++;
                        }
                    }
                }
            }
            Map<String, Object> point = points.get(i);
            assertEquals(cursor.toString(), point.get("from"));
            assertEquals(next.toString(), point.get("to"));
            assertEquals(count, ((Number) point.get("count")).longValue());
            assertEquals(cert, ((Number) point.get("certError")).longValue());
            assertEquals(reset, ((Number) point.get("tlsReset")).longValue());
            assertEquals(other, ((Number) point.get("other")).longValue());
        }
    }

    private static final class TimedOccurrence {
        final Instant at;
        final List<String> categories;

        private TimedOccurrence(Instant at, List<String> categories) {
            this.at = at;
            this.categories = categories;
        }
    }

    private static long sum(List<Map<String, Object>> points, String key) {
        long total = 0;
        for (Map<String, Object> point : points) {
            Object value = point.get(key);
            if (value instanceof Number) {
                total += ((Number) value).longValue();
            }
        }
        return total;
    }

    private static Map<String, Object> pointAt(List<Map<String, Object>> points, Instant instant) {
        for (Map<String, Object> point : points) {
            Instant from = Instant.parse((String) point.get("from"));
            Instant to = Instant.parse((String) point.get("to"));
            if (!instant.isBefore(from) && instant.isBefore(to)) {
                return point;
            }
        }
        throw new AssertionError("no bucket for " + instant);
    }

    private static void assertPointsBounded(List<Map<String, Object>> points, Instant from, Instant to) {
        assertFalse(points.isEmpty());
        assertTrue(points.size() <= 240);
        for (Map<String, Object> point : points) {
            Instant pointFrom = Instant.parse((String) point.get("from"));
            Instant pointTo = Instant.parse((String) point.get("to"));
            assertFalse(pointFrom.isBefore(from), "point starts before window: " + pointFrom);
            assertFalse(pointTo.isAfter(to), "point extends past window: " + pointTo);
            assertTrue(pointFrom.isBefore(pointTo));
        }
        assertEquals(to.toString(), points.get(points.size() - 1).get("to"));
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
