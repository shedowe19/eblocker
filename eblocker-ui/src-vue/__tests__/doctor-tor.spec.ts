import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { reactive, ref } from 'vue';
import DoctorPage from '../settings/components/pages/DoctorPage.vue';
import { settingsContextKey, type SettingsContext } from '../settings/context';
import { AdminApiClient } from '../settings/services/AdminApi';
import { DiagnosticToolsService, formatDiagnosticTime } from '../settings/services/diagnosticTools';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { createMockFetch, setLocation, settle as baseSettle, type MockHandler, type MockRequest, type MockResponseSpec } from './helpers';

const DEVICES = [
    { id: 'device:1', name: 'Living Room', ipAddresses: ['192.168.1.10'] },
    { id: 'device:2', name: 'Office', ipAddresses: ['192.168.1.11'] }
];

function toolDescriptors(): Array<Record<string, any>> {
    const base = {
        contextFields: ['deviceId'],
        availability: 'available',
        availabilityReason: null,
        paramFields: []
    };
    return [
        { ...base, id: 'DOCTOR_DIAGNOSIS', nameKey: 'adminconsole.diagnostics.tools.doctorDiagnosis.name', descriptionKey: 'adminconsole.diagnostics.tools.doctorDiagnosis.description', deviceRequired: false, contextFields: [], gating: 'EVERYONE', maxDurationSeconds: 30, defaultDurationSeconds: 30, resultType: 'DIAGNOSIS_TABLE', cancelSupported: false, endSupported: false, abortSupported: false, runsUntilDisabled: false },
        { ...base, id: 'PING', nameKey: 'adminconsole.diagnostics.tools.ping.name', descriptionKey: 'adminconsole.diagnostics.tools.ping.description', deviceRequired: false, gating: 'DEVELOPER_MODE', maxDurationSeconds: 15, defaultDurationSeconds: 15, resultType: 'TOOL_OUTPUT', cancelSupported: true, endSupported: true, abortSupported: true, runsUntilDisabled: false, paramFields: ['host'] },
        { ...base, id: 'DEVICE_ANALYSIS', nameKey: 'adminconsole.diagnostics.tools.deviceAnalysis.name', descriptionKey: 'adminconsole.diagnostics.tools.deviceAnalysis.description', deviceRequired: true, contextFields: ['range', 'compare', 'unit', 'deviceId'], gating: 'DEVELOPER_MODE', maxDurationSeconds: 1800, defaultDurationSeconds: 600, resultType: 'EVENT_TIMELINE', cancelSupported: true, endSupported: true, abortSupported: false, runsUntilDisabled: false, availability: 'placeholder', availabilityReason: 'issue_99_device_analysis_pending' },
        { ...base, id: 'TOR_PROBE', nameKey: 'adminconsole.diagnostics.tools.torProbe.name', descriptionKey: 'adminconsole.diagnostics.tools.torProbe.description', deviceRequired: true, contextFields: ['range', 'compare', 'unit', 'deviceId'], gating: 'DEVELOPER_MODE', maxDurationSeconds: 30, defaultDurationSeconds: 30, resultType: 'PROBE_RESULT', cancelSupported: true, endSupported: true, abortSupported: true, runsUntilDisabled: false, availability: 'available', availabilityReason: null, paramFields: ['mode', 'confirm'] }
    ];
}

function dnsSteps(overrides: Record<string, any> = {}): Array<Record<string, any>> {
    return [
        { id: 'device', status: overrides.device || 'routed', labelKey: 'adminconsole.doctor.tor.dns.step.device.' + (overrides.device || 'routed') },
        { id: 'eblocker_dns', status: overrides.eblockerDns || 'enabled', labelKey: 'adminconsole.doctor.tor.dns.step.eblockerDns.' + (overrides.eblockerDns || 'enabled') },
        { id: 'resolver', status: overrides.resolver || 'tor', labelKey: 'adminconsole.doctor.tor.dns.step.resolver.' + (overrides.resolver || 'tor'), resolver: 'tor' },
        { id: 'tor_dns_port', status: overrides.torDnsPort || 'used', labelKey: 'adminconsole.doctor.tor.dns.step.torDnsPort.' + (overrides.torDnsPort || 'used'), port: 9053 },
        { id: 'tor_exit', status: overrides.torExit || 'ready', labelKey: 'adminconsole.doctor.tor.dns.step.torExit.' + (overrides.torExit || 'ready') }
    ];
}

function makeStatus(deviceId: string, overrides: Record<string, any> = {}): Record<string, any> {
    const usesTor = overrides.usesTor !== undefined ? overrides.usesTor : true;
    const deviceState = overrides.deviceState || (usesTor ? 'routed' : 'tor_disabled');
    const base: Record<string, any> = {
        deviceId,
        checkedAt: '2027-01-01T10:00:00Z',
        cacheTtlSeconds: 3,
        device: {
            id: deviceId,
            name: deviceId === 'device:2' ? 'Office' : 'Living Room',
            enabled: deviceState !== 'device_disabled',
            useAnonymizationService: deviceState !== 'tor_disabled',
            routedThroughTor: deviceState === 'routed' || deviceState === 'device_disabled' || deviceState === 'tor_disabled' ? deviceState === 'routed' : false,
            usesTor,
            state: deviceState
        },
        status: usesTor ? 'ready' : deviceState,
        statusMessageKey: 'adminconsole.doctor.tor.status.' + (usesTor ? 'ready' : deviceState === 'tor_disabled' ? 'torDisabled' : deviceState === 'device_disabled' ? 'deviceDisabled' : 'notRouted'),
        bootstrap: usesTor
            ? { available: true, tag: 'done', percentage: 100, summary: 'Done', phase: '100/100' }
            : { available: false, reason: deviceState },
        circuitEstablished: usesTor ? true : null,
        control: usesTor
            ? { available: true, requestConnected: true, eventConnected: true, lastConnectedAt: '2027-01-01T09:59:30Z' }
            : { available: false, reason: deviceState },
        exitNodes: {
            configuredCountries: ['de', 'fr'],
            configuredSource: 'tor-controller',
            exitNodesRaw: '{de},{fr}',
            strictNodes: true,
            actual: {
                circuitId: '42',
                exitFingerprint: 'ABCDEF0123456789',
                exitNickname: 'exitrelay',
                exitAddress: '203.0.113.5',
                country: 'de',
                countrySource: 'local_geoip'
            },
            mismatch: false,
            warnings: []
        },
        latency: {
            measured: false,
            lastProbe: null,
            messageKey: 'adminconsole.doctor.tor.latency.notMeasured'
        },
        disturbance: {
            hasDisturbance: false,
            last: null,
            lastReconnectFailure: null,
            since: '2027-01-01T09:00:00Z',
            sinceLabel: 'sinceRestart',
            messageKey: 'adminconsole.doctor.tor.disturbance.none'
        },
        dnsPath: {
            resolver: 'tor',
            defaultResolver: 'tor',
            assignedResolver: null,
            resolverSource: 'default',
            usesTorResolver: true,
            deviceRoutedThroughTor: usesTor,
            overTor: usesTor,
            steps: dnsSteps(),
            mismatch: false,
            warnings: [],
            strictFlags: { strictNodes: true }
        },
        strictMode: {
            deviceId,
            supported: true,
            available: true,
            enabled: false,
            enforced: false,
            failClosed: false,
            reason: 'strict_disabled',
            noteKey: 'adminconsole.doctor.tor.strictMode.disabled',
            state: 'disabled',
            outageSince: null,
            lastTransitionAt: null,
            appliedAt: null,
            generation: 0,
            torStrictNodes: true,
            exitNodesRestricted: true,
            blocks: { ipv4: false, ipv6: false, quic: false, lan: false },
            plannedBlocks: []
        },
        capabilities: {
            pathProbe: true,
            strictAbortProbe: true,
            localGeoIp: true,
            controlProtocol: true,
            deviceBoundLeakProbe: false,
            torTcpEgressProbe: false,
            strictModeEnforcement: true
        },
        notes: ['tls_quic_bypass_not_inspected', 'ipv6_not_carried_by_tor', 'probes_host_scope_only', 'strict_mode_enforced'],
        warnings: []
    };
    return {
        ...base,
        ...overrides,
        device: { ...base.device, ...(overrides.device || {}) },
        bootstrap: overrides.bootstrap ? { ...base.bootstrap, ...overrides.bootstrap } : base.bootstrap,
        control: overrides.control ? { ...base.control, ...overrides.control } : base.control,
        exitNodes: overrides.exitNodes ? {
            ...base.exitNodes,
            ...overrides.exitNodes,
            actual: { ...base.exitNodes.actual, ...(overrides.exitNodes.actual || {}) }
        } : base.exitNodes,
        latency: overrides.latency ? { ...base.latency, ...overrides.latency } : base.latency,
        disturbance: overrides.disturbance ? { ...base.disturbance, ...overrides.disturbance } : base.disturbance,
        dnsPath: overrides.dnsPath ? {
            ...base.dnsPath,
            ...overrides.dnsPath,
            steps: overrides.dnsPath.steps || base.dnsPath.steps,
            strictFlags: { ...base.dnsPath.strictFlags, ...(overrides.dnsPath.strictFlags || {}) }
        } : base.dnsPath,
        strictMode: overrides.strictMode ? { ...base.strictMode, ...overrides.strictMode } : base.strictMode,
        capabilities: overrides.capabilities ? { ...base.capabilities, ...overrides.capabilities } : base.capabilities
    };
}

