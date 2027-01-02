<script setup lang="ts">
import { computed, inject, nextTick, onBeforeUnmount, onMounted, reactive, ref, useId, useSlots, watch } from 'vue';
import { settingsContextKey } from '../../context';
import type { AnalysisRange } from '../../services/analysisContext';
import {
    DECISION_LAYERS,
    DECISION_MAX_TARGET_LENGTH,
    DECISION_VIEWS,
    decisionErrorKey,
    isConnectionDecision,
    normalizeDecisionTargetInput,
    type DecisionItemDto,
    type DecisionLayer,
    type DecisionRequestParams,
    type DecisionResponseDto,
    type DecisionSourceDto,
    type DecisionValue,
    type DecisionView
} from '../../services/firewallDecisions';
import {
    buildDecisionHandoffNavigation,
    buildDecisionJumpNavigation,
    buildDeviceDetailsNavigation,
    buildHttpsExceptionOpenNavigation,
    decisionJumpAvailability,
    executeDecisionNavigation,
    type DecisionJumpState
} from '../../services/ruleJump';
import { isStatisticsAborted } from '../../services/statistics';
import { formatStatisticsNumber, formatStatisticsTimestamp } from '../../services/statisticsFormat';
import StatisticsStatusBadge from '../developer/statistics/StatisticsStatusBadge.vue';

type DecisionPanelMode = 'statistics' | 'device';
type DecisionLoaderResult = DecisionResponseDto | { data?: DecisionResponseDto };
type DecisionLoader = (params: DecisionRequestParams, signal?: AbortSignal) => Promise<DecisionLoaderResult>;

const props = withDefaults(defineProps<{
    mode?: DecisionPanelMode;
    range: AnalysisRange;
    deviceId?: string;
    loader: DecisionLoader;
    showTitle?: boolean;
    titleKey?: string;
    initialView?: DecisionView;
    initialTarget?: string;
    filterToken?: string | number;
}>(), {
    mode: 'statistics',
    showTitle: true,
    titleKey: 'ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.TITLE',
    filterToken: 0
});

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const slots = useSlots();
const shared = 'ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.';

const panelUid = 'pf-decisions-' + useId().replace(/[^A-Za-z0-9_-]/g, '-');
const titleId = panelUid + '-title';
const partialExplanationId = panelUid + '-partial-explanation';
const stageMixExplanationId = panelUid + '-stagemix-explanation';
const targetHintId = panelUid + '-target-hint';
const targetErrorId = panelUid + '-target-error';
const targetInputId = panelUid + '-target-input';

const PRESET_MS: Record<string, number> = {
    '15m': 15 * 60 * 1000,
    '1h': 60 * 60 * 1000,
    '6h': 6 * 60 * 60 * 1000,
    '24h': 24 * 60 * 60 * 1000,
    '7d': 7 * 24 * 60 * 60 * 1000
};

function initialViewValue(): DecisionView {
    return props.initialView && (DECISION_VIEWS as readonly string[]).includes(props.initialView)
        ? props.initialView
        : 'all';
}

function initialTargetNorm() {
    return normalizeDecisionTargetInput(props.initialTarget);
}

const initialTarget = initialTargetNorm();
const filters = reactive<{
    view: DecisionView;
    layer: DecisionLayer | 'all';
    decision: DecisionValue | 'all';
}>({
    view: initialViewValue(),
    layer: 'all',
    decision: 'all'
});
const targetInput = ref(initialTarget.errorKey ? '' : initialTarget.value);
const appliedTarget = ref(initialTarget.errorKey ? '' : initialTarget.value);
const targetErrorKey = ref<string | null>(initialTarget.errorKey);

const response = ref<DecisionResponseDto | null>(null);
const items = ref<DecisionItemDto[]>([]);
const loading = ref(true);
const loadingMore = ref(false);
const error = ref<string | null>(null);
const runAvailability = ref<Record<string, boolean>>({});
const runCheckStarted = new Set<string>();

let retryAction: (() => Promise<void>) | null = null;
let activeController: AbortController | null = null;
let requestCounter = 0;
let disposed = false;

const sectionRef = ref<HTMLElement | null>(null);
const loadMoreButton = ref<HTMLButtonElement | null>(null);

const locale = computed(() => i18n.locale.value);
const context = computed(() => response.value?.context || null);
const coverage = computed(() => response.value?.coverage || null);
const summary = computed(() => response.value?.summary || null);
const page = computed(() => response.value?.page || null);
const timezone = computed(() => context.value?.timezone || undefined);
const showDevice = computed(() => props.mode === 'statistics' && !props.deviceId);
const hasExtraRowActions = computed(() => !!slots['row-actions']);

const source = computed<DecisionSourceDto | null>(() => {
    const sources = coverage.value?.sources || [];
    return sources.find((entry) => entry.id === 'pf.decisions') || sources[0] || null;
});
const decisionStart = computed(() => coverage.value?.decisionStart || null);
const recordingEnabled = computed(() => coverage.value?.recordingEnabled ?? null);
const recordingOff = computed(() => recordingEnabled.value === false);
const droppedCount = computed(() => coverage.value?.dropped ?? 0);
const showDropped = computed(() => !!coverage.value && (coverage.value.truncated || droppedCount.value > 0));
const scanTruncated = computed(() => summary.value?.scanTruncated === true);
const sourceUnavailable = computed(() => source.value?.reason === 'source_unavailable');
const hasNotInstrumentedLayer = computed(() => (coverage.value?.layers || [])
    .some((layer) => layer.reason === 'not_instrumented'));
const hasConnectionRows = computed(() => items.value.some((item) => isConnectionDecision(item)));
const connectionLayerSelected = computed(() => filters.layer === 'TLS' || filters.layer === 'QUIC');
const showConnectionNote = computed(() => hasConnectionRows.value || connectionLayerSelected.value);

function unwrapResponse(result: DecisionLoaderResult): DecisionResponseDto {
    if (result && typeof result === 'object' && 'data' in result && result.data) {
        return result.data;
    }
    if (result && typeof result === 'object' && 'context' in result && 'coverage' in result) {
        return result as DecisionResponseDto;
    }
    throw new Error('Invalid decision response');
}

