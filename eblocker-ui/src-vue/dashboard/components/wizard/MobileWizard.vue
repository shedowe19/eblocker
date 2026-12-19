<!--
  Copyright 2026 eBlocker Open Source GmbH

  Licensed under the EUPL, Version 1.2 or - as soon they will be
  approved by the European Commission - subsequent versions of the EUPL
  (the "License"); You may not use this work except in compliance with
  the License. You may obtain a copy of the License at:

    https://joinup.ec.europa.eu/page/eupl-text-11-12

  Unless required by applicable law or agreed to in writing, software
  distributed under the License is distributed on an "AS IS" BASIS,
  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
  implied. See the License for the specific language governing
  permissions and limitations under the License.
-->
<script setup lang="ts">
import { computed, inject, onMounted, ref } from 'vue';
import { dashboardContextKey } from '../../context';
import type { DashboardDevice } from '../../types';
import { detectDevice } from '../../utils/deviceDetector';
import RichText from '../RichText.vue';
import WizardPage from '../WizardPage.vue';

const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

interface OsType {
    type: string;
    name: string;
    value: string;
}

const osTypes: OsType[] = [
    { type: 'WINDOWS', name: 'windows', value: 'Windows' },
    { type: 'MAC', name: 'mac', value: 'MacOS' },
    { type: 'IOS', name: 'ios', value: 'iOS' },
    { type: 'ANDROID', name: 'android', value: 'Android' }
];

const fallbackOs: OsType = { type: 'OTHER', name: 'other', value: 'SHARED.MOBILE.DEVICE_TYPE.OTHER' };
const currentStep = ref(1);
const maxSteps = 7;
const selectedOsType = ref<string>('OTHER');
const deviceOs = computed<OsType>(() => getDeviceTypeObject(osTypes, selectedOsType.value));
const device = ref<DashboardDevice | undefined>(undefined);
const openVpnFileName = ref('');
const isDownloadingConf = ref(false);
const downloadConfirmed = ref(false);
const confirmInstallAppMac = ref(false);
const confirmInstallAppWin = ref(false);
const confirmDownloadConfigWinMac = ref(false);
const confirmInstallConfigAndroid = ref(false);
const confirmInstallConfigIos = ref(false);
const confirmInstallConfigMac = ref(false);
const confirmInstallConfigWin = ref(false);

function getDeviceTypeObject(types: OsType[], type: string): OsType {
    let ret = fallbackOs;
    types.forEach((item) => {
        if (item.type === type) {
            ret = item;
        }
    });
    return ret;
}

function findOsNameFromDetected(type: string): string {
    let found = 'OTHER';
    osTypes.forEach((item) => {
        if (item.name === type) {
            found = item.type;
        }
    });
    return found;
}

function isWindows(): boolean {
    return deviceOs.value.type === 'WINDOWS';
}

function isIos(): boolean {
    return deviceOs.value.type === 'IOS';
}

function isMac(): boolean {
    return deviceOs.value.type === 'MAC';
}

function isAndroid(): boolean {
    return deviceOs.value.type === 'ANDROID';
}

function isOther(): boolean {
    return deviceOs.value.type === 'OTHER';
}

function isNextStepAllowed(current: number, max: number): boolean {
    return current + 1 <= max;
}

function nextStep(): void {
    if (!isNextStepAllowed(currentStep.value, maxSteps)) {
        return;
    }
    if (currentStep.value === 2 && (!isWindows() && !isMac())) {
        currentStep.value = 4;
    } else if (currentStep.value === 4 && (!isWindows() && !isMac())) {
        currentStep.value = 6;
    } else {
        currentStep.value++;
    }
}

function prevStep(): void {
    if (currentStep.value <= 1) {
        return;
    }
    if (currentStep.value === 6 && (!isWindows() && !isMac())) {
        currentStep.value = 4;
    } else if (currentStep.value === 4 && (!isWindows() && !isMac())) {
        currentStep.value = 2;
    } else {
        currentStep.value--;
    }
}

