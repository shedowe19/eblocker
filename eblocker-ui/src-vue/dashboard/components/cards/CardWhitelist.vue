<!--
  Copyright 2026 eBlocker Open Source GmbH

  Licensed under the EUPL, Version 1.2 or - as soon they will be
  approved by the European Commission - subsequent versions of the EUPL
  (the "License"); You may not use this work except in compliance with
  the License. You may obtain a copy of the License at:

    https://joinup.ec.europa.eu/page/eupl-text-11-12

  Unless required by applicable law or agreed to in writing, software
  distributed under the License is distributed on an "AS IS" BASIS,
  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
  implied. See the License for the specific language governing
  permissions and limitations under the License.
-->
<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { dashboardContextKey } from '../../context';
import type { WhitelistEntry } from '../../types';
import { containsByProperty, ebFilter, getIndexOf, sortByProperty } from '../../utils/arrayUtils';
import DashboardCard from '../DashboardCard.vue';
import FilterInput from '../FilterInput.vue';

const props = defineProps<{ cardId: string }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const whitelist = ref<WhitelistEntry[]>([]);
const tableData = ref<WhitelistEntry[]>([]);
const searchTerm = ref('');
const searchProps = ['domain'];
const allowAllTrackers = ref(false);
const allowAllAds = ref(false);
const deletedEntries = ref<WhitelistEntry[]>([]);
const deleteGlobalSetting = ref(false);
const addingDomain = ref(false);
let updateTimer: ReturnType<typeof setInterval> | undefined;
let scrollTimer: ReturnType<typeof setTimeout> | undefined;

const filteredTableData = computed(() => ebFilter(tableData.value, searchTerm.value, searchProps));
const addDisabled = computed(() =>
    !Array.isArray(tableData.value) ||
    containsByProperty(tableData.value as unknown as Array<Record<string, unknown>>, 'domain', searchTerm.value) ||
    searchTerm.value === '' ||
    addingDomain.value);
const tableBodyHeight = computed(() => {
    const px = tableData.value.length * 36 + 6;
    const value = px > 218 ? '218' : px < 42 ? '42' : String(px);
    return value + 'px';
});
const hasWhitelistedDomains = computed(() => whitelist.value.length > 0);
const isGloballyWhitelisted = computed(() => allowAllTrackers.value || allowAllAds.value || deleteGlobalSetting.value);

function processList(data: Record<string, { ads?: boolean; trackers?: boolean }> | undefined): WhitelistEntry[] {
    const result: WhitelistEntry[] = [];
    if (!data || typeof data !== 'object') {
        return result;
    }
    Object.keys(data).forEach((key) => {
        const entry = data[key];
        if (entry && (entry.ads === true || entry.trackers === true)) {
            result.push({ domain: key, ads: entry.ads === true, trackers: entry.trackers === true });
        }
    });
    return result;
}

function mergeLists(whiteList: WhitelistEntry[], deletedList: WhitelistEntry[]): WhitelistEntry[] {
    const merged = whiteList.map((entry) => ({ ...entry }));
    deletedList.forEach((deleted) => {
        if (!containsByProperty(merged as unknown as Array<Record<string, unknown>>, 'domain', deleted.domain)) {
            merged.push({ ...deleted, trackers: false, ads: false });
        }
    });
    return merged;
}

function diffList(l1: WhitelistEntry[], l2: WhitelistEntry[]): boolean {
    if (l1.length !== l2.length) {
        return false;
    }
    let identical = true;
    l1.forEach((item1) => {
        const index = getIndexOf(l2 as unknown as Array<Record<string, unknown>>, item1 as unknown as Record<string, unknown>, 'domain');
        if (index > -1) {
            const item2 = l2[index];
            if (item2.ads !== item1.ads || item2.trackers !== item1.trackers) {
                identical = false;
            }
        } else {
            identical = false;
        }
    });
    return identical;
}

async function getWhitelist(): Promise<void> {
    deletedEntries.value = whitelist.value.map((entry) => ({ ...entry }));
    try {
        const response = await ctx.whitelist.getWhitelist(false);
        const newList = processList(response.data);
        const merged = mergeLists(newList, deletedEntries.value);
        if (!diffList(merged, whitelist.value)) {
            const tmp = mergeLists(newList, deletedEntries.value);
            const sorted = sortByProperty(tmp as unknown as Array<Record<string, unknown>>, 'domain') as unknown as WhitelistEntry[];
            whitelist.value = sorted;
            tableData.value = sorted.map((entry) => ({ ...entry }));
        }
    } catch (e) {
        // handled by service logging
    }
}

async function getWhitelistConfig(): Promise<void> {
    try {
        const response = await ctx.whitelist.getWhitelistConfig(false);
        const config = response.data;
        if (config && typeof config === 'object') {
            if ((allowAllTrackers.value || allowAllAds.value) &&
                (config.blockTrackings === true && config.blockAds === true)) {
                deleteGlobalSetting.value = true;
            }
            allowAllTrackers.value = config.blockTrackings === false;
            allowAllAds.value = config.blockAds === false;
        } else {
            ctx.logger.error('Error loading whitelist config. Received ', config);
        }
    } catch (e) {
        // handled by service logging
    }
}

function getData(): void {
    void getWhitelist();
    void getWhitelistConfig();
}

function isEntryWhitelisted(entry: WhitelistEntry): boolean {
    return entry.ads === true || entry.trackers === true;
}

function updateWhitelistEntry(entry: WhitelistEntry): void {
    void ctx.whitelist.updateWhitelistEntry(entry).catch(() => undefined);
}

