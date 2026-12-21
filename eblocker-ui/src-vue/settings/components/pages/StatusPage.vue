<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import type { SystemParameters } from '../../../shared/services/system';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const systemParameters = ref<SystemParameters | null>(null);
const lastUpdated = ref<Date | null>(null);
const parametersLoading = ref(false);
let systemParametersInterval: ReturnType<typeof setInterval> | undefined;

const lastUpdatedText = computed(() => lastUpdated.value
    ? lastUpdated.value.toLocaleTimeString(i18n.locale.value, { hour12: false })
    : '');

function confirmShutdownOrReboot(rebooting: boolean): void {
    ctx.dialogService.confirm({
        titleKey: rebooting ? 'ADMINCONSOLE.DIALOG.SHUTDOWN_REBOOT_CONFIRM.REBOOT_TITLE' : 'ADMINCONSOLE.DIALOG.SHUTDOWN_REBOOT_CONFIRM.SHUTDOWN_TITLE',
        textKey: rebooting ? 'ADMINCONSOLE.DIALOG.SHUTDOWN_REBOOT_CONFIRM.REBOOT_TEXT' : 'ADMINCONSOLE.DIALOG.SHUTDOWN_REBOOT_CONFIRM.SHUTDOWN_TEXT',
        okKey: 'ADMINCONSOLE.DIALOG.SHUTDOWN_REBOOT_CONFIRM.ACTION.OK',
        cancelKey: 'ADMINCONSOLE.DIALOG.SHUTDOWN_REBOOT_CONFIRM.ACTION.CANCEL',
        danger: true
    }).then(() => {
        ctx.system.setCurrentProcess(rebooting ? 'RESTART' : 'SHUTDOWN');
        const action = rebooting ? ctx.system.reboot.bind(ctx.system) : ctx.system.shutdown.bind(ctx.system);
        action().catch((reason) => {
            ctx.logger.error('Could not shut down or reboot eBlocker', reason);
            ctx.notifications.error('ADMINCONSOLE.STATUS.ERROR.' + (rebooting ? 'REBOOT' : 'SHUTDOWN'), reason);
        }).finally(() => {
            ctx.router.goToState('standby');
        });
    }).catch(() => undefined);
}

function refreshSystemParameters(): Promise<void> {
    if (parametersLoading.value) {
        return Promise.resolve();
    }
    parametersLoading.value = true;
    return ctx.system.loadSystemParameters().then((parameters) => {
        systemParameters.value = parameters || null;
        lastUpdated.value = new Date();
    }).catch((reason) => {
        ctx.logger.warn('Could not load system parameters', reason);
    }).finally(() => {
        parametersLoading.value = false;
    });
}

function isNumber(value: unknown): value is number {
    return typeof value === 'number' && Number.isFinite(value);
}

function placeholder(): string {
    return i18n.t('ADMINCONSOLE.SYSTEM_INFO.NOT_AVAILABLE');
}

function formatValue(value: unknown): string {
    if (value === undefined || value === null || (typeof value === 'string' && value.trim() === '')) {
        return placeholder();
    }
    return String(value);
}

function formatTemperature(value: unknown): string {
    return isNumber(value) ? value.toFixed(1) + ' °C' : placeholder();
}

function formatLoad(parameters: SystemParameters | null): string {
    if (!parameters
        || !isNumber(parameters.loadAverage1Minute)
        || !isNumber(parameters.loadAverage5Minutes)
        || !isNumber(parameters.loadAverage15Minutes)) {
        return placeholder();
    }
    return parameters.loadAverage1Minute.toFixed(2) + ' / '
        + parameters.loadAverage5Minutes.toFixed(2) + ' / '
        + parameters.loadAverage15Minutes.toFixed(2);
}

function formatBytes(bytes: number): string {
    const bytesPerGigabyte = 1024 * 1024 * 1024;
    if (bytes >= bytesPerGigabyte) {
        return (bytes / bytesPerGigabyte).toFixed(1) + ' GB';
    }
    return Math.round(bytes / (1024 * 1024)) + ' MB';
}

function formatBytePair(available: unknown, total: unknown): string {
    if (!isNumber(available) || !isNumber(total)) {
        return placeholder();
    }
    return formatBytes(available) + ' / ' + formatBytes(total);
}

function formatMemory(parameters: SystemParameters | null): string {
    return parameters ? formatBytePair(parameters.memoryAvailableBytes, parameters.memoryTotalBytes) : placeholder();
}

function formatSwap(parameters: SystemParameters | null): string {
    return parameters ? formatBytePair(parameters.swapFreeBytes, parameters.swapTotalBytes) : placeholder();
}

function formatDisk(parameters: SystemParameters | null): string {
    return parameters ? formatBytePair(parameters.rootDiskAvailableBytes, parameters.rootDiskTotalBytes) : placeholder();
}

