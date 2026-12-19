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
import { inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { dashboardContextKey } from '../../context';
import type { Contingent, ContingentsResult, DailyTime, SearchEngineConfig } from '../../types';
import { extractSafeIframeUrl } from '../../utils/format';
import {
    computeDailyTime,
    computeRemainingContingents,
    isInContingent,
    isOnline as isOnlineFn
} from '../../utils/onlineTime';
import DashboardCard from '../DashboardCard.vue';

const props = defineProps<{ cardId: string }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const initialLoading = ref(true);
const isOnline = ref(false);
const searchEngineConfig = ref<SearchEngineConfig | undefined>(undefined);
const iframeUrl = ref<string | undefined>(undefined);
const dailyTime = ref<DailyTime | undefined>(undefined);
const contingents = ref<{
    contingents: Contingent[];
    hasContingent?: boolean;
    statusDisplay?: ContingentsResult;
}>({ contingents: [] });
let dataInterval: ReturnType<typeof setInterval> | undefined;
let scrollTimer: ReturnType<typeof setTimeout> | undefined;

async function updateUserOnlineTime(): Promise<void> {
    const previousHasDaily = dailyTime.value ? dailyTime.value.hasDailyTime : false;
    const response = await ctx.onlineTime.getRemainingTime();
    const daily = computeDailyTime(response.data || {});
    daily.hasDailyTime = previousHasDaily;
    dailyTime.value = daily;
}

async function getUserProfile(reload?: boolean): Promise<void> {
    try {
        const response = await ctx.userProfile.getCurrentUsersProfile(reload);
        const profile = response.data || {};
        contingents.value = {
            ...contingents.value,
            hasContingent: profile.controlmodeTime === true,
            contingents: profile.internetAccessContingents || []
        };
        if (!dailyTime.value) {
            dailyTime.value = {
                times: { total: 0, remaining: 0 },
                usage: { online: false, isDailyTimeLeft: false },
                hasDailyTime: false
            };
        }
        dailyTime.value.hasDailyTime = profile.controlmodeMaxUsage === true;
    } catch (error) {
        ctx.logger.error('Could not get user profile: ' + JSON.stringify(error));
        if (dailyTime.value) {
            dailyTime.value.hasDailyTime = false;
        }
        contingents.value = { ...contingents.value, hasContingent: false };
        throw error;
    }
}

async function updateContingents(): Promise<void> {
    try {
        const response = await ctx.localTimestamp.getLocalTimestamp();
        const timestamp = response.data;
        const result = computeRemainingContingents(
            contingents.value.contingents || [],
            timestamp,
            dailyTime.value
        );
        contingents.value = { ...contingents.value, statusDisplay: result };
    } catch (e) {
        // ignore
    }
}

async function update(): Promise<void> {
    try {
        await Promise.all([
            updateUserOnlineTime(),
            getUserProfile(false)
        ]);
        await updateContingents();
        isOnline.value = isOnlineFn(dailyTime.value) && isInContingent(contingents.value);
        initialLoading.value = false;
    } catch (e) {
        isOnline.value = false;
        initialLoading.value = false;
    }
}

onMounted(() => {
    ctx.dataService.registerComponentAsServiceListener('FRAG_FINN', 'onlineTime');
    void ctx.userProfile.getSearchEngineConfig().then((response) => {
        const config = response.data ? response.data.de : undefined;
        if (config) {
            searchEngineConfig.value = { ...config };
            iframeUrl.value = extractSafeIframeUrl(config.iframe);
        }
    }).catch(() => undefined);
    void update();
    dataInterval = setInterval(() => { void update(); }, 3000);
    scrollTimer = setTimeout(() => {
        scrollTimer = undefined;
        ctx.cards.scrollToCard('FRAG_FINN');
    }, 300);
});

onBeforeUnmount(() => {
    ctx.dataService.unregisterComponentAsServiceListener('FRAG_FINN', 'onlineTime');
    if (dataInterval !== undefined) {
        clearInterval(dataInterval);
    }
    if (scrollTimer !== undefined) {
        clearTimeout(scrollTimer);
    }
});
</script>

<template>
    <DashboardCard
        :card-title="t('FRAG_FINN.CARD.TITLE')"
        icon="/img/icons/ic_search_black.svg"
        no-padding
        :card-id="cardId"
        tooltip="FRAG_FINN.CARD.TOOLTIP"
    >
        <template #content>
            <div class="frag-finn-card">
                <div v-if="initialLoading" class="frag-finn-loading">
                    <span class="eb-spinner" role="status"></span>
                </div>
                <div v-else class="frag-finn-body">
                    <div v-if="isOnline && searchEngineConfig && iframeUrl" class="iframe-container">
                        <iframe
                            class="frag-finn-iframe"
                            :src="iframeUrl"
                            :title="searchEngineConfig.title || t('FRAG_FINN.CARD.TITLE')"
                            loading="lazy"
                        ></iframe>
                    </div>
                    <div v-else class="frag-finn-offline">
                        <span class="font-italic">{{ t('FRAG_FINN.CARD.OFFLINE_TEXT') }}</span>
                    </div>
                </div>
            </div>
        </template>
    </DashboardCard>
</template>
