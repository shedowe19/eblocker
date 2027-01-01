import { ApiError, type ApiResponse } from '../../shared/api/http';
import { errorData, errorStatus, type AdminApiClient } from './AdminApi';

export const SSL_EXCEPTIONS_PATH = '/api/adminconsole/ssl/exceptions';
export const SSL_EXCEPTIONS_TEMPORARY_PATH = SSL_EXCEPTIONS_PATH + '/temporary';
export const SSL_EXCEPTIONS_EXACT_PATH = SSL_EXCEPTIONS_PATH + '/exact';
export const SSL_EXCEPTIONS_PREVIEW_PATH = SSL_EXCEPTIONS_PATH + '/preview';
export const SSL_EXCEPTIONS_UNDO_PATH = SSL_EXCEPTIONS_PATH + '/undo';
export const SSL_SUGGESTIONS_DISMISS_PATH = '/api/adminconsole/ssl/suggestions/dismiss';

export type SslErrorCategory = 'CERT_ERROR' | 'TLS_RESET' | 'OTHER';
export type SslPreviewAction = 'TEMP' | 'EXACT' | 'DNS_ALLOW';
export type SslTempScope = 'ALL_DEVICES' | 'DEVICES';
export type SslTempState = 'ACTIVE' | 'EXPIRED' | 'REVOKED';

export interface SslSuggestionDevice {
    id: string;
    name?: string;
    sslEnabled?: boolean;
    sslRecordErrorsEnabled?: boolean;
    [key: string]: unknown;
}

export interface SslRuleOpenTarget {
    state?: string;
    id?: string | number;
    host?: string;
    domain?: string;
    userId?: string | number;
    deviceId?: string;
    [key: string]: unknown;
}

export interface SslExistingRule {
    type: string;
    id?: string | number;
    name?: string;
    enabled?: boolean;
    includesSubdomains?: boolean;
    hidden?: boolean;
    openTarget?: SslRuleOpenTarget;
    [key: string]: unknown;
}

export interface SslActiveTest {
    id: string;
    expiresAt?: number;
    createdAt?: number;
    scope?: SslTempScope;
    deviceIds?: string[];
}

export interface SslSuggestionDomainRow {
    domainIp: string;
    domain?: string;
    kind?: 'HOST' | 'IP';
    devices?: string;
    deviceIds?: string[];
    deviceList?: SslSuggestionDevice[];
    errors?: SslErrorCategory[];
    rawErrors?: string[];
    occurrenceCount?: number;
    occurrences?: number[];
    firstOccurrence?: number;
    lastOccurrence?: number;
    windowDays?: number;
    existingRules?: SslExistingRule[];
    activeTest?: SslActiveTest | null;
    dismissed?: boolean;
    [key: string]: unknown;
}

export interface SslSuggestionModuleRow {
    id: string;
    name?: string;
    enabled?: boolean;
    devices?: string;
    domainsIps?: string;
    deviceIds?: string[];
    deviceList?: SslSuggestionDevice[];
    errors?: SslErrorCategory[];
    rawErrors?: string[];
    occurrenceCount?: number;
    occurrences?: number[];
    firstOccurrence?: number;
    lastOccurrence?: number;
    windowDays?: number;
    existingRules?: SslExistingRule[];
    dismissed?: boolean;
    [key: string]: unknown;
}

export interface SslTempException {
    id: string;
    host: string;
    scope: SslTempScope;
    deviceIds: string[];
    createdAt?: number;
    expiresAt?: number;
    state: SslTempState;
    source?: string | null;
    createdBy?: string | null;
    revokedAt?: number | null;
    auditId?: string | null;
}

export interface SslExactException {
    id: string;
    host: string;
    label?: string | null;
    createdBy?: string | null;
    createdAt?: number;
    enabled: boolean;
    auditId?: string | null;
}

export interface SslExceptionAuditEntry {
    id: string;
    action: string;
    targetId?: string | null;
    host?: string | null;
    deviceIds?: string[];
    createdAt?: number;
    actorRef?: string | null;
    before?: Record<string, unknown> | null;
    undone?: boolean;
    undoneAt?: number | null;
    expiresAt?: number | null;
}

export interface SslSuggestionDismissal {
    key: string;
    dismissedAt?: number;
}

