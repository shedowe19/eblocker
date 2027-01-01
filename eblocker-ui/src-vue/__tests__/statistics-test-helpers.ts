import { reactive, ref } from 'vue';
import { vi } from 'vitest';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { AdminApiClient } from '../settings/services/AdminApi';
import { StatisticsService, type AnalysisContextEchoDto, type ComparisonDto } from '../settings/services/statistics';
import { settingsContextKey, type SettingsContext } from '../settings/context';
import { createMockFetch, type MockFetch } from './helpers';

export const CAPTURE_START = '2026-12-25T10:00:00Z';
export const BOOT_TIME = '2026-12-29T10:00:00Z';

export function echo(overrides: Record<string, unknown> = {}): AnalysisContextEchoDto {
    return {
        from: '2027-01-01T09:00:00Z',
        to: '2027-01-01T10:00:00Z',
        compareFrom: '2027-01-01T08:00:00Z',
        compareTo: '2027-01-01T09:00:00Z',
        bucketSeconds: 60,
        timezone: 'Europe/Berlin',
        deviceId: null,
        captureStart: CAPTURE_START,
        bootTime: BOOT_TIME,
        scope: 'window',
        ...overrides
    } as AnalysisContextEchoDto;
}

export function okComparison(compareValue = 10, delta = 5, deltaPercent = 50): ComparisonDto {
    return { status: 'ok', compareValue, delta, deltaPercent };
}

export function baseEnvelope(overrides: Record<string, unknown> = {}): Record<string, any> {
    const { context: contextOverride, sources: sourcesOverride, deviceFilter: filterOverride, sinceBoot: sinceBootOverride, series: seriesOverride, ...rest } = overrides;
    const context = echo((contextOverride as Record<string, unknown> | undefined) || {});
    const sources = sourcesOverride || [
        { id: 'dns.resolver', status: 'measured', captureStart: CAPTURE_START }
    ];
    return {
        ...rest,
        context: { ...context, sources },
        sources,
        deviceFilter: filterOverride || { requested: null, supported: true, applied: true, partial: false },
        sinceBoot: sinceBootOverride || [],
        series: seriesOverride || []
    };
}

export function overviewResponse(overrides: Record<string, any> = {}): Record<string, any> {
    const base = baseEnvelope(overrides);
    return {
        ...base,
        kpis: [
            {
                id: 'dns.queries', labelKey: 'ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.KPI.DNS_QUERIES',
                value: 120, unit: 'count', scope: 'window', status: 'measured', captureStart: CAPTURE_START,
                comparison: okComparison(100, 20, 20),
                link: { target: 'statistics:dns', view: 'dns', labelKey: 'ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.LINK.DNS' }
            },
            {
                id: 'filter.blocked', labelKey: 'ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.KPI.BLOCKED',
                value: 40, unit: 'count', scope: 'window', status: 'measured',
                comparison: { status: 'insufficientData', reason: 'no_data' },
                link: { target: 'statistics:firewall', view: 'firewall' }
            },
            {
                id: 'tor.state', labelKey: 'ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.KPI.TOR_STATE',
                value: 'active', unit: 'state', scope: 'window', status: 'measured', snapshotOnly: true,
                comparison: { status: 'unavailable', reason: 'snapshot_only' },
                link: { target: 'statistics:vpn-tor', view: 'vpn-tor' }
            }
        ],
        ...(overrides.kpis ? { kpis: overrides.kpis } : {}),
        sinceBoot: overrides.sinceBoot || [
            { id: 'system.uptimeSeconds', value: 1000, unit: 's', scope: 'sinceBoot', reference: BOOT_TIME, referenceKind: 'boot', status: 'measured' },
            { id: 'firewall.total.queries', value: 999, unit: 'count', scope: 'sinceBoot', reference: BOOT_TIME, referenceKind: 'lastReset', status: 'partial', reason: 'device_filter_partial' }
        ]
    };
}

