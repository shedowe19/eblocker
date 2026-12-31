<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, reactive, ref } from 'vue';
import { settingsContextKey } from '../../context';
import {
    calculateAge,
    formatDuration,
    getContingentDayTranslationKey,
    getContingentDisplayTime
} from '../../services/utils';
import { sortContingents } from '../../services/parentalControl';
import type { AccessContingent, DeviceData, UserData, UserProfileData, UsageByDay } from '../../types';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

const user = reactive<UserData>({});
const assignedProfile = reactive<UserProfileData>({});
const tableUserData = ref<UserData[]>([]);
const devices = ref<DeviceData[]>([]);
const allUsers = ref<UserData[]>([]);
const tableDataDevices = ref<DeviceData[]>([]);
const filteredTableData = ref<DeviceData[]>([]);
const unassignedDevices = ref<DeviceData[]>([]);
const editMode = ref(false);
const searchTerm = ref('');
const loading = ref(false);
const dnsEnabled = ref(false);
const sslEnabled = ref(false);
const showSslDnsWarningMessage = ref(false);
const showSetBirthdayHint = ref(false);
const showAddDevicesHint = ref(false);
const showSSLWarning = ref(false);
const showCheckParentalControlHint = ref(false);
const profileUnresolved = ref(false);
let lastSavedProfile: UserProfileData = {};
const bonusTime = ref<{ bonusMinutes?: number } | null>(null);
const hasBonusTime = ref(false);
const blacklists = ref<Array<Record<string, any>>>([]);
const whitelists = ref<Array<Record<string, any>>>([]);
const filterlistMap = reactive<Record<string, Record<string, any>>>({});
let getAssignedProfileFn: ((user: UserData) => UserProfileData) | undefined;

const deviceTableData = computed(() => filteredTableData.value);
const selectedDeletable = computed(() => filteredTableData.value.filter((device) => device._checked));
const combinedFilterlists = computed(() => Object.values(filterlistMap));

function isStandardUser(target: UserData = user): boolean {
    return target.nameKey === 'SHARED.USER.NAME.STANDARD_USER';
}

function isParentalControlActivated(profile: UserProfileData): boolean {
    return profile.controlmodeMaxUsage === true || profile.controlmodeTime === true || profile.controlmodeUrls === true;
}

function isShowAddDeviceHint(target: UserData, profile: UserProfileData): boolean {
    return (target.userRole === 'CHILD' || isParentalControlActivated(profile)) &&
        (target.assignedToDevices || []).length === 0;
}

function getTodaysBonusTime(profile: UserProfileData): void {
    bonusTime.value = ctx.profiles.getBonusTimeForToday(profile);
    hasBonusTime.value = !!bonusTime.value && bonusTime.value.bonusMinutes !== undefined;
}

function isToday(usage: UsageByDay): boolean {
    return usage.index === new Date(Date.now()).getDay();
}

function goToDevices(): void {
    ctx.router.goToState('devices');
}

function goBack(): void {
    ctx.router.goToState('users');
}

function getActivatedFilterlists(profile: UserProfileData): Array<Record<string, any>> {
    const ids = profile.internetAccessRestrictionMode === 1 ? profile.inaccessibleSitesPackages || [] : profile.accessibleSitesPackages || [];
    return ids.map((id) => filterlistMap[String(id)]).filter((item) => item !== undefined);
}

function getActivatedExceptionFilterlists(profile: UserProfileData): Array<Record<string, any>> {
    const ids = profile.internetAccessRestrictionMode === 1 ? profile.accessibleSitesPackages || [] : profile.inaccessibleSitesPackages || [];
    return ids.map((id) => filterlistMap[String(id)]).filter((item) => item !== undefined);
}

function hasActivatedExceptionFilterLists(profile: UserProfileData): boolean {
    const ids = profile.internetAccessRestrictionMode === 1 ? profile.accessibleSitesPackages || [] : profile.inaccessibleSitesPackages || [];
    return ids.length > 0;
}

function sortedContingents(profile: UserProfileData): AccessContingent[] {
    return sortContingents(profile.internetAccessContingents || []);
}

function formatContingentTime(minutes: number): string {
    return getContingentDisplayTime(minutes, i18n.locale.value);
}

function getContingentDay(contingent: AccessContingent): string {
    return i18n.t(getContingentDayTranslationKey(contingent.onDay));
}

/* ***** profile loading and persistence ***** */
function updateUserDashboard(): Promise<unknown> {
    if (user.nameKey === 'SHARED.USER.NAME.STANDARD_USER') {
        return ctx.users.updateDashboardViewOfAllDefaultSystemUsers();
    }
    return ctx.users.updateUserDashboardView(user.id);
}

function cloneProfile(profile: UserProfileData): UserProfileData {
    return JSON.parse(JSON.stringify(profile || {}));
}

