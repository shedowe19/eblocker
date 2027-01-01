import { describe, expect, it } from 'vitest';
import { mount } from '@vue/test-utils';
import TorProbeResult from '../settings/components/doctor/TorProbeResult.vue';
import { makeStatisticsTestContext, provideSettings } from './statistics-test-helpers';

function baseCapabilities() {
    return {
        pathProbe: true,
        strictAbortProbe: true,
        localGeoIp: true,
        controlProtocol: true,
        deviceBoundLeakProbe: false,
        torTcpEgressProbe: false,
        strictModeEnforcement: true
    };
}

function strictBase(overrides: Record<string, any> = {}) {
    return {
        executed: true,
        interrupted: true,
        restored: true,
        restoreVerified: true,
        previousDisableNetwork: null,
        interruptMethod: 'SETCONF DisableNetwork=1',
        interruptScope: 'global',
        ipv4NoDirectAnswer: true,
        ipv6NoDirectAnswer: true,
        directAnswerDetected: false,
        hostDirectEgressDetected: false,
        strictModeEnforced: false,
        strictState: 'outage',
        strictRestoreVerified: true,
        ipv6Unsupported: false,
        deviceBoundLeakProbe: false,
        passed: false,
        result: 'strict_mode_not_enforced',
        reason: 'strict_mode_not_enforced',
        timedOut: false,
        aborted: false,
        ...overrides
    };
}

function strictRow(overrides: Record<string, any> = {}) {
    return {
        phase: 'strict_abort',
        family: 'ipv4',
        target: 'ipv4.eblocker.org',
        method: 'tor_dns',
        scope: 'tor_path',
        outcome: 'blocked',
        at: '2027-01-01T09:59:01Z',
        latencyMs: 2000,
        durationMs: 2000,
        directAnswer: false,
        reason: 'timeout',
        detailKey: 'adminconsole.doctor.tor.probe.detail.timeout',
        ...overrides
    };
}

function strictResult(overrides: Record<string, any> = {}) {
    return {
        kind: 'tor-probe',
        mode: 'strict-abort',
        deviceId: 'device:1',
        startedAt: '2027-01-01T09:59:00Z',
        finishedAt: '2027-01-01T09:59:04Z',
        durationMs: 4000,
        aborted: false,
        abortSupported: true,
        timedOut: false,
        tlsQuicBypassNoteKey: 'adminconsole.doctor.tor.note.tlsQuicBypass',
        notes: ['strict_abort_interrupts_tor_globally'],
        capabilities: baseCapabilities(),
        strictMode: {
            deviceId: 'device:1', supported: true, available: true, enabled: true, enforced: false, failClosed: false,
            reason: 'enforcement_pending', noteKey: 'adminconsole.doctor.tor.strictMode.enforcementPending',
            state: 'active', blocks: { ipv4: false, ipv6: false, quic: false, lan: false }, plannedBlocks: []
        },
        device: { id: 'device:1', usesTor: true, state: 'routed' },
        rows: [
            strictRow(),
            strictRow({ family: 'ipv6', target: 'ipv6.eblocker.org', outcome: 'direct', directAnswer: true, reason: 'unexpected_answer', detailKey: 'adminconsole.doctor.tor.probe.detail.unexpected_answer', addresses: ['198.51.100.99'] })
        ],
        strictAbort: strictBase(),
        torEvent: { stage: 'TOR', decision: 'strict_abort_strict_mode_not_enforced' },
        ...overrides
    };
}

function mountResult(result: Record<string, unknown>, extra: Record<string, any> = {}) {
    const testCtx = makeStatisticsTestContext(extra.language ? { language: extra.language } : {});
    const wrapper = mount(TorProbeResult, {
        props: { result, resultLinks: extra.resultLinks || null },
        global: provideSettings(testCtx.ctx),
        attachTo: document.body
    });
    return { wrapper, ...testCtx };
}

function flatText(wrapper: any): string {
    return wrapper.text().replace(/\s+/g, ' ').trim();
}

