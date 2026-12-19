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
import type { DashboardDevice } from '../../types';
import DashboardCard from '../DashboardCard.vue';

const props = defineProps<{ cardId: string }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const device = ref<DashboardDevice>({ filterMode: '' });
const sslGloballyEnabled = ref(false);
const dnsEnabled = ref(false);
let updateInterval: ReturnType<typeof setInterval> | undefined;
let scrollTimer: ReturnType<typeof setTimeout> | undefined;

function showWarning(): boolean {
    return ((!sslGloballyEnabled.value || !device.value.sslEnabled) && device.value.filterMode === 'ADVANCED') ||
        (!dnsEnabled.value && device.value.filterMode === 'PLUG_AND_PLAY') ||
        !device.value.malwareFilterEnabled ||
        device.value.filterMode === 'NONE';
}

const status = computed(() => showWarning() ? 'WARN' : '');

async function updateData(reload?: boolean): Promise<void> {
    try {
        const response = await ctx.deviceService.getDevice(reload);
        if (response.data && typeof response.data === 'object') {
            device.value = response.data;
        }
    } catch (e) {
        // ignore
    }
    try {
        const sslResponse = await ctx.ssl.getSslStatus();
        sslGloballyEnabled.value = sslResponse.data?.globalSslStatus === true;
    } catch (e) {
        // ignore
    }
    try {
        const dnsResponse = await ctx.dns.getStatus();
        dnsEnabled.value = dnsResponse.data === true;
    } catch (e) {
        // ignore
    }
}

function onChange(dev: DashboardDevice): void {
    void ctx.deviceService.update(dev).catch((reason) => {
        ctx.logger.error('Could not update filter device settings', reason);
    });
}

function goToHttps(): void {
    ctx.redirect.toConsole(false, '/#!/ssl/status');
}

function goToDns(): void {
    ctx.redirect.toConsole(false, '/#!/dns/status');
}

function activateSsl(): void {
    ctx.ssl.setDeviceStatus(true).then(() => updateData(true), () => undefined);
}

onMounted(() => {
    void updateData();
    updateInterval = setInterval(() => {
        void updateData();
    }, 2000);
    ctx.dataService.registerComponentAsServiceListener('FILTER', 'DnsService');
    ctx.dataService.registerComponentAsServiceListener('FILTER', 'SslService');
    ctx.dataService.registerComponentAsServiceListener('FILTER', 'DeviceService');
    scrollTimer = setTimeout(() => {
        scrollTimer = undefined;
        ctx.cards.scrollToCard('FILTER');
    }, 300);
});

onBeforeUnmount(() => {
    if (updateInterval !== undefined) {
        clearInterval(updateInterval);
    }
    if (scrollTimer !== undefined) {
        clearTimeout(scrollTimer);
    }
    ctx.dataService.unregisterComponentAsServiceListener('FILTER', 'DnsService');
    ctx.dataService.unregisterComponentAsServiceListener('FILTER', 'SslService');
    ctx.dataService.unregisterComponentAsServiceListener('FILTER', 'DeviceService');
});
</script>

