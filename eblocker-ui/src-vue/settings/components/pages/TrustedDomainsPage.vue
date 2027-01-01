<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import { ipAddressSortKey } from '../../services/utils';
import { useTableSort } from '../../utils/tableSort';
import type { TrustedAppModule } from '../../types';
import HelpIcon from '../HelpIcon.vue';
import SslDistinctionCallout from '../SslDistinctionCallout.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const rows = ref<Array<Record<string, any>>>([]);
const searchTerm = ref('');
const editMode = ref(false);
const loading = ref(false);

const filteredRows = computed(() => {
    const term = searchTerm.value.trim().toLowerCase();
    if (!term) {
        return rows.value;
    }
    return rows.value.filter((row) =>
        ['name', 'url', 'trustedAppName'].some((prop) => String(row[prop] || '').toLowerCase().includes(term)));
});

type TrustedDomainsSortKey = 'name' | 'url' | 'trustedAppName' | 'enabled';
const tableSort = useTableSort<TrustedDomainsSortKey>();
const sortedRows = computed(() => tableSort.sortRows(filteredRows.value, (row, key) => {
    if (key === 'enabled') {
        return row.enabled === true ? 1 : 0;
    }
    if (key === 'url') {
        return ipAddressSortKey(String(row.url || ''));
    }
    return String(row[key] || '');
}));

function isDeletable(row: Record<string, any>): boolean {
    return row.deletable === true;
}

function toggleEditMode(): void {
    editMode.value = !editMode.value;
    if (!editMode.value) {
        rows.value.forEach((row) => {
            row._checked = false;
        });
    }
}

const selectedDeletable = computed(() => filteredRows.value.filter((row) => row._checked && isDeletable(row)));

async function getEnabledDomains(reload: boolean = false): Promise<void> {
    loading.value = true;
    try {
        const response = await ctx.trustedDomains.getEnabledDomains(reload);
        const enabledModules = response.data || [];
        const newRows: Array<Record<string, any>> = [];
        enabledModules.forEach((enabledModule: TrustedAppModule) => {
            (enabledModule.whitelistedDomainsIps || []).forEach((domainIp) => {
                const labels = enabledModule.labels || {};
                const name = labels[domainIp] !== undefined ? labels[domainIp] : enabledModule.name;
                const isSingle = ctx.trustedDomains.isSingleEntriesModule(enabledModule);
                newRows.push({
                    name,
                    url: domainIp,
                    trustedAppName: enabledModule.hidden ? undefined : enabledModule.name,
                    deletable: isSingle,
                    enabled: enabledModule.enabled,
                    statusSort: enabledModule.builtin && !isSingle ? 1 : 0,
                    builtin: enabledModule.builtin === true && !isSingle,
                    _checked: false
                });
            });
        });
        rows.value = newRows;
    } catch (e) {
        ctx.logger.error('Could not load trusted domains', e);
    } finally {
        loading.value = false;
    }
}

function newDomain(): void {
    const module = { label: '', domainsText: '' };
    ctx.dialogService.openTrustedDomainAddEdit(module).then(() => {
        ctx.trustedDomains.invalidateCache();
        getEnabledDomains(true);
    }).catch(() => undefined);
}

function deleteSelected(): void {
    const selected = selectedDeletable.value;
    if (selected.length === 0) {
        return;
    }
    ctx.dialogService.confirm({
        titleKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_TRUSTED_DOMAINS_CONFIRM.TITLE',
        textKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_TRUSTED_DOMAINS_CONFIRM.TEXT',
        okKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_TRUSTED_DOMAINS_CONFIRM.ACTION.OK',
        cancelKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_TRUSTED_DOMAINS_CONFIRM.ACTION.CANCEL',
        danger: true
    }).then(async () => {
        const payload = selected.map((row) => ({ name: row.name, url: row.url }));
        try {
            await ctx.trustedDomains.deleteAllDomains(payload);
        } catch (e) {
            ctx.logger.error('Could not delete trusted domains', e);
        }
        await getEnabledDomains(true);
    }).catch(() => undefined);
}

onMounted(() => {
    getEnabledDomains(true);
});
</script>

