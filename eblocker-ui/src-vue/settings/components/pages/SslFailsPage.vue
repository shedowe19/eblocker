<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue';
import { settingsContextKey } from '../../context';
import {
    formatLocaleDate,
    formatRelativeTimestamp
} from '../../services/utils';
import {
    formatRemainingTime,
    normalizeActiveTest,
    normalizeExistingRules,
    normalizeSslExceptionsOverview,
    previewWarningText,
    reasonHintKey,
    ruleTypeKey,
    sslErrorCode,
    sslExceptionErrorText,
    toMillis,
    type SslExceptionAuditEntry,
    type SslExceptionsOverview,
    type SslExistingRule,
    type SslSuggestionDevice,
    type SslTempExceptionResult
} from '../../services/sslExceptions';
import { useTableSort } from '../../utils/tableSort';
import { createDefaultAnalysisContext } from '../../services/analysisContext';
import { doctorLinkWithCurrentLocation, openInDoctorLabel } from '../doctor/doctorContext';
import type { TrustedAppModule } from '../../types';
import HelpIcon from '../HelpIcon.vue';
import SafeRichText from '../SafeRichText.vue';
import SslDistinctionCallout from '../SslDistinctionCallout.vue';
import ActionMenu, { type ActionMenuItem } from '../ActionMenu.vue';
import UndoToast, { type UndoToastData } from '../UndoToast.vue';

type AppSortKey = 'name' | 'devices' | 'domainsIps' | 'lastSeen' | 'enabled';
type DomainSortKey = 'domainIp' | 'devices' | 'lastSeen' | 'action';

type PendingUndo =
    | { kind: 'audit'; auditId: string }
    | { kind: 'appToggle'; moduleId: string; moduleName: string; enable: boolean }
    | null;

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const PAGE_SIZES = [15, 30, 50, 100];
const appPageSize = ref(15);
const appPage = ref(1);
const domainPageSize = ref(15);
const domainPage = ref(1);
const appSort = useTableSort<AppSortKey>();
const domainSort = useTableSort<DomainSortKey>();
const ssl = reactive<Record<string, any>>({ recordingEnabled: true });
const doctorLink = computed(() => doctorLinkWithCurrentLocation('SSL_ERROR_RECORDING', createDefaultAnalysisContext()));
const appModules = ref<TrustedAppModule[]>([]);
const suggestions = ref<{ domainsIps: Array<Record<string, any>>; modules: Array<Record<string, any>> }>({ domainsIps: [], modules: [] });
const overview = ref<SslExceptionsOverview>(normalizeSslExceptionsOverview({}));
const devices = ref<Array<Record<string, any>>>([]);
const appSearch = ref('');
const domainSearch = ref('');
const appEditMode = ref(false);
const savingApps = ref(false);
const domainEditMode = ref(false);
const domainActionSelect = ref('');
const loading = ref(false);
const suggestionsError = ref('');
const overviewError = ref('');
const actionError = ref('');
const actionErrorRetry = ref<(() => Promise<void> | void) | null>(null);
const pageNotice = ref('');
const countdownAnnouncement = ref('');
const expandedDomains = ref<Record<string, boolean>>({});
const rawErrorDomains = ref<Record<string, boolean>>({});
const appChecked = ref<Record<string, boolean>>({});
const domainChecked = ref<Record<string, boolean>>({});
const busy = ref<Record<string, boolean>>({});
const nowMs = ref(Date.now());
const undoToast = ref<UndoToastData | null>(null);
const pendingUndo = ref<PendingUndo>(null);
let recordingRequestId = 0;
let suggestionsSeq = 0;
let overviewSeq = 0;
let deviceSeq = 0;
let toastSeq = 0;
let tickTimer: ReturnType<typeof setInterval> | undefined;
const announcedMinute = new Set<string>();
const announcedExpiry = new Set<string>();
const handledExpiryRefresh = new Set<string>();
const knownTests = new Set<string>();

function formatTime(ms: number | undefined | null): string {
    if (!ms) {
        return '—';
    }
    return formatLocaleDate(ms, 'ADMINCONSOLE.SSL_FAILS.DATE_TIME_FORMAT', i18n);
}

function formatRelative(ms: number | undefined | null): string {
    if (!ms) {
        return '';
    }
    return formatRelativeTimestamp(Math.floor(ms / 1000), i18n.locale.value as any);
}

const devicesById = computed<Record<string, Record<string, any>>>(() => {
    const map: Record<string, Record<string, any>> = {};
    devices.value.forEach((device) => {
        if (device && device.id !== undefined && device.id !== null) {
            map[String(device.id)] = device;
        }
    });
    return map;
});

const deviceNameMap = computed<Record<string, string>>(() => {
    const map: Record<string, string> = {};
    Object.keys(devicesById.value).forEach((id) => {
        const device = devicesById.value[id];
        map[id] = String(device.name || device.displayName || id);
    });
    return map;
});

function deviceName(id: string): string {
    return deviceNameMap.value[id] || id;
}

function sync(): void {
    Object.assign(ssl, ctx.ssl.getSslSettings());
}

function setBusy(key: string, value: boolean): void {
    if (value) {
        busy.value = { ...busy.value, [key]: true };
    } else {
        const copy = { ...busy.value };
        delete copy[key];
        busy.value = copy;
    }
}

function isBusy(key: string): boolean {
    return busy.value[key] === true;
}

function setActionError(message: string, retry?: () => Promise<void> | void): void {
    actionError.value = message;
    actionErrorRetry.value = retry || null;
}

function clearActionError(): void {
    actionError.value = '';
    actionErrorRetry.value = null;
}

async function retryLastActionError(): Promise<void> {
    const retry = actionErrorRetry.value;
    clearActionError();
    if (retry) {
        await retry();
    }
}

function announce(text: string): void {
    countdownAnnouncement.value = '';
    void nextTick(() => {
        countdownAnnouncement.value = text;
    });
}

function normalizeRowDevices(entry: Record<string, any>): SslSuggestionDevice[] {
    if (Array.isArray(entry.deviceList)) {
        return entry.deviceList.map((device: Record<string, any>) => ({
            ...device,
            id: String(device.id),
            name: String(device.name || device.displayName || device.id),
            sslEnabled: typeof device.sslEnabled === 'boolean' ? device.sslEnabled : undefined,
            sslRecordErrorsEnabled: typeof device.sslRecordErrorsEnabled === 'boolean' ? device.sslRecordErrorsEnabled : undefined
        }));
    }
    const rawLines = String(entry.devices || '').split('\n').map((line) => line.trim()).filter((line) => line.length > 0);
    const ids = Array.isArray(entry.deviceIds) ? entry.deviceIds : [];
    return rawLines.map((name, index) => ({
        id: ids[index] !== undefined ? String(ids[index]) : name,
        name,
        sslEnabled: undefined,
        sslRecordErrorsEnabled: undefined
    }));
}

function normalizeRowErrors(entry: Record<string, any>): string[] {
    if (Array.isArray(entry.errors)) {
        return entry.errors.map((value: unknown) => String(value));
    }
    return [];
}

function reasonText(errors: string[]): string {
    if (!errors || errors.length === 0) {
        return i18n.t('ADMINCONSOLE.SSL_FAILS.REASON.UNKNOWN');
    }
    const mapped: string[] = [];
    errors.forEach((category) => {
        const key = reasonHintKey(category === 'CERT_ERROR' || category === 'TLS_RESET' || category === 'OTHER'
            ? category : 'OTHER');
        const text = i18n.t(key);
        if (mapped.indexOf(text) === -1) {
            mapped.push(text);
        }
    });
    return mapped.join(' · ');
}

function sslFlagText(value: boolean | undefined): string {
    if (value === true) {
        return i18n.t('ADMINCONSOLE.SSL_FAILS.FLAG.ON');
    }
    if (value === false) {
        return i18n.t('ADMINCONSOLE.SSL_FAILS.FLAG.OFF');
    }
    return i18n.t('ADMINCONSOLE.SSL_FAILS.FLAG.UNKNOWN');
}

function deviceSummary(row: Record<string, any>): string {
    const list: SslSuggestionDevice[] = row.deviceList || [];
    if (list.length === 0) {
        return String(row.devices || '');
    }
    return list.map((device) => device.name || device.id).join(', ');
}

function deviceWarningSummary(row: Record<string, any>): string[] {
    const list: SslSuggestionDevice[] = row.deviceList || [];
    const warnings: string[] = [];
    const sslOff = list.filter((device) => device.sslEnabled === false).length;
    const recordingOff = list.filter((device) => device.sslRecordErrorsEnabled === false).length;
    if (sslOff > 0) {
        warnings.push(i18n.t('ADMINCONSOLE.SSL_FAILS.DEVICE.SSL_OFF_COUNT', { count: sslOff }));
    }
    if (recordingOff > 0) {
        warnings.push(i18n.t('ADMINCONSOLE.SSL_FAILS.DEVICE.RECORDING_OFF_COUNT', { count: recordingOff }));
    }
    return warnings;
}

function ruleChipLabel(rule: SslExistingRule): string {
    const typeLabel = i18n.t(ruleTypeKey(String(rule.type)));
    const name = rule.name ? String(rule.name) : '';
    if (!name || name === typeLabel) {
        return typeLabel;
    }
    return i18n.t('ADMINCONSOLE.SSL_FAILS.RULE.CHIP', { type: typeLabel, name });
}

function buildDomainRow(entry: Record<string, any>, index: number): Record<string, any> {
    const host = String(entry.domain || entry.domainIp || '');
    const errors = normalizeRowErrors(entry);
    const deviceList = normalizeRowDevices(entry);
    const rules = normalizeExistingRules(entry.existingRules);
    const lastMs = toMillis(entry.lastOccurrence);
    const firstMs = toMillis(entry.firstOccurrence) ?? lastMs;
    const activeBase = normalizeActiveTest(entry.activeTest);
    const overviewTemp = activeBase ? overview.value.tempExceptions.find((temp) => temp.id === activeBase.id) : undefined;
    const activeTest = activeBase ? {
        id: activeBase.id,
        expiresAt: activeBase.expiresAt ?? overviewTemp?.expiresAt,
        createdAt: activeBase.createdAt ?? overviewTemp?.createdAt,
        scope: activeBase.scope ?? overviewTemp?.scope,
        deviceIds: activeBase.deviceIds && activeBase.deviceIds.length > 0 ? activeBase.deviceIds : (overviewTemp?.deviceIds || [])
    } : null;
    const occurrences = Array.isArray(entry.occurrences) ? entry.occurrences : [];
    const countCandidate = entry.occurrenceCount !== undefined ? entry.occurrenceCount : entry.totalCount;
    const occurrenceCount = typeof countCandidate === 'number' && isFinite(countCandidate)
        ? countCandidate
        : (occurrences.length > 0 ? occurrences.length : (lastMs ? 1 : 0));
    const windowDays = typeof entry.windowDays === 'number' ? entry.windowDays : 7;
    const rawErrors = Array.isArray(entry.rawErrors) ? entry.rawErrors.map((value: unknown) => String(value)) : [];
    const reason = reasonText(errors);
    return {
        ...entry,
        _index: index,
        domainIp: String(entry.domainIp || host),
        domain: host,
        kind: entry.kind === 'IP' ? 'IP' : 'HOST',
        devices: entry.devices !== undefined ? entry.devices : deviceList.map((device) => device.name).join('\n'),
        deviceList,
        deviceSummaryText: deviceSummary({ deviceList, devices: entry.devices }),
        deviceWarnings: deviceWarningSummary({ deviceList }),
        errors,
        rawErrors,
        reason,
        occurrenceCount,
        windowDays,
        firstOccurrence: firstMs,
        firstOccurrenceText: formatTime(firstMs),
        lastOccurrence: lastMs,
        lastOccurrenceRelative: formatRelative(lastMs),
        translatedDateTime: formatTime(lastMs),
        existingRules: rules,
        activeTest,
        dismissed: entry.dismissed === true
    };
}

