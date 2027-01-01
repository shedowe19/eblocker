import {
    DEVICE_ANALYSIS_STAGES,
    type DeviceAnalysisComparisonMetric,
    type DeviceAnalysisEvent,
    type DeviceAnalysisException,
    type DeviceAnalysisOperationGroup,
    type DeviceAnalysisRuleResolution,
    type DeviceAnalysisSource,
    type DeviceAnalysisStandaloneEntry,
    type DeviceAnalysisTimelineEntry,
    type DiagnosticRunMarker
} from '../../../services/diagnosticTools';

export const DEVICE_ANALYSIS_KEY_PREFIX = 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.';

export function deviceAnalysisKey(...parts: string[]): string {
    return DEVICE_ANALYSIS_KEY_PREFIX + parts.join('.');
}

export function isNormalizedStage(stage: unknown): boolean {
    return typeof stage === 'string'
        && (DEVICE_ANALYSIS_STAGES as readonly string[]).includes(stage.toUpperCase());
}

export function stageLabelKey(stage: unknown): string {
    const normalized = typeof stage === 'string' ? stage.trim().toUpperCase() : '';
    if ((DEVICE_ANALYSIS_STAGES as readonly string[]).includes(normalized)) {
        return deviceAnalysisKey('STAGE', normalized);
    }
    return '';
}

export function decisionLabelKey(decision: unknown): string {
    const normalized = typeof decision === 'string' ? decision.trim().toLowerCase() : '';
    const known = new Set([
        'blocked', 'allowed', 'passed', 'timeout', 'reset', 'error', 'exception',
        'exception_created', 'exception_ended', 'exception_expired',
        'none', 'unknown', 'fallback', 'abort'
    ]);
    if (known.has(normalized)) {
        return deviceAnalysisKey('DECISION', normalized.toUpperCase());
    }
    return '';
}

export function sourceReasonLabelKey(reason: unknown): string {
    const normalized = typeof reason === 'string' ? reason.trim().toLowerCase() : '';
    const known = new Set([
        'not_instrumented', 'device_not_routed', 'no_data', 'dropped',
        'expired', 'privacy_disabled', 'unknown'
    ]);
    if (known.has(normalized)) {
        return deviceAnalysisKey('SOURCE_REASON', normalized.toUpperCase());
    }
    return deviceAnalysisKey('SOURCE_REASON', 'UNKNOWN');
}

export function availabilityLabelKey(value: unknown): string {
    const normalized = typeof value === 'string' ? value.trim().toLowerCase() : '';
    const known = new Set([
        'measured', 'not_instrumented', 'no_data', 'dropped', 'expired', 'privacy_disabled'
    ]);
    if (known.has(normalized)) {
        return deviceAnalysisKey('AVAILABILITY', normalized.toUpperCase());
    }
    return '';
}

export function eventSourceLabelKey(value: unknown): string {
    const normalized = typeof value === 'string' ? value.trim().toLowerCase() : '';
    const mapping: Record<string, string> = {
        'request-handler': 'REQUEST_HANDLER',
        'pattern': 'PATTERN',
        'icap': 'ICAP',
        'tor-probe': 'TOR_PROBE',
        'run-api': 'RUN_API',
        'tls-forwarder': 'TLS_FORWARDER',
        'quic-proxy': 'QUIC_PROXY'
    };
    if (mapping[normalized]) {
        return deviceAnalysisKey('SOURCE', mapping[normalized]);
    }
    return '';
}

export function availabilityText(value: unknown, i18n: { has(key: string): boolean; t(key: string, params?: Record<string, unknown>): string }): string {
    const label = typeof value === 'string' ? value.trim() : '';
    const key = availabilityLabelKey(label);
    if (key && i18n.has(key)) {
        return i18n.t(key);
    }
    return i18n.t(deviceAnalysisKey('AVAILABILITY', 'UNKNOWN_VALUE'), { value: label });
}

