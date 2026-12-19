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
import type {
    Contingent,
    ContingentsResult,
    DailyTime,
    DashboardProfile,
    DashboardUser,
    FilterList,
    HourMinuteDuration
} from '../../types';
import { sortByProperty } from '../../utils/arrayUtils';
import { convertTimeToStringByLanguage } from '../../utils/format';
import {
    computeDailyTime,
    computeRemainingContingents,
    computeRemainingOnlineTime,
    getLatestEndTimeForToday,
    getNextStartTimeForToday,
    hasContingentsToday as hasContingentsTodayFn,
    isInContingent,
    isOnline as isOnlineFn
} from '../../utils/onlineTime';
import DashboardCard from '../DashboardCard.vue';
import RichText from '../RichText.vue';

const props = defineProps<{ cardId: string; userId: number }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const initialLoading = ref(true);
const isLoading = ref(true);
const isUpdating = ref(false);
const referencingUser = ref<DashboardUser | undefined>(undefined);
const associatedProfile = ref<DashboardProfile | undefined>(undefined);
const hasTimeLimits = ref(false);
const hasBonusTime = ref(false);
const internetBlocked = ref(false);
const hasControlModeTime = ref(false);
const hasContingentToday = ref(true);
const hasBlackLists = ref(false);
const hasWhitelists = ref(false);
const hasContentFilter = ref(false);
const blockedContent = ref<FilterList[]>([]);
const exceptionContent = ref<FilterList[]>([]);
const dailyTime = ref<DailyTime | undefined>(undefined);
const contingents = ref<{ contingents: Contingent[]; statusDisplay?: ContingentsResult; hasContingent?: boolean }>({
    contingents: []
});
const startTime = ref<HourMinuteDuration | undefined>(undefined);
const bedtime = ref<HourMinuteDuration | undefined>(undefined);
const isOnline = ref(false);
const inContingent = ref(false);
let cardDataInterval: ReturnType<typeof setInterval> | undefined;
let scrollTimer: ReturnType<typeof setTimeout> | undefined;

const cardName = computed(() => 'PARENTAL_CONTROL_' + props.userId);
const userName = computed(() => referencingUser.value?.name);

function getFilterLists(): Promise<FilterList[]> {
    return ctx.filterService.getFilterLists().then((response) => {
        return Array.isArray(response.data) ? response.data : [];
    }).catch(() => []);
}

async function getFilterContent(inaccessible: number[] = [], accessible: number[] = []): Promise<void> {
    const lists = await getFilterLists();
    const lang = ctx.settings.locale().language || 'en';
    const activated: FilterList[] = [];
    lists.forEach((list) => {
        if (inaccessible.indexOf(list.id) > -1 || accessible.indexOf(list.id) > -1) {
            const copy: FilterList = { ...list };
            copy.localizedName = copy.builtin && copy.name ? copy.name[lang] : copy.customerCreatedName;
            copy.localizedDescription = copy.builtin && copy.description ? copy.description[lang] : '';
            copy.isActive = true;
            activated.push(copy);
        }
    });
    const blocked = activated.filter((list) => list.filterType === 'blacklist');
    const exceptions = activated.filter((list) => list.filterType === 'whitelist');
    blockedContent.value = sortByProperty(blocked as unknown as Array<Record<string, unknown>>, 'localizedName') as unknown as FilterList[];
    exceptionContent.value = sortByProperty(exceptions as unknown as Array<Record<string, unknown>>, 'localizedName') as unknown as FilterList[];
}

async function updateUserOnlineTime(userId: number): Promise<void> {
    const response = await ctx.onlineTime.getRemainingTimeById(userId);
    const daily = computeDailyTime(response.data || {});
    daily.timesDisplay = computeRemainingOnlineTime(daily.times);
    daily.hasDailyTime = hasTimeLimits.value;
    dailyTime.value = daily;
}