function buildAppRow(entry: Record<string, any>, index: number): Record<string, any> {
    const errors = normalizeRowErrors(entry);
    const deviceList = normalizeRowDevices(entry);
    const rules = normalizeExistingRules(entry.existingRules);
    const lastMs = toMillis(entry.lastOccurrence);
    const firstMs = toMillis(entry.firstOccurrence) ?? lastMs;
    const occurrences = Array.isArray(entry.occurrences) ? entry.occurrences : [];
    const countCandidate = entry.occurrenceCount !== undefined ? entry.occurrenceCount : entry.totalCount;
    const occurrenceCount = typeof countCandidate === 'number' && isFinite(countCandidate)
        ? countCandidate
        : (occurrences.length > 0 ? occurrences.length : (lastMs ? 1 : 0));
    const windowDays = typeof entry.windowDays === 'number' ? entry.windowDays : 7;
    const rawErrors = Array.isArray(entry.rawErrors) ? entry.rawErrors.map((value: unknown) => String(value)) : [];
    return {
        ...entry,
        _index: index,
        id: String(entry.id),
        name: String(entry.name || entry.id),
        enabled: entry.enabled === true,
        devices: entry.devices !== undefined ? entry.devices : deviceList.map((device) => device.name).join('\n'),
        domainsIps: String(entry.domainsIps || ''),
        deviceList,
        deviceSummaryText: deviceSummary({ deviceList, devices: entry.devices }),
        deviceWarnings: deviceWarningSummary({ deviceList }),
        errors,
        rawErrors,
        reason: reasonText(errors),
        occurrenceCount,
        windowDays,
        firstOccurrence: firstMs,
        firstOccurrenceText: formatTime(firstMs),
        lastOccurrence: lastMs,
        lastOccurrenceRelative: formatRelative(lastMs),
        translatedDateTime: formatTime(lastMs),
        existingRules: rules,
        dismissed: entry.dismissed === true
    };
}

const allAppRows = computed(() => (suggestions.value.modules || []).map((entry, index) => buildAppRow(entry, index)));
const allDomainRows = computed(() => (suggestions.value.domainsIps || []).map((entry, index) => buildDomainRow(entry, index)));
const visibleAppRows = computed(() => allAppRows.value.filter((row) => !row.dismissed));
const visibleDomainRows = computed(() => allDomainRows.value.filter((row) => !row.dismissed));
const hasVisibleSuggestions = computed(() => visibleAppRows.value.length > 0 || visibleDomainRows.value.length > 0);
const hasAnySuggestions = computed(() => allAppRows.value.length > 0 || allDomainRows.value.length > 0);

const hiddenItems = computed<Array<{ key: string; label: string; kindLabel: string }>>(() => {
    const items: Array<{ key: string; label: string; kindLabel: string }> = [];
    const seen = new Set<string>();
    const suggestionKeys = new Set<string>();
    allDomainRows.value.forEach((row) => {
        const key = String(row.domain || row.domainIp);
        suggestionKeys.add(key);
        if (row.dismissed) {
            const itemKey = key;
            if (!seen.has(itemKey)) {
                seen.add(itemKey);
                items.push({
                    key: itemKey,
                    label: row.domainIp,
                    kindLabel: i18n.t('ADMINCONSOLE.SSL_FAILS.HIDDEN.KIND_DOMAIN')
                });
            }
        }
    });
    allAppRows.value.forEach((row) => {
        const key = 'module:' + row.id;
        suggestionKeys.add(key);
        if (row.dismissed) {
            if (!seen.has(key)) {
                seen.add(key);
                items.push({
                    key,
                    label: row.name,
                    kindLabel: i18n.t('ADMINCONSOLE.SSL_FAILS.HIDDEN.KIND_APP')
                });
            }
        }
    });
    overview.value.dismissals.forEach((dismissal) => {
        if (!dismissal.key || seen.has(dismissal.key)) {
            return;
        }
        if (suggestionKeys.has(dismissal.key)) {
            return;
        }
        seen.add(dismissal.key);
        if (dismissal.key.startsWith('module:')) {
            const id = dismissal.key.substring('module:'.length);
            const module = appModules.value.find((entry) => String(entry.id) === id)
                || suggestions.value.modules.find((entry) => String(entry.id) === id);
            items.push({
                key: dismissal.key,
                label: module && module.name ? String(module.name) : dismissal.key,
                kindLabel: i18n.t('ADMINCONSOLE.SSL_FAILS.HIDDEN.KIND_APP')
            });
        } else {
            items.push({
                key: dismissal.key,
                label: dismissal.key,
                kindLabel: i18n.t('ADMINCONSOLE.SSL_FAILS.HIDDEN.KIND_DOMAIN')
            });
        }
    });
    return items;
});

function updateDynamicFlags(): void {
    if (ctx.router && typeof ctx.router.setDynamicFlags === 'function') {
        ctx.router.setDynamicFlags({ sslSuggestions: hasVisibleSuggestions.value });
    }
}

watch(hasVisibleSuggestions, () => {
    updateDynamicFlags();
});

const filteredApps = computed(() => {
    const appTerm = appSearch.value.trim().toLowerCase();
    if (!appTerm) {
        return visibleAppRows.value;
    }
    return visibleAppRows.value.filter((entry) => [
        entry.name,
        entry.devices,
        entry.deviceSummaryText,
        entry.domainsIps,
        entry.reason,
        entry.errors.join(' '),
        entry.existingRules.map((rule: SslExistingRule) => rule.name || rule.type).join(' ')
    ].some((prop) => String(prop || '').toLowerCase().includes(appTerm)));
});
const filteredDomains = computed(() => {
    const domainTerm = domainSearch.value.trim().toLowerCase();
    if (!domainTerm) {
        return visibleDomainRows.value;
    }
    return visibleDomainRows.value.filter((entry) => [
        entry.domainIp,
        entry.hostDisplay,
        entry.devices,
        entry.deviceSummaryText,
        entry.reason,
        entry.errors.join(' '),
        entry.existingRules.map((rule: SslExistingRule) => rule.name || rule.type).join(' ')
    ].some((prop) => String(prop || '').toLowerCase().includes(domainTerm)));
});

const sortedApps = computed(() => appSort.sortRows(filteredApps.value, (entry, key) => {
    if (key === 'lastSeen') {
        return entry.lastOccurrence;
    }
    return entry[key];
}));
const sortedDomains = computed(() => domainSort.sortRows(filteredDomains.value, (entry, key) => {
    if (key === 'lastSeen') {
        return entry.lastOccurrence;
    }
    if (key === 'action') {
        return entry.existingRules.length > 0 ? String(entry.existingRules[0].name || entry.existingRules[0].type) : '';
    }
    return entry[key];
}));

const appPageCount = computed(() => Math.max(1, Math.ceil(sortedApps.value.length / appPageSize.value)));
const appCurrentPage = computed(() => Math.min(Math.max(1, appPage.value), appPageCount.value));
const appOffset = computed(() => (appCurrentPage.value - 1) * appPageSize.value);
const visibleApps = computed(() => sortedApps.value.slice(appOffset.value, appOffset.value + appPageSize.value));

const domainPageCount = computed(() => Math.max(1, Math.ceil(sortedDomains.value.length / domainPageSize.value)));
const domainCurrentPage = computed(() => Math.min(Math.max(1, domainPage.value), domainPageCount.value));
const domainOffset = computed(() => (domainCurrentPage.value - 1) * domainPageSize.value);
const visibleDomains = computed(() => sortedDomains.value.slice(domainOffset.value, domainOffset.value + domainPageSize.value));

const selectedVisibleApps = computed(() => visibleApps.value.filter((item) => appChecked.value[String(item.id)] === true && !item.enabled));
const selectedVisibleDomains = computed(() => visibleDomains.value.filter((item) => domainChecked.value[String(item.domainIp)] === true));

const domainColumnCount = computed(() => (domainEditMode.value ? 8 : 7));
const appColumnCount = computed(() => (appEditMode.value ? 9 : 8));

watch([appSearch, appPageSize, appSort.sortState], () => {
    appPage.value = 1;
});
watch([domainSearch, domainPageSize, domainSort.sortState], () => {
    domainPage.value = 1;
});

function toggleAppEditMode(): void {
    appEditMode.value = !appEditMode.value;
    if (!appEditMode.value) {
        appChecked.value = {};
    }
}

function toggleDomainEditMode(): void {
    domainEditMode.value = !domainEditMode.value;
    if (!domainEditMode.value) {
        domainChecked.value = {};
    }
}

function onAppCheckChange(id: string, event: Event): void {
    const checked = (event.target as HTMLInputElement).checked;
    const copy = { ...appChecked.value };
    if (checked) {
        copy[id] = true;
    } else {
        delete copy[id];
    }
    appChecked.value = copy;
}

function onDomainCheckChange(key: string, event: Event): void {
    const checked = (event.target as HTMLInputElement).checked;
    const copy = { ...domainChecked.value };
    if (checked) {
        copy[key] = true;
    } else {
        delete copy[key];
    }
    domainChecked.value = copy;
}

async function loadApps(): Promise<void> {
    if (!ctx.trustedApps || typeof ctx.trustedApps.getAll !== 'function') {
        appModules.value = [];
        return;
    }
    try {
        const response = await ctx.trustedApps.getAll();
        appModules.value = response && Array.isArray(response.data) ? response.data : [];
    } catch (error) {
        appModules.value = [];
    }
}

async function loadDevices(): Promise<void> {
    const seq = ++deviceSeq;
    try {
        if (!ctx.device || typeof ctx.device.getAll !== 'function') {
            return;
        }
        const response = await ctx.device.getAll();
        if (seq !== deviceSeq) {
            return;
        }
        devices.value = response && Array.isArray(response.data) ? response.data as Array<Record<string, any>> : [];
    } catch (error) {
        if (seq === deviceSeq) {
            devices.value = [];
        }
    }
}

async function loadSuggestionsData(resetPages: boolean): Promise<void> {
    const seq = ++suggestionsSeq;
    suggestionsError.value = '';
    try {
        if (!ctx.sslSuggestions || typeof ctx.sslSuggestions.loadSuggestions !== 'function') {
            suggestions.value = { domainsIps: [], modules: [] };
            return;
        }
        const result = await ctx.sslSuggestions.loadSuggestions();
        if (seq !== suggestionsSeq) {
            return;
        }
        suggestions.value = {
            domainsIps: result && Array.isArray(result.domainsIps) ? result.domainsIps : [],
            modules: result && Array.isArray(result.modules) ? result.modules : []
        };
        suggestions.value.domainsIps.forEach((entry) => {
            const active = normalizeActiveTest(entry.activeTest);
            if (active && active.id) {
                knownTests.add(active.id);
            }
        });
        if (resetPages) {
            appPage.value = 1;
            domainPage.value = 1;
        }
        updateDynamicFlags();
    } catch (error) {
        if (seq !== suggestionsSeq) {
            return;
        }
        suggestionsError.value = sslExceptionErrorText(i18n, error, 'ADMINCONSOLE.SSL_FAILS.ERROR.LOAD_FAILED');
    }
}

async function loadOverview(): Promise<boolean> {
    const seq = ++overviewSeq;
    overviewError.value = '';
    try {
        if (!ctx.sslExceptions || typeof ctx.sslExceptions.getOverview !== 'function') {
            overview.value = normalizeSslExceptionsOverview({});
            return false;
        }
        const result = await ctx.sslExceptions.getOverview();
        if (seq !== overviewSeq) {
            return false;
        }
        overview.value = result;
        return true;
    } catch (error) {
        if (seq !== overviewSeq) {
            return false;
        }
        overviewError.value = sslExceptionErrorText(i18n, error, 'ADMINCONSOLE.SSL_FAILS.ERROR.LOAD_EXCEPTIONS_FAILED');
        return false;
    }
}

