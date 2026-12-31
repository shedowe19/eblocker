<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import { getIdFromParam } from '../../router';
import type { DeviceListSortKey, DeviceListSortState } from '../../services/devices';
import { getDeviceDisplayName, ipAddressSortKey, isIpv4Address, isIpv6Address } from '../../services/utils';
import type { DeviceData, UserData, UserProfileData } from '../../types';
import HelpIcon from '../HelpIcon.vue';

type DeviceColumnKey = 'ipv4' | 'ipv6' | 'name' | 'hostname' | 'manufacturer' | 'user' | 'profile' | 'activation' | 'online';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const devices = ref<DeviceData[]>([]);
const users = ref<UserData[]>([]);
const profiles = ref<UserProfileData[]>([]);
const loading = ref(false);
const loadFailed = ref(false);
const searchTerm = ref('');
const editMode = ref(false);
const sslEnabled = ref(false);
const mobileEnabled = ref(false);
const exporting = ref(false);
const family = ctx.registration.hasProductKey('FAM');

const COLUMNS_STORAGE_KEY = 'eblocker.settings.devices.columns.v1';
const DEFAULT_COLUMNS: Record<DeviceColumnKey, boolean> = {
    ipv4: true,
    ipv6: true,
    name: true,
    hostname: true,
    manufacturer: true,
    user: true,
    profile: true,
    activation: true,
    online: true
};
const COLUMN_DEFINITIONS: Array<{ key: DeviceColumnKey; labelKey: string; identifier?: boolean }> = [
    { key: 'ipv4', labelKey: 'ADMINCONSOLE.DEVICES_LIST.COLUMNS.IPV4', identifier: true },
    { key: 'ipv6', labelKey: 'ADMINCONSOLE.DEVICES_LIST.COLUMNS.IPV6', identifier: true },
    { key: 'name', labelKey: 'ADMINCONSOLE.DEVICES_LIST.COLUMNS.NAME', identifier: true },
    { key: 'hostname', labelKey: 'ADMINCONSOLE.DEVICES_LIST.COLUMNS.HOSTNAME' },
    { key: 'manufacturer', labelKey: 'ADMINCONSOLE.DEVICES_LIST.COLUMNS.MANUFACTURER' },
    { key: 'user', labelKey: 'ADMINCONSOLE.DEVICES_LIST.COLUMNS.USER' },
    { key: 'profile', labelKey: 'ADMINCONSOLE.DEVICES_LIST.COLUMNS.PROFILE' },
    { key: 'activation', labelKey: 'ADMINCONSOLE.DEVICES_LIST.COLUMNS.ACTIVATION' },
    { key: 'online', labelKey: 'ADMINCONSOLE.DEVICES_LIST.COLUMNS.ONLINE' }
];

function normalizeColumns(input: unknown): Record<DeviceColumnKey, boolean> {
    const result = { ...DEFAULT_COLUMNS };
    if (input && typeof input === 'object') {
        const values = input as Record<string, unknown>;
        COLUMN_DEFINITIONS.forEach((definition) => {
            if (typeof values[definition.key] === 'boolean') {
                result[definition.key] = values[definition.key] as boolean;
            }
        });
    }
    if (!result.name && !result.ipv4 && !result.ipv6) {
        result.name = true;
    }
    return result;
}

function loadColumns(): Record<DeviceColumnKey, boolean> {
    try {
        const stored = typeof localStorage !== 'undefined' ? localStorage.getItem(COLUMNS_STORAGE_KEY) : null;
        if (stored) {
            return normalizeColumns(JSON.parse(stored));
        }
    } catch (e) {
        // Ignore malformed local storage and fall back to defaults.
    }
    return { ...DEFAULT_COLUMNS };
}

const columns = ref<Record<DeviceColumnKey, boolean>>(loadColumns());

function saveColumns(): void {
    try {
        if (typeof localStorage !== 'undefined') {
            localStorage.setItem(COLUMNS_STORAGE_KEY, JSON.stringify(columns.value));
        }
    } catch (e) {
        // Storage may be unavailable; the selection still applies to this session.
    }
}

function isLastVisibleIdentifier(key: DeviceColumnKey): boolean {
    const definition = COLUMN_DEFINITIONS.find((entry) => entry.key === key);
    if (!definition || !definition.identifier || !columns.value[key]) {
        return false;
    }
    return COLUMN_DEFINITIONS
        .filter((entry) => entry.identifier && entry.key !== key)
        .every((entry) => !columns.value[entry.key]);
}

