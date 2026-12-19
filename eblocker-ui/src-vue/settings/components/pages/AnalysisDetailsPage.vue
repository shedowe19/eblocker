<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const entry = ref<Record<string, any> | undefined>(undefined);

const detailsJson = computed(() => {
    try {
        return JSON.stringify(entry.value, null, 2);
    } catch (e) {
        return String(entry.value);
    }
});

function goBack(): void {
    ctx.router.goToState('filteranalysis');
}

onMounted(() => {
    const param = ctx.router.current.value.params.param as Record<string, any> | undefined;
    if (param && param.entry && typeof param.entry === 'object') {
        entry.value = param.entry;
    } else {
        goBack();
    }
});
</script>

<template>
    <div class="settings-child-view">
        <button type="button" class="eb-button eb-button-flat" @click="goBack">
            &larr; {{ i18n.t('ADMINCONSOLE.DETAILS_VIEW.NAV_BACK') }}
        </button>
        <div class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.DETAILS.HEADING') }}</h3>
            <template v-if="entry">
                <div class="settings-definition-grid">
                    <div class="settings-label-value"><span class="settings-label">{{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.TABLE.COLUMN.DOMAIN') }}</span><span class="settings-value">{{ entry.domain }}</span></div>
                    <div class="settings-label-value"><span class="settings-label">{{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.TABLE.COLUMN.URL') }}</span><span class="settings-value">{{ entry.url }}</span></div>
                    <div class="settings-label-value"><span class="settings-label">{{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.TABLE.COLUMN.METHOD') }}</span><span class="settings-value">{{ entry.method }}</span></div>
                    <div class="settings-label-value"><span class="settings-label">{{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.TABLE.COLUMN.DECISION') }}</span><span class="settings-value">{{ entry.decision }}</span></div>
                    <div class="settings-label-value"><span class="settings-label">{{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.TABLE.COLUMN.DECIDER') }}</span><span class="settings-value">{{ entry.decider }}</span></div>
                </div>
                <pre class="settings-code-block">{{ detailsJson }}</pre>
            </template>
        </div>
    </div>
</template>