<template>
    <div class="settings-child-view settings-trusted-domains">
        <HelpIcon template="app/components/ssl/trustedDomains/help-ssl-domains.template.html" />
        <SslDistinctionCallout />
        <div class="settings-action-bar">
            <div class="settings-action-bar-left">
                <button v-if="!editMode" type="button" class="eb-button eb-button-primary" @click="newDomain">
                    {{ i18n.t('ADMINCONSOLE.TRUSTED_DOMAINS.ACTION.ADD') }}
                </button>
                <button v-else type="button" class="eb-button eb-button-danger-outline" :disabled="selectedDeletable.length === 0" @click="deleteSelected">
                    {{ i18n.t('ADMINCONSOLE.TRUSTED_DOMAINS.ACTION.REMOVE', { num: selectedDeletable.length }) }}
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
        <div class="settings-table-scroll">
            <table class="settings-table">
                <thead>
                    <tr>
                        <th v-if="editMode" class="settings-col-check"></th>
                        <th aria-hidden="true"><img src="/img/icons/ic_web_asset_black.svg" alt="" class="settings-table-header-icon"></th>
                        <th @click.self="tableSort.changeOrder('name')" class="settings-sort-header hide-sm" :aria-sort="tableSort.ariaSort('name')">
                            <button type="button" class="settings-sort-button" @click="tableSort.changeOrder('name')">
                                {{ i18n.t('ADMINCONSOLE.TRUSTED_DOMAINS.TABLE.COLUMN.NAME') }}
                                <span class="settings-sort-indicator" aria-hidden="true">{{ tableSort.sortIndicator('name') }}</span>
                            </button>
                        </th>
                        <th @click.self="tableSort.changeOrder('url')" class="settings-sort-header" :aria-sort="tableSort.ariaSort('url')">
                            <button type="button" class="settings-sort-button" @click="tableSort.changeOrder('url')">
                                {{ i18n.t('ADMINCONSOLE.TRUSTED_DOMAINS.TABLE.COLUMN.DOMAIN') }}
                                <span class="settings-sort-indicator" aria-hidden="true">{{ tableSort.sortIndicator('url') }}</span>
                            </button>
                        </th>
                        <th @click.self="tableSort.changeOrder('trustedAppName')" class="settings-sort-header hide-sm" :aria-sort="tableSort.ariaSort('trustedAppName')">
                            <button type="button" class="settings-sort-button" @click="tableSort.changeOrder('trustedAppName')">
                                {{ i18n.t('ADMINCONSOLE.TRUSTED_DOMAINS.TABLE.COLUMN.APP') }}
                                <span class="settings-sort-indicator" aria-hidden="true">{{ tableSort.sortIndicator('trustedAppName') }}</span>
                            </button>
                        </th>
                        <th @click.self="tableSort.changeOrder('enabled')" class="settings-sort-header" :aria-sort="tableSort.ariaSort('enabled')">
                            <button type="button" class="settings-sort-button" @click="tableSort.changeOrder('enabled')">
                                {{ i18n.t('ADMINCONSOLE.TRUSTED_DOMAINS.TABLE.COLUMN.STATUS') }}
                                <span class="settings-sort-indicator" aria-hidden="true">{{ tableSort.sortIndicator('enabled') }}</span>
                            </button>
                        </th>
                    </tr>
                </thead>
                <tbody>
                    <tr v-if="sortedRows.length === 0 && !loading">
                        <td :colspan="editMode ? 6 : 5" class="settings-empty">{{ i18n.t('ADMINCONSOLE.TABLE.EMPTY') }}</td>
                    </tr>
                    <tr v-for="(row, index) in sortedRows" :key="index">
                        <td v-if="editMode" class="settings-col-check">
                            <input v-model="row._checked" type="checkbox" :disabled="!isDeletable(row)" :aria-label="row.name">
                        </td>
                        <td>
                            <img v-if="!row.builtin" src="/img/icons/ic_web_asset_black.svg" alt="" aria-hidden="true"
                                 class="settings-table-icon" :class="{ 'settings-icon-orange': row.enabled }"
                                 :title="i18n.t('ADMINCONSOLE.TRUSTED_DOMAINS.TOOLTIP.USER_DEFINED')">
                            <img v-else src="/img/icons/eblocker.svg" alt="" aria-hidden="true"
                                 class="settings-table-icon" :class="{ 'settings-icon-orange': row.enabled }"
                                 :title="i18n.t('ADMINCONSOLE.TRUSTED_DOMAINS.TOOLTIP.BUILTIN')">
                        </td>
                        <td class="hide-sm">{{ row.name }}</td>
                        <td>{{ row.url }}</td>
                        <td class="hide-sm">{{ row.trustedAppName }}</td>
                        <td>
                            <img v-if="row.enabled" src="/img/icons/ic_check_black.svg" alt="" aria-hidden="true"
                                 class="settings-table-icon settings-status-ok" :title="i18n.t('ADMINCONSOLE.TRUSTED_DOMAINS.TOOLTIP.ENABLED')">
                            <img v-else src="/img/icons/ic_close_black_24px.svg" alt="" aria-hidden="true"
                                 class="settings-table-icon settings-status-error">
                        </td>
                    </tr>
                </tbody>
            </table>
        </div>
    </div>
</template>
