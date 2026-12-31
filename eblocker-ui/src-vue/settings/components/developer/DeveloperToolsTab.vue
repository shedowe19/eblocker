<script setup lang="ts">
import { computed, inject, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import {
    developerErrorKey,
    formatDeveloperBytes,
    formatDeveloperUptime,
    isValidDeveloperHost,
    isValidDnsQueryName,
    type HistoryTotals,
    type DeveloperSystemInfo
} from '../../services/developer';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const DNS_TYPES = ['A', 'AAAA', 'CNAME', 'MX', 'TXT', 'NS'] as const;

interface ToolOutput {
    toolLabel: string;
    target: string;
    text: string;
}

const historyDevices = ref<Array<{ id: string; label: string }>>([]);
const rotation = ref<Record<string, number>>({});
const historyGroups = ['firewall', 'events', 'dns', 'filter', 'https', 'usage'];
const historyFree = ref(0);
const storageVolumes = ref<Record<string, { freeMiB: number; warning: boolean }>>({});
const storageSizes = ref<Record<string, number>>({});
const storageMeasured = ref('');
const storageChecked = ref('');
function storageTime(epoch?: number): string {
    return epoch ? new Date(epoch * 1000).toLocaleString() : '–';
}
const storageWarning = ref(false);
const historyTotals = ref<HistoryTotals>();
const totalsUnavailable = ref(false);
const counters = ['requests', 'patterns', 'resolver', 'hits', 'misses', 'filter', 'events', 'https', 'usage'];
const rotationBusy = ref(false);
const rotationStatus = ref('');
async function fetchRotation(save = false): Promise<void> {
    if (rotationBusy.value) return;
    rotationBusy.value = true;
    rotationStatus.value = '';
    try {
        const { data } = await ctx.developer.historySettings(save ? { ...rotation.value } : undefined);
        historyTotals.value = data.statistics;
        totalsUnavailable.value = !!data.statisticsUnavailable;
        rotation.value = data.settings;
        historyFree.value = data.freeMiB;
        storageWarning.value = data.warning;
        storageVolumes.value = data.volumes ?? {};
        storageSizes.value = data.groupBytes ?? {};
        storageMeasured.value = storageTime(data.measuredAt);
        storageChecked.value = storageTime(data.checkedAt);
        if (save) rotationStatus.value = 'SAVED';
    } catch {
        rotationStatus.value = 'ERROR';
    } finally {
        rotationBusy.value = false;
    }
}

const historyId = ref('');
const historyBusy = ref(false);
const historyScopes = ['DEVICE', 'TOTALS', 'EVENTS', 'HTTPS'] as const;
const selectedScope = ref<typeof historyScopes[number] | ''>('');
const statsDeviceId = ref('');

async function purgeSelectedHistory(): Promise<void> {
    const scope = selectedScope.value;
    const target = scope === 'DEVICE'
        ? historyDevices.value.find((device) => device.id === statsDeviceId.value) : undefined;
    if (!scope || historyBusy.value || (scope === 'DEVICE' && !target)) return;
    historyBusy.value = true;
    try {
        try {
            await ctx.dialogService.confirm({
                titleKey: 'ADMINCONSOLE.DEVELOPER.CLEANUP.TITLE',
                textKey: 'ADMINCONSOLE.DEVELOPER.CLEANUP.WARNING',
                textParams: {
                    selection: i18n.t('ADMINCONSOLE.DEVELOPER.CLEANUP.' + scope)
                        + (target ? ' · ' + target.label : '')
                },
                okKey: 'ADMINCONSOLE.DEVELOPER.CLEANUP.DELETE',
                cancelKey: 'ADMINCONSOLE.DEVELOPER.HISTORY.CANCEL',
                danger: true
            });
        } catch {
            return;
        }
        await ctx.developer.purgeHistory(scope, target?.id);
        selectedScope.value = '';
        statsDeviceId.value = '';
        ctx.notifications.info('ADMINCONSOLE.DEVELOPER.CLEANUP.DELETED');
    } catch (error) {
        ctx.notifications.error(developerErrorKey(error));
    } finally {
        historyBusy.value = false;
    }
}
const historyDevice = computed(() => historyDevices.value.find((device) => device.id === historyId.value));

async function loadHistoryDevices(): Promise<void> {
    try {
        const { data } = await ctx.device.getAll(true);
        historyDevices.value = data.flatMap(({ id, displayName, name }) =>
            id && /^device:[a-f0-9]{12}$/i.test(id)
                ? [{ id, label: [displayName || name, id].filter(Boolean).join(' · ') }]
                : []);
    } catch (error) {
        ctx.notifications.error('ADMINCONSOLE.DEVELOPER.HISTORY.LOAD_FAILED');
    }
}

async function purgeFirewallHistory(): Promise<void> {
    const device = historyDevice.value;
    if (!device || historyBusy.value) return;
    historyBusy.value = true;
    try {
        try {
            await ctx.dialogService.confirm({
                titleKey: 'ADMINCONSOLE.DEVELOPER.HISTORY.TITLE',
                textKey: 'ADMINCONSOLE.DEVELOPER.HISTORY.WARNING',
                textParams: { device: device.label },
                okKey: 'ADMINCONSOLE.DEVELOPER.HISTORY.DELETE',
                cancelKey: 'ADMINCONSOLE.DEVELOPER.HISTORY.CANCEL',
                danger: true
            });
        } catch {
            return;
        }
        await ctx.developer.purgeFirewallHistory(device.id);
        historyId.value = '';
        ctx.notifications.info('ADMINCONSOLE.DEVELOPER.HISTORY.DELETED');
    } catch (error) {
        ctx.notifications.error(developerErrorKey(error));
    } finally {
        historyBusy.value = false;
    }
}

const pingHost = ref('');
const pingBusy = ref(false);
const pingError = ref('');

const tracerouteHost = ref('');
const tracerouteBusy = ref(false);
const tracerouteError = ref('');

const dnsName = ref('');
const dnsType = ref<string>('A');
const dnsBusy = ref(false);
const dnsError = ref('');

const output = ref<ToolOutput | null>(null);

const systemInfo = ref<DeveloperSystemInfo | null>(null);
const systemLoading = ref(false);
const systemError = ref('');

const memoryText = computed(() => {
    const info = systemInfo.value;
    if (!info) {
        return '-';
    }
    const total = Math.max(0, info.memoryTotalBytes || 0);
    const available = info.memoryAvailableBytes > 0
        ? info.memoryAvailableBytes
        : Math.max(0, info.memoryFreeBytes || 0);
    const used = Math.max(0, total - available);
    return i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.MEMORY_VALUE', {
        used: formatDeveloperBytes(used),
        total: formatDeveloperBytes(total)
    });
});

