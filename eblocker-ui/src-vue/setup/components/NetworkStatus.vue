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
import { inject, onMounted, ref } from 'vue';
import { setupContextKey } from '../context';
import type { NetworkInfo } from '../../shared/types';

const ctx = inject(setupContextKey)!;
const t = ctx.i18n.t;

const network = ref<NetworkInfo>({
    automatic: false,
    ipAddress: '',
    gateway: '',
    userIpAddress: ''
});

onMounted(async () => {
    const loaded = await ctx.services.loadNetworkInfo();
    if (loaded) {
        network.value = {
            automatic: Boolean(loaded.automatic),
            ipAddress: loaded.ipAddress || '',
            gateway: loaded.gateway || '',
            userIpAddress: loaded.userIpAddress || ''
        };
    }
});
</script>

<template>
    <div class="setup-status-rows">
        <div class="setup-status-row">
            <span class="setup-status-label">{{ t('NETWORK_STATUS.MODE.LABEL') }}</span>
            <span class="setup-status-value">
                {{ network.automatic ? t('NETWORK_STATUS.MODE.AUTO') : t('NETWORK_STATUS.MODE.MAN') }}
            </span>
        </div>
        <div class="setup-status-row">
            <span class="setup-status-label">{{ t('NETWORK_STATUS.EBLOCKER_IP') }}</span>
            <span class="setup-status-value">{{ network.ipAddress }}</span>
        </div>
        <div class="setup-status-row">
            <span class="setup-status-label">{{ t('NETWORK_STATUS.GATEWAY_IP') }}</span>
            <span class="setup-status-value">{{ network.gateway }}</span>
        </div>
        <div class="setup-status-row">
            <span class="setup-status-label">{{ t('NETWORK_STATUS.USER_IP') }}</span>
            <span class="setup-status-value">{{ network.userIpAddress }}</span>
        </div>
    </div>
</template>
