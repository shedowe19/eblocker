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
import AdviceApp from '../advice/App.vue';
import {
    createMockFetch,
    setLocation,
    setWindowWidth,
    settle,
    type MockHandler,
    type MockResponseSpec
} from './helpers';

interface AdviceRouteOptions {
    features?: string[];
    licenseNotValidAfter?: number;
    language?: string;
    registrationBody?: unknown;
    registrationStatus?: number;
}

function makeAdviceRoutes(options: AdviceRouteOptions = {}): Record<string, MockHandler | MockResponseSpec> {
    const features = options.features || ['BAS'];
    const licenseNotValidAfter = options.licenseNotValidAfter !== undefined
        ? options.licenseNotValidAfter
        : new Date(2026, 11, 18, 12, 0, 0).getTime();
    const registration = options.registrationBody !== undefined
        ? options.registrationBody
        : {
            deviceId: 'device-1',
            deviceName: 'Test device',
            registrationState: 'OK',
            licenseLifetime: false,
            licenseNotValidAfter,
            productInfo: {
                productName: 'eBlocker',
                productFeatures: features
            }
        };
    return {
        'GET /api/token/ADVICE': {
            body: {
                token: 'advice-jwt',
                appContext: 'ADVICE',
                expiresOn: 9999999999,
                passwordRequired: false
            }
        },
        'GET /api/settings': { body: { language: options.language || 'en' } },
        'GET /api/advice/console/ip': { body: 'https://192.168.3.10:3443' },
        'GET /api/advice/registration': options.registrationStatus !== undefined
            ? { status: options.registrationStatus, statusText: 'Error', body: 'failed' }
            : { body: registration },
        'GET /api/advice/device': { body: { showWelcomePage: false, showBookmarkDialog: true } },
        'PUT /api/advice/device/showWelcomeFlags': { body: {} },
        'POST /api/advice/reminder': { body: null }
    };
}

