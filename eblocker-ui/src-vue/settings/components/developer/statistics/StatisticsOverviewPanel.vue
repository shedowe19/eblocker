<script setup lang="ts">
import { computed, inject } from 'vue';
import { settingsContextKey } from '../../../context';
import type { AnalysisContext } from '../../../services/analysisContext';
import {
    isStatisticsView,
    type KpiCardDto,
    type OverviewResponseDto,
    type StatisticsLinkHintDto,
    type StatisticsView
} from '../../../services/statistics';
import {
    formatStatisticsNumber,
    formatStatisticsTimestamp,
    kpiStateKey,
    unitKey
} from '../../../services/statisticsFormat';
import ComparisonValue from './ComparisonValue.vue';
import EnvelopeNotices from './EnvelopeNotices.vue';
import SinceBootStrip from './SinceBootStrip.vue';
import StatisticsPanelShell from './StatisticsPanelShell.vue';
import StatisticsStatusBadge from './StatisticsStatusBadge.vue';
import { doctorHrefForStatistics, openInDoctorLabel } from '../../doctor/doctorContext';

const props = defineProps<{
    data: OverviewResponseDto | null;
    requestedContext: AnalysisContext;
    loading?: boolean;
    error?: string | null;
}>();

const emit = defineEmits<{
    (e: 'retry'): void;
    (e: 'navigate', view: StatisticsView): void;
}>();

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const locale = computed(() => i18n.locale.value);
const timezone = computed(() => props.data?.context?.timezone || undefined);

const kpis = computed<KpiCardDto[]>(() => (Array.isArray(props.data?.kpis) ? props.data!.kpis! : []));
const sinceBoot = computed(() => (Array.isArray(props.data?.sinceBoot) ? props.data!.sinceBoot! : []));

function kpiLabel(kpi: KpiCardDto): string {
    if (kpi.labelKey && i18n.has(kpi.labelKey)) {
        return i18n.t(kpi.labelKey);
    }
    const key = 'ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.KPI.' + String(kpi.id || '').replace(/[^A-Za-z0-9]+/g, '_').toUpperCase();
    return i18n.has(key) ? i18n.t(key) : String(kpi.id || '');
}

function kpiValue(kpi: KpiCardDto): string {
    if (kpi.status === 'missing' || kpi.value === undefined || kpi.value === null) {
        return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE');
    }
    if (kpi.unit === 'state' || kpi.id === 'tor.state' || kpi.id === 'update.state' || kpi.id === 'system.state') {
        const key = kpiStateKey(kpi.id, kpi.value);
        if (key && i18n.has(key)) {
            return i18n.t(key);
        }
        return String(kpi.value);
    }
    return formatStatisticsNumber(kpi.value as number | string, locale.value);
}

function kpiUnit(kpi: KpiCardDto): string {
    if (kpi.unit === 'state') {
        return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.UNIT_STATE');
    }
    return i18n.t(unitKey(kpi.unit));
}

function kpiCapture(kpi: KpiCardDto): string {
    const capture = kpi.captureStart || props.data?.context?.captureStart;
    return formatStatisticsTimestamp(capture, timezone.value, locale.value);
}

function linkView(link: StatisticsLinkHintDto | undefined): StatisticsView | undefined {
    if (!link) {
        return undefined;
    }
    if (isStatisticsView(link.view)) {
        return link.view;
    }
    const target = typeof link.target === 'string' ? link.target : '';
    if (target.startsWith('statistics:')) {
        const view = target.slice('statistics:'.length);
        if (isStatisticsView(view)) {
            return view;
        }
    }
    return undefined;
}

function linkLabel(link: StatisticsLinkHintDto | undefined, view: StatisticsView | undefined): string {
    if (link?.labelKey && i18n.has(link.labelKey)) {
        return i18n.t(link.labelKey);
    }
    const key = 'ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.LINK.' + String(view || '').replace(/[^A-Za-z0-9]+/g, '_').toUpperCase();
    return i18n.has(key) ? i18n.t(key) : i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.LINK.OPEN');
}

