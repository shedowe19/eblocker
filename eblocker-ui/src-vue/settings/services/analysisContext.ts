import { reactive } from 'vue';

export const ANALYSIS_PRESETS = ['15m', '1h', '6h', '24h', '7d'] as const;
export type AnalysisPreset = typeof ANALYSIS_PRESETS[number];

export const ANALYSIS_COMPARE_MODES = ['none', 'previous', 'sameTimeYesterday', 'sameTimeLastWeek'] as const;
export type AnalysisCompare = typeof ANALYSIS_COMPARE_MODES[number];

export const ANALYSIS_UNITS = ['auto', 'minute', 'hour', 'day'] as const;
export type AnalysisUnit = typeof ANALYSIS_UNITS[number];

export const ANALYSIS_SCOPES = ['statistics', 'doctor', 'device-analysis'] as const;
export type AnalysisScope = typeof ANALYSIS_SCOPES[number];

export const ANALYSIS_CONTEXT_SESSION_PREFIX = 'eblocker.analysisContext.v1.';
export const ANALYSIS_CONTEXT_UNAVAILABLE_LABEL = 'nicht verfügbar';
export const ANALYSIS_CONTEXT_UNAVAILABLE_KEY = 'ADMINCONSOLE.DIAGNOSTICS.NOT_AVAILABLE';

export const ANALYSIS_CONTEXT_KEYS = [
    'preset',
    'from',
    'to',
    'compare',
    'unit',
    'deviceId',
    'markerAt',
    'markerLabel'
] as const;

const ROUTE_QUERY_KEYS = new Set(['tab', 'view', 'tool', 'returnTo', 'origin', 'subtab', 'runId']);
const DEFAULT_PRESET: AnalysisPreset = '1h';
const DEFAULT_COMPARE: AnalysisCompare = 'previous';
const DEFAULT_UNIT: AnalysisUnit = 'auto';
const MAX_RETURN_TO_LENGTH = 2048;
const MAX_LABEL_LENGTH = 200;
const MAX_RETURN_TO_DECODE_ROUNDS = 8;
const MAX_DEVICE_ID_LENGTH = 128;

export interface AnalysisRange {
    preset?: AnalysisPreset;
    from?: string;
    to?: string;
}

export interface AnalysisMarker {
    at: string;
    label: string;
}

export interface AnalysisContext {
    range: AnalysisRange;
    compare: AnalysisCompare;
    unit: AnalysisUnit;
    deviceId?: string;
    marker?: AnalysisMarker;
}

export type AnalysisContextPatch = Partial<Omit<AnalysisContext, 'marker'>> & {
    marker?: AnalysisMarker | null;
};

export interface AnalysisContextEnvelope {
    from: string;
    to: string;
    compareFrom: string | null;
    compareTo: string | null;
    bucketSeconds: number;
    timezone: string;
    deviceId: string | null;
    captureStart: string;
    bootTime: string;
    scope: 'window' | 'sinceBoot';
}

export interface ParsedAnalysisContext {
    context: AnalysisContext;
    unsupported: Record<string, string>;
}

export interface AnalysisContextLocation {
    pathname: string;
    search: string;
    hash: string;
}

export interface AnalysisContextStoreOptions {
    scope?: AnalysisScope;
    location?: () => AnalysisContextLocation;
    history?: Pick<History, 'replaceState'> | null;
    storage?: () => Storage | undefined;
    autoSessionFallback?: boolean;
}

export interface AnalysisContextStoreState {
    scope: AnalysisScope;
    context: AnalysisContext;
    unsupported: Record<string, string>;
}

