import { createDefaultAnalysisContext, serializeAnalysisContextQuery } from './analysisContext';
import { isConnectionDecision, type DecisionItemDto } from './firewallDecisions';

export const DECISION_ACTION_KEY_PREFIX = 'ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.';

export type DecisionJumpKind = 'filterList' | 'centralRule' | 'httpsException' | 'deviceAnalysis' | 'none';

const KNOWN_JUMP_KINDS: readonly DecisionJumpKind[] = [
    'filterList',
    'centralRule',
    'httpsException',
    'deviceAnalysis',
    'none'
];

export interface RouteNavigatorLike {
    goToState?: (name: string, params?: Record<string, unknown>) => unknown;
    current?: { value?: Record<string, any> } | Record<string, any>;
}

export interface DecisionNavigation {
    state: string;
    params: Record<string, unknown>;
}

export interface FilterListJumpInput {
    listId?: number | string | null;
    highlight?: string | null;
    q?: string | null;
    type?: string | null;
    category?: string | null;
}

export interface DecisionJumpState {
    kind: DecisionJumpKind;
    enabled: boolean;
    labelKey: string;
    reasonKey: string | null;
    listQuery: Record<string, string> | null;
}

export function readRouteQuery(routerLike: unknown): Record<string, string> {
    const router = routerLike as RouteNavigatorLike | undefined;
    const rawCurrent = router?.current;
    const current = rawCurrent && typeof rawCurrent === 'object' && 'value' in rawCurrent
        ? rawCurrent.value
        : rawCurrent;
    const query: Record<string, string> = {};
    const copyStrings = (source: unknown): void => {
        if (!source || typeof source !== 'object') {
            return;
        }
        const record = source as Record<string, unknown>;
        Object.keys(record).forEach((key) => {
            if (typeof record[key] === 'string') {
                query[key] = record[key] as string;
            }
        });
    };
    if (current && typeof current === 'object') {
        const record = current as Record<string, any>;
        copyStrings(record.params && record.params.query);
        copyStrings(record.params && record.params.param && record.params.param.query);
        copyStrings(record.query);
    }
    return query;
}

function filterToken(value: unknown, maxLength: number): string {
    if (typeof value !== 'string') {
        return '';
    }
    const token = value.trim();
    return /^[A-Z][A-Z0-9_]*$/.test(token) && token.length <= maxLength ? token : '';
}

export function normalizeFilterType(value: unknown): string {
    const token = filterToken(value, 16);
    return token === 'DOMAIN' || token === 'PATTERN' ? token : '';
}

export function normalizeFilterCategory(value: unknown): string {
    return filterToken(value, 32);
}

export function filterCategoryQuery(type: unknown, category: unknown): Record<string, string> | null {
    const normalizedType = normalizeFilterType(type);
    const normalizedCategory = normalizeFilterCategory(category);
    if (!normalizedType || !normalizedCategory) {
        return null;
    }
    return { type: normalizedType, category: normalizedCategory };
}

export function filterCategoryTranslationKey(type: unknown, category: unknown): string | null {
    const context = filterCategoryQuery(type, category);
    if (!context) {
        return null;
    }
    const suffixByContext: Record<string, string> = {
        'DOMAIN:ADS': 'DOMAIN_ADS',
        'DOMAIN:TRACKER': 'DOMAIN_TRACKERS',
        'DOMAIN:MALWARE': 'DOMAIN_MALWARE',
        'PATTERN:ADS': 'PATTERN_ADS',
        'PATTERN:TRACKER': 'PATTERN_TRACKERS',
        'PATTERN:MALWARE': 'PATTERN_MALWARE',
        'PATTERN:CONTENT': 'PATTERN_CONTENT'
    };
    const suffix = suffixByContext[context.type + ':' + context.category];
    return suffix ? 'ADMINCONSOLE.FILTER_OVERVIEW.FILTER.' + suffix : null;
}

