<script setup lang="ts">
import { computed, inject, nextTick, ref, watch } from 'vue';
import { settingsContextKey } from '../../context';
import {
    ANALYSIS_CONTEXT_UNAVAILABLE_KEY,
    ANALYSIS_PRESETS,
    ANALYSIS_UNITS,
    type AnalysisContext,
    type AnalysisContextPatch,
    type AnalysisCompare,
    type AnalysisPreset,
    type AnalysisUnit
} from '../../services/analysisContext';
import type { AnalysisContextEchoDto, StatisticsView } from '../../services/statistics';
import {
    formatBucketSeconds,
    formatStatisticsTimestamp,
    rangeWasClamped
} from '../../services/statisticsFormat';

export interface AnalysisToolbarDevice {
    id: string;
    name: string;
    ips?: string[];
}

const props = defineProps<{
    context: AnalysisContext;
    unsupported?: Record<string, string>;
    echo?: AnalysisContextEchoDto | null;
    devices?: AnalysisToolbarDevice[];
    view: StatisticsView;
    deviceSupported?: boolean;
    refreshing?: boolean;
}>();

const emit = defineEmits<{
    (e: 'update', patch: AnalysisContextPatch): void;
    (e: 'reset'): void;
    (e: 'refresh'): void;
}>();

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const locale = computed(() => i18n.locale.value);

const sheetOpen = ref(false);
const filterToggle = ref<HTMLButtonElement | null>(null);
const sheetControls = ref<HTMLElement | null>(null);
const rangeMode = ref<'preset' | 'custom'>(props.context.range?.from && props.context.range?.to ? 'custom' : 'preset');
const customFrom = ref(props.context.range?.from || '');
const customTo = ref(props.context.range?.to || '');
const customError = ref('');

watch(
    () => [props.context.range?.preset, props.context.range?.from, props.context.range?.to],
    () => {
        const range = props.context.range || {};
        if (range.from && range.to) {
            rangeMode.value = 'custom';
            customFrom.value = range.from;
            customTo.value = range.to;
        } else {
            rangeMode.value = 'preset';
            customFrom.value = '';
            customTo.value = '';
        }
        customError.value = '';
    }
);

const presetLabels: Record<AnalysisPreset, string> = {
    '15m': 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.PRESET_15M',
    '1h': 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.PRESET_1H',
    '6h': 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.PRESET_6H',
    '24h': 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.PRESET_24H',
    '7d': 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.PRESET_7D'
};

const COMPARE_OPTIONS: AnalysisCompare[] = ['previous', 'sameTimeYesterday', 'sameTimeLastWeek', 'none'];

const compareLabels: Record<AnalysisCompare, string> = {
    previous: 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.COMPARE_PREVIOUS',
    sameTimeYesterday: 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.COMPARE_SAME_TIME_YESTERDAY',
    sameTimeLastWeek: 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.COMPARE_SAME_TIME_LAST_WEEK',
    none: 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.COMPARE_NONE'
};

const unitLabels: Record<AnalysisUnit, string> = {
    auto: 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.UNIT_AUTO',
    minute: 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.UNIT_MINUTE',
    hour: 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.UNIT_HOUR',
    day: 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.UNIT_DAY'
};

const rangeSelectValue = computed(() => rangeMode.value === 'custom' ? '__custom' : (props.context.range?.preset || '1h'));
const deviceSupported = computed(() => props.deviceSupported !== false);
const deviceValue = computed(() => props.context.deviceId || 'all');
const deviceOptions = computed<AnalysisToolbarDevice[]>(() => {
    const list = Array.isArray(props.devices) ? props.devices.slice() : [];
    const selected = props.context.deviceId;
    if (selected && !list.some((device) => device.id === selected)) {
        list.push({ id: selected, name: selected });
    }
    return list;
});

const unsupportedEntries = computed(() => {
    const unsupported = props.unsupported || {};
    return Object.keys(unsupported).map((field) => ({
        field,
        value: unsupported[field],
        label: fieldLabel(field)
    }));
});
const unsupportedFields = computed(() => new Set(unsupportedEntries.value.map((entry) => entry.field)));
const hasUnsupported = (field: string): boolean => unsupportedFields.value.has(field);

