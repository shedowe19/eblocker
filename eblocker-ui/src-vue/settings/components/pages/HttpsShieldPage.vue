<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { inject, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import type { HttpsShieldMode } from '../../services/httpsShield';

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

const mode = ref<HttpsShieldMode>('OFF');
const mediaAdblockEnabled = ref(false);
const sslEnabled = ref(true);
const loading = ref(true);
const saving = ref(false);
const savingMediaAdblock = ref(false);
let lastSavedMode: HttpsShieldMode = 'OFF';
let lastSavedMediaAdblockEnabled = false;

function saveMediaAdblock(): void {
    const requestedEnabled = mediaAdblockEnabled.value;
    savingMediaAdblock.value = true;
    ctx.httpsShield.setMediaAdblockEnabled(requestedEnabled).then((savedEnabled) => {
        mediaAdblockEnabled.value = savedEnabled;
        lastSavedMediaAdblockEnabled = savedEnabled;
        ctx.notifications.info('ADMINCONSOLE.HTTPS_SHIELD.NOTIFICATION.SAVED');
    }).catch((error) => {
        ctx.logger.error('Error saving HTTPS shield media adblock setting', error);
        ctx.notifications.error('ADMINCONSOLE.HTTPS_SHIELD.NOTIFICATION.ERROR_SAVE', error);
        mediaAdblockEnabled.value = lastSavedMediaAdblockEnabled;
    }).finally(() => {
        savingMediaAdblock.value = false;
    });
}

function saveMode(): void {
    const requestedMode = mode.value;
    saving.value = true;
    ctx.httpsShield.setContentBlockerMode(requestedMode).then((savedMode) => {
        mode.value = savedMode;
        lastSavedMode = savedMode;
        ctx.notifications.info('ADMINCONSOLE.HTTPS_SHIELD.NOTIFICATION.SAVED');
    }).catch((error) => {
        ctx.logger.error('Error saving HTTPS shield content blocker mode', error);
        ctx.notifications.error('ADMINCONSOLE.HTTPS_SHIELD.NOTIFICATION.ERROR_SAVE', error);
        mode.value = lastSavedMode;
    }).finally(() => {
        saving.value = false;
    });
}

onMounted(async () => {
    loading.value = true;
    try {
        const [loadedMode, loadedMediaAdblock, sslStatusResponse] = await Promise.all([
            ctx.httpsShield.getContentBlockerMode().catch(() => 'OFF' as HttpsShieldMode),
            ctx.httpsShield.getMediaAdblockEnabled().catch(() => false),
            ctx.ssl.getStatus().catch(() => undefined)
        ]);
        mode.value = loadedMode;
        lastSavedMode = loadedMode;
        mediaAdblockEnabled.value = loadedMediaAdblock;
        lastSavedMediaAdblockEnabled = loadedMediaAdblock;
        if (sslStatusResponse !== undefined) {
            sslEnabled.value = sslStatusResponse.data === true;
        }
    } finally {
        loading.value = false;
    }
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
    </div>
</template>
