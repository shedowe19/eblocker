<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, nextTick, onBeforeUnmount, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import { getIdFromParam } from '../../router';
import {
    BUILT_IN_VIEWS,
    COLUMN_DEFINITIONS,
    CUSTOM_VIEW_DEFINITION,
    DEFAULT_CUSTOM_VIEW_NAME,
    MAX_VIEW_NAME_LENGTH,
    applyDeviceView,
    cloneViewsState,
    discardDeviceDraft,
    isDeviceViewDirty,
    isLastVisibleIdentifier as isLastVisibleIdentifierFor,
    loadDeviceViews,
    normalizeCustomViewName,
    persistDeviceViews,
    resetDeviceViews,
    saveCustomView,
    toggleDeviceColumn,
    type DeviceColumnKey,
    type DeviceViewDefinition,
    type DeviceViewId,
    type DeviceViewsState
} from '../../services/deviceViews';
import type { DeviceListSortKey, DeviceListSortState } from '../../services/devices';
import { getDeviceDisplayName, ipAddressSortKey, isIpv4Address, isIpv6Address } from '../../services/utils';
import type { DeviceData, UserData, UserProfileData } from '../../types';
import HelpIcon from '../HelpIcon.vue';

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

const viewsState = ref<DeviceViewsState>(loadDeviceViews({ family }));
const columns = computed(() => viewsState.value.draft);
const dirty = computed(() => isDeviceViewDirty(viewsState.value));
const availableViews = computed<DeviceViewDefinition[]>(() => [
    ...BUILT_IN_VIEWS.filter((view) => !view.familyOnly || family),
    CUSTOM_VIEW_DEFINITION
]);
const activeViewLabel = computed(() => {
    const definition = availableViews.value.find((view) => view.id === viewsState.value.activeView)
        || BUILT_IN_VIEWS[BUILT_IN_VIEWS.length - 1];
    return viewLabel(definition);
});
const statusMessage = ref('');

function announce(message: string): void {
    statusMessage.value = '';
    void nextTick(() => {
        statusMessage.value = message;
    });
}

function viewLabel(view: DeviceViewDefinition): string {
    if (view.id === 'custom' && viewsState.value.custom.name !== DEFAULT_CUSTOM_VIEW_NAME) {
        return viewsState.value.custom.name;
    }
    return i18n.t(view.labelKey);
}

function customDisplayName(name: string): string {
    return name === DEFAULT_CUSTOM_VIEW_NAME ? i18n.t(CUSTOM_VIEW_DEFINITION.labelKey) : name;
}

function commitViews(next: DeviceViewsState): void {
    viewsState.value = next;
    persistDeviceViews(next);
}

function isLastVisibleIdentifier(key: DeviceColumnKey): boolean {
    return isLastVisibleIdentifierFor(viewsState.value.draft, key);
}

function toggleColumn(key: DeviceColumnKey, visible: boolean): void {
    const next = toggleDeviceColumn(viewsState.value, key, visible);
    if (next !== viewsState.value) {
        commitViews(next);
    }
}

function onColumnChange(key: DeviceColumnKey, event: Event): void {
    const input = event.target as HTMLInputElement;
    if (!input.checked && isLastVisibleIdentifier(key)) {
        input.checked = true;
        return;
    }
    toggleColumn(key, input.checked);
}

type OpenMenu = 'views' | 'export' | null;
const openMenu = ref<OpenMenu>(null);
const viewsOpen = computed(() => openMenu.value === 'views');
const exportOpen = computed(() => openMenu.value === 'export');
const columnsOpen = ref(false);
const viewsRoot = ref<HTMLElement | null>(null);
const viewsTrigger = ref<HTMLButtonElement | null>(null);
const viewsMenu = ref<HTMLElement | null>(null);
const exportRoot = ref<HTMLElement | null>(null);
const exportTrigger = ref<HTMLButtonElement | null>(null);
const exportMenu = ref<HTMLElement | null>(null);
const columnsRoot = ref<HTMLElement | null>(null);
const columnsTrigger = ref<HTMLButtonElement | null>(null);
const columnsPanel = ref<HTMLElement | null>(null);
const customNameInput = ref(DEFAULT_CUSTOM_VIEW_NAME);
let viewsSnapshot: DeviceViewsState | null = null;
let columnsSnapshot: DeviceViewsState | null = null;
const EXPORT_FORMATS: Array<'csv' | 'tsv' | 'xlsx'> = ['csv', 'tsv', 'xlsx'];

