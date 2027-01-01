<script setup lang="ts">
import { computed, inject } from 'vue';
import { settingsContextKey } from '../../../context';
import {
    deviceAnalysisTextKey,
    formatDiagnosticDateTime,
    type DeviceAnalysisComparisonMetric,
    type DeviceAnalysisComparisonResponse
} from '../../../services/diagnosticTools';
import {
    formatLatency,
    formatNumber,
    formatSigned,
    metricNumber,
    sourceReasonLabelKey,
    stageLabelKey
} from './deviceAnalysisFormat';

const props = defineProps<{
    comparison: DeviceAnalysisComparisonResponse | null;
    loading?: boolean;
    errorKey?: string | null;
    split: 'auto' | 'exception' | 'marker';
    beforeSeconds: number;
}>();

const emit = defineEmits<{
    (e: 'retry'): void;
    (e: 'update:split', value: 'auto' | 'exception' | 'marker'): void;
    (e: 'update:beforeSeconds', value: number): void;
}>();

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const locale = computed(() => (i18n.locale.value === 'de' ? 'de' : 'en'));

const comparisonSafe = computed<DeviceAnalysisComparisonResponse>(() => props.comparison || {});
const metrics = computed<Record<string, DeviceAnalysisComparisonMetric>>(() => {
    const value = comparisonSafe.value.metrics;
    return value && typeof value === 'object' ? value : {};
});

const SPLIT_OPTIONS: Array<'auto' | 'exception' | 'marker'> = ['auto', 'exception', 'marker'];
const BEFORE_OPTIONS = [30, 60, 120];

function onSplitChange(event: Event): void {
    const value = (event.target as HTMLSelectElement).value;
    if (value === 'auto' || value === 'exception' || value === 'marker') {
        emit('update:split', value);
    }
}

function onBeforeChange(event: Event): void {
    const value = Number((event.target as HTMLSelectElement).value);
    if (Number.isFinite(value)) {
        emit('update:beforeSeconds', value);
    }
}

function metricStatus(metric: DeviceAnalysisComparisonMetric | undefined): 'missing' | 'insufficient_data' | 'measured' {
    if (!metric) {
        return 'missing';
    }
    if (metric.status === 'missing' || typeof metric.before === 'undefined' && typeof metric.during === 'undefined') {
        return 'missing';
    }
    if (metric.insufficientData === true || metric.status === 'insufficient_data') {
        return 'insufficient_data';
    }
    return 'measured';
}

function blockCounts(metric: DeviceAnalysisComparisonMetric | undefined, side: 'before' | 'during'): string {
    const total = metricNumber(metric, side, 'total');
    const blocked = metricNumber(metric, side, 'blocked');
    const allowed = metricNumber(metric, side, 'allowed');
    if (total === null && blocked === null && allowed === null) {
        return '—';
    }
    return i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.DECISIONS_VALUE', {
        total: formatNumber(total, locale.value),
        blocked: formatNumber(blocked, locale.value),
        allowed: formatNumber(allowed, locale.value)
    });
}

function decisionDelta(metric: DeviceAnalysisComparisonMetric | undefined): string {
    const total = metricNumber(metric, 'delta', 'total');
    const blocked = metricNumber(metric, 'delta', 'blocked');
    const allowed = metricNumber(metric, 'delta', 'allowed');
    if (total === null && blocked === null && allowed === null) {
        return '—';
    }
    return i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.DECISIONS_DELTA', {
        total: formatSigned(total, locale.value),
        blocked: formatSigned(blocked, locale.value),
        allowed: formatSigned(allowed, locale.value)
    });
}

