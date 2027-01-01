import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { reactive, ref } from 'vue';
import DoctorPage from '../settings/components/pages/DoctorPage.vue';
import { settingsContextKey, type SettingsContext } from '../settings/context';
import { AdminApiClient } from '../settings/services/AdminApi';
import { NavigationController } from '../settings/router';
import { getStateByName } from '../settings/states';
import { ApiError } from '../shared/api/http';
import { DiagnosticToolsService, formatDiagnosticTime } from '../settings/services/diagnosticTools';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { createMockFetch, setLocation, settle as baseSettle, type MockHandler, type MockRequest, type MockResponseSpec } from './helpers';

const DEVICES = [
    { id: 'device:1', name: 'Living Room', ipAddresses: ['192.168.1.10'] },
    { id: 'device:2', name: 'Office', ipAddresses: ['192.168.1.11'] }
];

const DIAGNOSIS = [
    { severity: 'OKAY', audience: 'EVERYONE', tag: 'HTTPS_ENABLED', dynamicInfo: '' },
    { severity: 'WARNING', audience: 'EXPERT', tag: 'AUTOMATIC_NETWORK_MODE', dynamicInfo: 'auto' }
];

function makeDescriptors(): Array<Record<string, any>> {
    const base = {
        contextFields: ['deviceId'],
        availability: 'available',
        availabilityReason: null,
        paramFields: []
    };
    return [
        { ...base, id: 'DOCTOR_DIAGNOSIS', nameKey: 'adminconsole.diagnostics.tools.doctorDiagnosis.name', descriptionKey: 'adminconsole.diagnostics.tools.doctorDiagnosis.description', deviceRequired: false, contextFields: [], gating: 'EVERYONE', maxDurationSeconds: 30, defaultDurationSeconds: 30, resultType: 'DIAGNOSIS_TABLE', cancelSupported: false, endSupported: false, abortSupported: false, runsUntilDisabled: false },
        { ...base, id: 'PING', nameKey: 'adminconsole.diagnostics.tools.ping.name', descriptionKey: 'adminconsole.diagnostics.tools.ping.description', deviceRequired: false, gating: 'DEVELOPER_MODE', maxDurationSeconds: 15, defaultDurationSeconds: 15, resultType: 'TOOL_OUTPUT', cancelSupported: true, endSupported: true, abortSupported: true, runsUntilDisabled: false, paramFields: ['host'] },
        { ...base, id: 'TRACEROUTE', nameKey: 'adminconsole.diagnostics.tools.traceroute.name', descriptionKey: 'adminconsole.diagnostics.tools.traceroute.description', deviceRequired: false, gating: 'DEVELOPER_MODE', maxDurationSeconds: 60, defaultDurationSeconds: 60, resultType: 'TOOL_OUTPUT', cancelSupported: true, endSupported: true, abortSupported: true, runsUntilDisabled: false, paramFields: ['host'] },
        { ...base, id: 'DNS_QUERY', nameKey: 'adminconsole.diagnostics.tools.dnsQuery.name', descriptionKey: 'adminconsole.diagnostics.tools.dnsQuery.description', deviceRequired: false, gating: 'DEVELOPER_MODE', maxDurationSeconds: 10, defaultDurationSeconds: 10, resultType: 'TOOL_OUTPUT', cancelSupported: true, endSupported: true, abortSupported: false, runsUntilDisabled: false, paramFields: ['name', 'type'] },
        { ...base, id: 'SYSTEM_INFO', nameKey: 'adminconsole.diagnostics.tools.systemInfo.name', descriptionKey: 'adminconsole.diagnostics.tools.systemInfo.description', deviceRequired: false, contextFields: [], gating: 'DEVELOPER_MODE', maxDurationSeconds: 10, defaultDurationSeconds: 10, resultType: 'SYSTEM_INFO', cancelSupported: false, endSupported: false, abortSupported: false, runsUntilDisabled: false },
        { ...base, id: 'DIAGNOSTICS_REPORT', nameKey: 'adminconsole.diagnostics.tools.diagnosticsReport.name', descriptionKey: 'adminconsole.diagnostics.tools.diagnosticsReport.description', deviceRequired: false, contextFields: [], gating: 'EVERYONE', maxDurationSeconds: 120, defaultDurationSeconds: 120, resultType: 'REPORT_ARTIFACT', cancelSupported: true, endSupported: true, abortSupported: false, runsUntilDisabled: false, paramFields: ['profile'] },
        { ...base, id: 'MANUAL_RECORDING', nameKey: 'adminconsole.diagnostics.tools.manualRecording.name', descriptionKey: 'adminconsole.diagnostics.tools.manualRecording.description', deviceRequired: true, gating: 'EVERYONE', maxDurationSeconds: 1800, defaultDurationSeconds: 600, resultType: 'RECORDING_METADATA', cancelSupported: true, endSupported: true, abortSupported: false, runsUntilDisabled: false, paramFields: ['sizeLimit'] },
        { ...base, id: 'PF_DOMAIN_RECORDING', nameKey: 'adminconsole.diagnostics.tools.pfDomainRecording.name', descriptionKey: 'adminconsole.diagnostics.tools.pfDomainRecording.description', deviceRequired: true, gating: 'EVERYONE', maxDurationSeconds: 1800, defaultDurationSeconds: 1800, resultType: 'COUNTERS', cancelSupported: true, endSupported: true, abortSupported: false, runsUntilDisabled: true },
        { ...base, id: 'SSL_ERROR_RECORDING', nameKey: 'adminconsole.diagnostics.tools.sslErrorRecording.name', descriptionKey: 'adminconsole.diagnostics.tools.sslErrorRecording.description', deviceRequired: false, contextFields: [], gating: 'EVERYONE', maxDurationSeconds: 3600, defaultDurationSeconds: 3600, resultType: 'RECORDING_METADATA', cancelSupported: true, endSupported: true, abortSupported: false, runsUntilDisabled: true },
        { ...base, id: 'TOR_PROBE', nameKey: 'adminconsole.diagnostics.tools.torProbe.name', descriptionKey: 'adminconsole.diagnostics.tools.torProbe.description', deviceRequired: true, contextFields: ['range', 'compare', 'unit', 'deviceId'], gating: 'DEVELOPER_MODE', maxDurationSeconds: 30, defaultDurationSeconds: 30, resultType: 'PROBE_RESULT', cancelSupported: true, endSupported: true, abortSupported: true, runsUntilDisabled: false, availability: 'available', availabilityReason: null, paramFields: ['mode', 'confirm'] },
        { ...base, id: 'DEVICE_ANALYSIS', nameKey: 'adminconsole.diagnostics.tools.deviceAnalysis.name', descriptionKey: 'adminconsole.diagnostics.tools.deviceAnalysis.description', deviceRequired: true, contextFields: ['range', 'compare', 'unit', 'deviceId'], gating: 'DEVELOPER_MODE', maxDurationSeconds: 1800, defaultDurationSeconds: 600, resultType: 'EVENT_TIMELINE', cancelSupported: true, endSupported: true, abortSupported: false, runsUntilDisabled: false, availability: 'placeholder', availabilityReason: 'issue_99_device_analysis_pending' }
    ];
}

function descriptorFor(tool: string): Record<string, any> {
    return makeDescriptors().find((entry) => entry.id === tool)!;
}

