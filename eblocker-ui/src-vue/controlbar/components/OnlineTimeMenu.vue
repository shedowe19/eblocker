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
import { computed, inject, onMounted, reactive, ref } from 'vue';
import { controlbarContextKey } from '../context';
import { useDropdown } from '../composables/useDropdown';
import type { AccessContingent, EffectiveUserProfile, RemainingTime, UsageAccount } from '../types';
import { getRemainingTime, sortContingents } from '../utils/onlineTime';
import ControlbarButton from './ControlbarButton.vue';

const ctx = inject(controlbarContextKey)!;
const t = ctx.i18n.t;

const { rootRef, isOpen, toggleSelect } = useDropdown('CONTROLBAR.MENU.ONLINE_TIME.LABEL');

const profile = reactive<{
    profileName?: string;
    showContingents: boolean;
    showUsageActions: boolean;
    contingents: AccessContingent[];
    remainingTime: RemainingTime;
    usage?: UsageAccount;
}>({
    profileName: undefined,
    showContingents: false,
    showUsageActions: false,
    contingents: [],
    remainingTime: { hours: 0, minutes: 0 },
    usage: undefined
});
const loading = ref(true);
let userProfile: EffectiveUserProfile | undefined;

const locale = computed(() => ctx.i18n.locale.value);

const remainingText = computed(() => {
    if (profile.remainingTime.minutes === undefined) {
        return '';
    }
    const prefix = t('CONTROLBAR.MENU.ONLINE_TIME.MENU.REMAINING_TIME.PREFIX');
    const infix = t('CONTROLBAR.MENU.ONLINE_TIME.MENU.REMAINING_TIME.INFIX', {
        hours: profile.remainingTime.hours
    });
    const postfix = t('CONTROLBAR.MENU.ONLINE_TIME.MENU.REMAINING_TIME.POSTFIX', {
        min: profile.remainingTime.minutes
    });
    return [prefix, infix, postfix].map((part) => part.trim()).filter((part) => part.length > 0).join(' ');
});

const showStartUsage = computed(() => profile.showUsageActions &&
    !(profile.usage && profile.usage.active));

const showStopUsage = computed(() => profile.showUsageActions &&
    Boolean(profile.usage && profile.usage.active));

const sortedContingents = computed(() => sortContingents(profile.contingents));

function getContingentDay(contingent: AccessContingent): string {
    const key = ctx.accessContingent.getContingentDay(contingent);
    return key ? t(key) : '';
}

function getContingentDisplayTime(minutesFromMidnight: number): string {
    return ctx.accessContingent.getContingentDisplayTime(minutesFromMidnight, locale.value);
}

async function setUserProfile(): Promise<void> {
    try {
        const response = await ctx.device.getCurrentDevice();
        const data = response.data || {};
        userProfile = data.effectiveUserProfile || {};
        profile.profileName = userProfile.name;
        profile.showContingents = Boolean(userProfile.controlmodeTime);
        profile.showUsageActions = Boolean(userProfile.controlmodeMaxUsage);
        profile.contingents = userProfile.internetAccessContingents || [];
    } catch (error) {
        userProfile = undefined;
    } finally {
        loading.value = false;
    }
}

async function getTimeStamp(): Promise<void> {
    loading.value = true;
    let minuteOfDay = 0;
    let dayOfWeek = 0;
    try {
        const timeResponse = await ctx.time.getLocalTime();
        const timestamp = timeResponse.data;
        minuteOfDay = (timestamp.hour || 0) * 60 + (timestamp.minute || 0);
        dayOfWeek = timestamp.dayOfWeek || 0;
        const usageResponse = await ctx.accessUsage.getUsage();
        const usage = usageResponse.data || {};
        profile.usage = usage;
        if (userProfile !== undefined) {
            profile.remainingTime = getRemainingTime(dayOfWeek, minuteOfDay, userProfile, usage);
        } else {
            ctx.logger.error('Unable to get remaining online time; userprofile is undefined.');
        }
    } catch (error) {
        // Errors are logged by the services.
    } finally {
        loading.value = false;
    }
}

async function startUsage(): Promise<void> {
    try {
        await ctx.accessUsage.startUsage();
        await getTimeStamp();
    } catch (error) {
        // Error is logged by the service.
    }
}

