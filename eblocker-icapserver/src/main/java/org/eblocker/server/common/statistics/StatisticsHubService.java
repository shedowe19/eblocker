package org.eblocker.server.common.statistics;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import org.eblocker.server.common.analysis.AnalysisContext;
import org.eblocker.server.common.analysis.AnalysisContextRequest;
import org.eblocker.server.common.analysis.AnalysisSource;
import org.eblocker.server.common.analysis.AnalysisWindow;
import org.eblocker.server.common.data.Device;
import org.eblocker.server.common.data.FilterStats;
import org.eblocker.server.common.data.IpAddress;
import org.eblocker.server.common.data.UpdatingStatus;
import org.eblocker.server.common.data.dns.DnsCacheBin;
import org.eblocker.server.common.data.dns.DnsCacheBins;
import org.eblocker.server.common.data.dns.DnsCacheInfo;
import org.eblocker.server.common.data.dns.DnsRating;
import org.eblocker.server.common.data.dns.DnsReliabilityRating;
import org.eblocker.server.common.data.dns.DnsResolvers;
import org.eblocker.server.common.data.dns.DnsResponseTimeRating;
import org.eblocker.server.common.data.dns.LocalDnsZoneStats;
import org.eblocker.server.common.data.dns.NameServerStats;
import org.eblocker.server.common.data.dns.ResolverStats;
import org.eblocker.server.common.data.events.Event;
import org.eblocker.server.common.data.openvpn.VpnProfile;
import org.eblocker.server.common.data.openvpn.VpnStatus;
import org.eblocker.server.common.developer.DeveloperPrivilegedService;
import org.eblocker.server.common.developer.DeveloperServiceStatus;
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
import org.eblocker.server.common.util.UrlUtils;
import org.eblocker.server.http.service.AppModuleService;
import org.eblocker.server.http.service.AutoTrustAppService;
import org.eblocker.server.http.service.DeviceService;
import org.eblocker.server.http.service.DnsService;
import org.eblocker.server.http.service.DnsStatisticsService;
import org.eblocker.server.http.service.EventService;
import org.eblocker.server.http.service.OpenVpnServerService;
import org.eblocker.server.http.ssl.AppWhitelistModule;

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
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;

import static org.eblocker.server.common.statistics.StatisticsEnvelope.SOURCE_MEASURED;
import static org.eblocker.server.common.statistics.StatisticsEnvelope.SOURCE_MISSING;
import static org.eblocker.server.common.statistics.StatisticsEnvelope.SOURCE_PARTIAL;

/**
 * Read-only aggregation service for the developer statistics hub subtabs.
 * Uses existing services only; missing data, missing time resolution and
 * non-window-scoped counters are marked explicitly instead of fabricated.
 */
@Singleton
public class StatisticsHubService {

    public static final String REASON_NO_DATA = "no_data";
    public static final String REASON_SOURCE_UNAVAILABLE = "source_unavailable";
    public static final String REASON_NO_TIME_RESOLUTION = "no_time_resolution";
    public static final String REASON_NOT_INSTRUMENTED = "not_instrumented";
    public static final String REASON_UNSUPPORTED_DEVICE_FILTER = "unsupported_device_filter";
    public static final String REASON_DEVICE_FILTER_PARTIAL = "device_filter_partial";
    public static final String REASON_WINDOW_TOO_SHORT = "window_too_short";
    public static final String REASON_NOT_WINDOW_SCOPED = "not_window_scoped";
    public static final String REASON_MISSING_TIMESTAMPS = "missing_timestamps";
    public static final String REASON_OCCURRENCES_TRUNCATED = "occurrences_truncated";
    public static final String REASON_NO_COMPARISON = "no_comparison";
    public static final String REASON_SNAPSHOT_ONLY = "snapshot_only";
    public static final String REASON_NO_TIME_SERIES = "no_time_series";
    public static final String REASON_NO_DENOMINATOR = "no_denominator";
    public static final String REASON_NOT_SUPPORTED_BY_SOURCE = "not_supported_by_source";
    public static final String REASON_PARTIAL_SOURCES = "partial_sources";
    public static final String REASON_BIN_RESOLUTION = "bin_resolution";
    public static final String REASON_NO_TIME_DIMENSION = "no_time_dimension";
    public static final String REASON_NO_TIME_BINS = "no_time_bins";
    public static final String REASON_BOUNDARY_PARTIAL = "boundary_partial";
    public static final String REASON_COVERAGE_PARTIAL = "coverage_partial";
    public static final String REASON_RETENTION_TRUNCATED = "retention_truncated";

    static final long CACHE_BIN_RETENTION_SECONDS = 24L * 3600L;
    static final long CACHE_BIN_FLUSH_INTERVAL_SECONDS = 5L;
    static final long CACHE_BIN_FLUSH_TOLERANCE_SECONDS = 10L;
    static final int MAX_CACHE_BINS_ACCEPTED = 3000;

    static final long CACHE_TTL_SECONDS = 10L;
    static final int MAX_CACHE_ENTRIES = 64;
    static final int MAX_POINTS = 240;
    static final int MAX_SOURCE_BUCKETS = 8000;
    static final int MAX_RESOLVERS = 4;
    static final int MAX_NAMESERVERS = 4;
    static final int MAX_DEVICES = 500;
    static final int MAX_TOP_DOMAINS = 50;
    static final int MAX_FAILURES = 100;
    static final int MAX_APPS = 20;
    static final int MAX_LOCAL_ZONES = 50;
    static final int MAX_VPN_PROFILES = 50;
    static final int MAX_SERVICES = 50;
    static final int MAX_EVENTS = 20;
    static final int MAX_INTERFACES = 32;
    static final int MAX_ROUTES = 64;
    static final int MAX_PACKAGES = 50;
    static final int MAX_ADDRESSES_PER_INTERFACE = 16;
    static final int MAX_EXIT_COUNTRIES = 64;
    static final int DEFAULT_FILTER_STATS_RETENTION_DAYS = 7;

    private final Clock clock;
    private final AnalysisWindow analysisWindow;
    private final DeviceService deviceService;
    private final DomainRequestRecorder domainRequestRecorder;
    private final FilterStatisticsService filterStatisticsService;
    private final DnsStatisticsService dnsStatisticsService;
    private final DnsService dnsService;
    private final SquidWarningService squidWarningService;
    private final AppModuleService appModuleService;
    private final TorController torController;
    private final OpenVpnService openVpnService;
    private final OpenVpnServerService openVpnServerService;
    private final DeveloperPrivilegedService developerPrivilegedService;
    private final SystemUpdater systemUpdater;
    private final EventService eventService;
    private final Supplier<DeveloperSystemInfo> systemInfoSupplier;
    private final StatisticsCache responseCache;
    private final int filterStatsRetentionDays;

    @Inject
    public StatisticsHubService(Clock clock,
                                AnalysisWindow analysisWindow,
                                DeviceService deviceService,
                                DomainRequestRecorder domainRequestRecorder,
                                FilterStatisticsService filterStatisticsService,
                                DnsStatisticsService dnsStatisticsService,
                                DnsService dnsService,
                                SquidWarningService squidWarningService,
                                AppModuleService appModuleService,
                                TorController torController,
                                OpenVpnService openVpnService,
                                OpenVpnServerService openVpnServerService,
                                DeveloperPrivilegedService developerPrivilegedService,
                                SystemUpdater systemUpdater,
                                EventService eventService,
                                @Named("filter.stats.days") int filterStatsRetentionDays) {
        this(clock, analysisWindow, deviceService, domainRequestRecorder, filterStatisticsService,
                dnsStatisticsService, dnsService, squidWarningService, appModuleService, torController,
                openVpnService, openVpnServerService, developerPrivilegedService, systemUpdater,
                eventService, DeveloperSystemInfo::collect,
                new StatisticsCache(clock, Duration.ofSeconds(CACHE_TTL_SECONDS), MAX_CACHE_ENTRIES),
                filterStatsRetentionDays);
    }

    public StatisticsHubService(Clock clock,
                                AnalysisWindow analysisWindow,
                                DeviceService deviceService,
                                DomainRequestRecorder domainRequestRecorder,
                                FilterStatisticsService filterStatisticsService,
                                DnsStatisticsService dnsStatisticsService,
                                DnsService dnsService,
                                SquidWarningService squidWarningService,
                                AppModuleService appModuleService,
                                TorController torController,
                                OpenVpnService openVpnService,
                                OpenVpnServerService openVpnServerService,
                                DeveloperPrivilegedService developerPrivilegedService,
                                SystemUpdater systemUpdater,
                                EventService eventService,
                                Supplier<DeveloperSystemInfo> systemInfoSupplier,
                                StatisticsCache responseCache) {
        this(clock, analysisWindow, deviceService, domainRequestRecorder, filterStatisticsService,
                dnsStatisticsService, dnsService, squidWarningService, appModuleService, torController,
                openVpnService, openVpnServerService, developerPrivilegedService, systemUpdater,
                eventService, systemInfoSupplier, responseCache, DEFAULT_FILTER_STATS_RETENTION_DAYS);
    }

    public StatisticsHubService(Clock clock,
                                AnalysisWindow analysisWindow,
                                DeviceService deviceService,
                                DomainRequestRecorder domainRequestRecorder,
                                FilterStatisticsService filterStatisticsService,
                                DnsStatisticsService dnsStatisticsService,
                                DnsService dnsService,
                                SquidWarningService squidWarningService,
                                AppModuleService appModuleService,
                                TorController torController,
                                OpenVpnService openVpnService,
                                OpenVpnServerService openVpnServerService,
                                DeveloperPrivilegedService developerPrivilegedService,
                                SystemUpdater systemUpdater,
                                EventService eventService,
                                Supplier<DeveloperSystemInfo> systemInfoSupplier,
                                StatisticsCache responseCache,
                                int filterStatsRetentionDays) {
        this.clock = clock != null ? clock : Clock.systemUTC();
        this.analysisWindow = analysisWindow;
        this.deviceService = deviceService;
        this.domainRequestRecorder = domainRequestRecorder;
        this.filterStatisticsService = filterStatisticsService;
        this.dnsStatisticsService = dnsStatisticsService;
        this.dnsService = dnsService;
        this.squidWarningService = squidWarningService;
        this.appModuleService = appModuleService;
        this.torController = torController;
        this.openVpnService = openVpnService;
        this.openVpnServerService = openVpnServerService;
        this.developerPrivilegedService = developerPrivilegedService;
        this.systemUpdater = systemUpdater;
        this.eventService = eventService;
        this.systemInfoSupplier = systemInfoSupplier != null ? systemInfoSupplier : DeveloperSystemInfo::collect;
        this.responseCache = responseCache != null
                ? responseCache
                : new StatisticsCache(this.clock, Duration.ofSeconds(CACHE_TTL_SECONDS), MAX_CACHE_ENTRIES);
        this.filterStatsRetentionDays = filterStatsRetentionDays;
    }

    public StatisticsCache getResponseCache() {
        return responseCache;
    }

    // ------------------------------------------------------------------
    // Endpoints
    // ------------------------------------------------------------------

    public OverviewResponse getOverview(Map<String, String> query) {
        Map<String, String> safeQuery = query == null ? Collections.emptyMap() : query;
        return cached("overview", safeQuery, () -> buildOverview(safeQuery));
    }

    public DevicesResponse getDevices(Map<String, String> query) {
        Map<String, String> safeQuery = query == null ? Collections.emptyMap() : query;
        return cached("devices", safeQuery, () -> buildDevices(safeQuery));
    }

    public DnsResponse getDns(Map<String, String> query) {
        Map<String, String> safeQuery = query == null ? Collections.emptyMap() : query;
        return cached("dns", safeQuery, () -> buildDns(safeQuery));
    }

    public FirewallResponse getFirewall(Map<String, String> query) {
        Map<String, String> safeQuery = query == null ? Collections.emptyMap() : query;
        return cached("firewall", safeQuery, () -> buildFirewall(safeQuery));
    }

    public HttpsResponse getHttps(Map<String, String> query) {
        Map<String, String> safeQuery = query == null ? Collections.emptyMap() : query;
        return cached("https", safeQuery, () -> buildHttps(safeQuery));
    }

    public VpnTorResponse getVpnTor(Map<String, String> query) {
        Map<String, String> safeQuery = query == null ? Collections.emptyMap() : query;
        return cached("vpn-tor", safeQuery, () -> buildVpnTor(safeQuery));
    }

    public SystemResponse getSystem(Map<String, String> query) {
        Map<String, String> safeQuery = query == null ? Collections.emptyMap() : query;
        return cached("system", safeQuery, () -> buildSystem(safeQuery));
    }

    @SuppressWarnings("unchecked")
    private <T extends StatisticsEnvelope> T cached(String endpoint, Map<String, String> query, Supplier<T> loader) {
        String key = StatisticsCache.cacheKey(endpoint, query);
        Object hit = responseCache.get(key);
        if (hit != null) {
            return (T) hit;
        }
        T response = loader.get();
        responseCache.put(key, response);
        return response;
    }

    private AnalysisContext resolveContext(Map<String, String> query) {
        return analysisWindow.resolve(AnalysisContextRequest.fromQuery(query));
    }

    private static void finishEnvelope(StatisticsEnvelope envelope, AnalysisContext context,
                                       List<AnalysisSource> sources, StatisticsEnvelope.DeviceFilterInfo filter) {
        context.setSources(sources);
        envelope.context = context;
        envelope.sources = sources;
        envelope.deviceFilter = filter;
    }

    // ------------------------------------------------------------------
    // Overview
    // ------------------------------------------------------------------

    private OverviewResponse buildOverview(Map<String, String> query) {
        AnalysisContext context = resolveContext(query);
        OverviewResponse response = new OverviewResponse();
        List<AnalysisSource> sources = new ArrayList<>();
        Instant captureStart = context.getCaptureStart();
        Instant now = clock.instant();
        long bucketSeconds = effectiveBucketSeconds(context);

        List<Device> allDevices = allDevices();
        List<Device> selected = selectedDevices(context.getDeviceId());
        boolean deviceFilter = context.getDeviceId() != null;
        List<IpAddress> filterIps = deviceFilter ? ipsOf(selected) : null;

        // DNS resolver aggregate
        List<ResolverResult> resolverResults = new ArrayList<>();
        for (String resolver : configuredResolvers(allDevices)) {
            resolverResults.add(buildResolver(resolver, context, bucketSeconds, now, new ArrayList<>(),
                    new ArrayList<>(), sources));
        }
        long dnsQueries = 0;
        long dnsTimeouts = 0;
        long dnsCompareQueries = 0;
        long dnsCompareTimeouts = 0;
        boolean dnsHasData = false;
        boolean dnsCompareHasData = false;
        String dnsCompareUnavailableReason = null;
        for (ResolverResult result : resolverResults) {
            dnsQueries += result.windowTotal;
            dnsTimeouts += result.windowTimeout;
            dnsCompareQueries += result.compareTotal;
            dnsCompareTimeouts += result.compareTimeout;
            if (result.windowTotal > 0) {
                dnsHasData = true;
            }
            if (result.compareTotal > 0) {
                dnsCompareHasData = true;
            }
            StatisticsEnvelope.Comparison resolverComparison = result.entry != null
                    ? result.entry.aggregateComparison : null;
            if (resolverComparison != null && "unavailable".equals(resolverComparison.status)
                    && resolverComparison.reason != null
                    && !REASON_NO_COMPARISON.equals(resolverComparison.reason)
                    && dnsCompareUnavailableReason == null) {
                dnsCompareUnavailableReason = resolverComparison.reason;
            }
        }
        DnsSourceStatus dnsSourceStatus = aggregateDnsSourceStatus(resolverResults);
        String dnsStatus = dnsSourceStatus.status;
        String dnsSourceReason = dnsSourceStatus.reason;
        int dnsSourceIndex = sources.size();
        sources.add(new AnalysisSource("dns.resolver", dnsStatus, dnsSourceReason, captureStart));
        if (deviceFilter && !SOURCE_MISSING.equals(dnsStatus)) {
            sources.set(dnsSourceIndex, new AnalysisSource("dns.resolver", SOURCE_PARTIAL,
                    REASON_UNSUPPORTED_DEVICE_FILTER, captureStart));
            dnsStatus = SOURCE_PARTIAL;
            dnsSourceReason = REASON_UNSUPPORTED_DEVICE_FILTER;
        }

        // Filter statistics (queries / blocked / allowed)
        FilterWindow filterWindow = fetchFilterWindow(context.getFrom(), context.getTo(), filterIps, !deviceFilter, captureStart);
        FilterWindow compareFilter = context.getCompareFrom() != null
                ? fetchFilterWindow(context.getCompareFrom(), context.getCompareTo(), filterIps, !deviceFilter, captureStart)
                : null;
        String filterStatus = filterWindow.status;
        String filterReason = filterWindow.reason;
        sources.add(new AnalysisSource("filter.statistics", filterStatus, filterReason, captureStart));

        // Domain recorder (partially blocked domains, not window-scoped)
        RecorderAggregate recorder = aggregateRecorder(selected);
        String recorderStatus = recorder.failed ? SOURCE_MISSING
                : (recorder.domains.isEmpty() ? SOURCE_MISSING : SOURCE_PARTIAL);
        String recorderReason = recorder.failed ? REASON_SOURCE_UNAVAILABLE
                : (recorder.domains.isEmpty() ? REASON_NO_DATA : REASON_NO_TIME_RESOLUTION);
        sources.add(new AnalysisSource("domain.recorder", recorderStatus, recorderReason,
                recorder.minStart != null ? recorder.minStart : captureStart));

        // HTTPS failures
        SslAggregate ssl = aggregateSsl(context, deviceFilter, selected, now);
        sources.add(new AnalysisSource("ssl.failures", ssl.sourceStatus, ssl.sourceReason, ssl.captureStart != null ? ssl.captureStart : captureStart));

        // Tor state
        TorSnapshot tor = torSnapshot(allDevices, deviceFilter);
        String torStatus = tor.status;
        String torReason = tor.reason;
        if (deviceFilter && !SOURCE_MISSING.equals(torStatus)) {
            torStatus = SOURCE_PARTIAL;
            torReason = REASON_UNSUPPORTED_DEVICE_FILTER;
        }
        sources.add(new AnalysisSource("tor.status", torStatus, torReason, captureStart));

        // Update / system state
        UpdateSnapshot update = updateSnapshot();
        String updateStatus = update.status;
        String updateReason = update.reason;
        if (deviceFilter && !SOURCE_MISSING.equals(updateStatus)) {
            updateStatus = SOURCE_PARTIAL;
            updateReason = REASON_UNSUPPORTED_DEVICE_FILTER;
        }
        sources.add(new AnalysisSource("system.update", updateStatus, updateReason, captureStart));
        ServiceSnapshot serviceSnapshot = serviceSnapshot();
        String servicesStatus = serviceSnapshot.status;
        String servicesReason = serviceSnapshot.reason;
        if (deviceFilter && !SOURCE_MISSING.equals(servicesStatus)) {
            servicesStatus = SOURCE_PARTIAL;
            servicesReason = REASON_UNSUPPORTED_DEVICE_FILTER;
        }
        sources.add(new AnalysisSource("system.services", servicesStatus, servicesReason, captureStart));

        StatisticsEnvelope.DeviceFilterInfo filterInfo = deviceFilterInfo(context, true, true,
                deviceFilter, deviceFilter ? REASON_DEVICE_FILTER_PARTIAL : null);
        if (deviceFilter) {
            filterInfo.precision = "partial";
        }

        // KPI cards
        response.kpis.add(kpi("dns.queries", "ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.KPI.DNS_QUERIES",
                dnsHasData ? (Object) dnsQueries : null, "count", dnsStatus, dnsSourceReason, captureStart, false,
                overviewDnsComparison(context, dnsCompareUnavailableReason,
                        dnsHasData ? (Object) dnsQueries : null,
                        dnsCompareHasData ? (Object) dnsCompareQueries : null, dnsHasData, dnsCompareHasData),
                new StatisticsEnvelope.LinkHint("statistics:dns", "dns",
                        "ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.LINK.DNS", null)));
        response.kpis.add(kpi("dns.timeouts", "ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.KPI.DNS_TIMEOUTS",
                dnsHasData ? (Object) dnsTimeouts : null, "count", dnsStatus, dnsSourceReason, captureStart, false,
                overviewDnsComparison(context, dnsCompareUnavailableReason,
                        dnsHasData ? (Object) dnsTimeouts : null,
                        dnsCompareHasData ? (Object) dnsCompareTimeouts : null, dnsHasData, dnsCompareHasData),
                new StatisticsEnvelope.LinkHint("statistics:dns", "dns",
                        "ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.LINK.DNS", null)));

        boolean filterHasData = filterWindow.hasData();
        boolean compareFilterHasData = compareFilter != null && compareFilter.hasData();
        Long blockedValue = (filterWindow.stats != null || SOURCE_PARTIAL.equals(filterStatus)) ? filterWindow.blocked : null;
        Long allowedValue = (filterWindow.stats != null || SOURCE_PARTIAL.equals(filterStatus)) ? filterWindow.allowed : null;
        response.kpis.add(kpi("filter.blocked", "ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.KPI.BLOCKED",
                blockedValue, "count", filterStatus, filterReason, captureStart, false,
                compare(context, blockedValue, compareFilter != null ? compareFilter.blocked : null,
                        filterHasData, compareFilterHasData),
                new StatisticsEnvelope.LinkHint("statistics:firewall", "firewall",
                        "ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.LINK.FIREWALL", null)));
        response.kpis.add(kpi("filter.allowed", "ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.KPI.ALLOWED",
                allowedValue, "count", filterStatus, filterReason, captureStart, false,
                compare(context, allowedValue, compareFilter != null ? compareFilter.allowed : null,
                        filterHasData, compareFilterHasData),
                new StatisticsEnvelope.LinkHint("statistics:firewall", "firewall",
                        "ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.LINK.FIREWALL", null)));

        long partialDomains = recorder.countByStatus("partiallyBlocked");
        StatisticsEnvelope.Comparison partialComparison = new StatisticsEnvelope.Comparison();
        partialComparison.compareFrom = iso(context.getCompareFrom());
        partialComparison.compareTo = iso(context.getCompareTo());
        partialComparison.status = context.getCompareFrom() != null ? "insufficientData" : "unavailable";
        partialComparison.reason = context.getCompareFrom() != null ? REASON_NOT_WINDOW_SCOPED : REASON_NO_COMPARISON;
        response.kpis.add(kpi("firewall.partiallyBlocked",
                "ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.KPI.PARTIALLY_BLOCKED",
                recorder.domains.isEmpty() ? null : (Object) partialDomains, "count", recorderStatus,
                recorderReason, captureStart, true, partialComparison,
                new StatisticsEnvelope.LinkHint("statistics:firewall", "firewall",
                        "ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.LINK.FIREWALL", null)));

        response.kpis.add(kpi("https.errors", "ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.KPI.HTTPS_ERRORS",
                ssl.failed ? null : (Object) ssl.windowErrors, "count", ssl.sourceStatus, ssl.sourceReason,
                captureStart, false,
                compare(context, ssl.failed ? null : (Object) ssl.windowErrors,
                        ssl.compareFailed ? null : (Object) ssl.compareErrors,
                        ssl.windowErrors > 0, ssl.compareErrors > 0),
                new StatisticsEnvelope.LinkHint("statistics:https", "https",
                        "ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.LINK.HTTPS", null)));

        response.kpis.add(kpi("tor.state", "ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.KPI.TOR_STATE",
                tor.state, "state", torStatus, torReason, captureStart, true,
                snapshotComparison(context), new StatisticsEnvelope.LinkHint("statistics:vpn-tor", "vpn-tor",
                        "ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.LINK.VPN_TOR", null)));
        response.kpis.add(kpi("update.state", "ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.KPI.UPDATE_STATE",
                update.state, "state", updateStatus, updateReason, captureStart, true,
                snapshotComparison(context), new StatisticsEnvelope.LinkHint("statistics:system", "system",
                        "ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.LINK.SYSTEM", null)));
        response.kpis.add(kpi("system.state", "ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.KPI.SYSTEM_STATE",
                serviceSnapshot.state, "state", servicesStatus, servicesReason, captureStart, true,
                snapshotComparison(context), new StatisticsEnvelope.LinkHint("statistics:system", "system",
                        "ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.LINK.SYSTEM", null)));

        // Since-boot strip (never mixed into window series/deltas)
        response.sinceBoot.addAll(sinceBootItems(context, recorder));
        FilterTotalSnapshot filterTotals = filterTotalSinceBoot(context, deviceFilter, filterIps, captureStart, now);
        response.sinceBoot.addAll(filterTotals.items);
        sources.add(new AnalysisSource("filter.total", filterTotals.sourceStatus, filterTotals.sourceReason,
                filterTotals.sourceCaptureStart));
        if (deviceFilter && filterTotals.unfilteredGlobal) {
            if (filterInfo.unfilteredFields == null) {
                filterInfo.unfilteredFields = new ArrayList<>();
            }
            filterInfo.unfilteredFields.addAll(filterTotals.unfilteredFields);
        }
        DnsCacheInfo cacheInfo = safeCacheInfo();
        response.sinceBoot.addAll(cacheSinceBootItems(context, cacheInfo, false));

        finishEnvelope(response, context, sources, filterInfo);
        return response;
    }

