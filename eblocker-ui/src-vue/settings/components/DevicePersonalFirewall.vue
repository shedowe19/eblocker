<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, ref, watch } from 'vue';
import { settingsContextKey } from '../context';
import { formatLocaleDate } from '../services/utils';
import type { DeviceData } from '../types';
import type { RecordedDomainEntry } from '../services/devices';
import { createDefaultAnalysisContext, relativeCurrentRoute, isSafeReturnTo, openInDoctor } from '../services/analysisContext';
import { openInDoctorLabel } from './doctor/doctorContext';

const props = defineProps<{ device: DeviceData }>();
const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

type LoadState = 'idle' | 'loading' | 'ready' | 'off' | 'empty' | 'forbidden' | 'error';
type StatusFilter = 'all' | 'allowed' | 'partial' | 'blocked';

const state = ref<LoadState>('idle');
const domains = ref<RecordedDomainEntry[]>([]);
const from = ref<string | number | null>(null);
const to = ref<string | number | null>(null);
const serverEnabled = ref<boolean | undefined>(undefined);
const searchTerm = ref('');
const statusFilter = ref<StatusFilter>('all');
const expandedDomains = ref<Record<string, boolean>>({});
const loading = ref(false);
const saving = ref(false);
const loadedDeviceId = ref<string | undefined>(undefined);
const doctorLink = computed(() => {
    const context = createDefaultAnalysisContext();
    if (props.device.id !== undefined && props.device.id !== null) {
        context.deviceId = String(props.device.id);
    }
    const returnTo = relativeCurrentRoute();
    return openInDoctor('PF_DOMAIN_RECORDING', context, {
        returnTo: isSafeReturnTo(returnTo) ? returnTo : undefined
    });
});

const key = 'ADMINCONSOLE.DEVICES_LIST.DETAILS.PERSONAL_FIREWALL.';
const recordingEnabled = computed(() => props.device.domainRecordingEnabled === true
    && props.device.enabled !== false
    && serverEnabled.value !== false);

function statusOf(entry: RecordedDomainEntry): Exclude<StatusFilter, 'all'> {
    if (entry.blocked) {
        return 'blocked';
    }
    const blocked = entry.patternBlocked || 0;
    const passed = entry.patternPassed || 0;
    if (blocked > 0 && passed === 0) {
        return 'blocked';
    }
    if (blocked > 0 && passed > 0) {
        return 'partial';
    }
    return 'allowed';
}

function statusLabel(entry: RecordedDomainEntry): string {
    const status = statusOf(entry);
    if (status === 'blocked') {
        return i18n.t(key + 'STATUS_BLOCKED');
    }
    if (status === 'partial') {
        return i18n.t(key + 'STATUS_PARTIAL');
    }
    return i18n.t(key + 'STATUS_ALLOWED');
}

function lastDnsStatusKey(entry: RecordedDomainEntry): string {
    if (entry.hasDnsData === false || !entry.count) {
        return '';
    }
    return i18n.t(key + 'LAST_DNS_STATUS', {
        status: i18n.t(key + (entry.blocked ? 'LAST_DNS_BLOCKED' : 'LAST_DNS_ALLOWED'))
    });
}

function statusCounts(): Record<Exclude<StatusFilter, 'all'>, number> {
    const counts = { allowed: 0, partial: 0, blocked: 0 };
    domains.value.forEach((entry) => {
        counts[statusOf(entry)]++;
    });
    return counts;
}

const filteredDomains = computed(() => {
    const term = searchTerm.value.trim().toLowerCase();
    return domains.value.filter((entry) => {
        if (statusFilter.value !== 'all' && statusOf(entry) !== statusFilter.value) {
            return false;
        }
        return !term || entry.domain.toLowerCase().includes(term);
    });
});

function formatTimestamp(value: string | number | null | undefined): string {
    if (value === undefined || value === null || value === '') {
        return '';
    }
    let timestamp: string | number = value;
    if (typeof value === 'number' && value > 0 && value < 100000000000) {
        timestamp = value * 1000;
    }
    const formatted = formatLocaleDate(timestamp, 'YYYY-MM-DD HH:mm:ss', i18n);
    return formatted || String(value);
}

const periodText = computed(() => {
    const start = formatTimestamp(from.value);
    const end = formatTimestamp(to.value);
    if (!start && !end) {
        return '';
    }
    return i18n.t(key + 'PERIOD_VALUE', { from: start || '–', to: end || '–' });
});

