<script setup lang="ts">
import { computed, inject } from 'vue';
import { settingsContextKey } from '../../../context';
import type { AnalysisContext } from '../../../services/analysisContext';
import type {
    DnsCompareSeriesDto,
    DnsResponseDto,
    DnsWindowCountersDto,
    ResolverEntryDto,
    ResolverSummaryDto,
    StatisticsSeriesDto,
    TimeoutBreakdownDto
} from '../../../services/statistics';
import {
    formatBucketSeconds,
    formatStatisticsNumber,
    formatStatisticsTimestamp,
    ratingKey,
    sinceBootItemsFromCache
} from '../../../services/statisticsFormat';
import ComparisonStatusBadge from './ComparisonStatusBadge.vue';
import ComparisonValue from './ComparisonValue.vue';
import EnvelopeNotices from './EnvelopeNotices.vue';
import { doctorHrefForStatistics, openInDoctorLabel } from '../../doctor/doctorContext';
import SinceBootStrip from './SinceBootStrip.vue';
import StatisticsLineChart, { type StatisticsChartSeries } from './StatisticsLineChart.vue';
import StatisticsPanelShell from './StatisticsPanelShell.vue';
import StatisticsStatusBadge from './StatisticsStatusBadge.vue';

const props = defineProps<{
    data: DnsResponseDto | null;
    requestedContext: AnalysisContext;
    loading?: boolean;
    error?: string | null;
}>();

const emit = defineEmits<{ (e: 'retry'): void }>();
const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const locale = computed(() => i18n.locale.value);
const timezone = computed(() => props.data?.context?.timezone || undefined);

const resolvers = computed<ResolverEntryDto[]>(() => (Array.isArray(props.data?.resolvers) ? props.data!.resolvers! : []));
const seriesList = computed<StatisticsSeriesDto[]>(() => (Array.isArray(props.data?.series) ? props.data!.series! : []));
const localZones = computed(() => (Array.isArray(props.data?.localZones) ? props.data!.localZones! : []));
const topLevelSinceBoot = computed(() => (Array.isArray(props.data?.sinceBoot) ? props.data!.sinceBoot! : []));
const cacheSinceBootItems = computed(() => {
    if (topLevelSinceBoot.value.length > 0) {
        return [];
    }
    return sinceBootItemsFromCache(props.data?.cache?.sinceBoot as unknown as Record<string, unknown>);
});
const cache = computed(() => props.data?.cache || null);
const compareSeriesList = computed<DnsCompareSeriesDto[]>(() => (Array.isArray(props.data?.compareSeries) ? props.data!.compareSeries! : []));
const cacheWindowCounters = computed<DnsWindowCountersDto | null>(() => cache.value?.windowCounters || null);
const cacheWindowUnavailableNote = computed(() => {
    const block = cache.value;
    if (!block) {
        return '';
    }
    if (block.windowScoped === false
        || block.windowScopedReason === 'no_time_dimension'
        || cacheWindowCounters.value?.reason === 'no_time_dimension') {
        return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.CACHE_WINDOW_UNAVAILABLE');
    }
    if (cacheWindowCounters.value && cacheWindowCounters.value.status === 'missing') {
        return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.CACHE_WINDOW_UNAVAILABLE_GENERIC');
    }
    return '';
});

const CHART_COLORS = {
    valid: '#2563eb',
    invalid: '#d97706',
    timeout: '#dc2626',
    error: '#7c3aed'
};

function numberText(value: number | null | undefined): string {
    if (value === undefined || value === null) {
        return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE');
    }
    return formatStatisticsNumber(value, locale.value);
}

function timestamp(value: string | null | undefined): string {
    return formatStatisticsTimestamp(value || undefined, timezone.value, locale.value, true)
        || i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE');
}

function percentText(value: number | null | undefined): string {
    if (value === undefined || value === null) {
        return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE');
    }
    return formatStatisticsNumber(value, locale.value) + ' %';
}

