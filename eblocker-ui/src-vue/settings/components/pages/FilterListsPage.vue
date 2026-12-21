<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import { formatLocaleDate } from '../../services/utils';
import type { BlockerData, UserProfileData } from '../../types';
import HelpIcon from '../HelpIcon.vue';

const props = defineProps<{ state?: { name: string } }>();
const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

const filterType = computed(() => {
    const name = props.state ? props.state.name : ctx.router.current.value.name;
    return name === 'whitelists' ? 'whitelist' : 'blacklist';
});
const prefix = computed(() => filterType.value === 'whitelist' ? 'WHITELISTS' : 'BLACKLISTS');
const listState = computed(() => filterType.value === 'whitelist' ? 'whitelists' : 'blacklists');
const detailsState = computed(() => filterType.value === 'whitelist' ? 'whitelistdetails' : 'blacklistdetails');
const profiles = ref<UserProfileData[]>([]);
const tableData = ref<BlockerData[]>([]);
const loading = ref(false);
const searchTerm = ref('');
const editMode = ref(false);
let statusInterval: ReturnType<typeof setInterval> | undefined;

const filteredList = computed(() => {
    const term = searchTerm.value.trim().toLowerCase();
    if (!term) {
        return tableData.value;
    }
    return tableData.value.filter((entry) =>
        [entry.localizedName, entry.localizedDescription, entry.lastUpdateDisplay]
            .some((value) => String(value || '').toLowerCase().includes(term)));
});

function normalizeList(list: BlockerData, profilesList: UserProfileData[]): BlockerData {
    const lang = i18n.locale.value;
    if (list.name && typeof list.name === 'object' && list.name[lang] !== undefined) {
        list.localizedName = list.name[lang];
        list.localizedDescription = list.description && typeof list.description === 'object'
            ? (list.description[lang] || list.description.en || '')
            : String(list.description || '');
    } else {
        list.localizedName = typeof list.name === 'string' ? list.name : '';
        list.localizedDescription = typeof list.description === 'string' ? list.description : '';
    }
    list.assignedToProfile = [];
    list.lastUpdateDisplay = formatLocaleDate(list.lastUpdate, prefix.value + '.DATE_FORMAT', i18n);
    list.dateFormat = prefix.value + '.DATE_FORMAT';
    profilesList.forEach((profile) => {
        const all = (profile.accessibleSitesPackages || []).concat(profile.inaccessibleSitesPackages || []);
        if (list.id !== undefined && all.indexOf(list.id) > -1) {
            list.assignedToProfile!.push(profile);
        }
    });
    return list;
}

function loadAllFilterLists(): void {
    loading.value = true;
    ctx.filterService.invalidateCache();
    ctx.blockers.getBlockers(true, { params: { type: 'DOMAIN', category: 'PARENTAL_CONTROL' } }).then((response) => {
        const lists = (response.data || []).filter((el) => el.category === 'PARENTAL_CONTROL' && el.filterType === filterType.value);
        tableData.value = lists.map((list) => normalizeList(list, profiles.value))
            .sort((a, b) => String(a.localizedName || '').localeCompare(String(b.localizedName || '')));
    }).catch(() => undefined).finally(() => {
        loading.value = false;
    });
}

function updateStatus(): void {
    ctx.blockers.getBlockers(true, { params: { type: 'DOMAIN', category: 'PARENTAL_CONTROL', includeContent: false } }).then((response) => {
        (response.data || []).forEach((blocker) => {
            if (blocker.url !== undefined) {
                const item = tableData.value.find((entry) => entry.id === blocker.id);
                if (item) {
                    item.updateStatus = blocker.updateStatus;
                }
            }
        });
    }).catch(() => undefined);
}

function isFilterlistDeletable(value: BlockerData): boolean {
    return value.providedByEblocker !== true &&
        (!value.assignedToProfile || value.assignedToProfile.length === 0) &&
        value.filterType === filterType.value;
}

function openList(list: BlockerData): void {
    if (editMode.value) {
        return;
    }
    ctx.router.goToState(detailsState.value, {
        entry: list,
        getTableData: () => filteredList.value
    });
}

function newFilterList(): void {
    const newList = {
        category: 'PARENTAL_CONTROL',
        providedByEblocker: false,
        enabled: true,
        filterType: filterType.value
    };
    ctx.dialogService.openFilterAdd(newList, filterType.value).then(() => loadAllFilterLists()).catch(() => undefined);
}

function toggleEditMode(): void {
    editMode.value = !editMode.value;
    if (!editMode.value) {
        tableData.value.forEach((entry) => {
            entry._checked = false;
        });
    }
}

const selectedDeletable = computed(() => filteredList.value.filter((entry) => entry._checked && isFilterlistDeletable(entry)));

