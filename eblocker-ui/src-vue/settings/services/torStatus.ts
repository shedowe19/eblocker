import { ApiError, type ApiResponse } from '../../shared/api/http';
import type { AdminApiClient } from './AdminApi';
import type { Logger } from '../logger';
import { camelToScreamingSnake } from './diagnosticTools';

export const TOR_STATUS_PATH = '/api/adminconsole/doctor/tor/status';

export interface TorStatusDeviceDto {
    id?: string;
    name?: string;
    enabled?: boolean;
    useAnonymizationService?: boolean;
    routedThroughTor?: boolean;
    usesTor?: boolean;
    state?: string;
}

export interface TorStatusBootstrapDto {
    available?: boolean;
    tag?: string;
    percentage?: number | null;
    summary?: string;
    phase?: string;
    reason?: string;
}

export interface TorStatusControlDto {
    available?: boolean;
    reason?: string;
    requestConnected?: boolean;
    eventConnected?: boolean;
    lastAttemptAt?: string;
    lastConnectedAt?: string;
    lastError?: string;
    lastErrorAt?: string;
    lastReconnectFailureAt?: string;
    lastReconnectFailureReason?: string;
}

export interface TorStatusActualExitDto {
    circuitId?: string;
    exitFingerprint?: string;
    exitNickname?: string;
    exitAddress?: string;
    country?: string | null;
    countrySource?: string;
    reason?: string | null;
}

export interface TorStatusExitNodesDto {
    configuredCountries?: string[];
    configuredSource?: string;
    exitNodesRaw?: string | null;
    strictNodes?: boolean | null;
    actual?: TorStatusActualExitDto;
    mismatch?: boolean | null;
    warnings?: string[];
}

export interface TorStatusLastProbeDto {
    at?: string;
    latencyMs?: number | null;
    target?: string;
    family?: string;
    method?: string;
    outcome?: string;
    success?: boolean | null;
    runId?: string;
}

export interface TorStatusLatencyDto {
    measured?: boolean;
    lastProbe?: TorStatusLastProbeDto | null;
    messageKey?: string | null;
}

export interface TorStatusDisturbanceEventDto {
    at?: string;
    level?: string;
    event?: string;
    message?: string;
}

export interface TorStatusReconnectFailureDto {
    at?: string;
    reason?: string;
}

export interface TorStatusDisturbanceDto {
    hasDisturbance?: boolean;
    last?: TorStatusDisturbanceEventDto | null;
    lastReconnectFailure?: TorStatusReconnectFailureDto | null;
    since?: string;
    sinceLabel?: string;
    messageKey?: string;
}

export interface TorStatusDnsStepDto {
    id?: string;
    status?: string;
    labelKey?: string;
    resolver?: string;
    port?: number | null;
}

export interface TorStatusDnsStrictFlagsDto {
    strictNodes?: boolean | null;
}

export interface TorStatusDnsPathDto {
    resolver?: string;
    defaultResolver?: string;
    assignedResolver?: string | null;
    resolverSource?: string;
    usesTorResolver?: boolean;
    deviceRoutedThroughTor?: boolean;
    overTor?: boolean;
    steps?: TorStatusDnsStepDto[];
    mismatch?: boolean;
    warnings?: string[];
    strictFlags?: TorStatusDnsStrictFlagsDto;
}

export interface TorStatusStrictBlocksDto {
    ipv4?: boolean;
    ipv6?: boolean;
    quic?: boolean;
    lan?: boolean;
}

export interface TorStatusStrictModeDto {
    deviceId?: string;
    supported?: boolean;
    available?: boolean;
    enabled?: boolean;
    enforced?: boolean;
    failClosed?: boolean;
    reason?: string;
    noteKey?: string;
    state?: string;
    outageSince?: string | null;
    lastTransitionAt?: string | null;
    appliedAt?: string | null;
    generation?: number | null;
    torStrictNodes?: boolean | null;
    exitNodesRestricted?: boolean;
    blocks?: TorStatusStrictBlocksDto;
    plannedBlocks?: string[];
}

