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
import { browserNavigation } from '../../utils/navigation';
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { dashboardContextKey } from '../../context';
import type { DashboardDevice, TorConfig, VpnProfile, VpnStatus } from '../../types';
import { sortByProperty } from '../../utils/arrayUtils';
import DashboardCard from '../DashboardCard.vue';

const props = defineProps<{ cardId: string }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

interface VpnProfileOption {
    id: number | string;
    name?: string;
    label?: string;
    temporary?: boolean;
    enabled?: boolean;
}

interface VpnConnectionState {
    timer?: ReturnType<typeof setInterval>;
    status?: VpnStatus;
    profile: VpnProfileOption;
    elapsed: number;
    timeout: number;
    interval: number;
}

const torObject: VpnProfileOption = {
    id: 'tor',
    label: 'Tor',
    name: 'SHARED.ANONYMIZATION.IP_ANON.LABEL_TOR'
};

const profiles = ref<VpnProfileOption[]>([torObject]);
const selectedProfile = ref<VpnProfileOption | undefined>(undefined);
const vpnStatus = ref<VpnStatus | undefined>(undefined);
const vpnConnection = ref<VpnConnectionState | undefined>(undefined);
const vpnIsDisconnecting = ref(false);
const startingPoller = ref(false);
const updatingTor = ref(false);
const isTorEnabled = ref(false);
const torConfig = ref<TorConfig>({});
const sslGloballyEnabled = ref(false);
const device = ref<DashboardDevice>({});
const userAgentList = ref<string[]>([]);
const selectedUserAgent = ref<string | undefined>(undefined);
const customUserAgent = ref<string | undefined>(undefined);
let updateInterval: ReturnType<typeof setInterval> | undefined;
let scrollTimer: ReturnType<typeof setTimeout> | undefined;

const vpnConnecting = computed(() => !!(vpnConnection.value && vpnConnection.value.timer !== undefined));
const sortedUserAgents = computed(() => userAgentList.value.slice().sort());
const cloakingAvailable = computed(() => ctx.registration.hasProductKey('PRO') &&
    device.value.sslEnabled === true && sslGloballyEnabled.value);
const showPrivacyCheck = computed(() => ctx.deviceSelector.isLocalDevice());
const isVpnUp = computed(() => !!(vpnStatus.value && vpnStatus.value.active === true && vpnStatus.value.up === true));

function translateProfileName(profile: VpnProfileOption | undefined): string {
    if (!profile) {
        return '';
    }
    return t(profile.name || profile.label || String(profile.id));
}

function getVpnNameByProfileId(profileId: unknown): string {
    let name = 'unknown';
    profiles.value.forEach((profile) => {
        if (profile.id === profileId) {
            name = profile.name || profile.label || String(profile.id);
        }
    });
    return name;
}

function getVpnProfileById(profileId: unknown): VpnProfileOption | undefined {
    return profiles.value.find((profile) => profile.id === profileId);
}

function getSslStatus(): void {
    ctx.ssl.getSslStatus().then((response) => {
        sslGloballyEnabled.value = response.data?.globalSslStatus === true;
    }).catch((error) => {
        ctx.logger.error('unable to get ssl state ', error);
    });
}

async function getDevice(): Promise<DashboardDevice> {
    try {
        const response = await ctx.deviceService.getDevice();
        device.value = response.data || {};
        return device.value;
    } catch (error) {
        ctx.logger.error('unable to get device ', error);
        return device.value;
    }
}

async function loadVpnProfiles(): Promise<void> {
    try {
        const response = await ctx.vpn.getVpnProfiles();
        const data = Array.isArray(response.data) ? response.data : [];
        const filtered = data.filter((profile) => !profile.temporary && profile.enabled);
        if (filtered.length !== profiles.value.length - 1) {
            const sorted = sortByProperty(filtered as unknown as Array<Record<string, unknown>>, 'name') as unknown as VpnProfileOption[];
            profiles.value = [torObject, ...sorted];
        }
    } catch (error) {
        ctx.logger.error('Error loading VPN profiles', error);
    }
}