    private OverviewResponse.KpiCard kpi(String id, String labelKey, Object value, String unit,
                                         String status, String reason, Instant captureStart,
                                         boolean snapshotOnly, StatisticsEnvelope.Comparison comparison,
                                         StatisticsEnvelope.LinkHint link) {
        OverviewResponse.KpiCard card = new OverviewResponse.KpiCard();
        card.id = id;
        card.labelKey = labelKey;
        card.value = value;
        card.unit = unit;
        card.status = status;
        card.reason = reason;
        card.captureStart = iso(captureStart);
        card.snapshotOnly = snapshotOnly;
        card.comparison = comparison;
        card.link = link;
        return card;
    }

    private StatisticsEnvelope.Comparison overviewDnsComparison(AnalysisContext context, String unavailableReason,
                                                                  Object current, Object previous,
                                                                  boolean currentHasData, boolean previousHasData) {
        if (unavailableReason != null) {
            StatisticsEnvelope.Comparison comparison = new StatisticsEnvelope.Comparison();
            comparison.compareFrom = iso(context.getCompareFrom());
            comparison.compareTo = iso(context.getCompareTo());
            comparison.status = "unavailable";
            comparison.reason = unavailableReason;
            return comparison;
        }
        return compare(context, current, previous, currentHasData, previousHasData);
    }

    private StatisticsEnvelope.Comparison snapshotComparison(AnalysisContext context) {
        StatisticsEnvelope.Comparison comparison = new StatisticsEnvelope.Comparison();
        comparison.compareFrom = iso(context.getCompareFrom());
        comparison.compareTo = iso(context.getCompareTo());
        comparison.status = "unavailable";
        comparison.reason = REASON_SNAPSHOT_ONLY;
        return comparison;
    }

    // ------------------------------------------------------------------
    // Devices
    // ------------------------------------------------------------------

    private DevicesResponse buildDevices(Map<String, String> query) {
        AnalysisContext context = resolveContext(query);
        DevicesResponse response = new DevicesResponse();
        List<AnalysisSource> sources = new ArrayList<>();
        Instant captureStart = context.getCaptureStart();
        boolean deviceFilter = context.getDeviceId() != null;

        List<Device> allDevices = allDevices();
        List<Device> selected = selectedDevices(context.getDeviceId());
        selected.sort(Comparator.comparing((Device d) -> deviceName(d)).thenComparing(Device::getId, Comparator.nullsLast(String::compareTo)));
        if (selected.size() > MAX_DEVICES) {
            selected = new ArrayList<>(selected.subList(0, MAX_DEVICES));
            response.truncated = true;
        }

        boolean anyFilterMeasured = false;
        boolean anyFilterPartial = false;
        boolean anyFilterFailed = false;
        String filterPartialReason = null;
        boolean recorderFailed = false;
        boolean anyRecorderData = false;
        Instant recorderStart = null;
        boolean anyLastSeen = false;

        for (Device device : selected) {
            DevicesResponse.DeviceRow row = new DevicesResponse.DeviceRow();
            row.deviceId = device.getId();
            row.name = deviceName(device);
            for (IpAddress ip : device.getIpAddresses()) {
                if (ip != null && row.ips.size() < 16) {
                    row.ips.add(ip.toString());
                }
            }
            row.enabled = device.isEnabled();
            row.online = device.isOnline();
            row.lastSeen = iso(device.getLastSeen());
            if (device.getLastSeen() != null) {
                anyLastSeen = true;
                row.lastSeenStatus = SOURCE_MEASURED;
            } else {
                row.lastSeenStatus = SOURCE_MISSING;
                row.lastSeenReason = REASON_NO_DATA;
            }

            List<IpAddress> deviceIps = device.getIpAddresses() == null ? List.of() : device.getIpAddresses();
            FilterWindow window = fetchFilterWindow(context.getFrom(), context.getTo(), deviceIps, false, captureStart);
            FilterWindow compareWindow = context.getCompareFrom() != null
                    ? fetchFilterWindow(context.getCompareFrom(), context.getCompareTo(), deviceIps, false, captureStart)
                    : null;
            if (SOURCE_MEASURED.equals(window.status)) {
                anyFilterMeasured = true;
            } else if (REASON_NO_DATA.equals(window.reason) && SOURCE_PARTIAL.equals(window.status)) {
                anyFilterPartial = true;
                if (filterPartialReason == null) {
                    filterPartialReason = window.reason;
                }
            } else if (SOURCE_PARTIAL.equals(window.status)) {
                anyFilterPartial = true;
                if (filterPartialReason == null) {
                    filterPartialReason = window.reason;
                }
            } else {
                anyFilterFailed = true;
                if (filterPartialReason == null) {
                    filterPartialReason = window.reason;
                }
            }
            row.requests = window.queries;
            row.blocked = window.blocked;
            row.allowed = window.allowed;
            row.windowStatus = window.status;
            row.windowReason = window.reason;
            row.captureStart = iso(captureStart);
            boolean windowHasData = window.hasData();
            boolean compareHasData = compareWindow != null && compareWindow.hasData();
            row.comparison = compare(context, window.queries, compareWindow != null ? compareWindow.queries : null,
                    windowHasData, compareHasData);

            DeviceDomainData domainData = recorderForDevice(device.getId());
            if (domainData.failed) {
                recorderFailed = true;
            }
            if (domainData.counters != null && !domainData.counters.isEmpty()) {
                anyRecorderData = true;
            }
            if (domainData.start != null && (recorderStart == null || domainData.start.isBefore(recorderStart))) {
                recorderStart = domainData.start;
            }
            DomainCountSummary domainSummary = summarizeCounters(domainData.counters);
            row.partiallyBlocked = domainSummary.partiallyBlocked;
            row.partiallyBlockedStatus = SOURCE_PARTIAL;
            row.partiallyBlockedReason = REASON_NO_TIME_RESOLUTION;
            row.domains.allowed = domainSummary.allowed;
            row.domains.partiallyBlocked = domainSummary.partiallyBlocked;
            row.domains.blocked = domainSummary.blocked;
            row.domains.total = domainSummary.total;
            row.domains.dnsRequests = domainSummary.dnsRequests;
            row.domains.patternDecisions = domainSummary.patternDecisions;
            row.domains.recordingStart = iso(domainData.start);
            row.domains.recordingEnd = iso(domainData.end);
            if (domainData.failed) {
                row.domains.status = SOURCE_MISSING;
                row.domains.reason = REASON_SOURCE_UNAVAILABLE;
            } else if (domainData.counters == null || domainData.counters.isEmpty()) {
                row.domains.status = SOURCE_MISSING;
                row.domains.reason = REASON_NO_DATA;
            } else {
                row.domains.status = SOURCE_PARTIAL;
                row.domains.reason = REASON_NO_TIME_RESOLUTION;
            }

            row.recording.enabled = device.isDomainRecordingEnabled();
            row.recording.start = iso(domainData.start);
            row.recording.end = iso(domainData.end);
            if (domainData.failed) {
                row.recording.status = SOURCE_MISSING;
                row.recording.reason = REASON_SOURCE_UNAVAILABLE;
            } else if (domainData.start == null && domainData.end == null) {
                row.recording.status = SOURCE_MISSING;
                row.recording.reason = REASON_NO_DATA;
            } else if (domainData.start == null || domainData.end == null) {
                row.recording.status = SOURCE_PARTIAL;
                row.recording.reason = REASON_MISSING_TIMESTAMPS;
            } else {
                row.recording.status = SOURCE_MEASURED;
            }

            row.routing.tor = device.isRoutedThroughTor();
            row.routing.torEffective = device.isUseAnonymizationService() && row.routing.tor;
            row.routing.vpnProfileId = device.getUseVPNProfileID();
            row.routing.vpn = row.routing.vpnProfileId != null;
            row.routing.vpnEffective = device.isUseAnonymizationService() && row.routing.vpn;
            row.link = new StatisticsEnvelope.LinkHint("device-analysis", "statistics:devices",
                    "ADMINCONSOLE.DEVELOPER.STATISTICS.DEVICES.LINK.DEVICE_ANALYSIS", device.getId());
            response.devices.add(row);
        }

        String filterStatus;
        String filterReason;
        if (selected.isEmpty()) {
            filterStatus = SOURCE_MEASURED;
            filterReason = null;
        } else if (anyFilterFailed && !anyFilterMeasured) {
            filterStatus = SOURCE_MISSING;
            filterReason = filterPartialReason != null ? filterPartialReason : REASON_SOURCE_UNAVAILABLE;
        } else if (anyFilterPartial || anyFilterFailed) {
            filterStatus = SOURCE_PARTIAL;
            filterReason = filterPartialReason != null ? filterPartialReason : REASON_PARTIAL_SOURCES;
        } else if (anyFilterMeasured) {
            filterStatus = SOURCE_MEASURED;
            filterReason = null;
        } else {
            filterStatus = SOURCE_MEASURED;
            filterReason = null;
        }
        sources.add(new AnalysisSource("filter.statistics", filterStatus, filterReason, captureStart));
        sources.add(new AnalysisSource("domain.recorder",
                recorderFailed ? SOURCE_MISSING : (anyRecorderData ? SOURCE_PARTIAL : SOURCE_MISSING),
                recorderFailed ? REASON_SOURCE_UNAVAILABLE : (anyRecorderData ? REASON_NO_TIME_RESOLUTION : REASON_NO_DATA),
                recorderStart != null ? recorderStart : captureStart));
        sources.add(new AnalysisSource("device.lastSeen",
                anyLastSeen ? SOURCE_MEASURED : (selected.isEmpty() ? SOURCE_MEASURED : SOURCE_MISSING),
                anyLastSeen || selected.isEmpty() ? null : REASON_NO_DATA, captureStart));
        sources.add(new AnalysisSource("device.catalog", SOURCE_MEASURED, null, captureStart));

        StatisticsEnvelope.DeviceFilterInfo filterInfo = deviceFilterInfo(context, true, true, false, null);
        finishEnvelope(response, context, sources, filterInfo);
        return response;
    }

    // ------------------------------------------------------------------
    // DNS
    // ------------------------------------------------------------------

    private DnsResponse buildDns(Map<String, String> query) {
        AnalysisContext context = resolveContext(query);
        DnsResponse response = new DnsResponse();
        List<AnalysisSource> sources = new ArrayList<>();
        Instant captureStart = context.getCaptureStart();
        Instant now = clock.instant();
        long bucketSeconds = effectiveBucketSeconds(context);
        boolean deviceFilter = context.getDeviceId() != null;

        List<Device> allDevices = allDevices();
        List<String> resolvers = configuredResolvers(allDevices);
        List<ResolverResult> resolverResults = new ArrayList<>();
        for (String resolver : resolvers) {
            ResolverResult result = buildResolver(resolver, context, bucketSeconds, now, response.series,
                    response.compareSeries, sources);
            resolverResults.add(result);
            response.resolvers.add(result.entry);
        }
        DnsSourceStatus resolverSource = aggregateDnsSourceStatus(resolverResults);
        sources.add(new AnalysisSource("dns.resolver", resolverSource.status, resolverSource.reason, captureStart));

        // Cache info (snapshot; not window-scoped)
        DnsCacheInfo cacheInfo = null;
        boolean cacheFailed = false;
        try {
            cacheInfo = dnsService != null ? dnsService.getCacheInfo() : null;
        } catch (RuntimeException e) {
            cacheFailed = true;
        }
        DnsCacheBins cacheBins = null;
        boolean cacheBinsFailed = false;
        try {
            cacheBins = dnsStatisticsService != null ? dnsStatisticsService.getCacheBins() : null;
        } catch (RuntimeException e) {
            cacheBinsFailed = true;
        }
        response.cache = buildCacheBlock(context, cacheInfo, cacheFailed, now, cacheBins, cacheBinsFailed);
        String cacheStatus = response.cache.status;
        String cacheReason = response.cache.reason;
        sources.add(new AnalysisSource("dns.cache", cacheStatus, cacheReason, captureStart));
        Instant cacheWindowCaptureStart = response.cache.windowCounters.firstBin != null
                ? Instant.parse(response.cache.windowCounters.firstBin) : captureStart;
        sources.add(new AnalysisSource("dns.cache.window", response.cache.windowCounters.status,
                response.cache.windowCounters.reason, cacheWindowCaptureStart));

        // Local zones snapshot (bounded)
        try {
            List<LocalDnsZoneStats> entries = dnsService != null ? dnsService.getLocalDnsZoneStats() : null;
            if (entries == null) {
                entries = new ArrayList<>();
            } else {
                entries = new ArrayList<>(entries);
            }
            entries.sort(Comparator.comparingLong(LocalDnsZoneStats::getHits).reversed()
                    .thenComparing(LocalDnsZoneStats::getZone, Comparator.nullsLast(String::compareTo)));
            if (entries.size() > MAX_LOCAL_ZONES) {
                entries = new ArrayList<>(entries.subList(0, MAX_LOCAL_ZONES));
                response.localZonesTruncated = true;
            }
            for (LocalDnsZoneStats stats : entries) {
                if (stats == null) {
                    continue;
                }
                DnsResponse.LocalZoneEntry entry = new DnsResponse.LocalZoneEntry();
                entry.zone = truncate(stats.getZone(), 255);
                entry.hits = stats.getHits();
                entry.errors = stats.getErrors();
                entry.latencyMsAvg = stats.getLatencyMsAvg();
                entry.latencyCount = stats.getLatencyCount();
                response.localZones.add(entry);
            }
            sources.add(new AnalysisSource("dns.localZones", SOURCE_MEASURED, null, captureStart));
        } catch (RuntimeException e) {
            sources.add(new AnalysisSource("dns.localZones", SOURCE_MISSING, REASON_SOURCE_UNAVAILABLE, captureStart));
        }

        response.sinceBoot.addAll(cacheSinceBootItems(context, cacheInfo, true));

        StatisticsEnvelope.DeviceFilterInfo filterInfo = deviceFilter
                ? deviceFilterInfo(context, false, false, true, REASON_UNSUPPORTED_DEVICE_FILTER)
                : deviceFilterInfo(context, true, true, false, null);
        if (deviceFilter) {
            sources.add(new AnalysisSource("deviceFilter", SOURCE_MISSING, REASON_UNSUPPORTED_DEVICE_FILTER, null));
        }
        finishEnvelope(response, context, sources, filterInfo);
        return response;
    }

    private DnsResponse.CacheBlock buildCacheBlock(AnalysisContext context, DnsCacheInfo info,
                                                   boolean failed, Instant now, DnsCacheBins bins,
                                                   boolean binsFailed) {
        DnsResponse.CacheBlock block = new DnsResponse.CacheBlock();
        block.captureStart = iso(context.getCaptureStart());
        block.note = "Cache counters are a snapshot of the DNS cache statistics window and are not filtered by the requested analysis window.";
        if (failed || info == null) {
            block.status = SOURCE_MISSING;
            block.reason = failed ? REASON_SOURCE_UNAVAILABLE : REASON_NO_DATA;
            block.available = false;
            block.hitRateStatus = SOURCE_MISSING;
            block.hitRateReason = block.reason;
            block.windowStatus = SOURCE_MISSING;
            block.windowReason = block.reason;
            block.comparison = compare(context, null, null, false, false);
            block.sinceBoot.status = SOURCE_MISSING;
            block.sinceBoot.reason = block.reason;
            block.sinceBoot.reference = iso(context.getBootTime());
            block.sinceBoot.referenceKind = "boot";
            fillCacheWindowCounters(block, context, info, bins, binsFailed, now, block.reason);
            return block;
        }
        block.available = info.isAvailable();
        if (info.isAvailable()) {
            block.hits = info.getHits();
            block.misses = info.getMisses();
            block.totalLookups = info.getTotalLookups();
            block.hitRate = info.getHitRate();
            block.windowStart = iso(epochMillis(info.getWindowStart()));
            block.windowEnd = iso(epochMillis(info.getWindowEnd()));
        }
        if (!info.isAvailable()) {
            block.status = SOURCE_MISSING;
            block.reason = REASON_NO_DATA;
        } else {
            block.status = SOURCE_PARTIAL;
            block.reason = REASON_NOT_WINDOW_SCOPED;
        }
        if (info.getHitRate() != null) {
            block.hitRateStatus = SOURCE_MEASURED;
        } else {
            block.hitRateStatus = SOURCE_MISSING;
            block.hitRateReason = info.isAvailable() ? REASON_NO_DENOMINATOR
                    : (info.getTotalLookups() == 0 ? REASON_NO_DATA : REASON_NO_DENOMINATOR);
        }
        if (!info.isAvailable()) {
            block.windowStatus = SOURCE_MISSING;
            block.windowReason = REASON_NO_DATA;
        } else if (block.windowStart == null || block.windowEnd == null) {
            block.windowStatus = SOURCE_PARTIAL;
            block.windowReason = REASON_MISSING_TIMESTAMPS;
        } else {
            block.windowStatus = SOURCE_PARTIAL;
            block.windowReason = REASON_NOT_WINDOW_SCOPED;
        }
        block.comparison = compare(context, info.getHits() + info.getMisses(),
                null, info.isAvailable() && info.getTotalLookups() > 0, false);
        block.comparison.status = "insufficientData";
        block.comparison.reason = REASON_NOT_WINDOW_SCOPED;
        if (info.isAvailable()) {
            block.sinceBoot.restarts = info.getRestarts();
            block.sinceBoot.flushes = info.getFlushes();
            block.sinceBoot.lastFlush = iso(epochMillis(info.getLastFlush()));
            block.sinceBoot.lastRestart = iso(epochMillis(info.getLastRestart()));
        }
        block.sinceBoot.reference = block.sinceBoot.lastRestart != null ? block.sinceBoot.lastRestart
                : iso(context.getBootTime());
        block.sinceBoot.referenceKind = block.sinceBoot.lastRestart != null ? "lastRestart" : "boot";
        block.sinceBoot.status = info.isAvailable() ? SOURCE_MEASURED : SOURCE_MISSING;
        block.sinceBoot.reason = info.isAvailable() ? null : REASON_NO_DATA;
        fillCacheWindowCounters(block, context, info, bins, binsFailed, now,
                info.isAvailable() ? null : block.reason);
        return block;
    }

