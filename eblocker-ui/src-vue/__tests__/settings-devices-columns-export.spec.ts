import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick } from 'vue';
import SettingsApp from '../settings/App.vue';
import { createMockFetch, setLocation, setWindowWidth, settle, type MockHandler, type MockResponseSpec } from './helpers';
import { makeSettingsRoutes, settingsFallback, settleSettings } from './settings-helpers';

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

describe('Settings device list columns, export and personal firewall recording', () => {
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

    async function start(hash: string, extraRoutes: Record<string, MockHandler | MockResponseSpec> = {}, devices = makeDevices()) {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        setLocation('/settings/' + hash);
        const routes = {
            ...makeSettingsRoutes({ devices, users: USERS, profiles: PROFILES }),
            'GET /api/adminconsole/devices': () => ({ body: devices }),
            'GET /api/adminconsole/devices/1': () => ({ body: devices[0] }),
            'PUT /api/adminconsole/devices/1': (request: any) => ({ body: { ...devices[0], ...(request.body as object) } }),
            'GET /api/adminconsole/network/dhcpstate': { body: true },
            'GET /api/adminconsole/useragent/cloaked?deviceId=1&userId=3': { body: { agentName: 'Off' } },
            'GET /api/adminconsole/useragent/list': { body: ['Chrome'] },
            'GET /api/adminconsole/device/pause?deviceId=1': { body: { pausing: 0, pausingAllowed: true } },
            'GET /api/adminconsole/ssl/status': { body: true },
            ...extraRoutes
        };
        const mock = createMockFetch(routes, settingsFallback);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp, { attachTo: document.body });
        await settleSettings();
        return mock;
    }

    it('toggles all requested device columns, keeps one identifier and persists/restores defaults', async () => {
        await start('#!/devices/list');
        const table = () => wrapper!.find('.settings-devices-table');
        const headers = () => table().findAll('thead th').map((th) => th.text());
        const toggle = (column: string) => wrapper!.get(`.settings-devices-columns input[data-column="${column}"]`);
        const storedViews = () => JSON.parse(localStorage.getItem('eblocker.settings.devices.views.v2')!);
        const openColumns = async () => {
            if (!wrapper!.find('.settings-devices-columns').exists()) {
                await wrapper!.get('.settings-devices-columns-trigger').trigger('click');
                await nextTick();
            }
        };
        await openColumns();

        const labels = wrapper!.findAll('.settings-devices-columns label').map((label) => label.text().trim());
        expect(labels).toEqual(expect.arrayContaining([
            'IPv4', 'IPv6', 'Device name', 'Hostname', 'Manufacturer', 'User', 'Profile', 'Activation', 'Online status'
        ]));
        expect(headers()).toEqual(expect.arrayContaining([
            'IPv4', 'IPv6', 'Name', 'Hostname', 'Manufacturer', 'Owner', 'Profile', 'Activated', 'State'
        ]));
        const laptop = () => table().findAll('tbody tr').find((row) => row.text().includes('Laptop'))!;
        expect(laptop().text()).toContain('192.168.3.50');
        expect(laptop().text()).toContain('fec0::50');
        expect(laptop().text()).toContain('laptop.lan');
        expect(laptop().text()).toContain('Acme');
        expect(laptop().text()).toContain('Alice');
        expect(laptop().text()).toContain('Kids');

        await toggle('ipv6').setValue(false);
        await nextTick();
        expect(headers()).not.toContain('IPv6');
        expect(laptop().text()).not.toContain('fec0::50');
        expect(laptop().text()).toContain('192.168.3.50');
        expect(storedViews()).toMatchObject({ version: 2, activeView: 'custom', draft: { ipv4: true, ipv6: false } });

        // With the name column visible, both IP columns can be hidden.
        expect(toggle('ipv4').attributes('aria-disabled')).toBe('false');
        await toggle('ipv4').setValue(false);
        await nextTick();
        expect(headers()).not.toContain('IPv4');
        expect(headers()).not.toContain('IPv6');
        expect(laptop().text()).not.toContain('192.168.3.50');
        expect(laptop().text()).not.toContain('fec0::50');
        expect(laptop().text()).toContain('Laptop');
        expect(storedViews())
            .toMatchObject({ activeView: 'custom', draft: { name: true, ipv4: false, ipv6: false } });

        // The name is now the last remaining identifier and cannot be hidden.
        expect(toggle('name').attributes('aria-disabled')).toBe('true');
        await toggle('name').setValue(false);
        await nextTick();
        expect((toggle('name').element as HTMLInputElement).checked).toBe(true);
        expect(laptop().text()).toContain('Laptop');

        // With IPv4 visible the name can be hidden; IPv4 then is the last identifier.
        await toggle('ipv4').setValue(true);
        await nextTick();
        await toggle('name').setValue(false);
        await nextTick();
        expect(headers()).not.toContain('Name');
        expect(laptop().find('td[data-column="name"]').exists()).toBe(false);
        expect(laptop().text()).toContain('192.168.3.50');
        // The mobile-only fallback identifier cell stays out of the desktop row.
        expect(laptop().find('td[data-column="mobile-identifier"]').classes()).toContain('show-sm');
        expect(toggle('ipv4').attributes('aria-disabled')).toBe('true');
        await toggle('ipv4').setValue(false);
        await nextTick();
        expect((toggle('ipv4').element as HTMLInputElement).checked).toBe(true);

        await toggle('name').setValue(true);
        await toggle('ipv6').setValue(true);
        await nextTick();
        await toggle('ipv4').setValue(false);
        await nextTick();
        expect(headers()).not.toContain('IPv4');
        expect(laptop().text()).not.toContain('192.168.3.50');
        expect(laptop().text()).toContain('fec0::50');
        expect(toggle('ipv6').attributes('aria-disabled')).toBe('false');

        await toggle('hostname').setValue(false);
        await toggle('manufacturer').setValue(false);
        await toggle('profile').setValue(false);
        await toggle('ipv4').setValue(true);
        await nextTick();
        expect(headers()).not.toContain('Hostname');
        expect(laptop().text()).not.toContain('laptop.lan');
        expect(headers()).not.toContain('Manufacturer');
        expect(headers()).not.toContain('Profile');

        // Selection survives a remount.
        wrapper!.unmount();
        wrapper = undefined;
        await start('#!/devices/list');
        expect(wrapper!.findAll('.settings-devices-table thead th').map((th) => th.text())).not.toContain('Hostname');
        await openColumns();
        expect((wrapper!.get('.settings-devices-columns input[data-column="hostname"]').element as HTMLInputElement).checked).toBe(false);

        const restore = wrapper!.findAll('.settings-devices-columns button')
            .find((button) => button.text().includes('Restore defaults'))!;
        await restore.trigger('click');
        await nextTick();
        expect(wrapper!.findAll('.settings-devices-table thead th').map((th) => th.text())).toContain('Hostname');
        await openColumns();
        expect((wrapper!.get('.settings-devices-columns input[data-column="hostname"]').element as HTMLInputElement).checked).toBe(true);
    });

    it('exports all devices via CSV, TSV and XLSX independently of active search and hidden columns', async () => {
        const createObjectURL = vi.fn(() => 'blob:devices');
        const revokeObjectURL = vi.fn();
        Object.defineProperty(window.URL, 'createObjectURL', { value: createObjectURL, configurable: true, writable: true });
        Object.defineProperty(window.URL, 'revokeObjectURL', { value: revokeObjectURL, configurable: true, writable: true });
        const downloaded: string[] = [];
        vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
            downloaded.push(this.download);
        });
        const mock = await start('#!/devices/list', {
            'GET /api/adminconsole/devices/export?type=csv': () => blobResponse(new Blob(['name\nLaptop\nPhone\n'], { type: 'text/csv' }), {
                'Content-Type': 'text/csv', 'Content-Disposition': 'attachment; filename="devices.csv"'
            }),
            'GET /api/adminconsole/devices/export?type=tsv': () => blobResponse(new Blob(['name\tLaptop\n'], { type: 'text/tab-separated-values' })),
            'GET /api/adminconsole/devices/export?type=xlsx': () => blobResponse(new Blob(['PK\x03\x04'], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' }))
        });

        await wrapper!.get('#device-search').setValue('Phone');
        await wrapper!.get('.settings-devices-columns-trigger').trigger('click');
        await nextTick();
        await wrapper!.get('.settings-devices-columns input[data-column="hostname"]').setValue(false);
        await nextTick();
        await wrapper!.get('.settings-devices-save-view').trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-devices-table').text()).not.toContain('Laptop');

        const exportButton = async (format: string) => {
            if (!wrapper!.find('.settings-devices-export-menu').exists()) {
                await wrapper!.get('.settings-devices-export-trigger').trigger('click');
                await nextTick();
            }
            return wrapper!.findAll('.settings-devices-export-button')
                .find((button) => button.text().trim() === format)!;
        };
        await (await exportButton('CSV')).trigger('click');
        await settleSettings();
        await (await exportButton('TSV')).trigger('click');
        await settleSettings();
        await (await exportButton('XLSX')).trigger('click');
        await settleSettings();

        for (const format of ['csv', 'tsv', 'xlsx']) {
            const requests = mock.find('GET', '/api/adminconsole/devices/export?type=' + format);
            expect(requests).toHaveLength(1);
            expect(requests[0].headers.get('Authorization')).toBe('Bearer admin-jwt');
            expect(requests[0].url).not.toContain('admin-jwt');
        }
        expect(downloaded).toEqual(expect.arrayContaining(['devices.csv', 'devices.tsv', 'devices.xlsx']));
        // Search stays active and does not limit export.
        expect((wrapper!.get('#device-search').element as HTMLInputElement).value).toBe('Phone');
        expect(mock.count('GET', '/api/adminconsole/devices')).toBeGreaterThanOrEqual(1);
    });

    it('shows personal firewall recording with period, counters, filters preserved on refresh and expandable domains', async () => {
        const longDomain = 'very-long-subdomain.' + 'segment.'.repeat(14) + 'example.com';
        const mock = await start('#!/devices/list', {
            'GET /api/adminconsole/device-recorder/1': {
                body: {
                    deviceId: '1',
                    enabled: true,
                    from: 1766000000000,
                    to: 1766003600000,
                    domains: {
                        'tracker.example': { count: 10, blocked: false, patternBlocked: 3, patternPassed: 5 },
                        'ads.example': { count: 4, blocked: true, patternBlocked: 0, patternPassed: 0 },
                        [longDomain]: { count: 1, blocked: false, patternBlocked: 0, patternPassed: 0 }
                    }
                }
            }
        });
        await wrapper!.findAll('.settings-devices-table tbody tr').find((row) => row.text().includes('Laptop'))!.trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/devices/details');
        // Opening the device does not start recording or load it before the tab is opened.
        expect(mock.count('PUT', '/api/adminconsole/devices/1')).toBe(0);
        expect(mock.count('GET', '/api/adminconsole/device-recorder/1')).toBe(0);

        const tab = wrapper!.findAll('.settings-tabs .settings-tab')
            .find((entry) => entry.text().includes('Personal firewall'))!;
        await tab.trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/devices/details');
        expect(mock.count('PUT', '/api/adminconsole/devices/1')).toBe(0);
        expect(mock.count('GET', '/api/adminconsole/device-recorder/1')).toBe(1);
        const pf = wrapper!.find('.settings-personal-firewall');
        expect(pf.text()).toContain('2025-12-17');
        expect(pf.text()).toContain('Recording period');
        expect(pf.text()).toContain('10 DNS queries and 8 pattern decisions – 3 blocked and 5 allowed');
        const trackerRow = pf.findAll('.pf-domain-row').find((row) => row.text().includes('tracker.example'))!;
        expect(trackerRow.find('.pf-status').text()).toContain('Partially blocked');
        expect(trackerRow.find('.pf-last-dns-status').text()).toContain('Last DNS status: allowed');
        expect(trackerRow.find('.pf-dns-count').text()).toBe('10');
        expect(trackerRow.find('.pf-pattern-blocked').text()).toBe('3');
        expect(trackerRow.find('.pf-pattern-passed').text()).toBe('5');
        expect(pf.text()).not.toContain('18');

        // Filter + search are preserved when refreshing the same device.
        const search = pf.get('.pf-search');
        await search.setValue('tracker');
        await pf.get('.pf-status-filter').setValue('partial');
        await nextTick();
        expect(pf.findAll('.pf-domain-row')).toHaveLength(1);
        await pf.get('.pf-refresh').trigger('click');
        await settleSettings();
        expect(mock.count('GET', '/api/adminconsole/device-recorder/1')).toBe(2);
        expect((pf.get('.pf-search').element as HTMLInputElement).value).toBe('tracker');
        expect((pf.get('.pf-status-filter').element as HTMLSelectElement).value).toBe('partial');
        expect(pf.findAll('.pf-domain-row')).toHaveLength(1);
        expect(pf.findAll('.pf-domain-row')[0].text()).toContain('tracker.example');

        // Long domains are fully expandable on touch devices.
        await search.setValue('');
        await pf.get('.pf-status-filter').setValue('all');
        await nextTick();
        const longButton = pf.findAll('.pf-domain-toggle').find((button) => button.text() === longDomain)!;
        expect(longButton.attributes('aria-expanded')).toBe('false');
        await longButton.trigger('click');
        await nextTick();
        expect(longButton.attributes('aria-expanded')).toBe('true');
        expect(longButton.classes()).toContain('pf-domain-expanded');
    });

    it('distinguishes off, empty, missing-rights and load-error states for personal firewall recording', async () => {
        // Switched off: no GET/PUT is issued when opening the tab.
        let mock = await start('#!/devices/list', {
            'PUT /api/adminconsole/devices/2': (request: any) => ({ body: { ...makeDevices()[1], ...(request.body as object) } }),
            'GET /api/adminconsole/device-recorder/2': {
                body: { deviceId: '2', enabled: true, domains: { 'manual.example': { count: 1, blocked: false, patternBlocked: 0, patternPassed: 0 } } }
            }
        });
        await wrapper!.findAll('.settings-devices-table tbody tr').find((row) => row.text().includes('Phone'))!.trigger('click');
        await settleSettings();
        expect(mock.count('PUT', '/api/adminconsole/devices/2')).toBe(0);
        await wrapper!.findAll('.settings-tabs .settings-tab').find((tab) => tab.text().includes('Personal firewall'))!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-personal-firewall .pf-state-off').exists()).toBe(true);
        expect(mock.count('GET', '/api/adminconsole/device-recorder/2')).toBe(0);
        expect(mock.count('PUT', '/api/adminconsole/devices/2')).toBe(0);
        // Manual toggle switches recording on and only then loads the recording.
        await wrapper!.get('.settings-personal-firewall .pf-recording-toggle').setValue(true);
        await settleSettings();
        expect(mock.find('PUT', '/api/adminconsole/devices/2')[0].body).toMatchObject({ domainRecordingEnabled: true });
        expect(mock.count('GET', '/api/adminconsole/device-recorder/2')).toBe(1);
        expect(wrapper!.find('.settings-personal-firewall').text()).toContain('manual.example');

        // Empty recording.
        mock = await start('#!/devices/list', {
            'GET /api/adminconsole/device-recorder/1': { body: { deviceId: '1', enabled: true, domains: {} } }
        });
        await wrapper!.findAll('.settings-devices-table tbody tr').find((row) => row.text().includes('Laptop'))!.trigger('click');
        await settleSettings();
        await wrapper!.findAll('.settings-tabs .settings-tab').find((tab) => tab.text().includes('Personal firewall'))!.trigger('click');
        await settleSettings();
        expect(wrapper!.find('.settings-personal-firewall .pf-state-empty').exists()).toBe(true);

        // Missing rights (403).
        await start('#!/devices/list', {
            'GET /api/adminconsole/device-recorder/1': { status: 403, body: 'forbidden' }
        });
        await wrapper!.findAll('.settings-devices-table tbody tr').find((row) => row.text().includes('Laptop'))!.trigger('click');
        await settleSettings();
        await wrapper!.findAll('.settings-tabs .settings-tab').find((tab) => tab.text().includes('Personal firewall'))!.trigger('click');
        await settleSettings();
        expect(wrapper!.find('.settings-personal-firewall .pf-state-forbidden').exists()).toBe(true);
        expect(wrapper!.find('.settings-personal-firewall').text()).toContain('permission');

        // Load error (500).
        await start('#!/devices/list', {
            'GET /api/adminconsole/device-recorder/1': { status: 500, body: 'error' }
        });
        await wrapper!.findAll('.settings-devices-table tbody tr').find((row) => row.text().includes('Laptop'))!.trigger('click');
        await settleSettings();
        await wrapper!.findAll('.settings-tabs .settings-tab').find((tab) => tab.text().includes('Personal firewall'))!.trigger('click');
        await settleSettings();
        expect(wrapper!.find('.settings-personal-firewall .pf-state-error').exists()).toBe(true);
        expect(wrapper!.find('.settings-personal-firewall').text()).toContain('could not be loaded');
    });
});