function restoreSavedProfile(): void {
    Object.keys(assignedProfile).forEach((key) => delete (assignedProfile as Record<string, unknown>)[key]);
    Object.assign(assignedProfile, cloneProfile(lastSavedProfile));
    if (!Array.isArray(assignedProfile.internetAccessContingents)) {
        assignedProfile.internetAccessContingents = [];
    }
    if (!assignedProfile.normalizedMaxUsageTimeByDay) {
        assignedProfile.normalizedMaxUsageTimeByDay = ctx.profiles.normalizeMaxUsageTimeByDay(assignedProfile);
    }
    showAddDevicesHint.value = isShowAddDeviceHint(user, assignedProfile);
    showSSLWarning.value = user.showSslDnsWarningMessage === true;
}

function afterSaveProfile(profile: UserProfileData): void {
    ctx.users.processUserDeviceAssociations(tableUserData.value, devices.value);
    user.showSslDnsWarningMessage = !dnsEnabled.value && profile.controlmodeUrls === true &&
        (user.assignedToDevices || []).concat(user.operatingDevices || []).some((device) => device.sslEnabled === false);
    showSSLWarning.value = user.showSslDnsWarningMessage === true;
    showAddDevicesHint.value = isShowAddDeviceHint(user, profile);
    updateUserDashboard().catch(() => undefined);
}

function doSaveProfile(profile: UserProfileData): Promise<void> {
    profile.internetAccessContingents = sortContingents(profile.internetAccessContingents || []);
    showAddDevicesHint.value = isShowAddDeviceHint(user, profile);
    return ctx.profiles.saveProfile(profile).then((saved) => {
        if (saved) {
            Object.assign(assignedProfile, saved);
        }
        afterSaveProfile(assignedProfile);
        lastSavedProfile = cloneProfile(assignedProfile);
    }).catch((error) => {
        ctx.notifications.error('ADMINCONSOLE.USER_SERVICE.ERROR.SAVE_USER', error);
        restoreSavedProfile();
    });
}

/* ***** devices ***** */
function refreshValues(target: UserData, deviceList: DeviceData[]): void {
    deviceList.forEach((device) => {
        device.isOnlineSortable = device.isOnline ? 1 : 0;
        ctx.device.setDisplayValues(device);
    });
    editMode.value = false;
    const resolvedProfile = getAssignedProfileFn ? getAssignedProfileFn(target) : undefined;
    profileUnresolved.value = !resolvedProfile || resolvedProfile.id === undefined;
    const profile = resolvedProfile || ({} as UserProfileData);
    Object.keys(assignedProfile).forEach((key) => delete (assignedProfile as Record<string, unknown>)[key]);
    Object.assign(assignedProfile, JSON.parse(JSON.stringify(profile || {})));
    if (!assignedProfile.normalizedMaxUsageTimeByDay) {
        assignedProfile.normalizedMaxUsageTimeByDay = ctx.profiles.normalizeMaxUsageTimeByDay(assignedProfile);
    }
    if (!Array.isArray(assignedProfile.internetAccessContingents)) {
        assignedProfile.internetAccessContingents = [];
    }
    getTodaysBonusTime(assignedProfile);
    assignedProfile.internetAccessContingents = sortContingents(assignedProfile.internetAccessContingents);
    showSetBirthdayHint.value = target.birthday === undefined && target.userRole === 'CHILD';
    showAddDevicesHint.value = isShowAddDeviceHint(target, assignedProfile);
    showSSLWarning.value = target.showSslDnsWarningMessage === true;
    showCheckParentalControlHint.value = target.userRole === 'CHILD' &&
        isParentalControlActivated(assignedProfile) && !assignedProfile.parentalControlSettingValidated;
    if (showCheckParentalControlHint.value && !profileUnresolved.value) {
        assignedProfile.parentalControlSettingValidated = true;
        doSaveProfile(assignedProfile);
    }
    lastSavedProfile = cloneProfile(assignedProfile);
    tableDataDevices.value = JSON.parse(JSON.stringify(user.assignedToDevices || []));
    filteredTableData.value = JSON.parse(JSON.stringify(user.assignedToDevices || []));
    if (isStandardUser(target)) {
        unassignedDevices.value = deviceList.filter((device) =>
            !device.isEblocker && !device.isGateway && device.assignedUser !== device.defaultSystemUser);
    } else {
        unassignedDevices.value = deviceList.filter((device) =>
            !device.isEblocker && !device.isGateway && device.assignedUser !== target.id);
    }
}

async function onChangePaginator(entry: UserData): Promise<void> {
    tableDataDevices.value = [];
    filteredTableData.value = [];
    try {
        const [userResponse, deviceResponse] = await Promise.all([
            ctx.users.getAll(false),
            ctx.device.getAll(false)
        ]);
        allUsers.value = userResponse.data;
        devices.value = deviceResponse.data;
        ctx.users.processUserDeviceAssociations(tableUserData.value, devices.value);
        const found = tableUserData.value.find((item) => item.id === entry.id);
        if (found) {
            Object.assign(user, found);
        }
        refreshValues(user, devices.value);
    } catch (e) {
        ctx.logger.error('Could not refresh user details', e);
    }
}

