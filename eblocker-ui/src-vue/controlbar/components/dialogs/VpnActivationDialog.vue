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
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { controlbarContextKey } from '../../context';
import type { VpnProfile, VpnStatus } from '../../types';
import DialogFrame from './DialogFrame.vue';

const props = defineProps<{ profile: VpnProfile }>();

const ctx = inject(controlbarContextKey)!;
const t = ctx.i18n.t;

const status = ref<VpnStatus | null>(null);
const pollerActive = ref(false);
const elapsed = ref(0);
const timeout = 60000;
const intervalMs = 2000;
let poller: ReturnType<typeof setInterval> | undefined;

const isTimeout = computed(() => elapsed.value >= timeout);
const title = computed(() => t('CONTROLBAR.DIALOGS.VPN.ACTIVATION.TITLE', { ...props.profile }));

function cancelPoller(): void {
    if (poller !== undefined) {
        // Legacy logs "canceling poller " with the interval promise; logger.info is quiet.
        ctx.logger.info('canceling poller ', String(poller));
        clearInterval(poller);
        poller = undefined;
    }
    pollerActive.value = false;
}

function pollStatus(): void {
    elapsed.value += intervalMs;
    if (elapsed.value >= timeout) {
        cancelPoller();
        void ctx.vpn.setVpnDeviceStatus(props.profile.id, 'me', false).catch(() => undefined);
        return;
    }
    ctx.vpn.getVpnStatus(props.profile.id).then((response) => {
        const vpnStatus = response.data;
        status.value = vpnStatus;
        if (vpnStatus && vpnStatus.up) {
            cancelPoller();
        } else if (vpnStatus && typeof vpnStatus.exitStatus === 'object' && vpnStatus.exitStatus !== null) {
            cancelPoller();
        }
    }, (error) => {
        ctx.logger.error('Unable to get VPN status ', error);
    });
}

function connectionDialogClose(): void {
    cancelPoller();
    ctx.dialog.resolve();
}

function connectionDialogCancel(): void {
    void ctx.vpn.setVpnDeviceStatus(props.profile.id, 'me', false).catch(() => undefined);
    connectionDialogClose();
}

function connectionDialogContinue(): void {
    connectionDialogClose();
}

function connectionDialogBlankPage(): void {
    window.top!.location.href = 'about:blank';
}

function onDismiss(): void {
    cancelPoller();
    ctx.dialog.reject('dismiss');
}

onMounted(() => {
    ctx.vpn.setVpnDeviceStatus(props.profile.id, 'me', true).then(() => {
        pollerActive.value = true;
        poller = setInterval(pollStatus, intervalMs);
    }, () => undefined);
});

onBeforeUnmount(() => {
    cancelPoller();
});
</script>

<template>
    <DialogFrame
        :dialog-label="title"
        dialog-class="vpn-activation-dialog"
        click-outside-to-close
        @dismiss="onDismiss"
    >
        <div class="controlbar-dialog-content">
            <div class="vpn-dialog-center">
                <h4>{{ title }}</h4>

                <div v-if="pollerActive" class="vpn-spinner">
                    <span class="eb-spinner vpn-dialog-spinner" aria-hidden="true"></span>
                </div>

                <h4 v-if="status && status.up">
                    {{ t('CONTROLBAR.DIALOGS.VPN.ACTIVATION.SUCCESS') }}
                </h4>
                <h4 v-if="status && status.exitStatus">
                    {{ t('CONTROLBAR.DIALOGS.VPN.ACTIVATION.ERROR.CONNECTION_FAILURE') }}
                </h4>
                <h4 v-if="isTimeout">
                    {{ t('CONTROLBAR.DIALOGS.VPN.ACTIVATION.ERROR.CONNECTION_TIMEOUT') }}
                </h4>

                <div v-if="status && status.exitStatus && status.errors !== null">
                    <p>{{ t('CONTROLBAR.DIALOGS.VPN.ACTIVATION.ERROR.LIST_ERRORS') }}</p>
                    <pre class="vpn-connection-log"><span
                        v-for="(error, index) in (status.errors || [])"
                        :key="index"
                    >{{ error }}<br></span></pre>
                </div>

                <div v-if="status && status.up">
                    {{ t('CONTROLBAR.DIALOGS.VPN.ACTIVATION.SUCCESS_TEXT') }}
                </div>
            </div>
        </div>

        <div class="controlbar-dialog-actions vpn-dialog-actions">
            <button type="button" class="eb-button eb-button-secondary" @click="connectionDialogCancel">
                {{ t('CONTROLBAR.DIALOGS.VPN.ACTIVATION.BUTTON.CANCEL') }}
            </button>
            <button
                type="button"
                class="eb-button eb-button-secondary"
                :disabled="!(status && status.up)"
                @click="connectionDialogContinue"
            >
                {{ t('CONTROLBAR.DIALOGS.VPN.ACTIVATION.BUTTON.CONTINUE') }}
            </button>
            <button
                type="button"
                class="eb-button eb-button-primary"
                :disabled="!(status && status.up)"
                @click="connectionDialogBlankPage"
            >
                {{ t('CONTROLBAR.DIALOGS.VPN.ACTIVATION.BUTTON.BLANK_PAGE') }}
            </button>
        </div>
    </DialogFrame>
</template>
