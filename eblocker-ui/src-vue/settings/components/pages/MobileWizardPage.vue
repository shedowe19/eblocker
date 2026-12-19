<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, reactive, ref } from 'vue';
import { settingsContextKey } from '../../context';
import type { VpnHomeStatus } from '../../types';
import SafeRichText from '../SafeRichText.vue';
import WizardFrame from '../WizardFrame.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const vpnHomeStatus = reactive<VpnHomeStatus>({
    portForwardingMode: 'AUTO',
    externalAddressType: 'EBLOCKER_DYN_DNS',
    mappedPort: 1194,
    isRunning: false,
    host: ''
});
const currentStep = ref(1);
const maxSteps = 7;
const minPort = 1;
const maxPort = 65535;
const accessType = ref('EBLOCKER_DYN_DNS');
const portMappingType = ref('AUTO');
const portMapping = ref(1194);
const accessShowMore = ref(false);
const choosePortMappingShowMore = ref(false);
const ebDynConnectionConfirmed = ref(false);
const manuallyMappedPortsConfirm = ref(false);
const portsAreMapped = ref(false);
const portsMappingError = ref(false);
const isMappingPorts = ref(false);
const isSavingConfig = ref(false);
const testConnectionShowMore = ref(false);
const isTestingConnection = ref(false);
const connectionOk = ref(false);
const connectionError = ref(false);
const isTestingHostname = ref(false);
const hostnameOk = ref(false);
const hostnameError = ref(false);
const isLaunching = ref(false);
const isLaunchError = ref(false);
const isLaunchSuccess = ref(false);
const error = ref('');

const eblockerMobilePortConfig = '1194';
const accessible = computed(() => accessType.value === 'FIXED_IP' ? 'FIXED' : accessType.value === 'DYN_DNS' ? 'DYN_DNS' : 'EB_DYN_DNS');

function applyStatus(data: VpnHomeStatus | undefined): void {
    if (!data) {
        return;
    }
    Object.assign(vpnHomeStatus, data);
    vpnHomeStatus.portForwardingMode = vpnHomeStatus.portForwardingMode || 'AUTO';
    vpnHomeStatus.externalAddressType = vpnHomeStatus.externalAddressType || 'EBLOCKER_DYN_DNS';
    vpnHomeStatus.mappedPort = typeof vpnHomeStatus.mappedPort === 'number' ? vpnHomeStatus.mappedPort : 1194;
    accessType.value = vpnHomeStatus.externalAddressType as string;
    portMappingType.value = vpnHomeStatus.portForwardingMode as string;
    portMapping.value = vpnHomeStatus.mappedPort as number;
}

function setVpnStatus(status: VpnHomeStatus): Promise<unknown> {
    return ctx.vpnHome.setStatus(status);
}

function goBack(): void {
    ctx.vpnHome.stopAllTests();
    ctx.router.goToState('mobile');
}

function nextStep(): void {
    if (currentStep.value < maxSteps) {
        currentStep.value++;
    }
}

function prevStep(): void {
    if (currentStep.value > 1) {
        currentStep.value--;
    }
}

function validateStatus(status: VpnHomeStatus): string[] {
    const errors: string[] = [];
    if (typeof status.host !== 'string' || status.host === '') {
        errors.push('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_SET_IP.ERROR.HOST_REQUIRED');
    }
    if (typeof status.mappedPort !== 'number' || isNaN(status.mappedPort)) {
        errors.push('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_DO_PORT_MAPPING.ERROR.PORT_REQUIRED');
        errors.push('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_DO_PORT_MAPPING.ERROR.PORT_NUMBER');
    } else if (status.mappedPort > maxPort) {
        errors.push('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_DO_PORT_MAPPING.ERROR.PORT_TOO_LARGE');
    } else if (status.mappedPort < minPort) {
        errors.push('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_DO_PORT_MAPPING.ERROR.PORT_TOO_SMALL');
    }
    return errors;
}

function openSaveWizardDialog(): void {
    ctx.dialogService.openMobileSaveConfirm({
        close: goBack,
        save: setVpnStatus,
        subject: vpnHomeStatus,
        validateSubject: validateStatus
    }).catch(() => undefined);
}