function menuItems(container: HTMLElement | null): HTMLElement[] {
    if (!container) {
        return [];
    }
    return Array.from(container.querySelectorAll<HTMLElement>('[role^="menuitem"]:not([disabled])'));
}

function focusMenuItem(container: HTMLElement | null, preferredIndex: number = 0): void {
    const items = menuItems(container);
    if (items.length === 0) {
        return;
    }
    const index = Math.max(0, Math.min(preferredIndex, items.length - 1));
    items[index].focus();
}

function closeViewsMenu(restore: boolean, returnFocus: boolean): void {
    if (openMenu.value !== 'views') {
        return;
    }
    openMenu.value = null;
    if (restore && viewsSnapshot) {
        commitViews(cloneViewsState(viewsSnapshot));
    }
    viewsSnapshot = null;
    if (returnFocus) {
        viewsTrigger.value?.focus();
    }
}

function closeExportMenu(returnFocus: boolean): void {
    if (openMenu.value !== 'export') {
        return;
    }
    openMenu.value = null;
    if (returnFocus) {
        exportTrigger.value?.focus();
    }
}

function openViewsMenu(): void {
    closeExportMenu(false);
    if (columnsOpen.value) {
        closeColumnsPanel(false, false);
    }
    viewsSnapshot = cloneViewsState(viewsState.value);
    openMenu.value = 'views';
    void nextTick(() => {
        const items = menuItems(viewsMenu.value);
        const activeIndex = items.findIndex((item) => item.getAttribute('aria-checked') === 'true');
        focusMenuItem(viewsMenu.value, activeIndex >= 0 ? activeIndex : 0);
    });
}

function openExportMenu(): void {
    closeViewsMenu(false, false);
    if (columnsOpen.value) {
        closeColumnsPanel(false, false);
    }
    openMenu.value = 'export';
    void nextTick(() => focusMenuItem(exportMenu.value, 0));
}

function closeColumnsPanel(restore: boolean, returnFocus: boolean): void {
    if (!columnsOpen.value) {
        return;
    }
    columnsOpen.value = false;
    if (restore && columnsSnapshot) {
        commitViews(cloneViewsState(columnsSnapshot));
    }
    columnsSnapshot = null;
    if (returnFocus) {
        columnsTrigger.value?.focus();
    }
}

function openColumnsPanel(): void {
    closeViewsMenu(false, false);
    closeExportMenu(false);
    columnsSnapshot = cloneViewsState(viewsState.value);
    customNameInput.value = viewsState.value.custom.name;
    columnsOpen.value = true;
    void nextTick(() => {
        const first = columnsPanel.value?.querySelector<HTMLInputElement>('input[type="checkbox"]');
        first?.focus();
    });
}

function toggleViewsMenu(): void {
    if (viewsOpen.value) {
        closeViewsMenu(true, true);
    } else {
        openViewsMenu();
    }
}

function toggleExportMenu(): void {
    if (exportOpen.value) {
        closeExportMenu(true);
    } else {
        openExportMenu();
    }
}

function toggleColumnsPanel(): void {
    if (columnsOpen.value) {
        closeColumnsPanel(true, true);
    } else {
        openColumnsPanel();
    }
}

function restoreFocusAfterDismiss(root: HTMLElement | null, trigger: HTMLButtonElement | null): void {
    const active = document.activeElement;
    if (!active || active === document.body || !document.contains(active) || (root && root.contains(active))) {
        trigger?.focus();
    }
}

function onDocumentClick(event: MouseEvent): void {
    const target = event.target as Node | null;
    if (viewsOpen.value && viewsRoot.value && target && !viewsRoot.value.contains(target)) {
        closeViewsMenu(true, false);
        restoreFocusAfterDismiss(viewsRoot.value, viewsTrigger.value);
    }
    if (exportOpen.value && exportRoot.value && target && !exportRoot.value.contains(target)) {
        closeExportMenu(false);
    }
    if (columnsOpen.value && columnsRoot.value && target && !columnsRoot.value.contains(target)) {
        closeColumnsPanel(true, false);
        restoreFocusAfterDismiss(columnsRoot.value, columnsTrigger.value);
    }
}