async function reconcileAll(): Promise<{ overviewOk: boolean }> {
    const [, overviewOk] = await Promise.all([loadSuggestionsData(false), loadOverview()]);
    return { overviewOk };
}

async function loadAll(): Promise<void> {
    loading.value = true;
    try {
        if (ctx.ssl && typeof ctx.ssl.getSslErrorRecordingEnabled === 'function') {
            await ctx.ssl.getSslErrorRecordingEnabled().catch(() => undefined);
        }
        sync();
        await Promise.all([
            loadApps(),
            loadSuggestionsData(true),
            loadDevices(),
            loadOverview()
        ]);
    } finally {
        loading.value = false;
    }
}

async function toggleSslErrorRecording(): Promise<void> {
    const requestId = ++recordingRequestId;
    const requestedEnabled = ssl.recordingEnabled === true;
    try {
        await ctx.ssl.setSslErrorRecordingEnabled(requestedEnabled);
        if (requestId !== recordingRequestId) {
            return;
        }
        sync();
        suggestionsSeq++;
        suggestionsError.value = '';
        if (ctx.sslSuggestions && typeof ctx.sslSuggestions.resetSuggestions === 'function') {
            ctx.sslSuggestions.resetSuggestions();
        }
        suggestions.value = { domainsIps: [], modules: [] };
        appChecked.value = {};
        domainChecked.value = {};
        expandedDomains.value = {};
        undoToast.value = null;
        pendingUndo.value = null;
        updateDynamicFlags();
        await loadOverview();
        if (!requestedEnabled) {
            pageNotice.value = i18n.t('ADMINCONSOLE.SSL_FAILS.NOTICE.RECORDING_DISABLED_REVOKES_TESTS');
        }
    } catch (error) {
        if (requestId !== recordingRequestId) {
            return;
        }
        sync();
        ctx.notifications.error('ADMINCONSOLE.SSL_FAILS.NOTIFICATION.ERROR_SAVE_RECORDING', error);
    }
}

function applyModuleEnabled(moduleId: string, enabled: boolean): void {
    suggestions.value.modules.forEach((entry) => {
        if (String(entry.id) === String(moduleId)) {
            entry.enabled = enabled;
        }
    });
    appModules.value.forEach((entry) => {
        if (String(entry.id) === String(moduleId)) {
            entry.enabled = enabled as boolean;
            (entry as Record<string, unknown>).enabled = enabled;
        }
    });
}

function showUndoToastForAudit(auditId: string | undefined): void {
    if (!auditId) {
        pendingUndo.value = null;
        undoToast.value = null;
        return;
    }
    pendingUndo.value = { kind: 'audit', auditId };
    undoToast.value = {
        id: ++toastSeq,
        message: i18n.t('ADMINCONSOLE.SSL_FAILS.TOAST.SAVED'),
        actionLabel: i18n.t('ADMINCONSOLE.SSL_FAILS.TOAST.UNDO')
    };
}

function showUndoToastForApp(moduleId: string, moduleName: string): void {
    pendingUndo.value = { kind: 'appToggle', moduleId, moduleName, enable: true };
    undoToast.value = {
        id: ++toastSeq,
        message: i18n.t('ADMINCONSOLE.SSL_FAILS.TOAST.SAVED'),
        actionLabel: i18n.t('ADMINCONSOLE.SSL_FAILS.TOAST.UNDO')
    };
}

function dismissUndoToast(): void {
    undoToast.value = null;
    if (pendingUndo.value && pendingUndo.value.kind === 'appToggle') {
        pendingUndo.value = null;
    }
}

function snapshotAuditIds(): Set<string> {
    return new Set(overview.value.audit.map((entry) => entry.id));
}

function findNewMatchingAudit(
    action: string,
    predicate: (entry: SslExceptionAuditEntry) => boolean,
    knownAuditIds: Set<string>
): SslExceptionAuditEntry | undefined {
    return overview.value.audit.find((entry) => entry.action === action
        && !entry.undone
        && !knownAuditIds.has(entry.id)
        && predicate(entry));
}

async function undoException(auditId: string): Promise<void> {
    if (!auditId || isBusy('undo')) {
        return;
    }
    setBusy('undo', true);
    clearActionError();
    undoToast.value = null;
    pendingUndo.value = null;
    try {
        await ctx.sslExceptions.undo(auditId);
        await reconcileAll();
        pageNotice.value = i18n.t('ADMINCONSOLE.SSL_FAILS.NOTICE.UNDONE');
    } catch (error) {
        const code = sslErrorCode(error);
        const message = sslExceptionErrorText(i18n, error, 'ADMINCONSOLE.SSL_FAILS.ERROR.UNDO_FAILED');
        setActionError(message, code === 'UNDO_CONFLICT' ? undefined : () => undoException(auditId));
        await reconcileAll();
    } finally {
        setBusy('undo', false);
    }
}

async function handleUndoToastAction(): Promise<void> {
    const pending = pendingUndo.value;
    if (!pending) {
        return;
    }
    if (pending.kind === 'audit') {
        await undoException(pending.auditId);
        return;
    }
    if (isBusy('undo')) {
        return;
    }
    setBusy('undo', true);
    clearActionError();
    undoToast.value = null;
    pendingUndo.value = null;
    try {
        const currentEnabled = await readAuthoritativeAppEnabled(pending.moduleId);
        if (currentEnabled !== pending.enable) {
            if (ctx.trustedApps && typeof ctx.trustedApps.invalidateCache === 'function') {
                ctx.trustedApps.invalidateCache();
            }
            setActionError(i18n.t('ADMINCONSOLE.SSL_FAILS.ERROR.APP_UNDO_CONFLICT'));
            await loadApps();
            await reconcileAll();
            return;
        }
        if (ctx.trustedApps && typeof ctx.trustedApps.toggleAppModule === 'function') {
            await ctx.trustedApps.toggleAppModule({ id: pending.moduleId, name: pending.moduleName, enabled: !pending.enable } as unknown as TrustedAppModule);
        }
        applyModuleEnabled(pending.moduleId, !pending.enable);
        if (ctx.trustedApps && typeof ctx.trustedApps.invalidateCache === 'function') {
            ctx.trustedApps.invalidateCache();
        }
        await loadApps();
        await reconcileAll();
        pageNotice.value = i18n.t('ADMINCONSOLE.SSL_FAILS.NOTICE.UNDONE');
    } catch (error) {
        setActionError(sslExceptionErrorText(i18n, error, 'ADMINCONSOLE.TRUSTED_APPS.NOTIFICATION.ERROR_SAVE'));
    } finally {
        setBusy('undo', false);
    }
}

async function readAuthoritativeAppEnabled(moduleId: string): Promise<boolean | undefined> {
    if (ctx.trustedApps) {
        if (typeof ctx.trustedApps.get === 'function' && /^\d+$/.test(moduleId)) {
            try {
                const response = await ctx.trustedApps.get(Number(moduleId));
                const data = response && response.data ? response.data as Record<string, unknown> : undefined;
                if (data && typeof data.enabled === 'boolean') {
                    return data.enabled;
                }
            } catch (error) {
                // fall through to full list
            }
        }
        if (typeof ctx.trustedApps.getAll === 'function') {
            try {
                const response = await ctx.trustedApps.getAll(true);
                const found = (response.data || []).find((entry) => String(entry.id) === String(moduleId));
                if (found && typeof found.enabled === 'boolean') {
                    return found.enabled;
                }
            } catch (error) {
                // fall through to local state
            }
        }
    }
    const local = suggestions.value.modules.find((entry) => String(entry.id) === String(moduleId));
    if (local && typeof local.enabled === 'boolean') {
        return local.enabled === true;
    }
    return undefined;
}

async function markAsTrusted(): Promise<void> {
    if (savingApps.value) {
        return;
    }
    const selected = selectedVisibleApps.value.slice();
    if (selected.length === 0) {
        return;
    }
    clearActionError();
    pendingUndo.value = null;
    undoToast.value = null;
    pageNotice.value = '';
    savingApps.value = true;
    try {
        await Promise.all(selected.map(async (item) => {
            try {
                await ctx.trustedApps.toggleAppModule({ ...item, enabled: true } as TrustedAppModule);
                applyModuleEnabled(String(item.id), true);
                const copy = { ...appChecked.value };
                delete copy[String(item.id)];
                appChecked.value = copy;
            } catch (error) {
                ctx.notifications.error('ADMINCONSOLE.TRUSTED_APPS.NOTIFICATION.ERROR_SAVE', error);
            }
        }));
    } finally {
        savingApps.value = false;
    }
}

async function trustSingleApp(row: Record<string, any>): Promise<void> {
    const key = 'app:' + row.id;
    if (isBusy(key) || row.enabled) {
        return;
    }
    setBusy(key, true);
    clearActionError();
    pendingUndo.value = null;
    undoToast.value = null;
    pageNotice.value = '';
    try {
        await ctx.trustedApps.toggleAppModule({ ...row, enabled: true } as TrustedAppModule);
        applyModuleEnabled(String(row.id), true);
        const copy = { ...appChecked.value };
        delete copy[String(row.id)];
        appChecked.value = copy;
        pageNotice.value = i18n.t('ADMINCONSOLE.SSL_FAILS.NOTICE.APP_TRUSTED', { app: row.name });
        showUndoToastForApp(String(row.id), String(row.name));
    } catch (error) {
        ctx.notifications.error('ADMINCONSOLE.TRUSTED_APPS.NOTIFICATION.ERROR_SAVE', error);
        setActionError(sslExceptionErrorText(i18n, error, 'ADMINCONSOLE.TRUSTED_APPS.NOTIFICATION.ERROR_SAVE'), () => trustSingleApp(row));
    } finally {
        setBusy(key, false);
    }
}

async function handleTempCreated(host: string, result: SslTempExceptionResult): Promise<void> {
    clearActionError();
    await reconcileAll();
    const testId = result.exception.id;
    knownTests.add(testId);
    const createdAt = result.exception.createdAt;
    const expiresAt = result.exception.expiresAt;
    const minutes = createdAt && expiresAt ? Math.max(1, Math.round((expiresAt - createdAt) / 60000)) : 10;
    announce(i18n.t('ADMINCONSOLE.SSL_FAILS.COUNTDOWN.STARTED', { host, minutes }));
    pageNotice.value = i18n.t('ADMINCONSOLE.SSL_FAILS.NOTICE.TEST_STARTED', { host, minutes });
    showUndoToastForAudit(result.auditId);
}

async function openTestOnce(row: Record<string, any>): Promise<void> {
    if (row.kind === 'IP' || row.activeTest || isBusy('test:' + row.domainIp)) {
        return;
    }
    if (!ctx.dialogService || typeof ctx.dialogService.openSslTestOnce !== 'function') {
        return;
    }
    clearActionError();
    try {
        const result = await ctx.dialogService.openSslTestOnce({
            host: row.domainIp,
            kind: row.kind,
            devices: row.deviceList,
            deviceNames: deviceNameMap.value,
            initialDuration: 10
        });
        if (result && result.exception) {
            await handleTempCreated(row.domainIp, result as SslTempExceptionResult);
        }
    } catch (error) {
        // Cancel rejects; no action.
    }
}

async function handleExactCreated(host: string, result: { auditId?: string }): Promise<void> {
    clearActionError();
    await reconcileAll();
    pageNotice.value = i18n.t('ADMINCONSOLE.SSL_FAILS.NOTICE.EXACT_CREATED', { host });
    showUndoToastForAudit(result.auditId);
}

async function openExact(row: Record<string, any>): Promise<void> {
    if (!ctx.dialogService || typeof ctx.dialogService.openSslExact !== 'function') {
        return;
    }
    clearActionError();
    try {
        const result = await ctx.dialogService.openSslExact({
            host: row.domainIp,
            kind: row.kind,
            devices: row.deviceList
        });
        if (result && result.exception) {
            await handleExactCreated(row.domainIp, result);
        }
    } catch (error) {
        // Cancel rejects; no action.
    }
}

