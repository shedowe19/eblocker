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
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { useCountdown } from '../../shared/countdown/useCountdown';
import { formatDate } from '../../shared/utils/dates';
import { adviceContextKey } from '../context';
import { determineLicensePhase, determineValidDays } from '../services/reminderUtils';
import ConfirmationDialog from './ConfirmationDialog.vue';

const ctx = inject(adviceContextKey)!;
const t = ctx.i18n.t;

const registrationInfo = ctx.registrationService.getRegistrationInfo();
const validDays = determineValidDays(registrationInfo);
const licensePhase = determineLicensePhase(validDays);
const days = Math.abs(validDays);

const remindWhenAgain = ref<'day' | 'week'>('day');
const doNotShowAgain = ref(true);
const countdownStopped = ref(false);
const showDialog = ref(false);
const dialogInProgress = ref(false);
const iframeContainerLg = ref<HTMLDivElement | null>(null);
const iframeContainerSm = ref<HTMLDivElement | null>(null);
const iframeContainerXs = ref<HTMLDivElement | null>(null);

const context = computed(() => {
    const licenseNotValidAfter = registrationInfo ? registrationInfo.licenseNotValidAfter : undefined;
    return {
        days,
        date: licenseNotValidAfter,
        displayDate: formatDate(
            licenseNotValidAfter,
            t('REMINDER.FORMAT.DATE'),
            ctx.i18n.locale.value
        )
    };
});

const licenseText = computed(() => t('REMINDER.OVERLAY.TEXT.' + licensePhase, { ...context.value }));
const promoUrl = computed(() => t('REMINDER.OVERLAY.URL.PROMO'));
const purchaseUrl = computed(() => t('REMINDER.OVERLAY.URL.PURCHASE'));

let xsDone = false;
let smDone = false;
let lgDone = false;

function close(): void {
    ctx.consoleService.close();
}

const { seconds, start: startCountdown, stop: stopCountdownTimer } = useCountdown(close);

function stopCountdown(): void {
    stopCountdownTimer();
    countdownStopped.value = true;
}

async function saveRemindWhenAgain(): Promise<void> {
    const data = {
        selection: remindWhenAgain.value,
        doNotShowAgain: doNotShowAgain.value
    };
    try {
        await ctx.api.post('/api/advice/reminder', data);
    } catch (error) {
        console.error('Unable to save reminder.');
        throw error;
    }
}

function buttonEnterLicenseKeyClicked(): void {
    window.open('/#/general', '_blank');
}

function buttonBuyLicenseKeyClicked(): void {
    window.open(purchaseUrl.value, '_blank');
}

async function buttonSetRemindAgain(): Promise<void> {
    try {
        await saveRemindWhenAgain();
        ctx.consoleService.close();
    } catch (error) {
        // Error is already logged; keep the dialog open.
    }
}

function changeShowReminder(event: Event): void {
    const checked = (event.target as HTMLInputElement).checked;
    doNotShowAgain.value = checked;
    if (checked) {
        dialogInProgress.value = false;
        showDialog.value = true;
    } else {
        void saveRemindWhenAgain().catch(() => undefined);
    }
}

async function confirmDoNotShowAgain(): Promise<void> {
    dialogInProgress.value = true;
    try {
        await saveRemindWhenAgain();
        showDialog.value = false;
    } catch (error) {
        // Keep the confirmation dialog open on failure, like the old dialog.
    } finally {
        dialogInProgress.value = false;
    }
}

function cancelDoNotShowAgain(): void {
    doNotShowAgain.value = false;
    showDialog.value = false;
    dialogInProgress.value = false;
}

function displayIframe(url: string, screenSize?: 'xs' | 'sm'): void {
    let width: string;
    let height: string;
    let container: HTMLDivElement | null;
    if (screenSize === 'xs') {
        width = '300px';
        height = '240px';
        container = iframeContainerXs.value;
    } else if (screenSize === 'sm') {
        width = '500px';
        height = '281px';
        container = iframeContainerSm.value;
    } else {
        width = '800px';
        height = '450px';
        container = iframeContainerLg.value;
    }

    if (!container || !url) {
        return;
    }
    const iframe = document.createElement('iframe');
    iframe.setAttribute('id', 'eblocker-reminder-iframe');
    iframe.setAttribute('src', url);
    iframe.setAttribute('width', width);
    iframe.setAttribute('height', height);
    iframe.setAttribute('style', 'border:none;');
    iframe.setAttribute('title', 'eBlocker');
    container.appendChild(iframe);
}