export interface AnalysisContextStore {
    readonly state: AnalysisContextStoreState;
    readonly context: AnalysisContext;
    readonly scope: AnalysisScope;
    readonly unsupported: Record<string, string>;
    readonly unavailableLabel: string;
    hydrateFromQuery(query: Record<string, string>, scope?: AnalysisScope): void;
    hydrateFromRoute(route: { query: Record<string, string> }, scope?: AnalysisScope): void;
    hydrateFromUrl(scope?: AnalysisScope): void;
    restoreFromSession(scope?: AnalysisScope): boolean;
    saveToSession(scope?: AnalysisScope): void;
    update(patch: AnalysisContextPatch | ((context: AnalysisContext) => AnalysisContextPatch)): void;
    reset(options?: { writeUrl?: boolean; clearSession?: boolean }): void;
    toQuery(): Record<string, string>;
    writeUrl(): void;
    isUnsupported(field: string): boolean;
    unavailableLabelFor(field: string): string | undefined;
}

export interface OpenInDoctorOptions {
    returnTo?: string;
    basePath?: string;
    location?: AnalysisContextLocation;
}

export function createDefaultAnalysisContext(): AnalysisContext {
    return {
        range: { preset: DEFAULT_PRESET },
        compare: DEFAULT_COMPARE,
        unit: DEFAULT_UNIT
    };
}

export function isAnalysisPreset(value: unknown): value is AnalysisPreset {
    return typeof value === 'string' && (ANALYSIS_PRESETS as readonly string[]).includes(value);
}

export function isAnalysisCompare(value: unknown): value is AnalysisCompare {
    return typeof value === 'string' && (ANALYSIS_COMPARE_MODES as readonly string[]).includes(value);
}

export function isAnalysisUnit(value: unknown): value is AnalysisUnit {
    return typeof value === 'string' && (ANALYSIS_UNITS as readonly string[]).includes(value);
}

export function isAnalysisScope(value: unknown): value is AnalysisScope {
    return typeof value === 'string' && (ANALYSIS_SCOPES as readonly string[]).includes(value);
}

function isValidDeviceId(value: string): boolean {
    return value.length > 0
        && value.length <= MAX_DEVICE_ID_LENGTH
        && /^[A-Za-z0-9:._-]+$/.test(value);
}

function normalizeDeviceId(value: unknown): string | undefined {
    if (typeof value !== 'string') {
        return undefined;
    }
    const trimmed = value.trim();
    if (trimmed.length === 0 || trimmed.toLowerCase() === 'all') {
        return undefined;
    }
    return isValidDeviceId(trimmed) ? trimmed : undefined;
}

function isTimestamp(value: string): boolean {
    return value.length > 0 && value.length <= 64 && !Number.isNaN(Date.parse(value));
}

function normalizeRange(range: AnalysisRange | undefined): AnalysisRange {
    if (!range) {
        return { preset: DEFAULT_PRESET };
    }
    const from = typeof range.from === 'string' ? range.from.trim() : '';
    const to = typeof range.to === 'string' ? range.to.trim() : '';
    if (from || to) {
        if (from && to && isTimestamp(from) && isTimestamp(to) && Date.parse(from) < Date.parse(to)) {
            return { from, to };
        }
        if (isAnalysisPreset(range.preset)) {
            return { preset: range.preset };
        }
        return { preset: DEFAULT_PRESET };
    }
    return { preset: isAnalysisPreset(range.preset) ? range.preset : DEFAULT_PRESET };
}

function normalizeContext(context: AnalysisContext | undefined | null): AnalysisContext {
    const next = createDefaultAnalysisContext();
    if (!context) {
        return next;
    }
    next.range = normalizeRange(context.range);
    next.compare = isAnalysisCompare(context.compare) ? context.compare : DEFAULT_COMPARE;
    next.unit = isAnalysisUnit(context.unit) ? context.unit : DEFAULT_UNIT;
    const deviceId = normalizeDeviceId(context.deviceId);
    if (deviceId) {
        next.deviceId = deviceId;
    }
    if (context.marker && typeof context.marker.at === 'string' && isTimestamp(context.marker.at)) {
        const label = typeof context.marker.label === 'string' ? context.marker.label.slice(0, MAX_LABEL_LENGTH) : '';
        next.marker = { at: context.marker.at, label };
    }
    return next;
}

