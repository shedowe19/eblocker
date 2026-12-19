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
import { EVENTS } from '../../services/EventBus';
import type { DashboardDevice } from '../../types';
import DashboardCard from '../DashboardCard.vue';

const props = defineProps<{ cardId: string }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const device = ref<DashboardDevice>({});
const globalSslEnabled = ref(false);
const domainFilterActive = ref(false);
const patternFilterActive = ref(false);
let scrollTimer: ReturnType<typeof setTimeout> | undefined;
let unsubSelected: (() => void) | undefined;
let unsubUpdated: (() => void) | undefined;

function getEffectiveFilterMode(globalSsl: boolean, dev: DashboardDevice): string {
    if (dev.filterMode !== 'AUTOMATIC') {
        return dev.filterMode || 'AUTOMATIC';
    }
    return globalSsl && dev.sslEnabled === true ? 'ADVANCED' : 'PLUG_AND_PLAY';
}

async function loadData(): Promise<void> {
    try {
        const response = await ctx.ssl.getSslStatus();
        globalSslEnabled.value = response.data?.globalSslStatus === true;
    } catch (e) {
        ctx.logger.error('Could not get SSL status', e);
    }
    const selected = ctx.deviceSelector.getSelectedDevice();
    device.value = selected ? { ...selected } : {};
    const filterMode = getEffectiveFilterMode(globalSslEnabled.value, device.value);
    domainFilterActive.value = filterMode === 'PLUG_AND_PLAY';
    patternFilterActive.value = filterMode === 'ADVANCED';
}

function onChangeDevice(): void {
    void ctx.deviceService.update(device.value).then((response) => {
        if (response.data && typeof response.data === 'object') {
            device.value = response.data;
        }
    }, (response) => {
        ctx.logger.error('Could not en-/disable state of device', response);
    });
}

onMounted(() => {
    void loadData();
    unsubSelected = ctx.events.on(EVENTS.DEVICE_SELECTED, () => { void loadData(); });
    unsubUpdated = ctx.events.on(EVENTS.DEVICE_UPDATED, () => { void loadData(); });
    scrollTimer = setTimeout(() => {
        scrollTimer = undefined;
        ctx.cards.scrollToCard('DEVICE_STATUS');
    }, 300);
});

onBeforeUnmount(() => {
    if (scrollTimer !== undefined) {
        clearTimeout(scrollTimer);
    }
    if (unsubSelected) {
        unsubSelected();
    }
    if (unsubUpdated) {
        unsubUpdated();
    }
});
</script>

<template>
    <DashboardCard
        icon="/img/icons/ic_computer_black.svg"
        :card-title="t('DEVICE_STATUS.CARD.TITLE')"
        tooltip="DEVICE_STATUS.CARD.TOOLTIP"
        :card-id="cardId"
    >
        <template #content>
            <div class="device-status-card">
                <label class="switch-row">
                    <input
                        v-model="device.enabled"
                        type="checkbox"
                        class="switch-input"
                        :aria-label="t('DEVICE_STATUS.CARD.TITLE')"
                        @change="onChangeDevice"
                    >
                    <span class="switch-label">
                        {{ device.enabled ? t('DEVICE_STATUS.CARD.DEVICE.ENABLED') : t('DEVICE_STATUS.CARD.DEVICE.DISABLED') }}
                    </span>
                </label>
                <div v-if="device.enabled" class="device-status-blocking">
                    <label class="dashboard-checkbox-label">
                        <input v-model="device.filterTrackersEnabled" type="checkbox" @change="onChangeDevice">
                        <span>{{ t('DEVICE_STATUS.CARD.BLOCKING.TRACKER') }}</span>
                    </label>
                    <label class="dashboard-checkbox-label">
                        <input v-model="device.filterAdsEnabled" type="checkbox" @change="onChangeDevice">
                        <span>{{ t('DEVICE_STATUS.CARD.BLOCKING.ADS') }}</span>
                    </label>
                </div>
            </div>
        </template>
    </DashboardCard>
</template>
