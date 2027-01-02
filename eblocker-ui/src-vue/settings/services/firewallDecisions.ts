import { ApiError } from '../../shared/api/http';
import type { AnalysisRange } from './analysisContext';

export const DECISION_STATS_PATH = '/api/adminconsole/developer/statistics/firewall/decisions';
export const DECISION_DEVICE_BASE_PATH = '/api/adminconsole/device-recorder/';
export const DECISION_TIMEOUT_MS = 20000;

export const DECISION_VIEWS = ['all', 'partial', 'blocked', 'allowed'] as const;
export type DecisionView = typeof DECISION_VIEWS[number];

export const DECISION_VALUES = ['allowed', 'blocked'] as const;
export type DecisionValue = typeof DECISION_VALUES[number];

export const DECISION_ITEM_KINDS = ['connection'] as const;
export type DecisionItemKind = typeof DECISION_ITEM_KINDS[number];

export const DECISION_LAYERS = ['DNS', 'ACL', 'PATTERN', 'TLS', 'QUIC'] as const;
export type DecisionLayer = typeof DECISION_LAYERS[number];

export const DECISION_RULE_STATES = [
    'active',
    'list_disabled',
    'list_not_loaded',
    'list_removed',
    'rule_removed',
    'not_verifiable',
    'not_verifiable_indexed',
    'no_rule',
    'lookup_failed'
] as const;

export const DECISION_PARTIAL_REASONS = ['mixedTime', 'mixedDevices'] as const;
export type DecisionPartialReason = typeof DECISION_PARTIAL_REASONS[number];

export const DECISION_TARGET_CLASSES = ['allowed', 'blocked', 'partiallyBlocked'] as const;
export type DecisionTargetClass = typeof DECISION_TARGET_CLASSES[number];

export const DECISION_JUMP_KINDS = ['filterList', 'centralRule', 'httpsException', 'deviceAnalysis', 'none'] as const;

export const DECISION_MAX_TARGET_LENGTH = 253;
export const DECISION_DEFAULT_LIMIT = 50;
export const DECISION_MAX_LIMIT = 200;

export type DecisionMode = 'statistics' | 'device';

export interface DecisionDeviceRefDto {
    id: string | null;
    name: string | null;
}

export interface DecisionRuleRefDto {
    type: string;
    ruleId: string | null;
    listId: number | null;
    listName: string | null;
    ruleDefinition: string | null;
    profileId: number | null;
    scope: string | null;
}

export interface DecisionJumpDto {
    kind: string;
    deviceId: string | null;
    listId: number | null;
    ruleId: string | null;
    highlight: string | null;
    runId: string | null;
}

export interface DecisionItemDto {
    id: string;
    ts: string | null;
    device: DecisionDeviceRefDto;
    target: string;
    layer: string;
    source: string | null;
    decision: string;
    kind: DecisionItemKind | null;
    rule: DecisionRuleRefDto;
    ruleState: string;
    targetClass: string;
    partialReasons: string[];
    stageMix: boolean;
    jump: DecisionJumpDto;
}

export interface DecisionContextDto {
    from: string | null;
    to: string | null;
    timezone: string | null;
    deviceId: string | null;
    retentionStart: string | null;
}

export interface DecisionSourceDto {
    id: string;
    status: string | null;
    reason: string | null;
    captureStart: string | null;
}

export interface DecisionLayerCoverageDto {
    layer: string;
    status: string | null;
    reason: string | null;
    events: number | null;
}

export interface DecisionCoverageDto {
    decisionStart: string | null;
    recordingEnabled: boolean | null;
    truncated: boolean;
    dropped: number;
    sources: DecisionSourceDto[];
    layers: DecisionLayerCoverageDto[];
}

export interface DecisionSummaryDto {
    attempts: number | null;
    allowed: number | null;
    blocked: number | null;
    targets: number | null;
    partialTargets: number | null;
    stageMixTargets: number | null;
    scanTruncated: boolean;
}

export interface DecisionPageDto {
    limit: number | null;
    hasMore: boolean;
    nextCursor: string | null;
    scanned: number | null;
}

export interface DecisionResponseDto {
    context: DecisionContextDto;
    coverage: DecisionCoverageDto;
    summary: DecisionSummaryDto;
    items: DecisionItemDto[];
    page: DecisionPageDto;
}