function cloneContext(context: AnalysisContext): AnalysisContext {
    const copy: AnalysisContext = {
        range: { ...context.range },
        compare: context.compare,
        unit: context.unit
    };
    if (context.deviceId) {
        copy.deviceId = context.deviceId;
    }
    if (context.marker) {
        copy.marker = { ...context.marker };
    }
    return copy;
}

function parseQuery(query: Record<string, string> | undefined | null): ParsedAnalysisContext {
    const context = createDefaultAnalysisContext();
    const unsupported: Record<string, string> = {};
    if (!query) {
        return { context, unsupported };
    }
    const raw = (key: string): string | undefined => {
        const value = query[key];
        return typeof value === 'string' ? value : undefined;
    };

    const fromRaw = raw('from');
    const toRaw = raw('to');
    const hasFrom = typeof fromRaw === 'string' && fromRaw.trim().length > 0;
    const hasTo = typeof toRaw === 'string' && toRaw.trim().length > 0;
    if (hasFrom && hasTo) {
        const from = fromRaw!.trim();
        const to = toRaw!.trim();
        if (isTimestamp(from) && isTimestamp(to) && Date.parse(from) < Date.parse(to)) {
            context.range = { from, to };
        } else {
            unsupported.from = fromRaw!;
            unsupported.to = toRaw!;
            const presetRaw = raw('preset');
            if (presetRaw !== undefined && presetRaw !== '') {
                if (isAnalysisPreset(presetRaw)) {
                    context.range = { preset: presetRaw };
                } else {
                    unsupported.preset = presetRaw;
                }
            }
        }
    } else {
        if (hasFrom) {
            unsupported.from = fromRaw!;
        }
        if (hasTo) {
            unsupported.to = toRaw!;
        }
        const presetRaw = raw('preset');
        if (presetRaw !== undefined && presetRaw !== '') {
            if (isAnalysisPreset(presetRaw)) {
                context.range = { preset: presetRaw };
            } else {
                unsupported.preset = presetRaw;
            }
        }
    }

    const compareRaw = raw('compare');
    if (compareRaw !== undefined && compareRaw !== '') {
        if (isAnalysisCompare(compareRaw)) {
            context.compare = compareRaw;
        } else {
            unsupported.compare = compareRaw;
        }
    }

    const unitRaw = raw('unit');
    if (unitRaw !== undefined && unitRaw !== '') {
        if (isAnalysisUnit(unitRaw)) {
            context.unit = unitRaw;
        } else {
            unsupported.unit = unitRaw;
        }
    }

    const deviceIdRaw = raw('deviceId');
    if (deviceIdRaw !== undefined && deviceIdRaw.trim().length > 0) {
        const normalized = normalizeDeviceId(deviceIdRaw);
        if (normalized) {
            context.deviceId = normalized;
        } else if (deviceIdRaw.trim().toLowerCase() === 'all') {
            delete context.deviceId;
        } else {
            unsupported.deviceId = deviceIdRaw;
        }
    }

    const markerAtRaw = raw('markerAt');
    const markerLabelRaw = raw('markerLabel');
    if (markerAtRaw !== undefined && markerAtRaw !== '') {
        if (isTimestamp(markerAtRaw)) {
            if (markerLabelRaw !== undefined && markerLabelRaw.length > MAX_LABEL_LENGTH) {
                unsupported.markerLabel = markerLabelRaw;
                context.marker = { at: markerAtRaw, label: '' };
            } else {
                context.marker = { at: markerAtRaw, label: markerLabelRaw ?? '' };
            }
        } else {
            unsupported.markerAt = markerAtRaw;
            if (markerLabelRaw !== undefined && markerLabelRaw !== '') {
                unsupported.markerLabel = markerLabelRaw;
            }
        }
    } else if (markerLabelRaw !== undefined && markerLabelRaw !== '') {
        unsupported.markerLabel = markerLabelRaw;
    }

    Object.keys(query).forEach((key) => {
        if ((ANALYSIS_CONTEXT_KEYS as readonly string[]).includes(key) || ROUTE_QUERY_KEYS.has(key)) {
            return;
        }
        const value = query[key];
        if (typeof value === 'string') {
            unsupported[key] = value;
        }
    });

    return { context, unsupported };
}