function timeoutRateText(timeouts: TimeoutBreakdownDto): string {
    if (timeouts.ratePercent !== undefined && timeouts.ratePercent !== null) {
        return percentText(timeouts.ratePercent);
    }
    return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE');
}

function hasTimeoutCompareValues(timeouts: TimeoutBreakdownDto): boolean {
    return timeouts.compareCount !== undefined && timeouts.compareCount !== null
        || timeouts.compareTotal !== undefined && timeouts.compareTotal !== null
        || timeouts.compareRatePercent !== undefined && timeouts.compareRatePercent !== null;
}

function timeoutCompareValuesText(timeouts: TimeoutBreakdownDto): string {
    return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.TIMEOUT_COMPARE_VALUES', {
        count: numberText(timeouts.compareCount),
        total: numberText(timeouts.compareTotal),
        rate: percentText(timeouts.compareRatePercent)
    });
}

function hasWindowCounterNumbers(counters: DnsWindowCountersDto): boolean {
    return [counters.hits, counters.misses, counters.totalLookups, counters.hitRate]
        .some((value) => typeof value === 'number' && Number.isFinite(value));
}

function summaryItems(summary: ResolverSummaryDto | undefined): Array<{ key: string; label: string; value: string }> {
    const s = summary || {};
    return [
        { key: 'valid', label: i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.VALID'), value: numberText(s.valid) },
        { key: 'invalid', label: i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.INVALID'), value: numberText(s.invalid) },
        { key: 'timeout', label: i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.TIMEOUT'), value: numberText(s.timeout) },
        { key: 'error', label: i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.ERROR'), value: numberText(s.error) },
        { key: 'total', label: i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.TOTAL'), value: numberText(s.total) },
        { key: 'medianMs', label: i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.MEDIAN_MS'), value: numberText(s.medianMs) },
        { key: 'averageMs', label: i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.AVERAGE_MS'), value: numberText(s.averageMs) },
        { key: 'minMs', label: i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.MIN_MS'), value: numberText(s.minMs) },
        { key: 'maxMs', label: i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.MAX_MS'), value: numberText(s.maxMs) }
    ];
}

function ratingLabel(value: string | null | undefined): string {
    if (!value) {
        return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE');
    }
    const key = ratingKey(value);
    return key && i18n.has(key) ? i18n.t(key) : value;
}

function pointNumber(point: Record<string, unknown>, key: string, ignoreNoData: boolean = false): number | null {
    if (!ignoreNoData && point.noData === true) {
        return null;
    }
    const value = point[key];
    return typeof value === 'number' && Number.isFinite(value) ? value : (typeof value === 'string' && value !== '' && Number.isFinite(Number(value)) ? Number(value) : null);
}

function seriesTitle(series: StatisticsSeriesDto): string {
    if (series.labelKey && i18n.has(series.labelKey)) {
        return i18n.t(series.labelKey);
    }
    const parts = [series.resolver, series.nameServer].filter((part) => typeof part === 'string' && part.length > 0);
    return parts.length > 0 ? parts.join(' / ') : series.id;
}

function chartSeriesForPoints(points: Array<Record<string, unknown>>): StatisticsChartSeries[] {
    return [
        { key: 'valid', label: i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.VALID'), values: points.map((point) => pointNumber(point, 'valid')), color: CHART_COLORS.valid },
        { key: 'invalid', label: i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.INVALID'), values: points.map((point) => pointNumber(point, 'invalid')), color: CHART_COLORS.invalid },
        { key: 'timeout', label: i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.TIMEOUT'), values: points.map((point) => pointNumber(point, 'timeout')), color: CHART_COLORS.timeout },
        { key: 'error', label: i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.ERROR'), values: points.map((point) => pointNumber(point, 'error')), color: CHART_COLORS.error }
    ];
}

function pointLabels(points: Array<Record<string, unknown>> | undefined): string[] {
    return (Array.isArray(points) ? points : []).map((point, index) => {
        const from = typeof point.from === 'string' ? formatStatisticsTimestamp(point.from, timezone.value, locale.value) : '';
        return from || '#' + (index + 1);
    });
}

function compareSeriesIdForSeries(series: StatisticsSeriesDto): string | undefined {
    for (const resolver of resolvers.value) {
        const match = (resolver.nameservers || []).find((ns) => ns.seriesId === series.id && ns.compareSeriesId);
        if (match?.compareSeriesId) {
            return match.compareSeriesId;
        }
    }
    return undefined;
}

function compareSeriesFor(series: StatisticsSeriesDto): DnsCompareSeriesDto | null {
    if (compareSeriesList.value.length === 0) {
        return null;
    }
    const id = compareSeriesIdForSeries(series);
    if (id) {
        const byId = compareSeriesList.value.find((entry) => entry.id === id);
        if (byId) {
            return byId;
        }
    }
    return compareSeriesList.value.find((entry) => entry.windowSeriesId === series.id) || null;
}

function effectiveComparePoints(series: StatisticsSeriesDto): Array<Record<string, unknown>> {
    const compareSeries = compareSeriesFor(series);
    if (compareSeries && Array.isArray(compareSeries.points)) {
        return compareSeries.points;
    }
    return Array.isArray(series.comparePoints) ? series.comparePoints : [];
}

function effectiveCompareStatus(series: StatisticsSeriesDto): string | undefined {
    return compareSeriesFor(series)?.status || series.compareStatus;
}

function effectiveCompareReason(series: StatisticsSeriesDto): string | undefined {
    return compareSeriesFor(series)?.reason || series.compareReason;
}

function tableRows(points: Array<Record<string, unknown>> | undefined): Array<{
    from: string;
    to: string;
    valid: string;
    invalid: string;
    timeout: string;
    error: string;
    total: string;
    timeoutRate: string;
    medianMs: string;
    noData: boolean;
}> {
    return (Array.isArray(points) ? points : []).map((point) => {
        const rate = pointNumber(point, 'timeoutRatePercent', true);
        return {
            from: timestamp(typeof point.from === 'string' ? point.from : undefined),
            to: timestamp(typeof point.to === 'string' ? point.to : undefined),
            valid: numberText(pointNumber(point, 'valid')),
            invalid: numberText(pointNumber(point, 'invalid')),
            timeout: numberText(pointNumber(point, 'timeout')),
            error: numberText(pointNumber(point, 'error')),
            total: numberText(pointNumber(point, 'total', true)),
            timeoutRate: rate !== null ? percentText(rate) : i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE'),
            medianMs: numberText(pointNumber(point, 'medianMs')),
            noData: point.noData === true
        };
    });
}

function noDataCount(points: Array<Record<string, unknown>> | undefined): number {
    return (Array.isArray(points) ? points : []).filter((point) => point.noData === true).length;
}

function compareTotals(points: Array<Record<string, unknown>> | undefined): string {
    const list = Array.isArray(points) ? points : [];
    const sum = (key: string): number => list.reduce((total, point) => total + (pointNumber(point, key) ?? 0), 0);
    return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.COMPARE_TOTALS', {
        valid: formatStatisticsNumber(sum('valid'), locale.value),
        timeout: formatStatisticsNumber(sum('timeout'), locale.value),
        error: formatStatisticsNumber(sum('error'), locale.value),
        total: formatStatisticsNumber(sum('valid') + sum('invalid') + sum('timeout') + sum('error'), locale.value)
    });
}

function resolutionLabel(series: StatisticsSeriesDto): string {
    return formatBucketSeconds(series.resolutionSeconds, i18n);
}
</script>

<template>
    <StatisticsPanelShell :loading="props.loading" :error="props.error" :has-data="!!props.data" @retry="emit('retry')">
        <template v-if="props.data">
            <EnvelopeNotices
                :echo="props.data.context"
                :sources="props.data.sources"
                :device-filter="props.data.deviceFilter"
                :requested-context="props.requestedContext"
            />
            <div class="settings-statistics-open-doctor-row">
                <a
                    class="settings-orange-link settings-statistics-open-doctor"
                    :href="doctorHrefForStatistics('DNS_QUERY', props.requestedContext)"
                    data-open-doctor="DNS_QUERY"
                >
                    {{ openInDoctorLabel(i18n) }}
                </a>
            </div>
            <section class="settings-statistics-section" aria-labelledby="statistics-dns-resolvers-title">
                <h4 id="statistics-dns-resolvers-title">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.RESOLVERS_TITLE') }}</h4>
                <div v-if="resolvers.length === 0" class="settings-statistics-state settings-empty">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.RESOLVERS_EMPTY') }}
                </div>
                <article
                    v-for="resolver in resolvers"
                    :key="resolver.id || resolver.name"
                    class="config-frame settings-statistics-card"
                    :data-resolver-id="resolver.id"
                >
                    <header class="settings-statistics-card-header">
                        <div>
                            <h5>{{ resolver.name || resolver.id }}</h5>
                            <span v-if="resolver.captureStart" class="settings-statistics-cell-meta">
                                {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.CAPTURE_START_VALUE', { time: timestamp(resolver.captureStart) }) }}
                            </span>
                        </div>
                        <StatisticsStatusBadge :status="resolver.status" :reason="resolver.reason" />
                    </header>
                    <dl class="settings-statistics-dl">
                        <div v-for="item in summaryItems(resolver.summary)" :key="item.key" class="settings-statistics-dl-item">
                            <dt>{{ item.label }}</dt>
                            <dd>{{ item.value }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.RATING') }}</dt>
                            <dd>{{ ratingLabel(resolver.summary?.rating) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.RELIABILITY') }}</dt>
                            <dd>{{ ratingLabel(resolver.summary?.reliabilityRating) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.RESPONSE_TIME') }}</dt>
                            <dd>{{ ratingLabel(resolver.summary?.responseTimeRating) }}</dd>
                        </div>
                    </dl>
                    <div class="settings-statistics-card-row">
                        <ComparisonValue
                            :comparison="resolver.aggregateComparison"
                            :label="i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.AGGREGATE_COMPARISON')"
                        />
                        <StatisticsStatusBadge :status="resolver.summary?.status" :reason="resolver.summary?.reason" />
                    </div>
                    <div v-if="resolver.timeouts" class="settings-statistics-timeout-breakdown" data-timeout-breakdown="resolver">
                        <h6>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.TIMEOUT_BREAKDOWN_TITLE') }}</h6>
                        <dl class="settings-statistics-dl settings-statistics-dl-compact">
                            <div class="settings-statistics-dl-item">
                                <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.TIMEOUT') }}</dt>
                                <dd>{{ numberText(resolver.timeouts.count) }}</dd>
                            </div>
                            <div class="settings-statistics-dl-item">
                                <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.TOTAL') }}</dt>
                                <dd>{{ numberText(resolver.timeouts.total) }}</dd>
                            </div>
                            <div class="settings-statistics-dl-item">
                                <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.COL_TIMEOUT_RATE') }}</dt>
                                <dd>
                                    {{ timeoutRateText(resolver.timeouts) }}
                                    <StatisticsStatusBadge :status="resolver.timeouts.rateStatus" :reason="resolver.timeouts.rateReason" />
                                </dd>
                            </div>
                        </dl>
                        <p v-if="hasTimeoutCompareValues(resolver.timeouts)" class="settings-statistics-cell-meta">
                            {{ timeoutCompareValuesText(resolver.timeouts) }}
                        </p>
                        <div class="settings-statistics-card-row">
                            <ComparisonValue
                                :comparison="resolver.timeouts.comparison"
                                :label="i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.TIMEOUT_COMPARISON')"
                            />
                            <ComparisonValue
                                v-if="resolver.timeouts.rateComparison"
                                :comparison="resolver.timeouts.rateComparison"
                                :label="i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.TIMEOUT_RATE_COMPARISON')"
                            />
                        </div>
                    </div>
                    <div v-if="resolver.nameservers && resolver.nameservers.length > 0" class="settings-statistics-nameservers">
                        <h6>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.NAMESERVERS_TITLE') }}</h6>
                        <div
                            v-for="ns in resolver.nameservers"
                            :key="ns.seriesId || ns.name"
                            class="settings-statistics-nameserver"
                            :data-nameserver="ns.name"
                        >
                            <div class="settings-statistics-nameserver-header">
                                <strong>{{ ns.name }}</strong>
                                <StatisticsStatusBadge :status="ns.status" :reason="ns.reason" />
                            </div>
                            <dl class="settings-statistics-dl settings-statistics-dl-compact">
                                <div v-for="item in summaryItems(ns.summary)" :key="item.key" class="settings-statistics-dl-item">
                                    <dt>{{ item.label }}</dt>
                                    <dd>{{ item.value }}</dd>
                                </div>
                            </dl>
                            <div v-if="ns.timeouts" class="settings-statistics-timeout-breakdown" :data-timeout-breakdown="'nameserver-' + (ns.name || ns.seriesId || '')">
                                <h6>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.TIMEOUT_BREAKDOWN_TITLE') }}</h6>
                                <dl class="settings-statistics-dl settings-statistics-dl-compact">
                                    <div class="settings-statistics-dl-item">
                                        <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.TIMEOUT') }}</dt>
                                        <dd>{{ numberText(ns.timeouts.count) }}</dd>
                                    </div>
                                    <div class="settings-statistics-dl-item">
                                        <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.TOTAL') }}</dt>
                                        <dd>{{ numberText(ns.timeouts.total) }}</dd>
                                    </div>
                                    <div class="settings-statistics-dl-item">
                                        <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.COL_TIMEOUT_RATE') }}</dt>
                                        <dd>
                                            {{ timeoutRateText(ns.timeouts) }}
                                            <StatisticsStatusBadge :status="ns.timeouts.rateStatus" :reason="ns.timeouts.rateReason" />
                                        </dd>
                                    </div>
                                </dl>
                                <p v-if="hasTimeoutCompareValues(ns.timeouts)" class="settings-statistics-cell-meta">
                                    {{ timeoutCompareValuesText(ns.timeouts) }}
                                </p>
                                <div class="settings-statistics-card-row">
                                    <ComparisonValue
                                        :comparison="ns.timeouts.comparison"
                                        :label="i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.TIMEOUT_COMPARISON')"
                                    />
                                    <ComparisonValue
                                        v-if="ns.timeouts.rateComparison"
                                        :comparison="ns.timeouts.rateComparison"
                                        :label="i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.TIMEOUT_RATE_COMPARISON')"
                                    />
                                </div>
                            </div>
                            <div class="settings-statistics-card-row">
                                <span class="settings-statistics-comparison-label">
                                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.COMPARISON') }}:
                                </span>
                                <ComparisonStatusBadge :status="ns.comparison?.status" :reason="ns.comparison?.reason" />
                                <span v-if="ns.comparison?.summary" class="settings-statistics-cell-meta">
                                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.COMPARE_SUMMARY', {
                                        valid: numberText(ns.comparison.summary.valid),
                                        timeout: numberText(ns.comparison.summary.timeout),
                                        total: numberText(ns.comparison.summary.total)
                                    }) }}
                                </span>
                            </div>
                        </div>
                    </div>
                </article>
            </section>

            <section class="settings-statistics-section" aria-labelledby="statistics-dns-cache-title">
                <h4 id="statistics-dns-cache-title">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.CACHE_TITLE') }}</h4>
                <div v-if="!cache" class="settings-statistics-state settings-empty">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.CACHE_EMPTY') }}
                </div>
                <article v-else class="config-frame settings-statistics-card" data-dns-cache>
                    <header class="settings-statistics-card-header">
                        <h5>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.CACHE_TITLE') }}</h5>
                        <StatisticsStatusBadge :status="cache.status" :reason="cache.reason" />
                    </header>
                    <p class="settings-statistics-note" role="note">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.CACHE_SNAPSHOT_NOTE') }}
                    </p>
                    <div v-if="cache.available === false || cache.status === 'missing'" class="settings-statistics-state settings-empty">
                        <span>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE') }}</span>
                        <StatisticsStatusBadge :status="cache.hitRateStatus" :reason="cache.hitRateReason" />
                    </div>
                    <template v-else>
                        <dl class="settings-statistics-dl">
                            <div class="settings-statistics-dl-item">
                                <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.CACHE_HITS') }}</dt>
                                <dd>{{ numberText(cache.hits) }}</dd>
                            </div>
                            <div class="settings-statistics-dl-item">
                                <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.CACHE_MISSES') }}</dt>
                                <dd>{{ numberText(cache.misses) }}</dd>
                            </div>
                            <div class="settings-statistics-dl-item">
                                <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.CACHE_TOTAL') }}</dt>
                                <dd>{{ numberText(cache.totalLookups) }}</dd>
                            </div>
                            <div class="settings-statistics-dl-item">
                                <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.CACHE_HIT_RATE') }}</dt>
                                <dd>
                                    {{ cache.hitRate !== null && cache.hitRate !== undefined
                                        ? formatStatisticsNumber(cache.hitRate, locale) + ' %'
                                        : i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE') }}
                                    <StatisticsStatusBadge :status="cache.hitRateStatus" :reason="cache.hitRateReason" />
                                </dd>
                            </div>
                            <div class="settings-statistics-dl-item">
                                <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.CACHE_WINDOW_START') }}</dt>
                                <dd>{{ timestamp(cache.windowStart) }}</dd>
                            </div>
                            <div class="settings-statistics-dl-item">
                                <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.CACHE_WINDOW_END') }}</dt>
                                <dd>{{ timestamp(cache.windowEnd) }}</dd>
                            </div>
                        </dl>
                        <div class="settings-statistics-card-row">
                            <StatisticsStatusBadge :status="cache.windowStatus" :reason="cache.windowReason" />
                            <ComparisonValue
                                :comparison="cache.comparison"
                                :label="i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMPARISON.LABEL')"
                            />
                        </div>
                    </template>
                    <div v-if="cache.windowCounters || cache.windowScoped !== undefined" class="settings-statistics-cache-window" data-cache-window>
                        <h6>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.CACHE_WINDOW_TITLE') }}</h6>
                        <p v-if="cacheWindowUnavailableNote" class="settings-statistics-note settings-statistics-window-unavailable" role="note">
                            {{ cacheWindowUnavailableNote }}
                        </p>
                        <dl v-if="cache.windowScoped === true && cacheWindowCounters && hasWindowCounterNumbers(cacheWindowCounters)" class="settings-statistics-dl settings-statistics-dl-compact">
                            <div class="settings-statistics-dl-item">
                                <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.CACHE_HITS') }}</dt>
                                <dd>{{ numberText(cacheWindowCounters.hits) }}</dd>
                            </div>
                            <div class="settings-statistics-dl-item">
                                <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.CACHE_MISSES') }}</dt>
                                <dd>{{ numberText(cacheWindowCounters.misses) }}</dd>
                            </div>
                            <div class="settings-statistics-dl-item">
                                <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.CACHE_TOTAL') }}</dt>
                                <dd>{{ numberText(cacheWindowCounters.totalLookups) }}</dd>
                            </div>
                            <div class="settings-statistics-dl-item">
                                <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.CACHE_HIT_RATE') }}</dt>
                                <dd>{{ percentText(cacheWindowCounters.hitRate) }}</dd>
                            </div>
                        </dl>
                        <div v-if="cacheWindowCounters" class="settings-statistics-card-row">
                            <StatisticsStatusBadge :status="cacheWindowCounters.status" :reason="cacheWindowCounters.reason" />
                            <StatisticsStatusBadge :status="cacheWindowCounters.hitRateStatus" :reason="cacheWindowCounters.hitRateReason" />
                            <span v-if="cacheWindowCounters.from || cacheWindowCounters.to" class="settings-statistics-cell-meta">
                                {{ formatStatisticsTimestamp(cacheWindowCounters.from, timezone, locale) }} – {{ formatStatisticsTimestamp(cacheWindowCounters.to, timezone, locale) }}
                            </span>
                        </div>
                        <div v-if="cache.windowCounters?.comparison" class="settings-statistics-card-row">
                            <ComparisonValue
                                :comparison="cache.windowCounters.comparison"
                                :label="i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMPARISON.LABEL')"
                            />
                        </div>
                    </div>
                </article>
            </section>

            <section class="settings-statistics-section" aria-labelledby="statistics-dns-series-title">
                <h4 id="statistics-dns-series-title">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.SERIES_TITLE') }}</h4>
                <div v-if="seriesList.length === 0" class="settings-statistics-state settings-empty">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.SERIES_EMPTY') }}
                </div>
                <article
                    v-for="series in seriesList"
                    :key="series.id"
                    class="config-frame settings-statistics-card settings-statistics-series-card"
                    :data-series-id="series.id"
                >
                    <header class="settings-statistics-card-header">
                        <div>
                            <h5>{{ seriesTitle(series) }}</h5>
                            <span class="settings-statistics-cell-meta">
                                {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.BUCKET') }}:
                                {{ resolutionLabel(series) }}
                                <template v-if="series.captureStart">
                                    · {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.CAPTURE_START_VALUE', { time: timestamp(series.captureStart) }) }}
                                </template>
                            </span>
                        </div>
                        <StatisticsStatusBadge :status="series.status" :reason="series.reason" />
                    </header>
                    <p v-if="noDataCount(series.points) > 0" class="settings-statistics-note" role="note">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.NO_DATA_BUCKETS', {
                            count: noDataCount(series.points),
                            total: (series.points || []).length
                        }) }}
                    </p>
                    <StatisticsLineChart
                        :title="i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.CHART_TITLE', { title: seriesTitle(series) })"
                        :series="chartSeriesForPoints(Array.isArray(series.points) ? series.points : [])"
                        :x-labels="pointLabels(series.points)"
                    />
                    <details class="settings-statistics-table-details">
                        <summary>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.TABLE_DATA') }}</summary>
                        <div class="settings-table-scroll">
                            <table class="settings-table settings-statistics-table">
                                <thead>
                                    <tr>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.COL_FROM') }}</th>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.COL_TO') }}</th>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.VALID') }}</th>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.INVALID') }}</th>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.TIMEOUT') }}</th>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.ERROR') }}</th>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.TOTAL') }}</th>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.COL_TIMEOUT_RATE') }}</th>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.MEDIAN_MS') }}</th>
                                    </tr>
                                </thead>
                                <tbody>
                                    <tr v-for="(row, index) in tableRows(series.points)" :key="index">
                                        <td>{{ row.from }}</td>
                                        <td>{{ row.to }}</td>
                                        <td>{{ row.valid }}</td>
                                        <td>{{ row.invalid }}</td>
                                        <td>{{ row.timeout }}</td>
                                        <td>{{ row.error }}</td>
                                        <td>{{ row.total }}</td>
                                        <td>{{ row.timeoutRate }}</td>
                                        <td>{{ row.medianMs }}</td>
                                    </tr>
                                </tbody>
                            </table>
                        </div>
                    </details>
                    <div class="settings-statistics-card-row">
                        <span class="settings-statistics-comparison-label">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.COMPARISON') }}:
                        </span>
                        <ComparisonStatusBadge :status="effectiveCompareStatus(series)" :reason="effectiveCompareReason(series)" />
                        <span v-if="effectiveComparePoints(series).length > 0" class="settings-statistics-cell-meta">
                            {{ compareTotals(effectiveComparePoints(series)) }}
                        </span>
                    </div>
                    <template v-if="compareSeriesFor(series)">
                        <div class="settings-statistics-card-row" :data-compare-series-id="compareSeriesFor(series)?.id">
                            <span class="settings-statistics-comparison-label">
                                {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.COMPARE_SERIES') }}:
                            </span>
                            <span class="settings-statistics-cell-meta">{{ compareSeriesFor(series)?.id }}</span>
                            <span v-if="compareSeriesFor(series)?.resolutionSeconds" class="settings-statistics-cell-meta">
                                {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.BUCKET') }}:
                                {{ formatBucketSeconds(compareSeriesFor(series)?.resolutionSeconds, i18n) }}
                            </span>
                            <span v-if="compareSeriesFor(series)?.from && compareSeriesFor(series)?.to" class="settings-statistics-cell-meta">
                                {{ formatStatisticsTimestamp(compareSeriesFor(series)?.from, timezone, locale) }} – {{ formatStatisticsTimestamp(compareSeriesFor(series)?.to, timezone, locale) }}
                            </span>
                        </div>
                    </template>
                    <StatisticsLineChart
                        v-if="effectiveComparePoints(series).length > 0"
                        :title="i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.COMPARE_CHART_TITLE', { title: seriesTitle(series) })"
                        :series="chartSeriesForPoints(effectiveComparePoints(series))"
                        :x-labels="pointLabels(effectiveComparePoints(series))"
                    />
                    <details v-if="effectiveComparePoints(series).length > 0" class="settings-statistics-table-details">
                        <summary>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.COMPARE_SERIES') }}</summary>
                        <div class="settings-table-scroll">
                            <table class="settings-table settings-statistics-table">
                                <thead>
                                    <tr>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.COL_FROM') }}</th>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.COL_TO') }}</th>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.VALID') }}</th>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.TIMEOUT') }}</th>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.ERROR') }}</th>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.TOTAL') }}</th>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.COL_TIMEOUT_RATE') }}</th>
                                    </tr>
                                </thead>
                                <tbody>
                                    <tr v-for="(row, index) in tableRows(effectiveComparePoints(series))" :key="index">
                                        <td>{{ row.from }}</td>
                                        <td>{{ row.to }}</td>
                                        <td>{{ row.valid }}</td>
                                        <td>{{ row.timeout }}</td>
                                        <td>{{ row.error }}</td>
                                        <td>{{ row.total }}</td>
                                        <td>{{ row.timeoutRate }}</td>
                                    </tr>
                                </tbody>
                            </table>
                        </div>
                    </details>
                </article>
            </section>

            <section class="settings-statistics-section" aria-labelledby="statistics-dns-local-zones-title">
                <h4 id="statistics-dns-local-zones-title">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.LOCAL_ZONES_TITLE') }}</h4>
                <p v-if="props.data.localZonesTruncated" class="settings-statistics-note" role="note">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.TRUNCATED') }}
                </p>
                <div v-if="localZones.length === 0" class="settings-statistics-state settings-empty">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.LOCAL_ZONES_EMPTY') }}
                </div>
                <div v-else class="settings-table-scroll">
                    <table class="settings-table settings-statistics-table">
                        <thead>
                            <tr>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.ZONE') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.LOCAL_HITS') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.LOCAL_ERRORS') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.LOCAL_LATENCY') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DNS.LOCAL_COUNT') }}</th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr v-for="zone in localZones" :key="zone.zone">
                                <td>{{ zone.zone }}</td>
                                <td>{{ numberText(zone.hits) }}</td>
                                <td>{{ numberText(zone.errors) }}</td>
                                <td>{{ numberText(zone.latencyMsAvg) }} {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.UNIT_MS') }}</td>
                                <td>{{ numberText(zone.latencyCount) }}</td>
                            </tr>
                        </tbody>
                    </table>
                </div>
            </section>

            <SinceBootStrip
                v-if="topLevelSinceBoot.length > 0"
                :items="topLevelSinceBoot"
                :timezone="timezone"
            />
            <SinceBootStrip
                v-else-if="cacheSinceBootItems.length > 0"
                :items="cacheSinceBootItems"
                :timezone="timezone"
            />
        </template>
        <template #empty>
            <p class="settings-statistics-state settings-empty">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NO_DATA') }}</p>
        </template>
    </StatisticsPanelShell>
</template>
