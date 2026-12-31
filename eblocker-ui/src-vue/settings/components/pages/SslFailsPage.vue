<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { inject, onMounted, reactive, ref } from 'vue';
import { settingsContextKey } from '../../context';
import { formatLocaleDate } from '../../services/utils';
import type { TrustedAppModule } from '../../types';
import HelpIcon from '../HelpIcon.vue';
import SafeRichText from '../SafeRichText.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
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
    applyFilters();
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

const filteredApps = ref<Array<Record<string, any>>>([]);
const filteredDomains = ref<Array<Record<string, any>>>([]);

function applyFilters(): void {
    const appTerm = appSearch.value.trim().toLowerCase();
    filteredApps.value = !appTerm ? appFilteredTableData.value : appFilteredTableData.value.filter((entry) =>
        ['name', 'devices', 'domainsIps'].some((prop) => String(entry[prop] || '').toLowerCase().includes(appTerm)));
    const domainTerm = domainSearch.value.trim().toLowerCase();
    filteredDomains.value = !domainTerm ? domainFilteredTableData.value : domainFilteredTableData.value.filter((entry) =>
        ['domainIp', 'devices'].some((prop) => String(entry[prop] || '').toLowerCase().includes(domainTerm)));
}

function toggleAppEditMode(): void {
    appEditMode.value = !appEditMode.value;
    if (!appEditMode.value) {
        appFilteredTableData.value.forEach((entry) => {
            entry._checked = false;
        });
    }
    applyFilters();
}

function toggleDomainEditMode(): void {
    domainEditMode.value = !domainEditMode.value;
    if (!domainEditMode.value) {
        domainFilteredTableData.value.forEach((entry) => {
            entry._checked = false;
        });
    }
    applyFilters();
}

async function markAsTrusted(): Promise<void> {
    if (savingApps.value) return;
    const selected = filteredApps.value.filter((item) => item._checked && !item.enabled);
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
    return filteredDomains.value.filter((connection) => connection._checked);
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
    applyFilters();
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
                                :disabled="savingApps || !filteredApps.some(a => a._checked && !a.enabled)" @click="markAsTrusted">
                            {{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.MARK_TRUSTED') }}
                        </button>
                        <span v-if="loading || savingApps" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                    </div>
                    <div class="settings-action-bar-search">
                        <input v-model="appSearch" :disabled="savingApps" class="settings-input settings-input-search" type="search"
                               :placeholder="i18n.t('ADMINCONSOLE.TABLE.SEARCH_LABEL')" @input="applyFilters">
                    </div>
                    <button type="button" class="eb-button eb-button-flat" :disabled="savingApps" @click="toggleAppEditMode">
                        {{ i18n.t(appEditMode ? 'ADMINCONSOLE.TABLE.ACTION.CANCEL' : 'ADMINCONSOLE.TABLE.ACTION.EDIT') }}
                    </button>
                </div>
                <div class="settings-table-scroll">
                    <table class="settings-table">
                        <thead>
                            <tr>
                                <th v-if="appEditMode" class="settings-col-check"></th>
                                <th class="hide-sm">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TABLE_APP.COLUMN.APP') }}</th>
                                <th>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TABLE_APP.COLUMN.DEVICES') }}</th>
                                <th>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TABLE_APP.COLUMN.DOMAINS') }}</th>
                                <th class="hide-sm">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TABLE_APP.COLUMN.LAST_SEEN') }}</th>
                                <th>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TABLE_APP.COLUMN.TRUSTED') }}</th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr v-for="entry in filteredApps" :key="entry.id">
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
                                        :disabled="filteredDomains.filter(d => d._checked).length === 0" @change="domainAction">
                                    <option value="">...</option>
                                    <option value="NEW">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.NEW_APP_DEFINITION') }}</option>
                                    <option value="APP">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.ADD_DOMAINS_EXISTING_APP') }}</option>
                                    <option value="WHITELIST">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.ADD_DOMAINS_TO_WHITELIST') }}</option>
                                </select>
                            </label>
                        </template>
                    </div>
                    <div class="settings-action-bar-search">
                        <input v-model="domainSearch" class="settings-input settings-input-search" type="search"
                               :placeholder="i18n.t('ADMINCONSOLE.TABLE.SEARCH_LABEL')" @input="applyFilters">
                    </div>
                    <button type="button" class="eb-button eb-button-flat" @click="toggleDomainEditMode">
                        {{ i18n.t(domainEditMode ? 'ADMINCONSOLE.TABLE.ACTION.CANCEL' : 'ADMINCONSOLE.TABLE.ACTION.EDIT') }}
                    </button>
                </div>
                <div class="settings-table-scroll">
                    <table class="settings-table">
                        <thead>
                            <tr>
                                <th v-if="domainEditMode" class="settings-col-check"></th>
                                <th class="hide-sm">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TABLE_DOMAIN.COLUMN.DOMAIN') }}</th>
                                <th>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TABLE_DOMAIN.COLUMN.DEVICES') }}</th>
                                <th class="hide-sm">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TABLE_DOMAIN.COLUMN.LAST_SEEN') }}</th>
                                <th>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TABLE_DOMAIN.COLUMN.ACTION') }}</th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr v-for="entry in filteredDomains" :key="entry.domainIp">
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
