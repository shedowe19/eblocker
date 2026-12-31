<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, nextTick, onBeforeUnmount, ref } from 'vue';
import { ApiError } from '../../../shared/api/http';
import { settingsContextKey } from '../../context';
import {
    diagnosticsErrorKey,
    type DiagnosticsProfile,
    type DiagnosticsPreview,
    type DiagnosticsPreviewSnippet,
    type DiagnosticsSection,
    type DiagnosticsWithheldEntry
} from '../../services/system';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

const POLL_INTERVAL_MS = 1000;
const GENERATION_TIMEOUT_MS = 180000;
const COPY_FEEDBACK_MS = 2000;
const REPORT_FILENAME = 'eblocker-diagnostics-report.zip';
const SERVER_DETAIL_GENERATION_FAILED = 'generation_failed';
const PROFILE_IDS: DiagnosticsProfile[] = ['SHORT', 'SUPPORT', 'DETAIL'];
const SECRET_KEY_PATTERN = /secret/i;

type Step = 'profile' | 'generating' | 'preview' | 'done' | 'error';

interface ProfileOption {
    id: DiagnosticsProfile;
    titleKey: string;
    summaryKey: string;
    includedKeys: string[];
    excludedKeys: string[];
}

interface FileRow {
    key: string;
    entryPath: string;
    bytesText: string;
    status: string;
    statusLabel: string;
    redactionsText: string;
    reason: string;
}

const profileOptions: ProfileOption[] = PROFILE_IDS.map((id) => ({
    id,
    titleKey: `ADMINCONSOLE.REPORT.PROFILE.${id}.TITLE`,
    summaryKey: `ADMINCONSOLE.REPORT.PROFILE.${id}.SUMMARY`,
    includedKeys: [
        `ADMINCONSOLE.REPORT.PROFILE.${id}.INCLUDED_1`,
        `ADMINCONSOLE.REPORT.PROFILE.${id}.INCLUDED_2`
    ],
    excludedKeys: [
        `ADMINCONSOLE.REPORT.PROFILE.${id}.EXCLUDED_1`,
        `ADMINCONSOLE.REPORT.PROFILE.${id}.EXCLUDED_2`
    ]
}));

const step = ref<Step>('profile');
const selectedProfile = ref<DiagnosticsProfile>('SHORT');
const detailAcknowledged = ref(false);
const submitting = ref(false);
const cancelling = ref(false);
const generatingProfile = ref<DiagnosticsProfile>('SHORT');
const jobId = ref<string | undefined>(undefined);
const ownsJob = ref(false);
const preview = ref<DiagnosticsPreview | null>(null);
const errorKey = ref<string | undefined>(undefined);
const errorDetail = ref<string | undefined>(undefined);
const downloading = ref(false);
const copied = ref(false);
const previewHeading = ref<HTMLHeadingElement | null>(null);
const errorHeading = ref<HTMLHeadingElement | null>(null);
const doneHeading = ref<HTMLHeadingElement | null>(null);
let statusPoll: ReturnType<typeof setInterval> | undefined;
let generationTimer: ReturnType<typeof setTimeout> | undefined;
let copyTimer: ReturnType<typeof setTimeout> | undefined;
let pollInFlight = false;
let runToken = 0;
let cleanupPromise: Promise<void> | undefined;
let unmounted = false;

const canSubmit = computed(() => !submitting.value
    && !cancelling.value
    && (selectedProfile.value !== 'DETAIL' || detailAcknowledged.value));
const submitLabel = computed(() => selectedProfile.value === 'DETAIL'
    ? i18n.t('ADMINCONSOLE.REPORT.ACTION.CREATE_DETAIL')
    : i18n.t('ADMINCONSOLE.REPORT.ACTION.CREATE'));

const previewProfile = computed<DiagnosticsProfile>(() => {
    const manifestProfile = preview.value?.manifest?.profile;
    if (manifestProfile === 'SHORT' || manifestProfile === 'SUPPORT' || manifestProfile === 'DETAIL') {
        return manifestProfile;
    }
    const responseProfile = preview.value?.profile;
    if (responseProfile === 'SHORT' || responseProfile === 'SUPPORT' || responseProfile === 'DETAIL') {
        return responseProfile;
    }
    return generatingProfile.value;
});
const previewProfileName = computed(() => profileName(previewProfile.value));
const previewScope = computed(() => {
    const scope = preview.value?.manifest?.scope;
    if (typeof scope === 'string' && scope.trim().length > 0) {
        const key = 'ADMINCONSOLE.REPORT.SCOPE.' + scope.toUpperCase();
        return i18n.has(key) ? i18n.t(key) : scope;
    }
    const fallback = previewProfile.value === 'SHORT' ? 'MINIMAL' : previewProfile.value === 'SUPPORT' ? 'EXTENDED' : 'FULL';
    return i18n.t('ADMINCONSOLE.REPORT.SCOPE.' + fallback);
});
const fileSections = computed<DiagnosticsSection[]>(() => preview.value?.manifest?.sections ?? []);
const withheldEntries = computed<DiagnosticsWithheldEntry[]>(() => preview.value?.manifest?.withheld ?? []);
const fileCount = computed(() => {
    const count = preview.value?.fileCount;
    return typeof count === 'number' && Number.isFinite(count) ? count : fileSections.value.length;
});
const formattedSize = computed(() => formatBytes(preview.value?.sizeBytes));
const formattedGeneratedAt = computed(() => formatTimestamp(preview.value?.manifest?.generatedAt));
const shaFull = computed(() => preview.value?.manifest?.manifestSha256 || '');
const shaShort = computed(() => shaFull.value.length > 16 ? shaFull.value.slice(0, 16) + '…' : shaFull.value);

function withheldReasonText(reason: string | undefined): string {
    if (typeof reason !== 'string' || reason.trim().length === 0) {
        return i18n.t('ADMINCONSOLE.REPORT.PREVIEW.NO_REASON');
    }
    const key = 'ADMINCONSOLE.REPORT.WITHHELD_REASON.' + reason.trim().toUpperCase();
    return i18n.has(key) ? i18n.t(key) : reason.trim();
}

