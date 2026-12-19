<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, reactive, ref } from 'vue';
import type { DialogEntry } from '../../dialog';
import { isIpv4Address } from '../../services/utils';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { ctx, i18n, resolve, cancel } = useDialog();

const configuration = reactive<Record<string, any>>(JSON.parse(JSON.stringify(props.entry.props.configuration || {})));
const currentStep = ref(0);
const errors = reactive<Record<string, string>>({});
const submitting = ref(false);
const fieldError = ref('');
const dhcpLeaseTimes = ctx.network.getDhcpLeaseTimes();
const individual = computed(() => !configuration.automatic && !configuration.expertMode);
const expert = computed(() => configuration.expertMode === true);
const formatKey = (key: string, fallbackKey?: string): string => {
    if (fallbackKey && i18n.has(fallbackKey)) {
        return fallbackKey;
    }
    return key;
};

function clearErrors(): void {
    Object.keys(errors).forEach((key) => delete errors[key]);
    fieldError.value = '';
}

function validate(): boolean {
    fieldError.value = '';
    if (!configuration.ipAddress || !isIpv4Address(String(configuration.ipAddress))) {
        fieldError.value = i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.ERROR.IP_ADDRESS_INVALID');
        return false;
    }
    if (!configuration.gateway || !isIpv4Address(String(configuration.gateway))) {
        fieldError.value = i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.ERROR.IP_ADDRESS_INVALID');
        return false;
    }
    if (expert.value) {
        if (!configuration.networkMask || !isIpv4Address(String(configuration.networkMask))) {
            fieldError.value = i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.ERROR.IP_ADDRESS_INVALID');
            return false;
        }
        if (configuration.dhcp) {
            if (!configuration.dhcpRangeFirst || !isIpv4Address(String(configuration.dhcpRangeFirst)) ||
                !configuration.dhcpRangeLast || !isIpv4Address(String(configuration.dhcpRangeLast))) {
                fieldError.value = i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.ERROR.IP_ADDRESS_INVALID');
                return false;
            }
        }
    }
    return true;
}

async function save(): Promise<void> {
    clearErrors();
    if (!validate() || submitting.value) {
        return;
    }
    submitting.value = true;
    try {
        const response = await ctx.network.setNetworkConfig(configuration);
        Object.assign(configuration, response.data || {});
        if (configuration.rebootNecessary) {
            currentStep.value = 1;
        } else {
            resolve(props.entry, { ...configuration });
        }
    } catch (error: any) {
        const data = error && error.data !== undefined ? error.data : '';
        const backendErrors = ctx.network.processBackendErrors(typeof data === 'string' ? data.split(', ') : data);
        Object.assign(errors, backendErrors);
        fieldError.value = Object.keys(backendErrors).length > 0
            ? Object.values(backendErrors).map((key) => i18n.t(key)).join(' ')
            : i18n.t('ADMINCONSOLE.SERVICE.NETWORK.NOTIFICATION.ERROR.UPLOAD_CONFIG');
        currentStep.value = 0;
        ctx.notifications.error('ADMINCONSOLE.SERVICE.NETWORK.NOTIFICATION.ERROR.UPLOAD_CONFIG', error);
    } finally {
        submitting.value = false;
    }
}

async function rebootAndClose(): Promise<void> {
    try {
        await ctx.system.reboot();
        ctx.router.setWorkflowState('network');
        ctx.router.goToState('standby');
        resolve(props.entry, { ...configuration });
    } catch (error) {
        ctx.notifications.error('ADMINCONSOLE.SERVICE.SYSTEM.NOTIFICATION.ERROR_REBOOT', error);
    }
}
</script>