export interface SslExceptionsOverview {
    tempExceptions: SslTempException[];
    exactExceptions: SslExactException[];
    audit: SslExceptionAuditEntry[];
    dismissals: SslSuggestionDismissal[];
}

export interface SslExceptionPreview {
    effect?: string;
    affectedDevices: SslSuggestionDevice[];
    warnings: string[];
    conflicts: Array<Record<string, unknown>>;
    blocked: boolean;
    requiresConfirmation: boolean;
}

export interface SslPreviewRequest {
    action: SslPreviewAction;
    host: string;
    deviceIds?: string[] | null;
    durationMinutes?: number;
}

export interface SslTempExceptionRequest {
    host: string;
    deviceIds?: string[] | null;
    durationMinutes?: number;
    source?: string;
}

export interface SslTempExceptionResult {
    exception: SslTempException;
    auditId?: string;
    effect?: string;
}

export interface SslExactExceptionRequest {
    host: string;
    label?: string;
}

export interface SslExactExceptionResult {
    exception: SslExactException;
    auditId?: string;
}

export interface SslUndoResponse {
    auditId?: string;
    action?: string;
    targetId?: string;
    undone?: boolean;
}

function asString(value: unknown): string | undefined {
    if (typeof value === 'string') {
        return value;
    }
    if (typeof value === 'number' && isFinite(value)) {
        return String(value);
    }
    return undefined;
}

export function toMillis(value: unknown): number | undefined {
    if (value === undefined || value === null || value === '') {
        return undefined;
    }
    if (value instanceof Date) {
        const ms = value.getTime();
        return isNaN(ms) ? undefined : ms;
    }
    if (typeof value === 'number') {
        if (!isFinite(value)) {
            return undefined;
        }
        return Math.round(Math.abs(value) < 100000000000 ? value * 1000 : value);
    }
    if (typeof value === 'string') {
        const trimmed = value.trim();
        if (trimmed.length === 0) {
            return undefined;
        }
        if (/^-?\d+(\.\d+)?$/.test(trimmed)) {
            return toMillis(parseFloat(trimmed));
        }
        const parsed = Date.parse(trimmed);
        return isNaN(parsed) ? undefined : parsed;
    }
    return undefined;
}

export function normalizeSuggestionDevices(
    rawDevices: unknown,
    rawDeviceIds?: unknown,
    lookupDevice?: (id: string) => { name?: string; displayName?: string; sslEnabled?: boolean; sslRecordErrorsEnabled?: boolean } | undefined
): SslSuggestionDevice[] {
    const result: SslSuggestionDevice[] = [];
    if (Array.isArray(rawDevices)) {
        rawDevices.forEach((raw) => {
            if (raw && typeof raw === 'object') {
                const record = raw as Record<string, unknown>;
                const id = asString(record.id) || asString(record.deviceId);
                if (!id) {
                    return;
                }
                result.push({
                    ...record,
                    id,
                    name: asString(record.name) || id,
                    sslEnabled: record.sslEnabled === true,
                    sslRecordErrorsEnabled: record.sslRecordErrorsEnabled === true
                });
            }
        });
    }
    if (result.length === 0 && Array.isArray(rawDeviceIds)) {
        rawDeviceIds.forEach((rawId) => {
            const id = asString(rawId);
            if (!id) {
                return;
            }
            const device = lookupDevice ? lookupDevice(id) : undefined;
            result.push({
                id,
                name: device ? (device.name || device.displayName || id) : id,
                sslEnabled: device ? device.sslEnabled === true : false,
                sslRecordErrorsEnabled: device ? device.sslRecordErrorsEnabled === true : false
            });
        });
    }
    return result;
}

const KNOWN_CATEGORIES: SslErrorCategory[] = ['CERT_ERROR', 'TLS_RESET', 'OTHER'];

export function categoryForRawError(raw: string): SslErrorCategory {
    const value = String(raw || '').toLowerCase();
    if (/(cert|x509|self.?signed|untrusted|unknown.?ca|unknown_ca|domain.?mismatch|hostname.?mismatch|crtvd)/.test(value)) {
        return 'CERT_ERROR';
    }
    if (/(connection_reset|ssl_error_syscall|tls_io_err|resetterrno|errno=104|\breset\b|unexpected.?eof|broken.?pipe)/.test(value)) {
        return 'TLS_RESET';
    }
    return 'OTHER';
}

