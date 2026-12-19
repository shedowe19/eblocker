<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, reactive, ref } from 'vue';
import { settingsContextKey } from '../../context';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const ssl = reactive<Record<string, any>>({ enabled: true, certificatesReady: false, renewalCertificateReady: false, display: {} });
const caOptions = ref<Record<string, any> | undefined>(undefined);

const renewName = computed(() => ssl.display.renewalCn || '');
const renewNotBefore = computed(() => ssl.display.renewalValidityNotBefore || '');
const renewNotAfter = computed(() => ssl.display.renewalValidityNotAfter || '');
const currentName = computed(() => ssl.display.cn || '');
const currentNotBefore = computed(() => ssl.display.validityNotBefore || '');
const currentNotAfter = computed(() => ssl.display.validityNotAfter || '');

function sync(): void {
    Object.assign(ssl, ctx.ssl.getSslSettings());
    if (!ssl.display) {
        ssl.display = {};
    }
}

async function refresh(): Promise<void> {
    await Promise.all([
        ctx.ssl.getUpdatedSettingsRenewalStatus().catch(() => undefined),
        ctx.ssl.getSslCertStatus().catch(() => undefined)
    ]);
    sync();
}

async function loadAll(): Promise<void> {
    await Promise.all([
        ctx.ssl.getUpdatedSettingsRenewalStatus().catch(() => undefined),
        ctx.ssl.getSslCertStatus().catch(() => undefined),
        ctx.ssl.getRootCaOptions().then((response) => {
            caOptions.value = response.data;
        }).catch(() => undefined),
        ctx.ssl.getStatus().catch(() => undefined)
    ]);
    sync();
}

function createNewRootCA(): void {
    const savedStep = ssl.step;
    const savedCertificatesReady = ssl.certificatesReady;
    const savedGenerateCa = ssl.generateCa;
    const savedRenew = ssl.renew;
    ssl.step = 0;
    ssl.certificatesReady = false;
    ssl.generateCa = true;
    ssl.renew = true;
    ctx.ssl.setSslSettings(JSON.parse(JSON.stringify(ssl)) as any);
    ctx.ssl.getRootCa().then(() => {
        sync();
        const dialogSsl = JSON.parse(JSON.stringify(ctx.ssl.getSslSettings()));
        dialogSsl.renew = true;
        ctx.dialogService.openSslWizard(dialogSsl, caOptions.value).then((result: Record<string, any>) => {
            if (result) {
                ctx.ssl.setSslSettings(result as any);
            }
            return refresh();
        }).catch((cancelled: Record<string, any>) => {
            ssl.step = savedStep;
            ssl.certificatesReady = savedCertificatesReady;
            ssl.generateCa = savedGenerateCa;
            ssl.renew = savedRenew;
            if (cancelled && typeof cancelled === 'object') {
                Object.assign(ssl, cancelled);
            }
            ssl.step = savedStep;
            ssl.certificatesReady = savedCertificatesReady;
            ssl.generateCa = savedGenerateCa;
            ssl.renew = savedRenew;
            ctx.ssl.setSslSettings(JSON.parse(JSON.stringify(ssl)) as any);
            sync();
        });
    }).catch(() => undefined);
}

onMounted(loadAll);
</script>

<template>
    <div class="settings-child-view settings-ssl-view">
        <HelpIcon template="app/components/ssl/certificate/help-ssl-cert.template.html" />
        <div v-if="ssl.enabled" class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.SSL_CERTIFICATE.EXPLAIN_WIZARD') }}</h3>
            <div class="settings-inline-actions">
                <a class="eb-button eb-button-primary" :class="{ disabled: !ssl.certificatesReady }"
                   :href="i18n.t('ADMINCONSOLE.SSL_CERTIFICATE.URL.WIZARD')" target="_blank" rel="noopener noreferrer">
                    {{ i18n.t('ADMINCONSOLE.SSL_CERTIFICATE.ACTION.HTTPS_WIZARD') }}
                </a>
                <a class="eb-button eb-button-flat" :href="i18n.t('ADMINCONSOLE.SSL_CERTIFICATE.URL.TUTORIAL')" target="_blank" rel="noopener noreferrer">
                    {{ i18n.t('ADMINCONSOLE.SSL_CERTIFICATE.ACTION.TUTORIALS') }}
                </a>
            </div>
        </div>
        <div class="config-frame">
            <div class="settings-cert-grid">
                <div v-if="ssl.renewalCertificateReady" class="settings-cert-column">
                    <h4>{{ i18n.t('ADMINCONSOLE.SSL_CERTIFICATE.RENEWAL_TITLE') }}</h4>
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.SSL_CERTIFICATE.RENEWAL_CN') }}</span>
                        <span class="settings-value">{{ renewName }}</span>
                    </div>
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.SSL_CERTIFICATE.RENEWAL_VNB') }}</span>
                        <span class="settings-value">{{ renewNotBefore }}</span>
                    </div>
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.SSL_CERTIFICATE.RENEWAL_VNA') }}</span>
                        <span class="settings-value">{{ renewNotAfter }}</span>
                    </div>
                    <a class="eb-button eb-button-secondary" href="/api/ssl/renewalCertificate.crt" download>
                        {{ i18n.t('ADMINCONSOLE.SSL_CERTIFICATE.ACTION.DOWNLOAD_CERT') }}
                    </a>
                </div>
                <div class="settings-cert-column">
                    <h4>{{ i18n.t(ssl.renewalCertificateReady
                        ? 'ADMINCONSOLE.SSL_CERTIFICATE.EXPIRING_TITLE'
                        : 'ADMINCONSOLE.SSL_CERTIFICATE.CURRENT_TITLE') }}</h4>
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.SSL_CERTIFICATE.CURRENT_CN') }}</span>
                        <span class="settings-value">{{ currentName }}</span>
                    </div>
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.SSL_CERTIFICATE.CURRENT_VNB') }}</span>
                        <span class="settings-value">{{ currentNotBefore }}</span>
                    </div>
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.SSL_CERTIFICATE.CURRENT_VNA') }}</span>
                        <span class="settings-value">{{ currentNotAfter }}</span>
                    </div>
                    <a class="eb-button eb-button-secondary" href="/api/ssl/caCertificate.crt" download>
                        {{ i18n.t('ADMINCONSOLE.SSL_CERTIFICATE.ACTION.DOWNLOAD_CERT') }}
                    </a>
                </div>
            </div>
        </div>
        <div class="config-frame">
            <h4>{{ i18n.t('ADMINCONSOLE.SSL_CERTIFICATE.RENEWAL_AUTOMATIC') }}</h4>
            <p>{{ i18n.t('ADMINCONSOLE.SSL_CERTIFICATE.RENEWAL_INFO_1', { caRenewWeeks: ssl.caRenewWeeks }) }}</p>
            <p>{{ i18n.t('ADMINCONSOLE.SSL_CERTIFICATE.RENEWAL_INFO_2') }}</p>
            <button v-if="ssl.enabled" type="button" class="eb-button eb-button-danger-outline" :disabled="!ssl.certificatesReady" @click="createNewRootCA">
                {{ i18n.t('ADMINCONSOLE.SSL_CERTIFICATE.ACTION.RENEW_CERTIFICATE') }}
            </button>
        </div>
    </div>
</template>
