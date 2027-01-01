import type { I18n } from '../../shared/i18n';
import type { AnalysisContext } from './analysisContext';
import type { AnalysisContextEchoDto, ComparisonDto, SinceBootItemDto } from './statistics';

const PREFIX = 'ADMINCONSOLE.DEVELOPER.STATISTICS.';

export function statisticsKey(path: string): string {
    return PREFIX + path;
}

export function statusKey(status: string | null | undefined): string {
    switch (status) {
        case 'measured':
            return PREFIX + 'STATUS.MEASURED';
        case 'partial':
            return PREFIX + 'STATUS.PARTIAL';
        case 'missing':
            return PREFIX + 'STATUS.MISSING';
        default:
            return PREFIX + 'STATUS.UNKNOWN';
    }
}

const REASON_KEYS: Record<string, string> = {
    no_data: 'NO_DATA',
    source_unavailable: 'SOURCE_UNAVAILABLE',
    no_time_resolution: 'NO_TIME_RESOLUTION',
    not_instrumented: 'NOT_INSTRUMENTED',
    not_window_scoped: 'NOT_WINDOW_SCOPED',
    unsupported_device_filter: 'UNSUPPORTED_DEVICE_FILTER',
    device_filter_partial: 'DEVICE_FILTER_PARTIAL',
    window_too_short: 'WINDOW_TOO_SHORT',
    missing_timestamps: 'MISSING_TIMESTAMPS',
    occurrences_truncated: 'OCCURRENCES_TRUNCATED',
    no_denominator: 'NO_DENOMINATOR',
    bin_resolution: 'BIN_RESOLUTION',
    no_time_dimension: 'NO_TIME_DIMENSION',
    no_time_bins: 'NO_TIME_BINS',
    boundary_partial: 'BOUNDARY_PARTIAL',
    coverage_partial: 'COVERAGE_PARTIAL',
    retention_truncated: 'RETENTION_TRUNCATED',
    partial_sources: 'PARTIAL_SOURCES',
    dropped_events: 'DROPPED_EVENTS',
    scan_truncated: 'SCAN_TRUNCATED',
    recording_disabled: 'RECORDING_DISABLED',
    no_comparison: 'NO_COMPARISON',
    snapshot_only: 'SNAPSHOT_ONLY',
    no_time_series: 'NO_TIME_SERIES'
};

export function reasonKey(reason: string | null | undefined): string | undefined {
    if (!reason) {
        return undefined;
    }
    const key = REASON_KEYS[reason];
    return key ? PREFIX + 'REASONS.' + key : PREFIX + 'REASONS.UNKNOWN';
}

export function comparisonStatusKey(status: string | null | undefined): string {
    if (status === 'ok') {
        return PREFIX + 'COMPARISON.OK';
    }
    if (status === 'insufficientData') {
        return PREFIX + 'COMPARISON.INSUFFICIENT';
    }
    return PREFIX + 'COMPARISON.UNAVAILABLE';
}

export function sinceBootLabelKey(id: string): string {
    const normalized = String(id || '').replace(/[^A-Za-z0-9]+/g, '_').toUpperCase();
    return PREFIX + 'SINCE_BOOT.ITEM.' + normalized;
}

export function sinceBootReferenceKindKey(kind: string | null | undefined): string {
    switch (kind) {
        case 'boot':
            return PREFIX + 'SINCE_BOOT.KIND_BOOT';
        case 'lastRestart':
            return PREFIX + 'SINCE_BOOT.KIND_LAST_RESTART';
        case 'lastFlush':
            return PREFIX + 'SINCE_BOOT.KIND_LAST_FLUSH';
        case 'lastReset':
            return PREFIX + 'SINCE_BOOT.KIND_LAST_RESET';
        case 'recordingStart':
            return PREFIX + 'SINCE_BOOT.KIND_RECORDING_START';
        default:
            return PREFIX + 'SINCE_BOOT.KIND_UNKNOWN';
    }
}

export function torStateKey(state: string | null | undefined): string {
    switch (state) {
        case 'active':
            return PREFIX + 'STATE.TOR_ACTIVE';
        case 'inactive':
            return PREFIX + 'STATE.TOR_INACTIVE';
        case 'unreachable':
            return PREFIX + 'STATE.TOR_UNREACHABLE';
        default:
            return PREFIX + 'STATE.TOR_UNKNOWN';
    }
}

export function updateStateKey(state: string | null | undefined): string {
    switch (state) {
        case 'idle':
            return PREFIX + 'STATE.UPDATE_IDLE';
        case 'updating':
            return PREFIX + 'STATE.UPDATE_UPDATING';
        case 'downloading':
            return PREFIX + 'STATE.UPDATE_DOWNLOADING';
        case 'checking':
            return PREFIX + 'STATE.UPDATE_CHECKING';
        case 'recovering':
            return PREFIX + 'STATE.UPDATE_RECOVERING';
        case 'disabled':
            return PREFIX + 'STATE.UPDATE_DISABLED';
        default:
            return PREFIX + 'STATE.UPDATE_UNKNOWN';
    }
}

