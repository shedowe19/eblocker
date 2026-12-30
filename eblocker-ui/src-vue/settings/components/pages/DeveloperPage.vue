<script setup lang="ts">
import { inject } from 'vue';
import { settingsContextKey } from '../../context';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
</script>

<template>
    <div class="settings-child-view settings-developer-view">
        <div class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.DEVELOPER.PAGE.TITLE') }}</h3>
            <p>{{ i18n.t('ADMINCONSOLE.DEVELOPER.PAGE.PLACEHOLDER') }}</p>
        </div>
    </div>
</template>
