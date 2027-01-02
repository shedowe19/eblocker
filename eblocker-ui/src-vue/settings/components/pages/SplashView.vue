<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { inject, ref } from 'vue';
import { settingsContextKey } from '../../context';
import SafeRichText from '../SafeRichText.vue';
import WizardFrame from '../WizardFrame.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const enableDoNotShowAgain = ref(false);
const showSplash = ctx.splash.getValue() !== false;
ctx.splash.hasBeenShown(true);

function close(): void {
    ctx.router.goToState('auth', undefined, { updateHash: false });
}

function closeDoNotShowAgain(): void {
    ctx.splash.set(false).then(() => close()).catch(() => close());
}
</script>

<template>
    <WizardFrame :title="i18n.t('ADMINCONSOLE.SPLASH_SCREEN.CARD.TITLE')">
        <div class="settings-wizard-panel">
            <SafeRichText tag="p" :text="i18n.t('ADMINCONSOLE.SPLASH_SCREEN.CARD.INTRO')" />
            <p><SafeRichText :text="i18n.t('ADMINCONSOLE.SPLASH_SCREEN.CARD.HIGHLIGHTS.HEAD')" /></p>
            <ul class="settings-highlight-list">
                <li><SafeRichText :text="i18n.t('ADMINCONSOLE.SPLASH_SCREEN.CARD.HIGHLIGHTS.LI_1')" /></li>
                <li><SafeRichText :text="i18n.t('ADMINCONSOLE.SPLASH_SCREEN.CARD.HIGHLIGHTS.LI_2')" /></li>
                <li><SafeRichText :text="i18n.t('ADMINCONSOLE.SPLASH_SCREEN.CARD.HIGHLIGHTS.LI_3')" /></li>
                <li v-if="i18n.has('ADMINCONSOLE.SPLASH_SCREEN.CARD.HIGHLIGHTS.LI_4')"><SafeRichText :text="i18n.t('ADMINCONSOLE.SPLASH_SCREEN.CARD.HIGHLIGHTS.LI_4')" /></li>
            </ul>
            <p>
                <SafeRichText :text="i18n.t('ADMINCONSOLE.SPLASH_SCREEN.CARD.LINK_PRE')" />
                <a class="settings-orange-link" :href="i18n.t('ADMINCONSOLE.SPLASH_SCREEN.CARD.LINK_URL')" target="_blank" rel="noopener noreferrer">
                    {{ i18n.t('ADMINCONSOLE.SPLASH_SCREEN.CARD.LINK_TEXT') }}
                </a>
            </p>
            <p><SafeRichText :text="i18n.t('ADMINCONSOLE.SPLASH_SCREEN.CARD.OUTRO')" /></p>
            <p>{{ i18n.t('ADMINCONSOLE.SPLASH_SCREEN.CARD.GREETINGS') }}</p>
            <p>{{ i18n.t('ADMINCONSOLE.SPLASH_SCREEN.CARD.SIGN') }}</p>
            <label v-if="showSplash" class="settings-checkbox">
                <input v-model="enableDoNotShowAgain" type="checkbox">
                <span>{{ i18n.t('ADMINCONSOLE.SPLASH_SCREEN.CARD.ENABLE.NOT_AGAIN') }}</span>
            </label>
            <div class="settings-wizard-actions">
                <button v-if="enableDoNotShowAgain" type="button" class="eb-button eb-button-primary" @click="closeDoNotShowAgain">
                    {{ i18n.t('ADMINCONSOLE.SPLASH_SCREEN.CARD.ACTION.NOT_AGAIN') }}
                </button>
                <button v-else type="button" class="eb-button eb-button-primary" @click="close">
                    {{ i18n.t('ADMINCONSOLE.SPLASH_SCREEN.CARD.ACTION.OK') }}
                </button>
            </div>
        </div>
    </WizardFrame>
</template>