function ensureRunAvailability(list: DecisionItemDto[]): void {
    const diagnostics = (ctx as unknown as {
        diagnosticTools?: { getRun?: (id: string) => Promise<unknown> };
    }).diagnosticTools;
    list.forEach((item) => {
        if (item.jump?.kind !== 'deviceAnalysis' || !item.jump.runId) {
            return;
        }
        const runId = item.jump.runId;
        if (runCheckStarted.has(runId)) {
            return;
        }
        runCheckStarted.add(runId);
        if (!diagnostics || typeof diagnostics.getRun !== 'function') {
            runAvailability.value = { ...runAvailability.value, [runId]: false };
            return;
        }
        diagnostics.getRun(runId).then((result: unknown) => {
            if (disposed) {
                return;
            }
            const data = result && typeof result === 'object' && 'data' in (result as Record<string, unknown>)
                ? (result as { data?: unknown }).data
                : result;
            runAvailability.value = { ...runAvailability.value, [runId]: !!data };
        }).catch(() => {
            if (!disposed) {
                runAvailability.value = { ...runAvailability.value, [runId]: false };
            }
        });
    });
}

function currentQuery(cursor?: string): DecisionRequestParams {
    const query: DecisionRequestParams = {
        range: { ...props.range },
        view: filters.view
    };
    if (props.mode === 'statistics' && props.deviceId) {
        query.deviceId = props.deviceId;
    }
    if (appliedTarget.value) {
        query.target = appliedTarget.value;
    }
    if (filters.layer !== 'all') {
        query.layer = filters.layer;
    }
    if (filters.decision !== 'all') {
        query.decision = filters.decision;
    }
    if (cursor) {
        query.cursor = cursor;
    }
    return query;
}

async function runRequest(kind: 'replace' | 'append', cursor?: string): Promise<void> {
    if (disposed) {
        return;
    }
    const seq = ++requestCounter;
    if (activeController) {
        activeController.abort();
    }
    const controller = new AbortController();
    activeController = controller;
    if (kind === 'append') {
        loadingMore.value = true;
    } else {
        loading.value = true;
        loadingMore.value = false;
    }
    error.value = null;
    const params = currentQuery(kind === 'append' ? cursor : undefined);
    try {
        const result = await props.loader(params, controller.signal);
        if (disposed || controller.signal.aborted || seq !== requestCounter) {
            return;
        }
        const data = unwrapResponse(result);
        if (kind === 'append' && response.value) {
            const existing = new Set(items.value.map((item) => item.id));
            const appended = data.items.filter((item) => !existing.has(item.id));
            items.value = [...items.value, ...appended];
            response.value = {
                ...response.value,
                context: data.context,
                coverage: data.coverage,
                summary: data.summary,
                page: data.page
            };
        } else {
            response.value = data;
            items.value = data.items.slice();
        }
        ensureRunAvailability(items.value);
        error.value = null;
        retryAction = null;
    } catch (err) {
        if (disposed || controller.signal.aborted || seq !== requestCounter || isStatisticsAborted(err)) {
            return;
        }
        error.value = decisionErrorKey(err, props.mode);
        retryAction = kind === 'append' && cursor
            ? () => runRequest('append', cursor)
            : () => runRequest('replace');
    } finally {
        if (seq === requestCounter) {
            loading.value = false;
            loadingMore.value = false;
            if (activeController === controller) {
                activeController = null;
            }
        }
    }
}

function reloadFirst(): void {
    void runRequest('replace');
}

function retry(): void {
    if (retryAction) {
        void retryAction();
    } else {
        reloadFirst();
    }
}

const hasMore = computed(() => !!page.value?.hasMore && !!page.value?.nextCursor);

async function loadMore(): Promise<void> {
    const cursor = page.value?.nextCursor;
    if (!cursor || loadingMore.value || loading.value) {
        return;
    }
    const wasFocused = typeof document !== 'undefined' && document.activeElement === loadMoreButton.value;
    await runRequest('append', cursor);
    await nextTick();
    if (wasFocused && !hasMore.value) {
        sectionRef.value?.focus();
    }
}

function applyInitialFilters(): void {
    filters.view = initialViewValue();
    filters.layer = 'all';
    filters.decision = 'all';
    const normalized = normalizeDecisionTargetInput(props.initialTarget);
    if (normalized.errorKey) {
        targetInput.value = '';
        appliedTarget.value = '';
        targetErrorKey.value = normalized.errorKey;
    } else {
        targetInput.value = normalized.value;
        appliedTarget.value = normalized.value;
        targetErrorKey.value = null;
    }
}

function selectView(view: DecisionView): void {
    if (filters.view === view) {
        return;
    }
    filters.view = view;
    reloadFirst();
}

function onFilterChange(): void {
    reloadFirst();
}

function applyTarget(): void {
    const normalized = normalizeDecisionTargetInput(targetInput.value);
    if (normalized.errorKey) {
        targetErrorKey.value = normalized.errorKey;
        return;
    }
    targetErrorKey.value = null;
    targetInput.value = normalized.value;
    if (normalized.value === appliedTarget.value) {
        return;
    }
    appliedTarget.value = normalized.value;
    reloadFirst();
}

function clearTarget(): void {
    targetInput.value = '';
    targetErrorKey.value = null;
    if (!appliedTarget.value) {
        return;
    }
    appliedTarget.value = '';
    reloadFirst();
}

function filterByTarget(target: string): void {
    const normalized = normalizeDecisionTargetInput(target);
    if (normalized.errorKey || !normalized.value) {
        return;
    }
    targetInput.value = normalized.value;
    targetErrorKey.value = null;
    if (normalized.value === appliedTarget.value) {
        return;
    }
    appliedTarget.value = normalized.value;
    reloadFirst();
}

const queryKey = computed(() => JSON.stringify({
    mode: props.mode,
    deviceId: props.mode === 'statistics' ? (props.deviceId || '') : '',
    range: props.range || {}
}));

watch(queryKey, (next, previous) => {
    if (next !== previous) {
        reloadFirst();
    }
});

watch(() => props.filterToken, () => {
    if (disposed) {
        return;
    }
    applyInitialFilters();
    reloadFirst();
});

onMounted(() => {
    reloadFirst();
});

onBeforeUnmount(() => {
    disposed = true;
    requestCounter++;
    if (activeController) {
        activeController.abort();
        activeController = null;
    }
});

function numberText(value: number | string | null | undefined): string {
    if (value === null || value === undefined) {
        return i18n.t(shared + 'NOT_AVAILABLE');
    }
    return formatStatisticsNumber(value, locale.value);
}

function timestamp(value: string | null | undefined): string {
    return formatStatisticsTimestamp(value || undefined, timezone.value, locale.value, true)
        || i18n.t(shared + 'NOT_AVAILABLE');
}

function eventTimestamp(value: string | null | undefined): string {
    const base = formatStatisticsTimestamp(value || undefined, timezone.value, locale.value, true);
    if (!value || !base) {
        return i18n.t(shared + 'NOT_AVAILABLE');
    }
    const date = new Date(value);
    if (Number.isNaN(date.getTime())) {
        return base;
    }
    return base + '.' + String(date.getUTCMilliseconds()).padStart(3, '0');
}

