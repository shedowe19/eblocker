<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import { getIdFromParam } from '../../router';
import { useTableSort } from '../../utils/tableSort';
import type { TrustedAppModule } from '../../types';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const modules = ref<TrustedAppModule[]>([]);
const loading = ref(false);
const searchTerm = ref('');
const editMode = ref(false);
const updatesAvailable = ref(false);

const filteredModules = computed(() => {
    const term = searchTerm.value.trim().toLowerCase();
    if (!term) {
        return modules.value;
    }
    return modules.value.filter((module) =>
        [module.name, module.localizedDescription, module.domainsIps]
            .some((value) => String(value || '').toLowerCase().includes(term)));
});

type TrustedAppsSortKey = 'name' | 'localizedDescription' | 'domainsIps' | 'status';
const tableSort = useTableSort<TrustedAppsSortKey>();
const sortedModules = computed(() => tableSort.sortRows(filteredModules.value, (module, key) =>
    key === 'status' ? statusText(module) : String((module as Record<string, any>)[key] || '')));

function isDeletable(module: TrustedAppModule): boolean {
    return (!module.builtin && !module.hidden) || (module.builtin === true && module.modified === true);
}

function isSelectable(module: TrustedAppModule): boolean {
    return isDeletable(module);
}

async function getAllModules(reload: boolean = false): Promise<void> {
    loading.value = true;
    try {
        const response = await ctx.trustedApps.getAll(reload);
        const all = response.data || [];
        updatesAvailable.value = all.some((module) => !module.hidden && module.updatedVersionAvailable === true);
        modules.value = all.filter((module) => !module.hidden);
    } catch (e) {
        ctx.logger.error('Could not load trusted apps', e);
    } finally {
        loading.value = false;
    }
}

function toggleEditMode(): void {
    editMode.value = !editMode.value;
    if (!editMode.value) {
        modules.value.forEach((module) => {
            module._checked = false;
        });
    }
}

const selectedDeletable = computed(() => filteredModules.value.filter((module) => module._checked && isDeletable(module)));

function deleteSelected(): void {
    const selected = selectedDeletable.value;
    if (selected.length === 0) {
        return;
    }
    ctx.dialogService.confirm({
        titleKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_TRUSTED_APPS_CONFIRM.TITLE',
        textKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_TRUSTED_APPS_CONFIRM.TEXT',
        okKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_TRUSTED_APPS_CONFIRM.ACTION.OK',
        cancelKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_TRUSTED_APPS_CONFIRM.ACTION.CANCEL',
        danger: true
    }).then(async () => {
        for (const module of selected) {
            try {
                if (module.builtin) {
                    await ctx.trustedApps.reset(module.id);
                } else {
                    await ctx.trustedApps.deleteById(module.id);
                }
            } catch (e) {
                ctx.logger.error('Could not remove trusted app', e);
            }
        }
        await getAllModules(true);
    }).catch(() => undefined);
}

function openApp(module: TrustedAppModule): void {
    if (editMode.value) {
        return;
    }
    ctx.router.goToState('trustedappsdetails', { entry: module });
}

function newAppDefinition(): void {
    const module = {
        blacklistedDomains: [],
        builtin: false,
        domainUrls: [],
        whitelistedIPs: [],
        domainsIps: '',
        enabledPerDefault: false,
        hidden: false,
        enabled: false,
        modified: true
    };
    ctx.dialogService.openTrustedAppAdd(module).then(() => {
        getAllModules(true);
    }).catch(() => undefined);
}

function onChangeEnabled(module: TrustedAppModule): void {
    ctx.trustedApps.toggleAppModule(module).catch((error) => {
        module.enabled = !module.enabled;
        ctx.notifications.error('ADMINCONSOLE.TRUSTED_APPS.NOTIFICATION.ERROR_SAVE', error);
    });
}

function statusText(module: TrustedAppModule): string {
    if (!module.builtin) {
        return i18n.t('ADMINCONSOLE.TRUSTED_APPS.DETAILS.STATUS.USER_DEFINED');
    }
    if (module.modified) {
        return i18n.t('ADMINCONSOLE.TRUSTED_APPS.DETAILS.STATUS.BUILTIN') + ' ' +
            i18n.t('ADMINCONSOLE.TRUSTED_APPS.DETAILS.STATUS.AND') + ' ' +
            i18n.t('ADMINCONSOLE.TRUSTED_APPS.DETAILS.STATUS.MODIFIED');
    }
    return i18n.t('ADMINCONSOLE.TRUSTED_APPS.DETAILS.STATUS.BUILTIN');
}

onMounted(async () => {
    await getAllModules(true);
    const id = getIdFromParam(ctx.router.current.value.params);
    if (id !== undefined) {
        const entry = modules.value.find((module) => String(module.id) === String(id));
        if (entry) {
            ctx.router.goToState('trustedappsdetails', { entry });
        }
    }
});
</script>