export function normalizeBlockerListId(value: unknown): string {
    let raw = '';
    if (typeof value === 'number' && Number.isFinite(value)) {
        raw = String(value);
    } else if (typeof value === 'string') {
        raw = value.trim();
    }
    return /^(0|[1-9][0-9]*)$/.test(raw) ? raw : '';
}

export function filterListJumpQuery(input?: FilterListJumpInput | null): Record<string, string> | null {
    if (!input) {
        return null;
    }
    const id = normalizeBlockerListId(input.listId);
    if (!id) {
        return null;
    }
    const query: Record<string, string> = { listId: id };
    const highlight = typeof input.highlight === 'string' ? input.highlight.trim() : '';
    const q = typeof input.q === 'string' ? input.q.trim() : '';
    const term = highlight || q;
    if (term) {
        query.highlight = term;
        query.q = q || term;
    }
    const type = normalizeFilterType(input.type);
    const category = normalizeFilterCategory(input.category);
    if (type) {
        query.type = type;
    }
    if (category) {
        query.category = category;
    }
    return query;
}

export function openFilterListJump(router: unknown, input: FilterListJumpInput): boolean {
    const target = router as RouteNavigatorLike | undefined;
    if (!target || typeof target.goToState !== 'function') {
        return false;
    }
    const query = filterListJumpQuery(input);
    if (!query) {
        return false;
    }
    target.goToState('filteroverview', { query });
    return true;
}

export function normalizeJumpKind(kind: unknown): DecisionJumpKind | null {
    if (typeof kind !== 'string') {
        return 'none';
    }
    const trimmed = kind.trim();
    if (!trimmed) {
        return 'none';
    }
    return (KNOWN_JUMP_KINDS as readonly string[]).includes(trimmed)
        ? trimmed as DecisionJumpKind
        : null;
}

function stateDisabledReasonKey(state: string): string | null {
    switch (state) {
        case 'list_removed':
            return DECISION_ACTION_KEY_PREFIX + 'JUMP_REASON_LIST_REMOVED';
        case 'list_disabled':
            return DECISION_ACTION_KEY_PREFIX + 'JUMP_REASON_LIST_DISABLED';
        case 'list_not_loaded':
            return DECISION_ACTION_KEY_PREFIX + 'JUMP_REASON_LIST_NOT_LOADED';
        case 'rule_removed':
            return DECISION_ACTION_KEY_PREFIX + 'JUMP_REASON_RULE_REMOVED';
        case 'lookup_failed':
            return DECISION_ACTION_KEY_PREFIX + 'JUMP_REASON_LOOKUP_FAILED';
        case 'no_rule':
            return DECISION_ACTION_KEY_PREFIX + 'JUMP_REASON_NO_RULE';
        case 'not_verifiable':
            return DECISION_ACTION_KEY_PREFIX + 'JUMP_REASON_NOT_VERIFIABLE';
        case 'not_verifiable_indexed':
            return DECISION_ACTION_KEY_PREFIX + 'JUMP_REASON_NOT_VERIFIABLE_INDEXED';
        case 'active':
            return null;
        default:
            return DECISION_ACTION_KEY_PREFIX + 'JUMP_REASON_UNAVAILABLE';
    }
}

function disabledJump(kind: DecisionJumpKind, labelKey: string, reasonKey: string): DecisionJumpState {
    return {
        kind,
        enabled: false,
        labelKey,
        reasonKey,
        listQuery: null
    };
}

