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

    it("shows the splash screen once after login when enabled and registered", async () => {
        await start({ splash: true });
        expect(window.location.hash).toBe('#!/');
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe("eBlockerOS Release 4.6.13");
        expect(wrapper!.find('.settings-toolbar-title').text()).not.toContain('4.6.12');
        expect(wrapper!.find('.settings-wizard-title').text()).toBe("eBlockerOS Release 4.6.13");
        expect(wrapper!.text()).toContain("eBlockerOS 4.6.13 bundles the CalimerO76 backlog fixes and features on top of 4.6.12 while keeping every 4.6.12 content (boot-time Developer Mode guard, Developer Mode and license service, license-domain redirect): firewall, DNS cache and device-switch fixes plus backend data-quality fixes (PR #65 merge 68139679, PR #67 merge 5b619518); backup/restore/factory-reset security including server-side reset gating and REST-01/02/03 fixes (PR #69 merge c425cc9c); central domain rules from device details with preview, conflicts, precedence and undo (PR #72 merge 4bd0e0ca); UI features — device list columns and CSV/TSV/XLSX export, personal-firewall recording, partially-blocked explanation, DNS cache information, events filter/pagination, IPv6 section, 25 quick-help answers (PR #70 merge d0fa43ab); and table/navigation/accessibility fixes (PR #74 merge c16376ee). The main README was rewritten for users and developers (PR #73 merge 4401dddc). No new 4.6.13 VM or RPi images are built: the latest VM image remains 4.6.4 and the latest RPi image remains 4.6.8 (Pi off). All 4.6.12 contents (boot-time Developer Mode guard PR #62/merge 750bec2c, Developer Mode and license service PR #58/merge 2fbe6af4, license-domain follow-up PR #60/merge 3fd859b0) as well as 4.6.11/4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included. Follow-ups: central domain rules are not yet part of the configuration backup, the APP-01 VM image window mapping remains unproven and developer-mode accessibility reachability is still open.");
        expect(wrapper!.text()).not.toContain("eBlockerOS 4.6.12: boot-time root/SSH lockdown guard for Developer Mode");
        expect(wrapper!.text()).not.toContain("eBlockerOS 4.6.11: Developer Mode for the eBlocker");
        expect(wrapper!.text()).toContain("CalimerO76 backlog fixes and features on top of 4.6.12");
        expect(wrapper!.text()).toContain("PR #65 merge 68139679, PR #67 merge 5b619518");
        expect(wrapper!.text()).toContain("PR #69 merge c425cc9c");
        expect(wrapper!.text()).toContain("PR #72 merge 4bd0e0ca");
        expect(wrapper!.text()).toContain("PR #70 merge d0fa43ab");
        expect(wrapper!.text()).toContain("PR #74 merge c16376ee");
        expect(wrapper!.text()).toContain("PR #73 merge 4401dddc");
        expect(wrapper!.text()).toContain("No new 4.6.13 VM or RPi images are built");
        expect(wrapper!.text()).toContain("All 4.6.12 contents");
        expect(wrapper!.text()).toContain("boot-time Developer Mode guard PR #62/merge 750bec2c");
        expect(wrapper!.text()).toContain("Developer Mode and license service PR #58/merge 2fbe6af4");
        expect(wrapper!.text()).toContain("license-domain follow-up PR #60/merge 3fd859b0");
        expect(wrapper!.text()).toContain("4.6.11/4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included");
        expect(wrapper!.text()).toContain("central domain rules are not yet part of the configuration backup");
        expect(wrapper!.text()).toContain("APP-01 VM image window mapping remains unproven");
        expect(wrapper!.text()).toContain("developer-mode accessibility reachability is still open");
        const highlights = wrapper!.findAll('.settings-highlight-list li');
        expect(highlights).toHaveLength(4);
        expect(highlights.map((item) => item.find('strong').text())).toEqual([
            "Firewall, DNS and device-switch fixes plus backend data quality:",
            "Backup, restore and factory-reset security plus central domain rules:",
            "UI features and fixes:",
            "All 4.6.12 contents retained, new README, verification and no new 4.6.13 images:"
        ]);
        const highlightText = highlights.map((item) => item.text()).join('\n');
        expect(highlightText).toContain("device firewall ignores stale recorded-domain/filter responses");
        expect(highlightText).toContain("Cache flush requested");
        expect(highlightText).toContain("RecordedDomainCounter keeps the last DNS blocked state");
        expect(highlightText).toContain("transaction recorder keeps the running device and limits on rejected second starts");
        expect(highlightText).toContain("parental-control usage accounts real elapsed time across the DST fall-back overlap");
        expect(highlightText).toContain("resolver statistics use the true middle value for odd samples");
        expect(highlightText).toContain("PR #65, merge 68139679; PR #67, merge 5b619518");
        expect(highlightText).toContain("factory reset is only allowed after uploading a current, complete export with mandatory password");
        expect(highlightText).toContain("routerAdvertisementsEnabled");
        expect(highlightText).toContain("REST-01/02/03, PR #69, merge c425cc9c");
        expect(highlightText).toContain("Central domain rules (PR #72, merge 4bd0e0ca)");
        expect(highlightText).toContain("malware and parental-control filters are never bypassed");
        expect(highlightText).toContain("central rules are not yet included in the configuration backup");
        expect(highlightText).toContain("Personal firewall recording tab");
        expect(highlightText).toContain("GET /api/adminconsole/devices/export?format=csv|tsv|xlsx");
        expect(highlightText).toContain("Partially blocked");
        expect(highlightText).toContain("CoreDNS cachestats plugin");
        expect(highlightText).toContain("25 German/English quick-help answers in 11 offline topics");
        expect(highlightText).toContain("PR #70, merge d0fa43ab; PR #74, merge c16376ee");
        expect(highlightText).toContain("the main README was rewritten for users and developers");
        expect(highlightText).toContain("PR #73, merge 4401dddc");
        expect(highlightText).toContain("Maven 3247 icapserver tests (0 failures/errors, 7 skipped)");
        expect(highlightText).toContain("Vitest 760/760 in 60 files");
        expect(highlightText).toContain("no new 4.6.13 VM/RPi images are built");
        expect(highlightText).toContain("Open follow-ups: central domain rules not yet in configuration backup");
        expect(highlightText).not.toContain('Boot-time guard: offline verification and fail-closed root/SSH lockdown');
        expect(highlightText).not.toContain('<strong>');
        expect(highlights.every((item) => item.html().includes('<strong>'))).toBe(true);
        expect(wrapper!.find('.settings-wizard-panel').text()).toContain("All technical changes can be found in the Release Notes");
        const link = wrapper!.get('.settings-orange-link');
        expect(link.text()).toBe('Release Notes');
        expect(link.attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.13');
        expect(link.attributes('href')).not.toContain('v4.6.12');
        expect(link.attributes('href')).not.toContain('v4.6.11');
        expect(link.attributes('href')).not.toContain('v4.6.10');
        expect(link.attributes('target')).toBe('_blank');
        expect(link.attributes('rel')).toBe('noopener noreferrer');
        await findButton(wrapper!, 'OK').trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/devices/list');
        expect(wrapper!.text()).toContain("Devices");
        expect(wrapper!.text()).toContain("New in eBlockerOS 4.6.13");
        expect(wrapper!.text()).not.toContain("New in eBlockerOS 4.6.12");
        expect(wrapper!.text()).not.toContain("New in eBlockerOS 4.6.11");
        expect(wrapper!.text()).not.toContain("Neu in eBlockerOS 4.6.12");
    });
    it("shows the German 4.6.13 splash screen content and GitHub release link", async () => {
        await start({ splash: true, localeLanguage: 'de' });
        expect(window.location.hash).toBe('#!/');
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe("Neues eBlockerOS Release 4.6.13");
        expect(wrapper!.find('.settings-toolbar-title').text()).not.toContain('4.6.12');
        expect(wrapper!.find('.settings-wizard-title').text()).toBe("eBlockerOS Release 4.6.13");
        expect(wrapper!.text()).toContain("eBlockerOS 4.6.13 bündelt die CalimerO76-Backlog-Fixes und -Features auf Basis von 4.6.12 und erhält alle 4.6.12-Inhalte (Boot-Zeit-Developer-Mode-Guard, Developer Mode und Lizenzdienst, Lizenz-Domain-Redirect): Firewall-, DNS-Cache- und Gerätewechsel-Fixes sowie Backend-Datenqualitäts-Fixes (PR #65, Merge 68139679; PR #67, Merge 5b619518); Sicherheit für Backup/Wiederherstellung/Factory-Reset inklusive serverseitigem Reset-Gating und REST-01/02/03-Fixes (PR #69, Merge c425cc9c); zentrale Domain-Regeln aus den Gerätedetails mit Vorschau, Konflikten, Vorrang und Undo (PR #72, Merge 4bd0e0ca); UI-Features — Gerätelisten-Spaltenauswahl und CSV/TSV/XLSX-Export, Persönliche-Firewall-Aufzeichnung, Erklärung „Teilweise blockiert“, DNS-Cache-Informationen, Ereignisse-Filter/Paginierung, IPv6-Bereich, 25 Schnellhilfe-Antworten (PR #70, Merge d0fa43ab); sowie Tabellen-, Navigations- und Accessibility-Fixes (PR #74, Merge c16376ee). Das Haupt-README wurde für Anwender und Entwickler neu geschrieben (PR #73, Merge 4401dddc). Für 4.6.13 werden keine neuen VM-/RPi-Images gebaut: letztes VM-Image bleibt 4.6.4, letztes RPi-Image bleibt 4.6.8 (Pi aus). Alle 4.6.12-Inhalte (Boot-Zeit-Guard PR #62/Merge 750bec2c, Developer Mode und Lizenzdienst PR #58/Merge 2fbe6af4, Lizenz-Domain-Follow-up PR #60/Merge 3fd859b0) sowie 4.6.11/4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten. Follow-ups: zentrale Domain-Regeln sind noch nicht im Konfigurations-Backup, das APP-01-Fenster-Mapping im VM-Image ist weiterhin nicht belegt und die Developer-Mode-Accessibility-Erreichbarkeit ist noch offen.");
        expect(wrapper!.text()).not.toContain("eBlockerOS 4.6.12: Boot-Zeit-Schutz (Guard) für Root/SSH im Developer Mode");
        expect(wrapper!.text()).not.toContain("eBlockerOS 4.6.11: Developer Mode (Entwicklermodus) für den eBlocker");
        expect(wrapper!.text()).toContain("CalimerO76-Backlog-Fixes und -Features auf Basis von 4.6.12");
        expect(wrapper!.text()).toContain("PR #65, Merge 68139679; PR #67, Merge 5b619518");
        expect(wrapper!.text()).toContain("PR #69, Merge c425cc9c");
        expect(wrapper!.text()).toContain("PR #72, Merge 4bd0e0ca");
        expect(wrapper!.text()).toContain("PR #70, Merge d0fa43ab");
        expect(wrapper!.text()).toContain("PR #74, Merge c16376ee");
        expect(wrapper!.text()).toContain("PR #73, Merge 4401dddc");
        expect(wrapper!.text()).toContain("werden keine neuen VM-/RPi-Images gebaut");
        expect(wrapper!.text()).toContain("Alle 4.6.12-Inhalte");
        expect(wrapper!.text()).toContain("Boot-Zeit-Guard PR #62/Merge 750bec2c");
        expect(wrapper!.text()).toContain("Developer Mode und Lizenzdienst PR #58/Merge 2fbe6af4");
        expect(wrapper!.text()).toContain("Lizenz-Domain-Follow-up PR #60/Merge 3fd859b0");
        expect(wrapper!.text()).toContain("4.6.11/4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten");
        expect(wrapper!.text()).toContain("zentrale Domain-Regeln sind noch nicht im Konfigurations-Backup");
        expect(wrapper!.text()).toContain("APP-01-Fenster-Mapping im VM-Image ist weiterhin nicht belegt");
        expect(wrapper!.text()).toContain("Developer-Mode-Accessibility-Erreichbarkeit ist noch offen");
        const highlights = wrapper!.findAll('.settings-highlight-list li');
        expect(highlights).toHaveLength(4);
        expect(highlights.map((item) => item.find('strong').text())).toEqual([
            "Firewall-, DNS- und Gerätewechsel-Fixes sowie Backend-Datenqualität:",
            "Sicherheit für Backup, Wiederherstellung und Factory-Reset sowie zentrale Domain-Regeln:",
            "UI-Features und -Fixes:",
            "Alle 4.6.12-Inhalte erhalten, neues README, Verifikation und keine neuen 4.6.13-Images:"
        ]);
        const highlightText = highlights.map((item) => item.text()).join('\n');
        expect(highlightText).toContain("Geräte-Firewall ignoriert nach dem Gerätewechsel");
        expect(highlightText).toContain("Leerung angefordert");
        expect(highlightText).toContain("RecordedDomainCounter behält den letzten DNS-Blockstatus");
        expect(highlightText).toContain("Transaktionsrekorder behält bei abgelehntem zweitem Start");
        expect(highlightText).toContain("DST-Zurückstellung");
        expect(highlightText).toContain("Resolver-Statistiken nutzen den echten Mittelwert bei ungeraden Stichproben");
        expect(highlightText).toContain("PR #65, Merge 68139679; PR #67, Merge 5b619518");
        expect(highlightText).toContain("Factory-Reset ist nur nach Upload eines aktuellen, vollständigen Exports mit Pflicht-Passwort erlaubt");
        expect(highlightText).toContain("routerAdvertisementsEnabled");
        expect(highlightText).toContain("REST-01/02/03, PR #69, Merge c425cc9c");
        expect(highlightText).toContain("Zentrale Domain-Regeln (PR #72, Merge 4bd0e0ca)");
        expect(highlightText).toContain("Malware- und Parental-Control-Filter nie umgangen werden");
        expect(highlightText).toContain("zentrale Regeln sind noch nicht im Konfigurations-Backup enthalten");
        expect(highlightText).toContain("Tab Persönliche Firewall");
        expect(highlightText).toContain("GET /api/adminconsole/devices/export?format=csv|tsv|xlsx");
        expect(highlightText).toContain("Teilweise blockiert");
        expect(highlightText).toContain("CoreDNS-cachestats-Plugins");
        expect(highlightText).toContain("25 deutsche/englische Schnellhilfe-Antworten in 11 Offline-Themen");
        expect(highlightText).toContain("PR #70, Merge d0fa43ab; PR #74, Merge c16376ee");
        expect(highlightText).toContain("das Haupt-README wurde für Anwender und Entwickler neu geschrieben");
        expect(highlightText).toContain("PR #73, Merge 4401dddc");
        expect(highlightText).toContain("Maven 3247 icapserver-Tests (0 Fehler, 7 übersprungen)");
        expect(highlightText).toContain("Vitest 760/760 in 60 Dateien");
        expect(highlightText).toContain("werden keine neuen VM-/RPi-Images gebaut");
        expect(highlightText).toContain("Offene Follow-ups: zentrale Domain-Regeln noch nicht im Konfigurations-Backup");
        expect(highlightText).not.toContain('Boot-Zeit-Guard: Offline-Prüfung und fail-closed Root/SSH-Lockdown');
        expect(highlightText).not.toContain('<strong>');
        expect(highlights.every((item) => item.html().includes('<strong>'))).toBe(true);
        expect(wrapper!.find('.settings-wizard-panel').text()).toContain("Alle technischen Änderungen findest du in den Release Notes");
        const link = wrapper!.get('.settings-orange-link');
        expect(link.text()).toBe('Release Notes');
        expect(link.attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.13');
        expect(link.attributes('href')).not.toContain('v4.6.12');
        expect(link.attributes('href')).not.toContain('v4.6.11');
        expect(link.attributes('href')).not.toContain('v4.6.10');
        expect(link.attributes('target')).toBe('_blank');
        expect(link.attributes('rel')).toBe('noopener noreferrer');
        await findButton(wrapper!, 'OK').trigger('click');
        await settleSettings();
        expect(wrapper!.text()).toContain("Geräte");
        expect(wrapper!.text()).toContain("Neu in eBlockerOS 4.6.13");
        expect(wrapper!.text()).not.toContain("Neu in eBlockerOS 4.6.12");
        expect(wrapper!.text()).not.toContain("Neu in eBlockerOS 4.6.11");
        expect(wrapper!.text()).not.toContain("New in eBlockerOS 4.6.12");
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