const diskText = computed(() => {
    const info = systemInfo.value;
    if (!info) {
        return '-';
    }
    return i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.DISK_VALUE', {
        usable: formatDeveloperBytes(info.diskUsableBytes || 0),
        total: formatDeveloperBytes(info.diskTotalBytes || 0)
    });
});

const loadAverageText = computed(() => {
    const value = systemInfo.value ? Number(systemInfo.value.loadAverage) : NaN;
    return Number.isFinite(value) ? value.toFixed(2) : '-';
});

function splitLines(value: unknown): string[] {
    if (Array.isArray(value)) {
        return value.filter((entry) => typeof entry === 'string') as string[];
    }
    return [];
}

function interfacesList(): DeveloperSystemInfo['interfaces'] {
    return systemInfo.value && Array.isArray(systemInfo.value.interfaces)
        ? systemInfo.value.interfaces
        : [];
}

function routesList(): DeveloperSystemInfo['routes'] {
    return systemInfo.value && Array.isArray(systemInfo.value.routes)
        ? systemInfo.value.routes
        : [];
}

async function runPing(): Promise<void> {
    if (pingBusy.value) {
        return;
    }
    pingError.value = '';
    const host = pingHost.value.trim();
    if (!isValidDeveloperHost(host)) {
        pingError.value = 'ADMINCONSOLE.DEVELOPER.TOOLS.INVALID_HOST';
        return;
    }
    pingBusy.value = true;
    try {
        const response = await ctx.developer.ping(host);
        output.value = {
            toolLabel: i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.TOOL_PING'),
            target: host,
            text: response && typeof response.data === 'string' ? response.data : ''
        };
    } catch (err) {
        const key = developerErrorKey(err);
        pingError.value = key;
        ctx.notifications.error(key);
    } finally {
        pingBusy.value = false;
    }
}

