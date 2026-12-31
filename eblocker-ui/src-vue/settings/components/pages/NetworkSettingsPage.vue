<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { inject, onMounted, reactive, ref, watch } from 'vue';
import { settingsContextKey } from '../../context';
import type { NetworkConfig } from '../../types';
import NetworkSettingsIp6Page from './NetworkSettingsIp6Page.vue';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const configuration = reactive<NetworkConfig>({});
const dnsEnabled = ref(false);
const modeKey = ref('');

function updateDisplayData(config: NetworkConfig): void {
    if (config.automatic) {
        modeKey.value = 'ADMINCONSOLE.NETWORK_SETTINGS.MODE.AUTO';
    } else if (config.expertMode) {
        modeKey.value = 'ADMINCONSOLE.NETWORK_SETTINGS.MODE.EXPERT';
    } else {
        modeKey.value = 'ADMINCONSOLE.NETWORK_SETTINGS.MODE.INDIVIDUAL';
    }
}

function noChangeInConfig(newConfig: NetworkConfig, oldConfig: NetworkConfig): boolean {
    if (newConfig.automatic && oldConfig.automatic) {
        return true;
    }
    if (!newConfig.automatic && !oldConfig.automatic && newConfig.expertMode && oldConfig.expertMode) {
        return true;
    }
    return !newConfig.automatic && !newConfig.expertMode && !oldConfig.automatic && !oldConfig.expertMode;
}

function editMode(): void {
    ctx.dialogService.openNetworkMode(JSON.parse(JSON.stringify(configuration))).then((newConfig: NetworkConfig) => {
        if (noChangeInConfig(newConfig, configuration)) {
            return;
        }
        if (newConfig.automatic || !newConfig.expertMode) {
            ctx.router.goToState('networkassistent', { configuration: newConfig });
        } else if (newConfig.expertMode) {
            editContent(newConfig);
        }
    }).catch(() => undefined);
}

function editContent(config: NetworkConfig): void {
    ctx.dialogService.openNetworkContent(config, dnsEnabled.value).then((newConfig: NetworkConfig) => {
        Object.keys(configuration).forEach((key) => delete (configuration as Record<string, unknown>)[key]);
        Object.assign(configuration, newConfig || config);
        updateDisplayData(configuration);
    }).catch(() => undefined);
}

function dhcpLeaseTime(): string {
    if (configuration.dhcpLeaseTime === undefined) {
        return '-';
    }
    return ctx.network.getDhcpLeaseTimeTranslation(configuration.dhcpLeaseTime);
}

const ready = ref(false);
const ipv6Section = ref<HTMLElement>();
watch([ready, () => ctx.router.current.value.name], ([loaded, name], [, previous]) => {
    if (!loaded) return;
    if (name === 'networksettingsip6') {
        ipv6Section.value?.focus({ preventScroll: true });
        ipv6Section.value?.scrollIntoView?.({ block: 'start' });
    } else if (previous === 'networksettingsip6' && name === 'networksettings') {
        ipv6Section.value?.parentElement?.scrollIntoView?.({ block: 'start' });
    }
}, { flush: 'post' });

onMounted(async () => {
    try {
        const [networkConfigResponse] = await Promise.all([
            ctx.network.getNetworkConfig(),
            ctx.dns.loadDnsStatus(true).then((response) => {
                dnsEnabled.value = response.data === true;
            }).catch(() => undefined)
        ]);
        Object.assign(configuration, networkConfigResponse.data || {});
        updateDisplayData(configuration);
    } catch (e) {
        ctx.logger.error('Could not load network settings', e);
    } finally {
        ready.value = true;
    }
});
</script>

<template>
    <div class="settings-child-view settings-network-settings">
        <HelpIcon template="app/components/network/settings/help-network.template.html" />
        <div class="config-frame">
            <div class="settings-label-value">
                <span class="settings-label">{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.LABEL_MODE') }}</span>
                <span class="settings-value">{{ i18n.t(modeKey) }}</span>
            </div>
            <button type="button" class="eb-button eb-button-secondary" aria-label="Edit network mode" @click="editMode">
                {{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.ACTION.EDIT') }}
            </button>
        </div>
        <div class="config-frame">
            <div class="settings-config-header">
                <h4>{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.LABEL_CURRENT_SETTINGS') }}</h4>
                <button type="button" class="eb-button eb-button-secondary" aria-label="Edit network settings" @click="editContent(configuration)">
                    {{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.ACTION.EDIT') }}
                </button>
            </div>
            <div class="settings-definition-grid">
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.LABEL_IP') }}</span>
                    <span class="settings-value">{{ configuration.ipAddress || '-' }}</span>
                </div>
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.LABEL_NETMASK') }}</span>
                    <span class="settings-value">{{ configuration.networkMask || '-' }}</span>
                </div>
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.LABEL_GATEWAY') }}</span>
                    <span class="settings-value">{{ configuration.gateway || '-' }}</span>
                </div>
                <template v-if="!configuration.automatic && configuration.expertMode">
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.LABEL_DHCP') }}</span>
                        <span class="settings-value">{{ i18n.t(configuration.dhcp
                            ? 'ADMINCONSOLE.NETWORK_SETTINGS.DHCP.EBLOCKER'
                            : 'ADMINCONSOLE.NETWORK_SETTINGS.DHCP.EXTERNAL') }}</span>
                    </div>
                    <div v-if="configuration.dhcp" class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.LABEL_DHCP_LEASE_TIME') }}</span>
                        <span class="settings-value">{{ dhcpLeaseTime() }}</span>
                    </div>
                    <template v-if="configuration.dhcp">
                        <div class="settings-label-value">
                            <span class="settings-label">{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.LABEL_FIRST_IP') }}</span>
                            <span class="settings-value">{{ configuration.dhcpRangeFirst || '-' }}</span>
                        </div>
                        <div class="settings-label-value">
                            <span class="settings-label">{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.LABEL_LAST_IP') }}</span>
                            <span class="settings-value">{{ configuration.dhcpRangeLast || '-' }}</span>
                        </div>
                    </template>
                </template>
            </div>
            <div v-if="!configuration.automatic && configuration.expertMode && !configuration.dhcp" class="settings-info-text">
                <p>{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.LABEL_EXTERNAL_DHCP') }}</p>
                <p>{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.LABEL_EXTERNAL_DHCP_GATEWAY') }} {{ configuration.gateway }}</p>
                <p>{{ i18n.t('ADMINCONSOLE.NETWORK_SETTINGS.LABEL_EXTERNAL_DHCP_DNS') }} {{ dnsEnabled ? configuration.ipAddress : configuration.advisedNameServer }}</p>
            </div>
            <p v-if="!configuration.automatic && configuration.expertMode && configuration.dhcp" class="settings-muted">
                {{ i18n.t(configuration.ipFixedByDefault
                    ? 'ADMINCONSOLE.NETWORK_SETTINGS.LABEL_FIXED_IP_ON'
                    : 'ADMINCONSOLE.NETWORK_SETTINGS.LABEL_FIXED_IP_OFF') }}
            </p>
        </div>
        <section ref="ipv6Section" aria-labelledby="network-ip6-title" tabindex="-1">
            <NetworkSettingsIp6Page />
        </section>
    </div>
</template>
