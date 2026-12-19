<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, reactive, ref } from 'vue';
import type { DialogEntry } from '../../dialog';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { ctx, i18n, resolve, cancel } = useDialog();

const ssl = reactive<Record<string, any>>(JSON.parse(JSON.stringify(props.entry.props.ssl || {})));
const caOptions = reactive<Record<string, any>>(JSON.parse(JSON.stringify(props.entry.props.caOptions || {
    validityInMonths: 24,
    distinguishedName: { commonName: '' }
})));
if (!caOptions.distinguishedName) {
    caOptions.distinguishedName = { commonName: '' };
}
const validityOptions = [6, 12, 24, 36, 48, 60];
if (!caOptions.validityInMonths) {
    caOptions.validityInMonths = 24;
}
if (!caOptions.distinguishedName.commonName) {
    const rootDn = ssl.rootCertificate && ssl.rootCertificate.distinguishedName;
    caOptions.distinguishedName.commonName = (rootDn && rootDn.commonName) || 'eblocker';
}
const step = ref<number>(ssl.renew ? 0 : 0);
const waiting = ref(false);
const error = ref('');
const summary = ref<Record<string, any> | undefined>(undefined);
const certName = computed(() => ssl.rootCertificate && ssl.rootCertificate.distinguishedName
    ? ssl.rootCertificate.distinguishedName.commonName : '');

function cancelDialog(): void {
    cancel(props.entry, ssl);
}

function enableExisting(): void {
    waiting.value = true;
    error.value = '';
    ctx.ssl.setStatus({ enabled: true }).then(() => {
        ssl.enabled = true;
        resolve(props.entry, ssl);
    }).catch(() => {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.ERROR.SERVER_ERROR');
    }).finally(() => {
        waiting.value = false;
    });
}

function validateForm(): boolean {
    if (!caOptions.distinguishedName.commonName || String(caOptions.distinguishedName.commonName).trim() === '') {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.TAB_2.ERROR.NAME_REQUIRED');
        return false;
    }
    if (!caOptions.validityInMonths) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.TAB_2.ERROR.VALID_REQUIRED');
        return false;
    }
    return true;
}

async function finishWithRootCa(): Promise<void> {
    const response = await ctx.ssl.getRootCa();
    const certificate = response.data;
    ssl.rootCertificate = certificate;
    ssl.certificatesReady = true;
    ssl.waitingForCertificates = false;
    summary.value = certificate;
    step.value = 2;
}

async function generateNewCa(): Promise<void> {
    if (waiting.value || !validateForm()) {
        return;
    }
    error.value = '';
    waiting.value = true;
    ssl.waitingForCertificates = true;
    try {
        await ctx.ssl.setRootCa(caOptions);
        await finishWithRootCa();
    } catch (e) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.ERROR.SERVER_ERROR');
    } finally {
        waiting.value = false;
        ssl.waitingForCertificates = false;
    }
}

async function enableNew(): Promise<void> {
    if (waiting.value || !validateForm()) {
        return;
    }
    error.value = '';
    waiting.value = true;
    ssl.waitingForCertificates = true;
    try {
        ssl.enabled = true;
        await ctx.ssl.setStatus({ enabled: true, caOptions });
        await finishWithRootCa();
    } catch (e) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.ERROR.SERVER_ERROR');
    } finally {
        waiting.value = false;
        ssl.waitingForCertificates = false;
    }
}

