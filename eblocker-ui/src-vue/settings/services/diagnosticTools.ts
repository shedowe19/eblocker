import { ApiError, type ApiResponse } from '../../shared/api/http';
import type { AdminApiClient } from './AdminApi';
import type { Logger } from '../logger';
import { isValidDeveloperHost, isValidDnsQueryName } from './developer';
import { createDefaultAnalysisContext, type AnalysisContext } from './analysisContext';

export const DIAGNOSTIC_TOOLS_BASE_PATH = '/api/adminconsole/diagnostic-tools';
export const DIAGNOSTIC_TOOLS_PATH = DIAGNOSTIC_TOOLS_BASE_PATH + '/tools';
export const DIAGNOSTIC_RUNS_PATH = DIAGNOSTIC_TOOLS_BASE_PATH + '/runs';
export const SSL_ERROR_RECORDING_PATH = '/api/adminconsole/ssl/errors/recording';

export const DIAGNOSTIC_TOOL_IDS = [
    'DOCTOR_DIAGNOSIS',
    'PING',
    'TRACEROUTE',
    'DNS_QUERY',
    'SYSTEM_INFO',
    'DIAGNOSTICS_REPORT',
    'MANUAL_RECORDING',
    'PF_DOMAIN_RECORDING',
    'SSL_ERROR_RECORDING',
    'TOR_PROBE',
    'DEVICE_ANALYSIS'
] as const;
export type DiagnosticToolId = typeof DIAGNOSTIC_TOOL_IDS[number];

export const DIAGNOSTIC_RUN_STATES = [
    'PENDING',
    'RUNNING',
    'COMPLETED',
    'FAILED',
    'CANCELLED',
    'EXPIRED',
    'INTERRUPTED'
] as const;
export type DiagnosticRunState = typeof DIAGNOSTIC_RUN_STATES[number];

export const DIAGNOSTIC_ACTIVE_STATES: DiagnosticRunState[] = ['PENDING', 'RUNNING'];
export const DIAGNOSTIC_DNS_QUERY_TYPES = ['A', 'AAAA', 'CNAME', 'MX', 'TXT', 'NS'] as const;
export const DIAGNOSTIC_REPORT_PROFILES = ['SHORT', 'SUPPORT', 'DETAIL'] as const;

export const MANUAL_RECORDING_DURATION_OPTIONS = [300, 600, 900, 1200, 1800] as const;
export const MANUAL_RECORDING_SIZE_OPTIONS = [50, 100, 200, 500, 1024] as const;
export const MANUAL_RECORDING_MAX_SIZE_MB = 1024;
export const MANUAL_RECORDING_MIN_SIZE_MB = 1;

export const DIAGNOSTIC_POLL_INTERVAL_MS = 2000;
export const DEVICE_ANALYSIS_DURATION_OPTIONS = [300, 600, 900, 1800] as const;
export const DEVICE_ANALYSIS_DEFAULT_DURATION_SECONDS = 600;
export const DEVICE_ANALYSIS_EXCEPTION_DURATION_OPTIONS = [60, 300, 600, 900] as const;
export const DEVICE_ANALYSIS_EXCEPTION_DEFAULT_DURATION_SECONDS = 300;
export const DEVICE_ANALYSIS_EXCEPTION_MAX_DURATION_SECONDS = 1800;
export const DEVICE_ANALYSIS_MAX_DOWNLOAD_BYTES = 8 * 1024 * 1024;
export const DEVICE_ANALYSIS_STAGES = [
    'DNS_QUERY',
    'DNS_CNAME',
    'DNS_ANSWER',
    'FILTER_DECISION',
    'CONNECT_TCP',
    'TLS_HANDSHAKE',
    'QUIC',
    'ABORT',
    'TOR',
    'PLAYBACK_MARKER',
    'EXCEPTION',
    'SYSTEM'
] as const;
export type DeviceAnalysisStage = typeof DEVICE_ANALYSIS_STAGES[number];

export interface DiagnosticToolDescriptor {
    id: string;
    nameKey?: string;
    descriptionKey?: string;
    deviceRequired?: boolean;
    contextFields?: string[];
    gating?: string;
    maxDurationSeconds?: number;
    defaultDurationSeconds?: number;
    resultType?: string;
    cancelSupported?: boolean;
    endSupported?: boolean;
    abortSupported?: boolean;
    availability?: string;
    availabilityReason?: string | null;
    runsUntilDisabled?: boolean;
    paramFields?: string[];
    allowedDurationsSeconds?: number[];
    preRollSeconds?: number | null;
    preRollMaxEvents?: number | null;
    preRollSupported?: boolean | null;
    preRollReason?: string | null;
    privacyNoteKey?: string | null;
    notRecordedNoteKey?: string | null;
    visibilityNoteKey?: string | null;
    retentionNoteKey?: string | null;
    exceptionSupported?: boolean | null;
    exceptionDefaultDurationSeconds?: number | null;
    exceptionMaxDurationSeconds?: number | null;
    exceptionDurationsSeconds?: number[];
    exceptionLayers?: string[];
    exceptionDeferredLayers?: string[];
}

export interface DiagnosticRunProgress {
    events?: number;
    dropped?: number;
}

export interface DiagnosticContextEcho {
    from?: string;
    to?: string;
    compareFrom?: string | null;
    compareTo?: string | null;
    bucketSeconds?: number;
    timezone?: string;
    deviceId?: string | null;
    captureStart?: string;
    bootTime?: string;
    scope?: string;
}

export interface DiagnosticRunOrigin {
    view?: string;
    url?: string;
}