function normalizeDomains(data: Record<string, any> | undefined): RecordedDomainEntry[] {
    const entries: RecordedDomainEntry[] = [];
    Object.keys(data || {}).forEach((domain) => {
        const elem = (data || {})[domain] || {};
        const hasDnsData = typeof elem.count === 'number';
        const hasPatternData = typeof elem.patternBlocked === 'number' || typeof elem.patternPassed === 'number';
        entries.push({
            domain,
            count: typeof elem.count === 'number' ? elem.count : 0,
            blocked: elem.blocked === true,
            patternBlocked: typeof elem.patternBlocked === 'number' ? elem.patternBlocked : 0,
            patternPassed: typeof elem.patternPassed === 'number' ? elem.patternPassed : 0,
            hasDnsData,
            hasPatternData
        });
    });
    entries.sort((a, b) => {
        if (b.count !== a.count) {
            return b.count - a.count;
        }
        return a.domain.localeCompare(b.domain);
    });
    return entries;
}

async function loadRecording(forceTotals: boolean = false): Promise<void> {
    if (loading.value) {
        return;
    }
    const deviceId = props.device.id !== undefined ? String(props.device.id) : undefined;
    if (!deviceId) {
        state.value = 'off';
        return;
    }
    const deviceChanged = loadedDeviceId.value !== deviceId;
    if (deviceChanged || forceTotals) {
        if (deviceChanged) {
            searchTerm.value = '';
            statusFilter.value = 'all';
            expandedDomains.value = {};
        }
    }
    loadedDeviceId.value = deviceId;
    if (!recordingEnabled.value) {
        domains.value = [];
        from.value = null;
        to.value = null;
        state.value = 'off';
        return;
    }
    if (state.value === 'off') {
        state.value = 'idle';
    }
    loading.value = true;
    if (state.value === 'idle') {
        state.value = 'loading';
    }
    try {
        const recording = await ctx.deviceRecorder.getRecording(deviceId);
        serverEnabled.value = recording.enabled;
        from.value = recording.from !== undefined ? recording.from : null;
        to.value = recording.to !== undefined ? recording.to : null;
        if (recording.enabled === false) {
            domains.value = [];
            state.value = 'off';
            return;
        }
        domains.value = normalizeDomains(recording.domains);
        state.value = domains.value.length > 0 ? 'ready' : 'empty';
    } catch (error) {
        const status = typeof error === 'object' && error !== null && 'status' in error
            ? Number((error as { status?: unknown }).status)
            : 0;
        domains.value = [];
        state.value = status === 403 ? 'forbidden' : 'error';
        ctx.logger.error('Could not load personal firewall recording', error);
    } finally {
        loading.value = false;
    }
}

function refresh(): void {
    // Preserve search/filter for the same device.
    void loadRecording(false);
}

async function onToggleRecording(): Promise<void> {
    if (saving.value || props.device.enabled === false) {
        return;
    }
    const target = !recordingEnabled.value;
    saving.value = true;
    try {
        const updated = { ...props.device, domainRecordingEnabled: target };
        const response = await ctx.device.update(props.device.id, updated);
        const saved = response.data || updated;
        props.device.domainRecordingEnabled = saved.domainRecordingEnabled !== undefined
            ? saved.domainRecordingEnabled === true
            : target;
        serverEnabled.value = props.device.domainRecordingEnabled;
        await loadRecording(false);
    } catch (error) {
        ctx.logger.error('Could not update domain recording setting', error);
        ctx.notifications.error('ADMINCONSOLE.USER_SERVICE.ERROR.SAVE_USER', error);
    } finally {
        saving.value = false;
    }
}

function toggleExpanded(domain: string): void {
    expandedDomains.value = { ...expandedDomains.value, [domain]: !expandedDomains.value[domain] };
}

function isExpanded(domain: string): boolean {
    return expandedDomains.value[domain] === true;
}

watch(() => props.device.id, () => {
    serverEnabled.value = undefined;
    void loadRecording(true);
});

onMounted(() => {
    void loadRecording(true);
});
</script>

