<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue';
import { settingsContextKey } from '../../context';
import HelpIcon from '../HelpIcon.vue';
import {
    ANALYSIS_PRESETS,
    createAnalysisContextStore,
    isSafeReturnTo,
    returnToHashTarget,
    type AnalysisPreset
} from '../../services/analysisContext';
import {
    DiagnosticToolsService,
    canonicalToolId,
    diagnosticActionError,
    diagnosticRunStateKeyForTool,
    diagnosticToolNameKey,
    formatDiagnosticDateTime,
    formatDiagnosticTime,
    isDeviceAnalysisPreparing,
    isDiagnosticInactiveError,
    type DiagnosticRun,
    type DiagnosticToolDescriptor,
    type DiagnosticUserActionError
} from '../../services/diagnosticTools';
import DoctorActiveIndicator from '../doctor/DoctorActiveIndicator.vue';
import DoctorRunCard from '../doctor/DoctorRunCard.vue';
import DoctorSslCard from '../doctor/DoctorSslCard.vue';
import DoctorToolCard from '../doctor/DoctorToolCard.vue';
import DeviceAnalysisWorkspace from '../doctor/device-analysis/DeviceAnalysisWorkspace.vue';
import DoctorTorView from '../doctor/DoctorTorView.vue';
import { useDiagnosticRunsPoller } from '../doctor/useDiagnosticRunsPoller';
import {
    doctorCompareLabel,
    doctorDeviceLabel,
    doctorLocationQuery,
    doctorRangeLabel,
    doctorUnitLabel,
    navigateHash,
    originLabelForReturnTo,
    parseHashQueryString,
    writeDoctorLocationQuery,
    type DoctorDevice
} from '../doctor/doctorContext';

type DoctorView = 'diagnose' | 'tools' | 'runs' | 'tor' | 'device-analysis';

const TABS: Array<{ view: DoctorView; labelKey: string }> = [
    { view: 'diagnose', labelKey: 'ADMINCONSOLE.DIAGNOSTICS.TABS.DIAGNOSE' },
    { view: 'tools', labelKey: 'ADMINCONSOLE.DIAGNOSTICS.TABS.TOOLS' },
    { view: 'runs', labelKey: 'ADMINCONSOLE.DIAGNOSTICS.TABS.RUNS' },
    { view: 'tor', labelKey: 'ADMINCONSOLE.DIAGNOSTICS.TABS.TOR' }
];

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const locale = computed(() => (i18n.locale.value === 'de' ? 'de' : 'en'));

const service = computed<DiagnosticToolsService>(() => {
    const injected = (ctx as unknown as { diagnosticTools?: DiagnosticToolsService }).diagnosticTools;
    return injected || new DiagnosticToolsService(ctx.api, ctx.logger);
});

const contextStore = createAnalysisContextStore({ scope: 'doctor' });
const requestedContext = computed(() => contextStore.context);

const activeView = ref<DoctorView>('diagnose');
const selectedTool = ref('');
const selectedRunId = ref('');
const returnTo = ref<string | null>(null);
const devices = ref<DoctorDevice[]>([]);
const tools = ref<DiagnosticToolDescriptor[]>([]);
const toolsLoading = ref(true);
const toolsError = ref('');
const gatingInactive = ref(false);
const expandedRecentId = ref<string | null>(null);
const focusRunId = ref<string | null>(null);
const pendingActions = reactive<Record<string, 'end' | 'cancel'>>({});
const runErrors = reactive<Record<string, string>>({});
const stoppingAll = ref(false);
const completedNotice = ref<{ runId: string; toolName: string } | null>(null);

// Existing diagnosis table state.
const diagnosisResult = ref<Array<Record<string, any>>>([]);
const filteredDiagnosisResult = ref<Array<Record<string, any>>>([]);
const selectedExperienceLevel = ref<'NOVICE' | 'EXPERT'>('NOVICE');
const levels: Array<'NOVICE' | 'EXPERT'> = ['NOVICE', 'EXPERT'];
const loading = ref(true);
const rows = computed(() => filteredDiagnosisResult.value);

const nowMs = ref(Date.now());
let nowTimer: ReturnType<typeof setInterval> | undefined;
let disposed = false;

const rawDeveloperActive = computed(() => {
    const developer = ctx.developer as unknown as {
        isActive?: () => boolean;
        state?: { active?: boolean };
    } | undefined;
    if (!developer) {
        return false;
    }
    if (typeof developer.isActive === 'function') {
        return developer.isActive();
    }
    return developer.state?.active === true;
});
const developerActive = computed(() => rawDeveloperActive.value && !gatingInactive.value);

const poller = useDiagnosticRunsPoller(service.value, {
    limit: 20,
    hideWhenDocumentHidden: true,
    onCompleted: (run) => {
        handleCompleted(run);
    }
});
const activeRuns = poller.active;
const recentRuns = poller.recent;
const runsLoading = poller.loading;
const runsLoaded = poller.loaded;
const runsError = poller.error;

const stoppableActive = computed(() => activeRuns.value.filter((run) => run.endSupported !== false));

const torProbeDescriptor = computed<DiagnosticToolDescriptor | null>(() =>
    tools.value.find((descriptor) => descriptor.id === 'TOR_PROBE') || null);

const selectedToolDescriptor = computed<DiagnosticToolDescriptor | null>(() => {
    if (!selectedTool.value) {
        return null;
    }
    return tools.value.find((descriptor) => descriptor.id === selectedTool.value) || null;
});
const unknownToolRequested = computed(() => !!selectedTool.value && !toolsLoading.value
    && !toolsError.value && tools.value.length > 0 && !selectedToolDescriptor.value);