async function confirmLegacySubdomainWarning(rowsInput: Record<string, any> | Array<Record<string, any>>): Promise<boolean> {
    const rows = Array.isArray(rowsInput) ? rowsInput : [rowsInput];
    if (rows.length === 0) {
        return true;
    }
    const warnings: string[] = [];
    if (ctx.sslExceptions && typeof ctx.sslExceptions.preview === 'function') {
        await Promise.all(rows.map(async (row) => {
            try {
                const preview = await ctx.sslExceptions.preview({ action: 'EXACT', host: row.domainIp });
                preview.warnings.forEach((warning) => {
                    const text = previewWarningText(i18n, warning, deviceNameMap.value);
                    if (warnings.indexOf(text) === -1) {
                        warnings.push(text);
                    }
                });
            } catch (error) {
                // Preview warnings are best-effort; the legacy warning is always shown.
            }
        }));
    }
    if (!ctx.dialogService || typeof ctx.dialogService.confirm !== 'function') {
        return true;
    }
    const bulk = rows.length > 1;
    const options: Record<string, unknown> = {
        titleKey: 'ADMINCONSOLE.SSL_FAILS.LEGACY_WARN.TITLE',
        textKey: bulk ? 'ADMINCONSOLE.SSL_FAILS.LEGACY_WARN.BULK_TEXT' : 'ADMINCONSOLE.SSL_FAILS.LEGACY_WARN.TEXT',
        textParams: {
            host: rows[0].domainIp,
            domains: rows.map((row) => row.domainIp).join(', '),
            warnings: warnings.join(' ')
        },
        okKey: 'ADMINCONSOLE.SSL_FAILS.LEGACY_WARN.CONTINUE',
        cancelKey: 'ADMINCONSOLE.SSL_FAILS.LEGACY_WARN.CANCEL'
    };
    if (warnings.length > 0) {
        options.additionalTextKey = 'ADMINCONSOLE.SSL_FAILS.LEGACY_WARN.PREVIEW_WARNINGS';
    }
    try {
        await ctx.dialogService.confirm(options as any);
        return true;
    } catch (error) {
        return false;
    }
}

async function handleLegacyCompleted(host: string): Promise<void> {
    if (ctx.trustedApps && typeof ctx.trustedApps.invalidateCache === 'function') {
        ctx.trustedApps.invalidateCache();
    }
    if (ctx.trustedDomains && typeof ctx.trustedDomains.invalidateCache === 'function') {
        ctx.trustedDomains.invalidateCache();
    }
    clearActionError();
    undoToast.value = null;
    pendingUndo.value = null;
    await reconcileAll();
    pageNotice.value = i18n.t('ADMINCONSOLE.SSL_FAILS.NOTICE.LEGACY_SAVED', { host });
}

async function openLegacyExistingApp(row: Record<string, any>): Promise<void> {
    if (!ctx.dialogService || typeof ctx.dialogService.openAddDomainToApp !== 'function') {
        return;
    }
    if (!(await confirmLegacySubdomainWarning(row))) {
        return;
    }
    try {
        const saved = await ctx.dialogService.openAddDomainToApp(appModules.value, suggestions.value, [{ domainIp: row.domainIp }]);
        if (saved !== undefined) {
            await handleLegacyCompleted(row.domainIp);
        }
    } catch (error) {
        // Cancel rejects; no action.
    }
}

async function openLegacyNewApp(row: Record<string, any>): Promise<void> {
    if (!ctx.dialogService || typeof ctx.dialogService.openTrustedAppAdd !== 'function') {
        return;
    }
    if (!(await confirmLegacySubdomainWarning(row))) {
        return;
    }
    const module = {
        domains: row.domainIp,
        domainsIps: row.domainIp,
        builtin: false,
        enabledPerDefault: false,
        hidden: false,
        enabled: false,
        modified: true
    };
    try {
        const response = await ctx.dialogService.openTrustedAppAdd(module);
        if (response !== undefined) {
            await handleLegacyCompleted(row.domainIp);
        }
    } catch (error) {
        // Cancel rejects; no action.
    }
}

async function openLegacyTrustedWebsite(row: Record<string, any>): Promise<void> {
    if (!ctx.dialogService || typeof ctx.dialogService.openTrustedDomainAddEdit !== 'function') {
        return;
    }
    if (!(await confirmLegacySubdomainWarning(row))) {
        return;
    }
    const module = { label: '', domainsText: row.domainIp };
    try {
        const response = await ctx.dialogService.openTrustedDomainAddEdit(module);
        if (response !== undefined) {
            await handleLegacyCompleted(row.domainIp);
        }
    } catch (error) {
        // Cancel rejects; no action.
    }
}

async function newTrustedApp(): Promise<void> {
    const connections = selectedVisibleDomains.value;
    if (connections.length === 0 || !ctx.dialogService || typeof ctx.dialogService.openTrustedAppAdd !== 'function') {
        return;
    }
    if (!(await confirmLegacySubdomainWarning(connections))) {
        return;
    }
    const domainsAndIps = connections.map((row) => row.domainIp).join('\n');
    const ips: string[] = [];
    const domains: string[] = [];
    const ipRegex = /^(25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)(\.(25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)){3}$/;
    domainsAndIps.split(/\s+/g).forEach((entry) => {
        if (!entry) {
            return;
        }
        if (ipRegex.test(entry)) {
            ips.push(entry);
        } else {
            domains.push(entry);
        }
    });
    const domainsIps = domains.join('\n') + (domains.length > 0 && ips.length > 0 ? '\n' : '') + ips.join('\n');
    const module = {
        domains: domainsIps,
        domainsIps,
        builtin: false,
        enabledPerDefault: false,
        hidden: false,
        enabled: false,
        modified: true
    };
    try {
        const response = await ctx.dialogService.openTrustedAppAdd(module);
        if (response !== undefined) {
            domainChecked.value = {};
            await handleLegacyCompleted(domainsIps.replace(/\n/g, ', '));
        }
    } catch (error) {
        // Cancel rejects; no action.
    }
}

async function addDomainToApp(): Promise<void> {
    const selectedDomains = selectedVisibleDomains.value.map((row) => ({
        domainIp: row.domainIp,
        devices: row.devices,
        lastOccurrence: row.lastOccurrence
    }));
    if (selectedDomains.length === 0 || !ctx.dialogService || typeof ctx.dialogService.openAddDomainToApp !== 'function') {
        return;
    }
    if (!(await confirmLegacySubdomainWarning(selectedVisibleDomains.value))) {
        return;
    }
    try {
        const savedModule = await ctx.dialogService.openAddDomainToApp(appModules.value, suggestions.value, selectedDomains);
        if (savedModule !== undefined) {
            domainChecked.value = {};
            await handleLegacyCompleted(selectedDomains.map((row) => row.domainIp).join(', '));
        }
    } catch (error) {
        // Cancel rejects; no action.
    }
}

async function addToExceptionList(): Promise<void> {
    const connections = selectedVisibleDomains.value;
    if (connections.length === 0 || !ctx.dialogService || typeof ctx.dialogService.openTrustedDomainAddEdit !== 'function') {
        return;
    }
    if (!(await confirmLegacySubdomainWarning(connections))) {
        return;
    }
    const module = { label: '', domainsText: connections.map((row) => row.domainIp).join('\n') };
    try {
        const response = await ctx.dialogService.openTrustedDomainAddEdit(module);
        if (response !== undefined) {
            domainChecked.value = {};
            await handleLegacyCompleted(module.domainsText.split('\n').join(', '));
        }
    } catch (error) {
        // Cancel rejects; no action.
    }
}

async function domainAction(): Promise<void> {
    const action = domainActionSelect.value;
    domainActionSelect.value = '';
    if (action === 'NEW') {
        await newTrustedApp();
    } else if (action === 'APP') {
        await addDomainToApp();
    } else if (action === 'WHITELIST') {
        await addToExceptionList();
    }
}

async function dismissSuggestion(key: string, label: string): Promise<void> {
    const busyKey = 'dismiss:' + key;
    if (isBusy(busyKey)) {
        return;
    }
    if (!ctx.sslExceptions || typeof ctx.sslExceptions.dismiss !== 'function') {
        return;
    }
    setBusy(busyKey, true);
    clearActionError();
    undoToast.value = null;
    pendingUndo.value = null;
    const knownAuditIds = snapshotAuditIds();
    try {
        await ctx.sslExceptions.dismiss(key);
        const { overviewOk } = await reconcileAll();
        pageNotice.value = i18n.t('ADMINCONSOLE.SSL_FAILS.NOTICE.HIDDEN', { target: label });
        const audit = overviewOk
            ? findNewMatchingAudit('DISMISS', (entry) => entry.targetId === key || entry.host === key, knownAuditIds)
            : undefined;
        showUndoToastForAudit(audit ? audit.id : undefined);
    } catch (error) {
        setActionError(sslExceptionErrorText(i18n, error, 'ADMINCONSOLE.SSL_FAILS.ERROR.DISMISS_FAILED'), () => dismissSuggestion(key, label));
    } finally {
        setBusy(busyKey, false);
    }
}

async function undismissSuggestion(key: string, label: string): Promise<void> {
    const busyKey = 'dismiss:' + key;
    if (isBusy(busyKey)) {
        return;
    }
    if (!ctx.sslExceptions || typeof ctx.sslExceptions.undismiss !== 'function') {
        return;
    }
    setBusy(busyKey, true);
    clearActionError();
    undoToast.value = null;
    pendingUndo.value = null;
    const knownAuditIds = snapshotAuditIds();
    try {
        await ctx.sslExceptions.undismiss(key);
        const { overviewOk } = await reconcileAll();
        pageNotice.value = i18n.t('ADMINCONSOLE.SSL_FAILS.NOTICE.UNHIDDEN', { target: label });
        const audit = overviewOk
            ? findNewMatchingAudit('UNDISMISS', (entry) => entry.targetId === key || entry.host === key, knownAuditIds)
            : undefined;
        showUndoToastForAudit(audit ? audit.id : undefined);
    } catch (error) {
        setActionError(sslExceptionErrorText(i18n, error, 'ADMINCONSOLE.SSL_FAILS.ERROR.DISMISS_FAILED'), () => undismissSuggestion(key, label));
    } finally {
        setBusy(busyKey, false);
    }
}

async function dismissDomainRow(row: Record<string, any>): Promise<void> {
    await dismissSuggestion(String(row.domain || row.domainIp), row.domainIp);
}

async function dismissAppRow(row: Record<string, any>): Promise<void> {
    await dismissSuggestion('module:' + row.id, row.name);
}

async function revokeActiveTestForRow(row: Record<string, any>): Promise<void> {
    const test = row.activeTest;
    if (!test || !ctx.sslExceptions || typeof ctx.sslExceptions.revokeTemporary !== 'function') {
        return;
    }
    const busyKey = 'test:' + row.domainIp;
    if (isBusy(busyKey)) {
        return;
    }
    setBusy(busyKey, true);
    clearActionError();
    undoToast.value = null;
    pendingUndo.value = null;
    const knownAuditIds = snapshotAuditIds();
    try {
        await ctx.sslExceptions.revokeTemporary(test.id);
        const { overviewOk } = await reconcileAll();
        knownTests.delete(test.id);
        pageNotice.value = i18n.t('ADMINCONSOLE.SSL_FAILS.NOTICE.TEMP_REVOKED', { host: row.domainIp });
        const audit = overviewOk
            ? findNewMatchingAudit('TEMP_REVOKE', (entry) => entry.targetId === test.id, knownAuditIds)
            : undefined;
        showUndoToastForAudit(audit ? audit.id : undefined);
    } catch (error) {
        setActionError(sslExceptionErrorText(i18n, error, 'ADMINCONSOLE.SSL_FAILS.ERROR.REVOKE_FAILED'), () => revokeActiveTestForRow(row));
        await reconcileAll();
    } finally {
        setBusy(busyKey, false);
    }
}

