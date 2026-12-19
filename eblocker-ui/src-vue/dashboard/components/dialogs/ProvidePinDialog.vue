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
import { dashboardContextKey } from '../../context';
import type { ProvidePinDialogRequest } from '../../dialog';
import type { DashboardUser } from '../../types';
import DialogFrame from '../DialogFrame.vue';

const props = defineProps<{ request: ProvidePinDialogRequest }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const mode = ref<'selectUser' | 'askForPin' | 'confirmLock'>(props.request.mode);
const selectedUser = ref<DashboardUser>({ ...(props.request.user || {}) });
const pin = ref('');
const submitted = ref(false);
const touched = ref(false);
const error = ref<string | undefined>(undefined);
const busy = ref(false);

const sortedUsers = computed(() => (props.request.users || []).slice().sort((a, b) => {
    const aName = (a.name || '').toUpperCase();
    const bName = (b.name || '').toUpperCase();
    return aName < bName ? -1 : aName > bName ? 1 : 0;
}));

const selectedUserId = computed<number | undefined>({
    get: () => selectedUser.value ? selectedUser.value.id : undefined,
    set: (id: number | undefined) => {
        const found = sortedUsers.value.find((user) => user.id === id);
        if (found) {
            selectedUser.value = { ...found };
        }
    }
});

function displayUser(user: DashboardUser): string {
    if (user.nameKey) {
        return t(user.nameKey, { name: t(user.name || '') });
    }
    return t(user.name || '');
}

const userDisplayName = computed(() => displayUser(selectedUser.value || {}));

const ariaLabel = computed(() => {
    if (mode.value === 'confirmLock') {
        return t('DIALOGS.PIN.PIN_LOCK.HEADER');
    }
    return t('DIALOGS.PIN.PIN_SELECT_USER.HEADER');
});

const submitLabel = computed(() => {
    if (mode.value === 'selectUser') {
        return t('DIALOGS.PIN.BUTTON.LOGIN');
    }
    if (mode.value === 'askForPin') {
        return t('DIALOGS.PIN.BUTTON.OK');
    }
    return t('DIALOGS.PIN.BUTTON.LOCK');
});

const showRequiredError = computed(() =>
    (submitted.value || touched.value) && pin.value === '' &&
    (mode.value === 'askForPin' || mode.value === 'selectUser'));
const showInvalidError = computed(() =>
    error.value === 'pinInvalid' && (mode.value === 'askForPin' || mode.value === 'selectUser'));

function cancel(): void {
    props.request.onCancel();
    ctx.dialogController.reject();
}

function confirmLockMode(): void {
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
        const result = await props.request.onOk(selectedUser.value, pin.value);
        ctx.dialogController.resolve(result);
    } catch (reason) {
        error.value = typeof reason === 'string' ? reason : String(reason);
    } finally {
        busy.value = false;
    }
}

async function lock(): Promise<void> {
    busy.value = true;
    try {
        await props.request.onLock();
    } catch (e) {
        // Error handling is performed by the caller.
    } finally {
        busy.value = false;
        ctx.dialogController.resolve();
    }
}

function commit(): void {
    if (mode.value === 'askForPin' || mode.value === 'selectUser') {
        void doChangeUser();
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
        <form class="dashboard-dialog-form pin-form" novalidate @submit.prevent="commit">
            <div class="dashboard-dialog-content">
                <template v-if="mode === 'askForPin'">
                    <h2>{{ t('DIALOGS.PIN.PIN_SELECT_USER.HEADER') }}</h2>
                    <p>
                        <span>{{ t('DIALOGS.PIN.PIN_SELECT_USER.BODY_PRE') }}</span>
                        <b>{{ userDisplayName }}</b><span>{{ t('DIALOGS.PIN.PIN_SELECT_USER.BODY_POST') }}</span>
                    </p>
                    <p v-if="request.lockEnabled">{{ t('DIALOGS.PIN.PIN_SELECT_USER.BODY_LOCK') }}</p>
                </template>
                <template v-if="mode === 'confirmLock'">
                    <h2>{{ t('DIALOGS.PIN.PIN_LOCK.HEADER') }}</h2>
                    <p>{{ t('DIALOGS.PIN.PIN_LOCK.BODY') }}</p>
                </template>

                <div v-if="mode === 'selectUser'" class="dashboard-field">
                    <label for="pin-select-user">{{ t('DIALOGS.PIN.PIN_SELECT_USER.LABEL') }}</label>
                    <select id="pin-select-user" v-model="selectedUserId" class="dashboard-select">
                        <option
                            v-for="user in sortedUsers"
                            :key="user.id"
                            :value="user.id"
                        >{{ displayUser(user) }}</option>
                    </select>
                </div>

                <div v-if="mode === 'askForPin' || mode === 'selectUser'" class="dashboard-field">
                    <label for="pin-input">{{ t('DIALOGS.PIN.INPUT') }}</label>
                    <input
                        id="pin-input"
                        v-model="pin"
                        name="userPin"
                        type="password"
                        autocomplete="off"
                        required
                        @blur="touched = true"
                    >
                    <div v-if="showRequiredError || showInvalidError || error" class="dashboard-field-error" role="alert">
                        <span v-if="showInvalidError">{{ t('DIALOGS.PIN.ERROR.INVALID') }}</span>
                        <span v-else-if="showRequiredError">{{ t('DIALOGS.PIN.ERROR.REQUIRED') }}</span>
                        <span v-else-if="error === 'notPermitted'">{{ t('DIALOGS.PIN.ERROR.INVALID') }}</span>
                        <span v-else-if="error">{{ t('DIALOGS.PIN.ERROR.INVALID') }}</span>
                    </div>
                </div>
            </div>
            <div class="dashboard-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancel">
                    {{ t('DIALOGS.PIN.BUTTON.CANCEL') }}
                </button>
                <button
                    v-if="request.lockEnabled && (mode === 'selectUser' || mode === 'askForPin')"
                    type="button"
                    class="eb-button eb-button-secondary"
                    @click="confirmLockMode"
                >
                    {{ t('DIALOGS.PIN.BUTTON.LOCK') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary" :disabled="busy">
                    {{ submitLabel }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