const rangeSelectValue = computed(() => {
    const range = requestedContext.value.range || {};
    return range.from && range.to ? '__custom' : (range.preset || '1h');
});
const isCustomRange = computed(() => !!(requestedContext.value.range?.from && requestedContext.value.range?.to));

const deviceOptions = computed<DoctorDevice[]>(() => {
    const list = devices.value.slice();
    const selected = requestedContext.value.deviceId;
    if (selected && !list.some((device) => device.id === selected)) {
        list.push({ id: selected, name: selected });
    }
    return list;
});

const backLabel = computed(() => {
    if (returnTo.value && isSafeReturnTo(returnTo.value)) {
        const origin = originLabelForReturnTo(returnTo.value, i18n);
        return i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.BACK_TO_ORIGIN', { origin });
    }
    return developerActive.value
        ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.BACK_TO_STATISTICS')
        : i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.BACK_TO_DASHBOARD');
});

const backDataAttr = computed(() => (returnTo.value && isSafeReturnTo(returnTo.value) ? 'origin' : 'fallback'));

function parseDoctorView(value: unknown): DoctorView | null {
    if (typeof value !== 'string') {
        return null;
    }
    const normalized = value.trim().toLowerCase();
    if (normalized === 'diagnose' || normalized === 'diagnosis') {
        return 'diagnose';
    }
    if (normalized === 'tools' || normalized === 'werkzeuge') {
        return 'tools';
    }
    if (normalized === 'runs' || normalized === 'aufzeichnungen') {
        return 'runs';
    }
    if (normalized === 'tor') {
        return 'tor';
    }
    if (normalized === 'device-analysis' || normalized === 'deviceanalysis' || normalized === 'device_analysis') {
        return 'device-analysis';
    }
    return null;
}

function currentRouteQuery(): Record<string, string> {
    if (typeof window === 'undefined') {
        return {};
    }
    const hash = window.location.hash || '';
    if (/^#!?\/doctor(?:\/)?(?:\?|$)/.test(hash)) {
        const index = hash.indexOf('?');
        return index === -1 ? {} : parseHashQueryString(hash.slice(index + 1));
    }
    const current = ctx.router?.current?.value as { params?: { query?: Record<string, string> }; query?: Record<string, string> } | undefined;
    return { ...(current?.params?.query || {}), ...(current?.query || {}) };
}

function applyRouteQuery(query: Record<string, string>, initial: boolean): void {
    const viewValue = query.view !== undefined ? query.view : query.tab;
    const view = parseDoctorView(viewValue);
    const rawTool = typeof query.tool === 'string' ? query.tool.trim() : '';
    const tool = rawTool ? (canonicalToolId(rawTool) || rawTool.toUpperCase()) : '';
    if (initial) {
        contextStore.hydrateFromQuery(query, 'doctor');
        returnTo.value = isSafeReturnTo(query.returnTo) ? query.returnTo : null;
        if (view) {
            activeView.value = view;
        } else if (tool) {
            activeView.value = 'tools';
        }
        selectedTool.value = tool;
        selectedRunId.value = typeof query.runId === 'string' ? query.runId.trim() : '';
        if (activeView.value === 'device-analysis' && !selectedRunId.value) {
            activeView.value = 'runs';
        }
        return;
    }
    if (query.view !== undefined || query.tab !== undefined) {
        const parsed = parseDoctorView(viewValue);
        if (parsed) {
            activeView.value = parsed;
        }
    }
    if (query.tool !== undefined) {
        const raw = typeof query.tool === 'string' ? query.tool.trim() : '';
        selectedTool.value = raw ? (canonicalToolId(raw) || raw.toUpperCase()) : '';
    }
    selectedRunId.value = typeof query.runId === 'string' ? query.runId.trim() : '';
    if (activeView.value === 'device-analysis' && !selectedRunId.value) {
        activeView.value = 'runs';
    }
    returnTo.value = isSafeReturnTo(query.returnTo) ? query.returnTo : null;
    contextStore.hydrateFromQuery(query, 'doctor');
}

function syncViewUrl(view: DoctorView = activeView.value): void {
    if (typeof window === 'undefined') {
        return;
    }
    const hash = window.location.hash || '';
    if (hash && !/^#!?\/doctor/.test(hash)) {
        return;
    }
    writeDoctorLocationQuery({
        view,
        tool: selectedTool.value || null,
        runId: view === 'device-analysis' ? (selectedRunId.value || null) : null
    });
}

function selectView(view: DoctorView): void {
    if (!TABS.some((tab) => tab.view === view)) {
        return;
    }
    activeView.value = view;
    selectedRunId.value = '';
    syncViewUrl(view);
    void nextTick(() => {
        const element = document.getElementById('doctor-tab-' + view);
        if (element instanceof HTMLElement && document.activeElement
            && document.activeElement.getAttribute('role') === 'tab') {
            element.focus();
        }
    });
}

function isTabActive(view: DoctorView): boolean {
    return activeView.value === view || (activeView.value === 'device-analysis' && view === 'runs');
}

