import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick } from 'vue';
import DoctorPage from '../settings/components/pages/DoctorPage.vue';
import {
    ANALYSIS_RUN_ID,
    ANALYSIS_DEVICES,
    createAnalysisHarness,
    deviceAnalysisDescriptor,
    summaryFixture,
    timelineFixture,
    settingsContextKey
} from './device-analysis-test-helpers';
import { formatDiagnosticTime } from '../settings/services/diagnosticTools';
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
        expect(card.get('[data-device-analysis-preroll]').text()).toContain('Pre-roll buffer while preparing');
        expect(card.get('[data-device-analysis-preroll]').text()).toContain('500');
        expect(card.get('[data-device-analysis-preroll]').text()).toContain('not a guaranteed 120-second pre-start capture');
        expect(card.get('[data-device-analysis-preroll]').text()).toContain('only over events actually captured');
        expect(card.get('[data-device-analysis-preroll]').text()).not.toContain('Pre-roll not available');
        expect(card.get('[data-device-analysis-preroll]').text()).not.toContain('synchronous without a preparing phase');
        expect(card.get('[data-device-analysis-preroll]').text()).not.toContain('sync_start_no_preparing_phase');
        expect(card.get('[data-device-analysis-preroll]').attributes('data-device-analysis-preroll')).toBe('supported');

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
        expect(card.get('[data-device-analysis-preroll]').text()).toContain('Vorlauf-Puffer während der Vorbereitung');
        expect(card.get('[data-device-analysis-preroll]').text()).toContain('500');
        expect(card.get('[data-device-analysis-preroll]').text()).toContain('keine garantierte Erfassung über 120 Sekunden vor dem Start');
        expect(card.get('[data-device-analysis-preroll]').text()).not.toContain('Pre-Roll nicht verfügbar');
        expect(card.get('[data-device-analysis-preroll]').text()).not.toContain('ohne Vorbereitungsphase');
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
                preRollSupported: true, preRollReason: null, preRollSeconds: 120, preRollMaxEvents: 500,
                preRollEventCount: 4, preRollDropped: 1, exceptionActive: false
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
        const fieldTexts = runCard.findAll('[data-run-device-analysis-field]').map((entry) => entry.text());
        expect(fieldTexts).toContain('4');
        expect(fieldTexts).toContain('1');
        const prerollNote = runCard.get('[data-run-device-analysis-preroll]');
        expect(prerollNote.attributes('data-run-device-analysis-preroll')).toBe('supported');
        expect(prerollNote.text()).toContain('Pre-roll buffer');
        expect(prerollNote.text()).toContain('merged events captured while preparing: 4');
        expect(prerollNote.text()).toContain('dropped pre-roll events: 1');
        expect(prerollNote.text()).not.toContain('1 pre-roll events');
        expect(prerollNote.text()).not.toContain('1 events');
        expect(prerollNote.text()).toContain('500');
        expect(prerollNote.text()).toContain('not a guaranteed 120-second pre-start capture');
        expect(runCard.text()).not.toContain('Pre-roll not available');
        expect(runCard.text()).not.toContain('sync_start_no_preparing_phase');
        expect(runCard.get('[data-run-open-analysis]').text()).toBe('Open analysis');
        await runCard.get('[data-run-open-analysis]').trigger('click');
        await flush(60);
        expect(root.find('[data-device-analysis-workspace]').exists()).toBe(true);
    });

    it('renders a state-aware preparing suffix in the tool card active note for PENDING runs', async () => {
        const harness = createAnalysisHarness();
        harness.state.activeRuns = [{
            id: ANALYSIS_RUN_ID,
            tool: 'DEVICE_ANALYSIS',
            state: 'PENDING',
            deviceId: 'device:1',
            createdAt: '2027-01-01T09:57:00Z',
            startedAt: null,
            endsAt: '2027-01-01T10:07:00Z',
            finishedAt: null,
            maxDuration: 1800,
            progress: { events: 1, dropped: 0 },
            context: null,
            origin: null,
            expiresAt: null,
            error: null,
            result: null,
            toolNameKey: 'adminconsole.diagnostics.tools.deviceAnalysis.name',
            resultType: 'EVENT_TIMELINE',
            endSupported: true,
            cancelSupported: true,
            abortSupported: false,
            runsUntilDisabled: false,
            resultAvailable: false,
            exception: null
        }];
        mountDoctor({ query: '?view=tools&tool=DEVICE_ANALYSIS&deviceId=device:1', harness });
        await flush(40);
        const card = wrapper!.get('[data-tool-card="DEVICE_ANALYSIS"]');
        const note = card.get('[data-tool-active-note]');
        const noteText = note.text().replace(/\s+/g, ' ');
        expect(noteText).toContain('Active: Preparing');
        expect(noteText).toContain('Ends ' + formatDiagnosticTime('2027-01-01T10:07:00Z', 'en'));
        expect(noteText).not.toContain('Recording running');
        expect(card.find('[data-tool-open-analysis="' + ANALYSIS_RUN_ID + '"]').exists()).toBe(true);
    });

    it('treats a missing preRollSupported descriptor flag as supported and only explicit false as unsupported', async () => {
        const missing = createAnalysisHarness();
        missing.state.tools = [deviceAnalysisDescriptor({ preRollSupported: undefined })];
        mountDoctor({ query: '?view=tools&tool=DEVICE_ANALYSIS&deviceId=device:1', harness: missing });
        await flush(40);
        let note = wrapper!.get('[data-tool-card="DEVICE_ANALYSIS"] [data-device-analysis-preroll]');
        expect(note.attributes('data-device-analysis-preroll')).toBe('supported');
        expect(note.text()).toContain('Pre-roll buffer while preparing');
        wrapper!.unmount();
        wrapper = undefined;

        const unsupported = createAnalysisHarness();
        unsupported.state.tools = [deviceAnalysisDescriptor({ preRollSupported: false })];
        mountDoctor({ query: '?view=tools&tool=DEVICE_ANALYSIS&deviceId=device:1', harness: unsupported });
        await flush(40);
        note = wrapper!.get('[data-tool-card="DEVICE_ANALYSIS"] [data-device-analysis-preroll]');
        expect(note.attributes('data-device-analysis-preroll')).toBe('unsupported');
        expect(note.text()).toBe('Pre-roll capture is not supported for this run.');
    });

    it('treats a missing preRollSupported result flag as supported and only explicit false as unsupported in the run card', async () => {
        for (const explicit of [undefined, false] as const) {
            const harness = createAnalysisHarness();
            const result: Record<string, any> = {
                kind: 'deviceAnalysis', eventCount: 12, dropped: 2, markerCount: 1,
                preRollReason: null, preRollSeconds: 120, preRollMaxEvents: 500,
                preRollEventCount: 4, preRollDropped: 1, exceptionActive: false
            };
            if (explicit !== undefined) {
                result.preRollSupported = explicit;
            }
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
                result,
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
            const note = root.get('[data-run-id="' + ANALYSIS_RUN_ID + '"] [data-run-device-analysis-preroll]');
            if (explicit === undefined) {
                expect(note.attributes('data-run-device-analysis-preroll')).toBe('supported');
                expect(note.text()).toContain('Pre-roll buffer');
                expect(note.text()).toContain('merged events captured while preparing: 4');
            } else {
                expect(note.attributes('data-run-device-analysis-preroll')).toBe('unsupported');
                expect(note.text()).toBe('Pre-roll capture is not supported for this run.');
            }
            wrapper!.unmount();
            wrapper = undefined;
        }
    });
});

