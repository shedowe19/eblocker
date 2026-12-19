<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { inject, onMounted, reactive, ref } from 'vue';
import { settingsContextKey } from '../../context';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const dnsSwitch = ref(false);
const configuration = reactive<Record<string, any>>({ dnsModeListStrategy: 'default' });
const networkConfig = reactive<Record<string, any>>({});
const isAutoMode = ref(false);
const gatewayIp = ref<string | undefined>(undefined);
const loading = ref(true);
const flushingCache = ref(false);
const hasBeenFlushed = ref(false);
const defaultMore = ref(false);
const torMore = ref(false);

function setGatewayIp(config: Record<string, any>): void {
    if (config.selectedDnsMode === 'dhcp' && Array.isArray(config.nameServers) && config.nameServers.length === 1) {
        gatewayIp.value = config.nameServers[0];
    } else {
        gatewayIp.value = undefined;
    }
}

function updateFlags(): void {
    ctx.router.setDynamicFlags({
        dnsEnabled: dnsSwitch.value,
        dnsCustom: configuration.selectedDnsMode === 'custom'
    });
}

function loadStatus(reload: boolean = false): Promise<void> {
    return ctx.dns.loadDnsStatus(reload).then((response) => {
        dnsSwitch.value = response.data === true;
        updateFlags();
    }).catch(() => undefined);
}

function loadConfiguration(): Promise<void> {
    return ctx.dns.loadDnsConfiguration().then((config) => {
        Object.keys(configuration).forEach((key) => delete configuration[key]);
        Object.assign(configuration, config);
        setGatewayIp(configuration);
        updateFlags();
    }).catch(() => undefined);
}

function loadNetworkConfiguration(): Promise<void> {
    return ctx.network.getNetworkConfig().then((response) => {
        Object.assign(networkConfig, response.data || {});
        isAutoMode.value = networkConfig.automatic === true;
    }).catch(() => undefined);
}

function dnsStatusFlagChanged(): void {
    if (!dnsSwitch.value) {
        ctx.dns.setDnsStatusLocally(false);
        updateFlags();
    }
    ctx.dns.saveDnsStatus(dnsSwitch.value).then((status) => {
        dnsSwitch.value = status;
        return loadStatus(true).then(() => {
            if (configuration.selectedDnsMode === undefined) {
                loadConfiguration();
            }
        });
    }).catch((error) => {
        ctx.notifications.error('ADMINCONSOLE.SERVICE.NETWORK.NOTIFICATION.ERROR.UPLOAD_CONFIG', error);
        loadStatus(true);
    });
}

function saveDnsConfiguration(): void {
    ctx.dns.saveDnsConfiguration(configuration).then((config) => {
        Object.keys(configuration).forEach((key) => delete configuration[key]);
        Object.assign(configuration, config);
        setGatewayIp(configuration);
        updateFlags();
        ctx.notifications.info('ADMINCONSOLE.DNS_STATUS.NOTIFICATION.INFO_SAVED_DNS_CONFIGURATION');
    }).catch(() => undefined);
}

function isDefaultGatewayDefined(): boolean {
    return typeof gatewayIp.value === 'string';
}

function goToCustomList(): void {
    ctx.router.goToState('dnsserver');
}

function flushCache(): void {
    flushingCache.value = true;
    ctx.dns.flushDnsCache().then(() => {
        ctx.notifications.info('ADMINCONSOLE.DNS_STATUS.NOTIFICATION.INFO_CACHE_FLUSHED');
    }).catch((response) => {
        ctx.logger.error('error flushing DNS cache ', response);
        ctx.notifications.info('ADMINCONSOLE.DNS_STATUS.NOTIFICATION.ERROR_CACHE_FLUSHED');
    }).finally(() => {
        flushingCache.value = false;
        hasBeenFlushed.value = true;
    });
}

onMounted(() => {
    loading.value = true;
    Promise.all([
        loadStatus(true),
        loadConfiguration(),
        loadNetworkConfiguration()
    ]).finally(() => {
        loading.value = false;
    });
});
</script>

<template>
    <div class="settings-child-view settings-dns-status">
        <HelpIcon template="app/components/dns/status/help-dns-status.template.html" />
        <div class="config-frame">
            <label class="settings-switch-row">
                <input v-model="dnsSwitch" type="checkbox" :disabled="loading" @change="dnsStatusFlagChanged">
                <span>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.SWITCH_LABEL') }}</span>
            </label>
        </div>
        <template v-if="dnsSwitch">
            <div class="config-frame">
                <h4>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.TITLE') }}</h4>
                <div class="settings-field">
                    <label class="settings-radio-single">
                        <input v-model="configuration.selectedDnsMode" type="radio" value="dhcp" :disabled="!isAutoMode"
                               @change="saveDnsConfiguration">
                        <span>
                            <span>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_STANDARD') }}</span>
                            <button v-if="!isAutoMode" type="button" class="settings-link-button" @click="defaultMore = !defaultMore">
                                {{ i18n.t(defaultMore ? 'ADMINCONSOLE.DNS_STATUS.ACTION.LESS' : 'ADMINCONSOLE.DNS_STATUS.ACTION.MORE') }}
                            </button>
                            <span v-if="defaultMore && !isAutoMode" class="settings-radio-text">
                                {{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_STANDARD_NOT_AVAILABLE') }}
                            </span>
                            <span v-if="defaultMore && isAutoMode && isDefaultGatewayDefined()" class="settings-radio-text">
                                {{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_STANDARD_FORWARD', { name: gatewayIp }) }}
                                {{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_STANDARD_DISCLAIMER') }}
                            </span>
                            <span v-if="defaultMore && isAutoMode && !isDefaultGatewayDefined()" class="settings-radio-text">
                                {{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_STANDARD_NO_GATEWAY') }}
                            </span>
                        </span>
                    </label>
                    <label class="settings-radio-single">
                        <input v-model="configuration.selectedDnsMode" type="radio" value="tor" @change="saveDnsConfiguration">
                        <span>
                            <span>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_TOR') }}</span>
                            <button type="button" class="settings-link-button" @click="torMore = !torMore">
                                {{ i18n.t(torMore ? 'ADMINCONSOLE.DNS_STATUS.ACTION.LESS' : 'ADMINCONSOLE.DNS_STATUS.ACTION.MORE') }}
                            </button>
                            <span v-if="torMore" class="settings-radio-text">
                                {{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_TOR_FORWARD') }}
                                {{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_TOR_DISCLAIMER') }}
                            </span>
                        </span>
                    </label>
                    <label class="settings-radio-single">
                        <input v-model="configuration.selectedDnsMode" type="radio" value="custom" @change="saveDnsConfiguration">
                        <span>
                            <span>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_CUSTOM_LIST') }}</span>
                            <button type="button" class="settings-link-button" :disabled="configuration.selectedDnsMode !== 'custom'" @click="goToCustomList">
                                {{ i18n.t('ADMINCONSOLE.DNS_STATUS.ACTION.GO_CUSTOM') }}
                            </button>
                        </span>
                    </label>
                </div>
            </div>
            <div class="config-frame">
                <span>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.LABEL_EMPTY_CACHE') }}</span>
                <div class="settings-inline-actions">
                    <button type="button" class="eb-button eb-button-secondary" :disabled="flushingCache || hasBeenFlushed" @click="flushCache">
                        {{ i18n.t('ADMINCONSOLE.DNS_STATUS.ACTION.EMPTY_CACHE') }}
                    </button>
                </div>
            </div>
        </template>
    </div>
</template>