function makeProbeResult(overrides: Record<string, any> = {}): Record<string, any> {
    const base: Record<string, any> = {
        kind: 'tor-probe',
        mode: 'path',
        deviceId: 'device:1',
        startedAt: '2027-01-01T09:59:00Z',
        finishedAt: '2027-01-01T09:59:02Z',
        durationMs: 1234,
        aborted: false,
        abortSupported: true,
        timedOut: false,
        tlsQuicBypassNoteKey: 'adminconsole.doctor.tor.note.tlsQuicBypass',
        notes: [],
        capabilities: {
            pathProbe: true,
            strictAbortProbe: true,
            localGeoIp: true,
            controlProtocol: true,
            deviceBoundLeakProbe: false,
            torTcpEgressProbe: false,
            strictModeEnforcement: true
        },
        strictMode: {
            deviceId: 'device:1',
            supported: true,
            available: true,
            enabled: false,
            enforced: false,
            failClosed: false,
            reason: 'strict_disabled',
            noteKey: 'adminconsole.doctor.tor.strictMode.disabled',
            state: 'disabled',
            blocks: { ipv4: false, ipv6: false, quic: false, lan: false },
            plannedBlocks: []
        },
        latency: {
            measured: true,
            lastProbe: {
                at: '2027-01-01T09:59:01Z',
                latencyMs: 42,
                target: 'ipv4.eblocker.org',
                family: 'ipv4',
                method: 'tor_dns',
                outcome: 'over_tor',
                success: true,
                runId: 'run-tor'
            },
            messageKey: null
        },
        device: { id: 'device:1', usesTor: true, state: 'routed' },
        rows: [
            { phase: 'path', family: 'ipv4', target: 'ipv4.eblocker.org', method: 'tor_dns', scope: 'tor_path', outcome: 'over_tor', at: '2027-01-01T09:59:01Z', latencyMs: 42, durationMs: 42, directAnswer: false, addresses: ['198.51.100.10'] },
            { phase: 'path', family: 'ipv6', target: 'ipv6.eblocker.org', method: 'tor_dns', scope: 'tor_path', outcome: 'failed', at: '2027-01-01T09:59:02Z', latencyMs: 2000, durationMs: 2000, directAnswer: false, reason: 'timeout', detailKey: 'adminconsole.doctor.tor.probe.detail.timeout' }
        ],
        torEvent: { stage: 'TOR', decision: 'probe_ipv4_over_tor_ipv6_failed', latencyMs: 42 }
    };
    return { ...base, ...overrides };
}

function makeRun(tool: string, overrides: Record<string, any> = {}): Record<string, any> {
    const descriptor = toolDescriptors().find((entry) => entry.id === tool)!;
    return {
        id: 'run-' + tool.toLowerCase(),
        tool,
        state: 'RUNNING',
        deviceId: 'device:1',
        startedAt: '2027-01-01T09:59:00Z',
        endsAt: '2027-01-01T10:00:30Z',
        finishedAt: null,
        maxDuration: descriptor.maxDurationSeconds,
        progress: { events: 0, dropped: 0 },
        context: null,
        origin: null,
        expiresAt: null,
        error: null,
        result: null,
        toolNameKey: descriptor.nameKey,
        toolDescriptionKey: descriptor.descriptionKey,
        resultType: descriptor.resultType,
        availability: descriptor.availability,
        availabilityReason: descriptor.availabilityReason,
        endSupported: descriptor.endSupported,
        cancelSupported: descriptor.cancelSupported,
        abortSupported: descriptor.abortSupported,
        runsUntilDisabled: descriptor.runsUntilDisabled,
        resultAvailable: false,
        resultLinks: null,
        ...overrides
    };
}

interface TorDoctorState {
    tools: Array<Record<string, any>>;
    active: Array<Record<string, any>>;
    recent: Array<Record<string, any>>;
    statusByDevice: Record<string, any>;
    statusHandler: MockHandler | null;
    statusCalls: string[];
    startBodies: any[];
    startHandler: MockHandler | null;
    endCalls: string[];
    cancelCalls: string[];
}

function createTorDoctorBackend(overrides: Partial<TorDoctorState> = {}) {
    const state: TorDoctorState = {
        tools: toolDescriptors(),
        active: [],
        recent: [],
        statusByDevice: {},
        statusHandler: null,
        statusCalls: [],
        startBodies: [],
        startHandler: null,
        endCalls: [],
        cancelCalls: [],
        ...overrides
    };
    const findRun = (id: string) => [...state.active, ...state.recent].find((run) => run.id === id);
    const finishActive = (id: string, nextState: string, extra: Record<string, any> = {}) => {
        const index = state.active.findIndex((run) => run.id === id);
        const run = index >= 0 ? state.active.splice(index, 1)[0] : null;
        if (!run) {
            return null;
        }
        const finished = { ...run, state: nextState, finishedAt: '2027-01-01T09:59:05Z', expiresAt: '2027-01-01T10:59:05Z', ...extra };
        state.recent.unshift(finished);
        return finished;
    };
    const handler: MockHandler = async (request: MockRequest): Promise<MockResponseSpec> => {
        const url = new URL(request.url, 'http://localhost');
        const path = url.pathname;
        const method = request.method;
        if (path === '/api/adminconsole/doctor/tor/status' && method === 'GET') {
            const deviceId = url.searchParams.get('deviceId') || '';
            state.statusCalls.push(deviceId);
            if (state.statusHandler) {
                return (await state.statusHandler(request)) as MockResponseSpec;
            }
            const entry = state.statusByDevice[deviceId];
            if (typeof entry === 'function') {
                return (await entry(request)) as MockResponseSpec;
            }
            if (entry) {
                return { body: entry };
            }
            return { status: 404, body: { error: 'not found' } };
        }
        if (path === '/api/adminconsole/diagnostic-tools/tools' && method === 'GET') {
            return { body: state.tools };
        }
        if (path === '/api/adminconsole/diagnostic-tools/runs' && method === 'GET') {
            if (url.searchParams.get('active') === 'true') {
                return { body: { active: state.active, recent: [] } };
            }
            return { body: { active: state.active, recent: state.recent } };
        }
        if (path === '/api/adminconsole/diagnostic-tools/runs' && method === 'POST') {
            state.startBodies.push(request.body);
            if (state.startHandler) {
                return (await state.startHandler(request)) as MockResponseSpec;
            }
            const body = request.body as Record<string, any>;
            const run = makeRun(body.tool, {
                id: 'run-new-' + state.startBodies.length,
                deviceId: body.deviceId || null,
                state: 'RUNNING',
                origin: body.origin || null
            });
            state.active.push(run);
            return { body: run };
        }
        const actionMatch = /^\/api\/adminconsole\/diagnostic-tools\/runs\/([^/]+)\/(end|cancel|return)$/.exec(path);
        if (actionMatch && method === 'POST') {
            const id = decodeURIComponent(actionMatch[1]);
            const action = actionMatch[2];
            if (action === 'end') {
                state.endCalls.push(id);
                const finished = finishActive(id, 'COMPLETED', {
                    result: makeProbeResult(),
                    resultAvailable: true
                });
                return finished ? { body: finished } : { status: 404, body: 'adminconsole.diagnostics.error.notFound' };
            }
            if (action === 'cancel') {
                state.cancelCalls.push(id);
                const finished = finishActive(id, 'CANCELLED', { result: { aborted: true, incomplete: true }, resultAvailable: true });
                return finished ? { body: finished } : { status: 404, body: 'adminconsole.diagnostics.error.notFound' };
            }
            const existing = findRun(id) || makeRun('TOR_PROBE', { id, state: 'COMPLETED' });
            return { body: existing };
        }
        if (path === '/api/adminconsole/ssl/errors/recording' && method === 'GET') {
            return { body: { enabled: false } };
        }
        return { status: 404, body: { error: 'not found' } };
    };
    return { state, handler };
}