function toggleColumn(key: DeviceColumnKey, visible: boolean): void {
    if (!visible && isLastVisibleIdentifier(key)) {
        return;
    }
    columns.value = { ...columns.value, [key]: visible };
    saveColumns();
}

function onColumnChange(key: DeviceColumnKey, event: Event): void {
    const input = event.target as HTMLInputElement;
    if (!input.checked && isLastVisibleIdentifier(key)) {
        input.checked = true;
        return;
    }
    toggleColumn(key, input.checked);
}

function restoreDefaultColumns(): void {
    columns.value = { ...DEFAULT_COLUMNS };
    saveColumns();
}

const SORT_KEYS: DeviceListSortKey[] = [
    'enabled', 'sortingKeyIpAddress', 'name', 'tmpIsCurrentDevice', 'isOnline', 'lastSeen', 'tmpUser'
];
const DEFAULT_SORT_STATE: DeviceListSortState = {
    orderKey: 'tmpIsCurrentDevice',
    reverseOrder: false,
    secondaryOrderKey: 'name'
};

function isSortKey(value: unknown): value is DeviceListSortKey {
    return typeof value === 'string' && SORT_KEYS.indexOf(value as DeviceListSortKey) > -1;
}

function loadSortState(): DeviceListSortState {
    const stored = ctx.device.getDeviceListSortState();
    if (stored && isSortKey(stored.orderKey)
        && (stored.secondaryOrderKey === undefined || isSortKey(stored.secondaryOrderKey))) {
        return {
            orderKey: stored.orderKey,
            reverseOrder: stored.reverseOrder === true,
            secondaryOrderKey: stored.secondaryOrderKey
        };
    }
    return { ...DEFAULT_SORT_STATE };
}

const sortState = ref<DeviceListSortState>(loadSortState());

function deviceHostname(device: DeviceData): string {
    const explicit = device.hostname || device.hostName;
    if (typeof explicit === 'string' && explicit.length > 0) {
        return explicit;
    }
    if (device.nameSource === 'DHCP' && device.name) {
        return device.name;
    }
    return '';
}

function deviceProfileName(device: DeviceData): string {
    const direct = device.profile || device.profileName;
    if (typeof direct === 'string' && direct.length > 0) {
        return direct;
    }
    const user = users.value.find((entry) => entry.id === device.assignedUser && !entry.system);
    const profileId = user && user.associatedProfileId !== undefined
        ? user.associatedProfileId
        : device.associatedProfileId;
    const profile = profiles.value.find((entry) => entry.id === profileId);
    if (!profile) {
        return '';
    }
    const nameKey = profile.nameKey ? String(profile.nameKey) : '';
    if (nameKey && i18n.has(nameKey)) {
        return i18n.t(nameKey);
    }
    if (profile.name) {
        return String(profile.name);
    }
    return nameKey;
}

function filteredDevices(): DeviceData[] {
    const term = searchTerm.value.trim().toLowerCase();
    if (!term) {
        return devices.value;
    }
    return devices.value.filter((device) => ['name', 'hostname', 'hostName', 'vendor', 'hardwareAddress',
        'displayIpAddresses', 'tmpUser'].concat(deviceProfileName(device) ? [deviceProfileName(device)] : [])
        .some((prop) => String((device as Record<string, any>)[prop] || '').toLowerCase().includes(term)));
}

const filteredList = computed(filteredDevices);

function getUserName(id: unknown): string | null {
    if (id === 1 || id === 2) {
        return null;
    }
    const user = users.value.find((entry) => entry.id === id && !entry.system);
    return user && user.name ? user.name : '';
}

function isDeletable(device: DeviceData): boolean {
    return !device.isEblocker && !device.isGateway && !device.isOnline;
}

function tableLabel(device: DeviceData): string {
    return getDeviceDisplayName(device) || device.displayName || String(device.id || '');
}

function mobileIdentifier(device: DeviceData): string {
    const displayName = getDeviceDisplayName(device);
    if (displayName) {
        return displayName;
    }
    const address = ipv4Addresses(device) || ipv6Addresses(device);
    if (address) {
        return address;
    }
    const hostname = deviceHostname(device);
    if (hostname) {
        return hostname;
    }
    if (device.hardwareAddress) {
        return String(device.hardwareAddress);
    }
    if (typeof device.displayName === 'string' && device.displayName !== '' && device.displayName !== '-') {
        return device.displayName;
    }
    return '#' + String(device.id || '');
}

