<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
let loopCount = 0;
const LOOP_THRESHOLD = 120;
const exeState = ref('');
let inter: ReturnType<typeof setInterval> | undefined;
const isCheckingStatus = computed(() => ctx.system.isScanningForStatus());

function goToState(name: string): void {
    stopPolling();
    ctx.router.goToState(name);
}

function poll(): void {
    ctx.system.getStatusPromise().then((status: any) => {
        exeState.value = status && status.executionState ? String(status.executionState) : '';
        loopCount++;
        if (exeState.value === 'DOWN' || exeState.value === 'OFF' || loopCount >= LOOP_THRESHOLD) {
            goToState('standby');
        }
    }).catch((response) => {
        ctx.logger.error('Unable to get system status : ', response);
    });
}

function stopPolling(): void {
    if (inter !== undefined) {
        clearInterval(inter);
        inter = undefined;
    }
}

onMounted(() => {
    ctx.system.loadSystemStatus().then(() => undefined).catch(() => undefined).finally(() => {
        inter = setInterval(poll, 1000);
    });
});

onBeforeUnmount(stopPolling);
</script>

<template>
    <div>
        <header class="settings-card-header">
            <h2>{{ i18n.t('ADMINCONSOLE.FACTORY_RESET_SCREEN.CARD.TITLE') }}</h2>
            <span v-if="isCheckingStatus" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
        </header>
        <div class="settings-card-content">
            <p>{{ i18n.t('ADMINCONSOLE.FACTORY_RESET_SCREEN.CARD.WAIT') }}</p>
        </div>
    </div>
</template>
