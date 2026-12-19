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
import type { TorActivationDialogRequest } from '../../dialog';
import DialogFrame from '../DialogFrame.vue';

const props = defineProps<{ request: TorActivationDialogRequest }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;
const hideWarnings = ref(!props.request.showWarnings);

function cancelTOR(): void {
    ctx.dialogController.reject(!hideWarnings.value);
}

function activateTOR(): void {
    ctx.dialogController.resolve(!hideWarnings.value);
}
</script>

<template>
    <DialogFrame
        :dialog-label="t('SHARED.DIALOG.TOR.ACTIVATION.TITLE')"
        dialog-class="tor-activation-dialog"
        @dismiss="cancelTOR"
    >
        <form class="dashboard-dialog-form" novalidate @submit.prevent="activateTOR">
            <div class="dashboard-dialog-content">
                <h2>{{ t('SHARED.DIALOG.TOR.ACTIVATION.TITLE') }}</h2>
                <p>{{ t('SHARED.DIALOG.TOR.ACTIVATION.BODY_TEXT1') }}</p>
                <p>{{ t('SHARED.DIALOG.TOR.ACTIVATION.BODY_TEXT2') }}</p>
                <div class="dialog-link-row">
                    <a
                        class="dashboard-text-button"
                        :href="t('SHARED.DIALOG.TOR.ACTIVATION.MORE_INFO_URL')"
                        target="_blank"
                        rel="noopener noreferrer"
                    >{{ t('SHARED.DIALOG.TOR.ACTIVATION.MORE_INFO_URL_TEXT') }}</a>
                </div>
                <label class="dashboard-checkbox-label">
                    <input v-model="hideWarnings" type="checkbox">
                    <span>{{ t('SHARED.DIALOG.TOR.ACTIVATION.SHOW_WARNINGS_CAPTION') }}</span>
                </label>
            </div>
            <div class="dashboard-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="cancelTOR">
                    {{ t('SHARED.DIALOG.TOR.ACTIVATION.BUTTON.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary">
                    {{ t('SHARED.DIALOG.TOR.ACTIVATION.BUTTON.OK') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