export function devicesResponse(overrides: Record<string, any> = {}): Record<string, any> {
    const base = baseEnvelope(overrides);
    return {
        ...base,
        devices: overrides.devices || [
            {
                deviceId: 'device:1', name: 'Living Room', ips: ['192.168.1.10'], enabled: true, online: true,
                lastSeen: '2027-01-01T09:59:30Z', lastSeenStatus: 'measured',
                requests: 25, blocked: 5, allowed: 20, partiallyBlocked: 1,
                partiallyBlockedStatus: 'partial', partiallyBlockedReason: 'no_time_resolution',
                windowStatus: 'measured', windowReason: undefined, captureStart: CAPTURE_START,
                comparison: okComparison(10, 15, 150),
                recording: { enabled: true, start: '2026-12-31T09:40:00Z', end: '2027-01-01T10:00:00Z', status: 'measured' },
                domains: { allowed: 1, partiallyBlocked: 1, blocked: 1, total: 3, dnsRequests: 3, patternDecisions: 2, status: 'partial', reason: 'no_time_resolution' },
                routing: { tor: true, torEffective: true, vpnProfileId: 7, vpn: true, vpnEffective: false },
                link: { target: 'device-analysis', view: 'statistics:devices', labelKey: 'ADMINCONSOLE.DEVELOPER.STATISTICS.DEVICES.LINK.DEVICE_ANALYSIS', deviceId: 'device:1' }
            },
            {
                deviceId: 'device:2', name: 'No IP device', ips: [], enabled: false, online: false,
                lastSeen: null, lastSeenStatus: 'missing', lastSeenReason: 'no_data',
                requests: null, blocked: null, allowed: null, partiallyBlocked: null,
                partiallyBlockedStatus: 'missing', partiallyBlockedReason: 'no_data',
                windowStatus: 'partial', windowReason: 'no_data',
                recording: { enabled: false, status: 'missing', reason: 'no_data' },
                domains: { allowed: 0, partiallyBlocked: 0, blocked: 0, total: 0, status: 'missing', reason: 'no_data' },
                routing: { tor: false, torEffective: false, vpn: false, vpnEffective: false }
            }
        ],
        truncated: overrides.truncated === true
    };
}

export function dnsResponse(overrides: Record<string, any> = {}): Record<string, any> {
    const base = baseEnvelope({
        sources: [
            { id: 'dns.resolver', status: 'measured', captureStart: CAPTURE_START },
            { id: 'dns.cache', status: 'partial', reason: 'not_window_scoped', captureStart: CAPTURE_START },
            { id: 'dns.localZones', status: 'measured' }
        ],
        ...overrides
    });
    return {
        ...base,
        resolvers: overrides.resolvers || [
            {
                id: 'unbound', name: 'unbound', status: 'measured', captureStart: CAPTURE_START,
                summary: {
                    valid: 9, invalid: 0, timeout: 2, error: 1, total: 12,
                    medianMs: 42, averageMs: 46, minMs: 10, maxMs: 95,
                    rating: 'GOOD', reliabilityRating: 'HIGH', responseTimeRating: 'FAST', status: 'measured'
                },
                aggregateComparison: okComparison(6, 6, 100),
                nameservers: [
                    {
                        name: '9.9.9.9', status: 'measured', seriesId: 'dns.resolver.unbound.9.9.9.9',
                        summary: { valid: 9, invalid: 0, timeout: 2, error: 1, total: 12, medianMs: 42 },
                        comparison: {
                            status: 'ok', compareFrom: '2027-01-01T08:00:00Z', compareTo: '2027-01-01T09:00:00Z',
                            summary: { valid: 5, timeout: 1, total: 6, status: 'measured' }
                        }
                    },
                    {
                        name: '1.1.1.1', status: 'partial', reason: 'no_time_resolution', seriesId: 'dns.resolver.unbound.1.1.1.1',
                        summary: { valid: 0, timeout: 0, error: 0, total: 0 },
                        comparison: { status: 'unavailable', reason: 'no_time_resolution' }
                    }
                ]
            }
        ],
        series: overrides.series || [
            {
                id: 'dns.resolver.unbound.9.9.9.9', resolver: 'unbound', nameServer: '9.9.9.9', unit: 'count',
                scope: 'window', status: 'measured', captureStart: CAPTURE_START, resolutionSeconds: 15,
                points: [
                    { from: '2027-01-01T09:00:00Z', to: '2027-01-01T09:00:15Z', valid: 3, invalid: 0, timeout: 1, error: 0, medianMs: 40, noData: false },
                    { from: '2027-01-01T09:00:15Z', to: '2027-01-01T09:00:30Z', valid: 6, invalid: 0, timeout: 1, error: 1, noData: false },
                    { from: '2027-01-01T09:00:30Z', to: '2027-01-01T09:00:45Z', valid: 0, invalid: 0, timeout: 0, error: 0, noData: true }
                ],
                compareStatus: 'ok',
                comparePoints: [
                    { from: '2027-01-01T08:00:00Z', to: '2027-01-01T08:00:15Z', valid: 5, invalid: 0, timeout: 1, error: 0, noData: false }
                ]
            }
        ],
        cache: overrides.cache || {
            status: 'partial', reason: 'not_window_scoped', captureStart: CAPTURE_START,
            available: true, hits: 75, misses: 25, totalLookups: 100, hitRate: 75, hitRateStatus: 'measured',
            windowStart: '2027-01-01T09:00:00Z', windowEnd: '2027-01-01T10:00:00Z',
            windowStatus: 'partial', windowReason: 'not_window_scoped',
            comparison: { status: 'insufficientData', reason: 'not_window_scoped' },
            sinceBoot: { restarts: 3, flushes: 2, lastFlush: '2027-01-01T08:30:00Z', lastRestart: '2026-12-31T10:00:00Z', reference: BOOT_TIME, referenceKind: 'lastRestart', scope: 'sinceBoot', status: 'measured' }
        },
        localZones: overrides.localZones || [
            { zone: 'lan', hits: 4, errors: 1, latencyMsAvg: 10, latencyCount: 4 }
        ],
        localZonesTruncated: overrides.localZonesTruncated === true
    };
}

