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
const { i18n, resolve, cancel } = useDialog();

const devices = (props.entry.props.devices || []) as Array<Record<string, any>>;
const checked = ref<Record<string, boolean>>({});
const search = ref('');

const filtered = computed(() => devices.filter((device) => {
    if (!search.value) {
        return true;
    }
    const term = search.value.toLowerCase();
    return [device.displayName, device.name, device.vendor, device.displayIpAddresses, device.hardwareAddress]
        .some((value) => typeof value === 'string' && value.toLowerCase().includes(term));
}));

const anySelected = computed(() => filtered.value.some((device) => checked.value[String(device.id)]));

function fieldLabel(device: Record<string, any>): string {
    if (typeof device.displayName === 'string' && device.displayName !== '') {
        return device.displayName;
    }
    if (typeof device.name === 'string' && device.name !== '') {
        return device.name;
    }
    return Array.isArray(device.ipAddresses) ? device.ipAddresses.join(', ') : (device.hardwareAddress || '');
}

function ok(): void {
    const result = filtered.value.filter((device) => checked.value[String(device.id)]);
    resolve(props.entry, result);
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.ADD_DEVICE_TO_USER.TITLE')" @dismiss="cancel(entry)">
        <div class="settings-dialog-form">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.DIALOG.ADD_DEVICE_TO_USER.TITLE') }}</h2>
            <div class="settings-dialog-content">
                <input v-model="search" class="settings-input" type="search" :placeholder="i18n.t('ADMINCONSOLE.TABLE.SEARCH_LABEL')">
                <div class="settings-device-picker">
                    <label v-for="device in filtered" :key="String(device.id)" class="settings-checkbox settings-device-row">
                        <input v-model="checked[String(device.id)]" type="checkbox">
                        <span class="settings-device-name">{{ fieldLabel(device) }}</span>
                        <span class="settings-device-ip">{{ Array.isArray(device.ipAddresses) ? device.ipAddresses.join(', ') : '' }}</span>
                    </label>
                    <p v-if="filtered.length === 0" class="settings-empty">{{ i18n.t('ADMINCONSOLE.DIALOG.ADD_DEVICE_TO_USER.TABLE_EMPTY') }}</p>
                </div>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.ADD_DEVICE_TO_USER.ACTION.CANCEL') }}
                </button>
                <button type="button" class="eb-button eb-button-primary" :disabled="!anySelected" @click="ok">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.ADD_DEVICE_TO_USER.ACTION.OK') }}
                </button>
            </div>
        </div>
    </DialogFrame>
</template>
