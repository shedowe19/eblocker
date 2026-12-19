<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject } from 'vue';
import { settingsContextKey } from '../../context';
import { openSourceLicenseTables } from '../../openSourceLicensesData';
import type { StateDef } from '../../states';

const props = defineProps<{ state?: StateDef }>();
const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

const libKey = computed(() => {
    const name = props.state ? props.state.name : ctx.router.current.value.name;
    if (name.endsWith('Java')) {
        return 'java';
    }
    if (name.endsWith('CCPP')) {
        return 'ccpp';
    }
    if (name.endsWith('Javascript')) {
        return 'javascript';
    }
    if (name.endsWith('Ruby')) {
        return 'ruby';
    }
    return 'debian';
});
const titleKey = computed(() => {
    const map: Record<string, string> = {
        java: 'ADMINCONSOLE.OPEN_SOURCE_LICENSES.JAVA.TITLE',
        ccpp: 'ADMINCONSOLE.OPEN_SOURCE_LICENSES.CCPP.TITLE',
        javascript: 'ADMINCONSOLE.OPEN_SOURCE_LICENSES.JAVASCRIPT.TITLE',
        ruby: 'ADMINCONSOLE.OPEN_SOURCE_LICENSES.RUBY.TITLE',
        debian: 'ADMINCONSOLE.OPEN_SOURCE_LICENSES.DEBIAN.TITLE'
    };
    return map[libKey.value];
});
const rows = computed(() => openSourceLicenseTables[libKey.value] || []);
const headers = computed(() => rows.value.length > 0 ? rows.value[0] : []);
const bodyRows = computed(() => rows.value.length > 1 ? rows.value.slice(1) : []);

function goBack(): void {
    ctx.router.goToState('openSourceLicenses');
}
</script>

<template>
    <div class="settings-child-view settings-oss-view">
        <button type="button" class="eb-button eb-button-secondary" @click="goBack">
            {{ i18n.t('ADMINCONSOLE.OPEN_SOURCE_LICENSES.LABEL_BACK') }}
        </button>
        <h3>{{ i18n.t(titleKey) }}</h3>
        <div class="settings-table-scroll">
            <table class="settings-table settings-table-compact">
                <thead>
                    <tr>
                        <th v-for="(cell, index) in headers" :key="index">{{ cell.text }}</th>
                    </tr>
                </thead>
                <tbody>
                    <tr v-for="(row, rowIndex) in bodyRows" :key="rowIndex">
                        <td v-for="(cell, cellIndex) in row" :key="cellIndex">
                            <a v-if="cell.href && /^https?:\/\//i.test(cell.href)" :href="cell.href" target="_blank" rel="noopener noreferrer">{{ cell.text }}</a>
                            <span v-else>{{ cell.text }}</span>
                        </td>
                    </tr>
                </tbody>
            </table>
        </div>
    </div>
</template>
