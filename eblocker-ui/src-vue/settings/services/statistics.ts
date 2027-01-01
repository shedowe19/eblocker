import { ApiError, type ApiResponse } from '../../shared/api/http';
import type { AdminApiClient } from './AdminApi';
import type { Logger } from '../logger';
import type { AnalysisContext } from './analysisContext';
import {
    DECISION_STATS_PATH,
    buildDecisionQueryString,
    decisionErrorKey,
    normalizeDecisionResponse,
    type DecisionRequestParams,
    type DecisionResponseDto
} from './firewallDecisions';

export const STATISTICS_BASE_PATH = '/api/adminconsole/developer/statistics';
export const STATISTICS_VIEWS = ['overview', 'devices', 'dns', 'firewall', 'https', 'vpn-tor', 'system'] as const;
export type StatisticsView = typeof STATISTICS_VIEWS[number];

export const STATISTICS_TIMEOUT_MS = 20000;

export interface StatisticsSourceDto {
    id: string;
    status?: string;
    reason?: string;
    captureStart?: string;
}

export interface AnalysisContextEchoDto {
    from: string;
    to: string;
    compareFrom?: string | null;
    compareTo?: string | null;
    bucketSeconds?: number;
    timezone?: string;
    deviceId?: string | null;
    captureStart?: string;
    bootTime?: string;
    scope?: string;
    sources?: StatisticsSourceDto[];
}

export interface DeviceFilterDto {
    requested?: string | null;
    supported?: boolean;
    applied?: boolean;
    partial?: boolean;
    reason?: string;
    precision?: string;
    unfilteredFields?: string[];
}

export interface ComparisonDto {
    status?: string;
    reason?: string;
    compareValue?: number | string | null;
    delta?: number | null;
    deltaPercent?: number | null;
    compareFrom?: string | null;
    compareTo?: string | null;
}

export interface SinceBootItemDto {
    id: string;
    value?: number | string | null;
    unit?: string;
    scope?: string;
    reference?: string | null;
    referenceKind?: string;
    status?: string;
    reason?: string;
    snapshotOnly?: boolean;
}

export interface StatisticsSeriesDto {
    id: string;
    labelKey?: string;
    resolver?: string;
    nameServer?: string;
    unit?: string;
    scope?: string;
    status?: string;
    reason?: string;
    captureStart?: string;
    resolutionSeconds?: number;
    snapshotOnly?: boolean;
    points?: Array<Record<string, unknown>>;
    compareStatus?: string;
    compareReason?: string;
    comparePoints?: Array<Record<string, unknown>>;
}

export interface StatisticsLinkHintDto {
    target?: string;
    view?: string;
    labelKey?: string;
    deviceId?: string;
}

export interface StatisticsEnvelopeDto {
    context?: AnalysisContextEchoDto;
    sources?: StatisticsSourceDto[];
    deviceFilter?: DeviceFilterDto;
    sinceBoot?: SinceBootItemDto[];
    series?: StatisticsSeriesDto[];
}

export interface KpiCardDto {
    id: string;
    labelKey?: string;
    value?: number | string | null;
    unit?: string;
    scope?: string;
    status?: string;
    reason?: string;
    captureStart?: string;
    snapshotOnly?: boolean;
    comparison?: ComparisonDto;
    link?: StatisticsLinkHintDto;
}

export interface OverviewResponseDto extends StatisticsEnvelopeDto {
    kpis?: KpiCardDto[];
}

export interface DeviceRecordingDto {
    enabled?: boolean;
    start?: string;
    end?: string;
    status?: string;
    reason?: string;
}

export interface DeviceDomainSummaryDto {
    allowed?: number;
    partiallyBlocked?: number;
    blocked?: number;
    total?: number;
    dnsRequests?: number;
    patternDecisions?: number;
    status?: string;
    reason?: string;
    recordingStart?: string;
    recordingEnd?: string;
}

export interface DeviceRoutingDto {
    tor?: boolean;
    torEffective?: boolean;
    vpnProfileId?: number | null;
    vpn?: boolean;
    vpnEffective?: boolean;
}

