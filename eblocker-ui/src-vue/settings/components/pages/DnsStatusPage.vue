<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, reactive, ref } from 'vue';
import { settingsContextKey } from '../../context';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const dnsSwitch = ref(false);
const configuration = reactive<Record<string, any>>({
    dnsModeListStrategy: 'default',
    secureDns: {
        transport: 'plain',
        provider: 'quad9',
        validateDnssec: false,
        plainServers: [],
        plainMode: 'default',
        dotServers: [],
        dotMode: 'default',
        dohServers: [],
        dohMode: 'default'
    }
});
const networkConfig = reactive<Record<string, any>>({});
const isAutoMode = ref(false);
const gatewayIp = ref<string | undefined>(undefined);
const loading = ref(true);
const savingDns = ref(false);
const flushingCache = ref(false);
const defaultMore = ref(false);
const torMore = ref(false);

const isSecureMode = computed(() => ['secure', 'dot', 'doh'].includes(String(configuration.selectedDnsMode || '')));

const transportLabelKey = computed(() => {
    if (configuration.selectedDnsMode === 'dot') {
        return 'ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_DOT';
    }
    if (configuration.selectedDnsMode === 'doh') {
        return 'ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_DOH';
    }
    return 'ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.TRANSPORT_PLAIN';
});

const dnssecValidationEnabled = computed(() => configuration.secureDns?.validateDnssec === true);

function ensureSecureDns(): Record<string, any> {
    if (!configuration.secureDns || typeof configuration.secureDns !== 'object') {
        configuration.secureDns = {
            transport: 'plain',
            provider: 'quad9',
            validateDnssec: false,
            plainServers: [],
            plainMode: 'default',
            dotServers: [],
            dotMode: 'default',
            dohServers: [],
            dohMode: 'default'
        };
    }
    return configuration.secureDns;
}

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
        ensureSecureDns();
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

function dnsModeChanged(): void {
    const secure = ensureSecureDns();
    if (configuration.selectedDnsMode === 'secure') {
        secure.transport = 'plain';
        secure.provider = secure.provider || 'quad9';
        secure.validateDnssec = true;
    }
    saveDnsConfiguration();
}

function saveDnsConfiguration(): Promise<void> {
    savingDns.value = true;
    ensureSecureDns();
    return ctx.dns.saveDnsConfiguration(configuration).then((config) => {
        Object.keys(configuration).forEach((key) => delete configuration[key]);
        Object.assign(configuration, config);
        ensureSecureDns();
        setGatewayIp(configuration);
        updateFlags();
        ctx.notifications.info('ADMINCONSOLE.DNS_STATUS.NOTIFICATION.INFO_SAVED_DNS_CONFIGURATION');
    }).catch((error) => {
        ctx.logger.error('Could not save DNS configuration', error);
        ctx.notifications.error('ADMINCONSOLE.DNS_STATUS.NOTIFICATION.ERROR_SAVED_DNS_CONFIGURATION');
        return loadConfiguration();
    }).finally(() => {
        savingDns.value = false;
    });
}

function isDefaultGatewayDefined(): boolean {
    return typeof gatewayIp.value === 'string';
}

function goToServerList(state: string): void {
    ctx.router.goToState(state);
}

function goToCustomList(): void {
    goToServerList('dnsserver');
}

