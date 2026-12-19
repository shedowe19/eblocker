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
import { nextTick } from 'vue';
import SetupApp from '../setup/App.vue';
import {
    createMockFetch,
    setLocation,
    settle,
    type MockHandler,
    type MockResponseSpec
} from './helpers';

const TOKEN_DATA = {
    token: 'setup-jwt',
    appContext: 'SETUP',
    expiresOn: 9999999999,
    passwordRequired: false
};

function makeSetupRoutes(overrides: Record<string, MockHandler | MockResponseSpec> = {}): Record<string, MockHandler | MockResponseSpec> {
    const licenseDate = new Date(2026, 11, 18, 12, 0, 0).getTime();
    return {
        'GET /api/token/SETUP': { body: TOKEN_DATA },
        'GET /api/settings': { body: { language: 'en', country: 'DE', timezone: 'Europe/Berlin', clock24: true } },
        'GET /controlbar/console/ip': { body: 'https://192.168.3.10:3443' },
        'GET /devices': {
            body: [
                { isEblocker: false, enabled: true, isOnline: true, ipAddress: '192.168.3.50' },
                { isEblocker: true, enabled: true, isOnline: true, ipAddress: '192.168.3.10' }
            ]
        },
        'GET /network/setupPageInfo': {
            body: {
                automatic: true,
                ipAddress: '192.168.3.10',
                gateway: '192.168.3.1',
                userIpAddress: '192.168.3.50'
            }
        },
        'GET /registration': {
            body: {
                registrationState: 'OK',
                licenseLifetime: false,
                licenseNotValidAfter: licenseDate,
                productInfo: { productName: 'eBlocker Pro (Test Edition)' }
            }
        },
        'GET /api/adminconsole/systemstatus': { body: { executionState: 'RUNNING' } },
        ...overrides
    };
}

