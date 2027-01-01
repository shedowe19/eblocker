import { describe, expect, it, vi } from 'vitest';
import { ApiError } from '../shared/api/http';
import { AdminApiClient } from '../settings/services/AdminApi';
import {
    STATISTICS_BASE_PATH,
    StatisticsService,
    buildStatisticsQuery,
    isStatisticsAborted,
    isStatisticsInactiveError,
    isStatisticsView,
    statisticsEndpoint,
    statisticsErrorKey,
    statisticsRequestPath
} from '../settings/services/statistics';
import type { AnalysisContext } from '../settings/services/analysisContext';
import { createMockFetch, settle } from './helpers';
import { overviewResponse } from './statistics-test-helpers';

function makeLogger() {
    return { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
}

const DEFAULT_CONTEXT: AnalysisContext = {
    range: { preset: '1h' },
    compare: 'previous',
    unit: 'auto'
};

describe('statistics query building', () => {
    it('builds only the six API context keys and strips UI-only route keys and markers', () => {
        const query = buildStatisticsQuery({
            range: { preset: '6h' },
            compare: 'sameTimeYesterday',
            unit: 'hour',
            deviceId: 'device:1',
            marker: { at: '2026-12-31T09:42:10Z', label: 'playback' }
        });
        const params = new URLSearchParams(query);
        expect(Array.from(params.keys()).sort()).toEqual(['compare', 'deviceId', 'preset', 'unit']);
        expect(params.get('preset')).toBe('6h');
        expect(params.get('compare')).toBe('sameTimeYesterday');
        expect(params.get('unit')).toBe('hour');
        expect(params.get('deviceId')).toBe('device:1');
        expect(query).not.toContain('tab');
        expect(query).not.toContain('view');
        expect(query).not.toContain('marker');
    });

    it('uses from/to for custom ranges and omits preset', () => {
        const query = buildStatisticsQuery({
            range: { from: '2027-01-01T08:00:00Z', to: '2027-01-01T09:30:00+01:00' },
            compare: 'none',
            unit: 'minute'
        });
        const params = new URLSearchParams(query);
        expect(params.get('from')).toBe('2027-01-01T08:00:00Z');
        expect(params.get('to')).toBe('2027-01-01T09:30:00+01:00');
        expect(params.get('preset')).toBeNull();
        expect(params.get('compare')).toBe('none');
        expect(params.get('unit')).toBe('minute');
        expect(params.get('deviceId')).toBeNull();
    });

    it('builds request paths for all seven endpoints', () => {
        const views = ['overview', 'devices', 'dns', 'firewall', 'https', 'vpn-tor', 'system'] as const;
        views.forEach((view) => {
            expect(isStatisticsView(view)).toBe(true);
            expect(statisticsEndpoint(view)).toBe(STATISTICS_BASE_PATH + '/' + view);
            const path = statisticsRequestPath(view, DEFAULT_CONTEXT);
            expect(path.startsWith(STATISTICS_BASE_PATH + '/' + view + '?')).toBe(true);
            expect(path).toContain('preset=1h');
            expect(path).toContain('compare=previous');
            expect(path).toContain('unit=auto');
        });
        expect(isStatisticsView('unknown')).toBe(false);
    });
});

describe('statistics service errors', () => {
    it('maps backend error keys to localized statistics error keys', () => {
        expect(statisticsErrorKey(new ApiError(400, 'Bad Request', 'adminconsole.statistics.error.invalidRequest')))
            .toBe('ADMINCONSOLE.DEVELOPER.STATISTICS.ERROR.INVALID_REQUEST');
        expect(statisticsErrorKey(new ApiError(413, 'Payload Too Large', 'adminconsole.statistics.error.requestTooLarge')))
            .toBe('ADMINCONSOLE.DEVELOPER.STATISTICS.ERROR.REQUEST_TOO_LARGE');
        expect(statisticsErrorKey(new ApiError(400, 'Bad Request', 'adminconsole.diagnostics.error.invalidContext')))
            .toBe('ADMINCONSOLE.DEVELOPER.STATISTICS.ERROR.INVALID_CONTEXT');
        expect(statisticsErrorKey(new ApiError(400, 'Bad Request', { error: 'adminconsole.diagnostics.error.invalidDevice' })))
            .toBe('ADMINCONSOLE.DEVELOPER.STATISTICS.ERROR.INVALID_DEVICE');
        expect(statisticsErrorKey(new ApiError(400, 'Bad Request', 'adminconsole.diagnostics.error.rangeUnavailable')))
            .toBe('ADMINCONSOLE.DEVELOPER.STATISTICS.ERROR.RANGE_UNAVAILABLE');
        expect(statisticsErrorKey(new ApiError(0, 'timeout', undefined)))
            .toBe('ADMINCONSOLE.DEVELOPER.STATISTICS.ERROR.NETWORK');
        expect(statisticsErrorKey(new Error('boom')))
            .toBe('ADMINCONSOLE.DEVELOPER.STATISTICS.ERROR.UNKNOWN');
        expect(statisticsErrorKey(new ApiError(403, 'Forbidden', 'adminconsole.developer.error.inactive')))
            .toBe('ADMINCONSOLE.DEVELOPER.STATISTICS.ERROR.INACTIVE');
    });

    it('detects developer mode inactive 403 responses', () => {
        expect(isStatisticsInactiveError(new ApiError(403, 'Forbidden', 'adminconsole.developer.error.inactive'))).toBe(true);
        expect(isStatisticsInactiveError(new ApiError(403, 'Forbidden', { error: 'adminconsole.developer.error.inactive' }))).toBe(true);
        expect(isStatisticsInactiveError(new ApiError(403, 'Forbidden', null))).toBe(true);
        expect(isStatisticsInactiveError(new ApiError(400, 'Bad Request', 'adminconsole.statistics.error.invalidRequest'))).toBe(false);
        expect(isStatisticsInactiveError(new ApiError(403, 'Forbidden', 'some.other.error'))).toBe(false);
    });

    it('recognizes aborted requests', () => {
        expect(isStatisticsAborted(new ApiError(0, 'aborted', undefined))).toBe(true);
        expect(isStatisticsAborted(new ApiError(0, 'timeout', undefined))).toBe(false);
        expect(isStatisticsAborted(new Error('network'))).toBe(false);
    });
});

describe('StatisticsService', () => {
    it('fetches each endpoint with the admin token and context query', async () => {
        const mock = createMockFetch({
            ['GET ' + statisticsRequestPath('overview', DEFAULT_CONTEXT)]: { body: overviewResponse() }
        });
        const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
        const service = new StatisticsService(api, makeLogger() as any);

        const response = await service.getOverview(DEFAULT_CONTEXT);
        expect(response.data.kpis).toHaveLength(3);
        const request = mock.find('GET', statisticsRequestPath('overview', DEFAULT_CONTEXT))[0];
        expect(request.headers.get('Authorization')).toBe('Bearer admin-jwt');
    });

    it('aborts stale requests with AbortController and ignores late results', async () => {
        let resolveFetch: ((value: any) => void) | undefined;
        let receivedSignal: AbortSignal | undefined;
        const fetchFn = vi.fn((_url: string, init?: RequestInit) => {
            receivedSignal = init?.signal as AbortSignal;
            return new Promise((resolve) => {
                resolveFetch = resolve;
            });
        });
        const api = new AdminApiClient(() => 'admin-jwt', fetchFn as any);
        const service = new StatisticsService(api, makeLogger() as any);
        const controller = new AbortController();
        const promise = service.getOverview(DEFAULT_CONTEXT, controller.signal);
        expect(receivedSignal?.aborted).toBe(false);
        controller.abort();
        await expect(promise).rejects.toMatchObject({ status: 0, statusText: 'aborted' });
        expect(receivedSignal?.aborted).toBe(true);
        // Late resolution must not create unhandled errors.
        resolveFetch?.({ ok: true, status: 200, statusText: 'OK', headers: new Headers(), text: async () => '{}' });
        await settle(2);
    });

    it('does not start a request when the supplied signal is already aborted', async () => {
        const mock = createMockFetch({});
        const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
        const service = new StatisticsService(api, makeLogger() as any);
        const controller = new AbortController();
        controller.abort();
        await expect(service.getDns(DEFAULT_CONTEXT, controller.signal)).rejects.toMatchObject({
            status: 0,
            statusText: 'aborted'
        });
        expect(mock.requests).toHaveLength(0);
    });

    it('loads all seven panels in parallel', async () => {
        const routes: Record<string, any> = {
            ['GET ' + statisticsRequestPath('overview', DEFAULT_CONTEXT)]: { body: overviewResponse() },
            ['GET ' + statisticsRequestPath('devices', DEFAULT_CONTEXT)]: { body: { context: overviewResponse().context, sources: [], devices: [] } },
            ['GET ' + statisticsRequestPath('dns', DEFAULT_CONTEXT)]: { body: { context: overviewResponse().context, sources: [], resolvers: [] } },
            ['GET ' + statisticsRequestPath('firewall', DEFAULT_CONTEXT)]: { body: { context: overviewResponse().context, sources: [] } },
            ['GET ' + statisticsRequestPath('https', DEFAULT_CONTEXT)]: { body: { context: overviewResponse().context, sources: [], categories: [] } },
            ['GET ' + statisticsRequestPath('vpn-tor', DEFAULT_CONTEXT)]: { body: { context: overviewResponse().context, sources: [], tor: {} } },
            ['GET ' + statisticsRequestPath('system', DEFAULT_CONTEXT)]: { body: { context: overviewResponse().context, sources: [] } }
        };
        const mock = createMockFetch(routes);
        const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
        const service = new StatisticsService(api, makeLogger() as any);
        const views = ['overview', 'devices', 'dns', 'firewall', 'https', 'vpn-tor', 'system'] as const;
        const results = await Promise.all(views.map((view) => service.getPanel(view, DEFAULT_CONTEXT)));
        expect(results).toHaveLength(7);
        expect(mock.requests).toHaveLength(7);
    });
});
