<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, reactive, ref } from 'vue';
import { settingsContextKey } from '../../context';
import { openPrintWindow } from '../../utils/print';
import WizardFrame from '../WizardFrame.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const configuration = reactive<Record<string, any>>({});
let stopped = false;
let dhcpTimeout: ReturnType<typeof setTimeout> | undefined;

const currentStep = ref(0);
const intoAutoMode = ref(false);
const intoIndividualMode = ref(false);
const dhcpShouldBeOnRouter = ref(false);
const eblockerDhcpIp = ref('');
const isExecuting = ref(false);
const rebootNecessary = ref(false);
const settingsApplied = ref(false);
const fallbackUrl = typeof window !== 'undefined' ? window.location.href : '';

// automatic execution
const stepTwo = ref(false);
const isWaitingForDhcpLease = ref(true);
const useCheckmarkToConfirmDhcpUp = ref(false);
const isDhcpEnabled = ref(false);
let numCheckDhcpUp = 0;

// individual execution
const individualExecutionStep = ref(0);
const isStillGettingDhcpLeases = ref(true);
const useCheckmarkToConfirmDhcpDown = ref(false);
const isDhcpDisabled = ref(false);
let numCheckDhcpDown = 0;

const autoTabs = computed(() => [
    { labelKey: 'ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.PREPARE.LABEL' },
    { labelKey: 'ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.PROCESS.LABEL' },
    { labelKey: 'ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.EXECUTION.LABEL' }
]);
const individualTabs = computed(() => [
    { labelKey: 'ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.PREPARE.LABEL' },
    { labelKey: 'ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.PROCESS.LABEL' },
    { labelKey: 'ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.SETTINGS.LABEL' },
    { labelKey: 'ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.EXECUTION.LABEL' }
]);
const tabs = computed(() => intoAutoMode.value ? autoTabs.value : individualTabs.value);

function goBack(): void {
    stopped = true;
    if (dhcpTimeout !== undefined) {
        clearTimeout(dhcpTimeout);
        dhcpTimeout = undefined;
    }
    ctx.router.setWorkflowState('network');
    ctx.router.goToState('network');
}

function cancel(): void {
    goBack();
}

function hasDhcpBesidesEblocker(list: string[], eblockerIp: string): boolean {
    return (list || []).filter((entry) => entry !== eblockerIp).length > 0;
}

/* auto dhcp check */
function setManuallyConfirmDhcpEnabled(): void {
    isWaitingForDhcpLease.value = false;
    useCheckmarkToConfirmDhcpUp.value = true;
}

function checkDhcpEnabled(): void {
    if (stopped) {
        return;
    }
    if (numCheckDhcpUp >= 10) {
        ctx.logger.warn('Unable to get DHCP server status, tried ' + numCheckDhcpUp + ' times.');
        setManuallyConfirmDhcpEnabled();
        return;
    }
    numCheckDhcpUp++;
    ctx.network.getDhcpServers().then((response) => {
        if (hasDhcpBesidesEblocker(response.data || [], eblockerDhcpIp.value)) {
            isWaitingForDhcpLease.value = false;
            isDhcpEnabled.value = true;
        } else if (!stopped) {
            isWaitingForDhcpLease.value = true;
            dhcpTimeout = setTimeout(checkDhcpEnabled, 1000);
        }
    }).catch((response) => {
        ctx.logger.error('Unable to get DHCP server status', response);
        setManuallyConfirmDhcpEnabled();
    });
}

function recheckDhcpAuto(): void {
    isWaitingForDhcpLease.value = true;
    useCheckmarkToConfirmDhcpUp.value = false;
    isDhcpEnabled.value = false;
    numCheckDhcpUp = 0;
    checkDhcpEnabled();
}

/* individual dhcp check */
function setManuallyConfirmDhcpDisabled(): void {
    isDhcpDisabled.value = false;
    isStillGettingDhcpLeases.value = false;
    useCheckmarkToConfirmDhcpDown.value = true;
}

