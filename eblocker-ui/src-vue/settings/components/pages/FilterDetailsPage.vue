<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue';
import { settingsContextKey } from '../../context';
import {
    filterCategoryQuery,
    filterCategoryTranslationKey,
    filterListJumpQuery,
    normalizeBlockerListId,
    normalizeFilterCategory,
    normalizeFilterType,
    readRouteQuery
} from '../../services/ruleJump';
import { formatLocaleDate } from '../../services/utils';
import type { BlockerData, DeviceData } from '../../types';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const blocker = reactive<Record<string, any>>({});
const lists = ref<BlockerData[]>([]);
const filteredTableData = ref<BlockerData[]>([]);
const searchTerm = ref('');
const editMode = ref(false);
const loading = ref(false);
const status = reactive<{ imageClass?: string; imagePath?: string }>({});
const elementHidingEnabled = ref(false);
const elementHidingLoading = ref(false);
const elementHidingError = ref(false);
const isContentCategory = computed(() => blocker.category === 'CONTENT');
let listUpdateInterval: ReturnType<typeof setInterval> | undefined;
let synthesizedNameFallback = false;

interface DetailsDeepLink {
    active: boolean;
    listId: string;
    q: string;
    highlight: string;
    term: string;
    found: boolean;
    missing: boolean;
    error: boolean;
}

const deepLink = reactive<DetailsDeepLink>({
    active: false,
    listId: '',
    q: '',
    highlight: '',
    term: '',
    found: false,
    missing: false,
    error: false
});

const searchHaystackCache = new WeakMap<BlockerData, string>();
const contentLinesCache = new WeakMap<BlockerData, Array<{ text: string; lower: string }>>();

const displayDevices = computed(() => {
    const devices = blocker.devices as DeviceData[] | undefined;
    return devices && devices.length > 0 ? devices.map((device) => device.name || device.displayName || '').join(', ') : '-';
});

function localizedText(value: unknown): string {
    if (value && typeof value === 'object') {
        const lang = i18n.locale.value;
        const record = value as Record<string, unknown>;
        const localized = record[lang] || record.en
            || Object.keys(record).map((key) => record[key]).find((entry) => typeof entry === 'string' && entry.length > 0);
        return typeof localized === 'string' ? localized : '';
    }
    return typeof value === 'string' ? value : '';
}

function entrySearchText(entry: BlockerData): string {
    const cached = searchHaystackCache.get(entry);
    if (cached !== undefined) {
        return cached;
    }
    const haystack = [
        entry.localizedName || localizedText(entry.name),
        entry.url || '',
        localizedText(entry.description),
        typeof entry.content === 'string' ? entry.content : ''
    ].join('\n').toLowerCase();
    searchHaystackCache.set(entry, haystack);
    return haystack;
}

const filteredData = computed(() => {
    const term = searchTerm.value.trim().toLowerCase();
    if (!term) {
        return filteredTableData.value;
    }
    return filteredTableData.value.filter((entry) => {
        if (isDeepLinkList(entry)) {
            return true;
        }
        return entrySearchText(entry).includes(term);
    });
});

function isDeepLinkList(entry: BlockerData): boolean {
    return deepLink.active && deepLink.listId !== '' && String(entry.id ?? '') === deepLink.listId;
}

function contentLines(entry: BlockerData): Array<{ text: string; lower: string }> {
    const cached = contentLinesCache.get(entry);
    if (cached !== undefined) {
        return cached;
    }
    const lines = typeof entry.content === 'string' && entry.content.length > 0
        ? entry.content.split(/\r?\n/)
            .map((line) => line.trim())
            .filter((line) => line.length > 0)
            .map((line) => ({ text: line, lower: line.toLowerCase() }))
        : [];
    contentLinesCache.set(entry, lines);
    return lines;
}

function hasListContent(entry: BlockerData): boolean {
    return typeof entry.content === 'string' && entry.content.trim().length > 0;
}

function contentMatches(entry: BlockerData): string[] {
    const term = (deepLink.term || '').trim().toLowerCase();
    if (!term || !hasListContent(entry)) {
        return [];
    }
    return contentLines(entry)
        .filter((line) => line.lower.includes(term))
        .slice(0, 3)
        .map((line) => line.text);
}

const deepLinkContentMatches = computed<string[]>(() => {
    if (!deepLink.term) {
        return [];
    }
    const entry = filteredTableData.value.find((item) => isDeepLinkList(item));
    return entry ? contentMatches(entry) : [];
});