async function getTodaysContingents(list: Contingent[]): Promise<void> {
    try {
        const response = await ctx.localTimestamp.getLocalTimestamp();
        const timestamp = response.data;
        const service = ctx.onlineTime;
        void service;
        const result = computeRemainingContingents(list, timestamp, dailyTime.value);
        contingents.value = {
            contingents: list,
            statusDisplay: result,
            hasContingent: hasControlModeTime.value
        };
        hasContingentToday.value = hasContingentsTodayFn(list, timestamp);
        const nextStart = getNextStartTimeForToday(list, timestamp);
        startTime.value = nextStart && nextStart.start ? nextStart.start : undefined;
        const last = getLatestEndTimeForToday(list, timestamp);
        bedtime.value = last && last.end ? last.end : undefined;
    } catch (e) {
        // keep state
    }
}

async function updateData(): Promise<void> {
    try {
        await Promise.all([
            ctx.userService.getUsers(false),
            ctx.userProfile.getUserProfiles(false)
        ]);
        const user = ctx.userService.getUserById(props.userId);
        referencingUser.value = user;
        const profile = user ? ctx.userProfile.getUserProfileById(user.associatedProfileId) : undefined;
        associatedProfile.value = profile;
        if (!profile) {
            return;
        }
        hasBonusTime.value = hasBonusTimeFor(profile);
        internetBlocked.value = profile.internetBlocked === true;
        hasTimeLimits.value = profile.controlmodeMaxUsage === true;
        hasBlackLists.value = profile.controlmodeUrls === true &&
            profile.internetAccessRestrictionMode === 1 &&
            Array.isArray(profile.inaccessibleSitesPackages) &&
            profile.inaccessibleSitesPackages.length > 0;
        hasWhitelists.value = profile.controlmodeUrls === true &&
            profile.internetAccessRestrictionMode === 2 &&
            Array.isArray(profile.accessibleSitesPackages) &&
            profile.accessibleSitesPackages.length > 0;
        hasContentFilter.value = hasBlackLists.value || hasWhitelists.value;
        if (hasContentFilter.value) {
            await getFilterContent(profile.inaccessibleSitesPackages || [], profile.accessibleSitesPackages || []);
        }
        hasControlModeTime.value = profile.controlmodeTime === true;
        if (hasTimeLimits.value) {
            await updateUserOnlineTime(props.userId);
        }
        if (hasControlModeTime.value) {
            await getTodaysContingents(profile.internetAccessContingents || []);
        }
    } catch (e) {
        // keep state
    } finally {
        isOnline.value = isOnlineFn(dailyTime.value);
        inContingent.value = isInContingent(contingents.value);
    }
}

function hasBonusTimeFor(profile: DashboardProfile): boolean {
    const bonus = ctx.userProfile.getBonusTimeForToday(profile);
    return !!bonus && typeof bonus.bonusMinutes === 'number';
}

function isUserOnline(): boolean {
    return !internetBlocked.value && ((isOnline.value && inContingent.value) ||
        (!hasControlModeTime.value && isOnline.value) ||
        (inContingent.value && !hasTimeLimits.value) ||
        (!hasControlModeTime.value && !hasTimeLimits.value));
}

function onlineTimeStopped(): boolean {
    return hasTimeLimits.value && !isOnline.value && !internetBlocked.value &&
        (inContingent.value || !hasControlModeTime.value);
}

function loadingDone(): void {
    isLoading.value = false;
    initialLoading.value = false;
    isUpdating.value = false;
}

function setIsLoading(): void {
    isLoading.value = true;
}

async function waitWhileUpdating(): Promise<void> {
    while (isUpdating.value) {
        await new Promise((resolve) => setTimeout(resolve, 100));
    }
}

async function hasTimeLimitsChange(): Promise<void> {
    await waitWhileUpdating();
    setIsLoading();
    try {
        if (!associatedProfile.value) {
            return;
        }
        await ctx.userProfile.setControlModeMaxUsage(associatedProfile.value.id, hasTimeLimits.value);
        ctx.userProfile.invalidateCache();
        await updateData();
    } catch (e) {
        // ignore
    } finally {
        loadingDone();
    }
}

function hasContentFilterChange(): void {
    if (!associatedProfile.value) {
        return;
    }
    void ctx.userProfile.setControlModeContentFilter(associatedProfile.value.id, hasContentFilter.value).catch(() => undefined);
}

