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
import { inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { controlbarContextKey } from '../context';
import type { PauseStatus } from '../types';
import ControlbarButton from './ControlbarButton.vue';

const ctx = inject(controlbarContextKey)!;
const t = ctx.i18n.t;

const pauseStatus = ref<PauseStatus | undefined>(undefined);
const isShowDialog = ref<boolean | undefined>(undefined);
const doNotShowAgain = ref<boolean | undefined>(undefined);
let closeTimer: ReturnType<typeof setTimeout> | undefined;

function showDialog(): boolean {
    const status = pauseStatus.value;
    const isObjectStatus = status !== null && typeof status === 'object';
    const pausingAllowed = !isObjectStatus ||
        (isObjectStatus && ((status as PauseStatus).pausing as number) <= 0);
    return isShowDialog.value !== undefined && Boolean(isShowDialog.value) && pausingAllowed;
}

async function updateShowPauseDialog(bool: boolean): Promise<void> {
    try {
        await ctx.device.updateShowPauseDialogFlag(bool);
        isShowDialog.value = bool;
    } catch (error) {
        // Error is logged by the service and shown as notification.
    }
}

async function updatePauseDialogDoNotShowAgainFlag(bool: boolean): Promise<void> {
    try {
        await ctx.device.updatePauseDialogDoNotShowAgainFlag(bool);
        doNotShowAgain.value = bool;
    } catch (error) {
        // Error is logged by the service and shown as notification.
    }
}

async function getPauseStatus(): Promise<void> {
    try {
        const response = await ctx.device.getPauseStatus();
        pauseStatus.value = response.data;
    } catch (error) {
        // Error is logged by the service.
    }
}

async function getShowPauseDialogFlag(): Promise<void> {
    try {
        const response = await ctx.device.getShowPauseDialogFlag();
        isShowDialog.value = Boolean(response.data);
    } catch (error) {
        // Error is logged by the service.
    }
}

async function getDoNotShowAgainFlag(): Promise<void> {
    try {
        const response = await ctx.device.getPauseDialogDoNotShowAgainFlag();
        doNotShowAgain.value = Boolean(response.data);
    } catch (error) {
        // Error is logged by the service.
    }
}

function handleClick(): void {
    if (showDialog()) {
        const promise = ctx.dialog.open<boolean>({
            kind: 'pause-confirmation',
            doNotShowAgain: Boolean(doNotShowAgain.value),
            dashboardPauseUrl: ctx.console.getDashboardPausedUrl(),
            preparePauseNavigation: () => ctx.console.preparePauseNavigation()
        });
        promise.then(
            (isNotShowAgain) => {
                const showPauseAgain = !isNotShowAgain;
                void updatePauseDialogDoNotShowAgainFlag(isNotShowAgain);
                void updateShowPauseDialog(showPauseAgain);
                closeTimer = setTimeout(() => {
                    ctx.controlbar.closeControlbar();
                }, 1000);
            },
            (isNotShowAgain: unknown) => {
                if (typeof isNotShowAgain === 'boolean') {
                    void updatePauseDialogDoNotShowAgainFlag(isNotShowAgain);
                }
            }
        );
    } else {
        ctx.console.goToPausedDashboard(false);
    }
}

onMounted(() => {
    void getPauseStatus();
    void getShowPauseDialogFlag();
    void getDoNotShowAgainFlag();
});

onBeforeUnmount(() => {
    if (closeTimer !== undefined) {
        clearTimeout(closeTimer);
        closeTimer = undefined;
    }
});

defineExpose({ showDialog, handleClick });
</script>

<template>
    <ControlbarButton
        :label="t('CONTROLBAR.MENU.PAUSE.LABEL')"
        image-url="/img/icons/ic_pause_circle_outline.svg"
        :tooltip="t('CONTROLBAR.MENU.PAUSE.TOOLTIP')"
        @click="handleClick"
    />
</template>
