<script setup lang="ts">
import { inject } from 'vue';
import { settingsContextKey } from '../context';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
</script>

<template>
    <div class="settings-warning-banner ssl-distinction-callout" role="note" data-ssl-distinction-callout>
        <img src="/img/icons/ic_warning.svg" alt="" aria-hidden="true">
        <div>
            <strong>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.CALLOUT.TITLE') }}</strong>
            <p class="ssl-distinction-text">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.CALLOUT.HTTPS_VS_DNS') }}</p>
        </div>
    </div>
</template>
