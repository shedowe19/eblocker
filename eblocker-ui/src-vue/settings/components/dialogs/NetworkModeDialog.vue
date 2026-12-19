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
const config = props.entry.props.config as Record<string, any>;
const networkMode = ref(config.automatic ? 'auto' : config.expertMode ? 'expert' : 'individual');

function submit(): void {
    const copy = { ...config };
    if (networkMode.value === 'auto') {
        copy.automatic = true;
        copy.expertMode = false;
    } else if (networkMode.value === 'individual') {
        copy.automatic = false;
        copy.expertMode = false;
    } else {
        copy.automatic = false;
        copy.expertMode = true;
    }
    resolve(props.entry, copy);
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.EDIT_NETWORK_MODE.TITLE')" dialog-class="settings-network-mode-dialog" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="submit">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_NETWORK_MODE.TITLE') }}</h2>
            <div class="settings-dialog-content">
                <label class="settings-radio-single">
                    <input v-model="networkMode" type="radio" value="auto">
                    <span>
                        <strong>{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_NETWORK_MODE.AUTO.TITLE') }}</strong>
                        <span class="settings-radio-text">{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_NETWORK_MODE.AUTO.TEXT') }}</span>
                    </span>
                </label>
                <label class="settings-radio-single">
                    <input v-model="networkMode" type="radio" value="individual">
                    <span>
                        <strong>{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_NETWORK_MODE.INDIVIDUAL.TITLE') }}</strong>
                        <span class="settings-radio-text">{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_NETWORK_MODE.INDIVIDUAL.TEXT') }}</span>
                    </span>
                </label>
                <label class="settings-radio-single">
                    <input v-model="networkMode" type="radio" value="expert">
                    <span>
                        <strong>{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_NETWORK_MODE.EXPERT.TITLE') }}</strong>
                        <span class="settings-radio-text">{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_NETWORK_MODE.EXPERT.TEXT') }}</span>
                    </span>
                </label>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_NETWORK_MODE.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_NETWORK_MODE.ACTION.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