export interface DiagnosticRun {
    id: string;
    tool: string;
    state: DiagnosticRunState;
    deviceId?: string | null;
    createdAt?: string | null;
    startedAt?: string | null;
    endsAt?: string | null;
    maxDuration?: number;
    finishedAt?: string | null;
    progress?: DiagnosticRunProgress;
    context?: DiagnosticContextEcho | null;
    origin?: DiagnosticRunOrigin | null;
    expiresAt?: string | null;
    error?: string | null;
    result?: Record<string, unknown> | null;
    toolNameKey?: string;
    toolDescriptionKey?: string;
    resultType?: string;
    availability?: string;
    availabilityReason?: string | null;
    endSupported?: boolean;
    cancelSupported?: boolean;
    abortSupported?: boolean;
    runsUntilDisabled?: boolean;
    resultAvailable?: boolean;
    resultLinks?: Record<string, string> | null;
    exception?: DeviceAnalysisException | null;
    referenceMarkerId?: string | null;
}

export interface DiagnosticRunMarker {
    id: string;
    at?: string | null;
    label?: string | null;
    createdAt?: string | null;
    reference?: boolean | null;
}

export interface DiagnosticMarkersResponse {
    run?: DiagnosticRun | null;
    markers?: DiagnosticRunMarker[];
}

export interface DeviceAnalysisException {
    id: string;
    runId?: string;
    deviceId?: string | null;
    target: string;
    eventSeq?: number | null;
    createdAt?: string | null;
    requestedDurationSeconds?: number | null;
    durationSeconds?: number | null;
    endsAt?: string | null;
    status?: 'ACTIVE' | 'ENDED' | 'EXPIRED' | string;
    endedAt?: string | null;
    endReason?: string | null;
}

export interface DeviceAnalysisExceptionResponse {
    run?: DiagnosticRun | null;
    exception?: DeviceAnalysisException | null;
    deviceName?: string | null;
}

export interface DeviceAnalysisSource {
    stage?: string | null;
    status?: 'measured' | 'missing' | string;
    reason?: string | null;
    availability?: string | null;
    count?: number | null;
}

export interface DeviceAnalysisAvailability {
    stage?: string | null;
    availability?: string | null;
    count?: number | null;
}

export interface DeviceAnalysisResolver {
    id?: string | null;
    proto?: string | null;
}

export interface DeviceAnalysisRule {
    type?: string | null;
    ruleId?: string | null;
    listId?: number | string | null;
    listName?: string | null;
    profileId?: number | string | null;
}

export interface DeviceAnalysisRuleResolution {
    type?: string | null;
    ruleId?: string | null;
    listId?: number | string | null;
    profileId?: number | string | null;
    listName?: string | null;
    listNameSource?: string | null;
    listExists?: boolean | null;
    listEnabled?: boolean | null;
    listLoaded?: boolean | null;
    ruleExists?: boolean | null;
    ruleVerification?: string | null;
    removed?: boolean | null;
    removedKind?: string | null;
    removedLabelKey?: string | null;
}

export interface DeviceAnalysisEvent {
    v?: number;
    seq: number;
    ts?: string | null;
    runId?: string | null;
    deviceId?: string | null;
    stage: string;
    domain?: string | null;
    qtype?: string | null;
    cname?: string | null;
    resolver?: DeviceAnalysisResolver | null;
    ipVersion?: number | null;
    answers?: string[] | null;
    port?: number | null;
    transport?: string | null;
    latencyMs?: number | null;
    decision?: string | null;
    rule?: DeviceAnalysisRule | null;
    source?: string | null;
    availability?: string | null;
    ruleResolution?: DeviceAnalysisRuleResolution | null;
}

export interface DeviceAnalysisCnameEntry {
    eventSeq?: number;
    ts?: string | null;
    from?: string | null;
    to?: string | null;
}

export interface DeviceAnalysisAnswerEntry {
    eventSeq?: number;
    ts?: string | null;
    ipVersion?: number | null;
    answers?: string[] | null;
    resolver?: DeviceAnalysisResolver | null;
}

export interface DeviceAnalysisConnectionEntry {
    eventSeq?: number;
    ts?: string | null;
    port?: number | null;
    transport?: string | null;
}

export interface DeviceAnalysisOperationGroup {
    kind: 'operation';
    id?: string | null;
    deviceId?: string | null;
    domain?: string | null;
    startedAt?: string | null;
    endedAt?: string | null;
    startSeq?: number | null;
    endSeq?: number | null;
    eventCount?: number | null;
    stageCounts?: Record<string, number>;
    cnameChain?: DeviceAnalysisCnameEntry[];
    answers?: DeviceAnalysisAnswerEntry[];
    connections?: DeviceAnalysisConnectionEntry[];
    events?: DeviceAnalysisEvent[];
}

export interface DeviceAnalysisStandaloneEntry {
    kind: 'event';
    seq?: number | null;
    event: DeviceAnalysisEvent;
}

export type DeviceAnalysisTimelineEntry = DeviceAnalysisOperationGroup | DeviceAnalysisStandaloneEntry;

export interface DeviceAnalysisIssue {
    seq?: number | null;
    ts?: string | null;
    stage?: string | null;
    domain?: string | null;
    decision?: string | null;
    source?: string | null;
}

export interface DeviceAnalysisSummary {
    runId?: string;
    state?: string | null;
    deviceId?: string | null;
    eventCount?: number;
    dropped?: number;
    countsByStage?: Record<string, number>;
    sources?: DeviceAnalysisSource[];
    availability?: DeviceAnalysisAvailability[];
    markers?: DiagnosticRunMarker[];
    referenceMarkerId?: string | null;
    referenceMarker?: DiagnosticRunMarker | null;
    exception?: DeviceAnalysisException | null;
    firstErrorAfterMarker?: DeviceAnalysisIssue | null;
    firstBlockAfterMarker?: DeviceAnalysisIssue | null;
    firstIssueAfterMarker?: DeviceAnalysisIssue | null;
    noMeasurement?: boolean;
    noMeasurementKey?: string | null;
    preRollSupported?: boolean | null;
    preRollReason?: string | null;
    preRollSeconds?: number | null;
    preRollMaxEvents?: number | null;
    preRollEventCount?: number | null;
    preRollDropped?: number | null;
    generatedAt?: string | null;
    expiresAt?: string | null;
}