async function loadDevice(): Promise<void> {
    try {
        const response = await ctx.deviceService.getDevice();
        if (response.data && typeof response.data === 'object') {
            device.value = response.data;
        }
    } catch (e) {
        // handled by service
    }
}

async function getOpenVPNName(target: DashboardDevice | undefined): Promise<void> {
    if (!target || target.id === undefined) {
        ctx.notifications.error('WIZARD.MOBILE.CHOOSE_OS.NOTIFY_NO_DEVICE');
        return;
    }
    try {
        const response = await ctx.vpnHome.getOpenVpnFileName(target.id, deviceOs.value.type);
        openVpnFileName.value = response.data || '';
    } catch (response) {
        ctx.logger.error('Error getting VPN file name ', response);
    }
}

function getConfigFileName(): string {
    return openVpnFileName.value || '';
}

function close(): void {
    ctx.navigate('main');
}

function finish(): void {
    ctx.navigate('main');
}

function backToDashboard(): void {
    void ctx.dialog.closeMobileWizard(undefined, () => {
        close();
    });
}

async function downloadClientConf(target: DashboardDevice | undefined): Promise<void> {
    if (!target || typeof target !== 'object' || target.id === undefined) {
        ctx.notifications.error('WIZARD.MOBILE.CHOOSE_OS.NOTIFY_NO_DEVICE');
        return;
    }
    isDownloadingConf.value = true;
    try {
        await ctx.vpnHome.downloadClientConfiguration(target.id, deviceOs.value.type);
    } catch (response) {
        // fail
    } finally {
        isDownloadingConf.value = false;
    }
}

function onOsChange(): void {
    void getOpenVPNName(device.value);
}

function onDownloadWinMac(): void {
    void downloadClientConf(device.value);
    confirmDownloadConfigWinMac.value = true;
}

onMounted(() => {
    selectedOsType.value = findOsNameFromDetected(detectDevice().os);
    void loadDevice().then(() => getOpenVPNName(device.value));
});
</script>

