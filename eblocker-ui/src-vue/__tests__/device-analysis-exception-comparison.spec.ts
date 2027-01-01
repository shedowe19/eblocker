import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick } from 'vue';
import DeviceAnalysisWorkspace from '../settings/components/doctor/device-analysis/DeviceAnalysisWorkspace.vue';
import DeviceAnalysisComparisonPanel from '../settings/components/doctor/device-analysis/DeviceAnalysisComparisonPanel.vue';
import DeviceAnalysisExceptionDialog from '../settings/components/doctor/device-analysis/DeviceAnalysisExceptionDialog.vue';
import { formatDiagnosticTime } from '../settings/services/diagnosticTools';
import {
    ANALYSIS_RUN_ID,
    ANALYSIS_DEVICES,
    comparisonFixture,
    createAnalysisHarness,
    deviceAnalysisDescriptor,
    exceptionFixture,
    settingsContextKey,
    summaryFixture,
    timelineFixture
} from './device-analysis-test-helpers';
import { setLocation, settle } from './helpers';

let wrapper: VueWrapper | undefined;

function mountWorkspace(
    harnessOptions: Parameters<typeof createAnalysisHarness>[0] = {},
    descriptor: Record<string, any> = deviceAnalysisDescriptor()
) {
    setLocation('/settings/#!/doctor?view=device-analysis&runId=' + ANALYSIS_RUN_ID + '&deviceId=device:1');
    const harness = createAnalysisHarness(harnessOptions);
    wrapper = mount(DeviceAnalysisWorkspace, {
        props: { runId: ANALYSIS_RUN_ID, devices: ANALYSIS_DEVICES, deviceId: 'device:1', descriptor: descriptor as any },
        global: { provide: { [settingsContextKey]: harness.ctx } },
        attachTo: document.body
    });
    return harness;
}

async function flush(rounds = 30): Promise<void> {
    await settle(rounds);
    await nextTick();
}

beforeEach(() => {
    sessionStorage.clear();
    vi.useFakeTimers();
    vi.setSystemTime(new Date('2027-01-01T09:58:00Z'));
});

afterEach(() => {
    wrapper?.unmount();
    wrapper = undefined;
    vi.clearAllTimers();
    vi.useRealTimers();
    vi.restoreAllMocks();
    document.body.innerHTML = '';
    sessionStorage.clear();
    setLocation('/settings/');
});

