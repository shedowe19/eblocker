import { readFileSync } from 'node:fs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick } from 'vue';
import SettingsApp from '../settings/App.vue';
import DashboardCard from '../dashboard/components/DashboardCard.vue';
import AccessContingentDialog from '../settings/components/dialogs/AccessContingentDialog.vue';
import PromptDialog from '../settings/components/dialogs/PromptDialog.vue';
import { createI18n } from '../shared/i18n';
import { dashboardMessages, settingsMessages } from '../shared/i18n/locales';
import { NotificationStore } from '../shared/notifications/NotificationStore';
import { settingsContextKey } from '../settings/context';
import { dashboardContextKey } from '../dashboard/context';
import { DialogController, DialogService, type DialogEntry } from '../settings/dialog';
import { AdminApiClient } from '../settings/services/AdminApi';
import { ManualRecordingService } from '../settings/services/filters';
import { ipv6ToBigInt, sortIpAddresses } from '../settings/services/utils';
import { createMockFetch, setLocation, setWindowWidth, settle, type MockHandler, type MockResponseSpec } from './helpers';
import { makeSettingsMock, makeSettingsRoutes, settleSettings, type SettingsRouteOptions } from './settings-helpers';

function read(relativePath: string): string {
    return readFileSync(new URL(relativePath, import.meta.url), 'utf8');
}

function deferred<T>() {
    let resolve!: (value: T) => void;
    let reject!: (reason?: unknown) => void;
    const promise = new Promise<T>((res, rej) => {
        resolve = res;
        reject = rej;
    });
    return { promise, resolve, reject };
}

function makeDevices() {
    return [
        {
            id: 1, name: 'Alpha', vendor: 'Acme', hardwareAddress: 'aa:bb:cc:dd:ee:01',
            ipAddresses: ['192.168.3.50'], isOnline: false, enabled: true, paused: false,
            assignedUser: 1, operatingUser: 1, defaultSystemUser: 2, isCurrentDevice: true,
            sslEnabled: true, filterMode: 'AUTOMATIC', iconMode: 'ON',
            useAnonymizationService: false, routeThroughTor: false, mobileState: false,
            isEblocker: false, isGateway: false
        },
        {
            id: 2, name: 'Bravo', vendor: 'Acme', hardwareAddress: 'aa:bb:cc:dd:ee:02',
            ipAddresses: ['192.168.3.51'], isOnline: true, enabled: false, paused: false,
            assignedUser: 1, operatingUser: 1, defaultSystemUser: 2,
            sslEnabled: true, filterMode: 'AUTOMATIC', iconMode: 'OFF',
            useAnonymizationService: false, routeThroughTor: false, mobileState: false,
            isEblocker: false, isGateway: false
        },
        {
            id: 3, name: 'Charlie', vendor: 'Acme', hardwareAddress: 'aa:bb:cc:dd:ee:03',
            ipAddresses: ['192.168.3.52'], isOnline: true, enabled: true, paused: false,
            assignedUser: 1, operatingUser: 1, defaultSystemUser: 2,
            sslEnabled: true, filterMode: 'AUTOMATIC', iconMode: 'OFF',
            useAnonymizationService: false, routeThroughTor: false, mobileState: false,
            isEblocker: false, isGateway: false
        },
        {
            id: 4, name: 'Delta', vendor: 'Acme', hardwareAddress: 'aa:bb:cc:dd:ee:04',
            ipAddresses: ['192.168.3.53'], isOnline: false, enabled: false, paused: false,
            assignedUser: 1, operatingUser: 1, defaultSystemUser: 2,
            sslEnabled: true, filterMode: 'AUTOMATIC', iconMode: 'OFF',
            useAnonymizationService: false, routeThroughTor: false, mobileState: false,
            isEblocker: false, isGateway: false
        }
    ];
}

const USERS = [
    { id: 1, name: 'Alice', userRole: 'PARENT', associatedProfileId: 1, system: false, nameKey: 'PARENTAL_CONTROL_USER_NAME' },
    { id: 2, name: 'Standard', userRole: 'OTHER', associatedProfileId: 1, system: true, nameKey: 'SHARED.USER.NAME.STANDARD_USER' }
];

const PROFILES = [
    {
        id: 1,
        name: 'Profile 1',
        controlmodeUrls: true,
        internetAccessRestrictionMode: 1,
        inaccessibleSitesPackages: [10],
        accessibleSitesPackages: [],
        controlmodeTime: true,
        controlmodeMaxUsage: true,
        internetAccessContingents: [{ id: 0, onDay: 1, fromMinutes: 480, tillMinutes: 1200 }],
        maxUsageTimeByDay: { MONDAY: 60, TUESDAY: 60, WEDNESDAY: 60, THURSDAY: 60, FRIDAY: 60, SATURDAY: 60, SUNDAY: 60 }
    }
];

