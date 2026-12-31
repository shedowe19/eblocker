export type DeviceColumnKey =
    | 'ipv4'
    | 'ipv6'
    | 'name'
    | 'hostname'
    | 'manufacturer'
    | 'user'
    | 'profile'
    | 'activation'
    | 'online';

export type DeviceColumnMap = Record<DeviceColumnKey, boolean>;

export type DeviceBuiltInViewId = 'compact' | 'network' | 'family' | 'all';
export type DeviceViewId = DeviceBuiltInViewId | 'custom';

export interface DeviceCustomView {
    name: string;
    columns: DeviceColumnMap;
}

export interface DeviceViewsState {
    version: 2;
    activeView: DeviceViewId;
    draft: DeviceColumnMap;
    custom: DeviceCustomView;
}

export interface DeviceColumnDefinition {
    key: DeviceColumnKey;
    labelKey: string;
    identifier?: boolean;
}

export interface DeviceViewDefinition {
    id: DeviceViewId;
    labelKey: string;
    familyOnly?: boolean;
    columns?: DeviceColumnMap;
}

export const DEVICES_COLUMNS_STORAGE_KEY_V1 = 'eblocker.settings.devices.columns.v1';
export const DEVICES_VIEWS_STORAGE_KEY = 'eblocker.settings.devices.views.v2';
export const DEFAULT_CUSTOM_VIEW_NAME = 'Benutzerdefiniert';
export const MAX_VIEW_NAME_LENGTH = 40;

