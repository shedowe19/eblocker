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
import { formatDuration } from '../../utils/format';
import DashboardCard from '../DashboardCard.vue';

const props = defineProps<{ cardId: string }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const PAUSE_INTERVAL = 300;
const pausingAllowed = ref(false);
const remainingPauseInSeconds = ref(0);
const pauseIsPending = ref(false);
let countdownTimer: ReturnType<typeof setInterval> | undefined;
let scrollTimer: ReturnType<typeof setTimeout> | undefined;
let deviceUpdateTimer: ReturnType<typeof setTimeout> | undefined;
let countdownTicks = 0;
let unsubDeviceSelected: (() => void) | undefined;

const paused = computed(() => remainingPauseInSeconds.value > 0);
const duration = computed(() => formatDuration(remainingPauseInSeconds.value));
const collapsedTitle = computed(() => remainingPauseInSeconds.value > 0
    ? t('PAUSE.CARD.TITLE_COLLAPSED_PAUSED', { sec: duration.value })
    : t('PAUSE.CARD.TITLE'));

function setRemainingPauseInSeconds(seconds: number): void {
    remainingPauseInSeconds.value = Math.max(seconds || 0, 0);
}

async function getPause(reload?: boolean): Promise<void> {
    try {
        const response = await ctx.pause.getPause(reload);
        setRemainingPauseInSeconds(response.data?.pausing || 0);
        pausingAllowed.value = response.data?.pausingAllowed === true;
        if (paused.value) {
            startCountdownTimer();
        } else {
            stopCountdownTimer();
        }
    } catch (error) {
        ctx.logger.error('Could not get pause: ' + JSON.stringify(error));
    }
}

async function setPause(seconds: number): Promise<boolean> {
    pauseIsPending.value = true;
    try {
        const response = await ctx.pause.setPause(seconds);
        setRemainingPauseInSeconds(typeof response?.pausing === 'number' ? response.pausing : seconds);
        return true;
    } catch (error) {
        ctx.logger.error('Could not set pause: ' + JSON.stringify(error));
        return false;
    } finally {
        pauseIsPending.value = false;
    }
}

function onDeviceStateUpdate(): void {
    void ctx.deviceSelector.onDeviceUpdate();
}

function startPause(): void {
    void setPause(PAUSE_INTERVAL).then((ok) => {
        if (ok) {
            startCountdownTimer();
            ctx.logger.info('Pause started');
            onDeviceStateUpdate();
        }
    });
}

function stopPause(): void {
    void setPause(0).then((ok) => {
        if (ok) {
            stopCountdownTimer();
            ctx.logger.info('Pause stopped');
            onDeviceStateUpdate();
        }
    });
}

function minusFive(): void {
    if (remainingPauseInSeconds.value - PAUSE_INTERVAL > 0) {
        void setPause(remainingPauseInSeconds.value - PAUSE_INTERVAL);
    } else {
        stopPause();
    }
}

function plusFive(): void {
    void setPause(remainingPauseInSeconds.value + PAUSE_INTERVAL);
}

function updatePausing(): void {
    countdownTicks++;
    if (remainingPauseInSeconds.value > 0) {
        remainingPauseInSeconds.value--;
    }
    if (remainingPauseInSeconds.value <= 0) {
        stopCountdownTimer();
        ctx.logger.info('Pause ended');
        deviceUpdateTimer = setTimeout(() => {
            deviceUpdateTimer = undefined;
            onDeviceStateUpdate();
        }, 2000);
        return;
    }
    if (countdownTicks % 10 === 0) {
        ctx.logger.info('Syncing pause with backend');
        void getPause(true);
    }
}

function startCountdownTimer(): void {
    if (countdownTimer !== undefined) {
        return;
    }
    countdownTimer = setInterval(updatePausing, 1000);
}

function stopCountdownTimer(): void {
    if (countdownTimer !== undefined) {
        clearInterval(countdownTimer);
        countdownTimer = undefined;
        countdownTicks = 0;
    }
}

onMounted(() => {
    ctx.dataService.registerComponentAsServiceListener('PAUSE', 'PauseService');
    unsubDeviceSelected = ctx.events.on(EVENTS.DEVICE_SELECTED, () => {
        stopCountdownTimer();
        void getPause(true);
    });
    void getPause(true);
    scrollTimer = setTimeout(() => {
        scrollTimer = undefined;
        ctx.cards.scrollToCard('PAUSE');
    }, 300);
});

onBeforeUnmount(() => {
    stopCountdownTimer();
    if (scrollTimer !== undefined) {
        clearTimeout(scrollTimer);
    }
    if (deviceUpdateTimer !== undefined) {
        clearTimeout(deviceUpdateTimer);
    }
    if (unsubDeviceSelected) {
        unsubDeviceSelected();
    }
    ctx.dataService.unregisterComponentAsServiceListener('PAUSE', 'PauseService');
});
</script>

<template>
    <DashboardCard
        icon="/img/icons/ic_pause_circle_outline.svg"
        :card-title="t('PAUSE.CARD.TITLE')"
        :collapsed-title="collapsedTitle"
        tooltip="PAUSE.CARD.TOOLTIP"
        :card-id="cardId"
        :hide-top-divider="!paused"
    >
        <template #content>
            <div v-if="paused" class="card-stack-center">
                <span class="md-body-1">{{ t('PAUSE.CARD.TEXT.PAUSED') }}</span>
                <div class="pause-controls">
                    <button type="button" class="eb-button eb-button-flat" @click="minusFive">
                        {{ t('PAUSE.CARD.BUTTON.MINUS_FIVE') }}
                    </button>
                    <span class="md-display-1">{{ duration }}</span>
                    <button type="button" class="eb-button eb-button-flat" @click="plusFive">
                        {{ t('PAUSE.CARD.BUTTON.PLUS_FIVE') }}
                    </button>
                </div>
            </div>
        </template>
        <template #actions>
            <button
                v-if="!paused"
                type="button"
                class="eb-button eb-button-flat"
                :disabled="pauseIsPending"
                @click="startPause"
            >
                {{ t('PAUSE.CARD.BUTTON.START') }}
            </button>
            <button
                v-if="paused"
                type="button"
                class="eb-button eb-button-flat"
                :disabled="pauseIsPending"
                @click="stopPause"
            >
                {{ t('PAUSE.CARD.BUTTON.STOP') }}
            </button>
            <span v-if="pauseIsPending" class="eb-spinner small-spinner" role="status" :aria-label="t('APP.LOADING')"></span>
        </template>
    </DashboardCard>
</template>