export interface DeviceAnalysisTimelineResponse {
    runId?: string;
    tool?: string;
    state?: string | null;
    deviceId?: string | null;
    startedAt?: string | null;
    endsAt?: string | null;
    finishedAt?: string | null;
    context?: DiagnosticContextEcho | null;
    progress?: DiagnosticRunProgress | null;
    exception?: DeviceAnalysisException | null;
    markers?: DiagnosticRunMarker[];
    referenceMarkerId?: string | null;
    summary?: DeviceAnalysisSummary | null;
    availability?: DeviceAnalysisAvailability[];
    dropped?: number;
    proximityMs?: number;
    timeline?: DeviceAnalysisTimelineEntry[];
    groups?: DeviceAnalysisOperationGroup[];
    generatedAt?: string | null;
}

export interface DeviceAnalysisComparisonMetric {
    before?: Record<string, unknown>;
    during?: Record<string, unknown>;
    delta?: Record<string, unknown>;
    insufficientData?: boolean;
    status?: string;
    reason?: string | null;
    textKey?: string | null;
}

export interface DeviceAnalysisComparisonResponse {
    runId?: string;
    available?: boolean;
    reason?: string | null;
    reasonKey?: string | null;
    split?: {
        source?: string | null;
        at?: string | null;
        exceptionId?: string | null;
        markerId?: string | null;
    } | null;
    before?: { from?: string | null; to?: string | null } | null;
    during?: { from?: string | null; to?: string | null } | null;
    metrics?: Record<string, DeviceAnalysisComparisonMetric>;
    insufficientData?: boolean;
    insufficientDataKey?: string | null;
    missing?: Array<{ stage?: string | null; status?: string | null; reason?: string | null; textKey?: string | null }>;
    dropped?: number;
    sources?: DeviceAnalysisSource[];
    descriptiveOnly?: boolean;
    caveatKey?: string | null;
    referenceMarker?: DiagnosticRunMarker | null;
    exception?: DeviceAnalysisException | null;
    generatedAt?: string | null;
}

export interface DiagnosticRunsResponse {
    active?: DiagnosticRun[];
    recent?: DiagnosticRun[];
}

export interface DiagnosticRunConflict {
    error: string;
    activeRunId?: string | null;
    reason?: string | null;
}

export interface DiagnosticRunOriginRequest {
    view: string;
    url?: string;
}

export interface StartDiagnosticRunRequest {
    tool: string;
    deviceId?: string;
    params?: Record<string, string | number | boolean>;
    origin?: DiagnosticRunOriginRequest;
}

export interface DiagnosticUserActionError {
    key: string;
    backendKey: string;
    status?: number;
    conflict?: DiagnosticRunConflict;
    activeRunId?: string | null;
}

export function isDiagnosticActiveState(state: unknown): boolean {
    return typeof state === 'string' && DIAGNOSTIC_ACTIVE_STATES.includes(state as DiagnosticRunState);
}

export function isPlaceholderDescriptor(descriptor: DiagnosticToolDescriptor | null | undefined): boolean {
    return !!descriptor && descriptor.availability === 'placeholder';
}

export function camelToScreamingSnake(value: string): string {
    return value
        .replace(/([a-z0-9])([A-Z])/g, '$1_$2')
        .replace(/[^A-Za-z0-9]+/g, '_')
        .replace(/^_+|_+$/g, '')
        .toUpperCase();
}

/*
 * Maps a backend descriptor key (adminconsole.diagnostics.tools.ping.name) to
 * the UI locale key (ADMINCONSOLE.DIAGNOSTICS.TOOLS.PING.NAME).
 */
export function diagnosticToolLocaleKey(backendKey: string | undefined | null, toolId?: string): string {
    if (typeof backendKey === 'string' && backendKey.length > 0) {
        if (backendKey.startsWith('ADMINCONSOLE.')) {
            return backendKey;
        }
        const match = /^adminconsole\.diagnostics\.tools\.([A-Za-z0-9]+)\.([A-Za-z0-9]+)$/.exec(backendKey.trim());
        if (match) {
            return 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.' + camelToScreamingSnake(match[1])
                + '.' + camelToScreamingSnake(match[2]);
        }
        const fallback = /^adminconsole\.diagnostics\.([A-Za-z0-9._]+)$/.exec(backendKey.trim());
        if (fallback) {
            return 'ADMINCONSOLE.DIAGNOSTICS.' + fallback[1]
                .split('.')
                .map((part) => camelToScreamingSnake(part))
                .join('.');
        }
    }
    const id = normalizeToolId(toolId || '');
    return 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.' + id + '.NAME';
}

export function diagnosticToolNameKey(descriptor: DiagnosticToolDescriptor): string {
    return diagnosticToolLocaleKey(descriptor.nameKey, descriptor.id);
}

export function diagnosticToolDescriptionKey(descriptor: DiagnosticToolDescriptor): string {
    if (descriptor.descriptionKey) {
        const mapped = diagnosticToolLocaleKey(descriptor.descriptionKey, descriptor.id);
        if (mapped.endsWith('.NAME')) {
            return mapped.slice(0, -'.NAME'.length) + '.DESCRIPTION';
        }
        return mapped;
    }
    return 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.' + normalizeToolId(descriptor.id) + '.DESCRIPTION';
}

