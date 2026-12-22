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
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import SettingsApp from '../settings/App.vue';
import { AdminApiClient } from '../settings/services/AdminApi';
import {
    HTTPS_SHIELD_CONTENT_BLOCKER_PATH,
    HttpsShieldService,
    normalizeHttpsShieldMode
} from '../settings/services/httpsShield';
import { createMockFetch, setLocation, setWindowWidth } from './helpers';
import { makeSettingsMock, makeSettingsRoutes, settleSettings, type SettingsRouteOptions } from './settings-helpers';

function makeLogger() {
    return {
        debug: vi.fn(),
        info: vi.fn(),
        warn: vi.fn(),
        error: vi.fn()
    };
}

describe('Settings Vue app - HTTPS shield page', () => {
    let wrapper: VueWrapper | undefined;

    beforeEach(() => {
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
        setWindowWidth(1024);
        document.body.innerHTML = '';
    });

    async function start(options: SettingsRouteOptions = {}, extraRoutes: Record<string, any> = {}) {
        setLocation('/settings/#!/https/shield');
        const mock = makeSettingsMock({
            ...options,
            extraRoutes: {
                ...makeSettingsRoutes(options),
                ...extraRoutes
            }
        });
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp);
        await settleSettings();
        return mock;
    }

    function radioValues(): string[] {
        return wrapper!.findAll('.settings-https-shield input[type="radio"]')
            .map((input) => input.attributes('value') || '');
    }

    function checkedRadioValue(): string | undefined {
        const checked = wrapper!.findAll('.settings-https-shield input[type="radio"]')
            .find((input) => (input.element as HTMLInputElement).checked);
        return checked ? checked.attributes('value') : undefined;
    }

    it('loads and displays the saved mode, explanations and existing-feature note', async () => {
        const mock = await start({}, {
            'GET /api/adminconsole/https-shield/content-blocker': { body: { mode: 'STANDARD' } }
        });

        const page = wrapper!.find('.settings-https-shield');
        expect(page.exists()).toBe(true);
        expect(radioValues()).toEqual(['OFF', 'STANDARD', 'STRICT']);
        expect(checkedRadioValue()).toBe('STANDARD');
        const text = page.text();
        expect(text).toContain('HTTPS Shield');
        expect(text).toContain('Third-party content and fingerprinting protection');
        expect(text).toContain('Standard blocks third-party scripts and removes fingerprinting headers');
        expect(text).toContain('Strict additionally blocks third-party iframes and XHR/fetch requests and removes third-party cookies');
        expect(text).toContain('Blocking third-party resources can break websites or apps');
        expect(text).toContain('HTTP referrer removal, Do-Not-Track, tracking parameter removal');
        expect(text).toContain('HTTPS support is enabled and the eBlocker certificate is installed');
        expect(page.find('.settings-warning-banner').exists()).toBe(false);
        expect(mock.count('GET', HTTPS_SHIELD_CONTENT_BLOCKER_PATH)).toBe(1);
    });

    it('saves the selected mode via the API and keeps the selection', async () => {
        const mock = await start();

        expect(checkedRadioValue()).toBe('OFF');
        const strictRadio = wrapper!.find('.settings-https-shield input[type="radio"][value="STRICT"]');
        await strictRadio.setValue(true);
        await settleSettings();

        const puts = mock.find('PUT', HTTPS_SHIELD_CONTENT_BLOCKER_PATH);
        expect(puts).toHaveLength(1);
        expect(puts[0].body).toEqual({ mode: 'STRICT' });
        expect(checkedRadioValue()).toBe('STRICT');

        const offRadio = wrapper!.find('.settings-https-shield input[type="radio"][value="OFF"]');
        await offRadio.setValue(true);
        await settleSettings();

        const allPuts = mock.find('PUT', HTTPS_SHIELD_CONTENT_BLOCKER_PATH);
        expect(allPuts).toHaveLength(2);
        expect(allPuts[1].body).toEqual({ mode: 'OFF' });
        expect(checkedRadioValue()).toBe('OFF');
    });

    it('reverts the selection when saving fails', async () => {
        vi.spyOn(console, 'error').mockImplementation(() => undefined);
        const base = makeSettingsRoutes();
        delete base['PUT /api/adminconsole/https-shield/content-blocker'];
        setLocation('/settings/#!/https/shield');
        const mock = createMockFetch({
            ...base,
            'PUT /api/adminconsole/https-shield/content-blocker': { status: 500, body: 'failed' }
        }, (request) => {
            if (request.url.endsWith(HTTPS_SHIELD_CONTENT_BLOCKER_PATH)) {
                return { body: { mode: 'OFF' } };
            }
            return { body: {} };
        });
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp);
        await settleSettings();

        expect(checkedRadioValue()).toBe('OFF');
        await wrapper!.find('.settings-https-shield input[type="radio"][value="STANDARD"]').setValue(true);
        await settleSettings();

        expect(mock.find('PUT', HTTPS_SHIELD_CONTENT_BLOCKER_PATH)).toHaveLength(1);
        expect(checkedRadioValue()).toBe('OFF');
    });

    it('shows a warning when global HTTPS support is disabled and German texts when locale is German', async () => {
        await start({ localeLanguage: 'de' }, {
            'GET /api/adminconsole/ssl/status': { body: false },
            'GET /api/adminconsole/https-shield/content-blocker': { body: { mode: 'STRICT' } }
        });

        const page = wrapper!.find('.settings-https-shield');
        expect(checkedRadioValue()).toBe('STRICT');
        expect(page.find('.settings-warning-banner').exists()).toBe(true);
        expect(page.find('.settings-warning-banner').text()).toContain('Die HTTPS-Unterstützung ist derzeit deaktiviert');
        const text = page.text();
        expect(text).toContain('HTTPS-Schutz');
        expect(text).toContain('Drittanbieter-Inhalte und Fingerprinting-Schutz');
        expect(text).toContain('Bestehende eBlocker-Schutzfunktionen');
        expect(text).toContain('HTTP-Referrers, Do-Not-Track');
        expect(text).toContain('eBlocker-Zertifikat');
        expect(text).toContain('Das Blockieren von Drittanbieter-Ressourcen kann Websites oder Apps beeinträchtigen');
        expect(wrapper!.findAll('.settings-tab').map((tab) => tab.text())).toContain('HTTPS-Schutz');
    });

    it('normalizes service responses and sends the mode in the documented shape', async () => {
        expect(normalizeHttpsShieldMode('standard')).toBe('STANDARD');
        expect(normalizeHttpsShieldMode('invalid')).toBe('OFF');
        expect(normalizeHttpsShieldMode(undefined)).toBe('OFF');

        const logger = makeLogger();
        const mock = createMockFetch({
            'GET /api/adminconsole/https-shield/content-blocker': { body: { mode: 'STANDARD' } },
            'PUT /api/adminconsole/https-shield/content-blocker': (request) => ({ body: request.body })
        });
        const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
        const service = new HttpsShieldService(api, logger);

        expect(await service.getContentBlockerMode()).toBe('STANDARD');
        expect(await service.setContentBlockerMode('STRICT')).toBe('STRICT');
        expect(mock.find('PUT', HTTPS_SHIELD_CONTENT_BLOCKER_PATH)[0].body).toEqual({ mode: 'STRICT' });

        const failingMock = createMockFetch({}, { status: 500, body: 'failed' });
        const failingService = new HttpsShieldService(new AdminApiClient(() => 'jwt', failingMock.fetchFn), logger);
        await expect(failingService.getContentBlockerMode()).rejects.toBeInstanceOf(Error);
        await expect(failingService.setContentBlockerMode('OFF')).rejects.toBeInstanceOf(Error);
        expect(logger.error).toHaveBeenCalled();
    });
});
