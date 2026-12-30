<script setup lang="ts">
import { inject, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import {
    SSL_CA_DOWNLOAD_PATH,
    SSL_CA_FIREFOX_DOWNLOAD_PATH,
    developerErrorKey,
    type DeveloperCertificateInfo
} from '../../services/developer';
import { formatLocaleDate } from '../../services/utils';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const REGENERATE_RECOVERY_ATTEMPTS = 3;
const REGENERATE_RECOVERY_DELAY_MS = 1000;

const info = ref<DeveloperCertificateInfo | null>(null);
const loading = ref(true);
const error = ref('');
const actionError = ref('');
const busy = ref<'regenerate' | 'clear' | ''>('');
const downloading = ref(false);

function normalizeCertificateInfo(value: unknown): DeveloperCertificateInfo | null {
    if (!value || typeof value !== 'object') {
        return null;
    }
    const record = value as Record<string, unknown>;
    if (typeof record.subject !== 'string') {
        return null;
    }
    return {
        subject: record.subject,
        sha256Fingerprint: typeof record.sha256Fingerprint === 'string' ? record.sha256Fingerprint : '',
        serial: typeof record.serial === 'string' ? record.serial : String(record.serial ?? ''),
        notBefore: typeof record.notBefore === 'number' ? record.notBefore : 0,
        notAfter: typeof record.notAfter === 'number' ? record.notAfter : 0,
        pemAvailable: record.pemAvailable !== false
    };
}

function formatDate(value: number): string {
    return formatLocaleDate(value, 'ADMINCONSOLE.DEVELOPER.CERTIFICATES.DATE_FORMAT', i18n);
}

async function loadCertificates(): Promise<void> {
    loading.value = true;
    error.value = '';
    try {
        const response = await ctx.developer.getCertificates();
        info.value = normalizeCertificateInfo(response ? response.data : undefined);
    } catch (err) {
        error.value = developerErrorKey(err);
    } finally {
        loading.value = false;
    }
}

async function downloadCertificate(path: string, filename: string): Promise<void> {
    if (downloading.value) {
        return;
    }
    downloading.value = true;
    actionError.value = '';
    try {
        await ctx.fileDownload.download(path, filename);
    } catch (err) {
        actionError.value = 'ADMINCONSOLE.DEVELOPER.CERTIFICATES.DOWNLOAD_FAILED';
        ctx.notifications.error('ADMINCONSOLE.DEVELOPER.CERTIFICATES.DOWNLOAD_FAILED');
    } finally {
        downloading.value = false;
    }
}

function delay(ms: number): Promise<void> {
    return new Promise((resolve) => setTimeout(resolve, ms));
}

async function recoverRegeneratedCertificates(previousFingerprint: string): Promise<DeveloperCertificateInfo | null> {
    for (let attempt = 0; attempt < REGENERATE_RECOVERY_ATTEMPTS; attempt += 1) {
        await delay(REGENERATE_RECOVERY_DELAY_MS);
        try {
            const response = await ctx.developer.getCertificates();
            const updated = normalizeCertificateInfo(response ? response.data : undefined);
            if (updated && updated.sha256Fingerprint !== ''
                && updated.sha256Fingerprint !== previousFingerprint) {
                return updated;
            }
        } catch (err) {
            // Retry until the reconnect window is exhausted.
        }
    }
    return null;
}

async function regenerateCa(): Promise<void> {
    if (busy.value !== '') {
        return;
    }
    actionError.value = '';
    try {
        await ctx.dialogService.confirm({
            titleKey: 'ADMINCONSOLE.DEVELOPER.CERTIFICATES.REGENERATE_CONFIRM.TITLE',
            textKey: 'ADMINCONSOLE.DEVELOPER.CERTIFICATES.REGENERATE_CONFIRM.TEXT',
            okKey: 'ADMINCONSOLE.DEVELOPER.CERTIFICATES.REGENERATE_CONFIRM.OK',
            cancelKey: 'ADMINCONSOLE.DEVELOPER.CERTIFICATES.REGENERATE_CONFIRM.CANCEL',
            danger: true
        });
    } catch (cancelled) {
        return;
    }
    busy.value = 'regenerate';
    const previousFingerprint = info.value ? info.value.sha256Fingerprint : '';
    try {
        const response = await ctx.developer.regenerateCa();
        const updated = normalizeCertificateInfo(response ? response.data : undefined);
        if (updated) {
            info.value = updated;
        }
        error.value = '';
        ctx.notifications.info('ADMINCONSOLE.DEVELOPER.CERTIFICATES.REGENERATED');
    } catch (err) {
        const recovered = await recoverRegeneratedCertificates(previousFingerprint);
        if (recovered) {
            info.value = recovered;
            error.value = '';
            actionError.value = '';
            ctx.notifications.info('ADMINCONSOLE.DEVELOPER.CERTIFICATES.REGENERATED');
            return;
        }
        const key = developerErrorKey(err);
        actionError.value = key;
        ctx.notifications.error(key);
    } finally {
        busy.value = '';
    }
}

async function clearCertificateCache(): Promise<void> {
    if (busy.value !== '') {
        return;
    }
    actionError.value = '';
    busy.value = 'clear';
    try {
        await ctx.developer.clearCertificateCache();
        ctx.notifications.info('ADMINCONSOLE.DEVELOPER.CERTIFICATES.CACHE_CLEARED');
    } catch (err) {
        const key = developerErrorKey(err);
        actionError.value = key;
        ctx.notifications.error(key);
    } finally {
        busy.value = '';
    }
}

onMounted(loadCertificates);
</script>

<template>
    <div class="settings-developer-certificates settings-developer-tab">
        <div class="config-frame">
            <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.CERTIFICATES.TITLE') }}</h4>
            <p v-if="loading" class="settings-info-text" role="status">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.COMMON.LOADING') }}
            </p>
            <p v-if="error" class="settings-field-error" role="alert">{{ i18n.t(error) }}</p>
            <template v-if="info">
                <div class="settings-definition-grid">
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.CERTIFICATES.SUBJECT') }}</span>
                        <span class="settings-value settings-break">{{ info.subject }}</span>
                    </div>
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.CERTIFICATES.SERIAL') }}</span>
                        <span class="settings-value settings-break">{{ info.serial }}</span>
                    </div>
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.CERTIFICATES.FINGERPRINT') }}</span>
                        <span class="settings-value settings-break settings-developer-fingerprint">{{ info.sha256Fingerprint }}</span>
                    </div>
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.CERTIFICATES.VALID_FROM') }}</span>
                        <span class="settings-value">{{ formatDate(info.notBefore) }}</span>
                    </div>
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.CERTIFICATES.VALID_UNTIL') }}</span>
                        <span class="settings-value">{{ formatDate(info.notAfter) }}</span>
                    </div>
                </div>
            </template>
            <p v-else-if="!loading && !error" class="settings-info-text">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.CERTIFICATES.NO_CA') }}
            </p>
            <div class="settings-inline-actions settings-developer-certificate-downloads">
                <button
                    type="button"
                    class="eb-button eb-button-secondary"
                    :disabled="downloading || !info || info.pemAvailable === false"
                    @click="downloadCertificate(SSL_CA_DOWNLOAD_PATH, 'eblocker-ca.crt')"
                >
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.CERTIFICATES.DOWNLOAD_PEM') }}
                </button>
                <button
                    type="button"
                    class="eb-button eb-button-secondary"
                    :disabled="downloading || !info || info.pemAvailable === false"
                    @click="downloadCertificate(SSL_CA_FIREFOX_DOWNLOAD_PATH, 'eblocker-ca-firefox.crt')"
                >
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.CERTIFICATES.DOWNLOAD_FIREFOX') }}
                </button>
            </div>
        </div>

        <div class="config-frame">
            <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.CERTIFICATES.ACTIONS_TITLE') }}</h4>
            <p v-if="actionError" class="settings-field-error" role="alert">{{ i18n.t(actionError) }}</p>
            <div class="settings-inline-actions">
                <button
                    type="button"
                    class="eb-button eb-button-danger-outline"
                    :disabled="busy !== ''"
                    @click="regenerateCa"
                >
                    {{ busy === 'regenerate'
                        ? i18n.t('ADMINCONSOLE.DEVELOPER.CERTIFICATES.REGENERATING')
                        : i18n.t('ADMINCONSOLE.DEVELOPER.CERTIFICATES.REGENERATE') }}
                </button>
                <button
                    type="button"
                    class="eb-button eb-button-secondary"
                    :disabled="busy !== ''"
                    @click="clearCertificateCache"
                >
                    {{ busy === 'clear'
                        ? i18n.t('ADMINCONSOLE.DEVELOPER.CERTIFICATES.CLEARING_CACHE')
                        : i18n.t('ADMINCONSOLE.DEVELOPER.CERTIFICATES.CLEAR_CACHE') }}
                </button>
            </div>
        </div>
    </div>
</template>

<style scoped>
.settings-developer-tab {
    display: flex;
    flex-direction: column;
    gap: 16px;
}

.settings-developer-fingerprint {
    font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
    font-size: 0.85rem;
}

.settings-developer-certificate-downloads {
    margin-top: 12px;
}
</style>
