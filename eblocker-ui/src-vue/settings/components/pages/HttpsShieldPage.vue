<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import type {
    HttpsShieldMode,
    HttpsShieldVirusTotalKeySource,
    HttpsShieldVirusTotalKeyStatus
} from '../../services/httpsShield';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

interface ModeOption {
    value: HttpsShieldMode;
    labelKey: string;
    descriptionKey: string;
}

const MODES: ModeOption[] = [
    {
        value: 'OFF',
        labelKey: 'ADMINCONSOLE.HTTPS_SHIELD.CONTENT_BLOCKER.MODE.OFF.LABEL',
        descriptionKey: 'ADMINCONSOLE.HTTPS_SHIELD.CONTENT_BLOCKER.MODE.OFF.DESCRIPTION'
    },
    {
        value: 'STANDARD',
        labelKey: 'ADMINCONSOLE.HTTPS_SHIELD.CONTENT_BLOCKER.MODE.STANDARD.LABEL',
        descriptionKey: 'ADMINCONSOLE.HTTPS_SHIELD.CONTENT_BLOCKER.MODE.STANDARD.DESCRIPTION'
    },
    {
        value: 'STRICT',
        labelKey: 'ADMINCONSOLE.HTTPS_SHIELD.CONTENT_BLOCKER.MODE.STRICT.LABEL',
        descriptionKey: 'ADMINCONSOLE.HTTPS_SHIELD.CONTENT_BLOCKER.MODE.STRICT.DESCRIPTION'
    }
];

const DOWNLOAD_PROTECTION_MODES: ModeOption[] = [
    {
        value: 'OFF',
        labelKey: 'ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.MODE.OFF.LABEL',
        descriptionKey: 'ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.MODE.OFF.DESCRIPTION'
    },
    {
        value: 'STANDARD',
        labelKey: 'ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.MODE.STANDARD.LABEL',
        descriptionKey: 'ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.MODE.STANDARD.DESCRIPTION'
    },
    {
        value: 'STRICT',
        labelKey: 'ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.MODE.STRICT.LABEL',
        descriptionKey: 'ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.MODE.STRICT.DESCRIPTION'
    }
];

const VIRUSTOTAL_KEY_MIN_LENGTH = 16;
const VIRUSTOTAL_KEY_MAX_LENGTH = 128;
const VIRUSTOTAL_KEY_PATTERN = /^[A-Za-z0-9._-]+$/;

const VIRUSTOTAL_SOURCE_KEYS: Record<HttpsShieldVirusTotalKeySource, string> = {
    UI: 'ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.SOURCE.UI',
    SYSTEM_PROPERTY: 'ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.SOURCE.SYSTEM_PROPERTY',
    ENVIRONMENT: 'ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.SOURCE.ENVIRONMENT',
    KEY_FILE: 'ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.SOURCE.KEY_FILE',
    NONE: 'ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.SOURCE.NONE'
};

const mode = ref<HttpsShieldMode>('OFF');
const mediaAdblockEnabled = ref(false);
const downloadProtectionMode = ref<HttpsShieldMode>('OFF');
const sslEnabled = ref(true);
const loading = ref(true);
const saving = ref(false);
const savingMediaAdblock = ref(false);
const savingDownloadProtection = ref(false);
const virusTotalKeyStatus = ref<HttpsShieldVirusTotalKeyStatus>({ configured: false, source: 'NONE' });
const virusTotalKeyLoading = ref(true);
const virusTotalKeyLoadError = ref(false);
const virusTotalApiKeyInput = ref('');
const virusTotalKeySaving = ref(false);
const virusTotalKeyDeleting = ref(false);
const virusTotalKeyError = ref<string | null>(null);
const virusTotalKeyNotice = ref<string | null>(null);
let lastSavedMode: HttpsShieldMode = 'OFF';
let lastSavedMediaAdblockEnabled = false;
let lastSavedDownloadProtectionMode: HttpsShieldMode = 'OFF';
let modeRequestId = 0;
let mediaAdblockRequestId = 0;
let downloadProtectionRequestId = 0;

const virusTotalKeyBusy = computed(() =>
    virusTotalKeyLoading.value || virusTotalKeySaving.value || virusTotalKeyDeleting.value);