function onTabKeydown(event: KeyboardEvent, view: DoctorView): void {
    const index = TABS.findIndex((tab) => tab.view === view);
    let nextIndex = index;
    if (event.key === 'ArrowRight') {
        nextIndex = (index + 1) % TABS.length;
    } else if (event.key === 'ArrowLeft') {
        nextIndex = (index - 1 + TABS.length) % TABS.length;
    } else if (event.key === 'Home') {
        nextIndex = 0;
    } else if (event.key === 'End') {
        nextIndex = TABS.length - 1;
    } else {
        return;
    }
    event.preventDefault();
    const nextView = TABS[nextIndex].view;
    activeView.value = nextView;
    selectedRunId.value = '';
    syncViewUrl(nextView);
    void nextTick(() => {
        const element = document.getElementById('doctor-tab-' + nextView);
        if (element instanceof HTMLElement) {
            element.focus();
        }
    });
}

function onDeviceChange(event: Event): void {
    const value = (event.target as HTMLSelectElement).value;
    contextStore.update({ deviceId: value === 'all' ? undefined : value });
}

function onRangeChange(event: Event): void {
    const value = (event.target as HTMLSelectElement).value;
    if (value === '__custom') {
        return;
    }
    contextStore.update({ range: { preset: value as AnalysisPreset } });
}

function navigateBack(): void {
    if (returnTo.value && isSafeReturnTo(returnTo.value)) {
        const target = returnToHashTarget(returnTo.value);
        if (target) {
            navigateHash(target);
            return;
        }
    }
    if (developerActive.value) {
        navigateHash('#!/developer?tab=statistics&view=overview');
        return;
    }
    const consoleService = ctx.console as unknown as { getDashboardUrl?: () => string | undefined; dashboardUrl?: string } | undefined;
    const dashboardUrl = (consoleService && typeof consoleService.getDashboardUrl === 'function'
        ? consoleService.getDashboardUrl()
        : consoleService?.dashboardUrl) || '/dashboard/';
    try {
        window.location.assign(dashboardUrl);
    } catch (e) {
        navigateHash('#!/home');
    }
}

function handleInactive(): void {
    gatingInactive.value = true;
    const developer = ctx.developer as unknown as { state?: { active?: boolean } } | undefined;
    if (developer?.state && developer.state.active !== false) {
        developer.state.active = false;
    }
}

async function loadDiagnosis(): Promise<void> {
    loading.value = true;
    try {
        const response = await ctx.doctor.runDiagnosis();
        if (disposed) {
            return;
        }
        diagnosisResult.value = response.data || [];
        filterByLevel();
    } catch (response) {
        ctx.logger.error('Error running diagnosis', response);
    } finally {
        if (!disposed) {
            loading.value = false;
        }
    }
}

function filterByLevel(): void {
    filteredDiagnosisResult.value = diagnosisResult.value.filter((entry) =>
        entry.audience === 'EVERYONE' || entry.audience === selectedExperienceLevel.value);
}

function setExperienceLevel(level: 'NOVICE' | 'EXPERT'): void {
    selectedExperienceLevel.value = level;
    filterByLevel();
}