function toggleEditMode(): void {
    editMode.value = !editMode.value;
    if (!editMode.value) {
        filteredTableData.value.forEach((device) => {
            device._checked = false;
        });
    }
}

const filteredDevices = computed(() => {
    const term = searchTerm.value.trim().toLowerCase();
    if (!term) {
        return filteredTableData.value;
    }
    return filteredTableData.value.filter((device) =>
        [device.name, device.vendor, device.displayIpAddresses]
            .some((value) => String(value || '').toLowerCase().includes(term)));
});

function updateSslWarning(): void {
    const allSslEnabled = (list: DeviceData[]): boolean => list.every((device) => device.sslEnabled !== false);
    const profileHasUrlRestrictions = assignedProfile.controlmodeUrls === true;
    const sslDevices = allSslEnabled(user.assignedToDevices || []) && allSslEnabled(user.operatingDevices || []);
    user.showSslDnsWarningMessage = !dnsEnabled.value && profileHasUrlRestrictions && !sslDevices;
    showSSLWarning.value = user.showSslDnsWarningMessage === true;
}

function onChangeUser(next: UserData): Promise<void> {
    next.nameKey = 'PARENTAL_CONTROL_USER_NAME';
    return ctx.users.updateUser(next).then((saved) => {
        if (saved) {
            user.id = saved.id;
            user.system = saved.system;
            user.name = saved.name;
            user.associatedProfileId = saved.associatedProfileId;
            user.birthday = saved.birthday;
            user.userRole = saved.userRole;
            updateSslWarning();
        } else {
            ctx.notifications.info('ADMINCONSOLE.USERS.DETAILS.NOTIFICATION.ERROR_SAVE_USER');
        }
    }).catch(() => {
        ctx.notifications.info('ADMINCONSOLE.USERS.DETAILS.NOTIFICATION.ERROR_SAVE_USER');
    });
}

function editUserName(): void {
    if (user.system) {
        return;
    }
    ctx.dialogService.edit({
        titleKey: 'ADMINCONSOLE.DIALOG.EDIT_USERNAME.TITLE',
        labelKey: 'ADMINCONSOLE.DIALOG.EDIT_USERNAME.LABEL',
        value: user.name || '',
        maxLength: 16,
        minLength: 1,
        uniqueCheck: (value: string) => ctx.users.uniqueName(value, user.id)
    }).then((name) => {
        onChangeUser({ ...user, name });
    }).catch(() => undefined);
}

function editBirthday(): void {
    if (user.system) {
        return;
    }
    let value = '';
    if (typeof user.birthday === 'number') {
        const date = new Date(user.birthday);
        value = date.getFullYear() + '-' + String(date.getMonth() + 1).padStart(2, '0') + '-' + String(date.getDate()).padStart(2, '0');
    }
    ctx.dialogService.prompt({
        titleKey: 'ADMINCONSOLE.DIALOG.EDIT_BIRTHDAY.TITLE',
        labelKey: 'ADMINCONSOLE.DIALOG.EDIT_BIRTHDAY.LABEL',
        inputType: 'date',
        value
    }).then((result) => {
        if (result) {
            const parts = result.split('-').map((part) => parseInt(part, 10));
            onChangeUser({ ...user, birthday: new Date(parts[0], parts[1] - 1, parts[2]).getTime() });
        }
    }).catch(() => undefined);
}

function editUserRole(): void {
    if (user.system) {
        return;
    }
    ctx.dialogService.openUserRoleEdit(user).then((saved: UserData) => {
        Object.assign(user, saved);
        if (!user.birthday) {
            user.birthday = undefined;
        }
    }).catch(() => undefined);
}

function togglePin(): void {
    if (user.system) {
        return;
    }
    ctx.dialogService.openSetPin(user).then((response) => {
        if (response === 'PIN_RESET') {
            user.containsPin = false;
            ctx.notifications.info('ADMINCONSOLE.USERS.DETAILS.NOTIFICATION.PIN_RESET');
        } else {
            user.containsPin = true;
            ctx.notifications.info('ADMINCONSOLE.USERS.DETAILS.NOTIFICATION.PIN_SET');
        }
    }).catch((response) => {
        if (response === 'RESET_PIN') {
            ctx.dialogService.openPinResetConfirm(user).then(() => {
                user.containsPin = false;
                ctx.notifications.info('ADMINCONSOLE.USERS.DETAILS.NOTIFICATION.PIN_RESET');
            }).catch(() => undefined);
        }
    });
}

