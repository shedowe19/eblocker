import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick } from 'vue';
import SettingsApp from '../settings/App.vue';
import { createMockFetch, setLocation, setWindowWidth, settle, type MockHandler, type MockResponseSpec } from './helpers';
import { makeSettingsRoutes, settingsFallback, settleSettings, type SettingsRouteOptions } from './settings-helpers';

const USERS = [
    { id: 1, name: 'Alice', userRole: 'PARENT', associatedProfileId: 1, system: false, nameKey: 'PARENTAL_CONTROL_USER_NAME' },
    { id: 2, name: 'Standard', userRole: 'OTHER', associatedProfileId: 1, system: true, nameKey: 'SHARED.USER.NAME.STANDARD_USER' }
];

const PROFILES = [
    {
        id: 1, name: 'Profile 1', controlmodeUrls: true, internetAccessRestrictionMode: 1,
        inaccessibleSitesPackages: [10], accessibleSitesPackages: [], controlmodeTime: true,
        controlmodeMaxUsage: true, internetAccessContingents: [], maxUsageTimeByDay: {}
    }
];

function makeDevice(overrides: Record<string, any> = {}): Record<string, any> {
    return {
        id: 1, name: 'Laptop', vendor: 'Acme', hardwareAddress: 'aa:bb:cc:dd:ee:01',
        ipAddresses: ['192.168.3.50'], isOnline: true, enabled: true, paused: false,
        assignedUser: 1, operatingUser: 1, defaultSystemUser: 2, isCurrentDevice: true,
        sslEnabled: true, sslRecordErrorsEnabled: false, filterMode: 'AUTOMATIC',
        filterAdsEnabled: true, filterTrackersEnabled: true, malwareFilterEnabled: true,
        controlBarAutoMode: false, iconMode: 'ON', messageShowInfo: true, messageShowAlert: false,
        messageShowBookmarkDialog: false, messageShowPauseDialog: false, messageShowTorDialog: false,
        messageShowWelcomePage: false, messageShowDnsFilterChangeInfoDialog: false,
        useAnonymizationService: true, routeThroughTor: true, torStrictMode: false,
        mobileState: false, mobilePrivateNetworkAccess: false, isEblocker: false, isGateway: false,
        ...overrides
    };
}

function makeStrictStatus(deviceId: string, overrides: Record<string, any> = {}): Record<string, any> {
    return {
        deviceId,
        checkedAt: '2027-01-01T10:00:00Z',
        cacheTtlSeconds: 3,
        device: { id: deviceId, usesTor: true, state: 'routed' },
        strictMode: {
            deviceId,
            supported: true,
            available: true,
            enabled: false,
            enforced: false,
            failClosed: false,
            reason: 'strict_disabled',
            noteKey: 'adminconsole.doctor.tor.strictMode.disabled',
            state: 'disabled',
            generation: 0,
            blocks: { ipv4: false, ipv6: false, quic: false, lan: false },
            plannedBlocks: [],
            ...overrides
        }
    };
}

function strictModeActive(deviceId: string, state = 'active'): Record<string, any> {
    const outage = state === 'outage';
    return {
        deviceId,
        supported: true,
        available: true,
        enabled: true,
        enforced: true,
        failClosed: true,
        reason: null,
        noteKey: 'adminconsole.doctor.tor.strictMode.enforced',
        state,
        outageSince: outage ? '2027-01-01T09:50:00Z' : null,
        lastTransitionAt: '2027-01-01T09:55:00Z',
        appliedAt: '2027-01-01T09:55:01Z',
        generation: 4,
        blocks: outage
            ? { ipv4: true, ipv6: true, quic: true, lan: true }
            : { ipv4: false, ipv6: true, quic: true, lan: false },
        plannedBlocks: []
    };
}