const showRemoveVirusTotalKey = computed(() =>
    !virusTotalKeyLoading.value
    && !virusTotalKeyLoadError.value
    && virusTotalKeyStatus.value.configured
    && virusTotalKeyStatus.value.source === 'UI');
const virusTotalKeyStatusText = computed(() => {
    if (virusTotalKeyLoading.value) {
        return i18n.t('ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.STATUS.LOADING');
    }
    if (virusTotalKeyLoadError.value) {
        return i18n.t('ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.STATUS.LOAD_ERROR');
    }
    if (!virusTotalKeyStatus.value.configured) {
        return i18n.t('ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.STATUS.NOT_CONFIGURED');
    }
    return i18n.t('ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.STATUS.CONFIGURED_WITH_SOURCE', {
        source: i18n.t(VIRUSTOTAL_SOURCE_KEYS[virusTotalKeyStatus.value.source])
    });
});
const virusTotalKeyDescribedBy = computed(() => virusTotalKeyError.value
    ? 'https-shield-virustotal-api-key-help https-shield-virustotal-api-key-error'
    : 'https-shield-virustotal-api-key-help');

function saveDownloadProtectionMode(): void {
    const requestId = ++downloadProtectionRequestId;
    const requestedMode = downloadProtectionMode.value;
    savingDownloadProtection.value = true;
    ctx.httpsShield.setDownloadProtectionMode(requestedMode).then((savedMode) => {
        if (requestId !== downloadProtectionRequestId) {
            return;
        }
        downloadProtectionMode.value = savedMode;
        lastSavedDownloadProtectionMode = savedMode;
        ctx.notifications.info('ADMINCONSOLE.HTTPS_SHIELD.NOTIFICATION.DOWNLOAD_PROTECTION_SAVED');
    }).catch((error) => {
        if (requestId !== downloadProtectionRequestId) {
            return;
        }
        ctx.logger.error('Error saving HTTPS shield download protection mode', error);
        ctx.notifications.error('ADMINCONSOLE.HTTPS_SHIELD.NOTIFICATION.DOWNLOAD_PROTECTION_ERROR_SAVE', error);
        downloadProtectionMode.value = lastSavedDownloadProtectionMode;
    }).finally(() => {
        if (requestId === downloadProtectionRequestId) {
            savingDownloadProtection.value = false;
        }
    });
}

function saveMediaAdblock(): void {
    const requestId = ++mediaAdblockRequestId;
    const requestedEnabled = mediaAdblockEnabled.value;
    savingMediaAdblock.value = true;
    ctx.httpsShield.setMediaAdblockEnabled(requestedEnabled).then((savedEnabled) => {
        if (requestId !== mediaAdblockRequestId) {
            return;
        }
        mediaAdblockEnabled.value = savedEnabled;
        lastSavedMediaAdblockEnabled = savedEnabled;
        ctx.notifications.info('ADMINCONSOLE.HTTPS_SHIELD.NOTIFICATION.MEDIA_ADBLOCK_SAVED');
    }).catch((error) => {
        if (requestId !== mediaAdblockRequestId) {
            return;
        }
        ctx.logger.error('Error saving HTTPS shield media adblock setting', error);
        ctx.notifications.error('ADMINCONSOLE.HTTPS_SHIELD.NOTIFICATION.MEDIA_ADBLOCK_ERROR_SAVE', error);
        mediaAdblockEnabled.value = lastSavedMediaAdblockEnabled;
    }).finally(() => {
        if (requestId === mediaAdblockRequestId) {
            savingMediaAdblock.value = false;
        }
    });
}

function saveMode(): void {
    const requestId = ++modeRequestId;
    const requestedMode = mode.value;
    saving.value = true;
    ctx.httpsShield.setContentBlockerMode(requestedMode).then((savedMode) => {
        if (requestId !== modeRequestId) {
            return;
        }
        mode.value = savedMode;
        lastSavedMode = savedMode;
        ctx.notifications.info('ADMINCONSOLE.HTTPS_SHIELD.NOTIFICATION.CONTENT_BLOCKER_SAVED');
    }).catch((error) => {
        if (requestId !== modeRequestId) {
            return;
        }
        ctx.logger.error('Error saving HTTPS shield content blocker mode', error);
        ctx.notifications.error('ADMINCONSOLE.HTTPS_SHIELD.NOTIFICATION.CONTENT_BLOCKER_ERROR_SAVE', error);
        mode.value = lastSavedMode;
    }).finally(() => {
        if (requestId === modeRequestId) {
            saving.value = false;
        }
    });
}

