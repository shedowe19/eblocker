<script setup lang="ts">
import { computed, inject, reactive, ref } from 'vue';
import { settingsContextKey } from '../../context';
import type { AnalysisContext } from '../../services/analysisContext';
import { isSafeReturnTo, relativeCurrentRoute, sanitizeDoctorOriginUrl } from '../../services/analysisContext';
import {
    DiagnosticToolsService,
    buildDiagnosticStartParams,
    diagnosticActionError,
    diagnosticConflictReasonKey,
    diagnosticPlaceholderReasonKey,
    diagnosticRunStateKey,
    diagnosticToolNameKey,
    formatDiagnosticDateTime,
    isPlaceholderDescriptor,
    type DiagnosticRun,
    type DiagnosticToolDescriptor,
    type DiagnosticUserActionError
} from '../../services/diagnosticTools';
import DoctorStartDialog from './DoctorStartDialog.vue';
import DoctorRunCard from './DoctorRunCard.vue';
import TorProbeResult from './TorProbeResult.vue';
import { doctorDeviceLabel, doctorRangeLabel, type DoctorDevice } from './doctorContext';

const props = defineProps<{
    context: AnalysisContext;
    devices: DoctorDevice[];
    descriptor: DiagnosticToolDescriptor | null;
    developerActive: boolean;
    activeRuns: DiagnosticRun[];
    recentRuns: DiagnosticRun[];
    nowMs: number;
    returnTo?: string | null;
}>();

const emit = defineEmits<{
    (e: 'started', run: DiagnosticRun): void;
    (e: 'ended', run: DiagnosticRun): void;
    (e: 'inactive'): void;
    (e: 'conflict', error: DiagnosticUserActionError): void;
    (e: 'showRun', runId: string): void;
}>();

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const locale = computed(() => (i18n.locale.value === 'de' ? 'de' : 'en'));
const service = computed<DiagnosticToolsService>(() => {
    const injected = (ctx as unknown as { diagnosticTools?: DiagnosticToolsService }).diagnosticTools;
    return injected || new DiagnosticToolsService(ctx.api, ctx.logger);
});

const deviceId = computed(() => (typeof props.context.deviceId === 'string' ? props.context.deviceId : ''));
const deviceLabel = computed(() => doctorDeviceLabel(props.devices, deviceId.value, i18n));
const rangeText = computed(() => doctorRangeLabel(props.context, i18n));

const isPlaceholder = computed(() => isPlaceholderDescriptor(props.descriptor));
const descriptorAvailable = computed(() => !!props.descriptor && !isPlaceholder.value);
const gatingDeveloper = computed(() => props.descriptor?.gating === 'DEVELOPER_MODE');
const gatedInactive = computed(() => gatingDeveloper.value && !props.developerActive);

const toolName = computed(() => {
    if (!props.descriptor) {
        return i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.TOR_PROBE.NAME');
    }
    const key = diagnosticToolNameKey(props.descriptor);
    return i18n.has(key) ? i18n.t(key) : i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.TOR_PROBE.NAME');
});

function runDeviceId(run: DiagnosticRun): string {
    if (typeof run.deviceId === 'string' && run.deviceId.length > 0) {
        return run.deviceId;
    }
    const result = run.result as { device?: { id?: string }; deviceId?: string } | null | undefined;
    if (result && result.device && typeof result.device.id === 'string') {
        return result.device.id;
    }
    return result && typeof result.deviceId === 'string' ? result.deviceId : '';
}

function byStartDesc(a: DiagnosticRun, b: DiagnosticRun): number {
    const left = a.startedAt ? Date.parse(a.startedAt) : 0;
    const right = b.startedAt ? Date.parse(b.startedAt) : 0;
    return (Number.isNaN(right) ? 0 : right) - (Number.isNaN(left) ? 0 : left);
}

const activeProbeRuns = computed<DiagnosticRun[]>(() => props.activeRuns
    .filter((run) => run.tool === 'TOR_PROBE' && (!deviceId.value || runDeviceId(run) === deviceId.value))
    .sort(byStartDesc));

const latestCompletedRun = computed<DiagnosticRun | null>(() => {
    const list = props.recentRuns
        .filter((run) => run.tool === 'TOR_PROBE' && (!deviceId.value || runDeviceId(run) === deviceId.value))
        .sort(byStartDesc);
    return list.length > 0 ? list[0] : null;
});

const dialogOpen = ref(false);
const dialogMode = ref<'path' | 'strict-abort'>('path');
const starting = ref(false);
const actionError = ref<DiagnosticUserActionError | null>(null);
const successNotice = ref('');
const pendingActions = reactive<Record<string, 'end' | 'cancel'>>({});
const runErrors = reactive<Record<string, string>>({});

