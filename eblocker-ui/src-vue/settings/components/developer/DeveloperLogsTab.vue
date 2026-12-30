<script setup lang="ts">
import { inject, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { settingsContextKey } from '../../context';
import {
    DEVELOPER_DEBUG_SERVICES,
    DEVELOPER_LOG_LINE_OPTIONS,
    DEVELOPER_LOG_SOURCES,
    developerErrorKey,
    toDeveloperDebugFlags,
    type DeveloperDebugFlags,
    type DeveloperDebugService
} from '../../services/developer';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const POLL_INTERVAL_MS = 2000;

const LOG_SOURCE_LABEL_KEYS: Record<string, string> = {
    system: 'ADMINCONSOLE.DEVELOPER.LOGS.SOURCE.SYSTEM',
    squid: 'ADMINCONSOLE.DEVELOPER.LOGS.SOURCE.SQUID',
    coredns: 'ADMINCONSOLE.DEVELOPER.LOGS.SOURCE.COREDNS',
    unbound: 'ADMINCONSOLE.DEVELOPER.LOGS.SOURCE.UNBOUND',
    icapserver: 'ADMINCONSOLE.DEVELOPER.LOGS.SOURCE.ICAPSERVER',
    'tls-forwarder': 'ADMINCONSOLE.DEVELOPER.LOGS.SOURCE.TLS_FORWARDER',
    'quic-proxy': 'ADMINCONSOLE.DEVELOPER.LOGS.SOURCE.QUIC_PROXY',
    certvalidator: 'ADMINCONSOLE.DEVELOPER.LOGS.SOURCE.CERTVALIDATOR',
    journal: 'ADMINCONSOLE.DEVELOPER.LOGS.SOURCE.JOURNAL'
};

const DEBUG_LABEL_KEYS: Record<DeveloperDebugService, string> = {
    icapserver: 'ADMINCONSOLE.DEVELOPER.LOGS.DEBUG_SERVICES.ICAPSERVER',
    squid: 'ADMINCONSOLE.DEVELOPER.LOGS.DEBUG_SERVICES.SQUID',
    unbound: 'ADMINCONSOLE.DEVELOPER.LOGS.DEBUG_SERVICES.UNBOUND',
    tlsForwarder: 'ADMINCONSOLE.DEVELOPER.LOGS.DEBUG_SERVICES.TLS_FORWARDER',
    quicProxy: 'ADMINCONSOLE.DEVELOPER.LOGS.DEBUG_SERVICES.QUIC_PROXY'
};

const source = ref<string>('system');
const lines = ref<number>(200);
const logText = ref('');
const loading = ref(false);
const error = ref('');
const live = ref(false);
let pollTimer: ReturnType<typeof setInterval> | undefined;
let requestCounter = 0;

const debugFlags = ref<DeveloperDebugFlags>(toDeveloperDebugFlags(null));
const debugLoading = ref(false);
const debugError = ref('');
const debugBusy = ref<Record<string, boolean>>({});

function sourceLabel(value: string): string {
    const key = LOG_SOURCE_LABEL_KEYS[value];
    return key ? i18n.t(key) : value;
}

function debugLabel(service: DeveloperDebugService): string {
    return i18n.t(DEBUG_LABEL_KEYS[service]);
}

function extractLogText(data: unknown): string {
    if (typeof data === 'string') {
        return data;
    }
    if (data && typeof data === 'object') {
        const text = (data as Record<string, unknown>).text;
        if (typeof text === 'string') {
            return text;
        }
    }
    return '';
}

async function loadLogs(notify: boolean = false): Promise<void> {
    const requestId = ++requestCounter;
    loading.value = true;
    try {
        const response = await ctx.developer.getLogs(source.value, lines.value);
        if (requestId !== requestCounter) {
            return;
        }
        logText.value = extractLogText(response ? response.data : undefined);
        error.value = '';
    } catch (err) {
        if (requestId !== requestCounter) {
            return;
        }
        const key = developerErrorKey(err);
        error.value = key;
        if (notify) {
            ctx.notifications.error(key);
        }
    } finally {
        if (requestId === requestCounter) {
            loading.value = false;
        }
    }
}

function refreshLogs(): void {
    void loadLogs(true);
}

function stopPolling(): void {
    if (pollTimer !== undefined) {
        clearInterval(pollTimer);
        pollTimer = undefined;
    }
}

function startPolling(): void {
    if (pollTimer !== undefined) {
        return;
    }
    pollTimer = setInterval(() => {
        if (!loading.value) {
            void loadLogs(false);
        }
    }, POLL_INTERVAL_MS);
}

async function copyLogs(): Promise<void> {
    if (logText.value.length === 0) {
        return;
    }
    try {
        if (typeof navigator === 'undefined' || !navigator.clipboard ||
            typeof navigator.clipboard.writeText !== 'function') {
            throw new Error('clipboard unavailable');
        }
        await navigator.clipboard.writeText(logText.value);
        ctx.notifications.info('ADMINCONSOLE.DEVELOPER.LOGS.COPIED');
    } catch (err) {
        ctx.notifications.error('ADMINCONSOLE.DEVELOPER.LOGS.COPY_FAILED');
    }
}

function downloadLogs(): void {
    if (logText.value.length === 0) {
        return;
    }
    try {
        const filename = 'eblocker-' + source.value + '-logs.txt';
        const blob = new Blob([logText.value], { type: 'text/plain' });
        ctx.fileDownload.triggerDownload(blob, 'text/plain', filename);
    } catch (err) {
        ctx.notifications.error('ADMINCONSOLE.DEVELOPER.LOGS.DOWNLOAD_FAILED');
    }
}

async function loadDebug(): Promise<void> {
    debugLoading.value = true;
    debugError.value = '';
    try {
        const response = await ctx.developer.getDebugLogging();
        debugFlags.value = toDeveloperDebugFlags(response ? response.data : undefined);
    } catch (err) {
        debugError.value = developerErrorKey(err);
    } finally {
        debugLoading.value = false;
    }
}

async function toggleDebug(service: DeveloperDebugService, event: Event): Promise<void> {
    const target = event.target as HTMLInputElement | null;
    if (!target || debugBusy.value[service] === true) {
        return;
    }
    const requested = target.checked;
    debugBusy.value = { ...debugBusy.value, [service]: true };
    debugError.value = '';
    try {
        const response = await ctx.developer.setDebugLogging({ [service]: requested });
        debugFlags.value = toDeveloperDebugFlags(response ? response.data : undefined);
        ctx.notifications.info('ADMINCONSOLE.DEVELOPER.LOGS.DEBUG_SAVED');
    } catch (err) {
        const key = developerErrorKey(err);
        debugError.value = key;
        target.checked = debugFlags.value[service] === true;
        ctx.notifications.error(key);
    } finally {
        debugBusy.value = { ...debugBusy.value, [service]: false };
    }
}

watch([source, lines], () => {
    void loadLogs(true);
});

watch(live, (enabled) => {
    if (enabled) {
        startPolling();
    } else {
        stopPolling();
    }
});

onMounted(() => {
    void loadLogs(false);
    void loadDebug();
});

onBeforeUnmount(stopPolling);
</script>

<template>
    <div class="settings-developer-logs settings-developer-tab">
        <div class="config-frame settings-developer-log-controls">
            <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.LOGS.TITLE') }}</h4>
            <div class="settings-developer-log-control-row">
                <label class="settings-field" for="developer-log-source">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.LOGS.SOURCE_LABEL') }}</span>
                    <select id="developer-log-source" v-model="source" name="logSource" class="settings-select">
                        <option v-for="item in DEVELOPER_LOG_SOURCES" :key="item" :value="item">
                            {{ sourceLabel(item) }}
                        </option>
                    </select>
                </label>
                <label class="settings-field" for="developer-log-lines">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.LOGS.LINES_LABEL') }}</span>
                    <select id="developer-log-lines" v-model.number="lines" name="logLines" class="settings-select">
                        <option v-for="count in DEVELOPER_LOG_LINE_OPTIONS" :key="count" :value="count">
                            {{ count }}
                        </option>
                    </select>
                </label>
                <label class="settings-field settings-field-inline settings-developer-live-toggle" for="developer-log-live">
                    <input id="developer-log-live" v-model="live" name="liveRefresh" type="checkbox">
                    <span>{{ i18n.t('ADMINCONSOLE.DEVELOPER.LOGS.LIVE_REFRESH') }}</span>
                </label>
            </div>
            <div class="settings-inline-actions">
                <button type="button" class="eb-button eb-button-secondary" :disabled="loading" @click="refreshLogs">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.LOGS.REFRESH') }}
                </button>
                <button type="button" class="eb-button eb-button-secondary" :disabled="logText.length === 0" @click="copyLogs">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.LOGS.COPY') }}
                </button>
                <button type="button" class="eb-button eb-button-secondary" :disabled="logText.length === 0" @click="downloadLogs">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.LOGS.DOWNLOAD') }}
                </button>
            </div>
            <p v-if="error" class="settings-field-error" role="alert">{{ i18n.t(error) }}</p>
            <pre
                class="settings-developer-log-pane"
                tabindex="0"
                :aria-label="i18n.t('ADMINCONSOLE.DEVELOPER.LOGS.OUTPUT_LABEL')"
                :aria-busy="loading ? 'true' : 'false'"
            >{{ logText || i18n.t('ADMINCONSOLE.DEVELOPER.LOGS.EMPTY') }}</pre>
        </div>

        <div class="config-frame settings-developer-debug-card">
            <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.LOGS.DEBUG_TITLE') }}</h4>
            <div class="settings-warning-banner settings-developer-debug-warning" role="note">
                <span>{{ i18n.t('ADMINCONSOLE.DEVELOPER.LOGS.DEBUG_WARNING') }}</span>
            </div>
            <p v-if="debugLoading" class="settings-info-text" role="status">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.COMMON.LOADING') }}
            </p>
            <p v-if="debugError" class="settings-field-error" role="alert">{{ i18n.t(debugError) }}</p>
            <div class="settings-developer-debug-list">
                <label
                    v-for="service in DEVELOPER_DEBUG_SERVICES"
                    :key="service"
                    class="settings-field settings-field-inline settings-developer-debug-option"
                    :for="'developer-debug-' + service"
                >
                    <input
                        :id="'developer-debug-' + service"
                        :name="'debug-' + service"
                        type="checkbox"
                        :checked="debugFlags[service]"
                        :disabled="debugBusy[service] === true"
                        @change="toggleDebug(service, $event)"
                    >
                    <span>{{ debugLabel(service) }}</span>
                </label>
            </div>
        </div>
    </div>
</template>

<style scoped>
.settings-developer-tab {
    display: flex;
    flex-direction: column;
    gap: 16px;
}

.settings-developer-log-control-row {
    display: flex;
    flex-wrap: wrap;
    align-items: flex-end;
    gap: 12px 20px;
}

.settings-developer-log-control-row .settings-field {
    min-width: 180px;
}

.settings-developer-live-toggle {
    min-height: 38px;
}

.settings-developer-log-pane {
    margin: 12px 0 0;
    padding: 12px;
    max-height: 360px;
    overflow: auto;
    border: 1px solid var(--settings-border);
    border-radius: 3px;
    background: var(--eb-bg-subtle, #f6f8fa);
    color: var(--eb-text-primary, #1f2328);
    font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
    font-size: 0.82rem;
    line-height: 1.45;
    white-space: pre-wrap;
    word-break: break-word;
}

.settings-developer-debug-warning {
    margin: 8px 0 12px;
}

.settings-developer-debug-list {
    display: flex;
    flex-direction: column;
    gap: 4px;
}

.settings-developer-debug-option {
    justify-content: flex-start;
    cursor: pointer;
}
</style>