export function firewallResponse(overrides: Record<string, any> = {}): Record<string, any> {
    const base = baseEnvelope({
        sources: [
            { id: 'filter.statistics', status: 'measured', captureStart: CAPTURE_START },
            { id: 'domain.recorder', status: 'partial', reason: 'no_time_resolution' },
            { id: 'filter.total', status: 'measured' }
        ],
        ...overrides
    });
    return {
        ...base,
        totals: overrides.totals || {
            queries: 100, blocked: 30, allowed: 70, status: 'measured', captureStart: CAPTURE_START, source: 'filter.statistics'
        },
        domains: overrides.domains || {
            allowed: 1, partiallyBlocked: 1, blocked: 2, total: 4, dnsRequests: 4, patternDecisions: 2,
            status: 'partial', reason: 'no_time_resolution', recordingStart: '2026-12-31T09:40:00Z', recordingEnd: '2027-01-01T10:00:00Z'
        },
        topDomains: overrides.topDomains || [
            {
                domain: 'blocked.example', status: 'blocked', requests: 3, dnsRequests: 3, patternDecisions: 0,
                blockedRequests: 3, allowedRequests: 0, patternBlocked: 0, patternPassed: 0, deviceIds: ['device:1', 'device:2']
            },
            {
                domain: 'mixed.example', status: 'partiallyBlocked', requests: 2, dnsRequests: 2, patternDecisions: 1,
                blockedRequests: 1, allowedRequests: 1, patternBlocked: 1, patternPassed: 1, deviceIds: ['device:1']
            }
        ],
        totalDomains: overrides.totalDomains ?? 4,
        topDomainsTruncated: overrides.topDomainsTruncated === true,
        recording: overrides.recording || {
            enabled: true, start: '2026-12-31T09:40:00Z', end: '2027-01-01T10:00:00Z', captureStart: CAPTURE_START, status: 'measured'
        },
        comparison: overrides.comparison || okComparison(50, 50, 100),
        series: overrides.series || [
            {
                id: 'firewall.queries', labelKey: 'ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.SERIES.QUERIES',
                unit: 'count', scope: 'window', status: 'measured', captureStart: CAPTURE_START, resolutionSeconds: 60,
                points: [
                    { from: '2027-01-01T09:00:00Z', to: '2027-01-01T09:01:00Z', queries: 12, blocked: 3, allowed: 9 },
                    { from: '2027-01-01T09:01:00Z', to: '2027-01-01T09:02:00Z', queries: 8, blocked: 2, allowed: 6 }
                ]
            }
        ],
        sinceBoot: overrides.sinceBoot || [
            { id: 'firewall.total.queries', value: 500, unit: 'count', scope: 'sinceBoot', reference: '2026-12-30T10:00:00Z', referenceKind: 'lastReset', status: 'measured' },
            { id: 'firewall.recording.dnsRequests', value: 20, unit: 'count', scope: 'sinceBoot', reference: '2026-12-31T09:40:00Z', referenceKind: 'recordingStart', status: 'partial', reason: 'no_time_resolution' }
        ]
    };
}

