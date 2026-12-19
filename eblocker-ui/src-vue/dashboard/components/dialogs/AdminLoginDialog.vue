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
import { inject, onMounted, ref } from 'vue';
import { dashboardContextKey } from '../../context';
import type { AdminLoginDialogRequest } from '../../dialog';
import { ADMIN_APP_CONTEXT } from '../../services/SecurityService';
import type { DashboardDevice } from '../../types';
import DialogFrame from '../DialogFrame.vue';

const props = defineProps<{ request: AdminLoginDialogRequest }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const adminPasswordRequired = ref(true);
const loggedIn = ref(false);
const adminPassword = ref('');
const backendErrorKey = ref<string | undefined>(undefined);
const devices = ref<DashboardDevice[]>([]);
const submitted = ref(false);
const touched = ref(false);
const busy = ref(false);

onMounted(() => {
    ctx.security.isPasswordRequired(ADMIN_APP_CONTEXT).then((required) => {
        adminPasswordRequired.value = required;
    }, (reason) => {
        ctx.logger.error('Error getting admin password requirement: ' + String(reason));
    });
});

async function loadDevices(): Promise<void> {
    try {
        devices.value = await ctx.deviceSelector.getDevicesByName();
    } catch (reason) {
        ctx.logger.error('Failed: ' + JSON.stringify(reason));
    }
}

function cancel(): void {
    props.request.onCancel(loggedIn.value);
    ctx.dialogController.reject();
}

function selectDevice(deviceId: number | undefined): void {
    if (deviceId === undefined) {
        return;
    }
    props.request.onOk(deviceId);
    ctx.dialogController.resolve();
}

async function login(): Promise<void> {
    submitted.value = true;
    backendErrorKey.value = undefined;
    if (adminPasswordRequired.value && adminPassword.value === '') {
        return;
    }
    busy.value = true;
    try {
        await ctx.security.requestAdminToken(ADMIN_APP_CONTEXT, adminPassword.value);
        loggedIn.value = true;
        await loadDevices();
    } catch (reason) {
        ctx.logger.error('Admin login failed: ' + String(reason));
        if (reason === 'error.credentials.invalid') {
            backendErrorKey.value = 'PASSWORD_INVALID';
        } else if (reason === 'error.credentials.too.soon') {
            backendErrorKey.value = 'PASSWORD_TOO_FREQ';
        } else {
            backendErrorKey.value = 'UNKNOWN';
        }
    } finally {
        busy.value = false;
    }
}

function setAdminPassword(): void {
    ctx.redirect.toConsole(false, '/#!/system/adminpassword');
    cancel();
}

function onDismiss(): void {
    cancel();
}
</script>

<template>
    <DialogFrame
        :dialog-label="t('SHARED.LOGIN.PIN_SELECT_USER.HEADER')"
        dialog-class="admin-login-dialog"
        @dismiss="onDismiss"
    >
        <form class="dashboard-dialog-form" novalidate @submit.prevent="login">
            <div class="dashboard-dialog-content">
                <h2 v-if="!loggedIn">{{ t('SHARED.LOGIN.CARD.TITLE') }}</h2>
                <h2 v-else>{{ t('DIALOGS.LOGIN.SELECT_DEVICE') }}</h2>
                <p v-if="!loggedIn && adminPasswordRequired">{{ t('DIALOGS.LOGIN.EXPLAIN') }}</p>
                <p v-if="!adminPasswordRequired">{{ t('DIALOGS.LOGIN.NO_ADMIN_PASSWORD_SET') }}</p>

                <div v-if="!loggedIn && adminPasswordRequired" class="dashboard-field">
                    <label for="admin-password">{{ t('SHARED.LOGIN.CARD.INPUT.LABEL') }}</label>
                    <input
                        id="admin-password"
                        v-model="adminPassword"
                        name="adminPassword"
                        type="password"
                        autocomplete="current-password"
                        required
                        @blur="touched = true"
                    >
                    <div
                        v-if="(submitted || touched) && adminPassword === ''"
                        class="dashboard-field-error"
                        role="alert"
                    >{{ t('SHARED.LOGIN.CARD.ERROR.PASSWORD_REQUIRED') }}</div>
                    <div
                        v-else-if="backendErrorKey"
                        class="dashboard-field-error"
                        role="alert"
                    >{{ t('SHARED.LOGIN.CARD.ERROR.' + backendErrorKey) }}</div>
                </div>

                <div v-if="loggedIn" class="admin-device-list">
                    <button
                        v-for="device in devices"
                        :key="device.id"
                        type="button"
                        class="admin-device-item"
                        @click="selectDevice(device.id)"
                    >
                        {{ device.name }}
                    </button>
                </div>
            </div>
            <div class="dashboard-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancel">
                    {{ t('SHARED.BUTTON.CANCEL') }}
                </button>
                <button
                    v-if="!loggedIn && adminPasswordRequired"
                    type="submit"
                    class="eb-button eb-button-primary"
                    :disabled="busy"
                >
                    {{ t('SHARED.LOGIN.CARD.TITLE') }}
                </button>
                <button
                    v-if="!loggedIn && !adminPasswordRequired"
                    type="button"
                    class="eb-button eb-button-primary"
                    @click="setAdminPassword"
                >
                    {{ t('DIALOGS.LOGIN.SET_ADMIN_PASSWORD') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
