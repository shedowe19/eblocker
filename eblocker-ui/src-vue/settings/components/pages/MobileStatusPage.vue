<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, reactive, ref } from 'vue';
import { settingsContextKey } from '../../context';
import type { VpnHomeStatus } from '../../types';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const status = reactive<VpnHomeStatus>({ isRunning: false, isFirstStart: false, host: null });
const isTogglingStatus = ref(false);
const isTestingConnection = ref(false);
const connectionOk = ref(false);
const connectionError = ref(false);

const externalAddressConfig = computed(() => status.externalAddressType
    ? i18n.t('ADMINCONSOLE.VPN_HOME_STATUS.EXTERNAL_TYPES.' + status.externalAddressType) : '');
const ipOrHostConfig = computed(() => shortenHost(status.host || ''));
const ebMobilePortConfig = '1194';
const mappedPortConfig = computed(() => status.mappedPort !== undefined ? String(status.mappedPort) : '');
const portForwardingConfig = computed(() => {
    const prefix = 'ADMINCONSOLE.VPN_HOME_STATUS.';
    return status.portForwardingMode === 'AUTO'
        ? i18n.t(prefix + 'VALUE_FORWARDING_AUTO')
        : i18n.t(prefix + 'VALUE_FORWARDING_MAN');
});

function shortenHost(longHost: string): string {
    const split = longHost.split('.');
    const first = split[0];
    if (split.length > 1 && first.length > 9) {
        let shortHost = first.slice(0, 4) + '...' + first.slice(first.length - 4);
        for (let i = 1; i < split.length; i++) {
            shortHost += '.' + split[i];
        }
        return shortHost;
    }
    return longHost;
}

function applyStatus(data: VpnHomeStatus | undefined): void {
    Object.assign(status, { isRunning: false, isFirstStart: false, host: null, ...(data || {}) });
}

function loadMobileStatus(): Promise<void> {
    return ctx.vpnHome.loadStatus().then((response) => {
        applyStatus(response.data);
    }).catch(() => undefined);
}

function tryResetServer(): Promise<void> {
    return ctx.vpnHome.resetServer().then(() => {
        status.isRunning = false;
        ctx.notifications.info('ADMINCONSOLE.VPN_HOME.NOTIFICATION.CONFIRMATION_RESET');
    }).catch(() => undefined).finally(() => {
        loadMobileStatus();
    });
}

function resetServer(): void {
    ctx.dialogService.confirm({
        titleKey: 'ADMINCONSOLE.DIALOG.RESET_OPEN_VPN_CONFIRM.TITLE',
        textKey: 'ADMINCONSOLE.DIALOG.RESET_OPEN_VPN_CONFIRM.TEXT',
        okKey: 'ADMINCONSOLE.DIALOG.RESET_OPEN_VPN_CONFIRM.ACTION.OK',
        cancelKey: 'ADMINCONSOLE.DIALOG.RESET_OPEN_VPN_CONFIRM.ACTION.CANCEL',
        danger: true
    }).then(() => tryResetServer()).catch(() => undefined);
}

function openMobileWizard(): void {
    ctx.router.goToState('vpnhomeassistent');
}

function repeatWizard(): void {
    openMobileWizard();
}

function toggleServerStatus(): void {
    if (status.isRunning && status.isFirstStart) {
        openMobileWizard();
        return;
    }
    const expectedState = status.isRunning === true;
    isTogglingStatus.value = true;
    ctx.vpnHome.startStopServer(status).then((response) => {
        const newStatus = response.data || {};
        if ((newStatus.isRunning === true) !== expectedState) {
            ctx.logger.error('New status does not match expected old status');
            ctx.notifications.error('ADMINCONSOLE.VPN_HOME.NOTIFICATION.INIT_FAILED');
        }
        applyStatus(newStatus);
    }).catch(() => {
        status.isRunning = false;
    }).finally(() => {
        isTogglingStatus.value = false;
    });
}

function cancelTestConnection(): void {
    connectionOk.value = false;
    connectionError.value = false;
    isTestingConnection.value = false;
    ctx.vpnHome.cancelConnectionTest();
}

function testConnection(): void {
    connectionOk.value = false;
    connectionError.value = false;
    isTestingConnection.value = true;
    ctx.vpnHome.doConnectionTest().then(() => {
        ctx.notifications.info('ADMINCONSOLE.VPN_HOME_STATUS.CONNECTION_TEST.NOTIFICATION.TEST_SUCCESS');
        connectionOk.value = true;
        connectionError.value = false;
    }).catch((response) => {
        const errorDetails = ctx.vpnHome.getConnectionTestResult(response);
        ctx.notifications.error('ADMINCONSOLE.VPN_HOME_STATUS.CONNECTION_TEST.NOTIFICATION.TEST_ERROR', errorDetails);
        connectionOk.value = false;
        connectionError.value = true;
    }).finally(() => {
        isTestingConnection.value = false;
    });
}

