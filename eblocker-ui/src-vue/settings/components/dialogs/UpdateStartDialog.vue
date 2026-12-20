<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import type { DialogEntry } from '../../dialog';
import DialogFrame from './DialogFrame.vue';
import SafeRichText from '../SafeRichText.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { i18n, resolve, cancel } = useDialog();
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.UPDATE_OS.ARIA')" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="resolve(entry, true)">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_OS.CONFIRM.TITLE') }}</h2>
            <div class="settings-dialog-content">
                <p><SafeRichText :text="i18n.t('ADMINCONSOLE.DIALOG.UPDATE_OS.CONFIRM.TEXT1')" /></p>
                <p>{{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_OS.CONFIRM.TEXT2') }}</p>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_OS.CONFIRM.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.UPDATE_OS.CONFIRM.ACTION.UPDATE') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