export function normalizeToolId(value: unknown): string {
    if (typeof value !== 'string') {
        return '';
    }
    return camelToScreamingSnake(value.trim());
}

export function canonicalToolId(value: unknown): string {
    const normalized = normalizeToolId(value);
    return (DIAGNOSTIC_TOOL_IDS as readonly string[]).includes(normalized) ? normalized : '';
}

export function diagnosticToolName(tool: string): string {
    return normalizeToolId(tool);
}

export function diagnosticPlaceholderReasonKey(reason: string | null | undefined): string {
    const normalized = typeof reason === 'string' ? reason.trim().toUpperCase() : '';
    if (normalized === 'ISSUE_92_TOR_DOKTOR_PENDING') {
        return 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.PLACEHOLDER_REASON_ISSUE_92_TOR_DOKTOR_PENDING';
    }
    if (normalized === 'ISSUE_99_DEVICE_ANALYSIS_PENDING') {
        return 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.PLACEHOLDER_REASON_ISSUE_99_DEVICE_ANALYSIS_PENDING';
    }
    return 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.PLACEHOLDER_REASON_UNKNOWN';
}

export function diagnosticGatingLabelKey(gating: string | undefined): string {
    return gating === 'DEVELOPER_MODE'
        ? 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.GATING_DEVELOPER_MODE'
        : 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.GATING_EVERYONE';
}

/*
 * Maps backend device-analysis text keys (for example
 * adminconsole.diagnostics.deviceAnalysis.listRemoved) to the UI locale tree
 * (ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.LIST_REMOVED).
 */
export function diagnosticDeviceAnalysisTextKey(backendKey: string | null | undefined): string {
    const key = typeof backendKey === 'string' ? backendKey.trim() : '';
    const prefix = 'adminconsole.diagnostics.deviceAnalysis.';
    if (!key.startsWith(prefix) || key.length === prefix.length) {
        return '';
    }
    const rest = key.slice(prefix.length)
        .split('.')
        .filter((part) => part.length > 0)
        .map((part) => camelToScreamingSnake(part))
        .join('.');
    return rest ? 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.' + rest : '';
}

export function deviceAnalysisTextKey(backendKey: string | null | undefined, fallback: string): string {
    const mapped = diagnosticDeviceAnalysisTextKey(backendKey);
    return mapped || fallback;
}

export function deviceAnalysisNoteKey(backendKey: string | null | undefined, fallbackSuffix: string): string {
    if (typeof backendKey === 'string' && /^adminconsole\.diagnostics\.tools\.[A-Za-z0-9]+\.[A-Za-z0-9]+$/.test(backendKey.trim())) {
        return diagnosticToolLocaleKey(backendKey);
    }
    return 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.DEVICE_ANALYSIS.' + fallbackSuffix;
}

export function formatDiagnosticDuration(seconds: number | null | undefined): string {
    if (typeof seconds !== 'number' || !Number.isFinite(seconds) || seconds <= 0) {
        return '—';
    }
    const total = Math.round(seconds);
    const hours = Math.floor(total / 3600);
    const minutes = Math.floor((total % 3600) / 60);
    const rest = total % 60;
    if (hours > 0 && rest === 0 && minutes === 0) {
        return hours + ' h';
    }
    if (minutes > 0 && rest === 0) {
        return minutes + ' min';
    }
    if (minutes > 0) {
        return minutes + ' min ' + rest + ' s';
    }
    return total + ' s';
}

export function formatDiagnosticTime(iso: string | null | undefined, locale: 'en' | 'de' = 'en'): string {
    if (!iso) {
        return '';
    }
    const date = new Date(iso);
    if (Number.isNaN(date.getTime())) {
        return '';
    }
    try {
        return date.toLocaleTimeString(locale === 'de' ? 'de-DE' : 'en-US', {
            hour: '2-digit',
            minute: '2-digit',
            hour12: false
        });
    } catch (e) {
        return String(date.getHours()).padStart(2, '0') + ':' + String(date.getMinutes()).padStart(2, '0');
    }
}

export function formatDiagnosticDateTime(iso: string | null | undefined, locale: 'en' | 'de' = 'en'): string {
    if (!iso) {
        return '';
    }
    const date = new Date(iso);
    if (Number.isNaN(date.getTime())) {
        return '';
    }
    try {
        return date.toLocaleString(locale === 'de' ? 'de-DE' : 'en-US', {
            dateStyle: 'medium',
            timeStyle: 'medium'
        });
    } catch (e) {
        return date.toISOString();
    }
}

export function diagnosticRemainingSeconds(endsAt: string | null | undefined, nowMs: number): number {
    if (!endsAt) {
        return 0;
    }
    const end = Date.parse(endsAt);
    if (Number.isNaN(end)) {
        return 0;
    }
    return Math.max(0, Math.ceil((end - nowMs) / 1000));
}

export function formatDiagnosticCountdown(seconds: number): string {
    const safe = Math.max(0, Math.floor(seconds));
    const hours = Math.floor(safe / 3600);
    const minutes = Math.floor((safe % 3600) / 60);
    const rest = safe % 60;
    const mm = String(minutes).padStart(2, '0');
    const ss = String(rest).padStart(2, '0');
    return hours > 0 ? String(hours) + ':' + mm + ':' + ss : mm + ':' + ss;
}

export function isValidManualRecordingSizeLimit(value: unknown): boolean {
    const text = typeof value === 'number' ? String(value) : typeof value === 'string' ? value.trim() : '';
    if (!/^[0-9]+$/.test(text)) {
        return false;
    }
    const numeric = Number(text);
    return numeric >= MANUAL_RECORDING_MIN_SIZE_MB && numeric <= MANUAL_RECORDING_MAX_SIZE_MB;
}