export function isConnectionDecision(item: { kind?: DecisionItemKind | null } | null | undefined): boolean {
    return item?.kind === 'connection';
}

export interface DecisionRequestParams {
    range: AnalysisRange;
    deviceId?: string;
    view?: DecisionView;
    target?: string;
    layer?: DecisionLayer;
    decision?: DecisionValue;
    cursor?: string;
    limit?: number;
}

export interface DecisionQueryStringOptions {
    includeDeviceId: boolean;
}

function asRecord(value: unknown): Record<string, unknown> | null {
    return value !== null && typeof value === 'object' && !Array.isArray(value)
        ? value as Record<string, unknown>
        : null;
}

function asString(value: unknown): string | null {
    return typeof value === 'string' && value.length > 0 ? value : null;
}

function asNumber(value: unknown): number | null {
    if (typeof value === 'number' && Number.isFinite(value)) {
        return value;
    }
    if (typeof value === 'string' && value.trim().length > 0) {
        const parsed = Number(value);
        return Number.isFinite(parsed) ? parsed : null;
    }
    return null;
}

function asInteger(value: unknown): number | null {
    const number = asNumber(value);
    return number !== null && Number.isInteger(number) ? number : null;
}

function asBoolean(value: unknown, fallback: boolean = false): boolean {
    return typeof value === 'boolean' ? value : fallback;
}

function asStringList(value: unknown): string[] {
    return Array.isArray(value)
        ? value.filter((entry): entry is string => typeof entry === 'string')
        : [];
}

export function normalizeDecisionView(value: unknown): DecisionView | undefined {
    return typeof value === 'string' && (DECISION_VIEWS as readonly string[]).includes(value)
        ? value as DecisionView
        : undefined;
}

export function normalizeDecisionLayer(value: unknown): DecisionLayer | undefined {
    if (typeof value !== 'string') {
        return undefined;
    }
    const upper = value.trim().toUpperCase();
    return (DECISION_LAYERS as readonly string[]).includes(upper) ? upper as DecisionLayer : undefined;
}

export function normalizeDecisionValue(value: unknown): DecisionValue | undefined {
    return typeof value === 'string' && (DECISION_VALUES as readonly string[]).includes(value.toLowerCase())
        ? value.toLowerCase() as DecisionValue
        : undefined;
}

export interface NormalizedTarget {
    value: string;
    errorKey: string | null;
}

const TARGET_ERROR_PREFIX = 'ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.TARGET_';

export function normalizeDecisionTargetInput(raw: unknown): NormalizedTarget {
    if (typeof raw !== 'string') {
        return { value: '', errorKey: null };
    }
    const trimmed = raw.trim();
    if (trimmed.length === 0) {
        return { value: '', errorKey: null };
    }
    const value = trimmed.toLowerCase();
    if (value.length > DECISION_MAX_TARGET_LENGTH) {
        return { value, errorKey: TARGET_ERROR_PREFIX + 'TOO_LONG' };
    }
    if (/[\s\u0000-\u001f\u007f]/.test(value)
        || value.includes('/')
        || value.includes('\\')
        || value.includes('?')
        || value.includes('#')
        || value.includes('@')
        || value.includes('://')) {
        return { value, errorKey: TARGET_ERROR_PREFIX + 'INVALID' };
    }
    return { value, errorKey: null };
}

export function buildDecisionQueryString(
    query: DecisionRequestParams,
    options: DecisionQueryStringOptions
): string {
    const params = new URLSearchParams();
    const range = query.range || {};
    if (range.from && range.to) {
        params.set('from', range.from);
        params.set('to', range.to);
    } else {
        params.set('preset', range.preset || '1h');
    }
    if (options.includeDeviceId && typeof query.deviceId === 'string' && query.deviceId.length > 0) {
        params.set('deviceId', query.deviceId);
    }
    const view = normalizeDecisionView(query.view);
    if (view) {
        params.set('view', view);
    }
    const target = normalizeDecisionTargetInput(query.target);
    if (target.value.length > 0) {
        params.set('target', target.value);
    }
    const layer = normalizeDecisionLayer(query.layer);
    if (layer) {
        params.set('layer', layer);
    }
    const decision = normalizeDecisionValue(query.decision);
    if (decision) {
        params.set('decision', decision);
    }
    if (typeof query.cursor === 'string' && query.cursor.length > 0) {
        params.set('cursor', query.cursor);
    }
    if (typeof query.limit === 'number' && Number.isInteger(query.limit)
        && query.limit >= 1 && query.limit <= DECISION_MAX_LIMIT) {
        params.set('limit', String(query.limit));
    }
    return params.toString();
}