function scrollToDeepLinkList(): void {
    if (typeof document === 'undefined' || deepLink.listId === '') {
        return;
    }
    const rows = Array.from(document.querySelectorAll('[data-filter-list-id]'));
    const row = rows.find((element) => element.getAttribute('data-filter-list-id') === deepLink.listId) as HTMLElement | undefined;
    if (row && typeof row.scrollIntoView === 'function') {
        row.scrollIntoView({ block: 'center' });
    }
}

function applyDeepLinkToList(): void {
    if (!deepLink.active) {
        return;
    }
    const found = filteredTableData.value.some((entry) => isDeepLinkList(entry));
    deepLink.error = false;
    deepLink.found = found;
    deepLink.missing = !found;
    if (found) {
        void nextTick(scrollToDeepLinkList);
    }
}

function retryDeepLinkLoad(): void {
    if (loading.value) {
        return;
    }
    updateDisplayData(blocker, true);
}

function formatListForType(type: string, category?: string): Array<{ key: string; availableTypeList: string[] }> {
    const formats = ctx.blockers.getFormatList(type);
    return category === 'CONTENT' ? formats.filter((format) => format.key === 'EASYLIST') : formats;
}

function loadElementHidingStatus(): void {
    elementHidingLoading.value = true;
    elementHidingError.value = false;
    ctx.blockers.getElementHidingStatus().then((response) => {
        elementHidingEnabled.value = response.data?.enabled === true;
    }).catch((error) => {
        ctx.logger.error('Could not load element hiding status', error);
        elementHidingError.value = true;
    }).finally(() => {
        elementHidingLoading.value = false;
    });
}

async function onElementHidingEnabledChange(event: Event): Promise<void> {
    const input = event.target as HTMLInputElement;
    const enabled = input.checked;
    elementHidingEnabled.value = enabled;
    elementHidingLoading.value = true;
    elementHidingError.value = false;
    try {
        const response = await ctx.blockers.updateElementHidingStatus(enabled);
        if (typeof response.data?.enabled === 'boolean') {
            elementHidingEnabled.value = response.data.enabled;
        }
    } catch (error) {
        ctx.logger.error('Could not update element hiding status', error);
        elementHidingEnabled.value = !enabled;
        input.checked = !enabled;
        elementHidingError.value = true;
    } finally {
        elementHidingLoading.value = false;
    }
}

function editElementHidingRules(): void {
    ctx.dialogService.openElementHidingRules().catch(() => undefined);
}

function deepLinkBackQuery(): Record<string, string> | null {
    if (!deepLink.active || deepLink.listId === '') {
        return null;
    }
    return filterListJumpQuery({
        listId: deepLink.listId,
        q: deepLink.q,
        highlight: deepLink.highlight,
        type: blocker.type,
        category: blocker.category
    });
}

function goBack(): void {
    const param = ctx.router.current.value.params.param as Record<string, any> | undefined;
    const jumpQuery = deepLinkBackQuery();
    if (param && typeof param.getTableData === 'function') {
        const params: Record<string, unknown> = { getTableData: param.getTableData };
        if (jumpQuery) {
            params.query = jumpQuery;
        }
        ctx.router.goToState('filteroverview', params);
        return;
    }
    if (jumpQuery) {
        ctx.router.goToState('filteroverview', { query: jumpQuery });
        return;
    }
    ctx.router.goToState('filteroverview', undefined);
}

function goToDevice(device: DeviceData): void {
    ctx.router.goToState('devices', { id: device.id });
}

function goToHttps(): void {
    ctx.router.goToState('https');
}

function atLeastOneActive(list: BlockerData[]): boolean {
    return list.some((entry) => entry.enabled === true && (entry.updateStatus === 'READY' || entry.updateStatus === 'UPDATE_FAILED'));
}

