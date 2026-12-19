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
import { controlbarContextKey } from '../context';
import { useDropdown } from '../composables/useDropdown';
import type { TorConfig, VpnProfile, VpnStatus } from '../types';
import ControlbarButton from './ControlbarButton.vue';

interface AnonHtmlProfile {
    key: string;
    label: string;
    imageUrl: string;
    active: boolean;
    action: () => void;
}

interface AnonOption {
    key: string;
    labelKey: string;
    imageUrl: string;
    divider: boolean;
    show: boolean;
    action: () => void;
}

const ctx = inject(controlbarContextKey)!;
const t = ctx.i18n.t;

const { rootRef, isOpen, toggleSelect, closeDropdown } = useDropdown('CONTROLBAR.MENU.ANON.LABEL');

const profiles = ref<VpnProfile[]>([]);
const torConfig = ref<TorConfig | undefined>(undefined);
const vpnStatus = ref<VpnStatus | undefined>(undefined);
const torEnabled = ref(false);
const vpnEnabled = ref(false);

let updateTorTimer: ReturnType<typeof setInterval> | undefined;
let updateVpnTimer: ReturnType<typeof setInterval> | undefined;

const isTorActive = computed(() => Boolean(torConfig.value && torConfig.value.sessionUseTor));
const isVpnActive = computed(() => Boolean(vpnStatus.value && vpnStatus.value.active));

const getVpnNameByProfileId = (profileId: number | undefined): string => {
    let name = 'unknown';
    if (Array.isArray(profiles.value)) {
        profiles.value.forEach((profile) => {
            if (profile.id === profileId) {
                name = profile.name;
            }
        });
    }
    return name;
};

function isVpnProfileActive(profile: VpnProfile): boolean {
    if (!vpnStatus.value || typeof vpnStatus.value !== 'object') {
        return false;
    }
    if (vpnStatus.value.profileId !== profile.id || !vpnStatus.value.active) {
        return false;
    }
    return Boolean(vpnStatus.value.up);
}

const htmlProfiles = computed<AnonHtmlProfile[]>(() => {
    const list: AnonHtmlProfile[] = [];
    for (let i = profiles.value.length - 1; i >= 0; i--) {
        const profile = profiles.value[i];
        list.push({
            key: 'vpn-' + profile.id,
            label: profile.name,
            imageUrl: '/img/icons/ic_security_black_outline.svg',
            active: isVpnProfileActive(profile),
            action: () => toggleVpn(profile)
        });
    }
    list.push({
        key: 'tor',
        label: 'CONTROLBAR.MENU.ANON.MENU.ACTIONS.START_TOR',
        imageUrl: '/img/icons/ic_security_black_outline.svg',
        active: isTorActive.value,
        action: toggleTor
    });
    return list;
});

const options = computed<AnonOption[]>(() => [
    {
        key: 'check-connection',
        labelKey: 'CONTROLBAR.MENU.ANON.MENU.ACTIONS.CHECK_CONNECTION',
        imageUrl: '/img/icons/ic_network_check.svg',
        divider: false,
        show: true,
        action: checkConnection
    },
    {
        key: 'configure-connection',
        labelKey: 'CONTROLBAR.MENU.ANON.MENU.ACTIONS.CONFIGURE_CONNECTION',
        imageUrl: '/img/icons/ic_settings.svg',
        divider: false,
        show: true,
        action: configureConnection
    },
    {
        key: 'new-tor-id',
        labelKey: 'CONTROLBAR.MENU.ANON.MENU.ACTIONS.GET_NEW_TOR_ID',
        imageUrl: '/img/icons/ic_autorenew.svg',
        divider: true,
        show: isTorActive.value,
        action: getNewTorIdentity
    }
]);

const buttonActive = computed(() => isTorActive.value || isVpnActive.value);

const buttonLabel = computed(() => {
    if (isTorActive.value) {
        return t('CONTROLBAR.MENU.ANON.MENU.LABEL_TOR');
    }
    if (isVpnActive.value) {
        return t('CONTROLBAR.MENU.ANON.MENU.LABEL_VPN_PREFIX') +
            t(getVpnNameByProfileId(vpnStatus.value ? vpnStatus.value.profileId : undefined));
    }
    return t('CONTROLBAR.MENU.ANON.LABEL');
});

const buttonTooltip = computed(() => buttonActive.value
    ? t('CONTROLBAR.MENU.ANON.TOOLTIP_DEACTIVATE')
    : t('CONTROLBAR.MENU.ANON.TOOLTIP_ACTIVATE'));

function profileLabel(profile: AnonHtmlProfile): string {
    return t(profile.label);
}

