<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { inject, onMounted, reactive, ref } from 'vue';
import { settingsContextKey } from '../../context';
import type { DeviceData } from '../../types';
import HelpIcon from '../HelpIcon.vue';
import SafeRichText from '../SafeRichText.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const ssl = reactive<Record<string, any>>({ enabled: true, certificatesReady: false, renewalCertificateReady: false, display: {} });
const ataEnabled = ref(false);
const devices = ref<DeviceData[]>([]);
const caOptions = ref<Record<string, any> | undefined>(undefined);
const loading = ref(false);
let sslRequestId = 0;
let ataRequestId = 0;
let ataSaved = false;

function syncFromService(): void {
    const settings = ctx.ssl.getSslSettings();
    Object.keys(ssl).forEach((key) => {
        if (!(key in settings)) {
            delete (ssl as Record<string, any>)[key];
        }
    });
    Object.assign(ssl, settings);
    if (!ssl.display) {
        ssl.display = {};
    }
}

function loadRenewalCertificateStatus(): Promise<void> {
    return ctx.ssl.getUpdatedSettingsRenewalStatus().then(() => {
        syncFromService();
    }).catch(() => undefined);
}

function isDeviceActive(device: DeviceData): boolean {
    return !device.isEblocker && !device.isGateway && (device.enabled === true || device.paused === true);
}

function sendSSLStateToBackend(enabled: boolean, caOpts?: unknown): void {
    const requestId = ++sslRequestId;
    loading.value = true;
    ctx.ssl.setStatus({ enabled, caOptions: caOpts }).then(() => {
        if (requestId !== sslRequestId) {
            return undefined;
        }
        return refreshAll();
    }).catch((error) => {
        if (requestId !== sslRequestId) {
            return;
        }
        ctx.notifications.error('ADMINCONSOLE.SERVICE.SSL.ERROR_SERVICE_SSL_GET_STATUS', error);
        syncFromService();
    }).finally(() => {
        if (requestId === sslRequestId) {
            loading.value = false;
        }
    });
}

function refreshAll(): Promise<void> {
    return Promise.all([
        ctx.ssl.getStatus(true).catch(() => undefined),
        loadRenewalCertificateStatus(),
        ctx.ssl.getSslCertStatus().catch(() => undefined)
    ]).then(() => {
        syncFromService();
        ctx.router.setDynamicFlags({ sslEnabled: ssl.enabled === true });
    });
}

function showWarningDialog(): void {
    ctx.dialogService.openSslWizard(JSON.parse(JSON.stringify(ssl)), caOptions.value).then((result: Record<string, any>) => {
        if (result) {
            ctx.ssl.setSslSettings(result as any);
            syncFromService();
            loadRenewalCertificateStatus().then(() => {
                ctx.ssl.getSslCertStatus().catch(() => undefined).then(() => {
                    ctx.ssl.getStatus(true).catch(() => undefined).then(() => {
                        syncFromService();
                        ctx.router.setDynamicFlags({ sslEnabled: ssl.enabled === true });
                    });
                });
            });
        }
    }).catch(() => {
        syncFromService();
    });
}

function setSSLState(): void {
    if (ssl.enabled) {
        ssl.step = 0;
        ssl.generateCa = !ssl.certificatesReady;
        ssl.renew = false;
        showWarningDialog();
        return;
    }
    const patternDevice = devices.value.some((device) => isDeviceActive(device) && device.filterMode === 'ADVANCED');
    const controlBarOn = devices.value.some((device) => isDeviceActive(device) && device.iconMode !== 'OFF');
    if (patternDevice || controlBarOn) {
        let textKey: string | undefined;
        if (patternDevice && !controlBarOn) {
            textKey = 'ADMINCONSOLE.DIALOG.SSL_DISABLE_WARNING.TEXT_IS_PATTERN';
        } else if (controlBarOn && !patternDevice) {
            textKey = 'ADMINCONSOLE.DIALOG.SSL_DISABLE_WARNING.TEXT_HAS_ICON';
        } else {
            textKey = 'ADMINCONSOLE.DIALOG.SSL_DISABLE_WARNING.TEXT_BOTH';
        }
        ctx.dialogService.information({
            titleKey: 'ADMINCONSOLE.DIALOG.SSL_DISABLE_WARNING.TITLE',
            textKey,
            additionalTextKey: 'ADMINCONSOLE.DIALOG.SSL_DISABLE_WARNING.TEXT_CLOAKING_ON',
            okKey: 'ADMINCONSOLE.DIALOG.SSL_DISABLE_WARNING.ACTION.OK'
        }).then(() => {
            sendSSLStateToBackend(false);
        }).catch(() => {
            syncFromService();
        });
    } else {
        sendSSLStateToBackend(false);
    }
}

function toggleATAState(): void {
    const requestId = ++ataRequestId;
    const requested = ataEnabled.value === true;
    ctx.ssl.setAtaStatus(requested).then((response) => {
        if (requestId !== ataRequestId) {
            return;
        }
        ataEnabled.value = response === true;
        ataSaved = ataEnabled.value;
    }).catch(() => {
        if (requestId !== ataRequestId) {
            return;
        }
        ataEnabled.value = ataSaved;
    });
}

