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
import { browserNavigation } from '../../utils/navigation';
import { inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { dashboardContextKey } from '../../context';
import type { TorConfig, VpnStatus } from '../../types';
import { truncateDomain } from '../../utils/format';
import WizardPage from '../WizardPage.vue';

const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;
const route = ctx.route;
const params = route.value.name === 'blocked' ? route.value.params : {};

const target = ref(params.target || '');
const token = ref(params.token || '');
const error = ref(params.error || '');
const errorDetails = ref('-');
const reasons = ref<string[]>([]);
const torEnabled = ref(false);
const vpnEnabled = ref(false);
const torConfig = ref<TorConfig>({});
const vpnStatus = ref<VpnStatus>({});
const waiting = ref(false);
let redirectTimer: ReturnType<typeof setTimeout> | undefined;

function tryAgain(): void {
    browserNavigation.replace(target.value);
}

function timedOut(): void {
    browserNavigation.replace(target.value);
}

function disableTorAndTryAgain(): void {
    ctx.logger.debug('disabling tor and retrying...');
    waiting.value = true;
    torConfig.value = { ...torConfig.value, sessionUseTor: false };
    void ctx.tor.setDeviceConfig(torConfig.value).then(() => {
        redirectTimer = setTimeout(timedOut, 1000);
    }).catch(() => { waiting.value = false; });
}

function disableVpnAndTryAgain(): void {
    ctx.logger.debug('disabling vpn and retrying...');
    waiting.value = true;
    void ctx.vpn.setVpnThisDeviceStatus(vpnStatus.value.profileId as string | number).then(() => {
        redirectTimer = setTimeout(timedOut, 2000);
    }).catch(() => { waiting.value = false; });
}

function activate(): void {
    try {
        errorDetails.value = atob(params.errorDetails || '');
    } catch (e) {
        ctx.logger.error('Unable to decode error details: ', e);
    }
    if (!errorDetails.value || errorDetails.value === '') {
        errorDetails.value = '-';
    }
    reasons.value = t('SQUID_BLOCKER.SQUID_ERROR.REASON.' + error.value).split('\n');
    void ctx.tor.getDeviceConfig().then((response) => {
        torConfig.value = response.data || {};
        torEnabled.value = torConfig.value.sessionUseTor === true;
    }).catch(() => undefined);
    void ctx.vpn.getVpnStatusByDevice('me').then((response) => {
        const data: unknown = response.data;
        vpnStatus.value = data && typeof data === 'object' ? data as VpnStatus : {};
        vpnEnabled.value = data !== '' && data !== null && data !== undefined;
    }).catch(() => undefined);
}

onMounted(() => {
    activate();
});

onBeforeUnmount(() => {
    if (redirectTimer !== undefined) {
        clearTimeout(redirectTimer);
    }
});

void token;
</script>

<template>
    <WizardPage :title="t('SQUID_BLOCKER.SQUID_ERROR.TITLE')">
        <div class="wizard-target-block">
            <span>{{ t('SQUID_BLOCKER.SQUID_ERROR.TARGET') }}</span>
            <span class="wizard-target-bold">{{ truncateDomain(target) }}</span>
        </div>
        <div class="wizard-target-block">
            <span>{{ t('SQUID_BLOCKER.SQUID_ERROR.MESSAGE') }}</span>
            <span class="wizard-bold">{{ t('SQUID_BLOCKER.SQUID_ERROR.MESSAGES.' + error) }}</span>
        </div>
        <div class="wizard-target-block">
            <span>{{ t('SQUID_BLOCKER.SQUID_ERROR.DETAILS') }}</span>
            <span class="wizard-bold">{{ errorDetails }}</span>
        </div>
        <div class="wizard-message-block">
            <span>{{ t('SQUID_BLOCKER.SQUID_ERROR.POSSIBLE_REASONS') }}</span>
            <ul>
                <li v-for="(reason, index) in reasons" :key="index">{{ reason }}</li>
                <li v-if="torEnabled">{{ t('SQUID_BLOCKER.SQUID_ERROR.TOR') }}</li>
                <li v-if="vpnEnabled">{{ t('SQUID_BLOCKER.SQUID_ERROR.VPN') }}</li>
            </ul>
        </div>
        <div class="wizard-actions-row wizard-actions-end">
            <button
                v-if="torEnabled"
                type="button"
                class="eb-button eb-button-secondary"
                :disabled="waiting"
                @click="disableTorAndTryAgain"
            >{{ t('SQUID_BLOCKER.SQUID_ERROR.ACTION.DISABLE_TOR_TRY_AGAIN') }}</button>
            <button
                v-if="vpnEnabled"
                type="button"
                class="eb-button eb-button-secondary"
                :disabled="waiting"
                @click="disableVpnAndTryAgain"
            >{{ t('SQUID_BLOCKER.SQUID_ERROR.ACTION.DISABLE_VPN_TRY_AGAIN') }}</button>
            <button
                type="button"
                class="eb-button eb-button-primary"
                :disabled="waiting"
                @click="tryAgain"
            >{{ t('SQUID_BLOCKER.SQUID_ERROR.ACTION.TRY_AGAIN') }}</button>
        </div>
    </WizardPage>
</template>
