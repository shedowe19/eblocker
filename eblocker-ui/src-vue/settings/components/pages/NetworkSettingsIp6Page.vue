<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, reactive, ref } from 'vue';
import { settingsContextKey } from '../../context';
import SafeRichText from '../SafeRichText.vue';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const configuration = reactive<Record<string, any>>({ localAddresses: [], globalAddresses: [] });
const isUpdating = ref(false);
const developer = ref(typeof window !== 'undefined' && window.location.search === '?developer');

const localAddresses = computed(() => (configuration.localAddresses || []).join('\n'));
const globalAddresses = computed(() => (configuration.globalAddresses || []).join('\n'));
const showWarningGlobalAddressMissing = computed(() => configuration.routerAdvertisementsEnabled === true &&
    (!configuration.globalAddresses || configuration.globalAddresses.length === 0));
const showWarningIp6Leak = computed(() => configuration.routerAdvertisementsEnabled !== true &&
    Array.isArray(configuration.globalAddresses) && configuration.globalAddresses.length > 0);

function applyConfig(data: Record<string, any>): void {
    Object.keys(configuration).forEach((key) => delete configuration[key]);
    Object.assign(configuration, data || {});
    configuration.localAddresses = Array.isArray(configuration.localAddresses) ? configuration.localAddresses : [];
    configuration.globalAddresses = Array.isArray(configuration.globalAddresses) ? configuration.globalAddresses : [];
}

function updateIp6Config(): void {
    if (isUpdating.value) {
        return;
    }
    isUpdating.value = true;
    ctx.network.setNetworkIp6Config(configuration).then((response) => {
        applyConfig(response.data || configuration);
    }).catch(() => undefined).finally(() => {
        isUpdating.value = false;
    });
}

onMounted(() => {
    ctx.network.getNetworkIp6Config().then((response) => {
        applyConfig(response.data || {});
    }).catch(() => applyConfig({}));
});
</script>

<template>
    <div class="settings-child-view settings-network-ip6">
        <div class="settings-config-header">
            <h3 id="network-ip6-title">{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS_IP6.LABEL') }}</h3>
            <HelpIcon template="app/components/network/settingsIp6/help-network-ipv6.template.html" />
        </div>
        <div class="config-frame">
            <label class="settings-switch-row">
                <input v-model="configuration.routerAdvertisementsEnabled" type="checkbox" :disabled="isUpdating" @change="updateIp6Config">
                <span>{{ i18n.t(configuration.routerAdvertisementsEnabled
                    ? 'ADMINCONSOLE.NETWORK_SETTINGS_IP6.ROUTER_ADVERTISEMENTS.ENABLED'
                    : 'ADMINCONSOLE.NETWORK_SETTINGS_IP6.ROUTER_ADVERTISEMENTS.DISABLED') }}</span>
            </label>
            <label v-if="developer" class="settings-switch-row">
                <input v-model="configuration.privacyExtensionsEnabled" type="checkbox" :disabled="isUpdating" @change="updateIp6Config">
                <span>{{ i18n.t(configuration.privacyExtensionsEnabled
                    ? 'ADMINCONSOLE.NETWORK_SETTINGS_IP6.PRIVACY_EXTENSIONS.ENABLED'
                    : 'ADMINCONSOLE.NETWORK_SETTINGS_IP6.PRIVACY_EXTENSIONS.DISABLED') }}</span>
            </label>
        </div>
        <div v-if="showWarningGlobalAddressMissing" class="config-frame settings-warning-banner">
            <SafeRichText tag="div" :text="i18n.t('ADMINCONSOLE.NETWORK_SETTINGS_IP6.WARNING_NO_GLOBAL_ADDRESS')" />
        </div>
        <div v-if="showWarningIp6Leak" class="config-frame settings-warning-banner">
            <SafeRichText tag="div" :text="i18n.t('ADMINCONSOLE.NETWORK_SETTINGS_IP6.WARNING_IP6_LEAK')" />
        </div>
        <div class="config-frame">
            <h4>{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS_IP6.LABEL_ADDRESSES') }}</h4>
            <div class="settings-definition-grid">
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS_IP6.LABEL_LINK_LOCAL') }}</span>
                    <span class="settings-value settings-pre-line">{{ localAddresses || '-' }}</span>
                </div>
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS_IP6.LABEL_GLOBAL') }}</span>
                    <span class="settings-value settings-pre-line">{{ globalAddresses || '-' }}</span>
                </div>
            </div>
        </div>
    </div>
</template>
