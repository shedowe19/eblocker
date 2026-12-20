<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { inject } from 'vue';
import { settingsContextKey } from '../../context';
import SafeRichText from '../SafeRichText.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
</script>

<template>
    <div class="settings-child-view settings-about-view">
        <p>{{ i18n.t('ADMINCONSOLE.ABOUT.THANK_YOU') }}</p>
        <p><SafeRichText :text="i18n.t('ADMINCONSOLE.ABOUT.NON_PROFIT')" /></p>
        <p><img class="settings-about-image" src="/img/about-1.png" alt="eBlocker team and community"></p>
        <p>{{ i18n.t('ADMINCONSOLE.ABOUT.TEAM') }}</p>
        <p><SafeRichText :text="i18n.t('ADMINCONSOLE.ABOUT.DONATE')" /></p>
        <p>
            <a class="eb-button eb-button-primary" :href="i18n.t('ADMINCONSOLE.DONATIONS.URL')" target="_blank" rel="noopener noreferrer">
                {{ i18n.t('ADMINCONSOLE.ABOUT.DONATE_MORE') }}
            </a>
        </p>
        <p>{{ i18n.t('ADMINCONSOLE.ABOUT.DONATE_THANKS') }}</p>
        <p>
            {{ i18n.t('ADMINCONSOLE.ABOUT.COMMUNITY') }}
            <a class="settings-orange-link" :href="i18n.t('ADMINCONSOLE.ABOUT.COMMUNITY_URL')" target="_blank" rel="noopener noreferrer">
                {{ i18n.t('ADMINCONSOLE.ABOUT.COMMUNITY_URL') }}
            </a>
        </p>
        <p>{{ i18n.t('ADMINCONSOLE.ABOUT.YOURS_EBLOCKER') }}</p>
    </div>
</template>
