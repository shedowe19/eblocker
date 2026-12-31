<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, reactive, ref, watch } from 'vue';
import { settingsContextKey } from '../../context';
import { formatLocaleDate } from '../../services/utils';
import { useTableSort } from '../../utils/tableSort';
import type { TrustedAppModule } from '../../types';
import HelpIcon from '../HelpIcon.vue';
import SafeRichText from '../SafeRichText.vue';

type AppSortKey = 'name' | 'devices' | 'domainsIps' | 'lastSeen' | 'enabled';
type DomainSortKey = 'domainIp' | 'devices' | 'lastSeen' | 'action';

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
const appModules = ref<TrustedAppModule[]>([]);
const suggestions = ref<{ domainsIps: Array<Record<string, any>>; modules: Array<Record<string, any>> }>({ domainsIps: [], modules: [] });
const appFilteredTableData = ref<Array<Record<string, any>>>([]);
const domainFilteredTableData = ref<Array<Record<string, any>>>([]);
const appSearch = ref('');
const domainSearch = ref('');
const appEditMode = ref(false);
const savingApps = ref(false);
const domainEditMode = ref(false);
const domainActionSelect = ref('');
const loading = ref(false);
let recordingRequestId = 0;

function translateDateTimes(list: Array<Record<string, any>>): Array<Record<string, any>> {
    return list.map((entry) => ({
        ...entry,
        translatedDateTime: formatLocaleDate(entry.lastOccurrence, 'ADMINCONSOLE.SSL_FAILS.DATE_TIME_FORMAT', i18n),
        _checked: false
    }));
}

function updateSuggestions(results: Record<string, any>): void {
    const modules = Array.isArray(results.modules) ? results.modules : [];
    const domainsIps = Array.isArray(results.domainsIps) ? results.domainsIps : [];
    suggestions.value = { domainsIps, modules };
    appFilteredTableData.value = translateDateTimes(JSON.parse(JSON.stringify(modules)));
    domainFilteredTableData.value = translateDateTimes(JSON.parse(JSON.stringify(domainsIps)));
    ctx.router.setDynamicFlags({
        sslSuggestions: ((results.modules || []) as unknown[]).length > 0 || ((results.domainsIps || []) as unknown[]).length > 0
    });
    appPage.value = 1;
    domainPage.value = 1;
}

function loadAll(): void {
    loading.value = true;
    ctx.ssl.getSslErrorRecordingEnabled().catch(() => undefined).then(() => {
        sync();
        return Promise.all([
            ctx.trustedApps.getAll().then((response) => {
                appModules.value = response.data;
            }).catch(() => undefined),
            ctx.sslSuggestions.loadSuggestions().then((result) => {
                updateSuggestions(result);
            }).catch(() => undefined)
        ]);
    }).finally(() => {
        loading.value = false;
    });
}

function sync(): void {
    Object.assign(ssl, ctx.ssl.getSslSettings());
}

function toggleSslErrorRecording(): void {
    const requestId = ++recordingRequestId;
    const requestedEnabled = ssl.recordingEnabled === true;
    ctx.ssl.setSslErrorRecordingEnabled(requestedEnabled).then(() => {
        if (requestId !== recordingRequestId) {
            return;
        }
        sync();
        ctx.sslSuggestions.resetSuggestions();
        updateSuggestions({ domainsIps: [], modules: [] });
    }).catch((error) => {
        if (requestId !== recordingRequestId) {
            return;
        }
        sync();
        ctx.notifications.error('ADMINCONSOLE.SSL_FAILS.NOTIFICATION.ERROR_SAVE_RECORDING', error);
    });
}

