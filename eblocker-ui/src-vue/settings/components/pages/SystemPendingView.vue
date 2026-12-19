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
const actionsDisabled = ref(false);
let statusInterval: ReturnType<typeof setInterval> | undefined;

const isNetworkWizard = computed(() => {
    const param = ctx.router.current.value.params.param as Record<string, any> | undefined;
    return !!param && param.origin === 'networkassistent';
});
const isCheckingStatus = computed(() => ctx.system.isScanningForStatus());
const isRunningWithoutWarnings = computed(() => ctx.router.current.value.name !== 'factoryResetScreen' &&
    exeState.value === 'RUNNING' && Array.isArray(systemStatus.value.warnings) && systemStatus.value.warnings.length === 0);
const isRunningWithWarning = computed(() => exeState.value === 'RUNNING' &&
    Array.isArray(systemStatus.value.warnings) && systemStatus.value.warnings.length > 0);
const isError = computed(() => exeState.value === 'ERROR');

function poll(): void {
    ctx.system.getStatusPromise().then((response: any) => {
        systemStatus.value = response || {};
        exeState.value = response && response.executionState ? String(response.executionState) : '';
    }).catch(() => undefined);
}

onMounted(() => {
    ctx.system.start(2000);
    statusInterval = setInterval(poll, 1000);
    poll();
});

onBeforeUnmount(() => {
    if (statusInterval !== undefined) {
        clearInterval(statusInterval);
        statusInterval = undefined;
    }
    ctx.system.stop();
});

function reload(): void {
    window.location.reload();
}

function confirmShutdownOrReboot(rebooting: boolean): void {
    actionsDisabled.value = true;
    const okAction = rebooting ? ctx.system.rebootOnError.bind(ctx.system) : ctx.system.shutdownOnError.bind(ctx.system);
    ctx.dialogService.confirm({
        titleKey: rebooting ? 'ADMINCONSOLE.DIALOG.SHUTDOWN_REBOOT_CONFIRM.REBOOT_TITLE' : 'ADMINCONSOLE.DIALOG.SHUTDOWN_REBOOT_CONFIRM.SHUTDOWN_TITLE',
        textKey: rebooting ? 'ADMINCONSOLE.DIALOG.SHUTDOWN_REBOOT_CONFIRM.REBOOT_TEXT' : 'ADMINCONSOLE.DIALOG.SHUTDOWN_REBOOT_CONFIRM.SHUTDOWN_TEXT',
        okKey: 'ADMINCONSOLE.DIALOG.SHUTDOWN_REBOOT_CONFIRM.ACTION.OK',
        cancelKey: 'ADMINCONSOLE.DIALOG.SHUTDOWN_REBOOT_CONFIRM.ACTION.CANCEL'
    }).then(() => okAction().catch(() => undefined)).catch(() => undefined).finally(() => {
        actionsDisabled.value = false;
        ctx.system.setCurrentProcess(rebooting ? 'RESTART' : 'SHUTDOWN');
        ctx.router.goToState('standby');
        ctx.system.start(2000);
    });
}
</script>

<template>
    <div class="settings-status-frame">
        <div class="settings-status-view">
            <div class="settings-status-card settings-pending-card">
                <slot />
                <hr v-if="isNetworkWizard" class="settings-card-divider">
                <div v-if="isNetworkWizard" class="settings-card-footer settings-italic">
                    {{ i18n.t('ADMINCONSOLE.STAND_BY.CARD.DOWN.NETWORK_WIZARD') }}
                </div>
                <template v-if="!isCheckingStatus">
                    <hr class="settings-card-divider">
                    <div v-if="isRunningWithoutWarnings" class="settings-card-footer">
                        <div>{{ i18n.t('ADMINCONSOLE.BOOTING.CARD.RUNNING.WITHOUT_WARNINGS_1') }}</div>
                        <div>{{ i18n.t('ADMINCONSOLE.BOOTING.CARD.RUNNING.WITHOUT_WARNINGS_2') }}</div>
                    </div>
                    <div v-else-if="isRunningWithWarning" class="settings-card-footer">
                        <div>{{ i18n.t('ADMINCONSOLE.BOOTING.CARD.RUNNING.WITH_WARNINGS_1') }}</div>
                        <div>{{ i18n.t('ADMINCONSOLE.BOOTING.CARD.RUNNING.WITH_WARNINGS_2') }}</div>
                    </div>
                    <div v-else-if="isError" class="settings-card-footer">
                        {{ i18n.t('ADMINCONSOLE.BOOTING.CARD.ERROR.HINT_PRE') }}
                        <a :href="i18n.t('ADMINCONSOLE.BOOTING.CARD.ERROR.HINT_URL')" target="_blank" rel="noopener noreferrer" class="settings-orange-link">
                            {{ i18n.t('ADMINCONSOLE.BOOTING.CARD.ERROR.HINT_CAPTION') }}
                        </a>
                        {{ i18n.t('ADMINCONSOLE.BOOTING.CARD.ERROR.HINT_POST') }}
                    </div>
                </template>
                <div v-if="isError || isRunningWithWarning" class="settings-card-actions settings-pending-actions">
                    <button v-if="isError" type="button" class="eb-button eb-button-secondary" :disabled="actionsDisabled" @click="reload">
                        {{ i18n.t('ADMINCONSOLE.BOOTING.CARD.ACTION.RELOAD') }}
                    </button>
                    <button v-if="isRunningWithWarning" type="button" class="eb-button eb-button-flat" :disabled="actionsDisabled" @click="reload">
                        {{ i18n.t('ADMINCONSOLE.BOOTING.CARD.ACTION.SETTINGS') }}
                    </button>
                    <button type="button" class="eb-button eb-button-primary" :disabled="actionsDisabled" @click="confirmShutdownOrReboot(false)">
                        {{ i18n.t('ADMINCONSOLE.BOOTING.CARD.ACTION.SHUTDOWN') }}
                    </button>
                    <button type="button" class="eb-button eb-button-primary" :disabled="actionsDisabled" @click="confirmShutdownOrReboot(true)">
                        {{ i18n.t('ADMINCONSOLE.BOOTING.CARD.ACTION.REBOOT') }}
                    </button>
                </div>
            </div>
        </div>
    </div>
</template>
