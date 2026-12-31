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

    it('publishes matching 4.6.12 splash and message-center release-notes metadata', () => {
        const releaseUrl = 'https://github.com/shedowe19/eblocker/releases/tag/v4.6.12';
        const enSplash = (enSettings as any).ADMINCONSOLE.SPLASH_SCREEN;
        const deSplash = (deSettings as any).ADMINCONSOLE.SPLASH_SCREEN;
        for (const splash of [enSplash, deSplash]) {
            expect(splash.CARD.TITLE).toBe('eBlockerOS Release 4.6.12');
            expect(splash.CARD.TITLE).not.toContain('4.6.11');
            for (const v of ['4.6.12', '4.6.11', '4.6.10', '4.6.9', '4.6.8', '4.6.7', '4.6.6', '4.6.5', '4.6.4', '4.6.3', '4.6.2', '4.6.1']) {
                expect(splash.CARD.INTRO).toContain(v);
            }
            expect(splash.CARD.LINK_TEXT).toBe('Release Notes');
            expect(splash.CARD.LINK_URL).toBe(releaseUrl);
            expect(splash.CARD.LINK_URL).not.toContain('v4.6.11');
            expect(splash.CARD.LINK_URL).not.toContain('v4.6.10');
            for (const key of ['LI_1', 'LI_2', 'LI_3']) {
                expect(splash.CARD.HIGHLIGHTS[key]).toContain('<strong>');
            }
            expect(Object.keys(splash.CARD.HIGHLIGHTS).filter((key) => key.startsWith('LI_')).sort()).toEqual(['LI_1', 'LI_2', 'LI_3']);
        }
        expect(enSplash.CARD.INTRO).toContain("boot-time root/SSH lockdown guard for Developer Mode");
        expect(enSplash.CARD.INTRO).toContain("eblocker-developer-guard.service");
        expect(enSplash.CARD.INTRO).toContain("Type=oneshot, DefaultDependencies=no");
        expect(enSplash.CARD.INTRO).toContain("Before=sysinit.target ssh.service ssh.socket");
        expect(enSplash.CARD.INTRO).toContain("developer_boot_guard");
        expect(enSplash.CARD.INTRO).toContain("outside the icapserver sandbox");
        expect(enSplash.CARD.INTRO).toContain("developer-signing-public.pem");
        expect(enSplash.CARD.INTRO).toContain("registration.properties");
        expect(enSplash.CARD.INTRO).toContain("eb1.[payload].[signature]");
        expect(enSplash.CARD.INTRO).toContain("v=1, kid=1, non-empty jti");
        expect(enSplash.CARD.INTRO).toContain("64-byte Ed25519 signature via openssl pkeyutl -verify -rawin");
        expect(enSplash.CARD.INTRO).toContain("fail closed into lockdown");
        expect(enSplash.CARD.INTRO).toContain("developer_shadow_lock");
        expect(enSplash.CARD.INTRO).toContain("/etc/shadow and /etc/shadow- to !");
        expect(enSplash.CARD.INTRO).toContain("atomic rewrite, owner and mode preserved");
        expect(enSplash.CARD.INTRO).toContain("/root/.ssh/authorized_keys*");
        expect(enSplash.CARD.INTRO).toContain("developer SSH drop-in and /etc/ssh/eblocker-developer/authorized_keys*");
        expect(enSplash.CARD.INTRO).toContain("systemctl disable --now");
        expect(enSplash.CARD.INTRO).toContain("leaves root and SSH unchanged");
        expect(enSplash.CARD.INTRO).toContain("deactivation and factory reset also remove the hash");
        expect(enSplash.CARD.INTRO).toContain("runtime systemctl start ssh as root while inactive is corrected at the next boot");
        expect(enSplash.CARD.INTRO).toContain("All 4.6.11 contents");
        expect(enSplash.CARD.INTRO).toContain("https://apt-eblocker.clawsucht.eu/license/");
        expect(enSplash.CARD.INTRO).toContain("302 to /license/admin");
        expect(enSplash.CARD.INTRO).toContain("4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included");
        expect(enSplash.CARD.INTRO).not.toContain('eBlockerOS 4.6.11: Developer Mode for the eBlocker');
        expect(enSplash.CARD.INTRO).not.toContain('Activation runs online against the new license service on the APT host');
        expect(enSplash.CARD.INTRO).not.toContain('security hardening across the local eBlocker services');
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("Boot-time guard: offline verification and fail-closed root/SSH lockdown");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("eblocker-developer-guard.service is packaged in eblocker-icapserver");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("enabled by the eblocker-icapserver and eblocker-baseconfig postinst");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("Fail-closed cases");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("bash wrapper still locks down if python3/openssl are missing");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("/etc/shadow and /etc/shadow- to !");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("developer_root_lock was switched to developer_shadow_lock");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("DeveloperPrivilegedService.teardown()");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("Live verification on VM106: 33/33 PASS and exact rollback to 4.6.11");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("4.6.11~dev20261231");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("PR #62, merge 750bec2c, feature commit 3548c364");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("install/reboot 11/11");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("activation-missing -> lockdown enforced");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("default inactive posture and tamper 6/6");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("both shadow root fields !");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("fail-closed 4/4");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("active positive and deactivation 7/7");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("rollback 5/5");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("counts 16/18/8/19/14/7");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("0 App/Journal ERROR");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("No product defects found");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("All 4.6.11 contents retained, verification and no new 4.6.12 images");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("Developer Mode and license service (PR #58, merge 2fbe6af4");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("license-domain follow-up (PR #60, merge 3fd859b0");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("https://apt-eblocker.clawsucht.eu/license/");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("GET /license/ redirects with 302 to /license/admin");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("Maven 3176 icapserver tests (0 failures/errors, 7 skipped)");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("DeveloperBootGuardPackagingTest (4 tests)");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("86 certificate-validator tests + baseconfig 0");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("Go license-server go test ./... and go vet ./... 129 PASS lines");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("Vitest 695/695 in 52 files");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("No new 4.6.12 VM/RPi images are built");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("the latest VM image remains 4.6.4 and the latest RPi image remains 4.6.8");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("OpenSSL (announced for 2026-01-26), sudo/glibc/polkit");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("CI timing flake tests/ci/test-squid-boot-race.sh");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("F2 backup import includeKeys=true SSL-context rebind and F3 UsersBackupProvider/importDevices side effects");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("All 4.6.11 contents");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).not.toContain('Developer Mode: activation against the license service with rotating key and Ed25519 token');
        expect(deSplash.CARD.INTRO).toContain("Boot-Zeit-Schutz (Guard) für Root/SSH im Developer Mode");
        expect(deSplash.CARD.INTRO).toContain("eblocker-developer-guard.service");
        expect(deSplash.CARD.INTRO).toContain("Type=oneshot, DefaultDependencies=no");
        expect(deSplash.CARD.INTRO).toContain("Before=sysinit.target ssh.service ssh.socket");
        expect(deSplash.CARD.INTRO).toContain("developer_boot_guard");
        expect(deSplash.CARD.INTRO).toContain("außerhalb der icapserver-Sandbox");
        expect(deSplash.CARD.INTRO).toContain("developer-signing-public.pem");
        expect(deSplash.CARD.INTRO).toContain("registration.properties");
        expect(deSplash.CARD.INTRO).toContain("eb1.[payload].[signature]");
        expect(deSplash.CARD.INTRO).toContain("v=1, kid=1, nicht-leere jti");
        expect(deSplash.CARD.INTRO).toContain("64-Byte-Ed25519-Signatur via openssl pkeyutl -verify -rawin");
        expect(deSplash.CARD.INTRO).toContain("fail-closed");
        expect(deSplash.CARD.INTRO).toContain("developer_shadow_lock");
        expect(deSplash.CARD.INTRO).toContain("/etc/shadow und /etc/shadow-");
        expect(deSplash.CARD.INTRO).toContain("atomar auf ! setzt (Besitzer und Rechte bleiben erhalten)");
        expect(deSplash.CARD.INTRO).toContain("/root/.ssh/authorized_keys*");
        expect(deSplash.CARD.INTRO).toContain("Developer-SSH-Drop-in und /etc/ssh/eblocker-developer/authorized_keys*");
        expect(deSplash.CARD.INTRO).toContain("systemctl disable --now");
        expect(deSplash.CARD.INTRO).toContain("bleiben Root und SSH unverändert");
        expect(deSplash.CARD.INTRO).toContain("Deaktivierung und Factory-Reset den Hash entfernen");
        expect(deSplash.CARD.INTRO).toContain("systemctl start ssh als Root im laufenden Betrieb bei inaktivem Developer Mode wird erst beim nächsten Boot korrigiert");
        expect(deSplash.CARD.INTRO).toContain("Alle 4.6.11-Inhalte");
        expect(deSplash.CARD.INTRO).toContain("https://apt-eblocker.clawsucht.eu/license/");
        expect(deSplash.CARD.INTRO).toContain("302 auf /license/admin");
        expect(deSplash.CARD.INTRO).toContain("4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten");
        expect(deSplash.CARD.INTRO).not.toContain('eBlockerOS 4.6.11: Developer Mode (Entwicklermodus) für den eBlocker');
        expect(deSplash.CARD.INTRO).not.toContain('Die Aktivierung erfolgt online gegen den neuen Lizenzdienst auf dem APT-Host');
        expect(deSplash.CARD.INTRO).not.toContain('Sicherheits-Härtung der lokalen eBlocker-Dienste');
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("Boot-Zeit-Guard: Offline-Prüfung und fail-closed Root/SSH-Lockdown");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("eblocker-developer-guard.service wird im Paket eblocker-icapserver mitgeliefert");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("postinst von eblocker-icapserver und eblocker-baseconfig");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("Fail-closed-Fälle");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("Bash-Wrapper sperrt auch dann, wenn python3/openssl fehlen");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("/etc/shadow und /etc/shadow- auf !");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("developer_root_lock wurde auf developer_shadow_lock");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("DeveloperPrivilegedService.teardown()");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("Live-Verifikation auf VM106: 33/33 PASS und exakter Rollback auf 4.6.11");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("4.6.11~dev20261231");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("PR #62, Merge 750bec2c, Feature-Commit 3548c364");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("Installation/Reboot 11/11");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("activation-missing -> lockdown enforced");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("Standard-Inaktiv-Posture und Tamper 6/6");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("beide Shadow-Root-Felder !");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("Fail-closed 4/4");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("aktive Positivprobe und Deaktivierung 7/7");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("Rollback 5/5");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("Zählwerte 16/18/8/19/14/7");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("0 App-/Journal-ERROR");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("Keine Produktfehler gefunden");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Alle 4.6.11-Inhalte erhalten, Verifiziertes und keine neuen 4.6.12-Images");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Developer Mode und Lizenzdienst (PR #58, Merge 2fbe6af4");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Lizenz-Domain-Follow-up (PR #60, Merge 3fd859b0");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("https://apt-eblocker.clawsucht.eu/license/");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("GET /license/ leitet mit 302 auf /license/admin um");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Maven 3176 icapserver-Tests (0 Fehler, 7 übersprungen)");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("DeveloperBootGuardPackagingTest (4 Tests)");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("86 certificate-validator-Tests + baseconfig 0");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Go license-server go test ./... und go vet ./... 129 PASS-Zeilen");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Vitest 695/695 in 52 Dateien");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Für 4.6.12 werden keine neuen VM-/RPi-Images gebaut");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("letztes VM-Image bleibt 4.6.4, letztes RPi-Image bleibt 4.6.8");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("OpenSSL (angekündigt für 2026-01-26), sudo/glibc/polkit");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("CI-Timing-Flake tests/ci/test-squid-boot-race.sh");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("F2-Backup-Import includeKeys=true/SSL-Context-Rebind und F3 UsersBackupProvider/importDevices-Seiteneffekte");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Alle 4.6.11-Inhalte");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).not.toContain('Developer Mode: Aktivierung gegen den Lizenzdienst mit rotierendem Schlüssel und Ed25519-Token');
        expect(enSplash.TOOLBAR.TITLE).toBe('eBlockerOS Release 4.6.12');
        expect(enSplash.MENU_LABEL).toBe('New in eBlockerOS 4.6.12');
        expect(deSplash.TOOLBAR.TITLE).toBe('Neues eBlockerOS Release 4.6.12');
        expect(deSplash.MENU_LABEL).toBe('Neu in eBlockerOS 4.6.12');
        const enMessages = (sharedEn as any).SHARED.MESSAGES;
        const deMessages = (sharedDe as any).SHARED.MESSAGES;
        for (const messages of [enMessages, deMessages]) {
            for (const key of ['MESSAGE_RELEASE_NOTES_CONTENT', 'MESSAGE_PATCH_RELEASE_NOTES_CONTENT']) {
                for (const v of ['4.6.12', '4.6.11', '4.6.10', '4.6.9', '4.6.8', '4.6.7', '4.6.6', '4.6.5', '4.6.4', '4.6.3', '4.6.2', '4.6.1']) {
                    expect(messages[key]).toContain(v);
                }
            }
            expect(messages.MESSAGE_RELEASE_NOTES_URL).toBe(releaseUrl);
            expect(messages.MESSAGE_PATCH_RELEASE_NOTES_URL).toBe(releaseUrl);
            expect(messages.MESSAGE_RELEASE_NOTES_URL).not.toContain('v4.6.11');
            expect(messages.MESSAGE_RELEASE_NOTES_URL).not.toContain('v4.6.10');
            expect(messages.MESSAGE_PATCH_RELEASE_NOTES_URL).not.toContain('v4.6.11');
            expect(messages.MESSAGE_PATCH_RELEASE_NOTES_URL).not.toContain('v4.6.10');
        }
        for (const key of ['MESSAGE_RELEASE_NOTES_CONTENT', 'MESSAGE_PATCH_RELEASE_NOTES_CONTENT']) {
            expect(enMessages[key]).toContain("New in eBlockerOS 4.6.12");
            expect(enMessages[key]).toContain("boot-time Developer Mode guard for root and SSH");
            expect(enMessages[key]).toContain("eblocker-developer-guard.service");
            expect(enMessages[key]).toContain("developer_boot_guard");
            expect(enMessages[key]).toContain("developer-signing-public.pem");
            expect(enMessages[key]).toContain("registration.properties");
            expect(enMessages[key]).toContain("eb1.[payload].[signature]");
            expect(enMessages[key]).toContain("developer_shadow_lock");
            expect(enMessages[key]).toContain("/etc/shadow and /etc/shadow- to !");
            expect(enMessages[key]).toContain("hash removed, owner/mode preserved");
            expect(enMessages[key]).toContain("ssh.service and ssh.socket");
            expect(enMessages[key]).toContain("fail closed");
            expect(enMessages[key]).toContain("PR #62, merge 750bec2c, commit 3548c364");
            expect(enMessages[key]).toContain("33/33");
            expect(enMessages[key]).toContain("Maven 3176 icapserver tests (7 skipped)");
            expect(enMessages[key]).toContain("DeveloperBootGuardPackagingTest (4 tests)");
            expect(enMessages[key]).toContain("86 certificate-validator");
            expect(enMessages[key]).toContain("Vitest 695/695 in 52 files");
            expect(enMessages[key]).toContain("No new 4.6.12 VM/RPi images are built (latest VM 4.6.4, latest RPi 4.6.8; Pi off/not on site)");
            expect(enMessages[key]).toContain("All 4.6.11 contents");
            expect(enMessages[key]).toContain("https://apt-eblocker.clawsucht.eu/license/");
            expect(enMessages[key]).toContain("GET /license/ 302 to /license/admin");
            expect(enMessages[key]).toContain("4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included");
            expect(enMessages[key]).not.toContain('New in eBlockerOS 4.6.11');
            expect(enMessages[key]).not.toContain('New in eBlockerOS 4.6.10');
            expect(enMessages[key]).not.toContain('Developer Mode for the eBlocker');
            expect(enMessages[key]).not.toContain('security hardening across the local eBlocker services');
            expect(deMessages[key]).toContain("Neu in eBlockerOS 4.6.12");
            expect(deMessages[key]).toContain("Boot-Zeit-Guard für Root und SSH im Developer Mode");
            expect(deMessages[key]).toContain("eblocker-developer-guard.service");
            expect(deMessages[key]).toContain("developer_boot_guard");
            expect(deMessages[key]).toContain("developer-signing-public.pem");
            expect(deMessages[key]).toContain("registration.properties");
            expect(deMessages[key]).toContain("eb1.[payload].[signature]");
            expect(deMessages[key]).toContain("developer_shadow_lock");
            expect(deMessages[key]).toContain("/etc/shadow und /etc/shadow-");
            expect(deMessages[key]).toContain("auf ! (Hash entfernt, Besitzer/Rechte erhalten)");
            expect(deMessages[key]).toContain("ssh.service und ssh.socket");
            expect(deMessages[key]).toContain("fail-closed");
            expect(deMessages[key]).toContain("PR #62, Merge 750bec2c, Commit 3548c364");
            expect(deMessages[key]).toContain("33/33");
            expect(deMessages[key]).toContain("Maven 3176 icapserver-Tests (7 übersprungen)");
            expect(deMessages[key]).toContain("DeveloperBootGuardPackagingTest (4 Tests)");
            expect(deMessages[key]).toContain("86 certificate-validator");
            expect(deMessages[key]).toContain("Vitest 695/695 in 52 Dateien");
            expect(deMessages[key]).toContain("keine neuen 4.6.12 VM-/RPi-Images gebaut (letztes VM-Image 4.6.4, letztes RPi-Image 4.6.8; Pi aus/nicht vor Ort)");
            expect(deMessages[key]).toContain("Alle 4.6.11-Inhalte");
            expect(deMessages[key]).toContain("https://apt-eblocker.clawsucht.eu/license/");
            expect(deMessages[key]).toContain("302 auf /license/admin");
            expect(deMessages[key]).toContain("4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten");
            expect(deMessages[key]).not.toContain('Neu in eBlockerOS 4.6.11');
            expect(deMessages[key]).not.toContain('Neu in eBlockerOS 4.6.10');
            expect(deMessages[key]).not.toContain('Developer Mode (Entwicklermodus) für den eBlocker');
            expect(deMessages[key]).not.toContain('Sicherheits-Härtung der lokalen eBlocker-Dienste');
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