const dialogStrict = computed(() => dialogMode.value === 'strict-abort');
const dialogParamsSummary = computed(() => {
    const modeKey = dialogStrict.value
        ? 'ADMINCONSOLE.DIAGNOSTICS.TOR.FORM.MODE_STRICT_ABORT'
        : 'ADMINCONSOLE.DIAGNOSTICS.TOR.FORM.MODE_PATH';
    return i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.FORM.MODE_LABEL') + ': ' + i18n.t(modeKey);
});
const dialogRiskItems = computed<string[]>(() => [
    i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.DIALOG_STRICT_RISK_PRECONDITION'),
    i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.DIALOG_STRICT_RISK_GLOBAL'),
    i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.DIALOG_STRICT_RISK_DEVICE_BLOCK'),
    i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.DIALOG_STRICT_RISK_TIMEOUT'),
    i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.DIALOG_STRICT_RISK_RESTORE'),
    i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.DIALOG_STRICT_RISK_SETTINGS')
]);

const canStart = computed(() => descriptorAvailable.value && !gatedInactive.value && !starting.value && deviceId.value.length > 0);

function originUrl(): string | undefined {
    if (props.returnTo && isSafeReturnTo(props.returnTo)) {
        const sanitized = sanitizeDoctorOriginUrl(props.returnTo);
        if (sanitized) {
            return sanitized;
        }
    }
    const relative = relativeCurrentRoute();
    return isSafeReturnTo(relative) ? sanitizeDoctorOriginUrl(relative) : undefined;
}

function openDialog(mode: 'path' | 'strict-abort'): void {
    if (!canStart.value) {
        return;
    }
    actionError.value = null;
    successNotice.value = '';
    dialogMode.value = mode;
    dialogOpen.value = true;
}

async function confirmStart(): Promise<void> {
    if (!canStart.value) {
        return;
    }
    starting.value = true;
    const toolParams: Record<string, string | number | boolean> = dialogStrict.value
        ? { mode: 'strict-abort', confirm: true }
        : { mode: 'path' };
    const params = buildDiagnosticStartParams('TOR_PROBE', props.context, toolParams);
    const url = originUrl();
    const request = {
        tool: 'TOR_PROBE',
        deviceId: deviceId.value || undefined,
        params,
        origin: {
            view: 'doctor:tor',
            ...(url ? { url } : {})
        }
    };
    try {
        const response = await service.value.startRun(request);
        dialogOpen.value = false;
        actionError.value = null;
        successNotice.value = i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.STARTED_NOTICE');
        emit('started', response.data);
    } catch (error) {
        dialogOpen.value = false;
        const mapped = diagnosticActionError(error);
        actionError.value = mapped;
        if (mapped.status === 403 || mapped.key.endsWith('.INACTIVE')) {
            emit('inactive');
        }
        if (mapped.conflict) {
            emit('conflict', mapped);
        }
    } finally {
        starting.value = false;
    }
}

async function stopActive(run: DiagnosticRun, action: 'end' | 'cancel'): Promise<void> {
    if (pendingActions[run.id]) {
        return;
    }
    pendingActions[run.id] = action;
    delete runErrors[run.id];
    try {
        const response = action === 'end'
            ? await service.value.endRun(run.id)
            : await service.value.cancelRun(run.id);
        emit('ended', response.data);
    } catch (error) {
        const mapped = diagnosticActionError(error);
        runErrors[run.id] = mapped.key;
        if (mapped.status === 403 || mapped.key.endsWith('.INACTIVE')) {
            emit('inactive');
        }
    } finally {
        delete pendingActions[run.id];
    }
}

function conflictReasonText(): string {
    const conflict = actionError.value?.conflict;
    return i18n.t(diagnosticConflictReasonKey(conflict?.reason));
}

function errorMessage(): string {
    return actionError.value ? i18n.t(actionError.value.key) : '';
}

function showActiveRun(): void {
    const id = actionError.value?.activeRunId;
    if (id) {
        emit('showRun', id);
    }
}

function startDateText(run: DiagnosticRun): string {
    return formatDiagnosticDateTime(run.startedAt, locale.value);
}

function finishDateText(run: DiagnosticRun): string {
    return formatDiagnosticDateTime(run.finishedAt, locale.value);
}
</script>

