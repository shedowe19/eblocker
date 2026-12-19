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
import { computed, inject, onMounted, ref } from 'vue';
import { controlbarContextKey } from '../context';
import { useDropdown } from '../composables/useDropdown';
import { sortByPropertyName } from '../services/ArrayUtils';
import ControlbarButton from './ControlbarButton.vue';

interface UserAgentProfile {
    name: string;
    isMobile: boolean;
}

const ctx = inject(controlbarContextKey)!;
const t = ctx.i18n.t;

const { rootRef, isOpen, toggleSelect, closeDropdown } = useDropdown('CONTROLBAR.MENU.CLOAKING.MENU.LABEL');

const selectedUserAgent = ref('Off');
const userAgentList = ref<UserAgentProfile[]>([]);
const globalSslStatus = ref<boolean | undefined>(undefined);
const deviceSslEnabled = ref<boolean | undefined>(undefined);
const customUserAgentSpec = ref<string | undefined>(undefined);

const showSslWarning = computed(() => {
    if (globalSslStatus.value === undefined || deviceSslEnabled.value === undefined) {
        return true;
    }
    return !globalSslStatus.value || !deviceSslEnabled.value;
});

const displayedAgents = computed(() => userAgentList.value.filter((profile) => profile.name !== 'Off'));

const buttonLabel = computed(() => {
    if (selectedUserAgent.value === 'Off') {
        return t('CONTROLBAR.MENU.CLOAKING.LABEL');
    }
    return t(selectedUserAgent.value);
});

const buttonTooltip = computed(() => {
    if (selectedUserAgent.value === 'Off') {
        return t('CONTROLBAR.MENU.CLOAKING.TOOLTIP');
    }
    return t('CONTROLBAR.MENU.CLOAKING.TOOLTIP_CLOAKED', { param: selectedUserAgent.value });
});

function isActive(profile: string): boolean {
    return selectedUserAgent.value === profile;
}

function agentIcon(name: string): string {
    switch (name) {
        case 'Android':
            return '/img/icons/ic_phone_android_black.svg';
        case 'iPad':
            return '/img/icons/ic_tablet_mac_black.svg';
        case 'iPhone':
            return '/img/icons/ic_phone_iphone_black.svg';
        case 'Mac':
            return '/img/icons/ic_desktop_mac_black.svg';
        default:
            return '/img/icons/ic_desktop_windows_black.svg';
    }
}

function profileTooltip(name: string): string {
    const key = isActive(name)
        ? 'CONTROLBAR.MENU.CLOAKING.TOOLTIP_DEACTIVATE'
        : 'CONTROLBAR.MENU.CLOAKING.TOOLTIP_ACTIVATE';
    return t(key) + ' ' + t(name);
}

async function getUserAgentList(): Promise<void> {
    try {
        const response = await ctx.userAgent.getUserAgentList();
        if (Array.isArray(response.data)) {
            const profiles: UserAgentProfile[] = response.data.map((name) => ({
                name,
                isMobile: name === 'iPad' || name === 'iPhone' || name === 'Android'
            }));
            userAgentList.value = sortByPropertyName(profiles);
        }
    } catch (error) {
        // Error is logged by the service.
    }
}

async function getCloakedUserAgent(): Promise<void> {
    try {
        const response = await ctx.userAgent.getCloakedUserAgentForDevice();
        if (response.data && typeof response.data === 'object' && !Array.isArray(response.data)) {
            selectedUserAgent.value = response.data.agentName || 'Off';
            customUserAgentSpec.value = response.data.agentSpec;
        } else {
            ctx.logger.error('Received invalid data for cloaked user agent ', response);
        }
    } catch (error) {
        // Error is logged by the service.
    }
}

async function setUserAgent(userAgent: string): Promise<void> {
    if (isActive(userAgent) && userAgent === 'Off') {
        return;
    }
    const newAgent = isActive(userAgent) ? 'Off' : userAgent;
    try {
        await ctx.userAgent.setUserAgent(newAgent);
        selectedUserAgent.value = newAgent;
    } catch (error) {
        // Error is logged by the service.
    }
}

async function setCustomUserAgent(): Promise<void> {
    const promise = ctx.dialog.open<string>({
        kind: 'custom-user-agent',
        customUserAgentSpec: customUserAgentSpec.value
    });
    closeDropdown.now();
    try {
        const value = await promise;
        try {
            await ctx.userAgent.setUserAgent('Custom', value);
            selectedUserAgent.value = 'Custom';
        } catch (error) {
            // Error is logged by the service.
        }
    } catch (error) {
        ctx.logger.info('User canceled custom user agent dialog.');
    }
}

function selectUserAgent(userAgent: string): void {
    void setUserAgent(userAgent);
    toggleSelect();
}

