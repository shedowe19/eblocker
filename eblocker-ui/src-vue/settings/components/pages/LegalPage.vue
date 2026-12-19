<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { inject, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const projectVersion = ref('');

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
    <div class="settings-child-view settings-about-view">
        <h3>eBlockerOS {{ projectVersion }}</h3>
        <p>{{ i18n.t('ADMINCONSOLE.LEGAL.COPYRIGHT_GMBH') }}</p>
        <p>{{ i18n.t('ADMINCONSOLE.LEGAL.COPYRIGHT') }}</p>
        <p>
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
            <a class="settings-orange-link" target="_blank" rel="noopener noreferrer" :href="i18n.t('ADMINCONSOLE.LEGAL.EULA_LINK')">
                {{ i18n.t('ADMINCONSOLE.LEGAL.EULA_LABEL') }}
            </a>
        </p>
        <p>
            <button type="button" class="settings-link-button" @click="goToLicenses">
                {{ i18n.t('ADMINCONSOLE.LEGAL.OSS_LABEL') }}
            </button>
        </p>
        <h3>{{ i18n.t('ADMINCONSOLE.LEGAL.TRADEMARK_LABEL') }}</h3>
        <p><strong>{{ i18n.t('ADMINCONSOLE.LEGAL.TRADEMARK') }}</strong></p>
    </div>
</template>
