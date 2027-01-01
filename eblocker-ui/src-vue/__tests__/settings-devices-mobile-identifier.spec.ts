import { readFileSync } from 'node:fs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick } from 'vue';
import SettingsApp from '../settings/App.vue';
import { createMockFetch, setLocation, setWindowWidth, type MockHandler, type MockResponseSpec } from './helpers';
import { makeSettingsRoutes, settingsFallback, settleSettings } from './settings-helpers';

function read(relativePath: string): string {
    return readFileSync(new URL(relativePath, import.meta.url), 'utf8');
}

const USERS = [
    { id: 2, name: 'Standard', userRole: 'OTHER', associatedProfileId: 1, system: true },
    { id: 3, name: 'Alice', userRole: 'PARENT', associatedProfileId: 1, system: false }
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
        },
        {
            id: 3, name: '', hostname: 'printer.lan', vendor: 'PrinterCo', hardwareAddress: 'aa:bb:cc:dd:ee:03',
            ipAddresses: ['192.168.3.77'], isOnline: false, enabled: true, paused: false,
            assignedUser: 2, operatingUser: 2, defaultSystemUser: 2,
            sslEnabled: true, filterMode: 'AUTOMATIC', domainRecordingEnabled: false,
            useAnonymizationService: false, routeThroughTor: false, isEblocker: false, isGateway: false
        },
        {
            id: 4, name: '', hostname: '', hardwareAddress: 'aa:bb:cc:dd:ee:04',
            ipAddresses: [], isOnline: false, enabled: true, paused: false,
            assignedUser: 2, operatingUser: 2, defaultSystemUser: 2,
            sslEnabled: true, filterMode: 'AUTOMATIC', domainRecordingEnabled: false,
            useAnonymizationService: false, routeThroughTor: false, isEblocker: false, isGateway: false
        },
        {
            id: 5, name: '', hostname: '', ipAddresses: [], isOnline: false, enabled: true, paused: false,
            assignedUser: 2, operatingUser: 2, defaultSystemUser: 2,
            sslEnabled: true, filterMode: 'AUTOMATIC', domainRecordingEnabled: false,
            useAnonymizationService: false, routeThroughTor: false, isEblocker: false, isGateway: false
        }
    ];
}

