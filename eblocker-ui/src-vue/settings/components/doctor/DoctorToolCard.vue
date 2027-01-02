<script setup lang="ts">
import { computed, inject, ref, watch } from 'vue';
import { settingsContextKey } from '../../context';
import type { AnalysisContext } from '../../services/analysisContext';
import { relativeCurrentRoute, isSafeReturnTo, sanitizeDoctorOriginUrl } from '../../services/analysisContext';
import {
    DEVICE_ANALYSIS_DEFAULT_DURATION_SECONDS,
    DEVICE_ANALYSIS_DURATION_OPTIONS,
    DIAGNOSTIC_DNS_QUERY_TYPES,
    DIAGNOSTIC_REPORT_PROFILES,
    DiagnosticToolsService,
    MANUAL_RECORDING_DURATION_OPTIONS,
    MANUAL_RECORDING_SIZE_OPTIONS,
    buildDiagnosticStartParams,
    deviceAnalysisNoteKey,
    diagnosticActionError,
    diagnosticConflictReasonKey,
    diagnosticGatingLabelKey,
    diagnosticPlaceholderReasonKey,
    diagnosticRunStateKeyForTool,
    diagnosticToolDescriptionKey,
    diagnosticToolNameKey,
    formatDiagnosticDuration,
    formatDiagnosticTime,
    isDeviceAnalysisPreparing,
    isValidDiagnosticDnsName,
    isValidDiagnosticHost,
    isValidManualRecordingSizeLimit,
    type DiagnosticRun,
    type DiagnosticToolDescriptor,
    type DiagnosticUserActionError
} from '../../services/diagnosticTools';
import DoctorStartDialog from './DoctorStartDialog.vue';
import { doctorDeviceLabel, doctorRangeLabel, type DoctorDevice } from './doctorContext';

const props = defineProps<{
    descriptor: DiagnosticToolDescriptor;
    context: AnalysisContext;
    devices: DoctorDevice[];
    developerActive: boolean;
    activeRuns: DiagnosticRun[];
    returnTo?: string | null;
    highlighted?: boolean;
}>();

const emit = defineEmits<{
    (e: 'started', run: DiagnosticRun): void;
    (e: 'ended', run: DiagnosticRun): void;
    (e: 'inactive'): void;
    (e: 'conflict', error: DiagnosticUserActionError): void;
    (e: 'showRun', runId: string): void;
    (e: 'openAnalysis', runId: string): void;
    (e: 'update:deviceId', deviceId: string | undefined): void;
}>();

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

const service = computed<DiagnosticToolsService>(() => {
    const injected = (ctx as unknown as { diagnosticTools?: DiagnosticToolsService }).diagnosticTools;
    return injected || new DiagnosticToolsService(ctx.api, ctx.logger);
});

