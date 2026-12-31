import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick } from 'vue';
import SettingsApp from '../settings/App.vue';
import { createMockFetch, setLocation, setWindowWidth, settle, type MockHandler, type MockResponseSpec } from './helpers';
import { makeSettingsRoutes, settingsFallback, settleSettings } from './settings-helpers';
import {
    ALL_COLUMNS,
    BUILT_IN_VIEWS,
    COLUMN_DEFINITIONS,
    CUSTOM_VIEW_DEFINITION,
    DEFAULT_CUSTOM_VIEW_NAME,
    DEVICES_COLUMNS_STORAGE_KEY_V1,
    DEVICES_VIEWS_STORAGE_KEY,
    VIEW_PRESETS,
    applyDeviceView,
    cloneViewsState,
    createDefaultViewsState,
    discardDeviceDraft,
    isDeviceViewDirty,
    isLastVisibleIdentifier,
    loadDeviceViews,
    normalizeColumns,
    persistDeviceViews,
    resetDeviceViews,
    saveCustomView,
    toggleDeviceColumn,
    type DeviceColumnMap
} from '../settings/services/deviceViews';

class MemoryStorage {
    private items = new Map<string, string>();

    get length(): number {
        return this.items.size;
    }

    clear(): void {
        this.items.clear();
    }

    getItem(key: string): string | null {
        return this.items.has(key) ? this.items.get(key)! : null;
    }

    key(index: number): string | null {
        return Array.from(this.items.keys())[index] ?? null;
    }

    removeItem(key: string): void {
        this.items.delete(key);
    }

    setItem(key: string, value: string): void {
        this.items.set(key, String(value));
    }

    raw(key: string): string | null {
        return this.getItem(key);
    }
}

const COMPACT = { ipv4: true, ipv6: false, name: true, hostname: false, manufacturer: false, user: false, profile: false, activation: false, online: true };
const NETWORK = { ipv4: true, ipv6: true, name: true, hostname: true, manufacturer: true, user: false, profile: false, activation: false, online: true };
const FAMILY = { ipv4: false, ipv6: false, name: true, hostname: false, manufacturer: false, user: true, profile: true, activation: true, online: true };

