<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import { getIdFromParam } from '../../router';
import { calculateAge } from '../../services/utils';
import type { DeviceData, UserData, UserProfileData } from '../../types';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const allUsers = ref<UserData[]>([]);
const users = ref<UserData[]>([]);
const profiles = ref<UserProfileData[]>([]);
const devices = ref<DeviceData[]>([]);
const loading = ref(false);
const searchTerm = ref('');
const editMode = ref(false);
const dnsEnabled = ref(false);
const sslEnabled = ref(false);
const showSslDnsWarningMessage = ref(false);
const unresolvedAssignmentCount = ref(0);

const filteredUsers = computed(() => {
    const term = searchTerm.value.trim().toLowerCase();
    if (!term) {
        return users.value;
    }
    return users.value.filter((user) => String(user.name || '').toLowerCase().includes(term));
});

function isDeletable(user: UserData): boolean {
    return !user.system && user.nameKey !== 'SHARED.USER.NAME.STANDARD_USER';
}

function getUserAge(birthday: unknown): number | undefined {
    return calculateAge(typeof birthday === 'number' ? birthday : undefined);
}

function getFilterlistsForProfile(user: UserData): UserProfileData | undefined {
    return profiles.value.find((profile) => profile.id === user.associatedProfileId);
}

function updateUserFlags(): void {
    const profileById: Record<string, UserProfileData> = {};
    profiles.value.forEach((profile) => {
        if (profile.id !== undefined) {
            profileById[String(profile.id)] = profile;
        }
    });
    ctx.users.processUserDeviceAssociations(users.value, devices.value);
    users.value.forEach((user) => {
        const profile = user.associatedProfileId !== undefined ? profileById[String(user.associatedProfileId)] : undefined;
        user.profileUnresolved = profile === undefined;
        if (profile) {
            user.hasTimeRestrictions = profile.controlmodeMaxUsage || profile.controlmodeTime ? 1 : 0;
            user.hasContentRestrictions = profile.controlmodeUrls ? 1 : 0;
            const profileHasUrlRestrictions = profile.controlmodeUrls === true;
            const noSslDevices = (user.assignedToDevices || []).concat(user.operatingDevices || [])
                .some((device) => device.sslEnabled === false);
            user.showSslDnsWarningMessage = !dnsEnabled.value && profileHasUrlRestrictions && noSslDevices;
        } else {
            user.hasTimeRestrictions = 0;
            user.hasContentRestrictions = 0;
            user.showSslDnsWarningMessage = false;
        }
        user.numDevices = (user.assignedToDevices || []).length;
    });
    const knownUserIds = new Set(allUsers.value.map((user) => user.id));
    unresolvedAssignmentCount.value = devices.value.filter((device) => !device.isEblocker && !device.isGateway && (
        (device.assignedUser !== undefined && !knownUserIds.has(device.assignedUser)) ||
        (device.operatingUser !== undefined && !knownUserIds.has(device.operatingUser))
    )).length;
    showSslDnsWarningMessage.value = !dnsEnabled.value && !sslEnabled.value;
}

async function getAll(reload: boolean = false): Promise<void> {
    loading.value = true;
    try {
        const [userResponse, deviceResponse] = await Promise.all([
            ctx.users.getAll(reload),
            ctx.device.getAll(reload)
        ]);
        allUsers.value = userResponse.data;
        devices.value = deviceResponse.data;
        users.value = userResponse.data.filter((user) => !user.system || user.nameKey === 'SHARED.USER.NAME.STANDARD_USER');
        updateUserFlags();
    } catch (e) {
        ctx.logger.error('Could not load users', e);
    } finally {
        loading.value = false;
    }
}

function goToUser(user: UserData): void {
    if (!user) {
        return;
    }
    ctx.router.goToState('userdetails', {
        entry: user,
        getTableData: () => filteredUsers.value,
        getAssignedProfile: (target: UserData) => getFilterlistsForProfile(target) || {}
    });
}

function openUser(user: UserData): void {
    if (editMode.value) {
        return;
    }
    goToUser(user);
}

function addNewUser(): void {
    const user = ctx.users.getEmptyUser();
    ctx.dialogService.openUserAdd(user).then((newUser: UserData) => {
        ctx.profiles.getAll(true).then((response) => {
            profiles.value = response.data;
        }).catch(() => undefined).finally(() => {
            getAll(false).then(() => {
                const created = users.value.find((entry) => entry.id === newUser.id);
                if (created) {
                    goToUser(created);
                }
            });
        });
    }).catch(() => undefined);
}

function toggleEditMode(): void {
    editMode.value = !editMode.value;
    if (!editMode.value) {
        users.value.forEach((user) => {
            user._checked = false;
        });
    }
}

const selectedDeletable = computed(() => filteredUsers.value.filter((user) => user._checked && isDeletable(user)));

