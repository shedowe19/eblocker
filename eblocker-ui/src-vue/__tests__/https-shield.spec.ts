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
 * distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import SettingsApp from '../settings/App.vue';
import { AdminApiClient } from '../settings/services/AdminApi';
import {
    HTTPS_SHIELD_CONTENT_BLOCKER_PATH,
    HTTPS_SHIELD_DOWNLOAD_PROTECTION_PATH,
    HTTPS_SHIELD_MEDIA_ADBLOCK_PATH,
    HTTPS_SHIELD_VIRUSTOTAL_KEY_PATH,
    HttpsShieldService,
    normalizeHttpsShieldMode,
    normalizeVirusTotalKeyStatus
} from '../settings/services/httpsShield';
import { createMockFetch, setLocation, setWindowWidth, type MockRequest } from './helpers';
import { makeSettingsMock, makeSettingsRoutes, settleSettings, type SettingsRouteOptions } from './settings-helpers';

function makeLogger() {
    return {
        debug: vi.fn(),
        info: vi.fn(),
        warn: vi.fn(),
        error: vi.fn()
    };
}

describe('Settings Vue app - HTTPS shield page', () => {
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
        vi.useRealTimers();
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
        localStorage.clear();
        sessionStorage.clear();
        setLocation('/settings/');
        setWindowWidth(1024);
        document.body.innerHTML = '';
    });

    async function start(options: SettingsRouteOptions = {}, extraRoutes: Record<string, any> = {}) {
        setLocation('/settings/#!/https/shield');
        const mock = makeSettingsMock({
            ...options,
            extraRoutes: {
                ...makeSettingsRoutes(options),
                ...extraRoutes
            }
        });
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp);
        await settleSettings();
        return mock;
    }

    function radioValues(): string[] {
        return wrapper!.findAll('.settings-https-shield input[name="httpsShieldContentBlockerMode"]')
            .map((input) => input.attributes('value') || '');
    }

    function checkedRadioValue(): string | undefined {
        const checked = wrapper!.findAll('.settings-https-shield input[name="httpsShieldContentBlockerMode"]')
            .find((input) => (input.element as HTMLInputElement).checked);
        return checked ? checked.attributes('value') : undefined;
    }

    function downloadRadioValues(): string[] {
        return wrapper!.findAll('.settings-https-shield input[name="httpsShieldDownloadProtectionMode"]')
            .map((input) => input.attributes('value') || '');
    }

    function checkedDownloadRadioValue(): string | undefined {
        const checked = wrapper!.findAll('.settings-https-shield input[name="httpsShieldDownloadProtectionMode"]')
            .find((input) => (input.element as HTMLInputElement).checked);
        return checked ? checked.attributes('value') : undefined;
    }

    it('loads and displays the saved mode, explanations and existing-feature note', async () => {
        const mock = await start({}, {
            'GET /api/adminconsole/https-shield/content-blocker': { body: { mode: 'STANDARD' } }
        });

        const page = wrapper!.find('.settings-https-shield');
        expect(page.exists()).toBe(true);
        expect(radioValues()).toEqual(['OFF', 'STANDARD', 'STRICT']);
        expect(checkedRadioValue()).toBe('STANDARD');
        const text = page.text();
        expect(text).toContain('HTTPS Shield');
        expect(text).toContain('Third-party content and fingerprinting protection');
        expect(text).toContain('Standard blocks third-party scripts and removes fingerprinting headers');
        expect(text).toContain('Strict additionally blocks third-party iframes and XHR/fetch requests and removes third-party cookies');
        expect(text).toContain('Blocking third-party resources can break websites or apps');
        expect(text).toContain('HTTP referrer removal, Do-Not-Track, tracking parameter removal');
        expect(text).toContain('HTTPS support is enabled and the eBlocker certificate is installed');
        expect(page.find('.settings-warning-banner').exists()).toBe(false);
        expect(mock.count('GET', HTTPS_SHIELD_CONTENT_BLOCKER_PATH)).toBe(1);
    });

    it('saves the selected mode via the API and keeps the selection', async () => {
        const mock = await start();

        expect(checkedRadioValue()).toBe('OFF');
        const strictRadio = wrapper!.find('.settings-https-shield input[name="httpsShieldContentBlockerMode"][value="STRICT"]');
        await strictRadio.setValue(true);
        await settleSettings();

        const puts = mock.find('PUT', HTTPS_SHIELD_CONTENT_BLOCKER_PATH);
        expect(puts).toHaveLength(1);
        expect(puts[0].body).toEqual({ mode: 'STRICT' });
        expect(checkedRadioValue()).toBe('STRICT');

        const offRadio = wrapper!.find('.settings-https-shield input[name="httpsShieldContentBlockerMode"][value="OFF"]');
        await offRadio.setValue(true);
        await settleSettings();

        const allPuts = mock.find('PUT', HTTPS_SHIELD_CONTENT_BLOCKER_PATH);
        expect(allPuts).toHaveLength(2);
        expect(allPuts[1].body).toEqual({ mode: 'OFF' });
        expect(checkedRadioValue()).toBe('OFF');
    });

    it('reverts the selection when saving fails', async () => {
        vi.spyOn(console, 'error').mockImplementation(() => undefined);
        const base = makeSettingsRoutes();
        delete base['PUT /api/adminconsole/https-shield/content-blocker'];
        setLocation('/settings/#!/https/shield');
        const mock = createMockFetch({
            ...base,
            'PUT /api/adminconsole/https-shield/content-blocker': { status: 500, body: 'failed' }
        }, (request) => {
            if (request.url.endsWith(HTTPS_SHIELD_CONTENT_BLOCKER_PATH)) {
                return { body: { mode: 'OFF' } };
            }
            return { body: {} };
        });
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp);
        await settleSettings();

        expect(checkedRadioValue()).toBe('OFF');
        await wrapper!.find('.settings-https-shield input[name="httpsShieldContentBlockerMode"][value="STANDARD"]').setValue(true);
        await settleSettings();

        expect(mock.find('PUT', HTTPS_SHIELD_CONTENT_BLOCKER_PATH)).toHaveLength(1);
        expect(checkedRadioValue()).toBe('OFF');
    });

    it('shows a warning when global HTTPS support is disabled and German texts when locale is German', async () => {
        await start({ localeLanguage: 'de' }, {
            'GET /api/adminconsole/ssl/status': { body: false },
            'GET /api/adminconsole/https-shield/content-blocker': { body: { mode: 'STRICT' } }
        });

        const page = wrapper!.find('.settings-https-shield');
        expect(checkedRadioValue()).toBe('STRICT');
        expect(page.find('.settings-warning-banner').exists()).toBe(true);
        expect(page.find('.settings-warning-banner').text()).toContain('Die HTTPS-Unterstützung ist derzeit deaktiviert');
        const text = page.text();
        expect(text).toContain('HTTPS-Schutz');
        expect(text).toContain('Drittanbieter-Inhalte und Fingerprinting-Schutz');
        expect(text).toContain('Bestehende eBlocker-Schutzfunktionen');
        expect(text).toContain('HTTP-Referrers, Do-Not-Track');
        expect(text).toContain('eBlocker-Zertifikat');
        expect(text).toContain('Das Blockieren von Drittanbieter-Ressourcen kann Websites oder Apps beeinträchtigen');
        expect(text).toContain('YouTube/Twitch- & Same-Domain-Werbeblocker (experimentell)');
        expect(text).toContain('EasyList/EasyPrivacy');
        expect(text).toContain('Experimenteller YouTube-/Twitch-Werbeblocker');
        expect(text).toContain('HTTPS-Download- und Inhalts-Schutz');
        expect(text).toContain('EICAR-Testmuster');
        expect(text).toContain('domänenfremde HTML-Passwortformulare');
        expect(text).toContain('HTTPS-Unterstützung und eBlocker-Zertifikat');
        expect(text).toContain('VirusTotal-API-Key');
        expect(text).toContain('Nicht konfiguriert');
        expect(wrapper!.findAll('.settings-tab').map((tab) => tab.text())).toContain('HTTPS-Schutz');
    });

    it('loads and saves the experimental media adblock toggle with experimental, HTTPS and filter-list notes', async () => {
        const mock = await start({}, {
            'GET /api/adminconsole/https-shield/media-adblock': { body: { enabled: true } }
        });

        const card = wrapper!.find('.settings-https-shield-media-adblock');
        expect(card.exists()).toBe(true);
        const checkbox = card.find('input[type="checkbox"]');
        expect((checkbox.element as HTMLInputElement).checked).toBe(true);
        const text = card.text();
        expect(text).toContain('YouTube/Twitch & same-domain ad blocking (experimental)');
        expect(text).toContain('Best-effort blocking of known YouTube/Twitch ad and telemetry endpoints');
        expect(text).toContain('Does not replace the existing filter lists');
        expect(text).toContain('EasyList/EasyPrivacy, Cookie/uBO/AdGuard lists');
        expect(text).toContain('requires HTTPS support and the eBlocker certificate');
        expect(text).toContain('May cause playback errors or broken apps/websites');
        expect(text).toContain('Experimental YouTube/Twitch ad blocking enabled');
        expect(mock.count('GET', HTTPS_SHIELD_MEDIA_ADBLOCK_PATH)).toBe(1);

        await checkbox.setValue(false);
        await settleSettings();

        const puts = mock.find('PUT', HTTPS_SHIELD_MEDIA_ADBLOCK_PATH);
        expect(puts).toHaveLength(1);
        expect(puts[0].body).toEqual({ enabled: false });
        expect((card.find('input[type="checkbox"]').element as HTMLInputElement).checked).toBe(false);
        expect(card.text()).toContain('Experimental YouTube/Twitch ad blocking disabled');

        await card.find('input[type="checkbox"]').setValue(true);
        await settleSettings();

        const allPuts = mock.find('PUT', HTTPS_SHIELD_MEDIA_ADBLOCK_PATH);
        expect(allPuts).toHaveLength(2);
        expect(allPuts[1].body).toEqual({ enabled: true });
        expect((card.find('input[type="checkbox"]').element as HTMLInputElement).checked).toBe(true);
    });

    it('reverts the media adblock toggle when saving fails', async () => {
        const base = makeSettingsRoutes();
        setLocation('/settings/#!/https/shield');
        const mock = createMockFetch({
            ...base,
            'PUT /api/adminconsole/https-shield/media-adblock': { status: 500, body: 'failed' }
        }, (request) => {
            if (request.url.endsWith(HTTPS_SHIELD_MEDIA_ADBLOCK_PATH)) {
                return { body: { enabled: false } };
            }
            return { body: {} };
        });
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp);
        await settleSettings();

        const checkbox = wrapper!.find('.settings-https-shield-media-adblock input[type="checkbox"]');
        expect((checkbox.element as HTMLInputElement).checked).toBe(false);
        await checkbox.setValue(true);
        await settleSettings();

        expect(mock.find('PUT', HTTPS_SHIELD_MEDIA_ADBLOCK_PATH)).toHaveLength(1);
        expect((wrapper!.find('.settings-https-shield-media-adblock input[type="checkbox"]').element as HTMLInputElement).checked).toBe(false);
    });

    it('loads and saves the download protection mode with explanations and warnings', async () => {
        const mock = await start({}, {
            'GET /api/adminconsole/https-shield/download-protection': { body: { mode: 'STANDARD' } }
        });

        const card = wrapper!.find('.settings-https-shield-download-protection');
        expect(card.exists()).toBe(true);
        expect(downloadRadioValues()).toEqual(['OFF', 'STANDARD', 'STRICT']);
        expect(checkedDownloadRadioValue()).toBe('STANDARD');
        const text = card.text();
        expect(text).toContain('HTTPS download and content protection');
        expect(text).toContain('EICAR test pattern');
        expect(text).toContain('PE/ELF/Mach-O executables disguised as documents/images/archives');
        expect(text).toContain('Optional ClamAV is used if configured/available');
        expect(text).toContain('cross-domain HTML password forms (phishing)');
        expect(text).toContain('false positives and break legitimate downloads or login/SSO flows');
        expect(text).toContain('Requires HTTPS support and the eBlocker certificate');
        expect(text).toContain('scan size limit');
        expect(mock.count('GET', HTTPS_SHIELD_DOWNLOAD_PROTECTION_PATH)).toBe(1);

        await wrapper!.find('.settings-https-shield input[name="httpsShieldDownloadProtectionMode"][value="STRICT"]')
            .setValue(true);
        await settleSettings();

        const puts = mock.find('PUT', HTTPS_SHIELD_DOWNLOAD_PROTECTION_PATH);
        expect(puts).toHaveLength(1);
        expect(puts[0].body).toEqual({ mode: 'STRICT' });
        expect(checkedDownloadRadioValue()).toBe('STRICT');

        await wrapper!.find('.settings-https-shield input[name="httpsShieldDownloadProtectionMode"][value="OFF"]')
            .setValue(true);
        await settleSettings();

        const allPuts = mock.find('PUT', HTTPS_SHIELD_DOWNLOAD_PROTECTION_PATH);
        expect(allPuts).toHaveLength(2);
        expect(allPuts[1].body).toEqual({ mode: 'OFF' });
        expect(checkedDownloadRadioValue()).toBe('OFF');
        expect(card.text()).toContain('Strict additionally blocks risky executable, installer and script downloads');
    });

    it('reverts the download protection selection when saving fails', async () => {
        const base = makeSettingsRoutes();
        setLocation('/settings/#!/https/shield');
        const mock = createMockFetch({
            ...base,
            'PUT /api/adminconsole/https-shield/download-protection': { status: 500, body: 'failed' }
        }, (request) => {
            if (request.url.endsWith(HTTPS_SHIELD_DOWNLOAD_PROTECTION_PATH)) {
                return { body: { mode: 'OFF' } };
            }
            return { body: {} };
        });
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp);
        await settleSettings();

        expect(checkedDownloadRadioValue()).toBe('OFF');
        await wrapper!.find('.settings-https-shield input[name="httpsShieldDownloadProtectionMode"][value="STANDARD"]')
            .setValue(true);
        await settleSettings();

        expect(mock.find('PUT', HTTPS_SHIELD_DOWNLOAD_PROTECTION_PATH)).toHaveLength(1);
        expect(checkedDownloadRadioValue()).toBe('OFF');
    });

    it('shows VirusTotal key status and source without prefilling or displaying any key', async () => {
        const mock = await start({}, {
            'GET /api/adminconsole/https-shield/virustotal-key': {
                body: { configured: true, source: 'KEY_FILE', apiKey: 'backend-must-not-leak-123456' }
            }
        });

        const card = wrapper!.find('.settings-https-shield-virustotal-key');
        expect(card.exists()).toBe(true);
        expect(card.find('input').attributes('type')).toBe('password');
        expect((card.find('input').element as HTMLInputElement).value).toBe('');
        expect(card.find('input').attributes('placeholder')).toBe('Enter API key (never shown)');
        expect(card.text()).toContain('VirusTotal API key');
        expect(card.text()).toContain('Configured (source: Key file)');
        expect(card.text()).toContain('Only hashes are sent; files are never uploaded');
        expect(card.find('button[type="button"]').exists()).toBe(false);
        expect(card.html()).not.toContain('backend-must-not-leak-123456');
        expect(card.text()).not.toContain('backend-must-not-leak-123456');
        expect(mock.count('GET', HTTPS_SHIELD_VIRUSTOTAL_KEY_PATH)).toBe(1);
    });

    it('shows a VirusTotal key load error and retries successfully', async () => {
        const base = makeSettingsRoutes();
        let calls = 0;
        const mock = createMockFetch({
            ...base,
            'GET /api/adminconsole/https-shield/virustotal-key': () => {
                calls += 1;
                return calls === 1
                    ? { status: 500, body: 'failed' }
                    : { body: { configured: true, source: 'UI' } };
            }
        }, (request) => {
            if (request.url.endsWith(HTTPS_SHIELD_VIRUSTOTAL_KEY_PATH)) {
                return { body: { configured: false, source: 'NONE' } };
            }
            return { body: {} };
        });
        vi.stubGlobal('fetch', mock.fetchFn);
        setLocation('/settings/#!/https/shield');
        wrapper = mount(SettingsApp);
        await settleSettings();

        const card = wrapper!.find('.settings-https-shield-virustotal-key');
        expect(card.text()).toContain('Could not load VirusTotal API key status.');
        const retryButton = card.find('button[type="button"]');
        expect(retryButton.exists()).toBe(true);
        expect(retryButton.text()).toBe('Try again');
        expect(calls).toBe(1);

        await retryButton.trigger('click');
        await settleSettings();

        expect(calls).toBe(2);
        expect(card.text()).toContain('Configured (source: Admin console)');
        expect(card.text()).toContain('Remove saved key');
    });

    it('validates the VirusTotal key on the client before sending it', async () => {
        const mock = await start();
        const card = wrapper!.find('.settings-https-shield-virustotal-key');
        const input = card.find('input');
        const form = card.find('form');

        await form.trigger('submit');
        await settleSettings();
        expect(card.text()).toContain('Please enter a VirusTotal API key.');
        expect(input.attributes('aria-invalid')).toBe('true');
        expect(input.attributes('aria-describedby')).toContain('https-shield-virustotal-api-key-error');

        await input.setValue('short-key');
        await form.trigger('submit');
        await settleSettings();
        expect(card.text()).toContain('too short (minimum 16 characters)');

        await input.setValue('synthetic key with spaces 123');
        await form.trigger('submit');
        await settleSettings();
        expect(card.text()).toContain('contains invalid characters');

        await input.setValue('a'.repeat(129));
        await form.trigger('submit');
        await settleSettings();
        expect(card.text()).toContain('too long (maximum 128 characters)');
        expect(mock.count('PUT', HTTPS_SHIELD_VIRUSTOTAL_KEY_PATH)).toBe(0);
    });

    it('saves the trimmed VirusTotal key, clears the password field and hides the key after reload', async () => {
        const storedKey = 'synthetic-ui-vt-key-123456';
        const mock = await start({}, {
            'GET /api/adminconsole/https-shield/virustotal-key': { body: { configured: false, source: 'NONE' } },
            'PUT /api/adminconsole/https-shield/virustotal-key': (request: MockRequest) => ({
                body: {
                    configured: true,
                    source: 'UI',
                    apiKey: (request.body as Record<string, unknown>).apiKey
                }
            })
        });
        const card = wrapper!.find('.settings-https-shield-virustotal-key');
        const input = card.find('input');

        await input.setValue('  ' + storedKey + '  ');
        await card.find('form').trigger('submit');
        await settleSettings();

        const puts = mock.find('PUT', HTTPS_SHIELD_VIRUSTOTAL_KEY_PATH);
        expect(puts).toHaveLength(1);
        expect(puts[0].body).toEqual({ apiKey: storedKey });
        expect((input.element as HTMLInputElement).value).toBe('');
        expect(card.text()).toContain('Configured (source: Admin console)');
        expect(card.text()).toContain('VirusTotal API key saved.');
        expect(card.text()).toContain('Remove saved key');
        expect(card.html()).not.toContain(storedKey);
        expect(card.text()).not.toContain(storedKey);
        expect(wrapper!.html()).not.toContain(storedKey);

        wrapper!.unmount();
        wrapper = undefined;
        await start({}, {
            'GET /api/adminconsole/https-shield/virustotal-key': { body: { configured: true, source: 'UI' } }
        });

        const reloaded = wrapper!.find('.settings-https-shield-virustotal-key');
        expect((reloaded.find('input').element as HTMLInputElement).value).toBe('');
        expect(reloaded.text()).toContain('Configured (source: Admin console)');
        expect(reloaded.html()).not.toContain(storedKey);
    });

    it('asks for confirmation and removes the saved UI key, showing the fallback source afterwards', async () => {
        const mock = await start({}, {
            'GET /api/adminconsole/https-shield/virustotal-key': { body: { configured: true, source: 'UI' } },
            'DELETE /api/adminconsole/https-shield/virustotal-key': {
                body: { configured: true, source: 'SYSTEM_PROPERTY' }
            }
        });
        const card = wrapper!.find('.settings-https-shield-virustotal-key');
        const removeButton = card.find('button[type="button"]');
        expect(removeButton.exists()).toBe(true);

        await removeButton.trigger('click');
        await settleSettings();
        expect(wrapper!.find('.settings-confirm-dialog').exists()).toBe(true);
        expect(wrapper!.find('.settings-confirm-dialog').text()).toContain('Remove VirusTotal API key?');
        expect(wrapper!.find('.settings-confirm-dialog').text()).toContain('fallback key');

        await wrapper!.find('.settings-confirm-dialog .eb-button-secondary').trigger('click');
        await settleSettings();
        expect(mock.count('DELETE', HTTPS_SHIELD_VIRUSTOTAL_KEY_PATH)).toBe(0);
        expect(card.text()).toContain('Configured (source: Admin console)');

        await card.find('button[type="button"]').trigger('click');
        await settleSettings();
        await wrapper!.find('.settings-confirm-dialog form').trigger('submit');
        await settleSettings();

        expect(mock.count('DELETE', HTTPS_SHIELD_VIRUSTOTAL_KEY_PATH)).toBe(1);
        expect(card.text()).toContain('Configured (source: System property)');
        expect(card.text()).toContain('VirusTotal API key removed.');
        expect(card.find('button[type="button"]').exists()).toBe(false);
    });

    it('shows save and remove errors without leaving inconsistent UI state', async () => {
        const storedKey = 'synthetic-failing-vt-key-123456';
        const mock = await start({}, {
            'GET /api/adminconsole/https-shield/virustotal-key': { body: { configured: true, source: 'UI' } },
            'PUT /api/adminconsole/https-shield/virustotal-key': { status: 400, body: 'invalid' },
            'DELETE /api/adminconsole/https-shield/virustotal-key': { status: 500, body: 'failed' }
        });
        const card = wrapper!.find('.settings-https-shield-virustotal-key');
        await card.find('input').setValue(storedKey);
        await card.find('form').trigger('submit');
        await settleSettings();

        expect(mock.count('PUT', HTTPS_SHIELD_VIRUSTOTAL_KEY_PATH)).toBe(1);
        expect(card.text()).toContain('Could not save the VirusTotal API key.');
        expect(card.text()).toContain('Configured (source: Admin console)');

        await card.find('button[type="button"]').trigger('click');
        await settleSettings();
        await wrapper!.find('.settings-confirm-dialog form').trigger('submit');
        await settleSettings();

        expect(mock.count('DELETE', HTTPS_SHIELD_VIRUSTOTAL_KEY_PATH)).toBe(1);
        expect(card.text()).toContain('Could not remove the VirusTotal API key.');
        expect(card.text()).toContain('Configured (source: Admin console)');
        expect(card.find('button[type="button"]').exists()).toBe(true);
    });

    it('normalizes service responses and sends the mode in the documented shape', async () => {
        expect(normalizeHttpsShieldMode('standard')).toBe('STANDARD');
        expect(normalizeHttpsShieldMode('invalid')).toBe('OFF');
        expect(normalizeHttpsShieldMode(undefined)).toBe('OFF');
        expect(normalizeVirusTotalKeyStatus({ configured: true, source: 'key_file', apiKey: 'ignored-secret' }))
            .toEqual({ configured: true, source: 'KEY_FILE' });
        expect(normalizeVirusTotalKeyStatus({ configured: true, source: 'unknown' }))
            .toEqual({ configured: true, source: 'NONE' });
        expect(normalizeVirusTotalKeyStatus({ configured: false, source: 'UI' }))
            .toEqual({ configured: false, source: 'NONE' });
        expect(normalizeVirusTotalKeyStatus(undefined)).toEqual({ configured: false, source: 'NONE' });

        const logger = makeLogger();
        const mock = createMockFetch({
            'GET /api/adminconsole/https-shield/content-blocker': { body: { mode: 'STANDARD' } },
            'PUT /api/adminconsole/https-shield/content-blocker': (request) => ({ body: request.body }),
            'GET /api/adminconsole/https-shield/media-adblock': { body: { enabled: true } },
            'PUT /api/adminconsole/https-shield/media-adblock': (request) => ({ body: request.body }),
            'GET /api/adminconsole/https-shield/download-protection': { body: { mode: 'STRICT' } },
            'PUT /api/adminconsole/https-shield/download-protection': (request) => ({ body: request.body }),
            'GET /api/adminconsole/https-shield/virustotal-key': {
                body: { configured: true, source: 'UI', apiKey: 'must-not-be-returned' }
            },
            'PUT /api/adminconsole/https-shield/virustotal-key': (request) => ({
                body: { configured: true, source: 'UI', apiKey: (request.body as Record<string, unknown>).apiKey }
            }),
            'DELETE /api/adminconsole/https-shield/virustotal-key': {
                body: { configured: false, source: 'NONE' }
            }
        });
        const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
        const service = new HttpsShieldService(api, logger);

        expect(await service.getContentBlockerMode()).toBe('STANDARD');
        expect(await service.setContentBlockerMode('STRICT')).toBe('STRICT');
        expect(mock.find('PUT', HTTPS_SHIELD_CONTENT_BLOCKER_PATH)[0].body).toEqual({ mode: 'STRICT' });
        expect(await service.getMediaAdblockEnabled()).toBe(true);
        expect(await service.setMediaAdblockEnabled(false)).toBe(false);
        expect(mock.find('PUT', HTTPS_SHIELD_MEDIA_ADBLOCK_PATH)[0].body).toEqual({ enabled: false });
        expect(await service.getDownloadProtectionMode()).toBe('STRICT');
        expect(await service.setDownloadProtectionMode('STANDARD')).toBe('STANDARD');
        expect(mock.find('PUT', HTTPS_SHIELD_DOWNLOAD_PROTECTION_PATH)[0].body).toEqual({ mode: 'STANDARD' });

        const keyStatus = await service.getVirusTotalKeyStatus();
        expect(keyStatus).toEqual({ configured: true, source: 'UI' });
        expect(Object.keys(keyStatus)).toEqual(['configured', 'source']);
        expect(JSON.stringify(keyStatus)).not.toContain('must-not-be-returned');
        const savedStatus = await service.setVirusTotalKey('synthetic-service-vt-key-123456');
        expect(savedStatus).toEqual({ configured: true, source: 'UI' });
        expect(JSON.stringify(savedStatus)).not.toContain('synthetic-service-vt-key-123456');
        expect(mock.find('PUT', HTTPS_SHIELD_VIRUSTOTAL_KEY_PATH)[0].body)
            .toEqual({ apiKey: 'synthetic-service-vt-key-123456' });
        expect(await service.deleteVirusTotalKey()).toEqual({ configured: false, source: 'NONE' });
        expect(mock.count('DELETE', HTTPS_SHIELD_VIRUSTOTAL_KEY_PATH)).toBe(1);

        const failingMock = createMockFetch({}, { status: 500, body: 'failed' });
        const failingService = new HttpsShieldService(new AdminApiClient(() => 'jwt', failingMock.fetchFn), logger);
        await expect(failingService.getContentBlockerMode()).rejects.toBeInstanceOf(Error);
        await expect(failingService.setContentBlockerMode('OFF')).rejects.toBeInstanceOf(Error);
        await expect(failingService.getMediaAdblockEnabled()).rejects.toBeInstanceOf(Error);
        await expect(failingService.setMediaAdblockEnabled(true)).rejects.toBeInstanceOf(Error);
        await expect(failingService.getDownloadProtectionMode()).rejects.toBeInstanceOf(Error);
        await expect(failingService.setDownloadProtectionMode('OFF')).rejects.toBeInstanceOf(Error);
        await expect(failingService.getVirusTotalKeyStatus()).rejects.toBeInstanceOf(Error);
        await expect(failingService.setVirusTotalKey('synthetic-failing-key-123456')).rejects.toBeInstanceOf(Error);
        await expect(failingService.deleteVirusTotalKey()).rejects.toBeInstanceOf(Error);
        expect(logger.error).toHaveBeenCalled();
    });
});
