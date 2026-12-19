<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const deviceScanningInterval = ref(10);
const scanningAvailable = ref(true);
const autoEnableNewDevices = ref(false);
const scanInProgress = ref(false);
const scanningProgress = ref(0);
let progressInterval: ReturnType<typeof setInterval> | undefined;

const scanIntervalOptions = [
    { value: 10, labelKey: 'ADMINCONSOLE.DEVICES_DISCOVERY.DEVICE_SCANNING.INTERVAL_FAST' },
    { value: 300, labelKey: 'ADMINCONSOLE.DEVICES_DISCOVERY.DEVICE_SCANNING.INTERVAL_MIDDLE' },
    { value: 3600, labelKey: 'ADMINCONSOLE.DEVICES_DISCOVERY.DEVICE_SCANNING.INTERVAL_SLOW' },
    { value: 0, labelKey: 'ADMINCONSOLE.DEVICES_DISCOVERY.DEVICE_SCANNING.INTERVAL_0' }
];

function setScanningInterval(): void {
    ctx.device.setScanningInterval(Number(deviceScanningInterval.value)).catch(() => undefined);
}

function setAutoEnableNewDevices(): void {
    ctx.device.setAutoEnableNewDevices(autoEnableNewDevices.value).catch(() => undefined);
}

function scanDevices(): void {
    if (scanInProgress.value) {
        return;
    }
    scanInProgress.value = true;
    scanningProgress.value = 0;
    if (progressInterval !== undefined) {
        clearInterval(progressInterval);
    }
    let ticks = 0;
    progressInterval = setInterval(() => {
        scanningProgress.value += 10;
        ticks++;
        if (ticks >= 10 || scanningProgress.value >= 100) {
            scanningProgress.value = 100;
            scanInProgress.value = false;
            if (progressInterval !== undefined) {
                clearInterval(progressInterval);
                progressInterval = undefined;
            }
        }
    }, 200);
    ctx.device.scan().catch(() => undefined);
}

onMounted(() => {
    ctx.device.getScanningInterval().then((response) => {
        if (typeof response.data === 'number') {
            deviceScanningInterval.value = response.data;
        }
    }).catch(() => undefined);
    ctx.device.isScanningAvailable().then((response) => {
        scanningAvailable.value = response.data === true;
    }).catch(() => undefined);
    ctx.device.isAutoEnableNewDevices().then((response) => {
        autoEnableNewDevices.value = response.data === true;
    }).catch(() => undefined);
});

onBeforeUnmount(() => {
    if (progressInterval !== undefined) {
        clearInterval(progressInterval);
    }
});
</script>

<template>
    <div class="settings-child-view settings-devices-discovery">
        <HelpIcon template="app/components/devices/discovery/help-device-search.template.html" />
        <div class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.DEVICES_DISCOVERY.SCAN_HEADER_AUTO') }}</h3>
            <label class="settings-field">
                <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVICES_DISCOVERY.DEVICE_SCANNING.LABEL') }}</span>
                <select v-model.number="deviceScanningInterval" class="settings-select" aria-label="Select scan interval" @change="setScanningInterval">
                    <option v-for="option in scanIntervalOptions" :key="option.value" :value="option.value">
                        {{ i18n.t(option.labelKey) }}
                    </option>
                </select>
            </label>
        </div>
        <div class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.DEVICES_DISCOVERY.SCAN_HEADER_MAN') }}</h3>
            <div class="settings-inline-actions">
                <button type="button" class="eb-button eb-button-primary" :disabled="scanInProgress || !scanningAvailable" @click="scanDevices">
                    {{ i18n.t('ADMINCONSOLE.DEVICES_DISCOVERY.ACTION.SEARCH.BUTTON') }}
                </button>
                <span v-if="!scanningAvailable" class="settings-muted">
                    {{ i18n.t('ADMINCONSOLE.DEVICES_DISCOVERY.ACTION.SEARCH.UNAVAILABLE') }}
                </span>
                <progress v-if="scanInProgress" :value="scanningProgress" max="100" class="settings-progress"></progress>
            </div>
        </div>
        <div class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.DEVICES_DISCOVERY.AUTO_ENABLE_NEW_DEVICES.HEADER') }}</h3>
            <label class="settings-switch-row">
                <input v-model="autoEnableNewDevices" type="checkbox" @change="setAutoEnableNewDevices">
                <span>{{ i18n.t(autoEnableNewDevices
                    ? 'ADMINCONSOLE.DEVICES_DISCOVERY.AUTO_ENABLE_NEW_DEVICES.ENABLED'
                    : 'ADMINCONSOLE.DEVICES_DISCOVERY.AUTO_ENABLE_NEW_DEVICES.DISABLED') }}</span>
            </label>
        </div>
    </div>
</template>
