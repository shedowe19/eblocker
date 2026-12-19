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
import type { ContingentsResult, HourMinuteDuration, RemainingOnlineTime, UsageAccount } from '../../types';
import { convertTimeToStringByLanguage } from '../../utils/format';
import {
    computeRemainingContingents,
    computeRemainingOnlineTime
} from '../../utils/onlineTime';
import DashboardCard from '../DashboardCard.vue';
import RichText from '../RichText.vue';

const props = defineProps<{ cardId: string }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const isLoading = ref(true);
const isOnline = ref(false);
const internetBlocked = ref(false);
const hasDailyTime = ref(false);
const hasContingent = ref(false);
const hasContingentsToday = ref(false);
const dailyTime = ref<RemainingOnlineTime | undefined>(undefined);
const contingents = ref<ContingentsResult | undefined>(undefined);
let interval: ReturnType<typeof setInterval> | undefined;
let scrollTimer: ReturnType<typeof setTimeout> | undefined;
let unsubDeviceSelected: (() => void) | undefined;

function convertToDailyTime(ot: UsageAccount): RemainingOnlineTime {
    const max = typeof ot.maxUsageTime === 'number' ? ot.maxUsageTime : 0;
    const used = typeof ot.usedTime === 'number' ? ot.usedTime : 0;
    let remaining = 0;
    if (typeof ot.maxUsageTime === 'number' && typeof ot.usedTime === 'number' && max > used) {
        remaining = max - used;
    }
    return computeRemainingOnlineTime({ total: max, remaining });
}

function setOrderPropertyWhen(items: ContingentsResult['contingents']): ContingentsResult['contingents'] {
    return items.map((item) => ({
        ...item,
        whenSortProperty: item.when === 'past' ? 0 : item.when === 'present' ? 1 : 2
    })).sort((a, b) => {
        const whenDiff = (a.whenSortProperty ?? 0) - (b.whenSortProperty ?? 0);
        return whenDiff !== 0 ? whenDiff : a.fromMinutes - b.fromMinutes;
    });
}

async function onlineTimeIntervalExpired(reload?: boolean): Promise<void> {
    try {
        const responses = await Promise.all([
            ctx.localTimestamp.getLocalTimestamp(reload),
            ctx.userProfile.getCurrentUsersProfile(reload),
            ctx.onlineTime.getRemainingTime(reload)
        ]);
        const timestamp = responses[0].data;
        const profile = responses[1].data || {};
        const ot = responses[2].data || {};
        internetBlocked.value = profile.internetBlocked === true;
        hasContingent.value = profile.controlmodeTime === true;
        hasDailyTime.value = profile.controlmodeMaxUsage === true;
        dailyTime.value = convertToDailyTime(ot);
        const contingentsResult = computeRemainingContingents(
            profile.internetAccessContingents || [],
            timestamp,
            dailyTime.value
        );
        contingentsResult.contingents = setOrderPropertyWhen(contingentsResult.contingents);
        contingents.value = contingentsResult;
        hasContingentsToday.value = !!contingentsResult && contingentsResult.contingents.length > 0;
        isOnline.value = !internetBlocked.value &&
            (!hasContingent.value || (hasContingent.value && contingentsResult.inContingent)) &&
            (!hasDailyTime.value || (hasDailyTime.value && ot.active === true));
        if (ot.active === true && hasContingent.value && !contingentsResult.inContingent) {
            void stopOnlineTimeInternal();
        }
    } catch (error) {
        ctx.logger.debug('Failed to update online time', error);
    }
}

function startOnlineTimeInterval(): void {
    if (interval === undefined) {
        interval = setInterval(() => {
            void onlineTimeIntervalExpired();
        }, 3000);
    }
}

function stopOnlineTimeInterval(): void {
    if (interval !== undefined) {
        clearInterval(interval);
        interval = undefined;
    }
}

async function startOnlineTime(): Promise<void> {
    isLoading.value = true;
    try {
        await ctx.onlineTime.startUsingRemainingTime();
        await onlineTimeIntervalExpired(true);
    } catch (e) {
        // Notification is not shown in the legacy card; keep state.
    } finally {
        isLoading.value = false;
    }
}

async function stopOnlineTimeInternal(): Promise<void> {
    isLoading.value = true;
    try {
        await ctx.onlineTime.stopUsingRemainingTime();
        await onlineTimeIntervalExpired(true);
    } catch (e) {
        // ignore
    } finally {
        isLoading.value = false;
    }
}

function stopOnlineTime(): void {
    void stopOnlineTimeInternal();
}

function hasMinutes(obj: HourMinuteDuration | undefined): boolean {
    return !!obj && obj.minutes !== undefined && obj.minutes !== '00' && obj.minutes !== '0';
}

function getLocalizedTime(time: HourMinuteDuration): string {
    const language = ctx.settings.locale().language || 'en';
    return convertTimeToStringByLanguage(time.hours, time.minutes, language);
}

const startStopDisabled = computed(() =>
    isLoading.value || (hasContingent.value && !(contingents.value && contingents.value.inContingent)));

const progressWidth = computed(() => {
    const value = dailyTime.value?.percentageUsed ?? 0;
    return Math.max(0, Math.min(100, value)) + '%';
});

