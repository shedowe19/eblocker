<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import { getIdFromParam } from '../../router';
import type { DeviceListSortKey, DeviceListSortState } from '../../services/devices';
import type { DeviceData, UserData } from '../../types';
import { getDeviceDisplayName, ipAddressSortKey } from '../../services/utils';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const devices = ref<DeviceData[]>([]);
const users = ref<UserData[]>([]);
const loading = ref(false);
const loadFailed = ref(false);
const searchTerm = ref('');
const editMode = ref(false);
const sslEnabled = ref(false);
const mobileEnabled = ref(false);
const family = ctx.registration.hasProductKey('FAM');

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

const filteredDevices = computed(() => {
    const term = searchTerm.value.trim().toLowerCase();
    if (!term) {
        return devices.value;
    }
    return devices.value.filter((device) => ['name', 'vendor', 'hardwareAddress', 'displayIpAddresses', 'tmpUser']
        .some((prop) => String((device as Record<string, any>)[prop] || '').toLowerCase().includes(term)));
});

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

const sortedDevices = computed(() => sortDevices(filteredDevices.value));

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

const selectedDeletable = computed(() => filteredDevices.value.filter((device) => device._checked && isDeletable(device)));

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
        <div class="settings-table-scroll">
            <table class="settings-table settings-devices-table">
                <thead>
                    <tr>
                        <th v-if="editMode" class="settings-col-check"></th>
                        <th @click.self="changeOrder('enabled')" class="settings-sort-header" :aria-sort="ariaSort('enabled')">
                            <button type="button" class="settings-sort-button" @click="changeOrder('enabled')"
                                    :title="i18n.t('ADMINCONSOLE.DEVICES_LIST.TABLE.COLUMN.ENABLED')">
                                {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.TABLE.COLUMN.ENABLED') }}
                                <span class="settings-sort-indicator" aria-hidden="true">{{ sortIndicator('enabled') }}</span>
                            </button>
                        </th>
                        <th @click.self="changeOrder('sortingKeyIpAddress')" class="settings-sort-header hide-sm" :aria-sort="ariaSort('sortingKeyIpAddress')">
                            <button type="button" class="settings-sort-button" @click="changeOrder('sortingKeyIpAddress')">
                                {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.TABLE.COLUMN.IP') }}
                                <span class="settings-sort-indicator" aria-hidden="true">{{ sortIndicator('sortingKeyIpAddress') }}</span>
                            </button>
                        </th>
                        <th @click.self="changeOrder('name')" class="settings-sort-header" :aria-sort="ariaSort('name')">
                            <button type="button" class="settings-sort-button" @click="changeOrder('name')">
                                {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.TABLE.COLUMN.NAME') }}
                                <span class="settings-sort-indicator" aria-hidden="true">{{ sortIndicator('name') }}</span>
                            </button>
                        </th>
                        <th @click.self="changeOrder('tmpIsCurrentDevice')" class="settings-sort-header" :aria-sort="ariaSort('tmpIsCurrentDevice')">
                            <button type="button" class="settings-sort-button" @click="changeOrder('tmpIsCurrentDevice')"
                                    :title="i18n.t('ADMINCONSOLE.DEVICES_LIST.TOOLTIP.GO_TO_CURRENT')"
                                    :aria-label="i18n.t('ADMINCONSOLE.DEVICES_LIST.TOOLTIP.GO_TO_CURRENT')">
                                <img src="/img/icons/ic_star_rate_black.svg" alt="" class="settings-table-header-icon">
                                <span class="settings-sort-indicator" aria-hidden="true">{{ sortIndicator('tmpIsCurrentDevice') }}</span>
                            </button>
                        </th>
                        <th @click.self="changeOrder('isOnline')" class="settings-sort-header" :aria-sort="ariaSort('isOnline')">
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
                        <th @click.self="changeOrder('tmpUser')" v-if="family" class="settings-sort-header hide-sm" :aria-sort="ariaSort('tmpUser')">
                            <button type="button" class="settings-sort-button" @click="changeOrder('tmpUser')">
                                {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.TABLE.COLUMN.USER_ASSIGN') }}
                                <span class="settings-sort-indicator" aria-hidden="true">{{ sortIndicator('tmpUser') }}</span>
                            </button>
                        </th>
                    </tr>
                </thead>
                <tbody>
                    <tr v-if="sortedDevices.length === 0 && !loading">
                        <td :colspan="family ? 8 : 7" class="settings-empty">{{ i18n.t('ADMINCONSOLE.TABLE.EMPTY') }}</td>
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
                            <input v-else type="checkbox" :checked="device.enabled === true"
                                   :aria-label="i18n.t(device.enabled ? 'ADMINCONSOLE.DEVICES_LIST.TOOLTIP.EBLOCKER_ENABLED' : 'ADMINCONSOLE.DEVICES_LIST.TOOLTIP.EBLOCKER_DISABLED')"
                                   @change="device.enabled = !device.enabled; onChangeEnabled(device)">
                        </td>
                        <td class="hide-sm">
                            <span v-if="device.displayIpAddresses">{{ device.displayIpAddresses }}</span>
                            <span v-else class="settings-muted">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.DEVICE_NOT_CONNECTED') }}</span>
                        </td>
                        <td>{{ tableLabel(device) }}</td>
                        <td @click.stop>
                            <button v-if="device.isCurrentDevice" type="button" class="settings-icon-button" :title="i18n.t('ADMINCONSOLE.DEVICES_LIST.TOOLTIP.GO_TO_CURRENT')" @click="goToCurrentDevice">
                                <img src="/img/icons/ic_star_rate_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                            </button>
                        </td>
                        <td class="settings-status-icons">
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
                        <td v-if="family" class="hide-sm">
                            <span v-if="device.assignedUser !== device.defaultSystemUser">{{ device.tmpUser ? i18n.t(String(device.tmpUser)) : '' }}</span>
                            <span v-else>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.UNASSIGNED') }}</span>
                        </td>
                    </tr>
                </tbody>
            </table>
        </div>
    </div>
</template>
