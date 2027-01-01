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
        strictModeEnforcement: false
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
            supported: false, available: false, enabled: false, enforced: false, failClosed: false,
            reason: 'strict_mode_enforcement_deferred', noteKey: 'adminconsole.doctor.tor.strictMode.deferred'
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
        expect(wrapper.get('[data-tor-probe-limitations]').text()).toContain('Strict-mode enforcement');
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
});