const echoTimezone = computed(() => props.echo?.timezone || undefined);
const captureText = computed(() => formatStatisticsTimestamp(props.echo?.captureStart, echoTimezone.value, locale.value, true));
const windowFrom = computed(() => formatStatisticsTimestamp(props.echo?.from, echoTimezone.value, locale.value));
const windowTo = computed(() => formatStatisticsTimestamp(props.echo?.to, echoTimezone.value, locale.value));
const bucketText = computed(() => formatBucketSeconds(props.echo?.bucketSeconds, i18n));
const clamped = computed(() => rangeWasClamped(props.context, props.echo));
const compareWindowText = computed(() => {
    if (props.context.compare === 'none') {
        return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.COMPARISON_NONE_SELECTED');
    }
    const from = formatStatisticsTimestamp(props.echo?.compareFrom, echoTimezone.value, locale.value);
    const to = formatStatisticsTimestamp(props.echo?.compareTo, echoTimezone.value, locale.value);
    if (from && to) {
        return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.COMPARISON_WINDOW', { from, to });
    }
    return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.COMPARISON_UNAVAILABLE');
});
const unsupportedLabel = computed(() => i18n.has(ANALYSIS_CONTEXT_UNAVAILABLE_KEY)
    ? i18n.t(ANALYSIS_CONTEXT_UNAVAILABLE_KEY)
    : i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE'));

function fieldLabel(field: string): string {
    switch (field) {
        case 'preset':
        case 'from':
        case 'to':
            return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.RANGE');
        case 'compare':
            return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.COMPARE');
        case 'unit':
            return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.UNIT');
        case 'deviceId':
            return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.DEVICE');
        case 'markerAt':
        case 'markerLabel':
            return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.MARKER');
        default:
            return field;
    }
}

function defaultCustomValues(): { from: string; to: string } {
    if (props.echo?.from && props.echo?.to) {
        return { from: props.echo.from, to: props.echo.to };
    }
    const to = new Date();
    const from = new Date(to.getTime() - 60 * 60 * 1000);
    return { from: from.toISOString(), to: to.toISOString() };
}

function onRangeSelect(event: Event): void {
    const value = (event.target as HTMLSelectElement).value;
    if (value === '__custom') {
        rangeMode.value = 'custom';
        customError.value = '';
        if (!customFrom.value || !customTo.value) {
            const defaults = defaultCustomValues();
            customFrom.value = defaults.from;
            customTo.value = defaults.to;
        }
        return;
    }
    rangeMode.value = 'preset';
    customError.value = '';
    emit('update', { range: { preset: value as AnalysisPreset } });
}

function isValidIsoWithTimezone(value: string): boolean {
    if (!/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2}(?:\.\d{1,9})?)?(?:Z|[+-]\d{2}:\d{2})$/.test(value)) {
        return false;
    }
    return !Number.isNaN(Date.parse(value));
}

function applyCustomRange(): void {
    const from = customFrom.value.trim();
    const to = customTo.value.trim();
    if (!isValidIsoWithTimezone(from) || !isValidIsoWithTimezone(to) || Date.parse(from) >= Date.parse(to)) {
        customError.value = 'ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.INVALID_RANGE';
        return;
    }
    customError.value = '';
    rangeMode.value = 'custom';
    emit('update', { range: { from, to } });
}

function onCompareChange(event: Event): void {
    emit('update', { compare: (event.target as HTMLSelectElement).value as AnalysisCompare });
}

function onUnitChange(event: Event): void {
    emit('update', { unit: (event.target as HTMLSelectElement).value as AnalysisUnit });
}

function onDeviceChange(event: Event): void {
    const value = (event.target as HTMLSelectElement).value;
    emit('update', { deviceId: value === 'all' ? undefined : value });
}

function deviceLabel(device: AnalysisToolbarDevice): string {
    const ips = Array.isArray(device.ips) && device.ips.length > 0 ? ' (' + device.ips.join(', ') + ')' : '';
    return (device.name || device.id) + ips;
}

function focusableInSheet(): HTMLElement[] {
    const container = sheetControls.value;
    if (!container) {
        return [];
    }
    return Array.from(container.querySelectorAll<HTMLElement>(
        'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])'
    ));
}

function openSheet(): void {
    if (sheetOpen.value) {
        return;
    }
    sheetOpen.value = true;
    void nextTick(() => {
        const focusable = focusableInSheet();
        const target = focusable[0] || sheetControls.value;
        target?.focus();
    });
}

function closeSheet(): void {
    if (!sheetOpen.value) {
        return;
    }
    sheetOpen.value = false;
    void nextTick(() => {
        filterToggle.value?.focus();
    });
}

function toggleSheet(): void {
    if (sheetOpen.value) {
        closeSheet();
    } else {
        openSheet();
    }
}

