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
    normalizeDecisionView,
    isConnectionDecision
} from '../settings/services/firewallDecisions';
import { StatisticsService, isStatisticsAborted } from '../settings/services/statistics';
import { DeviceRecorderService } from '../settings/services/devices';
import {
    buildDecisionHandoffNavigation as buildDecisionHandoffNavigationForTest,
    buildDecisionJumpNavigation as buildDecisionJumpNavigationForTest,
    decisionJumpAvailability,
    filterListJumpQuery,
    normalizeJumpKind,
    suggestedCentralRuleAction
} from '../settings/services/ruleJump';
import { AdminApiClient } from '../settings/services/AdminApi';
import { formatStatisticsTimestamp } from '../settings/services/statisticsFormat';
import enSettings from '../../src/locale/lang-settings-en.json';
import deSettings from '../../src/locale/lang-settings-de.json';
import { createMockFetch } from './helpers';
import {
    connectionDecisionItem,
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
    ctxSetup?: (ctx: Record<string, any>) => void;
} = {}) {
    const testCtx = makeStatisticsTestContext({ language: options.language || 'en' });
    if (options.ctxSetup) {
        options.ctxSetup(testCtx.ctx as Record<string, any>);
    }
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
        expect(() => normalizeDecisionResponse({ items: 'oops' })).toThrow('Invalid decision response');
        expect(() => normalizeDecisionResponse({
            context: null, coverage: {}, summary: {}, page: {}, items: []
        })).toThrow('Invalid decision response');
        expect(() => normalizeDecisionResponse({
            context: {}, coverage: {}, summary: {}, page: {}
        })).toThrow('Invalid decision response');
        expect(() => normalizeDecisionResponse({
            context: {}, coverage: { sources: 'oops', layers: [] }, summary: {}, page: {}, items: []
        })).toThrow('Invalid decision response');
        expect(() => normalizeDecisionResponse({
            context: {}, coverage: { sources: [], layers: {} }, summary: {}, page: {}, items: []
        })).toThrow('Invalid decision response');
    });

    it('maps optional kind strictly, rejects malformed kinds and keeps connection rows distinct', () => {
        const normalized = normalizeDecisionResponse({
            context: {},
            coverage: { sources: [], layers: [] },
            summary: {},
            items: [
                decisionItem({ id: 'device:1:normal' }),
                connectionDecisionItem({ id: 'device:1:conn' }),
                decisionItem({ id: 'device:1:bad-kind', kind: 'other' }),
                decisionItem({ id: 'device:1:bad-case', kind: 'CONNECTION' }),
                decisionItem({ id: 'device:1:bad-number', kind: 42 }),
                decisionItem({ id: 'device:1:bad-empty', kind: '' }),
                decisionItem({ id: 'device:1:null-kind', kind: null })
            ],
            page: {}
        });
        expect(normalized.items.map((item) => [item.id, item.kind])).toEqual([
            ['device:1:normal', null],
            ['device:1:conn', 'connection'],
            ['device:1:null-kind', null]
        ]);
        expect(isConnectionDecision(normalized.items[0])).toBe(false);
        expect(isConnectionDecision(normalized.items[1])).toBe(true);
        expect(normalized.items[1].rule.type).toBe('none');
        expect(normalized.items[1].ruleState).toBe('no_rule');
        const connectionOnly = normalizeDecisionResponse({
            context: {},
            coverage: { sources: [], layers: [] },
            summary: {},
            items: [connectionDecisionItem({ id: 'device:1:conn-only' })],
            page: {}
        });
        expect(connectionOnly.items[0].kind).toBe('connection');
        expect(connectionOnly.items[0].targetClass).toBe('unknown');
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
        expect(decisionErrorKey(new Error('Invalid decision response'), 'statistics')).toBe(sharedPrefix + 'UNKNOWN');
        expect(decisionErrorKey(new Error('Missing device id'), 'device')).toBe(sharedPrefix + 'UNKNOWN');
        expect(decisionErrorKey('unexpected', 'device')).toBe(sharedPrefix + 'UNKNOWN');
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
            'Time', 'Target', 'Device', 'Decision', 'List', 'Rule (current state)', 'Actions'
        ]);
        expect(table.findAll('thead th')).toHaveLength(7);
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

        // Rule-jump and scope-handoff actions are rendered for decision rows.
        const firstActions = first.get('[data-decision-actions="device:1:1044"]');
        const firstJump = firstActions.get('[data-action="jump"]');
        expect(firstJump.text()).toBe('Jump to rule');
        expect(firstJump.attributes('disabled')).toBeUndefined();
        expect(firstJump.attributes('data-jump-kind')).toBe('filterList');
        expect(firstActions.get('[data-action="handoff"]').text()).toBe('Take over into central list');
        const secondActions = second.get('[data-decision-actions="device:2:1043"]');
        expect(secondActions.get('[data-action="jump"]').attributes('disabled')).toBeDefined();
        expect(secondActions.get('[data-action="jump"]').attributes('title')).toBe('No blocking rule triggered');
        expect(secondActions.get('[data-jump-reason="ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.JUMP_REASON_NO_RULE"]').text())
            .toBe('No blocking rule triggered');
        expect(secondActions.get('[data-action="handoff"]').text()).toBe('Take over into central list');
        expect(root.findAll('thead th')).toHaveLength(7);
        expect(first.get('.pf-decisions-device-link').text()).toBe('Living Room');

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

    it('renders TLS/QUIC connection rows distinctly in table and mobile cards without jump/handoff actions or summary changes', async () => {
        const response = decisionResponse({
            items: [
                decisionItem({ id: 'device:1:1044', target: 'mix.example', layer: 'DNS' }),
                connectionDecisionItem({
                    id: 'device:1:2001', target: 'music.amazon.de', layer: 'TLS',
                    source: 'sink-tls', decision: 'allowed'
                }),
                connectionDecisionItem({
                    id: 'device:1:2002', target: 'video.example', layer: 'QUIC',
                    source: 'sink-quic', decision: 'blocked', ts: '2030-01-01T09:43:30.000Z'
                }),
                connectionDecisionItem({
                    id: 'device:1:2003', target: 'mixed.example', layer: 'TLS',
                    source: 'sink-tls', decision: 'blocked', targetClass: 'partiallyBlocked',
                    partialReasons: ['mixedTime'], stageMix: true
                })
            ],
            summary: { attempts: 4, allowed: 1, blocked: 3, targets: 2, partialTargets: 1, stageMixTargets: 1, scanTruncated: false }
        });
        const mounted = mountPanel({ loader: vi.fn(async () => response) });
        await flushPromises();
        const root = mounted.wrapper;
        // Summary numbers are the API values; connection rows are not added to them.
        expect(root.get('[data-summary="attempts"]').text()).toBe('4');
        expect(root.get('[data-summary="allowed"]').text()).toBe('1');
        expect(root.get('[data-summary="blocked"]').text()).toBe('3');
        expect(root.get('[data-summary="targets"]').text()).toBe('2');
        expect(root.get('[data-summary="partialTargets"]').text()).toBe('1');
        expect(root.get('[data-summary="stageMixTargets"]').text()).toBe('1');

        const allowedRow = root.get('table.pf-decisions-table tbody tr[data-decision-id="device:1:2001"]');
        expect(allowedRow.attributes('data-item-kind')).toBe('connection');
        expect(allowedRow.classes()).toContain('pf-decisions-row-connection');
        expect(allowedRow.get('.pf-decisions-layer-chip').text()).toBe('TLS');
        expect(allowedRow.get('[data-kind-chip="connection"]').text()).toBe('Connection');
        const allowedBadge = allowedRow.get('.pf-decisions-badge');
        expect(allowedBadge.findAll('span')[1].text()).toBe('Connection allowed');
        expect(allowedBadge.classes()).toContain('is-connection');
        expect(allowedBadge.classes()).toContain('is-allowed');
        expect(allowedBadge.attributes('data-kind')).toBe('connection');
        expect(allowedRow.get('.pf-decisions-list').text()).toBe('—');
        expect(allowedRow.get('.pf-decisions-rule').text()).toBe('Connection outcome, no blocking rule');
        expect(allowedRow.find('.pf-decisions-rule-state').exists()).toBe(false);
        expect(allowedRow.get('[data-target-class="context"]').text()).toBe('Connection context (no target classification)');
        expect(allowedRow.find('.pf-decisions-class-badge').exists()).toBe(false);
        expect(allowedRow.find('[data-partial-reason]').exists()).toBe(false);
        expect(allowedRow.find('[data-stage-mix]').exists()).toBe(false);
        expect(allowedRow.find('[data-action="jump"]').exists()).toBe(false);
        expect(allowedRow.find('[data-action="handoff"]').exists()).toBe(false);
        expect(allowedRow.find('[data-action="https-exception"]').exists()).toBe(false);
        expect(allowedRow.get('[data-action-context="connection"]').text()).toBe('Context only – no rule action');

        const blockedRow = root.get('table.pf-decisions-table tbody tr[data-decision-id="device:1:2002"]');
        expect(blockedRow.get('[data-kind-chip="connection"]').text()).toBe('Connection');
        expect(blockedRow.get('.pf-decisions-layer-chip').text()).toBe('QUIC');
        const blockedBadge = blockedRow.get('.pf-decisions-badge');
        expect(blockedBadge.findAll('span')[1].text()).toBe('Connection blocked or failed');
        expect(blockedBadge.classes()).toContain('is-connection');
        expect(blockedBadge.classes()).toContain('is-connection-blocked');
        expect(blockedBadge.classes()).not.toContain('is-blocked');
        expect(blockedRow.get('.pf-decisions-list').text()).toBe('—');
        expect(blockedRow.get('.pf-decisions-rule').text()).toBe('Connection outcome, no blocking rule');
        expect(blockedRow.find('[data-action-context="connection"]').exists()).toBe(true);
        expect(blockedRow.get('[data-decision-actions]').findAll('button')).toHaveLength(0);

        // A connection row for a target with decision rows keeps the target classification.
        const mixedRow = root.get('table.pf-decisions-table tbody tr[data-decision-id="device:1:2003"]');
        expect(mixedRow.get('[data-target-class="partiallyBlocked"]').text()).toContain('Partially blocked');
        expect(mixedRow.find('[data-target-class="context"]').exists()).toBe(false);
        expect(mixedRow.find('[data-action="jump"]').exists()).toBe(false);
        expect(mixedRow.find('[data-action="handoff"]').exists()).toBe(false);

        // Normal decision rows keep their rule-jump and handoff actions.
        const normalRow = root.get('table.pf-decisions-table tbody tr[data-decision-id="device:1:1044"]');
        expect(normalRow.attributes('data-item-kind')).toBeUndefined();
        expect(normalRow.find('[data-action="jump"]').exists()).toBe(true);
        expect(normalRow.find('[data-action="handoff"]').exists()).toBe(true);

        // Mobile cards render the same context chip, wording and action suppression.
        const allowedCard = root.get('ul.pf-decisions-cards > li.pf-decisions-card[data-decision-id="device:1:2001"]');
        expect(allowedCard.attributes('data-item-kind')).toBe('connection');
        expect(allowedCard.classes()).toContain('pf-decisions-card-connection');
        expect(allowedCard.get('[data-kind-chip="connection"]').text()).toBe('Connection');
        expect(allowedCard.get('.pf-decisions-badge').findAll('span')[1].text()).toBe('Connection allowed');
        expect(allowedCard.find('[data-action="jump"]').exists()).toBe(false);
        expect(allowedCard.find('[data-action="handoff"]').exists()).toBe(false);
        expect(allowedCard.get('[data-action-context="connection"]').text()).toBe('Context only – no rule action');
        const blockedCard = root.get('ul.pf-decisions-cards > li.pf-decisions-card[data-decision-id="device:1:2002"]');
        expect(blockedCard.get('.pf-decisions-badge').findAll('span')[1].text()).toBe('Connection blocked or failed');
        expect(blockedCard.find('[data-target-class="context"]').exists()).toBe(true);

        const note = root.get('[data-decisions-connection-note]');
        expect(note.attributes('role')).toBe('note');
        expect(note.text()).toContain('context only');
        expect(note.text()).toContain('not counted in decision, target, or partial totals');
    });

    it('shows the connection context note when TLS/QUIC layer is selected and hides it for ordinary rows', async () => {
        const calls: any[] = [];
        const loader = vi.fn(async (params: any) => {
            calls.push(params);
            return decisionResponse();
        });
        const mounted = mountPanel({ loader });
        await flushPromises();
        expect(mounted.wrapper.find('[data-decisions-connection-note]').exists()).toBe(false);

        await mounted.wrapper.get('[data-decisions-filter="layer"]').setValue('QUIC');
        await flushPromises();
        expect(calls[calls.length - 1].layer).toBe('QUIC');
        const note = mounted.wrapper.get('[data-decisions-connection-note]');
        expect(note.text()).toContain('TLS/QUIC connection rows are context only');
        expect(note.text()).toContain('not counted in decision, target, or partial totals');

        await mounted.wrapper.get('[data-decisions-filter="layer"]').setValue('TLS');
        await flushPromises();
        expect(calls[calls.length - 1].layer).toBe('TLS');
        expect(mounted.wrapper.find('[data-decisions-connection-note]').exists()).toBe(true);

        await mounted.wrapper.get('[data-decisions-filter="layer"]').setValue('all');
        await flushPromises();
        expect(mounted.wrapper.find('[data-decisions-connection-note]').exists()).toBe(false);
    });

    it('renders honest TLS/QUIC layer coverage for measured and no_data without claiming not_instrumented', async () => {
        const response = decisionResponse({
            coverage: {
                layers: [
                    { layer: 'DNS', status: 'measured', reason: null, events: 3 },
                    { layer: 'ACL', status: 'missing', reason: 'no_data', events: 0 },
                    { layer: 'PATTERN', status: 'measured', reason: null, events: 1 },
                    { layer: 'TLS', status: 'measured', reason: null, events: 2 },
                    { layer: 'QUIC', status: 'missing', reason: 'no_data', events: 0 }
                ]
            }
        });
        const mounted = mountPanel({ loader: vi.fn(async () => response) });
        await flushPromises();
        const layers = mounted.wrapper.get('[data-decisions-layers]');
        expect(layers.findAll('.pf-decisions-layer-item')).toHaveLength(5);
        expect(layers.get('[data-layer="TLS"]').text()).toContain('measured');
        expect(layers.get('[data-layer="TLS"] .pf-decisions-layer-count').text()).toBe('2');
        expect(layers.get('[data-layer="QUIC"]').text()).toContain('missing');
        expect(layers.get('[data-layer="QUIC"]').text()).toContain('no data');
        expect(layers.get('[data-layer="QUIC"] .pf-decisions-layer-count').text()).toBe('0');
        expect(layers.text()).not.toContain('not instrumented');
        expect(layers.text()).not.toContain('TLS and QUIC are not instrumented');
    });

    it('hides the device column in device mode and supports an optional row-actions slot', async () => {
        const mounted = mountPanel({
            props: { mode: 'device', deviceId: 'device:1' }
        });
        await flushPromises();
        const headers = mounted.wrapper.findAll('table.pf-decisions-table thead th').map((th) => th.text());
        expect(headers).not.toContain('Device');
        expect(headers).toContain('Actions');
        expect(mounted.wrapper.findAll('table.pf-decisions-table [data-action="jump"]').length).toBeGreaterThanOrEqual(1);
        expect(mounted.wrapper.findAll('table.pf-decisions-table [data-action="handoff"]').length).toBeGreaterThanOrEqual(1);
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
        expect(withSlot.wrapper.findAll('table.pf-decisions-table [data-action="jump"]').length).toBeGreaterThanOrEqual(1);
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
            props: {
                range: { preset: '1h' },
                loader: loader as any,
                showTitle: false,
                titleKey: 'ADMINCONSOLE.DEVELOPER.STATISTICS.FIREWALL.DECISIONS.TITLE'
            },
            global: provideSettings(makeStatisticsTestContext().ctx),
            attachTo: document.body
        });
        await flushPromises();
        expect(wrapper.get('.pf-decisions').attributes('aria-label')).toBe('Decisions (time window)');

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

    it('preserves connection kind across cursor pagination', async () => {
        const page1 = decisionResponse({
            items: [decisionItem({ id: 'device:1:3', target: 'one.example' })],
            page: { limit: 1, hasMore: true, nextCursor: 'cursor-conn', scanned: 2 }
        });
        const page2 = decisionResponse({
            items: [connectionDecisionItem({ id: 'device:1:2002', target: 'video.example', layer: 'QUIC', decision: 'blocked' })],
            page: { limit: 1, hasMore: false, nextCursor: null, scanned: 2 }
        });
        const calls: any[] = [];
        const loader = vi.fn(async (params: any) => {
            calls.push(params);
            return params.cursor ? page2 : page1;
        });
        const mounted = mountPanel({ loader });
        await flushPromises();
        await mounted.wrapper.get('.pf-decisions-load-more').trigger('click');
        await flushPromises();
        expect(calls[1].cursor).toBe('cursor-conn');
        const connectionRow = mounted.wrapper.get('table.pf-decisions-table tbody tr[data-decision-id="device:1:2002"]');
        expect(connectionRow.attributes('data-item-kind')).toBe('connection');
        expect(connectionRow.get('[data-kind-chip="connection"]').text()).toBe('Connection');
        expect(connectionRow.get('.pf-decisions-badge').findAll('span')[1].text()).toBe('Connection blocked or failed');
        expect(connectionRow.find('[data-action="jump"]').exists()).toBe(false);
        expect(mounted.wrapper.find('[data-decisions-connection-note]').exists()).toBe(true);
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
        expect(mounted.wrapper.get('[data-decisions-dropped]').text()).toContain('recording buffer or storage limit');
        expect(mounted.wrapper.get('[data-decisions-scan-truncated]').text()).toContain('Only the newest 4 events were evaluated');
        expect(mounted.wrapper.get('[data-decisions-retention]').text()).toContain('retention period');
        expect(mounted.wrapper.get('[data-decisions-retention]').text()).not.toContain('24 h');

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

describe('DecisionBreakdownPanel rule jump and scope handoff', () => {
    function actionItem(overrides: Record<string, unknown> = {}): Record<string, unknown> {
        return decisionItem({
            device: { id: 'device:1', name: 'Living Room' },
            rule: {
                type: 'none', ruleId: null, listId: null, listName: null,
                ruleDefinition: null, profileId: null, scope: null
            },
            ruleState: 'active',
            jump: { kind: 'none' },
            ...overrides
        });
    }

    it('maps jump descriptors to fixed routes, disables unavailable states and keeps handoff navigation-only', async () => {
        const items = [
            actionItem({
                id: 'device:1:f1', target: 'mix.example', layer: 'DNS', decision: 'blocked',
                rule: { type: 'list', ruleId: null, listId: 7, listName: 'Domain list', ruleDefinition: null, profileId: 3, scope: null },
                ruleState: 'active',
                jump: { kind: 'filterList', listId: 7, highlight: 'mix.example' }
            }),
            actionItem({
                id: 'device:1:f0', target: 'zero.example', layer: 'DNS', decision: 'blocked',
                rule: { type: 'list', ruleId: null, listId: 0, listName: 'Built-in list', ruleDefinition: null, profileId: 3, scope: null },
                ruleState: 'active',
                jump: { kind: 'filterList', listId: 0, highlight: 'zero.example' }
            }),
            actionItem({
                id: 'device:1:f2', target: 'removed.example', layer: 'DNS', decision: 'blocked',
                rule: { type: 'list', ruleId: null, listId: 7, listName: 'Stored list', ruleDefinition: null, profileId: 3, scope: null },
                ruleState: 'list_removed', jump: { kind: 'none' }
            }),
            actionItem({
                id: 'device:1:f3', target: 'disabled.example', layer: 'PATTERN', decision: 'blocked',
                rule: { type: 'pattern', ruleId: '||disabled.example^', listId: 9, listName: 'Patterns', ruleDefinition: '||disabled.example^', profileId: 3, scope: null },
                ruleState: 'list_disabled', jump: { kind: 'none' }
            }),
            actionItem({
                id: 'device:1:f4', target: 'failed.example', layer: 'DNS', decision: 'blocked',
                rule: { type: 'central', ruleId: '42', listId: null, listName: 'failed.example', ruleDefinition: 'failed.example', profileId: null, scope: 'DEVICE' },
                ruleState: 'lookup_failed', jump: { kind: 'none' }
            }),
            actionItem({
                id: 'device:1:f5', target: 'stage.example', layer: 'PATTERN', decision: 'blocked',
                rule: { type: 'pattern', ruleId: '||stage.example^', listId: 9, listName: 'Patterns', ruleDefinition: '||stage.example^', profileId: 3, scope: null },
                ruleState: 'not_verifiable_indexed',
                jump: { kind: 'filterList', listId: 9, ruleId: '||stage.example^', highlight: '||stage.example^' }
            }),
            actionItem({
                id: 'device:1:c1', target: 'central.example', layer: 'DNS', decision: 'allowed',
                rule: { type: 'central', ruleId: '42', listId: null, listName: 'central.example', ruleDefinition: 'central.example', profileId: null, scope: 'DEVICE' },
                ruleState: 'active',
                jump: { kind: 'centralRule', deviceId: 'device:1', ruleId: '42', highlight: 'central.example' }
            }),
            actionItem({
                id: 'device:1:c2', target: 'removed-central.example', layer: 'DNS', decision: 'allowed',
                rule: { type: 'central', ruleId: '43', listId: null, listName: 'removed-central.example', ruleDefinition: 'removed-central.example', profileId: null, scope: 'DEVICE' },
                ruleState: 'rule_removed', jump: { kind: 'none' }
            }),
            actionItem({
                id: 'device:1:h1', target: 'https.example', layer: 'ACL', decision: 'allowed',
                rule: { type: 'https_exception', ruleId: 'exact-1', listId: null, listName: null, ruleDefinition: null, profileId: null, scope: null },
                ruleState: 'active',
                jump: { kind: 'httpsException', highlight: 'https.example' }
            }),
            actionItem({
                id: 'device:1:a1', target: 'exception.example', layer: 'DNS', decision: 'blocked',
                rule: { type: 'exception', ruleId: 'exc-1', listId: null, listName: null, ruleDefinition: null, profileId: null, scope: null },
                ruleState: 'active',
                jump: { kind: 'deviceAnalysis', deviceId: 'device:1', ruleId: 'exc-1' }
            }),
            actionItem({
                id: 'device:1:a2', target: 'expired-analysis.example', layer: 'DNS', decision: 'allowed',
                rule: { type: 'exception', ruleId: 'exc-2', listId: null, listName: null, ruleDefinition: null, profileId: null, scope: null },
                ruleState: 'not_verifiable',
                jump: { kind: 'deviceAnalysis', deviceId: 'device:1', ruleId: 'exc-2' }
            }),
            actionItem({
                id: 'device:1:u1', target: 'unknown.example', layer: 'DNS', decision: 'blocked',
                ruleState: 'active', jump: { kind: 'mystery' }
            })
        ];
        const mounted = mountPanel({ loader: vi.fn(async () => decisionResponse({ items })) });
        await flushPromises();
        const root = mounted.wrapper;
        const row = (id: string) => root.get(`table.pf-decisions-table tbody tr[data-decision-id="${id}"]`);
        const actions = (id: string) => row(id).get(`[data-decision-actions="${id}"]`);
        const calls = mounted.router.goToState as ReturnType<typeof vi.fn>;
        calls.mockClear();

        // filterList active -> filteroverview deep link with listId + highlight/q.
        const f1Jump = actions('device:1:f1').get('[data-action="jump"]');
        expect(f1Jump.text()).toBe('Jump to rule');
        expect(f1Jump.attributes('disabled')).toBeUndefined();
        await f1Jump.trigger('click');
        expect(calls).toHaveBeenLastCalledWith('filteroverview', {
            query: { listId: '7', highlight: 'mix.example', q: 'mix.example' }
        });
        // Blocker API pseudo ids start at 0: jump.listId 0 stays enabled and routes with listId=0.
        const f0Jump = actions('device:1:f0').get('[data-action="jump"]');
        expect(f0Jump.text()).toBe('Jump to rule');
        expect(f0Jump.attributes('disabled')).toBeUndefined();
        expect(f0Jump.attributes('aria-describedby')).toBeUndefined();
        await f0Jump.trigger('click');
        expect(calls).toHaveBeenLastCalledWith('filteroverview', {
            query: { listId: '0', highlight: 'zero.example', q: 'zero.example' }
        });
        // Device cell links to the device's personal firewall tab.
        expect(row('device:1:f1').get('.pf-decisions-device-link').text()).toBe('Living Room');
        await row('device:1:f1').get('.pf-decisions-device-link').trigger('click');
        expect(calls).toHaveBeenLastCalledWith('devicedetails', {
            initialTab: 'personalFirewall',
            query: { deviceId: 'device:1', tab: 'personalFirewall' }
        });
        // Handoff suggests the inverse action and carries prefill + route params.
        const handoff = actions('device:1:f1').get('[data-action="handoff"]');
        expect(handoff.text()).toBe('Take over into central list');
        expect(handoff.attributes('title')).toContain('nothing is saved until you preview and confirm');
        await handoff.trigger('click');
        expect(calls).toHaveBeenLastCalledWith('devicedetails', {
            initialTab: 'rules',
            prefill: {
                domain: 'mix.example', action: 'ALLOW', includeSubdomains: false,
                deviceId: 'device:1', source: 'decisions'
            },
            query: {
                deviceId: 'device:1', tab: 'rules', domain: 'mix.example',
                action: 'ALLOW', includeSubdomains: 'false', source: 'decisions'
            }
        });
        expect(buildDecisionHandoffNavigationForTest(items[0] as any)).toMatchObject({
            params: { query: { source: 'decisions' }, prefill: { source: 'decisions' } }
        });
        // PATTERN row exposes the optional existing HTTPS exception flow; DNS row does not.
        expect(actions('device:1:f1').find('[data-action="https-exception"]').exists()).toBe(false);
        const httpsAction = actions('device:1:f5').get('[data-action="https-exception"]');
        expect(httpsAction.text()).toBe('Open HTTPS exception');
        await httpsAction.trigger('click');
        expect(calls).toHaveBeenLastCalledWith('sslexceptions', { query: { host: 'stage.example' } });

        // Disabled states carry a visible reason/tooltip and never navigate.
        const disabledChecks: Array<[string, string]> = [
            ['device:1:f2', 'List no longer exists'],
            ['device:1:f3', 'List is disabled'],
            ['device:1:f4', 'Rule lookup failed'],
            ['device:1:c2', 'Rule no longer exists'],
            ['device:1:u1', 'Unknown jump target'],
            ['device:1:a2', 'Analysis or temporary exception is no longer available']
        ];
        for (const [id, reason] of disabledChecks) {
            const jump = actions(id).get('[data-action="jump"]');
            expect(jump.attributes('disabled'), id).toBeDefined();
            expect(jump.attributes('title'), id).toContain(reason);
            expect(jump.attributes('aria-label'), id).toBeUndefined();
            const label = id === 'device:1:a2' ? 'Analysis no longer available' : 'Jump to rule';
            expect(jump.text(), id).toBe(label);
            const reasonSpan = actions(id).get('.pf-decisions-action-reason');
            expect(reasonSpan.text(), id).toContain(reason);
            expect(reasonSpan.attributes('id'), id).toBeTruthy();
            expect(jump.attributes('aria-describedby'), id).toBe(reasonSpan.attributes('id'));
            const cardJump = root.get(`[data-decision-actions="card-${id}"] [data-action="jump"]`);
            expect(cardJump.attributes('disabled'), id).toBeDefined();
            expect(cardJump.attributes('aria-label'), id).toBeUndefined();
            expect(cardJump.text(), id).toBe(label);
            const cardReason = root.get(`[data-decision-actions="card-${id}"] .pf-decisions-action-reason`);
            expect(cardJump.attributes('aria-describedby'), id).toBe(cardReason.attributes('id'));
            expect(cardReason.attributes('id'), id).not.toBe(reasonSpan.attributes('id'));
            const countBefore = calls.mock.calls.length;
            await jump.trigger('click');
            expect(calls.mock.calls.length, id).toBe(countBefore);
        }
        const enabledJump = actions('device:1:f1').get('[data-action="jump"]');
        expect(enabledJump.attributes('aria-describedby')).toBeUndefined();
        expect(enabledJump.attributes('aria-label')).toBeUndefined();
        expect(enabledJump.text()).toBe('Jump to rule');
        expect(actions('device:1:a2').get('[data-action="jump"]').text()).toBe('Analysis no longer available');

        // filterList indexed list is allowed and jumps with the captured rule definition.
        const f5Jump = actions('device:1:f5').get('[data-action="jump"]');
        expect(f5Jump.attributes('disabled')).toBeUndefined();
        await f5Jump.trigger('click');
        expect(calls).toHaveBeenLastCalledWith('filteroverview', {
            query: { listId: '9', highlight: '||stage.example^', q: '||stage.example^' }
        });

        // centralRule active -> device rules tab with highlight; allowed row suggests BLOCK.
        const centralJump = actions('device:1:c1').get('[data-action="jump"]');
        expect(centralJump.attributes('disabled')).toBeUndefined();
        await centralJump.trigger('click');
        expect(calls).toHaveBeenLastCalledWith('devicedetails', {
            initialTab: 'rules',
            highlightDomain: 'central.example',
            query: { deviceId: 'device:1', tab: 'rules', highlight: 'central.example' }
        });
        const centralHandoff = buildDecisionHandoffNavigationForTest(items.find((item) => item.id === 'device:1:c1') as any);
        expect(centralHandoff).toMatchObject({
            state: 'devicedetails',
            params: { query: { action: 'BLOCK', domain: 'central.example' } }
        });
        await actions('device:1:c1').get('[data-action="handoff"]').trigger('click');
        expect(calls).toHaveBeenLastCalledWith('devicedetails', expect.objectContaining({
            query: expect.objectContaining({ action: 'BLOCK', domain: 'central.example' })
        }));

        // httpsException active -> ssl exceptions page with host highlight.
        const httpsJump = actions('device:1:h1').get('[data-action="jump"]');
        expect(httpsJump.attributes('disabled')).toBeUndefined();
        await httpsJump.trigger('click');
        expect(calls).toHaveBeenLastCalledWith('sslexceptions', { query: { host: 'https.example' } });
        expect(actions('device:1:h1').find('[data-action="https-exception"]').exists()).toBe(false);

        // deviceAnalysis temporary exception -> Doctor tool view prefilled for the device.
        const analysisJump = actions('device:1:a1').get('[data-action="jump"]');
        expect(analysisJump.text()).toBe('Open device analysis');
        expect(analysisJump.attributes('disabled')).toBeUndefined();
        await analysisJump.trigger('click');
        expect(calls).toHaveBeenLastCalledWith('doctor', {
            query: {
                view: 'tools', tool: 'DEVICE_ANALYSIS',
                preset: '1h', compare: 'previous', unit: 'auto', deviceId: 'device:1'
            }
        });
    });

    it('checks doctor device-analysis run availability for runId descriptors', async () => {
        const getRun = vi.fn(async (runId: string) => {
            if (runId === 'run-live') {
                return { data: { id: 'run-live', state: 'COMPLETED' } };
            }
            throw new ApiError(404, 'Not Found', 'run not found');
        });
        const items = [
            actionItem({
                id: 'device:1:r1', target: 'live.example', layer: 'DNS', decision: 'allowed',
                rule: { type: 'exception', ruleId: 'exc-1', listId: null, listName: null, ruleDefinition: null, profileId: null, scope: null },
                ruleState: 'active',
                jump: { kind: 'deviceAnalysis', deviceId: 'device:1', ruleId: 'exc-1', runId: 'run-live' }
            }),
            actionItem({
                id: 'device:1:r2', target: 'gone.example', layer: 'DNS', decision: 'allowed',
                rule: { type: 'exception', ruleId: 'exc-2', listId: null, listName: null, ruleDefinition: null, profileId: null, scope: null },
                ruleState: 'active',
                jump: { kind: 'deviceAnalysis', deviceId: 'device:1', ruleId: 'exc-2', runId: 'run-expired' }
            })
        ];
        const mounted = mountPanel({
            loader: vi.fn(async () => decisionResponse({ items })),
            ctxSetup: (ctx) => {
                ctx.diagnosticTools = { getRun };
            }
        });
        await flushPromises();
        await nextTick();
        expect(getRun).toHaveBeenCalledWith('run-live');
        expect(getRun).toHaveBeenCalledWith('run-expired');
        const root = mounted.wrapper;
        const liveActions = root.get('[data-decision-actions="device:1:r1"]');
        const liveJump = liveActions.get('[data-action="jump"]');
        expect(liveJump.text()).toBe('Open device analysis');
        expect(liveJump.attributes('disabled')).toBeUndefined();
        await liveJump.trigger('click');
        expect(mounted.router.goToState).toHaveBeenLastCalledWith('doctor', {
            query: {
                view: 'device-analysis', runId: 'run-live',
                preset: '1h', compare: 'previous', unit: 'auto', deviceId: 'device:1'
            }
        });
        const expiredActions = root.get('[data-decision-actions="device:1:r2"]');
        expect(expiredActions.get('[data-action="jump"]').text()).toBe('Analysis no longer available');
        expect(expiredActions.get('[data-action="jump"]').attributes('disabled')).toBeDefined();
        expect(expiredActions.get('.pf-decisions-action-reason').text())
            .toContain('Analysis or temporary exception is no longer available');
    });

    it('maps filter list queries and unknown jump kinds honestly in the shared helper', () => {
        expect(filterListJumpQuery({ listId: 7, highlight: 'mix.example' }))
            .toEqual({ listId: '7', highlight: 'mix.example', q: 'mix.example' });
        expect(filterListJumpQuery({ listId: 13, highlight: '||telemetry.001-studio.com^' }))
            .toEqual({ listId: '13', highlight: '||telemetry.001-studio.com^', q: '||telemetry.001-studio.com^' });
        expect(filterListJumpQuery({ listId: 3, highlight: 'list-alpha.example', type: 'DOMAIN', category: 'CUSTOM' }))
            .toEqual({
                listId: '3', highlight: 'list-alpha.example', q: 'list-alpha.example',
                type: 'DOMAIN', category: 'CUSTOM'
            });
        expect(filterListJumpQuery({ listId: 3, type: 'DOMAIN;evil', category: 'custom' }))
            .toEqual({ listId: '3' });
        expect(filterListJumpQuery({ listId: 0 })).toEqual({ listId: '0' });
        expect(filterListJumpQuery({ listId: '0' })).toEqual({ listId: '0' });
        expect(filterListJumpQuery({ listId: 0, highlight: 'zero.example' }))
            .toEqual({ listId: '0', highlight: 'zero.example', q: 'zero.example' });
        expect(filterListJumpQuery({ listId: '4' })).toEqual({ listId: '4' });
        expect(filterListJumpQuery({ listId: 7, highlight: 'rule-1', q: 'rule-1' }))
            .toEqual({ listId: '7', highlight: 'rule-1', q: 'rule-1' });
        expect(filterListJumpQuery({ listId: 'bad' })).toBeNull();
        expect(filterListJumpQuery({ listId: -1 })).toBeNull();
        expect(filterListJumpQuery({ listId: '-1' })).toBeNull();
        expect(filterListJumpQuery({ listId: '' })).toBeNull();
        expect(filterListJumpQuery({ listId: '00' })).toBeNull();
        expect(filterListJumpQuery({ listId: 1.5 })).toBeNull();
        expect(normalizeJumpKind('bogus')).toBeNull();
        expect(normalizeJumpKind('')).toBe('none');
        const base = decisionItem({
            rule: { type: 'pattern', ruleId: 'r', listId: 7, listName: 'L', ruleDefinition: 'r', profileId: 1, scope: null },
            ruleState: 'list_removed',
            jump: { kind: 'filterList', listId: 7, highlight: 'r' }
        }) as any;
        expect(decisionJumpAvailability(base)).toMatchObject({
            enabled: false,
            reasonKey: 'ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.JUMP_REASON_LIST_REMOVED'
        });
        const indexed = { ...base, ruleState: 'not_verifiable_indexed' };
        expect(decisionJumpAvailability(indexed)).toMatchObject({
            enabled: true,
            kind: 'filterList',
            listQuery: { listId: '7', highlight: 'r', q: 'r' }
        });
        const zeroList = {
            ...base,
            ruleState: 'active',
            rule: { ...base.rule, listId: 0 },
            jump: { kind: 'filterList', listId: 0, ruleId: '||ads.example^', highlight: '||ads.example^' }
        };
        expect(decisionJumpAvailability(zeroList)).toMatchObject({
            enabled: true,
            kind: 'filterList',
            listQuery: { listId: '0', highlight: '||ads.example^', q: '||ads.example^' }
        });
        expect(decisionJumpAvailability({ ...base, jump: { kind: 'bogus' } })).toMatchObject({
            enabled: false,
            reasonKey: 'ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.JUMP_REASON_UNKNOWN'
        });
        const normalizedUnknown = normalizeDecisionResponse({
            context: {},
            coverage: { sources: [], layers: [] },
            summary: {},
            items: [{
                id: 'device:1:u2', target: 'future.example', decision: 'blocked',
                ruleState: 'active', jump: { kind: 'futureKind' }
            }],
            page: {}
        });
        expect(normalizedUnknown.items[0].jump.kind).toBe('unknown');
        expect(decisionJumpAvailability(normalizedUnknown.items[0])).toMatchObject({
            enabled: false,
            reasonKey: 'ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.JUMP_REASON_UNKNOWN'
        });
        const normalizedZero = normalizeDecisionResponse({
            context: {},
            coverage: { sources: [], layers: [] },
            summary: {},
            items: [{
                id: 'device:1:u0', target: 'zero.example', decision: 'blocked',
                ruleState: 'active',
                jump: { kind: 'filterList', listId: 0, ruleId: '||zero.example^', highlight: '||zero.example^' }
            }],
            page: {}
        });
        expect(normalizedZero.items[0].jump).toMatchObject({
            kind: 'filterList', listId: 0, ruleId: '||zero.example^', highlight: '||zero.example^'
        });
        expect(decisionJumpAvailability(normalizedZero.items[0])).toMatchObject({
            enabled: true,
            listQuery: { listId: '0', highlight: '||zero.example^', q: '||zero.example^' }
        });
        expect(suggestedCentralRuleAction({ ...base, decision: 'blocked' } as any)).toBe('ALLOW');
        expect(suggestedCentralRuleAction({ ...base, decision: 'allowed' } as any)).toBe('BLOCK');
        expect(suggestedCentralRuleAction({ ...base, decision: 'other' } as any)).toBeNull();
        const connection = normalizeDecisionResponse({
            context: {},
            coverage: { sources: [], layers: [] },
            summary: {},
            items: [connectionDecisionItem({ id: 'device:1:conn', layer: 'TLS', decision: 'blocked' })],
            page: {}
        }).items[0];
        expect(decisionJumpAvailability(connection)).toMatchObject({
            enabled: false,
            kind: 'none',
            reasonKey: 'ADMINCONSOLE.PERSONAL_FIREWALL.DECISIONS.JUMP_REASON_CONNECTION_CONTEXT'
        });
        expect(buildDecisionJumpNavigationForTest(connection)).toBeNull();
        expect(buildDecisionHandoffNavigationForTest(connection)).toBeNull();
        expect(suggestedCentralRuleAction(connection)).toBeNull();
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

    it('renders German connection context wording, note and actions', async () => {
        const response = decisionResponse({
            items: [
                connectionDecisionItem({ id: 'device:1:2001', decision: 'allowed' }),
                connectionDecisionItem({ id: 'device:1:2002', layer: 'QUIC', source: 'sink-quic', decision: 'blocked' })
            ]
        });
        const mounted = mountPanel({ language: 'de', loader: vi.fn(async () => response) });
        await flushPromises();
        const content = text(mounted.wrapper);
        expect(content).toContain('Verbindung');
        expect(content).toContain('Verbindung erlaubt');
        expect(content).toContain('Verbindung blockiert oder fehlgeschlagen');
        expect(content).toContain('Verbindungsergebnis, keine Sperrregel');
        expect(content).toContain('Verbindungskontext (keine Ziel-Einstufung)');
        expect(content).toContain('Nur Kontext – keine Regelaktion');
        expect(content).toContain('TLS/QUIC-Verbindungszeilen sind nur Kontext');
        expect(content).toContain('zählen nicht zu den Entscheidungs-, Ziel- oder Teilweise-Zählern');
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
