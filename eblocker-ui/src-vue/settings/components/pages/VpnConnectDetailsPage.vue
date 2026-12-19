<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, reactive, ref } from 'vue';
import { settingsContextKey } from '../../context';
import type { VpnProfile } from '../../types';
import HelpInline from '../HelpInline.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const profile = reactive<VpnProfile>({ loginCredentials: {} });
const connected = ref(false);
let statusInterval: ReturnType<typeof setInterval> | undefined;

const username = computed(() => profile.loginCredentials ? profile.loginCredentials.username || '' : '');
const passwordSet = computed(() => profile.loginCredentials && profile.loginCredentials.password
    ? '********' : '');
const keepAliveTarget = computed(() => profile.keepAlivePingTarget || '');

function goBack(): void {
    ctx.router.goToState('vpnconnect');
}

function updateProfile(): Promise<void> {
    return ctx.vpn.updateProfile(profile).then(() => undefined).catch((error) => {
        ctx.notifications.error('ADMINCONSOLE.DIALOG.UPDATE_CUSTOM_BLOCKER_LIST.ERROR.SERVER_ERROR', error);
    });
}

function editField(labelKey: string, value: string, okAction: (value: string) => Promise<void>, options: { isPassword?: boolean; minLength?: number } = {}): void {
    ctx.dialogService.edit({
        labelKey,
        value: options.isPassword ? '' : value,
        isPassword: options.isPassword,
        minLength: options.minLength,
        okAction
    }).catch(() => undefined);
}

function editName(): void {
    editField('ADMINCONSOLE.VPN_CONNECT.DETAILS.LABEL_NAME', profile.name || '', async (value) => {
        profile.name = value;
        await updateProfile();
    }, { minLength: 1 });
}

function editDescription(): void {
    editField('ADMINCONSOLE.VPN_CONNECT.DETAILS.LABEL_DESCRIPTION', profile.description || '', async (value) => {
        profile.description = value;
        await updateProfile();
    });
}

function editUsername(): void {
    editField('ADMINCONSOLE.VPN_CONNECT.DETAILS.LABEL_USERNAME', username.value, async (value) => {
        profile.loginCredentials = profile.loginCredentials || {};
        profile.loginCredentials.username = value;
        await updateProfile();
    });
}

function editPassword(): void {
    editField('ADMINCONSOLE.VPN_CONNECT.DETAILS.LABEL_PASSWORD', '', async (value) => {
        profile.loginCredentials = profile.loginCredentials || {};
        profile.loginCredentials.password = value;
        await updateProfile();
    }, { isPassword: true });
}

function editPingTarget(): void {
    editField('ADMINCONSOLE.VPN_CONNECT.DETAILS.KEEP_ALIVE.TARGET', profile.keepAlivePingTarget || '', async (value) => {
        profile.keepAlivePingTarget = value;
        await updateProfile();
    }, { minLength: 1 });
}

function updateKeepAliveMode(): void {
    updateProfile();
}

function getVpnStatus(): void {
    ctx.vpn.getVpnStatus(profile).then((response) => {
        connected.value = response.data ? response.data.active === true : false;
    }).catch(() => undefined);
}

function startVpnStatusInterval(): void {
    if (statusInterval === undefined) {
        getVpnStatus();
        statusInterval = setInterval(getVpnStatus, 2000);
    }
}

function stopVpnStatusInterval(): void {
    if (statusInterval !== undefined) {
        clearInterval(statusInterval);
        statusInterval = undefined;
    }
}

function testConnection(): void {
    stopVpnStatusInterval();
    ctx.dialogService.openVpnTest(JSON.parse(JSON.stringify(profile))).finally(() => {
        startVpnStatusInterval();
    });
}

async function editProfile(): Promise<void> {
    try {
        const [profileResponse, configResponse] = await Promise.all([
            ctx.vpn.getProfile(profile),
            ctx.vpn.getProfileConfig(profile)
        ]);
        const updated = await ctx.dialogService.openVpnEdit(
            { step: 0, profile: profileResponse.data, requiredFileError: {} },
            false,
            profileResponse.data,
            configResponse.data
        );
        if (updated) {
            Object.assign(profile, updated);
        }
    } catch (e) {
        // cancelled
    }
}

onMounted(() => {
    const param = ctx.router.current.value.params.param as Record<string, any> | undefined;
    if (!param || !param.entry || typeof param.entry !== 'object') {
        goBack();
        return;
    }
    Object.assign(profile, JSON.parse(JSON.stringify(param.entry)));
    if (!profile.loginCredentials) {
        profile.loginCredentials = {};
    }
    startVpnStatusInterval();
});

onBeforeUnmount(stopVpnStatusInterval);
</script>