export function httpsResponse(overrides: Record<string, any> = {}): Record<string, any> {
    const base = baseEnvelope({
        sources: [
            { id: 'ssl.recording', status: 'measured' },
            { id: 'ssl.failures', status: 'partial', reason: 'missing_timestamps' },
            { id: 'ssl.apps', status: 'measured' }
        ],
        ...overrides
    });
    return {
        ...base,
        recording: overrides.recording || { enabled: true, status: 'measured', snapshotOnly: true },
        windowErrorCount: overrides.windowErrorCount ?? 4,
        untimedConnections: overrides.untimedConnections ?? 1,
        captureStart: overrides.captureStart || CAPTURE_START,
        categories: overrides.categories || [
            { id: 'CERT_ERROR', count: 2 },
            { id: 'TLS_RESET', count: 1 },
            { id: 'OTHER', count: 1 }
        ],
        failures: overrides.failures || [
            {
                domain: 'cert.example', domains: ['cert.example'], deviceIds: ['device:1'], categories: ['CERT_ERROR'],
                occurrences: 2, firstOccurrence: '2027-01-01T09:30:00Z', lastOccurrence: '2027-01-01T09:50:00Z',
                totalKnown: 3, truncated: true, status: 'partial', reason: 'occurrences_truncated'
            }
        ],
        apps: overrides.apps || [
            { id: 1, name: 'Music App', domains: ['cert.example'], categories: ['CERT_ERROR'], occurrences: 2, status: 'measured' }
        ],
        totalFailures: overrides.totalFailures ?? 5,
        failuresTruncated: overrides.failuresTruncated === true,
        comparison: overrides.comparison || okComparison(1, 3, 300),
        links: overrides.links || [
            { target: 'sslFails', view: 'sslFails', labelKey: 'ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.LINK.SSL_FAILS' },
            { target: 'sslExceptions', view: 'sslExceptions', labelKey: 'ADMINCONSOLE.DEVELOPER.STATISTICS.HTTPS.LINK.SSL_EXCEPTIONS' }
        ],
        snapshotOnlyFields: overrides.snapshotOnlyFields || [
            { id: 'ssl.failures.untimed', reason: 'missing_timestamps' }
        ]
    };
}

export function vpnTorResponse(overrides: Record<string, any> = {}): Record<string, any> {
    const base = baseEnvelope({
        sources: [
            { id: 'tor.status', status: 'measured' },
            { id: 'tor.telemetry', status: 'missing', reason: 'not_instrumented' },
            { id: 'vpn.profiles', status: 'measured' },
            { id: 'vpn.server', status: 'measured' }
        ],
        ...overrides
    });
    return {
        ...base,
        tor: overrides.tor || {
            state: 'active', controlConnectionAvailable: true, enabled: true, routedDeviceCount: 1,
            exitNodeCountries: ['DE', 'FR'], status: 'measured',
            missing: [
                { id: 'tor.bootstrap', status: 'missing', reason: 'not_instrumented' },
                { id: 'tor.exit', status: 'missing', reason: 'not_instrumented' }
            ]
        },
        routedDevices: overrides.routedDevices || [
            { deviceId: 'device:1', name: 'Living Room', enabled: true, tor: true, torEffective: true, vpnProfileId: 7, vpn: true, vpnEffective: false, dnsPath: 'tor' }
        ],
        routedDevicesTruncated: overrides.routedDevicesTruncated === true,
        vpnProfiles: overrides.vpnProfiles || [
            { id: 7, name: 'Work VPN', enabled: true, temporary: false, status: 'measured', runtime: { active: true, up: true, exitStatus: 0, devices: ['device:2'] } }
        ],
        vpnProfilesTruncated: overrides.vpnProfilesTruncated === true,
        activeVpnRouting: overrides.activeVpnRouting || [
            { profileId: 7, name: 'Work VPN', up: true, devices: ['device:2'] }
        ],
        vpnServer: overrides.vpnServer || {
            status: 'measured', running: true, host: 'vpn.example.test', mappedPort: 1194, portForwardingMode: 'MANUAL'
        },
        comparison: overrides.comparison || { status: 'unavailable', reason: 'snapshot_only' },
        links: overrides.links || [
            { target: 'tor', view: 'tor', labelKey: 'ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.LINK.TOR' },
            { target: 'torDoctor', view: 'torDoctor', labelKey: 'ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.LINK.TOR_DOCTOR' },
            { target: 'vpnProfiles', view: 'vpn', labelKey: 'ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.LINK.VPN' }
        ],
        missingData: overrides.missingData || [
            { id: 'tor.bootstrap', status: 'missing', reason: 'not_instrumented' },
            { id: 'tor.exit', status: 'missing', reason: 'not_instrumented' }
        ]
    };
}