    private void fillCacheWindowCounters(DnsResponse.CacheBlock block, AnalysisContext context, DnsCacheInfo info,
                                         DnsCacheBins bins, boolean binsFailed, Instant now,
                                         String missingReason) {
        DnsResponse.WindowCacheCounters window = block.windowCounters;
        window.captureStart = iso(context.getCaptureStart());
        window.from = iso(context.getFrom());
        window.to = iso(context.getTo());
        window.retentionSeconds = CACHE_BIN_RETENTION_SECONDS;
        window.flushIntervalSeconds = CACHE_BIN_FLUSH_INTERVAL_SECONDS;

        boolean binsReadFailed = binsFailed || (bins != null && !bins.isReadOk());
        if (binsReadFailed) {
            block.windowScoped = false;
            block.windowScopedReason = REASON_SOURCE_UNAVAILABLE;
            block.windowScopedNote = "CoreDNS cache time bins could not be read from Redis; "
                    + "analysis-window cache counters are unavailable.";
            window.binsStatus = SOURCE_MISSING;
            window.binsReason = REASON_SOURCE_UNAVAILABLE;
            window.resolutionSeconds = DnsCacheBin.BIN_MILLIS / 1000L;
            window.status = SOURCE_MISSING;
            window.reason = REASON_SOURCE_UNAVAILABLE;
            window.hitRateStatus = SOURCE_MISSING;
            window.hitRateReason = REASON_SOURCE_UNAVAILABLE;
            boolean hasCompare = context.getCompareFrom() != null && context.getCompareTo() != null;
            String comparisonReason = hasCompare ? REASON_SOURCE_UNAVAILABLE : REASON_NO_COMPARISON;
            window.comparison = baseComparison(context, "unavailable", comparisonReason);
            window.hitsComparison = baseComparison(context, "unavailable", comparisonReason);
            window.missesComparison = baseComparison(context, "unavailable", comparisonReason);
            window.hitRateComparison = baseComparison(context, "unavailable", comparisonReason);
            return;
        }

        List<DnsCacheBin> normalized = normalizeCacheBins(bins != null ? bins.getBins() : null);
        if (normalized.isEmpty()) {
            fillLegacyCacheWindowCounters(block, context, missingReason);
            return;
        }

        long firstStartMillis = normalized.get(0).getStartEpochMillis();
        long lastStartMillis = normalized.get(normalized.size() - 1).getStartEpochMillis();
        Instant firstBin = Instant.ofEpochMilli(firstStartMillis);
        Instant lastBin = Instant.ofEpochMilli(lastStartMillis + DnsCacheBin.BIN_MILLIS);
        Instant collectionEnd = lastBin;
        if (info != null && info.getWindowEnd() != null && info.getWindowEnd() > 0) {
            Instant legacyEnd = Instant.ofEpochMilli(info.getWindowEnd());
            if (legacyEnd.isAfter(collectionEnd)) {
                collectionEnd = legacyEnd;
            }
        }
        Instant retentionCutoff = now != null ? now.minusSeconds(CACHE_BIN_RETENTION_SECONDS) : null;

        block.windowScoped = true;
        block.windowScopedReason = null;
        block.windowScopedNote = "Cache counters are computed from 1-minute CoreDNS cachestats time bins "
                + "(dns_cache_bins) clipped to the requested analysis window.";
        window.binsStatus = SOURCE_MEASURED;
        window.binsReason = null;
        window.resolutionSeconds = DnsCacheBin.BIN_MILLIS / 1000L;
        window.coverageNote = "Counters come from 1-minute CoreDNS cachestats bins clipped to the requested "
                + "window; up to 5 s of unpublished deltas can be lost on a CoreDNS crash, restart or "
                + "Redis write failure.";
        window.firstBin = iso(firstBin);
        window.lastBin = iso(lastBin);

        CacheBinWindow current = aggregateCacheBins(normalized, context.getFrom(), context.getTo());
        window.binsIncluded = current.binsIncluded;
        window.boundaryBins = current.boundaryBins;
        window.boundaryPartial = current.boundaryPartial;
        window.coveredFrom = iso(current.coveredFrom);
        window.coveredTo = iso(current.coveredTo);
        window.retentionTruncated = retentionCutoff != null && context.getFrom() != null
                && context.getFrom().isBefore(retentionCutoff);
        window.coveragePartial = isCacheCoveragePartial(context.getFrom(), context.getTo(),
                firstBin, collectionEnd);

        if (!current.hasData) {
            window.status = SOURCE_MISSING;
            window.reason = REASON_NO_DATA;
            window.hitRateStatus = SOURCE_MISSING;
            window.hitRateReason = REASON_NO_DATA;
        } else {
            window.hits = current.hits;
            window.misses = current.misses;
            window.totalLookups = current.totalLookups;
            if (current.totalLookups > 0) {
                window.hitRate = round2(current.hits * 100.0 / current.totalLookups);
                window.hitRateStatus = SOURCE_MEASURED;
                window.hitRateReason = null;
            } else {
                window.hitRateStatus = SOURCE_MISSING;
                window.hitRateReason = REASON_NO_DENOMINATOR;
            }
            if (window.retentionTruncated) {
                window.status = SOURCE_PARTIAL;
                window.reason = REASON_RETENTION_TRUNCATED;
            } else if (window.coveragePartial) {
                window.status = SOURCE_PARTIAL;
                window.reason = REASON_COVERAGE_PARTIAL;
            } else if (window.boundaryPartial) {
                window.status = SOURCE_PARTIAL;
                window.reason = REASON_BOUNDARY_PARTIAL;
            } else {
                window.status = SOURCE_MEASURED;
                window.reason = null;
            }
        }

        boolean hasCompare = context.getCompareFrom() != null && context.getCompareTo() != null;
        CacheBinWindow compareWindow = null;
        if (hasCompare) {
            compareWindow = aggregateCacheBins(normalized, context.getCompareFrom(), context.getCompareTo());
            window.compareBinsIncluded = compareWindow.binsIncluded;
            window.compareBoundaryBins = compareWindow.boundaryBins;
            window.compareBoundaryPartial = compareWindow.boundaryPartial;
            window.compareCoveredFrom = iso(compareWindow.coveredFrom);
            window.compareCoveredTo = iso(compareWindow.coveredTo);
            window.compareRetentionTruncated = retentionCutoff != null
                    && context.getCompareFrom().isBefore(retentionCutoff);
            window.compareCoveragePartial = isCacheCoveragePartial(context.getCompareFrom(),
                    context.getCompareTo(), firstBin, collectionEnd);
            if (compareWindow.hasData) {
                window.compareHits = compareWindow.hits;
                window.compareMisses = compareWindow.misses;
                window.compareTotalLookups = compareWindow.totalLookups;
                if (compareWindow.totalLookups > 0) {
                    window.compareHitRate = round2(compareWindow.hits * 100.0 / compareWindow.totalLookups);
                    window.compareHitRateStatus = SOURCE_MEASURED;
                    window.compareHitRateReason = null;
                } else {
                    window.compareHitRateStatus = SOURCE_MISSING;
                    window.compareHitRateReason = REASON_NO_DENOMINATOR;
                }
            } else {
                window.compareHitRateStatus = SOURCE_MISSING;
                window.compareHitRateReason = REASON_NO_DATA;
            }
        }

        if (!hasCompare) {
            window.comparison = baseComparison(context, "unavailable", REASON_NO_COMPARISON);
            window.hitsComparison = baseComparison(context, "unavailable", REASON_NO_COMPARISON);
            window.missesComparison = baseComparison(context, "unavailable", REASON_NO_COMPARISON);
            window.hitRateComparison = baseComparison(context, "unavailable", REASON_NO_COMPARISON);
        } else if (current.hasData && compareWindow != null && compareWindow.hasData) {
            window.comparison = compare(context, current.totalLookups, compareWindow.totalLookups, true, true);
            window.hitsComparison = compare(context, current.hits, compareWindow.hits, true, true);
            window.missesComparison = compare(context, current.misses, compareWindow.misses, true, true);
            if (window.hitRate != null && window.compareHitRate != null) {
                window.hitRateComparison = compare(context, window.hitRate, window.compareHitRate, true, true);
            } else {
                window.hitRateComparison = baseComparison(context, "insufficientData", REASON_NO_DATA);
                window.hitRateComparison.compareValue = window.compareHitRate;
            }
        } else {
            boolean compareHasData = compareWindow != null && compareWindow.hasData;
            window.comparison = baseComparison(context, "insufficientData", REASON_NO_DATA);
            window.comparison.compareValue = compareHasData ? Long.valueOf(compareWindow.totalLookups) : null;
            window.hitsComparison = baseComparison(context, "insufficientData", REASON_NO_DATA);
            window.hitsComparison.compareValue = compareHasData ? Long.valueOf(compareWindow.hits) : null;
            window.missesComparison = baseComparison(context, "insufficientData", REASON_NO_DATA);
            window.missesComparison.compareValue = compareHasData ? Long.valueOf(compareWindow.misses) : null;
            window.hitRateComparison = baseComparison(context, "insufficientData", REASON_NO_DATA);
            window.hitRateComparison.compareValue = compareHasData ? window.compareHitRate : null;
        }
    }

    private static void fillLegacyCacheWindowCounters(DnsResponse.CacheBlock block, AnalysisContext context,
                                                       String missingReason) {
        block.windowScoped = false;
        block.windowScopedReason = REASON_NO_TIME_DIMENSION;
        block.windowScopedNote = "CoreDNS cachestats stores one cumulative hits/misses counter window in the "
                + "dns_cache_stats Redis hash (window_start/window_end) without time bins or history; "
                + "analysis-window cache counters are not available. Legacy hits/misses/hitRate stay a "
                + "snapshot (not_window_scoped) and restarts/flushes stay in the sinceBoot block.";
        DnsResponse.WindowCacheCounters window = block.windowCounters;
        window.captureStart = iso(context.getCaptureStart());
        window.from = iso(context.getFrom());
        window.to = iso(context.getTo());
        window.binsStatus = SOURCE_MISSING;
        window.binsReason = REASON_NO_TIME_BINS;
        window.retentionSeconds = CACHE_BIN_RETENTION_SECONDS;
        window.status = SOURCE_MISSING;
        window.reason = missingReason != null ? missingReason : REASON_NO_TIME_DIMENSION;
        window.hitRateStatus = SOURCE_MISSING;
        window.hitRateReason = window.reason;
        window.comparison = baseComparison(context,
                context.getCompareFrom() != null && context.getCompareTo() != null ? "insufficientData" : "unavailable",
                context.getCompareFrom() != null && context.getCompareTo() != null
                        ? REASON_NOT_WINDOW_SCOPED : REASON_NO_COMPARISON);
        window.hitsComparison = baseComparison(context,
                context.getCompareFrom() != null && context.getCompareTo() != null ? "insufficientData" : "unavailable",
                context.getCompareFrom() != null && context.getCompareTo() != null
                        ? REASON_NOT_WINDOW_SCOPED : REASON_NO_COMPARISON);
        window.missesComparison = baseComparison(context,
                context.getCompareFrom() != null && context.getCompareTo() != null ? "insufficientData" : "unavailable",
                context.getCompareFrom() != null && context.getCompareTo() != null
                        ? REASON_NOT_WINDOW_SCOPED : REASON_NO_COMPARISON);
        window.hitRateComparison = baseComparison(context,
                context.getCompareFrom() != null && context.getCompareTo() != null ? "insufficientData" : "unavailable",
                context.getCompareFrom() != null && context.getCompareTo() != null
                        ? REASON_NOT_WINDOW_SCOPED : REASON_NO_COMPARISON);
    }

    private static List<DnsCacheBin> normalizeCacheBins(List<DnsCacheBin> bins) {
        TreeMap<Long, long[]> merged = new TreeMap<>();
        if (bins != null) {
            for (DnsCacheBin bin : bins) {
                if (bin == null) {
                    continue;
                }
                long start = bin.getStartEpochMillis();
                long hits = bin.getHits();
                long misses = bin.getMisses();
                if (start < 0 || start % DnsCacheBin.BIN_MILLIS != 0 || hits < 0 || misses < 0
                        || start > Long.MAX_VALUE - DnsCacheBin.BIN_MILLIS) {
                    continue;
                }
                long[] counts = merged.get(start);
                if (counts == null) {
                    if (merged.size() >= MAX_CACHE_BINS_ACCEPTED) {
                        continue;
                    }
                    counts = new long[2];
                    merged.put(start, counts);
                }
                counts[0] = saturatedAdd(counts[0], hits);
                counts[1] = saturatedAdd(counts[1], misses);
            }
        }
        List<DnsCacheBin> result = new ArrayList<>(merged.size());
        for (Map.Entry<Long, long[]> entry : merged.entrySet()) {
            result.add(new DnsCacheBin(entry.getKey(), entry.getValue()[0], entry.getValue()[1]));
        }
        return result;
    }

    private static CacheBinWindow aggregateCacheBins(List<DnsCacheBin> sortedBins, Instant from, Instant to) {
        CacheBinWindow result = new CacheBinWindow();
        if (sortedBins == null || from == null || to == null || !from.isBefore(to)) {
            return result;
        }
        long fromMillis = from.toEpochMilli();
        long toMillis = to.toEpochMilli();
        for (DnsCacheBin bin : sortedBins) {
            if (bin == null) {
                continue;
            }
            long start = bin.getStartEpochMillis();
            long end = start + DnsCacheBin.BIN_MILLIS;
            if (end <= fromMillis || start >= toMillis) {
                continue;
            }
            result.hasData = true;
            result.hits = saturatedAdd(result.hits, bin.getHits());
            result.misses = saturatedAdd(result.misses, bin.getMisses());
            result.binsIncluded++;
            if (start < fromMillis || end > toMillis) {
                result.boundaryBins++;
                result.boundaryPartial = true;
            }
            Instant binStart = Instant.ofEpochMilli(start);
            Instant binEnd = Instant.ofEpochMilli(end);
            if (result.coveredFrom == null || binStart.isBefore(result.coveredFrom)) {
                result.coveredFrom = binStart;
            }
            if (result.coveredTo == null || binEnd.isAfter(result.coveredTo)) {
                result.coveredTo = binEnd;
            }
        }
        result.totalLookups = saturatedAdd(result.hits, result.misses);
        return result;
    }

    private static boolean isCacheCoveragePartial(Instant from, Instant to, Instant firstBin,
                                                  Instant collectionEnd) {
        if (from == null || to == null || firstBin == null || collectionEnd == null) {
            return false;
        }
        if (from.isBefore(firstBin)) {
            return true;
        }
        return to.isAfter(collectionEnd.plusSeconds(CACHE_BIN_FLUSH_TOLERANCE_SECONDS));
    }

    private static long saturatedAdd(long left, long right) {
        long sum = left + right;
        return sum < left ? Long.MAX_VALUE : sum;
    }

    private static final class CacheBinWindow {
        boolean hasData;
        long hits;
        long misses;
        long totalLookups;
        int binsIncluded;
        int boundaryBins;
        boolean boundaryPartial;
        Instant coveredFrom;
        Instant coveredTo;
    }

    private static final class DnsSourceStatus {
        String status;
        String reason;
    }

    private static DnsSourceStatus aggregateDnsSourceStatus(List<ResolverResult> results) {
        DnsSourceStatus summary = new DnsSourceStatus();
        if (results == null || results.isEmpty()) {
            summary.status = SOURCE_MISSING;
            summary.reason = REASON_NO_DATA;
            return summary;
        }
        boolean anyMeasured = false;
        boolean anyPartial = false;
        boolean anyMissing = false;
        String partialReason = null;
        String missingReason = null;
        for (ResolverResult result : results) {
            String status = result != null && result.entry != null ? result.entry.status : null;
            if (SOURCE_MEASURED.equals(status)) {
                anyMeasured = true;
            } else if (SOURCE_PARTIAL.equals(status)) {
                anyPartial = true;
                if (partialReason == null && result.entry.reason != null) {
                    partialReason = result.entry.reason;
                }
            } else {
                anyMissing = true;
                if (missingReason == null && result != null && result.entry != null && result.entry.reason != null) {
                    missingReason = result.entry.reason;
                }
            }
        }
        if (anyMeasured && (anyPartial || anyMissing)) {
            summary.status = SOURCE_PARTIAL;
            summary.reason = anyPartial ? (partialReason != null ? partialReason : REASON_PARTIAL_SOURCES)
                    : REASON_PARTIAL_SOURCES;
        } else if (anyMeasured) {
            summary.status = SOURCE_MEASURED;
        } else if (anyPartial) {
            summary.status = SOURCE_PARTIAL;
            summary.reason = partialReason != null ? partialReason : REASON_NO_TIME_RESOLUTION;
        } else {
            summary.status = SOURCE_MISSING;
            summary.reason = missingReason != null ? missingReason : REASON_NO_DATA;
        }
        return summary;
    }