function openCloseWizardDialog(): void {
    ctx.dialogService.confirm({
        titleKey: 'ADMINCONSOLE.DIALOG.MOBILE_CLOSE_CONFIRM.TITLE',
        textKey: 'ADMINCONSOLE.DIALOG.MOBILE_CLOSE_CONFIRM.TEXT',
        okKey: 'ADMINCONSOLE.DIALOG.MOBILE_CLOSE_CONFIRM.ACTION.OK',
        cancelKey: 'ADMINCONSOLE.DIALOG.MOBILE_CLOSE_CONFIRM.ACTION.CANCEL'
    }).then(() => goBack()).catch(() => undefined);
}

function accessTypeChange(): void {
    vpnHomeStatus.externalAddressType = accessType.value;
    vpnHomeStatus.host = '';
    ebDynConnectionConfirmed.value = false;
}

function accessToggleShowMore(): void {
    accessShowMore.value = !accessShowMore.value;
}

function changeHost(): void {
    if (!vpnHomeStatus.host || String(vpnHomeStatus.host).trim() === '') {
        return;
    }
    if (accessType.value === 'EBLOCKER_DYN_DNS' && !ebDynConnectionConfirmed.value) {
        return;
    }
    nextStep();
}

function choosePortMappingToggleShowMore(): void {
    choosePortMappingShowMore.value = !choosePortMappingShowMore.value;
}

function portMappingTypeChange(): void {
    vpnHomeStatus.portForwardingMode = portMappingType.value;
}

function onChangePort(): void {
    manuallyMappedPortsConfirm.value = false;
    portsAreMapped.value = false;
    portsMappingError.value = false;
    connectionOk.value = false;
    connectionError.value = false;
    vpnHomeStatus.mappedPort = Number(portMapping.value);
}

function isPortValid(): boolean {
    const port = Number(portMapping.value);
    return Number.isInteger(port) && port >= minPort && port <= maxPort;
}

function mapPortsNow(): void {
    isMappingPorts.value = true;
    portsAreMapped.value = false;
    portsMappingError.value = false;
    ctx.upnp.mapVpnPorts(Number(portMapping.value)).then(() => {
        ctx.notifications.info('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_DO_PORT_MAPPING.NOTIFICATION.PORT_MAPPING_SUCCESS');
        portsAreMapped.value = true;
        portsMappingError.value = false;
    }).catch((response) => {
        ctx.logger.error('unable to set port forwarding', response);
        portsMappingError.value = true;
        ctx.notifications.error('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_DO_PORT_MAPPING.NOTIFICATION.PORT_MAPPING_ERROR', response);
    }).finally(() => {
        isMappingPorts.value = false;
    });
}

function canContinuePortMapping(): boolean {
    if (!isPortValid()) {
        return false;
    }
    if (portMappingType.value === 'AUTO') {
        return portsAreMapped.value;
    }
    return manuallyMappedPortsConfirm.value;
}

function saveVpnStatusAndContinue(): void {
    if (!canContinuePortMapping()) {
        error.value = i18n.t(!isPortValid()
            ? 'ADMINCONSOLE.VPN_HOME_WIZARD.STEP_DO_PORT_MAPPING.ERROR.PORT_IN_BETWEEN'
            : 'ADMINCONSOLE.DIALOG.MOBILE_SAVE_CONFIRM.TEXT', { min: minPort, max: maxPort });
        return;
    }
    error.value = '';
    isSavingConfig.value = true;
    vpnHomeStatus.mappedPort = Number(portMapping.value);
    setVpnStatus(vpnHomeStatus).then(() => {
        nextStep();
    }).catch(() => undefined).finally(() => {
        isSavingConfig.value = false;
    });
}

function testConnectionToggleShowMore(): void {
    testConnectionShowMore.value = !testConnectionShowMore.value;
}

function resetConnectionTestVars(): void {
    connectionOk.value = false;
    connectionError.value = false;
}

