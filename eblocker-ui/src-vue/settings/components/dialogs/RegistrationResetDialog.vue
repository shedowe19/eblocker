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

async function submit(): Promise<void> {
    if (processing.value) {
        return;
    }
    processing.value = true;
    try {
        await ctx.registration.reset();
        resolve(props.entry, true);
    } catch (e) {
        // notification is shown by RegistrationService
    } finally {
        processing.value = false;
    }
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.REGISTRATION_RESET.TITLE')" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="submit">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.DIALOG.REGISTRATION_RESET.TITLE') }}</h2>
            <div class="settings-dialog-content">
                <p>{{ i18n.t('ADMINCONSOLE.DIALOG.REGISTRATION_RESET.TEXT1') }}</p>
                <p>{{ i18n.t('ADMINCONSOLE.DIALOG.REGISTRATION_RESET.TEXT2') }}</p>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" :disabled="processing" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.REGISTRATION_RESET.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary" :disabled="processing">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.REGISTRATION_RESET.ACTION.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