/* ***** device assignment ***** */
function addDeviceToUser(): void {
    ctx.dialogService.openUserAddDevice(user, unassignedDevices.value).then((checkedDevices: DeviceData[]) => {
        if (!checkedDevices || checkedDevices.length === 0) {
            return;
        }
        const alreadyAssigned = checkedDevices.filter((device) =>
            typeof device.assignedUser === 'number' && device.assignedUser !== device.defaultSystemUser);
        if (isStandardUser(user)) {
            void assignDevices(checkedDevices);
            return;
        }
        if (alreadyAssigned.length > 0) {
            let oldUserName = '';
            let devName = '';
            if (alreadyAssigned.length === 1) {
                const oldUser = tableUserData.value.find((item) => item.id === alreadyAssigned[0].assignedUser);
                oldUserName = oldUser && oldUser.name ? oldUser.name : '';
                devName = alreadyAssigned[0].name || alreadyAssigned[0].displayName || '';
            } else {
                devName = alreadyAssigned.map((device) => device.name || device.displayName || '').join(', ');
            }
            const singular = oldUserName !== '';
            ctx.dialogService.confirm({
                titleText: i18n.t(singular
                    ? 'ADMINCONSOLE.DIALOG.REASSIGN_DEVICES_CONFIRM.TITLE_SINGULAR'
                    : 'ADMINCONSOLE.DIALOG.REASSIGN_DEVICES_CONFIRM.TITLE'),
                textText: i18n.t(singular
                    ? 'ADMINCONSOLE.DIALOG.REASSIGN_DEVICES_CONFIRM.TEXT_SINGULAR'
                    : 'ADMINCONSOLE.DIALOG.REASSIGN_DEVICES_CONFIRM.TEXT', {
                    deviceString: devName,
                    oldUsername: i18n.t(oldUserName),
                    username: i18n.t(user.name || '')
                }),
                okKey: 'ADMINCONSOLE.DIALOG.REASSIGN_DEVICES_CONFIRM.ACTION.OK',
                cancelKey: 'ADMINCONSOLE.DIALOG.REASSIGN_DEVICES_CONFIRM.ACTION.CANCEL'
            }).then(() => assignDevices(checkedDevices)).catch(() => undefined);
        } else {
            void assignDevices(checkedDevices);
        }
    }).catch(() => undefined);
}

async function assignDevices(devicesToAssign: DeviceData[]): Promise<void> {
    const userId = isStandardUser(user) ? undefined : user.id;
    let failed = 0;
    for (const device of devicesToAssign) {
        const targetUserId = isStandardUser(user) ? device.defaultSystemUser : userId;
        const payload = { ...device, assignedUser: targetUserId, operatingUser: targetUserId };
        try {
            const response = await ctx.device.update(device.id, payload);
            Object.assign(device, response && response.data ? response.data : payload);
        } catch (e) {
            failed++;
            ctx.logger.error('Could not assign device', e);
        }
    }
    if (failed > 0) {
        ctx.notifications.error('ADMINCONSOLE.USERS.DETAILS.NOTIFICATION.ERROR_ASSIGN_DEVICE');
    }
    ctx.device.invalidateCache();
    ctx.users.invalidateCache();
    await onChangePaginator(user);
}

function bulkDeleteDevices(): void {
    const selected = filteredTableData.value.filter((device) => device._checked);
    if (selected.length === 0) {
        return;
    }
    ctx.dialogService.confirm({
        titleKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_DEVICES_FROM_USER_CONFIRM.TITLE',
        textKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_DEVICES_FROM_USER_CONFIRM.TEXT',
        okKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_DEVICES_FROM_USER_CONFIRM.ACTION.OK',
        cancelKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_DEVICES_FROM_USER_CONFIRM.ACTION.CANCEL',
        danger: true
    }).then(async () => {
        let failed = 0;
        for (const device of selected) {
            const payload = { ...device, assignedUser: device.defaultSystemUser, operatingUser: device.defaultSystemUser };
            try {
                await ctx.device.update(device.id, payload);
            } catch (e) {
                failed++;
                ctx.logger.error('Could not update device', e);
            }
        }
        if (failed > 0) {
            ctx.notifications.error('ADMINCONSOLE.USERS.DETAILS.NOTIFICATION.ERROR_REMOVE_DEVICE');
        }
        ctx.device.invalidateCache();
        ctx.users.invalidateCache();
        await onChangePaginator(user);
    }).catch(() => undefined);
}

/* ***** parental control ***** */
function loadAllFilterLists(): void {
    ctx.filterService.getAllFilterLists().then((response) => {
        const filterlists = (response.data || []).filter((el) => el.category === 'PARENTAL_CONTROL');
        const black: Array<Record<string, any>> = [];
        const white: Array<Record<string, any>> = [];
        Object.keys(filterlistMap).forEach((key) => delete filterlistMap[key]);
        filterlists.forEach((list) => {
            filterlistMap[String(list.id)] = list;
            if (list.filterType === 'whitelist') {
                white.push(list);
            } else if (list.filterType === 'blacklist') {
                black.push(list);
            }
        });
        blacklists.value = black;
        whitelists.value = white;
    }).catch(() => undefined);
}

