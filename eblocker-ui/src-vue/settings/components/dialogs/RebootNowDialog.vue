<script setup lang="ts">
import type { DialogEntry } from '../../dialog';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { i18n, resolve, cancel } = useDialog();
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.REBOOT_NOW.ARIA')" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="resolve(entry, true)">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.DIALOG.REBOOT_NOW.TITLE') }}</h2>
            <div class="settings-dialog-content">
                <p>{{ i18n.t('ADMINCONSOLE.DIALOG.REBOOT_NOW.TEXT1') }}</p>
                <p>{{ i18n.t('ADMINCONSOLE.DIALOG.REBOOT_NOW.TEXT2') }}</p>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.REBOOT_NOW.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-danger">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.REBOOT_NOW.ACTION.CONFIRM') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
