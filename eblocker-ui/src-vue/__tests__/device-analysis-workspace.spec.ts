import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick } from 'vue';
import DeviceAnalysisWorkspace from '../settings/components/doctor/device-analysis/DeviceAnalysisWorkspace.vue';
import { formatClockTime, resolutionCanLinkList, resolutionListId } from '../settings/components/doctor/device-analysis/deviceAnalysisFormat';
import { analysisContextSessionKey } from '../settings/services/analysisContext';
import { formatDiagnosticTime } from '../settings/services/diagnosticTools';
import { ANALYSIS_RUN_ID, ANALYSIS_DEVICES, createAnalysisHarness, markerFixture, timelineFixture, summaryFixture, settingsContextKey } from './device-analysis-test-helpers';
import { setLocation, settle } from './helpers';

let wrapper: VueWrapper | undefined;

function mountWorkspace(harnessOptions: Parameters<typeof createAnalysisHarness>[0] = {}, location?: string) {
    setLocation(location || '/settings/#!/doctor?view=device-analysis&runId=' + ANALYSIS_RUN_ID + '&deviceId=device:1&preset=1h&compare=previous&unit=auto');
    const harness = createAnalysisHarness(harnessOptions);
    wrapper = mount(DeviceAnalysisWorkspace, {
        props: { runId: ANALYSIS_RUN_ID, devices: ANALYSIS_DEVICES, deviceId: 'device:1' },
        global: { provide: { [settingsContextKey]: harness.ctx } },
        attachTo: document.body
    });
    return harness;
}

async function flush(rounds = 20): Promise<void> {
    await settle(rounds);
    await nextTick();
}