function makeRun(tool: string, overrides: Record<string, any> = {}): Record<string, any> {
    const descriptor = descriptorFor(tool);
    return {
        id: 'run-' + tool.toLowerCase(),
        tool,
        state: 'RUNNING',
        deviceId: null,
        startedAt: '2027-01-01T09:59:00Z',
        endsAt: '2027-01-01T10:01:00Z',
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

interface BackendState {
    tools: Array<Record<string, any>>;
    active: Array<Record<string, any>>;
    recent: Array<Record<string, any>>;
    sslEnabled: boolean;
    lastStartBody: any;
    lastEndId: string | null;
    lastCancelId: string | null;
    lastReturnId: string | null;
    runsCalls: number;
    failRuns: number;
    linkFailure: { path: string; status: number; body: unknown } | null;
    startHandler: MockHandler | null;
    endHandler: MockHandler | null;
    cancelHandler: MockHandler | null;
}

function createHarnessBackend(overrides: Partial<BackendState> = {}) {
    const state: BackendState = {
        tools: makeDescriptors(),
        active: [],
        recent: [],
        sslEnabled: true,
        lastStartBody: null,
        lastEndId: null,
        lastCancelId: null,
        lastReturnId: null,
        runsCalls: 0,
        failRuns: 0,
        linkFailure: null,
        startHandler: null,
        endHandler: null,
        cancelHandler: null,
        ...overrides
    };
    const findRun = (id: string): Record<string, any> | undefined =>
        [...state.active, ...state.recent].find((run) => run.id === id);
    const finishRun = (id: string, nextState: string, extra: Record<string, any> = {}): Record<string, any> | null => {
        const index = state.active.findIndex((run) => run.id === id);
        const run = index >= 0 ? state.active.splice(index, 1)[0] : findRun(id);
        if (!run) {
            return null;
        }
        const finished = {
            ...run,
            state: nextState,
            finishedAt: '2027-01-01T10:00:05Z',
            expiresAt: '2027-01-01T11:00:05Z',
            ...extra
        };
        if (!state.recent.some((entry) => entry.id === id)) {
            state.recent.unshift(finished);
        }
        return finished;
    };
    const handler: MockHandler = async (request: MockRequest): Promise<MockResponseSpec> => {
        const path = request.url.split('?')[0];
        const method = request.method;
        if (path === '/api/adminconsole/diagnostic-tools/tools' && method === 'GET') {
            return { body: state.tools };
        }
        if (state.linkFailure && path === state.linkFailure.path) {
            return { status: state.linkFailure.status, body: state.linkFailure.body };
        }
        if (path === '/api/adminconsole/diagnostic-tools/runs' && method === 'GET') {
            state.runsCalls += 1;
            if (state.failRuns > 0) {
                state.failRuns -= 1;
                return { status: 500, body: 'adminconsole.diagnostics.error.runFailed' };
            }
            if (request.url.includes('active=true')) {
                return { body: { active: state.active, recent: [] } };
            }
            return { body: { active: state.active, recent: state.recent } };
        }
        if (path === '/api/adminconsole/diagnostic-tools/runs' && method === 'POST') {
            state.lastStartBody = request.body;
            if (state.startHandler) {
                const result = await state.startHandler(request);
                return result as MockResponseSpec;
            }
            const body = request.body as Record<string, any>;
            const descriptor = state.tools.find((entry) => entry.id === body.tool);
            const run = makeRun(body.tool, {
                id: 'run-new-' + body.tool.toLowerCase(),
                deviceId: body.deviceId || null,
                state: 'RUNNING',
                result: null,
                resultAvailable: false,
                origin: body.origin || null
            });
            state.active.push(run);
            if (!descriptor) {
                return { status: 404, body: 'adminconsole.diagnostics.error.toolNotFound' };
            }
            return { body: run };
        }
        const endMatch = /^\/api\/adminconsole\/diagnostic-tools\/runs\/([^/]+)\/(end|cancel|return)$/.exec(path);
        if (endMatch && method === 'POST') {
            const id = decodeURIComponent(endMatch[1]);
            const action = endMatch[2];
            if (action === 'end') {
                state.lastEndId = id;
                if (state.endHandler) {
                    return (await state.endHandler(request)) as MockResponseSpec;
                }
                const finished = finishRun(id, 'COMPLETED', { result: { kind: 'ping', host: 'example.org', output: 'ok', success: true }, resultAvailable: true });
                return finished ? { body: finished } : { status: 404, body: 'adminconsole.diagnostics.error.notFound' };
            }
            if (action === 'cancel') {
                state.lastCancelId = id;
                if (state.cancelHandler) {
                    return (await state.cancelHandler(request)) as MockResponseSpec;
                }
                const finished = finishRun(id, 'CANCELLED', { result: { aborted: true, incomplete: true }, resultAvailable: true });
                return finished ? { body: finished } : { status: 404, body: 'adminconsole.diagnostics.error.notFound' };
            }
            state.lastReturnId = id;
            const existing = findRun(id) || makeRun('PING', { id, state: 'COMPLETED' });
            return { body: existing };
        }
        if (path === '/api/adminconsole/diagnostics/report' && method === 'GET') {
            return { body: { jobId: 'job-9', profile: 'SHORT', state: 'FINISHED', downloadAvailable: true } };
        }
        if (path === '/api/adminconsole/diagnostics/preview' && method === 'GET') {
            return { body: { jobId: 'job-9', profile: 'SHORT', fileCount: 1, sizeBytes: 1234, manifest: { sections: [] } } };
        }
        if (path === '/api/adminconsole/recording/status' && method === 'GET') {
            return { body: 'recording stopped' };
        }
        if (path === '/api/adminconsole/recording/result' && method === 'GET') {
            return { body: { domains: ['example.org'] } };
        }
        if (path === '/api/adminconsole/ssl/errors/recording' && method === 'GET') {
            return { body: { enabled: state.sslEnabled } };
        }
        if (path === '/api/adminconsole/ssl/errors/recording' && method === 'PUT') {
            state.sslEnabled = (request.body as { enabled?: boolean })?.enabled === true;
            return { body: { enabled: state.sslEnabled } };
        }
        return { status: 404, body: 'adminconsole.diagnostics.error.notFound' };
    };
    return { state, handler, findRun };
}

interface MountOptions {
    query?: string;
    language?: 'en' | 'de';
    developerActive?: boolean;
    backendOverrides?: Partial<BackendState>;
    location?: string;
    diagnosticsDownload?: ReturnType<typeof vi.fn>;
    router?: any;
}

function mountDoctor(options: MountOptions = {}) {
    const query = options.query || '';
    setLocation(options.location || ('/settings/#!/doctor' + query));
    const backend = createHarnessBackend(options.backendOverrides);
    const mock = createMockFetch({}, backend.handler);
    const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
    const logger = { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
    const i18n = createI18n(settingsMessages, options.language || 'en');
    const router = options.router || {
        current: ref({ name: 'doctor', params: {}, query: {} }),
        goToState: vi.fn()
    };
    const developer = {
        state: reactive({ active: options.developerActive !== false }),
        isActive() {
            return developer.state.active === true;
        }
    };
    const runDiagnosis = vi.fn(async () => ({ data: DIAGNOSIS }));
    const notifications = { info: vi.fn(), warning: vi.fn(), error: vi.fn() };
    const diagnosticTools = new DiagnosticToolsService(api, logger as any);
    const ctx = {
        api,
        i18n,
        logger,
        router,
        device: { getAll: vi.fn(async () => ({ data: DEVICES })) },
        developer,
        doctor: { runDiagnosis },
        diagnosticTools,
        notifications,
        console: { getDashboardUrl: () => '/dashboard/' },
        dialogService: {},
        ...(options.diagnosticsDownload ? { diagnostics: { downloadReport: options.diagnosticsDownload } } : {})
    } as unknown as SettingsContext & Record<string, any>;
    const wrapper = mount(DoctorPage, {
        global: { provide: { [settingsContextKey]: ctx } },
        attachTo: document.body
    });
    return { wrapper, backend, mock, ctx, i18n, router, developer, notifications, runDiagnosis, diagnosticTools };
}

async function flush(rounds: number = 60): Promise<void> {
    await baseSettle(rounds);
    await baseSettle(rounds);
}

async function clickTab(wrapper: VueWrapper, view: string): Promise<void> {
    await wrapper.get('[data-doctor-tab="' + view + '"]').trigger('click');
    await settleFlush();
}

async function settleFlush(): Promise<void> {
    await flush(20);
}

let wrapper: VueWrapper | undefined;

beforeEach(() => {
    sessionStorage.clear();
});

afterEach(() => {
    wrapper?.unmount();
    wrapper = undefined;
    vi.useRealTimers();
    vi.restoreAllMocks();
    document.body.innerHTML = '';
    sessionStorage.clear();
    setLocation('/settings/');
    Object.defineProperty(document, 'hidden', { configurable: true, value: false });
});

describe('DoctorPage structure and diagnosis view', () => {
    it('renders device/context header and tabs, keeping the existing diagnosis table', async () => {
        const mounted = mountDoctor({ backendOverrides: { active: [] } });
        wrapper = mounted.wrapper;
        await flush();

        expect(wrapper.find('.settings-doctor-view').exists()).toBe(true);
        const tabs = wrapper.findAll('[role="tab"]');
        expect(tabs.map((tab) => tab.text())).toEqual(['Diagnose', 'Tools', 'Recordings', 'Tor']);
        expect(wrapper.get('[data-doctor-tab="diagnose"]').attributes('aria-selected')).toBe('true');
        expect(wrapper.get('#doctor-panel-diagnose').attributes('role')).toBe('tabpanel');
        expect(wrapper.find('[data-doctor-device-select]').exists()).toBe(true);
        expect(wrapper.find('[data-doctor-range-select]').exists()).toBe(true);

        expect(mounted.runDiagnosis).toHaveBeenCalledTimes(1);
        expect(wrapper.text()).toContain('You have HTTPS enabled.');
        expect(wrapper.text()).not.toContain('Your eBlocker can reach the internet via IPv4');
        // Expert level reveals expert entries as well.
        const expertButton = wrapper.findAll('.settings-language-option').find((button) => button.text().includes('Expert'));
        await expertButton!.trigger('click');
        expect(wrapper.text()).toContain('You are using the automatic network mode');

        // Keyboard navigation on tabs.
        await wrapper.get('[data-doctor-tab="diagnose"]').trigger('keydown', { key: 'ArrowRight' });
        await flush(10);
        expect(wrapper.get('[data-doctor-tab="tools"]').attributes('aria-selected')).toBe('true');
        expect(new URLSearchParams(window.location.hash.split('?')[1] || '').get('view')).toBe('tools');
    });
});

describe('DoctorPage tools registry, gating and placeholders', () => {
    it('renders all registry tools including honest placeholders and the SSL state card', async () => {
        const mounted = mountDoctor({ query: '?view=tools', backendOverrides: { sslEnabled: true } });
        wrapper = mounted.wrapper;
        await flush();

        const cards = wrapper.findAll('[data-tool-card]');
        expect(cards.map((card) => card.attributes('data-tool-card'))).toEqual([
            'DOCTOR_DIAGNOSIS', 'PING', 'TRACEROUTE', 'DNS_QUERY', 'SYSTEM_INFO',
            'DIAGNOSTICS_REPORT', 'MANUAL_RECORDING', 'PF_DOMAIN_RECORDING', 'SSL_ERROR_RECORDING',
            'TOR_PROBE', 'DEVICE_ANALYSIS'
        ]);
        expect(wrapper.get('[data-tool-card="PING"]').text()).toContain('Ping');
        expect(wrapper.get('[data-tool-card="PING"]').text()).toContain('Active developer mode required');

        const placeholder = wrapper.get('[data-tool-card="DEVICE_ANALYSIS"]');
        expect(placeholder.attributes('data-tool-availability')).toBe('placeholder');
        expect(placeholder.get('[data-tool-placeholder]').text()).toContain('cannot be started');
        expect(placeholder.find('[data-tool-start="DEVICE_ANALYSIS"]').exists()).toBe(false);
        expect(placeholder.find('form').exists()).toBe(false);
        expect(placeholder.text()).toContain('Device analysis follows with #99');

        // TOR_PROBE is a real tool now (P3 #92): available, abort supported, mode/confirm params.
        const torProbe = wrapper.get('[data-tool-card="TOR_PROBE"]');
        expect(torProbe.attributes('data-tool-availability')).toBe('available');
        expect(torProbe.find('[data-tool-placeholder]').exists()).toBe(false);
        expect(torProbe.get('[data-tool-availability-badge]').text()).toBe('Available');
        expect(torProbe.text()).toContain('Process abort supported');
        expect(torProbe.find('[data-tor-mode-select="TOR_PROBE"]').exists()).toBe(true);
        expect(torProbe.find('[data-tool-start="TOR_PROBE"]').exists()).toBe(true);

        // PF card flags the unbounded legacy recording.
        const pf = wrapper.get('[data-tool-card="PF_DOMAIN_RECORDING"]');
        expect(pf.find('[data-tool-runs-until-disabled]').text()).toBe('runs until switched off');
        expect(pf.find('[data-tool-runs-until-disabled-note]').text()).toContain('does not switch the recording off');

        // SSL card shows read-only state and toggles via the existing endpoint only.
        expect(wrapper.get('[data-ssl-state]').text()).toBe('Active');
        expect(wrapper.get('[data-ssl-readonly-note]').text()).toContain('does not start a recording');
        await wrapper.get('[data-ssl-toggle]').trigger('click');
        await flush();
        expect(mounted.backend.state.sslEnabled).toBe(false);
        expect(wrapper.get('[data-ssl-state]').text()).toBe('Inactive');
        expect(wrapper.get('[data-ssl-notice]').text()).toContain('disabled');
        expect(mounted.mock.find('POST', '/api/adminconsole/diagnostic-tools/runs')).toHaveLength(0);
    });

    it('opens the Tor view with the inherited device context and probe panel', async () => {
        const mounted = mountDoctor({ query: '?view=tor&deviceId=device:1' });
        wrapper = mounted.wrapper;
        await flush();
        expect(wrapper.find('[data-doctor-tor-view]').exists()).toBe(true);
        expect(wrapper.find('[data-doctor-tor-placeholder]').exists()).toBe(false);
        expect((wrapper.get('[data-tor-device-select]').element as HTMLSelectElement).value).toBe('device:1');
        expect(wrapper.get('[data-tor-device-context]').text()).toContain('Living Room');
        expect(wrapper.find('[data-tor-probe-panel]').exists()).toBe(true);
        expect(wrapper.find('[data-tor-probe-placeholder]').exists()).toBe(false);
        expect(wrapper.find('[data-tor-probe-start-path]').exists()).toBe(true);
        expect(wrapper.find('[data-tor-probe-start-strict]').exists()).toBe(true);
    });

    it('shows gating hints when developer mode is inactive and still allows everyone tools', async () => {
        const mounted = mountDoctor({ query: '?view=tools&deviceId=device:1', developerActive: false });
        wrapper = mounted.wrapper;
        await flush();
        const ping = wrapper.get('[data-tool-card="PING"]');
        expect(ping.find('[data-tool-gating-inactive]').exists()).toBe(true);
        expect(ping.get('[data-tool-start="PING"]').attributes('disabled')).toBeDefined();
        expect(wrapper.get('[data-tool-card="DIAGNOSTICS_REPORT"] [data-tool-start="DIAGNOSTICS_REPORT"]').attributes('disabled')).toBeUndefined();
        expect(wrapper.get('[data-tool-card="MANUAL_RECORDING"] [data-tool-start="MANUAL_RECORDING"]').attributes('disabled')).toBeUndefined();
    });
});

describe('DoctorPage start forms, validation and confirmation', () => {
    it('validates ping target, shows the confirmation dialog with context/privacy and never auto-starts', async () => {
        const returnTo = '/settings/#!/developer?tab=statistics&view=dns&preset=1h&compare=previous&unit=auto&deviceId=device:1';
        const mounted = mountDoctor({
            query: '?view=tools&tool=ping&preset=1h&deviceId=device:1&returnTo=' + encodeURIComponent(returnTo)
        });
        wrapper = mounted.wrapper;
        await flush();

        expect(wrapper.get('[data-tool-card="PING"]').classes()).toContain('is-highlighted');
        expect(wrapper.find('[data-doctor-start-dialog]').exists()).toBe(false);
        expect(mounted.mock.find('POST', '/api/adminconsole/diagnostic-tools/runs')).toHaveLength(0);
        expect(wrapper.get('[data-tool-prefilled]').text()).toContain('Living Room');
        expect(wrapper.get('[data-tool-prefilled]').text()).toContain('Last 1 hour');

        await wrapper.get('[data-tool-start="PING"]').trigger('click');
        await settleFlush();
        expect(wrapper.get('[data-tool-card="PING"] [data-tool-field-error]').text()).toBe('Please enter a target.');
        expect(wrapper.find('[data-doctor-start-dialog]').exists()).toBe(false);

        const hostInput = wrapper.get('[data-tool-host-input="PING"]');
        await hostInput.setValue('bad host!');
        await wrapper.get('[data-tool-start="PING"]').trigger('click');
        expect(wrapper.get('[data-tool-card="PING"] [data-tool-field-error]').text()).toContain('Invalid target');

        await hostInput.setValue('example.org');
        await wrapper.get('[data-tool-start="PING"]').trigger('click');
        await flush(10);
        const dialog = wrapper.get('[data-doctor-start-dialog]');
        expect(dialog.attributes('role')).toBe('dialog');
        expect(dialog.attributes('aria-modal')).toBe('true');
        expect(dialog.get('[data-doctor-confirm-tool]').text()).toBe('Ping');
        expect(dialog.get('[data-doctor-confirm-device]').text()).toBe('Living Room (192.168.1.10)');
        expect(dialog.get('[data-doctor-confirm-range]').text()).toBe('Last 1 hour');
        expect(dialog.get('[data-doctor-confirm-params]').text()).toContain('example.org');
        expect(dialog.get('[data-doctor-confirm-privacy]').text()).toContain('64 KiB');
        expect(dialog.get('[data-doctor-confirm-retention]').text()).toContain('retention period');
        // Focus lands on the confirm button; Escape closes and returns focus.
        expect(document.activeElement).toBe(dialog.get('[data-doctor-confirm-start]').element);

        await dialog.get('[data-doctor-confirm-cancel]').trigger('click');
        await flush(10);
        expect(wrapper.find('[data-doctor-start-dialog]').exists()).toBe(false);
        expect(mounted.mock.find('POST', '/api/adminconsole/diagnostic-tools/runs')).toHaveLength(0);

        await wrapper.get('[data-tool-start="PING"]').trigger('click');
        await flush(10);
        await wrapper.get('[data-doctor-confirm-start]').trigger('click');
        await flush();
        expect(wrapper.find('[data-doctor-start-dialog]').exists()).toBe(false);
        const post = mounted.mock.find('POST', '/api/adminconsole/diagnostic-tools/runs');
        expect(post).toHaveLength(1);
        const body = post[0].body as Record<string, any>;
        expect(body.tool).toBe('PING');
        expect(body.deviceId).toBe('device:1');
        expect(body.params).toEqual({ preset: '1h', compare: 'previous', unit: 'auto', host: 'example.org' });
        expect(body.origin.view).toBe('doctor:tools');
        const originQuery = new URLSearchParams(String(body.origin.url).split('?')[1]);
        expect(originQuery.get('tab')).toBe('statistics');
        expect(originQuery.get('view')).toBe('dns');
        expect(originQuery.get('preset')).toBe('1h');
        expect(originQuery.get('compare')).toBe('previous');
        expect(originQuery.get('unit')).toBe('auto');
        expect(originQuery.get('deviceId')).toBe('device:1');
        expect(String(body.origin.url)).toMatch(/^\/settings\/#!\/developer\?/);
        expect(wrapper.find('[data-tool-card="PING"] [data-tool-started-notice]').exists()).toBe(true);
        expect(mounted.notifications.info).toHaveBeenCalledWith(
            'ADMINCONSOLE.DIAGNOSTICS.RUNS.NOTIFICATION_STARTED',
            expect.objectContaining({ tool: 'Ping' })
        );
        await flush();
        expect(wrapper.find('[data-doctor-active-indicator]').exists()).toBe(true);
    });

    it('validates DNS name and sends name/type params', async () => {
        const mounted = mountDoctor({ query: '?view=tools&tool=DNS_QUERY' });
        wrapper = mounted.wrapper;
        await flush();
        await wrapper.get('[data-tool-start="DNS_QUERY"]').trigger('click');
        await settleFlush();
        expect(wrapper.get('[data-tool-field-error]').text()).toBe('Please enter a domain name.');
        await wrapper.get('[data-tool-dns-name-input="DNS_QUERY"]').setValue('bad domain');
        await wrapper.get('[data-tool-start="DNS_QUERY"]').trigger('click');
        expect(wrapper.get('[data-tool-field-error]').text()).toBe('Invalid domain name.');
        await wrapper.get('[data-tool-dns-name-input="DNS_QUERY"]').setValue('example.org');
        await wrapper.get('[data-tool-dns-type-select="DNS_QUERY"]').setValue('AAAA');
        await wrapper.get('[data-tool-start="DNS_QUERY"]').trigger('click');
        await flush(10);
        expect(wrapper.get('[data-doctor-confirm-params]').text()).toContain('example.org');
        expect(wrapper.get('[data-doctor-confirm-params]').text()).toContain('AAAA');
        await wrapper.get('[data-doctor-confirm-start]').trigger('click');
        await flush();
        const body = mounted.mock.find('POST', '/api/adminconsole/diagnostic-tools/runs')[0].body as Record<string, any>;
        expect(body.tool).toBe('DNS_QUERY');
        expect(body.params).toEqual({ preset: '1h', compare: 'previous', unit: 'auto', name: 'example.org', type: 'AAAA' });
        expect(body.deviceId).toBeUndefined();
    });

    it('requires a device for MANUAL_RECORDING/PF and sends duration and size limits', async () => {
        const mounted = mountDoctor({ query: '?view=tools&tool=MANUAL_RECORDING' });
        wrapper = mounted.wrapper;
        await flush();
        await wrapper.get('[data-tool-start="MANUAL_RECORDING"]').trigger('click');
        await settleFlush();
        expect(wrapper.get('[data-tool-card="MANUAL_RECORDING"] [data-tool-field-error]').text()).toBe('Please select a device.');
        expect(wrapper.find('[data-doctor-start-dialog]').exists()).toBe(false);

        await wrapper.get('[data-tool-device-select="MANUAL_RECORDING"]').setValue('device:2');
        await flush(10);
        expect(wrapper.get('[data-doctor-device-text]').text()).toContain('Office');
        expect(new URLSearchParams(window.location.hash.split('?')[1]).get('deviceId')).toBe('device:2');
        expect(wrapper.get('[data-tool-device-select="MANUAL_RECORDING"]').element).toBeTruthy();
        // The card is synchronised with the header context.
        expect((wrapper.get('[data-doctor-device-select]').element as HTMLSelectElement).value).toBe('device:2');

        await wrapper.get('[data-tool-duration-select="MANUAL_RECORDING"]').setValue('900');
        await wrapper.get('[data-tool-size-select="MANUAL_RECORDING"]').setValue('200');
        await wrapper.get('[data-tool-start="MANUAL_RECORDING"]').trigger('click');
        await flush(10);
        expect(wrapper.get('[data-doctor-confirm-params]').text()).toContain('15 minutes');
        expect(wrapper.get('[data-doctor-confirm-params]').text()).toContain('200');
        await wrapper.get('[data-doctor-confirm-start]').trigger('click');
        await flush();
        const body = mounted.mock.find('POST', '/api/adminconsole/diagnostic-tools/runs')[0].body as Record<string, any>;
        expect(body.tool).toBe('MANUAL_RECORDING');
        expect(body.deviceId).toBe('device:2');
        expect(body.params).toMatchObject({ durationSeconds: 900, sizeLimit: 200 });
    });

    it('starts report profile, system info, traceroute and PF recording with expected params', async () => {
        const mounted = mountDoctor({ query: '?view=tools&deviceId=device:1' });
        wrapper = mounted.wrapper;
        await flush();

        // DIAGNOSTICS_REPORT profile
        await wrapper.get('[data-tool-profile-select="DIAGNOSTICS_REPORT"]').setValue('DETAIL');
        await wrapper.get('[data-tool-start="DIAGNOSTICS_REPORT"]').trigger('click');
        await flush(10);
        await wrapper.get('[data-doctor-confirm-start]').trigger('click');
        await flush();
        let body = mounted.mock.find('POST', '/api/adminconsole/diagnostic-tools/runs')[0].body as Record<string, any>;
        expect(body.tool).toBe('DIAGNOSTICS_REPORT');
        expect(body.params).toEqual({ preset: '1h', compare: 'previous', unit: 'auto', profile: 'DETAIL' });
        expect(body.deviceId).toBe('device:1');

        // SYSTEM_INFO no tool params
        await wrapper.get('[data-tool-start="SYSTEM_INFO"]').trigger('click');
        await flush(10);
        await wrapper.get('[data-doctor-confirm-start]').trigger('click');
        await flush();
        body = mounted.mock.find('POST', '/api/adminconsole/diagnostic-tools/runs')[1].body as Record<string, any>;
        expect(body.tool).toBe('SYSTEM_INFO');
        expect(body.params).toEqual({ preset: '1h', compare: 'previous', unit: 'auto' });

        // TRACEROUTE host
        await wrapper.get('[data-tool-host-input="TRACEROUTE"]').setValue('192.168.1.1');
        await wrapper.get('[data-tool-start="TRACEROUTE"]').trigger('click');
        await flush(10);
        await wrapper.get('[data-doctor-confirm-start]').trigger('click');
        await flush();
        body = mounted.mock.find('POST', '/api/adminconsole/diagnostic-tools/runs')[2].body as Record<string, any>;
        expect(body.tool).toBe('TRACEROUTE');
        expect(body.params).toMatchObject({ host: '192.168.1.1' });

        // PF recording
        await wrapper.get('[data-tool-start="PF_DOMAIN_RECORDING"]').trigger('click');
        await flush(10);
        await wrapper.get('[data-doctor-confirm-start]').trigger('click');
        await flush();
        body = mounted.mock.find('POST', '/api/adminconsole/diagnostic-tools/runs')[3].body as Record<string, any>;
        expect(body.tool).toBe('PF_DOMAIN_RECORDING');
        expect(body.deviceId).toBe('device:1');
        expect(body.params).toEqual({ preset: '1h', compare: 'previous', unit: 'auto' });
    });

    it('shows a clear error on 403 inactive and switches the gating state', async () => {
        const mounted = mountDoctor({ query: '?view=tools&tool=PING' });
        wrapper = mounted.wrapper;
        await flush();
        mounted.backend.state.startHandler = () => ({ status: 403, body: 'adminconsole.developer.error.inactive' });
        await wrapper.get('[data-tool-host-input="PING"]').setValue('example.org');
        await wrapper.get('[data-tool-start="PING"]').trigger('click');
        await flush(10);
        await wrapper.get('[data-doctor-confirm-start]').trigger('click');
        await flush();
        const error = wrapper.get('[data-tool-card="PING"] [data-tool-error]');
        expect(error.text()).toContain('Developer mode is not active.');
        expect(wrapper.find('[data-doctor-gating-banner]').exists()).toBe(true);
        expect(wrapper.get('[data-tool-start="PING"]').attributes('disabled')).toBeDefined();
        expect(mounted.developer.state.active).toBe(false);
    });

    it('handles 409 conflicts with activeRunId and opens the active run', async () => {
        const existing = makeRun('MANUAL_RECORDING', { id: 'run-existing', deviceId: 'device:1', state: 'RUNNING' });
        const mounted = mountDoctor({
            query: '?view=tools&tool=MANUAL_RECORDING&deviceId=device:1',
            backendOverrides: { active: [existing] }
        });
        wrapper = mounted.wrapper;
        await flush();
        mounted.backend.state.startHandler = () => ({
            status: 409,
            body: {
                error: 'adminconsole.diagnostics.error.conflictActiveManualRecording',
                activeRunId: 'run-existing',
                reason: 'manualRecording'
            }
        });
        await wrapper.get('[data-tool-start="MANUAL_RECORDING"]').trigger('click');
        await flush(10);
        await wrapper.get('[data-doctor-confirm-start]').trigger('click');
        await flush();
        const error = wrapper.get('[data-tool-card="MANUAL_RECORDING"] [data-tool-error]');
        expect(error.text()).toContain('Run already active');
        expect(error.text()).toContain('A manual recording is already active.');
        expect(error.get('[data-tool-conflict-run]').text()).toContain('run-existing');
        await error.get('[data-tool-conflict-open]').trigger('click');
        await flush();
        expect(wrapper.get('[data-doctor-tab="runs"]').attributes('aria-selected')).toBe('true');
        expect(wrapper.find('[data-run-id="run-existing"]').exists()).toBe(true);
    });
});

describe('DoctorPage active runs, polling, countdown and stopping', () => {
    it('polls every 2s only while active runs exist, updates countdown and stops when empty/hidden', async () => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date('2027-01-01T10:00:00Z'));
        const active = makeRun('PING', {
            id: 'run-act',
            deviceId: 'device:1',
            state: 'RUNNING',
            endsAt: '2027-01-01T10:01:30Z',
            progress: { events: 12, dropped: 2 }
        });
        const mounted = mountDoctor({ query: '?view=runs', backendOverrides: { active: [active] } });
        wrapper = mounted.wrapper;
        await flush();
        expect(wrapper.find('[data-run-id="run-act"]').exists()).toBe(true);
        expect(wrapper.get('[data-run-countdown]').text()).toBe('Remaining 01:30');
        expect(wrapper.get('[data-run-ends-at]').text()).toContain('Ends at ' + formatDiagnosticTime('2027-01-01T10:01:30Z', 'en'));
        expect(wrapper.get('[data-run-progress]').text()).toContain('12 events');
        expect(wrapper.get('[data-run-progress]').text()).toContain('2 dropped');
        const indicatorText = wrapper.get('[data-doctor-active-text]').text();
        expect(indicatorText).toContain('Recording running · ends ' + formatDiagnosticTime('2027-01-01T10:01:30Z', 'en'));
        expect(mounted.backend.state.runsCalls).toBe(1);

        await vi.advanceTimersByTimeAsync(1000);
        await flush(15);
        expect(wrapper.get('[data-run-countdown]').text()).toBe('Remaining 01:29');
        expect(mounted.backend.state.runsCalls).toBe(1);

        await vi.advanceTimersByTimeAsync(1000);
        await flush(20);
        expect(mounted.backend.state.runsCalls).toBe(2);

        // Document hidden stops polling.
        Object.defineProperty(document, 'hidden', { configurable: true, value: true });
        document.dispatchEvent(new Event('visibilitychange'));
        await vi.advanceTimersByTimeAsync(4000);
        await flush(15);
        expect(mounted.backend.state.runsCalls).toBe(2);

        // Visible again refreshes immediately and resumes.
        Object.defineProperty(document, 'hidden', { configurable: true, value: false });
        document.dispatchEvent(new Event('visibilitychange'));
        await flush(20);
        expect(mounted.backend.state.runsCalls).toBe(3);

        // Run finishes: active empty, recent populated, no further polling.
        const finished = { ...active, state: 'COMPLETED', finishedAt: '2027-01-01T10:00:30Z', expiresAt: '2027-01-01T11:00:30Z', resultAvailable: true, result: { kind: 'ping', host: 'example.org', output: 'ok' } };
        mounted.backend.state.active = [];
        mounted.backend.state.recent = [finished];
        await vi.advanceTimersByTimeAsync(2000);
        await flush(30);
        const callsAfterFinish = mounted.backend.state.runsCalls;
        expect(wrapper.find('[data-run-id="run-act"]').exists()).toBe(false);
        expect(wrapper.find('[data-recent-run="run-act"]').exists()).toBe(true);
        expect(wrapper.find('[data-doctor-completed-notice]').exists()).toBe(true);
        expect(mounted.notifications.info).toHaveBeenCalledWith(
            'ADMINCONSOLE.DIAGNOSTICS.RUNS.NOTIFICATION_COMPLETED',
            expect.objectContaining({ tool: 'Ping' }),
            6000
        );
        await vi.advanceTimersByTimeAsync(6000);
        await flush(15);
        expect(mounted.backend.state.runsCalls).toBe(callsAfterFinish);
    });

    it('ends, cancels and stops all stoppable active runs with per-run capability gating', async () => {
        const ping = makeRun('PING', { id: 'run-ping', deviceId: 'device:1', state: 'RUNNING' });
        const manual = makeRun('MANUAL_RECORDING', { id: 'run-manual', deviceId: 'device:1', state: 'RUNNING' });
        const oneShot = makeRun('DOCTOR_DIAGNOSIS', { id: 'run-diag', state: 'RUNNING' });
        const mounted = mountDoctor({
            query: '?view=runs',
            backendOverrides: { active: [ping, manual, oneShot] }
        });
        wrapper = mounted.wrapper;
        await flush();

        // One-shot has no end/cancel buttons.
        const diagCard = wrapper.get('[data-run-id="run-diag"]');
        expect(diagCard.find('[data-run-end]').exists()).toBe(false);
        expect(diagCard.find('[data-run-cancel]').exists()).toBe(false);

        await wrapper.get('[data-run-id="run-ping"] [data-run-end]').trigger('click');
        await flush();
        expect(mounted.backend.state.lastEndId).toBe('run-ping');
        expect(wrapper.find('[data-recent-run="run-ping"]').exists()).toBe(true);

        await wrapper.get('[data-run-id="run-manual"] [data-run-cancel]').trigger('click');
        await flush();
        expect(mounted.backend.state.lastCancelId).toBe('run-manual');

        // Two stoppable active runs show "Stop all".
        const first = makeRun('PING', { id: 'run-a', state: 'RUNNING' });
        const second = makeRun('TRACEROUTE', { id: 'run-b', state: 'RUNNING' });
        mounted.backend.state.active = [first, second];
        await wrapper.get('[data-runs-refresh]').trigger('click');
        await flush();
        expect(wrapper.find('[data-runs-stop-all]').exists()).toBe(true);
        await wrapper.get('[data-runs-stop-all]').trigger('click');
        await flush();
        expect(mounted.backend.state.recent.some((run) => run.id === 'run-a')).toBe(true);
        expect(mounted.backend.state.recent.some((run) => run.id === 'run-b')).toBe(true);
    });

    it('surfaces a runs load error outside the runs view and retries successfully', async () => {
        const mounted = mountDoctor({ query: '?view=tools', backendOverrides: { failRuns: 1 } });
        wrapper = mounted.wrapper;
        await flush();
        expect(mounted.backend.state.runsCalls).toBe(1);
        const notice = wrapper.get('[data-doctor-runs-error]');
        expect(notice.text()).toContain('Runs could not be loaded.');
        await wrapper.get('[data-doctor-runs-retry]').trigger('click');
        await flush();
        expect(wrapper.find('[data-doctor-runs-error]').exists()).toBe(false);
        expect(mounted.backend.state.runsCalls).toBe(2);
    });

    it('shows action errors on failed end/cancel and handles single active without stop-all', async () => {
        const ping = makeRun('PING', { id: 'run-ping', state: 'RUNNING' });
        const mounted = mountDoctor({ query: '?view=runs', backendOverrides: { active: [ping] } });
        wrapper = mounted.wrapper;
        await flush();
        expect(wrapper.find('[data-runs-stop-all]').exists()).toBe(false);
        mounted.backend.state.endHandler = () => ({ status: 409, body: 'adminconsole.diagnostics.error.invalidState' });
        await wrapper.get('[data-run-id="run-ping"] [data-run-end]').trigger('click');
        await flush();
        expect(wrapper.get('[data-run-action-error]').text()).toContain('no longer in a state that allows this action');
    });
});

describe('DoctorPage banners and result rendering', () => {
    it('renders truncated/aborted/limit/external banners, bounded output and report links', async () => {
        const recent = [
            makeRun('PING', {
                id: 'run-out', state: 'COMPLETED', deviceId: 'device:1',
                finishedAt: '2027-01-01T10:00:05Z', expiresAt: '2027-01-01T11:00:05Z',
                resultAvailable: true,
                result: { kind: 'ping', host: 'example.org', output: 'PING example.org\n64 bytes from example.org', truncated: true, exitCode: 1, success: false, timedOut: true, durationMs: 120, aborted: true, abortUnavailable: true }
            }),
            makeRun('MANUAL_RECORDING', {
                id: 'run-manual', state: 'COMPLETED', deviceId: 'device:1',
                finishedAt: '2027-01-01T10:02:00Z', expiresAt: '2027-01-01T11:02:00Z',
                resultAvailable: true,
                result: { state: 'stopped', recordingActive: false, deviceId: 'device:1', timeLimitSeconds: 600, sizeLimitMb: 100, stopReason: 'limit', limitReached: true, limitReason: 'size', stoppedExternally: true, superseded: true, stillEnabled: true, stoppedAt: '2027-01-01T10:02:00Z', aborted: true, incomplete: true },
                resultLinks: {
                    status: '/api/adminconsole/recording/status',
                    result: '/api/adminconsole/recording/result'
                }
            }),
            makeRun('DIAGNOSTICS_REPORT', {
                id: 'run-report', state: 'COMPLETED',
                finishedAt: '2027-01-01T10:03:00Z', expiresAt: '2027-01-01T11:03:00Z',
                resultAvailable: true,
                result: { jobId: 'job-9', profile: 'SHORT', state: 'FINISHED', downloadAvailable: true },
                resultLinks: {
                    status: '/api/adminconsole/diagnostics/report',
                    preview: '/api/adminconsole/diagnostics/preview',
                    download: '/api/adminconsole/diagnostics/download?jobId=job-9'
                }
            })
        ];
        const download = vi.fn(async () => 'eblocker-diagnostics-report.zip');
        const mounted = mountDoctor({ query: '?view=runs', backendOverrides: { recent }, diagnosticsDownload: download });
        wrapper = mounted.wrapper;
        await flush();

        // Recent table shows retention/expiry information.
        const row = wrapper.get('[data-recent-run="run-out"]');
        expect(row.get('[data-recent-expires]').text()).not.toBe('—');
        expect(row.get('[data-recent-device]').text()).toContain('Living Room');

        await wrapper.get('[data-recent-toggle="run-out"]').trigger('click');
        await flush(10);
        const detail = wrapper.get('.doctor-recent-detail [data-run-id="run-out"]');
        expect(detail.get('[data-run-output]').text()).toContain('PING example.org');
        expect(detail.text()).toContain('Exit code: 1');
        expect(detail.text()).toContain('Duration: 120 ms');
        expect(detail.text()).toContain('Timed out');
        expect(detail.find('[data-run-banner="ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_TRUNCATED"]').exists()).toBe(true);
        expect(detail.find('[data-run-banner="ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_ABORTED"]').exists()).toBe(true);
        expect(detail.find('[data-run-banner="ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_INCOMPLETE"]').exists()).toBe(false);
        expect(detail.find('[data-run-banner="ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_ABORT_UNAVAILABLE"]').exists()).toBe(true);

        await wrapper.get('[data-recent-toggle="run-manual"]').trigger('click');
        await flush(10);
        const manualDetail = wrapper.get('.doctor-recent-detail [data-run-id="run-manual"]');
        expect(manualDetail.find('[data-run-banner="ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_LIMIT_SIZE"]').exists()).toBe(true);
        expect(manualDetail.find('[data-run-banner="ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_STOPPED_EXTERNALLY"]').exists()).toBe(true);
        expect(manualDetail.find('[data-run-banner="ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_SUPERSEDED"]').exists()).toBe(true);
        expect(manualDetail.find('[data-run-banner="ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_STILL_ENABLED"]').exists()).toBe(true);
        expect(manualDetail.text()).toContain('size limit');
        expect(manualDetail.findAll('a[href^="/api/"]').length).toBe(0);
        expect(manualDetail.get('[data-run-link-status]').element.tagName).toBe('BUTTON');
        expect(manualDetail.get('[data-run-link-result]').element.tagName).toBe('BUTTON');
        await manualDetail.get('[data-run-link-status]').trigger('click');
        await flush();
        const manualStatusRequests = mounted.mock.find('GET', '/api/adminconsole/recording/status');
        expect(manualStatusRequests).toHaveLength(1);
        expect(manualStatusRequests[0].headers.get('Authorization')).toBe('Bearer admin-jwt');
        expect(manualDetail.get('[data-run-link-output]').text()).toContain('recording stopped');
        await manualDetail.get('[data-run-link-result]').trigger('click');
        await flush();
        const manualResultRequests = mounted.mock.find('GET', '/api/adminconsole/recording/result');
        expect(manualResultRequests).toHaveLength(1);
        expect(manualResultRequests[0].headers.get('Authorization')).toBe('Bearer admin-jwt');
        expect(manualDetail.get('[data-run-link-output]').text()).toContain('example.org');

        await wrapper.get('[data-recent-toggle="run-report"]').trigger('click');
        await flush(10);
        const reportDetail = wrapper.get('.doctor-recent-detail [data-run-id="run-report"]');
        expect(reportDetail.get('[data-run-report-state]').text()).toBe('Finished');
        expect(reportDetail.findAll('a[href^="/api/"]').length).toBe(0);
        expect(reportDetail.get('[data-run-link-status]').element.tagName).toBe('BUTTON');
        expect(reportDetail.get('[data-run-link-preview]').element.tagName).toBe('BUTTON');
        await reportDetail.get('[data-run-link-status]').trigger('click');
        await flush();
        const reportStatusRequests = mounted.mock.find('GET', '/api/adminconsole/diagnostics/report');
        expect(reportStatusRequests).toHaveLength(1);
        expect(reportStatusRequests[0].headers.get('Authorization')).toBe('Bearer admin-jwt');
        expect(reportDetail.get('[data-run-link-output]').text()).toContain('FINISHED');
        await reportDetail.get('[data-run-link-preview]').trigger('click');
        await flush();
        const reportPreviewRequests = mounted.mock.find('GET', '/api/adminconsole/diagnostics/preview');
        expect(reportPreviewRequests).toHaveLength(1);
        expect(reportPreviewRequests[0].headers.get('Authorization')).toBe('Bearer admin-jwt');
        expect(reportDetail.get('[data-run-link-output]').text()).toContain('fileCount');
        expect(reportDetail.get('[data-run-download]').element.tagName).toBe('BUTTON');
        expect(reportDetail.get('[data-run-download]').attributes('href')).toBeUndefined();
        await reportDetail.get('[data-run-download]').trigger('click');
        await flush(10);
        expect(download).toHaveBeenCalledWith('job-9');
    });

    it('handles 401/error responses for authenticated result links and downloads without raw navigation', async () => {
        const recent = [
            makeRun('MANUAL_RECORDING', {
                id: 'run-manual', state: 'COMPLETED', deviceId: 'device:1',
                finishedAt: '2027-01-01T10:02:00Z', expiresAt: '2027-01-01T11:02:00Z',
                resultAvailable: true,
                result: { state: 'stopped', recordingActive: false, deviceId: 'device:1', stopReason: 'end' },
                resultLinks: { status: '/api/adminconsole/recording/status', result: '/api/adminconsole/recording/result' }
            }),
            makeRun('DIAGNOSTICS_REPORT', {
                id: 'run-report', state: 'COMPLETED',
                finishedAt: '2027-01-01T10:03:00Z', expiresAt: '2027-01-01T11:03:00Z',
                resultAvailable: true,
                result: { jobId: 'job-9', profile: 'SHORT', state: 'FAILED', downloadAvailable: false },
                resultLinks: {
                    status: '/api/adminconsole/diagnostics/report',
                    preview: '/api/adminconsole/diagnostics/preview'
                }
            })
        ];
        const download = vi.fn(async () => {
            throw new ApiError(401, 'Unauthorized', 'error.token.none');
        });
        const mounted = mountDoctor({ query: '?view=runs', backendOverrides: { recent }, diagnosticsDownload: download });
        wrapper = mounted.wrapper;
        await flush();

        await wrapper.get('[data-recent-toggle="run-manual"]').trigger('click');
        await flush(10);
        mounted.backend.state.linkFailure = { path: '/api/adminconsole/recording/status', status: 401, body: 'error.token.none' };
        const manualDetail = wrapper.get('.doctor-recent-detail [data-run-id="run-manual"]');
        await manualDetail.get('[data-run-link-status]').trigger('click');
        await flush();
        expect(manualDetail.get('[data-run-link-error]').text()).toBe('Your session has expired. Please sign in again.');
        expect(manualDetail.find('[data-run-link-output]').exists()).toBe(false);
        expect(window.location.pathname + window.location.hash).toBe('/settings/#!/doctor?view=runs');
        // Result link works again after the failure clears.
        mounted.backend.state.linkFailure = null;
        await manualDetail.get('[data-run-link-result]').trigger('click');
        await flush();
        expect(manualDetail.find('[data-run-link-error]').exists()).toBe(false);
        expect(manualDetail.get('[data-run-link-output]').text()).toContain('example.org');

        await wrapper.get('[data-recent-toggle="run-report"]').trigger('click');
        await flush(10);
        const reportDetail = wrapper.get('.doctor-recent-detail [data-run-id="run-report"]');
        expect(reportDetail.get('[data-run-report-state]').text()).toBe('Failed');
        // No download button when downloadAvailable is false and no download link exists.
        expect(reportDetail.find('[data-run-download]').exists()).toBe(false);
    });

    it('shows translated download errors for 401 and when no authenticated download path is available', async () => {
        const recent = [
            makeRun('DIAGNOSTICS_REPORT', {
                id: 'run-report', state: 'COMPLETED',
                finishedAt: '2027-01-01T10:03:00Z', expiresAt: '2027-01-01T11:03:00Z',
                resultAvailable: true,
                result: { jobId: 'job-9', profile: 'SHORT', state: 'FINISHED', downloadAvailable: true },
                resultLinks: {
                    status: '/api/adminconsole/diagnostics/report',
                    preview: '/api/adminconsole/diagnostics/preview',
                    download: '/api/adminconsole/diagnostics/download?jobId=job-9'
                }
            })
        ];
        const download = vi.fn(async () => {
            throw new ApiError(401, 'Unauthorized', 'error.token.none');
        });
        const mounted = mountDoctor({ query: '?view=runs', backendOverrides: { recent }, diagnosticsDownload: download });
        wrapper = mounted.wrapper;
        await flush();
        await wrapper.get('[data-recent-toggle="run-report"]').trigger('click');
        await flush(10);
        let detail = wrapper.get('.doctor-recent-detail [data-run-id="run-report"]');
        await detail.get('[data-run-download]').trigger('click');
        await flush();
        expect(detail.get('[data-run-download-error]').text()).toBe('Your session has expired. Please sign in again.');
        expect(window.location.pathname + window.location.hash).toBe('/settings/#!/doctor?view=runs');
        wrapper.unmount();

        const noService = mountDoctor({ query: '?view=runs', backendOverrides: { recent } });
        wrapper = noService.wrapper;
        await flush();
        await wrapper.get('[data-recent-toggle="run-report"]').trigger('click');
        await flush(10);
        detail = wrapper.get('.doctor-recent-detail [data-run-id="run-report"]');
        await detail.get('[data-run-download]').trigger('click');
        await flush();
        expect(detail.get('[data-run-download-error]').text()).toBe('Download is not available.');
        expect(window.location.pathname + window.location.hash).toBe('/settings/#!/doctor?view=runs');
        expect(noService.mock.requests.some((r) => r.url.startsWith('/api/adminconsole/diagnostics/download'))).toBe(false);
    });

    it('renders system info, diagnosis results and abort-unavailable DNS output', async () => {
        const recent = [
            makeRun('SYSTEM_INFO', {
                id: 'run-sys', state: 'COMPLETED', finishedAt: '2027-01-01T10:00:05Z', expiresAt: '2027-01-01T11:00:05Z',
                resultAvailable: true,
                result: {
                    capturedAt: '2027-01-01T10:00:04Z', uptimeSeconds: 3600, loadAverage: 0.2, processors: 4,
                    memoryTotalBytes: 8000000000, memoryAvailableBytes: 5000000000, memoryFreeBytes: 2000000000,
                    diskPath: '/', diskTotalBytes: 100000000000, diskUsableBytes: 40000000000,
                    interfaces: [{ name: 'eth0' }], routes: [{ interfaceName: 'eth0' }]
                }
            }),
            makeRun('DOCTOR_DIAGNOSIS', {
                id: 'run-diag', state: 'COMPLETED', finishedAt: '2027-01-01T10:00:05Z', expiresAt: '2027-01-01T11:00:05Z',
                resultAvailable: true,
                result: { diagnoses: [{ severity: 'FAILED_PROBE', tag: 'HTTPS_NOT_ENABLED', dynamicInfo: '' }], capturedAt: '2027-01-01T10:00:04Z' }
            }),
            makeRun('DNS_QUERY', {
                id: 'run-dns', state: 'CANCELLED', finishedAt: '2027-01-01T10:00:05Z', expiresAt: '2027-01-01T11:00:05Z',
                resultAvailable: true,
                result: { kind: 'dns', name: 'example.org', type: 'A', output: '', aborted: true, incomplete: true, abortUnavailable: true, abortMessageKey: 'adminconsole.diagnostics.abortUnavailable' }
            })
        ];
        const mounted = mountDoctor({ query: '?view=runs', backendOverrides: { recent } });
        wrapper = mounted.wrapper;
        await flush();

        await wrapper.get('[data-recent-toggle="run-sys"]').trigger('click');
        await flush(10);
        expect(wrapper.get('.doctor-recent-detail').text()).toContain('Processors');
        expect(wrapper.get('.doctor-recent-detail').text()).toContain('Interfaces');

        await wrapper.get('[data-recent-toggle="run-diag"]').trigger('click');
        await flush(10);
        expect(wrapper.get('.doctor-recent-detail').text()).toContain('HTTPS is not enabled');

        await wrapper.get('[data-recent-toggle="run-dns"]').trigger('click');
        await flush(10);
        const dnsDetail = wrapper.get('[data-run-id="run-dns"]');
        expect(dnsDetail.find('[data-run-no-output]').exists()).toBe(true);
        expect(dnsDetail.find('[data-run-banner="ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_ABORTED"]').exists()).toBe(true);
        expect(dnsDetail.find('[data-run-banner="ADMINCONSOLE.DIAGNOSTICS.RUNS.BANNER_ABORT_UNAVAILABLE"]').exists()).toBe(true);
    });
});

describe('DoctorPage returnTo, origin and fallbacks', () => {
    const prior = '/settings/#!/developer?tab=statistics&view=firewall&preset=6h&compare=none&unit=hour&deviceId=device:2';

    it('restores the exact prior statistics URL with context from returnTo', async () => {
        const mounted = mountDoctor({
            query: '?view=tools&preset=6h&compare=none&unit=hour&deviceId=device:2&returnTo=' + encodeURIComponent(prior)
        });
        wrapper = mounted.wrapper;
        await flush();
        expect(wrapper.get('[data-doctor-range-text]').text()).toBe('Last 6 hours');
        expect(wrapper.get('[data-doctor-compare-text]').text()).toBe('No comparison');
        expect(wrapper.get('[data-doctor-unit-text]').text()).toBe('Hour');
        expect(wrapper.get('[data-doctor-device-text]').text()).toContain('Office');
        const back = wrapper.get('[data-doctor-back-button]');
        expect(back.text()).toBe('Back to Statistics · Firewall');
        expect(back.attributes('data-doctor-back')).toBe('origin');
        await back.trigger('click');
        await settleFlush();
        expect(window.location.hash).toBe('#!/developer?tab=statistics&view=firewall&preset=6h&compare=none&unit=hour&deviceId=device:2');
    });

    it('falls back to statistics when returnTo is missing/invalid and to dashboard when developer mode is inactive', async () => {
        const invalid = mountDoctor({
            query: '?view=tools&returnTo=' + encodeURIComponent('https://evil.example/steal')
        });
        wrapper = invalid.wrapper;
        await flush();
        const back = wrapper.get('[data-doctor-back-button]');
        expect(back.text()).toBe('Back to statistics');
        expect(back.attributes('data-doctor-back')).toBe('fallback');
        await back.trigger('click');
        await settleFlush();
        expect(window.location.hash).toBe('#!/developer?tab=statistics&view=overview');

        wrapper.unmount();
        const inactive = mountDoctor({ query: '?view=tools', developerActive: false });
        wrapper = inactive.wrapper;
        await flush();
        expect(wrapper.get('[data-doctor-back-button]').text()).toBe('To dashboard');
    });

    it('shows run origin and records a RETURN audit before restoring the origin URL', async () => {
        const run = makeRun('PING', {
            id: 'run-origin', state: 'COMPLETED', deviceId: 'device:1',
            finishedAt: '2027-01-01T10:00:05Z', expiresAt: '2027-01-01T11:00:05Z',
            resultAvailable: true, result: { kind: 'ping', host: 'example.org', output: 'ok' },
            origin: { view: 'statistics:firewall', url: prior }
        });
        const mounted = mountDoctor({ query: '?view=runs', backendOverrides: { recent: [run] } });
        wrapper = mounted.wrapper;
        await flush();
        await wrapper.get('[data-recent-toggle="run-origin"]').trigger('click');
        await flush(10);
        const detail = wrapper.get('.doctor-recent-detail [data-run-id="run-origin"]');
        expect(detail.get('[data-run-origin]').text()).toContain('Origin: Statistics · Firewall');
        await detail.get('[data-run-return]').trigger('click');
        await flush();
        expect(mounted.backend.state.lastReturnId).toBe('run-origin');
        expect(window.location.hash).toBe('#!/developer?tab=statistics&view=firewall&preset=6h&compare=none&unit=hour&deviceId=device:2');
    });

    it('sanitizes retained statistics query keys out of the run origin while restoring the full returnTo', async () => {
        const nested = '/settings/#!/developer?tab=statistics&view=firewall&preset=1h&metric=old';
        const priorWithUnknown = '/settings/#!/developer?tab=statistics&view=devices&preset=1h&compare=previous&unit=auto&deviceId=device:1&metric=future&keep=1&returnTo=' + encodeURIComponent(nested);
        const mounted = mountDoctor({
            query: '?view=tools&tool=PING&preset=1h&deviceId=device:1&returnTo=' + encodeURIComponent(priorWithUnknown)
        });
        wrapper = mounted.wrapper;
        await flush();
        await wrapper.get('[data-tool-host-input="PING"]').setValue('example.org');
        await wrapper.get('[data-tool-start="PING"]').trigger('click');
        await flush(10);
        await wrapper.get('[data-doctor-confirm-start]').trigger('click');
        await flush();
        const body = mounted.mock.find('POST', '/api/adminconsole/diagnostic-tools/runs')[0].body as Record<string, any>;
        expect(body.tool).toBe('PING');
        const originUrl = String(body.origin.url);
        expect(originUrl).not.toContain('metric=');
        expect(originUrl).not.toContain('keep=');
        expect(originUrl).not.toContain('old');
        const originParams = new URLSearchParams(originUrl.split('?')[1]);
        expect(originParams.get('tab')).toBe('statistics');
        expect(originParams.get('view')).toBe('devices');
        expect(originParams.get('preset')).toBe('1h');
        expect(originParams.get('compare')).toBe('previous');
        expect(originParams.get('unit')).toBe('auto');
        expect(originParams.get('deviceId')).toBe('device:1');
        const nestedReturn = originParams.get('returnTo')!;
        expect(nestedReturn).not.toContain('metric=');
        const nestedParams = new URLSearchParams(nestedReturn.split('?')[1]);
        expect(nestedParams.get('tab')).toBe('statistics');
        expect(nestedParams.get('view')).toBe('firewall');
        expect(nestedParams.get('preset')).toBe('1h');
        // The UI back button still restores the untouched prior URL including retained keys.
        await wrapper.get('[data-doctor-back-button]').trigger('click');
        await settleFlush();
        expect(window.location.hash).toContain('metric=future');
        expect(window.location.hash).toContain('keep=1');
        expect(window.location.hash).toContain('returnTo=');
    });

    it('shows a clear error when the backend rejects the origin (400 invalidOrigin)', async () => {
        const mounted = mountDoctor({ query: '?view=tools&tool=PING&deviceId=device:1' });
        wrapper = mounted.wrapper;
        await flush();
        mounted.backend.state.startHandler = () => ({ status: 400, body: 'adminconsole.diagnostics.error.invalidOrigin' });
        await wrapper.get('[data-tool-host-input="PING"]').setValue('example.org');
        await wrapper.get('[data-tool-start="PING"]').trigger('click');
        await flush(10);
        await wrapper.get('[data-doctor-confirm-start]').trigger('click');
        await flush();
        expect(wrapper.get('[data-tool-card="PING"] [data-tool-error]').text()).toContain('The origin of this request is invalid.');
    });

    it('navigates to the real manualrecording state from a manual recording result', async () => {
        expect(getStateByName('manualrecording')).toBeDefined();
        const hashes: string[] = [];
        const features = ['BAS', 'PRO', 'FAM', 'WOL'];
        const router = new NavigationController({
            security: { isAuthenticated: () => true },
            registration: {
                getProductInfo: () => ({ productFeatures: features }),
                getRegistrationInfo: () => undefined,
                hasProductKey: (key: string) => features.includes(key)
            },
            console: { isPageSpinner: () => false, isGlobalSpinner: () => false, initiallyShowNavBar: () => false },
            replaceHash: (hash: string) => hashes.push(hash)
        } as any);
        const run = makeRun('MANUAL_RECORDING', {
            id: 'run-manual', state: 'COMPLETED', deviceId: 'device:1',
            finishedAt: '2027-01-01T10:02:00Z', expiresAt: '2027-01-01T11:02:00Z',
            resultAvailable: true,
            result: { state: 'stopped', recordingActive: false, deviceId: 'device:1', stopReason: 'end' },
            resultLinks: { status: '/api/adminconsole/recording/status', result: '/api/adminconsole/recording/result' }
        });
        router.current.value = { name: 'doctor', params: {}, query: {}, path: '#!/doctor' };
        const mounted = mountDoctor({ query: '?view=runs', backendOverrides: { recent: [run] }, router });
        wrapper = mounted.wrapper;
        await flush();
        await wrapper.get('[data-recent-toggle="run-manual"]').trigger('click');
        await flush(10);
        await wrapper.get('[data-run-open-recording]').trigger('click');
        await flush(10);
        expect(router.current.value.name).toBe('manualrecording');
        expect(router.current.value.name).not.toBe('default');
        expect(router.current.value.path).toContain('manualrecording');
        expect(hashes.some((hash) => hash.includes('manualrecording'))).toBe(true);
    });

    it('updates header context controls and sends the updated context with a start request', async () => {
        const mounted = mountDoctor({ query: '?view=tools&tool=PING' });
        wrapper = mounted.wrapper;
        await flush();
        await wrapper.get('[data-doctor-device-select]').setValue('device:2');
        await flush(10);
        await wrapper.get('[data-doctor-range-select]').setValue('15m');
        await flush(10);
        const query = new URLSearchParams(window.location.hash.split('?')[1]);
        expect(query.get('deviceId')).toBe('device:2');
        expect(query.get('preset')).toBe('15m');
        expect(wrapper.find('[data-tool-prefilled]').exists()).toBe(false);
        await wrapper.get('[data-tool-host-input="PING"]').setValue('example.org');
        await wrapper.get('[data-tool-start="PING"]').trigger('click');
        await flush(10);
        await wrapper.get('[data-doctor-confirm-start]').trigger('click');
        await flush();
        const body = mounted.mock.find('POST', '/api/adminconsole/diagnostic-tools/runs')[0].body as Record<string, any>;
        expect(body.deviceId).toBe('device:2');
        expect(body.params).toEqual({ preset: '15m', compare: 'previous', unit: 'auto', host: 'example.org' });
    });
});