onMounted(async () => {
    loading.value = true;
    try {
        const [statusResponse] = await Promise.all([
            ctx.ssl.getStatus(true),
            ctx.ssl.getUpdatedSettingsRenewalStatus().catch(() => undefined),
            ctx.ssl.getSslCertStatus().catch(() => undefined),
            ctx.ssl.getRootCaOptions().then((response) => {
                caOptions.value = response.data;
            }).catch(() => undefined),
            ctx.ssl.getSslErrorRecordingEnabled().catch(() => undefined),
            ctx.device.getAll(true).then((response) => {
                devices.value = response.data;
            }).catch(() => undefined),
            ctx.ssl.getAtaStatus().then((status) => {
                ataEnabled.value = status === true;
                ataSaved = ataEnabled.value;
            }).catch(() => undefined)
        ]);
        if (statusResponse) {
            ssl.enabled = statusResponse.data === true;
        }
        syncFromService();
        ctx.router.setDynamicFlags({ sslEnabled: ssl.enabled === true });
    } catch (e) {
        syncFromService();
    } finally {
        loading.value = false;
    }
});
</script>

<template>
    <div class="settings-child-view settings-ssl-view">
        <HelpIcon template="app/components/ssl/status/help-ssl-status.template.html" />
        <div class="config-frame">
            <label class="settings-switch-row">
                <input v-model="ssl.enabled" type="checkbox" :disabled="loading" @change="setSSLState">
                <span>{{ i18n.t(ssl.enabled ? 'ADMINCONSOLE.SSL_STATUS.SWITCH.SSL_ON' : 'ADMINCONSOLE.SSL_STATUS.SWITCH.SSL_OFF') }}</span>
            </label>
            <template v-if="ssl.enabled">
                <label class="settings-switch-row">
                    <input v-model="ataEnabled" type="checkbox" @change="toggleATAState">
                    <span>{{ i18n.t(ataEnabled ? 'ADMINCONSOLE.SSL_STATUS.SWITCH.ATA_ON' : 'ADMINCONSOLE.SSL_STATUS.SWITCH.ATA_OFF') }}</span>
                </label>
                <p v-if="ataEnabled" class="settings-muted"><SafeRichText :text="i18n.t('ADMINCONSOLE.SSL_STATUS.ATA_TEXT')" /></p>
            </template>
        </div>

        <div v-if="ssl.enabled && !ssl.renewalCertificateReady" class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.SSL_STATUS.IMPORTANT_NOTE') }}</h3>
            <div class="settings-inline-actions">
                <a class="eb-button eb-button-primary" :class="{ disabled: !ssl.certificatesReady }" :href="i18n.t('ADMINCONSOLE.SSL_STATUS.URL.WIZARD')" target="_blank" rel="noopener noreferrer">
                    {{ i18n.t('ADMINCONSOLE.SSL_STATUS.ACTION.HTTPS_WIZARD') }}
                </a>
                <a class="eb-button eb-button-flat" :href="i18n.t('ADMINCONSOLE.SSL_STATUS.URL.TUTORIAL')" target="_blank" rel="noopener noreferrer">
                    {{ i18n.t('ADMINCONSOLE.SSL_STATUS.ACTION.TUTORIALS') }}
                </a>
            </div>
        </div>

        <div v-if="ssl.enabled && ssl.renewalCertificateReady" class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.SSL_STATUS.IMPORTANT_NOTE_RENEWAL') }}</h3>
            <p>
                {{ i18n.t('ADMINCONSOLE.SSL_STATUS.RENEWAL_EXPLANATION_PRE') }}{{ ssl.display.validityNotAfter }}{{ i18n.t('ADMINCONSOLE.SSL_STATUS.RENEWAL_EXPLANATION_POST') }}
            </p>
            <div class="settings-inline-actions">
                <a class="eb-button eb-button-primary" :href="i18n.t('ADMINCONSOLE.SSL_STATUS.URL.WIZARD')" target="_blank" rel="noopener noreferrer">
                    {{ i18n.t('ADMINCONSOLE.SSL_STATUS.ACTION.HTTPS_WIZARD') }}
                </a>
                <a class="eb-button eb-button-flat" :href="i18n.t('ADMINCONSOLE.SSL_STATUS.URL.TUTORIAL')" target="_blank" rel="noopener noreferrer">
                    {{ i18n.t('ADMINCONSOLE.SSL_STATUS.ACTION.TUTORIALS') }}
                </a>
            </div>
        </div>

        <div v-if="ssl.enabled" class="config-frame">
            <h4>{{ i18n.t('ADMINCONSOLE.SSL_STATUS.INFO_TITLE') }}</h4>
            <ol class="settings-info-list">
                <li><SafeRichText :text="i18n.t('ADMINCONSOLE.SSL_STATUS.INFO_1')" /></li>
                <li><SafeRichText :text="i18n.t('ADMINCONSOLE.SSL_STATUS.INFO_2')" /></li>
                <li><SafeRichText :text="i18n.t('ADMINCONSOLE.SSL_STATUS.INFO_4')" /></li>
                <li><SafeRichText :text="i18n.t('ADMINCONSOLE.SSL_STATUS.INFO_3')" /></li>
            </ol>
        </div>

        <div v-if="!ssl.enabled" class="config-frame">
            <span class="settings-muted"><SafeRichText :text="i18n.t('ADMINCONSOLE.SSL_STATUS.LABEL_TEXT_OFF')" /></span>
        </div>
    </div>
</template>