export function normalizeErrorCategories(errorsField: unknown, rawErrorsField?: unknown): SslErrorCategory[] {
    const known = new Set<string>(KNOWN_CATEGORIES);
    const errorList = Array.isArray(errorsField)
        ? errorsField.map((entry) => String(entry)).filter((entry) => entry.length > 0)
        : [];
    if (errorList.length > 0 && errorList.every((entry) => known.has(entry))) {
        return KNOWN_CATEGORIES.filter((category) => errorList.indexOf(category) > -1);
    }
    const rawList = Array.isArray(rawErrorsField)
        ? rawErrorsField.map((entry) => String(entry)).filter((entry) => entry.length > 0)
        : [];
    const source = rawList.length > 0 ? rawList : errorList;
    const categories: SslErrorCategory[] = source.map((entry) => (
        known.has(entry) ? entry as SslErrorCategory : categoryForRawError(entry)
    ));
    return KNOWN_CATEGORIES.filter((category) => categories.indexOf(category) > -1);
}

export function normalizeRawErrors(rawErrors: unknown, legacyErrors?: unknown): string[] {
    if (Array.isArray(rawErrors)) {
        return rawErrors.filter((entry): entry is string => typeof entry === 'string' && entry.length > 0);
    }
    if (Array.isArray(legacyErrors)) {
        const known = new Set<string>(KNOWN_CATEGORIES);
        const list = legacyErrors.filter((entry): entry is string => typeof entry === 'string' && entry.length > 0);
        if (list.some((entry) => !known.has(entry))) {
            return list;
        }
    }
    return [];
}

export function normalizeExistingRules(rawRules: unknown): SslExistingRule[] {
    if (!Array.isArray(rawRules)) {
        return [];
    }
    const rules: SslExistingRule[] = [];
    rawRules.forEach((raw) => {
        if (!raw || typeof raw !== 'object') {
            return;
        }
        const record = raw as Record<string, unknown>;
        if (record.enabled === false) {
            return;
        }
        if (typeof record.type !== 'string' || record.type.length === 0) {
            return;
        }
        const target = record.openTarget && typeof record.openTarget === 'object'
            ? { ...(record.openTarget as Record<string, unknown>) }
            : undefined;
        rules.push({
            ...record,
            type: record.type,
            id: record.id as string | number | undefined,
            name: asString(record.name),
            enabled: true,
            includesSubdomains: record.includesSubdomains === true,
            hidden: record.hidden === true,
            openTarget: target as SslRuleOpenTarget | undefined
        });
    });
    return rules;
}

export function normalizeActiveTest(raw: unknown): SslActiveTest | null {
    if (!raw || typeof raw !== 'object') {
        return null;
    }
    const record = raw as Record<string, unknown>;
    const id = asString(record.id);
    if (!id) {
        return null;
    }
    return {
        id,
        expiresAt: toMillis(record.expiresAt),
        createdAt: toMillis(record.createdAt),
        scope: record.scope === 'DEVICES' ? 'DEVICES' : (record.scope === 'ALL_DEVICES' ? 'ALL_DEVICES' : undefined),
        deviceIds: Array.isArray(record.deviceIds) ? record.deviceIds.map((entry) => String(entry)) : []
    };
}

