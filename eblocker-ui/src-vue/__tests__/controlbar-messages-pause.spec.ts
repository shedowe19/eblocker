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

        expect(rows[1].text()).toContain('New update installed: eBlockerOS v4.6.12');
        expect(rows[1].text()).toContain('New in eBlockerOS 4.6.12');
        expect(rows[1].find('.message-content').text()).toBe("New in eBlockerOS 4.6.12: boot-time Developer Mode guard for root and SSH. On every boot eblocker-developer-guard.service runs /opt/eblocker-icap/scripts/developer_boot_guard as root outside the icapserver sandbox before SSH and verifies /opt/eblocker-icap/developer/activation.json offline with the packaged root-owned /opt/eblocker-icap/scripts/developer-signing-public.pem and the deviceId from /opt/eblocker-icap/registration/registration.properties (token eb1.[payload].[signature] raw base64url, v=1, kid=1, non-empty jti, 64-byte Ed25519 signature via openssl pkeyutl -verify -rawin, device id match, no expiry). Missing, unreadable, malformed or invalid state, missing device id or public key, bad signature, unknown kid or missing python3/openssl fail closed. When not validly activated, the guard sets the root field in /etc/shadow and /etc/shadow- to ! via developer_shadow_lock (hash removed, owner/mode preserved), removes /root/.ssh/authorized_keys*, developer drop-in and keys, stops/disables ssh.service and ssh.socket and removes enable links; a valid token leaves everything unchanged (PR #62, merge 750bec2c, commit 3548c364). developer_root_lock now also removes the hash via developer_shadow_lock (deactivation/factory reset). Known limit: boot-time and manual unit start; runtime systemctl start ssh as root while inactive is corrected only at the next boot. VM106 live verification of the dev build passed 33/33 (install/reboot 11/11, inactive/tamper 6/6, fail-closed 4/4, active/deactivation 7/7, exact rollback to 4.6.11 5/5) with no product defects. Tests: Maven 3176 icapserver tests (7 skipped) incl. DeveloperBootGuardPackagingTest (4 tests) + 86 certificate-validator + baseconfig 0; Go license-server 129 PASS lines; Vitest 695/695 in 52 files; typecheck and five SPAs PASS; CI release-assets 6/6, developer-scripts 35/35, security-hardening 9/9, CoreDNS 4/4, Squid boot-race 8/8, QUIC unit 6/6, helpers 8/8 + 8/8; shellcheck 0 warnings, config-reference 426 keys, markdown links 0 missing. No new 4.6.12 VM/RPi images are built (latest VM 4.6.4, latest RPi 4.6.8; Pi off/not on site). All 4.6.11 contents (Developer Mode + license service PR #58/merge 2fbe6af4, license-domain redirect PR #60/merge 3fd859b0 with canonical https://apt-eblocker.clawsucht.eu/license/ and GET /license/ 302 to /license/admin) as well as 4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included. Open follow-ups: Debian Bookworm OpenSSL (announced for 2026-01-26)/sudo/glibc/polkit, RPi kernel 6.12.25, script_wrapper helper split, CI timing flake tests/ci/test-squid-boot-race.sh, F2 backup import includeKeys=true SSL-context rebind and F3 UsersBackupProvider/importDevices side effects, H4 explicit forward proxy 3128, npm 5 moderate dev-chain advisories (npm audit --omit=dev: 0), operator custody of license signing key/rotation secret/admin password hash, and the guard's boot-time limit.");
        expect(rows[1].find('.message-date').text()).toBe('Dec 11, 2026');
        expect(rows[1].find('a').attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.12');
        expect(rows[1].find('a').attributes('href')).not.toContain('v4.6.11');
        expect(rows[1].find('a').attributes('href')).not.toContain('v4.6.10');
        expect(rows[1].find('a').attributes('target')).toBe('_blank');
        expect(rows[1].find('a').attributes('rel')).toBe('noopener noreferrer');
        const enMsg = rows[1].find('.message-content').text();
        expect(enMsg).toContain("boot-time Developer Mode guard for root and SSH");
        expect(enMsg).toContain("eblocker-developer-guard.service");
        expect(enMsg).toContain("developer_boot_guard");
        expect(enMsg).toContain("developer-signing-public.pem");
        expect(enMsg).toContain("registration.properties");
        expect(enMsg).toContain("developer_shadow_lock");
        expect(enMsg).toContain("/etc/shadow and /etc/shadow- to !");
        expect(enMsg).toContain("hash removed, owner/mode preserved");
        expect(enMsg).toContain("ssh.service and ssh.socket");
        expect(enMsg).toContain("fail closed");
        expect(enMsg).toContain("PR #62, merge 750bec2c, commit 3548c364");
        expect(enMsg).toContain("runtime systemctl start ssh as root while inactive is corrected only at the next boot");
        expect(enMsg).toContain("VM106 live verification of the dev build passed 33/33");
        expect(enMsg).toContain("inactive/tamper 6/6");
        expect(enMsg).toContain("fail-closed 4/4");
        expect(enMsg).toContain("active/deactivation 7/7");
        expect(enMsg).toContain("exact rollback to 4.6.11 5/5");
        expect(enMsg).toContain("Maven 3176 icapserver tests (7 skipped)");
        expect(enMsg).toContain("DeveloperBootGuardPackagingTest (4 tests)");
        expect(enMsg).toContain("86 certificate-validator");
        expect(enMsg).toContain("Vitest 695/695 in 52 files");
        expect(enMsg).toContain("No new 4.6.12 VM/RPi images are built (latest VM 4.6.4, latest RPi 4.6.8; Pi off/not on site)");
        expect(enMsg).toContain("All 4.6.11 contents");
        expect(enMsg).toContain("Developer Mode + license service PR #58/merge 2fbe6af4");
        expect(enMsg).toContain("license-domain redirect PR #60/merge 3fd859b0");
        expect(enMsg).toContain("https://apt-eblocker.clawsucht.eu/license/");
        expect(enMsg).toContain("GET /license/ 302 to /license/admin");
        expect(enMsg).toContain("4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included");
        expect(enMsg).toContain("Open follow-ups: Debian Bookworm OpenSSL (announced for 2026-01-26)/sudo/glibc/polkit");
        expect(enMsg).toContain("CI timing flake tests/ci/test-squid-boot-race.sh");
        expect(enMsg).toContain("F2 backup import includeKeys=true SSL-context rebind and F3 UsersBackupProvider/importDevices side effects");
        expect(enMsg).toContain("H4 explicit forward proxy 3128");
        expect(enMsg).toContain("npm 5 moderate dev-chain advisories (npm audit --omit=dev: 0)");
        expect(enMsg).not.toContain('New in eBlockerOS 4.6.11');
        expect(enMsg).not.toContain('New in eBlockerOS 4.6.10');
        expect(enMsg).not.toContain('Developer Mode for the eBlocker');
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
                    context: { version: '4.6.12' },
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

    it('renders the German 4.6.12 release-notes message with GitHub release link', async () => {
        await start({
            language: 'de',
            messages: [
                {
                    id: 9,
                    titleKey: 'MESSAGE_RELEASE_NOTES_TITLE',
                    contentKey: 'MESSAGE_RELEASE_NOTES_CONTENT',
                    actionButtonLabelKey: 'MESSAGE_RELEASE_NOTES_LABEL',
                    actionButtonUrlKey: 'MESSAGE_RELEASE_NOTES_URL',
                    context: { versionMajorMinor: '4-6', version: '4.6.12' },
                    date: '2026-12-11T09:39:51.667Z',
                    showDoNotShowAgain: true,
                    messageSeverity: 'INFO'
                }
            ]
        });
        await messagesEntry().find('.controlbar-entry-button').trigger('click');
        await flush();
        const row = wrapper!.get('.message-dialog .message-row');
        expect(row.text()).toContain('Neues Update installiert: eBlockerOS v4.6.12');
        expect(row.text()).toContain('Neu in eBlockerOS 4.6.12');
        expect(row.find('.message-content').text()).toBe("Neu in eBlockerOS 4.6.12: Boot-Zeit-Guard für Root und SSH im Developer Mode. Bei jedem Boot führt eblocker-developer-guard.service /opt/eblocker-icap/scripts/developer_boot_guard als Root außerhalb der icapserver-Sandbox vor SSH aus und prüft /opt/eblocker-icap/developer/activation.json offline mit dem mitgelieferten, root-eigenen /opt/eblocker-icap/scripts/developer-signing-public.pem und der deviceId aus /opt/eblocker-icap/registration/registration.properties (Token eb1.[payload].[signature] rohes base64url, v=1, kid=1, nicht-leere jti, 64-Byte-Ed25519-Signatur via openssl pkeyutl -verify -rawin, Geräte-ID-Übereinstimmung, kein Ablaufdatum). Fehlender, unlesbarer, fehlerhafter oder ungültiger Zustand, fehlende Geräte-ID oder fehlender Public Key, ungültige Signatur, unbekannte kid oder fehlendes python3/openssl führen fail-closed in den Lockdown. Ohne gültige Aktivierung setzt der Guard das Root-Feld in /etc/shadow und /etc/shadow- über developer_shadow_lock auf ! (Hash entfernt, Besitzer/Rechte erhalten), entfernt /root/.ssh/authorized_keys*, Developer-Drop-in und Schlüssel, stoppt/deaktiviert ssh.service und ssh.socket und entfernt Enable-Links; ein gültiges Token lässt alles unverändert (PR #62, Merge 750bec2c, Commit 3548c364). developer_root_lock entfernt den Hash jetzt ebenfalls über developer_shadow_lock (Deaktivierung/Factory-Reset). Bekannte Grenze: Bootzeitpunkt und manueller Unit-Start; ein systemctl start ssh als Root im laufenden Betrieb bei inaktivem Developer Mode wird erst beim nächsten Boot korrigiert. Die VM106-Live-Verifikation des Dev-Builds bestand 33/33 (Installation/Reboot 11/11, Inaktiv/Tamper 6/6, Fail-closed 4/4, Aktiv/Deaktivierung 7/7, exakter Rollback auf 4.6.11 5/5) ohne Produktfehler. Tests: Maven 3176 icapserver-Tests (7 übersprungen) inkl. DeveloperBootGuardPackagingTest (4 Tests) + 86 certificate-validator + baseconfig 0; Go license-server 129 PASS-Zeilen; Vitest 695/695 in 52 Dateien; Typecheck und fünf SPAs PASS; CI release-assets 6/6, developer-scripts 35/35, security-hardening 9/9, CoreDNS 4/4, Squid boot-race 8/8, QUIC-Unit 6/6, Helfer 8/8 + 8/8; shellcheck 0 Warnungen, Konfig-Referenz 426 Keys, Markdown-Links 0 fehlend. Es werden keine neuen 4.6.12 VM-/RPi-Images gebaut (letztes VM-Image 4.6.4, letztes RPi-Image 4.6.8; Pi aus/nicht vor Ort). Alle 4.6.11-Inhalte (Developer Mode + Lizenzdienst PR #58/Merge 2fbe6af4, Lizenz-Domain-Redirect PR #60/Merge 3fd859b0 mit kanonischem https://apt-eblocker.clawsucht.eu/license/ und GET /license/ 302 auf /license/admin) sowie 4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten. Offene Follow-ups: Debian-Bookworm-OpenSSL (angekündigt für 2026-01-26)/sudo/glibc/polkit, RPi-Kernel 6.12.25, Trennung der script_wrapper-Helfer, CI-Timing-Flake tests/ci/test-squid-boot-race.sh, F2-Backup-Import includeKeys=true/SSL-Context-Rebind und F3 UsersBackupProvider/importDevices-Seiteneffekte, H4 expliziter Forward-Proxy 3128, npm 5 moderate Dev-Ketten-Advisories (npm audit --omit=dev: 0), Betreiber-Verwahrung von Lizenz-Signierschlüssel/Rotationsgeheimnis/Admin-Passwort-Hash sowie die Boot-Zeit-Grenze des Guards.");
        expect(row.find('a').attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.12');
        expect(row.find('a').attributes('href')).not.toContain('v4.6.11');
        expect(row.find('a').attributes('href')).not.toContain('v4.6.10');
        expect(row.find('a button').text()).toBe('Mehr...');
        const deMsg = row.find('.message-content').text();
        expect(deMsg).toContain("Boot-Zeit-Guard für Root und SSH im Developer Mode");
        expect(deMsg).toContain("eblocker-developer-guard.service");
        expect(deMsg).toContain("developer_boot_guard");
        expect(deMsg).toContain("developer-signing-public.pem");
        expect(deMsg).toContain("registration.properties");
        expect(deMsg).toContain("developer_shadow_lock");
        expect(deMsg).toContain("/etc/shadow und /etc/shadow-");
        expect(deMsg).toContain("auf ! (Hash entfernt, Besitzer/Rechte erhalten)");
        expect(deMsg).toContain("ssh.service und ssh.socket");
        expect(deMsg).toContain("fail-closed");
        expect(deMsg).toContain("PR #62, Merge 750bec2c, Commit 3548c364");
        expect(deMsg).toContain("systemctl start ssh als Root im laufenden Betrieb bei inaktivem Developer Mode wird erst beim nächsten Boot korrigiert");
        expect(deMsg).toContain("33/33");
        expect(deMsg).toContain("Installation/Reboot 11/11, Inaktiv/Tamper 6/6, Fail-closed 4/4, Aktiv/Deaktivierung 7/7, exakter Rollback auf 4.6.11 5/5");
        expect(deMsg).toContain("Maven 3176 icapserver-Tests (7 übersprungen)");
        expect(deMsg).toContain("DeveloperBootGuardPackagingTest (4 Tests)");
        expect(deMsg).toContain("86 certificate-validator");
        expect(deMsg).toContain("Vitest 695/695 in 52 Dateien");
        expect(deMsg).toContain("keine neuen 4.6.12 VM-/RPi-Images gebaut (letztes VM-Image 4.6.4, letztes RPi-Image 4.6.8; Pi aus/nicht vor Ort)");
        expect(deMsg).toContain("Alle 4.6.11-Inhalte");
        expect(deMsg).toContain("Developer Mode + Lizenzdienst PR #58/Merge 2fbe6af4");
        expect(deMsg).toContain("Lizenz-Domain-Redirect PR #60/Merge 3fd859b0");
        expect(deMsg).toContain("https://apt-eblocker.clawsucht.eu/license/");
        expect(deMsg).toContain("302 auf /license/admin");
        expect(deMsg).toContain("4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten");
        expect(deMsg).toContain("Offene Follow-ups: Debian-Bookworm-OpenSSL (angekündigt für 2026-01-26)/sudo/glibc/polkit");
        expect(deMsg).toContain("CI-Timing-Flake tests/ci/test-squid-boot-race.sh");
        expect(deMsg).toContain("F2-Backup-Import includeKeys=true/SSL-Context-Rebind und F3 UsersBackupProvider/importDevices-Seiteneffekte");
        expect(deMsg).toContain("H4 expliziter Forward-Proxy 3128");
        expect(deMsg).toContain("npm 5 moderate Dev-Ketten-Advisories (npm audit --omit=dev: 0)");
        expect(deMsg).not.toContain('Neu in eBlockerOS 4.6.11');
        expect(deMsg).not.toContain('Neu in eBlockerOS 4.6.10');
        expect(deMsg).not.toContain('Developer Mode (Entwicklermodus) für den eBlocker');
        expect(deMsg).not.toContain('Sicherheits-Härtung der lokalen eBlocker-Dienste');
        expect(row.find('a button').text()).toBe('Mehr...');
    });

    it('renders the English 4.6.12 patch release-notes message with GitHub release link', async () => {
        await start({
            messages: [
                {
                    id: 10,
                    titleKey: 'MESSAGE_PATCH_RELEASE_NOTES_TITLE',
                    contentKey: 'MESSAGE_PATCH_RELEASE_NOTES_CONTENT',
                    actionButtonLabelKey: 'MESSAGE_PATCH_RELEASE_NOTES_LABEL',
                    actionButtonUrlKey: 'MESSAGE_PATCH_RELEASE_NOTES_URL',
                    context: { versionMajorMinor: '4-6', version: '4.6.12' },
                    date: '2026-12-24T00:00:00.000Z',
                    showDoNotShowAgain: true,
                    messageSeverity: 'INFO'
                }
            ]
        });
        await messagesEntry().find('.controlbar-entry-button').trigger('click');
        await flush();
        const row = wrapper!.get('.message-dialog .message-row');
        expect(row.text()).toContain('New update installed: eBlockerOS v4.6.12');
        expect(row.text()).toContain('New in eBlockerOS 4.6.12');
        expect(row.find('.message-content').text()).toBe("New in eBlockerOS 4.6.12: boot-time Developer Mode guard for root and SSH. On every boot eblocker-developer-guard.service runs /opt/eblocker-icap/scripts/developer_boot_guard as root outside the icapserver sandbox before SSH and verifies /opt/eblocker-icap/developer/activation.json offline with the packaged root-owned /opt/eblocker-icap/scripts/developer-signing-public.pem and the deviceId from /opt/eblocker-icap/registration/registration.properties (token eb1.[payload].[signature] raw base64url, v=1, kid=1, non-empty jti, 64-byte Ed25519 signature via openssl pkeyutl -verify -rawin, device id match, no expiry). Missing, unreadable, malformed or invalid state, missing device id or public key, bad signature, unknown kid or missing python3/openssl fail closed. When not validly activated, the guard sets the root field in /etc/shadow and /etc/shadow- to ! via developer_shadow_lock (hash removed, owner/mode preserved), removes /root/.ssh/authorized_keys*, developer drop-in and keys, stops/disables ssh.service and ssh.socket and removes enable links; a valid token leaves everything unchanged (PR #62, merge 750bec2c, commit 3548c364). developer_root_lock now also removes the hash via developer_shadow_lock (deactivation/factory reset). Known limit: boot-time and manual unit start; runtime systemctl start ssh as root while inactive is corrected only at the next boot. VM106 live verification of the dev build passed 33/33 (install/reboot 11/11, inactive/tamper 6/6, fail-closed 4/4, active/deactivation 7/7, exact rollback to 4.6.11 5/5) with no product defects. Tests: Maven 3176 icapserver tests (7 skipped) incl. DeveloperBootGuardPackagingTest (4 tests) + 86 certificate-validator + baseconfig 0; Go license-server 129 PASS lines; Vitest 695/695 in 52 files; typecheck and five SPAs PASS; CI release-assets 6/6, developer-scripts 35/35, security-hardening 9/9, CoreDNS 4/4, Squid boot-race 8/8, QUIC unit 6/6, helpers 8/8 + 8/8; shellcheck 0 warnings, config-reference 426 keys, markdown links 0 missing. No new 4.6.12 VM/RPi images are built (latest VM 4.6.4, latest RPi 4.6.8; Pi off/not on site). All 4.6.11 contents (Developer Mode + license service PR #58/merge 2fbe6af4, license-domain redirect PR #60/merge 3fd859b0 with canonical https://apt-eblocker.clawsucht.eu/license/ and GET /license/ 302 to /license/admin) as well as 4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included. Open follow-ups: Debian Bookworm OpenSSL (announced for 2026-01-26)/sudo/glibc/polkit, RPi kernel 6.12.25, script_wrapper helper split, CI timing flake tests/ci/test-squid-boot-race.sh, F2 backup import includeKeys=true SSL-context rebind and F3 UsersBackupProvider/importDevices side effects, H4 explicit forward proxy 3128, npm 5 moderate dev-chain advisories (npm audit --omit=dev: 0), operator custody of license signing key/rotation secret/admin password hash, and the guard's boot-time limit.");
        expect(row.find('a').attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.12');
        expect(row.find('a').attributes('href')).not.toContain('v4.6.11');
        expect(row.find('a').attributes('href')).not.toContain('v4.6.10');
        expect(row.find('a button').text()).toBe('More...');
        const enPatch = row.find('.message-content').text();
        expect(enPatch).toContain("boot-time Developer Mode guard for root and SSH");
        expect(enPatch).toContain("developer_shadow_lock");
        expect(enPatch).toContain("ssh.service and ssh.socket");
        expect(enPatch).toContain("PR #62, merge 750bec2c, commit 3548c364");
        expect(enPatch).toContain("33/33");
        expect(enPatch).toContain("Maven 3176 icapserver tests (7 skipped)");
        expect(enPatch).toContain("Vitest 695/695 in 52 files");
        expect(enPatch).toContain("No new 4.6.12 VM/RPi images are built (latest VM 4.6.4, latest RPi 4.6.8; Pi off/not on site)");
        expect(enPatch).toContain("All 4.6.11 contents");
        expect(enPatch).toContain("https://apt-eblocker.clawsucht.eu/license/");
        expect(enPatch).toContain("GET /license/ 302 to /license/admin");
        expect(enPatch).toContain("4.6.10/4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included");
        expect(enPatch).not.toContain('New in eBlockerOS 4.6.11');
        expect(enPatch).not.toContain('New in eBlockerOS 4.6.10');
        expect(enPatch).not.toContain('Developer Mode for the eBlocker');
        expect(enPatch).not.toContain('security hardening across the local eBlocker services');
    });

    it('hides the messages entry when there are no messages', async () => {
        await start({ messages: [] });
        expect(wrapper!.findAll('.controlbar-entry-button').some((button) => button.text().includes('Messages')))
            .toBe(false);
    });
});
