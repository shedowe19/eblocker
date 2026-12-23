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

function mountApp(): VueWrapper {
    return mount(ControlbarApp);
}

function buttonByLabel(wrapper: VueWrapper, label: string) {
    const button = wrapper.findAll('.controlbar-entry-button').find((candidate) => candidate.text().includes(label));
    if (!button) {
        throw new Error('Button not found: ' + label);
    }
    return button;
}

describe('Controlbar Vue app', () => {
    let wrapper: VueWrapper | undefined;
    let postMessageSpy: ReturnType<typeof vi.spyOn>;
    let openSpy: ReturnType<typeof vi.spyOn>;

    beforeEach(() => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(2026, 11, 18, 12, 0, 0));
        setLocation('/controlbar/#!/ctx-123');
        setWindowWidth(1300);
        vi.stubGlobal('fetch', createMockFetch().fetchFn);
        postMessageSpy = vi.spyOn(window.parent, 'postMessage').mockImplementation(() => undefined);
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
        wrapper = mountApp();
        await settle();
        return mock;
    }

    it('bootstraps token, settings and data and renders the toolbar entries in legacy order', async () => {
        const mock = await start();
        expect(mock.count('GET', '/api/token/CONTROLBAR')).toBe(1);
        expect(mock.count('GET', '/api/settings')).toBe(1);
        expect(mock.count('GET', '/api/controlbar/device')).toBe(1);
        expect(mock.count('GET', '/api/controlbar/users')).toBe(1);
        expect(mock.count('GET', '/api/controlbar/registration')).toBe(1);
        expect(mock.count('GET', '/api/controlbar/console/ip')).toBe(1);
        expect(mock.count('GET', '/api/messages')).toBe(1);
        expect(mock.count('GET', '/api/controlbar/ssl/status')).toBe(1);
        expect(mock.find('GET', '/api/controlbar/device')[0].headers.get('Authorization'))
            .toBe('Bearer jwt-controlbar');
        expect(mock.find('GET', '/api/controlbar/console/ip')[0].headers.get('Scheme'))
            .toBe(window.location.protocol);
        expect(window.location.hash).toBe('#!/ctx-123');
        expect(localStorage.length).toBe(0);
        expect(sessionStorage.length).toBe(0);

        expect(wrapper!.find('.controlbar-frame').exists()).toBe(true);
        expect(wrapper!.find('.loading-container').exists()).toBe(false);
        expect(wrapper!.findAll('.controlbar-entry')).toHaveLength(12);
        const labels = wrapper!.findAll('.controlbar-entry .controlbar-label').map((node) => node.text());
        expect(labels).toEqual([
            'Dashboard', 'Alice', 'Trackers', 'Ads', 'Pick element', 'IP-Anon', 'Cloaking', 'Online Time',
            'Pause', 'Messages', 'Settings', 'Help'
        ]);
        expect(wrapper!.find('.controlbar-entry .controlbar-entry-button img').attributes('src'))
            .toBe('/img/icons/ic_dashboard.svg');
        expect(wrapper!.findAll('.controlbar-entry .controlbar-entry-button img[src="/img/icons/ic_messages_black.svg"]'))
            .toHaveLength(1);
        // Message badge: 3 messages, alert -> red badge
        const messagesEntry = wrapper!.findAll('.controlbar-entry')
            .find((entry) => entry.text().includes('Messages'))!;
        const badge = messagesEntry.find('.controlbar-icon .eblocker-base-badge');
        expect(badge.text()).toBe('3');
        expect(badge.classes()).not.toContain('badge-black');
    });

    it('uses the German locale from settings and translated links', async () => {
        const mock = await start({ language: 'de' });
        const labels = wrapper!.findAll('.controlbar-entry .controlbar-label').map((node) => node.text());
        expect(labels).toEqual([
            'Dashboard', 'Alice', 'Tracker', 'Werbung', 'Element', 'IP-Anon', 'Tarnung', 'Online-Zeiten',
            'Pause', 'Nachrichten', 'Einstellungen', 'Hilfe'
        ]);
        // open the IP-Anon menu and click "Verbindung prüfen"
        await buttonByLabel(wrapper!, 'IP-Anon').trigger('click');
        const rows = wrapper!.findAll('.anon-options .controlbar-dropdown-option');
        expect(rows.map((row) => row.text())).toEqual(['Verbindung prüfen', 'Konfigurieren']);
        await rows[0].trigger('click');
        expect(openSpy).toHaveBeenCalledWith('https://eBlocker.org/de/privacy-check/', '_blank');
        expect(mock.count('GET', '/api/token/CONTROLBAR')).toBe(1);
    });

    it('resolves the page context id from the hash, including "null" and missing ids', async () => {
        setLocation('/controlbar/#!/null');
        const routes: Record<string, MockHandler | MockResponseSpec> = {};
        const base = makeControlbarRoutes();
        Object.keys(base).forEach((key) => {
            routes[key.replace(/ctx-123/g, 'null')] = base[key];
        });
        const mock = createMockFetch(routes);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mountApp();
        await settle();
        expect(mock.count('GET', '/api/filter/stats/null')).toBe(1);
        expect(mock.count('GET', '/api/whitelist/null')).toBe(1);
        expect(mock.count('GET', '/api/filter/blockedAds/null')).toBe(1);
        expect(mock.count('GET', '/api/filter/blockedTrackings/null')).toBe(1);
        wrapper.unmount();
        wrapper = undefined;

        setLocation('/controlbar/');
        const routesUndefined: Record<string, MockHandler | MockResponseSpec> = {};
        Object.keys(base).forEach((key) => {
            routesUndefined[key.replace(/ctx-123/g, 'undefined')] = base[key];
        });
        const mockUndefined = createMockFetch(routesUndefined);
        vi.stubGlobal('fetch', mockUndefined.fetchFn);
        wrapper = mountApp();
        await settle();
        expect(mockUndefined.count('GET', '/api/filter/stats/undefined')).toBe(1);
        expect(mockUndefined.count('GET', '/api/whitelist/undefined')).toBe(1);
    });

    it('shows dashboard, settings, help, activation and renew entries and opens their targets', async () => {
        setWindowWidth(1600);
        await start({
            registration: { registrationState: 'NEW', licenseAboutToExpire: true }
        });
        const entries = wrapper!.findAll('.controlbar-entry');
        expect(entries).toHaveLength(14);
        expect(entries[entries.length - 2].text()).toContain('Activation');
        expect(entries[entries.length - 1].text()).toContain('Renew License');
        expect(entries[entries.length - 1].classes()).not.toContain('restrict-width');
        expect(entries[entries.length - 2].classes()).toContain('restrict-width');

        await buttonByLabel(wrapper!, 'Dashboard').trigger('click');
        expect(openSpy).toHaveBeenNthCalledWith(1, 'https://192.168.3.10:3443/dashboard/', 'eblocker.dashboard');
        await buttonByLabel(wrapper!, 'Settings').trigger('click');
        expect(openSpy).toHaveBeenNthCalledWith(2, 'https://192.168.3.10:3443', 'eblocker.console');
        await buttonByLabel(wrapper!, 'Help').trigger('click');
        expect(openSpy).toHaveBeenNthCalledWith(3, 'https://eblocker.org/docs', '_blank');
        await buttonByLabel(wrapper!, 'Activation').trigger('click');
        expect(openSpy).toHaveBeenNthCalledWith(4, 'https://192.168.3.10:3443', 'eblocker.console');
        await buttonByLabel(wrapper!, 'Renew License').trigger('click');
        expect(openSpy).toHaveBeenNthCalledWith(5, 'https://192.168.3.10:3443', 'eblocker.console');
    });

    it('applies product keys, restricted user profiles, system owners and empty message lists', async () => {
        await start({
            productFeatures: ['BAS'],
            users: {
                '1': { id: 1, name: 'Alice', system: false, containsPin: true, userRole: 'PARENT' },
                '2': { id: 2, name: 'System', system: true, containsPin: false },
                '5': { id: 5, name: 'Owner', system: true, containsPin: false }
            },
            device: {
                assignedUser: 5
            },
            messages: []
        });
        // user hidden because assigned user is system; online time licensed FAM missing; messages empty
        const labels = wrapper!.findAll('.controlbar-entry .controlbar-label').map((node) => node.text());
        expect(labels).toEqual(['Dashboard', 'IP-Anon', 'Pause', 'Settings', 'Help']);

        wrapper!.unmount();
        wrapper = undefined;
        await start({
            device: {
                effectiveUserProfile: { hidden: true, name: 'Child', controlmodeTime: true }
            }
        });
        const restrictedLabels = wrapper!.findAll('.controlbar-entry .controlbar-label').map((node) => node.text());
        expect(restrictedLabels).toEqual(['Dashboard', 'Alice', 'Online Time', 'Help']);
        const onlineButton = buttonByLabel(wrapper!, 'Online Time');
        expect(onlineButton.attributes('aria-haspopup')).toBe('menu');
    });

    it('closes the overlay, respects close icon positions, closes dropdowns first and posts hardened target origin', async () => {
        await start();
        await wrapper!.get('.controlbar-eblocker-icon-right').trigger('click');
        expect(postMessageSpy).toHaveBeenLastCalledWith(
            { type: 'close-eblocker-overlay-right' },
            window.location.origin
        );
        await wrapper!.get('.controlbar-eblocker-icon-left').trigger('click');
        expect(postMessageSpy).toHaveBeenLastCalledWith(
            { type: 'close-eblocker-overlay-left' },
            window.location.origin
        );

        postMessageSpy.mockClear();
        await buttonByLabel(wrapper!, 'Trackers').trigger('click');
        expect(wrapper!.get('.filters-menu').isVisible()).toBe(true);
        await wrapper!.get('.overlay').trigger('click');
        expect(postMessageSpy).not.toHaveBeenCalled();
        expect((wrapper!.get('.filters-menu').element as HTMLElement).style.display).toBe('none');
        await wrapper!.get('.overlay').trigger('click');
        expect(postMessageSpy).toHaveBeenCalledWith(
            { type: 'close-eblocker-overlay' },
            window.location.origin
        );
    });

    it('paginates the toolbar on narrow screens and restores the page on resize', async () => {
        setWindowWidth(300);
        await start();
        expect(wrapper!.findAll('.controlbar-entry')).toHaveLength(1);
        expect(wrapper!.findAll('.controlbar-entry .controlbar-label')[0].text()).toBe('Dashboard');
        expect(wrapper!.find('.controlbar-navigation-right').exists()).toBe(true);
        expect(wrapper!.find('.controlbar-navigation-left img').exists()).toBe(false);

        await wrapper!.get('.controlbar-navigation-right').trigger('click');
        expect(wrapper!.findAll('.controlbar-entry .controlbar-label')[0].text()).toBe('Alice');
        expect(wrapper!.find('.controlbar-navigation-left img').exists()).toBe(true);
        await wrapper!.get('.controlbar-navigation-right').trigger('click');
        expect(wrapper!.findAll('.controlbar-entry .controlbar-label')[0].text()).toBe('Trackers');
        await wrapper!.get('.controlbar-navigation-left').trigger('click');
        expect(wrapper!.findAll('.controlbar-entry .controlbar-label')[0].text()).toBe('Alice');

        // resize to a wide window -> all entries on one page
        setWindowWidth(1300);
        window.dispatchEvent(new Event('resize'));
        await vi.advanceTimersByTimeAsync(0);
        await settle();
        expect(wrapper!.findAll('.controlbar-entry')).toHaveLength(12);
        expect(wrapper!.find('.controlbar-navigation-right').exists()).toBe(false);
    });

    it('renews the token via keepalive and closes the controlbar on idle timeout', async () => {
        // No BAS feature -> no IP-anon polling interval in this long timer test.
        const mock = await start({ productFeatures: ['FAM', 'PRO'] });
        expect(mock.count('GET', '/api/token/CONTROLBAR')).toBe(1);

        await vi.advanceTimersByTimeAsync(300 * 1000);
        await settle();
        expect(mock.count('GET', '/api/token/CONTROLBAR')).toBe(2);
        expect(postMessageSpy).not.toHaveBeenCalled();

        await vi.advanceTimersByTimeAsync(930 * 1000);
        await settle();
        expect(postMessageSpy).toHaveBeenCalledWith(
            { type: 'close-eblocker-overlay' },
            window.location.origin
        );
    });

    it('fails closed when the token request fails but keeps close icons and overlay usable', async () => {
        const errorSpy = vi.spyOn(console, 'error').mockImplementation(() => undefined);
        const mock = await start({
            override: {
                'GET /api/token/CONTROLBAR': { status: 500, statusText: 'Error', body: 'failed' }
            }
        });
        expect(mock.count('GET', '/api/token/CONTROLBAR')).toBe(1);
        expect(mock.count('GET', '/api/controlbar/device')).toBe(0);
        expect(wrapper!.find('.controlbar-frame').exists()).toBe(false);
        expect(wrapper!.find('.loading-container').exists()).toBe(false);
        expect(errorSpy).toHaveBeenCalled();
        await wrapper!.get('.overlay').trigger('click');
        expect(postMessageSpy).toHaveBeenCalledWith(
            { type: 'close-eblocker-overlay' },
            window.location.origin
        );
    });

    it('fails open when backend endpoints fail and falls back to German default settings', async () => {
        const errorSpy = vi.spyOn(console, 'error').mockImplementation(() => undefined);
        await start({
            override: {
                'GET /api/settings': { status: 500, statusText: 'Error', body: 'failed' },
                'GET /api/controlbar/device': { status: 500, statusText: 'Error', body: 'failed' },
                'GET /api/controlbar/users': { status: 500, statusText: 'Error', body: 'failed' },
                'GET /api/controlbar/registration': { status: 500, statusText: 'Error', body: 'failed' },
                'GET /api/messages': { status: 500, statusText: 'Error', body: 'failed' },
                'GET /api/controlbar/ssl/status': { status: 500, statusText: 'Error', body: 'failed' },
                'GET /api/controlbar/console/ip': { status: 500, statusText: 'Error', body: 'failed' }
            }
        });
        expect(errorSpy).toHaveBeenCalled();
        expect(wrapper!.find('.controlbar-frame').exists()).toBe(true);
        const labels = wrapper!.findAll('.controlbar-entry .controlbar-label').map((node) => node.text());
        expect(labels).toEqual(['Dashboard', 'Einstellungen', 'Hilfe', 'Lizenz erneuern']);
        // users error is reported as notification
        expect(wrapper!.text()).toContain('Benutzer konnten nicht geladen werden.');
        // settings fallback opens console root when console URL is missing
        await buttonByLabel(wrapper!, 'Einstellungen').trigger('click');
        expect(openSpy).toHaveBeenCalledWith('/', 'eblocker.console');
        await wrapper!.get('.overlay').trigger('click');
        expect(postMessageSpy).toHaveBeenCalled();
    });
});