function deleteSelected(): void {
    const selected = selectedDeletable.value;
    if (selected.length === 0) {
        return;
    }
    ctx.dialogService.confirm({
        titleKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_' + prefix.value + '_CONFIRM.TITLE',
        textKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_' + prefix.value + '_CONFIRM.TEXT',
        okKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_' + prefix.value + '_CONFIRM.ACTION.OK',
        cancelKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_' + prefix.value + '_CONFIRM.ACTION.CANCEL',
        danger: true
    }).then(async () => {
        for (const entry of selected) {
            try {
                await ctx.blockers.deleteBlocker(entry.id);
            } catch (e) {
                ctx.logger.error('Could not delete list', e);
            }
        }
        loadAllFilterLists();
    }).catch(() => undefined);
}

function isUpdating(entry: BlockerData): boolean {
    return entry.providedByEblocker !== true && entry.url !== undefined && entry.content === undefined &&
        (entry.updateStatus === 'INITIAL_UPDATE' || entry.updateStatus === 'UPDATE');
}

function isDownloadList(entry: BlockerData): boolean {
    return entry.providedByEblocker !== true && entry.url !== undefined && entry.content === undefined;
}

function isLocalList(entry: BlockerData): boolean {
    return entry.providedByEblocker !== true && entry.url === undefined && entry.content !== undefined;
}

onMounted(() => {
    ctx.profiles.getAll(true).then((response) => {
        profiles.value = response.data;
        loadAllFilterLists();
    }).catch(() => loadAllFilterLists());
    statusInterval = setInterval(updateStatus, 3000);
});

onBeforeUnmount(() => {
    if (statusInterval !== undefined) {
        clearInterval(statusInterval);
        statusInterval = undefined;
    }
});
</script>

<template>
    <div class="settings-child-view">
        <HelpIcon :template="'app/components/parentalControl/' + listState + '/help-' + filterType + '.template.html'" />
        <div class="settings-action-bar">
            <div class="settings-action-bar-left">
                <button v-if="!editMode" type="button" class="eb-button eb-button-primary" @click="newFilterList">
                    {{ i18n.t('ADMINCONSOLE.' + prefix + '.ACTION.ADD') }}
                </button>
                <button v-else type="button" class="eb-button eb-button-danger-outline" :disabled="selectedDeletable.length === 0" @click="deleteSelected">
                    {{ i18n.t('ADMINCONSOLE.' + prefix + '.ACTION.REMOVE') }}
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
                        <th aria-hidden="true">
                            <img :src="filterType === 'whitelist' ? '/img/icons/ic_check_black.svg' : '/img/icons/eblocker-blocked-24px-2.svg'"
                                 alt="" class="settings-table-header-icon">
                        </th>
                        <th>{{ i18n.t('ADMINCONSOLE.' + prefix + '.TABLE.COLUMN.NAME') }}</th>
                        <th class="hide-sm">{{ i18n.t('ADMINCONSOLE.' + prefix + '.TABLE.COLUMN.DESCRIPTION') }}</th>
                        <th class="hide-sm">{{ i18n.t('ADMINCONSOLE.' + prefix + '.TABLE.COLUMN.LAST_MODIFIED') }}</th>
                    </tr>
                </thead>
                <tbody>
                    <tr v-if="filteredList.length === 0 && !loading">
                        <td :colspan="editMode ? 5 : 4" class="settings-empty">{{ i18n.t('ADMINCONSOLE.TABLE.EMPTY') }}</td>
                    </tr>
                    <tr v-for="entry in filteredList" :key="String(entry.id)" class="settings-clickable-row" @click="openList(entry)">
                        <td v-if="editMode" class="settings-col-check" @click.stop>
                            <input v-model="entry._checked" type="checkbox" :disabled="!isFilterlistDeletable(entry)" :aria-label="entry.localizedName">
                        </td>
                        <td :title="i18n.t('ADMINCONSOLE.' + prefix + '.TOOLTIP.NUM_ASSIGNED', { num: (entry.assignedToProfile || []).length })">
                            <span v-if="isUpdating(entry)" class="eb-spinner eb-spinner-tiny" aria-hidden="true"></span>
                            <img v-else-if="isDownloadList(entry)" src="/img/icons/baseline-cloud_download.svg" alt="" aria-hidden="true"
                                 class="settings-table-icon" :class="{ 'settings-icon-orange': (entry.assignedToProfile || []).length > 0 }">
                            <img v-else-if="isLocalList(entry)" src="/img/icons/ic_list_black.svg" alt="" aria-hidden="true"
                                 class="settings-table-icon" :class="{ 'settings-icon-orange': (entry.assignedToProfile || []).length > 0 }">
                            <img v-else src="/img/icons/eblocker.svg" alt="" aria-hidden="true"
                                 class="settings-table-icon" :class="{ 'settings-icon-orange': (entry.assignedToProfile || []).length > 0 }">
                        </td>
                        <td>{{ i18n.t(entry.localizedName || '') }}</td>
                        <td class="hide-sm">{{ entry.localizedDescription }}</td>
                        <td class="hide-sm">{{ entry.lastUpdateDisplay }}</td>
                    </tr>
                </tbody>
            </table>
        </div>
    </div>
</template>
