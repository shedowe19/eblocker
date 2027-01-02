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
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe("eBlockerOS Release 4.6.14");
        expect(wrapper!.find('.settings-toolbar-title').text()).not.toContain('4.6.13');
        expect(wrapper!.find('.settings-wizard-title').text()).toBe("eBlockerOS Release 4.6.14");
        expect(wrapper!.text()).toContain("eBlockerOS 4.6.14 is a hotfix release on top of 4.6.13 and fixes the device list export regression (DEFECT-1): CSV/TSV/XLSX export now works again over the real HTTP interface. The export route returns a raw response (.noSerialization) and uses the non-conflicting `type` query parameter (?type=csv|tsv|xlsx, default CSV, unknown formats return HTTP 400), because the HTTP server reserves `format` for media-type negotiation; the Settings device list CSV/TSV/XLSX buttons call ?type= and real HTTP integration tests cover authentication, all formats, headers, lossless CSV/TSV rows and valid OOXML XLSX. All 4.6.13 contents remain included: CalimerO76 backlog fixes and features (firewall/DNS/device switch, backup/restore/factory-reset security incl. reset gating and REST-01/02/03, central domain rules, UI features, table/navigation/accessibility fixes), the new README for users and developers, and CoreDNS 0.9-13 with the cachestats plugin for DNS cache information; 4.6.12 and older contents remain included. No new 4.6.14 VM or RPi images are built (latest VM image 4.6.4, latest RPi image 4.6.8; Pi off). Follow-ups: central domain rules are not yet part of the configuration backup, the APP-01 VM image window mapping remains unproven and developer-mode accessibility reachability is still open.");
        expect(wrapper!.text()).not.toContain("eBlockerOS 4.6.13 bundles the CalimerO76 backlog fixes");
        expect(wrapper!.text()).not.toContain("All 4.6.12 contents retained, new README, verification and no new 4.6.13 images");
        expect(wrapper!.text()).toContain("eBlockerOS 4.6.14 is a hotfix release on top of 4.6.13");
        expect(wrapper!.text()).toContain("device list export regression (DEFECT-1)");
        expect(wrapper!.text()).toContain("?type=csv|tsv|xlsx");
        expect(wrapper!.text()).toContain("reserves `format` for media-type negotiation");
        expect(wrapper!.text()).toContain("CoreDNS 0.9-13 with the cachestats plugin");
        expect(wrapper!.text()).toContain("No new 4.6.14 VM or RPi images");
        expect(wrapper!.text()).toContain("4.6.12 and older contents remain included");
        expect(wrapper!.text()).toContain("central domain rules are not yet part of the configuration backup");
        expect(wrapper!.text()).toContain("APP-01 VM image window mapping remains unproven");
        expect(wrapper!.text()).toContain("developer-mode accessibility reachability is still open");
        const highlights = wrapper!.findAll('.settings-highlight-list li');
        expect(highlights).toHaveLength(3);
        expect(highlights.map((item) => item.find('strong').text())).toEqual([
            "Hotfix: device list export works again over the real HTTP server (DEFECT-1):",
            "All 4.6.13 contents retained:",
            "No new 4.6.14 images, verification and follow-ups:"
        ]);
        const highlightText = highlights.map((item) => item.text()).join('\n');
        expect(highlightText).toContain("Request.parseQueryString copied query parameters into headers");
        expect(highlightText).toContain("lacked .noSerialization()");
        expect(highlightText).toContain("HTTP 500 (nesting depth)");
        expect(highlightText).toContain("strict Format.fromString");
        expect(highlightText).toContain("DeviceExportHttpIntegrationTest");
        expect(highlightText).toContain("CSV/TSV 200");
        expect(highlightText).toContain("XLSX 200 valid OOXML");
        expect(highlightText).toContain("format=csv and type=pdf 400");
        expect(highlightText).toContain("no auth 401");
        expect(highlightText).toContain("POST 405");
        expect(highlightText).toContain("PR #78, commit 0878e9ee, merge 3da3eaf6");
        expect(highlightText).toContain("VM106 4.6.13 live 61/65 with this DEFECT-1");
        expect(highlightText).toContain("CalimerO76 backlog fixes and features (PRs #65, #67, #69, #70, #72, #74");
        expect(highlightText).toContain("central domain rules with preview/conflicts/undo/precedence");
        expect(highlightText).toContain("README for users and developers (PR #73)");
        expect(highlightText).toContain("CoreDNS 0.9-13 (0.9-12 -> 0.9-13 bump, cachestats plugin");
        expect(highlightText).toContain("4.6.12/4.6.11/4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents");
        expect(highlightText).toContain("no new 4.6.14 VM/RPi images are built");
        expect(highlightText).toContain("latest VM image 4.6.4, latest RPi image 4.6.8");
        expect(highlightText).toContain("Maven 3251 icapserver tests (0 failures/errors, 7 skipped)");
        expect(highlightText).toContain("Vitest 760/760 in 60 files");
        expect(highlightText).toContain("CoreDNS Go tests 6 packages");
        expect(highlightText).toContain("CI release-assets 7/7");
        expect(highlightText).toContain("central domain rules not yet in configuration backup");
        expect(highlightText).toContain("APP-01 VM image window mapping unproven");
        expect(highlightText).toContain("developer-mode accessibility reachability open");
        expect(highlightText).not.toContain('Firewall, DNS and device-switch fixes plus backend data quality');
        expect(highlightText).not.toContain('No new 4.6.13 VM/RPi images');
        expect(highlightText).not.toContain('<strong>');
        expect(highlights.every((item) => item.html().includes('<strong>'))).toBe(true);
        expect(wrapper!.find('.settings-wizard-panel').text()).toContain("All technical changes can be found in the Release Notes");
        const link = wrapper!.get('.settings-orange-link');
        expect(link.text()).toBe('Release Notes');
        expect(link.attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.14');
        expect(link.attributes('href')).not.toContain('v4.6.13');
        expect(link.attributes('href')).not.toContain('v4.6.12');
        expect(link.attributes('target')).toBe('_blank');
        expect(link.attributes('rel')).toBe('noopener noreferrer');
        await findButton(wrapper!, 'OK').trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/devices/list');
        expect(wrapper!.text()).toContain("New in eBlockerOS 4.6.14");
        expect(wrapper!.text()).not.toContain("New in eBlockerOS 4.6.13");
        expect(wrapper!.text()).not.toContain("Neu in eBlockerOS 4.6.13");
    });
    it("shows the German 4.6.14 splash screen content and GitHub release link", async () => {
        await start({ splash: true, localeLanguage: 'de' });
        expect(window.location.hash).toBe('#!/');
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe("Neues eBlockerOS Release 4.6.14");
        expect(wrapper!.find('.settings-toolbar-title').text()).not.toContain('4.6.13');
        expect(wrapper!.find('.settings-wizard-title').text()).toBe("eBlockerOS Release 4.6.14");
        expect(wrapper!.text()).toContain("eBlockerOS 4.6.14 ist ein Hotfix-Release auf Basis von 4.6.13 und behebt die Regression beim Gerätelisten-Export (DEFECT-1): CSV/TSV/XLSX-Export funktioniert wieder über die echte HTTP-Schnittstelle. Die Export-Route liefert eine Rohantwort (.noSerialization) und nutzt den nicht kollidierenden Query-Parameter `type` (?type=csv|tsv|xlsx, Standard CSV, unbekannte Formate liefern HTTP 400), weil der HTTP-Server `format` für die Media-Type-Aushandlung reserviert; die CSV/TSV/XLSX-Buttons der Geräteliste rufen ?type= auf, und echte HTTP-Integrationstests decken Authentifizierung, alle Formate, Header, verlustfreie CSV/TSV-Zeilen und gültiges OOXML-XLSX ab. Alle 4.6.13-Inhalte bleiben enthalten: CalimerO76-Backlog-Fixes und -Features (Firewall/DNS/Gerätewechsel, Backup/Wiederherstellung/Factory-Reset-Sicherheit inkl. Reset-Gating und REST-01/02/03, zentrale Domain-Regeln, UI-Features, Tabellen-/Navigations-/Accessibility-Fixes), das neue README für Anwender und Entwickler sowie CoreDNS 0.9-13 mit dem cachestats-Plugin für DNS-Cache-Informationen; 4.6.12- und ältere Inhalte bleiben enthalten. Für 4.6.14 werden keine neuen VM-/RPi-Images gebaut (letztes VM-Image 4.6.4, letztes RPi-Image 4.6.8; Pi aus). Follow-ups: zentrale Domain-Regeln sind noch nicht im Konfigurations-Backup, das APP-01-Fenster-Mapping im VM-Image ist weiterhin nicht belegt und die Developer-Mode-Accessibility-Erreichbarkeit ist noch offen.");
        expect(wrapper!.text()).not.toContain("eBlockerOS 4.6.13 bündelt die CalimerO76-Backlog-Fixes");
        expect(wrapper!.text()).not.toContain("Alle 4.6.12-Inhalte erhalten, neues README, Verifikation und keine neuen 4.6.13-Images");
        expect(wrapper!.text()).toContain("eBlockerOS 4.6.14 ist ein Hotfix-Release auf Basis von 4.6.13");
        expect(wrapper!.text()).toContain("Regression beim Gerätelisten-Export (DEFECT-1)");
        expect(wrapper!.text()).toContain("?type=csv|tsv|xlsx");
        expect(wrapper!.text()).toContain("`format` für die Media-Type-Aushandlung reserviert");
        expect(wrapper!.text()).toContain("CoreDNS 0.9-13 mit dem cachestats-Plugin");
        expect(wrapper!.text()).toContain("Für 4.6.14 werden keine neuen VM-/RPi-Images gebaut");
        expect(wrapper!.text()).toContain("4.6.12- und ältere Inhalte bleiben enthalten");
        expect(wrapper!.text()).toContain("zentrale Domain-Regeln sind noch nicht im Konfigurations-Backup");
        expect(wrapper!.text()).toContain("APP-01-Fenster-Mapping im VM-Image ist weiterhin nicht belegt");
        expect(wrapper!.text()).toContain("Developer-Mode-Accessibility-Erreichbarkeit ist noch offen");
        const highlights = wrapper!.findAll('.settings-highlight-list li');
        expect(highlights).toHaveLength(3);
        expect(highlights.map((item) => item.find('strong').text())).toEqual([
            "Hotfix: Gerätelisten-Export funktioniert wieder über den echten HTTP-Server (DEFECT-1):",
            "Alle 4.6.13-Inhalte erhalten:",
            "Keine neuen 4.6.14-Images, Verifikation und Follow-ups:"
        ]);
        const highlightText = highlights.map((item) => item.text()).join('\n');
        expect(highlightText).toContain("Request.parseQueryString kopierte Query-Parameter in Header");
        expect(highlightText).toContain("fehlte .noSerialization()");
        expect(highlightText).toContain("HTTP 500 (Verschachtelungstiefe)");
        expect(highlightText).toContain("striktes Format.fromString");
        expect(highlightText).toContain("DeviceExportHttpIntegrationTest");
        expect(highlightText).toContain("CSV/TSV 200");
        expect(highlightText).toContain("XLSX 200 gültiges OOXML");
        expect(highlightText).toContain("format=csv und type=pdf 400");
        expect(highlightText).toContain("ohne Auth 401");
        expect(highlightText).toContain("POST 405");
        expect(highlightText).toContain("PR #78, Commit 0878e9ee, Merge 3da3eaf6");
        expect(highlightText).toContain("VM106 4.6.13 live 61/65 mit diesem DEFECT-1");
        expect(highlightText).toContain("CalimerO76-Backlog-Fixes und -Features (PRs #65, #67, #69, #70, #72, #74");
        expect(highlightText).toContain("zentrale Domain-Regeln mit Vorschau/Konflikten/Undo/Vorrang");
        expect(highlightText).toContain("README für Anwender und Entwickler (PR #73)");
        expect(highlightText).toContain("CoreDNS 0.9-13 (Bump 0.9-12 -> 0.9-13, cachestats-Plugin");
        expect(highlightText).toContain("4.6.12/4.6.11/4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte");
        expect(highlightText).toContain("keine neuen VM-/RPi-Images gebaut");
        expect(highlightText).toContain("letztes VM-Image 4.6.4, letztes RPi-Image 4.6.8");
        expect(highlightText).toContain("Maven 3251 icapserver-Tests (0 Fehler, 7 übersprungen)");
        expect(highlightText).toContain("Vitest 760/760 in 60 Dateien");
        expect(highlightText).toContain("CoreDNS-Go-Tests 6 Pakete");
        expect(highlightText).toContain("CI release-assets 7/7");
        expect(highlightText).toContain("zentrale Domain-Regeln noch nicht im Konfigurations-Backup");
        expect(highlightText).toContain("APP-01-Fenster-Mapping im VM-Image nicht belegt");
        expect(highlightText).toContain("Developer-Mode-Accessibility-Erreichbarkeit offen");
        expect(highlightText).not.toContain('Firewall-, DNS- und Gerätewechsel-Fixes sowie Backend-Datenqualität');
        expect(highlightText).not.toContain('Für 4.6.13 werden keine neuen VM-/RPi-Images gebaut');
        expect(highlightText).not.toContain('<strong>');
        expect(highlights.every((item) => item.html().includes('<strong>'))).toBe(true);
        expect(wrapper!.find('.settings-wizard-panel').text()).toContain("Alle technischen Änderungen findest du in den Release Notes");
        const link = wrapper!.get('.settings-orange-link');
        expect(link.text()).toBe('Release Notes');
        expect(link.attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.14');
        expect(link.attributes('href')).not.toContain('v4.6.13');
        expect(link.attributes('href')).not.toContain('v4.6.12');
        expect(link.attributes('target')).toBe('_blank');
        expect(link.attributes('rel')).toBe('noopener noreferrer');
        await findButton(wrapper!, 'OK').trigger('click');
        await settleSettings();
        expect(wrapper!.text()).toContain("Neu in eBlockerOS 4.6.14");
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
