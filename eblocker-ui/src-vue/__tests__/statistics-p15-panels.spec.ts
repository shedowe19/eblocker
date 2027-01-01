import { afterEach, describe, expect, it } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import type { AnalysisContext } from '../settings/services/analysisContext';
import StatisticsDnsPanel from '../settings/components/developer/statistics/StatisticsDnsPanel.vue';
import StatisticsFirewallPanel from '../settings/components/developer/statistics/StatisticsFirewallPanel.vue';
import StatisticsHttpsPanel from '../settings/components/developer/statistics/StatisticsHttpsPanel.vue';
import {
    CAPTURE_START,
    dnsResponse,
    firewallResponse,
    httpsResponse,
    makeStatisticsTestContext,
    provideSettings
} from './statistics-test-helpers';

const DEFAULT_CONTEXT: AnalysisContext = {
    range: { preset: '1h' },
    compare: 'previous',
    unit: 'auto'
};

let wrapper: VueWrapper | undefined;
afterEach(() => {
    wrapper?.unmount();
    wrapper = undefined;
});

function mountPanel(component: any, props: Record<string, any>, language: 'en' | 'de' = 'en') {
    const testCtx = makeStatisticsTestContext({ language });
    wrapper = mount(component, {
        props: {
            requestedContext: DEFAULT_CONTEXT,
            loading: false,
            error: null,
            ...props
        },
        global: provideSettings(testCtx.ctx)
    });
    return { wrapper, ...testCtx };
}

function flatText(w: { text(): string }): string {
    return w.text().replace(/\s+/g, ' ').trim();
}

function dnsP15Cache() {
    return {
        status: 'partial',
        reason: 'not_window_scoped',
        captureStart: CAPTURE_START,
        available: true,
        hits: 75,
        misses: 25,
        totalLookups: 100,
        hitRate: 75,
        hitRateStatus: 'measured',
        windowStart: '2027-01-01T09:00:00Z',
        windowEnd: '2027-01-01T10:00:00Z',
        windowStatus: 'partial',
        windowReason: 'not_window_scoped',
        comparison: { status: 'insufficientData', reason: 'not_window_scoped' },
        sinceBoot: {
            restarts: 3, flushes: 2, lastFlush: '2027-01-01T08:30:00Z', lastRestart: '2026-12-31T10:00:00Z',
            reference: CAPTURE_START, referenceKind: 'lastRestart', scope: 'sinceBoot', status: 'measured'
        },
        windowScoped: false,
        windowScopedReason: 'no_time_dimension',
        windowScopedNote: 'CoreDNS cachestats has no time dimension',
        windowCounters: {
            status: 'missing',
            reason: 'no_time_dimension',
            captureStart: CAPTURE_START,
            from: '2027-01-01T09:00:00Z',
            to: '2027-01-01T10:00:00Z',
            hitRateStatus: 'missing',
            hitRateReason: 'no_time_dimension',
            comparison: {
                status: 'insufficientData',
                reason: 'not_window_scoped',
                compareFrom: '2027-01-01T08:00:00Z',
                compareTo: '2027-01-01T09:00:00Z'
            }
        }
    };
}

