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
import ControlbarApp from '../controlbar/App.vue';
import { PAUSE_HANDOFF_KEY } from '../shared/utils/pause-handoff';
import { createMockFetch, setLocation, setWindowWidth, settle, type MockHandler, type MockResponseSpec } from './helpers';
import { makeControlbarRoutes, type ControlbarRouteOptions } from './controlbar-helpers';

async function flush(times: number = 120): Promise<void> {
    await settle(times);
}

function buttonByLabel(wrapper: VueWrapper, label: string) {
    const button = wrapper.findAll('.controlbar-entry-button').find((candidate) => candidate.text().includes(label));
    if (!button) {
        throw new Error('Button not found: ' + label);
    }
    return button;
}

describe('Controlbar pause flow', () => {
    let wrapper: VueWrapper | undefined;
    let postMessageSpy: ReturnType<typeof vi.spyOn>;
    let openSpy: ReturnType<typeof vi.spyOn>;

    beforeEach(() => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(2026, 11, 18, 12, 0, 0));
        setLocation('/controlbar/#!/ctx-123');
        setWindowWidth(1300);
        vi.stubGlobal('fetch', createMockFetch().fetchFn);
        postMessageSpy = vi.spyOn(window.parent, 'postMessage').mockImplementation(() => undefined);
        openSpy = vi.spyOn(window, 'open').mockImplementation(() => null);
    });

    afterEach(() => {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        vi.useRealTimers();
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
        setLocation('/controlbar/');
        setWindowWidth(1024);
        document.body.innerHTML = '';
        localStorage.clear();
        sessionStorage.clear();
    });

    async function start(options: ControlbarRouteOptions = {}): Promise<ReturnType<typeof createMockFetch>> {
        const mock = createMockFetch(makeControlbarRoutes(options));
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(ControlbarApp);
        await flush();
        return mock;
    }

    it('loads pause flags, shows the confirmation dialog and handles cancel and OK with pause handoff', async () => {
        const mock = await start({
            showPauseDialog: true,
            doNotShowAgain: false,
            pauseStatus: { pausing: 0, pausingAllowed: true }
        });
        expect(mock.count('GET', '/api/device/pauseStatus')).toBe(1);
        expect(mock.count('GET', '/api/device/dialogStatus')).toBe(1);
        expect(mock.count('GET', '/api/device/dialogStatusDoNotShowAgain')).toBe(1);
        const pauseEntry = wrapper!.findAll('.controlbar-entry')
            .find((entry) => entry.find('.controlbar-entry-button').text().includes('Pause'))!;
        expect(pauseEntry.find('.controlbar-tooltip').text()).toBe('Pause eBlocker for this device');
        expect(pauseEntry.find('.controlbar-entry-button img').attributes('src'))
            .toBe('/img/icons/ic_pause_circle_outline.svg');

        // Cancel updates the do-not-show-again flag with current checkbox value
        await buttonByLabel(wrapper!, 'Pause').trigger('click');
        await flush();
        let dialog = wrapper!.get('.pause-confirmation-dialog');
        expect(dialog.text()).toContain('Pause function for this device');
        expect(dialog.text()).toContain('This will pause the eBlocker for this device');
        expect(dialog.text()).toContain('From the dashboard, you can extend or end the pause');
        expect((dialog.get('input[type="checkbox"]').element as HTMLInputElement).checked).toBe(false);
        await dialog.findAll('.controlbar-dialog-actions button')[0].trigger('click');
        await flush();
        expect(wrapper!.find('.pause-confirmation-dialog').exists()).toBe(false);
        expect(mock.find('POST', '/api/device/dialogStatusDoNotShowAgain')[0].body)
            .toEqual({ doNotShowPauseDialogAgain: false });
        expect(postMessageSpy).not.toHaveBeenCalled();
        expect(localStorage.getItem(PAUSE_HANDOFF_KEY)).toBeNull();

        // OK with checkbox checked writes handoff, updates flags, opens dashboard anchor and closes later
        await buttonByLabel(wrapper!, 'Pause').trigger('click');
        await flush();
        dialog = wrapper!.get('.pause-confirmation-dialog');
        await dialog.get('input[type="checkbox"]').setValue(true);
        const link = dialog.get('a.controlbar-link');
        expect(link.attributes('href')).toBe('/dashboard/#!/action/pause');
        expect(link.attributes('target')).toBe('eblocker.dashboard');
        await link.trigger('click');
        await flush();
        expect(wrapper!.find('.pause-confirmation-dialog').exists()).toBe(false);
        const handoff = JSON.parse(localStorage.getItem(PAUSE_HANDOFF_KEY) || '{}');
        expect(handoff.token).toBe('jwt-controlbar');
        expect(handoff.expiresAt).toBe(Date.now() + 60000);
        expect(mock.find('POST', '/api/device/dialogStatusDoNotShowAgain')[1].body)
            .toEqual({ doNotShowPauseDialogAgain: true });
        expect(mock.find('POST', '/api/device/dialogStatus')[0].body)
            .toEqual({ showPauseDialog: false });
        expect(postMessageSpy).not.toHaveBeenCalled();
        await vi.advanceTimersByTimeAsync(1000);
        await flush();
        expect(postMessageSpy).toHaveBeenCalledWith(
            { type: 'close-eblocker-overlay' },
            window.location.origin
        );
    });

    it('opens the pause dashboard through a registered popup and hands the token over via postMessage', async () => {
        const mock = await start({
            showPauseDialog: true,
            doNotShowAgain: false,
            pauseStatus: { pausing: 0, pausingAllowed: true }
        });
        const popup = { postMessage: vi.fn() };
        openSpy.mockReturnValue(popup as unknown as Window);
        await buttonByLabel(wrapper!, 'Pause').trigger('click');
        await flush();
        await wrapper!.get('.pause-confirmation-dialog a.controlbar-link').trigger('click');
        await flush();
        expect(openSpy).toHaveBeenCalledWith('/dashboard/#!/action/pause', 'eblocker.dashboard');
        expect(wrapper!.find('.pause-confirmation-dialog').exists()).toBe(false);

        window.dispatchEvent(new MessageEvent('message', {
            data: { type: 'eblocker-pause-handoff-request', requestId: 'dialog-req' },
            origin: 'https://evil.example',
            source: popup as unknown as MessageEventSource
        }));
        expect(popup.postMessage).not.toHaveBeenCalled();
        window.dispatchEvent(new MessageEvent('message', {
            data: { type: 'eblocker-pause-handoff-request', requestId: 'dialog-req' },
            origin: window.location.origin,
            source: popup as unknown as MessageEventSource
        }));
        expect(popup.postMessage).toHaveBeenCalledWith({
            type: 'eblocker-pause-handoff',
            requestId: 'dialog-req',
            token: 'jwt-controlbar',
            expiresAt: Date.now() + 60000
        }, window.location.origin);
        expect(mock.find('POST', '/api/device/dialogStatus')[0].body).toEqual({ showPauseDialog: true });
    });

    it('opens the dashboard directly when the dialog is disabled or a pause is already active', async () => {
        const mock = await start({
            showPauseDialog: false,
            pauseStatus: { pausing: 0, pausingAllowed: true }
        });
        await buttonByLabel(wrapper!, 'Pause').trigger('click');
        await flush();
        expect(wrapper!.find('.pause-confirmation-dialog').exists()).toBe(false);
        expect(openSpy).toHaveBeenCalledWith('/dashboard/#!/action/pause', 'eblocker.dashboard.paused');
        expect(JSON.parse(localStorage.getItem(PAUSE_HANDOFF_KEY) || '{}').token).toBe('jwt-controlbar');
        expect(mock.count('POST', '/api/device/dialogStatus')).toBe(0);

        wrapper!.unmount();
        wrapper = undefined;
        localStorage.clear();
        openSpy.mockClear();
        await start({
            showPauseDialog: true,
            pauseStatus: { pausing: 2000, pausingAllowed: true }
        });
        await buttonByLabel(wrapper!, 'Pause').trigger('click');
        await flush();
        expect(wrapper!.find('.pause-confirmation-dialog').exists()).toBe(false);
        expect(openSpy).toHaveBeenCalledWith('/dashboard/#!/action/pause', 'eblocker.dashboard.paused');
    });

    it('shows the pause dialog when pause status could not be loaded', async () => {
        await start({
            showPauseDialog: true,
            override: {
                'GET /api/device/pauseStatus': { status: 500, statusText: 'Error', body: 'failed' }
            }
        });
        // Service error is logged; dialog remains available as pauseStatus is undefined
        vi.spyOn(console, 'error').mockImplementation(() => undefined);
        await buttonByLabel(wrapper!, 'Pause').trigger('click');
        await flush();
        expect(wrapper!.find('.pause-confirmation-dialog').exists()).toBe(true);
    });
});