onMounted(() => {
    ctx.dataService.registerComponentAsServiceListener('ONLINE_TIME', 'onlineTime');
    ctx.dataService.registerComponentAsServiceListener('ONLINE_TIME', 'UserProfileService');
    ctx.dataService.registerComponentAsServiceListener('ONLINE_TIME', 'LocalTimestampService');
    unsubDeviceSelected = ctx.events.on(EVENTS.DEVICE_SELECTED, () => {
        void onlineTimeIntervalExpired(true);
    });
    void onlineTimeIntervalExpired(true).finally(() => {
        isLoading.value = false;
    });
    startOnlineTimeInterval();
    scrollTimer = setTimeout(() => {
        scrollTimer = undefined;
        ctx.cards.scrollToCard('ONLINE_TIME');
    }, 300);
});

onBeforeUnmount(() => {
    if (scrollTimer !== undefined) {
        clearTimeout(scrollTimer);
    }
    stopOnlineTimeInterval();
    if (unsubDeviceSelected) {
        unsubDeviceSelected();
    }
    ctx.dataService.unregisterComponentAsServiceListener('ONLINE_TIME', 'onlineTime');
    ctx.dataService.unregisterComponentAsServiceListener('ONLINE_TIME', 'UserProfileService');
    ctx.dataService.unregisterComponentAsServiceListener('ONLINE_TIME', 'LocalTimestampService');
});
</script>

<template>
    <DashboardCard
        icon="/img/icons/ic_timelapse.svg"
        :card-title="t('ONLINE_TIME.CARD.TITLE')"
        tooltip="ONLINE_TIME.CARD.TOOLTIP"
        :card-id="cardId"
    >
        <template #content>
            <div class="online-time-card card-stack-center">
                <div class="online-time-status-row">
                    <div v-if="hasDailyTime" class="online-time-buttons">
                        <button
                            v-if="!isOnline"
                            type="button"
                            class="eb-button eb-button-primary"
                            :disabled="startStopDisabled"
                            :aria-label="t('ONLINE_TIME.CARD.BUTTON.START')"
                            @click="startOnlineTime"
                        >{{ t('ONLINE_TIME.CARD.BUTTON.START') }}</button>
                        <button
                            v-if="isOnline"
                            type="button"
                            class="eb-button eb-button-primary"
                            :disabled="startStopDisabled"
                            :aria-label="t('ONLINE_TIME.CARD.BUTTON.STOP')"
                            @click="stopOnlineTime"
                        >{{ t('ONLINE_TIME.CARD.BUTTON.STOP') }}</button>
                    </div>
                    <div class="online-time-state">
                        <span class="font-bold" v-if="isOnline">{{ t('ONLINE_TIME.CARD.LABEL.ONLINE') }}</span>
                        <span class="font-bold" v-else>{{ t('ONLINE_TIME.CARD.LABEL.OFFLINE') }}</span>
                        <span v-if="!isLoading" class="online-circle" :class="isOnline ? 'online' : 'offline'"></span>
                        <span v-if="isLoading" class="eb-spinner small-spinner" role="status"></span>
                    </div>
                </div>

                <div v-if="hasDailyTime && dailyTime" class="online-time-daily">
                    <div class="online-time-line">
                        <RichText :text="t('ONLINE_TIME.CARD.LABEL.TOTAL')" />
                        <span>{{ dailyTime.totalTime.hours }}</span>
                        <RichText :text="t('ONLINE_TIME.CARD.LABEL.HOURS')" />
                        <template v-if="hasMinutes(dailyTime.totalTime)">
                            <span>,&nbsp;</span>
                            <span>{{ dailyTime.totalTime.minutes }}</span>
                            <RichText :text="t('ONLINE_TIME.CARD.LABEL.MIN')" />
                        </template>
                    </div>
                    <div class="progress-bar" role="progressbar" :aria-valuenow="dailyTime.percentageUsed" aria-valuemin="0" aria-valuemax="100">
                        <div class="progress-bar-fill" :style="{ width: progressWidth }"></div>
                    </div>
                    <div v-if="!internetBlocked" class="online-time-line align-end">
                        <RichText :text="t('ONLINE_TIME.CARD.LABEL.REMAINING')" />
                        <span>{{ dailyTime.remainingTime.hours }}</span>
                        <RichText :text="t('ONLINE_TIME.CARD.LABEL.HOURS')" />
                        <template v-if="hasMinutes(dailyTime.remainingTime)">
                            <span>,&nbsp;</span>
                            <span>{{ dailyTime.remainingTime.minutes }}</span>
                            <RichText :text="t('ONLINE_TIME.CARD.LABEL.MIN')" />
                        </template>
                    </div>
                    <div v-else class="online-time-line align-end">
                        <span>{{ t('ONLINE_TIME.CARD.LABEL.INTERNET_BLOCKED') }}</span>
                    </div>
                </div>

                <hr v-if="hasContingent && hasDailyTime" class="fill-width">
                <div v-if="hasContingent" class="online-time-contingents">
                    <div class="font-bold">{{ t('ONLINE_TIME.CARD.LABEL.CONTINGENTS') }}</div>
                    <div v-if="hasContingentsToday" class="contingent-list">
                        <span
                            v-for="(contingent, index) in (contingents ? contingents.contingents : [])"
                            :key="index"
                            :class="'ebl-contingent-' + contingent.when"
                        >
                            {{ getLocalizedTime(contingent.start) }} - {{ getLocalizedTime(contingent.end) }}
                        </span>
                    </div>
                    <div v-else class="font-bold">{{ t('ONLINE_TIME.CARD.LABEL.NO_CONTINGENTS') }}</div>
                </div>
            </div>
        </template>
    </DashboardCard>
</template>
