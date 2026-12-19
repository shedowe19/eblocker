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
import { inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { dashboardContextKey } from '../../context';
import type { DashboardDevice, SslStatus } from '../../types';
import { detectDevice, isIpad as isIpadDevice } from '../../utils/deviceDetector';
import RichText from '../RichText.vue';
import WizardPage from '../WizardPage.vue';

interface OsType {
    type: string;
    name: string;
    value: string;
}

const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const osTypes: OsType[] = [
    { type: 'WINDOWS', name: 'windows', value: 'Windows' },
    { type: 'MAC', name: 'mac', value: 'MacOS' },
    { type: 'IOS', name: 'ios', value: 'iOS' },
    { type: 'ANDROID', name: 'android', value: 'Android' }
];
const fallbackOs: OsType = { type: 'OTHER', name: 'other', value: 'SHARED.MOBILE.DEVICE_TYPE.OTHER' };

function getDeviceTypeObject(types: OsType[], type: string): OsType {
    let ret = fallbackOs;
    types.forEach((item) => {
        if (item.name === type) {
            ret = item;
        }
    });
    return ret;
}

const detected = detectDevice();
const deviceOs = ref<OsType>(getDeviceTypeObject(osTypes, detected.os));
const deviceBrowser = ref(detected.browser);
const STEP_TEST = 7;
const STEP_FINISHED = 8;
const STEP_ALREADY_INSTALLED = 9;
const STEP_NO_WIZARD = 10;
const maxSteps = STEP_ALREADY_INSTALLED;
const currentStep = ref(1);
if (deviceOs.value.type === 'OTHER' && detected.browser !== 'firefox') {
    currentStep.value = STEP_NO_WIZARD;
}

const device = ref<DashboardDevice | undefined>(undefined);
const ssl = ref<SslStatus>({});
const isRenwal = ref(false);
const certificateDownloadPath = ref('/api/ssl/caCertificate.crt');
const firefoxCertificateInstallationPath = ref('/api/ssl/firefox/caCertificate.crt');
const isCertInstalledOs = ref(false);
const isCertInstalledFirefox = ref(false);
const isTestingCert = ref(false);
const currentCertificateInstalled = ref(false);
const currentCertificateFailed = ref(false);
const confirmSelectStore = ref(false);
const confirmCertListedMac = ref(false);
const confirmInstallCertFirefox = ref(false);
const confirmDownload = ref(false);
let sslUpdateTimer: ReturnType<typeof setInterval> | undefined;
let sslPollCounter = 0;

function isFirefox(): boolean {
    return deviceBrowser.value === 'firefox';
}

function isWindows(): boolean {
    return deviceOs.value.type === 'WINDOWS';
}

function isIpad(): boolean {
    return isIpadDevice();
}

function isIos(): boolean {
    return deviceOs.value.type === 'IOS' || isIpad();
}

function isMac(): boolean {
    return deviceOs.value.type === 'MAC' && !isIpad();
}

function isAndroid(): boolean {
    return deviceOs.value.type === 'ANDROID';
}

function isOther(): boolean {
    return deviceOs.value.type === 'OTHER';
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

async function loadSslStatus(reload?: boolean): Promise<void> {
    try {
        const response = await ctx.ssl.getSslStatus(reload);
        ssl.value = response.data || {};
    } catch (e) {
        // handled by service
    }
}

function resetCheckboxVariables(): void {
    confirmSelectStore.value = false;
    confirmCertListedMac.value = false;
    confirmInstallCertFirefox.value = false;
    confirmDownload.value = false;
}

function resetSslTestVariables(): void {
    currentCertificateInstalled.value = false;
    currentCertificateFailed.value = false;
}

function isNextStepAllowed(current: number, max: number): boolean {
    return current + 1 <= max;
}

function nextStep(): void {
    resetCheckboxVariables();
    resetSslTestVariables();
    if (currentStep.value === 1 && isFirefox() && isCertInstalledFirefox.value) {
        currentStep.value = STEP_ALREADY_INSTALLED;
    } else if (currentStep.value === 1 && !isFirefox() && !isCertInstalledOs.value) {
        currentStep.value = 4;
    } else if (currentStep.value === 1 && !isFirefox() && isCertInstalledOs.value) {
        currentStep.value = STEP_ALREADY_INSTALLED;
    } else if (currentStep.value === 2 && isCertInstalledOs.value) {
        currentStep.value = STEP_FINISHED;
    } else if (isFirefox() && (currentStep.value === 3 || currentStep.value === STEP_ALREADY_INSTALLED)) {
        currentStep.value = 4;
    } else if (currentStep.value === 4 && !isMac() && !isWindows()) {
        currentStep.value = STEP_TEST;
    } else if (isNextStepAllowed(currentStep.value, maxSteps)) {
        currentStep.value++;
    }
}

function prevStep(): void {
    if (currentStep.value <= 1) {
        return;
    }
    if (currentStep.value === STEP_TEST && !isMac() && !isWindows()) {
        currentStep.value = 4;
    } else if (currentStep.value === 3 && isFirefox() && isCertInstalledFirefox.value) {
        currentStep.value = 1;
    } else if (currentStep.value === 4 && isFirefox() && isCertInstalledFirefox.value) {
        currentStep.value = STEP_ALREADY_INSTALLED;
    } else if (currentStep.value === 4 && !isFirefox()) {
        currentStep.value = 1;
    } else if (currentStep.value === STEP_ALREADY_INSTALLED) {
        currentStep.value = 1;
    } else {
        currentStep.value--;
    }
}

function stopUpdateTimer(): void {
    isTestingCert.value = false;
    if (sslUpdateTimer !== undefined) {
        clearInterval(sslUpdateTimer);
        sslUpdateTimer = undefined;
    }
}

async function pollForSsl(): Promise<void> {
    try {
        await loadSslStatus(true);
        currentCertificateInstalled.value = (ssl.value.currentCertificateInstalled === true &&
            ssl.value.renewalCertificateAvailable !== true) ||
            (ssl.value.renewalCertificateAvailable === true && ssl.value.renewalCertificateInstalled === true);
        isCertInstalledFirefox.value = currentCertificateInstalled.value;
        if (currentCertificateInstalled.value) {
            confirmInstallCertFirefox.value = true;
            stopUpdateTimer();
        }
    } catch (e) {
        // ignore
    } finally {
        sslPollCounter++;
        if (sslPollCounter >= 10) {
            stopUpdateTimer();
            if (!currentCertificateInstalled.value) {
                currentCertificateFailed.value = true;
            }
        }
    }
}

function testCertificate(): void {
    const certSerial = isRenwal.value ? ssl.value.renewalCertSerialNumber : ssl.value.rootCertSerialNumber;
    resetSslTestVariables();
    if (certSerial !== undefined && device.value && typeof device.value === 'object' && device.value.id !== undefined) {
        isTestingCert.value = true;
        sslPollCounter = 0;
        void ctx.ssl.testSsl(device.value.id, certSerial, isRenwal.value ? 3002 : 3001).catch(() => undefined);
        sslUpdateTimer = setInterval(() => { void pollForSsl(); }, 1000);
    } else {
        ctx.logger.warn('Cannot check certificate status for cert ' + certSerial);
        if (!device.value || typeof device.value !== 'object') {
            ctx.notifications.error('WIZARD.HTTPS.NOTIFICATION.NOTIFY_NO_DEVICE');
        } else {
            ctx.notifications.error('WIZARD.HTTPS.NOTIFICATION.NOTIFY_NO_CERT');
        }
    }
}

function getFirefoxCertificateDownloadUrl(): string {
    return certificateDownloadPath.value;
}

function loadCertificateFirefox(): void {
    ctx.logger.debug('Loading certificate for Firefox ...');
}

function getCertificateDownloadUrl(): string {
    return isFirefox() ? firefoxCertificateInstallationPath.value : certificateDownloadPath.value;
}

function loadCertificate(): void {
    ctx.logger.debug('Loading certificate ...');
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

function onMacDownloadClick(): void {
    confirmDownload.value = true;
    loadCertificate();
}

onMounted(() => {
    void loadDevice();
    void loadSslStatus(true).then(() => {
        isRenwal.value = ssl.value.renewalCertificateAvailable === true &&
            ssl.value.renewalCertificateInstalled !== true;
        if (isRenwal.value) {
            certificateDownloadPath.value = '/api/ssl/renewalCertificate.crt';
            firefoxCertificateInstallationPath.value = '/api/ssl/firefox/renewalCertificate.crt';
        } else {
            certificateDownloadPath.value = '/api/ssl/caCertificate.crt';
            firefoxCertificateInstallationPath.value = '/api/ssl/firefox/caCertificate.crt';
        }
        isCertInstalledOs.value = (ssl.value.currentCertificateInstalled === true &&
            ssl.value.renewalCertificateAvailable !== true) ||
            (ssl.value.renewalCertificateAvailable === true && ssl.value.renewalCertificateInstalled === true);
        isCertInstalledFirefox.value = isCertInstalledOs.value;
    });
});

onBeforeUnmount(() => {
    stopUpdateTimer();
});
</script>

<template>
    <WizardPage :title="t('WIZARD.HTTPS.TITLE')">
        <!-- Step 1 -->
        <div v-if="currentStep === 1" class="wizard-step">
            <RichText tag="div" :text="t('WIZARD.HTTPS.INTRO.EXPLAIN')" />
            <p v-if="isIos() && isFirefox()" class="wizard-bold">{{ t('WIZARD.HTTPS.INTRO.EXPLAIN_IOS') }}</p>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="backToDashboard">{{ t('WIZARD.HTTPS.ACTION.CANCEL') }}</button>
                <button v-if="isIos() && isFirefox()" type="button" class="eb-button eb-button-primary" @click="close">{{ t('WIZARD.HTTPS.ACTION.DONE') }}</button>
                <button v-if="!isIos() || !isFirefox()" type="button" class="eb-button eb-button-primary" @click="nextStep">{{ t('WIZARD.HTTPS.ACTION.CONTINUE') }}</button>
            </div>
        </div>

        <!-- Step 2 -->
        <div v-if="currentStep === 2" class="wizard-step">
            <h3>{{ t('WIZARD.HTTPS.FF_ADD_CERT.TITLE') }}</h3>
            <ol>
                <li>
                    <RichText :text="t('WIZARD.HTTPS.FF_ADD_CERT.STEP_1')" />
                    <div>
                        <a class="eb-button eb-button-secondary" :href="getFirefoxCertificateDownloadUrl()" @click="loadCertificateFirefox">
                            {{ t('WIZARD.HTTPS.ACTION.DOWNLOAD_CERT') }}
                        </a>
                    </div>
                </li>
                <li><RichText :text="t('WIZARD.HTTPS.FF_ADD_CERT.STEP_2')" /></li>
                <li><RichText :text="t('WIZARD.HTTPS.FF_ADD_CERT.STEP_3')" /></li>
                <li><RichText :text="t('WIZARD.HTTPS.FF_ADD_CERT.STEP_4')" /></li>
                <li><RichText :text="t('WIZARD.HTTPS.FF_ADD_CERT.STEP_5')" /></li>
                <li>
                    <RichText :text="t('WIZARD.HTTPS.FF_ADD_CERT.STEP_6')" />
                    <div class="wizard-image-frame-box">
                        <img
                            class="wizard-image image-frame"
                            :src="'/img/screenshots/httpsWizard/' + t('WIZARD.HTTPS.FF_ADD_CERT.IMAGE_1')"
                            :alt="t('WIZARD.HTTPS.FF_ADD_CERT.TITLE')"
                        >
                    </div>
                </li>
            </ol>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="backToDashboard">{{ t('WIZARD.HTTPS.ACTION.CANCEL') }}</button>
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.HTTPS.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" @click="nextStep">{{ t('WIZARD.HTTPS.ACTION.CONTINUE') }}</button>
            </div>
        </div>

        <!-- Step 3 -->
        <div v-if="currentStep === 3" class="wizard-step">
            <h3>{{ t('WIZARD.HTTPS.FF_ADD_OS.TITLE') }}</h3>
            <p>{{ t('WIZARD.HTTPS.FF_ADD_OS.EXPLAIN_1') }}</p>
            <div class="cert-test-row">
                <button type="button" class="eb-button eb-button-primary" :disabled="isTestingCert" @click="testCertificate">
                    {{ t('WIZARD.HTTPS.ACTION.TEST') }}
                </button>
                <span v-if="isTestingCert" class="eb-spinner small-spinner" role="status"></span>
                <span v-if="currentCertificateInstalled" class="cert-success">
                    <img src="/img/icons/ic_check_circle.svg" class="content-ok" alt="">
                    {{ t('WIZARD.HTTPS.LABEL_CERT_SUCCESS') }}
                </span>
                <span v-if="currentCertificateFailed" class="cert-failure">
                    <img src="/img/icons/ic_error.svg" class="content-error" alt="">
                    {{ t('WIZARD.HTTPS.LABEL_CERT_FAIL') }}
                </span>
            </div>
            <div class="wizard-confirm-row">
                <label class="dashboard-checkbox-label">
                    <input v-model="confirmInstallCertFirefox" type="checkbox" :disabled="currentCertificateInstalled">
                    <span>{{ t('WIZARD.HTTPS.FF_ADD_OS.CONFIRM_INSTALL') }}</span>
                </label>
            </div>
            <div v-if="confirmInstallCertFirefox || currentCertificateInstalled">
                <p v-if="!isOther()">
                    <RichText :text="t('WIZARD.HTTPS.FF_ADD_OS.EXPLAIN_2')" />
                    <a class="orange-link" href="#" @click.prevent="nextStep">
                        <RichText :text="t('WIZARD.HTTPS.FF_ADD_OS.EXPLAIN_2_LINK')" />
                    </a>
                </p>
                <template v-else>
                    <p>
                        <RichText :text="t('WIZARD.HTTPS.FF_ADD_OS.EXPLAIN_2')" />
                        <RichText :text="t('WIZARD.HTTPS.FF_ADD_OS.EXPLAIN_2_LINK')" />
                    </p>
                    <p>{{ t('WIZARD.HTTPS.NO_WIZARD.TEXT_1') }}</p>
                    <a class="eb-button eb-button-secondary" :href="getCertificateDownloadUrl()">{{ t('WIZARD.HTTPS.ACTION.DOWNLOAD_CERT') }}</a>
                </template>
            </div>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.HTTPS.ACTION.BACK') }}</button>
                <button
                    type="button"
                    class="eb-button eb-button-primary"
                    :disabled="!confirmInstallCertFirefox && !currentCertificateInstalled"
                    @click="close"
                >{{ t('WIZARD.HTTPS.ACTION.DONE') }}</button>
            </div>
        </div>

        <!-- Step 4 Mac -->
        <div v-if="currentStep === 4 && isMac()" class="wizard-step">
            <h3>{{ t('WIZARD.HTTPS.MAC_ADD_CERT.TITLE') }}</h3>
            <ol>
                <li>
                    <span>{{ t('WIZARD.HTTPS.MAC_ADD_CERT.STEP_1') }}</span>
                    <a class="eb-button eb-button-secondary" :href="getCertificateDownloadUrl()" @click="onMacDownloadClick">
                        {{ t('WIZARD.HTTPS.ACTION.DOWNLOAD_CERT') }}
                    </a>
                </li>
                <li>{{ t('WIZARD.HTTPS.MAC_ADD_CERT.STEP_2') }}</li>
            </ol>
            <div class="wizard-confirm-row">
                <label class="dashboard-checkbox-label">
                    <input v-model="confirmDownload" type="checkbox">
                    <span>{{ t('WIZARD.HTTPS.MAC_ADD_CERT.CONFIRM_DOWNLOAD') }}</span>
                </label>
            </div>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="backToDashboard">{{ t('WIZARD.HTTPS.ACTION.CANCEL') }}</button>
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.HTTPS.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" :disabled="!confirmDownload" @click="nextStep">{{ t('WIZARD.HTTPS.ACTION.CONTINUE') }}</button>
            </div>
        </div>

        <!-- Step 4 Windows -->
        <div v-if="currentStep === 4 && isWindows()" class="wizard-step">
            <h3>{{ t('WIZARD.HTTPS.WIN_ADD_CERT.TITLE') }}</h3>
            <ol>
                <li>
                    <span>{{ t('WIZARD.HTTPS.WIN_ADD_CERT.STEP_1') }}</span>
                    <div>
                        <a class="eb-button eb-button-secondary" :href="getCertificateDownloadUrl()" @click="loadCertificate">
                            {{ t('WIZARD.HTTPS.ACTION.DOWNLOAD_CERT') }}
                        </a>
                    </div>
                </li>
                <li>{{ t('WIZARD.HTTPS.WIN_ADD_CERT.STEP_2') }}</li>
                <li>{{ t('WIZARD.HTTPS.WIN_ADD_CERT.STEP_2B') }}</li>
                <li>{{ t('WIZARD.HTTPS.WIN_ADD_CERT.STEP_3') }}</li>
                <li>{{ t('WIZARD.HTTPS.WIN_ADD_CERT.STEP_4') }}</li>
            </ol>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="backToDashboard">{{ t('WIZARD.HTTPS.ACTION.CANCEL') }}</button>
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.HTTPS.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" @click="nextStep">{{ t('WIZARD.HTTPS.ACTION.CONTINUE') }}</button>
            </div>
        </div>

        <!-- Step 4 iOS -->
        <div v-if="currentStep === 4 && isIos()" class="wizard-step">
            <h3>{{ t('WIZARD.HTTPS.IOS_ADD_CERT.TITLE') }}</h3>
            <ol>
                <li>
                    <a class="eb-button eb-button-secondary" :href="getCertificateDownloadUrl()" @click="loadCertificate">
                        {{ t('WIZARD.HTTPS.ACTION.DOWNLOAD_CERT') }}
                    </a>
                </li>
                <li>{{ t('WIZARD.HTTPS.IOS_ADD_CERT.STEP_2') }}</li>
                <li>{{ t('WIZARD.HTTPS.IOS_ADD_CERT.STEP_3') }}</li>
                <li>{{ t('WIZARD.HTTPS.IOS_ADD_CERT.STEP_4') }}</li>
                <li>{{ t('WIZARD.HTTPS.IOS_ADD_CERT.STEP_5') }}</li>
                <li>{{ t('WIZARD.HTTPS.IOS_ADD_CERT.STEP_6') }}</li>
            </ol>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="backToDashboard">{{ t('WIZARD.HTTPS.ACTION.CANCEL') }}</button>
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.HTTPS.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" @click="nextStep">{{ t('WIZARD.HTTPS.ACTION.CONTINUE') }}</button>
            </div>
        </div>

        <!-- Step 4 Android -->
        <div v-if="currentStep === 4 && isAndroid()" class="wizard-step">
            <h3>{{ t('WIZARD.HTTPS.ANDROID_ADD_CERT.TITLE') }}</h3>
            <ol>
                <li>
                    <a class="eb-button eb-button-secondary" :href="getCertificateDownloadUrl()" @click="loadCertificate">
                        {{ t('WIZARD.HTTPS.ACTION.DOWNLOAD_CERT') }}
                    </a>
                    <span v-if="isFirefox()">{{ t('WIZARD.HTTPS.ANDROID_ADD_CERT.STEP_1') }}</span>
                </li>
                <li>{{ t('WIZARD.HTTPS.ANDROID_ADD_CERT.STEP_2') }}</li>
                <li>{{ t('WIZARD.HTTPS.ANDROID_ADD_CERT.STEP_3') }}</li>
                <li>{{ t('WIZARD.HTTPS.ANDROID_ADD_CERT.STEP_4') }}</li>
                <li>{{ t('WIZARD.HTTPS.ANDROID_ADD_CERT.STEP_5') }}</li>
            </ol>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="backToDashboard">{{ t('WIZARD.HTTPS.ACTION.CANCEL') }}</button>
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.HTTPS.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" @click="nextStep">{{ t('WIZARD.HTTPS.ACTION.CONTINUE') }}</button>
            </div>
        </div>

        <!-- Step 5 Mac -->
        <div v-if="currentStep === 5 && isMac()" class="wizard-step">
            <h3>{{ t('WIZARD.HTTPS.MAC_ADD_CERT.TITLE') }}</h3>
            <ol start="3">
                <li>
                    <span>{{ t('WIZARD.HTTPS.MAC_ADD_CERT.STEP_3') }}</span>
                    <div class="wizard-image-frame-box">
                        <img
                            class="wizard-image image-frame"
                            :src="'/img/screenshots/httpsWizard/' + t('WIZARD.HTTPS.MAC_ADD_CERT.IMAGE_2')"
                            :alt="t('WIZARD.HTTPS.MAC_ADD_CERT.TITLE')"
                        >
                    </div>
                </li>
            </ol>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="backToDashboard">{{ t('WIZARD.HTTPS.ACTION.CANCEL') }}</button>
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.HTTPS.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" @click="nextStep">{{ t('WIZARD.HTTPS.ACTION.CONTINUE') }}</button>
            </div>
        </div>

        <!-- Step 5 Windows -->
        <div v-if="currentStep === 5 && isWindows()" class="wizard-step">
            <h3>{{ t('WIZARD.HTTPS.WIN_ADD_CERT.TITLE') }}</h3>
            <ol start="5">
                <li>
                    <span>{{ t('WIZARD.HTTPS.WIN_ADD_CERT.STEP_5') }}</span>
                    <div class="wizard-image-frame-box">
                        <img
                            class="wizard-image image-frame"
                            :src="'/img/screenshots/httpsWizard/' + t('WIZARD.HTTPS.WIN_ADD_CERT.IMAGE_1')"
                            :alt="t('WIZARD.HTTPS.WIN_ADD_CERT.TITLE')"
                        >
                    </div>
                </li>
            </ol>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="backToDashboard">{{ t('WIZARD.HTTPS.ACTION.CANCEL') }}</button>
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.HTTPS.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" @click="nextStep">{{ t('WIZARD.HTTPS.ACTION.CONTINUE') }}</button>
            </div>
        </div>

        <!-- Step 6 Mac -->
        <div v-if="currentStep === 6 && isMac()" class="wizard-step">
            <h3>{{ t('WIZARD.HTTPS.MAC_ADD_CERT.TITLE') }}</h3>
            <ol start="4">
                <li>
                    <span>{{ t('WIZARD.HTTPS.MAC_ADD_CERT.STEP_4') }}</span>
                    <div class="wizard-image-frame-box">
                        <img
                            class="wizard-image image-frame"
                            :src="'/img/screenshots/httpsWizard/' + t('WIZARD.HTTPS.MAC_ADD_CERT.IMAGE_1')"
                            :alt="t('WIZARD.HTTPS.MAC_ADD_CERT.TITLE')"
                        >
                    </div>
                </li>
                <li>{{ t('WIZARD.HTTPS.MAC_ADD_CERT.STEP_5') }}</li>
                <li>{{ t('WIZARD.HTTPS.MAC_ADD_CERT.STEP_6') }}</li>
            </ol>
            <div class="wizard-confirm-row">
                <label class="dashboard-checkbox-label">
                    <input v-model="confirmCertListedMac" type="checkbox">
                    <span>{{ t('WIZARD.HTTPS.MAC_ADD_CERT.CONFIRM_LIST') }}</span>
                </label>
            </div>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="backToDashboard">{{ t('WIZARD.HTTPS.ACTION.CANCEL') }}</button>
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.HTTPS.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" :disabled="!confirmCertListedMac" @click="nextStep">{{ t('WIZARD.HTTPS.ACTION.CONTINUE') }}</button>
            </div>
        </div>

        <!-- Step 6 Windows -->
        <div v-if="currentStep === 6 && isWindows()" class="wizard-step">
            <h3>{{ t('WIZARD.HTTPS.WIN_ADD_CERT.TITLE') }}</h3>
            <ol start="6">
                <li>
                    <span>{{ t('WIZARD.HTTPS.WIN_ADD_CERT.STEP_6') }}</span>
                    <div class="wizard-image-frame-box">
                        <img
                            class="wizard-image image-frame"
                            :src="'/img/screenshots/httpsWizard/' + t('WIZARD.HTTPS.WIN_ADD_CERT.IMAGE_2')"
                            :alt="t('WIZARD.HTTPS.WIN_ADD_CERT.TITLE')"
                        >
                    </div>
                </li>
            </ol>
            <div class="wizard-confirm-row">
                <label class="dashboard-checkbox-label">
                    <input v-model="confirmSelectStore" type="checkbox">
                    <span>{{ t('WIZARD.HTTPS.WIN_ADD_CERT.CONFIRM_SELECT') }}</span>
                </label>
            </div>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="backToDashboard">{{ t('WIZARD.HTTPS.ACTION.CANCEL') }}</button>
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.HTTPS.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" :disabled="!confirmSelectStore" @click="nextStep">{{ t('WIZARD.HTTPS.ACTION.CONTINUE') }}</button>
            </div>
        </div>

        <!-- Step 7 Mac -->
        <div v-if="currentStep === 7 && isMac()" class="wizard-step">
            <h3>{{ t('WIZARD.HTTPS.MAC_TEST_CERT.TITLE') }}</h3>
            <ul>
                <li>{{ t('WIZARD.HTTPS.MAC_TEST_CERT.STEP_7') }}</li>
                <li>{{ t('WIZARD.HTTPS.MAC_TEST_CERT.STEP_8') }}</li>
                <li>{{ t('WIZARD.HTTPS.MAC_TEST_CERT.STEP_9') }}</li>
                <li>{{ t('WIZARD.HTTPS.MAC_TEST_CERT.STEP_10') }}</li>
            </ul>
            <div v-if="!isFirefox()" class="cert-test-row">
                <button type="button" class="eb-button eb-button-primary" :disabled="isTestingCert" @click="testCertificate">{{ t('WIZARD.HTTPS.ACTION.TEST') }}</button>
                <span v-if="isTestingCert" class="eb-spinner small-spinner" role="status"></span>
                <span v-if="currentCertificateInstalled" class="cert-success"><img src="/img/icons/ic_check_circle.svg" class="content-ok" alt="">{{ t('WIZARD.HTTPS.LABEL_CERT_SUCCESS') }}</span>
                <span v-if="currentCertificateFailed" class="cert-failure"><img src="/img/icons/ic_error.svg" class="content-error" alt="">{{ t('WIZARD.HTTPS.LABEL_CERT_FAIL') }}</span>
            </div>
            <p v-if="currentCertificateInstalled">{{ t('WIZARD.HTTPS.MAC_TEST_CERT.NOTE') }}</p>
            <div v-if="currentCertificateFailed" class="cert-fail-text">
                <span>{{ t('WIZARD.HTTPS.CERT_TEST_FAIL.TEXT_FAIL') }}</span>
                <span>{{ t('WIZARD.HTTPS.CERT_TEST_FAIL.TEXT_FAIL_SUPPORT_PRE') }}</span>
                <a :href="t('WIZARD.HTTPS.CERT_TEST_FAIL.TEXT_FAIL_SUPPORT_MAIL')" target="_blank" rel="noopener noreferrer">{{ t('WIZARD.HTTPS.CERT_TEST_FAIL.TEXT_FAIL_SUPPORT_TEXT') }}</a>
                <span>{{ t('WIZARD.HTTPS.CERT_TEST_FAIL.TEXT_FAIL_SUPPORT_POST') }}</span>
            </div>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="backToDashboard">{{ t('WIZARD.HTTPS.ACTION.CANCEL') }}</button>
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.HTTPS.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" @click="nextStep">{{ t('WIZARD.HTTPS.ACTION.CONTINUE') }}</button>
            </div>
        </div>

        <!-- Step 7 Windows -->
        <div v-if="currentStep === 7 && isWindows()" class="wizard-step">
            <h3>{{ t('WIZARD.HTTPS.WIN_TEST_CERT.TITLE') }}</h3>
            <ul>
                <li>{{ t('WIZARD.HTTPS.WIN_TEST_CERT.STEP_7') }}</li>
                <li>{{ t('WIZARD.HTTPS.WIN_TEST_CERT.STEP_8') }}</li>
                <li>{{ t('WIZARD.HTTPS.WIN_TEST_CERT.STEP_9') }}</li>
            </ul>
            <div v-if="!isFirefox()" class="cert-test-row">
                <button type="button" class="eb-button eb-button-primary" :disabled="isTestingCert" @click="testCertificate">{{ t('WIZARD.HTTPS.ACTION.TEST') }}</button>
                <span v-if="isTestingCert" class="eb-spinner small-spinner" role="status"></span>
                <span v-if="currentCertificateInstalled" class="cert-success"><img src="/img/icons/ic_check_circle.svg" class="content-ok" alt="">{{ t('WIZARD.HTTPS.LABEL_CERT_SUCCESS') }}</span>
                <span v-if="currentCertificateFailed" class="cert-failure"><img src="/img/icons/ic_error.svg" class="content-error" alt="">{{ t('WIZARD.HTTPS.LABEL_CERT_FAIL') }}</span>
            </div>
            <p v-if="currentCertificateInstalled">{{ t('WIZARD.HTTPS.WIN_TEST_CERT.NOTE') }}</p>
            <div v-if="currentCertificateFailed" class="cert-fail-text">
                <span>{{ t('WIZARD.HTTPS.CERT_TEST_FAIL.TEXT_FAIL') }}</span>
                <span>{{ t('WIZARD.HTTPS.CERT_TEST_FAIL.TEXT_FAIL_SUPPORT_PRE') }}</span>
                <a :href="t('WIZARD.HTTPS.CERT_TEST_FAIL.TEXT_FAIL_SUPPORT_MAIL')" target="_blank" rel="noopener noreferrer">{{ t('WIZARD.HTTPS.CERT_TEST_FAIL.TEXT_FAIL_SUPPORT_TEXT') }}</a>
                <span>{{ t('WIZARD.HTTPS.CERT_TEST_FAIL.TEXT_FAIL_SUPPORT_POST') }}</span>
            </div>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="backToDashboard">{{ t('WIZARD.HTTPS.ACTION.CANCEL') }}</button>
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.HTTPS.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" @click="nextStep">{{ t('WIZARD.HTTPS.ACTION.CONTINUE') }}</button>
            </div>
        </div>

        <!-- Step 7 iOS -->
        <div v-if="currentStep === 7 && isIos()" class="wizard-step">
            <h3>{{ t('WIZARD.HTTPS.IOS_TEST_CERT.TITLE') }}</h3>
            <p>{{ t('WIZARD.HTTPS.IOS_TEST_CERT.EXPLAIN') }}</p>
            <ol>
                <li>{{ t('WIZARD.HTTPS.IOS_TEST_CERT.STEP_1') }}</li>
                <li>{{ t('WIZARD.HTTPS.IOS_TEST_CERT.STEP_2') }}</li>
            </ol>
            <div v-if="!isFirefox()" class="cert-test-row">
                <button type="button" class="eb-button eb-button-primary" :disabled="isTestingCert" @click="testCertificate">{{ t('WIZARD.HTTPS.ACTION.TEST') }}</button>
                <span v-if="isTestingCert" class="eb-spinner small-spinner" role="status"></span>
                <span v-if="currentCertificateInstalled" class="cert-success"><img src="/img/icons/ic_check_circle.svg" class="content-ok" alt="">{{ t('WIZARD.HTTPS.LABEL_CERT_SUCCESS') }}</span>
                <span v-if="currentCertificateFailed" class="cert-failure"><img src="/img/icons/ic_error.svg" class="content-error" alt="">{{ t('WIZARD.HTTPS.LABEL_CERT_FAIL') }}</span>
            </div>
            <p v-if="currentCertificateInstalled">{{ t('WIZARD.HTTPS.IOS_TEST_CERT.NOTE') }}</p>
            <div v-if="currentCertificateFailed" class="cert-fail-text">
                <span>{{ t('WIZARD.HTTPS.CERT_TEST_FAIL.TEXT_FAIL') }}</span>
                <span>{{ t('WIZARD.HTTPS.CERT_TEST_FAIL.TEXT_FAIL_SUPPORT_PRE') }}</span>
                <a :href="t('WIZARD.HTTPS.CERT_TEST_FAIL.TEXT_FAIL_SUPPORT_MAIL')" target="_blank" rel="noopener noreferrer">{{ t('WIZARD.HTTPS.CERT_TEST_FAIL.TEXT_FAIL_SUPPORT_TEXT') }}</a>
                <span>{{ t('WIZARD.HTTPS.CERT_TEST_FAIL.TEXT_FAIL_SUPPORT_POST') }}</span>
            </div>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.HTTPS.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" @click="close">{{ t('WIZARD.HTTPS.ACTION.FINISH') }}</button>
            </div>
        </div>

        <!-- Step 7 Android -->
        <div v-if="currentStep === 7 && isAndroid()" class="wizard-step">
            <h3>{{ t('WIZARD.HTTPS.ANDROID_TEST_CERT.TITLE') }}</h3>
            <ol start="5">
                <li>
                    <span>{{ t('WIZARD.HTTPS.ANDROID_TEST_CERT.STEP_6') }}</span>
                    <a class="eb-button eb-button-secondary" :href="getCertificateDownloadUrl()" @click="loadCertificate">{{ t('WIZARD.HTTPS.ACTION.DOWNLOAD_CERT') }}</a>
                </li>
                <li>{{ t('WIZARD.HTTPS.ANDROID_TEST_CERT.STEP_7') }}</li>
                <li>{{ t('WIZARD.HTTPS.ANDROID_TEST_CERT.STEP_8') }}</li>
                <li>{{ t('WIZARD.HTTPS.ANDROID_TEST_CERT.STEP_9') }}</li>
                <li>{{ t('WIZARD.HTTPS.ANDROID_TEST_CERT.STEP_10') }}</li>
            </ol>
            <div v-if="!isFirefox()" class="cert-test-row">
                <button type="button" class="eb-button eb-button-primary" :disabled="isTestingCert" @click="testCertificate">{{ t('WIZARD.HTTPS.ACTION.TEST') }}</button>
                <span v-if="isTestingCert" class="eb-spinner small-spinner" role="status"></span>
                <span v-if="currentCertificateInstalled" class="cert-success"><img src="/img/icons/ic_check_circle.svg" class="content-ok" alt="">{{ t('WIZARD.HTTPS.LABEL_CERT_SUCCESS') }}</span>
                <span v-if="currentCertificateFailed" class="cert-failure"><img src="/img/icons/ic_error.svg" class="content-error" alt="">{{ t('WIZARD.HTTPS.LABEL_CERT_FAIL') }}</span>
            </div>
            <p v-if="currentCertificateInstalled">{{ t('WIZARD.HTTPS.ANDROID_TEST_CERT.NOTE') }}</p>
            <div v-if="currentCertificateFailed" class="cert-fail-text">
                <span>{{ t('WIZARD.HTTPS.CERT_TEST_FAIL.TEXT_FAIL') }}</span>
                <span>{{ t('WIZARD.HTTPS.CERT_TEST_FAIL.TEXT_FAIL_SUPPORT_PRE') }}</span>
                <a :href="t('WIZARD.HTTPS.CERT_TEST_FAIL.TEXT_FAIL_SUPPORT_MAIL')" target="_blank" rel="noopener noreferrer">{{ t('WIZARD.HTTPS.CERT_TEST_FAIL.TEXT_FAIL_SUPPORT_TEXT') }}</a>
                <span>{{ t('WIZARD.HTTPS.CERT_TEST_FAIL.TEXT_FAIL_SUPPORT_POST') }}</span>
            </div>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.HTTPS.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" @click="close">{{ t('WIZARD.HTTPS.ACTION.FINISH') }}</button>
            </div>
        </div>

        <!-- Step 8 -->
        <div v-if="currentStep === 8" class="wizard-step">
            <h3>{{ t('WIZARD.HTTPS.FINISH.TITLE') }}</h3>
            <p>{{ t('WIZARD.HTTPS.FINISH.TEXT_1') }}</p>
            <p>{{ t('WIZARD.HTTPS.FINISH.TEXT_2') }}</p>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.HTTPS.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" @click="close">{{ t('WIZARD.HTTPS.ACTION.DONE') }}</button>
            </div>
        </div>

        <!-- Step 9 -->
        <div v-if="currentStep === 9" class="wizard-step">
            <h3>{{ t('WIZARD.HTTPS.ALREADY_INSTALLED.TITLE') }}</h3>
            <template v-if="!isFirefox()">
                <p>{{ t('WIZARD.HTTPS.ALREADY_INSTALLED.TEXT_1') }}</p>
                <p>{{ t('WIZARD.HTTPS.ALREADY_INSTALLED.TEXT_2') }}</p>
            </template>
            <template v-else>
                <div v-if="!isOther()">
                    <p>{{ t('WIZARD.HTTPS.ALREADY_INSTALLED.TEXT_1_FIREFOX') }}</p>
                    <p>
                        <RichText :text="t('WIZARD.HTTPS.ALREADY_INSTALLED.TEXT_2_FIREFOX')" />
                        <a class="orange-link" href="#" @click.prevent="nextStep">
                            <RichText :text="t('WIZARD.HTTPS.ALREADY_INSTALLED.TEXT_2_FIREFOX_LINK')" />
                        </a>
                    </p>
                </div>
                <div v-else>
                    <p>
                        <span>{{ t('WIZARD.HTTPS.ALREADY_INSTALLED.TEXT_1_FIREFOX') }}</span>
                        <RichText :text="t('WIZARD.HTTPS.ALREADY_INSTALLED.TEXT_2_FIREFOX')" />
                        <RichText :text="t('WIZARD.HTTPS.ALREADY_INSTALLED.TEXT_2_FIREFOX_LINK')" />
                    </p>
                    <p>{{ t('WIZARD.HTTPS.NO_WIZARD.TEXT_1') }}</p>
                    <a class="eb-button eb-button-secondary" :href="getCertificateDownloadUrl()">{{ t('WIZARD.HTTPS.ACTION.DOWNLOAD_CERT') }}</a>
                </div>
            </template>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-secondary" @click="prevStep">{{ t('WIZARD.HTTPS.ACTION.BACK') }}</button>
                <button type="button" class="eb-button eb-button-primary" @click="close">{{ t('WIZARD.HTTPS.ACTION.DONE') }}</button>
            </div>
        </div>

        <!-- Step 10 -->
        <div v-if="currentStep === STEP_NO_WIZARD" class="wizard-step">
            <h3>{{ t('WIZARD.HTTPS.NO_WIZARD.TITLE') }}</h3>
            <p>{{ t('WIZARD.HTTPS.NO_WIZARD.TEXT_1') }}</p>
            <a class="eb-button eb-button-secondary" :href="getCertificateDownloadUrl()">{{ t('WIZARD.HTTPS.ACTION.DOWNLOAD_CERT') }}</a>
            <div class="wizard-actions-row wizard-actions-end">
                <button type="button" class="eb-button eb-button-primary" @click="close">{{ t('WIZARD.HTTPS.ACTION.DONE') }}</button>
            </div>
        </div>
    </WizardPage>
</template>
