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
import { EVENTS } from '../../services/EventBus';
import type { BlockedDomainsStatistic, StatisticsReasonMap, TotalStatisticsResponse } from '../../types';
import { formatDateLocal, formatNumberForDisplay } from '../../utils/format';
import DashboardCard from '../DashboardCard.vue';

const props = defineProps<{ cardId: string }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

interface DisplayBin {
    queries: number;
    blockedQueries: number;
    blockedQueriesByReason: StatisticsReasonMap;
    percentageBlocked?: string;
}

const displayBin = ref<DisplayBin>({
    queries: 0,
    blockedQueries: 0,
    blockedQueriesByReason: {}
});
const blockedDomainsLastReset = ref('');
const blockedDomainsNumberEntries = 25;
const blockedDomainsCategories = ['TRACKERS', 'ADS'];
const blockedDomainsStatisticEmpty = ref(true);
const blockedDomainsStatistic = ref<Record<string, Array<{ domain: string; count: number }>>>({});
const domainsSelectedTabIndex = ref(0);
const filterMode = ref<string | undefined>(undefined);
let updateTimer: ReturnType<typeof setInterval> | undefined;
let scrollTimer: ReturnType<typeof setTimeout> | undefined;
let unsubDeviceSelected: (() => void) | undefined;

function dateFormat(): string {
    return t('BLOCKER_STATISTICS_TOTAL.CARD.FORMAT_DATE_TIME');
}

function currentLanguage(): string {
    return ctx.settings.locale().language || 'en';
}

function getDisplayValue(input: number | string | undefined | null): string {
    return formatNumberForDisplay(input);
}

function updateStats(response: TotalStatisticsResponse): void {
    const summary = response && response.summary ? response.summary : { queries: 0 };
    const reasons = summary.blockedQueriesByReason || {};
    const byReason: StatisticsReasonMap = {
        ADS: reasons.ADS || 0,
        CUSTOM: reasons.CUSTOM || 0,
        PARENTAL_CONTROL: reasons.PARENTAL_CONTROL || 0,
        TRACKERS: reasons.TRACKERS || 0
    };
    const blockedFromReasons: number = Object.values(reasons).reduce<number>(
        (sum: number, value: unknown) => sum + (Number(value) || 0), 0);
    const blockedQueries: number = typeof summary.blockedQueries === 'number'
        ? summary.blockedQueries
        : blockedFromReasons;
    const queries = summary.queries || 0;
    displayBin.value = {
        queries,
        blockedQueries,
        blockedQueriesByReason: byReason,
        percentageBlocked: (blockedQueries / queries * 100).toFixed(1)
    };
    blockedDomainsLastReset.value = formatDateLocal(
        (response && response.begin ? response.begin : 0) * 1000,
        dateFormat(),
        currentLanguage()
    );
}

function updateBlockedDomains(response: BlockedDomainsStatistic | undefined): void {
    const stats = response && response.stats ? response.stats : {};
    const result: Record<string, Array<{ domain: string; count: number }>> = {};
    let empty = true;
    Object.keys(stats).forEach((key) => {
        const entries = Array.isArray(stats[key]) ? stats[key].slice(0, blockedDomainsNumberEntries) : [];
        result[key] = entries;
        empty = empty && entries.length === 0;
    });
    blockedDomainsStatistic.value = result;
    blockedDomainsStatisticEmpty.value = empty;
}

function getDeviceId(): unknown {
    const selected = ctx.deviceSelector.getSelectedDevice();
    return selected ? selected.id : undefined;
}

function loadBlockedDomains(): void {
    const deviceId = getDeviceId();
    if (deviceId === undefined) {
        return;
    }
    void ctx.filterStatistics.getBlockedDomainsStatistic(deviceId)
        .then(updateBlockedDomains)
        .catch(() => undefined);
}

function checkConfigChange(): void {
    void ctx.deviceService.getDevice().then((response) => {
        const mode = response.data?.filterMode;
        if (mode !== filterMode.value) {
            filterMode.value = mode;
        }
    }).catch(() => undefined);
}

function resetBlockedDomainsStatistic(): void {
    const deviceId = getDeviceId();
    if (deviceId === undefined) {
        return;
    }
    void ctx.filterStatistics.resetBlockedDomainsStatistic(deviceId)
        .then(updateBlockedDomains)
        .catch(() => undefined);
}

const hasDomainsForCategory = computed(() => (category: string) => {
    const list = blockedDomainsStatistic.value[category];
    return Array.isArray(list) && list.length > 0;
});

onMounted(() => {
    blockedDomainsLastReset.value = formatDateLocal(new Date(), dateFormat(), currentLanguage());
    void ctx.filterStatistics.getTotalStatistics().then(updateStats).catch(() => undefined);
    loadBlockedDomains();
    checkConfigChange();
    updateTimer = setInterval(checkConfigChange, 2000);
    ctx.dataService.registerComponentAsServiceListener('BLOCKER_STATISTICS_TOTAL', 'DeviceService');
    unsubDeviceSelected = ctx.events.on(EVENTS.DEVICE_SELECTED, loadBlockedDomains);
    scrollTimer = setTimeout(() => {
        scrollTimer = undefined;
        ctx.cards.scrollToCard('BLOCKER_STATISTICS_TOTAL');
    }, 300);
});