function kpiDoctorTool(kpi: KpiCardDto): string {
    const id = String(kpi.id || '');
    if (id.startsWith('dns.')) {
        return 'DNS_QUERY';
    }
    if (id.startsWith('https.')) {
        return 'SSL_ERROR_RECORDING';
    }
    if (id.startsWith('filter.')) {
        return 'PF_DOMAIN_RECORDING';
    }
    if (id.startsWith('tor.')) {
        return 'TOR_PROBE';
    }
    if (id.startsWith('system.') || id.startsWith('update.')) {
        return 'SYSTEM_INFO';
    }
    return '';
}

function kpiDoctorHref(kpi: KpiCardDto): string {
    const tool = kpiDoctorTool(kpi);
    return tool ? doctorHrefForStatistics(tool, props.requestedContext) : '';
}

function deviceAnalysisHref(): string {
    return doctorHrefForStatistics('DEVICE_ANALYSIS', {
        ...props.requestedContext,
        range: { ...props.requestedContext.range }
    });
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
                    :href="deviceAnalysisHref()"
                    data-open-doctor="DEVICE_ANALYSIS"
                    data-panel-doctor="DEVICE_ANALYSIS"
                >
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.DEVICE_ANALYSIS_ACTION') }}
                </a>
            </div>
            <div v-if="kpis.length === 0" class="settings-statistics-state settings-empty">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.EMPTY') }}
            </div>
            <div v-else class="settings-statistics-kpi-grid">
                <article
                    v-for="kpi in kpis"
                    :key="kpi.id"
                    class="settings-statistics-kpi"
                    :data-kpi-id="kpi.id"
                >
                    <header class="settings-statistics-kpi-header">
                        <h4>{{ kpiLabel(kpi) }}</h4>
                        <StatisticsStatusBadge :status="kpi.status" :reason="kpi.reason" />
                    </header>
                    <div class="settings-statistics-kpi-value">{{ kpiValue(kpi) }}</div>
                    <div class="settings-statistics-kpi-meta">
                        <span>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.UNIT') }}: {{ kpiUnit(kpi) }}</span>
                        <span v-if="kpi.scope === 'window'">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.SCOPE_WINDOW') }}</span>
                        <span v-if="kpi.snapshotOnly" class="settings-statistics-snapshot-marker">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.SNAPSHOT_ONLY') }}
                        </span>
                    </div>
                    <div v-if="kpi.captureStart || props.data.context?.captureStart" class="settings-statistics-kpi-capture">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.CAPTURE_START_VALUE', { time: kpiCapture(kpi) }) }}
                    </div>
                    <div class="settings-statistics-kpi-comparison">
                        <ComparisonValue :comparison="kpi.comparison" :label="i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMPARISON.LABEL')" />
                    </div>
                    <div class="settings-statistics-kpi-actions">
                        <button
                            v-if="linkView(kpi.link)"
                            type="button"
                            class="settings-orange-link settings-statistics-kpi-link"
                            @click="emit('navigate', linkView(kpi.link)!)"
                        >
                            {{ linkLabel(kpi.link, linkView(kpi.link)) }}
                        </button>
                        <a
                            v-if="kpiDoctorTool(kpi)"
                            class="settings-orange-link settings-statistics-kpi-doctor"
                            :href="kpiDoctorHref(kpi)"
                            :data-open-doctor="kpiDoctorTool(kpi)"
                            :data-kpi-doctor="kpi.id"
                        >
                            {{ openInDoctorLabel(i18n) }}
                        </a>
                    </div>
                </article>
            </div>
            <SinceBootStrip :items="sinceBoot" :timezone="timezone" />
        </template>
        <template #empty>
            <p class="settings-statistics-state settings-empty">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NO_DATA') }}
            </p>
        </template>
    </StatisticsPanelShell>
</template>