function severityKey(entry: Record<string, any>): string {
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

function severityIcon(entry: Record<string, any>): string {
    switch (severityKey(entry)) {
        case 'ERROR':
            return '/img/icons/ic_error.svg';
        case 'WARNING':
            return '/img/icons/ic_warning.svg';
        case 'INFO':
            return '/img/icons/ic_info_black.svg';
        default:
            return '/img/icons/ic_check_circle.svg';
    }
}

function severityClass(entry: Record<string, any>): string {
    switch (severityKey(entry)) {
        case 'ERROR':
            return 'settings-status-error';
        case 'WARNING':
            return 'settings-status-warn';
        default:
            return 'settings-status-ok';
    }
}

function showMoreInfo(entry: Record<string, any>): boolean {
    const key = severityKey(entry);
    return key === 'ERROR' || key === 'WARNING' || key === 'INFO';
}

function message(entry: Record<string, any>): string {
    return i18n.t('ADMINCONSOLE.DOCTOR.DIAGNOSIS.TABLE.MESSAGE.' + entry.tag);
}

async function loadTools(): Promise<void> {
    toolsLoading.value = true;
    toolsError.value = '';
    try {
        const response = await service.value.getTools();
        if (disposed) {
            return;
        }
        tools.value = Array.isArray(response.data) ? response.data : [];
    } catch (error) {
        if (disposed || isDiagnosticAbortedError(error)) {
            return;
        }
        if (isDiagnosticInactiveError(error)) {
            handleInactive();
        }
        toolsError.value = 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.LOAD_ERROR';
    } finally {
        if (!disposed) {
            toolsLoading.value = false;
        }
    }
}

async function loadDevices(): Promise<void> {
    const deviceService = (ctx as unknown as {
        device?: { getAll?: (reload?: boolean) => Promise<{ data?: unknown[] }> };
    }).device;
    if (!deviceService || typeof deviceService.getAll !== 'function') {
        return;
    }
    try {
        const response = await deviceService.getAll();
        if (disposed) {
            return;
        }
        const list = Array.isArray(response?.data) ? response.data : [];
        devices.value = list.map((entry) => {
            const record = entry as Record<string, unknown>;
            const id = String(record.id ?? '');
            const name = typeof record.name === 'string' && record.name.length > 0 ? record.name : id;
            const ips = Array.isArray(record.ipAddresses)
                ? record.ipAddresses.filter((ip): ip is string => typeof ip === 'string')
                : [];
            return { id, name, ips };
        }).filter((entry) => entry.id.length > 0)
            .sort((a, b) => a.name.localeCompare(b.name));
    } catch (e) {
        devices.value = [];
    }
}

function isDiagnosticAbortedError(error: unknown): boolean {
    if (error && typeof error === 'object') {
        const record = error as { status?: number; statusText?: string; name?: string };
        return record.status === 0 && record.statusText === 'aborted' || record.name === 'AbortError';
    }
    return false;
}

function toolDisplayName(run: DiagnosticRun): string {
    const descriptor = tools.value.find((entry) => entry.id === run.tool);
    if (descriptor) {
        const key = diagnosticToolNameKey(descriptor);
        if (i18n.has(key)) {
            return i18n.t(key);
        }
    }
    const key = 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.' + run.tool + '.NAME';
    return i18n.has(key) ? i18n.t(key) : run.tool;
}

function handleCompleted(run: DiagnosticRun): void {
    const toolName = toolDisplayName(run);
    completedNotice.value = { runId: run.id, toolName };
    try {
        ctx.notifications?.info('ADMINCONSOLE.DIAGNOSTICS.RUNS.NOTIFICATION_COMPLETED', { tool: toolName }, 6000);
    } catch (e) {
        // notifications are optional in minimal contexts
    }
}

function openCompletedNotice(): void {
    if (!completedNotice.value) {
        return;
    }
    const id = completedNotice.value.runId;
    activeView.value = 'runs';
    selectedRunId.value = '';
    syncViewUrl('runs');
    expandedRecentId.value = id;
    completedNotice.value = null;
    void nextTick(() => focusRunElement(id));
}

function focusRunElement(runId: string): void {
    if (typeof document === 'undefined') {
        return;
    }
    const element = document.querySelector('[data-run-id="' + runId + '"]');
    if (element instanceof HTMLElement && typeof element.scrollIntoView === 'function') {
        element.scrollIntoView({ block: 'nearest' });
    }
}

function onToolStarted(run: DiagnosticRun): void {
    if (!run) {
        return;
    }
    const toolName = toolDisplayName(run);
    const time = formatDiagnosticTime(run.endsAt, locale.value);
    const notificationKey = isDeviceAnalysisPreparing(run.tool, run.state)
        ? 'ADMINCONSOLE.DIAGNOSTICS.RUNS.NOTIFICATION_PREPARING'
        : 'ADMINCONSOLE.DIAGNOSTICS.RUNS.NOTIFICATION_STARTED';
    try {
        ctx.notifications?.info(notificationKey, { tool: toolName, time });
    } catch (e) {
        // notifications are optional
    }
    void poller.refresh().then(() => {
        if (run.tool === 'DEVICE_ANALYSIS' && run.id) {
            openDeviceAnalysis(run.id);
        }
    });
}

function onToolEnded(run: DiagnosticRun): void {
    void poller.refresh();
}

function onAnalysisChanged(): void {
    void poller.refresh();
}

function openDeviceAnalysis(runId: string): void {
    if (!runId) {
        return;
    }
    selectedRunId.value = runId;
    activeView.value = 'device-analysis';
    syncViewUrl('device-analysis');
    void nextTick(() => {
        const panel = document.getElementById('doctor-panel-device-analysis');
        if (panel instanceof HTMLElement && typeof panel.scrollIntoView === 'function') {
            panel.scrollIntoView({ block: 'start' });
        }
    });
}

function closeDeviceAnalysis(): void {
    selectedRunId.value = '';
    activeView.value = 'runs';
    syncViewUrl('runs');
    void nextTick(() => {
        const panel = document.getElementById('doctor-panel-runs');
        if (panel instanceof HTMLElement && typeof panel.scrollIntoView === 'function') {
            panel.scrollIntoView({ block: 'start' });
        }
    });
}

function onAnalysisDeleted(): void {
    closeDeviceAnalysis();
    void poller.refresh();
}

function onAnalysisBack(): void {
    if (returnTo.value && isSafeReturnTo(returnTo.value)) {
        const target = returnToHashTarget(returnTo.value);
        if (target) {
            navigateHash(target);
            return;
        }
    }
    closeDeviceAnalysis();
}

function onToolConflict(error: DiagnosticUserActionError): void {
    void poller.refresh();
    if (error.activeRunId) {
        focusRunId.value = error.activeRunId;
    }
}

function showRun(runId: string): void {
    if (!runId) {
        return;
    }
    focusRunId.value = runId;
    activeView.value = 'runs';
    selectedRunId.value = '';
    syncViewUrl('runs');
    if (recentRuns.value.some((run) => run.id === runId)) {
        expandedRecentId.value = runId;
    }
    void poller.refresh().then(() => {
        if (recentRuns.value.some((run) => run.id === runId)) {
            expandedRecentId.value = runId;
        }
        void nextTick(() => focusRunElement(runId));
    });
}

function onDeviceSelectFromCard(deviceId: string | undefined): void {
    contextStore.update({ deviceId });
}

async function endRun(run: DiagnosticRun): Promise<void> {
    if (pendingActions[run.id]) {
        return;
    }
    pendingActions[run.id] = 'end';
    delete runErrors[run.id];
    try {
        await service.value.endRun(run.id);
        await poller.refresh();
    } catch (error) {
        const mapped = diagnosticActionError(error);
        runErrors[run.id] = mapped.key;
        if (mapped.status === 403 || mapped.key.endsWith('.INACTIVE')) {
            handleInactive();
        }
        await poller.refresh();
    } finally {
        delete pendingActions[run.id];
    }
}

async function cancelRun(run: DiagnosticRun): Promise<void> {
    if (pendingActions[run.id]) {
        return;
    }
    pendingActions[run.id] = 'cancel';
    delete runErrors[run.id];
    try {
        await service.value.cancelRun(run.id);
        await poller.refresh();
    } catch (error) {
        const mapped = diagnosticActionError(error);
        runErrors[run.id] = mapped.key;
        if (mapped.status === 403 || mapped.key.endsWith('.INACTIVE')) {
            handleInactive();
        }
        await poller.refresh();
    } finally {
        delete pendingActions[run.id];
    }
}

async function returnRun(run: DiagnosticRun): Promise<void> {
    try {
        await service.value.returnRun(run.id);
    } catch (error) {
        // returning is not blocked by audit failures
    }
    const originUrl = run.origin && typeof run.origin.url === 'string' && isSafeReturnTo(run.origin.url)
        ? run.origin.url
        : null;
    const target = originUrl ? returnToHashTarget(originUrl) : null;
    if (target) {
        navigateHash(target);
    } else {
        navigateBack();
    }
}

async function stopAll(): Promise<void> {
    if (stoppingAll.value) {
        return;
    }
    const targets = stoppableActive.value.slice();
    if (targets.length === 0) {
        return;
    }
    stoppingAll.value = true;
    targets.forEach((run) => {
        pendingActions[run.id] = 'end';
        delete runErrors[run.id];
    });
    try {
        const results = await Promise.allSettled(targets.map((run) => service.value.endRun(run.id)));
        results.forEach((result, index) => {
            if (result.status === 'rejected') {
                const mapped = diagnosticActionError(result.reason);
                runErrors[targets[index].id] = mapped.key;
                if (mapped.status === 403 || mapped.key.endsWith('.INACTIVE')) {
                    handleInactive();
                }
            }
        });
        await poller.refresh();
    } finally {
        targets.forEach((run) => delete pendingActions[run.id]);
        stoppingAll.value = false;
    }
}

function toggleRecent(runId: string): void {
    expandedRecentId.value = expandedRecentId.value === runId ? null : runId;
}

function recentToolName(run: DiagnosticRun): string {
    return toolDisplayName(run);
}

function recentStateLabel(run: DiagnosticRun): string {
    return i18n.t(diagnosticRunStateKeyForTool(run.tool, run.state));
}

function recentDeviceLabel(run: DiagnosticRun): string {
    return doctorDeviceLabel(devices.value, run.deviceId, i18n);
}

function formatStart(run: DiagnosticRun): string {
    return formatDiagnosticDateTime(run.startedAt, locale.value);
}

function formatFinish(run: DiagnosticRun): string {
    return formatDiagnosticDateTime(run.finishedAt, locale.value);
}

function formatExpiry(run: DiagnosticRun): string {
    return formatDiagnosticDateTime(run.expiresAt, locale.value);
}

function onHashChange(): void {
    if (disposed || typeof window === 'undefined') {
        return;
    }
    const hash = window.location.hash || '';
    if (!hash.includes('doctor')) {
        return;
    }
    const query = currentRouteQuery();
    applyRouteQuery(query, false);
}

function updateNow(): void {
    nowMs.value = Date.now();
}

function ensureNowTimer(): void {
    if (activeRuns.value.length > 0) {
        if (nowTimer === undefined) {
            nowTimer = setInterval(updateNow, 1000);
        }
    } else if (nowTimer !== undefined) {
        clearInterval(nowTimer);
        nowTimer = undefined;
    }
}

watch(() => activeRuns.value.length, () => {
    ensureNowTimer();
});

onMounted(() => {
    const query = currentRouteQuery();
    applyRouteQuery(query, true);
    if (query.view !== undefined || query.tool !== undefined) {
        syncViewUrl(activeView.value);
    }
    window.addEventListener('hashchange', onHashChange);
    void loadDevices();
    void loadTools();
    void loadDiagnosis();
    void poller.start();
    updateNow();
    ensureNowTimer();
});

onBeforeUnmount(() => {
    disposed = true;
    window.removeEventListener('hashchange', onHashChange);
    poller.stop();
    if (nowTimer !== undefined) {
        clearInterval(nowTimer);
        nowTimer = undefined;
    }
});
</script>

<template>
    <div class="settings-child-view settings-doctor-view doctor-page">
        <header class="doctor-header config-frame">
            <div class="doctor-header-row">
                <div class="doctor-context" role="group" :aria-label="i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.CONTEXT_ARIA')">
                    <label class="doctor-context-field" for="doctor-device-select">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.DEVICE_LABEL') }}</span>
                        <select
                            id="doctor-device-select"
                            class="settings-select doctor-device-select"
                            :value="requestedContext.deviceId || 'all'"
                            data-doctor-device-select
                            @change="onDeviceChange"
                        >
                            <option value="all">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.DEVICE_ALL') }}</option>
                            <option v-for="device in deviceOptions" :key="device.id" :value="device.id">
                                {{ device.name }}{{ device.ips && device.ips.length > 0 ? ' (' + device.ips.join(', ') + ')' : '' }}
                            </option>
                        </select>
                    </label>
                    <label class="doctor-context-field" for="doctor-range-select">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.RANGE_LABEL') }}</span>
                        <select
                            id="doctor-range-select"
                            class="settings-select doctor-range-select"
                            :value="rangeSelectValue"
                            data-doctor-range-select
                            @change="onRangeChange"
                        >
                            <option v-for="preset in ANALYSIS_PRESETS" :key="preset" :value="preset">
                                {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.PRESET_' + preset.toUpperCase()) }}
                            </option>
                            <option v-if="isCustomRange" value="__custom">
                                {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.TOOLBAR.PRESET_CUSTOM') }}
                            </option>
                        </select>
                    </label>
                    <div class="doctor-context-summary" data-doctor-context-summary>
                        <span data-doctor-range-text>{{ doctorRangeLabel(requestedContext, i18n) }}</span>
                        <span class="doctor-context-chip" data-doctor-compare-text>{{ doctorCompareLabel(requestedContext, i18n) }}</span>
                        <span class="doctor-context-chip" data-doctor-unit-text>{{ doctorUnitLabel(requestedContext, i18n) }}</span>
                        <span class="doctor-context-chip doctor-context-device" data-doctor-device-text>
                            {{ doctorDeviceLabel(deviceOptions, requestedContext.deviceId, i18n) }}
                        </span>
                    </div>
                </div>
                <div class="doctor-header-actions">
                    <DoctorActiveIndicator :active-runs="activeRuns" />
                    <button
                        type="button"
                        class="eb-button eb-button-secondary doctor-back-button"
                        :data-doctor-back="backDataAttr"
                        data-doctor-back-button
                        @click="navigateBack"
                    >
                        {{ backLabel }}
                    </button>
                </div>
            </div>
        </header>

        <div v-if="completedNotice" class="settings-success-text doctor-completed-notice" role="status" data-doctor-completed-notice>
            <span>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.NOTIFICATION_COMPLETED_BANNER', { tool: completedNotice.toolName }) }}</span>
            <button
                type="button"
                class="settings-orange-link"
                data-doctor-completed-open
                @click="openCompletedNotice"
            >
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.NOTIFICATION_COMPLETED_LINK') }}
            </button>
        </div>

        <div
            v-if="runsError && activeView !== 'runs'"
            class="settings-warning-banner doctor-runs-error"
            role="alert"
            data-doctor-runs-error
        >
            <p class="settings-field-error">{{ i18n.t(runsError) }}</p>
            <button
                type="button"
                class="eb-button eb-button-secondary"
                data-doctor-runs-retry
                @click="poller.refresh()"
            >
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RETRY') }}
            </button>
        </div>

        <div class="sr-only" role="status" aria-live="polite" data-doctor-live-region>
            <template v-if="activeRuns.length > 0">
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.ACTIVE_RUNS_LIVE', { count: activeRuns.length }) }}
            </template>
        </div>

        <div class="settings-tabs doctor-tabs" role="tablist" :aria-label="i18n.t('ADMINCONSOLE.DIAGNOSTICS.TABS.ARIA_LABEL')">
            <button
                v-for="tab in TABS"
                :id="'doctor-tab-' + tab.view"
                :key="tab.view"
                type="button"
                role="tab"
                class="settings-tab doctor-tab"
                :class="{ 'is-active': isTabActive(tab.view) }"
                :aria-selected="isTabActive(tab.view) ? 'true' : 'false'"
                :aria-controls="'doctor-panel-' + tab.view"
                :tabindex="isTabActive(tab.view) ? 0 : -1"
                :data-doctor-tab="tab.view"
                @click="selectView(tab.view)"
                @keydown="onTabKeydown($event, tab.view)"
            >
                {{ i18n.t(tab.labelKey) }}
            </button>
        </div>

        <div
            v-if="activeView === 'diagnose'"
            id="doctor-panel-diagnose"
            role="tabpanel"
            aria-labelledby="doctor-tab-diagnose"
            tabindex="0"
            class="doctor-panel doctor-panel-diagnose"
        >
            <HelpIcon template="app/components/doctor/diagnosis/help-doctor.template.html" />
            <h3>{{ i18n.t('ADMINCONSOLE.DOCTOR.DIAGNOSIS.TITLE') }}</h3>
            <div class="settings-language-list">
                <button v-for="level in levels" :key="level" type="button" class="settings-language-option"
                        :class="{ 'lang-selected': level === selectedExperienceLevel }" @click="setExperienceLevel(level)">
                    <span>{{ i18n.t('ADMINCONSOLE.DOCTOR.DIAGNOSIS.LEVEL.' + level) }}</span>
                    <img v-if="level === selectedExperienceLevel" class="settings-check-icon" src="/img/icons/ic_check_black.svg" alt="" aria-hidden="true">
                </button>
            </div>
            <div class="settings-table-scroll">
                <table class="settings-table">
                    <thead>
                        <tr>
                            <th aria-hidden="true"><img src="/img/icons/ic_doctor.svg" alt="" class="settings-table-header-icon"></th>
                            <th>{{ i18n.t('ADMINCONSOLE.DOCTOR.DIAGNOSIS.TABLE.COLUMN.SEVERITY') }}</th>
                            <th>{{ i18n.t('ADMINCONSOLE.DOCTOR.DIAGNOSIS.TABLE.COLUMN.MESSAGE') }}</th>
                        </tr>
                    </thead>
                    <tbody>
                        <tr v-if="rows.length === 0">
                            <td colspan="3" class="settings-empty">{{ i18n.t('ADMINCONSOLE.DOCTOR.DIAGNOSIS.IN_PROGRESS') }}</td>
                        </tr>
                        <tr v-for="(entry, index) in rows" :key="index">
                            <td><img src="/img/icons/ic_doctor.svg" alt="" aria-hidden="true" class="settings-table-icon"></td>
                            <td :title="i18n.t('ADMINCONSOLE.DOCTOR.DIAGNOSIS.TABLE.SEVERITY.' + severityKey(entry))">
                                <img :src="severityIcon(entry)" alt="" aria-hidden="true" class="settings-table-icon" :class="severityClass(entry)">
                            </td>
                            <td>
                                {{ message(entry) }} {{ entry.dynamicInfo }}
                                <a v-if="showMoreInfo(entry)" class="settings-orange-link" :href="'https://eblocker.org/doctor/' + entry.tag"
                                   target="_blank" rel="noopener noreferrer">
                                    {{ i18n.t('ADMINCONSOLE.DOCTOR.DIAGNOSIS.TABLE.MESSAGE.MORE_INFO') }}
                                </a>
                            </td>
                        </tr>
                    </tbody>
                </table>
            </div>
        </div>

        <div
            v-else-if="activeView === 'tools'"
            id="doctor-panel-tools"
            role="tabpanel"
            aria-labelledby="doctor-tab-tools"
            tabindex="0"
            class="doctor-panel doctor-panel-tools"
        >
            <div class="doctor-section-header">
                <h3>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.TITLE') }}</h3>
                <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.SUBTITLE') }}</p>
            </div>

            <div v-if="gatingInactive" class="settings-warning-banner doctor-gating-banner" role="alert" data-doctor-gating-banner>
                <p>{{ i18n.t('ADMINCONSOLE.DEVELOPER.ERROR.INACTIVE') }}</p>
                <p>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.GATING_INACTIVE_HINT') }}</p>
            </div>

            <div v-if="toolsLoading && tools.length === 0" class="settings-info-text" role="status" data-tools-loading>
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.LOADING') }}
            </div>
            <div v-else-if="toolsError" class="settings-warning-banner doctor-tools-error" role="alert" data-tools-error>
                <p class="settings-field-error">{{ i18n.t(toolsError) }}</p>
                <button type="button" class="eb-button eb-button-secondary" data-tools-retry @click="loadTools">
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RETRY') }}
                </button>
            </div>
            <p v-else-if="tools.length === 0" class="settings-empty" data-tools-empty>
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.EMPTY') }}
            </p>
            <template v-else>
                <div v-if="unknownToolRequested" class="settings-warning-banner doctor-tool-unknown" role="alert" data-tool-unknown>
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.UNKNOWN_TOOL', { tool: selectedTool }) }}
                </div>
                <div class="doctor-tools-grid">
                    <template v-for="descriptor in tools" :key="descriptor.id">
                        <DoctorSslCard
                            v-if="descriptor.id === 'SSL_ERROR_RECORDING'"
                            :descriptor="descriptor"
                            :highlighted="selectedTool === descriptor.id"
                            @inactive="handleInactive"
                        />
                        <DoctorToolCard
                            v-else
                            :descriptor="descriptor"
                            :context="requestedContext"
                            :devices="deviceOptions"
                            :developer-active="developerActive"
                            :active-runs="activeRuns"
                            :return-to="returnTo"
                            :highlighted="selectedTool === descriptor.id"
                            @started="onToolStarted"
                            @ended="onToolEnded"
                            @inactive="handleInactive"
                            @conflict="onToolConflict"
                            @show-run="showRun"
                            @open-analysis="openDeviceAnalysis"
                            @update:deviceId="onDeviceSelectFromCard"
                        />
                    </template>
                </div>
            </template>
        </div>

        <div
            v-else-if="activeView === 'runs'"
            id="doctor-panel-runs"
            role="tabpanel"
            aria-labelledby="doctor-tab-runs"
            tabindex="0"
            class="doctor-panel doctor-panel-runs"
        >
            <div class="doctor-section-header">
                <h3>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.TITLE') }}</h3>
                <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.SUBTITLE') }}</p>
            </div>

            <div v-if="runsError" class="settings-warning-banner doctor-runs-error" role="alert" data-runs-error>
                <p class="settings-field-error">{{ i18n.t(runsError) }}</p>
                <button type="button" class="eb-button eb-button-secondary" data-runs-retry @click="poller.refresh()">
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RETRY') }}
                </button>
            </div>

            <section class="doctor-runs-section" aria-labelledby="doctor-runs-active-title">
                <div class="doctor-runs-section-header">
                    <h4 id="doctor-runs-active-title">
                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.ACTIVE_TITLE') }}
                        <span class="doctor-count-badge" data-runs-active-count>{{ activeRuns.length }}</span>
                    </h4>
                    <div class="settings-inline-actions">
                        <button
                            type="button"
                            class="eb-button eb-button-secondary"
                            :disabled="runsLoading"
                            data-runs-refresh
                            @click="poller.refresh()"
                        >
                            {{ runsLoading ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.REFRESHING') : i18n.t('ADMINCONSOLE.DIAGNOSTICS.REFRESH') }}
                        </button>
                        <button
                            v-if="stoppableActive.length >= 2"
                            type="button"
                            class="eb-button eb-button-danger-outline"
                            :disabled="stoppingAll"
                            data-runs-stop-all
                            @click="stopAll"
                        >
                            {{ stoppingAll
                                ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.STOPPING_ALL')
                                : i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.STOP_ALL') }}
                        </button>
                    </div>
                </div>
                <p v-if="!runsLoaded && runsLoading" class="settings-info-text" role="status" data-runs-loading>
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.LOADING') }}
                </p>
                <p v-else-if="activeRuns.length === 0" class="settings-empty" data-runs-empty-active>
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.EMPTY_ACTIVE') }}
                </p>
                <div v-else class="doctor-runs-list doctor-runs-active-list">
                    <DoctorRunCard
                        v-for="run in activeRuns"
                        :key="run.id"
                        :run="run"
                        :now-ms="nowMs"
                        :devices="deviceOptions"
                        :pending="pendingActions[run.id] || null"
                        :action-error="runErrors[run.id] || null"
                        :class="{ 'is-focused': focusRunId === run.id }"
                        @end="endRun"
                        @cancel="cancelRun"
                        @return="returnRun"
                        @open-analysis="openDeviceAnalysis"
                    />
                </div>
            </section>

            <section class="doctor-runs-section" aria-labelledby="doctor-runs-recent-title">
                <div class="doctor-runs-section-header">
                    <h4 id="doctor-runs-recent-title">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RECENT_TITLE') }}</h4>
                </div>
                <p v-if="recentRuns.length === 0" class="settings-empty" data-runs-empty-recent>
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.EMPTY_RECENT') }}
                </p>
                <template v-else>
                    <div class="settings-table-scroll">
                        <table class="settings-table doctor-recent-table">
                            <caption class="settings-statistics-sr-only">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RECENT_TITLE') }}</caption>
                            <thead>
                                <tr>
                                    <th scope="col">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.COL_TOOL') }}</th>
                                    <th scope="col">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.COL_STATE') }}</th>
                                    <th scope="col" class="hide-sm">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.COL_DEVICE') }}</th>
                                    <th scope="col" class="hide-sm">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.COL_ENDED') }}</th>
                                    <th scope="col" class="hide-sm">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.COL_EXPIRES') }}</th>
                                    <th scope="col">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.COL_ACTIONS') }}</th>
                                </tr>
                            </thead>
                            <tbody>
                                <tr
                                    v-for="run in recentRuns"
                                    :key="run.id"
                                    :data-recent-run="run.id"
                                    :class="{ 'is-focused': focusRunId === run.id, 'is-expanded': expandedRecentId === run.id }"
                                >
                                    <td>
                                        <div class="doctor-recent-tool">{{ recentToolName(run) }}</div>
                                        <div v-if="run.resultType" class="settings-statistics-cell-meta">{{ run.resultType }}</div>
                                    </td>
                                    <td>
                                        <span class="doctor-badge" :class="'doctor-run-state-' + String(run.state).toLowerCase()" data-recent-state>
                                            {{ recentStateLabel(run) }}
                                        </span>
                                    </td>
                                    <td class="hide-sm" data-recent-device>{{ recentDeviceLabel(run) }}</td>
                                    <td class="hide-sm" data-recent-finished>{{ formatFinish(run) || '—' }}</td>
                                    <td class="hide-sm" data-recent-expires>{{ formatExpiry(run) || '—' }}</td>
                                    <td>
                                        <button
                                            type="button"
                                            class="settings-orange-link doctor-recent-toggle"
                                            :aria-expanded="expandedRecentId === run.id ? 'true' : 'false'"
                                            :aria-controls="'doctor-recent-detail-' + run.id"
                                            :data-recent-toggle="run.id"
                                            @click="toggleRecent(run.id)"
                                        >
                                            {{ expandedRecentId === run.id
                                                ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.HIDE_RESULT')
                                                : i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.OPEN_RESULT') }}
                                        </button>
                                    </td>
                                </tr>
                            </tbody>
                        </table>
                    </div>
                    <div
                        v-if="expandedRecentId"
                        :id="'doctor-recent-detail-' + expandedRecentId"
                        class="doctor-recent-detail"
                    >
                        <template v-for="run in recentRuns" :key="'detail-' + run.id">
                            <DoctorRunCard
                                v-if="expandedRecentId === run.id"
                                :run="run"
                                :now-ms="nowMs"
                                :devices="deviceOptions"
                                :pending="pendingActions[run.id] || null"
                                :action-error="runErrors[run.id] || null"
                                @return="returnRun"
                                @end="endRun"
                                @cancel="cancelRun"
                                @open-analysis="openDeviceAnalysis"
                            />
                        </template>
                    </div>
                </template>
            </section>
        </div>

        <div
            v-else-if="activeView === 'device-analysis'"
            id="doctor-panel-device-analysis"
            role="tabpanel"
            aria-labelledby="doctor-tab-runs"
            tabindex="0"
            class="doctor-panel doctor-panel-device-analysis"
        >
            <DeviceAnalysisWorkspace
                v-if="selectedRunId"
                :key="selectedRunId"
                :run-id="selectedRunId"
                :devices="deviceOptions"
                :device-id="requestedContext.deviceId"
                :return-to="returnTo"
                :descriptor="tools.find((entry) => entry.id === 'DEVICE_ANALYSIS') || null"
                @inactive="handleInactive"
                @deleted="onAnalysisDeleted"
                @back="onAnalysisBack"
                @changed="onAnalysisChanged"
            />
            <div v-else class="settings-warning-banner" role="alert">
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.MISSING_RUN') }}
            </div>
        </div>

        <div
            v-else
            id="doctor-panel-tor"
            role="tabpanel"
            aria-labelledby="doctor-tab-tor"
            tabindex="0"
            class="doctor-panel doctor-panel-tor"
        >
            <DoctorTorView
                :context="requestedContext"
                :devices="deviceOptions"
                :developer-active="developerActive"
                :descriptor="torProbeDescriptor"
                :active-runs="activeRuns"
                :recent-runs="recentRuns"
                :now-ms="nowMs"
                :return-to="returnTo"
                @update:device-id="onDeviceSelectFromCard"
                @started="onToolStarted"
                @ended="onToolEnded"
                @inactive="handleInactive"
                @conflict="onToolConflict"
                @show-run="showRun"
            />
        </div>
    </div>
</template>