const withheldReasonMap = computed(() => {
    const map = new Map<string, string>();
    withheldEntries.value.forEach((entry) => {
        if (entry.entryPath && entry.reason) {
            map.set(entry.entryPath, withheldReasonText(entry.reason));
        }
    });
    return map;
});

const fileRows = computed<FileRow[]>(() => {
    const rows: FileRow[] = [];
    const paths = new Set<string>();
    fileSections.value.forEach((section, index) => {
        const entryPath = section.entryPath || section.id || section.title || '—';
        if (section.entryPath) {
            paths.add(section.entryPath);
        }
        const status = String(section.status || 'UNKNOWN').toUpperCase();
        const withheldReason = section.entryPath ? withheldReasonMap.value.get(section.entryPath) : undefined;
        rows.push({
            key: (section.id || entryPath) + '-' + index,
            entryPath,
            bytesText: formatBytes(section.bytes),
            status,
            statusLabel: statusLabel(status),
            redactionsText: formatRedactionMap(section.redactions),
            reason: withheldReason || (status === 'WITHHELD' ? i18n.t('ADMINCONSOLE.REPORT.PREVIEW.NO_REASON') : '—')
        });
    });
    withheldEntries.value.forEach((entry, index) => {
        const path = entry.entryPath || '';
        if (path && paths.has(path)) {
            return;
        }
        if (path) {
            paths.add(path);
        }
        rows.push({
            key: 'withheld-' + index,
            entryPath: path || '—',
            bytesText: '—',
            status: 'WITHHELD',
            statusLabel: statusLabel('WITHHELD'),
            redactionsText: '—',
            reason: withheldReasonText(entry.reason)
        });
    });
    return rows;
});

const withheldCount = computed(() => {
    if (withheldEntries.value.length > 0) {
        return withheldEntries.value.length;
    }
    return fileSections.value.reduce((sum, section) => {
        const count = section.withheldCount;
        return sum + (typeof count === 'number' && Number.isFinite(count) ? count : 0);
    }, 0);
});

const secretCount = computed(() => countMatchingKeys(preview.value?.manifest?.redactionCounts, SECRET_KEY_PATTERN));
const replacementItems = computed(() => {
    const counts = preview.value?.manifest?.redactionCounts || {};
    return Object.keys(counts)
        .filter((key) => !SECRET_KEY_PATTERN.test(key))
        .map((key) => ({
            key,
            label: redactionLabel(key),
            count: counts[key]
        }))
        .filter((item) => typeof item.count === 'number' && Number.isFinite(item.count) && item.count > 0);
});
const replacedSummary = computed(() => {
    if (replacementItems.value.length === 0) {
        return i18n.t('ADMINCONSOLE.REPORT.PREVIEW.NO_REDACTIONS');
    }
    return replacementItems.value.map((item) => `${item.count} ${item.label}`).join(', ');
});
const snippets = computed<DiagnosticsPreviewSnippet[]>(() => preview.value?.snippets ?? []);
const warnings = computed<string[]>(() => (preview.value?.warnings ?? []).map(localizeServerWarning));
const errorMessageKey = computed(() => errorKey.value || 'ADMINCONSOLE.REPORT.ERROR.UNKNOWN');

function profileName(profile: DiagnosticsProfile): string {
    return i18n.t(`ADMINCONSOLE.REPORT.PROFILE.${profile}.TITLE`);
}

function statusLabel(status: string): string {
    if (!status || status === 'UNKNOWN') {
        return '—';
    }
    const key = 'ADMINCONSOLE.REPORT.STATUS.' + status;
    return i18n.has(key) ? i18n.t(key) : status;
}

function redactionLabel(key: string): string {
    const lower = key.toLowerCase();
    const translationKey = 'ADMINCONSOLE.REPORT.REDACTION_CLASS.' + lower;
    return i18n.has(translationKey) ? i18n.t(translationKey) : key;
}

function formatRedactionMap(redactions: Record<string, number> | undefined): string {
    if (!redactions) {
        return '—';
    }
    const entries = Object.keys(redactions)
        .filter((key) => typeof redactions[key] === 'number' && Number.isFinite(redactions[key]) && redactions[key] > 0)
        .map((key) => `${redactionLabel(key)}: ${redactions[key]}`);
    return entries.length > 0 ? entries.join(', ') : '—';
}

function countMatchingKeys(counts: Record<string, number> | undefined, pattern: RegExp): number {
    if (!counts) {
        return 0;
    }
    return Object.keys(counts).reduce((sum, key) => {
        if (!pattern.test(key)) {
            return sum;
        }
        const value = counts[key];
        return sum + (typeof value === 'number' && Number.isFinite(value) ? value : 0);
    }, 0);
}

function formatBytes(bytes: unknown): string {
    if (typeof bytes !== 'number' || !Number.isFinite(bytes) || bytes < 0) {
        return '—';
    }
    if (bytes < 1024) {
        return `${Math.round(bytes)} B`;
    }
    const units = ['KB', 'MB', 'GB'];
    let value = bytes / 1024;
    let unitIndex = 0;
    while (value >= 1024 && unitIndex < units.length - 1) {
        value /= 1024;
        unitIndex++;
    }
    const rounded = value >= 100 ? String(Math.round(value)) : value.toFixed(1).replace(/\.0$/, '');
    return `${rounded} ${units[unitIndex]}`;
}

function formatTimestamp(value: unknown): string {
    if (typeof value !== 'string' || value.trim().length === 0) {
        return '—';
    }
    const date = new Date(value);
    if (Number.isNaN(date.getTime())) {
        return value;
    }
    try {
        const locale = i18n.locale.value === 'de' ? 'de-DE' : 'en-US';
        return date.toLocaleString(locale, { dateStyle: 'medium', timeStyle: 'medium' });
    } catch (error) {
        return date.toLocaleString();
    }
}

