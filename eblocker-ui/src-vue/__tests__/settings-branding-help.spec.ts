/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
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
import { nextTick } from 'vue';
import SettingsApp from '../settings/App.vue';
import HelpContent from '../settings/components/HelpContent.vue';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { BRANDING } from '../settings/branding';
import { helpCategories, helpTopics } from '../settings/helpTopics';
import { helpContent } from '../settings/helpContent';
import enSettings from '../../src/locale/lang-settings-en.json';
import deSettings from '../../src/locale/lang-settings-de.json';
import { setLocation, setWindowWidth } from './helpers';
import { makeSettingsMock, settleSettings } from './settings-helpers';

function findButtonText(wrapper: { findAll: (selector: string) => any[] }, selector: string, label: string) {
    const button = wrapper.findAll(selector).find((candidate) => candidate.text().trim().includes(label));
    if (!button) {
        throw new Error(`Button not found: ${selector} / ${label}`);
    }
    return button;
}

function hasDonationLink(wrapper: { findAll: (selector: string) => any[] }): boolean {
    return wrapper.findAll('a[href]').some((link) => /donat|spend|spende/i.test(link.attributes('href') || ''));
}

describe('Inline help center', () => {
    let wrapper: VueWrapper | undefined;

    afterEach(() => {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        document.body.innerHTML = '';
    });

    it('ships complete bilingual offline topics without donation calls or external frames', () => {
        expect(helpCategories.length).toBeGreaterThanOrEqual(4);
        expect(helpTopics.length).toBeGreaterThanOrEqual(12);
        for (const topic of helpTopics) {
            for (const language of ['en', 'de'] as const) {
                expect(topic.title[language].trim().length).toBeGreaterThan(0);
                expect(topic.summary[language].trim().length).toBeGreaterThan(0);
                expect(topic.sections[language].length).toBeGreaterThan(0);
                const text = JSON.stringify(topic.sections[language]);
                expect(text).not.toMatch(/donat|spenden|spendenaufruf/i);
                expect(text).not.toContain('<iframe');
                expect(text).not.toContain('eblocker.org/docs');
            }
        }
        const ids = new Set(helpTopics.map((topic) => topic.id));
        helpTopics.forEach((topic) => {
            expect(helpCategories.some((category) => category.id === topic.categoryId)).toBe(true);
            (topic.related || []).forEach((relatedId) => expect(ids.has(relatedId)).toBe(true));
        });
    });

    it('documents backup scope, paths, passwords, USB and restore for v7, v6 and legacy in both languages', () => {
        const backup = helpTopics.find((topic) => topic.id === 'backup')!;
        expect(backup).toBeDefined();
        const expected = {
            en: {
                headings: ['Creating a backup', 'What is included', 'What is not included', 'Backup password, certificates and keys', 'File and USB backup paths', 'Restoring settings', 'Supported backup versions', 'Factory reset'],
                text: ['v7', 'v6', 'v1–v5', '.eblcfg', 'FAT32', 'eblocker-config.eblcfg', 'no separate certificate password', 'restore keys', 'central domain rules', 'local licence entitlement', 'online status', 'saved ip addresses are not applied on restore', 'admin password', 'reboot', 'USB stick', 'AES-256-GCM', 'HMAC-SHA256', 'not fully encrypted', 'plaintext json', 'vpn client configuration (source configuration, parsed options and inline profile contents)', 'older archives that still store the vpn client configuration in plaintext remain readable', 'click "verify"', '"save settings..."', '"save settings to usb flash drive..."']
            },
            de: {
                headings: ['Backup erstellen', 'Was enthalten ist', 'Was nicht enthalten ist', 'Passwort der Sicherungsdatei, Zertifikate und Schlüssel', 'Sicherungswege: Datei und USB-Stick', 'Einstellungen wiederherstellen', 'Unterstützte Sicherungsversionen', 'Werkseinstellungen'],
                text: ['v7', 'v6', 'v1–v5', '.eblcfg', 'FAT32', 'eblocker-config.eblcfg', 'separates zertifikatspasswort', 'schlüssel und geheimnisse', 'zentrale domain-regeln', 'lokale lizenzberechtigung', 'online-status', 'gespeicherten ip-adressen werden bei der wiederherstellung aber nicht übernommen', 'admin-passwort', 'neustart', 'usb-stick', 'aes-256-gcm', 'hmac-sha256', 'nicht vollständig verschlüsselt', 'klartext-json', 'vpn-client-konfiguration (quellkonfiguration, geparste optionen und inline-profildateien)', 'ältere sicherungen, die die vpn-client-konfiguration noch im klartext enthalten, bleiben lesbar', '„prüfen“', '„einstellungen sichern...“', '„einstellungen auf usb-stick sichern...“']
            }
        } as const;
        for (const language of ['en', 'de'] as const) {
            const sections = backup.sections[language];
            expect(sections.map((section) => section.heading)).toEqual(expect.arrayContaining([...expected[language].headings]));
            const text = [
                backup.title[language],
                backup.summary[language],
                ...sections.flatMap((section) => [section.heading, ...(section.paragraphs || []), ...(section.bullets || [])])
            ].join(' ').toLocaleLowerCase(language);
            for (const needle of expected[language].text) {
                expect(text).toContain(needle.toLocaleLowerCase(language));
            }
            const sectionText = (heading: string) => {
                const section = sections.find((item) => item.heading === heading)!;
                return [section.heading, ...(section.paragraphs || []), ...(section.bullets || [])].join(' ').toLocaleLowerCase(language);
            };
            if (language === 'en') {
                const excluded = sectionText('What is not included');
                expect(excluded).not.toContain('online status');
                expect(excluded).not.toContain('ip addresses');
                expect(sectionText('What is included')).toContain('saved ip addresses, online status');
                const restore = sectionText('Restoring settings');
                expect(restore).toContain('click "verify"');
                expect(restore).toContain('saved ip addresses are not applied on restore');
                expect(restore).not.toContain('the stick is unmounted');
                expect(sectionText('Factory reset')).toContain('system > reset');
                expect(sectionText('Backup password, certificates and keys')).toContain('not fully encrypted');
                expect(sectionText('Backup password, certificates and keys')).toContain('vpn client configuration');
                expect(sectionText('Backup password, certificates and keys')).not.toContain('currently stored unencrypted');
            } else {
                const excluded = sectionText('Was nicht enthalten ist');
                expect(excluded).not.toContain('online-status');
                expect(excluded).not.toContain('ip-adressen');
                expect(sectionText('Was enthalten ist')).toContain('gespeicherter ip-adressen, online-status');
                const restore = sectionText('Einstellungen wiederherstellen');
                expect(restore).toContain('„prüfen“');
                expect(restore).toContain('gespeicherten ip-adressen werden bei der wiederherstellung aber nicht übernommen');
                expect(restore).not.toContain('der stick wird ausgehängt');
                expect(sectionText('Werkseinstellungen')).toContain('„system“ > „zurücksetzen“');
                expect(sectionText('Passwort der Sicherungsdatei, Zertifikate und Schlüssel')).toContain('nicht vollständig verschlüsselt');
                expect(sectionText('Passwort der Sicherungsdatei, Zertifikate und Schlüssel')).toContain('vpn-client-konfiguration');
                expect(sectionText('Passwort der Sicherungsdatei, Zertifikate und Schlüssel')).not.toContain('werden derzeit unverschlüsselt');
            }
        }
    });

    it('replaces the legacy backup page help and lists all backup help paragraphs', () => {
        for (const locale of [enSettings as any, deSettings as any]) {
            const overview = locale.HELP_ICON.SYSTEM.BACKUP.OVERVIEW;
            expect(overview.P1).toBeTruthy();
            expect(overview.P2).toBeTruthy();
            expect(overview.P3).toBeTruthy();
            expect(overview.P1).not.toMatch(/vertrauenswürdigen Apps und Websites|personal, trustworthy apps and websites/i);
            expect(overview.P1).not.toMatch(/verschlüsselten Datei|encrypted file/i);
            expect(overview.P1).toMatch(/vollständige eBlocker-Konfiguration|complete eBlocker configuration/);
            expect(overview.P2).toMatch(/Zertifikatspasswort|certificate password/i);
            expect(overview.P2).toMatch(/unverschlüsselt|unencrypted/i);
            expect(overview.P2).toMatch(/VPN-Client-Konfiguration|VPN client configuration/i);
            expect(overview.P3).toMatch(/Format v7|format v7/i);
        }
        expect(helpContent['system/configBackup/help-backup.template.html'].keys).toEqual([
            'HELP_ICON.SYSTEM.BACKUP.OVERVIEW.P1',
            'HELP_ICON.SYSTEM.BACKUP.OVERVIEW.P2',
            'HELP_ICON.SYSTEM.BACKUP.OVERVIEW.P3'
        ]);
    });

    it('opens in English, navigates categories, searches, handles empty results and closes', async () => {
        const i18n = createI18n(settingsMessages, 'en');
        const onClose = vi.fn();
        wrapper = mount(HelpContent, { props: { i18n, onClose }, attachTo: document.body });

        expect(wrapper.get('.settings-help-center').text()).toContain('Help');
        expect(wrapper.get('.help-center-header').text()).toContain(`Built-in help for ${BRANDING.edition}`);
        expect(wrapper.get('.help-center-article h3').text()).toBe('What is eBlockerOS?');
        expect(wrapper.get('.help-center-article').text()).toContain('One protection for all devices');
        expect(wrapper.get('.help-center-sidebar').text()).toContain('All articles are stored locally');

        // Navigate via category topic.
        await findButtonText(wrapper, '.help-center-topic', 'DNS firewall').trigger('click');
        expect(wrapper.get('.help-center-article h3').text()).toBe('DNS firewall');
        expect(wrapper.get('.help-center-article').text()).toContain('Central name resolution');
        expect(wrapper.get('.help-center-topic.is-active').text()).toBe('DNS firewall');

        // Related topic navigation.
        await findButtonText(wrapper, '.help-center-related-topic', 'Ad, tracker and malware blockers').trigger('click');
        expect(wrapper.get('.help-center-article h3').text()).toBe('Ad, tracker and malware blockers');

        // Search and open a result.
        const search = wrapper.get('.help-center-search-input');
        await search.setValue('restore');
        expect(wrapper.get('.help-center-results h3').text()).toBe('1 matching topic');
        expect(wrapper.get('.help-center-result').text()).toContain('Backup and restore');
        await wrapper.get('.help-center-result').trigger('click');
        expect(wrapper.get('.help-center-article h3').text()).toBe('Backup and restore');
        expect(wrapper.get('.help-center-article').text()).toContain('Creating a backup');
        expect((wrapper.get('.help-center-search-input').element as HTMLInputElement).value).toBe('');

        // Empty search result and clearing the query restores the selected topic.
        await search.setValue('definitely-not-in-help');
        expect(wrapper.find('.help-center-result').exists()).toBe(false);
        expect(wrapper.get('.help-center-empty').text()).toContain('No matching topic found');
        await wrapper.get('.help-center-search-clear').trigger('click');
        expect(wrapper.find('.help-center-empty').exists()).toBe(false);
        expect(wrapper.get('.help-center-article h3').text()).toBe('Backup and restore');

        // Title matches are ranked before body-only matches.
        await search.setValue('certificate');
        expect(wrapper.findAll('.help-center-result')[0].text()).toContain('HTTPS protection and certificates');
        await wrapper.get('.help-center-search-clear').trigger('click');

        // Close button emits close.
        await wrapper.get('.help-center-close').trigger('click');
        expect(onClose).toHaveBeenCalledTimes(1);
    });

    it('searches and navigates in German', async () => {
        const i18n = createI18n(settingsMessages, 'de');
        wrapper = mount(HelpContent, { props: { i18n }, attachTo: document.body });

        expect(wrapper.get('.help-center-header').text()).toContain('Hilfe');
        expect(wrapper.get('.help-center-header').text()).toContain(`Integrierte Hilfe für ${BRANDING.edition}`);
        expect(wrapper.get('.help-center-article h3').text()).toBe('Was ist eBlockerOS?');

        await findButtonText(wrapper, '.help-center-topic', 'DNS-Firewall').trigger('click');
        expect(wrapper.get('.help-center-article h3').text()).toBe('DNS-Firewall');
        expect(wrapper.get('.help-center-article').text()).toContain('Zentrale Namensauflösung');

        const search = wrapper.get('.help-center-search-input');
        await search.setValue('Wiederherstellung');
        expect(wrapper.get('.help-center-results h3').text()).toBe('1 passendes Thema');
        expect(wrapper.get('.help-center-result').text()).toContain('Backup und Wiederherstellung');
        await wrapper.get('.help-center-result').trigger('click');
        expect(wrapper.get('.help-center-article h3').text()).toBe('Backup und Wiederherstellung');
        expect(wrapper.get('.help-center-article').text()).toContain('Backup erstellen');
        expect(wrapper.get('.help-center-related').text()).toContain('Verwandte Themen');

        await search.setValue('gibtesnicht');
        expect(wrapper.get('.help-center-empty').text()).toContain('Kein passendes Thema gefunden');
        expect(wrapper.get('.help-center-empty').text()).toContain('Versuche einen anderen Suchbegriff');
    });
});

