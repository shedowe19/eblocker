<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import type { DialogEntry } from '../../dialog';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { i18n, resolve, cancel } = useDialog();

const usageByDay: Array<Record<string, any>> = Array.isArray(props.entry.props.usageByDay)
    ? props.entry.props.usageByDay as Array<Record<string, any>>
    : [];
usageByDay.forEach((usage) => {
    usage.displayHours = Math.floor(usage.minutes / 60);
    usage.displayMinutes = usage.minutes % 60;
});
const hours = Array.from({ length: 25 }, (_, index) => index);
const minutes = [0, 15, 30, 45];

function onHoursChange(usage: Record<string, any>): void {
    if (usage.displayHours === 24) {
        usage.displayMinutes = 0;
    }
    updateMinutes(usage);
}

function updateMinutes(usage: Record<string, any>): void {
    usage.minutes = Number(usage.displayHours) * 60 + Number(usage.displayMinutes);
}

function save(): void {
    usageByDay.forEach((usage) => updateMinutes(usage));
    resolve(props.entry, undefined);
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.EDIT_ACCESS_USAGE.TITLE_ARIA')" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="save">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_ACCESS_USAGE.TITLE') }}</h2>
            <div class="settings-dialog-content">
                <div v-for="usage in usageByDay" :key="String(usage.day)" class="settings-usage-row">
                    <span class="settings-usage-day">{{ i18n.t('SHARED.PARENTAL_CONTROL.ACCESS_CONTINGENTS.' + usage.label) }}</span>
                    <select v-model.number="usage.displayHours" class="settings-select settings-select-small" @change="onHoursChange(usage)">
                        <option v-for="hour in hours" :key="hour" :value="hour">{{ hour }}</option>
                    </select>
                    <span>{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_ACCESS_USAGE.HOURS') }}</span>
                    <select v-model.number="usage.displayMinutes" class="settings-select settings-select-small"
                            :disabled="usage.displayHours === 24" @change="updateMinutes(usage)">
                        <option v-for="minute in minutes" :key="minute" :value="minute">{{ minute }}</option>
                    </select>
                    <span>{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_ACCESS_USAGE.MINUTES') }}</span>
                </div>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_ACCESS_USAGE.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_ACCESS_USAGE.ACTION.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