function dnsP15Data() {
    return dnsResponse({
        sources: [
            { id: 'dns.resolver', status: 'partial', reason: 'partial_sources', captureStart: CAPTURE_START },
            { id: 'dns.cache', status: 'partial', reason: 'not_window_scoped', captureStart: CAPTURE_START }
        ],
        resolvers: [
            {
                id: 'unbound', name: 'unbound', status: 'measured', captureStart: CAPTURE_START,
                summary: { valid: 9, invalid: 0, timeout: 2, error: 1, total: 12, medianMs: 42, rating: 'GOOD', status: 'measured' },
                aggregateComparison: { status: 'ok', compareValue: 6, delta: 6, deltaPercent: 100 },
                timeouts: {
                    count: 2, total: 12, ratePercent: 16.67, rateStatus: 'measured',
                    compareCount: 1, compareTotal: 6, compareRatePercent: 16.67,
                    comparison: { status: 'ok', compareValue: 1, delta: 1, deltaPercent: 100 },
                    rateComparison: { status: 'ok', compareValue: 16.67, delta: 0, deltaPercent: 0 }
                },
                nameservers: [
                    {
                        name: '9.9.9.9', status: 'measured', seriesId: 'dns.resolver.unbound.9.9.9.9',
                        compareSeriesId: 'dns.compare.unbound.9.9.9.9',
                        summary: { valid: 9, invalid: 0, timeout: 2, error: 1, total: 12 },
                        timeouts: {
                            count: 2, total: 12, ratePercent: 16.67, rateStatus: 'measured',
                            compareCount: 1, compareTotal: 6, compareRatePercent: 16.67,
                            comparison: { status: 'ok', compareValue: 1, delta: 1, deltaPercent: 100 },
                            rateComparison: { status: 'ok', compareValue: 16.67, delta: 0, deltaPercent: 0 }
                        },
                        comparison: {
                            status: 'ok', compareFrom: '2027-01-01T08:00:00Z', compareTo: '2027-01-01T09:00:00Z',
                            summary: { valid: 5, timeout: 1, total: 6, status: 'measured' }
                        }
                    },
                    {
                        name: '1.1.1.1', status: 'partial', reason: 'no_time_resolution',
                        seriesId: 'dns.resolver.unbound.1.1.1.1',
                        summary: { valid: 0, timeout: 0, error: 0, total: 0 },
                        timeouts: {
                            count: 0, total: 0, rateStatus: 'missing', rateReason: 'no_denominator',
                            comparison: { status: 'unavailable', reason: 'source_unavailable' },
                            rateComparison: { status: 'unavailable', reason: 'source_unavailable' }
                        },
                        comparison: { status: 'unavailable', reason: 'no_time_resolution' }
                    }
                ]
            }
        ],
        compareSeries: [
            {
                id: 'dns.compare.unbound.9.9.9.9',
                windowSeriesId: 'dns.resolver.unbound.9.9.9.9',
                resolver: 'unbound', nameServer: '9.9.9.9', unit: 'count', scope: 'compare',
                status: 'ok', reason: undefined,
                from: '2027-01-01T08:00:00Z', to: '2027-01-01T09:00:00Z',
                captureStart: CAPTURE_START, resolutionSeconds: 15,
                points: [
                    { from: '2027-01-01T08:00:00Z', to: '2027-01-01T08:00:15Z', valid: 5, invalid: 0, timeout: 1, error: 0, total: 6, timeoutRatePercent: 16.67, noData: false }
                ]
            }
        ],
        series: [
            {
                id: 'dns.resolver.unbound.9.9.9.9', resolver: 'unbound', nameServer: '9.9.9.9', unit: 'count',
                scope: 'window', status: 'measured', captureStart: CAPTURE_START, resolutionSeconds: 15,
                points: [
                    { from: '2027-01-01T09:00:00Z', to: '2027-01-01T09:00:15Z', valid: 3, invalid: 0, timeout: 1, error: 0, total: 4, timeoutRatePercent: 25, noData: false },
                    { from: '2027-01-01T09:00:15Z', to: '2027-01-01T09:00:30Z', valid: 6, invalid: 0, timeout: 1, error: 1, total: 8, timeoutRatePercent: 12.5, noData: false }
                ],
                compareStatus: 'ok',
                comparePoints: [
                    { from: '2027-01-01T08:00:00Z', to: '2027-01-01T08:00:15Z', valid: 5, invalid: 0, timeout: 1, error: 0, total: 6, timeoutRatePercent: 16.67, noData: false }
                ]
            }
        ],
        cache: dnsP15Cache()
    });
}