export function isValidDiagnosticHost(host: unknown): boolean {
    return typeof host === 'string' && isValidDeveloperHost(host.trim());
}

export function isValidDiagnosticDnsName(name: unknown): boolean {
    return typeof name === 'string' && isValidDnsQueryName(name.trim());
}

/*
 * Builds the tool param object plus the inherited analysis context params
 * accepted by POST /runs. Tool-specific keys are only sent when the tool
 * descriptor declares them.
 */
export function buildDiagnosticStartParams(
    tool: string,
    context: AnalysisContext,
    toolParams: Record<string, string | number | boolean> = {}
): Record<string, string | number | boolean> {
    const params: Record<string, string | number | boolean> = {};
    const range = context.range || {};
    if (range.from && range.to) {
        params.from = range.from;
        params.to = range.to;
    } else {
        params.preset = range.preset || '1h';
    }
    params.compare = context.compare || 'previous';
    params.unit = context.unit || 'auto';
    Object.keys(toolParams).forEach((key) => {
        const value = toolParams[key];
        if (value !== undefined && value !== null && value !== '') {
            params[key] = value;
        }
    });
    return params;
}

export function diagnosticRunOrigin(view: string, url?: string): DiagnosticRunOriginRequest | undefined {
    if (!view) {
        return undefined;
    }
    const origin: DiagnosticRunOriginRequest = { view };
    if (url) {
        origin.url = url;
    }
    return origin;
}

export const DIAGNOSTIC_ERROR_PREFIX = 'ADMINCONSOLE.DIAGNOSTICS.ERRORS.';

const BACKEND_ERROR_SUFFIX: Record<string, string> = {
    'adminconsole.developer.error.inactive': 'INACTIVE',
    'adminconsole.diagnostics.error.invalidtool': 'INVALID_TOOL',
    'adminconsole.diagnostics.error.toolnotfound': 'TOOL_NOT_FOUND',
    'adminconsole.diagnostics.error.invalidparams': 'INVALID_PARAMS',
    'adminconsole.diagnostics.error.invalidorigin': 'INVALID_ORIGIN',
    'adminconsole.diagnostics.error.devicerequired': 'DEVICE_REQUIRED',
    'adminconsole.diagnostics.error.invaliddevice': 'INVALID_DEVICE',
    'adminconsole.diagnostics.error.invalidstate': 'INVALID_STATE',
    'adminconsole.diagnostics.error.notfound': 'NOT_FOUND',
    'adminconsole.diagnostics.error.conflictactivedevice': 'CONFLICT_ACTIVE_DEVICE',
    'adminconsole.diagnostics.error.conflictmaxconcurrent': 'CONFLICT_MAX_CONCURRENT',
    'adminconsole.diagnostics.error.conflictactivemanualrecording': 'CONFLICT_ACTIVE_MANUAL_RECORDING',
    'adminconsole.diagnostics.error.conflictactivediagnosticsreport': 'CONFLICT_ACTIVE_DIAGNOSTICS_REPORT',
    'adminconsole.diagnostics.error.conflictactivetorprobe': 'CONFLICT_ACTIVE_TOR_PROBE',
    'adminconsole.diagnostics.error.conflictactiveexception': 'CONFLICT_ACTIVE_EXCEPTION',
    'adminconsole.diagnostics.error.exceptionlimit': 'EXCEPTION_LIMIT',
    'adminconsole.diagnostics.error.invalidexception': 'INVALID_EXCEPTION',
    'adminconsole.diagnostics.error.invalidmarker': 'INVALID_MARKER',
    'adminconsole.diagnostics.error.markerlimit': 'MARKER_LIMIT',
    'adminconsole.diagnostics.error.timeout': 'TIMEOUT',
    'adminconsole.diagnostics.error.runfailed': 'RUN_FAILED',
    'adminconsole.diagnostics.error.interrupted': 'INTERRUPTED',
    'adminconsole.diagnostics.error.invalidrequest': 'INVALID_REQUEST',
    'adminconsole.diagnostics.error.invalidcontext': 'INVALID_CONTEXT',
    'adminconsole.diagnostics.error.rangeunavailable': 'RANGE_UNAVAILABLE',
    'adminconsole.diagnostics.error.bodytoolarge': 'BODY_TOO_LARGE',
    'adminconsole.diagnostics.abortunavailable': 'ABORT_UNAVAILABLE',
    'error.token.none': 'SESSION_EXPIRED',
    'error.token.invalid': 'SESSION_EXPIRED',
    'error.token.invalidcontext': 'SESSION_EXPIRED'
};

export function diagnosticBackendKey(error: unknown): string {
    if (error instanceof ApiError) {
        const data = error.data;
        if (typeof data === 'string') {
            return data.trim();
        }
        if (data && typeof data === 'object') {
            const record = data as Record<string, unknown>;
            if (typeof record.error === 'string') {
                return record.error.trim();
            }
            if (typeof record.key === 'string') {
                return record.key.trim();
            }
            if (typeof record.message === 'string') {
                return record.message.trim();
            }
        }
        return '';
    }
    if (typeof error === 'string') {
        return error.trim();
    }
    if (error && typeof error === 'object') {
        const record = error as Record<string, unknown>;
        if (typeof record.error === 'string') {
            return record.error.trim();
        }
    }
    return '';
}

