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

        expect(rows[1].text()).toContain('New update installed: eBlockerOS v4.6.10');
        expect(rows[1].text()).toContain('New in eBlockerOS 4.6.10');
        expect(rows[1].find('.message-content').text()).toBe("New in eBlockerOS 4.6.10: security hardening across the local eBlocker services. The ICAP server now binds exclusively to 127.0.0.1:1344 by default (icapBindAddress, configurable; there are no external ICAP clients, and Squid, the QUIC proxy and the TLS forwarder are all local consumers), and the five core services eblocker-coredns, certvalidator, squid, unbound and icapserver run with systemd hardening profiles: NoNewPrivileges=true, ProtectSystem/ProtectHome/PrivateTmp/ProtectKernel*/RestrictAddressFamilies/CapabilityBoundingSet/ReadWritePaths for the four services, and an NNP-neutral profile for icapserver (NoNewPrivileges=false, ProtectSystem=strict, ProtectHome, PrivateTmp, ProtectControlGroups, minimal capabilities and ReadWritePaths) because systemd 252 implicitly applies PR_SET_NO_NEW_PRIVS for the stricter sandbox directives and the setuid-root script_wrapper helpers would otherwise fail. squid_reconfigure hardens reload handling via systemctl is-active/reload with /run/squid.pid and service fallback instead of pidof/procfs, so mode switches work under restricted capabilities, and hides its version with httpd_suppress_version_string on and reply_header_access Server deny all (via off remains); Unbound hides identity and version with hide-identity/hide-version yes. The new /etc/sysctl.d/90-eblocker-hardening.conf sets kernel.kptr_restrict=1, kernel.yama.ptrace_scope=1, kernel.kexec_load_disabled=1 and net.core.bpf_jit_harden=2 while leaving net.ipv4.conf.all.rp_filter=0 documented for the transparent proxy. The OpenSSH Bookworm backport is updated to 10.7p2 (1:10.7p2-1+deb12u0.eblocker1, 14 packages for amd64/arm64 from pinned Debian-sid sources). eblocker-coredns is rebuilt as 0.9-12 (CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3) with the hardened service unit and Unbound drop-in. The first hardening dev build failed on VM106 in H1 (icapserver startup), H2 (Squid reload) and H3 (Server header); commit 11a81e2d fixed them and the retest passed 140/140, while OpenSSH 10.7p2 passed 41/41 (client/common only, no sshd/port 22) with rollback to 10.6p2. DNS over TCP/53 for clients is fixed as well: firewall NAT rules now redirect client DNS over both UDP and TCP port 53 to CoreDNS 5300 (IPv4 and IPv6), both for direct queries to the eBlocker IP and, with the DNS firewall enabled, for enabled clients' queries to external servers. Direct client TCP/53 queries and the client's TC-bit retry after a large UDP answer work again (previously only UDP/53 was DNATed and direct TCP/53 was refused; pre-existing UDP-only DNAT, field-test feedback 4.6.9). CoreDNS listens on TCP+UDP 5300 and views, domainfilter/filterstats, hosts, blocklists, localzones, cache and forward apply over TCP as well. Upstream TCP fallback (localzones on TC or for TCP clients; CoreDNS forward UDP-with-TCP fallback) already existed and is separate from the client TCP/53 path. The /stats counters only include queries answered by the localzones plugin; connections refused before CoreDNS (for example an unreachable DNS port or refused TCP connection) are not counted. Limits: IPv6 host rules are added dynamically, ::1:53 still has no IPv6 loopback OUTPUT rule (existing boundary), tun33/Tor/VPN views are covered by unit/golden/Go tests but were not live-tested; DoT/DoQ 853 stays blocked and Tor DNSPort 9053 stays UDP-only when the DNS firewall is disabled. The VM106 dev build passed 74/74 checks with clean rollback to 4.6.9. All 4.6.9 contents (local DNS zones with per-zone forwarding, CoreDNS localzones plugin, admin API/backup/diagnostics and the Local DNS zones UI tab), 4.6.8 (Controlbar readable/decoded/masked blocked URLs, Squid missing_content_type ACL fix), 4.6.7 (download protection gate through Squid RESPMOD/QUIC, Controlbar blocked-request details), 4.6.6 (WebSocket/WebTransport handshake fix) and 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included");
        expect(rows[1].find('.message-date').text()).toBe('Dec 11, 2026');
        expect(rows[1].find('a').attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.10');
        expect(rows[1].find('a').attributes('href')).not.toContain('v4.6.9');
        expect(rows[1].find('a').attributes('target')).toBe('_blank');
        expect(rows[1].find('a').attributes('rel')).toBe('noopener noreferrer');
        expect(rows[1].find('.message-content').text()).toContain('security hardening across the local eBlocker services');
        expect(rows[1].find('.message-content').text()).toContain('binds exclusively to 127.0.0.1:1344 by default (icapBindAddress');
        expect(rows[1].find('.message-content').text()).toContain('NNP-neutral profile for icapserver');
        expect(rows[1].find('.message-content').text()).toContain('systemd 252 implicitly applies PR_SET_NO_NEW_PRIVS');
        expect(rows[1].find('.message-content').text()).toContain('setuid-root script_wrapper helpers would otherwise fail');
        expect(rows[1].find('.message-content').text()).toContain('systemctl is-active/reload with /run/squid.pid and service fallback instead of pidof/procfs');
        expect(rows[1].find('.message-content').text()).toContain('httpd_suppress_version_string on and reply_header_access Server deny all');
        expect(rows[1].find('.message-content').text()).toContain('hide-identity/hide-version yes');
        expect(rows[1].find('.message-content').text()).toContain('/etc/sysctl.d/90-eblocker-hardening.conf');
        expect(rows[1].find('.message-content').text()).toContain('kernel.kptr_restrict=1, kernel.yama.ptrace_scope=1, kernel.kexec_load_disabled=1 and net.core.bpf_jit_harden=2');
        expect(rows[1].find('.message-content').text()).toContain('net.ipv4.conf.all.rp_filter=0');
        expect(rows[1].find('.message-content').text()).toContain('OpenSSH Bookworm backport is updated to 10.7p2');
        expect(rows[1].find('.message-content').text()).toContain('1:10.7p2-1+deb12u0.eblocker1');
        expect(rows[1].find('.message-content').text()).toContain('eblocker-coredns is rebuilt as 0.9-12');
        expect(rows[1].find('.message-content').text()).toContain('CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3');
        expect(rows[1].find('.message-content').text()).toContain('The first hardening dev build failed on VM106 in H1 (icapserver startup), H2 (Squid reload) and H3 (Server header)');
        expect(rows[1].find('.message-content').text()).toContain('commit 11a81e2d fixed them and the retest passed 140/140');
        expect(rows[1].find('.message-content').text()).toContain('OpenSSH 10.7p2 passed 41/41 (client/common only, no sshd/port 22) with rollback to 10.6p2');
        expect(rows[1].find('.message-content').text()).toContain('DNS over TCP/53 for clients is fixed as well');
        expect(rows[1].find('.message-content').text()).toContain('redirect client DNS over both UDP and TCP port 53 to CoreDNS 5300 (IPv4 and IPv6)');
        expect(rows[1].find('.message-content').text()).toContain('Direct client TCP/53 queries and the client\'s TC-bit retry after a large UDP answer work again');
        expect(rows[1].find('.message-content').text()).toContain('pre-existing UDP-only DNAT, field-test feedback 4.6.9');
        expect(rows[1].find('.message-content').text()).toContain('Upstream TCP fallback');
        expect(rows[1].find('.message-content').text()).toContain('connections refused before CoreDNS');
        expect(rows[1].find('.message-content').text()).toContain('The VM106 dev build passed 74/74 checks with clean rollback to 4.6.9');
        expect(rows[1].find('.message-content').text()).toContain('All 4.6.9 contents (local DNS zones with per-zone forwarding, CoreDNS localzones plugin, admin API/backup/diagnostics and the Local DNS zones UI tab)');
        expect(rows[1].find('.message-content').text()).toContain('4.6.8 (Controlbar readable/decoded/masked blocked URLs, Squid missing_content_type ACL fix)');
        expect(rows[1].find('.message-content').text()).toContain('4.6.7 (download protection gate through Squid RESPMOD/QUIC, Controlbar blocked-request details)');
        expect(rows[1].find('.message-content').text()).not.toContain('New in eBlockerOS 4.6.9');
        expect(rows[1].find('.message-content').text()).not.toContain('local DNS zones can now be forwarded per zone to a resolver in your local network');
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
                    context: { version: '4.6.10' },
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

    it('renders the German 4.6.10 release-notes message with GitHub release link', async () => {
        await start({
            language: 'de',
            messages: [
                {
                    id: 9,
                    titleKey: 'MESSAGE_RELEASE_NOTES_TITLE',
                    contentKey: 'MESSAGE_RELEASE_NOTES_CONTENT',
                    actionButtonLabelKey: 'MESSAGE_RELEASE_NOTES_LABEL',
                    actionButtonUrlKey: 'MESSAGE_RELEASE_NOTES_URL',
                    context: { versionMajorMinor: '4-6', version: '4.6.10' },
                    date: '2026-12-11T09:39:51.667Z',
                    showDoNotShowAgain: true,
                    messageSeverity: 'INFO'
                }
            ]
        });
        await messagesEntry().find('.controlbar-entry-button').trigger('click');
        await flush();
        const row = wrapper!.get('.message-dialog .message-row');
        expect(row.text()).toContain('Neues Update installiert: eBlockerOS v4.6.10');
        expect(row.find('.message-content').text()).toBe("Neu in eBlockerOS 4.6.10: Sicherheits-Härtung der lokalen eBlocker-Dienste. Der ICAP-Server bindet standardmäßig ausschließlich an 127.0.0.1:1344 (icapBindAddress, konfigurierbar; es gibt keine externen ICAP-Clients, und Squid, QUIC-Proxy sowie TLS-Forwarder sind alle lokale Konsumenten), und die fünf Kerndienste eblocker-coredns, certvalidator, squid, unbound und icapserver laufen mit systemd-Härtungsprofilen: NoNewPrivileges=true, ProtectSystem/ProtectHome/PrivateTmp/ProtectKernel*/RestrictAddressFamilies/CapabilityBoundingSet/ReadWritePaths für die vier Dienste und ein NNP-neutrales Profil für icapserver (NoNewPrivileges=false, ProtectSystem=strict, ProtectHome, PrivateTmp, ProtectControlGroups, minimale Capabilities und ReadWritePaths), weil systemd 252 bei den strengeren Sandbox-Direktiven implizit PR_SET_NO_NEW_PRIVS setzt und die setuid-root script_wrapper-Helfer sonst scheitern. squid_reconfigure härtet die Reload-Behandlung über systemctl is-active/reload mit /run/squid.pid- und service-Fallback statt pidof/procfs, sodass Moduswechsel unter eingeschränkten Capabilities funktionieren, und verbirgt seine Version mit httpd_suppress_version_string on und reply_header_access Server deny all (via off bleibt); Unbound verbirgt Identität und Version mit hide-identity/hide-version yes. Die neue /etc/sysctl.d/90-eblocker-hardening.conf setzt kernel.kptr_restrict=1, kernel.yama.ptrace_scope=1, kernel.kexec_load_disabled=1 und net.core.bpf_jit_harden=2, während net.ipv4.conf.all.rp_filter=0 für den transparenten Proxy dokumentiert unverändert bleibt. Der OpenSSH-Bookworm-Backport ist auf 10.7p2 aktualisiert (1:10.7p2-1+deb12u0.eblocker1, 14 Pakete für amd64/arm64 aus gepinnten Debian-sid-Quellen). eblocker-coredns wird als 0.9-12 neu gebaut (CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3) mit gehärteter Service-Unit und Unbound-Drop-in. Der erste Härtungs-Dev-Build scheiterte auf VM106 an H1 (icapserver-Start), H2 (Squid-Reload) und H3 (Server-Header); Commit 11a81e2d behob alle drei, der Retest bestand 140/140, OpenSSH 10.7p2 bestand 41/41 (nur Client/Common, kein sshd/Port 22) mit Rollback auf 10.6p2. DNS über TCP/53 für Clients ist ebenfalls behoben: Firewall-NAT-Regeln leiten Client-DNS jetzt über UDP und TCP Port 53 an CoreDNS 5300 um (IPv4 und IPv6), für direkte Anfragen an die eBlocker-IP und, bei aktivierter DNS-Firewall, für Anfragen aktivierter Clients an externe Server. Direkte Client-TCP/53-Anfragen und der TC-Bit-Retry des Clients nach einer großen UDP-Antwort funktionieren wieder (zuvor wurde nur UDP/53 per DNAT umgeleitet und direkte TCP/53-Verbindungen wurden abgewiesen; vorbestehendes UDP-only-DNAT, Feldtest-Feedback 4.6.9). CoreDNS lauscht auf TCP+UDP 5300, und Views, domainfilter/filterstats, hosts, Blocklisten, localzones, Cache und forward gelten auch über TCP. Der Upstream-TCP-Fallback (localzones bei TC oder für TCP-Clients; CoreDNS-forward UDP-mit-TCP-Fallback) existierte bereits und ist vom Client-TCP/53-Pfad getrennt. Die /stats-Zähler erfassen nur vom localzones-Plugin beantwortete Anfragen; vor CoreDNS abgewiesene Verbindungen (z. B. nicht erreichbarer DNS-Port oder abgelehnte TCP-Verbindung) werden nicht gezählt. Grenzen: IPv6-Hostregeln werden dynamisch ergänzt, ::1:53 hat weiterhin keine IPv6-Loopback-OUTPUT-Regel (bestehende Grenze), tun33-/Tor-/VPN-Views sind durch Unit-/Golden-/Go-Tests abgedeckt, aber nicht live getestet; DoT/DoQ 853 bleibt gesperrt und Tor-DNSPort 9053 bleibt bei deaktivierter DNS-Firewall UDP-only. Der VM106-Dev-Build bestand 74/74 Checks mit sauberem Rollback auf 4.6.9. Alle 4.6.9-Inhalte (Lokale DNS-Zonen mit zonenbezogener Weiterleitung, CoreDNS-Plugin localzones, Admin-API/Backup/Diagnose und UI-Tab „Lokale DNS-Zonen“), 4.6.8 (Controlbar blockierte Aufrufe lesbar/dekodiert/maskiert, Squid-ACL missing_content_type), 4.6.7 (Downloadschutz-Gate über Squid RESPMOD/QUIC, Controlbar-Detailanzeige blockierter URLs), 4.6.6 (WebSocket-/WebTransport-Handshake-Fix) sowie 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1-Inhalte bleiben enthalten");
        expect(row.find('a').attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.10');
        expect(row.find('a').attributes('href')).not.toContain('v4.6.9');
        expect(row.find('a button').text()).toBe('Mehr...');
        expect(row.find('.message-content').text()).toContain('Sicherheits-Härtung der lokalen eBlocker-Dienste');
        expect(row.find('.message-content').text()).toContain('bindet standardmäßig ausschließlich an 127.0.0.1:1344 (icapBindAddress');
        expect(row.find('.message-content').text()).toContain('NNP-neutrales Profil für icapserver');
        expect(row.find('.message-content').text()).toContain('systemd 252 bei den strengeren Sandbox-Direktiven implizit PR_SET_NO_NEW_PRIVS setzt');
        expect(row.find('.message-content').text()).toContain('setuid-root script_wrapper-Helfer sonst scheitern');
        expect(row.find('.message-content').text()).toContain('systemctl is-active/reload mit /run/squid.pid- und service-Fallback statt pidof/procfs');
        expect(row.find('.message-content').text()).toContain('httpd_suppress_version_string on und reply_header_access Server deny all');
        expect(row.find('.message-content').text()).toContain('hide-identity/hide-version yes');
        expect(row.find('.message-content').text()).toContain('/etc/sysctl.d/90-eblocker-hardening.conf');
        expect(row.find('.message-content').text()).toContain('kernel.kptr_restrict=1, kernel.yama.ptrace_scope=1, kernel.kexec_load_disabled=1 und net.core.bpf_jit_harden=2');
        expect(row.find('.message-content').text()).toContain('net.ipv4.conf.all.rp_filter=0');
        expect(row.find('.message-content').text()).toContain('OpenSSH-Bookworm-Backport ist auf 10.7p2 aktualisiert');
        expect(row.find('.message-content').text()).toContain('1:10.7p2-1+deb12u0.eblocker1');
        expect(row.find('.message-content').text()).toContain('eblocker-coredns wird als 0.9-12 neu gebaut');
        expect(row.find('.message-content').text()).toContain('CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3');
        expect(row.find('.message-content').text()).toContain('Der erste Härtungs-Dev-Build scheiterte auf VM106 an H1 (icapserver-Start), H2 (Squid-Reload) und H3 (Server-Header)');
        expect(row.find('.message-content').text()).toContain('Commit 11a81e2d behob alle drei, der Retest bestand 140/140');
        expect(row.find('.message-content').text()).toContain('OpenSSH 10.7p2 bestand 41/41 (nur Client/Common, kein sshd/Port 22) mit Rollback auf 10.6p2');
        expect(row.find('.message-content').text()).toContain('DNS über TCP/53 für Clients ist ebenfalls behoben');
        expect(row.find('.message-content').text()).toContain('leiten Client-DNS jetzt über UDP und TCP Port 53 an CoreDNS 5300 um (IPv4 und IPv6)');
        expect(row.find('.message-content').text()).toContain('Direkte Client-TCP/53-Anfragen und der TC-Bit-Retry des Clients nach einer großen UDP-Antwort funktionieren wieder');
        expect(row.find('.message-content').text()).toContain('vorbestehendes UDP-only-DNAT, Feldtest-Feedback 4.6.9');
        expect(row.find('.message-content').text()).toContain('Der Upstream-TCP-Fallback');
        expect(row.find('.message-content').text()).toContain('vor CoreDNS abgewiesene Verbindungen');
        expect(row.find('.message-content').text()).toContain('Der VM106-Dev-Build bestand 74/74 Checks mit sauberem Rollback auf 4.6.9');
        expect(row.find('.message-content').text()).toContain('Alle 4.6.9-Inhalte (Lokale DNS-Zonen mit zonenbezogener Weiterleitung, CoreDNS-Plugin localzones, Admin-API/Backup/Diagnose und UI-Tab „Lokale DNS-Zonen“)');
        expect(row.find('.message-content').text()).toContain('4.6.8 (Controlbar blockierte Aufrufe lesbar/dekodiert/maskiert, Squid-ACL missing_content_type)');
        expect(row.find('.message-content').text()).not.toContain('Neu in eBlockerOS 4.6.9');
        expect(row.find('.message-content').text()).not.toContain('Lokale DNS-Zonen lassen sich jetzt je Zone gezielt an einen Resolver im lokalen Netz weiterleiten');
        expect(row.find('a').attributes('href')).not.toContain('v4.6.9');
    });

    it('renders the English 4.6.10 patch release-notes message with GitHub release link', async () => {
        await start({
            messages: [
                {
                    id: 10,
                    titleKey: 'MESSAGE_PATCH_RELEASE_NOTES_TITLE',
                    contentKey: 'MESSAGE_PATCH_RELEASE_NOTES_CONTENT',
                    actionButtonLabelKey: 'MESSAGE_PATCH_RELEASE_NOTES_LABEL',
                    actionButtonUrlKey: 'MESSAGE_PATCH_RELEASE_NOTES_URL',
                    context: { versionMajorMinor: '4-6', version: '4.6.10' },
                    date: '2026-12-24T00:00:00.000Z',
                    showDoNotShowAgain: true,
                    messageSeverity: 'INFO'
                }
            ]
        });
        await messagesEntry().find('.controlbar-entry-button').trigger('click');
        await flush();
        const row = wrapper!.get('.message-dialog .message-row');
        expect(row.text()).toContain('New update installed: eBlockerOS v4.6.10');
        expect(row.find('.message-content').text()).toBe("New in eBlockerOS 4.6.10: security hardening across the local eBlocker services. The ICAP server now binds exclusively to 127.0.0.1:1344 by default (icapBindAddress, configurable; there are no external ICAP clients, and Squid, the QUIC proxy and the TLS forwarder are all local consumers), and the five core services eblocker-coredns, certvalidator, squid, unbound and icapserver run with systemd hardening profiles: NoNewPrivileges=true, ProtectSystem/ProtectHome/PrivateTmp/ProtectKernel*/RestrictAddressFamilies/CapabilityBoundingSet/ReadWritePaths for the four services, and an NNP-neutral profile for icapserver (NoNewPrivileges=false, ProtectSystem=strict, ProtectHome, PrivateTmp, ProtectControlGroups, minimal capabilities and ReadWritePaths) because systemd 252 implicitly applies PR_SET_NO_NEW_PRIVS for the stricter sandbox directives and the setuid-root script_wrapper helpers would otherwise fail. squid_reconfigure hardens reload handling via systemctl is-active/reload with /run/squid.pid and service fallback instead of pidof/procfs, so mode switches work under restricted capabilities, and hides its version with httpd_suppress_version_string on and reply_header_access Server deny all (via off remains); Unbound hides identity and version with hide-identity/hide-version yes. The new /etc/sysctl.d/90-eblocker-hardening.conf sets kernel.kptr_restrict=1, kernel.yama.ptrace_scope=1, kernel.kexec_load_disabled=1 and net.core.bpf_jit_harden=2 while leaving net.ipv4.conf.all.rp_filter=0 documented for the transparent proxy. The OpenSSH Bookworm backport is updated to 10.7p2 (1:10.7p2-1+deb12u0.eblocker1, 14 packages for amd64/arm64 from pinned Debian-sid sources). eblocker-coredns is rebuilt as 0.9-12 (CoreDNS 1.15.0 / Go 1.27.5 / go-redis 9.6.3) with the hardened service unit and Unbound drop-in. The first hardening dev build failed on VM106 in H1 (icapserver startup), H2 (Squid reload) and H3 (Server header); commit 11a81e2d fixed them and the retest passed 140/140, while OpenSSH 10.7p2 passed 41/41 (client/common only, no sshd/port 22) with rollback to 10.6p2. DNS over TCP/53 for clients is fixed as well: firewall NAT rules now redirect client DNS over both UDP and TCP port 53 to CoreDNS 5300 (IPv4 and IPv6), both for direct queries to the eBlocker IP and, with the DNS firewall enabled, for enabled clients' queries to external servers. Direct client TCP/53 queries and the client's TC-bit retry after a large UDP answer work again (previously only UDP/53 was DNATed and direct TCP/53 was refused; pre-existing UDP-only DNAT, field-test feedback 4.6.9). CoreDNS listens on TCP+UDP 5300 and views, domainfilter/filterstats, hosts, blocklists, localzones, cache and forward apply over TCP as well. Upstream TCP fallback (localzones on TC or for TCP clients; CoreDNS forward UDP-with-TCP fallback) already existed and is separate from the client TCP/53 path. The /stats counters only include queries answered by the localzones plugin; connections refused before CoreDNS (for example an unreachable DNS port or refused TCP connection) are not counted. Limits: IPv6 host rules are added dynamically, ::1:53 still has no IPv6 loopback OUTPUT rule (existing boundary), tun33/Tor/VPN views are covered by unit/golden/Go tests but were not live-tested; DoT/DoQ 853 stays blocked and Tor DNSPort 9053 stays UDP-only when the DNS firewall is disabled. The VM106 dev build passed 74/74 checks with clean rollback to 4.6.9. All 4.6.9 contents (local DNS zones with per-zone forwarding, CoreDNS localzones plugin, admin API/backup/diagnostics and the Local DNS zones UI tab), 4.6.8 (Controlbar readable/decoded/masked blocked URLs, Squid missing_content_type ACL fix), 4.6.7 (download protection gate through Squid RESPMOD/QUIC, Controlbar blocked-request details), 4.6.6 (WebSocket/WebTransport handshake fix) and 4.6.5/4.6.4/4.6.3/4.6.2/4.6.1 contents remain included");
        expect(row.find('a').attributes('href')).toBe('https://github.com/shedowe19/eblocker/releases/tag/v4.6.10');
        expect(row.find('a').attributes('href')).not.toContain('v4.6.9');
        expect(row.find('a button').text()).toBe('More...');
        expect(row.find('.message-content').text()).toContain('security hardening across the local eBlocker services');
        expect(row.find('.message-content').text()).toContain('binds exclusively to 127.0.0.1:1344 by default (icapBindAddress');
        expect(row.find('.message-content').text()).toContain('NNP-neutral profile for icapserver');
        expect(row.find('.message-content').text()).toContain('systemctl is-active/reload with /run/squid.pid and service fallback instead of pidof/procfs');
        expect(row.find('.message-content').text()).toContain('httpd_suppress_version_string on and reply_header_access Server deny all');
        expect(row.find('.message-content').text()).toContain('hide-identity/hide-version yes');
        expect(row.find('.message-content').text()).toContain('kernel.kptr_restrict=1, kernel.yama.ptrace_scope=1, kernel.kexec_load_disabled=1 and net.core.bpf_jit_harden=2');
        expect(row.find('.message-content').text()).toContain('OpenSSH Bookworm backport is updated to 10.7p2');
        expect(row.find('.message-content').text()).toContain('1:10.7p2-1+deb12u0.eblocker1');
        expect(row.find('.message-content').text()).toContain('eblocker-coredns is rebuilt as 0.9-12');
        expect(row.find('.message-content').text()).toContain('The first hardening dev build failed on VM106 in H1 (icapserver startup), H2 (Squid reload) and H3 (Server header)');
        expect(row.find('.message-content').text()).toContain('commit 11a81e2d fixed them and the retest passed 140/140');
        expect(row.find('.message-content').text()).toContain('OpenSSH 10.7p2 passed 41/41 (client/common only, no sshd/port 22) with rollback to 10.6p2');
        expect(row.find('.message-content').text()).toContain('DNS over TCP/53 for clients is fixed as well');
        expect(row.find('.message-content').text()).toContain('redirect client DNS over both UDP and TCP port 53 to CoreDNS 5300 (IPv4 and IPv6)');
        expect(row.find('.message-content').text()).toContain('Direct client TCP/53 queries and the client\'s TC-bit retry after a large UDP answer work again');
        expect(row.find('.message-content').text()).toContain('pre-existing UDP-only DNAT, field-test feedback 4.6.9');
        expect(row.find('.message-content').text()).toContain('Upstream TCP fallback');
        expect(row.find('.message-content').text()).toContain('connections refused before CoreDNS');
        expect(row.find('.message-content').text()).toContain('The VM106 dev build passed 74/74 checks with clean rollback to 4.6.9');
        expect(row.find('.message-content').text()).toContain('All 4.6.9 contents (local DNS zones with per-zone forwarding, CoreDNS localzones plugin, admin API/backup/diagnostics and the Local DNS zones UI tab)');
        expect(row.find('.message-content').text()).toContain('4.6.8 (Controlbar readable/decoded/masked blocked URLs, Squid missing_content_type ACL fix)');
        expect(row.find('.message-content').text()).not.toContain('New in eBlockerOS 4.6.9');
        expect(row.find('.message-content').text()).not.toContain('local DNS zones can now be forwarded per zone to a resolver in your local network');
        expect(row.find('a').attributes('href')).not.toContain('v4.6.9');
    });

    it('hides the messages entry when there are no messages', async () => {
        await start({ messages: [] });
        expect(wrapper!.findAll('.controlbar-entry-button').some((button) => button.text().includes('Messages')))
            .toBe(false);
    });
});
