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

    it('publishes matching 4.6.0 splash and message-center release-notes metadata', () => {
        const releaseUrl = 'https://github.com/shedowe19/eblocker/releases/tag/v4.6.0';
        const enSplash = (enSettings as any).ADMINCONSOLE.SPLASH_SCREEN;
        const deSplash = (deSettings as any).ADMINCONSOLE.SPLASH_SCREEN;
        for (const splash of [enSplash, deSplash]) {
            expect(splash.CARD.TITLE).toBe('eBlockerOS Release 4.6.0');
            expect(splash.CARD.INTRO).toContain('4.6.0');
            expect(splash.CARD.INTRO).toContain('4.5.2');
            expect(splash.CARD.LINK_TEXT).toBe('Release Notes');
            expect(splash.CARD.LINK_URL).toBe(releaseUrl);
            for (const key of ['LI_1', 'LI_2', 'LI_3']) {
                expect(splash.CARD.HIGHLIGHTS[key]).toContain('<strong>');
            }
        }
        expect(enSplash.CARD.INTRO).toContain('security updates');
        expect(enSplash.CARD.INTRO).toContain('Go 1.27.5/CoreDNS 1.15.0');
        expect(enSplash.CARD.INTRO).toContain('Squid 7.8 with FTP deny');
        expect(enSplash.CARD.INTRO).toContain('Unbound 1.26.3');
        expect(enSplash.CARD.INTRO).toContain('Tor 0.4.9.18');
        expect(enSplash.CARD.INTRO).toContain('OpenSSH 10.6p2');
        expect(enSplash.CARD.INTRO).toContain('PR #492');
        expect(enSplash.CARD.INTRO).toContain('content lists');
        expect(enSplash.CARD.INTRO).toContain('element picker');
        expect(enSplash.CARD.INTRO).toContain('Scriptlets 2.0');
        expect(enSplash.CARD.INTRO).toContain('status filter');
        expect(enSplash.CARD.INTRO).toContain('dark mode');
        expect(enSplash.CARD.INTRO).toContain('GitHub CORS fix');
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain('Go 1.27.5');
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain('CoreDNS 1.15.0');
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain('Squid 7.8');
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain('FTP deny');
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain('Unbound 1.26.3');
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain('Tor 0.4.9.18');
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain('OpenSSH 10.6p2');
        expect(enSplash.CARD.HIGHLIGHTS.LI_1).toContain('Bookworm backports');
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain('PR #492');
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain('content lists');
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain('element picker');
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain('Scriptlets 2.0');
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain('uBlock scriptlets');
        expect(enSplash.CARD.HIGHLIGHTS.LI_2).toContain('element-hiding rules');
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain('Personal Device Firewall');
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain('dark mode');
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain('GitHub CORS fix');
        expect(enSplash.CARD.HIGHLIGHTS.LI_3).toContain('github.githubassets.com');
        expect(deSplash.CARD.INTRO).toContain('Sicherheitsupdates');
        expect(deSplash.CARD.INTRO).toContain('Go 1.27.5/CoreDNS 1.15.0');
        expect(deSplash.CARD.INTRO).toContain('Squid 7.8 mit FTP-Sperre');
        expect(deSplash.CARD.INTRO).toContain('Unbound 1.26.3');
        expect(deSplash.CARD.INTRO).toContain('Tor 0.4.9.18');
        expect(deSplash.CARD.INTRO).toContain('OpenSSH 10.6p2');
        expect(deSplash.CARD.INTRO).toContain('PR #492');
        expect(deSplash.CARD.INTRO).toContain('Content-Listen');
        expect(deSplash.CARD.INTRO).toContain('Element-Picker');
        expect(deSplash.CARD.INTRO).toContain('Scriptlets 2.0');
        expect(deSplash.CARD.INTRO).toContain('Statusfilter');
        expect(deSplash.CARD.INTRO).toContain('Dark Mode');
        expect(deSplash.CARD.INTRO).toContain('GitHub-CORS-Fix');
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain('Go 1.27.5');
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain('CoreDNS 1.15.0');
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain('Squid 7.8');
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain('FTP-Deny');
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain('Unbound 1.26.3');
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain('Tor 0.4.9.18');
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain('OpenSSH 10.6p2');
        expect(deSplash.CARD.HIGHLIGHTS.LI_1).toContain('Bookworm-Backports');
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain('PR #492');
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain('Content-Listen');
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain('Element-Picker');
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain('Scriptlets 2.0');
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain('uBlock-Scriptlets');
        expect(deSplash.CARD.HIGHLIGHTS.LI_2).toContain('Element-Hiding-Regel');
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain('Personal Device Firewall');
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain('Dark Mode');
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain('GitHub-CORS-Fix');
        expect(deSplash.CARD.HIGHLIGHTS.LI_3).toContain('github.githubassets.com');
        expect(enSplash.TOOLBAR.TITLE).toBe('eBlockerOS Release 4.6.0');
        expect(enSplash.MENU_LABEL).toBe('New in eBlockerOS 4.6.0');
        expect(deSplash.TOOLBAR.TITLE).toBe('Neues eBlockerOS Release 4.6.0');
        expect(deSplash.MENU_LABEL).toBe('Neu in eBlockerOS 4.6.0');
        const enMessages = (sharedEn as any).SHARED.MESSAGES;
        const deMessages = (sharedDe as any).SHARED.MESSAGES;
        for (const messages of [enMessages, deMessages]) {
            for (const key of ['MESSAGE_RELEASE_NOTES_CONTENT', 'MESSAGE_PATCH_RELEASE_NOTES_CONTENT']) {
                expect(messages[key]).toContain('4.6.0');
                expect(messages[key]).toContain('Go 1.27.5/CoreDNS 1.15.0');
                expect(messages[key]).toContain('Squid 7.8');
                expect(messages[key]).toContain('FTP');
                expect(messages[key]).toContain('Unbound 1.26.3');
                expect(messages[key]).toContain('Tor 0.4.9.18');
                expect(messages[key]).toContain('OpenSSH 10.6p2');
                expect(messages[key]).toContain('PR #492');
                expect(messages[key]).toContain('Scriptlets 2.0');
                expect(messages[key]).toContain('4.5.2');
            }
            expect(messages.MESSAGE_RELEASE_NOTES_URL).toBe(releaseUrl);
            expect(messages.MESSAGE_PATCH_RELEASE_NOTES_URL).toBe(releaseUrl);
        }
        for (const key of ['MESSAGE_RELEASE_NOTES_CONTENT', 'MESSAGE_PATCH_RELEASE_NOTES_CONTENT']) {
            expect(enMessages[key]).toContain('content lists');
            expect(enMessages[key]).toContain('element picker');
            expect(enMessages[key]).toContain('status filter');
            expect(enMessages[key]).toContain('dark mode');
            expect(enMessages[key]).toContain('GitHub CORS fix');
            expect(deMessages[key]).toContain('Content-Listen');
            expect(deMessages[key]).toContain('Element-Picker');
            expect(deMessages[key]).toContain('Statusfilter');
            expect(deMessages[key]).toContain('Dark Mode');
            expect(deMessages[key]).toContain('GitHub-CORS-Fix');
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