const windowText = computed(() => {
    const from = formatStatisticsTimestamp(context.value?.from, timezone.value, locale.value, true);
    const to = formatStatisticsTimestamp(context.value?.to, timezone.value, locale.value, true);
    return from && to ? i18n.t(shared + 'WINDOW_RANGE', { from, to }) : '';
});

const coverageText = computed(() => decisionStart.value
    ? i18n.t(shared + 'COVERAGE_START', { time: timestamp(decisionStart.value) })
    : i18n.t(shared + 'COVERAGE_START_UNKNOWN'));

function requestedFromMs(): number | null {
    const range = props.range || {};
    if (range.from && range.to) {
        const parsed = Date.parse(range.from);
        return Number.isNaN(parsed) ? null : parsed;
    }
    const duration = PRESET_MS[range.preset || '1h'];
    const to = context.value?.to ? Date.parse(context.value.to) : Number.NaN;
    if (duration && !Number.isNaN(to)) {
        return to - duration;
    }
    return null;
}

const requestedFrom = computed(() => (response.value ? requestedFromMs() : null));

const retentionNotice = computed(() => {
    if (!response.value) {
        return false;
    }
    if ((props.range?.preset || '') === '7d' || source.value?.reason === 'retention_truncated') {
        return true;
    }
    const retentionStart = context.value?.retentionStart ? Date.parse(context.value.retentionStart) : Number.NaN;
    return !Number.isNaN(retentionStart)
        && requestedFrom.value !== null
        && requestedFrom.value < retentionStart - 1000;
});

const beforeCoverageRange = computed(() => {
    if (!response.value || !decisionStart.value || requestedFrom.value === null) {
        return false;
    }
    const start = Date.parse(decisionStart.value);
    return !Number.isNaN(start) && requestedFrom.value < start - 1000;
});

const beforeCoverageEmpty = computed(() => {
    if (items.value.length > 0 || !response.value || !decisionStart.value) {
        return false;
    }
    const start = Date.parse(decisionStart.value);
    const from = context.value?.from ? Date.parse(context.value.from) : Number.NaN;
    const to = context.value?.to ? Date.parse(context.value.to) : Number.NaN;
    if (Number.isNaN(start)) {
        return false;
    }
    if (!Number.isNaN(to) && to <= start) {
        return true;
    }
    return !Number.isNaN(from) && !Number.isNaN(to) && from >= to;
});

const hasActiveFilters = computed(() => appliedTarget.value.length > 0
    || filters.view !== 'all'
    || filters.layer !== 'all'
    || filters.decision !== 'all');

const emptyKind = computed(() => {
    if (items.value.length > 0 || !response.value) {
        return null;
    }
    if (sourceUnavailable.value) {
        return 'source_unavailable';
    }
    if (recordingOff.value) {
        return 'recording_off';
    }
    if (hasActiveFilters.value) {
        return 'filtered';
    }
    if (beforeCoverageEmpty.value) {
        return 'before_coverage';
    }
    return 'no_data';
});

const emptyText = computed(() => {
    switch (emptyKind.value) {
        case 'recording_off':
            return i18n.t(shared + 'EMPTY_RECORDING_OFF');
        case 'source_unavailable':
            return i18n.t(shared + 'EMPTY_SOURCE_UNAVAILABLE');
        case 'filtered':
            return i18n.t(shared + 'EMPTY_FILTERED');
        case 'before_coverage':
            return i18n.t(shared + 'EMPTY_BEFORE_COVERAGE', { time: timestamp(decisionStart.value) });
        default:
            return i18n.t(shared + 'EMPTY_NO_DATA');
    }
});

const liveStatusText = computed(() => {
    if (loadingMore.value) {
        return i18n.t(shared + 'LOADING_MORE');
    }
    if (loading.value) {
        return i18n.t(shared + 'LOADING');
    }
    if (response.value) {
        return i18n.t(shared + 'LOADED_COUNT', { count: numberText(items.value.length) });
    }
    return '';
});

function layerLabel(layer: string | null | undefined): string {
    const normalized = typeof layer === 'string' ? layer.trim().toUpperCase() : '';
    if ((DECISION_LAYERS as readonly string[]).includes(normalized)) {
        return i18n.t(shared + 'LAYER_' + normalized);
    }
    return normalized
        ? i18n.t(shared + 'LAYER_UNKNOWN_VALUE', { value: normalized })
        : i18n.t(shared + 'NOT_AVAILABLE');
}

function decisionLabel(item: DecisionItemDto): string {
    const normalized = typeof item.decision === 'string' ? item.decision.toLowerCase() : '';
    if (isConnectionDecision(item)) {
        if (normalized === 'allowed') {
            return i18n.t(shared + 'CONNECTION_DECISION_ALLOWED');
        }
        if (normalized === 'blocked') {
            return i18n.t(shared + 'CONNECTION_DECISION_BLOCKED');
        }
        return i18n.t(shared + 'DECISION_UNKNOWN_VALUE', { value: normalized || '-' });
    }
    if (normalized === 'allowed' || normalized === 'blocked') {
        return i18n.t(shared + 'DECISION_' + normalized.toUpperCase());
    }
    return i18n.t(shared + 'DECISION_UNKNOWN_VALUE', { value: normalized || '-' });
}

function decisionIcon(item: DecisionItemDto): string {
    if (isConnectionDecision(item)) {
        if (item.decision === 'allowed') {
            return '✓';
        }
        if (item.decision === 'blocked') {
            return '!';
        }
        return '?';
    }
    if (item.decision === 'allowed') {
        return '✓';
    }
    if (item.decision === 'blocked') {
        return '✕';
    }
    return '?';
}

function decisionClass(item: DecisionItemDto): string {
    if (isConnectionDecision(item)) {
        if (item.decision === 'allowed') {
            return 'is-connection is-allowed';
        }
        if (item.decision === 'blocked') {
            return 'is-connection is-connection-blocked';
        }
        return 'is-connection is-unknown';
    }
    if (item.decision === 'allowed') {
        return 'is-allowed';
    }
    if (item.decision === 'blocked') {
        return 'is-blocked';
    }
    return 'is-unknown';
}

function showTargetClassContext(item: DecisionItemDto): boolean {
    return isConnectionDecision(item) && (!item.targetClass || item.targetClass === 'unknown');
}

function showTargetClassification(item: DecisionItemDto): boolean {
    return !isConnectionDecision(item) || !showTargetClassContext(item);
}

function targetClassLabel(targetClass: string | null | undefined): string {
    if (targetClass === 'allowed') {
        return i18n.t(shared + 'CLASS_ALLOWED');
    }
    if (targetClass === 'blocked') {
        return i18n.t(shared + 'CLASS_BLOCKED');
    }
    if (targetClass === 'partiallyBlocked') {
        return i18n.t(shared + 'CLASS_PARTIAL');
    }
    return i18n.t(shared + 'CLASS_UNKNOWN');
}

