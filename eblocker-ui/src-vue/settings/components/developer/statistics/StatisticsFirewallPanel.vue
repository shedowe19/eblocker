<script setup lang="ts">
import { computed, inject, ref } from 'vue';
import { settingsContextKey } from '../../../context';
import type { AnalysisContext } from '../../../services/analysisContext';
import {
    StatisticsService,
    type FirewallResponseDto,
    type StatisticsSeriesDto,
    type TopDomainDto
} from '../../../services/statistics';
import type {
    DecisionRequestParams,
    DecisionView
} from '../../../services/firewallDecisions';
import {
    domainStatusKey,
    formatBucketSeconds,
    formatStatisticsNumber,
    formatStatisticsTimestamp
} from '../../../services/statisticsFormat';
import ComparisonValue from './ComparisonValue.vue';
import EnvelopeNotices from './EnvelopeNotices.vue';
import { doctorHrefForStatistics, openInDoctorLabel } from '../../doctor/doctorContext';
import DecisionBreakdownPanel from '../../pf/DecisionBreakdownPanel.vue';
import SinceBootStrip from './SinceBootStrip.vue';
import StatisticsLineChart, { type StatisticsChartSeries } from './StatisticsLineChart.vue';
import StatisticsPanelShell from './StatisticsPanelShell.vue';
import StatisticsStatusBadge from './StatisticsStatusBadge.vue';

const props = defineProps<{
    data: FirewallResponseDto | null;
    requestedContext: AnalysisContext;
    loading?: boolean;
    error?: string | null;
}>();

const emit = defineEmits<{ (e: 'retry'): void }>();
const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const locale = computed(() => i18n.locale.value);
const timezone = computed(() => props.data?.context?.timezone || undefined);

const seriesList = computed<StatisticsSeriesDto[]>(() => (Array.isArray(props.data?.series) ? props.data!.series! : []));
const topDomains = computed<TopDomainDto[]>(() => (Array.isArray(props.data?.topDomains) ? props.data!.topDomains! : []));
const windowDomains = computed(() => props.data?.windowDomains || null);
const windowTopDomains = computed<TopDomainDto[]>(() => (Array.isArray(windowDomains.value?.topDomains) ? windowDomains.value!.topDomains! : []));
const sinceBoot = computed(() => (Array.isArray(props.data?.sinceBoot) ? props.data!.sinceBoot! : []));
const deviceId = computed(() => props.requestedContext.deviceId || props.data?.deviceFilter?.requested || undefined);

const fallbackStatistics = new StatisticsService(ctx.api, ctx.logger);
const statisticsService = (ctx as unknown as { statistics?: StatisticsService }).statistics || fallbackStatistics;
const decisionsOpen = ref(false);
const decisionsTarget = ref<string | undefined>(undefined);
const decisionsView = ref<DecisionView>('all');
const decisionsFilterToken = ref(0);

function decisionsLoader(params: DecisionRequestParams, signal?: AbortSignal) {
    return statisticsService.getFirewallDecisions({ ...params, deviceId: deviceId.value }, signal);
}

function openDecisions(options: { target?: string; view?: DecisionView } = {}): void {
    decisionsTarget.value = options.target;
    decisionsView.value = options.view || 'all';
    decisionsFilterToken.value += 1;
    decisionsOpen.value = true;
}

function toggleDecisions(): void {
    if (decisionsOpen.value) {
        decisionsOpen.value = false;
        return;
    }
    decisionsTarget.value = undefined;
    decisionsView.value = 'all';
    decisionsFilterToken.value += 1;
    decisionsOpen.value = true;
}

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

function pointNumber(point: Record<string, unknown>, key: string): number | null {
    const value = point[key];
    return typeof value === 'number' && Number.isFinite(value)
        ? value
        : (typeof value === 'string' && value !== '' && Number.isFinite(Number(value)) ? Number(value) : null);
}

function pointLabels(series: StatisticsSeriesDto): string[] {
    return (series.points || []).map((point, index) => {
        const from = typeof point.from === 'string' ? formatStatisticsTimestamp(point.from, timezone.value, locale.value) : '';
        return from || '#' + (index + 1);
    });
}

