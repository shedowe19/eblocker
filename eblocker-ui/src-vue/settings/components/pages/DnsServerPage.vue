<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, reactive, ref } from 'vue';
import { settingsContextKey } from '../../context';
import { sortByProperty } from '../../services/utils';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const configuration = reactive<Record<string, any>>({
    dnsModeListStrategy: 'default',
    secureDns: {
        transport: 'plain',
        provider: 'quad9',
        validateDnssec: false,
        plainServers: [],
        plainMode: 'default',
        dotServers: [],
        dotMode: 'default',
        dohServers: [],
        dohMode: 'default'
    }
});
const tableData = ref<Array<Record<string, any>>>([]);
const searchTerm = ref('');
const editMode = ref(false);
const loading = ref(false);
const dnsStats = ref<Record<string, Record<string, any>>>({});

const transport = computed<'custom' | 'plain' | 'dot' | 'doh'>(() => {
    const stateName = ctx.router.current.value.name;
    if (stateName === 'dnssecserver') {
        return 'plain';
    }
    if (stateName === 'dnsdotserver') {
        return 'dot';
    }
    if (stateName === 'dnsdohserver') {
        return 'doh';
    }
    return 'custom';
});

const isCustomMode = computed(() => transport.value !== 'custom' || configuration.selectedDnsMode === 'custom');

const listStrategy = computed<string>({
    get: () => {
        if (transport.value === 'custom') {
            return configuration.dnsModeListStrategy || 'default';
        }
        return ensureSecureDns()[transport.value + 'Mode'] || 'default';
    },
    set: (value: string) => {
        if (transport.value === 'custom') {
            configuration.dnsModeListStrategy = value;
        } else {
            ensureSecureDns()[transport.value + 'Mode'] = value;
        }
    }
});

const hintKey = computed(() => {
    if (transport.value === 'plain') {
        return 'ADMINCONSOLE.DNS_SERVER.HINT_DNSSEC';
    }
    if (transport.value === 'dot') {
        return 'ADMINCONSOLE.DNS_SERVER.HINT_DOT';
    }
    if (transport.value === 'doh') {
        return 'ADMINCONSOLE.DNS_SERVER.HINT_DOH';
    }
    return '';
});

const filteredData = computed(() => {
    const term = searchTerm.value.trim().toLowerCase();
    if (!term) {
        return tableData.value;
    }
    return tableData.value.filter((entry) => String(entry.server || '').toLowerCase().includes(term));
});

const selectedDeletable = computed(() => filteredData.value.filter((entry) => entry._checked));

function ensureSecureDns(): Record<string, any> {
    if (!configuration.secureDns || typeof configuration.secureDns !== 'object') {
        configuration.secureDns = {
            transport: 'plain',
            provider: 'quad9',
            validateDnssec: false,
            plainServers: [],
            plainMode: 'default',
            dotServers: [],
            dotMode: 'default',
            dohServers: [],
            dohMode: 'default'
        };
    }
    return configuration.secureDns;
}

function serversFromConfig(config: Record<string, any>, fallback: string[] = []): string[] {
    if (transport.value === 'custom') {
        if (Array.isArray(config.nameServers)) {
            return config.nameServers.slice();
        }
        if (Array.isArray(config.customNameServers)) {
            return config.customNameServers.slice();
        }
        return fallback;
    }
    const secure = config.secureDns && typeof config.secureDns === 'object' ? config.secureDns : {};
    const servers = secure[transport.value + 'Servers'];
    return Array.isArray(servers) ? servers.slice() : fallback;
}

function replaceConfiguration(saved: Record<string, any>): void {
    Object.keys(configuration).forEach((key) => delete configuration[key]);
    Object.assign(configuration, saved);
    ensureSecureDns();
}

function isSelectable(entry: Record<string, any>): boolean {
    return isCustomMode.value && (entry._checked || filteredData.value.length > 1);
}

