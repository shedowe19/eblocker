<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import {
    auditActionKey,
    formatRemainingTime,
    normalizeSslExceptionsOverview,
    sslErrorCode,
    sslExceptionErrorText,
    type SslExceptionAuditEntry,
    type SslExceptionsOverview,
    type SslExactException,
    type SslTempException
} from '../../services/sslExceptions';
import { formatLocaleDate } from '../../services/utils';
import SslDistinctionCallout from '../SslDistinctionCallout.vue';
import UndoToast, { type UndoToastData } from '../UndoToast.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

const overview = ref<SslExceptionsOverview>(normalizeSslExceptionsOverview({}));
const loading = ref(false);
const loaded = ref(false);
const loadError = ref('');
const actionError = ref('');
const actionErrorRetry = ref<(() => Promise<void> | void) | null>(null);
const pageNotice = ref('');
const highlightedHost = ref('');
const undoToast = ref<UndoToastData | null>(null);
const latestUndoId = ref<string | null>(null);
const busy = ref<Record<string, boolean>>({});
const devicesById = ref<Record<string, string>>({});
const nowMs = ref(Date.now());
let overviewSeq = 0;
let deviceSeq = 0;
let tickTimer: ReturnType<typeof setInterval> | undefined;
let toastCounter = 0;
const handledExpiry = new Set<string>();

function deviceName(id: string): string {
    return devicesById.value[id] || id;
}

function formatDeviceList(scope: string, deviceIds: string[]): string {
    if (scope === 'ALL_DEVICES') {
        return i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.ALL_DEVICES');
    }
    if (!deviceIds || deviceIds.length === 0) {
        return i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.ALL_DEVICES');
    }
    return deviceIds.map(deviceName).join(', ');
}

function formatTime(ms: number | undefined | null): string {
    if (!ms) {
        return '—';
    }
    return formatLocaleDate(ms, 'ADMINCONSOLE.SSL_FAILS.DATE_TIME_FORMAT', i18n);
}

function remainingMs(temp: SslTempException): number {
    if (!temp.expiresAt) {
        return 0;
    }
    return temp.expiresAt - nowMs.value;
}

function remainingText(temp: SslTempException): string {
    const remaining = remainingMs(temp);
    if (temp.state !== 'ACTIVE' || remaining <= 0) {
        return i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.REMAINING_EXPIRED');
    }
    return formatRemainingTime(remaining);
}

const activeTempExceptions = computed(() => overview.value.tempExceptions
    .filter((entry) => entry.state === 'ACTIVE' || !entry.state)
    .slice()
    .sort((a, b) => (a.expiresAt || 0) - (b.expiresAt || 0)));
const exactExceptions = computed(() => overview.value.exactExceptions
    .filter((entry) => entry.enabled !== false)
    .slice()
    .sort((a, b) => String(a.host).localeCompare(String(b.host))));
const auditEntries = computed(() => overview.value.audit.slice(0, 50));
const hasAnyContent = computed(() => activeTempExceptions.value.length > 0 || exactExceptions.value.length > 0 || auditEntries.value.length > 0);

function isUndoable(entry: SslExceptionAuditEntry): boolean {
    if (entry.undone) {
        return false;
    }
    if (entry.action === 'RECORDING_DISABLED') {
        return false;
    }
    if (entry.expiresAt !== undefined && entry.expiresAt !== null && entry.expiresAt <= nowMs.value) {
        return false;
    }
    return true;
}

