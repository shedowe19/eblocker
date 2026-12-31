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

        expect(rows[1].text()).toContain('New update installed: eBlockerOS v4.6.11');
        expect(rows[1].text()).toContain('New in eBlockerOS 4.6.11');
        expect(rows[1].find('.message-content').text()).toBe("New in eBlockerOS 4.6.11: Developer Mode for the eBlocker. Activation runs online against the new license service on the APT host (container eblocker-license-server, standard license FAMLFT with features WOL,BAS,PRO,FAM), which shows a rotating 8-character developer key (HMAC-SHA256 over the current and previous 60-second time step on a bcrypt-protected, rate-limited admin page with HttpOnly/Secure/SameSite=Strict session cookie and no external assets) and issues an Ed25519-signed, device-bound activation token without expiry after entering the key in the settings app (Developer Mode card on the License page, POST /license/api/v1/developer/activate, GET /license/healthz). The token is verified offline with the embedded Ed25519 public key and the device UUID and stored as activation.json (0600 in a 0700 directory) under /opt/eblocker-icap/developer; it survives reboots and package updates, and deactivation, an invalid token or a factory reset tear down all privileged state (SSH off, root locked, debug drop-ins removed). There is no device registry, heartbeat, statistics or server-side deactivation. The new Developer settings page provides the tabs Access, Logs & Debug, Services, Certificates and Tools with root password, SSH toggle/status, authorized SSH keys, live logs (allowlisted sources, 50-500 lines) and debug switches (Squid, Unbound, ICAP log4j2, TLS forwarder, QUIC proxy), allowlisted service restarts, eBlocker CA details/download/regenerate/cache clear as well as ping, traceroute, DNS queries and system status, and the browser web console is a fixed 100x30 PTY running /bin/login over a Jetty WebSocket with a one-time 30-second ticket and a 15-minute idle timeout. Privileged actions use strict allowlisted developer_* helper scripts via script_wrapper; icapserver.service only adds /etc/ssh, /etc/unbound and /etc/systemd/system to ReadWritePaths, and chpasswd/passwd -l root run in transient systemd-run units outside the sandbox. The license admin page is reachable externally at https://apt-eblocker.clawsucht.eu/license/ like the APT updates (GET /license/ redirects with 302 to /license/admin), while LAN IP URLs (https://10.0.17.138/license/admin) are internal test/diagnostic fallbacks only; where OPNsense does not resolve or hairpin the domain internally, a temporary /etc/hosts entry (10.0.17.138 apt-eblocker.clawsucht.eu) is used for internal tests and restored afterwards. All 4.6.10 contents (security hardening with ICAP loopback, systemd profiles, Squid reload/header hiding and sysctl, OpenSSH 10.7p2 backport, DNS over TCP/53 for clients, CoreDNS 0.9-12) as well as 4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included.");
        expect(rows[1].find('.message-date').text()).toBe('Dec 11, 2026');
        expect(rows[1].find('a').attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.11');
        expect(rows[1].find('a').attributes('href')).not.toContain('v4.6.10');
        expect(rows[1].find('a').attributes('target')).toBe('_blank');
        expect(rows[1].find('a').attributes('rel')).toBe('noopener noreferrer');
        expect(rows[1].find('.message-content').text()).toContain("Developer Mode for the eBlocker");
        expect(rows[1].find('.message-content').text()).toContain("container eblocker-license-server");
        expect(rows[1].find('.message-content').text()).toContain("standard license FAMLFT with features WOL,BAS,PRO,FAM");
        expect(rows[1].find('.message-content').text()).toContain("rotating 8-character developer key");
        expect(rows[1].find('.message-content').text()).toContain("HMAC-SHA256 over the current and previous 60-second time step");
        expect(rows[1].find('.message-content').text()).toContain("HttpOnly/Secure/SameSite=Strict session cookie");
        expect(rows[1].find('.message-content').text()).toContain("Ed25519-signed, device-bound activation token without expiry");
        expect(rows[1].find('.message-content').text()).toContain("POST /license/api/v1/developer/activate");
        expect(rows[1].find('.message-content').text()).toContain("GET /license/healthz");
        expect(rows[1].find('.message-content').text()).toContain("activation.json (0600 in a 0700 directory)");
        expect(rows[1].find('.message-content').text()).toContain("under /opt/eblocker-icap/developer");
        expect(rows[1].find('.message-content').text()).toContain("no device registry, heartbeat, statistics or server-side deactivation");
        expect(rows[1].find('.message-content').text()).toContain("tabs Access, Logs & Debug, Services, Certificates and Tools");
        expect(rows[1].find('.message-content').text()).toContain("fixed 100x30 PTY running /bin/login over a Jetty WebSocket");
        expect(rows[1].find('.message-content').text()).toContain("one-time 30-second ticket");
        expect(rows[1].find('.message-content').text()).toContain("15-minute idle timeout");
        expect(rows[1].find('.message-content').text()).toContain("strict allowlisted developer_* helper scripts via script_wrapper");
        expect(rows[1].find('.message-content').text()).toContain("https://apt-eblocker.clawsucht.eu/license/");
        expect(rows[1].find('.message-content').text()).toContain("302 to /license/admin");
        expect(rows[1].find('.message-content').text()).toContain("temporary /etc/hosts entry (10.0.17.138 apt-eblocker.clawsucht.eu)");
        expect(rows[1].find('.message-content').text()).toContain("All 4.6.10 contents");
        expect(rows[1].find('.message-content').text()).toContain("CoreDNS 0.9-12");
        expect(rows[1].find('.message-content').text()).not.toContain('New in eBlockerOS 4.6.10');
        expect(rows[1].find('.message-content').text()).not.toContain('security hardening across the local eBlocker services');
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
                    context: { version: '4.6.11' },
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

    it('renders the German 4.6.11 release-notes message with GitHub release link', async () => {
        await start({
            language: 'de',
            messages: [
                {
                    id: 9,
                    titleKey: 'MESSAGE_RELEASE_NOTES_TITLE',
                    contentKey: 'MESSAGE_RELEASE_NOTES_CONTENT',
                    actionButtonLabelKey: 'MESSAGE_RELEASE_NOTES_LABEL',
                    actionButtonUrlKey: 'MESSAGE_RELEASE_NOTES_URL',
                    context: { versionMajorMinor: '4-6', version: '4.6.11' },
                    date: '2026-12-11T09:39:51.667Z',
                    showDoNotShowAgain: true,
                    messageSeverity: 'INFO'
                }
            ]
        });
        await messagesEntry().find('.controlbar-entry-button').trigger('click');
        await flush();
        const row = wrapper!.get('.message-dialog .message-row');
        expect(row.text()).toContain('Neues Update installiert: eBlockerOS v4.6.11');
        expect(row.find('.message-content').text()).toBe("Neu in eBlockerOS 4.6.11: Developer Mode (Entwicklermodus) für den eBlocker. Die Aktivierung erfolgt online gegen den neuen Lizenzdienst auf dem APT-Host (Container eblocker-license-server, Standardlizenz FAMLFT mit den Features WOL,BAS,PRO,FAM), der den rotierenden 8-stelligen Developer-Schlüssel (HMAC-SHA256 über den aktuellen und vorherigen 60-Sekunden-Zeitschritt auf einer bcrypt-geschützten, ratenbegrenzten Admin-Seite mit HttpOnly/Secure/SameSite=Strict-Session-Cookie und ohne externe Assets) anzeigt und nach Eingabe des Schlüssels in der Settings-App (Developer-Mode-Karte auf der Lizenzseite, POST /license/api/v1/developer/activate, GET /license/healthz) ein Ed25519-signiertes, an die Geräte-ID gebundenes Aktivierungstoken ohne Ablaufdatum ausstellt. Das Token wird offline mit dem eingebetteten öffentlichen Ed25519-Schlüssel und der Geräte-UUID geprüft und als activation.json (0600 in einem 0700-Verzeichnis) unter /opt/eblocker-icap/developer gespeichert; es überlebt Reboots und Paket-Updates, und Deaktivieren, ein ungültiges Token oder ein Factory-Reset entfernen sämtlichen privilegierten Zustand (SSH aus, Root gesperrt, Debug-Drop-ins entfernt). Es gibt kein Geräte-Register, keine Heartbeats, keine Statistiken und keine serverseitige Deaktivierung. Die neue Developer-Seite bietet die Tabs Zugriff (Zugang), Protokolle & Debug (Logs/Debug), Dienste (Services), Zertifikate und Werkzeuge (Tools) mit Root-Passwort, SSH-Schalter/Status, autorisierten SSH-Schlüsseln, Live-Logs (erlaubte Quellen, 50-500 Zeilen) und Debug-Schaltern (Squid, Unbound, ICAP log4j2, TLS-Forwarder, QUIC-Proxy), Neustart erlaubter Dienste, eBlocker-CA-Details/Download/Regenerieren/Cache leeren sowie Ping, Traceroute, DNS-Abfragen und Systemstatus, und die Browser-Webkonsole ist ein festes 100x30-PTY für /bin/login über einen Jetty-WebSocket mit einmaligem 30-Sekunden-Ticket und 15 Minuten Idle-Timeout. Privilegierte Aktionen nutzen streng erlaubte developer_*-Helfer-Skripte via script_wrapper; icapserver.service erweitert ReadWritePaths nur um /etc/ssh, /etc/unbound und /etc/systemd/system, und chpasswd/passwd -l root laufen in transienten systemd-run-Einheiten außerhalb der Sandbox. Die Lizenz-Admin-Seite ist extern wie die APT-Updates unter https://apt-eblocker.clawsucht.eu/license/ erreichbar (GET /license/ leitet mit 302 auf /license/admin um), während LAN-IP-URLs (https://10.0.17.138/license/admin) nur interne Test-/Diagnose-Fallbacks sind; wo OPNsense die Domain intern nicht auflöst oder kein Hairpinning erlaubt, wird für interne Tests ein temporärer /etc/hosts-Eintrag (10.0.17.138 apt-eblocker.clawsucht.eu) gesetzt und danach wieder entfernt. Alle 4.6.10-Inhalte (Sicherheits-Härtung mit ICAP-Loopback, systemd-Profilen, Squid-Reload/Header-Hiding und sysctl, OpenSSH 10.7p2 Backport, DNS über TCP/53 für Clients, CoreDNS 0.9-12) sowie 4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten.");
        expect(row.find('a').attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.11');
        expect(row.find('a').attributes('href')).not.toContain('v4.6.10');
        expect(row.find('a button').text()).toBe('Mehr...');
        expect(row.find('.message-content').text()).toContain("Developer Mode (Entwicklermodus) für den eBlocker");
        expect(row.find('.message-content').text()).toContain("Container eblocker-license-server");
        expect(row.find('.message-content').text()).toContain("Standardlizenz FAMLFT mit den Features WOL,BAS,PRO,FAM");
        expect(row.find('.message-content').text()).toContain("rotierenden 8-stelligen Developer-Schlüssel");
        expect(row.find('.message-content').text()).toContain("HMAC-SHA256 über den aktuellen und vorherigen 60-Sekunden-Zeitschritt");
        expect(row.find('.message-content').text()).toContain("HttpOnly/Secure/SameSite=Strict-Session-Cookie");
        expect(row.find('.message-content').text()).toContain("Ed25519-signiertes, an die Geräte-ID gebundenes Aktivierungstoken ohne Ablaufdatum");
        expect(row.find('.message-content').text()).toContain("POST /license/api/v1/developer/activate");
        expect(row.find('.message-content').text()).toContain("GET /license/healthz");
        expect(row.find('.message-content').text()).toContain("activation.json (0600 in einem 0700-Verzeichnis)");
        expect(row.find('.message-content').text()).toContain("unter /opt/eblocker-icap/developer");
        expect(row.find('.message-content').text()).toContain("kein Geräte-Register, keine Heartbeats, keine Statistiken und keine serverseitige Deaktivierung");
        expect(row.find('.message-content').text()).toContain("Tabs Zugriff (Zugang), Protokolle & Debug (Logs/Debug), Dienste (Services), Zertifikate und Werkzeuge (Tools)");
        expect(row.find('.message-content').text()).toContain("festes 100x30-PTY für /bin/login über einen Jetty-WebSocket");
        expect(row.find('.message-content').text()).toContain("einmaligem 30-Sekunden-Ticket");
        expect(row.find('.message-content').text()).toContain("15 Minuten Idle-Timeout");
        expect(row.find('.message-content').text()).toContain("streng erlaubte developer_*-Helfer-Skripte via script_wrapper");
        expect(row.find('.message-content').text()).toContain("https://apt-eblocker.clawsucht.eu/license/");
        expect(row.find('.message-content').text()).toContain("302 auf /license/admin um");
        expect(row.find('.message-content').text()).toContain("temporärer /etc/hosts-Eintrag (10.0.17.138 apt-eblocker.clawsucht.eu)");
        expect(row.find('.message-content').text()).toContain("Alle 4.6.10-Inhalte");
        expect(row.find('.message-content').text()).toContain("CoreDNS 0.9-12");
        expect(row.find('.message-content').text()).not.toContain('Neu in eBlockerOS 4.6.10');
        expect(row.find('a button').text()).toBe('Mehr...');
    });

    it('renders the English 4.6.11 patch release-notes message with GitHub release link', async () => {
        await start({
            messages: [
                {
                    id: 10,
                    titleKey: 'MESSAGE_PATCH_RELEASE_NOTES_TITLE',
                    contentKey: 'MESSAGE_PATCH_RELEASE_NOTES_CONTENT',
                    actionButtonLabelKey: 'MESSAGE_PATCH_RELEASE_NOTES_LABEL',
                    actionButtonUrlKey: 'MESSAGE_PATCH_RELEASE_NOTES_URL',
                    context: { versionMajorMinor: '4-6', version: '4.6.11' },
                    date: '2026-12-24T00:00:00.000Z',
                    showDoNotShowAgain: true,
                    messageSeverity: 'INFO'
                }
            ]
        });
        await messagesEntry().find('.controlbar-entry-button').trigger('click');
        await flush();
        const row = wrapper!.get('.message-dialog .message-row');
        expect(row.text()).toContain('New update installed: eBlockerOS v4.6.11');
        expect(row.find('.message-content').text()).toBe("New in eBlockerOS 4.6.11: Developer Mode for the eBlocker. Activation runs online against the new license service on the APT host (container eblocker-license-server, standard license FAMLFT with features WOL,BAS,PRO,FAM), which shows a rotating 8-character developer key (HMAC-SHA256 over the current and previous 60-second time step on a bcrypt-protected, rate-limited admin page with HttpOnly/Secure/SameSite=Strict session cookie and no external assets) and issues an Ed25519-signed, device-bound activation token without expiry after entering the key in the settings app (Developer Mode card on the License page, POST /license/api/v1/developer/activate, GET /license/healthz). The token is verified offline with the embedded Ed25519 public key and the device UUID and stored as activation.json (0600 in a 0700 directory) under /opt/eblocker-icap/developer; it survives reboots and package updates, and deactivation, an invalid token or a factory reset tear down all privileged state (SSH off, root locked, debug drop-ins removed). There is no device registry, heartbeat, statistics or server-side deactivation. The new Developer settings page provides the tabs Access, Logs & Debug, Services, Certificates and Tools with root password, SSH toggle/status, authorized SSH keys, live logs (allowlisted sources, 50-500 lines) and debug switches (Squid, Unbound, ICAP log4j2, TLS forwarder, QUIC proxy), allowlisted service restarts, eBlocker CA details/download/regenerate/cache clear as well as ping, traceroute, DNS queries and system status, and the browser web console is a fixed 100x30 PTY running /bin/login over a Jetty WebSocket with a one-time 30-second ticket and a 15-minute idle timeout. Privileged actions use strict allowlisted developer_* helper scripts via script_wrapper; icapserver.service only adds /etc/ssh, /etc/unbound and /etc/systemd/system to ReadWritePaths, and chpasswd/passwd -l root run in transient systemd-run units outside the sandbox. The license admin page is reachable externally at https://apt-eblocker.clawsucht.eu/license/ like the APT updates (GET /license/ redirects with 302 to /license/admin), while LAN IP URLs (https://10.0.17.138/license/admin) are internal test/diagnostic fallbacks only; where OPNsense does not resolve or hairpin the domain internally, a temporary /etc/hosts entry (10.0.17.138 apt-eblocker.clawsucht.eu) is used for internal tests and restored afterwards. All 4.6.10 contents (security hardening with ICAP loopback, systemd profiles, Squid reload/header hiding and sysctl, OpenSSH 10.7p2 backport, DNS over TCP/53 for clients, CoreDNS 0.9-12) as well as 4.6.9/4.6.8/4.6.7/4.6.6/4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included.");
        expect(row.find('a').attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.11');
        expect(row.find('a').attributes('href')).not.toContain('v4.6.10');
        expect(row.find('a button').text()).toBe('More...');
        expect(row.find('.message-content').text()).toContain("Developer Mode for the eBlocker");
        expect(row.find('.message-content').text()).toContain("container eblocker-license-server");
        expect(row.find('.message-content').text()).toContain("standard license FAMLFT with features WOL,BAS,PRO,FAM");
        expect(row.find('.message-content').text()).toContain("rotating 8-character developer key");
        expect(row.find('.message-content').text()).toContain("HMAC-SHA256 over the current and previous 60-second time step");
        expect(row.find('.message-content').text()).toContain("HttpOnly/Secure/SameSite=Strict session cookie");
        expect(row.find('.message-content').text()).toContain("Ed25519-signed, device-bound activation token without expiry");
        expect(row.find('.message-content').text()).toContain("POST /license/api/v1/developer/activate");
        expect(row.find('.message-content').text()).toContain("GET /license/healthz");
        expect(row.find('.message-content').text()).toContain("activation.json (0600 in a 0700 directory)");
        expect(row.find('.message-content').text()).toContain("under /opt/eblocker-icap/developer");
        expect(row.find('.message-content').text()).toContain("no device registry, heartbeat, statistics or server-side deactivation");
        expect(row.find('.message-content').text()).toContain("tabs Access, Logs & Debug, Services, Certificates and Tools");
        expect(row.find('.message-content').text()).toContain("fixed 100x30 PTY running /bin/login over a Jetty WebSocket");
        expect(row.find('.message-content').text()).toContain("one-time 30-second ticket");
        expect(row.find('.message-content').text()).toContain("15-minute idle timeout");
        expect(row.find('.message-content').text()).toContain("strict allowlisted developer_* helper scripts via script_wrapper");
        expect(row.find('.message-content').text()).toContain("https://apt-eblocker.clawsucht.eu/license/");
        expect(row.find('.message-content').text()).toContain("302 to /license/admin");
        expect(row.find('.message-content').text()).toContain("temporary /etc/hosts entry (10.0.17.138 apt-eblocker.clawsucht.eu)");
        expect(row.find('.message-content').text()).toContain("All 4.6.10 contents");
        expect(row.find('.message-content').text()).toContain("CoreDNS 0.9-12");
        expect(row.find('.message-content').text()).not.toContain('New in eBlockerOS 4.6.10');
        expect(row.find('.message-content').text()).not.toContain('security hardening across the local eBlocker services');
    });

    it('hides the messages entry when there are no messages', async () => {
        await start({ messages: [] });
        expect(wrapper!.findAll('.controlbar-entry-button').some((button) => button.text().includes('Messages')))
            .toBe(false);
    });
});
