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
const isNew = module.id === undefined;
const error = ref('');
const processing = ref(false);

async function submit(): Promise<void> {
    error.value = '';
    if (!module.label || String(module.label).trim() === '') {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.TRUSTED_DOMAIN.ERROR.NAME_REQUIRED');
        return;
    }
    if (String(module.label).length > 50) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.TRUSTED_DOMAIN.ERROR.NAME_TOO_LONG');
        return;
    }
    const domains = String(module.domainsText || '').split('\n').map((line) => line.trim()).filter((line) => line.length > 0);
    if (domains.length === 0) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.TRUSTED_DOMAIN.ERROR.DOMAINS_REQUIRED');
        return;
    }
    if (processing.value) {
        return;
    }
    processing.value = true;
    try {
        const saved = await ctx.ssl.parseAndSave(module);
        resolve(props.entry, saved);
    } catch (e) {
        if (e instanceof ApiError && e.data === 'INVALID_DOMAIN') {
            error.value = i18n.t('ADMINCONSOLE.DIALOG.TRUSTED_DOMAIN.ERROR.DOMAINS_INVALID');
        } else {
            error.value = i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.ERROR.SERVER_ERROR');
        }
    } finally {
        processing.value = false;
    }
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.TRUSTED_DOMAIN.ARIA')" dialog-class="settings-trusted-domain-dialog" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="submit">
            <h2 class="settings-dialog-title">
                {{ i18n.t(isNew ? 'ADMINCONSOLE.DIALOG.TRUSTED_DOMAIN.TITLE_NEW' : 'ADMINCONSOLE.DIALOG.TRUSTED_DOMAIN.TITLE_EDIT') }}
            </h2>
            <div class="settings-dialog-content">
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.TRUSTED_DOMAIN.LABEL_NAME') }}</span>
                    <input v-model="module.label" class="settings-input" type="text" maxlength="50" required>
                </label>
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.TRUSTED_DOMAIN.LABEL_DOMAIN') }}</span>
                    <textarea v-model="module.domainsText" class="settings-input" rows="5" maxlength="2048" required></textarea>
                </label>
                <p v-if="error" class="settings-field-error" role="alert">{{ error }}</p>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" :disabled="processing" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.TRUSTED_DOMAIN.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary" :disabled="processing">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.TRUSTED_DOMAIN.ACTION.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
