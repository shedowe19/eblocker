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

const props = defineProps<{ module: ControlbarUser }>();

const ctx = inject(controlbarContextKey)!;
const t = ctx.i18n.t;

const oldPin = ref('');
const newPin = ref('');
const newPinAgain = ref('');
const submitted = ref(false);
const oldTouched = ref(false);
const newTouched = ref(false);
const newAgainTouched = ref(false);
const oldPinInvalid = ref(false);
const busy = ref(false);

const oldRequired = computed(() => (submitted.value || oldTouched.value) && oldPin.value === '');
const newRequired = computed(() => (submitted.value || newTouched.value) && newPin.value === '');
const newTooShort = computed(() => (submitted.value || newTouched.value) &&
    newPin.value.length > 0 && newPin.value.length < 4);
const newTooLong = computed(() => (submitted.value || newTouched.value) && newPin.value.length > 16);
const repeatRequired = computed(() => (submitted.value || newAgainTouched.value) && newPinAgain.value === '');
const repeatMismatch = computed(() => submitted.value &&
    newPinAgain.value !== '' && newPin.value !== newPinAgain.value);

function resetPin(): void {
    oldPin.value = '';
    newPin.value = '';
    newPinAgain.value = '';
    oldTouched.value = false;
    newTouched.value = false;
    newAgainTouched.value = false;
    submitted.value = false;
    oldPinInvalid.value = false;
}

function cancel(): void {
    resetPin();
    ctx.dialog.reject();
}

async function save(): Promise<void> {
    submitted.value = true;
    oldPinInvalid.value = false;
    const mismatch = newPin.value !== newPinAgain.value;
    const valid = oldPin.value !== '' &&
        newPin.value !== '' &&
        newPin.value.length >= 4 &&
        newPin.value.length <= 16 &&
        newPinAgain.value !== '' &&
        !mismatch;
    if (!valid) {
        return;
    }
    busy.value = true;
    try {
        const payload: ControlbarUser = {
            ...props.module,
            oldPin: oldPin.value,
            newPin: newPin.value,
            newPinAgain: newPinAgain.value
        };
        await ctx.user.savePin(payload);
        resetPin();
        props.module.containsPin = true;
        ctx.dialog.resolve(props.module);
    } catch (error) {
        oldPinInvalid.value = true;
    } finally {
        busy.value = false;
    }
}

function onDismiss(): void {
    cancel();
}
</script>

<template>
    <DialogFrame
        panel-id="change-pin-dialog"
        :dialog-label="t('CONTROLBAR.DIALOGS.PIN.PIN_CHANGE.HEADER')"
        @dismiss="onDismiss"
    >
        <form class="pin-form" novalidate @submit.prevent="save">
            <div class="controlbar-dialog-content">
                <h2>{{ t('CONTROLBAR.DIALOGS.PIN.PIN_CHANGE.HEADER') }}</h2>

                <div class="controlbar-input-container">
                    <label for="change-pin-old">{{ t('CONTROLBAR.DIALOGS.PIN.PIN_CHANGE.INPUT_CURRENT') }}</label>
                    <input
                        id="change-pin-old"
                        v-model="oldPin"
                        name="oldPin"
                        type="password"
                        autocomplete="off"
                        required
                        @blur="oldTouched = true"
                    >
                    <div v-if="oldPinInvalid || oldRequired" class="controlbar-input-error">
                        <span v-if="oldPinInvalid">{{ t('CONTROLBAR.DIALOGS.PIN.PIN_CHANGE.ERROR.INVALID') }}</span>
                        <span v-else>{{ t('CONTROLBAR.DIALOGS.PIN.PIN_CHANGE.ERROR.REQUIRED') }}</span>
                    </div>
                </div>

                <div class="controlbar-input-container">
                    <label for="change-pin-new">{{ t('CONTROLBAR.DIALOGS.PIN.PIN_CHANGE.INPUT_NEW') }}</label>
                    <input
                        id="change-pin-new"
                        v-model="newPin"
                        name="newPin1"
                        type="password"
                        autocomplete="off"
                        maxlength="16"
                        required
                        @blur="newTouched = true"
                    >
                    <div v-if="newRequired || newTooShort || newTooLong" class="controlbar-input-error">
                        <span v-if="newRequired">{{ t('CONTROLBAR.DIALOGS.PIN.PIN_CHANGE.ERROR.REQUIRED') }}</span>
                        <span v-else-if="newTooShort">{{ t('CONTROLBAR.DIALOGS.PIN.PIN_CHANGE.ERROR.TOO_SHORT') }}</span>
                        <span v-else>{{ t('CONTROLBAR.DIALOGS.PIN.PIN_CHANGE.ERROR.TOO_LONG') }}</span>
                    </div>
                </div>

                <div class="controlbar-input-container">
                    <label for="change-pin-repeat">{{ t('CONTROLBAR.DIALOGS.PIN.PIN_CHANGE.INPUT_RENEW') }}</label>
                    <input
                        id="change-pin-repeat"
                        v-model="newPinAgain"
                        name="newPin2"
                        type="password"
                        autocomplete="off"
                        maxlength="16"
                        required
                        @blur="newAgainTouched = true"
                    >
                    <div v-if="repeatRequired || repeatMismatch" class="controlbar-input-error">
                        <span v-if="repeatRequired">{{ t('CONTROLBAR.DIALOGS.PIN.PIN_CHANGE.ERROR.REQUIRED') }}</span>
                        <span v-else>{{ t('CONTROLBAR.DIALOGS.PIN.PIN_CHANGE.ERROR.MISMATCH') }}</span>
                    </div>
                </div>
            </div>

            <div class="controlbar-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancel">
                    {{ t('CONTROLBAR.DIALOGS.PIN.BUTTON.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary" :disabled="busy">
                    {{ t('CONTROLBAR.DIALOGS.PIN.BUTTON.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