export function serializeAnalysisContextQuery(context: AnalysisContext): Record<string, string> {
    const normalized = normalizeContext(context);
    const query: Record<string, string> = {};
    if (normalized.range.from || normalized.range.to) {
        if (normalized.range.from) {
            query.from = normalized.range.from;
        }
        if (normalized.range.to) {
            query.to = normalized.range.to;
        }
    } else {
        query.preset = normalized.range.preset ?? DEFAULT_PRESET;
    }
    query.compare = normalized.compare;
    query.unit = normalized.unit;
    if (normalized.deviceId) {
        query.deviceId = normalized.deviceId;
    }
    if (normalized.marker) {
        query.markerAt = normalized.marker.at;
        if (normalized.marker.label) {
            query.markerLabel = normalized.marker.label;
        }
    }
    return query;
}

export function parseAnalysisContextQuery(query: Record<string, string> | undefined | null): ParsedAnalysisContext {
    return parseQuery(query);
}

export function analysisContextSessionKey(scope: AnalysisScope): string {
    return ANALYSIS_CONTEXT_SESSION_PREFIX + scope;
}

function encodeQuery(query: Record<string, string>): string {
    return Object.keys(query)
        .filter((key) => query[key] !== undefined && query[key] !== null && query[key] !== '')
        .map((key) => encodeURIComponent(key) + '=' + encodeURIComponent(query[key]))
        .join('&');
}

function decodeQuery(queryString: string): Record<string, string> {
    const result: Record<string, string> = {};
    if (!queryString) {
        return result;
    }
    queryString.split('&').forEach((pair) => {
        if (!pair) {
            return;
        }
        const index = pair.indexOf('=');
        const rawKey = index === -1 ? pair : pair.slice(0, index);
        const rawValue = index === -1 ? '' : pair.slice(index + 1);
        try {
            result[decodeURIComponent(rawKey.replace(/\+/g, ' '))] =
                decodeURIComponent(rawValue.replace(/\+/g, ' '));
        } catch (e) {
            result[rawKey] = rawValue;
        }
    });
    return result;
}

function locationQuery(location: AnalysisContextLocation): Record<string, string> {
    const hash = location.hash || '';
    const queryIndex = hash.indexOf('?');
    if (queryIndex !== -1) {
        return decodeQuery(hash.slice(queryIndex + 1));
    }
    if (location.search && location.search.startsWith('?')) {
        return decodeQuery(location.search.slice(1));
    }
    return {};
}

function buildLocationUrl(location: AnalysisContextLocation, query: Record<string, string>): string {
    const qs = encodeQuery(query);
    const hash = location.hash || '';
    if (hash.length > 1) {
        const hashPath = hash.split('?')[0];
        return location.pathname + location.search + hashPath + (qs ? '?' + qs : '');
    }
    return location.pathname + (qs ? '?' + qs : '');
}

function currentLocationFromWindow(): AnalysisContextLocation {
    if (typeof window === 'undefined') {
        return { pathname: '/', search: '', hash: '' };
    }
    return {
        pathname: window.location.pathname,
        search: window.location.search,
        hash: window.location.hash
    };
}

function currentStorage(storageProvider: (() => Storage | undefined) | undefined): Storage | undefined {
    try {
        if (storageProvider) {
            return storageProvider();
        }
        return typeof sessionStorage !== 'undefined' ? sessionStorage : undefined;
    } catch (e) {
        return undefined;
    }
}