export function decisionJumpAvailability(
    item: DecisionItemDto,
    deviceAnalysisAvailable?: boolean
): DecisionJumpState {
    const prefix = DECISION_ACTION_KEY_PREFIX;
    const rawKind = typeof item.jump?.kind === 'string' ? item.jump.kind.trim() : '';
    const kind = normalizeJumpKind(rawKind);
    const jumpLabel = prefix + 'ACTION_JUMP';
    if (isConnectionDecision(item)) {
        return disabledJump('none', jumpLabel, prefix + 'JUMP_REASON_CONNECTION_CONTEXT');
    }
    if (kind === null) {
        return disabledJump('none', jumpLabel, prefix + 'JUMP_REASON_UNKNOWN');
    }
    const state = (item.ruleState || '').trim().toLowerCase();
    const stateReason = stateDisabledReasonKey(state);

    if (kind === 'filterList') {
        const listQuery = filterListJumpQuery({
            listId: item.jump?.listId,
            highlight: item.jump?.highlight || item.target
        });
        if (!listQuery) {
            return disabledJump(kind, jumpLabel, prefix + 'JUMP_REASON_NO_LIST');
        }
        if (!['active', 'not_verifiable', 'not_verifiable_indexed'].includes(state)) {
            return disabledJump(kind, jumpLabel, stateReason || prefix + 'JUMP_REASON_UNAVAILABLE');
        }
        return { kind, enabled: true, labelKey: jumpLabel, reasonKey: null, listQuery };
    }

    if (kind === 'centralRule') {
        const deviceId = item.jump?.deviceId || item.device?.id || '';
        const highlight = item.jump?.highlight || item.rule?.listName || item.rule?.ruleDefinition || item.target || '';
        if (state !== 'active') {
            return disabledJump(kind, jumpLabel, stateReason || prefix + 'JUMP_REASON_RULE_REMOVED');
        }
        if (!deviceId || !highlight) {
            return disabledJump(kind, jumpLabel, prefix + 'JUMP_REASON_UNAVAILABLE');
        }
        return { kind, enabled: true, labelKey: jumpLabel, reasonKey: null, listQuery: null };
    }

    if (kind === 'httpsException') {
        const highlight = item.jump?.highlight || item.target || '';
        if (state !== 'active') {
            return disabledJump(kind, jumpLabel, stateReason || prefix + 'JUMP_REASON_EXCEPTION_REMOVED');
        }
        if (!highlight) {
            return disabledJump(kind, jumpLabel, prefix + 'JUMP_REASON_UNAVAILABLE');
        }
        return { kind, enabled: true, labelKey: jumpLabel, reasonKey: null, listQuery: null };
    }

    if (kind === 'deviceAnalysis') {
        const deviceId = item.jump?.deviceId || item.device?.id || '';
        const runId = item.jump?.runId || '';
        if (runId) {
            if (deviceAnalysisAvailable === true) {
                return { kind, enabled: true, labelKey: prefix + 'ACTION_OPEN_ANALYSIS', reasonKey: null, listQuery: null };
            }
            if (deviceAnalysisAvailable === false) {
                return disabledJump(kind, prefix + 'ACTION_ANALYSIS_UNAVAILABLE', prefix + 'JUMP_REASON_ANALYSIS_UNAVAILABLE');
            }
            return disabledJump(kind, prefix + 'ACTION_OPEN_ANALYSIS', prefix + 'JUMP_REASON_ANALYSIS_CHECKING');
        }
        if (state !== 'active') {
            return disabledJump(kind, prefix + 'ACTION_ANALYSIS_UNAVAILABLE', prefix + 'JUMP_REASON_ANALYSIS_UNAVAILABLE');
        }
        if (!deviceId) {
            return disabledJump(kind, prefix + 'ACTION_OPEN_ANALYSIS', prefix + 'JUMP_REASON_DEVICE_MISSING');
        }
        return { kind, enabled: true, labelKey: prefix + 'ACTION_OPEN_ANALYSIS', reasonKey: null, listQuery: null };
    }

    return disabledJump('none', jumpLabel, stateReason || prefix + 'JUMP_REASON_UNAVAILABLE');
}

