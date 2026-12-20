<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import SafeRichText from '../SafeRichText.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const exeState = ref('');
let counter = 0;
let inter: ReturnType<typeof setInterval> | undefined;
const TIMEOUT_STABLE_STATE = 2;
const isCheckingStatus = computed(() => ctx.system.isScanningForStatus());
const isReboot = computed(() => exeState.value === 'SHUTTING_DOWN_FOR_REBOOT');

function poll(): void {
    ctx.system.getStatusPromise().then((response: any) => {
        exeState.value = response && response.executionState ? String(response.executionState) : '';
        if (exeState.value !== 'SHUTTING_DOWN' && exeState.value !== 'SHUTTING_DOWN_FOR_REBOOT') {
            counter++;
            if (counter > TIMEOUT_STABLE_STATE) {
                ctx.router.goToState('standby');
            }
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
            <h2>{{ i18n.t(isReboot ? 'ADMINCONSOLE.SHUTDOWN.CARD.TITLE_REBOOT' : 'ADMINCONSOLE.SHUTDOWN.CARD.TITLE_SHUTDOWN') }}</h2>
            <span v-if="isCheckingStatus" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
        </header>
        <div class="settings-card-content">
            <p><SafeRichText :text="i18n.t(isReboot ? 'ADMINCONSOLE.SHUTDOWN.CARD.HINT1_REBOOT' : 'ADMINCONSOLE.SHUTDOWN.CARD.HINT1_SHUTDOWN')" /></p>
            <p class="settings-bold">{{ i18n.t('ADMINCONSOLE.SHUTDOWN.CARD.HINT2') }}</p>
        </div>
    </div>
</template>