function replaceContext(target: AnalysisContext, next: AnalysisContext): void {
    target.range = { ...next.range };
    target.compare = next.compare;
    target.unit = next.unit;
    if (next.deviceId) {
        target.deviceId = next.deviceId;
    } else {
        delete target.deviceId;
    }
    if (next.marker) {
        target.marker = { ...next.marker };
    } else {
        delete target.marker;
    }
}

function replaceUnsupported(target: Record<string, string>, next: Record<string, string>): void {
    Object.keys(target).forEach((key) => delete target[key]);
    Object.assign(target, next);
}

function hasAnalysisKeys(query: Record<string, string>): boolean {
    return ANALYSIS_CONTEXT_KEYS.some((key) => Object.prototype.hasOwnProperty.call(query, key));
}

export function createAnalysisContextStore(options: AnalysisContextStoreOptions = {}): AnalysisContextStore {
    const initialScope = isAnalysisScope(options.scope) ? options.scope : 'statistics';
    const state = reactive<AnalysisContextStoreState>({
        scope: initialScope,
        context: createDefaultAnalysisContext(),
        unsupported: {}
    });
    const autoSessionFallback = options.autoSessionFallback !== false;
    const resolveLocation = options.location ?? currentLocationFromWindow;
    const resolveHistory = (): Pick<History, 'replaceState'> | null => {
        if (options.history !== undefined) {
            return options.history;
        }
        return typeof window !== 'undefined' ? window.history : null;
    };
    const resolveStorage = () => currentStorage(options.storage);

    const saveSession = (scope: AnalysisScope): void => {
        const storage = resolveStorage();
        if (!storage) {
            return;
        }
        try {
            storage.setItem(analysisContextSessionKey(scope), JSON.stringify({
                v: 1,
                context: cloneContext(state.context),
                unsupported: { ...state.unsupported }
            }));
        } catch (e) {
            // storage can be unavailable in private mode; URL remains the source of truth
        }
    };

    const loadSession = (scope: AnalysisScope): ParsedAnalysisContext | undefined => {
        const storage = resolveStorage();
        if (!storage) {
            return undefined;
        }
        try {
            const raw = storage.getItem(analysisContextSessionKey(scope));
            if (!raw) {
                return undefined;
            }
            const parsed = JSON.parse(raw) as { context?: AnalysisContext; unsupported?: Record<string, string> };
            if (!parsed || typeof parsed !== 'object') {
                return undefined;
            }
            const unsupported: Record<string, string> = {};
            if (parsed.unsupported && typeof parsed.unsupported === 'object') {
                Object.keys(parsed.unsupported).forEach((key) => {
                    if (typeof parsed.unsupported![key] === 'string') {
                        unsupported[key] = parsed.unsupported![key];
                    }
                });
            }
            return { context: normalizeContext(parsed.context), unsupported };
        } catch (e) {
            return undefined;
        }
    };

    const writeUrlInternal = (clearedKeys: string[] = []): void => {
        const location = resolveLocation();
        const query = locationQuery(location);
        const serialized = serializeAnalysisContextQuery(state.context);
        const merged: Record<string, string> = { ...query };
        (ANALYSIS_CONTEXT_KEYS as readonly string[]).forEach((key) => delete merged[key]);
        clearedKeys.forEach((key) => delete merged[key]);
        Object.assign(merged, serialized);
        Object.assign(merged, state.unsupported);
        const url = buildLocationUrl(location, merged);
        const history = resolveHistory();
        if (history && typeof history.replaceState === 'function') {
            try {
                history.replaceState(null, '', url);
            } catch (e) {
                // ignore history failures in restricted environments
            }
        }
    };

    const writeUrl = (): void => writeUrlInternal();

    const store: AnalysisContextStore = {
        state,
        get context() {
            return state.context;
        },
        get scope() {
            return state.scope;
        },
        get unsupported() {
            return state.unsupported;
        },
        get unavailableLabel() {
            return ANALYSIS_CONTEXT_UNAVAILABLE_LABEL;
        },
        hydrateFromQuery(query: Record<string, string>, scope?: AnalysisScope): void {
            const targetScope = scope ?? state.scope;
            state.scope = targetScope;
            const parsed = parseQuery(query);
            let effective = parsed;
            if (autoSessionFallback && !hasAnalysisKeys(query)) {
                const session = loadSession(targetScope);
                if (session) {
                    effective = {
                        context: session.context,
                        unsupported: { ...session.unsupported, ...parsed.unsupported }
                    };
                }
            }
            replaceContext(state.context, effective.context);
            replaceUnsupported(state.unsupported, effective.unsupported);
            saveSession(targetScope);
        },
        hydrateFromRoute(route: { query: Record<string, string> }, scope?: AnalysisScope): void {
            store.hydrateFromQuery(route && route.query ? route.query : {}, scope);
        },
        hydrateFromUrl(scope?: AnalysisScope): void {
            const location = resolveLocation();
            store.hydrateFromQuery(locationQuery(location), scope);
        },
        restoreFromSession(scope?: AnalysisScope): boolean {
            const targetScope = scope ?? state.scope;
            const session = loadSession(targetScope);
            if (!session) {
                return false;
            }
            replaceContext(state.context, session.context);
            replaceUnsupported(state.unsupported, session.unsupported);
            return true;
        },
        saveToSession(scope?: AnalysisScope): void {
            saveSession(scope ?? state.scope);
        },
        update(patch: AnalysisContextPatch | ((context: AnalysisContext) => AnalysisContextPatch)): void {
            const next = cloneContext(state.context);
            const changes = typeof patch === 'function' ? patch(cloneContext(next)) : patch;
            if (changes) {
                if (changes.range !== undefined) {
                    next.range = normalizeRange(changes.range);
                    delete state.unsupported.preset;
                    delete state.unsupported.from;
                    delete state.unsupported.to;
                }
                if (changes.compare !== undefined) {
                    next.compare = isAnalysisCompare(changes.compare) ? changes.compare : next.compare;
                    if (isAnalysisCompare(changes.compare)) {
                        delete state.unsupported.compare;
                    }
                }
                if (changes.unit !== undefined) {
                    next.unit = isAnalysisUnit(changes.unit) ? changes.unit : next.unit;
                    if (isAnalysisUnit(changes.unit)) {
                        delete state.unsupported.unit;
                    }
                }
                if (Object.prototype.hasOwnProperty.call(changes, 'deviceId')) {
                    const deviceId = normalizeDeviceId(changes.deviceId);
                    if (deviceId) {
                        next.deviceId = deviceId;
                    } else {
                        delete next.deviceId;
                    }
                    delete state.unsupported.deviceId;
                }
                if (Object.prototype.hasOwnProperty.call(changes, 'marker')) {
                    const marker = changes.marker;
                    if (marker && typeof marker.at === 'string' && isTimestamp(marker.at)) {
                        const label = typeof marker.label === 'string' ? marker.label.slice(0, MAX_LABEL_LENGTH) : '';
                        next.marker = { at: marker.at, label };
                    } else {
                        delete next.marker;
                    }
                    delete state.unsupported.markerAt;
                    delete state.unsupported.markerLabel;
                }
            }
            const normalized = normalizeContext(next);
            replaceContext(state.context, normalized);
            writeUrl();
            saveSession(state.scope);
        },
        reset(resetOptions?: { writeUrl?: boolean; clearSession?: boolean }): void {
            const clearedUnsupportedKeys = Object.keys(state.unsupported);
            replaceContext(state.context, createDefaultAnalysisContext());
            replaceUnsupported(state.unsupported, {});
            if (resetOptions && resetOptions.clearSession === false) {
                saveSession(state.scope);
            } else {
                const storage = resolveStorage();
                try {
                    storage?.removeItem(analysisContextSessionKey(state.scope));
                } catch (e) {
                    // ignore storage failures
                }
            }
            if (!resetOptions || resetOptions.writeUrl !== false) {
                writeUrlInternal(clearedUnsupportedKeys);
            }
        },
        toQuery(): Record<string, string> {
            return { ...serializeAnalysisContextQuery(state.context), ...state.unsupported };
        },
        writeUrl,
        isUnsupported(field: string): boolean {
            return Object.prototype.hasOwnProperty.call(state.unsupported, field);
        },
        unavailableLabelFor(field: string): string | undefined {
            return store.isUnsupported(field) ? ANALYSIS_CONTEXT_UNAVAILABLE_LABEL : undefined;
        }
    };

    return store;
}