async function applyInternetAccess(block: boolean): Promise<void> {
    await waitWhileUpdating();
    setIsLoading();
    try {
        if (!associatedProfile.value) {
            return;
        }
        await ctx.userProfile.setInternetAccessStatus(associatedProfile.value.id, block);
        ctx.userProfile.invalidateCache();
        await updateData();
        await updateUserOnlineTime(props.userId);
    } catch (e) {
        // ignore
    } finally {
        loadingDone();
    }
}

function allowInternetAccess(): void {
    void applyInternetAccess(false);
}

function blockInternetAccess(): void {
    void applyInternetAccess(true);
}

async function addBonusTimeForToday(): Promise<void> {
    await waitWhileUpdating();
    if (isUpdating.value || !associatedProfile.value) {
        return;
    }
    setIsLoading();
    try {
        await ctx.userProfile.addBonusTimeForToday(associatedProfile.value.id, 10);
        ctx.userProfile.invalidateCache();
        await updateData();
    } catch (e) {
        // ignore
    } finally {
        loadingDone();
    }
}

async function resetBonusTimeForToday(): Promise<void> {
    await waitWhileUpdating();
    if (isUpdating.value || !associatedProfile.value) {
        return;
    }
    setIsLoading();
    try {
        await ctx.userProfile.resetBonusTimeForToday(associatedProfile.value.id);
        ctx.userProfile.invalidateCache();
        await updateData();
    } catch (e) {
        // ignore
    } finally {
        loadingDone();
    }
}

function editUser(): void {
    ctx.redirect.toConsole(false, '/#!/parentalcontrol/users/' + props.userId);
}

function showUsedTime(timesDisplay: DailyTime['timesDisplay']): boolean {
    return !!timesDisplay && !!timesDisplay.usedTime &&
        typeof timesDisplay.usedTime.hours === 'number' && !Number.isNaN(timesDisplay.usedTime.hours);
}

function showRemainingTime(timesDisplay: DailyTime['timesDisplay']): boolean {
    return !!timesDisplay && !!timesDisplay.remainingTime &&
        typeof timesDisplay.remainingTime.hours === 'number' && !Number.isNaN(timesDisplay.remainingTime.hours);
}

function getConvertedTime(time: HourMinuteDuration | undefined): string {
    if (time && time.hours !== undefined && time.minutes !== undefined) {
        const language = ctx.settings.locale().language || 'en';
        return convertTimeToStringByLanguage(time.hours, time.minutes, language);
    }
    return '';
}

function getListAsCommaSeparatedString(list: FilterList[], property: string): string {
    return Array.isArray(list) ? list.map((entry) => String(entry[property] || '')).join(', ') : '';
}

function isMaxTimeReached(): boolean {
    return !!dailyTime.value && !!dailyTime.value.times &&
        typeof dailyTime.value.times.remaining === 'number' &&
        dailyTime.value.times.remaining >= 86400;
}

onMounted(() => {
    setIsLoading();
    initialLoading.value = true;
    contingents.value = { contingents: [] };
    hasContingentToday.value = true;
    ctx.dataService.registerComponentAsServiceListener(cardName.value, 'UserService');
    ctx.dataService.registerComponentAsServiceListener(cardName.value, 'UserProfileService');
    void updateData().finally(loadingDone);
    cardDataInterval = setInterval(() => {
        if (!isLoading.value) {
            isUpdating.value = true;
            void updateData().finally(loadingDone);
        }
    }, 3000);
    scrollTimer = setTimeout(() => {
        scrollTimer = undefined;
        ctx.cards.scrollToCard(cardName.value);
    }, 300);
});

onBeforeUnmount(() => {
    if (cardDataInterval !== undefined) {
        clearInterval(cardDataInterval);
    }
    if (scrollTimer !== undefined) {
        clearTimeout(scrollTimer);
    }
    ctx.dataService.unregisterComponentAsServiceListener(cardName.value, 'UserService');
    ctx.dataService.unregisterComponentAsServiceListener(cardName.value, 'UserProfileService');
});
</script>

