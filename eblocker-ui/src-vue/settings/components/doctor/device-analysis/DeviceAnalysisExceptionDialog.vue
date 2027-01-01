<script setup lang="ts">
import { computed, inject, ref, watch } from 'vue';
import { settingsContextKey } from '../../../context';
import {
    DEVICE_ANALYSIS_EXCEPTION_DEFAULT_DURATION_SECONDS,
    DEVICE_ANALYSIS_EXCEPTION_DURATION_OPTIONS,
    DEVICE_ANALYSIS_EXCEPTION_MAX_DURATION_SECONDS,
    formatDiagnosticTime
} from '../../../services/diagnosticTools';
import { exceptionLayerLabelKey } from './deviceAnalysisFormat';
import { useDoctorDialogFocus } from './useDoctorDialogFocus';

const props = defineProps<{
    open: boolean;
    target: string;
    deviceName: string;
    runEndsAt?: string | null;
    nowMs: number;
    defaultDurationSeconds?: number | null;
    maxDurationSeconds?: number | null;
    exceptionLayers?: string[] | null;
    exceptionDeferredLayers?: string[] | null;
    submitting?: boolean;
    errorKey?: string | null;
}>();

const emit = defineEmits<{
    (e: 'confirm', durationSeconds: number): void;
    (e: 'cancel'): void;
}>();

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const locale = computed(() => (i18n.locale.value === 'de' ? 'de' : 'en'));
const dialogRef = ref<HTMLElement | null>(null);
const confirmRef = ref<HTMLButtonElement | null>(null);

const { onKeydown } = useDoctorDialogFocus({
    open: () => props.open,
    dialogRef,
    initialFocusRef: confirmRef,
    onEscape: () => emit('cancel')
});

const durationOptions = computed<number[]>(() => DEVICE_ANALYSIS_EXCEPTION_DURATION_OPTIONS.slice());

const coveredLayers = computed<string[]>(() => {
    const list = Array.isArray(props.exceptionLayers) ? props.exceptionLayers : [];
    return list
        .map((layer) => (typeof layer === 'string' ? layer.trim() : ''))
        .filter((layer) => layer.length > 0);
});
const deferredLayers = computed<string[]>(() => {
    const list = Array.isArray(props.exceptionDeferredLayers) ? props.exceptionDeferredLayers : [];
    return list
        .map((layer) => (typeof layer === 'string' ? layer.trim() : ''))
        .filter((layer) => layer.length > 0);
});

function layerLabel(layer: string): string {
    const key = exceptionLayerLabelKey(layer);
    if (key && i18n.has(key)) {
        return i18n.t(key);
    }
    return i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.LAYER_UNKNOWN', { layer });
}

const deferredLayersText = computed(() => deferredLayers.value.map((layer) => layerLabel(layer)).join(', '));

function preferredDuration(): number {
    const candidate = props.defaultDurationSeconds || DEVICE_ANALYSIS_EXCEPTION_DEFAULT_DURATION_SECONDS;
    if (durationOptions.value.includes(candidate)) {
        return candidate;
    }
    return DEVICE_ANALYSIS_EXCEPTION_DEFAULT_DURATION_SECONDS;
}

const selectedDuration = ref<number>(preferredDuration());
watch(() => props.open, (open) => {
    if (open) {
        selectedDuration.value = preferredDuration();
    }
});

const maxDuration = computed(() => {
    const max = props.maxDurationSeconds && props.maxDurationSeconds > 0
        ? props.maxDurationSeconds
        : DEVICE_ANALYSIS_EXCEPTION_MAX_DURATION_SECONDS;
    return Math.min(max, DEVICE_ANALYSIS_EXCEPTION_MAX_DURATION_SECONDS);
});

const runEndsAtMs = computed<number | null>(() => {
    if (!props.runEndsAt) {
        return null;
    }
    const parsed = Date.parse(props.runEndsAt);
    return Number.isNaN(parsed) ? null : parsed;
});

const requestedEndsAtMs = computed(() => props.nowMs + selectedDuration.value * 1000);
const clampedToRunEnd = computed(() => runEndsAtMs.value !== null
    && requestedEndsAtMs.value > runEndsAtMs.value);
const effectiveEndsAtIso = computed(() => {
    const requested = requestedEndsAtMs.value;
    const effective = clampedToRunEnd.value ? runEndsAtMs.value! : requested;
    return new Date(effective).toISOString();
});
const effectiveEndTime = computed(() => formatDiagnosticTime(effectiveEndsAtIso.value, locale.value));
const effectiveSeconds = computed(() => {
    const effective = clampedToRunEnd.value ? runEndsAtMs.value! : requestedEndsAtMs.value;
    return Math.max(0, Math.round((effective - props.nowMs) / 1000));
});
const effectiveMinutes = computed(() => Math.max(1, Math.round(effectiveSeconds.value / 60)));
const canConfirm = computed(() => props.submitting !== true && effectiveSeconds.value > 0);