export function diagnosticBackendErrorKeyToUi(backendKey: string | null | undefined): string {
    const key = typeof backendKey === 'string' ? backendKey.trim() : '';
    if (!key) {
        return DIAGNOSTIC_ERROR_PREFIX + 'UNKNOWN';
    }
    const upper = key.startsWith(DIAGNOSTIC_ERROR_PREFIX) ? key : undefined;
    if (upper) {
        return upper;
    }
    const suffix = BACKEND_ERROR_SUFFIX[key.toLowerCase()];
    if (suffix) {
        return DIAGNOSTIC_ERROR_PREFIX + suffix;
    }
    const last = key.split('.').pop() || '';
    const fallback = BACKEND_ERROR_SUFFIX['adminconsole.diagnostics.error.' + last.toLowerCase()];
    if (fallback) {
        return DIAGNOSTIC_ERROR_PREFIX + fallback;
    }
    return DIAGNOSTIC_ERROR_PREFIX + 'UNKNOWN';
}

export function diagnosticErrorKey(error: unknown): string {
    if (error instanceof ApiError) {
        if (error.statusText === 'aborted') {
            return DIAGNOSTIC_ERROR_PREFIX + 'NETWORK';
        }
        if (error.status === 0) {
            return DIAGNOSTIC_ERROR_PREFIX + 'NETWORK';
        }
        if (error.status === 401) {
            return DIAGNOSTIC_ERROR_PREFIX + 'SESSION_EXPIRED';
        }
        if (error.status === 403) {
            const backend = diagnosticBackendKey(error);
            if (!backend || backend.toLowerCase() === 'adminconsole.developer.error.inactive') {
                return DIAGNOSTIC_ERROR_PREFIX + 'INACTIVE';
            }
        }
    }
    return diagnosticBackendErrorKeyToUi(diagnosticBackendKey(error));
}

export function isDiagnosticAborted(error: unknown): boolean {
    if (error instanceof ApiError) {
        return error.status === 0 && error.statusText === 'aborted';
    }
    if (error && typeof error === 'object' && (error as { name?: string }).name === 'AbortError') {
        return true;
    }
    return false;
}

export function isDiagnosticInactiveError(error: unknown): boolean {
    if (error instanceof ApiError && error.status === 403) {
        const key = diagnosticBackendKey(error).toLowerCase();
        return key === '' || key === 'adminconsole.developer.error.inactive';
    }
    return diagnosticBackendKey(error).toLowerCase() === 'adminconsole.developer.error.inactive';
}

export function diagnosticConflict(error: unknown): DiagnosticRunConflict | undefined {
    if (!(error instanceof ApiError) || error.status !== 409) {
        return undefined;
    }
    if (error.data && typeof error.data === 'object' && !Array.isArray(error.data)) {
        const record = error.data as Record<string, unknown>;
        if (typeof record.error === 'string') {
            return {
                error: record.error,
                activeRunId: typeof record.activeRunId === 'string' ? record.activeRunId : null,
                reason: typeof record.reason === 'string' ? record.reason : null
            };
        }
    }
    const backend = diagnosticBackendKey(error);
    if (!backend) {
        return undefined;
    }
    let reason: string | null = null;
    const lowered = backend.toLowerCase();
    if (lowered.endsWith('conflictactivedevice')) {
        reason = 'device';
    } else if (lowered.endsWith('conflictactivemanualrecording')) {
        reason = 'manualRecording';
    } else if (lowered.endsWith('conflictactivediagnosticsreport')) {
        reason = 'diagnosticsReport';
    } else if (lowered.endsWith('conflictactivetorprobe')) {
        reason = 'torProbe';
    } else if (lowered.endsWith('conflictmaxconcurrent')) {
        reason = 'maxConcurrent';
    }
    return { error: backend, activeRunId: null, reason };
}

export function diagnosticActionError(error: unknown): DiagnosticUserActionError {
    const conflict = diagnosticConflict(error);
    const status = error instanceof ApiError ? error.status : undefined;
    const backendKey = diagnosticBackendKey(error);
    return {
        key: diagnosticErrorKey(error),
        backendKey,
        status,
        conflict,
        activeRunId: conflict ? conflict.activeRunId || null : null
    };
}

export function diagnosticConflictReasonKey(reason: string | null | undefined): string {
    const normalized = typeof reason === 'string' ? reason : '';
    if (normalized === 'device') {
        return 'ADMINCONSOLE.DIAGNOSTICS.ERRORS.CONFLICT_REASON_DEVICE';
    }
    if (normalized === 'manualRecording') {
        return 'ADMINCONSOLE.DIAGNOSTICS.ERRORS.CONFLICT_REASON_MANUAL_RECORDING';
    }
    if (normalized === 'diagnosticsReport') {
        return 'ADMINCONSOLE.DIAGNOSTICS.ERRORS.CONFLICT_REASON_DIAGNOSTICS_REPORT';
    }
    if (normalized === 'maxConcurrent') {
        return 'ADMINCONSOLE.DIAGNOSTICS.ERRORS.CONFLICT_REASON_MAX_CONCURRENT';
    }
    if (normalized === 'torProbe') {
        return 'ADMINCONSOLE.DIAGNOSTICS.ERRORS.CONFLICT_REASON_TOR_PROBE';
    }
    return 'ADMINCONSOLE.DIAGNOSTICS.ERRORS.UNKNOWN';
}

export function diagnosticRunStateKey(state: string | null | undefined): string {
    const normalized = typeof state === 'string' ? state.trim().toUpperCase() : '';
    if ((DIAGNOSTIC_RUN_STATES as readonly string[]).includes(normalized)) {
        return 'ADMINCONSOLE.DIAGNOSTICS.RUNS.STATE_' + normalized;
    }
    return 'ADMINCONSOLE.DIAGNOSTICS.RUNS.STATE_PENDING';
}

/*
 * DEVICE_ANALYSIS starts in PENDING while the short capture-arming handoff
 * runs; surface that as "Preparing" instead of the generic Pending label.
 */
export function isDeviceAnalysisPreparing(tool: string | null | undefined, state: string | null | undefined): boolean {
    return normalizeToolId(tool) === 'DEVICE_ANALYSIS'
        && typeof state === 'string'
        && state.trim().toUpperCase() === 'PENDING';
}