async function runTraceroute(): Promise<void> {
    if (tracerouteBusy.value) {
        return;
    }
    tracerouteError.value = '';
    const host = tracerouteHost.value.trim();
    if (!isValidDeveloperHost(host)) {
        tracerouteError.value = 'ADMINCONSOLE.DEVELOPER.TOOLS.INVALID_HOST';
        return;
    }
    tracerouteBusy.value = true;
    try {
        const response = await ctx.developer.traceroute(host);
        output.value = {
            toolLabel: i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.TOOL_TRACEROUTE'),
            target: host,
            text: response && typeof response.data === 'string' ? response.data : ''
        };
    } catch (err) {
        const key = developerErrorKey(err);
        tracerouteError.value = key;
        ctx.notifications.error(key);
    } finally {
        tracerouteBusy.value = false;
    }
}

async function runDnsQuery(): Promise<void> {
    if (dnsBusy.value) {
        return;
    }
    dnsError.value = '';
    const name = dnsName.value.trim();
    const type = dnsType.value;
    if (!isValidDnsQueryName(name)) {
        dnsError.value = 'ADMINCONSOLE.DEVELOPER.TOOLS.INVALID_DNS_NAME';
        return;
    }
    dnsBusy.value = true;
    try {
        const response = await ctx.developer.dnsQuery(name, type);
        output.value = {
            toolLabel: i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.TOOL_DNS'),
            target: name + ' (' + type + ')',
            text: response && typeof response.data === 'string' ? response.data : ''
        };
    } catch (err) {
        const key = developerErrorKey(err);
        dnsError.value = key;
        ctx.notifications.error(key);
    } finally {
        dnsBusy.value = false;
    }
}

async function loadSystem(): Promise<void> {
    if (systemLoading.value) {
        return;
    }
    systemLoading.value = true;
    systemError.value = '';
    try {
        const response = await ctx.developer.getSystemInfo();
        const data = response ? response.data : null;
        systemInfo.value = data && typeof data === 'object' ? data as DeveloperSystemInfo : null;
    } catch (err) {
        const key = developerErrorKey(err);
        systemError.value = key;
        ctx.notifications.error(key);
    } finally {
        systemLoading.value = false;
    }
}

onMounted(() => {
    void loadSystem();
    void loadHistoryDevices();
    void fetchRotation();
});
</script>

