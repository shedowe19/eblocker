<script setup lang="ts">
import { computed, inject, ref } from 'vue';
import { settingsContextKey } from '../../context';
import {
    diagnosticBackendErrorKeyToUi,
    diagnosticErrorKey,
    diagnosticPlaceholderReasonKey,
    diagnosticRemainingSeconds,
    diagnosticRunStateKeyForTool,
    diagnosticStopReasonKey,
    diagnosticStopSkippedKey,
    diagnosticToolLocaleKey,
    formatDiagnosticCountdown,
    formatDiagnosticDateTime,
    formatDiagnosticTime,
    isDeviceAnalysisPreparing,
    isDiagnosticActiveState,
    type DiagnosticRun
} from '../../services/diagnosticTools';
import { formatDeveloperBytes, formatDeveloperUptime } from '../../services/developer';
import { isSafeReturnTo } from '../../services/analysisContext';
import { originLabelForReturnTo, doctorDeviceLabel, type DoctorDevice } from './doctorContext';
import TorProbeResult from './TorProbeResult.vue';

const props = defineProps<{
    run: DiagnosticRun;
    nowMs: number;
    devices?: DoctorDevice[];
    pending?: 'end' | 'cancel' | null;
    actionError?: string | null;
    hideResult?: boolean;
    showResultToggle?: boolean;
    resultOpen?: boolean;
    compact?: boolean;
}>();

const emit = defineEmits<{
    (e: 'end', run: DiagnosticRun): void;
    (e: 'cancel', run: DiagnosticRun): void;
    (e: 'return', run: DiagnosticRun): void;
    (e: 'toggle-result'): void;
    (e: 'openAnalysis', runId: string): void;
}>();

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const locale = computed(() => (i18n.locale.value === 'de' ? 'de' : 'en'));
const downloadError = ref('');
const linkError = ref('');
const linkLoading = ref<string | null>(null);
const linkOutput = ref<{ kind: string; label: string; text: string } | null>(null);
const MAX_RESULT_LINK_CHARS = 64 * 1024;

const isActive = computed(() => isDiagnosticActiveState(props.run.state));
const result = computed<Record<string, unknown>>(() => (props.run.result && typeof props.run.result === 'object'
    ? props.run.result
    : {}));
const hasResult = computed(() => props.run.resultAvailable === true || (props.run.result !== null && props.run.result !== undefined));
const isTorProbe = computed(() => props.run.tool === 'TOR_PROBE' || result.value.kind === 'tor-probe');

const toolName = computed(() => {
    const key = diagnosticToolLocaleKey(props.run.toolNameKey, props.run.tool)
        .replace(/\.DESCRIPTION$/, '.NAME');
    if (i18n.has(key)) {
        return i18n.t(key);
    }
    const descriptorKey = 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.' + props.run.tool + '.NAME';
    if (i18n.has(descriptorKey)) {
        return i18n.t(descriptorKey);
    }
    return i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.TOOL_FALLBACK', { id: props.run.tool });
});

const stateLabel = computed(() => i18n.t(diagnosticRunStateKeyForTool(props.run.tool, props.run.state)));
const deviceLabel = computed(() => doctorDeviceLabel(props.devices || [], props.run.deviceId, i18n));

const remaining = computed(() => diagnosticRemainingSeconds(props.run.endsAt, props.nowMs));
const countdownText = computed(() => formatDiagnosticCountdown(remaining.value));
const endsAtTime = computed(() => formatDiagnosticTime(props.run.endsAt, locale.value));
const startedAtText = computed(() => formatDiagnosticDateTime(props.run.startedAt, locale.value));
const createdAtText = computed(() => formatDiagnosticDateTime(props.run.createdAt, locale.value));
const isPreparing = computed(() => isDeviceAnalysisPreparing(props.run.tool, props.run.state));
const finishedAtText = computed(() => formatDiagnosticDateTime(props.run.finishedAt, locale.value));
const expiresAtText = computed(() => formatDiagnosticDateTime(props.run.expiresAt, locale.value));

const isPf = computed(() => props.run.tool === 'PF_DOMAIN_RECORDING');
const isDeviceAnalysis = computed(() => props.run.tool === 'DEVICE_ANALYSIS');
const deviceAnalysisException = computed(() => (isDeviceAnalysis.value && props.run.exception
    && props.run.exception.status === 'ACTIVE' ? props.run.exception : null));