async function deleteSelected(): Promise<void> {
    const selected = selectedDeletable.value;
    if (selected.length === 0) {
        return;
    }
    const devicesInUse = ctx.device.getDevicesAssignedOrOperatedByUser(selected, devices.value);
    if (devicesInUse.length > 0) {
        try {
            await ctx.dialogService.confirm({
                titleKey: 'ADMINCONSOLE.DIALOG.DELETE_ASSIGNED_USER_CONFIRM.TITLE',
                textKey: 'ADMINCONSOLE.DIALOG.DELETE_ASSIGNED_USER_CONFIRM.TEXT',
                okKey: 'ADMINCONSOLE.DIALOG.DELETE_ASSIGNED_USER_CONFIRM.ACTION.OK',
                cancelKey: 'ADMINCONSOLE.DIALOG.DELETE_ASSIGNED_USER_CONFIRM.ACTION.CANCEL',
                danger: true
            });
        } catch (e) {
            return;
        }
    }
    try {
        await ctx.dialogService.confirm({
            titleKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_USERS_CONFIRM.TITLE',
            textKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_USERS_CONFIRM.TEXT',
            okKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_USERS_CONFIRM.ACTION.OK',
            cancelKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_USERS_CONFIRM.ACTION.CANCEL',
            danger: true
        });
    } catch (e) {
        return;
    }
    if (devicesInUse.length > 0) {
        try {
            await ctx.device.reassignDefaultUserToDevices(selected, devicesInUse);
        } catch (e) {
            ctx.notifications.error('ADMINCONSOLE.USER_SERVICE.ERROR.DELETE_USER', e);
            await getAll(true);
            return;
        }
    }
    const userIds = selected.map((user) => user.id);
    const success = await ctx.users.deleteAllUsers(userIds);
    if (success) {
        const profileIds = selected.map((user) => user.associatedProfileId).filter((id): id is number => id !== undefined);
        await ctx.profiles.deleteAllProfiles(profileIds).catch(() => undefined);
    }
    await getAll(true);
}

onMounted(async () => {
    try {
        const [profileResponse] = await Promise.all([
            ctx.profiles.getAll(true),
            ctx.device.getAll(true)
        ]);
        profiles.value = profileResponse.data;
    } catch (e) {
        // handled by services
    }
    ctx.dns.loadDnsStatus().then((response) => {
        dnsEnabled.value = response.data === true;
    }).catch(() => undefined);
    ctx.ssl.getStatus().then((response) => {
        sslEnabled.value = response.data === true;
    }).catch(() => undefined);
    await getAll(false);
    const id = getIdFromParam(ctx.router.current.value.params);
    if (id !== undefined) {
        const entry = users.value.find((user) => String(user.id) === String(id));
        if (entry) {
            goToUser(entry);
        }
    }
});
</script>