function sortValue(device: DeviceData, key: DeviceListSortKey): unknown {
    switch (key) {
        case 'sortingKeyIpAddress':
            return ipAddressSortKey(device.sortingIpAddress || '');
        case 'name':
            return device.name;
        case 'tmpIsCurrentDevice':
            return device.tmpIsCurrentDevice !== undefined ? device.tmpIsCurrentDevice : 1;
        case 'enabled':
            return device.enabled === true ? 1 : 0;
        case 'isOnline':
            return device.isOnline;
        case 'lastSeen':
            return device.lastSeen;
        case 'tmpUser':
            return device.tmpUser;
        default:
            return undefined;
    }
}

function compareSortValues(aVal: unknown, bVal: unknown, reverse: boolean): number {
    const aEmpty = aVal === undefined || aVal === null || aVal === '';
    const bEmpty = bVal === undefined || bVal === null || bVal === '';
    if (aEmpty || bEmpty) {
        if (aEmpty && bEmpty) {
            return 0;
        }
        return aEmpty ? 1 : -1;
    }
    let comparison: number;
    if (typeof aVal === 'number' && typeof bVal === 'number') {
        comparison = aVal - bVal;
    } else if (typeof aVal === 'boolean' && typeof bVal === 'boolean') {
        comparison = Number(aVal) - Number(bVal);
    } else {
        comparison = String(aVal).localeCompare(String(bVal));
    }
    return reverse ? -comparison : comparison;
}

function sortDevices(list: DeviceData[]): DeviceData[] {
    const state = sortState.value;
    return list.slice().sort((a, b) => {
        let comparison = compareSortValues(sortValue(a, state.orderKey), sortValue(b, state.orderKey), state.reverseOrder);
        if (comparison === 0 && state.secondaryOrderKey && state.secondaryOrderKey !== state.orderKey) {
            comparison = compareSortValues(
                sortValue(a, state.secondaryOrderKey),
                sortValue(b, state.secondaryOrderKey),
                false
            );
        }
        if (comparison === 0) {
            comparison = String(a.displayName || '').localeCompare(String(b.displayName || ''));
        }
        return comparison;
    });
}

const sortedDevices = computed(() => sortDevices(filteredList.value));

function splitIpAddresses(device: DeviceData): { ipv4: string[]; ipv6: string[] } {
    const addresses = Array.isArray(device.ipAddresses) ? device.ipAddresses : [];
    const ipv4: string[] = [];
    const ipv6: string[] = [];
    addresses.forEach((address) => {
        const value = String(address || '');
        if (!value) {
            return;
        }
        if (isIpv4Address(value)) {
            ipv4.push(value);
        } else if (isIpv6Address(value) || value.includes(':')) {
            ipv6.push(value);
        }
    });
    return { ipv4, ipv6 };
}

function ipv4Addresses(device: DeviceData): string {
    return splitIpAddresses(device).ipv4.join(', ');
}

function ipv6Addresses(device: DeviceData): string {
    return splitIpAddresses(device).ipv6.join(', ');
}

function columnCount(): number {
    let count = 2; // device type icon, current-device star
    if (editMode.value) {
        count += 1;
    }
    COLUMN_DEFINITIONS.forEach((definition) => {
        if (columns.value[definition.key]) {
            count += 1;
        }
    });
    if (!columns.value.name) {
        count += 1; // mobile fallback identifier column
    }
    count += 1; // Last online
    return count;
}

function changeOrder(key: DeviceListSortKey): void {
    const current = sortState.value;
    if (current.orderKey === key) {
        sortState.value = { ...current, reverseOrder: !current.reverseOrder };
    } else {
        sortState.value = {
            orderKey: key,
            reverseOrder: false,
            secondaryOrderKey: current.orderKey
        };
    }
    ctx.device.setDeviceListSortState(sortState.value);
}

function ariaSort(key: DeviceListSortKey): 'ascending' | 'descending' | 'none' {
    if (sortState.value.orderKey !== key) {
        return 'none';
    }
    return sortState.value.reverseOrder ? 'descending' : 'ascending';
}