const deviceAnalysisExceptionEndsAt = computed(() => formatDiagnosticTime(
    deviceAnalysisException.value?.endsAt, locale.value
));
const endLabel = computed(() => (isPf.value
    ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.STOP')
    : i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.END')));

const showEnd = computed(() => props.run.endSupported !== false);
const showCancel = computed(() => props.run.cancelSupported !== false);

const originUrl = computed(() => (props.run.origin && typeof props.run.origin.url === 'string'
    && isSafeReturnTo(props.run.origin.url) ? props.run.origin.url : null));
const originLabel = computed(() => {
    if (originUrl.value) {
        const label = originLabelForReturnTo(originUrl.value, i18n);
        if (label) {
            return label;
        }
    }
    if (props.run.origin && typeof props.run.origin.view === 'string' && props.run.origin.view.length > 0) {
        return props.run.origin.view;
    }
    return '';
});

interface BannerEntry {
    key: string;
    tone: 'warning' | 'error' | 'info';
}

const banners = computed<BannerEntry[]>(() => {
    const r = result.value;
    const list: BannerEntry[] = [];
    const add = (key: string, tone: BannerEntry['tone'] = 'warning') => {
        if (key && !list.some((entry) => entry.key === key)) {
            list.push({ key, tone });
        }
    };
    if (props.run.availability === 'placeholder') {
        list.push({
            key: 'ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_PLACEHOLDER',
            tone: 'info'
        });
    }
    if (props.run.state === 'FAILED' && props.run.error) {
        list.push({
            key: diagnosticBackendErrorKeyToUi(props.run.error),
            tone: 'error'
        });
        if (props.run.error.toLowerCase().endsWith('.timeout')) {
            add('ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_TIMEOUT');
        }
    } else if (props.run.state === 'INTERRUPTED' && props.run.error) {
        list.push({
            key: diagnosticBackendErrorKeyToUi(props.run.error),
            tone: 'error'
        });
    }
    if (r.aborted === true) {
        add('ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_ABORTED');
    } else if (r.incomplete === true) {
        add('ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_INCOMPLETE');
    }
    if (r.truncated === true) {
        add('ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_TRUNCATED');
    }
    if (r.limitReached === true) {
        if (r.limitReason === 'time') {
            add('ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_LIMIT_TIME');
        } else if (r.limitReason === 'size') {
            add('ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_LIMIT_SIZE');
        } else {
            add('ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_LIMIT');
        }
    }
    if (r.stoppedExternally === true) {
        add('ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_STOPPED_EXTERNALLY');
    }
    if (r.superseded === true) {
        add('ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_SUPERSEDED');
    }
    if (r.stillEnabled === true) {
        add('ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_STILL_ENABLED');
    }
    if (r.runExpired === true) {
        add('ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_RUN_EXPIRED');
    }
    if (r.interrupted === true || props.run.state === 'INTERRUPTED') {
        add('ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_INTERRUPTED');
    }
    if (r.expired === true || props.run.state === 'EXPIRED') {
        add('ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_EXPIRED');
    }
    if (r.abortUnavailable === true || (typeof r.abortMessageKey === 'string' && r.abortMessageKey.length > 0)) {
        add('ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_ABORT_UNAVAILABLE');
    }
    if (r.orphanCleanup === true) {
        add('ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_ORPHAN_CLEANUP', 'info');
    }
    if (r.stopSkipped === true) {
        add('ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_STOP_SKIPPED', 'info');
    }
    return list;
});

function bannerText(entry: BannerEntry): string {
    if (entry.key === 'ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_PLACEHOLDER') {
        return i18n.t(entry.key, {
            reason: i18n.t(diagnosticPlaceholderReasonKey(props.run.availabilityReason))
        });
    }
    if (entry.key === 'ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_STOP_SKIPPED') {
        const reasonKey = diagnosticStopSkippedKey(result.value.stopSkippedReason);
        return i18n.t(entry.key, {
            reason: reasonKey ? i18n.t(reasonKey) : String(result.value.stopSkippedReason || '')
        });
    }
    return i18n.t(entry.key);
}

const outputKind = computed(() => {
    if (props.run.resultType === 'TOOL_OUTPUT') {
        return true;
    }
    return typeof result.value.kind === 'string' && typeof result.value.output === 'string';
});
const outputText = computed(() => (typeof result.value.output === 'string' ? result.value.output : ''));
const outputTarget = computed(() => {
    const r = result.value;
    if (r.kind === 'dns') {
        return String(r.name || '') + (r.type ? ' (' + String(r.type) + ')' : '');
    }
    if (typeof r.host === 'string') {
        return r.host;
    }
    if (typeof r.name === 'string') {
        return r.name;
    }
    return '';
});

const diagnoses = computed<Array<Record<string, unknown>>>(() => {
    if (!Array.isArray(result.value.diagnoses)) {
        return [];
    }
    return (result.value.diagnoses as Array<Record<string, unknown>>);
});

function diagnosisSeverityKey(entry: Record<string, unknown>): string {
    const severity = entry.severity;
    if (severity === 'FAILED_PROBE') {
        return 'ERROR';
    }
    if (severity === 'RECOMMENDATION_NOT_FOLLOWED' || severity === 'ANORMALY') {
        return 'WARNING';
    }
    if (severity === 'HINT') {
        return 'INFO';
    }
    return 'OKAY';
}

function diagnosisMessage(entry: Record<string, unknown>): string {
    const tag = String(entry.tag || '');
    const key = 'ADMINCONSOLE.DOCTOR.DIAGNOSIS.TABLE.MESSAGE.' + tag;
    const text = i18n.has(key) ? i18n.t(key) : tag;
    const info = typeof entry.dynamicInfo === 'string' && entry.dynamicInfo.length > 0 ? ' ' + entry.dynamicInfo : '';
    return text + info;
}

const systemInfo = computed<Record<string, unknown> | null>(() => {
    if (props.run.resultType === 'SYSTEM_INFO' || (result.value.capturedAt && result.value.uptimeSeconds !== undefined)) {
        return result.value;
    }
    return null;
});

function formatBytes(value: unknown): string {
    return typeof value === 'number' && Number.isFinite(value) ? formatDeveloperBytes(value) : '—';
}

function formatUptime(value: unknown): string {
    return typeof value === 'number' && Number.isFinite(value) ? formatDeveloperUptime(value) : '—';
}

function interfacesCount(): number {
    return Array.isArray(result.value.interfaces) ? result.value.interfaces.length : 0;
}

function routesCount(): number {
    return Array.isArray(result.value.routes) ? result.value.routes.length : 0;
}

const isReport = computed(() => props.run.resultType === 'REPORT_ARTIFACT'
    || typeof result.value.jobId === 'string' && typeof result.value.profile === 'string');
const reportLinks = computed(() => props.run.resultLinks || {});
const reportJobId = computed(() => (typeof result.value.jobId === 'string' ? result.value.jobId : ''));

/*
 * Result links are protected admin-console API paths (Bearer JWT in memory
 * only). They are never navigated to as raw anchors; the UI fetches them
 * through the authenticated API client and renders the bounded response.
 */
function safeApiPath(value: unknown): string | null {
    if (typeof value !== 'string') {
        return null;
    }
    const trimmed = value.trim();
    if (!trimmed.startsWith('/api/') || trimmed.startsWith('//')) {
        return null;
    }
    if (trimmed.length > 2048 || /[\u0000-\u0020\u007f]/.test(trimmed) || trimmed.includes('..')) {
        return null;
    }
    return trimmed;
}

const reportStatusPath = computed(() => safeApiPath(reportLinks.value.status));
const reportPreviewPath = computed(() => safeApiPath(reportLinks.value.preview));
const recordingStatusPath = computed(() => safeApiPath(reportLinks.value.status));
const recordingResultPath = computed(() => safeApiPath(reportLinks.value.result));
const reportDownloadPath = computed(() => safeApiPath(reportLinks.value.download));
const canDownloadReport = computed(() => !!reportDownloadPath.value
    || (result.value.downloadAvailable === true && !!reportJobId.value));

const REPORT_STATE_KEYS: Record<string, string> = {
    RUNNING: 'ADMINCONSOLE.DIAGNOSTICS.RUNS.REPORT_STATE_RUNNING',
    FINISHED: 'ADMINCONSOLE.DIAGNOSTICS.RUNS.REPORT_STATE_FINISHED',
    FAILED: 'ADMINCONSOLE.DIAGNOSTICS.RUNS.REPORT_STATE_FAILED',
    CANCELLED: 'ADMINCONSOLE.DIAGNOSTICS.RUNS.REPORT_STATE_CANCELLED',
    EXPIRED: 'ADMINCONSOLE.DIAGNOSTICS.RUNS.REPORT_STATE_EXPIRED',
    UNAVAILABLE: 'ADMINCONSOLE.DIAGNOSTICS.RUNS.REPORT_STATE_UNAVAILABLE'
};

function reportStateLabel(state: unknown): string {
    const normalized = typeof state === 'string' ? state.trim().toUpperCase() : '';
    const key = REPORT_STATE_KEYS[normalized];
    return key && i18n.has(key) ? i18n.t(key) : String(state ?? '');
}

async function downloadReport(): Promise<void> {
    downloadError.value = '';
    const diagnostics = (ctx as unknown as {
        diagnostics?: { downloadReport?: (jobId: string) => Promise<string> };
    }).diagnostics;
    if (diagnostics && typeof diagnostics.downloadReport === 'function' && reportJobId.value) {
        try {
            await diagnostics.downloadReport(reportJobId.value);
            return;
        } catch (error) {
            downloadError.value = diagnosticErrorKey(error);
            return;
        }
    }
    const fileDownload = (ctx as unknown as {
        fileDownload?: { download?: (url: string, filename?: string) => Promise<string> };
    }).fileDownload;
    if (fileDownload && typeof fileDownload.download === 'function' && reportDownloadPath.value) {
        try {
            await fileDownload.download(reportDownloadPath.value, 'eblocker-diagnostics-report.zip');
            return;
        } catch (error) {
            downloadError.value = diagnosticErrorKey(error);
            return;
        }
    }
    downloadError.value = 'ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_DOWNLOAD_UNAVAILABLE';
}

async function openResultLink(kind: string, labelKey: string, path: string | null): Promise<void> {
    if (!path || linkLoading.value) {
        return;
    }
    linkError.value = '';
    linkOutput.value = null;
    const api = (ctx as unknown as {
        api?: { get?: <T>(url: string, config?: { timeoutMs?: number }) => Promise<{ data?: T }> };
    }).api;
    if (!api || typeof api.get !== 'function') {
        linkError.value = 'ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_LINK_UNAVAILABLE';
        return;
    }
    linkLoading.value = kind;
    try {
        const response = await api.get<unknown>(path, { timeoutMs: 15000 });
        const data = response ? response.data : null;
        let text: string;
        if (typeof data === 'string') {
            text = data;
        } else if (data === null || data === undefined) {
            text = '';
        } else {
            try {
                text = JSON.stringify(data, null, 2);
            } catch (e) {
                text = String(data);
            }
        }
        if (text.length > MAX_RESULT_LINK_CHARS) {
            text = text.slice(0, MAX_RESULT_LINK_CHARS);
        }
        linkOutput.value = { kind, label: i18n.t(labelKey), text };
    } catch (error) {
        linkError.value = diagnosticErrorKey(error);
    } finally {
        linkLoading.value = null;
    }
}

const isRecording = computed(() => props.run.resultType === 'RECORDING_METADATA'
    || props.run.resultType === 'COUNTERS'
    || typeof result.value.recordingActive === 'boolean'
    || typeof result.value.state === 'string' && (result.value.state === 'recording' || result.value.state === 'stopped')
    && (typeof result.value.deviceId === 'string' || typeof result.value.recordingId === 'string'
        || typeof result.value.timeLimitSeconds === 'number' || typeof result.value.enabled === 'boolean'));

const recordingFields = computed<Array<{ labelKey: string; value: string }>>(() => {
    const r = result.value;
    const fields: Array<{ labelKey: string; value: string }> = [];
    if (typeof r.state === 'string') {
        fields.push({
            labelKey: 'ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_REC_STATE',
            value: r.state === 'recording'
                ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_REC_STATE_RECORDING')
                : r.state === 'stopped'
                    ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_REC_STATE_STOPPED')
                    : r.state
        });
    }
    if (typeof r.deviceId === 'string' && r.deviceId.length > 0) {
        fields.push({
            labelKey: 'ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_REC_DEVICE',
            value: doctorDeviceLabel(props.devices || [], r.deviceId, i18n)
        });
    }
    if (typeof r.timeLimitSeconds === 'number' || typeof r.sizeLimitMb === 'number') {
        const minutes = typeof r.timeLimitSeconds === 'number' ? Math.round(r.timeLimitSeconds / 60) : null;
        const size = typeof r.sizeLimitMb === 'number' ? r.sizeLimitMb : null;
        fields.push({
            labelKey: 'ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_REC_LIMITS',
            value: i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_REC_LIMITS_VALUE', {
                minutes: minutes !== null ? minutes : '—',
                size: size !== null ? size : '—'
            })
        });
    }
    if (typeof r.stopReason === 'string') {
        const key = diagnosticStopReasonKey(r.stopReason);
        fields.push({
            labelKey: 'ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_REC_REASON_LABEL',
            value: key ? i18n.t(key) : r.stopReason
        });
    }
    if (typeof r.limitReason === 'string') {
        fields.push({
            labelKey: 'ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_REC_LIMIT_REASON',
            value: i18n.t(r.limitReason === 'size'
                ? 'ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_REC_LIMIT_REASON_SIZE'
                : 'ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_REC_LIMIT_REASON_TIME')
        });
    }
    if (typeof r.stoppedAt === 'string') {
        fields.push({
            labelKey: 'ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_REC_STOPPED_AT',
            value: formatDiagnosticDateTime(r.stoppedAt, locale.value)
        });
    }
    return fields;
});