describe('Device views model', () => {
    it('defines the exact built-in view column sets and always keeps the name column', () => {
        expect(COLUMN_DEFINITIONS.map((definition) => definition.key)).toEqual([
            'ipv4', 'ipv6', 'name', 'hostname', 'manufacturer', 'user', 'profile', 'activation', 'online'
        ]);
        expect(VIEW_PRESETS.compact).toEqual(COMPACT);
        expect(VIEW_PRESETS.network).toEqual(NETWORK);
        expect(VIEW_PRESETS.family).toEqual(FAMILY);
        expect(VIEW_PRESETS.all).toEqual(ALL_COLUMNS);
        Object.values(VIEW_PRESETS).forEach((columns) => expect(columns.name).toBe(true));
        expect(BUILT_IN_VIEWS.map((view) => view.id)).toEqual(['compact', 'network', 'family', 'all']);
        expect(BUILT_IN_VIEWS.find((view) => view.id === 'family')!.familyOnly).toBe(true);
        expect(CUSTOM_VIEW_DEFINITION.id).toBe('custom');
    });

    it('normalizes columns with the identifier invariant including name', () => {
        expect(normalizeColumns({ name: true, ipv4: false, ipv6: false }))
            .toMatchObject({ name: true, ipv4: false, ipv6: false });
        expect(normalizeColumns({ name: false, ipv4: false, ipv6: false, hostname: false }))
            .toMatchObject({ name: true, ipv4: false, ipv6: false, hostname: false });
        expect(normalizeColumns({ name: false, ipv4: true, ipv6: false }))
            .toMatchObject({ name: false, ipv4: true, ipv6: false });
        expect(normalizeColumns({ ipv6: true, name: false, ipv4: false }))
            .toMatchObject({ name: false, ipv4: false, ipv6: true });
        expect(normalizeColumns(undefined)).toEqual(ALL_COLUMNS);
        expect(normalizeColumns('broken')).toEqual(ALL_COLUMNS);

        const nameOnly: DeviceColumnMap = { ...ALL_COLUMNS, ipv4: false, ipv6: false };
        expect(isLastVisibleIdentifier(nameOnly, 'name')).toBe(true);
        expect(isLastVisibleIdentifier(nameOnly, 'ipv4')).toBe(false);
        const ipv4Only: DeviceColumnMap = { ...ALL_COLUMNS, name: false, ipv6: false };
        expect(isLastVisibleIdentifier(ipv4Only, 'ipv4')).toBe(true);
        expect(isLastVisibleIdentifier(ipv4Only, 'ipv6')).toBe(false);
        expect(isLastVisibleIdentifier(ALL_COLUMNS, 'name')).toBe(false);
        expect(isLastVisibleIdentifier(nameOnly, 'hostname')).toBe(false);
    });

    it('migrates v1 storage to v2 once and keeps the v1 key untouched', () => {
        const subset = { ipv4: true, ipv6: false, name: true, hostname: false, manufacturer: true, user: false, profile: true, activation: true, online: false };
        const storage = new MemoryStorage();
        storage.setItem(DEVICES_COLUMNS_STORAGE_KEY_V1, JSON.stringify(subset));
        const state = loadDeviceViews({ family: true, storage: storage as unknown as Storage });
        expect(state.activeView).toBe('custom');
        expect(state.draft).toEqual(subset);
        expect(state.custom).toEqual({ name: DEFAULT_CUSTOM_VIEW_NAME, columns: subset });
        expect(isDeviceViewDirty(state)).toBe(false);
        expect(storage.getItem(DEVICES_COLUMNS_STORAGE_KEY_V1)).toBe(JSON.stringify(subset));
        const stored = JSON.parse(storage.getItem(DEVICES_VIEWS_STORAGE_KEY)!);
        expect(Object.keys(stored).sort()).toEqual(['activeView', 'custom', 'draft', 'version']);
        expect(stored).toEqual({ version: 2, activeView: 'custom', draft: subset, custom: { name: DEFAULT_CUSTOM_VIEW_NAME, columns: subset } });

        const allTrueStorage = new MemoryStorage();
        allTrueStorage.setItem(DEVICES_COLUMNS_STORAGE_KEY_V1, JSON.stringify(ALL_COLUMNS));
        const allState = loadDeviceViews({ family: true, storage: allTrueStorage as unknown as Storage });
        expect(allState.activeView).toBe('all');
        expect(allState.draft).toEqual(ALL_COLUMNS);
        expect(allState.custom).toEqual({ name: DEFAULT_CUSTOM_VIEW_NAME, columns: ALL_COLUMNS });
        expect(JSON.parse(allTrueStorage.getItem(DEVICES_VIEWS_STORAGE_KEY)!).activeView).toBe('all');

        const noIdentifierStorage = new MemoryStorage();
        noIdentifierStorage.setItem(DEVICES_COLUMNS_STORAGE_KEY_V1, JSON.stringify({
            ipv4: false, ipv6: false, name: false, hostname: false, manufacturer: false, user: false, profile: false, activation: false, online: false
        }));
        const noIdentifierState = loadDeviceViews({ family: true, storage: noIdentifierStorage as unknown as Storage });
        expect(noIdentifierState.activeView).toBe('custom');
        expect(noIdentifierState.draft).toMatchObject({ name: true, ipv4: false, ipv6: false, hostname: false });

        for (const malformed of ['{not json', '[]', 'null', '"text"', JSON.stringify({ ipv4: 'yes' })]) {
            const malformedStorage = new MemoryStorage();
            malformedStorage.setItem(DEVICES_COLUMNS_STORAGE_KEY_V1, malformed);
            const malformedState = loadDeviceViews({ family: true, storage: malformedStorage as unknown as Storage });
            expect(malformedState.activeView).toBe('all');
            expect(malformedState.draft).toEqual(ALL_COLUMNS);
            expect(JSON.parse(malformedStorage.getItem(DEVICES_VIEWS_STORAGE_KEY)!).version).toBe(2);
        }

        const emptyStorage = new MemoryStorage();
        expect(loadDeviceViews({ family: true, storage: emptyStorage as unknown as Storage }).activeView).toBe('all');
    });

    it('normalizes stored v2 data, prefers v2 over v1 and handles family availability', () => {
        const storage = new MemoryStorage();
        storage.setItem(DEVICES_COLUMNS_STORAGE_KEY_V1, JSON.stringify(COMPACT));
        storage.setItem(DEVICES_VIEWS_STORAGE_KEY, JSON.stringify({
            version: 2,
            activeView: 'family',
            draft: { ...ALL_COLUMNS, hostname: false },
            custom: { name: '  Meine Ansicht  ', columns: { ipv4: false, ipv6: false, name: true, hostname: false } }
        }));
        const withFamily = loadDeviceViews({ family: true, storage: storage as unknown as Storage });
        expect(withFamily.activeView).toBe('family');
        expect(withFamily.draft).toEqual(FAMILY);
        expect(withFamily.custom.name).toBe('Meine Ansicht');
        expect(withFamily.custom.columns).toMatchObject({ ipv4: false, ipv6: false, name: true, hostname: false, manufacturer: true });

        const withoutFamily = loadDeviceViews({ family: false, storage: storage as unknown as Storage });
        expect(withoutFamily.activeView).toBe('all');
        expect(withoutFamily.draft).toEqual(ALL_COLUMNS);

        const customStorage = new MemoryStorage();
        customStorage.setItem(DEVICES_VIEWS_STORAGE_KEY, JSON.stringify({
            version: 2,
            activeView: 'custom',
            draft: { ipv4: true, ipv6: false, name: true, hostname: true, manufacturer: false, user: false, profile: false, activation: false, online: true },
            custom: { name: '', columns: { ipv4: true, ipv6: false, name: true, hostname: false } }
        }));
        const custom = loadDeviceViews({ family: true, storage: customStorage as unknown as Storage });
        expect(custom.activeView).toBe('custom');
        expect(custom.custom.name).toBe(DEFAULT_CUSTOM_VIEW_NAME);
        expect(custom.draft.hostname).toBe(true);
        expect(custom.custom.columns.hostname).toBe(false);
        expect(isDeviceViewDirty(custom)).toBe(true);

        const unknownView = new MemoryStorage();
        unknownView.setItem(DEVICES_VIEWS_STORAGE_KEY, JSON.stringify({ version: 2, activeView: 'nope', draft: {}, custom: null }));
        const normalized = loadDeviceViews({ family: true, storage: unknownView as unknown as Storage });
        expect(normalized.activeView).toBe('all');
        expect(normalized.draft).toEqual(ALL_COLUMNS);
        expect(normalized.custom.name).toBe(DEFAULT_CUSTOM_VIEW_NAME);

        const brokenV2 = new MemoryStorage();
        brokenV2.setItem(DEVICES_COLUMNS_STORAGE_KEY_V1, JSON.stringify(COMPACT));
        brokenV2.setItem(DEVICES_VIEWS_STORAGE_KEY, '{broken');
        const migrated = loadDeviceViews({ family: true, storage: brokenV2 as unknown as Storage });
        expect(migrated.activeView).toBe('custom');
        expect(migrated.draft).toEqual(COMPACT);
    });

    it('keeps state in memory when storage throws or is absent', () => {
        const throwingStorage = {
            getItem: () => { throw new Error('denied'); },
            setItem: () => { throw new Error('quota'); }
        } as unknown as Storage;
        expect(() => loadDeviceViews({ family: true, storage: throwingStorage })).not.toThrow();
        const state = loadDeviceViews({ family: true, storage: throwingStorage });
        expect(state.activeView).toBe('all');
        expect(() => persistDeviceViews(state, throwingStorage)).not.toThrow();
        expect(loadDeviceViews({ family: true, storage: null }).activeView).toBe('all');
    });

    it('applies view selection, toggling, saving, discarding, resetting and dirty tracking', () => {
        let state = createDefaultViewsState();
        expect(isDeviceViewDirty(state)).toBe(false);

        state = applyDeviceView(state, 'compact', true);
        expect(state.activeView).toBe('compact');
        expect(state.draft).toEqual(COMPACT);
        expect(state.custom.columns).toEqual(ALL_COLUMNS);
        expect(applyDeviceView(state, 'family', false)).toBe(state);

        const toggled = toggleDeviceColumn(state, 'hostname', true);
        expect(toggled.activeView).toBe('custom');
        expect(toggled.draft).toEqual({ ...COMPACT, hostname: true });
        expect(toggled.custom.columns).toEqual(ALL_COLUMNS);
        expect(VIEW_PRESETS.compact).toEqual(COMPACT);
        expect(isDeviceViewDirty(toggled)).toBe(true);
        const ipWithoutV4 = toggleDeviceColumn(state, 'ipv4', false);
        expect(ipWithoutV4.draft).toMatchObject({ name: true, ipv4: false, ipv6: false, online: true });
        expect(toggleDeviceColumn(ipWithoutV4, 'name', false)).toBe(ipWithoutV4);
        expect(toggleDeviceColumn(state, 'online', false)).not.toBe(state);

        const saved = saveCustomView(toggled, '  Mein Blick  ');
        expect(saved.activeView).toBe('custom');
        expect(saved.custom).toEqual({ name: 'Mein Blick', columns: { ...COMPACT, hostname: true } });
        expect(isDeviceViewDirty(saved)).toBe(false);
        expect(JSON.parse(JSON.stringify(saved))).toEqual(saved);

        const withDefaultName = saveCustomView(toggled, '   ');
        expect(withDefaultName.custom.name).toBe(DEFAULT_CUSTOM_VIEW_NAME);
        const truncated = saveCustomView(toggled, 'x'.repeat(60));
        expect(truncated.custom.name).toHaveLength(40);

        const dirtyAgain = toggleDeviceColumn(saved, 'profile', true);
        expect(isDeviceViewDirty(dirtyAgain)).toBe(true);
        const discarded = discardDeviceDraft(dirtyAgain);
        expect(discarded.activeView).toBe('custom');
        expect(discarded.draft).toEqual(saved.custom.columns);
        expect(isDeviceViewDirty(discarded)).toBe(false);

        const preservedDraft = applyDeviceView(dirtyAgain, 'network', true);
        expect(preservedDraft.draft).toEqual(NETWORK);
        const fromPreset = discardDeviceDraft(preservedDraft);
        expect(fromPreset.draft).toEqual(NETWORK);

        const reset = resetDeviceViews();
        expect(reset.activeView).toBe('all');
        expect(reset.draft).toEqual(ALL_COLUMNS);
        expect(reset.custom).toEqual({ name: DEFAULT_CUSTOM_VIEW_NAME, columns: ALL_COLUMNS });

        const cloned = cloneViewsState(dirtyAgain);
        cloned.draft.ipv4 = false;
        cloned.custom.columns.ipv6 = false;
        expect(dirtyAgain.draft.ipv4).toBe(true);
        expect(dirtyAgain.custom.columns.ipv6).toBe(false);

        const persistenceStorage = new MemoryStorage();
        persistDeviceViews(saved, persistenceStorage as unknown as Storage);
        expect(JSON.parse(persistenceStorage.getItem(DEVICES_VIEWS_STORAGE_KEY)!)).toEqual({
            version: 2, activeView: 'custom', draft: saved.draft, custom: saved.custom
        });
    });
});