export interface DeviceRowDto {
    deviceId: string;
    name?: string;
    ips?: string[];
    enabled?: boolean;
    online?: boolean;
    lastSeen?: string | null;
    lastSeenStatus?: string;
    lastSeenReason?: string;
    requests?: number | null;
    blocked?: number | null;
    allowed?: number | null;
    partiallyBlocked?: number | null;
    partiallyBlockedStatus?: string;
    partiallyBlockedReason?: string;
    windowStatus?: string;
    windowReason?: string;
    captureStart?: string;
    comparison?: ComparisonDto;
    recording?: DeviceRecordingDto;
    domains?: DeviceDomainSummaryDto;
    routing?: DeviceRoutingDto;
    link?: StatisticsLinkHintDto;
}

export interface DevicesResponseDto extends StatisticsEnvelopeDto {
    devices?: DeviceRowDto[];
    truncated?: boolean;
}

export interface ResolverSummaryDto {
    valid?: number;
    invalid?: number;
    timeout?: number;
    error?: number;
    total?: number;
    medianMs?: number | null;
    averageMs?: number | null;
    minMs?: number | null;
    maxMs?: number | null;
    rating?: string | null;
    reliabilityRating?: string | null;
    responseTimeRating?: string | null;
    status?: string;
    reason?: string;
}

export interface TimeoutBreakdownDto {
    count?: number | null;
    total?: number | null;
    ratePercent?: number | null;
    rateStatus?: string;
    rateReason?: string;
    compareCount?: number | null;
    compareTotal?: number | null;
    compareRatePercent?: number | null;
    comparison?: ComparisonDto;
    rateComparison?: ComparisonDto;
}

export interface DnsCompareSeriesDto {
    id: string;
    windowSeriesId?: string;
    resolver?: string;
    nameServer?: string;
    unit?: string;
    scope?: string;
    status?: string;
    reason?: string;
    from?: string | null;
    to?: string | null;
    captureStart?: string;
    resolutionSeconds?: number | null;
    points?: Array<Record<string, unknown>>;
}

export interface NameServerComparisonDto {
    status?: string;
    reason?: string;
    summary?: ResolverSummaryDto;
    compareFrom?: string | null;
    compareTo?: string | null;
}

export interface NameServerEntryDto {
    name?: string;
    summary?: ResolverSummaryDto;
    comparison?: NameServerComparisonDto;
    timeouts?: TimeoutBreakdownDto;
    seriesId?: string;
    compareSeriesId?: string;
    status?: string;
    reason?: string;
}

export interface ResolverEntryDto {
    id?: string;
    name?: string;
    status?: string;
    reason?: string;
    captureStart?: string;
    summary?: ResolverSummaryDto;
    aggregateComparison?: ComparisonDto;
    timeouts?: TimeoutBreakdownDto;
    nameservers?: NameServerEntryDto[];
}

export interface DnsCacheSinceBootDto {
    restarts?: number | null;
    flushes?: number | null;
    lastFlush?: string | null;
    lastRestart?: string | null;
    reference?: string | null;
    referenceKind?: string;
    scope?: string;
    status?: string;
    reason?: string;
}

export interface DnsCacheDto {
    status?: string;
    reason?: string;
    captureStart?: string;
    note?: string;
    available?: boolean;
    hits?: number | null;
    misses?: number | null;
    totalLookups?: number | null;
    hitRate?: number | null;
    hitRateStatus?: string;
    hitRateReason?: string;
    windowStart?: string | null;
    windowEnd?: string | null;
    windowStatus?: string;
    windowReason?: string;
    comparison?: ComparisonDto;
    sinceBoot?: DnsCacheSinceBootDto;
    windowScoped?: boolean;
    windowScopedReason?: string;
    windowScopedNote?: string;
    windowCounters?: DnsWindowCountersDto;
}