describe('DeviceAnalysis exception dialog and lifecycle', () => {
    it('creates an exception from a blocked event with confirmation, default 5 min, cap to run end and banner', async () => {
        const harness = mountWorkspace();
        await flush(40);
        const root = wrapper!;

        const blockedEvent = root.get('[data-timeline-event="5"]');
        expect(blockedEvent.find('[data-event-allow="5"]').exists()).toBe(true);
        expect(root.get('[data-timeline-event="4"]').find('[data-event-allow]').exists()).toBe(false);
        expect(root.get('[data-timeline-event="6"]').find('[data-event-allow]').exists()).toBe(false);

        await blockedEvent.get('[data-event-allow="5"]').trigger('click');
        await nextTick();
        const dialog = root.get('[data-exception-dialog]');
        expect(dialog.attributes('role')).toBe('dialog');
        expect(dialog.attributes('aria-modal')).toBe('true');
        expect(dialog.get('[data-exception-dialog-target]').text()).toBe('music.amazon.de');
        expect(dialog.get('[data-exception-dialog-device]').text()).toContain('Living Room');
        expect(dialog.get('[data-exception-privacy]').text()).toContain('no content is recorded');
        expect(dialog.get('[data-exception-no-persist]').text()).toContain('changes no lists, rules or profiles');
        expect(dialog.get('[data-exception-cap-note]').text()).toContain('Maximum 30 minutes');
        const coverage = dialog.get('[data-exception-coverage]');
        expect(coverage.findAll('[data-exception-layer]').map((entry) => entry.attributes('data-exception-layer')))
            .toEqual(['dns', 'pattern', 'https', 'pf']);
        expect(coverage.get('[data-exception-layer="pf"]').text()).toContain('Personal Firewall (PF)');
        expect(coverage.get('[data-exception-caveat-exact]').text()).toContain('only to this device and this exact target');
        expect(coverage.get('[data-exception-caveat-exact]').text()).toContain('no subdomains, CNAME targets or IP allowlist');
        expect(coverage.get('[data-exception-caveat-lag]').text()).toContain('up to about 10 s');
        expect(coverage.get('[data-exception-caveat-lag]').text()).toContain('Squid ACL helper cache and DNS TTL');
        expect(coverage.get('[data-exception-caveat-protected]').text()).toContain('malware URL/pattern lists');
        expect(coverage.get('[data-exception-caveat-protected]').text()).toContain('BPJM');
        expect(coverage.get('[data-exception-caveat-protected]').text()).toContain('HTTPS Shield');
        expect(coverage.get('[data-exception-caveat-protected]').text()).toContain('strict Tor outage rules');
        expect(coverage.find('[data-exception-deferred]').exists()).toBe(false);
        expect(dialog.text()).not.toContain('deferred');
        const durationSelect = dialog.get('[data-exception-duration]');
        const options = durationSelect.findAll('option').map((option) => option.attributes('value'));
        expect(options).toEqual(['60', '300', '600', '900']);
        expect((durationSelect.element as HTMLSelectElement).value).toBe('300');
        // Focus is on the confirm button inside the dialog.
        expect(document.activeElement).toBe(dialog.get('[data-exception-confirm]').element);
        // Effective end is 5 minutes from now (before the run end 10:05).
        expect(dialog.get('[data-exception-effective-end]').text()).toContain(formatDiagnosticTime('2027-01-01T10:03:00Z', 'en'));

        // 15 minutes would end after the run end 10:05 -> clamped.
        await durationSelect.setValue('900');
        await nextTick();
        expect(dialog.get('[data-exception-cap-clamped]').text()).toContain(formatDiagnosticTime('2027-01-01T10:05:00Z', 'en'));
        expect(dialog.get('[data-exception-effective-end]').text()).toContain(formatDiagnosticTime('2027-01-01T10:05:00Z', 'en'));

        await dialog.get('[data-exception-confirm]').trigger('click');
        await flush(50);
        const post = harness.mock.find('POST', '/api/adminconsole/diagnostic-tools/runs/' + ANALYSIS_RUN_ID + '/exceptions');
        expect(post).toHaveLength(1);
        expect(post[0].body).toEqual({ target: 'music.amazon.de', eventSeq: 5, durationSeconds: 900 });
        expect(root.find('[data-exception-dialog]').exists()).toBe(false);

        const banner = root.get('[data-exception-banner]');
        expect(banner.text()).toContain('Exception active for music.amazon.de on Living Room');
        expect(banner.text()).toContain('ends ' + formatDiagnosticTime('2027-01-01T10:00:00Z', 'en'));
        expect(banner.get('[data-exception-countdown]').attributes('aria-hidden')).toBe('true');
        expect(banner.get('[data-exception-ends-at]').attributes('class')).toContain('sr-only');
        expect(banner.find('[data-exception-end]').exists()).toBe(true);
        // Comparison request was refreshed after the exception change.
        const comparisonCalls = harness.mock.requests.filter((request) => new URL(request.url, 'http://localhost').pathname.endsWith('/comparison'));
        expect(comparisonCalls.length).toBeGreaterThanOrEqual(2);
        expect(root.get('[data-analysis-live]').text()).toContain('Temporary exception active for music.amazon.de');
    });

    it('ends an active exception and refreshes banner and comparison', async () => {
        const active = exceptionFixture({ endsAt: '2027-01-01T10:00:00Z', status: 'ACTIVE' });
        const harness = mountWorkspace({
            exception: { current: active },
            timeline: () => timelineFixture({ exception: active })
        });
        await flush(40);
        const root = wrapper!;
        expect(root.get('[data-exception-banner]').text()).toContain('Exception active for music.amazon.de on Living Room');

        await root.get('[data-exception-end]').trigger('click');
        await flush(40);
        expect(harness.mock.find('DELETE', '/api/adminconsole/diagnostic-tools/runs/' + ANALYSIS_RUN_ID + '/exceptions/' + active.id)).toHaveLength(1);
        expect(root.find('[data-exception-banner]').exists()).toBe(false);
        expect(root.get('[data-exception-status-banner]').text()).toContain('ended (ended manually)');
        expect(root.get('[data-analysis-notice]').text()).toContain('Temporary exception ended');
    });

    it('rejects a second exception clearly while one is active and after it was used', async () => {
        const harness = mountWorkspace();
        await flush(40);
        const root = wrapper!;

        // First exception succeeds.
        await root.get('[data-timeline-event="5"] [data-event-allow="5"]').trigger('click');
        await nextTick();
        await root.get('[data-exception-confirm]').trigger('click');
        await flush(40);
        expect(root.find('[data-exception-banner]').exists()).toBe(true);

        // Second attempt while active -> 409 conflictActiveException.
        await root.get('[data-timeline-event="5"] [data-event-allow="5"]').trigger('click');
        await nextTick();
        await root.get('[data-exception-confirm]').trigger('click');
        await flush(30);
        expect(root.get('[data-exception-dialog-error]').text()).toBe('A temporary exception is already active for this run.');
        await root.get('[data-exception-cancel]').trigger('click');
        await nextTick();

        // End exception, then a third attempt -> 409 exceptionLimit.
        harness.state.exception.current = {
            ...harness.state.exception.current,
            status: 'ENDED',
            endReason: 'manual',
            endedAt: '2027-01-01T09:58:30Z'
        };
        await root.get('[data-timeline-event="5"] [data-event-allow="5"]').trigger('click');
        await nextTick();
        await root.get('[data-exception-confirm]').trigger('click');
        await flush(30);
        expect(root.get('[data-exception-dialog-error]').text()).toBe('Only one temporary exception per run is allowed; it was already used.');
    });

    it('traps focus in the exception dialog, closes on Escape and restores focus', async () => {
        const harness = createAnalysisHarness();
        const dialog = mount(DeviceAnalysisExceptionDialog, {
            props: {
                open: false,
                target: 'music.amazon.de',
                deviceName: 'Living Room',
                runEndsAt: '2027-01-01T10:05:00Z',
                nowMs: Date.parse('2027-01-01T09:58:00Z')
            },
            global: { provide: { [settingsContextKey]: harness.ctx } },
            attachTo: document.body
        });
        const trigger = document.createElement('button');
        trigger.textContent = 'open';
        document.body.appendChild(trigger);
        trigger.focus();
        await dialog.setProps({ open: true });
        await nextTick();
        await nextTick();
        expect(document.activeElement).toBe(dialog.get('[data-exception-confirm]').element);
        await dialog.get('[data-exception-dialog]').trigger('keydown', { key: 'Tab' });
        expect(document.activeElement).toBe(dialog.get('[data-exception-duration]').element);
        await dialog.setProps({ open: false });
        await nextTick();
        await nextTick();
        expect(document.activeElement).toBe(trigger);
        trigger.remove();
        dialog.unmount();
    });

    it('maps invalidException and notFound errors and emits inactive on 403', async () => {
        const harness = mountWorkspace();
        await flush(40);
        const root = wrapper!;

        const originalFetch = harness.mock.fetchFn.getMockImplementation()!;
        let nextStatus = 400;
        let nextBody: unknown = { error: 'adminconsole.diagnostics.error.invalidException' };
        harness.mock.fetchFn.mockImplementation(async (input: any, init?: any) => {
            const url = typeof input === 'string' ? input : input.url;
            if (url.endsWith('/exceptions') && (init?.method || 'GET').toUpperCase() === 'POST') {
                return {
                    ok: false,
                    status: nextStatus,
                    statusText: '',
                    headers: new Headers(),
                    text: async () => JSON.stringify(nextBody),
                    json: async () => nextBody
                } as unknown as Response;
            }
            return originalFetch(input, init);
        });

        await root.get('[data-timeline-event="5"] [data-event-allow="5"]').trigger('click');
        await nextTick();
        await root.get('[data-exception-confirm]').trigger('click');
        await flush(30);
        expect(root.get('[data-exception-dialog-error]').text()).toContain('The temporary exception is invalid');

        nextStatus = 404;
        nextBody = { error: 'adminconsole.diagnostics.error.notFound' };
        await root.get('[data-exception-confirm]').trigger('click');
        await flush(30);
        expect(root.get('[data-exception-dialog-error]').text()).toBe('The run was not found or has expired.');

        nextStatus = 409;
        nextBody = { error: 'adminconsole.diagnostics.error.invalidState' };
        await root.get('[data-exception-confirm]').trigger('click');
        await flush(30);
        expect(root.get('[data-exception-dialog-error]').text()).toBe('The run is no longer in a state that allows this action.');

        nextStatus = 403;
        nextBody = { error: 'adminconsole.developer.error.inactive' };
        await root.get('[data-exception-confirm]').trigger('click');
        await flush(30);
        expect(root.emitted('inactive')).toBeTruthy();
    });

    it('refreshes exception state at expiry without freezing the countdown', async () => {
        const active = exceptionFixture({ endsAt: '2027-01-01T09:58:02Z', status: 'ACTIVE' });
        const harness = mountWorkspace({
            exception: { current: active },
            timeline: () => timelineFixture({ exception: active })
        });
        await flush(40);
        const root = wrapper!;
        expect(root.find('[data-exception-banner]').exists()).toBe(true);
        const timelineRequests = () => harness.mock.requests.filter(
            (request) => new URL(request.url, 'http://localhost').pathname.endsWith('/timeline')
        ).length;
        const before = timelineRequests();

        // Backend lazily marks the exception expired on the next read.
        harness.state.exception.current = {
            ...active,
            status: 'EXPIRED',
            endReason: 'expired',
            endedAt: active.endsAt
        };
        await vi.advanceTimersByTimeAsync(2100);
        await flush(50);
        const after = timelineRequests();
        expect(after).toBeGreaterThan(before);
        expect(root.find('[data-exception-banner]').exists()).toBe(false);
        expect(root.get('[data-exception-status-banner]').text()).toContain('has expired');
        expect(root.get('[data-analysis-live]').text()).toContain('expired');
    });
});