function handleMenuNavigation(event: KeyboardEvent, container: HTMLElement | null, close: () => void): boolean {
    if (event.key === 'Escape') {
        event.preventDefault();
        event.stopPropagation();
        close();
        return true;
    }
    if (event.key === 'ArrowDown' || event.key === 'ArrowUp' || event.key === 'Home' || event.key === 'End') {
        const items = menuItems(container);
        if (items.length === 0) {
            return false;
        }
        event.preventDefault();
        const currentIndex = items.indexOf(document.activeElement as HTMLElement);
        let nextIndex = currentIndex;
        if (event.key === 'ArrowDown') {
            nextIndex = currentIndex < 0 ? 0 : (currentIndex + 1) % items.length;
        } else if (event.key === 'ArrowUp') {
            nextIndex = currentIndex <= 0 ? items.length - 1 : currentIndex - 1;
        } else if (event.key === 'Home') {
            nextIndex = 0;
        } else {
            nextIndex = items.length - 1;
        }
        items[nextIndex].focus();
        return true;
    }
    return false;
}

function onViewsKeydown(event: KeyboardEvent): void {
    if (!viewsOpen.value) {
        return;
    }
    handleMenuNavigation(event, viewsMenu.value, () => closeViewsMenu(true, true));
}

function onExportKeydown(event: KeyboardEvent): void {
    if (!exportOpen.value) {
        return;
    }
    handleMenuNavigation(event, exportMenu.value, () => closeExportMenu(true));
}

function onColumnsKeydown(event: KeyboardEvent): void {
    if (!columnsOpen.value) {
        return;
    }
    if (event.key === 'Escape') {
        event.preventDefault();
        event.stopPropagation();
        closeColumnsPanel(true, true);
        return;
    }
    const target = event.target as HTMLElement | null;
    if (!target || !target.matches('input[type="checkbox"]')) {
        return;
    }
    if (event.key === 'Enter') {
        event.preventDefault();
        const input = target as HTMLInputElement;
        const key = input.dataset.column as DeviceColumnKey | undefined;
        if (key) {
            if (!input.checked || !isLastVisibleIdentifier(key)) {
                toggleColumn(key, !input.checked);
            }
        }
        return;
    }
    if (event.key === 'ArrowDown' || event.key === 'ArrowRight' || event.key === 'ArrowUp' || event.key === 'ArrowLeft') {
        const boxes = Array.from(columnsPanel.value?.querySelectorAll<HTMLInputElement>('input[type="checkbox"]') || []);
        const currentIndex = boxes.indexOf(target as HTMLInputElement);
        if (currentIndex === -1) {
            return;
        }
        event.preventDefault();
        const forward = event.key === 'ArrowDown' || event.key === 'ArrowRight';
        const nextIndex = forward
            ? (currentIndex + 1) % boxes.length
            : (currentIndex - 1 + boxes.length) % boxes.length;
        boxes[nextIndex].focus();
    }
}

function selectView(viewId: DeviceViewId): void {
    if (viewId === 'family' && !family) {
        return;
    }
    if (viewId === viewsState.value.activeView) {
        closeViewsMenu(false, true);
        return;
    }
    const apply = (): void => {
        commitViews(applyDeviceView(viewsState.value, viewId, family));
        closeViewsMenu(false, false);
        void nextTick(() => viewsTrigger.value?.focus());
    };
    if (dirty.value) {
        void ctx.dialogService.confirm({
            titleKey: 'ADMINCONSOLE.DEVICES_LIST.VIEWS.DISCARD_CONFIRM.TITLE',
            textKey: 'ADMINCONSOLE.DEVICES_LIST.VIEWS.DISCARD_CONFIRM.TEXT',
            okKey: 'ADMINCONSOLE.DEVICES_LIST.VIEWS.DISCARD_CONFIRM.OK',
            cancelKey: 'ADMINCONSOLE.DEVICES_LIST.VIEWS.DISCARD_CONFIRM.CANCEL',
            danger: true
        }).then(() => {
            apply();
        }).catch(() => {
            closeViewsMenu(true, true);
        });
        return;
    }
    apply();
}