function sortIndicator(key: DeviceListSortKey): string {
    if (sortState.value.orderKey !== key) {
        return '';
    }
    return sortState.value.reverseOrder ? '▼' : '▲';
}

async function getAll(reload: boolean = true): Promise<void> {
    loading.value = true;
    try {
        const response = await ctx.device.getAll(reload);
        const list = response.data || [];
        list.forEach((device) => {
            if (family) {
                const user = getUserName(device.assignedUser);
                device.tmpUser = typeof user === 'string' ? user : '~';
            }
            device.tmpIsCurrentDevice = device.isCurrentDevice ? 0 : 1;
            ctx.device.setDisplayValues(device);
            device._checked = false;
        });
        devices.value = list;
        loadFailed.value = false;
    } catch (e) {
        ctx.logger.error('Could not load devices', e);
        loadFailed.value = true;
    } finally {
        loading.value = false;
    }
}

function checksumDevices(): void {
    if (mobileEnabled.value) {
        devices.value.forEach((device) => {
            if (device.useAnonymizationService && !device.routeThroughTor && !device.vpnPending && device.vpnIsActuallyUp === undefined) {
                device.vpnPending = true;
                ctx.vpn.getVpnStatusByDeviceId(device.id).then((response) => {
                    device.vpnIsActuallyUp = response.data ? response.data.up === true : false;
                }).catch(() => undefined).finally(() => {
                    device.vpnPending = false;
                });
            }
        });
    }
}

function reloadTable(): void {
    searchTerm.value = '';
    getAll(true);
}

function openDevice(device: DeviceData): void {
    if (editMode.value) {
        return;
    }
    ctx.router.goToState('devicedetails', {
        entry: device,
        getTableData: () => sortedDevices.value
    });
}

function exportFormat(format: 'csv' | 'tsv' | 'xlsx'): Promise<void> {
    if (exporting.value) {
        return Promise.resolve();
    }
    exporting.value = true;
    return ctx.fileDownload.download('/api/adminconsole/devices/export?type=' + format, 'devices.' + format)
        .then(() => undefined)
        .catch((error) => {
            ctx.logger.error('Could not export devices as ' + format, error);
            ctx.notifications.error('ADMINCONSOLE.DEVICES_LIST.EXPORT_ERROR');
        }).finally(() => {
            exporting.value = false;
        });
}

function onChangeEnabled(device: DeviceData): void {
    const attemptedEnabled = device.enabled === true;
    ctx.device.update(device.id, device).catch((error) => {
        const key = attemptedEnabled
            ? 'ADMINCONSOLE.DEVICES_LIST.NOTIFICATION.ERROR_ENABLE'
            : 'ADMINCONSOLE.DEVICES_LIST.NOTIFICATION.ERROR_DISABLE';
        ctx.notifications.error(key, error);
        getAll(true);
    });
}

function toggleEditMode(): void {
    editMode.value = !editMode.value;
    if (!editMode.value) {
        devices.value.forEach((device) => {
            device._checked = false;
        });
    }
}

const selectedDeletable = computed(() => filteredList.value.filter((device) => device._checked && isDeletable(device)));

function deleteSelected(): void {
    const selected = selectedDeletable.value;
    if (selected.length === 0) {
        return;
    }
    ctx.dialogService.confirm({
        titleKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_DEVICES_CONFIRM.TITLE',
        textKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_DEVICES_CONFIRM.TEXT',
        okKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_DEVICES_CONFIRM.ACTION.OK',
        cancelKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_DEVICES_CONFIRM.ACTION.CANCEL',
        danger: true
    }).then(async () => {
        for (const device of selected) {
            try {
                await ctx.device.deleteDevice(device.id);
            } catch (e) {
                ctx.logger.error('Could not delete device', e);
                ctx.notifications.error('ADMINCONSOLE.DEVICES_LIST.NOTIFICATION.ERROR_DELETE', e);
            }
        }
        await getAll(true);
    }).catch(() => undefined);
}

function goToCurrentDevice(): void {
    const current = devices.value.find((device) => device.isCurrentDevice);
    if (current) {
        openDevice(current);
    }
}

