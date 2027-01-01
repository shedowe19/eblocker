package org.eblocker.server.common.statistics;

import org.eblocker.server.common.analysis.AnalysisWindow;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.FilterStats;
import org.eblocker.server.common.data.dns.DnsCacheBin;
import org.eblocker.server.common.data.dns.DnsCacheBins;
import org.eblocker.server.common.data.dns.DnsCacheInfo;
import org.eblocker.server.common.data.dns.DnsResolvers;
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
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Windowed DNS cache counters from CoreDNS cachestats time bins (#96).
 */
class StatisticsCacheWindowTest {

    private static final Instant NOW = Instant.parse("2027-01-01T10:00:00Z");
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");

    private MutableClock clock;
    private DeviceService deviceService;
    private DomainRequestRecorder domainRequestRecorder;
    private FilterStatisticsService filterStatisticsService;
    private DnsStatisticsService dnsStatisticsService;
    private DnsService dnsService;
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
    private DnsCacheBins cacheBins;

    @BeforeEach
    void setUp() throws Exception {
        clock = new MutableClock(NOW);
        deviceService = mock(DeviceService.class);
        when(deviceService.getDevices(false)).thenReturn(new ArrayList<>(List.of(device("device-1", "192.168.1.10"))));
        when(deviceService.getDeviceById(anyString())).thenReturn(null);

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
        DnsResolvers dnsResolvers = new DnsResolvers();
        dnsResolvers.setDefaultResolver("unbound");
        when(dnsService.getDnsResolvers()).thenReturn(dnsResolvers);
        cacheInfo = new DnsCacheInfo(true, 500, 100, 83.33, 1767000000000L, NOW.toEpochMilli(),
                1767001000000L, 1766990000000L, 3, 2, List.of(), null);
        when(dnsService.getCacheInfo()).thenAnswer(inv -> cacheInfo);
        when(dnsService.getLocalDnsZoneStats()).thenReturn(List.of());
        when(dnsStatisticsService.getResolverStatistics(anyString(), any(Instant.class), anyLong(),
                any(ChronoUnit.class))).thenReturn(List.of());
        when(dnsStatisticsService.getResolverStatistics(anyString(), any(Instant.class))).thenReturn(null);
        cacheBins = DnsCacheBins.ok(List.of());
        when(dnsStatisticsService.getCacheBins()).thenAnswer(inv -> cacheBins);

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
    }

    private StatisticsHubService newService() {
        return new StatisticsHubService(clock, analysisWindow, deviceService, domainRequestRecorder,
                filterStatisticsService, dnsStatisticsService, dnsService, squidWarningService, appModuleService,
                torController, openVpnService, openVpnServerService, developerPrivilegedService, systemUpdater,
                eventService, () -> systemInfo,
                new StatisticsCache(clock, Duration.ofSeconds(10), 64));
    }

    private static Device device(String id, String ip) {
        Device device = new Device();
        device.setId(id);
        device.setName(id);
        device.setIpAddresses(List.of(org.eblocker.server.common.data.IpAddress.parse(ip)));
        return device;
    }

    private static DnsCacheBin bin(String startIso, long hits, long misses) {
        return new DnsCacheBin(Instant.parse(startIso).toEpochMilli(), hits, misses);
    }

    private void setBins(DnsCacheBin... bins) {
        cacheBins = DnsCacheBins.ok(List.of(bins));
    }

    @Test
    void windowedCountersClipToAnalysisWindowAndCompareWindows() throws Exception {
        setBins(
                bin("2027-01-01T07:59:00Z", 99, 1),
                bin("2027-01-01T08:30:00Z", 40, 10),
                bin("2027-01-01T09:00:00Z", 60, 10),
                bin("2027-01-01T09:30:00Z", 15, 15),
                bin("2027-01-01T10:00:00Z", 999, 999));

        DnsResponse response = newService().getDns(Map.of("preset", "1h"));
        DnsResponse.CacheBlock cache = response.cache;
        DnsResponse.WindowCacheCounters window = cache.windowCounters;

        // Legacy snapshot fields stay unchanged.
        assertTrue(cache.available);
        assertEquals(500L, cache.hits);
        assertEquals(100L, cache.misses);
        assertEquals(600L, cache.totalLookups);
        assertEquals("partial", cache.status);
        assertEquals("not_window_scoped", cache.reason);
        assertEquals("insufficientData", cache.comparison.status);
        assertEquals("not_window_scoped", cache.comparison.reason);
        assertEquals(3L, cache.sinceBoot.restarts);
        assertEquals(2L, cache.sinceBoot.flushes);

        assertEquals(Boolean.TRUE, cache.windowScoped);
        assertNull(cache.windowScopedReason);
        assertNotNull(cache.windowScopedNote);
        assertTrue(cache.windowScopedNote.contains("dns_cache_bins"));

        assertEquals("measured", window.status);
        assertNull(window.reason);
        assertEquals("measured", window.binsStatus);
        assertNull(window.binsReason);
        assertEquals(60L, window.resolutionSeconds);
        assertEquals(86400L, window.retentionSeconds);
        assertEquals(5L, window.flushIntervalSeconds);
        assertNotNull(window.coverageNote);
        assertTrue(window.coverageNote.contains("5 s"));
        assertEquals("2027-01-01T07:59:00Z", window.firstBin);
        assertEquals("2027-01-01T10:01:00Z", window.lastBin);
        assertEquals("2027-01-01T09:00:00Z", window.from);
        assertEquals("2027-01-01T10:00:00Z", window.to);
        assertEquals("2026-12-25T10:00:00Z", window.captureStart);
        assertEquals("2027-01-01T09:00:00Z", window.coveredFrom);
        assertEquals("2027-01-01T09:31:00Z", window.coveredTo);
        assertEquals(2, window.binsIncluded);
        assertEquals(0, window.boundaryBins);
        assertFalse(window.boundaryPartial);
        assertFalse(window.coveragePartial);
        assertFalse(window.retentionTruncated);
        assertEquals(75L, window.hits);
        assertEquals(25L, window.misses);
        assertEquals(100L, window.totalLookups);
        assertEquals(75.0, window.hitRate);
        assertEquals("measured", window.hitRateStatus);
        assertNull(window.hitRateReason);

        assertEquals(1, window.compareBinsIncluded);
        assertEquals(0, window.compareBoundaryBins);
        assertFalse(window.compareBoundaryPartial);
        assertFalse(window.compareCoveragePartial);
        assertFalse(window.compareRetentionTruncated);
        assertEquals("2027-01-01T08:30:00Z", window.compareCoveredFrom);
        assertEquals("2027-01-01T08:31:00Z", window.compareCoveredTo);
        assertEquals(40L, window.compareHits);
        assertEquals(10L, window.compareMisses);
        assertEquals(50L, window.compareTotalLookups);
        assertEquals(80.0, window.compareHitRate);
        assertEquals("measured", window.compareHitRateStatus);

        assertEquals("ok", window.comparison.status);
        assertEquals(50L, ((Number) window.comparison.compareValue).longValue());
        assertEquals(50L, ((Number) window.comparison.delta).longValue());
        assertEquals(100.0, window.comparison.deltaPercent);
        assertEquals("ok", window.hitsComparison.status);
        assertEquals(40L, ((Number) window.hitsComparison.compareValue).longValue());
        assertEquals(35L, ((Number) window.hitsComparison.delta).longValue());
        assertEquals(87.5, window.hitsComparison.deltaPercent);
        assertEquals("ok", window.missesComparison.status);
        assertEquals(10L, ((Number) window.missesComparison.compareValue).longValue());
        assertEquals(15L, ((Number) window.missesComparison.delta).longValue());
        assertEquals(150.0, window.missesComparison.deltaPercent);
        assertEquals("ok", window.hitRateComparison.status);
        assertEquals(80.0, window.hitRateComparison.compareValue);
        assertEquals(-5.0, ((Number) window.hitRateComparison.delta).doubleValue());
        assertEquals(-6.25, window.hitRateComparison.deltaPercent);
        assertTrue(response.sources.stream().anyMatch(s -> "dns.cache.window".equals(s.getId())
                && "measured".equals(s.getStatus())
                && Instant.parse("2027-01-01T07:59:00Z").equals(s.getCaptureStart())));
    }

    @Test
    void customUnalignedWindowMarksBoundaryPartialAndNoCompare() throws Exception {
        setBins(
                bin("2027-01-01T08:59:00Z", 100, 0),
                bin("2027-01-01T09:00:00Z", 10, 0),
                bin("2027-01-01T09:29:00Z", 20, 5),
                bin("2027-01-01T09:30:00Z", 30, 5),
                bin("2027-01-01T09:31:00Z", 100, 0));

        Map<String, String> query = Map.of(
                "from", "2027-01-01T09:00:30Z",
                "to", "2027-01-01T09:30:30Z",
                "compare", "none");
        DnsResponse.CacheBlock cache = newService().getDns(query).cache;
        DnsResponse.WindowCacheCounters window = cache.windowCounters;

        assertEquals(Boolean.TRUE, cache.windowScoped);
        assertEquals("partial", window.status);
        assertEquals("boundary_partial", window.reason);
        assertEquals(3, window.binsIncluded);
        assertEquals(2, window.boundaryBins);
        assertTrue(window.boundaryPartial);
        assertFalse(window.coveragePartial);
        assertFalse(window.retentionTruncated);
        assertEquals("2027-01-01T09:00:00Z", window.coveredFrom);
        assertEquals("2027-01-01T09:31:00Z", window.coveredTo);
        assertEquals(60L, window.hits);
        assertEquals(10L, window.misses);
        assertEquals(70L, window.totalLookups);
        assertEquals(85.71, window.hitRate);
        assertEquals("measured", window.hitRateStatus);
        assertEquals("unavailable", window.comparison.status);
        assertEquals("no_comparison", window.comparison.reason);
        assertEquals("unavailable", window.hitsComparison.status);
        assertEquals("unavailable", window.missesComparison.status);
        assertEquals("unavailable", window.hitRateComparison.status);
        assertNull(window.compareHits);
        assertNull(window.compareHitRateStatus);
    }

    @Test
    void retentionTruncationAndPartialCoverageAreMarkedHonestly() throws Exception {
        setBins(
                bin("2026-12-31T09:00:00Z", 1, 1),
                bin("2027-01-01T09:00:00Z", 2, 1));

        DnsResponse retention = newService().getDns(Map.of(
                "from", "2026-12-31T09:00:00Z",
                "to", "2027-01-01T10:00:00Z",
                "compare", "none"));
        DnsResponse.WindowCacheCounters rw = retention.cache.windowCounters;
        assertTrue(rw.retentionTruncated);
        assertEquals("partial", rw.status);
        assertEquals("retention_truncated", rw.reason);
        assertEquals(2, rw.binsIncluded);
        assertEquals(3L, rw.hits);
        assertEquals(2L, rw.misses);
        assertEquals(60.0, rw.hitRate);
        assertFalse(rw.coveragePartial);
        assertEquals("2026-12-31T09:00:00Z", rw.firstBin);

        setBins(bin("2027-01-01T09:00:00Z", 4, 2));
        DnsResponse coverage = newService().getDns(Map.of("preset", "24h"));
        DnsResponse.WindowCacheCounters cw = coverage.cache.windowCounters;
        assertFalse(cw.retentionTruncated);
        assertTrue(cw.coveragePartial);
        assertEquals("partial", cw.status);
        assertEquals("coverage_partial", cw.reason);
        assertEquals(4L, cw.hits);
        assertEquals(2L, cw.misses);
        assertEquals(66.67, cw.hitRate);
        assertEquals("insufficientData", cw.comparison.status);
        assertEquals("no_data", cw.comparison.reason);
        assertNull(cw.compareHits);
    }

    @Test
    void emptyWindowUnknownDenominatorAndMalformedBins() throws Exception {
        setBins(bin("2027-01-01T08:30:00Z", 30, 10));
        DnsResponse empty = newService().getDns(Map.of("preset", "1h"));
        DnsResponse.WindowCacheCounters ew = empty.cache.windowCounters;
        assertEquals(Boolean.TRUE, empty.cache.windowScoped);
        assertEquals("measured", ew.binsStatus);
        assertEquals("missing", ew.status);
        assertEquals("no_data", ew.reason);
        assertNull(ew.hits);
        assertNull(ew.misses);
        assertNull(ew.totalLookups);
        assertNull(ew.hitRate);
        assertEquals("missing", ew.hitRateStatus);
        assertEquals("no_data", ew.hitRateReason);
        assertEquals(0, ew.binsIncluded);
        assertNull(ew.coveredFrom);
        assertEquals(1, ew.compareBinsIncluded);
        assertEquals(30L, ew.compareHits);
        assertEquals(10L, ew.compareMisses);
        assertEquals(40L, ew.compareTotalLookups);
        assertEquals(75.0, ew.compareHitRate);
        assertEquals("insufficientData", ew.comparison.status);
        assertEquals("no_data", ew.comparison.reason);
        assertEquals(40L, ((Number) ew.comparison.compareValue).longValue());
        assertEquals(30L, ((Number) ew.hitsComparison.compareValue).longValue());
        assertEquals("insufficientData", ew.hitsComparison.status);
        assertEquals("no_data", ew.hitsComparison.reason);
        assertEquals("insufficientData", ew.hitRateComparison.status);
        assertEquals(75.0, ew.hitRateComparison.compareValue);

        setBins(bin("2027-01-01T08:30:00Z", 1, 0),
                bin("2027-01-01T09:30:00Z", 0, 0),
                bin("2027-01-01T09:31:30Z", 50, 50),
                new DnsCacheBin(1767258000000L, -1, 5));
        DnsResponse zero = newService().getDns(Map.of("preset", "1h"));
        DnsResponse.WindowCacheCounters zw = zero.cache.windowCounters;
        assertEquals("measured", zw.status);
        assertEquals(1, zw.binsIncluded);
        assertEquals(0L, zw.hits);
        assertEquals(0L, zw.misses);
        assertEquals(0L, zw.totalLookups);
        assertNull(zw.hitRate);
        assertEquals("missing", zw.hitRateStatus);
        assertEquals("no_denominator", zw.hitRateReason);
        assertEquals("insufficientData", zw.hitRateComparison.status);
        assertEquals("no_data", zw.hitRateComparison.reason);
    }

    @Test
    void binsUnavailableAndLegacyFallbackAreDistinct() throws Exception {
        cacheBins = DnsCacheBins.failed();
        DnsResponse failed = newService().getDns(Map.of("preset", "1h"));
        DnsResponse.CacheBlock fc = failed.cache;
        assertTrue(fc.available);
        assertEquals(500L, fc.hits);
        assertEquals("partial", fc.status);
        assertEquals("not_window_scoped", fc.reason);
        assertEquals(Boolean.FALSE, fc.windowScoped);
        assertEquals("source_unavailable", fc.windowScopedReason);
        assertEquals("missing", fc.windowCounters.binsStatus);
        assertEquals("source_unavailable", fc.windowCounters.binsReason);
        assertEquals("missing", fc.windowCounters.status);
        assertEquals("source_unavailable", fc.windowCounters.reason);
        assertEquals("missing", fc.windowCounters.hitRateStatus);
        assertEquals("source_unavailable", fc.windowCounters.hitRateReason);
        assertEquals("unavailable", fc.windowCounters.comparison.status);
        assertEquals("source_unavailable", fc.windowCounters.comparison.reason);
        assertEquals("unavailable", fc.windowCounters.hitsComparison.status);
        assertEquals("unavailable", fc.windowCounters.hitRateComparison.status);
        assertTrue(failed.sources.stream().anyMatch(s -> "dns.cache.window".equals(s.getId())
                && "missing".equals(s.getStatus()) && "source_unavailable".equals(s.getReason())));

        DnsResponse failedNoCompare = newService().getDns(Map.of("preset", "1h", "compare", "none"));
        assertEquals("unavailable", failedNoCompare.cache.windowCounters.comparison.status);
        assertEquals("no_comparison", failedNoCompare.cache.windowCounters.comparison.reason);
        assertEquals("source_unavailable", failedNoCompare.cache.windowCounters.reason);

        cacheBins = DnsCacheBins.ok(List.of());
        DnsResponse legacy = newService().getDns(Map.of("preset", "1h"));
        DnsResponse.CacheBlock lc = legacy.cache;
        assertEquals(500L, lc.hits);
        assertEquals("partial", lc.status);
        assertEquals("not_window_scoped", lc.reason);
        assertEquals(Boolean.FALSE, lc.windowScoped);
        assertEquals("no_time_dimension", lc.windowScopedReason);
        assertTrue(lc.windowScopedNote.contains("dns_cache_stats"));
        assertEquals("missing", lc.windowCounters.binsStatus);
        assertEquals("no_time_bins", lc.windowCounters.binsReason);
        assertEquals("missing", lc.windowCounters.status);
        assertEquals("no_time_dimension", lc.windowCounters.reason);
        assertEquals("missing", lc.windowCounters.hitRateStatus);
        assertEquals("no_time_dimension", lc.windowCounters.hitRateReason);
        assertEquals("insufficientData", lc.windowCounters.comparison.status);
        assertEquals("not_window_scoped", lc.windowCounters.comparison.reason);
        assertEquals("insufficientData", lc.windowCounters.hitsComparison.status);
        assertEquals("insufficientData", lc.windowCounters.hitRateComparison.status);

        cacheBins = DnsCacheBins.ok(List.of(new DnsCacheBin(12345L, 5, 5)));
        DnsResponse malformedOnly = newService().getDns(Map.of("preset", "1h"));
        assertEquals(Boolean.FALSE, malformedOnly.cache.windowScoped);
        assertEquals("no_time_bins", malformedOnly.cache.windowCounters.binsReason);
        assertEquals("no_time_dimension", malformedOnly.cache.windowCounters.reason);
    }

    @Test
    void sameTimeYesterdayAcrossDstUsesClippedCompareWindow() throws Exception {
        Instant dstNow = Instant.parse("2027-03-28T10:00:00Z");
        clock.set(dstNow);
        cacheInfo = new DnsCacheInfo(true, 20, 20, 50.0, 1767000000000L, dstNow.toEpochMilli(),
                1767001000000L, 1766990000000L, 1, 1, List.of(), null);
        setBins(
                bin("2027-03-27T09:30:00Z", 99, 1),
                bin("2027-03-27T10:30:00Z", 5, 5),
                bin("2027-03-28T09:30:00Z", 10, 10));

        DnsResponse response = newService().getDns(Map.of("preset", "1h", "compare", "sameTimeYesterday"));
        DnsResponse.WindowCacheCounters w = response.cache.windowCounters;
        assertEquals("2027-03-28T09:00:00Z", w.from);
        assertEquals("2027-03-28T10:00:00Z", w.to);
        assertEquals(10L, w.hits);
        assertEquals(10L, w.misses);
        assertEquals(50.0, w.hitRate);
        assertEquals("2027-03-27T10:00:00Z", w.comparison.compareFrom);
        assertEquals("2027-03-27T11:00:00Z", w.comparison.compareTo);
        assertEquals(1, w.compareBinsIncluded);
        assertEquals("2027-03-27T10:30:00Z", w.compareCoveredFrom);
        assertEquals(5L, w.compareHits);
        assertEquals(5L, w.compareMisses);
        assertEquals(50.0, w.compareHitRate);
        assertFalse(w.compareBoundaryPartial);
        assertFalse(w.compareCoveragePartial);
        assertFalse(w.compareRetentionTruncated);
        assertEquals("ok", w.comparison.status);
        assertEquals(10L, ((Number) w.comparison.delta).longValue());
        assertEquals(100.0, w.comparison.deltaPercent);
        assertEquals(5L, ((Number) w.hitsComparison.delta).longValue());
        assertEquals(100.0, w.hitsComparison.deltaPercent);
        assertEquals("ok", w.hitRateComparison.status);
        assertEquals(0.0, w.hitRateComparison.delta);
        assertEquals(0.0, w.hitRateComparison.deltaPercent);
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
