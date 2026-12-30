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
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe("eBlockerOS Release 4.6.9");
        expect(wrapper!.find('.settings-toolbar-title').text()).not.toContain('4.6.8');
        expect(wrapper!.find('.settings-wizard-title').text()).toBe("eBlockerOS Release 4.6.9");
        expect(wrapper!.text()).toContain("eBlockerOS 4.6.9: local DNS zones can now be forwarded per zone to a resolver in your local network (for example fritz.box to 192.168.1.1:53) without sending those names to a public resolver. The new DNS firewall tab “Local DNS zones” manages enabled/disabled rules with zone, target address (IPv4/IPv6), port (default 53), optional description, IPv6 link-local interface and explicit allowTor/allowVpn permissions. Validation accepts only internal targets (RFC1918, IPv6 ULA, IPv6 link-local with interface and loopback without reserved eBlocker service ports), rejects public, own or duplicate zones and returns LOCAL_ZONE_* error codes. CoreDNS 0.9-10 adds the localzones plugin in the chain hosts → filterstats → domainfilter → template → localzones → cache → resolverstats → forward: the longest zone wins, hosts entries and blocklists/parental/access rules keep priority, all record types are forwarded over UDP/TCP (with TCP fallback for truncated answers), NXDOMAIN/NODATA are preserved, bounded retries end in SERVFAIL without leaks, the AD bit is cleared, answers are cached per rule/profile with invalidation, and Tor/VPN profiles without permission receive local REFUSED. The Corefile is applied atomically with rollback and stays byte-identical without active rules. Admin API endpoints provide configuration, inline test queries, per-zone statistics without device names and a freshly validated DHCP router suggestion. The UI adds warnings, diagnostics, an inline test function for 13 record types and a confirmed DHCP-router takeover in DE/EN, dark mode, mobile and accessible markup. In addition, Dependabot PR #52 updates the Maven Wrapper and org.tukaani:xz 1.13, and PR #53 updates github.com/andybalholm/brotli 1.2.7 in eblocker-tls-forwarder. All 4.6.8 contents (Controlbar blocked requests readable/decoded/masked, Squid missing_content_type ACL fix), 4.6.7 (download protection gate through Squid RESPMOD/QUIC, Controlbar blocked-request details), 4.6.6 (WebSocket/WebTransport handshake fix) and 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included.");
        expect(wrapper!.text()).not.toContain("eBlockerOS 4.6.8: the Controlbar");
        const highlights = wrapper!.findAll('.settings-highlight-list li');
        expect(highlights).toHaveLength(3);
        expect(highlights.map((item) => item.find('strong').text())).toEqual(["Local DNS zones with per-zone forwarding:", "Dependency updates (Dependabot #52 and #53):", "CoreDNS 0.9-10, verification and no further changes:"]);
        const highlightText = highlights.map((item) => item.text()).join('\n');
        expect(highlightText).toContain("the new DNS firewall tab “Local DNS zones” manages optional rules");
        expect(highlightText).toContain("CoreDNS 0.9-10 adds the localzones plugin before cache/global forward");
        expect(highlightText).toContain("HTTP 401 error.token.invalidContext platform-consistently");
        expect(highlightText).toContain("inline test for 13 record types");
        expect(highlightText).toContain("DHCP router only after confirmation");
        expect(highlightText).toContain("zone display without trailing dot");
        expect(highlightText).toContain("Dependency updates (Dependabot #52 and #53)");
        expect(highlightText).toContain("Maven Wrapper and org.tukaani:xz from 1.12 to 1.13");
        expect(highlightText).toContain("github.com/andybalholm/brotli from 1.0.6 to 1.2.7");
        expect(highlightText).toContain("CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3");
        expect(highlightText).toContain("Go 109/109");
        expect(highlightText).toContain("JUnit 5 3016 icapserver tests (7 skipped) + 86 certificate-validator");
        expect(highlightText).toContain("Vitest 608/608 in 48 files");
        expect(highlightText).toContain("VM106 dev-build live backend/API/DNS 11/12");
        expect(highlightText).toContain("UI live 21/21");
        expect(highlightText).toContain("E2E via UI rule 8/8");
        expect(highlightText).toContain("rollback to 4.6.8 10/10");
        expect(highlightText).toContain("includeKeys=true loses the HTTP response");
        expect(highlightText).toContain("includeKeys=false returns HTTP 200");
        expect(highlightText).toContain("UsersBackupProvider/importDevices side effects");
        expect(highlightText).toContain("Squid/-common stays 7.8-1+eblocker4");
        expect(highlightText).toContain("network-tools 2.4.5");
        expect(highlightText).toContain("29 backports are unchanged");
        expect(highlightText).toContain("No new 4.6.9 VM/RPi images are built");
        expect(highlightText).toContain("4.6.4 remains the latest VM image, 4.6.8 the latest RPi image");
        expect(highlightText).toContain("All 4.6.8 contents");
        expect(highlightText).toContain("4.6.7 (download protection gate through Squid RESPMOD/QUIC, Controlbar blocked-request details), 4.6.6 (WebSocket/WebTransport handshake fix) and 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included");
        expect(highlightText).not.toContain('<strong>');
        expect(wrapper!.find('.settings-highlight-list').text()).not.toContain('<strong>');
        expect(highlights.every((item) => item.html().includes('<strong>'))).toBe(true);
        expect(wrapper!.find('.settings-wizard-panel').text()).toContain('All technical changes can be found in the Release Notes');
        const link = wrapper!.get('.settings-orange-link');
        expect(link.text()).toBe('Release Notes');
        expect(link.attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.9');
        expect(link.attributes('href')).not.toContain('v4.6.8');
        expect(link.attributes('target')).toBe('_blank');
        expect(link.attributes('rel')).toBe('noopener noreferrer');
        const okButton = findButton(wrapper!, 'OK');
        await okButton.trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/devices/list');
        expect(wrapper!.text()).toContain('Devices');
        expect(wrapper!.text()).toContain('New in eBlockerOS 4.6.9');
        expect(wrapper!.text()).not.toContain('New in eBlockerOS 4.6.8');
    });

    it('shows the German 4.6.9 splash screen content and GitHub release link', async () => {
        await start({ splash: true, localeLanguage: 'de' });
        expect(window.location.hash).toBe('#!/');
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe("Neues eBlockerOS Release 4.6.9");
        expect(wrapper!.find('.settings-toolbar-title').text()).not.toContain('4.6.8');
        expect(wrapper!.find('.settings-wizard-title').text()).toBe("eBlockerOS Release 4.6.9");
        expect(wrapper!.text()).toContain("eBlockerOS 4.6.9: Lokale DNS-Zonen lassen sich jetzt je Zone gezielt an einen Resolver im lokalen Netz weiterleiten (zum Beispiel fritz.box an 192.168.1.1:53), ohne diese Namen an einen öffentlichen Resolver zu senden. Der neue Tab „Lokale DNS-Zonen“ der DNS-Firewall verwaltet aktivierte/deaktivierte Regeln mit Zone, Zieladresse (IPv4/IPv6), Port (Standard 53), optionaler Beschreibung, Interface für IPv6-Link-Local und ausdrücklicher Tor-/VPN-Freigabe (allowTor/allowVpn). Die Validierung erlaubt nur interne Ziele (RFC1918, IPv6-ULA, IPv6-Link-Local mit Interface sowie Loopback ohne reservierte eBlocker-Dienstports), lehnt öffentliche, eigene oder doppelte Zonen ab und liefert LOCAL_ZONE_*-Fehlercodes. CoreDNS 0.9-10 ergänzt das Plugin localzones in der Kette hosts → filterstats → domainfilter → template → localzones → cache → resolverstats → forward: Die längste Zone gewinnt, Hosts-Einträge sowie Sperr-, Kinderschutz- und Zugriffsregeln behalten Vorrang, alle Record-Typen werden über UDP/TCP (mit TCP-Fallback bei abgeschnittenen Antworten) weitergegeben, NXDOMAIN/NODATA bleiben erhalten, begrenzte Wiederholungen enden ohne Leck in SERVFAIL, das AD-Bit wird gelöscht, Antworten werden je Regel/Profil mit Invalidierung gecacht und Tor-/VPN-Profile ohne Freigabe erhalten lokal REFUSED. Die Corefile wird atomar mit Rollback übernommen und bleibt ohne aktive Regeln byte-identisch. Die Admin-API bietet Konfiguration, Inline-Testabfragen, Zonenstatistiken ohne Gerätenamen und einen frisch validierten DHCP-Router-Vorschlag. Die UI ergänzt Warnhinweise, Diagnose, eine Inline-Testfunktion für 13 Record-Typen und eine erst nach Bestätigung übernommene DHCP-Router-Übernahme in DE/EN, Dark Mode, Mobile und barrierefreiem Markup. Zusätzlich aktualisiert Dependabot-PR #52 den Maven Wrapper und org.tukaani:xz auf 1.13, PR #53 hebt github.com/andybalholm/brotli in eblocker-tls-forwarder auf 1.2.7. Alle 4.6.8-Inhalte (Controlbar blockierte Aufrufe lesbar/dekodiert/maskiert, Squid-ACL missing_content_type), 4.6.7 (Downloadschutz-Gate über Squid RESPMOD/QUIC, Controlbar-Detailanzeige blockierter URLs), 4.6.6 (WebSocket-/WebTransport-Handshake-Fix) sowie 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten.");
        expect(wrapper!.text()).not.toContain("eBlockerOS 4.6.8: Die Controlbar");
        const highlights = wrapper!.findAll('.settings-highlight-list li');
        expect(highlights).toHaveLength(3);
        expect(highlights.map((item) => item.find('strong').text())).toEqual(["Lokale DNS-Zonen mit zonenbezogener Weiterleitung:", "Abhängigkeitsupdates (Dependabot #52 und #53):", "CoreDNS 0.9-10, Verifiziertes und keine weiteren Änderungen:"]);
        const highlightText = highlights.map((item) => item.text()).join('\n');
        expect(highlightText).toContain("Der neue Tab „Lokale DNS-Zonen“ der DNS-Firewall verwaltet");
        expect(highlightText).toContain("CoreDNS 0.9-10 ergänzt das Plugin localzones");
        expect(highlightText).toContain("plattformkonsistent HTTP 401 error.token.invalidContext");
        expect(highlightText).toContain("Inline-Test für 13 Record-Typen");
        expect(highlightText).toContain("DHCP-Router erst nach Bestätigung");
        expect(highlightText).toContain("Zonenanzeige ohne trailing dot");
        expect(highlightText).toContain("Abhängigkeitsupdates (Dependabot #52 und #53)");
        expect(highlightText).toContain("Maven Wrapper und org.tukaani:xz von 1.12 auf 1.13");
        expect(highlightText).toContain("github.com/andybalholm/brotli von 1.0.6 auf 1.2.7");
        expect(highlightText).toContain("CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3");
        expect(highlightText).toContain("Go 109/109");
        expect(highlightText).toContain("JUnit 5 3016 icapserver-Tests (7 übersprungen) + 86 certificate-validator");
        expect(highlightText).toContain("Vitest 608/608 in 48 Dateien");
        expect(highlightText).toContain("VM106-Live mit Dev-Build Backend/API/DNS 11/12");
        expect(highlightText).toContain("UI-Live 21/21");
        expect(highlightText).toContain("E2E über UI-Regel 8/8");
        expect(highlightText).toContain("Rollback auf 4.6.8 10/10");
        expect(highlightText).toContain("includeKeys=true verliert durch den vorbestehenden SSL-Context-Rebind die HTTP-Antwort");
        expect(highlightText).toContain("includeKeys=false liefert HTTP 200");
        expect(highlightText).toContain("UsersBackupProvider/importDevices-Seiteneffekte");
        expect(highlightText).toContain("Squid/-common bleibt 7.8-1+eblocker4");
        expect(highlightText).toContain("network-tools 2.4.5");
        expect(highlightText).toContain("29 Backports sind unverändert");
        expect(highlightText).toContain("Für 4.6.9 werden keine neuen VM-/RPi-Images gebaut");
        expect(highlightText).toContain("4.6.4 bleibt letztes VM-Image, 4.6.8 letztes RPi-Image");
        expect(highlightText).toContain("Alle 4.6.8-Inhalte");
        expect(highlightText).toContain("4.6.7 (Downloadschutz-Gate über Squid RESPMOD/QUIC, Controlbar-Detailanzeige blockierter URLs), 4.6.6 (WebSocket-/WebTransport-Handshake-Fix) sowie 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten");
        expect(highlightText).not.toContain('<strong>');
        expect(wrapper!.find('.settings-highlight-list').text()).not.toContain('<strong>');
        expect(highlights.every((item) => item.html().includes('<strong>'))).toBe(true);
        const link = wrapper!.get('.settings-orange-link');
        expect(link.text()).toBe('Release Notes');
        expect(link.attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.9');
        expect(link.attributes('href')).not.toContain('v4.6.8');
        await findButton(wrapper!, 'OK').trigger('click');
        await settleSettings();
        expect(wrapper!.text()).toContain('Geräte');
        expect(wrapper!.text()).toContain('Neu in eBlockerOS 4.6.9');
        expect(wrapper!.text()).not.toContain('Neu in eBlockerOS 4.6.8');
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