    private ResolverResult buildResolver(String resolver, AnalysisContext context, long bucketSeconds,
                                         Instant now, List<StatisticsEnvelope.Series> outSeries,
                                         List<DnsResponse.CompareSeries> outCompareSeries,
                                         List<AnalysisSource> sources) {
        ResolverResult result = new ResolverResult();
        DnsResponse.ResolverEntry entry = new DnsResponse.ResolverEntry();
        result.entry = entry;
        entry.id = resolver;
        entry.name = resolver;
        entry.captureStart = iso(context.getCaptureStart());

        DnsBucketFetch current = fetchDnsBuckets(resolver, context.getFrom(), context.getTo(), bucketSeconds, now);
        result.fetchOk = current.ok;
        DnsBucketFetch compare = null;
        if (context.getCompareFrom() != null && context.getCompareTo() != null) {
            compare = fetchDnsBuckets(resolver, context.getCompareFrom(), context.getCompareTo(), bucketSeconds, now);
        }

        LinkedHashSet<String> nameserverOrder = new LinkedHashSet<>();
        collectNameServers(current, nameserverOrder);
        if (compare != null) {
            collectNameServers(compare, nameserverOrder);
        }

        if (!current.ok) {
            entry.status = current.status;
            entry.reason = current.reason;
            entry.summary.status = current.status;
            entry.summary.reason = current.reason;
            entry.aggregateComparison = comparisonUnavailable(context, current.reason);
            entry.timeouts = buildTimeoutBreakdown(context, 0, 0, null, null,
                    entry.aggregateComparison.status, entry.aggregateComparison.reason,
                    entry.status, entry.reason);
            return result;
        }
        if (nameserverOrder.isEmpty()) {
            String reason = REASON_NO_DATA;
            entry.status = SOURCE_MISSING;
            entry.reason = reason;
            entry.summary.status = SOURCE_MISSING;
            entry.summary.reason = reason;
            Long emptyCompareTimeout = null;
            Long emptyCompareTotal = null;
            if (context.getCompareFrom() == null || context.getCompareTo() == null) {
                entry.aggregateComparison = comparisonUnavailable(context, REASON_NO_COMPARISON);
            } else if (compare != null && !compare.ok) {
                entry.aggregateComparison = comparisonUnavailable(context, compare.reason);
            } else {
                entry.aggregateComparison = comparisonInsufficient(context, reason);
                emptyCompareTimeout = 0L;
                emptyCompareTotal = 0L;
            }
            entry.timeouts = buildTimeoutBreakdown(context, 0, 0, emptyCompareTimeout, emptyCompareTotal,
                    entry.aggregateComparison.status, entry.aggregateComparison.reason,
                    entry.status, entry.reason);
            return result;
        }

        long windowTotalAll = 0;
        long windowTimeoutAll = 0;
        long compareTotalAll = 0;
        long compareTimeoutAll = 0;
        boolean anyMeasured = false;
        boolean anyPartial = false;
        String partialReason = null;
        int nameserverCount = 0;

        for (String ns : nameserverOrder) {
            if (nameserverCount >= MAX_NAMESERVERS) {
                break;
            }
            nameserverCount++;
            NameServerSeriesData data = buildNameServerSeries(resolver, ns, context, bucketSeconds, current,
                    compare, outCompareSeries);
            windowTotalAll += data.total;
            windowTimeoutAll += data.timeout;
            compareTotalAll += data.compareTotal;
            compareTimeoutAll += data.compareTimeout;

            DnsResponse.NameServerEntry nsEntry = new DnsResponse.NameServerEntry();
            nsEntry.name = ns;
            nsEntry.seriesId = data.series.id;
            nsEntry.compareSeriesId = data.compareSeries != null ? data.compareSeries.id : null;
            nsEntry.summary = data.summary;
            nsEntry.status = data.status;
            nsEntry.reason = data.reason;
            nsEntry.comparison = data.comparison;
            Long nsCompareTimeout = null;
            Long nsCompareTotal = null;
            if (data.comparison != null && data.comparison.summary != null) {
                nsCompareTimeout = data.comparison.summary.timeout;
                nsCompareTotal = data.comparison.summary.total;
            } else if (data.comparison != null && "insufficientData".equals(data.comparison.status)) {
                nsCompareTimeout = 0L;
                nsCompareTotal = 0L;
            }
            String nsCompareStatus = data.comparison != null ? data.comparison.status : null;
            String nsCompareReason = data.comparison != null ? data.comparison.reason : null;
            nsEntry.timeouts = buildTimeoutBreakdown(context, data.summary.timeout, data.summary.total,
                    nsCompareTimeout, nsCompareTotal, nsCompareStatus, nsCompareReason,
                    data.status, data.reason);
            entry.nameservers.add(nsEntry);
            outSeries.add(data.series);

            if (SOURCE_MEASURED.equals(data.status)) {
                anyMeasured = true;
            } else if (SOURCE_PARTIAL.equals(data.status)) {
                anyPartial = true;
                if (partialReason == null) {
                    partialReason = data.reason;
                }
            }
        }

        // Resolver aggregate summary
        DnsResponse.ResolverSummary summary = new DnsResponse.ResolverSummary();
        for (DnsResponse.NameServerEntry nsEntry : entry.nameservers) {
            summary.valid += nsEntry.summary.valid;
            summary.invalid += nsEntry.summary.invalid;
            summary.timeout += nsEntry.summary.timeout;
            summary.error += nsEntry.summary.error;
        }
        summary.total = summary.valid + summary.invalid + summary.timeout + summary.error;
        if (entry.nameservers.size() == 1) {
            DnsResponse.ResolverSummary single = entry.nameservers.get(0).summary;
            summary.medianMs = single.medianMs;
            summary.averageMs = single.averageMs;
            summary.minMs = single.minMs;
            summary.maxMs = single.maxMs;
            summary.rating = single.rating;
            summary.reliabilityRating = single.reliabilityRating;
            summary.responseTimeRating = single.responseTimeRating;
        }
        entry.summary = summary;
        result.windowTotal = summary.total;
        result.windowTimeout = summary.timeout;

        if (summary.total == 0) {
            entry.status = SOURCE_MISSING;
            entry.reason = REASON_NO_DATA;
            summary.status = SOURCE_MISSING;
            summary.reason = REASON_NO_DATA;
        } else if (anyPartial && !anyMeasured) {
            entry.status = SOURCE_PARTIAL;
            entry.reason = partialReason != null ? partialReason : REASON_NO_TIME_RESOLUTION;
            summary.status = entry.status;
            summary.reason = entry.reason;
        } else if (anyPartial) {
            entry.status = SOURCE_PARTIAL;
            entry.reason = partialReason != null ? partialReason : REASON_NO_TIME_RESOLUTION;
            summary.status = entry.status;
            summary.reason = entry.reason;
        } else {
            entry.status = SOURCE_MEASURED;
            summary.status = SOURCE_MEASURED;
        }

        // Resolver comparison aggregate
        if (context.getCompareFrom() == null || context.getCompareTo() == null) {
            entry.aggregateComparison = comparisonUnavailable(context, REASON_NO_COMPARISON);
        } else if (compare == null || !compare.ok) {
            entry.aggregateComparison = comparisonUnavailable(context,
                    compare != null ? compare.reason : REASON_SOURCE_UNAVAILABLE);
        } else {
            result.compareTotal = compareTotalAll;
            result.compareTimeout = compareTimeoutAll;
            entry.aggregateComparison = compare(context, summary.total, compareTotalAll,
                    summary.total > 0, compareTotalAll > 0);
        }
        Long compareTimeoutForBreakdown = null;
        Long compareTotalForBreakdown = null;
        if ("ok".equals(entry.aggregateComparison.status)
                || "insufficientData".equals(entry.aggregateComparison.status)) {
            compareTimeoutForBreakdown = result.compareTimeout;
            compareTotalForBreakdown = result.compareTotal;
        }
        entry.timeouts = buildTimeoutBreakdown(context, summary.timeout, summary.total,
                compareTimeoutForBreakdown, compareTotalForBreakdown,
                entry.aggregateComparison.status, entry.aggregateComparison.reason,
                entry.status, entry.reason);
        return result;
    }

    private DnsResponse.TimeoutBreakdown buildTimeoutBreakdown(AnalysisContext context,
                                                                 long windowTimeout, long windowTotal,
                                                                 Long compareTimeout, Long compareTotal,
                                                                 String comparisonStatus,
                                                                 String comparisonReason,
                                                                 String sourceStatus,
                                                                 String sourceReason) {
        DnsResponse.TimeoutBreakdown breakdown = new DnsResponse.TimeoutBreakdown();
        breakdown.count = windowTimeout;
        breakdown.total = windowTotal;
        Double rate = windowTotal > 0 ? round2(windowTimeout * 100.0 / windowTotal) : null;
        breakdown.ratePercent = rate;
        breakdown.rateStatus = rate != null ? SOURCE_MEASURED : SOURCE_MISSING;
        if (rate != null) {
            breakdown.rateReason = null;
        } else if (SOURCE_MISSING.equals(sourceStatus)) {
            breakdown.rateReason = sourceReason != null ? sourceReason : REASON_NO_DATA;
        } else {
            breakdown.rateReason = REASON_NO_DENOMINATOR;
        }
        String status = comparisonStatus != null ? comparisonStatus : "unavailable";
        String reason = comparisonReason;
        if ("ok".equals(status) && compareTimeout != null && compareTotal != null) {
            Double compareRate = compareTotal > 0 ? round2(compareTimeout * 100.0 / compareTotal) : null;
            breakdown.compareCount = compareTimeout;
            breakdown.compareTotal = compareTotal;
            breakdown.compareRatePercent = compareRate;
            breakdown.comparison = compare(context, windowTimeout, compareTimeout,
                    windowTotal > 0, compareTotal > 0);
            if (rate != null && compareRate != null) {
                breakdown.rateComparison = compare(context, rate, compareRate, true, true);
            } else {
                breakdown.rateComparison = baseComparison(context, "insufficientData", REASON_NO_DATA);
                breakdown.rateComparison.compareValue = compareRate;
            }
        } else if ("insufficientData".equals(status)) {
            if (compareTimeout != null) {
                breakdown.compareCount = compareTimeout;
            }
            if (compareTotal != null) {
                breakdown.compareTotal = compareTotal;
                if (compareTotal > 0 && compareTimeout != null) {
                    breakdown.compareRatePercent = round2(compareTimeout * 100.0 / compareTotal);
                }
            }
            String reasonValue = reason != null ? reason : REASON_NO_DATA;
            breakdown.comparison = baseComparison(context, "insufficientData", reasonValue);
            breakdown.comparison.compareValue = compareTimeout;
            breakdown.rateComparison = baseComparison(context, "insufficientData", reasonValue);
            breakdown.rateComparison.compareValue = breakdown.compareRatePercent;
        } else {
            String reasonValue = reason != null ? reason : REASON_NO_COMPARISON;
            breakdown.comparison = baseComparison(context, "unavailable", reasonValue);
            breakdown.rateComparison = baseComparison(context, "unavailable", reasonValue);
        }
        return breakdown;
    }

    private static StatisticsEnvelope.Comparison baseComparison(AnalysisContext context, String status,
                                                                  String reason) {
        StatisticsEnvelope.Comparison comparison = new StatisticsEnvelope.Comparison();
        comparison.compareFrom = iso(context.getCompareFrom());
        comparison.compareTo = iso(context.getCompareTo());
        comparison.status = status;
        comparison.reason = reason;
        return comparison;
    }

    private NameServerSeriesData buildNameServerSeries(String resolver, String ns, AnalysisContext context,
                                                       long bucketSeconds, DnsBucketFetch current,
                                                       DnsBucketFetch compare,
                                                       List<DnsResponse.CompareSeries> outCompareSeries) {
        NameServerSeriesData data = new NameServerSeriesData();
        StatisticsEnvelope.Series series = new StatisticsEnvelope.Series();
        data.series = series;
        series.id = "dns.resolver." + sanitizeId(resolver) + "." + sanitizeId(ns);
        series.resolver = resolver;
        series.nameServer = ns;
        series.unit = "count";
        series.scope = AnalysisContext.SCOPE_WINDOW;
        series.captureStart = iso(context.getCaptureStart());
        series.resolutionSeconds = bucketSeconds;

        DnsResponse.ResolverSummary summary = new DnsResponse.ResolverSummary();
        boolean windowData = false;
        for (SimpleBucket bucket : current.buckets) {
            NameServerStats stats = bucket.stats.get(ns);
            Map<String, Object> point = pointFromBucket(bucket, stats);
            series.points.add(point);
            if (stats != null) {
                summary.valid += stats.getValid();
                summary.invalid += stats.getInvalid();
                summary.timeout += stats.getTimeout();
                summary.error += stats.getError();
                if (stats.getValid() + stats.getInvalid() + stats.getTimeout() + stats.getError() > 0) {
                    windowData = true;
                }
            }
        }
        capPoints(series.points);
        summary.total = summary.valid + summary.invalid + summary.timeout + summary.error;
        data.total = summary.total;
        data.timeout = summary.timeout;

        // Latency and rating from the aggregate resolver call when the window ends at now.
        boolean aggregateApplied = false;
        if (windowData && toCloseToNow(context.getTo(), clock.instant(), bucketSeconds)) {
            try {
                ResolverStats aggregate = dnsStatisticsService.getResolverStatistics(resolver, context.getFrom());
                if (aggregate != null && aggregate.getNameServerStats() != null) {
                    for (NameServerStats stats : aggregate.getNameServerStats()) {
                        if (ns.equals(stats.getNameServer())) {
                            summary.medianMs = stats.getResponseTimeMedian();
                            summary.averageMs = stats.getResponseTimeAverage();
                            summary.minMs = stats.getResponseTimeMin();
                            summary.maxMs = stats.getResponseTimeMax();
                            summary.rating = enumName(stats.getRating());
                            summary.reliabilityRating = enumName(stats.getReliabilityRating());
                            summary.responseTimeRating = enumName(stats.getResponseTimeRating());
                            aggregateApplied = true;
                            break;
                        }
                    }
                }
            } catch (RuntimeException ignored) {
                aggregateApplied = false;
            }
        }

        if (windowData) {
            if (aggregateApplied) {
                summary.status = SOURCE_MEASURED;
                data.status = SOURCE_MEASURED;
            } else {
                summary.status = SOURCE_PARTIAL;
                summary.reason = REASON_NO_TIME_RESOLUTION;
                data.status = SOURCE_PARTIAL;
                data.reason = REASON_NO_TIME_RESOLUTION;
            }
        } else {
            summary.status = SOURCE_MISSING;
            summary.reason = REASON_NO_DATA;
            data.status = SOURCE_MISSING;
            data.reason = REASON_NO_DATA;
        }
        data.summary = summary;
        series.status = data.status;
        series.reason = data.reason;

        // Comparison series and summary
        DnsResponse.ComparisonSummary comparison = new DnsResponse.ComparisonSummary();
        comparison.compareFrom = iso(context.getCompareFrom());
        comparison.compareTo = iso(context.getCompareTo());
        if (context.getCompareFrom() == null || context.getCompareTo() == null) {
            comparison.status = "unavailable";
            comparison.reason = REASON_NO_COMPARISON;
            series.compareStatus = "unavailable";
            series.compareReason = REASON_NO_COMPARISON;
        } else if (compare == null || !compare.ok) {
            comparison.status = "unavailable";
            comparison.reason = compare != null ? compare.reason : REASON_SOURCE_UNAVAILABLE;
            series.compareStatus = comparison.status;
            series.compareReason = comparison.reason;
        } else {
            DnsResponse.ResolverSummary compareSummary = new DnsResponse.ResolverSummary();
            for (SimpleBucket bucket : compare.buckets) {
                NameServerStats stats = bucket.stats.get(ns);
                series.comparePoints.add(pointFromBucket(bucket, stats));
                if (stats != null) {
                    compareSummary.valid += stats.getValid();
                    compareSummary.invalid += stats.getInvalid();
                    compareSummary.timeout += stats.getTimeout();
                    compareSummary.error += stats.getError();
                }
            }
            capPoints(series.comparePoints);
            compareSummary.total = compareSummary.valid + compareSummary.invalid + compareSummary.timeout + compareSummary.error;
            compareSummary.status = compareSummary.total > 0 ? SOURCE_MEASURED : SOURCE_MISSING;
            compareSummary.reason = compareSummary.total > 0 ? null : REASON_NO_DATA;
            data.compareTotal = compareSummary.total;
            data.compareTimeout = compareSummary.timeout;
            comparison.summary = compareSummary;
            if (compareSummary.total > 0 && windowData) {
                comparison.status = "ok";
            } else {
                comparison.status = "insufficientData";
                comparison.reason = REASON_NO_DATA;
            }
            series.compareStatus = comparison.status;
            series.compareReason = comparison.reason;
        }
        data.comparison = comparison;
        DnsResponse.CompareSeries compareSeries = new DnsResponse.CompareSeries();
        compareSeries.id = "dns.compare." + sanitizeId(resolver) + "." + sanitizeId(ns);
        compareSeries.windowSeriesId = series.id;
        compareSeries.resolver = resolver;
        compareSeries.nameServer = ns;
        compareSeries.unit = "count";
        compareSeries.scope = "compare";
        compareSeries.status = series.compareStatus;
        compareSeries.reason = series.compareReason;
        compareSeries.from = iso(context.getCompareFrom());
        compareSeries.to = iso(context.getCompareTo());
        compareSeries.captureStart = iso(context.getCaptureStart());
        compareSeries.resolutionSeconds = bucketSeconds;
        for (Map<String, Object> point : series.comparePoints) {
            compareSeries.points.add(new LinkedHashMap<>(point));
        }
        data.compareSeries = compareSeries;
        if (outCompareSeries != null) {
            outCompareSeries.add(compareSeries);
        }
        return data;
    }

    private Map<String, Object> pointFromBucket(SimpleBucket bucket, NameServerStats stats) {
        Map<String, Object> point = new LinkedHashMap<>();
        point.put("from", iso(bucket.from));
        point.put("to", iso(bucket.to));
        if (stats == null) {
            point.put("valid", 0);
            point.put("invalid", 0);
            point.put("timeout", 0);
            point.put("error", 0);
            point.put("total", 0);
            point.put("timeoutRatePercent", null);
            point.put("medianMs", null);
            point.put("averageMs", null);
            point.put("minMs", null);
            point.put("maxMs", null);
            point.put("rating", null);
            point.put("reliabilityRating", null);
            point.put("responseTimeRating", null);
            point.put("noData", true);
        } else {
            long total = (long) stats.getValid() + stats.getInvalid() + stats.getTimeout() + stats.getError();
            point.put("valid", stats.getValid());
            point.put("invalid", stats.getInvalid());
            point.put("timeout", stats.getTimeout());
            point.put("error", stats.getError());
            point.put("total", total);
            point.put("timeoutRatePercent", total > 0 ? round2(stats.getTimeout() * 100.0 / total) : null);
            if (bucket.clipped) {
                // Counts are exact for the clipped interval (aggregate difference), but
                // latency/rating percentiles cannot be derived for the partial tail.
                point.put("medianMs", null);
                point.put("averageMs", null);
                point.put("minMs", null);
                point.put("maxMs", null);
                point.put("rating", null);
                point.put("reliabilityRating", null);
                point.put("responseTimeRating", null);
            } else {
                point.put("medianMs", stats.getResponseTimeMedian());
                point.put("averageMs", stats.getResponseTimeAverage());
                point.put("minMs", stats.getResponseTimeMin());
                point.put("maxMs", stats.getResponseTimeMax());
                point.put("rating", enumName(stats.getRating()));
                point.put("reliabilityRating", enumName(stats.getReliabilityRating()));
                point.put("responseTimeRating", enumName(stats.getResponseTimeRating()));
            }
            point.put("noData", false);
        }
        return point;
    }

    private DnsBucketFetch fetchDnsBuckets(String resolver, Instant start, Instant end,
                                           long bucketSeconds, Instant now) {
        DnsBucketFetch fetch = new DnsBucketFetch();
        if (start == null || end == null || !start.isBefore(end)) {
            fetch.ok = false;
            fetch.status = SOURCE_MISSING;
            fetch.reason = REASON_NO_DATA;
            return fetch;
        }
        if (dnsStatisticsService == null) {
            fetch.ok = false;
            fetch.status = SOURCE_MISSING;
            fetch.reason = REASON_SOURCE_UNAVAILABLE;
            return fetch;
        }
        long span = bucketCount(start, now, bucketSeconds);
        if (span > MAX_SOURCE_BUCKETS) {
            fetch.ok = false;
            fetch.status = SOURCE_PARTIAL;
            fetch.reason = REASON_NO_TIME_RESOLUTION;
            return fetch;
        }
        try {
            List<ResolverStats> stats = dnsStatisticsService.getResolverStatistics(
                    resolver, start, bucketSeconds, ChronoUnit.SECONDS);
            if (stats == null) {
                fetch.ok = true;
                return fetch;
            }
            Map<String, int[]> completeCounts = new LinkedHashMap<>();
            for (ResolverStats bucketStats : stats) {
                if (bucketStats == null || bucketStats.getFrom() == null || bucketStats.getTo() == null) {
                    continue;
                }
                if (!bucketStats.getFrom().isBefore(end)) {
                    break;
                }
                if (!bucketStats.getTo().isAfter(start)) {
                    continue;
                }
                if (!bucketStats.getTo().isAfter(end)) {
                    SimpleBucket bucket = new SimpleBucket();
                    bucket.from = bucketStats.getFrom();
                    bucket.to = bucketStats.getTo();
                    addNameServerStats(bucket, bucketStats);
                    fetch.buckets.add(bucket);
                    addBucketCounts(completeCounts, bucket.stats);
                    continue;
                }
                // The final bucket crosses the requested window end (e.g. an explicit
                // coarse unit or an unaligned custom range). Never return its end label
                // beyond the window or its contaminated counts. Derive exact counts for
                // the clipped tail from aggregate-difference counts; if unavailable,
                // mark the source partial/no_time_resolution instead of fabricating.
                Map<String, int[]> windowCounts = exactResolverCounts(resolver, start, end);
                if (windowCounts == null) {
                    fetch.ok = false;
                    fetch.status = SOURCE_PARTIAL;
                    fetch.reason = REASON_NO_TIME_RESOLUTION;
                    fetch.buckets.clear();
                    return fetch;
                }
                SimpleBucket clipped = new SimpleBucket();
                clipped.from = bucketStats.getFrom();
                clipped.to = end;
                clipped.clipped = true;
                for (Map.Entry<String, int[]> entry : windowCounts.entrySet()) {
                    int[] total = entry.getValue();
                    int[] done = completeCounts.getOrDefault(entry.getKey(), new int[4]);
                    int valid = Math.max(0, total[0] - done[0]);
                    int invalid = Math.max(0, total[1] - done[1]);
                    int timeout = Math.max(0, total[2] - done[2]);
                    int error = Math.max(0, total[3] - done[3]);
                    if (valid + invalid + timeout + error > 0) {
                        clipped.stats.put(entry.getKey(), new NameServerStats(entry.getKey(),
                                valid, invalid, error, timeout, 0L, 0L, 0L, 0L, null, null, null));
                    }
                }
                fetch.buckets.add(clipped);
                break;
            }
            fetch.ok = true;
        } catch (RuntimeException e) {
            fetch.ok = false;
            fetch.status = SOURCE_MISSING;
            fetch.reason = REASON_SOURCE_UNAVAILABLE;
        }
        return fetch;
    }

    private static void addNameServerStats(SimpleBucket bucket, ResolverStats bucketStats) {
        if (bucketStats.getNameServerStats() == null) {
            return;
        }
        for (NameServerStats nsStats : bucketStats.getNameServerStats()) {
            if (nsStats != null && nsStats.getNameServer() != null) {
                bucket.stats.put(nsStats.getNameServer(), nsStats);
            }
        }
    }

    private static void addBucketCounts(Map<String, int[]> counts, Map<String, NameServerStats> stats) {
        for (Map.Entry<String, NameServerStats> entry : stats.entrySet()) {
            NameServerStats nsStats = entry.getValue();
            if (nsStats == null) {
                continue;
            }
            int[] c = counts.computeIfAbsent(entry.getKey(), k -> new int[4]);
            c[0] += nsStats.getValid();
            c[1] += nsStats.getInvalid();
            c[2] += nsStats.getTimeout();
            c[3] += nsStats.getError();
        }
    }