function profileTooltip(profile: AnonHtmlProfile): string {
    const key = profile.active
        ? 'CONTROLBAR.MENU.ANON.MENU.TOOLTIP_DEACTIVATE'
        : 'CONTROLBAR.MENU.ANON.MENU.TOOLTIP_ACTIVATE';
    return t(key) + ' ' + profileLabel(profile);
}

function updateActiveProfile(): void {
    torEnabled.value = isTorActive.value;
    vpnEnabled.value = isVpnActive.value;
}

function isAnonActive(): boolean {
    // values torConfig and vpnStatus are constantly updated by interval
    torEnabled.value = Boolean(torConfig.value && typeof torConfig.value === 'object' && torConfig.value.sessionUseTor);
    vpnEnabled.value = Boolean(vpnStatus.value && typeof vpnStatus.value === 'object' && vpnStatus.value.active);
    return torEnabled.value || vpnEnabled.value;
}

async function loadVpnProfiles(): Promise<void> {
    try {
        const response = await ctx.vpn.getVpnProfiles();
        profiles.value = (Array.isArray(response.data) ? response.data : []).filter((profile) => {
            return !profile.temporary && Boolean(profile.enabled);
        });
    } catch (error) {
        ctx.logger.error('Error loading VPN profiles', error);
    }
}

async function loadTorConfig(): Promise<void> {
    try {
        const response = await ctx.tor.getDeviceConfig();
        torConfig.value = response.data || {};
    } catch (error) {
        ctx.logger.error('Error loading tor config', error);
    } finally {
        updateActiveProfile();
    }
}

async function loadVpnConfig(): Promise<void> {
    try {
        const response = await ctx.vpn.getVpnStatusByDevice('me');
        if (response.status === 200) {
            vpnStatus.value = response.data || undefined;
        } else if (response.status === 204) {
            // No content from server..
            if (vpnStatus.value && typeof vpnStatus.value === 'object') {
                // .. but local status is still connected
                const usedProfile = profiles.value.filter((profile) => {
                    return profile.id === vpnStatus.value!.profileId;
                });
                if (usedProfile.length >= 1) {
                    ctx.notifications.warning(
                        'CONTROLBAR.MENU.ANON.NOTIFICATION.CONNECTION_DOWN',
                        usedProfile[0]
                    );
                }
            }
            // reset status to match server status
            vpnStatus.value = undefined;
        }
    } catch (error) {
        // Error is logged by the service.
    } finally {
        updateActiveProfile();
    }
}

async function saveTorConfig(activate: boolean): Promise<void> {
    try {
        await ctx.tor.setDeviceConfig({ sessionUseTor: activate });
        if (activate) {
            ctx.logger.info('Tor has been activated.');
        } else {
            ctx.logger.info('Tor has been deactivated.');
        }
        if (!torConfig.value) {
            torConfig.value = {};
        }
        torConfig.value.sessionUseTor = activate;
        updateActiveProfile();
    } catch (error) {
        ctx.logger.error('Unable to set Tor config ', error);
    }
}

async function saveVpnStatus(profileId: number, activate: boolean): Promise<void> {
    try {
        await ctx.vpn.setVpnDeviceStatus(profileId, 'me', activate);
        if (activate) {
            ctx.logger.info('VPN has been connected.');
        } else {
            ctx.logger.info('VPN has been disconnected.');
        }
    } catch (error) {
        ctx.logger.error('Unable to set VPN status ', error);
    }
}

function updateShowWarningsTorActivation(bool: boolean): void {
    void ctx.tor.setShowWarnings(Boolean(bool)).catch(() => undefined);
}

function deactivateVpnIfEnabled(): void {
    if (vpnStatus.value && typeof vpnStatus.value === 'object' && vpnStatus.value.active) {
        void saveVpnStatus(vpnStatus.value.profileId as number, false);
    }
}

function toggleTor(): void {
    closeDropdown.now();
    if (torConfig.value && torConfig.value.sessionUseTor) {
        void saveTorConfig(false);
        return;
    }
    void activateTor();
}

async function activateTor(): Promise<void> {
    try {
        const response = await ctx.tor.getShowWarnings();
        const showWarnings = Boolean(response.data);
        if (showWarnings) {
            ctx.dialog.open<boolean>({
                kind: 'tor-activation',
                showWarnings: true
            }).then((nextShowWarnings) => {
                deactivateVpnIfEnabled();
                updateShowWarningsTorActivation(nextShowWarnings);
                void saveTorConfig(true);
            }, (nextShowWarnings) => {
                updateShowWarningsTorActivation(Boolean(nextShowWarnings));
            });
        } else {
            deactivateVpnIfEnabled();
            void saveTorConfig(true);
        }
    } catch (error) {
        ctx.logger.error('Unable to get show warnings for Tor dialog', error);
    }
}