function onSaveCurrentSelection(): void {
    const next = saveCustomView(viewsState.value, viewsState.value.custom.name);
    commitViews(next);
    closeViewsMenu(false, true);
    announce(i18n.t('ADMINCONSOLE.DEVICES_LIST.VIEWS.SAVED', { name: customDisplayName(next.custom.name) }));
}

function saveCustomFromPanel(): void {
    const name = normalizeCustomViewName(customNameInput.value);
    customNameInput.value = name;
    const next = saveCustomView(viewsState.value, name);
    commitViews(next);
    closeColumnsPanel(false, true);
    announce(i18n.t('ADMINCONSOLE.DEVICES_LIST.VIEWS.SAVED', { name: customDisplayName(next.custom.name) }));
}

function discardColumnsDraft(): void {
    commitViews(discardDeviceDraft(viewsState.value));
    columnsSnapshot = cloneViewsState(viewsState.value);
}

function restoreDefaultColumns(): void {
    const next = resetDeviceViews();
    commitViews(next);
    customNameInput.value = next.custom.name;
    closeColumnsPanel(false, true);
    announce(i18n.t('ADMINCONSOLE.DEVICES_LIST.VIEWS.RESET_DONE'));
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

function onExport(format: 'csv' | 'tsv' | 'xlsx'): void {
    closeExportMenu(true);
    void exportFormat(format);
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
    document.addEventListener('click', onDocumentClick);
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

onBeforeUnmount(() => {
    document.removeEventListener('click', onDocumentClick);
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
        <div class="settings-action-bar settings-devices-toolbar">
            <div class="settings-action-bar-left settings-devices-toolbar-left">
                <template v-if="!editMode">
                    <div ref="viewsRoot" class="settings-devices-disclosure" @keydown="onViewsKeydown">
                        <button
                            ref="viewsTrigger"
                            type="button"
                            class="eb-button eb-button-secondary settings-devices-views-trigger"
                            aria-haspopup="menu"
                            :aria-expanded="viewsOpen"
                            :aria-controls="viewsOpen ? 'device-views-menu' : undefined"
                            :disabled="loading || exporting"
                            @click="toggleViewsMenu"
                        >
                            <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.VIEWS.LABEL') }}: {{ activeViewLabel }}</span>
                            <span v-if="dirty" class="settings-devices-dirty-dot" aria-hidden="true">•</span>
                            <span v-if="dirty" class="sr-only">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.VIEWS.UNSAVED') }}</span>
                            <span class="settings-devices-caret" aria-hidden="true">▾</span>
                        </button>
                        <div
                            v-if="viewsOpen"
                            id="device-views-menu"
                            ref="viewsMenu"
                            class="settings-devices-panel settings-devices-views-menu"
                            role="menu"
                            :aria-label="i18n.t('ADMINCONSOLE.DEVICES_LIST.VIEWS.MENU_LABEL')"
                        >
                            <button
                                v-for="(view, index) in availableViews"
                                :key="view.id"
                                type="button"
                                role="menuitemradio"
                                :aria-checked="viewsState.activeView === view.id ? 'true' : 'false'"
                                :tabindex="index === 0 ? 0 : -1"
                                class="settings-devices-menu-item"
                                :class="{ 'is-active': viewsState.activeView === view.id }"
                                @click="selectView(view.id)"
                            >
                                <span class="settings-devices-radio" aria-hidden="true">{{ viewsState.activeView === view.id ? '●' : '○' }}</span>
                                <span class="settings-devices-menu-label">{{ viewLabel(view) }}</span>
                                <span v-if="view.id === 'custom' && dirty" class="settings-devices-dirty-flag">• {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.VIEWS.UNSAVED') }}</span>
                            </button>
                            <div class="settings-devices-menu-separator" role="separator"></div>
                            <button
                                type="button"
                                role="menuitem"
                                tabindex="-1"
                                class="settings-devices-menu-item settings-devices-save-current"
                                @click="onSaveCurrentSelection"
                            >
                                {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.VIEWS.SAVE_CURRENT') }}
                            </button>
                        </div>
                    </div>
                    <div ref="columnsRoot" class="settings-devices-disclosure" @keydown="onColumnsKeydown">
                        <button
                            ref="columnsTrigger"
                            type="button"
                            class="eb-button eb-button-secondary settings-devices-columns-trigger"
                            :aria-expanded="columnsOpen"
                            :aria-controls="columnsOpen ? 'device-columns-panel' : undefined"
                            :disabled="loading || exporting"
                            @click="toggleColumnsPanel"
                        >
                            <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.VIEWS.COLUMNS_BUTTON') }}</span>
                            <span v-if="dirty" class="settings-devices-dirty-dot" aria-hidden="true">•</span>
                            <span v-if="dirty" class="sr-only">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.VIEWS.UNSAVED') }}</span>
                            <span class="settings-devices-caret" aria-hidden="true">▾</span>
                        </button>
                        <div
                            v-if="columnsOpen"
                            id="device-columns-panel"
                            ref="columnsPanel"
                            class="settings-devices-panel settings-devices-columns"
                            role="group"
                            :aria-label="i18n.t('ADMINCONSOLE.DEVICES_LIST.COLUMNS.LABEL')"
                        >
                            <label
                                v-for="definition in COLUMN_DEFINITIONS"
                                :key="definition.key"
                                class="settings-checkbox settings-devices-column-option"
                                :class="{ 'is-disabled': isLastVisibleIdentifier(definition.key) }"
                            >
                                <input
                                    type="checkbox"
                                    :checked="columns[definition.key]"
                                    :aria-disabled="isLastVisibleIdentifier(definition.key) ? 'true' : 'false'"
                                    :title="isLastVisibleIdentifier(definition.key) ? i18n.t('ADMINCONSOLE.DEVICES_LIST.VIEWS.IDENTIFIER_HINT') : undefined"
                                    :data-column="definition.key"
                                    @change="onColumnChange(definition.key, $event)"
                                >
                                <span>{{ i18n.t(definition.labelKey) }}</span>
                            </label>
                            <div class="settings-devices-save-row">
                                <label class="settings-devices-view-name-label" for="device-view-name">
                                    {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.VIEWS.VIEW_NAME_LABEL') }}
                                </label>
                                <input
                                    id="device-view-name"
                                    v-model="customNameInput"
                                    class="settings-input settings-devices-view-name"
                                    type="text"
                                    autocomplete="off"
                                    :maxlength="MAX_VIEW_NAME_LENGTH"
                                    :placeholder="i18n.t('ADMINCONSOLE.DEVICES_LIST.VIEWS.VIEW_NAME_PLACEHOLDER')"
                                    @keydown.enter.prevent="saveCustomFromPanel"
                                >
                            </div>
                            <div class="settings-devices-panel-actions">
                                <button type="button" class="eb-button eb-button-primary settings-devices-save-view" @click="saveCustomFromPanel">
                                    {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.VIEWS.SAVE_VIEW') }}
                                </button>
                                <button type="button" class="eb-button eb-button-secondary settings-devices-discard-view" @click="discardColumnsDraft">
                                    {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.VIEWS.DISCARD') }}
                                </button>
                                <button type="button" class="eb-button eb-button-flat settings-devices-columns-reset" @click="restoreDefaultColumns">
                                    {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.COLUMNS.RESTORE_DEFAULTS') }}
                                </button>
                            </div>
                        </div>
                    </div>
                </template>
                <template v-else>
                    <button type="button" class="eb-button eb-button-danger-outline" :disabled="selectedDeletable.length === 0" @click="deleteSelected">
                        {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.ACTION.REMOVE', { num: selectedDeletable.length }) }}
                    </button>
                </template>
                <span v-if="loading" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
            </div>
            <div class="settings-action-bar-search settings-devices-search">
                <label class="sr-only" for="device-search">{{ i18n.t('ADMINCONSOLE.TABLE.SEARCH_LABEL') }}</label>
                <input id="device-search" v-model="searchTerm" class="settings-input settings-input-search" type="search"
                       :placeholder="i18n.t('ADMINCONSOLE.TABLE.SEARCH_LABEL')">
            </div>
            <div class="settings-action-bar-left settings-devices-toolbar-right">
                <div ref="exportRoot" class="settings-devices-disclosure" @keydown="onExportKeydown">
                    <button
                        ref="exportTrigger"
                        type="button"
                        class="eb-button eb-button-secondary settings-devices-export-trigger"
                        aria-haspopup="menu"
                        :aria-expanded="exportOpen"
                        :aria-controls="exportOpen ? 'device-export-menu' : undefined"
                        :disabled="exporting"
                        @click="toggleExportMenu"
                    >
                        <span>{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.EXPORT.BUTTON') }}</span>
                        <span class="settings-devices-caret" aria-hidden="true">▾</span>
                    </button>
                    <div
                        v-if="exportOpen"
                        id="device-export-menu"
                        ref="exportMenu"
                        class="settings-devices-panel settings-devices-export-menu"
                        role="menu"
                        :aria-label="i18n.t('ADMINCONSOLE.DEVICES_LIST.EXPORT.MENU_LABEL')"
                    >
                        <p class="settings-devices-export-note">{{ i18n.t('ADMINCONSOLE.DEVICES_LIST.EXPORT.ALL_HINT') }}</p>
                        <button
                            v-for="(format, index) in EXPORT_FORMATS"
                            :key="format"
                            type="button"
                            role="menuitem"
                            :tabindex="index === 0 ? 0 : -1"
                            class="settings-devices-menu-item settings-devices-export-button"
                            :title="i18n.t('ADMINCONSOLE.DEVICES_LIST.EXPORT.' + format.toUpperCase())"
                            :disabled="exporting"
                            @click="onExport(format)"
                        >
                            {{ format.toUpperCase() }}
                        </button>
                    </div>
                </div>
                <button
                    type="button"
                    class="eb-button eb-button-secondary settings-devices-refresh-button"
                    :disabled="loading || exporting"
                    @click="reloadTable"
                >
                    {{ i18n.t('ADMINCONSOLE.DEVICES_LIST.ACTION.REFRESH') }}
                </button>
                <button type="button" class="eb-button eb-button-flat settings-devices-edit-button" :disabled="exporting" @click="toggleEditMode">
                    {{ i18n.t(editMode ? 'ADMINCONSOLE.TABLE.ACTION.CANCEL' : 'ADMINCONSOLE.TABLE.ACTION.EDIT') }}
                </button>
            </div>
        </div>
        <p class="sr-only settings-devices-status" role="status" aria-live="polite">{{ statusMessage }}</p>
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
.settings-devices-toolbar {
    align-items: flex-start;
    gap: 8px 12px;
}
.settings-devices-toolbar-left,
.settings-devices-toolbar-right {
    flex-wrap: wrap;
    gap: 8px;
}
.settings-devices-toolbar-right {
    margin-inline-start: auto;
}
.settings-devices-search {
    flex: 1 1 180px;
    max-width: 360px;
    min-width: 140px;
}
.settings-devices-disclosure {
    position: relative;
}
.settings-devices-toolbar .eb-button {
    display: inline-flex;
    align-items: center;
    gap: 4px;
}
.settings-devices-toolbar .eb-button:focus-visible,
.settings-devices-panel button:focus-visible,
.settings-devices-panel input:focus-visible {
    outline: 2px solid var(--eb-focus-ring, #b54300);
    outline-offset: 2px;
}
.settings-devices-caret {
    font-size: 0.75em;
    line-height: 1;
}
.settings-devices-dirty-dot {
    color: var(--settings-orange, #b54300);
    font-weight: 700;
}
.settings-devices-panel {
    position: absolute;
    top: calc(100% + 4px);
    left: 0;
    z-index: 40;
    box-sizing: border-box;
    width: min(320px, calc(100vw - 24px));
    max-height: min(70dvh, 520px);
    overflow-y: auto;
    padding: 8px;
    border: 1px solid var(--settings-border, rgba(0, 0, 0, 0.14));
    border-radius: 6px;
    background: var(--settings-surface, #ffffff);
    color: var(--eb-text-primary, #1f2328);
    box-shadow: var(--eb-shadow-md, 0 6px 18px rgba(0, 0, 0, 0.18));
}
.settings-devices-views-menu {
    width: min(280px, calc(100vw - 24px));
}
.settings-devices-export-menu {
    left: auto;
    right: 0;
    width: min(250px, calc(100vw - 24px));
}
.settings-devices-menu-item {
    display: flex;
    align-items: center;
    gap: 8px;
    width: 100%;
    min-height: 36px;
    padding: 6px 10px;
    border: 0;
    border-radius: 4px;
    background: transparent;
    color: inherit;
    font: inherit;
    font-size: 0.92rem;
    text-align: left;
    cursor: pointer;
}
.settings-devices-menu-item:hover,
.settings-devices-menu-item:focus-visible {
    background: var(--eb-bg-hover, #e8edf3);
}
.settings-devices-menu-item.is-active {
    background: var(--eb-accent-soft, #fff1e7);
    font-weight: 600;
}
.settings-devices-menu-item:disabled {
    cursor: default;
    opacity: 0.55;
}
.settings-devices-radio {
    flex: 0 0 auto;
    width: 1em;
    color: var(--settings-orange, #b54300);
    font-size: 0.85em;
}
.settings-devices-menu-label {
    min-width: 0;
    overflow-wrap: anywhere;
}
.settings-devices-dirty-flag {
    margin-inline-start: auto;
    padding-inline-start: 8px;
    color: var(--settings-orange, #b54300);
    font-size: 0.78rem;
    font-weight: 600;
    white-space: nowrap;
}
.settings-devices-menu-separator {
    height: 1px;
    margin: 6px 4px;
    background: var(--settings-border, rgba(0, 0, 0, 0.14));
}
.settings-devices-save-current {
    color: var(--settings-orange, #b54300);
    font-weight: 600;
}
.settings-devices-export-note {
    margin: 0 0 6px;
    padding: 4px 8px 8px;
    border-bottom: 1px solid var(--settings-border, rgba(0, 0, 0, 0.14));
    color: var(--eb-text-secondary, #57606a);
    font-size: 0.8rem;
    line-height: 1.4;
}
.settings-devices-columns {
    display: flex;
    flex-direction: column;
    gap: 2px;
}
.settings-devices-column-option {
    display: flex;
    align-items: center;
    gap: 8px;
    min-height: 34px;
    margin: 0;
    padding: 2px 6px;
    border-radius: 4px;
    cursor: pointer;
}
.settings-devices-column-option:hover {
    background: var(--eb-bg-hover, #e8edf3);
}
.settings-devices-column-option.is-disabled {
    cursor: not-allowed;
}
.settings-devices-column-option input {
    width: 16px;
    height: 16px;
    margin: 0;
    accent-color: var(--settings-orange, #b54300);
}
.settings-devices-save-row {
    display: flex;
    flex-direction: column;
    gap: 4px;
    margin-top: 8px;
    padding-top: 8px;
    border-top: 1px solid var(--settings-border, rgba(0, 0, 0, 0.14));
}
.settings-devices-view-name-label {
    color: var(--eb-text-secondary, #57606a);
    font-size: 0.78rem;
    font-weight: 600;
}
.settings-devices-view-name {
    min-height: 36px;
    width: 100%;
}
.settings-devices-panel-actions {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
    margin-top: 8px;
}
.settings-devices-panel-actions .eb-button {
    flex: 1 1 auto;
    justify-content: center;
}
.settings-devices-columns-reset {
    flex-basis: 100%;
}
@media (max-width: 599px) {
    .settings-devices-toolbar {
        position: relative;
        gap: 8px;
    }
    .settings-devices-disclosure {
        position: static;
    }
    .settings-devices-search {
        order: 3;
        flex: 1 1 100%;
        max-width: none;
        min-width: 0;
    }
    .settings-devices-toolbar-left {
        order: 1;
    }
    .settings-devices-toolbar-right {
        order: 2;
    }
    .settings-devices-panel {
        top: calc(100% + 4px);
        left: 0;
        right: 0;
        width: auto;
        max-width: none;
    }
    .settings-devices-toolbar .eb-button {
        min-height: 44px;
    }
    .settings-devices-menu-item,
    .settings-devices-column-option {
        min-height: 44px;
    }
    .settings-devices-column-option input {
        width: 20px;
        height: 20px;
    }
    .settings-devices-view-name {
        min-height: 44px;
    }
}
@media (pointer: coarse) {
    .settings-devices-toolbar .eb-button,
    .settings-devices-menu-item,
    .settings-devices-column-option,
    .settings-devices-view-name {
        min-height: 44px;
    }
    .settings-devices-column-option input {
        width: 20px;
        height: 20px;
    }
}
</style>
