<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { inject, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import SafeRichText from '../SafeRichText.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const param = ref<Record<string, any> | undefined>(undefined);

onMounted(() => {
    try {
        const raw = window.localStorage.getItem('eblockerPrintParam');
        if (raw) {
            param.value = JSON.parse(raw);
        }
    } catch (e) {
        param.value = undefined;
    }
    if (param.value && typeof param.value.tosText === 'string') {
        ctx.router.translationOverrides.print = param.value.heading || ctx.router.translationOverrides.print || 'ADMINCONSOLE.PRINT.TOOLBAR.TITLE';
    }
});
</script>

<template>
    <div class="settings-status-frame settings-print-view">
        <div v-if="param && typeof param.tosText === 'string'" class="settings-print-card">
            <SafeRichText tag="div" :text="param.tosText" />
            <p v-if="param.tosVersion">
                {{ i18n.t('ADMINCONSOLE.ACTIVATION.TAB.TOS.VERSION_TAG') }} {{ param.tosVersion }}
            </p>
        </div>
        <div v-else-if="param" class="settings-print-card">
            <pre class="settings-code-block">{{ JSON.stringify(param, null, 2) }}</pre>
        </div>
    </div>
</template>