function updateDisplayData(entry: Record<string, any>, reload: boolean): void {
    Object.assign(blocker, entry);
    if (entry.category === 'CONTENT') {
        loadElementHidingStatus();
    }
    loading.value = true;
    if (deepLink.active) {
        deepLink.error = false;
        deepLink.found = false;
        deepLink.missing = false;
    }
    ctx.blockers.getBlockers(reload, { params: { type: entry.type, category: entry.category } }).then((response) => {
        const data = (response.data || []).map((item) => {
            const lang = i18n.locale.value;
            const name = item.name;
            const localizedName = name && typeof name === 'object'
                ? (name[lang] || name.en || '')
                : String(name || '');
            return { ...item, localizedName, _checked: false };
        });
        if (synthesizedNameFallback && deepLink.active) {
            const referenced = data.find((entry) => String(entry.id ?? '') === deepLink.listId);
            if (referenced && referenced.localizedName) {
                blocker.name = referenced.localizedName;
                synthesizedNameFallback = false;
            }
        }
        lists.value = data;
        filteredTableData.value = data;
        status.imagePath = '/img/icons/eblocker-blocked-24px-2.svg';
        status.imageClass = atLeastOneActive(data) ? 'orange' : 'disabled';
        applyDeepLinkToList();
    }).catch((error) => {
        ctx.logger.error('Error loading blocker ', error);
        if (deepLink.active) {
            deepLink.error = true;
            deepLink.found = false;
            deepLink.missing = false;
        }
    }).finally(() => {
        loading.value = false;
    });
}

function formatUpdated(entry: BlockerData): string {
    if (!entry.lastUpdate) {
        return i18n.t('ADMINCONSOLE.FILTER_DETAILS.LABEL.UPDATE_UNKNOWN');
    }
    return formatLocaleDate(entry.lastUpdate, 'ADMINCONSOLE.FILTER_DETAILS.DATE_TIME_FORMAT', i18n);
}

function isSelectable(entry: BlockerData): boolean {
    return entry.providedByEblocker !== true;
}

function updateBlockerStatuses(): void {
    if (!blocker.type) {
        return;
    }
    ctx.blockers.getBlockers(true, { params: { type: blocker.type, category: blocker.category, includeContent: false } }).then((response) => {
        (response.data || []).forEach((updated) => {
            const item = filteredTableData.value.find((entry) => entry.id === updated.id);
            if (item) {
                item.updateStatus = updated.updateStatus;
            }
        });
        status.imageClass = atLeastOneActive(filteredTableData.value) ? 'orange' : 'disabled';
    }).catch(() => undefined);
}

function saveBlockerList(entry: BlockerData): Promise<unknown> {
    return entry.id !== undefined ? ctx.blockers.updateBlocker(entry) : ctx.blockers.createBlocker(entry);
}

function openUpdateListDialog(entry: BlockerData, isEdit: boolean, isProcessing: boolean, messageKeys: { headingKey?: string } = {}): void {
    ctx.dialogService.openBlockerList({
        blockerName: blocker.name ? i18n.t(blocker.name) : (messageKeys.headingKey ? i18n.t(messageKeys.headingKey) : ''),
        edit: isEdit,
        formatList: formatListForType(blocker.type, blocker.category),
        blockerList: JSON.parse(JSON.stringify(entry)),
        isProcessing,
        okAction: saveBlockerList
    }).then(() => {
        updateDisplayData(blocker, true);
    }).catch(() => undefined);
}

function newCustomList(): void {
    const newList: BlockerData = {
        category: blocker.category,
        type: blocker.type,
        providedByEblocker: false,
        enabled: true
    };
    openUpdateListDialog(newList, false, false);
}

function updateCustomList(entry: BlockerData): void {
    const isProcessing = entry.updateStatus === 'INITIAL_UPDATE' || entry.updateStatus === 'UPDATE';
    openUpdateListDialog(entry, true, isProcessing);
}

function onChangeEnabled(entry: BlockerData): void {
    saveBlockerList(entry).then(() => updateBlockerStatuses()).catch((error) => {
        ctx.notifications.error('ADMINCONSOLE.SERVICE.FILTER_SERVICE.ERROR_SERVICE_FILTERLIST_UPDATE', error);
        entry.enabled = !entry.enabled;
    });
}

function toggleEditMode(): void {
    editMode.value = !editMode.value;
    if (!editMode.value) {
        filteredTableData.value.forEach((entry) => {
            entry._checked = false;
        });
    }
}

const selectedDeletable = computed(() => filteredData.value.filter((entry) => entry._checked && isSelectable(entry)));

