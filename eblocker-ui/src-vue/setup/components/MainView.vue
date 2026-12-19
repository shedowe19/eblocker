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
import { inject } from 'vue';
import { setupContextKey } from '../context';
import DeviceStatus from './DeviceStatus.vue';
import NetworkStatus from './NetworkStatus.vue';
import LicenseStatus from './LicenseStatus.vue';

const ctx = inject(setupContextKey)!;
const t = ctx.i18n.t;

function openConsole(): void {
    window.open('/', '_blank');
}

function openDashboard(): void {
    window.open('/dashboard', '_blank');
}
</script>

<template>
    <div class="setup-main">
        <div class="setup-xs-divider"></div>
        <h2 class="setup-main-title">{{ t('APP.HEADER.SUB_TITLE') }}</h2>
        <div class="setup-status-component setup-status-component-device">
            <DeviceStatus />
        </div>
        <div class="setup-status-component setup-status-component-network">
            <NetworkStatus />
        </div>
        <div class="setup-status-component setup-status-component-license">
            <LicenseStatus />
        </div>
        <div class="setup-main-divider"></div>
        <div class="setup-footer">
            <button type="button" class="eb-button eb-button-flat" @click="openDashboard">
                {{ t('APP.FOOTER.BUTTON.DASHBOARD') }}
            </button>
            <button type="button" class="eb-button eb-button-flat" @click="openConsole">
                {{ t('APP.FOOTER.BUTTON.SETTINGS') }}
            </button>
        </div>
    </div>
</template>