function blobResponse(blob: Blob, headers: Record<string, string> = {}): Response {
    return {
        ok: true,
        status: 200,
        statusText: 'OK',
        headers: new Headers(headers),
        blob: async () => blob,
        arrayBuffer: async () => new ArrayBuffer(0),
        text: async () => ''
    } as unknown as Response;
}

const USERS = [
    { id: 2, name: 'Standard', userRole: 'OTHER', associatedProfileId: 1, system: true, nameKey: 'SHARED.USER.NAME.STANDARD_USER' },
    { id: 3, name: 'Alice', userRole: 'PARENT', associatedProfileId: 1, system: false, nameKey: 'PARENTAL_CONTROL_USER_NAME' }
];
const PROFILES = [{ id: 1, name: 'Kids' }];

function makeDevices() {
    return [
        {
            id: 1, name: 'Laptop', hostname: 'laptop.lan', vendor: 'Acme', hardwareAddress: 'aa:bb:cc:dd:ee:01',
            ipAddresses: ['192.168.3.50', 'fec0::50'], isOnline: true, enabled: true, paused: false,
            assignedUser: 3, operatingUser: 3, defaultSystemUser: 2, isCurrentDevice: true,
            sslEnabled: true, filterMode: 'AUTOMATIC', domainRecordingEnabled: true,
            useAnonymizationService: false, routeThroughTor: false, isEblocker: false, isGateway: false
        },
        {
            id: 2, name: 'Phone', hostname: 'phone.lan', vendor: 'PhoneCo', hardwareAddress: 'aa:bb:cc:dd:ee:02',
            ipAddresses: ['192.168.3.51'], isOnline: false, enabled: true, paused: false,
            assignedUser: 2, operatingUser: 2, defaultSystemUser: 2,
            sslEnabled: true, filterMode: 'AUTOMATIC', domainRecordingEnabled: false,
            useAnonymizationService: false, routeThroughTor: false, isEblocker: false, isGateway: false
        }
    ];
}

const ALL_DYNAMIC_COLUMNS = ['activation', 'hostname', 'ipv4', 'ipv6', 'manufacturer', 'name', 'online', 'profile', 'user'];