describe('Calimer 3 UI regressions', () => {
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

    async function start(hash: string, options: SettingsRouteOptions = {}, fallback?: MockHandler | MockResponseSpec) {
        setLocation('/settings/' + hash);
        const mock = fallback === undefined
            ? makeSettingsMock(options)
            : createMockFetch(makeSettingsRoutes(options), fallback);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp, { attachTo: document.body });
        await settleSettings();
        return mock;
    }

    function tableRows(selector = '.settings-table'): string[] {
        return wrapper!.findAll(selector + ' tbody tr').map((row) => row.text());
    }

    function headerButton(label: string, tableSelector = '.settings-table') {
        const header = wrapper!.findAll(tableSelector + ' thead th')
            .find((th) => th.text().includes(label));
        expect(header, 'header ' + label).toBeDefined();
        return header!;
    }

    it('pins the settings sidebar below the toolbar at >=1280px while keeping the mobile drawer CSS', () => {
        const css = read('../settings/styles/settings.css');
        expect(css).toMatch(/@media\s*\(min-width:\s*1280px\)\s*\{[\s\S]*?\.settings-sidenav\s*\{[^}]*position:\s*sticky;[^}]*top:\s*var\(--settings-toolbar-height\);[^}]*align-self:\s*flex-start;[^}]*height:\s*calc\(100vh\s*-\s*var\(--settings-toolbar-height\)\);[^}]*height:\s*calc\(100dvh\s*-\s*var\(--settings-toolbar-height\)\);[^}]*overflow-y:\s*auto;[^}]*overscroll-behavior-y:\s*contain;/s);
        expect(css).toMatch(/@media\s*\(max-width:\s*1279px\)\s*\{[\s\S]*?\.settings-sidenav\s*\{[^}]*position:\s*fixed;[^}]*top:\s*var\(--settings-toolbar-height\);[^}]*transform:\s*translateX\(-105%\);/s);
        expect(css).toMatch(/\.settings-sidenav\.open\s*\{[^}]*transform:\s*translateX\(0\);/s);
        expect(css).toMatch(/\.settings-table th\.settings-sort-header\s*\{[^}]*padding:\s*0;/s);
        expect(css).toMatch(/\.settings-sort-button\s*\{[^}]*width:\s*100%;[^}]*min-height:\s*44px;/s);
    });

    it('sorts devices by activation independent of online state and shows direction on full-cell header buttons', async () => {
        const devices = makeDevices();
        await start('#!/devices/list', { devices, users: USERS, profiles: PROFILES });
        const enabledHeader = headerButton('Activated', '.settings-devices-table');
        expect(enabledHeader.classes()).toContain('settings-sort-header');
        expect(enabledHeader.attributes('aria-sort')).toBe('none');
        const allHeaders = wrapper!.findAll('.settings-devices-table thead th');
        for (const th of allHeaders.filter((item) => item.find('button.settings-sort-button').exists())) {
            expect(th.classes()).toContain('settings-sort-header');
        }

        await enabledHeader.trigger('click');
        await nextTick();
        expect(enabledHeader.attributes('aria-sort')).toBe('ascending');
        expect(enabledHeader.find('.settings-sort-indicator').text()).toBe('▲');
        let rows = tableRows('.settings-devices-table');
        expect(rows.map((row) => ['Alpha', 'Bravo', 'Charlie', 'Delta'].find((name) => row.includes(name))!))
            .toEqual(['Bravo', 'Delta', 'Alpha', 'Charlie']);

        await enabledHeader.trigger('click');
        await nextTick();
        expect(enabledHeader.attributes('aria-sort')).toBe('descending');
        expect(enabledHeader.find('.settings-sort-indicator').text()).toBe('▼');
        rows = tableRows('.settings-devices-table');
        expect(rows[0]).toContain('Alpha');
        expect(rows[1]).toContain('Charlie');
        expect(rows[2]).toContain('Bravo');
        expect(rows[3]).toContain('Delta');

        // Clicking the cell itself (not only the nested button text) also changes the sort order.
        const nameHeader = headerButton('Name', '.settings-devices-table');
        await nameHeader.trigger('click');
        await nextTick();
        expect(nameHeader.attributes('aria-sort')).toBe('ascending');
        expect(headerButton('Name', '.settings-devices-table').attributes('aria-sort')).toBe('ascending');
        expect(enabledHeader.attributes('aria-sort')).toBe('none');
    });

    it('sorts IPv6 device addresses numerically and formats German relative last-seen timestamps', async () => {
        expect(ipv6ToBigInt('fe80::10')).toBeGreaterThan(ipv6ToBigInt('fe80::2') as bigint);
        expect(sortIpAddresses(['fe80::10', 'fe80::2', '10.0.0.2', 'fe80::1', '2001:db8::1']))
            .toEqual(['10.0.0.2', '2001:db8::1', 'fe80::1', 'fe80::2', 'fe80::10']);

        const nowSeconds = Math.floor(Date.now() / 1000);
        const devices = [
            { ...makeDevices()[0], id: 10, name: 'V6-Ten', ipAddresses: ['fe80::10'], lastSeen: nowSeconds - 120 },
            { ...makeDevices()[1], id: 11, name: 'V6-Two', ipAddresses: ['fe80::2'], lastSeen: nowSeconds - 120, enabled: true },
            { ...makeDevices()[2], id: 12, name: 'V6-One', ipAddresses: ['fe80::1'], lastSeen: nowSeconds - 120 },
            { ...makeDevices()[3], id: 13, name: 'V6-Global', ipAddresses: ['2001:db8::1'], lastSeen: nowSeconds - 120, enabled: true }
        ];
        await start('#!/devices/list', { devices, users: USERS, profiles: PROFILES, localeLanguage: 'de' });
        const rowsBefore = tableRows('.settings-devices-table');
        expect(rowsBefore[0]).toContain('vor 2 Minuten');
        expect(rowsBefore.join('\n')).not.toContain('2 minutes ago');

        const ipHeader = headerButton('IP-Adresse', '.settings-devices-table');
        await ipHeader.trigger('click');
        await nextTick();
        expect(ipHeader.attributes('aria-sort')).toBe('ascending');
        let rows = tableRows('.settings-devices-table');
        expect(rows[0]).toContain('V6-Global');
        expect(rows[1]).toContain('V6-One');
        expect(rows[2]).toContain('V6-Two');
        expect(rows[3]).toContain('V6-Ten');

        await ipHeader.trigger('click');
        await nextTick();
        expect(ipHeader.attributes('aria-sort')).toBe('descending');
        rows = tableRows('.settings-devices-table');
        expect(rows[0]).toContain('V6-Ten');
        expect(rows[3]).toContain('V6-Global');
    });

    it('shows a unique fallback address for unnamed devices and keeps it in the accessible name', async () => {
        const devices = [
            { ...makeDevices()[0], id: 20, name: '', ipAddresses: ['192.168.3.60'], isOnline: true, enabled: true },
            { ...makeDevices()[1], id: 21, name: '', ipAddresses: ['192.168.3.61'], isOnline: true, enabled: true }
        ];
        await start('#!/devices/list', { devices, users: USERS, profiles: PROFILES });
        setWindowWidth(390);
        const rows = tableRows('.settings-devices-table');
        expect(rows).toHaveLength(2);
        expect(rows[0]).toContain('192.168.3.60');
        expect(rows[1]).toContain('192.168.3.61');
        expect(rows[0]).not.toBe(rows[1]);
        const editButton = wrapper!.findAll('.settings-action-bar .eb-button-flat')
            .find((button) => button.text().trim() === 'Edit')!;
        await editButton.trigger('click');
        await nextTick();
        const labels = wrapper!.findAll('.settings-devices-table tbody input[type="checkbox"]')
            .map((input) => input.attributes('aria-label'))
            .filter((label) => typeof label === 'string' && label.includes('192.168.3.'));
        expect(labels).toEqual(['Acme (192.168.3.60)', 'Acme (192.168.3.61)']);
    });

    it('marks stale device data after a failed load and offers reload', async () => {
        const devices = makeDevices();
        let failDevices = false;
        const mock = await start('#!/devices/list', {
            devices,
            users: USERS,
            profiles: PROFILES,
            extraRoutes: {
                'GET /api/adminconsole/devices': () => failDevices
                    ? { status: 500, body: 'failed' }
                    : { body: devices }
            }
        });
        failDevices = true;
        const refreshButton = wrapper!.findAll('.settings-action-bar button')
            .find((button) => button.text().trim() === 'Refresh')!;
        await refreshButton.trigger('click');
        await settleSettings();
        const banner = wrapper!.find('.settings-warning-banner');
        expect(banner.exists()).toBe(true);
        expect(banner.attributes('role')).toBe('alert');
        expect(banner.text()).toContain('Devices could not be loaded');
        expect(banner.text()).toContain('outdated');
        expect(tableRows('.settings-devices-table')).toHaveLength(4);

        failDevices = false;
        await banner.find('button').trigger('click');
        await settleSettings();
        expect(wrapper!.find('.settings-warning-banner').exists()).toBe(false);
        expect(mock.find('GET', '/api/adminconsole/devices').length).toBeGreaterThanOrEqual(3);
    });

    it('names the matching action when activation or deactivation fails and reloads devices', async () => {
        const devices = makeDevices();
        const routes = {
            ...makeSettingsRoutes({ devices, users: USERS, profiles: PROFILES }),
            'GET /api/adminconsole/devices': () => ({ body: devices }),
            'PUT /api/adminconsole/devices/1': { status: 500, body: 'failed' },
            'PUT /api/adminconsole/devices/2': { status: 500, body: 'failed' }
        };
        setLocation('/settings/#!/devices/list');
        const mock = createMockFetch(routes, settingsFallbackForTests);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp, { attachTo: document.body });
        await settleSettings();

        const rowCheckbox = (name: string) => wrapper!.findAll('.settings-devices-table tbody tr')
            .find((row) => row.text().includes(name))!
            .find('input[type="checkbox"]');
        await rowCheckbox('Alpha').setValue(false);
        await settleSettings();
        const deactivationNotification = wrapper!.findAll('.settings-notification')
            .find((item) => item.text().includes('Deactivation failed.'))!;
        expect(deactivationNotification).toBeDefined();
        expect(deactivationNotification.text()).not.toContain('Activation failed.');

        await rowCheckbox('Bravo').setValue(true);
        await settleSettings();
        const activationNotification = wrapper!.findAll('.settings-notification')
            .find((item) => item.text().includes('Activation failed.'))!;
        expect(activationNotification).toBeDefined();
        expect(mock.count('GET', '/api/adminconsole/devices')).toBeGreaterThanOrEqual(3);
    });

    it('sorts local DNS records by name and IP addresses in both directions together with search', async () => {
        const records = [
            { name: 'zeta', ipAddress: '192.168.3.10', ip6Address: 'fe80::10', builtin: false },
            { name: 'alpha', ipAddress: '192.168.3.2', ip6Address: 'fe80::2', builtin: false },
            { name: 'middle', ipAddress: '10.0.0.5', ip6Address: '2001:db8::1', builtin: true }
        ];
        await start('#!/dns/local', {
            users: USERS,
            profiles: PROFILES,
            extraRoutes: {
                'GET /api/featuretoggle/ip6': { body: true },
                'GET /api/adminconsole/dns/config/records': { body: records }
            }
        });
        expect(tableRows()).toHaveLength(3);
        const ip4Header = headerButton('IPv4');
        await ip4Header.trigger('click');
        await nextTick();
        expect(ip4Header.attributes('aria-sort')).toBe('ascending');
        let rows = tableRows();
        expect(rows[0]).toContain('middle');
        expect(rows[1]).toContain('alpha');
        expect(rows[2]).toContain('zeta');
        await ip4Header.trigger('click');
        await nextTick();
        expect(ip4Header.attributes('aria-sort')).toBe('descending');
        rows = tableRows();
        expect(rows[0]).toContain('zeta');
        expect(rows[2]).toContain('middle');

        const ip6Header = headerButton('IPv6');
        await ip6Header.trigger('click');
        await nextTick();
        rows = tableRows();
        expect(rows[0]).toContain('middle');
        expect(rows[1]).toContain('alpha');
        expect(rows[2]).toContain('zeta');

        const nameHeader = headerButton('Name');
        await nameHeader.trigger('click');
        await nextTick();
        rows = tableRows();
        expect(rows[0]).toContain('alpha');
        expect(rows[1]).toContain('middle');
        expect(rows[2]).toContain('zeta');
        await nameHeader.trigger('click');
        await nextTick();
        rows = tableRows();
        expect(rows[0]).toContain('zeta');
        expect(rows[2]).toContain('alpha');

        const searchInput = wrapper!.find('.settings-dns-local input[type="search"]');
        await searchInput.setValue('a');
        await nextTick();
        rows = tableRows();
        expect(rows).toHaveLength(2);
        expect(rows[0]).toContain('zeta');
        expect(rows[1]).toContain('alpha');
    });

    it('sorts events by date/time and text, including search combined with sort', async () => {
        const events = [
            { timestamp: 1766000000, type: 'ICAP_SERVER_STARTED', eventDetails: {} },
            { timestamp: 1766020000, type: 'NETWORK_INTERFACE_DOWN', eventDetails: {} }
        ];
        await start('#!/system/events', {
            users: USERS,
            profiles: PROFILES,
            extraRoutes: {
                'GET /api/adminconsole/events': { body: events }
            }
        });
        expect(tableRows()).toHaveLength(2);
        const dateHeader = headerButton('Date');
        await dateHeader.trigger('click');
        await nextTick();
        expect(dateHeader.attributes('aria-sort')).toBe('ascending');
        let rows = tableRows();
        expect(rows[0]).toContain('main process started');
        await dateHeader.trigger('click');
        await nextTick();
        expect(dateHeader.attributes('aria-sort')).toBe('descending');
        rows = tableRows();
        expect(rows[0]).toContain('network cable was disconnected');

        const eventHeader = headerButton('Event');
        await eventHeader.trigger('click');
        await nextTick();
        expect(eventHeader.attributes('aria-sort')).toBe('ascending');
        rows = tableRows();
        expect(rows[0]).toContain('main process started');
        await eventHeader.trigger('click');
        await nextTick();
        expect(eventHeader.attributes('aria-sort')).toBe('descending');
        rows = tableRows();
        expect(rows[0]).toContain('network cable was disconnected');

        const search = wrapper!.find('#events-search');
        await search.setValue('network');
        await nextTick();
        rows = tableRows();
        expect(rows).toHaveLength(1);
        expect(rows[0]).toContain('network cable was disconnected');
    });

    it('sorts trusted apps by text and search-filtered rows in both directions', async () => {
        const modules = [
            { id: 1, name: 'Zulu App', localizedDescription: 'Z desc', domainsIps: 'z.example', builtin: true, modified: false, enabled: true, hidden: false },
            { id: 2, name: 'Alpha App', localizedDescription: 'A desc', domainsIps: 'a.example', builtin: false, modified: true, enabled: false, hidden: false }
        ];
        await start('#!/https/trustedapps', {
            users: USERS,
            profiles: PROFILES,
            extraRoutes: {
                'GET /api/adminconsole/trustedapps/all': { body: modules }
            }
        });
        const nameHeader = headerButton('Name');
        await nameHeader.trigger('click');
        await nextTick();
        let rows = tableRows();
        expect(rows[0]).toContain('Alpha App');
        expect(rows[1]).toContain('Zulu App');
        await nameHeader.trigger('click');
        await nextTick();
        rows = tableRows();
        expect(rows[0]).toContain('Zulu App');

        const statusHeader = headerButton('Status');
        await statusHeader.trigger('click');
        await nextTick();
        rows = tableRows();
        expect(rows[0]).toContain('Zulu App');
        expect(rows[1]).toContain('Alpha App');

        const search = wrapper!.find('.settings-trusted-apps input[type="search"]');
        await search.setValue('alpha');
        await nextTick();
        rows = tableRows();
        expect(rows).toHaveLength(1);
        expect(rows[0]).toContain('Alpha App');
    });

    it('sorts trusted websites by domain/IP address and filters with search', async () => {
        const modules = [
            {
                id: 1, name: 'App One', builtin: false, enabled: true,
                whitelistedDomainsIps: ['192.168.3.10', 'zeta.example'],
                labels: { '192.168.3.10': 'Zeta Label', 'zeta.example': 'Zeta Domain' }
            },
            {
                id: 2, name: 'App Two', builtin: true, enabled: false,
                whitelistedDomainsIps: ['192.168.3.2', 'alpha.example'],
                labels: { '192.168.3.2': 'Alpha Label', 'alpha.example': 'Alpha Domain' }
            }
        ];
        await start('#!/https/trusteddomains', {
            users: USERS,
            profiles: PROFILES,
            extraRoutes: {
                'GET /api/adminconsole/trusteddomains/onlyenabled': { body: modules }
            }
        });
        const domainHeader = headerButton('Domain/IP');
        await domainHeader.trigger('click');
        await nextTick();
        expect(domainHeader.attributes('aria-sort')).toBe('ascending');
        let rows = tableRows();
        expect(rows[0]).toContain('192.168.3.2');
        expect(rows[1]).toContain('192.168.3.10');
        expect(rows[2]).toContain('alpha.example');
        expect(rows[3]).toContain('zeta.example');

        await domainHeader.trigger('click');
        await nextTick();
        expect(domainHeader.attributes('aria-sort')).toBe('descending');
        rows = tableRows();
        expect(rows[0]).toContain('zeta.example');
        expect(rows[3]).toContain('192.168.3.2');

        const search = wrapper!.find('.settings-trusted-domains input[type="search"]');
        await search.setValue('192.168');
        await nextTick();
        rows = tableRows();
        expect(rows).toHaveLength(2);
        expect(rows[0]).toContain('192.168.3.10');
        expect(rows[1]).toContain('192.168.3.2');
    });

    it('localizes dashboard card accessible names in German', () => {
        const i18n = createI18n(dashboardMessages, 'de');
        const ctx = {
            i18n,
            cards: { isExpanded: vi.fn(() => true) }
        };
        const card = mount(DashboardCard, {
            props: { cardId: 'TEST', cardTitle: 'Testkarte' },
            global: { provide: { [dashboardContextKey]: ctx } }
        });
        expect(card.find('.dashboard-card-collapse-button').attributes('aria-label')).toBe('Karte einklappen');
        expect(card.text()).toContain('Testkarte');
        card.unmount();
    });

    it('localizes user dialog accessible labels in German', () => {
        const i18n = createI18n(settingsMessages, 'de');
        const dialog = new DialogController();
        const entry: DialogEntry = {
            id: 1, kind: 'accessContingent', props: { module: { id: 0, onDay: 1, fromMinutes: 480, tillMinutes: 1200, isNew: true } },
            resolve: vi.fn(), reject: vi.fn()
        };
        const dialogWrapper = mount(AccessContingentDialog, {
            props: { entry },
            global: { provide: { [settingsContextKey]: { i18n, dialog, dialogService: new DialogService(dialog) } as any } }
        });
        expect(dialogWrapper.find('label[for="contingent-day"]').text()).toBe('Tag');
        expect(dialogWrapper.find('label[for="contingent-from"]').text()).toBe('von');
        expect(dialogWrapper.find('label[for="contingent-till"]').text()).toBe('bis');
        expect(dialogWrapper.text()).not.toContain('Day');
        dialogWrapper.unmount();
    });

    it('uses a translated fallback instead of raw keys when PromptDialog receives an unknown error key', async () => {
        const i18n = createI18n(settingsMessages, 'de');
        const dialog = new DialogController();
        const entry: DialogEntry = {
            id: 2, kind: 'prompt', props: {
                titleText: 'Titel',
                labelText: 'Name',
                value: 'Test',
                okAction: async () => { throw 'ADMINCONSOLE.DOES.NOT.EXIST'; }
            },
            resolve: vi.fn(), reject: vi.fn()
        };
        const dialogWrapper = mount(PromptDialog, {
            props: { entry },
            global: { provide: { [settingsContextKey]: {
                i18n, dialog, dialogService: new DialogService(dialog),
                logger: { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() }
            } as any } }
        });
        await dialogWrapper.get('form').trigger('submit');
        await settle(10);
        expect(dialogWrapper.text()).toContain('Die Änderung konnte nicht gespeichert werden.');
        expect(dialogWrapper.text()).not.toContain('ADMINCONSOLE.DOES.NOT.EXIST');
        dialogWrapper.unmount();
    });

    it('shows the shutdown title when shutting down and the restart title when restarting', async () => {
        await start('#!/shutdown');
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe('eBlocker shutdown');
        expect(wrapper!.find('.settings-pending-card').text()).toContain('Please wait for your eBlocker to shutdown.');
        wrapper!.unmount();
        wrapper = undefined;

        let systemState = 'RUNNING';
        await start('#!/system/status', {
            users: USERS,
            profiles: PROFILES,
            extraRoutes: {
                'GET /api/adminconsole/systemstatus': () => ({ body: { executionState: systemState } })
            }
        });
        const rebootButton = wrapper!.findAll('.settings-narrow-view button').find((button) => button.text().trim() === 'Reboot')!;
        await rebootButton.trigger('click');
        await nextTick();
        await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/standby');
        systemState = 'SHUTTING_DOWN_FOR_REBOOT';
        await vi.advanceTimersByTimeAsync(4100);
        await settleSettings();
        expect(window.location.hash).toBe('#!/shutdown');
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe('eBlocker restart');
    });

    it('uses the German shutdown and restart titles in German view', async () => {
        await start('#!/shutdown', { localeLanguage: 'de' });
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe('eBlocker ausschalten');
        wrapper!.unmount();
        wrapper = undefined;
        let systemState = 'RUNNING';
        await start('#!/system/status', {
            localeLanguage: 'de',
            users: USERS,
            profiles: PROFILES,
            extraRoutes: {
                'GET /api/adminconsole/systemstatus': () => ({ body: { executionState: systemState } })
            }
        });
        const rebootButton = wrapper!.findAll('.settings-narrow-view button').find((button) => button.text().trim() === 'Neustart')!;
        await rebootButton.trigger('click');
        await nextTick();
        await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
        await settleSettings();
        systemState = 'SHUTTING_DOWN_FOR_REBOOT';
        await vi.advanceTimersByTimeAsync(4100);
        await settleSettings();
        expect(window.location.hash).toBe('#!/shutdown');
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe('eBlocker-Neustart');
    });

    it('does not assign devices when the reassign confirmation is cancelled or the assignment fails', async () => {
        const devices = [
            { ...makeDevices()[1], id: 30, name: 'Tablet', assignedUser: 2, operatingUser: 2, defaultSystemUser: 2, isOnline: false, enabled: true },
            { ...makeDevices()[2], id: 31, name: 'Phone', assignedUser: 2, operatingUser: 2, defaultSystemUser: 2, isOnline: false, enabled: true }
        ];
        const cancelDevices = devices.map((device) => ({ ...device }));
        cancelDevices[0].defaultSystemUser = 9;
        const cancelRoutes = makeSettingsRoutes({ devices: cancelDevices, users: USERS, profiles: PROFILES });
        const mock = await start('#!/parentalcontrol/users', {
            devices: cancelDevices,
            users: USERS,
            profiles: PROFILES,
            extraRoutes: {
                'GET /api/adminconsole/users': { body: USERS },
                'GET /api/adminconsole/userprofiles': { body: PROFILES },
                'GET /api/adminconsole/devices': { body: cancelDevices }
            }
        });
        await wrapper!.findAll('.settings-table tbody tr').find((row) => row.text().includes('Alice'))!.trigger('click');
        await settleSettings();
        await wrapper!.findAll('.settings-user-details button').find((button) => button.text().trim() === 'Add device')!.trigger('click');
        await nextTick();
        const tabletLabel = wrapper!.findAll('.settings-dialog .settings-device-row')
            .find((row) => row.text().includes('Tablet'))!;
        await tabletLabel.get('input[type="checkbox"]').setValue(true);
        await wrapper!.find('.settings-dialog .settings-dialog-actions .eb-button-primary').trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Device Already in Use');
        await wrapper!.find('.settings-dialog .settings-dialog-actions .eb-button-secondary').trigger('click');
        await settleSettings();
        expect(mock.count('PUT', '/api/adminconsole/devices/30')).toBe(0);
        expect(cancelDevices[0].assignedUser).toBe(2);
        wrapper!.unmount();
        wrapper = undefined;

        const failDevices = devices.map((device) => ({ ...device }));
        const failMock = await start('#!/parentalcontrol/users', {
            devices: failDevices,
            users: USERS,
            profiles: PROFILES,
            extraRoutes: {
                'GET /api/adminconsole/users': { body: USERS },
                'GET /api/adminconsole/userprofiles': { body: PROFILES },
                'GET /api/adminconsole/devices': { body: failDevices },
                'PUT /api/adminconsole/devices/30': { status: 500, body: 'failed' }
            }
        });
        await wrapper!.findAll('.settings-table tbody tr').find((row) => row.text().includes('Alice'))!.trigger('click');
        await settleSettings();
        await wrapper!.findAll('.settings-user-details button').find((button) => button.text().trim() === 'Add device')!.trigger('click');
        await nextTick();
        await wrapper!.findAll('.settings-dialog .settings-device-row')
            .find((row) => row.text().includes('Tablet'))!.get('input[type="checkbox"]').setValue(true);
        await wrapper!.find('.settings-dialog .settings-dialog-actions .eb-button-primary').trigger('click');
        await settleSettings();
        expect(failMock.count('PUT', '/api/adminconsole/devices/30')).toBe(1);
        expect(wrapper!.find('.settings-notification').text()).toContain('Could not assign device.');
        expect(wrapper!.find('.settings-user-details').text()).not.toContain('Tablet');
        expect(failDevices[0].assignedUser).toBe(2);
    });

    it('shows unknown profiles and unknown device assignments as unresolved', async () => {
        const users = [
            { ...USERS[0], associatedProfileId: 99 },
            USERS[1]
        ];
        const devices = [
            { ...makeDevices()[0], id: 40, name: 'Orphan', assignedUser: 777, operatingUser: 777, defaultSystemUser: 2, isOnline: false },
            { ...makeDevices()[1], id: 41, name: 'StandardPhone', assignedUser: 2, operatingUser: 2, defaultSystemUser: 2, isOnline: false }
        ];
        await start('#!/parentalcontrol/users', {
            users,
            profiles: PROFILES,
            devices,
            extraRoutes: {
                'GET /api/adminconsole/users': { body: users },
                'GET /api/adminconsole/userprofiles': { body: PROFILES },
                'GET /api/adminconsole/devices': { body: devices }
            }
        });
        const aliceRow = wrapper!.findAll('.settings-table tbody tr').find((row) => row.text().includes('Alice'))!;
        expect(aliceRow.text()).toContain('Unresolved');
        expect(aliceRow.text()).not.toContain('No');
        expect(wrapper!.text()).toContain('1 device assignment refers to an unknown user or profile');
        await aliceRow.trigger('click');
        await settleSettings();
        expect(wrapper!.find('.settings-user-details').text()).toContain('The assigned profile could not be resolved');
        expect(wrapper!.find('.settings-user-details').text()).not.toContain('Access to the following categories is restricted');
    });

    it('removes a device from a user only after the update succeeds', async () => {
        const devices = [
            { ...makeDevices()[0], id: 50, name: 'Laptop', assignedUser: 1, operatingUser: 1, defaultSystemUser: 2, isOnline: false, enabled: true }
        ];
        let failRemove = true;
        const mock = await start('#!/parentalcontrol/users', {
            users: USERS,
            profiles: PROFILES,
            devices,
            extraRoutes: {
                'GET /api/adminconsole/users': { body: USERS },
                'GET /api/adminconsole/userprofiles': { body: PROFILES },
                'GET /api/adminconsole/devices': { body: devices },
                'PUT /api/adminconsole/devices/50': (request: any) => {
                    if (failRemove) {
                        return { status: 500, body: 'failed' };
                    }
                    Object.assign(devices[0], request.body);
                    return { body: request.body };
                }
            }
        });
        await wrapper!.findAll('.settings-table tbody tr').find((row) => row.text().includes('Alice'))!.trigger('click');
        await settleSettings();
        const details = () => wrapper!.find('.settings-user-details');
        expect(details().text()).toContain('Laptop');

        const removeOnce = async () => {
            await wrapper!.findAll('.settings-user-details .settings-action-bar .eb-button-flat')
                .find((button) => button.text().trim() === 'Edit')!.trigger('click');
            await nextTick();
            await wrapper!.findAll('.settings-user-details tbody tr')
                .find((row) => row.text().includes('Laptop'))!.get('input[type="checkbox"]').setValue(true);
            await wrapper!.findAll('.settings-user-details button')
                .find((button) => button.text().includes('Remove 1 device'))!.trigger('click');
            await nextTick();
            await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
            await settleSettings();
        };
        await removeOnce();
        expect(mock.count('PUT', '/api/adminconsole/devices/50')).toBe(1);
        expect(wrapper!.find('.settings-notification').text()).toContain('Could not remove device.');
        expect(details().text()).toContain('Laptop');
        expect(devices[0].assignedUser).toBe(1);

        failRemove = false;
        await removeOnce();
        expect(mock.count('PUT', '/api/adminconsole/devices/50')).toBe(2);
        expect(details().text()).not.toContain('Laptop');
        expect(devices[0].assignedUser).toBe(2);
    });

    it('does not show a duplicate-name error for failed uniqueness checks in user dialogs', async () => {
        const mock = await start('#!/parentalcontrol/users', {
            users: USERS,
            profiles: PROFILES,
            devices: [],
            extraRoutes: {
                'GET /api/adminconsole/users': { body: USERS },
                'GET /api/adminconsole/userprofiles': { body: PROFILES },
                'GET /api/adminconsole/devices': { body: [] },
                'GET /api/adminconsole/users/unique?name=Bob': { status: 500, body: 'failed' }
            }
        });
        await wrapper!.findAll('.settings-action-bar button').find((button) => button.text().includes('New user'))!.trigger('click');
        await nextTick();
        await wrapper!.get('.settings-dialog input[type="text"]').setValue('Bob');
        await wrapper!.find('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').text()).toContain('The name could not be checked');
        expect(wrapper!.find('.settings-dialog').text()).not.toContain('The name is not unique');

        mock.route('GET', '/api/adminconsole/users/unique?name=Bob', { status: 409, body: 'conflict' });
        await wrapper!.find('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').text()).toContain('The name is not unique');
    });

    it('scopes HTTPS shield notifications to the changed setting and guards against stale failures', async () => {
        const firstSave = deferred<MockResponseSpec>();
        let contentBlockerCalls = 0;
        let failContentBlocker = false;
        const mock = await start('#!/https/shield', {
            extraRoutes: {
                'PUT /api/adminconsole/https-shield/content-blocker': (request: any) => {
                    contentBlockerCalls++;
                    if (contentBlockerCalls === 1) {
                        return firstSave.promise;
                    }
                    if (failContentBlocker) {
                        return { status: 500, body: 'failed' };
                    }
                    return { body: { mode: request.body.mode } };
                }
            }
        });
        const radios = () => wrapper!.findAll('.settings-https-shield input[name="httpsShieldContentBlockerMode"]');
        await radios().find((input) => input.attributes('value') === 'STANDARD')!.setValue(true);
        await nextTick();
        const strictRadio = radios().find((input) => input.attributes('value') === 'STRICT')!;
        (strictRadio.element as HTMLInputElement).disabled = false;
        await strictRadio.setValue(true);
        await settleSettings();
        expect((wrapper!.findAll('.settings-https-shield input[name="httpsShieldContentBlockerMode"]')
            .find((input) => (input.element as HTMLInputElement).checked)!.element as HTMLInputElement).value).toBe('STRICT');
        expect(wrapper!.find('.settings-notification-region').text()).toContain('Content blocker mode saved.');

        firstSave.resolve({ status: 500, body: 'late failure' });
        await settleSettings();
        expect((wrapper!.findAll('.settings-https-shield input[name="httpsShieldContentBlockerMode"]')
            .find((input) => (input.element as HTMLInputElement).checked)!.element as HTMLInputElement).value).toBe('STRICT');
        expect(wrapper!.find('.settings-notification-region').text()).not.toContain('Could not save the content blocker mode.');

        failContentBlocker = true;
        await wrapper!.find('.settings-https-shield input[name="httpsShieldContentBlockerMode"][value="OFF"]').setValue(true);
        await settleSettings();
        expect(wrapper!.find('.settings-notification-region').text()).toContain('Could not save the content blocker mode.');

        await wrapper!.find('.settings-https-shield-media-adblock input[type="checkbox"]').setValue(true);
        await settleSettings();
        expect(wrapper!.find('.settings-notification-region').text()).toContain('Media ad blocking setting saved.');

        await wrapper!.find('.settings-https-shield input[name="httpsShieldDownloadProtectionMode"][value="STANDARD"]').setValue(true);
        await settleSettings();
        expect(wrapper!.find('.settings-notification-region').text()).toContain('Download protection mode saved.');
        expect(mock.count('PUT', '/api/adminconsole/https-shield/content-blocker')).toBe(3);
    });

    it('shows the English fallback for filter lists that lack a German translation', async () => {
        const blockers = [
            {
                id: 1, name: { en: 'English Only List' }, description: { en: 'English fallback description' },
                category: 'PARENTAL_CONTROL', filterType: 'blacklist', providedByEblocker: false, enabled: true, format: 'DOMAINS'
            }
        ];
        await start('#!/parentalcontrol/blacklists', {
            localeLanguage: 'de',
            users: USERS,
            profiles: PROFILES,
            extraRoutes: {
                'GET /api/blockers/?type=DOMAIN&category=PARENTAL_CONTROL': { body: blockers }
            }
        });
        const table = wrapper!.find('.settings-table').text();
        expect(table).toContain('English Only List');
        expect(table).toContain('English fallback description');
    });

    it('reverts the HTTPS error recording toggle on failure with a scoped notification', async () => {
        let fail = true;
        await start('#!/https/fails', {
            extraRoutes: {
                'GET /api/adminconsole/ssl/errors/recording': { body: { enabled: true } },
                'PUT /api/adminconsole/ssl/errors/recording': (request: any) => fail
                    ? { status: 500, body: 'failed' }
                    : { body: request.body }
            }
        });
        const checkbox = () => wrapper!.find('.settings-ssl-fails .settings-switch-row input[type="checkbox"]');
        expect((checkbox().element as HTMLInputElement).checked).toBe(true);
        await checkbox().setValue(false);
        await settleSettings();
        expect((checkbox().element as HTMLInputElement).checked).toBe(true);
        expect(wrapper!.find('.settings-notification').text()).toContain('Could not save the HTTPS error recording setting.');
        fail = false;
        await checkbox().setValue(false);
        await settleSettings();
        expect((checkbox().element as HTMLInputElement).checked).toBe(false);
    });

    it('updates the manual recording recommendation and displays single IP addresses consistently', async () => {
        const responses = [
            [{ recordedDomain: 'already.example.com', recommendation: 'RECOMMENDATION_BUMP' }],
            [{ recordedDomain: 'already.example.com', recommendation: 'RECOMMENDATION_WHITELIST' }]
        ];
        let call = 0;
        const mock = createMockFetch({
            'GET /api/adminconsole/recording/result': () => ({ body: responses[Math.min(call++, responses.length - 1)] })
        });
        const notifications = new NotificationStore();
        const logger = { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
        const service = new ManualRecordingService(
            new AdminApiClient(() => 'jwt', mock.fetchFn),
            notifications,
            logger
        );
        const recorded: Array<Record<string, any>> = [
            { recordedDomain: 'already.example.com', recommendation: 'RECOMMENDATION_BUMP' }
        ];
        await service.getResult(recorded as never, {});
        expect(recorded[0].recommendedConfig).toBe('FILTER');
        await service.getResult(recorded as never, {});
        expect(recorded[0].recommendation).toBe('RECOMMENDATION_WHITELIST');
        expect(recorded[0].recommendedConfig).toBe('ALLOW');

        const devices = makeDevices();
        const recordingMock = await start('#!/https/manualrecording', {
            devices,
            users: USERS,
            profiles: PROFILES,
            extraRoutes: {
                'GET /api/adminconsole/devices': { body: devices },
                'GET /api/adminconsole/trustedapps/id/0': { body: { id: 0, name: '', description: {}, whitelistedDomainsIps: [], enabled: false } },
                'PUT /api/adminconsole/trustedapps/id/0': { body: { id: 0, name: '', whitelistedDomainsIps: [], blacklistedDomains: [], domainsIps: '' } },
                'POST /api/adminconsole/trustedapps/id': { body: { id: 9, name: '', whitelistedDomainsIps: [] } },
                'PUT /api/adminconsole/trustedapps/enable': { body: {} },
                'GET /api/adminconsole/trustedapps/all': { body: [] },
                'GET /api/adminconsole/ssl/whitelist': { body: [] },
                'GET /api/adminconsole/recording/status': { body: false },
                'POST /api/adminconsole/recording/toggle': { body: {} },
                'GET /api/adminconsole/recording/result': { body: [{ recordedIp: '192.168.3.55' }] }
            }
        });
        const buttons = () => wrapper!.findAll('.settings-manual-recording button');
        await buttons().find((button) => button.text().trim() === 'Record')!.trigger('click');
        await settleSettings();
        await buttons().find((button) => button.text().trim() === 'Stop')!.trigger('click');
        await settleSettings();
        const row = wrapper!.find('.settings-manual-recording tbody tr');
        expect(row.exists()).toBe(true);
        expect(row.text()).toContain('192.168.3.55');
        expect(row.text()).not.toContain('/32');
        expect(recordingMock.count('GET', '/api/adminconsole/recording/result')).toBe(1);
    });

    it('matches the analysis search count with visible rows, labels local clearing and resets simulation on exit', async () => {
        const devices = makeDevices();
        const results = [
            { id: 1, timestamp: 1766000000, domain: 'alpha.example', method: 'GET', url: 'https://alpha.example/', decision: 'BLOCK', decider: 'filter', headers: {} },
            { id: 2, timestamp: 1766000001, domain: 'beta.example', method: 'GET', url: 'https://beta.example/', decision: 'ALLOW', decider: 'filter', headers: {} },
            { id: 3, timestamp: 1766000002, domain: 'alpha-two.example', method: 'POST', url: 'https://alpha-two.example/', decision: 'BLOCK', decider: 'filter', headers: {} }
        ];
        const mock = await start('#!/filter/analysis', {
            devices,
            users: USERS,
            profiles: PROFILES,
            extraRoutes: {
                'GET /api/adminconsole/devices': { body: devices },
                'GET /api/adminconsole/recorder/results': { body: results },
                'PUT /api/adminconsole/recorder/whatifmode': (request) => ({ body: request.body })
            }
        });
        const refreshButton = wrapper!.findAll('.settings-analysis-view button').find((button) => button.text().trim() === 'Refresh')!;
        await refreshButton.trigger('click');
        await settleSettings();
        expect(tableRows('.settings-analysis-view')).toHaveLength(3);

        await wrapper!.get('#analysis-search').setValue('beta');
        await nextTick();
        expect(tableRows('.settings-analysis-view')).toHaveLength(1);
        const count = wrapper!.find('.settings-search-count');
        expect(count.exists()).toBe(true);
        expect(count.text()).toBe('1 of 3 results');
        await wrapper!.get('#analysis-search').setValue('');
        await nextTick();
        expect(wrapper!.find('.settings-search-count').exists()).toBe(false);

        const clearButton = wrapper!.findAll('.settings-analysis-view button')
            .find((button) => button.text().includes('Clear Table'))!;
        expect(clearButton.attributes('title')).toContain('only clears the displayed table locally');
        await clearButton.trigger('click');
        await nextTick();
        const dialogText = wrapper!.find('.settings-dialog').text();
        expect(dialogText).toContain('locally');
        expect(dialogText).toContain('Remove Recordings');
        await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
        await settleSettings();
        expect(wrapper!.find('.settings-analysis-view tbody').text()).toContain('No data available.');
        expect(wrapper!.find('.settings-analysis-view tbody').text()).not.toContain('alpha.example');
        expect(mock.count('DELETE', '/api/adminconsole/recorder')).toBe(0);

        const whatIf = wrapper!.findAll('.settings-analysis-view input[type="checkbox"]')[0];
        await whatIf.setValue(true);
        await settleSettings();
        expect(mock.find('PUT', '/api/adminconsole/recorder/whatifmode')[0].body).toEqual({ mode: true });
        wrapper!.unmount();
        wrapper = undefined;
        await settleSettings();
        const whatIfPuts = mock.find('PUT', '/api/adminconsole/recorder/whatifmode');
        expect(whatIfPuts[whatIfPuts.length - 1].body).toEqual({ mode: false });
    });
});

