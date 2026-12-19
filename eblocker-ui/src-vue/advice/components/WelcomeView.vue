<!--
  Copyright 2026 eBlocker Open Source GmbH

  Licensed under the EUPL, Version 1.2 or - as soon they will be
  approved by the European Commission - subsequent versions of the EUPL
  (the "License"); You may not use this work except in compliance with
  the License. You may obtain a copy of the License at:

    https://joinup.ec.europa.eu/page/eupl-text-11-12

  Unless required by applicable law or agreed to in writing, software
  distributed under the License is distributed on an "AS IS" basis,
  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
  implied. See the License for the specific language governing
  permissions and limitations under the License.
-->
<script setup lang="ts">
import { inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { useCountdown } from '../../shared/countdown/useCountdown';
import type { AdviceDevice } from '../../shared/types';
import { adviceContextKey } from '../context';
import type { WelcomeFlags } from '../services/DeviceService';

const props = defineProps<{ device: AdviceDevice }>();

const ctx = inject(adviceContextKey)!;
const t = ctx.i18n.t;

const notAgain = ref(true);
const countdownStopped = ref(false);

const hasProductKey = (key: string): boolean => ctx.registrationService.hasProductKey(key);
const isBas = hasProductKey('BAS') && !hasProductKey('FAM') && !hasProductKey('PRO');
const isFamOrPro = hasProductKey('FAM') || hasProductKey('PRO');

function close(): void {
    ctx.consoleService.close();
}

const { seconds, start: startCountdown, stop: stopCountdownTimer } = useCountdown(close);

function stopCountdown(): void {
    stopCountdownTimer();
    countdownStopped.value = true;
}

function goToDashboard(): void {
    ctx.consoleService.goToDashboard(false);
}

async function onChange(): Promise<void> {
    const showWelcomePage = !notAgain.value;
    if (props.device) {
        props.device.showWelcomePage = showWelcomePage;
    }
    const flags: WelcomeFlags = {
        showWelcomePage,
        showBookmarkDialog: props.device ? props.device.showBookmarkDialog : undefined
    };
    try {
        await ctx.deviceService.updateShowWelcomeFlags(flags);
        ctx.notifications.info(showWelcomePage
            ? 'ADVICE.NOTIFICATION.UPDATE_HINT'
            : 'ADVICE.NOTIFICATION.UPDATE_NO_HINT');
    } catch (error) {
        ctx.notifications.error('ADVICE.NOTIFICATION.UPDATE_ERROR', error);
    }
}

onMounted(() => {
    void onChange();
    startCountdown();
});

onBeforeUnmount(() => {
    stopCountdownTimer();
});
</script>

<template>
    <div class="advice-parent">
        <div class="advice-frame">
            <div v-if="isBas || isFamOrPro" class="advice-content">
                <div class="advice-title-row">
                    <img class="advice-logo" src="/img/eBlocker_4_orange_black.svg" alt="eBlocker" width="179" height="40">
                    <h2 class="advice-title">{{ t('ADVICE.TITLE') }}</h2>
                </div>

                <div class="advice-subtext">
                    <p v-if="isFamOrPro" class="hide-xs">{{ t('ADVICE.PROTECTION_FAM_PRO') }}</p>
                    <p v-if="isFamOrPro" class="hide-gt-xs">{{ t('ADVICE.PROTECTION_FAM_PRO_XS') }}</p>
                    <p v-if="!isFamOrPro" class="hide-xs">{{ t('ADVICE.PROTECTION_BAS') }}</p>
                    <p v-if="!isFamOrPro" class="hide-gt-xs">{{ t('ADVICE.PROTECTION_BAS_XS') }}</p>
                </div>

                <div v-if="!countdownStopped" class="countdown-box">
                    <span class="countdown-label">
                        {{ t('GENERAL.COUNTDOWN.LABEL', { sec: seconds }) }}
                    </span>
                    <button
                        type="button"
                        class="eb-button eb-button-secondary"
                        @click="stopCountdown"
                    >
                        {{ t('GENERAL.ACTION.STOP_COUNTDOWN') }}
                    </button>
                </div>

                <div class="bookmark-box">
                    <span class="exclamation-mark" aria-hidden="true">!</span>
                    <span class="hide-xs">{{ t('ADVICE.TIP') }}</span>
                    <span class="hide-gt-xs">{{ t('ADVICE.TIP_XS') }}</span>
                </div>

                <div class="advice-actions">
                    <button
                        type="button"
                        class="eb-button eb-button-primary"
                        @click="goToDashboard"
                    >
                        {{ t('ADVICE.ACTION.DASHBOARD') }}
                    </button>
                </div>
            </div>

            <div v-else class="advice-register">
                <div class="bookmark-box">
                    <span class="exclamation-mark" aria-hidden="true">!</span>
                    <span>{{ t('ADVICE.REGISTER') }}</span>
                </div>
            </div>

            <hr class="advice-divider hide-xs">

            <div class="advice-checkbox-row">
                <label class="advice-checkbox-label" for="advice-not-again">
                    <input id="advice-not-again" v-model="notAgain" type="checkbox" @change="onChange">
                    <span class="hide-xs">{{ t('ADVICE.LABEL_NOT_AGAIN') }}</span>
                    <span class="hide-gt-xs">{{ t('ADVICE.LABEL_NOT_AGAIN_XS') }}</span>
                </label>
            </div>

            <div class="advice-close-row">
                <button type="button" class="eb-button eb-button-secondary" @click="close">
                    {{ t('ADVICE.ACTION.OK') }}
                </button>
            </div>
        </div>
    </div>
</template>