function ratingLabel(value: unknown, type: 'RESPONSE_TIME' | 'RELIABILITY'): string {
    if (!value) {
        return i18n.t('ADMINCONSOLE.DNS_SERVER.TABLE.KEYS.EMPTY');
    }
    const key = 'ADMINCONSOLE.DNS_SERVER.TABLE.KEYS.SERVERS_RATING_' + type + '_' + String(value).toUpperCase();
    return i18n.has(key) ? i18n.t(key) : String(value);
}

function ratingOverall(entry: Record<string, any>): string {
    const key = 'ADMINCONSOLE.DNS_SERVER.TABLE.KEYS.RATING_' + String(entry.rating || '').toUpperCase();
    return i18n.has(key) ? i18n.t(key) : (entry.rating || '');
}

function updateTableData(servers: string[]): void {
    const list: Array<Record<string, any>> = [];
    (servers || []).forEach((server, index) => {
        const stats = dnsStats.value[server];
        let entry: Record<string, any>;
        if (stats) {
            entry = {
                server,
                showStats: true,
                responseTimeRating: stats.responseTimeRating,
                responseTimeAverage: stats.responseTimeAverage,
                responseTimeMedian: stats.responseTimeMedian,
                responseTimeMin: stats.responseTimeMin,
                responseTimeMax: stats.responseTimeMax,
                reliabilityRating: stats.reliabilityRating,
                valid: stats.valid,
                invalid: stats.invalid,
                timeout: stats.timeout,
                error: stats.error,
                rating: stats.rating
            };
            entry.ratingSortingKey = entry.rating === 'GOOD' ? 1 : entry.rating === 'MEDIUM' ? 2 : 3;
        } else {
            entry = { showStats: false, server };
        }
        entry.id = index;
        entry.orderNumber = index;
        entry._checked = false;
        list.push(entry);
    });
    tableData.value = list;
    editMode.value = false;
}

function loadDnsStats(): Promise<void> {
    return ctx.dns.loadDnsStats(24).then((stats) => {
        dnsStats.value = stats;
    }).catch(() => undefined);
}

function saveDnsSettings(newTableData: Array<Record<string, any>>): Promise<void> {
    const data = sortByProperty(newTableData.map((entry) => ({ ...entry })), 'orderNumber');
    const serverList = data.map((entry) => entry.server);
    if (transport.value === 'custom') {
        configuration.customNameServers = serverList;
        configuration.nameServers = serverList;
        configuration.ips = serverList.join('\n');
    } else {
        const secure = ensureSecureDns();
        secure[transport.value + 'Mode'] = listStrategy.value;
        secure[transport.value + 'Servers'] = serverList;
    }
    return ctx.dns.saveDnsConfiguration(configuration).then((saved) => {
        replaceConfiguration(saved);
        return loadDnsStats().then(() => {
            updateTableData(serversFromConfig(configuration, serverList));
            ctx.notifications.info('ADMINCONSOLE.DNS_SERVER.NOTIFICATION.INFO_SAVED_DNS_CONFIGURATION');
        });
    }).catch((error) => {
        ctx.logger.error('Unable to save DNS configuration', error);
    });
}

function highestOrderNumber(): number {
    let max = -1;
    tableData.value.forEach((entry) => {
        if (entry.orderNumber > max) {
            max = entry.orderNumber;
        }
    });
    return max;
}

function newDnsEntry(): void {
    if (!isCustomMode.value) {
        return;
    }
    const orderNumber = highestOrderNumber() + 1;
    const entry = { id: -1, orderNumber, server: '' };
    ctx.dialogService.openDnsServer(entry, false, transport.value).then((newEntry: Record<string, any>) => {
        let newTableData = tableData.value.map((item) => ({ ...item }));
        newTableData.push(newEntry);
        newTableData = ctx.dns.updateOrderNumbers(newTableData, newEntry.id, newEntry.orderNumber, orderNumber);
        saveDnsSettings(newTableData);
    }).catch(() => undefined);
}