<template>
    <section class="config-frame doctor-tor-probe-panel" aria-labelledby="doctor-tor-probe-title" data-tor-probe-panel>
        <div class="doctor-section-header">
            <h4 id="doctor-tor-probe-title">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.PROBE.TITLE') }}</h4>
            <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.PROBE.SUBTITLE') }}</p>
        </div>

        <p class="settings-info-text" role="note" data-tor-tls-quic-note>
            {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.NOTE.TLS_QUIC_BYPASS') }}
        </p>

        <div v-if="!props.descriptor" class="settings-info-text" role="status" data-tor-probe-unavailable>
            {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.PROBE.UNAVAILABLE') }}
        </div>
        <div v-else-if="isPlaceholder" class="settings-warning-banner doctor-tool-placeholder-note" role="note" data-tor-probe-placeholder>
            {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.PLACEHOLDER_NOTE') }}
            {{ i18n.t(diagnosticPlaceholderReasonKey(props.descriptor.availabilityReason)) }}
        </div>
        <template v-else>
            <div v-if="gatedInactive" class="settings-warning-banner doctor-tool-gating-banner" role="alert" data-tor-probe-gating>
                <p>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.GATING_INACTIVE_HINT') }}</p>
                <p>{{ i18n.t('ADMINCONSOLE.DEVELOPER.ERROR.INACTIVE') }}</p>
            </div>

            <div class="settings-inline-actions doctor-tor-probe-actions">
                <button
                    type="button"
                    class="eb-button eb-button-primary"
                    :disabled="!canStart"
                    data-tor-probe-start-path
                    @click="openDialog('path')"
                >
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.PROBE.START_PATH') }}
                </button>
                <button
                    type="button"
                    class="eb-button eb-button-danger-outline"
                    :disabled="!canStart"
                    data-tor-probe-start-strict
                    @click="openDialog('strict-abort')"
                >
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.PROBE.START_STRICT') }}
                </button>
                <span v-if="gatedInactive" class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.START_UNAVAILABLE_GATING') }}</span>
            </div>

            <p v-if="successNotice" class="settings-success-text" role="status" data-tor-probe-started-notice>{{ successNotice }}</p>

            <div v-if="actionError" class="settings-warning-banner doctor-tool-error" role="alert" data-tor-probe-error>
                <p class="settings-field-error">{{ errorMessage() }}</p>
                <template v-if="actionError.conflict">
                    <p data-tor-probe-conflict>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.ERRORS.CONFLICT_TITLE') }} – {{ conflictReasonText() }}</p>
                    <p v-if="actionError.activeRunId" data-tor-probe-conflict-run>
                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.ERRORS.CONFLICT_ACTIVE_RUN', { id: actionError.activeRunId }) }}
                    </p>
                    <button
                        v-if="actionError.activeRunId"
                        type="button"
                        class="eb-button eb-button-secondary"
                        data-tor-probe-conflict-open
                        @click="showActiveRun"
                    >
                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.ERRORS.CONFLICT_OPEN_RUN') }}
                    </button>
                </template>
            </div>

            <div v-if="activeProbeRuns.length > 0" class="doctor-runs-list" data-tor-probe-active>
                <DoctorRunCard
                    v-for="run in activeProbeRuns"
                    :key="run.id"
                    :run="run"
                    :now-ms="props.nowMs"
                    :devices="props.devices"
                    :pending="pendingActions[run.id] || null"
                    :action-error="runErrors[run.id] || null"
                    compact
                    @end="stopActive($event, 'end')"
                    @cancel="stopActive($event, 'cancel')"
                />
            </div>

            <div v-if="latestCompletedRun" class="tor-probe-latest" data-tor-probe-latest-run :data-tor-probe-run-id="latestCompletedRun.id">
                <div class="doctor-runs-section-header">
                    <h5>
                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.PROBE.LATEST_TITLE') }}
                        <span class="doctor-badge" :class="'doctor-run-state-' + String(latestCompletedRun.state).toLowerCase()" data-tor-probe-latest-state>
                            {{ i18n.t(diagnosticRunStateKey(latestCompletedRun.state)) }}
                        </span>
                    </h5>
                    <button
                        type="button"
                        class="settings-orange-link doctor-run-link-button"
                        data-tor-probe-open-run
                        @click="emit('showRun', latestCompletedRun.id)"
                    >
                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.PROBE.OPEN_RUN') }}
                    </button>
                </div>
                <p class="settings-info-text">
                    {{ startDateText(latestCompletedRun) }}
                    <template v-if="finishDateText(latestCompletedRun)"> – {{ finishDateText(latestCompletedRun) }}</template>
                </p>
                <TorProbeResult
                    v-if="latestCompletedRun.result"
                    :result="latestCompletedRun.result"
                    :run-state="latestCompletedRun.state"
                    :result-links="latestCompletedRun.resultLinks"
                />
                <p v-else class="settings-info-text" data-tor-probe-no-result>
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.PROBE.RESULT_NOT_AVAILABLE') }}
                </p>
            </div>
            <p v-else-if="activeProbeRuns.length === 0" class="settings-empty" data-tor-probe-empty>
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.PROBE.EMPTY') }}
            </p>
        </template>

        <DoctorStartDialog
            :open="dialogOpen"
            :tool-name="toolName"
            :device-name="deviceLabel"
            :range-text="rangeText"
            :params-summary="dialogParamsSummary"
            :starting="starting"
            :risk-title="dialogStrict ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.DIALOG_STRICT_TITLE') : undefined"
            :risk-text="dialogStrict ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.DIALOG_STRICT_TEXT') : undefined"
            :risk-items="dialogStrict ? dialogRiskItems : undefined"
            :require-risk-confirm="dialogStrict"
            :risk-confirm-label="dialogStrict ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.DIALOG_STRICT_CONFIRM_LABEL') : undefined"
            @confirm="confirmStart"
            @cancel="dialogOpen = false"
        />
    </section>
</template>