export interface DnsWindowCountersDto {
    status?: string;
    reason?: string;
    captureStart?: string;
    from?: string | null;
    to?: string | null;
    binsStatus?: string;
    binsReason?: string;
    resolutionSeconds?: number | null;
    retentionSeconds?: number | null;
    flushIntervalSeconds?: number | null;
    coverageNote?: string;
    firstBin?: string | null;
    lastBin?: string | null;
    coveredFrom?: string | null;
    coveredTo?: string | null;
    binsIncluded?: number;
    boundaryBins?: number;
    boundaryPartial?: boolean;
    coveragePartial?: boolean;
    retentionTruncated?: boolean;
    compareBinsIncluded?: number;
    compareBoundaryBins?: number;
    compareBoundaryPartial?: boolean;
    compareCoveragePartial?: boolean;
    compareRetentionTruncated?: boolean;
    compareCoveredFrom?: string | null;
    compareCoveredTo?: string | null;
    hits?: number | null;
    misses?: number | null;
    totalLookups?: number | null;
    hitRate?: number | null;
    hitRateStatus?: string;
    hitRateReason?: string;
    compareHits?: number | null;
    compareMisses?: number | null;
    compareTotalLookups?: number | null;
    compareHitRate?: number | null;
    compareHitRateStatus?: string;
    compareHitRateReason?: string;
    comparison?: ComparisonDto;
    hitsComparison?: ComparisonDto;
    missesComparison?: ComparisonDto;
    hitRateComparison?: ComparisonDto;
}

export interface LocalZoneEntryDto {
    zone?: string;
    hits?: number;
    errors?: number;
    latencyMsAvg?: number;
    latencyCount?: number;
}

export interface DnsResponseDto extends StatisticsEnvelopeDto {
    resolvers?: ResolverEntryDto[];
    compareSeries?: DnsCompareSeriesDto[];
    cache?: DnsCacheDto;
    localZones?: LocalZoneEntryDto[];
    localZonesTruncated?: boolean;
}

export interface FirewallWindowTotalsDto {
    queries?: number | null;
    blocked?: number | null;
    allowed?: number | null;
    status?: string;
    reason?: string;
    captureStart?: string;
    source?: string;
}

export interface FirewallDomainTotalsDto {
    allowed?: number;
    partiallyBlocked?: number;
    blocked?: number;
    total?: number;
    dnsRequests?: number;
    patternDecisions?: number;
    status?: string;
    reason?: string;
    recordingStart?: string;
    recordingEnd?: string;
}

export interface TopDomainDto {
    domain?: string;
    status?: string;
    requests?: number;
    dnsRequests?: number;
    patternDecisions?: number;
    blockedRequests?: number;
    allowedRequests?: number;
    patternBlocked?: number;
    patternPassed?: number;
    deviceIds?: string[];
}

export interface FirewallWindowDomainsDto {
    domains?: FirewallDomainTotalsDto;
    topDomains?: TopDomainDto[];
    totalDomains?: number;
    topDomainsTruncated?: boolean;
    status?: string;
    reason?: string;
    resolutionSeconds?: number | null;
    from?: string | null;
    to?: string | null;
    coveredFrom?: string | null;
    coveredTo?: string | null;
    binsIncluded?: number;
    boundaryBins?: number;
    boundaryPartial?: boolean;
    captureStart?: string;
}

export interface FirewallRecordingDto {
    enabled?: boolean | null;
    start?: string;
    end?: string;
    captureStart?: string;
    status?: string;
    reason?: string;
}

export interface FirewallResponseDto extends StatisticsEnvelopeDto {
    totals?: FirewallWindowTotalsDto;
    domains?: FirewallDomainTotalsDto;
    topDomains?: TopDomainDto[];
    totalDomains?: number;
    topDomainsTruncated?: boolean;
    windowDomains?: FirewallWindowDomainsDto;
    recording?: FirewallRecordingDto;
    comparison?: ComparisonDto;
}

export interface HttpsRecordingDto {
    enabled?: boolean | null;
    status?: string;
    reason?: string;
    snapshotOnly?: boolean;
}

export interface HttpsFailureDto {
    domain?: string;
    domains?: string[];
    deviceIds?: string[];
    categories?: string[];
    occurrences?: number;
    firstOccurrence?: string | null;
    lastOccurrence?: string | null;
    totalKnown?: number;
    truncated?: boolean;
    status?: string;
    reason?: string;
}

export interface HttpsCategoryDto {
    id?: string;
    count?: number;
}