export function normalizeSuggestionMetadata(entry: Record<string, unknown>): {
    deviceList: SslSuggestionDevice[];
    errors: SslErrorCategory[];
    rawErrors: string[];
    occurrenceCount: number;
    occurrences: number[];
    firstOccurrence?: number;
    lastOccurrence?: number;
    windowDays: number;
    existingRules: SslExistingRule[];
    activeTest: SslActiveTest | null;
    dismissed: boolean;
} {
    const deviceList = normalizeSuggestionDevices(entry.devices);
    const errors = normalizeErrorCategories(entry.errors, entry.rawErrors);
    const rawErrors = normalizeRawErrors(entry.rawErrors, entry.errors);
    const lastOccurrence = toMillis(entry.lastOccurrence);
    const firstOccurrence = toMillis(entry.firstOccurrence) ?? lastOccurrence;
    const occurrences = (Array.isArray(entry.occurrences) ? entry.occurrences : [])
        .map((value) => toMillis(value))
        .filter((value): value is number => value !== undefined);
    const countCandidate = entry.occurrenceCount !== undefined ? entry.occurrenceCount : entry.totalCount;
    const parsedCount = typeof countCandidate === 'number' && isFinite(countCandidate)
        ? Math.max(0, Math.round(countCandidate))
        : (typeof countCandidate === 'string' && countCandidate.trim() !== '' && isFinite(Number(countCandidate))
            ? Math.max(0, Math.round(Number(countCandidate))) : undefined);
    const occurrenceCount = parsedCount !== undefined
        ? parsedCount
        : (occurrences.length > 0 ? occurrences.length : (lastOccurrence !== undefined ? 1 : 0));
    const windowCandidate = typeof entry.windowDays === 'number' && isFinite(entry.windowDays)
        ? entry.windowDays : 7;
    return {
        deviceList,
        errors,
        rawErrors,
        occurrenceCount,
        occurrences,
        firstOccurrence,
        lastOccurrence,
        windowDays: windowCandidate,
        existingRules: normalizeExistingRules(entry.existingRules),
        activeTest: normalizeActiveTest(entry.activeTest),
        dismissed: entry.dismissed === true
    };
}

export function normalizeTempException(raw: unknown): SslTempException | null {
    if (!raw || typeof raw !== 'object') {
        return null;
    }
    const record = raw as Record<string, unknown>;
    const id = asString(record.id);
    const host = asString(record.host);
    if (!id || !host) {
        return null;
    }
    const state = record.state === 'EXPIRED' || record.state === 'REVOKED' ? record.state : 'ACTIVE';
    return {
        id,
        host,
        scope: record.scope === 'ALL_DEVICES' ? 'ALL_DEVICES' : 'DEVICES',
        deviceIds: Array.isArray(record.deviceIds) ? record.deviceIds.map((entry) => String(entry)) : [],
        createdAt: toMillis(record.createdAt),
        expiresAt: toMillis(record.expiresAt),
        state,
        source: typeof record.source === 'string' ? record.source : null,
        createdBy: typeof record.createdBy === 'string' ? record.createdBy : null,
        revokedAt: record.revokedAt === null || record.revokedAt === undefined ? null : (toMillis(record.revokedAt) ?? null),
        auditId: typeof record.auditId === 'string' ? record.auditId : null
    };
}

export function normalizeExactException(raw: unknown): SslExactException | null {
    if (!raw || typeof raw !== 'object') {
        return null;
    }
    const record = raw as Record<string, unknown>;
    const id = asString(record.id);
    const host = asString(record.host);
    if (!id || !host) {
        return null;
    }
    return {
        id,
        host,
        label: typeof record.label === 'string' ? record.label : null,
        createdBy: typeof record.createdBy === 'string' ? record.createdBy : null,
        createdAt: toMillis(record.createdAt),
        enabled: record.enabled !== false,
        auditId: typeof record.auditId === 'string' ? record.auditId : null
    };
}

export function normalizeAuditEntry(raw: unknown): SslExceptionAuditEntry | null {
    if (!raw || typeof raw !== 'object') {
        return null;
    }
    const record = raw as Record<string, unknown>;
    const id = asString(record.id);
    const action = asString(record.action);
    if (!id || !action) {
        return null;
    }
    return {
        id,
        action,
        targetId: record.targetId === undefined || record.targetId === null ? null : asString(record.targetId) ?? null,
        host: typeof record.host === 'string' ? record.host : null,
        deviceIds: Array.isArray(record.deviceIds) ? record.deviceIds.map((entry) => String(entry)) : [],
        createdAt: toMillis(record.createdAt),
        actorRef: typeof record.actorRef === 'string' ? record.actorRef : null,
        before: record.before && typeof record.before === 'object' ? { ...(record.before as Record<string, unknown>) } : null,
        undone: record.undone === true,
        undoneAt: record.undoneAt === null || record.undoneAt === undefined ? null : (toMillis(record.undoneAt) ?? null),
        expiresAt: record.expiresAt === null || record.expiresAt === undefined ? null : (toMillis(record.expiresAt) ?? null)
    };
}

