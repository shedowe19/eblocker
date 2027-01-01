import { afterEach, describe, expect, it, vi } from 'vitest';
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils';
import { nextTick } from 'vue';
import { ApiError } from '../shared/api/http';
import DecisionBreakdownPanel from '../settings/components/pf/DecisionBreakdownPanel.vue';
import {
    DECISION_MAX_TARGET_LENGTH,
    buildDecisionQueryString,
    decisionErrorKey,
    normalizeDecisionResponse,
    normalizeDecisionTargetInput,
    normalizeDecisionLayer,
    normalizeDecisionValue,
    normalizeDecisionView
} from '../settings/services/firewallDecisions';
import { StatisticsService, isStatisticsAborted } from '../settings/services/statistics';
import { DeviceRecorderService } from '../settings/services/devices';
import { AdminApiClient } from '../settings/services/AdminApi';
import { formatStatisticsTimestamp } from '../settings/services/statisticsFormat';
import enSettings from '../../src/locale/lang-settings-en.json';
import deSettings from '../../src/locale/lang-settings-de.json';
import { createMockFetch } from './helpers';
import {
    decisionItem,
    decisionResponse,
    DECISION_START
} from './decision-test-helpers';
import { makeStatisticsTestContext, provideSettings } from './statistics-test-helpers';

let wrapper: VueWrapper | undefined;
afterEach(() => {
    wrapper?.unmount();
    wrapper = undefined;
    if (typeof document !== 'undefined') {
        document.body.innerHTML = '';
    }
});

function mountPanel(options: {
    loader?: (params: any, signal?: AbortSignal) => Promise<any>;
    props?: Record<string, any>;
    language?: 'en' | 'de';
    slots?: Record<string, any>;
} = {}) {
    const testCtx = makeStatisticsTestContext({ language: options.language || 'en' });
    const loader = options.loader || vi.fn(async () => decisionResponse());
    wrapper = mount(DecisionBreakdownPanel, {
        props: {
            range: { preset: '1h' },
            loader,
            ...(options.props || {})
        },
        slots: options.slots,
        global: provideSettings(testCtx.ctx)
    });
    return { wrapper, loader, ...testCtx };
}

function text(w: { text(): string }): string {
    return w.text().replace(/\s+/g, ' ').trim();
}