export interface HttpsAppDto {
    id?: number | null;
    name?: string;
    domains?: string[];
    categories?: string[];
    occurrences?: number;
    status?: string;
    reason?: string;
}

export interface HttpsSnapshotFieldDto {
    id?: string;
    reason?: string;
}

export interface HttpsResponseDto extends StatisticsEnvelopeDto {
    recording?: HttpsRecordingDto;
    failures?: HttpsFailureDto[];
    categories?: HttpsCategoryDto[];
    apps?: HttpsAppDto[];
    totalFailures?: number;
    failuresTruncated?: boolean;
    windowErrorCount?: number;
    untimedConnections?: number;
    captureStart?: string;
    comparison?: ComparisonDto;
    links?: StatisticsLinkHintDto[];
    snapshotOnlyFields?: HttpsSnapshotFieldDto[];
}

export interface VpnTorMissingFieldDto {
    id?: string;
    status?: string;
    reason?: string;
}

export interface VpnTorTorDto {
    state?: string;
    controlConnectionAvailable?: boolean | null;
    enabled?: boolean;
    routedDeviceCount?: number;
    exitNodeCountries?: string[];
    status?: string;
    reason?: string;
    missing?: VpnTorMissingFieldDto[];
}

export interface VpnTorRoutedDeviceDto {
    deviceId?: string;
    name?: string;
    enabled?: boolean;
    tor?: boolean;
    torEffective?: boolean;
    vpnProfileId?: number | null;
    vpn?: boolean;
    vpnEffective?: boolean;
    dnsPath?: string;
}

export interface VpnTorProfileRuntimeDto {
    active?: boolean | null;
    up?: boolean | null;
    exitStatus?: number | null;
    devices?: string[];
}

export interface VpnTorProfileDto {
    id?: number | null;
    name?: string;
    enabled?: boolean;
    temporary?: boolean;
    status?: string;
    reason?: string;
    runtime?: VpnTorProfileRuntimeDto;
}

export interface VpnTorActiveRoutingDto {
    profileId?: number | null;
    name?: string;
    up?: boolean;
    devices?: string[];
}

export interface VpnTorServerDto {
    status?: string;
    reason?: string;
    running?: boolean | null;
    firstStart?: boolean | null;
    host?: string | null;
    mappedPort?: number | null;
    externalAddressType?: string | null;
    portForwardingMode?: string | null;
}

export interface VpnTorResponseDto extends StatisticsEnvelopeDto {
    tor?: VpnTorTorDto;
    routedDevices?: VpnTorRoutedDeviceDto[];
    routedDevicesTruncated?: boolean;
    vpnProfiles?: VpnTorProfileDto[];
    vpnProfilesTruncated?: boolean;
    activeVpnRouting?: VpnTorActiveRoutingDto[];
    vpnServer?: VpnTorServerDto;
    links?: StatisticsLinkHintDto[];
    missingData?: VpnTorMissingFieldDto[];
    comparison?: ComparisonDto;
}

export interface SystemInterfaceDto {
    name?: string;
    displayName?: string;
    up?: boolean;
    loopback?: boolean;
    addresses?: string[];
}

export interface SystemRouteDto {
    interfaceName?: string;
    destination?: string;
    gateway?: string;
    mask?: string;
    flags?: number;
    metric?: number;
}

export interface SystemSnapshotDto {
    status?: string;
    reason?: string;
    snapshotOnly?: boolean;
    captureStart?: string;
    uptimeSeconds?: number | null;
    loadAverage?: number | null;
    processors?: number | null;
    memoryTotalBytes?: number | null;
    memoryAvailableBytes?: number | null;
    memoryFreeBytes?: number | null;
    diskPath?: string;
    diskTotalBytes?: number | null;
    diskUsableBytes?: number | null;
    interfaces?: SystemInterfaceDto[];
    interfacesTruncated?: boolean;
    routes?: SystemRouteDto[];
    routesTruncated?: boolean;
}

export interface SystemServiceDto {
    unit?: string;
    activeState?: string;
    subState?: string;
    restarts?: number;
}