export function isSafeReturnTo(value: unknown): value is string {
    if (typeof value !== 'string') {
        return false;
    }
    if (value.length === 0 || value.length > MAX_RETURN_TO_LENGTH) {
        return false;
    }
    if (/[\u0000-\u0020\u007f]/.test(value) || !hasSafeReturnToShape(value)) {
        return false;
    }
    if (!(value.startsWith('/') || value.startsWith('#') || value.startsWith('?'))) {
        return false;
    }
    let decoded = value;
    for (let round = 0; round < MAX_RETURN_TO_DECODE_ROUNDS; round++) {
        let next: string;
        try {
            next = decodeURIComponent(decoded);
        } catch (e) {
            return false;
        }
        if (next === decoded) {
            return hasSafeReturnToShape(decoded) && !/[\u0000-\u001f\u007f]/.test(decoded);
        }
        if (!hasSafeReturnToShape(next) || /[\u0000-\u001f\u007f]/.test(next)) {
            return false;
        }
        decoded = next;
    }
    // Reject values that never reach a stable decoding (excessively nested encoding).
    return false;
}

function hasSafeReturnToShape(value: string): boolean {
    return !value.includes('\\')
        && !value.startsWith('//')
        && !/^[A-Za-z][A-Za-z0-9+.-]*:/.test(value)
        && !value.includes('..');
}