onMounted(loadMobileStatus);
onBeforeUnmount(() => {
    ctx.vpnHome.stopAllTests();
});
</script>

<template>
    <div class="settings-child-view settings-mobile-status">
        <HelpIcon template="app/components/vpnHome/status/help-vpn-home.template.html" />
        <div class="settings-inline-actions">
            <label class="settings-switch-row">
                <input v-model="status.isRunning" type="checkbox" :disabled="isTogglingStatus" @change="toggleServerStatus">
                <span>{{ i18n.t(status.isRunning ? 'ADMINCONSOLE.VPN_HOME_STATUS.SWITCH_VPN.ON' : 'ADMINCONSOLE.VPN_HOME_STATUS.SWITCH_VPN.OFF') }}</span>
            </label>
            <span v-if="isTogglingStatus" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
        </div>
        <div class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.VPN_HOME_STATUS.LABEL_SETTINGS') }}</h3>
            <div class="settings-definition-grid">
                <div class="settings-label-value"><span class="settings-label">{{ i18n.t('ADMINCONSOLE.VPN_HOME_STATUS.LABEL_EXTERNAL_TYPE') }}</span><span class="settings-value">{{ externalAddressConfig }}</span></div>
                <div class="settings-label-value"><span class="settings-label">{{ i18n.t('ADMINCONSOLE.VPN_HOME_STATUS.LABEL_EXTERNAL_HOST_IP') }}</span><span class="settings-value" :title="status.host || ''">{{ ipOrHostConfig }}</span></div>
                <div class="settings-label-value"><span class="settings-label">{{ i18n.t('ADMINCONSOLE.VPN_HOME_STATUS.LABEL_MOBILE_PORT') }}</span><span class="settings-value">{{ ebMobilePortConfig }}</span></div>
                <div class="settings-label-value"><span class="settings-label">{{ i18n.t('ADMINCONSOLE.VPN_HOME_STATUS.LABEL_ROUTER_PORT') }}</span><span class="settings-value">{{ mappedPortConfig }}</span></div>
                <div class="settings-label-value"><span class="settings-label">{{ i18n.t('ADMINCONSOLE.VPN_HOME_STATUS.LABEL_PORT_FORWARDING') }}</span><span class="settings-value">{{ portForwardingConfig }}</span></div>
            </div>
        </div>
        <div class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.VPN_HOME_STATUS.LABEL_CONNECTION_TEST') }}</h3>
            <div class="settings-inline-actions">
                <button v-if="!isTestingConnection" type="button" class="eb-button eb-button-secondary"
                        :disabled="isTestingConnection || status.isRunning"
                        :title="status.isRunning ? i18n.t('ADMINCONSOLE.VPN_HOME_STATUS.TOOLTIP.CONNECTION_TEST_DISABLED') : ''"
                        @click="testConnection">
                    {{ i18n.t('ADMINCONSOLE.VPN_HOME_STATUS.ACTION.TEST_CONNECTION') }}
                </button>
                <button v-else type="button" class="eb-button eb-button-secondary" @click="cancelTestConnection">
                    {{ i18n.t('ADMINCONSOLE.VPN_HOME_STATUS.ACTION.CANCEL_TEST_CONNECTION') }}
                </button>
                <span v-if="isTestingConnection" class="settings-info-text">
                    <span class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                    {{ i18n.t('ADMINCONSOLE.VPN_HOME_STATUS.CONNECTION_TEST.LABEL_WAITING') }}
                </span>
                <span v-if="!isTestingConnection && connectionOk" class="settings-success-text">
                    {{ i18n.t('ADMINCONSOLE.VPN_HOME_STATUS.CONNECTION_TEST.LABEL_SUCCESS') }}
                </span>
                <span v-if="!isTestingConnection && connectionError" class="settings-field-error">
                    {{ i18n.t('ADMINCONSOLE.VPN_HOME_STATUS.CONNECTION_TEST.LABEL_ERROR') }}
                </span>
            </div>
        </div>
        <div class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.VPN_HOME_STATUS.LABEL_WIZARD_REPEAT') }}</h3>
            <div class="settings-inline-actions">
                <button type="button" class="eb-button eb-button-secondary" :disabled="status.isRunning"
                        :title="status.isRunning ? i18n.t('ADMINCONSOLE.VPN_HOME_STATUS.TOOLTIP.WIZARD_REPEAT_DISABLED') : ''"
                        @click="repeatWizard">
                    {{ i18n.t('ADMINCONSOLE.VPN_HOME_STATUS.ACTION.REPEAT_WIZARD') }}
                </button>
                <button type="button" class="eb-button eb-button-danger-outline" :disabled="status.isFirstStart"
                        :title="status.isFirstStart ? i18n.t('ADMINCONSOLE.VPN_HOME_STATUS.TOOLTIP.RESET_DISABLED') : ''"
                        @click="resetServer">
                    {{ i18n.t('ADMINCONSOLE.VPN_HOME_STATUS.ACTION.RESET') }}
                </button>
            </div>
        </div>
    </div>
</template>
