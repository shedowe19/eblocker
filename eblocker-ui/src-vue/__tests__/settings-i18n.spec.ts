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

    it('publishes matching 4.6.11 splash and message-center release-notes metadata', () => {
        const releaseUrl = 'https://github.com/shedowe19/eblocker/releases/tag/v4.6.11';
        const enSplash = (enSettings as any).ADMINCONSOLE.SPLASH_SCREEN;
        const deSplash = (deSettings as any).ADMINCONSOLE.SPLASH_SCREEN;
        for (const splash of [enSplash, deSplash]) {
            expect(splash.CARD.TITLE).toBe('eBlockerOS Release 4.6.11');
            expect(splash.CARD.TITLE).not.toContain('4.6.10');
            for (const v of ['4.6.11', '4.6.10', '4.6.9', '4.6.8', '4.6.7', '4.6.6', '4.6.5', '4.6.4', '4.6.3', '4.6.2', '4.6.1']) {
                expect(splash.CARD.INTRO).toContain(v);
            }
            expect(splash.CARD.LINK_TEXT).toBe('Release Notes');
            expect(splash.CARD.LINK_URL).toBe(releaseUrl);
            expect(splash.CARD.LINK_URL).not.toContain('v4.6.10');
            for (const key of ['LI_1', 'LI_2', 'LI_3']) {
                expect(splash.CARD.HIGHLIGHTS[key]).toContain('<strong>');
            }
            expect(Object.keys(splash.CARD.HIGHLIGHTS).filter((key) => key.startsWith('LI_')).sort()).toEqual(['LI_1', 'LI_2', 'LI_3']);
        }
        expect(enSplash.CARD.INTRO).toContain("Developer Mode for the eBlocker");
        expect(enSplash.CARD.INTRO).toContain("container eblocker-license-server");
        expect(enSplash.CARD.INTRO).toContain("standard license FAMLFT with features WOL,BAS,PRO,FAM");
        expect(enSplash.CARD.INTRO).toContain("rotating 8-character developer key");
        expect(enSplash.CARD.INTRO).toContain("HMAC-SHA256 over the current and previous 60-second time step");
        expect(enSplash.CARD.INTRO).toContain("HttpOnly/Secure/SameSite=Strict session cookie");
        expect(enSplash.CARD.INTRO).toContain("Ed25519-signed, device-bound activation token without expiry");
        expect(enSplash.CARD.INTRO).toContain("POST /license/api/v1/developer/activate");
        expect(enSplash.CARD.INTRO).toContain("GET /license/healthz");
        expect(enSplash.CARD.INTRO).toContain("activation.json (0600 in a 0700 directory)");
        expect(enSplash.CARD.INTRO).toContain("under /opt/eblocker-icap/developer");
        expect(enSplash.CARD.INTRO).toContain("no device registry, heartbeat, statistics or server-side deactivation");
        expect(enSplash.CARD.INTRO).toContain("tabs Access, Logs & Debug, Services, Certificates and Tools");
        expect(enSplash.CARD.INTRO).toContain("fixed 100x30 PTY running /bin/login over a Jetty WebSocket");
        expect(enSplash.CARD.INTRO).toContain("one-time 30-second ticket");
        expect(enSplash.CARD.INTRO).toContain("15-minute idle timeout");
        expect(enSplash.CARD.INTRO).toContain("strict allowlisted developer_* helper scripts via script_wrapper");
        expect(enSplash.CARD.INTRO).toContain("https://apt-eblocker.clawsucht.eu/license/");
        expect(enSplash.CARD.INTRO).toContain("302 to /license/admin");
        expect(enSplash.CARD.INTRO).toContain("temporary /etc/hosts entry (10.0.17.138 apt-eblocker.clawsucht.eu)");
        expect(enSplash.CARD.INTRO).toContain("All 4.6.10 contents");
        expect(enSplash.CARD.INTRO).toContain("CoreDNS 0.9-12");
        expect(enSplash.CARD.INTRO).not.toContain('security hardening across the local eBlocker services');
        expect(enSplash.CARD.INTRO).not.toContain('binds exclusively to 127.0.0.1:1344 by default (icapBindAddress');
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("Developer Mode: activation against the license service with rotating key and Ed25519 token");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("tools/license-server");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("standard license FAMLFT");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("rotating 8-character developer key");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("ABCDEFGHJKLMNPQRSTUVWXYZ23456789");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("bcrypt-protected, rate-limited admin page");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("Ed25519-signed, device-bound activation token without expiry");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("activation.json (0600 in a 0700 directory)");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("No device registry, heartbeat, statistics or server-side deactivation exists");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("fail-closed DOCKER-USER rules allowing TCP 18091 only from ShieldPM 10.0.17.138");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("Developer settings page and browser web console");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("tabs for Access (Zugang), Logs & Debug, Services, Certificates and Tools");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("fixed 100x30 PTY running /bin/login over a Jetty WebSocket");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("one-time 30-second ticket bound to the admin session");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("closing the page terminates the PTY");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("NoNewPrivileges=false");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("All /api/adminconsole/developer/* routes except status and activate return 403 while inactive");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("License admin under apt-eblocker.clawsucht.eu/license/, verification and no new images");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("canonical external access is https://apt-eblocker.clawsucht.eu/license/ like the APT updates");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("redirects with 302 to /license/admin");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("internal test/diagnostic fallbacks only");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("temporary /etc/hosts entry (10.0.17.138 apt-eblocker.clawsucht.eu)");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("Maven 3172 icapserver tests (7 skipped) + 86 certificate-validator");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("Vitest 695/695 in 52 files");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("No new 4.6.11 VM/RPi images are built");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("the latest VM image remains 4.6.4 and the latest RPi image remains 4.6.8");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("OpenSSL (announced for 2026-01-26), sudo/glibc/polkit");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("CI timing flake tests/ci/test-squid-boot-race.sh");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("F2 backup import includeKeys=true SSL-context rebind and F3 UsersBackupProvider/importDevices side effects");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("All 4.6.10 contents");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + enSplash.CARD.HIGHLIGHTS.LI_3).toContain("4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included");
        expect(deSplash.CARD.INTRO).toContain("Developer Mode (Entwicklermodus) für den eBlocker");
        expect(deSplash.CARD.INTRO).toContain("Container eblocker-license-server");
        expect(deSplash.CARD.INTRO).toContain("Standardlizenz FAMLFT mit den Features WOL,BAS,PRO,FAM");
        expect(deSplash.CARD.INTRO).toContain("rotierenden 8-stelligen Developer-Schlüssel");
        expect(deSplash.CARD.INTRO).toContain("HMAC-SHA256 über den aktuellen und vorherigen 60-Sekunden-Zeitschritt");
        expect(deSplash.CARD.INTRO).toContain("HttpOnly/Secure/SameSite=Strict-Session-Cookie");
        expect(deSplash.CARD.INTRO).toContain("Ed25519-signiertes, an die Geräte-ID gebundenes Aktivierungstoken ohne Ablaufdatum");
        expect(deSplash.CARD.INTRO).toContain("POST /license/api/v1/developer/activate");
        expect(deSplash.CARD.INTRO).toContain("GET /license/healthz");
        expect(deSplash.CARD.INTRO).toContain("activation.json (0600 in einem 0700-Verzeichnis)");
        expect(deSplash.CARD.INTRO).toContain("unter /opt/eblocker-icap/developer");
        expect(deSplash.CARD.INTRO).toContain("kein Geräte-Register, keine Heartbeats, keine Statistiken und keine serverseitige Deaktivierung");
        expect(deSplash.CARD.INTRO).toContain("Tabs Zugriff (Zugang), Protokolle & Debug (Logs/Debug), Dienste (Services), Zertifikate und Werkzeuge (Tools)");
        expect(deSplash.CARD.INTRO).toContain("festes 100x30-PTY für /bin/login über einen Jetty-WebSocket");
        expect(deSplash.CARD.INTRO).toContain("einmaligem 30-Sekunden-Ticket");
        expect(deSplash.CARD.INTRO).toContain("15 Minuten Idle-Timeout");
        expect(deSplash.CARD.INTRO).toContain("streng erlaubte developer_*-Helfer-Skripte via script_wrapper");
        expect(deSplash.CARD.INTRO).toContain("https://apt-eblocker.clawsucht.eu/license/");
        expect(deSplash.CARD.INTRO).toContain("302 auf /license/admin um");
        expect(deSplash.CARD.INTRO).toContain("temporärer /etc/hosts-Eintrag (10.0.17.138 apt-eblocker.clawsucht.eu)");
        expect(deSplash.CARD.INTRO).toContain("Alle 4.6.10-Inhalte");
        expect(deSplash.CARD.INTRO).toContain("CoreDNS 0.9-12");
        expect(deSplash.CARD.INTRO).not.toContain('Sicherheits-Härtung der lokalen eBlocker-Dienste');
        expect(deSplash.CARD.INTRO).not.toContain('bindet standardmäßig ausschließlich an 127.0.0.1:1344 (icapBindAddress');
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Developer Mode: Aktivierung gegen den Lizenzdienst mit rotierendem Schlüssel und Ed25519-Token");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("tools/license-server");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Standardlizenz FAMLFT");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("rotierenden 8-stelligen Developer-Schlüssel");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("ABCDEFGHJKLMNPQRSTUVWXYZ23456789");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("bcrypt-geschützten, ratenbegrenzten Admin-Seite");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Ed25519-signiertes, an die Geräte-ID gebundenes Aktivierungstoken ohne Ablaufdatum");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("activation.json (0600 in einem 0700-Verzeichnis)");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Es gibt kein Geräte-Register, keine Heartbeats, keine Statistiken und keine serverseitige Deaktivierung");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("fail-closed DOCKER-USER-Regeln, die TCP 18091 nur von ShieldPM 10.0.17.138 erlauben");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Developer-Seite und Browser-Webkonsole");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Tabs für Zugriff (Zugang), Protokolle & Debug (Logs/Debug), Dienste (Services), Zertifikate und Werkzeuge (Tools inkl. DNS- und System-Werkzeuge)");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("festes 100x30-PTY für /bin/login über einen Jetty-WebSocket");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("einmaligem, an die Admin-Session gebundenem 30-Sekunden-Ticket");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Schließen der Seite beendet das PTY");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("NoNewPrivileges=false");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Alle /api/adminconsole/developer/*-Routen außer status und activate liefern 403, solange Developer Mode inaktiv ist");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Lizenz-Admin unter apt-eblocker.clawsucht.eu/license/, Verifiziertes und keine neuen Images");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("kanonischer externer Zugriff ist https://apt-eblocker.clawsucht.eu/license/ wie die APT-Updates");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("302 auf /license/admin um");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("nur interne Test-/Diagnose-Fallbacks");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("temporären /etc/hosts-Eintrag (10.0.17.138 apt-eblocker.clawsucht.eu)");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Maven 3172 icapserver-Tests (7 übersprungen) + 86 certificate-validator");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Vitest 695/695 in 52 Dateien");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Für 4.6.11 werden keine neuen VM-/RPi-Images gebaut");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("letztes VM-Image bleibt 4.6.4, letztes RPi-Image bleibt 4.6.8");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("OpenSSL (angekündigt für 2026-01-26), sudo/glibc/polkit");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("CI-Timing-Flake tests/ci/test-squid-boot-race.sh");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("F2-Backup-Import includeKeys=true/SSL-Context-Rebind und F3 UsersBackupProvider/importDevices-Seiteneffekte");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Alle 4.6.10-Inhalte");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_2 + '\n' + deSplash.CARD.HIGHLIGHTS.LI_3).toContain("4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten");
        expect(enSplash.TOOLBAR.TITLE).toBe('eBlockerOS Release 4.6.11');
        expect(enSplash.MENU_LABEL).toBe('New in eBlockerOS 4.6.11');
        expect(deSplash.TOOLBAR.TITLE).toBe('Neues eBlockerOS Release 4.6.11');
        expect(deSplash.MENU_LABEL).toBe('Neu in eBlockerOS 4.6.11');
        const enMessages = (sharedEn as any).SHARED.MESSAGES;
        const deMessages = (sharedDe as any).SHARED.MESSAGES;
        for (const messages of [enMessages, deMessages]) {
            for (const key of ['MESSAGE_RELEASE_NOTES_CONTENT', 'MESSAGE_PATCH_RELEASE_NOTES_CONTENT']) {
                for (const v of ['4.6.11', '4.6.10', '4.6.9', '4.6.8', '4.6.7', '4.6.6', '4.6.5', '4.6.4', '4.6.3', '4.6.2', '4.6.1']) {
                    expect(messages[key]).toContain(v);
                }
            }
            expect(messages.MESSAGE_RELEASE_NOTES_URL).toBe(releaseUrl);
            expect(messages.MESSAGE_PATCH_RELEASE_NOTES_URL).toBe(releaseUrl);
            expect(messages.MESSAGE_RELEASE_NOTES_URL).not.toContain('v4.6.10');
            expect(messages.MESSAGE_PATCH_RELEASE_NOTES_URL).not.toContain('v4.6.10');
        }
        for (const key of ['MESSAGE_RELEASE_NOTES_CONTENT', 'MESSAGE_PATCH_RELEASE_NOTES_CONTENT']) {
            expect(enMessages[key]).toContain('New in eBlockerOS 4.6.11');
            expect(enMessages[key]).toContain("Developer Mode for the eBlocker");
            expect(enMessages[key]).toContain("container eblocker-license-server");
            expect(enMessages[key]).toContain("standard license FAMLFT with features WOL,BAS,PRO,FAM");
            expect(enMessages[key]).toContain("rotating 8-character developer key");
            expect(enMessages[key]).toContain("HMAC-SHA256 over the current and previous 60-second time step");
            expect(enMessages[key]).toContain("HttpOnly/Secure/SameSite=Strict session cookie");
            expect(enMessages[key]).toContain("Ed25519-signed, device-bound activation token without expiry");
            expect(enMessages[key]).toContain("POST /license/api/v1/developer/activate");
            expect(enMessages[key]).toContain("GET /license/healthz");
            expect(enMessages[key]).toContain("activation.json (0600 in a 0700 directory)");
            expect(enMessages[key]).toContain("under /opt/eblocker-icap/developer");
            expect(enMessages[key]).toContain("no device registry, heartbeat, statistics or server-side deactivation");
            expect(enMessages[key]).toContain("tabs Access, Logs & Debug, Services, Certificates and Tools");
            expect(enMessages[key]).toContain("fixed 100x30 PTY running /bin/login over a Jetty WebSocket");
            expect(enMessages[key]).toContain("one-time 30-second ticket");
            expect(enMessages[key]).toContain("15-minute idle timeout");
            expect(enMessages[key]).toContain("strict allowlisted developer_* helper scripts via script_wrapper");
            expect(enMessages[key]).toContain("https://apt-eblocker.clawsucht.eu/license/");
            expect(enMessages[key]).toContain("302 to /license/admin");
            expect(enMessages[key]).toContain("temporary /etc/hosts entry (10.0.17.138 apt-eblocker.clawsucht.eu)");
            expect(enMessages[key]).toContain("All 4.6.10 contents");
            expect(enMessages[key]).toContain("CoreDNS 0.9-12");
            expect(enMessages[key]).not.toContain('New in eBlockerOS 4.6.10');
            expect(enMessages[key]).not.toContain('security hardening across the local eBlocker services');
            expect(deMessages[key]).toContain('Neu in eBlockerOS 4.6.11');
            expect(deMessages[key]).toContain("Developer Mode (Entwicklermodus) für den eBlocker");
            expect(deMessages[key]).toContain("Container eblocker-license-server");
            expect(deMessages[key]).toContain("Standardlizenz FAMLFT mit den Features WOL,BAS,PRO,FAM");
            expect(deMessages[key]).toContain("rotierenden 8-stelligen Developer-Schlüssel");
            expect(deMessages[key]).toContain("HMAC-SHA256 über den aktuellen und vorherigen 60-Sekunden-Zeitschritt");
            expect(deMessages[key]).toContain("HttpOnly/Secure/SameSite=Strict-Session-Cookie");
            expect(deMessages[key]).toContain("Ed25519-signiertes, an die Geräte-ID gebundenes Aktivierungstoken ohne Ablaufdatum");
            expect(deMessages[key]).toContain("POST /license/api/v1/developer/activate");
            expect(deMessages[key]).toContain("GET /license/healthz");
            expect(deMessages[key]).toContain("activation.json (0600 in einem 0700-Verzeichnis)");
            expect(deMessages[key]).toContain("unter /opt/eblocker-icap/developer");
            expect(deMessages[key]).toContain("kein Geräte-Register, keine Heartbeats, keine Statistiken und keine serverseitige Deaktivierung");
            expect(deMessages[key]).toContain("Tabs Zugriff (Zugang), Protokolle & Debug (Logs/Debug), Dienste (Services), Zertifikate und Werkzeuge (Tools)");
            expect(deMessages[key]).toContain("festes 100x30-PTY für /bin/login über einen Jetty-WebSocket");
            expect(deMessages[key]).toContain("einmaligem 30-Sekunden-Ticket");
            expect(deMessages[key]).toContain("15 Minuten Idle-Timeout");
            expect(deMessages[key]).toContain("streng erlaubte developer_*-Helfer-Skripte via script_wrapper");
            expect(deMessages[key]).toContain("https://apt-eblocker.clawsucht.eu/license/");
            expect(deMessages[key]).toContain("302 auf /license/admin um");
            expect(deMessages[key]).toContain("temporärer /etc/hosts-Eintrag (10.0.17.138 apt-eblocker.clawsucht.eu)");
            expect(deMessages[key]).toContain("Alle 4.6.10-Inhalte");
            expect(deMessages[key]).toContain("CoreDNS 0.9-12");
            expect(deMessages[key]).not.toContain('Neu in eBlockerOS 4.6.10');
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