function dnsValue(metric: DeviceAnalysisComparisonMetric | undefined, side: 'before' | 'during'): string {
    const events = metricNumber(metric, side, 'events');
    const answers = metricNumber(metric, side, 'answers');
    const ipv4 = metricNumber(metric, side, 'ipv4');
    const ipv6 = metricNumber(metric, side, 'ipv6');
    if (events === null && answers === null) {
        return '—';
    }
    return i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.DNS_VALUE', {
        events: formatNumber(events, locale.value),
        answers: formatNumber(answers, locale.value),
        ipv4: formatNumber(ipv4, locale.value),
        ipv6: formatNumber(ipv6, locale.value)
    });
}

function dnsDelta(metric: DeviceAnalysisComparisonMetric | undefined): string {
    const answers = metricNumber(metric, 'delta', 'answers');
    const ipv4 = metricNumber(metric, 'delta', 'ipv4');
    const ipv6 = metricNumber(metric, 'delta', 'ipv6');
    if (answers === null && ipv4 === null && ipv6 === null) {
        return '—';
    }
    return i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.DNS_DELTA', {
        answers: formatSigned(answers, locale.value),
        ipv4: formatSigned(ipv4, locale.value),
        ipv6: formatSigned(ipv6, locale.value)
    });
}

function singleAnswerValue(metric: DeviceAnalysisComparisonMetric | undefined, side: 'before' | 'during'): string {
    const value = metricNumber(metric, side, 'answers');
    return value === null ? '—' : i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.ANSWER_COUNT', {
        count: formatNumber(value, locale.value)
    });
}

function singleAnswerDelta(metric: DeviceAnalysisComparisonMetric | undefined): string {
    const value = metricNumber(metric, 'delta', 'answers');
    return value === null ? '—' : formatSigned(value, locale.value);
}

function connectionValue(metric: DeviceAnalysisComparisonMetric | undefined, side: 'before' | 'during'): string {
    const value = metricNumber(metric, side, 'connections');
    return value === null ? '—' : i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.CONNECTION_COUNT', {
        count: formatNumber(value, locale.value)
    });
}

function connectionDelta(metric: DeviceAnalysisComparisonMetric | undefined): string {
    const value = metricNumber(metric, 'delta', 'connections');
    return value === null ? '—' : formatSigned(value, locale.value);
}

function reasonsText(byReason: unknown): string {
    if (!byReason || typeof byReason !== 'object') {
        return '';
    }
    return Object.keys(byReason as Record<string, unknown>)
        .map((reason) => reason + ': ' + formatNumber(Number((byReason as Record<string, unknown>)[reason]), locale.value))
        .join(', ');
}

function abortValue(metric: DeviceAnalysisComparisonMetric | undefined, side: 'before' | 'during'): string {
    const bucket = side === 'before' ? metric?.before : metric?.during;
    const total = metricNumber(metric, side, 'total');
    if (total === null) {
        return '—';
    }
    const reasons = reasonsText(bucket?.byReason);
    if (!reasons) {
        return formatNumber(total, locale.value);
    }
    return formatNumber(total, locale.value) + ' (' + reasons + ')';
}

function abortDelta(metric: DeviceAnalysisComparisonMetric | undefined): string {
    const value = metricNumber(metric, 'delta', 'total');
    return value === null ? '—' : formatSigned(value, locale.value);
}

function latencyValue(metric: DeviceAnalysisComparisonMetric | undefined, side: 'before' | 'during'): string {
    const samples = metricNumber(metric, side, 'samples');
    const min = metricNumber(metric, side, 'minMs');
    const max = metricNumber(metric, side, 'maxMs');
    const avg = metricNumber(metric, side, 'avgMs');
    if (samples === null) {
        return '—';
    }
    return i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.LATENCY_VALUE', {
        samples: formatNumber(samples, locale.value),
        min: formatLatency(min, locale.value),
        max: formatLatency(max, locale.value),
        avg: formatLatency(avg, locale.value)
    });
}