beforeEach(() => {
    sessionStorage.clear();
    vi.useFakeTimers();
    vi.setSystemTime(new Date('2027-01-01T09:58:00Z'));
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

describe('DeviceAnalysisWorkspace timeline, summary and sources', () => {
    it('treats blocker list id 0 as a valid non-negative id in device-analysis helpers', () => {
        expect(resolutionListId({ listId: 0 })).toBe('0');
        expect(resolutionListId({ listId: '0' })).toBe('0');
        expect(resolutionCanLinkList({ listId: 0 })).toBe(true);
        expect(resolutionListId({ listId: null })).toBe('');
        expect(resolutionCanLinkList({ listId: null })).toBe(false);
    });

    it('renders grouped Vorgänge with stages, correlation, missing rows and facts-only summary', async () => {
        const harness = mountWorkspace();
        await flush(40);

        const root = wrapper!;
        expect(root.get('[data-analysis-run-id]').attributes('data-analysis-run-id')).toBe(ANALYSIS_RUN_ID);
        expect(root.get('[data-analysis-state]').text()).toBe('Running');
        expect(root.get('[data-analysis-device]').text()).toContain('Living Room');

        // Timeline groups are ordered and include correlation data.
        const operations = root.findAll('[data-timeline-kind="operation"]');
        expect(operations.length).toBeGreaterThanOrEqual(4);
        expect(operations[0].attributes('data-operation-id')).toBe('op-0001');
        expect(operations[0].get('[data-operation-domain]').text()).toBe('music.amazon.de');
        expect(operations[0].get('[data-correlation-cname]').text()).toContain('music.amazon.de → audio.amazon.com');
        expect(operations[0].get('[data-correlation-answers]').text()).toContain('203.0.113.10');
        expect(operations[0].get('[data-correlation-connections]').text()).toContain('Port 443');

        // Events in the first group are ordered by seq with stages and decisions.
        const firstGroupEvents = operations[0].findAll('[data-timeline-event]');
        expect(firstGroupEvents.map((row) => row.attributes('data-timeline-event'))).toEqual(['1', '2', '3', '4', '5', '6', '7']);
        expect(firstGroupEvents[0].text()).toContain('DNS query');
        expect(firstGroupEvents[3].text()).toContain('Filter decision');
        expect(firstGroupEvents[3].text()).toContain('allowed');
        expect(firstGroupEvents[4].text()).toContain('blocked');
        expect(firstGroupEvents[5].text()).toContain('TCP connection');
        expect(firstGroupEvents[5].text()).toContain('42 ms');
        expect(firstGroupEvents[6].text()).toContain('Abort');
        expect(firstGroupEvents[6].text()).toContain('timeout');

        // Missing measurements are explicit labelled rows.
        const missingTexts = root.findAll('[data-missing-source]').map((row) => row.text());
        expect(missingTexts).toContain('No measurement: QUIC — source not instrumented');
        expect(missingTexts).toContain('No measurement: TLS handshake — source not instrumented');
        expect(missingTexts).toContain('No measurement: Tor — device not routed through Tor');
        expect(missingTexts).toContain('No measurement: System — no events in the period');

        // Dropped events are counted, not hidden.
        expect(root.get('[data-timeline-dropped]').text()).toContain('2 events were dropped');
        expect(root.get('[data-analysis-dropped-banner]').text()).toContain('2 events were dropped');

        // Summary panel with per-stage counts and first issue after reference marker.
        expect(root.get('[data-summary-event-count]').text()).toBe('12');
        expect(root.get('[data-summary-dropped]').text()).toBe('2');
        expect(root.get('[data-summary-reference]').text()).toContain('Wiedergabestart');
        const quicStage = root.get('[data-summary-stage="QUIC"]');
        expect(quicStage.attributes('data-summary-stage-status')).toBe('missing');
        expect(quicStage.text()).toContain('No measurement: QUIC — source not instrumented');
        expect(root.get('[data-summary-stage="ABORT"]').attributes('data-summary-stage-status')).toBe('measured');
        expect(root.get('[data-summary-first-issue]').text()).toContain('blocked');
        expect(root.get('[data-summary-first-issue]').text()).toContain('music.amazon.de');
        expect(root.get('[data-summary-first-error]').text()).toContain('Abort');
        expect(root.get('[data-summary-first-error]').text()).toContain('timeout');
        expect(root.get('[data-summary-first-block]').text()).toContain('blocked');
        expect(root.get('[data-summary-preroll]').attributes('data-summary-preroll')).toBe('supported');
        expect(root.get('[data-summary-preroll]').text()).toContain('Pre-roll buffer');
        expect(root.get('[data-summary-preroll]').text()).toContain('merged events captured while preparing: 3');
        expect(root.get('[data-summary-preroll]').text()).toContain('dropped pre-roll events: 1');
        expect(root.get('[data-summary-preroll]').text()).not.toContain('1 pre-roll events');
        expect(root.get('[data-summary-preroll]').text()).not.toContain('1 events');
        expect(root.get('[data-summary-preroll]').text()).toContain('500');
        expect(root.get('[data-summary-preroll]').text()).toContain('not a guaranteed 120-second pre-start capture');
        expect(root.get('[data-summary-preroll]').text()).toContain('only over captured events');
        expect(root.get('[data-summary-preroll]').text()).not.toContain('Pre-roll not available');
        expect(root.get('[data-summary-preroll]').text()).not.toContain('synchronous without a preparing phase');
        expect(root.get('[data-summary-preroll]').text()).not.toContain('sync_start_no_preparing_phase');
        expect(root.get('[data-summary-preroll-events]').text()).toBe('3');
        expect(root.get('[data-summary-preroll-dropped]').text()).toBe('1');

        // Facts-only wording and no cause verdict wording.
        expect(root.get('[data-analysis-timeline]').text()).toContain('Facts and correlations only – no cause verdict.');
        expect(harness.mock.find('GET', '/api/adminconsole/diagnostic-tools/runs/' + ANALYSIS_RUN_ID + '/timeline').length).toBeGreaterThanOrEqual(1);
    });

    it('renders rule resolution states honestly, with ids for removed lists and list link when available', async () => {
        const harness = mountWorkspace();
        await flush(40);
        const root = wrapper!;

        const indexedEvent = root.get('[data-timeline-event="4"]');
        expect(indexedEvent.get('[data-event-rule]').text()).toContain('Pattern rule');
        expect(indexedEvent.get('[data-event-rule]').text()).toContain('List Ads');
        expect(indexedEvent.get('[data-event-rule]').text()).toContain('Rule not individually verifiable (indexed list)');
        expect(indexedEvent.get('[data-event-rule-state]').text()).toBe('Rule not individually verifiable (indexed list)');
        expect(indexedEvent.find('[data-rule-list-link]').exists()).toBe(true);
        await indexedEvent.get('[data-rule-list-link]').trigger('click');
        expect(harness.state.routerGoToState).toHaveBeenCalledWith('filteroverview', {
            query: { listId: '7', highlight: 'rule-1', q: 'rule-1' }
        });

        const disabledEvent = root.get('[data-timeline-event="5"]');
        expect(disabledEvent.get('[data-event-rule]').text()).toContain('List disabled');
        expect(disabledEvent.get('[data-event-rule]').text()).toContain('List Custom block');

        const removedListEvent = root.get('[data-timeline-event="11"]');
        expect(removedListEvent.get('[data-event-rule]').text()).toContain('List ID 99');
        expect(removedListEvent.get('[data-event-rule]').text()).toContain('List no longer exists');
        expect(removedListEvent.find('[data-rule-list-link]').exists()).toBe(false);

        const removedRuleEvent = root.get('[data-timeline-event="12"]');
        expect(removedRuleEvent.get('[data-event-rule]').text()).toContain('Rule ID rule-3');
        expect(removedRuleEvent.get('[data-event-rule]').text()).toContain('List Non-indexed block');
        expect(removedRuleEvent.get('[data-event-rule]').text()).toContain('Rule no longer in the list');
        expect(removedRuleEvent.find('[data-rule-list-link]').exists()).toBe(true);

        const domainListEvent = root.get('[data-timeline-event="13"]');
        expect(domainListEvent.get('[data-event-rule]').text()).toContain('Domain list');
        expect(domainListEvent.get('[data-event-rule]').text()).toContain('List ID 4');
        expect(domainListEvent.get('[data-event-rule]').text()).toContain('Not individually verifiable');
        await domainListEvent.get('[data-rule-list-link]').trigger('click');
        expect(harness.state.routerGoToState).toHaveBeenCalledWith('filteroverview', { query: { listId: '4' } });
    });

    it('distinguishes no measurement in the period from missing stages and shows device_not_routed/no_data reasons', async () => {
        const empty = timelineFixture({
            state: 'COMPLETED',
            finishedAt: '2027-01-01T09:55:10Z',
            markers: [],
            referenceMarkerId: null,
            timeline: [],
            groups: [],
            dropped: 0,
            summary: summaryFixture({
                state: 'COMPLETED',
                eventCount: 0,
                dropped: 0,
                markers: [],
                referenceMarkerId: null,
                referenceMarker: null,
                firstIssueAfterMarker: null,
                firstErrorAfterMarker: null,
                firstBlockAfterMarker: null,
                noMeasurement: true,
                noMeasurementKey: 'adminconsole.diagnostics.deviceAnalysis.noMeasurement'
            })
        });
        const harness = mountWorkspace({
            timeline: empty,
            markers: () => []
        });
        await flush(40);
        const root = wrapper!;
        expect(root.get('[data-analysis-no-measurement]').text()).toBe('No measurement in the period');
        expect(root.get('[data-summary-no-measurement]').text()).toBe('No measurement in the period');
        expect(root.get('[data-timeline-empty]').text()).toBe('No measurement in the period');
        expect(root.get('[data-timeline-no-marker]').text()).toContain('No marker set');
        expect(root.get('[data-summary-first-issue]').text()).toContain('None after the reference marker');
        expect(root.get('[data-missing-source="TOR"]').text()).toContain('device not routed through Tor');
        expect(root.get('[data-missing-source="SYSTEM"]').text()).toContain('no events in the period');
        expect(harness.mock.find('GET', '/api/adminconsole/diagnostic-tools/runs/' + ANALYSIS_RUN_ID + '/timeline').length).toBeGreaterThanOrEqual(1);
    });

    it('localizes event source and availability labels with a safe unknown fallback', async () => {
        const custom = timelineFixture();
        const operation = custom.timeline.find((entry: any) => entry.kind === 'operation' && entry.domain === 'music.amazon.de');
        const connect = operation.events.find((event: any) => event.seq === 6);
        connect.source = 'icap';
        connect.availability = 'measured';
        const abort = operation.events.find((event: any) => event.seq === 7);
        abort.source = 'mystery-source';
        abort.availability = 'privacy_disabled';
        const query = operation.events.find((event: any) => event.seq === 1);
        query.source = 'mystery-source';
        query.availability = 'mystery-availability';
        const cname = operation.events.find((event: any) => event.seq === 2);
        cname.source = 'tls-forwarder';
        const answer = operation.events.find((event: any) => event.seq === 3);
        answer.source = 'quic-proxy';
        mountWorkspace({ timeline: custom });
        await flush(40);
        const root = wrapper!;
        const connectText = root.get('[data-timeline-event="6"]').text();
        expect(connectText).toContain('Source ICAP pipeline');
        expect(connectText).toContain('Availability measured');
        expect(connectText).not.toContain('Source icap');
        const cnameText = root.get('[data-timeline-event="2"]').text();
        expect(cnameText).toContain('Source TLS forwarder');
        expect(cnameText).not.toContain('unknown (tls-forwarder)');
        const answerText = root.get('[data-timeline-event="3"]').text();
        expect(answerText).toContain('Source QUIC proxy');
        expect(answerText).not.toContain('unknown (quic-proxy)');
        const abortText = root.get('[data-timeline-event="7"]').text();
        expect(abortText).toContain('Source unknown (mystery-source)');
        expect(abortText).toContain('Availability privacy disabled');
        const queryText = root.get('[data-timeline-event="1"]').text();
        expect(queryText).toContain('Source unknown (mystery-source)');
        expect(queryText).toContain('Availability unknown (mystery-availability)');
        expect(root.text()).not.toContain('ADMINCONSOLE.');
    });

    it('renders German labels without raw keys for timeline, summary and comparison', async () => {
        mountWorkspace({ language: 'de' });
        await flush(40);
        const root = wrapper!;
        expect(root.get('[data-marker-playback]').text()).toBe('Wiedergabestart markieren');
        expect(root.get('[data-timeline-event="6"]').text()).toContain('Quelle ICAP-Pipeline');
        expect(root.get('[data-timeline-event="6"]').text()).toContain('Verfügbarkeit gemessen');
        expect(root.get('[data-missing-source="QUIC"]').text()).toBe('Keine Messung: QUIC — Quelle nicht instrumentiert');
        expect(root.get('[data-missing-source="TOR"]').text()).toContain('Gerät nicht über Tor geroutet');
        expect(root.get('[data-analysis-summary]').text()).toContain('Zusammenfassung');
        expect(root.get('[data-analysis-timeline]').text()).toContain('Nur Fakten und Zuordnungen – keine Ursachenbeurteilung.');
        expect(root.get('[data-analysis-comparison]').text()).toContain('Vorher-Nachher-Vergleich');
        expect(root.get('[data-comparison-metric="tls"]').text()).toContain('keine Messung (Quelle nicht instrumentiert)');
        expect(root.get('[data-timeline-hidden-count]').text()).toContain('Einträge außerhalb des Fokusfensters');
        expect(root.text()).not.toContain('ADMINCONSOLE.');
    });

    it('focuses the timeline around the reference marker with -30 s … +90 s default and shows hidden entries', async () => {
        mountWorkspace();
        await flush(40);
        const root = wrapper!;

        expect(root.get('[data-timeline-focus-marker]').text()).toContain('Wiedergabestart');
        expect(root.get('[data-timeline-window]').text()).toContain(formatClockTime('2027-01-01T09:55:30Z', 'en'));
        expect(root.get('[data-timeline-window]').text()).toContain(formatClockTime('2027-01-01T09:57:30Z', 'en'));
        // late.example at 09:01 UTC is outside the focus window.
        expect(root.find('[data-timeline-event="20"]').exists()).toBe(false);
        expect(root.get('[data-timeline-hidden-count]').text()).toContain('1 entries outside the focus window are hidden.');

        await root.get('[data-timeline-before]').setValue('60');
        await root.get('[data-timeline-after]').setValue('30');
        await nextTick();
        expect(root.get('[data-timeline-window]').text()).toContain(formatClockTime('2027-01-01T09:55:00Z', 'en'));
        expect(root.get('[data-timeline-window]').text()).toContain(formatClockTime('2027-01-01T09:56:30Z', 'en'));

        // Full run shows the late operation.
        await root.get('[data-timeline-full]').setValue(true);
        await nextTick();
        expect(root.find('[data-timeline-event="20"]').exists()).toBe(true);
        expect(root.find('[data-timeline-window]').exists()).toBe(false);
    });
});

describe('DeviceAnalysisWorkspace markers and context', () => {
    it('marks playback start, focuses the new marker and keeps marker context in URL and sessionStorage', async () => {
        const harness = mountWorkspace();
        await flush(40);
        const root = wrapper!;

        await root.get('[data-marker-playback]').trigger('click');
        await flush(40);
        const post = harness.mock.find('POST', '/api/adminconsole/diagnostic-tools/runs/' + ANALYSIS_RUN_ID + '/markers');
        expect(post).toHaveLength(1);
        expect(post[0].body).toEqual({});

        const rows = root.findAll('[data-marker-id]');
        expect(rows.length).toBe(2);
        const newRow = root.get('[data-marker-id="mk-2"]');
        expect(newRow.text()).toContain('Playback start');
        expect(newRow.classes()).toContain('is-focus');
        expect(root.get('[data-analysis-notice]').text()).toBe('Playback marker added.');

        // Focus window moved around the new marker at 09:58:00 UTC.
        expect(root.get('[data-timeline-focus-marker]').text()).toContain(formatClockTime('2027-01-01T09:58:00Z', 'en'));
        expect(root.get('[data-timeline-window]').text()).toContain(formatClockTime('2027-01-01T09:57:30Z', 'en'));
        expect(root.get('[data-timeline-window]').text()).toContain(formatClockTime('2027-01-01T09:59:30Z', 'en'));

        // Reference context is persisted in the device-analysis scope (URL + sessionStorage).
        const stored = JSON.parse(sessionStorage.getItem(analysisContextSessionKey('device-analysis')) || '{}');
        expect(stored.context.marker.at).toBe('2027-01-01T09:56:00Z');
        const hashQuery = new URLSearchParams(window.location.hash.split('?')[1] || '');
        expect(hashQuery.get('markerAt')).toBe('2027-01-01T09:56:00Z');
        expect(hashQuery.get('runId')).toBe(ANALYSIS_RUN_ID);
        expect(hashQuery.get('view')).toBe('device-analysis');
    });

    it('renames, changes reference, focuses and removes markers retroactively', async () => {
        const harness = mountWorkspace();
        await flush(40);
        const root = wrapper!;

        // Retroactive add via time input.
        const localInput = '2027-01-01T09:55:30';
        const expectedMarkerIso = new Date(localInput).toISOString();
        await root.get('[data-marker-at-input]').setValue(localInput);
        await root.get('[data-marker-label-input]').setValue('Start of playback');
        await root.get('[data-marker-add-form]').trigger('submit');
        await flush(40);
        const addPost = harness.mock.find('POST', '/api/adminconsole/diagnostic-tools/runs/' + ANALYSIS_RUN_ID + '/markers');
        expect(addPost).toHaveLength(1);
        expect((addPost[0].body as Record<string, unknown>).label).toBe('Start of playback');
        expect(typeof (addPost[0].body as Record<string, unknown>).at).toBe('string');
        expect(root.get('[data-marker-id="mk-2"]').text()).toContain('Start of playback');

        // Rename marker mk-2.
        const row = root.get('[data-marker-id="mk-2"]');
        await row.get('[data-marker-rename="mk-2"]').trigger('click');
        await root.get('[data-marker-rename-input="mk-2"]').setValue('Renamed marker');
        await root.get('[data-marker-rename-save="mk-2"]').trigger('click');
        await flush(30);
        expect(root.get('[data-marker-label="mk-2"]').text()).toBe('Renamed marker');

        // Set reference to mk-2.
        await root.get('[data-marker-set-reference="mk-2"]').trigger('click');
        await flush(40);
        const refCall = harness.mock.find('POST', '/api/adminconsole/diagnostic-tools/runs/' + ANALYSIS_RUN_ID + '/markers/mk-2/reference');
        expect(refCall).toHaveLength(1);
        expect(root.get('[data-marker-id="mk-2"]').attributes('data-marker-reference')).toBe('true');
        expect(root.get('[data-marker-id="mk-1"]').attributes('data-marker-reference')).toBe('false');
        const stored = JSON.parse(sessionStorage.getItem(analysisContextSessionKey('device-analysis')) || '{}');
        expect(stored.context.marker.at).toBe(expectedMarkerIso);
        expect(stored.context.marker.label).toBe('Renamed marker');

        // Focus mk-1 then remove it.
        await root.get('[data-marker-focus="mk-1"]').trigger('click');
        expect(root.get('[data-timeline-focus-marker]').text()).toContain('Wiedergabestart');
        await root.get('[data-marker-remove="mk-1"]').trigger('click');
        await flush(40);
        expect(harness.mock.find('DELETE', '/api/adminconsole/diagnostic-tools/runs/' + ANALYSIS_RUN_ID + '/markers/mk-1')).toHaveLength(1);
        expect(root.find('[data-marker-id="mk-1"]').exists()).toBe(false);
        expect(root.get('[data-marker-id="mk-2"]').attributes('data-marker-reference')).toBe('true');
    });
});

describe('DeviceAnalysisWorkspace download, delete and run actions', () => {
    it('downloads JSON through the authenticated blob helper bounded to headers and no raw API anchor', async () => {
        const harness = mountWorkspace();
        await flush(40);
        const root = wrapper!;

        await root.get('[data-analysis-download]').trigger('click');
        await flush(40);
        const get = harness.mock.find('GET', '/api/adminconsole/diagnostic-tools/runs/' + ANALYSIS_RUN_ID + '/download');
        expect(get).toHaveLength(1);
        expect(get[0].headers.get('Authorization')).toBe('Bearer admin-jwt');
        expect(get[0].url).not.toContain('admin-jwt');
        expect(harness.state.triggerDownload).toHaveBeenCalledTimes(1);
        const call = harness.state.triggerDownload.mock.calls[0];
        expect(String(call[1])).toContain('application/json');
        expect(call[2]).toBe('device-analysis-' + ANALYSIS_RUN_ID + '.json');
        expect(root.get('[data-analysis-notice]').text()).toContain('Download started');
        expect(root.find('a[href*="/api/adminconsole/diagnostic-tools/runs/"]').exists()).toBe(false);
    });

    it('deletes a finished analysis after confirmation and handles 400/409/404 errors', async () => {
        const finished = timelineFixture({
            state: 'COMPLETED',
            finishedAt: '2027-01-01T10:00:00Z',
            summary: summaryFixture({ state: 'COMPLETED' })
        });
        const harness = mountWorkspace({ timeline: finished });
        await flush(40);
        const root = wrapper!;

        await root.get('[data-analysis-delete]').trigger('click');
        await nextTick();
        const dialog = root.get('[data-analysis-delete-dialog]');
        expect(dialog.attributes('role')).toBe('dialog');
        expect(dialog.attributes('aria-modal')).toBe('true');
        expect(document.activeElement).toBe(dialog.get('[data-analysis-delete-cancel]').element);
        await dialog.get('[data-analysis-delete-confirm]').trigger('click');
        await flush(30);
        expect(harness.mock.find('DELETE', '/api/adminconsole/diagnostic-tools/runs/' + ANALYSIS_RUN_ID)).toHaveLength(1);
        expect(root.emitted('deleted')).toEqual([[ANALYSIS_RUN_ID]]);
    });

    it('shows clear delete errors for 400 invalidTool, 409 invalidState and 404 notFound', async () => {
        const cases: Array<{ status: number; body: unknown; expected: string }> = [
            { status: 400, body: { error: 'adminconsole.diagnostics.error.invalidTool' }, expected: 'Only device analyses can be deleted here' },
            { status: 409, body: { error: 'adminconsole.diagnostics.error.invalidState' }, expected: 'cannot be deleted in its current state' },
            { status: 404, body: { error: 'adminconsole.diagnostics.error.notFound' }, expected: 'does not exist or has already expired' }
        ];
        for (const testCase of cases) {
            wrapper?.unmount();
            wrapper = undefined;
            const finished = timelineFixture({
                state: 'COMPLETED',
                finishedAt: '2027-01-01T10:00:00Z',
                summary: summaryFixture({ state: 'COMPLETED' })
            });
            mountWorkspace({
                timeline: finished,
                deleteError: { status: testCase.status, body: testCase.body }
            });
            await flush(40);
            const mountedRoot = wrapper!;
            await mountedRoot.get('[data-analysis-delete]').trigger('click');
            await nextTick();
            await mountedRoot.get('[data-analysis-delete-confirm]').trigger('click');
            await flush(30);
            expect(mountedRoot.get('[data-analysis-delete-error]').text(), 'status ' + testCase.status).toContain(testCase.expected);
            expect(mountedRoot.find('[data-analysis-delete-dialog]').exists()).toBe(true);
            expect(mountedRoot.emitted('deleted')).toBeUndefined();
        }
    });

    it('ends and cancels active runs via service and updates state on refresh', async () => {
        let state = 'RUNNING';
        const harness = mountWorkspace({
            timeline: () => timelineFixture({
                state,
                finishedAt: state === 'RUNNING' ? null : '2027-01-01T09:59:00Z',
                summary: summaryFixture({ state })
            })
        });
        await flush(40);
        const root = wrapper!;

        await root.get('[data-analysis-end]').trigger('click');
        await flush(30);
        expect(harness.mock.find('POST', '/api/adminconsole/diagnostic-tools/runs/' + ANALYSIS_RUN_ID + '/end')).toHaveLength(1);
        expect(root.emitted('changed')).toBeTruthy();

        state = 'CANCELLED';
        await root.get('[data-analysis-cancel]').trigger('click');
        await flush(30);
        expect(harness.mock.find('POST', '/api/adminconsole/diagnostic-tools/runs/' + ANALYSIS_RUN_ID + '/cancel')).toHaveLength(1);
    });

    it('refreshes active timelines on a 2s interval without overlapping requests and stops when terminal', async () => {
        let releaseSlow: (() => void) | null = null;
        let calls = 0;
        setLocation('/settings/#!/doctor?view=device-analysis&runId=' + ANALYSIS_RUN_ID + '&deviceId=device:1');
        const harness = createAnalysisHarness({ timeline: () => timelineFixture() });
        const baseFetch = harness.mock.fetchFn.getMockImplementation()!;
        harness.mock.fetchFn.mockImplementation(async (input: any, init?: any) => {
            const url = typeof input === 'string' ? input : input.url;
            if (url.includes('/timeline') && (init?.method || 'GET').toUpperCase() === 'GET') {
                calls += 1;
                if (calls === 2) {
                    await new Promise<void>((resolve) => {
                        releaseSlow = resolve;
                    });
                }
            }
            return baseFetch(input, init);
        });
        wrapper = mount(DeviceAnalysisWorkspace, {
            props: { runId: ANALYSIS_RUN_ID, devices: ANALYSIS_DEVICES, deviceId: 'device:1' },
            global: { provide: { [settingsContextKey]: harness.ctx } },
            attachTo: document.body
        });
        await flush(40);
        expect(calls).toBe(1);

        await vi.advanceTimersByTimeAsync(2000);
        await flush(10);
        expect(calls).toBe(2);
        // Second tick while the first request is still in flight is skipped.
        await vi.advanceTimersByTimeAsync(2000);
        await flush(10);
        expect(calls).toBe(2);
        releaseSlow!();
        await flush(40);
        await vi.advanceTimersByTimeAsync(2000);
        await flush(20);
        expect(calls).toBe(3);
    });

    it('discards a stale in-flight timeline response after a marker mutation and replays the queued refresh', async () => {
        setLocation('/settings/#!/doctor?view=device-analysis&runId=' + ANALYSIS_RUN_ID + '&deviceId=device:1');
        const emptySummary = summaryFixture({
            markers: [],
            referenceMarkerId: null,
            referenceMarker: null,
            firstErrorAfterMarker: null,
            firstBlockAfterMarker: null,
            firstIssueAfterMarker: null
        });
        const harness = createAnalysisHarness({
            timeline: () => timelineFixture({
                markers: [],
                referenceMarkerId: null,
                summary: emptySummary
            }),
            markers: () => []
        });
        let timelineCalls = 0;
        const gates = new Map<number, () => void>();
        const baseFetch = harness.mock.fetchFn.getMockImplementation()!;
        harness.mock.fetchFn.mockImplementation(async (input: any, init?: any) => {
            const url = typeof input === 'string' ? input : input.url;
            if ((init?.method || 'GET').toUpperCase() === 'GET' && url.includes('/timeline')) {
                timelineCalls += 1;
                const call = timelineCalls;
                // Snapshot the response body at request time (stale for calls 2/3).
                const response = await baseFetch(input, init);
                if (call === 2 || call === 3) {
                    await new Promise<void>((resolve) => {
                        gates.set(call, resolve);
                    });
                }
                return response;
            }
            return baseFetch(input, init);
        });
        wrapper = mount(DeviceAnalysisWorkspace, {
            props: { runId: ANALYSIS_RUN_ID, devices: ANALYSIS_DEVICES, deviceId: 'device:1' },
            global: { provide: { [settingsContextKey]: harness.ctx } },
            attachTo: document.body
        });
        await flush(40);
        expect(timelineCalls).toBe(1);
        expect(wrapper.find('[data-marker-id]').exists()).toBe(false);

        // Poll #2 starts with the old marker state and stays in flight.
        await vi.advanceTimersByTimeAsync(2000);
        await flush(15);
        expect(timelineCalls).toBe(2);
        expect(gates.has(2)).toBe(true);

        // Mutation completes while the stale poll is still pending: new marker + focus applied locally.
        await wrapper.get('[data-marker-playback]').trigger('click');
        await flush(40);
        const root = wrapper;
        expect(root.find('[data-marker-id="mk-1"]').exists()).toBe(true);
        expect(root.get('[data-timeline-focus-marker]').text()).toContain('Playback start');
        expect(timelineCalls).toBe(2);

        // Stale response resolves: it must be discarded and the queued refresh replayed (call #3).
        gates.get(2)!();
        await flush(40);
        expect(timelineCalls).toBe(3);
        expect(gates.has(3)).toBe(true);
        expect(root.find('[data-marker-id="mk-1"]').exists()).toBe(true);
        expect(root.get('[data-timeline-focus-marker]').text()).toContain('Playback start');

        // Fresh replayed response resolves with the new marker; focus and marker list remain intact.
        gates.get(3)!();
        await flush(40);
        expect(root.find('[data-marker-id="mk-1"]').exists()).toBe(true);
        expect(root.findAll('[data-marker-id]').length).toBe(1);
        expect(root.get('[data-timeline-focus-marker]').text()).toContain('Playback start');
        expect(root.find('[data-analysis-timeline]').exists()).toBe(true);
    });

    it('replays a retained-run manual refresh queued behind an in-flight GET after a retroactive marker mutation', async () => {
        setLocation('/settings/#!/doctor?view=device-analysis&runId=' + ANALYSIS_RUN_ID + '&deviceId=device:1');
        const finishedSummary = summaryFixture({
            state: 'COMPLETED',
            markers: [],
            referenceMarkerId: null,
            referenceMarker: null,
            firstErrorAfterMarker: null,
            firstBlockAfterMarker: null,
            firstIssueAfterMarker: null
        });
        const harness = createAnalysisHarness({
            timeline: () => timelineFixture({
                state: 'COMPLETED',
                finishedAt: '2027-01-01T10:00:00Z',
                markers: [],
                referenceMarkerId: null,
                summary: finishedSummary
            }),
            markers: () => []
        });
        let timelineCalls = 0;
        const gates = new Map<number, () => void>();
        const baseFetch = harness.mock.fetchFn.getMockImplementation()!;
        harness.mock.fetchFn.mockImplementation(async (input: any, init?: any) => {
            const url = typeof input === 'string' ? input : input.url;
            if ((init?.method || 'GET').toUpperCase() === 'GET' && url.includes('/timeline')) {
                timelineCalls += 1;
                const call = timelineCalls;
                const response = await baseFetch(input, init);
                if (call === 2 || call === 3) {
                    await new Promise<void>((resolve) => {
                        gates.set(call, resolve);
                    });
                }
                return response;
            }
            return baseFetch(input, init);
        });
        wrapper = mount(DeviceAnalysisWorkspace, {
            props: { runId: ANALYSIS_RUN_ID, devices: ANALYSIS_DEVICES, deviceId: 'device:1' },
            global: { provide: { [settingsContextKey]: harness.ctx } },
            attachTo: document.body
        });
        await flush(40);
        expect(timelineCalls).toBe(1);
        expect((wrapper.get('[data-marker-playback]').element as HTMLButtonElement).disabled).toBe(true);

        // Manual refresh on the retained run starts with the old (empty) marker state.
        await wrapper.get('[data-analysis-refresh]').trigger('click');
        await flush(15);
        expect(timelineCalls).toBe(2);
        expect(gates.has(2)).toBe(true);

        // Retroactive marker mutation while the refresh is in flight.
        await wrapper.get('[data-marker-at-input]').setValue('2027-01-01T09:59:00');
        await wrapper.get('[data-marker-label-input]').setValue('Retained marker');
        await wrapper.get('[data-marker-add-form]').trigger('submit');
        await flush(40);
        const root = wrapper;
        expect(root.find('[data-marker-id="mk-1"]').exists()).toBe(true);
        expect(root.get('[data-marker-id="mk-1"]').text()).toContain('Retained marker');
        expect(root.get('[data-timeline-focus-marker]').text()).toContain('Retained marker');
        expect(timelineCalls).toBe(2);

        gates.get(2)!();
        await flush(40);
        expect(timelineCalls).toBe(3);
        expect(gates.has(3)).toBe(true);
        // Stale empty-marker response did not hide the new marker or reset focus.
        expect(root.find('[data-marker-id="mk-1"]').exists()).toBe(true);
        expect(root.get('[data-timeline-focus-marker]').text()).toContain('Retained marker');
        gates.get(3)!();
        await flush(40);
        expect(root.findAll('[data-marker-id]').length).toBe(1);
        expect(root.get('[data-marker-id="mk-1"]').attributes('data-marker-reference')).toBe('true');
        expect(root.get('[data-timeline-focus-marker]').text()).toContain('Retained marker');
        expect(root.get('[data-analysis-notice]').text()).toContain('Playback marker added');
    });

    it('emits inactive on 403 developer mode errors', async () => {
        const harness = createAnalysisHarness({ timeline: timelineFixture() });
        harness.mock.fetchFn.mockImplementation(async () => ({
            ok: false,
            status: 403,
            statusText: 'Forbidden',
            headers: new Headers(),
            text: async () => JSON.stringify({ error: 'adminconsole.developer.error.inactive' }),
            json: async () => ({ error: 'adminconsole.developer.error.inactive' })
        } as unknown as Response));
        setLocation('/settings/#!/doctor?view=device-analysis&runId=' + ANALYSIS_RUN_ID);
        wrapper = mount(DeviceAnalysisWorkspace, {
            props: { runId: ANALYSIS_RUN_ID, devices: ANALYSIS_DEVICES, deviceId: 'device:1' },
            global: { provide: { [settingsContextKey]: harness.ctx } },
            attachTo: document.body
        });
        await flush(40);
        expect(wrapper.emitted('inactive')).toBeTruthy();
    });
});

describe('DeviceAnalysisWorkspace preparing phase (PENDING)', () => {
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

    it('shows preparing state, countdown, end/cancel and honest placeholders, then transitions to RUNNING via poll', async () => {
        let current = pendingTimeline();
        const harness = mountWorkspace({ timeline: () => current });
        await flush(40);
        const root = wrapper!;

        expect(root.get('[data-analysis-state]').text()).toBe('Preparing');
        expect(root.get('[data-analysis-preparing]').attributes('role')).toBe('note');
        expect(root.get('[data-analysis-preparing]').text()).toContain('Preparing capture');
        expect(root.get('[data-analysis-preparing]').text()).toContain('Preparing counts against the requested duration');
        // System time 09:58:00, endsAt 10:05:00 -> honest remaining time from endsAt (not per-run error).
        expect(root.get('[data-analysis-countdown]').text()).toBe('Remaining 07:00');
        expect(root.get('[data-analysis-ends-at]').text()).toContain('Ends at ' + formatDiagnosticTime('2027-01-01T10:05:00Z', 'en'));
        expect(root.get('[data-analysis-progress]').text()).toContain('Buffered while preparing: 2 events, 1 dropped');
        expect(root.find('[data-analysis-end]').exists()).toBe(true);
        expect(root.find('[data-analysis-cancel]').exists()).toBe(true);
        expect(root.find('[data-analysis-load-error]').exists()).toBe(false);
        expect(root.find('[data-analysis-no-measurement]').exists()).toBe(false);
        expect(root.find('[data-summary-no-measurement]').exists()).toBe(false);
        expect(root.get('[data-summary-preparing]').attributes('role')).toBe('note');
        expect(root.get('[data-summary-preparing]').text()).toContain('summary is populated once the run is running');
        expect(root.get('[data-timeline-empty]').text()).toContain('Capture is being prepared');
        expect(root.find('[data-missing-sources]').exists()).toBe(false);
        expect(root.find('[data-timeline-dropped]').exists()).toBe(false);
        // Backend reports summary.dropped == preRollDropped while PENDING (1 here):
        // suppress the top-level "event limit reached" banner and announce only via the single live region.
        expect(root.find('[data-analysis-dropped-banner]').exists()).toBe(false);
        expect(root.text()).not.toContain('event limit was reached');
        const liveRegions = root.findAll('[role="status"]');
        expect(liveRegions).toHaveLength(1);
        expect(liveRegions[0].attributes('data-analysis-live')).toBeDefined();
        // Markers can still be added during preparing (backend anchors them at createdAt).
        expect(root.find('[data-marker-playback]').exists()).toBe(true);
        expect(root.get('[data-analysis-live]').text()).toContain('Device analysis is being prepared');
        expect(root.text()).not.toContain('ADMINCONSOLE.');
        const timelineCalls = () => harness.mock.find('GET', '/api/adminconsole/diagnostic-tools/runs/' + ANALYSIS_RUN_ID + '/timeline').length;
        expect(timelineCalls()).toBe(1);

        // Countdown ticks down honestly while PENDING.
        await vi.advanceTimersByTimeAsync(1000);
        await flush(10);
        expect(root.get('[data-analysis-countdown]').text()).toBe('Remaining 06:59');

        // Backend transitions to RUNNING between polls.
        current = timelineFixture({
            state: 'RUNNING',
            startedAt: '2027-01-01T09:58:05Z'
        });
        await vi.advanceTimersByTimeAsync(1000);
        await flush(50);
        expect(timelineCalls()).toBeGreaterThanOrEqual(2);
        expect(root.get('[data-analysis-state]').text()).toBe('Running');
        expect(root.find('[data-analysis-preparing]').exists()).toBe(false);
        expect(root.find('[data-summary-preparing]').exists()).toBe(false);
        expect(root.find('[data-timeline-list]').exists()).toBe(true);
        expect(root.find('[data-summary-stage-table]').exists()).toBe(true);
        expect(root.get('[data-analysis-dropped-banner]').text()).toContain('2 events were dropped');
        expect(root.get('[data-analysis-live]').text()).toContain('Preparing finished');
        expect(root.find('[data-analysis-load-error]').exists()).toBe(false);
    });

    it('ends a PENDING run via /end and shows the honest empty completed result', async () => {
        const pending = pendingTimeline();
        const harness = mountWorkspace({ timeline: pending });
        await flush(40);
        const root = wrapper!;
        expect(root.get('[data-analysis-state]').text()).toBe('Preparing');
        expect(root.find('[data-analysis-end]').exists()).toBe(true);

        await root.get('[data-analysis-end]').trigger('click');
        await flush(60);
        expect(harness.mock.find('POST', '/api/adminconsole/diagnostic-tools/runs/' + ANALYSIS_RUN_ID + '/end')).toHaveLength(1);
        expect(root.get('[data-analysis-state]').text()).toBe('Completed');
        expect(root.find('[data-analysis-preparing]').exists()).toBe(false);
        expect(root.find('[data-analysis-end]').exists()).toBe(false);
        expect(root.find('[data-analysis-cancel]').exists()).toBe(false);
        expect(root.get('[data-analysis-terminal-banner]').text()).toContain('ended before capture started');
        expect(root.get('[data-analysis-terminal-banner]').text()).toContain('No events were recorded');
        expect(root.get('[data-analysis-no-measurement]').text()).toBe('No measurement in the period');
        expect(root.get('[data-summary-event-count]').text()).toBe('0');
        expect(root.find('[data-analysis-finished]').exists()).toBe(true);
        expect(root.find('[data-analysis-action-error]').exists()).toBe(false);
        expect(root.text()).not.toContain('ADMINCONSOLE.');
    });

    it('cancels a PENDING run via /cancel and keeps the cancelled state visible', async () => {
        const pending = pendingTimeline();
        const harness = mountWorkspace({ timeline: pending });
        await flush(40);
        const root = wrapper!;

        await root.get('[data-analysis-cancel]').trigger('click');
        await flush(60);
        expect(harness.mock.find('POST', '/api/adminconsole/diagnostic-tools/runs/' + ANALYSIS_RUN_ID + '/cancel')).toHaveLength(1);
        expect(root.get('[data-analysis-state]').text()).toBe('Cancelled');
        expect(root.find('[data-analysis-preparing]').exists()).toBe(false);
        expect(root.get('[data-analysis-terminal-banner]').text()).toContain('cancelled');
        expect(root.find('[data-analysis-end]').exists()).toBe(false);
        expect(root.find('[data-analysis-action-error]').exists()).toBe(false);
    });

    it('shows a generic unsupported note without the stale preparing-phase reason when preRollSupported is false', async () => {
        const summary = summaryFixture({
            preRollSupported: false,
            preRollReason: 'sync_start_no_preparing_phase',
            preRollEventCount: 0,
            preRollDropped: 0
        });
        mountWorkspace({ timeline: timelineFixture({ summary }) });
        await flush(40);
        const root = wrapper!;
        expect(root.get('[data-summary-preroll]').attributes('data-summary-preroll')).toBe('unsupported');
        expect(root.get('[data-summary-preroll]').text()).toBe('Pre-roll capture is not supported for this run.');
        expect(root.get('[data-summary-preroll]').text()).not.toContain('synchronous without a preparing phase');
        expect(root.get('[data-summary-preroll]').text()).not.toContain('sync_start_no_preparing_phase');
        expect(root.text()).not.toContain('ADMINCONSOLE.');
    });

    it('treats a missing preRollSupported summary flag as supported', async () => {
        const summary = summaryFixture({ preRollEventCount: 1, preRollDropped: 1 });
        delete (summary as Record<string, any>).preRollSupported;
        mountWorkspace({ timeline: timelineFixture({ summary }) });
        await flush(40);
        const root = wrapper!;
        const note = root.get('[data-summary-preroll]');
        expect(note.attributes('data-summary-preroll')).toBe('supported');
        expect(note.text()).toContain('Pre-roll buffer');
        expect(note.text()).toContain('merged events captured while preparing: 1');
        expect(note.text()).toContain('dropped pre-roll events: 1');
        expect(note.text()).not.toContain('1 pre-roll events');
        expect(note.text()).not.toContain('1 events');
    });
});