export function relativeCurrentRoute(location?: AnalysisContextLocation): string {
    const resolved = location ?? (typeof window !== 'undefined'
        ? {
            pathname: window.location.pathname,
            search: window.location.search,
            hash: window.location.hash
        }
        : { pathname: '/', search: '', hash: '' });
    return resolved.pathname + resolved.search + resolved.hash;
}

/*
 * Converts a validated relative returnTo value into a same-document hash
 * target (for history/hash navigation). Returns null when the value is
 * unsafe or cannot be mapped to an in-app route.
 */
export function returnToHashTarget(value: unknown): string | null {
    if (!isSafeReturnTo(value)) {
        return null;
    }
    const trimmed = value.trim();
    if (trimmed.startsWith('#!/')) {
        return trimmed;
    }
    if (trimmed.startsWith('#/')) {
        return '#!/' + trimmed.slice(2);
    }
    if (trimmed.startsWith('/settings/#')) {
        const index = trimmed.indexOf('#');
        return returnToHashTarget(trimmed.slice(index));
    }
    if (trimmed.startsWith('/')) {
        return '#!/' + trimmed.replace(/^\/+/, '');
    }
    return null;
}

export const DOCTOR_ORIGIN_QUERY_KEYS = [
    'tab',
    'view',
    'tool',
    'subtab',
    'returnTo',
    'origin',
    'preset',
    'from',
    'to',
    'compare',
    'unit',
    'deviceId',
    'markerAt',
    'markerLabel'
] as const;

const ORIGIN_QUERY_KEY_SET = new Set<string>(DOCTOR_ORIGIN_QUERY_KEYS);
const MAX_ORIGIN_URL_LENGTH = 2048;
const MAX_ORIGIN_RETURN_TO_DEPTH = 4;

function decodeOriginPart(value: string): string | null {
    try {
        return decodeURIComponent(value.replace(/\+/g, ' '));
    } catch (e) {
        return null;
    }
}