function confirm(): void {
    if (!canConfirm.value) {
        return;
    }
    emit('confirm', selectedDuration.value);
}
</script>

<template>
    <div
        v-if="props.open"
        class="doctor-dialog-backdrop"
        @click.self="emit('cancel')"
    >
        <div
            ref="dialogRef"
            class="doctor-dialog device-analysis-exception-dialog"
            role="dialog"
            aria-modal="true"
            aria-labelledby="device-analysis-exception-dialog-title"
            aria-describedby="device-analysis-exception-dialog-description"
            tabindex="-1"
            data-exception-dialog
            @keydown="onKeydown"
        >
            <h4 id="device-analysis-exception-dialog-title">
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.DIALOG_TITLE') }}
            </h4>
            <p id="device-analysis-exception-dialog-description" data-exception-dialog-description>
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.DIALOG_TEXT', {
                    target: props.target,
                    device: props.deviceName
                }) }}
            </p>
            <dl class="doctor-dialog-details">
                <div class="doctor-dialog-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.DIALOG_TARGET') }}</dt>
                    <dd data-exception-dialog-target>{{ props.target }}</dd>
                </div>
                <div class="doctor-dialog-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.DIALOG_DEVICE') }}</dt>
                    <dd data-exception-dialog-device>{{ props.deviceName }}</dd>
                </div>
                <div class="doctor-dialog-row">
                    <dt>
                        <label for="device-analysis-exception-duration">
                            {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.DIALOG_DURATION_LABEL') }}
                        </label>
                    </dt>
                    <dd>
                        <select
                            id="device-analysis-exception-duration"
                            v-model.number="selectedDuration"
                            class="settings-select"
                            data-exception-duration
                            :disabled="props.submitting === true"
                        >
                            <option v-for="seconds in durationOptions" :key="seconds" :value="seconds">
                                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.DIALOG_DURATION_MINUTES', {
                                    minutes: Math.round(seconds / 60)
                                }) }}
                            </option>
                        </select>
                    </dd>
                </div>
                <div class="doctor-dialog-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.DIALOG_EFFECTIVE_END_LABEL') }}</dt>
                    <dd data-exception-effective-end>
                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.DIALOG_EFFECTIVE_END', {
                            time: effectiveEndTime,
                            minutes: effectiveMinutes
                        }) }}
                    </dd>
                </div>
            </dl>
            <div class="device-analysis-exception-coverage" role="note" data-exception-coverage>
                <p v-if="coveredLayers.length > 0" data-exception-layers>
                    <strong>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.DIALOG_LAYERS_LABEL') }}:</strong>
                    <span
                        v-for="layer in coveredLayers"
                        :key="layer.toLowerCase()"
                        class="doctor-badge doctor-badge-neutral"
                        :data-exception-layer="layer.toLowerCase()"
                    >
                        {{ layerLabel(layer) }}
                    </span>
                </p>
                <p data-exception-caveat-exact>
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.DIALOG_CAVEAT_EXACT') }}
                </p>
                <p data-exception-caveat-lag>
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.DIALOG_CAVEAT_LAG') }}
                </p>
                <p data-exception-caveat-protected>
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.DIALOG_CAVEAT_PROTECTED') }}
                </p>
                <p
                    v-if="deferredLayers.length > 0"
                    class="settings-warning-banner"
                    data-exception-deferred
                >
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.DIALOG_DEFERRED_LAYERS', {
                        layers: deferredLayersText
                    }) }}
                </p>
            </div>
            <p v-if="clampedToRunEnd" class="settings-info-text" role="note" data-exception-cap-clamped>
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.DIALOG_CLAMPED', {
                    time: effectiveEndTime
                }) }}
            </p>
            <p class="settings-info-text" role="note" data-exception-cap-note>
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.DIALOG_MAX_CAP', {
                    minutes: Math.round(maxDuration / 60)
                }) }}
            </p>
            <div class="doctor-dialog-privacy" role="note">
                <p data-exception-no-persist>
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.DIALOG_NO_PERSIST') }}
                </p>
                <p data-exception-privacy>
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.DIALOG_PRIVACY') }}
                </p>
            </div>
            <p
                v-if="props.errorKey"
                class="settings-field-error"
                role="alert"
                data-exception-dialog-error
            >
                {{ i18n.t(props.errorKey) }}
            </p>
            <div class="doctor-dialog-actions">
                <button
                    type="button"
                    class="eb-button eb-button-secondary"
                    data-exception-cancel
                    @click="emit('cancel')"
                >
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.DIALOG_CANCEL') }}
                </button>
                <button
                    ref="confirmRef"
                    type="button"
                    class="eb-button eb-button-primary"
                    data-exception-confirm
                    :disabled="!canConfirm"
                    @click="confirm"
                >
                    {{ props.submitting === true
                        ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.DIALOG_SUBMITTING')
                        : i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.DIALOG_CONFIRM') }}
                </button>
            </div>
        </div>
    </div>
</template>
