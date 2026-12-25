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
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe("eBlockerOS Release 4.6.7");
        expect(wrapper!.find('.settings-wizard-title').text()).toBe("eBlockerOS Release 4.6.7");
        expect(wrapper!.text()).toContain("eBlockerOS 4.6.7: download protection now also covers downloads without Content-Type, text/plain, Content-Disposition attachments and dangerous URL extensions, as well as downloads over QUIC/HTTP3. EICAR test files, archives and documents are inspected and blocked by the EICAR/archive/ClamAV/VirusTotal processors. The fix covers eblocker-icapserver (Squid RESPMOD gate with static missing_content_type, content_disposition_attachment and download_extension ACLs; dynamic download_response only while download protection is STANDARD/STRICT; text/plain and download content-type aliases in Squid mimetypes; mode changes rewrite squid.conf; OFF stays HTML-only) and eblocker-quic-proxy (QUIC/HTTP3 RESPMOD parity for missing/empty Content-Type, text/plain, download/archive/document/dangerous MIME types, Content-Disposition attachment and dangerous/archive/document URL suffixes; -max-icap-body limit, large media streaming, ICAP errors fail closed; tunnel/CONNECT paths unchanged). In the Controlbar Tracker and Ads menus, clicking a domain now shows the exact blocked requests/URLs (including path, query and fragment), with keyboard support (Enter/Space) and dark/light styling; UI-only, no backend change. No further changes are included; all 4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included.");
        const highlights = wrapper!.findAll('.settings-highlight-list li');
        expect(highlights).toHaveLength(3);
        expect(highlights.map((item) => item.find('strong').text())).toEqual(['Download protection gating in Squid fixed:', 'QUIC/HTTP3 RESPMOD parity:', 'Controlbar details, verification and no further changes:']);
        const highlightText = highlights.map((item) => item.text()).join('\n');
        expect(highlightText).toContain('responses without Content-Type (for example secure.eicar.org/eicar.com)');
        expect(highlightText).toContain('text/plain, Content-Disposition attachments and dangerous/archive/document URL extensions now reach ICAP RESPMOD');
        expect(highlightText).toContain('missing_content_type, content_disposition_attachment and download_extension ACLs');
        expect(highlightText).toContain('allows download_response only while download protection is STANDARD/STRICT');
        expect(highlightText).toContain('adds text/plain and download content-type aliases to the Squid mimetypes');
        expect(highlightText).toContain('rewrites squid.conf on mode changes; with OFF the gate stays HTML-only');
        expect(highlightText).toContain('sends missing/empty Content-Type');
        expect(highlightText).toContain('text/plain, download/archive/document/dangerous MIME types');
        expect(highlightText).toContain('Content-Disposition attachments and dangerous/archive/document URL suffixes through ICAP RESPMOD');
        expect(highlightText).toContain('bodies are bounded by -max-icap-body');
        expect(highlightText).toContain('large media streams continue, ICAP errors fail closed, and tunnel/CONNECT paths are unchanged');
        expect(highlightText).toContain('in the Controlbar Tracker and Ads menus, clicking a domain shows the exact blocked requests/URLs');
        expect(highlightText).toContain('keyboard support and dark/light styling (UI-only, no backend change)');
        expect(highlightText).toContain('EICAR test file (including the real secure.eicar.org/eicar.com), archives and documents are inspected');
        expect(highlightText).toContain('EICAR/archive/ClamAV/VirusTotal processors');
        expect(highlightText).toContain('Go tests (73 top-level tests plus race/vet)');
        expect(highlightText).toContain('Maven (2963 icapserver tests with 7 skipped + 86 certvalidator)');
        expect(highlightText).toContain('UI tests (586 tests in 46 files)');
        expect(highlightText).toContain('CI helpers (6/6)');
        expect(highlightText).toContain('VM106 live checks (Squid 24/24, QUIC downloads 12/12, QUIC smoke 6/6, QUIC regression 14/14)');
        expect(highlightText).toContain('Squid/-common stays 7.8-1+eblocker4');
        expect(highlightText).toContain('CoreDNS 0.9-9');
        expect(highlightText).toContain('network-tools 2.4.5');
        expect(highlightText).toContain('29 backports are unchanged');
        expect(highlightText).toContain('4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included');
        expect(highlightText).not.toContain('<strong>');
        expect(wrapper!.find('.settings-highlight-list').text()).not.toContain('<strong>');
        expect(highlights.every((item) => item.html().includes('<strong>'))).toBe(true);
        expect(wrapper!.find('.settings-wizard-panel').text()).toContain('All technical changes can be found in the Release Notes');
        const link = wrapper!.get('.settings-orange-link');
        expect(link.text()).toBe('Release Notes');
        expect(link.attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.7');
        expect(link.attributes('href')).not.toContain('v4.6.6');
        expect(link.attributes('target')).toBe('_blank');
        expect(link.attributes('rel')).toBe('noopener noreferrer');
        const okButton = findButton(wrapper!, 'OK');
        await okButton.trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/devices/list');
        expect(wrapper!.text()).toContain('Devices');
        expect(wrapper!.text()).toContain('New in eBlockerOS 4.6.7');
    });

    it('shows the German 4.6.7 splash screen content and GitHub release link', async () => {
        await start({ splash: true, localeLanguage: 'de' });
        expect(window.location.hash).toBe('#!/');
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe("Neues eBlockerOS Release 4.6.7");
        expect(wrapper!.find('.settings-wizard-title').text()).toBe("eBlockerOS Release 4.6.7");
        expect(wrapper!.text()).toContain("eBlockerOS 4.6.7: Der Downloadschutz greift jetzt auch bei Downloads ohne Content-Type, bei text/plain, Content-Disposition-Anhängen und gefährlichen URL-Endungen sowie bei Downloads über QUIC/HTTP3. EICAR-Testdateien, Archive und Dokumente werden durch die EICAR-/Archiv-/ClamAV-/VirusTotal-Processor geprüft und geblockt. Der Fix umfasst eblocker-icapserver (Squid-RESPMOD-Gate mit statischen ACLs missing_content_type, content_disposition_attachment und download_extension; dynamisches download_response nur bei Download Protection STANDARD/STRICT; text/plain und Download-Content-Type-Aliase in den Squid-Mimetypes; Moduswechsel schreiben squid.conf neu; OFF bleibt HTML-only) und eblocker-quic-proxy (QUIC/HTTP3-RESPMOD-Parität für fehlenden/leeren Content-Type, text/plain, Download-/Archiv-/Dokument-/Dangerous-MIME-Typen, Content-Disposition-Anhang und gefährliche/Archiv-/Dokument-Endungen; -max-icap-body-Limit, große Medien werden gestreamt, ICAP-Fehler fail closed; Tunnel-/CONNECT-Pfade unverändert). Im Controlbar-Menü Tracker/Werbung zeigt ein Klick auf eine Domain jetzt die genauen blockierten Aufrufe/URLs (inkl. Pfad, Query und Fragment), mit Tastaturbedienung (Enter/Leertaste) und Dark/Light-Darstellung; nur UI, keine Backend-Änderung. Weitere Änderungen gibt es nicht; alle 4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten.");
        const highlights = wrapper!.findAll('.settings-highlight-list li');
        expect(highlights).toHaveLength(3);
        expect(highlights.map((item) => item.find('strong').text())).toEqual(['Downloadschutz-Gate in Squid repariert:', 'QUIC/HTTP3-RESPMOD-Parität:', 'Controlbar-Details, Verifiziertes und keine weiteren Änderungen:']);
        const highlightText = highlights.map((item) => item.text()).join('\n');
        expect(highlightText).toContain('Antworten ohne Content-Type (z. B. secure.eicar.org/eicar.com)');
        expect(highlightText).toContain('text/plain, Content-Disposition-Anhänge sowie gefährliche/Archiv-/Dokument-URL-Endungen erreichen jetzt ICAP RESPMOD');
        expect(highlightText).toContain('statischen ACLs missing_content_type, content_disposition_attachment und download_extension');
        expect(highlightText).toContain('erlaubt download_response nur bei Download Protection STANDARD/STRICT');
        expect(highlightText).toContain('ergänzt text/plain und Download-Content-Type-Aliase in den Squid-Mimetypes');
        expect(highlightText).toContain('schreibt squid.conf bei Moduswechseln neu; bei OFF bleibt das Gate HTML-only');
        expect(highlightText).toContain('leitet fehlenden/leeren Content-Type');
        expect(highlightText).toContain('Download-/Archiv-/Dokument-/Dangerous-MIME-Typen');
        expect(highlightText).toContain('Content-Disposition-Anhänge sowie gefährliche/Archiv-/Dokument-Endungen jetzt durch ICAP RESPMOD');
        expect(highlightText).toContain('Bodies sind auf -max-icap-body begrenzt');
        expect(highlightText).toContain('große Medien werden weiter gestreamt, ICAP-Fehler bleiben fail closed und Tunnel-/CONNECT-Pfade unverändert');
        expect(highlightText).toContain('Im Controlbar-Menü Tracker/Werbung zeigt ein Klick auf eine Domain die genauen blockierten Aufrufe/URLs');
        expect(highlightText).toContain('Tastaturbedienung und Dark/Light-Darstellung (nur UI, keine Backend-Änderung)');
        expect(highlightText).toContain('EICAR-Testdatei (inkl. realem secure.eicar.org/eicar.com), Archive und Dokumente');
        expect(highlightText).toContain('EICAR-/Archiv-/ClamAV-/VirusTotal-Processorn');
        expect(highlightText).toContain('Go-Tests (73 Top-Level-Tests plus Race/Vet)');
        expect(highlightText).toContain('Maven (2963 icapserver-Tests mit 7 übersprungenen + 86 certvalidator)');
        expect(highlightText).toContain('UI-Tests (586 Tests in 46 Dateien)');
        expect(highlightText).toContain('CI-Helfer (6/6)');
        expect(highlightText).toContain('VM106-Live-Checks (Squid 24/24, QUIC-Downloads 12/12, QUIC-Smoke 6/6, QUIC-Regression 14/14)');
        expect(highlightText).toContain('Squid/-common bleibt 7.8-1+eblocker4');
        expect(highlightText).toContain('CoreDNS 0.9-9');
        expect(highlightText).toContain('network-tools 2.4.5');
        expect(highlightText).toContain('29 Backports sind unverändert');
        expect(highlightText).toContain('4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten');
        expect(highlightText).not.toContain('<strong>');
        expect(wrapper!.find('.settings-highlight-list').text()).not.toContain('<strong>');
        expect(highlights.every((item) => item.html().includes('<strong>'))).toBe(true);
        const link = wrapper!.get('.settings-orange-link');
        expect(link.text()).toBe('Release Notes');
        expect(link.attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.7');
        expect(link.attributes('href')).not.toContain('v4.6.6');
        await findButton(wrapper!, 'OK').trigger('click');
        await settleSettings();
        expect(wrapper!.text()).toContain('Geräte');
        expect(wrapper!.text()).toContain('Neu in eBlockerOS 4.6.7');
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