function flushCache(): void {
    if (flushingCache.value) {
        return;
    }
    flushingCache.value = true;
    ctx.dns.flushDnsCache().then((response) => {
        if (ctx.dns.isDnsCacheFlushConfirmed(response)) {
            ctx.notifications.info('ADMINCONSOLE.DNS_STATUS.NOTIFICATION.INFO_CACHE_FLUSHED');
        } else {
            ctx.notifications.info('ADMINCONSOLE.DNS_STATUS.NOTIFICATION.INFO_CACHE_FLUSH_REQUESTED');
        }
    }).catch((response) => {
        ctx.logger.error('error flushing DNS cache ', response);
        ctx.notifications.error('ADMINCONSOLE.DNS_STATUS.NOTIFICATION.ERROR_CACHE_FLUSHED', response);
    }).finally(() => {
        flushingCache.value = false;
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
            <p v-if="dnsSwitch" class="settings-info-text settings-dns-status-bypass-hint">
                {{ i18n.t('ADMINCONSOLE.DNS_STATUS.BYPASS_HINT') }}
            </p>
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
                        <input v-model="configuration.selectedDnsMode" type="radio" value="secure" @change="dnsModeChanged">
                        <span>
                            <span>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_DNSSEC_PLAIN') }}</span>
                            <button type="button" class="settings-link-button" :disabled="configuration.selectedDnsMode !== 'secure'" @click="goToServerList('dnssecserver')">
                                {{ i18n.t('ADMINCONSOLE.DNS_STATUS.ACTION.GO_DNSSEC') }}
                            </button>
                        </span>
                    </label>
                    <label class="settings-radio-single">
                        <input v-model="configuration.selectedDnsMode" type="radio" value="dot" @change="dnsModeChanged">
                        <span>
                            <span>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_DOT') }}</span>
                            <button type="button" class="settings-link-button" :disabled="configuration.selectedDnsMode !== 'dot'" @click="goToServerList('dnsdotserver')">
                                {{ i18n.t('ADMINCONSOLE.DNS_STATUS.ACTION.GO_DOT') }}
                            </button>
                        </span>
                    </label>
                    <label class="settings-radio-single">
                        <input v-model="configuration.selectedDnsMode" type="radio" value="doh" @change="dnsModeChanged">
                        <span>
                            <span>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_DOH') }}</span>
                            <button type="button" class="settings-link-button" :disabled="configuration.selectedDnsMode !== 'doh'" @click="goToServerList('dnsdohserver')">
                                {{ i18n.t('ADMINCONSOLE.DNS_STATUS.ACTION.GO_DOH') }}
                            </button>
                        </span>
                    </label>
                    <div v-if="configuration.selectedDnsMode === 'dot' || configuration.selectedDnsMode === 'doh'" class="settings-dns-status-dnssec">
                        <label class="settings-checkbox">
                            <input v-model="configuration.secureDns.validateDnssec" type="checkbox" :disabled="savingDns" @change="saveDnsConfiguration">
                            <span>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.VALIDATE_DNSSEC') }}</span>
                        </label>
                    </div>
                    <p v-if="isSecureMode" class="settings-info-text settings-dns-status-secure-note">
                        {{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.SECURE_NOTE') }}
                    </p>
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
            <div v-if="isSecureMode" class="config-frame settings-dns-status-summary">
                <h4>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.SUMMARY.TITLE') }}</h4>
                <div class="settings-definition-grid">
                    <div class="settings-label-value">
                        <span class="settings-muted">{{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.SECURE_TRANSPORT') }}</span>
                        <span class="settings-value">{{ i18n.t(transportLabelKey) }}</span>
                    </div>
                    <div class="settings-label-value">
                        <span class="settings-muted">{{ i18n.t('ADMINCONSOLE.DNS_STATUS.SUMMARY.DNSSEC_VALIDATION') }}</span>
                        <span class="settings-value">
                            {{ i18n.t(dnssecValidationEnabled ? 'ADMINCONSOLE.DNS_STATUS.SUMMARY.ENABLED' : 'ADMINCONSOLE.DNS_STATUS.SUMMARY.DISABLED') }}
                        </span>
                    </div>
                </div>
            </div>
            <div class="config-frame">
                <span>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.LABEL_EMPTY_CACHE') }}</span>
                <div class="settings-inline-actions">
                    <button type="button" class="eb-button eb-button-secondary" :disabled="flushingCache" @click="flushCache">
                        {{ i18n.t('ADMINCONSOLE.DNS_STATUS.ACTION.EMPTY_CACHE') }}
                    </button>
                </div>
            </div>
        </template>
    </div>
</template>