describe('Controlbar messages', () => {
    let wrapper: VueWrapper | undefined;

    beforeEach(() => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(2026, 11, 18, 12, 0, 0));
        setLocation('/controlbar/#!/ctx-123');
        setWindowWidth(1300);
        vi.stubGlobal('fetch', createMockFetch().fetchFn);
        vi.spyOn(window.parent, 'postMessage').mockImplementation(() => undefined);
        vi.spyOn(window, 'open').mockImplementation(() => null);
    });

    afterEach(() => {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        vi.useRealTimers();
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
        setLocation('/controlbar/');
        setWindowWidth(1024);
        document.body.innerHTML = '';
        localStorage.clear();
        sessionStorage.clear();
    });

    async function start(options: ControlbarRouteOptions = {}): Promise<ReturnType<typeof createMockFetch>> {
        const mock = createMockFetch(makeControlbarRoutes(options));
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(ControlbarApp);
        await flush();
        return mock;
    }

    function messagesEntry(): ReturnType<VueWrapper['find']> {
        return wrapper!.findAll('.controlbar-entry')
            .find((entry) => {
                const text = entry.find('.controlbar-entry-button').text();
                return text.includes('Messages') || text.includes('Nachrichten');
            })!;
    }

    it('shows alert warning once, renders the message center and handles action/hide/do-not-show-again', async () => {
        const mock = await start();
        expect(wrapper!.text()).toContain('You have important messages!');
        await vi.advanceTimersByTimeAsync(3000);
        await flush();
        expect(wrapper!.find('.eblocker-notification').exists()).toBe(false);

        const entry = messagesEntry();
        expect(entry.find('.controlbar-entry-button').text()).toContain('Messages');
        expect(entry.find('.controlbar-tooltip').text()).toBe('You have 3 messages');
        expect(entry.find('.controlbar-icon .eblocker-base-badge').text()).toBe('3');
        expect(entry.find('.eblocker-base-badge').classes()).not.toContain('badge-black');

        await entry.find('.controlbar-entry-button').trigger('click');
        await flush();
        const dialog = wrapper!.get('.message-dialog');
        expect(dialog.get('.messages-toolbar-title').text()).toBe('eBlocker Messages: 3');
        const rows = dialog.findAll('.message-row');
        expect(rows).toHaveLength(3);

        // Alert first, newest first inside severity groups
        expect(rows[0].text()).toContain('System Events');
        expect(rows[0].text()).toContain('System events have occurred.');
        expect(rows[0].find('.icon-messages-alert').exists()).toBe(true);
        expect(rows[0].find('.message-date').text()).toBe('Dec 15, 2026');
        await rows[0].trigger('mouseenter');
        expect(rows[0].find('.message-close-button').exists()).toBe(false);

        expect(rows[1].text()).toContain('New update installed: eBlockerOS v4.6.13');
        expect(rows[1].text()).toContain('New in eBlockerOS 4.6.13');
        expect(rows[1].find('.message-content').text()).toBe("New in eBlockerOS 4.6.13: CalimerO76 backlog fixes and features on top of 4.6.12. 1) Firewall/DNS/device-switch fixes: device firewall ignores stale responses after device switch, failed block/passlist saves no longer leak and show inline errors, opposite rules are removed atomically after confirmation, DNS cache flush only locks while in flight and reports request state until confirmed, local DNS record errors no longer leak and duplicate checks trim whitespace, RecordedDomainCounter keeps the last DNS blocked state; backend data quality: transaction recorder keeps device/limits and stops at the size limit, parental-control usage handles DST fall-back and midnight, device cleanup re-checks activity and is idempotent, resolver stats use the true middle value and complete IPv6 addresses, filter stats handle DST/reset/total percentage, local DNS zone cache fixes (PR #65 merge 68139679, PR #67 merge 5b619518). 2) Backup/restore/reset security: factory reset requires a current complete export with mandatory password (full v7 keys/certificate decryption, 11-module completeness, archive digest, unchanged configuration fingerprint) and a short-lived one-time token; network backup restores general network configuration including IPv6 routerAdvertisementsEnabled; registration/local-license export flags and warnings; session invalidation and USB restore completion across re-login; CA downloads return 404; REST-01/02/03 fixes (PR #69 merge c425cc9c). Central domain rules in device details for a device or user list with normalized-domain preview, affected devices, conflicts, protection requirements, atomic apply, undo/restore and precedence over local rules while malware/parental-control are never bypassed; not yet in the configuration backup (PR #72 merge 4bd0e0ca). 3) UI features/fixes: persisted device list columns and CSV/TSV/XLSX export, personal firewall recording tab, partially-blocked explanation, DNS cache info (CoreDNS cachestats), events filter/pagination, IPv6 network section, 25 quick-help answers, table sorting incl. numeric IPv6 and full-cell headers, unique fallback addresses, localized relative times, sticky sidebar, action-specific errors, accessible labels, distinct shutdown/restart titles (PR #70 merge d0fa43ab, PR #74 merge c16376ee). README rewritten for users and developers (PR #73 merge 4401dddc). All 4.6.12 contents retained (boot-time guard PR #62/merge 750bec2c, Developer Mode/license service PR #58/merge 2fbe6af4, license-domain PR #60/merge 3fd859b0) as well as 4.6.11/4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included. No new 4.6.13 VM/RPi images (latest VM 4.6.4, latest RPi 4.6.8; Pi off). Tests: Maven 3247 icapserver (7 skipped) + 86 certificate-validator + baseconfig 0; Vitest 760/760 in 60 files; typecheck and five SPAs PASS; Go license-server 129 PASS lines/go vet; CoreDNS Go tests PASS; CI release-assets 7/7, developer-scripts 35/35, security-hardening 9/9, CoreDNS 4/4, Squid boot-race 8/8, QUIC unit 6/6, helpers 8/8 + 8/8; shellcheck 0 warnings, config-reference 426 keys, markdown links 0 missing. Open follow-ups: central rules not yet in backup, APP-01 VM image window mapping unproven, developer-mode accessibility reachability open, CI timing flake tests/ci/test-squid-boot-race.sh, Debian Bookworm OpenSSL (announced 2026-01-26)/sudo/glibc/polkit, RPi kernel 6.12.25, script_wrapper helper split, F2 backup import includeKeys=true SSL-context rebind and F3 UsersBackupProvider/importDevices side effects, H4 explicit forward proxy 3128, npm 5 moderate dev-chain advisories (npm audit --omit=dev: 0), operator custody of license signing key/rotation secret/admin password hash, and the guard's boot-time limit.");
        expect(rows[1].find('.message-date').text()).toBe('Dec 11, 2026');
        expect(rows[1].find('a').attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.13');
        expect(rows[1].find('a').attributes('href')).not.toContain('v4.6.12');
        expect(rows[1].find('a').attributes('href')).not.toContain('v4.6.11');
        expect(rows[1].find('a').attributes('href')).not.toContain('v4.6.10');
        expect(rows[1].find('a').attributes('target')).toBe('_blank');
        expect(rows[1].find('a').attributes('rel')).toBe('noopener noreferrer');
        const enMsg = rows[1].find('.message-content').text();
        expect(enMsg).toContain("CalimerO76 backlog fixes and features on top of 4.6.12");
        expect(enMsg).toContain("device firewall ignores stale responses after device switch");
        expect(enMsg).toContain("DNS cache flush only locks while in flight");
        expect(enMsg).toContain("RecordedDomainCounter keeps the last DNS blocked state");
        expect(enMsg).toContain("PR #65 merge 68139679, PR #67 merge 5b619518");
        expect(enMsg).toContain("factory reset requires a current complete export with mandatory password");
        expect(enMsg).toContain("routerAdvertisementsEnabled");
        expect(enMsg).toContain("REST-01/02/03 fixes (PR #69 merge c425cc9c)");
        expect(enMsg).toContain("Central domain rules in device details");
        expect(enMsg).toContain("malware/parental-control are never bypassed");
        expect(enMsg).toContain("not yet in the configuration backup (PR #72 merge 4bd0e0ca)");
        expect(enMsg).toContain("personal firewall recording tab");
        expect(enMsg).toContain("partially-blocked explanation");
        expect(enMsg).toContain("DNS cache info (CoreDNS cachestats)");
        expect(enMsg).toContain("25 quick-help answers");
        expect(enMsg).toContain("PR #70 merge d0fa43ab, PR #74 merge c16376ee");
        expect(enMsg).toContain("README rewritten for users and developers (PR #73 merge 4401dddc)");
        expect(enMsg).toContain("All 4.6.12 contents retained");
        expect(enMsg).toContain("No new 4.6.13 VM/RPi images (latest VM 4.6.4, latest RPi 4.6.8; Pi off)");
        expect(enMsg).toContain("Maven 3247 icapserver (7 skipped)");
        expect(enMsg).toContain("Vitest 760/760 in 60 files");
        expect(enMsg).toContain("CI release-assets 7/7");
        expect(enMsg).toContain("Open follow-ups: central rules not yet in backup, APP-01 VM image window mapping unproven, developer-mode accessibility reachability open");
        expect(enMsg).not.toContain('New in eBlockerOS 4.6.12');
        expect(enMsg).not.toContain('New in eBlockerOS 4.6.11');
        expect(enMsg).not.toContain('New in eBlockerOS 4.6.10');
        expect(enMsg).not.toContain('boot-time Developer Mode guard for root and SSH');
        expect(enMsg).not.toContain('No new 4.6.12 VM/RPi images');
        expect(enMsg).not.toContain('security hardening across the local eBlocker services');
        expect(rows[1].find('a button').text()).toBe('More...');
        expect(rows[2].text()).toContain('New update installed: eBlockerOS');
        expect(rows[2].find('.message-date').text()).toBe('Dec 9, 2026');

        // Action button removes the message and updates count and badge
        await rows[1].find('a button').trigger('click');
        await flush();
        expect(mock.find('POST', '/api/messages/action')[0].body).toEqual({ messageId: 42 });
        expect(dialog.get('.messages-toolbar-title').text()).toBe('eBlocker Messages: 2');
        expect(dialog.findAll('.message-row')).toHaveLength(2);
        expect(entry.find('.eblocker-base-badge').text()).toBe('2');

        // Hide non-alert message via hover close button
        const infoRow = dialog.findAll('.message-row')[1];
        expect(infoRow.text()).toContain('Dec 9, 2026');
        await infoRow.trigger('mouseenter');
        const closeButton = infoRow.get('.message-close-button');
        await closeButton.trigger('click');
        await flush();
        expect(mock.find('POST', '/api/messages/hide')[0].body).toEqual({ messageId: 99 });
        expect(dialog.findAll('.message-row')).toHaveLength(1);

        // Do-not-show-again sends the new checkbox state
        // (use first message row checkbox; alert row has none, add a second info message via action? none left, so reopen with direct API test)
        await dialog.get('.message-toolbar-close').trigger('click');
        expect(wrapper!.find('.message-dialog').exists()).toBe(false);

        // Alert action removes final alert -> empty state
        await entry.find('.controlbar-entry-button').trigger('click');
        await flush();
        const dialog2 = wrapper!.get('.message-dialog');
        expect(dialog2.findAll('.message-row')).toHaveLength(1);
        expect(dialog2.findAll('.message-row')[0].text()).toContain('Show events');
        await dialog2.findAll('.message-row')[0].find('button.eb-button-secondary').trigger('click');
        await flush();
        expect(mock.find('POST', '/api/messages/action')[1].body).toEqual({ messageId: 1002 });
        expect(dialog2.text()).toContain('No new messages available.');
        expect(entry.find('.eblocker-base-badge').exists()).toBe(false);
        await dialog2.get('.message-toolbar-close').trigger('click');
        expect(entry.find('.controlbar-tooltip').text()).toBe('You have no messages');
    });

    it('persists do-not-show-again checkbox changes', async () => {
        const mock = await start({
            messages: [
                {
                    id: 7,
                    titleKey: 'MESSAGE_RELEASE_NOTES_TITLE',
                    contentKey: 'MESSAGE_RELEASE_NOTES_CONTENT',
                    actionButtonLabelKey: 'MESSAGE_RELEASE_NOTES_LABEL',
                    actionButtonUrlKey: 'MESSAGE_RELEASE_NOTES_URL',
                    context: { version: '4.6.13' },
                    date: '2026-12-11T09:39:51.667Z',
                    showDoNotShowAgain: true,
                    messageSeverity: 'INFO'
                }
            ]
        });
        expect(messagesEntry().find('.eblocker-base-badge').classes()).toContain('badge-black');
        expect(wrapper!.find('.eblocker-notification').exists()).toBe(false);
        await messagesEntry().find('.controlbar-entry-button').trigger('click');
        await flush();
        const dialog = wrapper!.get('.message-dialog');
        const checkbox = dialog.get('.message-do-not-show input[type="checkbox"]');
        expect((checkbox.element as HTMLInputElement).checked).toBe(false);
        await checkbox.setValue(true);
        await flush();
        expect(mock.find('PUT', '/api/messages/donotshowagain')[0].body).toEqual({
            messageId: 7,
            doNotShowAgain: true
        });
        await checkbox.setValue(false);
        await flush();
        expect(mock.find('PUT', '/api/messages/donotshowagain')[1].body).toEqual({
            messageId: 7,
            doNotShowAgain: false
        });
    });

    it('uses German translations and localized dates for messages', async () => {
        await start({
            language: 'de',
            messages: [
                {
                    id: 8,
                    titleKey: 'MESSAGE_ALERT_EVENT_TITLE',
                    contentKey: 'MESSAGE_ALERT_EVENT_CONTENT',
                    actionButtonLabelKey: 'MESSAGE_ALERT_EVENT_LABEL',
                    actionButtonUrlKey: 'MESSAGE_ALERT_EVENT_URL',
                    context: {},
                    date: '2026-12-15T14:16:10.872Z',
                    showDoNotShowAgain: false,
                    messageSeverity: 'ALERT'
                }
            ]
        });
        await messagesEntry().find('.controlbar-entry-button').trigger('click');
        await flush();
        const dialog = wrapper!.get('.message-dialog');
        expect(dialog.get('.messages-toolbar-title').text()).toBe('eBlocker Nachrichten: 1');
        expect(dialog.find('.message-date').text()).toBe('15. Dez. 2026');
        expect(wrapper!.text()).toContain('Du hast wichtige Nachrichten!');
    });

    it('renders the German 4.6.13 release-notes message with GitHub release link', async () => {
        await start({
            language: 'de',
            messages: [
                {
                    id: 9,
                    titleKey: 'MESSAGE_RELEASE_NOTES_TITLE',
                    contentKey: 'MESSAGE_RELEASE_NOTES_CONTENT',
                    actionButtonLabelKey: 'MESSAGE_RELEASE_NOTES_LABEL',
                    actionButtonUrlKey: 'MESSAGE_RELEASE_NOTES_URL',
                    context: { versionMajorMinor: '4-6', version: '4.6.13' },
                    date: '2026-12-11T09:39:51.667Z',
                    showDoNotShowAgain: true,
                    messageSeverity: 'INFO'
                }
            ]
        });
        await messagesEntry().find('.controlbar-entry-button').trigger('click');
        await flush();
        const row = wrapper!.get('.message-dialog .message-row');
        expect(row.text()).toContain('Neues Update installiert: eBlockerOS v4.6.13');
        expect(row.text()).toContain('Neu in eBlockerOS 4.6.13');
        expect(row.find('.message-content').text()).toBe("Neu in eBlockerOS 4.6.13: CalimerO76-Backlog-Fixes und -Features auf Basis von 4.6.12. 1) Firewall-/DNS-/Gerätewechsel-Fixes: Geräte-Firewall ignoriert veraltete Antworten nach Gerätewechsel, fehlgeschlagene Block-/Passlist-Speicherungen gelangen nicht mehr weiter und zeigen Inline-Fehler, gegenteilige Regeln werden nach Bestätigung atomar entfernt, DNS-Cache-Leerung sperrt nur während der Anfrage und meldet den Anforderungsstatus bis zur Bestätigung, Fehler lokaler DNS-Einträge gelangen nicht mehr weiter und Duplikatprüfungen trimmen Leerzeichen, RecordedDomainCounter behält den letzten DNS-Blockstatus; Backend-Datenqualität: Transaktionsrekorder behält Gerät/Limits und stoppt am Größenlimit, Parental-Control-Nutzung berücksichtigt DST-Zurückstellung und Mitternacht, Gerätebereinigung prüft Aktivität erneut und ist idempotent, Resolver-Statistiken nutzen den echten Mittelwert und vollständige IPv6-Adressen, Filter-Statistiken behandeln DST/Reset/Gesamtprozentsatz, lokale DNS-Zonen-Cache-Fixes (PR #65 Merge 68139679, PR #67 Merge 5b619518). 2) Sicherheit für Backup/Wiederherstellung/Reset: Factory-Reset verlangt einen aktuellen vollständigen Export mit Pflicht-Passwort (vollständige v7-Schlüssel/Zertifikatsentschlüsselung, Vollständigkeit der 11 Module, Archiv-Digest, unveränderter Konfigurations-Fingerabdruck) und ein kurzlebiges Einmal-Token; Netzwerk-Backup stellt die allgemeine Netzwerkkonfiguration inklusive IPv6 routerAdvertisementsEnabled wieder her; Registrierungs-/Local-License-Export-Flags und Warnungen; Session-Invalidierung und USB-Restore-Abschluss über Neuanmeldung; CA-Downloads liefern 404; REST-01/02/03-Fixes (PR #69 Merge c425cc9c). Zentrale Domain-Regeln in den Gerätedetails für ein Gerät oder eine Benutzerliste mit Vorschau der normalisierten Domain, betroffenen Geräten, Konflikten, Schutzanforderungen, atomarem Anwenden, Undo/Wiederherstellen und Vorrang vor lokalen Regeln, während Malware/Parental-Control nie umgangen werden; noch nicht im Konfigurations-Backup (PR #72 Merge 4bd0e0ca). 3) UI-Features/Fixes: gespeicherte Gerätelisten-Spalten und CSV/TSV/XLSX-Export, Tab Persönliche Firewall, Erklärung „Teilweise blockiert“, DNS-Cache-Infos (CoreDNS cachestats), Ereignisse-Filter/Paginierung, IPv6-Netzwerkbereich, 25 Schnellhilfe-Antworten, Tabellensortierung inkl. numerischem IPv6 und vollflächigen Spaltenköpfen, eindeutige Fallback-Adressen, lokalisierte relative Zeiten, sticky Sidebar, aktionsspezifische Fehler, zugängliche Bezeichnungen, unterschiedliche Herunterfahren-/Neustart-Titel (PR #70 Merge d0fa43ab, PR #74 Merge c16376ee). README für Anwender und Entwickler neu geschrieben (PR #73 Merge 4401dddc). Alle 4.6.12-Inhalte erhalten (Boot-Zeit-Guard PR #62/Merge 750bec2c, Developer Mode/Lizenzdienst PR #58/Merge 2fbe6af4, Lizenz-Domain PR #60/Merge 3fd859b0) sowie 4.6.11/4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten. Keine neuen 4.6.13 VM-/RPi-Images (letztes VM 4.6.4, letztes RPi 4.6.8; Pi aus). Tests: Maven 3247 icapserver (7 übersprungen) + 86 certificate-validator + baseconfig 0; Vitest 760/760 in 60 Dateien; Typecheck und fünf SPAs PASS; Go license-server 129 PASS-Zeilen/go vet; CoreDNS-Go-Tests PASS; CI release-assets 7/7, developer-scripts 35/35, security-hardening 9/9, CoreDNS 4/4, Squid boot-race 8/8, QUIC-Unit 6/6, Helfer 8/8 + 8/8; shellcheck 0 Warnungen, Konfig-Referenz 426 Keys, Markdown-Links 0 fehlend. Offene Follow-ups: zentrale Regeln noch nicht im Backup, APP-01-Fenster-Mapping im VM-Image nicht belegt, Developer-Mode-Accessibility-Erreichbarkeit offen, CI-Timing-Flake tests/ci/test-squid-boot-race.sh, Debian-Bookworm-OpenSSL (angekündigt für 2026-01-26)/sudo/glibc/polkit, RPi-Kernel 6.12.25, Trennung der script_wrapper-Helfer, F2-Backup-Import includeKeys=true/SSL-Context-Rebind und F3 UsersBackupProvider/importDevices-Seiteneffekte, H4 expliziter Forward-Proxy 3128, npm 5 moderate Dev-Ketten-Advisories (npm audit --omit=dev: 0), Betreiber-Verwahrung von Lizenz-Signierschlüssel/Rotationsgeheimnis/Admin-Passwort-Hash sowie die Boot-Zeit-Grenze des Guards.");
        expect(row.find('a').attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.13');
        expect(row.find('a').attributes('href')).not.toContain('v4.6.12');
        expect(row.find('a').attributes('href')).not.toContain('v4.6.11');
        expect(row.find('a').attributes('href')).not.toContain('v4.6.10');
        expect(row.find('a button').text()).toBe('Mehr...');
        const deMsg = row.find('.message-content').text();
        expect(deMsg).toContain("CalimerO76-Backlog-Fixes und -Features auf Basis von 4.6.12");
        expect(deMsg).toContain("Geräte-Firewall ignoriert veraltete Antworten nach Gerätewechsel");
        expect(deMsg).toContain("DNS-Cache-Leerung sperrt nur während der Anfrage");
        expect(deMsg).toContain("RecordedDomainCounter behält den letzten DNS-Blockstatus");
        expect(deMsg).toContain("PR #65 Merge 68139679, PR #67 Merge 5b619518");
        expect(deMsg).toContain("Factory-Reset verlangt einen aktuellen vollständigen Export mit Pflicht-Passwort");
        expect(deMsg).toContain("routerAdvertisementsEnabled");
        expect(deMsg).toContain("REST-01/02/03-Fixes (PR #69 Merge c425cc9c)");
        expect(deMsg).toContain("Zentrale Domain-Regeln in den Gerätedetails");
        expect(deMsg).toContain("Malware/Parental-Control nie umgangen werden");
        expect(deMsg).toContain("noch nicht im Konfigurations-Backup (PR #72 Merge 4bd0e0ca)");
        expect(deMsg).toContain("Tab Persönliche Firewall");
        expect(deMsg).toContain("Erklärung „Teilweise blockiert“");
        expect(deMsg).toContain("DNS-Cache-Infos (CoreDNS cachestats)");
        expect(deMsg).toContain("25 Schnellhilfe-Antworten");
        expect(deMsg).toContain("PR #70 Merge d0fa43ab, PR #74 Merge c16376ee");
        expect(deMsg).toContain("README für Anwender und Entwickler neu geschrieben (PR #73 Merge 4401dddc)");
        expect(deMsg).toContain("Alle 4.6.12-Inhalte erhalten");
        expect(deMsg).toContain("Keine neuen 4.6.13 VM-/RPi-Images (letztes VM 4.6.4, letztes RPi 4.6.8; Pi aus)");
        expect(deMsg).toContain("Maven 3247 icapserver (7 übersprungen)");
        expect(deMsg).toContain("Vitest 760/760 in 60 Dateien");
        expect(deMsg).toContain("CI release-assets 7/7");
        expect(deMsg).toContain("Offene Follow-ups: zentrale Regeln noch nicht im Backup, APP-01-Fenster-Mapping im VM-Image nicht belegt, Developer-Mode-Accessibility-Erreichbarkeit offen");
        expect(deMsg).not.toContain('Neu in eBlockerOS 4.6.12');
        expect(deMsg).not.toContain('Neu in eBlockerOS 4.6.11');
        expect(deMsg).not.toContain('Neu in eBlockerOS 4.6.10');
        expect(deMsg).not.toContain('Boot-Zeit-Guard für Root und SSH im Developer Mode');
        expect(deMsg).not.toContain('keine neuen 4.6.12 VM-/RPi-Images');
        expect(deMsg).not.toContain('Sicherheits-Härtung der lokalen eBlocker-Dienste');
        expect(row.find('a button').text()).toBe('Mehr...');
    });

    it('renders the English 4.6.13 patch release-notes message with GitHub release link', async () => {
        await start({
            messages: [
                {
                    id: 10,
                    titleKey: 'MESSAGE_PATCH_RELEASE_NOTES_TITLE',
                    contentKey: 'MESSAGE_PATCH_RELEASE_NOTES_CONTENT',
                    actionButtonLabelKey: 'MESSAGE_PATCH_RELEASE_NOTES_LABEL',
                    actionButtonUrlKey: 'MESSAGE_PATCH_RELEASE_NOTES_URL',
                    context: { versionMajorMinor: '4-6', version: '4.6.13' },
                    date: '2026-12-24T00:00:00.000Z',
                    showDoNotShowAgain: true,
                    messageSeverity: 'INFO'
                }
            ]
        });
        await messagesEntry().find('.controlbar-entry-button').trigger('click');
        await flush();
        const row = wrapper!.get('.message-dialog .message-row');
        expect(row.text()).toContain('New update installed: eBlockerOS v4.6.13');
        expect(row.text()).toContain('New in eBlockerOS 4.6.13');
        expect(row.find('.message-content').text()).toBe("New in eBlockerOS 4.6.13: CalimerO76 backlog fixes and features on top of 4.6.12. 1) Firewall/DNS/device-switch fixes: device firewall ignores stale responses after device switch, failed block/passlist saves no longer leak and show inline errors, opposite rules are removed atomically after confirmation, DNS cache flush only locks while in flight and reports request state until confirmed, local DNS record errors no longer leak and duplicate checks trim whitespace, RecordedDomainCounter keeps the last DNS blocked state; backend data quality: transaction recorder keeps device/limits and stops at the size limit, parental-control usage handles DST fall-back and midnight, device cleanup re-checks activity and is idempotent, resolver stats use the true middle value and complete IPv6 addresses, filter stats handle DST/reset/total percentage, local DNS zone cache fixes (PR #65 merge 68139679, PR #67 merge 5b619518). 2) Backup/restore/reset security: factory reset requires a current complete export with mandatory password (full v7 keys/certificate decryption, 11-module completeness, archive digest, unchanged configuration fingerprint) and a short-lived one-time token; network backup restores general network configuration including IPv6 routerAdvertisementsEnabled; registration/local-license export flags and warnings; session invalidation and USB restore completion across re-login; CA downloads return 404; REST-01/02/03 fixes (PR #69 merge c425cc9c). Central domain rules in device details for a device or user list with normalized-domain preview, affected devices, conflicts, protection requirements, atomic apply, undo/restore and precedence over local rules while malware/parental-control are never bypassed; not yet in the configuration backup (PR #72 merge 4bd0e0ca). 3) UI features/fixes: persisted device list columns and CSV/TSV/XLSX export, personal firewall recording tab, partially-blocked explanation, DNS cache info (CoreDNS cachestats), events filter/pagination, IPv6 network section, 25 quick-help answers, table sorting incl. numeric IPv6 and full-cell headers, unique fallback addresses, localized relative times, sticky sidebar, action-specific errors, accessible labels, distinct shutdown/restart titles (PR #70 merge d0fa43ab, PR #74 merge c16376ee). README rewritten for users and developers (PR #73 merge 4401dddc). All 4.6.12 contents retained (boot-time guard PR #62/merge 750bec2c, Developer Mode/license service PR #58/merge 2fbe6af4, license-domain PR #60/merge 3fd859b0) as well as 4.6.11/4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included. No new 4.6.13 VM/RPi images (latest VM 4.6.4, latest RPi 4.6.8; Pi off). Tests: Maven 3247 icapserver (7 skipped) + 86 certificate-validator + baseconfig 0; Vitest 760/760 in 60 files; typecheck and five SPAs PASS; Go license-server 129 PASS lines/go vet; CoreDNS Go tests PASS; CI release-assets 7/7, developer-scripts 35/35, security-hardening 9/9, CoreDNS 4/4, Squid boot-race 8/8, QUIC unit 6/6, helpers 8/8 + 8/8; shellcheck 0 warnings, config-reference 426 keys, markdown links 0 missing. Open follow-ups: central rules not yet in backup, APP-01 VM image window mapping unproven, developer-mode accessibility reachability open, CI timing flake tests/ci/test-squid-boot-race.sh, Debian Bookworm OpenSSL (announced 2026-01-26)/sudo/glibc/polkit, RPi kernel 6.12.25, script_wrapper helper split, F2 backup import includeKeys=true SSL-context rebind and F3 UsersBackupProvider/importDevices side effects, H4 explicit forward proxy 3128, npm 5 moderate dev-chain advisories (npm audit --omit=dev: 0), operator custody of license signing key/rotation secret/admin password hash, and the guard's boot-time limit.");
        expect(row.find('a').attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.13');
        expect(row.find('a').attributes('href')).not.toContain('v4.6.12');
        expect(row.find('a').attributes('href')).not.toContain('v4.6.11');
        expect(row.find('a').attributes('href')).not.toContain('v4.6.10');
        expect(row.find('a button').text()).toBe('More...');
        const enPatch = row.find('.message-content').text();
        expect(enPatch).toContain("CalimerO76 backlog fixes and features on top of 4.6.12");
        expect(enPatch).toContain("factory reset requires a current complete export with mandatory password");
        expect(enPatch).toContain("Central domain rules in device details");
        expect(enPatch).toContain("PR #69 merge c425cc9c");
        expect(enPatch).toContain("PR #72 merge 4bd0e0ca");
        expect(enPatch).toContain("PR #70 merge d0fa43ab, PR #74 merge c16376ee");
        expect(enPatch).toContain("Maven 3247 icapserver (7 skipped)");
        expect(enPatch).toContain("Vitest 760/760 in 60 files");
        expect(enPatch).toContain("No new 4.6.13 VM/RPi images (latest VM 4.6.4, latest RPi 4.6.8; Pi off)");
        expect(enPatch).toContain("All 4.6.12 contents retained");
        expect(enPatch).toContain("README rewritten for users and developers (PR #73 merge 4401dddc)");
        expect(enPatch).not.toContain('New in eBlockerOS 4.6.12');
        expect(enPatch).not.toContain('New in eBlockerOS 4.6.11');
        expect(enPatch).not.toContain('New in eBlockerOS 4.6.10');
        expect(enPatch).not.toContain('boot-time Developer Mode guard for root and SSH');
        expect(enPatch).not.toContain('No new 4.6.12 VM/RPi images');
        expect(enPatch).not.toContain('security hardening across the local eBlocker services');
    });

    it('hides the messages entry when there are no messages', async () => {
        await start({ messages: [] });
        expect(wrapper!.findAll('.controlbar-entry-button').some((button) => button.text().includes('Messages')))
            .toBe(false);
    });
});
