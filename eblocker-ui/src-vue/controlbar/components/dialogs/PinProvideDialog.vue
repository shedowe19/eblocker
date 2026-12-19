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
import { computed, inject, ref } from 'vue';
import { controlbarContextKey } from '../../context';
import type { ControlbarUser } from '../../types';
import DialogFrame from './DialogFrame.vue';

const props = defineProps<{
    user: ControlbarUser;
    mode: 'selectUser' | 'askForPin' | 'confirmLock';
    lockEnabled: boolean;
    users: ControlbarUser[];
    onOk: (user: ControlbarUser, pin?: string) => Promise<unknown> | unknown;
    onLock: () => Promise<unknown> | unknown;
    onCancel: () => void;
}>();

const ctx = inject(controlbarContextKey)!;
const t = ctx.i18n.t;

const mode = ref(props.mode);
const selectedUser = ref<ControlbarUser>(props.user || {});
const pin = ref('');
const submitted = ref(false);
const touched = ref(false);
const error = ref<string | undefined>(undefined);
const busy = ref(false);

const sortedUsers = computed(() => (props.users || []).slice().sort((a, b) => {
    const aName = (a.name || '').toUpperCase();
    const bName = (b.name || '').toUpperCase();
    return aName < bName ? -1 : aName > bName ? 1 : 0;
}));

const selectedUserId = computed<number | undefined>({
    get: () => selectedUser.value ? selectedUser.value.id : undefined,
    set: (id: number | undefined) => {
        const found = sortedUsers.value.find((user) => user.id === id);
        if (found) {
            selectedUser.value = found;
        }
    }
});

const userDisplayName = computed(() => {
    const user = selectedUser.value || {};
    const name = user.name ? t(user.name) : '';
    if (user.nameKey) {
        return t(user.nameKey, { name });
    }
    return name;
});

const ariaLabel = computed(() => {
    if (mode.value === 'selectUser') {
        return t('PARENTAL_CONTROL_DIALOG_PROVIDE_PIN_SELECT_USER_TITLE');
    }
    if (mode.value === 'askForPin') {
        return t('CONTROLBAR.DIALOGS.PIN.PIN_SELECT_USER.HEADER');
    }
    return t('CONTROLBAR.DIALOGS.PIN.PIN_LOCK.HEADER');
});

const submitLabel = computed(() => {
    if (mode.value === 'selectUser') {
        return t('CONTROLBAR.DIALOGS.PIN.BUTTON.LOGIN');
    }
    if (mode.value === 'askForPin') {
        return t('CONTROLBAR.DIALOGS.PIN.BUTTON.OK');
    }
    return t('CONTROLBAR.DIALOGS.PIN.BUTTON.LOCK');
});

const showRequiredError = computed(() =>
    (submitted.value || touched.value) && pin.value === '' && mode.value === 'askForPin');
const showInvalidError = computed(() =>
    error.value === 'pinInvalid' && mode.value === 'askForPin');

function cancel(): void {
    props.onCancel();
    ctx.dialog.reject();
}

function confirmLock(): void {
    mode.value = 'confirmLock';
    submitted.value = false;
    touched.value = false;
    error.value = undefined;
    pin.value = '';
}

async function doChangeUser(): Promise<void> {
    submitted.value = true;
    error.value = undefined;
    if (pin.value === '') {
        return;
    }
    busy.value = true;
    try {
        const result = await props.onOk(selectedUser.value, pin.value);
        ctx.dialog.resolve(result);
    } catch (reason) {
        error.value = typeof reason === 'string' ? reason : String(reason);
    } finally {
        busy.value = false;
    }
}

async function lock(): Promise<void> {
    busy.value = true;
    try {
        await props.onLock();
    } catch (error) {
        // Notification is shown by the UserService.
    } finally {
        busy.value = false;
        ctx.dialog.resolve();
    }
}

async function doSelectUser(): Promise<void> {
    if (!selectedUser.value.containsPin) {
        busy.value = true;
        try {
            const result = await props.onOk(selectedUser.value);
            ctx.dialog.resolve(result);
        } catch (error) {
            // Notification is shown by the UserService.
        } finally {
            busy.value = false;
        }
        return;
    }
    mode.value = 'askForPin';
    submitted.value = false;
    touched.value = false;
    error.value = undefined;
}

