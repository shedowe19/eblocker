<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, ref } from 'vue';
import type { DialogEntry } from '../../dialog';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { ctx, i18n, resolve, cancel } = useDialog();
const user = props.entry.props.user as Record<string, any>;
const pin = ref('');
const confirmReset = ref(false);
const error = ref('');
const processing = ref(false);
const pinChange = user.containsPin === true;

const titleKey = computed(() => pinChange
    ? 'ADMINCONSOLE.DIALOG.SET_PIN.TITLE_CHANGE'
    : 'ADMINCONSOLE.DIALOG.SET_PIN.TITLE_SET');

async function save(): Promise<void> {
    error.value = '';
    if (!pin.value) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.SET_PIN.ERROR.REQUIRED');
        return;
    }
    if (pin.value.length < 4) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.SET_PIN.ERROR.TOO_SHORT', { min: 4 });
        return;
    }
    if (pin.value.length > 16) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.SET_PIN.ERROR.TOO_LONG');
        return;
    }
    processing.value = true;
    try {
        const updated = { ...user, newPin: pin.value };
        await ctx.users.savePin(updated as any);
        resolve(props.entry, updated);
    } catch (e) {
        error.value = i18n.t('ADMINCONSOLE.USERS.DETAILS.NOTIFICATION.PIN_ERROR');
    } finally {
        processing.value = false;
    }
}

async function resetPin(): Promise<void> {
    if (!user.system && !confirmReset.value) {
        confirmReset.value = true;
        return;
    }
    try {
        if (!user.system) {
            await ctx.users.resetPin(user.id);
        }
        resolve(props.entry, 'PIN_RESET');
    } catch (e) {
        error.value = i18n.t('ADMINCONSOLE.USERS.DETAILS.NOTIFICATION.PIN_ERROR');
    }
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t(titleKey)" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="save">
            <h2 class="settings-dialog-title">{{ i18n.t(titleKey) }}</h2>
            <div class="settings-dialog-content">
                <label class="settings-field">
                    <span class="settings-field-label">
                        {{ i18n.t(pinChange ? 'ADMINCONSOLE.DIALOG.SET_PIN.LABEL_CHANGE' : 'ADMINCONSOLE.DIALOG.SET_PIN.LABEL_SET') }}
                    </span>
                    <input v-model="pin" class="settings-input" type="password" maxlength="16" required>
                </label>
                <p v-if="confirmReset" class="settings-warning-text">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.RESET_PIN_CONFIRM.TEXT') }}
                </p>
                <p v-if="error" class="settings-field-error" role="alert">{{ error }}</p>
            </div>
            <div class="settings-dialog-actions">
                <button v-if="!user.system" type="button" class="eb-button eb-button-danger-outline" :disabled="processing" @click="resetPin">
                    {{ confirmReset ? i18n.t('ADMINCONSOLE.DIALOG.RESET_PIN_CONFIRM.ACTION.OK')
                        : i18n.t('ADMINCONSOLE.DIALOG.SET_PIN.ACTION.RESET') }}
                </button>
                <button type="button" class="eb-button eb-button-secondary" :disabled="processing" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.SET_PIN.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary" :disabled="processing">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.SET_PIN.ACTION.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