function formatUptime(seconds: unknown): string {
    if (!isNumber(seconds)) {
        return placeholder();
    }
    const days = Math.floor(seconds / 86400);
    const hours = Math.floor((seconds % 86400) / 3600);
    const minutes = Math.floor((seconds % 3600) / 60);
    if (days > 0) {
        return days + 'd ' + hours + 'h ' + minutes + 'm';
    }
    if (hours > 0) {
        return hours + 'h ' + minutes + 'm';
    }
    return minutes + 'm';
}

onMounted(() => {
    refreshSystemParameters();
    systemParametersInterval = setInterval(() => {
        refreshSystemParameters();
    }, 5000);
});

onBeforeUnmount(() => {
    if (systemParametersInterval !== undefined) {
        clearInterval(systemParametersInterval);
        systemParametersInterval = undefined;
    }
});
</script>

<template>
    <div class="settings-child-view settings-narrow-view">
        <HelpIcon template="app/components/system/status/help-status.template.html" />
        <div class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.STATUS.LABEL') }}</h3>
            <p>{{ i18n.t('ADMINCONSOLE.STATUS.EXPLANATION') }}</p>
            <div class="settings-inline-actions">
                <button type="button" class="eb-button eb-button-danger-outline" @click="confirmShutdownOrReboot(false)">
                    {{ i18n.t('ADMINCONSOLE.STATUS.ACTION.SHUTDOWN') }}
                </button>
                <button type="button" class="eb-button eb-button-primary" @click="confirmShutdownOrReboot(true)">
                    {{ i18n.t('ADMINCONSOLE.STATUS.ACTION.REBOOT') }}
                </button>
            </div>
        </div>
        <div class="config-frame settings-system-info">
            <h3>{{ i18n.t('ADMINCONSOLE.SYSTEM_INFO.LABEL') }}</h3>
            <p>{{ i18n.t('ADMINCONSOLE.SYSTEM_INFO.EXPLANATION') }}</p>
            <div class="settings-inline-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="refreshSystemParameters">
                    {{ i18n.t('ADMINCONSOLE.SYSTEM_INFO.ACTION.REFRESH') }}
                </button>
                <span v-if="lastUpdated" class="settings-muted">
                    {{ i18n.t('ADMINCONSOLE.SYSTEM_INFO.LAST_UPDATED') }} {{ lastUpdatedText }}
                </span>
            </div>
        </div>
        <div class="config-frame settings-system-info-live">
            <h3>{{ i18n.t('ADMINCONSOLE.SYSTEM_INFO.LIVE.TITLE') }}</h3>
            <div class="settings-definition-grid">
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.SYSTEM_INFO.LIVE.CPU_TEMPERATURE') }}</span>
                    <span class="settings-value">{{ formatTemperature(systemParameters && systemParameters.cpuTemperatureCelsius) }}</span>
                </div>
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.SYSTEM_INFO.LIVE.CPU_LOAD') }}</span>
                    <span class="settings-value">{{ formatLoad(systemParameters) }}</span>
                </div>
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.SYSTEM_INFO.LIVE.MEMORY') }}</span>
                    <span class="settings-value">{{ formatMemory(systemParameters) }}</span>
                </div>
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.SYSTEM_INFO.LIVE.SWAP') }}</span>
                    <span class="settings-value">{{ formatSwap(systemParameters) }}</span>
                </div>
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.SYSTEM_INFO.LIVE.ROOT_DISK') }}</span>
                    <span class="settings-value">{{ formatDisk(systemParameters) }}</span>
                </div>
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.SYSTEM_INFO.LIVE.UPTIME') }}</span>
                    <span class="settings-value">{{ formatUptime(systemParameters && systemParameters.uptimeSeconds) }}</span>
                </div>
            </div>
        </div>
        <div class="config-frame settings-system-info-specs">
            <h3>{{ i18n.t('ADMINCONSOLE.SYSTEM_INFO.SPECS.TITLE') }}</h3>
            <div class="settings-definition-grid">
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.SYSTEM_INFO.SPECS.MODEL') }}</span>
                    <span class="settings-value">{{ formatValue(systemParameters && systemParameters.hardwareModel) }}</span>
                </div>
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.SYSTEM_INFO.SPECS.OS') }}</span>
                    <span class="settings-value">{{ formatValue(systemParameters && systemParameters.operatingSystemName) }}</span>
                </div>
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.SYSTEM_INFO.SPECS.KERNEL') }}</span>
                    <span class="settings-value">{{ formatValue(systemParameters && systemParameters.kernelVersion) }}</span>
                </div>
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.SYSTEM_INFO.SPECS.ARCHITECTURE') }}</span>
                    <span class="settings-value">{{ formatValue(systemParameters && systemParameters.architecture) }}</span>
                </div>
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.SYSTEM_INFO.SPECS.CPU_CORES') }}</span>
                    <span class="settings-value">{{ formatValue(systemParameters && systemParameters.cpuCoreCount) }}</span>
                </div>
            </div>
        </div>
    </div>
</template>
