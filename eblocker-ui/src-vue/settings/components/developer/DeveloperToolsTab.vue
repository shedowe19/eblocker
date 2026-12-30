<script setup lang="ts">
import { computed, inject, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import {
    developerErrorKey,
    formatDeveloperBytes,
    formatDeveloperUptime,
    isValidDeveloperHost,
    isValidDnsQueryName,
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
