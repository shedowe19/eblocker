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

    it('publishes matching 4.6.13 splash and message-center release-notes metadata', () => {
        const releaseUrl = 'https://github.com/shedowe19/eblocker/releases/tag/v4.6.13';
        const enSplash = (enSettings as any).ADMINCONSOLE.SPLASH_SCREEN;
        const deSplash = (deSettings as any).ADMINCONSOLE.SPLASH_SCREEN;
        for (const splash of [enSplash, deSplash]) {
            expect(splash.CARD.TITLE).toBe('eBlockerOS Release 4.6.13');
            expect(splash.CARD.TITLE).not.toContain('4.6.12');
            for (const v of ['4.6.13', '4.6.12', '4.6.11', '4.6.10', '4.6.9', '4.6.8', '4.6.7', '4.6.6', '4.6.5', '4.6.4', '4.6.3', '4.6.2', '4.6.1']) {
                expect(splash.CARD.INTRO).toContain(v);
            }
            expect(splash.CARD.LINK_TEXT).toBe('Release Notes');
            expect(splash.CARD.LINK_URL).toBe(releaseUrl);
            expect(splash.CARD.LINK_URL).not.toContain('v4.6.12');
            expect(splash.CARD.LINK_URL).not.toContain('v4.6.11');
            expect(splash.CARD.LINK_URL).not.toContain('v4.6.10');
            for (const key of ['LI_1', 'LI_2', 'LI_3', 'LI_4']) {
                expect(splash.CARD.HIGHLIGHTS[key]).toContain('<strong>');
            }
            expect(Object.keys(splash.CARD.HIGHLIGHTS).filter((key) => key.startsWith('LI_')).sort()).toEqual(['LI_1', 'LI_2', 'LI_3', 'LI_4']);
            expect(splash.CARD.HIGHLIGHTS.LI_1).not.toContain('<strong>Boot-time guard: offline verification');
            expect(splash.CARD.HIGHLIGHTS.LI_1).not.toContain('<strong>Boot-Zeit-Guard: Offline-Prüfung');
        }
        expect(enSplash.CARD.INTRO).toContain("CalimerO76 backlog fixes and features on top of 4.6.12");
        expect(enSplash.CARD.INTRO).toContain("PR #65 merge 68139679, PR #67 merge 5b619518");
        expect(enSplash.CARD.INTRO).toContain("PR #69 merge c425cc9c");
        expect(enSplash.CARD.INTRO).toContain("PR #72 merge 4bd0e0ca");
        expect(enSplash.CARD.INTRO).toContain("PR #70 merge d0fa43ab");
        expect(enSplash.CARD.INTRO).toContain("PR #74 merge c16376ee");
        expect(enSplash.CARD.INTRO).toContain("PR #73 merge 4401dddc");
        expect(enSplash.CARD.INTRO).toContain("No new 4.6.13 VM or RPi images are built");
        expect(enSplash.CARD.INTRO).toContain("All 4.6.12 contents");
        expect(enSplash.CARD.INTRO).toContain("boot-time Developer Mode guard PR #62/merge 750bec2c");
        expect(enSplash.CARD.INTRO).toContain("Developer Mode and license service PR #58/merge 2fbe6af4");
        expect(enSplash.CARD.INTRO).toContain("license-domain follow-up PR #60/merge 3fd859b0");
        expect(enSplash.CARD.INTRO).toContain("4.6.11/4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included");
        expect(enSplash.CARD.INTRO).toContain("central domain rules are not yet part of the configuration backup");
        expect(enSplash.CARD.INTRO).toContain("APP-01 VM image window mapping remains unproven");
        expect(enSplash.CARD.INTRO).toContain("developer-mode accessibility reachability is still open");
        expect(enSplash.CARD.INTRO).not.toContain('eBlockerOS 4.6.12: boot-time root/SSH lockdown guard for Developer Mode');
        expect(enSplash.CARD.INTRO).not.toContain('eBlockerOS 4.6.11: Developer Mode for the eBlocker');
        expect(enSplash.CARD.INTRO).not.toContain('Activation runs online against the new license service on the APT host');
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("Firewall, DNS and device-switch fixes plus backend data quality");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("device firewall ignores stale recorded-domain/filter responses after switching devices");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("Cache flush requested");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("RecordedDomainCounter keeps the last DNS blocked state");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("transaction recorder keeps the running device and limits on rejected second starts");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("parental-control usage accounts real elapsed time across the DST fall-back overlap");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("resolver statistics use the true middle value for odd samples");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("PR #65, merge 68139679; PR #67, merge 5b619518");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("Backup, restore and factory-reset security plus central domain rules");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("factory reset is only allowed after uploading a current, complete export with mandatory password");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("routerAdvertisementsEnabled");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("REST-01/02/03, PR #69, merge c425cc9c");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("Central domain rules (PR #72, merge 4bd0e0ca)");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("malware and parental-control filters are never bypassed");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("central rules are not yet included in the configuration backup");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("UI features and fixes");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("GET /api/adminconsole/devices/export?format=csv|tsv|xlsx");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("Personal firewall recording tab");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("Partially blocked");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("CoreDNS cachestats plugin");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("25 German/English quick-help answers in 11 offline topics");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("PR #70, merge d0fa43ab; PR #74, merge c16376ee");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("All 4.6.12 contents retained, new README, verification and no new 4.6.13 images");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("boot-time Developer Mode guard PR #62/merge 750bec2c/commit 3548c364");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("https://apt-eblocker.clawsucht.eu/license/");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("the main README was rewritten for users and developers");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("PR #73, merge 4401dddc");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("Maven 3247 icapserver tests (0 failures/errors, 7 skipped)");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("Vitest 760/760 in 60 files");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("no new 4.6.13 VM/RPi images are built");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("central domain rules not yet in configuration backup");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("APP-01 VM image window mapping unproven");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("developer-mode accessibility reachability open");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("CI timing flake tests/ci/test-squid-boot-race.sh");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).toContain("F2 backup import includeKeys=true SSL-context rebind and F3 UsersBackupProvider/importDevices side effects");
        expect(enSplash.CARD.HIGHLIGHTS.LI_4).not.toContain('All 4.6.11 contents retained, verification and no new 4.6.12 images');
        expect(deSplash.CARD.INTRO).toContain("CalimerO76-Backlog-Fixes und -Features auf Basis von 4.6.12");
        expect(deSplash.CARD.INTRO).toContain("PR #65, Merge 68139679; PR #67, Merge 5b619518");
        expect(deSplash.CARD.INTRO).toContain("PR #69, Merge c425cc9c");
        expect(deSplash.CARD.INTRO).toContain("PR #72, Merge 4bd0e0ca");
        expect(deSplash.CARD.INTRO).toContain("PR #70, Merge d0fa43ab");
        expect(deSplash.CARD.INTRO).toContain("PR #74, Merge c16376ee");
        expect(deSplash.CARD.INTRO).toContain("PR #73, Merge 4401dddc");
        expect(deSplash.CARD.INTRO).toContain("werden keine neuen VM-/RPi-Images gebaut");
        expect(deSplash.CARD.INTRO).toContain("Alle 4.6.12-Inhalte");
        expect(deSplash.CARD.INTRO).toContain("Boot-Zeit-Guard PR #62/Merge 750bec2c");
        expect(deSplash.CARD.INTRO).toContain("Developer Mode und Lizenzdienst PR #58/Merge 2fbe6af4");
        expect(deSplash.CARD.INTRO).toContain("Lizenz-Domain-Follow-up PR #60/Merge 3fd859b0");
        expect(deSplash.CARD.INTRO).toContain("4.6.11/4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten");
        expect(deSplash.CARD.INTRO).toContain("zentrale Domain-Regeln sind noch nicht im Konfigurations-Backup");
        expect(deSplash.CARD.INTRO).toContain("APP-01-Fenster-Mapping im VM-Image ist weiterhin nicht belegt");
        expect(deSplash.CARD.INTRO).toContain("Developer-Mode-Accessibility-Erreichbarkeit ist noch offen");
        expect(deSplash.CARD.INTRO).not.toContain('eBlockerOS 4.6.12: Boot-Zeit-Schutz (Guard) für Root/SSH im Developer Mode');
        expect(deSplash.CARD.INTRO).not.toContain('eBlockerOS 4.6.11: Developer Mode (Entwicklermodus) für den eBlocker');
        expect(deSplash.CARD.INTRO).not.toContain('Die Aktivierung erfolgt online gegen den neuen Lizenzdienst auf dem APT-Host');
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("Firewall-, DNS- und Gerätewechsel-Fixes sowie Backend-Datenqualität");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("Geräte-Firewall ignoriert nach dem Gerätewechsel");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("Leerung angefordert");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("RecordedDomainCounter behält den letzten DNS-Blockstatus");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("Transaktionsrekorder behält bei abgelehntem zweitem Start");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("DST-Zurückstellung");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("PR #65, Merge 68139679; PR #67, Merge 5b619518");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("Sicherheit für Backup, Wiederherstellung und Factory-Reset sowie zentrale Domain-Regeln");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("Factory-Reset ist nur nach Upload eines aktuellen, vollständigen Exports mit Pflicht-Passwort erlaubt");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("routerAdvertisementsEnabled");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("REST-01/02/03, PR #69, Merge c425cc9c");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("Zentrale Domain-Regeln (PR #72, Merge 4bd0e0ca)");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("Malware- und Parental-Control-Filter nie umgangen werden");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("zentrale Regeln sind noch nicht im Konfigurations-Backup enthalten");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("UI-Features und -Fixes");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("GET /api/adminconsole/devices/export?format=csv|tsv|xlsx");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Tab Persönliche Firewall");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Teilweise blockiert");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("CoreDNS-cachestats-Plugins");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("25 deutsche/englische Schnellhilfe-Antworten in 11 Offline-Themen");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("PR #70, Merge d0fa43ab; PR #74, Merge c16376ee");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("Alle 4.6.12-Inhalte erhalten, neues README, Verifikation und keine neuen 4.6.13-Images");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("Boot-Zeit-Developer-Mode-Guard PR #62/Merge 750bec2c/Commit 3548c364");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("https://apt-eblocker.clawsucht.eu/license/");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("das Haupt-README wurde für Anwender und Entwickler neu geschrieben");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("PR #73, Merge 4401dddc");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("Maven 3247 icapserver-Tests (0 Fehler, 7 übersprungen)");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("Vitest 760/760 in 60 Dateien");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("werden keine neuen VM-/RPi-Images gebaut");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("zentrale Domain-Regeln noch nicht im Konfigurations-Backup");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("APP-01-Fenster-Mapping im VM-Image nicht belegt");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).toContain("Developer-Mode-Accessibility-Erreichbarkeit offen");
        expect(deSplash.CARD.HIGHLIGHTS.LI_4).not.toContain('Alle 4.6.11-Inhalte erhalten, Verifiziertes und keine neuen 4.6.12-Images');
        expect(enSplash.TOOLBAR.TITLE).toBe('eBlockerOS Release 4.6.13');
        expect(enSplash.MENU_LABEL).toBe('New in eBlockerOS 4.6.13');
        expect(deSplash.TOOLBAR.TITLE).toBe('Neues eBlockerOS Release 4.6.13');
        expect(deSplash.MENU_LABEL).toBe('Neu in eBlockerOS 4.6.13');
        expect(enSplash.TOOLBAR.TITLE).not.toContain('4.6.12');
        expect(enSplash.MENU_LABEL).not.toContain('4.6.12');
        expect(deSplash.TOOLBAR.TITLE).not.toContain('4.6.12');
        expect(deSplash.MENU_LABEL).not.toContain('4.6.12');
        const enMessages = (sharedEn as any).SHARED.MESSAGES;
        const deMessages = (sharedDe as any).SHARED.MESSAGES;
        for (const messages of [enMessages, deMessages]) {
            for (const key of ['MESSAGE_RELEASE_NOTES_CONTENT', 'MESSAGE_PATCH_RELEASE_NOTES_CONTENT']) {
                for (const v of ['4.6.13', '4.6.12', '4.6.11', '4.6.10', '4.6.9', '4.6.8', '4.6.7', '4.6.6', '4.6.5', '4.6.4', '4.6.3', '4.6.2', '4.6.1']) {
                    expect(messages[key]).toContain(v);
                }
            }
            expect(messages.MESSAGE_RELEASE_NOTES_URL).toBe(releaseUrl);
            expect(messages.MESSAGE_PATCH_RELEASE_NOTES_URL).toBe(releaseUrl);
            expect(messages.MESSAGE_RELEASE_NOTES_URL).not.toContain('v4.6.12');
            expect(messages.MESSAGE_RELEASE_NOTES_URL).not.toContain('v4.6.11');
            expect(messages.MESSAGE_RELEASE_NOTES_URL).not.toContain('v4.6.10');
            expect(messages.MESSAGE_PATCH_RELEASE_NOTES_URL).not.toContain('v4.6.12');
            expect(messages.MESSAGE_PATCH_RELEASE_NOTES_URL).not.toContain('v4.6.11');
            expect(messages.MESSAGE_PATCH_RELEASE_NOTES_URL).not.toContain('v4.6.10');
        }
        for (const key of ['MESSAGE_RELEASE_NOTES_CONTENT', 'MESSAGE_PATCH_RELEASE_NOTES_CONTENT']) {
            expect(enMessages[key]).toContain("New in eBlockerOS 4.6.13");
            expect(enMessages[key]).toContain("CalimerO76 backlog fixes and features on top of 4.6.12");
            expect(enMessages[key]).toContain("PR #65 merge 68139679, PR #67 merge 5b619518");
            expect(enMessages[key]).toContain("PR #69 merge c425cc9c");
            expect(enMessages[key]).toContain("PR #72 merge 4bd0e0ca");
            expect(enMessages[key]).toContain("PR #70 merge d0fa43ab, PR #74 merge c16376ee");
            expect(enMessages[key]).toContain("PR #73 merge 4401dddc");
            expect(enMessages[key]).toContain("All 4.6.12 contents retained");
            expect(enMessages[key]).toContain("No new 4.6.13 VM/RPi images (latest VM 4.6.4, latest RPi 4.6.8; Pi off)");
            expect(enMessages[key]).toContain("Maven 3247 icapserver (7 skipped)");
            expect(enMessages[key]).toContain("Vitest 760/760 in 60 files");
            expect(enMessages[key]).toContain("CI release-assets 7/7");
            expect(enMessages[key]).toContain("Open follow-ups: central rules not yet in backup");
            expect(enMessages[key]).toContain("APP-01 VM image window mapping unproven");
            expect(enMessages[key]).toContain("developer-mode accessibility reachability open");
            expect(enMessages[key]).toContain("CI timing flake tests/ci/test-squid-boot-race.sh");
            expect(enMessages[key]).toContain("F2 backup import includeKeys=true SSL-context rebind and F3 UsersBackupProvider/importDevices side effects");
            expect(enMessages[key]).not.toContain('New in eBlockerOS 4.6.12');
            expect(enMessages[key]).not.toContain('New in eBlockerOS 4.6.11');
            expect(enMessages[key]).not.toContain('New in eBlockerOS 4.6.10');
            expect(enMessages[key]).not.toContain('boot-time Developer Mode guard for root and SSH');
            expect(enMessages[key]).not.toContain('No new 4.6.12 VM/RPi images');
            expect(enMessages[key]).not.toContain('security hardening across the local eBlocker services');
            expect(deMessages[key]).toContain("Neu in eBlockerOS 4.6.13");
            expect(deMessages[key]).toContain("CalimerO76-Backlog-Fixes und -Features auf Basis von 4.6.12");
            expect(deMessages[key]).toContain("PR #65 Merge 68139679, PR #67 Merge 5b619518");
            expect(deMessages[key]).toContain("PR #69 Merge c425cc9c");
            expect(deMessages[key]).toContain("PR #72 Merge 4bd0e0ca");
            expect(deMessages[key]).toContain("PR #70 Merge d0fa43ab, PR #74 Merge c16376ee");
            expect(deMessages[key]).toContain("PR #73 Merge 4401dddc");
            expect(deMessages[key]).toContain("Alle 4.6.12-Inhalte erhalten");
            expect(deMessages[key]).toContain("Keine neuen 4.6.13 VM-/RPi-Images (letztes VM 4.6.4, letztes RPi 4.6.8; Pi aus)");
            expect(deMessages[key]).toContain("Maven 3247 icapserver (7 übersprungen)");
            expect(deMessages[key]).toContain("Vitest 760/760 in 60 Dateien");
            expect(deMessages[key]).toContain("CI release-assets 7/7");
            expect(deMessages[key]).toContain("Offene Follow-ups: zentrale Regeln noch nicht im Backup");
            expect(deMessages[key]).toContain("APP-01-Fenster-Mapping im VM-Image nicht belegt");
            expect(deMessages[key]).toContain("Developer-Mode-Accessibility-Erreichbarkeit offen");
            expect(deMessages[key]).toContain("CI-Timing-Flake tests/ci/test-squid-boot-race.sh");
            expect(deMessages[key]).toContain("F2-Backup-Import includeKeys=true/SSL-Context-Rebind und F3 UsersBackupProvider/importDevices-Seiteneffekte");
            expect(deMessages[key]).not.toContain('Neu in eBlockerOS 4.6.12');
            expect(deMessages[key]).not.toContain('Neu in eBlockerOS 4.6.11');
            expect(deMessages[key]).not.toContain('Neu in eBlockerOS 4.6.10');
            expect(deMessages[key]).not.toContain('Boot-Zeit-Guard für Root und SSH im Developer Mode');
            expect(deMessages[key]).not.toContain('keine neuen 4.6.12 VM-/RPi-Images');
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