function closeSummary(): void {
    ssl.step = step.value;
    resolve(props.entry, ssl);
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.TITLE')" dialog-class="settings-ssl-wizard" @dismiss="cancelDialog">
        <div class="settings-dialog-form">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.TITLE') }}</h2>
            <div class="settings-dialog-content">
                <template v-if="step === 0">
                    <template v-if="!ssl.renew">
                        <p>{{ i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.TAB_1.INTRO_1') }}</p>
                        <p>{{ i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.TAB_1.INTRO_2') }}</p>
                        <p>{{ i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.TAB_1.INTRO_3') }}</p>
                    </template>
                    <template v-else>
                        <p>{{ i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.TAB_1.RENEW_TEXT1') }}</p>
                        <p>{{ i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.TAB_1.RENEW_TEXT2') }}</p>
                        <p><strong>{{ i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.TAB_1.LABEL_SSL_COMMON_NAME') }}:</strong> {{ certName }}</p>
                    </template>
                </template>
                <template v-else-if="step === 1">
                    <p>{{ i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.TAB_2.OPTIONS_TEXT') }}</p>
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.TAB_2.LABEL_SSL_COMMON_NAME') }}</span>
                        <input v-model="caOptions.distinguishedName.commonName" class="settings-input" type="text" :disabled="waiting" required>
                    </label>
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.TAB_2.MONTHS_VALID') }}</span>
                        <select v-model.number="caOptions.validityInMonths" class="settings-select" :disabled="waiting">
                            <option v-for="months in validityOptions" :key="months" :value="months">{{ months }}</option>
                        </select>
                    </label>
                    <p v-if="waiting" class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.TAB_2.PLEASE_BE_PATIENT') }}</p>
                </template>
                <template v-else>
                    <p>{{ i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.TAB_3.TEXT') }}</p>
                    <dl class="settings-definition-list">
                        <dt>{{ i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.TAB_3.LABEL_SSL_COMMON_NAME') }}</dt>
                        <dd>{{ summary && summary.distinguishedName ? summary.distinguishedName.commonName : '' }}</dd>
                        <dt>{{ i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.TAB_3.NOT_BEFORE') }}</dt>
                        <dd>{{ summary ? summary.notBefore : '' }}</dd>
                        <dt>{{ i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.TAB_3.NOT_AFTER') }}</dt>
                        <dd>{{ summary ? summary.notAfter : '' }}</dd>
                        <dt>{{ i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.TAB_3.FINGERPRINT_SHA256') }}</dt>
                        <dd class="settings-break">{{ summary ? summary.fingerprintSha256 : '' }}</dd>
                    </dl>
                </template>
                <p v-if="error" class="settings-field-error" role="alert">{{ error }}</p>
            </div>
            <div class="settings-dialog-actions">
                <template v-if="step === 0">
                    <button type="button" class="eb-button eb-button-secondary" @click="cancelDialog">
                        {{ i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.ACTION.CANCEL') }}
                    </button>
                    <button v-if="!ssl.renew && ssl.certificatesReady" type="button" class="eb-button eb-button-primary" :disabled="waiting" @click="enableExisting">
                        {{ i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.ACTION.ENABLE') }}
                    </button>
                    <button v-else type="button" class="eb-button eb-button-primary" @click="step = 1">
                        {{ i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.ACTION.CONTINUE') }}
                    </button>
                </template>
                <template v-else-if="step === 1">
                    <button type="button" class="eb-button eb-button-secondary" :disabled="waiting" @click="step = 0">
                        {{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_LICENSE.ACTION.BACK') }}
                    </button>
                    <button type="button" class="eb-button eb-button-secondary" :disabled="waiting" @click="cancelDialog">
                        {{ i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.ACTION.CANCEL') }}
                    </button>
                    <button v-if="ssl.renew" type="button" class="eb-button eb-button-primary" :disabled="waiting" @click="generateNewCa">
                        {{ i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.ACTION.GENERATE_CERT') }}
                    </button>
                    <button v-else type="button" class="eb-button eb-button-primary" :disabled="waiting" @click="enableNew">
                        {{ i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.ACTION.ENABLE') }}
                    </button>
                </template>
                <template v-else>
                    <button type="button" class="eb-button eb-button-primary" @click="closeSummary">
                        {{ i18n.t('ADMINCONSOLE.DIALOG.SSL_STATUS_WIZARD.ACTION.CLOSE') }}
                    </button>
                </template>
            </div>
        </div>
    </DialogFrame>
</template>