async function loadVirusTotalKeyStatus(): Promise<void> {
    virusTotalKeyLoading.value = true;
    virusTotalKeyLoadError.value = false;
    try {
        virusTotalKeyStatus.value = await ctx.httpsShield.getVirusTotalKeyStatus();
    } catch {
        virusTotalKeyLoadError.value = true;
    } finally {
        virusTotalKeyLoading.value = false;
    }
}

function virusTotalKeyValidationError(value: string): string | null {
    const trimmed = value.trim();
    if (trimmed.length === 0) {
        return 'ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.ERROR.REQUIRED';
    }
    if (trimmed.length < VIRUSTOTAL_KEY_MIN_LENGTH) {
        return 'ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.ERROR.TOO_SHORT';
    }
    if (trimmed.length > VIRUSTOTAL_KEY_MAX_LENGTH) {
        return 'ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.ERROR.TOO_LONG';
    }
    if (!VIRUSTOTAL_KEY_PATTERN.test(trimmed)) {
        return 'ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.ERROR.INVALID_CHARS';
    }
    return null;
}

async function saveVirusTotalApiKey(): Promise<void> {
    if (virusTotalKeySaving.value || virusTotalKeyDeleting.value) {
        return;
    }
    virusTotalKeyNotice.value = null;
    const trimmed = virusTotalApiKeyInput.value.trim();
    const validationError = virusTotalKeyValidationError(trimmed);
    if (validationError !== null) {
        virusTotalKeyError.value = validationError;
        return;
    }
    virusTotalKeyError.value = null;
    virusTotalKeySaving.value = true;
    try {
        virusTotalKeyStatus.value = await ctx.httpsShield.setVirusTotalKey(trimmed);
        virusTotalApiKeyInput.value = '';
        virusTotalKeyNotice.value = 'ADMINCONSOLE.HTTPS_SHIELD.NOTIFICATION.VIRUSTOTAL_KEY_SAVED';
        ctx.notifications.info('ADMINCONSOLE.HTTPS_SHIELD.NOTIFICATION.VIRUSTOTAL_KEY_SAVED');
    } catch (error) {
        virusTotalKeyError.value = 'ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.ERROR.SAVE_FAILED';
        ctx.notifications.error('ADMINCONSOLE.HTTPS_SHIELD.NOTIFICATION.VIRUSTOTAL_KEY_ERROR_SAVE', error);
    } finally {
        virusTotalKeySaving.value = false;
    }
}

function removeVirusTotalApiKey(): void {
    if (virusTotalKeySaving.value || virusTotalKeyDeleting.value) {
        return;
    }
    virusTotalKeyNotice.value = null;
    ctx.dialogService.confirm({
        titleKey: 'ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.CONFIRM.TITLE',
        textKey: 'ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.CONFIRM.TEXT',
        okKey: 'ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.CONFIRM.OK',
        cancelKey: 'ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.CONFIRM.CANCEL',
        danger: true
    }).then(async () => {
        virusTotalKeyError.value = null;
        virusTotalKeyDeleting.value = true;
        try {
            virusTotalKeyStatus.value = await ctx.httpsShield.deleteVirusTotalKey();
            virusTotalApiKeyInput.value = '';
            virusTotalKeyNotice.value = 'ADMINCONSOLE.HTTPS_SHIELD.NOTIFICATION.VIRUSTOTAL_KEY_REMOVED';
            ctx.notifications.info('ADMINCONSOLE.HTTPS_SHIELD.NOTIFICATION.VIRUSTOTAL_KEY_REMOVED');
        } catch (error) {
            virusTotalKeyError.value = 'ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.ERROR.REMOVE_FAILED';
            ctx.notifications.error('ADMINCONSOLE.HTTPS_SHIELD.NOTIFICATION.VIRUSTOTAL_KEY_ERROR_REMOVE', error);
        } finally {
            virusTotalKeyDeleting.value = false;
        }
    }).catch(() => undefined);
}

