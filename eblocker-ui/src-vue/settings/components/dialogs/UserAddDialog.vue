<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, reactive, ref } from 'vue';
import { ApiError } from '../../../shared/api/http';
import type { DialogEntry } from '../../dialog';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { ctx, i18n, resolve, cancel } = useDialog();

const user = reactive<Record<string, any>>(JSON.parse(JSON.stringify(props.entry.props.user || {})));
const error = ref('');
const processing = ref(false);
const roles = ctx.users.getUserRoles();

function dateToInput(timestamp: number | undefined): string {
    if (!timestamp) {
        return '';
    }
    const date = new Date(timestamp);
    const month = String(date.getMonth() + 1).padStart(2, '0');
    const day = String(date.getDate()).padStart(2, '0');
    return date.getFullYear() + '-' + month + '-' + day;
}

const birthdayInput = ref(dateToInput(user.birthday));
if (user.userRole === undefined) {
    user.userRole = 'PARENT';
}
if (user.userRole === 'CHILD' && !user.birthday) {
    user.birthday = Date.now();
    birthdayInput.value = dateToInput(user.birthday);
}

function onRoleChange(): void {
    if (user.userRole !== 'CHILD') {
        user.birthday = undefined;
        birthdayInput.value = '';
    } else if (!user.birthday) {
        user.birthday = Date.now();
        birthdayInput.value = dateToInput(user.birthday);
    }
}

function onBirthdayChange(): void {
    if (birthdayInput.value) {
        const parts = birthdayInput.value.split('-').map((part) => parseInt(part, 10));
        user.birthday = new Date(parts[0], parts[1] - 1, parts[2]).getTime();
    } else {
        user.birthday = undefined;
    }
}

const roleOptions = computed(() => [
    { value: roles.PARENT, labelKey: 'ADMINCONSOLE.DIALOG.ADD_USER.LABEL_PARENT' },
    { value: roles.CHILD, labelKey: 'ADMINCONSOLE.DIALOG.ADD_USER.LABEL_CHILD' },
    { value: roles.OTHER, labelKey: 'ADMINCONSOLE.DIALOG.ADD_USER.LABEL_OTHER' }
]);

async function submit(): Promise<void> {
    error.value = '';
    const name = typeof user.name === 'string' ? user.name : '';
    if (name.trim() === '') {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.ADD_USER.ERROR.NAME_REQUIRED');
        return;
    }
    if (name.length > 16) {
        error.value = i18n.t('ADMINCONSOLE.DIALOG.ADD_USER.ERROR.NAME_TOO_LONG');
        return;
    }
    if (processing.value) {
        return;
    }
    processing.value = true;
    try {
        await ctx.users.uniqueName(name, user.id);
    } catch (e) {
        error.value = i18n.t(e instanceof ApiError && e.status !== 409
            ? 'ADMINCONSOLE.DIALOG.ADD_USER.ERROR.NAME_CHECK_FAILED'
            : 'ADMINCONSOLE.DIALOG.ADD_USER.ERROR.NAME_NOT_UNIQUE');
        processing.value = false;
        return;
    }
    try {
        const newUser = await ctx.users.createUserWithProfile({ ...user });
        resolve(props.entry, newUser);
    } catch (e) {
        error.value = i18n.t('ADMINCONSOLE.USERS.DETAILS.NOTIFICATION.ERROR_SAVE_USER');
    } finally {
        processing.value = false;
    }
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.ADD_USER.TITLE')" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="submit">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.DIALOG.ADD_USER.TITLE') }}</h2>
            <div class="settings-dialog-content">
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.ADD_USER.LABEL_NAME') }}</span>
                    <input v-model="user.name" class="settings-input" type="text" maxlength="16" required>
                </label>
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.ADD_USER.LABEL_CHILD') }} / {{ i18n.t('ADMINCONSOLE.DIALOG.ADD_USER.LABEL_PARENT') }}</span>
                    <select v-model="user.userRole" class="settings-select" @change="onRoleChange">
                        <option v-for="option in roleOptions" :key="option.value" :value="option.value">
                            {{ i18n.t(option.labelKey) }}
                        </option>
                    </select>
                </label>
                <label v-if="user.userRole === 'CHILD'" class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.ADD_USER.LABEL_BIRTHDAY') }}</span>
                    <input v-model="birthdayInput" class="settings-input" type="date" @change="onBirthdayChange">
                </label>
                <p v-if="error" class="settings-field-error" role="alert">{{ error }}</p>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" :disabled="processing" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.ADD_USER.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary" :disabled="processing">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.ADD_USER.ACTION.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