export function diagnosticRunStateKeyForTool(tool: string | null | undefined, state: string | null | undefined): string {
    if (isDeviceAnalysisPreparing(tool, state)) {
        return 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.STATE_PREPARING';
    }
    return diagnosticRunStateKey(state);
}

export function diagnosticStopReasonKey(reason: unknown): string {
    const normalized = typeof reason === 'string' ? reason.trim().toUpperCase() : '';
    if (normalized === 'END' || normalized === 'CANCEL' || normalized === 'EXPIRE'
        || normalized === 'INTERRUPT' || normalized === 'EXTERNAL' || normalized === 'LIMIT') {
        return 'ADMINCONSOLE.DIAGNOSTICS.RUNS.STOP_REASON_' + normalized;
    }
    return '';
}

export function diagnosticStopSkippedKey(reason: unknown): string {
    const normalized = typeof reason === 'string' ? reason.trim() : '';
    if (normalized === 'already_stopped') {
        return 'ADMINCONSOLE.DIAGNOSTICS.RUNS.STOP_SKIPPED_ALREADY_STOPPED';
    }
    if (normalized === 'ownership_mismatch') {
        return 'ADMINCONSOLE.DIAGNOSTICS.RUNS.STOP_SKIPPED_OWNERSHIP_MISMATCH';
    }
    if (normalized === 'ownership_unknown') {
        return 'ADMINCONSOLE.DIAGNOSTICS.RUNS.STOP_SKIPPED_OWNERSHIP_UNKNOWN';
    }
    if (normalized === 'stop_failed') {
        return 'ADMINCONSOLE.DIAGNOSTICS.RUNS.STOP_SKIPPED_STOP_FAILED';
    }
    return '';
}

export class DiagnosticToolsService {
    constructor(
        private readonly api: AdminApiClient,
        private readonly logger: Logger
    ) {}

    private getTimeout() {
        return { timeoutMs: 15000 };
    }

    getTools(): Promise<ApiResponse<DiagnosticToolDescriptor[]>> {
        return this.api.get<DiagnosticToolDescriptor[]>(DIAGNOSTIC_TOOLS_PATH, this.getTimeout()).catch((error) => {
            this.logger.warn('Unable to load diagnostic tools', diagnosticErrorKey(error));
            throw error;
        });
    }

    getRuns(options: { active?: boolean; limit?: number } = {}): Promise<ApiResponse<DiagnosticRunsResponse>> {
        const params = new URLSearchParams();
        if (options.active === true) {
            params.set('active', 'true');
        }
        if (options.limit !== undefined) {
            params.set('limit', String(options.limit));
        }
        const query = params.toString();
        const path = DIAGNOSTIC_RUNS_PATH + (query ? '?' + query : '');
        return this.api.get<DiagnosticRunsResponse>(path, this.getTimeout()).catch((error) => {
            if (!isDiagnosticAborted(error)) {
                this.logger.warn('Unable to load diagnostic runs', diagnosticErrorKey(error));
            }
            throw error;
        });
    }

    getRun(id: string): Promise<ApiResponse<DiagnosticRun>> {
        return this.api.get<DiagnosticRun>(DIAGNOSTIC_RUNS_PATH + '/' + encodeURIComponent(id), this.getTimeout());
    }

    startRun(request: StartDiagnosticRunRequest): Promise<ApiResponse<DiagnosticRun>> {
        return this.api.post<DiagnosticRun>(DIAGNOSTIC_RUNS_PATH, request, this.getTimeout());
    }

    endRun(id: string): Promise<ApiResponse<DiagnosticRun>> {
        return this.api.post<DiagnosticRun>(
            DIAGNOSTIC_RUNS_PATH + '/' + encodeURIComponent(id) + '/end',
            undefined,
            this.getTimeout()
        );
    }

    cancelRun(id: string): Promise<ApiResponse<DiagnosticRun>> {
        return this.api.post<DiagnosticRun>(
            DIAGNOSTIC_RUNS_PATH + '/' + encodeURIComponent(id) + '/cancel',
            undefined,
            this.getTimeout()
        );
    }

    returnRun(id: string): Promise<ApiResponse<DiagnosticRun>> {
        return this.api.post<DiagnosticRun>(
            DIAGNOSTIC_RUNS_PATH + '/' + encodeURIComponent(id) + '/return',
            undefined,
            this.getTimeout()
        );
    }

    deleteRun(id: string): Promise<ApiResponse<void>> {
        return this.api.delete<void>(
            DIAGNOSTIC_RUNS_PATH + '/' + encodeURIComponent(id),
            this.getTimeout()
        );
    }

    getDeviceAnalysisTimeline(id: string, proximityMs?: number): Promise<ApiResponse<DeviceAnalysisTimelineResponse>> {
        let path = DIAGNOSTIC_RUNS_PATH + '/' + encodeURIComponent(id) + '/timeline';
        if (typeof proximityMs === 'number' && Number.isFinite(proximityMs)) {
            path += '?proximityMs=' + encodeURIComponent(String(Math.round(proximityMs)));
        }
        return this.api.get<DeviceAnalysisTimelineResponse>(path, this.getTimeout());
    }

    getDeviceAnalysisSummary(id: string): Promise<ApiResponse<DeviceAnalysisSummary>> {
        return this.api.get<DeviceAnalysisSummary>(
            DIAGNOSTIC_RUNS_PATH + '/' + encodeURIComponent(id) + '/summary',
            this.getTimeout()
        );
    }

