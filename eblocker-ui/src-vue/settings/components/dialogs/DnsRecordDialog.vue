<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { reactive, ref } from 'vue';
import type { DialogEntry } from '../../dialog';
import { isIpv4Address, isIpv6Address } from '../../services/utils';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { i18n, resolve, cancel } = useDialog();

const current = (props.entry.props.record || {}) as Record<string, any>;
const working = reactive<Record<string, any>>({
    name: current.name || '',
    ipAddress: current.ipAddress || '',
    ip6Address: current.ip6Address || ''
});
const isNew = current.name === undefined;
const ip6FeatureEnabled = props.entry.props.ip6FeatureEnabled === true;
const error = ref('');
const saving = ref(false);

function validate(): string {
    const name = String(working.name ?? '').trim();
    if (!name) {
        return i18n.t('ADMINCONSOLE.DIALOG.ADD_EDIT_DNS_RECORD.ERROR.NAME_REQUIRED');
    }
    if (name.length > 50) {
        return i18n.t('ADMINCONSOLE.DIALOG.ADD_EDIT_DNS_RECORD.ERROR.NAME_TOO_LONG');
    }
    const currentName = typeof current.name === 'string' ? current.name.trim() : current.name;
    if (name !== currentName && typeof props.entry.props.isNotUnique === 'function' && props.entry.props.isNotUnique(name)) {
        return i18n.t('ADMINCONSOLE.DIALOG.ADD_EDIT_DNS_RECORD.ERROR.NAME_NOT_UNIQUE');
    }
    const ip4 = String(working.ipAddress || '').trim();
    const ip6 = String(working.ip6Address || '').trim();
    if (!ip4 && (!ip6FeatureEnabled || !ip6)) {
        return i18n.t('ADMINCONSOLE.DIALOG.ADD_EDIT_DNS_RECORD.ERROR.IP_ADDRESS_REQUIRED');
    }
    if (ip4 && !isIpv4Address(ip4)) {
        return i18n.t('ADMINCONSOLE.DIALOG.ADD_EDIT_DNS_RECORD.ERROR.IP_ADDRESS_INVALID');
    }
    if (ip6 && !isIpv6Address(ip6)) {
        return i18n.t('ADMINCONSOLE.DIALOG.ADD_EDIT_DNS_RECORD.ERROR.IP_ADDRESS_INVALID');
    }
    return '';
}

async function save(): Promise<void> {
    error.value = validate();
    if (error.value || saving.value) {
        return;
    }
    saving.value = true;
    working.name = String(working.name).trim();
    working.ipAddress = String(working.ipAddress || '').trim() || undefined;
    working.ip6Address = String(working.ip6Address || '').trim() || undefined;
    try {
        const result = await props.entry.props.save({ ...working }, current);
        resolve(props.entry, result !== undefined ? result : working);
    } catch (e) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.ERROR.SERVER_ERROR');
    } finally {
        saving.value = false;
    }
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.ADD_EDIT_DNS_RECORD.ARIA')" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="save">
            <h2 class="settings-dialog-title">
                {{ i18n.t(isNew ? 'ADMINCONSOLE.DIALOG.ADD_EDIT_DNS_RECORD.TITLE_NEW' : 'ADMINCONSOLE.DIALOG.ADD_EDIT_DNS_RECORD.TITLE_EDIT') }}
            </h2>
            <div class="settings-dialog-content">
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.ADD_EDIT_DNS_RECORD.NAME_LABEL') }}</span>
                    <input v-model="working.name" class="settings-input" type="text" maxlength="50" required>
                </label>
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.ADD_EDIT_DNS_RECORD.IP4_ADDRESS_LABEL') }}</span>
                    <input v-model="working.ipAddress" class="settings-input" type="text">
                </label>
                <label v-if="ip6FeatureEnabled" class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.ADD_EDIT_DNS_RECORD.IP6_ADDRESS_LABEL') }}</span>
                    <input v-model="working.ip6Address" class="settings-input" type="text">
                </label>
                <p v-if="error" class="settings-field-error" role="alert">{{ error }}</p>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" :disabled="saving" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.ADD_EDIT_DNS_RECORD.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary" :disabled="saving">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.ADD_EDIT_DNS_RECORD.ACTION.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