function chartSeriesFor(series: StatisticsSeriesDto): StatisticsChartSeries[] {
    const points = Array.isArray(series.points) ? series.points : [];
    return [
        { key: 'queries', label: i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.SERIES_QUERIES'), values: points.map((point) => pointNumber(point, 'queries')), color: '#2563eb' },
        { key: 'blocked', label: i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.SERIES_BLOCKED'), values: points.map((point) => pointNumber(point, 'blocked')), color: '#dc2626' },
        { key: 'allowed', label: i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.SERIES_ALLOWED'), values: points.map((point) => pointNumber(point, 'allowed')), color: '#16a34a' }
    ];
}

function seriesTitle(series: StatisticsSeriesDto): string {
    if (series.labelKey && i18n.has(series.labelKey)) {
        return i18n.t(series.labelKey);
    }
    return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.SERIES_QUERIES');
}

function seriesTableRows(series: StatisticsSeriesDto): Array<{
    from: string; to: string; queries: string; blocked: string; allowed: string;
}> {
    return (series.points || []).map((point) => ({
        from: timestamp(typeof point.from === 'string' ? point.from : undefined),
        to: timestamp(typeof point.to === 'string' ? point.to : undefined),
        queries: numberText(pointNumber(point, 'queries')),
        blocked: numberText(pointNumber(point, 'blocked')),
        allowed: numberText(pointNumber(point, 'allowed'))
    }));
}

function resolutionText(seconds: number | null | undefined): string {
    if (seconds === undefined || seconds === null) {
        return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE');
    }
    return formatBucketSeconds(seconds, i18n);
}

function windowDomainEmpty(): boolean {
    return windowTopDomains.value.length === 0;
}

function openRecordingRouting(): void {
    if (!ctx.router || typeof ctx.router.goToState !== 'function') {
        return;
    }
    if (deviceId.value) {
        ctx.router.goToState('devicedetails', {
            initialTab: 'personalFirewall',
            query: { deviceId: deviceId.value, tab: 'personalFirewall' }
        });
    } else {
        ctx.router.goToState('devices');
    }
}

const noTimeResolution = computed(() => {
    const domains = props.data?.domains;
    return domains?.status === 'partial' && domains?.reason === 'no_time_resolution'
        || domains?.reason === 'no_time_resolution'
        || props.data?.recording?.reason === 'no_time_resolution';
});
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
                    :href="doctorHrefForStatistics('PF_DOMAIN_RECORDING', props.requestedContext)"
                    data-open-doctor="PF_DOMAIN_RECORDING"
                >
                    {{ openInDoctorLabel(i18n) }}
                </a>
                <a
                    class="settings-orange-link settings-statistics-open-doctor"
                    :href="doctorHrefForStatistics('MANUAL_RECORDING', props.requestedContext)"
                    data-open-doctor="MANUAL_RECORDING"
                >
                    {{ openInDoctorLabel(i18n) }}
                </a>
                <a
                    class="settings-orange-link settings-statistics-open-doctor"
                    :href="doctorHrefForStatistics('DEVICE_ANALYSIS', { ...props.requestedContext, range: { ...props.requestedContext.range } })"
                    data-open-doctor="DEVICE_ANALYSIS"
                    data-panel-doctor="DEVICE_ANALYSIS"
                >
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.DEVICE_ANALYSIS_ACTION') }}
                </a>
            </div>
            <p v-if="noTimeResolution" class="settings-statistics-note settings-statistics-no-time-resolution" role="note">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.NO_TIME_RESOLUTION') }}
            </p>

            <div class="settings-statistics-card-grid">
                <article v-if="props.data.totals" class="config-frame settings-statistics-card" data-firewall-totals>
                    <header class="settings-statistics-card-header">
                        <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.TOTALS_TITLE') }}</h4>
                        <StatisticsStatusBadge :status="props.data.totals.status" :reason="props.data.totals.reason" />
                    </header>
                    <dl class="settings-statistics-dl">
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.QUERIES') }}</dt>
                            <dd>{{ numberText(props.data.totals.queries) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.BLOCKED') }}</dt>
                            <dd>{{ numberText(props.data.totals.blocked) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.ALLOWED') }}</dt>
                            <dd>{{ numberText(props.data.totals.allowed) }}</dd>
                        </div>
                        <div v-if="props.data.totals.source" class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.SOURCE') }}</dt>
                            <dd><code>{{ props.data.totals.source }}</code></dd>
                        </div>
                        <div v-if="props.data.totals.captureStart" class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.CAPTURE') }}</dt>
                            <dd>{{ timestamp(props.data.totals.captureStart) }}</dd>
                        </div>
                    </dl>
                    <ComparisonValue
                        :comparison="props.data.comparison"
                        :label="i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMPARISON.LABEL')"
                    />
                </article>

                <article v-if="props.data.domains" class="config-frame settings-statistics-card" data-firewall-domains>
                    <header class="settings-statistics-card-header">
                        <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DOMAINS_TITLE') }}</h4>
                        <StatisticsStatusBadge :status="props.data.domains.status" :reason="props.data.domains.reason" />
                    </header>
                    <p class="settings-statistics-cell-meta">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DOMAINS_RECORDING_ONLY') }}
                    </p>
                    <dl class="settings-statistics-dl">
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DOMAINS_TOTAL') }}</dt>
                            <dd>{{ numberText(props.data.domains.total) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.ALLOWED') }}</dt>
                            <dd>{{ numberText(props.data.domains.allowed) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.PARTIALLY_BLOCKED') }}</dt>
                            <dd>{{ numberText(props.data.domains.partiallyBlocked) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.BLOCKED') }}</dt>
                            <dd>{{ numberText(props.data.domains.blocked) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DNS_REQUESTS') }}</dt>
                            <dd>{{ numberText(props.data.domains.dnsRequests) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.PATTERN_DECISIONS') }}</dt>
                            <dd>{{ numberText(props.data.domains.patternDecisions) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.RECORDING_START') }}</dt>
                            <dd>{{ timestamp(props.data.domains.recordingStart) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.RECORDING_END') }}</dt>
                            <dd>{{ timestamp(props.data.domains.recordingEnd) }}</dd>
                        </div>
                    </dl>
                </article>

                <article v-if="props.data.recording" class="config-frame settings-statistics-card" data-firewall-recording>
                    <header class="settings-statistics-card-header">
                        <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.RECORDING_TITLE') }}</h4>
                        <StatisticsStatusBadge :status="props.data.recording.status" :reason="props.data.recording.reason" />
                    </header>
                    <dl class="settings-statistics-dl">
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.RECORDING_ENABLED') }}</dt>
                            <dd>
                                {{ props.data.recording.enabled === true
                                    ? i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.ENABLED')
                                    : props.data.recording.enabled === false
                                        ? i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.DISABLED')
                                        : i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE') }}
                            </dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.RECORDING_START') }}</dt>
                            <dd>{{ timestamp(props.data.recording.start) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.RECORDING_END') }}</dt>
                            <dd>{{ timestamp(props.data.recording.end) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.CAPTURE') }}</dt>
                            <dd>{{ timestamp(props.data.recording.captureStart) }}</dd>
                        </div>
                    </dl>
                </article>
            </div>

            <section class="settings-statistics-section" aria-labelledby="statistics-firewall-series-title">
                <h4 id="statistics-firewall-series-title">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.SERIES_TITLE') }}</h4>
                <div v-if="seriesList.length === 0" class="settings-statistics-state settings-empty">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.SERIES_EMPTY') }}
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
                                {{ formatBucketSeconds(series.resolutionSeconds, i18n) }}
                                <template v-if="series.captureStart">
                                    · {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.CAPTURE_START_VALUE', { time: timestamp(series.captureStart) }) }}
                                </template>
                            </span>
                        </div>
                        <StatisticsStatusBadge :status="series.status" :reason="series.reason" />
                    </header>
                    <StatisticsLineChart
                        :title="i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.CHART_TITLE')"
                        :series="chartSeriesFor(series)"
                        :x-labels="pointLabels(series)"
                    />
                    <details class="settings-statistics-table-details">
                        <summary>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.TABLE_DATA') }}</summary>
                        <div class="settings-table-scroll">
                            <table class="settings-table settings-statistics-table">
                                <thead>
                                    <tr>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.COL_FROM') }}</th>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.COL_TO') }}</th>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.QUERIES') }}</th>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.BLOCKED') }}</th>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.ALLOWED') }}</th>
                                    </tr>
                                </thead>
                                <tbody>
                                    <tr v-for="(row, index) in seriesTableRows(series)" :key="index">
                                        <td>{{ row.from }}</td>
                                        <td>{{ row.to }}</td>
                                        <td>{{ row.queries }}</td>
                                        <td>{{ row.blocked }}</td>
                                        <td>{{ row.allowed }}</td>
                                    </tr>
                                </tbody>
                            </table>
                        </div>
                    </details>
                </article>
            </section>

            <section class="settings-statistics-section" aria-labelledby="statistics-firewall-top-domains-title">
                <h4 id="statistics-firewall-top-domains-title">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.TOP_DOMAINS_TITLE') }}
                </h4>
                <p class="settings-statistics-cell-meta">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.TOP_DOMAINS_COUNT', { count: numberText(props.data.totalDomains) }) }}
                </p>
                <p v-if="props.data.topDomainsTruncated" class="settings-statistics-note" role="note">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.TRUNCATED') }}
                </p>
                <div v-if="topDomains.length === 0" class="settings-statistics-state settings-empty">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.TOP_DOMAINS_EMPTY') }}
                </div>
                <div v-else class="settings-table-scroll">
                    <table class="settings-table settings-statistics-table">
                        <thead>
                            <tr>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.COL_DOMAIN') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.COL_STATUS') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.COL_REQUESTS') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.COL_DNS_PATTERN') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.COL_BLOCKED_ALLOWED') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.COL_DEVICES') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DECISIONS.COL_DECISIONS') }}</th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr v-for="domain in topDomains" :key="domain.domain" :data-domain="domain.domain">
                                <td class="settings-statistics-domain">{{ domain.domain }}</td>
                                <td>
                                    <span class="settings-statistics-domain-status" :class="'is-' + (domain.status || 'unknown')">
                                        {{ i18n.t(domainStatusKey(domain.status)) }}
                                    </span>
                                </td>
                                <td>{{ numberText(domain.requests) }}</td>
                                <td>
                                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DNS_PATTERN_COUNTS', {
                                        dns: numberText(domain.dnsRequests),
                                        pattern: numberText(domain.patternDecisions)
                                    }) }}
                                </td>
                                <td>
                                    {{ numberText(domain.blockedRequests) }} / {{ numberText(domain.allowedRequests) }}
                                    <div class="settings-statistics-cell-meta">
                                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.PATTERN_COUNTS', {
                                            blocked: numberText(domain.patternBlocked),
                                            passed: numberText(domain.patternPassed)
                                        }) }}
                                    </div>
                                </td>
                                <td class="settings-statistics-device-ids">{{ (domain.deviceIds || []).join(', ') || '—' }}</td>
                                <td>
                                    <button
                                        type="button"
                                        class="settings-link-button settings-statistics-decisions-link"
                                        :aria-label="i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DECISIONS.TARGET_ARIA', { domain: domain.domain })"
                                        :data-decisions-target="domain.domain"
                                        @click="openDecisions({ target: domain.domain })"
                                    >{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DECISIONS.SHOW_TARGET') }}</button>
                                </td>
                            </tr>
                        </tbody>
                    </table>
                </div>
            </section>

            <section
                v-if="windowDomains"
                class="settings-statistics-section settings-statistics-window-domains"
                aria-labelledby="statistics-firewall-window-domains-title"
                data-firewall-window-domains
            >
                <div class="settings-statistics-card-header">
                    <h4 id="statistics-firewall-window-domains-title">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.WINDOW_DOMAINS_TITLE') }}
                    </h4>
                    <StatisticsStatusBadge :status="windowDomains.status" :reason="windowDomains.reason" />
                </div>
                <p class="settings-statistics-note" role="note">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.WINDOW_DOMAINS_NOTE') }}
                </p>
                <p
                    v-if="windowDomains.boundaryPartial"
                    class="settings-statistics-note settings-statistics-boundary-partial"
                    role="note"
                >
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.WINDOW_DOMAINS_BOUNDARY_PARTIAL') }}
                </p>
                <div class="config-frame settings-statistics-card">
                    <p class="settings-statistics-cell-meta">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.WINDOW_DOMAINS_RESOLUTION', {
                            resolution: resolutionText(windowDomains.resolutionSeconds)
                        }) }}
                    </p>
                    <dl class="settings-statistics-dl">
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.WINDOW_DOMAINS_BINS', {
                                included: numberText(windowDomains.binsIncluded),
                                boundary: numberText(windowDomains.boundaryBins)
                            }) }}</dt>
                            <dd>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.CAPTURE_START_VALUE', {
                                time: timestamp(windowDomains.captureStart || props.data.context?.captureStart)
                            }) }}</dd>
                        </div>
                    </dl>
                    <p class="settings-statistics-cell-meta">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.WINDOW_DOMAINS_RANGE', {
                            from: timestamp(windowDomains.from || props.data.context?.from),
                            to: timestamp(windowDomains.to || props.data.context?.to)
                        }) }}
                        · {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.WINDOW_DOMAINS_COVERED', {
                            from: timestamp(windowDomains.coveredFrom),
                            to: timestamp(windowDomains.coveredTo)
                        }) }}
                    </p>
                    <p class="settings-statistics-cell-meta">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.WINDOW_DOMAINS_NO_COMPARISON') }}
                    </p>
                    <div v-if="windowDomains.domains" class="settings-statistics-window-domain-summary">
                        <dl class="settings-statistics-dl">
                            <div class="settings-statistics-dl-item">
                                <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DOMAINS_TOTAL') }}</dt>
                                <dd>{{ numberText(windowDomains.domains.total) }}</dd>
                            </div>
                            <div class="settings-statistics-dl-item">
                                <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.ALLOWED') }}</dt>
                                <dd>{{ numberText(windowDomains.domains.allowed) }}</dd>
                            </div>
                            <div class="settings-statistics-dl-item">
                                <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.PARTIALLY_BLOCKED') }}</dt>
                                <dd>{{ numberText(windowDomains.domains.partiallyBlocked) }}</dd>
                            </div>
                            <div class="settings-statistics-dl-item">
                                <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.BLOCKED') }}</dt>
                                <dd>{{ numberText(windowDomains.domains.blocked) }}</dd>
                            </div>
                            <div class="settings-statistics-dl-item">
                                <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DNS_REQUESTS') }}</dt>
                                <dd>{{ numberText(windowDomains.domains.dnsRequests) }}</dd>
                            </div>
                            <div class="settings-statistics-dl-item">
                                <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.PATTERN_DECISIONS') }}</dt>
                                <dd>{{ numberText(windowDomains.domains.patternDecisions) }}</dd>
                            </div>
                        </dl>
                    </div>
                    <h5>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.TOP_DOMAINS_TITLE') }}</h5>
                    <p class="settings-statistics-cell-meta">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.TOP_DOMAINS_COUNT', { count: numberText(windowDomains.totalDomains) }) }}
                    </p>
                    <p v-if="windowDomains.topDomainsTruncated" class="settings-statistics-note" role="note">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.TRUNCATED') }}
                    </p>
                    <div v-if="windowDomainEmpty()" class="settings-statistics-state settings-empty">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.WINDOW_DOMAINS_EMPTY') }}
                    </div>
                    <div v-else class="settings-table-scroll">
                        <table class="settings-table settings-statistics-table">
                            <thead>
                                <tr>
                                    <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.COL_DOMAIN') }}</th>
                                    <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.COL_STATUS') }}</th>
                                    <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.COL_REQUESTS') }}</th>
                                    <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.COL_DNS_PATTERN') }}</th>
                                    <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.COL_BLOCKED_ALLOWED') }}</th>
                                    <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.COL_DEVICES') }}</th>
                                    <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DECISIONS.COL_DECISIONS') }}</th>
                                </tr>
                            </thead>
                            <tbody>
                                <tr v-for="domain in windowTopDomains" :key="domain.domain" :data-window-domain="domain.domain">
                                    <td class="settings-statistics-domain">{{ domain.domain }}</td>
                                    <td>
                                        <span class="settings-statistics-domain-status" :class="'is-' + (domain.status || 'unknown')">
                                            {{ i18n.t(domainStatusKey(domain.status)) }}
                                        </span>
                                    </td>
                                    <td>{{ numberText(domain.requests) }}</td>
                                    <td>
                                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DNS_PATTERN_COUNTS', {
                                            dns: numberText(domain.dnsRequests),
                                            pattern: numberText(domain.patternDecisions)
                                        }) }}
                                    </td>
                                    <td>
                                        {{ numberText(domain.blockedRequests) }} / {{ numberText(domain.allowedRequests) }}
                                        <div class="settings-statistics-cell-meta">
                                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.PATTERN_COUNTS', {
                                                blocked: numberText(domain.patternBlocked),
                                                passed: numberText(domain.patternPassed)
                                            }) }}
                                        </div>
                                    </td>
                                    <td class="settings-statistics-device-ids">{{ (domain.deviceIds || []).join(', ') || '—' }}</td>
                                    <td>
                                        <button
                                            type="button"
                                            class="settings-link-button settings-statistics-decisions-link"
                                            :aria-label="i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DECISIONS.TARGET_ARIA', { domain: domain.domain })"
                                            :data-decisions-target="domain.domain"
                                            @click="openDecisions({ target: domain.domain })"
                                        >{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DECISIONS.SHOW_TARGET') }}</button>
                                    </td>
                                </tr>
                            </tbody>
                        </table>
                    </div>
                </div>
            </section>

            <section
                class="settings-statistics-section settings-statistics-decisions"
                aria-labelledby="statistics-firewall-decisions-title"
                data-firewall-decisions
            >
                <div class="settings-statistics-card-header">
                    <h4 id="statistics-firewall-decisions-title">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DECISIONS.TITLE') }}
                    </h4>
                    <button
                        type="button"
                        class="eb-button eb-button-secondary settings-statistics-decisions-toggle"
                        :aria-expanded="decisionsOpen ? 'true' : 'false'"
                        aria-controls="statistics-firewall-decisions-panel"
                        data-decisions-toggle
                        @click="toggleDecisions"
                    >
                        {{ decisionsOpen
                            ? i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DECISIONS.CLOSE')
                            : i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DECISIONS.OPEN') }}
                    </button>
                </div>
                <p class="settings-statistics-note" role="note">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DECISIONS.LEGACY_NOTE') }}
                </p>
                <div
                    v-if="decisionsOpen"
                    id="statistics-firewall-decisions-panel"
                    data-firewall-decisions-panel
                >
                    <DecisionBreakdownPanel
                        mode="statistics"
                        :range="props.requestedContext.range"
                        :device-id="deviceId"
                        :loader="decisionsLoader"
                        :show-title="false"
                        title-key="ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DECISIONS.TITLE"
                        :initial-view="decisionsView"
                        :initial-target="decisionsTarget"
                        :filter-token="decisionsFilterToken"
                    />
                </div>
            </section>

            <div class="settings-statistics-link-row">
                <button type="button" class="eb-button eb-button-secondary settings-statistics-recording-link" @click="openRecordingRouting">
                    {{ deviceId
                        ? i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.OPEN_RECORDING')
                        : i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.CHOOSE_DEVICE_RECORDING') }}
                </button>
            </div>

            <SinceBootStrip :items="sinceBoot" :timezone="timezone" />
        </template>
        <template #empty>
            <p class="settings-statistics-state settings-empty">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NO_DATA') }}</p>
        </template>
    </StatisticsPanelShell>
</template>