function testConnection(): void {
    resetConnectionTestVars();
    isTestingConnection.value = true;
    ctx.vpnHome.doConnectionTest().then(() => {
        ctx.notifications.info('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_CONNECTION_TEST.NOTIFICATION.TEST_SUCCESS');
        connectionOk.value = true;
        connectionError.value = false;
    }).catch((response) => {
        if (!response || response.customReason !== 'CANCELED') {
            const errorDetails = ctx.vpnHome.getConnectionTestResult(response);
            ctx.notifications.error('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_CONNECTION_TEST.NOTIFICATION.TEST_ERROR', errorDetails);
            connectionOk.value = false;
            connectionError.value = true;
        }
    }).finally(() => {
        isTestingConnection.value = false;
    });
}

function cancelTestConnection(): void {
    resetConnectionTestVars();
    isTestingConnection.value = false;
    ctx.vpnHome.cancelConnectionTest();
}

function testHostname(): void {
    isTestingHostname.value = true;
    ctx.vpnHome.doHostnameTest().then(() => {
        ctx.notifications.info('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_CONNECTION_TEST.NOTIFICATION.TEST_HOSTNAME_SUCCESS');
        hostnameOk.value = true;
        hostnameError.value = false;
    }).catch((technicalReason) => {
        if (!technicalReason || technicalReason.customReason !== 'CANCELED') {
            if (technicalReason) {
                ctx.notifications.error('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_CONNECTION_TEST.NOTIFICATION.TEST_HOSTNAME_ERROR');
            } else {
                ctx.notifications.error('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_CONNECTION_TEST.NOTIFICATION.TEST_HOSTNAME_FAILURE');
            }
            hostnameOk.value = false;
            hostnameError.value = true;
        }
    }).finally(() => {
        isTestingHostname.value = false;
    });
}

function cancelTestHostname(): void {
    isTestingHostname.value = false;
    hostnameOk.value = false;
    hostnameError.value = false;
    ctx.vpnHome.cancelHostNameTest();
}

function launchVpnServer(): void {
    nextStep();
    isLaunching.value = true;
    vpnHomeStatus.isRunning = true;
    setVpnStatus(vpnHomeStatus).then(() => {
        isLaunchSuccess.value = true;
    }).catch(() => {
        isLaunchError.value = !isLaunchSuccess.value;
    }).finally(() => {
        isLaunching.value = false;
    });
}

onMounted(async () => {
    try {
        const response = await ctx.vpnHome.loadStatus();
        applyStatus(response.data);
    } catch (e) {
        // defaults
    }
    // stop server while configuring
    vpnHomeStatus.isRunning = false;
    setVpnStatus(vpnHomeStatus).catch(() => undefined);
});

onBeforeUnmount(() => {
    ctx.vpnHome.stopAllTests();
});
</script>

