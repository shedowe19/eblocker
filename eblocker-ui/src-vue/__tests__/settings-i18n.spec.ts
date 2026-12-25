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

    it('publishes matching 4.6.7 splash and message-center release-notes metadata', () => {
        const releaseUrl = 'https://github.com/shedowe19/eblocker/releases/tag/v4.6.7';
        const enSplash = (enSettings as any).ADMINCONSOLE.SPLASH_SCREEN;
        const deSplash = (deSettings as any).ADMINCONSOLE.SPLASH_SCREEN;
        for (const splash of [enSplash, deSplash]) {
            expect(splash.CARD.TITLE).toBe('eBlockerOS Release 4.6.7');
            expect(splash.CARD.TITLE).not.toContain('4.6.6');
            expect(splash.CARD.INTRO).toContain('4.6.7');
            expect(splash.CARD.INTRO).toContain('4.6.6');
            expect(splash.CARD.INTRO).toContain('4.6.5');
            expect(splash.CARD.INTRO).toContain('4.6.4');
            expect(splash.CARD.INTRO).toContain('4.6.3');
            expect(splash.CARD.INTRO).toContain('4.6.2');
            expect(splash.CARD.INTRO).toContain('4.6.1');
            expect(splash.CARD.LINK_TEXT).toBe('Release Notes');
            expect(splash.CARD.LINK_URL).toBe(releaseUrl);
            expect(splash.CARD.LINK_URL).not.toContain('v4.6.6');
            for (const key of ['LI_1', 'LI_2', 'LI_3']) {
                expect(splash.CARD.HIGHLIGHTS[key]).toContain('<strong>');
            }
        }
        expect(enSplash.CARD.INTRO).toContain('download protection now also covers downloads without Content-Type');
        expect(enSplash.CARD.INTRO).toContain('text/plain, Content-Disposition attachments and dangerous URL extensions');
        expect(enSplash.CARD.INTRO).toContain('as well as downloads over QUIC/HTTP3');
        expect(enSplash.CARD.INTRO).toContain('EICAR test files, archives and documents are inspected and blocked by the EICAR/archive/ClamAV/VirusTotal processors');
        expect(enSplash.CARD.INTRO).toContain('missing_content_type, content_disposition_attachment and download_extension ACLs');
        expect(enSplash.CARD.INTRO).toContain('dynamic download_response only while download protection is STANDARD/STRICT');
        expect(enSplash.CARD.INTRO).toContain('mode changes rewrite squid.conf; OFF stays HTML-only');
        expect(enSplash.CARD.INTRO).toContain('QUIC/HTTP3 RESPMOD parity for missing/empty Content-Type');
        expect(enSplash.CARD.INTRO).toContain('dangerous/archive/document URL suffixes');
        expect(enSplash.CARD.INTRO).toContain('-max-icap-body limit, large media streaming, ICAP errors fail closed');
        expect(enSplash.CARD.INTRO).toContain('tunnel/CONNECT paths unchanged');
        expect(enSplash.CARD.INTRO).toContain('In the Controlbar Tracker and Ads menus, clicking a domain now shows the exact blocked requests/URLs');
        expect(enSplash.CARD.INTRO).toContain('keyboard support (Enter/Space) and dark/light styling; UI-only, no backend change');
        expect(enSplash.CARD.INTRO).toContain('No further changes are included');
        expect(enSplash.CARD.INTRO).toContain('4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included');
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain('Download protection gating in Squid fixed');
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain('secure.eicar.org/eicar.com');
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain('missing_content_type, content_disposition_attachment and download_extension ACLs');
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain('download_response only while download protection is STANDARD/STRICT');
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain('OFF the gate stays HTML-only');
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain('QUIC/HTTP3 RESPMOD parity');
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain('missing/empty Content-Type');
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain('-max-icap-body');
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain('ICAP errors fail closed');
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain('tunnel/CONNECT paths are unchanged');
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain('Controlbar details, verification and no further changes');
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain('clicking a domain shows the exact blocked requests/URLs');
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain('keyboard support and dark/light styling (UI-only, no backend change)');
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain('EICAR/archive/ClamAV/VirusTotal processors');
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain('73 top-level tests');
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain('2963 icapserver tests');
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain('586 tests in 46 files');
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain('Squid/-common stays 7.8-1+eblocker4');
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain('CoreDNS 0.9-9');
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain('network-tools 2.4.5');
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain('29 backports are unchanged');
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain('VM106 live checks');
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain('4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included');
        expect(deSplash.CARD.INTRO).toContain('Der Downloadschutz greift jetzt auch bei Downloads ohne Content-Type');
        expect(deSplash.CARD.INTRO).toContain('text/plain, Content-Disposition-Anhängen und gefährlichen URL-Endungen');
        expect(deSplash.CARD.INTRO).toContain('sowie bei Downloads über QUIC/HTTP3');
        expect(deSplash.CARD.INTRO).toContain('EICAR-Testdateien, Archive und Dokumente');
        expect(deSplash.CARD.INTRO).toContain('missing_content_type, content_disposition_attachment und download_extension');
        expect(deSplash.CARD.INTRO).toContain('dynamisches download_response nur bei Download Protection STANDARD/STRICT');
        expect(deSplash.CARD.INTRO).toContain('Moduswechsel schreiben squid.conf neu; OFF bleibt HTML-only');
        expect(deSplash.CARD.INTRO).toContain('QUIC/HTTP3-RESPMOD-Parität für fehlenden/leeren Content-Type');
        expect(deSplash.CARD.INTRO).toContain('Content-Disposition-Anhang und gefährliche/Archiv-/Dokument-Endungen');
        expect(deSplash.CARD.INTRO).toContain('-max-icap-body-Limit, große Medien werden gestreamt, ICAP-Fehler fail closed');
        expect(deSplash.CARD.INTRO).toContain('Tunnel-/CONNECT-Pfade unverändert');
        expect(deSplash.CARD.INTRO).toContain('Im Controlbar-Menü Tracker/Werbung zeigt ein Klick auf eine Domain jetzt die genauen blockierten Aufrufe/URLs');
        expect(deSplash.CARD.INTRO).toContain('Tastaturbedienung (Enter/Leertaste) und Dark/Light-Darstellung; nur UI, keine Backend-Änderung');
        expect(deSplash.CARD.INTRO).toContain('Weitere Änderungen gibt es nicht');
        expect(deSplash.CARD.INTRO).toContain('4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten');
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain('Downloadschutz-Gate in Squid repariert');
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain('secure.eicar.org/eicar.com');
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain('missing_content_type, content_disposition_attachment und download_extension');
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain('download_response nur bei Download Protection STANDARD/STRICT');
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain('OFF bleibt das Gate HTML-only');
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain('QUIC/HTTP3-RESPMOD-Parität');
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain('fehlenden/leeren Content-Type');
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain('-max-icap-body');
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain('ICAP-Fehler bleiben fail closed');
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain('Tunnel-/CONNECT-Pfade unverändert');
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain('Controlbar-Details, Verifiziertes und keine weiteren Änderungen');
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain('zeigt ein Klick auf eine Domain die genauen blockierten Aufrufe/URLs');
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain('Tastaturbedienung und Dark/Light-Darstellung (nur UI, keine Backend-Änderung)');
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain('EICAR-/Archiv-/ClamAV-/VirusTotal-Processorn');
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain('73 Top-Level-Tests');
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain('2963 icapserver-Tests');
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain('586 Tests in 46 Dateien');
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain('Squid/-common bleibt 7.8-1+eblocker4');
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain('CoreDNS 0.9-9');
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain('network-tools 2.4.5');
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain('29 Backports sind unverändert');
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain('VM106-Live-Checks');
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain('4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten');
        expect(enSplash.TOOLBAR.TITLE).toBe('eBlockerOS Release 4.6.7');
        expect(enSplash.MENU_LABEL).toBe('New in eBlockerOS 4.6.7');
        expect(deSplash.TOOLBAR.TITLE).toBe('Neues eBlockerOS Release 4.6.7');
        expect(deSplash.MENU_LABEL).toBe('Neu in eBlockerOS 4.6.7');
        const enMessages = (sharedEn as any).SHARED.MESSAGES;
        const deMessages = (sharedDe as any).SHARED.MESSAGES;
        for (const messages of [enMessages, deMessages]) {
            for (const key of ['MESSAGE_RELEASE_NOTES_CONTENT', 'MESSAGE_PATCH_RELEASE_NOTES_CONTENT']) {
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
            expect(messages.MESSAGE_RELEASE_NOTES_URL).not.toContain('v4.6.6');
            expect(messages.MESSAGE_PATCH_RELEASE_NOTES_URL).not.toContain('v4.6.6');
        }
        for (const key of ['MESSAGE_RELEASE_NOTES_CONTENT', 'MESSAGE_PATCH_RELEASE_NOTES_CONTENT']) {
            expect(enMessages[key]).toContain('New in eBlockerOS 4.6.7');
            expect(enMessages[key]).toContain('download protection now also covers downloads without Content-Type');
            expect(enMessages[key]).toContain('text/plain, Content-Disposition attachments and dangerous URL extensions');
            expect(enMessages[key]).toContain('as well as downloads over QUIC/HTTP3');
            expect(enMessages[key]).toContain('EICAR test files, archives and documents are inspected and blocked');
            expect(enMessages[key]).toContain('eblocker-icapserver');
            expect(enMessages[key]).toContain('missing_content_type, content_disposition_attachment and download_extension ACLs');
            expect(enMessages[key]).toContain('dynamic download_response only while download protection is STANDARD/STRICT');
            expect(enMessages[key]).toContain('mode changes rewrite squid.conf; OFF stays HTML-only');
            expect(enMessages[key]).toContain('eblocker-quic-proxy');
            expect(enMessages[key]).toContain('QUIC/HTTP3 RESPMOD parity for missing/empty Content-Type');
            expect(enMessages[key]).toContain('-max-icap-body limit, large media streaming, ICAP errors fail closed');
            expect(enMessages[key]).toContain('tunnel/CONNECT paths unchanged');
            expect(enMessages[key]).toContain('In the Controlbar Tracker and Ads menus, clicking a domain now shows the exact blocked requests/URLs');
            expect(enMessages[key]).toContain('keyboard support (Enter/Space) and dark/light styling; UI-only, no backend change');
            expect(enMessages[key]).toContain('No further changes are included');
            expect(enMessages[key]).toContain('4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included');
            expect(deMessages[key]).toContain('Neu in eBlockerOS 4.6.7');
            expect(deMessages[key]).toContain('Der Downloadschutz greift jetzt auch bei Downloads ohne Content-Type');
            expect(deMessages[key]).toContain('text/plain, Content-Disposition-Anhängen und gefährlichen URL-Endungen');
            expect(deMessages[key]).toContain('sowie bei Downloads über QUIC/HTTP3');
            expect(deMessages[key]).toContain('EICAR-Testdateien, Archive und Dokumente');
            expect(deMessages[key]).toContain('eblocker-icapserver');
            expect(deMessages[key]).toContain('missing_content_type, content_disposition_attachment und download_extension');
            expect(deMessages[key]).toContain('dynamisches download_response nur bei Download Protection STANDARD/STRICT');
            expect(deMessages[key]).toContain('Moduswechsel schreiben squid.conf neu; OFF bleibt HTML-only');
            expect(deMessages[key]).toContain('eblocker-quic-proxy');
            expect(deMessages[key]).toContain('QUIC/HTTP3-RESPMOD-Parität für fehlenden/leeren Content-Type');
            expect(deMessages[key]).toContain('-max-icap-body-Limit, große Medien werden gestreamt, ICAP-Fehler fail closed');
            expect(deMessages[key]).toContain('Tunnel-/CONNECT-Pfade unverändert');
            expect(deMessages[key]).toContain('Im Controlbar-Menü Tracker/Werbung zeigt ein Klick auf eine Domain jetzt die genauen blockierten Aufrufe/URLs');
            expect(deMessages[key]).toContain('Tastaturbedienung (Enter/Leertaste) und Dark/Light-Darstellung; nur UI, keine Backend-Änderung');
            expect(deMessages[key]).toContain('Weitere Änderungen gibt es nicht');
            expect(deMessages[key]).toContain('4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten');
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
