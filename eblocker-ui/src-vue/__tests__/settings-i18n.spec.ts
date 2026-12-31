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

    it('publishes matching 4.6.14 splash and message-center release-notes metadata', () => {
        const releaseUrl = 'https://github.com/shedowe19/eblocker/releases/tag/v4.6.14';
        const enSplash = (enSettings as any).ADMINCONSOLE.SPLASH_SCREEN;
        const deSplash = (deSettings as any).ADMINCONSOLE.SPLASH_SCREEN;
        for (const splash of [enSplash, deSplash]) {
            expect(splash.CARD.TITLE).toBe('eBlockerOS Release 4.6.14');
            expect(splash.CARD.TITLE).not.toContain('4.6.13');
            for (const v of ['4.6.14', '4.6.13', '4.6.12']) {
                expect(splash.CARD.INTRO).toContain(v);
            }
            expect(splash.CARD.LINK_TEXT).toBe('Release Notes');
            expect(splash.CARD.LINK_URL).toBe(releaseUrl);
            expect(splash.CARD.LINK_URL).not.toContain('v4.6.13');
            expect(splash.CARD.LINK_URL).not.toContain('v4.6.12');
            for (const key of ['LI_1', 'LI_2', 'LI_3']) {
                expect(splash.CARD.HIGHLIGHTS[key]).toContain('<strong>');
            }
            expect(Object.keys(splash.CARD.HIGHLIGHTS).filter((key) => key.startsWith('LI_')).sort()).toEqual(['LI_1', 'LI_2', 'LI_3']);
            expect(splash.CARD.HIGHLIGHTS.LI_1).not.toContain('<strong>Firewall, DNS and device-switch fixes');
            expect(splash.CARD.HIGHLIGHTS.LI_1).not.toContain('<strong>Firewall-, DNS- und Gerätewechsel-Fixes');
        }
        expect(enSplash.CARD.INTRO).toContain("eBlockerOS 4.6.14 is a hotfix release on top of 4.6.13");
        expect(enSplash.CARD.INTRO).toContain("device list export regression (DEFECT-1)");
        expect(enSplash.CARD.INTRO).toContain("?type=csv|tsv|xlsx");
        expect(enSplash.CARD.INTRO).toContain("reserves `format` for media-type negotiation");
        expect(enSplash.CARD.INTRO).toContain("CoreDNS 0.9-13 with the cachestats plugin");
        expect(enSplash.CARD.INTRO).toContain("No new 4.6.14 VM or RPi images");
        expect(enSplash.CARD.INTRO).toContain("4.6.12 and older contents remain included");
        expect(enSplash.CARD.INTRO).toContain("central domain rules are not yet part of the configuration backup");
        expect(enSplash.CARD.INTRO).not.toContain('eBlockerOS 4.6.13 bundles the CalimerO76 backlog fixes');
        expect(enSplash.CARD.INTRO).not.toContain('All 4.6.12 contents retained, new README');
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("Hotfix: device list export works again over the real HTTP server (DEFECT-1)");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("Request.parseQueryString copied query parameters into headers");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("lacked .noSerialization()");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("HTTP 500 (nesting depth)");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("strict Format.fromString");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("DeviceExportHttpIntegrationTest");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("CSV/TSV 200");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("XLSX 200 valid OOXML");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("format=csv and type=pdf 400");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("no auth 401");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("POST 405");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("PR #78, commit 0878e9ee, merge 3da3eaf6");
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain("VM106 4.6.13 live 61/65 with this DEFECT-1");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("All 4.6.13 contents retained");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("CalimerO76 backlog fixes and features (PRs #65, #67, #69, #70, #72, #74");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("central domain rules with preview/conflicts/undo/precedence");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("README for users and developers (PR #73)");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("CoreDNS 0.9-13 (0.9-12 -> 0.9-13 bump, cachestats plugin");
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain("4.6.12/4.6.11/4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("No new 4.6.14 images, verification and follow-ups");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("no new 4.6.14 VM/RPi images are built");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("latest VM image 4.6.4, latest RPi image 4.6.8");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("Maven 3251 icapserver tests (0 failures/errors, 7 skipped)");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("Vitest 760/760 in 60 files");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("CoreDNS Go tests 6 packages");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("CI release-assets 7/7");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("central domain rules not yet in configuration backup");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("APP-01 VM image window mapping unproven");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain("developer-mode accessibility reachability open");
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).not.toContain('No new 4.6.13 VM/RPi images');
        expect(deSplash.CARD.INTRO).toContain("eBlockerOS 4.6.14 ist ein Hotfix-Release auf Basis von 4.6.13");
        expect(deSplash.CARD.INTRO).toContain("Regression beim Gerätelisten-Export (DEFECT-1)");
        expect(deSplash.CARD.INTRO).toContain("?type=csv|tsv|xlsx");
        expect(deSplash.CARD.INTRO).toContain("`format` für die Media-Type-Aushandlung reserviert");
        expect(deSplash.CARD.INTRO).toContain("CoreDNS 0.9-13 mit dem cachestats-Plugin");
        expect(deSplash.CARD.INTRO).toContain("Für 4.6.14 werden keine neuen VM-/RPi-Images gebaut");
        expect(deSplash.CARD.INTRO).toContain("4.6.12- und ältere Inhalte bleiben enthalten");
        expect(deSplash.CARD.INTRO).toContain("zentrale Domain-Regeln sind noch nicht im Konfigurations-Backup");
        expect(deSplash.CARD.INTRO).not.toContain('eBlockerOS 4.6.13 bündelt die CalimerO76-Backlog-Fixes');
        expect(deSplash.CARD.INTRO).not.toContain('Alle 4.6.12-Inhalte erhalten, neues README');
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("Hotfix: Gerätelisten-Export funktioniert wieder über den echten HTTP-Server (DEFECT-1)");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("Request.parseQueryString kopierte Query-Parameter in Header");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("fehlte .noSerialization()");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("HTTP 500 (Verschachtelungstiefe)");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("striktes Format.fromString");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("DeviceExportHttpIntegrationTest");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("CSV/TSV 200");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("XLSX 200 gültiges OOXML");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("format=csv und type=pdf 400");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("ohne Auth 401");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("POST 405");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("PR #78, Commit 0878e9ee, Merge 3da3eaf6");
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain("VM106 4.6.13 live 61/65 mit diesem DEFECT-1");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("Alle 4.6.13-Inhalte erhalten");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("CalimerO76-Backlog-Fixes und -Features (PRs #65, #67, #69, #70, #72, #74");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("zentrale Domain-Regeln mit Vorschau/Konflikten/Undo/Vorrang");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("README für Anwender und Entwickler (PR #73)");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("CoreDNS 0.9-13 (Bump 0.9-12 -> 0.9-13, cachestats-Plugin");
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain("4.6.12/4.6.11/4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Keine neuen 4.6.14-Images, Verifikation und Follow-ups");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("keine neuen VM-/RPi-Images gebaut");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("letztes VM-Image 4.6.4, letztes RPi-Image 4.6.8");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Maven 3251 icapserver-Tests (0 Fehler, 7 übersprungen)");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Vitest 760/760 in 60 Dateien");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("CoreDNS-Go-Tests 6 Pakete");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("CI release-assets 7/7");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("zentrale Domain-Regeln noch nicht im Konfigurations-Backup");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("APP-01-Fenster-Mapping im VM-Image nicht belegt");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain("Developer-Mode-Accessibility-Erreichbarkeit offen");
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).not.toContain('Für 4.6.13 werden keine neuen VM-/RPi-Images gebaut');
        expect(enSplash.TOOLBAR.TITLE).toBe('eBlockerOS Release 4.6.14');
        expect(enSplash.MENU_LABEL).toBe('New in eBlockerOS 4.6.14');
        expect(deSplash.TOOLBAR.TITLE).toBe('Neues eBlockerOS Release 4.6.14');
        expect(deSplash.MENU_LABEL).toBe('Neu in eBlockerOS 4.6.14');
        expect(enSplash.TOOLBAR.TITLE).not.toContain('4.6.13');
        expect(enSplash.MENU_LABEL).not.toContain('4.6.13');
        expect(deSplash.TOOLBAR.TITLE).not.toContain('4.6.13');
        expect(deSplash.MENU_LABEL).not.toContain('4.6.13');
        const enMessages = (sharedEn as any).SHARED.MESSAGES;
        const deMessages = (sharedDe as any).SHARED.MESSAGES;
        for (const messages of [enMessages, deMessages]) {
            for (const key of ['MESSAGE_RELEASE_NOTES_CONTENT', 'MESSAGE_PATCH_RELEASE_NOTES_CONTENT']) {
                for (const v of ['4.6.14', '4.6.13', '4.6.12', '4.6.11', '4.6.10', '4.6.9', '4.6.8', '4.6.7', '4.6.6', '4.6.5', '4.6.4', '4.6.3', '4.6.2', '4.6.1']) {
                    expect(messages[key]).toContain(v);
                }
            }
            expect(messages.MESSAGE_RELEASE_NOTES_URL).toBe(releaseUrl);
            expect(messages.MESSAGE_PATCH_RELEASE_NOTES_URL).toBe(releaseUrl);
            expect(messages.MESSAGE_RELEASE_NOTES_URL).not.toContain('v4.6.13');
            expect(messages.MESSAGE_PATCH_RELEASE_NOTES_URL).not.toContain('v4.6.13');
        }
        for (const key of ['MESSAGE_RELEASE_NOTES_CONTENT', 'MESSAGE_PATCH_RELEASE_NOTES_CONTENT']) {
            expect(enMessages[key]).toContain("New in eBlockerOS 4.6.14");
            expect(enMessages[key]).toContain("hotfix for the device list export regression (DEFECT-1)");
            expect(enMessages[key]).toContain("PR #78, commit 0878e9ee, merge 3da3eaf6");
            expect(enMessages[key]).toContain("All 4.6.13 contents retained");
            expect(enMessages[key]).toContain("No new 4.6.14 VM/RPi images (latest VM 4.6.4, latest RPi 4.6.8; Pi off)");
            expect(enMessages[key]).toContain("Maven 3251 icapserver (0 failures/errors, 7 skipped)");
            expect(enMessages[key]).toContain("Vitest 760/760 in 60 files");
            expect(enMessages[key]).toContain("CI release-assets 7/7");
            expect(enMessages[key]).not.toContain('New in eBlockerOS 4.6.13');
            expect(enMessages[key]).not.toContain('No new 4.6.13 VM/RPi images');
            expect(enMessages[key]).not.toContain('CalimerO76 backlog fixes and features on top of 4.6.12');
            expect(deMessages[key]).toContain("Neu in eBlockerOS 4.6.14");
            expect(deMessages[key]).toContain("Hotfix für die Regression beim Gerätelisten-Export (DEFECT-1)");
            expect(deMessages[key]).toContain("PR #78, Commit 0878e9ee, Merge 3da3eaf6");
            expect(deMessages[key]).toContain("Alle 4.6.13-Inhalte erhalten");
            expect(deMessages[key]).toContain("Keine neuen 4.6.14 VM-/RPi-Images (letztes VM 4.6.4, letztes RPi 4.6.8; Pi aus)");
            expect(deMessages[key]).toContain("Maven 3251 icapserver (0 Fehler, 7 übersprungen)");
            expect(deMessages[key]).toContain("Vitest 760/760 in 60 Dateien");
            expect(deMessages[key]).toContain("CI release-assets 7/7");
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