export function buildDecisionJumpNavigation(
    item: DecisionItemDto,
    deviceAnalysisAvailable?: boolean
): DecisionNavigation | null {
    const availability = decisionJumpAvailability(item, deviceAnalysisAvailable);
    if (!availability.enabled) {
        return null;
    }
    if (availability.kind === 'filterList') {
        const query = availability.listQuery || filterListJumpQuery({
            listId: item.jump?.listId,
            highlight: item.jump?.highlight || item.target
        });
        return query ? { state: 'filteroverview', params: { query } } : null;
    }
    if (availability.kind === 'centralRule') {
        const deviceId = item.jump?.deviceId || item.device?.id || '';
        const highlight = item.jump?.highlight || item.rule?.listName || item.rule?.ruleDefinition || item.target || '';
        if (!deviceId || !highlight) {
            return null;
        }
        return {
            state: 'devicedetails',
            params: {
                initialTab: 'rules',
                highlightDomain: highlight,
                query: { deviceId: String(deviceId), tab: 'rules', highlight }
            }
        };
    }
    if (availability.kind === 'httpsException') {
        const highlight = item.jump?.highlight || item.target || '';
        if (!highlight) {
            return null;
        }
        return { state: 'sslexceptions', params: { query: { host: highlight } } };
    }
    if (availability.kind === 'deviceAnalysis') {
        const deviceId = item.jump?.deviceId || item.device?.id || undefined;
        const runId = item.jump?.runId || '';
        const context = createDefaultAnalysisContext();
        if (deviceId) {
            context.deviceId = String(deviceId);
        }
        const contextQuery = serializeAnalysisContextQuery(context);
        const query: Record<string, string> = runId
            ? { view: 'device-analysis', runId, ...contextQuery }
            : { view: 'tools', tool: 'DEVICE_ANALYSIS', ...contextQuery };
        return { state: 'doctor', params: { query } };
    }
    return null;
}

export function suggestedCentralRuleAction(item: DecisionItemDto): 'ALLOW' | 'BLOCK' | null {
    if (isConnectionDecision(item)) {
        return null;
    }
    const decision = (item.decision || '').trim().toLowerCase();
    if (decision === 'blocked') {
        return 'ALLOW';
    }
    if (decision === 'allowed') {
        return 'BLOCK';
    }
    return null;
}

export function buildDecisionHandoffNavigation(item: DecisionItemDto): DecisionNavigation | null {
    if (isConnectionDecision(item)) {
        return null;
    }
    const action = suggestedCentralRuleAction(item);
    const deviceId = item.jump?.deviceId || item.device?.id;
    const domain = typeof item.target === 'string' ? item.target.trim() : '';
    if (!action || !deviceId || !domain) {
        return null;
    }
    const deviceKey = String(deviceId);
    return {
        state: 'devicedetails',
        params: {
            initialTab: 'rules',
            prefill: {
                domain,
                action,
                includeSubdomains: false,
                deviceId: deviceKey,
                source: 'decisions'
            },
            query: {
                deviceId: deviceKey,
                tab: 'rules',
                domain,
                action,
                includeSubdomains: 'false',
                source: 'decisions'
            }
        }
    };
}

export function buildHttpsExceptionOpenNavigation(target: string | null | undefined): DecisionNavigation | null {
    const host = typeof target === 'string' ? target.trim() : '';
    return host ? { state: 'sslexceptions', params: { query: { host } } } : null;
}

export function buildDeviceDetailsNavigation(deviceId: string | null | undefined): DecisionNavigation | null {
    const id = typeof deviceId === 'string' ? deviceId.trim() : '';
    if (!id) {
        return null;
    }
    return {
        state: 'devicedetails',
        params: {
            initialTab: 'personalFirewall',
            query: { deviceId: id, tab: 'personalFirewall' }
        }
    };
}

export function executeDecisionNavigation(router: unknown, navigation: DecisionNavigation | null): boolean {
    const target = router as RouteNavigatorLike | undefined;
    if (!navigation || !target || typeof target.goToState !== 'function') {
        return false;
    }
    target.goToState(navigation.state, navigation.params);
    return true;
}