function checkDhcpDisabled(): void {
    if (stopped) {
        return;
    }
    if (numCheckDhcpDown >= 1) {
        ctx.logger.warn('Unable to get DHCP server status, tried ' + numCheckDhcpDown + ' times.');
        setManuallyConfirmDhcpDisabled();
        return;
    }
    numCheckDhcpDown++;
    ctx.network.getDhcpServers().then((response) => {
        if (!hasDhcpBesidesEblocker(response.data || [], eblockerDhcpIp.value)) {
            isStillGettingDhcpLeases.value = false;
            isDhcpDisabled.value = true;
        } else if (!stopped) {
            isStillGettingDhcpLeases.value = true;
            dhcpTimeout = setTimeout(checkDhcpDisabled, 1000);
        }
    }).catch((response) => {
        ctx.logger.error('Unable to get DHCP server status', response);
        setManuallyConfirmDhcpDisabled();
    });
}

function recheckDhcpIndividual(): void {
    numCheckDhcpDown = 0;
    isStillGettingDhcpLeases.value = true;
    useCheckmarkToConfirmDhcpDown.value = false;
    isDhcpDisabled.value = false;
    checkDhcpDisabled();
}

function setIndividualExecutionStep(step: number): void {
    individualExecutionStep.value = step;
    if (step === 1) {
        recheckDhcpIndividual();
    }
}

function nextStep(): void {
    currentStep.value++;
    if (intoAutoMode.value && currentStep.value === 2) {
        recheckDhcpAuto();
    }
}

function onSelect(): void {
    stepTwo.value = false;
}

function gotToStepTwo(): void {
    stepTwo.value = true;
}

function doExecute(): Promise<void> {
    isExecuting.value = true;
    return ctx.network.setNetworkConfig(configuration).then((response) => {
        Object.assign(configuration, response.data || {});
        rebootNecessary.value = configuration.rebootNecessary === true;
        settingsApplied.value = true;
    }).catch((response) => {
        ctx.notifications.error('ADMINCONSOLE.SERVICE.NETWORK.NOTIFICATION.ERROR.UPLOAD_CONFIG', response);
    }).finally(() => {
        isExecuting.value = false;
    });
}

function executeAutomaticMode(): void {
    ctx.router.isWorkflowStatePersistent(true);
    ctx.router.setWorkflowState('networkassistent');
    doExecute();
}

function reboot(origin: string): void {
    ctx.system.reboot().then(() => {
        ctx.router.goToState('standby', { origin });
    }).catch((response) => {
        ctx.notifications.error('ADMINCONSOLE.SERVICE.SYSTEM.NOTIFICATION.ERROR_REBOOT', response);
    });
}

function executeForIndividualSettings(): void {
    configuration.dhcp = true;
    doExecute().then(() => {
        if (!rebootNecessary.value) {
            nextIndividualExecutionStep();
        }
    });
}

function rebootForIndividualSettings(): void {
    const workflowParam = {
        configuration: JSON.parse(JSON.stringify(configuration)),
        individualExecutionStep: individualExecutionStep.value + 1,
        currentStep: currentStep.value
    };
    ctx.router.isWorkflowStatePersistent(true);
    ctx.router.setWorkflowState('networkassistent', workflowParam);
    reboot('networkassistent');
}

function nextIndividualExecutionStep(): void {
    setIndividualExecutionStep(individualExecutionStep.value + 1);
}

function finish(): void {
    goBack();
}