describe('DNS P1.5 timeout breakdown, compare series and cache window model', () => {
    it('renders timeout breakdowns, compare rates, per-point total/rate and aligned compare series', () => {
        const mounted = mountPanel(StatisticsDnsPanel, { data: dnsP15Data() });
        const text = flatText(mounted.wrapper);
        expect(text).toContain('Timeout breakdown');
        const resolverBreakdown = mounted.wrapper.get('[data-timeout-breakdown="resolver"]');
        expect(resolverBreakdown.text()).toContain('16.67 %');
        expect(resolverBreakdown.text()).toContain('Comparison: 1 / 6 timeouts, rate 16.67 %');
        expect(resolverBreakdown.text()).toContain('Timeout comparison');
        expect(resolverBreakdown.text()).toContain('Rate comparison');
        expect(resolverBreakdown.text()).toContain('+1 (+100 %)');
        const nsBreakdown = mounted.wrapper.get('[data-timeout-breakdown="nameserver-9.9.9.9"]');
        expect(nsBreakdown.text()).toContain('16.67 %');
        expect(nsBreakdown.text()).toContain('Rate comparison');
        const missingBreakdown = mounted.wrapper.get('[data-timeout-breakdown="nameserver-1.1.1.1"]');
        expect(missingBreakdown.text()).toContain('not available');
        expect(missingBreakdown.text()).toContain('no denominator');
        expect(missingBreakdown.text()).toContain('source unavailable');

        const compareMeta = mounted.wrapper.get('[data-compare-series-id="dns.compare.unbound.9.9.9.9"]');
        expect(compareMeta.text()).toContain('dns.compare.unbound.9.9.9.9');
        expect(compareMeta.text()).toContain('15 seconds');
        expect(compareMeta.text()).toContain('Comparison series');
        const charts = mounted.wrapper.findAll('svg[role="img"]');
        expect(charts.length).toBeGreaterThanOrEqual(2);
        const labels = charts.map((chart) => chart.attributes('aria-label') || '');
        expect(labels.some((label) => label.includes('DNS comparison: unbound / 9.9.9.9'))).toBe(true);
        expect(labels.some((label) => label.includes('DNS counts: unbound / 9.9.9.9'))).toBe(true);
        expect(text).toContain('DNS comparison: unbound / 9.9.9.9');
        expect(text).toContain('25 %');
        expect(text).toContain('12.5 %');
        expect(text).toContain('16.67 %');
        expect(text).not.toContain('DNS comparison follows with #96');
    });

    it('renders the honest cache window-unavailable note while keeping snapshot and since-boot values', () => {
        const mounted = mountPanel(StatisticsDnsPanel, { data: dnsP15Data() });
        const text = flatText(mounted.wrapper);
        expect(text).toContain('Window values not available: this CoreDNS version provides no cache time bins (legacy cumulative counters only)');
        expect(mounted.wrapper.get('[data-cache-window-note]').text()).toContain('no cache time bins');
        const cache = mounted.wrapper.get('[data-dns-cache]');
        expect(cache.text()).toContain('no time dimension');
        expect(cache.text()).toContain('not window-scoped');
        expect(cache.text()).toContain('75 %');
        expect(cache.text()).toContain('75');
        expect(mounted.wrapper.get('.settings-statistics-since-boot').text()).toContain('DNS cache restarts');
        expect(mounted.wrapper.get('[data-cache-window]').text()).toContain('Window values');
        expect(mounted.wrapper.get('[data-cache-window]').text()).toContain('too little data');
        expect(mounted.wrapper.get('[data-cache-window]').text()).toContain('not window-scoped');
    });

    it('renders German cache window wording and timeout labels', () => {
        const mounted = mountPanel(StatisticsDnsPanel, { data: dnsP15Data() }, 'de');
        const text = flatText(mounted.wrapper);
        expect(text).toContain('Fensterwerte nicht verfügbar: Diese CoreDNS-Version liefert keine Cache-Zeit-Bins (nur kumulative Altwerte)');
        expect(text).toContain('Timeout-Aufschlüsselung');
        expect(text).toContain('Quotenvergleich');
        expect(text).toContain('DNS-Vergleich: unbound / 9.9.9.9');
    });

    it('shows window cache counters when windowScoped is true in a future source', () => {
        const cache: Record<string, any> = dnsP15Cache();
        cache.windowScoped = true;
        delete cache.windowScopedReason;
        cache.windowCounters = {
            ...cache.windowCounters,
            status: 'measured',
            reason: undefined,
            hits: 10,
            misses: 5,
            totalLookups: 15,
            hitRate: 66.67,
            hitRateStatus: 'measured',
            hitRateReason: undefined
        };
        const data = dnsP15Data();
        data.cache = cache as any;
        const mounted = mountPanel(StatisticsDnsPanel, { data });
        const cacheWindow = mounted.wrapper.get('[data-cache-window]');
        expect(cacheWindow.text()).toContain('66.67 %');
        expect(cacheWindow.text()).not.toContain('Window values not available');
        expect(cacheWindow.find('[data-cache-window-table]').exists()).toBe(true);
        expect(mounted.wrapper.find('[data-cache-legacy-title]').exists()).toBe(true);
        expect(mounted.wrapper.find('[data-cache-snapshot-note]').exists()).toBe(false);
        expect(cacheWindow.text()).not.toContain('Cache counters are a snapshot');
    });

    it('renders an unavailable compareSeries status/reason without a comparison chart', () => {
        const data = dnsP15Data();
        data.compareSeries = [{
            id: 'dns.compare.unbound.9.9.9.9',
            windowSeriesId: 'dns.resolver.unbound.9.9.9.9',
            resolver: 'unbound',
            nameServer: '9.9.9.9',
            unit: 'count',
            scope: 'compare',
            status: 'unavailable',
            reason: 'no_comparison',
            points: []
        }] as any;
        data.series = [{
            ...data.series[0],
            compareStatus: 'unavailable',
            compareReason: 'no_comparison',
            comparePoints: []
        }] as any;
        const mounted = mountPanel(StatisticsDnsPanel, { data });
        const text = flatText(mounted.wrapper);
        expect(text).toContain('not available');
        expect(text).toContain('no comparison selected');
        expect(mounted.wrapper.find('[data-compare-series-id="dns.compare.unbound.9.9.9.9"]').exists()).toBe(true);
        expect(mounted.wrapper.findAll('svg[role="img"]')).toHaveLength(1);
        expect(mounted.wrapper.find('[data-compare-series-id]').text()).toContain('dns.compare.unbound.9.9.9.9');
    });

    it('keeps legacy DNS rendering when P1.5 optional fields are absent', () => {
        const mounted = mountPanel(StatisticsDnsPanel, { data: dnsResponse() });
        expect(mounted.wrapper.find('[data-timeout-breakdown]').exists()).toBe(false);
        expect(mounted.wrapper.find('[data-cache-window]').exists()).toBe(false);
        expect(mounted.wrapper.find('[data-compare-series-id]').exists()).toBe(false);
        const text = flatText(mounted.wrapper);
        expect(text).toContain('unbound');
        expect(text).toContain('Cache counters are a snapshot');
        expect(text).toContain('Comparison total: 6');
        expect(text).not.toContain('DNS comparison follows with #96');
    });
});

