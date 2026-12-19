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
import type { DashboardDevice, VpnHomeStatus } from '../../types';
import { detectDevice } from '../../utils/deviceDetector';
import DashboardCard from '../DashboardCard.vue';
import RichText from '../RichText.vue';

const props = defineProps<{ cardId: string }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

interface OsType {
    type: string;
    name: string;
    value: string;
}

const osTypes: OsType[] = [
    { type: 'WINDOWS', name: 'windows', value: 'Windows' },
    { type: 'MAC', name: 'mac', value: 'MacOS' },
    { type: 'IOS', name: 'ios', value: 'iOS' },
    { type: 'ANDROID', name: 'android', value: 'Android' },
    { type: 'OTHER', name: 'other', value: 'SHARED.MOBILE.DEVICE_TYPE.OTHER' }
];

const operatingSystemType = ref<OsType>(osTypes[4]);
const device = ref<DashboardDevice | undefined>(undefined);
const vpnHomeStatus = ref<VpnHomeStatus>({ isRunning: false, isFirstStart: false, host: '' });
const vpnHomeCertificates = ref<Array<number | string>>([]);
const isDownloadingConf = ref(false);
const isCreatingCertificate = ref(false);
const isRevokingCertificate = ref(false);
let scrollTimer: ReturnType<typeof setTimeout> | undefined;

function getDeviceTypeObject(types: OsType[], type: string): OsType {
    let ret = osTypes[4];
    types.forEach((item) => {
        if (item.name === type) {
            ret = item;
        }
    });
    return ret;
}

async function loadStatus(): Promise<void> {
    try {
        const response = await ctx.vpnHome.loadStatus();
        vpnHomeStatus.value = response.data || { isRunning: false, isFirstStart: false, host: '' };
    } catch (e) {
        ctx.logger.error('Could not load VPN home status', e);
    }
}

async function loadCertificates(): Promise<void> {
    if (vpnHomeStatus.value.isRunning) {
        try {
            const response = await ctx.vpnHome.loadCertificates();
            vpnHomeCertificates.value = Array.isArray(response.data) ? response.data : [];
        } catch (e) {
            vpnHomeCertificates.value = [];
        }
    } else {
        vpnHomeCertificates.value = [];
    }
}

async function loadDevice(): Promise<void> {
    try {
        const response = await ctx.deviceService.getDevice();
        if (response.data && typeof response.data === 'object') {
            const copy = { ...response.data };
            copy.hasCertificate = copy.id !== undefined && vpnHomeCertificates.value.indexOf(copy.id) > -1;
            device.value = copy;
        }
    } catch (e) {
        ctx.logger.error('Could not load device', e);
    }
}

async function downloadClientConf(): Promise<void> {
    if (!vpnHomeStatus.value.host || typeof vpnHomeStatus.value.host !== 'string' || vpnHomeStatus.value.host === '') {
        ctx.notifications.error('MOBILE.CARD.NOTIFICATION.HOST_MISSING');
        return;
    }
    const deviceId = device.value ? device.value.id : undefined;
    if (deviceId === undefined) {
        return;
    }
    isDownloadingConf.value = true;
    try {
        await ctx.vpnHome.downloadClientConfiguration(deviceId, operatingSystemType.value.type);
    } catch (response) {
        // fail
    } finally {
        isDownloadingConf.value = false;
    }
}

onMounted(() => {
    void loadStatus().then(() => loadCertificates()).then(() => loadDevice());
    operatingSystemType.value = getDeviceTypeObject(osTypes, detectDevice().os);
    scrollTimer = setTimeout(() => {
        scrollTimer = undefined;
        ctx.cards.scrollToCard('MOBILE');
    }, 300);
});

onBeforeUnmount(() => {
    if (scrollTimer !== undefined) {
        clearTimeout(scrollTimer);
    }
});
</script>

<template>
    <DashboardCard
        icon="/img/icons/ic_smartphone_black.svg"
        :card-title="t('MOBILE.CARD.TITLE')"
        :card-id="cardId"
        tooltip="MOBILE.CARD.TOOLTIP"
    >
        <template #content>
            <div class="whitelist-dns-card mobile-card">
                <div class="mobile-wizard-row">
                    <a
                        class="eb-button eb-button-flat"
                        href="#!/mobileSetup"
                        :aria-label="t('MOBILE.CARD.ACTION.START_WIZARD')"
                    >{{ t('MOBILE.CARD.ACTION.START_WIZARD') }}</a>
                </div>
                <hr>
                <RichText tag="p" :text="t('MOBILE.CARD.LABEL_STEP_1')" />
                <div class="mobile-center-row">
                    <a
                        class="eb-button eb-button-flat"
                        :href="t('MOBILE.CARD.LINK.RECOMMENDED_APPS')"
                        target="_blank"
                        rel="noopener noreferrer"
                        :aria-label="t('MOBILE.CARD.ACTION.RECOMMENDED_APPS')"
                    >{{ t('MOBILE.CARD.ACTION.RECOMMENDED_APPS') }}</a>
                </div>
                <RichText tag="p" :text="t('MOBILE.CARD.LABEL_STEP_2')" />
                <div class="mobile-config-row">
                    <label class="mobile-os-select">
                        <span>{{ t('SHARED.MOBILE.DEVICE_TYPE.LABEL_SELECT') }}</span>
                        <select v-model="operatingSystemType" class="dashboard-select">
                            <option v-for="type in osTypes" :key="type.type" :value="type">
                                {{ t(type.value) }}
                            </option>
                        </select>
                    </label>
                    <button
                        type="button"
                        class="eb-button eb-button-primary"
                        :disabled="vpnHomeStatus.isFirstStart === true || isDownloadingConf || isCreatingCertificate || isRevokingCertificate"
                        :aria-label="t('MOBILE.CARD.ACTION.DOWNLOAD')"
                        @click="downloadClientConf"
                    >{{ t('MOBILE.CARD.ACTION.DOWNLOAD') }}</button>
                </div>
                <RichText tag="p" :text="t('MOBILE.CARD.LABEL_STEP_3')" />
                <div class="mobile-center-row">
                    <a
                        class="eb-button eb-button-flat"
                        :href="t('MOBILE.CARD.LINK.HOW_TO_START')"
                        target="_blank"
                        rel="noopener noreferrer"
                        :aria-label="t('MOBILE.CARD.ACTION.HOW_TO_START')"
                    >{{ t('MOBILE.CARD.ACTION.HOW_TO_START') }}</a>
                </div>
            </div>
        </template>
    </DashboardCard>
</template>