async function resolveDeviceForRow(row: Record<string, any>, preferredId?: string): Promise<Record<string, any> | undefined> {
    const candidateIds = [preferredId, ...(row.deviceIds || []), ...((row.deviceList || []).map((device: SslSuggestionDevice) => device.id))].filter(Boolean) as string[];
    for (const id of candidateIds) {
        if (devicesById.value[String(id)]) {
            return devicesById.value[String(id)];
        }
    }
    if (ctx.device && typeof ctx.device.getById === 'function') {
        for (const id of candidateIds) {
            try {
                const response = await ctx.device.getById(id);
                if (response && response.data) {
                    const device = response.data as Record<string, any>;
                    device.displayName = device.displayName || device.name || device.id;
                    return device;
                }
            } catch (error) {
                // try next
            }
        }
    }
    return undefined;
}

async function openDnsAllow(row: Record<string, any>): Promise<void> {
    clearActionError();
    const device = await resolveDeviceForRow(row);
    if (!device) {
        setActionError(i18n.t('ADMINCONSOLE.SSL_FAILS.ERROR.DEVICE_NOT_FOUND'), () => openDnsAllow(row));
        return;
    }
    const tableData = devices.value.length > 0 ? devices.value : [device];
    if (ctx.router && typeof ctx.router.goToState === 'function') {
        ctx.router.goToState('devicedetails', {
            entry: device,
            getTableData: () => tableData,
            initialTab: 'rules',
            prefill: {
                domain: row.domainIp,
                action: 'ALLOW',
                includeSubdomains: false,
                deviceId: device.id
            },
            query: {
                deviceId: String(device.id),
                tab: 'rules',
                domain: row.domainIp,
                action: 'ALLOW',
                includeSubdomains: 'false'
            }
        });
    }
}

async function openDeviceRules(row: Record<string, any>, preferredDeviceId?: string, highlightDomain?: string): Promise<void> {
    const device = await resolveDeviceForRow(row, preferredDeviceId);
    if (!device) {
        setActionError(i18n.t('ADMINCONSOLE.SSL_FAILS.ERROR.DEVICE_NOT_FOUND'), () => openDeviceRules(row, preferredDeviceId, highlightDomain));
        return;
    }
    const tableData = devices.value.length > 0 ? devices.value : [device];
    if (ctx.router && typeof ctx.router.goToState === 'function') {
        ctx.router.goToState('devicedetails', {
            entry: device,
            getTableData: () => tableData,
            initialTab: 'rules',
            highlightDomain: highlightDomain || row.domainIp,
            query: {
                deviceId: String(device.id),
                tab: 'rules',
                highlight: highlightDomain || row.domainIp
            }
        });
    }
}

async function openAppDetails(row: Record<string, any>): Promise<void> {
    let module = appModules.value.find((entry) => String(entry.id) === String(row.id));
    if (!module && ctx.trustedApps && typeof ctx.trustedApps.get === 'function') {
        try {
            const response = await ctx.trustedApps.get(isNaN(Number(row.id)) ? row.id as any : Number(row.id));
            module = response.data;
        } catch (error) {
            module = undefined;
        }
    }
    if (!module && ctx.trustedApps && typeof ctx.trustedApps.getAll === 'function') {
        try {
            const response = await ctx.trustedApps.getAll(true);
            module = (response.data || []).find((entry) => String(entry.id) === String(row.id));
        } catch (error) {
            module = undefined;
        }
    }
    if (!module) {
        module = { id: row.id, name: row.name, whitelistedDomainsIps: [] } as unknown as TrustedAppModule;
    }
    const firstDomain = String(row.domainsIps || '').split('\n').map((line) => line.trim()).filter(Boolean)[0];
    if (ctx.router && typeof ctx.router.goToState === 'function') {
        ctx.router.goToState('trustedappsdetails', {
            entry: module,
            highlight: firstDomain,
            query: {
                id: String(row.id),
                highlight: firstDomain || ''
            }
        });
    }
}

async function openRule(row: Record<string, any>, rule?: SslExistingRule): Promise<void> {
    const targetRule = rule || (row.existingRules || [])[0];
    if (!targetRule) {
        return;
    }
    const target = targetRule.openTarget || {};
    const state = String(target.state || '');
    const host = String(target.host || target.domain || row.domainIp);
    if (state === 'sslexceptions') {
        if (ctx.router && typeof ctx.router.goToState === 'function') {
            ctx.router.goToState('sslexceptions', {
                highlightHost: host,
                query: { host }
            });
        }
        return;
    }
    if (state === 'trustedappsdetails') {
        const moduleId = target.id !== undefined ? target.id : targetRule.id;
        let module = appModules.value.find((entry) => String(entry.id) === String(moduleId));
        if (!module && ctx.trustedApps && typeof ctx.trustedApps.get === 'function' && moduleId !== undefined) {
            try {
                const response = await ctx.trustedApps.get(isNaN(Number(moduleId)) ? moduleId as any : Number(moduleId));
                module = response.data;
            } catch (error) {
                module = undefined;
            }
        }
        if (!module && ctx.trustedApps && typeof ctx.trustedApps.getAll === 'function') {
            try {
                const response = await ctx.trustedApps.getAll(true);
                module = (response.data || []).find((entry) => String(entry.id) === String(moduleId));
            } catch (error) {
                module = undefined;
            }
        }
        if (!module) {
            module = { id: moduleId, name: targetRule.name || row.domainIp, whitelistedDomainsIps: [] } as unknown as TrustedAppModule;
        }
        if (ctx.router && typeof ctx.router.goToState === 'function') {
            ctx.router.goToState('trustedappsdetails', {
                entry: module,
                highlight: host,
                query: { id: String(moduleId ?? ''), highlight: host }
            });
        }
        return;
    }
    if (state === 'centraldomainrules' || state === 'devicesrules') {
        await openDeviceRules(row, target.deviceId !== undefined ? String(target.deviceId) : undefined, host);
        return;
    }
    if (ctx.router && typeof ctx.router.goToState === 'function') {
        ctx.router.goToState('sslexceptions', {
            highlightHost: row.domainIp,
            query: { host: row.domainIp }
        });
    }
}

function isDomainExpanded(row: Record<string, any>): boolean {
    return expandedDomains.value[String(row.domainIp)] === true;
}

function toggleDomainExpanded(row: Record<string, any>): void {
    const key = String(row.domainIp);
    const copy = { ...expandedDomains.value };
    if (copy[key]) {
        delete copy[key];
    } else {
        copy[key] = true;
    }
    expandedDomains.value = copy;
}

function domainDetailsId(row: Record<string, any>): string {
    return 'ssl-domain-details-' + row._index;
}

function rawErrorsExpanded(row: Record<string, any>): boolean {
    return rawErrorDomains.value[String(row.domainIp)] === true;
}

function toggleRawErrors(row: Record<string, any>): void {
    const key = String(row.domainIp);
    const copy = { ...rawErrorDomains.value };
    if (copy[key]) {
        delete copy[key];
    } else {
        copy[key] = true;
    }
    rawErrorDomains.value = copy;
}

function activeTestRemaining(row: Record<string, any>): number {
    const test = row.activeTest;
    if (!test || !test.expiresAt) {
        return 0;
    }
    return test.expiresAt - nowMs.value;
}

function activeTestRemainingText(row: Record<string, any>): string {
    const remaining = activeTestRemaining(row);
    if (remaining <= 0) {
        return i18n.t('ADMINCONSOLE.SSL_FAILS.COUNTDOWN.DONE');
    }
    return formatRemainingTime(remaining);
}

function activeTestScopeText(row: Record<string, any>): string {
    const test = row.activeTest;
    if (!test) {
        return '';
    }
    if (test.scope === 'ALL_DEVICES' || !test.deviceIds || test.deviceIds.length === 0) {
        return i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.SCOPE_ALL_DEVICES');
    }
    return test.deviceIds.map(deviceName).join(', ');
}

function hasNewFailuresDuringTest(row: Record<string, any>): boolean {
    const test = row.activeTest;
    if (!test || !test.createdAt || !row.lastOccurrence) {
        return false;
    }
    return row.lastOccurrence > test.createdAt;
}

function hasKeepHintDuringTest(row: Record<string, any>): boolean {
    const test = row.activeTest;
    if (!test || !test.createdAt || !row.lastOccurrence) {
        return false;
    }
    return row.lastOccurrence <= test.createdAt;
}

function openRuleDisabled(row: Record<string, any>): boolean {
    return !row.existingRules || row.existingRules.length === 0;
}