describe('Settings device list views and compact toolbar', () => {
    let wrapper: VueWrapper | undefined;

    beforeEach(() => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(2026, 11, 18, 12, 0, 0));
        setWindowWidth(1300);
        vi.spyOn(console, 'info').mockImplementation(() => undefined);
        vi.spyOn(console, 'warn').mockImplementation(() => undefined);
        vi.spyOn(console, 'error').mockImplementation(() => undefined);
        vi.spyOn(console, 'debug').mockImplementation(() => undefined);
    });

    afterEach(() => {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        vi.useRealTimers();
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
        localStorage.clear();
        sessionStorage.clear();
        setLocation('/settings/');
        document.body.innerHTML = '';
    });

    interface StartOptions {
        extraRoutes?: Record<string, MockHandler | MockResponseSpec>;
        productFeatures?: string[];
        devices?: ReturnType<typeof makeDevices>;
        language?: 'en' | 'de';
    }

    async function start(hash: string = '#!/devices/list', options: StartOptions = {}) {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        setLocation('/settings/' + hash);
        const devices = options.devices || makeDevices();
        const routes = {
            ...makeSettingsRoutes({
                devices, users: USERS, profiles: PROFILES,
                productFeatures: options.productFeatures,
                localeLanguage: options.language
            }),
            'GET /api/adminconsole/devices': () => ({ body: devices }),
            'GET /api/adminconsole/network/dhcpstate': { body: true },
            'GET /api/adminconsole/useragent/cloaked?deviceId=1&userId=3': { body: { agentName: 'Off' } },
            'GET /api/adminconsole/useragent/list': { body: ['Chrome'] },
            'GET /api/adminconsole/device/pause?deviceId=1': { body: { pausing: 0, pausingAllowed: true } },
            'GET /api/adminconsole/ssl/status': { body: true },
            ...(options.extraRoutes || {})
        };
        const mock = createMockFetch(routes, settingsFallback);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp, { attachTo: document.body });
        await settleSettings();
        return mock;
    }

    const viewsTrigger = () => wrapper!.get('.settings-devices-views-trigger');
    const columnsTrigger = () => wrapper!.get('.settings-devices-columns-trigger');
    const exportTrigger = () => wrapper!.get('.settings-devices-export-trigger');
    const openViews = async () => {
        if (!wrapper!.find('.settings-devices-views-menu').exists()) {
            await viewsTrigger().trigger('click');
            await nextTick();
        }
    };
    const viewItems = () => wrapper!.findAll('.settings-devices-views-menu [role="menuitemradio"]');
    const viewItem = (label: string) => {
        const item = viewItems().find((candidate) => candidate.text().includes(label));
        if (!item) {
            throw new Error('View item not found: ' + label + ' in ' + viewItems().map((entry) => entry.text()).join(' | '));
        }
        return item;
    };
    const selectView = async (label: string) => {
        await openViews();
        await viewItem(label).trigger('click');
        await nextTick();
    };
    const openColumns = async () => {
        if (!wrapper!.find('.settings-devices-columns').exists()) {
            await columnsTrigger().trigger('click');
            await nextTick();
        }
    };
    const toggle = (column: string) => wrapper!.get(`.settings-devices-columns input[data-column="${column}"]`);
    const headerColumns = () => wrapper!.findAll('.settings-devices-table thead th')
        .map((th) => th.attributes('data-column'))
        .filter((column): column is string => !!column && column !== 'current')
        .sort();
    const stored = () => JSON.parse(localStorage.getItem(DEVICES_VIEWS_STORAGE_KEY)!);
    const pressKey = async (target: Element, key: string) => {
        target.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }));
        await nextTick();
    };

    it('offers exact preset column sets, hides family without FAM and persists the selected view across remounts', async () => {
        await start();
        expect(viewsTrigger().attributes('aria-haspopup')).toBe('menu');
        expect(viewsTrigger().attributes('aria-expanded')).toBe('false');
        expect(viewsTrigger().text()).toContain('Views: All');

        await openViews();
        expect(viewsTrigger().attributes('aria-expanded')).toBe('true');
        expect(wrapper!.get('.settings-devices-views-menu').attributes('role')).toBe('menu');
        expect(viewItems().map((item) => item.text().replace(/[○●]/g, '').trim())).toEqual([
            'Compact', 'Network', 'Family', 'All', 'Custom'
        ]);
        expect(viewItems().map((item) => item.attributes('aria-checked'))).toEqual(['false', 'false', 'false', 'true', 'false']);
        expect(wrapper!.find('.settings-devices-save-current').attributes('role')).toBe('menuitem');
        expect(wrapper!.find('.settings-devices-save-current').text()).toBe('Save current selection');

        const expectations: Array<[string, string[], string[]]> = [
            ['Compact', ['ipv4', 'name', 'online'], ['IPv4', 'Name', 'State']],
            ['Network', ['ipv4', 'ipv6', 'name', 'hostname', 'manufacturer', 'online'], ['IPv4', 'IPv6', 'Name', 'Hostname', 'Manufacturer', 'State']],
            ['Family', ['activation', 'name', 'online', 'profile', 'user'], ['Name', 'Owner', 'Profile', 'Activated', 'State']],
            ['All', ALL_DYNAMIC_COLUMNS, ['IPv4', 'IPv6', 'Name', 'Hostname', 'Manufacturer', 'Owner', 'Profile', 'Activated', 'State']]
        ];
        for (const [label, columns, headerLabels] of expectations) {
            await selectView(label);
            expect(headerColumns()).toEqual([...columns].sort());
            const headers = wrapper!.findAll('.settings-devices-table thead th').map((th) => th.text());
            expect(headers).toEqual(expect.arrayContaining(headerLabels));
            expect(viewsTrigger().text()).toContain('Views: ' + label);
            expect(stored().activeView).toBe(label.toLowerCase());
            expect(wrapper!.find('.settings-devices-views-menu').exists()).toBe(false);
        }

        await selectView('Compact');
        wrapper!.unmount();
        wrapper = undefined;
        await start();
        expect(viewsTrigger().text()).toContain('Views: Compact');
        expect(headerColumns()).toEqual(['ipv4', 'name', 'online']);
        expect(stored().activeView).toBe('compact');

        // Hidden without FAM, both in the menu and when stored state points at it.
        wrapper!.unmount();
        wrapper = undefined;
        localStorage.clear();
        localStorage.setItem(DEVICES_VIEWS_STORAGE_KEY, JSON.stringify({
            version: 2, activeView: 'family', draft: { ...ALL_COLUMNS }, custom: { name: 'Custom', columns: ALL_COLUMNS }
        }));
        await start('#!/devices/list', { productFeatures: ['BAS', 'PRO', 'WOL'] });
        expect(headerColumns()).toEqual(ALL_DYNAMIC_COLUMNS);
        await openViews();
        expect(viewItems().map((item) => item.text().replace(/[○●]/g, '').trim())).toEqual([
            'Compact', 'Network', 'All', 'Custom'
        ]);
        expect(stored().activeView).toBe('all');
    });

    it('switches a built-in view to custom on toggle, tracks dirty state, saves with a custom name and announces it', async () => {
        await start();
        await selectView('Compact');
        await openColumns();
        expect(columnsTrigger().attributes('aria-expanded')).toBe('true');
        const panel = wrapper!.get('.settings-devices-columns');
        expect(panel.attributes('role')).toBe('group');
        expect(panel.attributes('aria-label')).toBe('Visible columns');
        expect(panel.findAll('input[type="checkbox"]').map((input) => input.attributes('data-column'))).toEqual([
            'ipv4', 'ipv6', 'name', 'hostname', 'manufacturer', 'user', 'profile', 'activation', 'online'
        ]);
        expect(panel.text()).toEqual(expect.stringContaining('Device name'));
        expect((toggle('ipv4').element as HTMLInputElement).checked).toBe(true);
        expect((toggle('ipv6').element as HTMLInputElement).checked).toBe(false);
        expect((toggle('hostname').element as HTMLInputElement).checked).toBe(false);
        expect((toggle('online').element as HTMLInputElement).checked).toBe(true);

        await toggle('hostname').setValue(true);
        await nextTick();
        expect(headerColumns()).toEqual(['hostname', 'ipv4', 'name', 'online']);
        expect(stored().activeView).toBe('custom');
        expect(stored().draft).toMatchObject({ ...COMPACT, hostname: true });
        expect(stored().custom.columns).toEqual(ALL_COLUMNS);
        expect(wrapper!.find('.settings-devices-dirty-dot').exists()).toBe(true);

        await openViews();
        expect(wrapper!.find('.settings-devices-columns').exists()).toBe(false);
        expect(viewItem('Custom').attributes('aria-checked')).toBe('true');
        expect(wrapper!.get('.settings-devices-dirty-flag').text()).toContain('Unsaved');
        expect(wrapper!.get('.settings-devices-views-trigger').text()).toContain('•');

        await viewItem('Compact').trigger('click');
        await nextTick();
        // No confirmation while not dirty? Dirty is true here, so a dialog appears instead of switching.
        expect(wrapper!.find('.settings-confirm-dialog').exists()).toBe(true);
        const cancel = wrapper!.findAll('.settings-confirm-dialog button').find((button) => button.text().trim() === 'Cancel')!;
        await cancel.trigger('click');
        await nextTick();
        await nextTick();
        expect(wrapper!.find('.settings-confirm-dialog').exists()).toBe(false);
        expect(stored().activeView).toBe('custom');
        expect(headerColumns()).toEqual(['hostname', 'ipv4', 'name', 'online']);

        await openColumns();
        const nameInput = wrapper!.get('#device-view-name');
        expect(nameInput.attributes('maxlength')).toBe('40');
        expect((nameInput.element as HTMLInputElement).value).toBe(DEFAULT_CUSTOM_VIEW_NAME);
        await nameInput.setValue('Mein Blick');
        await wrapper!.get('.settings-devices-save-view').trigger('click');
        await nextTick();
        await nextTick();
        expect(wrapper!.find('.settings-devices-columns').exists()).toBe(false);
        expect(stored()).toMatchObject({
            version: 2, activeView: 'custom', custom: { name: 'Mein Blick', columns: { ...COMPACT, hostname: true } }
        });
        expect(stored().draft).toEqual(stored().custom.columns);
        expect(wrapper!.find('.settings-devices-dirty-dot').exists()).toBe(false);
        expect(wrapper!.get('.settings-devices-status').text()).toContain('View “Mein Blick” saved.');
        expect(viewsTrigger().text()).toContain('Views: Mein Blick');

        await openViews();
        expect(wrapper!.find('.settings-devices-dirty-flag').exists()).toBe(false);
        expect(viewItem('Mein Blick').attributes('aria-checked')).toBe('true');
        await viewsTrigger().trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-devices-views-menu').exists()).toBe(false);

        // Default/blank and over-long names are normalized.
        await openColumns();
        await toggle('manufacturer').setValue(true);
        await nextTick();
        const blankInput = wrapper!.get('#device-view-name');
        await blankInput.setValue('   ');
        await wrapper!.get('.settings-devices-save-view').trigger('click');
        await nextTick();
        expect(stored().custom.name).toBe(DEFAULT_CUSTOM_VIEW_NAME);
        expect(viewsTrigger().text()).toContain('Views: Custom');
        await openColumns();
        await toggle('profile').setValue(true);
        await nextTick();
        await wrapper!.get('#device-view-name').setValue('y'.repeat(55));
        await wrapper!.get('.settings-devices-save-view').trigger('click');
        await nextTick();
        expect(stored().custom.name).toHaveLength(40);
        expect(stored().custom.columns.profile).toBe(true);

        // Save current selection from the views menu persists the live draft under the current name.
        await openColumns();
        await toggle('user').setValue(true);
        await nextTick();
        await openViews();
        await wrapper!.get('.settings-devices-save-current').trigger('click');
        await nextTick();
        expect(stored().activeView).toBe('custom');
        expect(stored().draft.user).toBe(true);
        expect(stored().custom.columns.user).toBe(true);
        expect(stored().custom.name).toHaveLength(40);
        expect(wrapper!.find('.settings-devices-dirty-dot').exists()).toBe(false);
        expect(wrapper!.get('.settings-devices-status').text()).toContain('saved.');

        // Unsaved draft edits survive a reload and are reported as dirty.
        await openColumns();
        await toggle('activation').setValue(true);
        await nextTick();
        expect(wrapper!.find('.settings-devices-dirty-dot').exists()).toBe(true);
        wrapper!.unmount();
        wrapper = undefined;
        await start();
        expect(stored().activeView).toBe('custom');
        expect(stored().draft.activation).toBe(true);
        expect(stored().custom.columns.activation).toBe(false);
        expect(headerColumns()).toEqual(['activation', 'hostname', 'ipv4', 'manufacturer', 'name', 'online', 'profile', 'user']);
        expect(wrapper!.find('.settings-devices-dirty-dot').exists()).toBe(true);
        await openViews();
        expect(wrapper!.get('.settings-devices-dirty-flag').text()).toContain('Unsaved');
    });

    it('discards, resets defaults and asks before switching away from a dirty custom view', async () => {
        await start();
        await openColumns();
        await toggle('hostname').setValue(false);
        await nextTick();
        expect(stored().activeView).toBe('custom');
        expect(wrapper!.find('.settings-devices-dirty-dot').exists()).toBe(true);

        // Verwerfen restores the persisted columns of the active custom view (defaults).
        await wrapper!.get('.settings-devices-discard-view').trigger('click');
        await nextTick();
        expect(stored().draft).toEqual(ALL_COLUMNS);
        expect(headerColumns()).toEqual(ALL_DYNAMIC_COLUMNS);
        expect(wrapper!.find('.settings-devices-dirty-dot').exists()).toBe(false);
        expect(wrapper!.find('.settings-devices-columns').exists()).toBe(true);

        // Standard wiederherstellen resets active view, custom columns and custom name.
        await wrapper!.get('#device-view-name').setValue('Temporär');
        await toggle('hostname').setValue(false);
        await nextTick();
        await wrapper!.get('.settings-devices-save-view').trigger('click');
        await nextTick();
        expect(stored().custom.name).toBe('Temporär');
        expect(stored().custom.columns.hostname).toBe(false);
        await openColumns();
        await toggle('profile').setValue(false);
        await nextTick();
        await wrapper!.get('.settings-devices-columns-reset').trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-devices-columns').exists()).toBe(false);
        expect(stored()).toMatchObject({
            version: 2, activeView: 'all', draft: ALL_COLUMNS,
            custom: { name: DEFAULT_CUSTOM_VIEW_NAME, columns: ALL_COLUMNS }
        });
        expect(headerColumns()).toEqual(ALL_DYNAMIC_COLUMNS);
        expect(viewsTrigger().text()).toContain('Views: All');
        expect(wrapper!.get('.settings-devices-status').text()).toContain('Default view restored.');

        // Dirty custom view: switching away asks, cancel keeps it, confirm discards.
        await selectView('Compact');
        await openColumns();
        await toggle('hostname').setValue(true);
        await nextTick();
        expect(stored().activeView).toBe('custom');
        await openViews();
        expect(wrapper!.get('.settings-devices-dirty-flag').text()).toContain('Unsaved');
        await viewItem('All').trigger('click');
        await nextTick();
        const dialog = () => wrapper!.find('.settings-confirm-dialog');
        expect(dialog().exists()).toBe(true);
        expect(dialog().text()).toContain('Discard unsaved view?');
        expect(dialog().text()).toContain('Your unsaved column changes will be lost.');
        const cancel = dialog().findAll('button').find((button) => button.text().trim() === 'Cancel')!;
        await cancel.trigger('click');
        await nextTick();
        await nextTick();
        expect(dialog().exists()).toBe(false);
        expect(stored().activeView).toBe('custom');
        expect(stored().draft.hostname).toBe(true);
        expect(stored().dirty).toBeUndefined();
        expect(headerColumns()).toEqual(['hostname', 'ipv4', 'name', 'online']);

        await openViews();
        await viewItem('All').trigger('click');
        await nextTick();
        expect(dialog().exists()).toBe(true);
        await dialog().find('button[type="submit"]').trigger('click');
        await nextTick();
        await settle();
        expect(dialog().exists()).toBe(false);
        expect(wrapper!.find('.settings-devices-views-menu').exists()).toBe(false);
        expect(stored().activeView).toBe('all');
        expect(stored().draft).toEqual(ALL_COLUMNS);
        expect(stored().custom.columns).toEqual(ALL_COLUMNS);
        expect(headerColumns()).toEqual(ALL_DYNAMIC_COLUMNS);
        expect(wrapper!.find('.settings-devices-dirty-dot').exists()).toBe(false);
        expect(document.activeElement).toBe(viewsTrigger().element);
    });

    it('migrates legacy v1 column choices through the app and writes v2 once', async () => {
        const legacy = {
            ipv4: true, ipv6: false, name: true, hostname: false,
            manufacturer: true, user: false, profile: true, activation: true, online: false
        };
        localStorage.setItem(DEVICES_COLUMNS_STORAGE_KEY_V1, JSON.stringify(legacy));
        await start();
        expect(headerColumns()).toEqual(['activation', 'ipv4', 'manufacturer', 'name', 'profile']);
        expect(viewsTrigger().text()).toContain('Views: Custom');
        expect(stored()).toEqual({
            version: 2, activeView: 'custom', draft: legacy,
            custom: { name: DEFAULT_CUSTOM_VIEW_NAME, columns: legacy }
        });
        expect(localStorage.getItem(DEVICES_COLUMNS_STORAGE_KEY_V1)).toBe(JSON.stringify(legacy));
        expect(wrapper!.find('.settings-devices-dirty-dot').exists()).toBe(false);
        await openColumns();
        expect((toggle('ipv6').element as HTMLInputElement).checked).toBe(false);
        expect((toggle('online').element as HTMLInputElement).checked).toBe(false);

        // A legacy all-true selection becomes the built-in all view and v1 is kept.
        wrapper!.unmount();
        wrapper = undefined;
        localStorage.clear();
        localStorage.setItem(DEVICES_COLUMNS_STORAGE_KEY_V1, JSON.stringify(ALL_COLUMNS));
        await start();
        expect(stored().activeView).toBe('all');
        expect(headerColumns()).toEqual(ALL_DYNAMIC_COLUMNS);
        expect(localStorage.getItem(DEVICES_COLUMNS_STORAGE_KEY_V1)).toBe(JSON.stringify(ALL_COLUMNS));

        // Malformed v1 storage does not throw and falls back to all.
        wrapper!.unmount();
        wrapper = undefined;
        localStorage.clear();
        localStorage.setItem(DEVICES_COLUMNS_STORAGE_KEY_V1, '{malformed');
        await start();
        expect(stored().activeView).toBe('all');
        expect(headerColumns()).toEqual(ALL_DYNAMIC_COLUMNS);
        expect(JSON.parse(localStorage.getItem(DEVICES_VIEWS_STORAGE_KEY)!).version).toBe(2);

        // Legacy selection without any identifier gets the name column repaired.
        wrapper!.unmount();
        wrapper = undefined;
        localStorage.clear();
        localStorage.setItem(DEVICES_COLUMNS_STORAGE_KEY_V1, JSON.stringify({
            ipv4: false, ipv6: false, name: false, hostname: false, manufacturer: false, user: false, profile: false, activation: false, online: false
        }));
        await start();
        expect(stored().activeView).toBe('custom');
        expect(stored().draft).toMatchObject({ name: true, ipv4: false, ipv6: false });
        expect(headerColumns()).toContain('name');
    });

    it('guards the last identifier, supports keyboard navigation, Escape snapshot restore and outside clicks', async () => {
        await start();
        await openColumns();
        await toggle('ipv4').setValue(false);
        await toggle('ipv6').setValue(false);
        await nextTick();
        expect(headerColumns()).toEqual(['hostname', 'manufacturer', 'name', 'online', 'profile', 'user', 'activation'].sort());
        expect(toggle('name').attributes('aria-disabled')).toBe('true');
        expect(toggle('name').attributes('title')).toBe('At least one identifier must remain visible');
        expect(toggle('ipv4').attributes('aria-disabled')).toBe('false');
        await toggle('name').setValue(false);
        await nextTick();
        expect((toggle('name').element as HTMLInputElement).checked).toBe(true);
        expect(headerColumns()).toContain('name');

        // Arrow keys move between checkboxes and Enter toggles.
        (toggle('ipv4').element as HTMLInputElement).focus();
        await pressKey(toggle('ipv4').element, 'ArrowDown');
        expect(document.activeElement).toBe(toggle('ipv6').element);
        await pressKey(toggle('ipv6').element, 'ArrowDown');
        expect(document.activeElement).toBe(toggle('name').element);
        await pressKey(toggle('name').element, 'ArrowUp');
        expect(document.activeElement).toBe(toggle('ipv6').element);
        await pressKey(toggle('ipv6').element, 'Enter');
        expect((toggle('ipv6').element as HTMLInputElement).checked).toBe(true);
        expect(headerColumns()).toContain('ipv6');

        // Escape restores the snapshot taken on open and returns focus to the trigger.
        const beforeEscape = stored();
        expect(beforeEscape.draft.ipv6).toBe(true);
        await pressKey(toggle('hostname').element, 'Escape');
        expect(wrapper!.find('.settings-devices-columns').exists()).toBe(false);
        expect(document.activeElement).toBe(columnsTrigger().element);
        expect(stored().activeView).toBe('all');
        expect(stored().draft).toEqual(ALL_COLUMNS);
        expect(headerColumns()).toEqual(ALL_DYNAMIC_COLUMNS);

        // Outside click closes and restores the snapshot too, returning focus when it would be lost.
        await openColumns();
        await toggle('hostname').setValue(false);
        await nextTick();
        expect(headerColumns()).not.toContain('hostname');
        document.body.dispatchEvent(new MouseEvent('click', { bubbles: true }));
        await nextTick();
        expect(wrapper!.find('.settings-devices-columns').exists()).toBe(false);
        expect(stored().draft).toEqual(ALL_COLUMNS);
        expect(headerColumns()).toEqual(ALL_DYNAMIC_COLUMNS);
        expect(document.activeElement).toBe(columnsTrigger().element);

        // Views menu: arrow navigation, Escape closes and returns focus to trigger.
        (viewsTrigger().element as HTMLElement).focus();
        await viewsTrigger().trigger('click');
        await nextTick();
        expect(document.activeElement).toBe(viewItem('All').element);
        await pressKey(document.activeElement!, 'ArrowDown');
        expect(document.activeElement).toBe(viewItem('Custom').element);
        await pressKey(document.activeElement!, 'ArrowDown');
        expect(document.activeElement).toBe(wrapper!.get('.settings-devices-save-current').element);
        await pressKey(document.activeElement!, 'ArrowUp');
        expect(document.activeElement).toBe(viewItem('Custom').element);
        await pressKey(document.activeElement!, 'Escape');
        expect(wrapper!.find('.settings-devices-views-menu').exists()).toBe(false);
        expect(viewsTrigger().attributes('aria-expanded')).toBe('false');
        expect(document.activeElement).toBe(viewsTrigger().element);

        // Opening via keyboard trigger works and outside click closes the menu.
        await viewsTrigger().trigger('click');
        await nextTick();
        document.body.dispatchEvent(new MouseEvent('click', { bubbles: true }));
        await nextTick();
        expect(wrapper!.find('.settings-devices-views-menu').exists()).toBe(false);

        // Edit mode hides views and columns, keeps export, refresh and cancel; leaving edit mode restores them.
        await wrapper!.get('.settings-devices-edit-button').trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-devices-views-trigger').exists()).toBe(false);
        expect(wrapper!.find('.settings-devices-columns-trigger').exists()).toBe(false);
        expect(wrapper!.find('.settings-devices-export-trigger').exists()).toBe(true);
        expect(wrapper!.find('.settings-devices-refresh-button').exists()).toBe(true);
        expect(wrapper!.find('.settings-devices-toolbar').text()).toContain('Remove');
        await wrapper!.get('.settings-devices-edit-button').trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-devices-views-trigger').exists()).toBe(true);
        expect(wrapper!.find('.settings-devices-columns-trigger').exists()).toBe(true);
    });

    it('exports all devices independently of the active view, search and edit mode', async () => {
        const createObjectURL = vi.fn(() => 'blob:devices');
        const revokeObjectURL = vi.fn();
        Object.defineProperty(window.URL, 'createObjectURL', { value: createObjectURL, configurable: true, writable: true });
        Object.defineProperty(window.URL, 'revokeObjectURL', { value: revokeObjectURL, configurable: true, writable: true });
        const downloaded: string[] = [];
        vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
            downloaded.push(this.download);
        });
        const mock = await start('#!/devices/list', {
            extraRoutes: {
                'GET /api/adminconsole/devices/export?type=csv': () => blobResponse(new Blob(['name\nLaptop\nPhone\n'], { type: 'text/csv' }), {
                    'Content-Type': 'text/csv', 'Content-Disposition': 'attachment; filename="devices.csv"'
                }),
                'GET /api/adminconsole/devices/export?type=tsv': () => blobResponse(new Blob(['name\tLaptop\n'], { type: 'text/tab-separated-values' })),
                'GET /api/adminconsole/devices/export?type=xlsx': () => blobResponse(new Blob(['PK\x03\x04'], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' }))
            }
        });

        await selectView('Compact');
        await wrapper!.get('#device-search').setValue('Phone');
        await nextTick();
        expect(wrapper!.find('.settings-devices-table').text()).toContain('Phone');
        expect(wrapper!.find('.settings-devices-table').text()).not.toContain('Laptop');

        const runExport = async (format: string) => {
            if (!wrapper!.find('.settings-devices-export-menu').exists()) {
                await exportTrigger().trigger('click');
                await nextTick();
            }
            const menu = wrapper!.get('.settings-devices-export-menu');
            expect(menu.attributes('role')).toBe('menu');
            expect(menu.text()).toContain('All devices are exported');
            expect(exportTrigger().attributes('disabled')).toBeUndefined();
            const item = wrapper!.findAll('.settings-devices-export-button').find((button) => button.text().trim() === format)!;
            expect(item.attributes('role')).toBe('menuitem');
            await item.trigger('click');
            await settleSettings();
        };

        await runExport('CSV');
        await runExport('TSV');
        await runExport('XLSX');
        for (const format of ['csv', 'tsv', 'xlsx']) {
            const requests = mock.find('GET', '/api/adminconsole/devices/export?type=' + format);
            expect(requests).toHaveLength(1);
            expect(requests[0].headers.get('Authorization')).toBe('Bearer admin-jwt');
            expect(requests[0].url).not.toContain('admin-jwt');
        }
        expect(downloaded).toEqual(expect.arrayContaining(['devices.csv', 'devices.tsv', 'devices.xlsx']));
        expect((wrapper!.get('#device-search').element as HTMLInputElement).value).toBe('Phone');
        expect(stored().activeView).toBe('compact');

        // Export stays enabled during edit mode, where views and columns are hidden.
        await wrapper!.get('.settings-devices-edit-button').trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-devices-views-trigger').exists()).toBe(false);
        expect(exportTrigger().attributes('disabled')).toBeUndefined();
        await runExport('CSV');
        expect(mock.find('GET', '/api/adminconsole/devices/export?type=csv')).toHaveLength(2);
        expect((wrapper!.get('#device-search').element as HTMLInputElement).value).toBe('Phone');
    });

    it('keeps working in memory when localStorage throws', async () => {
        const getSpy = vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
            throw new Error('storage blocked');
        });
        const setSpy = vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
            throw new Error('storage blocked');
        });
        await start();
        expect(viewsTrigger().text()).toContain('Views: All');
        expect(headerColumns()).toEqual(ALL_DYNAMIC_COLUMNS);
        await selectView('Compact');
        expect(headerColumns()).toEqual(['ipv4', 'name', 'online']);
        expect(viewsTrigger().text()).toContain('Views: Compact');
        await openColumns();
        await toggle('hostname').setValue(true);
        await nextTick();
        expect(headerColumns()).toEqual(['hostname', 'ipv4', 'name', 'online']);
        expect(wrapper!.find('.settings-devices-dirty-dot').exists()).toBe(true);
        expect(getSpy).toHaveBeenCalled();
        expect(setSpy).toHaveBeenCalled();
    });

    it('renders the compact toolbar in German and at mobile widths without a fake filter control', async () => {
        setWindowWidth(390);
        await start('#!/devices/list', { language: 'de' });
        expect(viewsTrigger().text()).toContain('Ansichten: Alle');
        expect(columnsTrigger().text()).toContain('Spalten');
        expect(exportTrigger().text()).toContain('Export');
        expect(wrapper!.find('.settings-devices-toolbar #device-search').exists()).toBe(true);
        expect(wrapper!.find('#device-search').element.closest('.settings-devices-toolbar')).toBeTruthy();
        expect(wrapper!.findAll('button').some((button) => button.text().trim() === 'Filter')).toBe(false);
        const toolbarLabels = wrapper!.findAll('.settings-devices-toolbar button').map((button) => button.text().trim());
        for (const label of ['Ansichten: Alle', 'Spalten', 'Export', 'Neu laden', 'Bearbeiten']) {
            expect(toolbarLabels.some((text) => text.includes(label))).toBe(true);
        }

        await openViews();
        expect(viewItems().map((item) => item.text().replace(/[○●]/g, '').trim())).toEqual([
            'Kompakt', 'Netzwerk', 'Familie', 'Alle', 'Benutzerdefiniert'
        ]);
        await viewsTrigger().trigger('click');
        await nextTick();
        await openColumns();
        expect(wrapper!.get('.settings-devices-columns').attributes('aria-label')).toBe('Sichtbare Spalten');
        expect(wrapper!.find('.settings-devices-save-view').text()).toBe('Ansicht speichern');
        expect(wrapper!.find('.settings-devices-discard-view').text()).toBe('Verwerfen');
        expect(wrapper!.find('.settings-devices-columns-reset').text()).toBe('Standard wiederherstellen');
        expect(wrapper!.findAll('.settings-devices-columns label').map((label) => label.text().trim())).toEqual(
            expect.arrayContaining(['IP-Adresse', 'IPv6', 'Gerätename', 'Hostname', 'Hersteller', 'Anwender', 'Profil', 'Aktivierung', 'Online-Status'])
        );
        await toggle('ipv4').setValue(false);
        await toggle('ipv6').setValue(false);
        await nextTick();
        expect(toggle('name').attributes('aria-disabled')).toBe('true');
        expect(toggle('name').attributes('title')).toBe('Mindestens eine Kennung muss sichtbar bleiben');
        await wrapper!.get('.settings-devices-discard-view').trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-devices-status').text()).toBe('');
    });
});