function openPrintView(): void {
    openPrintWindow(i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.SETTINGS.PRINT.PRINTVIEW_TITLE'), [
        {
            paragraphs: [i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.SETTINGS.PRINT.FALLBACK_URL_PRE') + ' ' + fallbackUrl]
        },
        {
            heading: i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.SETTINGS.PRINT.PROCESS_STEPS'),
            table: {
                headers: [
                    i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.SETTINGS.PRINT.COL_KEYS'),
                    i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.SETTINGS.PRINT.COL_EBLOCKER'),
                    i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.SETTINGS.PRINT.COL_OTHER')
                ],
                rows: [
                    [i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.SETTINGS.PRINT.KEY_IPADDRESS'), String(configuration.ipAddress || ''), ''],
                    [i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.SETTINGS.PRINT.KEY_NETMASK'), String(configuration.networkMask || ''), String(configuration.networkMask || '')],
                    [i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.SETTINGS.PRINT.KEY_GATEWAY'), String(configuration.ipAddress || ''), String(configuration.gateway || '')],
                    [i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.SETTINGS.PRINT.KEY_DNS'), String(configuration.ipAddress || ''), String(configuration.gateway || '')]
                ]
            }
        }
    ]);
}

onMounted(() => {
    const param = ctx.router.current.value.params.param as Record<string, any> | undefined;
    if (param && param.configuration && typeof param.configuration === 'object') {
        Object.assign(configuration, JSON.parse(JSON.stringify(param.configuration)));
        dhcpShouldBeOnRouter.value = configuration.dhcp !== true;
        intoAutoMode.value = configuration.automatic === true && configuration.expertMode !== true;
        intoIndividualMode.value = configuration.automatic !== true && configuration.expertMode !== true;
        eblockerDhcpIp.value = configuration.ipAddress || '';
        if (param.individualExecutionStep !== undefined) {
            setIndividualExecutionStep(Number(param.individualExecutionStep));
            currentStep.value = Number(param.currentStep || 0);
            if (intoAutoMode.value) {
                stepTwo.value = true;
            }
        } else if (intoAutoMode.value) {
            stepTwo.value = false;
            setIndividualExecutionStep(0);
        } else {
            setIndividualExecutionStep(0);
        }
    }
    if (!param || !param.configuration || configuration.expertMode) {
        ctx.logger.error('Cannot open network wizard without configuration object.');
        goBack();
    }
});

onBeforeUnmount(() => {
    stopped = true;
    if (dhcpTimeout !== undefined) {
        clearTimeout(dhcpTimeout);
    }
});
</script>

<template>
    <WizardFrame :title="i18n.t('ADMINCONSOLE.NETWORK_WIZARD.CARD.TITLE')">
        <div class="settings-wizard-panel">
            <div class="settings-dialog-tabs" role="tablist">
                <button v-for="(tab, index) in tabs" :key="index" type="button" role="tab"
                        class="settings-dialog-tab" :class="{ active: currentStep === index }"
                        :aria-selected="currentStep === index" @click="currentStep = index">
                    {{ i18n.t(tab.labelKey) }}
                </button>
            </div>

            <!-- AUTO MODE -->
            <template v-if="intoAutoMode">
                <div v-if="currentStep === 0" class="settings-wizard-tab-body">
                    <p>{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.PREPARE.TEXT1') }}</p>
                    <p>{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.PREPARE.DHCP_ON') }}</p>
                    <p>
                        {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.PREPARE.TEXT2_PRE') }}
                        <a class="settings-orange-link" :href="i18n.t('ADMINCONSOLE.NETWORK_WIZARD.KNOWLEDGE_DB_URL')" target="_blank" rel="noopener noreferrer">
                            {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.PREPARE.TEXT2_LINK') }}
                        </a>
                    </p>
                    <p class="settings-warning-text">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.PREPARE.WARN') }}</p>
                    <div class="settings-wizard-actions">
                        <button type="button" class="eb-button eb-button-secondary" @click="cancel">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.CANCEL') }}</button>
                        <button type="button" class="eb-button eb-button-primary" @click="nextStep">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.CONTINUE') }}</button>
                    </div>
                </div>
                <div v-else-if="currentStep === 1" class="settings-wizard-tab-body">
                    <p>{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.PROCESS.TEXT1') }}</p>
                    <ol>
                        <li>{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.PROCESS.STEP1') }}</li>
                        <li>{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.PROCESS.STEP2') }}</li>
                        <li>{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.PROCESS.STEP3') }}</li>
                    </ol>
                    <div class="settings-wizard-actions">
                        <button type="button" class="eb-button eb-button-secondary" @click="cancel">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.CANCEL') }}</button>
                        <button type="button" class="eb-button eb-button-primary" @click="nextStep">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.CONTINUE') }}</button>
                    </div>
                </div>
                <div v-else class="settings-wizard-tab-body">
                    <template v-if="!stepTwo">
                        <div v-if="!dhcpShouldBeOnRouter && (isWaitingForDhcpLease || useCheckmarkToConfirmDhcpUp)">
                            <h4>{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.EXECUTION.STEP1_HEADER') }}</h4>
                            <p>
                                {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.EXECUTION.STEP1_TEXT_1_PRE') }}
                                <a class="settings-orange-link" :href="i18n.t('ADMINCONSOLE.NETWORK_WIZARD.KNOWLEDGE_DB_URL')" target="_blank" rel="noopener noreferrer">
                                    {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.EXECUTION.STEP1_TEXT2_LINK') }}
                                </a>
                            </p>
                        </div>
                        <div v-if="dhcpShouldBeOnRouter && isWaitingForDhcpLease && !useCheckmarkToConfirmDhcpUp">
                            <h4>{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.EXECUTION.STEP1_HEADER_DHCP_ON') }}</h4>
                            <p>{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.EXECUTION.STEP1_TEXT_DHCP_ON') }}</p>
                        </div>
                        <p v-if="!dhcpShouldBeOnRouter">
                            {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.EXECUTION.STEP1_ADDRESS_LABEL') }}
                            <a :href="'http://' + configuration.gateway + '/'" target="_blank" rel="noopener noreferrer">http://{{ configuration.gateway }}/</a>
                        </p>
                        <p v-if="isWaitingForDhcpLease" class="settings-info-text">
                            <span class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                            {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.EXECUTION.STEP1_LABEL_WAIT_DHCP') }}
                        </p>
                        <p v-if="!isWaitingForDhcpLease && !useCheckmarkToConfirmDhcpUp">
                            {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.EXECUTION.STEP1_TEXT_DHCP_FOUND') }}
                        </p>
                        <template v-if="!isWaitingForDhcpLease && useCheckmarkToConfirmDhcpUp">
                            <p class="settings-warning-text">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.EXECUTION.STEP1_TEXT_DHCP_FAIL') }}</p>
                            <button type="button" class="eb-button eb-button-secondary" @click="recheckDhcpAuto">
                                {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.RETRY_DHCP') }}
                            </button>
                            <label class="settings-checkbox">
                                <input v-model="isDhcpEnabled" type="checkbox">
                                <span>{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.EXECUTION.STEP1_CHECKBOX_LABEL') }}</span>
                            </label>
                        </template>
                        <div class="settings-wizard-actions">
                            <button type="button" class="eb-button eb-button-secondary" @click="cancel">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.CANCEL') }}</button>
                            <button type="button" class="eb-button eb-button-primary" :disabled="!isDhcpEnabled" @click="gotToStepTwo">
                                {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.CONTINUE') }}
                            </button>
                        </div>
                    </template>
                    <template v-else>
                        <h4>{{ i18n.t(stepTwo && dhcpShouldBeOnRouter
                            ? 'ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.EXECUTION.STEP2_HEADER_DHCP_DONE'
                            : 'ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.EXECUTION.STEP2_HEADER') }}</h4>
                        <p v-if="!settingsApplied">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.EXECUTION.STEP2_TEXT_EXECUTE') }}</p>
                        <p v-if="settingsApplied && !rebootNecessary">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.EXECUTION.STEP1_TEXT_OK') }}</p>
                        <p v-if="settingsApplied && rebootNecessary">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.EXECUTION.STEP1_TEXT_REBOOT') }}</p>
                        <p v-if="isExecuting" class="settings-info-text">
                            <span class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                            {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.AUTO.TAB.EXECUTION.STEP2_LABEL_EXECUTE_WAIT') }}
                        </p>
                        <div class="settings-wizard-actions">
                            <button v-if="!rebootNecessary" type="button" class="eb-button eb-button-secondary" :disabled="isExecuting" @click="cancel">
                                {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.CANCEL') }}
                            </button>
                            <button v-if="!settingsApplied" type="button" class="eb-button eb-button-primary" :disabled="isExecuting" @click="executeAutomaticMode">
                                {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.EXECUTE') }}
                            </button>
                            <button v-if="settingsApplied && rebootNecessary" type="button" class="eb-button eb-button-primary" @click="reboot('')">
                                {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.REBOOT') }}
                            </button>
                            <button v-if="settingsApplied && !rebootNecessary" type="button" class="eb-button eb-button-primary" @click="goBack">
                                {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.OK') }}
                            </button>
                        </div>
                    </template>
                </div>
            </template>

            <!-- INDIVIDUAL MODE -->
            <template v-else>
                <div v-if="currentStep === 0" class="settings-wizard-tab-body">
                    <p>{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.PREPARE.TEXT1') }}</p>
                    <p>
                        {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.PREPARE.TEXT2_PRE') }}
                        <a class="settings-orange-link" :href="i18n.t('ADMINCONSOLE.NETWORK_WIZARD.KNOWLEDGE_DB_URL')" target="_blank" rel="noopener noreferrer">
                            {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.PREPARE.TEXT2_LINK') }}
                        </a>
                    </p>
                    <p class="settings-warning-text">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.PREPARE.WARN') }}</p>
                    <div class="settings-wizard-actions">
                        <button type="button" class="eb-button eb-button-secondary" @click="cancel">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.CANCEL') }}</button>
                        <button type="button" class="eb-button eb-button-primary" @click="nextStep">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.CONTINUE') }}</button>
                    </div>
                </div>
                <div v-else-if="currentStep === 1" class="settings-wizard-tab-body">
                    <p>{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.PROCESS.TEXT1') }}</p>
                    <ol>
                        <li>{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.PROCESS.STEP1') }}</li>
                        <li>{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.PROCESS.STEP2') }}</li>
                        <li>{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.PROCESS.STEP3') }}</li>
                    </ol>
                    <div class="settings-wizard-actions">
                        <button type="button" class="eb-button eb-button-secondary" @click="cancel">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.CANCEL') }}</button>
                        <button type="button" class="eb-button eb-button-primary" @click="nextStep">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.CONTINUE') }}</button>
                    </div>
                </div>
                <div v-else-if="currentStep === 2" class="settings-wizard-tab-body">
                    <p>{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.SETTINGS.TEXT1') }}</p>
                    <div class="settings-definition-grid">
                        <div class="settings-label-value"><span class="settings-label">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.SETTINGS.PRINT.KEY_IPADDRESS') }}</span><span class="settings-value">{{ configuration.ipAddress }}</span></div>
                        <div class="settings-label-value"><span class="settings-label">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.SETTINGS.PRINT.KEY_NETMASK') }}</span><span class="settings-value">{{ configuration.networkMask }}</span></div>
                        <div class="settings-label-value"><span class="settings-label">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.SETTINGS.PRINT.KEY_GATEWAY') }}</span><span class="settings-value">{{ configuration.gateway }}</span></div>
                    </div>
                    <div class="settings-wizard-actions">
                        <button type="button" class="eb-button eb-button-secondary" @click="cancel">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.CANCEL') }}</button>
                        <button type="button" class="eb-button eb-button-secondary" @click="openPrintView">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.PRINT_SETTINGS') }}</button>
                        <button type="button" class="eb-button eb-button-primary" @click="nextStep">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.CONTINUE') }}</button>
                    </div>
                </div>
                <div v-else class="settings-wizard-tab-body">
                    <template v-if="individualExecutionStep === 0">
                        <h4>{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.EXECUTION.STEP1_HEADER') }}</h4>
                        <p v-if="!settingsApplied">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.EXECUTION.STEP1_TEXT_EXECUTE') }}</p>
                        <p v-if="settingsApplied && rebootNecessary">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.EXECUTION.STEP1_TEXT_REBOOT') }}</p>
                        <p>
                            <strong>{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.EXECUTION.STEP1_WARN_PRE') }}</strong>
                            {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.EXECUTION.STEP1_WARN_TEXT') }}
                        </p>
                        <p v-if="isExecuting" class="settings-info-text">
                            <span class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                            {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.EXECUTION.STEP1_LABEL_EXECUTE_WAIT') }}
                        </p>
                        <div class="settings-wizard-actions">
                            <button v-if="!settingsApplied && !rebootNecessary" type="button" class="eb-button eb-button-secondary" :disabled="isExecuting" @click="cancel">
                                {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.CANCEL') }}
                            </button>
                            <button v-if="!settingsApplied" type="button" class="eb-button eb-button-primary" :disabled="isExecuting" @click="executeForIndividualSettings">
                                {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.EXECUTE') }}
                            </button>
                            <button v-if="settingsApplied && !rebootNecessary" type="button" class="eb-button eb-button-primary" @click="cancel">
                                {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.OK') }}
                            </button>
                            <button v-if="settingsApplied && rebootNecessary" type="button" class="eb-button eb-button-primary" @click="rebootForIndividualSettings">
                                {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.REBOOT') }}
                            </button>
                        </div>
                    </template>
                    <template v-else-if="individualExecutionStep === 1">
                        <h4>{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.EXECUTION.STEP2_HEADER') }}</h4>
                        <p>{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.EXECUTION.STEP2_TEXT1') }}</p>
                        <p>
                            {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.EXECUTION.STEP2_TEXT2_PRE') }}
                            <a class="settings-orange-link" :href="i18n.t('ADMINCONSOLE.NETWORK_WIZARD.KNOWLEDGE_DB_URL')" target="_blank" rel="noopener noreferrer">
                                {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.EXECUTION.STEP2_TEXT2_LINK') }}
                            </a>
                        </p>
                        <p>
                            {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.EXECUTION.STEP2_ADDRESS_LABEL') }}
                            <a :href="'http://' + configuration.gateway + '/'" target="_blank" rel="noopener noreferrer">http://{{ configuration.gateway }}/</a>
                        </p>
                        <p v-if="isStillGettingDhcpLeases && !useCheckmarkToConfirmDhcpDown" class="settings-info-text">
                            <span class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                            {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.EXECUTION.STEP2_LABEL_WAIT_DHCP') }}
                        </p>
                        <template v-if="!isStillGettingDhcpLeases && useCheckmarkToConfirmDhcpDown">
                            <p class="settings-warning-text">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.EXECUTION.STEP2_LABEL_FAIL_DHCP') }}</p>
                            <button type="button" class="eb-button eb-button-secondary" @click="recheckDhcpIndividual">
                                {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.RETRY_DHCP') }}
                            </button>
                            <label class="settings-checkbox">
                                <input v-model="isDhcpDisabled" type="checkbox">
                                <span>{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.EXECUTION.STEP2_CHECKBOX_LABEL') }}</span>
                            </label>
                        </template>
                        <div class="settings-wizard-actions">
                            <button type="button" class="eb-button eb-button-secondary" @click="cancel">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.CANCEL') }}</button>
                            <button type="button" class="eb-button eb-button-primary" :disabled="!isDhcpDisabled" @click="nextIndividualExecutionStep">
                                {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.CONTINUE') }}
                            </button>
                        </div>
                    </template>
                    <template v-else>
                        <h4>{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.EXECUTION.STEP3_HEADER') }}</h4>
                        <p>{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.EXECUTION.STEP3_TEXT1') }}</p>
                        <p>{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.EXECUTION.STEP3_TEXT2') }}</p>
                        <p>
                            <strong>{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.EXECUTION.STEP3_WARN_PRE') }}</strong>
                            {{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.INDIVIDUAL.TAB.EXECUTION.STEP3_WARN_TEXT') }}
                        </p>
                        <div class="settings-wizard-actions">
                            <button type="button" class="eb-button eb-button-primary" @click="finish">{{ i18n.t('ADMINCONSOLE.NETWORK_WIZARD.ACTION.OK') }}</button>
                        </div>
                    </template>
                </div>
            </template>
        </div>
    </WizardFrame>
</template>