function latencyDelta(metric: DeviceAnalysisComparisonMetric | undefined): string {
    const avg = metricNumber(metric, 'delta', 'avgMs');
    const samples = metricNumber(metric, 'delta', 'samples');
    if (avg === null && samples === null) {
        return '—';
    }
    const parts: string[] = [];
    if (avg !== null) {
        parts.push(i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.LATENCY_DELTA_AVG', {
            value: formatSigned(Math.round(avg * 10) / 10, locale.value)
        }));
    }
    if (samples !== null) {
        parts.push(i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.LATENCY_DELTA_SAMPLES', {
            value: formatSigned(samples, locale.value)
        }));
    }
    return parts.join(' · ');
}

function missingMetricReason(metric: DeviceAnalysisComparisonMetric | undefined): string {
    const reason = metric?.reason;
    if (!reason) {
        return i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.MISSING');
    }
    const key = sourceReasonLabelKey(reason);
    return i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.MISSING_REASON', {
        reason: i18n.has(key) ? i18n.t(key) : String(reason)
    });
}

interface ComparisonRow {
    key: string;
    labelKey: string;
    status: 'measured' | 'insufficient_data' | 'missing';
    before: string;
    during: string;
    delta: string;
    statusText: string;
}

const rows = computed<ComparisonRow[]>(() => {
    const m = metrics.value;
    const build = (
        key: string,
        labelKey: string,
        metric: DeviceAnalysisComparisonMetric | undefined,
        before: (metric: DeviceAnalysisComparisonMetric | undefined) => string,
        during: (metric: DeviceAnalysisComparisonMetric | undefined) => string,
        delta: (metric: DeviceAnalysisComparisonMetric | undefined) => string
    ): ComparisonRow => {
        const status = metricStatus(metric);
        if (status === 'missing') {
            return {
                key,
                labelKey,
                status,
                before: '—',
                during: '—',
                delta: '—',
                statusText: missingMetricReason(metric)
            };
        }
        return {
            key,
            labelKey,
            status,
            before: before(metric),
            during: during(metric),
            delta: delta(metric),
            statusText: status === 'insufficient_data'
                ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.INSUFFICIENT_DATA')
                : i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.STATUS_MEASURED')
        };
    };
    return [
        build('decisions', 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.METRIC_DECISIONS', m.decisions,
            (metric) => blockCounts(metric, 'before'), (metric) => blockCounts(metric, 'during'), decisionDelta),
        build('dnsAnswers', 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.METRIC_DNS_ANSWERS', m.dnsAnswers,
            (metric) => dnsValue(metric, 'before'), (metric) => dnsValue(metric, 'during'), dnsDelta),
        build('ipv4', 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.METRIC_IPV4', m.ipv4,
            (metric) => singleAnswerValue(metric, 'before'), (metric) => singleAnswerValue(metric, 'during'), singleAnswerDelta),
        build('ipv6', 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.METRIC_IPV6', m.ipv6,
            (metric) => singleAnswerValue(metric, 'before'), (metric) => singleAnswerValue(metric, 'during'), singleAnswerDelta),
        build('tcp', 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.METRIC_TCP', m.tcp,
            (metric) => connectionValue(metric, 'before'), (metric) => connectionValue(metric, 'during'), connectionDelta),
        build('tls', 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.METRIC_TLS', m.tls,
            () => '—', () => '—', () => '—'),
        build('quic', 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.METRIC_QUIC', m.quic,
            () => '—', () => '—', () => '—'),
        build('aborts', 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.METRIC_ABORTS', m.aborts,
            (metric) => abortValue(metric, 'before'), (metric) => abortValue(metric, 'during'), abortDelta),
        build('latency', 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.METRIC_LATENCY', m.latency,
            (metric) => latencyValue(metric, 'before'), (metric) => latencyValue(metric, 'during'), latencyDelta)
    ];
});