describe('DeviceAnalysis exception coverage metadata', () => {
    it('default descriptor declares PF as covered and no deferred layers', () => {
        const descriptor = deviceAnalysisDescriptor();
        expect(descriptor.exceptionLayers).toEqual(['dns', 'pattern', 'https', 'pf']);
        expect(descriptor.exceptionDeferredLayers).toEqual([]);
    });

    it('shows a deferred-layer warning only when exceptionDeferredLayers is non-empty', async () => {
        const descriptor = deviceAnalysisDescriptor({
            exceptionLayers: ['dns', 'pattern', 'https'],
            exceptionDeferredLayers: ['pf']
        });
        mountWorkspace({}, descriptor);
        await flush(40);
        const root = wrapper!;
        await root.get('[data-timeline-event="5"] [data-event-allow="5"]').trigger('click');
        await nextTick();
        const dialog = root.get('[data-exception-dialog]');
        expect(dialog.findAll('[data-exception-layer]').map((entry) => entry.attributes('data-exception-layer')))
            .toEqual(['dns', 'pattern', 'https']);
        const deferred = dialog.get('[data-exception-deferred]');
        expect(deferred.text()).toContain('Not covered by this exception');
        expect(deferred.text()).toContain('Personal Firewall (PF)');
        expect(dialog.find('[data-exception-caveat-lag]').exists()).toBe(true);
    });
});