function settingsFallbackForTests(request: { method: string; url: string }): MockResponseSpec {
    const path = request.url.split('?')[0];
    if (request.method !== 'GET' && request.method !== 'HEAD') {
        return { body: {} };
    }
    if ([
        '/api/adminconsole/devices', '/api/adminconsole/users', '/api/adminconsole/userprofiles',
        '/api/adminconsole/events', '/api/adminconsole/trustedapps/all', '/api/adminconsole/trusteddomains/onlyenabled',
        '/api/adminconsole/filterlists', '/api/adminconsole/recorder/results'
    ].indexOf(path) > -1) {
        return { body: [] };
    }
    if (path === '/api/adminconsole/settings') {
        return { body: { name: 'English', country: 'US', language: 'en', timezone: 'Europe/Berlin', clock24: true } };
    }
    if (path === '/api/adminconsole/authentication/token/ADMINCONSOLE') {
        return { body: { token: 'admin-jwt', appContext: 'ADMINCONSOLE', expiresOn: 9999999999, passwordRequired: false } };
    }
    if (path === '/api/adminconsole/setup/info') {
        return { body: { setupRequired: false, registrationAvailable: true, tosContainer: { text: { en: 'T', de: 'T' }, date: '2026-01-01', version: '1.0' } } };
    }
    if (path === '/api/adminconsole/registration') {
        return { body: { deviceId: 'eb-1', deviceName: 'eBlocker', registrationState: 'OK', productInfo: { productId: 'PRO', productName: 'eBlocker', productFeatures: ['BAS', 'PRO', 'FAM', 'WOL'] } } };
    }
    if (path === '/api/adminconsole/developer/status') {
        return { body: { active: false } };
    }
    if (path === '/api/adminconsole/tasks/viewConfig') {
        return { body: { enabled: true, hiddenColumns: [] } };
    }
    if (path === '/api/adminconsole/systemstatus') {
        return { body: { executionState: 'RUNNING' } };
    }
    if (path === '/api/adminconsole/splash') {
        return { body: false };
    }
    if (path === '/api/adminconsole/dns/status' || path === '/api/adminconsole/ssl/status') {
        return { body: true };
    }
    if (path === '/api/adminconsole/openvpn/status') {
        return { body: { isRunning: false, isFirstStart: false } };
    }
    if (path === '/api/featuretoggle/ip6') {
        return { body: false };
    }
    return { body: {} };
}
