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
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe("eBlockerOS Release 4.6.11");
        expect(wrapper!.find('.settings-toolbar-title').text()).not.toContain('4.6.10');
        expect(wrapper!.find('.settings-wizard-title').text()).toBe('eBlockerOS Release 4.6.11');
        expect(wrapper!.text()).toContain("eBlockerOS 4.6.11: Developer Mode for the eBlocker. Activation runs online against the new license service on the APT host (container eblocker-license-server, standard license FAMLFT with features WOL,BAS,PRO,FAM), which shows a rotating 8-character developer key (HMAC-SHA256 over the current and previous 60-second time step on a bcrypt-protected, rate-limited admin page with HttpOnly/Secure/SameSite=Strict session cookie and no external assets) and issues an Ed25519-signed, device-bound activation token without expiry after entering the key in the settings app (Developer Mode card on the License page, POST /license/api/v1/developer/activate, GET /license/healthz). The token is verified offline with the embedded Ed25519 public key and the device UUID and stored as activation.json (0600 in a 0700 directory) under /opt/eblocker-icap/developer; it survives reboots and package updates, and deactivation, an invalid token or a factory reset tear down all privileged state (SSH off, root locked, debug drop-ins removed). There is no device registry, heartbeat, statistics or server-side deactivation. The new Developer settings page provides the tabs Access, Logs & Debug, Services, Certificates and Tools with root password, SSH toggle/status, authorized SSH keys, live logs (allowlisted sources, 50-500 lines) and debug switches (Squid, Unbound, ICAP log4j2, TLS forwarder, QUIC proxy), allowlisted service restarts, eBlocker CA details/download/regenerate/cache clear as well as ping, traceroute, DNS queries and system status, and the browser web console is a fixed 100x30 PTY running /bin/login over a Jetty WebSocket with a one-time 30-second ticket and a 15-minute idle timeout. Privileged actions use strict allowlisted developer_* helper scripts via script_wrapper; icapserver.service only adds /etc/ssh, /etc/unbound and /etc/systemd/system to ReadWritePaths, and chpasswd/passwd -l root run in transient systemd-run units outside the sandbox. The license admin page is reachable externally at https://apt-eblocker.clawsucht.eu/license/ like the APT updates (GET /license/ redirects with 302 to /license/admin), while LAN IP URLs (https://10.0.17.138/license/admin) are internal test/diagnostic fallbacks only; where OPNsense does not resolve or hairpin the domain internally, a temporary /etc/hosts entry (10.0.17.138 apt-eblocker.clawsucht.eu) is used for internal tests and restored afterwards. All 4.6.10 contents (security hardening with ICAP loopback, systemd profiles, Squid reload/header hiding and sysctl, OpenSSH 10.7p2 backport, DNS over TCP/53 for clients, CoreDNS 0.9-12) as well as 4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included.");
        expect(wrapper!.text()).not.toContain("eBlockerOS 4.6.10: security hardening across the local eBlocker services");
        expect(wrapper!.text()).toContain("Developer Mode for the eBlocker");
        expect(wrapper!.text()).toContain("container eblocker-license-server");
        expect(wrapper!.text()).toContain("standard license FAMLFT with features WOL,BAS,PRO,FAM");
        expect(wrapper!.text()).toContain("rotating 8-character developer key");
        expect(wrapper!.text()).toContain("HMAC-SHA256 over the current and previous 60-second time step");
        expect(wrapper!.text()).toContain("HttpOnly/Secure/SameSite=Strict session cookie");
        expect(wrapper!.text()).toContain("Ed25519-signed, device-bound activation token without expiry");
        expect(wrapper!.text()).toContain("POST /license/api/v1/developer/activate");
        expect(wrapper!.text()).toContain("GET /license/healthz");
        expect(wrapper!.text()).toContain("activation.json (0600 in a 0700 directory)");
        expect(wrapper!.text()).toContain("under /opt/eblocker-icap/developer");
        expect(wrapper!.text()).toContain("no device registry, heartbeat, statistics or server-side deactivation");
        expect(wrapper!.text()).toContain("tabs Access, Logs & Debug, Services, Certificates and Tools");
        expect(wrapper!.text()).toContain("fixed 100x30 PTY running /bin/login over a Jetty WebSocket");
        expect(wrapper!.text()).toContain("one-time 30-second ticket");
        expect(wrapper!.text()).toContain("15-minute idle timeout");
        expect(wrapper!.text()).toContain("strict allowlisted developer_* helper scripts via script_wrapper");
        expect(wrapper!.text()).toContain("https://apt-eblocker.clawsucht.eu/license/");
        expect(wrapper!.text()).toContain("302 to /license/admin");
        expect(wrapper!.text()).toContain("temporary /etc/hosts entry (10.0.17.138 apt-eblocker.clawsucht.eu)");
        expect(wrapper!.text()).toContain("All 4.6.10 contents");
        expect(wrapper!.text()).toContain("CoreDNS 0.9-12");
        const highlights = wrapper!.findAll('.settings-highlight-list li');
        expect(highlights).toHaveLength(3);
        expect(highlights.map((item) => item.find('strong').text())).toEqual(["Developer Mode: activation against the license service with rotating key and Ed25519 token:", "Developer settings page and browser web console:", "License admin under apt-eblocker.clawsucht.eu/license/, verification and no new images:"]);
        const highlightText = highlights.map((item) => item.text()).join('\n');
        expect(highlightText).toContain("Developer Mode: activation against the license service with rotating key and Ed25519 token");
        expect(highlightText).toContain("tools/license-server");
        expect(highlightText).toContain("standard license FAMLFT");
        expect(highlightText).toContain("rotating 8-character developer key");
        expect(highlightText).toContain("ABCDEFGHJKLMNPQRSTUVWXYZ23456789");
        expect(highlightText).toContain("bcrypt-protected, rate-limited admin page");
        expect(highlightText).toContain("Ed25519-signed, device-bound activation token without expiry");
        expect(highlightText).toContain("activation.json (0600 in a 0700 directory)");
        expect(highlightText).toContain("No device registry, heartbeat, statistics or server-side deactivation exists");
        expect(highlightText).toContain("fail-closed DOCKER-USER rules allowing TCP 18091 only from ShieldPM 10.0.17.138");
        expect(highlightText).toContain("Developer settings page and browser web console");
        expect(highlightText).toContain("tabs for Access (Zugang), Logs & Debug, Services, Certificates and Tools");
        expect(highlightText).toContain("fixed 100x30 PTY running /bin/login over a Jetty WebSocket");
        expect(highlightText).toContain("one-time 30-second ticket bound to the admin session");
        expect(highlightText).toContain("closing the page terminates the PTY");
        expect(highlightText).toContain("NoNewPrivileges=false");
        expect(highlightText).toContain("All /api/adminconsole/developer/* routes except status and activate return 403 while inactive");
        expect(highlightText).toContain("License admin under apt-eblocker.clawsucht.eu/license/, verification and no new images");
        expect(highlightText).toContain("canonical external access is https://apt-eblocker.clawsucht.eu/license/ like the APT updates");
        expect(highlightText).toContain("redirects with 302 to /license/admin");
        expect(highlightText).toContain("internal test/diagnostic fallbacks only");
        expect(highlightText).toContain("temporary /etc/hosts entry (10.0.17.138 apt-eblocker.clawsucht.eu)");
        expect(highlightText).toContain("Maven 3172 icapserver tests (7 skipped) + 86 certificate-validator");
        expect(highlightText).toContain("Vitest 695/695 in 52 files");
        expect(highlightText).toContain("No new 4.6.11 VM/RPi images are built");
        expect(highlightText).toContain("the latest VM image remains 4.6.4 and the latest RPi image remains 4.6.8");
        expect(highlightText).toContain("OpenSSL (announced for 2026-01-26), sudo/glibc/polkit");
        expect(highlightText).toContain("CI timing flake tests/ci/test-squid-boot-race.sh");
        expect(highlightText).toContain("F2 backup import includeKeys=true SSL-context rebind and F3 UsersBackupProvider/importDevices side effects");
        expect(highlightText).toContain("All 4.6.10 contents");
        expect(highlightText).toContain("4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included");
        expect(highlightText).not.toContain('<strong>');
        expect(highlights.every((item) => item.html().includes('<strong>'))).toBe(true);
        expect(wrapper!.find('.settings-wizard-panel').text()).toContain('All technical changes can be found in the Release Notes');
        const link = wrapper!.get('.settings-orange-link');
        expect(link.text()).toBe('Release Notes');
        expect(link.attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.11');
        expect(link.attributes('href')).not.toContain('v4.6.10');
        expect(link.attributes('target')).toBe('_blank');
        expect(link.attributes('rel')).toBe('noopener noreferrer');
        await findButton(wrapper!, 'OK').trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/devices/list');
        expect(wrapper!.text()).toContain('Devices');
        expect(wrapper!.text()).toContain("New in eBlockerOS 4.6.11");
        expect(wrapper!.text()).not.toContain("New in eBlockerOS 4.6.10");
        expect(wrapper!.text()).not.toContain("New in eBlockerOS 4.6.9");
    });
    it("shows the German 4.6.11 splash screen content and GitHub release link", async () => {
        await start({ splash: true, localeLanguage: 'de' });
        expect(window.location.hash).toBe('#!/');
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe("Neues eBlockerOS Release 4.6.11");
        expect(wrapper!.find('.settings-toolbar-title').text()).not.toContain('4.6.10');
        expect(wrapper!.find('.settings-wizard-title').text()).toBe('eBlockerOS Release 4.6.11');
        expect(wrapper!.text()).toContain("eBlockerOS 4.6.11: Developer Mode (Entwicklermodus) für den eBlocker. Die Aktivierung erfolgt online gegen den neuen Lizenzdienst auf dem APT-Host (Container eblocker-license-server, Standardlizenz FAMLFT mit den Features WOL,BAS,PRO,FAM), der den rotierenden 8-stelligen Developer-Schlüssel (HMAC-SHA256 über den aktuellen und vorherigen 60-Sekunden-Zeitschritt auf einer bcrypt-geschützten, ratenbegrenzten Admin-Seite mit HttpOnly/Secure/SameSite=Strict-Session-Cookie und ohne externe Assets) anzeigt und nach Eingabe des Schlüssels in der Settings-App (Developer-Mode-Karte auf der Lizenzseite, POST /license/api/v1/developer/activate, GET /license/healthz) ein Ed25519-signiertes, an die Geräte-ID gebundenes Aktivierungstoken ohne Ablaufdatum ausstellt. Das Token wird offline mit dem eingebetteten öffentlichen Ed25519-Schlüssel und der Geräte-UUID geprüft und als activation.json (0600 in einem 0700-Verzeichnis) unter /opt/eblocker-icap/developer gespeichert; es überlebt Reboots und Paket-Updates, und Deaktivieren, ein ungültiges Token oder ein Factory-Reset entfernen sämtlichen privilegierten Zustand (SSH aus, Root gesperrt, Debug-Drop-ins entfernt). Es gibt kein Geräte-Register, keine Heartbeats, keine Statistiken und keine serverseitige Deaktivierung. Die neue Developer-Seite bietet die Tabs Zugriff (Zugang), Protokolle & Debug (Logs/Debug), Dienste (Services), Zertifikate und Werkzeuge (Tools) mit Root-Passwort, SSH-Schalter/Status, autorisierten SSH-Schlüsseln, Live-Logs (erlaubte Quellen, 50-500 Zeilen) und Debug-Schaltern (Squid, Unbound, ICAP log4j2, TLS-Forwarder, QUIC-Proxy), Neustart erlaubter Dienste, eBlocker-CA-Details/Download/Regenerieren/Cache leeren sowie Ping, Traceroute, DNS-Abfragen und Systemstatus, und die Browser-Webkonsole ist ein festes 100x30-PTY für /bin/login über einen Jetty-WebSocket mit einmaligem 30-Sekunden-Ticket und 15 Minuten Idle-Timeout. Privilegierte Aktionen nutzen streng erlaubte developer_*-Helfer-Skripte via script_wrapper; icapserver.service erweitert ReadWritePaths nur um /etc/ssh, /etc/unbound und /etc/systemd/system, und chpasswd/passwd -l root laufen in transienten systemd-run-Einheiten außerhalb der Sandbox. Die Lizenz-Admin-Seite ist extern wie die APT-Updates unter https://apt-eblocker.clawsucht.eu/license/ erreichbar (GET /license/ leitet mit 302 auf /license/admin um), während LAN-IP-URLs (https://10.0.17.138/license/admin) nur interne Test-/Diagnose-Fallbacks sind; wo OPNsense die Domain intern nicht auflöst oder kein Hairpinning erlaubt, wird für interne Tests ein temporärer /etc/hosts-Eintrag (10.0.17.138 apt-eblocker.clawsucht.eu) gesetzt und danach wieder entfernt. Alle 4.6.10-Inhalte (Sicherheits-Härtung mit ICAP-Loopback, systemd-Profilen, Squid-Reload/Header-Hiding und sysctl, OpenSSH 10.7p2 Backport, DNS über TCP/53 für Clients, CoreDNS 0.9-12) sowie 4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten.");
        expect(wrapper!.text()).not.toContain("eBlockerOS 4.6.10: Sicherheits-Härtung der lokalen eBlocker-Dienste");
        expect(wrapper!.text()).toContain("Developer Mode (Entwicklermodus) für den eBlocker");
        expect(wrapper!.text()).toContain("Container eblocker-license-server");
        expect(wrapper!.text()).toContain("Standardlizenz FAMLFT mit den Features WOL,BAS,PRO,FAM");
        expect(wrapper!.text()).toContain("rotierenden 8-stelligen Developer-Schlüssel");
        expect(wrapper!.text()).toContain("HMAC-SHA256 über den aktuellen und vorherigen 60-Sekunden-Zeitschritt");
        expect(wrapper!.text()).toContain("HttpOnly/Secure/SameSite=Strict-Session-Cookie");
        expect(wrapper!.text()).toContain("Ed25519-signiertes, an die Geräte-ID gebundenes Aktivierungstoken ohne Ablaufdatum");
        expect(wrapper!.text()).toContain("POST /license/api/v1/developer/activate");
        expect(wrapper!.text()).toContain("GET /license/healthz");
        expect(wrapper!.text()).toContain("activation.json (0600 in einem 0700-Verzeichnis)");
        expect(wrapper!.text()).toContain("unter /opt/eblocker-icap/developer");
        expect(wrapper!.text()).toContain("kein Geräte-Register, keine Heartbeats, keine Statistiken und keine serverseitige Deaktivierung");
        expect(wrapper!.text()).toContain("Tabs Zugriff (Zugang), Protokolle & Debug (Logs/Debug), Dienste (Services), Zertifikate und Werkzeuge (Tools)");
        expect(wrapper!.text()).toContain("festes 100x30-PTY für /bin/login über einen Jetty-WebSocket");
        expect(wrapper!.text()).toContain("einmaligem 30-Sekunden-Ticket");
        expect(wrapper!.text()).toContain("15 Minuten Idle-Timeout");
        expect(wrapper!.text()).toContain("streng erlaubte developer_*-Helfer-Skripte via script_wrapper");
        expect(wrapper!.text()).toContain("https://apt-eblocker.clawsucht.eu/license/");
        expect(wrapper!.text()).toContain("302 auf /license/admin um");
        expect(wrapper!.text()).toContain("temporärer /etc/hosts-Eintrag (10.0.17.138 apt-eblocker.clawsucht.eu)");
        expect(wrapper!.text()).toContain("Alle 4.6.10-Inhalte");
        expect(wrapper!.text()).toContain("CoreDNS 0.9-12");
        const highlights = wrapper!.findAll('.settings-highlight-list li');
        expect(highlights).toHaveLength(3);
        expect(highlights.map((item) => item.find('strong').text())).toEqual(["Developer Mode: Aktivierung gegen den Lizenzdienst mit rotierendem Schlüssel und Ed25519-Token:", "Developer-Seite und Browser-Webkonsole:", "Lizenz-Admin unter apt-eblocker.clawsucht.eu/license/, Verifiziertes und keine neuen Images:"]);
        const highlightText = highlights.map((item) => item.text()).join('\n');
        expect(highlightText).toContain("Developer Mode: Aktivierung gegen den Lizenzdienst mit rotierendem Schlüssel und Ed25519-Token");
        expect(highlightText).toContain("tools/license-server");
        expect(highlightText).toContain("Standardlizenz FAMLFT");
        expect(highlightText).toContain("rotierenden 8-stelligen Developer-Schlüssel");
        expect(highlightText).toContain("ABCDEFGHJKLMNPQRSTUVWXYZ23456789");
        expect(highlightText).toContain("bcrypt-geschützten, ratenbegrenzten Admin-Seite");
        expect(highlightText).toContain("Ed25519-signiertes, an die Geräte-ID gebundenes Aktivierungstoken ohne Ablaufdatum");
        expect(highlightText).toContain("activation.json (0600 in einem 0700-Verzeichnis)");
        expect(highlightText).toContain("Es gibt kein Geräte-Register, keine Heartbeats, keine Statistiken und keine serverseitige Deaktivierung");
        expect(highlightText).toContain("fail-closed DOCKER-USER-Regeln, die TCP 18091 nur von ShieldPM 10.0.17.138 erlauben");
        expect(highlightText).toContain("Developer-Seite und Browser-Webkonsole");
        expect(highlightText).toContain("Tabs für Zugriff (Zugang), Protokolle & Debug (Logs/Debug), Dienste (Services), Zertifikate und Werkzeuge (Tools inkl. DNS- und System-Werkzeuge)");
        expect(highlightText).toContain("festes 100x30-PTY für /bin/login über einen Jetty-WebSocket");
        expect(highlightText).toContain("einmaligem, an die Admin-Session gebundenem 30-Sekunden-Ticket");
        expect(highlightText).toContain("Schließen der Seite beendet das PTY");
        expect(highlightText).toContain("NoNewPrivileges=false");
        expect(highlightText).toContain("Alle /api/adminconsole/developer/*-Routen außer status und activate liefern 403, solange Developer Mode inaktiv ist");
        expect(highlightText).toContain("Lizenz-Admin unter apt-eblocker.clawsucht.eu/license/, Verifiziertes und keine neuen Images");
        expect(highlightText).toContain("kanonischer externer Zugriff ist https://apt-eblocker.clawsucht.eu/license/ wie die APT-Updates");
        expect(highlightText).toContain("302 auf /license/admin um");
        expect(highlightText).toContain("nur interne Test-/Diagnose-Fallbacks");
        expect(highlightText).toContain("temporären /etc/hosts-Eintrag (10.0.17.138 apt-eblocker.clawsucht.eu)");
        expect(highlightText).toContain("Maven 3172 icapserver-Tests (7 übersprungen) + 86 certificate-validator");
        expect(highlightText).toContain("Vitest 695/695 in 52 Dateien");
        expect(highlightText).toContain("Für 4.6.11 werden keine neuen VM-/RPi-Images gebaut");
        expect(highlightText).toContain("letztes VM-Image bleibt 4.6.4, letztes RPi-Image bleibt 4.6.8");
        expect(highlightText).toContain("OpenSSL (angekündigt für 2026-01-26), sudo/glibc/polkit");
        expect(highlightText).toContain("CI-Timing-Flake tests/ci/test-squid-boot-race.sh");
        expect(highlightText).toContain("F2-Backup-Import includeKeys=true/SSL-Context-Rebind und F3 UsersBackupProvider/importDevices-Seiteneffekte");
        expect(highlightText).toContain("Alle 4.6.10-Inhalte");
        expect(highlightText).toContain("4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten");
        expect(highlightText).not.toContain('<strong>');
        expect(highlights.every((item) => item.html().includes('<strong>'))).toBe(true);
        expect(wrapper!.find('.settings-wizard-panel').text()).toContain('Alle technischen Änderungen findest du in den Release Notes');
        const link = wrapper!.get('.settings-orange-link');
        expect(link.text()).toBe('Release Notes');
        expect(link.attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.11');
        expect(link.attributes('href')).not.toContain('v4.6.10');
        expect(link.attributes('target')).toBe('_blank');
        expect(link.attributes('rel')).toBe('noopener noreferrer');
        await findButton(wrapper!, 'OK').trigger('click');
        await settleSettings();
        expect(wrapper!.text()).toContain('Geräte');
        expect(wrapper!.text()).toContain("Neu in eBlockerOS 4.6.11");
        expect(wrapper!.text()).not.toContain("Neu in eBlockerOS 4.6.10");
        expect(wrapper!.text()).not.toContain("Neu in eBlockerOS 4.6.9");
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
