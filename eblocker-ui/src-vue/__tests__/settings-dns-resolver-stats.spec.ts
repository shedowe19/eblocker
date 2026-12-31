import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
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
    localZones: [],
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

describe('Settings DNS resolver statistics focus and mobile server metrics', () => {
    let wrapper: VueWrapper | undefined;
    let originalScrollIntoView: typeof HTMLElement.prototype.scrollIntoView | undefined;

    beforeEach(() => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(2026, 11, 18, 12, 0, 0));
        setWindowWidth(1300);
        vi.spyOn(console, 'info').mockImplementation(() => undefined);
        vi.spyOn(console, 'warn').mockImplementation(() => undefined);
        vi.spyOn(console, 'error').mockImplementation(() => undefined);
        vi.spyOn(console, 'debug').mockImplementation(() => undefined);
        originalScrollIntoView = HTMLElement.prototype.scrollIntoView;
    });

    afterEach(() => {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        if (originalScrollIntoView) {
            HTMLElement.prototype.scrollIntoView = originalScrollIntoView;
        } else {
            delete (HTMLElement.prototype as { scrollIntoView?: unknown }).scrollIntoView;
        }
        vi.useRealTimers();
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
        localStorage.clear();
        sessionStorage.clear();
        setLocation('/settings/');
        document.body.innerHTML = '';
    });

    function stubReducedMotion(reduced: boolean): void {
        vi.stubGlobal('matchMedia', vi.fn((query: string) => ({
            matches: reduced && query === '(prefers-reduced-motion: reduce)',
            media: query,
            onchange: null,
            addListener: vi.fn(),
            removeListener: vi.fn(),
            addEventListener: vi.fn(),
            removeEventListener: vi.fn(),
            dispatchEvent: vi.fn()
        })));
    }

    async function start(
        hash: string,
        routes: Record<string, MockHandler | MockResponseSpec>,
        extra: SettingsRouteOptions = {}
    ) {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        setLocation('/settings/' + hash);
        const mock = createMockFetch({ ...makeSettingsRoutes(extra), ...routes }, settingsFallback);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp, { attachTo: document.body });
        await settleSettings();
        return mock;
    }

    it('focuses and scrolls to the inline resolver statistics without leaving the page', async () => {
        const scrollIntoView = vi.fn();
        Object.defineProperty(HTMLElement.prototype, 'scrollIntoView', {
            configurable: true,
            writable: true,
            value: scrollIntoView
        });
        stubReducedMotion(false);

        await start('#!/dns/status', {
            'GET /api/adminconsole/dns/cache/info': { body: CACHE_INFO },
            'GET /api/adminconsole/dns/stats?hours=24': { body: { nameServerStats: CACHE_INFO.upstream.nameServerStats } }
        });

        const button = wrapper!.get('.dns-cache-open-resolver');
        const section = wrapper!.get('#dns-cache-resolver-stats');
        const heading = wrapper!.get('.dns-cache-resolver-heading');
        expect(section.classes()).toContain('settings-dns-cache-resolver');
        expect(button.attributes('aria-controls')).toBe('dns-cache-resolver-stats');
        expect(heading.attributes('tabindex')).toBe('-1');
        expect(section.find('.dns-cache-resolver-response').text()).toBe('12 ms');

        await button.trigger('click');
        expect(window.location.hash).toBe('#!/dns/status');
        expect(wrapper!.find('.settings-dns-cache-resolver').exists()).toBe(true);
        expect(scrollIntoView).toHaveBeenCalledTimes(1);
        expect(scrollIntoView.mock.contexts[0]).toBe(section.element);
        expect(scrollIntoView).toHaveBeenCalledWith({ behavior: 'smooth', block: 'start' });
        expect(document.activeElement).toBe(heading.element);

        stubReducedMotion(true);
        await button.trigger('click');
        expect(scrollIntoView).toHaveBeenLastCalledWith({ behavior: 'auto', block: 'start' });
        expect(document.activeElement).toBe(heading.element);
        expect(window.location.hash).toBe('#!/dns/status');
    });

    it('renders response time and reliability for the desktop table and the mobile server cards', async () => {
        const servers = ['9.9.9.9', '149.112.112.112'];
        await start('#!/dns/server', {
            'GET /api/adminconsole/dns/config/resolvers': {
                body: {
                    defaultResolver: 'custom',
                    customResolverMode: 'given',
                    nameServers: servers,
                    customNameServers: servers,
                    dhcpNameServers: ['192.168.3.1']
                }
            },
            'GET /api/adminconsole/dns/stats?hours=24': {
                body: {
                    nameServerStats: [
                        {
                            nameServer: '9.9.9.9',
                            rating: 'GOOD',
                            responseTimeRating: 'FAST',
                            reliabilityRating: 'HIGH'
                        }
                    ]
                }
            }
        });

        const view = wrapper!.get('.settings-dns-server');
        const headers = view.findAll('.settings-dns-server-table thead th');
        expect(headers.some((header) => header.classes().includes('hide-sm'))).toBe(false);
        expect(view.find('.settings-dns-server-table .hide-sm').exists()).toBe(false);
        expect(headers.map((header) => header.text())).toEqual(['', 'Order', 'Server', 'Response Time', 'Reliability', 'Rating']);
        expect(view.get('.settings-dns-server-table .settings-dns-server-response-time').text()).toBe('fast');
        expect(view.get('.settings-dns-server-table .settings-dns-server-reliability').text()).toBe('high');

        const cards = view.findAll('.settings-dns-server-mobile-card');
        expect(cards).toHaveLength(2);
        expect(cards[0].text()).toContain('9.9.9.9');
        expect(cards[0].get('.settings-dns-server-mobile-response-time').text()).toBe('fast');
        expect(cards[0].get('.settings-dns-server-mobile-reliability').text()).toBe('high');
        expect(cards[0].get('.settings-dns-server-mobile-rating').text()).toBe('GOOD');
        expect(cards[0].findAll('.settings-dns-server-mobile-metric dt').map((label) => label.text()))
            .toEqual(['Response Time', 'Reliability', 'Rating']);
        expect(cards[1].text()).toContain('149.112.112.112');
        expect(cards[1].get('.settings-dns-server-mobile-response-time').text()).toBe('-');
        expect(cards[1].get('.settings-dns-server-mobile-reliability').text()).toBe('-');

        await view.get('input[type="search"]').setValue('149.112');
        expect(view.findAll('.settings-dns-server-table tbody tr')).toHaveLength(1);
        expect(view.findAll('.settings-dns-server-mobile-card')).toHaveLength(1);
        expect(view.get('.settings-dns-server-mobile-card').text()).toContain('149.112.112.112');
    });
});
