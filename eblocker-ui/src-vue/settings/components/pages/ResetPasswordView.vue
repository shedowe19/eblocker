<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import WizardFrame from '../WizardFrame.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

const step = ref(1);
const resetToken = ref('');
let shutdownGracePeriod = 0;
const shutdownTimer = ref('');
const failureReason = ref('');
const unexpectedError = ref('');
const exeState = ref('');
let countdownInterval: ReturnType<typeof setInterval> | undefined;
let systemStatusInterval: ReturnType<typeof setInterval> | undefined;

const knownFailureReasons = [
    'ERROR_PASSWORD_RESET_SHUTDOWN_EXPIRED',
    'ERROR_PASSWORD_RESET_UNKNOWN_SERVER_STATE',
    'ERROR_PASSWORD_RESET_NOT_INITIATED',
    'ERROR_PASSWORD_RESET_INVALID_TOKEN',
    'ERROR_PASSWORD_RESET_TOKEN_EXPIRED',
    'ERROR_PASSWORD_RESET_UPDATE_RUNNING'
];

const failureMessageKey = computed(() => {
    if (failureReason.value === 'UNEXPECTED') {
        return 'ADMINCONSOLE.RESET_PASSWORD.FAILURE.ERROR.UNEXPECTED';
    }
    return 'ADMINCONSOLE.RESET_PASSWORD.FAILURE.ERROR.' + failureReason.value;
});

function stopCountdown(): void {
    if (countdownInterval !== undefined) {
        clearInterval(countdownInterval);
        countdownInterval = undefined;
    }
}

function stopPolling(): void {
    ctx.system.stop();
    if (systemStatusInterval !== undefined) {
        clearInterval(systemStatusInterval);
        systemStatusInterval = undefined;
    }
}

onMounted(() => {
    const params = ctx.router.current.value.params;
    const paramObj = params.param as Record<string, unknown> | undefined;
    if (params && paramObj && typeof paramObj.resetToken === 'string' && paramObj.resetToken.length > 0) {
        step.value = 3;
        resetToken.value = paramObj.resetToken;
        ctx.router.clearWorkflow();
    } else {
        step.value = 1;
    }
});

onBeforeUnmount(() => {
    stopCountdown();
    stopPolling();
});

function formatTimer(period: number): string {
    const minutes = Math.floor(period / 60);
    const seconds = period % 60;
    return minutes + ':' + (seconds < 10 ? '0' : '') + seconds;
}

function close(): void {
    stopCountdown();
    stopPolling();
    ctx.router.clearWorkflow();
    ctx.router.goToState('auth');
}

function cancel(): void {
    if (resetToken.value) {
        ctx.password.cancelReset(resetToken.value).catch(() => undefined);
    }
    close();
}

function failure(reason: unknown): void {
    stopCountdown();
    stopPolling();
    ctx.router.clearWorkflow();
    const reasonString = typeof reason === 'string' ? reason : String(reason);
    if (knownFailureReasons.indexOf(reasonString) > -1) {
        failureReason.value = reasonString;
    } else {
        unexpectedError.value = reasonString;
        failureReason.value = 'UNEXPECTED';
    }
    step.value = 0;
    if (resetToken.value) {
        ctx.password.cancelReset(resetToken.value).catch(() => undefined);
    }
}

function getSystemStatus(): void {
    ctx.system.getStatusPromise().then((status: any) => {
        exeState.value = status && status.executionState ? String(status.executionState) : '';
        if (exeState.value !== 'RUNNING' && exeState.value !== 'OK') {
            ctx.router.goToState('standby', { mode: 'PW_RESET' });
        }
    }).catch(() => undefined);
}

function startPollingForStatus(): void {
    ctx.system.start(2000);
    systemStatusInterval = setInterval(getSystemStatus, 1000);
}

function startReset(): void {
    step.value = 2;
    ctx.password.initiateReset().then((response) => {
        resetToken.value = response.resetToken;
        shutdownGracePeriod = response.shutdownGracePeriod;
        shutdownTimer.value = formatTimer(shutdownGracePeriod);
        countdownInterval = setInterval(() => {
            shutdownGracePeriod -= 1;
            if (shutdownGracePeriod <= 0) {
                failure('ERROR_PASSWORD_RESET_SHUTDOWN_EXPIRED');
                return;
            }
            shutdownTimer.value = formatTimer(shutdownGracePeriod);
        }, 1000);
        ctx.router.isWorkflowStatePersistent(true);
        ctx.router.setWorkflowState('resetpassword', { resetToken: resetToken.value });
        startPollingForStatus();
    }).catch((reason) => {
        failure(reason);
    });
}