const toolId = computed(() => props.descriptor.id);
const toolNameKey = computed(() => diagnosticToolNameKey(props.descriptor));
const toolName = computed(() => i18n.has(toolNameKey.value)
    ? i18n.t(toolNameKey.value)
    : i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.TOOL_FALLBACK', { id: toolId.value }));
const descriptionKey = computed(() => diagnosticToolDescriptionKey(props.descriptor));
const description = computed(() => i18n.has(descriptionKey.value) ? i18n.t(descriptionKey.value) : '');

const isPlaceholder = computed(() => props.descriptor.availability === 'placeholder');
const gatingDeveloper = computed(() => props.descriptor.gating === 'DEVELOPER_MODE');
const gatedInactive = computed(() => gatingDeveloper.value && !props.developerActive);
const deviceRequired = computed(() => props.descriptor.deviceRequired === true);
const runsUntilDisabled = computed(() => props.descriptor.runsUntilDisabled === true);
const paramFields = computed<string[]>(() => Array.isArray(props.descriptor.paramFields)
    ? props.descriptor.paramFields!
    : []);
const hasParam = (name: string): boolean => paramFields.value.includes(name);

const hostTool = computed(() => toolId.value === 'PING' || toolId.value === 'TRACEROUTE');
const dnsTool = computed(() => toolId.value === 'DNS_QUERY');
const reportTool = computed(() => toolId.value === 'DIAGNOSTICS_REPORT');
const manualTool = computed(() => toolId.value === 'MANUAL_RECORDING');
const pfTool = computed(() => toolId.value === 'PF_DOMAIN_RECORDING');
const deviceAnalysisTool = computed(() => toolId.value === 'DEVICE_ANALYSIS');
const torTool = computed(() => toolId.value === 'TOR_PROBE');
const torMode = ref<'path' | 'strict-abort'>('path');
const torHasMode = computed(() => torTool.value && hasParam('mode'));
const torStrictAllowed = computed(() => torTool.value && hasParam('mode') && hasParam('confirm'));
const torStrictAbortSelected = computed(() => torTool.value && torStrictAllowed.value && torMode.value === 'strict-abort');
const torStrictRiskItems = computed<string[]>(() => [
    i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.DIALOG_STRICT_RISK_PRECONDITION'),
    i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.DIALOG_STRICT_RISK_GLOBAL'),
    i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.DIALOG_STRICT_RISK_DEVICE_BLOCK'),
    i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.DIALOG_STRICT_RISK_TIMEOUT'),
    i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.DIALOG_STRICT_RISK_RESTORE'),
    i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.DIALOG_STRICT_RISK_SETTINGS')
]);

const maxDuration = computed(() => props.descriptor.maxDurationSeconds || 0);
const defaultDuration = computed(() => props.descriptor.defaultDurationSeconds || props.descriptor.maxDurationSeconds || 0);

const deviceAnalysisDurations = computed<number[]>(() => {
    const declared = Array.isArray(props.descriptor.allowedDurationsSeconds)
        ? props.descriptor.allowedDurationsSeconds.filter((value) => typeof value === 'number' && value > 0)
        : [];
    if (declared.length > 0) {
        return declared.slice().sort((a, b) => a - b);
    }
    return DEVICE_ANALYSIS_DURATION_OPTIONS.slice();
});
const deviceAnalysisDuration = ref<number>(DEVICE_ANALYSIS_DEFAULT_DURATION_SECONDS);

watch(
    () => [toolId.value, defaultDuration.value, deviceAnalysisDurations.value.join(',')],
    () => {
        if (!deviceAnalysisTool.value) {
            return;
        }
        const allowed = deviceAnalysisDurations.value;
        const preferred = defaultDuration.value > 0 ? defaultDuration.value : DEVICE_ANALYSIS_DEFAULT_DURATION_SECONDS;
        if (allowed.includes(deviceAnalysisDuration.value)) {
            if (deviceAnalysisDuration.value !== preferred && allowed.includes(preferred)) {
                deviceAnalysisDuration.value = preferred;
            }
            return;
        }
        if (allowed.includes(preferred)) {
            deviceAnalysisDuration.value = preferred;
        } else if (allowed.includes(DEVICE_ANALYSIS_DEFAULT_DURATION_SECONDS)) {
            deviceAnalysisDuration.value = DEVICE_ANALYSIS_DEFAULT_DURATION_SECONDS;
        } else {
            deviceAnalysisDuration.value = allowed[allowed.length - 1] || DEVICE_ANALYSIS_DEFAULT_DURATION_SECONDS;
        }
    },
    { immediate: true }
);

const privacyNoteKey = computed(() => deviceAnalysisNoteKey(props.descriptor.privacyNoteKey, 'PRIVACY_NOTE'));
const notRecordedNoteKey = computed(() => deviceAnalysisNoteKey(props.descriptor.notRecordedNoteKey, 'NOT_RECORDED_NOTE'));
const visibilityNoteKey = computed(() => deviceAnalysisNoteKey(props.descriptor.visibilityNoteKey, 'VISIBILITY_NOTE'));
const retentionNoteKey = computed(() => deviceAnalysisNoteKey(props.descriptor.retentionNoteKey, 'RETENTION_NOTE'));
const privacyNoteText = computed(() => (i18n.has(privacyNoteKey.value)
    ? i18n.t(privacyNoteKey.value)
    : i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.DEVICE_ANALYSIS.PRIVACY_NOTE')));
const notRecordedNoteText = computed(() => (i18n.has(notRecordedNoteKey.value)
    ? i18n.t(notRecordedNoteKey.value)
    : i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.DEVICE_ANALYSIS.NOT_RECORDED_NOTE')));
const visibilityNoteText = computed(() => (i18n.has(visibilityNoteKey.value)
    ? i18n.t(visibilityNoteKey.value)
    : i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.DEVICE_ANALYSIS.VISIBILITY_NOTE')));
const retentionNoteText = computed(() => (i18n.has(retentionNoteKey.value)
    ? i18n.t(retentionNoteKey.value)
    : i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.DEVICE_ANALYSIS.RETENTION_NOTE')));
const preRollSeconds = computed(() => (typeof props.descriptor.preRollSeconds === 'number' && props.descriptor.preRollSeconds > 0
    ? props.descriptor.preRollSeconds
    : 120));
const preRollMaxEvents = computed(() => (typeof props.descriptor.preRollMaxEvents === 'number' && props.descriptor.preRollMaxEvents > 0
    ? props.descriptor.preRollMaxEvents
    : 500));
const preRollSupported = computed(() => props.descriptor.preRollSupported !== false);
const preRollNoteText = computed(() => i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.PRE_ROLL_NOTE', {
    seconds: preRollSeconds.value,
    maxEvents: preRollMaxEvents.value
}));
const deviceAnalysisDialogPrivacy = computed(() => (deviceAnalysisTool.value
    ? privacyNoteText.value + ' ' + notRecordedNoteText.value
    : ''));
const deviceAnalysisDialogRetention = computed(() => (deviceAnalysisTool.value ? retentionNoteText.value : ''));

const selectedDeviceId = computed<string | undefined>(() => props.context.deviceId);
const selectedDeviceLabel = computed(() => doctorDeviceLabel(props.devices, selectedDeviceId.value, i18n));
const rangeText = computed(() => doctorRangeLabel(props.context, i18n));

const activeForTool = computed<DiagnosticRun[]>(() => {
    const list = Array.isArray(props.activeRuns) ? props.activeRuns : [];
    return list.filter((run) => run.tool === toolId.value
        && (!pfTool.value || !selectedDeviceId.value || run.deviceId === selectedDeviceId.value));
});

function activeRunSuffixKey(run: DiagnosticRun): string {
    return isDeviceAnalysisPreparing(run.tool, run.state)
        ? 'ADMINCONSOLE.DIAGNOSTICS.RUNS.ENDS_AT'
        : 'ADMINCONSOLE.DIAGNOSTICS.HEADER.ACTIVE_RUNS';
}

const host = ref('');
const hostError = ref('');
const dnsName = ref('');
const dnsType = ref('A');
const dnsError = ref('');
const reportProfile = ref('SHORT');
const manualDuration = ref<number>(600);
const manualSize = ref<number>(100);
const manualError = ref('');
const formError = ref('');
const actionError = ref<DiagnosticUserActionError | null>(null);
const starting = ref(false);
const stoppingId = ref<string | null>(null);
const dialogOpen = ref(false);
const successNotice = ref('');
const prefilledFromContext = computed(() => !!(props.returnTo && isSafeReturnTo(props.returnTo)));

watch(maxDuration, (max) => {
    if (manualTool.value && max > 0) {
        const allowed = MANUAL_RECORDING_DURATION_OPTIONS.filter((value) => value <= max);
        const preferred = allowed.includes(600) ? 600 : (allowed[allowed.length - 1] || 600);
        manualDuration.value = preferred;
    }
}, { immediate: true });

const durationOptions = computed(() => {
    const allowed = MANUAL_RECORDING_DURATION_OPTIONS.filter((seconds) =>
        maxDuration.value <= 0 || seconds <= maxDuration.value);
    return allowed.length > 0 ? allowed : [600];
});

const canSubmit = computed(() => {
    if (isPlaceholder.value || gatedInactive.value || starting.value) {
        return false;
    }
    return true;
});

function capabilityLine(): string[] {
    const lines: string[] = [];
    if (maxDuration.value > 0) {
        lines.push(i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.MAX_DURATION', {
            duration: formatDiagnosticDuration(maxDuration.value)
        }));
    }
    if (defaultDuration.value > 0 && defaultDuration.value !== maxDuration.value) {
        lines.push(i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.DEFAULT_DURATION', {
            duration: formatDiagnosticDuration(defaultDuration.value)
        }));
    }
    lines.push(deviceRequired.value
        ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.DEVICE_REQUIRED')
        : i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.DEVICE_OPTIONAL'));
    lines.push(props.descriptor.cancelSupported === false
        ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.CANCEL_UNSUPPORTED')
        : i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.CANCEL_SUPPORTED'));
    lines.push(props.descriptor.abortSupported === true
        ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.ABORT_SUPPORTED')
        : i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.ABORT_UNSUPPORTED'));
    return lines;
}

function validate(): boolean {
    formError.value = '';
    hostError.value = '';
    dnsError.value = '';
    manualError.value = '';
    if (deviceRequired.value && !selectedDeviceId.value) {
        formError.value = 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_DEVICE_REQUIRED';
        return false;
    }
    if (hostTool.value) {
        const value = host.value.trim();
        if (!value) {
            hostError.value = 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_HOST_REQUIRED';
            return false;
        }
        if (!isValidDiagnosticHost(value)) {
            hostError.value = 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_HOST_INVALID';
            return false;
        }
    }
    if (dnsTool.value) {
        const value = dnsName.value.trim();
        if (!value) {
            dnsError.value = 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_DNS_NAME_REQUIRED';
            return false;
        }
        if (!isValidDiagnosticDnsName(value)) {
            dnsError.value = 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_DNS_NAME_INVALID';
            return false;
        }
        if (!(DIAGNOSTIC_DNS_QUERY_TYPES as readonly string[]).includes(dnsType.value)) {
            dnsError.value = 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_INVALID';
            return false;
        }
    }
    if (reportTool.value && !(DIAGNOSTIC_REPORT_PROFILES as readonly string[]).includes(reportProfile.value)) {
        formError.value = 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_INVALID';
        return false;
    }
    if (manualTool.value) {
        if (!isValidManualRecordingSizeLimit(manualSize.value)) {
            manualError.value = 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_SIZE_LIMIT_INVALID';
            return false;
        }
        if (!durationOptions.value.includes(manualDuration.value)) {
            manualError.value = 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_INVALID';
            return false;
        }
    }
    if (deviceAnalysisTool.value) {
        if (!deviceAnalysisDurations.value.includes(deviceAnalysisDuration.value)) {
            formError.value = 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_INVALID';
            return false;
        }
    }
    return true;
}

function toolParams(): Record<string, string | number | boolean> {
    const params: Record<string, string | number | boolean> = {};
    if (hostTool.value) {
        params.host = host.value.trim();
    }
    if (dnsTool.value) {
        params.name = dnsName.value.trim();
        params.type = dnsType.value;
    }
    if (reportTool.value) {
        params.profile = reportProfile.value;
    }
    if (manualTool.value) {
        params.durationSeconds = manualDuration.value;
        if (hasParam('sizeLimit')) {
            params.sizeLimit = manualSize.value;
        }
    }
    if (deviceAnalysisTool.value) {
        params.durationSeconds = deviceAnalysisDuration.value;
    }
    if (torTool.value) {
        if (torHasMode.value) {
            params.mode = torStrictAbortSelected.value ? 'strict-abort' : 'path';
        }
        if (torStrictAbortSelected.value) {
            params.confirm = true;
        }
    }
    return params;
}

function paramsSummary(): string {
    const params = toolParams();
    return Object.keys(params).map((key) => {
        if (key === 'durationSeconds') {
            return i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_DURATION_LABEL') + ': '
                + i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_DURATION_MINUTES', {
                    minutes: Math.round(Number(params[key]) / 60)
                });
        }
        if (key === 'sizeLimit') {
            return i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_SIZE_LIMIT_LABEL') + ': ' + params[key];
        }
        if (key === 'profile') {
            return i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_PROFILE_LABEL') + ': '
                + i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_PROFILE_' + String(params[key]));
        }
        if (key === 'host') {
            return i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_HOST_LABEL') + ': ' + params[key];
        }
        if (key === 'name') {
            return i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_DNS_NAME_LABEL') + ': ' + params[key];
        }
        if (key === 'type') {
            return i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_DNS_TYPE_LABEL') + ': ' + params[key];
        }
        if (key === 'mode') {
            const modeKey = params[key] === 'strict-abort'
                ? 'ADMINCONSOLE.DIAGNOSTICS.TOR.FORM.MODE_STRICT_ABORT'
                : 'ADMINCONSOLE.DIAGNOSTICS.TOR.FORM.MODE_PATH';
            return i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.FORM.MODE_LABEL') + ': ' + i18n.t(modeKey);
        }
        if (key === 'confirm') {
            return i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.FORM.CONFIRM_LABEL') + ': '
                + i18n.t('ADMINCONSOLE.DOCTOR.TOR.COMMON.YES');
        }
        return key + ': ' + params[key];
    }).join(' · ');
}

function openDialog(): void {
    if (isPlaceholder.value || gatedInactive.value || starting.value) {
        return;
    }
    actionError.value = null;
    successNotice.value = '';
    if (!validate()) {
        return;
    }
    if (torTool.value && torMode.value === 'strict-abort' && !torStrictAllowed.value) {
        torMode.value = 'path';
    }
    dialogOpen.value = true;
}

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

async function confirmStart(): Promise<void> {
    if (isPlaceholder.value || starting.value) {
        return;
    }
    if (!torStrictAbortSelected.value && torTool.value && torMode.value === 'strict-abort') {
        return;
    }
    if (!validate()) {
        dialogOpen.value = false;
        return;
    }
    starting.value = true;
    const context = props.context;
    const params = buildDiagnosticStartParams(toolId.value, context, toolParams());
    const request = {
        tool: toolId.value,
        deviceId: selectedDeviceId.value || undefined,
        params,
        origin: {
            view: 'doctor:tools',
            ...(originUrl() ? { url: originUrl() } : {})
        }
    };
    try {
        const response = await service.value.startRun(request);
        dialogOpen.value = false;
        actionError.value = null;
        const run = response.data;
        successNotice.value = i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.STARTED_NOTICE');
        emit('started', run);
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

async function stopActive(run: DiagnosticRun): Promise<void> {
    if (stoppingId.value) {
        return;
    }
    stoppingId.value = run.id;
    actionError.value = null;
    try {
        const response = await service.value.endRun(run.id);
        emit('ended', response.data);
    } catch (error) {
        const mapped = diagnosticActionError(error);
        actionError.value = mapped;
        if (mapped.status === 403 || mapped.key.endsWith('.INACTIVE')) {
            emit('inactive');
        }
    } finally {
        stoppingId.value = null;
    }
}

function conflictReasonText(): string {
    const conflict = actionError.value?.conflict;
    return i18n.t(diagnosticConflictReasonKey(conflict?.reason));
}

function errorMessage(): string {
    const error = actionError.value;
    if (!error) {
        return '';
    }
    return i18n.t(error.key);
}

function showRun(): void {
    const id = actionError.value?.activeRunId;
    if (id) {
        emit('showRun', id);
    }
}

function onDeviceSelect(event: Event): void {
    const value = (event.target as HTMLSelectElement).value;
    emit('update:deviceId', value === 'all' ? undefined : value);
}
</script>

<template>
    <article
        class="config-frame doctor-tool-card"
        :class="{ 'is-placeholder': isPlaceholder, 'is-highlighted': props.highlighted === true, 'is-inactive': gatedInactive }"
        :data-tool-card="toolId"
        :data-tool-availability="props.descriptor.availability || 'available'"
    >
        <header class="doctor-tool-card-header">
            <div>
                <h4 :id="'doctor-tool-title-' + toolId">{{ toolName }}</h4>
                <p v-if="description" class="settings-info-text">{{ description }}</p>
            </div>
            <div class="doctor-tool-badges">
                <span
                    class="doctor-badge"
                    :class="isPlaceholder ? 'doctor-badge-placeholder' : 'doctor-badge-available'"
                    data-tool-availability-badge
                >
                    {{ isPlaceholder
                        ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.PLACEHOLDER')
                        : i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.AVAILABLE') }}
                </span>
                <span class="doctor-badge doctor-badge-neutral" data-tool-gating>
                    {{ i18n.t(diagnosticGatingLabelKey(props.descriptor.gating)) }}
                </span>
                <span v-if="runsUntilDisabled" class="doctor-badge doctor-badge-warning" data-tool-runs-until-disabled>
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.RUNS_UNTIL_DISABLED') }}
                </span>
            </div>
        </header>

        <p
            v-if="isPlaceholder"
            class="settings-warning-banner doctor-tool-placeholder-note"
            role="note"
            data-tool-placeholder
        >
            {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.PLACEHOLDER_NOTE') }}
            {{ i18n.t(diagnosticPlaceholderReasonKey(props.descriptor.availabilityReason)) }}
        </p>

        <template v-else>
            <ul class="doctor-tool-capabilities">
                <li v-for="(line, index) in capabilityLine()" :key="index">{{ line }}</li>
            </ul>
            <p v-if="runsUntilDisabled" class="settings-info-text" data-tool-runs-until-disabled-note>
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.RUNS_UNTIL_DISABLED_NOTE') }}
            </p>

            <div v-if="gatedInactive" class="settings-warning-banner doctor-tool-gating-banner" role="alert" data-tool-gating-inactive>
                <p>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.GATING_INACTIVE_HINT') }}</p>
                <p>{{ i18n.t('ADMINCONSOLE.DEVELOPER.ERROR.INACTIVE') }}</p>
            </div>

            <div v-if="activeForTool.length > 0" class="doctor-tool-active-note" data-tool-active-note>
                <p role="status">
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.ACTIVE_TITLE') }}:
                    <span v-for="(run, index) in activeForTool" :key="run.id">
                        <span v-if="index > 0">, </span>
                        {{ i18n.t(diagnosticRunStateKeyForTool(run.tool, run.state)) }}
                        <span v-if="run.endsAt"> · {{ i18n.t(activeRunSuffixKey(run), { time: formatDiagnosticTime(run.endsAt, i18n.locale.value) }) }}</span>
                    </span>
                </p>
                <div class="settings-inline-actions">
                    <button
                        v-for="run in activeForTool"
                        :key="'stop-' + run.id"
                        type="button"
                        class="eb-button eb-button-secondary"
                        :disabled="stoppingId === run.id"
                        :data-tool-stop="run.id"
                        @click="stopActive(run)"
                    >
                        {{ stoppingId === run.id
                            ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.STOPPING')
                            : (pfTool
                                ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.STOP')
                                : i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.END')) }}
                    </button>
                    <button
                        v-for="run in (deviceAnalysisTool ? activeForTool : [])"
                        :key="'open-analysis-' + run.id"
                        type="button"
                        class="eb-button eb-button-primary"
                        :data-tool-open-analysis="run.id"
                        @click="emit('openAnalysis', run.id)"
                    >
                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.OPEN') }}
                    </button>
                </div>
            </div>

            <form
                class="settings-developer-form doctor-tool-form"
                novalidate
                :aria-label="i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_ARIA', { tool: toolName })"
                :data-tool-form="toolId"
                @submit.prevent="openDialog"
            >
                <p v-if="prefilledFromContext" class="settings-info-text doctor-tool-prefill" data-tool-prefilled>
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_PREFILLED', {
                        summary: doctorDeviceLabel(props.devices, selectedDeviceId, i18n) + ' · ' + rangeText
                    }) }}
                </p>

                <div v-if="deviceAnalysisTool" class="device-analysis-start-notes" data-device-analysis-notes>
                    <p class="settings-info-text" role="note" data-device-analysis-privacy>
                        {{ privacyNoteText }}
                    </p>
                    <p class="settings-info-text" role="note" data-device-analysis-not-recorded>
                        {{ notRecordedNoteText }}
                    </p>
                    <p class="settings-info-text" role="note" data-device-analysis-visibility>
                        {{ visibilityNoteText }}
                    </p>
                    <p class="settings-info-text" role="note" data-device-analysis-retention>
                        {{ retentionNoteText }}
                    </p>
                    <p
                        v-if="preRollSupported"
                        class="settings-info-text device-analysis-preroll-note"
                        role="note"
                        data-device-analysis-preroll="supported"
                    >
                        {{ preRollNoteText }}
                    </p>
                    <p
                        v-else
                        class="settings-info-text device-analysis-preroll-note"
                        role="note"
                        data-device-analysis-preroll="unsupported"
                    >
                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.PRE_ROLL_NOT_SUPPORTED') }}
                    </p>
                </div>

                <label v-if="deviceRequired" class="settings-field" :for="'doctor-tool-device-' + toolId">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_DEVICE_LABEL') }}</span>
                    <select
                        :id="'doctor-tool-device-' + toolId"
                        class="settings-select"
                        :value="selectedDeviceId || 'all'"
                        :data-tool-device-select="toolId"
                        @change="onDeviceSelect"
                    >
                        <option value="all">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.DEVICE_ALL') }}</option>
                        <option v-for="device in props.devices" :key="device.id" :value="device.id">
                            {{ device.name }}{{ device.ips && device.ips.length > 0 ? ' (' + device.ips.join(', ') + ')' : '' }}
                        </option>
                    </select>
                </label>
                <p v-if="deviceRequired" class="settings-info-text doctor-tool-device-current">
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.DIALOG_DEVICE') }}: {{ selectedDeviceLabel }}
                </p>

                <template v-if="hostTool">
                    <label class="settings-field" :for="'doctor-tool-host-' + toolId">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_HOST_LABEL') }}</span>
                        <input
                            :id="'doctor-tool-host-' + toolId"
                            v-model="host"
                            name="host"
                            class="settings-input"
                            type="text"
                            autocomplete="off"
                            spellcheck="false"
                            :placeholder="i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_HOST_PLACEHOLDER')"
                            :aria-invalid="hostError !== '' ? 'true' : undefined"
                            :data-tool-host-input="toolId"
                        >
                    </label>
                    <p v-if="hostError" class="settings-field-error" role="alert" data-tool-field-error>{{ i18n.t(hostError) }}</p>
                </template>

                <template v-if="dnsTool">
                    <label class="settings-field" :for="'doctor-tool-dns-name-' + toolId">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_DNS_NAME_LABEL') }}</span>
                        <input
                            :id="'doctor-tool-dns-name-' + toolId"
                            v-model="dnsName"
                            name="name"
                            class="settings-input"
                            type="text"
                            autocomplete="off"
                            spellcheck="false"
                            :placeholder="i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_DNS_NAME_PLACEHOLDER')"
                            :aria-invalid="dnsError !== '' ? 'true' : undefined"
                            :data-tool-dns-name-input="toolId"
                        >
                    </label>
                    <label class="settings-field" :for="'doctor-tool-dns-type-' + toolId">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_DNS_TYPE_LABEL') }}</span>
                        <select
                            :id="'doctor-tool-dns-type-' + toolId"
                            v-model="dnsType"
                            name="type"
                            class="settings-select"
                            :data-tool-dns-type-select="toolId"
                        >
                            <option v-for="type in DIAGNOSTIC_DNS_QUERY_TYPES" :key="type" :value="type">{{ type }}</option>
                        </select>
                    </label>
                    <p v-if="dnsError" class="settings-field-error" role="alert" data-tool-field-error>{{ i18n.t(dnsError) }}</p>
                </template>

                <template v-if="reportTool">
                    <label class="settings-field" :for="'doctor-tool-profile-' + toolId">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_PROFILE_LABEL') }}</span>
                        <select
                            :id="'doctor-tool-profile-' + toolId"
                            v-model="reportProfile"
                            name="profile"
                            class="settings-select"
                            :data-tool-profile-select="toolId"
                        >
                            <option v-for="profile in DIAGNOSTIC_REPORT_PROFILES" :key="profile" :value="profile">
                                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_PROFILE_' + profile) }}
                            </option>
                        </select>
                    </label>
                </template>

                <template v-if="deviceAnalysisTool">
                    <label class="settings-field" :for="'doctor-tool-device-analysis-duration-' + toolId">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_DURATION_LABEL') }}</span>
                        <select
                            :id="'doctor-tool-device-analysis-duration-' + toolId"
                            v-model.number="deviceAnalysisDuration"
                            name="durationSeconds"
                            class="settings-select"
                            :data-tool-duration-select="toolId"
                        >
                            <option v-for="seconds in deviceAnalysisDurations" :key="seconds" :value="seconds">
                                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_DURATION_MINUTES', { minutes: Math.round(seconds / 60) }) }}
                            </option>
                        </select>
                    </label>
                </template>

                <template v-if="manualTool">
                    <label class="settings-field" :for="'doctor-tool-manual-duration-' + toolId">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_DURATION_LABEL') }}</span>
                        <select
                            :id="'doctor-tool-manual-duration-' + toolId"
                            v-model.number="manualDuration"
                            name="durationSeconds"
                            class="settings-select"
                            :data-tool-duration-select="toolId"
                        >
                            <option v-for="seconds in durationOptions" :key="seconds" :value="seconds">
                                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_DURATION_MINUTES', { minutes: Math.round(seconds / 60) }) }}
                            </option>
                        </select>
                    </label>
                    <label class="settings-field" :for="'doctor-tool-manual-size-' + toolId">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_SIZE_LIMIT_LABEL') }}</span>
                        <select
                            :id="'doctor-tool-manual-size-' + toolId"
                            v-model.number="manualSize"
                            name="sizeLimit"
                            class="settings-select"
                            :data-tool-size-select="toolId"
                        >
                            <option v-for="size in MANUAL_RECORDING_SIZE_OPTIONS" :key="size" :value="size">
                                {{ size }} MB
                            </option>
                        </select>
                        <span class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_SIZE_LIMIT_HINT') }}</span>
                    </label>
                    <p v-if="manualError" class="settings-field-error" role="alert" data-tool-field-error>{{ i18n.t(manualError) }}</p>
                </template>

                <template v-if="torTool">
                    <label v-if="torHasMode" class="settings-field" :for="'doctor-tool-tor-mode-' + toolId">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.FORM.MODE_LABEL') }}</span>
                        <select
                            :id="'doctor-tool-tor-mode-' + toolId"
                            v-model="torMode"
                            name="mode"
                            class="settings-select"
                            :data-tor-mode-select="toolId"
                        >
                            <option value="path">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.FORM.MODE_PATH') }}</option>
                            <option value="strict-abort" :disabled="!torStrictAllowed">
                                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.FORM.MODE_STRICT_ABORT') }}
                            </option>
                        </select>
                    </label>
                    <template v-if="torHasMode || torStrictAllowed">
                        <p class="settings-info-text" data-tor-probe-hint>
                            {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.FORM.PATH_HINT') }}
                        </p>
                        <div v-if="torStrictAbortSelected" class="settings-warning-banner doctor-tor-strict-warning" role="alert" data-tor-strict-warning>
                        <p><strong>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.DIALOG_STRICT_TITLE') }}</strong></p>
                        <p>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.DIALOG_STRICT_TEXT') }}</p>
                            <ul>
                                <li v-for="(item, index) in torStrictRiskItems" :key="index">{{ item }}</li>
                            </ul>
                        </div>
                    </template>
                </template>
                <p v-if="formError" class="settings-field-error" role="alert" data-tool-field-error>{{ i18n.t(formError) }}</p>

                <div class="settings-inline-actions doctor-tool-actions">
                    <button
                        type="submit"
                        class="eb-button eb-button-primary"
                        :disabled="!canSubmit"
                        :data-tool-start="toolId"
                    >
                        {{ starting
                            ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_STARTING')
                            : (pfTool ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_START_RECORDING') : i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.START_BUTTON')) }}
                    </button>
                    <span v-if="gatedInactive" class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.START_UNAVAILABLE_GATING') }}</span>
                </div>
            </form>

            <div v-if="actionError" class="settings-warning-banner doctor-tool-error" role="alert" data-tool-error>
                <p class="settings-field-error">{{ errorMessage() }}</p>
                <template v-if="actionError.conflict">
                    <p data-tool-conflict>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.ERRORS.CONFLICT_TITLE') }} – {{ conflictReasonText() }}</p>
                    <p v-if="actionError.activeRunId" data-tool-conflict-run>
                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.ERRORS.CONFLICT_ACTIVE_RUN', { id: actionError.activeRunId }) }}
                    </p>
                    <button
                        v-if="actionError.activeRunId"
                        type="button"
                        class="eb-button eb-button-secondary"
                        data-tool-conflict-open
                        @click="showRun"
                    >
                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.ERRORS.CONFLICT_OPEN_RUN') }}
                    </button>
                </template>
            </div>
            <p v-if="successNotice" class="settings-success-text" role="status" data-tool-started-notice>{{ successNotice }}</p>
        </template>

        <DoctorStartDialog
            :open="dialogOpen"
            :tool-name="toolName"
            :device-name="selectedDeviceLabel"
            :range-text="rangeText"
            :params-summary="paramsSummary()"
            :privacy-note="deviceAnalysisDialogPrivacy"
            :retention-note="deviceAnalysisDialogRetention"
            :starting="starting"
            :risk-title="torStrictAbortSelected ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.DIALOG_STRICT_TITLE') : undefined"
            :risk-text="torStrictAbortSelected ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.DIALOG_STRICT_TEXT') : undefined"
            :risk-items="torStrictAbortSelected ? torStrictRiskItems : undefined"
            :require-risk-confirm="torStrictAbortSelected"
            :risk-confirm-label="torStrictAbortSelected ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.DIALOG_STRICT_CONFIRM_LABEL') : undefined"
            @confirm="confirmStart"
            @cancel="dialogOpen = false"
        />
    </article>
</template>