function firewallWindowDomains(overrides: Record<string, any> = {}) {
    return {
        domains: {
            allowed: 2, partiallyBlocked: 2, blocked: 0, total: 4, dnsRequests: 5, patternDecisions: 2,
            status: 'partial', reason: 'bin_resolution',
            recordingStart: '2027-01-01T08:30:00Z', recordingEnd: '2027-01-01T10:00:00Z'
        },
        topDomains: [
            {
                domain: 'window.example', status: 'partiallyBlocked', requests: 2, dnsRequests: 1, patternDecisions: 1,
                blockedRequests: 1, allowedRequests: 1, patternBlocked: 1, patternPassed: 1, deviceIds: ['device:1']
            }
        ],
        totalDomains: 4,
        topDomainsTruncated: false,
        status: 'partial',
        reason: 'bin_resolution',
        resolutionSeconds: 3600,
        from: '2027-01-01T09:00:00Z',
        to: '2027-01-01T10:00:00Z',
        coveredFrom: '2027-01-01T08:30:00Z',
        coveredTo: '2027-01-01T10:00:00Z',
        binsIncluded: 3,
        boundaryBins: 1,
        boundaryPartial: true,
        captureStart: CAPTURE_START,
        ...overrides
    };
}

describe('Firewall P1.5 windowDomains', () => {
    it('renders windowDomains bin markers alongside legacy full-recording blocks and device-filter notes', () => {
        const mounted = mountPanel(StatisticsFirewallPanel, {
            data: firewallResponse({
                sources: [
                    { id: 'filter.statistics', status: 'measured', captureStart: CAPTURE_START },
                    { id: 'domain.recorder', status: 'partial', reason: 'no_time_resolution' },
                    { id: 'domain.recorder.window', status: 'partial', reason: 'bin_resolution', captureStart: '2027-01-01T08:30:00Z' },
                    { id: 'filter.total', status: 'partial', reason: 'device_filter_partial' }
                ],
                deviceFilter: {
                    requested: 'device:1', supported: true, applied: true, partial: true, precision: 'partial',
                    reason: 'device_filter_partial',
                    unfilteredFields: ['sinceBoot:firewall.total.queries', 'sinceBoot:firewall.total.blocked']
                },
                windowDomains: firewallWindowDomains()
            }),
            requestedContext: { range: { preset: '1h' }, compare: 'previous', unit: 'auto', deviceId: 'device:1' }
        });
        const text = flatText(mounted.wrapper);
        expect(text).toContain('Window domains (recording bins)');
        expect(text).toContain('Derived from coarse domain recorder bins, not per-request resolution.');
        expect(text).toContain('partial');
        expect(text).toContain('bin resolution');
        expect(mounted.wrapper.get('[data-firewall-window-domains]').text()).toContain('Bin resolution: hour');
        expect(text).toContain('Bins included: 3, boundary bins: 1');
        expect(text).toContain('Boundary bins may include requests outside the selected window.');
        expect(text).toContain('No comparison for window domains (follows with #97).');
        expect(text).toContain('window.example');
        expect(text).toContain('4 domains in total');
        expect(mounted.wrapper.get('[data-firewall-window-domains]').text()).toContain('Window:');
        expect(mounted.wrapper.get('[data-firewall-window-domains]').text()).toContain('Coverage:');
        expect(mounted.wrapper.get('[data-window-domain="window.example"]').text()).toContain('partially blocked');
        expect(mounted.wrapper.get('[data-source-id="domain.recorder.window"]').text()).toContain('Domain recorder (window)');
        expect(mounted.wrapper.get('[data-source-id="domain.recorder.window"]').text()).toContain('bin resolution');
        expect(text).toContain('Device filter is only partially applied');
        expect(text).toContain('sinceBoot:firewall.total.queries');
        expect(text).toContain('sinceBoot:firewall.total.blocked');
        // Legacy full-recording blocks stay visible and separated
        expect(mounted.wrapper.get('[data-firewall-domains]').text()).toContain('Domains (full recording)');
        expect(mounted.wrapper.find('[data-domain="blocked.example"]').exists()).toBe(true);
        expect(text).toContain('No time resolution');
    });

    it('renders windowDomains missing/no_data and source_unavailable markers honestly', () => {
        const empty = mountPanel(StatisticsFirewallPanel, {
            data: firewallResponse({
                windowDomains: firewallWindowDomains({
                    domains: { allowed: 0, partiallyBlocked: 0, blocked: 0, total: 0, dnsRequests: 0, patternDecisions: 0, status: 'missing', reason: 'no_data' },
                    topDomains: [],
                    totalDomains: 0,
                    status: 'missing',
                    reason: 'no_data',
                    resolutionSeconds: null,
                    coveredFrom: null,
                    coveredTo: null,
                    binsIncluded: 0,
                    boundaryBins: 0,
                    boundaryPartial: false
                })
            })
        });
        const emptyText = flatText(empty.wrapper);
        expect(emptyText).toContain('missing');
        expect(emptyText).toContain('no data');
        expect(emptyText).toContain('No recorded domain bins in this window.');
        expect(emptyText).toContain('Bins included: 0, boundary bins: 0');
        wrapper!.unmount();

        const partial = mountPanel(StatisticsFirewallPanel, {
            data: firewallResponse({
                windowDomains: firewallWindowDomains({ status: 'partial', reason: 'source_unavailable' })
            })
        });
        const partialText = flatText(partial.wrapper);
        expect(partialText).toContain('source unavailable');
        expect(partial.wrapper.find('[data-firewall-window-domains]').exists()).toBe(true);
        expect(partialText).toContain('window.example');
        wrapper!.unmount();

        const failed = mountPanel(StatisticsFirewallPanel, {
            data: firewallResponse({
                windowDomains: firewallWindowDomains({
                    domains: { allowed: 0, partiallyBlocked: 0, blocked: 0, total: 0, dnsRequests: 0, patternDecisions: 0, status: 'missing', reason: 'source_unavailable' },
                    topDomains: [],
                    totalDomains: 0,
                    status: 'missing',
                    reason: 'source_unavailable',
                    binsIncluded: 0,
                    boundaryBins: 0,
                    boundaryPartial: false
                })
            })
        });
        expect(flatText(failed.wrapper)).toContain('source unavailable');
    });

    it('keeps legacy Firewall rendering when windowDomains is absent', () => {
        const mounted = mountPanel(StatisticsFirewallPanel, { data: firewallResponse() });
        expect(mounted.wrapper.find('[data-firewall-window-domains]').exists()).toBe(false);
        const text = flatText(mounted.wrapper);
        expect(text).toContain('blocked.example');
        expect(text).toContain('mixed.example');
        expect(text).toContain('No time resolution');
    });
});