export interface SystemUpdateDto {
    status?: string;
    reason?: string;
    snapshotOnly?: boolean;
    state?: string;
    updating?: boolean | null;
    downloading?: boolean | null;
    checking?: boolean | null;
    recovering?: boolean | null;
    updatesAvailable?: boolean | null;
    automaticUpdatesActivated?: boolean | null;
    automaticUpdatesAllowed?: boolean | null;
    disabled?: boolean | null;
    lastUpdateAttemptFailed?: boolean | null;
    lastAutomaticUpdate?: string | null;
    nextAutomaticUpdate?: string | null;
    projectVersion?: string;
    listsPacketVersion?: string;
    lastUpdateTime?: string | null;
    updateablePackages?: string[];
    updateablePackagesTruncated?: boolean;
}

export interface SystemEventDto {
    type?: string;
    timestamp?: string;
}

export interface SystemResponseDto extends StatisticsEnvelopeDto {
    system?: SystemSnapshotDto;
    services?: SystemServiceDto[];
    servicesTruncated?: boolean;
    servicesStatus?: string;
    servicesReason?: string;
    update?: SystemUpdateDto;
    events?: SystemEventDto[];
    eventsTruncated?: boolean;
    comparison?: ComparisonDto;
}

export interface StatisticsResponseMap {
    overview: OverviewResponseDto;
    devices: DevicesResponseDto;
    dns: DnsResponseDto;
    firewall: FirewallResponseDto;
    https: HttpsResponseDto;
    'vpn-tor': VpnTorResponseDto;
    system: SystemResponseDto;
}

export function isStatisticsView(value: unknown): value is StatisticsView {
    return typeof value === 'string' && (STATISTICS_VIEWS as readonly string[]).includes(value);
}

export function statisticsEndpoint(view: StatisticsView): string {
    return STATISTICS_BASE_PATH + '/' + view;
}

/*
 * Builds only the six API context query keys. UI-only route keys (tab, view,
 * returnTo, ...) and the #99 marker are never sent to the statistics API.
 */
export function buildStatisticsQuery(context: AnalysisContext): string {
    const params = new URLSearchParams();
    const range = context.range || {};
    if (range.from && range.to) {
        params.set('from', range.from);
        params.set('to', range.to);
    } else {
        params.set('preset', range.preset || '1h');
    }
    params.set('compare', context.compare || 'previous');
    params.set('unit', context.unit || 'auto');
    if (context.deviceId) {
        params.set('deviceId', context.deviceId);
    }
    return params.toString();
}

export function statisticsRequestPath(view: StatisticsView, context: AnalysisContext): string {
    const query = buildStatisticsQuery(context);
    return statisticsEndpoint(view) + (query ? '?' + query : '');
}

export const STATISTICS_ERROR_PREFIX = 'ADMINCONSOLE.DEVELOPER.STATISTICS.ERROR.';

const BACKEND_ERROR_MAP: Record<string, string> = {
    'adminconsole.statistics.error.invalidrequest': 'INVALID_REQUEST',
    'adminconsole.statistics.error.requesttoolarge': 'REQUEST_TOO_LARGE',
    'adminconsole.diagnostics.error.invalidcontext': 'INVALID_CONTEXT',
    'adminconsole.diagnostics.error.invaliddevice': 'INVALID_DEVICE',
    'adminconsole.diagnostics.error.rangeunavailable': 'RANGE_UNAVAILABLE',
    'adminconsole.developer.error.inactive': 'INACTIVE'
};

export function isStatisticsAborted(error: unknown): boolean {
    if (error instanceof ApiError) {
        return error.status === 0 && error.statusText === 'aborted';
    }
    if (error && typeof error === 'object' && (error as { name?: string }).name === 'AbortError') {
        return true;
    }
    return false;
}

export function statisticsBackendKey(error: unknown): string {
    if (error instanceof ApiError) {
        if (typeof error.data === 'string') {
            return error.data.trim();
        }
        if (error.data && typeof error.data === 'object') {
            const record = error.data as Record<string, unknown>;
            if (typeof record.error === 'string') {
                return record.error.trim();
            }
            if (typeof record.key === 'string') {
                return record.key.trim();
            }
        }
    }
    if (typeof error === 'string') {
        return error.trim();
    }
    return '';
}

