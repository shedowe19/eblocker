<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import { BRANDING, type BrandingLanguage } from '../../branding';
import { getHelpLanguage } from '../../helpTopics';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const branding = BRANDING;
const projectVersion = ref('');

const language = computed<BrandingLanguage>(() => getHelpLanguage(i18n.locale.value));
const brandParams = computed(() => ({
    edition: branding.edition,
    date: branding.modifiedOn[language.value]
}));

onMounted(() => {
    ctx.update.getStatus().then((response) => {
        projectVersion.value = response.data && response.data.projectVersion ? String(response.data.projectVersion) : '';
    }).catch((response) => {
        ctx.logger.error('Failed to get eBlocker OS version ', response);
    });
});

function goToLicenses(): void {
    ctx.router.goToState('openSourceLicenses');
}
</script>

<template>
    <div class="settings-child-view settings-about-view settings-legal-view">
        <section class="settings-about-hero">
            <div class="settings-about-hero-copy">
                <span class="settings-edition-badge">{{ branding.edition }}</span>
                <h3>eBlockerOS {{ projectVersion }}</h3>
                <p class="settings-about-lead">{{ i18n.t('ADMINCONSOLE.LEGAL.INTRO') }}</p>
            </div>
            <img class="settings-about-logo settings-about-logo-light" src="/img/eBlocker_4_orange_black.svg" alt="eBlocker 4">
            <img class="settings-about-logo settings-about-logo-dark" src="/img/eBlocker_4_white.svg" alt="eBlocker 4">
        </section>

        <section class="settings-about-section settings-legal-notice">
            <h4>{{ i18n.t('ADMINCONSOLE.LEGAL.FORK_TITLE') }}</h4>
            <p>{{ i18n.t('ADMINCONSOLE.LEGAL.FORK_NOTICE', brandParams) }}</p>
        </section>

        <section class="settings-about-section">
            <h4>{{ i18n.t('ADMINCONSOLE.LEGAL.EUPL_TITLE') }}</h4>
            <p>{{ i18n.t('ADMINCONSOLE.LEGAL.EUPL_TEXT') }}</p>
            <p>{{ i18n.t('ADMINCONSOLE.LEGAL.MODIFICATION_NOTICE', brandParams) }}</p>
            <p>
                <a class="settings-orange-link" target="_blank" rel="noopener noreferrer" :href="i18n.t('ADMINCONSOLE.LEGAL.EULA_LINK')">
                    {{ i18n.t('ADMINCONSOLE.LEGAL.EULA_LABEL') }}
                </a>
            </p>
        </section>

        <section class="settings-about-section">
            <h4>{{ i18n.t('ADMINCONSOLE.LEGAL.UPSTREAM_COPYRIGHT_TITLE') }}</h4>
            <p>{{ i18n.t('ADMINCONSOLE.LEGAL.COPYRIGHT_GMBH') }}<br>{{ i18n.t('ADMINCONSOLE.LEGAL.COPYRIGHT') }}</p>
            <p>
                <strong>{{ i18n.t('ADMINCONSOLE.LEGAL.UPSTREAM_ADDRESS_LABEL') }}</strong><br>
                {{ i18n.t('ADMINCONSOLE.LEGAL.ADDRESS_NAME') }}<br>
                {{ i18n.t('ADMINCONSOLE.LEGAL.ADDRESS_STREET') }}<br>
                {{ i18n.t('ADMINCONSOLE.LEGAL.ADDRESS_CITY') }}<br>
                {{ i18n.t('ADMINCONSOLE.LEGAL.ADDRESS_COUNTRY') }}
            </p>
            <p>
                <a class="settings-orange-link" target="_blank" rel="noopener noreferrer" :href="i18n.t('ADMINCONSOLE.LEGAL.AGB_LINK')">
                    {{ i18n.t('ADMINCONSOLE.LEGAL.AGB_LABEL') }}
                </a>
            </p>
            <p>
                <button type="button" class="settings-link-button" @click="goToLicenses">
                    {{ i18n.t('ADMINCONSOLE.LEGAL.OSS_LABEL') }}
                </button>
            </p>
        </section>

        <section class="settings-about-section">
            <h4>{{ i18n.t('ADMINCONSOLE.LEGAL.TRADEMARK_LABEL') }}</h4>
            <p><strong>{{ i18n.t('ADMINCONSOLE.LEGAL.TRADEMARK') }}</strong></p>
            <p>{{ i18n.t('ADMINCONSOLE.LEGAL.TRADEMARK_NOTE', brandParams) }}</p>
        </section>
    </div>
</template>