function isHighlighted(type: 'temp' | 'exact' | 'audit', host?: string | null): boolean {
    return highlightedHost.value !== '' && !!host && host === highlightedHost.value;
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

function showUndoToast(auditId: string | null, messageKey: string = 'ADMINCONSOLE.SSL_FAILS.TOAST.SAVED'): void {
    if (!auditId) {
        latestUndoId.value = null;
        undoToast.value = null;
        return;
    }
    latestUndoId.value = auditId;
    undoToast.value = {
        id: ++toastCounter,
        message: i18n.t(messageKey),
        actionLabel: i18n.t('ADMINCONSOLE.SSL_FAILS.TOAST.UNDO')
    };
}

function clearUndo(): void {
    undoToast.value = null;
    latestUndoId.value = null;
}

function setActionError(message: string, retry?: () => Promise<void> | void): void {
    actionError.value = message;
    actionErrorRetry.value = retry || null;
}

function clearActionError(): void {
    actionError.value = '';
    actionErrorRetry.value = null;
}

async function retryLastError(): Promise<void> {
    const retry = actionErrorRetry.value;
    clearActionError();
    if (retry) {
        await retry();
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
        const map: Record<string, string> = {};
        (response.data || []).forEach((device: Record<string, unknown>) => {
            if (device && device.id !== undefined && device.id !== null) {
                map[String(device.id)] = String(device.name || device.displayName || device.id);
            }
        });
        devicesById.value = map;
    } catch (error) {
        // Device names are a display enhancement; the page still works with raw ids.
        ctx.logger?.error?.('Could not load devices for SSL exceptions', error);
    }
}

async function loadOverview(options: { silent?: boolean } = {}): Promise<boolean> {
    const seq = ++overviewSeq;
    if (!options.silent) {
        loading.value = true;
    }
    loadError.value = '';
    try {
        const result = await ctx.sslExceptions.getOverview();
        if (seq !== overviewSeq) {
            return false;
        }
        overview.value = result;
        loaded.value = true;
        result.tempExceptions.forEach((entry) => handledExpiry.delete(entry.id));
        return true;
    } catch (error) {
        if (seq !== overviewSeq) {
            return false;
        }
        loadError.value = sslExceptionErrorText(i18n, error, 'ADMINCONSOLE.SSL_FAILS.ERROR.LOAD_FAILED');
        return false;
    } finally {
        if (seq === overviewSeq) {
            loading.value = false;
        }
    }
}

async function reloadAll(): Promise<void> {
    await Promise.all([loadOverview(), loadDevices()]);
}

function refreshHighlight(): void {
    const current = ctx.router?.current?.value;
    const query = current?.query as Record<string, string> | undefined;
    const paramsQuery = current?.params?.query as Record<string, string> | undefined;
    const param = current?.params?.param as Record<string, unknown> | undefined;
    const host = (paramsQuery && typeof paramsQuery.host === 'string' ? paramsQuery.host : undefined)
        || (query && typeof query.host === 'string' ? query.host : undefined)
        || (param && typeof param.highlightHost === 'string' ? param.highlightHost : '');
    highlightedHost.value = host;
}

function tick(): void {
    nowMs.value = Date.now();
    let expired = false;
    overview.value.tempExceptions.forEach((entry) => {
        if (entry.state === 'ACTIVE' && entry.expiresAt && entry.expiresAt <= nowMs.value && !handledExpiry.has(entry.id)) {
            handledExpiry.add(entry.id);
            expired = true;
        }
    });
    if (expired) {
        pageNotice.value = i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.EXPIRED_NOTICE');
        void loadOverview({ silent: true });
    }
}

function snapshotAuditIds(): Set<string> {
    return new Set(overview.value.audit.map((entry) => entry.id));
}

function findNewMatchingAudit(action: string, targetId: string, knownAuditIds: Set<string>): string | null {
    const found = overview.value.audit.find((entry) => entry.action === action
        && entry.targetId === targetId
        && !entry.undone
        && !knownAuditIds.has(entry.id));
    return found ? found.id : null;
}

async function revokeTemp(temp: SslTempException): Promise<void> {
    const key = 'temp:' + temp.id;
    if (isBusy(key)) {
        return;
    }
    setBusy(key, true);
    clearActionError();
    clearUndo();
    const knownAuditIds = snapshotAuditIds();
    try {
        await ctx.sslExceptions.revokeTemporary(temp.id);
        const overviewOk = await loadOverview({ silent: true });
        pageNotice.value = i18n.t('ADMINCONSOLE.SSL_FAILS.NOTICE.TEMP_REVOKED', { host: temp.host });
        showUndoToast(overviewOk ? findNewMatchingAudit('TEMP_REVOKE', temp.id, knownAuditIds) : null);
    } catch (error) {
        const message = sslExceptionErrorText(i18n, error, 'ADMINCONSOLE.SSL_FAILS.ERROR.REVOKE_FAILED');
        setActionError(message, () => revokeTemp(temp));
        await loadOverview({ silent: true });
    } finally {
        setBusy(key, false);
    }
}

async function deleteExact(entry: SslExactException): Promise<void> {
    const key = 'exact:' + entry.id;
    if (isBusy(key)) {
        return;
    }
    clearActionError();
    let confirmed = false;
    try {
        if (ctx.dialogService && typeof ctx.dialogService.confirm === 'function') {
            await ctx.dialogService.confirm({
                titleKey: 'ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.DELETE_CONFIRM.TITLE',
                textKey: 'ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.DELETE_CONFIRM.TEXT',
                textParams: { host: entry.host },
                okKey: 'ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.DELETE_CONFIRM.OK',
                cancelKey: 'ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.DELETE_CONFIRM.CANCEL',
                danger: true
            });
            confirmed = true;
        } else {
            confirmed = true;
        }
    } catch (error) {
        return;
    }
    if (!confirmed) {
        return;
    }
    setBusy(key, true);
    clearUndo();
    const knownAuditIds = snapshotAuditIds();
    try {
        await ctx.sslExceptions.deleteExact(entry.id);
        const overviewOk = await loadOverview({ silent: true });
        pageNotice.value = i18n.t('ADMINCONSOLE.SSL_FAILS.NOTICE.EXACT_DELETED', { host: entry.host });
        showUndoToast(overviewOk ? findNewMatchingAudit('EXACT_DELETE', entry.id, knownAuditIds) : null);
    } catch (error) {
        const message = sslExceptionErrorText(i18n, error, 'ADMINCONSOLE.SSL_FAILS.ERROR.DELETE_FAILED');
        setActionError(message, () => deleteExact(entry));
        await loadOverview({ silent: true });
    } finally {
        setBusy(key, false);
    }
}

async function undoAudit(auditId: string): Promise<void> {
    if (!auditId || isBusy('undo:' + auditId)) {
        return;
    }
    const key = 'undo:' + auditId;
    setBusy(key, true);
    clearActionError();
    clearUndo();
    try {
        await ctx.sslExceptions.undo(auditId);
        await loadOverview({ silent: true });
        pageNotice.value = i18n.t('ADMINCONSOLE.SSL_FAILS.NOTICE.UNDONE');
    } catch (error) {
        const message = sslExceptionErrorText(i18n, error, 'ADMINCONSOLE.SSL_FAILS.ERROR.UNDO_FAILED');
        setActionError(message, sslErrorCode(error) === 'UNDO_CONFLICT' ? undefined : () => undoAudit(auditId));
        await loadOverview({ silent: true });
    } finally {
        setBusy(key, false);
    }
}

async function undoLatest(): Promise<void> {
    const auditId = latestUndoId.value;
    if (auditId) {
        await undoAudit(auditId);
    }
}

onMounted(() => {
    refreshHighlight();
    void reloadAll();
    tickTimer = setInterval(tick, 1000);
});

onBeforeUnmount(() => {
    if (tickTimer !== undefined) {
        clearInterval(tickTimer);
        tickTimer = undefined;
    }
});
</script>

<template>
    <div class="settings-child-view settings-ssl-exceptions">
        <SslDistinctionCallout />

        <div class="settings-action-bar">
            <div class="settings-action-bar-left">
                <button type="button" class="eb-button eb-button-flat ssl-exceptions-refresh" :disabled="loading" @click="reloadAll">
                    {{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.REFRESH') }}
                </button>
                <span v-if="loading" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
            </div>
        </div>

        <p v-if="pageNotice" class="settings-success-text ssl-exceptions-notice" role="status">
            {{ pageNotice }}
            <button
                v-if="latestUndoId"
                type="button"
                class="eb-button eb-button-flat ssl-exceptions-undo-latest"
                :disabled="isBusy('undo:' + latestUndoId)"
                @click="undoLatest"
            >
                {{ i18n.t('ADMINCONSOLE.SSL_FAILS.TOAST.UNDO') }}
            </button>
        </p>
        <div v-if="actionError" class="settings-warning-banner ssl-exceptions-action-error" role="alert">
            <div>
                <p class="settings-field-error">{{ actionError }}</p>
                <button
                    v-if="actionErrorRetry"
                    type="button"
                    class="eb-button eb-button-flat ssl-exceptions-retry-action"
                    @click="retryLastError"
                >
                    {{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.RETRY') }}
                </button>
            </div>
        </div>

        <p v-if="loading && !loaded" class="ssl-exceptions-loading settings-info-text" role="status">
            <span class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
            {{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.LOADING') }}
        </p>
        <div v-else-if="loadError && !loaded" class="settings-warning-banner ssl-exceptions-load-error" role="alert">
            <div>
                <p class="settings-field-error">{{ loadError }}</p>
                <button type="button" class="eb-button eb-button-flat ssl-exceptions-load-retry" :disabled="loading" @click="reloadAll">
                    {{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.RETRY') }}
                </button>
            </div>
        </div>
        <template v-else>
            <div v-if="loadError" class="settings-warning-banner ssl-exceptions-load-error" role="alert">
                <div>
                    <p class="settings-field-error">{{ loadError }}</p>
                    <button type="button" class="eb-button eb-button-flat ssl-exceptions-load-retry" :disabled="loading" @click="reloadAll">
                        {{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.RETRY') }}
                    </button>
                </div>
            </div>

            <p v-if="loaded && !hasAnyContent" class="settings-info-text ssl-exceptions-empty">
                {{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.EMPTY') }}
            </p>

            <section class="ssl-exceptions-section ssl-exceptions-temp-section">
                <h4>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.TEMP_HEADING') }}</h4>
                <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.TEMP_INTRO') }}</p>
                <div v-if="activeTempExceptions.length > 0" class="settings-table-scroll">
                    <table class="settings-table ssl-exceptions-temp-table">
                        <caption class="sr-only">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.TEMP_HEADING') }}</caption>
                        <thead>
                            <tr>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.COLUMN.HOST') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.COLUMN.SCOPE') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.COLUMN.CREATED') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.COLUMN.EXPIRES') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.COLUMN.REMAINING') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.COLUMN.ACTIONS') }}</th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr
                                v-for="temp in activeTempExceptions"
                                :key="temp.id"
                                class="ssl-exception-row ssl-temp-row"
                                :class="{ 'ssl-rule-highlight': isHighlighted('temp', temp.host) }"
                                :data-highlighted="isHighlighted('temp', temp.host) ? 'true' : undefined"
                            >
                                <td data-label="Host"><strong>{{ temp.host }}</strong></td>
                                <td data-label="Scope">{{ formatDeviceList(temp.scope, temp.deviceIds) }}</td>
                                <td data-label="Created">{{ formatTime(temp.createdAt) }}</td>
                                <td data-label="Expires">{{ formatTime(temp.expiresAt) }}</td>
                                <td data-label="Remaining">
                                    <span class="ssl-exceptions-countdown" :data-remaining="String(remainingMs(temp))">{{ remainingText(temp) }}</span>
                                </td>
                                <td data-label="Actions" class="ssl-exceptions-row-actions">
                                    <button
                                        type="button"
                                        class="eb-button eb-button-danger-outline ssl-temp-revoke"
                                        :disabled="isBusy('temp:' + temp.id)"
                                        @click="revokeTemp(temp)"
                                    >
                                        {{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.STOP_AND_REVOKE') }}
                                    </button>
                                </td>
                            </tr>
                        </tbody>
                    </table>
                </div>
                <p v-else-if="loaded" class="settings-muted ssl-exceptions-temp-empty">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.TEMP_EMPTY') }}</p>
            </section>

            <section class="ssl-exceptions-section ssl-exceptions-exact-section">
                <h4>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.EXACT_HEADING') }}</h4>
                <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.EXACT_INTRO') }}</p>
                <div v-if="exactExceptions.length > 0" class="settings-table-scroll">
                    <table class="settings-table ssl-exceptions-exact-table">
                        <caption class="sr-only">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.EXACT_HEADING') }}</caption>
                        <thead>
                            <tr>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.COLUMN.HOST') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.COLUMN.LABEL') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.COLUMN.CREATED') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.COLUMN.SCOPE') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.COLUMN.STATE') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.COLUMN.ACTIONS') }}</th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr
                                v-for="exact in exactExceptions"
                                :key="exact.id"
                                class="ssl-exception-row ssl-exact-row"
                                :class="{ 'ssl-rule-highlight': isHighlighted('exact', exact.host) }"
                                :data-highlighted="isHighlighted('exact', exact.host) ? 'true' : undefined"
                            >
                                <td data-label="Host"><strong>{{ exact.host }}</strong></td>
                                <td data-label="Label">{{ exact.label || '—' }}</td>
                                <td data-label="Created">{{ formatTime(exact.createdAt) }}</td>
                                <td data-label="Scope">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.SCOPE_ALL_EXACT') }}</td>
                                <td data-label="State">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.STATE_ACTIVE') }}</td>
                                <td data-label="Actions" class="ssl-exceptions-row-actions">
                                    <button
                                        type="button"
                                        class="eb-button eb-button-danger-outline ssl-exact-delete"
                                        :disabled="isBusy('exact:' + exact.id)"
                                        @click="deleteExact(exact)"
                                    >
                                        {{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.ACTION_DELETE') }}
                                    </button>
                                </td>
                            </tr>
                        </tbody>
                    </table>
                </div>
                <p v-else-if="loaded" class="settings-muted ssl-exceptions-exact-empty">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.EXACT_EMPTY') }}</p>
            </section>

            <section class="ssl-exceptions-section ssl-exceptions-audit-section">
                <h4>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.AUDIT_HEADING') }}</h4>
                <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.AUDIT_INTRO') }}</p>
                <div v-if="auditEntries.length > 0" class="settings-table-scroll">
                    <table class="settings-table ssl-exceptions-audit-table">
                        <caption class="sr-only">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.AUDIT_HEADING') }}</caption>
                        <thead>
                            <tr>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.COLUMN.TIME') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.COLUMN.ACTION') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.COLUMN.TARGET') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.COLUMN.STATE') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.COLUMN.ACTIONS') }}</th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr v-for="entry in auditEntries" :key="entry.id" class="ssl-audit-row">
                                <td data-label="Time">{{ formatTime(entry.createdAt) }}</td>
                                <td data-label="Action">{{ i18n.t(auditActionKey(entry.action)) }}</td>
                                <td data-label="Target">{{ entry.host || entry.targetId || '—' }}</td>
                                <td data-label="State">
                                    <span v-if="entry.undone">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.AUDIT_STATE_UNDONE') }}</span>
                                    <span v-else-if="entry.action === 'RECORDING_DISABLED'">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.AUDIT_STATE_NOT_UNDOABLE') }}</span>
                                    <span v-else-if="!isUndoable(entry)">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.AUDIT_STATE_EXPIRED') }}</span>
                                    <span v-else>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.AUDIT_STATE_UNDOABLE') }}</span>
                                </td>
                                <td data-label="Actions">
                                    <button
                                        v-if="isUndoable(entry)"
                                        type="button"
                                        class="eb-button eb-button-flat ssl-audit-undo"
                                        :disabled="isBusy('undo:' + entry.id)"
                                        @click="undoAudit(entry.id)"
                                    >
                                        {{ i18n.t('ADMINCONSOLE.SSL_FAILS.TOAST.UNDO') }}
                                    </button>
                                    <span v-else class="settings-muted">—</span>
                                </td>
                            </tr>
                        </tbody>
                    </table>
                </div>
                <p v-else-if="loaded" class="settings-muted ssl-exceptions-audit-empty">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXCEPTIONS.AUDIT_EMPTY') }}</p>
            </section>
        </template>

        <UndoToast
            :toast="undoToast"
            @action="undoLatest"
            @dismiss="undoToast = null"
        />
    </div>
</template>