async function loadTorConfig(): Promise<void> {
    try {
        const response = await ctx.tor.getDeviceConfig();
        torConfig.value = response.data || {};
        isTorEnabled.value = torConfig.value.sessionUseTor === true;
    } catch (error) {
        ctx.logger.error('Error loading tor config', error);
    }
}

async function loadVpnConfig(): Promise<void> {
    try {
        const response = await ctx.vpn.getVpnStatusByDevice('me');
        if (response.status === 200) {
            vpnStatus.value = response.data && typeof response.data === 'object' ? response.data : undefined;
        } else if (response.status === 204) {
            vpnStatus.value = undefined;
        }
    } catch (error) {
        ctx.logger.error('Error loading VPN status', error);
    }
}

function updateData(): void {
    void Promise.all([loadVpnProfiles(), loadVpnConfig(), loadTorConfig()]).then(() => {
        if (vpnStatus.value && vpnStatus.value.active) {
            selectedProfile.value = getVpnProfileById(vpnStatus.value.profileId);
        }
        if (torConfig.value.sessionUseTor) {
            selectedProfile.value = torObject;
        }
    }).catch(() => undefined);
    getSslStatus();
    void getDevice().then((dev) => {
        void getCloakedUserAgentByDeviceId(dev);
    });
}

function disableTorIfActive(): void {
    if (torConfig.value.sessionUseTor) {
        saveTorConfig(false);
    }
}

function saveTorConfig(activate: boolean): void {
    updatingTor.value = true;
    ctx.tor.setDeviceConfig({ sessionUseTor: activate }).then(() => {
        if (activate) {
            isTorEnabled.value = true;
            ctx.logger.info('Tor has been activated.');
        } else {
            isTorEnabled.value = false;
            ctx.logger.info('Tor has been deactivated.');
        }
        torConfig.value = { ...torConfig.value, sessionUseTor: activate };
    }).catch((error) => {
        ctx.logger.error('Could not update Tor config', error);
    }).finally(() => {
        updatingTor.value = false;
    });
}

function saveVpnStatus(profileId: number | string | undefined, activate: boolean): Promise<void> {
    if (profileId === undefined) {
        return Promise.resolve();
    }
    return ctx.vpn.setVpnDeviceStatus(profileId, 'me', activate).then(() => {
        if (activate) {
            ctx.logger.info('VPN has been connected.');
        } else {
            ctx.logger.info('VPN has been disconnected.');
            ctx.notifications.warning('SHARED.ANONYMIZATION.NOTIFICATION.CONNECTION_DOWN',
                { name: getVpnNameByProfileId(profileId) });
        }
    }).catch((error) => {
        ctx.logger.error('Could not update VPN status', error);
    });
}

function deactivateVpnIfEnabled(): void {
    if (vpnStatus.value && vpnStatus.value.active) {
        vpnIsDisconnecting.value = true;
        void saveVpnStatus(vpnStatus.value.profileId, false).finally(() => {
            vpnIsDisconnecting.value = false;
        });
    }
}

function startVpnConnectionPoller(profile: VpnProfileOption): void {
    startingPoller.value = true;
    vpnConnection.value = {
        timer: undefined,
        status: undefined,
        profile,
        elapsed: 0,
        timeout: 60000,
        interval: 2000
    };
    const connection = vpnConnection.value;
    void ctx.vpn.setVpnDeviceStatus(profile.id, 'me', true).then(() => {
        connection.timer = setInterval(() => {
            connection.elapsed += connection.interval;
            if (connection.elapsed >= connection.timeout) {
                ctx.notifications.error('SHARED.ANONYMIZATION.NOTIFICATION.VPN_CONNECT_TIMEOUT');
                cancelVpnConnectionPoller();
                void ctx.vpn.setVpnDeviceStatus(profile.id, 'me', false).catch(() => undefined);
            } else {
                ctx.vpn.getVpnStatus(profile.id).then((response) => {
                    const status = response.data || {};
                    connection.status = status;
                    if (status.up === true) {
                        cancelVpnConnectionPoller();
                    } else if (status.exitStatus && typeof status.exitStatus === 'object') {
                        ctx.notifications.error('SHARED.ANONYMIZATION.NOTIFICATION.VPN_CONNECT_ERROR');
                        cancelVpnConnectionPoller();
                    }
                }).catch((error) => {
                    ctx.logger.error('Unable to get VPN status ', error);
                });
            }
        }, connection.interval);
    }).catch((error) => {
        ctx.logger.error('Unable to start VPN connection ', error);
        cancelVpnConnectionPoller();
    }).finally(() => {
        startingPoller.value = false;
    });
}