export function normalizeSslExceptionsOverview(raw: unknown): SslExceptionsOverview {
    const data = raw && typeof raw === 'object' ? raw as Record<string, unknown> : {};
    const dismissals: SslSuggestionDismissal[] = [];
    if (Array.isArray(data.dismissals)) {
        data.dismissals.forEach((entry) => {
            if (entry && typeof entry === 'object') {
                const record = entry as Record<string, unknown>;
                const key = asString(record.key);
                if (key) {
                    dismissals.push({ key, dismissedAt: toMillis(record.dismissedAt) });
                }
            }
        });
    }
    return {
        tempExceptions: (Array.isArray(data.tempExceptions) ? data.tempExceptions : [])
            .map(normalizeTempException)
            .filter((entry): entry is SslTempException => entry !== null),
        exactExceptions: (Array.isArray(data.exactExceptions) ? data.exactExceptions : [])
            .map(normalizeExactException)
            .filter((entry): entry is SslExactException => entry !== null),
        audit: (Array.isArray(data.audit) ? data.audit : [])
            .map(normalizeAuditEntry)
            .filter((entry): entry is SslExceptionAuditEntry => entry !== null),
        dismissals
    };
}

export function normalizePreview(raw: unknown): SslExceptionPreview {
    const data = raw && typeof raw === 'object' ? raw as Record<string, unknown> : {};
    return {
        effect: typeof data.effect === 'string' ? data.effect : undefined,
        affectedDevices: normalizeSuggestionDevices(data.affectedDevices),
        warnings: Array.isArray(data.warnings) ? data.warnings.map((entry) => String(entry)) : [],
        conflicts: Array.isArray(data.conflicts)
            ? data.conflicts.filter((entry): entry is Record<string, unknown> => !!entry && typeof entry === 'object')
            : [],
        blocked: data.blocked === true,
        requiresConfirmation: data.requiresConfirmation === true
    };
}

export function normalizeTempResult(raw: unknown): SslTempExceptionResult {
    const data = raw && typeof raw === 'object' ? raw as Record<string, unknown> : {};
    const exception = normalizeTempException(data.exception);
    if (!exception) {
        throw new Error('Invalid temporary exception response');
    }
    return {
        exception,
        auditId: typeof data.auditId === 'string' ? data.auditId : undefined,
        effect: typeof data.effect === 'string' ? data.effect : undefined
    };
}

export function normalizeExactResult(raw: unknown): SslExactExceptionResult {
    const data = raw && typeof raw === 'object' ? raw as Record<string, unknown> : {};
    const exception = normalizeExactException(data.exception);
    if (!exception) {
        throw new Error('Invalid exact exception response');
    }
    return {
        exception,
        auditId: typeof data.auditId === 'string' ? data.auditId : undefined
    };
}

export function sslErrorCode(error: unknown): string | undefined {
    const data = errorData(error);
    const extract = (value: unknown): string | undefined => {
        if (typeof value !== 'string') {
            return undefined;
        }
        const trimmed = value.trim();
        if (trimmed.length === 0) {
            return undefined;
        }
        const match = trimmed.match(/\b([A-Z][A-Z0-9_]{3,})\b/);
        return match ? match[1] : undefined;
    };
    if (typeof data === 'string') {
        return extract(data);
    }
    if (data && typeof data === 'object') {
        const record = data as Record<string, unknown>;
        for (const key of ['code', 'error', 'message', 'detail']) {
            const found = extract(record[key]);
            if (found) {
                return found;
            }
        }
    }
    if (error instanceof Error) {
        return extract(error.message);
    }
    return undefined;
}