describe('Settings app branding, About, Legal and toolbar help', () => {
    let wrapper: VueWrapper | undefined;

    beforeEach(() => {
        setWindowWidth(1300);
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
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
        document.body.innerHTML = '';
        setLocation('/settings/');
    });

    async function start(hash: string, language: 'en' | 'de') {
        setLocation('/settings/' + hash);
        const mock = makeSettingsMock({ localeLanguage: language });
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp);
        await settleSettings();
        return mock;
    }

    async function openToolbarHelp(language: 'en' | 'de'): Promise<void> {
        await wrapper!.get('.toolbar-menu-root button[aria-haspopup="menu"]').trigger('click');
        await nextTick();
        const label = language === 'de' ? 'Hilfe' : 'Help';
        const helpItem = wrapper!.findAll('.toolbar-menu-item').find((item) => item.text().trim() === label);
        expect(helpItem).toBeDefined();
        await helpItem!.trigger('click');
        await nextTick();
    }

    it('shows the edition in toolbar and About, opens inline help without window.open and links to Legal', async () => {
        const openSpy = vi.spyOn(window, 'open').mockImplementation(() => null);
        await start('#!/home/about', 'en');

        expect(wrapper!.get('.settings-toolbar .toolbar-edition-badge').text()).toBe(BRANDING.edition);
        expect(wrapper!.get('.settings-logo-large').attributes('alt')).toBe('eBlocker 4 – Shedowe Edition');
        const about = wrapper!.get('.settings-about-view');
        expect(about.text()).toContain('Independent project: Shedowe Edition');
        expect(about.text()).toContain('protection for your entire home network');
        expect(about.text()).toContain('not affiliated with, operated by, or endorsed by eBlocker Open Source GmbH');
        expect(about.findAll('a[href]').some((link) => /donat|spend/i.test(link.attributes('href') || ''))).toBe(false);
        expect(about.text()).not.toMatch(/donate|spenden/i);
        expect(about.find('img[src="/img/about-1.png"]').exists()).toBe(false);
        expect(wrapper!.get('.settings-navlist').text()).not.toMatch(/support eblocker|donate/i);
        expect(wrapper!.find('.settings-navlist img[src*="volunteer_activism"]').exists()).toBe(false);

        await openToolbarHelp('en');
        expect(wrapper!.find('.settings-help-center').exists()).toBe(true);
        expect(wrapper!.get('.settings-help-center').text()).toContain('Built-in help for Shedowe Edition');
        expect(wrapper!.find('.toolbar-menu').exists()).toBe(false);
        expect(openSpy).not.toHaveBeenCalled();

        await findButtonText(wrapper!, '.help-center-topic', 'Tor and VPN anonymization').trigger('click');
        expect(wrapper!.get('.help-center-article h3').text()).toBe('Tor and VPN anonymization');
        await wrapper!.get('.help-center-close').trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-help-center').exists()).toBe(false);

        // About page's help button uses the same inline help.
        await findButtonText(wrapper!, '.settings-about-actions button', 'Open help').trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-help-center').exists()).toBe(true);
        await wrapper!.get('.help-center-close').trigger('click');
        await nextTick();

        // Legal page action navigates in-app.
        await findButtonText(wrapper!, '.settings-about-actions button', 'Legal information').trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/home/legal');
        const legal = wrapper!.get('.settings-legal-view');
        const legalText = legal.text();
        expect(legalText).toContain('Licence, copyright and trademark information for this independent fork.');
        expect(legalText).toContain('Independent fork');
        expect(legalText).toContain('Shedowe Edition is an independent fork of eBlockerOS');
        expect(legalText).toContain('Licence & modification notice');
        expect(legalText).toContain('Notice under EUPL 1.2, Article 5');
        expect(legalText).toContain('23 December 2026');
        expect(legalText).toContain('Copyright (c) 2015-2019 eBlocker GmbH');
        expect(legalText).toContain('Copyright (c) 2020-2026 eBlocker Open Source GmbH');
        expect(legalText).toContain('Hudtwalckertwiete 10');
        expect(legalText).toContain('eBlocker Open Source GmbH');
        expect(legalText).toContain('Original rights holder named in the imprint (not the operator of this edition)');
        expect(legalText).toContain('The brand name „eBlocker“ and the eBlocker icon are licensed trademarks of eBlocker Open Source GmbH');
        expect(legalText).toContain('does not grant permission to use trade names, trademarks or logos');
        expect(legalText).toContain('Shedowe Edition is not an official product of eBlocker Open Source GmbH');
        expect(hasDonationLink(legal)).toBe(false);
        expect(legalText).not.toMatch(/donate|spenden/i);
        expect(openSpy).not.toHaveBeenCalled();
        wrapper!.unmount();
        wrapper = undefined;
    });

    it('renders German About, Legal and inline help, and keeps the app on the inline help view', async () => {
        const openSpy = vi.spyOn(window, 'open').mockImplementation(() => null);
        await start('#!/home/about', 'de');

        const about = wrapper!.get('.settings-about-view');
        expect(wrapper!.get('.settings-toolbar .toolbar-edition-badge').text()).toBe(BRANDING.edition);
        expect(about.text()).toContain('Unabhängiges Projekt: Shedowe Edition');
        expect(about.text()).toContain('Schutz für dein gesamtes Heimnetz');
        expect(about.text()).toContain('Was eBlockerOS kann');
        expect(about.text()).toContain('Jugendschutz');
        expect(about.text()).toContain('keiner Verbindung zur eBlocker Open Source GmbH');
        expect(about.text()).not.toMatch(/spenden|donate/i);
        expect(hasDonationLink(about)).toBe(false);

        await openToolbarHelp('de');
        expect(wrapper!.find('.settings-help-center').exists()).toBe(true);
        expect(wrapper!.get('.help-center-header').text()).toContain('Hilfe');
        expect(wrapper!.get('.help-center-header').text()).toContain('Integrierte Hilfe für Shedowe Edition');
        expect(openSpy).not.toHaveBeenCalled();

        const search = wrapper!.get('.help-center-search-input');
        await search.setValue('Wiederherstellung');
        expect(wrapper!.get('.help-center-result').text()).toContain('Backup und Wiederherstellung');
        await wrapper!.get('.help-center-result').trigger('click');
        expect(wrapper!.get('.help-center-article h3').text()).toBe('Backup und Wiederherstellung');
        await wrapper!.get('.help-center-close').trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-help-center').exists()).toBe(false);

        await findButtonText(wrapper!, '.settings-about-actions button', 'Rechtliche Hinweise').trigger('click');
        await settleSettings();
        const legal = wrapper!.get('.settings-legal-view');
        const legalText = legal.text();
        expect(legalText).toContain('Lizenz-, Copyright- und Markenhinweise für diesen unabhängigen Fork.');
        expect(legalText).toContain('Unabhängiger Fork');
        expect(legalText).toContain('Shedowe Edition ist ein unabhängiger Fork von eBlockerOS');
        expect(legalText).toContain('Lizenz & Änderungshinweis');
        expect(legalText).toContain('Hinweis gemäß EUPL 1.2, Artikel 5');
        expect(legalText).toContain('23. Dezember 2026');
        expect(legalText).toContain('Copyright (c) 2015-2019 eBlocker GmbH');
        expect(legalText).toContain('Copyright (c) 2020-2026 eBlocker Open Source GmbH');
        expect(legalText).toContain('Im Impressum genannte ursprüngliche Rechteinhaberin (nicht Betreiberin dieser Edition)');
        expect(legalText).toContain('Der Markenname „eBlocker“ sowie das eBlocker Icon sind lizenzierte Schutzmarken der eBlocker Open Source GmbH');
        expect(legalText).toContain('kein offizielles Produkt der eBlocker Open Source GmbH');
        expect(legalText).not.toMatch(/spenden|donate/i);
        expect(hasDonationLink(legal)).toBe(false);
        expect(openSpy).not.toHaveBeenCalled();
    });

    it('keeps About and Legal free of donation keys and the removed external help URL in both locales', () => {
        for (const locale of [enSettings as any, deSettings as any]) {
            const admin = locale.ADMINCONSOLE;
            expect(JSON.stringify(admin.ABOUT)).not.toMatch(/DONAT|SPEND/i);
            expect(JSON.stringify(admin.LEGAL)).not.toMatch(/DONAT|SPEND/i);
            expect(admin.TOOLBAR.CONTENT.HELP.URL).toBeUndefined();
            expect(admin.HELP_CENTER.TITLE).toBeTruthy();
            expect(admin.BRANDING.EDITION_TITLE).toBeTruthy();
        }
    });
});