export interface TorStatusCapabilitiesDto {
    pathProbe?: boolean;
    strictAbortProbe?: boolean;
    localGeoIp?: boolean;
    controlProtocol?: boolean;
    deviceBoundLeakProbe?: boolean;
    torTcpEgressProbe?: boolean;
    strictModeEnforcement?: boolean;
}

export interface TorStatusResponseDto {
    deviceId?: string;
    checkedAt?: string;
    cacheTtlSeconds?: number;
    device?: TorStatusDeviceDto;
    status?: string;
    statusMessageKey?: string;
    bootstrap?: TorStatusBootstrapDto;
    circuitEstablished?: boolean | null;
    control?: TorStatusControlDto;
    exitNodes?: TorStatusExitNodesDto;
    latency?: TorStatusLatencyDto;
    disturbance?: TorStatusDisturbanceDto;
    dnsPath?: TorStatusDnsPathDto;
    strictMode?: TorStatusStrictModeDto;
    capabilities?: TorStatusCapabilitiesDto;
    notes?: string[];
    warnings?: string[];
}

export interface TorProbeRowDto {
    phase?: string;
    family?: string;
    target?: string;
    method?: string;
    scope?: string;
    outcome?: string;
    at?: string;
    latencyMs?: number | null;
    durationMs?: number | null;
    directAnswer?: boolean | null;
    reason?: string | null;
    detailKey?: string | null;
    addresses?: string[];
}

export interface TorProbeStrictAbortDto {
    executed?: boolean;
    interrupted?: boolean;
    restored?: boolean;
    restoreVerified?: boolean;
    previousDisableNetwork?: string | null;
    interruptMethod?: string | null;
    interruptScope?: string | null;
    ipv4NoDirectAnswer?: boolean | null;
    ipv6NoDirectAnswer?: boolean | null;
    directAnswerDetected?: boolean | null;
    hostDirectEgressDetected?: boolean | null;
    strictModeEnforced?: boolean;
    strictState?: string | null;
    strictRestoreVerified?: boolean | null;
    ipv6Unsupported?: boolean | null;
    deviceBoundLeakProbe?: boolean;
    passed?: boolean;
    result?: string | null;
    reason?: string | null;
    restoreError?: string | null;
    timedOut?: boolean | null;
    aborted?: boolean | null;
    abortReason?: string | null;
}

export interface TorProbeDeviceDto {
    id?: string;
    usesTor?: boolean;
    state?: string;
}

export interface TorProbeCapabilitiesDto {
    pathProbe?: boolean;
    strictAbortProbe?: boolean;
    localGeoIp?: boolean;
    controlProtocol?: boolean;
    deviceBoundLeakProbe?: boolean;
    torTcpEgressProbe?: boolean;
    strictModeEnforcement?: boolean;
}

export interface TorProbeStrictModeDto {
    deviceId?: string;
    supported?: boolean;
    available?: boolean;
    enabled?: boolean;
    enforced?: boolean;
    failClosed?: boolean;
    reason?: string;
    noteKey?: string;
    state?: string;
    outageSince?: string | null;
    lastTransitionAt?: string | null;
    appliedAt?: string | null;
    generation?: number | null;
    blocks?: TorStatusStrictBlocksDto;
    plannedBlocks?: string[];
}

export interface TorProbeTorEventDto {
    stage?: string;
    decision?: string;
    latencyMs?: number | null;
}

export interface TorProbeResultDto {
    kind?: string;
    mode?: string;
    deviceId?: string;
    startedAt?: string;
    finishedAt?: string;
    durationMs?: number;
    aborted?: boolean;
    abortReason?: string | null;
    abortSupported?: boolean;
    timedOut?: boolean;
    error?: string | null;
    tlsQuicBypassNoteKey?: string;
    notes?: string[];
    capabilities?: TorProbeCapabilitiesDto;
    strictMode?: TorProbeStrictModeDto;
    latency?: TorStatusLatencyDto;
    device?: TorProbeDeviceDto;
    rows?: TorProbeRowDto[];
    strictAbort?: TorProbeStrictAbortDto;
    torEvent?: TorProbeTorEventDto;
}