interface MountOptions {
    query?: string;
    language?: 'en' | 'de';
    developerActive?: boolean;
    backendOverrides?: Partial<TorDoctorState>;
    location?: string;
}

function mountTorDoctor(options: MountOptions = {}) {
    setLocation(options.location || ('/settings/#!/doctor' + (options.query || '')));
    const backend = createTorDoctorBackend(options.backendOverrides);
    const mock = createMockFetch({}, backend.handler);
    const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
    const logger = { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
    const i18n = createI18n(settingsMessages, options.language || 'en');
    const router = {
        current: ref({ name: 'doctor', params: {}, query: {} }),
        goToState: vi.fn()
    };
    const developer = {
        state: reactive({ active: options.developerActive !== false }),
        isActive() {
            return developer.state.active === true;
        }
    };
    const diagnosticTools = new DiagnosticToolsService(api, logger as any);
    const notifications = { info: vi.fn(), warning: vi.fn(), error: vi.fn() };
    const ctx = {
        api,
        i18n,
        logger,
        router,
        device: { getAll: vi.fn(async () => ({ data: DEVICES })) },
        developer,
        doctor: { runDiagnosis: vi.fn(async () => ({ data: [] })) },
        diagnosticTools,
        notifications,
        console: { getDashboardUrl: () => '/dashboard/' }
    } as unknown as SettingsContext & Record<string, any>;
    const wrapper = mount(DoctorPage, {
        global: { provide: { [settingsContextKey]: ctx } },
        attachTo: document.body
    });
    return { wrapper, backend, mock, ctx, i18n, router, developer, diagnosticTools };
}

async function flush(rounds: number = 60): Promise<void> {
    await baseSettle(rounds);
    await baseSettle(rounds);
}

async function clickTab(wrapper: VueWrapper, view: string): Promise<void> {
    await wrapper.get('[data-doctor-tab="' + view + '"]').trigger('click');
    await flush(20);
}

let wrapper: VueWrapper | undefined;

beforeEach(() => {
    sessionStorage.clear();
    Object.defineProperty(document, 'hidden', { configurable: true, value: false });
});

afterEach(() => {
    wrapper?.unmount();
    wrapper = undefined;
    vi.useRealTimers();
    vi.restoreAllMocks();
    document.body.innerHTML = '';
    sessionStorage.clear();
    setLocation('/settings/');
});

describe('Doctor Tor view - status rendering', () => {
    it('renders bootstrap/circuit, exit selection, latency, disturbance, DNS path, strict mode and notes for a routed device', async () => {
        const mounted = mountTorDoctor({
            query: '?view=tor&deviceId=device:1',
            backendOverrides: { statusByDevice: { 'device:1': makeStatus('device:1') } }
        });
        wrapper = mounted.wrapper;
        await flush();

        expect(mounted.backend.state.statusCalls).toEqual(['device:1']);
        const view = wrapper.get('[data-doctor-tor-view]');
        expect(view.find('[data-tor-select-device]').exists()).toBe(false);
        expect(wrapper.get('[data-tor-status-details]').attributes('data-tor-status')).toBe('ready');
        expect(wrapper.get('[data-tor-status-badge]').text()).toBe('Tor ready');
        expect(wrapper.get('[data-tor-device-state-label]').text()).toBe('Routed through Tor');
        expect(wrapper.get('[data-tor-checked-at]').text()).toContain('Status from');

        // Bootstrap + circuit
        expect(wrapper.get('[data-tor-bootstrap-tag]').text()).toBe('done');
        expect(wrapper.get('[data-tor-bootstrap-percentage]').text()).toBe('100 %');
        expect(wrapper.get('[data-tor-bootstrap-progress]').attributes('aria-valuenow')).toBe('100');
        expect(wrapper.get('[data-tor-bootstrap-progress]').attributes('role')).toBe('progressbar');
        expect(wrapper.get('[data-tor-circuit]').attributes('data-tor-circuit-state')).toBe('established');
        expect(wrapper.get('[data-tor-circuit]').text()).toBe('Established');

        // Exit countries
        expect(wrapper.get('[data-tor-exit-configured]').text()).toBe('DE, FR');
        expect(wrapper.get('[data-tor-exit-country]').text()).toBe('DE');
        expect(wrapper.get('[data-tor-exit-mismatch]').attributes('data-tor-exit-mismatch')).toBe('match');
        expect(wrapper.get('[data-tor-exit-country-source]').text()).toContain('Local GeoIP');
        await wrapper.get('[data-tor-open-tor-page]').trigger('click');
        expect(mounted.router.goToState).toHaveBeenCalledWith('tor');

        // Latency not measured, disturbance none
        expect(wrapper.get('[data-tor-latency]').attributes('data-tor-latency')).toBe('not-measured');
        expect(wrapper.get('[data-tor-latency="not-measured"]').text()).toBe('Not measured yet');
        expect(wrapper.find('[data-tor-disturbance-none]').exists()).toBe(true);
        expect(wrapper.get('[data-tor-disturbance-none]').text()).toContain('No disturbance since');
        expect(wrapper.get('[data-tor-disturbance-since]').text()).toContain('since restart');

        // DNS chain with localized step labels (no backend keys)
        const steps = wrapper.findAll('[data-tor-dns-step]');
        expect(steps.map((step) => step.attributes('data-tor-dns-step'))).toEqual(['device', 'eblocker_dns', 'resolver', 'tor_dns_port', 'tor_exit']);
        expect(steps[0].text()).toContain('Device routed through Tor');
        expect(steps[2].text()).toContain('Tor resolver selected');
        expect(steps[3].text()).toContain('Tor DNSPort used');
        expect(steps[3].text()).toContain('9053');
        expect(steps[4].text()).toContain('Tor exit circuit ready');
        expect(wrapper.find('[data-tor-dns-mismatch="false"]').exists()).toBe(true);

        // Strict mode disabled (slice A model)
        expect(wrapper.get('[data-tor-section="strict-mode"]').attributes('data-tor-strict-state')).toBe('disabled');
        expect(wrapper.get('[data-tor-strict-state-badge]').text()).toBe('Disabled');
        expect(wrapper.get('[data-tor-strict-enforced]').attributes('data-tor-strict-enforced-state')).toBe('not-enforced');
        expect(wrapper.get('[data-tor-strict-enforced]').text()).toContain('Strict mode not enforced');
        expect(wrapper.get('[data-tor-strict-note]').text()).toContain('Strict mode disabled');
        expect(wrapper.get('[data-tor-strict-reason]').text()).toBe('Strict mode disabled');
        expect(wrapper.get('[data-tor-section="strict-mode"]').text()).toContain('Supported');
        expect(wrapper.findAll('[data-tor-strict-block]')).toHaveLength(4);
        expect(wrapper.find('[data-tor-strict-planned]').exists()).toBe(false);
        expect(wrapper.get('[data-tor-capability="strictModeEnforcement"]').text()).toContain('Yes');

        // Notes/capabilities translated, no raw tokens
        expect(wrapper.get('[data-tor-notes]').text()).toContain('TLS-forwarder and QUIC-proxy bypass paths are not inspected.');
        expect(wrapper.get('[data-tor-notes]').text()).not.toContain('tls_quic_bypass_not_inspected');
        expect(wrapper.get('[data-tor-capability="deviceBoundLeakProbe"]').text()).toContain('No');
        expect(wrapper.text()).not.toContain('adminconsole.doctor.tor');
    });

    it('renders exit mismatch, measured latency, newest disturbance and a DNS mismatch with warnings', async () => {
        const status = makeStatus('device:1', {
            exitNodes: {
                configuredCountries: ['de'],
                actual: { country: 'nl', exitNickname: 'nlrelay', exitAddress: '203.0.113.9' },
                mismatch: true,
                warnings: ['exit_country_mismatch']
            },
            latency: {
                measured: true,
                lastProbe: { at: '2027-01-01T09:58:00Z', latencyMs: 55, target: 'ipv4.eblocker.org', family: 'ipv4', method: 'tor_dns', outcome: 'over_tor', success: true, runId: 'run-tor' },
                messageKey: null
            },
            disturbance: {
                hasDisturbance: true,
                last: { at: '2027-01-01T09:55:00Z', level: 'WARN', event: 'STATUS_CLIENT', message: 'Circuit failed' },
                lastReconnectFailure: { at: '2027-01-01T09:54:00Z', reason: 'timeout' },
                since: '2027-01-01T09:50:00Z',
                sinceLabel: 'retained',
                messageKey: 'adminconsole.doctor.tor.disturbance.present'
            },
            dnsPath: {
                resolver: '1.1.1.1',
                defaultResolver: 'tor',
                assignedResolver: '1.1.1.1',
                resolverSource: 'device_override',
                usesTorResolver: false,
                deviceRoutedThroughTor: true,
                overTor: false,
                steps: dnsSteps({ resolver: 'upstream', torDnsPort: 'not_used', torExit: 'not_used' }),
                mismatch: true,
                warnings: ['dns_not_over_tor']
            },
            warnings: ['exit_country_mismatch', 'dns_not_over_tor']
        });
        const mounted = mountTorDoctor({
            query: '?view=tor&deviceId=device:1',
            backendOverrides: { statusByDevice: { 'device:1': status } }
        });
        wrapper = mounted.wrapper;
        await flush();

        expect(wrapper.get('[data-tor-exit-mismatch="mismatch"]').text()).toContain('do not match the actual exit country');
        expect(wrapper.get('[data-tor-exit-country]').text()).toBe('NL');
        expect(wrapper.get('[data-tor-latency]').attributes('data-tor-latency')).toBe('measured');
        expect(wrapper.get('[data-tor-latency-ms]').text()).toBe('55 ms');
        expect(wrapper.get('[data-tor-latency-at]').text()).toContain('2027');
        expect(wrapper.get('[data-tor-disturbance]').attributes('data-tor-disturbance')).toBe('present');
        expect(wrapper.get('[data-tor-disturbance-last]').text()).toContain('Warning');
        expect(wrapper.get('[data-tor-disturbance-last]').text()).toContain('Circuit failed');
        expect(wrapper.get('[data-tor-disturbance-reconnect]').text()).toContain('Control timeout');
        expect(wrapper.get('[data-tor-disturbance-since]').text()).toContain('retained pre-restart entries present');
        expect(wrapper.get('[data-tor-dns-mismatch="true"]').text()).toContain('does not match the Tor routing');
        expect(wrapper.get('[data-tor-dns-warning="dns_not_over_tor"]').text()).toBe('DNS is not resolved over Tor although the device is routed through Tor.');
        expect(wrapper.get('[data-tor-warning="exit_country_mismatch"]').text()).toBe('Configured exit country does not match the actual exit country.');
        expect(wrapper.get('[data-tor-dns-resolver]').text()).toContain('device override');
        expect(wrapper.text()).not.toContain('dns_not_over_tor');
    });

    it('reports unknown exit country and unknown mismatch honestly', async () => {
        const status = makeStatus('device:1', {
            exitNodes: {
                actual: { country: null, countrySource: null, reason: 'country_unknown', exitAddress: '203.0.113.9' },
                mismatch: null,
                warnings: ['exit_country_unknown']
            }
        });
        const mounted = mountTorDoctor({
            query: '?view=tor&deviceId=device:1',
            backendOverrides: { statusByDevice: { 'device:1': status } }
        });
        wrapper = mounted.wrapper;
        await flush();
        expect(wrapper.get('[data-tor-exit-mismatch="unknown"]').text()).toContain('Cannot verify the exit country match');
        expect(wrapper.get('[data-tor-exit-country]').text()).toBe('Unknown');
        expect(wrapper.get('[data-tor-exit-reason]').text()).toContain('Country unknown (local GeoIP has no entry)');
        expect(wrapper.get('[data-tor-exit-warning="exit_country_unknown"]').text()).toBe('Actual exit country is unknown.');
    });

    it('states non-Tor/disabled devices explicitly instead of a misleading 0 % and refetches on device switch', async () => {
        const disabled = makeStatus('device:2', {
            usesTor: false,
            deviceState: 'tor_disabled',
            status: 'tor_disabled',
            statusMessageKey: 'adminconsole.doctor.tor.status.torDisabled',
            bootstrap: { available: false, reason: 'tor_disabled' },
            circuitEstablished: null,
            control: { available: false, reason: 'tor_disabled' },
            exitNodes: { configuredCountries: ['de'], actual: { country: null, reason: 'tor_disabled' }, mismatch: null, warnings: [] },
            dnsPath: {
                resolver: 'tor',
                defaultResolver: 'tor',
                assignedResolver: null,
                resolverSource: 'default',
                usesTorResolver: true,
                deviceRoutedThroughTor: false,
                overTor: false,
                steps: dnsSteps({ device: 'tor_disabled', torExit: 'not_used' }),
                mismatch: true,
                warnings: ['dns_tor_without_tor_routing']
            },
            warnings: ['tor_disabled', 'dns_tor_without_tor_routing']
        });
        let resolveSecond: (value: MockResponseSpec) => void = () => undefined;
        let secondPending: Promise<MockResponseSpec> | null = null;
        const mounted = mountTorDoctor({
            query: '?view=tor&deviceId=device:1',
            backendOverrides: {
                statusByDevice: {
                    'device:1': makeStatus('device:1'),
                    'device:2': () => {
                        secondPending = new Promise<MockResponseSpec>((resolve) => {
                            resolveSecond = resolve;
                        });
                        return secondPending;
                    }
                }
            }
        });
        wrapper = mounted.wrapper;
        await flush();

        const select = wrapper.get('[data-tor-device-select]');
        await select.setValue('device:2');
        await flush(10);
        // Stale device:1 data cleared while device:2 is loading.
        expect(wrapper.find('[data-tor-status-details]').exists()).toBe(false);
        expect(wrapper.find('[data-tor-loading]').exists()).toBe(true);
        expect(mounted.backend.state.statusCalls).toEqual(['device:1', 'device:2']);
        resolveSecond!({ body: disabled });
        await flush();

        expect(wrapper.get('[data-tor-status-details]').attributes('data-tor-status')).toBe('tor_disabled');
        expect(wrapper.get('[data-tor-status-details]').attributes('data-tor-device-state')).toBe('tor_disabled');
        expect(wrapper.get('[data-tor-not-using-tor]').text()).toContain('not routed through Tor');
        expect(wrapper.get('[data-tor-bootstrap-not-applicable]').text()).toContain('Tor is not used by this device');
        expect(wrapper.find('[data-tor-bootstrap-percentage]').exists()).toBe(false);
        expect(wrapper.find('[data-tor-bootstrap-progress]').exists()).toBe(false);
        expect(wrapper.get('#doctor-tor-probe-title').text()).toBe('Path check (TOR_PROBE)');
        expect(wrapper.get('[data-tor-status-details]').findAll('.tor-progress')).toHaveLength(0);
        expect(wrapper.get('[data-tor-device-state-label]').text()).toBe('Tor disabled for this device');
        expect(wrapper.find('[data-tor-dns-mismatch="true"]').exists()).toBe(true);
        expect(wrapper.get('[data-tor-dns-warning="dns_tor_without_tor_routing"]').text()).toBe('DNS uses the Tor resolver although the device is not routed through Tor.');
    });

    it('discards late responses from a previous device selection and renders device_disabled/not_routed states', async () => {
        let resolveFirst: (value: MockResponseSpec) => void = () => undefined;
        const mounted = mountTorDoctor({
            query: '?view=tor&deviceId=device:1',
            backendOverrides: {
                statusByDevice: {
                    'device:1': () => new Promise<MockResponseSpec>((resolve) => {
                        resolveFirst = resolve;
                    }),
                    'device:2': makeStatus('device:2', {
                        usesTor: false,
                        deviceState: 'device_disabled',
                        status: 'device_disabled',
                        statusMessageKey: 'adminconsole.doctor.tor.status.deviceDisabled',
                        bootstrap: { available: false, reason: 'device_disabled' },
                        circuitEstablished: null,
                        exitNodes: { configuredCountries: [], actual: { reason: 'device_disabled' }, mismatch: null, warnings: [] },
                        dnsPath: {
                            resolver: 'tor',
                            defaultResolver: 'tor',
                            assignedResolver: null,
                            resolverSource: 'default',
                            usesTorResolver: true,
                            deviceRoutedThroughTor: false,
                            overTor: false,
                            steps: dnsSteps({ device: 'device_disabled', torExit: 'not_used' }),
                            mismatch: true,
                            warnings: ['dns_tor_without_tor_routing']
                        },
                        warnings: ['device_disabled']
                    })
                }
            }
        });
        wrapper = mounted.wrapper;
        await flush(10);
        await wrapper.get('[data-tor-device-select]').setValue('device:2');
        await flush();
        expect(wrapper.get('[data-tor-status-details]').attributes('data-tor-device-state')).toBe('device_disabled');
        // Late response for device:1 must be ignored.
        resolveFirst!({ body: makeStatus('device:1') });
        await flush();
        expect(wrapper.get('[data-tor-status-details]').attributes('data-tor-device-state')).toBe('device_disabled');
        expect(wrapper.get('[data-tor-status-badge]').text()).toBe('Device disabled');
    });

    it('shows loading, error, retry and 403/401/invalid-device errors', async () => {
        let resolveStatus: (value: MockResponseSpec) => void = () => undefined;
        let mode: 'pending' | 'ready' = 'pending';
        let failNext = false;
        const mounted = mountTorDoctor({
            query: '?view=tor&deviceId=device:1',
            backendOverrides: {
                statusHandler: async () => {
                    if (mode === 'pending') {
                        return new Promise<MockResponseSpec>((resolve) => {
                            resolveStatus = resolve;
                        });
                    }
                    if (failNext) {
                        return { status: 500, body: { error: 'boom' } };
                    }
                    return { body: makeStatus('device:1') };
                }
            }
        });
        wrapper = mounted.wrapper;
        await flush(10);
        expect(wrapper.find('[data-tor-loading]').exists()).toBe(true);
        mode = 'ready';
        resolveStatus({ body: makeStatus('device:1') });
        await flush();
        expect(wrapper.find('[data-tor-status-details]').exists()).toBe(true);

        // Manual refresh failure shows error and keeps stale data with a retry banner.
        failNext = true;
        await wrapper.get('[data-tor-refresh]').trigger('click');
        await flush();
        expect(wrapper.get('[data-tor-refresh-error]').text()).toContain('Tor status is currently unavailable.');
        expect(wrapper.find('[data-tor-status-details]').exists()).toBe(true);
        failNext = false;
        await wrapper.get('[data-tor-refresh-retry]').trigger('click');
        await flush();
        expect(wrapper.find('[data-tor-refresh-error]').exists()).toBe(false);

        // 403 forbidden
        mounted.backend.state.statusHandler = async () => ({ status: 403, body: { error: 'forbidden' } });
        await wrapper.get('[data-tor-refresh]').trigger('click');
        await flush();
        expect(wrapper.get('[data-tor-refresh-error]').text()).toContain('You do not have permission');

        // 403 inactive
        mounted.backend.state.statusHandler = async () => ({ status: 403, body: 'adminconsole.developer.error.inactive' });
        await wrapper.get('[data-tor-refresh]').trigger('click');
        await flush();
        expect(wrapper.get('[data-tor-refresh-error]').text()).toContain('Developer mode is not active.');

        // 401 session expired
        mounted.backend.state.statusHandler = async () => ({ status: 401, body: 'error.token.none' });
        await wrapper.get('[data-tor-refresh]').trigger('click');
        await flush();
        expect(wrapper.get('[data-tor-refresh-error]').text()).toContain('session has expired');

        // 400 invalid device
        mounted.backend.state.statusHandler = async () => ({ status: 400, body: { error: 'adminconsole.diagnostics.error.invalidDevice' } });
        await wrapper.get('[data-tor-refresh]').trigger('click');
        await flush();
        expect(wrapper.get('[data-tor-refresh-error]').text()).toContain('selected device is invalid or unknown');
    });

    it('refreshes manually and on focus only after the cache TTL, never polls by default', async () => {
        let now = 1_000_000;
        vi.spyOn(Date, 'now').mockImplementation(() => now);
        const mounted = mountTorDoctor({
            query: '?view=tor&deviceId=device:1',
            backendOverrides: { statusByDevice: { 'device:1': makeStatus('device:1') } }
        });
        wrapper = mounted.wrapper;
        await flush();
        expect(mounted.backend.state.statusCalls).toHaveLength(1);

        // Focus within TTL does not refetch.
        window.dispatchEvent(new Event('focus'));
        await flush();
        expect(mounted.backend.state.statusCalls).toHaveLength(1);

        // Focus after TTL refetches once.
        now += 4000;
        window.dispatchEvent(new Event('focus'));
        await flush();
        expect(mounted.backend.state.statusCalls).toHaveLength(2);

        // No default polling: advancing time without events does not fetch.
        now += 60000;
        await new Promise((resolve) => setTimeout(resolve, 20));
        await flush();
        expect(mounted.backend.state.statusCalls).toHaveLength(2);

        await wrapper.get('[data-tor-refresh]').trigger('click');
        await flush();
        expect(mounted.backend.state.statusCalls).toHaveLength(3);
    });

    it('prompts for a device when none is selected and accepts backend tab=tor deep links', async () => {
        const mounted = mountTorDoctor({
            query: '?view=tor',
            backendOverrides: { statusByDevice: { 'device:1': makeStatus('device:1') } }
        });
        wrapper = mounted.wrapper;
        await flush();
        expect(wrapper.get('[data-tor-select-device]').text()).toContain('Select a single device');
        expect(wrapper.findAll('[data-tor-quick-device]')).toHaveLength(2);
        expect(mounted.backend.state.statusCalls).toHaveLength(0);
        await wrapper.get('[data-tor-quick-device="device:1"]').trigger('click');
        await flush();
        expect(mounted.backend.state.statusCalls).toEqual(['device:1']);
        expect(wrapper.find('[data-tor-status-details]').exists()).toBe(true);
        expect(new URLSearchParams(window.location.hash.split('?')[1] || '').get('deviceId')).toBe('device:1');

        wrapper.unmount();
        wrapper = undefined;
        const deep = mountTorDoctor({
            location: '/settings/#!/doctor?tab=tor&deviceId=device:1',
            backendOverrides: { statusByDevice: { 'device:1': makeStatus('device:1') } }
        });
        wrapper = deep.wrapper;
        await flush();
        expect(wrapper.get('[data-doctor-tab="tor"]').attributes('aria-selected')).toBe('true');
        expect(deep.backend.state.statusCalls).toEqual(['device:1']);
        expect(wrapper.find('[data-tor-status-details]').exists()).toBe(true);
    });
});

describe('Doctor Tor view - strict mode states', () => {
    it('renders active strict enforcement state, active blocks, timestamps and capabilities', async () => {
        const status = makeStatus('device:1', {
            strictMode: {
                deviceId: 'device:1',
                supported: true,
                available: true,
                enabled: true,
                enforced: true,
                failClosed: true,
                reason: null,
                noteKey: 'adminconsole.doctor.tor.strictMode.enforced',
                state: 'active',
                outageSince: null,
                lastTransitionAt: '2027-01-01T09:55:00Z',
                appliedAt: '2027-01-01T09:55:01Z',
                generation: 7,
                blocks: { ipv4: false, ipv6: true, quic: true, lan: false },
                plannedBlocks: []
            }
        });
        const mounted = mountTorDoctor({
            query: '?view=tor&deviceId=device:1',
            backendOverrides: { statusByDevice: { 'device:1': status } }
        });
        wrapper = mounted.wrapper;
        await flush();
        const section = wrapper.get('[data-tor-section="strict-mode"]');
        expect(section.attributes('data-tor-strict-state')).toBe('active');
        expect(section.get('[data-tor-strict-state-badge]').text()).toBe('Active (fail-closed)');
        expect(section.get('[data-tor-strict-enforced]').attributes('data-tor-strict-enforced-state')).toBe('enforced');
        expect(section.get('[data-tor-strict-enforced]').text()).toBe('Strict mode enforced (fail-closed)');
        expect(section.get('[data-tor-strict-note]').text()).toBe('Strict mode enforced (fail-closed)');
        expect(section.find('[data-tor-strict-reason]').exists()).toBe(false);
        expect(section.find('[data-tor-strict-outage]').exists()).toBe(false);
        expect(section.find('[data-tor-strict-unknown]').exists()).toBe(false);
        expect(section.get('[data-tor-strict-block="ipv4"]').attributes('data-tor-strict-block-active')).toBe('false');
        expect(section.get('[data-tor-strict-block="ipv4"]').text()).toContain('IPv4: No');
        expect(section.get('[data-tor-strict-block="ipv6"]').attributes('data-tor-strict-block-active')).toBe('true');
        expect(section.get('[data-tor-strict-block="ipv6"]').text()).toContain('IPv6: Yes');
        expect(section.get('[data-tor-strict-block="quic"]').attributes('data-tor-strict-block-active')).toBe('true');
        expect(section.get('[data-tor-strict-block="lan"]').attributes('data-tor-strict-block-active')).toBe('false');
        expect(section.get('[data-tor-strict-generation]').text()).toBe('7');
        expect(section.get('[data-tor-strict-applied-at]').text()).toContain('2027');
        expect(section.get('[data-tor-strict-last-transition]').text()).toContain('2027');
        expect(section.get('[data-tor-strict-enabled]').text()).toBe('Yes');
        expect(section.get('[data-tor-strict-fail-closed]').text()).toBe('Yes');
        expect(section.find('[data-tor-strict-planned]').exists()).toBe(false);
        expect(wrapper.get('[data-tor-capability="strictModeEnforcement"]').text()).toContain('Yes');
        expect(wrapper.text()).not.toContain('adminconsole.doctor.tor');
    });

    it('renders outage state with fail-closed warning, outage timestamp and all blocks active', async () => {
        const status = makeStatus('device:1', {
            strictMode: {
                deviceId: 'device:1',
                supported: true,
                available: true,
                enabled: true,
                enforced: true,
                failClosed: true,
                reason: null,
                noteKey: 'adminconsole.doctor.tor.strictMode.enforced',
                state: 'outage',
                outageSince: '2027-01-01T09:50:00Z',
                lastTransitionAt: '2027-01-01T09:50:02Z',
                appliedAt: '2027-01-01T09:50:02Z',
                generation: 8,
                blocks: { ipv4: true, ipv6: true, quic: true, lan: true },
                plannedBlocks: []
            }
        });
        const mounted = mountTorDoctor({
            query: '?view=tor&deviceId=device:1',
            backendOverrides: { statusByDevice: { 'device:1': status } }
        });
        wrapper = mounted.wrapper;
        await flush();
        const section = wrapper.get('[data-tor-section="strict-mode"]');
        expect(section.attributes('data-tor-strict-state')).toBe('outage');
        expect(section.get('[data-tor-strict-state-badge]').text()).toBe('Outage (fail-closed)');
        const outage = section.get('[data-tor-strict-outage]');
        expect(outage.text()).toContain('Tor outage');
        expect(outage.text()).toContain('LAN and admin access');
        expect(outage.text()).toContain('DNS');
        expect(section.get('[data-tor-strict-outage-since]').text()).toContain('2027');
        for (const block of ['ipv4', 'ipv6', 'quic', 'lan']) {
            expect(section.get('[data-tor-strict-block="' + block + '"]').attributes('data-tor-strict-block-active')).toBe('true');
        }
        expect(section.get('[data-tor-strict-enforced]').text()).toBe('Strict mode enforced (fail-closed)');
    });

    it('renders pending/unknown enforcement honestly with warning and no enforced claim', async () => {
        const status = makeStatus('device:1', {
            strictMode: {
                deviceId: 'device:1',
                supported: true,
                available: true,
                enabled: true,
                enforced: false,
                failClosed: false,
                reason: 'enforcement_pending',
                noteKey: 'adminconsole.doctor.tor.strictMode.enforcementPending',
                state: 'unknown',
                generation: 3,
                blocks: { ipv4: false, ipv6: false, quic: false, lan: false },
                plannedBlocks: []
            }
        });
        const mounted = mountTorDoctor({
            query: '?view=tor&deviceId=device:1',
            backendOverrides: { statusByDevice: { 'device:1': status } }
        });
        wrapper = mounted.wrapper;
        await flush();
        const section = wrapper.get('[data-tor-section="strict-mode"]');
        expect(section.attributes('data-tor-strict-state')).toBe('unknown');
        expect(section.get('[data-tor-strict-state-badge]').text()).toBe('Unknown (fail-closed)');
        expect(section.get('[data-tor-strict-enforced]').attributes('data-tor-strict-enforced-state')).toBe('not-enforced');
        expect(section.get('[data-tor-strict-unknown]').text()).toContain('Tor state is unknown');
        expect(section.get('[data-tor-strict-reason]').text()).toBe('Enforcement pending');
        expect(section.get('[data-tor-strict-note]').text()).toBe('Strict-mode enforcement pending');
        expect(section.get('[data-tor-strict-enabled]').text()).toBe('Yes');
        expect(section.get('[data-tor-strict-fail-closed]').text()).toBe('No');
        expect(section.get('[data-tor-strict-block="ipv4"]').attributes('data-tor-strict-block-active')).toBe('false');
    });

    it('renders enforcement failure and device-disabled reasons with localized messages', async () => {
        const failed = makeStatus('device:1', {
            strictMode: {
                deviceId: 'device:1',
                supported: true,
                available: true,
                enabled: true,
                enforced: false,
                failClosed: false,
                reason: 'enforcement_failed',
                noteKey: 'adminconsole.doctor.tor.strictMode.enforcementFailed',
                state: 'active',
                generation: 4,
                blocks: { ipv4: false, ipv6: false, quic: false, lan: false },
                plannedBlocks: []
            }
        });
        const mounted = mountTorDoctor({
            query: '?view=tor&deviceId=device:1',
            backendOverrides: { statusByDevice: { 'device:1': failed } }
        });
        wrapper = mounted.wrapper;
        await flush();
        let section = wrapper.get('[data-tor-section="strict-mode"]');
        expect(section.attributes('data-tor-strict-state')).toBe('active');
        expect(section.get('[data-tor-strict-reason]').text()).toBe('Enforcement failed');
        expect(section.get('[data-tor-strict-note]').text()).toBe('Strict-mode enforcement failed');
        expect(section.get('[data-tor-strict-enforced]').attributes('data-tor-strict-enforced-state')).toBe('not-enforced');
        wrapper.unmount();
        wrapper = undefined;

        const disabled = makeStatus('device:2', {
            usesTor: false,
            deviceState: 'device_disabled',
            status: 'device_disabled',
            statusMessageKey: 'adminconsole.doctor.tor.status.deviceDisabled',
            strictMode: {
                deviceId: 'device:2',
                supported: true,
                available: false,
                enabled: false,
                enforced: false,
                failClosed: false,
                reason: 'device_disabled',
                noteKey: 'adminconsole.doctor.tor.strictMode.deviceDisabled',
                state: 'disabled',
                blocks: { ipv4: false, ipv6: false, quic: false, lan: false },
                plannedBlocks: []
            }
        });
        const second = mountTorDoctor({
            query: '?view=tor&deviceId=device:2',
            backendOverrides: { statusByDevice: { 'device:2': disabled } }
        });
        wrapper = second.wrapper;
        await flush();
        section = wrapper.get('[data-tor-section="strict-mode"]');
        expect(section.attributes('data-tor-strict-state')).toBe('disabled');
        expect(section.get('[data-tor-strict-state-badge]').text()).toBe('Disabled');
        expect(section.get('[data-tor-strict-reason]').text()).toBe('Device disabled');
        expect(section.get('[data-tor-strict-note]').text()).toBe('Strict mode inactive: device is disabled');
        expect(section.get('[data-tor-strict-supported]').text()).toBe('Yes');
        expect(section.get('[data-tor-strict-available]').text()).toBe('No');
    });
});

describe('Doctor Tor view - TOR_PROBE panel and tool card', () => {
    it('starts a path check from the Tor view after confirmation and shows the active run', async () => {
        const mounted = mountTorDoctor({
            query: '?view=tor&deviceId=device:1',
            backendOverrides: {
                statusByDevice: { 'device:1': makeStatus('device:1') }
            }
        });
        wrapper = mounted.wrapper;
        await flush();
        expect(wrapper.find('[data-tor-probe-empty]').exists()).toBe(true);
        await wrapper.get('[data-tor-probe-start-path]').trigger('click');
        expect(wrapper.find('[data-doctor-start-dialog]').exists()).toBe(true);
        expect(wrapper.find('[data-doctor-risk-checkbox]').exists()).toBe(false);
        await wrapper.get('[data-doctor-confirm-start]').trigger('click');
        await flush();

        expect(mounted.backend.state.startBodies).toHaveLength(1);
        const body = mounted.backend.state.startBodies[0];
        expect(body.tool).toBe('TOR_PROBE');
        expect(body.deviceId).toBe('device:1');
        expect(body.params.mode).toBe('path');
        expect(body.params.confirm).toBeUndefined();
        expect(body.origin.view).toBe('doctor:tor');
        expect(wrapper.find('[data-tor-probe-empty]').exists()).toBe(false);
        expect(wrapper.find('[data-tor-probe-active]').exists()).toBe(true);
        expect(wrapper.find('[data-tor-probe-active] [data-run-id]').exists()).toBe(true);
    });

    it('blocks strict-abort in the Tor view until the dialog risk checkbox is confirmed, then sends confirm:true', async () => {
        const mounted = mountTorDoctor({
            query: '?view=tor&deviceId=device:1',
            backendOverrides: { statusByDevice: { 'device:1': makeStatus('device:1') } }
        });
        wrapper = mounted.wrapper;
        await flush();
        await wrapper.get('[data-tor-probe-start-strict]').trigger('click');
        await flush(5);
        expect(wrapper.get('[data-doctor-risk-warning]').text()).toContain('temporarily interrupts Tor globally for all devices');
        expect(wrapper.get('[data-doctor-risk-warning]').text()).toContain('strict devices block fail-closed');
        expect(wrapper.findAll('[data-doctor-risk-item]').length).toBeGreaterThan(0);
        const confirm = wrapper.get('[data-doctor-confirm-start]');
        expect(confirm.attributes('disabled')).toBeDefined();
        await confirm.trigger('click');
        await flush();
        expect(mounted.backend.state.startBodies).toHaveLength(0);

        await wrapper.get('[data-doctor-risk-checkbox]').setValue(true);
        await flush(5);
        expect(wrapper.get('[data-doctor-confirm-start]').attributes('disabled')).toBeUndefined();
        await wrapper.get('[data-doctor-confirm-start]').trigger('click');
        await flush();
        expect(mounted.backend.state.startBodies).toHaveLength(1);
        expect(mounted.backend.state.startBodies[0].params.mode).toBe('strict-abort');
        expect(mounted.backend.state.startBodies[0].params.confirm).toBe(true);
    });

    it('renders the latest completed TOR_PROBE result in the Tor view and opens run details', async () => {
        const completed = makeRun('TOR_PROBE', {
            id: 'run-tor-done',
            state: 'COMPLETED',
            startedAt: '2027-01-01T09:59:00Z',
            finishedAt: '2027-01-01T09:59:02Z',
            result: makeProbeResult(),
            resultAvailable: true,
            resultLinks: { tor: '/settings/#!/doctor?tab=tor&deviceId=device%3A1' }
        });
        const mounted = mountTorDoctor({
            query: '?view=tor&deviceId=device:1',
            backendOverrides: {
                recent: [completed],
                statusByDevice: { 'device:1': makeStatus('device:1') }
            }
        });
        wrapper = mounted.wrapper;
        await flush();
        const latest = wrapper.get('[data-tor-probe-latest-run]');
        expect(latest.attributes('data-tor-probe-run-id')).toBe('run-tor-done');
        expect(latest.get('[data-tor-probe-latest-state]').text()).toBe('Completed');
        expect(latest.findAll('[data-tor-probe-row]')).toHaveLength(2);
        expect(latest.get('[data-tor-probe-row][data-tor-probe-outcome="over_tor"]').text()).toContain('Over Tor');
        expect(latest.get('[data-tor-probe-row][data-tor-probe-outcome="failed"]').text()).toContain('Timeout');
        expect(latest.get('[data-tor-probe-open-tor]').attributes('href')).toContain('#!/doctor?tab=tor');
        await latest.get('[data-tor-probe-open-run]').trigger('click');
        await flush();
        expect(wrapper.get('[data-doctor-tab="runs"]').attributes('aria-selected')).toBe('true');
    });

    it('maps the strict-abort conflict to the active run', async () => {
        const activeRun = makeRun('TOR_PROBE', { id: 'run-active-tor' });
        const mounted = mountTorDoctor({
            query: '?view=tor&deviceId=device:1',
            backendOverrides: {
                active: [],
                statusByDevice: { 'device:1': makeStatus('device:1') },
                startHandler: async () => ({
                    status: 409,
                    body: {
                        error: 'adminconsole.diagnostics.error.conflictActiveTorProbe',
                        activeRunId: 'run-active-tor',
                        reason: 'torProbe'
                    }
                })
            }
        });
        wrapper = mounted.wrapper;
        await flush();
        await wrapper.get('[data-tor-probe-start-strict]').trigger('click');
        await wrapper.get('[data-doctor-risk-checkbox]').setValue(true);
        await wrapper.get('[data-doctor-confirm-start]').trigger('click');
        await flush();
        const error = wrapper.get('[data-tor-probe-error]');
        expect(error.text()).toContain('A strict-mode abort check is already running.');
        expect(error.get('[data-tor-probe-conflict]').text()).toContain('A strict-mode abort check is already running.');
        expect(error.get('[data-tor-probe-conflict-run]').text()).toContain('run-active-tor');
        // show run button works and focuses the run in the runs view when present.
        void activeRun;
        mounted.backend.state.recent.push(makeRun('TOR_PROBE', { id: 'run-active-tor', state: 'RUNNING' }));
        await wrapper.get('[data-tor-probe-conflict-open]').trigger('click');
        await flush();
        expect(wrapper.get('[data-doctor-tab="runs"]').attributes('aria-selected')).toBe('true');
    });

    it('renders TOR_PROBE as a real tool card with path/strict form, dynamic paramFields and confirmation gate', async () => {
        const mounted = mountTorDoctor({
            query: '?view=tools&tool=TOR_PROBE&deviceId=device:1',
            backendOverrides: { statusByDevice: { 'device:1': makeStatus('device:1') } }
        });
        wrapper = mounted.wrapper;
        await flush();
        const card = wrapper.get('[data-tool-card="TOR_PROBE"]');
        expect(card.attributes('data-tool-availability')).toBe('available');
        expect(card.find('[data-tool-placeholder]').exists()).toBe(false);
        expect(card.get('[data-tool-availability-badge]').text()).toBe('Available');
        expect(card.get('[data-tool-gating]').text()).toBe('Active developer mode required');
        const modeSelect = card.get('[data-tor-mode-select="TOR_PROBE"]');
        expect(modeSelect.findAll('option').map((option) => option.attributes('value'))).toEqual(['path', 'strict-abort']);
        expect(card.find('[data-tor-strict-warning]').exists()).toBe(false);
        await modeSelect.setValue('strict-abort');
        await flush(5);
        expect(card.get('[data-tor-strict-warning]').text()).toContain('temporarily interrupts Tor globally for all devices');
        expect(card.get('[data-tor-strict-warning]').text()).toContain('Saved Tor settings');

        await card.get('[data-tool-start="TOR_PROBE"]').trigger('click');
        await flush(5);
        expect(wrapper.find('[data-doctor-start-dialog]').exists()).toBe(true);
        expect(wrapper.get('[data-doctor-confirm-params]').text()).toContain('Strict-mode abort check');
        expect(wrapper.get('[data-doctor-risk-warning]').text()).toContain('Interrupts Tor globally');
        expect(wrapper.get('[data-doctor-confirm-start]').attributes('disabled')).toBeDefined();
        await wrapper.get('[data-doctor-confirm-start]').trigger('click');
        await flush();
        expect(mounted.backend.state.startBodies).toHaveLength(0);
        await wrapper.get('[data-doctor-risk-checkbox]').setValue(true);
        await flush(5);
        await wrapper.get('[data-doctor-confirm-start]').trigger('click');
        await flush();
        expect(mounted.backend.state.startBodies).toHaveLength(1);
        expect(mounted.backend.state.startBodies[0].params.mode).toBe('strict-abort');
        expect(mounted.backend.state.startBodies[0].params.confirm).toBe(true);
        expect(mounted.backend.state.startBodies[0].origin.view).toBe('doctor:tools');
        expect(card.find('[data-tool-started-notice]').exists()).toBe(true);

        // Path mode sends mode=path and omits confirm.
        await wrapper.get('[data-tor-mode-select="TOR_PROBE"]').setValue('path');
        await card.get('[data-tool-start="TOR_PROBE"]').trigger('click');
        await flush(5);
        expect(wrapper.find('[data-doctor-risk-checkbox]').exists()).toBe(false);
        await wrapper.get('[data-doctor-confirm-start]').trigger('click');
        await flush();
        expect(mounted.backend.state.startBodies).toHaveLength(2);
        expect(mounted.backend.state.startBodies[1].params.mode).toBe('path');
        expect(mounted.backend.state.startBodies[1].params.confirm).toBeUndefined();
    });

    it('does not render mode/confirm fields when the descriptor omits them and gates inactive developer mode', async () => {
        const tools = toolDescriptors().map((entry) => (entry.id === 'TOR_PROBE'
            ? { ...entry, paramFields: [] }
            : entry));
        const mounted = mountTorDoctor({
            query: '?view=tools&tool=TOR_PROBE&deviceId=device:1',
            backendOverrides: { tools }
        });
        wrapper = mounted.wrapper;
        await flush();
        const card = wrapper.get('[data-tool-card="TOR_PROBE"]');
        expect(card.find('[data-tor-mode-select]').exists()).toBe(false);
        expect(card.find('[data-tor-probe-hint]').exists()).toBe(false);
        await card.get('[data-tool-start="TOR_PROBE"]').trigger('click');
        await wrapper.get('[data-doctor-confirm-start]').trigger('click');
        await flush();
        const body = mounted.backend.state.startBodies[0];
        expect(body.params.mode).toBeUndefined();
        expect(body.params.confirm).toBeUndefined();

        wrapper.unmount();
        wrapper = undefined;
        const inactive = mountTorDoctor({
            query: '?view=tools&tool=TOR_PROBE&deviceId=device:1',
            developerActive: false
        });
        wrapper = inactive.wrapper;
        await flush();
        const inactiveCard = wrapper.get('[data-tool-card="TOR_PROBE"]');
        expect(inactiveCard.find('[data-tool-gating-inactive]').exists()).toBe(true);
        expect(inactiveCard.get('[data-tool-start="TOR_PROBE"]').attributes('disabled')).toBeDefined();
    });

    it('keeps Tor probe results structured in the runs view (no generic JSON fallback)', async () => {
        const completed = makeRun('TOR_PROBE', {
            id: 'run-tor-runs',
            state: 'COMPLETED',
            result: makeProbeResult(),
            resultAvailable: true,
            resultLinks: { tor: '/settings/#!/doctor?tab=tor&deviceId=device%3A1' }
        });
        const mounted = mountTorDoctor({
            query: '?view=runs',
            backendOverrides: { recent: [completed] }
        });
        wrapper = mounted.wrapper;
        await flush();
        await wrapper.get('[data-recent-toggle="run-tor-runs"]').trigger('click');
        await flush();
        const detail = wrapper.get('.doctor-recent-detail [data-run-id="run-tor-runs"]');
        expect(detail.find('[data-tor-probe-result]').exists()).toBe(true);
        expect(detail.find('[data-run-generic-result]').exists()).toBe(false);
        expect(detail.get('[data-tor-probe-result]').text()).toContain('Over Tor');
        expect(detail.get('[data-tor-probe-result]').text()).not.toContain('over_tor');
    });
});
