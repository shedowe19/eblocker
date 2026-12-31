<!--
  Copyright 2026 eBlocker Open Source GmbH

  Licensed under the EUPL, Version 1.2 or - as soon they will be
  approved by the European Commission - subsequent versions of the EUPL
  (the "License"); You may not use this work except in compliance with
  the License. You may obtain a copy of the License at:

    https://joinup.ec.europa.eu/page/eupl-text-11-12

  Unless required by applicable law or agreed to in writing, software
  distributed under the License is distributed on an "AS IS" BASIS,
  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
  implied. See the License for the specific language governing
  permissions and limitations under the License.
-->
<script setup lang="ts">
import { computed, ref } from 'vue';
import { ApiError } from '../../../shared/api/http';
import type { DialogEntry } from '../../dialog';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { ctx, i18n, resolve, cancel } = useDialog();

const value = ref<string>(props.entry.props.value !== undefined && props.entry.props.value !== null
    ? String(props.entry.props.value) : '');
const error = ref('');
const processing = ref(false);

const title = computed(() => {
    const p = props.entry.props;
    if (p.titleText) {
        return p.titleText;
    }
    if (p.titleKey) {
        return i18n.t(p.titleKey);
    }
    return i18n.t('ADMINCONSOLE.DIALOG.EDIT.TITLE_PRE') + ' ' +
        (p.labelKey ? i18n.t(p.labelKey) : (p.labelText || '')) + ' ' + i18n.t('ADMINCONSOLE.DIALOG.EDIT.TITLE_POST');
});
const label = computed(() => {
    const p = props.entry.props;
    return p.labelText || (p.labelKey ? i18n.t(p.labelKey) : '');
});
const inputType = computed(() => props.entry.props.inputType || 'text');

function validate(): boolean {
    const p = props.entry.props;
    error.value = '';
    if (p.required && value.value.trim() === '' && !p.allowEmpty) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.EDIT.ERROR.VALUE_REQUIRED');
        return false;
    }
    const minLength = typeof p.minLength === 'number' ? p.minLength : 0;
    if (value.value.length < minLength) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.EDIT.ERROR.VALUE_TOO_SHORT', { min: minLength });
        return false;
    }
    if (typeof p.maxLength === 'number' && value.value.length > p.maxLength) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.EDIT.ERROR.VALUE_TOO_LONG');
        return false;
    }
    if (p.errorKey) {
        error.value = i18n.t(p.errorKey);
        return false;
    }
    return true;
}

async function submit(): Promise<void> {
    if (!validate() || processing.value) {
        return;
    }
    const p = props.entry.props;
    processing.value = true;
    try {
        if (typeof p.uniqueCheck === 'function') {
            try {
                await p.uniqueCheck(value.value);
            } catch (e) {
                if (e === 'invalid-format') {
                    error.value = i18n.t('ADMINCONSOLE.DIALOG.EDIT.ERROR.INVALID_FORMAT');
                } else if (e instanceof ApiError && e.status !== 409) {
                    error.value = i18n.t('ADMINCONSOLE.DIALOG.EDIT.ERROR.SAVE_FAILED');
                } else {
                    error.value = i18n.t('ADMINCONSOLE.DIALOG.EDIT.ERROR.VALUE_NOT_UNIQUE');
                }
                return;
            }
        }
        if (typeof p.okAction === 'function') {
            try {
                await p.okAction(value.value);
            } catch (e) {
                ctx.logger.error('okAction failed ', e);
                if (e instanceof ApiError && e.status === 409) {
                    error.value = i18n.t('ADMINCONSOLE.DIALOG.EDIT.ERROR.VALUE_NOT_UNIQUE');
                } else if (typeof e === 'string' && i18n.has(e)) {
                    error.value = i18n.t(e);
                } else {
                    error.value = i18n.t('ADMINCONSOLE.DIALOG.EDIT.ERROR.SAVE_FAILED');
                }
                return;
            }
        }
        resolve(props.entry, value.value);
    } finally {
        processing.value = false;
    }
}
</script>

<template>
    <DialogFrame :dialog-label="title" dialog-class="settings-prompt-dialog" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="submit">
            <h2 class="settings-dialog-title">{{ title }}</h2>
            <div class="settings-dialog-content">
                <label class="settings-field">
                    <span class="settings-field-label">{{ label }}</span>
                    <textarea
                        v-if="inputType === 'textarea'"
                        v-model="value"
                        class="settings-input"
                        :rows="entry.props.rows || 6"
                        :maxlength="entry.props.maxLength"
                        :aria-invalid="!!error"
                    ></textarea>
                    <select v-else-if="inputType === 'select'" v-model="value" class="settings-select">
                        <option v-for="option in entry.props.options || []" :key="String(option.value)" :value="option.value">
                            {{ option.labelText || i18n.t(option.labelKey) }}
                        </option>
                    </select>
                    <input
                        v-else-if="inputType === 'date'"
                        v-model="value"
                        class="settings-input"
                        type="date"
                        :aria-invalid="!!error"
                    >
                    <input
                        v-else
                        v-model="value"
                        class="settings-input"
                        :type="inputType === 'number' ? 'number' : inputType === 'password' ? 'password' : 'text'"
                        :maxlength="entry.props.maxLength"
                        :aria-invalid="!!error"
                    >
                </label>
                <p v-if="error" class="settings-field-error" role="alert">{{ error }}</p>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" :disabled="processing" @click="cancel(entry)">
                    {{ i18n.t(entry.props.cancelKey || 'ADMINCONSOLE.DIALOG.EDIT.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary" :disabled="processing">
                    {{ i18n.t(entry.props.okKey || 'ADMINCONSOLE.DIALOG.EDIT.ACTION.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