function editEntry(entry: Record<string, any>): void {
    if (!isCustomMode.value) {
        return;
    }
    ctx.dialogService.openDnsServer(entry, true, transport.value).then((newEntry: Record<string, any>) => {
        const oldOrderNumber = ctx.dns.getOrderNumber(tableData.value, newEntry.id);
        let newTableData = ctx.dns.updateDnsServer(tableData.value, newEntry);
        newTableData = ctx.dns.updateOrderNumbers(newTableData, newEntry.id, newEntry.orderNumber, oldOrderNumber);
        saveDnsSettings(newTableData);
    }).catch(() => undefined);
}

function toggleEditMode(): void {
    editMode.value = !editMode.value;
    if (!editMode.value) {
        tableData.value.forEach((entry) => {
            entry._checked = false;
        });
    }
}

function bulkDelete(): void {
    const values = selectedDeletable.value;
    if (values.length === 0) {
        return;
    }
    ctx.dialogService.confirm({
        titleKey: 'ADMINCONSOLE.DIALOG.DELETE_DNS_ENTRY_CONFIRM.TITLE',
        textKey: 'ADMINCONSOLE.DIALOG.DELETE_DNS_ENTRY_CONFIRM.TEXT',
        okKey: 'ADMINCONSOLE.DIALOG.DELETE_DNS_ENTRY_CONFIRM.ACTION.OK',
        cancelKey: 'ADMINCONSOLE.DIALOG.DELETE_DNS_ENTRY_CONFIRM.ACTION.CANCEL',
        danger: true
    }).then(async () => {
        const serverList = serversFromConfig(configuration);
        values.forEach((serverEntry) => {
            const index = serverList.indexOf(serverEntry.server);
            if (index !== -1) {
                serverList.splice(index, 1);
            } else {
                ctx.logger.error('Could not find selected DNS server in config list ', serverEntry);
            }
        });
        if (transport.value === 'custom') {
            configuration.nameServers = serverList;
            configuration.customNameServers = serverList;
            configuration.ips = serverList.join('\n');
        } else {
            ensureSecureDns()[transport.value + 'Servers'] = serverList;
        }
        try {
            const saved = await ctx.dns.saveDnsConfiguration(configuration);
            replaceConfiguration(saved);
            await loadDnsStats();
            updateTableData(serversFromConfig(configuration, serverList));
        } catch (e) {
            ctx.logger.error('Unable to update DNS config ', e);
        }
    }).catch(() => undefined);
}

onMounted(() => {
    loading.value = true;
    const config = ctx.dns.getDnsConfig();
    if (config) {
        replaceConfiguration(config);
    }
    const prepare = config ? Promise.resolve() : ctx.dns.loadDnsConfiguration().then((loaded) => {
        replaceConfiguration(loaded);
    });
    prepare.then(loadDnsStats).then(() => {
        updateTableData(serversFromConfig(configuration));
    }).catch(() => undefined).finally(() => {
        loading.value = false;
    });
});
</script>