export function systemStateKey(state: string | null | undefined): string {
    switch (state) {
        case 'ok':
            return PREFIX + 'STATE.SYSTEM_OK';
        case 'degraded':
            return PREFIX + 'STATE.SYSTEM_DEGRADED';
        default:
            return PREFIX + 'STATE.SYSTEM_UNKNOWN';
    }
}

export function kpiStateKey(id: string, value: unknown): string | undefined {
    if (id === 'tor.state') {
        return torStateKey(typeof value === 'string' ? value : undefined);
    }
    if (id === 'update.state') {
        return updateStateKey(typeof value === 'string' ? value : undefined);
    }
    if (id === 'system.state') {
        return systemStateKey(typeof value === 'string' ? value : undefined);
    }
    return undefined;
}

export function domainStatusKey(status: string | null | undefined): string {
    switch (status) {
        case 'blocked':
            return PREFIX + 'STATE.DOMAIN_BLOCKED';
        case 'partiallyBlocked':
            return PREFIX + 'STATE.DOMAIN_PARTIALLY_BLOCKED';
        case 'allowed':
            return PREFIX + 'STATE.DOMAIN_ALLOWED';
        default:
            return PREFIX + 'STATE.DOMAIN_UNKNOWN';
    }
}

export function httpsCategoryKey(id: string | null | undefined): string {
    switch (id) {
        case 'CERT_ERROR':
            return PREFIX + 'HTTPS.CATEGORY.CERT_ERROR';
        case 'TLS_RESET':
            return PREFIX + 'HTTPS.CATEGORY.TLS_RESET';
        case 'OTHER':
            return PREFIX + 'HTTPS.CATEGORY.OTHER';
        default:
            return PREFIX + 'HTTPS.CATEGORY.UNKNOWN';
    }
}

export function snapshotFieldKey(id: string | null | undefined): string {
    switch (id) {
        case 'ssl.failures.untimed':
            return PREFIX + 'HTTPS.SNAPSHOT_FIELD.UNTIMED';
        case 'ssl.failures.occurrences':
            return PREFIX + 'HTTPS.SNAPSHOT_FIELD.OCCURRENCES';
        case 'tor.bootstrap':
        case 'tor.exit':
        case 'tor.latency':
        case 'tor.lastDisturbance':
        case 'tor.dnsPathDetail':
            return sinceBootLabelKey(id);
        default:
            return PREFIX + 'COMMON.UNKNOWN_FIELD';
    }
}

export function ratingKey(rating: string | null | undefined): string | undefined {
    if (!rating) {
        return undefined;
    }
    const normalized = rating.toUpperCase();
    if (['GOOD', 'MODERATE', 'POOR', 'HIGH', 'MEDIUM', 'LOW', 'FAST', 'AVERAGE', 'SLOW', 'VERY_FAST', 'UNKNOWN'].includes(normalized)) {
        return PREFIX + 'RATING.' + normalized;
    }
    return PREFIX + 'RATING.UNKNOWN';
}

function safeLocale(locale: string): string {
    return locale === 'de' ? 'de-DE' : 'en-US';
}

export function formatStatisticsTimestamp(
    value: string | null | undefined,
    timezone: string | undefined,
    locale: string,
    withSeconds: boolean = false
): string {
    if (!value) {
        return '';
    }
    const date = new Date(value);
    if (Number.isNaN(date.getTime())) {
        return String(value);
    }
    const options: Intl.DateTimeFormatOptions = {
        timeZone: timezone || 'UTC',
        year: 'numeric',
        month: '2-digit',
        day: '2-digit',
        hour: '2-digit',
        minute: '2-digit',
        hour12: false,
        ...(withSeconds ? { second: '2-digit' as const } : {})
    };
    try {
        return new Intl.DateTimeFormat(safeLocale(locale), options).format(date);
    } catch (e) {
        try {
            return new Intl.DateTimeFormat(safeLocale(locale), { ...options, timeZone: 'UTC' }).format(date);
        } catch (e2) {
            return date.toISOString();
        }
    }
}

export function formatStatisticsNumber(
    value: number | string | null | undefined,
    locale: string,
    maximumFractionDigits: number = 2
): string {
    if (value === undefined || value === null || value === '') {
        return '';
    }
    const num = typeof value === 'number' ? value : Number(value);
    if (!Number.isFinite(num)) {
        return String(value);
    }
    return num.toLocaleString(safeLocale(locale), { maximumFractionDigits });
}

