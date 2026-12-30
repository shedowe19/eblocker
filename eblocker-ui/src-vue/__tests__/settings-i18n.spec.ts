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
import { describe, expect, it } from 'vitest';
import { mount } from '@vue/test-utils';
import { nextTick } from 'vue';
import { createI18n, formatMessage, translateMessage } from '../shared/i18n';
import { dashboardMessages, settingsMessages } from '../shared/i18n/locales';
import SafeRichText from '../settings/components/SafeRichText.vue';
import HelpIcon from '../settings/components/HelpIcon.vue';
import HelpInline from '../settings/components/HelpInline.vue';
import DialogHost from '../settings/components/DialogHost.vue';
import { settingsContextKey, type SettingsContext } from '../settings/context';
import { DialogController, DialogService } from '../settings/dialog';
import { helpContent } from '../settings/helpContent';
import { openSourceLicenseTables } from '../settings/openSourceLicensesData';
import enSettings from '../../src/locale/lang-settings-en.json';
import deSettings from '../../src/locale/lang-settings-de.json';
import enDashboard from '../../src/locale/lang-dashboard-en.json';
import deDashboard from '../../src/locale/lang-dashboard-de.json';
import sharedEn from '../../src/locale/lang-shared-en.json';
import sharedDe from '../../src/locale/lang-shared-de.json';

function flattenKeys(tree: Record<string, unknown>, prefix: string = '', result: Record<string, unknown> = {}): Record<string, unknown> {
    Object.keys(tree).forEach((key) => {
        const value = tree[key];
        const path = prefix ? prefix + '.' + key : key;
        if (value !== null && typeof value === 'object' && !Array.isArray(value)) {
            flattenKeys(value as Record<string, unknown>, path, result);
        } else {
            result[path] = value;
        }
    });
    return result;
}

