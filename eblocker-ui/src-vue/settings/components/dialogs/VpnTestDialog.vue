<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue';
import type { DialogEntry } from '../../dialog';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { ctx, i18n, resolve, cancel } = useDialog();
const profile = props.entry.props.profile as Record<string, any>;
const elapsed = ref(0);
const status = ref<'running' | 'success' | 'failed' | 'timeout' | 'auth_failed'>('running');
const errors = ref('');
const vpnStatus = ref<Record<string, any> | undefined>(undefined);
let poller: ReturnType<typeof setInterval> | undefined;
const TIMEOUT = 60000;
const INTERVAL = 2000;

function cancelPoller(): void {
    if (poller !== undefined) {
        clearInterval(poller);
        poller = undefined;
    }
}

function close(): void {
    cancelPoller();
    resolve(props.entry, undefined);
}

onMounted(() => {
    ctx.vpn.setVpnStatus(profile as any, { active: true }).then(() => {
        poller = setInterval(() => {
            elapsed.value += INTERVAL;
            if (elapsed.value >= TIMEOUT) {
                cancelPoller();
                status.value = 'timeout';
                ctx.vpn.setVpnStatus(profile as any, { active: false }).catch(() => undefined);
                return;
            }
            ctx.vpn.getVpnStatus(profile as any).then((response) => {
                const vpnStatusData = response.data || {};
                vpnStatus.value = vpnStatusData;
                errors.value = Array.isArray(vpnStatusData.errors) ? (vpnStatusData.errors as string[]).join('\n') : '';
                if (vpnStatusData.up) {
                    cancelPoller();
                    status.value = 'success';
                    ctx.vpn.setVpnStatus(profile as any, { active: false }).catch(() => undefined);
                } else if (vpnStatusData.exitStatus != null) {
                    cancelPoller();
                    status.value = 'failed';
                } else if (errors.value.indexOf('AUTH_FAILED') > -1) {
                    cancelPoller();
                    status.value = 'auth_failed';
                }
            }).catch(() => {
                cancelPoller();
                status.value = 'failed';
            });
        }, INTERVAL);
    }).catch(() => {
        status.value = 'failed';
    });
});

onBeforeUnmount(cancelPoller);
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.VPN_CONNECT_TEST.TITLE')" @dismiss="close">
        <div class="settings-dialog-form">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.DIALOG.VPN_CONNECT_TEST.TITLE') }}</h2>
            <div class="settings-dialog-content">
                <template v-if="status === 'running'">
                    <p class="settings-info-text">
                        <span class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                        {{ i18n.t('ADMINCONSOLE.DIALOG.VPN_CONNECT_TEST.PENDING') }}
                    </p>
                </template>
                <p v-else-if="status === 'success'" class="settings-success-text">{{ i18n.t('ADMINCONSOLE.DIALOG.VPN_CONNECT_TEST.TEST_SUCCESS') }}</p>
                <template v-else-if="status === 'timeout'">
                    <p class="settings-field-error">{{ i18n.t('ADMINCONSOLE.DIALOG.VPN_CONNECT_TEST.TEST_TIMEOUT') }}</p>
                    <p>{{ i18n.t('ADMINCONSOLE.DIALOG.VPN_CONNECT_TEST.TEST_NO_ERRORS.TEXT_TIMEOUT') }}</p>
                </template>
                <template v-else-if="status === 'auth_failed'">
                    <p class="settings-field-error">{{ i18n.t('ADMINCONSOLE.DIALOG.VPN_CONNECT_TEST.TEST_AUTH_FAILURE') }}</p>
                    <pre v-if="errors" class="settings-code-block">{{ errors }}</pre>
                </template>
                <template v-else>
                    <p class="settings-field-error">{{ i18n.t('ADMINCONSOLE.DIALOG.VPN_CONNECT_TEST.TEST_FAILURE') }}</p>
                    <pre v-if="errors" class="settings-code-block">{{ errors }}</pre>
                </template>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-primary" @click="close">
                    {{ i18n.t('ADMINCONSOLE.DIALOG.VPN_CONNECT_TEST.ACTION.CLOSE') }}
                </button>
            </div>
        </div>
    </DialogFrame>
</template>