<template>
    <div class="settings-personal-firewall">
        <h4>{{ i18n.t(key + 'TITLE') }}</h4>
        <label class="settings-switch-row">
            <input
                type="checkbox"
                class="pf-recording-toggle"
                :checked="recordingEnabled"
                :disabled="saving || device.enabled === false"
                @change="onToggleRecording"
            >
            <span>{{ i18n.t(key + 'RECORDING') }}</span>
        </label>
        <p v-if="recordingEnabled" class="settings-info-text pf-recording-state">{{ i18n.t(key + 'RECORDING_ON') }}</p>
        <p v-else class="settings-info-text pf-state-off">{{ i18n.t(key + 'RECORDING_OFF') }} – {{ i18n.t(key + 'RECORDING_OFF_HINT') }}</p>
        <p class="settings-info-text pf-doctor-link">
            <a class="settings-orange-link" :href="doctorLink" data-open-doctor="PF_DOMAIN_RECORDING">
                {{ openInDoctorLabel(i18n) }}
            </a>
        </p>

        <template v-if="recordingEnabled">
            <div class="settings-inline-actions pf-toolbar">
                <button type="button" class="eb-button eb-button-secondary pf-refresh" :disabled="loading" @click="refresh">
                    {{ i18n.t(key + 'REFRESH') }}
                </button>
                <span v-if="loading" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                <span v-if="periodText" class="pf-period">{{ i18n.t(key + 'PERIOD') }}: {{ periodText }}</span>
            </div>

            <p v-if="state === 'forbidden'" class="settings-field-error pf-state-forbidden" role="alert">{{ i18n.t(key + 'FORBIDDEN') }}</p>
            <p v-else-if="state === 'error'" class="settings-field-error pf-state-error" role="alert">{{ i18n.t(key + 'LOAD_ERROR') }}</p>
            <p v-else-if="state === 'empty'" class="settings-muted pf-state-empty">{{ i18n.t(key + 'EMPTY') }}</p>
            <template v-else-if="state === 'ready' || domains.length">
                <details class="pf-partial-help">
                    <summary>{{ i18n.t(key + 'STATUS_PARTIAL') }}</summary>
                    <p>{{ i18n.t(key + 'PARTIAL_HELP') }}</p>
                </details>
                <div class="settings-inline-fields pf-filters">
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t(key + 'SEARCH') }}</span>
                        <input v-model="searchTerm" type="search" class="settings-input pf-search" :placeholder="i18n.t(key + 'SEARCH')">
                    </label>
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t(key + 'STATUS') }}</span>
                        <select v-model="statusFilter" class="settings-select pf-status-filter">
                            <option value="all">{{ i18n.t(key + 'FILTER_ALL') }}</option>
                            <option value="allowed">{{ i18n.t(key + 'STATUS_ALLOWED') }} ({{ statusCounts().allowed }})</option>
                            <option value="partial">{{ i18n.t(key + 'STATUS_PARTIAL') }} ({{ statusCounts().partial }})</option>
                            <option value="blocked">{{ i18n.t(key + 'STATUS_BLOCKED') }} ({{ statusCounts().blocked }})</option>
                        </select>
                    </label>
                </div>
                <div class="settings-table-scroll">
                    <table class="settings-table pf-table">
                        <thead>
                            <tr>
                                <th>{{ i18n.t(key + 'DOMAIN') }}</th>
                                <th>{{ i18n.t(key + 'STATUS') }}</th>
                                <th>{{ i18n.t(key + 'DNS_COUNT') }}</th>
                                <th>{{ i18n.t(key + 'PATTERN_BLOCKED') }}</th>
                                <th>{{ i18n.t(key + 'PATTERN_PASSED') }}</th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr v-if="filteredDomains.length === 0">
                                <td colspan="5" class="settings-empty">{{ i18n.t(key + 'NO_MATCH') }}</td>
                            </tr>
                            <tr v-for="entry in filteredDomains" :key="entry.domain" class="pf-domain-row">
                                <td class="pf-domain-cell">
                                    <button
                                        type="button"
                                        class="settings-link-button pf-domain-toggle"
                                        :class="{ 'pf-domain-expanded': isExpanded(entry.domain) }"
                                        :aria-expanded="isExpanded(entry.domain)"
                                        :title="entry.domain"
                                        @click="toggleExpanded(entry.domain)"
                                    >{{ entry.domain }}</button>
                                </td>
                                <td class="pf-status">
                                    <span :class="'pf-status-' + statusOf(entry)">{{ statusLabel(entry) }}</span>
                                    <small v-if="lastDnsStatusKey(entry)" class="pf-last-dns-status">{{ lastDnsStatusKey(entry) }}</small>
                                </td>
                                <td class="pf-dns-count">{{ entry.hasDnsData === false ? '–' : entry.count }}</td>
                                <td class="pf-pattern-blocked">{{ entry.hasPatternData ? entry.patternBlocked : '–' }}</td>
                                <td class="pf-pattern-passed">{{ entry.hasPatternData ? entry.patternPassed : '–' }}</td>
                            </tr>
                        </tbody>
                    </table>
                </div>
            </template>
            <p v-else-if="state === 'loading' || state === 'idle'" class="settings-muted pf-state-loading">
                <span class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
            </p>
        </template>
    </div>
</template>

<style scoped>
.settings-personal-firewall .pf-domain-toggle {
    text-align: left;
    max-width: 28rem;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
    display: inline-block;
    vertical-align: bottom;
}
.settings-personal-firewall .pf-domain-toggle.pf-domain-expanded {
    white-space: normal;
    overflow: visible;
    overflow-wrap: anywhere;
    word-break: break-word;
}
.pf-last-dns-status {
    display: block;
}
.pf-toolbar {
    flex-wrap: wrap;
    gap: 8px 16px;
    margin-block: 8px;
}
.pf-partial-help {
    margin-block: 8px;
    overflow-wrap: anywhere;
}
</style>