describe('DeviceAnalysis before/after comparison', () => {
    it('renders per-stage counts, deltas, missing metrics, caveat and windows', async () => {
        mountWorkspace();
        await flush(40);
        const root = wrapper!;

        expect(root.get('[data-analysis-comparison]').text()).toContain('Before/after comparison');
        expect(root.get('[data-comparison-caveat]').text()).toContain('Descriptive only');
        expect(root.get('[data-comparison-split-at]').text()).toContain('Reference marker');
        expect(root.get('[data-comparison-before-window]').text()).not.toBe('');
        expect(root.get('[data-comparison-during-window]').text()).not.toBe('');

        const decisions = root.get('[data-comparison-metric="decisions"]');
        expect(decisions.attributes('data-comparison-status')).toBe('measured');
        expect(decisions.get('[data-comparison-before]').text()).toBe('2 total (1 blocked, 1 allowed)');
        expect(decisions.get('[data-comparison-during]').text()).toBe('4 total (3 blocked, 1 allowed)');
        expect(decisions.get('[data-comparison-delta]').text()).toBe('+2 total (blocked +2, allowed 0)');

        const dns = root.get('[data-comparison-metric="dnsAnswers"]');
        expect(dns.get('[data-comparison-before]').text()).toBe('4 events, 6 answers (IPv4 5, IPv6 1)');
        expect(dns.get('[data-comparison-delta]').text()).toBe('answers +2 (IPv4 +1, IPv6 +1)');

        expect(root.get('[data-comparison-metric="ipv4"]').get('[data-comparison-delta]').text()).toBe('+1');
        expect(root.get('[data-comparison-metric="ipv6"]').get('[data-comparison-delta]').text()).toBe('+1');
        expect(root.get('[data-comparison-metric="tcp"]').get('[data-comparison-before]').text()).toBe('3 connections');
        expect(root.get('[data-comparison-metric="tcp"]').get('[data-comparison-delta]').text()).toBe('+2');
        expect(root.get('[data-comparison-metric="aborts"]').get('[data-comparison-during]').text()).toBe('3 (timeout: 2, reset: 1)');
        expect(root.get('[data-comparison-metric="latency"]').get('[data-comparison-before]').text()).toContain('4 samples');
        expect(root.get('[data-comparison-metric="latency"]').get('[data-comparison-before]').text()).toContain('min 10 ms');
        expect(root.get('[data-comparison-metric="latency"]').get('[data-comparison-delta]').text()).toBe('avg +15 ms · samples 0');

        const tls = root.get('[data-comparison-metric="tls"]');
        expect(tls.attributes('data-comparison-status')).toBe('missing');
        expect(tls.get('[data-comparison-status-cell]').text()).toBe('no measurement (source not instrumented)');
        expect(root.get('[data-comparison-metric="quic"]').attributes('data-comparison-status')).toBe('missing');
        const missing = root.findAll('[data-comparison-missing-stage]').map((row) => row.text());
        expect(missing).toContain('No measurement: QUIC — source not instrumented');
    });

    it('shows insufficient data and missing-reference states descriptively', async () => {
        const insufficient = comparisonFixture({
            insufficientData: true,
            insufficientDataKey: 'adminconsole.diagnostics.unknownInsufficientKey',
            metrics: {
                ...comparisonFixture().metrics,
                decisions: {
                    before: { total: 1, blocked: 1, allowed: 0 },
                    during: { total: 2, blocked: 1, allowed: 1 },
                    delta: { total: 1, blocked: 0, allowed: 1 },
                    insufficientData: true,
                    status: 'insufficient_data'
                }
            }
        });
        mountWorkspace({ comparison: insufficient });
        await flush(40);
        const root = wrapper!;
        expect(root.get('[data-comparison-insufficient]').text()).toContain('Too few samples');
        expect(root.get('[data-comparison-insufficient]').text()).not.toContain('ADMINCONSOLE.');
        expect(root.get('[data-comparison-insufficient]').text()).not.toContain('unknownInsufficientKey');
        const decisions = root.get('[data-comparison-metric="decisions"]');
        expect(decisions.attributes('data-comparison-status')).toBe('insufficient_data');
        expect(decisions.get('[data-comparison-status-cell]').text()).toContain('Too few samples');

        wrapper!.unmount();
        wrapper = undefined;
        mountWorkspace({
            comparison: comparisonFixture({
                available: false,
                reason: 'no_reference',
                reasonKey: 'adminconsole.diagnostics.deviceAnalysis.comparison.noReference',
                insufficientData: true,
                split: null,
                before: null,
                during: null,
                metrics: {}
            })
        });
        await flush(40);
        const root2 = wrapper!;
        expect(root2.get('[data-comparison-unavailable]').text()).toContain('No exception or reference marker available for a comparison yet.');
        expect(root2.find('[data-comparison-table]').exists()).toBe(false);
        expect(root2.findAll('[data-comparison-missing-stage]').length).toBeGreaterThanOrEqual(2);
    });

    it('refreshes comparison on split/before changes, stops on marker change and surfaces errors', async () => {
        const harness = mountWorkspace();
        await flush(40);
        const root = wrapper!;
        const comparisonRequests = () => harness.mock.requests
            .filter((request) => new URL(request.url, 'http://localhost').pathname.endsWith('/comparison'))
            .map((request) => new URL(request.url, 'http://localhost').search);
        const initialCount = comparisonRequests().length;
        expect(comparisonRequests()[0]).toContain('split=auto');
        expect(comparisonRequests()[0]).toContain('beforeSeconds=60');

        await root.get('[data-comparison-split]').setValue('marker');
        await flush(30);
        expect(comparisonRequests().length).toBeGreaterThan(initialCount);
        expect(comparisonRequests()[comparisonRequests().length - 1]).toContain('split=marker');

        await root.get('[data-comparison-before-seconds]').setValue('120');
        await flush(30);
        expect(comparisonRequests()[comparisonRequests().length - 1]).toContain('beforeSeconds=120');

        // Comparison endpoint error is surfaced with retry.
        const originalFetch = harness.mock.fetchFn.getMockImplementation()!;
        let fail = true;
        harness.mock.fetchFn.mockImplementation(async (input: any, init?: any) => {
            const url = typeof input === 'string' ? input : input.url;
            if (url.includes('/comparison') && fail) {
                return {
                    ok: false,
                    status: 500,
                    statusText: 'Internal Server Error',
                    headers: new Headers(),
                    text: async () => JSON.stringify({ error: 'adminconsole.diagnostics.error.runFailed' }),
                    json: async () => ({ error: 'adminconsole.diagnostics.error.runFailed' })
                } as unknown as Response;
            }
            return originalFetch(input, init);
        });
        await root.get('[data-comparison-refresh]').trigger('click');
        await flush(30);
        expect(root.get('[data-comparison-error]').text()).toContain('The run failed.');
        fail = false;
        await root.get('[data-comparison-retry]').trigger('click');
        await flush(30);
        expect(root.find('[data-comparison-table]').exists()).toBe(true);
    });

    it('shows loading and empty states in the comparison panel', async () => {
        const harness = createAnalysisHarness();
        setLocation('/settings/#!/doctor?view=device-analysis&runId=' + ANALYSIS_RUN_ID + '&deviceId=device:1');
        const emptyWrapper = mount(DeviceAnalysisComparisonPanel, {
            props: { comparison: null, loading: true, split: 'auto', beforeSeconds: 60 },
            global: { provide: { [settingsContextKey]: harness.ctx } }
        });
        expect(emptyWrapper.get('[data-comparison-loading]').text()).toBe('Loading...');
        await emptyWrapper.setProps({ loading: false, comparison: null });
        expect(emptyWrapper.get('[data-comparison-empty]').text()).toBe('No comparison data available.');
        emptyWrapper.unmount();
    });

    it('exception dialog shows effective cap and blocks confirming when the run has expired', async () => {
        const harness = createAnalysisHarness();
        const dialog = mount(DeviceAnalysisExceptionDialog, {
            props: {
                open: true,
                target: 'music.amazon.de',
                deviceName: 'Living Room',
                runEndsAt: '2027-01-01T09:57:59Z',
                nowMs: Date.parse('2027-01-01T09:58:00Z'),
                defaultDurationSeconds: 300,
                maxDurationSeconds: 1800
            },
            global: { provide: { [settingsContextKey]: harness.ctx } },
            attachTo: document.body
        });
        expect(dialog.get('[data-exception-cap-clamped]').text()).toContain('Limited to the end of the run');
        expect((dialog.get('[data-exception-effective-end]').element.textContent || '').trim()).not.toBe('');
        expect(dialog.get('[data-exception-confirm]').attributes('disabled')).toBeDefined();
        // Escape closes the dialog.
        await dialog.get('[data-exception-dialog]').trigger('keydown', { key: 'Escape' });
        expect(dialog.emitted('cancel')).toBeTruthy();
        dialog.unmount();
    });
});