const filteredApps = computed(() => {
    const appTerm = appSearch.value.trim().toLowerCase();
    return !appTerm ? appFilteredTableData.value : appFilteredTableData.value.filter((entry) =>
        ['name', 'devices', 'domainsIps'].some((prop) => String(entry[prop] || '').toLowerCase().includes(appTerm)));
});
const filteredDomains = computed(() => {
    const domainTerm = domainSearch.value.trim().toLowerCase();
    return !domainTerm ? domainFilteredTableData.value : domainFilteredTableData.value.filter((entry) =>
        ['domainIp', 'devices'].some((prop) => String(entry[prop] || '').toLowerCase().includes(domainTerm)));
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
        if (entry.enabledModule) {
            return entry.enabledModule;
        }
        return entry.enabledWhitelist ? '\uffff' : '';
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

const selectedVisibleApps = computed(() => visibleApps.value.filter((item) => item._checked && !item.enabled));
const selectedVisibleDomains = computed(() => visibleDomains.value.filter((item) => item._checked));

watch([appSearch, appPageSize, appSort.sortState], () => {
    appPage.value = 1;
});
watch([domainSearch, domainPageSize, domainSort.sortState], () => {
    domainPage.value = 1;
});

function toggleAppEditMode(): void {
    appEditMode.value = !appEditMode.value;
    if (!appEditMode.value) {
        appFilteredTableData.value.forEach((entry) => {
            entry._checked = false;
        });
    }
}

function toggleDomainEditMode(): void {
    domainEditMode.value = !domainEditMode.value;
    if (!domainEditMode.value) {
        domainFilteredTableData.value.forEach((entry) => {
            entry._checked = false;
        });
    }
}

async function markAsTrusted(): Promise<void> {
    if (savingApps.value) return;
    const selected = selectedVisibleApps.value;
    savingApps.value = true;
    try {
        await Promise.all(selected.map(async (item) => {
            try {
                await ctx.trustedApps.toggleAppModule({ ...item, enabled: true } as TrustedAppModule);
                item.enabled = true;
                item._checked = false;
            } catch (error) {
                ctx.notifications.error('ADMINCONSOLE.TRUSTED_APPS.NOTIFICATION.ERROR_SAVE', error);
            }
        }));
    } finally {
        savingApps.value = false;
    }
}

function getSelectedConnections(): Array<Record<string, any>> {
    return selectedVisibleDomains.value;
}

function getSelectedDomains(connections: Array<Record<string, any>>): string {
    return connections.map((connection) => connection.domainIp).join('\n');
}

function sameDomain(a: string, b: string): boolean {
    if (a.indexOf('.') === -1 || b.indexOf('.') === -1) {
        return false;
    }
    return a === b || a.endsWith('.' + b);
}

function updateDomainSuggestions(domainsIps: string[], savedModuleName?: string): void {
    suggestions.value.domainsIps.forEach((connection) => {
        if (domainsIps.find((domainIp) => sameDomain(String(connection.domainIp), domainIp))) {
            if (savedModuleName) {
                connection.enabledModule = savedModuleName;
            } else {
                connection.enabledWhitelist = true;
            }
            connection._checked = false;
        }
    });
    domainFilteredTableData.value = translateDateTimes(JSON.parse(JSON.stringify(suggestions.value.domainsIps)));
}

function newTrustedApp(): void {
    const connections = getSelectedConnections();
    const domainsAndIps = getSelectedDomains(connections);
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
    ctx.dialogService.openTrustedAppAdd(module).then((response: any) => {
        const savedModule = response && response.data ? response.data : response;
        if (savedModule) {
            updateDomainSuggestions(savedModule.whitelistedDomainsIps || domainsIps.split('\n'), savedModule.name);
        }
    }).catch(() => undefined);
}

function addDomainToApp(): void {
    const selectedDomains = getSelectedConnections();
    ctx.dialogService.openAddDomainToApp(appModules.value, suggestions.value, selectedDomains).then((savedModule: any) => {
        if (savedModule) {
            updateDomainSuggestions(savedModule.whitelistedDomainsIps || [], savedModule.name);
        }
    }).catch(() => undefined);
}

function addToExceptionList(): void {
    const connections = getSelectedConnections();
    const domainsIps = getSelectedDomains(connections);
    const module = { label: '', domainsText: domainsIps };
    ctx.dialogService.openTrustedDomainAddEdit(module).then(() => {
        updateDomainSuggestions(module.domainsText.split('\n'));
    }).catch(() => undefined);
}

function domainAction(): void {
    const action = domainActionSelect.value;
    if (action === 'NEW') {
        newTrustedApp();
    } else if (action === 'APP') {
        addDomainToApp();
    } else if (action === 'WHITELIST') {
        addToExceptionList();
    }
    domainActionSelect.value = '';
}

function clearErrors(): void {
    ctx.ssl.clearErrors().then(() => {
        ctx.sslSuggestions.resetSuggestions();
        updateSuggestions(ctx.sslSuggestions.getSuggestions() || { domainsIps: [], modules: [] });
    }).catch(() => undefined);
}

onMounted(loadAll);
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
        </div>

        <template v-if="ssl.recordingEnabled">
            <p v-if="suggestions.modules.length === 0 && suggestions.domainsIps.length === 0" class="settings-info-text">
                {{ i18n.t('ADMINCONSOLE.SSL_FAILS.DESCRIPTION_NO_ERRORS') }}
            </p>
            <p v-else class="settings-info-text">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.RECORDING_RECORDED') }}</p>

            <template v-if="suggestions.modules.length > 0">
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
                        <thead>
                            <tr>
                                <th v-if="appEditMode" class="settings-col-check"></th>
                                <th @click.self="appSort.changeOrder('name')" class="settings-sort-header hide-sm" :aria-sort="appSort.ariaSort('name')">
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
                                <th @click.self="appSort.changeOrder('domainsIps')" class="settings-sort-header" :aria-sort="appSort.ariaSort('domainsIps')">
                                    <button type="button" class="settings-sort-button" @click="appSort.changeOrder('domainsIps')">
                                        {{ i18n.t('ADMINCONSOLE.SSL_FAILS.TABLE_APP.COLUMN.DOMAINS') }}
                                        <span class="settings-sort-indicator" aria-hidden="true">{{ appSort.sortIndicator('domainsIps') }}</span>
                                    </button>
                                </th>
                                <th @click.self="appSort.changeOrder('lastSeen')" class="settings-sort-header hide-sm" :aria-sort="appSort.ariaSort('lastSeen')">
                                    <button type="button" class="settings-sort-button" @click="appSort.changeOrder('lastSeen')">
                                        {{ i18n.t('ADMINCONSOLE.SSL_FAILS.TABLE_APP.COLUMN.LAST_SEEN') }}
                                        <span class="settings-sort-indicator" aria-hidden="true">{{ appSort.sortIndicator('lastSeen') }}</span>
                                    </button>
                                </th>
                                <th @click.self="appSort.changeOrder('enabled')" class="settings-sort-header" :aria-sort="appSort.ariaSort('enabled')">
                                    <button type="button" class="settings-sort-button" @click="appSort.changeOrder('enabled')">
                                        {{ i18n.t('ADMINCONSOLE.SSL_FAILS.TABLE_APP.COLUMN.TRUSTED') }}
                                        <span class="settings-sort-indicator" aria-hidden="true">{{ appSort.sortIndicator('enabled') }}</span>
                                    </button>
                                </th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr v-if="!loading && visibleApps.length === 0">
                                <td :colspan="appEditMode ? 6 : 5" class="settings-empty">{{ i18n.t('ADMINCONSOLE.TABLE.EMPTY') }}</td>
                            </tr>
                            <tr v-for="entry in visibleApps" :key="entry.id">
                                <td v-if="appEditMode" class="settings-col-check">
                                    <input v-model="entry._checked" type="checkbox" :disabled="entry.enabled || savingApps" :aria-label="entry.name">
                                </td>
                                <td class="hide-sm">
                                    <img src="/img/icons/ic_list_black.svg" alt="" aria-hidden="true" class="settings-table-icon"
                                         :class="{ 'settings-icon-orange': entry.enabled }"
                                         :title="i18n.t(entry.enabled ? 'ADMINCONSOLE.SSL_FAILS.TOOLTIP.APP_ENABLED' : 'ADMINCONSOLE.SSL_FAILS.TOOLTIP.APP_DISABLED')">
                                    {{ entry.name }}
                                </td>
                                <td>{{ entry.devices }}</td>
                                <td>{{ entry.domainsIps }}</td>
                                <td class="hide-sm">{{ entry.translatedDateTime }}</td>
                                <td>
                                    <img v-if="entry.enabled" src="/img/icons/ic_check_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-status-ok">
                                    <img v-else src="/img/icons/ic_close_black_24px.svg" alt="" aria-hidden="true" class="settings-table-icon settings-status-error">
                                </td>
                            </tr>
                        </tbody>
                    </table>
                </div>
            </template>

            <template v-if="suggestions.domainsIps.length > 0">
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
                        <thead>
                            <tr>
                                <th v-if="domainEditMode" class="settings-col-check"></th>
                                <th @click.self="domainSort.changeOrder('domainIp')" class="settings-sort-header hide-sm" :aria-sort="domainSort.ariaSort('domainIp')">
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
                                <th @click.self="domainSort.changeOrder('lastSeen')" class="settings-sort-header hide-sm" :aria-sort="domainSort.ariaSort('lastSeen')">
                                    <button type="button" class="settings-sort-button" @click="domainSort.changeOrder('lastSeen')">
                                        {{ i18n.t('ADMINCONSOLE.SSL_FAILS.TABLE_DOMAIN.COLUMN.LAST_SEEN') }}
                                        <span class="settings-sort-indicator" aria-hidden="true">{{ domainSort.sortIndicator('lastSeen') }}</span>
                                    </button>
                                </th>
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
                                <td :colspan="domainEditMode ? 5 : 4" class="settings-empty">{{ i18n.t('ADMINCONSOLE.TABLE.EMPTY') }}</td>
                            </tr>
                            <tr v-for="entry in visibleDomains" :key="entry.domainIp">
                                <td v-if="domainEditMode" class="settings-col-check">
                                    <input v-model="entry._checked" type="checkbox" :aria-label="entry.domainIp">
                                </td>
                                <td class="hide-sm">
                                    <img src="/img/icons/ic_list_black.svg" alt="" aria-hidden="true" class="settings-table-icon"
                                         :class="{ 'settings-icon-orange': entry.enabledModule || entry.enabledWhitelist }">
                                    {{ entry.domainIp }}
                                </td>
                                <td>{{ entry.devices }}</td>
                                <td class="hide-sm">{{ entry.translatedDateTime }}</td>
                                <td>
                                    <span v-if="!entry.enabledModule && !entry.enabledWhitelist">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TABLE_DOMAIN.NO_ACTION') }}</span>
                                    <span v-if="entry.enabledModule">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TABLE_DOMAIN.ADDED_TO_APP', { module: entry.enabledModule }) }}</span>
                                    <span v-if="entry.enabledModule && entry.enabledWhitelist">, </span>
                                    <span v-if="entry.enabledWhitelist">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TABLE_DOMAIN.WHITELIST_ENABLED') }}</span>
                                </td>
                            </tr>
                        </tbody>
                    </table>
                </div>
            </template>

            <div v-if="suggestions.modules.length > 0 || suggestions.domainsIps.length > 0" class="settings-inline-actions">
                <button type="button" class="eb-button eb-button-danger-outline" @click="clearErrors">
                    {{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.CLEAR_ERRORS') }}
                </button>
            </div>
        </template>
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