<template>
    <div class="settings-child-view">
        <HelpIcon template="app/components/parentalControl/users/help-user.template.html" />
        <div v-if="showSslDnsWarningMessage" class="settings-warning-banner">
            <img src="/img/icons/ic_warning.svg" alt="" aria-hidden="true">
            <span>{{ i18n.t('ADMINCONSOLE.USERS.EXPLANATION_ACTIVATE_SSL_GLOBAL') }}</span>
        </div>
        <div v-if="unresolvedAssignmentCount > 0" class="settings-warning-banner" role="status">
            <img src="/img/icons/ic_warning.svg" alt="" aria-hidden="true">
            <span>{{ i18n.t('ADMINCONSOLE.USERS.UNRESOLVED_ASSIGNMENTS', { num: unresolvedAssignmentCount }) }}</span>
        </div>
        <div class="settings-action-bar">
            <div class="settings-action-bar-left">
                <button v-if="!editMode" type="button" class="eb-button eb-button-primary" @click="addNewUser">
                    {{ i18n.t('ADMINCONSOLE.USERS.ACTION.ADD_USER') }}
                </button>
                <button v-else type="button" class="eb-button eb-button-danger-outline" :disabled="selectedDeletable.length === 0" @click="deleteSelected">
                    {{ i18n.t('ADMINCONSOLE.USERS.ACTION.REMOVE') }}
                </button>
                <span v-if="loading" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
            </div>
            <div class="settings-action-bar-search">
                <label class="sr-only" for="user-search">{{ i18n.t('ADMINCONSOLE.TABLE.SEARCH_LABEL') }}</label>
                <input id="user-search" v-model="searchTerm" class="settings-input settings-input-search" type="search"
                       :placeholder="i18n.t('ADMINCONSOLE.TABLE.SEARCH_LABEL')">
            </div>
            <button type="button" class="eb-button eb-button-flat" @click="toggleEditMode">
                {{ i18n.t(editMode ? 'ADMINCONSOLE.TABLE.ACTION.CANCEL' : 'ADMINCONSOLE.TABLE.ACTION.EDIT') }}
            </button>
        </div>
        <div class="settings-table-scroll">
            <table class="settings-table">
                <thead>
                    <tr>
                        <th v-if="editMode" class="settings-col-check"></th>
                        <th aria-hidden="true"><img src="/img/icons/ic_person_black.svg" alt="" class="settings-table-header-icon"></th>
                        <th>{{ i18n.t('ADMINCONSOLE.USERS.TABLE.COLUMN.NAME') }}</th>
                        <th class="hide-sm">{{ i18n.t('ADMINCONSOLE.USERS.TABLE.COLUMN.ONLINE_STATUS') }}</th>
                        <th class="hide-sm">{{ i18n.t('ADMINCONSOLE.USERS.TABLE.COLUMN.DEVICES') }}</th>
                        <th>{{ i18n.t('ADMINCONSOLE.USERS.TABLE.COLUMN.CONTENT_RESTRICTIONS') }}</th>
                        <th>{{ i18n.t('ADMINCONSOLE.USERS.TABLE.COLUMN.TIME_RESTRICTIONS') }}</th>
                    </tr>
                </thead>
                <tbody>
                    <tr v-if="filteredUsers.length === 0 && !loading">
                        <td :colspan="editMode ? 7 : 6" class="settings-empty">{{ i18n.t('ADMINCONSOLE.TABLE.EMPTY') }}</td>
                    </tr>
                    <tr v-for="user in filteredUsers" :key="String(user.id)" class="settings-clickable-row" @click="openUser(user)">
                        <td v-if="editMode" class="settings-col-check" @click.stop>
                            <input v-model="user._checked" type="checkbox" :disabled="!isDeletable(user)" :aria-label="user.name">
                        </td>
                        <td>
                            <img v-if="user.userRole === 'CHILD'" src="/img/icons/icons8-teddy-bear.svg" alt="" aria-hidden="true" class="settings-table-icon"
                                 :class="{ 'settings-icon-orange': (user.assignedToDevices || []).length > 0 }">
                            <img v-else-if="user.userRole === 'PARENT' && user.nameKey !== 'SHARED.USER.NAME.STANDARD_USER'" src="/img/icons/baseline-supervisor_account.svg" alt="" aria-hidden="true" class="settings-table-icon"
                                 :class="{ 'settings-icon-orange': (user.assignedToDevices || []).length > 0 }">
                            <img v-else-if="user.nameKey === 'SHARED.USER.NAME.STANDARD_USER'" src="/img/icons/ic_devices_black.svg" alt="" aria-hidden="true" class="settings-table-icon"
                                 :class="{ 'settings-icon-orange': (user.assignedToDevices || []).length > 0 }">
                            <img v-else src="/img/icons/ic_person_black.svg" alt="" aria-hidden="true" class="settings-table-icon"
                                 :class="{ 'settings-icon-orange': (user.assignedToDevices || []).length > 0 }">
                        </td>
                        <td>
                            <strong>{{ i18n.t(user.name || '') }}</strong>
                            <span v-if="user.userRole === 'CHILD' && user.birthday"> ({{ getUserAge(user.birthday) }}{{ i18n.t('ADMINCONSOLE.USERS.TABLE.BODY.YEAR_LABEL') }})</span>
                            <img v-if="user.userRole === 'CHILD' && !user.birthday" src="/img/icons/ic_warning.svg" alt="" aria-hidden="true"
                                 class="settings-table-icon settings-status-warn" :title="i18n.t('ADMINCONSOLE.USERS.TABLE.BODY.NO_BIRTHDAY')">
                        </td>
                        <td class="hide-sm">
                            <span class="online-dot" :class="user.isOnline === 1 ? 'online' : (user.assignedToDevices || []).length > 0 ? 'offline' : 'unavailable'"></span>
                        </td>
                        <td class="hide-sm" :title="(user.assignedToDevices || []).map(d => d.displayName).join('\n')">
                            <span v-if="(user.assignedToDevices || []).length > 0">{{ (user.assignedToDevices || []).length }}</span>
                            <span v-else>{{ i18n.t('ADMINCONSOLE.USERS.TABLE.BODY.OPERATING_NONE') }}</span>
                        </td>
                        <td :title="user.profileUnresolved ? i18n.t('ADMINCONSOLE.USERS.TABLE.BODY.UNRESOLVED_PROFILE_TITLE') : undefined">
                            {{ i18n.t(user.profileUnresolved ? 'ADMINCONSOLE.USERS.TABLE.BODY.UNRESOLVED' : (user.hasContentRestrictions ? 'ADMINCONSOLE.USERS.TABLE.BODY.YES' : 'ADMINCONSOLE.USERS.TABLE.BODY.NO')) }}
                        </td>
                        <td :title="user.profileUnresolved ? i18n.t('ADMINCONSOLE.USERS.TABLE.BODY.UNRESOLVED_PROFILE_TITLE') : undefined">
                            {{ i18n.t(user.profileUnresolved ? 'ADMINCONSOLE.USERS.TABLE.BODY.UNRESOLVED' : (user.hasTimeRestrictions ? 'ADMINCONSOLE.USERS.TABLE.BODY.YES' : 'ADMINCONSOLE.USERS.TABLE.BODY.NO')) }}
                        </td>
                    </tr>
                </tbody>
            </table>
        </div>
    </div>
</template>
