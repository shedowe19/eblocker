import { beforeEach, describe, expect, it } from 'vitest';
import {
    ANALYSIS_CONTEXT_UNAVAILABLE_LABEL,
    analysisContextSessionKey,
    createAnalysisContextStore,
    isSafeReturnTo,
    openInDoctor,
    type AnalysisContext
} from '../settings/services/analysisContext';
import { resolveHash } from '../settings/router';
import { STATES } from '../settings/states';
import { setLocation } from './helpers';

function queryFromLocation(): URLSearchParams {
    const hash = window.location.hash;
    const index = hash.indexOf('?');
    return new URLSearchParams(index === -1 ? '' : hash.slice(index + 1));
}

describe('analysisContext store and URL sync', () => {
    beforeEach(() => {
        sessionStorage.clear();
        setLocation('/settings/#!/developer?tab=statistics&view=dns&preset=1h');
    });

    it('hydrates context from URL query and mirrors updates with history.replaceState', () => {
        setLocation('/settings/#!/developer?tab=statistics&view=dns&preset=15m'
            + '&compare=sameTimeYesterday&unit=hour&deviceId=device-1'
            + '&markerAt=2026-12-31T09%3A42%3A10Z&markerLabel=Wiedergabestart&metric=future');
        const store = createAnalysisContextStore({ scope: 'statistics' });

        store.hydrateFromUrl('statistics');

        expect(store.context).toEqual({
            range: { preset: '15m' },
            compare: 'sameTimeYesterday',
            unit: 'hour',
            deviceId: 'device-1',
            marker: { at: '2026-12-31T09:42:10Z', label: 'Wiedergabestart' }
        });
        expect(store.isUnsupported('metric')).toBe(true);
        expect(store.unavailableLabelFor('metric')).toBe(ANALYSIS_CONTEXT_UNAVAILABLE_LABEL);
        expect(store.unavailableLabelFor('metric')).toBe('nicht verfügbar');
        expect(store.isUnsupported('preset')).toBe(false);

        store.update({ compare: 'none' });

        const query = queryFromLocation();
        expect(query.get('tab')).toBe('statistics');
        expect(query.get('view')).toBe('dns');
        expect(query.get('preset')).toBe('15m');
        expect(query.get('compare')).toBe('none');
        expect(query.get('unit')).toBe('hour');
        expect(query.get('deviceId')).toBe('device-1');
        expect(query.get('markerAt')).toBe('2026-12-31T09:42:10Z');
        expect(query.get('markerLabel')).toBe('Wiedergabestart');
        expect(query.get('metric')).toBe('future');
        expect(window.location.pathname).toBe('/settings/');
    });

    it('hydrates from RouteMatch.query shape and serialises custom ranges without preset', () => {
        const store = createAnalysisContextStore({ scope: 'statistics' });
        store.hydrateFromRoute({
            query: {
                tab: 'statistics',
                view: 'dns',
                from: '2026-12-31T08:00:00Z',
                to: '2026-12-31T09:30:00Z',
                compare: 'sameTimeLastWeek',
                unit: 'minute',
                tool: 'DEVICE_ANALYSIS',
                returnTo: '/developer'
            }
        }, 'statistics');

        expect(store.context.range).toEqual({ from: '2026-12-31T08:00:00Z', to: '2026-12-31T09:30:00Z' });
        expect(store.context.compare).toBe('sameTimeLastWeek');
        expect(store.context.unit).toBe('minute');
        expect(store.unsupported).toEqual({});

        const query = store.toQuery();
        expect(query.from).toBe('2026-12-31T08:00:00Z');
        expect(query.to).toBe('2026-12-31T09:30:00Z');
        expect(query.preset).toBeUndefined();
        expect(query.tool).toBeUndefined();
        expect(query.returnTo).toBeUndefined();

        store.update({ range: { from: '2026-12-31T07:00:00Z', to: '2026-12-31T08:00:00Z' } });
        const urlQuery = queryFromLocation();
        expect(urlQuery.get('from')).toBe('2026-12-31T07:00:00Z');
        expect(urlQuery.get('to')).toBe('2026-12-31T08:00:00Z');
        expect(urlQuery.get('preset')).toBeNull();
    });

    it('keeps a sessionStorage copy per scope and restores on back or reload', () => {
        const statistics = createAnalysisContextStore({ scope: 'statistics' });
        statistics.hydrateFromQuery({ preset: '6h', deviceId: 'device-2' }, 'statistics');

        expect(sessionStorage.getItem(analysisContextSessionKey('statistics'))).not.toBeNull();
        expect(sessionStorage.getItem(analysisContextSessionKey('doctor'))).toBeNull();
        expect(sessionStorage.getItem(analysisContextSessionKey('device-analysis'))).toBeNull();

        const doctor = createAnalysisContextStore({ scope: 'doctor' });
        doctor.hydrateFromQuery({}, 'doctor');
        expect(doctor.context.range).toEqual({ preset: '1h' });
        expect(doctor.context.deviceId).toBeUndefined();

        expect(doctor.restoreFromSession('statistics')).toBe(true);
        expect(doctor.context.range).toEqual({ preset: '6h' });
        expect(doctor.context.deviceId).toBe('device-2');

        const reloaded = createAnalysisContextStore({ scope: 'statistics' });
        reloaded.hydrateFromQuery({ tab: 'statistics' }, 'statistics');
        expect(reloaded.context.range).toEqual({ preset: '6h' });
        expect(reloaded.context.deviceId).toBe('device-2');

        const deviceAnalysis = createAnalysisContextStore({ scope: 'device-analysis' });
        deviceAnalysis.hydrateFromQuery({}, 'device-analysis');
        expect(deviceAnalysis.context.range).toEqual({ preset: '1h' });
        expect(deviceAnalysis.context.deviceId).toBeUndefined();

        doctor.update({ compare: 'none' });
        expect(sessionStorage.getItem(analysisContextSessionKey('statistics'))).toContain('"preset":"6h"');
        expect(JSON.parse(sessionStorage.getItem(analysisContextSessionKey('doctor'))!).context.compare).toBe('none');
    });

    it('resets explicitly to defaults, clears URL context and session copy', () => {
        setLocation('/settings/#!/developer?tab=statistics&view=dns&preset=6h&compare=none'
            + '&markerAt=2026-12-31T09%3A42%3A10Z&metric=future');
        const store = createAnalysisContextStore({ scope: 'statistics' });
        store.hydrateFromUrl('statistics');
        expect(store.context.compare).toBe('none');
        expect(store.isUnsupported('metric')).toBe(true);

        store.reset();

        expect(store.context).toEqual({ range: { preset: '1h' }, compare: 'previous', unit: 'auto' });
        expect(store.unsupported).toEqual({});
        expect(sessionStorage.getItem(analysisContextSessionKey('statistics'))).toBeNull();
        const query = queryFromLocation();
        expect(query.get('tab')).toBe('statistics');
        expect(query.get('view')).toBe('dns');
        expect(query.get('preset')).toBe('1h');
        expect(query.get('compare')).toBe('previous');
        expect(query.get('unit')).toBe('auto');
        expect(query.get('markerAt')).toBeNull();
        expect(query.get('metric')).toBeNull();
    });

    it('preserves unsupported fields in the URL and marks them unavailable', () => {
        setLocation('/settings/#!/developer?tab=statistics&view=dns&preset=30d&future=1');
        const store = createAnalysisContextStore({ scope: 'statistics' });
        store.hydrateFromUrl('statistics');

        expect(store.context.range).toEqual({ preset: '1h' });
        expect(store.isUnsupported('preset')).toBe(true);
        expect(store.isUnsupported('future')).toBe(true);
        expect(store.unavailableLabelFor('preset')).toBe('nicht verfügbar');
        expect(store.toQuery().preset).toBe('30d');
        expect(store.toQuery().future).toBe('1');

        store.update({ compare: 'none' });
        let query = queryFromLocation();
        expect(query.get('preset')).toBe('30d');
        expect(query.get('future')).toBe('1');
        expect(query.get('compare')).toBe('none');

        store.update({ range: { preset: '6h' } });
        query = queryFromLocation();
        expect(query.get('preset')).toBe('6h');
        expect(query.get('future')).toBe('1');
        expect(store.isUnsupported('preset')).toBe(false);
        expect(store.isUnsupported('future')).toBe(true);
    });

    it('treats incomplete or invalid custom ranges as unsupported and falls back', () => {
        const store = createAnalysisContextStore({ scope: 'statistics' });
        store.hydrateFromQuery({ from: '2026-12-31T08:00:00Z', preset: '24h' }, 'statistics');
        expect(store.context.range).toEqual({ preset: '24h' });
        expect(store.isUnsupported('from')).toBe(true);

        store.hydrateFromQuery({ from: 'not-a-date', to: '2026-12-31T09:00:00Z' }, 'statistics');
        expect(store.context.range).toEqual({ preset: '1h' });
        expect(store.isUnsupported('from')).toBe(true);
        expect(store.isUnsupported('to')).toBe(true);

        store.hydrateFromQuery({ preset: '6h', from: '2026-12-31T10:00:00Z', to: '2026-12-31T09:00:00Z' }, 'statistics');
        expect(store.context.range).toEqual({ preset: '6h' });
        expect(store.isUnsupported('from')).toBe(true);
        expect(store.isUnsupported('to')).toBe(true);
    });

    it('handles marker set, hydrate and clear', () => {
        const store = createAnalysisContextStore({ scope: 'device-analysis' });
        store.hydrateFromQuery({}, 'device-analysis');
        store.update({ marker: { at: '2026-12-31T09:42:10Z', label: 'Wiedergabestart' } });

        expect(store.context.marker).toEqual({ at: '2026-12-31T09:42:10Z', label: 'Wiedergabestart' });
        let query = queryFromLocation();
        expect(query.get('markerAt')).toBe('2026-12-31T09:42:10Z');
        expect(query.get('markerLabel')).toBe('Wiedergabestart');

        store.update({ marker: null });
        expect(store.context.marker).toBeUndefined();
        query = queryFromLocation();
        expect(query.get('markerAt')).toBeNull();
        expect(query.get('markerLabel')).toBeNull();

        store.hydrateFromQuery({ markerLabel: 'orphan' }, 'device-analysis');
        expect(store.isUnsupported('markerLabel')).toBe(true);
        expect(store.context.marker).toBeUndefined();
    });

    it('validates deviceId and ignores all or omitted', () => {
        const store = createAnalysisContextStore({ scope: 'statistics' });
        store.hydrateFromQuery({ deviceId: 'all', preset: '1h' }, 'statistics');
        expect(store.context.deviceId).toBeUndefined();
        expect(store.isUnsupported('deviceId')).toBe(false);

        store.hydrateFromQuery({ deviceId: 'bad device!' }, 'statistics');
        expect(store.context.deviceId).toBeUndefined();
        expect(store.isUnsupported('deviceId')).toBe(true);

        store.update({ deviceId: 'device:010203040506' });
        expect(store.context.deviceId).toBe('device:010203040506');
        store.update({ deviceId: 'all' });
        expect(store.context.deviceId).toBeUndefined();
    });
});