    private Map<String, int[]> exactResolverCounts(String resolver, Instant start, Instant end) {
        if (dnsStatisticsService == null) {
            return null;
        }
        try {
            ResolverStats fromAggregate = dnsStatisticsService.getResolverStatistics(resolver, start);
            ResolverStats toAggregate = dnsStatisticsService.getResolverStatistics(resolver, end);
            if (fromAggregate == null || toAggregate == null) {
                return null;
            }
            Map<String, int[]> result = new LinkedHashMap<>();
            Map<String, int[]> startCounts = collectNameServerCounts(fromAggregate);
            Map<String, int[]> endCounts = collectNameServerCounts(toAggregate);
            for (Map.Entry<String, int[]> entry : startCounts.entrySet()) {
                int[] startValues = entry.getValue();
                int[] endValues = endCounts.getOrDefault(entry.getKey(), new int[4]);
                int[] c = new int[4];
                for (int i = 0; i < 4; i++) {
                    c[i] = Math.max(0, startValues[i] - endValues[i]);
                }
                result.put(entry.getKey(), c);
            }
            return result;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Map<String, int[]> collectNameServerCounts(ResolverStats stats) {
        Map<String, int[]> result = new LinkedHashMap<>();
        if (stats == null || stats.getNameServerStats() == null) {
            return result;
        }
        for (NameServerStats nsStats : stats.getNameServerStats()) {
            if (nsStats == null || nsStats.getNameServer() == null) {
                continue;
            }
            int[] c = result.computeIfAbsent(nsStats.getNameServer(), k -> new int[4]);
            c[0] += nsStats.getValid();
            c[1] += nsStats.getInvalid();
            c[2] += nsStats.getTimeout();
            c[3] += nsStats.getError();
        }
        return result;
    }

    private static void collectNameServers(DnsBucketFetch fetch, Set<String> names) {
        if (fetch == null || !fetch.ok) {
            return;
        }
        for (SimpleBucket bucket : fetch.buckets) {
            names.addAll(bucket.stats.keySet());
        }
    }

    // ------------------------------------------------------------------
    // Firewall
    // ------------------------------------------------------------------

    private FirewallResponse buildFirewall(Map<String, String> query) {
        AnalysisContext context = resolveContext(query);
        FirewallResponse response = new FirewallResponse();
        List<AnalysisSource> sources = new ArrayList<>();
        Instant captureStart = context.getCaptureStart();
        boolean deviceFilter = context.getDeviceId() != null;
        List<Device> selected = selectedDevices(context.getDeviceId());
        List<IpAddress> ips = deviceFilter ? ipsOf(selected) : null;

        FilterWindow window = fetchFilterWindow(context.getFrom(), context.getTo(), ips, !deviceFilter, captureStart);
        FilterWindow compareWindow = context.getCompareFrom() != null
                ? fetchFilterWindow(context.getCompareFrom(), context.getCompareTo(), ips, !deviceFilter, captureStart)
                : null;

        response.totals.queries = window.queries;
        response.totals.blocked = window.blocked;
        response.totals.allowed = window.allowed;
        response.totals.status = window.status;
        response.totals.reason = window.reason;
        response.totals.captureStart = iso(captureStart);
        response.totals.source = "filter.statistics";
        response.comparison = compare(context, window.queries, compareWindow != null ? compareWindow.queries : null,
                window.hasData(), compareWindow != null && compareWindow.hasData());
        sources.add(new AnalysisSource("filter.statistics", window.status, window.reason, captureStart));

        response.series.add(filterSeries(window, "firewall.queries",
                "ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.SERIES.QUERIES", captureStart));

        RecorderAggregate recorder = aggregateRecorder(selected);
        DomainCountSummary domainSummary = summarizeDomainAggregates(recorder.domains);
        response.domains.allowed = domainSummary.allowed;
        response.domains.partiallyBlocked = domainSummary.partiallyBlocked;
        response.domains.blocked = domainSummary.blocked;
        response.domains.total = domainSummary.total;
        response.domains.dnsRequests = domainSummary.dnsRequests;
        response.domains.patternDecisions = domainSummary.patternDecisions;
        response.domains.recordingStart = iso(recorder.minStart);
        response.domains.recordingEnd = iso(recorder.maxEnd);
        if (recorder.failed) {
            response.domains.status = SOURCE_MISSING;
            response.domains.reason = REASON_SOURCE_UNAVAILABLE;
        } else if (recorder.domains.isEmpty()) {
            response.domains.status = SOURCE_MISSING;
            response.domains.reason = REASON_NO_DATA;
        } else {
            response.domains.status = SOURCE_PARTIAL;
            response.domains.reason = REASON_NO_TIME_RESOLUTION;
        }

        TopDomainSummary topSummary = buildTopDomains(recorder.domains, response.topDomains);
        response.totalDomains = topSummary.total;
        response.topDomainsTruncated = topSummary.truncated;

        response.recording.start = iso(recorder.minStart);
        response.recording.end = iso(recorder.maxEnd);
        response.recording.captureStart = iso(captureStart);
        if (selected.isEmpty()) {
            response.recording.enabled = null;
        } else {
            response.recording.enabled = selected.stream().allMatch(Device::isDomainRecordingEnabled);
        }
        if (recorder.failed) {
            response.recording.status = SOURCE_MISSING;
            response.recording.reason = REASON_SOURCE_UNAVAILABLE;
        } else if (recorder.minStart == null && recorder.maxEnd == null) {
            response.recording.status = SOURCE_MISSING;
            response.recording.reason = REASON_NO_DATA;
        } else if (recorder.minStart == null || recorder.maxEnd == null) {
            response.recording.status = SOURCE_PARTIAL;
            response.recording.reason = REASON_MISSING_TIMESTAMPS;
        } else {
            response.recording.status = SOURCE_MEASURED;
        }

        sources.add(new AnalysisSource("domain.recorder",
                recorder.failed ? SOURCE_MISSING : (recorder.domains.isEmpty() ? SOURCE_MISSING : SOURCE_PARTIAL),
                recorder.failed ? REASON_SOURCE_UNAVAILABLE
                        : (recorder.domains.isEmpty() ? REASON_NO_DATA : REASON_NO_TIME_RESOLUTION),
                recorder.minStart != null ? recorder.minStart : captureStart));

        response.windowDomains = buildWindowDomains(context, selected, captureStart);
        Instant windowDomainsCapture = response.windowDomains.coveredFrom != null
                ? Instant.parse(response.windowDomains.coveredFrom) : captureStart;
        sources.add(new AnalysisSource("domain.recorder.window", response.windowDomains.status,
                response.windowDomains.reason, windowDomainsCapture));

        FilterTotalSnapshot filterTotals = filterTotalSinceBoot(context, deviceFilter, ips, captureStart, clock.instant());
        response.sinceBoot.addAll(filterTotals.items);
        sources.add(new AnalysisSource("filter.total", filterTotals.sourceStatus, filterTotals.sourceReason,
                filterTotals.sourceCaptureStart));
        String recordingReference = recorder.minStart != null ? iso(recorder.minStart) : iso(context.getBootTime());
        String recordingReferenceKind = recorder.minStart != null ? "recordingStart" : "boot";
        String recordingStatus = recorder.minStart != null ? SOURCE_PARTIAL : SOURCE_MISSING;
        String recordingReason = recorder.minStart != null ? REASON_NO_TIME_RESOLUTION : (recorder.minStart == null ? REASON_NO_DATA : null);
        addSinceBoot(response.sinceBoot, "firewall.recording.dnsRequests", domainSummary.dnsRequests, "count",
                recordingReference, recordingReferenceKind, recordingStatus, recordingReason);
        addSinceBoot(response.sinceBoot, "firewall.recording.patternDecisions", domainSummary.patternDecisions, "count",
                recordingReference, recordingReferenceKind, recordingStatus, recordingReason);
        addSinceBoot(response.sinceBoot, "firewall.recording.blockedDomains", domainSummary.blocked, "count",
                recordingReference, recordingReferenceKind, recordingStatus, recordingReason);
        addSinceBoot(response.sinceBoot, "firewall.recording.partiallyBlockedDomains", domainSummary.partiallyBlocked, "count",
                recordingReference, recordingReferenceKind, recordingStatus, recordingReason);

        StatisticsEnvelope.DeviceFilterInfo filterInfo = deviceFilterInfo(context, true, true, false, null);
        if (deviceFilter && filterTotals.unfilteredGlobal) {
            filterInfo.partial = true;
            filterInfo.precision = "partial";
            filterInfo.reason = REASON_DEVICE_FILTER_PARTIAL;
            filterInfo.unfilteredFields = filterTotals.unfilteredFields;
        }
        finishEnvelope(response, context, sources, filterInfo);
        return response;
    }

    // ------------------------------------------------------------------
    // HTTPS
    // ------------------------------------------------------------------

    private HttpsResponse buildHttps(Map<String, String> query) {
        AnalysisContext context = resolveContext(query);
        HttpsResponse response = new HttpsResponse();
        List<AnalysisSource> sources = new ArrayList<>();
        Instant captureStart = context.getCaptureStart();
        boolean deviceFilter = context.getDeviceId() != null;
        List<Device> selected = selectedDevices(context.getDeviceId());

        Boolean recordingEnabled = null;
        boolean recordingFailed = false;
        try {
            recordingEnabled = squidWarningService != null ? squidWarningService.isEnabled() : null;
        } catch (RuntimeException e) {
            recordingFailed = true;
        }
        response.recording.enabled = recordingEnabled;
        response.recording.snapshotOnly = true;
        if (recordingFailed || recordingEnabled == null) {
            response.recording.status = SOURCE_MISSING;
            response.recording.reason = REASON_SOURCE_UNAVAILABLE;
        } else {
            response.recording.status = SOURCE_MEASURED;
        }
        sources.add(new AnalysisSource("ssl.recording", response.recording.status, response.recording.reason, null));

        SslAggregate ssl = aggregateSsl(context, deviceFilter, selected, clock.instant());
        response.windowErrorCount = ssl.windowErrors;
        response.totalFailures = ssl.windowErrors;
        response.failures = ssl.failures;
        response.failuresTruncated = ssl.failuresTruncated;
        response.categories = ssl.categories;
        response.untimedConnections = ssl.untimedConnections;
        response.apps = ssl.apps;
        response.comparison = compare(context, ssl.failed ? null : (Object) ssl.windowErrors,
                ssl.compareFailed ? null : (Object) ssl.compareErrors,
                ssl.windowErrors > 0, ssl.compareErrors > 0);
        response.captureStart = iso(ssl.captureStart != null ? ssl.captureStart : captureStart);
        response.series.add(buildHttpsFailureSeries(context, ssl, effectiveBucketSeconds(context),
                response.comparison));
        if (ssl.untimedConnections > 0) {
            HttpsResponse.SnapshotField field = new HttpsResponse.SnapshotField();
            field.id = "ssl.failures.untimed";
            field.reason = REASON_MISSING_TIMESTAMPS;
            response.snapshotOnlyFields.add(field);
        }
        if (ssl.occurrencesTruncated) {
            HttpsResponse.SnapshotField field = new HttpsResponse.SnapshotField();
            field.id = "ssl.failures.occurrences";
            field.reason = REASON_OCCURRENCES_TRUNCATED;
            response.snapshotOnlyFields.add(field);
        }
        sources.add(new AnalysisSource("ssl.failures", ssl.sourceStatus, ssl.sourceReason,
                ssl.captureStart != null ? ssl.captureStart : captureStart));
        sources.add(new AnalysisSource("ssl.apps", ssl.appsStatus, ssl.appsReason, captureStart));
        response.links.add(new StatisticsEnvelope.LinkHint("sslFails", "sslFails",
                "ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.LINK.SSL_FAILS", null));
        response.links.add(new StatisticsEnvelope.LinkHint("sslExceptions", "sslExceptions",
                "ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.LINK.SSL_EXCEPTIONS", null));

        StatisticsEnvelope.DeviceFilterInfo filterInfo = deviceFilter
                ? deviceFilterInfo(context, true, true, true, REASON_DEVICE_FILTER_PARTIAL)
                : deviceFilterInfo(context, true, true, false, null);
        if (deviceFilter) {
            filterInfo.precision = "partial";
        }
        finishEnvelope(response, context, sources, filterInfo);
        return response;
    }

    private StatisticsEnvelope.Series buildHttpsFailureSeries(AnalysisContext context, SslAggregate ssl,
                                                                 long bucketSeconds,
                                                                 StatisticsEnvelope.Comparison comparison) {
        StatisticsEnvelope.Series series = new StatisticsEnvelope.Series();
        series.id = "https.failures";
        series.unit = "count";
        series.scope = AnalysisContext.SCOPE_WINDOW;
        series.captureStart = iso(ssl.captureStart != null ? ssl.captureStart : context.getCaptureStart());
        series.resolutionSeconds = bucketSeconds;
        if (ssl.failed) {
            series.status = SOURCE_MISSING;
            series.reason = REASON_SOURCE_UNAVAILABLE;
        } else {
            series.status = ssl.sourceStatus;
            series.reason = ssl.sourceReason;
            series.points = bucketHttpsOccurrences(context.getFrom(), context.getTo(), bucketSeconds,
                    ssl.windowTimedOccurrences);
        }
        if (context.getCompareFrom() == null || context.getCompareTo() == null) {
            series.compareStatus = "unavailable";
            series.compareReason = REASON_NO_COMPARISON;
        } else if (ssl.failed || ssl.compareFailed) {
            series.compareStatus = "unavailable";
            series.compareReason = REASON_SOURCE_UNAVAILABLE;
        } else {
            series.comparePoints = bucketHttpsOccurrences(context.getCompareFrom(), context.getCompareTo(),
                    bucketSeconds, ssl.compareTimedOccurrences);
            series.compareStatus = comparison != null ? comparison.status : "insufficientData";
            series.compareReason = comparison != null ? comparison.reason : REASON_NO_DATA;
        }
        return series;
    }

    private static List<Map<String, Object>> bucketHttpsOccurrences(Instant from, Instant to, long bucketSeconds,
                                                                      List<TimedFailureOccurrence> occurrences) {
        List<Map<String, Object>> points = new ArrayList<>();
        if (from == null || to == null || !from.isBefore(to)) {
            return points;
        }
        long step = Math.max(1L, bucketSeconds);
        long stepMillis = step * 1000L;
        long rangeMillis = Duration.between(from, to).toMillis();
        if (rangeMillis <= 0) {
            return points;
        }
        long bucketCount = (rangeMillis + stepMillis - 1) / stepMillis;
        int count = (int) Math.min(MAX_POINTS, bucketCount);
        if (count <= 0) {
            return points;
        }
        long[] totals = new long[count];
        long[] certErrors = new long[count];
        long[] tlsResets = new long[count];
        long[] others = new long[count];
        if (occurrences != null) {
            for (TimedFailureOccurrence occurrence : occurrences) {
                if (occurrence == null || occurrence.at == null
                        || occurrence.at.isBefore(from) || !occurrence.at.isBefore(to)) {
                    continue;
                }
                long offsetMillis = Duration.between(from, occurrence.at).toMillis();
                int index = (int) (Math.max(0L, offsetMillis) / stepMillis);
                if (index >= count) {
                    continue;
                }
                totals[index]++;
                if (occurrence.categories != null) {
                    for (String category : occurrence.categories) {
                        if (AutoTrustAppService.CATEGORY_CERT_ERROR.equals(category)) {
                            certErrors[index]++;
                        } else if (AutoTrustAppService.CATEGORY_TLS_RESET.equals(category)) {
                            tlsResets[index]++;
                        } else {
                            others[index]++;
                        }
                    }
                }
            }
        }
        for (int i = 0; i < count; i++) {
            Instant cursor = from.plusSeconds(step * i);
            Instant next = from.plusSeconds(step * (i + 1L));
            if (next.isAfter(to)) {
                next = to;
            }
            if (!cursor.isBefore(next)) {
                break;
            }
            Map<String, Object> point = new LinkedHashMap<>();
            point.put("from", iso(cursor));
            point.put("to", iso(next));
            point.put("count", totals[i]);
            point.put("certError", certErrors[i]);
            point.put("tlsReset", tlsResets[i]);
            point.put("other", others[i]);
            points.add(point);
        }
        return points;
    }

    private SslAggregate aggregateSsl(AnalysisContext context, boolean deviceFilter,
                                      List<Device> selected, Instant now) {
        SslAggregate aggregate = new SslAggregate();
        List<FailedConnection> connections;
        try {
            connections = squidWarningService != null ? squidWarningService.updatedFailedConnections() : null;
            if (connections == null) {
                connections = Collections.emptyList();
            }
        } catch (RuntimeException e) {
            aggregate.failed = true;
            aggregate.compareFailed = true;
            aggregate.sourceStatus = SOURCE_MISSING;
            aggregate.sourceReason = REASON_SOURCE_UNAVAILABLE;
            aggregate.appsStatus = SOURCE_MISSING;
            aggregate.appsReason = REASON_SOURCE_UNAVAILABLE;
            return aggregate;
        }
        String requestedDevice = context.getDeviceId();
        Set<String> selectedDeviceIds = new HashSet<>();
        if (requestedDevice != null) {
            selectedDeviceIds.add(requestedDevice);
        }
        long untimed = 0;
        boolean truncated = false;
        Map<String, Long> categoryCounts = new LinkedHashMap<>();
        categoryCounts.put(AutoTrustAppService.CATEGORY_CERT_ERROR, 0L);
        categoryCounts.put(AutoTrustAppService.CATEGORY_TLS_RESET, 0L);
        categoryCounts.put(AutoTrustAppService.CATEGORY_OTHER, 0L);
        Instant earliest = null;

        List<MatchedFailure> matched = new ArrayList<>();
        for (FailedConnection connection : connections) {
            if (connection == null) {
                continue;
            }
            if (requestedDevice != null) {
                List<String> ids = connection.getDeviceIds();
                if (ids == null || !ids.contains(requestedDevice)) {
                    continue;
                }
            }
            List<Instant> occurrences = connection.getOccurrences();
            boolean hasTimestamps = (occurrences != null && !occurrences.isEmpty()) || connection.getLastOccurrence() != null;
            if (!hasTimestamps) {
                untimed++;
                continue;
            }
            List<Instant> windowInstants = occurrenceInstantsInWindow(connection, context.getFrom(), context.getTo());
            List<Instant> compareInstants = context.getCompareFrom() != null && context.getCompareTo() != null
                    ? occurrenceInstantsInWindow(connection, context.getCompareFrom(), context.getCompareTo())
                    : Collections.emptyList();
            long windowCount = windowInstants.size();
            long compareCount = compareInstants.size();
            aggregate.compareErrors += compareCount;
            List<String> categories = AutoTrustAppService.errorCategories(connection.getErrors());
            if (categories.isEmpty()) {
                categories = Collections.singletonList(AutoTrustAppService.CATEGORY_OTHER);
            }
            for (Instant instant : windowInstants) {
                aggregate.windowTimedOccurrences.add(new TimedFailureOccurrence(instant, categories));
            }
            for (Instant instant : compareInstants) {
                aggregate.compareTimedOccurrences.add(new TimedFailureOccurrence(instant, categories));
            }
            if (windowCount == 0) {
                continue;
            }
            if (connection.getTotalCount() > (occurrences == null ? 0 : occurrences.size())) {
                truncated = true;
            }
            for (String category : categories) {
                categoryCounts.merge(category, windowCount, Long::sum);
            }
            Instant first = firstOccurrenceInWindow(connection, context.getFrom(), context.getTo());
            if (first != null && (earliest == null || first.isBefore(earliest))) {
                earliest = first;
            }
            MatchedFailure mf = new MatchedFailure();
            mf.connection = connection;
            mf.windowCount = windowCount;
            mf.compareCount = compareCount;
            mf.categories = categories;
            matched.add(mf);
            aggregate.windowErrors += windowCount;
        }
        aggregate.occurrencesTruncated = truncated;
        aggregate.untimedConnections = untimed;
        aggregate.captureStart = earliest;

        // Failures list (one entry per domain)
        List<HttpsResponse.FailureEntry> entries = new ArrayList<>();
        for (MatchedFailure mf : matched) {
            List<String> domains = mf.connection.getDomains();
            if (domains == null || domains.isEmpty()) {
                domains = Collections.singletonList("");
            }
            for (String domain : domains) {
                HttpsResponse.FailureEntry entry = new HttpsResponse.FailureEntry();
                entry.domain = truncate(domain, 255);
                entry.domains = cappedStrings(mf.connection.getDomains(), 16, 255);
                entry.deviceIds = cappedStrings(mf.connection.getDeviceIds(), 32, 128);
                entry.categories = new ArrayList<>(mf.categories);
                entry.occurrences = mf.windowCount;
                entry.firstOccurrence = iso(firstOccurrenceInWindow(mf.connection, context.getFrom(), context.getTo()));
                entry.lastOccurrence = iso(lastOccurrenceInWindow(mf.connection, context.getFrom(), context.getTo()));
                entry.totalKnown = mf.connection.getTotalCount();
                entry.truncated = mf.connection.getTotalCount() > (mf.connection.getOccurrences() == null ? 0 : mf.connection.getOccurrences().size());
                entry.status = entry.truncated ? SOURCE_PARTIAL : SOURCE_MEASURED;
                entry.reason = entry.truncated ? REASON_OCCURRENCES_TRUNCATED : null;
                entries.add(entry);
            }
        }
        entries.sort(Comparator.comparingLong((HttpsResponse.FailureEntry e) -> e.occurrences).reversed()
                .thenComparing(e -> e.domain, Comparator.nullsLast(String::compareTo)));
        if (entries.size() > MAX_FAILURES) {
            entries = new ArrayList<>(entries.subList(0, MAX_FAILURES));
            aggregate.failuresTruncated = true;
        }
        aggregate.failures = entries;

        HttpsResponse.CategoryCount cert = new HttpsResponse.CategoryCount();
        cert.id = AutoTrustAppService.CATEGORY_CERT_ERROR;
        cert.count = categoryCounts.getOrDefault(AutoTrustAppService.CATEGORY_CERT_ERROR, 0L);
        HttpsResponse.CategoryCount reset = new HttpsResponse.CategoryCount();
        reset.id = AutoTrustAppService.CATEGORY_TLS_RESET;
        reset.count = categoryCounts.getOrDefault(AutoTrustAppService.CATEGORY_TLS_RESET, 0L);
        HttpsResponse.CategoryCount other = new HttpsResponse.CategoryCount();
        other.id = AutoTrustAppService.CATEGORY_OTHER;
        other.count = categoryCounts.getOrDefault(AutoTrustAppService.CATEGORY_OTHER, 0L);
        aggregate.categories = List.of(cert, reset, other);

        // Apps mapped via existing app-module definitions
        try {
            List<AppWhitelistModule> modules = appModuleService != null ? appModuleService.getAll() : null;
            if (modules != null) {
                List<HttpsResponse.AppEntry> apps = new ArrayList<>();
                for (AppWhitelistModule module : modules) {
                    if (module == null || module.getId() == null || module.getName() == null) {
                        continue;
                    }
                    List<String> moduleDomains = module.getWhitelistedDomains();
                    if (moduleDomains == null || moduleDomains.isEmpty()) {
                        continue;
                    }
                    Set<String> matchedDomains = new LinkedHashSet<>();
                    Set<String> matchedCategories = new LinkedHashSet<>();
                    long occurrences = 0;
                    for (MatchedFailure mf : matched) {
                        boolean match = false;
                        if (mf.connection.getDomains() != null) {
                            for (String domain : mf.connection.getDomains()) {
                                if (domain == null) {
                                    continue;
                                }
                                for (String whitelisted : moduleDomains) {
                                    if (whitelisted != null && UrlUtils.isSameDomain(whitelisted, domain)) {
                                        match = true;
                                        break;
                                    }
                                }
                                if (match) {
                                    matchedDomains.add(truncate(domain, 255));
                                }
                            }
                        }
                        if (match) {
                            occurrences += mf.windowCount;
                            matchedCategories.addAll(mf.categories);
                        }
                    }
                    if (!matchedDomains.isEmpty()) {
                        HttpsResponse.AppEntry app = new HttpsResponse.AppEntry();
                        app.id = module.getId();
                        app.name = truncate(module.getName(), 200);
                        app.domains = new ArrayList<>(matchedDomains).subList(0, Math.min(20, matchedDomains.size()));
                        app.categories = new ArrayList<>(matchedCategories);
                        app.occurrences = occurrences;
                        app.status = SOURCE_MEASURED;
                        apps.add(app);
                    }
                }
                apps.sort(Comparator.comparingLong((HttpsResponse.AppEntry a) -> a.occurrences).reversed()
                        .thenComparing(a -> a.name, Comparator.nullsLast(String::compareTo)));
                if (apps.size() > MAX_APPS) {
                    apps = new ArrayList<>(apps.subList(0, MAX_APPS));
                }
                aggregate.apps = apps;
                aggregate.appsStatus = deviceFilter ? SOURCE_PARTIAL : SOURCE_MEASURED;
                aggregate.appsReason = deviceFilter ? REASON_DEVICE_FILTER_PARTIAL : null;
            } else {
                aggregate.appsStatus = SOURCE_MISSING;
                aggregate.appsReason = REASON_NO_DATA;
            }
        } catch (RuntimeException e) {
            aggregate.appsStatus = SOURCE_MISSING;
            aggregate.appsReason = REASON_SOURCE_UNAVAILABLE;
        }

        if (requestedDevice != null) {
            aggregate.sourceStatus = SOURCE_PARTIAL;
            aggregate.sourceReason = REASON_DEVICE_FILTER_PARTIAL;
        } else if (untimed > 0) {
            aggregate.sourceStatus = SOURCE_PARTIAL;
            aggregate.sourceReason = REASON_MISSING_TIMESTAMPS;
        } else if (truncated) {
            aggregate.sourceStatus = SOURCE_PARTIAL;
            aggregate.sourceReason = REASON_OCCURRENCES_TRUNCATED;
        } else {
            aggregate.sourceStatus = SOURCE_MEASURED;
            aggregate.sourceReason = null;
        }
        return aggregate;
    }

    // ------------------------------------------------------------------
    // VPN / Tor
    // ------------------------------------------------------------------

    private VpnTorResponse buildVpnTor(Map<String, String> query) {
        AnalysisContext context = resolveContext(query);
        VpnTorResponse response = new VpnTorResponse();
        List<AnalysisSource> sources = new ArrayList<>();
        Instant captureStart = context.getCaptureStart();
        boolean deviceFilter = context.getDeviceId() != null;
        List<Device> allDevices = allDevices();
        List<Device> selected = selectedDevices(context.getDeviceId());

        TorSnapshot tor = torSnapshot(allDevices, deviceFilter);
        response.tor.state = tor.state;
        response.tor.controlConnectionAvailable = tor.controlConnectionAvailable;
        response.tor.enabled = tor.enabled;
        response.tor.routedDeviceCount = tor.routedDeviceCount;
        response.tor.exitNodeCountries = tor.exitNodeCountries;
        response.tor.status = tor.status;
        response.tor.reason = tor.reason;
        for (String field : List.of("tor.bootstrap", "tor.exit", "tor.latency", "tor.lastDisturbance", "tor.dnsPathDetail")) {
            VpnTorResponse.MissingField missing = new VpnTorResponse.MissingField();
            missing.id = field;
            missing.status = SOURCE_MISSING;
            missing.reason = deviceFilter && "tor.dnsPathDetail".equals(field) ? REASON_UNSUPPORTED_DEVICE_FILTER : REASON_NOT_INSTRUMENTED;
            response.tor.missing.add(missing);
            response.missingData.add(missing);
        }
        sources.add(new AnalysisSource("tor.status", tor.status, tor.reason, captureStart));
        sources.add(new AnalysisSource("tor.telemetry", SOURCE_MISSING, REASON_NOT_INSTRUMENTED, null));

        for (Device device : selected) {
            boolean torFlag = device.isRoutedThroughTor();
            boolean torEffective = device.isUseAnonymizationService() && torFlag;
            Integer vpnProfileId = device.getUseVPNProfileID();
            boolean vpn = vpnProfileId != null;
            boolean vpnEffective = device.isUseAnonymizationService() && vpn;
            if (!torEffective && !vpnEffective) {
                continue;
            }
            if (response.routedDevices.size() >= MAX_DEVICES) {
                response.routedDevicesTruncated = true;
                break;
            }
            VpnTorResponse.RoutedDevice routed = new VpnTorResponse.RoutedDevice();
            routed.deviceId = device.getId();
            routed.name = deviceName(device);
            routed.enabled = device.isEnabled();
            routed.tor = torFlag;
            routed.torEffective = torEffective;
            routed.vpnProfileId = vpnProfileId;
            routed.vpn = vpn;
            routed.vpnEffective = vpnEffective;
            routed.dnsPath = torEffective ? "tor" : (vpnEffective ? "vpn" : "default");
            response.routedDevices.add(routed);
        }

        // VPN client profiles
        try {
            Collection<VpnProfile> profiles = openVpnService != null ? openVpnService.getVpnProfiles() : null;
            List<VpnProfile> sorted = new ArrayList<>();
            if (profiles != null) {
                for (VpnProfile profile : profiles) {
                    if (profile != null && !profile.isDeleted()) {
                        sorted.add(profile);
                    }
                }
            }
            sorted.sort(Comparator.comparing(VpnProfile::getId, Comparator.nullsLast(Integer::compareTo)));
            boolean profilesTruncated = sorted.size() > MAX_VPN_PROFILES;
            response.vpnProfilesTruncated = profilesTruncated;
            int count = Math.min(sorted.size(), MAX_VPN_PROFILES);
            boolean anyProfileError = false;
            for (int i = 0; i < count; i++) {
                VpnProfile profile = sorted.get(i);
                VpnTorResponse.VpnProfileEntry entry = new VpnTorResponse.VpnProfileEntry();
                entry.id = profile.getId();
                entry.name = truncate(profile.getName(), 200);
                entry.enabled = profile.isEnabled();
                entry.temporary = profile.isTemporary();
                try {
                    VpnStatus status = openVpnService.getStatus(profile);
                    if (status != null) {
                        entry.status = SOURCE_MEASURED;
                        entry.runtime.active = status.isActive();
                        entry.runtime.up = status.isUp();
                        entry.runtime.exitStatus = status.getExitStatus();
                        if (status.getDevices() != null) {
                            List<String> ids = new ArrayList<>(status.getDevices());
                            ids.sort(String::compareTo);
                            entry.runtime.devices = new ArrayList<>(ids.subList(0, Math.min(50, ids.size())));
                        }
                        if (status.isActive() && status.getDevices() != null && !status.getDevices().isEmpty()) {
                            VpnTorResponse.ActiveVpnRouting active = new VpnTorResponse.ActiveVpnRouting();
                            active.profileId = profile.getId();
                            active.name = entry.name;
                            active.up = status.isUp();
                            active.devices = new ArrayList<>(entry.runtime.devices);
                            response.activeVpnRouting.add(active);
                        }
                    } else {
                        entry.status = SOURCE_MISSING;
                        entry.reason = REASON_NO_DATA;
                    }
                } catch (RuntimeException e) {
                    anyProfileError = true;
                    entry.status = SOURCE_MISSING;
                    entry.reason = REASON_SOURCE_UNAVAILABLE;
                }
                response.vpnProfiles.add(entry);
            }
            sources.add(new AnalysisSource("vpn.profiles",
                    anyProfileError ? SOURCE_PARTIAL : (sorted.isEmpty() ? SOURCE_MEASURED : SOURCE_MEASURED),
                    anyProfileError ? REASON_PARTIAL_SOURCES : null, captureStart));

        } catch (RuntimeException e) {
            sources.add(new AnalysisSource("vpn.profiles", SOURCE_MISSING, REASON_SOURCE_UNAVAILABLE, captureStart));
        }

        // VPN server status
        try {
            VpnServerStatus status = openVpnServerService != null ? openVpnServerService.getOpenVpnServerStatus() : null;
            if (status == null) {
                response.vpnServer.status = SOURCE_MISSING;
                response.vpnServer.reason = REASON_NO_DATA;
            } else {
                response.vpnServer.status = SOURCE_MEASURED;
                response.vpnServer.running = status.isRunning();
                response.vpnServer.firstStart = status.isFirstStart();
                response.vpnServer.host = truncate(status.getHost(), 255);
                response.vpnServer.mappedPort = status.getMappedPort();
                response.vpnServer.externalAddressType = enumName(status.getExternalAddressType());
                response.vpnServer.portForwardingMode = enumName(status.getPortForwardingMode());
            }
        } catch (RuntimeException e) {
            response.vpnServer.status = SOURCE_MISSING;
            response.vpnServer.reason = REASON_SOURCE_UNAVAILABLE;
        }
        sources.add(new AnalysisSource("vpn.server", response.vpnServer.status, response.vpnServer.reason, captureStart));

        response.comparison = snapshotComparison(context);
        response.links.add(new StatisticsEnvelope.LinkHint("tor", "tor",
                "ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.LINK.TOR", null));
        response.links.add(new StatisticsEnvelope.LinkHint("torDoctor", "torDoctor",
                "ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.LINK.TOR_DOCTOR", null));
        response.links.add(new StatisticsEnvelope.LinkHint("vpnProfiles", "vpn",
                "ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.LINK.VPN", null));

        StatisticsEnvelope.DeviceFilterInfo filterInfo = deviceFilter
                ? deviceFilterInfo(context, true, true, true, REASON_DEVICE_FILTER_PARTIAL)
                : deviceFilterInfo(context, true, true, false, null);
        if (deviceFilter) {
            filterInfo.precision = "partial";
        }
        finishEnvelope(response, context, sources, filterInfo);
        return response;
    }

    private TorSnapshot torSnapshot(List<Device> allDevices, boolean deviceFilter) {
        TorSnapshot snapshot = new TorSnapshot();
        boolean anyTor = allDevices.stream()
                .anyMatch(d -> d.isUseAnonymizationService() && d.isRoutedThroughTor());
        snapshot.enabled = anyTor;
        snapshot.routedDeviceCount = (int) allDevices.stream()
                .filter(d -> d.isUseAnonymizationService() && d.isRoutedThroughTor()).count();
        Boolean control = null;
        try {
            if (torController != null) {
                control = torController.isControlConnectionAvailable();
                Set<String> countries = torController.getCurrentExitNodeCountries();
                if (countries != null) {
                    List<String> sorted = new ArrayList<>(countries);
                    sorted.sort(String::compareTo);
                    snapshot.exitNodeCountries = new ArrayList<>(sorted.subList(0, Math.min(MAX_EXIT_COUNTRIES, sorted.size())));
                }
            }
        } catch (RuntimeException e) {
            control = null;
        }
        snapshot.controlConnectionAvailable = control;
        if (control == null) {
            snapshot.state = "unknown";
            snapshot.status = SOURCE_MISSING;
            snapshot.reason = REASON_SOURCE_UNAVAILABLE;
        } else if (!anyTor) {
            snapshot.state = "inactive";
            snapshot.status = SOURCE_MEASURED;
        } else {
            snapshot.state = control ? "active" : "unreachable";
            snapshot.status = SOURCE_MEASURED;
        }
        return snapshot;
    }

    // ------------------------------------------------------------------
    // System
    // ------------------------------------------------------------------

    private SystemResponse buildSystem(Map<String, String> query) {
        AnalysisContext context = resolveContext(query);
        SystemResponse response = new SystemResponse();
        List<AnalysisSource> sources = new ArrayList<>();
        Instant captureStart = context.getCaptureStart();
        boolean deviceFilter = context.getDeviceId() != null;

        DeveloperSystemInfo info = null;
        boolean infoFailed = false;
        try {
            info = systemInfoSupplier.get();
        } catch (RuntimeException e) {
            infoFailed = true;
        }
        if (info == null) {
            response.system.status = SOURCE_MISSING;
            response.system.reason = infoFailed ? REASON_SOURCE_UNAVAILABLE : REASON_NO_DATA;
        } else {
            response.system.status = SOURCE_MEASURED;
            response.system.captureStart = iso(context.getBootTime());
            response.system.uptimeSeconds = info.getUptimeSeconds();
            response.system.loadAverage = info.getLoadAverage() >= 0 ? info.getLoadAverage() : null;
            response.system.processors = info.getProcessors();
            response.system.memoryTotalBytes = info.getMemoryTotalBytes();
            response.system.memoryAvailableBytes = info.getMemoryAvailableBytes();
            response.system.memoryFreeBytes = info.getMemoryFreeBytes();
            response.system.diskPath = info.getDiskPath();
            response.system.diskTotalBytes = info.getDiskTotalBytes();
            response.system.diskUsableBytes = info.getDiskUsableBytes();
            if (info.getInterfaces() != null) {
                List<DeveloperSystemInfo.NetworkInterfaceInfo> interfaces = new ArrayList<>(info.getInterfaces());
                if (interfaces.size() > MAX_INTERFACES) {
                    interfaces = new ArrayList<>(interfaces.subList(0, MAX_INTERFACES));
                    response.system.interfacesTruncated = true;
                }
                for (DeveloperSystemInfo.NetworkInterfaceInfo ni : interfaces) {
                    if (ni == null) {
                        continue;
                    }
                    SystemResponse.InterfaceEntry entry = new SystemResponse.InterfaceEntry();
                    entry.name = truncate(ni.getName(), 64);
                    entry.displayName = truncate(ni.getDisplayName(), 128);
                    entry.up = ni.isUp();
                    entry.loopback = ni.isLoopback();
                    entry.addresses = cappedStrings(ni.getAddresses(), MAX_ADDRESSES_PER_INTERFACE, 64);
                    response.system.interfaces.add(entry);
                }
            }
            if (info.getRoutes() != null) {
                List<DeveloperSystemInfo.RouteEntry> routes = new ArrayList<>(info.getRoutes());
                if (routes.size() > MAX_ROUTES) {
                    routes = new ArrayList<>(routes.subList(0, MAX_ROUTES));
                    response.system.routesTruncated = true;
                }
                for (DeveloperSystemInfo.RouteEntry route : routes) {
                    if (route == null) {
                        continue;
                    }
                    SystemResponse.RouteEntry entry = new SystemResponse.RouteEntry();
                    entry.interfaceName = truncate(route.getInterfaceName(), 64);
                    entry.destination = truncate(route.getDestination(), 64);
                    entry.gateway = truncate(route.getGateway(), 64);
                    entry.mask = truncate(route.getMask(), 64);
                    entry.flags = route.getFlags();
                    entry.metric = route.getMetric();
                    response.system.routes.add(entry);
                }
            }
        }
        sources.add(new AnalysisSource("system.info", response.system.status, response.system.reason, captureStart));

        // Service states
        ServiceSnapshot serviceSnapshot = serviceSnapshot();
        response.services = serviceSnapshot.services;
        response.servicesTruncated = serviceSnapshot.truncated;
        response.servicesStatus = serviceSnapshot.status;
        response.servicesReason = serviceSnapshot.reason;
        sources.add(new AnalysisSource("system.services", serviceSnapshot.status, serviceSnapshot.reason, captureStart));

        // Update status
        UpdateSnapshot update = updateSnapshot(context);
        response.update = update.info;
        sources.add(new AnalysisSource("system.update", update.status, update.reason, captureStart));

        // Recent events (metadata only)
        try {
            List<Event> events = eventService != null ? eventService.getEvents() : null;
            if (events == null) {
                events = Collections.emptyList();
            }
            List<Event> sorted = new ArrayList<>();
            for (Event event : events) {
                if (event != null && event.getType() != null) {
                    sorted.add(event);
                }
            }
            sorted.sort(Comparator.comparing(Event::getTimestamp, Comparator.nullsLast(Comparator.reverseOrder())));
            if (sorted.size() > MAX_EVENTS) {
                response.eventsTruncated = true;
            }
            int count = Math.min(sorted.size(), MAX_EVENTS);
            for (int i = 0; i < count; i++) {
                Event event = sorted.get(i);
                SystemResponse.EventEntry entry = new SystemResponse.EventEntry();
                entry.type = event.getType().name();
                entry.timestamp = iso(event.getTimestamp());
                response.events.add(entry);
            }
            sources.add(new AnalysisSource("system.events", SOURCE_MEASURED, null, captureStart));
        } catch (RuntimeException e) {
            sources.add(new AnalysisSource("system.events", SOURCE_MISSING, REASON_SOURCE_UNAVAILABLE, captureStart));
        }

        // Uptime as since-boot counter
        Double uptime = null;
        if (info != null) {
            uptime = info.getUptimeSeconds();
        } else if (context.getBootTime() != null) {
            uptime = (double) Math.max(0, Duration.between(context.getBootTime(), clock.instant()).getSeconds());
        }
        addSinceBoot(response.sinceBoot, "system.uptimeSeconds", uptime, "s", iso(context.getBootTime()),
                "boot", info != null ? SOURCE_MEASURED : SOURCE_MISSING,
                info != null ? null : (infoFailed ? REASON_SOURCE_UNAVAILABLE : REASON_NO_DATA));

        response.comparison = new StatisticsEnvelope.Comparison();
        response.comparison.status = "unavailable";
        response.comparison.reason = REASON_NO_TIME_SERIES;
        response.comparison.compareFrom = iso(context.getCompareFrom());
        response.comparison.compareTo = iso(context.getCompareTo());

        StatisticsEnvelope.DeviceFilterInfo filterInfo = deviceFilter
                ? deviceFilterInfo(context, false, false, true, REASON_UNSUPPORTED_DEVICE_FILTER)
                : deviceFilterInfo(context, true, true, false, null);
        if (deviceFilter) {
            sources.add(new AnalysisSource("deviceFilter", SOURCE_MISSING, REASON_UNSUPPORTED_DEVICE_FILTER, null));
        }
        finishEnvelope(response, context, sources, filterInfo);
        return response;
    }

    private ServiceSnapshot serviceSnapshot() {
        ServiceSnapshot snapshot = new ServiceSnapshot();
        try {
            List<DeveloperServiceStatus> statuses = developerPrivilegedService != null
                    ? developerPrivilegedService.getServices() : null;
            if (statuses == null) {
                snapshot.status = SOURCE_MISSING;
                snapshot.reason = REASON_NO_DATA;
                snapshot.state = "unknown";
                return snapshot;
            }
            snapshot.status = SOURCE_MEASURED;
            boolean degraded = false;
            for (DeveloperServiceStatus status : statuses) {
                if (status == null) {
                    continue;
                }
                if (snapshot.services.size() >= MAX_SERVICES) {
                    snapshot.truncated = true;
                    break;
                }
                SystemResponse.ServiceEntry entry = new SystemResponse.ServiceEntry();
                entry.unit = truncate(status.getUnit(), 128);
                entry.activeState = truncate(status.getActiveState(), 64);
                entry.subState = truncate(status.getSubState(), 64);
                entry.restarts = status.getRestarts();
                snapshot.services.add(entry);
                if (status.getActiveState() != null && !"active".equalsIgnoreCase(status.getActiveState())) {
                    degraded = true;
                }
            }
            snapshot.state = degraded ? "degraded" : (snapshot.services.isEmpty() ? "unknown" : "ok");
            if (snapshot.services.isEmpty()) {
                snapshot.reason = REASON_NO_DATA;
                snapshot.status = SOURCE_MISSING;
            }
        } catch (RuntimeException e) {
            snapshot.status = SOURCE_MISSING;
            snapshot.reason = REASON_SOURCE_UNAVAILABLE;
            snapshot.state = "unknown";
        }
        return snapshot;
    }

    private UpdateSnapshot updateSnapshot() {
        return updateSnapshot(null);
    }

    private UpdateSnapshot updateSnapshot(AnalysisContext context) {
        UpdateSnapshot snapshot = new UpdateSnapshot();
        snapshot.info = new SystemResponse.UpdateInfo();
        snapshot.info.snapshotOnly = true;
        snapshot.info.state = "unknown";
        snapshot.info.status = SOURCE_MISSING;
        try {
            UpdatingStatus status = systemUpdater != null ? systemUpdater.getUpdatingStatus() : null;
            if (status == null) {
                snapshot.info.reason = REASON_NO_DATA;
                snapshot.status = SOURCE_MISSING;
                snapshot.reason = REASON_NO_DATA;
                return snapshot;
            }
            snapshot.info.updating = status.isUpdating();
            snapshot.info.downloading = status.isDownloading();
            snapshot.info.checking = status.isChecking();
            snapshot.info.recovering = status.isRecovering();
            snapshot.info.disabled = status.isDisabled();
            snapshot.info.updatesAvailable = status.getUpdatesAvailable();
            snapshot.info.automaticUpdatesActivated = status.isAutomaticUpdatesActivated();
            snapshot.info.automaticUpdatesAllowed = status.isAutomaticUpdatesAllowed();
            snapshot.info.lastUpdateAttemptFailed = status.isLastUpdateAttemptFailed();
            snapshot.info.lastAutomaticUpdate = truncate(status.getLastAutomaticUpdate(), 64);
            snapshot.info.nextAutomaticUpdate = truncate(status.getNextAutomaticUpdate(), 64);
            snapshot.info.projectVersion = truncate(status.getProjectVersion(), 64);
            snapshot.info.listsPacketVersion = truncate(status.getListsPacketVersion(), 64);
            List<String> packages = status.getUpdateablePackages() != null
                    ? new ArrayList<>(status.getUpdateablePackages()) : new ArrayList<>();
            if (packages.size() > MAX_PACKAGES) {
                packages = new ArrayList<>(packages.subList(0, MAX_PACKAGES));
                snapshot.info.updateablePackagesTruncated = true;
            }
            for (String pkg : packages) {
                String safe = truncate(pkg, 200);
                if (safe != null) {
                    snapshot.info.updateablePackages.add(safe);
                }
            }
            if (Boolean.TRUE.equals(status.isUpdating())) {
                snapshot.info.state = "updating";
            } else if (Boolean.TRUE.equals(status.isDownloading())) {
                snapshot.info.state = "downloading";
            } else if (Boolean.TRUE.equals(status.isChecking())) {
                snapshot.info.state = "checking";
            } else if (Boolean.TRUE.equals(status.isRecovering())) {
                snapshot.info.state = "recovering";
            } else if (Boolean.TRUE.equals(status.isDisabled())) {
                snapshot.info.state = "disabled";
            } else {
                snapshot.info.state = "idle";
            }
            if (snapshot.info.state == null) {
                snapshot.info.state = "idle";
            }
            snapshot.info.status = SOURCE_MEASURED;
            snapshot.status = SOURCE_MEASURED;
            if (context != null) {
                try {
                    LocalDateTime last = systemUpdater.getLastUpdateTime();
                    if (last != null) {
                        ZoneId zone;
                        try {
                            zone = context.getTimezone() != null ? ZoneId.of(context.getTimezone()) : ZoneOffset.UTC;
                        } catch (RuntimeException e) {
                            zone = ZoneOffset.UTC;
                        }
                        snapshot.info.lastUpdateTime = iso(last.atZone(zone).toInstant());
                    }
                } catch (RuntimeException ignored) {
                    // optional field
                }
            }
        } catch (Exception e) {
            snapshot.info.reason = REASON_SOURCE_UNAVAILABLE;
            snapshot.info.status = SOURCE_MISSING;
            snapshot.status = SOURCE_MISSING;
            snapshot.reason = REASON_SOURCE_UNAVAILABLE;
        }
        snapshot.state = snapshot.info.state;
        return snapshot;
    }

    // ------------------------------------------------------------------
    // Shared aggregation helpers
    // ------------------------------------------------------------------

    private FilterWindow fetchFilterWindow(Instant from, Instant to, List<IpAddress> ips,
                                           boolean allDevices, Instant captureStart) {
        FilterWindow result = new FilterWindow();
        result.captureStart = iso(captureStart);
        result.requestedFrom = from;
        result.requestedTo = to;
        if (from == null || to == null || !from.isBefore(to)) {
            result.status = SOURCE_MISSING;
            result.reason = REASON_NO_DATA;
            return result;
        }
        if (!allDevices && (ips == null || ips.isEmpty())) {
            result.status = SOURCE_PARTIAL;
            result.reason = REASON_NO_DATA;
            return result;
        }
        Instant fromFloor = from.truncatedTo(ChronoUnit.MINUTES);
        Instant toFloor = to.truncatedTo(ChronoUnit.MINUTES);
        if (!fromFloor.isBefore(toFloor)) {
            result.status = SOURCE_MISSING;
            result.reason = REASON_WINDOW_TOO_SHORT;
            return result;
        }
        long minutes = Duration.between(fromFloor, toFloor).toMinutes();
        int binMinutes = (int) Math.max(1, Math.ceil((double) minutes / MAX_POINTS));
        try {
            if (filterStatisticsService == null) {
                throw new IllegalStateException("filter statistics unavailable");
            }
            FilterStats stats = filterStatisticsService.getStatistics(fromFloor, toFloor, binMinutes, null,
                    allDevices ? null : ips);
            result.stats = stats;
            result.resolutionSeconds = binMinutes * 60;
            if (stats == null || stats.getSummary() == null) {
                result.status = SOURCE_MISSING;
                result.reason = REASON_NO_DATA;
                return result;
            }
            FilterStats.Bin summary = stats.getSummary();
            long queries = summary.getQueries();
            long blocked = summary.getBlockedQueries();
            result.queries = queries;
            result.blocked = blocked;
            result.allowed = Math.max(0L, queries - blocked);
            result.status = SOURCE_MEASURED;
        } catch (RuntimeException e) {
            result.status = SOURCE_MISSING;
            result.reason = REASON_SOURCE_UNAVAILABLE;
        }
        return result;
    }

    private StatisticsEnvelope.Series filterSeries(FilterWindow window, String id, String labelKey,
                                                   Instant captureStart) {
        StatisticsEnvelope.Series series = new StatisticsEnvelope.Series();
        series.id = id;
        series.labelKey = labelKey;
        series.unit = "count";
        series.scope = AnalysisContext.SCOPE_WINDOW;
        series.status = window.status;
        series.reason = window.reason;
        series.captureStart = iso(captureStart);
        series.resolutionSeconds = window.resolutionSeconds > 0 ? (long) window.resolutionSeconds : null;
        if (window.stats != null && window.stats.getBins() != null) {
            Instant lower = window.requestedFrom;
            Instant upper = window.stats.getEnd() != null ? window.stats.getEnd() : window.requestedTo;
            for (FilterStats.Bin bin : window.stats.getBins()) {
                if (bin == null || bin.getBegin() == null || bin.getEnd() == null) {
                    continue;
                }
                Instant pointFrom = lower != null && bin.getBegin().isBefore(lower) ? lower : bin.getBegin();
                Instant pointTo = upper != null && bin.getEnd().isAfter(upper) ? upper : bin.getEnd();
                if (!pointFrom.isBefore(pointTo)) {
                    continue;
                }
                Map<String, Object> point = new LinkedHashMap<>();
                long queries = bin.getQueries();
                long blocked = bin.getBlockedQueries();
                point.put("from", iso(pointFrom));
                point.put("to", iso(pointTo));
                point.put("queries", queries);
                point.put("blocked", blocked);
                point.put("allowed", Math.max(0L, queries - blocked));
                series.points.add(point);
            }
            capPoints(series.points);
        }
        return series;
    }

    private RecorderAggregate aggregateRecorder(List<Device> devices) {
        RecorderAggregate aggregate = new RecorderAggregate();
        for (Device device : devices) {
            DeviceDomainData data = recorderForDevice(device.getId());
            if (data.failed) {
                aggregate.failed = true;
                continue;
            }
            if (data.start != null && (aggregate.minStart == null || data.start.isBefore(aggregate.minStart))) {
                aggregate.minStart = data.start;
            }
            if (data.end != null && (aggregate.maxEnd == null || data.end.isAfter(aggregate.maxEnd))) {
                aggregate.maxEnd = data.end;
            }
            if (data.counters == null) {
                continue;
            }
            for (Map.Entry<String, RecordedDomainCounter> entry : data.counters.entrySet()) {
                String domain = entry.getKey();
                RecordedDomainCounter counter = entry.getValue();
                if (domain == null || counter == null) {
                    continue;
                }
                DomainAggregate agg = aggregate.domains.computeIfAbsent(domain, k -> new DomainAggregate());
                agg.add(device.getId(), counter);
                aggregate.merged.add(counter);
            }
        }
        return aggregate;
    }

    private DeviceDomainData recorderForDevice(String deviceId) {
        DeviceDomainData data = new DeviceDomainData();
        if (deviceId == null || domainRequestRecorder == null) {
            data.failed = true;
            return data;
        }
        try {
            data.start = domainRequestRecorder.getRecordingStart(deviceId);
            data.end = domainRequestRecorder.getRecordingEnd(deviceId);
            data.counters = domainRequestRecorder.getRecordedDomainRequests(deviceId);
            if (data.counters == null) {
                data.counters = Collections.emptyMap();
            }
        } catch (RuntimeException e) {
            data.failed = true;
        }
        return data;
    }

    private static final class TopDomainSummary {
        long total;
        boolean truncated;
    }

    private TopDomainSummary buildTopDomains(Map<String, DomainAggregate> domains,
                                             List<FirewallResponse.TopDomain> target) {
        TopDomainSummary summary = new TopDomainSummary();
        if (domains == null) {
            return summary;
        }
        List<Map.Entry<String, DomainAggregate>> sorted = new ArrayList<>(domains.entrySet());
        sorted.sort(Comparator.<Map.Entry<String, DomainAggregate>>comparingLong(e -> e.getValue().totalActivity()).reversed()
                .thenComparing(Map.Entry::getKey));
        summary.total = sorted.size();
        summary.truncated = sorted.size() > MAX_TOP_DOMAINS;
        int max = Math.min(sorted.size(), MAX_TOP_DOMAINS);
        for (int i = 0; i < max; i++) {
            Map.Entry<String, DomainAggregate> e = sorted.get(i);
            DomainAggregate agg = e.getValue();
            FirewallResponse.TopDomain top = new FirewallResponse.TopDomain();
            top.domain = truncate(e.getKey(), 255);
            top.status = agg.status();
            top.dnsRequests = agg.count;
            top.patternBlocked = agg.patternBlocked;
            top.patternPassed = agg.patternPassed;
            top.patternDecisions = (long) agg.patternBlocked + agg.patternPassed;
            top.requests = top.dnsRequests + top.patternDecisions;
            top.blockedRequests = agg.dnsBlocked + agg.patternBlocked;
            top.allowedRequests = agg.dnsAllowed + agg.patternPassed;
            for (String deviceId : new TreeSet<>(agg.deviceIds)) {
                if (top.deviceIds.size() < 32) {
                    top.deviceIds.add(deviceId);
                }
            }
            target.add(top);
        }
        return summary;
    }

    private FirewallResponse.WindowDomainAggregate buildWindowDomains(AnalysisContext context,
                                                                      List<Device> selected,
                                                                      Instant captureStart) {
        FirewallResponse.WindowDomainAggregate window = new FirewallResponse.WindowDomainAggregate();
        window.from = iso(context.getFrom());
        window.to = iso(context.getTo());
        window.captureStart = iso(captureStart);
        Map<String, DomainAggregate> domains = new LinkedHashMap<>();
        boolean failed = false;
        int binsIncluded = 0;
        int boundaryBins = 0;
        Instant coveredFrom = null;
        Instant coveredTo = null;
        Long binSeconds = null;
        boolean mixedResolution = false;
        if (domainRequestRecorder == null) {
            failed = true;
        }
        for (Device device : selected) {
            if (domainRequestRecorder == null) {
                break;
            }
            List<RecordedDomainBin> bins;
            try {
                bins = domainRequestRecorder.getRecordedDomainBins(device.getId());
            } catch (RuntimeException e) {
                failed = true;
                continue;
            }
            if (bins == null) {
                continue;
            }
            for (RecordedDomainBin bin : bins) {
                if (bin == null || bin.getBegin() == null || bin.getEnd() == null) {
                    continue;
                }
                if (!bin.getEnd().isAfter(context.getFrom()) || !bin.getBegin().isBefore(context.getTo())) {
                    continue;
                }
                binsIncluded++;
                if (bin.getBegin().isBefore(context.getFrom()) || bin.getEnd().isAfter(context.getTo())) {
                    boundaryBins++;
                }
                if (coveredFrom == null || bin.getBegin().isBefore(coveredFrom)) {
                    coveredFrom = bin.getBegin();
                }
                if (coveredTo == null || bin.getEnd().isAfter(coveredTo)) {
                    coveredTo = bin.getEnd();
                }
                long seconds = Duration.between(bin.getBegin(), bin.getEnd()).getSeconds();
                if (seconds > 0) {
                    if (binSeconds == null) {
                        binSeconds = seconds;
                    } else if (binSeconds != seconds) {
                        mixedResolution = true;
                    }
                }
                Map<String, RecordedDomainCounter> requests = bin.getRequests();
                if (requests == null) {
                    continue;
                }
                for (Map.Entry<String, RecordedDomainCounter> entry : requests.entrySet()) {
                    if (entry.getKey() == null || entry.getValue() == null) {
                        continue;
                    }
                    DomainAggregate agg = domains.computeIfAbsent(entry.getKey(), k -> new DomainAggregate());
                    agg.add(device.getId(), entry.getValue());
                }
            }
        }
        DomainCountSummary summary = summarizeDomainAggregates(domains);
        window.domains.allowed = summary.allowed;
        window.domains.partiallyBlocked = summary.partiallyBlocked;
        window.domains.blocked = summary.blocked;
        window.domains.total = summary.total;
        window.domains.dnsRequests = summary.dnsRequests;
        window.domains.patternDecisions = summary.patternDecisions;
        window.domains.recordingStart = iso(coveredFrom);
        window.domains.recordingEnd = iso(coveredTo);
        TopDomainSummary top = buildTopDomains(domains, window.topDomains);
        window.totalDomains = top.total;
        window.topDomainsTruncated = top.truncated;
        window.resolutionSeconds = mixedResolution ? null : binSeconds;
        window.coveredFrom = iso(coveredFrom);
        window.coveredTo = iso(coveredTo);
        window.binsIncluded = binsIncluded;
        window.boundaryBins = boundaryBins;
        window.boundaryPartial = boundaryBins > 0;
        if (failed && domains.isEmpty()) {
            window.status = SOURCE_MISSING;
            window.reason = REASON_SOURCE_UNAVAILABLE;
        } else if (binsIncluded == 0) {
            window.status = SOURCE_MISSING;
            window.reason = REASON_NO_DATA;
        } else if (failed) {
            window.status = SOURCE_PARTIAL;
            window.reason = REASON_SOURCE_UNAVAILABLE;
        } else {
            window.status = SOURCE_PARTIAL;
            window.reason = REASON_BIN_RESOLUTION;
        }
        window.domains.status = window.status;
        window.domains.reason = window.reason;
        return window;
    }

    private DomainCountSummary summarizeDomainAggregates(Map<String, DomainAggregate> domains) {
        DomainCountSummary summary = new DomainCountSummary();
        if (domains == null) {
            return summary;
        }
        for (DomainAggregate agg : domains.values()) {
            if (agg == null) {
                continue;
            }
            summary.total++;
            summary.dnsRequests += agg.count;
            summary.patternDecisions += (long) agg.patternBlocked + agg.patternPassed;
            String status = agg.status();
            if ("blocked".equals(status)) {
                summary.blocked++;
            } else if ("partiallyBlocked".equals(status)) {
                summary.partiallyBlocked++;
            } else {
                summary.allowed++;
            }
        }
        return summary;
    }

    private DomainCountSummary summarizeCounters(Collection<RecordedDomainCounter> counters) {
        DomainCountSummary summary = new DomainCountSummary();
        if (counters == null) {
            return summary;
        }
        for (RecordedDomainCounter counter : counters) {
            if (counter == null) {
                continue;
            }
            summary.total++;
            summary.dnsRequests += counter.getCount();
            summary.patternDecisions += (long) counter.getPatternBlocked() + counter.getPatternPassed();
            String status = domainStatus(counter);
            if ("blocked".equals(status)) {
                summary.blocked++;
            } else if ("partiallyBlocked".equals(status)) {
                summary.partiallyBlocked++;
            } else {
                summary.allowed++;
            }
        }
        return summary;
    }

    private DomainCountSummary summarizeCounters(Map<String, RecordedDomainCounter> counters) {
        if (counters == null) {
            return new DomainCountSummary();
        }
        return summarizeCounters(counters.values());
    }

    private static String domainStatus(RecordedDomainCounter counter) {
        if (counter.isBlocked()) {
            return "blocked";
        }
        if (counter.getPatternBlocked() > 0 && counter.getPatternPassed() == 0) {
            return "blocked";
        }
        if (counter.getPatternBlocked() > 0 && counter.getPatternPassed() > 0) {
            return "partiallyBlocked";
        }
        return "allowed";
    }

    private List<Device> allDevices() {
        try {
            if (deviceService == null) {
                return new ArrayList<>();
            }
            Collection<Device> devices = deviceService.getDevices(false);
            return devices == null ? new ArrayList<>() : new ArrayList<>(devices);
        } catch (RuntimeException e) {
            return new ArrayList<>();
        }
    }

    private List<Device> selectedDevices(String deviceId) {
        if (deviceId == null) {
            return allDevices();
        }
        try {
            if (deviceService == null) {
                return new ArrayList<>();
            }
            Device device = deviceService.getDeviceById(deviceId);
            return device == null ? new ArrayList<>() : new ArrayList<>(Collections.singletonList(device));
        } catch (RuntimeException e) {
            return new ArrayList<>();
        }
    }

    private static List<IpAddress> ipsOf(List<Device> devices) {
        List<IpAddress> ips = new ArrayList<>();
        for (Device device : devices) {
            if (device == null || device.getIpAddresses() == null) {
                continue;
            }
            for (IpAddress ip : device.getIpAddresses()) {
                if (ip != null) {
                    ips.add(ip);
                }
            }
        }
        return ips;
    }

    private List<String> configuredResolvers(Collection<Device> devices) {
        LinkedHashSet<String> names = new LinkedHashSet<>();
        try {
            DnsResolvers resolvers = dnsService != null ? dnsService.getDnsResolvers() : null;
            if (resolvers != null) {
                addNonBlank(names, resolvers.getDefaultResolver());
                if (resolvers.getCustomNameServers() != null) {
                    for (String name : resolvers.getCustomNameServers()) {
                        addNonBlank(names, name);
                    }
                }
                if (names.isEmpty() && resolvers.getDhcpNameServers() != null) {
                    for (String name : resolvers.getDhcpNameServers()) {
                        addNonBlank(names, name);
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // treated as no configured resolvers
        }
        if (devices != null && devices.stream().anyMatch(d -> d.isUseAnonymizationService() && d.isRoutedThroughTor())) {
            names.add("tor");
        }
        List<String> result = new ArrayList<>();
        for (String name : names) {
            if (result.size() >= MAX_RESOLVERS) {
                break;
            }
            result.add(truncate(name, 128));
        }
        return result;
    }

    private DnsCacheInfo safeCacheInfo() {
        try {
            return dnsService != null ? dnsService.getCacheInfo() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private List<StatisticsEnvelope.SinceBootItem> cacheSinceBootItems(AnalysisContext context,
                                                                        DnsCacheInfo cacheInfo,
                                                                        boolean includeTimestamps) {
        List<StatisticsEnvelope.SinceBootItem> items = new ArrayList<>();
        if (cacheInfo != null && cacheInfo.isAvailable()) {
            Instant restart = epochMillis(cacheInfo.getLastRestart());
            Instant flush = epochMillis(cacheInfo.getLastFlush());
            String reference = iso(restart != null ? restart : context.getBootTime());
            String referenceKind = restart != null ? "lastRestart" : "boot";
            addSinceBoot(items, "dns.cache.restarts", cacheInfo.getRestarts(), "count",
                    reference, referenceKind, SOURCE_MEASURED, null);
            addSinceBoot(items, "dns.cache.flushes", cacheInfo.getFlushes(), "count",
                    reference, referenceKind, SOURCE_MEASURED, null);
            if (includeTimestamps) {
                addSinceBoot(items, "dns.cache.lastFlush", iso(flush), "timestamp",
                        iso(flush != null ? flush : context.getBootTime()),
                        flush != null ? "lastFlush" : "boot",
                        flush != null ? SOURCE_MEASURED : SOURCE_MISSING,
                        flush != null ? null : REASON_NO_DATA);
                addSinceBoot(items, "dns.cache.lastRestart", iso(restart), "timestamp",
                        iso(restart != null ? restart : context.getBootTime()),
                        restart != null ? "lastRestart" : "boot",
                        restart != null ? SOURCE_MEASURED : SOURCE_MISSING,
                        restart != null ? null : REASON_NO_DATA);
            }
        } else {
            addSinceBoot(items, "dns.cache.restarts", null, "count", iso(context.getBootTime()),
                    "boot", SOURCE_MISSING, REASON_NO_DATA);
            addSinceBoot(items, "dns.cache.flushes", null, "count", iso(context.getBootTime()),
                    "boot", SOURCE_MISSING, REASON_NO_DATA);
        }
        return items;
    }

    private List<StatisticsEnvelope.SinceBootItem> sinceBootItems(AnalysisContext context,
                                                                   RecorderAggregate recorder) {
        List<StatisticsEnvelope.SinceBootItem> items = new ArrayList<>();
        long uptime = context.getBootTime() != null
                ? Math.max(0, Duration.between(context.getBootTime(), clock.instant()).getSeconds()) : 0;
        addSinceBoot(items, "system.uptimeSeconds", (double) uptime, "s", iso(context.getBootTime()),
                "boot", SOURCE_MEASURED, null);
        if (recorder.minStart != null) {
            DomainCountSummary summary = summarizeDomainAggregates(recorder.domains);
            addSinceBoot(items, "firewall.recording.dnsRequests", summary.dnsRequests, "count",
                    iso(recorder.minStart), "recordingStart", SOURCE_PARTIAL, REASON_NO_TIME_RESOLUTION);
            addSinceBoot(items, "firewall.recording.patternDecisions", summary.patternDecisions, "count",
                    iso(recorder.minStart), "recordingStart", SOURCE_PARTIAL, REASON_NO_TIME_RESOLUTION);
        }
        return items;
    }

    private static final class FilterTotalSnapshot {
        final List<StatisticsEnvelope.SinceBootItem> items = new ArrayList<>();
        String sourceStatus = SOURCE_MISSING;
        String sourceReason;
        Instant sourceCaptureStart;
        boolean unfilteredGlobal;
        List<String> unfilteredFields = new ArrayList<>();
    }

    private Instant filterRetentionCutoff() {
        return LocalDate.now(clock).atStartOfDay(ZoneId.systemDefault())
                .minusDays(filterStatsRetentionDays).toInstant();
    }

    private FilterTotalSnapshot filterTotalSinceBoot(AnalysisContext context, boolean deviceFilter,
                                                      List<IpAddress> deviceIps, Instant captureStart,
                                                      Instant now) {
        FilterTotalSnapshot snapshot = new FilterTotalSnapshot();
        snapshot.sourceCaptureStart = captureStart;
        FilterStats totalStats = null;
        boolean totalFailed = false;
        try {
            totalStats = filterStatisticsService != null ? filterStatisticsService.getTotalStatistics(null) : null;
        } catch (RuntimeException e) {
            totalFailed = true;
        }
        if (totalStats == null || totalStats.getSummary() == null) {
            String reason = totalFailed ? REASON_SOURCE_UNAVAILABLE : REASON_NO_DATA;
            addSinceBoot(snapshot.items, "firewall.total.queries", null, "count", iso(context.getBootTime()),
                    "boot", SOURCE_MISSING, reason);
            addSinceBoot(snapshot.items, "firewall.total.blocked", null, "count", iso(context.getBootTime()),
                    "boot", SOURCE_MISSING, reason);
            snapshot.sourceStatus = SOURCE_MISSING;
            snapshot.sourceReason = reason;
            return snapshot;
        }
        Instant begin = totalStats.getBegin();
        String reference;
        String referenceKind;
        if (begin != null) {
            reference = iso(begin);
            referenceKind = "lastReset";
        } else {
            Instant bootReference = context.getBootTime() != null ? context.getBootTime() : clock.instant();
            reference = iso(bootReference);
            referenceKind = "boot";
        }
        FilterStats.Bin total = totalStats.getSummary();
        if (deviceFilter) {
            long queries = total.getQueries();
            long blocked = total.getBlockedQueries();
            boolean filtered = false;
            // Regular filter-statistics counters are pruned to the configured retention
            // (filter.stats.days, default 7 days) while global total counters persist until
            // a manual reset. A device-filtered recomputation is only complete (measurable)
            // when the last reset lies inside the retained window; otherwise it would
            // silently return a truncated subset.
            boolean withinRetention = begin != null && !begin.isBefore(filterRetentionCutoff());
            if (begin != null && begin.isBefore(now) && withinRetention && deviceIps != null && !deviceIps.isEmpty()) {
                FilterWindow filteredWindow = fetchFilterWindow(begin, now, deviceIps, false, captureStart);
                if (SOURCE_MEASURED.equals(filteredWindow.status) && filteredWindow.queries != null
                        && filteredWindow.blocked != null) {
                    queries = filteredWindow.queries;
                    blocked = filteredWindow.blocked;
                    filtered = true;
                }
            }
            if (filtered) {
                addSinceBoot(snapshot.items, "firewall.total.queries", queries, "count",
                        reference, referenceKind, SOURCE_MEASURED, null);
                addSinceBoot(snapshot.items, "firewall.total.blocked", blocked, "count",
                        reference, referenceKind, SOURCE_MEASURED, null);
                snapshot.sourceStatus = SOURCE_MEASURED;
                snapshot.sourceCaptureStart = begin != null ? begin : captureStart;
                return snapshot;
            }
            // Global filter total counters cannot be attributed to one device. Never
            // present them as fully device-filtered: mark the block and filtering partial
            // and list the fields that remain global.
            addSinceBoot(snapshot.items, "firewall.total.queries", queries, "count",
                    reference, referenceKind, SOURCE_PARTIAL, REASON_DEVICE_FILTER_PARTIAL);
            addSinceBoot(snapshot.items, "firewall.total.blocked", blocked, "count",
                    reference, referenceKind, SOURCE_PARTIAL, REASON_DEVICE_FILTER_PARTIAL);
            snapshot.unfilteredGlobal = true;
            snapshot.unfilteredFields.add("sinceBoot:firewall.total.queries");
            snapshot.unfilteredFields.add("sinceBoot:firewall.total.blocked");
            snapshot.sourceStatus = SOURCE_PARTIAL;
            snapshot.sourceReason = REASON_DEVICE_FILTER_PARTIAL;
            snapshot.sourceCaptureStart = begin != null ? begin : captureStart;
            return snapshot;
        }
        addSinceBoot(snapshot.items, "firewall.total.queries", (long) total.getQueries(), "count",
                reference, referenceKind, SOURCE_MEASURED, null);
        addSinceBoot(snapshot.items, "firewall.total.blocked", (long) total.getBlockedQueries(), "count",
                reference, referenceKind, SOURCE_MEASURED, null);
        snapshot.sourceStatus = SOURCE_MEASURED;
        snapshot.sourceCaptureStart = begin != null ? begin : captureStart;
        return snapshot;
    }

    private static void addSinceBoot(List<StatisticsEnvelope.SinceBootItem> items, String id, Object value,
                                     String unit, String reference, String referenceKind,
                                     String status, String reason) {
        StatisticsEnvelope.SinceBootItem item = new StatisticsEnvelope.SinceBootItem();
        item.id = id;
        item.value = value;
        item.unit = unit;
        item.reference = reference;
        item.referenceKind = referenceKind;
        item.status = status;
        item.reason = reason;
        items.add(item);
    }

    private StatisticsEnvelope.Comparison compare(AnalysisContext context, Object current, Object previous,
                                                  boolean currentHasData, boolean previousHasData) {
        StatisticsEnvelope.Comparison comparison = new StatisticsEnvelope.Comparison();
        comparison.compareFrom = iso(context.getCompareFrom());
        comparison.compareTo = iso(context.getCompareTo());
        if (context.getCompareFrom() == null || context.getCompareTo() == null) {
            comparison.status = "unavailable";
            comparison.reason = REASON_NO_COMPARISON;
            return comparison;
        }
        comparison.compareValue = previous;
        if (current == null || previous == null) {
            comparison.status = "insufficientData";
            comparison.reason = REASON_NO_DATA;
            return comparison;
        }
        if (!currentHasData || !previousHasData) {
            comparison.status = "insufficientData";
            comparison.reason = REASON_NO_DATA;
            return comparison;
        }
        if (!(current instanceof Number) || !(previous instanceof Number)) {
            comparison.status = "unavailable";
            comparison.reason = REASON_NOT_SUPPORTED_BY_SOURCE;
            return comparison;
        }
        double cur = ((Number) current).doubleValue();
        double prev = ((Number) previous).doubleValue();
        double delta = cur - prev;
        if (current instanceof Long || current instanceof Integer) {
            comparison.delta = Math.round(delta);
        } else {
            comparison.delta = round2(delta);
        }
        comparison.deltaPercent = prev != 0.0 ? round2(delta / prev * 100.0) : null;
        comparison.status = "ok";
        return comparison;
    }

    private StatisticsEnvelope.Comparison comparisonUnavailable(AnalysisContext context, String reason) {
        StatisticsEnvelope.Comparison comparison = new StatisticsEnvelope.Comparison();
        comparison.compareFrom = iso(context.getCompareFrom());
        comparison.compareTo = iso(context.getCompareTo());
        comparison.status = "unavailable";
        comparison.reason = context.getCompareFrom() != null ? reason : REASON_NO_COMPARISON;
        return comparison;
    }

    private StatisticsEnvelope.Comparison comparisonInsufficient(AnalysisContext context, String reason) {
        StatisticsEnvelope.Comparison comparison = new StatisticsEnvelope.Comparison();
        comparison.compareFrom = iso(context.getCompareFrom());
        comparison.compareTo = iso(context.getCompareTo());
        if (context.getCompareFrom() == null || context.getCompareTo() == null) {
            comparison.status = "unavailable";
            comparison.reason = REASON_NO_COMPARISON;
        } else {
            comparison.status = "insufficientData";
            comparison.reason = reason != null ? reason : REASON_NO_DATA;
        }
        return comparison;
    }

    private static StatisticsEnvelope.DeviceFilterInfo deviceFilterInfo(AnalysisContext context,
                                                                        boolean supported, boolean applied,
                                                                        boolean partial, String reason) {
        StatisticsEnvelope.DeviceFilterInfo info = new StatisticsEnvelope.DeviceFilterInfo();
        info.requested = context.getDeviceId();
        info.supported = context.getDeviceId() == null ? true : supported;
        info.applied = context.getDeviceId() == null ? true : applied;
        info.partial = context.getDeviceId() != null && partial;
        info.reason = context.getDeviceId() == null ? null : reason;
        if (context.getDeviceId() != null && !supported) {
            info.reason = reason != null ? reason : REASON_UNSUPPORTED_DEVICE_FILTER;
        }
        return info;
    }

    private long effectiveBucketSeconds(AnalysisContext context) {
        long requested = Math.max(1, context.getBucketSeconds());
        long rangeMillis = Math.max(1, Duration.between(context.getFrom(), context.getTo()).toMillis());
        if (context.getCompareFrom() != null && context.getCompareTo() != null
                && context.getCompareFrom().isBefore(context.getCompareTo())) {
            long compareMillis = Duration.between(context.getCompareFrom(), context.getCompareTo()).toMillis();
            rangeMillis = Math.max(rangeMillis, compareMillis);
        }
        long minMillis = (rangeMillis + MAX_POINTS - 1) / MAX_POINTS;
        long minSeconds = (minMillis + 999) / 1000;
        return Math.max(requested, Math.max(1, minSeconds));
    }

    private static long bucketCount(Instant start, Instant now, long bucketSeconds) {
        if (start == null || now == null) {
            return 0;
        }
        long ms = Duration.between(start, now).toMillis();
        if (ms <= 0) {
            return 0;
        }
        long step = Math.max(1, bucketSeconds) * 1000L;
        return (ms + step - 1) / step;
    }

    private static boolean toCloseToNow(Instant to, Instant now, long bucketSeconds) {
        if (to == null || now == null) {
            return false;
        }
        long tolerance = Math.min(2L, Math.max(1L, bucketSeconds));
        return !to.isBefore(now.minusSeconds(tolerance)) && !to.isAfter(now.plusSeconds(1));
    }

    private static List<Instant> occurrenceInstantsInWindow(FailedConnection connection, Instant from, Instant to) {
        List<Instant> result = new ArrayList<>();
        if (connection == null || from == null || to == null) {
            return result;
        }
        List<Instant> occurrences = connection.getOccurrences();
        if (occurrences != null && !occurrences.isEmpty()) {
            for (Instant instant : occurrences) {
                if (instant != null && !instant.isBefore(from) && instant.isBefore(to)) {
                    result.add(instant);
                }
            }
            return result;
        }
        Instant last = connection.getLastOccurrence();
        if (last != null && !last.isBefore(from) && last.isBefore(to)) {
            result.add(last);
        }
        return result;
    }

    private static long countOccurrences(FailedConnection connection, Instant from, Instant to) {
        if (from == null || to == null) {
            return 0;
        }
        List<Instant> occurrences = connection.getOccurrences();
        if (occurrences != null && !occurrences.isEmpty()) {
            long count = 0;
            for (Instant instant : occurrences) {
                if (instant != null && !instant.isBefore(from) && instant.isBefore(to)) {
                    count++;
                }
            }
            return count;
        }
        Instant last = connection.getLastOccurrence();
        if (last != null && !last.isBefore(from) && last.isBefore(to)) {
            return 1;
        }
        return 0;
    }

    private static Instant firstOccurrenceInWindow(FailedConnection connection, Instant from, Instant to) {
        List<Instant> occurrences = connection.getOccurrences();
        if (occurrences != null && !occurrences.isEmpty()) {
            for (Instant instant : occurrences) {
                if (instant != null && !instant.isBefore(from) && instant.isBefore(to)) {
                    return instant;
                }
            }
            return null;
        }
        Instant last = connection.getLastOccurrence();
        return last != null && !last.isBefore(from) && last.isBefore(to) ? last : null;
    }

    private static Instant lastOccurrenceInWindow(FailedConnection connection, Instant from, Instant to) {
        List<Instant> occurrences = connection.getOccurrences();
        if (occurrences != null && !occurrences.isEmpty()) {
            Instant last = null;
            for (Instant instant : occurrences) {
                if (instant != null && !instant.isBefore(from) && instant.isBefore(to)) {
                    last = instant;
                }
            }
            return last;
        }
        Instant last = connection.getLastOccurrence();
        return last != null && !last.isBefore(from) && last.isBefore(to) ? last : null;
    }

    private static void capPoints(List<Map<String, Object>> points) {
        if (points.size() > MAX_POINTS) {
            List<Map<String, Object>> capped = new ArrayList<>(points.subList(points.size() - MAX_POINTS, points.size()));
            points.clear();
            points.addAll(capped);
        }
    }

    private static List<String> cappedStrings(List<String> values, int max, int maxLength) {
        List<String> result = new ArrayList<>();
        if (values == null) {
            return result;
        }
        for (String value : values) {
            if (result.size() >= max) {
                break;
            }
            if (value != null) {
                result.add(truncate(value, maxLength));
            }
        }
        return result;
    }

    private static void addNonBlank(Set<String> target, String value) {
        if (value != null && !value.trim().isEmpty()) {
            target.add(value.trim());
        }
    }

    private static String deviceName(Device device) {
        if (device == null) {
            return null;
        }
        String name = device.getName();
        if (name != null && !name.trim().isEmpty()) {
            return truncate(name.trim(), 200);
        }
        return truncate(device.getId(), 128);
    }

    private static String sanitizeId(String value) {
        if (value == null) {
            return "unknown";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < value.length() && sb.length() < 96; i++) {
            char c = value.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '.' || c == '_' || c == '-') {
                sb.append(c);
            } else {
                sb.append('_');
            }
        }
        return sb.length() == 0 ? "unknown" : sb.toString();
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    private static String iso(Instant instant) {
        return instant == null ? null : instant.toString();
    }

    private static Instant epochMillis(Long epochMillis) {
        if (epochMillis == null || epochMillis <= 0) {
            return null;
        }
        return Instant.ofEpochMilli(epochMillis);
    }

    private static String enumName(Enum<?> value) {
        return value == null ? null : value.name();
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    // ------------------------------------------------------------------
    // Internal data carriers
    // ------------------------------------------------------------------

    private static final class FilterWindow {
        String status = SOURCE_MEASURED;
        String reason;
        Long queries;
        Long blocked;
        Long allowed;
        FilterStats stats;
        int resolutionSeconds;
        String captureStart;
        Instant requestedFrom;
        Instant requestedTo;

        boolean hasData() {
            return queries != null && queries > 0;
        }
    }

    private static final class DnsBucketFetch {
        boolean ok;
        String status = SOURCE_MEASURED;
        String reason;
        final List<SimpleBucket> buckets = new ArrayList<>();
    }

    private static final class SimpleBucket {
        Instant from;
        Instant to;
        boolean clipped;
        final Map<String, NameServerStats> stats = new LinkedHashMap<>();
    }

    private static final class ResolverResult {
        DnsResponse.ResolverEntry entry;
        boolean fetchOk;
        long windowTotal;
        long windowTimeout;
        long compareTotal;
        long compareTimeout;
    }

    private static final class NameServerSeriesData {
        DnsResponse.ResolverSummary summary;
        DnsResponse.ComparisonSummary comparison;
        DnsResponse.CompareSeries compareSeries;
        StatisticsEnvelope.Series series;
        long total;
        long timeout;
        long compareTotal;
        long compareTimeout;
        String status;
        String reason;
    }

    private static final class RecorderAggregate {
        final Map<String, DomainAggregate> domains = new LinkedHashMap<>();
        final List<RecordedDomainCounter> merged = new ArrayList<>();
        Instant minStart;
        Instant maxEnd;
        boolean failed;

        long countByStatus(String status) {
            long count = 0;
            for (DomainAggregate agg : domains.values()) {
                if (status.equals(agg.status())) {
                    count++;
                }
            }
            return count;
        }
    }

    private static final class DeviceDomainData {
        Instant start;
        Instant end;
        Map<String, RecordedDomainCounter> counters;
        boolean failed;
    }

    private static final class DomainAggregate {
        final Set<String> deviceIds = new LinkedHashSet<>();
        long count;
        long dnsBlocked;
        long dnsAllowed;
        long patternBlocked;
        long patternPassed;

        void add(String deviceId, RecordedDomainCounter counter) {
            if (deviceId != null && deviceIds.size() < 32) {
                deviceIds.add(deviceId);
            }
            count += counter.getCount();
            if (counter.getCount() > 0) {
                if (counter.isBlocked()) {
                    dnsBlocked += counter.getCount();
                } else {
                    dnsAllowed += counter.getCount();
                }
            }
            patternBlocked += counter.getPatternBlocked();
            patternPassed += counter.getPatternPassed();
        }

        long totalActivity() {
            return count + patternBlocked + patternPassed;
        }

        String status() {
            if (dnsBlocked > 0 && dnsAllowed == 0) {
                return "blocked";
            }
            if (patternBlocked > 0 && patternPassed == 0) {
                return "blocked";
            }
            if (dnsBlocked > 0 && dnsAllowed > 0) {
                return "partiallyBlocked";
            }
            if (patternBlocked > 0 && patternPassed > 0) {
                return "partiallyBlocked";
            }
            return "allowed";
        }
    }

    private static final class DomainCountSummary {
        long allowed;
        long partiallyBlocked;
        long blocked;
        long total;
        long dnsRequests;
        long patternDecisions;
    }

    private static final class SslAggregate {
        boolean failed;
        boolean compareFailed;
        boolean occurrencesTruncated;
        long untimedConnections;
        long untimedCount;
        long windowErrors;
        long compareErrors;
        int failuresTruncatedCount;
        boolean failuresTruncated;
        String sourceStatus = SOURCE_MEASURED;
        String sourceReason;
        String appsStatus = SOURCE_MEASURED;
        String appsReason;
        Instant captureStart;
        List<HttpsResponse.FailureEntry> failures = new ArrayList<>();
        List<HttpsResponse.CategoryCount> categories = new ArrayList<>();
        List<HttpsResponse.AppEntry> apps = new ArrayList<>();
        List<TimedFailureOccurrence> windowTimedOccurrences = new ArrayList<>();
        List<TimedFailureOccurrence> compareTimedOccurrences = new ArrayList<>();
    }

    private static final class TimedFailureOccurrence {
        final Instant at;
        final List<String> categories;

        private TimedFailureOccurrence(Instant at, List<String> categories) {
            this.at = at;
            this.categories = categories;
        }
    }

    private static final class MatchedFailure {
        FailedConnection connection;
        long windowCount;
        long compareCount;
        List<String> categories;
    }

    private static final class TorSnapshot {
        String state = "unknown";
        Boolean controlConnectionAvailable;
        boolean enabled;
        int routedDeviceCount;
        List<String> exitNodeCountries = new ArrayList<>();
        String status = SOURCE_MISSING;
        String reason;
    }

    private static final class UpdateSnapshot {
        SystemResponse.UpdateInfo info;
        String state = "unknown";
        String status = SOURCE_MISSING;
        String reason;
    }

    private static final class ServiceSnapshot {
        List<SystemResponse.ServiceEntry> services = new ArrayList<>();
        boolean truncated;
        String state = "unknown";
        String status = SOURCE_MISSING;
        String reason;
    }
}