describe('Setup Vue app', () => {
    let wrapper: VueWrapper | undefined;

    beforeEach(() => {
        setLocation('/setup/');
        vi.stubGlobal('fetch', createMockFetch().fetchFn);
    });

    afterEach(() => {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        vi.useRealTimers();
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
        setLocation('/setup/');
        document.body.innerHTML = '';
    });

    it('bootstraps with token, settings and status data and renders the setup summary', async () => {
        const mock = createMockFetch(makeSetupRoutes());
        vi.stubGlobal('fetch', mock.fetchFn);
        const openSpy = vi.spyOn(window, 'open').mockImplementation(() => null);
        wrapper = mount(SetupApp);
        await settle();

        expect(mock.count('GET', '/api/token/SETUP')).toBe(1);
        expect(mock.count('GET', '/api/settings')).toBe(1);
        expect(mock.find('GET', '/api/settings')[0].headers.get('Authorization'))
            .toBe('Bearer setup-jwt');
        const consoleRequest = mock.find('GET', '/controlbar/console/ip')[0];
        expect(consoleRequest.headers.get('Scheme')).toBe(window.location.protocol);
        expect(consoleRequest.headers.get('Authorization')).toBe('Bearer setup-jwt');
        expect(mock.count('GET', '/devices')).toBe(1);
        expect(mock.count('GET', '/network/setupPageInfo')).toBe(1);
        expect(mock.count('GET', '/registration')).toBe(1);

        const text = wrapper.text();
        expect(text).toContain('Welcome to eBlocker');
        expect(text).toContain('eBlocker license:');
        expect(text).toContain('eBlocker Pro');
        expect(text).not.toContain('(Test Edition)');
        expect(text).toContain('valid until Dec 18, 2026');
        expect(text).toContain('Plug-and-Play (automatic)');
        expect(text).toContain('192.168.3.10');
        expect(text).toContain('192.168.3.1');
        expect(text).toContain('192.168.3.50');
        expect(wrapper.find('.setup-lang-flag').attributes('src')).toBe('/img/flags/de.svg');
        expect(wrapper.find('.translate-label').text()).toBe('Deutsch');
        expect(wrapper.findAll('img[src="/img/icons/ic_check_circle.svg"]').length).toBeGreaterThanOrEqual(3);
        expect(document.title).toBe('eBlocker Setup');

        const footerButtons = wrapper.findAll('.setup-footer button');
        expect(footerButtons).toHaveLength(2);
        await footerButtons[0].trigger('click');
        await footerButtons[1].trigger('click');
        expect(openSpy).toHaveBeenNthCalledWith(1, '/dashboard', '_blank');
        expect(openSpy).toHaveBeenNthCalledWith(2, '/', '_blank');
    });

    it('toggles language via the toolbar and reformats translated values', async () => {
        const mock = createMockFetch(makeSetupRoutes());
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SetupApp);
        await settle();
        const requestCount = mock.requests.length;

        await wrapper.get('.setup-toolbar-lang').trigger('click');
        await settle();

        expect(wrapper.text()).toContain('Willkommen bei eBlocker');
        expect(wrapper.text()).toContain('Netzwerkschutz:');
        expect(wrapper.text()).toContain('Plug-and-Play (automatisch)');
        expect(wrapper.text()).toContain('18. Dez. 2026');
        expect(wrapper.get('.translate-label').text()).toBe('English');
        expect(wrapper.get('.setup-lang-flag').attributes('src')).toBe('/img/flags/us.svg');
        expect(document.title).toBe('eBlocker Setup');
        expect(mock.requests.length).toBe(requestCount);
    });

    it('uses the language from settings when no route language is present', async () => {
        const mock = createMockFetch(makeSetupRoutes({
            'GET /api/settings': { body: { language: 'de' } }
        }));
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SetupApp);
        await settle();
        expect(wrapper.text()).toContain('Willkommen bei eBlocker');
        expect(wrapper.get('.translate-label').text()).toBe('English');
    });

    it('prefers the route language over settings', async () => {
        setLocation('/setup/#!/en');
        const mock = createMockFetch(makeSetupRoutes({
            'GET /api/settings': { body: { language: 'de' } }
        }));
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SetupApp);
        await settle();
        expect(wrapper.text()).toContain('Welcome to eBlocker');
        expect(wrapper.get('.translate-label').text()).toBe('Deutsch');
    });

    it('toggles the control bar iframe and validates close messages', async () => {
        const mock = createMockFetch(makeSetupRoutes());
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SetupApp);
        await settle();

        expect(wrapper.find('#iframe-for-controlbar').exists()).toBe(false);
        await wrapper.get('.setup-eblocker-icon-right').trigger('click');
        await nextTick();
        const iframeWrapper = wrapper.get('#iframe-for-controlbar');
        expect(iframeWrapper.attributes('src')).toBe('../controlbar/index.html#!/null');
        expect(wrapper.get('.setup-eblocker-icon-right img').attributes('src'))
            .toBe('/img/eblocker-icon-50x50.png');

        const iframe = iframeWrapper.element as HTMLIFrameElement;
        Object.defineProperty(iframe, 'contentWindow', { value: window, configurable: true });

        window.dispatchEvent(new MessageEvent('message', {
            data: { type: 'close-eblocker-overlay' },
            origin: 'https://evil.example',
            source: window
        }));
        await nextTick();
        expect(wrapper.find('#iframe-for-controlbar').exists()).toBe(true);

        window.dispatchEvent(new MessageEvent('message', {
            data: { type: 'close-eblocker-overlay-unexpected-other' },
            origin: window.location.origin,
            source: window
        }));
        await nextTick();
        expect(wrapper.find('#iframe-for-controlbar').exists()).toBe(false);
        expect(wrapper.find('.setup-eblocker-icon-right img').attributes('src'))
            .toBe('/img/eblocker-icon-44x44.png');

        // Open again and verify a valid close message hides the iframe.
        await wrapper.get('.setup-eblocker-icon-right').trigger('click');
        await nextTick();
        const reopened = wrapper.get('#iframe-for-controlbar').element as HTMLIFrameElement;
        Object.defineProperty(reopened, 'contentWindow', { value: window, configurable: true });
        window.dispatchEvent(new MessageEvent('message', {
            data: { type: 'close-eblocker-overlay' },
            origin: window.location.origin,
            source: window
        }));
        await nextTick();
        expect(wrapper.find('#iframe-for-controlbar').exists()).toBe(false);
    });

    it('renders the expired view and resumes into the main view', async () => {
        setLocation('/setup/#!/expired');
        const mock = createMockFetch(makeSetupRoutes());
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SetupApp);
        await settle();

        expect(wrapper.text()).toContain('Setup stopped');
        expect(mock.count('GET', '/api/token/SETUP')).toBe(0);
        await wrapper.get('.setup-expired-actions button').trigger('click');
        await settle();
        expect(window.location.hash).toBe('#!/');
        expect(mock.count('GET', '/api/token/SETUP')).toBe(1);
        expect(wrapper.text()).toContain('Welcome to eBlocker');
    });

    it('shows the license activation action for an unregistered eBlocker', async () => {
        const mock = createMockFetch(makeSetupRoutes({
            'GET /registration': { body: { registrationState: 'NEW' } }
        }));
        vi.stubGlobal('fetch', mock.fetchFn);
        const openSpy = vi.spyOn(window, 'open').mockImplementation(() => null);
        wrapper = mount(SetupApp);
        await settle();
        expect(wrapper.text()).toContain('Activate license');
        const activateButton = wrapper.findAll('.setup-license-new button')[0];
        await activateButton.trigger('click');
        expect(openSpy).toHaveBeenCalledWith('/', 'eblocker.console');
        expect(wrapper.findAll('img[src="/img/icons/ic_error.svg"]').length).toBeGreaterThanOrEqual(1);
    });

    it('shows the product name and offline activation for an OK_UNREGISTERED fallback license', async () => {
        const mock = createMockFetch(makeSetupRoutes({
            'GET /registration': {
                body: {
                    registrationState: 'OK_UNREGISTERED',
                    licenseLifetime: false,
                    productInfo: {
                        productId: 'FAMLFT',
                        productName: 'eBlocker Family Lifetime (Cube)',
                        productFeatures: ['WOL', 'BAS', 'PRO', 'FAM']
                    }
                }
            }
        }));
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SetupApp);
        await settle();
        const row = wrapper.find('.setup-status-component-license');
        expect(row.find('.setup-license-ok').exists()).toBe(true);
        expect(row.text()).toContain('eBlocker Family Lifetime');
        expect(row.text()).toContain('Offline activation');
        expect(row.text()).not.toContain('Activate license');
        expect(row.text()).not.toContain('(Cube)');
        expect(row.find('.setup-license-valid').exists()).toBe(false);
        expect(row.find('.setup-license-row').classes()).toContain('setup-padding-top');
        expect(row.find('.setup-license-row').classes()).not.toContain('setup-license-new');
    });

    it('shows the German offline activation label for an OK_UNREGISTERED fallback license', async () => {
        const mock = createMockFetch(makeSetupRoutes({
            'GET /api/settings': { body: { language: 'de', country: 'DE', timezone: 'Europe/Berlin', clock24: true } },
            'GET /registration': {
                body: {
                    registrationState: 'OK_UNREGISTERED',
                    licenseLifetime: false,
                    productInfo: {
                        productId: 'FAMLFT',
                        productName: 'eBlocker Family Lifetime (Cube)',
                        productFeatures: ['WOL', 'BAS', 'PRO', 'FAM']
                    }
                }
            }
        }));
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SetupApp);
        await settle();
        const row = wrapper.find('.setup-status-component-license');
        expect(row.text()).toContain('eBlocker Family Lifetime');
        expect(row.text()).toContain('Offline-Aktivierung');
        expect(row.text()).not.toContain('Lizenz aktivieren');
    });

    it('shows the local license label for an auto-provisioned OK_UNREGISTERED license', async () => {
        const mock = createMockFetch(makeSetupRoutes({
            'GET /registration': {
                body: {
                    registrationState: 'OK_UNREGISTERED',
                    licenseLifetime: false,
                    localMode: true,
                    productInfo: {
                        productId: 'FAMLFT',
                        productName: 'eBlocker Family Lifetime (Cube)',
                        productFeatures: ['WOL', 'BAS', 'PRO', 'FAM']
                    }
                }
            }
        }));
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SetupApp);
        await settle();
        const row = wrapper.find('.setup-status-component-license');
        expect(row.find('.setup-license-ok').exists()).toBe(true);
        expect(row.text()).toContain('eBlocker Family Lifetime');
        expect(row.text()).toContain('Local license');
        expect(row.text()).not.toContain('Offline activation');
        expect(row.text()).not.toContain('Activate license');
        expect(row.text()).not.toContain('(Cube)');
    });

    it('shows the German local license label for a local OK_UNREGISTERED license', async () => {
        const mock = createMockFetch(makeSetupRoutes({
            'GET /api/settings': { body: { language: 'de', country: 'DE', timezone: 'Europe/Berlin', clock24: true } },
            'GET /registration': {
                body: {
                    registrationState: 'OK_UNREGISTERED',
                    licenseLifetime: false,
                    localMode: true,
                    productInfo: {
                        productId: 'FAMLFT',
                        productName: 'eBlocker Family Lifetime (Cube)',
                        productFeatures: ['WOL', 'BAS', 'PRO', 'FAM']
                    }
                }
            }
        }));
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SetupApp);
        await settle();
        const row = wrapper.find('.setup-status-component-license');
        expect(row.text()).toContain('eBlocker Family Lifetime');
        expect(row.text()).toContain('Lokale Lizenz');
        expect(row.text()).not.toContain('Offline-Aktivierung');
        expect(row.text()).not.toContain('Lizenz aktivieren');
    });

    it('shows offline state messages when the server stops responding', async () => {
        vi.useFakeTimers();
        const mock = createMockFetch(makeSetupRoutes({
            'GET /api/adminconsole/systemstatus': { body: { executionState: 'DOWN' } }
        }));
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SetupApp);
        await settle();
        expect(wrapper.text()).not.toContain('(unavailable)');

        await vi.advanceTimersByTimeAsync(3000);
        await settle();
        expect(wrapper.text()).not.toContain('(unavailable)');
        await vi.advanceTimersByTimeAsync(3000);
        await settle();
        expect(wrapper.text()).not.toContain('(unavailable)');
        await vi.advanceTimersByTimeAsync(3000);
        await settle();
        expect(wrapper.text()).toContain('(unavailable)');
        expect(wrapper.find('.setup-offline-text').exists()).toBe(true);
    });

    it('shows the expired view after the idle timeout and renews the token via keepalive', async () => {
        vi.useFakeTimers();
        const mock = createMockFetch(makeSetupRoutes());
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SetupApp);
        await settle();
        expect(mock.count('GET', '/api/token/SETUP')).toBe(1);

        await vi.advanceTimersByTimeAsync(1200 * 1000);
        await settle();
        expect(mock.count('GET', '/api/token/SETUP')).toBeGreaterThanOrEqual(5);
        await vi.advanceTimersByTimeAsync(30 * 1000);
        await settle();

        expect(window.location.hash).toBe('#!/expired');
        expect(wrapper.text()).toContain('Setup stopped');

        await wrapper.get('.setup-expired-actions button').trigger('click');
        await settle();
        expect(window.location.hash).toBe('#!/');
        expect(wrapper.text()).toContain('Welcome to eBlocker');
    });

    it('fails open when API calls fail and still renders the setup page', async () => {
        const errorSpy = vi.spyOn(console, 'error').mockImplementation(() => undefined);
        const mock = createMockFetch(makeSetupRoutes({
            'GET /api/settings': { status: 500, body: 'failed' },
            'GET /devices': { status: 500, body: 'failed' },
            'GET /network/setupPageInfo': { status: 500, body: 'failed' },
            'GET /registration': { status: 500, body: 'failed' },
            'GET /controlbar/console/ip': { status: 500, body: 'failed' },
            'GET /api/adminconsole/systemstatus': { status: 500, body: 'failed' }
        }));
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SetupApp);
        await settle();
        expect(wrapper.text()).toContain('Welcome to eBlocker');
        expect(wrapper.text()).toContain('Individual settings');
        expect(wrapper.find('.setup-main').exists()).toBe(true);
        expect(errorSpy).toHaveBeenCalled();
    });
});