<template>
    <WizardFrame :title="i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.CARD.TITLE')">
        <div class="settings-wizard-panel">
            <div v-if="currentStep === 1" class="settings-wizard-tab-body">
                <h3>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_WELCOME.HEADER') }}</h3>
                <p>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_WELCOME.TEXT1') }}</p>
                <p>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_WELCOME.TEXT2') }}</p>
                <div class="settings-wizard-actions">
                    <button type="button" class="eb-button eb-button-secondary" @click="openCloseWizardDialog">
                        {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.CANCEL') }}
                    </button>
                    <button type="button" class="eb-button eb-button-primary" @click="nextStep">
                        {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.NEXT') }}
                    </button>
                </div>
            </div>

            <div v-else-if="currentStep === 2" class="settings-wizard-tab-body">
                <h3>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_ACCESS.HEADER') }}</h3>
                <p>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_ACCESS.TEXT1') }}</p>
                <button type="button" class="settings-link-button" @click="accessToggleShowMore">
                    {{ i18n.t(accessShowMore ? 'ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.LESS' : 'ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.MORE') }}
                </button>
                <template v-if="accessShowMore">
                    <p>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_ACCESS.MORE1') }}</p>
                    <p>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_ACCESS.MORE2') }}</p>
                    <p>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_ACCESS.MORE3') }}</p>
                    <p>
                        <a class="settings-orange-link" :href="i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_ACCESS.MORE_LINK_DYN_URL')" target="_blank" rel="noopener noreferrer">
                            {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_ACCESS.MORE_LINK_DYN_LABEL') }}
                        </a>
                    </p>
                </template>
                <div class="settings-field">
                    <label class="settings-radio-single">
                        <input v-model="accessType" type="radio" value="EBLOCKER_DYN_DNS" @change="accessTypeChange">
                        <span>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_ACCESS.OPTION.EBLOCKER_DYN') }} <em>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_ACCESS.OPTION.RECOMMENDED') }}</em></span>
                    </label>
                    <label class="settings-radio-single">
                        <input v-model="accessType" type="radio" value="DYN_DNS" @change="accessTypeChange">
                        <span>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_ACCESS.OPTION.DYN_DNS') }}</span>
                    </label>
                    <label class="settings-radio-single">
                        <input v-model="accessType" type="radio" value="FIXED_IP" @change="accessTypeChange">
                        <span>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_ACCESS.OPTION.FIXED_IP') }}</span>
                    </label>
                </div>
                <div class="settings-wizard-actions">
                    <button type="button" class="eb-button eb-button-secondary" @click="openCloseWizardDialog">
                        {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.CANCEL') }}
                    </button>
                    <button type="button" class="eb-button eb-button-secondary" @click="prevStep">
                        {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.PREV') }}
                    </button>
                    <button type="button" class="eb-button eb-button-primary" @click="nextStep">
                        {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.NEXT') }}
                    </button>
                </div>
            </div>

            <div v-else-if="currentStep === 3" class="settings-wizard-tab-body">
                <h3>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_SET_IP.' + accessible + '.HEADER') }}</h3>
                <template v-if="accessType === 'EBLOCKER_DYN_DNS'">
                    <SafeRichText tag="p" :text="i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_SET_IP.EB_DYN_DNS.TEXT1')" />
                    <p>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_SET_IP.EB_DYN_DNS.TEXT2') }}</p>
                    <p>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_SET_IP.EB_DYN_DNS.TEXT3') }}</p>
                    <label class="settings-checkbox">
                        <input v-model="ebDynConnectionConfirmed" type="checkbox">
                        <span>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_SET_IP.EB_DYN_DNS.TEXT_CONFIRM') }}</span>
                    </label>
                </template>
                <label v-if="accessType !== 'EBLOCKER_DYN_DNS'" class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_SET_IP.' + accessible + '.HOST_LABEL') }}</span>
                    <input v-model="vpnHomeStatus.host" class="settings-input" type="text" maxlength="255" @input="vpnHomeStatus.host = String(vpnHomeStatus.host || '').trim()">
                </label>
                <p v-if="!(vpnHomeStatus.host && String(vpnHomeStatus.host).trim() !== '')" class="settings-field-error">
                    {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_SET_IP.ERROR.HOST_REQUIRED') }}
                </p>
                <div class="settings-wizard-actions">
                    <button type="button" class="eb-button eb-button-secondary" @click="openCloseWizardDialog">
                        {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.CANCEL') }}
                    </button>
                    <button type="button" class="eb-button eb-button-secondary" @click="prevStep">
                        {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.PREV') }}
                    </button>
                    <button type="button" class="eb-button eb-button-primary"
                            :disabled="!(vpnHomeStatus.host && String(vpnHomeStatus.host).trim() !== '') || (accessType === 'EBLOCKER_DYN_DNS' && !ebDynConnectionConfirmed)"
                            @click="changeHost">
                        {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.NEXT') }}
                    </button>
                </div>
            </div>

            <div v-else-if="currentStep === 4" class="settings-wizard-tab-body">
                <h3>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_CHOOSE_PORT_MAPPING.HEADER') }}</h3>
                <p>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_CHOOSE_PORT_MAPPING.TEXT1') }}</p>
                <button type="button" class="settings-link-button" @click="choosePortMappingToggleShowMore">
                    {{ i18n.t(choosePortMappingShowMore ? 'ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.LESS' : 'ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.MORE') }}
                </button>
                <template v-if="choosePortMappingShowMore">
                    <p>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_CHOOSE_PORT_MAPPING.MORE1') }}</p>
                    <p>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_CHOOSE_PORT_MAPPING.MORE2') }}</p>
                    <p>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_CHOOSE_PORT_MAPPING.MORE3') }}</p>
                </template>
                <div class="settings-field">
                    <label class="settings-radio-single">
                        <input v-model="portMappingType" type="radio" value="AUTO" @change="portMappingTypeChange">
                        <span>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_CHOOSE_PORT_MAPPING.OPTION.AUTO') }} <em>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_CHOOSE_PORT_MAPPING.OPTION.RECOMMENDED') }}</em></span>
                    </label>
                    <label class="settings-radio-single">
                        <input v-model="portMappingType" type="radio" value="MANUAL" @change="portMappingTypeChange">
                        <span>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_CHOOSE_PORT_MAPPING.OPTION.MANUAL') }}</span>
                    </label>
                </div>
                <div class="settings-wizard-actions">
                    <button type="button" class="eb-button eb-button-secondary" @click="openCloseWizardDialog">
                        {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.CANCEL') }}
                    </button>
                    <button type="button" class="eb-button eb-button-secondary" @click="prevStep">
                        {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.PREV') }}
                    </button>
                    <button type="button" class="eb-button eb-button-primary" @click="nextStep">
                        {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.NEXT') }}
                    </button>
                </div>
            </div>

            <div v-else-if="currentStep === 5" class="settings-wizard-tab-body">
                <h3>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_DO_PORT_MAPPING.' + (portMappingType === 'AUTO' ? 'AUTO' : 'MANUAL') + '.HEADER') }}</h3>
                <template v-if="portMappingType === 'AUTO'">
                    <p>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_DO_PORT_MAPPING.AUTO.TEXT1') }}</p>
                    <p>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_DO_PORT_MAPPING.AUTO.TEXT2') }}</p>
                </template>
                <p v-else>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_DO_PORT_MAPPING.MANUAL.TEXT1') }}</p>
                <div class="settings-inline-fields">
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_DO_PORT_MAPPING.' + (portMappingType === 'AUTO' ? 'AUTO' : 'MANUAL') + '.MOBILE_PORT') }}</span>
                        <span class="settings-value">{{ eblockerMobilePortConfig }}</span>
                    </div>
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_DO_PORT_MAPPING.' + (portMappingType === 'AUTO' ? 'AUTO' : 'MANUAL') + '.MAP_PORT_LABEL') }}</span>
                        <input v-model.number="portMapping" class="settings-input settings-input-small" type="number" :min="minPort" :max="maxPort" @input="onChangePort">
                    </label>
                </div>
                <p v-if="!isPortValid()" class="settings-field-error">
                    {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_DO_PORT_MAPPING.ERROR.PORT_IN_BETWEEN', { min: minPort, max: maxPort }) }}
                </p>
                <template v-if="portMappingType === 'AUTO'">
                    <div class="settings-inline-actions">
                        <button type="button" class="eb-button eb-button-secondary" :disabled="isMappingPorts || !isPortValid()" @click="mapPortsNow">
                            {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.MAP_PORTS') }}
                        </button>
                        <span v-if="isMappingPorts" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                        <span v-if="portsAreMapped" class="settings-success-text">{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_DO_PORT_MAPPING.AUTO.LABEL_MAPPING_SUCCESS') }}</span>
                        <span v-if="portsMappingError" class="settings-field-error">{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_DO_PORT_MAPPING.AUTO.LABEL_MAPPING_ERROR') }}</span>
                    </div>
                </template>
                <label v-else class="settings-checkbox">
                    <input v-model="manuallyMappedPortsConfirm" type="checkbox">
                    <span>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_DO_PORT_MAPPING.MANUAL.TEXT_CONFIRM') }}</span>
                </label>
                <p v-if="error" class="settings-field-error" role="alert">{{ error }}</p>
                <div class="settings-wizard-actions">
                    <button type="button" class="eb-button eb-button-secondary" @click="openCloseWizardDialog">
                        {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.CANCEL') }}
                    </button>
                    <button type="button" class="eb-button eb-button-secondary" @click="prevStep">
                        {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.PREV') }}
                    </button>
                    <button type="button" class="eb-button eb-button-primary" :disabled="isSavingConfig || !canContinuePortMapping()" @click="saveVpnStatusAndContinue">
                        {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.SAVE_AND_CONTINUE') }}
                    </button>
                </div>
            </div>

            <div v-else-if="currentStep === 6" class="settings-wizard-tab-body">
                <h3>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_CONNECTION_TEST.HEADER') }}</h3>
                <p>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_CONNECTION_TEST.TEXT1') }}</p>
                <div class="settings-inline-actions">
                    <button v-if="!isTestingHostname" type="button" class="eb-button eb-button-secondary" @click="testHostname">
                        {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.TEST_HOSTNAME') }}
                    </button>
                    <button v-else type="button" class="eb-button eb-button-secondary" @click="cancelTestHostname">
                        {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.CANCEL_TEST_CONNECTION') }}
                    </button>
                    <span v-if="isTestingHostname" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                    <span v-if="hostnameOk" class="settings-success-text">{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_CONNECTION_TEST.LABEL_SUCCESS') }}</span>
                    <span v-if="hostnameError" class="settings-field-error">{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_CONNECTION_TEST.LABEL_ERROR') }}</span>
                </div>
                <div class="settings-inline-actions">
                    <button v-if="!isTestingConnection" type="button" class="eb-button eb-button-primary" @click="testConnection">
                        {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.TEST_CONNECTION') }}
                    </button>
                    <button v-else type="button" class="eb-button eb-button-secondary" @click="cancelTestConnection">
                        {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.CANCEL_TEST_CONNECTION') }}
                    </button>
                    <span v-if="isTestingConnection" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                    <span v-if="isTestingConnection" class="settings-info-text">{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_CONNECTION_TEST.LABEL_WAITING') }}</span>
                    <span v-if="!isTestingConnection && connectionOk" class="settings-success-text">{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_CONNECTION_TEST.LABEL_SUCCESS') }}</span>
                    <span v-if="!isTestingConnection && connectionError" class="settings-field-error">{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_CONNECTION_TEST.LABEL_ERROR') }}</span>
                </div>
                <button type="button" class="settings-link-button" @click="testConnectionToggleShowMore">
                    {{ i18n.t(testConnectionShowMore ? 'ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.LESS' : 'ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.MORE') }}
                </button>
                <p v-if="testConnectionShowMore">{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_CONNECTION_TEST.MORE1') }}</p>
                <div class="settings-wizard-actions">
                    <button type="button" class="eb-button eb-button-secondary" @click="prevStep">
                        {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.PREV') }}
                    </button>
                    <button type="button" class="eb-button eb-button-primary" @click="nextStep">
                        {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.NEXT') }}
                    </button>
                </div>
            </div>

            <div v-else class="settings-wizard-tab-body">
                <h3>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_FINISH.ACTIVATE_THIS_DEVICE.LABEL_PRE') }}
                    <a class="settings-orange-link" :href="i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_FINISH.ACTIVATE_THIS_DEVICE.URL')" target="_blank" rel="noopener noreferrer">
                        {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_FINISH.ACTIVATE_THIS_DEVICE.LABEL_LINK') }}
                    </a>
                </h3>
                <ol>
                    <li>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_FINISH.ACTIVATE_THIS_DEVICE.STEP_1') }}</li>
                    <li>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_FINISH.ACTIVATE_THIS_DEVICE.STEP_2') }}</li>
                </ol>
                <h4>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_FINISH.ACTIVATE_OTHER_DEVICE.LABEL') }}</h4>
                <ol>
                    <li>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_FINISH.ACTIVATE_OTHER_DEVICE.STEP_1') }}</li>
                    <li>{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_FINISH.ACTIVATE_OTHER_DEVICE.STEP_2') }}</li>
                </ol>
                <p v-if="isLaunching" class="settings-info-text">
                    <span class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                    {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_FINISH.LABEL_WAITING') }}
                </p>
                <p v-if="isLaunchSuccess" class="settings-success-text">{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_FINISH.LABEL_SUCCESS') }}</p>
                <p v-if="isLaunchError" class="settings-field-error">{{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.STEP_FINISH.LABEL_ERROR') }}</p>
                <div class="settings-wizard-actions">
                    <button v-if="!isLaunchSuccess" type="button" class="eb-button eb-button-primary" :disabled="isLaunching" @click="launchVpnServer">
                        {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.START_MOBILE') }}
                    </button>
                    <button type="button" class="eb-button" :class="isLaunchSuccess ? 'eb-button-primary' : 'eb-button-secondary'" @click="openSaveWizardDialog">
                        {{ i18n.t('ADMINCONSOLE.VPN_HOME_WIZARD.ACTION.CANCEL') }}
                    </button>
                </div>
            </div>
        </div>
    </WizardFrame>
</template>