function isValidOriginContextValue(key: string, value: string): boolean {
    switch (key) {
        case 'tab':
        case 'view':
        case 'tool':
        case 'subtab':
        case 'origin':
            return value.length <= 200 && /^[A-Za-z0-9._:\/-]*$/.test(value);
        case 'preset':
            return isAnalysisPreset(value);
        case 'compare':
            return isAnalysisCompare(value);
        case 'unit':
            return isAnalysisUnit(value);
        case 'deviceId':
            return value === '' || value === 'all' || isValidDeviceId(value);
        case 'from':
        case 'to':
        case 'markerAt':
            return isTimestamp(value);
        case 'markerLabel':
            return value.length <= MAX_LABEL_LENGTH && !/[\u0000-\u001f\u007f]/.test(value);
        default:
            return false;
    }
}

/*
 * Normalises a relative origin/returnTo URL to the backend origin query
 * allowlist (DiagnosticRunService.validateOriginQuery). Statistics pages keep
 * unknown query keys in their own URL; those keys are dropped here so a run
 * start never fails with invalidOrigin. Nested returnTo values are sanitised
 * recursively with a bounded depth.
 */
export function sanitizeDoctorOriginUrl(value: unknown, depth: number = 0): string | undefined {
    if (!isSafeReturnTo(value) || depth > MAX_ORIGIN_RETURN_TO_DEPTH) {
        return undefined;
    }
    const trimmed = value.trim();
    const queryIndex = trimmed.indexOf('?');
    if (queryIndex === -1) {
        return trimmed.length <= MAX_ORIGIN_URL_LENGTH ? trimmed : undefined;
    }
    const base = trimmed.slice(0, queryIndex);
    const rawQuery = trimmed.slice(queryIndex + 1);
    const seen = new Set<string>();
    const pairs: string[] = [];
    rawQuery.split('&').forEach((rawPair) => {
        if (!rawPair) {
            return;
        }
        const equals = rawPair.indexOf('=');
        const rawKey = equals === -1 ? rawPair : rawPair.slice(0, equals);
        const rawValue = equals === -1 ? '' : rawPair.slice(equals + 1);
        const key = decodeOriginPart(rawKey);
        const decodedValue = decodeOriginPart(rawValue);
        if (key === null || decodedValue === null || !ORIGIN_QUERY_KEY_SET.has(key) || seen.has(key)) {
            return;
        }
        let normalizedValue = decodedValue;
        if (key === 'returnTo') {
            const nested = sanitizeDoctorOriginUrl(decodedValue, depth + 1);
            if (!nested) {
                return;
            }
            normalizedValue = nested;
        } else if (!isValidOriginContextValue(key, decodedValue)) {
            return;
        }
        seen.add(key);
        pairs.push(encodeURIComponent(key) + '=' + encodeURIComponent(normalizedValue));
    });
    const result = base + (pairs.length > 0 ? '?' + pairs.join('&') : '');
    return result.length <= MAX_ORIGIN_URL_LENGTH ? result : undefined;
}

export function openInDoctor(tool: string, context: AnalysisContext, options: OpenInDoctorOptions = {}): string {
    if (typeof tool !== 'string' || tool.trim().length === 0) {
        throw new Error('tool must not be empty');
    }
    const location = options.location ?? (typeof window !== 'undefined' ? currentLocationFromWindow() : undefined);
    const params = new URLSearchParams();
    params.set('view', 'tools');
    params.set('tool', tool.trim());
    const contextQuery = serializeAnalysisContextQuery(context);
    Object.keys(contextQuery).forEach((key) => params.set(key, contextQuery[key]));
    const candidate = options.returnTo !== undefined
        ? options.returnTo
        : (location ? relativeCurrentRoute(location) : undefined);
    if (candidate && isSafeReturnTo(candidate)) {
        params.set('returnTo', candidate);
    }
    return (options.basePath ?? '/settings/#!/doctor') + '?' + params.toString();
}

export const analysisContextStore = createAnalysisContextStore();