<template>
    <div class="settings-child-view settings-vpn-details">
        <button type="button" class="eb-button eb-button-flat" @click="goBack">
            &larr; {{ i18n.t('ADMINCONSOLE.DETAILS_VIEW.NAV_BACK') }}
        </button>
        <div class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.VPN_CONNECT.DETAILS.HEADING') }}</h3>
            <div class="settings-definition-grid">
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.VPN_CONNECT.DETAILS.LABEL_NAME') }}</span>
                    <span class="settings-value">
                        {{ profile.name }}
                        <button type="button" class="settings-icon-button" :aria-label="i18n.t('SHARED.LABEL_CONTAINER.EDIT_TOOLTIP')" @click="editName">
                            <img src="/img/icons/ic_edit_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                        </button>
                    </span>
                </div>
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.VPN_CONNECT.DETAILS.LABEL_DESCRIPTION') }}</span>
                    <span class="settings-value">
                        {{ profile.description }}
                        <button type="button" class="settings-icon-button" :aria-label="i18n.t('SHARED.LABEL_CONTAINER.EDIT_TOOLTIP')" @click="editDescription">
                            <img src="/img/icons/ic_edit_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                        </button>
                    </span>
                </div>
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.VPN_CONNECT.DETAILS.LABEL_CONFIG_VERSION') }}</span>
                    <span class="settings-value">{{ profile.configurationFileVersion }}</span>
                </div>
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.VPN_CONNECT.DETAILS.LABEL_USERNAME') }}</span>
                    <span class="settings-value">
                        {{ username }}
                        <button type="button" class="settings-icon-button" :aria-label="i18n.t('SHARED.LABEL_CONTAINER.EDIT_TOOLTIP')" @click="editUsername">
                            <img src="/img/icons/ic_edit_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                        </button>
                    </span>
                </div>
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.VPN_CONNECT.DETAILS.LABEL_PASSWORD') }}</span>
                    <span class="settings-value">
                        {{ passwordSet }}
                        <button type="button" class="settings-icon-button" :aria-label="i18n.t('SHARED.LABEL_CONTAINER.EDIT_TOOLTIP')" @click="editPassword">
                            <img src="/img/icons/ic_edit_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                        </button>
                    </span>
                </div>
            </div>
        </div>
        <div class="config-frame">
            <div class="settings-config-header">
                <h3>{{ i18n.t('ADMINCONSOLE.VPN_CONNECT.DETAILS.KEEP_ALIVE.HEADING') }}</h3>
                <HelpInline template="app/components/ipAnon/vpn/help-keep-alive.template.html" />
            </div>
            <div class="settings-field">
                <label class="settings-radio">
                    <input v-model="profile.keepAliveMode" type="radio" value="DISABLED" @change="updateKeepAliveMode">
                    <span>{{ i18n.t('ADMINCONSOLE.VPN_CONNECT.DETAILS.KEEP_ALIVE.OPTIONS.DISABLED') }}</span>
                </label>
                <label class="settings-radio">
                    <input v-model="profile.keepAliveMode" type="radio" value="OPENVPN_REMOTE" @change="updateKeepAliveMode">
                    <span>{{ i18n.t('ADMINCONSOLE.VPN_CONNECT.DETAILS.KEEP_ALIVE.OPTIONS.OPENVPN_REMOTE') }}</span>
                </label>
                <label class="settings-radio">
                    <input v-model="profile.keepAliveMode" type="radio" value="EBLOCKER" @change="updateKeepAliveMode">
                    <span>{{ i18n.t('ADMINCONSOLE.VPN_CONNECT.DETAILS.KEEP_ALIVE.OPTIONS.EBLOCKER') }}</span>
                </label>
                <label class="settings-radio">
                    <input v-model="profile.keepAliveMode" type="radio" value="CUSTOM" @change="updateKeepAliveMode">
                    <span>{{ i18n.t('ADMINCONSOLE.VPN_CONNECT.DETAILS.KEEP_ALIVE.OPTIONS.CUSTOM') }}</span>
                </label>
            </div>
            <div v-if="profile.keepAliveMode !== 'DISABLED'" class="settings-label-value">
                <span class="settings-label">{{ i18n.t('ADMINCONSOLE.VPN_CONNECT.DETAILS.KEEP_ALIVE.TARGET') }}</span>
                <span class="settings-value">
                    {{ keepAliveTarget }}
                    <button v-if="profile.keepAliveMode === 'CUSTOM'" type="button" class="settings-icon-button" :aria-label="i18n.t('SHARED.LABEL_CONTAINER.EDIT_TOOLTIP')" @click="editPingTarget">
                        <img src="/img/icons/ic_edit_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                    </button>
                </span>
            </div>
        </div>
        <div class="config-frame">
            <label class="settings-switch-row">
                <input v-model="profile.enabled" type="checkbox" @change="updateProfile">
                <span>{{ i18n.t('ADMINCONSOLE.VPN_CONNECT.DETAILS.LABEL_ENABLED') }}</span>
            </label>
            <label class="settings-switch-row">
                <input v-model="profile.nameServersEnabled" type="checkbox" @change="updateProfile">
                <span>{{ i18n.t('ADMINCONSOLE.VPN_CONNECT.DETAILS.LABEL_NAME_SERVER_ENABLED') }}</span>
            </label>
        </div>
        <div class="config-frame">
            <p v-if="connected" class="settings-italic">{{ i18n.t('ADMINCONSOLE.VPN_CONNECT.DETAILS.TEXT_EXISTING_CONNECTIONS') }}</p>
            <div class="settings-inline-actions">
                <button type="button" class="eb-button eb-button-secondary" @click="editProfile">
                    {{ i18n.t('ADMINCONSOLE.VPN_CONNECT.DETAILS.ACTION.REOPEN_WIZARD') }}
                </button>
                <button type="button" class="eb-button eb-button-secondary" :disabled="connected" @click="testConnection">
                    {{ i18n.t('ADMINCONSOLE.VPN_CONNECT.DETAILS.ACTION.CONNECTION_TEST') }}
                </button>
            </div>
        </div>
    </div>
</template>
