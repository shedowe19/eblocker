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
import type { DashboardDevice, IconSettings } from '../../types';
import DashboardCard from '../DashboardCard.vue';

const props = defineProps<{ cardId: string }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const show = ref(false);
const fiveSeconds = ref(false);
const browserOnly = ref(false);
const iconPosition = ref('RIGHT');
const device = ref<DashboardDevice>({});
const sslGloballyEnabled = ref(false);
let updateInterval: ReturnType<typeof setInterval> | undefined;
let scrollTimer: ReturnType<typeof setTimeout> | undefined;

const status = computed(() =>
    (!sslGloballyEnabled.value || !device.value.sslEnabled) && device.value.displayIconOn ? 'WARN' : '');

function parseSettings(settings: IconSettings): void {
    show.value = settings.enabled === true;
    fiveSeconds.value = settings.fiveSeconds === true;
    browserOnly.value = settings.browserOnly === true;
    iconPosition.value = settings.iconPosition || 'RIGHT';
}

function applyDeviceIconMode(dev: DashboardDevice): DashboardDevice {
    const copy = { ...dev };
    if (copy.iconMode === 'OFF') {
        copy.displayIconOn = false;
        copy.displayIconFiveSeconds = false;
        copy.displayIconBrowserOnly = false;
    } else if (copy.iconMode === 'ON_ALL_DEVICES') {
        copy.displayIconOn = true;
        copy.displayIconFiveSeconds = false;
        copy.displayIconBrowserOnly = false;
    } else if (copy.iconMode === 'ON') {
        copy.displayIconOn = true;
        copy.displayIconFiveSeconds = false;
        copy.displayIconBrowserOnly = true;
    } else if (copy.iconMode === 'FIVE_SECONDS') {
        copy.displayIconOn = true;
        copy.displayIconFiveSeconds = true;
        copy.displayIconBrowserOnly = false;
    } else if (copy.iconMode === 'FIVE_SECONDS_BROWSER_ONLY') {
        copy.displayIconOn = true;
        copy.displayIconFiveSeconds = true;
        copy.displayIconBrowserOnly = true;
    }
    return copy;
}

async function getDevice(reload?: boolean): Promise<void> {
    try {
        const response = await ctx.deviceService.getDevice(reload);
        device.value = applyDeviceIconMode(response.data || {});
    } catch (e) {
        // handled by service logging
    }
}

async function getSslState(): Promise<void> {
    try {
        const response = await ctx.ssl.getSslStatus();
        sslGloballyEnabled.value = response.data?.globalSslStatus === true;
    } catch (e) {
        // handled by service logging
    }
}

function updateData(): void {
    void getDevice();
    void getSslState();
}

function reset(): void {
    ctx.icon.resetSettings().then(parseSettings).catch(() => undefined);
}

function onChange(): void {
    const settings: IconSettings = {
        enabled: show.value,
        fiveSeconds: fiveSeconds.value,
        browserOnly: browserOnly.value,
        iconPosition: iconPosition.value
    };
    ctx.icon.setSettings(settings).then(parseSettings).catch(() => undefined)
        .finally(() => { void getDevice(true); });
}

onMounted(() => {
    ctx.icon.getSettings().then(parseSettings).catch(() => undefined);
    updateData();
    updateInterval = setInterval(updateData, 2000);
    ctx.dataService.registerComponentAsServiceListener('ICON', 'SslService');
    ctx.dataService.registerComponentAsServiceListener('ICON', 'DeviceService');
    scrollTimer = setTimeout(() => {
        scrollTimer = undefined;
        ctx.cards.scrollToCard('ICON');
    }, 300);
});

onBeforeUnmount(() => {
    if (updateInterval !== undefined) {
        clearInterval(updateInterval);
    }
    if (scrollTimer !== undefined) {
        clearTimeout(scrollTimer);
    }
    ctx.dataService.unregisterComponentAsServiceListener('ICON', 'SslService');
    ctx.dataService.unregisterComponentAsServiceListener('ICON', 'DeviceService');
});
</script>

<template>
    <DashboardCard
        icon="/img/icons/eblocker.svg"
        :card-title="t('ICON.CARD.TITLE')"
        tooltip="ICON.CARD.TOOLTIP"
        :card-id="cardId"
        :status="status"
    >
        <template #content>
            <div v-if="(!sslGloballyEnabled || !device.sslEnabled) && device.displayIconOn" class="card-warning-row">
                <img src="/img/icons/ic_warning.svg" alt="" aria-hidden="true">
                <span>{{ t('ICON.CARD.LABEL_NO_HTTPS_IN_MANUAL') }}</span>
            </div>
            <div class="icon-card-options">
                <label class="dashboard-checkbox-label icon-main-option">
                    <input
                        v-model="show"
                        type="checkbox"
                        :disabled="device.controlBarAutoMode === true"
                        @change="onChange"
                    >
                    <span>{{ t('ICON.CARD.LABEL_DISPLAY_ON') }}</span>
                </label>
                <div v-if="show" class="icon-sub-options">
                    <label class="dashboard-checkbox-label">
                        <input v-model="fiveSeconds" type="checkbox" @change="onChange">
                        <span>{{ t('ICON.CARD.LABEL_DURATION') }}</span>
                    </label>
                    <label class="dashboard-checkbox-label">
                        <input v-model="browserOnly" type="checkbox" @change="onChange">
                        <span>{{ t('ICON.CARD.LABEL_BROWSER_ONLY') }}</span>
                    </label>
                </div>
                <div v-if="show" class="icon-position">
                    <span>{{ t('ICON.CARD.LABEL_ICON_HEADING') }}</span>
                    <div class="icon-position-options">
                        <label class="dashboard-radio-label">
                            <input v-model="iconPosition" type="radio" value="LEFT" @change="onChange">
                            <span>{{ t('ICON.CARD.LABEL_ICON_LEFT') }}</span>
                        </label>
                        <label class="dashboard-radio-label">
                            <input v-model="iconPosition" type="radio" value="RIGHT" @change="onChange">
                            <span>{{ t('ICON.CARD.LABEL_ICON_RIGHT') }}</span>
                        </label>
                    </div>
                </div>
            </div>
        </template>
        <template #actions>
            <button type="button" class="eb-button eb-button-flat" @click="reset">
                {{ t('ICON.CARD.BUTTON.RESET') }}
            </button>
        </template>
    </DashboardCard>
</template>