function localizeServerWarning(warning: string): string {
    const text = typeof warning === 'string' ? warning : '';
    if (text === 'DETAIL profile contains raw local diagnostic data. Keep this archive local and do not upload it. '
        + 'Secrets are removed by SecretGuard in every profile.') {
        return i18n.t('ADMINCONSOLE.REPORT.SERVER_WARNING.DETAIL_RAW');
    }
    let match = /^This build withholds (\d+) section\(s\) whose automatic redaction or summarization is pending \(fail-closed\)\. See manifest withheld entries\.$/.exec(text);
    if (match) {
        return i18n.t('ADMINCONSOLE.REPORT.SERVER_WARNING.PENDING_REDACTION', { count: Number(match[1]) });
    }
    match = /^Withheld entries: (\d+) \(pending_redaction=(\d+), unclassified=(\d+), key_material=(\d+), withheld=(\d+)\)\.$/.exec(text);
    if (match) {
        return i18n.t('ADMINCONSOLE.REPORT.SERVER_WARNING.WITHHELD_SUMMARY', {
            count: Number(match[1]),
            pending: Number(match[2]),
            unclassified: Number(match[3]),
            keyMaterial: Number(match[4]),
            withheld: Number(match[5])
        });
    }
    match = /^Unclassified entries included in DETAIL: (\d+)\. Review manifest\.json before sharing\.$/.exec(text);
    if (match) {
        return i18n.t('ADMINCONSOLE.REPORT.SERVER_WARNING.UNCLASSIFIED_DETAIL', { count: Number(match[1]) });
    }
    match = /^SecretGuard: (\d+) secret span\(s\) excluded\.$/.exec(text);
    if (match) {
        return i18n.t('ADMINCONSOLE.REPORT.SERVER_WARNING.SECRETS_EXCLUDED', { count: Number(match[1]) });
    }
    return text;
}

function localizeSnippetTitle(title: string): string {
    if (title === 'Report overview') {
        return i18n.t('ADMINCONSOLE.REPORT.SNIPPET_TITLE.OVERVIEW');
    }
    if (title === 'Manifest excerpt') {
        return i18n.t('ADMINCONSOLE.REPORT.SNIPPET_TITLE.MANIFEST');
    }
    if (title === 'Section status') {
        return i18n.t('ADMINCONSOLE.REPORT.SNIPPET_TITLE.SECTIONS');
    }
    if (title === 'README') {
        return title;
    }
    const match = /^Summary excerpt \((.+)\)$/.exec(title);
    if (match) {
        return i18n.t('ADMINCONSOLE.REPORT.SNIPPET_TITLE.SUMMARY', { entry: match[1] });
    }
    return title;
}

function snippetLabel(snippet: DiagnosticsPreviewSnippet, index: number): string {
    const label = snippet.label !== undefined ? snippet.label : snippet.title;
    if (typeof label === 'string' && label.trim().length > 0) {
        return localizeSnippetTitle(label.trim());
    }
    return i18n.t('ADMINCONSOLE.REPORT.PREVIEW.SNIPPET_LABEL', { index: index + 1 });
}

function snippetText(snippet: DiagnosticsPreviewSnippet): string {
    if (typeof snippet.text === 'string') {
        return snippet.text;
    }
    return typeof snippet.content === 'string' ? snippet.content : '';
}

function onProfileChange(): void {
    if (selectedProfile.value !== 'DETAIL') {
        detailAcknowledged.value = false;
    }
}

function clearCopyTimer(): void {
    if (copyTimer !== undefined) {
        clearTimeout(copyTimer);
        copyTimer = undefined;
    }
}

function clearGenerationTimer(): void {
    if (generationTimer !== undefined) {
        clearTimeout(generationTimer);
        generationTimer = undefined;
    }
}

function stopPolling(): void {
    if (statusPoll !== undefined) {
        clearInterval(statusPoll);
        statusPoll = undefined;
    }
    clearGenerationTimer();
    pollInFlight = false;
}

function clearJobState(): void {
    stopPolling();
    runToken++;
    jobId.value = undefined;
    ownsJob.value = false;
    preview.value = null;
    errorKey.value = undefined;
    errorDetail.value = undefined;
    downloading.value = false;
    copied.value = false;
    clearCopyTimer();
}

function resetToProfileStep(): void {
    clearJobState();
    step.value = 'profile';
    selectedProfile.value = 'SHORT';
    detailAcknowledged.value = false;
    submitting.value = false;
}

function applyJobIdentity(data: { jobId?: string; profile?: DiagnosticsProfile } | undefined): void {
    if (!data) {
        return;
    }
    if (typeof data.jobId === 'string' && data.jobId.length > 0) {
        jobId.value = data.jobId;
    }
    if (data.profile === 'SHORT' || data.profile === 'SUPPORT' || data.profile === 'DETAIL') {
        generatingProfile.value = data.profile;
    }
}

function extractErrorDetail(error: unknown): string | undefined {
    if (error instanceof ApiError) {
        if (typeof error.data === 'string' && error.data.trim().length > 0) {
            return error.data.trim();
        }
        if (error.statusText && error.statusText !== 'timeout') {
            return `${error.status} ${error.statusText}`.trim();
        }
    }
    return undefined;
}

function localizeErrorDetail(detail: string | undefined): string | undefined {
    if (typeof detail !== 'string') {
        return undefined;
    }
    const trimmed = detail.trim();
    if (trimmed.length === 0) {
        return undefined;
    }
    if (trimmed === SERVER_DETAIL_GENERATION_FAILED) {
        return i18n.t('ADMINCONSOLE.REPORT.ERROR.DETAIL_GENERATION_FAILED');
    }
    if (trimmed.startsWith('diagnostics.report.')) {
        return undefined;
    }
    return trimmed;
}

function showError(key: string, error?: unknown, detail?: string): void {
    stopPolling();
    errorKey.value = key;
    errorDetail.value = localizeErrorDetail(detail !== undefined ? detail : extractErrorDetail(error));
    preview.value = null;
    step.value = 'error';
    nextTick(() => errorHeading.value?.focus());
}

function previewOrDownloadErrorKey(error: unknown, fallback: string): string {
    if (error instanceof ApiError) {
        if (error.status === 409) {
            return 'ADMINCONSOLE.REPORT.ERROR.NOT_AVAILABLE';
        }
        if (error.status === 404) {
            return 'ADMINCONSOLE.REPORT.ERROR.NOT_FOUND';
        }
    }
    return diagnosticsErrorKey(error, fallback);
}

