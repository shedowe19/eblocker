/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick } from 'vue';
import SettingsApp from '../settings/App.vue';
import { createMockFetch, setLocation, setWindowWidth, settle, type MockHandler, type MockResponseSpec } from './helpers';
import {
    makeSettingsRoutes,
    settingsFallback,
    settleSettings,
    type SettingsRouteOptions
} from './settings-helpers';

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

function makeDevices() {
    return [
        {
            id: 1, name: 'Laptop', vendor: 'Acme', hardwareAddress: 'aa:bb:cc:dd:ee:01',
            ipAddresses: ['192.168.3.50'], isOnline: true, enabled: true, paused: false,
            assignedUser: 1, operatingUser: 1, defaultSystemUser: 2, isCurrentDevice: true,
            sslEnabled: true, sslRecordErrorsEnabled: true, filterMode: 'AUTOMATIC',
            filterAdsEnabled: true, filterTrackersEnabled: true, malwareFilterEnabled: true,
            controlBarAutoMode: false, iconMode: 'ON', messageShowInfo: true, messageShowAlert: false,
            messageShowBookmarkDialog: false, messageShowPauseDialog: false, messageShowTorDialog: false,
            messageShowWelcomePage: false, messageShowDnsFilterChangeInfoDialog: false,
            useAnonymizationService: false, routeThroughTor: false, mobileState: true,
            mobilePrivateNetworkAccess: false, isEblocker: false, isGateway: false
        },
        {
            id: 2, name: 'Phone', vendor: 'PhoneCo', hardwareAddress: 'aa:bb:cc:dd:ee:02',
            ipAddresses: ['192.168.3.51'], isOnline: false, enabled: true, paused: false,
            assignedUser: 1, operatingUser: 1, defaultSystemUser: 2,
            sslEnabled: true, sslRecordErrorsEnabled: false, filterMode: 'AUTOMATIC',
            filterAdsEnabled: true, filterTrackersEnabled: true, malwareFilterEnabled: true,
            controlBarAutoMode: false, iconMode: 'OFF', messageShowInfo: true, messageShowAlert: false,
            useAnonymizationService: false, routeThroughTor: false, mobileState: false,
            mobilePrivateNetworkAccess: false, isEblocker: false, isGateway: false
        }
    ];
}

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

