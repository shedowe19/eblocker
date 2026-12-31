import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick } from 'vue';
import DashboardApp from '../dashboard/App.vue';
import { createMockFetch, setLocation, setWindowWidth, type MockHandler, type MockResponseSpec } from './helpers';
import { makeDashboardRoutes, settleDashboard, type DashboardRouteOptions } from './dashboard-helpers';

const RECORDER_URL = 'GET /api/dashboard/domain/recorder/1';
const LONG_DOMAIN = 'very-long-' + 'subdomain.'.repeat(16) + 'example.com';

describe('Dashboard device firewall partial-block explanation and counters', () => {
    let wrapper: VueWrapper | undefined;

    beforeEach(() => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(2026, 11, 18, 12, 0, 0));
        setLocation('/dashboard/#!/main');
        setWindowWidth(1300);
        vi.spyOn(console, 'error').mockImplementation(() => undefined);
        vi.spyOn(console, 'warn').mockImplementation(() => undefined);
    });

    afterEach(() => {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        vi.useRealTimers();
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
        setLocation('/dashboard/');
        setWindowWidth(1024);
        document.body.innerHTML = '';
        localStorage.clear();
        sessionStorage.clear();
    });

    async function start(domains: Record<string, any>, language: 'en' | 'de' = 'en') {
        const base = makeDashboardRoutes({
            cards: ['DEVICE_FIREWALL'],
            language,
            extraRoutes: { [RECORDER_URL]: { body: domains } }
        } as DashboardRouteOptions);
        const mock = createMockFetch(base as Record<string, MockHandler | MockResponseSpec>);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(DashboardApp);
        await settleDashboard();
        return mock;
    }

    it('explains the example without adding counters, separates last DNS status and expands long domains', async () => {
        await start({
            'tracker.example': { count: 10, blocked: false, patternBlocked: 3, patternPassed: 5 },
            'allowed.example': { count: 4, blocked: false },
            [LONG_DOMAIN]: { count: 2, blocked: false, patternBlocked: 0, patternPassed: 0 }
        });
        const card = wrapper!.find('.dashboard-card-wrapper#DEVICE_FIREWALL');
        const help = card.find('.firewall-partial-explanation');
        expect(help.exists()).toBe(true);
        expect(help.text()).toContain('10 DNS queries and 8 pattern decisions – 3 blocked and 5 allowed');
        expect(help.text()).toContain('not added together');
        expect(help.text()).toContain('last DNS status');

        const partialRow = card.findAll('.recorded-domain-row').find((row) => row.text().includes('tracker.example'))!;
        expect(partialRow.find('.domain-count').text()).toBe('10 DNS');
        expect(partialRow.find('.domain-pattern-counts').text()).toBe('Pattern: 3 blocked, 5 allowed');
        expect(partialRow.find('.domain-last-dns').text()).toBe('Last DNS status: allowed');
        expect(partialRow.text()).not.toContain('18');

        // Missing pattern data: individual causes are not invented, last DNS status is still shown separately.
        const allowedRow = card.findAll('.recorded-domain-row').find((row) => row.text().includes('allowed.example'))!;
        expect(allowedRow.find('.domain-count').text()).toBe('4 DNS');
        expect(allowedRow.find('.domain-pattern-counts').exists()).toBe(false);
        expect(allowedRow.find('.domain-last-dns').text()).toBe('Last DNS status: allowed');

        // Long domain names are buttons that can be expanded on touch devices.
        const longButton = card.findAll('.domain-name').find((button) => button.text() === LONG_DOMAIN)!;
        expect(longButton.element.tagName).toBe('BUTTON');
        expect(longButton.attributes('aria-expanded')).toBe('false');
        await longButton.trigger('click');
        await nextTick();
        expect(longButton.attributes('aria-expanded')).toBe('true');
        expect(longButton.classes()).toContain('domain-expanded');
        expect(longButton.attributes('title')).toBe(LONG_DOMAIN);

        // Legend hint also clarifies the meaning.
        await card.findAll('button').find((button) => button.text().includes('Show legend'))!.trigger('click');
        await nextTick();
        expect(card.find('.firewall-legend').text()).toContain('not a percentage');
    });

    it('shows the German explanation and example', async () => {
        await start({
            'tracker.example': { count: 10, blocked: false, patternBlocked: 3, patternPassed: 5 }
        }, 'de');
        const card = wrapper!.find('.dashboard-card-wrapper#DEVICE_FIREWALL');
        expect(card.find('.firewall-partial-explanation').text()).toContain('10 DNS-Anfragen und 8 Musterentscheidungen – 3 blockiert und 5 durchgelassen');
        const row = card.findAll('.recorded-domain-row').find((entry) => entry.text().includes('tracker.example'))!;
        expect(row.find('.domain-count').text()).toBe('10 DNS');
        expect(row.find('.domain-pattern-counts').text()).toBe('Muster: 3 blockiert, 5 durchgelassen');
        expect(row.find('.domain-last-dns').text()).toBe('Letzter DNS-Status: erlaubt');
    });
});
