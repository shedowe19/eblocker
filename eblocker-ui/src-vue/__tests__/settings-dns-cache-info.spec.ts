import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick } from 'vue';
import SettingsApp from '../settings/App.vue';
import { createMockFetch, setLocation, setWindowWidth, type MockHandler, type MockResponseSpec } from './helpers';
import { makeSettingsRoutes, settingsFallback, settleSettings, type SettingsRouteOptions } from './settings-helpers';

const CACHE_INFO = {
    available: true,
    hits: 75,
    misses: 25,
    totalLookups: 100,
    hitRate: 75.0,
    windowStart: 1767000000000,
    windowEnd: 1767003600000,
    lastFlush: 1767001000000,
    lastRestart: 1766990000000,
    restarts: 2,
    flushes: 1,
    localZones: [
        { zone: 'fritz.box', hits: 4, errors: 1, latencyCount: 5, latencyMsSum: 25, latencyMsAvg: 5.0 }
    ],
    upstream: {
        from: 1766990000,
        to: 1767003600,
        nameServerStats: [
            {
                nameServer: '9.9.9.9', valid: 10, invalid: 0, error: 2, timeout: 1,
                responseTimeAverage: 15, responseTimeMedian: 12, responseTimeMin: 5, responseTimeMax: 30,
                reliabilityRating: 'HIGH', responseTimeRating: 'FAST', rating: 'GOOD'
            }
        ]
    }
};

describe('Settings DNS firewall cache information', () => {
    let wrapper: VueWrapper | undefined;

    beforeEach(() => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(2026, 11, 18, 12, 0, 0));
        setWindowWidth(1300);
        vi.spyOn(console, 'info').mockImplementation(() => undefined);
        vi.spyOn(console, 'warn').mockImplementation(() => undefined);
        vi.spyOn(console, 'error').mockImplementation(() => undefined);
        vi.spyOn(console, 'debug').mockImplementation(() => undefined);
    });

    afterEach(() => {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        vi.useRealTimers();
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
        localStorage.clear();
        sessionStorage.clear();
        setLocation('/settings/');
        document.body.innerHTML = '';
    });

    async function start(routes: Record<string, MockHandler | MockResponseSpec>, extra: SettingsRouteOptions = {}) {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        setLocation('/settings/#!/dns/status');
        const mock = createMockFetch({ ...makeSettingsRoutes(extra), ...routes }, settingsFallback);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp, { attachTo: document.body });
        await settleSettings();
        return mock;
    }

    it('shows cache hits, misses, hit rate, window, confirmed flush, restarts and separate resolver/local-zone info', async () => {
        const mock = await start({
            'GET /api/adminconsole/dns/cache/info': { body: CACHE_INFO },
            'GET /api/adminconsole/dns/stats?hours=24': { body: { nameServerStats: [] } }
        });
        const cache = wrapper!.find('.settings-dns-cache');
        expect(mock.count('GET', '/api/adminconsole/dns/cache/info')).toBe(1);
        expect(cache.find('.dns-cache-hits').text()).toBe('75');
        expect(cache.find('.dns-cache-misses').text()).toBe('25');
        expect(cache.find('.dns-cache-hit-rate').text()).toBe('75.0 %');
        expect(cache.find('.dns-cache-window').text()).not.toBe('No data');
        expect(cache.find('.dns-cache-last-flush').text()).not.toBe('No data');
        expect(cache.find('.dns-cache-restarts').text()).toContain('2');
        expect(cache.find('.dns-cache-resolver-response').text()).toBe('12 ms');
        expect(cache.find('.dns-cache-resolver-reliability').text()).toBe('high');
        expect(cache.find('.dns-cache-resolver-errors').text()).toBe('2');
        expect(cache.find('.dns-cache-resolver-timeouts').text()).toBe('1');
        expect(cache.find('.settings-dns-cache-local-zones').text()).toContain('Zones: 1, hits: 4, errors: 1');
        expect(cache.find('.settings-dns-cache-upstream').text()).toContain('Resolvers: 1, valid responses: 10');
        expect(cache.find('.dns-cache-open-resolver').text()).toBe('Open resolver statistics');
        expect(cache.find('.dns-cache-open-local-zones').text()).toBe('Open local zones');

        // Links navigate to resolver statistics / local zones pages.
        await wrapper!.get('.dns-cache-open-local-zones').trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/dns/localzones');
    });

    it('shows "No data" without lookups, German "Keine Daten", and reloads after confirmed flush', async () => {
        let info: Record<string, any> = {
            available: false, hits: 0, misses: 0, totalLookups: 0, hitRate: null,
            windowStart: null, windowEnd: null, lastFlush: null, lastRestart: null, restarts: 0, flushes: 0,
            localZones: [], upstream: null
        };
        const mock = await start({
            'GET /api/adminconsole/dns/cache/info': () => ({ body: info }),
            'DELETE /api/adminconsole/dns/cache': () => {
                info = { ...CACHE_INFO, lastFlush: 1767005000000 };
                return { body: {} };
            },
            'GET /api/adminconsole/dns/stats?hours=24': { body: { nameServerStats: [] } }
        });
        let cache = wrapper!.find('.settings-dns-cache');
        expect(cache.find('.dns-cache-hits').text()).toBe('No data');
        expect(cache.find('.dns-cache-misses').text()).toBe('No data');
        expect(cache.find('.dns-cache-hit-rate').text()).toBe('No data');
        expect(cache.find('.dns-cache-resolver-response').text()).toBe('No data');
        expect(cache.find('.settings-dns-cache-local-zones').text()).toContain('No data');
        expect(cache.find('.settings-dns-cache-upstream').text()).toContain('No data');

        const flush = cache.findAll('button').find((button) => button.text().includes('Empty DNS Cache'))!;
        await flush.trigger('click');
        await settleSettings();
        expect(mock.count('DELETE', '/api/adminconsole/dns/cache')).toBe(1);
        expect(mock.count('GET', '/api/adminconsole/dns/cache/info')).toBe(2);
        cache = wrapper!.find('.settings-dns-cache');
        expect(cache.find('.dns-cache-hits').text()).toBe('75');
        expect(cache.find('.dns-cache-last-flush').text()).not.toBe('No data');

        // German view displays "Keine Daten" when there are no lookups.
        await start({
            'GET /api/adminconsole/dns/cache/info': { body: { available: false, hits: 0, misses: 0, totalLookups: 0, localZones: [] } },
            'GET /api/adminconsole/dns/stats?hours=24': { body: { nameServerStats: [] } }
        }, { localeLanguage: 'de' });
        cache = wrapper!.find('.settings-dns-cache');
        expect(cache.find('.dns-cache-hits').text()).toBe('Keine Daten');
        expect(cache.find('.dns-cache-hit-rate').text()).toBe('Keine Daten');
        expect(cache.text()).toContain('Letzte bestätigte Leerung');
        expect(cache.text()).toContain('Neustarts');
    });
});