function targetClassIcon(targetClass: string | null | undefined): string {
    if (targetClass === 'allowed') {
        return '✓';
    }
    if (targetClass === 'blocked') {
        return '✕';
    }
    if (targetClass === 'partiallyBlocked') {
        return '◐';
    }
    return '?';
}

function targetClassClass(item: DecisionItemDto): string {
    if (item.targetClass === 'allowed') {
        return 'is-allowed';
    }
    if (item.targetClass === 'blocked') {
        return 'is-blocked';
    }
    if (item.targetClass === 'partiallyBlocked') {
        return 'is-partial';
    }
    return 'is-unknown';
}

function partialReasonLabel(reason: string): string {
    if (reason === 'mixedTime') {
        return i18n.t(shared + 'PARTIAL_REASON_MIXED_TIME');
    }
    if (reason === 'mixedDevices') {
        return i18n.t(shared + 'PARTIAL_REASON_MIXED_DEVICES');
    }
    return reason;
}

function deviceText(item: DecisionItemDto): string {
    return item.device.name || item.device.id || i18n.t(shared + 'NOT_AVAILABLE');
}

function listText(item: DecisionItemDto): string {
    if (isConnectionDecision(item)) {
        return i18n.t(shared + 'LIST_CONNECTION');
    }
    const type = (item.rule.type || 'none').toLowerCase();
    if (type === 'none' || item.ruleState === 'no_rule') {
        return i18n.t(shared + 'LIST_NONE');
    }
    if (type === 'central') {
        return i18n.t(shared + 'LIST_CENTRAL');
    }
    if (type === 'exception') {
        return i18n.t(shared + 'LIST_EXCEPTION');
    }
    if (type === 'whitelist') {
        return i18n.t(shared + 'LIST_WHITELIST');
    }
    if (type === 'https_exception') {
        return i18n.t(shared + 'LIST_HTTPS_EXCEPTION');
    }
    if (type === 'list' || type === 'pattern') {
        if (item.rule.listName) {
            return item.rule.listName;
        }
        if (item.rule.listId !== null) {
            return i18n.t(shared + 'LIST_ID_ONLY', { id: item.rule.listId });
        }
        return i18n.t(shared + 'LIST_UNKNOWN');
    }
    return i18n.t(shared + 'LIST_UNKNOWN');
}

function ruleText(item: DecisionItemDto): string {
    if (isConnectionDecision(item)) {
        return i18n.t(shared + 'RULE_CONNECTION');
    }
    const type = (item.rule.type || 'none').toLowerCase();
    if (type === 'none' || item.ruleState === 'no_rule') {
        return i18n.t(shared + 'RULE_NONE');
    }
    if (type === 'pattern') {
        return item.rule.ruleDefinition || item.rule.ruleId || i18n.t(shared + 'RULE_NOT_AVAILABLE');
    }
    if (type === 'central') {
        const domain = item.rule.ruleDefinition || item.rule.listName || item.target;
        const scope = item.rule.scope === 'DEVICE'
            ? i18n.t(shared + 'RULE_SCOPE_DEVICE')
            : item.rule.scope === 'USER'
                ? i18n.t(shared + 'RULE_SCOPE_USER')
                : '';
        return scope ? domain + ' · ' + scope : domain;
    }
    if (type === 'list' || type === 'https_exception') {
        return i18n.t(shared + 'RULE_ENTRY', { target: item.target });
    }
    if (type === 'exception') {
        return item.rule.ruleId
            ? i18n.t(shared + 'RULE_ID', { id: item.rule.ruleId })
            : i18n.t(shared + 'RULE_NOT_AVAILABLE');
    }
    if (type === 'whitelist') {
        return item.target;
    }
    return item.rule.ruleDefinition || item.rule.ruleId || i18n.t(shared + 'RULE_NOT_AVAILABLE');
}

function showRuleState(item: DecisionItemDto): boolean {
    if (isConnectionDecision(item)) {
        return false;
    }
    return item.ruleState !== 'no_rule' && !(item.rule.type === 'none' && item.ruleState === 'no_rule');
}

function ruleStateLabel(item: DecisionItemDto): string {
    const state = (item.ruleState || '').trim().toLowerCase();
    const key = shared + 'RULE_STATE.' + state.replace(/[^a-z0-9]+/g, '_').toUpperCase();
    if (state && i18n.has(key)) {
        return i18n.t(key);
    }
    return i18n.t(shared + 'RULE_STATE.UNKNOWN', { state: state || '-' });
}

function deviceAnalysisAvailable(item: DecisionItemDto): boolean | undefined {
    if (item.jump?.kind !== 'deviceAnalysis' || !item.jump.runId) {
        return undefined;
    }
    const runId = item.jump.runId;
    return Object.prototype.hasOwnProperty.call(runAvailability.value, runId)
        ? runAvailability.value[runId]
        : undefined;
}

function jumpState(item: DecisionItemDto): DecisionJumpState {
    return decisionJumpAvailability(item, deviceAnalysisAvailable(item));
}

function jumpReasonText(item: DecisionItemDto): string {
    const state = jumpState(item);
    return state.reasonKey ? i18n.t(state.reasonKey) : '';
}

function jumpTitle(item: DecisionItemDto): string {
    const reason = jumpReasonText(item);
    return reason || i18n.t(jumpState(item).labelKey);
}

function jumpReasonId(item: DecisionItemDto, variant: 'table' | 'card'): string {
    const safeId = String(item.id || '').replace(/[^A-Za-z0-9_-]/g, '-');
    return panelUid + '-jump-reason-' + variant + '-' + safeId;
}

function openJump(item: DecisionItemDto): void {
    if (isConnectionDecision(item)) {
        return;
    }
    const state = jumpState(item);
    if (!state.enabled) {
        return;
    }
    executeDecisionNavigation(
        ctx.router,
        buildDecisionJumpNavigation(item, deviceAnalysisAvailable(item))
    );
}

function canHandoff(item: DecisionItemDto): boolean {
    if (isConnectionDecision(item)) {
        return false;
    }
    return buildDecisionHandoffNavigation(item) !== null;
}

function handoff(item: DecisionItemDto): void {
    if (isConnectionDecision(item)) {
        return;
    }
    executeDecisionNavigation(ctx.router, buildDecisionHandoffNavigation(item));
}

function showHttpsExceptionAction(item: DecisionItemDto): boolean {
    return !isConnectionDecision(item)
        && item.layer === 'PATTERN'
        && item.jump?.kind !== 'httpsException'
        && buildHttpsExceptionOpenNavigation(item.target) !== null;
}

