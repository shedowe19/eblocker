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
import { controlbarContextKey } from '../../context';
import DialogFrame from './DialogFrame.vue';

const props = defineProps<{
    doNotShowAgain: boolean;
    dashboardPauseUrl: string;
    preparePauseNavigation: () => string;
}>();

const ctx = inject(controlbarContextKey)!;
const t = ctx.i18n.t;

const checked = ref(Boolean(props.doNotShowAgain));

function cancel(): void {
    ctx.dialog.reject(checked.value);
}

function ok(event?: MouseEvent): void {
    if (typeof props.preparePauseNavigation === 'function') {
        props.preparePauseNavigation();
    }
    // Open the popup explicitly so its WindowProxy is known and the pause
    // token can be handed over via postMessage even when the Controlbar runs
    // as a cross-site iframe with partitioned localStorage. Modified clicks
    // keep the browser's default anchor behaviour.
    const plainLeftClick = !event ||
        (event.button === 0 && !event.ctrlKey && !event.metaKey && !event.shiftKey && !event.altKey);
    if (plainLeftClick) {
        const popup = ctx.console.openPausePopup('eblocker.dashboard', props.dashboardPauseUrl);
        if (popup && event) {
            event.preventDefault();
        }
    }
    ctx.dialog.resolve(checked.value);
}

function onDismiss(): void {
    cancel();
}
</script>

<template>
    <DialogFrame
        :dialog-label="t('CONTROLBAR.DIALOGS.PAUSE.CONFIRMATION.TITLE')"
        dialog-class="pause-confirmation-dialog"
        @dismiss="onDismiss"
    >
        <div class="controlbar-dialog-content">
            <h2>{{ t('CONTROLBAR.DIALOGS.PAUSE.CONFIRMATION.TITLE') }}</h2>
            <p>{{ t('CONTROLBAR.DIALOGS.PAUSE.CONFIRMATION.BODY_PART_1') }}</p>
            <p>{{ t('CONTROLBAR.DIALOGS.PAUSE.CONFIRMATION.BODY_PART_2') }}</p>
            <div class="pause-confirmation-checkbox">
                <label class="controlbar-checkbox-label">
                    <input v-model="checked" type="checkbox">
                    <span>{{ t('CONTROLBAR.DIALOGS.PAUSE.CONFIRMATION.DO_NOT_SHOW_AGAIN') }}</span>
                </label>
            </div>
        </div>

        <div class="controlbar-dialog-actions">
            <button type="button" class="eb-button eb-button-secondary" @click="cancel">
                {{ t('CONTROLBAR.DIALOGS.PAUSE.CONFIRMATION.BUTTON.CANCEL') }}
            </button>
            <a
                class="eb-button eb-button-primary controlbar-link"
                :href="dashboardPauseUrl"
                target="eblocker.dashboard"
                @click="ok"
            >{{ t('CONTROLBAR.DIALOGS.PAUSE.CONFIRMATION.BUTTON.OK') }}</a>
        </div>
    </DialogFrame>
</template>