function toggleVpn(vpnProfile: VpnProfile): void {
    const activate = !(vpnStatus.value && typeof vpnStatus.value === 'object') ||
        vpnStatus.value.profileId !== vpnProfile.id;
    if (activate && torConfig.value && torConfig.value.sessionUseTor) {
        // Deactivate Tor, if VPN activated
        void saveTorConfig(false);
    }
    if (activate) {
        ctx.dialog.open({ kind: 'vpn-activation', profile: vpnProfile }).catch(() => undefined);
    } else {
        void saveVpnStatus(vpnProfile.id, false);
    }
    closeDropdown.now();
}

function checkConnection(): void {
    const link = t('SHARED.ANONYMIZATION.IP_ANON.TOR_CHECK_URL');
    window.open(link, '_blank');
    closeDropdown.now();
}

function configureConnection(): void {
    ctx.console.goToConsoleAnon(false);
}

function getNewTorIdentity(): void {
    closeDropdown.now();
    ctx.tor.getNewTorIdentity().then(() => {
        ctx.notifications.info('CONTROLBAR.MENU.ANON.NOTIFICATION.TOR_ID_RENEW_SUCCESS');
    }, (error) => {
        ctx.notifications.error('CONTROLBAR.MENU.ANON.NOTIFICATION.TOR_ID_RENEW_ERROR', error);
    });
}

function createAnonUpdateTimer(): void {
    updateTorTimer = setInterval(() => {
        void loadTorConfig();
    }, 2000);
    updateVpnTimer = setInterval(() => {
        void loadVpnConfig();
    }, 2000);
}

onMounted(() => {
    void loadVpnProfiles();
    void loadVpnConfig();
    void loadTorConfig();
    createAnonUpdateTimer();
});

onBeforeUnmount(() => {
    if (updateTorTimer !== undefined) {
        clearInterval(updateTorTimer);
        updateTorTimer = undefined;
    }
    if (updateVpnTimer !== undefined) {
        clearInterval(updateVpnTimer);
        updateVpnTimer = undefined;
    }
});

defineExpose({
    isAnonActive,
    toggleTor,
    toggleVpn,
    updateShowWarningsTorActivation,
    saveTorConfig,
    deactivateVpnIfEnabled,
    loadVpnProfiles,
    loadTorConfig,
    loadVpnConfig,
    torConfig,
    vpnStatus,
    profiles
});
</script>

<template>
    <div ref="rootRef" class="controlbar-dropdown-root">
        <ControlbarButton
            :label="buttonLabel"
            :image-url="buttonActive ? '/img/icons/ic_security_black.svg' : '/img/icons/ic_security_black_outline.svg'"
            :tooltip="buttonTooltip"
            :tooltip-disabled="isOpen"
            has-popup
            :expanded="isOpen"
            @click="toggleSelect"
        />

        <div v-show="isOpen" class="controlbar-dropdown-menu anon-menu" role="menu">
            <div class="controlbar-dropdown-header anon-menu-header">
                <span>{{ t('CONTROLBAR.MENU.ANON.MENU.LABEL') }}</span>
            </div>

            <div class="controlbar-dropdown-all-options anon-profiles">
                <div
                    v-for="profile in htmlProfiles"
                    :key="profile.key"
                    class="controlbar-dropdown-option anon-option"
                    :title="profileTooltip(profile)"
                    @click="profile.action()"
                >
                    <span class="anon-check-cell">
                        <img
                            v-if="profile.active"
                            class="icon-opacity"
                            src="/img/icons/ic_check_box_black.svg"
                            alt=""
                            aria-hidden="true"
                        >
                        <img
                            v-else
                            class="icon-opacity"
                            src="/img/icons/ic_check_box_outline_blank_black.svg"
                            alt=""
                            aria-hidden="true"
                        >
                    </span>
                    <span class="anon-label-cell">
                        <span class="truncate anon-profile-label">{{ profileLabel(profile) }}</span>
                    </span>
                </div>
            </div>

            <div class="controlbar-divider"></div>

            <div class="controlbar-dropdown-all-options anon-options">
                <template v-for="option in options" :key="option.key">
                    <div
                        v-if="option.divider && option.show"
                        class="controlbar-divider anon-option-divider"
                    ></div>
                    <div
                        v-if="option.show"
                        class="controlbar-dropdown-option anon-option"
                        @click="option.action()"
                    >
                        <span class="anon-check-cell">
                            <img
                                class="icon-opacity"
                                :src="option.imageUrl"
                                alt=""
                                aria-hidden="true"
                            >
                        </span>
                        <span class="anon-label-cell">
                            <span>{{ t(option.labelKey) }}</span>
                        </span>
                    </div>
                </template>
            </div>
        </div>
    </div>
</template>
