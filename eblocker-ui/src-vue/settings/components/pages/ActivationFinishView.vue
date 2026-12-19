<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import SafeRichText from '../SafeRichText.vue';
import WizardFrame from '../WizardFrame.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

const currentStep = ref(0);
const isReminder = ref(false);
const postRegistrationInformation = ref<Record<string, any> | undefined>(undefined);
const isCheckingForUpdates = ref(true);
const updatesAvailable = ref(false);
const updatesStatus = ref<Record<string, any> | undefined>(undefined);
const updateFailReason = ref<string | undefined>(undefined);
let numPolledForUpdateStatus = 0;
let updateStatusInterval: ReturnType<typeof setInterval> | undefined;
const NUM_CHECK_FOR_UPDATES = 4;

const title = computed(() => isReminder.value && postRegistrationInformation.value && postRegistrationInformation.value.TITLE
    ? String(postRegistrationInformation.value.TITLE.TEXT || i18n.t('ADMINCONSOLE.ACTIVATION_FINISH.CARD.TITLE'))
    : i18n.t('ADMINCONSOLE.ACTIVATION_FINISH.CARD.TITLE'));

function stopPolling(): void {
    if (updateStatusInterval !== undefined) {
        clearInterval(updateStatusInterval);
        updateStatusInterval = undefined;
    }
}

function getUpdateStatus(): void {
    ctx.update.getStatus().then((response) => {
        numPolledForUpdateStatus++;
        updatesStatus.value = response.data;
        updatesAvailable.value = response.data ? response.data.updatesAvailable === true : false;
        if ((numPolledForUpdateStatus >= NUM_CHECK_FOR_UPDATES && !(response.data && response.data.checking)) || updatesAvailable.value) {
            isCheckingForUpdates.value = false;
            stopPolling();
        }
    }).catch((response) => {
        ctx.logger.error('Unable to check for update status ', response);
        isCheckingForUpdates.value = false;
        stopPolling();
    });
}

function startPolling(): void {
    numPolledForUpdateStatus = 0;
    stopPolling();
    updateStatusInterval = setInterval(getUpdateStatus, 2000);
}

function nextStep(): void {
    if (currentStep.value + 1 === 1 && postRegistrationInformation.value === undefined) {
        currentStep.value = 2;
    } else {
        currentStep.value++;
    }
}

function finish(): void {
    ctx.router.goToState('auth');
}

function vpnRemindLater(): void {
    if (isReminder.value) {
        finish();
        return;
    }
    ctx.customerInfo.save({ content: postRegistrationInformation.value }).catch(() => undefined);
    nextStep();
}

function doNotRemindAgain(): void {
    ctx.customerInfo.remove().catch(() => undefined);
    if (isReminder.value) {
        finish();
    } else {
        nextStep();
    }
}

async function updateNow(): Promise<void> {
    try {
        await ctx.update.setStatus({ updating: true });
        await ctx.update.getStatus();
        ctx.router.goToState('standby');
    } catch (response: any) {
        updateFailReason.value = typeof response === 'string' ? response : String(response);
        ctx.logger.error('Failed to update ', response);
    }
}

onMounted(() => {
    const param = ctx.router.current.value.params.param as Record<string, any> | undefined;
    if (param && typeof param === 'object') {
        isReminder.value = param.isReminder === true;
        postRegistrationInformation.value = param.postRegistrationInformation || undefined;
    }
    ctx.setup.hasSetupBeenExecuted(false);
    if (!isReminder.value) {
        ctx.update.checkForUpdates().then((response) => {
            ctx.logger.debug('Successfully checked for updates: ', response.data);
            startPolling();
        }).catch((response) => {
            ctx.logger.error('Unable to check for update status ', response);
            isCheckingForUpdates.value = false;
        });
    } else {
        isCheckingForUpdates.value = false;
    }
});

onBeforeUnmount(stopPolling);
</script>