const deviceAnalysisSummaryFields = computed<Array<{ key: string; value: string }>>(() => {
    if (!isDeviceAnalysis.value) {
        return [];
    }
    const r = result.value;
    const fields: Array<{ key: string; value: string }> = [];
    if (typeof r.eventCount === 'number') {
        fields.push({
            key: 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SUMMARY.EVENTS',
            value: String(r.eventCount)
        });
    }
    if (typeof r.dropped === 'number') {
        fields.push({
            key: 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SUMMARY.DROPPED',
            value: String(r.dropped)
        });
    }
    if (typeof r.markerCount === 'number') {
        fields.push({
            key: 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.MARKER.TITLE',
            value: String(r.markerCount)
        });
    }
    if (typeof r.preRollEventCount === 'number') {
        fields.push({
            key: 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SUMMARY.PRE_ROLL_EVENTS',
            value: String(r.preRollEventCount)
        });
    }
    if (typeof r.preRollDropped === 'number') {
        fields.push({
            key: 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SUMMARY.PRE_ROLL_DROPPED',
            value: String(r.preRollDropped)
        });
    }
    return fields;
});

const deviceAnalysisPreRoll = computed<{ supported: boolean; key: string; params: Record<string, unknown> } | null>(() => {
    if (!isDeviceAnalysis.value || !hasResult.value) {
        return null;
    }
    const r = result.value;
    const supported = r.preRollSupported !== false;
    const seconds = typeof r.preRollSeconds === 'number' && r.preRollSeconds > 0 ? r.preRollSeconds : 120;
    const maxEvents = typeof r.preRollMaxEvents === 'number' && r.preRollMaxEvents > 0 ? r.preRollMaxEvents : 500;
    const events = typeof r.preRollEventCount === 'number' ? r.preRollEventCount : 0;
    const dropped = typeof r.preRollDropped === 'number' ? r.preRollDropped : 0;
    return {
        supported,
        key: supported
            ? 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.PRE_ROLL_SUMMARY_NOTE'
            : 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.PRE_ROLL_NOT_SUPPORTED',
        params: { seconds, maxEvents, events, dropped }
    };
});