export function formatStatisticsDelta(
    comparison: ComparisonDto | null | undefined,
    locale: string
): { delta: string; percent: string } {
    if (!comparison || comparison.status !== 'ok') {
        return { delta: '', percent: '' };
    }
    const deltaValue = comparison.delta;
    const deltaText = typeof deltaValue === 'number'
        ? (deltaValue > 0 ? '+' : '') + formatStatisticsNumber(deltaValue, locale)
        : (deltaValue !== undefined && deltaValue !== null ? String(deltaValue) : '');
    const percent = typeof comparison.deltaPercent === 'number'
        ? (comparison.deltaPercent > 0 ? '+' : '') + formatStatisticsNumber(comparison.deltaPercent, locale) + ' %'
        : '';
    return { delta: deltaText, percent };
}

export function formatBucketSeconds(seconds: number | null | undefined, i18n: I18n): string {
    if (!seconds || !Number.isFinite(seconds)) {
        return i18n.t(PREFIX + 'TOOLBAR.BUCKET_UNKNOWN');
    }
    if (seconds === 60) {
        return i18n.t(PREFIX + 'TOOLBAR.BUCKET_MINUTE');
    }
    if (seconds === 3600) {
        return i18n.t(PREFIX + 'TOOLBAR.BUCKET_HOUR');
    }
    if (seconds === 86400) {
        return i18n.t(PREFIX + 'TOOLBAR.BUCKET_DAY');
    }
    return i18n.t(PREFIX + 'TOOLBAR.BUCKET_SECONDS', { seconds: Math.round(seconds) });
}

export function unitKey(unit: string | null | undefined): string {
    switch (unit) {
        case 'count':
            return PREFIX + 'COMMON.UNIT_COUNT';
        case 'state':
            return PREFIX + 'COMMON.UNIT_STATE';
        case 's':
            return PREFIX + 'COMMON.UNIT_SECONDS';
        case 'ms':
            return PREFIX + 'COMMON.UNIT_MS';
        case 'timestamp':
            return PREFIX + 'COMMON.UNIT_TIMESTAMP';
        default:
            return PREFIX + 'COMMON.UNIT_OTHER';
    }
}

export function requestedCustomRange(context: AnalysisContext): { from: string; to: string } | undefined {
    const range = context.range || {};
    if (range.from && range.to) {
        return { from: range.from, to: range.to };
    }
    return undefined;
}

export function sameInstant(a: string | null | undefined, b: string | null | undefined): boolean {
    if (!a || !b) {
        return false;
    }
    const aMs = Date.parse(a);
    const bMs = Date.parse(b);
    if (Number.isNaN(aMs) || Number.isNaN(bMs)) {
        return a === b;
    }
    return Math.abs(aMs - bMs) < 1000;
}

export function rangeWasClamped(context: AnalysisContext, echo: AnalysisContextEchoDto | null | undefined): boolean {
    if (!echo || !echo.from || !echo.to) {
        return false;
    }
    const custom = requestedCustomRange(context);
    if (custom) {
        return !sameInstant(custom.from, echo.from) || !sameInstant(custom.to, echo.to);
    }
    return false;
}

export function rangeStartsBeforeCapture(
    context: AnalysisContext,
    echo: AnalysisContextEchoDto | null | undefined
): boolean {
    if (!echo?.captureStart) {
        return false;
    }
    const captureMs = Date.parse(echo.captureStart);
    if (Number.isNaN(captureMs)) {
        return false;
    }
    const custom = requestedCustomRange(context);
    if (custom) {
        const fromMs = Date.parse(custom.from);
        return !Number.isNaN(fromMs) && fromMs < captureMs;
    }
    // Preset ranges also start before capture when the effective capture
    // window is shorter than the requested preset; the server clamps from to
    // captureStart in that case.
    return sameInstant(echo.from, echo.captureStart);
}

export function sinceBootItemsFromCache(
    cacheSinceBoot: Record<string, unknown> | null | undefined
): SinceBootItemDto[] {
    if (!cacheSinceBoot || typeof cacheSinceBoot !== 'object') {
        return [];
    }
    const source = cacheSinceBoot as Record<string, unknown>;
    const items: SinceBootItemDto[] = [];
    const add = (suffix: string, unit: string, value: unknown): void => {
        if (value === undefined || value === null) {
            return;
        }
        items.push({
            id: 'dns.cache.' + suffix,
            value: value as number | string,
            unit,
            scope: 'sinceBoot',
            reference: typeof source.reference === 'string' ? source.reference : undefined,
            referenceKind: typeof source.referenceKind === 'string' ? source.referenceKind : undefined,
            status: typeof source.status === 'string' ? source.status : undefined,
            reason: typeof source.reason === 'string' ? source.reason : undefined
        });
    };
    add('restarts', 'count', source.restarts);
    add('flushes', 'count', source.flushes);
    add('lastFlush', 'timestamp', source.lastFlush);
    add('lastRestart', 'timestamp', source.lastRestart);
    return items;
}