function cancelVpnConnectionPoller(): void {
    if (vpnConnection.value && vpnConnection.value.timer !== undefined) {
        clearInterval(vpnConnection.value.timer);
        vpnConnection.value.timer = undefined;
    }
}

function cancelVpnConnectionAttempt(profile: VpnProfileOption | undefined): void {
    cancelVpnConnectionPoller();
    if (profile) {
        void ctx.vpn.setVpnDeviceStatus(profile.id, 'me', false).catch(() => undefined);
    }
}

function toggleVpn(profile: VpnProfileOption): void {
    const activate = !vpnStatus.value || vpnStatus.value.profileId !== profile.id;
    if (activate && torConfig.value.sessionUseTor) {
        saveTorConfig(false);
    }
    if (activate) {
        startVpnConnectionPoller(profile);
    } else {
        void saveVpnStatus(profile.id, false);
    }
}

function updateShowWarningsTorActivation(value: boolean): void {
    void ctx.tor.setShowWarnings(value).catch(() => undefined);
}

function toggleTor(): void {
    if (torConfig.value.sessionUseTor) {
        saveTorConfig(false);
        return;
    }
    ctx.tor.getShowWarnings().then((response) => {
        const showWarnings = response.data === true;
        if (showWarnings) {
            ctx.dialog.showTorActivationDialog(showWarnings).then((hideWarningsResult) => {
                deactivateVpnIfEnabled();
                updateShowWarningsTorActivation(hideWarningsResult);
                saveTorConfig(true);
            }, (reason) => {
                isTorEnabled.value = false;
                updatingTor.value = false;
                updateShowWarningsTorActivation(reason === true);
            });
        } else {
            deactivateVpnIfEnabled();
            saveTorConfig(true);
        }
    }).catch((error) => {
        isTorEnabled.value = false;
        updatingTor.value = false;
        ctx.logger.error('Unable to get show warnings for Tor dialog', error);
    });
}

function toggleAnon(profile: VpnProfileOption | undefined): void {
    if (!profile) {
        return;
    }
    if (profile.id === 'tor') {
        toggleTor();
    } else {
        toggleVpn(profile);
    }
}

function disconnectIpAnon(): void {
    disableTorIfActive();
    deactivateVpnIfEnabled();
    selectedProfile.value = undefined;
}

function getNewTorIdentity(): void {
    ctx.tor.getNewTorIdentity().then(() => {
        ctx.notifications.info('SHARED.ANONYMIZATION.NOTIFICATION.TOR_ID_RENEW_SUCCESS');
    }, (response) => {
        ctx.notifications.error('SHARED.ANONYMIZATION.NOTIFICATION.TOR_ID_RENEW_ERROR', response);
    });
}

function goToTestPage(): void {
    const link = t('SHARED.ANONYMIZATION.IP_ANON.TOR_CHECK_URL');
    browserNavigation.open(link, '_blank', 'noopener,noreferrer');
}

function getCloakedUserAgentByDeviceId(target: DashboardDevice): Promise<void> {
    if (!target || target.id === undefined) {
        return Promise.resolve();
    }
    return ctx.cloaking.getCloakedUserAgentByDeviceId(target.id, target.assignedUser).then((response) => {
        const data = response.data || {};
        const agentName = data.agentName;
        if (selectedUserAgent.value !== agentName && agentName !== undefined) {
            selectedUserAgent.value = agentName;
        }
        const customAgent = data.agentSpec;
        if (customUserAgent.value === undefined && customAgent !== undefined) {
            customUserAgent.value = customAgent;
        }
    }).catch(() => undefined);
}