const genericResult = computed<Record<string, unknown> | null>(() => {
    if (outputKind.value || diagnoses.value.length > 0 || systemInfo.value || isReport.value || isRecording.value
        || isDeviceAnalysis.value || isTorProbe.value) {
        return null;
    }
    if (!hasResult.value || Object.keys(result.value).length === 0) {
        return null;
    }
    return result.value;
});

const genericJson = computed(() => {
    if (!genericResult.value) {
        return '';
    }
    try {
        return JSON.stringify(genericResult.value, null, 2);
    } catch (e) {
        return String(genericResult.value);
    }
});

function openManualRecording(): void {
    if (ctx.router && typeof ctx.router.goToState === 'function') {
        // Registered state name in states.ts (exact-match lookup): 'manualrecording'.
        ctx.router.goToState('manualrecording');
    }
}

function openSslFails(): void {
    if (ctx.router && typeof ctx.router.goToState === 'function') {
        ctx.router.goToState('sslfails');
    }
}

function openPersonalFirewall(): void {
    if (!ctx.router || typeof ctx.router.goToState !== 'function') {
        return;
    }
    const deviceId = props.run.deviceId || (typeof result.value.deviceId === 'string' ? result.value.deviceId : undefined);
    if (deviceId) {
        ctx.router.goToState('devicedetails', {
            initialTab: 'personalFirewall',
            query: { deviceId, tab: 'personalFirewall' }
        });
    } else {
        ctx.router.goToState('devices');
    }
}