export function eventSourceText(value: unknown, i18n: { has(key: string): boolean; t(key: string, params?: Record<string, unknown>): string }): string {
    const label = typeof value === 'string' ? value.trim() : '';
    const key = eventSourceLabelKey(label);
    if (key && i18n.has(key)) {
        return i18n.t(key);
    }
    return i18n.t(deviceAnalysisKey('SOURCE', 'UNKNOWN_VALUE'), { value: label });
}

export function ruleVerificationKey(verification: unknown): string {
    const normalized = typeof verification === 'string' ? verification.trim().toLowerCase() : '';
    const known = new Set([
        'verified_present', 'verified_absent', 'not_verifiable_indexed',
        'list_disabled', 'list_not_loaded', 'not_verifiable_empty_store',
        'not_verifiable', 'no_rule_id', 'no_list_id', 'not_available', 'lookup_failed'
    ]);
    if (known.has(normalized)) {
        return deviceAnalysisKey('RULE', 'VERIFICATION_' + normalized.toUpperCase());
    }
    return '';
}

export function exceptionLayerLabelKey(layer: unknown): string {
    const normalized = typeof layer === 'string' ? layer.trim().toLowerCase() : '';
    const mapping: Record<string, string> = {
        dns: 'DNS',
        pattern: 'PATTERN',
        https: 'HTTPS',
        pf: 'PF'
    };
    if (mapping[normalized]) {
        return deviceAnalysisKey('EXCEPTION', 'LAYER_' + mapping[normalized]);
    }
    return '';
}

export function exceptionStatusKey(status: unknown): string {
    const normalized = typeof status === 'string' ? status.trim().toUpperCase() : '';
    if (normalized === 'ACTIVE' || normalized === 'ENDED' || normalized === 'EXPIRED') {
        return deviceAnalysisKey('EXCEPTION', 'STATUS_' + normalized);
    }
    return deviceAnalysisKey('EXCEPTION', 'STATUS_UNKNOWN');
}

export function exceptionEndReasonKey(reason: unknown): string {
    const normalized = typeof reason === 'string' ? reason.trim().toLowerCase() : '';
    const known = new Set(['manual', 'expired', 'run_end', 'run_cancel', 'run_expire', 'restart', 'run_failed']);
    if (known.has(normalized)) {
        return deviceAnalysisKey('EXCEPTION', 'END_REASON_' + normalized.toUpperCase());
    }
    return '';
}

export function isOperationGroup(entry: DeviceAnalysisTimelineEntry | null | undefined): entry is DeviceAnalysisOperationGroup {
    return !!entry && (entry as DeviceAnalysisOperationGroup).kind === 'operation';
}

export function isStandaloneEntry(entry: DeviceAnalysisTimelineEntry | null | undefined): entry is DeviceAnalysisStandaloneEntry {
    return !!entry && (entry as DeviceAnalysisStandaloneEntry).kind === 'event' && !!(entry as DeviceAnalysisStandaloneEntry).event;
}

export function eventSortValue(event: DeviceAnalysisEvent | null | undefined): [number, number] {
    const ts = event && typeof event.ts === 'string' ? Date.parse(event.ts) : Number.NaN;
    return [
        Number.isNaN(ts) ? Number.MAX_SAFE_INTEGER : ts,
        typeof event?.seq === 'number' ? event!.seq : Number.MAX_SAFE_INTEGER
    ];
}

export function sortedGroupEvents(group: DeviceAnalysisOperationGroup): DeviceAnalysisEvent[] {
    const events = Array.isArray(group.events) ? group.events.slice() : [];
    return events.sort((a, b) => {
        const [aTs, aSeq] = eventSortValue(a);
        const [bTs, bSeq] = eventSortValue(b);
        return aTs !== bTs ? aTs - bTs : aSeq - bSeq;
    });
}

