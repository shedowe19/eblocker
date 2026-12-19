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
import { inject, ref } from 'vue';
import { dashboardContextKey } from '../../context';
import type { ChangePinDialogRequest } from '../../dialog';
import DialogFrame from '../DialogFrame.vue';

const props = defineProps<{ request: ChangePinDialogRequest }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const oldPin = ref('');
const newPin = ref('');
const newPinAgain = ref('');
const submitted = ref(false);
const touchedOld = ref(false);
const touchedNew = ref(false);
const touchedAgain = ref(false);
const oldPinBackendInvalid = ref(false);
const busy = ref(false);

function resetPin(): void {
    props.request.module.oldPin = undefined;
    props.request.module.newPin = undefined;
    props.request.module.newPinAgain = undefined;
}

function cancel(): void {
    resetPin();
    ctx.dialogController.reject(props.request.module);
}

function save(): void {
    submitted.value = true;
    oldPinBackendInvalid.value = false;
    if (props.request.module.containsPin && oldPin.value === '') {
        return;
    }
    if (newPin.value === '' || newPin.value.length < 4 || newPin.value.length > 16) {
        return;
    }
    if (newPinAgain.value === '' || newPinAgain.value !== newPin.value) {
        return;
    }
    const payload = {
        ...props.request.module,
        oldPin: oldPin.value,
        newPin: newPin.value,
        newPinAgain: newPinAgain.value
    };
    busy.value = true;
    ctx.userService.savePin(payload).then(() => {
        props.request.module.containsPin = true;
        oldPin.value = '';
        newPin.value = '';
        newPinAgain.value = '';
        resetPin();
        ctx.dialogController.resolve(props.request.module);
    }, () => {
        oldPinBackendInvalid.value = true;
    }).finally(() => {
        busy.value = false;
    });
}

function onDismiss(): void {
    cancel();
}

function displayName(): string {
    const module = props.request.module;
    return module.nameKey ? t(module.nameKey, { name: t(module.name || '') }) : t(module.name || '');
}
</script>

<template>
    <DialogFrame panel-id="change-pin-dialog" :dialog-label="t('DIALOGS.PIN.PIN_CHANGE.HEADER')" @dismiss="onDismiss">
        <form class="dashboard-dialog-form" novalidate @submit.prevent="save">
            <div class="dashboard-dialog-content">
                <h2 v-if="request.module.containsPin">
                    {{ t('DIALOGS.PIN.PIN_CHANGE.HEADER', { name: displayName() }) }}
                </h2>
                <h2 v-else>
                    {{ t('DIALOGS.PIN.PIN_SET.HEADER', { name: displayName() }) }}
                </h2>

                <div v-if="request.module.containsPin" class="dashboard-field">
                    <label for="old-pin">{{ t('DIALOGS.PIN.PIN_CHANGE.INPUT_CURRENT') }}</label>
                    <input
                        id="old-pin"
                        v-model="oldPin"
                        name="oldPin"
                        type="password"
                        autocomplete="off"
                        required
                        @blur="touchedOld = true"
                    >
                    <div v-if="(submitted || touchedOld) && oldPin === ''" class="dashboard-field-error" role="alert">
                        {{ t('DIALOGS.PIN.PIN_CHANGE.ERROR.REQUIRED') }}
                    </div>
                    <div v-else-if="oldPinBackendInvalid" class="dashboard-field-error" role="alert">
                        {{ t('DIALOGS.PIN.PIN_CHANGE.ERROR.INVALID') }}
                    </div>
                </div>

                <div class="dashboard-field">
                    <label for="new-pin">{{ t('DIALOGS.PIN.PIN_CHANGE.INPUT_NEW') }}</label>
                    <input
                        id="new-pin"
                        v-model="newPin"
                        name="newPin1"
                        type="password"
                        autocomplete="off"
                        minlength="4"
                        maxlength="16"
                        required
                        @blur="touchedNew = true"
                    >
                    <div v-if="(submitted || touchedNew) && newPin === ''" class="dashboard-field-error" role="alert">
                        {{ t('DIALOGS.PIN.PIN_CHANGE.ERROR.REQUIRED') }}
                    </div>
                    <div v-else-if="(submitted || touchedNew) && newPin.length > 16" class="dashboard-field-error" role="alert">
                        {{ t('DIALOGS.PIN.PIN_CHANGE.ERROR.TOO_LONG') }}
                    </div>
                    <div v-else-if="(submitted || touchedNew) && newPin.length < 4" class="dashboard-field-error" role="alert">
                        {{ t('DIALOGS.PIN.PIN_CHANGE.ERROR.TOO_SHORT') }}
                    </div>
                </div>

                <div class="dashboard-field">
                    <label for="repeat-pin">{{ t('DIALOGS.PIN.PIN_CHANGE.INPUT_RENEW') }}</label>
                    <input
                        id="repeat-pin"
                        v-model="newPinAgain"
                        name="newPin2"
                        type="password"
                        autocomplete="off"
                        maxlength="16"
                        required
                        @blur="touchedAgain = true"
                    >
                    <div v-if="(submitted || touchedAgain) && newPinAgain === ''" class="dashboard-field-error" role="alert">
                        {{ t('DIALOGS.PIN.PIN_CHANGE.ERROR.REQUIRED') }}
                    </div>
                    <div v-else-if="(submitted || touchedAgain) && newPinAgain !== newPin" class="dashboard-field-error" role="alert">
                        {{ t('DIALOGS.PIN.PIN_CHANGE.ERROR.MISMATCH') }}
                    </div>
                </div>
            </div>
            <div class="dashboard-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancel">
                    {{ t('DIALOGS.PIN.BUTTON.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary" :disabled="busy">
                    {{ t('DIALOGS.PIN.BUTTON.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