function openSystem(): void {
    if (ctx.router && typeof ctx.router.goToState === 'function') {
        ctx.router.goToState('developer', { query: { tab: 'statistics', view: 'system' } });
    }
}

const resultVisible = computed(() => {
    if (props.hideResult === true) {
        return false;
    }
    if (props.showResultToggle === true) {
        return props.resultOpen === true;
    }
    return true;
});
</script>

<template>
    <article
        class="config-frame doctor-run-card"
        :class="[{ 'is-active': isActive, 'is-terminal': !isActive, 'is-compact': props.compact === true }, 'doctor-run-state-' + String(props.run.state).toLowerCase()]"
        :data-run-id="props.run.id"
        :data-run-tool="props.run.tool"
        :data-run-state="props.run.state"
    >
        <header class="doctor-run-header">
            <div class="doctor-run-title">
                <h4>{{ toolName }}</h4>
                <span class="doctor-badge doctor-run-state-badge" data-run-state-badge>{{ stateLabel }}</span>
                <span v-if="props.run.runsUntilDisabled" class="doctor-badge doctor-badge-warning">
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.RUNS_UNTIL_DISABLED') }}
                </span>
            </div>
            <div class="doctor-run-meta">
                <span data-run-device>{{ deviceLabel }}</span>
                <span v-if="startedAtText" data-run-started>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.STARTED_AT', { time: startedAtText }) }}</span>
                <span v-else-if="createdAtText" data-run-created>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.REQUESTED_AT', { time: createdAtText }) }}</span>
            </div>
        </header>

        <p v-if="isPreparing" class="settings-info-text doctor-run-preparing" role="note" data-run-preparing>
            {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.PREPARING_BANNER') }}
        </p>

        <div v-if="isActive" class="doctor-run-timing">
            <span class="doctor-run-countdown" aria-hidden="true" data-run-countdown>
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.COUNTDOWN', { time: countdownText }) }}
            </span>
            <span class="settings-statistics-sr-only" data-run-ends-at>
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.COUNTDOWN_ARIA', { time: endsAtTime }) }}
            </span>
            <span v-if="props.run.endsAt" class="doctor-run-ends-text">
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.ENDS_AT', { time: endsAtTime }) }}
            </span>
            <span v-if="props.run.progress && isPreparing" class="doctor-run-progress" data-run-progress>
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.PREPARING_PROGRESS', {
                    events: props.run.progress.events || 0,
                    dropped: props.run.progress.dropped || 0
                }) }}
            </span>
            <span v-else-if="props.run.progress" class="doctor-run-progress" data-run-progress>
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.PROGRESS') }}:
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.PROGRESS_EVENTS', { events: props.run.progress.events || 0 }) }}
                <template v-if="(props.run.progress.dropped || 0) > 0">
                    · {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.PROGRESS_DROPPED', { dropped: props.run.progress.dropped }) }}
                </template>
            </span>
        </div>
        <div v-else class="doctor-run-timing doctor-run-retention">
            <span v-if="finishedAtText" data-run-finished>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.FINISHED_AT', { time: finishedAtText }) }}</span>
            <span v-if="expiresAtText" data-run-expires>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.EXPIRES_AT', { time: expiresAtText }) }}</span>
            <span v-if="props.run.progress && ((props.run.progress.events || 0) > 0 || (props.run.progress.dropped || 0) > 0)" data-run-progress>
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.PROGRESS') }}:
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.PROGRESS_EVENTS', { events: props.run.progress.events || 0 }) }}
                <template v-if="(props.run.progress.dropped || 0) > 0">
                    · {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.PROGRESS_DROPPED', { dropped: props.run.progress.dropped }) }}
                </template>
            </span>
        </div>

        <p v-if="originLabel" class="doctor-run-origin" data-run-origin>
            {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.ORIGIN', { origin: originLabel }) }}
            <button
                v-if="originUrl && !isActive"
                type="button"
                class="settings-orange-link doctor-run-return-link"
                data-run-return
                @click="emit('return', props.run)"
            >
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.BACK_TO_ORIGIN', { origin: originLabel }) }}
            </button>
        </p>

        <div
            v-for="banner in banners"
            :key="banner.key"
            class="doctor-run-banner"
            :class="'doctor-run-banner-' + banner.tone"
            :role="banner.tone === 'error' ? 'alert' : 'note'"
            :data-run-banner="banner.key"
        >
            {{ bannerText(banner) }}
        </div>

        <div v-if="props.actionError" class="settings-warning-banner doctor-run-action-error" role="alert" data-run-action-error>
            {{ i18n.t(props.actionError) }}
        </div>

        <p
            v-if="deviceAnalysisException"
            class="settings-info-text device-analysis-run-exception"
            role="status"
            data-run-exception
        >
            {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.BANNER_ACTIVE', {
                target: deviceAnalysisException.target,
                device: deviceLabel,
                time: deviceAnalysisExceptionEndsAt
            }) }}
        </p>

        <div v-if="isActive || hasResult || props.showResultToggle || isDeviceAnalysis" class="doctor-run-actions-row">
            <button
                v-if="isDeviceAnalysis"
                type="button"
                class="eb-button eb-button-primary"
                data-run-open-analysis
                @click="emit('openAnalysis', props.run.id)"
            >
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.OPEN') }}
            </button>
            <template v-if="isActive">
                <button
                    v-if="showEnd"
                    type="button"
                    class="eb-button eb-button-primary"
                    :disabled="props.pending !== null && props.pending !== undefined"
                    data-run-end
                    @click="emit('end', props.run)"
                >
                    {{ props.pending === 'end'
                        ? (isPf ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.STOPPING') : i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.ENDING'))
                        : endLabel }}
                </button>
                <button
                    v-if="showCancel"
                    type="button"
                    class="eb-button eb-button-secondary"
                    :disabled="props.pending !== null && props.pending !== undefined"
                    data-run-cancel
                    @click="emit('cancel', props.run)"
                >
                    {{ props.pending === 'cancel'
                        ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.CANCELLING')
                        : i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.CANCEL') }}
                </button>
            </template>
            <button
                v-if="props.showResultToggle"
                type="button"
                class="eb-button eb-button-secondary"
                :aria-expanded="resultVisible ? 'true' : 'false'"
                :aria-controls="'doctor-run-result-' + props.run.id"
                :data-run-result-toggle="props.run.id"
                @click="emit('toggle-result')"
            >
                {{ resultVisible
                    ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.HIDE_RESULT')
                    : i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.OPEN_RESULT') }}
            </button>
        </div>

        <section
            v-if="resultVisible && (hasResult || props.run.availability === 'placeholder' || !isActive)"
            :id="'doctor-run-result-' + props.run.id"
            class="doctor-run-result"
            data-run-result
        >
            <h5>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_TITLE') }}</h5>
            <p v-if="props.run.availability === 'placeholder'" class="settings-info-text" data-run-placeholder>
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_PLACEHOLDER') }}
            </p>
            <template v-else-if="outputKind">
                <p v-if="outputTarget" class="settings-info-text" data-run-output-target>
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_META_TARGET', { target: outputTarget }) }}
                </p>
                <p class="doctor-run-output-meta">
                    <span v-if="result.exitCode !== undefined && result.exitCode !== null">
                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_META_EXIT_CODE', { code: String(result.exitCode) }) }}
                    </span>
                    <span v-if="typeof result.durationMs === 'number'">
                        · {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_META_DURATION', { duration: result.durationMs }) }}
                    </span>
                    <span v-if="result.success === true" class="doctor-run-success">
                        · {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_META_SUCCESS') }}
                    </span>
                    <span v-else-if="result.success === false" class="doctor-run-failure">
                        · {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_META_FAILED') }}
                    </span>
                    <span v-if="result.timedOut === true">
                        · {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_META_TIMED_OUT') }}
                    </span>
                </p>
                <pre
                    v-if="outputText"
                    class="doctor-run-output"
                    tabindex="0"
                    role="log"
                    :aria-label="i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_OUTPUT_TITLE')"
                    data-run-output
                >{{ outputText }}</pre>
                <p v-else class="settings-info-text" data-run-no-output>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_NO_OUTPUT') }}</p>
            </template>

            <template v-else-if="diagnoses.length > 0">
                <ul class="doctor-run-diagnoses">
                    <li v-for="(entry, index) in diagnoses" :key="index" :data-run-diagnosis="String(entry.tag || '')">
                        <strong>{{ i18n.t('ADMINCONSOLE.DOCTOR.DIAGNOSIS.TABLE.SEVERITY.' + diagnosisSeverityKey(entry)) }}</strong>:
                        {{ diagnosisMessage(entry) }}
                    </li>
                </ul>
            </template>

            <template v-else-if="systemInfo">
                <dl class="doctor-run-dl">
                    <div v-if="systemInfo.capturedAt" class="doctor-run-dl-row">
                        <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_META_CAPTURED') }}</dt>
                        <dd>{{ formatDiagnosticDateTime(String(systemInfo.capturedAt), locale) }}</dd>
                    </div>
                    <div class="doctor-run-dl-row">
                        <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_SYSTEM_UPTIME') }}</dt>
                        <dd>{{ formatUptime(systemInfo.uptimeSeconds) }}</dd>
                    </div>
                    <div class="doctor-run-dl-row">
                        <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_SYSTEM_PROCESSORS') }}</dt>
                        <dd>{{ systemInfo.processors !== undefined ? String(systemInfo.processors) : '—' }}</dd>
                    </div>
                    <div class="doctor-run-dl-row">
                        <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_SYSTEM_MEMORY') }}</dt>
                        <dd>{{ formatBytes(systemInfo.memoryAvailableBytes) }} / {{ formatBytes(systemInfo.memoryTotalBytes) }}</dd>
                    </div>
                    <div class="doctor-run-dl-row">
                        <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_SYSTEM_DISK') }}</dt>
                        <dd>{{ formatBytes(systemInfo.diskUsableBytes) }} / {{ formatBytes(systemInfo.diskTotalBytes) }} ({{ String(systemInfo.diskPath || '/') }})</dd>
                    </div>
                    <div class="doctor-run-dl-row">
                        <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_SYSTEM_INTERFACES') }}</dt>
                        <dd>{{ interfacesCount() }}</dd>
                    </div>
                    <div class="doctor-run-dl-row">
                        <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_SYSTEM_ROUTES') }}</dt>
                        <dd>{{ routesCount() }}</dd>
                    </div>
                </dl>
                <div class="settings-inline-actions">
                    <button type="button" class="eb-button eb-button-secondary" data-run-open-system @click="openSystem">
                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_SYSTEM_LINK') }}
                    </button>
                </div>
            </template>

            <template v-else-if="isReport">
                <dl class="doctor-run-dl">
                    <div v-if="result.profile" class="doctor-run-dl-row">
                        <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_REPORT_PROFILE') }}</dt>
                        <dd>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.FORM_PROFILE_' + String(result.profile)) }}</dd>
                    </div>
                    <div v-if="result.state" class="doctor-run-dl-row">
                        <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_REPORT_STATE') }}</dt>
                        <dd data-run-report-state>{{ reportStateLabel(result.state) }}</dd>
                    </div>
                    <div v-if="result.jobId" class="doctor-run-dl-row">
                        <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_REPORT_JOB') }}</dt>
                        <dd>{{ String(result.jobId) }}</dd>
                    </div>
                    <div class="doctor-run-dl-row">
                        <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_REPORT_DOWNLOAD') }}</dt>
                        <dd>{{ result.downloadAvailable === true
                            ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_DR_DOWNLOAD_AVAILABLE')
                            : i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_DR_NO_DOWNLOAD') }}</dd>
                    </div>
                </dl>
                <p v-if="result.reportError" class="settings-field-error" role="alert">{{ String(result.reportError) }}</p>
                <div class="settings-inline-actions doctor-run-links">
                    <button
                        v-if="reportStatusPath"
                        type="button"
                        class="settings-orange-link doctor-run-link-button"
                        :disabled="linkLoading === 'report-status'"
                        data-run-link-status
                        @click="openResultLink('report-status', 'ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_STATUS', reportStatusPath)"
                    >
                        {{ linkLoading === 'report-status'
                            ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_LINK_LOADING')
                            : i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_STATUS') }}
                    </button>
                    <button
                        v-if="reportPreviewPath"
                        type="button"
                        class="settings-orange-link doctor-run-link-button"
                        :disabled="linkLoading === 'report-preview'"
                        data-run-link-preview
                        @click="openResultLink('report-preview', 'ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_PREVIEW', reportPreviewPath)"
                    >
                        {{ linkLoading === 'report-preview'
                            ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_LINK_LOADING')
                            : i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_PREVIEW') }}
                    </button>
                    <button
                        v-if="canDownloadReport"
                        type="button"
                        class="eb-button eb-button-primary"
                        :disabled="linkLoading !== null"
                        data-run-download
                        @click="downloadReport"
                    >
                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_DOWNLOAD') }}
                    </button>
                </div>
                <p v-if="downloadError" class="settings-field-error" role="alert" data-run-download-error>{{ i18n.t(downloadError) }}</p>
            </template>

            <template v-else-if="isRecording">
                <dl v-if="recordingFields.length > 0" class="doctor-run-dl">
                    <div v-for="field in recordingFields" :key="field.labelKey" class="doctor-run-dl-row">
                        <dt>{{ i18n.t(field.labelKey) }}</dt>
                        <dd>{{ field.value }}</dd>
                    </div>
                </dl>
                <div class="settings-inline-actions doctor-run-links">
                    <button
                        v-if="recordingStatusPath"
                        type="button"
                        class="settings-orange-link doctor-run-link-button"
                        :disabled="linkLoading === 'recording-status'"
                        data-run-link-status
                        @click="openResultLink('recording-status', 'ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_STATUS', recordingStatusPath)"
                    >
                        {{ linkLoading === 'recording-status'
                            ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_LINK_LOADING')
                            : i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_STATUS') }}
                    </button>
                    <button
                        v-if="recordingResultPath"
                        type="button"
                        class="settings-orange-link doctor-run-link-button"
                        :disabled="linkLoading === 'recording-result'"
                        data-run-link-result
                        @click="openResultLink('recording-result', 'ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_OPEN_LINK', recordingResultPath)"
                    >
                        {{ linkLoading === 'recording-result'
                            ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_LINK_LOADING')
                            : i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_OPEN_LINK') }}
                    </button>
                    <button
                        v-if="props.run.tool === 'MANUAL_RECORDING'"
                        type="button"
                        class="eb-button eb-button-secondary"
                        data-run-open-recording
                        @click="openManualRecording"
                    >
                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_MANAGE_RECORDING') }}
                    </button>
                    <button
                        v-if="props.run.tool === 'PF_DOMAIN_RECORDING'"
                        type="button"
                        class="eb-button eb-button-secondary"
                        data-run-open-pf
                        @click="openPersonalFirewall"
                    >
                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_MANAGE_PF') }}
                    </button>
                    <button
                        v-if="props.run.tool === 'SSL_ERROR_RECORDING'"
                        type="button"
                        class="eb-button eb-button-secondary"
                        data-run-open-ssl
                        @click="openSslFails"
                    >
                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_MANAGE_SSL') }}
                    </button>
                </div>
            </template>

            <template v-else-if="isDeviceAnalysis">
                <p
                    v-if="!isActive && !props.run.startedAt && props.run.state === 'COMPLETED'"
                    class="settings-info-text"
                    role="note"
                    data-run-device-analysis-ended-before-running
                >
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.BANNER_ENDED_BEFORE_RUNNING') }}
                </p>
                <dl v-if="deviceAnalysisSummaryFields.length > 0" class="doctor-run-dl">
                    <div v-for="field in deviceAnalysisSummaryFields" :key="field.key" class="doctor-run-dl-row">
                        <dt>{{ i18n.t(field.key) }}</dt>
                        <dd data-run-device-analysis-field>{{ field.value }}</dd>
                    </div>
                </dl>
                <p
                    v-if="deviceAnalysisPreRoll"
                    class="settings-info-text"
                    role="note"
                    :data-run-device-analysis-preroll="deviceAnalysisPreRoll.supported ? 'supported' : 'unsupported'"
                >
                    {{ i18n.t(deviceAnalysisPreRoll.key, deviceAnalysisPreRoll.params) }}
                </p>
                <p v-if="!hasResult" class="settings-info-text" data-run-device-analysis-pending>
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.TIMELINE_PENDING') }}
                </p>
            </template>

            <template v-else-if="isTorProbe">
                <TorProbeResult
                    :result="result"
                    :run-state="props.run.state"
                    :result-links="props.run.resultLinks"
                />
            </template>

            <template v-else-if="genericJson">
                <pre class="doctor-run-output" tabindex="0" role="log" data-run-generic-result>{{ genericJson }}</pre>
            </template>

            <p v-else-if="hasResult" class="settings-info-text" data-run-result-empty>
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_NONE') }}
            </p>

            <p v-if="linkError" class="settings-field-error" role="alert" data-run-link-error>{{ i18n.t(linkError) }}</p>
            <div v-if="linkOutput" class="doctor-run-link-output" data-run-link-output>
                <h6>{{ linkOutput.label }}</h6>
                <pre class="doctor-run-output" tabindex="0" role="log">{{ linkOutput.text || i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_NO_OUTPUT') }}</pre>
            </div>
        </section>

        <p v-if="props.run.error && props.run.state !== 'FAILED' && props.run.state !== 'INTERRUPTED'" class="settings-field-error" role="alert">
            {{ i18n.t(diagnosticBackendErrorKeyToUi(props.run.error)) }}
        </p>
    </article>
</template>
