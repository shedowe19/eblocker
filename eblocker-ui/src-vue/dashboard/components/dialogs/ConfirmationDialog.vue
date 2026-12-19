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
import type { ConfirmationDialogRequest } from '../../dialog';
import DialogFrame from '../DialogFrame.vue';

const props = defineProps<{ request: ConfirmationDialogRequest }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;
const inProgress = ref(false);

function cancel(): void {
    props.request.cancelAction(props.request.subject);
    ctx.dialogController.reject(props.request.subject);
}

async function save(): Promise<void> {
    if (inProgress.value) {
        return;
    }
    inProgress.value = true;
    try {
        await props.request.okAction(props.request.subject);
        ctx.dialogController.resolve(props.request.subject);
    } catch (data) {
        ctx.logger.error('Error executing ok action for confirmation dialog ', data);
    } finally {
        inProgress.value = false;
    }
}

function onDismiss(): void {
    // clickOutsideToClose is false in the legacy dialog; Escape cancels.
    cancel();
}
</script>

<template>
    <DialogFrame :dialog-label="t(request.msgKeys.title)" @dismiss="onDismiss">
        <form class="dashboard-dialog-form" novalidate @submit.prevent="save">
            <div class="dashboard-dialog-content">
                <h2>{{ t(request.msgKeys.title) }}</h2>
                <p>{{ t(request.msgKeys.text) }}</p>
                <p v-if="request.msgKeys.undeletable !== undefined && (request.msgKeys.undeletableNum || 0) > 0">
                    {{ t(request.msgKeys.undeletable, { num: request.msgKeys.undeletableNum }) }}
                </p>
            </div>
            <div class="dashboard-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancel">
                    {{ t(request.msgKeys.cancelButton) }}
                </button>
                <button type="submit" class="eb-button eb-button-primary" :disabled="inProgress">
                    {{ t(request.msgKeys.okButton) }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