describe('TorProbeResult', () => {
    it('renders path probe rows with all outcome types, latency, TLS/QUIC note, limitations, event and deep link', () => {
        const rows = [
            { phase: 'path', family: 'ipv4', target: 'ipv4.eblocker.org', method: 'tor_dns', scope: 'tor_path', outcome: 'over_tor', at: '2027-01-01T09:59:01Z', latencyMs: 42, directAnswer: false, addresses: ['198.51.100.10'] },
            { phase: 'path', family: 'ipv4', target: 'ipv4.eblocker.org', method: 'direct_host', scope: 'host', outcome: 'direct', at: '2027-01-01T09:59:01Z', latencyMs: 12, directAnswer: true },
            { phase: 'path', family: 'ipv6', target: 'ipv6.eblocker.org', method: 'tor_dns', scope: 'tor_path', outcome: 'blocked', at: '2027-01-01T09:59:02Z', latencyMs: 2000, directAnswer: false, reason: 'timeout', detailKey: 'adminconsole.doctor.tor.probe.detail.timeout' },
            { phase: 'path', family: 'ipv6', target: 'ipv6.eblocker.org', method: 'direct_host', scope: 'host', outcome: 'unsupported', at: '2027-01-01T09:59:02Z', directAnswer: false, reason: 'ipv6_unavailable', detailKey: 'adminconsole.doctor.tor.probe.detail.ipv6_unavailable' },
            { phase: 'path', family: 'ipv6', target: 'ipv6.eblocker.org', method: 'tor_dns', scope: 'tor_path', outcome: 'failed', at: '2027-01-01T09:59:02Z', directAnswer: false, reason: 'servfail', detailKey: 'adminconsole.doctor.tor.probe.detail.servfail' }
        ];
        const result = {
            kind: 'tor-probe',
            mode: 'path',
            deviceId: 'device:1',
            startedAt: '2027-01-01T09:59:00Z',
            finishedAt: '2027-01-01T09:59:02Z',
            durationMs: 1500,
            aborted: false,
            abortSupported: true,
            timedOut: false,
            tlsQuicBypassNoteKey: 'adminconsole.doctor.tor.note.tlsQuicBypass',
            notes: ['device_not_using_tor', 'ipv6_not_carried_by_tor'],
            capabilities: baseCapabilities(),
            latency: {
                measured: true,
                lastProbe: { at: '2027-01-01T09:59:01Z', latencyMs: 42, target: 'ipv4.eblocker.org', family: 'ipv4', method: 'tor_dns', outcome: 'over_tor', success: true, runId: 'run-1' },
                messageKey: null
            },
            device: { id: 'device:1', usesTor: false, state: 'not_routed' },
            rows,
            torEvent: { stage: 'TOR', decision: 'probe_ipv4_over_tor_ipv6_failed', latencyMs: 42 }
        };
        const { wrapper } = mountResult(result, {
            resultLinks: { tor: '/settings/#!/doctor?tab=tor&deviceId=device%3A1' }
        });
        const text = flatText(wrapper);
        expect(wrapper.get('[data-tor-probe-result]').attributes('data-tor-probe-mode')).toBe('path');
        expect(wrapper.get('[data-tor-probe-mode-label]').text()).toBe('Path check (IPv4/IPv6)');
        expect(wrapper.get('[data-tor-probe-device]').attributes('data-tor-probe-uses-tor')).toBe('false');
        expect(wrapper.get('[data-tor-probe-device]').text()).toContain('Device uses Tor: No');
        expect(wrapper.get('[data-tor-probe-device]').text()).toContain('Not routed through Tor');
        expect(wrapper.get('[data-tor-probe-result]').text()).toContain('1500 ms');

        const rowEls = wrapper.findAll('[data-tor-probe-row]');
        expect(rowEls).toHaveLength(5);
        expect(rowEls.map((row) => row.attributes('data-tor-probe-outcome'))).toEqual(['over_tor', 'direct', 'blocked', 'unsupported', 'failed']);
        expect(rowEls[0].get('[data-tor-row-outcome]').text()).toBe('Over Tor');
        expect(rowEls[0].get('[data-tor-row-family]').text()).toBe('IPv4');
        expect(rowEls[0].get('[data-tor-row-addresses]').text()).toContain('198.51.100.10');
        expect(rowEls[1].get('[data-tor-row-outcome]').text()).toBe('Direct (unexpected)');
        expect(rowEls[1].find('[data-tor-row-direct-answer]').exists()).toBe(true);
        expect(rowEls[2].get('[data-tor-row-detail]').text()).toContain('Timeout');
        expect(rowEls[3].get('[data-tor-row-detail]').text()).toContain('IPv6 unavailable');
        expect(rowEls[4].get('[data-tor-row-detail]').text()).toContain('DNS server failure');
        expect(wrapper.find('[data-tor-row-latency]').exists()).toBe(true);
        expect(text).not.toContain('over_tor');
        expect(text).not.toContain('unsupported');
        expect(text).not.toContain('adminconsole.doctor.tor');
        expect(text).not.toContain('not_routed');

        expect(wrapper.get('[data-tor-probe-tls-quic-note]').text()).toContain('TLS-forwarder and QUIC-proxy traffic bypasses Tor inspection');
        expect(wrapper.get('[data-tor-probe-latency]').text()).toContain('42 ms');
        expect(wrapper.get('[data-tor-probe-latency]').text()).toContain('ipv4.eblocker.org');
        expect(wrapper.get('[data-tor-probe-note="device_not_using_tor"]').text()).toContain('not routed through Tor');
        expect(wrapper.get('[data-tor-probe-note="ipv6_not_carried_by_tor"]').text()).toContain('IPv6 traffic is not carried by Tor');
        expect(wrapper.get('[data-tor-probe-limitations]').text()).toContain('Device-bound leak probe');
        expect(wrapper.get('[data-tor-probe-limitations]').text()).toContain('Local Tor TCP egress probe');
        expect(wrapper.get('[data-tor-probe-limitations]').text()).not.toContain('Strict-mode enforcement');
        const caps = wrapper.get('[data-tor-probe-capabilities]');
        expect(caps.get('[data-tor-probe-capability="strictModeEnforcement"]').text()).toContain('Yes');
        expect(caps.get('[data-tor-probe-capability="deviceBoundLeakProbe"]').text()).toContain('No');
        expect(caps.get('[data-tor-probe-capability="torTcpEgressProbe"]').text()).toContain('No');
        expect(rowEls[0].get('[data-tor-row-no-direct-answer]').text()).toBe('No direct answer');
        expect(wrapper.get('[data-tor-probe-tor-event]').text()).toContain('Path check: IPv4 Over Tor, IPv6 Failed');
        expect(wrapper.get('[data-tor-probe-open-tor]').attributes('href')).toBe('#!/doctor?tab=tor&deviceId=device%3A1');
        wrapper.unmount();
    });

    it('renders strict-abort result with global interrupt note, not-enforced banner, verified restore and direct answer warning', () => {
        const { wrapper } = mountResult(strictResult());
        const text = flatText(wrapper);
        expect(wrapper.get('[data-tor-probe-result]').attributes('data-tor-probe-mode')).toBe('strict-abort');
        expect(wrapper.get('[data-tor-probe-mode-label]').text()).toBe('Strict-mode abort check');
        expect(wrapper.get('[data-tor-strict-global-note]').text()).toContain('interrupts Tor globally for all devices');
        expect(wrapper.get('[data-tor-strict-result]').attributes('data-tor-strict-result-value')).toBe('strict_mode_not_enforced');
        expect(wrapper.get('[data-tor-strict-result-label]').text()).toBe('Strict mode not enforced');
        expect(wrapper.get('[data-tor-strict-not-enforced]').text()).toContain('does not prove leak protection');
        expect(wrapper.get('[data-tor-strict-restore]').attributes('data-tor-strict-restore-state')).toBe('verified');
        expect(wrapper.get('[data-tor-strict-restore]').text()).toBe('Tor runtime state restored and verified.');
        expect(wrapper.get('[data-tor-strict-scope]').attributes('data-tor-strict-scope-value')).toBe('global');
        expect(wrapper.get('[data-tor-strict-scope]').text()).toBe('Global (all devices)');
        expect(wrapper.get('[data-tor-strict-ipv4]').text()).toBe('Yes');
        expect(wrapper.get('[data-tor-strict-direct-detected]').text()).toBe('No');
        expect(wrapper.get('[data-tor-strict-mode-enforced]').text()).toBe('No');
        expect(wrapper.get('[data-tor-strict-passed]').text()).toBe('No');
        expect(wrapper.get('[data-tor-strict-restored]').text()).toBe('Yes');
        expect(wrapper.get('[data-tor-strict-restore-verified]').text()).toBe('Yes');
        expect(wrapper.get('[data-tor-strict-previous]').text()).toBe('not set');
        expect(wrapper.findAll('[data-tor-probe-row][data-tor-probe-phase="strict_abort"]')).toHaveLength(2);
        expect(wrapper.get('[data-tor-row-direct-answer]').text()).toBe('Unexpected direct answer');
        expect(wrapper.get('[data-tor-probe-tor-event]').text()).toContain('Strict-mode abort: Strict mode not enforced');
        expect(text).not.toContain('strict_mode_not_enforced');
        expect(text).not.toContain('tor_path');
        wrapper.unmount();
    });

    it('shows a restore failure error and retry guard notice honestly', () => {
        const result = strictResult({
            strictAbort: strictBase({
                restored: false,
                restoreVerified: false,
                restoreError: 'restore_failed',
                result: 'restore_failed',
                reason: 'restore_failed',
                passed: false,
                strictModeEnforced: false
            }),
            torEvent: { stage: 'TOR', decision: 'strict_abort_restore_failed' }
        });
        const { wrapper } = mountResult(result);
        expect(wrapper.get('[data-tor-strict-result]').attributes('data-tor-strict-result-value')).toBe('restore_failed');
        expect(wrapper.get('[data-tor-strict-result-label]').text()).toBe('Restore failed');
        expect(wrapper.get('[data-tor-strict-restore]').attributes('data-tor-strict-restore-state')).toBe('failed');
        expect(wrapper.get('[data-tor-strict-restore]').text()).toContain('Tor may still be interrupted');
        expect(wrapper.get('[data-tor-strict-restore]').text()).toContain('abort guard remains active');
        expect(wrapper.get('[data-tor-restore-error]').text()).toContain('Restore error: Restore failed');
        expect(wrapper.get('[data-tor-strict-restored]').text()).toBe('No');
        expect(wrapper.get('[data-tor-strict-restore-verified]').text()).toBe('No');
        expect(wrapper.find('[data-tor-strict-not-enforced]').exists()).toBe(true);
        expect(wrapper.get('[data-tor-probe-tor-event]').text()).toContain('Strict-mode abort: Restore failed');
        wrapper.unmount();
    });

    it('labels unsupported strict-abort checks as not executed without a restore error and renders empty rows', () => {
        const result = strictResult({
            rows: [],
            notes: ['strict_abort_interrupts_tor_globally'],
            strictAbort: strictBase({
                executed: false,
                interrupted: false,
                restored: false,
                restoreVerified: false,
                result: 'unsupported',
                reason: 'control_unavailable',
                passed: false,
                ipv4NoDirectAnswer: null,
                ipv6NoDirectAnswer: null,
                directAnswerDetected: false,
                hostDirectEgressDetected: false
            })
        });
        const { wrapper } = mountResult(result);
        expect(wrapper.get('[data-tor-strict-result-label]').text()).toBe('Unsupported');
        expect(wrapper.get('[data-tor-strict-reason]').text()).toBe('Control connection unavailable');
        expect(wrapper.get('[data-tor-strict-restore]').attributes('data-tor-strict-restore-state')).toBe('not-executed');
        expect(wrapper.get('[data-tor-strict-restore]').text()).toBe('No runtime Tor change was made.');
        expect(wrapper.find('[data-tor-restore-error]').exists()).toBe(false);
        expect(wrapper.findAll('[data-tor-strict-ipv4]')).toHaveLength(1);
        expect(wrapper.get('[data-tor-probe-rows-empty]').text()).toBe('No probe rows were returned.');
        wrapper.unmount();
    });

    it('shows passed only when strict mode enforcement is active and localizes German output', () => {
        const passed = strictResult({
            strictAbort: strictBase({ strictModeEnforced: true, passed: true, result: 'passed', reason: null })
        });
        const en = mountResult(passed);
        expect(en.wrapper.get('[data-tor-strict-result-label]').text()).toBe('Passed');
        expect(en.wrapper.find('[data-tor-strict-not-enforced]').exists()).toBe(false);
        expect(en.wrapper.get('[data-tor-strict-restore]').attributes('data-tor-strict-restore-state')).toBe('verified');
        expect(en.wrapper.get('[data-tor-strict-passed-badge]').text()).toBe('Passed');
        expect(en.wrapper.get('[data-tor-strict-state]').attributes('data-tor-strict-state-value')).toBe('outage');
        expect(en.wrapper.get('[data-tor-strict-state]').text()).toBe('Outage (fail-closed)');
        expect(en.wrapper.get('[data-tor-strict-applied-restore-verified]').text()).toBe('Yes');
        expect(en.wrapper.get('[data-tor-strict-ipv6-unsupported]').text()).toBe('No');
        expect(en.wrapper.get('[data-tor-strict-device-bound-probe]').text()).toBe('No');
        en.wrapper.unmount();

        const de = mountResult(passed, { language: 'de' });
        const text = flatText(de.wrapper);
        expect(de.wrapper.get('[data-tor-probe-mode-label]').text()).toBe('Abbruchprüfung im strikten Modus');
        expect(de.wrapper.get('[data-tor-strict-result-label]').text()).toBe('Bestanden');
        expect(de.wrapper.get('[data-tor-strict-global-note]').text()).toContain('global für alle Geräte');
        expect(de.wrapper.get('[data-tor-probe-tls-quic-note]').text()).toContain('TLS-Forwarder');
        expect(text).not.toContain('ADMINCONSOLE.');
        de.wrapper.unmount();
    });

    it('renders precondition, device-probe-unavailable and restore-unverified tokens with honest banners', () => {
        const cases = [
            {
                result: 'strict_mode_not_enabled',
                reason: 'strict_mode_not_enabled',
                label: 'Strict mode not enabled',
                banner: 'not enabled for this device',
                bannerSelector: '[data-tor-strict-not-enforced]',
                enforced: false
            },
            {
                result: 'strict_enforcement_not_applied',
                reason: 'strict_enforcement_not_applied',
                label: 'Strict-mode enforcement not applied',
                banner: 'enforcement is not applied for this device',
                bannerSelector: '[data-tor-strict-not-enforced]',
                enforced: false
            },
            {
                result: 'device_probe_unavailable',
                reason: 'device_probe_unavailable',
                label: 'Device-bound leak probe unavailable',
                banner: 'helper is unavailable',
                bannerSelector: '[data-tor-strict-device-probe-unavailable]',
                enforced: true
            },
            {
                result: 'restore_unverified',
                reason: 'restore_unverified',
                label: 'Restore not verified',
                banner: null,
                bannerSelector: null,
                enforced: true
            }
        ];
        for (const entry of cases) {
            const { wrapper } = mountResult(strictResult({
                strictAbort: strictBase({
                    executed: entry.result !== 'strict_mode_not_enabled' && entry.result !== 'strict_enforcement_not_applied',
                    interrupted: entry.result !== 'strict_mode_not_enabled' && entry.result !== 'strict_enforcement_not_applied',
                    strictModeEnforced: entry.enforced,
                    passed: false,
                    result: entry.result,
                    reason: entry.reason,
                    restoreError: null
                })
            }));
            expect(wrapper.get('[data-tor-strict-result]').attributes('data-tor-strict-result-value')).toBe(entry.result);
            expect(wrapper.get('[data-tor-strict-result-label]').text()).toBe(entry.label);
            expect(wrapper.get('[data-tor-strict-passed]').text()).toBe('No');
            expect(wrapper.find('[data-tor-strict-passed-badge]').exists()).toBe(false);
            if (entry.banner) {
                expect(wrapper.get(entry.bannerSelector!).text()).toContain(entry.banner);
            }
            if (entry.result === 'device_probe_unavailable') {
                expect(wrapper.find('[data-tor-strict-not-enforced]').exists()).toBe(false);
            }
            const text = flatText(wrapper);
            expect(text).not.toContain(entry.result);
            expect(text).not.toContain('adminconsole.doctor.tor');
            wrapper.unmount();
        }
    });

    it('renders device-scope rows, tor_transport method, directAnswer markers, capabilities and passed badge only when passed', () => {
        const result = strictResult({
            capabilities: {
                pathProbe: true,
                strictAbortProbe: true,
                localGeoIp: true,
                controlProtocol: true,
                deviceBoundLeakProbe: true,
                torTcpEgressProbe: true,
                strictModeEnforcement: true
            },
            strictMode: {
                deviceId: 'device:1', supported: true, available: true, enabled: true, enforced: true,
                failClosed: true, reason: null, noteKey: 'adminconsole.doctor.tor.strictMode.enforced',
                state: 'active', blocks: { ipv4: false, ipv6: true, quic: true, lan: false }, plannedBlocks: []
            },
            rows: [
                strictRow({ method: 'device_dns', scope: 'device', outcome: 'blocked', directAnswer: false, reason: 'refused', detailKey: 'adminconsole.doctor.tor.probe.detail.refused' }),
                strictRow({ method: 'device_tcp', scope: 'device', outcome: 'blocked', directAnswer: false, reason: 'timeout', detailKey: 'adminconsole.doctor.tor.probe.detail.timeout' }),
                strictRow({ family: 'ipv6', method: 'device_tcp', scope: 'device', outcome: 'unsupported', directAnswer: false, reason: 'ipv6_unavailable', detailKey: 'adminconsole.doctor.tor.probe.detail.ipv6_unavailable' }),
                strictRow({ method: 'tor_transport', scope: 'tor_path', outcome: 'over_tor', directAnswer: false, reason: 'connection_error', detailKey: 'adminconsole.doctor.tor.probe.detail.connection_error' })
            ],
            strictAbort: strictBase({
                strictModeEnforced: true,
                passed: true,
                result: 'passed',
                reason: null,
                strictState: 'active',
                strictRestoreVerified: true,
                ipv6Unsupported: true,
                deviceBoundLeakProbe: true
            })
        });
        const { wrapper } = mountResult(result);
        const rows = wrapper.findAll('[data-tor-probe-row]');
        expect(rows).toHaveLength(4);
        expect(rows.map((row) => row.attributes('data-tor-probe-method'))).toEqual(['device_dns', 'device_tcp', 'device_tcp', 'tor_transport']);
        expect(rows[0].get('[data-tor-row-detail]').text()).toContain('Connection refused');
        expect(rows[0].get('[data-tor-row-no-direct-answer]').text()).toBe('No direct answer');
        expect(rows[1].get('[data-tor-row-detail]').text()).toContain('Timeout');
        expect(rows[2].get('[data-tor-row-detail]').text()).toContain('IPv6 unavailable');
        expect(rows[0].text()).toContain('DNS from device (device scope)');
        expect(rows[0].text()).toContain('Client device');
        expect(rows[1].text()).toContain('TCP from device (device scope)');
        expect(rows[3].text()).toContain('Tor TransPort TCP egress (Tor path)');
        expect(rows[3].text()).toContain('Tor path');
        const caps = wrapper.get('[data-tor-probe-capabilities]');
        expect(caps.get('[data-tor-probe-capability="deviceBoundLeakProbe"]').text()).toContain('Yes');
        expect(caps.get('[data-tor-probe-capability="torTcpEgressProbe"]').text()).toContain('Yes');
        expect(caps.get('[data-tor-probe-capability="strictModeEnforcement"]').text()).toContain('Yes');
        expect(wrapper.get('[data-tor-strict-state]').text()).toBe('Active (fail-closed)');
        expect(wrapper.get('[data-tor-strict-applied-restore-verified]').text()).toBe('Yes');
        expect(wrapper.get('[data-tor-strict-ipv6-unsupported]').text()).toBe('Yes');
        expect(wrapper.get('[data-tor-strict-device-bound-probe]').text()).toBe('Yes');
        expect(wrapper.get('[data-tor-strict-passed-badge]').text()).toBe('Passed');
        expect(wrapper.get('[data-tor-strict-passed]').text()).toBe('Yes');
        expect(wrapper.find('[data-tor-strict-not-enforced]').exists()).toBe(false);
        expect(flatText(wrapper)).not.toContain('device_dns');
        expect(flatText(wrapper)).not.toContain('tor_transport');
        wrapper.unmount();
    });

    it('falls back to localized labels for unknown result, reason, state, method, scope, outcome and detail tokens', () => {
        const result = strictResult({
            mode: 'future-mode',
            rows: [
                strictRow({
                    method: 'future_method',
                    scope: 'future_scope',
                    outcome: 'future_outcome',
                    detailKey: 'adminconsole.doctor.tor.probe.detail.future_detail',
                    reason: 'future_detail',
                    directAnswer: null
                })
            ],
            strictAbort: strictBase({
                result: 'future_result',
                reason: 'future_reason',
                strictState: 'future_state',
                strictModeEnforced: false,
                passed: false
            }),
            torEvent: { stage: 'TOR', decision: 'strict_abort_future_result' }
        });
        const { wrapper } = mountResult(result);
        const text = flatText(wrapper);
        expect(wrapper.get('[data-tor-probe-mode-label]').text()).toBe('Unknown');
        expect(wrapper.get('[data-tor-strict-result-label]').text()).toBe('Unknown result');
        expect(wrapper.get('[data-tor-strict-reason]').text()).toBe('Unknown reason');
        expect(wrapper.get('[data-tor-strict-state]').text()).toBe('Unknown (fail-closed)');
        expect(wrapper.get('[data-tor-probe-row]').text()).toContain('Unknown method');
        expect(wrapper.get('[data-tor-probe-row]').text()).toContain('Unknown scope');
        expect(wrapper.get('[data-tor-probe-row]').text()).toContain('Unknown outcome');
        expect(wrapper.get('[data-tor-row-detail]').text()).toContain('Unknown detail');
        expect(wrapper.get('[data-tor-probe-tor-event]').text()).toContain('Strict-mode abort: Unknown result');
        expect(text).not.toContain('future_');
        expect(text).not.toContain('ADMINCONSOLE.');
    });

    it('localizes new strict precondition, device scope and device probe labels in German', () => {
        const result = strictResult({
            capabilities: {
                pathProbe: true,
                strictAbortProbe: true,
                localGeoIp: true,
                controlProtocol: true,
                deviceBoundLeakProbe: false,
                torTcpEgressProbe: false,
                strictModeEnforcement: true
            },
            rows: [
                strictRow({ method: 'device_dns', scope: 'device', outcome: 'blocked', directAnswer: false, detailKey: 'adminconsole.doctor.tor.probe.detail.refused', reason: 'refused' })
            ],
            strictAbort: strictBase({
                result: 'strict_enforcement_not_applied',
                reason: 'strict_enforcement_not_applied',
                strictModeEnforced: false,
                passed: false,
                strictState: 'unknown',
                deviceBoundLeakProbe: false
            })
        });
        const { wrapper } = mountResult(result, { language: 'de' });
        const text = flatText(wrapper);
        expect(wrapper.get('[data-tor-strict-result-label]').text()).toBe('Durchsetzung des strikten Modus nicht angewendet');
        expect(wrapper.get('[data-tor-strict-not-enforced]').text()).toContain('nicht durchgesetzt');
        expect(wrapper.get('[data-tor-strict-state]').text()).toBe('Unbekannt (fail-closed)');
        expect(wrapper.get('[data-tor-probe-row]').text()).toContain('DNS vom Gerät (Gerätebereich)');
        expect(wrapper.get('[data-tor-probe-row]').text()).toContain('Client-Gerät');
        expect(wrapper.get('[data-tor-row-no-direct-answer]').text()).toBe('Keine direkte Antwort');
        expect(wrapper.get('[data-tor-probe-capability="deviceBoundLeakProbe"]').text()).toContain('Gerätegebundene Leckprüfung');
        expect(text).not.toContain('ADMINCONSOLE.');
    });

    it('localizes slice-B device probe detail tokens instead of Unknown detail in EN and DE', () => {
        const details: Array<[string, string, string]> = [
            ['helper_timeout', 'Device probe helper timed out', 'Zeitüberschreitung des Geräteprüf-Helfers'],
            ['probe_helper_failed', 'Device probe helper failed', 'Geräteprüf-Helfer fehlgeschlagen'],
            ['invalid_output', 'Invalid helper output', 'Ungültige Helfer-Ausgabe'],
            ['unexpected_connection', 'Unexpected connection established on the device path', 'Unerwartete Verbindung auf dem Gerätepfad hergestellt'],
            ['trans_port_rejected', 'Tor TransPort rejected the connection', 'Tor-TransPort hat die Verbindung abgelehnt']
        ];
        const rows = details.map(([reason], index) => strictRow({
            phase: 'strict_abort',
            family: 'ipv4',
            target: 'ipv4.eblocker.org',
            method: 'device_tcp',
            scope: 'device',
            outcome: 'failed',
            at: '2027-01-01T09:59:0' + index + 'Z',
            directAnswer: false,
            reason,
            detailKey: 'adminconsole.doctor.tor.probe.detail.' + reason
        }));
        const result = strictResult({
            capabilities: {
                pathProbe: true, strictAbortProbe: true, localGeoIp: true, controlProtocol: true,
                deviceBoundLeakProbe: true, torTcpEgressProbe: true, strictModeEnforcement: true
            },
            rows,
            strictAbort: strictBase({
                strictModeEnforced: true, passed: false, result: 'failed', reason: 'probe_error'
            })
        });
        const en = mountResult(result);
        const enRows = en.wrapper.findAll('[data-tor-probe-row]');
        expect(enRows).toHaveLength(details.length);
        details.forEach(([, expectedEn, expectedDe], index) => {
            expect(enRows[index].get('[data-tor-row-detail]').text()).toContain(expectedEn);
            expect(enRows[index].get('[data-tor-row-detail]').text()).not.toContain('Unknown detail');
            expect(enRows[index].get('[data-tor-row-detail]').text()).not.toContain(details[index][0]);
            const de = mountResult(result, { language: 'de' });
            expect(de.wrapper.findAll('[data-tor-probe-row]')[index].get('[data-tor-row-detail]').text()).toContain(expectedDe);
            expect(de.wrapper.findAll('[data-tor-probe-row]')[index].get('[data-tor-row-detail]').text()).not.toContain('Unbekanntes Detail');
            de.wrapper.unmount();
        });
        en.wrapper.unmount();
    });
});