function onSheetKeydown(event: KeyboardEvent): void {
    if (!sheetOpen.value || event.key !== 'Tab') {
        return;
    }
    const focusable = focusableInSheet();
    if (focusable.length === 0) {
        event.preventDefault();
        sheetControls.value?.focus();
        return;
    }
    const first = focusable[0];
    const last = focusable[focusable.length - 1];
    const active = document.activeElement as HTMLElement | null;
    if (event.shiftKey) {
        if (active === first || !sheetControls.value?.contains(active)) {
            event.preventDefault();
            last.focus();
        }
    } else if (active === last) {
        event.preventDefault();
        first.focus();
    }
}
</script>

<template>
    <div class="analysis-toolbar" @keydown.esc="closeSheet">
        <div class="analysis-toolbar-echo">
            <span class="analysis-toolbar-capture" data-testid="toolbar-capture">
                {{ captureText
                    ? i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.CAPTURE_START_VALUE', { time: captureText })
                    : i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.CAPTURE_PENDING') }}
            </span>
            <span v-if="props.echo?.timezone" class="analysis-toolbar-timezone">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.TIMEZONE', { timezone: props.echo.timezone }) }}
            </span>
            <span v-if="windowFrom && windowTo" class="analysis-toolbar-window">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.EFFECTIVE_WINDOW', { from: windowFrom, to: windowTo }) }}
            </span>
            <span class="analysis-toolbar-compare-window" data-testid="toolbar-compare-window">{{ compareWindowText }}</span>
            <span v-if="props.echo?.bucketSeconds" class="analysis-toolbar-bucket">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.BUCKET', { bucket: bucketText }) }}
                · {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.PER_BUCKET', { bucket: bucketText }) }}
            </span>
            <span class="analysis-toolbar-actions">
                <button
                    type="button"
                    class="eb-button eb-button-secondary analysis-toolbar-refresh"
                    :disabled="props.refreshing === true"
                    @click="emit('refresh')"
                >
                    {{ props.refreshing
                        ? i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.REFRESHING')
                        : i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.REFRESH') }}
                </button>
                <button
                    ref="filterToggle"
                    type="button"
                    class="eb-button eb-button-secondary analysis-toolbar-filter-toggle"
                    aria-controls="analysis-toolbar-controls"
                    :aria-expanded="sheetOpen ? 'true' : 'false'"
                    @click="toggleSheet"
                >
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.FILTER_BUTTON') }}
                </button>
            </span>
        </div>

        <p v-if="clamped" class="analysis-toolbar-clamped" role="note">
            {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.CLAMPED', { from: windowFrom, to: windowTo }) }}
        </p>
        <p v-if="unsupportedEntries.length > 0" class="analysis-toolbar-unsupported-notice" role="note">
            {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.UNSUPPORTED_FIELDS_BANNER') }}
            <span v-for="entry in unsupportedEntries" :key="entry.field" class="analysis-toolbar-unsupported-item" :data-unsupported-field="entry.field">
                {{ entry.label }}: {{ unsupportedLabel }}
            </span>
        </p>

        <div v-if="sheetOpen" class="analysis-toolbar-sheet-backdrop" aria-hidden="true" @click="closeSheet"></div>
        <div
            id="analysis-toolbar-controls"
            ref="sheetControls"
            class="analysis-toolbar-controls"
            :class="{ 'is-sheet-open': sheetOpen }"
            role="group"
            tabindex="-1"
            :aria-label="i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.ARIA_LABEL')"
            @keydown="onSheetKeydown"
        >
            <div class="analysis-toolbar-sheet-header">
                <strong>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.FILTER_BUTTON') }}</strong>
                <button type="button" class="eb-button eb-button-secondary" @click="closeSheet">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.CLOSE') }}
                </button>
            </div>

            <div class="analysis-toolbar-field">
                <label for="analysis-toolbar-range">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.RANGE') }}</label>
                <select
                    id="analysis-toolbar-range"
                    name="range"
                    class="settings-select analysis-toolbar-select"
                    :value="rangeSelectValue"
                    :aria-invalid="hasUnsupported('preset') || hasUnsupported('from') || hasUnsupported('to') ? 'true' : undefined"
                    @change="onRangeSelect"
                >
                    <option v-for="preset in ANALYSIS_PRESETS" :key="preset" :value="preset">
                        {{ i18n.t(presetLabels[preset]) }}
                    </option>
                    <option value="__custom">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.PRESET_CUSTOM') }}</option>
                </select>
                <span v-if="hasUnsupported('preset') || hasUnsupported('from') || hasUnsupported('to')" class="analysis-toolbar-field-unsupported">
                    {{ unsupportedLabel }}
                </span>
                <template v-if="rangeMode === 'custom'">
                    <div class="analysis-toolbar-custom">
                        <label for="analysis-toolbar-from">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.FROM') }}</label>
                        <input
                            id="analysis-toolbar-from"
                            v-model="customFrom"
                            name="from"
                            type="text"
                            class="settings-input analysis-toolbar-input"
                            :placeholder="i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.FROM_PLACEHOLDER')"
                            autocomplete="off"
                            spellcheck="false"
                            :aria-invalid="hasUnsupported('from') || !!customError ? 'true' : undefined"
                            :aria-describedby="customError ? 'analysis-toolbar-custom-error' : undefined"
                            @keydown.enter.prevent="applyCustomRange"
                        >
                        <label for="analysis-toolbar-to">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.TO') }}</label>
                        <input
                            id="analysis-toolbar-to"
                            v-model="customTo"
                            name="to"
                            type="text"
                            class="settings-input analysis-toolbar-input"
                            :placeholder="i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.TO_PLACEHOLDER')"
                            autocomplete="off"
                            spellcheck="false"
                            :aria-invalid="hasUnsupported('to') || !!customError ? 'true' : undefined"
                            :aria-describedby="customError ? 'analysis-toolbar-custom-error' : undefined"
                            @keydown.enter.prevent="applyCustomRange"
                        >
                        <p v-if="customError" id="analysis-toolbar-custom-error" class="analysis-toolbar-error" role="alert">{{ i18n.t(customError) }}</p>
                        <button type="button" class="eb-button eb-button-secondary analysis-toolbar-apply" @click="applyCustomRange">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.APPLY') }}
                        </button>
                    </div>
                </template>
            </div>

            <div class="analysis-toolbar-field">
                <label for="analysis-toolbar-compare">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.COMPARE') }}</label>
                <select
                    id="analysis-toolbar-compare"
                    name="compare"
                    class="settings-select analysis-toolbar-select"
                    :value="props.context.compare"
                    :aria-invalid="hasUnsupported('compare') ? 'true' : undefined"
                    @change="onCompareChange"
                >
                    <option v-for="mode in COMPARE_OPTIONS" :key="mode" :value="mode">
                        {{ i18n.t(compareLabels[mode]) }}
                    </option>
                </select>
                <span v-if="hasUnsupported('compare')" class="analysis-toolbar-field-unsupported">{{ unsupportedLabel }}</span>
            </div>

            <div class="analysis-toolbar-field">
                <label for="analysis-toolbar-unit">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.UNIT') }}</label>
                <select
                    id="analysis-toolbar-unit"
                    name="unit"
                    class="settings-select analysis-toolbar-select"
                    :value="props.context.unit"
                    :aria-invalid="hasUnsupported('unit') ? 'true' : undefined"
                    @change="onUnitChange"
                >
                    <option v-for="unit in ANALYSIS_UNITS" :key="unit" :value="unit">
                        {{ i18n.t(unitLabels[unit]) }}
                    </option>
                </select>
                <span v-if="hasUnsupported('unit')" class="analysis-toolbar-field-unsupported">{{ unsupportedLabel }}</span>
            </div>

            <div class="analysis-toolbar-field">
                <label for="analysis-toolbar-device">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.DEVICE') }}</label>
                <select
                    id="analysis-toolbar-device"
                    name="deviceId"
                    class="settings-select analysis-toolbar-select"
                    :value="deviceValue"
                    :disabled="!deviceSupported"
                    :title="!deviceSupported ? i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.DEVICE_UNSUPPORTED_TOOLTIP') : undefined"
                    :aria-describedby="!deviceSupported ? 'analysis-toolbar-device-hint' : undefined"
                    :aria-invalid="hasUnsupported('deviceId') ? 'true' : undefined"
                    @change="onDeviceChange"
                >
                    <option value="all">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.DEVICE_ALL') }}</option>
                    <option v-for="device in deviceOptions" :key="device.id" :value="device.id">
                        {{ deviceLabel(device) }}
                    </option>
                </select>
                <span v-if="!deviceSupported" id="analysis-toolbar-device-hint" class="analysis-toolbar-hint">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.DEVICE_UNSUPPORTED_HINT') }}
                </span>
                <span v-if="hasUnsupported('deviceId')" class="analysis-toolbar-field-unsupported">{{ unsupportedLabel }}</span>
            </div>

            <div class="analysis-toolbar-field analysis-toolbar-field-actions">
                <button type="button" class="eb-button eb-button-secondary analysis-toolbar-reset" @click="emit('reset')">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.RESET') }}
                </button>
            </div>
        </div>
    </div>
</template>