const caveatText = computed(() => {
    const key = deviceAnalysisTextKey(
        comparisonSafe.value.caveatKey,
        'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.DESCRIPTIVE_ONLY'
    );
    return i18n.has(key) ? i18n.t(key) : i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.DESCRIPTIVE_ONLY');
});
const unavailableReason = computed(() => {
    const key = deviceAnalysisTextKey(
        comparisonSafe.value.reasonKey,
        'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.NO_REFERENCE'
    );
    return i18n.has(key) ? i18n.t(key) : i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.NO_REFERENCE');
});
const insufficientOverallKey = computed(() => {
    const fallback = 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.INSUFFICIENT_DATA';
    const key = deviceAnalysisTextKey(comparisonSafe.value.insufficientDataKey, fallback);
    return i18n.has(key) ? key : fallback;
});
const splitAtText = computed(() => {
    const at = comparisonSafe.value.split?.at;
    return at ? formatDiagnosticDateTime(at, locale.value) : '—';
});
const splitSourceText = computed(() => {
    const source = comparisonSafe.value.split?.source;
    if (source === 'exception') {
        return i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.SPLIT_SOURCE_EXCEPTION');
    }
    if (source === 'marker') {
        return i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.SPLIT_SOURCE_MARKER');
    }
    return i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.SPLIT_SOURCE_AUTO');
});
const beforeWindowText = computed(() => {
    const before = comparisonSafe.value.before;
    return formatDiagnosticDateTime(before?.from || null, locale.value) + ' – ' + formatDiagnosticDateTime(before?.to || null, locale.value);
});
const duringWindowText = computed(() => {
    const during = comparisonSafe.value.during;
    return formatDiagnosticDateTime(during?.from || null, locale.value) + ' – ' + formatDiagnosticDateTime(during?.to || null, locale.value);
});
const missingRows = computed(() => {
    const list = Array.isArray(comparisonSafe.value.missing) ? comparisonSafe.value.missing : [];
    return list.map((entry) => {
        const stageKey = stageLabelKey(entry.stage);
        const stage = stageKey && i18n.has(stageKey) ? i18n.t(stageKey) : String(entry.stage || '—');
        const reasonKey = sourceReasonLabelKey(entry.reason);
        const reason = i18n.has(reasonKey) ? i18n.t(reasonKey) : String(entry.reason || '');
        return {
            stage: entry.stage,
            text: i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.TIMELINE.MISSING_ROW', { stage, reason }),
            textKey: entry.textKey
        };
    });
});
</script>