onBeforeUnmount(() => {
    if (updateTimer !== undefined) {
        clearInterval(updateTimer);
    }
    if (scrollTimer !== undefined) {
        clearTimeout(scrollTimer);
    }
    if (unsubDeviceSelected) {
        unsubDeviceSelected();
    }
    ctx.dataService.unregisterComponentAsServiceListener('BLOCKER_STATISTICS_TOTAL', 'DeviceService');
});
</script>

<template>
    <DashboardCard
        icon="/img/icons/baseline-insert_chart.svg"
        :card-title="t('BLOCKER_STATISTICS_TOTAL.CARD.TITLE')"
        :card-id="cardId"
        tooltip="BLOCKER_STATISTICS_TOTAL.CARD.TOOLTIP"
    >
        <template #content>
            <div class="filter-statistics-total">
                <div class="stats-since">
                    {{ t('BLOCKER_STATISTICS_TOTAL.CARD.LABELS.STATS_SINCE', { date: blockedDomainsLastReset }) }}
                </div>
                <hr>
                <div class="stats-summary">
                    <div class="stats-row">
                        <span class="stats-label">{{ t('BLOCKER_STATISTICS_TOTAL.CARD.LABELS.TOTAL_REQUESTS') }}</span>
                        <span class="stats-value">{{ getDisplayValue(displayBin.queries) }}</span>
                    </div>
                    <div class="stats-row stats-indent-1">
                        <span class="stats-label">{{ t('BLOCKER_STATISTICS_TOTAL.CARD.LABELS.TOTAL_BLOCKED') }}</span>
                        <span class="stats-value">{{ getDisplayValue(displayBin.blockedQueries) }}</span>
                    </div>
                    <div class="stats-row stats-indent-2">
                        <span class="stats-label">{{ t('BLOCKER_STATISTICS_TOTAL.CARD.LABELS.CATEGORY_TRACKERS') }}</span>
                        <span class="stats-value">{{ getDisplayValue(displayBin.blockedQueriesByReason.TRACKERS || 0) }}</span>
                    </div>
                    <div class="stats-row stats-indent-3">
                        <span class="stats-label">{{ t('BLOCKER_STATISTICS_TOTAL.CARD.LABELS.CATEGORY_ADS') }}</span>
                        <span class="stats-value">{{ getDisplayValue(displayBin.blockedQueriesByReason.ADS || 0) }}</span>
                    </div>
                    <div class="stats-row stats-indent-4">
                        <span class="stats-label">{{ t('BLOCKER_STATISTICS_TOTAL.CARD.LABELS.CATEGORY_PARENTAL') }}</span>
                        <span class="stats-value">{{ getDisplayValue(displayBin.blockedQueriesByReason.PARENTAL_CONTROL || 0) }}</span>
                    </div>
                    <div class="stats-row stats-indent-5">
                        <span class="stats-label">{{ t('BLOCKER_STATISTICS_TOTAL.CARD.LABELS.CATEGORY_CUSTOM') }}</span>
                        <span class="stats-value">{{ getDisplayValue(displayBin.blockedQueriesByReason.CUSTOM || 0) }}</span>
                    </div>
                    <div class="stats-row stats-indent-6">
                        <span class="stats-label">{{ t('BLOCKER_STATISTICS_TOTAL.CARD.LABELS.BLOCKED_PERCENTAGE') }}</span>
                        <span class="stats-value" v-if="displayBin.queries !== 0">{{ displayBin.percentageBlocked }}%</span>
                        <span class="stats-value" v-else>-</span>
                    </div>
                </div>
                <hr>
                <template v-if="!blockedDomainsStatisticEmpty">
                    <div class="stats-top-row">
                        <span>{{ t('BLOCKER_STATISTICS_TOTAL.CARD.LABELS.TOP_N', { number: blockedDomainsNumberEntries }) }}</span>
                        <button type="button" class="eb-button eb-button-flat" @click="resetBlockedDomainsStatistic">
                            {{ t('BLOCKER_STATISTICS_TOTAL.CARD.BUTTONS.RESET_TOP_N') }}
                        </button>
                    </div>
                    <div class="statistics-tabs" role="tablist">
                        <button
                            v-for="category in blockedDomainsCategories"
                            :key="category"
                            type="button"
                            role="tab"
                            class="statistics-tab"
                            :class="{ active: domainsSelectedTabIndex === blockedDomainsCategories.indexOf(category) }"
                            :disabled="!hasDomainsForCategory(category)"
                            :aria-selected="domainsSelectedTabIndex === blockedDomainsCategories.indexOf(category) ? 'true' : 'false'"
                            @click="domainsSelectedTabIndex = blockedDomainsCategories.indexOf(category)"
                        >{{ t('BLOCKER_STATISTICS_TOTAL.CARD.LABELS.CATEGORY_' + category) }}</button>
                    </div>
                    <div class="blocked-domains-list">
                        <div
                            v-for="entry in (blockedDomainsStatistic[blockedDomainsCategories[domainsSelectedTabIndex]] || [])"
                            :key="entry.domain"
                            class="blocked-domain-row"
                        >
                            <span class="blocked-domain-name">{{ entry.domain }}</span>
                            <span class="blocked-domain-count">{{ entry.count }}</span>
                        </div>
                    </div>
                </template>
            </div>
        </template>
    </DashboardCard>
</template>
