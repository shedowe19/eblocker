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
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe('eBlockerOS Release 4.6.10');
        expect(wrapper!.find('.settings-toolbar-title').text()).not.toContain('4.6.9');
        expect(wrapper!.find('.settings-wizard-title').text()).toBe('eBlockerOS Release 4.6.10');
        expect(wrapper!.text()).toContain("eBlockerOS 4.6.10: security hardening across the local eBlocker services. The ICAP server now binds exclusively to 127.0.0.1:1344 by default (icapBindAddress, configurable; there are no external ICAP clients, and Squid, the QUIC proxy and the TLS forwarder are all local consumers), and the five core services eblocker-coredns, certvalidator, squid, unbound and icapserver run with systemd hardening profiles: NoNewPrivileges=true, ProtectSystem/ProtectHome/PrivateTmp/ProtectKernel*/RestrictAddressFamilies/CapabilityBoundingSet/ReadWritePaths for the four services, and an NNP-neutral profile for icapserver (NoNewPrivileges=false, ProtectSystem=strict, ProtectHome, PrivateTmp, ProtectControlGroups, minimal capabilities and ReadWritePaths) because systemd 252 implicitly applies PR_SET_NO_NEW_PRIVS for the stricter sandbox directives and the setuid-root script_wrapper helpers would otherwise fail. squid_reconfigure hardens reload handling via systemctl is-active/reload with /run/squid.pid and service fallback instead of pidof/procfs, so mode switches work under restricted capabilities, and hides its version with httpd_suppress_version_string on and reply_header_access Server deny all (via off remains); Unbound hides identity and version with hide-identity/hide-version yes. The new /etc/sysctl.d/90-eblocker-hardening.conf sets kernel.kptr_restrict=1, kernel.yama.ptrace_scope=1, kernel.kexec_load_disabled=1 and net.core.bpf_jit_harden=2 while leaving net.ipv4.conf.all.rp_filter=0 documented for the transparent proxy. The OpenSSH Bookworm backport is updated to 10.7p2 (1:10.7p2-1+deb12u0.eblocker1, 14 packages for amd64/arm64 from pinned Debian-sid sources). eblocker-coredns is rebuilt as 0.9-12 (CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3) with the hardened service unit and Unbound drop-in. The first hardening dev build failed on VM106 in H1 (icapserver startup), H2 (Squid reload) and H3 (Server header); commit 11a81e2d fixed them and the retest passed 140/140, while OpenSSH 10.7p2 passed 41/41 (client/common only, no sshd/port 22) with rollback to 10.6p2. All 4.6.9 contents (local DNS zones with per-zone forwarding, CoreDNS localzones plugin, admin API/backup/diagnostics and the Local DNS zones UI tab), 4.6.8 (Controlbar readable/decoded/masked blocked URLs, Squid missing_content_type ACL fix), 4.6.7 (download protection gate through Squid RESPMOD/QUIC, Controlbar blocked-request details), 4.6.6 (WebSocket/WebTransport handshake fix) and 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included.");
        expect(wrapper!.text()).not.toContain('eBlockerOS 4.6.9: local DNS zones');
        const highlights = wrapper!.findAll('.settings-highlight-list li');
        expect(highlights).toHaveLength(3);
        expect(highlights.map((item) => item.find('strong').text())).toEqual([
            'Security hardening: ICAP loopback, systemd profiles, Squid reload/header hiding, sysctl:',
            'OpenSSH 10.7p2 Bookworm backport:',
            'CoreDNS 0.9-12, verification and no further changes:'
        ]);
        const highlightText = highlights.map((item) => item.text()).join('\n');
        expect(highlightText).toContain('the ICAP server binds only 127.0.0.1:1344 via icapBindAddress');
        expect(highlightText).toContain('Systemd hardening for eblocker-coredns, certvalidator, squid (Baseconfig drop-in) and unbound');
        expect(highlightText).toContain('NoNewPrivileges=true');
        expect(highlightText).toContain('NNP-neutral profile');
        expect(highlightText).toContain('NoNewPrivileges=false');
        expect(highlightText).toContain('setuid script_wrapper helpers otherwise fail');
        expect(highlightText).toContain('SecurityHardeningPackagingTest');
        expect(highlightText).toContain('test-security-hardening.sh');
        expect(highlightText).toContain('squid_reconfigure no longer uses pidof/procfs');
        expect(highlightText).toContain('systemctl is-active/reload plus /run/squid.pid and service fallback');
        expect(highlightText).toContain('httpd_suppress_version_string on');
        expect(highlightText).toContain('reply_header_access Server deny all');
        expect(highlightText).toContain('hide-identity yes/hide-version yes');
        expect(highlightText).toContain('kernel.kptr_restrict=1, kernel.yama.ptrace_scope=1, kernel.kexec_load_disabled=1 and net.core.bpf_jit_harden=2');
        expect(highlightText).toContain('net.ipv4.conf.all.rp_filter stays 0');
        expect(highlightText).toContain('The first dev build failed VM106 H1 (icapserver startup), H2 (Squid reload) and H3 (Server header)');
        expect(highlightText).toContain('11a81e2d fixed all three');
        expect(highlightText).toContain('H1 7/7, H2 4/4, H3 5/5 + header audit 2/2');
        expect(highlightText).toContain('ICAP bind 4/4, units 10/10, sysctl 2/2');
        expect(highlightText).toContain('consumers 26/26 + 5/5 + 18/18 + 6/6');
        expect(highlightText).toContain('rollback to 4.6.9 PASS (140/140)');
        expect(highlightText).toContain('OpenSSH 10.7p2 Bookworm backport');
        expect(highlightText).toContain('openssh_10.7p2-1 with pinned SHA-256 checksums');
        expect(highlightText).toContain('14 amd64/arm64 .deb packages carry version 1:10.7p2-1+deb12u0.eblocker1');
        expect(highlightText).toContain('VM106 verification passed 41/41');
        expect(highlightText).toContain('only openssh-client/openssh-common installed, no sshd/port 22');
        expect(highlightText).toContain('rollback to 10.6p2 13/13 + final 13/13 PASS');
        expect(highlightText).toContain('CoreDNS 0.9-12, verification and no further changes');
        expect(highlightText).toContain('CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3');
        expect(highlightText).toContain('0.9-11 added the hardened unit, Unbound drop-in and hide-identity/version');
        expect(highlightText).toContain('0.9-12 is a clean rebuild for the VM106 retest without code changes');
        expect(highlightText).toContain('Go PASS including the Unbound hiding test');
        expect(highlightText).toContain('JUnit 5 3027 icapserver tests (7 skipped) + 86 certificate-validator');
        expect(highlightText).toContain('Vitest 608/608 in 48 files');
        expect(highlightText).toContain('Squid/-common stays 7.8-1+eblocker4');
        expect(highlightText).toContain('network-tools 2.4.5');
        expect(highlightText).toContain('the 29 backports');
        expect(highlightText).toContain('No new 4.6.10 VM/RPi images are built');
        expect(highlightText).toContain('the latest VM image remains 4.6.4 and the latest RPi image remains 4.6.8');
        expect(highlightText).toContain('OpenSSL (announced for 2026-01-26), sudo/glibc/polkit');
        expect(highlightText).toContain('RPi kernel 6.12.25 separately');
        expect(highlightText).toContain('a long-term split of script_wrapper helpers');
        expect(highlightText).toContain('tests/ci/test-squid-boot-race.sh (PR #56 Attempt 1, rerun green, test not weakened)');
        expect(highlightText).toContain('H4 explicit forward proxy 3128 remains pre-existing intercept behavior');
        expect(highlightText).toContain('All 4.6.9 contents (local DNS zones, CoreDNS localzones, admin API/backup/diagnostics, UI tab)');
        expect(highlightText).toContain('4.6.8, 4.6.7, 4.6.6 and 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included');
        expect(highlightText).not.toContain('<strong>');
        expect(wrapper!.find('.settings-highlight-list').text()).not.toContain('<strong>');
        expect(highlights.every((item) => item.html().includes('<strong>'))).toBe(true);
        expect(wrapper!.find('.settings-wizard-panel').text()).toContain('All technical changes can be found in the Release Notes');
        const link = wrapper!.get('.settings-orange-link');
        expect(link.text()).toBe('Release Notes');
        expect(link.attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.10');
        expect(link.attributes('href')).not.toContain('v4.6.9');
        expect(link.attributes('target')).toBe('_blank');
        expect(link.attributes('rel')).toBe('noopener noreferrer');
        const okButton = findButton(wrapper!, 'OK');
        await okButton.trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/devices/list');
        expect(wrapper!.text()).toContain('Devices');
        expect(wrapper!.text()).toContain('New in eBlockerOS 4.6.10');
        expect(wrapper!.text()).not.toContain('New in eBlockerOS 4.6.9');
        expect(wrapper!.text()).not.toContain('New in eBlockerOS 4.6.8');
    });

    it('shows the German 4.6.10 splash screen content and GitHub release link', async () => {
        await start({ splash: true, localeLanguage: 'de' });
        expect(window.location.hash).toBe('#!/');
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe('Neues eBlockerOS Release 4.6.10');
        expect(wrapper!.find('.settings-toolbar-title').text()).not.toContain('4.6.9');
        expect(wrapper!.find('.settings-wizard-title').text()).toBe('eBlockerOS Release 4.6.10');
        expect(wrapper!.text()).toContain("eBlockerOS 4.6.10: Sicherheits-Härtung der lokalen eBlocker-Dienste. Der ICAP-Server bindet standardmäßig ausschließlich an 127.0.0.1:1344 (icapBindAddress, konfigurierbar; es gibt keine externen ICAP-Clients, und Squid, QUIC-Proxy sowie TLS-Forwarder sind alle lokale Konsumenten), und die fünf Kerndienste eblocker-coredns, certvalidator, squid, unbound und icapserver laufen mit systemd-Härtungsprofilen: NoNewPrivileges=true, ProtectSystem/ProtectHome/PrivateTmp/ProtectKernel*/RestrictAddressFamilies/CapabilityBoundingSet/ReadWritePaths für die vier Dienste und ein NNP-neutrales Profil für icapserver (NoNewPrivileges=false, ProtectSystem=strict, ProtectHome, PrivateTmp, ProtectControlGroups, minimale Capabilities und ReadWritePaths), weil systemd 252 bei den strengeren Sandbox-Direktiven implizit PR_SET_NO_NEW_PRIVS setzt und die setuid-root script_wrapper-Helfer sonst scheitern. squid_reconfigure härtet die Reload-Behandlung über systemctl is-active/reload mit /run/squid.pid- und service-Fallback statt pidof/procfs, sodass Moduswechsel unter eingeschränkten Capabilities funktionieren, und verbirgt seine Version mit httpd_suppress_version_string on und reply_header_access Server deny all (via off bleibt); Unbound verbirgt Identität und Version mit hide-identity/hide-version yes. Die neue /etc/sysctl.d/90-eblocker-hardening.conf setzt kernel.kptr_restrict=1, kernel.yama.ptrace_scope=1, kernel.kexec_load_disabled=1 und net.core.bpf_jit_harden=2, während net.ipv4.conf.all.rp_filter=0 für den transparenten Proxy dokumentiert unverändert bleibt. Der OpenSSH-Bookworm-Backport ist auf 10.7p2 aktualisiert (1:10.7p2-1+deb12u0.eblocker1, 14 Pakete für amd64/arm64 aus gepinnten Debian-sid-Quellen). eblocker-coredns wird als 0.9-12 neu gebaut (CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3) mit gehärteter Service-Unit und Unbound-Drop-in. Der erste Härtungs-Dev-Build scheiterte auf VM106 an H1 (icapserver-Start), H2 (Squid-Reload) und H3 (Server-Header); Commit 11a81e2d behob alle drei, der Retest bestand 140/140, OpenSSH 10.7p2 bestand 41/41 (nur Client/Common, kein sshd/Port 22) mit Rollback auf 10.6p2. Alle 4.6.9-Inhalte (Lokale DNS-Zonen mit zonenbezogener Weiterleitung, CoreDNS-Plugin localzones, Admin-API/Backup/Diagnose und UI-Tab „Lokale DNS-Zonen“), 4.6.8 (Controlbar blockierte Aufrufe lesbar/dekodiert/maskiert, Squid-ACL missing_content_type), 4.6.7 (Downloadschutz-Gate über Squid RESPMOD/QUIC, Controlbar-Detailanzeige blockierter URLs), 4.6.6 (WebSocket-/WebTransport-Handshake-Fix) sowie 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten.");
        expect(wrapper!.text()).not.toContain('eBlockerOS 4.6.9: Lokale DNS-Zonen');
        const highlights = wrapper!.findAll('.settings-highlight-list li');
        expect(highlights).toHaveLength(3);
        expect(highlights.map((item) => item.find('strong').text())).toEqual([
            'Sicherheits-Härtung: ICAP-Loopback, systemd-Profile, Squid-Reload/Header-Hiding, sysctl:',
            'OpenSSH-10.7p2-Bookworm-Backport:',
            'CoreDNS 0.9-12, Verifiziertes und keine weiteren Änderungen:'
        ]);
        const highlightText = highlights.map((item) => item.text()).join('\n');
        expect(highlightText).toContain('Der ICAP-Server bindet nur noch 127.0.0.1:1344 über icapBindAddress');
        expect(highlightText).toContain('Systemd-Härtung für eblocker-coredns, certvalidator, squid (Baseconfig-Drop-in) und unbound');
        expect(highlightText).toContain('NoNewPrivileges=true');
        expect(highlightText).toContain('NNP-neutrale Profil');
        expect(highlightText).toContain('NoNewPrivileges=false');
        expect(highlightText).toContain('setuid script_wrapper-Helfer sonst scheitern');
        expect(highlightText).toContain('SecurityHardeningPackagingTest');
        expect(highlightText).toContain('test-security-hardening.sh');
        expect(highlightText).toContain('squid_reconfigure nutzt kein pidof/procfs mehr');
        expect(highlightText).toContain('systemctl is-active/reload plus /run/squid.pid- und service-Fallback');
        expect(highlightText).toContain('httpd_suppress_version_string on');
        expect(highlightText).toContain('reply_header_access Server deny all');
        expect(highlightText).toContain('hide-identity yes/hide-version yes');
        expect(highlightText).toContain('kernel.kptr_restrict=1, kernel.yama.ptrace_scope=1, kernel.kexec_load_disabled=1 und net.core.bpf_jit_harden=2');
        expect(highlightText).toContain('net.ipv4.conf.all.rp_filter bleibt 0');
        expect(highlightText).toContain('Der erste Dev-Build scheiterte auf VM106 an H1 (icapserver-Start), H2 (Squid-Reload) und H3 (Server-Header)');
        expect(highlightText).toContain('11a81e2d behob alle drei');
        expect(highlightText).toContain('H1 7/7, H2 4/4, H3 5/5 + Header-Audit 2/2');
        expect(highlightText).toContain('ICAP-Bind 4/4, Units 10/10, sysctl 2/2');
        expect(highlightText).toContain('Konsumenten 26/26 + 5/5 + 18/18 + 6/6');
        expect(highlightText).toContain('Rollback auf 4.6.9 PASS (140/140)');
        expect(highlightText).toContain('OpenSSH-10.7p2-Bookworm-Backport');
        expect(highlightText).toContain('openssh_10.7p2-1 mit gepinnten SHA-256-Prüfsummen');
        expect(highlightText).toContain('14 .deb-Pakete für amd64/arm64 tragen Version 1:10.7p2-1+deb12u0.eblocker1');
        expect(highlightText).toContain('VM106-Verifikation 41/41 PASS');
        expect(highlightText).toContain('nur openssh-client/openssh-common installiert, kein sshd/Port 22');
        expect(highlightText).toContain('Rollback auf 10.6p2 13/13 + Final 13/13 PASS');
        expect(highlightText).toContain('CoreDNS 0.9-12, Verifiziertes und keine weiteren Änderungen');
        expect(highlightText).toContain('CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3');
        expect(highlightText).toContain('0.9-11 ergänzte die gehärtete Unit, das Unbound-Drop-in und hide-identity/version');
        expect(highlightText).toContain('0.9-12 ist ein sauberer Rebuild für den VM106-Retest ohne Codeänderung');
        expect(highlightText).toContain('Go PASS inklusive Unbound-Hiding-Test');
        expect(highlightText).toContain('JUnit 5 3027 icapserver-Tests (7 übersprungen) + 86 certificate-validator');
        expect(highlightText).toContain('Vitest 608/608 in 48 Dateien');
        expect(highlightText).toContain('Squid/-common bleibt 7.8-1+eblocker4');
        expect(highlightText).toContain('network-tools 2.4.5');
        expect(highlightText).toContain('die 29 Backports');
        expect(highlightText).toContain('Für 4.6.10 werden keine neuen VM-/RPi-Images gebaut');
        expect(highlightText).toContain('letztes VM-Image bleibt 4.6.4, letztes RPi-Image bleibt 4.6.8');
        expect(highlightText).toContain('OpenSSL (angekündigt für 2026-01-26), sudo/glibc/polkit');
        expect(highlightText).toContain('RPi-Kernel 6.12.25 separat');
        expect(highlightText).toContain('langfristige Trennung der script_wrapper-Helfer');
        expect(highlightText).toContain('tests/ci/test-squid-boot-race.sh (PR #56 Attempt 1, Rerun grün, Test nicht abgeschwächt)');
        expect(highlightText).toContain('H4 expliziter Forward-Proxy 3128 = vorbestehendes Intercept-Verhalten');
        expect(highlightText).toContain('Alle 4.6.9-Inhalte (Lokale DNS-Zonen, CoreDNS localzones, Admin-API/Backup/Diagnose, UI-Tab)');
        expect(highlightText).toContain('4.6.8, 4.6.7, 4.6.6 sowie 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten');
        expect(highlightText).not.toContain('<strong>');
        expect(wrapper!.find('.settings-highlight-list').text()).not.toContain('<strong>');
        expect(highlights.every((item) => item.html().includes('<strong>'))).toBe(true);
        const link = wrapper!.get('.settings-orange-link');
        expect(link.text()).toBe('Release Notes');
        expect(link.attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.10');
        expect(link.attributes('href')).not.toContain('v4.6.9');
        expect(link.attributes('target')).toBe('_blank');
        expect(link.attributes('rel')).toBe('noopener noreferrer');
        await findButton(wrapper!, 'OK').trigger('click');
        await settleSettings();
        expect(wrapper!.text()).toContain('Geräte');
        expect(wrapper!.text()).toContain('Neu in eBlockerOS 4.6.10');
        expect(wrapper!.text()).not.toContain('Neu in eBlockerOS 4.6.9');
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
