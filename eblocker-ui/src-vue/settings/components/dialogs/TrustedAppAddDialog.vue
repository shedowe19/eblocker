<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { reactive, ref } from 'vue';
import type { DialogEntry } from '../../dialog';
import { ApiError } from '../../../shared/api/http';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { ctx, i18n, resolve, cancel } = useDialog();
const module = reactive<Record<string, any>>(JSON.parse(JSON.stringify(props.entry.props.module || {})));
const error = ref('');
const processing = ref(false);
const nameLocked = module.builtin === true;

async function submit(): Promise<void> {
    error.value = '';
    if (!nameLocked && (!module.name || String(module.name).trim() === '')) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.TRUSTED_APP.ERROR.NAME_REQUIRED');
        return;
    }
    if (module.name && String(module.name).length > 50) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.TRUSTED_APP.ERROR.NAME_TOO_LONG');
        return;
    }
    if (!module.domainsIps || String(module.domainsIps).trim() === '') {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.TRUSTED_APP.ERROR.DOMAINS_REQUIRED');
        return;
    }
    if (processing.value) {
        return;
    }
    processing.value = true;
    try {
        const response = await ctx.trustedApps.parseAndSave(module as any);
        resolve(props.entry, response);
    } catch (e) {
        if (e instanceof ApiError && e.status === 409) {
            error.value = i18n.t('ADMINCONSOLE.DIALOG.TRUSTED_APP.ERROR.NAME_NOT_UNIQUE');
        } else {
            error.value = i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.ERROR.SERVER_ERROR');
        }
    } finally {
        processing.value = false;
    }
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.TRUSTED_APP.TITLE_NEW')" dialog-class="settings-trusted-app-dialog" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="submit">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.DIALOG.TRUSTED_APP.TITLE_NEW') }}</h2>
            <div class="settings-dialog-content">
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.TRUSTED_APP.LABEL_NAME') }}</span>
                    <input v-model="module.name" class="settings-input" type="text" maxlength="50" :disabled="nameLocked" required>
                </label>
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.TRUSTED_APP.LABEL_DESCRIPTION') }}</span>
                    <textarea v-model="module.localizedDescription" class="settings-input" rows="3" maxlength="150"></textarea>
                </label>
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.TRUSTED_APP.LABEL_DOMAINSIPS') }}</span>
                    <textarea v-model="module.domainsIps" class="settings-input" rows="6" maxlength="2048"></textarea>
                </label>
                <p v-if="error" class="settings-field-error" role="alert">{{ error }}</p>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" :disabled="processing" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.TRUSTED_APP.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary" :disabled="processing">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.TRUSTED_APP.ACTION.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
