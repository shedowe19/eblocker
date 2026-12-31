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
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe("eBlockerOS Release 4.6.12");
        expect(wrapper!.find('.settings-toolbar-title').text()).not.toContain('4.6.11');
        expect(wrapper!.find('.settings-wizard-title').text()).toBe("eBlockerOS Release 4.6.12");
        expect(wrapper!.text()).toContain("eBlockerOS 4.6.12: boot-time root/SSH lockdown guard for Developer Mode. On every boot the new eblocker-developer-guard.service (Type=oneshot, DefaultDependencies=no, After=local-fs.target systemd-remount-fs.service, Before=sysinit.target ssh.service ssh.socket, WantedBy=sysinit.target) runs /opt/eblocker-icap/scripts/developer_boot_guard as root outside the icapserver sandbox and before SSH can start, independent of the Java process and network. It verifies /opt/eblocker-icap/developer/activation.json offline with the packaged root-owned /opt/eblocker-icap/scripts/developer-signing-public.pem and the deviceId from /opt/eblocker-icap/registration/registration.properties using the same rules as DeveloperTokenVerifier (raw base64url eb1.[payload].[signature], v=1, kid=1, non-empty jti, 64-byte Ed25519 signature via openssl pkeyutl -verify -rawin, device id match). Missing, unreadable, malformed or invalid activation state, a missing device id or public key, a bad signature, an unknown kid or missing python3/openssl fail closed into lockdown. When not validly activated, the guard removes the root password hash entirely by setting the root field in /etc/shadow and /etc/shadow- to ! via the new developer_shadow_lock helper (atomic rewrite, owner and mode preserved), removes /root/.ssh/authorized_keys* as well as the developer SSH drop-in and /etc/ssh/eblocker-developer/authorized_keys*, disables and stops ssh.service and ssh.socket (systemctl disable --now) and removes their enable links; when validly activated it leaves root and SSH unchanged. developer_root_lock now uses developer_shadow_lock as well, so deactivation and factory reset also remove the hash. Known limit: the guard runs at boot time and on manual unit start; a runtime systemctl start ssh as root while inactive is corrected at the next boot. All 4.6.11 contents (Developer Mode and license service PR #58 with tools/license-server, rotating 8-character developer key and Ed25519 device-bound activation token without expiry; Developer page, web console and default SSH lockdown; license-domain follow-up PR #60 with canonical https://apt-eblocker.clawsucht.eu/license/, GET /license/ redirecting with 302 to /license/admin and LAN fallback only) as well as 4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included.");
        expect(wrapper!.text()).not.toContain("eBlockerOS 4.6.11: Developer Mode for the eBlocker");
        expect(wrapper!.text()).toContain("boot-time root/SSH lockdown guard for Developer Mode");
        expect(wrapper!.text()).toContain("eblocker-developer-guard.service");
        expect(wrapper!.text()).toContain("Type=oneshot, DefaultDependencies=no");
        expect(wrapper!.text()).toContain("Before=sysinit.target ssh.service ssh.socket");
        expect(wrapper!.text()).toContain("developer_boot_guard");
        expect(wrapper!.text()).toContain("outside the icapserver sandbox");
        expect(wrapper!.text()).toContain("developer-signing-public.pem");
        expect(wrapper!.text()).toContain("registration.properties");
        expect(wrapper!.text()).toContain("eb1.[payload].[signature]");
        expect(wrapper!.text()).toContain("v=1, kid=1, non-empty jti");
        expect(wrapper!.text()).toContain("64-byte Ed25519 signature via openssl pkeyutl -verify -rawin");
        expect(wrapper!.text()).toContain("fail closed into lockdown");
        expect(wrapper!.text()).toContain("developer_shadow_lock");
        expect(wrapper!.text()).toContain("/etc/shadow and /etc/shadow- to !");
        expect(wrapper!.text()).toContain("atomic rewrite, owner and mode preserved");
        expect(wrapper!.text()).toContain("/root/.ssh/authorized_keys*");
        expect(wrapper!.text()).toContain("developer SSH drop-in and /etc/ssh/eblocker-developer/authorized_keys*");
        expect(wrapper!.text()).toContain("systemctl disable --now");
        expect(wrapper!.text()).toContain("leaves root and SSH unchanged");
        expect(wrapper!.text()).toContain("deactivation and factory reset also remove the hash");
        expect(wrapper!.text()).toContain("runtime systemctl start ssh as root while inactive is corrected at the next boot");
        expect(wrapper!.text()).toContain("All 4.6.11 contents");
        expect(wrapper!.text()).toContain("https://apt-eblocker.clawsucht.eu/license/");
        expect(wrapper!.text()).toContain("302 to /license/admin");
        expect(wrapper!.text()).toContain("4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included");
        const highlights = wrapper!.findAll('.settings-highlight-list li');
        expect(highlights).toHaveLength(3);
        expect(highlights.map((item) => item.find('strong').text())).toEqual(["Boot-time guard: offline verification and fail-closed root/SSH lockdown:", "Live verification on VM106: 33/33 PASS and exact rollback to 4.6.11:", "All 4.6.11 contents retained, verification and no new 4.6.12 images:"]);
        const highlightText = highlights.map((item) => item.text()).join('\n');
        expect(highlightText).toContain("Boot-time guard: offline verification and fail-closed root/SSH lockdown");
        expect(highlightText).toContain("eblocker-developer-guard.service is packaged in eblocker-icapserver");
        expect(highlightText).toContain("enabled by the eblocker-icapserver and eblocker-baseconfig postinst");
        expect(highlightText).toContain("Fail-closed cases");
        expect(highlightText).toContain("bash wrapper still locks down if python3/openssl are missing");
        expect(highlightText).toContain("/etc/shadow and /etc/shadow- to !");
        expect(highlightText).toContain("developer_root_lock was switched to developer_shadow_lock");
        expect(highlightText).toContain("DeveloperPrivilegedService.teardown()");
        expect(highlightText).toContain("Live verification on VM106: 33/33 PASS and exact rollback to 4.6.11");
        expect(highlightText).toContain("4.6.11~dev20261231");
        expect(highlightText).toContain("PR #62, merge 750bec2c, feature commit 3548c364");
        expect(highlightText).toContain("install/reboot 11/11");
        expect(highlightText).toContain("activation-missing -> lockdown enforced");
        expect(highlightText).toContain("default inactive posture and tamper 6/6");
        expect(highlightText).toContain("both shadow root fields !");
        expect(highlightText).toContain("fail-closed 4/4");
        expect(highlightText).toContain("active positive and deactivation 7/7");
        expect(highlightText).toContain("rollback 5/5");
        expect(highlightText).toContain("counts 16/18/8/19/14/7");
        expect(highlightText).toContain("0 App/Journal ERROR");
        expect(highlightText).toContain("No product defects found");
        expect(highlightText).toContain("All 4.6.11 contents retained, verification and no new 4.6.12 images");
        expect(highlightText).toContain("Developer Mode and license service (PR #58, merge 2fbe6af4");
        expect(highlightText).toContain("license-domain follow-up (PR #60, merge 3fd859b0");
        expect(highlightText).toContain("https://apt-eblocker.clawsucht.eu/license/");
        expect(highlightText).toContain("GET /license/ redirects with 302 to /license/admin");
        expect(highlightText).toContain("Maven 3176 icapserver tests (0 failures/errors, 7 skipped)");
        expect(highlightText).toContain("DeveloperBootGuardPackagingTest (4 tests)");
        expect(highlightText).toContain("86 certificate-validator tests + baseconfig 0");
        expect(highlightText).toContain("Go license-server go test ./... and go vet ./... 129 PASS lines");
        expect(highlightText).toContain("Vitest 695/695 in 52 files");
        expect(highlightText).toContain("No new 4.6.12 VM/RPi images are built");
        expect(highlightText).toContain("the latest VM image remains 4.6.4 and the latest RPi image remains 4.6.8");
        expect(highlightText).toContain("OpenSSL (announced for 2026-01-26), sudo/glibc/polkit");
        expect(highlightText).toContain("CI timing flake tests/ci/test-squid-boot-race.sh");
        expect(highlightText).toContain("F2 backup import includeKeys=true SSL-context rebind and F3 UsersBackupProvider/importDevices side effects");
        expect(highlightText).toContain("All 4.6.11 contents");
        expect(highlightText).toContain("4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included");
        expect(highlightText).not.toContain('Developer Mode: activation against the license service with rotating key and Ed25519 token');
        expect(highlightText).not.toContain('<strong>');
        expect(highlights.every((item) => item.html().includes('<strong>'))).toBe(true);
        expect(wrapper!.find('.settings-wizard-panel').text()).toContain("All technical changes can be found in the Release Notes");
        const link = wrapper!.get('.settings-orange-link');
        expect(link.text()).toBe('Release Notes');
        expect(link.attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.12');
        expect(link.attributes('href')).not.toContain('v4.6.11');
        expect(link.attributes('href')).not.toContain('v4.6.10');
        expect(link.attributes('target')).toBe('_blank');
        expect(link.attributes('rel')).toBe('noopener noreferrer');
        await findButton(wrapper!, 'OK').trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/devices/list');
        expect(wrapper!.text()).toContain("Devices");
        expect(wrapper!.text()).toContain("New in eBlockerOS 4.6.12");
        expect(wrapper!.text()).not.toContain("New in eBlockerOS 4.6.11");
        expect(wrapper!.text()).not.toContain("New in eBlockerOS 4.6.10");
        expect(wrapper!.text()).not.toContain("Neu in eBlockerOS 4.6.10");
    });
    it("shows the German 4.6.12 splash screen content and GitHub release link", async () => {
        await start({ splash: true, localeLanguage: 'de' });
        expect(window.location.hash).toBe('#!/');
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe("Neues eBlockerOS Release 4.6.12");
        expect(wrapper!.find('.settings-toolbar-title').text()).not.toContain('4.6.11');
        expect(wrapper!.find('.settings-wizard-title').text()).toBe("eBlockerOS Release 4.6.12");
        expect(wrapper!.text()).toContain("eBlockerOS 4.6.12: Boot-Zeit-Schutz (Guard) für Root/SSH im Developer Mode. Bei jedem Boot führt der neue eblocker-developer-guard.service (Type=oneshot, DefaultDependencies=no, After=local-fs.target systemd-remount-fs.service, Before=sysinit.target ssh.service ssh.socket, WantedBy=sysinit.target) /opt/eblocker-icap/scripts/developer_boot_guard als Root außerhalb der icapserver-Sandbox und vor dem SSH-Start aus, unabhängig vom Java-Prozess und Netzwerk. Er prüft /opt/eblocker-icap/developer/activation.json offline mit dem mitgelieferten, root-eigenen /opt/eblocker-icap/scripts/developer-signing-public.pem und der deviceId aus /opt/eblocker-icap/registration/registration.properties nach denselben Regeln wie DeveloperTokenVerifier (rohes base64url eb1.[payload].[signature], v=1, kid=1, nicht-leere jti, 64-Byte-Ed25519-Signatur via openssl pkeyutl -verify -rawin, Geräte-ID-Übereinstimmung). Fehlender, unlesbarer, fehlerhafter oder ungültiger Aktivierungszustand, fehlende Geräte-ID oder fehlender Public Key, ungültige Signatur, unbekannte kid oder fehlendes python3/openssl führen fail-closed in den Lockdown. Ohne gültige Aktivierung entfernt der Guard den Root-Passwort-Hash vollständig, indem er das Root-Feld in /etc/shadow und /etc/shadow- über den neuen Helfer developer_shadow_lock atomar auf ! setzt (Besitzer und Rechte bleiben erhalten), entfernt /root/.ssh/authorized_keys*, das Developer-SSH-Drop-in und /etc/ssh/eblocker-developer/authorized_keys*, deaktiviert und stoppt ssh.service und ssh.socket (systemctl disable --now) und entfernt deren Enable-Links; bei gültiger Aktivierung bleiben Root und SSH unverändert. developer_root_lock nutzt jetzt ebenfalls developer_shadow_lock, sodass auch Deaktivierung und Factory-Reset den Hash entfernen. Bekannte Grenze: Der Guard läuft zum Bootzeitpunkt und bei manuellem Unit-Start; ein systemctl start ssh als Root im laufenden Betrieb bei inaktivem Developer Mode wird erst beim nächsten Boot korrigiert. Alle 4.6.11-Inhalte (Developer Mode und Lizenzdienst PR #58 mit tools/license-server, rotierendem 8-stelligem Developer-Schlüssel und Ed25519-gerätegebundenem Aktivierungstoken ohne Ablaufdatum; Developer-Seite, Webkonsole und Standard-SSH-Lockdown; Lizenz-Domain-Follow-up PR #60 mit kanonischem https://apt-eblocker.clawsucht.eu/license/, GET /license/ mit 302 auf /license/admin und LAN-Fallback nur für interne Tests) sowie 4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten.");
        expect(wrapper!.text()).not.toContain("eBlockerOS 4.6.11: Developer Mode (Entwicklermodus) für den eBlocker");
        expect(wrapper!.text()).toContain("Boot-Zeit-Schutz (Guard) für Root/SSH im Developer Mode");
        expect(wrapper!.text()).toContain("eblocker-developer-guard.service");
        expect(wrapper!.text()).toContain("Type=oneshot, DefaultDependencies=no");
        expect(wrapper!.text()).toContain("Before=sysinit.target ssh.service ssh.socket");
        expect(wrapper!.text()).toContain("developer_boot_guard");
        expect(wrapper!.text()).toContain("außerhalb der icapserver-Sandbox");
        expect(wrapper!.text()).toContain("developer-signing-public.pem");
        expect(wrapper!.text()).toContain("registration.properties");
        expect(wrapper!.text()).toContain("eb1.[payload].[signature]");
        expect(wrapper!.text()).toContain("v=1, kid=1, nicht-leere jti");
        expect(wrapper!.text()).toContain("64-Byte-Ed25519-Signatur via openssl pkeyutl -verify -rawin");
        expect(wrapper!.text()).toContain("fail-closed");
        expect(wrapper!.text()).toContain("developer_shadow_lock");
        expect(wrapper!.text()).toContain("/etc/shadow und /etc/shadow-");
        expect(wrapper!.text()).toContain("atomar auf ! setzt (Besitzer und Rechte bleiben erhalten)");
        expect(wrapper!.text()).toContain("/root/.ssh/authorized_keys*");
        expect(wrapper!.text()).toContain("Developer-SSH-Drop-in und /etc/ssh/eblocker-developer/authorized_keys*");
        expect(wrapper!.text()).toContain("systemctl disable --now");
        expect(wrapper!.text()).toContain("bleiben Root und SSH unverändert");
        expect(wrapper!.text()).toContain("Deaktivierung und Factory-Reset den Hash entfernen");
        expect(wrapper!.text()).toContain("systemctl start ssh als Root im laufenden Betrieb bei inaktivem Developer Mode wird erst beim nächsten Boot korrigiert");
        expect(wrapper!.text()).toContain("Alle 4.6.11-Inhalte");
        expect(wrapper!.text()).toContain("https://apt-eblocker.clawsucht.eu/license/");
        expect(wrapper!.text()).toContain("302 auf /license/admin");
        expect(wrapper!.text()).toContain("4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten");
        const highlights = wrapper!.findAll('.settings-highlight-list li');
        expect(highlights).toHaveLength(3);
        expect(highlights.map((item) => item.find('strong').text())).toEqual(["Boot-Zeit-Guard: Offline-Prüfung und fail-closed Root/SSH-Lockdown:", "Live-Verifikation auf VM106: 33/33 PASS und exakter Rollback auf 4.6.11:", "Alle 4.6.11-Inhalte erhalten, Verifiziertes und keine neuen 4.6.12-Images:"]);
        const highlightText = highlights.map((item) => item.text()).join('\n');
        expect(highlightText).toContain("Boot-Zeit-Guard: Offline-Prüfung und fail-closed Root/SSH-Lockdown");
        expect(highlightText).toContain("eblocker-developer-guard.service wird im Paket eblocker-icapserver mitgeliefert");
        expect(highlightText).toContain("postinst von eblocker-icapserver und eblocker-baseconfig");
        expect(highlightText).toContain("Fail-closed-Fälle");
        expect(highlightText).toContain("Bash-Wrapper sperrt auch dann, wenn python3/openssl fehlen");
        expect(highlightText).toContain("/etc/shadow und /etc/shadow- auf !");
        expect(highlightText).toContain("developer_root_lock wurde auf developer_shadow_lock");
        expect(highlightText).toContain("DeveloperPrivilegedService.teardown()");
        expect(highlightText).toContain("Live-Verifikation auf VM106: 33/33 PASS und exakter Rollback auf 4.6.11");
        expect(highlightText).toContain("4.6.11~dev20261231");
        expect(highlightText).toContain("PR #62, Merge 750bec2c, Feature-Commit 3548c364");
        expect(highlightText).toContain("Installation/Reboot 11/11");
        expect(highlightText).toContain("activation-missing -> lockdown enforced");
        expect(highlightText).toContain("Standard-Inaktiv-Posture und Tamper 6/6");
        expect(highlightText).toContain("beide Shadow-Root-Felder !");
        expect(highlightText).toContain("Fail-closed 4/4");
        expect(highlightText).toContain("aktive Positivprobe und Deaktivierung 7/7");
        expect(highlightText).toContain("Rollback 5/5");
        expect(highlightText).toContain("Zählwerte 16/18/8/19/14/7");
        expect(highlightText).toContain("0 App-/Journal-ERROR");
        expect(highlightText).toContain("Keine Produktfehler gefunden");
        expect(highlightText).toContain("Alle 4.6.11-Inhalte erhalten, Verifiziertes und keine neuen 4.6.12-Images");
        expect(highlightText).toContain("Developer Mode und Lizenzdienst (PR #58, Merge 2fbe6af4");
        expect(highlightText).toContain("Lizenz-Domain-Follow-up (PR #60, Merge 3fd859b0");
        expect(highlightText).toContain("https://apt-eblocker.clawsucht.eu/license/");
        expect(highlightText).toContain("GET /license/ leitet mit 302 auf /license/admin um");
        expect(highlightText).toContain("Maven 3176 icapserver-Tests (0 Fehler, 7 übersprungen)");
        expect(highlightText).toContain("DeveloperBootGuardPackagingTest (4 Tests)");
        expect(highlightText).toContain("86 certificate-validator-Tests + baseconfig 0");
        expect(highlightText).toContain("Go license-server go test ./... und go vet ./... 129 PASS-Zeilen");
        expect(highlightText).toContain("Vitest 695/695 in 52 Dateien");
        expect(highlightText).toContain("Für 4.6.12 werden keine neuen VM-/RPi-Images gebaut");
        expect(highlightText).toContain("letztes VM-Image bleibt 4.6.4, letztes RPi-Image bleibt 4.6.8");
        expect(highlightText).toContain("OpenSSL (angekündigt für 2026-01-26), sudo/glibc/polkit");
        expect(highlightText).toContain("CI-Timing-Flake tests/ci/test-squid-boot-race.sh");
        expect(highlightText).toContain("F2-Backup-Import includeKeys=true/SSL-Context-Rebind und F3 UsersBackupProvider/importDevices-Seiteneffekte");
        expect(highlightText).toContain("Alle 4.6.11-Inhalte");
        expect(highlightText).toContain("4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten");
        expect(highlightText).not.toContain('Developer Mode: Aktivierung gegen den Lizenzdienst mit rotierendem Schlüssel und Ed25519-Token');
        expect(highlightText).not.toContain('<strong>');
        expect(highlights.every((item) => item.html().includes('<strong>'))).toBe(true);
        expect(wrapper!.find('.settings-wizard-panel').text()).toContain("Alle technischen Änderungen findest du in den Release Notes");
        const link = wrapper!.get('.settings-orange-link');
        expect(link.text()).toBe('Release Notes');
        expect(link.attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.12');
        expect(link.attributes('href')).not.toContain('v4.6.11');
        expect(link.attributes('href')).not.toContain('v4.6.10');
        expect(link.attributes('target')).toBe('_blank');
        expect(link.attributes('rel')).toBe('noopener noreferrer');
        await findButton(wrapper!, 'OK').trigger('click');
        await settleSettings();
        expect(wrapper!.text()).toContain("Geräte");
        expect(wrapper!.text()).toContain("Neu in eBlockerOS 4.6.12");
        expect(wrapper!.text()).not.toContain("Neu in eBlockerOS 4.6.11");
        expect(wrapper!.text()).not.toContain("New in eBlockerOS 4.6.10");
        expect(wrapper!.text()).not.toContain("Neu in eBlockerOS 4.6.10");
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
