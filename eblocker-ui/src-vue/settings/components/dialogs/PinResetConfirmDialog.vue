<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { ref } from 'vue';
import type { DialogEntry } from '../../dialog';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { ctx, i18n, resolve, cancel } = useDialog();
const processing = ref(false);

async function reset(): Promise<void> {
    if (processing.value) {
        return;
    }
    processing.value = true;
    try {
        await ctx.users.resetPin(props.entry.props.user.id);
        resolve(props.entry, 'PIN_RESET');
    } catch (e) {
        // error notification is shown by UserService
    } finally {
        processing.value = false;
    }
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.RESET_PIN_CONFIRM.TITLE')" @dismiss="cancel(entry, 'PIN_RESET')">
        <form class="settings-dialog-form" @submit.prevent="reset">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.DIALOG.RESET_PIN_CONFIRM.TITLE') }}</h2>
            <div class="settings-dialog-content">
                <p>{{ i18n.t('ADMINCONSOLE.DIALOG.RESET_PIN_CONFIRM.TEXT') }}</p>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancel(entry, 'PIN_RESET')">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.RESET_PIN_CONFIRM.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary" :disabled="processing">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.RESET_PIN_CONFIRM.ACTION.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