function changeUserAgent(target: DashboardDevice): void {
    const userAgent = selectedUserAgent.value;
    if (typeof userAgent !== 'string') {
        return;
    }
    void ctx.cloaking.setCloakedUserAgentByDeviceId({
        deviceId: target.id,
        userId: target.assignedUser,
        userAgentName: userAgent,
        userAgentValue: customUserAgent.value
    }).then(() => {
        return getCloakedUserAgentByDeviceId(target);
    }).catch((error) => {
        ctx.logger.error('Could not update user agent', error);
    });
}

function isCustomAgentValid(value: string | undefined): boolean {
    if (typeof value !== 'string') {
        return false;
    }
    return /^.*\S+.*$/.test(value);
}

function updateCustomUserAgent(target: DashboardDevice): void {
    if (isCustomAgentValid(customUserAgent.value)) {
        changeUserAgent(target);
    }
}

function disableCloaking(): void {
    selectedUserAgent.value = 'Off';
    changeUserAgent(device.value);
}

function getUserAgentList(): void {
    ctx.cloaking.getUserAgents().then((response) => {
        const list = Array.isArray(response.data) ? response.data : [];
        userAgentList.value = list.filter((entry) => entry !== 'Off');
    }).catch(() => undefined);
}

function isMobileDevice(userAgentName: string): boolean {
    return userAgentName === 'iPad' || userAgentName === 'iPhone' || userAgentName === 'Android';
}

function userAgentIcon(userAgent: string): string | undefined {
    if (userAgent === 'Android') {
        return '/img/icons/ic_phone_android_black.svg';
    }
    if (userAgent === 'iPad') {
        return '/img/icons/ic_tablet_mac_black.svg';
    }
    if (userAgent === 'iPhone') {
        return '/img/icons/ic_phone_iphone_black.svg';
    }
    if (userAgent === 'Mac') {
        return '/img/icons/ic_desktop_mac_black.svg';
    }
    if (!isMobileDevice(userAgent) && userAgent !== 'Mac') {
        return '/img/icons/ic_desktop_windows_black.svg';
    }
    return undefined;
}

onMounted(() => {
    getUserAgentList();
    updateData();
    updateInterval = setInterval(updateData, 2000);
    ctx.dataService.registerComponentAsServiceListener('ANONYMIZATION', 'TorService');
    ctx.dataService.registerComponentAsServiceListener('ANONYMIZATION', 'VpnService');
    ctx.dataService.registerComponentAsServiceListener('ANONYMIZATION', 'CloakingService');
    ctx.dataService.registerComponentAsServiceListener('ANONYMIZATION', 'SslService');
    ctx.dataService.registerComponentAsServiceListener('ANONYMIZATION', 'DeviceService');
    scrollTimer = setTimeout(() => {
        scrollTimer = undefined;
        ctx.cards.scrollToCard('ANONYMIZATION');
    }, 300);
});

onBeforeUnmount(() => {
    if (updateInterval !== undefined) {
        clearInterval(updateInterval);
    }
    if (scrollTimer !== undefined) {
        clearTimeout(scrollTimer);
    }
    cancelVpnConnectionPoller();
    ctx.dataService.unregisterComponentAsServiceListener('ANONYMIZATION', 'TorService');
    ctx.dataService.unregisterComponentAsServiceListener('ANONYMIZATION', 'VpnService');
    ctx.dataService.unregisterComponentAsServiceListener('ANONYMIZATION', 'CloakingService');
    ctx.dataService.unregisterComponentAsServiceListener('ANONYMIZATION', 'SslService');
    ctx.dataService.unregisterComponentAsServiceListener('ANONYMIZATION', 'DeviceService');
});
</script>