onMounted(async () => {
    loading.value = true;
    const keyStatusPromise = loadVirusTotalKeyStatus();
    try {
        const [loadedMode, loadedMediaAdblock, loadedDownloadMode, sslStatusResponse] = await Promise.all([
            ctx.httpsShield.getContentBlockerMode().catch(() => 'OFF' as HttpsShieldMode),
            ctx.httpsShield.getMediaAdblockEnabled().catch(() => false),
            ctx.httpsShield.getDownloadProtectionMode().catch(() => 'OFF' as HttpsShieldMode),
            ctx.ssl.getStatus().catch(() => undefined)
        ]);
        mode.value = loadedMode;
        lastSavedMode = loadedMode;
        mediaAdblockEnabled.value = loadedMediaAdblock;
        lastSavedMediaAdblockEnabled = loadedMediaAdblock;
        downloadProtectionMode.value = loadedDownloadMode;
        lastSavedDownloadProtectionMode = loadedDownloadMode;
        if (sslStatusResponse !== undefined) {
            sslEnabled.value = sslStatusResponse.data === true;
        }
    } finally {
        loading.value = false;
    }
    await keyStatusPromise;
});
</script>

<template>
    <div class="settings-child-view settings-https-shield">
        <div v-if="!sslEnabled" class="settings-warning-banner" role="status">
            <img src="/img/icons/ic_warning.svg" alt="" aria-hidden="true">
            <span>{{ i18n.t('ADMINCONSOLE.HTTPS_SHIELD.HTTPS_DISABLED_WARNING') }}</span>
        </div>
        <div class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.HTTPS_SHIELD.TITLE') }}</h3>
            <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.HTTPS_SHIELD.INTRO') }}</p>
            <p class="settings-muted">{{ i18n.t('ADMINCONSOLE.HTTPS_SHIELD.EXISTING_FEATURES') }}</p>
            <p class="settings-muted">{{ i18n.t('ADMINCONSOLE.HTTPS_SHIELD.HTTPS_REQUIREMENT') }}</p>
        </div>
        <div class="config-frame">
            <h4>{{ i18n.t('ADMINCONSOLE.HTTPS_SHIELD.CONTENT_BLOCKER.TITLE') }}</h4>
            <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.HTTPS_SHIELD.CONTENT_BLOCKER.DESCRIPTION') }}</p>
            <label v-for="option in MODES" :key="option.value" class="settings-radio">
                <input
                    v-model="mode"
                    type="radio"
                    name="httpsShieldContentBlockerMode"
                    :value="option.value"
                    :disabled="loading || saving"
                    @change="saveMode"
                >
                <span>
                    <span class="settings-bold">{{ i18n.t(option.labelKey) }}</span>
                    <span class="settings-radio-text">{{ i18n.t(option.descriptionKey) }}</span>
                </span>
            </label>
            <p class="settings-warning-text">{{ i18n.t('ADMINCONSOLE.HTTPS_SHIELD.CONTENT_BLOCKER.WARNING') }}</p>
        </div>
        <div class="config-frame settings-https-shield-media-adblock">
            <h4>{{ i18n.t('ADMINCONSOLE.HTTPS_SHIELD.MEDIA_ADBLOCK.TITLE') }}</h4>
            <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.HTTPS_SHIELD.MEDIA_ADBLOCK.DESCRIPTION') }}</p>
            <p class="settings-muted">{{ i18n.t('ADMINCONSOLE.HTTPS_SHIELD.MEDIA_ADBLOCK.EXPERIMENTAL_NOTE') }}</p>
            <label class="settings-switch-row">
                <input
                    v-model="mediaAdblockEnabled"
                    type="checkbox"
                    :disabled="loading || savingMediaAdblock"
                    @change="saveMediaAdblock"
                >
                <span>{{ i18n.t(mediaAdblockEnabled ? 'ADMINCONSOLE.HTTPS_SHIELD.MEDIA_ADBLOCK.ENABLED' : 'ADMINCONSOLE.HTTPS_SHIELD.MEDIA_ADBLOCK.DISABLED') }}</span>
            </label>
            <p class="settings-warning-text">{{ i18n.t('ADMINCONSOLE.HTTPS_SHIELD.MEDIA_ADBLOCK.WARNING') }}</p>
        </div>
        <div class="config-frame settings-https-shield-download-protection">
            <h4>{{ i18n.t('ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.TITLE') }}</h4>
            <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.DESCRIPTION') }}</p>
            <p class="settings-muted">{{ i18n.t('ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.HTTPS_NOTE') }}</p>
            <label v-for="option in DOWNLOAD_PROTECTION_MODES" :key="option.value" class="settings-radio">
                <input
                    v-model="downloadProtectionMode"
                    type="radio"
                    name="httpsShieldDownloadProtectionMode"
                    :value="option.value"
                    :disabled="loading || savingDownloadProtection"
                    @change="saveDownloadProtectionMode"
                >
                <span>
                    <span class="settings-bold">{{ i18n.t(option.labelKey) }}</span>
                    <span class="settings-radio-text">{{ i18n.t(option.descriptionKey) }}</span>
                </span>
            </label>
            <p class="settings-warning-text">{{ i18n.t('ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.WARNING') }}</p>
            <section
                class="settings-https-shield-virustotal-key"
                aria-labelledby="https-shield-virustotal-key-title"
            >
                <h5 id="https-shield-virustotal-key-title">
                    {{ i18n.t('ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.TITLE') }}
                </h5>
                <p class="settings-muted">
                    {{ i18n.t('ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.DESCRIPTION') }}
                </p>
                <p class="settings-https-shield-virustotal-key-status" role="status" aria-live="polite">
                    <span v-if="virusTotalKeyLoading" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                    <span>{{ virusTotalKeyStatusText }}</span>
                    <button
                        v-if="virusTotalKeyLoadError"
                        type="button"
                        class="eb-button eb-button-secondary"
                        @click="loadVirusTotalKeyStatus"
                    >
                        {{ i18n.t('ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.STATUS.RETRY') }}
                    </button>
                </p>
                <form class="settings-https-shield-virustotal-key-form" novalidate @submit.prevent="saveVirusTotalApiKey">
                    <label class="settings-field" for="https-shield-virustotal-api-key">
                        <span class="settings-field-label">
                            {{ i18n.t('ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.LABEL') }}
                        </span>
                        <input
                            id="https-shield-virustotal-api-key"
                            v-model="virusTotalApiKeyInput"
                            class="settings-input"
                            type="password"
                            name="virusTotalApiKey"
                            autocomplete="new-password"
                            autocapitalize="off"
                            spellcheck="false"
                            :placeholder="i18n.t('ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.PLACEHOLDER')"
                            :disabled="virusTotalKeyBusy"
                            :aria-invalid="virusTotalKeyError ? 'true' : undefined"
                            :aria-describedby="virusTotalKeyDescribedBy"
                            @input="virusTotalKeyError = null; virusTotalKeyNotice = null"
                        >
                    </label>
                    <p id="https-shield-virustotal-api-key-help" class="settings-muted settings-https-shield-virustotal-key-help">
                        {{ i18n.t('ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.HELP') }}
                    </p>
                    <p
                        v-if="virusTotalKeyError"
                        id="https-shield-virustotal-api-key-error"
                        class="settings-field-error"
                        role="alert"
                    >
                        {{ i18n.t(virusTotalKeyError) }}
                    </p>
                    <p v-if="virusTotalKeyNotice" class="settings-success-text" role="status">
                        {{ i18n.t(virusTotalKeyNotice) }}
                    </p>
                    <div class="settings-inline-actions">
                        <button type="submit" class="eb-button eb-button-primary" :disabled="virusTotalKeyBusy">
                            <span v-if="virusTotalKeySaving" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                            {{ i18n.t(virusTotalKeySaving
                                ? 'ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.SAVING'
                                : 'ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.SAVE') }}
                        </button>
                        <button
                            v-if="showRemoveVirusTotalKey"
                            type="button"
                            class="eb-button eb-button-danger-outline"
                            :disabled="virusTotalKeyBusy"
                            @click="removeVirusTotalApiKey"
                        >
                            <span v-if="virusTotalKeyDeleting" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                            {{ i18n.t(virusTotalKeyDeleting
                                ? 'ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.REMOVING'
                                : 'ADMINCONSOLE.HTTPS_SHIELD.DOWNLOAD_PROTECTION.VIRUSTOTAL_KEY.REMOVE') }}
                        </button>
                    </div>
                </form>
            </section>
        </div>
    </div>
</template>