<template>
    <section
        class="config-frame device-analysis-comparison"
        aria-labelledby="device-analysis-comparison-title"
        data-analysis-comparison
    >
        <header class="device-analysis-section-header">
            <h4 id="device-analysis-comparison-title">
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.TITLE') }}
            </h4>
            <p class="settings-info-text">
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.SUBTITLE') }}
            </p>
        </header>

        <div class="device-analysis-comparison-controls">
            <label class="settings-field" for="device-analysis-comparison-split">
                <span class="settings-field-label">
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.SPLIT_LABEL') }}
                </span>
                <select
                    id="device-analysis-comparison-split"
                    class="settings-select"
                    :value="props.split"
                    data-comparison-split
                    @change="onSplitChange"
                >
                    <option v-for="option in SPLIT_OPTIONS" :key="option" :value="option">
                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.SPLIT_' + option.toUpperCase()) }}
                    </option>
                </select>
            </label>
            <label class="settings-field" for="device-analysis-comparison-before">
                <span class="settings-field-label">
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.BEFORE_LABEL') }}
                </span>
                <select
                    id="device-analysis-comparison-before"
                    class="settings-select"
                    :value="props.beforeSeconds"
                    data-comparison-before-seconds
                    @change="onBeforeChange"
                >
                    <option v-for="seconds in BEFORE_OPTIONS" :key="seconds" :value="seconds">
                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.BEFORE_SECONDS', { seconds }) }}
                    </option>
                </select>
            </label>
            <button
                type="button"
                class="eb-button eb-button-secondary"
                :disabled="props.loading === true"
                data-comparison-refresh
                @click="emit('retry')"
            >
                {{ props.loading === true
                    ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.REFRESHING')
                    : i18n.t('ADMINCONSOLE.DIAGNOSTICS.REFRESH') }}
            </button>
        </div>

        <p class="settings-info-text device-analysis-comparison-caveat" role="note" data-comparison-caveat>
            {{ caveatText }}
        </p>

        <p v-if="props.errorKey" class="settings-field-error" role="alert" data-comparison-error>
            {{ i18n.t(props.errorKey) }}
            <button type="button" class="settings-orange-link" data-comparison-retry @click="emit('retry')">
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RETRY') }}
            </button>
        </p>

        <div v-else-if="props.loading && !props.comparison" class="settings-info-text" role="status" data-comparison-loading>
            {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.LOADING') }}
        </div>

        <div v-else-if="!props.comparison" class="settings-empty" data-comparison-empty>
            {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.EMPTY') }}
        </div>

        <template v-else>
            <div
                v-if="comparisonSafe.available === false"
                class="settings-warning-banner"
                role="note"
                data-comparison-unavailable
            >
                <p>{{ unavailableReason }}</p>
            </div>

            <template v-else>
                <dl class="settings-statistics-dl device-analysis-comparison-windows">
                    <div class="settings-statistics-dl-item">
                        <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.SPLIT_AT_LABEL') }}</dt>
                        <dd data-comparison-split-at>{{ splitSourceText }} · {{ splitAtText }}</dd>
                    </div>
                    <div class="settings-statistics-dl-item">
                        <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.BEFORE_WINDOW') }}</dt>
                        <dd data-comparison-before-window>{{ beforeWindowText }}</dd>
                    </div>
                    <div class="settings-statistics-dl-item">
                        <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.DURING_WINDOW') }}</dt>
                        <dd data-comparison-during-window>{{ duringWindowText }}</dd>
                    </div>
                </dl>

                <div
                    v-if="comparisonSafe.insufficientData === true"
                    class="settings-warning-banner"
                    role="note"
                    data-comparison-insufficient
                >
                    {{ i18n.t(insufficientOverallKey) }}
                </div>

                <div class="settings-table-scroll">
                    <table class="settings-table device-analysis-comparison-table" data-comparison-table>
                        <caption class="settings-statistics-sr-only">
                            {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.TABLE_CAPTION') }}
                        </caption>
                        <thead>
                            <tr>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.COL_METRIC') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.COL_BEFORE') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.COL_DURING') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.COL_DELTA') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.COL_STATUS') }}</th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr
                                v-for="row in rows"
                                :key="row.key"
                                :data-comparison-metric="row.key"
                                :data-comparison-status="row.status"
                            >
                                <th scope="row">{{ i18n.t(row.labelKey) }}</th>
                                <td data-comparison-before>{{ row.before }}</td>
                                <td data-comparison-during>{{ row.during }}</td>
                                <td data-comparison-delta>{{ row.delta }}</td>
                                <td data-comparison-status-cell>
                                    <span
                                        class="doctor-badge"
                                        :class="row.status === 'measured'
                                            ? 'doctor-badge-available'
                                            : 'doctor-badge-warning'"
                                    >
                                        {{ row.statusText }}
                                    </span>
                                </td>
                            </tr>
                        </tbody>
                    </table>
                </div>

                <div
                    v-if="typeof comparisonSafe.dropped === 'number' && comparisonSafe.dropped > 0"
                    class="settings-warning-banner"
                    role="note"
                    data-comparison-dropped
                >
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.TIMELINE.DROPPED', { count: comparisonSafe.dropped }) }}
                </div>
            </template>

            <ul v-if="missingRows.length > 0" class="device-analysis-missing-list" data-comparison-missing>
                <li
                    v-for="(entry, index) in missingRows"
                    :key="'comparison-missing-' + index"
                    :data-comparison-missing-stage="entry.stage"
                >
                    {{ entry.text }}
                </li>
            </ul>
        </template>
    </section>
</template>