function onChangeUrlRestrictions(): void {
    if (assignedProfile.controlmodeUrls && (
        (assignedProfile.internetAccessRestrictionMode === 1 && (assignedProfile.inaccessibleSitesPackages || []).length === 0) ||
        (assignedProfile.internetAccessRestrictionMode === 2 && (assignedProfile.accessibleSitesPackages || []).length === 0))) {
        editAccessRestrictions();
    } else {
        doSaveProfile(assignedProfile);
    }
}

function editAccessRestrictions(): void {
    const module = {
        blacklisted: blacklists.value.map((list) => ({
            ...list,
            active: (assignedProfile.inaccessibleSitesPackages || []).indexOf(list.id) > -1
        })),
        whitelisted: whitelists.value.map((list) => ({
            ...list,
            active: (assignedProfile.accessibleSitesPackages || []).indexOf(list.id) > -1
        })),
        accessRestrictionType: assignedProfile.internetAccessRestrictionMode
    };
    ctx.dialogService.openAccessRestrictions(module).then((result: any) => {
        assignedProfile.internetAccessRestrictionMode = result.accessRestrictionType;
        assignedProfile.accessibleSitesPackages = (result.whitelisted || []).filter((list: any) => list.active).map((list: any) => list.id);
        assignedProfile.inaccessibleSitesPackages = (result.blacklisted || []).filter((list: any) => list.active).map((list: any) => list.id);
        if ((assignedProfile.accessibleSitesPackages || []).length === 0 && (assignedProfile.inaccessibleSitesPackages || []).length === 0) {
            assignedProfile.controlmodeUrls = false;
        }
        doSaveProfile(assignedProfile);
    }).catch(() => {
        if ((assignedProfile.internetAccessRestrictionMode === 1 && (assignedProfile.inaccessibleSitesPackages || []).length === 0) ||
            (assignedProfile.internetAccessRestrictionMode === 2 && (assignedProfile.accessibleSitesPackages || []).length === 0)) {
            assignedProfile.controlmodeUrls = false;
        }
    });
}

function onChangeTimeRestrictions(): void {
    if (assignedProfile.controlmodeTime && (assignedProfile.internetAccessContingents || []).length === 0) {
        addAccessContingent();
    } else {
        doSaveProfile(assignedProfile);
    }
}

function addAccessContingent(): void {
    const module = {
        id: (assignedProfile.internetAccessContingents || []).length,
        onDay: 1,
        fromMinutes: 0,
        tillMinutes: 1440,
        isNew: true
    };
    ctx.dialogService.openAccessContingent(module).then((result: AccessContingent & { isNew?: boolean }) => {
        delete result.isNew;
        assignedProfile.internetAccessContingents = assignedProfile.internetAccessContingents || [];
        assignedProfile.internetAccessContingents.push(result);
        doSaveProfile(assignedProfile);
    }).catch(() => {
        if ((assignedProfile.internetAccessContingents || []).length === 0) {
            assignedProfile.controlmodeTime = false;
        }
    });
}

function editAccessContingent(contingent: AccessContingent): void {
    ctx.dialogService.openAccessContingent({
        id: contingent.id,
        onDay: contingent.onDay,
        fromMinutes: contingent.fromMinutes,
        tillMinutes: contingent.tillMinutes,
        isNew: false
    }).then((result: AccessContingent) => {
        const current = (assignedProfile.internetAccessContingents || []).slice();
        const index = current.findIndex((item) => item.id === contingent.id);
        if (index > -1) {
            current[index] = result;
        } else {
            current.push(result);
        }
        assignedProfile.internetAccessContingents = current;
        doSaveProfile(assignedProfile);
    }).catch(() => undefined);
}

function deleteAccessContingent(contingent: AccessContingent): void {
    const current = (assignedProfile.internetAccessContingents || []).filter((item) => item.id !== contingent.id);
    current.forEach((item, index) => {
        item.id = index;
    });
    assignedProfile.internetAccessContingents = current;
    if (current.length === 0) {
        assignedProfile.controlmodeTime = false;
    }
    doSaveProfile(assignedProfile);
}

function editAccessUsage(): void {
    const usageByDay = JSON.parse(JSON.stringify(assignedProfile.normalizedMaxUsageTimeByDay || []));
    ctx.dialogService.openAccessUsage(usageByDay).then(() => {
        assignedProfile.normalizedMaxUsageTimeByDay = usageByDay;
        doSaveProfile(assignedProfile);
    }).catch(() => undefined);
}

onMounted(async () => {
    const param = ctx.router.current.value.params.param as Record<string, any> | undefined;
    if (!param || param.entry === undefined) {
        goBack();
        return;
    }
    if (typeof param.getTableData === 'function') {
        tableUserData.value = param.getTableData() || [];
    }
    if (typeof param.getAssignedProfile === 'function') {
        getAssignedProfileFn = param.getAssignedProfile;
    }
    Object.assign(user, param.entry);
    try {
        const [deviceResponse, dnsStatus] = await Promise.all([
            ctx.device.getAll(false),
            ctx.dns.loadDnsStatus()
        ]);
        devices.value = deviceResponse.data;
        dnsEnabled.value = dnsStatus.data === true;
    } catch (e) {
        // ignore
    }
    try {
        const sslStatus = await ctx.ssl.getStatus();
        sslEnabled.value = sslStatus.data === true;
    } catch (e) {
        // ignore
    }
    showSslDnsWarningMessage.value = !dnsEnabled.value && !sslEnabled.value;
    refreshValues(user, devices.value);
    loadAllFilterLists();
});
</script>