export function sslExceptionErrorKey(error: unknown, fallbackKey: string = 'ADMINCONSOLE.SSL_FAILS.ERROR.SAVE_FAILED'): string {
    const code = sslErrorCode(error);
    const status = errorStatus(error);
    if (error instanceof ApiError && status === 0) {
        return 'ADMINCONSOLE.SSL_FAILS.ERROR.OFFLINE';
    }
    switch (code) {
        case 'UNDO_CONFLICT':
            return 'ADMINCONSOLE.SSL_FAILS.ERROR.UNDO_CONFLICT';
        case 'TEMP_EXCEPTION_LIMIT':
            return 'ADMINCONSOLE.SSL_FAILS.ERROR.TEMP_LIMIT';
        case 'TEMP_HOST_LIMIT':
            return 'ADMINCONSOLE.SSL_FAILS.ERROR.TEMP_HOST_LIMIT';
        case 'TEMP_EXCEPTION_EXPIRED':
            return 'ADMINCONSOLE.SSL_FAILS.ERROR.TEMP_EXPIRED';
        case 'TEMP_EXCEPTION_NOT_FOUND':
        case 'EXACT_EXCEPTION_NOT_FOUND':
        case 'AUDIT_NOT_FOUND':
            return 'ADMINCONSOLE.SSL_FAILS.ERROR.NOT_FOUND';
        case 'SSL_EXCEPTION_ARTIFACT_FAILED':
            return 'ADMINCONSOLE.SSL_FAILS.ERROR.ARTIFACT_FAILED';
        case 'SSL_EXCEPTION_SERVICE_UNAVAILABLE':
            return 'ADMINCONSOLE.SSL_FAILS.ERROR.SERVICE_UNAVAILABLE';
        case 'IP_EXACT_ONLY':
            return 'ADMINCONSOLE.SSL_FAILS.ERROR.IP_EXACT_ONLY';
        case 'HOST_REQUIRED':
        case 'INVALID_HOST':
            return 'ADMINCONSOLE.SSL_FAILS.ERROR.INVALID_HOST';
        case 'DEVICE_NOT_FOUND':
        case 'INVALID_DEVICE':
            return 'ADMINCONSOLE.SSL_FAILS.ERROR.DEVICE_NOT_FOUND';
        case 'DEVICE_REQUIRED':
            return 'ADMINCONSOLE.SSL_FAILS.ERROR.DEVICE_REQUIRED';
        case 'LABEL_TOO_LONG':
            return 'ADMINCONSOLE.SSL_FAILS.ERROR.LABEL_TOO_LONG';
        case 'KEY_REQUIRED':
        case 'INVALID_KEY':
            return 'ADMINCONSOLE.SSL_FAILS.ERROR.INVALID_KEY';
        case 'BODY_TOO_LARGE':
            return 'ADMINCONSOLE.SSL_FAILS.ERROR.BODY_TOO_LARGE';
        default:
            break;
    }
    if (status === 409) {
        return 'ADMINCONSOLE.SSL_FAILS.ERROR.CONFLICT';
    }
    if (status === 404) {
        return 'ADMINCONSOLE.SSL_FAILS.ERROR.NOT_FOUND';
    }
    if (status === 410) {
        return 'ADMINCONSOLE.SSL_FAILS.ERROR.TEMP_EXPIRED';
    }
    if (status === 400) {
        return 'ADMINCONSOLE.SSL_FAILS.ERROR.INVALID_INPUT';
    }
    if (status >= 500) {
        return 'ADMINCONSOLE.SSL_FAILS.ERROR.SERVER_ERROR';
    }
    return fallbackKey;
}

export function sslExceptionErrorText(i18n: { t(key: string): string }, error: unknown, fallbackKey?: string): string {
    return i18n.t(sslExceptionErrorKey(error, fallbackKey));
}

export class SslExceptionsService {
    constructor(private readonly api: AdminApiClient) {}

    async getOverview(): Promise<SslExceptionsOverview> {
        const response = await this.api.get<unknown>(SSL_EXCEPTIONS_PATH);
        return normalizeSslExceptionsOverview(response.data);
    }

    async preview(request: SslPreviewRequest): Promise<SslExceptionPreview> {
        const body: Record<string, unknown> = {
            action: request.action,
            host: request.host
        };
        if (Array.isArray(request.deviceIds)) {
            body.deviceIds = request.deviceIds;
        }
        if (typeof request.durationMinutes === 'number') {
            body.durationMinutes = request.durationMinutes;
        }
        const response = await this.api.post<unknown>(SSL_EXCEPTIONS_PREVIEW_PATH, body);
        return normalizePreview(response.data);
    }