describe('Settings device details - strict Tor mode toggle', () => {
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

    async function start(options: {
        device: Record<string, any>;
        sessionUseTor?: boolean;
        strictStatus?: Record<string, any>;
        strictStatusFailed?: boolean;
        strictPut?: MockHandler;
        vpnProfiles?: Array<Record<string, any>>;
    }) {
        const device = options.device;
        const sessionUseTor = options.sessionUseTor !== undefined
            ? options.sessionUseTor
            : (device.useAnonymizationService === true && device.routeThroughTor === true);
        const strictStatus = options.strictStatus || makeStrictStatus(String(device.id), device.torStrictMode
            ? strictModeActive(String(device.id))
            : {});
        const extra: Record<string, MockHandler | MockResponseSpec> = {
            'GET /api/adminconsole/devices': () => ({ body: [device] }),
            'GET /api/adminconsole/devices/1': () => ({ body: device }),
            'PUT /api/adminconsole/devices/1': (request: any) => {
                Object.assign(device, request.body);
                return { body: device };
            },
            'GET /api/adminconsole/tor/config/1': () => ({ body: { sessionUseTor } }),
            'PUT /api/adminconsole/tor/config/1': (request: any) => {
                if ((request.body as any).sessionUseTor === false) {
                    device.useAnonymizationService = false;
                    device.torStrictMode = false;
                }
                return { body: request.body };
            },
            'GET /api/adminconsole/vpn/profiles': { body: options.vpnProfiles || [] },
            'GET /api/adminconsole/vpn/profile/status/1': { body: { up: false } },
            'PUT /api/adminconsole/vpn/profile/7/status/1': () => { device.torStrictMode = false; return { body: {} }; },
            'GET /api/adminconsole/vpn/profile/7/status': { body: { active: true, up: true } },
            'GET /api/adminconsole/doctor/tor/status?deviceId=1': options.strictStatusFailed
                ? { status: 500, body: { error: 'boom' } }
                : () => ({ body: strictStatus }),
            'GET /api/adminconsole/network/dhcpstate': { body: true },
            'GET /api/adminconsole/useragent/cloaked?deviceId=1&userId=1': { body: { agentName: 'Off' } },
            'GET /api/adminconsole/useragent/list': { body: ['Firefox', 'Chrome'] },
            'GET /api/adminconsole/openvpn/status': { body: { isRunning: false, isFirstStart: false, host: null } },
            'GET /api/adminconsole/device/pause?deviceId=1': () => ({ body: { pausing: device.paused === true ? 300 : 0, pausingAllowed: true } }),
            'PUT /api/adminconsole/device/pause?deviceId=1': (request: any) => ({ body: request.body })
        };
        if (options.strictPut) {
            extra['PUT /api/adminconsole/tor/strict/1'] = options.strictPut;
        } else {
            extra['PUT /api/adminconsole/tor/strict/1'] = (request: any) => {
                const enabled = (request.body as any).enabled === true;
                device.torStrictMode = enabled;
                strictStatus.strictMode = enabled
                    ? strictModeActive('1')
                    : {
                        deviceId: '1', supported: true, available: true, enabled: false, enforced: false,
                        failClosed: false, reason: 'strict_disabled', noteKey: 'adminconsole.doctor.tor.strictMode.disabled',
                        state: 'disabled', generation: 5, blocks: { ipv4: false, ipv6: false, quic: false, lan: false },
                        plannedBlocks: []
                    };
                return { body: { device: { ...device }, strictMode: strictStatus.strictMode } };
            };
        }
        setLocation('/settings/#!/devices/list');
        const routes = {
            ...makeSettingsRoutes({ devices: [device], users: USERS, profiles: PROFILES }),
            ...extra
        };
        const mock = createMockFetch(routes, settingsFallback);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp, { attachTo: document.body });
        await settleSettings();
        await wrapper.findAll('.settings-devices-table tbody tr')[0].trigger('click');
        await settleSettings();
        const anonTab = wrapper.findAll('.settings-tabs .settings-tab').find((tab) => tab.text().includes('Anonymization'));
        expect(anonTab).toBeDefined();
        await anonTab!.trigger('click');
        await settleSettings();
        return { mock, device, strictStatus };
    }

    it('hides the strict toggle for non-Tor devices', async () => {
        const { mock } = await start({
            device: makeDevice({ useAnonymizationService: false, routeThroughTor: false, torStrictMode: false }),
            sessionUseTor: false
        });
        expect(wrapper!.find('[data-device-strict-card]').exists()).toBe(false);
        expect(wrapper!.find('[data-device-strict-toggle]').exists()).toBe(false);
        expect(mock.count('PUT', '/api/adminconsole/tor/strict/1')).toBe(0);
    });

    it('requires the Q1 confirmation dialog before enabling and sends strict JSON {enabled:true,confirm:true}', async () => {
        const { mock, device, strictStatus } = await start({ device: makeDevice() });
        expect(mock.count('GET', '/api/adminconsole/doctor/tor/status?deviceId=1')).toBe(1);
        const card = wrapper!.get('[data-device-strict-card]');
        expect(card.attributes('data-device-strict-state')).toBe('disabled');
        expect(card.text()).toContain('Strict Tor mode');
        expect(card.get('[data-device-strict-state-badge]').text()).toBe('Disabled');
        const toggle = wrapper!.get('[data-device-strict-toggle]');
        expect((toggle.element as HTMLInputElement).checked).toBe(false);
        expect(toggle.attributes('disabled')).toBeUndefined();

        await toggle.trigger('change');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').exists()).toBe(true);
        const dialogText = wrapper!.find('.settings-dialog').text();
        expect(dialogText).toContain('Enable strict Tor mode?');
        expect(dialogText).toContain('IPv6');
        expect(dialogText).toContain('QUIC');
        expect(dialogText).toContain('LAN');
        expect(dialogText).toContain('admin');
        expect(dialogText).toContain('DNS');
        expect(dialogText).toContain('eBlocker');
        expect(dialogText).toContain('Turning Tor or VPN off clears strict mode');
        expect(dialogText).toContain('fails closed');
        expect(mock.count('PUT', '/api/adminconsole/tor/strict/1')).toBe(0);
        expect((wrapper!.get('[data-device-strict-toggle]').element as HTMLInputElement).checked).toBe(false);

        // Cancel keeps the toggle off and sends nothing.
        const cancel = wrapper!.findAll('.settings-dialog button').find((button) => button.text().trim() === 'Cancel');
        await cancel!.trigger('click');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').exists()).toBe(false);
        expect(mock.count('PUT', '/api/adminconsole/tor/strict/1')).toBe(0);
        expect((wrapper!.get('[data-device-strict-toggle]').element as HTMLInputElement).checked).toBe(false);

        // Confirm enables strict mode with strict JSON body only.
        await wrapper!.get('[data-device-strict-toggle]').trigger('change');
        await nextTick();
        await wrapper!.find('.settings-dialog form').trigger('submit');
        await settleSettings();
        const calls = mock.find('PUT', '/api/adminconsole/tor/strict/1');
        expect(calls).toHaveLength(1);
        expect(calls[0].body).toEqual({ enabled: true, confirm: true });
        expect(Object.keys(calls[0].body as Record<string, unknown>).sort()).toEqual(['confirm', 'enabled']);
        expect(device.torStrictMode).toBe(true);
        expect(strictStatus.strictMode.enforced).toBe(true);
        const updatedCard = wrapper!.get('[data-device-strict-card]');
        expect(updatedCard.attributes('data-device-strict-state')).toBe('active');
        expect(updatedCard.attributes('data-device-strict-enabled')).toBe('true');
        expect(updatedCard.get('[data-device-strict-state-badge]').text()).toBe('Active (fail-closed)');
        expect(updatedCard.text()).toContain('Active and enforced (fail-closed)');
        expect((wrapper!.get('[data-device-strict-toggle]').element as HTMLInputElement).checked).toBe(true);
        expect(wrapper!.get('[data-device-strict-notice]').text()).toContain('Strict Tor mode enabled');
        // Generic device PUT was not used to change the flag.
        expect(mock.count('PUT', '/api/adminconsole/devices/1')).toBe(0);
    });

    it('shows outage state and warning for strict status on the device card', async () => {
        const device = makeDevice({ torStrictMode: true });
        await start({
            device,
            strictStatus: makeStrictStatus('1', strictModeActive('1', 'outage'))
        });
        const card = wrapper!.get('[data-device-strict-card]');
        expect(card.attributes('data-device-strict-state')).toBe('outage');
        expect(card.get('[data-device-strict-state-badge]').text()).toBe('Outage (fail-closed)');
        expect(card.get('[data-device-strict-outage]').text()).toContain('all traffic of this device is blocked');
        expect(card.get('[data-device-strict-outage]').text()).toContain('LAN and admin access');
    });

    it('disables strict mode immediately with {enabled:false} without a confirmation dialog', async () => {
        const { mock, device } = await start({ device: makeDevice({ torStrictMode: true }) });
        expect((wrapper!.get('[data-device-strict-toggle]').element as HTMLInputElement).checked).toBe(true);
        await wrapper!.get('[data-device-strict-toggle]').trigger('change');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').exists()).toBe(false);
        const calls = mock.find('PUT', '/api/adminconsole/tor/strict/1');
        expect(calls).toHaveLength(1);
        expect(calls[0].body).toEqual({ enabled: false });
        expect(device.torStrictMode).toBe(false);
        expect((wrapper!.get('[data-device-strict-toggle]').element as HTMLInputElement).checked).toBe(false);
        expect(wrapper!.get('[data-device-strict-notice]').text()).toContain('Strict Tor mode disabled');
        expect(wrapper!.get('[data-device-strict-card]').get('[data-device-strict-state-badge]').text()).toBe('Disabled');
    });

    it('maps strict endpoint error tokens and HTTP statuses and keeps the toggle unchecked on failure', async () => {
        const device = makeDevice();
        const cases: Array<{ status: number; body: unknown; expected: string }> = [
            { status: 400, body: 'adminconsole.tor.strict.error.confirmationRequired', expected: 'Confirmation is required to enable strict Tor mode.' },
            { status: 400, body: 'adminconsole.tor.strict.error.notRouted', expected: 'The device is not routed through Tor.' },
            { status: 400, body: 'adminconsole.tor.strict.error.deviceDisabled', expected: 'The device is disabled.' },
            { status: 400, body: 'adminconsole.tor.strict.error.invalidRequest', expected: 'The strict-mode request is invalid.' },
            { status: 404, body: 'adminconsole.tor.strict.error.deviceNotFound', expected: 'The device was not found.' },
            { status: 403, body: 'forbidden', expected: 'You do not have permission to change strict Tor mode.' },
            { status: 500, body: 'boom', expected: 'Strict Tor mode could not be changed.' }
        ];
        let current: { status: number; body: unknown } = cases[0];
        const { mock } = await start({
            device,
            strictPut: async () => ({ status: current.status, body: current.body })
        });
        for (const entry of cases) {
            current = entry;
            await wrapper!.get('[data-device-strict-toggle]').trigger('change');
            await nextTick();
            await wrapper!.find('.settings-dialog form').trigger('submit');
            await settleSettings();
            expect(wrapper!.get('[data-device-strict-error]').text()).toContain(entry.expected);
            expect(wrapper!.get('[data-device-strict-card]').attributes('data-device-strict-enabled')).toBe('false');
            expect((wrapper!.get('[data-device-strict-toggle]').element as HTMLInputElement).checked).toBe(false);
            expect(wrapper!.find('.settings-dialog').exists()).toBe(false);
        }
        expect(mock.count('PUT', '/api/adminconsole/tor/strict/1')).toBe(cases.length);
    });

    it('keeps the toggle checked and reports localized errors when disabling fails', async () => {
        const device = makeDevice({ torStrictMode: true });
        let status = 404;
        let body: unknown = 'adminconsole.tor.strict.error.deviceNotFound';
        const { mock } = await start({
            device,
            strictPut: async () => ({ status, body })
        });
        await wrapper!.get('[data-device-strict-toggle]').trigger('change');
        await settleSettings();
        expect(wrapper!.get('[data-device-strict-error]').text()).toBe('The device was not found.');
        expect(wrapper!.get('[data-device-strict-card]').attributes('data-device-strict-enabled')).toBe('true');
        expect((wrapper!.get('[data-device-strict-toggle]').element as HTMLInputElement).checked).toBe(true);
        expect(mock.count('PUT', '/api/adminconsole/tor/strict/1')).toBe(1);

        status = 403;
        body = 'forbidden';
        await wrapper!.get('[data-device-strict-toggle]').trigger('change');
        await settleSettings();
        expect(wrapper!.get('[data-device-strict-error]').text()).toBe('You do not have permission to change strict Tor mode.');
        expect((wrapper!.get('[data-device-strict-toggle]').element as HTMLInputElement).checked).toBe(true);
    });

    it('disables the strict toggle and explains why when the device is not eligible', async () => {
        const { mock } = await start({
            device: makeDevice({ enabled: false, paused: true, torStrictMode: false })
        });
        const toggle = wrapper!.get('[data-device-strict-toggle]');
        expect(toggle.attributes('disabled')).toBeDefined();
        expect(wrapper!.get('[data-device-strict-hint]').text()).toContain('Enable this device and route it through Tor');
        await toggle.trigger('change');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').exists()).toBe(false);
        expect(mock.count('PUT', '/api/adminconsole/tor/strict/1')).toBe(0);
    });

    it('uses state-aware hints for enforced, pending and failed strict status', async () => {
        const enforced = await start({
            device: makeDevice({ torStrictMode: true }),
            strictStatus: makeStrictStatus('1', strictModeActive('1'))
        });
        expect(wrapper!.get('[data-device-strict-hint]').text()).toContain('enforced fail-closed');
        expect(wrapper!.get('[data-device-strict-hint]').text()).not.toContain('enforcement is pending');
        wrapper!.unmount();
        wrapper = undefined;

        await start({
            device: makeDevice({ torStrictMode: true }),
            strictStatus: makeStrictStatus('1', {
                enabled: true, enforced: false, failClosed: false,
                reason: 'enforcement_pending',
                noteKey: 'adminconsole.doctor.tor.strictMode.enforcementPending',
                state: 'unknown',
                blocks: { ipv4: false, ipv6: false, quic: false, lan: false },
                plannedBlocks: []
            })
        });
        expect(wrapper!.get('[data-device-strict-hint]').text()).toContain('enforcement is pending');
        expect(wrapper!.get('[data-device-strict-hint]').text()).not.toContain('enforced fail-closed');
        expect(wrapper!.get('[data-device-strict-state-badge]').text()).toBe('Unknown (fail-closed)');
        expect(wrapper!.get('[data-device-strict-state-line]').text()).toContain('Enforcement pending');
        wrapper!.unmount();
        wrapper = undefined;

        await start({
            device: makeDevice({ torStrictMode: true }),
            strictStatus: makeStrictStatus('1', {
                enabled: true, enforced: false, failClosed: false,
                reason: 'enforcement_failed',
                noteKey: 'adminconsole.doctor.tor.strictMode.enforcementFailed',
                state: 'active',
                blocks: { ipv4: false, ipv6: false, quic: false, lan: false },
                plannedBlocks: []
            })
        });
        expect(wrapper!.get('[data-device-strict-hint]').text()).toContain('enforcement failed');
        expect(wrapper!.get('[data-device-strict-hint]').text()).not.toContain('enforced fail-closed');
        expect(wrapper!.get('[data-device-strict-state-badge]').text()).toBe('Active (fail-closed)');
        expect(wrapper!.get('[data-device-strict-state-line]').text()).toContain('Enforcement failed');
        void enforced;
    });

    it('shows a neutral unknown state when the strict status fetch fails with a stored flag', async () => {
        await start({
            device: makeDevice({ torStrictMode: true }),
            strictStatusFailed: true
        });
        const card = wrapper!.get('[data-device-strict-card]');
        expect(card.attributes('data-device-strict-state')).toBe('unavailable');
        const badge = card.get('[data-device-strict-state-badge]');
        expect(badge.text()).toBe('Unknown (status unavailable)');
        expect(badge.classes()).toContain('tor-status-badge-neutral');
        expect(badge.classes()).not.toContain('tor-status-badge-ok');
        expect(card.get('[data-device-strict-hint]').text()).toContain('current enforcement state is unavailable');
        expect(card.get('[data-device-strict-hint]').text()).not.toContain('enforced fail-closed');
        expect(card.get('[data-device-strict-state-line]').text()).toContain('stored setting is enabled');
        expect((card.get('[data-device-strict-toggle]').element as HTMLInputElement).checked).toBe(true);
        expect(card.text()).toContain('Strict Tor mode enabled');
        expect(card.find('[data-device-strict-error]').exists()).toBe(false);
    });

    it('keeps the neutral unavailable state during persistent status retries without flickering to Enabled', async () => {
        const device = makeDevice({ torStrictMode: true });
        const { mock } = await start({ device, strictStatusFailed: true });
        const statusUrl = '/api/adminconsole/doctor/tor/status?deviceId=1';
        const card = () => wrapper!.get('[data-device-strict-card]');
        expect(card().attributes('data-device-strict-state')).toBe('unavailable');
        expect(card().get('[data-device-strict-state-badge]').text()).toBe('Unknown (status unavailable)');
        expect(card().get('[data-device-strict-state-badge]').classes()).toContain('tor-status-badge-neutral');
        expect(mock.count('GET', statusUrl)).toBe(1);

        let releaseRetry: ((value: MockResponseSpec) => void) | null = null;
        mock.route('GET', statusUrl, () => new Promise<MockResponseSpec>((resolve) => {
            releaseRetry = resolve;
        }));
        await vi.advanceTimersByTimeAsync(4000);
        await settleSettings();
        expect(mock.count('GET', statusUrl)).toBe(2);
        expect(releaseRetry).not.toBeNull();
        // While the retry after a previous failure is still in flight, the card
        // must not optimistically fall back to the green "Enabled" label.
        expect(card().attributes('data-device-strict-state')).toBe('unavailable');
        expect(card().get('[data-device-strict-state-badge]').text()).toBe('Unknown (status unavailable)');
        expect(card().get('[data-device-strict-state-badge]').text()).not.toBe('Enabled');
        expect(card().get('[data-device-strict-state-badge]').classes()).not.toContain('tor-status-badge-ok');
        expect(card().get('[data-device-strict-hint]').text()).toContain('current enforcement state is unavailable');
        expect(card().get('[data-device-strict-hint]').text()).not.toContain('enforced fail-closed');

        releaseRetry!({ status: 500, body: { error: 'boom' } });
        await settleSettings();
        expect(card().attributes('data-device-strict-state')).toBe('unavailable');
        expect(card().get('[data-device-strict-state-badge]').text()).toBe('Unknown (status unavailable)');

        // Another persistent failure poll must never render an enabled/enforced claim.
        mock.route('GET', statusUrl, { status: 500, body: { error: 'boom' } });
        await vi.advanceTimersByTimeAsync(4000);
        await settleSettings();
        expect(mock.count('GET', statusUrl)).toBeGreaterThanOrEqual(3);
        expect(card().attributes('data-device-strict-state')).toBe('unavailable');
        expect(card().get('[data-device-strict-state-badge]').text()).toBe('Unknown (status unavailable)');
        expect(card().get('[data-device-strict-state-badge]').classes()).not.toContain('tor-status-badge-ok');

        // Recovery: a successful status response clears the failure flag.
        mock.route('GET', statusUrl, { body: makeStrictStatus('1', strictModeActive('1')) });
        await vi.advanceTimersByTimeAsync(4000);
        await settleSettings();
        expect(card().attributes('data-device-strict-state')).toBe('active');
        expect(card().get('[data-device-strict-state-badge]').text()).toBe('Active (fail-closed)');
    });

    it('clears strict mode locally, hides the toggle and shows a notice when Tor is turned off', async () => {
        const { device } = await start({ device: makeDevice({ torStrictMode: true }) });
        expect(wrapper!.find('[data-device-strict-card]').exists()).toBe(true);
        const disconnect = wrapper!.findAll('.settings-device-tab-body button')
            .find((button) => button.text().trim() === 'Disconnect');
        await disconnect!.trigger('click');
        await settleSettings();
        expect(device.torStrictMode).toBe(false);
        expect(wrapper!.find('[data-device-strict-card]').exists()).toBe(false);
        expect(wrapper!.get('[data-device-strict-notice]').text()).toContain('Strict mode was disabled because Tor was turned off');
    });

    it('clears strict mode locally and shows a notice when a VPN profile is enabled', async () => {
        const vpnProfiles = [{ id: 7, name: 'Work VPN', enabled: true, temporary: false }];
        const { device } = await start({
            device: makeDevice({ torStrictMode: true, useAnonymizationService: false, routeThroughTor: false }),
            sessionUseTor: false,
            vpnProfiles
        });
        const select = wrapper!.findAll('.settings-device-tab-body select')[0];
        const vpnOption = select.findAll('option').find((option) => option.text().includes('Work VPN'));
        expect(vpnOption).toBeDefined();
        (select.element as HTMLSelectElement).selectedIndex = 1;
        await select.trigger('change');
        const connect = wrapper!.findAll('.settings-device-tab-body button')
            .find((button) => button.text().trim() === 'Connect');
        await connect!.trigger('click');
        await settleSettings();
        expect(device.torStrictMode).toBe(false);
        expect(wrapper!.get('[data-device-strict-notice]').text()).toContain('Strict mode was disabled because a VPN connection was enabled');
        expect(wrapper!.find('[data-device-strict-card]').exists()).toBe(false);
    });
});