function normalizeSource(raw: unknown): DecisionSourceDto | null {
    const record = asRecord(raw);
    if (!record) {
        return null;
    }
    const id = asString(record.id);
    if (!id) {
        return null;
    }
    return {
        id,
        status: asString(record.status),
        reason: asString(record.reason),
        captureStart: asString(record.captureStart)
    };
}

function normalizeLayerCoverage(raw: unknown): DecisionLayerCoverageDto | null {
    const record = asRecord(raw);
    if (!record) {
        return null;
    }
    const layer = normalizeDecisionLayer(record.layer) || asString(record.layer);
    if (!layer) {
        return null;
    }
    return {
        layer,
        status: asString(record.status),
        reason: asString(record.reason),
        events: asNumber(record.events)
    };
}

function normalizeRule(raw: unknown): DecisionRuleRefDto {
    const record = asRecord(raw) || {};
    const type = asString(record.type);
    return {
        type: type ? type.toLowerCase() : 'none',
        ruleId: asString(record.ruleId),
        listId: asInteger(record.listId),
        listName: asString(record.listName),
        ruleDefinition: asString(record.ruleDefinition),
        profileId: asInteger(record.profileId),
        scope: asString(record.scope)
    };
}

function normalizeJump(raw: unknown): DecisionJumpDto {
    const record = asRecord(raw) || {};
    const kind = (asString(record.kind) || '').trim();
    return {
        kind: kind
            ? ((DECISION_JUMP_KINDS as readonly string[]).includes(kind) ? kind : 'unknown')
            : 'none',
        deviceId: asString(record.deviceId),
        listId: asInteger(record.listId),
        ruleId: asString(record.ruleId),
        highlight: asString(record.highlight),
        runId: asString(record.runId)
    };
}

function normalizeItem(raw: unknown): DecisionItemDto | null {
    const record = asRecord(raw);
    if (!record) {
        return null;
    }
    const id = asString(record.id);
    const target = asString(record.target);
    if (!id || !target) {
        return null;
    }
    const device = asRecord(record.device) || {};
    const deviceId = asString(device.id);
    const deviceName = asString(device.name);
    const layer = normalizeDecisionLayer(record.layer) || (asString(record.layer) || '').toUpperCase();
    const decision = (asString(record.decision) || '').toLowerCase();
    let kind: DecisionItemKind | null = null;
    if (record.kind !== undefined && record.kind !== null) {
        if (record.kind !== 'connection') {
            return null;
        }
        kind = 'connection';
    }
    const targetClass = asString(record.targetClass) || 'unknown';
    const reasons = asStringList(record.partialReasons)
        .filter((reason) => (DECISION_PARTIAL_REASONS as readonly string[]).includes(reason));
    return {
        id,
        ts: asString(record.ts),
        device: { id: deviceId, name: deviceName },
        target,
        layer,
        source: asString(record.source),
        decision,
        kind,
        rule: normalizeRule(record.rule),
        ruleState: asString(record.ruleState) || 'no_rule',
        targetClass,
        partialReasons: reasons,
        stageMix: record.stageMix === true,
        jump: normalizeJump(record.jump)
    };
}