    getDeviceAnalysisComparison(
        id: string,
        options: { split?: 'auto' | 'exception' | 'marker'; beforeSeconds?: number } = {}
    ): Promise<ApiResponse<DeviceAnalysisComparisonResponse>> {
        const params = new URLSearchParams();
        if (options.split) {
            params.set('split', options.split);
        }
        if (typeof options.beforeSeconds === 'number' && Number.isFinite(options.beforeSeconds)) {
            params.set('beforeSeconds', String(Math.round(options.beforeSeconds)));
        }
        const query = params.toString();
        const path = DIAGNOSTIC_RUNS_PATH + '/' + encodeURIComponent(id) + '/comparison' + (query ? '?' + query : '');
        return this.api.get<DeviceAnalysisComparisonResponse>(path, this.getTimeout());
    }

    getMarkers(id: string): Promise<ApiResponse<DiagnosticMarkersResponse>> {
        return this.api.get<DiagnosticMarkersResponse>(
            DIAGNOSTIC_RUNS_PATH + '/' + encodeURIComponent(id) + '/markers',
            this.getTimeout()
        );
    }

    addMarker(id: string, request: { at?: string; label?: string } = {}): Promise<ApiResponse<DiagnosticMarkersResponse>> {
        const body: Record<string, string> = {};
        if (typeof request.at === 'string' && request.at.length > 0) {
            body.at = request.at;
        }
        if (typeof request.label === 'string' && request.label.length > 0) {
            body.label = request.label;
        }
        return this.api.post<DiagnosticMarkersResponse>(
            DIAGNOSTIC_RUNS_PATH + '/' + encodeURIComponent(id) + '/markers',
            body,
            this.getTimeout()
        );
    }

    renameMarker(id: string, markerId: string, label: string | null): Promise<ApiResponse<DiagnosticMarkersResponse>> {
        return this.api.post<DiagnosticMarkersResponse>(
            DIAGNOSTIC_RUNS_PATH + '/' + encodeURIComponent(id) + '/markers/' + encodeURIComponent(markerId) + '/rename',
            { label },
            this.getTimeout()
        );
    }

    removeMarker(id: string, markerId: string): Promise<ApiResponse<DiagnosticMarkersResponse>> {
        return this.api.delete<DiagnosticMarkersResponse>(
            DIAGNOSTIC_RUNS_PATH + '/' + encodeURIComponent(id) + '/markers/' + encodeURIComponent(markerId),
            this.getTimeout()
        );
    }

    setReferenceMarker(id: string, markerId: string): Promise<ApiResponse<DiagnosticMarkersResponse>> {
        return this.api.post<DiagnosticMarkersResponse>(
            DIAGNOSTIC_RUNS_PATH + '/' + encodeURIComponent(id) + '/markers/' + encodeURIComponent(markerId) + '/reference',
            undefined,
            this.getTimeout()
        );
    }

    getException(id: string): Promise<ApiResponse<DeviceAnalysisExceptionResponse>> {
        return this.api.get<DeviceAnalysisExceptionResponse>(
            DIAGNOSTIC_RUNS_PATH + '/' + encodeURIComponent(id) + '/exceptions',
            this.getTimeout()
        );
    }

    createException(
        id: string,
        request: { target: string; eventSeq: number; durationSeconds: number }
    ): Promise<ApiResponse<DeviceAnalysisExceptionResponse>> {
        return this.api.post<DeviceAnalysisExceptionResponse>(
            DIAGNOSTIC_RUNS_PATH + '/' + encodeURIComponent(id) + '/exceptions',
            request,
            this.getTimeout()
        );
    }

    endException(id: string, exceptionId: string): Promise<ApiResponse<DeviceAnalysisExceptionResponse>> {
        return this.api.delete<DeviceAnalysisExceptionResponse>(
            DIAGNOSTIC_RUNS_PATH + '/' + encodeURIComponent(id) + '/exceptions/' + encodeURIComponent(exceptionId),
            this.getTimeout()
        );
    }

    endExceptionByExceptionId(exceptionId: string): Promise<ApiResponse<DeviceAnalysisExceptionResponse>> {
        return this.api.delete<DeviceAnalysisExceptionResponse>(
            DIAGNOSTIC_TOOLS_BASE_PATH + '/exceptions/' + encodeURIComponent(exceptionId),
            this.getTimeout()
        );
    }

    async downloadDeviceAnalysis(id: string): Promise<{
        blob: Blob;
        filename: string;
        contentType: string;
        truncated: boolean;
        size: number;
    }> {
        const path = DIAGNOSTIC_RUNS_PATH + '/' + encodeURIComponent(id) + '/download';
        const result = await this.api.downloadBinary(path, { timeoutMs: 30000 });
        const size = typeof result.blob.size === 'number' ? result.blob.size : 0;
        if (size > DEVICE_ANALYSIS_MAX_DOWNLOAD_BYTES) {
            throw new Error('device-analysis-download-too-large');
        }
        const truncatedHeader = result.headers && typeof result.headers.get === 'function'
            ? result.headers.get('X-Export-Truncated')
            : null;
        return {
            blob: result.blob,
            filename: result.filename || ('device-analysis-' + id + '.json'),
            contentType: result.contentType || 'application/json',
            truncated: String(truncatedHeader || '').toLowerCase() === 'true',
            size
        };
    }

    getSslErrorRecordingEnabled(): Promise<ApiResponse<{ enabled?: boolean }>> {
        return this.api.get<{ enabled?: boolean }>(SSL_ERROR_RECORDING_PATH, this.getTimeout());
    }

    setSslErrorRecordingEnabled(enabled: boolean): Promise<ApiResponse<{ enabled?: boolean }>> {
        return this.api.put<{ enabled?: boolean }>(SSL_ERROR_RECORDING_PATH, { enabled }, this.getTimeout());
    }
}

export function defaultDoctorContext(): AnalysisContext {
    return createDefaultAnalysisContext();
}