export const COLUMN_DEFINITIONS: ReadonlyArray<DeviceColumnDefinition> = [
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

export const COLUMN_KEYS: DeviceColumnKey[] = COLUMN_DEFINITIONS.map((definition) => definition.key);
export const IDENTIFIER_KEYS: DeviceColumnKey[] = COLUMN_DEFINITIONS
    .filter((definition) => definition.identifier)
    .map((definition) => definition.key);

export const ALL_COLUMNS: DeviceColumnMap = {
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

function presetColumns(enabled: DeviceColumnKey[]): DeviceColumnMap {
    const columns: DeviceColumnMap = {
        ipv4: false,
        ipv6: false,
        name: false,
        hostname: false,
        manufacturer: false,
        user: false,
        profile: false,
        activation: false,
        online: false
    };
    enabled.forEach((key) => {
        columns[key] = true;
    });
    return columns;
}

export const VIEW_PRESETS: Record<DeviceBuiltInViewId, DeviceColumnMap> = {
    compact: presetColumns(['ipv4', 'name', 'online']),
    network: presetColumns(['ipv4', 'ipv6', 'name', 'hostname', 'manufacturer', 'online']),
    family: presetColumns(['name', 'user', 'profile', 'activation', 'online']),
    all: presetColumns(COLUMN_KEYS)
};

export const BUILT_IN_VIEWS: ReadonlyArray<DeviceViewDefinition> = [
    { id: 'compact', labelKey: 'ADMINCONSOLE.DEVICES_LIST.VIEWS.COMPACT', columns: VIEW_PRESETS.compact },
    { id: 'network', labelKey: 'ADMINCONSOLE.DEVICES_LIST.VIEWS.NETWORK', columns: VIEW_PRESETS.network },
    { id: 'family', labelKey: 'ADMINCONSOLE.DEVICES_LIST.VIEWS.FAMILY', familyOnly: true, columns: VIEW_PRESETS.family },
    { id: 'all', labelKey: 'ADMINCONSOLE.DEVICES_LIST.VIEWS.ALL', columns: VIEW_PRESETS.all }
];

export const CUSTOM_VIEW_DEFINITION: DeviceViewDefinition = {
    id: 'custom',
    labelKey: 'ADMINCONSOLE.DEVICES_LIST.VIEWS.CUSTOM'
};

export function normalizeColumns(input: unknown): DeviceColumnMap {
    const result: DeviceColumnMap = { ...ALL_COLUMNS };
    if (input && typeof input === 'object' && !Array.isArray(input)) {
        const values = input as Record<string, unknown>;
        COLUMN_KEYS.forEach((key) => {
            if (typeof values[key] === 'boolean') {
                result[key] = values[key] as boolean;
            }
        });
    }
    if (!IDENTIFIER_KEYS.some((key) => result[key])) {
        result.name = true;
    }
    return result;
}

export function columnsEqual(left: DeviceColumnMap, right: DeviceColumnMap): boolean {
    return COLUMN_KEYS.every((key) => left[key] === right[key]);
}

export function normalizeCustomViewName(value: unknown): string {
    if (typeof value !== 'string') {
        return DEFAULT_CUSTOM_VIEW_NAME;
    }
    const trimmed = value.trim().slice(0, MAX_VIEW_NAME_LENGTH).trim();
    return trimmed.length > 0 ? trimmed : DEFAULT_CUSTOM_VIEW_NAME;
}

export function isLastVisibleIdentifier(columns: DeviceColumnMap, key: DeviceColumnKey): boolean {
    const definition = COLUMN_DEFINITIONS.find((entry) => entry.key === key);
    if (!definition || !definition.identifier || !columns[key]) {
        return false;
    }
    return IDENTIFIER_KEYS
        .filter((identifierKey) => identifierKey !== key)
        .every((identifierKey) => !columns[identifierKey]);
}

function isDeviceViewId(value: unknown): value is DeviceViewId {
    return value === 'compact' || value === 'network' || value === 'family'
        || value === 'all' || value === 'custom';
}

function isViewsV2(input: unknown): input is Record<string, unknown> {
    return !!input && typeof input === 'object' && !Array.isArray(input)
        && (input as Record<string, unknown>).version === 2;
}

export function createDefaultViewsState(): DeviceViewsState {
    return {
        version: 2,
        activeView: 'all',
        draft: { ...ALL_COLUMNS },
        custom: {
            name: DEFAULT_CUSTOM_VIEW_NAME,
            columns: { ...ALL_COLUMNS }
        }
    };
}

export function cloneViewsState(state: DeviceViewsState): DeviceViewsState {
    return {
        version: 2,
        activeView: state.activeView,
        draft: { ...state.draft },
        custom: {
            name: state.custom.name,
            columns: { ...state.custom.columns }
        }
    };
}

function normalizeViewsV2(input: Record<string, unknown>, family: boolean): DeviceViewsState {
    let activeView: DeviceViewId = isDeviceViewId(input.activeView) ? input.activeView : 'all';
    if (activeView === 'family' && !family) {
        activeView = 'all';
    }
    const customInput = input.custom && typeof input.custom === 'object' && !Array.isArray(input.custom)
        ? input.custom as Record<string, unknown>
        : {};
    const custom: DeviceCustomView = {
        name: normalizeCustomViewName(customInput.name),
        columns: normalizeColumns(customInput.columns)
    };
    const draft = activeView === 'custom'
        ? normalizeColumns(input.draft)
        : { ...VIEW_PRESETS[activeView] };
    return {
        version: 2,
        activeView,
        draft,
        custom
    };
}

function resolveStorage(storage: Storage | null | undefined): Storage | null {
    if (storage !== undefined) {
        return storage;
    }
    try {
        return typeof localStorage !== 'undefined' ? localStorage : null;
    } catch (e) {
        return null;
    }
}

function readStorage(storage: Storage | null, key: string): string | null {
    if (!storage) {
        return null;
    }
    try {
        return storage.getItem(key);
    } catch (e) {
        return null;
    }
}

function writeStorage(storage: Storage | null, key: string, value: string): void {
    if (!storage) {
        return;
    }
    try {
        storage.setItem(key, value);
    } catch (e) {
        // Storage may be unavailable or full; the state still applies to this session.
    }
}

export function readDeviceViewsState(storage: Storage | null, family: boolean): DeviceViewsState {
    const storedV2 = readStorage(storage, DEVICES_VIEWS_STORAGE_KEY);
    if (storedV2 !== null) {
        try {
            const parsed = JSON.parse(storedV2);
            if (isViewsV2(parsed)) {
                return normalizeViewsV2(parsed, family);
            }
        } catch (e) {
            // Fall through to legacy migration / defaults.
        }
    }
    const storedV1 = readStorage(storage, DEVICES_COLUMNS_STORAGE_KEY_V1);
    if (storedV1 !== null) {
        try {
            const parsed = JSON.parse(storedV1);
            if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
                const columns = normalizeColumns(parsed);
                if (!columnsEqual(columns, ALL_COLUMNS)) {
                    return {
                        version: 2,
                        activeView: 'custom',
                        draft: { ...columns },
                        custom: {
                            name: DEFAULT_CUSTOM_VIEW_NAME,
                            columns: { ...columns }
                        }
                    };
                }
            }
        } catch (e) {
            // Malformed legacy storage falls back to defaults without throwing.
        }
    }
    return createDefaultViewsState();
}

export interface LoadDeviceViewsOptions {
    family: boolean;
    storage?: Storage | null;
}

export function loadDeviceViews(options: LoadDeviceViewsOptions): DeviceViewsState {
    const storage = resolveStorage(options.storage);
    const state = readDeviceViewsState(storage, options.family);
    persistDeviceViews(state, storage);
    return state;
}

export function persistDeviceViews(state: DeviceViewsState, storage?: Storage | null): void {
    const target = resolveStorage(storage);
    writeStorage(target, DEVICES_VIEWS_STORAGE_KEY, JSON.stringify({
        version: 2,
        activeView: state.activeView,
        draft: state.draft,
        custom: {
            name: state.custom.name,
            columns: state.custom.columns
        }
    }));
}

export function isDeviceViewDirty(state: DeviceViewsState): boolean {
    return state.activeView === 'custom' && !columnsEqual(state.draft, state.custom.columns);
}

export function applyDeviceView(state: DeviceViewsState, viewId: DeviceViewId, family: boolean): DeviceViewsState {
    if (viewId === 'family' && !family) {
        return state;
    }
    const draft = viewId === 'custom'
        ? normalizeColumns(state.custom.columns)
        : { ...VIEW_PRESETS[viewId] };
    return {
        version: 2,
        activeView: viewId,
        draft,
        custom: {
            name: state.custom.name,
            columns: { ...state.custom.columns }
        }
    };
}

export function toggleDeviceColumn(state: DeviceViewsState, key: DeviceColumnKey, visible: boolean): DeviceViewsState {
    const base = state.activeView === 'custom' ? state.draft : VIEW_PRESETS[state.activeView];
    if (!visible && isLastVisibleIdentifier(base, key)) {
        return state;
    }
    const draft = normalizeColumns({ ...base, [key]: visible });
    return {
        version: 2,
        activeView: 'custom',
        draft,
        custom: {
            name: state.custom.name,
            columns: { ...state.custom.columns }
        }
    };
}

export function saveCustomView(state: DeviceViewsState, name: string | undefined): DeviceViewsState {
    return {
        version: 2,
        activeView: 'custom',
        draft: { ...state.draft },
        custom: {
            name: normalizeCustomViewName(name),
            columns: { ...state.draft }
        }
    };
}

export function discardDeviceDraft(state: DeviceViewsState): DeviceViewsState {
    const draft = state.activeView === 'custom'
        ? normalizeColumns(state.custom.columns)
        : { ...VIEW_PRESETS[state.activeView] };
    return {
        version: 2,
        activeView: state.activeView,
        draft,
        custom: {
            name: state.custom.name,
            columns: { ...state.custom.columns }
        }
    };
}

export function resetDeviceViews(): DeviceViewsState {
    const state = createDefaultViewsState();
    return state;
}
