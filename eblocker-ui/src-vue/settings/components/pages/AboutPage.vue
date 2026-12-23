<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { inject } from 'vue';
import { settingsContextKey } from '../../context';
import { BRANDING } from '../../branding';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const branding = BRANDING;
const brandParams = () => ({ edition: branding.edition });

const featureItems = [
    'BLOCKER',
    'DNS',
    'PARENTAL',
    'HTTPS',
    'ANON',
    'SYSTEM'
];

function goToLegal(): void {
    ctx.router.goToState('legal');
}

function openHelp(): void {
    ctx.openHelp?.();
}
</script>

<template>
    <div class="settings-child-view settings-about-view">
        <section class="settings-about-hero">
            <div class="settings-about-hero-copy">
                <span class="settings-edition-badge">{{ branding.edition }}</span>
                <h3>{{ i18n.t('ADMINCONSOLE.ABOUT.HEADLINE') }}</h3>
                <p class="settings-about-lead">{{ i18n.t('ADMINCONSOLE.ABOUT.INTRO') }}</p>
            </div>
            <img class="settings-about-logo settings-about-logo-light" src="/img/eBlocker_4_orange_black.svg" alt="eBlocker 4">
            <img class="settings-about-logo settings-about-logo-dark" src="/img/eBlocker_4_white.svg" alt="eBlocker 4">
        </section>

        <aside class="settings-about-disclaimer" role="note">
            <strong>{{ i18n.t('ADMINCONSOLE.ABOUT.DISCLAIMER_TITLE', brandParams()) }}</strong>
            <p>{{ i18n.t('ADMINCONSOLE.ABOUT.DISCLAIMER', brandParams()) }}</p>
        </aside>

        <section class="settings-about-section">
            <h4>{{ i18n.t('ADMINCONSOLE.ABOUT.FEATURES_TITLE') }}</h4>
            <p>{{ i18n.t('ADMINCONSOLE.ABOUT.FEATURES_INTRO') }}</p>
            <ul class="settings-about-feature-grid">
                <li v-for="item in featureItems" :key="item">
                    <strong>{{ i18n.t('ADMINCONSOLE.ABOUT.FEATURE_' + item + '_TITLE') }}</strong>
                    <span>{{ i18n.t('ADMINCONSOLE.ABOUT.FEATURE_' + item + '_TEXT') }}</span>
                </li>
            </ul>
        </section>

        <section class="settings-about-section">
            <h4>{{ i18n.t('ADMINCONSOLE.ABOUT.DEPLOY_TITLE') }}</h4>
            <p>{{ i18n.t('ADMINCONSOLE.ABOUT.DEPLOY_TEXT') }}</p>
        </section>

        <section class="settings-about-section">
            <h4>{{ i18n.t('ADMINCONSOLE.ABOUT.OPEN_SOURCE_TITLE') }}</h4>
            <p>{{ i18n.t('ADMINCONSOLE.ABOUT.OPEN_SOURCE_TEXT', brandParams()) }}</p>
        </section>

        <section class="settings-about-section">
            <h4>{{ i18n.t('ADMINCONSOLE.ABOUT.HELP_TITLE') }}</h4>
            <p>{{ i18n.t('ADMINCONSOLE.ABOUT.HELP_TEXT') }}</p>
            <div class="settings-about-actions">
                <button type="button" class="eb-button eb-button-primary" @click="openHelp">
                    {{ i18n.t('ADMINCONSOLE.ABOUT.HELP_BUTTON') }}
                </button>
                <button type="button" class="eb-button eb-button-secondary" @click="goToLegal">
                    {{ i18n.t('ADMINCONSOLE.ABOUT.LEGAL_BUTTON') }}
                </button>
            </div>
        </section>
    </div>
</template>
