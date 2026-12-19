<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const systemStatus = ref<Record<string, any>>({});
const exeState = ref('');
const hasError = ref(false);
let counter = 0;
let inter: ReturnType<typeof setInterval> | undefined;
const TIMEOUT_STABLE_STATE = 2;

const isCheckingStatus = computed(() => ctx.system.isScanningForStatus());
const orderedSubsystems = computed(() => {
    const details = systemStatus.value.subSystemDetails;
    return Array.isArray(details) ? details.slice().sort((a, b) => (a.order || 0) - (b.order || 0)) : [];
});
const title = computed(() => exeState.value === 'ERROR' && !isCheckingStatus.value
    ? i18n.t('ADMINCONSOLE.BOOTING.CARD.TITLE_ERROR')
    : i18n.t('ADMINCONSOLE.BOOTING.CARD.TITLE_RESTARTING'));

function poll(): void {
    ctx.system.getStatusPromise().then((response: any) => {
        systemStatus.value = response || {};
        exeState.value = response && response.executionState ? String(response.executionState) : '';
        if (exeState.value !== 'BOOTING' && exeState.value !== 'RESTARTING' && exeState.value !== 'ERROR') {
            counter++;
            if (counter > TIMEOUT_STABLE_STATE) {
                ctx.logger.debug('Leaving booting state, system status: ', exeState.value);
                ctx.router.goToState('standby');
            }
        } else if (exeState.value === 'ERROR') {
            if (!hasError.value) {
                ctx.system.stop();
            }
            hasError.value = true;
        } else {
            counter = 0;
        }
    }).catch(() => undefined);
}

function stopPolling(): void {
    if (inter !== undefined) {
        clearInterval(inter);
        inter = undefined;
    }
}

onMounted(() => {
    inter = setInterval(poll, 1000);
    poll();
});

onBeforeUnmount(stopPolling);
</script>

<template>
    <div>
        <header class="settings-card-header">
            <h2>{{ title }}</h2>
            <span v-if="isCheckingStatus" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
        </header>
        <div class="settings-card-content booting-screen">
            <div class="settings-subsystem-row">
                <img v-if="isCheckingStatus && !systemStatus.projectVersion" src="/img/icons/ic_hourglass_empty_black.svg" alt="" aria-hidden="true" class="settings-status-icon">
                <img v-else-if="systemStatus.projectVersion" src="/img/icons/ic_check_black.svg" alt="" aria-hidden="true" class="settings-status-icon settings-status-ok">
                <span v-if="isCheckingStatus && !systemStatus.projectVersion">{{ i18n.t('ADMINCONSOLE.BOOTING.CARD.SYSTEM_STATUS_NO_VERSION') }}</span>
                <span v-if="systemStatus.projectVersion">{{ i18n.t('ADMINCONSOLE.BOOTING.CARD.SYSTEM_STATUS_VERSION', { version: systemStatus.projectVersion }) }}</span>
            </div>
            <div v-for="detail in orderedSubsystems" v-show="!(hasError && detail.status === 'STARTING')" :key="detail.order" class="settings-subsystem-row">
                <img v-if="isCheckingStatus && detail.status === 'STARTING'" src="/img/icons/ic_hourglass_empty_black.svg" alt="" aria-hidden="true" class="settings-status-icon">
                <img v-else-if="detail.status === 'OFF'" src="/img/icons/ic_check_black.svg" alt="" aria-hidden="true" class="settings-status-icon settings-status-off">
                <img v-else-if="detail.status === 'OK'" src="/img/icons/ic_check_black.svg" alt="" aria-hidden="true" class="settings-status-icon settings-status-ok">
                <img v-else-if="detail.status === 'WARN'" src="/img/icons/ic_warning.svg" alt="" aria-hidden="true" class="settings-status-icon settings-status-warn">
                <img v-else-if="detail.status === 'ERROR'" src="/img/icons/ic_error.svg" alt="" aria-hidden="true" class="settings-status-icon settings-status-error">
                <span>{{ i18n.t('ADMINCONSOLE.BOOTING.STATUS_MSG.' + detail.msgKey, detail.msgContext || {}) }}</span>
            </div>
        </div>
    </div>
</template>
