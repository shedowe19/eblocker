import { afterEach, describe, expect, it } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import type { AnalysisContext } from '../settings/services/analysisContext';
import StatisticsDnsPanel from '../settings/components/developer/statistics/StatisticsDnsPanel.vue';
import {
    CAPTURE_START,
    dnsResponse,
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

function mountDns(data: Record<string, any>, language: 'en' | 'de' = 'en') {
    const testCtx = makeStatisticsTestContext({ language });
    wrapper = mount(StatisticsDnsPanel, {
        props: {
            data,
            requestedContext: DEFAULT_CONTEXT,
            loading: false,
            error: null
        },
        global: provideSettings(testCtx.ctx)
    });
    return { wrapper, ...testCtx };
}

function flatText(w: { text(): string }): string {
    return w.text().replace(/\s+/g, ' ').trim();
}

function baseCache(): Record<string, any> {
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
        windowScoped: true,
        windowScopedReason: undefined,
        windowScopedNote: 'Cache counters are computed from 1-minute CoreDNS cachestats time bins (dns_cache_bins) clipped to the requested analysis window.',
        windowCounters: {
            status: 'measured',
            reason: undefined,
            captureStart: CAPTURE_START,
            from: '2027-01-01T09:00:00Z',
            to: '2027-01-01T10:00:00Z',
            binsStatus: 'measured',
            binsReason: undefined,
            resolutionSeconds: 60,
            retentionSeconds: 86400,
            flushIntervalSeconds: 5,
            coverageNote: 'Counters come from 1-minute CoreDNS cachestats bins clipped to the requested window.',
            firstBin: '2026-12-31T09:00:00Z',
            lastBin: '2027-01-01T10:00:00Z',
            coveredFrom: '2027-01-01T09:00:00Z',
            coveredTo: '2027-01-01T10:00:00Z',
            binsIncluded: 61,
            boundaryBins: 0,
            boundaryPartial: false,
            coveragePartial: false,
            retentionTruncated: false,
            compareBinsIncluded: 60,
            compareBoundaryBins: 0,
            compareBoundaryPartial: false,
            compareCoveragePartial: false,
            compareRetentionTruncated: false,
            compareCoveredFrom: '2027-01-01T08:00:00Z',
            compareCoveredTo: '2027-01-01T09:00:00Z',
            hits: 75,
            misses: 25,
            totalLookups: 100,
            hitRate: 75,
            hitRateStatus: 'measured',
            hitRateReason: undefined,
            compareHits: 40,
            compareMisses: 10,
            compareTotalLookups: 50,
            compareHitRate: 80,
            compareHitRateStatus: 'measured',
            compareHitRateReason: undefined,
            comparison: { status: 'ok', compareValue: 50, delta: 50, deltaPercent: 100 },
            hitsComparison: { status: 'ok', compareValue: 40, delta: 35, deltaPercent: 87.5 },
            missesComparison: { status: 'ok', compareValue: 10, delta: 15, deltaPercent: 150 },
            hitRateComparison: { status: 'ok', compareValue: 80, delta: -5, deltaPercent: -6.25 }
        }
    };
}

function cacheWindowResponse(options: {
    cache?: Record<string, any>;
    counters?: Record<string, any>;
    sourceStatus?: string;
    sourceReason?: string;
} = {}): Record<string, any> {
    const cache = baseCache();
    if (options.cache) {
        Object.assign(cache, options.cache);
    }
    if (options.counters) {
        Object.assign(cache.windowCounters, options.counters);
    }
    return dnsResponse({
        sources: [
            { id: 'dns.resolver', status: 'measured', captureStart: CAPTURE_START },
            { id: 'dns.cache', status: 'partial', reason: 'not_window_scoped', captureStart: CAPTURE_START },
            {
                id: 'dns.cache.window',
                status: options.sourceStatus ?? cache.windowCounters.status,
                reason: options.sourceReason ?? cache.windowCounters.reason,
                captureStart: cache.windowCounters.firstBin || CAPTURE_START
            },
            { id: 'dns.localZones', status: 'measured' }
        ],
        cache
    });
}

