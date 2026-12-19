<!--
  Copyright 2026 eBlocker Open Source GmbH

  Licensed under the EUPL, Version 1.2 or - as soon they will be
  approved by the European Commission - subsequent versions of the EUPL
  (the "License"); You may not use this work except in compliance with
  the License. You may obtain a copy of the License at:

    https://joinup.ec.europa.eu/page/eupl-text-11-12

  Unless required by applicable law or agreed to in writing, software
  distributed under the License is distributed on an "AS IS" basis,
  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
  implied. See the License for the specific language governing
  permissions and limitations under the License.
-->
<script setup lang="ts">
import { computed, inject, onMounted, ref } from 'vue';
import { setupContextKey } from '../context';
import type { Device } from '../../shared/types';

const ctx = inject(setupContextKey)!;
const t = ctx.i18n.t;

const eblocker = ref<Device | undefined>(undefined);

const enabled = computed(() => Boolean(eblocker.value && eblocker.value.enabled));
const online = computed(() => Boolean(eblocker.value && eblocker.value.isOnline));
const serverNotRunning = computed(() => ctx.system.serverIsRunning.value === false);
const currentStatus = computed(() => ctx.system.getCurrentStatus());

const showCheck = computed(() => enabled.value && !serverNotRunning.value);
const showError = computed(() => !enabled.value || (serverNotRunning.value && currentStatus.value === 'DOWN'));
const showWarn = computed(() => serverNotRunning.value && currentStatus.value !== 'DOWN');

const offlineText = computed(() => {
    const key = 'DEVICE_STATUS.OFFLINE.' + currentStatus.value;
    return ctx.i18n.has(key) ? t(key) : t('DEVICE_STATUS.OFFLINE.DOWN');
});

onMounted(async () => {
    const devices = await ctx.services.loadDevices();
    devices.forEach((device) => {
        if (device && device.isEblocker) {
            eblocker.value = device;
        }
    });
    if (eblocker.value === undefined) {
        console.error('eBlocker not found in device list: ', devices);
    }
});
</script>

<template>
    <div class="setup-status-rows">
        <div class="setup-status-row">
            <span class="setup-status-label">{{ t('DEVICE_STATUS.ONLINE') }}</span>
            <div class="setup-status-value">
                <img
                    v-if="showError"
                    src="/img/icons/ic_error.svg"
                    class="content-error setup-status-icon"
                    alt=""
                    aria-hidden="true"
                >
                <img
                    v-else-if="showWarn"
                    src="/img/icons/ic_warning.svg"
                    class="content-warn setup-status-icon"
                    alt=""
                    aria-hidden="true"
                >
                <img
                    v-else-if="showCheck"
                    src="/img/icons/ic_check_circle.svg"
                    class="content-ok setup-status-icon"
                    alt=""
                    aria-hidden="true"
                >
                <span v-if="serverNotRunning" class="setup-offline-text">{{ offlineText }}</span>
            </div>
        </div>

        <div class="setup-status-row">
            <span class="setup-status-label">{{ t('DEVICE_STATUS.PROTECTING') }}</span>
            <div class="setup-status-value">
                <img
                    v-if="enabled"
                    src="/img/icons/ic_check_circle.svg"
                    class="content-ok setup-status-icon"
                    alt=""
                    aria-hidden="true"
                >
                <img
                    v-else
                    src="/img/icons/ic_error.svg"
                    class="content-error setup-status-icon"
                    alt=""
                    aria-hidden="true"
                >
            </div>
        </div>

        <div class="setup-status-row">
            <span class="setup-status-label">{{ t('DEVICE_STATUS.INTERNET') }}</span>
            <div class="setup-status-value">
                <img
                    v-if="online"
                    src="/img/icons/ic_check_circle.svg"
                    class="content-ok setup-status-icon"
                    alt=""
                    aria-hidden="true"
                >
                <img
                    v-else
                    src="/img/icons/ic_error.svg"
                    class="content-error setup-status-icon"
                    alt=""
                    aria-hidden="true"
                >
            </div>
        </div>
    </div>
</template>