<template>
    <WizardPage :title="t('WIZARD.MOBILE.TITLE')">
        <!-- Step 1 -->
        <div v-if="currentStep === 1" class="wizard-step">
            <p>{{ t('WIZARD.MOBILE.INTRO.EXPLAIN') }}</p>
            <p>{{ t('WIZARD.MOBILE.INTRO.EXPLAIN_STEPS') }}</p>
            <ol>
                <li>{{ t('WIZARD.MOBILE.INTRO.EXPLAIN_STEP_1') }}</li>
                <li>{{ t('WIZARD.MOBILE.INTRO.EXPLAIN_STEP_2') }}</li>
            </ol>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="backToDashboard">
                    {{ t('WIZARD.MOBILE.ACTION.CANCEL') }}
                </button>
                <button type="button" class="eb-button eb-button-primary" @click="nextStep">
                    {{ t('WIZARD.MOBILE.ACTION.CONTINUE') }}
                </button>
            </div>
        </div>

        <!-- Step 2 -->
        <div v-if="currentStep === 2" class="wizard-step">
            <h3>{{ t('WIZARD.MOBILE.CHOOSE_OS.TITLE') }}</h3>
            <div class="wizard-os-row">
                <label class="dashboard-field">
                    <span>{{ t('WIZARD.MOBILE.CHOOSE_OS.LABEL_CHOICE') }}</span>
                    <select v-model="selectedOsType" class="dashboard-select" aria-label="Choose operating system" @change="onOsChange">
                        <option v-for="type in osTypes" :key="type.type" :value="type.type">{{ t(type.value) }}</option>
                    </select>
                </label>
                <a
                    class="eb-button eb-button-primary"
                    :href="t('WIZARD.MOBILE.CHOOSE_OS.VPN_URL.' + deviceOs.type)"
                    target="_blank"
                    rel="noopener noreferrer"
                    :aria-label="t('WIZARD.MOBILE.CHOOSE_OS.ACTION_DOWNLOAD')"
                >{{ t('WIZARD.MOBILE.CHOOSE_OS.ACTION_DOWNLOAD') }}</a>
            </div>
            <div class="wizard-confirm-row">
                <label class="dashboard-checkbox-label">
                    <input v-model="downloadConfirmed" type="checkbox" aria-label="Confirm download checkbox">
                    <span>{{ t('WIZARD.MOBILE.CHOOSE_OS.CONFIRM_DOWNLOAD') }}</span>
                </label>
            </div>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="backToDashboard">
                    {{ t('WIZARD.MOBILE.ACTION.CANCEL') }}
                </button>
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">
                    {{ t('WIZARD.MOBILE.ACTION.BACK') }}
                </button>
                <button
                    type="button"
                    class="eb-button eb-button-primary"
                    :disabled="!downloadConfirmed"
                    @click="nextStep"
                >{{ t('WIZARD.MOBILE.ACTION.CONTINUE') }}</button>
            </div>
        </div>

        <!-- Step 3 mac -->
        <div v-if="currentStep === 3 && isMac()" class="wizard-step">
            <h3>{{ t('WIZARD.MOBILE.INSTALL_MAC.TITLE') }}</h3>
            <ol>
                <li>{{ t('WIZARD.MOBILE.INSTALL_MAC.STEP_1') }}</li>
                <li>{{ t('WIZARD.MOBILE.INSTALL_MAC.STEP_2') }}</li>
                <li>{{ t('WIZARD.MOBILE.INSTALL_MAC.STEP_3') }}</li>
                <li>{{ t('WIZARD.MOBILE.INSTALL_MAC.STEP_4') }}</li>
            </ol>
            <div class="wizard-confirm-row">
                <label class="dashboard-checkbox-label">
                    <input v-model="confirmInstallAppMac" type="checkbox">
                    <span>{{ t('WIZARD.MOBILE.INSTALL_MAC.CONFIRM_INSTALL') }}</span>
                </label>
            </div>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="backToDashboard">{{ t('WIZARD.MOBILE.ACTION.CANCEL') }}</button>
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.MOBILE.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" :disabled="!confirmInstallAppMac" @click="nextStep">{{ t('WIZARD.MOBILE.ACTION.CONTINUE') }}</button>
            </div>
        </div>

        <!-- Step 3 windows -->
        <div v-if="currentStep === 3 && isWindows()" class="wizard-step">
            <h3>{{ t('WIZARD.MOBILE.INSTALL_WINDOWS.TITLE') }}</h3>
            <ol>
                <li>{{ t('WIZARD.MOBILE.INSTALL_WINDOWS.STEP_1') }}</li>
                <li>{{ t('WIZARD.MOBILE.INSTALL_WINDOWS.STEP_2') }}</li>
            </ol>
            <div class="wizard-confirm-row">
                <label class="dashboard-checkbox-label">
                    <input v-model="confirmInstallAppWin" type="checkbox">
                    <span>{{ t('WIZARD.MOBILE.INSTALL_WINDOWS.CONFIRM_INSTALL') }}</span>
                </label>
            </div>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="backToDashboard">{{ t('WIZARD.MOBILE.ACTION.CANCEL') }}</button>
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.MOBILE.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" :disabled="!confirmInstallAppWin" @click="nextStep">{{ t('WIZARD.MOBILE.ACTION.CONTINUE') }}</button>
            </div>
        </div>

        <!-- Step 4 win/mac -->
        <div v-if="currentStep === 4 && (isMac() || isWindows())" class="wizard-step">
            <h3>{{ t('WIZARD.MOBILE.DOWNLOAD_CONFIG_WIN_MAC.TITLE') }}</h3>
            <p>{{ t('WIZARD.MOBILE.DOWNLOAD_CONFIG_WIN_MAC.TEXT') }}</p>
            <button
                type="button"
                class="eb-button eb-button-primary"
                :disabled="isDownloadingConf"
                :aria-label="t('WIZARD.MOBILE.DOWNLOAD_CONFIG_WIN_MAC.ACTION_DOWNLOAD')"
                @click="onDownloadWinMac"
            >{{ t('WIZARD.MOBILE.DOWNLOAD_CONFIG_WIN_MAC.ACTION_DOWNLOAD') }}</button>
            <div class="wizard-confirm-row">
                <label class="dashboard-checkbox-label">
                    <input v-model="confirmDownloadConfigWinMac" type="checkbox">
                    <span>{{ t('WIZARD.MOBILE.DOWNLOAD_CONFIG_WIN_MAC.CONFIRM_DOWNLOAD') }}</span>
                </label>
            </div>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="backToDashboard">{{ t('WIZARD.MOBILE.ACTION.CANCEL') }}</button>
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.MOBILE.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" :disabled="!confirmDownloadConfigWinMac || isDownloadingConf" @click="nextStep">{{ t('WIZARD.MOBILE.ACTION.CONTINUE') }}</button>
            </div>
        </div>

        <!-- Step 4 Android -->
        <div v-if="currentStep === 4 && isAndroid()" class="wizard-step">
            <h3>{{ t('WIZARD.MOBILE.DOWNLOAD_CONFIG_ANDROID.TITLE') }}</h3>
            <ol>
                <li>
                    <span>{{ t('WIZARD.MOBILE.DOWNLOAD_CONFIG_ANDROID.STEP_1') }}</span>
                    <div>
                        <button
                            type="button"
                            class="eb-button eb-button-primary"
                            :disabled="isDownloadingConf"
                            :aria-label="t('WIZARD.MOBILE.DOWNLOAD_CONFIG_ANDROID.ACTION_DOWNLOAD')"
                            @click="downloadClientConf(device)"
                        >{{ t('WIZARD.MOBILE.DOWNLOAD_CONFIG_ANDROID.ACTION_DOWNLOAD') }}</button>
                    </div>
                </li>
                <li>{{ t('WIZARD.MOBILE.DOWNLOAD_CONFIG_ANDROID.STEP_2') }}</li>
                <li>{{ t('WIZARD.MOBILE.DOWNLOAD_CONFIG_ANDROID.STEP_3') }}</li>
                <li>{{ t('WIZARD.MOBILE.DOWNLOAD_CONFIG_ANDROID.STEP_4') }}</li>
            </ol>
            <div class="wizard-confirm-row">
                <label class="dashboard-checkbox-label">
                    <input v-model="confirmInstallConfigAndroid" type="checkbox">
                    <span>{{ t('WIZARD.MOBILE.DOWNLOAD_CONFIG_ANDROID.CONFIRM_DOWNLOAD') }}</span>
                </label>
            </div>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="backToDashboard">{{ t('WIZARD.MOBILE.ACTION.CANCEL') }}</button>
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.MOBILE.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" :disabled="!confirmInstallConfigAndroid || isDownloadingConf" @click="nextStep">{{ t('WIZARD.MOBILE.ACTION.CONTINUE') }}</button>
            </div>
        </div>

        <!-- Step 4 iOS -->
        <div v-if="currentStep === 4 && isIos()" class="wizard-step">
            <h3>{{ t('WIZARD.MOBILE.DOWNLOAD_CONFIG_IOS.TITLE') }}</h3>
            <ol>
                <li>
                    <span>{{ t('WIZARD.MOBILE.DOWNLOAD_CONFIG_IOS.STEP_1') }}</span>
                    <div>
                        <button
                            type="button"
                            class="eb-button eb-button-primary"
                            :disabled="isDownloadingConf"
                            :aria-label="t('WIZARD.MOBILE.DOWNLOAD_CONFIG_IOS.ACTION_DOWNLOAD')"
                            @click="downloadClientConf(device)"
                        >{{ t('WIZARD.MOBILE.DOWNLOAD_CONFIG_IOS.ACTION_DOWNLOAD') }}</button>
                    </div>
                </li>
                <li>{{ t('WIZARD.MOBILE.DOWNLOAD_CONFIG_IOS.STEP_2') }}</li>
                <li>{{ t('WIZARD.MOBILE.DOWNLOAD_CONFIG_IOS.STEP_3') }}</li>
                <li>{{ t('WIZARD.MOBILE.DOWNLOAD_CONFIG_IOS.STEP_4') }}</li>
            </ol>
            <div class="wizard-confirm-row">
                <label class="dashboard-checkbox-label">
                    <input v-model="confirmInstallConfigIos" type="checkbox">
                    <span>{{ t('WIZARD.MOBILE.DOWNLOAD_CONFIG_IOS.CONFIRM_DOWNLOAD') }}</span>
                </label>
            </div>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="backToDashboard">{{ t('WIZARD.MOBILE.ACTION.CANCEL') }}</button>
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.MOBILE.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" :disabled="!confirmInstallConfigIos || isDownloadingConf" @click="nextStep">{{ t('WIZARD.MOBILE.ACTION.CONTINUE') }}</button>
            </div>
        </div>

        <!-- Step 5 mac -->
        <div v-if="currentStep === 5 && isMac()" class="wizard-step">
            <h3>{{ t('WIZARD.MOBILE.INSTALL_CONFIG_MAC.TITLE') }}</h3>
            <ol>
                <li>{{ t('WIZARD.MOBILE.INSTALL_CONFIG_MAC.STEP_1') }}</li>
                <li>{{ t('WIZARD.MOBILE.INSTALL_CONFIG_MAC.STEP_2') }}</li>
            </ol>
            <div class="wizard-confirm-row">
                <label class="dashboard-checkbox-label">
                    <input v-model="confirmInstallConfigMac" type="checkbox">
                    <span>{{ t('WIZARD.MOBILE.INSTALL_CONFIG_MAC.CONFIRM_INSTALL') }}</span>
                </label>
            </div>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="backToDashboard">{{ t('WIZARD.MOBILE.ACTION.CANCEL') }}</button>
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.MOBILE.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" :disabled="!confirmInstallConfigMac" @click="nextStep">{{ t('WIZARD.MOBILE.ACTION.CONTINUE') }}</button>
            </div>
        </div>

        <!-- Step 5 win -->
        <div v-if="currentStep === 5 && isWindows()" class="wizard-step">
            <h3>{{ t('WIZARD.MOBILE.INSTALL_CONFIG_WIN.TITLE') }}</h3>
            <p>{{ t('WIZARD.MOBILE.INSTALL_CONFIG_WIN.TEXT') }}</p>
            <img
                class="wizard-image"
                src="/img/openVpn/Screenshot_Windows_OpenVPN_copy-config.png"
                :alt="t('WIZARD.MOBILE.INSTALL_CONFIG_WIN.TITLE')"
            >
            <p>{{ t('WIZARD.MOBILE.INSTALL_CONFIG_WIN.TEXT_COPY', { name: getConfigFileName() }) }}</p>
            <div class="wizard-confirm-row">
                <label class="dashboard-checkbox-label">
                    <input v-model="confirmInstallConfigWin" type="checkbox">
                    <span>{{ t('WIZARD.MOBILE.INSTALL_CONFIG_WIN.CONFIRM_COPY') }}</span>
                </label>
            </div>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="backToDashboard">{{ t('WIZARD.MOBILE.ACTION.CANCEL') }}</button>
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.MOBILE.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" :disabled="!confirmInstallConfigWin" @click="nextStep">{{ t('WIZARD.MOBILE.ACTION.CONTINUE') }}</button>
            </div>
        </div>

        <!-- Step 6 windows -->
        <div v-if="currentStep === 6 && isWindows()" class="wizard-step">
            <h3>{{ t('WIZARD.MOBILE.CONNECT_WIN.TITLE') }}</h3>
            <ol>
                <li>{{ t('WIZARD.MOBILE.CONNECT_WIN.STEP_1') }}</li>
                <li>{{ t('WIZARD.MOBILE.CONNECT_WIN.STEP_2') }}</li>
            </ol>
            <img class="wizard-image" src="/img/openVpn/Screenshot_Windows_OpenVPN_taskbar-icon-select.png" :alt="t('WIZARD.MOBILE.CONNECT_WIN.TITLE')">
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="backToDashboard">{{ t('WIZARD.MOBILE.ACTION.CANCEL') }}</button>
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.MOBILE.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" @click="nextStep">{{ t('WIZARD.MOBILE.ACTION.CONTINUE') }}</button>
            </div>
        </div>

        <!-- Step 6 mac -->
        <div v-if="currentStep === 6 && isMac()" class="wizard-step">
            <h3>{{ t('WIZARD.MOBILE.CONNECT_MAC.TITLE') }}</h3>
            <ol>
                <li>{{ t('WIZARD.MOBILE.CONNECT_MAC.STEP_1') }}</li>
                <li>{{ t('WIZARD.MOBILE.CONNECT_MAC.STEP_2') }}</li>
                <li>{{ t('WIZARD.MOBILE.CONNECT_MAC.STEP_3') }}</li>
            </ol>
            <img class="wizard-image" src="/img/openVpn/Screenshot_macOS_OpenVPN_ready-to-connect.png" :alt="t('WIZARD.MOBILE.CONNECT_MAC.TITLE')">
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="backToDashboard">{{ t('WIZARD.MOBILE.ACTION.CANCEL') }}</button>
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.MOBILE.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" @click="nextStep">{{ t('WIZARD.MOBILE.ACTION.CONTINUE') }}</button>
            </div>
        </div>

        <!-- Step 6 iOS -->
        <div v-if="currentStep === 6 && isIos()" class="wizard-step">
            <h3>{{ t('WIZARD.MOBILE.CONNECT_IOS.TITLE') }}</h3>
            <ol class="wizard-split-list">
                <li>
                    <span>{{ t('WIZARD.MOBILE.CONNECT_IOS.STEP_1') }}</span>
                    <div>
                        <img class="wizard-image" src="/img/openVpn/Screenshot_iOS_OpenVPN_ready-to-connect.png" :alt="t('WIZARD.MOBILE.CONNECT_IOS.TITLE')">
                    </div>
                </li>
                <li>{{ t('WIZARD.MOBILE.CONNECT_IOS.STEP_2') }}</li>
            </ol>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="backToDashboard">{{ t('WIZARD.MOBILE.ACTION.CANCEL') }}</button>
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.MOBILE.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" @click="nextStep">{{ t('WIZARD.MOBILE.ACTION.CONTINUE') }}</button>
            </div>
        </div>

        <!-- Step 6 Android -->
        <div v-if="currentStep === 6 && isAndroid()" class="wizard-step">
            <h3>{{ t('WIZARD.MOBILE.CONNECT_ANDROID.TITLE') }}</h3>
            <ol>
                <li>{{ t('WIZARD.MOBILE.CONNECT_ANDROID.STEP_1') }}</li>
                <li>{{ t('WIZARD.MOBILE.CONNECT_ANDROID.STEP_2') }}</li>
            </ol>
            <img class="wizard-image" src="/img/openVpn/Screenshot_Android_OpenVPN_ready-to-connect.png" :alt="t('WIZARD.MOBILE.CONNECT_ANDROID.TITLE')">
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="backToDashboard">{{ t('WIZARD.MOBILE.ACTION.CANCEL') }}</button>
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.MOBILE.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" @click="nextStep">{{ t('WIZARD.MOBILE.ACTION.CONTINUE') }}</button>
            </div>
        </div>

        <!-- Step 7 -->
        <div v-if="currentStep === 7" class="wizard-step">
            <h3>{{ t('WIZARD.MOBILE.FINISH.TITLE') }}</h3>
            <p>{{ t('WIZARD.MOBILE.FINISH.TEXT_1') }}</p>
            <RichText tag="p" :text="t('WIZARD.MOBILE.FINISH.TEXT_2')" />
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.MOBILE.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-secondary" @click="close">{{ t('WIZARD.MOBILE.ACTION.CLOSE') }}</button>
                <a
                    class="eb-button eb-button-primary"
                    href="#!/main"
                    target="_blank"
                    rel="noopener noreferrer"
                >{{ t('WIZARD.MOBILE.ACTION.DONE') }}</a>
            </div>
        </div>
        <span v-if="isOther() && currentStep > 1 && currentStep < 7" class="visually-hidden">Other OS</span>
    </WizardPage>
</template>
