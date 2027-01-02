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
import { describe, expect, it, vi } from 'vitest';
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

    it('publishes matching 4.7.0 splash and message-center release-notes metadata', () => {
        const releaseUrl = 'https://github.com/shedowe19/eblocker/releases/tag/v4.7.0';
        const changelogUrl = 'https://github.com/shedowe19/eblocker/compare/v4.6.14...v4.7.0';
        const enSplash = (enSettings as any).ADMINCONSOLE.SPLASH_SCREEN;
        const deSplash = (deSettings as any).ADMINCONSOLE.SPLASH_SCREEN;
        for (const splash of [enSplash, deSplash]) {
            expect(splash.CARD.TITLE).toBe('eBlockerOS Release 4.7.0');
            expect(splash.CARD.TITLE).not.toContain('4.6.14');
            for (const v of ['4.7.0', '4.6.14', '4.6.13']) {
                expect(splash.CARD.INTRO).toContain(v);
            }
            expect(splash.CARD.LINK_TEXT).toBe('Release Notes');
            expect(splash.CARD.LINK_URL).toBe(releaseUrl);
            expect(splash.CARD.LINK_URL).not.toContain('v4.6.14');
            expect(splash.CARD.LINK_URL).not.toContain('v4.6.13');
            for (const key of ['LI_1', 'LI_2', 'LI_3']) {
                expect(splash.CARD.HIGHLIGHTS[key]).toContain('<strong>');
            }
            expect(Object.keys(splash.CARD.HIGHLIGHTS).filter((key) => key.startsWith('LI_')).sort()).toEqual(['LI_1', 'LI_2', 'LI_3']);
            expect(splash.CARD.HIGHLIGHTS.LI_1).not.toContain('<strong>Hotfix: device list export works again');
            expect(splash.CARD.HIGHLIGHTS.LI_1).not.toContain('<strong>Hotfix: Gerätelisten-Export funktioniert wieder');
        }
        expect(enSplash.CARD.INTRO).toContain("eBlockerOS 4.7.0 (January 2, 2027) is a major feature and hardening release on top of 4.6.14");
        expect(enSplash.CARD.INTRO).toContain("Tor strict mode");
        expect(enSplash.CARD.INTRO).toContain("WireGuard provider and server support");
        expect(enSplash.CARD.INTRO).toContain("developer statistics and DNS cache insights");
        expect(enSplash.CARD.INTRO).toContain("diagnostics privacy and security hardening");
        expect(enSplash.CARD.INTRO).toContain("UI, help and device-list improvements");
        expect(enSplash.CARD.INTRO).toContain("history archive with USB-verified reset");
        expect(enSplash.CARD.INTRO).toContain("diagnostics anonymization");
        expect(enSplash.CARD.INTRO).toContain("HTTPS exception v7 backup/restore");
        expect(enSplash.CARD.INTRO).toContain("No new 4.7.0 VM or RPi images are built");
        expect(enSplash.CARD.INTRO).toContain("4.6.14, 4.6.13 and older contents remain included");
        expect(enSplash.CARD.INTRO).toContain("latest VM image 4.6.4, latest RPi image 4.6.8; Pi off");
        expect(enSplash.CARD.INTRO).toContain(changelogUrl);
        expect(enSplash.CARD.INTRO).not.toContain('eBlockerOS 4.6.14 is a hotfix release');
        expect(enSplash.CARD.INTRO).not.toContain('eBlockerOS 4.6.13 bundles the CalimerO76 backlog fixes');
        expect(enSplash.CARD.INTRO).not.toContain('device list export regression (DEFECT-1)');
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("Tor strict mode");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("fail-closed Tor routing");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("IPv6 and QUIC");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("REFUSED");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("Probes and a watchdog");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("honest status");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("limits");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("Personal Firewall and device analysis");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("clear breakdown");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("jump to the matching rule");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("scope-confirmed handoff to the central lists");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("TLS/QUIC connection context");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("honest provenance");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("pre-roll recording");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("temporary exceptions");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("PF exception closure");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("privacy-respecting device analysis");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("Modernized updater and security");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("Download and install are now separate steps");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("quiet-network windows");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("restart bundling");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("connection draining");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("reboot gate with live UI status");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("root-only");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("race-safe migration");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("root-safe diagnostics reads and publishing");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("C-1 hardening");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("WireGuard");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("HTTPS-backup");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("dependencies");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).not.toContain('No new 4.6.14 images');
        expect(deSplash.CARD.INTRO).toContain("eBlockerOS 4.7.0 (2. Januar 2027) ist ein großes Funktions- und Härtungs-Release auf Basis von 4.6.14");
        expect(deSplash.CARD.INTRO).toContain("Tor-Strict-Modus");
        expect(deSplash.CARD.INTRO).toContain("WireGuard-Provider- und -Server-Unterstützung");
        expect(deSplash.CARD.INTRO).toContain("Entwickler-Statistiken");
        expect(deSplash.CARD.INTRO).toContain("DNS-Cache-Einblicke");
        expect(deSplash.CARD.INTRO).toContain("Datenschutz- und Sicherheits-Härtung der Diagnose");
        expect(deSplash.CARD.INTRO).toContain("Verlaufsarchiv mit USB-verifiziertem Reset");
        expect(deSplash.CARD.INTRO).toContain("Diagnose-Anonymisierung");
        expect(deSplash.CARD.INTRO).toContain("HTTPS-Ausnahmen-Backup/Wiederherstellung (v7)");
        expect(deSplash.CARD.INTRO).toContain("Für 4.7.0 werden keine neuen VM-/RPi-Images gebaut");
        expect(deSplash.CARD.INTRO).toContain("4.6.14, 4.6.13 und älter bleiben enthalten");
        expect(deSplash.CARD.INTRO).toContain("letztes VM-Image 4.6.4, letztes RPi-Image 4.6.8; Pi aus");
        expect(deSplash.CARD.INTRO).toContain(changelogUrl);
        expect(deSplash.CARD.INTRO).not.toContain('eBlockerOS 4.6.14 ist ein Hotfix-Release');
        expect(deSplash.CARD.INTRO).not.toContain('eBlockerOS 4.6.13 bündelt die CalimerO76-Backlog-Fixes');
        expect(deSplash.CARD.INTRO).not.toContain('Regression beim Gerätelisten-Export (DEFECT-1)');
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("Tor-Strict-Modus");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("fail-closed Tor-Weiterleitung pro Gerät");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("IPv6 und QUIC");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("REFUSED");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("Probes und ein Watchdog");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("ehrlichen Status");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("Grenzen");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("Persönliche Firewall und Geräteanalyse");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("klarer Aufschlüsselung");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("Sprung zur passenden Regel");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("bereichsbestätigten Übergabe an die zentralen Listen");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("TLS-/QUIC-Verbindungskontext");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("ehrlicher Herkunftsangabe");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("Pre-Roll-Aufzeichnung");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("temporäre Ausnahmen");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("Abschluss von PF-Ausnahmen");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("datenschutzfreundlicher Geräteanalyse");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Modernisierter Updater und Sicherheit");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Download und Installation sind jetzt getrennte Schritte");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Ruhe-Netzwerk-Fenstern");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("gebündelten Neustarts");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Verbindungs-Drain");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Reboot-Gate mit Live-Status in der UI");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("nur noch für root lesbar");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("race-sicherer Migration");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("root-sicheren Diagnose-Lese- und Veröffentlichungswegen");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("C-1-Härtung");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("WireGuard");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("HTTPS-Backup");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Abhängigkeiten");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).not.toContain('Keine neuen 4.6.14-Images');
        expect(enSplash.TOOLBAR.TITLE).toBe('eBlockerOS Release 4.7.0');
        expect(enSplash.MENU_LABEL).toBe('New in eBlockerOS 4.7.0');
        expect(deSplash.TOOLBAR.TITLE).toBe('Neues eBlockerOS Release 4.7.0');
        expect(deSplash.MENU_LABEL).toBe('Neu in eBlockerOS 4.7.0');
        expect(enSplash.TOOLBAR.TITLE).not.toContain('4.6.14');
        expect(enSplash.MENU_LABEL).not.toContain('4.6.14');
        expect(deSplash.TOOLBAR.TITLE).not.toContain('4.6.14');
        expect(deSplash.MENU_LABEL).not.toContain('4.6.14');
        const enMessages = (sharedEn as any).SHARED.MESSAGES;
        const deMessages = (sharedDe as any).SHARED.MESSAGES;
        for (const messages of [enMessages, deMessages]) {
            for (const key of ['MESSAGE_RELEASE_NOTES_CONTENT', 'MESSAGE_PATCH_RELEASE_NOTES_CONTENT']) {
                for (const v of ['4.7.0', '4.6.14', '4.6.13']) {
                    expect(messages[key]).toContain(v);
                }
                expect(messages[key]).toContain(releaseUrl);
                expect(messages[key]).toContain(changelogUrl);
            }
            expect(messages.MESSAGE_RELEASE_NOTES_URL).toBe(releaseUrl);
            expect(messages.MESSAGE_PATCH_RELEASE_NOTES_URL).toBe(releaseUrl);
            expect(messages.MESSAGE_RELEASE_NOTES_URL).not.toContain('v4.6.14');
            expect(messages.MESSAGE_PATCH_RELEASE_NOTES_URL).not.toContain('v4.6.14');
            expect(messages.MESSAGE_RELEASE_NOTES_URL).not.toContain('v4.6.13');
            expect(messages.MESSAGE_PATCH_RELEASE_NOTES_URL).not.toContain('v4.6.13');
        }
        for (const key of ['MESSAGE_RELEASE_NOTES_CONTENT', 'MESSAGE_PATCH_RELEASE_NOTES_CONTENT']) {
            expect(enMessages[key]).toContain("New in eBlockerOS 4.7.0");
            expect(enMessages[key]).toContain("major feature and hardening release on top of 4.6.14");
            expect(enMessages[key]).toContain("Tor strict mode with fail-closed per-device routing incl. IPv6/QUIC and DNS-outage REFUSED");
            expect(enMessages[key]).toContain("Personal Firewall decisions with breakdown, rule jump and TLS/QUIC context");
            expect(enMessages[key]).toContain("privacy-respecting device analysis");
            expect(enMessages[key]).toContain("separate download/install, quiet-network windows, restart bundling and reboot gate with live UI status");
            expect(enMessages[key]).toContain("root-only updater/DHCP logs with race-safe migration");
            expect(enMessages[key]).toContain("root-safe diagnostics incl. C-1");
            expect(enMessages[key]).toContain("WireGuard/HTTPS-backup/dependencies");
            expect(enMessages[key]).toContain("all 4.6.14, 4.6.13 and older contents remain included");
            expect(enMessages[key]).toContain("no new 4.7.0 VM/RPi images; latest VM 4.6.4, latest RPi 4.6.8; Pi off");
            expect(enMessages[key]).toContain("Full Changelog");
            expect(enMessages[key]).not.toContain('New in eBlockerOS 4.6.14');
            expect(enMessages[key]).not.toContain('hotfix for the device list export regression');
            expect(enMessages[key]).not.toContain('No new 4.6.14 VM/RPi images');
            expect(enMessages[key]).not.toContain('New in eBlockerOS 4.6.13');
            expect(enMessages[key]).not.toContain('No new 4.6.13 VM/RPi images');
            expect(enMessages[key]).not.toContain('CalimerO76 backlog fixes and features on top of 4.6.12');
            expect(deMessages[key]).toContain("Neu in eBlockerOS 4.7.0");
            expect(deMessages[key]).toContain("großes Funktions- und Härtungs-Release auf Basis von 4.6.14");
            expect(deMessages[key]).toContain("Tor-Strict-Modus mit fail-closed Routing pro Gerät inkl. IPv6/QUIC und REFUSED bei DNS-Ausfällen");
            expect(deMessages[key]).toContain("Entscheidungen der Persönlichen Firewall mit Aufschlüsselung, Regelsprung und TLS-/QUIC-Kontext");
            expect(deMessages[key]).toContain("datenschutzfreundlicher Geräteanalyse");
            expect(deMessages[key]).toContain("getrennter Download/Installation, Ruhe-Netzwerk-Fenster, Neustart-Bündelung und Reboot-Gate mit Live-UI-Status");
            expect(deMessages[key]).toContain("root-only Updater-/DHCP-Logs mit race-sicherer Migration");
            expect(deMessages[key]).toContain("root-sichere Diagnose inkl. C-1");
            expect(deMessages[key]).toContain("WireGuard/HTTPS-Backup/Abhängigkeiten");
            expect(deMessages[key]).toContain("alle Inhalte aus 4.6.14, 4.6.13 und älter bleiben enthalten");
            expect(deMessages[key]).toContain("keine neuen 4.7.0 VM-/RPi-Images; letztes VM 4.6.4, letztes RPi 4.6.8; Pi aus");
            expect(deMessages[key]).toContain("Vollständiges Changelog");
            expect(deMessages[key]).not.toContain('Neu in eBlockerOS 4.6.14');
            expect(deMessages[key]).not.toContain('Hotfix für die Regression beim Gerätelisten-Export');
            expect(deMessages[key]).not.toContain('Keine neuen 4.6.14 VM-/RPi-Images');
            expect(deMessages[key]).not.toContain('Neu in eBlockerOS 4.6.13');
            expect(deMessages[key]).not.toContain('Keine neuen 4.6.13 VM-/RPi-Images');
            expect(deMessages[key]).not.toContain('CalimerO76-Backlog-Fixes und -Features auf Basis von 4.6.12');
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

    it('opens contextual help for mapped templates and keeps filtered rich-text dialogs as unmapped fallback', async () => {
        const i18n = createI18n(settingsMessages, 'en');
        const dialog = new DialogController();
        const dialogService = new DialogService(dialog);
        const openHelp = vi.fn();
        const ctx = { i18n, dialog, dialogService, openHelp } as unknown as SettingsContext;

        const wrapper = mount(HelpIcon, {
            props: { template: 'app/components/system/diagnostics/help-diagnostics.template.html' },
            global: { provide: { [settingsContextKey]: ctx } }
        });
        await wrapper.get('button').trigger('click');
        expect(openHelp).toHaveBeenCalledWith({ topic: 'troubleshooting' });
        expect(dialog.entries).toHaveLength(0);

        const inline = mount(HelpInline, {
            props: { template: 'app/components/filters/advanced/help-filters-web-rtc.template.html' },
            global: { provide: { [settingsContextKey]: ctx } }
        });
        await inline.get('button').trigger('click');
        expect(openHelp).toHaveBeenCalledWith({ topic: 'blocker' });
        expect(openHelp).toHaveBeenCalledTimes(2);
        expect(dialog.entries).toHaveLength(0);

        // Unmapped templates keep the legacy dialog with only keys present in the locale.
        const fallback = mount(HelpIcon, {
            props: { template: 'app/components/help/help-icon.component.html' },
            global: { provide: { [settingsContextKey]: ctx } }
        });
        await fallback.get('button').trigger('click');
        expect(openHelp).toHaveBeenCalledTimes(2);
        expect(dialog.entries).toHaveLength(1);
        const props = dialog.entries[0].props;
        expect(props.titleKey).toBe('HELP_ICON.ICON');
        expect(props.textKeys).toEqual(['HELP_ICON.ICON', 'HELP_ICON.BUTTON.CLOSE']);
        expect(props.textKeys.every((key: string) => i18n.has(key))).toBe(true);
        expect(props.richText).toBe(true);
        dialog.cancelAll();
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