function metricCell(w: VueWrapper, metric: string, selector: string): string {
    return flatText(w.get(`[data-cache-metric="${metric}"] ${selector}`));
}

function expectMetricRow(w: VueWrapper, metric: string, windowText: string, compareText: string, deltaText: string) {
    expect(metricCell(w, metric, '[data-cache-window-value]')).toBe(windowText);
    expect(metricCell(w, metric, '[data-cache-window-compare-value]')).toBe(compareText);
    expect(metricCell(w, metric, '[data-cache-window-delta]')).toBe(deltaText);
}

describe('StatisticsDnsPanel windowed DNS cache counters (#96)', () => {
    it('renders measured window and comparison hits/misses/lookups/hit rate with deltas and bin metadata', () => {
        const mounted = mountDns(cacheWindowResponse());
        const cacheWindow = mounted.wrapper.get('[data-cache-window]');
        const text = flatText(cacheWindow);

        expect(text).toContain('Window values');
        expect(text).not.toContain('Window values not available');
        expect(text).not.toContain('no time dimension');
        expect(text).not.toContain('no time bins');
        expect(text).toContain('Window values are computed from 1-minute CoreDNS cachestats bins clipped to the selected analysis window.');
        expect(mounted.wrapper.get('[data-cache-window-status]').text()).toContain('measured');
        expect(mounted.wrapper.get('[data-cache-window-status]').text()).toContain('Cache bins');
        expect(mounted.wrapper.get('[data-cache-window-range]').text()).toContain('Window:');
        expect(mounted.wrapper.get('[data-cache-window-resolution]').text()).toContain('Resolution: minute');
        expect(mounted.wrapper.get('[data-cache-window-bins-included]').text()).toContain('Bins included: 61, boundary bins: 0');
        expect(mounted.wrapper.get('[data-cache-window-coverage]').text()).toContain('Bin coverage:');
        expect(mounted.wrapper.get('[data-cache-window-coverage]').text()).toContain('61 bins');
        expect(mounted.wrapper.get('[data-cache-window-bin-store]').text()).toContain('Available bins:');
        expect(mounted.wrapper.get('[data-cache-window-flush]').text())
            .toContain('CoreDNS flushes unpublished cache bin deltas every 5 s; up to 5 s can be lost on a crash, restart or Redis write failure.');
        expect(mounted.wrapper.get('[data-cache-window-retention]').text())
            .toContain('Cache bins are retained for 24 h; older values are not available.');

        expect(mounted.wrapper.find('[data-cache-window-table]').exists()).toBe(true);
        expectMetricRow(mounted.wrapper, 'hits', '75', '40', '+35 (+87.5 %)');
        expectMetricRow(mounted.wrapper, 'misses', '25', '10', '+15 (+150 %)');
        expectMetricRow(mounted.wrapper, 'totalLookups', '100', '50', '+50 (+100 %)');
        expectMetricRow(mounted.wrapper, 'hitRate', '75 %', '80 %', '-5 (-6.25 %)');
        expect(mounted.wrapper.get('[data-cache-metric="hits"] [data-comparison-status]').attributes('data-comparison-status')).toBe('ok');
        expect(mounted.wrapper.get('[data-cache-metric="hitRate"] [data-comparison-status]').attributes('data-comparison-status')).toBe('ok');

        const compareMeta = mounted.wrapper.get('[data-cache-window-compare]');
        expect(compareMeta.text()).toContain('Comparison bins included: 60, boundary bins: 0');
        expect(compareMeta.text()).toContain('Comparison bin coverage:');
        expect(compareMeta.text()).toContain('60 bins');
        expect(mounted.wrapper.find('[data-cache-window-compare-retention-truncated]').exists()).toBe(false);
        expect(mounted.wrapper.find('[data-cache-window-compare-coverage-partial]').exists()).toBe(false);
        expect(mounted.wrapper.find('[data-cache-window-compare-boundary-partial]').exists()).toBe(false);

        // Source status label for the additive dns.cache.window source
        const source = mounted.wrapper.get('[data-source-id="dns.cache.window"]');
        expect(source.text()).toContain('DNS cache (window)');
        expect(source.text()).toContain('measured');

        // Legacy cumulative snapshot stays visible and is clearly labelled instead of the old no-time notice
        expect(mounted.wrapper.get('[data-cache-legacy-title]').text()).toBe('Cumulative cache snapshot (legacy)');
        expect(mounted.wrapper.get('[data-cache-legacy-note]').text())
            .toContain('Legacy cumulative cache counters since the cache window; not filtered by the selected analysis window.');
        expect(mounted.wrapper.get('[data-cache-legacy-label]').text()).toContain('Cumulative cache snapshot (legacy):');
        expect(mounted.wrapper.find('[data-cache-snapshot-note]').exists()).toBe(false);
        const cacheText = flatText(mounted.wrapper.get('[data-dns-cache]'));
        expect(cacheText).not.toContain('Cache counters are a snapshot');
        expect(cacheText).toContain('Cache window start');
        expect(cacheText).toContain('75 %');
        expect(cacheText).toContain('partial');
        expect(cacheText).toContain('not window-scoped');
        expect(mounted.wrapper.get('.settings-statistics-since-boot').text()).toContain('DNS cache restarts');
        expect(mounted.wrapper.get('.settings-statistics-since-boot').text()).toContain('3');
    });

    it('renders boundary partial markers for window and comparison bins and keeps the counts visible', () => {
        const mounted = mountDns(cacheWindowResponse({
            cache: { windowScoped: true },
            counters: {
                status: 'partial',
                reason: 'boundary_partial',
                boundaryPartial: true,
                boundaryBins: 2,
                compareBoundaryPartial: true,
                compareBoundaryBins: 1
            },
            sourceStatus: 'partial',
            sourceReason: 'boundary_partial'
        }));
        const status = mounted.wrapper.get('[data-cache-window-status]');
        expect(status.text()).toContain('partial');
        expect(status.text()).toContain('boundary bins partial');
        expect(mounted.wrapper.get('[data-cache-window-boundary-partial]').text())
            .toContain('Boundary bins (2) cross the window edge and are counted in full; no sub-minute interpolation.');
        expect(mounted.wrapper.get('[data-cache-window-compare-boundary-partial]').text())
            .toContain('Comparison boundary bins (1) cross the window edge and are counted in full; no sub-minute interpolation.');
        expect(mounted.wrapper.find('[data-cache-window-table]').exists()).toBe(true);
        expect(metricCell(mounted.wrapper, 'hits', '[data-cache-window-delta]')).toContain('+35 (+87.5 %)');
        // Comparison flag surfaced in the source status strip too
        expect(mounted.wrapper.get('[data-source-id="dns.cache.window"]').text()).toContain('boundary bins partial');
    });

    it('renders coverage partial markers without fabricating missing coverage', () => {
        const mounted = mountDns(cacheWindowResponse({
            counters: {
                status: 'partial',
                reason: 'coverage_partial',
                coveragePartial: true,
                coveredFrom: '2027-01-01T09:15:00Z',
                coveredTo: '2027-01-01T10:00:00Z',
                binsIncluded: 45,
                compareCoveragePartial: true,
                compareCoveredFrom: '2027-01-01T08:15:00Z',
                compareCoveredTo: '2027-01-01T09:00:00Z',
                compareBinsIncluded: 45
            },
            sourceStatus: 'partial',
            sourceReason: 'coverage_partial'
        }));
        const status = mounted.wrapper.get('[data-cache-window-status]');
        expect(status.text()).toContain('coverage partial');
        expect(mounted.wrapper.get('[data-cache-window-coverage-partial]').text())
            .toBe('The selected window is not fully covered by cache bins.');
        expect(mounted.wrapper.get('[data-cache-window-compare-coverage-partial]').text())
            .toBe('The comparison window is not fully covered by cache bins.');
        expect(mounted.wrapper.get('[data-cache-window-coverage]').text()).toContain('45 bins');
        expect(mounted.wrapper.get('[data-cache-window-compare-coverage]').text()).toContain('45 bins');
        expect(mounted.wrapper.find('[data-cache-window-table]').exists()).toBe(true);
    });

    it('renders retention truncation markers and the retention window', () => {
        const mounted = mountDns(cacheWindowResponse({
            counters: {
                status: 'partial',
                reason: 'retention_truncated',
                retentionTruncated: true,
                retentionSeconds: 86400,
                compareRetentionTruncated: true
            },
            sourceStatus: 'partial',
            sourceReason: 'retention_truncated'
        }));
        const status = mounted.wrapper.get('[data-cache-window-status]');
        expect(status.text()).toContain('retention truncated');
        expect(mounted.wrapper.get('[data-cache-window-retention-truncated]').text())
            .toBe('The selected window starts before the cache bin retention period; older bins are missing.');
        expect(mounted.wrapper.get('[data-cache-window-compare-retention-truncated]').text())
            .toBe('The comparison window starts before the cache bin retention period; older bins are missing.');
        expect(mounted.wrapper.get('[data-cache-window-retention]').text()).toContain('24 h');
        expect(mounted.wrapper.find('[data-cache-window-table]').exists()).toBe(true);
        expect(flatText(mounted.wrapper.get('[data-cache-window]'))).not.toContain('Window values not available');
    });

    it('omits hit rates and deltas when denominators are zero and marks no_denominator', () => {
        const mounted = mountDns(cacheWindowResponse({
            counters: {
                status: 'measured',
                reason: undefined,
                hits: 0,
                misses: 0,
                totalLookups: 0,
                hitRate: undefined,
                hitRateStatus: 'missing',
                hitRateReason: 'no_denominator',
                compareHits: 0,
                compareMisses: 0,
                compareTotalLookups: 0,
                compareHitRate: undefined,
                compareHitRateStatus: 'missing',
                compareHitRateReason: 'no_denominator',
                comparison: { status: 'insufficientData', reason: 'no_data' },
                hitsComparison: { status: 'insufficientData', reason: 'no_data' },
                missesComparison: { status: 'insufficientData', reason: 'no_data' },
                // Deliberately inconsistent ok status: the UI must still suppress a rate delta without a denominator.
                hitRateComparison: { status: 'ok', compareValue: 80, delta: 5, deltaPercent: 5 }
            }
        }));
        expect(mounted.wrapper.find('[data-cache-window-table]').exists()).toBe(true);
        expectMetricRow(mounted.wrapper, 'hits', '0', '0', 'too little data · no data');
        expectMetricRow(mounted.wrapper, 'misses', '0', '0', 'too little data · no data');
        expectMetricRow(mounted.wrapper, 'totalLookups', '0', '0', 'too little data · no data');
        expectMetricRow(mounted.wrapper, 'hitRate', 'not available', 'not available', 'too little data · no data');
        expect(metricCell(mounted.wrapper, 'hitRate', '[data-cache-window-value]')).not.toContain('%');
        expect(metricCell(mounted.wrapper, 'hitRate', '[data-cache-window-delta]')).not.toContain('+');
        expect(mounted.wrapper.get('[data-cache-window-hit-rate-status]').text()).toContain('no denominator');
        expect(mounted.wrapper.get('[data-cache-window-compare-hit-rate-status]').text()).toContain('no denominator');
        expect(mounted.wrapper.get('[data-cache-metric="hitRate"] [data-comparison-status]').attributes('data-comparison-status')).toBe('insufficientData');
        expect(mounted.wrapper.get('[data-cache-metric="hits"] [data-comparison-status]').attributes('data-comparison-status')).toBe('insufficientData');
    });

    it('renders the empty no_data state with comparison markers and no fabricated counters', () => {
        const mounted = mountDns(cacheWindowResponse({
            counters: {
                status: 'missing',
                reason: 'no_data',
                binsStatus: 'measured',
                binsReason: undefined,
                hits: undefined,
                misses: undefined,
                totalLookups: undefined,
                hitRate: undefined,
                hitRateStatus: 'missing',
                hitRateReason: 'no_data',
                compareHits: undefined,
                compareMisses: undefined,
                compareTotalLookups: undefined,
                compareHitRate: undefined,
                compareHitRateStatus: 'missing',
                compareHitRateReason: 'no_data',
                comparison: { status: 'insufficientData', reason: 'no_data' },
                hitsComparison: { status: 'insufficientData', reason: 'no_data' },
                missesComparison: { status: 'insufficientData', reason: 'no_data' },
                hitRateComparison: { status: 'insufficientData', reason: 'no_data' }
            },
            sourceStatus: 'missing',
            sourceReason: 'no_data'
        }));
        expect(mounted.wrapper.get('[data-cache-window-note]').text()).toBe('No cache bins in this window.');
        expect(mounted.wrapper.find('[data-cache-window-table]').exists()).toBe(false);
        const status = mounted.wrapper.get('[data-cache-window-status]');
        expect(status.text()).toContain('missing');
        expect(status.text()).toContain('no data');
        expect(status.text()).toContain('measured');
        const fallbackCompare = mounted.wrapper.get('[data-cache-window-compare-fallback]');
        expect(fallbackCompare.text()).toContain('too little data');
        expect(fallbackCompare.text()).toContain('no data');
        const text = flatText(mounted.wrapper.get('[data-cache-window]'));
        expect(text).not.toContain('+');
        expect(mounted.wrapper.get('[data-dns-cache]').text()).toContain('75 %');
        expect(mounted.wrapper.get('.settings-statistics-since-boot').text()).toContain('DNS cache restarts');
    });

    it('renders the source unavailable state distinctly from the old-CoreDNS fallback', () => {
        const mounted = mountDns(cacheWindowResponse({
            cache: {
                windowScoped: false,
                windowScopedReason: 'source_unavailable',
                windowScopedNote: 'CoreDNS cache time bins could not be read from Redis; analysis-window cache counters are unavailable.'
            },
            counters: {
                status: 'missing',
                reason: 'source_unavailable',
                binsStatus: 'missing',
                binsReason: 'source_unavailable',
                resolutionSeconds: 60,
                hits: undefined,
                misses: undefined,
                totalLookups: undefined,
                hitRate: undefined,
                hitRateStatus: 'missing',
                hitRateReason: 'source_unavailable',
                comparison: { status: 'unavailable', reason: 'source_unavailable' },
                hitsComparison: { status: 'unavailable', reason: 'source_unavailable' },
                missesComparison: { status: 'unavailable', reason: 'source_unavailable' },
                hitRateComparison: { status: 'unavailable', reason: 'source_unavailable' }
            },
            sourceStatus: 'missing',
            sourceReason: 'source_unavailable'
        }));
        expect(mounted.wrapper.get('[data-cache-window-note]').text())
            .toBe('Cache time bins could not be read from Redis; window values are unavailable.');
        const status = mounted.wrapper.get('[data-cache-window-status]');
        expect(status.text()).toContain('missing');
        expect(status.text()).toContain('source unavailable');
        expect(mounted.wrapper.find('[data-cache-window-table]').exists()).toBe(false);
        const text = flatText(mounted.wrapper.get('[data-cache-window]'));
        expect(text).not.toContain('provides no cache time bins');
        expect(text).not.toContain('no time bins');
        expect(text).not.toContain('no time dimension');
        expect(mounted.wrapper.get('[data-cache-window-compare-fallback]').text())
            .toContain('not available');
        expect(mounted.wrapper.get('[data-cache-window-compare-fallback]').text())
            .toContain('source unavailable');
        // Legacy snapshot values and since-boot remain visible
        expect(mounted.wrapper.get('[data-dns-cache]').text()).toContain('75 %');
        expect(mounted.wrapper.get('[data-dns-cache]').text()).toContain('75');
        expect(mounted.wrapper.get('.settings-statistics-since-boot').text()).toContain('DNS cache restarts');
        expect(mounted.wrapper.get('[data-source-id="dns.cache.window"]').text()).toContain('source unavailable');
    });

    it('keeps the honest legacy fallback for old CoreDNS without time bins', () => {
        const mounted = mountDns(cacheWindowResponse({
            cache: {
                windowScoped: false,
                windowScopedReason: 'no_time_dimension',
                windowScopedNote: 'CoreDNS cachestats stores one cumulative hits/misses counter window in the dns_cache_stats Redis hash (window_start/window_end) without time bins or history.'
            },
            counters: {
                status: 'missing',
                reason: 'no_time_dimension',
                binsStatus: 'missing',
                binsReason: 'no_time_bins',
                resolutionSeconds: undefined,
                retentionSeconds: 86400,
                flushIntervalSeconds: 5,
                hits: undefined,
                misses: undefined,
                totalLookups: undefined,
                hitRate: undefined,
                hitRateStatus: 'missing',
                hitRateReason: 'no_time_dimension',
                compareHits: undefined,
                compareMisses: undefined,
                compareTotalLookups: undefined,
                compareHitRate: undefined,
                compareHitRateStatus: undefined,
                compareHitRateReason: undefined,
                comparison: { status: 'insufficientData', reason: 'not_window_scoped' },
                hitsComparison: { status: 'insufficientData', reason: 'not_window_scoped' },
                missesComparison: { status: 'insufficientData', reason: 'not_window_scoped' },
                hitRateComparison: { status: 'insufficientData', reason: 'not_window_scoped' }
            },
            sourceStatus: 'missing',
            sourceReason: 'no_time_dimension'
        }));
        expect(mounted.wrapper.get('[data-cache-window-note]').text())
            .toBe('Window values not available: this CoreDNS version provides no cache time bins (legacy cumulative counters only)');
        const status = mounted.wrapper.get('[data-cache-window-status]');
        expect(status.text()).toContain('no time bins');
        expect(status.text()).toContain('no time dimension');
        expect(mounted.wrapper.find('[data-cache-window-table]').exists()).toBe(false);
        expect(mounted.wrapper.get('[data-cache-window-compare-fallback]').text()).toContain('too little data');
        expect(mounted.wrapper.get('[data-cache-window-compare-fallback]').text()).toContain('not window-scoped');
        // Legacy snapshot note and values stay visible for the old CoreDNS fallback
        expect(mounted.wrapper.get('[data-cache-snapshot-note]').text())
            .toBe('Cache counters are a snapshot and not filtered by the selected analysis window.');
        expect(mounted.wrapper.find('[data-cache-legacy-title]').exists()).toBe(false);
        expect(mounted.wrapper.get('[data-dns-cache]').text()).toContain('75 %');
        expect(mounted.wrapper.get('.settings-statistics-since-boot').text()).toContain('DNS cache restarts');
        expect(mounted.wrapper.get('[data-source-id="dns.cache.window"]').text()).toContain('no time dimension');
    });

    it('hides comparison deltas when no comparison was selected', () => {
        const mounted = mountDns(cacheWindowResponse({
            counters: {
                compareHits: undefined,
                compareMisses: undefined,
                compareTotalLookups: undefined,
                compareHitRate: undefined,
                compareHitRateStatus: undefined,
                compareHitRateReason: undefined,
                comparison: { status: 'unavailable', reason: 'no_comparison' },
                hitsComparison: { status: 'unavailable', reason: 'no_comparison' },
                missesComparison: { status: 'unavailable', reason: 'no_comparison' },
                hitRateComparison: { status: 'unavailable', reason: 'no_comparison' }
            }
        }));
        expect(mounted.wrapper.find('[data-cache-window-table]').exists()).toBe(true);
        expectMetricRow(mounted.wrapper, 'hits', '75', 'not available', 'not available · no comparison selected');
        expectMetricRow(mounted.wrapper, 'hitRate', '75 %', 'not available', 'not available · no comparison selected');
        for (const metric of ['hits', 'misses', 'totalLookups', 'hitRate']) {
            expect(metricCell(mounted.wrapper, metric, '[data-cache-window-delta]')).not.toContain('+');
            expect(mounted.wrapper.get(`[data-cache-metric="${metric}"] [data-comparison-status]`).attributes('data-comparison-status')).toBe('unavailable');
        }
        expect(mounted.wrapper.find('[data-cache-window-compare]').exists()).toBe(false);
    });

    it('renders German window cache labels, bin markers and deltas', () => {
        const mounted = mountDns(cacheWindowResponse({
            counters: {
                status: 'partial',
                reason: 'boundary_partial',
                boundaryPartial: true,
                boundaryBins: 2,
                retentionTruncated: true,
                compareBoundaryPartial: true,
                compareBoundaryBins: 1
            },
            sourceStatus: 'partial',
            sourceReason: 'boundary_partial'
        }), 'de');
        const cacheWindow = mounted.wrapper.get('[data-cache-window]');
        const text = flatText(cacheWindow);
        expect(text).toContain('Fensterwerte');
        expect(text).toContain('Fensterwerte werden aus 1-Minuten-Bins von CoreDNS cachestats berechnet und auf den gewählten Analysezeitraum zugeschnitten.');
        expect(text).toContain('Cache-Bins:');
        expect(text).toContain('Auflösung: Minute');
        expect(text).toContain('Bins einbezogen: 61, Rand-Bins: 2');
        expect(text).toContain('Rand-Bins (2) überschreiten die Zeitraumgrenze und werden vollständig gezählt; keine Interpolation unter einer Minute.');
        expect(text).toContain('Rand-Bins im Vergleichszeitraum (1) überschreiten die Zeitraumgrenze und werden vollständig gezählt; keine Interpolation unter einer Minute.');
        expect(text).toContain('CoreDNS schreibt unveröffentlichte Cache-Bin-Deltas alle 5 s; bei Absturz, Neustart oder Redis-Schreibfehler können bis zu 5 s verloren gehen.');
        expect(text).toContain('Cache-Bins werden 24 h aufbewahrt; ältere Werte sind nicht verfügbar.');
        expect(text).toContain('Der gewählte Zeitraum beginnt vor der Aufbewahrungsdauer der Cache-Bins; ältere Bins fehlen.');
        expect(text).toContain('Rand-Bins unvollständig');
        expect(text).not.toContain('Fensterwerte nicht verfügbar');
        expectMetricRow(mounted.wrapper, 'hits', '75', '40', '+35 (+87,5 %)');
        expectMetricRow(mounted.wrapper, 'misses', '25', '10', '+15 (+150 %)');
        expectMetricRow(mounted.wrapper, 'totalLookups', '100', '50', '+50 (+100 %)');
        expectMetricRow(mounted.wrapper, 'hitRate', '75 %', '80 %', '-5 (-6,25 %)');
        expect(mounted.wrapper.get('[data-cache-legacy-title]').text()).toBe('Kumulativer Cache-Snapshot (Altwerte)');
        expect(mounted.wrapper.get('[data-cache-legacy-note]').text())
            .toBe('Kumulative Cache-Altwerte seit dem Cache-Fenster; nicht auf den gewählten Analysezeitraum gefiltert.');
        expect(mounted.wrapper.get('[data-source-id="dns.cache.window"]').text()).toContain('DNS-Cache (Zeitfenster)');
    });
});