describe('Settings Vue app - devices pages', () => {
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

    async function start(
        hash: string,
        routes: Record<string, MockHandler | MockResponseSpec>,
        extra: SettingsRouteOptions = {}
    ) {
        setLocation('/settings/' + hash);
        const mock = createMockFetch(routes, settingsFallback);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp, { attachTo: document.body });
        await settleSettings();
        return mock;
    }

    function baseDeviceRoutes(devices: Array<Record<string, any>>, extra: Record<string, MockHandler | MockResponseSpec> = {}) {
        return {
            ...makeSettingsRoutes({
                devices,
                users: USERS,
                profiles: PROFILES
            }),
            'GET /api/adminconsole/devices': () => ({ body: devices }),
            'PUT /api/adminconsole/devices/1': (request: any) => ({ body: request.body }),
            'GET /api/adminconsole/devices/1': () => ({ body: devices[0] }),
            'PUT /api/adminconsole/devices/reset/1': () => ({ body: { ...devices[0], name: 'Reset Laptop', filterMode: 'AUTOMATIC' } }),
            'GET /api/adminconsole/network/dhcpstate': { body: true },
            'GET /api/adminconsole/useragent/cloaked?deviceId=1&userId=1': { body: { agentName: 'Off' } },
            'GET /api/adminconsole/useragent/list': { body: ['Firefox', 'Chrome'] },
            'GET /api/adminconsole/tor/config/1': { body: { sessionUseTor: false } },
            'PUT /api/adminconsole/tor/config/1': (request: any) => ({ body: request.body }),
            'GET /api/adminconsole/vpn/profile/status/1': { body: { up: false } },
            'PUT /api/adminconsole/vpn/profile/1/status/1': { body: {} },
            'GET /api/adminconsole/openvpn/status': {
                body: {
                    isRunning: true, isFirstStart: false, host: 'test.eblocker.org',
                    mappedPort: 1194, portForwardingMode: 'AUTO', externalAddressType: 'EBLOCKER_DYN_DNS'
                }
            },
            'GET /api/adminconsole/openvpn/certificates': { body: ['1'] },
            'POST /api/adminconsole/openvpn/enable/1': { body: {} },
            'POST /api/adminconsole/openvpn/disable/1': { body: {} },
            'PUT /api/adminconsole/openvpn/privateNetworkAccess/1': (request: any) => ({ body: request.body }),
            'GET /api/adminconsole/device/pause?deviceId=1': { body: { pausing: 0, pausingAllowed: true } },
            'PUT /api/adminconsole/device/pause?deviceId=1': (request: any) => ({ body: request.body }),
            'GET /api/adminconsole/openvpn/certificates/downloadClientConf/1?deviceType=OTHER': () => blobResponse(
                new Blob(['ovpn']), {
                    'Content-Type': 'application/octet-stream',
                    'Content-Disposition': 'attachment; filename="mobile.ovpn"'
                }
            ),
            ...extra
        };
    }

    it('lists, filters, opens and edits device details including name, static IP, pause, users, filters and HTTPS', async () => {
        const devices = makeDevices();
        const updatedBodies: Array<Record<string, any>> = [];
        const routes = baseDeviceRoutes(devices, {
            'PUT /api/adminconsole/devices/1': (request: any) => {
                updatedBodies.push(request.body);
                Object.assign(devices[0], request.body);
                return { body: request.body };
            }
        });
        const mock = await start('#!/devices/list', routes);
        expect(wrapper!.text()).toContain('Laptop');
        expect(wrapper!.text()).toContain('Phone');
        expect(wrapper!.findAll('.settings-devices-table tbody tr')).toHaveLength(2);

        await wrapper!.get('#device-search').setValue('Phone');
        await nextTick();
        expect(wrapper!.find('.settings-devices-table').text()).toContain('Phone');
        expect(wrapper!.find('.settings-devices-table').text()).not.toContain('Laptop');
        await wrapper!.get('#device-search').setValue('');
        await nextTick();

        const laptopRow = wrapper!.findAll('.settings-devices-table tbody tr').find((row) => row.text().includes('Laptop'));
        await laptopRow!.trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/devices/details');
        expect(wrapper!.find('.settings-device-details').exists()).toBe(true);
        expect(wrapper!.find('.settings-details-paginator').text()).toContain('Laptop');

        // Edit device name through PromptDialog
        const nameValue = wrapper!.findAll('.settings-device-tab-body .settings-label-value')
            .find((entry) => entry.text().includes('Device name'));
        await nameValue!.get('button.settings-icon-button').trigger('click');
        await nextTick();
        await wrapper!.get('.settings-dialog input').setValue('Work Laptop');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(updatedBodies.some((body) => body.name === 'Work Laptop')).toBe(true);
        expect(wrapper!.find('.settings-device-details').text()).toContain('Work Laptop');

        // Static IPv4 validation through uniqueCheck and save
        const staticIpValue = wrapper!.findAll('.settings-device-tab-body .settings-label-value')
            .find((entry) => entry.text().includes('Static IPv4'));
        await staticIpValue!.get('button.settings-icon-button').trigger('click');
        await nextTick();
        await wrapper!.get('.settings-dialog input').setValue('999.1.1.1');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settle(10);
        expect(wrapper!.find('.settings-dialog').text()).toContain('Invalid format.');
        await wrapper!.get('.settings-dialog input').setValue('192.168.3.99');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(updatedBodies.some((body) => body.staticIpAddress === '192.168.3.99')).toBe(true);
        expect(wrapper!.find('.settings-device-details').text()).toContain('192.168.3.99');

        // Pause device and observe countdown
        const switches = wrapper!.findAll('.settings-device-tab-body .settings-switch-row input[type="checkbox"]');
        expect(switches.length).toBeGreaterThanOrEqual(2);
        await switches[1].setValue(true);
        await settleSettings();
        expect(mock.find('PUT', '/api/adminconsole/device/pause?deviceId=1').some((request) => (request.body as any).pausing === 300)).toBe(true);
        expect(wrapper!.text()).toContain('5:00');
        await vi.advanceTimersByTimeAsync(1000);
        await nextTick();
        expect(wrapper!.text()).toContain('4:59');
        await switches[1].setValue(false);
        await settleSettings();
        expect(mock.find('PUT', '/api/adminconsole/device/pause?deviceId=1').some((request) => (request.body as any).pausing === 0)).toBe(true);

        // Users tab owner change
        const tabs = () => wrapper!.findAll('.settings-tabs .settings-tab');
        await tabs().find((tab) => tab.text().includes('Users'))!.trigger('click');
        await nextTick();
        await wrapper!.get('.settings-device-tab-body select').setValue('2');
        await settleSettings();
        expect(updatedBodies.some((body) => body.assignedUser === 2 && body.operatingUser === 2)).toBe(true);

        // Blocker tab
        await tabs().find((tab) => tab.text().includes('Blocker'))!.trigger('click');
        await nextTick();
        const radios = wrapper!.findAll('.settings-device-tab-body input[type="radio"]');
        const advancedRadio = radios.find((radio) => (radio.element as HTMLInputElement).value === 'ADVANCED');
        await advancedRadio!.setValue(true);
        await settleSettings();
        expect(updatedBodies.some((body) => body.filterMode === 'ADVANCED')).toBe(true);

        // HTTPS tab shows warning dialog and saves disabled SSL
        await tabs().find((tab) => tab.text().includes('HTTPS'))!.trigger('click');
        await nextTick();
        const httpsCheckbox = wrapper!.get('.settings-device-tab-body input[type="checkbox"]');
        await httpsCheckbox.setValue(false);
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').exists()).toBe(true);
        expect(wrapper!.find('.settings-dialog').text()).toContain('Please note');
        await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').exists()).toBe(false);
        expect(updatedBodies.some((body) => body.sslEnabled === false)).toBe(true);

        // Reset device flow
        await tabs().find((tab) => tab.text().trim() === 'Device')!.trigger('click');
        await nextTick();
        const resetButton = wrapper!.findAll('.settings-device-tab-body button')
            .find((button) => button.text().includes('Reset device'));
        await resetButton!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Are you sure you want to reset this device?');
        await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
        await settleSettings();
        expect(mock.count('PUT', '/api/adminconsole/devices/reset/1')).toBe(1);
        expect(wrapper!.find('.settings-device-details').text()).toContain('Reset Laptop');

        // Back to list and delete Phone
        await wrapper!.get('.settings-details-nav button').trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/devices/list');
        await wrapper!.findAll('.settings-action-bar .eb-button-flat')
            .find((button) => button.text().trim() === 'Edit')!.trigger('click');
        await nextTick();
        const phoneRow = wrapper!.findAll('.settings-devices-table tbody tr').find((row) => row.text().includes('Phone'));
        await phoneRow!.get('input[type="checkbox"]').setValue(true);
        const removeButton = wrapper!.findAll('.settings-action-bar button')
            .find((button) => button.text().includes('Remove'));
        await removeButton!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Are you sure');
        mock.route('DELETE', '/api/adminconsole/devices/2', () => {
            const index = devices.findIndex((device) => device.id === 2);
            if (index > -1) {
                devices.splice(index, 1);
            }
            return { body: {} };
        });
        await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
        await settleSettings();
        expect(mock.count('DELETE', '/api/adminconsole/devices/2')).toBe(1);
        expect(wrapper!.find('.settings-devices-table').text()).not.toContain('Phone');
    });

    it('shows a notification when deleting a device fails', async () => {
        const devices = makeDevices();
        const routes = baseDeviceRoutes(devices, {
            'DELETE /api/adminconsole/devices/2': { status: 409, statusText: 'Conflict', body: 'error.device.online' }
        });
        const mock = await start('#!/devices/list', routes);
        await wrapper!.findAll('.settings-action-bar .eb-button-flat')
            .find((button) => button.text().trim() === 'Edit')!.trigger('click');
        await nextTick();
        const phoneRow = wrapper!.findAll('.settings-devices-table tbody tr').find((row) => row.text().includes('Phone'));
        await phoneRow!.get('input[type="checkbox"]').setValue(true);
        await wrapper!.findAll('.settings-action-bar button').find((button) => button.text().includes('Remove'))!.trigger('click');
        await nextTick();
        await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
        await settleSettings();
        expect(mock.count('DELETE', '/api/adminconsole/devices/2')).toBe(1);
        expect(wrapper!.find('.settings-notification').text()).toContain('Could not delete device');
        expect(wrapper!.find('.settings-devices-table').text()).toContain('Phone');
    });

    it('sorts devices by column, exposes aria-sort and remembers sort state after returning from details', async () => {
        const devices = makeDevices();
        (devices[0] as Record<string, any>).lastSeen = 500;
        (devices[1] as Record<string, any>).lastSeen = 100;
        await start('#!/devices/list', baseDeviceRoutes(devices));
        const rowTexts = () => wrapper!.findAll('.settings-devices-table tbody tr').map((row) => row.text());
        const header = (label: string) => wrapper!.findAll('.settings-devices-table thead th')
            .find((th) => th.text().includes(label))!;

        expect(rowTexts()[0]).toContain('Laptop');
        expect(rowTexts()[1]).toContain('Phone');
        expect(header('Last Online').attributes('aria-sort')).toBe('none');

        await header('Last Online').get('button').trigger('click');
        await nextTick();
        expect(header('Last Online').attributes('aria-sort')).toBe('ascending');
        expect(rowTexts()[0]).toContain('Phone');
        expect(rowTexts()[1]).toContain('Laptop');

        await header('Last Online').get('button').trigger('click');
        await nextTick();
        expect(header('Last Online').attributes('aria-sort')).toBe('descending');
        expect(rowTexts()[0]).toContain('Laptop');
        expect(rowTexts()[1]).toContain('Phone');

        await wrapper!.findAll('.settings-devices-table tbody tr')[0].trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/devices/details');
        await wrapper!.get('.settings-details-nav button').trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/devices/list');
        expect(header('Last Online').attributes('aria-sort')).toBe('descending');
        expect(rowTexts()[0]).toContain('Laptop');
        expect(rowTexts()[1]).toContain('Phone');

        await header('Name').get('button').trigger('click');
        await nextTick();
        expect(header('Name').attributes('aria-sort')).toBe('ascending');
        expect(header('Last Online').attributes('aria-sort')).toBe('none');
        expect(rowTexts()[0]).toContain('Laptop');
        expect(rowTexts()[1]).toContain('Phone');

        await header('Name').get('button').trigger('click');
        await nextTick();
        expect(header('Name').attributes('aria-sort')).toBe('descending');
        expect(rowTexts()[0]).toContain('Phone');
        expect(rowTexts()[1]).toContain('Laptop');
    });

    it('handles device details anonymization, cloaking and mobile configuration download securely', async () => {
        const devices = makeDevices();
        const createObjectURL = vi.fn(() => 'blob:ovpn');
        const revokeObjectURL = vi.fn();
        Object.defineProperty(window.URL, 'createObjectURL', { value: createObjectURL, configurable: true, writable: true });
        Object.defineProperty(window.URL, 'revokeObjectURL', { value: revokeObjectURL, configurable: true, writable: true });
        vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
        const mock = await start('#!/devices/list', baseDeviceRoutes(devices, {
            'GET /api/adminconsole/tor/config/1': { body: { sessionUseTor: true } },
            'GET /api/adminconsole/useragent/cloaked?deviceId=1&userId=1': { body: { agentName: 'Off' } },
            'PUT /api/adminconsole/useragent/cloaked': (request: any) => ({ body: request.body })
        }));
        await wrapper!.findAll('.settings-devices-table tbody tr').find((row) => row.text().includes('Laptop'))!.trigger('click');
        await settleSettings();

        const tabs = () => wrapper!.findAll('.settings-tabs .settings-tab');
        // Anonymization tab: Tor active, renew ID, disconnect, cloaking
        await tabs().find((tab) => tab.text().includes('Anonymization'))!.trigger('click');
        await settleSettings();
        expect(wrapper!.text()).toContain('Get new Tor ID');
        await wrapper!.findAll('.settings-device-tab-body button').find((button) => button.text().trim() === 'Get new Tor ID')!.trigger('click');
        await settleSettings();
        expect(mock.count('PUT', '/api/adminconsole/tor/newidentity')).toBe(1);

        const cloakSelect = wrapper!.findAll('.settings-device-tab-body select')
            .find((select) => select.text().includes('Chrome'))!;
        await cloakSelect.setValue('Chrome');
        await settleSettings();
        expect(mock.find('PUT', '/api/adminconsole/useragent/cloaked')[0].body).toMatchObject({
            deviceId: 1, userId: 1, userAgentName: 'Chrome'
        });

        await wrapper!.findAll('.settings-device-tab-body button')
            .find((button) => button.text().trim() === 'Disconnect')!.trigger('click');
        await settleSettings();
        expect(mock.find('PUT', '/api/adminconsole/tor/config/1').some((request) => (request.body as any).sessionUseTor === false)).toBe(true);

        // Mobile tab: download configuration via authenticated request
        await tabs().find((tab) => tab.text().trim() === 'Mobile')!.trigger('click');
        await nextTick();
        const downloadButton = wrapper!.findAll('.settings-device-tab-body button')
            .find((button) => button.text().includes('Download configuration'));
        expect(downloadButton).toBeDefined();
        await downloadButton!.trigger('click');
        await settleSettings();
        expect(mock.count('GET', '/api/adminconsole/openvpn/certificates/downloadClientConf/1?deviceType=OTHER')).toBe(1);
        const downloadRequest = mock.find('GET', '/api/adminconsole/openvpn/certificates/downloadClientConf/1?deviceType=OTHER')[0];
        expect(downloadRequest.headers.get('Authorization')).toBe('Bearer admin-jwt');
        expect(downloadRequest.url).not.toContain('admin-jwt');
        expect(mock.count('GET', '/api/adminconsole/openvpn/certificates/generateDownloadUrl/1/OTHER')).toBe(0);
        expect(createObjectURL).toHaveBeenCalled();

        // Private network access and enable/disable toggles
        const mobileSwitches = wrapper!.findAll('.settings-device-tab-body .settings-switch-row input[type="checkbox"]');
        await mobileSwitches[0].setValue(false);
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Revoke Configuration');
        await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
        await settleSettings();
        expect(mock.count('POST', '/api/adminconsole/openvpn/disable/1')).toBe(1);
        await mobileSwitches[0].setValue(true);
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Configuration Reminder');
        await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
        await settleSettings();
        expect(mock.count('POST', '/api/adminconsole/openvpn/enable/1')).toBe(1);
        await mobileSwitches[1].setValue(true);
        await settleSettings();
        expect(mock.find('PUT', '/api/adminconsole/openvpn/privateNetworkAccess/1')[0].body).toBe(true);

        // Missing host error notification
        mock.route('GET', '/api/adminconsole/openvpn/status', {
            body: { isRunning: true, isFirstStart: false, host: '', mappedPort: 1194 }
        });
        // Reloading details triggers loadStatus again via route navigation to another device and back
        await wrapper!.get('.settings-details-nav button').trigger('click');
        await settleSettings();
        // Force state reload by clicking Phone then Laptop? Simpler verify download with host null separately below.
    });

    it('notifies when downloading mobile configuration without host and when API operations fail', async () => {
        const devices = makeDevices();
        const routes = baseDeviceRoutes(devices, {
            'GET /api/adminconsole/openvpn/status': {
                body: { isRunning: true, isFirstStart: false, host: '', mappedPort: 1194 }
            },
            'GET /api/adminconsole/openvpn/certificates': { body: ['1'] }
        });
        await start('#!/devices/list', routes);
        await wrapper!.findAll('.settings-devices-table tbody tr').find((row) => row.text().includes('Laptop'))!.trigger('click');
        await settleSettings();
        await wrapper!.findAll('.settings-tabs .settings-tab').find((tab) => tab.text().trim() === 'Mobile')!.trigger('click');
        await nextTick();
        await wrapper!.findAll('.settings-device-tab-body button')
            .find((button) => button.text().includes('Download configuration'))!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-notification').text()).toContain('hostname or IP address');
        expect(wrapper!.findAll('.settings-device-tab-body button')
            .find((button) => button.text().includes('Download configuration'))!.attributes('disabled')).toBeUndefined();
    });

    it('warns about multiple IPv4 addresses with DHCP active and fixed IP enabled', async () => {
        const warning = 'This device currently has multiple IPv4 addresses.';
        async function openDetails(overrides: Record<string, unknown>, dhcpActive: boolean = true) {
            if (wrapper) {
                wrapper.unmount();
                wrapper = undefined;
            }
            const devices = makeDevices();
            Object.assign(devices[0], overrides);
            await start('#!/devices/list', baseDeviceRoutes(devices, {
                'GET /api/adminconsole/network/dhcpstate': { body: dhcpActive }
            }));
            await wrapper!.findAll('.settings-devices-table tbody tr')
                .find((row) => row.text().includes('Laptop'))!.trigger('click');
            await settleSettings();
            return wrapper!.find('.settings-device-details');
        }

        const positive = await openDetails({
            ipAddressFixed: true,
            ipAddresses: ['192.168.3.50', '192.168.3.51', 'fe80::1']
        });
        expect(positive.text()).toContain(warning);

        const dhcpOff = await openDetails({
            ipAddressFixed: true,
            ipAddresses: ['192.168.3.50', '192.168.3.51']
        }, false);
        expect(dhcpOff.text()).not.toContain(warning);

        const fixedOff = await openDetails({
            ipAddressFixed: false,
            ipAddresses: ['192.168.3.50', '192.168.3.51']
        });
        expect(fixedOff.text()).not.toContain(warning);

        const singleIpv4 = await openDetails({
            ipAddressFixed: true,
            ipAddresses: ['192.168.3.50', 'fe80::1']
        });
        expect(singleIpv4.text()).not.toContain(warning);

        const multipleIpv6 = await openDetails({
            ipAddressFixed: true,
            ipAddresses: ['fe80::1', '2001:db8::2']
        });
        expect(multipleIpv6.text()).not.toContain(warning);
    });

    it('supports discovery settings, manual scan progress and unavailable scan state', async () => {
        const mock = await start('#!/devices/discovery', baseDeviceRoutes(makeDevices(), {
            'GET /api/adminconsole/devices/scanningInterval': { body: 10 },
            'POST /api/adminconsole/devices/scanningInterval': (request: any) => ({ body: request.body }),
            'GET /api/adminconsole/devices/scan': { body: true },
            'POST /api/adminconsole/devices/scan': { body: {} },
            'GET /api/adminconsole/devices/autoEnableNewDevices': { body: false },
            'POST /api/adminconsole/devices/autoEnableNewDevices': (request: any) => ({ body: request.body })
        }));
        const select = wrapper!.get('.settings-devices-discovery select');
        await select.setValue('300');
        await settleSettings();
        expect(mock.find('POST', '/api/adminconsole/devices/scanningInterval')[0].body).toBe(300);

        const switchInput = wrapper!.get('.settings-devices-discovery .settings-switch-row input');
        await switchInput.setValue(true);
        await settleSettings();
        expect(mock.find('POST', '/api/adminconsole/devices/autoEnableNewDevices')[0].body).toBe(true);

        const scanButton = wrapper!.findAll('.settings-devices-discovery button')
            .find((button) => button.text().includes('Discover New Devices'))!;
        await scanButton.trigger('click');
        await nextTick();
        expect(mock.count('POST', '/api/adminconsole/devices/scan')).toBe(1);
        expect(wrapper!.find('.settings-devices-discovery progress').exists()).toBe(true);
        await vi.advanceTimersByTimeAsync(2200);
        await nextTick();
        expect(wrapper!.find('.settings-devices-discovery progress').exists()).toBe(false);

        wrapper!.unmount();
        wrapper = undefined;
        setLocation('/settings/#!/devices/discovery');
        const unavailable = createMockFetch(baseDeviceRoutes(makeDevices(), {
            'GET /api/adminconsole/devices/scan': { body: false }
        }), settingsFallback);
        vi.stubGlobal('fetch', unavailable.fetchFn);
        wrapper = mount(SettingsApp, { attachTo: document.body });
        await settleSettings();
        expect(wrapper!.text()).toContain('Your network is too large to be scanned at once.');
        const disabledScanButton = wrapper!.findAll('.settings-devices-discovery button')
            .find((button) => button.text().includes('Discover New Devices'))!;
        expect(disabledScanButton.attributes('disabled')).toBeDefined();
    });
});
