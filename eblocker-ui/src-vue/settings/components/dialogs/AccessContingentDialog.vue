<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, reactive, ref } from 'vue';
import type { DialogEntry } from '../../dialog';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { i18n, resolve, cancel } = useDialog();

const module = reactive<Record<string, any>>(JSON.parse(JSON.stringify(props.entry.props.module || {})));
const endOfDay = ref(!module.isNew && module.tillMinutes === 1440);

function toTimeString(minutes: number): string {
    const safe = Math.max(0, Math.min(minutes, 1439));
    const hours = Math.floor(safe / 60);
    const mins = safe % 60;
    return (hours < 10 ? '0' : '') + hours + ':' + (mins < 10 ? '0' : '') + mins;
}

const from = ref(toTimeString(module.fromMinutes || 0));
const till = ref(module.tillMinutes >= 1440 ? '23:59' : toTimeString(module.tillMinutes || 0));

const days = Array.from({ length: 9 }, (_, index) => index + 1);

const computedError = computed(() => {
    const fromMinutes = parseTime(from.value);
    const tillMinutes = endOfDay.value ? 1440 : parseTime(till.value);
    if (fromMinutes === undefined || tillMinutes === undefined) {
        return i18n.t('ADMINCONSOLE.DIALOG.EDIT_ACCESS_CONTINGENT.ERROR.REQUIRED');
    }
    if (fromMinutes >= tillMinutes) {
        return i18n.t('ADMINCONSOLE.DIALOG.EDIT_ACCESS_CONTINGENT.ERROR.RANGE_INVALID');
    }
    return '';
});

function parseTime(value: string): number | undefined {
    const match = /^(\d{1,2}):(\d{2})$/.exec(value);
    if (!match) {
        return undefined;
    }
    const hours = parseInt(match[1], 10);
    const minutes = parseInt(match[2], 10);
    if (hours > 23 || minutes > 59) {
        return undefined;
    }
    return hours * 60 + minutes;
}

function save(): void {
    if (computedError.value) {
        return;
    }
    module.fromMinutes = parseTime(from.value);
    module.tillMinutes = endOfDay.value ? 1440 : parseTime(till.value);
    delete module.isNew;
    resolve(props.entry, module);
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.EDIT_ACCESS_CONTINGENT.TITLE_ARIA')" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="save">
            <h2 class="settings-dialog-title">
                {{ i18n.t(module.isNew
                    ? 'ADMINCONSOLE.DIALOG.EDIT_ACCESS_CONTINGENT.TITLE_NEW'
                    : 'ADMINCONSOLE.DIALOG.EDIT_ACCESS_CONTINGENT.TITLE_EDIT') }}
            </h2>
            <div class="settings-dialog-content">
                <div class="settings-inline-fields">
                    <span>{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_ACCESS_CONTINGENT.EVERY') }}</span>
                    <label class="sr-only" for="contingent-day">{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_ACCESS_CONTINGENT.DAY') }}</label>
                    <select id="contingent-day" v-model.number="module.onDay" class="settings-select">
                        <option v-for="day in days" :key="day" :value="day">
                            {{ i18n.t('SHARED.PARENTAL_CONTROL.ACCESS_CONTINGENTS.PARENTAL_CONTROL_DAY_' + day) }}
                        </option>
                    </select>
                </div>
                <div class="settings-inline-fields">
                    <span>{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_ACCESS_CONTINGENT.FROM') }}</span>
                    <label class="sr-only" for="contingent-from">{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_ACCESS_CONTINGENT.FROM') }}</label>
                    <input id="contingent-from" v-model="from" class="settings-input settings-input-time" type="time" required>
                    <span>{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_ACCESS_CONTINGENT.TO') }}</span>
                    <label class="sr-only" for="contingent-till">{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_ACCESS_CONTINGENT.TO') }}</label>
                    <input id="contingent-till" v-model="till" class="settings-input settings-input-time" type="time" :disabled="endOfDay" required>
                </div>
                <label class="settings-checkbox">
                    <input v-model="endOfDay" type="checkbox">
                    <span>{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_ACCESS_CONTINGENT.END_OF_DAY') }}</span>
                </label>
                <p v-if="computedError" class="settings-field-error" role="alert">{{ computedError }}</p>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_ACCESS_CONTINGENT.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_ACCESS_CONTINGENT.ACTION.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