    async createTemporary(request: SslTempExceptionRequest): Promise<SslTempExceptionResult> {
        const body: Record<string, unknown> = { host: request.host };
        if (Array.isArray(request.deviceIds)) {
            body.deviceIds = request.deviceIds;
        }
        if (typeof request.durationMinutes === 'number') {
            body.durationMinutes = request.durationMinutes;
        }
        if (typeof request.source === 'string' && request.source.length > 0) {
            body.source = request.source;
        }
        const response = await this.api.post<unknown>(SSL_EXCEPTIONS_TEMPORARY_PATH, body);
        return normalizeTempResult(response.data);
    }

    async revokeTemporary(id: string): Promise<SslTempException> {
        const response = await this.api.delete<unknown>(SSL_EXCEPTIONS_TEMPORARY_PATH + '/' + encodeURIComponent(id));
        const exception = normalizeTempException(response.data);
        if (!exception) {
            throw new Error('Invalid temporary exception response');
        }
        return exception;
    }

    async createExact(request: SslExactExceptionRequest): Promise<SslExactExceptionResult> {
        const body: Record<string, unknown> = { host: request.host };
        if (typeof request.label === 'string' && request.label.trim().length > 0) {
            body.label = request.label.trim();
        }
        const response = await this.api.post<unknown>(SSL_EXCEPTIONS_EXACT_PATH, body);
        return normalizeExactResult(response.data);
    }

    async deleteExact(id: string): Promise<SslExactException> {
        const response = await this.api.delete<unknown>(SSL_EXCEPTIONS_EXACT_PATH + '/' + encodeURIComponent(id));
        const exception = normalizeExactException(response.data);
        if (!exception) {
            throw new Error('Invalid exact exception response');
        }
        return exception;
    }

    async undo(auditId: string): Promise<SslUndoResponse> {
        const response = await this.api.post<SslUndoResponse>(SSL_EXCEPTIONS_UNDO_PATH + '/' + encodeURIComponent(auditId), {});
        const data = response.data && typeof response.data === 'object' ? response.data : {};
        return {
            auditId: typeof data.auditId === 'string' ? data.auditId : auditId,
            action: typeof data.action === 'string' ? data.action : undefined,
            targetId: typeof data.targetId === 'string' ? data.targetId : undefined,
            undone: data.undone === true
        };
    }

    async dismiss(key: string): Promise<ApiResponse<void>> {
        return this.api.post<void>(SSL_SUGGESTIONS_DISMISS_PATH, { key });
    }

    async undismiss(key: string): Promise<ApiResponse<void>> {
        return this.api.delete<void>(SSL_SUGGESTIONS_DISMISS_PATH + '?key=' + encodeURIComponent(key));
    }
}

export function formatRemainingTime(remainingMs: number): string {
    if (!isFinite(remainingMs) || remainingMs <= 0) {
        return '00:00';
    }
    const totalSeconds = Math.ceil(remainingMs / 1000);
    const minutes = Math.floor(totalSeconds / 60);
    const seconds = totalSeconds % 60;
    return String(minutes).padStart(2, '0') + ':' + String(seconds).padStart(2, '0');
}

export function ruleTypeKey(type: string): string {
    switch (type) {
        case 'HTTPS_EXACT':
            return 'ADMINCONSOLE.SSL_FAILS.RULE.TYPE.HTTPS_EXACT';
        case 'HTTPS_TRUSTED_WEBSITE':
            return 'ADMINCONSOLE.SSL_FAILS.RULE.TYPE.HTTPS_TRUSTED_WEBSITE';
        case 'HTTPS_APP':
            return 'ADMINCONSOLE.SSL_FAILS.RULE.TYPE.HTTPS_APP';
        case 'DNS_CENTRAL_ALLOW':
            return 'ADMINCONSOLE.SSL_FAILS.RULE.TYPE.DNS_CENTRAL_ALLOW';
        case 'DNS_LOCAL_ALLOW':
            return 'ADMINCONSOLE.SSL_FAILS.RULE.TYPE.DNS_LOCAL_ALLOW';
        default:
            return 'ADMINCONSOLE.SSL_FAILS.RULE.TYPE.UNKNOWN';
    }
}

export function reasonHintKey(category: SslErrorCategory): string {
    switch (category) {
        case 'CERT_ERROR':
            return 'ADMINCONSOLE.SSL_FAILS.REASON.CERT_ERROR';
        case 'TLS_RESET':
            return 'ADMINCONSOLE.SSL_FAILS.REASON.TLS_RESET';
        default:
            return 'ADMINCONSOLE.SSL_FAILS.REASON.OTHER';
    }
}