onMounted(async () => {
    ctx.ssl.getStatus(true).then((response) => {
        sslEnabled.value = response.data === true;
    }).catch(() => undefined);
    ctx.dns.loadDnsStatus().catch(() => undefined);
    ctx.users.getAll(true).then((response) => {
        users.value = response.data;
    }).catch(() => undefined);
    ctx.profiles.getAll(true).then((response) => {
        profiles.value = response.data || [];
    }).catch(() => undefined);
    ctx.vpnHome.loadStatus().then((response) => {
        mobileEnabled.value = response.data ? response.data.isRunning === true : false;
        checksumDevices();
    }).catch(() => undefined);
    await getAll(true);
    const id = getIdFromParam(ctx.router.current.value.params);
    if (id !== undefined) {
        const entry = devices.value.find((device) => String(device.id) === String(id));
        if (entry) {
            ctx.router.goToState('devicedetails', {
                entry,
                getTableData: () => sortedDevices.value
            });
        }
    }
});
</script>

<template>
    <div class="settings-child-view settings-devices-view">
        <HelpIcon template="app/components/devices/list/help-devices-list.template.html" />
        <div v-if="loadFailed" class="settings-warning-banner" role="alert">
            <img src="/img/icons/ic_warning.svg" alt="" aria-hidden="true">
            <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.NOTIFICATION.LOAD_ERROR') }}</span>
            <button type="button" class="eb-button eb-button-secondary" @click="getAll(true)">
                {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.ACTION.REFRESH') }}
            </button>
        </div>
        <div class="settings-action-bar">
            <div class="settings-action-bar-left">
                <template v-if="!editMode">
                    <button type="button" class="eb-button eb-button-secondary" @click="reloadTable">
                        {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.ACTION.REFRESH') }}
                    </button>
                    <span class="settings-devices-export">
                        <span class="settings-muted">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.EXPORT.LABEL') }}</span>
                        <button type="button" class="eb-button eb-button-flat settings-devices-export-button" :disabled="exporting" @click="exportFormat('csv')">CSV</button>
                        <button type="button" class="eb-button eb-button-flat settings-devices-export-button" :disabled="exporting" @click="exportFormat('tsv')">TSV</button>
                        <button type="button" class="eb-button eb-button-flat settings-devices-export-button" :disabled="exporting" @click="exportFormat('xlsx')">XLSX</button>
                    </span>
                </template>
                <template v-else>
                    <button type="button" class="eb-button eb-button-danger-outline" :disabled="selectedDeletable.length === 0" @click="deleteSelected">
                        {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.ACTION.REMOVE', { num: selectedDeletable.length }) }}
                    </button>
                </template>
                <span v-if="loading" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
            </div>
            <div class="settings-action-bar-search">
                <label class="sr-only" for="device-search">{{ i18n.t('ADMINCONSOLE.TABLE.SEARCH_LABEL') }}</label>
                <input id="device-search" v-model="searchTerm" class="settings-input settings-input-search" type="search"
                       :placeholder="i18n.t('ADMINCONSOLE.TABLE.SEARCH_LABEL')">
            </div>
            <button type="button" class="eb-button eb-button-flat" @click="toggleEditMode">
                {{ i18n.t(editMode ? 'ADMINCONSOLE.TABLE.ACTION.CANCEL' : 'ADMINCONSOLE.TABLE.ACTION.EDIT') }}
            </button>
        </div>
        <div class="settings-devices-columns" role="group" :aria-label="i18n.t('ADMINCONSOLE.DEVICES_LIST.COLUMNS.LABEL')">
            <label v-for="definition in COLUMN_DEFINITIONS" :key="definition.key" class="settings-checkbox settings-devices-column-option">
                <input
                    type="checkbox"
                    :checked="columns[definition.key]"
                    :aria-disabled="isLastVisibleIdentifier(definition.key)"
                    :data-column="definition.key"
                    @change="onColumnChange(definition.key, $event)"
                >
                <span>{{ i18n.t(definition.labelKey) }}</span>
            </label>
            <button type="button" class="eb-button eb-button-flat settings-devices-columns-reset" @click="restoreDefaultColumns">
                {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.COLUMNS.RESTORE_DEFAULTS') }}
            </button>
        </div>
        <div class="settings-table-scroll">
            <table class="settings-table settings-devices-table">
                <thead>
                    <tr>
                        <th v-if="editMode" class="settings-col-check"></th>
                        <th aria-hidden="true"><img src="/img/icons/ic_computer_black.svg" alt="" class="settings-table-header-icon"></th>
                        <th v-if="columns.activation" data-column="activation" @click.self="changeOrder('enabled')" class="settings-sort-header" :aria-sort="ariaSort('enabled')">
                            <button type="button" class="settings-sort-button" @click="changeOrder('enabled')"
                                    :title="i18n.t('ADMINCONSOLE.DEVICES_LIST.TABLE.COLUMN.ENABLED')">
                                {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.TABLE.COLUMN.ENABLED') }}
                                <span class="settings-sort-indicator" aria-hidden="true">{{ sortIndicator('enabled') }}</span>
                            </button>
                        </th>
                        <th v-if="columns.ipv4" data-column="ipv4" class="hide-sm column-ipv4 settings-sort-header" @click.self="changeOrder('sortingKeyIpAddress')" :aria-sort="ariaSort('sortingKeyIpAddress')">
                            <button type="button" class="settings-sort-button" @click="changeOrder('sortingKeyIpAddress')">
                                {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.COLUMNS.IPV4') }}
                                <span class="settings-sort-indicator" aria-hidden="true">{{ sortIndicator('sortingKeyIpAddress') }}</span>
                            </button>
                        </th>
                        <th v-if="columns.ipv6" data-column="ipv6" class="hide-sm column-ipv6">
                            {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.COLUMNS.IPV6') }}
                        </th>
                        <th v-if="!columns.name" data-column="mobile-identifier" class="show-sm settings-devices-mobile-identifier-header">
                            {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.TABLE.COLUMN.IDENTIFIER') }}
                        </th>
                        <th v-if="columns.name" data-column="name" @click.self="changeOrder('name')" class="settings-sort-header" :aria-sort="ariaSort('name')">
                            <button type="button" class="settings-sort-button" @click="changeOrder('name')">
                                {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.TABLE.COLUMN.NAME') }}
                                <span class="settings-sort-indicator" aria-hidden="true">{{ sortIndicator('name') }}</span>
                            </button>
                        </th>
                        <th v-if="columns.hostname" data-column="hostname" class="hide-sm column-hostname">
                            {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.COLUMNS.HOSTNAME') }}
                        </th>
                        <th v-if="columns.manufacturer" data-column="manufacturer" class="hide-sm column-manufacturer">
                            {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.COLUMNS.MANUFACTURER') }}
                        </th>
                        <th data-column="current" @click.self="changeOrder('tmpIsCurrentDevice')" class="settings-sort-header" :aria-sort="ariaSort('tmpIsCurrentDevice')">
                            <button type="button" class="settings-sort-button" @click="changeOrder('tmpIsCurrentDevice')"
                                    :title="i18n.t('ADMINCONSOLE.DEVICES_LIST.TOOLTIP.GO_TO_CURRENT')"
                                    :aria-label="i18n.t('ADMINCONSOLE.DEVICES_LIST.TOOLTIP.GO_TO_CURRENT')">
                                <img src="/img/icons/ic_star_rate_black.svg" alt="" class="settings-table-header-icon">
                                <span class="settings-sort-indicator" aria-hidden="true">{{ sortIndicator('tmpIsCurrentDevice') }}</span>
                            </button>
                        </th>
                        <th v-if="columns.online" data-column="online" @click.self="changeOrder('isOnline')" class="settings-sort-header" :aria-sort="ariaSort('isOnline')">
                            <button type="button" class="settings-sort-button" @click="changeOrder('isOnline')">
                                {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.TABLE.COLUMN.STATUS') }}
                                <span class="settings-sort-indicator" aria-hidden="true">{{ sortIndicator('isOnline') }}</span>
                            </button>
                        </th>
                        <th @click.self="changeOrder('lastSeen')" class="settings-sort-header hide-sm" :aria-sort="ariaSort('lastSeen')">
                            <button type="button" class="settings-sort-button" @click="changeOrder('lastSeen')">
                                {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.TABLE.COLUMN.ONLINE') }}
                                <span class="settings-sort-indicator" aria-hidden="true">{{ sortIndicator('lastSeen') }}</span>
                            </button>
                        </th>
                        <th v-if="columns.user" data-column="user" class="hide-sm column-user settings-sort-header" @click.self="changeOrder('tmpUser')" :aria-sort="ariaSort('tmpUser')">
                            <button type="button" class="settings-sort-button" @click="changeOrder('tmpUser')">
                                {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.TABLE.COLUMN.USER_ASSIGN') }}
                                <span class="settings-sort-indicator" aria-hidden="true">{{ sortIndicator('tmpUser') }}</span>
                            </button>
                        </th>
                        <th v-if="columns.profile" data-column="profile" class="hide-sm column-profile">
                            {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.COLUMNS.PROFILE') }}
                        </th>
                    </tr>
                </thead>
                <tbody>
                    <tr v-if="sortedDevices.length === 0 && !loading">
                        <td :colspan="columnCount()" class="settings-empty">{{ i18n.t('ADMINCONSOLE.TABLE.EMPTY') }}</td>
                    </tr>
                    <tr
                        v-for="device in sortedDevices"
                        :key="String(device.id)"
                        class="settings-clickable-row"
                        @click="openDevice(device)"
                    >
                        <td v-if="editMode" class="settings-col-check" @click.stop>
                            <input v-model="device._checked" type="checkbox" :disabled="!isDeletable(device)" :aria-label="tableLabel(device)">
                        </td>
                        <td @click.stop>
                            <img v-if="device.isEblocker" src="/img/icons/eblocker.svg" alt="" aria-hidden="true" class="settings-table-icon"
                                 :title="i18n.t('ADMINCONSOLE.DEVICES_LIST.TOOLTIP.DEVICE_IS_EBLOCKER')">
                            <img v-else-if="device.isGateway" src="/img/icons/ic_router_black.svg" alt="" aria-hidden="true" class="settings-table-icon"
                                 :title="i18n.t('ADMINCONSOLE.DEVICES_LIST.TOOLTIP.DEVICE_IS_GATEWAY')">
                            <img v-else-if="device.paused" src="/img/icons/ic_pause_circle_outline.svg" alt="" aria-hidden="true" class="settings-table-icon"
                                 :title="i18n.t('ADMINCONSOLE.DEVICES_LIST.TOOLTIP.EBLOCKER_PAUSED')">
                            <img v-else src="/img/icons/ic_computer_black.svg" alt="" aria-hidden="true" class="settings-table-icon">
                        </td>
                        <td v-if="columns.activation" class="settings-device-activation" @click.stop>
                            <template v-if="!device.isEblocker && !device.isGateway">
                                <input type="checkbox" :checked="device.enabled === true"
                                       :aria-label="i18n.t(device.enabled ? 'ADMINCONSOLE.DEVICES_LIST.TOOLTIP.EBLOCKER_ENABLED' : 'ADMINCONSOLE.DEVICES_LIST.TOOLTIP.EBLOCKER_DISABLED')"
                                       @change="device.enabled = !device.enabled; onChangeEnabled(device)">
                            </template>
                            <span v-else class="settings-muted">–</span>
                        </td>
                        <td v-if="columns.ipv4" class="hide-sm column-ipv4">
                            <span v-if="ipv4Addresses(device)">{{ ipv4Addresses(device) }}</span>
                            <span v-else class="settings-muted">–</span>
                        </td>
                        <td v-if="columns.ipv6" class="hide-sm column-ipv6">
                            <span v-if="ipv6Addresses(device)">{{ ipv6Addresses(device) }}</span>
                            <span v-else class="settings-muted">–</span>
                        </td>
                        <td v-if="!columns.name" data-column="mobile-identifier" class="show-sm settings-devices-mobile-identifier">{{ mobileIdentifier(device) }}</td>
                        <td v-if="columns.name" data-column="name">{{ tableLabel(device) }}</td>
                        <td v-if="columns.hostname" class="hide-sm column-hostname">{{ deviceHostname(device) || '–' }}</td>
                        <td v-if="columns.manufacturer" class="hide-sm column-manufacturer">{{ device.vendor || device.manufacturer || '–' }}</td>
                        <td @click.stop>
                            <button v-if="device.isCurrentDevice" type="button" class="settings-icon-button" :title="i18n.t('ADMINCONSOLE.DEVICES_LIST.TOOLTIP.GO_TO_CURRENT')" @click="goToCurrentDevice">
                                <img src="/img/icons/ic_star_rate_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                            </button>
                        </td>
                        <td v-if="columns.online" class="settings-status-icons">
                            <img v-if="device.isOnline" src="/img/icons/ic_internet_connected_black_48px.svg" alt="" aria-hidden="true"
                                 class="settings-table-icon settings-icon-orange" :title="i18n.t('ADMINCONSOLE.DEVICES_LIST.TOOLTIP.ONLINE')">
                            <img v-else src="/img/icons/ic_internet_disconnected_black_48px.svg" alt="" aria-hidden="true"
                                 class="settings-table-icon settings-icon-off" :title="i18n.t('ADMINCONSOLE.DEVICES_LIST.TOOLTIP.OFFLINE')">
                            <template v-if="!device.isEblocker && !device.isGateway && (device.enabled || device.paused)">
                                <img v-if="sslEnabled && device.sslEnabled" src="/img/icons/ic_lock_black.svg" alt="" aria-hidden="true"
                                     class="settings-table-icon" :class="{ 'settings-icon-orange': !device.paused }"
                                     :title="i18n.t(device.paused ? 'ADMINCONSOLE.DEVICES_LIST.TOOLTIP.SSL_ENABLED_PAUSED' : 'ADMINCONSOLE.DEVICES_LIST.TOOLTIP.SSL_ENABLED')">
                                <img v-else-if="sslEnabled && !device.sslEnabled" src="/img/icons/ic_lock_outline_black.svg" alt="" aria-hidden="true"
                                     class="settings-table-icon settings-icon-off" :title="i18n.t('ADMINCONSOLE.DEVICES_LIST.TOOLTIP.SSL_DISABLED')">
                                <img v-else-if="!sslEnabled" src="/img/icons/ic_lock_outline_black.svg" alt="" aria-hidden="true"
                                     class="settings-table-icon settings-icon-off" :title="i18n.t('ADMINCONSOLE.DEVICES_LIST.TOOLTIP.SSL_DISABLED_GLOBAL')">
                            </template>
                            <template v-if="!device.isEblocker && !device.isGateway && mobileEnabled">
                                <img v-if="device.mobileState" src="/img/icons/ic_smartphone_black.svg" alt="" aria-hidden="true"
                                     class="settings-table-icon" :class="{ 'settings-icon-orange': device.isVpnClient }"
                                     :title="i18n.t(device.isVpnClient ? 'ADMINCONSOLE.DEVICES_LIST.TOOLTIP.MOBILE_CONNECTED' : 'ADMINCONSOLE.DEVICES_LIST.TOOLTIP.MOBILE_ON')">
                                <img v-else src="/img/icons/baseline-mobile_off.svg" alt="" aria-hidden="true"
                                     class="settings-table-icon" :title="i18n.t('ADMINCONSOLE.DEVICES_LIST.TOOLTIP.MOBILE_OFF')">
                            </template>
                            <template v-if="!device.isEblocker && !device.isGateway && device.useAnonymizationService">
                                <img v-if="device.routeThroughTor" src="/img/icons/ic_security.svg" alt="" aria-hidden="true"
                                     class="settings-table-icon settings-icon-orange" :title="i18n.t('ADMINCONSOLE.DEVICES_LIST.TOR_ACTIVE')">
                                <img v-else src="/img/icons/ic_security.svg" alt="" aria-hidden="true"
                                     class="settings-table-icon" :class="{ 'settings-icon-orange': device.vpnIsActuallyUp }"
                                     :title="i18n.t(device.vpnIsActuallyUp ? 'ADMINCONSOLE.DEVICES_LIST.VPN_ACTIVE' : 'ADMINCONSOLE.DEVICES_LIST.VPN_INACTIVE')">
                            </template>
                        </td>
                        <td class="hide-sm">{{ device.isOnline ? i18n.t('ADMINCONSOLE.DEVICES_LIST.TOOLTIP.ONLINE') : device.lastSeenString }}</td>
                        <td v-if="columns.user" class="hide-sm column-user">
                            <span v-if="device.assignedUser !== device.defaultSystemUser">{{ device.tmpUser ? i18n.t(String(device.tmpUser)) : getUserName(device.assignedUser) || '' }}</span>
                            <span v-else>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.UNASSIGNED') }}</span>
                        </td>
                        <td v-if="columns.profile" class="hide-sm column-profile">{{ deviceProfileName(device) || '–' }}</td>
                    </tr>
                </tbody>
            </table>
        </div>
    </div>
</template>

<style scoped>
.settings-devices-columns {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 6px 14px;
    margin-block: 8px 12px;
}
.settings-devices-column-option {
    margin: 0;
}
.settings-devices-export {
    display: inline-flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 4px;
}
.settings-devices-columns-reset {
    margin-inline-start: auto;
}
</style>