function commit(): void {
    if (mode.value === 'askForPin') {
        void doChangeUser();
    } else if (mode.value === 'selectUser') {
        void doSelectUser();
    } else if (mode.value === 'confirmLock') {
        void lock();
    }
}

function onDismiss(): void {
    cancel();
}
</script>

<template>
    <DialogFrame panel-id="pin-dialog" :dialog-label="ariaLabel" @dismiss="onDismiss">
        <form class="pin-form" novalidate @submit.prevent="commit">
            <div class="controlbar-dialog-content pin-dialog-content">
                <div v-if="mode === 'selectUser'">
                    <h2>{{ t('PARENTAL_CONTROL_DIALOG_PROVIDE_PIN_SELECT_USER_TITLE') }}</h2>
                    <p>{{ t('PARENTAL_CONTROL_DIALOG_PROVIDE_PIN_SELECT_USER_TEXT') }}</p>
                </div>

                <div v-if="mode === 'askForPin'">
                    <h2>{{ t('CONTROLBAR.DIALOGS.PIN.PIN_SELECT_USER.HEADER') }}</h2>
                    <p>
                        <span>{{ t('CONTROLBAR.DIALOGS.PIN.PIN_SELECT_USER.BODY_PRE') }}</span><b>{{ userDisplayName }}</b><span>{{ t('CONTROLBAR.DIALOGS.PIN.PIN_SELECT_USER.BODY_POST') }}</span>
                    </p>
                    <p v-if="lockEnabled">{{ t('CONTROLBAR.DIALOGS.PIN.PIN_SELECT_USER.BODY_LOCK') }}</p>
                </div>

                <div v-if="mode === 'confirmLock'">
                    <h2>{{ t('CONTROLBAR.DIALOGS.PIN.PIN_LOCK.HEADER') }}</h2>
                    <p>{{ t('CONTROLBAR.DIALOGS.PIN.PIN_LOCK.BODY') }}</p>
                </div>

                <div v-if="mode === 'selectUser'" class="controlbar-input-container">
                    <label for="provide-pin-select-user">
                        {{ t('PARENTAL_CONTROL_DIALOG_PROVIDE_PIN_SELECT_USER_LABEL') }}
                    </label>
                    <select id="provide-pin-select-user" v-model="selectedUserId" class="controlbar-select">
                        <option
                            v-for="user in sortedUsers"
                            :key="user.id"
                            :value="user.id"
                        >{{ user.nameKey ? t(user.nameKey, { name: user.name }) : user.name }}</option>
                    </select>
                </div>

                <div v-if="mode === 'askForPin'" class="controlbar-input-container pin-input-container">
                    <label for="provide-pin-input">{{ t('CONTROLBAR.DIALOGS.PIN.INPUT') }}</label>
                    <input
                        id="provide-pin-input"
                        v-model="pin"
                        name="userPin"
                        type="password"
                        autocomplete="off"
                        required
                        @blur="touched = true"
                    >
                    <div v-if="showRequiredError || showInvalidError" class="controlbar-input-error">
                        <span v-if="showInvalidError">{{ t('CONTROLBAR.DIALOGS.PIN.ERROR.INVALID') }}</span>
                        <span v-else>{{ t('CONTROLBAR.DIALOGS.PIN.ERROR.REQUIRED') }}</span>
                    </div>
                </div>
            </div>

            <div class="controlbar-dialog-actions pin-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancel">
                    {{ t('CONTROLBAR.DIALOGS.PIN.BUTTON.CANCEL') }}
                </button>
                <button
                    v-if="lockEnabled && (mode === 'selectUser' || mode === 'askForPin')"
                    type="button"
                    class="eb-button eb-button-secondary"
                    @click="confirmLock"
                >
                    {{ t('CONTROLBAR.DIALOGS.PIN.BUTTON.LOCK') }}
                </button>
                <button
                    type="submit"
                    class="eb-button eb-button-primary"
                    :disabled="busy"
                >
                    {{ submitLabel }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
