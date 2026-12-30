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

    it('publishes matching 4.6.9 splash and message-center release-notes metadata', () => {
        const releaseUrl = 'https://github.com/shedowe19/eblocker/releases/tag/v4.6.9';
        const enSplash = (enSettings as any).ADMINCONSOLE.SPLASH_SCREEN;
        const deSplash = (deSettings as any).ADMINCONSOLE.SPLASH_SCREEN;
        for (const splash of [enSplash, deSplash]) {
            expect(splash.CARD.TITLE).toBe('eBlockerOS Release 4.6.9');
            expect(splash.CARD.TITLE).not.toContain('4.6.8');
            expect(splash.CARD.INTRO).toContain('4.6.9');
            expect(splash.CARD.INTRO).toContain('4.6.8');
            expect(splash.CARD.INTRO).toContain('4.6.7');
            expect(splash.CARD.INTRO).toContain('4.6.6');
            expect(splash.CARD.INTRO).toContain('4.6.5');
            expect(splash.CARD.INTRO).toContain('4.6.4');
            expect(splash.CARD.INTRO).toContain('4.6.3');
            expect(splash.CARD.INTRO).toContain('4.6.2');
            expect(splash.CARD.INTRO).toContain('4.6.1');
            expect(splash.CARD.LINK_TEXT).toBe('Release Notes');
            expect(splash.CARD.LINK_URL).toBe(releaseUrl);
            expect(splash.CARD.LINK_URL).not.toContain('v4.6.8');
            for (const key of ['LI_1', 'LI_2', 'LI_3']) {
                expect(splash.CARD.HIGHLIGHTS[key]).toContain('<strong>');
            }
        }
        expect(enSplash.CARD.INTRO).toContain("local DNS zones can now be forwarded per zone to a resolver in your local network");
        expect(enSplash.CARD.INTRO).toContain("The new DNS firewall tab “Local DNS zones” manages enabled/disabled rules");
        expect(enSplash.CARD.INTRO).toContain("Validation accepts only internal targets");
        expect(enSplash.CARD.INTRO).toContain("CoreDNS 0.9-10 adds the localzones plugin");
        expect(enSplash.CARD.INTRO).toContain("hosts → filterstats → domainfilter → template → localzones → cache → resolverstats → forward");
        expect(enSplash.CARD.INTRO).toContain("Dependabot PR #52 updates the Maven Wrapper and org.tukaani:xz 1.13");
        expect(enSplash.CARD.INTRO).toContain("PR #53 updates github.com/andybalholm/brotli 1.2.7 in eblocker-tls-forwarder");
        expect(enSplash.CARD.INTRO).toContain("All 4.6.8 contents (Controlbar blocked requests readable/decoded/masked, Squid missing_content_type ACL fix)");
        expect(enSplash.CARD.INTRO).toContain("4.6.7 (download protection gate through Squid RESPMOD/QUIC, Controlbar blocked-request details), 4.6.6 (WebSocket/WebTransport handshake fix) and 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included");
        expect(enSplash.CARD.INTRO).not.toContain('the Controlbar now shows blocked requests in a readable, decoded and structured form');
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain('Local DNS zones with per-zone forwarding');
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("Local DNS zones with per-zone forwarding");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("longest zone, zone and real subdomains, hosts precedence");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("blocklists/parental/access rules remain effective");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("TCP fallback on TC, NXDOMAIN/NODATA preserved");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("bounded retries to SERVFAIL without leaks, AD bit cleared");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("TTL cache per rule/profile with invalidation");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("Tor/VPN without permission locally REFUSED");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("atomic Corefile apply/rollback and byte-identical Corefile without rules");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("GET/PUT /api/adminconsole/dns/config/local-zones");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("Redis counters without device names");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("HTTP 401 error.token.invalidContext platform-consistently");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("inline test for 13 record types");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("DHCP router only after confirmation");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("zone display without trailing dot");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain('Dependency updates (Dependabot #52 and #53)');
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain('Maven Wrapper and org.tukaani:xz from 1.12 to 1.13');
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain('github.com/andybalholm/brotli from 1.0.6 to 1.2.7');
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("CoreDNS 0.9-10, verification and no further changes");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("Go 109/109");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("JUnit 5 3016 icapserver tests (7 skipped) + 86 certificate-validator");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("Vitest 608/608 in 48 files");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("VM106 dev-build live backend/API/DNS 11/12");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("UI live 21/21");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("E2E via UI rule 8/8");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("rollback to 4.6.8 10/10");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("includeKeys=true loses the HTTP response");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("includeKeys=false returns HTTP 200");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("UsersBackupProvider/importDevices side effects");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("Squid/-common stays 7.8-1+eblocker4");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("network-tools 2.4.5");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("29 backports are unchanged");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("No new 4.6.9 VM/RPi images are built");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("4.6.4 remains the latest VM image, 4.6.8 the latest RPi image");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("All 4.6.8 contents");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("4.6.7 (download protection gate through Squid RESPMOD/QUIC, Controlbar blocked-request details), 4.6.6 (WebSocket/WebTransport handshake fix) and 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included");
        expect(deSplash.CARD.INTRO).toContain('Lokale DNS-Zonen lassen sich jetzt je Zone gezielt an einen Resolver im lokalen Netz weiterleiten');
        expect(deSplash.CARD.INTRO).toContain("Lokale DNS-Zonen lassen sich jetzt je Zone gezielt an einen Resolver im lokalen Netz weiterleiten");
        expect(deSplash.CARD.INTRO).toContain("Der neue Tab „Lokale DNS-Zonen“ der DNS-Firewall verwaltet");
        expect(deSplash.CARD.INTRO).toContain("Die Validierung erlaubt nur interne Ziele");
        expect(deSplash.CARD.INTRO).toContain("CoreDNS 0.9-10 ergänzt das Plugin localzones");
        expect(deSplash.CARD.INTRO).toContain("hosts → filterstats → domainfilter → template → localzones → cache → resolverstats → forward");
        expect(deSplash.CARD.INTRO).toContain("Dependabot-PR #52 den Maven Wrapper und org.tukaani:xz auf 1.13");
        expect(deSplash.CARD.INTRO).toContain("PR #53 hebt github.com/andybalholm/brotli in eblocker-tls-forwarder auf 1.2.7");
        expect(deSplash.CARD.INTRO).toContain("Alle 4.6.8-Inhalte (Controlbar blockierte Aufrufe lesbar/dekodiert/maskiert, Squid-ACL missing_content_type)");
        expect(deSplash.CARD.INTRO).toContain("4.6.7 (Downloadschutz-Gate über Squid RESPMOD/QUIC, Controlbar-Detailanzeige blockierter URLs), 4.6.6 (WebSocket-/WebTransport-Handshake-Fix) sowie 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten");
        expect(deSplash.CARD.INTRO).not.toContain('Die Controlbar zeigt blockierte Aufrufe jetzt lesbar, dekodiert und strukturiert an');
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain('Lokale DNS-Zonen mit zonenbezogener Weiterleitung');
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("Lokale DNS-Zonen mit zonenbezogener Weiterleitung");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("längste Zone, Zone und echte Subdomains, Hosts-Vorrang");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("Sperrlisten/Kinderschutz/Zugriffsregeln bleiben wirksam");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("TCP-Fallback bei TC, NXDOMAIN/NODATA erhalten");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("begrenzte Retries bis SERVFAIL ohne Leck, AD-Bit gelöscht");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("TTL-Cache je Regel/Profil mit Invalidierung");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("Tor/VPN ohne Freigabe lokal REFUSED");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("atomare Corefile-Übernahme mit Rollback und byte-identische Corefile ohne Regeln");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("GET/PUT /api/adminconsole/dns/config/local-zones");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("Redis-Zähler ohne Gerätenamen");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("plattformkonsistent HTTP 401 error.token.invalidContext");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("Inline-Test für 13 Record-Typen");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("DHCP-Router erst nach Bestätigung");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("Zonenanzeige ohne trailing dot");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain('Abhängigkeitsupdates (Dependabot #52 und #53)');
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain('Maven Wrapper und org.tukaani:xz von 1.12 auf 1.13');
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain('github.com/andybalholm/brotli von 1.0.6 auf 1.2.7');
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("CoreDNS 0.9-10, Verifiziertes und keine weiteren Änderungen");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Go 109/109");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("JUnit 5 3016 icapserver-Tests (7 übersprungen) + 86 certificate-validator");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Vitest 608/608 in 48 Dateien");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("VM106-Live mit Dev-Build Backend/API/DNS 11/12");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("UI-Live 21/21");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("E2E über UI-Regel 8/8");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Rollback auf 4.6.8 10/10");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("includeKeys=true verliert durch den vorbestehenden SSL-Context-Rebind die HTTP-Antwort");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("includeKeys=false liefert HTTP 200");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("UsersBackupProvider/importDevices-Seiteneffekte");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Squid/-common bleibt 7.8-1+eblocker4");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("network-tools 2.4.5");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("29 Backports sind unverändert");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Für 4.6.9 werden keine neuen VM-/RPi-Images gebaut");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("4.6.4 bleibt letztes VM-Image, 4.6.8 letztes RPi-Image");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Alle 4.6.8-Inhalte");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("4.6.7 (Downloadschutz-Gate über Squid RESPMOD/QUIC, Controlbar-Detailanzeige blockierter URLs), 4.6.6 (WebSocket-/WebTransport-Handshake-Fix) sowie 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten");
        expect(enSplash.TOOLBAR.TITLE).toBe('eBlockerOS Release 4.6.9');
        expect(enSplash.MENU_LABEL).toBe('New in eBlockerOS 4.6.9');
        expect(deSplash.TOOLBAR.TITLE).toBe('Neues eBlockerOS Release 4.6.9');
        expect(deSplash.MENU_LABEL).toBe('Neu in eBlockerOS 4.6.9');
        const enMessages = (sharedEn as any).SHARED.MESSAGES;
        const deMessages = (sharedDe as any).SHARED.MESSAGES;
        for (const messages of [enMessages, deMessages]) {
            for (const key of ['MESSAGE_RELEASE_NOTES_CONTENT', 'MESSAGE_PATCH_RELEASE_NOTES_CONTENT']) {
                expect(messages[key]).toContain('4.6.9');
                expect(messages[key]).toContain('4.6.8');
                expect(messages[key]).toContain('4.6.7');
                expect(messages[key]).toContain('4.6.6');
                expect(messages[key]).toContain('4.6.5');
                expect(messages[key]).toContain('4.6.4');
                expect(messages[key]).toContain('4.6.3');
                expect(messages[key]).toContain('4.6.2');
                expect(messages[key]).toContain('4.6.1');
            }
            expect(messages.MESSAGE_RELEASE_NOTES_URL).toBe(releaseUrl);
            expect(messages.MESSAGE_PATCH_RELEASE_NOTES_URL).toBe(releaseUrl);
            expect(messages.MESSAGE_RELEASE_NOTES_URL).not.toContain('v4.6.8');
            expect(messages.MESSAGE_PATCH_RELEASE_NOTES_URL).not.toContain('v4.6.8');
        }
        for (const key of ['MESSAGE_RELEASE_NOTES_CONTENT', 'MESSAGE_PATCH_RELEASE_NOTES_CONTENT']) {
            expect(enMessages[key]).toContain('New in eBlockerOS 4.6.9');
            expect(enMessages[key]).toContain("local DNS zones can now be forwarded per zone to a resolver in your local network");
            expect(enMessages[key]).toContain("The new DNS firewall tab “Local DNS zones” manages enabled/disabled rules");
            expect(enMessages[key]).toContain("Validation accepts only internal targets");
            expect(enMessages[key]).toContain("CoreDNS 0.9-10 adds the localzones plugin");
            expect(enMessages[key]).toContain("hosts → filterstats → domainfilter → template → localzones → cache → resolverstats → forward");
            expect(enMessages[key]).toContain("Dependabot PR #52 updates the Maven Wrapper and org.tukaani:xz 1.13");
            expect(enMessages[key]).toContain("PR #53 updates github.com/andybalholm/brotli 1.2.7 in eblocker-tls-forwarder");
            expect(enMessages[key]).toContain("All 4.6.8 contents (Controlbar blocked requests readable/decoded/masked, Squid missing_content_type ACL fix)");
            expect(enMessages[key]).toContain("4.6.7 (download protection gate through Squid RESPMOD/QUIC, Controlbar blocked-request details), 4.6.6 (WebSocket/WebTransport handshake fix) and 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included");
            expect(enMessages[key]).not.toContain('the Controlbar now shows blocked requests in a readable, decoded and structured form');
            expect(deMessages[key]).toContain('Neu in eBlockerOS 4.6.9');
            expect(deMessages[key]).toContain("Lokale DNS-Zonen lassen sich jetzt je Zone gezielt an einen Resolver im lokalen Netz weiterleiten");
            expect(deMessages[key]).toContain("Der neue Tab „Lokale DNS-Zonen“ der DNS-Firewall verwaltet");
            expect(deMessages[key]).toContain("Die Validierung erlaubt nur interne Ziele");
            expect(deMessages[key]).toContain("CoreDNS 0.9-10 ergänzt das Plugin localzones");
            expect(deMessages[key]).toContain("hosts → filterstats → domainfilter → template → localzones → cache → resolverstats → forward");
            expect(deMessages[key]).toContain("Dependabot-PR #52 den Maven Wrapper und org.tukaani:xz auf 1.13");
            expect(deMessages[key]).toContain("PR #53 hebt github.com/andybalholm/brotli in eblocker-tls-forwarder auf 1.2.7");
            expect(deMessages[key]).toContain("Alle 4.6.8-Inhalte (Controlbar blockierte Aufrufe lesbar/dekodiert/maskiert, Squid-ACL missing_content_type)");
            expect(deMessages[key]).toContain("4.6.7 (Downloadschutz-Gate über Squid RESPMOD/QUIC, Controlbar-Detailanzeige blockierter URLs), 4.6.6 (WebSocket-/WebTransport-Handshake-Fix) sowie 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten");
            expect(deMessages[key]).not.toContain('Die Controlbar zeigt blockierte Aufrufe jetzt lesbar, dekodiert und strukturiert an');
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
