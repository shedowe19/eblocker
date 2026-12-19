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

const appModules = ((props.entry.props.appModules || []) as Array<Record<string, any>>)
    .filter((module) => !module.hidden)
    .sort((a, b) => String(a.name || '').toLowerCase().localeCompare(String(b.name || '').toLowerCase()));
const selectedDomains = (props.entry.props.selectedDomains || []) as Array<Record<string, any>>;
const domainsIps = ref(selectedDomains.map((connection) => connection.domainIp).filter((value) => value).join('\n'));
const selectedModuleName = ref(appModules.length > 0 ? appModules[0].name : '');
const error = ref('');
const processing = ref(false);

const selectedModule = computed(() => appModules.find((module) => module.name === selectedModuleName.value));

async function save(): Promise<void> {
    error.value = '';
    const module = selectedModule.value;
    if (!module) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.ERROR.SERVER_ERROR');
        return;
    }
    const newDomains = domainsIps.value.split('\n').map((line) => line.trim()).filter((line) => line.length > 0);
    if (newDomains.length === 0) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.TRUSTED_DOMAIN.ERROR.DOMAINS_REQUIRED');
        return;
    }
    if (processing.value) {
        return;
    }
    processing.value = true;
    try {
        const copy = JSON.parse(JSON.stringify(module));
        copy.whitelistedDomainsIps = (copy.whitelistedDomainsIps || []).concat(newDomains);
        const response = await ctx.trustedApps.save(copy);
        const savedModule = response.data;
        savedModule.enabled = true;
        await ctx.trustedApps.toggleAppModule(savedModule);
        resolve(props.entry, savedModule);
    } catch (e) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.ERROR.SERVER_ERROR');
    } finally {
        processing.value = false;
    }
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.ADD_DOMAINIP_TO_APP.TITLE')" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="save">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.DIALOG.ADD_DOMAINIP_TO_APP.TITLE') }}</h2>
            <div class="settings-dialog-content">
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.ADD_DOMAINIP_TO_APP.SSL_ERRORS_DIALOG_APP') }}</span>
                    <select v-model="selectedModuleName" class="settings-select">
                        <option v-for="module in appModules" :key="module.name" :value="module.name">{{ module.name }}</option>
                    </select>
                </label>
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.ADD_DOMAINIP_TO_APP.SSL_ERROR_DIALOG_DOMAINSIPS') }}</span>
                    <textarea v-model="domainsIps" class="settings-input" rows="6"></textarea>
                </label>
                <p v-if="error" class="settings-field-error" role="alert">{{ error }}</p>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" :disabled="processing" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.ADD_DOMAINIP_TO_APP.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary" :disabled="processing">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.ADD_DOMAINIP_TO_APP.ACTION.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
