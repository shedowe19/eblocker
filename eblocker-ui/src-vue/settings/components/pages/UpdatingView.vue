<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { settingsContextKey } from '../../context';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const systemStatus = ref<Record<string, any>>({});
const updatingStatus = ref<Record<string, any> | undefined>(undefined);
const noUpdate = ref(true);
const exeState = ref('');
const immediatePending = ref(false);
const immediateError = ref('');
let counter = 0;
let inter: ReturnType<typeof setInterval> | undefined;
const TIMEOUT_STABLE_STATE = 2;
const isCheckingStatus = computed(() => ctx.system.isScanningForStatus());
const canShowProgress = computed(() => {
    const u = updatingStatus.value;
    return !!u && typeof u.progress === 'number' && !String((u as any).progress).includes('NaN');
});
const waitingForQuietNetwork = computed(() => updatingStatus.value?.waitingForQuietNetwork === true);

watch(waitingForQuietNetwork, (waiting) => {
    immediateError.value = '';
    if (!waiting) {
        immediatePending.value = false;
    }
});

async function installImmediately(): Promise<void> {
    if (immediatePending.value || !waitingForQuietNetwork.value) {
        return;
    }
    immediatePending.value = true;
    immediateError.value = '';
    try {
        const response = await ctx.update.setStatus({ updating: true });
        if (!response || !response.data) {
            throw new Error('Immediate installation was not accepted');
        }
    } catch (e) {
        immediatePending.value = false;
        immediateError.value = i18n.t('ADMINCONSOLE.UPDATING.CARD.INSTALL_NOW_ERROR');
    }
}

function poll(): void {
    ctx.system.getStatusPromise().then((response: any) => {
        systemStatus.value = response || {};
        noUpdate.value = false;
        updatingStatus.value = ctx.update.getUpdatingStatus(response) as Record<string, any> | undefined;
        if (!updatingStatus.value || typeof updatingStatus.value.progress !== 'number') {
            noUpdate.value = true;
        }
        exeState.value = response && response.executionState ? String(response.executionState) : '';
        if (exeState.value !== 'UPDATING') {
            counter++;
            if (counter > TIMEOUT_STABLE_STATE) {
                ctx.system.setCurrentProcess('RESTART');
                ctx.system.reloadAfterBoot(true);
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
            <h2>{{ i18n.t('ADMINCONSOLE.UPDATING.CARD.TITLE') }}</h2>
            <span v-if="isCheckingStatus" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
        </header>
        <div class="settings-card-content">
            <p>
                <span v-if="waitingForQuietNetwork">{{ i18n.t('ADMINCONSOLE.UPDATING.CARD.WAITING_FOR_QUIET_NETWORK') }}</span>
                <template v-else>
                    <span>{{ i18n.t('ADMINCONSOLE.UPDATING.CARD.UPDATING_RUNNING') }}</span>
                    <span v-if="!noUpdate">{{ canShowProgress ? (updatingStatus?.progress ?? 0) + '%' : '' }}</span>
                </template>
            </p>
            <p v-if="waitingForQuietNetwork">{{ i18n.t('ADMINCONSOLE.UPDATING.CARD.WAITING_FOR_QUIET_NETWORK_REASON') }}</p>
            <div v-if="waitingForQuietNetwork" class="settings-update-immediate">
                <button type="button" class="eb-button eb-button-primary" :disabled="immediatePending" @click="installImmediately">
                    <span v-if="immediatePending" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                    {{ i18n.t(immediatePending ? 'ADMINCONSOLE.UPDATING.CARD.INSTALL_NOW_PENDING' : 'ADMINCONSOLE.UPDATING.CARD.INSTALL_NOW') }}
                </button>
                <p class="settings-update-immediate-hint">{{ i18n.t('ADMINCONSOLE.UPDATING.CARD.INSTALL_NOW_HINT') }}</p>
                <p v-if="immediateError" class="settings-field-error" role="alert">{{ immediateError }}</p>
            </div>
            <p class="settings-bold">{{ i18n.t('ADMINCONSOLE.UPDATING.CARD.UPDATING_DO_NOT_SHUTDOWN_WARNING') }}</p>
        </div>
    </div>
</template>