export const TOR_BACKEND_KEY_PREFIX = 'adminconsole.doctor.tor.';
export const TOR_UI_KEY_PREFIX = 'ADMINCONSOLE.DOCTOR.TOR.';

/*
 * Maps a backend Tor read-model key (adminconsole.doctor.tor.status.circuitNotEstablished)
 * to the UI locale key (ADMINCONSOLE.DOCTOR.TOR.STATUS.CIRCUIT_NOT_ESTABLISHED).
 */
export function torBackendKeyToUi(backendKey: string | null | undefined): string | null {
    if (typeof backendKey !== 'string') {
        return null;
    }
    const trimmed = backendKey.trim();
    if (!trimmed) {
        return null;
    }
    if (trimmed.startsWith('ADMINCONSOLE.')) {
        return trimmed;
    }
    if (!trimmed.startsWith(TOR_BACKEND_KEY_PREFIX)) {
        return null;
    }
    const rest = trimmed.slice(TOR_BACKEND_KEY_PREFIX.length);
    if (!rest) {
        return null;
    }
    return TOR_UI_KEY_PREFIX + rest
        .split('.')
        .filter((part) => part.length > 0)
        .map((part) => camelToScreamingSnake(part))
        .join('.');
}

function tokenKey(group: string, token: string | null | undefined): string {
    const normalized = typeof token === 'string' ? token.trim() : '';
    return TOR_UI_KEY_PREFIX + group + '.' + camelToScreamingSnake(normalized || 'unknown');
}

export function torDeviceStateKey(state: string | null | undefined): string {
    return tokenKey('DEVICE_STATE', state);
}

export function torWarningKey(token: string | null | undefined): string {
    return tokenKey('WARNINGS', token);
}

export function torNoteKey(token: string | null | undefined): string {
    return tokenKey('NOTES', token);
}

export function torBootstrapReasonKey(reason: string | null | undefined): string {
    return tokenKey('BOOTSTRAP_REASON', reason);
}

export function torExitReasonKey(reason: string | null | undefined): string {
    return tokenKey('EXIT_REASON', reason);
}

export function torControlErrorKey(reason: string | null | undefined): string {
    return tokenKey('CONTROL_ERROR', reason);
}

export function torStrictModeReasonKey(reason: string | null | undefined): string {
    return tokenKey('STRICT_MODE_REASON', reason);
}

export function torDisturbanceLevelKey(level: string | null | undefined): string {
    return tokenKey('DISTURBANCE.LEVEL', level);
}

export function torSinceLabelKey(label: string | null | undefined): string {
    return tokenKey('DISTURBANCE.SINCE_LABEL', label);
}

export function torCapabilityKey(capability: string): string {
    return tokenKey('CAPABILITY', capability);
}

export function torStrictBlockKey(block: string): string {
    return tokenKey('STRICT_MODE_BLOCK', block);
}

export function torStrictStateKey(state: string | null | undefined): string {
    return tokenKey('STRICT_MODE.STATE', state);
}