<template>
    <div class="settings-child-view settings-user-details">
        <div class="settings-details-nav">
            <button type="button" class="eb-button eb-button-flat" @click="goBack">
                &larr; {{ i18n.t('ADMINCONSOLE.DETAILS_VIEW.NAV_BACK') }}
            </button>
        </div>

        <div class="settings-user-name-row">
            <strong>{{ i18n.t(user.name || '') }}</strong>
            <button v-if="user.nameKey !== 'SHARED.USER.NAME.STANDARD_USER'" type="button" class="settings-icon-button" :aria-label="i18n.t('SHARED.LABEL_CONTAINER.EDIT_TOOLTIP')" @click="editUserName">
                <img src="/img/icons/ic_edit_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
            </button>
        </div>

        <div v-if="showSetBirthdayHint" class="config-frame settings-hint-box">
            <span>{{ i18n.t('ADMINCONSOLE.USERS.DETAILS.SET_BIRTHDAY_HINT') }}</span>
            <button type="button" class="settings-icon-button" :aria-label="i18n.t('HELP_ICON.BUTTON.CLOSE')" @click="showSetBirthdayHint = false">×</button>
        </div>
        <div v-if="isStandardUser()" class="config-frame">
            <span>{{ i18n.t('ADMINCONSOLE.USERS.DETAILS.STANDARD_USER_EXPLAIN') }}</span>
        </div>
        <div v-else class="config-frame">
            <div class="settings-inline-fields">
                <div v-if="user.userRole === 'CHILD'" class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.USERS.DETAILS.LABEL_BIRTHDAY') }}</span>
                    <span class="settings-value">
                        {{ user.birthday ? new Date(user.birthday).toLocaleDateString() : '' }}
                        <button type="button" class="settings-icon-button" :aria-label="i18n.t('SHARED.LABEL_CONTAINER.EDIT_TOOLTIP')" @click="editBirthday">
                            <img src="/img/icons/ic_edit_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                        </button>
                    </span>
                </div>
                <div v-if="user.userRole === 'CHILD' && user.birthday !== undefined" class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.USERS.DETAILS.LABEL_AGE') }}</span>
                    <span class="settings-value">{{ calculateAge(user.birthday) }}</span>
                </div>
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.USERS.DETAILS.LABEL_PIN') }}</span>
                    <span class="settings-value">
                        {{ user.containsPin ? '****' : '' }}
                        <button type="button" class="settings-icon-button" :aria-label="i18n.t('SHARED.LABEL_CONTAINER.EDIT_TOOLTIP')" @click="togglePin">
                            <img src="/img/icons/ic_edit_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                        </button>
                    </span>
                </div>
                <div class="settings-label-value">
                    <span class="settings-label">{{ i18n.t('ADMINCONSOLE.USERS.DETAILS.LABEL_USER_ROLE') }}</span>
                    <span class="settings-value">
                        {{ i18n.t('ADMINCONSOLE.USERS.DETAILS.USER_ROLE.' + user.userRole) }}
                        <button type="button" class="settings-icon-button" :aria-label="i18n.t('SHARED.LABEL_CONTAINER.EDIT_TOOLTIP')" @click="editUserRole">
                            <img src="/img/icons/ic_edit_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                        </button>
                    </span>
                </div>
            </div>
        </div>

        <div v-if="profileUnresolved" class="config-frame settings-warning-banner" role="alert">
            <span>{{ i18n.t('ADMINCONSOLE.USERS.DETAILS.PROFILE_UNRESOLVED') }}</span>
        </div>
        <div v-if="showSSLWarning" class="config-frame settings-warning-banner">
            <span>{{ i18n.t('ADMINCONSOLE.USERS.DETAILS.ACTIVATE_SSL_PROFILE_MSG') }}</span>
            <button type="button" class="settings-icon-button" :aria-label="i18n.t('HELP_ICON.BUTTON.CLOSE')" @click="showSSLWarning = false">×</button>
        </div>
        <div v-if="showAddDevicesHint" class="config-frame settings-hint-box">
            <span>{{ i18n.t('ADMINCONSOLE.USERS.DETAILS.ADD_DEVICES_HINT') }}</span>
            <button type="button" class="settings-icon-button" :aria-label="i18n.t('HELP_ICON.BUTTON.CLOSE')" @click="showAddDevicesHint = false">×</button>
        </div>

        <div class="config-frame">
            <div class="settings-action-bar">
                <div class="settings-action-bar-left">
                    <button v-if="!editMode" type="button" class="eb-button eb-button-primary" @click="addDeviceToUser">
                        {{ i18n.t(isStandardUser() ? 'ADMINCONSOLE.USERS.DETAILS.ACTION.RELEASE_DEVICE' : 'ADMINCONSOLE.USERS.DETAILS.ACTION.ADD_DEVICE') }}
                    </button>
                    <button v-else type="button" class="eb-button eb-button-danger-outline" :disabled="selectedDeletable.length === 0" @click="bulkDeleteDevices">
                        {{ i18n.t('ADMINCONSOLE.USERS.DETAILS.ACTION.REMOVE_DEVICE', { num: selectedDeletable.length }) }}
                    </button>
                    <span v-if="loading" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                </div>
                <div class="settings-action-bar-search">
                    <input v-model="searchTerm" class="settings-input settings-input-search" type="search" :placeholder="i18n.t('ADMINCONSOLE.TABLE.SEARCH_LABEL')">
                </div>
                <button v-if="!isStandardUser()" type="button" class="eb-button eb-button-flat" @click="toggleEditMode">
                    {{ i18n.t(editMode ? 'ADMINCONSOLE.TABLE.ACTION.CANCEL' : 'ADMINCONSOLE.TABLE.ACTION.EDIT') }}
                </button>
            </div>
            <div class="settings-table-scroll">
                <table class="settings-table">
                    <thead>
                        <tr>
                            <th v-if="editMode" class="settings-col-check"></th>
                            <th>{{ i18n.t('ADMINCONSOLE.USERS.DETAILS.TABLE.COLUMN.NAME') }}</th>
                            <th class="hide-sm">{{ i18n.t('ADMINCONSOLE.USERS.DETAILS.TABLE.COLUMN.ONLINE_STATUS') }}</th>
                            <th class="hide-sm">{{ i18n.t('ADMINCONSOLE.USERS.DETAILS.TABLE.COLUMN.VENDOR') }}</th>
                            <th>{{ i18n.t('ADMINCONSOLE.USERS.DETAILS.TABLE.COLUMN.IP') }}</th>
                        </tr>
                    </thead>
                    <tbody>
                        <tr v-if="filteredDevices.length === 0">
                            <td :colspan="editMode ? 5 : 4" class="settings-empty">{{ i18n.t('ADMINCONSOLE.USERS.DETAILS.TABLE.EMPTY_TABLE') }}</td>
                        </tr>
                        <tr v-for="device in filteredDevices" :key="String(device.id)">
                            <td v-if="editMode" class="settings-col-check">
                                <input v-model="device._checked" type="checkbox" :aria-label="device.name || device.displayName">
                            </td>
                            <td>
                                <img v-if="device.isGateway" src="/img/icons/ic_router_black.svg" alt="" aria-hidden="true" class="settings-table-icon">
                                <img v-else-if="device.isEblocker" src="/img/icons/eblocker.svg" alt="" aria-hidden="true" class="settings-table-icon">
                                <img v-else src="/img/icons/ic_computer_black.svg" alt="" aria-hidden="true" class="settings-table-icon" :class="{ 'settings-icon-orange': device.enabled }">
                                {{ device.name || device.displayName || '' }}
                            </td>
                            <td class="hide-sm"><span class="online-dot" :class="device.isOnline ? 'online' : 'offline'"></span></td>
                            <td class="hide-sm">{{ device.vendor || '' }}</td>
                            <td>{{ device.displayIpAddresses || i18n.t('ADMINCONSOLE.DEVICES_LIST.DEVICE_NOT_CONNECTED') }}</td>
                        </tr>
                    </tbody>
                </table>
            </div>
        </div>

        <div v-if="showCheckParentalControlHint" class="config-frame settings-hint-box">
            <span>{{ i18n.t('ADMINCONSOLE.USERS.DETAILS.CHECK_PC_HINT') }}</span>
            <button type="button" class="settings-icon-button" :aria-label="i18n.t('HELP_ICON.BUTTON.CLOSE')" @click="showCheckParentalControlHint = false">×</button>
        </div>

        <div v-if="assignedProfile && !profileUnresolved" class="config-frame">
            <label class="settings-switch-row">
                <input v-model="assignedProfile.controlmodeUrls" type="checkbox" @change="onChangeUrlRestrictions">
                <span>{{ i18n.t(!assignedProfile.controlmodeUrls
                    ? 'ADMINCONSOLE.USERS.DETAILS.PROFILE.FILTERING_MODE.NONE'
                    : assignedProfile.internetAccessRestrictionMode === 1
                        ? 'ADMINCONSOLE.USERS.DETAILS.PROFILE.FILTERING_MODE.BLACKLISTING'
                        : 'ADMINCONSOLE.USERS.DETAILS.PROFILE.FILTERING_MODE.WHITELISTING') }}</span>
            </label>
            <template v-if="assignedProfile.controlmodeUrls">
                <div class="settings-tag-list">
                    <span v-for="filterlist in getActivatedFilterlists(assignedProfile)" :key="String(filterlist.id)"
                          class="settings-tag" :title="filterlist.localizedDescription || ''">
                        {{ i18n.t(filterlist.localizedName || filterlist.customerCreatedName || '') }}
                    </span>
                </div>
                <template v-if="hasActivatedExceptionFilterLists(assignedProfile)">
                    <p class="settings-label">
                        {{ i18n.t(assignedProfile.internetAccessRestrictionMode === 1
                            ? 'ADMINCONSOLE.USERS.DETAILS.PROFILE.BLACKLIST_EXCEPTIONS'
                            : 'ADMINCONSOLE.USERS.DETAILS.PROFILE.WHITELIST_EXCEPTIONS') }}
                    </p>
                    <div class="settings-tag-list">
                        <span v-for="filterlist in getActivatedExceptionFilterlists(assignedProfile)" :key="String(filterlist.id)" class="settings-tag">
                            {{ i18n.t(filterlist.localizedName || filterlist.customerCreatedName || '') }}
                        </span>
                    </div>
                </template>
            </template>
            <button type="button" class="eb-button eb-button-secondary" @click="editAccessRestrictions">
                {{ i18n.t('ADMINCONSOLE.USERS.DETAILS.PROFILE.ACTION.EDIT_ACCESS_RESTRICTIONS') }}
            </button>
        </div>

        <div v-if="!profileUnresolved" class="config-frame">
            <label class="settings-switch-row">
                <input v-model="assignedProfile.controlmodeTime" type="checkbox" @change="onChangeTimeRestrictions">
                <span>{{ i18n.t(assignedProfile.controlmodeTime && (assignedProfile.internetAccessContingents || []).length > 0
                    ? 'ADMINCONSOLE.USERS.DETAILS.PROFILE.TIME_RESTRICTIONS_ACTIVATED'
                    : 'ADMINCONSOLE.USERS.DETAILS.PROFILE.TIME_RESTRICTIONS_DEACTIVATED') }}</span>
            </label>
            <template v-if="assignedProfile.controlmodeTime">
                <div v-for="contingent in sortedContingents(assignedProfile)" :key="String(contingent.id)" class="settings-contingent-row">
                    <span>{{ getContingentDay(contingent) }}</span>
                    <span>{{ formatContingentTime(contingent.fromMinutes) }} - {{ formatContingentTime(contingent.tillMinutes) }}</span>
                    <button type="button" class="settings-icon-button" :aria-label="i18n.t('ADMINCONSOLE.USERS.DETAILS.PROFILE.TOOLTIP.EDIT_TIME_RESTRICTIONS')" @click="editAccessContingent(contingent)">
                        <img src="/img/icons/ic_edit_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                    </button>
                    <button type="button" class="settings-icon-button" :aria-label="i18n.t('ADMINCONSOLE.USERS.DETAILS.PROFILE.TOOLTIP.REMOVE_TIME_RESTRICTIONS')" @click="deleteAccessContingent(contingent)">
                        <img src="/img/icons/ic_remove_circle_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                    </button>
                </div>
                <button v-if="(assignedProfile.internetAccessContingents || []).length > 0" type="button" class="eb-button eb-button-secondary" @click="addAccessContingent">
                    {{ i18n.t('ADMINCONSOLE.USERS.DETAILS.PROFILE.ACTION.ADD_TIME_RESTRICTIONS') }}
                </button>
            </template>
        </div>

        <div v-if="!profileUnresolved" class="config-frame">
            <label class="settings-switch-row">
                <input v-model="assignedProfile.controlmodeMaxUsage" type="checkbox" @change="doSaveProfile(assignedProfile)">
                <span>{{ i18n.t(assignedProfile.controlmodeMaxUsage
                    ? 'ADMINCONSOLE.USERS.DETAILS.PROFILE.USAGE_RESTRICTIONS_ACTIVATED'
                    : 'ADMINCONSOLE.USERS.DETAILS.PROFILE.USAGE_RESTRICTIONS_DEACTIVATED') }}</span>
            </label>
            <template v-if="assignedProfile.controlmodeMaxUsage">
                <div v-for="usage in assignedProfile.normalizedMaxUsageTimeByDay || []" :key="usage.day" class="settings-usage-row">
                    <span class="settings-usage-day">{{ i18n.t('SHARED.PARENTAL_CONTROL.ACCESS_CONTINGENTS.' + usage.label) }}</span>
                    <span>{{ formatDuration(usage.minutes, i18n) }}</span>
                    <strong v-if="isToday(usage) && hasBonusTime && bonusTime">
                        {{ i18n.t('ADMINCONSOLE.USERS.DETAILS.PROFILE.BONUS_TIME', { min: bonusTime.bonusMinutes }) }}
                    </strong>
                </div>
                <button type="button" class="eb-button eb-button-secondary" @click="editAccessUsage">
                    {{ i18n.t('ADMINCONSOLE.USERS.DETAILS.PROFILE.ACTION.EDIT_USAGE_RESTRICTIONS') }}
                </button>
            </template>
        </div>
    </div>
</template>