<template>
    <DialogFrame :dialog-label="i18n.t('ADMINCONSOLE.DIALOG.EDIT_NETWORK_CONTENT.TITLE')" dialog-class="settings-network-content-dialog" @dismiss="cancel(entry)">
        <form class="settings-dialog-form" @submit.prevent="save">
            <h2 class="settings-dialog-title">
                {{ i18n.t(currentStep === 0
                    ? 'ADMINCONSOLE.DIALOG.EDIT_NETWORK_CONTENT.TAB.EDIT.TITLE'
                    : 'ADMINCONSOLE.DIALOG.EDIT_NETWORK_CONTENT.TAB.REBOOT.TITLE') }}
            </h2>
            <div class="settings-dialog-content">
                <template v-if="currentStep === 0">
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.LABEL_IP') }}</span>
                        <input v-model="configuration.ipAddress" class="settings-input" type="text" :disabled="submitting">
                        <span v-if="errors.ipAddress" class="settings-field-error">{{ i18n.t(errors.ipAddress) }}</span>
                    </label>
                    <label v-if="expert" class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.LABEL_NETMASK') }}</span>
                        <input v-model="configuration.networkMask" class="settings-input" type="text" :disabled="submitting">
                        <span v-if="errors.networkMask" class="settings-field-error">{{ i18n.t(errors.networkMask) }}</span>
                    </label>
                    <label class="settings-field">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.LABEL_GATEWAY') }}</span>
                        <input v-model="configuration.gateway" class="settings-input" type="text" :disabled="submitting">
                        <span v-if="errors.gateway" class="settings-field-error">{{ i18n.t(errors.gateway) }}</span>
                    </label>
                    <template v-if="expert">
                        <label class="settings-field">
                            <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.LABEL_DHCP') }}</span>
                            <select v-model="configuration.dhcp" class="settings-select" :disabled="submitting">
                                <option :value="true">{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.DHCP.EBLOCKER') }}</option>
                                <option :value="false">{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.DHCP.EXTERNAL') }}</option>
                            </select>
                        </label>
                        <template v-if="configuration.dhcp">
                            <label class="settings-field">
                                <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.LABEL_DHCP_LEASE_TIME') }}</span>
                                <select v-model.number="configuration.dhcpLeaseTime" class="settings-select" :disabled="submitting">
                                    <option v-for="(label, duration) in dhcpLeaseTimes" :key="duration" :value="Number(duration)">{{ label }}</option>
                                </select>
                            </label>
                            <div class="settings-inline-fields">
                                <label class="settings-field">
                                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.LABEL_FIRST_IP') }}</span>
                                    <input v-model="configuration.dhcpRangeFirst" class="settings-input" type="text" :disabled="submitting">
                                    <span v-if="errors.firstDHCP" class="settings-field-error">{{ i18n.t(errors.firstDHCP) }}</span>
                                </label>
                                <label class="settings-field">
                                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.LABEL_LAST_IP') }}</span>
                                    <input v-model="configuration.dhcpRangeLast" class="settings-input" type="text" :disabled="submitting">
                                    <span v-if="errors.lastDHCP" class="settings-field-error">{{ i18n.t(errors.lastDHCP) }}</span>
                                </label>
                            </div>
                            <label class="settings-checkbox">
                                <input v-model="configuration.ipFixedByDefault" type="checkbox" :disabled="submitting">
                                <span>{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.LABEL_FIXED_IP') }}</span>
                            </label>
                        </template>
                        <div v-else class="settings-info-text">
                            <p>{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.LABEL_EXTERNAL_DHCP') }}</p>
                            <p>{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.LABEL_EXTERNAL_DHCP_GATEWAY') }}: {{ configuration.gateway }}</p>
                            <p>{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.LABEL_EXTERNAL_DHCP_DNS') }}: {{ props.entry.props.dnsEnabled ? configuration.ipAddress : configuration.advisedNameServer }}</p>
                        </div>
                    </template>
                    <p v-if="fieldError" class="settings-field-error" role="alert">{{ fieldError }}</p>
                </template>
                <template v-else>
                    <p>{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_NETWORK_CONTENT.TAB.REBOOT.TEXT') }}</p>
                    <p v-if="configuration.dhcp">{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_NETWORK_CONTENT.TAB.REBOOT.WARN_DHCP_DISABLE') }}</p>
                    <p v-if="configuration.dhcp">{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_NETWORK_CONTENT.TAB.REBOOT.WARN_RESTART') }}</p>
                    <p v-else>{{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_NETWORK_CONTENT.TAB.REBOOT.WARN_RESTART_EXTERN') }}</p>
                </template>
            </div>
            <div class="settings-dialog-actions">
                <template v-if="currentStep === 0">
                    <button type="button" class="eb-button eb-button-secondary" :disabled="submitting" @click="cancel(entry)">
                        {{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_NETWORK_CONTENT.ACTION.CANCEL') }}
                    </button>
                    <button type="submit" class="eb-button eb-button-primary" :disabled="submitting">
                        {{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_NETWORK_CONTENT.ACTION.APPLY') }}
                    </button>
                </template>
                <template v-else>
                    <button type="button" class="eb-button eb-button-primary" :disabled="!configuration.rebootNecessary" @click="rebootAndClose">
                        {{ i18n.t('ADMINCONSOLE.DIALOG.EDIT_NETWORK_CONTENT.ACTION.REBOOT') }}
                    </button>
                </template>
            </div>
        </form>
    </DialogFrame>
</template>