function openHttpsException(item: DecisionItemDto): void {
    executeDecisionNavigation(ctx.router, buildHttpsExceptionOpenNavigation(item.target));
}

function canOpenDevice(item: DecisionItemDto): boolean {
    return showDevice.value && buildDeviceDetailsNavigation(item.device.id) !== null;
}

function openDevice(item: DecisionItemDto): void {
    if (!showDevice.value) {
        return;
    }
    executeDecisionNavigation(ctx.router, buildDeviceDetailsNavigation(item.device.id));
}
</script>

<template>
    <section
        ref="sectionRef"
        class="pf-decisions"
        :class="'pf-decisions-' + props.mode"
        :data-decisions-panel="props.mode"
        :aria-labelledby="props.showTitle ? titleId : undefined"
        :aria-label="props.showTitle ? undefined : i18n.t(props.titleKey)"
        :aria-busy="loading || loadingMore ? 'true' : 'false'"
        tabindex="-1"
    >
        <header v-if="props.showTitle" class="pf-decisions-header">
            <h5 :id="titleId">{{ i18n.t(props.titleKey) }}</h5>
        </header>

        <template v-if="!response && loading">
            <div class="pf-decisions-loading" role="status" aria-live="polite" data-decisions-loading>
                <span class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                <span>{{ i18n.t(shared + 'LOADING') }}</span>
            </div>
            <div class="pf-decisions-skeleton" aria-hidden="true" data-decisions-skeleton>
                <div v-for="index in 3" :key="index" class="pf-decisions-skeleton-row"></div>
            </div>
        </template>

        <div v-else-if="!response && error" class="pf-decisions-error" role="alert" data-decisions-error>
            <p>{{ i18n.t(error) }}</p>
            <button type="button" class="eb-button eb-button-secondary pf-decisions-retry" @click="retry">
                {{ i18n.t(shared + 'RETRY') }}
            </button>
        </div>

        <template v-else-if="response">
            <div class="pf-decisions-meta" data-decisions-meta>
                <span v-if="windowText" class="pf-decisions-meta-window" data-decisions-window>{{ windowText }}</span>
                <span class="pf-decisions-meta-coverage" data-decisions-coverage>{{ coverageText }}</span>
                <span v-if="recordingEnabled !== null" class="pf-decisions-meta-recording" data-decisions-recording-state>
                    {{ recordingEnabled ? i18n.t(shared + 'RECORDING_ON') : i18n.t(shared + 'RECORDING_OFF_LABEL') }}
                </span>
                <span v-if="source" class="pf-decisions-meta-source" data-decisions-source>
                    <span>{{ i18n.t(shared + 'SOURCE_LABEL') }}</span>
                    <StatisticsStatusBadge :status="source.status" :reason="source.reason" subtle />
                </span>
            </div>

            <p v-if="retentionNotice" class="pf-decisions-note" role="note" data-decisions-retention>
                {{ i18n.t(shared + 'RETENTION_NOTICE') }}
            </p>
            <p v-if="beforeCoverageRange" class="pf-decisions-note" role="note" data-decisions-before-coverage>
                {{ i18n.t(shared + 'BEFORE_COVERAGE_NOTE', { time: timestamp(decisionStart) }) }}
            </p>
            <p v-if="recordingOff && items.length > 0" class="pf-decisions-note" role="note" data-decisions-recording-off>
                {{ i18n.t(shared + 'RECORDING_OFF_RETAINED') }}
            </p>
            <p v-if="showDropped" class="pf-decisions-warning" role="note" data-decisions-dropped>
                {{ i18n.t(shared + 'DROPPED', { count: numberText(droppedCount) }) }}
            </p>
            <p v-if="scanTruncated" class="pf-decisions-warning" role="note" data-decisions-scan-truncated>
                {{ i18n.t(shared + 'SCAN_TRUNCATED', { count: numberText(page?.scanned) }) }}
            </p>

            <div v-if="sourceUnavailable" class="pf-decisions-error-banner" role="alert" data-decisions-source-unavailable>
                <span>{{ i18n.t(shared + 'SOURCE_UNAVAILABLE') }}</span>
                <button type="button" class="eb-button eb-button-secondary" @click="reloadFirst">
                    {{ i18n.t(shared + 'RETRY') }}
                </button>
            </div>

            <dl class="pf-decisions-summary" :aria-label="i18n.t(shared + 'SUMMARY_ARIA')">
                <div class="pf-decisions-summary-item">
                    <dt>{{ i18n.t(shared + 'SUMMARY_CHECKS') }}</dt>
                    <dd data-summary="attempts">{{ numberText(summary?.attempts) }}</dd>
                </div>
                <div class="pf-decisions-summary-item">
                    <dt>{{ i18n.t(shared + 'SUMMARY_ALLOWED') }}</dt>
                    <dd data-summary="allowed">{{ numberText(summary?.allowed) }}</dd>
                </div>
                <div class="pf-decisions-summary-item">
                    <dt>{{ i18n.t(shared + 'SUMMARY_BLOCKED') }}</dt>
                    <dd data-summary="blocked">{{ numberText(summary?.blocked) }}</dd>
                </div>
                <div class="pf-decisions-summary-item">
                    <dt>{{ i18n.t(shared + 'SUMMARY_TARGETS') }}</dt>
                    <dd data-summary="targets">{{ numberText(summary?.targets) }}</dd>
                </div>
                <div class="pf-decisions-summary-item">
                    <dt>{{ i18n.t(shared + 'SUMMARY_PARTIAL') }}</dt>
                    <dd data-summary="partialTargets">{{ numberText(summary?.partialTargets) }}</dd>
                </div>
                <div class="pf-decisions-summary-item">
                    <dt>{{ i18n.t(shared + 'SUMMARY_STAGE_MIX') }}</dt>
                    <dd data-summary="stageMixTargets">{{ numberText(summary?.stageMixTargets) }}</dd>
                </div>
            </dl>
            <p class="pf-decisions-hint">{{ i18n.t(shared + 'SUMMARY_CHECKS_HINT') }}</p>

            <div v-if="(coverage?.layers || []).length > 0" class="pf-decisions-layers" data-decisions-layers>
                <h6>{{ i18n.t(shared + 'LAYERS_TITLE') }}</h6>
                <ul class="pf-decisions-layer-list">
                    <li
                        v-for="layer in coverage?.layers || []"
                        :key="layer.layer"
                        class="pf-decisions-layer-item"
                        :data-layer="layer.layer"
                    >
                        <span class="pf-decisions-layer-name">{{ layerLabel(layer.layer) }}</span>
                        <span class="pf-decisions-layer-count">{{ numberText(layer.events) }}</span>
                        <StatisticsStatusBadge :status="layer.status" :reason="layer.reason" subtle />
                    </li>
                </ul>
                <p v-if="hasNotInstrumentedLayer" class="pf-decisions-hint">{{ i18n.t(shared + 'LAYERS_NOT_INSTRUMENTED_NOTE') }}</p>
            </div>

            <div class="pf-decisions-filters">
                <div class="pf-decisions-chips" role="group" :aria-label="i18n.t(shared + 'VIEW_GROUP_LABEL')">
                    <span class="pf-decisions-filter-label">{{ i18n.t(shared + 'VIEW_LABEL') }}</span>
                    <button
                        v-for="view in DECISION_VIEWS"
                        :key="view"
                        type="button"
                        class="pf-decisions-chip"
                        :class="{ 'is-active': filters.view === view }"
                        :aria-pressed="filters.view === view ? 'true' : 'false'"
                        :data-view="view"
                        @click="selectView(view)"
                    >
                        {{ i18n.t(shared + 'VIEW_' + view.toUpperCase()) }}
                    </button>
                </div>

                <label class="settings-field pf-decisions-filter-field">
                    <span class="settings-field-label">{{ i18n.t(shared + 'DECISION_LABEL') }}</span>
                    <select v-model="filters.decision" class="settings-select" data-decisions-filter="decision" @change="onFilterChange">
                        <option value="all">{{ i18n.t(shared + 'DECISION_ALL') }}</option>
                        <option value="allowed">{{ i18n.t(shared + 'DECISION_ALLOWED') }}</option>
                        <option value="blocked">{{ i18n.t(shared + 'DECISION_BLOCKED') }}</option>
                    </select>
                </label>

                <label class="settings-field pf-decisions-filter-field">
                    <span class="settings-field-label">{{ i18n.t(shared + 'LAYER_LABEL') }}</span>
                    <select v-model="filters.layer" class="settings-select" data-decisions-filter="layer" @change="onFilterChange">
                        <option value="all">{{ i18n.t(shared + 'LAYER_ALL') }}</option>
                        <option v-for="layer in DECISION_LAYERS" :key="layer" :value="layer">
                            {{ layerLabel(layer) }}
                        </option>
                    </select>
                </label>

                <form class="pf-decisions-target-form" @submit.prevent="applyTarget">
                    <label class="settings-field pf-decisions-target-field" :for="targetInputId">
                        <span class="settings-field-label">{{ i18n.t(shared + 'TARGET_LABEL') }}</span>
                        <input
                            :id="targetInputId"
                            v-model="targetInput"
                            type="search"
                            class="settings-input"
                            :placeholder="i18n.t(shared + 'TARGET_PLACEHOLDER')"
                            :maxlength="DECISION_MAX_TARGET_LENGTH"
                            :aria-invalid="targetErrorKey ? 'true' : undefined"
                            :aria-describedby="targetErrorKey ? targetHintId + ' ' + targetErrorId : targetHintId"
                            autocomplete="off"
                            data-decisions-target-input
                        >
                    </label>
                    <div class="pf-decisions-target-actions">
                        <button type="submit" class="eb-button eb-button-secondary pf-decisions-target-apply">
                            {{ i18n.t(shared + 'TARGET_APPLY') }}
                        </button>
                        <button v-if="appliedTarget" type="button" class="eb-button eb-button-secondary" @click="clearTarget">
                            {{ i18n.t(shared + 'TARGET_CLEAR') }}
                        </button>
                    </div>
                    <p :id="targetHintId" class="pf-decisions-hint">{{ i18n.t(shared + 'TARGET_HINT') }}</p>
                    <p v-if="targetErrorKey" :id="targetErrorId" class="settings-field-error" role="alert" data-decisions-target-error>
                        {{ i18n.t(targetErrorKey) }}
                    </p>
                    <p v-if="appliedTarget" class="pf-decisions-active-filter" data-decisions-active-target>
                        {{ i18n.t(shared + 'TARGET_FILTER_ACTIVE', { target: appliedTarget }) }}
                    </p>
                </form>

                <button type="button" class="eb-button eb-button-secondary pf-decisions-refresh" :disabled="loading" @click="reloadFirst">
                    {{ i18n.t(shared + 'REFRESH') }}
                </button>
            </div>

            <p :id="partialExplanationId" class="pf-decisions-explanation" role="note">
                {{ i18n.t(shared + 'PARTIAL_EXPLANATION') }}
            </p>
            <p :id="stageMixExplanationId" class="pf-decisions-hint">{{ i18n.t(shared + 'STAGE_MIX_NOT_PARTIAL') }}</p>
            <p
                v-if="showConnectionNote"
                class="pf-decisions-explanation pf-decisions-connection-note"
                role="note"
                data-decisions-connection-note
            >{{ i18n.t(shared + 'CONNECTION_NOTE') }}</p>

            <div v-if="error" class="pf-decisions-error-banner" role="alert" data-decisions-error>
                <span>{{ i18n.t(error) }}</span>
                <button type="button" class="eb-button eb-button-secondary pf-decisions-retry" @click="retry">
                    {{ i18n.t(shared + 'RETRY') }}
                </button>
            </div>

            <div v-if="loading" class="pf-decisions-refreshing" role="status" aria-live="polite" data-decisions-refreshing>
                <span class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                <span>{{ i18n.t(shared + 'LOADING') }}</span>
            </div>

            <div v-if="items.length === 0 && !loading" class="pf-decisions-empty" role="status" :data-decisions-empty="emptyKind">
                {{ emptyText }}
            </div>

            <template v-if="items.length > 0">
                <div class="settings-table-scroll pf-decisions-table-wrap">
                    <table class="settings-table pf-decisions-table" :aria-describedby="partialExplanationId">
                        <caption class="settings-statistics-sr-only">{{ i18n.t(shared + 'TABLE_CAPTION') }}</caption>
                        <thead>
                            <tr>
                                <th scope="col">{{ i18n.t(shared + 'COL_TIME') }}</th>
                                <th scope="col">{{ i18n.t(shared + 'COL_TARGET') }}</th>
                                <th v-if="showDevice" scope="col">{{ i18n.t(shared + 'COL_DEVICE') }}</th>
                                <th scope="col">{{ i18n.t(shared + 'COL_DECISION') }}</th>
                                <th scope="col">{{ i18n.t(shared + 'COL_LIST') }}</th>
                                <th scope="col">{{ i18n.t(shared + 'COL_RULE') }}</th>
                                <th scope="col">{{ i18n.t(shared + 'COL_ACTIONS') }}</th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr
                                v-for="item in items"
                                :key="item.id"
                                :class="{ 'pf-decisions-row-connection': isConnectionDecision(item) }"
                                :data-decision-id="item.id"
                                :data-decision-target="item.target"
                                :data-item-kind="isConnectionDecision(item) ? 'connection' : undefined"
                            >
                                <th scope="row" class="pf-decisions-time" :title="item.ts || undefined">
                                    {{ eventTimestamp(item.ts) }}
                                </th>
                                <td class="pf-decisions-target-cell">
                                    <button
                                        type="button"
                                        class="pf-decisions-target-button"
                                        :title="item.target"
                                        @click="filterByTarget(item.target)"
                                    >{{ item.target }}</button>
                                    <span class="pf-decisions-layer-chip" :data-layer="item.layer">{{ layerLabel(item.layer) }}</span>
                                    <span
                                        v-if="isConnectionDecision(item)"
                                        class="pf-decisions-kind-chip"
                                        data-kind-chip="connection"
                                    >{{ i18n.t(shared + 'KIND_CONNECTION') }}</span>
                                </td>
                                <td v-if="showDevice" class="pf-decisions-device">
                                    <button
                                        v-if="canOpenDevice(item)"
                                        type="button"
                                        class="pf-decisions-device-link"
                                        :title="deviceText(item)"
                                        @click="openDevice(item)"
                                    >{{ deviceText(item) }}</button>
                                    <span v-else>{{ deviceText(item) }}</span>
                                </td>
                                <td class="pf-decisions-decision-cell">
                                    <span
                                        class="pf-decisions-badge"
                                        :class="decisionClass(item)"
                                        :data-decision="item.decision"
                                        :data-kind="isConnectionDecision(item) ? 'connection' : undefined"
                                    >
                                        <span aria-hidden="true">{{ decisionIcon(item) }}</span>
                                        <span>{{ decisionLabel(item) }}</span>
                                    </span>
                                    <span
                                        v-if="showTargetClassContext(item)"
                                        class="pf-decisions-context-badge"
                                        data-target-class="context"
                                    >{{ i18n.t(shared + 'CLASS_CONNECTION_CONTEXT') }}</span>
                                    <template v-else>
                                        <span
                                            class="pf-decisions-class-badge"
                                            :class="targetClassClass(item)"
                                            :data-target-class="item.targetClass"
                                            :aria-describedby="item.targetClass === 'partiallyBlocked' ? partialExplanationId : undefined"
                                        >
                                            <span aria-hidden="true">{{ targetClassIcon(item.targetClass) }}</span>
                                            <span>{{ targetClassLabel(item.targetClass) }}</span>
                                        </span>
                                        <template v-if="showTargetClassification(item)">
                                            <span
                                                v-for="reason in item.partialReasons"
                                                :key="reason"
                                                class="pf-decisions-reason"
                                                :data-partial-reason="reason"
                                            >{{ partialReasonLabel(reason) }}</span>
                                            <span
                                                v-if="item.stageMix"
                                                class="pf-decisions-stagemix"
                                                :aria-describedby="stageMixExplanationId"
                                                data-stage-mix
                                            >
                                                <span aria-hidden="true">i</span>
                                                <span>{{ i18n.t(shared + 'STAGE_MIX') }}</span>
                                            </span>
                                        </template>
                                    </template>
                                </td>
                                <td class="pf-decisions-list">{{ listText(item) }}</td>
                                <td class="pf-decisions-rule">
                                    <span class="pf-decisions-rule-text" :title="ruleText(item)">{{ ruleText(item) }}</span>
                                    <span
                                        v-if="showRuleState(item)"
                                        class="pf-decisions-rule-state"
                                        :data-rule-state="item.ruleState"
                                    >{{ ruleStateLabel(item) }}</span>
                                </td>
                                <td class="pf-decisions-actions" :data-decision-actions="item.id">
                                    <template v-if="!isConnectionDecision(item)">
                                        <button
                                            type="button"
                                            class="eb-button eb-button-secondary pf-decisions-action pf-decisions-jump-button"
                                            data-action="jump"
                                            :data-jump-kind="item.jump?.kind || 'none'"
                                            :disabled="!jumpState(item).enabled"
                                            :title="jumpTitle(item)"
                                            :aria-describedby="!jumpState(item).enabled ? jumpReasonId(item, 'table') : undefined"
                                            @click="openJump(item)"
                                        >{{ i18n.t(jumpState(item).labelKey) }}</button>
                                        <span
                                            v-if="!jumpState(item).enabled"
                                            :id="jumpReasonId(item, 'table')"
                                            class="pf-decisions-action-reason"
                                            :data-jump-reason="jumpState(item).reasonKey"
                                        >{{ jumpReasonText(item) }}</span>
                                        <button
                                            v-if="canHandoff(item)"
                                            type="button"
                                            class="eb-button eb-button-secondary pf-decisions-action pf-decisions-handoff-button"
                                            data-action="handoff"
                                            :title="i18n.t(shared + 'ACTION_HANDOFF_HINT')"
                                            @click="handoff(item)"
                                        >{{ i18n.t(shared + 'ACTION_HANDOFF') }}</button>
                                        <button
                                            v-if="showHttpsExceptionAction(item)"
                                            type="button"
                                            class="eb-button eb-button-secondary pf-decisions-action pf-decisions-https-action"
                                            data-action="https-exception"
                                            @click="openHttpsException(item)"
                                        >{{ i18n.t(shared + 'ACTION_HTTPS_EXCEPTION') }}</button>
                                    </template>
                                    <span
                                        v-else
                                        class="pf-decisions-action-context"
                                        data-action-context="connection"
                                    >{{ i18n.t(shared + 'ACTION_CONNECTION_CONTEXT') }}</span>
                                    <slot v-if="hasExtraRowActions" name="row-actions" :item="item" />
                                </td>
                            </tr>
                        </tbody>
                    </table>
                </div>

                <ul class="pf-decisions-cards" :aria-label="i18n.t(shared + 'LIST_ARIA')">
                    <li
                        v-for="item in items"
                        :key="'card-' + item.id"
                        class="pf-decisions-card"
                        :class="{ 'pf-decisions-card-connection': isConnectionDecision(item) }"
                        :data-decision-id="item.id"
                        :data-decision-target="item.target"
                        :data-item-kind="isConnectionDecision(item) ? 'connection' : undefined"
                    >
                        <dl class="pf-decisions-card-dl">
                            <div class="pf-decisions-card-item">
                                <dt>{{ i18n.t(shared + 'COL_TIME') }}</dt>
                                <dd :title="item.ts || undefined">{{ eventTimestamp(item.ts) }}</dd>
                            </div>
                            <div class="pf-decisions-card-item">
                                <dt>{{ i18n.t(shared + 'COL_TARGET') }}</dt>
                                <dd>
                                    <button
                                        type="button"
                                        class="pf-decisions-target-button"
                                        :title="item.target"
                                        @click="filterByTarget(item.target)"
                                    >{{ item.target }}</button>
                                    <span class="pf-decisions-layer-chip" :data-layer="item.layer">{{ layerLabel(item.layer) }}</span>
                                    <span
                                        v-if="isConnectionDecision(item)"
                                        class="pf-decisions-kind-chip"
                                        data-kind-chip="connection"
                                    >{{ i18n.t(shared + 'KIND_CONNECTION') }}</span>
                                </dd>
                            </div>
                            <div v-if="showDevice" class="pf-decisions-card-item">
                                <dt>{{ i18n.t(shared + 'COL_DEVICE') }}</dt>
                                <dd>
                                    <button
                                        v-if="canOpenDevice(item)"
                                        type="button"
                                        class="pf-decisions-device-link"
                                        :title="deviceText(item)"
                                        @click="openDevice(item)"
                                    >{{ deviceText(item) }}</button>
                                    <span v-else>{{ deviceText(item) }}</span>
                                </dd>
                            </div>
                            <div class="pf-decisions-card-item">
                                <dt>{{ i18n.t(shared + 'COL_DECISION') }}</dt>
                                <dd>
                                    <span
                                        class="pf-decisions-badge"
                                        :class="decisionClass(item)"
                                        :data-decision="item.decision"
                                        :data-kind="isConnectionDecision(item) ? 'connection' : undefined"
                                    >
                                        <span aria-hidden="true">{{ decisionIcon(item) }}</span>
                                        <span>{{ decisionLabel(item) }}</span>
                                    </span>
                                    <span
                                        v-if="showTargetClassContext(item)"
                                        class="pf-decisions-context-badge"
                                        data-target-class="context"
                                    >{{ i18n.t(shared + 'CLASS_CONNECTION_CONTEXT') }}</span>
                                    <template v-else>
                                        <span
                                            class="pf-decisions-class-badge"
                                            :class="targetClassClass(item)"
                                            :data-target-class="item.targetClass"
                                            :aria-describedby="item.targetClass === 'partiallyBlocked' ? partialExplanationId : undefined"
                                        >
                                            <span aria-hidden="true">{{ targetClassIcon(item.targetClass) }}</span>
                                            <span>{{ targetClassLabel(item.targetClass) }}</span>
                                        </span>
                                        <template v-if="showTargetClassification(item)">
                                            <span
                                                v-for="reason in item.partialReasons"
                                                :key="reason"
                                                class="pf-decisions-reason"
                                                :data-partial-reason="reason"
                                            >{{ partialReasonLabel(reason) }}</span>
                                            <span
                                                v-if="item.stageMix"
                                                class="pf-decisions-stagemix"
                                                :aria-describedby="stageMixExplanationId"
                                                data-stage-mix
                                            >
                                                <span aria-hidden="true">i</span>
                                                <span>{{ i18n.t(shared + 'STAGE_MIX') }}</span>
                                            </span>
                                        </template>
                                    </template>
                                </dd>
                            </div>
                            <div class="pf-decisions-card-item">
                                <dt>{{ i18n.t(shared + 'COL_LIST') }}</dt>
                                <dd>{{ listText(item) }}</dd>
                            </div>
                            <div class="pf-decisions-card-item">
                                <dt>{{ i18n.t(shared + 'COL_RULE') }}</dt>
                                <dd>
                                    <span class="pf-decisions-rule-text" :title="ruleText(item)">{{ ruleText(item) }}</span>
                                    <span
                                        v-if="showRuleState(item)"
                                        class="pf-decisions-rule-state"
                                        :data-rule-state="item.ruleState"
                                    >{{ ruleStateLabel(item) }}</span>
                                </dd>
                            </div>
                            <div class="pf-decisions-card-item pf-decisions-card-actions">
                                <dt>{{ i18n.t(shared + 'COL_ACTIONS') }}</dt>
                                <dd class="pf-decisions-actions" :data-decision-actions="'card-' + item.id">
                                    <template v-if="!isConnectionDecision(item)">
                                        <button
                                            type="button"
                                            class="eb-button eb-button-secondary pf-decisions-action pf-decisions-jump-button"
                                            data-action="jump"
                                            :data-jump-kind="item.jump?.kind || 'none'"
                                            :disabled="!jumpState(item).enabled"
                                            :title="jumpTitle(item)"
                                            :aria-describedby="!jumpState(item).enabled ? jumpReasonId(item, 'card') : undefined"
                                            @click="openJump(item)"
                                        >{{ i18n.t(jumpState(item).labelKey) }}</button>
                                        <span
                                            v-if="!jumpState(item).enabled"
                                            :id="jumpReasonId(item, 'card')"
                                            class="pf-decisions-action-reason"
                                            :data-jump-reason="jumpState(item).reasonKey"
                                        >{{ jumpReasonText(item) }}</span>
                                        <button
                                            v-if="canHandoff(item)"
                                            type="button"
                                            class="eb-button eb-button-secondary pf-decisions-action pf-decisions-handoff-button"
                                            data-action="handoff"
                                            :title="i18n.t(shared + 'ACTION_HANDOFF_HINT')"
                                            @click="handoff(item)"
                                        >{{ i18n.t(shared + 'ACTION_HANDOFF') }}</button>
                                        <button
                                            v-if="showHttpsExceptionAction(item)"
                                            type="button"
                                            class="eb-button eb-button-secondary pf-decisions-action pf-decisions-https-action"
                                            data-action="https-exception"
                                            @click="openHttpsException(item)"
                                        >{{ i18n.t(shared + 'ACTION_HTTPS_EXCEPTION') }}</button>
                                    </template>
                                    <span
                                        v-else
                                        class="pf-decisions-action-context"
                                        data-action-context="connection"
                                    >{{ i18n.t(shared + 'ACTION_CONNECTION_CONTEXT') }}</span>
                                    <slot v-if="hasExtraRowActions" name="row-actions" :item="item" />
                                </dd>
                            </div>
                        </dl>
                    </li>
                </ul>
            </template>

            <div v-if="hasMore" class="pf-decisions-more">
                <button
                    ref="loadMoreButton"
                    type="button"
                    class="eb-button eb-button-secondary pf-decisions-load-more"
                    :disabled="loadingMore || loading"
                    @click="loadMore"
                >
                    {{ loadingMore ? i18n.t(shared + 'LOADING_MORE') : i18n.t(shared + 'LOAD_MORE') }}
                </button>
            </div>

            <div class="settings-statistics-sr-only" role="status" aria-live="polite" data-decisions-live>
                {{ liveStatusText }}
            </div>
        </template>
    </section>
</template>