export function normalizeDecisionResponse(raw: unknown): DecisionResponseDto {
    const record = asRecord(raw);
    if (!record) {
        throw new Error('Invalid decision response');
    }
    const contextRaw = asRecord(record.context);
    const coverageRaw = asRecord(record.coverage);
    const summaryRaw = asRecord(record.summary);
    const pageRaw = asRecord(record.page);
    if (!contextRaw || !coverageRaw || !summaryRaw || !pageRaw || !Array.isArray(record.items)) {
        throw new Error('Invalid decision response');
    }
    if (!Array.isArray(coverageRaw.sources) || !Array.isArray(coverageRaw.layers)) {
        throw new Error('Invalid decision response');
    }
    const sources = coverageRaw.sources
        .map(normalizeSource)
        .filter((source): source is DecisionSourceDto => source !== null);
    const layers = coverageRaw.layers
        .map(normalizeLayerCoverage)
        .filter((layer): layer is DecisionLayerCoverageDto => layer !== null);
    const items = record.items
        .map(normalizeItem)
        .filter((item): item is DecisionItemDto => item !== null);
    const nextCursor = asString(pageRaw.nextCursor);
    const limit = asInteger(pageRaw.limit);
    return {
        context: {
            from: asString(contextRaw.from),
            to: asString(contextRaw.to),
            timezone: asString(contextRaw.timezone),
            deviceId: asString(contextRaw.deviceId),
            retentionStart: asString(contextRaw.retentionStart)
        },
        coverage: {
            decisionStart: asString(coverageRaw.decisionStart),
            recordingEnabled: typeof coverageRaw.recordingEnabled === 'boolean'
                ? coverageRaw.recordingEnabled : null,
            truncated: coverageRaw.truncated === true,
            dropped: asNumber(coverageRaw.dropped) ?? 0,
            sources,
            layers
        },
        summary: {
            attempts: asNumber(summaryRaw.attempts),
            allowed: asNumber(summaryRaw.allowed),
            blocked: asNumber(summaryRaw.blocked),
            targets: asNumber(summaryRaw.targets),
            partialTargets: asNumber(summaryRaw.partialTargets),
            stageMixTargets: asNumber(summaryRaw.stageMixTargets),
            scanTruncated: summaryRaw.scanTruncated === true
        },
        items,
        page: {
            limit,
            hasMore: asBoolean(pageRaw.hasMore),
            nextCursor,
            scanned: asNumber(pageRaw.scanned)
        }
    };
}

function decisionBackendKey(error: unknown): string {
    if (error instanceof ApiError) {
        if (typeof error.data === 'string') {
            return error.data.trim();
        }
        if (error.data && typeof error.data === 'object') {
            const record = error.data as Record<string, unknown>;
            if (typeof record.error === 'string') {
                return record.error.trim();
            }
            if (typeof record.key === 'string') {
                return record.key.trim();
            }
        }
    }
    if (typeof error === 'string') {
        return error.trim();
    }
    return '';
}

export const DECISION_ERROR_PREFIX = 'ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.ERROR.';

export function decisionErrorKey(error: unknown, mode: DecisionMode): string {
    const backendKey = decisionBackendKey(error).toLowerCase();
    const apiError = error instanceof ApiError ? error : null;
    const status = apiError ? apiError.status : -1;
    if (backendKey === 'adminconsole.developer.error.inactive') {
        return 'ADMINCONSOLE.DEVELOPER.STATISTICS.ERROR.INACTIVE';
    }
    if (status === 403) {
        return mode === 'statistics'
            ? 'ADMINCONSOLE.DEVELOPER.STATISTICS.ERROR.INACTIVE'
            : DECISION_ERROR_PREFIX + 'FORBIDDEN';
    }
    if (backendKey === 'adminconsole.statistics.error.invalidrequest') {
        return DECISION_ERROR_PREFIX + 'INVALID_REQUEST';
    }
    if (backendKey === 'adminconsole.statistics.error.requesttoolarge' || status === 413) {
        return DECISION_ERROR_PREFIX + 'REQUEST_TOO_LARGE';
    }
    if (backendKey === 'adminconsole.diagnostics.error.invalidcontext') {
        return DECISION_ERROR_PREFIX + 'INVALID_CONTEXT';
    }
    if (backendKey === 'adminconsole.diagnostics.error.invaliddevice') {
        return DECISION_ERROR_PREFIX + 'INVALID_DEVICE';
    }
    if (backendKey === 'adminconsole.diagnostics.error.rangeunavailable') {
        return DECISION_ERROR_PREFIX + 'RANGE_UNAVAILABLE';
    }
    if (status === 404) {
        return DECISION_ERROR_PREFIX + 'NOT_FOUND';
    }
    if (status === 400) {
        return DECISION_ERROR_PREFIX + 'INVALID_REQUEST';
    }
    if (status >= 500) {
        return DECISION_ERROR_PREFIX + 'SERVER';
    }
    if (apiError && status === 0) {
        return DECISION_ERROR_PREFIX + 'NETWORK';
    }
    return DECISION_ERROR_PREFIX + 'UNKNOWN';
}