export function groupOverlapsWindow(
    group: DeviceAnalysisOperationGroup,
    fromMs: number,
    toMs: number
): boolean {
    const times: number[] = [];
    [group.startedAt, group.endedAt].forEach((value) => {
        if (typeof value === 'string') {
            const parsed = Date.parse(value);
            if (!Number.isNaN(parsed)) {
                times.push(parsed);
            }
        }
    });
    (Array.isArray(group.events) ? group.events : []).forEach((event) => {
        if (typeof event.ts === 'string') {
            const parsed = Date.parse(event.ts);
            if (!Number.isNaN(parsed)) {
                times.push(parsed);
            }
        }
    });
    if (times.length === 0) {
        return true;
    }
    const start = Math.min(...times);
    const end = Math.max(...times);
    return start <= toMs && end >= fromMs;
}

export function eventInWindow(event: DeviceAnalysisEvent | null | undefined, fromMs: number, toMs: number): boolean {
    if (!event || typeof event.ts !== 'string') {
        return true;
    }
    const parsed = Date.parse(event.ts);
    if (Number.isNaN(parsed)) {
        return true;
    }
    return parsed >= fromMs && parsed <= toMs;
}

export function markerDisplayLabel(marker: DiagnosticRunMarker, playbackLabel: string): string {
    const label = typeof marker.label === 'string' ? marker.label.trim() : '';
    return label.length > 0 ? label : playbackLabel;
}

export function markerAtMs(marker: DiagnosticRunMarker | null | undefined): number | null {
    if (!marker || typeof marker.at !== 'string') {
        return null;
    }
    const parsed = Date.parse(marker.at);
    return Number.isNaN(parsed) ? null : parsed;
}

export function formatClockTime(iso: string | null | undefined, locale: 'en' | 'de' = 'en', withMs: boolean = false): string {
    if (!iso) {
        return '';
    }
    const date = new Date(iso);
    if (Number.isNaN(date.getTime())) {
        return '';
    }
    const options: Intl.DateTimeFormatOptions = {
        hour: '2-digit',
        minute: '2-digit',
        second: '2-digit',
        hour12: false
    };
    let text: string;
    try {
        text = date.toLocaleTimeString(locale === 'de' ? 'de-DE' : 'en-US', options);
    } catch (e) {
        text = String(date.getHours()).padStart(2, '0') + ':'
            + String(date.getMinutes()).padStart(2, '0') + ':'
            + String(date.getSeconds()).padStart(2, '0');
    }
    if (withMs) {
        text += '.' + String(date.getMilliseconds()).padStart(3, '0');
    }
    return text;
}

export function formatClockWindowTime(iso: string | null | undefined, locale: 'en' | 'de' = 'en'): string {
    if (!iso) {
        return '—';
    }
    const date = new Date(iso);
    if (Number.isNaN(date.getTime())) {
        return '—';
    }
    return formatClockTime(iso, locale, false);
}

export function numericValue(value: unknown): number | null {
    if (typeof value === 'number' && Number.isFinite(value)) {
        return value;
    }
    if (typeof value === 'string' && value.trim().length > 0) {
        const parsed = Number(value);
        return Number.isFinite(parsed) ? parsed : null;
    }
    return null;
}

export function metricNumber(metric: DeviceAnalysisComparisonMetric | null | undefined, side: 'before' | 'during' | 'delta', key: string): number | null {
    if (!metric) {
        return null;
    }
    const bucket = side === 'before' ? metric.before : side === 'during' ? metric.during : metric.delta;
    if (!bucket || typeof bucket !== 'object') {
        return null;
    }
    return numericValue(bucket[key]);
}

export function formatSigned(value: number | null, locale: 'en' | 'de' = 'en'): string {
    if (value === null) {
        return '—';
    }
    const formatted = formatNumber(Math.abs(value), locale);
    if (value > 0) {
        return '+' + formatted;
    }
    if (value < 0) {
        return '-' + formatted;
    }
    return '0';
}

export function formatNumber(value: number | null | undefined, locale: 'en' | 'de' = 'en'): string {
    if (value === null || value === undefined || !Number.isFinite(value)) {
        return '—';
    }
    try {
        return new Intl.NumberFormat(locale === 'de' ? 'de-DE' : 'en-US', { maximumFractionDigits: 1 }).format(value);
    } catch (e) {
        return String(value);
    }
}

