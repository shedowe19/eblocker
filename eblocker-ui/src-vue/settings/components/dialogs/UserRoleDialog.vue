<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { reactive, ref } from 'vue';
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

async function submit(): Promise<void> {
    if (processing.value) {
        return;
    }
    processing.value = true;
    error.value = '';
    try {
        const saved = await ctx.users.updateUser({ ...user });
        resolve(props.entry, saved || user);
    } catch (e) {
        error.value = i18n.t('ADMINCONSOLE.USERS.DETAILS.NOTIFICATION.ERROR_SAVE_USER');
    } finally {
        processing.value = false;
    }
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.EDIT_USER_ROLE.TITLE')" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="submit">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_USER_ROLE.TITLE') }}</h2>
            <div class="settings-dialog-content">
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_USER_ROLE.LABEL') }}</span>
                    <select v-model="user.userRole" class="settings-select" @change="onRoleChange">
                        <option :value="roles.PARENT">{{ i18n.t('ADMINCONSOLE.DIALOG.ADD_USER.LABEL_PARENT') }}</option>
                        <option :value="roles.CHILD">{{ i18n.t('ADMINCONSOLE.DIALOG.ADD_USER.LABEL_CHILD') }}</option>
                        <option :value="roles.OTHER">{{ i18n.t('ADMINCONSOLE.DIALOG.ADD_USER.LABEL_OTHER') }}</option>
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
                    {{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_USER_ROLE.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary" :disabled="processing">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_USER_ROLE.ACTION.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