function deleteSelected(): void {
    const selected = selectedDeletable.value;
    if (selected.length === 0) {
        return;
    }
    ctx.dialogService.confirm({
        titleKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_CUSTOM_BLOCKER_LISTS_CONFIRM.TITLE',
        textKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_CUSTOM_BLOCKER_LISTS_CONFIRM.TEXT',
        okKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_CUSTOM_BLOCKER_LISTS_CONFIRM.ACTION.OK',
        cancelKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_CUSTOM_BLOCKER_LISTS_CONFIRM.ACTION.CANCEL',
        danger: true
    }).then(async () => {
        for (const entry of selected) {
            try {
                await ctx.blockers.deleteBlocker(entry.id);
            } catch (e) {
                ctx.logger.error('Could not delete blocker list', e);
            }
        }
        updateDisplayData(blocker, true);
    }).catch(() => undefined);
}

function formatLabel(entry: BlockerData): string {
    return entry.format ? i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.FORMAT_LIST.' + entry.format) : '';
}

function isUpdating(entry: BlockerData): boolean {
    return entry.updateStatus === 'INITIAL_UPDATE' || entry.updateStatus === 'UPDATE';
}

onMounted(() => {
    const query = readRouteQuery(ctx.router);
    const listId = normalizeBlockerListId(query.listId);
    const queryType = normalizeFilterType(query.type);
    const queryCategory = normalizeFilterCategory(query.category);
    if (listId !== '') {
        deepLink.active = true;
        deepLink.listId = listId;
        deepLink.q = (query.q || '').trim();
        deepLink.highlight = (query.highlight || '').trim();
        deepLink.term = deepLink.q || deepLink.highlight;
        searchTerm.value = deepLink.q || deepLink.highlight || '';
    }
    const param = ctx.router.current.value.params.param as Record<string, any> | undefined;
    const paramEntry = param && param.entry && typeof param.entry === 'object'
        ? param.entry as Record<string, any>
        : null;
    let entry: Record<string, any> | null = null;
    if (paramEntry) {
        entry = { ...paramEntry };
        if (!entry.type && queryType) {
            entry.type = queryType;
        }
        if (!entry.category && queryCategory) {
            entry.category = queryCategory;
        }
    } else {
        const context = filterCategoryQuery(queryType, queryCategory);
        if (context) {
            const nameKey = filterCategoryTranslationKey(context.type, context.category);
            synthesizedNameFallback = !nameKey;
            entry = {
                type: context.type,
                category: context.category,
                name: nameKey || i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.DEEPLINK.NAME_FALLBACK', { id: listId })
            };
        }
    }
    if (!entry) {
        if (deepLink.active) {
            const jumpQuery = filterListJumpQuery({
                listId: deepLink.listId,
                q: deepLink.q,
                highlight: deepLink.highlight
            });
            if (jumpQuery) {
                ctx.router.goToState('filteroverview', { query: jumpQuery });
                return;
            }
        }
        goBack();
        return;
    }
    updateDisplayData(entry, true);
    listUpdateInterval = setInterval(updateBlockerStatuses, 5000);
});

onBeforeUnmount(() => {
    if (listUpdateInterval !== undefined) {
        clearInterval(listUpdateInterval);
        listUpdateInterval = undefined;
    }
});
</script>

