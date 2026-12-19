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
import DialogFrame from './DialogFrame.vue';

const props = defineProps<{ customUserAgentSpec: string | undefined }>();

const ctx = inject(controlbarContextKey)!;
const t = ctx.i18n.t;

const value = ref(props.customUserAgentSpec !== undefined ? props.customUserAgentSpec : '');
const touched = ref(false);
const submitted = ref(false);
const invalid = computed(() => value.value === '');
const showRequired = computed(() => (submitted.value || touched.value) && invalid.value);

function cancel(): void {
    ctx.dialog.reject('cancel');
}

function ok(): void {
    submitted.value = true;
    if (invalid.value) {
        return;
    }
    ctx.dialog.resolve(value.value);
}

function onDismiss(): void {
    cancel();
}
</script>

<template>
    <DialogFrame
        :dialog-label="t('CONTROLBAR.DIALOGS.CLOAKING.CUSTOM.TITLE')"
        dialog-class="custom-user-agent-dialog"
        click-outside-to-close
        @dismiss="onDismiss"
    >
        <form class="custom-user-agent-form" novalidate @submit.prevent="ok">
            <div class="controlbar-dialog-content">
                <h2>{{ t('CONTROLBAR.DIALOGS.CLOAKING.CUSTOM.TITLE') }}</h2>
                <p class="dialog-paragraph-text">{{ t('CONTROLBAR.DIALOGS.CLOAKING.CUSTOM.BODY') }}</p>
                <div class="controlbar-input-container custom-user-agent-input">
                    <label for="custom-user-agent-input">{{ t('CONTROLBAR.DIALOGS.CLOAKING.CUSTOM.INPUT') }}</label>
                    <input
                        id="custom-user-agent-input"
                        v-model="value"
                        class="o-input"
                        name="userAgentString"
                        type="text"
                        required
                        @blur="touched = true"
                    >
                    <div v-if="showRequired" class="controlbar-input-error">
                        <span>{{ t('CONTROLBAR.DIALOGS.CLOAKING.CUSTOM.ERROR.REQUIRED') }}</span>
                    </div>
                </div>
            </div>

            <div class="controlbar-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancel">
                    {{ t('CONTROLBAR.DIALOGS.CLOAKING.CUSTOM.BUTTON.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary" :disabled="invalid">
                    {{ t('CONTROLBAR.DIALOGS.CLOAKING.CUSTOM.BUTTON.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
