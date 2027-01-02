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
        // The device list persists only its display-preference view state once on load.
        expect(Array.from({ length: localStorage.length }, (_, index) => localStorage.key(index)))
            .toEqual(['eblocker.settings.devices.views.v2']);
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

    it("shows the splash screen once after login when enabled and registered", async () => {
        await start({ splash: true });
        expect(window.location.hash).toBe('#!/');
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe("eBlockerOS Release 4.7.0");
        expect(wrapper!.find('.settings-toolbar-title').text()).not.toContain('4.6.14');
        expect(wrapper!.find('.settings-wizard-title').text()).toBe("eBlockerOS Release 4.7.0");
        expect(wrapper!.text()).toContain("eBlockerOS 4.7.0 (January 2, 2027) is a major feature and hardening release on top of 4.6.14. It brings Tor strict mode, transparent Personal Firewall decisions with privacy-respecting device analysis, a modernized updater, WireGuard provider and server support, developer statistics and DNS cache insights, diagnostics privacy and security hardening, and UI, help and device-list improvements — including the history archive with USB-verified reset, diagnostics anonymization and HTTPS exception v7 backup/restore. All 4.6.14, 4.6.13 and older contents remain included. No new 4.7.0 VM or RPi images are built (latest VM image 4.6.4, latest RPi image 4.6.8; Pi off). Full Changelog: https://github.com/shedowe19/eblocker/compare/v4.6.14...v4.7.0");
        expect(wrapper!.text()).not.toContain("eBlockerOS 4.6.14 is a hotfix release on top of 4.6.13");
        expect(wrapper!.text()).not.toContain("eBlockerOS 4.6.13 bundles the CalimerO76 backlog fixes");
        expect(wrapper!.text()).not.toContain("device list export regression (DEFECT-1)");
        expect(wrapper!.text()).toContain("eBlockerOS 4.7.0 (January 2, 2027) is a major feature and hardening release on top of 4.6.14");
        expect(wrapper!.text()).toContain("Tor strict mode");
        expect(wrapper!.text()).toContain("WireGuard provider and server support");
        expect(wrapper!.text()).toContain("developer statistics and DNS cache insights");
        expect(wrapper!.text()).toContain("diagnostics privacy and security hardening");
        expect(wrapper!.text()).toContain("UI, help and device-list improvements");
        expect(wrapper!.text()).toContain("history archive with USB-verified reset");
        expect(wrapper!.text()).toContain("diagnostics anonymization");
        expect(wrapper!.text()).toContain("HTTPS exception v7 backup/restore");
        expect(wrapper!.text()).toContain("No new 4.7.0 VM or RPi images are built");
        expect(wrapper!.text()).toContain("4.6.14, 4.6.13 and older contents remain included");
        expect(wrapper!.text()).toContain("latest VM image 4.6.4, latest RPi image 4.6.8; Pi off");
        expect(wrapper!.text()).toContain("https://github.com/shedowe19/eblocker/compare/v4.6.14...v4.7.0");
        const highlights = wrapper!.findAll('.settings-highlight-list li');
        expect(highlights).toHaveLength(3);
        expect(highlights.map((item) => item.find('strong').text())).toEqual([
            "Tor strict mode:",
            "Personal Firewall and device analysis:",
            "Modernized updater and security:"
        ]);
        const highlightText = highlights.map((item) => item.text()).join('\n');
        expect(highlightText).toContain("Per-device fail-closed Tor routing now also covers IPv6 and QUIC");
        expect(highlightText).toContain("DNS outages are answered with REFUSED");
        expect(highlightText).toContain("Probes and a watchdog");
        expect(highlightText).toContain("strict-mode UI shows honest status and clearly names its limits");
        expect(highlightText).toContain("clear breakdown, a jump to the matching rule and a scope-confirmed handoff to the central lists");
        expect(highlightText).toContain("TLS/QUIC connection context with honest provenance");
        expect(highlightText).toContain("pre-roll recording, temporary exceptions and PF exception closure");
        expect(highlightText).toContain("privacy-respecting device analysis");
        expect(highlightText).toContain("Download and install are now separate steps");
        expect(highlightText).toContain("quiet-network windows, restart bundling, connection draining and a reboot gate with live UI status");
        expect(highlightText).toContain("Updater and DHCP logs are root-only with a race-safe migration");
        expect(highlightText).toContain("root-safe diagnostics reads and publishing (including C-1 hardening)");
        expect(highlightText).toContain("WireGuard, HTTPS-backup handling and dependencies were hardened further");
        expect(highlightText).not.toContain('Hotfix: device list export works again');
        expect(highlightText).not.toContain('All 4.6.13 contents retained');
        expect(highlightText).not.toContain('No new 4.6.14 images');
        expect(highlightText).not.toContain('No new 4.6.13 VM/RPi images');
        expect(highlightText).not.toContain('<strong>');
        expect(highlights.every((item) => item.html().includes('<strong>'))).toBe(true);
        expect(wrapper!.find('.settings-wizard-panel').text()).toContain("All technical changes can be found in the Release Notes");
        const link = wrapper!.get('.settings-orange-link');
        expect(link.text()).toBe('Release Notes');
        expect(link.attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.7.0');
        expect(link.attributes('href')).not.toContain('v4.6.14');
        expect(link.attributes('href')).not.toContain('v4.6.13');
        expect(link.attributes('target')).toBe('_blank');
        expect(link.attributes('rel')).toBe('noopener noreferrer');
        await findButton(wrapper!, 'OK').trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/devices/list');
        expect(wrapper!.text()).toContain("New in eBlockerOS 4.7.0");
        expect(wrapper!.text()).not.toContain("New in eBlockerOS 4.6.14");
        expect(wrapper!.text()).not.toContain("Neu in eBlockerOS 4.6.14");
        expect(wrapper!.text()).not.toContain("New in eBlockerOS 4.6.13");
        expect(wrapper!.text()).not.toContain("Neu in eBlockerOS 4.6.13");
    });
    it("shows the German 4.7.0 splash screen content and GitHub release link", async () => {
        await start({ splash: true, localeLanguage: 'de' });
        expect(window.location.hash).toBe('#!/');
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe("Neues eBlockerOS Release 4.7.0");
        expect(wrapper!.find('.settings-toolbar-title').text()).not.toContain('4.6.14');
        expect(wrapper!.find('.settings-wizard-title').text()).toBe("eBlockerOS Release 4.7.0");
        expect(wrapper!.text()).toContain("eBlockerOS 4.7.0 (2. Januar 2027) ist ein großes Funktions- und Härtungs-Release auf Basis von 4.6.14. Es bringt den Tor-Strict-Modus, transparente Entscheidungen der Persönlichen Firewall mit datenschutzfreundlicher Geräteanalyse, einen modernisierten Updater, WireGuard-Provider- und -Server-Unterstützung, neue Entwickler-Statistiken und DNS-Cache-Einblicke, Datenschutz- und Sicherheits-Härtung der Diagnose sowie Verbesserungen an UI, Hilfe und Geräteliste – inklusive Verlaufsarchiv mit USB-verifiziertem Reset, Diagnose-Anonymisierung und HTTPS-Ausnahmen-Backup/Wiederherstellung (v7). Alle Inhalte aus 4.6.14, 4.6.13 und älter bleiben enthalten. Für 4.7.0 werden keine neuen VM-/RPi-Images gebaut (letztes VM-Image 4.6.4, letztes RPi-Image 4.6.8; Pi aus). Vollständiges Changelog: https://github.com/shedowe19/eblocker/compare/v4.6.14...v4.7.0");
        expect(wrapper!.text()).not.toContain("eBlockerOS 4.6.14 ist ein Hotfix-Release auf Basis von 4.6.13");
        expect(wrapper!.text()).not.toContain("eBlockerOS 4.6.13 bündelt die CalimerO76-Backlog-Fixes");
        expect(wrapper!.text()).not.toContain("Regression beim Gerätelisten-Export (DEFECT-1)");
        expect(wrapper!.text()).toContain("eBlockerOS 4.7.0 (2. Januar 2027) ist ein großes Funktions- und Härtungs-Release auf Basis von 4.6.14");
        expect(wrapper!.text()).toContain("Tor-Strict-Modus");
        expect(wrapper!.text()).toContain("WireGuard-Provider- und -Server-Unterstützung");
        expect(wrapper!.text()).toContain("Entwickler-Statistiken");
        expect(wrapper!.text()).toContain("DNS-Cache-Einblicke");
        expect(wrapper!.text()).toContain("Datenschutz- und Sicherheits-Härtung der Diagnose");
        expect(wrapper!.text()).toContain("Verlaufsarchiv mit USB-verifiziertem Reset");
        expect(wrapper!.text()).toContain("Diagnose-Anonymisierung");
        expect(wrapper!.text()).toContain("HTTPS-Ausnahmen-Backup/Wiederherstellung (v7)");
        expect(wrapper!.text()).toContain("Für 4.7.0 werden keine neuen VM-/RPi-Images gebaut");
        expect(wrapper!.text()).toContain("4.6.14, 4.6.13 und älter bleiben enthalten");
        expect(wrapper!.text()).toContain("letztes VM-Image 4.6.4, letztes RPi-Image 4.6.8; Pi aus");
        expect(wrapper!.text()).toContain("https://github.com/shedowe19/eblocker/compare/v4.6.14...v4.7.0");
        const highlights = wrapper!.findAll('.settings-highlight-list li');
        expect(highlights).toHaveLength(3);
        expect(highlights.map((item) => item.find('strong').text())).toEqual([
            "Tor-Strict-Modus:",
            "Persönliche Firewall und Geräteanalyse:",
            "Modernisierter Updater und Sicherheit:"
        ]);
        const highlightText = highlights.map((item) => item.text()).join('\n');
        expect(highlightText).toContain("fail-closed Tor-Weiterleitung pro Gerät deckt jetzt auch IPv6 und QUIC ab");
        expect(highlightText).toContain("bei DNS-Ausfällen antwortet der eBlocker mit REFUSED");
        expect(highlightText).toContain("Probes und ein Watchdog");
        expect(highlightText).toContain("Strict-Mode-UI ehrlichen Status zeigt und ihre Grenzen klar benennt");
        expect(highlightText).toContain("klarer Aufschlüsselung, Sprung zur passenden Regel und einer bereichsbestätigten Übergabe an die zentralen Listen");
        expect(highlightText).toContain("TLS-/QUIC-Verbindungskontext mit ehrlicher Herkunftsangabe");
        expect(highlightText).toContain("Pre-Roll-Aufzeichnung, temporäre Ausnahmen und der Abschluss von PF-Ausnahmen");
        expect(highlightText).toContain("datenschutzfreundlicher Geräteanalyse");
        expect(highlightText).toContain("Download und Installation sind jetzt getrennte Schritte");
        expect(highlightText).toContain("Ruhe-Netzwerk-Fenstern, gebündelten Neustarts, Verbindungs-Drain und einem Reboot-Gate mit Live-Status in der UI");
        expect(highlightText).toContain("Updater- und DHCP-Logs sind nur noch für root lesbar");
        expect(highlightText).toContain("race-sicherer Migration sowie root-sicheren Diagnose-Lese- und Veröffentlichungswegen (inklusive C-1-Härtung)");
        expect(highlightText).toContain("WireGuard, HTTPS-Backup und Abhängigkeiten wurden weiter gehärtet");
        expect(highlightText).not.toContain('Hotfix: Gerätelisten-Export funktioniert wieder');
        expect(highlightText).not.toContain('Alle 4.6.13-Inhalte erhalten');
        expect(highlightText).not.toContain('Keine neuen 4.6.14-Images');
        expect(highlightText).not.toContain('Für 4.6.13 werden keine neuen VM-/RPi-Images gebaut');
        expect(highlightText).not.toContain('<strong>');
        expect(highlights.every((item) => item.html().includes('<strong>'))).toBe(true);
        expect(wrapper!.find('.settings-wizard-panel').text()).toContain("Alle technischen Änderungen findest du in den Release Notes");
        const link = wrapper!.get('.settings-orange-link');
        expect(link.text()).toBe('Release Notes');
        expect(link.attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.7.0');
        expect(link.attributes('href')).not.toContain('v4.6.14');
        expect(link.attributes('href')).not.toContain('v4.6.13');
        expect(link.attributes('target')).toBe('_blank');
        expect(link.attributes('rel')).toBe('noopener noreferrer');
        await findButton(wrapper!, 'OK').trigger('click');
        await settleSettings();
        expect(wrapper!.text()).toContain("Neu in eBlockerOS 4.7.0");
        expect(wrapper!.text()).not.toContain("Neu in eBlockerOS 4.6.14");
        expect(wrapper!.text()).not.toContain("New in eBlockerOS 4.6.14");
        expect(wrapper!.text()).not.toContain("Neu in eBlockerOS 4.6.13");
        expect(wrapper!.text()).not.toContain("New in eBlockerOS 4.6.13");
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

    it('restores a filter overview deep link and its query after a full reload through the splash screen', async () => {
        const hash = '#!/filter/overview?listId=12&highlight=telemetry.001-studio.com&q=telemetry.001-studio.com&type=PATTERN&category=ADS';
        setLocation('/settings/' + hash);
        const lists = [{
            id: 12, name: { en: 'Ad Blocker', de: 'Werbe-Blocker' }, type: 'PATTERN', category: 'ADS',
            url: 'https://lists.example/ads.txt', content: null, enabled: true, updateStatus: 'READY',
            providedByEblocker: true
        }];
        await start({
            splash: true,
            extraRoutes: {
                'GET /api/blockers/?includeContent=false': { body: lists }
            }
        });
        expect(wrapper!.find('.settings-wizard-panel').exists()).toBe(true);
        expect(window.location.hash).toBe(hash);

        await findButton(wrapper!, 'OK').trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe(hash);
        expect(wrapper!.find('.settings-filter-overview').exists()).toBe(true);
        const deeplink = wrapper!.get('[data-filter-deeplink]');
        expect(deeplink.attributes('data-filter-deeplink')).toBe('matched');
        expect(deeplink.get('[data-filter-deeplink-matched]').text()).toContain('Matched list: Ad Blocker');
        expect(deeplink.get('[data-filter-deeplink-term]').text()).toContain('telemetry.001-studio.com');
        expect(wrapper!.get('tr[data-filter-row="PATTERN:ADS"]').attributes('data-highlighted')).toBe('true');
    });

    it('restores a direct filter details deep link after a full reload through the splash screen', async () => {
        const hash = '#!/filter/details?listId=3&highlight=list-alpha.example&q=list-alpha.example&type=DOMAIN&category=CUSTOM';
        setLocation('/settings/' + hash);
        const lists = [{
            id: 3, name: { en: 'User custom domains', de: 'Eigene Domains' }, type: 'DOMAIN', category: 'CUSTOM',
            url: 'https://lists.example/custom.txt', content: null, enabled: true, updateStatus: 'READY',
            providedByEblocker: false
        }];
        await start({
            splash: true,
            extraRoutes: {
                'GET /api/blockers/?type=DOMAIN&category=CUSTOM': { body: lists }
            }
        });
        expect(wrapper!.find('.settings-wizard-panel').exists()).toBe(true);
        expect(window.location.hash).toBe(hash);

        await findButton(wrapper!, 'OK').trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe(hash);
        expect(wrapper!.find('.settings-filter-details').exists()).toBe(true);
        expect(wrapper!.get('[data-filter-details-deeplink]').attributes('data-deeplink-state')).toBe('found');
        expect((wrapper!.get('[data-filter-search]').element as HTMLInputElement).value).toBe('list-alpha.example');
        expect(wrapper!.get('tr[data-filter-list-id="3"]').attributes('data-highlighted')).toBe('true');
        expect(wrapper!.get('.settings-filter-details-summary').text()).toContain('User custom domains');
        expect(wrapper!.get('[data-filter-content-unavailable]').text())
            .toContain('Content matching is not available for this list');
        expect(wrapper!.find('[data-filter-no-content-match]').exists()).toBe(false);
    });

    it('keeps a deep link through password login and the splash screen without resetting it', async () => {
        setLocation('/settings/#!/system/status');
        await start({ passwordRequired: true, splash: true });
        expect(window.location.hash).toBe('#!/login');

        await wrapper!.get('input[name="adminPassword"]').setValue('secret');
        await wrapper!.get('form.settings-status-card').trigger('submit');
        await settleSettings();
        expect(wrapper!.find('.settings-wizard-panel').exists()).toBe(true);
        expect(window.location.hash).toBe('#!/login');

        await findButton(wrapper!, 'OK').trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/system/status');
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe('System');
        expect(wrapper!.text()).toContain('Switch off or restart the eBlocker.');
    });
});