export function torStrictEndpointErrorKey(error: unknown): string {
    const prefix = 'ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.ERROR.';
    let backend = '';
    let status: number | undefined;
    let data: unknown;
    if (error instanceof ApiError) {
        status = error.status;
        data = error.data;
    } else if (typeof error === 'string') {
        backend = error.trim();
    } else if (error && typeof error === 'object') {
        const record = error as Record<string, unknown>;
        if (typeof record.status === 'number') {
            status = record.status;
        }
        data = record.data !== undefined ? record.data : record;
    }
    if (!backend && typeof data === 'string') {
        backend = data.trim();
    } else if (!backend && data && typeof data === 'object') {
        const record = data as Record<string, unknown>;
        for (const field of ['error', 'key', 'message']) {
            if (typeof record[field] === 'string') {
                backend = String(record[field]).trim();
                if (backend.length > 0) {
                    break;
                }
            }
        }
    }
    const normalized = backend.toLowerCase();
    if (normalized.includes('adminconsole.tor.strict.error.confirmationrequired')) {
        return prefix + 'CONFIRMATION_REQUIRED';
    }
    if (normalized.includes('adminconsole.tor.strict.error.notrouted')) {
        return prefix + 'NOT_ROUTED';
    }
    if (normalized.includes('adminconsole.tor.strict.error.devicedisabled')) {
        return prefix + 'DEVICE_DISABLED';
    }
    if (normalized.includes('adminconsole.tor.strict.error.invalidrequest')) {
        return prefix + 'INVALID_REQUEST';
    }
    if (normalized.includes('adminconsole.tor.strict.error.devicenotfound')) {
        return prefix + 'DEVICE_NOT_FOUND';
    }
    if (normalized.includes('adminconsole.tor.strict.error.requesttoolarge')) {
        return prefix + 'REQUEST_TOO_LARGE';
    }
    if (status === 401) {
        return prefix + 'SESSION_EXPIRED';
    }
    if (status === 403) {
        return prefix + 'FORBIDDEN';
    }
    if (status === 404) {
        return prefix + 'DEVICE_NOT_FOUND';
    }
    if (status === 413) {
        return prefix + 'REQUEST_TOO_LARGE';
    }
    if (status === 400) {
        return prefix + 'INVALID_REQUEST';
    }
    if (status === 0) {
        return prefix + 'NETWORK';
    }
    return prefix + 'UNKNOWN';
}

export function torOutcomeKey(outcome: string | null | undefined): string {
    return tokenKey('PROBE.OUTCOME', outcome);
}

export function torProbePhaseKey(phase: string | null | undefined): string {
    return tokenKey('PROBE.PHASE', phase);
}

export function torProbeMethodKey(method: string | null | undefined): string {
    return tokenKey('PROBE.METHOD', method);
}

export function torProbeScopeKey(scope: string | null | undefined): string {
    return tokenKey('PROBE.SCOPE', scope);
}

export function torProbeErrorKey(error: string | null | undefined): string {
    return tokenKey('PROBE.ERROR', error);
}

export function torProbeStrictResultKey(result: string | null | undefined): string {
    return tokenKey('PROBE.STRICT_RESULT', result);
}

export function torProbeStrictReasonKey(reason: string | null | undefined): string {
    return tokenKey('PROBE.STRICT_REASON', reason);
}

export function torProbeDetailKey(detailKey: string | null | undefined, reason: string | null | undefined): string {
    const mapped = torBackendKeyToUi(detailKey);
    if (mapped && mapped.startsWith(TOR_UI_KEY_PREFIX + 'PROBE.DETAIL.')) {
        return mapped;
    }
    const normalizedReason = typeof reason === 'string' ? reason.trim() : '';
    if (normalizedReason.length > 0) {
        return TOR_UI_KEY_PREFIX + 'PROBE.DETAIL.' + camelToScreamingSnake(normalizedReason);
    }
    return TOR_UI_KEY_PREFIX + 'PROBE.DETAIL.UNKNOWN';
}

export function torFamilyKey(family: string | null | undefined): string {
    return tokenKey('PROBE.FAMILY', family);
}

export function torProbeDecisionKey(decision: string | null | undefined): string | null {
    const normalized = typeof decision === 'string' ? decision.trim() : '';
    if (!normalized) {
        return null;
    }
    if (normalized === 'probe_device_unavailable') {
        return 'ADMINCONSOLE.DOCTOR.TOR.PROBE.TOR_EVENT_DECISION.DEVICE_UNAVAILABLE';
    }
    if (normalized === 'strict_abort_unavailable') {
        return 'ADMINCONSOLE.DOCTOR.TOR.PROBE.TOR_EVENT_DECISION.STRICT_ABORT_UNAVAILABLE';
    }
    if (normalized.startsWith('strict_abort_')) {
        return 'ADMINCONSOLE.DOCTOR.TOR.PROBE.TOR_EVENT_DECISION.STRICT_ABORT_PREFIX';
    }
    return null;
}