async function stopUsage(): Promise<void> {
    try {
        await ctx.accessUsage.stopUsage();
        await getTimeStamp();
    } catch (error) {
        // Error is logged by the service.
    }
}

function handleButtonClick(): void {
    toggleSelect();
    void getTimeStamp();
}

onMounted(() => {
    void setUserProfile();
});

defineExpose({
    getTimeStamp,
    getRemainingTime,
    startUsage,
    stopUsage,
    getContingentDay,
    getContingentDisplayTime,
    profile,
    loading
});
</script>

<template>
    <div ref="rootRef" class="controlbar-dropdown-root">
        <ControlbarButton
            :label="t('CONTROLBAR.MENU.ONLINE_TIME.LABEL')"
            image-url="/img/icons/ic_timelapse.svg"
            :tooltip="t('CONTROLBAR.MENU.ONLINE_TIME.TOOLTIP')"
            :tooltip-disabled="isOpen"
            has-popup
            :expanded="isOpen"
            @click="handleButtonClick"
        />

        <div v-show="isOpen" class="controlbar-dropdown-menu online-time-menu" role="menu">
            <div v-if="loading" class="online-time-loading">
                <span class="eb-spinner online-time-spinner" aria-hidden="true"></span>
            </div>

            <div v-else>
                <div class="controlbar-dropdown-all-options online-time-remaining">
                    <div class="controlbar-dropdown-option text-only online-time-remaining-row">
                        <span>{{ remainingText }}</span>
                    </div>

                    <div v-if="profile.showUsageActions" class="controlbar-divider online-time-divider"></div>

                    <div
                        v-if="showStartUsage"
                        class="controlbar-dropdown-option unselectable online-time-option"
                        :title="t('CONTROLBAR.MENU.ONLINE_TIME.MENU.TOOLTIP.USAGE_START')"
                        @click="startUsage"
                    >
                        <span class="online-time-option-icon">
                            <img
                                class="icon-opacity"
                                src="/img/icons/ic_play_arrow_black.svg"
                                alt=""
                                aria-hidden="true"
                            >
                        </span>
                        <span class="online-time-option-label">
                            <span>{{ t('CONTROLBAR.MENU.ONLINE_TIME.MENU.ACTION.USAGE_START') }}</span>
                        </span>
                    </div>

                    <div
                        v-if="showStopUsage"
                        class="controlbar-dropdown-option unselectable online-time-option"
                        :title="t('CONTROLBAR.MENU.ONLINE_TIME.MENU.TOOLTIP.USAGE_STOP')"
                        @click="stopUsage"
                    >
                        <span class="online-time-option-icon">
                            <img
                                class="icon-opacity"
                                src="/img/icons/ic_stop_black.svg"
                                alt=""
                                aria-hidden="true"
                            >
                        </span>
                        <span class="online-time-option-label">
                            <span>{{ t('CONTROLBAR.MENU.ONLINE_TIME.MENU.ACTION.USAGE_STOP') }}</span>
                        </span>
                    </div>
                </div>

                <div class="controlbar-dropdown-all-options online-time-contingents">
                    <div v-if="profile.showContingents" class="controlbar-divider"></div>

                    <div
                        v-if="profile.showContingents"
                        class="controlbar-dropdown-option text-only online-time-contingents-header"
                    >
                        <span :title="profile.profileName">
                            {{ t('CONTROLBAR.MENU.ONLINE_TIME.MENU.ACCESS_CONTINGENTS_FOR') }}
                        </span>
                    </div>

                    <template v-if="profile.showContingents">
                        <div
                            v-for="(contingent, index) in sortedContingents"
                            :key="index"
                            class="controlbar-dropdown-option text-only online-time-contingent"
                        >
                            <span class="online-time-contingent-day">{{ getContingentDay(contingent) }}</span>
                            <span class="online-time-contingent-time">
                                {{ getContingentDisplayTime(contingent.fromMinutes ?? 0) }}
                                -
                                {{ getContingentDisplayTime(contingent.tillMinutes ?? 0) }}
                            </span>
                        </div>
                        <div
                            v-if="sortedContingents.length > 0"
                            class="online-time-contingents-spacer"
                        ></div>
                    </template>
                </div>
            </div>
        </div>
    </div>
</template>