<template>
    <div class="settings-child-view settings-filter-details">
        <button type="button" class="eb-button eb-button-flat" @click="goBack">
            &larr; {{ i18n.t('ADMINCONSOLE.DETAILS_VIEW.NAV_BACK') }}
        </button>
        <div class="config-frame">
            <div class="settings-filter-details-summary">
                <img :src="status.imagePath" alt="" aria-hidden="true"
                     class="settings-filter-status-image" :class="{ 'settings-icon-orange': status.imageClass === 'orange' }">
                <div class="settings-definition-grid">
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.FILTER_DETAILS.LABEL.STATUS') }}</span>
                        <span class="settings-value">{{ blocker.name ? i18n.t(blocker.name) : '' }}</span>
                    </div>
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.FILTER_DETAILS.LABEL.DEVICES') }}</span>
                        <span class="settings-value">
                            <template v-if="blocker.sslGloballyDisabled || (blocker.sslDisabledDevices && blocker.sslDisabledDevices.length > 0)">
                                <span class="settings-warning-text">
                                    {{ blocker.sslGloballyDisabled
                                        ? i18n.t('ADMINCONSOLE.FILTER_DETAILS.LABEL.GLOBAL_NO_SSL')
                                        : i18n.t('ADMINCONSOLE.FILTER_DETAILS.LABEL.DEVICES_NO_SSL') }}
                                </span>
                                <button type="button" class="settings-link-button" @click="goToHttps">
                                    {{ i18n.t('ADMINCONSOLE.FILTER_DETAILS.LABEL.GO_TO_HTTPS') }}
                                </button>
                            </template>
                            <span v-for="device in (blocker.devices || [])" :key="String(device.id)" class="settings-device-chip" @click="goToDevice(device)">
                                {{ device.name || device.displayName }}
                            </span>
                            <span v-if="!blocker.devices || blocker.devices.length === 0">{{ displayDevices }}</span>
                        </span>
                    </div>
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.FILTER_DETAILS.LABEL.BLOCKED') }}</span>
                        <span class="settings-value">{{ blocker.numBlocked ? blocker.numBlocked() : '-' }}</span>
                    </div>
                </div>
                <p v-if="blocker.needsDns && !blocker.dnsEnabled" class="settings-warning-text">
                    {{ i18n.t('ADMINCONSOLE.FILTER_DETAILS.LABEL.DNS_DISABLED') }}
                </p>
            </div>
        </div>

        <section
            v-if="deepLink.active"
            class="settings-filter-deeplink"
            data-filter-details-deeplink
            :data-deeplink-state="deepLink.error ? 'error' : (deepLink.missing ? 'missing' : (deepLink.found ? 'found' : 'loading'))"
            aria-labelledby="filter-details-deeplink-title"
        >
            <h4 id="filter-details-deeplink-title">{{ i18n.t('ADMINCONSOLE.FILTER_DETAILS.DEEPLINK.TITLE') }}</h4>
            <p v-if="deepLink.error" class="settings-field-error" role="alert" data-filter-deeplink-error>
                {{ i18n.t('ADMINCONSOLE.FILTER_DETAILS.DEEPLINK.LOAD_ERROR') }}
                <button type="button" class="eb-button eb-button-flat" :disabled="loading"
                        data-filter-deeplink-retry @click="retryDeepLinkLoad">
                    {{ i18n.t('ADMINCONSOLE.FILTER_DETAILS.DEEPLINK.RETRY') }}
                </button>
            </p>
            <p v-if="deepLink.found && !deepLink.term" class="settings-info-text" data-filter-list-selected>
                {{ i18n.t('ADMINCONSOLE.FILTER_DETAILS.DEEPLINK.LIST_FOUND', { id: deepLink.listId }) }}
            </p>
            <p v-if="deepLink.found && deepLink.term" class="settings-info-text" data-filter-search-prefill>
                {{ i18n.t('ADMINCONSOLE.FILTER_DETAILS.DEEPLINK.SEARCH_PREFILLED', { term: deepLink.term }) }}
            </p>
            <p v-if="deepLink.missing" class="settings-field-error" role="alert" data-filter-list-missing>
                {{ i18n.t('ADMINCONSOLE.FILTER_DETAILS.DEEPLINK.MISSING', { id: deepLink.listId }) }}
            </p>
        </section>

        <div class="settings-action-bar">
            <div class="settings-action-bar-left">
                <button v-if="!editMode" type="button" class="eb-button eb-button-primary" @click="newCustomList">
                    {{ i18n.t('ADMINCONSOLE.FILTER_DETAILS.ACTION.ADD') }}
                </button>
                <button v-else type="button" class="eb-button eb-button-danger-outline" :disabled="selectedDeletable.length === 0" @click="deleteSelected">
                    {{ i18n.t('ADMINCONSOLE.FILTER_DETAILS.ACTION.REMOVE') }}
                </button>
                <span v-if="loading" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
            </div>
            <div class="settings-action-bar-search">
                <input v-model="searchTerm" class="settings-input settings-input-search" type="search" :placeholder="i18n.t('ADMINCONSOLE.TABLE.SEARCH_LABEL')" data-filter-search>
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
                        <th aria-hidden="true"><img src="/img/icons/eblocker-blocked-24px-2.svg" alt="" class="settings-table-header-icon"></th>
                        <th>{{ i18n.t('ADMINCONSOLE.FILTER_DETAILS.TABLE.COLUMN.NAME') }}</th>
                        <th>{{ i18n.t('ADMINCONSOLE.FILTER_DETAILS.TABLE.COLUMN.URL') }}</th>
                        <th class="hide-sm">{{ i18n.t('ADMINCONSOLE.FILTER_DETAILS.TABLE.COLUMN.LAST_UPDATED') }}</th>
                        <th></th>
                    </tr>
                </thead>
                <tbody>
                    <tr v-if="filteredData.length === 0 && !loading">
                        <td :colspan="editMode ? 6 : 5" class="settings-empty">{{ i18n.t('ADMINCONSOLE.TABLE.EMPTY') }}</td>
                    </tr>
                    <template v-for="entry in filteredData" :key="String(entry.id)">
                        <tr
                            :class="{ 'ssl-rule-highlight filter-list-highlight': isDeepLinkList(entry) }"
                            :data-filter-list-id="entry.id"
                            :data-highlighted="isDeepLinkList(entry) ? 'true' : undefined"
                        >
                            <td v-if="editMode" class="settings-col-check">
                                <input v-model="entry._checked" type="checkbox" :disabled="!isSelectable(entry)" :aria-label="entry.localizedName">
                            </td>
                            <td>
                                <span v-if="isUpdating(entry)" class="eb-spinner eb-spinner-tiny" aria-hidden="true"></span>
                                <input v-else type="checkbox" :checked="entry.enabled === true" :disabled="editMode"
                                       :aria-label="entry.localizedName" @change="entry.enabled = !entry.enabled; onChangeEnabled(entry)">
                            </td>
                            <td>
                                {{ i18n.t(entry.localizedName || '') || entry.localizedName }}
                                <span v-if="entry.format" class="settings-muted">({{ formatLabel(entry) }})</span>
                            </td>
                            <td>{{ entry.url || '-' }}</td>
                            <td class="hide-sm">{{ formatUpdated(entry) }}</td>
                            <td>
                                <button v-if="!editMode" type="button" class="settings-icon-button" :aria-label="i18n.t('SHARED.LABEL_CONTAINER.EDIT_TOOLTIP')" @click="updateCustomList(entry)">
                                    <img src="/img/icons/ic_edit_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                                </button>
                            </td>
                        </tr>
                        <tr v-if="isDeepLinkList(entry) && deepLink.term" class="filter-list-content-match-row">
                            <td :colspan="editMode ? 6 : 5">
                                <template v-if="deepLinkContentMatches.length > 0">
                                    <span class="settings-muted">{{ i18n.t('ADMINCONSOLE.FILTER_DETAILS.DEEPLINK.CONTENT_MATCHES') }}</span>
                                    <ul class="filter-list-content-matches" data-filter-content-matches>
                                        <li v-for="(line, index) in deepLinkContentMatches" :key="index"><code>{{ line }}</code></li>
                                    </ul>
                                </template>
                                <p v-else-if="!hasListContent(entry)" class="settings-muted" data-filter-content-unavailable>
                                    {{ i18n.t('ADMINCONSOLE.FILTER_DETAILS.DEEPLINK.CONTENT_UNAVAILABLE') }}
                                </p>
                                <p v-else class="settings-muted" data-filter-no-content-match>
                                    {{ i18n.t('ADMINCONSOLE.FILTER_DETAILS.DEEPLINK.NO_ENTRY_MATCH', { term: deepLink.term }) }}
                                </p>
                            </td>
                        </tr>
                    </template>
                </tbody>
            </table>
        </div>

        <div v-if="isContentCategory" class="config-frame settings-element-hiding">
            <div class="settings-element-hiding-row">
                <label class="settings-switch-row">
                    <input
                        type="checkbox"
                        :checked="elementHidingEnabled"
                        :disabled="elementHidingLoading"
                        :aria-label="i18n.t('ADMINCONSOLE.FILTER_DETAILS.ELEMENT_HIDING.TITLE')"
                        @change="onElementHidingEnabledChange"
                    >
                    <span>{{ i18n.t('ADMINCONSOLE.FILTER_DETAILS.ELEMENT_HIDING.TITLE') }}</span>
                </label>
                <span v-if="elementHidingLoading" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                <button
                    type="button"
                    class="eb-button eb-button-secondary"
                    :disabled="elementHidingLoading"
                    @click="editElementHidingRules"
                >{{ i18n.t('ADMINCONSOLE.FILTER_DETAILS.ELEMENT_HIDING.EDIT') }}</button>
            </div>
            <p v-if="elementHidingError" class="settings-field-error" role="alert">
                {{ i18n.t('ADMINCONSOLE.FILTER_DETAILS.ELEMENT_HIDING.STATUS_ERROR') }}
            </p>
        </div>
    </div>
</template>
