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
import { sortByVersion } from '../../utils/ipUtils';
import DashboardCard from '../DashboardCard.vue';

const props = defineProps<{ cardId: string }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const gateway = ref('');
const eblocker = ref('');
const localDevice = ref('');
const device = ref('');
const otherIps = ref<string[]>([]);
const showOtherAddresses = ref(false);
let scrollTimer: ReturnType<typeof setTimeout> | undefined;
let unsubDeviceSelected: (() => void) | undefined;

function setDeviceIps(): void {
    const selected = ctx.deviceSelector.getSelectedDevice();
    const sorted = sortByVersion(selected?.ipAddresses || []);
    device.value = sorted.shift() || '';
    otherIps.value = sorted;
}

function toggleOtherAddresses(): void {
    showOtherAddresses.value = !showOtherAddresses.value;
}

function openConsole(): void {
    ctx.redirect.toConsole(false);
}

onMounted(() => {
    void ctx.network.getNetworkStatus().then((response) => {
        if (response.data && typeof response.data === 'object') {
            gateway.value = response.data.gateway || '';
            eblocker.value = response.data.ipAddress || '';
            localDevice.value = response.data.userIpAddress || '';
            setDeviceIps();
        }
    }).catch(() => undefined);
    unsubDeviceSelected = ctx.events.on(EVENTS.DEVICE_SELECTED, setDeviceIps);
    scrollTimer = setTimeout(() => {
        scrollTimer = undefined;
        ctx.cards.scrollToCard('CONSOLE');
    }, 300);
});

onBeforeUnmount(() => {
    if (scrollTimer !== undefined) {
        clearTimeout(scrollTimer);
    }
    if (unsubDeviceSelected) {
        unsubDeviceSelected();
    }
});
</script>

<template>
    <DashboardCard
        icon="/img/icons/ic_settings.svg"
        :card-title="t('CONSOLE.CARD.TITLE')"
        tooltip="CONSOLE.CARD.TOOLTIP"
        :card-id="cardId"
    >
        <template #content>
            <div class="console-card">
                <div class="console-row">
                    <span class="console-label">{{ t('CONSOLE.CARD.NETWORK.EBLOCKER_IP') }}</span>
                    <span class="console-value">{{ eblocker }}</span>
                </div>
                <div class="console-row">
                    <span class="console-label">{{ t('CONSOLE.CARD.NETWORK.GATEWAY_IP') }}</span>
                    <span class="console-value">{{ gateway }}</span>
                </div>
                <div class="console-row">
                    <span class="console-label">{{ t('CONSOLE.CARD.NETWORK.DEVICE_IP') }}</span>
                    <span class="console-value md-ellipsis" :title="device">{{ device || localDevice }}</span>
                </div>
                <div v-if="otherIps.length > 0" class="console-row">
                    <span class="console-label"></span>
                    <span class="console-value">
                        <button type="button" class="eb-button eb-button-flat" @click="toggleOtherAddresses">
                            + {{ t('CONSOLE.CARD.NETWORK.MORE_ADDRESSES', { count: otherIps.length }) }}
                        </button>
                    </span>
                </div>
                <div v-if="showOtherAddresses" class="console-other-ips">
                    <span v-for="ip in otherIps" :key="ip">{{ ip }}</span>
                </div>
            </div>
        </template>
        <template #actions>
            <button type="button" class="eb-button eb-button-flat" @click="openConsole">
                {{ t('CONSOLE.CARD.BUTTON.OK') }}
            </button>
        </template>
    </DashboardCard>
</template>