async function startReport(): Promise<void> {
    if (!canSubmit.value) {
        return;
    }
    const profile = selectedProfile.value;
    clearJobState();
    const token = runToken;
    submitting.value = true;
    generatingProfile.value = profile;
    step.value = 'generating';
    try {
        const response = await ctx.diagnostics.startReportGeneration(profile);
        if (token !== runToken) {
            // The run was cancelled or the page was left while the POST was in flight.
            // Only clean up when no newer run took over on a still-mounted page.
            const noNewerRun = unmounted || (step.value !== 'generating' && step.value !== 'preview');
            if (response.data && response.data.jobId && !ownsJob.value && noNewerRun) {
                void cancelBackendJob().catch(() => undefined);
            }
            return;
        }
        ownsJob.value = true;
        applyJobIdentity(response.data);
        if (response.data && String(response.data.state || '').toUpperCase() === 'FINISHED') {
            await loadPreview(token);
            return;
        }
        beginPolling(token);
    } catch (error) {
        if (token !== runToken) {
            return;
        }
        const key = diagnosticsErrorKey(error, 'ADMINCONSOLE.REPORT.ERROR.GENERATION_FAILED');
        ctx.notifications.error(key, error);
        showError(key, error);
    } finally {
        if (token === runToken) {
            submitting.value = false;
        }
    }
}

function beginPolling(token: number): void {
    stopPolling();
    generationTimer = setTimeout(() => {
        generationTimer = undefined;
        handleGenerationTimeout(token);
    }, GENERATION_TIMEOUT_MS);
    statusPoll = setInterval(() => {
        void pollStatus(token);
    }, POLL_INTERVAL_MS);
}

function handleGenerationTimeout(token: number): void {
    if (token !== runToken || step.value !== 'generating') {
        return;
    }
    stopPolling();
    runToken++;
    preview.value = null;
    errorKey.value = 'ADMINCONSOLE.REPORT.ERROR.TIMEOUT';
    errorDetail.value = undefined;
    step.value = 'error';
    nextTick(() => errorHeading.value?.focus());
    ctx.notifications.error('ADMINCONSOLE.REPORT.ERROR.TIMEOUT');
    if (!ownsJob.value) {
        return;
    }
    cancelBackendJob().then(() => {
        if (errorKey.value === 'ADMINCONSOLE.REPORT.ERROR.TIMEOUT') {
            ownsJob.value = false;
            jobId.value = undefined;
        }
    }).catch((error) => {
        if (errorKey.value === 'ADMINCONSOLE.REPORT.ERROR.TIMEOUT') {
            errorKey.value = 'ADMINCONSOLE.REPORT.ERROR.TIMEOUT_CANCEL_FAILED';
            ctx.notifications.error('ADMINCONSOLE.REPORT.ERROR.CANCEL_FAILED', error);
        }
    });
}

async function pollStatus(token: number): Promise<void> {
    if (pollInFlight || token !== runToken || step.value !== 'generating') {
        return;
    }
    pollInFlight = true;
    try {
        const response = await ctx.diagnostics.getReportStatus();
        if (token !== runToken) {
            return;
        }
        const status = response.data;
        applyJobIdentity(status);
        const state = String(status.state || '').toUpperCase();
        switch (state) {
            case 'PENDING':
            case 'RUNNING':
                return;
            case 'FINISHED':
                stopPolling();
                await loadPreview(token);
                return;
            case 'NOT_STARTED':
            case 'NOT_RUNNING':
                stopPolling();
                showError('ADMINCONSOLE.REPORT.ERROR.NOT_FOUND', undefined, status.error);
                return;
            case 'FAILED':
            case 'ERROR':
                stopPolling();
                showError('ADMINCONSOLE.REPORT.ERROR.GENERATION_FAILED', undefined, status.error);
                return;
            case 'CANCELLED':
                stopPolling();
                showError('ADMINCONSOLE.REPORT.ERROR.CANCELLED', undefined, status.error);
                return;
            case 'EXPIRED':
                stopPolling();
                showError('ADMINCONSOLE.REPORT.ERROR.EXPIRED', undefined, status.error);
                return;
            default:
                stopPolling();
                ctx.logger.error('Unexpected diagnostics report status: ' + state);
                showError('ADMINCONSOLE.REPORT.ERROR.GENERATION_FAILED', undefined, status.error);
        }
    } catch (error) {
        if (token !== runToken) {
            return;
        }
        stopPolling();
        const key = diagnosticsErrorKey(error, 'ADMINCONSOLE.REPORT.ERROR.GENERATION_FAILED');
        ctx.notifications.error(key, error);
        showError(key, error);
    } finally {
        if (token === runToken) {
            pollInFlight = false;
        }
    }
}

async function loadPreview(token: number): Promise<void> {
    try {
        const response = await ctx.diagnostics.getPreview();
        if (token !== runToken) {
            return;
        }
        const data = response.data;
        if (!data || typeof data !== 'object') {
            throw new Error('invalid preview response');
        }
        preview.value = data;
        applyJobIdentity(data);
        ownsJob.value = true;
        step.value = 'preview';
        await nextTick();
        if (token === runToken) {
            previewHeading.value?.focus();
        }
    } catch (error) {
        if (token !== runToken) {
            return;
        }
        const key = previewOrDownloadErrorKey(error, 'ADMINCONSOLE.REPORT.ERROR.PREVIEW_FAILED');
        ctx.notifications.error(key, error);
        showError(key, error);
    }
}

function cancelBackendJob(): Promise<void> {
    if (cleanupPromise) {
        return cleanupPromise;
    }
    cancelling.value = true;
    const promise = ctx.diagnostics.cancelReport()
        .then(() => undefined)
        .catch((error) => {
            ctx.logger.warn('Error cancelling diagnostics report', error);
            throw error;
        })
        .finally(() => {
            cleanupPromise = undefined;
            cancelling.value = false;
        });
    cleanupPromise = promise;
    return promise;
}