function updateWhitelistConfig(): void {
    deleteGlobalSetting.value = !allowAllTrackers.value && !allowAllAds.value;
    const config = {
        blockTrackings: !allowAllTrackers.value,
        blockAds: !allowAllAds.value
    };
    void ctx.whitelist.updateWhitelistConfig(config).catch(() => undefined);
}

function clearSearchField(): void {
    searchTerm.value = '';
}

function clickAddDomainButton(domain: string): void {
    if (typeof domain !== 'string' || domain === '' ||
        containsByProperty(tableData.value as unknown as Array<Record<string, unknown>>, 'domain', domain) ||
        addingDomain.value) {
        return;
    }
    addingDomain.value = true;
    const entry: WhitelistEntry = { domain, ads: true, trackers: true };
    ctx.whitelist.updateWhitelistEntry(entry).then(() => {
        clearSearchField();
        return getWhitelist();
    }).catch(() => undefined).finally(() => {
        addingDomain.value = false;
    });
}

function startUpdateTimer(): void {
    if (updateTimer === undefined) {
        updateTimer = setInterval(getData, 5000);
    }
}

onMounted(() => {
    getData();
    startUpdateTimer();
    ctx.dataService.registerComponentAsServiceListener('WHITELIST', 'DeviceService');
    ctx.dataService.registerComponentAsServiceListener('WHITELIST', 'WhitelistService');
    scrollTimer = setTimeout(() => {
        scrollTimer = undefined;
        ctx.cards.scrollToCard('WHITELIST');
    }, 300);
});

onBeforeUnmount(() => {
    if (updateTimer !== undefined) {
        clearInterval(updateTimer);
    }
    if (scrollTimer !== undefined) {
        clearTimeout(scrollTimer);
    }
    ctx.dataService.unregisterComponentAsServiceListener('WHITELIST', 'DeviceService');
    ctx.dataService.unregisterComponentAsServiceListener('WHITELIST', 'WhitelistService');
});
</script>

<template>
    <DashboardCard
        icon="/img/icons/ic_list_black.svg"
        :card-title="t('WHITELIST.CARD.TITLE')"
        tooltip="WHITELIST.CARD.TOOLTIP"
        :card-id="cardId"
    >
        <template #content>
            <div class="whitelist-card">
                <div class="whitelist-table">
                    <div class="whitelist-table-header">
                        <span class="header-domain">{{ t('WHITELIST.CARD.TABLE.COLUMN.DOMAIN') }}</span>
                        <span>{{ t('WHITELIST.CARD.TABLE.COLUMN.TRACKER') }}</span>
                        <span>{{ t('WHITELIST.CARD.TABLE.COLUMN.AD') }}</span>
                    </div>
                    <hr class="border-top">
                    <div
                        v-if="(hasWhitelistedDomains || isGloballyWhitelisted) && tableData.length > 0"
                        class="whitelist-all"
                    >
                        <span>{{ t('WHITELIST.CARD.TABLE.COLUMN.ALLOW_ALL') }}</span>
                        <input
                            v-model="allowAllTrackers"
                            type="checkbox"
                            :aria-label="t('WHITELIST.CARD.ARIA.SELECT_ALL_TRACKERS')"
                            @change="updateWhitelistConfig"
                        >
                        <input
                            v-model="allowAllAds"
                            type="checkbox"
                            :aria-label="t('WHITELIST.CARD.ARIA.SELECT_ALL_ADS')"
                            @change="updateWhitelistConfig"
                        >
                    </div>
                    <hr v-if="hasWhitelistedDomains || isGloballyWhitelisted">
                    <div class="whitelist-table-body" :style="{ height: tableBodyHeight }">
                        <div
                            v-for="entry in filteredTableData"
                            :key="entry.domain"
                            class="whitelist-row"
                        >
                            <span
                                class="truncate whitelist-domain"
                                :class="{ 'not-whitelisted': !isEntryWhitelisted(entry) }"
                                :title="!isEntryWhitelisted(entry) ? t('WHITELIST.CARD.TABLE.MARK_DELETE') : entry.domain"
                            >{{ entry.domain }}</span>
                            <input
                                v-model="entry.trackers"
                                type="checkbox"
                                :aria-label="t('WHITELIST.CARD.ARIA.BLOCK_TRACKERS')"
                                @change="updateWhitelistEntry(entry)"
                            >
                            <input
                                v-model="entry.ads"
                                type="checkbox"
                                :aria-label="t('WHITELIST.CARD.ARIA.BLOCK_ADS')"
                                @change="updateWhitelistEntry(entry)"
                            >
                        </div>
                        <div v-if="tableData.length === 0" class="whitelist-all unselectable empty-row">
                            <span v-if="searchTerm === ''">{{ t('WHITELIST.CARD.TABLE.EMPTY_WHITELISTED') }}</span>
                            <span v-else>{{ t('WHITELIST.CARD.TABLE.EMPTY_FOUND') }}</span>
                        </div>
                    </div>
                    <hr>
                    <div class="whitelist-search-row">
                        <FilterInput
                            v-model="searchTerm"
                            :placeholder="t('WHITELIST.CARD.SEARCH_LABEL')"
                            icon-path="/img/icons/baseline-add_circle.svg"
                            :aria-label="t('WHITELIST.CARD.SEARCH_LABEL')"
                            @enter="clickAddDomainButton"
                        />
                        <button
                            type="button"
                            class="eb-button eb-button-secondary"
                            :disabled="addDisabled"
                            @click="clickAddDomainButton(searchTerm)"
                        >{{ t('WHITELIST.CARD.ACTION.ADD_DOMAIN') }}</button>
                    </div>
                </div>
            </div>
        </template>
    </DashboardCard>
</template>