describe('Advice Vue app', () => {
    let wrapper: VueWrapper | undefined;
    let postMessageSpy: ReturnType<typeof vi.spyOn>;

    beforeEach(() => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(2026, 10, 3, 12, 0, 0));
        setLocation('/advice/#!/welcome/test-context');
        setWindowWidth(1300);
        vi.stubGlobal('fetch', createMockFetch().fetchFn);
        postMessageSpy = vi.spyOn(window.parent, 'postMessage').mockImplementation(() => undefined);
    });

    afterEach(() => {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        vi.useRealTimers();
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
        setLocation('/advice/');
        setWindowWidth(1024);
        document.body.innerHTML = '';
        localStorage.clear();
        sessionStorage.clear();
    });

    it('loads context, renders the welcome view and updates welcome flags', async () => {
        const mock = createMockFetch(makeAdviceRoutes());
        vi.stubGlobal('fetch', mock.fetchFn);
        const openSpy = vi.spyOn(window, 'open').mockImplementation(() => null);
        wrapper = mount(AdviceApp);
        await settle();

        expect(mock.count('GET', '/api/token/ADVICE')).toBe(1);
        expect(mock.find('GET', '/api/settings')[0].headers.get('Authorization'))
            .toBe('Bearer advice-jwt');
        const consoleRequest = mock.find('GET', '/api/advice/console/ip')[0];
        expect(consoleRequest.headers.get('Scheme')).toBe(window.location.protocol);
        expect(mock.count('GET', '/api/advice/registration')).toBe(1);
        expect(mock.count('GET', '/api/advice/device')).toBe(1);

        const text = wrapper.text();
        expect(wrapper.get('.advice-title').text()).toBe('- Welcome');
        expect(text).toContain('From now on, you can anonymize this device');
        expect(text).toContain('Tip: Open the dashboard now');
        expect(text).toContain('Do not show again for this device');
        expect(text).toContain('Continue');
        expect(text).toContain('This dialog will automatically close in 15 seconds');
        const logo = wrapper.find('.advice-logo');
        expect(logo.attributes('src')).toBe('/img/eBlocker_4_orange_black.svg');
        expect(logo.attributes('width')).toBe('179');
        expect(logo.attributes('height')).toBe('40');

        const putRequests = mock.find('PUT', '/api/advice/device/showWelcomeFlags');
        expect(putRequests).toHaveLength(1);
        expect(putRequests[0].body).toEqual({
            showWelcomePage: false,
            showBookmarkDialog: true
        });
        expect(wrapper.text()).toContain('This notice will not be shown again on this device');

        const dashboardButton = wrapper.get('.advice-actions button');
        await dashboardButton.trigger('click');
        expect(openSpy).toHaveBeenCalledWith(
            'https://192.168.3.10:3443/dashboard/',
            'eblocker.dashboard'
        );

        const checkbox = wrapper.get('#advice-not-again');
        expect((checkbox.element as HTMLInputElement).checked).toBe(true);
        await checkbox.setValue(false);
        await settle();
        expect(mock.find('PUT', '/api/advice/device/showWelcomeFlags')[1].body).toEqual({
            showWelcomePage: true,
            showBookmarkDialog: true
        });
        expect(wrapper.text()).toContain('This notice will be shown every time on this device');

        await vi.advanceTimersByTimeAsync(1000);
        expect(wrapper.text()).toContain('This dialog will automatically close in 14 seconds');

        await wrapper.get('.countdown-box button').trigger('click');
        expect(wrapper.find('.countdown-box').exists()).toBe(false);
        await vi.advanceTimersByTimeAsync(20000);
        expect(postMessageSpy).not.toHaveBeenCalled();

        await wrapper.get('.advice-close-row button').trigger('click');
        expect(postMessageSpy).toHaveBeenCalledWith(
            { type: 'close-eblocker-overlay' },
            window.location.origin
        );
    });

    it('auto-closes the welcome view after 15 seconds and posts a hardened close message', async () => {
        const mock = createMockFetch(makeAdviceRoutes({ features: ['FAM'] }));
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(AdviceApp);
        await settle();
        expect(wrapper.text()).toContain('protecting your privacy');
        expect(wrapper.text()).toContain('This dialog will automatically close in 15 seconds');
        await vi.advanceTimersByTimeAsync(14000);
        expect(wrapper.text()).toContain('This dialog will automatically close in one second');
        expect(postMessageSpy).not.toHaveBeenCalled();
        await vi.advanceTimersByTimeAsync(1000);
        expect(postMessageSpy).toHaveBeenCalledWith(
            { type: 'close-eblocker-overlay' },
            window.location.origin
        );
    });

    it('uses German locale from settings', async () => {
        const mock = createMockFetch(makeAdviceRoutes({ language: 'de' }));
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(AdviceApp);
        await settle();
        const text = wrapper.text();
        expect(wrapper.get('.advice-title').text()).toBe('- Willkommen');
        expect(text).toContain('Weiter');
        expect(text).toContain('Hinweis auf diesem Gerät nicht mehr anzeigen');
        expect(text).toContain('Dieses Fenster wird in 15 Sekunden automatisch geschlossen');
    });

    it('renders the reminder view with phase E1, promo iframe and confirmation dialog semantics', async () => {
        setLocation('/advice/#!/reminder/test-context');
        const mock = createMockFetch(makeAdviceRoutes());
        vi.stubGlobal('fetch', mock.fetchFn);
        const openSpy = vi.spyOn(window, 'open').mockImplementation(() => null);
        wrapper = mount(AdviceApp);
        await settle();

        expect(mock.count('GET', '/api/advice/registration')).toBe(1);
        expect(mock.count('POST', '/api/advice/reminder')).toBe(1);
        expect(mock.find('POST', '/api/advice/reminder')[0].body).toEqual({
            selection: 'day',
            doNotShowAgain: true
        });
        expect(wrapper.text()).toContain('Your license expires in 45 days on Dec 18th, 2026.');

        const iframe = wrapper.get('#eblocker-reminder-iframe-container #eblocker-reminder-iframe');
        expect(iframe.attributes('src')).toBe('https://eBlocker.org/en/license-reminder');
        expect(iframe.attributes('width')).toBe('800px');
        expect(iframe.attributes('height')).toBe('450px');

        expect(wrapper.find('#reminder-do-not-show-again').exists()).toBe(true);
        expect((wrapper.get('#reminder-do-not-show-again').element as HTMLInputElement).checked).toBe(true);
        expect(wrapper.find('.remind-select').exists()).toBe(false);
        expect(wrapper.find('.when-again-pre').exists()).toBe(false);

        const buttons = wrapper.findAll('.reminder-actions button');
        expect(buttons).toHaveLength(2);
        await buttons[0].trigger('click');
        expect(openSpy).toHaveBeenCalledWith('/#/general', '_blank');
        await buttons[1].trigger('click');
        expect(openSpy).toHaveBeenCalledWith('https://eBlocker.org/ebl/en/shop', '_blank');

        const checkbox = wrapper.get('#reminder-do-not-show-again');
        await checkbox.setValue(false);
        await settle();
        expect(mock.find('POST', '/api/advice/reminder')[1].body).toEqual({
            selection: 'day',
            doNotShowAgain: false
        });
        expect(wrapper.find('.remind-select').exists()).toBe(true);
        expect(wrapper.find('.when-again-pre').text()).toBe('Remind me again');

        await wrapper.get('.remind-select').setValue('week');
        expect((wrapper.get('.remind-select').element as HTMLSelectElement).value).toBe('week');

        await checkbox.setValue(true);
        await nextTick();
        expect(wrapper.find('.advice-modal').exists()).toBe(true);
        expect(wrapper.text()).toContain('Do not show this reminder again');
        expect(wrapper.text()).toContain('Warning: You are no longer protected');
        expect(mock.count('POST', '/api/advice/reminder')).toBe(2);

        await wrapper.get('.advice-modal-actions .eb-button-secondary').trigger('click');
        await nextTick();
        expect(wrapper.find('.advice-modal').exists()).toBe(false);
        expect((wrapper.get('#reminder-do-not-show-again').element as HTMLInputElement).checked).toBe(false);
        expect(mock.count('POST', '/api/advice/reminder')).toBe(2);

        await wrapper.get('#reminder-do-not-show-again').setValue(true);
        await nextTick();
        expect(wrapper.find('.advice-modal').exists()).toBe(true);
        await wrapper.get('.advice-modal-actions .eb-button-primary').trigger('click');
        await settle();
        expect(wrapper.find('.advice-modal').exists()).toBe(false);
        expect(mock.find('POST', '/api/advice/reminder')[2].body).toEqual({
            selection: 'week',
            doNotShowAgain: true
        });

        await wrapper.get('.reminder-close-button').trigger('click');
        await settle();
        expect(mock.count('POST', '/api/advice/reminder')).toBe(4);
        expect(postMessageSpy).toHaveBeenCalledWith(
            { type: 'close-eblocker-overlay' },
            window.location.origin
        );

        expect(wrapper.text()).toContain('This dialog will automatically close in 15 seconds');
        await vi.advanceTimersByTimeAsync(1000);
        expect(wrapper.text()).toContain('This dialog will automatically close in 14 seconds');
        await wrapper.get('.reminder-countdown button').trigger('click');
        expect(wrapper.find('.reminder-countdown').exists()).toBe(false);
    });

    it('renders an expired license phase E3 text and hides the when-again select for expired licenses', async () => {
        setLocation('/advice/#!/reminder/test-context');
        const licenseDate = new Date(2026, 9, 29, 12, 0, 0).getTime();
        const mock = createMockFetch(makeAdviceRoutes({ licenseNotValidAfter: licenseDate }));
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(AdviceApp);
        await settle();
        expect(wrapper.text()).toContain('Your license expired 5 days ago on Oct 29th, 2026.');
        expect(wrapper.find('#reminder-do-not-show-again').exists()).toBe(false);
    });

    it('uses the small responsive promo iframe container on narrow screens', async () => {
        setLocation('/advice/#!/reminder/test-context');
        setWindowWidth(500);
        const mock = createMockFetch(makeAdviceRoutes());
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(AdviceApp);
        await settle();
        const iframe = wrapper.get('#eblocker-reminder-iframe-container-xs #eblocker-reminder-iframe');
        expect(iframe.attributes('width')).toBe('300px');
        expect(iframe.attributes('height')).toBe('240px');
    });

    it('fails open when API calls fail and still renders a usable welcome overlay', async () => {
        const errorSpy = vi.spyOn(console, 'error').mockImplementation(() => undefined);
        const mock = createMockFetch({
            'GET /api/token/ADVICE': { status: 500, statusText: 'Error', body: 'failed' },
            'GET /api/settings': { status: 500, statusText: 'Error', body: 'failed' },
            'GET /api/advice/console/ip': { status: 500, statusText: 'Error', body: 'failed' },
            'GET /api/advice/registration': { status: 500, statusText: 'Error', body: 'failed' },
            'GET /api/advice/device': { status: 500, statusText: 'Error', body: 'failed' },
            'PUT /api/advice/device/showWelcomeFlags': {
                status: 500,
                statusText: 'Error',
                body: 'failed'
            }
        });
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(AdviceApp);
        await settle();

        expect(wrapper.find('.advice-loading').exists()).toBe(false);
        expect(wrapper.text()).toContain('Please register your eBlocker');
        expect(wrapper.text()).toContain('An error occurred.');
        expect(errorSpy).toHaveBeenCalled();
        expect(wrapper.find('.eblocker-notification').exists()).toBe(true);
    });
});