<template>
    <DashboardCard
        :card-title="t('PARENTAL_CONTROL.CARD.TITLE', { param: userName || '' })"
        icon="/img/icons/icons8-teddy-bear.svg"
        tooltip="PARENTAL_CONTROL.CARD.TOOLTIP"
        :card-id="cardId"
    >
        <template #content>
            <div class="parental-control-card">
                <div class="pc-status-row">
                    <div class="pc-status-label">
                        <span v-if="!initialLoading && isUserOnline()" class="font-bold">{{ t('PARENTAL_CONTROL.CARD.LABEL.ONLINE') }}</span>
                        <span v-if="!initialLoading && !isUserOnline() && !onlineTimeStopped() && !internetBlocked" class="font-bold">{{ t('PARENTAL_CONTROL.CARD.LABEL.OFFLINE') }}</span>
                        <span v-if="!initialLoading && internetBlocked" class="font-bold">{{ t('PARENTAL_CONTROL.CARD.LABEL.LOCKED') }}</span>
                        <span v-if="!initialLoading && onlineTimeStopped()" class="font-bold">{{ t('PARENTAL_CONTROL.CARD.LABEL.NO_TIME') }}</span>
                        <span v-if="initialLoading" class="eb-spinner small-spinner" role="status"></span>
                    </div>
                    <span
                        class="online-circle"
                        :class="isUserOnline() ? 'online' : onlineTimeStopped() ? 'unavailable' : 'offline'"
                    ></span>
                    <button
                        v-if="!internetBlocked"
                        type="button"
                        class="eb-button eb-button-primary eb-delete-button"
                        :disabled="isLoading"
                        :aria-label="t('PARENTAL_CONTROL.CARD.BUTTON.BLOCK_INTERNET')"
                        @click="blockInternetAccess"
                    >
                        <span class="hide-xs">{{ t('PARENTAL_CONTROL.CARD.BUTTON.BLOCK_INTERNET') }}</span>
                        <span class="hide-gt-xs">{{ t('PARENTAL_CONTROL.CARD.BUTTON.BLOCK_INTERNET_XS') }}</span>
                    </button>
                    <button
                        v-else
                        type="button"
                        class="eb-button eb-button-primary"
                        :disabled="isLoading"
                        :aria-label="t('PARENTAL_CONTROL.CARD.BUTTON.ALLOW_INTERNET')"
                        @click="allowInternetAccess"
                    >
                        <span class="hide-xs">{{ t('PARENTAL_CONTROL.CARD.BUTTON.ALLOW_INTERNET') }}</span>
                        <span class="hide-gt-xs">{{ t('PARENTAL_CONTROL.CARD.BUTTON.ALLOW_INTERNET_XS') }}</span>
                    </button>
                </div>

                <div class="pc-row pc-line-height">
                    <span class="font-bold">{{ t('PARENTAL_CONTROL.CARD.LABEL.SWITCH_TIME_LIMITS') }}</span>
                    <input
                        v-model="hasTimeLimits"
                        type="checkbox"
                        class="switch-input"
                        :disabled="internetBlocked || isLoading"
                        :aria-label="t('PARENTAL_CONTROL.CARD.LABEL.SWITCH_TIME_LIMITS')"
                        @change="hasTimeLimitsChange"
                    >
                </div>

                <template v-if="hasTimeLimits">
                    <div class="pc-row pc-line-height">
                        <span class="pc-label">{{ t('PARENTAL_CONTROL.CARD.LABEL.USED_TIME') }}</span>
                        <span v-if="dailyTime && showUsedTime(dailyTime.timesDisplay)" class="pc-time">
                            <span>{{ dailyTime.timesDisplay!.usedTime.hours }}</span>:<span>{{ dailyTime.timesDisplay!.usedTime.minutes }}</span>
                            <RichText class="pc-time-unit" :text="t('PARENTAL_CONTROL.CARD.LABEL.TIME_UNIT')" />
                        </span>
                    </div>
                    <div class="pc-row pc-line-height">
                        <span class="pc-label">{{ t('PARENTAL_CONTROL.CARD.LABEL.REMAINING_TIME') }}</span>
                        <span v-if="dailyTime && showRemainingTime(dailyTime.timesDisplay)" class="pc-time">
                            {{ dailyTime.timesDisplay!.remainingTime.hours }}:{{ dailyTime.timesDisplay!.remainingTime.minutes }}
                            <RichText class="pc-time-unit" :text="t('PARENTAL_CONTROL.CARD.LABEL.TIME_UNIT')" />
                        </span>
                        <span class="pc-time-actions">
                            <button
                                type="button"
                                class="eb-button eb-button-flat pc-add-time"
                                :disabled="internetBlocked || isMaxTimeReached() || isLoading"
                                :aria-label="t('PARENTAL_CONTROL.CARD.BUTTON.ADD_TIME')"
                                @click="addBonusTimeForToday"
                            ><RichText :text="t('PARENTAL_CONTROL.CARD.BUTTON.ADD_TIME')" /></button>
                            <button
                                type="button"
                                class="eb-button eb-button-flat pc-reset-bonus"
                                :disabled="!hasBonusTime || internetBlocked || isLoading"
                                :aria-label="t('PARENTAL_CONTROL.CARD.BUTTON.RESET')"
                                :title="t('PARENTAL_CONTROL.CARD.BUTTON.RESET_BONUS')"
                                @click="hasBonusTime && !internetBlocked && !isLoading ? resetBonusTimeForToday() : undefined"
                            >
                                <img src="/img/icons/ic_remove_circle_black.svg" alt="" aria-hidden="true">
                            </button>
                        </span>
                    </div>
                </template>

                <div v-if="!isLoading && !hasContingentToday && hasControlModeTime" class="pc-centered font-bold">
                    {{ t('PARENTAL_CONTROL.CARD.LABEL.NO_CONTINGENT_TODAY') }}
                </div>

                <div v-if="startTime && hasContingentToday && hasControlModeTime" class="pc-row pc-line-height">
                    <span class="pc-label">{{ t('PARENTAL_CONTROL.CARD.LABEL.START_TIME') }}</span>
                    <span>{{ getConvertedTime(startTime) }}</span>
                </div>

                <div v-if="hasContingentToday && hasControlModeTime" class="pc-row pc-line-height">
                    <span class="pc-label">{{ t('PARENTAL_CONTROL.CARD.LABEL.BEDTIME') }}</span>
                    <span v-if="bedtime">{{ getConvertedTime(bedtime) }}</span>
                    <span v-else>{{ t('PARENTAL_CONTROL.CARD.LABEL.NO_BEDTIME') }}</span>
                </div>

                <div v-if="hasBlackLists" class="pc-filter-section">
                    <hr>
                    <div class="pc-filter-row">
                        <span class="pc-label">{{ t('PARENTAL_CONTROL.CARD.LABEL.BLOCKED_PAGE_VIEW') }}</span>
                        <span class="font-italic">{{ getListAsCommaSeparatedString(blockedContent, 'localizedName') }}</span>
                    </div>
                    <div v-if="exceptionContent.length > 0" class="pc-filter-row">
                        <span class="pc-label">{{ t('PARENTAL_CONTROL.CARD.LABEL.EXCEPTION_PAGE_VIEW') }}</span>
                        <span class="font-italic">{{ getListAsCommaSeparatedString(exceptionContent, 'localizedName') }}</span>
                    </div>
                </div>

                <div v-if="hasWhitelists" class="pc-filter-section">
                    <hr>
                    <div class="pc-filter-row">
                        <span class="pc-label">{{ t('PARENTAL_CONTROL.CARD.LABEL.ALLOWED_PAGE_VIEW') }}</span>
                        <span class="font-italic">{{ getListAsCommaSeparatedString(exceptionContent, 'localizedName') }}</span>
                    </div>
                </div>
            </div>
        </template>
        <template #actions>
            <button type="button" class="eb-button eb-button-flat" @click="editUser">
                {{ t('PARENTAL_CONTROL.CARD.BUTTON.EDIT') }}
            </button>
        </template>
    </DashboardCard>
</template>
