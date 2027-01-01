<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { settingsContextKey } from '../../context';
import { formatLocaleDate } from '../../services/utils';
import {
    drainStateI18nKey,
    formatRebootCountdown,
    getDrainState,
    getRebootReasonEntries,
    type DrainState
} from '../../services/update';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const systemStatus = ref<Record<string, any>>({});
const updatingStatus = ref<Record<string, any> | undefined>(undefined);
const noUpdate = ref(true);
const exeState = ref('');
const immediatePending = ref(false);
const immediateError = ref('');
const nowMs = ref(Date.now());
const rebootActionInFlight = ref(false);
const rebootRequested = ref(false);
const rebootActionError = ref('');
let counter = 0;
let inter: ReturnType<typeof setInterval> | undefined;
const TIMEOUT_STABLE_STATE = 2;
const isCheckingStatus = computed(() => ctx.system.isScanningForStatus());
const canShowProgress = computed(() => {
    const u = updatingStatus.value;
    return !!u && typeof u.progress === 'number' && !String((u as any).progress).includes('NaN');
});
const waitingForQuietNetwork = computed(() => updatingStatus.value?.waitingForQuietNetwork === true);
const rebootPending = computed(() => updatingStatus.value?.rebootPending === true);
const rebootScheduledAt = computed(() => typeof updatingStatus.value?.rebootScheduledAt === 'string'
    ? updatingStatus.value.rebootScheduledAt
    : '');
const rebootReason = computed(() => typeof updatingStatus.value?.rebootReason === 'string'
    ? updatingStatus.value.rebootReason
    : '');
const drainState = computed<DrainState>(() => getDrainState(updatingStatus.value));
const drainStateKey = computed(() => drainStateI18nKey(drainState.value, rebootPending.value));
const drainDrainingHelp = computed(() => drainState.value === 'draining');
const rebootInProgress = computed(() => drainState.value === 'draining' || drainState.value === 'restarting' ||
    drainState.value === 'rebooting');
const rebootBusy = computed(() => rebootActionInFlight.value || rebootRequested.value || rebootInProgress.value);
const showQuietNetworkAction = computed(() => waitingForQuietNetwork.value && !rebootPending.value && !drainStateKey.value);
const mainStatusKey = computed(() => {
    if (drainStateKey.value) {
        return drainStateKey.value;
    }
    if (rebootPending.value) {
        return 'ADMINCONSOLE.UPDATING.CARD.REBOOT_PENDING_STATUS';
    }
    if (waitingForQuietNetwork.value) {
        return 'ADMINCONSOLE.UPDATING.CARD.WAITING_FOR_QUIET_NETWORK';
    }
    return '';
});
const rebootReasonItems = computed(() => getRebootReasonEntries(rebootReason.value).map((entry) => ({
    id: entry.id,
    text: i18n.t(entry.key, entry.token ? { token: entry.token } : undefined)
})));
const rebootScheduledDisplay = computed(() => rebootScheduledAt.value
    ? formatLocaleDate(rebootScheduledAt.value, 'ADMINCONSOLE.UPDATE.DATE_TIME_FORMAT', i18n)
    : '');
const rebootCountdown = computed(() => formatRebootCountdown(rebootScheduledAt.value, nowMs.value, i18n));
const rebootActionLabel = computed(() => {
    if (rebootActionInFlight.value) {
        return i18n.t('ADMINCONSOLE.UPDATE.REBOOT.ACTION_PENDING');
    }
    if (rebootInProgress.value) {
        return i18n.t('ADMINCONSOLE.UPDATE.REBOOT.ACTION_IN_PROGRESS');
    }
    if (rebootRequested.value) {
        return i18n.t('ADMINCONSOLE.UPDATE.REBOOT.ACTION_REQUESTED');
    }
    return i18n.t('ADMINCONSOLE.UPDATE.REBOOT.REBOOT_NOW');
});

watch(waitingForQuietNetwork, (waiting) => {
    immediateError.value = '';
    if (!waiting) {
        immediatePending.value = false;
    }
});

watch(rebootPending, (pending) => {
    if (!pending) {
        rebootRequested.value = false;
        rebootActionError.value = '';
    }
});

watch(rebootInProgress, (active, wasActive) => {
    if (wasActive && !active && !rebootActionInFlight.value) {
        rebootRequested.value = false;
    }
});