export function previewWarningText(
    i18n: { t(key: string, params?: Record<string, unknown>): string },
    warning: string,
    deviceNames: Record<string, string> = {}
): string {
    if (warning === 'HTTPS_INSPECTION_DISABLED') {
        return i18n.t('ADMINCONSOLE.SSL_FAILS.WARNING.HTTPS_INSPECTION_DISABLED');
    }
    if (warning === 'LEGACY_SUBDOMAIN_RULE') {
        return i18n.t('ADMINCONSOLE.SSL_FAILS.WARNING.LEGACY_SUBDOMAIN_RULE');
    }
    if (warning === 'HTTPS_TLS_INSPECTION_UNCHANGED') {
        return i18n.t('ADMINCONSOLE.SSL_FAILS.WARNING.HTTPS_TLS_INSPECTION_UNCHANGED');
    }
    if (warning.startsWith('DEVICE_NO_IP:')) {
        const id = warning.substring('DEVICE_NO_IP:'.length);
        const name = deviceNames[id] || id;
        return i18n.t('ADMINCONSOLE.SSL_FAILS.WARNING.DEVICE_NO_IP', { device: name });
    }
    if (warning.startsWith('DEVICE_DISABLED:')) {
        const id = warning.substring('DEVICE_DISABLED:'.length);
        return i18n.t('ADMINCONSOLE.SSL_FAILS.WARNING.DEVICE_DISABLED', { device: deviceNames[id] || id });
    }
    if (warning.startsWith('DEVICE_PAUSED:')) {
        const id = warning.substring('DEVICE_PAUSED:'.length);
        return i18n.t('ADMINCONSOLE.SSL_FAILS.WARNING.DEVICE_PAUSED', { device: deviceNames[id] || id });
    }
    if (warning === 'HTTPS_NOT_ENABLED') {
        return i18n.t('ADMINCONSOLE.SSL_FAILS.WARNING.HTTPS_NOT_ENABLED');
    }
    if (warning === 'MALWARE_PARENTAL_UNCHANGED') {
        return i18n.t('ADMINCONSOLE.SSL_FAILS.WARNING.MALWARE_PARENTAL_UNCHANGED');
    }
    if (warning === 'CENTRAL_OVERRIDES_LOCAL') {
        return i18n.t('ADMINCONSOLE.SSL_FAILS.WARNING.CENTRAL_OVERRIDES_LOCAL');
    }
    return warning;
}

export function previewHasDeviceNoIp(warnings: string[], deviceIds: string[]): string[] {
    const selected = new Set(deviceIds);
    const missing: string[] = [];
    warnings.forEach((warning) => {
        if (warning.startsWith('DEVICE_NO_IP:')) {
            const id = warning.substring('DEVICE_NO_IP:'.length);
            if (selected.size === 0 || selected.has(id)) {
                missing.push(id);
            }
        }
    });
    return missing;
}

export function auditActionKey(action: string): string {
    switch (action) {
        case 'TEMP_CREATE':
            return 'ADMINCONSOLE.SSL_FAILS.AUDIT.ACTION.TEMP_CREATE';
        case 'TEMP_REVOKE':
            return 'ADMINCONSOLE.SSL_FAILS.AUDIT.ACTION.TEMP_REVOKE';
        case 'EXACT_CREATE':
            return 'ADMINCONSOLE.SSL_FAILS.AUDIT.ACTION.EXACT_CREATE';
        case 'EXACT_DELETE':
            return 'ADMINCONSOLE.SSL_FAILS.AUDIT.ACTION.EXACT_DELETE';
        case 'DISMISS':
            return 'ADMINCONSOLE.SSL_FAILS.AUDIT.ACTION.DISMISS';
        case 'UNDISMISS':
            return 'ADMINCONSOLE.SSL_FAILS.AUDIT.ACTION.UNDISMISS';
        case 'RECORDING_DISABLED':
            return 'ADMINCONSOLE.SSL_FAILS.AUDIT.ACTION.RECORDING_DISABLED';
        default:
            return 'ADMINCONSOLE.SSL_FAILS.AUDIT.ACTION.UNKNOWN';
    }
}
