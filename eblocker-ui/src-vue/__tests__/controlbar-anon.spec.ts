/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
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
import ControlbarApp from '../controlbar/App.vue';
import { createMockFetch, setLocation, setWindowWidth, settle, type MockHandler, type MockResponseSpec } from './helpers';
import { makeControlbarRoutes, type ControlbarRouteOptions } from './controlbar-helpers';

async function flush(times: number = 120): Promise<void> {
    await settle(times);
}

function buttonByLabel(wrapper: VueWrapper, label: string) {
    const button = wrapper.findAll('.controlbar-entry-button').find((candidate) => candidate.text().includes(label));
    if (!button) {
        throw new Error('Button not found: ' + label);
    }
    return button;
}

const PROFILES = [
    { id: 1, name: 'Office VPN', enabled: true, temporary: false },
    { id: 2, name: 'Temporary VPN', enabled: true, temporary: true },
    { id: 3, name: 'Disabled VPN', enabled: false, temporary: false },
    { id: 4, name: 'Home VPN', enabled: true, temporary: false }
];

describe('Controlbar anonymization menu', () => {
    let wrapper: VueWrapper | undefined;
    let openSpy: ReturnType<typeof vi.spyOn>;

    beforeEach(() => {
        vi.useFakeTimers();
        setLocation('/controlbar/#!/ctx-123');
        setWindowWidth(1300);
        vi.stubGlobal('fetch', createMockFetch().fetchFn);
        vi.spyOn(window.parent, 'postMessage').mockImplementation(() => undefined);
        openSpy = vi.spyOn(window, 'open').mockImplementation(() => null);
    });

    afterEach(() => {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        vi.useRealTimers();
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
        setLocation('/controlbar/');
        setWindowWidth(1024);
        document.body.innerHTML = '';
        localStorage.clear();
        sessionStorage.clear();
    });

    async function start(options: ControlbarRouteOptions = {}): Promise<ReturnType<typeof createMockFetch>> {
        const mock = createMockFetch(makeControlbarRoutes(options));
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(ControlbarApp);
        await flush();
        return mock;
    }

    function anonEntry(): ReturnType<VueWrapper['find']> {
        return wrapper!.findAll('.controlbar-entry')
            .find((entry) => entry.text().includes('IP-Anon') ||
                entry.text().includes('Tor Network') ||
                entry.text().includes('VPN: '))!;
    }

    it('lists VPN profiles and options, opens the warning dialog and activates/deactivates Tor', async () => {
        const mock = await start({
            vpnProfiles: PROFILES,
            vpnStatus: { profileId: 1, active: false, up: false },
            torConfig: { sessionUseTor: false },
            override: {
                'GET /api/tor/device/showwarnings': { body: true }
            }
        });
        expect(mock.count('GET', '/api/tor/config')).toBeGreaterThanOrEqual(1);
        expect(mock.count('GET', '/api/vpn/profiles')).toBe(1);
        expect(mock.count('GET', '/api/vpn/profiles/status/me')).toBeGreaterThanOrEqual(1);

        expect(anonEntry().find('.controlbar-entry-button').text()).toContain('IP-Anon');
        expect(anonEntry().find('.controlbar-entry-button img').attributes('src'))
            .toBe('/img/icons/ic_security_black_outline.svg');
        expect(anonEntry().find('.controlbar-tooltip').text()).toBe('Activate IP anonymization');

        await buttonByLabel(wrapper!, 'IP-Anon').trigger('click');
        const menu = anonEntry().get('.anon-menu');
        expect((menu.element as HTMLElement).style.display).not.toBe('none');
        expect(menu.text()).toContain('Anonymize via...');
        expect(menu.findAll('.anon-profiles .anon-option .anon-profile-label').map((node) => node.text()))
            .toEqual(['Home VPN', 'Office VPN', 'Tor Network']);
        expect(menu.findAll('.anon-profiles .anon-option').map((row) => row.attributes('title')))
            .toEqual(['Activate Home VPN', 'Activate Office VPN', 'Activate Tor Network']);
        expect(menu.findAll('.anon-options .anon-option .anon-label-cell').map((node) => node.text()))
            .toEqual(['Verify connection', 'Configure']);
        expect(menu.findAll('.anon-options .anon-option img').map((img) => img.attributes('src')))
            .toEqual(['/img/icons/ic_network_check.svg', '/img/icons/ic_settings.svg']);

        // Click Tor Network (warning dialog)
        const torRow = menu.findAll('.anon-profiles .anon-option')[2];
        await torRow.trigger('click');
        await flush();
        expect((anonEntry().get('.anon-menu').element as HTMLElement).style.display).toBe('none');
        const dialog = wrapper!.get('.tor-activation-dialog');
        expect(dialog.text()).toContain('Activate Tor for this device');
        expect(dialog.text()).toContain('Please note that the effective speed of your internet access');
        expect(dialog.text()).toContain('We recommend enabling IP anonymization via Tor');
        expect(dialog.find('a').attributes('href')).toBe('https://eBlocker.org/en/tor_info');
        const checkbox = dialog.get('input[type="checkbox"]');
        expect((checkbox.element as HTMLInputElement).checked).toBe(false);
        expect(mock.count('PUT', '/api/tor/config')).toBe(0);

        // Uncheck warning means showWarnings stays true; check = false
        await checkbox.setValue(true);
        await dialog.get('form').trigger('submit');
        await flush();
        expect(wrapper!.find('.tor-activation-dialog').exists()).toBe(false);
        expect(mock.find('POST', '/api/tor/device/showwarnings')[0].body).toEqual({ showWarnings: false });
        expect(mock.find('PUT', '/api/tor/config')[0].body).toEqual({ sessionUseTor: true });
        expect(anonEntry().find('.controlbar-entry-button').text()).toContain('Tor Network');
        expect(anonEntry().find('.controlbar-entry-button img').attributes('src'))
            .toBe('/img/icons/ic_security_black.svg');
        expect(anonEntry().find('.controlbar-tooltip').text()).toBe('Change or deactivate IP anonymization');

        // New Tor identity option visible while Tor active
        await anonEntry().find('.controlbar-entry-button').trigger('click');
        const activeMenu = anonEntry().get('.anon-menu');
        expect(activeMenu.findAll('.anon-profiles .anon-option')[2].find('.anon-check-cell img').attributes('src'))
            .toBe('/img/icons/ic_check_box_black.svg');
        expect(activeMenu.findAll('.anon-options .anon-option .anon-label-cell').map((node) => node.text()))
            .toEqual(['Verify connection', 'Configure', 'Get a new Tor identity']);
        expect(activeMenu.findAll('.anon-options .controlbar-divider')).toHaveLength(1);
        await activeMenu.findAll('.anon-options .anon-option')[2].trigger('click');
        await flush();
        expect(mock.count('PUT', '/api/tor/newidentity')).toBe(1);
        expect(wrapper!.text()).toContain('Tor identity renewed.');
        expect((anonEntry().get('.anon-menu').element as HTMLElement).style.display).toBe('none');

        // Deactivate Tor
        await anonEntry().find('.controlbar-entry-button').trigger('click');
        await anonEntry().get('.anon-menu').findAll('.anon-profiles .anon-option')[2].trigger('click');
        await flush();
        expect(mock.find('PUT', '/api/tor/config')[1].body).toEqual({ sessionUseTor: false });
        expect(anonEntry().find('.controlbar-entry-button').text()).toContain('IP-Anon');
    });

    it('activates Tor without dialog when warnings are disabled and persists cancel state', async () => {
        const mock = await start({
            vpnStatus: { profileId: 1, active: false, up: false },
            override: {
                'GET /api/tor/device/showwarnings': { body: false }
            }
        });
        await buttonByLabel(wrapper!, 'IP-Anon').trigger('click');
        await anonEntry().get('.anon-menu').findAll('.anon-profiles .anon-option')[1].trigger('click');
        await flush();
        expect(wrapper!.find('.tor-activation-dialog').exists()).toBe(false);
        expect(mock.find('PUT', '/api/tor/config')[0].body).toEqual({ sessionUseTor: true });
        expect(anonEntry().find('.controlbar-entry-button').text()).toContain('Tor Network');

        // restart with warnings true and cancel dialog -> POST showWarnings true, no tor config PUT
        wrapper!.unmount();
        wrapper = undefined;
        const mock2 = await start({
            override: {
                'GET /api/tor/device/showwarnings': { body: true }
            }
        });
        await buttonByLabel(wrapper!, 'IP-Anon').trigger('click');
        await anonEntry().get('.anon-menu').findAll('.anon-profiles .anon-option')[1].trigger('click');
        await flush();
        const dialog = wrapper!.get('.tor-activation-dialog');
        await dialog.findAll('.controlbar-dialog-actions button')[0].trigger('click');
        await flush();
        expect(mock2.find('POST', '/api/tor/device/showwarnings')[0].body).toEqual({ showWarnings: true });
        expect(mock2.count('PUT', '/api/tor/config')).toBe(0);
    });

    it('opens the VPN activation dialog, deactivates Tor, polls status and supports continue/blank page', async () => {
        const topStub = { location: { href: '' } };
        const originalTop = Object.getOwnPropertyDescriptor(window, 'top');
        Object.defineProperty(window, 'top', { value: topStub, configurable: true });

        const mock = await start({
            vpnProfiles: PROFILES,
            vpnStatus: { profileId: 1, active: false, up: false },
            torConfig: { sessionUseTor: true },
            override: {
                'PUT /api/vpn/profiles/4/status/me': { body: {} },
                'GET /api/vpn/profiles/4/status': { body: { profileId: 4, active: true, up: true } }
            }
        });
        expect(anonEntry().find('.controlbar-entry-button').text()).toContain('Tor Network');
        await anonEntry().find('.controlbar-entry-button').trigger('click');
        const menu = anonEntry().get('.anon-menu');
        const homeRow = menu.findAll('.anon-profiles .anon-option')[0];
        expect(homeRow.text()).toContain('Home VPN');
        await homeRow.trigger('click');
        await flush();

        expect(mock.find('PUT', '/api/tor/config')[0].body).toEqual({ sessionUseTor: false });
        expect(mock.find('PUT', '/api/vpn/profiles/4/status/me')[0].body).toBe(true);
        const dialog = wrapper!.get('.vpn-activation-dialog');
        expect(dialog.text()).toContain('Establishing connection to VPN Home VPN');
        expect(dialog.findAll('.vpn-dialog-actions button')[1].attributes('disabled')).toBeDefined();
        expect(dialog.findAll('.vpn-dialog-actions button')[2].attributes('disabled')).toBeDefined();
        expect(dialog.find('.vpn-dialog-spinner').exists()).toBe(true);

        await vi.advanceTimersByTimeAsync(2000);
        await flush();
        expect(mock.count('GET', '/api/vpn/profiles/4/status')).toBe(1);
        expect(dialog.text()).toContain('Connection successfully established.');
        expect(dialog.text()).toContain('If you stay on the current website');
        expect(dialog.find('.vpn-dialog-spinner').exists()).toBe(false);
        expect(dialog.findAll('.vpn-dialog-actions button')[1].attributes('disabled')).toBeUndefined();
        expect(dialog.findAll('.vpn-dialog-actions button')[2].attributes('disabled')).toBeUndefined();

        await dialog.findAll('.vpn-dialog-actions button')[2].trigger('click');
        expect(topStub.location.href).toBe('about:blank');
        await dialog.findAll('.vpn-dialog-actions button')[1].trigger('click');
        await flush();
        expect(wrapper!.find('.vpn-activation-dialog').exists()).toBe(false);

        if (originalTop) {
            Object.defineProperty(window, 'top', originalTop);
        }
    });

    it('shows VPN connection errors and cancels connections', async () => {
        const mock = await start({
            vpnProfiles: PROFILES,
            vpnStatus: { profileId: 1, active: false, up: false },
            torConfig: { sessionUseTor: false },
            override: {
                'PUT /api/vpn/profiles/4/status/me': { body: {} },
                'GET /api/vpn/profiles/4/status': {
                    body: { profileId: 4, active: true, up: false, exitStatus: { code: 1 }, errors: ['DNS failed', 'Timeout'] }
                }
            }
        });
        await buttonByLabel(wrapper!, 'IP-Anon').trigger('click');
        const menu = anonEntry().get('.anon-menu');
        await menu.findAll('.anon-profiles .anon-option')[0].trigger('click');
        await flush();
        const dialog = wrapper!.get('.vpn-activation-dialog');
        await vi.advanceTimersByTimeAsync(2000);
        await flush();
        expect(dialog.text()).toContain('Connection failed.');
        expect(dialog.text()).toContain('Connection errors:');
        expect(dialog.findAll('.vpn-connection-log span').map((span) => span.text()))
            .toEqual(['DNS failed', 'Timeout']);
        expect(dialog.text()).not.toContain('Connection timed out.');
        expect(dialog.find('.vpn-dialog-spinner').exists()).toBe(false);

        await dialog.findAll('.vpn-dialog-actions button')[0].trigger('click');
        await flush();
        expect(wrapper!.find('.vpn-activation-dialog').exists()).toBe(false);
        // Cancel disconnects the profile
        expect(mock.find('PUT', '/api/vpn/profiles/4/status/me')[1].body).toBe(false);
    });

    it('times out the VPN connection after 60 seconds and disconnects', async () => {
        const mock = await start({
            vpnProfiles: PROFILES,
            vpnStatus: { profileId: 1, active: false, up: false },
            torConfig: { sessionUseTor: false },
            override: {
                'PUT /api/vpn/profiles/4/status/me': { body: {} },
                'GET /api/vpn/profiles/4/status': {
                    body: { profileId: 4, active: true, up: false, exitStatus: null, errors: null }
                }
            }
        });
        await buttonByLabel(wrapper!, 'IP-Anon').trigger('click');
        await anonEntry().get('.anon-menu').findAll('.anon-profiles .anon-option')[0].trigger('click');
        await flush();
        const dialog = wrapper!.get('.vpn-activation-dialog');
        await vi.advanceTimersByTimeAsync(60000);
        await flush();
        expect(dialog.text()).toContain('Connection timed out.');
        expect(dialog.find('.vpn-dialog-spinner').exists()).toBe(false);
        expect(mock.find('PUT', '/api/vpn/profiles/4/status/me')[1].body).toBe(false);
    });

    it('warns once when the VPN connection disappears (HTTP 204) and supports configure/check links', async () => {
        const mock = await start({
            vpnProfiles: PROFILES,
            vpnStatus: { profileId: 1, active: true, up: true },
            torConfig: { sessionUseTor: false }
        });
        expect(anonEntry().find('.controlbar-entry-button').text()).toContain('VPN: Office VPN');
        expect(anonEntry().find('.controlbar-entry-button img').attributes('src'))
            .toBe('/img/icons/ic_security_black.svg');

        // Configure opens the console anonymization page
        await anonEntry().find('.controlbar-entry-button').trigger('click');
        await anonEntry().get('.anon-menu').findAll('.anon-options .anon-option')[1].trigger('click');
        expect(openSpy).toHaveBeenCalledWith(
            'https://192.168.3.10:3443/#!/anonymization',
            'eblocker.console.anon'
        );
        // legacy keeps the dropdown open after configure; close it explicitly
        await anonEntry().find('.controlbar-entry-button').trigger('click');

        mock.route('GET', '/api/vpn/profiles/status/me', { status: 204, body: undefined });
        await vi.advanceTimersByTimeAsync(2000);
        await flush();
        expect(wrapper!.text()).toContain('VPN Office VPN is no longer in use.');
        expect(anonEntry().find('.controlbar-entry-button').text()).toContain('IP-Anon');
        const vpnWarnings = () => wrapper!.findAll('.eblocker-notification')
            .filter((item) => item.text().includes('VPN Office VPN'));
        expect(vpnWarnings()).toHaveLength(1);

        await vi.advanceTimersByTimeAsync(2000);
        await flush();
        expect(vpnWarnings()).toHaveLength(1);
    });

    it('cleans up polling timers on unmount', async () => {
        const mock = await start({
            vpnProfiles: PROFILES,
            vpnStatus: { profileId: 1, active: false, up: false }
        });
        await flush();
        const requestCount = mock.requests.length;
        wrapper!.unmount();
        wrapper = undefined;
        await vi.advanceTimersByTimeAsync(10000);
        await settle();
        expect(mock.requests.length).toBe(requestCount);
    });
});