<template>
    <div class="settings-child-view settings-trusted-apps">
        <HelpIcon template="app/components/ssl/trustedApps/help-ssl-apps.template.html" />
        <div v-if="updatesAvailable" class="settings-warning-banner">
            <img src="/img/icons/ic_warning.svg" alt="" aria-hidden="true">
            <span>{{ i18n.t('ADMINCONSOLE.TRUSTED_APPS.UPDATE_WARNING') }}</span>
        </div>
        <div class="settings-action-bar">
            <div class="settings-action-bar-left">
                <button v-if="!editMode" type="button" class="eb-button eb-button-primary" @click="newAppDefinition">
                    {{ i18n.t('ADMINCONSOLE.TRUSTED_APPS.ACTION.ADD') }}
                </button>
                <button v-else type="button" class="eb-button eb-button-danger-outline" :disabled="selectedDeletable.length === 0" @click="deleteSelected">
                    {{ i18n.t('ADMINCONSOLE.TRUSTED_APPS.ACTION.REMOVE', { num: selectedDeletable.length }) }}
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
                        <th aria-hidden="true"><img src="/img/icons/ic_apps_black.svg" alt="" class="settings-table-header-icon"></th>
                        <th @click.self="tableSort.changeOrder('name')" class="settings-sort-header" :aria-sort="tableSort.ariaSort('name')">
                            <button type="button" class="settings-sort-button" @click="tableSort.changeOrder('name')">
                                {{ i18n.t('ADMINCONSOLE.TRUSTED_APPS.TABLE.COLUMN.NAME') }}
                                <span class="settings-sort-indicator" aria-hidden="true">{{ tableSort.sortIndicator('name') }}</span>
                            </button>
                        </th>
                        <th @click.self="tableSort.changeOrder('localizedDescription')" class="settings-sort-header" :aria-sort="tableSort.ariaSort('localizedDescription')">
                            <button type="button" class="settings-sort-button" @click="tableSort.changeOrder('localizedDescription')">
                                {{ i18n.t('ADMINCONSOLE.TRUSTED_APPS.TABLE.COLUMN.DESCRIPTION') }}
                                <span class="settings-sort-indicator" aria-hidden="true">{{ tableSort.sortIndicator('localizedDescription') }}</span>
                            </button>
                        </th>
                        <th @click.self="tableSort.changeOrder('domainsIps')" class="settings-sort-header" :aria-sort="tableSort.ariaSort('domainsIps')">
                            <button type="button" class="settings-sort-button" @click="tableSort.changeOrder('domainsIps')">
                                {{ i18n.t('ADMINCONSOLE.TRUSTED_APPS.TABLE.COLUMN.DOMAINS') }}
                                <span class="settings-sort-indicator" aria-hidden="true">{{ tableSort.sortIndicator('domainsIps') }}</span>
                            </button>
                        </th>
                        <th @click.self="tableSort.changeOrder('status')" class="settings-sort-header" :aria-sort="tableSort.ariaSort('status')">
                            <button type="button" class="settings-sort-button" @click="tableSort.changeOrder('status')">
                                {{ i18n.t('ADMINCONSOLE.TRUSTED_APPS.TABLE.COLUMN.STATUS') }}
                                <span class="settings-sort-indicator" aria-hidden="true">{{ tableSort.sortIndicator('status') }}</span>
                            </button>
                        </th>
                    </tr>
                </thead>
                <tbody>
                    <tr v-if="sortedModules.length === 0 && !loading">
                        <td :colspan="editMode ? 6 : 5" class="settings-empty">{{ i18n.t('ADMINCONSOLE.TABLE.EMPTY') }}</td>
                    </tr>
                    <tr v-for="module in sortedModules" :key="String(module.id)" class="settings-clickable-row" @click="openApp(module)">
                        <td v-if="editMode" class="settings-col-check" @click.stop>
                            <input v-model="module._checked" type="checkbox" :disabled="!isSelectable(module)" :aria-label="module.name">
                        </td>
                        <td @click.stop>
                            <input type="checkbox" :checked="module.enabled === true"
                                   :aria-label="i18n.t(module.enabled ? 'ADMINCONSOLE.TRUSTED_APPS.TOOLTIP.ENABLED' : 'ADMINCONSOLE.TRUSTED_APPS.TOOLTIP.DISABLED')"
                                   @change="module.enabled = !module.enabled; onChangeEnabled(module)">
                        </td>
                        <td :title="module.builtin ? i18n.t('ADMINCONSOLE.TRUSTED_APPS.TOOLTIP.BUILTIN') : i18n.t('ADMINCONSOLE.TRUSTED_APPS.TOOLTIP.USER_DEFINED')">
                            <img src="/img/icons/ic_apps_black.svg" alt="" aria-hidden="true" class="settings-table-icon"
                                 :class="{ 'settings-icon-orange': module.enabled }">
                            {{ module.name }}
                        </td>
                        <td>{{ module.localizedDescription }}</td>
                        <td>{{ module.domainsIps }}</td>
                        <td>
                            {{ statusText(module) }}
                            <img v-if="module.updatedVersionAvailable" src="/img/icons/ic_warning.svg" alt="" aria-hidden="true"
                                 class="settings-table-icon settings-status-warn" :title="i18n.t('ADMINCONSOLE.TRUSTED_APPS.TOOLTIP.UPDATES')">
                        </td>
                    </tr>
                </tbody>
            </table>
        </div>
    </div>
</template>