async function cancelAndReset(): Promise<void> {
    if (cancelling.value) {
        return;
    }
    const shouldCancel = ownsJob.value || step.value === 'generating' || step.value === 'preview';
    resetToProfileStep();
    if (!shouldCancel) {
        return;
    }
    try {
        await cancelBackendJob();
    } catch (error) {
        ctx.notifications.error('ADMINCONSOLE.REPORT.ERROR.CANCEL_FAILED', error);
    }
}

function restart(): void {
    void cancelAndReset();
}

function requestDownload(): void {
    if (!preview.value || downloading.value || cancelling.value) {
        return;
    }
    downloading.value = true;
    const token = runToken;
    ctx.dialogService.confirm({
        titleKey: 'ADMINCONSOLE.REPORT.PREVIEW.DOWNLOAD_CONFIRM_TITLE',
        textKey: 'ADMINCONSOLE.REPORT.PREVIEW.DOWNLOAD_CONFIRM_TEXT',
        okKey: 'ADMINCONSOLE.REPORT.PREVIEW.DOWNLOAD_CONFIRM_OK',
        cancelKey: 'ADMINCONSOLE.REPORT.ACTION.CANCEL'
    }).then(() => {
        if (token !== runToken) {
            return;
        }
        return performDownload(token);
    }).catch(() => {
        if (token === runToken) {
            downloading.value = false;
        }
    });
}

async function performDownload(token: number): Promise<void> {
    const currentPreview = preview.value;
    if (!currentPreview) {
        downloading.value = false;
        return;
    }
    const currentJobId = currentPreview.jobId || jobId.value;
    if (!currentJobId) {
        const key = 'ADMINCONSOLE.REPORT.ERROR.NOT_AVAILABLE';
        ctx.notifications.error(key);
        showError(key);
        return;
    }
    downloading.value = true;
    try {
        await ctx.diagnostics.downloadReport(currentJobId, REPORT_FILENAME);
        if (token !== runToken) {
            return;
        }
        clearJobState();
        step.value = 'done';
        await nextTick();
        doneHeading.value?.focus();
    } catch (error) {
        if (token !== runToken) {
            return;
        }
        const key = previewOrDownloadErrorKey(error, 'ADMINCONSOLE.REPORT.ERROR.DOWNLOAD_FAILED');
        ctx.notifications.error(key, error);
        showError(key, error);
    } finally {
        if (token === runToken) {
            downloading.value = false;
        }
    }
}

function fallbackCopy(text: string): boolean {
    if (typeof document === 'undefined') {
        return false;
    }
    const area = document.createElement('textarea');
    area.value = text;
    area.setAttribute('readonly', '');
    area.style.position = 'fixed';
    area.style.opacity = '0';
    document.body.appendChild(area);
    area.select();
    try {
        return typeof document.execCommand === 'function' && document.execCommand('copy');
    } catch (error) {
        return false;
    } finally {
        document.body.removeChild(area);
    }
}

async function copySha(): Promise<void> {
    const sha = shaFull.value;
    if (!sha) {
        return;
    }
    let success = false;
    try {
        if (typeof navigator !== 'undefined' && navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
            await navigator.clipboard.writeText(sha);
            success = true;
        }
    } catch (error) {
        success = false;
    }
    if (!success) {
        success = fallbackCopy(sha);
    }
    if (!success) {
        ctx.logger.warn('Could not copy manifest SHA-256 to clipboard');
        return;
    }
    copied.value = true;
    clearCopyTimer();
    copyTimer = setTimeout(() => {
        copied.value = false;
        copyTimer = undefined;
    }, COPY_FEEDBACK_MS);
}

onBeforeUnmount(() => {
    unmounted = true;
    stopPolling();
    clearCopyTimer();
    const shouldCancel = ownsJob.value || step.value === 'generating' || step.value === 'preview';
    runToken++;
    jobId.value = undefined;
    ownsJob.value = false;
    preview.value = null;
    if (shouldCancel) {
        cancelBackendJob().catch((error) => {
            ctx.logger.warn('Error cancelling diagnostics report on leave', error);
        });
    }
});
</script>