async function installImmediately(): Promise<void> {
    if (immediatePending.value || !waitingForQuietNetwork.value || rebootPending.value) {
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

function requestRebootNow(): void {
    if (rebootBusy.value) {
        return;
    }
    const dialogService = ctx.dialogService;
    if (!dialogService || typeof dialogService.openRebootNowConfirm !== 'function') {
        return;
    }
    dialogService.openRebootNowConfirm().then(() => {
        void submitRebootNow();
    }).catch(() => undefined);
}

async function submitRebootNow(): Promise<void> {
    if (rebootActionInFlight.value || rebootRequested.value || rebootInProgress.value) {
        return;
    }
    rebootActionInFlight.value = true;
    rebootActionError.value = '';
    try {
        const response = await ctx.update.setStatus({ updating: true });
        if (!response || !response.data) {
            throw new Error('Reboot request was not accepted');
        }
        rebootRequested.value = true;
    } catch (e) {
        rebootActionError.value = i18n.t('ADMINCONSOLE.UPDATE.REBOOT.ACTION_ERROR');
    } finally {
        rebootActionInFlight.value = false;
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
        nowMs.value = Date.now();
        exeState.value = response && response.executionState ? String(response.executionState) : '';
        const pendingOrDraining = updatingStatus.value?.rebootPending === true ||
            getDrainState(updatingStatus.value) !== 'idle';
        if (exeState.value !== 'UPDATING' && !pendingOrDraining) {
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
            <p class="settings-updating-status" role="status" aria-live="polite">
                <span v-if="mainStatusKey">{{ i18n.t(mainStatusKey) }}</span>
                <template v-else>
                    <span>{{ i18n.t('ADMINCONSOLE.UPDATING.CARD.UPDATING_RUNNING') }}</span>
                    <span v-if="!noUpdate">{{ canShowProgress ? (updatingStatus?.progress ?? 0) + '%' : '' }}</span>
                </template>
            </p>
            <p v-if="drainDrainingHelp" class="settings-update-reboot-help">{{ i18n.t('ADMINCONSOLE.UPDATE.REBOOT.DRAIN.DRAINING_HELP') }}</p>
            <p v-if="showQuietNetworkAction">{{ i18n.t('ADMINCONSOLE.UPDATING.CARD.WAITING_FOR_QUIET_NETWORK_REASON') }}</p>
            <div v-if="showQuietNetworkAction" class="settings-update-immediate">
                <button type="button" class="eb-button eb-button-primary" :disabled="immediatePending" @click="installImmediately">
                    <span v-if="immediatePending" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                    {{ i18n.t(immediatePending ? 'ADMINCONSOLE.UPDATING.CARD.INSTALL_NOW_PENDING' : 'ADMINCONSOLE.UPDATING.CARD.INSTALL_NOW') }}
                </button>
                <p class="settings-update-immediate-hint">{{ i18n.t('ADMINCONSOLE.UPDATING.CARD.INSTALL_NOW_HINT') }}</p>
                <p v-if="immediateError" class="settings-field-error" role="alert">{{ immediateError }}</p>
            </div>
            <section v-if="rebootPending" class="settings-update-reboot" aria-labelledby="updating-reboot-heading">
                <h3 id="updating-reboot-heading">{{ i18n.t('ADMINCONSOLE.UPDATE.REBOOT.HEADER') }}</h3>
                <p>{{ i18n.t('ADMINCONSOLE.UPDATE.REBOOT.EXPLANATION') }}</p>
                <template v-if="rebootReasonItems.length">
                    <p class="settings-update-reboot-label">{{ i18n.t('ADMINCONSOLE.UPDATE.REBOOT.REASON_LABEL') }}</p>
                    <ul class="settings-update-reboot-reasons">
                        <li v-for="item in rebootReasonItems" :key="item.id">{{ item.text }}</li>
                    </ul>
                </template>
                <p v-else>{{ i18n.t('ADMINCONSOLE.UPDATE.REBOOT.REASON.GENERIC') }}</p>
                <p class="settings-update-reboot-schedule">
                    <template v-if="rebootScheduledDisplay">
                        <span>{{ i18n.t('ADMINCONSOLE.UPDATE.REBOOT.SCHEDULED', { time: rebootScheduledDisplay }) }}</span>
                        <span v-if="rebootCountdown" class="settings-update-reboot-countdown"> ({{ rebootCountdown }})</span>
                    </template>
                    <template v-else>{{ i18n.t('ADMINCONSOLE.UPDATE.REBOOT.SCHEDULE_UNKNOWN') }}</template>
                </p>
                <p class="settings-update-reboot-help">{{ i18n.t('ADMINCONSOLE.UPDATE.REBOOT.DRAIN_NOTE') }}</p>
                <div class="settings-update-reboot-actions">
                    <button type="button" class="eb-button eb-button-danger" :disabled="rebootBusy"
                            aria-describedby="updating-reboot-action-hint" @click="requestRebootNow">
                        <span v-if="rebootActionInFlight" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                        {{ rebootActionLabel }}
                    </button>
                    <p id="updating-reboot-action-hint" class="settings-update-immediate-hint">{{ i18n.t('ADMINCONSOLE.UPDATE.REBOOT.ACTION_HINT') }}</p>
                    <p v-if="rebootActionError" class="settings-field-error" role="alert">{{ rebootActionError }}</p>
                </div>
            </section>
            <p class="settings-bold">{{ i18n.t('ADMINCONSOLE.UPDATING.CARD.UPDATING_DO_NOT_SHUTDOWN_WARNING') }}</p>
        </div>
    </div>
</template>
