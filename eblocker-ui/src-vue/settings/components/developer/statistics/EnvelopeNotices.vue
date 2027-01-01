<script setup lang="ts">
import { computed, inject } from 'vue';
import { settingsContextKey } from '../../../context';
import type { AnalysisContext } from '../../../services/analysisContext';
import type {
    AnalysisContextEchoDto,
    DeviceFilterDto,
    StatisticsSourceDto
} from '../../../services/statistics';
import {
    formatStatisticsTimestamp,
    rangeStartsBeforeCapture,
    rangeWasClamped
} from '../../../services/statisticsFormat';
import StatisticsStatusBadge from './StatisticsStatusBadge.vue';

const props = defineProps<{
    echo?: AnalysisContextEchoDto | null;
    sources?: StatisticsSourceDto[];
    deviceFilter?: DeviceFilterDto | null;
    requestedContext?: AnalysisContext | null;
}>();

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const locale = computed(() => i18n.locale.value);
const timezone = computed(() => props.echo?.timezone || undefined);

const captureStart = computed(() => formatStatisticsTimestamp(props.echo?.captureStart, timezone.value, locale.value, true));
const windowText = computed(() => {
    const from = formatStatisticsTimestamp(props.echo?.from, timezone.value, locale.value);
    const to = formatStatisticsTimestamp(props.echo?.to, timezone.value, locale.value);
    if (!from || !to) {
        return '';
    }
    return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.WINDOW_RANGE', { from, to });
});
const clamped = computed(() => !!props.requestedContext && rangeWasClamped(props.requestedContext, props.echo));
const beforeCapture = computed(() => !!props.requestedContext && rangeStartsBeforeCapture(props.requestedContext, props.echo));
const compareWindowText = computed(() => {
    if (props.requestedContext?.compare === 'none') {
        return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.COMPARISON_NONE_SELECTED');
    }
    const from = formatStatisticsTimestamp(props.echo?.compareFrom, timezone.value, locale.value);
    const to = formatStatisticsTimestamp(props.echo?.compareTo, timezone.value, locale.value);
    if (from && to) {
        return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.COMPARISON_WINDOW', { from, to });
    }
    return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.COMPARISON_UNAVAILABLE');
});

const sourceList = computed<StatisticsSourceDto[]>(() => {
    if (Array.isArray(props.sources) && props.sources.length > 0) {
        return props.sources;
    }
    if (Array.isArray(props.echo?.sources) && props.echo!.sources!.length > 0) {
        return props.echo!.sources!;
    }
    return [];
});

const showUnsupportedDeviceFilter = computed(() => {
    const filter = props.deviceFilter;
    if (!filter) {
        return false;
    }
    return filter.supported === false || filter.applied === false || filter.reason === 'unsupported_device_filter';
});
const showPartialDeviceFilter = computed(() => {
    const filter = props.deviceFilter;
    if (!filter) {
        return false;
    }
    return filter.partial === true || filter.precision === 'partial' || filter.reason === 'device_filter_partial';
});
const unfilteredFields = computed<string[]>(() => {
    const fields = props.deviceFilter?.unfilteredFields;
    return Array.isArray(fields) ? fields.filter((field) => typeof field === 'string' && field.length > 0) : [];
});

function sourceLabel(source: StatisticsSourceDto): string {
    const key = 'ADMINCONSOLE.DEVELOPER.STATISTICS.SOURCES.' + String(source.id || '').replace(/[^A-Za-z0-9]+/g, '_').toUpperCase();
    return i18n.has(key) ? i18n.t(key) : String(source.id || '');
}
</script>

<template>
    <div class="settings-statistics-envelope">
        <div class="settings-statistics-envelope-meta">
            <span class="settings-statistics-capture" data-statistics-capture>
                {{ captureStart
                    ? i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.CAPTURE_START_VALUE', { time: captureStart })
                    : i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.CAPTURE_UNKNOWN') }}
            </span>
            <span v-if="windowText" class="settings-statistics-window">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.WINDOW', { range: windowText }) }}
            </span>
            <span class="settings-statistics-compare-window" data-statistics-compare-window>{{ compareWindowText }}</span>
            <span v-if="props.echo?.timezone" class="settings-statistics-timezone">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.TIMEZONE', { timezone: props.echo.timezone }) }}
            </span>
        </div>
        <p v-if="clamped" class="settings-statistics-note settings-statistics-clamped" role="note">
            {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.CLAMPED', { from: formatStatisticsTimestamp(props.echo?.from, timezone, locale), to: formatStatisticsTimestamp(props.echo?.to, timezone, locale) }) }}
        </p>
        <p v-if="beforeCapture" class="settings-statistics-note settings-statistics-before-capture" role="note">
            {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.BEFORE_CAPTURE', { time: captureStart }) }}
        </p>
        <p v-if="showUnsupportedDeviceFilter" class="settings-statistics-note settings-statistics-filter-unsupported" role="note">
            {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.DEVICE_FILTER_UNSUPPORTED') }}
        </p>
        <p v-if="showPartialDeviceFilter" class="settings-statistics-note settings-statistics-filter-partial" role="note">
            {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.DEVICE_FILTER_PARTIAL') }}
        </p>
        <p v-if="unfilteredFields.length > 0" class="settings-statistics-note settings-statistics-unfiltered" role="note">
            {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.UNFILTERED_FIELDS', { fields: unfilteredFields.join(', ') }) }}
        </p>
        <div v-if="sourceList.length > 0" class="settings-statistics-sources" :aria-label="i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.SOURCE_STATUS')">
            <span class="settings-statistics-sources-title">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.SOURCE_STATUS') }}:</span>
            <ul class="settings-statistics-sources-list">
                <li v-for="source in sourceList" :key="source.id" :data-source-id="source.id" class="settings-statistics-source">
                    <span class="settings-statistics-source-id">{{ sourceLabel(source) }}</span>
                    <StatisticsStatusBadge :status="source.status" :reason="source.reason" subtle />
                </li>
            </ul>
        </div>
    </div>
</template>