describe('Settings device list identifier constraints and mobile fallback', () => {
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

    async function start(extraRoutes: Record<string, MockHandler | MockResponseSpec> = {}, devices = makeDevices()) {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        setLocation('/settings/#!/devices/list');
        const routes = {
            ...makeSettingsRoutes({ devices, users: USERS, profiles: PROFILES }),
            'GET /api/adminconsole/devices': () => ({ body: devices }),
            'GET /api/adminconsole/ssl/status': { body: true },
            ...extraRoutes
        };
        const mock = createMockFetch(routes, settingsFallback);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp, { attachTo: document.body });
        await settleSettings();
        return mock;
    }

    const openColumns = async () => {
        if (!wrapper!.find('.settings-devices-columns').exists()) {
            await wrapper!.get('.settings-devices-columns-trigger').trigger('click');
            await nextTick();
        }
    };
    const toggle = async (column: string) => {
        await openColumns();
        return wrapper!.get(`.settings-devices-columns input[data-column="${column}"]`);
    };
    const headerColumns = () => wrapper!.findAll('.settings-devices-table thead th').map((th) => th.attributes('data-column'));
    const rowFor = (name: string) => wrapper!.findAll('.settings-devices-table tbody tr').find((row) => row.text().includes(name))!;

    it('allows hiding both IP columns while the name is visible and keeps one identifier', async () => {
        await start();
        const nameCell = () => rowFor('Laptop').find('td[data-column="name"]');

        await (await toggle('ipv4')).setValue(false);
        await (await toggle('ipv6')).setValue(false);
        await nextTick();
        expect(headerColumns()).not.toContain('ipv4');
        expect(headerColumns()).not.toContain('ipv6');
        expect(headerColumns()).toContain('name');
        expect(nameCell().text()).toBe('Laptop');
        expect(JSON.parse(localStorage.getItem('eblocker.settings.devices.views.v2')!).draft)
            .toMatchObject({ name: true, ipv4: false, ipv6: false });

        // The name is the only remaining identifier, so it cannot be hidden.
        expect((await toggle('name')).attributes('aria-disabled')).toBe('true');
        await (await toggle('name')).setValue(false);
        await nextTick();
        expect(((await toggle('name')).element as HTMLInputElement).checked).toBe(true);
        expect(headerColumns()).toContain('name');

        // Both IPs off with the name visible survives a reload (normalizeColumns keeps it).
        await start();
        expect(((await toggle('name')).element as HTMLInputElement).checked).toBe(true);
        expect(((await toggle('ipv4')).element as HTMLInputElement).checked).toBe(false);
        expect(((await toggle('ipv6')).element as HTMLInputElement).checked).toBe(false);
        expect(headerColumns()).toContain('name');
        expect(headerColumns()).not.toContain('ipv4');
        expect(headerColumns()).not.toContain('ipv6');
        expect(rowFor('Laptop').text()).not.toContain('192.168.3.50');

        // With the name hidden, IPv4 is the last identifier and stays protected.
        await (await toggle('ipv4')).setValue(true);
        await nextTick();
        await (await toggle('name')).setValue(false);
        await nextTick();
        expect(headerColumns()).not.toContain('name');
        expect(headerColumns()).toContain('ipv4');
        expect((await toggle('ipv4')).attributes('aria-disabled')).toBe('true');
        await (await toggle('ipv4')).setValue(false);
        await nextTick();
        expect(((await toggle('ipv4')).element as HTMLInputElement).checked).toBe(true);

        // Swapping to IPv6 moves the last-identifier protection to IPv6.
        await (await toggle('ipv6')).setValue(true);
        await (await toggle('ipv4')).setValue(false);
        await nextTick();
        expect(headerColumns()).not.toContain('ipv4');
        expect(headerColumns()).toContain('ipv6');
        expect((await toggle('ipv6')).attributes('aria-disabled')).toBe('true');
        await (await toggle('ipv6')).setValue(false);
        await nextTick();
        expect(((await toggle('ipv6')).element as HTMLInputElement).checked).toBe(true);
    });

    it('repairs a stored selection without any identifier by showing the name column', async () => {
        localStorage.setItem('eblocker.settings.devices.columns.v1', JSON.stringify({
            ipv4: false, ipv6: false, name: false, hostname: false, manufacturer: false,
            user: false, profile: false, activation: false, online: false
        }));
        await start();
        expect(headerColumns()).toContain('name');
        expect(headerColumns()).not.toContain('ipv4');
        expect(headerColumns()).not.toContain('ipv6');
        expect(((await toggle('name')).element as HTMLInputElement).checked).toBe(true);
        expect((await toggle('name')).attributes('aria-disabled')).toBe('true');
        expect(rowFor('Laptop').find('td[data-column="name"]').text()).toBe('Laptop');
    });

    it('always renders a readable mobile identifier fallback when the name column is hidden', async () => {
        await start();
        const settingsCss = read('../settings/styles/settings.css');
        expect(settingsCss).toMatch(/\.show-sm\s*\{\s*display:\s*none\s*!important;\s*\}/);
        expect(settingsCss).toMatch(/@media \(max-width: 599px\)[\s\S]*?\.show-sm\s*\{\s*display:\s*table-cell\s*!important;\s*\}/);

        // Name visible: the name column covers named and unnamed devices, no fallback cell is rendered.
        expect(wrapper!.find('.settings-devices-table td[data-column="mobile-identifier"]').exists()).toBe(false);
        expect(rowFor('Laptop').find('td[data-column="name"]').text()).toBe('Laptop');
        expect(rowFor('192.168.3.77').find('td[data-column="name"]').text()).toBe('PrinterCo (192.168.3.77)');
        expect(rowFor('aa:bb:cc:dd:ee:04').find('td[data-column="name"]').text()).toBe('aa:bb:cc:dd:ee:04');

        await (await toggle('name')).setValue(false);
        await nextTick();

        expect(wrapper!.find('.settings-devices-table thead th[data-column="name"]').exists()).toBe(false);
        const fallbackHeader = wrapper!.get('.settings-devices-table thead th[data-column="mobile-identifier"]');
        expect(fallbackHeader.classes()).toContain('show-sm');
        expect(fallbackHeader.text()).toBe('Identifier');
        const fallbacks = wrapper!.findAll('.settings-devices-table td[data-column="mobile-identifier"]');
        expect(fallbacks).toHaveLength(5);
        fallbacks.forEach((cell) => {
            expect(cell.classes()).toContain('show-sm');
            expect(cell.text().trim()).not.toBe('');
            expect(cell.text().trim()).not.toBe('-');
        });
        const identifierTexts = fallbacks.map((cell) => cell.text().trim());
        expect(identifierTexts).toEqual(expect.arrayContaining([
            'Laptop', 'Phone', 'PrinterCo (192.168.3.77)', 'aa:bb:cc:dd:ee:04', '#5'
        ]));

        // The fallback selection persists and remains available after a remount.
        expect(JSON.parse(localStorage.getItem('eblocker.settings.devices.views.v2')!).draft).toMatchObject({ name: false });
        await start();
        expect(wrapper!.findAll('.settings-devices-table td[data-column="mobile-identifier"]')).toHaveLength(5);
        expect(wrapper!.findAll('.settings-devices-table td[data-column="name"]')).toHaveLength(0);
    });
});