export interface TorProbePathDecision {
    ipv4: string;
    ipv6: string;
}

export function parseTorProbePathDecision(decision: string | null | undefined): TorProbePathDecision | null {
    const normalized = typeof decision === 'string' ? decision.trim() : '';
    const match = /^probe_ipv4_([a-z0-9_]+)_ipv6_([a-z0-9_]+)$/.exec(normalized);
    if (!match) {
        return null;
    }
    return { ipv4: match[1], ipv6: match[2] };
}

export function isTorProbeResult(value: Record<string, unknown> | null | undefined): boolean {
    return !!value && value.kind === 'tor-probe';
}

export function asTorProbeResult(value: Record<string, unknown> | null | undefined): TorProbeResultDto {
    return (value && typeof value === 'object' ? value : {}) as TorProbeResultDto;
}

export function torStatusBackendKey(error: unknown): string {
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

export function isTorStatusAborted(error: unknown): boolean {
    if (error instanceof ApiError) {
        return error.status === 0 && error.statusText === 'aborted';
    }
    if (error && typeof error === 'object') {
        return (error as { name?: string }).name === 'AbortError';
    }
    return false;
}

export function isTorStatusInactiveError(error: unknown): boolean {
    if (error instanceof ApiError && error.status === 403) {
        const key = torStatusBackendKey(error).toLowerCase();
        return key === '' || key === 'adminconsole.developer.error.inactive';
    }
    return torStatusBackendKey(error).toLowerCase() === 'adminconsole.developer.error.inactive';
}

export function torStatusErrorKey(error: unknown): string {
    const prefix = 'ADMINCONSOLE.DIAGNOSTICS.TOR.ERROR.';
    const backend = torStatusBackendKey(error).toLowerCase();
    if (backend === 'adminconsole.doctor.tor.error.invalidrequest' || backend === 'adminconsole.diagnostics.error.invalidrequest') {
        return prefix + 'INVALID_REQUEST';
    }
    if (backend === 'adminconsole.doctor.tor.error.requesttoolarge' || backend === 'adminconsole.diagnostics.error.bodytoolarge') {
        return prefix + 'REQUEST_TOO_LARGE';
    }
    if (backend === 'adminconsole.diagnostics.error.invaliddevice') {
        return prefix + 'INVALID_DEVICE';
    }
    if (backend === 'adminconsole.developer.error.inactive') {
        return prefix + 'INACTIVE';
    }
    if (error instanceof ApiError) {
        if (isTorStatusAborted(error)) {
            return prefix + 'NETWORK';
        }
        if (error.status === 0) {
            return prefix + 'NETWORK';
        }
        if (error.status === 401) {
            return prefix + 'SESSION_EXPIRED';
        }
        if (error.status === 403) {
            return prefix + 'FORBIDDEN';
        }
        if (error.status === 400) {
            return prefix + 'INVALID_DEVICE';
        }
        if (error.status === 413) {
            return prefix + 'REQUEST_TOO_LARGE';
        }
        return prefix + 'UNAVAILABLE';
    }
    return prefix + 'UNKNOWN';
}

export class TorStatusService {
    constructor(
        private readonly api: AdminApiClient,
        private readonly logger: Logger
    ) {}

    getStatus(deviceId: string, signal?: AbortSignal): Promise<ApiResponse<TorStatusResponseDto>> {
        const query = new URLSearchParams();
        query.set('deviceId', deviceId);
        return this.api.get<TorStatusResponseDto>(TOR_STATUS_PATH + '?' + query.toString(), {
            timeoutMs: 15000,
            ...(signal ? { signal } : {})
        }).catch((error) => {
            if (!isTorStatusAborted(error)) {
                this.logger.warn('Unable to load Tor status', torStatusErrorKey(error));
            }
            throw error;
        });
    }
}
