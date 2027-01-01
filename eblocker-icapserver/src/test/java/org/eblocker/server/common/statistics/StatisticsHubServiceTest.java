package org.eblocker.server.common.statistics;

import org.eblocker.server.common.analysis.AnalysisSource;
import org.eblocker.server.common.analysis.AnalysisWindow;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.FilterStats;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.UpdatingStatus;
import org.eblocker.server.common.data.dns.DnsCacheInfo;
import org.eblocker.server.common.data.dns.DnsRating;
import org.eblocker.server.common.data.dns.DnsReliabilityRating;
import org.eblocker.server.common.data.dns.DnsResolvers;
import org.eblocker.server.common.data.dns.DnsResponseTimeRating;
import org.eblocker.server.common.data.dns.LocalDnsZoneStats;
import org.eblocker.server.common.data.dns.NameServerStats;
import org.eblocker.server.common.data.dns.ResolverStats;
import org.eblocker.server.common.data.events.Event;
import org.eblocker.server.common.data.events.EventType;
import org.eblocker.server.common.data.openvpn.OpenVpnProfile;
import org.eblocker.server.common.data.openvpn.VpnProfile;
import org.eblocker.server.common.data.openvpn.VpnStatus;
import org.eblocker.server.common.developer.DeveloperPrivilegedService;
import org.eblocker.server.common.developer.DeveloperServiceStatus;
import org.eblocker.server.common.developer.DeveloperSystemInfo;
import org.eblocker.server.common.network.TorController;
import org.eblocker.server.common.openvpn.OpenVpnService;
import org.eblocker.server.common.openvpn.server.VpnServerStatus;
import org.eblocker.server.common.recorder.DomainRequestRecorder;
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
import org.eblocker.server.http.ssl.AppWhitelistModule;
import org.eblocker.server.http.web.exception.BadRequestException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StatisticsHubServiceTest {

    private static final Instant NOW = Instant.parse("2027-01-01T10:00:00Z");

    private MutableClock clock;
    private Map<String, Device> devices;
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
    private StatisticsHubService service;
    private DnsResolvers dnsResolvers;
    private DnsCacheInfo cacheInfo;
    private final List<LocalDnsZoneStats> localZones = new ArrayList<>();
    private DeveloperSystemInfo systemInfo;
    private List<AppWhitelistModule> appModules;

    @BeforeEach
    void setUp() throws Exception {
        clock = new MutableClock(NOW);
        devices = new LinkedHashMap<>();
        Device device1 = device("device-1", "Living Room", "192.168.1.10", "fd00::10");
        device1.setDomainRecordingEnabled(true);
        device1.setLastSeen(NOW.minusSeconds(30));
        Device device2 = device("device-2", null, null);
        device2.setDomainRecordingEnabled(true);
        devices.put(device1.getId(), device1);
        devices.put(device2.getId(), device2);

        deviceService = mock(DeviceService.class);
        when(deviceService.getDevices(false)).thenReturn(new ArrayList<>(devices.values()));
        when(deviceService.getDeviceById(anyString())).thenAnswer(inv -> devices.get(inv.getArgument(0)));

        domainRequestRecorder = mock(DomainRequestRecorder.class);
        when(domainRequestRecorder.getRecordedDomainRequests(anyString())).thenReturn(Map.of());
        when(domainRequestRecorder.getRecordingStart(anyString())).thenReturn(null);
        when(domainRequestRecorder.getRecordingEnd(anyString())).thenReturn(null);

        filterStatisticsService = mock(FilterStatisticsService.class);
        when(filterStatisticsService.getStatistics(any(), any(), anyInt(), any(), any())).thenAnswer(inv -> {
            Instant from = inv.getArgument(0);
            Instant to = inv.getArgument(1);
            if (!(from instanceof Instant) || !(to instanceof Instant)) {
                return null;
            }
            return filterStats(from, to, 0, 0);
        });
        when(filterStatisticsService.getTotalStatistics(any())).thenReturn(null);

        dnsStatisticsService = mock(DnsStatisticsService.class);
        dnsService = mock(DnsService.class);
        dnsResolvers = new DnsResolvers();
        dnsResolvers.setDefaultResolver("unbound");
        when(dnsService.getDnsResolvers()).thenReturn(dnsResolvers);
        cacheInfo = DnsCacheInfo.unavailable(List.of(), null);
        when(dnsService.getCacheInfo()).thenAnswer(inv -> cacheInfo);
        when(dnsService.getLocalDnsZoneStats()).thenReturn(localZones);

        squidWarningService = mock(SquidWarningService.class);
        when(squidWarningService.isEnabled()).thenReturn(false);
        when(squidWarningService.updatedFailedConnections()).thenReturn(List.of());

        appModuleService = mock(AppModuleService.class);
        appModules = new ArrayList<>();
        when(appModuleService.getAll()).thenAnswer(inv -> appModules);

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

        analysisWindow = new AnalysisWindow(clock, () -> ZoneId.of("Europe/Berlin"),
                now -> now.minus(Duration.ofDays(7)),
                () -> clock.instant().minus(Duration.ofDays(3)),
                id -> devices.containsKey(id));

        systemInfo = new DeveloperSystemInfo(12345.5, 0.42, 4,
                8_000_000_000L, 5_000_000_000L, 2_000_000_000L,
                "/", 100_000_000_000L, 40_000_000_000L,
                List.of(new DeveloperSystemInfo.NetworkInterfaceInfo("eth0", "Ethernet", true, false,
                                List.of("192.168.1.1")),
                        new DeveloperSystemInfo.NetworkInterfaceInfo("lo", "Loopback", true, true,
                                List.of("127.0.0.1"))),
                List.of(new DeveloperSystemInfo.RouteEntry("eth0", "00000000", "192.168.1.254", "00000000", 3, 0)));
        appModules = new ArrayList<>();
        service = newService();
    }

    private StatisticsHubService newService() {
        return newStatisticsHubService(DEFAULT_FILTER_STATS_RETENTION_DAYS);
    }

    private static final int DEFAULT_FILTER_STATS_RETENTION_DAYS = 7;

    private StatisticsHubService newStatisticsHubService(int retentionDays) {
        return new StatisticsHubService(clock, analysisWindow, deviceService, domainRequestRecorder,
                filterStatisticsService, dnsStatisticsService, dnsService, squidWarningService, appModuleService,
                torController, openVpnService, openVpnServerService, developerPrivilegedService, systemUpdater,
                eventService, () -> systemInfo,
                new StatisticsCache(clock, Duration.ofSeconds(10), 64), retentionDays);
    }

    private static Device device(String id, String name, String... ips) {
        Device device = new Device();
        device.setId(id);
        device.setName(name);
        List<IpAddress> addresses = new ArrayList<>();
        if (ips != null) {
            for (String ip : ips) {
                if (ip != null) {
                    IpAddress parsed = IpAddress.parse(ip);
                    if (parsed != null) {
                        addresses.add(parsed);
                    }
                }
            }
        }
        device.setIpAddresses(addresses);
        return device;
    }

    private static FilterStats filterStats(Instant from, Instant to, int queries, int blocked) {
        FilterStats.Bin summary = new FilterStats.Bin(from, to);
        summary.setQueries(queries);
        summary.setBlockedQueries(blocked);
        FilterStats.Bin bin = new FilterStats.Bin(from, to);
        bin.setQueries(queries);
        bin.setBlockedQueries(blocked);
        return new FilterStats(from, to, summary, List.of(bin));
    }

    private static NameServerStats ns(String name, int valid, int invalid, int error, int timeout,
                                      long median, long average, long min, long max,
                                      DnsRating rating, DnsReliabilityRating reliability,
                                      DnsResponseTimeRating responseTime) {
        return new NameServerStats(name, valid, invalid, error, timeout, average, median, min, max,
                rating, reliability, responseTime);
    }

    private static ResolverStats bucket(Instant from, Instant to, NameServerStats... stats) {
        return new ResolverStats(from, to, List.of(stats));
    }

    // ------------------------------------------------------------------
    // Context handling
    // ------------------------------------------------------------------

    @Test
    void contextEchoPresetsCompareUnitClampingAndValidation() throws Exception {
        DnsResponse response = service.getDns(Map.of("preset", "1h"));
        assertEquals(NOW.minus(Duration.ofHours(1)).toString(), response.context.getFrom().toString());
        assertEquals(NOW.toString(), response.context.getTo().toString());
        assertEquals(NOW.minus(Duration.ofHours(2)).toString(), response.context.getCompareFrom().toString());
        assertEquals(NOW.minus(Duration.ofHours(1)).toString(), response.context.getCompareTo().toString());
        assertEquals(15L, response.context.getBucketSeconds());
        assertEquals("Europe/Berlin", response.context.getTimezone());
        assertNull(response.context.getDeviceId());
        assertEquals(NOW.minus(Duration.ofDays(7)).toString(), response.context.getCaptureStart().toString());
        assertEquals(NOW.minus(Duration.ofDays(3)).toString(), response.context.getBootTime().toString());
        assertEquals("window", response.context.getScope());
        assertEquals(response.sources, response.context.getSources());
        assertNotNull(response.sources);
        assertFalse(response.sources.isEmpty());

        DnsResponse minute = service.getDns(Map.of("preset", "15m", "compare", "none", "unit", "minute"));
        assertEquals(60L, minute.context.getBucketSeconds());
        assertNull(minute.context.getCompareFrom());
        assertNull(minute.context.getCompareTo());

        DnsResponse hour = service.getDns(Map.of("preset", "6h", "unit", "hour",
                "from", NOW.minus(Duration.ofDays(10)).toString(),
                "to", NOW.minus(Duration.ofDays(2)).toString()));
        assertEquals(NOW.minus(Duration.ofDays(7)).toString(), hour.context.getFrom().toString());
        assertEquals(NOW.minus(Duration.ofDays(2)).toString(), hour.context.getTo().toString());
        assertEquals(3600L, hour.context.getBucketSeconds());

        DnsResponse all = service.getDns(Map.of("preset", "1h", "deviceId", "all"));
        assertNull(all.context.getDeviceId());
        DnsResponse selected = service.getDns(Map.of("preset", "1h", "deviceId", "device-1"));
        assertEquals("device-1", selected.context.getDeviceId());
        assertFalse(selected.deviceFilter.supported);
        assertFalse(selected.deviceFilter.applied);
        assertEquals("unsupported_device_filter", selected.deviceFilter.reason);
        assertTrue(selected.sources.stream().anyMatch(s -> "deviceFilter".equals(s.getId())
                && "missing".equals(s.getStatus()) && "unsupported_device_filter".equals(s.getReason())));

        BadRequestException invalidPreset = assertThrows(BadRequestException.class,
                () -> service.getDns(Map.of("preset", "30d")));
        assertEquals(AnalysisWindow.ERROR_INVALID_CONTEXT, invalidPreset.getMessage());
        BadRequestException invalidUnit = assertThrows(BadRequestException.class,
                () -> service.getDns(Map.of("unit", "week")));
        assertEquals(AnalysisWindow.ERROR_INVALID_CONTEXT, invalidUnit.getMessage());
        BadRequestException invalidCompare = assertThrows(BadRequestException.class,
                () -> service.getDns(Map.of("compare", "bogus")));
        assertEquals(AnalysisWindow.ERROR_INVALID_CONTEXT, invalidCompare.getMessage());
        BadRequestException pairMissing = assertThrows(BadRequestException.class,
                () -> service.getDns(Map.of("from", NOW.minusSeconds(3600).toString())));
        assertEquals(AnalysisWindow.ERROR_INVALID_CONTEXT, pairMissing.getMessage());
        BadRequestException invalidDevice = assertThrows(BadRequestException.class,
                () -> service.getDns(Map.of("deviceId", "missing-device")));
        assertEquals(AnalysisWindow.ERROR_INVALID_DEVICE, invalidDevice.getMessage());
        BadRequestException unavailable = assertThrows(BadRequestException.class,
                () -> service.getDns(Map.of("from", NOW.minus(Duration.ofDays(10)).toString(),
                        "to", NOW.minus(Duration.ofDays(9)).toString())));
        assertEquals(AnalysisWindow.ERROR_RANGE_UNAVAILABLE, unavailable.getMessage());
    }

    // ------------------------------------------------------------------
    // Overview
    // ------------------------------------------------------------------

    @Test
    void overviewWithZeroDataMarksMissingSourcesAndInsufficientData() throws Exception {
        dnsResolvers.setDefaultResolver(null);
        OverviewResponse response = service.getOverview(Map.of("preset", "1h"));
        assertNotNull(response.context);
        assertNotNull(response.deviceFilter);
        assertTrue(response.kpis.size() >= 9);
        Map<String, OverviewResponse.KpiCard> kpis = new LinkedHashMap<>();
        for (OverviewResponse.KpiCard card : response.kpis) {
            kpis.put(card.id, card);
        }
        OverviewResponse.KpiCard dnsQueries = kpis.get("dns.queries");
        assertNull(dnsQueries.value);
        assertEquals("missing", dnsQueries.status);
        assertEquals("no_data", dnsQueries.reason);
        assertEquals("insufficientData", dnsQueries.comparison.status);

        OverviewResponse.KpiCard blocked = kpis.get("filter.blocked");
        assertEquals(0L, blocked.value);
        assertEquals("measured", blocked.status);
        assertEquals("insufficientData", blocked.comparison.status);
        assertEquals("no_data", blocked.comparison.reason);

        OverviewResponse.KpiCard partial = kpis.get("firewall.partiallyBlocked");
        assertNull(partial.value);
        assertEquals("missing", partial.status);
        assertEquals("no_data", partial.reason);
        assertEquals("insufficientData", partial.comparison.status);
        assertEquals("not_window_scoped", partial.comparison.reason);
        assertTrue(partial.snapshotOnly);

        OverviewResponse.KpiCard https = kpis.get("https.errors");
        assertEquals(0L, https.value);
        assertEquals("measured", https.status);
        assertEquals("insufficientData", https.comparison.status);

        OverviewResponse.KpiCard tor = kpis.get("tor.state");
        assertEquals("inactive", tor.value);
        assertEquals("state", tor.unit);
        assertEquals("unavailable", tor.comparison.status);
        assertEquals("snapshot_only", tor.comparison.reason);
        assertTrue(tor.snapshotOnly);

        assertEquals("unknown", kpis.get("update.state").value);
        assertEquals("missing", kpis.get("update.state").status);
        assertEquals("unknown", kpis.get("system.state").value);
        assertEquals("missing", kpis.get("system.state").status);
        assertNotNull(tor.link);
        assertEquals("statistics:dns", dnsQueries.link.target);

        assertTrue(response.sources.stream().anyMatch(s -> "dns.resolver".equals(s.getId())
                && "missing".equals(s.getStatus()) && "no_data".equals(s.getReason())));
        assertTrue(response.sources.stream().anyMatch(s -> "filter.statistics".equals(s.getId())
                && "measured".equals(s.getStatus())));
        assertTrue(response.sources.stream().anyMatch(s -> "domain.recorder".equals(s.getId())
                && "missing".equals(s.getStatus()) && "no_data".equals(s.getReason())));

        assertFalse(response.sinceBoot.isEmpty());
        for (StatisticsEnvelope.SinceBootItem item : response.sinceBoot) {
            assertEquals("sinceBoot", item.scope);
            assertNotNull(item.reference);
            assertNotNull(item.status);
            assertTrue(kpis.keySet().stream().noneMatch(k -> k.equals(item.id)));
        }
        assertTrue(response.sinceBoot.stream().anyMatch(i -> "system.uptimeSeconds".equals(i.id)
                && "boot".equals(i.referenceKind) && "measured".equals(i.status)));
        assertTrue(response.sinceBoot.stream().anyMatch(i -> "dns.cache.restarts".equals(i.id)
                && "missing".equals(i.status)));
    }

    @Test
    void overviewFullDataComputesWindowComparisonsAndSinceBootStrip() throws Exception {
        dnsResolvers.setDefaultResolver("unbound");
        Instant from = NOW.minus(Duration.ofHours(1));
        Instant compareFrom = NOW.minus(Duration.ofHours(2));
        when(dnsStatisticsService.getResolverStatistics(eq("unbound"), any(Instant.class), anyLong(), eq(ChronoUnit.SECONDS)))
                .thenAnswer(inv -> {
                    Instant start = inv.getArgument(1);
                    if (start.equals(from)) {
                        return List.of(
                                bucket(from, from.plusSeconds(15), ns("9.9.9.9", 8, 1, 1, 1, 40, 45, 10, 90,
                                        DnsRating.GOOD, DnsReliabilityRating.HIGH, DnsResponseTimeRating.FAST)),
                                bucket(from.plusSeconds(15), from.plusSeconds(30), ns("9.9.9.9", 5, 0, 0, 2, 42, 50, 12, 95,
                                        DnsRating.GOOD, DnsReliabilityRating.HIGH, DnsResponseTimeRating.FAST)));
                    }
                    if (start.equals(compareFrom)) {
                        return List.of(
                                bucket(compareFrom, compareFrom.plusSeconds(15), ns("9.9.9.9", 8, 0, 0, 2, 38, 42, 10, 80,
                                        DnsRating.GOOD, DnsReliabilityRating.HIGH, DnsResponseTimeRating.FAST)));
                    }
                    return List.of();
                });
        when(dnsStatisticsService.getResolverStatistics(eq("unbound"), eq(from)))
                .thenReturn(new ResolverStats(from, NOW, List.of(ns("9.9.9.9", 13, 1, 1, 3, 42, 50, 10, 95,
                        DnsRating.GOOD, DnsReliabilityRating.HIGH, DnsResponseTimeRating.FAST))));

        when(filterStatisticsService.getStatistics(any(), any(), anyInt(), any(), any())).thenAnswer(inv -> {
            Instant start = inv.getArgument(0);
            Instant end = inv.getArgument(1);
            if (!(start instanceof Instant) || !(end instanceof Instant)) {
                return null;
            }
            if (start.equals(compareFrom)) {
                return filterStats(start, end, 80, 20);
            }
            return filterStats(start, end, 100, 40);
        });

        RecordedDomainCounter blockedCounter = new RecordedDomainCounter();
        blockedCounter.update(true, false);
        RecordedDomainCounter partialCounter = new RecordedDomainCounter();
        partialCounter.update(true, true);
        partialCounter.update(false, true);
        RecordedDomainCounter allowedCounter = new RecordedDomainCounter();
        allowedCounter.update(false, false);
        when(domainRequestRecorder.getRecordedDomainRequests("device-1")).thenReturn(
                Map.of("blocked.example", blockedCounter, "partial.example", partialCounter, "allowed.example", allowedCounter));
        when(domainRequestRecorder.getRecordingStart("device-1")).thenReturn(NOW.minusSeconds(1200));
        when(domainRequestRecorder.getRecordingEnd("device-1")).thenReturn(NOW);

        Device device1 = devices.get("device-1");
        device1.setUseAnonymizationService(true);
        device1.setRouteThroughTor(true);
        when(torController.isControlConnectionAvailable()).thenReturn(true);

        FailedConnection failure = new FailedConnection(List.of("device-1"), List.of("cert.example"),
                List.of("crtvd:18:X509_V_ERR_DEPTH_ZERO_SELF_SIGNED_CERT"),
                NOW.minus(Duration.ofMinutes(10)), List.of(NOW.minus(Duration.ofMinutes(90)), NOW.minus(Duration.ofMinutes(20)), NOW.minus(Duration.ofMinutes(10))), 3,
                NOW.minus(Duration.ofMinutes(90)));
        when(squidWarningService.updatedFailedConnections()).thenReturn(List.of(failure));
        when(squidWarningService.isEnabled()).thenReturn(true);

        UpdatingStatus updatingStatus = new UpdatingStatus();
        updatingStatus.setUpdatesAvailable(true);
        updatingStatus.setProjectVersion("4.6.14");
        when(systemUpdater.getUpdatingStatus()).thenReturn(updatingStatus);
        when(systemUpdater.getLastUpdateTime()).thenReturn(LocalDateTime.of(2027, 1, 1, 9, 0));
        when(developerPrivilegedService.getServices()).thenReturn(List.of(
                new DeveloperServiceStatus("eblocker-icapserver.service", "active", "running", 0),
                new DeveloperServiceStatus("squid.service", "active", "running", 1)));

        cacheInfo = new DnsCacheInfo(true, 90, 10, 90.0, 1767000000000L, 1767003600000L,
                1767001000000L, 1766990000000L, 2, 1, List.of(), null);
        when(filterStatisticsService.getTotalStatistics(any())).thenReturn(
                filterStats(NOW.minus(Duration.ofDays(3)), NOW, 500, 100));

        OverviewResponse response = service.getOverview(Map.of("preset", "1h"));
        Map<String, OverviewResponse.KpiCard> kpis = new LinkedHashMap<>();
        for (OverviewResponse.KpiCard card : response.kpis) {
            kpis.put(card.id, card);
        }

        OverviewResponse.KpiCard dnsQueries = kpis.get("dns.queries");
        assertEquals(18L, dnsQueries.value);
        assertEquals("count", dnsQueries.unit);
        assertEquals("partial", dnsQueries.status);
        assertEquals("partial_sources", dnsQueries.reason);
        assertEquals("ok", dnsQueries.comparison.status);
        assertEquals(10L, dnsQueries.comparison.compareValue);
        assertEquals(8L, dnsQueries.comparison.delta);
        assertEquals(80.0, dnsQueries.comparison.deltaPercent);
        assertEquals("statistics:dns", dnsQueries.link.target);

        OverviewResponse.KpiCard timeouts = kpis.get("dns.timeouts");
        assertEquals(3L, timeouts.value);
        assertEquals(2L, timeouts.comparison.compareValue);
        assertEquals(1L, timeouts.comparison.delta);
        assertEquals(50.0, timeouts.comparison.deltaPercent);

        OverviewResponse.KpiCard blocked = kpis.get("filter.blocked");
        assertEquals(40L, blocked.value);
        assertEquals("ok", blocked.comparison.status);
        assertEquals(20L, blocked.comparison.compareValue);
        assertEquals(20L, blocked.comparison.delta);
        assertEquals(100.0, blocked.comparison.deltaPercent);

        OverviewResponse.KpiCard allowed = kpis.get("filter.allowed");
        assertEquals(60L, allowed.value);
        assertEquals(60L, allowed.comparison.compareValue);
        assertEquals(0L, allowed.comparison.delta);
        assertEquals(0.0, allowed.comparison.deltaPercent);

        OverviewResponse.KpiCard partial = kpis.get("firewall.partiallyBlocked");
        assertEquals(1L, partial.value);
        assertEquals("partial", partial.status);
        assertEquals("no_time_resolution", partial.reason);
        assertEquals("not_window_scoped", partial.comparison.reason);

        OverviewResponse.KpiCard https = kpis.get("https.errors");
        assertEquals(2L, https.value);
        assertEquals(1L, https.comparison.compareValue);
        assertEquals("ok", https.comparison.status);
        assertEquals(1L, https.comparison.delta);
        assertEquals(100.0, https.comparison.deltaPercent);

        OverviewResponse.KpiCard tor = kpis.get("tor.state");
        assertEquals("active", tor.value);
        assertEquals("measured", tor.status);
        assertEquals("unavailable", tor.comparison.status);

        OverviewResponse.KpiCard update = kpis.get("update.state");
        assertEquals("idle", update.value);
        assertEquals("measured", update.status);
        assertEquals("ok", kpis.get("system.state").value);

        assertTrue(response.sinceBoot.stream().anyMatch(i -> "dns.cache.restarts".equals(i.id)
                && Long.valueOf(2L).equals(i.value) && "sinceBoot".equals(i.scope)
                && "lastRestart".equals(i.referenceKind)));
        assertTrue(response.sinceBoot.stream().anyMatch(i -> "firewall.total.queries".equals(i.id)
                && Long.valueOf(500L).equals(i.value) && "lastReset".equals(i.referenceKind)));
        assertTrue(response.sinceBoot.stream().anyMatch(i -> "firewall.recording.dnsRequests".equals(i.id)
                && "recordingStart".equals(i.referenceKind)));
    }

    @Test
    void overviewDeviceFilterAppliesWhereSupportedAndMarksPartialSources() throws Exception {
        Instant overviewFrom = NOW.minus(Duration.ofHours(1));
        when(dnsStatisticsService.getResolverStatistics(eq("unbound"), any(Instant.class), anyLong(), eq(ChronoUnit.SECONDS)))
                .thenAnswer(inv -> {
                    Instant start = inv.getArgument(1);
                    if (start instanceof Instant && start.equals(overviewFrom)) {
                        return List.of(bucket(overviewFrom, overviewFrom.plusSeconds(15),
                                ns("9.9.9.9", 3, 0, 0, 0, 20, 25, 10, 40,
                                        DnsRating.GOOD, DnsReliabilityRating.HIGH, DnsResponseTimeRating.FAST)));
                    }
                    return List.of();
                });
        when(dnsStatisticsService.getResolverStatistics(eq("unbound"), eq(overviewFrom)))
                .thenReturn(new ResolverStats(overviewFrom, NOW, List.of(
                        ns("9.9.9.9", 3, 0, 0, 0, 20, 25, 10, 40,
                                DnsRating.GOOD, DnsReliabilityRating.HIGH, DnsResponseTimeRating.FAST))));
        when(systemUpdater.getUpdatingStatus()).thenReturn(new UpdatingStatus());
        when(developerPrivilegedService.getServices()).thenReturn(List.of(
                new DeveloperServiceStatus("eblocker-icapserver.service", "active", "running", 0)));
        Device device1 = devices.get("device-1");
        when(filterStatisticsService.getStatistics(any(), any(), anyInt(), any(), eq(device1.getIpAddresses())))
                .thenAnswer(inv -> {
                    Instant from = inv.getArgument(0);
                    Instant to = inv.getArgument(1);
                    if (!(from instanceof Instant) || !(to instanceof Instant)) {
                        return null;
                    }
                    return filterStats(from, to, 14, 4);
                });
        OverviewResponse response = service.getOverview(Map.of("preset", "1h", "deviceId", "device-1"));
        assertEquals("device-1", response.context.getDeviceId());
        assertEquals("device-1", response.deviceFilter.requested);
        assertTrue(response.deviceFilter.supported);
        assertTrue(response.deviceFilter.applied);
        assertTrue(response.deviceFilter.partial);
        assertEquals("device_filter_partial", response.deviceFilter.reason);
        OverviewResponse.KpiCard blocked = response.kpis.stream()
                .filter(c -> "filter.blocked".equals(c.id)).findFirst().orElseThrow();
        assertEquals(4L, blocked.value);
        assertEquals("measured", blocked.status);
        assertTrue(response.sources.stream().anyMatch(s -> "dns.resolver".equals(s.getId())
                && "partial".equals(s.getStatus()) && "unsupported_device_filter".equals(s.getReason())));
        assertTrue(response.sources.stream().anyMatch(s -> "system.update".equals(s.getId())
                && "partial".equals(s.getStatus()) && "unsupported_device_filter".equals(s.getReason())));
        assertTrue(response.sources.stream().anyMatch(s -> "ssl.failures".equals(s.getId())
                && "partial".equals(s.getStatus()) && "device_filter_partial".equals(s.getReason())));
        assertTrue(response.sources.stream().anyMatch(s -> "filter.statistics".equals(s.getId())
                && "measured".equals(s.getStatus())));
    }

    // ------------------------------------------------------------------
    // Devices
    // ------------------------------------------------------------------

    @Test
    void devicesRowsIncludeWindowCountsRecordingStateRoutingAndMissingMarkers() throws Exception {
        Device device1 = devices.get("device-1");
        device1.setUseAnonymizationService(true);
        device1.setRouteThroughTor(true);
        device1.setUseVPNProfileID(7);
        Device device2 = devices.get("device-2");
        device2.setDomainRecordingEnabled(false);

        RecordedDomainCounter blocked = new RecordedDomainCounter();
        blocked.update(true, false);
        RecordedDomainCounter partial = new RecordedDomainCounter();
        partial.update(true, true);
        partial.update(false, true);
        RecordedDomainCounter allowed = new RecordedDomainCounter();
        allowed.update(false, false);
        when(domainRequestRecorder.getRecordedDomainRequests("device-1")).thenReturn(
                Map.of("a.example", blocked, "b.example", partial, "c.example", allowed));
        when(domainRequestRecorder.getRecordingStart("device-1")).thenReturn(NOW.minusSeconds(600));
        when(domainRequestRecorder.getRecordingEnd("device-1")).thenReturn(NOW);

        List<IpAddress> device1Ips = device1.getIpAddresses();
        when(filterStatisticsService.getStatistics(any(), any(), anyInt(), any(), eq(device1Ips))).thenAnswer(inv -> {
            Instant from = inv.getArgument(0);
            Instant to = inv.getArgument(1);
            if (!(from instanceof Instant) || !(to instanceof Instant)) {
                return null;
            }
            return from.equals(NOW.minus(Duration.ofHours(2)))
                    ? filterStats(from, to, 10, 2) : filterStats(from, to, 25, 5);
        });

        DevicesResponse response = service.getDevices(Map.of("preset", "1h"));
        assertFalse(response.devices.isEmpty());
        assertEquals(2, response.devices.size());
        DevicesResponse.DeviceRow row1 = response.devices.stream()
                .filter(r -> "device-1".equals(r.deviceId)).findFirst().orElseThrow();
        assertEquals("Living Room", row1.name);
        assertEquals(List.of("192.168.1.10", "fd00::10"), row1.ips);
        assertEquals(25L, row1.requests);
        assertEquals(5L, row1.blocked);
        assertEquals(20L, row1.allowed);
        assertEquals(1L, row1.partiallyBlocked);
        assertEquals("partial", row1.partiallyBlockedStatus);
        assertEquals("no_time_resolution", row1.partiallyBlockedReason);
        assertEquals("measured", row1.windowStatus);
        assertEquals("ok", row1.comparison.status);
        assertEquals(10L, row1.comparison.compareValue);
        assertEquals(15L, row1.comparison.delta);
        assertEquals(150.0, row1.comparison.deltaPercent);
        assertEquals("measured", row1.lastSeenStatus);
        assertNotNull(row1.lastSeen);
        assertTrue(row1.recording.enabled);
        assertEquals("measured", row1.recording.status);
        assertEquals(3L, row1.domains.total);
        assertEquals(1L, row1.domains.blocked);
        assertEquals(1L, row1.domains.partiallyBlocked);
        assertEquals(1L, row1.domains.allowed);
        assertTrue(row1.routing.tor);
        assertTrue(row1.routing.torEffective);
        assertEquals(7, row1.routing.vpnProfileId);
        assertTrue(row1.routing.vpnEffective);
        assertEquals("device-analysis", row1.link.target);
        assertEquals("device-1", row1.link.deviceId);

        DevicesResponse.DeviceRow row2 = response.devices.stream()
                .filter(r -> "device-2".equals(r.deviceId)).findFirst().orElseThrow();
        assertEquals("device-2", row2.name);
        assertNull(row2.requests);
        assertEquals("partial", row2.windowStatus);
        assertEquals("no_data", row2.windowReason);
        assertEquals("missing", row2.lastSeenStatus);
        assertEquals("no_data", row2.lastSeenReason);
        assertEquals("missing", row2.recording.status);
        assertEquals("no_data", row2.recording.reason);
        assertFalse(row2.recording.enabled);
        assertEquals("missing", row2.domains.status);
        assertEquals("no_data", row2.domains.reason);

        assertTrue(response.sources.stream().anyMatch(s -> "filter.statistics".equals(s.getId())
                && "partial".equals(s.getStatus())));
        assertTrue(response.sources.stream().anyMatch(s -> "domain.recorder".equals(s.getId())
                && "partial".equals(s.getStatus()) && "no_time_resolution".equals(s.getReason())));
        assertTrue(response.sources.stream().anyMatch(s -> "device.lastSeen".equals(s.getId())
                && "measured".equals(s.getStatus())));

        DevicesResponse filtered = service.getDevices(Map.of("preset", "1h", "deviceId", "device-1"));
        assertEquals(1, filtered.devices.size());
        assertEquals("device-1", filtered.devices.get(0).deviceId);
        assertEquals("device-1", filtered.deviceFilter.requested);
        assertTrue(filtered.deviceFilter.supported);
        assertTrue(filtered.deviceFilter.applied);
    }

    // ------------------------------------------------------------------
    // DNS
    // ------------------------------------------------------------------

    @Test
    void dnsResolversSeriesCacheComparisonAndSinceBoot() throws Exception {
        Instant from = NOW.minus(Duration.ofHours(1));
        Instant compareFrom = NOW.minus(Duration.ofHours(2));
        when(dnsStatisticsService.getResolverStatistics(eq("unbound"), any(Instant.class), anyLong(), eq(ChronoUnit.SECONDS)))
                .thenAnswer(inv -> {
                    Instant start = inv.getArgument(1);
                    if (start.equals(from)) {
                        return List.of(
                                bucket(from, from.plusSeconds(15),
                                        ns("9.9.9.9", 3, 0, 0, 1, 40, 44, 10, 90,
                                                DnsRating.GOOD, DnsReliabilityRating.HIGH, DnsResponseTimeRating.FAST),
                                        ns("1.1.1.1", 2, 0, 1, 0, 30, 35, 8, 60,
                                                DnsRating.MEDIUM, DnsReliabilityRating.MEDIUM, DnsResponseTimeRating.FAST)),
                                bucket(from.plusSeconds(15), from.plusSeconds(30),
                                        ns("9.9.9.9", 4, 0, 0, 1, 45, 48, 12, 95,
                                                DnsRating.GOOD, DnsReliabilityRating.HIGH, DnsResponseTimeRating.FAST)));
                    }
                    if (start.equals(compareFrom)) {
                        return List.of(bucket(compareFrom, compareFrom.plusSeconds(15),
                                ns("9.9.9.9", 5, 0, 0, 1, 40, 44, 10, 90,
                                        DnsRating.GOOD, DnsReliabilityRating.HIGH, DnsResponseTimeRating.FAST)));
                    }
                    return List.of();
                });
        when(dnsStatisticsService.getResolverStatistics(eq("unbound"), eq(from)))
                .thenReturn(new ResolverStats(from, NOW, List.of(
                        ns("9.9.9.9", 7, 0, 0, 2, 42, 46, 10, 95,
                                DnsRating.GOOD, DnsReliabilityRating.HIGH, DnsResponseTimeRating.FAST),
                        ns("1.1.1.1", 2, 0, 1, 0, 30, 35, 8, 60,
                                DnsRating.MEDIUM, DnsReliabilityRating.MEDIUM, DnsResponseTimeRating.FAST))));
        cacheInfo = new DnsCacheInfo(true, 75, 25, 75.0, 1767000000000L, 1767003600000L,
                1767001000000L, 1766990000000L, 3, 2, List.of(), null);
        localZones.add(new LocalDnsZoneStats("lan", 4, 1, 4, 40, 10.0, "ignored-error", 0));

        DnsResponse response = service.getDns(Map.of("preset", "1h"));

        assertEquals(1, response.resolvers.size());
        DnsResponse.ResolverEntry resolver = response.resolvers.get(0);
        assertEquals("unbound", resolver.id);
        assertEquals("measured", resolver.status);
        assertEquals(9L, resolver.summary.valid);
        assertEquals(0L, resolver.summary.invalid);
        assertEquals(1L, resolver.summary.error);
        assertEquals(2L, resolver.summary.timeout);
        assertEquals(12L, resolver.summary.total);
        assertEquals("ok", resolver.aggregateComparison.status);
        assertEquals(6L, resolver.aggregateComparison.compareValue);
        assertEquals(6L, resolver.aggregateComparison.delta);
        assertEquals(100.0, resolver.aggregateComparison.deltaPercent);
        assertEquals(2, resolver.nameservers.size());

        DnsResponse.NameServerEntry ns1 = resolver.nameservers.stream()
                .filter(n -> "9.9.9.9".equals(n.name)).findFirst().orElseThrow();
        assertEquals("measured", ns1.status);
        assertEquals(7L, ns1.summary.valid);
        assertEquals(2L, ns1.summary.timeout);
        assertEquals(42L, ns1.summary.medianMs);
        assertEquals(46L, ns1.summary.averageMs);
        assertEquals(10L, ns1.summary.minMs);
        assertEquals(95L, ns1.summary.maxMs);
        assertEquals("GOOD", ns1.summary.rating);
        assertEquals("HIGH", ns1.summary.reliabilityRating);
        assertEquals("FAST", ns1.summary.responseTimeRating);
        assertEquals("ok", ns1.comparison.status);
        assertEquals(5L, ns1.comparison.summary.valid);
        assertEquals(1L, ns1.comparison.summary.timeout);
        assertEquals(6L, ns1.comparison.summary.total);
        assertEquals(2, response.series.size());
        StatisticsEnvelope.Series series = response.series.stream()
                .filter(s -> s.id.equals(ns1.seriesId)).findFirst().orElseThrow();
        assertEquals("measured", series.status);
        assertEquals(15L, series.resolutionSeconds);
        assertEquals(2, series.points.size());
        assertEquals(3, series.points.get(0).get("valid"));
        assertEquals(40L, series.points.get(0).get("medianMs"));
        assertEquals("GOOD", series.points.get(0).get("rating"));
        assertEquals(Boolean.FALSE, series.points.get(0).get("noData"));
        assertEquals("ok", series.compareStatus);
        assertEquals(1, series.comparePoints.size());

        DnsResponse.NameServerEntry ns2 = resolver.nameservers.stream()
                .filter(n -> "1.1.1.1".equals(n.name)).findFirst().orElseThrow();
        assertEquals(1L, ns2.summary.error);
        assertEquals("MEDIUM", ns2.summary.rating);

        assertEquals(1, response.localZones.size());
        assertEquals("lan", response.localZones.get(0).zone);
        assertTrue(response.localZones.get(0).latencyMsAvg == 10.0);

        assertTrue(response.cache.available);
        assertEquals(75L, response.cache.hits);
        assertEquals(25L, response.cache.misses);
        assertEquals(100L, response.cache.totalLookups);
        assertEquals(75.0, response.cache.hitRate);
        assertEquals("measured", response.cache.hitRateStatus);
        assertEquals("partial", response.cache.status);
        assertEquals("not_window_scoped", response.cache.reason);
        assertEquals("not_window_scoped", response.cache.windowReason);
        assertEquals("insufficientData", response.cache.comparison.status);
        assertEquals("not_window_scoped", response.cache.comparison.reason);
        assertEquals(3L, response.cache.sinceBoot.restarts);
        assertEquals(2L, response.cache.sinceBoot.flushes);
        assertNotNull(response.cache.sinceBoot.lastFlush);
        assertNotNull(response.cache.sinceBoot.lastRestart);
        assertEquals("lastRestart", response.cache.sinceBoot.referenceKind);

        assertTrue(response.sinceBoot.stream().anyMatch(i -> "dns.cache.restarts".equals(i.id)
                && Long.valueOf(3L).equals(i.value) && "sinceBoot".equals(i.scope)));
        assertTrue(response.sinceBoot.stream().anyMatch(i -> "dns.cache.flushes".equals(i.id)));
        assertTrue(response.sinceBoot.stream().anyMatch(i -> "dns.cache.lastFlush".equals(i.id)));
        assertTrue(response.sinceBoot.stream().anyMatch(i -> "dns.cache.lastRestart".equals(i.id)));
        assertTrue(response.sources.stream().anyMatch(s -> "dns.resolver".equals(s.getId())
                && "measured".equals(s.getStatus())));
        assertTrue(response.sources.stream().anyMatch(s -> "dns.cache".equals(s.getId())
                && "partial".equals(s.getStatus()) && "not_window_scoped".equals(s.getReason())));
        assertTrue(response.sources.stream().anyMatch(s -> "dns.localZones".equals(s.getId())));
    }

    @Test
    void dnsCacheUnknownHitRateMissingDenominatorAndUnavailableCache() throws Exception {
        cacheInfo = new DnsCacheInfo(true, 0, 0, null, null, null, null, null, 0, 0, List.of(), null);
        DnsResponse zero = service.getDns(Map.of("preset", "1h"));
        assertNull(zero.cache.hitRate);
        assertEquals("missing", zero.cache.hitRateStatus);
        assertEquals("no_denominator", zero.cache.hitRateReason);
        assertEquals("partial", zero.cache.windowStatus);
        assertEquals("missing_timestamps", zero.cache.windowReason);

        clock.advanceSeconds(11);
        cacheInfo = DnsCacheInfo.unavailable(List.of(), null);
        DnsResponse unavailable = service.getDns(Map.of("preset", "1h"));
        assertEquals("missing", unavailable.cache.status);
        assertEquals("no_data", unavailable.cache.reason);
        assertFalse(unavailable.cache.available);
        assertNull(unavailable.cache.hits);
        assertEquals("missing", unavailable.cache.hitRateStatus);
        assertEquals("missing", unavailable.cache.sinceBoot.status);
        assertTrue(unavailable.sinceBoot.stream().anyMatch(i -> "dns.cache.restarts".equals(i.id)
                && "missing".equals(i.status)));
    }

    @Test
    void dnsResolverSourceFailureAndExplicitUnitPointCap() throws Exception {
        dnsResolvers.setDefaultResolver("broken");
        dnsResolvers.setCustomNameServers(List.of("unbound", "extra1", "extra2", "extra3", "extra4"));
        when(dnsStatisticsService.getResolverStatistics(eq("broken"), any(Instant.class), anyLong(), eq(ChronoUnit.SECONDS)))
                .thenThrow(new RuntimeException("boom"));
        when(dnsStatisticsService.getResolverStatistics(eq("unbound"), any(Instant.class), anyLong(), eq(ChronoUnit.SECONDS)))
                .thenAnswer(inv -> {
                    Instant start = inv.getArgument(1);
                    if (!(start instanceof Instant)) {
                        return List.of();
                    }
                    List<ResolverStats> result = new ArrayList<>();
                    for (int i = 0; i < 300; i++) {
                        Instant bStart = start.plusSeconds(i * 2520L);
                        result.add(bucket(bStart, bStart.plusSeconds(2520),
                                ns("9.9.9.9", 1, 0, 0, 0, 10, 12, 5, 20,
                                        DnsRating.GOOD, DnsReliabilityRating.HIGH, DnsResponseTimeRating.FAST)));
                    }
                    return result;
                });

        Instant sevenDaysAgo = NOW.minus(Duration.ofDays(7));
        when(dnsStatisticsService.getResolverStatistics(eq("unbound"), eq(sevenDaysAgo)))
                .thenReturn(new ResolverStats(sevenDaysAgo, NOW, List.of(
                        ns("9.9.9.9", 240, 0, 0, 0, 10, 12, 5, 20,
                                DnsRating.GOOD, DnsReliabilityRating.HIGH, DnsResponseTimeRating.FAST))));

        DnsResponse response = service.getDns(Map.of("preset", "7d", "unit", "minute"));
        assertEquals(4, response.resolvers.size());
        DnsResponse.ResolverEntry broken = response.resolvers.get(0);
        assertEquals("broken", broken.id);
        assertEquals("missing", broken.status);
        assertEquals("source_unavailable", broken.reason);
        DnsResponse.ResolverEntry unbound = response.resolvers.get(1);
        assertEquals("unbound", unbound.id);
        assertEquals("measured", unbound.status);
        assertEquals(2520L, response.series.get(0).resolutionSeconds);
        assertTrue(response.series.get(0).points.size() <= 240, "series must be capped at 240 points");
        assertTrue(response.sources.stream().anyMatch(s -> "dns.resolver".equals(s.getId())
                && "partial".equals(s.getStatus())));
    }

    // ------------------------------------------------------------------
    // Firewall
    // ------------------------------------------------------------------

    @Test
    void firewallTotalsTopDomainsRecordingSinceBootAndDeviceFilter() throws Exception {
        RecordedDomainCounter blocked = new RecordedDomainCounter();
        blocked.update(true, false);
        blocked.update(true, false);
        RecordedDomainCounter partial = new RecordedDomainCounter();
        partial.update(true, true);
        partial.update(false, true);
        RecordedDomainCounter allowed = new RecordedDomainCounter();
        allowed.update(false, false);
        when(domainRequestRecorder.getRecordedDomainRequests("device-1")).thenReturn(
                Map.of("blocked.example", blocked, "partial.example", partial, "allowed.example", allowed));
        when(domainRequestRecorder.getRecordingStart("device-1")).thenReturn(NOW.minusSeconds(1800));
        when(domainRequestRecorder.getRecordingEnd("device-1")).thenReturn(NOW);
        Device device2 = devices.get("device-2");
        RecordedDomainCounter shared = new RecordedDomainCounter();
        shared.update(true, false);
        when(domainRequestRecorder.getRecordedDomainRequests("device-2")).thenReturn(Map.of("blocked.example", shared));
        when(domainRequestRecorder.getRecordingStart("device-2")).thenReturn(NOW.minusSeconds(900));
        when(domainRequestRecorder.getRecordingEnd("device-2")).thenReturn(NOW);

        when(filterStatisticsService.getStatistics(any(), any(), anyInt(), any(), any())).thenAnswer(inv -> {
            Instant from = inv.getArgument(0);
            Instant to = inv.getArgument(1);
            if (!(from instanceof Instant) || !(to instanceof Instant)) {
                return null;
            }
            if (from.equals(NOW.minus(Duration.ofHours(2)))) {
                return filterStats(from, to, 50, 10);
            }
            return filterStats(from, to, 100, 30);
        });
        when(filterStatisticsService.getTotalStatistics(any())).thenReturn(
                filterStats(NOW.minus(Duration.ofDays(3)), NOW, 500, 100));

        FirewallResponse response = service.getFirewall(Map.of("preset", "1h"));
        assertEquals(100L, response.totals.queries);
        assertEquals(30L, response.totals.blocked);
        assertEquals(70L, response.totals.allowed);
        assertEquals("measured", response.totals.status);
        assertEquals("filter.statistics", response.totals.source);
        assertNotNull(response.totals.captureStart);
        assertEquals("ok", response.comparison.status);
        assertEquals(50L, response.comparison.compareValue);
        assertEquals(50L, response.comparison.delta);
        assertEquals(100.0, response.comparison.deltaPercent);

        assertEquals(1, response.series.size());
        StatisticsEnvelope.Series series = response.series.get(0);
        assertEquals("firewall.queries", series.id);
        assertEquals("measured", series.status);
        assertEquals(1, series.points.size());
        assertEquals(100L, series.points.get(0).get("queries"));
        assertNotNull(series.resolutionSeconds);

        assertEquals("partial", response.domains.status);
        assertEquals("no_time_resolution", response.domains.reason);
        assertEquals(1L, response.domains.blocked);
        assertEquals(1L, response.domains.partiallyBlocked);
        assertEquals(1L, response.domains.allowed);
        assertEquals(3L, response.domains.total);
        assertEquals(response.totalDomains, response.domains.total);
        assertEquals(NOW.minusSeconds(1800).toString(), response.domains.recordingStart);
        assertEquals(NOW.toString(), response.domains.recordingEnd);

        assertEquals(3, response.topDomains.size());
        assertTrue(response.topDomainsTruncated == false);
        FirewallResponse.TopDomain blockedTop = response.topDomains.stream()
                .filter(d -> "blocked.example".equals(d.domain)).findFirst().orElseThrow();
        assertEquals("blocked", blockedTop.status);
        assertEquals(3L, blockedTop.dnsRequests);
        assertEquals(3L, blockedTop.requests);
        assertEquals(3L, blockedTop.blockedRequests);
        assertEquals(2, blockedTop.deviceIds.size());
        FirewallResponse.TopDomain partialTop = response.topDomains.stream()
                .filter(d -> "partial.example".equals(d.domain)).findFirst().orElseThrow();
        assertEquals("partiallyBlocked", partialTop.status);
        assertEquals(2L, partialTop.patternDecisions);
        assertEquals(1L, partialTop.blockedRequests);
        assertEquals(1L, partialTop.allowedRequests);

        assertTrue(response.recording.enabled);
        assertEquals("measured", response.recording.status);
        assertEquals(NOW.minusSeconds(1800).toString(), response.recording.start);
        assertEquals(NOW.minus(Duration.ofDays(7)).toString(), response.recording.captureStart);

        assertTrue(response.sinceBoot.stream().anyMatch(i -> "firewall.total.queries".equals(i.id)
                && Long.valueOf(500L).equals(i.value) && "lastReset".equals(i.referenceKind)
                && "sinceBoot".equals(i.scope)));
        assertTrue(response.sinceBoot.stream().anyMatch(i -> "firewall.total.blocked".equals(i.id)
                && Long.valueOf(100L).equals(i.value)));
        assertTrue(response.sinceBoot.stream().anyMatch(i -> "firewall.recording.dnsRequests".equals(i.id)
                && Long.valueOf(4L).equals(i.value) && "recordingStart".equals(i.referenceKind)));
        assertTrue(response.sinceBoot.stream().anyMatch(i -> "firewall.recording.blockedDomains".equals(i.id)
                && Long.valueOf(1L).equals(i.value)));
        assertTrue(response.sinceBoot.stream().anyMatch(i -> "firewall.recording.partiallyBlockedDomains".equals(i.id)
                && Long.valueOf(1L).equals(i.value)));
        assertTrue(response.sources.stream().anyMatch(s -> "domain.recorder".equals(s.getId())
                && "partial".equals(s.getStatus()) && "no_time_resolution".equals(s.getReason())));
        assertTrue(response.sources.stream().anyMatch(s -> "filter.total".equals(s.getId())
                && "measured".equals(s.getStatus())));

        // Device filter applies to filter statistics and recorder
        Device device1 = devices.get("device-1");
        when(filterStatisticsService.getStatistics(any(), any(), anyInt(), any(), eq(device1.getIpAddresses())))
                .thenAnswer(inv -> {
                    Instant from = inv.getArgument(0);
                    Instant to = inv.getArgument(1);
                    if (!(from instanceof Instant) || !(to instanceof Instant)) {
                        return null;
                    }
                    return filterStats(from, to, 12, 4);
                });
        FirewallResponse filtered = service.getFirewall(Map.of("preset", "1h", "deviceId", "device-1"));
        assertEquals(12L, filtered.totals.queries);
        assertEquals(4L, filtered.totals.blocked);
        assertTrue(filtered.deviceFilter.supported);
        assertTrue(filtered.deviceFilter.applied);
        assertEquals("device-1", filtered.deviceFilter.requested);
        assertTrue(filtered.topDomains.stream().allMatch(d -> !d.deviceIds.contains("device-2")));
        assertEquals(1, filtered.topDomains.stream().filter(d -> "blocked.example".equals(d.domain))
                .findFirst().orElseThrow().deviceIds.size());
    }

    @Test
    void firewallMissingSourceShortWindowAndNoRecordingTimestamps() throws Exception {
        when(filterStatisticsService.getStatistics(any(), any(), anyInt(), any(), any()))
                .thenThrow(new RuntimeException("db down"));
        when(filterStatisticsService.getTotalStatistics(any())).thenThrow(new RuntimeException("db down"));
        FirewallResponse response = service.getFirewall(Map.of("preset", "1h"));
        assertEquals("missing", response.totals.status);
        assertEquals("source_unavailable", response.totals.reason);
        assertNull(response.totals.queries);
        assertEquals("missing", response.series.get(0).status);
        assertEquals("source_unavailable", response.series.get(0).reason);
        assertTrue(response.series.get(0).points.isEmpty());
        assertEquals("insufficientData", response.comparison.status);
        assertEquals("missing", response.domains.status);
        assertEquals("no_data", response.domains.reason);
        assertEquals("missing", response.recording.status);
        assertEquals("no_data", response.recording.reason);
        assertTrue(response.sinceBoot.stream().anyMatch(i -> "firewall.total.queries".equals(i.id)
                && "missing".equals(i.status) && "source_unavailable".equals(i.reason)));

        FirewallResponse shortWindow = service.getFirewall(Map.of(
                "from", NOW.minusSeconds(30).toString(), "to", NOW.minusSeconds(10).toString()));
        assertEquals("missing", shortWindow.series.get(0).status);
        assertEquals("window_too_short", shortWindow.series.get(0).reason);
    }

    // ------------------------------------------------------------------
    // HTTPS
    // ------------------------------------------------------------------

    @Test
    void httpsFailuresCategoriesAppsComparisonUntimedAndDeviceFilter() throws Exception {
        when(squidWarningService.isEnabled()).thenReturn(true);
        FailedConnection cert = new FailedConnection(List.of("device-1"), List.of("cert.example"),
                List.of("crtvd:18:X509_V_ERR_DEPTH_ZERO_SELF_SIGNED_CERT"),
                NOW.minus(Duration.ofMinutes(10)), List.of(NOW.minus(Duration.ofMinutes(90)), NOW.minus(Duration.ofMinutes(20)), NOW.minus(Duration.ofMinutes(10))),
                3, NOW.minus(Duration.ofMinutes(90)));
        FailedConnection reset = new FailedConnection(List.of("device-1", "device-2"), List.of("reset.example"),
                List.of("SQUID_TLS_ERR_ACCEPT+TLS_IO_ERR=5+errno=104:system call failure"),
                NOW.minus(Duration.ofMinutes(40)), List.of(NOW.minus(Duration.ofMinutes(40))), 1, NOW.minus(Duration.ofMinutes(40)));
        FailedConnection other = new FailedConnection(List.of("device-1"), List.of("other.example"),
                List.of("weird failure"), NOW.minus(Duration.ofMinutes(30)), null, 5, NOW.minus(Duration.ofMinutes(60)));
        FailedConnection untimed = new FailedConnection(List.of("device-1"), List.of("untimed.example"),
                List.of("weird failure"), null, null, 0, null);
        when(squidWarningService.updatedFailedConnections()).thenReturn(List.of(cert, reset, other, untimed));

        AppWhitelistModule module = mock(AppWhitelistModule.class);
        when(module.getId()).thenReturn(1);
        when(module.getName()).thenReturn("Music App");
        when(module.getWhitelistedDomains()).thenReturn(List.of("cert.example"));
        appModules.add(module);

        HttpsResponse response = service.getHttps(Map.of("preset", "1h"));
        assertTrue(response.recording.enabled);
        assertEquals("measured", response.recording.status);
        assertTrue(response.recording.snapshotOnly);
        assertEquals(4L, response.windowErrorCount);
        assertEquals(1L, response.untimedConnections);
        assertNotNull(response.captureStart);
        assertEquals(3, response.categories.size());
        Map<String, Long> categoryCounts = new LinkedHashMap<>();
        for (HttpsResponse.CategoryCount category : response.categories) {
            categoryCounts.put(category.id, category.count);
        }
        assertEquals(2L, categoryCounts.get("CERT_ERROR"));
        assertEquals(1L, categoryCounts.get("TLS_RESET"));
        assertEquals(1L, categoryCounts.get("OTHER"));

        assertEquals(3, response.failures.size());
        HttpsResponse.FailureEntry certEntry = response.failures.stream()
                .filter(f -> "cert.example".equals(f.domain)).findFirst().orElseThrow();
        assertEquals(2L, certEntry.occurrences);
        assertEquals(3L, certEntry.totalKnown);
        assertFalse(certEntry.truncated);
        assertEquals("measured", certEntry.status);
        assertEquals(List.of("CERT_ERROR"), certEntry.categories);
        assertNotNull(certEntry.firstOccurrence);
        assertNotNull(certEntry.lastOccurrence);
        HttpsResponse.FailureEntry otherEntry = response.failures.stream()
                .filter(f -> "other.example".equals(f.domain)).findFirst().orElseThrow();
        assertTrue(otherEntry.truncated);
        assertEquals("partial", otherEntry.status);
        assertEquals("occurrences_truncated", otherEntry.reason);
        assertEquals(List.of("OTHER"), otherEntry.categories);

        assertFalse(response.failures.stream().anyMatch(f -> "untimed.example".equals(f.domain)));
        assertTrue(response.snapshotOnlyFields.stream().anyMatch(f -> "ssl.failures.untimed".equals(f.id)
                && "missing_timestamps".equals(f.reason)));
        assertTrue(response.snapshotOnlyFields.stream().anyMatch(f -> "ssl.failures.occurrences".equals(f.id)
                && "occurrences_truncated".equals(f.reason)));

        assertEquals(1, response.apps.size());
        assertEquals(1, response.apps.get(0).id);
        assertEquals("Music App", response.apps.get(0).name);
        assertEquals(2L, response.apps.get(0).occurrences);
        assertEquals(List.of("cert.example"), response.apps.get(0).domains);

        assertEquals("ok", response.comparison.status);
        assertEquals(1L, response.comparison.compareValue);
        assertEquals(3L, response.comparison.delta);
        assertEquals(300.0, response.comparison.deltaPercent);
        assertTrue(response.sources.stream().anyMatch(s -> "ssl.failures".equals(s.getId())
                && "partial".equals(s.getStatus()) && "missing_timestamps".equals(s.getReason())));
        assertTrue(response.sources.stream().anyMatch(s -> "ssl.recording".equals(s.getId())
                && "measured".equals(s.getStatus())));
        assertEquals(2, response.links.size());

        HttpsResponse filtered = service.getHttps(Map.of("preset", "1h", "deviceId", "device-2"));
        assertEquals(1L, filtered.windowErrorCount);
        assertTrue(filtered.deviceFilter.partial);
        assertEquals("partial", filtered.deviceFilter.precision);
        assertEquals("device_filter_partial", filtered.deviceFilter.reason);
        assertEquals("partial", filtered.sources.stream().filter(s -> "ssl.failures".equals(s.getId()))
                .findFirst().orElseThrow().getStatus());
        assertEquals("device_filter_partial", filtered.sources.stream().filter(s -> "ssl.failures".equals(s.getId()))
                .findFirst().orElseThrow().getReason());
        assertEquals(1, filtered.failures.size());
        assertEquals("reset.example", filtered.failures.get(0).domain);
    }

    @Test
    void httpsSourceUnavailableAndRecordingFailure() throws Exception {
        when(squidWarningService.updatedFailedConnections()).thenThrow(new RuntimeException("io"));
        when(squidWarningService.isEnabled()).thenThrow(new RuntimeException("io"));
        HttpsResponse response = service.getHttps(Map.of("preset", "1h"));
        assertEquals("missing", response.recording.status);
        assertEquals("source_unavailable", response.recording.reason);
        assertEquals("missing", response.sources.stream().filter(s -> "ssl.failures".equals(s.getId()))
                .findFirst().orElseThrow().getStatus());
        assertEquals("source_unavailable", response.sources.stream().filter(s -> "ssl.failures".equals(s.getId()))
                .findFirst().orElseThrow().getReason());
        assertTrue(response.failures.isEmpty());
        assertEquals("missing", response.sources.stream().filter(s -> "ssl.apps".equals(s.getId()))
                .findFirst().orElseThrow().getStatus());
    }

    // ------------------------------------------------------------------
    // VPN / Tor
    // ------------------------------------------------------------------

    @Test
    void vpnTorStateRoutingProfilesServerAndMissingTelemetry() throws Exception {
        Device device1 = devices.get("device-1");
        device1.setUseAnonymizationService(true);
        device1.setRouteThroughTor(true);
        Device device2 = devices.get("device-2");
        device2.setUseAnonymizationService(true);
        device2.setUseVPNProfileID(7);
        when(torController.isControlConnectionAvailable()).thenReturn(true);
        when(torController.getCurrentExitNodeCountries()).thenReturn(Set.of("FR", "DE"));

        OpenVpnProfile profile = new OpenVpnProfile(7, "Work VPN");
        profile.setEnabled(true);
        when(openVpnService.getVpnProfiles()).thenReturn(List.<VpnProfile>of(profile));
        VpnStatus status = new VpnStatus();
        status.setProfileId(7);
        status.setActive(true);
        status.setUp(true);
        status.setDevices(new LinkedHashSet<>(Set.of("device-2")));
        when(openVpnService.getStatus(profile)).thenReturn(status);
        VpnServerStatus serverStatus = new VpnServerStatus();
        serverStatus.setRunning(true);
        serverStatus.setFirstStart(false);
        serverStatus.setHost("vpn.example.test");
        serverStatus.setMappedPort(1194);
        when(openVpnServerService.getOpenVpnServerStatus()).thenReturn(serverStatus);

        VpnTorResponse response = service.getVpnTor(Map.of("preset", "1h"));
        assertEquals("active", response.tor.state);
        assertTrue(response.tor.controlConnectionAvailable);
        assertTrue(response.tor.enabled);
        assertEquals(1, response.tor.routedDeviceCount);
        assertEquals(List.of("DE", "FR"), response.tor.exitNodeCountries);
        assertEquals("measured", response.tor.status);
        assertTrue(response.tor.missing.size() >= 5);
        for (VpnTorResponse.MissingField field : response.tor.missing) {
            assertEquals("missing", field.status);
            assertEquals("not_instrumented", field.reason);
        }
        assertNotNull(response.missingData);
        assertFalse(response.missingData.isEmpty());
        assertTrue(response.sources.stream().anyMatch(s -> "tor.telemetry".equals(s.getId())
                && "missing".equals(s.getStatus()) && "not_instrumented".equals(s.getReason())));

        assertEquals(2, response.routedDevices.size());
        VpnTorResponse.RoutedDevice torDevice = response.routedDevices.stream()
                .filter(d -> "device-1".equals(d.deviceId)).findFirst().orElseThrow();
        assertTrue(torDevice.torEffective);
        assertEquals("tor", torDevice.dnsPath);
        VpnTorResponse.RoutedDevice vpnDevice = response.routedDevices.stream()
                .filter(d -> "device-2".equals(d.deviceId)).findFirst().orElseThrow();
        assertTrue(vpnDevice.vpnEffective);
        assertEquals(7, vpnDevice.vpnProfileId);
        assertEquals("vpn", vpnDevice.dnsPath);

        assertEquals(1, response.vpnProfiles.size());
        VpnTorResponse.VpnProfileEntry entry = response.vpnProfiles.get(0);
        assertEquals(7, entry.id);
        assertEquals("Work VPN", entry.name);
        assertEquals("measured", entry.status);
        assertTrue(entry.runtime.active);
        assertTrue(entry.runtime.up);
        assertEquals(List.of("device-2"), entry.runtime.devices);
        assertEquals(1, response.activeVpnRouting.size());
        assertEquals(7, response.activeVpnRouting.get(0).profileId);
        assertEquals(List.of("device-2"), response.activeVpnRouting.get(0).devices);

        assertEquals("measured", response.vpnServer.status);
        assertTrue(response.vpnServer.running);
        assertEquals("vpn.example.test", response.vpnServer.host);
        assertEquals(1194, response.vpnServer.mappedPort);
        assertEquals(3, response.links.size());
        assertEquals("unavailable", response.comparison.status);
        assertEquals("snapshot_only", response.comparison.reason);

        VpnTorResponse filtered = service.getVpnTor(Map.of("preset", "1h", "deviceId", "device-2"));
        assertEquals(1, filtered.routedDevices.size());
        assertEquals("device-2", filtered.routedDevices.get(0).deviceId);
        assertTrue(filtered.deviceFilter.partial);
        assertEquals("device_filter_partial", filtered.deviceFilter.reason);

        when(torController.isControlConnectionAvailable()).thenReturn(false);
        VpnTorResponse unreachable = service.getVpnTor(Map.of("preset", "6h"));
        assertEquals("unreachable", unreachable.tor.state);
        when(torController.isControlConnectionAvailable()).thenThrow(new RuntimeException("unexpected"));
        VpnTorResponse unknown = service.getVpnTor(Map.of("preset", "24h"));
        assertEquals("unknown", unknown.tor.state);
        assertEquals("missing", unknown.tor.status);
        assertEquals("source_unavailable", unknown.tor.reason);
    }

    @Test
    void vpnTorInactiveAndSourceFailures() throws Exception {
        when(torController.isControlConnectionAvailable()).thenReturn(false);
        VpnTorResponse inactive = service.getVpnTor(Map.of());
        assertEquals("inactive", inactive.tor.state);
        assertEquals("measured", inactive.tor.status);

        when(openVpnService.getVpnProfiles()).thenThrow(new RuntimeException("io"));
        when(openVpnServerService.getOpenVpnServerStatus()).thenThrow(new RuntimeException("io"));
        VpnTorResponse failed = service.getVpnTor(Map.of("preset", "15m"));
        assertTrue(failed.sources.stream().anyMatch(s -> "vpn.profiles".equals(s.getId())
                && "missing".equals(s.getStatus()) && "source_unavailable".equals(s.getReason())));
        assertTrue(failed.sources.stream().anyMatch(s -> "vpn.server".equals(s.getId())
                && "missing".equals(s.getStatus()) && "source_unavailable".equals(s.getReason())));
        assertEquals("source_unavailable", failed.vpnServer.reason);
    }

    // ------------------------------------------------------------------
    // System
    // ------------------------------------------------------------------

    @Test
    void systemSnapshotServicesUpdateEventsComparisonAndDeviceFilter() throws Exception {
        when(developerPrivilegedService.getServices()).thenReturn(List.of(
                new DeveloperServiceStatus("eblocker-icapserver.service", "active", "running", 0),
                new DeveloperServiceStatus("squid.service", "active", "running", 1)));
        UpdatingStatus updatingStatus = new UpdatingStatus();
        updatingStatus.setUpdatesAvailable(true);
        updatingStatus.setProjectVersion("4.6.14");
        updatingStatus.setListsPacketVersion("2027.01");
        updatingStatus.setUpdateablePackages(List.of("pkg-a", "pkg-b"));
        when(systemUpdater.getUpdatingStatus()).thenReturn(updatingStatus);
        when(systemUpdater.getLastUpdateTime()).thenReturn(LocalDateTime.of(2027, 1, 1, 9, 0));

        List<Event> events = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            Event event = new Event();
            event.setType(i == 0 ? EventType.POWER_FAILURE : EventType.ICAP_SERVER_STARTED);
            event.setTimestamp(NOW.minusSeconds(i * 60L));
            event.setEventDetails(Map.of("detail", "SECRET-DOMAIN-" + i));
            events.add(event);
        }
        when(eventService.getEvents()).thenReturn(events);

        SystemResponse response = service.getSystem(Map.of("preset", "1h"));
        assertEquals("measured", response.system.status);
        assertTrue(response.system.snapshotOnly);
        assertEquals(12345.5, response.system.uptimeSeconds);
        assertEquals(0.42, response.system.loadAverage);
        assertEquals(4, response.system.processors);
        assertEquals(8_000_000_000L, response.system.memoryTotalBytes);
        assertEquals(5_000_000_000L, response.system.memoryAvailableBytes);
        assertEquals(2_000_000_000L, response.system.memoryFreeBytes);
        assertEquals("/", response.system.diskPath);
        assertEquals(100_000_000_000L, response.system.diskTotalBytes);
        assertEquals(40_000_000_000L, response.system.diskUsableBytes);
        assertEquals(2, response.system.interfaces.size());
        assertEquals(1, response.system.routes.size());
        assertFalse(response.system.interfacesTruncated);
        assertFalse(response.system.routesTruncated);

        assertEquals(2, response.services.size());
        assertEquals("measured", response.servicesStatus);
        assertEquals("pkg-a", response.update.updateablePackages.get(0));
        assertEquals("idle", response.update.state);
        assertEquals("measured", response.update.status);
        assertEquals("2027-01-01T08:00:00Z", response.update.lastUpdateTime);
        assertEquals("measured", response.sources.stream().filter(s -> "system.update".equals(s.getId()))
                .findFirst().orElseThrow().getStatus());

        assertEquals(20, response.events.size());
        assertTrue(response.eventsTruncated);
        assertEquals("POWER_FAILURE", response.events.get(0).type);
        assertEquals("measured", response.sources.stream().filter(s -> "system.events".equals(s.getId()))
                .findFirst().orElseThrow().getStatus());

        assertEquals("unavailable", response.comparison.status);
        assertEquals("no_time_series", response.comparison.reason);
        assertTrue(response.sinceBoot.stream().anyMatch(i -> "system.uptimeSeconds".equals(i.id)
                && "sinceBoot".equals(i.scope) && "boot".equals(i.referenceKind)
                && Double.valueOf(12345.5).equals(i.value)));

        SystemResponse filtered = service.getSystem(Map.of("preset", "1h", "deviceId", "device-1"));
        assertEquals("device-1", filtered.context.getDeviceId());
        assertFalse(filtered.deviceFilter.supported);
        assertFalse(filtered.deviceFilter.applied);
        assertEquals("unsupported_device_filter", filtered.deviceFilter.reason);
        assertTrue(filtered.sources.stream().anyMatch(s -> "deviceFilter".equals(s.getId())
                && "missing".equals(s.getStatus()) && "unsupported_device_filter".equals(s.getReason())));
    }

    @Test
    void systemHandlesServiceUpdateEventAndInfoFailures() throws Exception {
        when(developerPrivilegedService.getServices()).thenThrow(new RuntimeException("script"));
        when(systemUpdater.getUpdatingStatus()).thenThrow(new RuntimeException("updater"));
        when(eventService.getEvents()).thenThrow(new RuntimeException("events"));
        SystemResponse response = service.getSystem(Map.of("preset", "1h"));
        assertEquals("missing", response.servicesStatus);
        assertEquals("source_unavailable", response.servicesReason);
        assertEquals("missing", response.update.status);
        assertEquals("source_unavailable", response.update.reason);
        assertEquals("unknown", response.update.state);
        assertEquals("missing", response.sources.stream().filter(s -> "system.events".equals(s.getId()))
                .findFirst().orElseThrow().getStatus());
        assertEquals("source_unavailable", response.sources.stream().filter(s -> "system.events".equals(s.getId()))
                .findFirst().orElseThrow().getReason());

        StatisticsHubService failingInfo = new StatisticsHubService(clock, analysisWindow, deviceService,
                domainRequestRecorder, filterStatisticsService, dnsStatisticsService, dnsService, squidWarningService,
                appModuleService, torController, openVpnService, openVpnServerService, developerPrivilegedService,
                systemUpdater, eventService, () -> {
                    throw new RuntimeException("proc unavailable");
                }, new StatisticsCache(clock, Duration.ofSeconds(10), 64));
        SystemResponse infoFailed = failingInfo.getSystem(Map.of("preset", "1h"));
        assertEquals("missing", infoFailed.system.status);
        assertEquals("source_unavailable", infoFailed.system.reason);
        assertEquals("missing", infoFailed.sources.stream().filter(s -> "system.info".equals(s.getId()))
                .findFirst().orElseThrow().getStatus());
    }

    // ------------------------------------------------------------------
    // Caching
    // ------------------------------------------------------------------

    @Test
    void cacheHitsWithinTtlExpiresAndSeparatesKeys() throws Exception {
        when(dnsStatisticsService.getResolverStatistics(eq("unbound"), any(Instant.class), anyLong(), eq(ChronoUnit.SECONDS)))
                .thenReturn(List.of());

        DnsResponse first = service.getDns(Map.of("preset", "1h"));
        DnsResponse second = service.getDns(Map.of("preset", "1h"));
        assertTrue(first == second, "same query within TTL must return cached response");
        // One resolver call for the window and one for the default comparison window.
        verify(dnsStatisticsService, times(2))
                .getResolverStatistics(eq("unbound"), any(Instant.class), anyLong(), eq(ChronoUnit.SECONDS));
        assertEquals(1L, service.getResponseCache().getHits());

        // Different context parameters use separate cache keys
        service.getDns(Map.of("preset", "1h", "compare", "none"));
        service.getDns(Map.of("preset", "1h", "deviceId", "device-1"));
        service.getDns(Map.of("preset", "1h", "deviceId", "device-2"));
        service.getDns(Map.of("preset", "6h"));
        service.getFirewall(Map.of("preset", "1h"));
        verify(dnsStatisticsService, times(9))
                .getResolverStatistics(eq("unbound"), any(Instant.class), anyLong(), eq(ChronoUnit.SECONDS));

        clock.advanceSeconds(9);
        assertTrue(first == service.getDns(Map.of("preset", "1h")), "still cached before TTL");
        clock.advanceSeconds(2);
        DnsResponse expired = service.getDns(Map.of("preset", "1h"));
        assertFalse(first == expired, "entry must expire after TTL");
        assertEquals(NOW.plusSeconds(11).toString(), expired.context.getTo().toString());
        verify(dnsStatisticsService, times(11))
                .getResolverStatistics(eq("unbound"), any(Instant.class), anyLong(), eq(ChronoUnit.SECONDS));
    }

    // ------------------------------------------------------------------
    // Round 1 review regressions (F2-F6)
    // ------------------------------------------------------------------

    @Test
    void firewallDomainsMergeUniqueDomainsAndMixedDnsIsPartiallyBlocked() throws Exception {
        RecordedDomainCounter blockedOnOne = new RecordedDomainCounter();
        blockedOnOne.update(true, false);
        RecordedDomainCounter allowedOnTwo = new RecordedDomainCounter();
        allowedOnTwo.update(false, false);
        when(domainRequestRecorder.getRecordedDomainRequests("device-1")).thenReturn(Map.of("mixed.example", blockedOnOne));
        when(domainRequestRecorder.getRecordedDomainRequests("device-2")).thenReturn(Map.of("mixed.example", allowedOnTwo));
        when(domainRequestRecorder.getRecordingStart("device-1")).thenReturn(NOW.minusSeconds(600));
        when(domainRequestRecorder.getRecordingEnd("device-1")).thenReturn(NOW);

        FirewallResponse response = service.getFirewall(Map.of("preset", "1h"));
        assertEquals(1L, response.domains.total);
        assertEquals(1L, response.totalDomains);
        assertEquals(1L, response.domains.partiallyBlocked);
        assertEquals(0L, response.domains.blocked);
        assertEquals(0L, response.domains.allowed);
        assertEquals(2L, response.domains.dnsRequests);
        assertEquals(1, response.topDomains.size());
        assertEquals("partiallyBlocked", response.topDomains.get(0).status);
        assertEquals(2L, response.topDomains.get(0).requests);
        assertEquals(1L, response.topDomains.get(0).blockedRequests);
        assertEquals(1L, response.topDomains.get(0).allowedRequests);
        assertEquals(2, response.topDomains.get(0).deviceIds.size());
        assertTrue(response.sinceBoot.stream().anyMatch(i -> "firewall.recording.blockedDomains".equals(i.id)
                && Long.valueOf(0L).equals(i.value)));
        assertTrue(response.sinceBoot.stream().anyMatch(i -> "firewall.recording.partiallyBlockedDomains".equals(i.id)
                && Long.valueOf(1L).equals(i.value)));

        OverviewResponse overview = service.getOverview(Map.of("preset", "1h"));
        OverviewResponse.KpiCard partial = overview.kpis.stream()
                .filter(k -> "firewall.partiallyBlocked".equals(k.id)).findFirst().orElseThrow();
        assertEquals(1L, partial.value);
        assertEquals("partial", partial.status);
        assertEquals("no_time_resolution", partial.reason);
    }

    @Test
    void overviewDnsSourceMatchesDnsEndpointWithMissingOrFailedResolver() throws Exception {
        dnsResolvers.setDefaultResolver("unbound");
        dnsResolvers.setCustomNameServers(List.of("missing"));
        Instant from = NOW.minus(Duration.ofHours(1));
        Instant compareFrom = NOW.minus(Duration.ofHours(2));
        when(dnsStatisticsService.getResolverStatistics(eq("unbound"), any(Instant.class), anyLong(), eq(ChronoUnit.SECONDS)))
                .thenAnswer(inv -> {
                    Instant start = inv.getArgument(1);
                    if (!(start instanceof Instant)) {
                        return List.of();
                    }
                    if (start.equals(from)) {
                        return List.of(bucket(from, from.plusSeconds(15),
                                ns("9.9.9.9", 3, 0, 0, 0, 20, 25, 10, 40,
                                        DnsRating.GOOD, DnsReliabilityRating.HIGH, DnsResponseTimeRating.FAST)));
                    }
                    if (start.equals(compareFrom)) {
                        return List.of(bucket(compareFrom, compareFrom.plusSeconds(15),
                                ns("9.9.9.9", 2, 0, 0, 0, 20, 25, 10, 40,
                                        DnsRating.GOOD, DnsReliabilityRating.HIGH, DnsResponseTimeRating.FAST)));
                    }
                    return List.of();
                });
        when(dnsStatisticsService.getResolverStatistics(eq("unbound"), eq(from)))
                .thenReturn(new ResolverStats(from, NOW, List.of(
                        ns("9.9.9.9", 3, 0, 0, 0, 20, 25, 10, 40,
                                DnsRating.GOOD, DnsReliabilityRating.HIGH, DnsResponseTimeRating.FAST))));
        when(dnsStatisticsService.getResolverStatistics(eq("missing"), any(Instant.class), anyLong(), eq(ChronoUnit.SECONDS)))
                .thenReturn(List.of());

        OverviewResponse overview = service.getOverview(Map.of("preset", "1h"));
        DnsResponse dns = service.getDns(Map.of("preset", "1h"));
        AnalysisSource overviewDns = overview.sources.stream()
                .filter(s -> "dns.resolver".equals(s.getId())).findFirst().orElseThrow();
        AnalysisSource dnsDns = dns.sources.stream()
                .filter(s -> "dns.resolver".equals(s.getId())).findFirst().orElseThrow();
        OverviewResponse.KpiCard dnsKpi = overview.kpis.stream()
                .filter(k -> "dns.queries".equals(k.id)).findFirst().orElseThrow();
        assertEquals("partial", overviewDns.getStatus());
        assertEquals("partial_sources", overviewDns.getReason());
        assertEquals("partial", dnsKpi.status);
        assertEquals("partial_sources", dnsKpi.reason);
        assertEquals(dnsDns.getStatus(), overviewDns.getStatus());
        assertEquals(dnsDns.getReason(), overviewDns.getReason());
        assertEquals(3L, dnsKpi.value);
        assertEquals("ok", dnsKpi.comparison.status);
        assertEquals(2L, dnsKpi.comparison.compareValue);
        assertEquals("partial_sources", dns.sources.stream().filter(s -> "dns.resolver".equals(s.getId()))
                .findFirst().orElseThrow().getReason());
        assertEquals("missing", dns.resolvers.stream().filter(r -> "missing".equals(r.id))
                .findFirst().orElseThrow().status);

        // A resolver that fails is reported consistently too.
        when(dnsStatisticsService.getResolverStatistics(eq("missing"), any(Instant.class), anyLong(), eq(ChronoUnit.SECONDS)))
                .thenThrow(new RuntimeException("resolver source down"));
        service.getResponseCache().clear();
        OverviewResponse failedOverview = service.getOverview(Map.of("preset", "1h"));
        DnsResponse failedDns = service.getDns(Map.of("preset", "1h"));
        AnalysisSource failedOverviewDns = failedOverview.sources.stream()
                .filter(s -> "dns.resolver".equals(s.getId())).findFirst().orElseThrow();
        AnalysisSource failedDnsDns = failedDns.sources.stream()
                .filter(s -> "dns.resolver".equals(s.getId())).findFirst().orElseThrow();
        assertEquals("partial", failedOverviewDns.getStatus());
        assertEquals(failedDnsDns.getStatus(), failedOverviewDns.getStatus());
        assertEquals(failedDnsDns.getReason(), failedOverviewDns.getReason());
        assertEquals("partial", failedOverview.kpis.stream().filter(k -> "dns.queries".equals(k.id))
                .findFirst().orElseThrow().status);
        assertEquals("source_unavailable", failedDns.resolvers.stream().filter(r -> "missing".equals(r.id))
                .findFirst().orElseThrow().reason);
    }

    @Test
    void firewallAndOverviewSinceBootTotalsRespectDeviceFilterOrMarkFallback() throws Exception {
        Device device1 = devices.get("device-1");
        RecordedDomainCounter blocked = new RecordedDomainCounter();
        blocked.update(true, false);
        blocked.update(true, false);
        when(domainRequestRecorder.getRecordedDomainRequests("device-1")).thenReturn(Map.of("blocked.example", blocked));
        when(filterStatisticsService.getTotalStatistics(any())).thenReturn(
                filterStats(NOW.minus(Duration.ofDays(3)), NOW, 500, 100));

        // 1) Filtered since-boot counters are computed from the last-reset timestamp
        //    with the device IPs, so the since-boot strip matches the device filter.
        when(filterStatisticsService.getStatistics(any(), any(), anyInt(), any(), eq(device1.getIpAddresses())))
                .thenAnswer(inv -> {
                    Instant from = inv.getArgument(0);
                    Instant to = inv.getArgument(1);
                    if (!(from instanceof Instant) || !(to instanceof Instant)) {
                        return null;
                    }
                    return filterStats(from, to, 12, 4);
                });
        FirewallResponse filtered = service.getFirewall(Map.of("preset", "1h", "deviceId", "device-1"));
        assertEquals(12L, filtered.totals.queries);
        StatisticsEnvelope.SinceBootItem sinceBootQueries = filtered.sinceBoot.stream()
                .filter(i -> "firewall.total.queries".equals(i.id)).findFirst().orElseThrow();
        StatisticsEnvelope.SinceBootItem sinceBootBlocked = filtered.sinceBoot.stream()
                .filter(i -> "firewall.total.blocked".equals(i.id)).findFirst().orElseThrow();
        assertEquals(12L, sinceBootQueries.value);
        assertEquals(4L, sinceBootBlocked.value);
        assertEquals("measured", sinceBootQueries.status);
        assertEquals("lastReset", sinceBootQueries.referenceKind);
        assertTrue(filtered.deviceFilter.supported);
        assertTrue(filtered.deviceFilter.applied);
        assertFalse(filtered.deviceFilter.partial);
        assertNull(filtered.deviceFilter.unfilteredFields);

        service.getResponseCache().clear();
        OverviewResponse overviewFiltered = service.getOverview(Map.of("preset", "1h", "deviceId", "device-1"));
        StatisticsEnvelope.SinceBootItem overviewSinceBoot = overviewFiltered.sinceBoot.stream()
                .filter(i -> "firewall.total.queries".equals(i.id)).findFirst().orElseThrow();
        assertEquals(12L, overviewSinceBoot.value);
        assertEquals("measured", overviewSinceBoot.status);
        assertNull(overviewFiltered.deviceFilter.unfilteredFields);

        // 2) If the device-filtered since-boot computation fails, the global total
        //    counters are never presented as fully filtered: both the since-boot items
        //    and deviceFilter are marked partial with the unfiltered field list.
        Instant beginFloor = NOW.minus(Duration.ofDays(3)).truncatedTo(ChronoUnit.MINUTES);
        when(filterStatisticsService.getStatistics(any(), any(), anyInt(), any(), eq(device1.getIpAddresses())))
                .thenAnswer(inv -> {
                    Instant from = inv.getArgument(0);
                    Instant to = inv.getArgument(1);
                    if (!(from instanceof Instant) || !(to instanceof Instant)) {
                        return null;
                    }
                    if (from.equals(beginFloor)) {
                        throw new RuntimeException("total scan failed");
                    }
                    return filterStats(from, to, 12, 4);
                });
        service.getResponseCache().clear();
        FirewallResponse fallback = service.getFirewall(Map.of("preset", "1h", "deviceId", "device-1"));
        assertEquals(12L, fallback.totals.queries);
        StatisticsEnvelope.SinceBootItem fallbackQueries = fallback.sinceBoot.stream()
                .filter(i -> "firewall.total.queries".equals(i.id)).findFirst().orElseThrow();
        assertEquals(500L, fallbackQueries.value);
        assertEquals("partial", fallbackQueries.status);
        assertEquals("device_filter_partial", fallbackQueries.reason);
        assertTrue(fallback.deviceFilter.supported);
        assertTrue(fallback.deviceFilter.applied);
        assertTrue(fallback.deviceFilter.partial);
        assertEquals("partial", fallback.deviceFilter.precision);
        assertEquals("device_filter_partial", fallback.deviceFilter.reason);
        assertNotNull(fallback.deviceFilter.unfilteredFields);
        assertTrue(fallback.deviceFilter.unfilteredFields.contains("sinceBoot:firewall.total.queries"));
        assertTrue(fallback.deviceFilter.unfilteredFields.contains("sinceBoot:firewall.total.blocked"));
        assertEquals("partial", fallback.sources.stream().filter(s -> "filter.total".equals(s.getId()))
                .findFirst().orElseThrow().getStatus());
        assertEquals("device_filter_partial", fallback.sources.stream().filter(s -> "filter.total".equals(s.getId()))
                .findFirst().orElseThrow().getReason());

        service.getResponseCache().clear();
        OverviewResponse overviewFallback = service.getOverview(Map.of("preset", "1h", "deviceId", "device-1"));
        StatisticsEnvelope.SinceBootItem overviewFallbackItem = overviewFallback.sinceBoot.stream()
                .filter(i -> "firewall.total.queries".equals(i.id)).findFirst().orElseThrow();
        assertEquals("partial", overviewFallbackItem.status);
        assertEquals("device_filter_partial", overviewFallbackItem.reason);
        assertNotNull(overviewFallback.deviceFilter.unfilteredFields);
        assertTrue(overviewFallback.deviceFilter.unfilteredFields.contains("sinceBoot:firewall.total.queries"));
    }

    @Test
    void vpnProfilesTruncationHasDedicatedFlag() throws Exception {
        List<VpnProfile> profiles = new ArrayList<>();
        for (int i = 1; i <= 51; i++) {
            profiles.add(new OpenVpnProfile(i, "VPN " + i));
        }
        when(openVpnService.getVpnProfiles()).thenReturn(profiles);
        VpnTorResponse response = service.getVpnTor(Map.of("preset", "1h"));
        assertEquals(50, response.vpnProfiles.size());
        assertTrue(response.vpnProfilesTruncated);
        assertFalse(response.routedDevicesTruncated);
    }

    @Test
    void dnsEmptyCurrentWindowComparisonIsInsufficientData() throws Exception {
        when(dnsStatisticsService.getResolverStatistics(eq("unbound"), any(Instant.class), anyLong(), eq(ChronoUnit.SECONDS)))
                .thenReturn(List.of());
        DnsResponse response = service.getDns(Map.of("preset", "1h"));
        DnsResponse.ResolverEntry resolver = response.resolvers.get(0);
        assertEquals("missing", resolver.status);
        assertEquals("no_data", resolver.reason);
        assertEquals("insufficientData", resolver.aggregateComparison.status);
        assertEquals("no_data", resolver.aggregateComparison.reason);
        assertEquals(NOW.minus(Duration.ofHours(2)).toString(), resolver.aggregateComparison.compareFrom);
        assertEquals(NOW.minus(Duration.ofHours(1)).toString(), resolver.aggregateComparison.compareTo);

        service.getResponseCache().clear();
        DnsResponse noCompare = service.getDns(Map.of("preset", "1h", "compare", "none"));
        DnsResponse.ResolverEntry noCompareResolver = noCompare.resolvers.get(0);
        assertEquals("unavailable", noCompareResolver.aggregateComparison.status);
        assertEquals("no_comparison", noCompareResolver.aggregateComparison.reason);
    }

    @Test
    void firewallSeriesPointsStayWithinRequestedWindowAndClipOverflowingBins() throws Exception {
        when(filterStatisticsService.getStatistics(any(), any(), anyInt(), any(), any())).thenAnswer(inv -> {
            Instant from = inv.getArgument(0);
            Instant to = inv.getArgument(1);
            if (!(from instanceof Instant) || !(to instanceof Instant)) {
                return null;
            }
            FilterStats.Bin summary = new FilterStats.Bin(from, to);
            summary.setQueries(25);
            summary.setBlockedQueries(5);
            FilterStats.Bin first = new FilterStats.Bin(from, from.plus(Duration.ofMinutes(10)));
            first.setQueries(10);
            first.setBlockedQueries(2);
            FilterStats.Bin second = new FilterStats.Bin(from.plus(Duration.ofMinutes(10)), to.plus(Duration.ofMinutes(5)));
            second.setQueries(15);
            second.setBlockedQueries(3);
            return new FilterStats(from, to, summary, List.of(first, second));
        });

        FirewallResponse response = service.getFirewall(Map.of("preset", "1h"));
        StatisticsEnvelope.Series series = response.series.get(0);
        assertEquals(2, series.points.size());
        for (Map<String, Object> point : series.points) {
            Instant from = Instant.parse((String) point.get("from"));
            Instant to = Instant.parse((String) point.get("to"));
            assertFalse(from.isBefore(response.context.getFrom()), "point starts before window: " + from);
            assertFalse(to.isAfter(response.context.getTo()), "point extends past window: " + to);
            assertTrue(from.isBefore(to));
        }
        assertEquals(response.context.getTo().toString(), series.points.get(1).get("to"));

        // Unaligned custom window: first bin is clipped to requested from, last to stats end.
        service.getResponseCache().clear();
        Instant customFrom = NOW.minusSeconds(1803); // 09:29:57
        Instant customTo = NOW.minusSeconds(303);   // 09:54:57
        FirewallResponse custom = service.getFirewall(Map.of(
                "from", customFrom.toString(), "to", customTo.toString(), "compare", "none"));
        StatisticsEnvelope.Series customSeries = custom.series.get(0);
        assertFalse(customSeries.points.isEmpty());
        for (Map<String, Object> point : customSeries.points) {
            Instant from = Instant.parse((String) point.get("from"));
            Instant to = Instant.parse((String) point.get("to"));
            assertFalse(from.isBefore(customFrom), "point starts before custom window: " + from);
            assertFalse(to.isAfter(customTo), "point extends past custom window: " + to);
            assertTrue(from.isBefore(to));
        }
    }

    // ------------------------------------------------------------------
    // Round 2 review regressions (R2-1 retention, R2-2 overview comparison)
    // ------------------------------------------------------------------

    @Test
    void firewallSinceBootTotalsDoNotHideRetentionLimitWhenLastResetIsOld() throws Exception {
        Device device1 = devices.get("device-1");
        Instant lastReset = NOW.minus(Duration.ofDays(30));
        when(filterStatisticsService.getTotalStatistics(any())).thenReturn(
                filterStats(lastReset, NOW, 1000, 500));
        // The regular per-IP counter store only retains the configured 7-day window and
        // returns a truncated subset (100/50) even though the global total is 1000/500.
        when(filterStatisticsService.getStatistics(any(), any(), anyInt(), any(), eq(device1.getIpAddresses())))
                .thenAnswer(inv -> {
                    Instant from = inv.getArgument(0);
                    Instant to = inv.getArgument(1);
                    if (!(from instanceof Instant) || !(to instanceof Instant)) {
                        return null;
                    }
                    return filterStats(from, to, 100, 50);
                });

        FirewallResponse response = service.getFirewall(Map.of("preset", "1h", "deviceId", "device-1"));
        StatisticsEnvelope.SinceBootItem queries = response.sinceBoot.stream()
                .filter(i -> "firewall.total.queries".equals(i.id)).findFirst().orElseThrow();
        StatisticsEnvelope.SinceBootItem blocked = response.sinceBoot.stream()
                .filter(i -> "firewall.total.blocked".equals(i.id)).findFirst().orElseThrow();
        assertEquals(1000L, queries.value, "must not present the retained 100-day subset as measured");
        assertEquals(500L, blocked.value);
        assertEquals("partial", queries.status);
        assertEquals("device_filter_partial", queries.reason);
        assertEquals(lastReset.toString(), queries.reference);
        assertEquals("lastReset", queries.referenceKind);
        assertEquals("partial", blocked.status);
        assertEquals("device_filter_partial", blocked.reason);
        assertTrue(response.deviceFilter.supported);
        assertTrue(response.deviceFilter.applied);
        assertTrue(response.deviceFilter.partial);
        assertEquals("partial", response.deviceFilter.precision);
        assertEquals("device_filter_partial", response.deviceFilter.reason);
        assertNotNull(response.deviceFilter.unfilteredFields);
        assertTrue(response.deviceFilter.unfilteredFields.contains("sinceBoot:firewall.total.queries"));
        assertTrue(response.deviceFilter.unfilteredFields.contains("sinceBoot:firewall.total.blocked"));
        assertTrue(response.sources.stream().anyMatch(s -> "filter.total".equals(s.getId())
                && "partial".equals(s.getStatus()) && "device_filter_partial".equals(s.getReason())));

        service.getResponseCache().clear();
        OverviewResponse overview = service.getOverview(Map.of("preset", "1h", "deviceId", "device-1"));
        StatisticsEnvelope.SinceBootItem overviewQueries = overview.sinceBoot.stream()
                .filter(i -> "firewall.total.queries".equals(i.id)).findFirst().orElseThrow();
        assertEquals(1000L, overviewQueries.value);
        assertEquals("partial", overviewQueries.status);
        assertEquals("device_filter_partial", overviewQueries.reason);
        assertTrue(overview.deviceFilter.partial);
        assertNotNull(overview.deviceFilter.unfilteredFields);
        assertTrue(overview.deviceFilter.unfilteredFields.contains("sinceBoot:firewall.total.queries"));
        assertTrue(overview.sources.stream().anyMatch(s -> "filter.total".equals(s.getId())
                && "partial".equals(s.getStatus()) && "device_filter_partial".equals(s.getReason())));
    }

    @Test
    void firewallSinceBootRetentionBoundaryIsMeasuredOnlyWhenLastResetIsRetained() throws Exception {
        Device device1 = devices.get("device-1");
        Instant cutoff = LocalDate.now(clock).atStartOfDay(ZoneId.systemDefault()).minusDays(7).toInstant();
        Instant windowFromFloor = NOW.minus(Duration.ofHours(1)).truncatedTo(ChronoUnit.MINUTES);

        // Boundary: lastReset == retention cutoff is still fully retained -> measured filtered.
        when(filterStatisticsService.getTotalStatistics(any())).thenReturn(
                filterStats(cutoff, NOW, 1000, 500));
        when(filterStatisticsService.getStatistics(any(), any(), anyInt(), any(), eq(device1.getIpAddresses())))
                .thenAnswer(inv -> {
                    Instant from = inv.getArgument(0);
                    Instant to = inv.getArgument(1);
                    if (!(from instanceof Instant) || !(to instanceof Instant)) {
                        return null;
                    }
                    return from.equals(windowFromFloor) ? filterStats(from, to, 12, 4)
                            : filterStats(from, to, 700, 200);
                });

        FirewallResponse boundary = service.getFirewall(Map.of("preset", "1h", "deviceId", "device-1"));
        StatisticsEnvelope.SinceBootItem boundaryQueries = boundary.sinceBoot.stream()
                .filter(i -> "firewall.total.queries".equals(i.id)).findFirst().orElseThrow();
        assertEquals(700L, boundaryQueries.value);
        assertEquals("measured", boundaryQueries.status);
        assertEquals("lastReset", boundaryQueries.referenceKind);
        assertFalse(boundary.deviceFilter.partial);
        assertNull(boundary.deviceFilter.unfilteredFields);

        // One second before the cutoff: the retained scan would undercount -> global fallback marked partial.
        service.getResponseCache().clear();
        when(filterStatisticsService.getTotalStatistics(any())).thenReturn(
                filterStats(cutoff.minusSeconds(1), NOW, 1000, 500));
        FirewallResponse beforeCutoff = service.getFirewall(Map.of("preset", "1h", "deviceId", "device-1"));
        StatisticsEnvelope.SinceBootItem beforeQueries = beforeCutoff.sinceBoot.stream()
                .filter(i -> "firewall.total.queries".equals(i.id)).findFirst().orElseThrow();
        assertEquals(1000L, beforeQueries.value);
        assertEquals("partial", beforeQueries.status);
        assertEquals("device_filter_partial", beforeQueries.reason);
        assertTrue(beforeCutoff.deviceFilter.partial);
        assertEquals("partial", beforeCutoff.deviceFilter.precision);
        assertTrue(beforeCutoff.deviceFilter.unfilteredFields.contains("sinceBoot:firewall.total.queries"));
    }

    @Test
    void overviewDnsKpiComparisonPropagatesCompareSourceFailureAndGuard() throws Exception {
        Instant from = NOW.minus(Duration.ofHours(1));
        Instant compareFrom = NOW.minus(Duration.ofHours(2));
        when(dnsStatisticsService.getResolverStatistics(eq("unbound"), any(Instant.class), anyLong(), eq(ChronoUnit.SECONDS)))
                .thenAnswer(inv -> {
                    Instant start = inv.getArgument(1);
                    if (!(start instanceof Instant)) {
                        return List.of();
                    }
                    if (from.equals(start)) {
                        return List.of(bucket(from, from.plusSeconds(15),
                                ns("9.9.9.9", 3, 0, 0, 0, 20, 25, 10, 40,
                                        DnsRating.GOOD, DnsReliabilityRating.HIGH, DnsResponseTimeRating.FAST)));
                    }
                    if (compareFrom.equals(start)) {
                        throw new RuntimeException("compare source unavailable");
                    }
                    return List.of();
                });
        when(dnsStatisticsService.getResolverStatistics(eq("unbound"), eq(from)))
                .thenReturn(new ResolverStats(from, NOW, List.of(
                        ns("9.9.9.9", 3, 0, 0, 0, 20, 25, 10, 40,
                                DnsRating.GOOD, DnsReliabilityRating.HIGH, DnsResponseTimeRating.FAST))));

        DnsResponse dns = service.getDns(Map.of("preset", "1h"));
        OverviewResponse overview = service.getOverview(Map.of("preset", "1h"));
        DnsResponse.ResolverEntry resolver = dns.resolvers.get(0);
        assertEquals("unavailable", resolver.aggregateComparison.status);
        assertEquals("source_unavailable", resolver.aggregateComparison.reason);
        OverviewResponse.KpiCard queriesKpi = overview.kpis.stream()
                .filter(k -> "dns.queries".equals(k.id)).findFirst().orElseThrow();
        OverviewResponse.KpiCard timeoutsKpi = overview.kpis.stream()
                .filter(k -> "dns.timeouts".equals(k.id)).findFirst().orElseThrow();
        assertEquals("measured", queriesKpi.status);
        assertEquals("unavailable", queriesKpi.comparison.status);
        assertEquals("source_unavailable", queriesKpi.comparison.reason);
        assertEquals("unavailable", timeoutsKpi.comparison.status);
        assertEquals("source_unavailable", timeoutsKpi.comparison.reason);
        assertEquals(resolver.aggregateComparison.status, queriesKpi.comparison.status);
        assertEquals(resolver.aggregateComparison.reason, queriesKpi.comparison.reason);

        // Comparison bucket guard (sameTimeLastWeek on a 15m window): both report unavailable/no_time_resolution.
        service.getResponseCache().clear();
        DnsResponse guardedDns = service.getDns(Map.of("preset", "15m", "compare", "sameTimeLastWeek"));
        OverviewResponse guardedOverview = service.getOverview(Map.of("preset", "15m", "compare", "sameTimeLastWeek"));
        DnsResponse.ResolverEntry guardedResolver = guardedDns.resolvers.get(0);
        OverviewResponse.KpiCard guardedKpi = guardedOverview.kpis.stream()
                .filter(k -> "dns.queries".equals(k.id)).findFirst().orElseThrow();
        assertEquals("unavailable", guardedResolver.aggregateComparison.status);
        assertEquals("no_time_resolution", guardedResolver.aggregateComparison.reason);
        assertEquals(guardedResolver.aggregateComparison.status, guardedKpi.comparison.status);
        assertEquals(guardedResolver.aggregateComparison.reason, guardedKpi.comparison.reason);
    }

    // ------------------------------------------------------------------
    // Round 3 review regressions (R3-1 raw retention, R3-2 null reset reference)
    // ------------------------------------------------------------------

    @Test
    void firewallSinceBootRetentionMatchesRawConfigForZeroNegativeOneDefault() throws Exception {
        Device device1 = devices.get("device-1");
        Instant cutoffZero = LocalDate.now(clock).atStartOfDay(ZoneId.systemDefault()).toInstant();
        long windowQueries = 12;
        long windowBlocked = 4;

        // retention 0: reset one hour before the actual (start-of-day) pruning cutoff must fall back.
        Instant resetBeforeZeroCutoff = cutoffZero.minusSeconds(3600);
        when(filterStatisticsService.getTotalStatistics(any())).thenReturn(
                filterStats(resetBeforeZeroCutoff, NOW, 1000, 500));
        when(filterStatisticsService.getStatistics(any(), any(), anyInt(), any(), eq(device1.getIpAddresses())))
                .thenAnswer(inv -> filterStatsOrNull(inv.getArgument(0), inv.getArgument(1),
                        resetBeforeZeroCutoff.truncatedTo(ChronoUnit.MINUTES), 700, 200, windowQueries, windowBlocked));
        FirewallResponse zeroFallback = newStatisticsHubService(0)
                .getFirewall(Map.of("preset", "1h", "deviceId", "device-1"));
        StatisticsEnvelope.SinceBootItem zeroQ = zeroFallback.sinceBoot.stream()
                .filter(i -> "firewall.total.queries".equals(i.id)).findFirst().orElseThrow();
        assertEquals(1000L, zeroQ.value);
        assertEquals("partial", zeroQ.status);
        assertEquals("device_filter_partial", zeroQ.reason);
        assertTrue(zeroFallback.deviceFilter.partial);
        assertNotNull(zeroFallback.deviceFilter.unfilteredFields);
        assertTrue(zeroFallback.deviceFilter.unfilteredFields.contains("sinceBoot:firewall.total.queries"));

        // retention 0: reset exactly at the actual cutoff is complete -> measured filtered.
        when(filterStatisticsService.getTotalStatistics(any())).thenReturn(
                filterStats(cutoffZero, NOW, 1000, 500));
        when(filterStatisticsService.getStatistics(any(), any(), anyInt(), any(), eq(device1.getIpAddresses())))
                .thenAnswer(inv -> filterStatsOrNull(inv.getArgument(0), inv.getArgument(1),
                        cutoffZero.truncatedTo(ChronoUnit.MINUTES), 700, 200, windowQueries, windowBlocked));
        FirewallResponse zeroBoundary = newStatisticsHubService(0)
                .getFirewall(Map.of("preset", "1h", "deviceId", "device-1"));
        StatisticsEnvelope.SinceBootItem zeroMeasured = zeroBoundary.sinceBoot.stream()
                .filter(i -> "firewall.total.queries".equals(i.id)).findFirst().orElseThrow();
        assertEquals(700L, zeroMeasured.value);
        assertEquals("measured", zeroMeasured.status);
        assertEquals("lastReset", zeroMeasured.referenceKind);
        assertFalse(zeroBoundary.deviceFilter.partial);

        // retention -1: pruning cutoff is in the future (all counters pruned) -> never measured.
        Instant negativeReset = NOW.minusSeconds(3600);
        when(filterStatisticsService.getTotalStatistics(any())).thenReturn(
                filterStats(negativeReset, NOW, 1000, 500));
        when(filterStatisticsService.getStatistics(any(), any(), anyInt(), any(), eq(device1.getIpAddresses())))
                .thenAnswer(inv -> filterStatsOrNull(inv.getArgument(0), inv.getArgument(1),
                        negativeReset.truncatedTo(ChronoUnit.MINUTES), 700, 200, windowQueries, windowBlocked));
        FirewallResponse negative = newStatisticsHubService(-1)
                .getFirewall(Map.of("preset", "1h", "deviceId", "device-1"));
        StatisticsEnvelope.SinceBootItem negativeQ = negative.sinceBoot.stream()
                .filter(i -> "firewall.total.queries".equals(i.id)).findFirst().orElseThrow();
        assertEquals(1000L, negativeQ.value);
        assertEquals("partial", negativeQ.status);
        assertEquals("device_filter_partial", negativeQ.reason);
        assertTrue(negative.deviceFilter.partial);
        assertTrue(negative.deviceFilter.unfilteredFields.contains("sinceBoot:firewall.total.queries"));

        // retention 1: boundary inclusive measured, one second before cutoff fallback.
        Instant cutoffOne = cutoffZero.minus(Duration.ofDays(1));
        when(filterStatisticsService.getTotalStatistics(any())).thenReturn(
                filterStats(cutoffOne, NOW, 1000, 500));
        when(filterStatisticsService.getStatistics(any(), any(), anyInt(), any(), eq(device1.getIpAddresses())))
                .thenAnswer(inv -> filterStatsOrNull(inv.getArgument(0), inv.getArgument(1),
                        cutoffOne.truncatedTo(ChronoUnit.MINUTES), 700, 200, windowQueries, windowBlocked));
        FirewallResponse oneBoundary = newStatisticsHubService(1)
                .getFirewall(Map.of("preset", "1h", "deviceId", "device-1"));
        StatisticsEnvelope.SinceBootItem oneMeasured = oneBoundary.sinceBoot.stream()
                .filter(i -> "firewall.total.queries".equals(i.id)).findFirst().orElseThrow();
        assertEquals(700L, oneMeasured.value);
        assertEquals("measured", oneMeasured.status);
        assertFalse(oneBoundary.deviceFilter.partial);

        Instant resetBeforeOne = cutoffOne.minusSeconds(1);
        when(filterStatisticsService.getTotalStatistics(any())).thenReturn(
                filterStats(resetBeforeOne, NOW, 1000, 500));
        when(filterStatisticsService.getStatistics(any(), any(), anyInt(), any(), eq(device1.getIpAddresses())))
                .thenAnswer(inv -> filterStatsOrNull(inv.getArgument(0), inv.getArgument(1),
                        resetBeforeOne.truncatedTo(ChronoUnit.MINUTES), 700, 200, windowQueries, windowBlocked));
        FirewallResponse oneFallback = newStatisticsHubService(1)
                .getFirewall(Map.of("preset", "1h", "deviceId", "device-1"));
        StatisticsEnvelope.SinceBootItem oneFallbackQ = oneFallback.sinceBoot.stream()
                .filter(i -> "firewall.total.queries".equals(i.id)).findFirst().orElseThrow();
        assertEquals(1000L, oneFallbackQ.value);
        assertEquals("partial", oneFallbackQ.status);
        assertTrue(oneFallback.deviceFilter.partial);

        // default (7 days): boundary measured, one second before fallback.
        Instant cutoffDefault = cutoffZero.minus(Duration.ofDays(7));
        when(filterStatisticsService.getTotalStatistics(any())).thenReturn(
                filterStats(cutoffDefault, NOW, 1000, 500));
        when(filterStatisticsService.getStatistics(any(), any(), anyInt(), any(), eq(device1.getIpAddresses())))
                .thenAnswer(inv -> filterStatsOrNull(inv.getArgument(0), inv.getArgument(1),
                        cutoffDefault.truncatedTo(ChronoUnit.MINUTES), 700, 200, windowQueries, windowBlocked));
        FirewallResponse defaultBoundary = newStatisticsHubService(DEFAULT_FILTER_STATS_RETENTION_DAYS)
                .getFirewall(Map.of("preset", "1h", "deviceId", "device-1"));
        StatisticsEnvelope.SinceBootItem defaultMeasured = defaultBoundary.sinceBoot.stream()
                .filter(i -> "firewall.total.queries".equals(i.id)).findFirst().orElseThrow();
        assertEquals(700L, defaultMeasured.value);
        assertEquals("measured", defaultMeasured.status);
        assertFalse(defaultBoundary.deviceFilter.partial);

        Instant resetBeforeDefault = cutoffDefault.minusSeconds(1);
        when(filterStatisticsService.getTotalStatistics(any())).thenReturn(
                filterStats(resetBeforeDefault, NOW, 1000, 500));
        when(filterStatisticsService.getStatistics(any(), any(), anyInt(), any(), eq(device1.getIpAddresses())))
                .thenAnswer(inv -> filterStatsOrNull(inv.getArgument(0), inv.getArgument(1),
                        resetBeforeDefault.truncatedTo(ChronoUnit.MINUTES), 700, 200, windowQueries, windowBlocked));
        FirewallResponse defaultFallback = newStatisticsHubService(DEFAULT_FILTER_STATS_RETENTION_DAYS)
                .getFirewall(Map.of("preset", "1h", "deviceId", "device-1"));
        StatisticsEnvelope.SinceBootItem defaultFallbackQ = defaultFallback.sinceBoot.stream()
                .filter(i -> "firewall.total.queries".equals(i.id)).findFirst().orElseThrow();
        assertEquals(1000L, defaultFallbackQ.value);
        assertEquals("partial", defaultFallbackQ.status);
        assertTrue(defaultFallback.deviceFilter.partial);
    }

    @Test
    void firewallSinceBootNullLastResetUsesBootReference() throws Exception {
        Device device1 = devices.get("device-1");
        when(filterStatisticsService.getTotalStatistics(any())).thenReturn(
                filterStats(null, NOW, 1000, 500));
        when(filterStatisticsService.getStatistics(any(), any(), anyInt(), any(), eq(device1.getIpAddresses())))
                .thenAnswer(inv -> filterStatsOrNull(inv.getArgument(0), inv.getArgument(1),
                        null, 700, 200, 100, 50));

        FirewallResponse filtered = service.getFirewall(Map.of("preset", "1h", "deviceId", "device-1"));
        StatisticsEnvelope.SinceBootItem queries = filtered.sinceBoot.stream()
                .filter(i -> "firewall.total.queries".equals(i.id)).findFirst().orElseThrow();
        StatisticsEnvelope.SinceBootItem blocked = filtered.sinceBoot.stream()
                .filter(i -> "firewall.total.blocked".equals(i.id)).findFirst().orElseThrow();
        String bootReference = NOW.minus(Duration.ofDays(3)).toString();
        assertEquals(1000L, queries.value);
        assertEquals("partial", queries.status);
        assertEquals("device_filter_partial", queries.reason);
        assertEquals(bootReference, queries.reference);
        assertEquals("boot", queries.referenceKind);
        assertEquals(500L, blocked.value);
        assertEquals(bootReference, blocked.reference);
        assertEquals("boot", blocked.referenceKind);
        assertTrue(filtered.deviceFilter.partial);
        assertTrue(filtered.deviceFilter.unfilteredFields.contains("sinceBoot:firewall.total.queries"));

        service.getResponseCache().clear();
        OverviewResponse overview = service.getOverview(Map.of("preset", "1h", "deviceId", "device-1"));
        StatisticsEnvelope.SinceBootItem overviewQueries = overview.sinceBoot.stream()
                .filter(i -> "firewall.total.queries".equals(i.id)).findFirst().orElseThrow();
        assertNotNull(overviewQueries.reference);
        assertEquals(bootReference, overviewQueries.reference);
        assertEquals("boot", overviewQueries.referenceKind);
        assertEquals("partial", overviewQueries.status);

        // Without a device filter the global totals also keep a non-null boot reference.
        service.getResponseCache().clear();
        FirewallResponse global = service.getFirewall(Map.of("preset", "1h"));
        StatisticsEnvelope.SinceBootItem globalQueries = global.sinceBoot.stream()
                .filter(i -> "firewall.total.queries".equals(i.id)).findFirst().orElseThrow();
        assertEquals(1000L, globalQueries.value);
        assertNotNull(globalQueries.reference);
        assertEquals(bootReference, globalQueries.reference);
        assertEquals("boot", globalQueries.referenceKind);
    }

    private static FilterStats filterStatsOrNull(Object fromValue, Object toValue, Instant specialFrom,
                                                 long specialQueries, long specialBlocked,
                                                 long windowQueries, long windowBlocked) {
        if (!(fromValue instanceof Instant) || !(toValue instanceof Instant)) {
            return null;
        }
        Instant from = (Instant) fromValue;
        Instant to = (Instant) toValue;
        if (specialFrom != null && from.equals(specialFrom)) {
            return filterStats(from, to, (int) specialQueries, (int) specialBlocked);
        }
        return filterStats(from, to, (int) windowQueries, (int) windowBlocked);
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        private void advanceSeconds(long seconds) {
            instant = instant.plusSeconds(seconds);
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