function executeReset(): void {
    ctx.password.executeReset(resetToken.value).then(() => {
        close();
    }).catch((reason) => {
        failure(reason);
    });
}
</script>

<template>
    <WizardFrame :title="i18n.t('ADMINCONSOLE.RESET_PASSWORD.TOOLBAR.TITLE')">
        <div v-if="step === 1" class="settings-wizard-panel">
            <p>{{ i18n.t('ADMINCONSOLE.RESET_PASSWORD.REQUEST.TEXT1') }}</p>
            <ul>
                <li>{{ i18n.t('ADMINCONSOLE.RESET_PASSWORD.REQUEST.STEP1') }}</li>
                <li>{{ i18n.t('ADMINCONSOLE.RESET_PASSWORD.REQUEST.STEP2') }}</li>
                <li>{{ i18n.t('ADMINCONSOLE.RESET_PASSWORD.REQUEST.STEP3') }}</li>
            </ul>
            <p>{{ i18n.t('ADMINCONSOLE.RESET_PASSWORD.REQUEST.TEXT2') }}</p>
            <div class="settings-wizard-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancel">
                    {{ i18n.t('ADMINCONSOLE.RESET_PASSWORD.REQUEST.ACTION.CANCEL') }}
                </button>
                <button type="button" class="eb-button eb-button-primary" @click="startReset">
                    {{ i18n.t('ADMINCONSOLE.RESET_PASSWORD.REQUEST.ACTION.INITIATE') }}
                </button>
            </div>
        </div>

        <div v-else-if="step === 2" class="settings-wizard-panel">
            <div class="settings-reset-shutdown">
                <img src="/img/unplug.gif" :alt="i18n.t('ADMINCONSOLE.RESET_PASSWORD.SHUTDOWN.TEXT')">
                <p><strong>{{ i18n.t('ADMINCONSOLE.RESET_PASSWORD.SHUTDOWN.TEXT') }}</strong></p>
                <p>{{ i18n.t('ADMINCONSOLE.RESET_PASSWORD.SHUTDOWN.EXPLAIN') }}</p>
                <p class="settings-waiting">
                    <span>{{ i18n.t('ADMINCONSOLE.RESET_PASSWORD.SHUTDOWN.WAITING_TITLE') }} &ndash; {{ shutdownTimer }}</span>
                    <span class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                </p>
            </div>
            <div class="settings-wizard-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancel">
                    {{ i18n.t('ADMINCONSOLE.RESET_PASSWORD.SHUTDOWN.ACTION.CANCEL') }}
                </button>
            </div>
        </div>

        <div v-else-if="step === 3" class="settings-wizard-panel">
            <p>{{ i18n.t('ADMINCONSOLE.RESET_PASSWORD.CONFIRM.TEXT1') }}</p>
            <p>
                {{ i18n.t('ADMINCONSOLE.RESET_PASSWORD.CONFIRM.TEXT2_PRE') }}
                <strong>{{ i18n.t('ADMINCONSOLE.RESET_PASSWORD.CONFIRM.TEXT2_HIGHLIGHT') }}</strong>
                {{ i18n.t('ADMINCONSOLE.RESET_PASSWORD.CONFIRM.TEXT2_POST') }}
            </p>
            <div class="settings-wizard-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancel">
                    {{ i18n.t('ADMINCONSOLE.RESET_PASSWORD.CONFIRM.ACTION.NO_RESET') }}
                </button>
                <button type="button" class="eb-button eb-button-primary" @click="executeReset">
                    {{ i18n.t('ADMINCONSOLE.RESET_PASSWORD.CONFIRM.ACTION.DO_RESET') }}
                </button>
            </div>
        </div>

        <div v-else class="settings-wizard-panel">
            <h3>{{ i18n.t('ADMINCONSOLE.RESET_PASSWORD.FAILURE.TITLE') }}</h3>
            <p>{{ i18n.t(failureMessageKey) }}</p>
            <p v-if="failureReason === 'UNEXPECTED'">{{ unexpectedError }}</p>
            <p>{{ i18n.t('ADMINCONSOLE.RESET_PASSWORD.FAILURE.TEXT') }}</p>
            <div class="settings-wizard-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancel">
                    {{ i18n.t('ADMINCONSOLE.RESET_PASSWORD.FAILURE.ACTION.OK') }}
                </button>
            </div>
        </div>
    </WizardFrame>
</template>
