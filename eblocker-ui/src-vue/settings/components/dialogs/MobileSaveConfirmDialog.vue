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
const { i18n, resolve, cancel } = useDialog();
const errors = ref<string[]>([]);
const processing = ref(false);

async function saveAndClose(): Promise<void> {
    const p = props.entry.props;
    errors.value = typeof p.validateSubject === 'function' ? (p.validateSubject(p.subject) as string[]) || [] : [];
    if (errors.value.length > 0) {
        return;
    }
    processing.value = true;
    try {
        if (typeof p.save === 'function') {
            await p.save(p.subject);
        }
        if (typeof p.close === 'function') {
            await p.close(p.subject);
        }
        resolve(props.entry, p.subject);
    } catch (e) {
        // keep dialog open on failure
    } finally {
        processing.value = false;
    }
}

async function closeWithoutSaving(): Promise<void> {
    const p = props.entry.props;
    try {
        if (typeof p.close === 'function') {
            await p.close(p.subject);
        }
        resolve(props.entry, p.subject);
    } catch (e) {
        // keep open
    }
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.MOBILE_SAVE_CONFIRM.TITLE')" @dismiss="cancel(entry)">
        <div class="settings-dialog-form">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.DIALOG.MOBILE_SAVE_CONFIRM.TITLE') }}</h2>
            <div class="settings-dialog-content">
                <p>{{ i18n.t('ADMINCONSOLE.DIALOG.MOBILE_SAVE_CONFIRM.TEXT') }}</p>
                <ul v-if="errors.length > 0" class="settings-error-list" role="alert">
                    <li v-for="(error, index) in errors" :key="index">{{ i18n.t('ADMINCONSOLE.DIALOG.MOBILE_SAVE_CONFIRM.ERROR_TEXT') }}: {{ i18n.t(error) }}</li>
                </ul>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" :disabled="processing" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.MOBILE_SAVE_CONFIRM.ACTION.CANCEL') }}
                </button>
                <button type="button" class="eb-button eb-button-secondary" :disabled="processing" @click="closeWithoutSaving">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.MOBILE_SAVE_CONFIRM.ACTION.NO') }}
                </button>
                <button type="button" class="eb-button eb-button-primary" :disabled="processing" @click="saveAndClose">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.MOBILE_SAVE_CONFIRM.ACTION.YES') }}
                </button>
            </div>
        </div>
    </DialogFrame>
</template>
