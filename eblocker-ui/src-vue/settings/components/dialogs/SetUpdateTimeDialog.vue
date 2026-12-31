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

const original = props.entry.props.config as { beginTime: Date; endTime?: Date };
const beginDate = original && original.beginTime ? new Date(original.beginTime) : new Date();
const beginHour = ref<number>(beginDate.getHours());
const beginMinute = ref<number>(beginDate.getMinutes());
const updateIntervalHours = props.entry.props.updateIntervalHours || 2;
const processing = ref(false);
const error = ref('');

const endTime = computed(() => {
    const date = new Date(beginDate);
    date.setHours(beginHour.value + updateIntervalHours);
    date.setMinutes(beginMinute.value);
    return date;
});

const hours = Array.from({ length: 24 }, (_, index) => index);
const minutes = Array.from({ length: 12 }, (_, index) => index * 5);
const timeFormat = computed(() => i18n.t('ADMINCONSOLE.UPDATE.TIME_FORMAT'));

function formatTime(date: Date): string {
    const h = date.getHours();
    const m = date.getMinutes();
    return (h < 10 ? '0' : '') + h + ':' + (m < 10 ? '0' : '') + m;
}

async function apply(): Promise<void> {
    if (processing.value) {
        return;
    }
    processing.value = true;
    error.value = '';
    try {
        const config = {
            beginHour: beginHour.value,
            beginMin: beginMinute.value,
            endHour: endTime.value.getHours(),
            endMin: endTime.value.getMinutes()
        };
        const response = await ctx.update.setAutoUpdateConfig(config);
        resolve(props.entry, response.data);
    } catch (e) {
        error.value = i18n.t('ADMINCONSOLE.UPDATE.NOTIFICATION.ERROR_UPDATES_FAILED');
    } finally {
        processing.value = false;
    }
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.SET_AUTO_TIME.TITLE')" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="apply">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.DIALOG.SET_AUTO_TIME.TITLE') }}</h2>
            <div class="settings-dialog-content">
                <div class="settings-time-range">
                    <span>{{ i18n.t('ADMINCONSOLE.DIALOG.SET_AUTO_TIME.TIME_RANGE_LABEL') }}</span>
                    <label class="sr-only" for="update-begin-hour">{{ i18n.t('ADMINCONSOLE.DIALOG.SET_AUTO_TIME.HOUR') }}</label>
                    <select id="update-begin-hour" v-model.number="beginHour" class="settings-select settings-select-small">
                        <option v-for="h in hours" :key="h" :value="h">{{ (h < 10 ? '0' : '') + h }}</option>
                    </select>
                    <span>:</span>
                    <label class="sr-only" for="update-begin-minute">{{ i18n.t('ADMINCONSOLE.DIALOG.SET_AUTO_TIME.MINUTE') }}</label>
                    <select id="update-begin-minute" v-model.number="beginMinute" class="settings-select settings-select-small">
                        <option v-for="m in minutes" :key="m" :value="m">{{ (m < 10 ? '0' : '') + m }}</option>
                    </select>
                    <span>{{ i18n.t('ADMINCONSOLE.DIALOG.SET_AUTO_TIME.TIME_RANGE_CONJ') }}</span>
                    <span>{{ formatTime(endTime) }}</span>
                    <span>{{ i18n.t('ADMINCONSOLE.DIALOG.SET_AUTO_TIME.TIME_RANGE_OCLOCK') }}</span>
                </div>
                <p v-if="error" class="settings-field-error" role="alert">{{ error }}</p>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" :disabled="processing" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.SET_AUTO_TIME.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary" :disabled="processing">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.SET_AUTO_TIME.ACTION.APPLY') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