describe('firewall decision client service', () => {
    it('builds strict allowlisted queries for statistics and device endpoints', async () => {
        const mock = createMockFetch({}, async (request: any) => {
            const url = new URL(request.url, 'http://localhost');
            if (url.pathname === '/api/adminconsole/developer/statistics/firewall/decisions'
                || url.pathname === '/api/adminconsole/device-recorder/device%3A1/decisions') {
                return { body: decisionResponse() };
            }
            return { status: 404, body: { error: 'not found' } };
        });
        const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
        const logger = { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
        const statistics = new StatisticsService(api, logger as any);
        const recorder = new DeviceRecorderService(api, logger as any);

        const stats = await statistics.getFirewallDecisions({
            range: { preset: '1h' },
            deviceId: 'device:1',
            view: 'all',
            target: ' Mix.Example ',
            layer: 'PATTERN',
            decision: 'blocked',
            cursor: 'cursor-1',
            limit: 25
        });
        expect(stats.data.items).toHaveLength(3);
        expect(stats.data.coverage.decisionStart).toBe(DECISION_START);
        const statsUrl = new URL(mock.requests[0].url, 'http://localhost');
        expect(statsUrl.pathname).toBe('/api/adminconsole/developer/statistics/firewall/decisions');
        expect(Array.from(statsUrl.searchParams.keys()).sort()).toEqual([
            'cursor', 'decision', 'deviceId', 'layer', 'limit', 'preset', 'target', 'view'
        ]);
        expect(statsUrl.searchParams.get('preset')).toBe('1h');
        expect(statsUrl.searchParams.get('deviceId')).toBe('device:1');
        expect(statsUrl.searchParams.get('view')).toBe('all');
        expect(statsUrl.searchParams.get('target')).toBe('mix.example');
        expect(statsUrl.searchParams.get('layer')).toBe('PATTERN');
        expect(statsUrl.searchParams.get('decision')).toBe('blocked');
        expect(statsUrl.searchParams.get('cursor')).toBe('cursor-1');
        expect(statsUrl.searchParams.get('limit')).toBe('25');
        expect(statsUrl.searchParams.has('compare')).toBe(false);
        expect(statsUrl.searchParams.has('unit')).toBe(false);

        await statistics.getFirewallDecisions({
            range: { preset: '1h' }, view: 'all'
        });
        expect(mock.requests).toHaveLength(2);

        await recorder.getDecisions('device:1', {
            range: { from: '2030-01-01T09:00:00Z', to: '2030-01-01T10:00:00Z' },
            view: 'partial',
            target: 'a.example'
        });
        const deviceUrl = new URL(mock.requests[2].url, 'http://localhost');
        expect(deviceUrl.pathname).toBe('/api/adminconsole/device-recorder/device%3A1/decisions');
        expect(Array.from(deviceUrl.searchParams.keys()).sort()).toEqual([
            'from', 'target', 'to', 'view'
        ]);
        expect(deviceUrl.searchParams.has('deviceId')).toBe(false);
        expect(deviceUrl.searchParams.get('view')).toBe('partial');
    });

    it('normalizes responses strictly and rejects malformed payloads', async () => {
        const normalized = normalizeDecisionResponse({
            context: { from: '2030-01-01T09:00:00Z', extra: 'ignored' },
            coverage: {
                decisionStart: DECISION_START,
                recordingEnabled: true,
                dropped: 2,
                sources: [{ id: 'pf.decisions', status: 'partial', reason: 'dropped_events', extra: true }],
                layers: [{ layer: 'tls', status: 'missing', reason: 'not_instrumented', events: 0 }]
            },
            summary: { attempts: '4', allowed: 1, blocked: 3, partialTargets: 1, scanTruncated: true },
            items: [
                decisionItem({ partialReasons: ['mixedTime', 'unknownReason'], targetClass: 'partiallyBlocked' }),
                { id: '', target: 'broken.example' },
                'not-an-item'
            ],
            page: { hasMore: true, nextCursor: 'next', scanned: 10, limit: 50 }
        });
        expect(normalized.context.from).toBe('2030-01-01T09:00:00Z');
        expect(normalized.context.to).toBeNull();
        expect(normalized.coverage.dropped).toBe(2);
        expect(normalized.coverage.truncated).toBe(false);
        expect(normalized.coverage.sources).toEqual([
            { id: 'pf.decisions', status: 'partial', reason: 'dropped_events', captureStart: null }
        ]);
        expect(normalized.coverage.layers).toEqual([
            { layer: 'TLS', status: 'missing', reason: 'not_instrumented', events: 0 }
        ]);
        expect(normalized.summary.attempts).toBe(4);
        expect(normalized.summary.scanTruncated).toBe(true);
        expect(normalized.summary.targets).toBeNull();
        expect(normalized.items).toHaveLength(1);
        expect(normalized.items[0].partialReasons).toEqual(['mixedTime']);
        expect(normalized.items[0].layer).toBe('PATTERN');
        expect(normalized.page).toEqual({ limit: 50, hasMore: true, nextCursor: 'next', scanned: 10 });
        expect(() => normalizeDecisionResponse({})).toThrow('Invalid decision response');
        expect(() => normalizeDecisionResponse(null)).toThrow('Invalid decision response');
    });

    it('validates query helpers and maps error states for both endpoints', () => {
        expect(normalizeDecisionTargetInput(' Mix.Example ')).toEqual({ value: 'mix.example', errorKey: null });
        expect(normalizeDecisionTargetInput('')).toEqual({ value: '', errorKey: null });
        expect(normalizeDecisionTargetInput('a.example/path').errorKey).toBe('ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.TARGET_INVALID');
        expect(normalizeDecisionTargetInput('a.example?x=1').errorKey).toBe('ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.TARGET_INVALID');
        expect(normalizeDecisionTargetInput('user@a.example').errorKey).toBe('ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.TARGET_INVALID');
        expect(normalizeDecisionTargetInput('a.example ').errorKey).toBeNull();
        expect(normalizeDecisionTargetInput('a b.example').errorKey).toBe('ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.TARGET_INVALID');
        expect(normalizeDecisionTargetInput('a'.repeat(DECISION_MAX_TARGET_LENGTH + 1)).errorKey)
            .toBe('ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.TARGET_TOO_LONG');
        expect(normalizeDecisionView('partial')).toBe('partial');
        expect(normalizeDecisionView('bogus')).toBeUndefined();
        expect(normalizeDecisionLayer('pattern')).toBe('PATTERN');
        expect(normalizeDecisionLayer('bogus')).toBeUndefined();
        expect(normalizeDecisionValue('Blocked')).toBe('blocked');
        expect(normalizeDecisionValue('failed')).toBeUndefined();
        const query = buildDecisionQueryString({
            range: { from: '2030-01-01T09:00:00Z', to: '2030-01-01T10:00:00Z' },
            view: 'allowed',
            layer: 'TLS',
            decision: 'allowed',
            target: '',
            limit: 999
        }, { includeDeviceId: true });
        const params = new URLSearchParams(query);
        expect(params.get('from')).toBe('2030-01-01T09:00:00Z');
        expect(params.get('to')).toBe('2030-01-01T10:00:00Z');
        expect(params.get('view')).toBe('allowed');
        expect(params.get('layer')).toBe('TLS');
        expect(params.get('decision')).toBe('allowed');
        expect(params.has('limit')).toBe(false);
        expect(params.has('target')).toBe(false);

        const inactiveKey = 'ADMINCONSOLE.DEVELOPER.STATISTICS.ERROR.INACTIVE';
        const sharedPrefix = 'ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.ERROR.';
        expect(decisionErrorKey(new ApiError(403, 'Forbidden', 'adminconsole.developer.error.inactive'), 'statistics')).toBe(inactiveKey);
        expect(decisionErrorKey(new ApiError(403, 'Forbidden', 'forbidden'), 'statistics')).toBe(inactiveKey);
        expect(decisionErrorKey(new ApiError(403, 'Forbidden', 'forbidden'), 'device')).toBe(sharedPrefix + 'FORBIDDEN');
        expect(decisionErrorKey(new ApiError(404, 'Not Found', 'Device not found'), 'device')).toBe(sharedPrefix + 'NOT_FOUND');
        expect(decisionErrorKey(new ApiError(400, 'Bad Request', { error: 'adminconsole.statistics.error.invalidRequest' }), 'device'))
            .toBe(sharedPrefix + 'INVALID_REQUEST');
        expect(decisionErrorKey(new ApiError(400, 'Bad Request', { error: 'adminconsole.diagnostics.error.invalidContext' }), 'device'))
            .toBe(sharedPrefix + 'INVALID_CONTEXT');
        expect(decisionErrorKey(new ApiError(400, 'Bad Request', { error: 'adminconsole.diagnostics.error.invalidDevice' }), 'statistics'))
            .toBe(sharedPrefix + 'INVALID_DEVICE');
        expect(decisionErrorKey(new ApiError(400, 'Bad Request', { error: 'adminconsole.diagnostics.error.rangeUnavailable' }), 'statistics'))
            .toBe(sharedPrefix + 'RANGE_UNAVAILABLE');
        expect(decisionErrorKey(new ApiError(413, 'Payload Too Large', ''), 'device')).toBe(sharedPrefix + 'REQUEST_TOO_LARGE');
        expect(decisionErrorKey(new ApiError(500, 'Internal Server Error', ''), 'device')).toBe(sharedPrefix + 'SERVER');
        expect(decisionErrorKey(new ApiError(0, 'timeout', undefined), 'statistics')).toBe(sharedPrefix + 'NETWORK');
        expect(decisionErrorKey(new ApiError(418, 'Teapot', ''), 'device')).toBe(sharedPrefix + 'UNKNOWN');
        expect(isStatisticsAborted(new ApiError(0, 'aborted', undefined))).toBe(true);
    });

    it('rejects an empty response object in the statistics service', async () => {
        const mock = createMockFetch({
            'GET /api/adminconsole/developer/statistics/firewall/decisions?preset=1h&view=all': { body: {} }
        });
        const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
        const logger = { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
        const statistics = new StatisticsService(api, logger as any);
        await expect(statistics.getFirewallDecisions({ range: { preset: '1h' }, view: 'all' }))
            .rejects.toThrow('Invalid decision response');
    });
});

describe('DecisionBreakdownPanel rendering and accessibility', () => {
    it('renders time, target, device, decision, list, rule and rule state with semantic table and mobile cards', async () => {
        const mounted = mountPanel();
        await flushPromises();
        const root = mounted.wrapper.get('[data-decisions-panel="statistics"]');
        expect(root.attributes('aria-busy')).toBe('false');

        const table = root.get('table.pf-decisions-table');
        const caption = table.get('caption');
        expect(caption.text()).toContain('Decisions in the selected time window');
        expect(table.findAll('thead th[scope="col"]').map((th) => th.text())).toEqual([
            'Time', 'Target', 'Device', 'Decision', 'List', 'Rule (current state)'
        ]);
        expect(table.findAll('thead th')).toHaveLength(6);
        const rows = table.findAll('tbody tr');
        expect(rows).toHaveLength(3);

        const first = rows[0];
        expect(first.get('th[scope="row"]').text()).toContain('2030');
        expect(first.get('th[scope="row"]').text()).toContain('.412');
        expect(first.get('th[scope="row"]').attributes('title')).toBe('2030-01-01T09:43:10.412Z');
        expect(first.text()).toContain('mix.example');
        expect(first.get('.pf-decisions-layer-chip').text()).toBe('DNS');
        expect(first.text()).toContain('Living Room');
        const decisionBadge = first.get('.pf-decisions-badge');
        expect(decisionBadge.text()).toContain('Blocked');
        expect(decisionBadge.get('[aria-hidden="true"]').text()).toBe('✕');
        expect(decisionBadge.classes()).toContain('is-blocked');
        const classBadge = first.get('.pf-decisions-class-badge');
        expect(classBadge.text()).toContain('Partially blocked');
        expect(classBadge.attributes('data-target-class')).toBe('partiallyBlocked');
        expect(first.get('[data-partial-reason="mixedTime"]').text()).toContain('Mixed decisions in the window');
        expect(first.text()).toContain('Test domain list');
        expect(first.text()).toContain('Entry mix.example');
        expect(first.text()).toContain('Active (current state)');
        expect(first.find('[data-rule-state="active"]').exists()).toBe(true);

        // Partial badge is associated with the explanation paragraph; no page-level partial claim.
        const explanationId = classBadge.attributes('aria-describedby');
        expect(explanationId).toBeTruthy();
        const explanation = root.get('#' + explanationId!.replace(/:/g, '\\:'));
        expect(explanation.text()).toContain('does not mean a web page was partially loaded');
        expect(root.text()).toContain('Stage mix (DNS/ACL allowed, connection blocked) counts as blocked, not as partially blocked.');

        const second = rows[1];
        expect(second.text()).toContain('Office');
        expect(second.text()).toContain('Allowed');
        expect(second.text()).toContain('Mixed devices');
        expect(second.text()).toContain('— (no blocking rule)');
        expect(second.text()).toContain('No blocking rule triggered');
        expect(second.find('.pf-decisions-rule-state').exists()).toBe(false);

        const third = rows[2];
        expect(third.text()).toContain('stage.example');
        expect(third.get('.pf-decisions-layer-chip').text()).toBe('Pattern');
        expect(third.text()).toContain('Patterns');
        expect(third.text()).toContain('||stage.example^');
        expect(third.text()).toContain('Rule not individually verifiable (indexed list)');
        expect(third.find('[data-rule-state="not_verifiable_indexed"]').exists()).toBe(true);
        expect(third.get('[data-stage-mix]').text()).toContain('DNS/ACL allowed, connection blocked');

        // No rule-jump / central-list actions in PR2 even though jump descriptors are present.
        expect(root.findAll('button').some((button) => /Jump to rule|Take over|Zur Regel springen|In zentrale Liste/i.test(button.text()))).toBe(false);
        expect(root.findAll('thead th')).toHaveLength(6);

        // Mobile stacked cards use a definition list with labels.
        const cards = root.findAll('ul.pf-decisions-cards > li.pf-decisions-card');
        expect(cards).toHaveLength(3);
        expect(cards[0].text()).toContain('Time');
        expect(cards[0].text()).toContain('Target');
        expect(cards[0].text()).toContain('Device');
        expect(cards[0].text()).toContain('Decision');
        expect(cards[0].text()).toContain('List');
        expect(cards[0].text()).toContain('Rule (current state)');
        expect(cards[0].find('dl').exists()).toBe(true);

        // Live region announces loaded count.
        expect(root.get('[data-decisions-live]').text()).toContain('3 decisions loaded');
        expect(root.get('[data-summary="attempts"]').text()).toBe('4');
        expect(root.get('[data-decisions-coverage]').text())
            .toContain('Individual decisions recorded since ' + formatStatisticsTimestamp(DECISION_START, 'Europe/Berlin', 'en', true));
        expect(root.get('[data-decisions-source]').text()).toContain('PF decisions');
        expect(root.get('[data-decisions-source]').text()).toContain('measured');

        // Layers list explicitly shows TLS/QUIC as missing/not instrumented.
        const layers = root.get('[data-decisions-layers]');
        expect(layers.findAll('.pf-decisions-layer-item')).toHaveLength(5);
        expect(layers.get('[data-layer="TLS"]').text()).toContain('missing');
        expect(layers.get('[data-layer="TLS"]').text()).toContain('not instrumented');
        expect(layers.get('[data-layer="QUIC"]').text()).toContain('not instrumented');
        expect(layers.text()).toContain('TLS and QUIC are not instrumented');
    });

    it('hides the device column in device mode and supports an optional row-actions slot', async () => {
        const mounted = mountPanel({
            props: { mode: 'device', deviceId: 'device:1' }
        });
        await flushPromises();
        const headers = mounted.wrapper.findAll('table.pf-decisions-table thead th').map((th) => th.text());
        expect(headers).not.toContain('Device');
        expect(headers).not.toContain('Actions');
        expect(mounted.wrapper.findAll('ul.pf-decisions-cards .pf-decisions-card-item dt').map((dt) => dt.text()))
            .not.toContain('Device');

        mounted.wrapper.unmount();
        wrapper = undefined;
        const withSlot = mountPanel({
            props: { mode: 'device', deviceId: 'device:1' },
            slots: {
                'row-actions': '<template #row-actions="{ item }"><button type="button" class="slot-action">Action {{ item.target }}</button></template>'
            }
        });
        await flushPromises();
        expect(withSlot.wrapper.findAll('table.pf-decisions-table thead th').map((th) => th.text())).toContain('Actions');
        expect(withSlot.wrapper.findAll('.slot-action').length).toBeGreaterThanOrEqual(1);
        expect(withSlot.wrapper.find('.slot-action').text()).toContain('Action');
    });

    it('renders partial reasons, stage mix and honest allowed/blocked classification without recomputing counts', async () => {
        const response = decisionResponse({
            items: [
                decisionItem({
                    id: 'device:1:1', target: 'mixed.example', targetClass: 'partiallyBlocked',
                    partialReasons: ['mixedTime'], stageMix: false
                }),
                decisionItem({
                    id: 'device:1:2', target: 'stage.example', targetClass: 'blocked',
                    partialReasons: [], stageMix: true, layer: 'PATTERN', decision: 'blocked'
                }),
                decisionItem({
                    id: 'device:1:3', target: 'allow.example', targetClass: 'allowed',
                    partialReasons: [], stageMix: false, layer: 'ACL', decision: 'allowed',
                    rule: { type: 'none', ruleId: null, listId: null, listName: null, ruleDefinition: null, profileId: null, scope: null },
                    ruleState: 'no_rule', jump: { kind: 'none' }
                })
            ],
            summary: { attempts: 99, allowed: 98, blocked: 1, targets: 7, partialTargets: 1, stageMixTargets: 1, scanTruncated: false }
        });
        const mounted = mountPanel({ loader: vi.fn(async () => response) });
        await flushPromises();
        const rows = mounted.wrapper.findAll('table.pf-decisions-table tbody tr');
        expect(rows[0].get('[data-partial-reason="mixedTime"]').text())
            .toContain('Mixed decisions in the window (same device, target and layer)');
        expect(rows[1].get('[data-target-class="blocked"]').text()).toContain('Blocked');
        expect(rows[1].get('[data-target-class="blocked"]').classes()).not.toContain('is-partial');
        expect(rows[1].find('[data-partial-reason]').exists()).toBe(false);
        expect(rows[1].get('[data-stage-mix]').text()).toContain('DNS/ACL allowed, connection blocked');
        expect(rows[2].get('.pf-decisions-badge').text()).toContain('Allowed');
        expect(rows[2].get('[data-target-class="allowed"]').text()).toContain('Allowed');
        // Summary numbers come from the API unchanged (not derived from legacy counters).
        expect(mounted.wrapper.get('[data-summary="attempts"]').text()).toBe('99');
        expect(mounted.wrapper.get('[data-summary="partialTargets"]').text()).toBe('1');
        expect(mounted.wrapper.get('[data-summary="stageMixTargets"]').text()).toBe('1');
    });
});

describe('DecisionBreakdownPanel filters and pagination', () => {
    it('applies view, decision, layer and exact target filters with validation', async () => {
        const calls: any[] = [];
        const loader = vi.fn(async (params: any) => {
            calls.push(params);
            return decisionResponse();
        });
        const mounted = mountPanel({ loader });
        await flushPromises();
        expect(calls).toHaveLength(1);
        expect(calls[0]).toMatchObject({ view: 'all', range: { preset: '1h' } });
        expect(calls[0].target).toBeUndefined();
        expect(calls[0].layer).toBeUndefined();
        expect(calls[0].decision).toBeUndefined();

        await mounted.wrapper.get('[data-view="partial"]').trigger('click');
        await flushPromises();
        expect(calls[calls.length - 1].view).toBe('partial');
        expect(mounted.wrapper.get('[data-view="partial"]').attributes('aria-pressed')).toBe('true');

        await mounted.wrapper.get('[data-decisions-filter="decision"]').setValue('blocked');
        await flushPromises();
        expect(calls[calls.length - 1].decision).toBe('blocked');

        await mounted.wrapper.get('[data-decisions-filter="layer"]').setValue('PATTERN');
        await flushPromises();
        expect(calls[calls.length - 1].layer).toBe('PATTERN');

        const input = mounted.wrapper.get('[data-decisions-target-input]');
        await input.setValue(' Bad/Path ');
        await mounted.wrapper.get('form.pf-decisions-target-form').trigger('submit');
        await nextTick();
        const countBeforeInvalid = calls.length;
        expect(mounted.wrapper.find('[data-decisions-target-error]').exists()).toBe(true);
        expect(mounted.wrapper.get('[data-decisions-target-error]').text()).toContain('Enter an exact hostname');
        expect(input.attributes('aria-invalid')).toBe('true');
        expect(calls).toHaveLength(countBeforeInvalid);

        await input.setValue(' Mix.Example ');
        await mounted.wrapper.get('form.pf-decisions-target-form').trigger('submit');
        await flushPromises();
        expect(calls[calls.length - 1].target).toBe('mix.example');
        expect((input.element as HTMLInputElement).value).toBe('mix.example');
        expect(mounted.wrapper.get('[data-decisions-active-target]').text()).toContain('mix.example');
        expect(mounted.wrapper.find('[data-decisions-target-error]').exists()).toBe(false);

        // Clicking a row target applies the exact target filter.
        const otherTarget = mounted.wrapper.findAll('table.pf-decisions-table tbody tr')
            .find((row) => row.attributes('data-decision-target') === 'stage.example')!;
        await otherTarget.get('.pf-decisions-target-button').trigger('click');
        await flushPromises();
        expect(calls[calls.length - 1].target).toBe('stage.example');

        await mounted.wrapper.findAll('button').find((button) => button.text() === 'Clear target')!.trigger('click');
        await flushPromises();
        const last = calls[calls.length - 1];
        expect(last.target).toBeUndefined();
        expect(mounted.wrapper.find('[data-decisions-active-target]').exists()).toBe(false);

        await input.setValue('a'.repeat(DECISION_MAX_TARGET_LENGTH + 1));
        await mounted.wrapper.get('form.pf-decisions-target-form').trigger('submit');
        await nextTick();
        expect(mounted.wrapper.get('[data-decisions-target-error]').text()).toContain('at most 253 characters');
    });

    it('loads more pages with the server cursor, keeps focus and appends without duplicates', async () => {
        const page1 = decisionResponse({
            items: [
                decisionItem({ id: 'device:1:3', target: 'one.example' }),
                decisionItem({ id: 'device:1:2', target: 'two.example' })
            ],
            page: { limit: 2, hasMore: true, nextCursor: 'cursor-page-2', scanned: 5 }
        });
        const page2 = decisionResponse({
            items: [
                decisionItem({ id: 'device:1:2', target: 'two.example' }),
                decisionItem({ id: 'device:1:1', target: 'three.example' })
            ],
            page: { limit: 2, hasMore: false, nextCursor: null, scanned: 5 }
        });
        const calls: any[] = [];
        let resolveSecond: ((value: any) => void) | undefined;
        const loader = vi.fn(async (params: any): Promise<any> => {
            calls.push(params);
            if (calls.length === 1) {
                return page1;
            }
            if (calls.length === 2) {
                return new Promise((resolve) => { resolveSecond = resolve; });
            }
            return page2;
        });
        wrapper = mount(DecisionBreakdownPanel, {
            props: { range: { preset: '1h' }, loader: loader as any },
            global: provideSettings(makeStatisticsTestContext().ctx),
            attachTo: document.body
        });
        await flushPromises();

        const button = wrapper.get('.pf-decisions-load-more');
        expect(button.text()).toBe('Load more');
        expect(wrapper.findAll('table.pf-decisions-table tbody tr')).toHaveLength(2);
        (button.element as HTMLButtonElement).focus();
        await button.trigger('click');
        await nextTick();
        expect(calls[1].cursor).toBe('cursor-page-2');
        expect(wrapper.get('.pf-decisions-load-more').text()).toBe('Loading more...');
        expect(wrapper.get('.pf-decisions-load-more').attributes('disabled')).toBeDefined();
        resolveSecond!(page2);
        await flushPromises();
        await nextTick();
        const rows = wrapper.findAll('table.pf-decisions-table tbody tr');
        expect(rows).toHaveLength(3);
        expect(rows.map((row) => row.attributes('data-decision-target'))).toEqual(['one.example', 'two.example', 'three.example']);
        expect(wrapper.find('.pf-decisions-load-more').exists()).toBe(false);
        expect(wrapper.get('[data-decisions-live]').text()).toContain('3 decisions loaded');
        expect(document.activeElement).toBe(wrapper.get('.pf-decisions').element);
    });

    it('preserves existing rows on refresh errors and retries the failed page cursor', async () => {
        const page1 = decisionResponse({
            items: [decisionItem({ id: 'device:1:2', target: 'two.example' })],
            page: { limit: 1, hasMore: true, nextCursor: 'cursor-2', scanned: 2 }
        });
        const page2 = decisionResponse({
            items: [decisionItem({ id: 'device:1:1', target: 'one.example' })],
            page: { limit: 1, hasMore: false, nextCursor: null, scanned: 2 }
        });
        let mode: 'ok' | 'append-fail' | 'refresh-fail' = 'ok';
        const calls: any[] = [];
        const loader = vi.fn(async (params: any) => {
            calls.push(params);
            if (params.cursor && mode === 'append-fail') {
                throw new ApiError(500, 'Internal Server Error', '');
            }
            if (params.cursor) {
                return page2;
            }
            if (mode === 'refresh-fail') {
                throw new ApiError(500, 'Internal Server Error', '');
            }
            return page1;
        });
        const mounted = mountPanel({ loader });
        await flushPromises();

        mode = 'append-fail';
        await mounted.wrapper.get('.pf-decisions-load-more').trigger('click');
        await flushPromises();
        expect(mounted.wrapper.findAll('table.pf-decisions-table tbody tr')).toHaveLength(1);
        expect(mounted.wrapper.get('[data-decisions-error]').text()).toContain('server error');
        expect(mounted.wrapper.find('.pf-decisions-load-more').exists()).toBe(true);
        const callCount = calls.length;
        mode = 'ok';
        await mounted.wrapper.get('[data-decisions-error] button').trigger('click');
        await flushPromises();
        expect(calls).toHaveLength(callCount + 1);
        expect(calls[calls.length - 1].cursor).toBe('cursor-2');
        expect(mounted.wrapper.findAll('table.pf-decisions-table tbody tr')).toHaveLength(2);
        expect(mounted.wrapper.find('[data-decisions-error]').exists()).toBe(false);

        mode = 'refresh-fail';
        await mounted.wrapper.findAll('button').find((button) => button.text() === 'Refresh')!.trigger('click');
        await flushPromises();
        expect(mounted.wrapper.findAll('table.pf-decisions-table tbody tr')).toHaveLength(2);
        expect(mounted.wrapper.get('[data-decisions-error]').text()).toContain('server error');
        mode = 'ok';
        await mounted.wrapper.get('[data-decisions-error] button').trigger('click');
        await flushPromises();
        expect(mounted.wrapper.findAll('table.pf-decisions-table tbody tr')).toHaveLength(1);
        expect(mounted.wrapper.find('[data-decisions-error]').exists()).toBe(false);
    });
});

describe('DecisionBreakdownPanel states, banners and errors', () => {
    it('shows a loading skeleton with aria-live status, then an initial error with retry', async () => {
        let rejectFirst: ((error: unknown) => void) | undefined;
        let attempt = 0;
        const loader = vi.fn(async () => {
            attempt += 1;
            if (attempt === 1) {
                return new Promise((_resolve, reject) => { rejectFirst = reject; });
            }
            return decisionResponse();
        });
        const mounted = mountPanel({ loader });
        await nextTick();
        expect(mounted.wrapper.find('[data-decisions-skeleton]').exists()).toBe(true);
        expect(mounted.wrapper.get('[data-decisions-loading]').attributes('role')).toBe('status');
        expect(mounted.wrapper.get('[data-decisions-loading]').text()).toContain('Loading decisions...');
        rejectFirst!(new ApiError(500, 'Internal Server Error', ''));
        await flushPromises();
        expect(mounted.wrapper.get('[data-decisions-error]').attributes('role')).toBe('alert');
        expect(mounted.wrapper.get('[data-decisions-error]').text()).toContain('server error');
        await mounted.wrapper.get('[data-decisions-error] button').trigger('click');
        await flushPromises();
        expect(mounted.wrapper.findAll('table.pf-decisions-table tbody tr')).toHaveLength(3);
        expect(mounted.wrapper.find('[data-decisions-error]').exists()).toBe(false);
    });

    it('renders coverage start, before-coverage empty state and coverage note', async () => {
        const response = decisionResponse({
            context: {
                from: '2030-01-01T09:44:00Z',
                to: '2030-01-01T09:44:00Z',
                retentionStart: '2029-12-31T09:44:00Z'
            },
            coverage: {
                decisionStart: '2030-01-01T09:45:00Z',
                recordingEnabled: true,
                sources: [{ id: 'pf.decisions', status: 'missing', reason: 'no_data', captureStart: '2030-01-01T09:45:00Z' }],
                layers: []
            },
            summary: { attempts: 0, allowed: 0, blocked: 0, targets: 0, partialTargets: 0, stageMixTargets: 0, scanTruncated: false },
            items: [],
            page: { limit: 50, hasMore: false, nextCursor: null, scanned: 0 }
        });
        const mounted = mountPanel({ loader: vi.fn(async () => response) });
        await flushPromises();
        const expectedTime = formatStatisticsTimestamp('2030-01-01T09:45:00Z', 'Europe/Berlin', 'en', true);
        expect(mounted.wrapper.get('[data-decisions-coverage]').text()).toContain('recorded since ' + expectedTime);
        expect(mounted.wrapper.get('[data-decisions-before-coverage]').text()).toContain('Before ' + expectedTime);
        const empty = mounted.wrapper.get('[data-decisions-empty="before_coverage"]');
        expect(empty.text()).toContain('No individual decisions for this window yet');
        expect(empty.text()).toContain(expectedTime);
        expect(mounted.wrapper.find('[data-decisions-layers]').exists()).toBe(false);
    });

    it('distinguishes recording off with and without retained rows', async () => {
        const offEmpty = decisionResponse({
            coverage: {
                recordingEnabled: false,
                sources: [{ id: 'pf.decisions', status: 'missing', reason: 'recording_disabled', captureStart: null }]
            },
            summary: { attempts: 0, allowed: 0, blocked: 0, targets: 0, partialTargets: 0, stageMixTargets: 0, scanTruncated: false },
            items: []
        });
        let mounted = mountPanel({ loader: vi.fn(async () => offEmpty) });
        await flushPromises();
        expect(mounted.wrapper.get('[data-decisions-meta]').text()).toContain('Recording off');
        expect(mounted.wrapper.get('[data-decisions-empty="recording_off"]').text())
            .toContain('Recording is currently off; no new decisions are captured.');
        expect(mounted.wrapper.find('[data-decisions-recording-off]').exists()).toBe(false);

        mounted.wrapper.unmount();
        wrapper = undefined;
        const offRetained = decisionResponse({
            coverage: {
                recordingEnabled: false,
                sources: [{ id: 'pf.decisions', status: 'partial', reason: 'recording_disabled', captureStart: DECISION_START }]
            }
        });
        mounted = mountPanel({ loader: vi.fn(async () => offRetained) });
        await flushPromises();
        expect(mounted.wrapper.get('[data-decisions-recording-off]').text()).toContain('Retained decisions are shown until retention expires');
        expect(mounted.wrapper.findAll('table.pf-decisions-table tbody tr')).toHaveLength(3);
        expect(mounted.wrapper.get('[data-decisions-meta]').text()).toContain('Recording off');
    });

    it('shows dropped, scan-truncated, retention and source-unavailable notices', async () => {
        const response = decisionResponse({
            coverage: {
                truncated: true,
                dropped: 12,
                sources: [{ id: 'pf.decisions', status: 'partial', reason: 'retention_truncated', captureStart: DECISION_START }]
            },
            summary: { scanTruncated: true }
        });
        let mounted = mountPanel({
            loader: vi.fn(async () => response),
            props: { range: { preset: '7d' } }
        });
        await flushPromises();
        expect(mounted.wrapper.get('[data-decisions-dropped]').text()).toContain('12 older decisions were dropped');
        expect(mounted.wrapper.get('[data-decisions-scan-truncated]').text()).toContain('Only the newest 4 events were evaluated');
        expect(mounted.wrapper.get('[data-decisions-retention]').text()).toContain('retention period (24 h)');

        mounted.wrapper.unmount();
        wrapper = undefined;
        const unavailable = decisionResponse({
            coverage: {
                recordingEnabled: true,
                sources: [{ id: 'pf.decisions', status: 'missing', reason: 'source_unavailable', captureStart: null }],
                layers: []
            },
            summary: { attempts: 0, allowed: 0, blocked: 0, targets: 0, partialTargets: 0, stageMixTargets: 0, scanTruncated: false },
            items: [],
            page: { limit: 50, hasMore: false, nextCursor: null, scanned: 0 }
        });
        mounted = mountPanel({ loader: vi.fn(async () => unavailable) });
        await flushPromises();
        expect(mounted.wrapper.get('[data-decisions-source-unavailable]').attributes('role')).toBe('alert');
        expect(mounted.wrapper.get('[data-decisions-source-unavailable]').text()).toContain('decision source is not available');
        expect(mounted.wrapper.get('[data-decisions-empty="source_unavailable"]').text()).toContain('decision source is unavailable');
    });

    it('shows no-data and filtered-empty states and handles 403 inactive developer mode', async () => {
        const noData = decisionResponse({
            coverage: {
                sources: [{ id: 'pf.decisions', status: 'missing', reason: 'no_data', captureStart: DECISION_START }]
            },
            summary: { attempts: 0, allowed: 0, blocked: 0, targets: 0, partialTargets: 0, stageMixTargets: 0, scanTruncated: false },
            items: [],
            page: { limit: 50, hasMore: false, nextCursor: null, scanned: 0 }
        });
        let mounted = mountPanel({ loader: vi.fn(async () => noData) });
        await flushPromises();
        expect(mounted.wrapper.get('[data-decisions-empty="no_data"]').text()).toContain('No decisions recorded in this window.');

        mounted.wrapper.unmount();
        wrapper = undefined;
        mounted = mountPanel({
            loader: vi.fn(async () => noData),
            props: { initialTarget: 'filtered.example' }
        });
        await flushPromises();
        expect(mounted.wrapper.get('[data-decisions-empty="filtered"]').text()).toContain('No decisions match the current filter.');

        mounted.wrapper.unmount();
        wrapper = undefined;
        const inactiveLoader = vi.fn(async () => {
            throw new ApiError(403, 'Forbidden', { error: 'adminconsole.developer.error.inactive' });
        });
        mounted = mountPanel({ loader: inactiveLoader, props: { mode: 'statistics' } });
        await flushPromises();
        expect(mounted.wrapper.get('[data-decisions-error]').text()).toContain('Developer Mode is not active.');
        expect(mounted.wrapper.get('[data-decisions-error] button').text()).toContain('Try again');

        mounted.wrapper.unmount();
        wrapper = undefined;
        const forbiddenLoader = vi.fn(async () => {
            throw new ApiError(403, 'Forbidden', 'forbidden');
        });
        mounted = mountPanel({ loader: forbiddenLoader, props: { mode: 'device', deviceId: 'device:1' } });
        await flushPromises();
        expect(mounted.wrapper.get('[data-decisions-error]').text()).toContain('You do not have permission');
    });
});

describe('DecisionBreakdownPanel DE/EN translations and locale parity', () => {
    it('renders German labels, reasons and controls', async () => {
        const mounted = mountPanel({ language: 'de' });
        await flushPromises();
        const content = text(mounted.wrapper);
        expect(content).toContain('Entscheidungen (Zeitfenster)');
        expect(content).toContain('Zeit');
        expect(content).toContain('Ziel');
        expect(content).toContain('Gerät');
        expect(content).toContain('Entscheidung');
        expect(content).toContain('Liste');
        expect(content).toContain('Regel (aktueller Stand)');
        expect(content).toContain('Teilweise blockiert');
        expect(content).toContain('Gemischte Entscheidungen im Zeitraum');
        expect(content).toContain('Geräte gemischt');
        expect(content).toContain('Stufen-Mix');
        expect(content).toContain('Regel nicht einzeln prüfbar (indizierte Liste)');
        expect(content).toContain('Einzelentscheidungen erfasst ab');
        expect(content).toContain('Aktualisieren');
        expect(content).toContain('Ziel filtern');
        expect(content).not.toContain('ADMINCONSOLE.');
        expect(content).not.toContain('PERSONAL_FIREWALL');
    });

    it('keeps new DE/EN keys complete with identical placeholders', () => {
        const flatten = (tree: any, prefix = '', result: Record<string, string> = {}) => {
            Object.keys(tree || {}).forEach((key) => {
                const value = tree[key];
                const path = prefix ? prefix + '.' + key : key;
                if (value && typeof value === 'object' && !Array.isArray(value)) {
                    flatten(value, path, result);
                } else {
                    result[path] = String(value);
                }
            });
            return result;
        };
        const enFlat = flatten(enSettings);
        const deFlat = flatten(deSettings);
        const prefixes = [
            'ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.',
            'ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DECISIONS.',
            'ADMINCONSOLE.DEVELOPER.STATISTICS.REASONS.',
            'ADMINCONSOLE.DEVELOPER.STATISTICS.SOURCES.PF_DECISIONS'
        ];
        const enKeys = Object.keys(enFlat).filter((key) => prefixes.some((prefix) => key === prefix || key.startsWith(prefix))).sort();
        const deKeys = Object.keys(deFlat).filter((key) => prefixes.some((prefix) => key === prefix || key.startsWith(prefix))).sort();
        expect(enKeys.length).toBeGreaterThan(100);
        expect(deKeys).toEqual(enKeys);
        const placeholder = /\{[A-Za-z0-9_]+\}/g;
        enKeys.forEach((key) => {
            expect(enFlat[key].trim().length, key).toBeGreaterThan(0);
            expect(deFlat[key].trim().length, key).toBeGreaterThan(0);
            const enPlaceholders = (enFlat[key].match(placeholder) || []).sort();
            const dePlaceholders = (deFlat[key].match(placeholder) || []).sort();
            expect(dePlaceholders, key + ' placeholders').toEqual(enPlaceholders);
        });
        const required = [
            'ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.ERROR.INVALID_REQUEST',
            'ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.ERROR.FORBIDDEN',
            'ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.ERROR.NOT_FOUND',
            'ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.ERROR.SERVER',
            'ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.ERROR.INVALID_CONTEXT',
            'ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.ERROR.INVALID_DEVICE',
            'ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.ERROR.RANGE_UNAVAILABLE',
            'ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.ERROR.NETWORK',
            'ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.RULE_STATE.NOT_VERIFIABLE_INDEXED',
            'ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.PARTIAL_REASON_MIXED_TIME',
            'ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.PARTIAL_REASON_MIXED_DEVICES',
            'ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.WINDOW_PRESET_1H',
            'ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.SUMMARY_LEGACY_NOTE',
            'ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DECISIONS.TITLE',
            'ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DECISIONS.LEGACY_NOTE',
            'ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DECISIONS.OPEN',
            'ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DECISIONS.SHOW_TARGET',
            'ADMINCONSOLE.DEVELOPER.STATISTICS.REASONS.DROPPED_EVENTS',
            'ADMINCONSOLE.DEVELOPER.STATISTICS.REASONS.SCAN_TRUNCATED',
            'ADMINCONSOLE.DEVELOPER.STATISTICS.REASONS.RECORDING_DISABLED',
            'ADMINCONSOLE.DEVELOPER.STATISTICS.SOURCES.PF_DECISIONS'
        ];
        required.forEach((key) => {
            expect(enFlat[key], 'EN ' + key).toBeTruthy();
            expect(deFlat[key], 'DE ' + key).toBeTruthy();
        });
    });
});