function httpsFailureSeries(overrides: Record<string, any> = {}) {
    return {
        id: 'https.failures',
        unit: 'count',
        scope: 'window',
        status: 'partial',
        reason: 'missing_timestamps',
        captureStart: CAPTURE_START,
        resolutionSeconds: 60,
        points: [
            { from: '2027-01-01T09:00:00Z', to: '2027-01-01T09:01:00Z', count: 2, certError: 1, tlsReset: 1, other: 0 },
            { from: '2027-01-01T09:01:00Z', to: '2027-01-01T09:02:00Z', count: 1, certError: 1, tlsReset: 0, other: 0 }
        ],
        compareStatus: 'ok',
        comparePoints: [
            { from: '2027-01-01T08:00:00Z', to: '2027-01-01T08:01:00Z', count: 1, certError: 1, tlsReset: 0, other: 0 }
        ],
        ...overrides
    };
}

describe('HTTPS P1.5 failure series', () => {
    it('renders window and compare charts, tables, summaries and untimed/truncated/device-filter markers', () => {
        const mounted = mountPanel(StatisticsHttpsPanel, {
            data: httpsResponse({
                sources: [
                    { id: 'ssl.recording', status: 'measured' },
                    { id: 'ssl.failures', status: 'partial', reason: 'device_filter_partial' },
                    { id: 'ssl.apps', status: 'partial', reason: 'device_filter_partial' }
                ],
                deviceFilter: {
                    requested: 'device:1', supported: true, applied: true, partial: true,
                    precision: 'partial', reason: 'device_filter_partial'
                },
                snapshotOnlyFields: [
                    { id: 'ssl.failures.untimed', reason: 'missing_timestamps' },
                    { id: 'ssl.failures.occurrences', reason: 'occurrences_truncated' }
                ],
                series: [httpsFailureSeries({ status: 'partial', reason: 'device_filter_partial' })]
            })
        });
        const text = flatText(mounted.wrapper);
        expect(text).toContain('Failure time series');
        expect(text).toContain('partial');
        expect(text).toContain('device filter partial');
        expect(text).toContain('HTTPS failures over time');
        expect(text).toContain('Comparison: HTTPS failures over time');
        expect(text).toContain('Failures: total 3, max 2');
        expect(text).toContain('Certificate error: total 2, max 1');
        expect(text).toContain('Connections without timestamp');
        expect(text).toContain('1 connections without timestamp are not included in the time series.');
        expect(text).toContain('Truncated occurrence lists limit the counts in the time series.');
        expect(text).toContain('SSL failures truncated (occurrences capped)');
        expect(text).toContain('Device filter is only partially applied');
        expect(text).toContain('cert.example');
        const series = mounted.wrapper.get('[data-https-series]');
        expect(series.findAll('svg[role="img"]')).toHaveLength(2);
        expect(series.findAll('.settings-statistics-table-details')).toHaveLength(2);
        expect(series.text()).toContain('01/01/2027');
    });

    it('renders source-unavailable empty series and compare markers without charts', () => {
        const mounted = mountPanel(StatisticsHttpsPanel, {
            data: httpsResponse({
                untimedConnections: 0,
                snapshotOnlyFields: [],
                series: [httpsFailureSeries({
                    status: 'missing',
                    reason: 'source_unavailable',
                    points: [],
                    compareStatus: 'unavailable',
                    compareReason: 'source_unavailable',
                    comparePoints: []
                })]
            })
        });
        const text = flatText(mounted.wrapper);
        expect(text).toContain('Failure time series');
        expect(text).toContain('missing');
        expect(text).toContain('source unavailable');
        expect(text).toContain('No failure time series data available.');
        expect(text).toContain('No comparison series points available.');
        const series = mounted.wrapper.get('[data-https-series]');
        expect(series.findAll('svg[role="img"]')).toHaveLength(0);
        expect(series.findAll('.settings-statistics-table-details')).toHaveLength(0);
    });

    it('renders empty zeroed points and insufficientData compare status', () => {
        const mounted = mountPanel(StatisticsHttpsPanel, {
            data: httpsResponse({
                untimedConnections: 0,
                snapshotOnlyFields: [],
                series: [httpsFailureSeries({
                    status: 'measured',
                    reason: undefined,
                    points: [{ from: '2027-01-01T09:00:00Z', to: '2027-01-01T09:01:00Z', count: 0, certError: 0, tlsReset: 0, other: 0 }],
                    compareStatus: 'insufficientData',
                    compareReason: 'no_data',
                    comparePoints: []
                })]
            })
        });
        const text = flatText(mounted.wrapper);
        expect(text).toContain('Failure time series');
        expect(text).toContain('too little data');
        expect(text).toContain('no data');
        expect(text).toContain('Failures: total 0, max 0');
        expect(mounted.wrapper.get('[data-https-series]').findAll('svg[role="img"]')).toHaveLength(1);
    });

    it('keeps legacy HTTPS rendering when failure series is absent', () => {
        const mounted = mountPanel(StatisticsHttpsPanel, { data: httpsResponse() });
        expect(mounted.wrapper.find('[data-https-series]').exists()).toBe(false);
        const text = flatText(mounted.wrapper);
        expect(text).toContain('cert.example');
        expect(text).toContain('SSL failures without timestamp');
        expect(text).toContain('Open SSL failures');
    });
});