onMounted(() => {
    ctx.ssl.getSslStatus().then((response) => {
        globalSslStatus.value = response.data ? response.data.globalSslStatus : undefined;
    }, () => undefined);
    ctx.device.getDevice().then((response) => {
        deviceSslEnabled.value = response.data ? response.data.sslEnabled : undefined;
    }, () => undefined);
    void getUserAgentList();
    void getCloakedUserAgent();
});

defineExpose({
    showSslWarning,
    setUserAgent,
    setCustomUserAgent,
    selectedUserAgent,
    userAgentList
});
</script>

<template>
    <div ref="rootRef" class="controlbar-dropdown-root">
        <ControlbarButton
            :label="buttonLabel"
            image-url="/img/icons/ic_devices_black.svg"
            :tooltip="buttonTooltip"
            :tooltip-disabled="isOpen"
            has-popup
            :expanded="isOpen"
            @click="toggleSelect"
        />

        <div v-show="isOpen" class="controlbar-dropdown-menu cloaking-menu" role="menu">
            <div v-if="showSslWarning" class="cloaking-ssl-warning" :title="t('CONTROLBAR.MENU.CLOAKING.TOOLTIP_ALERT_NO_HTTPS')">
                <img
                    class="cloaking-warning-icon"
                    src="/img/icons/ic_warning.svg"
                    alt=""
                    aria-hidden="true"
                >
                <span>{{ t('CONTROLBAR.MENU.CLOAKING.ALERT_NO_HTTPS') }}</span>
            </div>

            <div class="controlbar-dropdown-header">
                <span>{{ t('CONTROLBAR.MENU.CLOAKING.MENU.LABEL') }}</span>
            </div>

            <div class="controlbar-dropdown-all-options cloaking-options">
                <div
                    v-for="profile in displayedAgents"
                    :key="profile.name"
                    class="controlbar-dropdown-option cloaking-option"
                    :title="profileTooltip(profile.name)"
                    @click="selectUserAgent(profile.name)"
                >
                    <span class="cloaking-check-cell">
                        <img
                            v-if="isActive(profile.name)"
                            class="cloaking-check"
                            src="/img/icons/ic_check_box_black.svg"
                            alt=""
                            aria-hidden="true"
                        >
                        <img
                            v-else
                            class="cloaking-check"
                            src="/img/icons/ic_check_box_outline_blank_black.svg"
                            alt=""
                            aria-hidden="true"
                        >
                    </span>
                    <span class="cloaking-icon-cell">
                        <img
                            class="cloaking-image"
                            :src="agentIcon(profile.name)"
                            alt=""
                            aria-hidden="true"
                        >
                    </span>
                    <span class="cloaking-label-cell">
                        <span class="truncate cloaking-label">{{ profile.name }}</span>
                    </span>
                </div>

                <div class="controlbar-divider cloaking-divider"></div>

                <div
                    class="controlbar-dropdown-option cloaking-option"
                    @click="selectUserAgent('Off')"
                >
                    <span class="cloaking-check-cell">
                        <img
                            v-if="selectedUserAgent === 'Off'"
                            class="cloaking-check"
                            src="/img/icons/ic_check_box_black.svg"
                            alt=""
                            aria-hidden="true"
                        >
                        <img
                            v-else
                            class="cloaking-check"
                            src="/img/icons/ic_check_box_outline_blank_black.svg"
                            alt=""
                            aria-hidden="true"
                        >
                    </span>
                    <span class="cloaking-label-cell">
                        <span>{{ t('CONTROLBAR.MENU.CLOAKING.MENU.DISABLE') }}</span>
                    </span>
                </div>

                <div class="controlbar-divider cloaking-divider"></div>

                <div
                    class="controlbar-dropdown-option cloaking-option"
                    @click="setCustomUserAgent"
                >
                    <span class="cloaking-check-cell">
                        <img
                            v-if="selectedUserAgent === 'Custom'"
                            class="cloaking-check"
                            src="/img/icons/ic_check_box_black.svg"
                            alt=""
                            aria-hidden="true"
                        >
                        <img
                            v-else
                            class="cloaking-check"
                            src="/img/icons/ic_check_box_outline_blank_black.svg"
                            alt=""
                            aria-hidden="true"
                        >
                    </span>
                    <span class="cloaking-icon-cell">
                        <img
                            class="cloaking-image icon-opacity"
                            src="/img/icons/ic_devices_other_black.svg"
                            alt=""
                            aria-hidden="true"
                        >
                    </span>
                    <span class="cloaking-label-cell">
                        <span>{{ t('CONTROLBAR.MENU.CLOAKING.MENU.ACTION.CUSTOM') }}</span>
                    </span>
                </div>
            </div>
        </div>
    </div>
</template>