function resizeWatcher(): void {
    const url = promoUrl.value;
    if (!url) {
        return;
    }
    if (window.innerWidth < 600 && !xsDone) {
        xsDone = true;
        displayIframe(url, 'xs');
    } else if (window.innerWidth < 960 && !smDone) {
        smDone = true;
        displayIframe(url, 'sm');
    } else if (!lgDone) {
        lgDone = true;
        displayIframe(url);
    }
}

onMounted(() => {
    window.addEventListener('resize', resizeWatcher);
    void saveRemindWhenAgain().catch(() => undefined);
    startCountdown();
    resizeWatcher();
});

onBeforeUnmount(() => {
    window.removeEventListener('resize', resizeWatcher);
    stopCountdownTimer();
});
</script>

<template>
    <div class="advice-parent">
        <div class="reminder-frame">
            <div
                id="eblocker-reminder-iframe-container"
                ref="iframeContainerLg"
                class="reminder-iframe-container"
            ></div>
            <div
                id="eblocker-reminder-iframe-container-sm"
                ref="iframeContainerSm"
                class="reminder-iframe-container"
            ></div>
            <div
                id="eblocker-reminder-iframe-container-xs"
                ref="iframeContainerXs"
                class="reminder-iframe-container"
            ></div>

            <div class="reminder-content">
                <div class="reminder-text">{{ licenseText }}</div>

                <div class="reminder-actions">
                    <button
                        type="button"
                        class="eb-button eb-button-primary"
                        @click="buttonEnterLicenseKeyClicked"
                    >
                        {{ t('REMINDER.OVERLAY.BUTTON.ENTER') }}
                    </button>
                    <button
                        type="button"
                        class="eb-button eb-button-secondary"
                        @click="buttonBuyLicenseKeyClicked"
                    >
                        {{ t('REMINDER.OVERLAY.BUTTON.PURCHASE') }}
                    </button>
                </div>
            </div>

            <hr class="reminder-divider">

            <div v-if="!countdownStopped" class="countdown-box reminder-countdown">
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

            <div class="reminder-when-again">
                <span v-if="!doNotShowAgain" class="when-again-pre">
                    {{ t('REMINDER.OVERLAY.WHEN_AGAIN.PRE') }}
                </span>
                <select
                    v-if="days > 7 && !doNotShowAgain"
                    v-model="remindWhenAgain"
                    class="remind-select"
                    :aria-label="t('REMINDER.OVERLAY.WHEN_AGAIN.PRE') || t('REMINDER.OVERLAY.WHEN_AGAIN.TOMORROW')"
                >
                    <option value="day">{{ t('REMINDER.OVERLAY.WHEN_AGAIN.TOMORROW') }}</option>
                    <option value="week">{{ t('REMINDER.OVERLAY.WHEN_AGAIN.WEEK') }}</option>
                </select>
                <span v-if="days <= 7 && !doNotShowAgain" class="when-again-tomorrow">
                    {{ t('REMINDER.OVERLAY.WHEN_AGAIN.TOMORROW') }}
                </span>
                <span v-if="!doNotShowAgain" class="when-again-post">
                    {{ t('REMINDER.OVERLAY.WHEN_AGAIN.POST') }}
                </span>
                <button
                    type="button"
                    class="eb-button eb-button-secondary reminder-close-button"
                    @click="buttonSetRemindAgain"
                >
                    {{ t('REMINDER.OVERLAY.BUTTON.CLOSE') }}
                </button>
            </div>

            <div v-if="days > 7" class="reminder-checkbox-row">
                <label class="advice-checkbox-label" for="reminder-do-not-show-again">
                    <input
                        id="reminder-do-not-show-again"
                        type="checkbox"
                        :checked="doNotShowAgain"
                        @change="changeShowReminder"
                    >
                    <span>{{ t('REMINDER.DONOTSHOWAGAIN.LABEL_DO_NOT_SHOW') }}</span>
                </label>
            </div>
        </div>

        <ConfirmationDialog
            :open="showDialog"
            title-key="REMINDER.DONOTSHOWAGAIN.WARNING_TITLE"
            text-key="REMINDER.DONOTSHOWAGAIN.WARNING"
            ok-key="REMINDER.DONOTSHOWAGAIN.OK"
            cancel-key="REMINDER.DONOTSHOWAGAIN.CANCEL"
            :in-progress="dialogInProgress"
            @ok="confirmDoNotShowAgain"
            @cancel="cancelDoNotShowAgain"
        />
    </div>
</template>
