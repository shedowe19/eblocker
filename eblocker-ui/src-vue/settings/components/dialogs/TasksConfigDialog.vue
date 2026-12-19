<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { reactive } from 'vue';
import type { DialogEntry } from '../../dialog';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { i18n, resolve, cancel } = useDialog();

const config = reactive<Record<string, any>>(JSON.parse(JSON.stringify(props.entry.props.config || { columns: {} })));
const headers = props.entry.props.headers as Array<Record<string, any>>;
if (!config.columns) {
    config.columns = {};
}
headers.forEach((header) => {
    if (config.columns[header._tasksViewKey] === undefined) {
        config.columns[header._tasksViewKey] = true;
    }
});
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.TASKS.DIALOG.TITLE')" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="resolve(entry, config)">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.TASKS.DIALOG.TITLE') }}</h2>
            <div class="settings-dialog-content">
                <label v-for="header in headers" :key="header._tasksViewKey" class="settings-checkbox">
                    <input v-model="config.columns[header._tasksViewKey]" type="checkbox">
                    <span>{{ i18n.t(header.label) }}</span>
                </label>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.TASKS.DIALOG.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary">
                    {{ i18n.t('ADMINCONSOLE.TASKS.DIALOG.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
