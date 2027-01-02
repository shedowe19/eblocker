<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { ApiError } from '../../../shared/api/http';
import { settingsContextKey } from '../../context';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const adminPassword = ref('');
const backendErrorKey = ref('');
const secondsTillLogin = ref(0);
const submitted = ref(false);
let countdownTimer: ReturnType<typeof setInterval> | undefined;

const errorMessageKey = computed(() => backendErrorKey.value
    ? 'SHARED.LOGIN.CARD.ERROR.' + backendErrorKey.value
    : '');
const submitLabel = computed(() => i18n.t('SHARED.LOGIN.CARD.ACTION.SUBMIT_COUNTDOWN', { sec: secondsTillLogin.value }));

function stopCountdown(): void {
    if (countdownTimer !== undefined) {
        clearInterval(countdownTimer);
        countdownTimer = undefined;
    }
}

function setAndStartCountdown(): void {
    stopCountdown();
    ctx.security.isLoginAvailable().then((seconds) => {
        if (seconds > 0) {
            secondsTillLogin.value = seconds;
            countdownTimer = setInterval(() => {
                secondsTillLogin.value -= 1;
                if (secondsTillLogin.value <= 0) {
                    secondsTillLogin.value = 0;
                    stopCountdown();
                }
            }, 1000);
        }
    }).catch(() => undefined);
}

async function submit(): Promise<void> {
    submitted.value = true;
    backendErrorKey.value = '';
    if (adminPassword.value === '' || secondsTillLogin.value > 0) {
        return;
    }
    try {
        const securityContext = await ctx.security.login(adminPassword.value);
        ctx.security.storeSecurityContext({ ...securityContext, isLoggedIn: true });
        ctx.logger.info('Successfully logged in. Going back to auth state.');
        ctx.router.goToState('auth', undefined, { updateHash: false });
    } catch (error) {
        const errorCode = error instanceof ApiError ? error.data : undefined;
        if (errorCode === 'error.credentials.invalid') {
            backendErrorKey.value = 'PASSWORD_INVALID';
            setAndStartCountdown();
        } else if (errorCode === 'error.credentials.too.soon') {
            backendErrorKey.value = 'PASSWORD_TOO_FREQ';
        } else {
            backendErrorKey.value = 'UNKNOWN';
        }
    }
}

function goToResetPassword(): void {
    ctx.router.goToState('resetpassword');
}

onMounted(() => {
    if (!ctx.console.isInitialized()) {
        ctx.console.init();
    }
});

onBeforeUnmount(stopCountdown);
</script>

<template>
    <div class="settings-status-frame">
        <div class="settings-status-view">
            <form class="settings-status-card" novalidate @submit.prevent="submit">
                <header class="settings-card-header">
                    <h2>{{ i18n.t('SHARED.LOGIN.CARD.TITLE') }}</h2>
                </header>
                <div class="settings-card-content">
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('SHARED.LOGIN.CARD.INPUT.LABEL') }}</span>
                        <input
                            v-model="adminPassword"
                            class="settings-input"
                            name="adminPassword"
                            type="password"
                            maxlength="50"
                            autocomplete="current-password"
                            :aria-invalid="submitted && (adminPassword === '' || backendErrorKey !== '')"
                            required
                        >
                    </label>
                    <p v-if="submitted && adminPassword === ''" class="settings-field-error" role="alert">
                        {{ i18n.t('SHARED.LOGIN.CARD.ERROR.PASSWORD_REQUIRED') }}
                    </p>
                    <p v-else-if="submitted && backendErrorKey" class="settings-field-error" role="alert">
                        {{ i18n.t(errorMessageKey) }}
                    </p>
                </div>
                <footer class="settings-card-actions">
                    <button type="button" class="eb-button eb-button-flat" @click="goToResetPassword">
                        {{ i18n.t('SHARED.LOGIN.CARD.ACTION.RESET') }}
                    </button>
                    <button type="submit" class="eb-button eb-button-primary" :disabled="secondsTillLogin > 0">
                        {{ submitLabel }}
                    </button>
                </footer>
            </form>
        </div>
    </div>
</template>