export function formatLatency(value: number | null | undefined, locale: 'en' | 'de' = 'en'): string {
    if (value === null || value === undefined || !Number.isFinite(value)) {
        return '—';
    }
    return formatNumber(Math.round(value * 10) / 10, locale) + ' ms';
}

export function formatBytesSize(size: number | null | undefined, locale: 'en' | 'de' = 'en'): string {
    if (size === null || size === undefined || !Number.isFinite(size)) {
        return '—';
    }
    if (size < 1024) {
        return String(size) + ' B';
    }
    if (size < 1024 * 1024) {
        return formatNumber(Math.round(size / 102.4) / 10, locale) + ' KB';
    }
    return formatNumber(Math.round(size / (1024 * 102.4)) / 10, locale) + ' MB';
}

export function ruleResolutionTextKey(resolution: DeviceAnalysisRuleResolution | null | undefined): string {
    if (!resolution) {
        return '';
    }
    if (resolution.removed === true) {
        if (resolution.removedKind === 'rule') {
            return deviceAnalysisKey('RULE_REMOVED');
        }
        return deviceAnalysisKey('LIST_REMOVED');
    }
    if (resolution.listEnabled === false && resolution.listExists !== false) {
        return deviceAnalysisKey('RULE', 'VERIFICATION_LIST_DISABLED');
    }
    const verification = ruleVerificationKey(resolution.ruleVerification);
    if (verification) {
        return verification;
    }
    return '';
}

export function resolutionListId(resolution: DeviceAnalysisRuleResolution | null | undefined): string {
    if (!resolution || resolution.listId === null || resolution.listId === undefined || resolution.listId === '') {
        return '';
    }
    return String(resolution.listId);
}

export function resolutionRuleId(resolution: DeviceAnalysisRuleResolution | null | undefined): string {
    if (!resolution || resolution.ruleId === null || resolution.ruleId === undefined || resolution.ruleId === '') {
        return '';
    }
    return String(resolution.ruleId);
}

export function resolutionProfileId(resolution: DeviceAnalysisRuleResolution | null | undefined): string {
    if (!resolution || resolution.profileId === null || resolution.profileId === undefined || resolution.profileId === '') {
        return '';
    }
    return String(resolution.profileId);
}

export function resolutionCanLinkList(resolution: DeviceAnalysisRuleResolution | null | undefined): boolean {
    if (!resolution) {
        return false;
    }
    const listId = resolutionListId(resolution);
    if (!listId) {
        return false;
    }
    if (resolution.removed === true && resolution.removedKind === 'list') {
        return false;
    }
    if (resolution.listExists === false) {
        return false;
    }
    return true;
}

export function exceptionRemainingSeconds(exception: DeviceAnalysisException | null | undefined, nowMs: number): number {
    if (!exception || exception.status !== 'ACTIVE' || !exception.endsAt) {
        return 0;
    }
    const end = Date.parse(exception.endsAt);
    if (Number.isNaN(end)) {
        return 0;
    }
    return Math.max(0, Math.ceil((end - nowMs) / 1000));
}

export function exceptionIsActive(exception: DeviceAnalysisException | null | undefined): boolean {
    return !!exception && exception.status === 'ACTIVE';
}

export function missingSources(sources: DeviceAnalysisSource[] | null | undefined): DeviceAnalysisSource[] {
    return (Array.isArray(sources) ? sources : []).filter((source) => source.status === 'missing');
}

export function measuredSources(sources: DeviceAnalysisSource[] | null | undefined): DeviceAnalysisSource[] {
    return (Array.isArray(sources) ? sources : []).filter((source) => source.status !== 'missing');
}

export function sortSources(sources: DeviceAnalysisSource[] | null | undefined): DeviceAnalysisSource[] {
    const order = new Map<string, number>(DEVICE_ANALYSIS_STAGES.map((stage, index) => [stage, index]));
    return (Array.isArray(sources) ? sources.slice() : []).sort((a, b) => {
        const ai = order.get(String(a.stage || '').toUpperCase()) ?? 999;
        const bi = order.get(String(b.stage || '').toUpperCase()) ?? 999;
        return ai - bi;
    });
}