<template>
    <div class="settings-child-view settings-dns-server" :class="'settings-dns-server-' + transport">
        <HelpIcon template="app/components/dns/server/help-dns-server.template.html" />
        <p v-if="hintKey" class="settings-info-text settings-dns-server-hint">{{ i18n.t(hintKey) }}</p>
        <div v-if="isCustomMode" class="config-frame">
            <label class="settings-field">
                <span class="settings-field-label">
                    {{ i18n.t(transport === 'custom' ? 'ADMINCONSOLE.DNS_SERVER.EDIT_DNS_MODE.LABEL' : 'ADMINCONSOLE.DNS_SERVER.EDIT_DNS_MODE.LABEL_SECURE') }}
                </span>
                <select v-model="listStrategy" class="settings-select"
                        aria-label="Set order of DNS servers" @change="saveDnsSettings(tableData)">
                    <option value="default">{{ i18n.t('ADMINCONSOLE.DNS_SERVER.EDIT_DNS_MODE.MODE_LIST_DEFAULT') }}</option>
                    <option value="round_robin">{{ i18n.t('ADMINCONSOLE.DNS_SERVER.EDIT_DNS_MODE.MODE_LIST_ROUND_ROBIN') }}</option>
                    <option value="random">{{ i18n.t('ADMINCONSOLE.DNS_SERVER.EDIT_DNS_MODE.MODE_LIST_RANDOM') }}</option>
                </select>
            </label>
        </div>
        <div class="settings-action-bar">
            <div class="settings-action-bar-left">
                <button v-if="!editMode" type="button" class="eb-button eb-button-primary" :disabled="!isCustomMode" @click="newDnsEntry">
                    {{ i18n.t('ADMINCONSOLE.DNS_SERVER.ACTION.ADD') }}
                </button>
                <button v-else type="button" class="eb-button eb-button-danger-outline" :disabled="selectedDeletable.length === 0" @click="bulkDelete">
                    {{ i18n.t('ADMINCONSOLE.DNS_SERVER.ACTION.REMOVE', { num: selectedDeletable.length }) }}
                </button>
                <span v-if="loading" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
            </div>
            <div class="settings-action-bar-search">
                <input v-model="searchTerm" class="settings-input settings-input-search" type="search" :placeholder="i18n.t('ADMINCONSOLE.TABLE.SEARCH_LABEL')">
            </div>
            <button type="button" class="eb-button eb-button-flat" @click="toggleEditMode">
                {{ i18n.t(editMode ? 'ADMINCONSOLE.TABLE.ACTION.CANCEL' : 'ADMINCONSOLE.TABLE.ACTION.EDIT') }}
            </button>
        </div>
        <div class="settings-table-scroll settings-dns-server-table">
            <table class="settings-table">
                <thead>
                    <tr>
                        <th v-if="editMode" class="settings-col-check"></th>
                        <th aria-hidden="true"><img src="/img/icons/ic_dns_black.svg" alt="" class="settings-table-header-icon"></th>
                        <th>{{ i18n.t('ADMINCONSOLE.DNS_SERVER.TABLE.COLUMN.ORDER') }}</th>
                        <th>{{ i18n.t('ADMINCONSOLE.DNS_SERVER.TABLE.COLUMN.SERVER') }}</th>
                        <th>{{ i18n.t('ADMINCONSOLE.DNS_SERVER.TABLE.COLUMN.RESPONSE_TIME') }}</th>
                        <th>{{ i18n.t('ADMINCONSOLE.DNS_SERVER.TABLE.COLUMN.RELIABILITY') }}</th>
                        <th>{{ i18n.t('ADMINCONSOLE.DNS_SERVER.TABLE.COLUMN.RATING') }}</th>
                    </tr>
                </thead>
                <tbody>
                    <tr v-if="filteredData.length === 0 && !loading">
                        <td :colspan="editMode ? 7 : 6" class="settings-empty">{{ i18n.t('ADMINCONSOLE.TABLE.EMPTY') }}</td>
                    </tr>
                    <tr v-for="entry in filteredData" :key="String(entry.id)">
                        <td v-if="editMode" class="settings-col-check">
                            <input v-model="entry._checked" type="checkbox" :disabled="!isSelectable(entry)" :aria-label="entry.server">
                        </td>
                        <td>
                            <img src="/img/icons/ic_dns_black.svg" alt="" aria-hidden="true" class="settings-table-icon"
                                 :class="{ 'settings-icon-orange': entry.showStats }">
                        </td>
                        <td>{{ entry.orderNumber + 1 }}</td>
                        <td>
                            {{ entry.server }}
                            <button v-if="isCustomMode && !editMode" type="button" class="settings-icon-button" :aria-label="i18n.t('ADMINCONSOLE.DNS_SERVER.TOOLTIP.EDIT')" @click="editEntry(entry)">
                                <img src="/img/icons/ic_edit_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                            </button>
                        </td>
                        <td class="settings-dns-server-response-time">{{ entry.showStats ? ratingLabel(entry.responseTimeRating, 'RESPONSE_TIME') : i18n.t('ADMINCONSOLE.DNS_SERVER.TABLE.KEYS.EMPTY') }}</td>
                        <td class="settings-dns-server-reliability">{{ entry.showStats ? ratingLabel(entry.reliabilityRating, 'RELIABILITY') : i18n.t('ADMINCONSOLE.DNS_SERVER.TABLE.KEYS.EMPTY') }}</td>
                        <td :title="ratingOverall(entry)">{{ entry.showStats ? ratingOverall(entry) : i18n.t('ADMINCONSOLE.DNS_SERVER.TABLE.KEYS.EMPTY') }}</td>
                    </tr>
                </tbody>
            </table>
        </div>
        <div class="settings-dns-server-mobile">
            <div v-if="filteredData.length === 0 && !loading" class="settings-empty">{{ i18n.t('ADMINCONSOLE.TABLE.EMPTY') }}</div>
            <div v-for="entry in filteredData" :key="'mobile-' + String(entry.id)" class="settings-dns-server-mobile-card">
                <div class="settings-dns-server-mobile-header">
                    <label v-if="editMode" class="settings-dns-server-mobile-check">
                        <input v-model="entry._checked" type="checkbox" :disabled="!isSelectable(entry)" :aria-label="entry.server">
                    </label>
                    <img src="/img/icons/ic_dns_black.svg" alt="" aria-hidden="true" class="settings-table-icon"
                         :class="{ 'settings-icon-orange': entry.showStats }">
                    <span class="settings-dns-server-mobile-order">{{ entry.orderNumber + 1 }}.</span>
                    <span class="settings-dns-server-mobile-server">{{ entry.server }}</span>
                    <button v-if="isCustomMode && !editMode" type="button" class="settings-icon-button" :aria-label="i18n.t('ADMINCONSOLE.DNS_SERVER.TOOLTIP.EDIT')" @click="editEntry(entry)">
                        <img src="/img/icons/ic_edit_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                    </button>
                </div>
                <dl class="settings-dns-server-mobile-metrics">
                    <div class="settings-dns-server-mobile-metric">
                        <dt>{{ i18n.t('ADMINCONSOLE.DNS_SERVER.TABLE.COLUMN.RESPONSE_TIME') }}</dt>
                        <dd class="settings-dns-server-mobile-response-time">{{ entry.showStats ? ratingLabel(entry.responseTimeRating, 'RESPONSE_TIME') : i18n.t('ADMINCONSOLE.DNS_SERVER.TABLE.KEYS.EMPTY') }}</dd>
                    </div>
                    <div class="settings-dns-server-mobile-metric">
                        <dt>{{ i18n.t('ADMINCONSOLE.DNS_SERVER.TABLE.COLUMN.RELIABILITY') }}</dt>
                        <dd class="settings-dns-server-mobile-reliability">{{ entry.showStats ? ratingLabel(entry.reliabilityRating, 'RELIABILITY') : i18n.t('ADMINCONSOLE.DNS_SERVER.TABLE.KEYS.EMPTY') }}</dd>
                    </div>
                    <div class="settings-dns-server-mobile-metric">
                        <dt>{{ i18n.t('ADMINCONSOLE.DNS_SERVER.TABLE.COLUMN.RATING') }}</dt>
                        <dd class="settings-dns-server-mobile-rating">{{ entry.showStats ? ratingOverall(entry) : i18n.t('ADMINCONSOLE.DNS_SERVER.TABLE.KEYS.EMPTY') }}</dd>
                    </div>
                </dl>
            </div>
        </div>
    </div>
</template>