describe('Settings i18n, safe rich text and static content', () => {
    it('provides the same translation keys in English and German', () => {
        const enKeys = Object.keys(flattenKeys(enSettings as Record<string, unknown>)).sort();
        const deKeys = Object.keys(flattenKeys(deSettings as Record<string, unknown>)).sort();
        expect(deKeys).toEqual(enKeys);
        const sharedEnKeys = Object.keys(flattenKeys(sharedEn as Record<string, unknown>)).sort();
        const sharedDeKeys = Object.keys(flattenKeys(sharedDe as Record<string, unknown>)).sort();
        expect(sharedDeKeys).toEqual(sharedEnKeys);
        const dashboardEnKeys = Object.keys(flattenKeys(enDashboard as Record<string, unknown>)).sort();
        const dashboardDeKeys = Object.keys(flattenKeys(deDashboard as Record<string, unknown>)).sort();
        expect(dashboardDeKeys).toEqual(dashboardEnKeys);
    });

    it('publishes matching 4.6.10 splash and message-center release-notes metadata', () => {
        const releaseUrl = 'https://github.com/shedowe19/eblocker/releases/tag/v4.6.10';
        const enSplash = (enSettings as any).ADMINCONSOLE.SPLASH_SCREEN;
        const deSplash = (deSettings as any).ADMINCONSOLE.SPLASH_SCREEN;
        for (const splash of [enSplash, deSplash]) {
            expect(splash.CARD.TITLE).toBe('eBlockerOS Release 4.6.10');
            expect(splash.CARD.TITLE).not.toContain('4.6.9');
            for (const v of ['4.6.10', '4.6.9', '4.6.8', '4.6.7', '4.6.6', '4.6.5', '4.6.4', '4.6.3', '4.6.2', '4.6.1']) {
                expect(splash.CARD.INTRO).toContain(v);
            }
            expect(splash.CARD.LINK_TEXT).toBe('Release Notes');
            expect(splash.CARD.LINK_URL).toBe(releaseUrl);
            expect(splash.CARD.LINK_URL).not.toContain('v4.6.9');
            for (const key of ['LI_1', 'LI_2', 'LI_3', 'LI_4']) {
                expect(splash.CARD.HIGHLIGHTS[key]).toContain('<strong>');
            }
            expect(Object.keys(splash.CARD.HIGHLIGHTS).filter((key) => key.startsWith('LI_')).sort()).toEqual(['LI_1', 'LI_2', 'LI_3', 'LI_4']);
        }
        expect(enSplash.CARD.INTRO).toContain("security hardening across the local eBlocker services");
        expect(enSplash.CARD.INTRO).toContain("binds exclusively to 127.0.0.1:1344 by default (icapBindAddress");
        expect(enSplash.CARD.INTRO).toContain("NNP-neutral profile for icapserver");
        expect(enSplash.CARD.INTRO).toContain("systemd 252 implicitly applies PR_SET_NO_NEW_PRIVS");
        expect(enSplash.CARD.INTRO).toContain("setuid-root script_wrapper helpers would otherwise fail");
        expect(enSplash.CARD.INTRO).toContain("systemctl is-active/reload with /run/squid.pid and service fallback instead of pidof/procfs");
        expect(enSplash.CARD.INTRO).toContain("httpd_suppress_version_string on and reply_header_access Server deny all");
        expect(enSplash.CARD.INTRO).toContain("hide-identity/hide-version yes");
        expect(enSplash.CARD.INTRO).toContain("/etc/sysctl.d/90-eblocker-hardening.conf");
        expect(enSplash.CARD.INTRO).toContain("kernel.kptr_restrict=1, kernel.yama.ptrace_scope=1, kernel.kexec_load_disabled=1 and net.core.bpf_jit_harden=2");
        expect(enSplash.CARD.INTRO).toContain("net.ipv4.conf.all.rp_filter=0");
        expect(enSplash.CARD.INTRO).toContain("OpenSSH Bookworm backport is updated to 10.7p2");
        expect(enSplash.CARD.INTRO).toContain("1:10.7p2-1+deb12u0.eblocker1");
        expect(enSplash.CARD.INTRO).toContain("eblocker-coredns is rebuilt as 0.9-12");
        expect(enSplash.CARD.INTRO).toContain("CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3");
        expect(enSplash.CARD.INTRO).toContain("The first hardening dev build failed on VM106 in H1 (icapserver startup), H2 (Squid reload) and H3 (Server header)");
        expect(enSplash.CARD.INTRO).toContain("commit 11a81e2d fixed them");
        expect(enSplash.CARD.INTRO).toContain("retest passed 140/140");
        expect(enSplash.CARD.INTRO).toContain("OpenSSH 10.7p2 passed 41/41 (client/common only, no sshd/port 22) with rollback to 10.6p2");
        expect(enSplash.CARD.INTRO).toContain("DNS over TCP/53 for clients is fixed as well");
        expect(enSplash.CARD.INTRO).toContain("redirect client DNS over both UDP and TCP port 53 to CoreDNS 5300 (IPv4 and IPv6)");
        expect(enSplash.CARD.INTRO).toContain("Direct client TCP/53 queries and the client's TC-bit retry after a large UDP answer work again");
        expect(enSplash.CARD.INTRO).toContain("previously only UDP/53 was DNATed and direct TCP/53 was refused; pre-existing UDP-only DNAT, field-test feedback 4.6.9");
        expect(enSplash.CARD.INTRO).toContain("views, domainfilter/filterstats, hosts, blocklists, localzones, cache and forward apply over TCP as well");
        expect(enSplash.CARD.INTRO).toContain("Upstream TCP fallback (localzones on TC or for TCP clients; CoreDNS forward UDP-with-TCP fallback) already existed and is separate from the client TCP/53 path");
        expect(enSplash.CARD.INTRO).toContain("connections refused before CoreDNS (for example an unreachable DNS port or refused TCP connection) are not counted");
        expect(enSplash.CARD.INTRO).toContain("IPv6 host rules are added dynamically, ::1:53 still has no IPv6 loopback OUTPUT rule");
        expect(enSplash.CARD.INTRO).toContain("tun33/Tor/VPN views are covered by unit/golden/Go tests but were not live-tested");
        expect(enSplash.CARD.INTRO).toContain("DoT/DoQ 853 stays blocked and Tor DNSPort 9053 stays UDP-only");
        expect(enSplash.CARD.INTRO).toContain("The VM106 dev build passed 74/74 checks with clean rollback to 4.6.9");
        expect(enSplash.CARD.INTRO).toContain("All 4.6.9 contents (local DNS zones with per-zone forwarding, CoreDNS localzones plugin, admin API/backup/diagnostics and the Local DNS zones UI tab)");
        expect(enSplash.CARD.INTRO).toContain("4.6.8 (Controlbar readable/decoded/masked blocked URLs, Squid missing_content_type ACL fix)");
        expect(enSplash.CARD.INTRO).toContain("4.6.7 (download protection gate through Squid RESPMOD/QUIC, Controlbar blocked-request details)");
        expect(enSplash.CARD.INTRO).toContain("4.6.6 (WebSocket/WebTransport handshake fix) and 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included");
        expect(enSplash.CARD.INTRO).not.toContain('local DNS zones can now be forwarded per zone to a resolver in your local network');
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("Security hardening: ICAP loopback, systemd profiles, Squid reload/header hiding, sysctl");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("the ICAP server binds only 127.0.0.1:1344 via icapBindAddress");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("Systemd hardening for eblocker-coredns, certvalidator, squid (Baseconfig drop-in) and unbound");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("NoNewPrivileges=true");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("NNP-neutral profile");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("NoNewPrivileges=false");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("setuid script_wrapper helpers otherwise fail");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("SecurityHardeningPackagingTest");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("test-security-hardening.sh");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("squid_reconfigure no longer uses pidof/procfs");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("systemctl is-active/reload plus /run/squid.pid and service fallback");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("httpd_suppress_version_string on");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("reply_header_access Server deny all");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("hide-identity yes/hide-version yes");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("kernel.kptr_restrict=1, kernel.yama.ptrace_scope=1, kernel.kexec_load_disabled=1 and net.core.bpf_jit_harden=2");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("net.ipv4.conf.all.rp_filter stays 0");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("The first dev build failed VM106 H1 (icapserver startup), H2 (Squid reload) and H3 (Server header)");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("11a81e2d fixed all three");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("H1 7/7, H2 4/4, H3 5/5 + header audit 2/2");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("ICAP bind 4/4, units 10/10, sysctl 2/2");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("consumers 26/26 + 5/5 + 18/18 + 6/6");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("rollback to 4.6.9 PASS (140/140)");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("OpenSSH 10.7p2 Bookworm backport");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("openssh_10.7p2-1 with pinned SHA-256 checksums");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("14 amd64/arm64 .deb packages carry version 1:10.7p2-1+deb12u0.eblocker1");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("VM106 verification passed 41/41");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("only openssh-client/openssh-common installed, no sshd/port 22");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("rollback to 10.6p2 13/13 + final 13/13 PASS");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("DNS over TCP/53 for clients");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("firewall NAT rules now redirect client DNS over TCP port 53 in addition to UDP/53 to CoreDNS :5300 (IPv4 and IPv6)");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("previously only UDP/53 was DNATed, so direct TCP/53 was refused; pre-existing UDP-only DNAT, field-test feedback 4.6.9");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("Direct client TCP/53 queries and the client's TC-bit retry after a large UDP answer work again");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("views, domainfilter/filterstats, hosts, blocklists, localzones, cache and forward apply over TCP");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("Upstream TCP fallback (localzones on TC or for TCP clients; forward UDP-with-TCP fallback) already existed and is separate from the client TCP/53 path");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("Rule.dnsTcp(), TableGeneratorIp4/6, firewall JUnit/golden tests, Go integration test for the filtered view over TCP, docs and UI hint (DE/EN) updated");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("/stats counts only queries answered by the localzones plugin; connections refused before CoreDNS (unreachable port, refused TCP connection) are not counted");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("IPv6 host rules are dynamic, ::1:53 still has no IPv6 loopback OUTPUT rule (existing), tun33/Tor/VPN views are covered by unit/golden/Go tests but not live-tested");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("DoT/DoQ 853 stays blocked and Tor DNSPort 9053 stays UDP-only when the DNS firewall is disabled");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("VM106 dev build: 74/74 checks PASS, rollback 4.6.9 clean");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("CoreDNS 0.9-12, verification and no further changes");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("0.9-11 added the hardened unit, Unbound drop-in and hide-identity/version");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("0.9-12 is a clean rebuild for the VM106 retest without code changes");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("Go 110 PASS including the new TCP filtered-view test and Unbound hiding test");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("JUnit 5 3028 icapserver tests (7 skipped) + 86 certificate-validator");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("Vitest 608/608 in 48 files");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("Squid/-common stays 7.8-1+eblocker4");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("network-tools 2.4.5");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("the 29 backports");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("No new 4.6.10 VM/RPi images are built");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("the latest VM image remains 4.6.4 and the latest RPi image remains 4.6.8");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("OpenSSL (announced for 2026-01-26), sudo/glibc/polkit");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("RPi kernel 6.12.25 separately");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("a long-term split of script_wrapper helpers");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("tests/ci/test-squid-boot-race.sh (PR #56 Attempt 1, rerun green, test not weakened)");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("H4 explicit forward proxy 3128 remains pre-existing intercept behavior");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("All 4.6.9 contents (local DNS zones, CoreDNS localzones, admin API/backup/diagnostics, UI tab)");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("4.6.8, 4.6.7, 4.6.6 and 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included");
        expect(deSplash.CARD.INTRO).toContain("Sicherheits-Härtung der lokalen eBlocker-Dienste");
        expect(deSplash.CARD.INTRO).toContain("bindet standardmäßig ausschließlich an 127.0.0.1:1344 (icapBindAddress");
        expect(deSplash.CARD.INTRO).toContain("NNP-neutrales Profil für icapserver");
        expect(deSplash.CARD.INTRO).toContain("systemd 252 bei den strengeren Sandbox-Direktiven implizit PR_SET_NO_NEW_PRIVS setzt");
        expect(deSplash.CARD.INTRO).toContain("setuid-root script_wrapper-Helfer sonst scheitern");
        expect(deSplash.CARD.INTRO).toContain("systemctl is-active/reload mit /run/squid.pid- und service-Fallback statt pidof/procfs");
        expect(deSplash.CARD.INTRO).toContain("httpd_suppress_version_string on und reply_header_access Server deny all");
        expect(deSplash.CARD.INTRO).toContain("hide-identity/hide-version yes");
        expect(deSplash.CARD.INTRO).toContain("/etc/sysctl.d/90-eblocker-hardening.conf");
        expect(deSplash.CARD.INTRO).toContain("kernel.kptr_restrict=1, kernel.yama.ptrace_scope=1, kernel.kexec_load_disabled=1 und net.core.bpf_jit_harden=2");
        expect(deSplash.CARD.INTRO).toContain("net.ipv4.conf.all.rp_filter=0");
        expect(deSplash.CARD.INTRO).toContain("OpenSSH-Bookworm-Backport ist auf 10.7p2 aktualisiert");
        expect(deSplash.CARD.INTRO).toContain("1:10.7p2-1+deb12u0.eblocker1");
        expect(deSplash.CARD.INTRO).toContain("eblocker-coredns wird als 0.9-12 neu gebaut");
        expect(deSplash.CARD.INTRO).toContain("CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3");
        expect(deSplash.CARD.INTRO).toContain("Der erste Härtungs-Dev-Build scheiterte auf VM106 an H1 (icapserver-Start), H2 (Squid-Reload) und H3 (Server-Header)");
        expect(deSplash.CARD.INTRO).toContain("Commit 11a81e2d behob alle drei");
        expect(deSplash.CARD.INTRO).toContain("der Retest bestand 140/140");
        expect(deSplash.CARD.INTRO).toContain("OpenSSH 10.7p2 bestand 41/41 (nur Client/Common, kein sshd/Port 22) mit Rollback auf 10.6p2");
        expect(deSplash.CARD.INTRO).toContain("DNS über TCP/53 für Clients ist ebenfalls behoben");
        expect(deSplash.CARD.INTRO).toContain("leiten Client-DNS jetzt über UDP und TCP Port 53 an CoreDNS 5300 um (IPv4 und IPv6)");
        expect(deSplash.CARD.INTRO).toContain("Direkte Client-TCP/53-Anfragen und der TC-Bit-Retry des Clients nach einer großen UDP-Antwort funktionieren wieder");
        expect(deSplash.CARD.INTRO).toContain("zuvor wurde nur UDP/53 per DNAT umgeleitet und direkte TCP/53-Verbindungen wurden abgewiesen; vorbestehendes UDP-only-DNAT, Feldtest-Feedback 4.6.9");
        expect(deSplash.CARD.INTRO).toContain("Views, domainfilter/filterstats, hosts, Blocklisten, localzones, Cache und forward gelten auch über TCP");
        expect(deSplash.CARD.INTRO).toContain("Der Upstream-TCP-Fallback (localzones bei TC oder für TCP-Clients; CoreDNS-forward UDP-mit-TCP-Fallback) existierte bereits und ist vom Client-TCP/53-Pfad getrennt");
        expect(deSplash.CARD.INTRO).toContain("vor CoreDNS abgewiesene Verbindungen (z. B. nicht erreichbarer DNS-Port oder abgelehnte TCP-Verbindung) werden nicht gezählt");
        expect(deSplash.CARD.INTRO).toContain("IPv6-Hostregeln werden dynamisch ergänzt, ::1:53 hat weiterhin keine IPv6-Loopback-OUTPUT-Regel");
        expect(deSplash.CARD.INTRO).toContain("tun33-/Tor-/VPN-Views sind durch Unit-/Golden-/Go-Tests abgedeckt, aber nicht live getestet");
        expect(deSplash.CARD.INTRO).toContain("DoT/DoQ 853 bleibt gesperrt und Tor-DNSPort 9053 bleibt bei deaktivierter DNS-Firewall UDP-only");
        expect(deSplash.CARD.INTRO).toContain("Der VM106-Dev-Build bestand 74/74 Checks mit sauberem Rollback auf 4.6.9");
        expect(deSplash.CARD.INTRO).toContain("Alle 4.6.9-Inhalte (Lokale DNS-Zonen mit zonenbezogener Weiterleitung, CoreDNS-Plugin localzones, Admin-API/Backup/Diagnose und UI-Tab „Lokale DNS-Zonen“)");
        expect(deSplash.CARD.INTRO).toContain("4.6.8 (Controlbar blockierte Aufrufe lesbar/dekodiert/maskiert, Squid-ACL missing_content_type)");
        expect(deSplash.CARD.INTRO).toContain("4.6.7 (Downloadschutz-Gate über Squid RESPMOD/QUIC, Controlbar-Detailanzeige blockierter URLs)");
        expect(deSplash.CARD.INTRO).toContain("4.6.6 (WebSocket-/WebTransport-Handshake-Fix) sowie 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten");
        expect(deSplash.CARD.INTRO).not.toContain('Lokale DNS-Zonen lassen sich jetzt je Zone gezielt an einen Resolver im lokalen Netz weiterleiten');
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("Sicherheits-Härtung: ICAP-Loopback, systemd-Profile, Squid-Reload/Header-Hiding, sysctl");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("Der ICAP-Server bindet nur noch 127.0.0.1:1344 über icapBindAddress");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("Systemd-Härtung für eblocker-coredns, certvalidator, squid (Baseconfig-Drop-in) und unbound");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("NoNewPrivileges=true");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("NNP-neutrale Profil");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("NoNewPrivileges=false");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("setuid script_wrapper-Helfer sonst scheitern");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("SecurityHardeningPackagingTest");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("test-security-hardening.sh");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("squid_reconfigure nutzt kein pidof/procfs mehr");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("systemctl is-active/reload plus /run/squid.pid- und service-Fallback");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("httpd_suppress_version_string on");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("reply_header_access Server deny all");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("hide-identity yes/hide-version yes");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("kernel.kptr_restrict=1, kernel.yama.ptrace_scope=1, kernel.kexec_load_disabled=1 und net.core.bpf_jit_harden=2");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("net.ipv4.conf.all.rp_filter bleibt 0");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("Der erste Dev-Build scheiterte auf VM106 an H1 (icapserver-Start), H2 (Squid-Reload) und H3 (Server-Header)");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("11a81e2d behob alle drei");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("H1 7/7, H2 4/4, H3 5/5 + Header-Audit 2/2");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("ICAP-Bind 4/4, Units 10/10, sysctl 2/2");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("Konsumenten 26/26 + 5/5 + 18/18 + 6/6");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("Rollback auf 4.6.9 PASS (140/140)");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("OpenSSH-10.7p2-Bookworm-Backport");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("openssh_10.7p2-1 mit gepinnten SHA-256-Prüfsummen");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("14 .deb-Pakete für amd64/arm64 tragen Version 1:10.7p2-1+deb12u0.eblocker1");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("VM106-Verifikation 41/41 PASS");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("nur openssh-client/openssh-common installiert, kein sshd/Port 22");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("Rollback auf 10.6p2 13/13 + Final 13/13 PASS");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("DNS über TCP/53 für Clients");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Firewall-NAT-Regeln leiten Client-DNS jetzt zusätzlich zu UDP/53 über TCP Port 53 an CoreDNS :5300 um (IPv4 und IPv6)");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("zuvor wurde nur UDP/53 per DNAT umgeleitet, direkte TCP/53-Verbindungen wurden abgewiesen; vorbestehendes UDP-only-DNAT, Feldtest-Feedback 4.6.9");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Direkte Client-TCP/53-Anfragen und der TC-Bit-Retry des Clients nach einer großen UDP-Antwort funktionieren wieder");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Views, domainfilter/filterstats, hosts, Blocklisten, localzones, Cache und forward gelten auch über TCP");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Der Upstream-TCP-Fallback (localzones bei TC oder für TCP-Clients; forward UDP-mit-TCP-Fallback) existierte bereits und ist vom Client-TCP/53-Pfad getrennt");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Rule.dnsTcp(), TableGeneratorIp4/6, Firewall-JUnit-/Golden-Tests, Go-Integrationstest für die gefilterte View über TCP, Doku und UI-Hinweis (DE/EN) aktualisiert");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("/stats zählt nur vom localzones-Plugin beantwortete Anfragen; vor CoreDNS abgewiesene Verbindungen (nicht erreichbarer Port, abgelehnte TCP-Verbindung) werden nicht gezählt");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("IPv6-Hostregeln werden dynamisch ergänzt, ::1:53 hat weiterhin keine IPv6-Loopback-OUTPUT-Regel (bestehend), tun33-/Tor-/VPN-Views sind durch Unit-/Golden-/Go-Tests abgedeckt, aber nicht live getestet");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("DoT/DoQ 853 bleibt gesperrt, Tor-DNSPort 9053 bleibt bei deaktivierter DNS-Firewall UDP-only");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("VM106-Dev-Build: 74/74 Checks PASS, Rollback 4.6.9 sauber");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("CoreDNS 0.9-12, Verifiziertes und keine weiteren Änderungen");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("0.9-11 ergänzte die gehärtete Unit, das Unbound-Drop-in und hide-identity/version");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("0.9-12 ist ein sauberer Rebuild für den VM106-Retest ohne Codeänderung");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("Go 110 PASS inklusive neuem TCP-Filter-View-Test und Unbound-Hiding-Test");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("JUnit 5 3028 icapserver-Tests (7 übersprungen) + 86 certificate-validator");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("Vitest 608/608 in 48 Dateien");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("Squid/-common bleibt 7.8-1+eblocker4");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("network-tools 2.4.5");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("die 29 Backports");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("Für 4.6.10 werden keine neuen VM-/RPi-Images gebaut");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("letztes VM-Image bleibt 4.6.4, letztes RPi-Image bleibt 4.6.8");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("OpenSSL (angekündigt für 2026-01-26), sudo/glibc/polkit");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("RPi-Kernel 6.12.25 separat");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("langfristige Trennung der script_wrapper-Helfer");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("tests/ci/test-squid-boot-race.sh (PR #56 Attempt 1, Rerun grün, Test nicht abgeschwächt)");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("H4 expliziter Forward-Proxy 3128 = vorbestehendes Intercept-Verhalten");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("Alle 4.6.9-Inhalte (Lokale DNS-Zonen, CoreDNS localzones, Admin-API/Backup/Diagnose, UI-Tab)");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("4.6.8, 4.6.7, 4.6.6 sowie 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten");
        expect(enSplash.TOOLBAR.TITLE).toBe('eBlockerOS Release 4.6.10');
        expect(enSplash.MENU_LABEL).toBe('New in eBlockerOS 4.6.10');
        expect(deSplash.TOOLBAR.TITLE).toBe('Neues eBlockerOS Release 4.6.10');
        expect(deSplash.MENU_LABEL).toBe('Neu in eBlockerOS 4.6.10');
        const enMessages = (sharedEn as any).SHARED.MESSAGES;
        const deMessages = (sharedDe as any).SHARED.MESSAGES;
        for (const messages of [enMessages, deMessages]) {
            for (const key of ['MESSAGE_RELEASE_NOTES_CONTENT', 'MESSAGE_PATCH_RELEASE_NOTES_CONTENT']) {
                for (const v of ['4.6.10', '4.6.9', '4.6.8', '4.6.7', '4.6.6', '4.6.5', '4.6.4', '4.6.3', '4.6.2', '4.6.1']) {
                    expect(messages[key]).toContain(v);
                }
            }
            expect(messages.MESSAGE_RELEASE_NOTES_URL).toBe(releaseUrl);
            expect(messages.MESSAGE_PATCH_RELEASE_NOTES_URL).toBe(releaseUrl);
            expect(messages.MESSAGE_RELEASE_NOTES_URL).not.toContain('v4.6.9');
            expect(messages.MESSAGE_PATCH_RELEASE_NOTES_URL).not.toContain('v4.6.9');
        }
        for (const key of ['MESSAGE_RELEASE_NOTES_CONTENT', 'MESSAGE_PATCH_RELEASE_NOTES_CONTENT']) {
            expect(enMessages[key]).toContain('New in eBlockerOS 4.6.10');
            expect(enMessages[key]).toContain("security hardening across the local eBlocker services");
            expect(enMessages[key]).toContain("binds exclusively to 127.0.0.1:1344 by default (icapBindAddress");
            expect(enMessages[key]).toContain("NNP-neutral profile for icapserver");
            expect(enMessages[key]).toContain("systemd 252 implicitly applies PR_SET_NO_NEW_PRIVS");
            expect(enMessages[key]).toContain("setuid-root script_wrapper helpers would otherwise fail");
            expect(enMessages[key]).toContain("systemctl is-active/reload with /run/squid.pid and service fallback instead of pidof/procfs");
            expect(enMessages[key]).toContain("httpd_suppress_version_string on and reply_header_access Server deny all");
            expect(enMessages[key]).toContain("hide-identity/hide-version yes");
            expect(enMessages[key]).toContain("/etc/sysctl.d/90-eblocker-hardening.conf");
            expect(enMessages[key]).toContain("kernel.kptr_restrict=1, kernel.yama.ptrace_scope=1, kernel.kexec_load_disabled=1 and net.core.bpf_jit_harden=2");
            expect(enMessages[key]).toContain("net.ipv4.conf.all.rp_filter=0");
            expect(enMessages[key]).toContain("OpenSSH Bookworm backport is updated to 10.7p2");
            expect(enMessages[key]).toContain("1:10.7p2-1+deb12u0.eblocker1");
            expect(enMessages[key]).toContain("eblocker-coredns is rebuilt as 0.9-12");
            expect(enMessages[key]).toContain("CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3");
            expect(enMessages[key]).toContain("The first hardening dev build failed on VM106 in H1 (icapserver startup), H2 (Squid reload) and H3 (Server header)");
            expect(enMessages[key]).toContain("commit 11a81e2d fixed them");
            expect(enMessages[key]).toContain("retest passed 140/140");
            expect(enMessages[key]).toContain("OpenSSH 10.7p2 passed 41/41 (client/common only, no sshd/port 22) with rollback to 10.6p2");
            expect(enMessages[key]).toContain("DNS over TCP/53 for clients is fixed as well");
            expect(enMessages[key]).toContain("redirect client DNS over both UDP and TCP port 53 to CoreDNS 5300 (IPv4 and IPv6)");
            expect(enMessages[key]).toContain("Direct client TCP/53 queries and the client's TC-bit retry after a large UDP answer work again");
            expect(enMessages[key]).toContain("previously only UDP/53 was DNATed and direct TCP/53 was refused; pre-existing UDP-only DNAT, field-test feedback 4.6.9");
            expect(enMessages[key]).toContain("views, domainfilter/filterstats, hosts, blocklists, localzones, cache and forward apply over TCP as well");
            expect(enMessages[key]).toContain("Upstream TCP fallback (localzones on TC or for TCP clients; CoreDNS forward UDP-with-TCP fallback) already existed and is separate from the client TCP/53 path");
            expect(enMessages[key]).toContain("connections refused before CoreDNS (for example an unreachable DNS port or refused TCP connection) are not counted");
            expect(enMessages[key]).toContain("IPv6 host rules are added dynamically, ::1:53 still has no IPv6 loopback OUTPUT rule");
            expect(enMessages[key]).toContain("tun33/Tor/VPN views are covered by unit/golden/Go tests but were not live-tested");
            expect(enMessages[key]).toContain("DoT/DoQ 853 stays blocked and Tor DNSPort 9053 stays UDP-only");
            expect(enMessages[key]).toContain("The VM106 dev build passed 74/74 checks with clean rollback to 4.6.9");
            expect(enMessages[key]).toContain("All 4.6.9 contents (local DNS zones with per-zone forwarding, CoreDNS localzones plugin, admin API/backup/diagnostics and the Local DNS zones UI tab)");
            expect(enMessages[key]).toContain("4.6.8 (Controlbar readable/decoded/masked blocked URLs, Squid missing_content_type ACL fix)");
            expect(enMessages[key]).toContain("4.6.7 (download protection gate through Squid RESPMOD/QUIC, Controlbar blocked-request details)");
            expect(enMessages[key]).toContain("4.6.6 (WebSocket/WebTransport handshake fix) and 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included");
            expect(enMessages[key]).not.toContain('New in eBlockerOS 4.6.9');
            expect(enMessages[key]).not.toContain('local DNS zones can now be forwarded per zone to a resolver in your local network');
            expect(deMessages[key]).toContain('Neu in eBlockerOS 4.6.10');
            expect(deMessages[key]).toContain("Sicherheits-Härtung der lokalen eBlocker-Dienste");
            expect(deMessages[key]).toContain("bindet standardmäßig ausschließlich an 127.0.0.1:1344 (icapBindAddress");
            expect(deMessages[key]).toContain("NNP-neutrales Profil für icapserver");
            expect(deMessages[key]).toContain("systemd 252 bei den strengeren Sandbox-Direktiven implizit PR_SET_NO_NEW_PRIVS setzt");
            expect(deMessages[key]).toContain("setuid-root script_wrapper-Helfer sonst scheitern");
            expect(deMessages[key]).toContain("systemctl is-active/reload mit /run/squid.pid- und service-Fallback statt pidof/procfs");
            expect(deMessages[key]).toContain("httpd_suppress_version_string on und reply_header_access Server deny all");
            expect(deMessages[key]).toContain("hide-identity/hide-version yes");
            expect(deMessages[key]).toContain("/etc/sysctl.d/90-eblocker-hardening.conf");
            expect(deMessages[key]).toContain("kernel.kptr_restrict=1, kernel.yama.ptrace_scope=1, kernel.kexec_load_disabled=1 und net.core.bpf_jit_harden=2");
            expect(deMessages[key]).toContain("net.ipv4.conf.all.rp_filter=0");
            expect(deMessages[key]).toContain("OpenSSH-Bookworm-Backport ist auf 10.7p2 aktualisiert");
            expect(deMessages[key]).toContain("1:10.7p2-1+deb12u0.eblocker1");
            expect(deMessages[key]).toContain("eblocker-coredns wird als 0.9-12 neu gebaut");
            expect(deMessages[key]).toContain("CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3");
            expect(deMessages[key]).toContain("Der erste Härtungs-Dev-Build scheiterte auf VM106 an H1 (icapserver-Start), H2 (Squid-Reload) und H3 (Server-Header)");
            expect(deMessages[key]).toContain("Commit 11a81e2d behob alle drei");
            expect(deMessages[key]).toContain("der Retest bestand 140/140");
            expect(deMessages[key]).toContain("OpenSSH 10.7p2 bestand 41/41 (nur Client/Common, kein sshd/Port 22) mit Rollback auf 10.6p2");
            expect(deMessages[key]).toContain("DNS über TCP/53 für Clients ist ebenfalls behoben");
            expect(deMessages[key]).toContain("leiten Client-DNS jetzt über UDP und TCP Port 53 an CoreDNS 5300 um (IPv4 und IPv6)");
            expect(deMessages[key]).toContain("Direkte Client-TCP/53-Anfragen und der TC-Bit-Retry des Clients nach einer großen UDP-Antwort funktionieren wieder");
            expect(deMessages[key]).toContain("zuvor wurde nur UDP/53 per DNAT umgeleitet und direkte TCP/53-Verbindungen wurden abgewiesen; vorbestehendes UDP-only-DNAT, Feldtest-Feedback 4.6.9");
            expect(deMessages[key]).toContain("Views, domainfilter/filterstats, hosts, Blocklisten, localzones, Cache und forward gelten auch über TCP");
            expect(deMessages[key]).toContain("Der Upstream-TCP-Fallback (localzones bei TC oder für TCP-Clients; CoreDNS-forward UDP-mit-TCP-Fallback) existierte bereits und ist vom Client-TCP/53-Pfad getrennt");
            expect(deMessages[key]).toContain("vor CoreDNS abgewiesene Verbindungen (z. B. nicht erreichbarer DNS-Port oder abgelehnte TCP-Verbindung) werden nicht gezählt");
            expect(deMessages[key]).toContain("IPv6-Hostregeln werden dynamisch ergänzt, ::1:53 hat weiterhin keine IPv6-Loopback-OUTPUT-Regel");
            expect(deMessages[key]).toContain("tun33-/Tor-/VPN-Views sind durch Unit-/Golden-/Go-Tests abgedeckt, aber nicht live getestet");
            expect(deMessages[key]).toContain("DoT/DoQ 853 bleibt gesperrt und Tor-DNSPort 9053 bleibt bei deaktivierter DNS-Firewall UDP-only");
            expect(deMessages[key]).toContain("Der VM106-Dev-Build bestand 74/74 Checks mit sauberem Rollback auf 4.6.9");
            expect(deMessages[key]).toContain("Alle 4.6.9-Inhalte (Lokale DNS-Zonen mit zonenbezogener Weiterleitung, CoreDNS-Plugin localzones, Admin-API/Backup/Diagnose und UI-Tab „Lokale DNS-Zonen“)");
            expect(deMessages[key]).toContain("4.6.8 (Controlbar blockierte Aufrufe lesbar/dekodiert/maskiert, Squid-ACL missing_content_type)");
            expect(deMessages[key]).toContain("4.6.7 (Downloadschutz-Gate über Squid RESPMOD/QUIC, Controlbar-Detailanzeige blockierter URLs)");
            expect(deMessages[key]).toContain("4.6.6 (WebSocket-/WebTransport-Handshake-Fix) sowie 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten");
            expect(deMessages[key]).not.toContain('Neu in eBlockerOS 4.6.9');
            expect(deMessages[key]).not.toContain('Lokale DNS-Zonen lassen sich jetzt je Zone gezielt an einen Resolver im lokalen Netz weiterleiten');
        }
    });

    it('creates translated messages with English fallback and merged shared messages', () => {
        const en = createI18n(settingsMessages, 'en');
        const de = createI18n(settingsMessages, 'de');
        expect(en.t('ADMINCONSOLE.TABLE.SEARCH_LABEL')).toBe('Search...');
        expect(de.t('ADMINCONSOLE.TABLE.SEARCH_LABEL')).toBe('Suche...');
        expect(en.t('SHARED.LOGOUT.LABEL')).toBe('Log out');
        expect(de.t('SHARED.LOGOUT.LABEL')).toBe('Abmelden');
        expect(en.has('ADMINCONSOLE.STATUS.LABEL')).toBe(true);
        expect(en.has('ADMINCONSOLE.DOES_NOT_EXIST')).toBe(false);
        expect(en.t('ADMINCONSOLE.DOES_NOT_EXIST')).toBe('ADMINCONSOLE.DOES_NOT_EXIST');
        expect(en.t('ADMINCONSOLE.DIALOG.PASSWORD.QUALITY.STRONG')).toBe('Strong');
        expect(de.t('ADMINCONSOLE.DIALOG.PASSWORD.QUALITY.STRONG')).toBe('Stark');
        expect(en.t('ADMINCONSOLE.TABLE.PAGINATOR.NEXT')).toBe('Next');
        expect(de.t('ADMINCONSOLE.TABLE.PAGINATOR.PREVIOUS')).toBe('Zurück');
        en.setLanguage('de-DE');
        expect(en.locale.value).toBe('de');
        en.setLanguage('fr');
        expect(en.locale.value).toBe('en');
    });

    it('formats select/plural rules, nested translate placeholders and parameter paths', () => {
        expect(formatMessage('Hello {name}', { name: 'World' })).toBe('Hello World');
        expect(formatMessage('{{name}} and {name}', { name: 'A' })).toBe('A and A');
        expect(formatMessage('{count, select, 0{No items} 1{One item} other{{count} items}}', { count: 0 })).toBe('No items');
        expect(formatMessage('{count, select, 0{No items} 1{One item} other{{count} items}}', { count: 1 })).toBe('One item');
        expect(formatMessage('{count, select, 0{No items} 1{One item} other{{count} items}}', { count: 5 })).toBe('5 items');
        expect(formatMessage('{num, select, 1{one} other{many}}', {})).toBe('many');
        expect(formatMessage('Missing {value}', {})).toBe('Missing {value}');
        expect(formatMessage('Nested {a.b}', { a: { b: 'ok' } })).toBe('Nested ok');
        expect(formatMessage("{{'ADMINCONSOLE.TABLE.EDIT' | translate}}", {}, (key) => key === 'ADMINCONSOLE.TABLE.EDIT' ? 'Edit' : undefined))
            .toBe('Edit');
        expect(formatMessage('{{key | translate}}', { key: 'SHARED.LOGOUT.LABEL' }, (key) => key === 'SHARED.LOGOUT.LABEL' ? 'Log out' : undefined))
            .toBe('Log out');
        expect(formatMessage("{{ 'ITEM.' + itemId | translate }} '{{itemName}}' could not be restored.", { itemId: 'VPN_PROFILE', itemName: 'A' }, (key) => key === 'ITEM.VPN_PROFILE' ? 'The VPN profile' : undefined))
            .toBe("The VPN profile 'A' could not be restored.");
        const messages = {
            en: { A: { B: 'English {x}' }, NESTED: "Run {{'A.B' | translate}}", SELECT: '{n, select, 1{one} other{many}} {x}' },
            de: { A: { B: 'Deutsch {x}' } }
        };
        expect(translateMessage(messages, 'de', 'A.B', { x: 2 })).toBe('Deutsch 2');
        expect(translateMessage(messages, 'de', 'NESTED', { x: 3 })).toBe('Run Deutsch 3');
        expect(translateMessage(messages, 'en', 'SELECT', { n: 1, x: '!' })).toBe('one !');
        expect(translateMessage(messages, 'en', 'MISSING')).toBe('MISSING');
    });

    it('renders only whitelisted rich-text tags without v-html and hardens links', () => {
        const wrapper = mount(SafeRichText, {
            props: {
                tag: 'div',
                text: 'Hello <b>bold</b> <strong>strong</strong> <i>italic</i><br><a href="https://example.org" onclick="evil()">link</a>' +
                    '<script>window.__evil = true</script><img src=x onerror="window.__evil=true">' +
                    '<a href="javascript:alert(1)">bad</a><a href="/local">local</a>' +
                    '<a href="#!/https/trustedapps/9997" target="_blank">hash</a>' +
                    '<ol start="3"><li>third</li></ol>'
            }
        });
        expect(wrapper.element.tagName).toBe('DIV');
        expect(wrapper.find('b').text()).toBe('bold');
        expect(wrapper.find('strong').text()).toBe('strong');
        expect(wrapper.find('i').text()).toBe('italic');
        expect(wrapper.find('br').exists()).toBe(true);
        expect(wrapper.find('script').exists()).toBe(false);
        expect(wrapper.find('img').exists()).toBe(false);
        expect(wrapper.html()).not.toContain('onclick');
        expect(wrapper.html()).not.toContain('onerror');
        expect(wrapper.html()).not.toContain('javascript:');
        const links = wrapper.findAll('a');
        expect(links).toHaveLength(3);
        expect(links[0].attributes('href')).toBe('https://example.org');
        expect(links[0].attributes('target')).toBe('_blank');
        expect(links[0].attributes('rel')).toBe('noopener noreferrer');
        expect(links[1].attributes('href')).toBe('/local');
        expect(links[1].attributes('target')).toBe('_blank');
        expect(links[1].attributes('rel')).toBe('noopener noreferrer');
        expect(links[2].attributes('href')).toBe('#!/https/trustedapps/9997');
        expect(links[2].attributes('target')).toBeUndefined();
        expect(links[2].attributes('rel')).toBeUndefined();
        expect(wrapper.find('ol').attributes('start')).toBe('3');
        expect(wrapper.text()).toContain('bad');

        const plain = mount(SafeRichText, { props: { text: 'Plain & simple <not allowed>' } });
        expect(plain.text()).toContain('Plain');
        expect(plain.find('not').exists()).toBe(false);
        const empty = mount(SafeRichText, { props: { text: '' } });
        expect(empty.text()).toBe('');
        const amp = mount(SafeRichText, { props: { tag: 'p', text: 'A &amp; B &lt; C' } });
        expect(amp.text()).toBe('A & B < C');
    });

    it('renders rich-text information dialogs only when opted in', async () => {
        const i18n = createI18n(settingsMessages, 'en');
        const dialog = new DialogController();
        const dialogService = new DialogService(dialog);
        const ctx = { i18n, dialog, dialogService } as unknown as SettingsContext;
        const host = mount(DialogHost, {
            global: { provide: { [settingsContextKey]: ctx } }
        });

        const rich = dialogService.information({
            titleText: 'Rich help',
            textKeys: [
                'HELP_ICON.MOBILE.OVERVIEW.P2',
                'HELP_ICON.FILTER.STATUS.OVERVIEW.P3',
                'ADMINCONSOLE.SSL_STATUS.LABEL_TEXT_OFF'
            ],
            richText: true
        });
        await nextTick();
        await nextTick();
        const richText = host.find('.settings-dialog-content').text();
        expect(host.find('.settings-dialog-content b').text()).toBe('settings');
        expect(richText).not.toContain('<b>');
        expect(richText).not.toContain('</b>');
        expect(richText).not.toContain('<a');
        expect(richText).not.toContain('<br');
        const helpLink = host.find('.settings-dialog-content a[href="https://eBlocker.org/docs/easylist-format"]');
        expect(helpLink.exists()).toBe(true);
        expect(helpLink.attributes('target')).toBe('_blank');
        expect(helpLink.attributes('rel')).toBe('noopener noreferrer');
        expect(host.findAll('.settings-dialog-content br').length).toBeGreaterThanOrEqual(1);
        expect(host.find('.settings-dialog-content a[href^="https://eblocker.org/docs/which-functions"]').exists()).toBe(true);
        dialog.cancelAll();
        await expect(rich).rejects.toBe('cancel');
        await nextTick();
        expect(host.find('.settings-dialog').exists()).toBe(false);

        const plain = dialogService.information({
            titleText: 'Plain help',
            textKeys: ['HELP_ICON.MOBILE.OVERVIEW.P2']
        });
        await nextTick();
        await nextTick();
        const plainText = host.find('.settings-dialog-content').text();
        expect(host.find('.settings-dialog-content b').exists()).toBe(false);
        expect(plainText).toContain('<b>settings</b>');
        dialog.cancelAll();
        await expect(plain).rejects.toBe('cancel');
        host.unmount();
    });

    it('filters missing legacy help keys and opens valid rich-text help dialogs', async () => {
        const i18n = createI18n(settingsMessages, 'en');
        const dialog = new DialogController();
        const dialogService = new DialogService(dialog);
        const ctx = { i18n, dialog, dialogService } as unknown as SettingsContext;
        const wrapper = mount(HelpIcon, {
            props: { template: 'app/components/system/diagnostics/help-diagnostics.template.html' },
            global: { provide: { [settingsContextKey]: ctx } }
        });
        await wrapper.get('button').trigger('click');
        expect(dialog.entries).toHaveLength(1);
        const props = dialog.entries[0].props;
        expect(props.titleKey).toBe('HELP_ICON.SYSTEM.DIAGNOSTICS.OVERVIEW.TITLE');
        expect(Array.isArray(props.textKeys)).toBe(true);
        expect(props.textKeys).not.toContain('HELP_ICON.SYSTEM.DIAGNOSTICS.OVERVIEW.P2');
        expect(props.textKeys.every((key: string) => i18n.has(key))).toBe(true);
        expect(props.richText).toBe(true);
        dialog.cancelAll();

        const inline = mount(HelpInline, {
            props: { template: 'app/components/filters/advanced/help-filters-web-rtc.template.html' },
            global: { provide: { [settingsContextKey]: ctx } }
        });
        await inline.get('button').trigger('click');
        expect(dialog.entries).toHaveLength(1);
        expect(dialog.entries[0].props.textKeys.every((key: string) => i18n.has(key))).toBe(true);
        expect(dialog.entries[0].props.richText).toBe(true);
    });

    it('ships generated help and open source license data', () => {
        expect(Object.keys(helpContent).length).toBeGreaterThanOrEqual(40);
        expect(helpContent['system/diagnostics/help-diagnostics.template.html'].titleKey)
            .toBe('HELP_ICON.SYSTEM.DIAGNOSTICS.OVERVIEW.TITLE');
        expect(helpContent['dns/status/help-dns-status.template.html'].keys).toEqual(expect.arrayContaining([
            'HELP_ICON.DNS.STATUS.OVERVIEW.P_SECURE_TEXT',
            'HELP_ICON.DNS.STATUS.OVERVIEW.P_ENCRYPTED'
        ]));
        const en = createI18n(settingsMessages, 'en');
        const de = createI18n(settingsMessages, 'de');
        expect(en.has('HELP_ICON.DNS.STATUS.OVERVIEW.P_SECURE_TEXT')).toBe(true);
        expect(de.has('HELP_ICON.DNS.STATUS.OVERVIEW.P_ENCRYPTED')).toBe(true);
        expect(en.has('ADMINCONSOLE.DNS_STATUS.BYPASS_HINT')).toBe(true);
        expect(de.has('ADMINCONSOLE.DNS_STATUS.BYPASS_HINT')).toBe(true);
        expect(de.t('ADMINCONSOLE.DNS_SERVER.LABEL_DOT')).toBe('DoT-Server');
        const dashboard = createI18n(dashboardMessages, 'en');
        expect(dashboard.has('CONNECTION_TEST.CARD.RESULT.EXPLANATION.SECURE_DNS_DOH')).toBe(true);
        expect(dashboard.has('CONNECTION_TEST.CARD.RESULT.EXPLANATION.DNS_OVER_TLS_VPN')).toBe(true);
        expect(openSourceLicenseTables.java.length).toBeGreaterThan(50);
        expect(openSourceLicenseTables.ccpp.length).toBeGreaterThan(2);
        expect(openSourceLicenseTables.javascript.length).toBeGreaterThanOrEqual(1);
        expect(openSourceLicenseTables.ruby.length).toBeGreaterThan(10);
        expect(openSourceLicenseTables.debian.length).toBeGreaterThan(400);
        expect(openSourceLicenseTables.debian[1][0].text).toBe('adduser');
        expect(Array.isArray(openSourceLicenseTables.ruby[1])).toBe(true);
        expect(openSourceLicenseTables.java[1].some((cell) => cell.href && cell.href.startsWith('http'))).toBe(true);
    });
});