describe('Doctor DEVICE_ANALYSIS preparing phase (PENDING)', () => {
    function pendingTimeline() {
        const summary = summaryFixture({
            state: 'PENDING',
            eventCount: 0,
            dropped: 1,
            markers: [],
            referenceMarkerId: null,
            referenceMarker: null,
            firstErrorAfterMarker: null,
            firstBlockAfterMarker: null,
            firstIssueAfterMarker: null,
            noMeasurement: true,
            noMeasurementKey: 'adminconsole.diagnostics.deviceAnalysis.noMeasurement',
            preRollEventCount: 0,
            preRollDropped: 1
        });
        return timelineFixture({
            state: 'PENDING',
            startedAt: null,
            endsAt: '2027-01-01T10:08:00Z',
            finishedAt: null,
            progress: { events: 2, dropped: 1 },
            markers: [],
            referenceMarkerId: null,
            dropped: 1,
            timeline: [],
            groups: [],
            summary
        });
    }

    it('starts PENDING, renders preparing state and countdown, then transitions to RUNNING on poll', async () => {
        let current = pendingTimeline();
        const harness = createAnalysisHarness({ timeline: () => current });
        harness.state.startPending = true;
        mountDoctor({
            harness,
            query: '?view=tools&tool=DEVICE_ANALYSIS&deviceId=device:1'
        });
        await flush(40);
        const root = wrapper!;
        await root.get('[data-tool-start="DEVICE_ANALYSIS"]').trigger('click');
        await flush(20);
        await root.get('[data-doctor-confirm-start]').trigger('click');
        await flush(60);

        const workspace = root.get('[data-device-analysis-workspace]');
        expect(workspace.get('[data-analysis-state]').text()).toBe('Preparing');
        const preparing = workspace.get('[data-analysis-preparing]');
        expect(preparing.attributes('role')).toBe('note');
        expect(preparing.text()).toContain('Preparing capture');
        expect(preparing.text()).toContain('End or cancel is available now');
        expect(workspace.get('[data-analysis-countdown]').text()).toBe('Remaining 10:00');
        expect(workspace.get('[data-analysis-ends-at]').text()).toContain('Ends at');
        expect(workspace.get('[data-analysis-progress]').text()).toContain('Buffered while preparing: 2 events, 1 dropped');
        expect(workspace.find('[data-analysis-end]').exists()).toBe(true);
        expect(workspace.find('[data-analysis-cancel]').exists()).toBe(true);
        expect(workspace.find('[data-analysis-started]').exists()).toBe(false);
        expect(workspace.find('[data-analysis-no-measurement]').exists()).toBe(false);
        expect(workspace.find('[data-summary-no-measurement]').exists()).toBe(false);
        expect(workspace.get('[data-summary-preparing]').attributes('role')).toBe('note');
        expect(workspace.get('[data-summary-preparing]').text()).toContain('summary is populated once the run is running');
        // Backend reports summary.dropped == preRollDropped while PENDING: the
        // top-level "event limit reached" banner must stay gated during preparing.
        expect(workspace.find('[data-analysis-dropped-banner]').exists()).toBe(false);
        expect(workspace.text()).not.toContain('event limit was reached');
        expect(workspace.get('[data-timeline-empty]').text()).toContain('Capture is being prepared');
        expect(workspace.find('[data-missing-sources]').exists()).toBe(false);
        expect(workspace.find('[data-analysis-load-error]').exists()).toBe(false);
        expect(workspace.get('[data-analysis-live]').text()).toContain('Device analysis is being prepared');
        expect(workspace.findAll('[role="status"]')).toHaveLength(1);
        expect(workspace.findAll('[role="status"]')[0].attributes('data-analysis-live')).toBeDefined();
        expect(root.text()).not.toContain('ADMINCONSOLE.');
        const startedRun = harness.state.activeRuns[0];
        expect(startedRun.state).toBe('PENDING');
        expect(startedRun.startedAt).toBeNull();
        expect(typeof startedRun.createdAt).toBe('string');
        expect(harness.ctx.notifications.info).toHaveBeenCalledWith(
            'ADMINCONSOLE.DIAGNOSTICS.RUNS.NOTIFICATION_PREPARING',
            expect.objectContaining({
                tool: 'Temporary device analysis',
                time: formatDiagnosticTime(startedRun.endsAt, 'en')
            })
        );
        expect(harness.ctx.notifications.info).not.toHaveBeenCalledWith(
            'ADMINCONSOLE.DIAGNOSTICS.RUNS.NOTIFICATION_STARTED',
            expect.anything()
        );

        // Backend transitions to RUNNING: the 2 s poll picks it up seamlessly.
        current = timelineFixture({
            state: 'RUNNING',
            startedAt: '2027-01-01T09:58:05Z'
        });
        await vi.advanceTimersByTimeAsync(2000);
        await flush(50);
        expect(workspace.get('[data-analysis-state]').text()).toBe('Running');
        expect(workspace.find('[data-analysis-preparing]').exists()).toBe(false);
        expect(workspace.find('[data-summary-preparing]').exists()).toBe(false);
        expect(workspace.find('[data-timeline-list]').exists()).toBe(true);
        expect(workspace.get('[data-analysis-dropped-banner]').text()).toContain('2 events were dropped');
        expect(workspace.get('[data-analysis-live]').text()).toContain('Preparing finished');
        expect(workspace.find('[data-analysis-load-error]').exists()).toBe(false);
    });

    it('renders an active PENDING run card with preparing badge, countdown, end/cancel and requested time', async () => {
        const harness = createAnalysisHarness();
        harness.state.activeRuns = [{
            id: ANALYSIS_RUN_ID,
            tool: 'DEVICE_ANALYSIS',
            state: 'PENDING',
            deviceId: 'device:1',
            createdAt: '2027-01-01T09:57:00Z',
            startedAt: null,
            endsAt: '2027-01-01T10:07:00Z',
            finishedAt: null,
            maxDuration: 1800,
            progress: { events: 3, dropped: 1 },
            context: null,
            origin: null,
            expiresAt: null,
            error: null,
            result: null,
            toolNameKey: 'adminconsole.diagnostics.tools.deviceAnalysis.name',
            resultType: 'EVENT_TIMELINE',
            endSupported: true,
            cancelSupported: true,
            abortSupported: false,
            runsUntilDisabled: false,
            resultAvailable: false,
            exception: null
        }];
        mountDoctor({ query: '?view=runs', harness });
        await flush(40);
        const root = wrapper!;
        const card = root.get('[data-run-id="' + ANALYSIS_RUN_ID + '"]');
        expect(card.attributes('data-run-state')).toBe('PENDING');
        expect(card.get('[data-run-state-badge]').text()).toBe('Preparing');
        expect(card.get('[data-run-preparing]').attributes('role')).toBe('note');
        expect(card.get('[data-run-preparing]').text()).toContain('Preparing capture');
        expect(card.get('[data-run-created]').text()).toContain('Requested');
        expect(card.find('[data-run-started]').exists()).toBe(false);
        expect(card.get('[data-run-countdown]').text()).toBe('Remaining 09:00');
        expect(card.get('[data-run-progress]').text()).toContain('Buffered while preparing: 3 events, 1 dropped');
        expect(card.get('[data-run-progress]').text()).not.toContain('Progress:');
        expect(card.get('[data-run-end]').attributes('disabled')).toBeUndefined();
        expect(card.get('[data-run-cancel]').attributes('disabled')).toBeUndefined();
        expect(root.get('[data-doctor-active-text]').text()).toContain('Preparing · ends');

        await card.get('[data-run-end]').trigger('click');
        await flush(40);
        expect(harness.mock.find('POST', '/api/adminconsole/diagnostic-tools/runs/' + ANALYSIS_RUN_ID + '/end')).toHaveLength(1);
        expect(root.find('[data-run-action-error]').exists()).toBe(false);
    });

    it('shows an honest empty result when a PENDING run is ended before capture starts', async () => {
        const harness = createAnalysisHarness();
        harness.state.recentRuns = [{
            id: ANALYSIS_RUN_ID,
            tool: 'DEVICE_ANALYSIS',
            state: 'COMPLETED',
            deviceId: 'device:1',
            createdAt: '2027-01-01T09:57:00Z',
            startedAt: null,
            endsAt: '2027-01-01T10:07:00Z',
            finishedAt: '2027-01-01T09:57:02Z',
            expiresAt: '2027-01-01T10:57:02Z',
            maxDuration: 1800,
            progress: { events: 0, dropped: 2 },
            result: {
                kind: 'deviceAnalysis', eventCount: 0, dropped: 2, markerCount: 0,
                preRollSupported: true, preRollReason: null, preRollSeconds: 120, preRollMaxEvents: 500,
                preRollEventCount: 0, preRollDropped: 2, exceptionActive: false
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
        const card = root.get('[data-run-id="' + ANALYSIS_RUN_ID + '"]');
        expect(card.get('[data-run-state-badge]').text()).toBe('Completed');
        expect(card.get('[data-run-device-analysis-ended-before-running]').text())
            .toContain('ended before capture started');
        const fields = card.findAll('[data-run-device-analysis-field]').map((entry) => entry.text());
        expect(fields).toContain('0');
        expect(fields).toContain('2');
        expect(card.get('[data-run-device-analysis-preroll]').attributes('data-run-device-analysis-preroll')).toBe('supported');
        expect(card.get('[data-run-device-analysis-preroll]').text()).toContain('merged events captured while preparing: 0');
        expect(card.get('[data-run-device-analysis-preroll]').text()).toContain('dropped pre-roll events: 2');
        expect(card.find('[data-run-end]').exists()).toBe(false);
    });
});
