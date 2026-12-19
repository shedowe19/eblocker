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
import type { InformationDialogRequest } from '../../dialog';
import DialogFrame from '../DialogFrame.vue';

const props = defineProps<{ request: InformationDialogRequest }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;
const inProgress = ref(false);
const checkboxValue = ref<boolean | undefined>(props.request.checkbox);

async function ok(): Promise<void> {
    if (inProgress.value) {
        return;
    }
    inProgress.value = true;
    try {
        if (props.request.okAction) {
            await props.request.okAction(props.request.subject, checkboxValue.value === true);
        }
        ctx.dialogController.resolve(props.request.subject);
    } catch (data) {
        ctx.logger.error('Error executing action ', data);
    } finally {
        inProgress.value = false;
    }
}

function onDismiss(): void {
    ctx.dialogController.reject();
}
</script>

<template>
    <DialogFrame :dialog-label="request.msgKeys.title ? t(request.msgKeys.title) : t(request.msgKeys.okButton)" @dismiss="onDismiss">
        <form class="dashboard-dialog-form" novalidate @submit.prevent="ok">
            <div class="dashboard-dialog-content">
                <h2 v-if="request.msgKeys.title !== undefined">{{ t(request.msgKeys.title) }}</h2>
                <p v-if="request.msgKeys.text !== undefined">{{ t(request.msgKeys.text) }}</p>
                <p v-if="request.msgKeys.additionalText !== undefined">{{ t(request.msgKeys.additionalText) }}</p>
                <p v-if="request.msgKeys.moreAdditionalText !== undefined">{{ t(request.msgKeys.moreAdditionalText) }}</p>
                <label v-if="checkboxValue !== undefined" class="dashboard-checkbox-label">
                    <input v-model="checkboxValue" type="checkbox">
                    <span>{{ t(request.msgKeys.checkbox || '') }}</span>
                </label>
            </div>
            <div class="dashboard-dialog-actions">
                <button type="submit" class="eb-button eb-button-primary" :disabled="inProgress">
                    {{ t(request.msgKeys.okButton) }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
