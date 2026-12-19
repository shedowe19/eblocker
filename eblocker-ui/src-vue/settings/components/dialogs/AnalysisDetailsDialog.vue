<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed } from 'vue';
import type { DialogEntry } from '../../dialog';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { i18n, resolve, cancel } = useDialog();

const content = computed(() => String(props.entry.props.content || ''));
const details = computed(() => {
    const value = props.entry.props.details;
    try {
        return JSON.stringify(value, null, 2);
    } catch (e) {
        return String(value);
    }
});
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.FILTER_ANALYSIS.TITLE')" dialog-class="settings-analysis-dialog" @dismiss="cancel(entry)">
        <div class="settings-dialog-form">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.DIALOG.FILTER_ANALYSIS.TITLE') }}</h2>
            <div class="settings-dialog-content">
                <pre v-if="content" class="settings-code-block">{{ content }}</pre>
                <pre class="settings-code-block">{{ details }}</pre>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-primary" @click="resolve(entry, true)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.FILTER_ANALYSIS.ACTION.OK') }}
                </button>
            </div>
        </div>
    </DialogFrame>
</template>