<template>
    <div class="settings-developer-tools settings-developer-tab">
        <div class="settings-developer-tools-grid">
            <div class="config-frame">
                <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.PING_TITLE') }}</h4>
                <form class="settings-developer-form settings-developer-ping-form" novalidate @submit.prevent="runPing">
                    <label class="settings-field" for="developer-ping-host">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.PING_LABEL') }}</span>
                        <input
                            id="developer-ping-host"
                            v-model="pingHost"
                            name="pingHost"
                            class="settings-input"
                            type="text"
                            autocomplete="off"
                            spellcheck="false"
                            :placeholder="i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.PING_PLACEHOLDER')"
                            :aria-invalid="pingError !== ''"
                        >
                    </label>
                    <p v-if="pingError" class="settings-field-error" role="alert">{{ i18n.t(pingError) }}</p>
                    <div class="settings-inline-actions">
                        <button type="submit" class="eb-button eb-button-primary" :disabled="pingBusy">
                            {{ pingBusy
                                ? i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.RUNNING')
                                : i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.PING_RUN') }}
                        </button>
                    </div>
                </form>
            </div>

            <div class="config-frame">
                <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.TRACEROUTE_TITLE') }}</h4>
                <form class="settings-developer-form settings-developer-traceroute-form" novalidate @submit.prevent="runTraceroute">
                    <label class="settings-field" for="developer-traceroute-host">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.TRACEROUTE_LABEL') }}</span>
                        <input
                            id="developer-traceroute-host"
                            v-model="tracerouteHost"
                            name="tracerouteHost"
                            class="settings-input"
                            type="text"
                            autocomplete="off"
                            spellcheck="false"
                            :placeholder="i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.TRACEROUTE_PLACEHOLDER')"
                            :aria-invalid="tracerouteError !== ''"
                        >
                    </label>
                    <p v-if="tracerouteError" class="settings-field-error" role="alert">{{ i18n.t(tracerouteError) }}</p>
                    <div class="settings-inline-actions">
                        <button type="submit" class="eb-button eb-button-primary" :disabled="tracerouteBusy">
                            {{ tracerouteBusy
                                ? i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.RUNNING')
                                : i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.TRACEROUTE_RUN') }}
                        </button>
                    </div>
                </form>
            </div>

            <div class="config-frame">
                <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.DNS_TITLE') }}</h4>
                <form class="settings-developer-form settings-developer-dns-form" novalidate @submit.prevent="runDnsQuery">
                    <label class="settings-field" for="developer-dns-name">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.DNS_LABEL') }}</span>
                        <input
                            id="developer-dns-name"
                            v-model="dnsName"
                            name="dnsName"
                            class="settings-input"
                            type="text"
                            autocomplete="off"
                            spellcheck="false"
                            :placeholder="i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.DNS_PLACEHOLDER')"
                            :aria-invalid="dnsError !== ''"
                        >
                    </label>
                    <label class="settings-field" for="developer-dns-type">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.DNS_TYPE_LABEL') }}</span>
                        <select id="developer-dns-type" v-model="dnsType" name="dnsType" class="settings-select">
                            <option v-for="type in DNS_TYPES" :key="type" :value="type">{{ type }}</option>
                        </select>
                    </label>
                    <p v-if="dnsError" class="settings-field-error" role="alert">{{ i18n.t(dnsError) }}</p>
                    <div class="settings-inline-actions">
                        <button type="submit" class="eb-button eb-button-primary" :disabled="dnsBusy">
                            {{ dnsBusy
                                ? i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.RUNNING')
                                : i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.DNS_RUN') }}
                        </button>
                    </div>
                </form>
            </div>
        </div>

        <div v-if="output" class="config-frame settings-developer-tool-output-card">
            <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.OUTPUT_TITLE') }}</h4>
            <p class="settings-info-text">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.OUTPUT_FOR', {
                    tool: output.toolLabel,
                    target: output.target
                }) }}
            </p>
            <pre
                class="settings-developer-tool-output"
                tabindex="0"
                role="log"
                :aria-label="i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.OUTPUT_TITLE')"
            >{{ output.text || i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.NO_OUTPUT') }}</pre>
        </div>

        <div class="config-frame settings-developer-system">
            <div class="settings-config-header">
                <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.SYSTEM_TITLE') }}</h4>
                <button type="button" class="eb-button eb-button-secondary" :disabled="systemLoading" @click="loadSystem">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.SYSTEM_REFRESH') }}
                </button>
            </div>
            <p v-if="systemLoading && !systemInfo" class="settings-info-text" role="status">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.SYSTEM_LOADING') }}
            </p>
            <p v-if="systemError" class="settings-field-error" role="alert">{{ i18n.t(systemError) }}</p>
            <template v-if="systemInfo">
                <div class="settings-definition-grid">
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.UPTIME') }}</span>
                        <span class="settings-value">{{ formatDeveloperUptime(systemInfo.uptimeSeconds) }}</span>
                    </div>
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.LOAD_AVERAGE') }}</span>
                        <span class="settings-value">{{ loadAverageText }}</span>
                    </div>
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.PROCESSORS') }}</span>
                        <span class="settings-value">{{ systemInfo.processors }}</span>
                    </div>
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.MEMORY') }}</span>
                        <span class="settings-value">{{ memoryText }}</span>
                    </div>
                    <div class="settings-label-value">
                        <span class="settings-label">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.DISK', { path: systemInfo.diskPath }) }}
                        </span>
                        <span class="settings-value">{{ diskText }}</span>
                    </div>
                </div>

                <h5 class="settings-developer-system-heading">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.INTERFACES') }}
                </h5>
                <p v-if="interfacesList().length === 0" class="settings-info-text">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.NO_INTERFACES') }}
                </p>
                <ul v-else class="settings-developer-interface-list">
                    <li v-for="iface in interfacesList()" :key="iface.name">
                        <strong>{{ iface.name }}</strong>
                        <span class="settings-developer-interface-state">
                            {{ iface.up
                                ? i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.INTERFACE_UP')
                                : i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.INTERFACE_DOWN') }}
                        </span>
                        <span class="settings-break">{{ splitLines(iface.addresses).join(', ') || '-' }}</span>
                    </li>
                </ul>

                <h5 class="settings-developer-system-heading">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.ROUTES') }}
                </h5>
                <p v-if="routesList().length === 0" class="settings-info-text">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.NO_ROUTES') }}
                </p>
                <div v-else class="settings-table-scroll">
                    <table class="settings-table settings-table-compact settings-developer-routes-table">
                        <thead>
                            <tr>
                                <th>{{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.ROUTE_INTERFACE') }}</th>
                                <th>{{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.ROUTE_DESTINATION') }}</th>
                                <th>{{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.ROUTE_GATEWAY') }}</th>
                                <th>{{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.ROUTE_MASK') }}</th>
                                <th>{{ i18n.t('ADMINCONSOLE.DEVELOPER.TOOLS.ROUTE_METRIC') }}</th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr v-for="route in routesList()" :key="route.interfaceName + route.destination + route.gateway + route.metric">
                                <td>{{ route.interfaceName }}</td>
                                <td>{{ route.destination }}</td>
                                <td>{{ route.gateway }}</td>
                                <td>{{ route.mask }}</td>
                                <td>{{ route.metric }}</td>
                            </tr>
                        </tbody>
                    </table>
                </div>
            </template>
        </div>
        <section v-if="historyTotals || totalsUnavailable" class="config-frame history-totals">
            <h4>{{ i18n.t('ADMINCONSOLE.ARCHIVE_TOTALS.title') }}</h4>
            <p v-if="totalsUnavailable" role="alert">{{ i18n.t('ADMINCONSOLE.ARCHIVE_TOTALS.error') }}</p>
            <template v-if="historyTotals">
                <p>{{ i18n.t('ADMINCONSOLE.ARCHIVE_TOTALS.info') }} {{ historyTotals.sources }}</p>
                <p v-if="historyTotals.legacy" role="status">{{ i18n.t('ADMINCONSOLE.ARCHIVE_TOTALS.legacy') }}</p>
                <div class="history-scroll" tabindex="0">
                    <table>
                        <thead><tr>
                            <th v-for="column in ['metric', 'local', 'restored', 'total']" :key="column" scope="col">
                                {{ i18n.t('ADMINCONSOLE.ARCHIVE_TOTALS.' + column) }}
                            </th>
                        </tr></thead>
                        <tbody><tr v-for="key in counters" :key="key">
                            <th scope="row">{{ i18n.t('ADMINCONSOLE.ARCHIVE_TOTALS.' + key) }}</th>
                            <td>{{ historyTotals.local[key].toLocaleString() }}</td>
                            <td>{{ historyTotals.restored[key].toLocaleString() }}</td>
                            <td><strong>{{ historyTotals.total[key].toLocaleString() }}</strong></td>
                        </tr></tbody>
                    </table>
                </div>
            </template>
            <button type="button" class="eb-button" :disabled="rotationBusy" @click="fetchRotation()">
                {{ i18n.t('ADMINCONSOLE.ARCHIVE_TOTALS.reload') }}
            </button>
        </section>
        <div class="config-frame settings-developer-rotation">
            <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.ROTATION.TITLE') }}</h4>
            <p>{{ i18n.t('ADMINCONSOLE.DEVELOPER.ROTATION.INFO') }}</p>
            <p v-if="storageWarning" role="alert">{{ i18n.t('ADMINCONSOLE.DEVELOPER.ROTATION.USB') }}</p>
            <details v-if="storageChecked" class="history-storage" :open="storageWarning">
                <summary>{{ i18n.t('ADMINCONSOLE.DEVELOPER.ROTATION.CHECKED') }} {{ storageChecked }}</summary>
                <p>{{ i18n.t('ADMINCONSOLE.DEVELOPER.ROTATION.SIZES') }} {{ storageMeasured }}</p>
                <ul>
                    <li v-for="(volume, key) in storageVolumes" :key="key">
                        <strong v-if="volume.warning">{{ i18n.t('ADMINCONSOLE.DEVELOPER.ROTATION.CHECK') }}</strong>
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.ROTATION.' + key) }}
                        · {{ i18n.t('ADMINCONSOLE.DEVELOPER.ROTATION.FREE') }}
                        {{ volume.freeMiB >= 0 ? volume.freeMiB + ' MiB' : '?' }}
                        <span v-if="storageSizes[key] !== undefined">
                            · {{ i18n.t('ADMINCONSOLE.DEVELOPER.ROTATION.USED') }}
                            {{ storageSizes[key] >= 0 ? storageSizes[key].toLocaleString() + ' B' : '?' }}
                        </span>
                    </li>
                </ul>
            </details>
            <template v-if="rotation.reserveMiB">
                <p>{{ i18n.t('ADMINCONSOLE.DEVELOPER.ROTATION.FREE') }} {{ historyFree }} MiB</p>
                <label v-for="group in historyGroups" :key="group" class="settings-field">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.ROTATION.' + group) }}
                    <select v-model.number="rotation[group]" :disabled="rotationBusy" class="settings-input">
                        <option v-for="hours in [1,6,12,24,168,720]" :key="hours" :value="hours">
                            {{ hours < 24 ? hours : hours / 24 }} {{ i18n.t('ADMINCONSOLE.DEVELOPER.ROTATION.' + (hours < 24 ? 'HOURS' : hours === 24 ? 'DAY' : 'DAYS')) }}
                        </option>
                    </select>
                </label>
                <label class="settings-field">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.ROTATION.RESERVE') }}
                    <select v-model.number="rotation.reserveMiB" :disabled="rotationBusy" class="settings-input">
                        <option v-for="size in [512,1024,2048,4096]" :key="size" :value="size">{{ size }} MiB</option>
                    </select>
                </label>
                <button class="eb-button eb-button-primary" type="button" :disabled="rotationBusy" @click="fetchRotation(true)">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.ROTATION.SAVE') }}
                </button>
            </template>
            <button type="button" class="eb-button eb-button-flat" :disabled="rotationBusy" @click="fetchRotation()">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.ROTATION.RELOAD') }}
            </button>
            <p v-if="rotationStatus" role="status">{{ i18n.t('ADMINCONSOLE.DEVELOPER.ROTATION.' + rotationStatus) }}</p>
        </div>
        <div class="config-frame settings-developer-history">
            <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.HISTORY.TITLE') }}</h4>
            <p>{{ i18n.t('ADMINCONSOLE.DEVELOPER.HISTORY.DESCRIPTION') }}</p>
            <label class="settings-field" for="developer-firewall-device">
                <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.HISTORY.DEVICE') }}</span>
                <select id="developer-firewall-device" v-model="historyId" class="settings-select" :disabled="historyBusy">
                    <option value="">{{ i18n.t('ADMINCONSOLE.DEVELOPER.HISTORY.SELECT') }}</option>
                    <option v-for="device in historyDevices" :key="device.id" :value="device.id">{{ device.label }}</option>
                </select>
            </label>
            <button type="button" class="eb-button eb-button-warn" :disabled="!historyDevice || historyBusy"
                    @click="purgeFirewallHistory">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.HISTORY.DELETE') }}
            </button>
        </div>
        <div class="config-frame settings-developer-cleanup">
            <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.CLEANUP.TITLE') }}</h4>
            <p>{{ i18n.t('ADMINCONSOLE.DEVELOPER.CLEANUP.DESCRIPTION') }}</p>
            <label class="settings-field" for="developer-cleanup-scope">
                <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.CLEANUP.SELECT') }}</span>
                <select id="developer-cleanup-scope" v-model="selectedScope" class="settings-select"
                        :disabled="historyBusy" @change="statsDeviceId = ''">
                    <option value="">{{ i18n.t('ADMINCONSOLE.DEVELOPER.CLEANUP.SELECT') }}</option>
                    <option v-for="scope in historyScopes" :key="scope" :value="scope">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.CLEANUP.' + scope) }}
                    </option>
                </select>
            </label>
            <label v-if="selectedScope === 'DEVICE'" class="settings-field" for="developer-statistics-device">
                <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.HISTORY.DEVICE') }}</span>
                <select id="developer-statistics-device" v-model="statsDeviceId" class="settings-select" :disabled="historyBusy">
                    <option value="">{{ i18n.t('ADMINCONSOLE.DEVELOPER.HISTORY.SELECT') }}</option>
                    <option v-for="device in historyDevices" :key="device.id" :value="device.id">{{ device.label }}</option>
                </select>
            </label>
            <button type="button" class="eb-button eb-button-danger-outline"
                    :disabled="!selectedScope || historyBusy || (selectedScope === 'DEVICE' && !statsDeviceId)"
                    @click="purgeSelectedHistory">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.CLEANUP.DELETE') }}
            </button>
        </div>
    </div>
</template>

<style scoped>
.settings-developer-tab {
    display: flex;
    flex-direction: column;
    gap: 16px;
}

.settings-developer-tools-grid {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(240px, 1fr));
    gap: 16px;
}

.settings-developer-tool-output,
.settings-developer-tools pre {
    margin: 12px 0 0;
    padding: 12px;
    max-height: 320px;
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

.settings-developer-system-heading {
    margin: 16px 0 8px;
}

.settings-developer-interface-list {
    margin: 0;
    padding-left: 20px;
    line-height: 1.6;
}

.settings-developer-interface-state {
    margin: 0 8px;
    color: var(--eb-text-secondary, #57606a);
}
</style>

<style scoped>
.history-totals { min-width: 0; max-width: 100%; }
.history-scroll { overflow-x: auto; margin-block: 0.75rem; }
.history-scroll table { width: 100%; border-collapse: collapse; font-variant-numeric: tabular-nums; }
.history-scroll :is(th,td) { text-align: right; padding: 0.5rem; border-bottom: 1px solid currentColor; }
.history-scroll th:first-child { text-align: left; }
</style>