describe('openInDoctor and returnTo validation', () => {
    const context: AnalysisContext = {
        range: { preset: '1h' },
        compare: 'previous',
        unit: 'auto',
        deviceId: 'device-1'
    };

    it('builds a doctor deep link with context and returnTo without auto-start', () => {
        const url = openInDoctor('DEVICE_ANALYSIS', context, {
            returnTo: '/developer?tab=statistics&view=dns&preset=1h&deviceId=device-1'
        });
        expect(url.startsWith('/settings/#!/doctor?')).toBe(true);
        expect(url).toBe('/settings/#!/doctor?view=tools&tool=DEVICE_ANALYSIS&preset=1h'
            + '&compare=previous&unit=auto&deviceId=device-1'
            + '&returnTo=%2Fdeveloper%3Ftab%3Dstatistics%26view%3Ddns%26preset%3D1h%26deviceId%3Ddevice-1');
        const params = new URLSearchParams(url.slice(url.indexOf('?') + 1));
        expect(params.get('view')).toBe('tools');
        expect(params.get('tool')).toBe('DEVICE_ANALYSIS');
        expect(params.get('preset')).toBe('1h');
        expect(params.get('deviceId')).toBe('device-1');
        expect(params.get('compare')).toBe('previous');
        expect(params.get('unit')).toBe('auto');
        expect(params.get('returnTo')).toBe('/developer?tab=statistics&view=dns&preset=1h&deviceId=device-1');
        expect(params.has('start')).toBe(false);
        const resolved = resolveHash(url.slice(url.indexOf('#')));
        expect(resolved.name).toBe(STATES.DOCTOR);
        expect(resolved.query).toMatchObject({
            view: 'tools',
            tool: 'DEVICE_ANALYSIS',
            preset: '1h',
            compare: 'previous',
            unit: 'auto',
            deviceId: 'device-1',
            returnTo: '/developer?tab=statistics&view=dns&preset=1h&deviceId=device-1'
        });
    });

    it('supports custom ranges and derives returnTo from the current location', () => {
        setLocation('/settings/#!/developer?tab=statistics&view=dns&preset=15m');
        const url = openInDoctor('DEVICE_ANALYSIS', {
            range: { from: '2026-12-31T08:00:00Z', to: '2026-12-31T09:00:00Z' },
            compare: 'none',
            unit: 'minute'
        });
        const params = new URLSearchParams(url.slice(url.indexOf('?') + 1));
        expect(params.get('from')).toBe('2026-12-31T08:00:00Z');
        expect(params.get('to')).toBe('2026-12-31T09:00:00Z');
        expect(params.get('preset')).toBeNull();
        expect(params.get('compare')).toBe('none');
        expect(params.get('unit')).toBe('minute');
        expect(params.get('deviceId')).toBeNull();
        expect(params.get('returnTo')).toBe('/settings/#!/developer?tab=statistics&view=dns&preset=15m');
    });

    it('omits unsafe returnTo values', () => {
        for (const unsafe of ['https://evil.example/x', '//evil.example/x', 'javascript:alert(1)', '/developer/../admin']) {
            const url = openInDoctor('DEVICE_ANALYSIS', context, { returnTo: unsafe });
            const params = new URLSearchParams(url.slice(url.indexOf('?') + 1));
            expect(params.get('returnTo')).toBeNull();
        }
    });

    it('accepts relative returnTo values and rejects absolute, external and traversal values', () => {
        expect(isSafeReturnTo('/developer?tab=statistics&view=dns&preset=1h')).toBe(true);
        expect(isSafeReturnTo('/settings/#!/developer?tab=statistics&view=dns')).toBe(true);
        expect(isSafeReturnTo('#!/doctor?view=tools')).toBe(true);
        expect(isSafeReturnTo('#/statistics')).toBe(true);
        expect(isSafeReturnTo('/developer?returnTo=%252Fdeveloper%253Fx%253D1')).toBe(true);

        const unsafe = [
            null,
            undefined,
            '',
            'https://evil.example/',
            'http://evil.example/developer',
            '//evil.example/developer',
            'javascript:alert(1)',
            'data:text/html,<script>alert(1)</script>',
            'developer?tab=statistics',
            '/developer/../admin',
            '/developer/..',
            '../admin',
            '/%2e%2e/admin',
            '/%2E%2E/admin',
            '/developer/%252e%252e/admin',
            '/%252525252e%252525252e/admin',
            '/%252525252E%252525252E/admin',
            '/%2525252F%2525252Fevil.example',
            '/%252525255Cevil.example',
            '/%252525252e%252525252e/evil',
            '/developer\\..\\admin',
            '/developer\u0000evil',
            '/developer\n/admin',
            '/developer\t/admin',
            '/' + 'a'.repeat(2049)
        ];
        for (const value of unsafe) {
            expect(isSafeReturnTo(value), String(value)).toBe(false);
        }
    });
});
