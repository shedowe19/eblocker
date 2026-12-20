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
const mode = ref<string | undefined>(undefined);
const origin = ref<string | undefined>(undefined);
const isPasswordReset = computed(() => mode.value === 'PW_RESET');
const isReboot = ref(false);
const showRebootHint = ref(false);
const isReadyToTurnOff = ref(false);
const countdown = ref(30);
let counter = 0;
let stateIsRunningCounter = 0;
let inter: ReturnType<typeof setInterval> | undefined;
let countdownInterval: ReturnType<typeof setInterval> | undefined;
const MAX_REBOOT = 600;
const MAX_SHUTDOWN = 120;
const COUNTDOWN_TIME = 30;

const title = computed(() => {
    if (isReadyToTurnOff.value) {
        return i18n.t('ADMINCONSOLE.STAND_BY.CARD.TITLE_DOWN');
    }
    if (showRebootHint.value && countdown.value === 0) {
        return i18n.t('ADMINCONSOLE.STAND_BY.CARD.TITLE_PENDING');
    }
    return i18n.t('ADMINCONSOLE.STAND_BY.CARD.TITLE');
});

function stopCountdown(): void {
    if (countdownInterval !== undefined) {
        clearInterval(countdownInterval);
        countdownInterval = undefined;
    }
}

function stopPolling(): void {
    if (inter !== undefined) {
        clearInterval(inter);
        inter = undefined;
    }
}

function startCountdown(): void {
    countdown.value = COUNTDOWN_TIME;
    countdownInterval = setInterval(() => {
        countdown.value -= 1;
        if (countdown.value === 0) {
            stopCountdown();
            stopPolling();
            ctx.system.stop();
        }
    }, 1000);
}

function goToState(name: string): void {
    stopPolling();
    stopCountdown();
    ctx.router.goToState(name);
}

function poll(): void {
    ctx.system.getStatusPromise().then((status: any) => {
        const state = status && status.executionState ? String(status.executionState) : '';
        exeState.value = state;
        ctx.logger.debug('Currently in STAND-BY component. System execution state is ' + state + '.');
        if (state === 'RUNNING' || state === 'OK') {
            stateIsRunningCounter++;
            if (stateIsRunningCounter > 3) {
                if (origin.value === 'DASHBOARD') {
                    ctx.console.init().then(() => ctx.console.goToDashboard(true));
                } else if (origin.value === 'SETUP') {
                    ctx.console.init().then(() => ctx.console.goToSetup(true));
                } else {
                    goToState('auth');
                }
            }
        } else if (state === 'SHUTTING_DOWN' || state === 'SHUTTING_DOWN_FOR_REBOOT') {
            ctx.system.setCurrentProcess(state === 'SHUTTING_DOWN_FOR_REBOOT' ? 'RESTART' : 'SHUTDOWN');
            goToState('shutdown');
        } else if (state === 'BOOTING' || state === 'RESTARTING' || state === 'ERROR') {
            goToState('booting');
        } else if (state === 'UPDATING') {
            goToState('updating');
        } else if (state === 'DOWN' || state === 'OFF') {
            isReboot.value = ctx.system.isRestarting();
            counter++;
            if (isReboot.value && counter >= MAX_REBOOT) {
                showRebootHint.value = true;
                if (countdownInterval === undefined) {
                    startCountdown();
                }
            } else if (!isReboot.value && counter >= MAX_SHUTDOWN) {
                ctx.system.stop();
                stopPolling();
                isReadyToTurnOff.value = true;
            }
        }
    }).catch((response) => {
        ctx.logger.error('Unable to get system status : ', response);
    });
}

onMounted(() => {
    const param = ctx.router.current.value.params.param as Record<string, any> | undefined;
    if (param && typeof param === 'object') {
        mode.value = typeof param.mode === 'string' ? param.mode : undefined;
        origin.value = typeof param.origin === 'string' ? param.origin : undefined;
    }
    ctx.system.loadSystemStatus().then(() => undefined).catch(() => undefined).finally(() => {
        inter = setInterval(poll, 1000);
    });
});

onBeforeUnmount(() => {
    stopPolling();
    stopCountdown();
});
</script>

<template>
    <div>
        <header class="settings-card-header">
            <h2>{{ title }}</h2>
        </header>
        <div class="settings-card-content">
            <template v-if="exeState === 'DOWN' || exeState === ''">
                <p v-if="isReboot && !showRebootHint"><SafeRichText :text="i18n.t('ADMINCONSOLE.STAND_BY.CARD.DOWN.WAIT')" /></p>
                <p v-else-if="isReboot && showRebootHint && countdown > 0">
                    {{ i18n.t('ADMINCONSOLE.STAND_BY.CARD.DOWN.WAIT_LONGER', { sec: countdown }) }}
                </p>
                <p v-else-if="isReboot && showRebootHint && countdown === 0">
                    {{ i18n.t('ADMINCONSOLE.STAND_BY.CARD.DOWN.WAIT_DONE') }}
                </p>
                <p v-else-if="isReadyToTurnOff">{{ i18n.t('ADMINCONSOLE.STAND_BY.CARD.DOWN.OFF') }}</p>
                <p v-else-if="!isReboot && !isReadyToTurnOff && !isPasswordReset">
                    {{ i18n.t('ADMINCONSOLE.STAND_BY.CARD.DOWN.SHUTDOWN_WAIT') }}
                </p>
                <p v-if="isPasswordReset">{{ i18n.t('ADMINCONSOLE.STAND_BY.CARD.DOWN.PW_RESET_WAIT') }}</p>
                <p v-if="(isReboot && !showRebootHint && !isPasswordReset) || (isReboot && showRebootHint && countdown > 0 && !isPasswordReset) || (!isReboot && !isReadyToTurnOff && !isPasswordReset)"
                   class="settings-bold">
                    {{ i18n.t('ADMINCONSOLE.STAND_BY.CARD.DOWN.DO_NOT_DISCONNECT') }}
                </p>
            </template>
            <p v-else>{{ i18n.t('ADMINCONSOLE.STAND_BY.CARD.UP.WAIT') }}</p>
        </div>
    </div>
</template>