<template>
    <DashboardCard
        icon="/img/icons/ic_security_black.svg"
        :card-title="t('ANONYMIZATION.CARD.TITLE')"
        :card-id="cardId"
        tooltip="ANONYMIZATION.CARD.TOOLTIP"
        :hide-bottom-divider="!showPrivacyCheck"
    >
        <template #content>
            <div class="anon-card">
                <div class="anon-section">
                    <h4>{{ t('SHARED.ANONYMIZATION.IP_ANON.TITLE') }}</h4>
                    <div class="anon-controls">
                        <label class="anon-profile-select">
                            <span>{{ t('SHARED.ANONYMIZATION.IP_ANON.DROPDOWN_LABEL') }}</span>
                            <select
                                v-model="selectedProfile"
                                class="dashboard-select"
                                :disabled="vpnConnecting || vpnIsDisconnecting || updatingTor || startingPoller || isVpnUp || isTorEnabled"
                                :title="(vpnConnecting || vpnIsDisconnecting || updatingTor || startingPoller || isVpnUp || isTorEnabled)
                                    ? t('SHARED.ANONYMIZATION.TOOLTIP.SELECT_DISABLED', { name: getVpnNameByProfileId(vpnStatus ? vpnStatus.profileId : undefined) })
                                    : undefined"
                            >
                                <option
                                    v-for="profile in profiles"
                                    :key="profile.id"
                                    :value="profile"
                                >{{ translateProfileName(profile) }}</option>
                            </select>
                        </label>
                        <span
                            v-if="vpnConnecting || vpnIsDisconnecting || startingPoller || updatingTor"
                            class="eb-spinner small-spinner"
                            role="status"
                        ></span>
                        <div class="anon-profile-actions">
                            <button
                                v-if="!vpnConnecting && !isVpnUp && !isTorEnabled"
                                type="button"
                                class="eb-button eb-button-primary"
                                :disabled="selectedProfile === undefined || vpnConnecting || vpnIsDisconnecting || startingPoller || updatingTor"
                                :aria-label="t('SHARED.ANONYMIZATION.IP_ANON.ACTION.CONNECT')"
                                @click="toggleAnon(selectedProfile)"
                            >{{ t('SHARED.ANONYMIZATION.IP_ANON.ACTION.CONNECT') }}</button>
                            <button
                                v-if="!vpnConnecting && (isVpnUp || isTorEnabled)"
                                type="button"
                                class="eb-button eb-button-flat"
                                :disabled="vpnConnecting || vpnIsDisconnecting || startingPoller || updatingTor"
                                :aria-label="t('SHARED.ANONYMIZATION.IP_ANON.ACTION.DISCONNECT')"
                                @click="disconnectIpAnon"
                            >{{ t('SHARED.ANONYMIZATION.IP_ANON.ACTION.DISCONNECT') }}</button>
                            <button
                                v-if="vpnConnecting"
                                type="button"
                                class="eb-button eb-button-secondary"
                                :aria-label="t('SHARED.ANONYMIZATION.IP_ANON.ACTION.CANCEL_CONNECT')"
                                @click="cancelVpnConnectionAttempt(vpnConnection ? vpnConnection.profile : selectedProfile)"
                            >{{ t('SHARED.ANONYMIZATION.IP_ANON.ACTION.CANCEL_CONNECT') }}</button>
                        </div>
                    </div>

                    <div v-if="isVpnUp || isTorEnabled" class="anon-connected-row">
                        <span
                            class="anon-connected-label"
                            :title="isVpnUp || vpnConnecting || vpnIsDisconnecting
                                ? translateProfileName(getVpnProfileById(vpnStatus ? vpnStatus.profileId : undefined))
                                : undefined"
                        >
                            <img src="/img/icons/ic_check_circle.svg" class="content-ok" alt="" aria-hidden="true">
                            <span>{{ t('SHARED.ANONYMIZATION.IP_ANON.LABEL_CONNECTED') }}</span>
                        </span>
                        <button
                            v-if="isTorEnabled"
                            type="button"
                            class="eb-button eb-button-flat"
                            :disabled="!isTorEnabled"
                            :aria-label="t('SHARED.ANONYMIZATION.IP_ANON.ACTION.RENEW_ID')"
                            @click="getNewTorIdentity"
                        >{{ t('SHARED.ANONYMIZATION.IP_ANON.ACTION.RENEW_ID') }}</button>
                    </div>
                </div>

                <template v-if="cloakingAvailable">
                    <hr class="anon-divider">
                    <div class="anon-section">
                        <h4>{{ t('SHARED.ANONYMIZATION.CLOAKING.TITLE') }}</h4>
                        <div class="anon-controls">
                            <label class="anon-profile-select">
                                <span>{{ t('SHARED.ANONYMIZATION.CLOAKING.LABEL_CLOAKING_AGENT') }}</span>
                                <select
                                    v-model="selectedUserAgent"
                                    class="dashboard-select"
                                    @change="changeUserAgent(device)"
                                >
                                    <template v-for="agent in sortedUserAgents" :key="agent">
                                        <option v-if="agent !== 'Off'" :value="agent">{{ agent }}</option>
                                    </template>
                                    <option value="Off">{{ t('SHARED.ANONYMIZATION.CLOAKING.LABEL_CLOAKING_OFF') }}</option>
                                    <option value="Custom">{{ t('SHARED.ANONYMIZATION.CLOAKING.ACTION.CLOAKING_CUSTOM') }}</option>
                                </select>
                            </label>
                            <button
                                v-if="selectedUserAgent !== 'Off'"
                                type="button"
                                class="eb-button eb-button-flat"
                                :aria-label="t('SHARED.ANONYMIZATION.CLOAKING.ACTION.DISABLE_CLOAKING')"
                                @click="disableCloaking"
                            >{{ t('SHARED.ANONYMIZATION.CLOAKING.ACTION.DISABLE_CLOAKING') }}</button>
                        </div>
                        <div v-if="selectedUserAgent === 'Off'" class="visually-hidden-agent-options" aria-hidden="true">
                            <template v-for="agent in sortedUserAgents" :key="agent">
                                <img v-if="agent !== 'Off' && userAgentIcon(agent)" :src="userAgentIcon(agent)" alt="">
                            </template>
                        </div>
                        <div v-if="selectedUserAgent === 'Custom'" class="anon-custom-agent">
                            <label>
                                <span :class="{ 'content-error': !isCustomAgentValid(customUserAgent) }">
                                    {{ isCustomAgentValid(customUserAgent)
                                        ? t('SHARED.ANONYMIZATION.CLOAKING.LABEL_CLOAKING_NAME')
                                        : t('SHARED.ANONYMIZATION.CLOAKING.LABEL_CLOAKING_NAME_INVALID') }}
                                </span>
                                <input
                                    v-model="customUserAgent"
                                    name="customUserAgent"
                                    type="text"
                                    size="50"
                                    @change="updateCustomUserAgent(device)"
                                >
                            </label>
                        </div>
                        <div v-if="selectedUserAgent !== 'Off'" class="anon-cloaked-status">
                            <template v-if="device.sslEnabled && sslGloballyEnabled">
                                <img src="/img/icons/ic_check_circle.svg" class="content-ok" alt="" aria-hidden="true">
                                <span>{{ t('SHARED.ANONYMIZATION.CLOAKING.LABEL_CLOAKED') }}</span>
                            </template>
                            <template v-else>
                                <img src="/img/icons/ic_warning.svg" class="content-warn" alt="" aria-hidden="true">
                                <span>{{ t('SHARED.ANONYMIZATION.CLOAKING.LABEL_CLOAKED_NO_HTTPS') }}</span>
                            </template>
                        </div>
                    </div>
                </template>
            </div>
        </template>
        <template v-if="showPrivacyCheck" #actions>
            <button
                type="button"
                class="eb-button eb-button-flat"
                :aria-label="t('SHARED.ANONYMIZATION.IP_ANON.ACTION.TEST_CONNECTION')"
                :title="t('SHARED.ANONYMIZATION.TOOLTIP.ACTION.TEST_CONNECTION')"
                @click="goToTestPage"
            >{{ t('SHARED.ANONYMIZATION.IP_ANON.ACTION.TEST_CONNECTION') }}</button>
        </template>
    </DashboardCard>
</template>