export function isStatisticsInactiveError(error: unknown): boolean {
    if (error instanceof ApiError && error.status === 403) {
        const key = statisticsBackendKey(error).toLowerCase();
        return key === 'adminconsole.developer.error.inactive' || key === '';
    }
    const key = statisticsBackendKey(error).toLowerCase();
    return key === 'adminconsole.developer.error.inactive';
}

export function statisticsErrorKey(error: unknown): string {
    const raw = statisticsBackendKey(error);
    const lowered = raw.toLowerCase();
    if (BACKEND_ERROR_MAP[lowered]) {
        return STATISTICS_ERROR_PREFIX + BACKEND_ERROR_MAP[lowered];
    }
    if (error instanceof ApiError) {
        if (error.statusText === 'timeout' || (error.status === 0 && error.statusText === 'aborted')) {
            return STATISTICS_ERROR_PREFIX + 'NETWORK';
        }
        if (error.status === 0) {
            return STATISTICS_ERROR_PREFIX + 'NETWORK';
        }
        if (error.status === 403) {
            return STATISTICS_ERROR_PREFIX + 'INACTIVE';
        }
    }
    return STATISTICS_ERROR_PREFIX + 'UNKNOWN';
}

export class StatisticsService {
    constructor(
        private readonly api: AdminApiClient,
        private readonly logger: Logger
    ) {}

    getOverview(context: AnalysisContext, signal?: AbortSignal): Promise<ApiResponse<OverviewResponseDto>> {
        return this.fetch('overview', context, signal);
    }

    getDevices(context: AnalysisContext, signal?: AbortSignal): Promise<ApiResponse<DevicesResponseDto>> {
        return this.fetch('devices', context, signal);
    }

    getDns(context: AnalysisContext, signal?: AbortSignal): Promise<ApiResponse<DnsResponseDto>> {
        return this.fetch('dns', context, signal);
    }

    getFirewall(context: AnalysisContext, signal?: AbortSignal): Promise<ApiResponse<FirewallResponseDto>> {
        return this.fetch('firewall', context, signal);
    }

    getFirewallDecisions(
        query: DecisionRequestParams,
        signal?: AbortSignal
    ): Promise<ApiResponse<DecisionResponseDto>> {
        const search = buildDecisionQueryString(query, { includeDeviceId: true });
        const path = DECISION_STATS_PATH + (search ? '?' + search : '');
        return this.api.get<unknown>(path, { timeoutMs: STATISTICS_TIMEOUT_MS, signal })
            .then((response) => ({
                ...response,
                data: normalizeDecisionResponse(response.data)
            }))
            .catch((error) => {
                if (!isStatisticsAborted(error)) {
                    this.logger.warn('Unable to load firewall decisions', decisionErrorKey(error, 'statistics'));
                }
                throw error;
            });
    }

    getHttps(context: AnalysisContext, signal?: AbortSignal): Promise<ApiResponse<HttpsResponseDto>> {
        return this.fetch('https', context, signal);
    }

    getVpnTor(context: AnalysisContext, signal?: AbortSignal): Promise<ApiResponse<VpnTorResponseDto>> {
        return this.fetch('vpn-tor', context, signal);
    }

    getSystem(context: AnalysisContext, signal?: AbortSignal): Promise<ApiResponse<SystemResponseDto>> {
        return this.fetch('system', context, signal);
    }

    getPanel<K extends StatisticsView>(
        view: K,
        context: AnalysisContext,
        signal?: AbortSignal
    ): Promise<ApiResponse<StatisticsResponseMap[K]>> {
        return this.fetch(view as StatisticsView, context, signal) as Promise<ApiResponse<StatisticsResponseMap[K]>>;
    }

    private fetch<T>(view: StatisticsView, context: AnalysisContext, signal?: AbortSignal): Promise<ApiResponse<T>> {
        const path = statisticsRequestPath(view, context);
        return this.api.get<T>(path, { timeoutMs: STATISTICS_TIMEOUT_MS, signal })
            .catch((error) => {
                if (!isStatisticsAborted(error)) {
                    this.logger.warn('Unable to load developer statistics', statisticsErrorKey(error));
                }
                throw error;
            });
    }
}