function domainMenuItems(row: Record<string, any>): ActionMenuItem[] {
    const rowBusy = isBusy('test:' + row.domainIp) || isBusy('dismiss:' + String(row.domain || row.domainIp));
    const testDisabled = row.kind === 'IP' || !!row.activeTest || rowBusy;
    return [
        {
            id: 'TEST',
            label: i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.TEST_ONCE'),
            disabled: testDisabled,
            title: row.kind === 'IP'
                ? i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.IP_DISABLED')
                : (row.activeTest ? i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.ACTIVE_HINT') : undefined)
        },
        { id: 'EXACT', label: i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.EXACT'), disabled: rowBusy },
        { id: 'APP', label: i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.EXISTING_APP'), disabled: rowBusy },
        { id: 'NEW_APP', label: i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.NEW_APP'), disabled: rowBusy },
        { id: 'TRUSTED_WEBSITE', label: i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.TRUSTED_WEBSITE'), disabled: rowBusy },
        { id: 'DNS', label: i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.DNS_ALLOW'), disabled: rowBusy || row.kind === 'IP', title: row.kind === 'IP' ? i18n.t('ADMINCONSOLE.SSL_FAILS.DNS.IP_DISABLED') : undefined },
        { id: 'DISMISS', label: i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.HIDE'), disabled: rowBusy },
        { id: 'OPEN_RULE', label: i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.OPEN_RULE'), disabled: openRuleDisabled(row) }
    ];
}

function permanentMenuItems(row: Record<string, any>): ActionMenuItem[] {
    const rowBusy = isBusy('test:' + row.domainIp);
    return [
        { id: 'EXACT', label: i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.EXACT'), disabled: rowBusy },
        { id: 'APP', label: i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.EXISTING_APP'), disabled: rowBusy },
        { id: 'NEW_APP', label: i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.NEW_APP'), disabled: rowBusy },
        { id: 'TRUSTED_WEBSITE', label: i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.TRUSTED_WEBSITE'), disabled: rowBusy }
    ];
}

function moreMenuItems(row: Record<string, any>): ActionMenuItem[] {
    return [
        { id: 'DISMISS', label: i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.HIDE') },
        { id: 'OPEN_RULE', label: i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.OPEN_RULE'), disabled: openRuleDisabled(row) }
    ];
}

async function onDomainMenuSelect(row: Record<string, any>, actionId: string): Promise<void> {
    if (!row) {
        return;
    }
    switch (actionId) {
        case 'TEST':
            await openTestOnce(row);
            break;
        case 'EXACT':
            await openExact(row);
            break;
        case 'APP':
            await openLegacyExistingApp(row);
            break;
        case 'NEW_APP':
            await openLegacyNewApp(row);
            break;
        case 'TRUSTED_WEBSITE':
            await openLegacyTrustedWebsite(row);
            break;
        case 'DNS':
            await openDnsAllow(row);
            break;
        case 'DISMISS':
            await dismissDomainRow(row);
            break;
        case 'OPEN_RULE':
            await openRule(row);
            break;
        default:
            break;
    }
}

async function clearErrors(): Promise<void> {
    clearActionError();
    try {
        if (ctx.ssl && typeof ctx.ssl.clearErrors === 'function') {
            await ctx.ssl.clearErrors();
        }
        suggestionsSeq++;
        suggestionsError.value = '';
        if (ctx.sslSuggestions && typeof ctx.sslSuggestions.resetSuggestions === 'function') {
            ctx.sslSuggestions.resetSuggestions();
        }
        suggestions.value = { domainsIps: [], modules: [] };
        appChecked.value = {};
        domainChecked.value = {};
        expandedDomains.value = {};
        undoToast.value = null;
        pendingUndo.value = null;
        updateDynamicFlags();
        await loadOverview();
        pageNotice.value = i18n.t('ADMINCONSOLE.SSL_FAILS.NOTICE.CLEARED_ERRORS');
    } catch (error) {
        ctx.notifications.error('ADMINCONSOLE.SSL_FAILS.NOTIFICATION.ERROR_CLEAR_ERRORS', error);
    }
}

function runCountdownTick(): void {
    nowMs.value = Date.now();
    let refreshNeeded = false;
    allDomainRows.value.forEach((row) => {
        const test = row.activeTest;
        if (!test || !test.expiresAt) {
            return;
        }
        const remaining = test.expiresAt - nowMs.value;
        if (remaining <= 0) {
            if (!announcedExpiry.has(test.id)) {
                announcedExpiry.add(test.id);
                announce(i18n.t('ADMINCONSOLE.SSL_FAILS.COUNTDOWN.EXPIRED', { host: row.domainIp }));
            }
            if (!handledExpiryRefresh.has(test.id)) {
                handledExpiryRefresh.add(test.id);
                refreshNeeded = true;
            }
        } else if (remaining <= 60000 && !announcedMinute.has(test.id) && knownTests.has(test.id)) {
            announcedMinute.add(test.id);
            announce(i18n.t('ADMINCONSOLE.SSL_FAILS.COUNTDOWN.ONE_MINUTE', { host: row.domainIp }));
        }
    });
    if (refreshNeeded) {
        void reconcileAll();
    }
}

onMounted(() => {
    void loadAll();
    tickTimer = setInterval(runCountdownTick, 1000);
});

onBeforeUnmount(() => {
    if (tickTimer !== undefined) {
        clearInterval(tickTimer);
        tickTimer = undefined;
    }
});
</script>

<template>
    <div class="settings-child-view settings-ssl-fails">
        <HelpIcon template="app/components/ssl/fails/help-ssl-fails.template.html" />
        <div class="config-frame">
            <label class="settings-switch-row">
                <input v-model="ssl.recordingEnabled" type="checkbox" @change="toggleSslErrorRecording">
                <span>{{ i18n.t(ssl.recordingEnabled
                    ? 'ADMINCONSOLE.SSL_FAILS.SWITCH.RECORDING_ENABLED'
                    : 'ADMINCONSOLE.SSL_FAILS.SWITCH.RECORDING_DISABLED') }}</span>
            </label>
            <h4>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.RECORDING_TITLE') }}</h4>
            <p><SafeRichText :text="i18n.t('ADMINCONSOLE.SSL_FAILS.RECORDING_DESCRIPTION')" /></p>
            <p class="settings-info-text ssl-fails-doctor-link">
                <a class="settings-orange-link" :href="doctorLink" data-open-doctor="SSL_ERROR_RECORDING">
                    {{ openInDoctorLabel(i18n) }}
                </a>
            </p>
            <SslDistinctionCallout />
        </div>

        <div class="sr-only" role="status" aria-live="polite" data-countdown-announcer>{{ countdownAnnouncement }}</div>

        <p v-if="pageNotice" class="settings-success-text ssl-fails-notice" role="status">
            {{ pageNotice }}
            <button
                v-if="pendingUndo"
                type="button"
                class="eb-button eb-button-flat ssl-fails-undo-latest"
                :disabled="isBusy('undo')"
                @click="handleUndoToastAction"
            >
                {{ i18n.t('ADMINCONSOLE.SSL_FAILS.TOAST.UNDO') }}
            </button>
        </p>
        <div v-if="actionError" class="settings-warning-banner ssl-fails-action-error" role="alert">
            <div>
                <p class="settings-field-error">{{ actionError }}</p>
                <button
                    v-if="actionErrorRetry"
                    type="button"
                    class="eb-button eb-button-flat ssl-fails-retry-action"
                    @click="retryLastActionError"
                >
                    {{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.RETRY') }}
                </button>
            </div>
        </div>
        <div v-if="overviewError" class="settings-warning-banner ssl-fails-overview-error" role="alert">
            <div>
                <p class="settings-field-error">{{ overviewError }}</p>
                <button type="button" class="eb-button eb-button-flat ssl-fails-overview-retry" @click="loadOverview">
                    {{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.RETRY') }}
                </button>
            </div>
        </div>

        <template v-if="ssl.recordingEnabled">
            <p v-if="!hasAnySuggestions && hiddenItems.length === 0" class="settings-info-text">
                {{ i18n.t('ADMINCONSOLE.SSL_FAILS.DESCRIPTION_NO_ERRORS') }}
            </p>
            <p v-else-if="!hasVisibleSuggestions && hiddenItems.length > 0" class="settings-info-text">
                {{ i18n.t('ADMINCONSOLE.SSL_FAILS.DESCRIPTION_HIDDEN_ONLY') }}
            </p>
            <p v-else class="settings-info-text">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.RECORDING_RECORDED') }}</p>

            <div v-if="suggestionsError" class="settings-warning-banner ssl-fails-suggestions-error" role="alert">
                <div>
                    <p class="settings-field-error">{{ suggestionsError }}</p>
                    <button type="button" class="eb-button eb-button-flat ssl-fails-suggestions-retry" @click="loadSuggestionsData(false)">
                        {{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.RETRY') }}
                    </button>
                </div>
            </div>

            <template v-if="visibleAppRows.length > 0">
                <h4>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TITLE_APP_SUGGESTIONS') }}</h4>
                <div class="settings-action-bar">
                    <div class="settings-action-bar-left">
                        <button v-if="appEditMode" type="button" class="eb-button eb-button-primary"
                                :disabled="savingApps || selectedVisibleApps.length === 0" @click="markAsTrusted">
                            {{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.MARK_TRUSTED') }}
                        </button>
                        <span v-if="loading || savingApps" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                    </div>
                    <div class="settings-action-bar-search">
                        <label class="sr-only" for="ssl-fails-app-search">{{ i18n.t('ADMINCONSOLE.TABLE.SEARCH_LABEL') }}</label>
                        <input id="ssl-fails-app-search" v-model="appSearch" :disabled="savingApps" class="settings-input settings-input-search" type="search"
                               :placeholder="i18n.t('ADMINCONSOLE.TABLE.SEARCH_LABEL')">
                    </div>
                    <button type="button" class="eb-button eb-button-flat" :disabled="savingApps" @click="toggleAppEditMode">
                        {{ i18n.t(appEditMode ? 'ADMINCONSOLE.TABLE.ACTION.CANCEL' : 'ADMINCONSOLE.TABLE.ACTION.EDIT') }}
                    </button>
                </div>
                <div class="ssl-fails-controls ssl-fails-apps-controls" role="group" :aria-label="i18n.t('ADMINCONSOLE.SSL_FAILS.TITLE_APP_SUGGESTIONS')">
                    <label class="ssl-fails-page-size" for="ssl-fails-apps-page-size">
                        <span>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.PAGINATION.PAGE_SIZE') }}</span>
                        <select id="ssl-fails-apps-page-size" v-model.number="appPageSize" class="settings-select settings-select-inline">
                            <option v-for="size in PAGE_SIZES" :key="size" :value="size">{{ size }}</option>
                        </select>
                    </label>
                    <div class="ssl-fails-pager">
                        <button type="button" class="eb-button eb-button-flat ssl-fails-prev" :disabled="appCurrentPage === 1"
                                @click="appPage = appCurrentPage - 1">
                            {{ i18n.t('ADMINCONSOLE.SSL_FAILS.PAGINATION.PREV') }}
                        </button>
                        <span class="ssl-fails-range" role="status">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.PAGINATION.RANGE', {
                            start: sortedApps.length ? appOffset + 1 : 0,
                            end: appOffset + visibleApps.length,
                            count: sortedApps.length
                        }) }}</span>
                        <button type="button" class="eb-button eb-button-flat ssl-fails-next" :disabled="appOffset + appPageSize >= sortedApps.length"
                                @click="appPage = appCurrentPage + 1">
                            {{ i18n.t('ADMINCONSOLE.SSL_FAILS.PAGINATION.NEXT') }}
                        </button>
                    </div>
                </div>
                <div class="settings-table-scroll settings-ssl-fails-table-scroll ssl-fails-apps-table">
                    <table class="settings-table">
                        <caption class="sr-only">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TITLE_APP_SUGGESTIONS') }}</caption>
                        <thead>
                            <tr>
                                <th v-if="appEditMode" class="settings-col-check"></th>
                                <th @click.self="appSort.changeOrder('name')" class="settings-sort-header" :aria-sort="appSort.ariaSort('name')">
                                    <button type="button" class="settings-sort-button" @click="appSort.changeOrder('name')">
                                        {{ i18n.t('ADMINCONSOLE.SSL_FAILS.TABLE_APP.COLUMN.APP') }}
                                        <span class="settings-sort-indicator" aria-hidden="true">{{ appSort.sortIndicator('name') }}</span>
                                    </button>
                                </th>
                                <th @click.self="appSort.changeOrder('devices')" class="settings-sort-header" :aria-sort="appSort.ariaSort('devices')">
                                    <button type="button" class="settings-sort-button" @click="appSort.changeOrder('devices')">
                                        {{ i18n.t('ADMINCONSOLE.SSL_FAILS.TABLE_APP.COLUMN.DEVICES') }}
                                        <span class="settings-sort-indicator" aria-hidden="true">{{ appSort.sortIndicator('devices') }}</span>
                                    </button>
                                </th>
                                <th @click.self="appSort.changeOrder('domainsIps')" class="settings-sort-header hide-sm" :aria-sort="appSort.ariaSort('domainsIps')">
                                    <button type="button" class="settings-sort-button" @click="appSort.changeOrder('domainsIps')">
                                        {{ i18n.t('ADMINCONSOLE.SSL_FAILS.TABLE_APP.COLUMN.DOMAINS') }}
                                        <span class="settings-sort-indicator" aria-hidden="true">{{ appSort.sortIndicator('domainsIps') }}</span>
                                    </button>
                                </th>
                                <th class="hide-sm">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.COLUMN.REASON') }}</th>
                                <th class="hide-sm">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.COLUMN.FREQUENCY') }}</th>
                                <th @click.self="appSort.changeOrder('lastSeen')" class="settings-sort-header hide-sm" :aria-sort="appSort.ariaSort('lastSeen')">
                                    <button type="button" class="settings-sort-button" @click="appSort.changeOrder('lastSeen')">
                                        {{ i18n.t('ADMINCONSOLE.SSL_FAILS.TABLE_APP.COLUMN.LAST_SEEN') }}
                                        <span class="settings-sort-indicator" aria-hidden="true">{{ appSort.sortIndicator('lastSeen') }}</span>
                                    </button>
                                </th>
                                <th class="hide-sm">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.COLUMN.EXISTING_RULE') }}</th>
                                <th>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TABLE_APP.COLUMN.TRUSTED') }}</th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr v-if="!loading && visibleApps.length === 0">
                                <td :colspan="appColumnCount" class="settings-empty">{{ i18n.t('ADMINCONSOLE.TABLE.EMPTY') }}</td>
                            </tr>
                            <tr v-for="entry in visibleApps" :key="entry.id" class="ssl-app-row">
                                <td v-if="appEditMode" class="settings-col-check">
                                    <input
                                        type="checkbox"
                                        :checked="appChecked[String(entry.id)] === true"
                                        :disabled="entry.enabled || savingApps"
                                        :aria-label="entry.name"
                                        @change="onAppCheckChange(String(entry.id), $event)"
                                    >
                                </td>
                                <td>
                                    <img src="/img/icons/ic_list_black.svg" alt="" aria-hidden="true" class="settings-table-icon"
                                         :class="{ 'settings-icon-orange': entry.enabled }"
                                         :title="i18n.t(entry.enabled ? 'ADMINCONSOLE.SSL_FAILS.TOOLTIP.APP_ENABLED' : 'ADMINCONSOLE.SSL_FAILS.TOOLTIP.APP_DISABLED')">
                                    {{ entry.name }}
                                </td>
                                <td class="ssl-devices-cell">
                                    {{ entry.devices }}
                                    <span v-for="(warning, wIndex) in entry.deviceWarnings" :key="wIndex" class="settings-warning-text ssl-device-warning">{{ warning }}</span>
                                </td>
                                <td class="hide-sm ssl-app-domains">{{ entry.domainsIps }}</td>
                                <td class="hide-sm ssl-reason-cell">
                                    {{ entry.reason }}
                                </td>
                                <td class="hide-sm ssl-frequency-cell">
                                    <span class="ssl-frequency-rate">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.FREQUENCY.RATE', { count: entry.occurrenceCount, days: entry.windowDays }) }}</span>
                                </td>
                                <td class="hide-sm ssl-last-seen-cell">
                                    <span class="ssl-last-relative">{{ entry.lastOccurrenceRelative }}</span>
                                    <span class="ssl-last-absolute">{{ entry.translatedDateTime }}</span>
                                </td>
                                <td class="hide-sm ssl-rules-cell">
                                    <template v-if="entry.existingRules.length > 0">
                                        <button
                                            v-for="(rule, ruleIndex) in entry.existingRules"
                                            :key="ruleIndex"
                                            type="button"
                                            class="settings-link-button ssl-rule-chip"
                                            @click="openRule(entry, rule)"
                                        >
                                            {{ ruleChipLabel(rule) }}
                                        </button>
                                    </template>
                                    <span v-else class="settings-muted ssl-no-rule">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.RULE.NONE') }}</span>
                                </td>
                                <td class="ssl-app-actions">
                                    <div class="ssl-app-actions-inner">
                                        <img v-if="entry.enabled" src="/img/icons/ic_check_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-status-ok">
                                        <img v-else src="/img/icons/ic_close_black_24px.svg" alt="" aria-hidden="true" class="settings-table-icon settings-status-error">
                                        <button
                                            v-if="!entry.enabled"
                                            type="button"
                                            class="eb-button eb-button-secondary ssl-app-trust"
                                            :disabled="isBusy('app:' + entry.id) || savingApps"
                                            @click="trustSingleApp(entry)"
                                        >
                                            {{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.TRUST_APP') }}
                                        </button>
                                        <button type="button" class="eb-button eb-button-flat ssl-app-details" @click="openAppDetails(entry)">
                                            {{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.DETAILS') }}
                                        </button>
                                        <button type="button" class="eb-button eb-button-flat ssl-app-hide" @click="dismissAppRow(entry)">
                                            {{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.HIDE') }}
                                        </button>
                                    </div>
                                </td>
                            </tr>
                        </tbody>
                    </table>
                </div>
            </template>

            <template v-if="visibleDomainRows.length > 0">
                <h4>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TITLE_DOMAIN_SUGGESTIONS') }}</h4>
                <div class="settings-action-bar">
                    <div class="settings-action-bar-left">
                        <template v-if="domainEditMode">
                            <label class="settings-field settings-field-inline">
                                <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.DOMAIN_CHOOSE_ACTION') }}</span>
                                <select v-model="domainActionSelect" class="settings-select"
                                        :disabled="selectedVisibleDomains.length === 0" @change="domainAction">
                                    <option value="">...</option>
                                    <option value="NEW">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.NEW_APP_DEFINITION') }}</option>
                                    <option value="APP">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.ADD_DOMAINS_EXISTING_APP') }}</option>
                                    <option value="WHITELIST">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.ADD_DOMAINS_TO_WHITELIST') }}</option>
                                </select>
                            </label>
                        </template>
                    </div>
                    <div class="settings-action-bar-search">
                        <label class="sr-only" for="ssl-fails-domain-search">{{ i18n.t('ADMINCONSOLE.TABLE.SEARCH_LABEL') }}</label>
                        <input id="ssl-fails-domain-search" v-model="domainSearch" class="settings-input settings-input-search" type="search"
                               :placeholder="i18n.t('ADMINCONSOLE.TABLE.SEARCH_LABEL')">
                    </div>
                    <button type="button" class="eb-button eb-button-flat" @click="toggleDomainEditMode">
                        {{ i18n.t(domainEditMode ? 'ADMINCONSOLE.TABLE.ACTION.CANCEL' : 'ADMINCONSOLE.TABLE.ACTION.EDIT') }}
                    </button>
                </div>
                <div class="ssl-fails-controls ssl-fails-domains-controls" role="group" :aria-label="i18n.t('ADMINCONSOLE.SSL_FAILS.TITLE_DOMAIN_SUGGESTIONS')">
                    <label class="ssl-fails-page-size" for="ssl-fails-domains-page-size">
                        <span>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.PAGINATION.PAGE_SIZE') }}</span>
                        <select id="ssl-fails-domains-page-size" v-model.number="domainPageSize" class="settings-select settings-select-inline">
                            <option v-for="size in PAGE_SIZES" :key="size" :value="size">{{ size }}</option>
                        </select>
                    </label>
                    <div class="ssl-fails-pager">
                        <button type="button" class="eb-button eb-button-flat ssl-fails-prev" :disabled="domainCurrentPage === 1"
                                @click="domainPage = domainCurrentPage - 1">
                            {{ i18n.t('ADMINCONSOLE.SSL_FAILS.PAGINATION.PREV') }}
                        </button>
                        <span class="ssl-fails-range" role="status">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.PAGINATION.RANGE', {
                            start: sortedDomains.length ? domainOffset + 1 : 0,
                            end: domainOffset + visibleDomains.length,
                            count: sortedDomains.length
                        }) }}</span>
                        <button type="button" class="eb-button eb-button-flat ssl-fails-next" :disabled="domainOffset + domainPageSize >= sortedDomains.length"
                                @click="domainPage = domainCurrentPage + 1">
                            {{ i18n.t('ADMINCONSOLE.SSL_FAILS.PAGINATION.NEXT') }}
                        </button>
                    </div>
                </div>
                <div class="settings-table-scroll settings-ssl-fails-table-scroll ssl-fails-domains-table">
                    <table class="settings-table">
                        <caption class="sr-only">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TITLE_DOMAIN_SUGGESTIONS') }}</caption>
                        <thead>
                            <tr>
                                <th v-if="domainEditMode" class="settings-col-check"></th>
                                <th @click.self="domainSort.changeOrder('domainIp')" class="settings-sort-header" :aria-sort="domainSort.ariaSort('domainIp')">
                                    <button type="button" class="settings-sort-button" @click="domainSort.changeOrder('domainIp')">
                                        {{ i18n.t('ADMINCONSOLE.SSL_FAILS.TABLE_DOMAIN.COLUMN.DOMAIN') }}
                                        <span class="settings-sort-indicator" aria-hidden="true">{{ domainSort.sortIndicator('domainIp') }}</span>
                                    </button>
                                </th>
                                <th @click.self="domainSort.changeOrder('devices')" class="settings-sort-header" :aria-sort="domainSort.ariaSort('devices')">
                                    <button type="button" class="settings-sort-button" @click="domainSort.changeOrder('devices')">
                                        {{ i18n.t('ADMINCONSOLE.SSL_FAILS.TABLE_DOMAIN.COLUMN.DEVICES') }}
                                        <span class="settings-sort-indicator" aria-hidden="true">{{ domainSort.sortIndicator('devices') }}</span>
                                    </button>
                                </th>
                                <th class="hide-sm">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.COLUMN.REASON') }}</th>
                                <th class="hide-sm">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.COLUMN.FREQUENCY') }}</th>
                                <th @click.self="domainSort.changeOrder('lastSeen')" class="settings-sort-header hide-sm" :aria-sort="domainSort.ariaSort('lastSeen')">
                                    <button type="button" class="settings-sort-button" @click="domainSort.changeOrder('lastSeen')">
                                        {{ i18n.t('ADMINCONSOLE.SSL_FAILS.TABLE_DOMAIN.COLUMN.LAST_SEEN') }}
                                        <span class="settings-sort-indicator" aria-hidden="true">{{ domainSort.sortIndicator('lastSeen') }}</span>
                                    </button>
                                </th>
                                <th class="hide-sm">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.COLUMN.EXISTING_RULE') }}</th>
                                <th @click.self="domainSort.changeOrder('action')" class="settings-sort-header" :aria-sort="domainSort.ariaSort('action')">
                                    <button type="button" class="settings-sort-button" @click="domainSort.changeOrder('action')">
                                        {{ i18n.t('ADMINCONSOLE.SSL_FAILS.TABLE_DOMAIN.COLUMN.ACTION') }}
                                        <span class="settings-sort-indicator" aria-hidden="true">{{ domainSort.sortIndicator('action') }}</span>
                                    </button>
                                </th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr v-if="!loading && visibleDomains.length === 0">
                                <td :colspan="domainColumnCount" class="settings-empty">{{ i18n.t('ADMINCONSOLE.TABLE.EMPTY') }}</td>
                            </tr>
                            <template v-for="entry in visibleDomains" :key="entry.domainIp">
                                <tr class="ssl-domain-row" :class="{ 'is-expanded': isDomainExpanded(entry), 'has-active-test': !!entry.activeTest }">
                                    <td v-if="domainEditMode" class="settings-col-check">
                                        <input
                                            type="checkbox"
                                            :checked="domainChecked[String(entry.domainIp)] === true"
                                            :aria-label="entry.domainIp"
                                            @change="onDomainCheckChange(String(entry.domainIp), $event)"
                                        >
                                    </td>
                                    <td class="ssl-domain-cell">
                                        <button
                                            type="button"
                                            class="settings-icon-button ssl-row-expand"
                                            :aria-expanded="isDomainExpanded(entry) ? 'true' : 'false'"
                                            :aria-controls="domainDetailsId(entry)"
                                            :aria-label="i18n.t(isDomainExpanded(entry)
                                                ? 'ADMINCONSOLE.SSL_FAILS.ROW.COLLAPSE'
                                                : 'ADMINCONSOLE.SSL_FAILS.ROW.EXPAND', { host: entry.domainIp })"
                                            @click="toggleDomainExpanded(entry)"
                                        >
                                            <span aria-hidden="true">{{ isDomainExpanded(entry) ? '▾' : '▸' }}</span>
                                        </button>
                                        <img src="/img/icons/ic_list_black.svg" alt="" aria-hidden="true" class="settings-table-icon"
                                             :class="{ 'settings-icon-orange': entry.existingRules.length > 0 || entry.activeTest }">
                                        <span class="ssl-domain-name">{{ entry.domainIp }}</span>
                                        <span class="ssl-kind-badge" :class="entry.kind === 'IP' ? 'is-ip' : 'is-host'">
                                            {{ entry.kind === 'IP' ? i18n.t('ADMINCONSOLE.SSL_FAILS.BADGE.IP') : i18n.t('ADMINCONSOLE.SSL_FAILS.BADGE.EXACT') }}
                                        </span>
                                    </td>
                                    <td class="ssl-devices-cell">
                                        {{ entry.devices }}
                                        <span v-for="(warning, wIndex) in entry.deviceWarnings" :key="wIndex" class="settings-warning-text ssl-device-warning">{{ warning }}</span>
                                    </td>
                                    <td class="hide-sm ssl-reason-cell">{{ entry.reason }}</td>
                                    <td class="hide-sm ssl-frequency-cell">
                                        <span class="ssl-frequency-rate">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.FREQUENCY.RATE', { count: entry.occurrenceCount, days: entry.windowDays }) }}</span>
                                        <span class="ssl-frequency-first">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.FREQUENCY.FIRST', { first: entry.firstOccurrenceText }) }}</span>
                                    </td>
                                    <td class="hide-sm ssl-last-seen-cell">
                                        <span class="ssl-last-relative">{{ entry.lastOccurrenceRelative }}</span>
                                        <span class="ssl-last-absolute">{{ entry.translatedDateTime }}</span>
                                    </td>
                                    <td class="hide-sm ssl-rules-cell">
                                        <template v-if="entry.existingRules.length > 0">
                                            <button
                                                v-for="(rule, ruleIndex) in entry.existingRules"
                                                :key="ruleIndex"
                                                type="button"
                                                class="settings-link-button ssl-rule-chip"
                                                @click="openRule(entry, rule)"
                                            >
                                                {{ ruleChipLabel(rule) }}
                                            </button>
                                        </template>
                                        <span v-else class="settings-muted ssl-no-rule">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.RULE.NONE') }}</span>
                                    </td>
                                    <td class="ssl-domain-actions">
                                        <div v-if="entry.activeTest" class="ssl-row-active-test">
                                            <span class="ssl-active-countdown" :data-remaining-ms="String(activeTestRemaining(entry))">{{ activeTestRemainingText(entry) }}</span>
                                            <button
                                                type="button"
                                                class="eb-button eb-button-danger-outline ssl-temp-revoke ssl-temp-revoke-row"
                                                :disabled="isBusy('test:' + entry.domainIp)"
                                                @click="revokeActiveTestForRow(entry)"
                                            >
                                                {{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.STOP_AND_REVOKE') }}
                                            </button>
                                        </div>
                                        <ActionMenu
                                            :label="i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.ACTIONS')"
                                            :menu-id="'ssl-domain-menu-' + entry._index"
                                            :items="domainMenuItems(entry)"
                                            :aria-label="i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.ACTIONS_FOR', { host: entry.domainIp })"
                                            @select="(id) => onDomainMenuSelect(entry, id)"
                                        />
                                    </td>
                                </tr>
                                <tr
                                    v-if="isDomainExpanded(entry)"
                                    :id="domainDetailsId(entry)"
                                    class="ssl-domain-expanded-row"
                                >
                                    <td :colspan="domainColumnCount">
                                        <div class="ssl-domain-details">
                                            <div class="ssl-domain-details-grid">
                                                <div class="settings-label-value">
                                                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.DETAIL.DOMAIN_EXACT') }}</span>
                                                    <span class="settings-value ssl-domain-detail-host">{{ entry.domainIp }}</span>
                                                    <span class="settings-muted">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.DETAIL.NO_SUBDOMAINS') }}</span>
                                                </div>
                                                <div class="settings-label-value">
                                                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.DETAIL.DEVICES') }}</span>
                                                    <ul v-if="entry.deviceList.length > 0" class="ssl-device-detail-list">
                                                        <li v-for="device in entry.deviceList" :key="device.id" class="ssl-device-detail-item">
                                                            <strong>{{ device.name }}</strong>
                                                            <span class="ssl-device-flags">
                                                                {{ i18n.t('ADMINCONSOLE.SSL_FAILS.DEVICE.HTTPS_LABEL') }}: {{ sslFlagText(device.sslEnabled) }}
                                                                · {{ i18n.t('ADMINCONSOLE.SSL_FAILS.DEVICE.RECORDING_LABEL') }}: {{ sslFlagText(device.sslRecordErrorsEnabled) }}
                                                            </span>
                                                        </li>
                                                    </ul>
                                                    <span v-else class="settings-value">{{ entry.deviceSummaryText }}</span>
                                                </div>
                                                <div class="settings-label-value">
                                                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.DETAIL.REASON') }}</span>
                                                    <span class="settings-value ssl-reason-detail">{{ entry.reason }}</span>
                                                    <template v-if="entry.rawErrors.length > 0">
                                                        <button
                                                            type="button"
                                                            class="settings-link-button ssl-raw-toggle"
                                                            :aria-expanded="rawErrorsExpanded(entry) ? 'true' : 'false'"
                                                            :aria-controls="'ssl-raw-errors-' + entry._index"
                                                            @click="toggleRawErrors(entry)"
                                                        >
                                                            {{ i18n.t(rawErrorsExpanded(entry)
                                                                ? 'ADMINCONSOLE.SSL_FAILS.DETAIL.RAW_ERRORS_HIDE'
                                                                : 'ADMINCONSOLE.SSL_FAILS.DETAIL.RAW_ERRORS_SHOW') }}
                                                        </button>
                                                        <ul v-if="rawErrorsExpanded(entry)" :id="'ssl-raw-errors-' + entry._index" class="ssl-raw-error-list">
                                                            <li v-for="(raw, rawIndex) in entry.rawErrors" :key="rawIndex"><code>{{ raw }}</code></li>
                                                        </ul>
                                                    </template>
                                                </div>
                                                <div class="settings-label-value">
                                                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.DETAIL.FREQUENCY') }}</span>
                                                    <span class="settings-value ssl-frequency-detail">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.FREQUENCY.WINDOW', {
                                                        count: entry.occurrenceCount,
                                                        days: entry.windowDays,
                                                        first: entry.firstOccurrenceText,
                                                        last: entry.translatedDateTime
                                                    }) }}</span>
                                                </div>
                                                <div class="settings-label-value">
                                                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.DETAIL.LAST_OCCURRENCE') }}</span>
                                                    <span class="settings-value ssl-last-detail">{{ entry.lastOccurrenceRelative }} · {{ entry.translatedDateTime }}</span>
                                                </div>
                                                <div class="settings-label-value">
                                                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.DETAIL.EXISTING_RULE') }}</span>
                                                    <span v-if="entry.existingRules.length === 0" class="settings-muted ssl-no-rule-detail">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.RULE.NONE') }}</span>
                                                    <span v-else class="ssl-rule-chip-list">
                                                        <button
                                                            v-for="(rule, ruleIndex) in entry.existingRules"
                                                            :key="ruleIndex"
                                                            type="button"
                                                            class="settings-link-button ssl-rule-chip"
                                                            @click="openRule(entry, rule)"
                                                        >
                                                            {{ ruleChipLabel(rule) }}
                                                        </button>
                                                    </span>
                                                    <button
                                                        type="button"
                                                        class="eb-button eb-button-flat ssl-open-rule"
                                                        :disabled="openRuleDisabled(entry)"
                                                        @click="openRule(entry)"
                                                    >
                                                        {{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.OPEN_RULE') }}
                                                    </button>
                                                </div>
                                            </div>

                                            <p class="ssl-effect-summary">
                                                <strong>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.DETAIL.EFFECT') }}:</strong>
                                                {{ i18n.t('ADMINCONSOLE.SSL_FAILS.EFFECT.SUMMARY', {
                                                    host: entry.domainIp,
                                                    devices: entry.deviceSummaryText || i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.SCOPE_ALL_DEVICES')
                                                }) }}
                                            </p>

                                            <div v-if="entry.activeTest" class="ssl-active-test-panel">
                                                <div class="ssl-active-test-head">
                                                    <strong>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTIVE_TEST.HEADING') }}</strong>
                                                    <span class="ssl-active-countdown" :data-remaining-ms="String(activeTestRemaining(entry))">{{ activeTestRemainingText(entry) }}</span>
                                                </div>
                                                <p class="settings-muted ssl-active-test-meta">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTIVE_TEST.META', {
                                                    scope: activeTestScopeText(entry)
                                                }) }}</p>
                                                <p v-if="hasNewFailuresDuringTest(entry)" class="settings-warning-text ssl-active-test-new-failures" role="status">
                                                    {{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTIVE_TEST.NEW_FAILURES') }}
                                                </p>
                                                <p v-else-if="hasKeepHintDuringTest(entry)" class="settings-info-text ssl-active-test-keep-hint">
                                                    {{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTIVE_TEST.KEEP_HINT') }}
                                                </p>
                                                <button
                                                    type="button"
                                                    class="eb-button eb-button-danger-outline ssl-temp-revoke"
                                                    :disabled="isBusy('test:' + entry.domainIp)"
                                                    @click="revokeActiveTestForRow(entry)"
                                                >
                                                    {{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.STOP_AND_REVOKE') }}
                                                </button>
                                            </div>

                                            <div class="ssl-domain-detail-actions">
                                                <button
                                                    type="button"
                                                    class="eb-button eb-button-primary ssl-action-test-once"
                                                    :disabled="entry.kind === 'IP' || !!entry.activeTest"
                                                    :title="entry.kind === 'IP'
                                                        ? i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.IP_DISABLED')
                                                        : (entry.activeTest ? i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.ACTIVE_HINT') : undefined)"
                                                    @click="openTestOnce(entry)"
                                                >
                                                    {{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.TEST_ONCE_MINUTES', { minutes: 10 }) }}
                                                </button>
                                                <ActionMenu
                                                    :label="i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.ALLOW_PERMANENT')"
                                                    :menu-id="'ssl-domain-permanent-' + entry._index"
                                                    :items="permanentMenuItems(entry)"
                                                    trigger-class="eb-button-secondary ssl-action-permanent"
                                                    @select="(id) => onDomainMenuSelect(entry, id)"
                                                />
                                                <button
                                                    type="button"
                                                    class="eb-button eb-button-secondary ssl-action-dns"
                                                    :disabled="entry.kind === 'IP'"
                                                    :title="entry.kind === 'IP' ? i18n.t('ADMINCONSOLE.SSL_FAILS.DNS.IP_DISABLED') : undefined"
                                                    @click="openDnsAllow(entry)"
                                                >
                                                    {{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.DNS_ALLOW') }}
                                                </button>
                                                <ActionMenu
                                                    :label="i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.MORE')"
                                                    :menu-id="'ssl-domain-more-' + entry._index"
                                                    :items="moreMenuItems(entry)"
                                                    @select="(id) => onDomainMenuSelect(entry, id)"
                                                />
                                            </div>
                                        </div>
                                    </td>
                                </tr>
                            </template>
                        </tbody>
                    </table>
                </div>
            </template>

            <section v-if="hiddenItems.length > 0" class="settings-ssl-fails-hidden">
                <h4>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.HIDDEN.TITLE', { count: hiddenItems.length }) }}</h4>
                <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.HIDDEN.INTRO') }}</p>
                <ul class="ssl-fails-hidden-list">
                    <li v-for="item in hiddenItems" :key="item.key" class="ssl-hidden-item">
                        <span class="ssl-hidden-label">{{ item.label }}</span>
                        <span class="settings-muted ssl-hidden-kind">({{ item.kindLabel }})</span>
                        <button
                            type="button"
                            class="eb-button eb-button-flat ssl-unhide"
                            :disabled="isBusy('dismiss:' + item.key)"
                            @click="undismissSuggestion(item.key, item.label)"
                        >
                            {{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.UNHIDE') }}
                        </button>
                    </li>
                </ul>
            </section>

            <div v-if="allDomainRows.length > 0 || allAppRows.length > 0 || hiddenItems.length > 0" class="settings-inline-actions">
                <button type="button" class="eb-button eb-button-danger-outline ssl-clear-errors" @click="clearErrors">
                    {{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.CLEAR_ERRORS') }}
                </button>
                <span class="settings-muted ssl-clear-errors-hint">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.CLEAR_ERRORS_HINT') }}</span>
            </div>
        </template>

        <UndoToast
            :toast="undoToast"
            @action="handleUndoToastAction"
            @dismiss="dismissUndoToast"
        />
    </div>
</template>

<style scoped>
.ssl-fails-controls,
.ssl-fails-pager,
.ssl-fails-page-size {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 8px;
    min-width: 0;
}

.ssl-fails-controls {
    gap: 8px 16px;
    margin: 8px 0 10px;
}

.ssl-fails-pager {
    margin-inline-start: auto;
}

.settings-ssl-fails-table-scroll {
    max-height: min(60vh, 520px);
    overflow: auto;
}

.settings-ssl-fails-table-scroll table {
    border-collapse: separate;
    border-spacing: 0;
}

.settings-ssl-fails-table-scroll thead th {
    position: sticky;
    top: 0;
    z-index: 2;
    background: var(--eb-bg-subtle, #f2f4f8);
    box-shadow: inset 0 -1px 0 var(--settings-border);
}
</style>
