import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick } from 'vue';
import DoctorPage from '../settings/components/pages/DoctorPage.vue';
import {
    ANALYSIS_RUN_ID,
    ANALYSIS_DEVICES,
    createAnalysisHarness,
    deviceAnalysisDescriptor,
    settingsContextKey
} from './device-analysis-test-helpers';
import { setLocation, settle } from './helpers';

let wrapper: VueWrapper | undefined;

function mountDoctor(options: {
    query?: string;
    language?: 'en' | 'de';
    developerActive?: boolean;
    harness?: ReturnType<typeof createAnalysisHarness>;
} = {}) {
    const harness = options.harness || createAnalysisHarness({ language: options.language || 'en' });
    if (options.language) {
        harness.ctx.i18n.setLanguage(options.language);
    }
    if (options.developerActive === false) {
        harness.developer.state.active = false;
    }
    setLocation('/settings/#!/doctor' + (options.query || ''));
    wrapper = mount(DoctorPage, {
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
    Object.defineProperty(document, 'hidden', { configurable: true, value: false });
    Object.defineProperty(window.URL, 'createObjectURL', {
        value: vi.fn(() => 'blob:analysis'),
        configurable: true,
        writable: true
    });
    Object.defineProperty(window.URL, 'revokeObjectURL', {
        value: vi.fn(),
        configurable: true,
        writable: true
    });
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

describe('Doctor DEVICE_ANALYSIS start card and run flow', () => {
    it('renders the real device analysis card with privacy, retention and pre-roll notes and no placeholder', async () => {
        const returnTo = '/settings/#!/developer?tab=statistics&view=devices&preset=6h&deviceId=device:1';
        mountDoctor({
            query: '?view=tools&tool=DEVICE_ANALYSIS&deviceId=device:1&preset=6h&returnTo=' + encodeURIComponent(returnTo)
        });
        await flush(40);
        const root = wrapper!;
        const card = root.get('[data-tool-card="DEVICE_ANALYSIS"]');
        expect(card.attributes('data-tool-availability')).toBe('available');
        expect(card.classes()).toContain('is-highlighted');
        expect(card.find('[data-tool-placeholder]').exists()).toBe(false);
        expect(card.find('form').exists()).toBe(true);
        expect(card.text()).toContain('Temporary device analysis');
        expect(card.text()).not.toContain('follows with #99');
        expect(card.get('[data-tool-prefilled]').text()).toContain('Living Room');

        expect(card.get('[data-device-analysis-privacy]').text()).toBe(
            'Domains, IP addresses, resolvers, decisions, timestamps — no content, no URL paths, no headers, no packet captures'
        );
        expect(card.get('[data-device-analysis-not-recorded]').text()).toContain('No URL paths, headers, cookies, bodies or packet captures');
        expect(card.get('[data-device-analysis-visibility]').text()).toContain('Developer Mode');
        expect(card.get('[data-device-analysis-retention]').text()).toContain('deleted automatically after the retention period');
        expect(card.get('[data-device-analysis-preroll]').text()).toContain('Pre-roll not available');
        expect(card.get('[data-device-analysis-preroll]').text()).toContain('synchronous without a preparing phase');
        expect(card.get('[data-device-analysis-preroll]').text()).toContain('120');

        const durationSelect = card.get('[data-tool-duration-select="DEVICE_ANALYSIS"]');
        const options = durationSelect.findAll('option');
        expect(options.map((option) => option.attributes('value'))).toEqual(['300', '600', '900', '1800']);
        expect(options.map((option) => option.text())).toEqual(['5 minutes', '10 minutes', '15 minutes', '30 minutes']);
        expect((durationSelect.element as HTMLSelectElement).value).toBe('600');
        expect(card.find('[data-tool-device-select="DEVICE_ANALYSIS"]').exists()).toBe(true);
        expect(card.find('[data-tool-start="DEVICE_ANALYSIS"]').exists()).toBe(true);
    });

    it('starts a real DEVICE_ANALYSIS run with durationSeconds, confirmation and opens the workspace', async () => {
        const returnTo = '/settings/#!/developer?tab=statistics&view=devices&preset=6h&deviceId=device:1';
        const harness = mountDoctor({
            query: '?view=tools&tool=DEVICE_ANALYSIS&deviceId=device:1&preset=6h&returnTo=' + encodeURIComponent(returnTo)
        });
        await flush(40);
        const root = wrapper!;
        const card = root.get('[data-tool-card="DEVICE_ANALYSIS"]');
        await card.get('[data-tool-duration-select="DEVICE_ANALYSIS"]').setValue('900');
        await card.get('[data-tool-start="DEVICE_ANALYSIS"]').trigger('click');
        await flush(20);
        expect(harness.state.startBodies).toHaveLength(0);

        const dialog = root.get('[data-doctor-start-dialog]');
        expect(dialog.get('[data-doctor-confirm-tool]').text()).toBe('Temporary device analysis');
        expect(dialog.get('[data-doctor-confirm-device]').text()).toContain('Living Room');
        expect(dialog.get('[data-doctor-confirm-params]').text()).toContain('15 minutes');
        expect(dialog.get('[data-doctor-confirm-privacy]').text()).toContain('Domains, IP addresses');
        expect(dialog.get('[data-doctor-confirm-privacy]').text()).toContain('no packet captures');
        expect(dialog.get('[data-doctor-confirm-retention]').text()).toContain('retention period');

        await dialog.get('[data-doctor-confirm-start]').trigger('click');
        await flush(60);
        expect(harness.state.startBodies).toHaveLength(1);
        const body = harness.state.startBodies[0];
        expect(body.tool).toBe('DEVICE_ANALYSIS');
        expect(body.deviceId).toBe('device:1');
        expect(body.params).toMatchObject({ preset: '6h', compare: 'previous', unit: 'auto', durationSeconds: 900 });
        expect(body.origin.view).toBe('doctor:tools');
        expect(String(body.origin.url)).toContain('/settings/#!/developer?tab=statistics&view=devices');

        // Workspace opens for the started run and keeps context in the URL.
        const hash = window.location.hash;
        expect(hash).toContain('view=device-analysis');
        expect(hash).toContain('runId=' + ANALYSIS_RUN_ID);
        const workspace = root.get('[data-device-analysis-workspace]');
        expect(workspace.get('[data-analysis-state]').text()).toBe('Running');
        expect(workspace.find('[data-analysis-end]').exists()).toBe(true);
        expect(workspace.find('[data-analysis-cancel]').exists()).toBe(true);
        expect(workspace.find('[data-analysis-countdown]').exists()).toBe(true);
        expect(workspace.find('[data-marker-playback]').exists()).toBe(true);
        expect(workspace.find('[data-analysis-timeline]').exists()).toBe(true);
        expect(root.get('[data-doctor-tab="runs"]').attributes('aria-selected')).toBe('true');
    });

    it('renders the German device analysis start card with the exact privacy wording', async () => {
        mountDoctor({
            query: '?view=tools&tool=DEVICE_ANALYSIS&deviceId=device:1',
            language: 'de'
        });
        await flush(40);
        const card = wrapper!.get('[data-tool-card="DEVICE_ANALYSIS"]');
        expect(card.get('[data-device-analysis-privacy]').text()).toBe(
            'Domains, IP-Adressen, Resolver, Entscheidungen, Zeitpunkte — keine Inhalte, keine URL-Pfade, keine Header, keine Paketmitschnitte'
        );
        expect(card.get('[data-device-analysis-retention]').text()).toContain('Aufbewahrungsfrist');
        expect(card.get('[data-device-analysis-preroll]').text()).toContain('Pre-Roll nicht verfügbar');
        expect(card.text()).toContain('Befristete Geräteanalyse');
        expect(card.text()).not.toContain('ADMINCONSOLE.');
        expect(card.get('[data-tool-duration-select="DEVICE_ANALYSIS"]').findAll('option').map((o) => o.text()))
            .toEqual(['5 Minuten', '10 Minuten', '15 Minuten', '30 Minuten']);
    });

    it('requires a device before opening the confirmation dialog', async () => {
        const harness = mountDoctor({ query: '?view=tools&tool=DEVICE_ANALYSIS' });
        await flush(40);
        const root = wrapper!;
        await root.get('[data-tool-start="DEVICE_ANALYSIS"]').trigger('click');
        await flush(20);
        expect(root.get('[data-tool-card="DEVICE_ANALYSIS"] [data-tool-field-error]').text()).toBe('Please select a device.');
        expect(root.find('[data-doctor-start-dialog]').exists()).toBe(false);
        expect(harness.state.startBodies).toHaveLength(0);
    });

    it('honours Developer Mode gating for device analysis', async () => {
        mountDoctor({ query: '?view=tools&tool=DEVICE_ANALYSIS&deviceId=device:1', developerActive: false });
        await flush(40);
        const card = wrapper!.get('[data-tool-card="DEVICE_ANALYSIS"]');
        expect(card.find('[data-tool-gating-inactive]').exists()).toBe(true);
        expect(card.get('[data-tool-start="DEVICE_ANALYSIS"]').attributes('disabled')).toBeDefined();
    });

    it('surfaces 409 device conflict with activeRunId and opens the active run from recordings', async () => {
        const harness = mountDoctor({
            query: '?view=tools&tool=DEVICE_ANALYSIS&deviceId=device:1'
        });
        await flush(40);
        const root = wrapper!;
        harness.state.startError = {
            status: 409,
            body: {
                error: 'adminconsole.diagnostics.error.conflictActiveDevice',
                activeRunId: ANALYSIS_RUN_ID,
                reason: 'device'
            }
        };
        await root.get('[data-tool-start="DEVICE_ANALYSIS"]').trigger('click');
        await flush(20);
        await root.get('[data-doctor-confirm-start]').trigger('click');
        await flush(40);
        const error = root.get('[data-tool-card="DEVICE_ANALYSIS"] [data-tool-error]');
        expect(error.text()).toContain('Run already active');
        expect(error.get('[data-tool-conflict-run]').text()).toContain(ANALYSIS_RUN_ID);
        expect(error.get('[data-tool-conflict]').text()).toContain('A recording is already active for this device.');

        // An active device analysis can be opened from the recordings view.
        harness.state.startError = null;
        const activeRun = {
            id: ANALYSIS_RUN_ID,
            tool: 'DEVICE_ANALYSIS',
            state: 'RUNNING',
            deviceId: 'device:1',
            startedAt: '2027-01-01T09:55:00Z',
            endsAt: '2027-01-01T10:05:00Z',
            finishedAt: null,
            maxDuration: 1800,
            progress: { events: 12, dropped: 2 },
            context: null,
            origin: null,
            expiresAt: null,
            error: null,
            result: null,
            toolNameKey: 'adminconsole.diagnostics.tools.deviceAnalysis.name',
            toolDescriptionKey: 'adminconsole.diagnostics.tools.deviceAnalysis.description',
            resultType: 'EVENT_TIMELINE',
            availability: 'available',
            availabilityReason: null,
            endSupported: true,
            cancelSupported: true,
            abortSupported: false,
            runsUntilDisabled: false,
            resultAvailable: false,
            resultLinks: null,
            exception: null
        };
        harness.state.activeRuns.push(activeRun);
        await root.get('[data-doctor-tab="runs"]').trigger('click');
        await flush(20);
        await root.get('[data-runs-refresh]').trigger('click');
        await flush(50);
        const openButton = root.get('[data-run-id="' + ANALYSIS_RUN_ID + '"] [data-run-open-analysis]');
        await openButton.trigger('click');
        await flush(60);
        expect(root.find('[data-device-analysis-workspace]').exists()).toBe(true);
        expect(window.location.hash).toContain('runId=' + ANALYSIS_RUN_ID);
    });

    it('renders the finished device analysis result card with open-analysis action', async () => {
        const harness = createAnalysisHarness();
        harness.state.recentRuns = [{
            id: ANALYSIS_RUN_ID,
            tool: 'DEVICE_ANALYSIS',
            state: 'COMPLETED',
            deviceId: 'device:1',
            startedAt: '2027-01-01T09:55:00Z',
            endsAt: '2027-01-01T10:05:00Z',
            finishedAt: '2027-01-01T10:00:00Z',
            expiresAt: '2027-01-01T11:00:00Z',
            maxDuration: 1800,
            progress: { events: 12, dropped: 2 },
            result: {
                kind: 'deviceAnalysis', eventCount: 12, dropped: 2, markerCount: 1,
                preRollSupported: false, preRollReason: 'sync_start_no_preparing_phase', exceptionActive: false
            },
            resultAvailable: true,
            toolNameKey: 'adminconsole.diagnostics.tools.deviceAnalysis.name',
            resultType: 'EVENT_TIMELINE',
            endSupported: true,
            cancelSupported: true,
            abortSupported: false,
            runsUntilDisabled: false,
            exception: null
        }];
        mountDoctor({ query: '?view=runs', harness });
        await flush(40);
        const root = wrapper!;
        await root.get('[data-recent-toggle="' + ANALYSIS_RUN_ID + '"]').trigger('click');
        await flush(20);
        const runCard = root.get('[data-run-id="' + ANALYSIS_RUN_ID + '"]');
        expect(runCard.find('[data-run-device-analysis-field]').exists()).toBe(true);
        expect(runCard.get('[data-run-open-analysis]').text()).toBe('Open analysis');
        await runCard.get('[data-run-open-analysis]').trigger('click');
        await flush(60);
        expect(root.find('[data-device-analysis-workspace]').exists()).toBe(true);
    });
});