<template>
    <div class="settings-child-view settings-narrow-view diag-report-page">
        <HelpIcon template="app/components/system/diagnostics/help-diagnostics.template.html" />
        <div class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.REPORT.LABEL') }}</h3>
            <p>
                {{ i18n.t('ADMINCONSOLE.REPORT.EXPLAIN_PART1') }}
                <a class="settings-orange-link" :href="i18n.t('ADMINCONSOLE.REPORT.FORUM_HREF')" target="_blank" rel="noopener noreferrer">
                    {{ i18n.t('ADMINCONSOLE.REPORT.FORUM') }}
                </a>.
            </p>
            <p>{{ i18n.t('ADMINCONSOLE.REPORT.EXPLAIN_PART2') }}</p>

            <div v-if="step === 'profile'" class="diag-step diag-profile-step">
                <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.REPORT.PROFILE_STEP.HINT') }}</p>
                <p v-if="cancelling" class="settings-info-text diag-cancelling-status" role="status" aria-live="polite">
                    {{ i18n.t('ADMINCONSOLE.REPORT.PROFILE_STEP.CANCELLING') }}
                </p>
                <fieldset class="diag-profile-options">
                    <legend>{{ i18n.t('ADMINCONSOLE.REPORT.PROFILE_STEP.LEGEND') }}</legend>
                    <label
                        v-for="option in profileOptions"
                        :key="option.id"
                        class="diag-profile-card"
                        :class="{ selected: selectedProfile === option.id }"
                        :data-profile="option.id"
                    >
                        <input
                            v-model="selectedProfile"
                            type="radio"
                            name="diagnostics-profile"
                            :value="option.id"
                            :disabled="submitting || cancelling"
                            @change="onProfileChange"
                        >
                        <span class="diag-profile-body">
                            <span class="diag-profile-heading">
                                <span class="diag-profile-title">{{ i18n.t(option.titleKey) }}</span>
                                <span v-if="option.id === 'SHORT'" class="diag-profile-badge">
                                    {{ i18n.t('ADMINCONSOLE.REPORT.PROFILE.DEFAULT_BADGE') }}
                                </span>
                            </span>
                            <span class="diag-profile-summary">{{ i18n.t(option.summaryKey) }}</span>
                            <span class="diag-profile-scope">
                                <span class="diag-profile-scope-col">
                                    <span class="diag-profile-scope-title">{{ i18n.t('ADMINCONSOLE.REPORT.PROFILE_STEP.INCLUDED') }}</span>
                                    <span class="diag-profile-scope-list">
                                        <span v-for="key in option.includedKeys" :key="key" class="diag-profile-scope-item">{{ i18n.t(key) }}</span>
                                    </span>
                                </span>
                                <span class="diag-profile-scope-col">
                                    <span class="diag-profile-scope-title">{{ i18n.t('ADMINCONSOLE.REPORT.PROFILE_STEP.EXCLUDED') }}</span>
                                    <span class="diag-profile-scope-list">
                                        <span v-for="key in option.excludedKeys" :key="key" class="diag-profile-scope-item">{{ i18n.t(key) }}</span>
                                    </span>
                                </span>
                            </span>
                        </span>
                    </label>
                </fieldset>

                <div v-if="selectedProfile === 'DETAIL'" class="settings-warning-banner diag-detail-warning" role="alert">
                    <p>{{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.DETAIL_ALERT') }}</p>
                </div>
                <label v-if="selectedProfile === 'DETAIL'" class="settings-checkbox diag-detail-ack">
                    <input
                        v-model="detailAcknowledged"
                        type="checkbox"
                        data-testid="diag-detail-ack"
                        :disabled="submitting || cancelling"
                    >
                    <span>{{ i18n.t('ADMINCONSOLE.REPORT.PROFILE_STEP.ACK_DETAIL') }}</span>
                </label>

                <div class="settings-inline-actions diag-actions">
                    <button
                        type="button"
                        class="eb-button eb-button-primary"
                        data-testid="diag-create"
                        :disabled="!canSubmit"
                        @click="startReport"
                    >
                        {{ submitLabel }}
                    </button>
                </div>
            </div>

            <div v-else-if="step === 'generating'" class="diag-step diag-generating-step">
                <h4>{{ i18n.t('ADMINCONSOLE.REPORT.GENERATING.TITLE') }}</h4>
                <p class="diag-generating-status" role="status" aria-live="polite">
                    <span class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                    <span>{{ i18n.t('ADMINCONSOLE.REPORT.GENERATING.PROGRESS', { profile: profileName(generatingProfile) }) }}</span>
                </p>
                <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.REPORT.GENERATING.HINT') }}</p>
                <div class="settings-inline-actions diag-actions">
                    <button
                        type="button"
                        class="eb-button eb-button-secondary"
                        data-testid="diag-cancel"
                        :disabled="submitting || cancelling"
                        @click="cancelAndReset"
                    >
                        {{ i18n.t('ADMINCONSOLE.REPORT.ACTION.CANCEL') }}
                    </button>
                </div>
            </div>

            <div v-else-if="step === 'preview' && preview" class="diag-step diag-preview-step">
                <h3 ref="previewHeading" tabindex="-1" class="diag-preview-heading" data-testid="diag-preview-heading">
                    {{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.HEADING', { profile: previewProfileName }) }}
                </h3>

                <dl class="diag-preview-meta">
                    <div class="diag-meta-item">
                        <dt>{{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.PROFILE') }}</dt>
                        <dd>{{ previewProfileName }}</dd>
                    </div>
                    <div class="diag-meta-item">
                        <dt>{{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.SCOPE') }}</dt>
                        <dd>{{ previewScope }}</dd>
                    </div>
                    <div class="diag-meta-item">
                        <dt>{{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.SIZE') }}</dt>
                        <dd>{{ formattedSize }}</dd>
                    </div>
                    <div class="diag-meta-item">
                        <dt>{{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.ENTRIES') }}</dt>
                        <dd>{{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.FILES', { count: fileCount }) }}</dd>
                    </div>
                    <div class="diag-meta-item">
                        <dt>{{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.GENERATED') }}</dt>
                        <dd>{{ formattedGeneratedAt }}</dd>
                    </div>
                    <div class="diag-meta-item diag-meta-item-wide">
                        <dt>{{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.MANIFEST_SHA') }}</dt>
                        <dd>
                            <code class="diag-sha" :title="shaFull">{{ shaShort || '—' }}</code>
                            <button
                                v-if="shaFull"
                                type="button"
                                class="settings-link-button diag-copy-sha"
                                data-testid="diag-copy-sha"
                                :aria-label="i18n.t('ADMINCONSOLE.REPORT.PREVIEW.COPY_SHA_ARIA')"
                                @click="copySha"
                            >
                                {{ copied ? i18n.t('ADMINCONSOLE.REPORT.ACTION.COPIED') : i18n.t('ADMINCONSOLE.REPORT.ACTION.COPY_SHA') }}
                            </button>
                            <span class="sr-only" role="status" aria-live="polite">
                                {{ copied ? i18n.t('ADMINCONSOLE.REPORT.ACTION.COPIED') : '' }}
                            </span>
                        </dd>
                    </div>
                </dl>

                <div v-if="previewProfile === 'DETAIL'" class="settings-warning-banner diag-detail-warning" role="alert">
                    <p>
                        {{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.DETAIL_ALERT') }}
                        {{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.SECRETS_EXCLUDED', { count: secretCount }) }}
                    </p>
                </div>

                <section class="diag-section" aria-labelledby="diag-redaction-title">
                    <h4 id="diag-redaction-title">{{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.REDACTION_TITLE') }}</h4>
                    <p class="diag-redaction-summary" data-testid="diag-redaction-summary">
                        <span>{{ replacedSummary }}</span>
                        <span>{{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.WITHHELD_COUNT', { count: withheldCount }) }}</span>
                        <span>{{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.SECRETS_FOUND', { count: secretCount }) }}</span>
                    </p>
                </section>

                <section class="diag-section" aria-labelledby="diag-files-title">
                    <h4 id="diag-files-title">{{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.SECTIONS_TITLE', { count: fileRows.length }) }}</h4>
                    <div class="settings-table-scroll diag-table-scroll">
                        <table class="settings-table diag-file-table">
                            <caption>{{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.TABLE_CAPTION', { count: fileRows.length }) }}</caption>
                            <thead>
                                <tr>
                                    <th scope="col">{{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.COL_PATH') }}</th>
                                    <th scope="col">{{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.COL_SIZE') }}</th>
                                    <th scope="col">{{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.COL_STATUS') }}</th>
                                    <th scope="col">{{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.COL_REDACTIONS') }}</th>
                                    <th scope="col">{{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.COL_REASON') }}</th>
                                </tr>
                            </thead>
                            <tbody>
                                <tr v-for="row in fileRows" :key="row.key" :data-status="row.status">
                                    <td class="diag-cell-path">{{ row.entryPath }}</td>
                                    <td class="diag-cell-size">{{ row.bytesText }}</td>
                                    <td>
                                        <span class="diag-status" :class="'diag-status-' + row.status.toLowerCase()">{{ row.statusLabel }}</span>
                                    </td>
                                    <td class="diag-cell-redactions">{{ row.redactionsText }}</td>
                                    <td class="diag-cell-reason">{{ row.reason }}</td>
                                </tr>
                                <tr v-if="fileRows.length === 0">
                                    <td colspan="5" class="settings-empty">{{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.NO_FILES') }}</td>
                                </tr>
                            </tbody>
                        </table>
                    </div>
                </section>

                <section class="diag-section" aria-labelledby="diag-snippets-title">
                    <h4 id="diag-snippets-title">{{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.SNIPPETS_TITLE') }}</h4>
                    <p v-if="snippets.length === 0" class="settings-info-text">{{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.NO_SNIPPETS') }}</p>
                    <figure v-for="(snippet, index) in snippets" :key="index" class="diag-snippet">
                        <figcaption>{{ snippetLabel(snippet, index) }}</figcaption>
                        <pre tabindex="0" :aria-label="snippetLabel(snippet, index)">{{ snippetText(snippet) }}</pre>
                    </figure>
                </section>

                <section v-if="warnings.length > 0" class="diag-section diag-warnings" aria-labelledby="diag-warnings-title">
                    <h4 id="diag-warnings-title">{{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.WARNINGS_TITLE') }}</h4>
                    <ul>
                        <li v-for="(warning, index) in warnings" :key="index">{{ warning }}</li>
                    </ul>
                </section>

                <p class="settings-info-text diag-download-hint">{{ i18n.t('ADMINCONSOLE.REPORT.PREVIEW.DOWNLOAD_HINT') }}</p>
                <div class="settings-inline-actions diag-actions">
                    <button
                        type="button"
                        class="eb-button eb-button-secondary"
                        data-testid="diag-cancel"
                        :disabled="downloading || cancelling"
                        @click="cancelAndReset"
                    >
                        {{ i18n.t('ADMINCONSOLE.REPORT.ACTION.CANCEL') }}
                    </button>
                    <button
                        type="button"
                        class="eb-button eb-button-primary"
                        data-testid="diag-download"
                        :disabled="downloading || cancelling"
                        @click="requestDownload"
                    >
                        {{ i18n.t('ADMINCONSOLE.REPORT.ACTION.DOWNLOAD_ZIP') }}
                    </button>
                </div>
            </div>

            <div v-else-if="step === 'done'" class="diag-step diag-done-step">
                <h3 ref="doneHeading" tabindex="-1">{{ i18n.t('ADMINCONSOLE.REPORT.DONE.TITLE') }}</h3>
                <p role="status" aria-live="polite">{{ i18n.t('ADMINCONSOLE.REPORT.DONE.TEXT') }}</p>
                <div class="settings-inline-actions diag-actions">
                    <button
                        type="button"
                        class="eb-button eb-button-primary"
                        data-testid="diag-restart"
                        @click="restart"
                    >
                        {{ i18n.t('ADMINCONSOLE.REPORT.DONE.ACTION_RESTART') }}
                    </button>
                </div>
            </div>

            <div v-else-if="step === 'error'" class="diag-step diag-error-step">
                <h3 ref="errorHeading" tabindex="-1">{{ i18n.t('ADMINCONSOLE.REPORT.ERROR.TITLE') }}</h3>
                <div class="settings-field-error diag-error-box" role="alert">
                    <p>{{ i18n.t(errorMessageKey) }}</p>
                    <p v-if="errorDetail" class="diag-error-detail">{{ errorDetail }}</p>
                </div>
                <div class="settings-inline-actions diag-actions">
                    <button
                        type="button"
                        class="eb-button eb-button-primary"
                        data-testid="diag-restart"
                        :disabled="cancelling"
                        @click="restart"
                    >
                        {{ i18n.t('ADMINCONSOLE.REPORT.ACTION.RESTART') }}
                    </button>
                </div>
            </div>
        </div>
    </div>
</template>

<style scoped>
.diag-step {
    display: flex;
    flex-direction: column;
    gap: 12px;
    margin-top: 12px;
    min-width: 0;
}

.diag-profile-options {
    display: flex;
    flex-direction: column;
    gap: 12px;
    min-width: 0;
    margin: 0;
    padding: 0;
    border: 0;
}

.diag-profile-options legend {
    margin-bottom: 8px;
    padding: 0;
    font-weight: 600;
}

.diag-profile-card {
    display: flex;
    align-items: flex-start;
    gap: 12px;
    min-width: 0;
    padding: 14px 16px;
    border: 1px solid var(--settings-border, rgba(31, 35, 40, 0.16));
    border-radius: 4px;
    background: var(--eb-bg-subtle, #f8f9fb);
    cursor: pointer;
}

.diag-profile-card.selected {
    border-color: var(--settings-orange);
    box-shadow: 0 0 0 1px var(--settings-orange);
}

.diag-profile-card input[type="radio"] {
    flex: 0 0 auto;
    width: 18px;
    height: 18px;
    margin-top: 2px;
    accent-color: var(--settings-orange);
}

.diag-profile-body {
    display: flex;
    flex: 1 1 auto;
    flex-direction: column;
    gap: 6px;
    min-width: 0;
}

.diag-profile-heading {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 8px;
}

.diag-profile-title {
    font-weight: 600;
}

.diag-profile-badge {
    padding: 2px 7px;
    border: 1px solid var(--settings-border, rgba(31, 35, 40, 0.2));
    border-radius: 999px;
    background: var(--settings-surface);
    color: var(--eb-text-secondary, #57606a);
    font-size: 0.72rem;
    font-weight: 600;
    text-transform: uppercase;
    letter-spacing: 0.03em;
}

.diag-profile-summary {
    color: var(--eb-text-secondary, #57606a);
    font-size: 0.9rem;
}

.diag-profile-scope {
    display: grid;
    grid-template-columns: 1fr 1fr;
    gap: 8px 20px;
    margin-top: 2px;
}

.diag-profile-scope-col {
    display: flex;
    flex-direction: column;
    gap: 2px;
    min-width: 0;
}

.diag-profile-scope-title {
    font-size: 0.8rem;
    font-weight: 600;
    color: var(--eb-text-secondary, #57606a);
}

.diag-profile-scope-list {
    display: flex;
    flex-direction: column;
    gap: 2px;
    margin: 2px 0 0;
    padding-left: 16px;
    font-size: 0.86rem;
}

.diag-profile-scope-item {
    position: relative;
    display: block;
    overflow-wrap: anywhere;
}

.diag-profile-scope-item::before {
    content: "•";
    position: absolute;
    left: -14px;
    color: var(--eb-text-secondary, #57606a);
}

.diag-detail-warning {
    margin-top: 4px;
}

.diag-detail-warning p {
    margin: 0;
}

.diag-detail-ack {
    align-items: center;
    font-weight: 600;
}

.diag-detail-ack input {
    width: 18px;
    height: 18px;
}

.diag-actions {
    margin-top: 4px;
}

.diag-generating-status {
    display: flex;
    align-items: center;
    gap: 10px;
    margin: 0;
    min-width: 0;
    overflow-wrap: anywhere;
}

.diag-preview-heading {
    margin: 0;
    outline: none;
}

.diag-preview-heading:focus-visible {
    outline: 2px solid var(--settings-orange);
    outline-offset: 2px;
}

.diag-preview-meta {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
    gap: 10px 20px;
    margin: 0;
}

.diag-meta-item {
    display: flex;
    flex-direction: column;
    gap: 2px;
    min-width: 0;
}

.diag-meta-item-wide {
    grid-column: 1 / -1;
}

.diag-meta-item dt {
    color: var(--eb-text-secondary, #57606a);
    font-size: 0.78rem;
    font-weight: 600;
    text-transform: uppercase;
    letter-spacing: 0.03em;
}

.diag-meta-item dd {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 8px;
    margin: 0;
    min-width: 0;
    overflow-wrap: anywhere;
}

.diag-sha {
    padding: 2px 6px;
    border-radius: 3px;
    background: var(--eb-bg-subtle, #f2f4f8);
    font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
    font-size: 0.85rem;
    overflow-wrap: anywhere;
}

.diag-section {
    display: flex;
    flex-direction: column;
    gap: 6px;
    min-width: 0;
}

.diag-section h4 {
    margin: 8px 0 0;
}

.diag-redaction-summary {
    display: flex;
    flex-wrap: wrap;
    gap: 4px 16px;
    margin: 0;
    overflow-wrap: anywhere;
}

.diag-table-scroll {
    max-width: 100%;
    min-width: 0;
}

.diag-file-table {
    width: 100%;
}

.diag-file-table caption {
    padding: 8px 10px;
    color: var(--eb-text-primary, #1f2328);
    font-weight: 600;
    text-align: left;
}

.diag-file-table th,
.diag-file-table td {
    padding: 8px 10px;
    vertical-align: top;
    overflow-wrap: anywhere;
    word-break: break-word;
}

.diag-cell-path,
.diag-cell-redactions,
.diag-cell-reason {
    overflow-wrap: anywhere;
}

.diag-cell-size {
    white-space: nowrap;
}

.diag-status {
    font-weight: 600;
}

.diag-snippet {
    margin: 0;
    min-width: 0;
}

.diag-snippet figcaption {
    margin-bottom: 4px;
    color: var(--eb-text-secondary, #57606a);
    font-size: 0.82rem;
    font-weight: 600;
}

.diag-snippet pre {
    max-width: 100%;
    margin: 0;
    padding: 10px 12px;
    overflow-x: auto;
    border: 1px solid var(--settings-border, rgba(31, 35, 40, 0.16));
    border-radius: 3px;
    background: var(--eb-bg-subtle, #f2f4f8);
    color: var(--eb-text-primary, #1f2328);
    font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
    font-size: 0.82rem;
    line-height: 1.4;
    white-space: pre-wrap;
    overflow-wrap: anywhere;
}

.diag-warnings ul {
    margin: 0;
    padding-left: 18px;
}

.diag-download-hint {
    margin: 0;
}

.diag-error-box {
    display: flex;
    flex-direction: column;
    gap: 4px;
}

.diag-error-box p {
    margin: 0;
}

.diag-done-step h3 {
    margin: 0;
}

@media (max-width: 599px) {
    .diag-profile-scope {
        grid-template-columns: 1fr;
    }

    .diag-profile-card {
        padding: 12px;
    }

    .diag-profile-card input[type="radio"],
    .diag-detail-ack input {
        width: 20px;
        height: 20px;
    }

    .diag-actions .eb-button {
        flex: 1 1 auto;
        justify-content: center;
        min-height: 44px;
    }

    .diag-copy-sha {
        align-items: center;
        min-height: 44px;
        padding: 8px 6px;
    }

    .diag-file-table th,
    .diag-file-table td {
        padding: 6px 6px;
        font-size: 0.8rem;
    }
}

@media (pointer: coarse) {
    .diag-actions .eb-button {
        min-height: 44px;
    }

    .diag-copy-sha {
        align-items: center;
        min-height: 44px;
        padding: 8px 6px;
    }
}
</style>