<template>
    <WizardFrame :title="title">
        <div class="settings-wizard-panel">
            <div v-if="currentStep === 0 && !isReminder">
                <h3>{{ i18n.t('ADMINCONSOLE.ACTIVATION_FINISH.FINISH.HEADER') }}</h3>
                <p>{{ i18n.t('ADMINCONSOLE.ACTIVATION_FINISH.FINISH.TEXT1') }}</p>
                <p>{{ i18n.t('ADMINCONSOLE.ACTIVATION_FINISH.FINISH.TEXT2') }}</p>
                <div class="settings-wizard-actions">
                    <button type="button" class="eb-button eb-button-primary" @click="nextStep">
                        {{ i18n.t('ADMINCONSOLE.ACTIVATION_FINISH.ACTION.CONTINUE') }}
                    </button>
                </div>
            </div>

            <div v-else-if="currentStep === 1 || (isReminder && postRegistrationInformation !== undefined)">
                <template v-if="postRegistrationInformation">
                    <p v-for="pKey in ['P1', 'P2', 'P3']" :key="pKey">
                        <template v-if="postRegistrationInformation.TEXT && postRegistrationInformation.TEXT[pKey]">
                            <span>{{ postRegistrationInformation.TEXT[pKey].PRE }}</span>
                            <SafeRichText tag="strong" :text="postRegistrationInformation.TEXT[pKey].EM" />
                            <span>{{ postRegistrationInformation.TEXT[pKey].POST }}</span>
                        </template>
                    </p>
                    <div v-if="postRegistrationInformation.OK && postRegistrationInformation.OK.LINK" class="settings-wizard-actions">
                        <a class="eb-button eb-button-flat" :href="postRegistrationInformation.OK.LINK" target="_blank" rel="noopener noreferrer">
                            {{ postRegistrationInformation.OK.LABEL }}
                        </a>
                    </div>
                    <div class="settings-wizard-actions">
                        <button type="button" class="eb-button eb-button-secondary" @click="doNotRemindAgain">
                            {{ postRegistrationInformation.CANCEL ? postRegistrationInformation.CANCEL.LABEL : i18n.t('ADMINCONSOLE.ACTIVATION_FINISH.ACTION.NO_THANKS') }}
                        </button>
                        <button type="button" class="eb-button eb-button-primary" @click="vpnRemindLater">
                            {{ i18n.t('ADMINCONSOLE.ACTIVATION_FINISH.ACTION.REMIND_ME_LATER') }}
                        </button>
                    </div>
                </template>
            </div>

            <div v-else-if="currentStep === 2 && isCheckingForUpdates && !isReminder" class="settings-checking-updates">
                <span class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                <span>{{ i18n.t('ADMINCONSOLE.ACTIVATION_FINISH.CHECK_UPDATES.LABEL') }}</span>
            </div>

            <div v-else-if="currentStep === 2 && updatesAvailable && !isCheckingForUpdates && !isReminder">
                <h3>{{ i18n.t('ADMINCONSOLE.ACTIVATION_FINISH.FOUND_UPDATES.HEADER') }}</h3>
                <p>{{ i18n.t('ADMINCONSOLE.ACTIVATION_FINISH.FOUND_UPDATES.TEXT1') }}</p>
                <p>{{ i18n.t('ADMINCONSOLE.ACTIVATION_FINISH.FOUND_UPDATES.TEXT2') }}</p>
                <SafeRichText tag="p" :text="i18n.t('ADMINCONSOLE.ACTIVATION_FINISH.FOUND_UPDATES.TEXT3')" />
                <p>{{ i18n.t('ADMINCONSOLE.ACTIVATION_FINISH.FOUND_UPDATES.TEXT4') }}</p>
                <p v-if="updateFailReason !== undefined" class="settings-field-error">
                    {{ i18n.t('ADMINCONSOLE.ACTIVATION_FINISH.FOUND_UPDATES.FAIL') }}{{ updateFailReason }}
                </p>
                <div class="settings-wizard-actions">
                    <button type="button" class="eb-button eb-button-secondary" @click="finish">
                        {{ i18n.t('ADMINCONSOLE.ACTIVATION_FINISH.ACTION.UPDATE_LATER') }}
                    </button>
                    <button type="button" class="eb-button eb-button-primary" @click="updateNow">
                        {{ i18n.t('ADMINCONSOLE.ACTIVATION_FINISH.ACTION.UPDATE_NOW') }}
                    </button>
                </div>
            </div>

            <div v-else-if="currentStep === 2 && !updatesAvailable && !isCheckingForUpdates && !isReminder">
                <h3>{{ i18n.t('ADMINCONSOLE.ACTIVATION_FINISH.DONE.HEADER') }}</h3>
                <p>{{ i18n.t('ADMINCONSOLE.ACTIVATION_FINISH.DONE.TEXT1') }}</p>
                <div class="settings-wizard-actions">
                    <button type="button" class="eb-button eb-button-primary" @click="finish">
                        {{ i18n.t('ADMINCONSOLE.ACTIVATION_FINISH.ACTION.START_USING') }}
                    </button>
                </div>
            </div>
        </div>
    </WizardFrame>
</template>
