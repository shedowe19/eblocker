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
import SettingsApp from '../settings/App.vue';
import { setLocation, setWindowWidth, type MockHandler, type MockResponseSpec } from './helpers';
import {
    findButton,
    makeSettingsMock,
    makeSettingsRoutes,
    settleSettings,
    type SettingsRouteOptions
} from './settings-helpers';

describe('Settings Vue app - boot, authentication and idle', () => {
    let wrapper: VueWrapper | undefined;

    beforeEach(() => {
        setWindowWidth(1300);
        setLocation('/settings/');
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

    async function start(
        options: SettingsRouteOptions = {},
        route?: (routes: ReturnType<typeof makeSettingsRoutes>) => Record<string, MockHandler | MockResponseSpec>
    ) {
        const base = makeSettingsRoutes(options);
        const mock = makeSettingsMock({ ...options, extraRoutes: route ? route(base) : options.extraRoutes });
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp);
        await settleSettings();
        return mock;
    }

    it('boots without admin password, loads settings and registration and opens the default devices page', async () => {
        const mock = await start();

        expect(mock.count('GET', '/api/adminconsole/settings')).toBe(1);
        expect(mock.count('GET', '/api/adminconsole/console/ip')).toBe(1);
        expect(mock.count('GET', '/api/adminconsole/systemstatus')).toBe(1);
        expect(mock.count('GET', '/api/adminconsole/authentication/token/ADMINCONSOLE')).toBe(1);
        const tokenRequest = mock.find('GET', '/api/adminconsole/authentication/token/ADMINCONSOLE')[0];
        expect(tokenRequest.headers.get('appContext')).toBe('ADMINCONSOLE');
        expect(tokenRequest.headers.get('Authorization')).toBeNull();

        expect(mock.count('GET', '/api/adminconsole/registration')).toBe(1);
        const registrationRequest = mock.find('GET', '/api/adminconsole/registration')[0];
        expect(registrationRequest.headers.get('Authorization')).toBe('Bearer admin-jwt');
        expect(mock.count('GET', '/api/adminconsole/tasks/viewConfig')).toBe(1);
        expect(mock.count('GET', '/api/adminconsole/splash')).toBe(1);

        expect(wrapper!.find('.settings-toolbar').exists()).toBe(true);
        expect(wrapper!.find('.settings-sidenav').exists()).toBe(true);
        expect(wrapper!.find('.settings-child-view').exists()).toBe(true);
        expect(window.location.hash).toBe('#!/devices/list');
        expect(wrapper!.text()).toContain('Devices');
        expect(document.title).toBe('eBlocker Settings');
        expect(localStorage.length).toBe(0);
        expect(sessionStorage.length).toBe(0);
        expect(mock.requests.every((request) => !request.url.includes('admin-jwt'))).toBe(true);
    });

    it('uses German locale from settings and translates toolbar and navigation', async () => {
        await start({ localeLanguage: 'de' });
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe('Geräte');
        expect(wrapper!.text()).toContain('Geräte');
        expect(wrapper!.find('.settings-navlist').text()).toContain('System');
        expect(document.title).toBe('eBlocker Einstellungen');
    });

    it('falls back to English and default locale when settings and console IP fail', async () => {
        const base = makeSettingsRoutes();
        const override = {
            'GET /api/adminconsole/settings': { status: 500, body: 'failed' },
            'GET /api/adminconsole/console/ip': { status: 500, body: 'failed' }
        };
        await start({}, (routes) => ({ ...routes, ...override }));
        expect(wrapper!.find('.settings-toolbar').exists()).toBe(true);
        expect(wrapper!.text()).toContain('Devices');
        expect(window.location.hash).toBe('#!/devices/list');
    });

    it('prompts for the admin password, rejects invalid credentials with countdown and logs in successfully', async () => {
        const loginResponse: MockHandler = (request) => {
            const body = request.body as { currentPassword?: string };
            if (body.currentPassword === 'wrong') {
                return { status: 401, body: 'error.credentials.invalid' };
            }
            if (body.currentPassword === 'later') {
                return { status: 401, body: 'error.credentials.too.soon' };
            }
            return {
                body: {
                    token: 'admin-login-jwt',
                    appContext: 'ADMINCONSOLE',
                    expiresOn: 9999999999,
                    passwordRequired: true
                }
            };
        };
        const mock = await start({ passwordRequired: true, loginResponse: loginResponse });

        expect(window.location.hash).toBe('#!/login');
        expect(wrapper!.find('form.settings-status-card').exists()).toBe(true);
        expect(wrapper!.text()).toContain('Log in');
        expect(mock.count('GET', '/api/adminconsole/registration')).toBe(0);
        expect(wrapper!.find('.settings-navlist').exists()).toBe(false);

        const input = wrapper!.get('input[name="adminPassword"]');
        await wrapper!.get('form.settings-status-card').trigger('submit');
        await settleSettings();
        expect(wrapper!.text()).toContain('Please enter your password.');
        expect(mock.count('POST', '/api/adminconsole/authentication/login/ADMINCONSOLE')).toBe(0);

        await input.setValue('wrong');
        await wrapper!.get('form.settings-status-card').trigger('submit');
        await settleSettings();
        expect(wrapper!.text()).toContain('Password is incorrect.');
        expect(mock.count('GET', '/api/adminconsole/authentication/wait')).toBe(1);

        await input.setValue('later');
        await wrapper!.get('form.settings-status-card').trigger('submit');
        await settleSettings();
        expect(wrapper!.text()).toContain('Please wait before retyping your password.');

        await input.setValue('secret');
        await wrapper!.get('form.settings-status-card').trigger('submit');
        await settleSettings();

        const loginRequest = mock.find('POST', '/api/adminconsole/authentication/login/ADMINCONSOLE');
        expect(loginRequest).toHaveLength(3);
        expect(loginRequest[2].body).toEqual({ currentPassword: 'secret' });
        expect(loginRequest[2].headers.get('appContext')).toBe('ADMINCONSOLE');
        expect(loginRequest[2].headers.get('Authorization')).toBeNull();
        expect(window.location.hash).toBe('#!/devices/list');
        expect(mock.find('GET', '/api/adminconsole/registration')[0].headers.get('Authorization'))
            .toBe('Bearer admin-login-jwt');
        expect(wrapper!.text()).toContain('Devices');
        expect(mock.requests.every((request) => !request.url.includes('admin-login-jwt'))).toBe(true);
    });

    it('continues a deep-link workflow after login', async () => {
        setLocation('/settings/#!/system/status');
        const mock = await start({ passwordRequired: true });
        expect(window.location.hash).toBe('#!/login');

        await wrapper!.get('input[name="adminPassword"]').setValue('secret');
        await wrapper!.get('form.settings-status-card').trigger('submit');
        await settleSettings();

        expect(window.location.hash).toBe('#!/system/status');
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe('System');
        expect(wrapper!.text()).toContain('Switch off or restart the eBlocker.');
        expect(mock.count('GET', '/api/adminconsole/registration')).toBe(1);
    });

    it('hides logout for passwordless sessions and logs out from the toolbar menu for password-protected sessions', async () => {
        const mock = await start({ passwordRequired: true });
        expect(wrapper!.find('.settings-toolbar').exists()).toBe(true);
        await wrapper!.get('input[name="adminPassword"]').setValue('secret');
        await wrapper!.get('form.settings-status-card').trigger('submit');
        await settleSettings();
        expect(window.location.hash).toBe('#!/devices/list');

        const menuButtons = wrapper!.findAll('.toolbar-icon-button');
        await menuButtons[menuButtons.length - 1].trigger('click');
        await settleSettings();
        const logout = wrapper!.findAll('.toolbar-menu-item').find((item) => item.text().includes('Log out'));
        expect(logout).toBeDefined();
        await logout!.trigger('click');
        await settleSettings();

        expect(window.location.hash).toBe('#!/login');
        expect(mock.count('GET', '/api/adminconsole/authentication/token/ADMINCONSOLE')).toBe(2);
        const secondTokenRequest = mock.find('GET', '/api/adminconsole/authentication/token/ADMINCONSOLE')[1];
        expect(secondTokenRequest.headers.get('Authorization')).toBeNull();
    });

    it('shows the splash screen once after login when enabled and registered', async () => {
        await start({ splash: true });
        expect(window.location.hash).toBe('#!/');
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe("eBlockerOS Release 4.6.8");
        expect(wrapper!.find('.settings-toolbar-title').text()).not.toContain('4.6.7');
        expect(wrapper!.find('.settings-wizard-title').text()).toBe("eBlockerOS Release 4.6.8");
        expect(wrapper!.text()).toContain("eBlockerOS 4.6.8: the Controlbar now shows blocked requests in a readable, decoded and structured form (origin/path prominent, query parameters and fragments separately, nested URL-encoded values such as ddforward decoded up to two levels; values over 120 characters are shortened while the full masked value stays in the title) and masks sensitive parameter names, JWT-like values, long hex/Base64 tokens, path tokens, credentials and fragments as •••• before rendering, so raw tokens never reach the DOM or title. In addition, the Squid missing_content_type ACL in eblocker-icapserver is fixed: the quoted ^$ pattern was interpreted by Squid 7.8 as a file path (empty ACL), so responses without Content-Type could bypass the download-protection gate on the Squid RESPMOD fallback; the unquoted ^$ regex now matches missing/empty Content-Type and blocks EICAR responses such as /no-ct/eicar and /no-ct/eicar.bin in STANDARD/STRICT (OFF stays HTML-only). All 4.6.7 contents (download protection gate through Squid RESPMOD/QUIC, Controlbar blocked-request details), 4.6.6 (WebSocket/WebTransport handshake fix) and 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included.");
        expect(wrapper!.text()).not.toContain('eBlockerOS 4.6.7: download protection');
        const highlights = wrapper!.findAll('.settings-highlight-list li');
        expect(highlights).toHaveLength(3);
        expect(highlights.map((item) => item.find('strong').text())).toEqual(['Controlbar: blocked requests readable, decoded and masked:', 'Squid missing_content_type ACL fixed:', 'Verification and no further changes:']);
        const highlightText = highlights.map((item) => item.text()).join('\n');
        expect(highlightText).toContain('the Controlbar now renders blocked URLs in the Tracker and Ads menus in a structured form');
        expect(highlightText).toContain('origin/path prominent, parameter rows, fragments separately');
        expect(highlightText).toContain('decodes URL encoding per component/parameter and nested values such as ddforward up to two levels');
        expect(highlightText).toContain('values over 120 characters are shortened while the full masked value stays in the title');
        expect(highlightText).toContain('Sensitive parameters (including api-key, dd-api-key, token, access_token, auth, session_id, sid, secret, password, pwd, signature, sig, jwt, bearer, code, client_secret)');
        expect(highlightText).toContain('JWT-like values and long hex/Base64 tokens are replaced with •••• in nested parameters, path segments, credentials and fragments as well');
        expect(highlightText).toContain('raw tokens never reach the DOM, title or aria');
        expect(highlightText).toContain('No new i18n keys; UI tests 597 in 47 files, typecheck, five SPAs and browser evidence');
        expect(highlightText).toContain('Light/EN, Dark/DE, Ads, no token leak, 0 errors');
        expect(highlightText).toContain('acl missing_content_type rep_mime_type ^$ was previously quoted');
        expect(highlightText).toContain('Squid 7.8 interpreted ^$ as a file path (Can not open file ^$ / empty ACL)');
        expect(highlightText).toContain('The unquoted ^$ regex now matches missing/empty Content-Type');
        expect(highlightText).toContain('download_response any-of and the dynamic allow stay unchanged (STANDARD/STRICT only, OFF HTML-only)');
        expect(highlightText).toContain('VM106 live evidence: /no-ct/eicar, /no-ct/eicar.bin, /no-ct/eicar.com, text/plain, octet-stream, attachment, .com, EICAR ZIP and secure.eicar.org/eicar.com blocked');
        expect(highlightText).toContain('harmless downloads/video unchanged');
        expect(highlightText).toContain('JUnit SquidStaticConfigTest/SquidConfigControllerTest');
        expect(highlightText).toContain('Maven 2964 icapserver tests (7 skipped) + 86 certvalidator green');
        expect(highlightText).toContain('Squid/-common stays 7.8-1+eblocker4');
        expect(highlightText).toContain('CoreDNS 0.9-9');
        expect(highlightText).toContain('network-tools 2.4.5');
        expect(highlightText).toContain('29 backports are unchanged');
        expect(highlightText).toContain('all 4.6.7 contents');
        expect(highlightText).toContain('4.6.6 (WebSocket/WebTransport handshake fix) and 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included');
        expect(highlightText).not.toContain('Download protection gating in Squid fixed:');
        expect(highlightText).not.toContain('<strong>');
        expect(wrapper!.find('.settings-highlight-list').text()).not.toContain('<strong>');
        expect(highlights.every((item) => item.html().includes('<strong>'))).toBe(true);
        expect(wrapper!.find('.settings-wizard-panel').text()).toContain('All technical changes can be found in the Release Notes');
        const link = wrapper!.get('.settings-orange-link');
        expect(link.text()).toBe('Release Notes');
        expect(link.attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.8');
        expect(link.attributes('href')).not.toContain('v4.6.7');
        expect(link.attributes('target')).toBe('_blank');
        expect(link.attributes('rel')).toBe('noopener noreferrer');
        const okButton = findButton(wrapper!, 'OK');
        await okButton.trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/devices/list');
        expect(wrapper!.text()).toContain('Devices');
        expect(wrapper!.text()).toContain('New in eBlockerOS 4.6.8');
        expect(wrapper!.text()).not.toContain('New in eBlockerOS 4.6.7');
    });

    it('shows the German 4.6.8 splash screen content and GitHub release link', async () => {
        await start({ splash: true, localeLanguage: 'de' });
        expect(window.location.hash).toBe('#!/');
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe("Neues eBlockerOS Release 4.6.8");
        expect(wrapper!.find('.settings-toolbar-title').text()).not.toContain('4.6.7');
        expect(wrapper!.find('.settings-wizard-title').text()).toBe("eBlockerOS Release 4.6.8");
        expect(wrapper!.text()).toContain("eBlockerOS 4.6.8: Die Controlbar zeigt blockierte Aufrufe jetzt lesbar, dekodiert und strukturiert an (Origin/Pfad prominent, Parameterzeilen und Fragmente separat, verschachtelte URL-kodierte Werte wie ddforward bis zu zwei Ebenen dekodiert; Werte über 120 Zeichen werden gekürzt, der volle maskierte Wert bleibt im title) und maskiert sensible Param-Namen, JWT-artige Werte, lange Hex-/Base64-Tokens, Pfad-Tokens, Credentials und Fragmente als •••• vor dem Rendern, sodass rohe Tokens nie ins DOM oder title gelangen. Zusätzlich ist die Squid-ACL missing_content_type in eblocker-icapserver repariert: Das gequotete ^$-Muster wurde von Squid 7.8 als Dateipfad interpretiert (leere ACL), sodass Antworten ohne Content-Type das Downloadschutz-Gate auf dem Squid-RESPMOD-Fallback umgehen konnten; die unquoted ^$-Regex matcht nun fehlenden/leeren Content-Type und blockiert EICAR-Antworten wie /no-ct/eicar und /no-ct/eicar.bin in STANDARD/STRICT (OFF bleibt HTML-only). Alle 4.6.7-Inhalte (Downloadschutz-Gate über Squid RESPMOD/QUIC, Controlbar-Detailanzeige blockierter URLs), 4.6.6 (WebSocket-/WebTransport-Handshake-Fix) sowie 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten.");
        expect(wrapper!.text()).not.toContain('eBlockerOS 4.6.7: Der Downloadschutz');
        const highlights = wrapper!.findAll('.settings-highlight-list li');
        expect(highlights).toHaveLength(3);
        expect(highlights.map((item) => item.find('strong').text())).toEqual(['Controlbar: blockierte Aufrufe lesbar, dekodiert und maskiert:', 'Squid missing_content_type-ACL repariert:', 'Verifiziertes und keine weiteren Änderungen:']);
        const highlightText = highlights.map((item) => item.text()).join('\n');
        expect(highlightText).toContain('Die Controlbar zeigt blockierte URLs aus den Menüs Tracker und Werbung jetzt strukturiert an');
        expect(highlightText).toContain('Origin/Pfad prominent, Parameterzeilen, Fragmente separat');
        expect(highlightText).toContain('dekodiert URL-Kodierung je Komponente/Parameter und verschachtelte Werte wie ddforward bis zu zwei Ebenen');
        expect(highlightText).toContain('Werte über 120 Zeichen werden gekürzt, der volle maskierte Wert bleibt im title');
        expect(highlightText).toContain('Sensible Parameter (u. a. api-key, dd-api-key, token, access_token, auth, session_id, sid, secret, password, pwd, signature, sig, jwt, bearer, code, client_secret)');
        expect(highlightText).toContain('JWT-artige Werte und lange Hex-/Base64-Tokens werden auch in verschachtelten Parametern, Pfad-Segmenten, Credentials und Fragmenten durch •••• ersetzt');
        expect(highlightText).toContain('rohe Tokens gelangen nicht ins DOM, title oder aria');
        expect(highlightText).toContain('Keine neuen i18n-Keys; UI-Tests 597 in 47 Dateien, Typecheck, fünf SPAs und Browser-Nachweis');
        expect(highlightText).toContain('Light/EN, Dark/DE, Ads, kein Token-Leak, 0 Fehler');
        expect(highlightText).toContain('acl missing_content_type rep_mime_type ^$ bisher gequotet');
        expect(highlightText).toContain('Squid 7.8 interpretierte ^$ als Dateipfad (Can not open file ^$ / leere ACL)');
        expect(highlightText).toContain('Die unquoted ^$-Regex matcht nun fehlenden/leeren Content-Type');
        expect(highlightText).toContain('download_response any-of und das dynamische Allow bleiben unverändert (nur STANDARD/STRICT, OFF HTML-only)');
        expect(highlightText).toContain('Live-Nachweis auf VM106: /no-ct/eicar, /no-ct/eicar.bin, /no-ct/eicar.com, text/plain, octet-stream, Attachment, .com, EICAR-ZIP und secure.eicar.org/eicar.com geblockt');
        expect(highlightText).toContain('harmlose Downloads/Video unverändert');
        expect(highlightText).toContain('JUnit SquidStaticConfigTest/SquidConfigControllerTest');
        expect(highlightText).toContain('Maven 2964 icapserver-Tests (7 übersprungen) + 86 certvalidator grün');
        expect(highlightText).toContain('Squid/-common bleibt 7.8-1+eblocker4');
        expect(highlightText).toContain('CoreDNS 0.9-9');
        expect(highlightText).toContain('network-tools 2.4.5');
        expect(highlightText).toContain('29 Backports sind unverändert');
        expect(highlightText).toContain('alle 4.6.7-Inhalte');
        expect(highlightText).toContain('4.6.6 (WebSocket-/WebTransport-Handshake-Fix) sowie 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten');
        expect(highlightText).not.toContain('Downloadschutz-Gate in Squid repariert:');
        expect(highlightText).not.toContain('<strong>');
        expect(wrapper!.find('.settings-highlight-list').text()).not.toContain('<strong>');
        expect(highlights.every((item) => item.html().includes('<strong>'))).toBe(true);
        const link = wrapper!.get('.settings-orange-link');
        expect(link.text()).toBe('Release Notes');
        expect(link.attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.8');
        expect(link.attributes('href')).not.toContain('v4.6.7');
        await findButton(wrapper!, 'OK').trigger('click');
        await settleSettings();
        expect(wrapper!.text()).toContain('Geräte');
        expect(wrapper!.text()).toContain('Neu in eBlockerOS 4.6.8');
        expect(wrapper!.text()).not.toContain('Neu in eBlockerOS 4.6.7');
    });

    it('shows the standby view when the server is not running and returns to auth once it is ready', async () => {
        vi.useFakeTimers();
        let statusCalls = 0;
        const statusHandler: MockHandler = () => {
            statusCalls++;
            return { body: { executionState: statusCalls === 1 ? 'DOWN' : 'RUNNING', warnings: [] } };
        };
        const mock = makeSettingsMock({
            extraRoutes: {
                'GET /api/adminconsole/systemstatus': statusHandler
            }
        });
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp);
        await settleSettings();

        expect(window.location.hash).toContain('#!/standby');
        expect(wrapper!.text()).toContain('Please wait while the device is shutting down.');
        expect(mock.count('GET', '/api/adminconsole/authentication/token/ADMINCONSOLE')).toBe(0);

        await vi.advanceTimersByTimeAsync(7000);
        await settleSettings();
        expect(mock.count('GET', '/api/adminconsole/authentication/token/ADMINCONSOLE')).toBe(1);
    });

    it('does not call endpoints with a token when the initial token request fails', async () => {
        const mock = await start({}, (routes) => ({
            ...routes,
            'GET /api/adminconsole/authentication/token/ADMINCONSOLE': { status: 500, body: 'failed' }
        }));
        expect(window.location.hash).toBe('#!/auth');
        expect(mock.count('GET', '/api/adminconsole/registration')).toBe(0);
        expect(wrapper!.find('.settings-status-frame .eb-spinner').exists()).toBe(true);
    });

    it('logs out after the idle timeout, redirects to login and renews the token with keepalive', async () => {
        vi.useFakeTimers();
        const mock = await start({ passwordRequired: true });

        await wrapper!.get('input[name="adminPassword"]').setValue('secret');
        await wrapper!.get('form.settings-status-card').trigger('submit');
        await settleSettings();
        expect(window.location.hash).toBe('#!/devices/list');

        await vi.advanceTimersByTimeAsync(300 * 1000);
        await settleSettings();
        expect(mock.count('GET', '/api/adminconsole/authentication/renew/ADMINCONSOLE')).toBe(1);

        await vi.advanceTimersByTimeAsync(900 * 1000);
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').exists()).toBe(true);
        expect(wrapper!.text()).toContain('Session expires');
        expect(wrapper!.text()).toContain('Your session expires in 30 seconds.');

        const resume = findButton(wrapper!, 'Continue');
        await resume.trigger('click');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').exists()).toBe(false);

        await vi.advanceTimersByTimeAsync(1200 * 1000);
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').exists()).toBe(true);
        await vi.advanceTimersByTimeAsync(30 * 1000);
        await settleSettings();
        expect(window.location.hash).toBe('#!/login');
        expect(wrapper!.find('form.settings-status-card').exists()).toBe(true);
        expect(wrapper!.text()).not.toContain('Your Session has expired');
    });

    it('handles visibility changes while idle by closing the idle dialog', async () => {
        vi.useFakeTimers();
        await start({ passwordRequired: true });
        await wrapper!.get('input[name="adminPassword"]').setValue('secret');
        await wrapper!.get('form.settings-status-card').trigger('submit');
        await settleSettings();

        await vi.advanceTimersByTimeAsync(1200 * 1000);
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').exists()).toBe(true);

        document.dispatchEvent(new Event('visibilitychange'));
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').exists()).toBe(false);
        expect(window.location.hash).toBe('#!/devices/list');
    });

    it('executes the admin password reset workflow and continues after a reboot', async () => {
        vi.useFakeTimers();
        setLocation('/settings/#!/login');
        let executionState = 'RUNNING';
        let resetInitiated = false;
        const mock = await start({
            passwordRequired: true,
            extraRoutes: {
                'GET /api/adminconsole/systemstatus': () => ({
                    body: { executionState: resetInitiated ? executionState : 'RUNNING' }
                }),
                'POST /api/adminconsole/authentication/initiateReset': () => {
                    resetInitiated = true;
                    executionState = 'SHUTTING_DOWN';
                    return { body: { resetToken: 'reset-token-1', shutdownGracePeriod: 5 } };
                }
            }
        });
        expect(window.location.hash).toBe('#!/login');
        await findButton(wrapper!, 'Forgot password').trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/resetpassword');
        expect(wrapper!.text()).toContain('Reset administrator password');

        await findButton(wrapper!, 'Start reset').trigger('click');
        await settleSettings();
        expect(wrapper!.text()).toContain('0:05');
        expect(mock.count('POST', '/api/adminconsole/authentication/initiateReset')).toBe(1);

        await vi.advanceTimersByTimeAsync(3000);
        await settleSettings();
        expect(window.location.hash).toMatch(/^#!\/(standby|shutdown)/);

        executionState = 'RUNNING';
        await vi.advanceTimersByTimeAsync(4000);
        await settleSettings();
        await vi.advanceTimersByTimeAsync(6000);
        await settleSettings();
        await vi.advanceTimersByTimeAsync(4000);
        await settleSettings();
        expect(window.location.hash).toBe('#!/resetpassword');
        expect(wrapper!.text()).toContain('Do you really want to reset the password now?');
        expect(wrapper!.text()).not.toContain('Log in');

        await findButton(wrapper!, 'Yes, reset').trigger('click');
        await settleSettings();
        expect(mock.count('POST', '/api/adminconsole/authentication/executeReset')).toBe(1);
    });
});
