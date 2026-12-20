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

const form = reactive<Record<string, any>>(JSON.parse(JSON.stringify(props.entry.props.entry || { server: '', orderNumber: 0 })));
const error = ref('');
const update = props.entry.props.update === true;

function submit(): void {
    error.value = '';
    if (!form.server || String(form.server).trim() === '') {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.ERROR.REQUIRED');
        return;
    }
    const server = String(form.server).trim();
    if (server.length > 39 || !(isIpv4Address(server) || isIpv6Address(server))) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.ERROR.IPS_INVALID');
        return;
    }
    if (form.orderNumber === undefined || form.orderNumber === null || form.orderNumber === '') {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.ERROR.ORDER_REQUIRED');
        return;
    }
    form.server = String(form.server).trim();
    form.orderNumber = Number(form.orderNumber);
    resolve(props.entry, { ...form });
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.TITLE_ADD')" @dismiss="cancel(props.entry)">
        <form class="settings-dialog-form" @submit.prevent="submit">
            <h2 class="settings-dialog-title">
                {{ i18n.t(update ? 'ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.TITLE_EDIT' : 'ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.TITLE_ADD') }}
            </h2>
            <div class="settings-dialog-content">
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.LABEL_ADD_DNS_IPS') }}</span>
                    <input v-model="form.server" class="settings-input" type="text" maxlength="39" required>
                </label>
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.LABEL_ORDER_NUMBER') }}</span>
                    <input v-model.number="form.orderNumber" class="settings-input" type="number" required>
                </label>
                <p v-if="error" class="settings-field-error" role="alert">{{ error }}</p>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancel(props.entry)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.ADD_DNS_SERVER.ACTION.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