export function systemResponse(overrides: Record<string, any> = {}): Record<string, any> {
    const base = baseEnvelope({
        sources: [
            { id: 'system.info', status: 'measured' },
            { id: 'system.services', status: 'measured' },
            { id: 'system.update', status: 'measured' },
            { id: 'system.events', status: 'measured' }
        ],
        ...overrides
    });
    return {
        ...base,
        system: overrides.system || {
            status: 'measured', snapshotOnly: true, captureStart: CAPTURE_START,
            uptimeSeconds: 1000, loadAverage: 0.25, processors: 4,
            memoryTotalBytes: 8000000000, memoryAvailableBytes: 5000000000, memoryFreeBytes: 2000000000,
            diskPath: '/', diskTotalBytes: 100000000000, diskUsableBytes: 40000000000,
            interfaces: [{ name: 'eth0', displayName: 'Ethernet', up: true, loopback: false, addresses: ['192.168.1.1'] }],
            routes: [{ interfaceName: 'eth0', destination: '00000000', gateway: '192.168.1.254', mask: '00000000', flags: 3, metric: 0 }]
        },
        services: overrides.services || [
            { unit: 'eblocker-icapserver.service', activeState: 'active', subState: 'running', restarts: 0 }
        ],
        servicesTruncated: overrides.servicesTruncated === true,
        servicesStatus: overrides.servicesStatus || 'measured',
        servicesReason: overrides.servicesReason,
        update: overrides.update || {
            status: 'measured', snapshotOnly: true, state: 'idle', updatesAvailable: true, disabled: false,
            projectVersion: '4.6.14', listsPacketVersion: '2027.01', lastUpdateTime: '2027-01-01T08:00:00Z',
            updateablePackages: ['pkg-a']
        },
        events: overrides.events || [
            { type: 'POWER_FAILURE', timestamp: '2027-01-01T09:55:00Z' }
        ],
        eventsTruncated: overrides.eventsTruncated === true,
        comparison: overrides.comparison || { status: 'unavailable', reason: 'no_time_series' },
        sinceBoot: overrides.sinceBoot || [
            { id: 'system.uptimeSeconds', value: 1000, scope: 'sinceBoot', unit: 's', reference: BOOT_TIME, referenceKind: 'boot', status: 'measured' }
        ]
    };
}

export interface StatisticsTestContext {
    ctx: SettingsContext & Record<string, any>;
    i18n: ReturnType<typeof createI18n>;
    router: { current: any; goToState: ReturnType<typeof vi.fn> };
    device: { getAll: ReturnType<typeof vi.fn> };
    statistics: StatisticsService;
    mock: MockFetch;
    logger: Record<string, ReturnType<typeof vi.fn>>;
}

export function makeStatisticsTestContext(options: {
    language?: 'en' | 'de';
    routes?: Record<string, any>;
    fallback?: any;
    devices?: Array<Record<string, unknown>>;
    developerActive?: boolean;
    routerQuery?: Record<string, string>;
} = {}): StatisticsTestContext {
    const i18n = createI18n(settingsMessages, options.language || 'en');
    const mock = createMockFetch(options.routes || {}, options.fallback);
    const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
    const logger = { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
    const statistics = new StatisticsService(api, logger as any);
    const router = {
        current: ref({ name: 'developer', params: {}, query: options.routerQuery || {}, path: '#!/developer' }),
        goToState: vi.fn()
    };
    const device = {
        getAll: vi.fn(async () => ({
            data: options.devices || [
                { id: 'device:1', name: 'Living Room', ipAddresses: ['192.168.1.10'] },
                { id: 'device:2', name: 'Office', ipAddresses: ['192.168.1.11'] }
            ]
        }))
    };
    const developer = {
        state: reactive({ active: options.developerActive !== false, activatedAt: null as number | null }),
        isActive: () => developer.state.active === true
    };
    const ctx = {
        api,
        i18n,
        logger,
        router,
        device,
        developer,
        statistics,
        notifications: { info: vi.fn(), warning: vi.fn(), error: vi.fn() },
        dialogService: { confirm: vi.fn(async () => true) },
        fileDownload: {},
        registration: { hasProductKey: () => true },
        security: {},
        console: { isPageSpinner: vi.fn(), isGlobalSpinner: vi.fn(), initiallyShowNavBar: vi.fn() }
    } as unknown as SettingsContext & Record<string, any>;
    return { ctx, i18n, router, device, statistics, mock, logger };
}

export function provideSettings(ctx: SettingsContext & Record<string, any>) {
    return { provide: { [settingsContextKey]: ctx } };
}
