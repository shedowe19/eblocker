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
import type { DialogEntry } from '../../dialog';
import { passwordQuality } from '../../services/utils';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { ctx, i18n, resolve, cancel } = useDialog();

const currentPassword = ref('');
const newPassword = ref('');
const repeatPassword = ref('');
const error = ref('');
const fieldError = ref<'currentPassword' | 'newPassword' | 'repeatPassword' | ''>('');
const processing = ref(false);

const enable = computed(() => props.entry.props.enable === true);
const passwordRequired = computed(() => props.entry.props.passwordRequired === true);
const title = computed(() => {
    if (!enable.value) {
        return i18n.t('ADMINCONSOLE.DIALOG.PASSWORD.TITLE_REMOVE');
    }
    return i18n.t(passwordRequired.value
        ? 'ADMINCONSOLE.DIALOG.PASSWORD.TITLE_CHANGE'
        : 'ADMINCONSOLE.DIALOG.PASSWORD.TITLE_SET');
});
const quality = computed(() => passwordQuality(newPassword.value));

async function submit(): Promise<void> {
    if (processing.value) {
        return;
    }
    error.value = '';
    fieldError.value = '';
    if (passwordRequired.value && currentPassword.value === '') {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.PASSWORD.ERROR.CURRENT_PASSWORD_REQUIRED');
        fieldError.value = 'currentPassword';
        return;
    }
    if (enable.value) {
        if (newPassword.value === '') {
            error.value = i18n.t('ADMINCONSOLE.DIALOG.PASSWORD.ERROR.NEW_PASSWORD_REQUIRED');
            fieldError.value = 'newPassword';
            return;
        }
        if (newPassword.value.length > 50) {
            error.value = i18n.t('ADMINCONSOLE.DIALOG.PASSWORD.ERROR.PASSWORD_TOO_LONG');
            fieldError.value = 'newPassword';
            return;
        }
        if (repeatPassword.value === '') {
            error.value = i18n.t('ADMINCONSOLE.DIALOG.PASSWORD.ERROR.REPEAT_PASSWORD_REQUIRED');
            fieldError.value = 'repeatPassword';
            return;
        }
        if (newPassword.value !== repeatPassword.value) {
            error.value = i18n.t('ADMINCONSOLE.DIALOG.PASSWORD.ERROR.REPEAT_PASSWORD_MISMATCH');
            fieldError.value = 'repeatPassword';
            return;
        }
    }
    processing.value = true;
    try {
        const credentials = { currentPassword: currentPassword.value, newPassword: newPassword.value };
        const result = enable.value
            ? await ctx.password.enable(credentials)
            : await ctx.password.disable(credentials);
        resolve(props.entry, result);
    } catch (err) {
        if (err === 'passwordInvalid') {
            error.value = i18n.t('ADMINCONSOLE.DIALOG.PASSWORD.ERROR.CURRENT_PASSWORD_INVALID');
            fieldError.value = 'currentPassword';
        } else {
            error.value = i18n.t('ADMINCONSOLE.PASSWORD_SERVICE.NOTIFICATION.ERROR_SERVICE_PASSWORD_ENABLE');
        }
    } finally {
        processing.value = false;
    }
}
</script>

<template>
    <DialogFrame :dialog-label="title" dialog-class="settings-password-dialog" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="submit">
            <h2 class="settings-dialog-title">{{ title }}</h2>
            <div class="settings-dialog-content">
                <label v-if="passwordRequired" class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.PASSWORD.LABEL_CURRENT_PASSWORD') }}</span>
                    <input v-model="currentPassword" class="settings-input" type="password" maxlength="50"
                           :aria-invalid="fieldError === 'currentPassword'">
                </label>
                <template v-if="enable">
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.PASSWORD.LABEL_NEW_PASSWORD') }}</span>
                        <input v-model="newPassword" class="settings-input" type="password" maxlength="50"
                               :aria-invalid="fieldError === 'newPassword'">
                    </label>
                    <div class="settings-password-quality">
                        <span>{{ i18n.t('ADMINCONSOLE.DIALOG.PASSWORD.STRENGTH') }}</span>
                        <span class="password-quality-bar" :class="'score-' + quality.score" aria-hidden="true"></span>
                        <span>{{ i18n.t(quality.labelKey, {}) }}</span>
                    </div>
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.PASSWORD.LABEL_REPEAT_PASSWORD') }}</span>
                        <input v-model="repeatPassword" class="settings-input" type="password" maxlength="50"
                               :aria-invalid="fieldError === 'repeatPassword'">
                    </label>
                </template>
                <p v-if="error" class="settings-field-error" role="alert">{{ error }}</p>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" :disabled="processing" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.PASSWORD.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary" :disabled="processing">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.PASSWORD.ACTION.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