<template>
    <DashboardCard
        icon="/img/icons/eblocker-blocked-24px-2.svg"
        :card-title="t('FILTER.CARD.TITLE')"
        tooltip="FILTER.CARD.TOOLTIP"
        :card-id="cardId"
        :status="status"
    >
        <template #content>
            <div class="filter-card">
                <div class="filter-group">
                    <label class="filter-group-label">{{ t('FILTER.CARD.RADIO.LABEL') }}</label>
                    <div class="filter-radio-list">
                        <label class="dashboard-radio-label">
                            <input type="radio" value="NONE" v-model="device.filterMode" @change="onChange(device)">
                            <span>{{ t('FILTER.CARD.RADIO.NONE') }}</span>
                        </label>
                        <label class="dashboard-radio-label">
                            <input type="radio" value="AUTOMATIC" v-model="device.filterMode" @change="onChange(device)">
                            <span>{{ t('FILTER.CARD.RADIO.AUTOMATIC') }} <i>{{ t('FILTER.CARD.RADIO.RECOMMENDED') }}</i></span>
                        </label>
                        <label class="dashboard-radio-label">
                            <input type="radio" value="PLUG_AND_PLAY" v-model="device.filterMode" @change="onChange(device)">
                            <span>{{ t('FILTER.CARD.RADIO.PLUG_AND_PLAY') }}</span>
                        </label>
                        <label class="dashboard-radio-label">
                            <input type="radio" value="ADVANCED" v-model="device.filterMode" @change="onChange(device)">
                            <span>{{ t('FILTER.CARD.RADIO.PATTERN') }}</span>
                        </label>
                    </div>
                </div>

                <div v-if="device.malwareFilterEnabled !== undefined" class="filter-group filter-malware">
                    <hr>
                    <label class="filter-group-label">{{ t('FILTER.CARD.MALWARE.LABEL') }}</label>
                    <div class="filter-radio-list">
                        <label class="dashboard-radio-label">
                            <input type="radio" :value="false" v-model="device.malwareFilterEnabled" @change="onChange(device)">
                            <span>{{ t('FILTER.CARD.MALWARE.OFF') }}</span>
                        </label>
                        <label class="dashboard-radio-label">
                            <input type="radio" :value="true" v-model="device.malwareFilterEnabled" @change="onChange(device)">
                            <span>{{ t('FILTER.CARD.MALWARE.ON') }}</span>
                        </label>
                    </div>
                </div>

                <div v-if="showWarning()" class="filter-warnings">
                    <hr>
                    <div v-if="!sslGloballyEnabled && device.filterMode === 'ADVANCED'" class="card-warning-row">
                        <img src="/img/icons/ic_warning.svg" alt="" aria-hidden="true">
                        <div>
                            <span>{{ t('FILTER.CARD.WARN_SSL_GLOABL') }}</span>
                            <span>{{ t('FILTER.CARD.WARN_SSL') }}</span>
                            <button type="button" class="eb-button eb-button-flat" @click="goToHttps">
                                {{ t('FILTER.CARD.ACTION.GO_TO_HTTPS') }}
                            </button>
                        </div>
                    </div>
                    <div v-if="!device.sslEnabled && device.filterMode === 'ADVANCED'" class="card-warning-row">
                        <img src="/img/icons/ic_warning.svg" alt="" aria-hidden="true">
                        <div>
                            <span>{{ t('FILTER.CARD.WARN_SSL_DEVICE') }}</span>
                            <span>{{ t('FILTER.CARD.WARN_SSL') }}</span>
                            <button type="button" class="eb-button eb-button-flat" @click="activateSsl">
                                {{ t('FILTER.CARD.ACTION.ACTIVATE_SSL') }}
                            </button>
                        </div>
                    </div>
                    <div v-if="!dnsEnabled && device.filterMode === 'PLUG_AND_PLAY'" class="card-warning-row">
                        <img src="/img/icons/ic_warning.svg" alt="" aria-hidden="true">
                        <div>
                            <span>{{ t('FILTER.CARD.WARN_DNS_1') }}</span>
                            <span>{{ t('FILTER.CARD.WARN_DNS_2') }}</span>
                            <button type="button" class="eb-button eb-button-flat" @click="goToDns">
                                {{ t('FILTER.CARD.ACTION.GO_TO_DNS') }}
                            </button>
                        </div>
                    </div>
                    <div v-if="!device.malwareFilterEnabled" class="card-warning-row">
                        <img src="/img/icons/ic_warning.svg" alt="" aria-hidden="true">
                        <span>{{ t('FILTER.CARD.WARN_MALWARE') }}</span>
                    </div>
                    <div v-if="device.filterMode === 'NONE'" class="card-warning-row">
                        <img src="/img/icons/ic_warning.svg" alt="" aria-hidden="true">
                        <span>{{ t('FILTER.CARD.WARN_NO_FILTER') }}</span>
                    </div>
                </div>
            </div>
        </template>
    </DashboardCard>
</template>
