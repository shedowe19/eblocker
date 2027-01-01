import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick } from 'vue';
import DeveloperPage from '../settings/components/pages/DeveloperPage.vue';
import {
    devicesResponse,
    dnsResponse,
    firewallResponse,
    httpsResponse,
    makeStatisticsTestContext,
    overviewResponse,
    provideSettings,
    systemResponse,
    vpnTorResponse
} from './statistics-test-helpers';
import { StatisticsService } from '../settings/services/statistics';
import { AdminApiClient } from '../settings/services/AdminApi';
import { createMockFetch, setLocation, settle } from './helpers';

function fixtureForUrl(url: string, overrides: Record<string, any> = {}): Record<string, any> {
    const path = url.split('?')[0];
    switch (path) {
        case '/api/adminconsole/developer/statistics/overview':
            return { body: overviewResponse(overrides.overview || {}) };
        case '/api/adminconsole/developer/statistics/devices':
            return { body: devicesResponse(overrides.devices || {}) };
        case '/api/adminconsole/developer/statistics/dns':
            return { body: dnsResponse(overrides.dns || {}) };
        case '/api/adminconsole/developer/statistics/firewall':
            return { body: firewallResponse(overrides.firewall || {}) };
        case '/api/adminconsole/developer/statistics/https':
            return { body: httpsResponse(overrides.https || {}) };
        case '/api/adminconsole/developer/statistics/vpn-tor':
            return { body: vpnTorResponse(overrides.vpnTor || {}) };
        case '/api/adminconsole/developer/statistics/system':
            return { body: systemResponse(overrides.system || {}) };
        default:
            return { status: 404, body: 'not found' };
    }
}

function statisticsRequests(mock: { requests: Array<{ url: string }> }): string[] {
    return mock.requests
        .map((request) => request.url)
        .filter((url) => url.startsWith('/api/adminconsole/developer/statistics/'));
}

function queryOfLocation(): URLSearchParams {
    const hash = window.location.hash;
    const index = hash.indexOf('?');
    return new URLSearchParams(index === -1 ? '' : hash.slice(index + 1));
}

function mountPage(options: {
    language?: 'en' | 'de';
    developerActive?: boolean;
    fallback?: any;
    routes?: Record<string, any>;
    routerQuery?: Record<string, string>;
} = {}) {
    const testCtx = makeStatisticsTestContext({
        language: options.language || 'en',
        developerActive: options.developerActive,
        fallback: options.fallback || ((request: any) => fixtureForUrl(request.url)),
        routes: options.routes,
        routerQuery: options.routerQuery
    });
    const wrapper = mount(DeveloperPage, {
        global: provideSettings(testCtx.ctx),
        attachTo: document.body
    });
    return { wrapper, ...testCtx };
}

let wrapper: VueWrapper | undefined;
beforeEach(() => {
    sessionStorage.clear();
    setLocation('/settings/#!/developer');
});
afterEach(() => {
    wrapper?.unmount();
    wrapper = undefined;
    vi.restoreAllMocks();
    document.body.innerHTML = '';
    sessionStorage.clear();
});

describe('DeveloperPage statistics tab integration', () => {
    it('renders the Statistics tab, mounts the hub and fetches all seven panels in parallel without polling', async () => {
        setLocation('/settings/#!/developer?tab=statistics&view=overview&preset=1h');
        const mounted = mountPage();
        wrapper = mounted.wrapper;
        await settle();

        const outerTabs = wrapper.findAll('.settings-developer-header + .settings-tab-container > .settings-tabs > [role="tab"]');
        expect(outerTabs.map((tab) => tab.text().trim())).toEqual([
            'Access', 'Logs & Debug', 'Services', 'Certificates', 'Tools', 'WireGuard', 'Statistics'
        ]);
        expect(wrapper.find('.settings-statistics-hub').exists()).toBe(true);
        expect(wrapper.get('#developer-tab-statistics').attributes('aria-selected')).toBe('true');
        const subtab = wrapper.get('#statistics-subtab-overview');
        expect(subtab.attributes('aria-selected')).toBe('true');
        expect(subtab.attributes('aria-controls')).toBe('statistics-panel-overview');
        expect(wrapper.get('#statistics-panel-overview').attributes('role')).toBe('tabpanel');

        const urls = statisticsRequests(mounted.mock);
        expect(urls).toHaveLength(7);
        ['overview', 'devices', 'dns', 'firewall', 'https', 'vpn-tor', 'system'].forEach((view) => {
            expect(urls.some((url) => url.startsWith('/api/adminconsole/developer/statistics/' + view + '?'))).toBe(true);
        });
        const overviewUrl = urls.find((url) => url.includes('/overview?'))!;
        const query = new URLSearchParams(overviewUrl.split('?')[1]);
        expect(Array.from(query.keys()).sort()).toEqual(['compare', 'preset', 'unit']);
        expect(query.get('preset')).toBe('1h');
        expect(query.get('compare')).toBe('previous');
        expect(query.get('unit')).toBe('auto');
        expect(wrapper.get('[data-kpi-id="dns.queries"]').text()).toContain('120');

        // No default polling.
        await settle(40);
        expect(statisticsRequests(mounted.mock)).toHaveLength(7);
    });

    it('round-trips URL context, keeps it across subtab and page switches, and shows unsupported fields as not available', async () => {
        setLocation('/settings/#!/developer?tab=statistics&view=dns&preset=6h&compare=sameTimeYesterday&unit=hour&deviceId=device:1&metric=future');
        const mounted = mountPage({ language: 'de' });
        wrapper = mounted.wrapper;
        await settle();

        expect(wrapper.get('#statistics-subtab-dns').attributes('aria-selected')).toBe('true');
        expect(wrapper.find('#statistics-panel-dns').exists()).toBe(true);
        expect((wrapper.get('#analysis-toolbar-range').element as HTMLSelectElement).value).toBe('6h');
        expect((wrapper.get('#analysis-toolbar-compare').element as HTMLSelectElement).value).toBe('sameTimeYesterday');
        expect((wrapper.get('#analysis-toolbar-unit').element as HTMLSelectElement).value).toBe('hour');
        expect((wrapper.get('#analysis-toolbar-device').element as HTMLSelectElement).value).toBe('device:1');
        expect(wrapper.get('#analysis-toolbar-device').text()).toContain('Living Room');
        expect(wrapper.text()).toContain('nicht verfügbar');
        expect(wrapper.find('[data-unsupported-field="metric"]').exists()).toBe(true);
        let query = queryOfLocation();
        expect(query.get('metric')).toBe('future');
        expect(query.get('tab')).toBe('statistics');
        expect(query.get('view')).toBe('dns');

        const dnsRequest = statisticsRequests(mounted.mock).find((url) => url.includes('/dns?'))!;
        const apiQuery = new URLSearchParams(dnsRequest.split('?')[1]);
        expect(apiQuery.get('preset')).toBe('6h');
        expect(apiQuery.get('compare')).toBe('sameTimeYesterday');
        expect(apiQuery.get('unit')).toBe('hour');
        expect(apiQuery.get('deviceId')).toBe('device:1');
        expect(Array.from(apiQuery.keys()).sort()).toEqual(['compare', 'deviceId', 'preset', 'unit']);

        // Subtab switch keeps context and updates URL view.
        await wrapper.get('#statistics-subtab-firewall').trigger('click');
        await nextTick();
        expect(wrapper.find('#statistics-panel-firewall').exists()).toBe(true);
        expect(wrapper.get('#statistics-subtab-firewall').attributes('aria-selected')).toBe('true');
        query = queryOfLocation();
        expect(query.get('view')).toBe('firewall');
        expect(query.get('preset')).toBe('6h');
        expect(query.get('compare')).toBe('sameTimeYesterday');
        expect(query.get('unit')).toBe('hour');
        expect(query.get('deviceId')).toBe('device:1');
        expect(query.get('metric')).toBe('future');
        expect(statisticsRequests(mounted.mock)).toHaveLength(7);

        // Switching to another Developer tab removes tab/view but keeps context; coming back restores subtab and context.
        await wrapper.get('#developer-tab-access').trigger('click');
        await nextTick();
        query = queryOfLocation();
        expect(query.get('tab')).toBeNull();
        expect(query.get('view')).toBeNull();
        expect(query.get('preset')).toBe('6h');
        expect(wrapper.find('.settings-developer-access').exists()).toBe(true);
        expect(wrapper.find('.settings-statistics-hub').exists()).toBe(false);

        await wrapper.get('#developer-tab-statistics').trigger('click');
        await settle();
        expect(wrapper.find('.settings-statistics-hub').exists()).toBe(true);
        expect(wrapper.get('#statistics-subtab-firewall').attributes('aria-selected')).toBe('true');
        expect((wrapper.get('#analysis-toolbar-range').element as HTMLSelectElement).value).toBe('6h');
        expect((wrapper.get('#analysis-toolbar-device').element as HTMLSelectElement).value).toBe('device:1');
        expect(queryOfLocation().get('metric')).toBe('future');
        expect(statisticsRequests(mounted.mock)).toHaveLength(14);
    });

    it('does not resurrect a cleared device filter from stale router query after reload/deep-link', async () => {
        const initialQuery = {
            tab: 'statistics', view: 'overview', deviceId: 'device:1', preset: '1h',
            compare: 'previous', unit: 'auto', unrelated: 'keep'
        };
        setLocation('/settings/#!/developer?tab=statistics&view=overview&deviceId=device%3A1&preset=1h&compare=previous&unit=auto&unrelated=keep');
        const mounted = mountPage({ routerQuery: initialQuery });
        wrapper = mounted.wrapper;
        await settle();
        expect(queryOfLocation().get('deviceId')).toBe('device:1');
        expect(queryOfLocation().get('unrelated')).toBe('keep');

        await wrapper.get('#analysis-toolbar-device').setValue('all');
        await settle();
        expect(queryOfLocation().get('deviceId')).toBeNull();
        expect(queryOfLocation().get('unrelated')).toBe('keep');

        await wrapper.get('#developer-tab-access').trigger('click');
        await nextTick();
        await wrapper.get('#developer-tab-statistics').trigger('click');
        await settle();
        expect(queryOfLocation().get('deviceId')).toBeNull();
        expect(queryOfLocation().get('unrelated')).toBe('keep');
        const remountRequests = statisticsRequests(mounted.mock).slice(-7);
        expect(remountRequests).toHaveLength(7);
        remountRequests.forEach((url) => {
            const params = new URLSearchParams(url.split('?')[1]);
            expect(params.get('deviceId')).toBeNull();
            expect(params.get('unrelated')).toBeNull();
        });
    });

    it('does not resurrect a replaced custom range from stale router query after reload/deep-link', async () => {
        const initialQuery = {
            tab: 'statistics', view: 'overview',
            from: '2026-12-31T00:00:00Z', to: '2026-12-31T06:00:00Z',
            compare: 'previous', unit: 'auto'
        };
        setLocation('/settings/#!/developer?tab=statistics&view=overview&from=2026-12-31T00%3A00%3A00Z&to=2026-12-31T06%3A00%3A00Z&compare=previous&unit=auto');
        const mounted = mountPage({ routerQuery: initialQuery });
        wrapper = mounted.wrapper;
        await settle();
        expect(queryOfLocation().get('from')).toBe('2026-12-31T00:00:00Z');

        await wrapper.get('#analysis-toolbar-range').setValue('24h');
        await settle();
        expect(queryOfLocation().get('preset')).toBe('24h');
        expect(queryOfLocation().get('from')).toBeNull();
        expect(queryOfLocation().get('to')).toBeNull();

        await wrapper.get('#developer-tab-access').trigger('click');
        await nextTick();
        await wrapper.get('#developer-tab-statistics').trigger('click');
        await settle();
        expect(queryOfLocation().get('preset')).toBe('24h');
        expect(queryOfLocation().get('from')).toBeNull();
        expect(queryOfLocation().get('to')).toBeNull();
        const remountRequests = statisticsRequests(mounted.mock).slice(-7);
        expect(remountRequests).toHaveLength(7);
        remountRequests.forEach((url) => {
            const params = new URLSearchParams(url.split('?')[1]);
            expect(params.get('preset')).toBe('24h');
            expect(params.get('from')).toBeNull();
            expect(params.get('to')).toBeNull();
        });
    });

    it('clears stale panel data while a new context loads and when the new request fails', async () => {
        setLocation('/settings/#!/developer?tab=statistics&view=overview');
        let overviewCalls = 0;
        let resolveSecond: ((value: any) => void) | undefined;
        const mounted = mountPage({
            fallback: (request: any) => {
                if (request.url.startsWith('/api/adminconsole/developer/statistics/overview')) {
                    overviewCalls += 1;
                    if (overviewCalls === 1) {
                        return fixtureForUrl(request.url);
                    }
                    return new Promise((resolve) => {
                        resolveSecond = resolve;
                    });
                }
                return fixtureForUrl(request.url);
            }
        });
        wrapper = mounted.wrapper;
        await settle();
        expect(wrapper.get('[data-kpi-id="dns.queries"]').text()).toContain('120');

        await wrapper.get('#analysis-toolbar-range').setValue('24h');
        await settle();
        expect(wrapper.find('.settings-statistics-loading').exists()).toBe(true);
        expect(wrapper.find('[data-kpi-id="dns.queries"]').exists()).toBe(false);
        expect(wrapper.text()).not.toContain('120');

        resolveSecond?.({ status: 500, body: 'boom' });
        await settle();
        expect(wrapper.find('.settings-statistics-error').exists()).toBe(true);
        expect(wrapper.find('[data-kpi-id="dns.queries"]').exists()).toBe(false);
        expect(wrapper.text()).not.toContain('120');
    });

    it('shows the inactive state without fetching when Developer Mode is inactive', async () => {
        setLocation('/settings/#!/developer?tab=statistics&view=overview');
        const mounted = mountPage({ developerActive: false });
        wrapper = mounted.wrapper;
        await settle();

        expect(wrapper.find('[data-statistics-inactive]').exists()).toBe(true);
        expect(wrapper.get('[data-statistics-inactive]').text()).toContain('not active');
        expect(wrapper.find('.settings-statistics-subtabs').exists()).toBe(false);
        expect(statisticsRequests(mounted.mock)).toHaveLength(0);
    });

    it('switches to the inactive state when statistics requests return 403 inactive', async () => {
        setLocation('/settings/#!/developer?tab=statistics&view=overview');
        const mounted = mountPage({
            fallback: () => ({ status: 403, body: 'adminconsole.developer.error.inactive' }),
            developerActive: true
        });
        wrapper = mounted.wrapper;
        await settle();

        expect(wrapper.find('[data-statistics-inactive]').exists()).toBe(true);
        expect(wrapper.get('[data-statistics-inactive]').text()).toContain('not active');
        expect(mounted.ctx.developer.state.active).toBe(false);
        expect(wrapper.find('.settings-statistics-error').exists()).toBe(false);
    });

    it('shows a per-panel error with retry and retries independently', async () => {
        let overviewCalls = 0;
        setLocation('/settings/#!/developer?tab=statistics&view=overview');
        const mounted = mountPage({
            fallback: (request: any) => {
                if (request.url.startsWith('/api/adminconsole/developer/statistics/overview')) {
                    overviewCalls += 1;
                    if (overviewCalls === 1) {
                        return { status: 500, body: 'boom' };
                    }
                }
                return fixtureForUrl(request.url);
            }
        });
        wrapper = mounted.wrapper;
        await settle();

        expect(wrapper.find('.settings-statistics-error').exists()).toBe(true);
        expect(wrapper.get('.settings-statistics-error').text()).toContain('The statistics request failed.');
        expect(statisticsRequests(mounted.mock)).toHaveLength(7);

        await wrapper.get('.settings-statistics-retry').trigger('click');
        await settle();
        expect(wrapper.find('.settings-statistics-error').exists()).toBe(false);
        expect(wrapper.get('[data-kpi-id="dns.queries"]').text()).toContain('120');
        expect(statisticsRequests(mounted.mock).filter((url) => url.includes('/overview?'))).toHaveLength(2);
    });

    it('aborts stale requests on context change and ignores late responses', async () => {
        setLocation('/settings/#!/developer?tab=statistics&view=overview');
        let overviewResolvers: Array<(value: any) => void> = [];
        const mock = createMockFetch({}, (request: any) => {
            if (request.url.startsWith('/api/adminconsole/developer/statistics/overview')) {
                return new Promise((resolve) => {
                    overviewResolvers.push(resolve);
                });
            }
            return fixtureForUrl(request.url);
        });
        const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
        const mounted = mountPageData(api, mock);
        wrapper = mounted.wrapper;
        await settle();
        expect(overviewResolvers.length).toBe(1);

        const responseFor = (value: number) => {
            const body = overviewResponse();
            body.context = { ...body.context, from: '2027-01-01T00:00:00Z', to: '2027-01-01T10:00:00Z' };
            body.kpis = [{
                id: 'dns.queries', labelKey: 'ADMINCONSOLE.DEVELOPER.STATISTICS.OVERVIEW.KPI.DNS_QUERIES',
                value, unit: 'count', scope: 'window', status: 'measured',
                comparison: { status: 'ok', compareValue: 1, delta: value - 1, deltaPercent: null },
                link: { target: 'statistics:dns', view: 'dns' }
            }];
            return { ok: true, status: 200, statusText: 'OK', headers: new Headers(), text: async () => JSON.stringify(body) };
        };

        // Change context: triggers abort + new overview request with preset 24h.
        await wrapper.get('#analysis-toolbar-range').setValue('24h');
        await settle();
        expect(overviewResolvers.length).toBe(2);
        const updatedUrl = statisticsRequests(mounted.mock).filter((url) => url.includes('/overview?')).slice(-1)[0];
        expect(new URLSearchParams(updatedUrl.split('?')[1]).get('preset')).toBe('24h');
        overviewResolvers[1](responseFor(777));
        await settle();
        expect(wrapper.text()).toContain('777');

        // Resolve the stale first request late: must not overwrite the new data.
        overviewResolvers[0](responseFor(111));
        await settle();
        expect(wrapper.text()).toContain('777');
        expect(wrapper.text()).not.toContain('111');
    });

    it('supports explicit reset, refresh and focus refresh while preserving the view', async () => {
        setLocation('/settings/#!/developer?tab=statistics&view=dns&preset=6h&compare=none&unit=day&deviceId=device:1&metric=future');
        const mounted = mountPage();
        wrapper = mounted.wrapper;
        await settle();
        expect(statisticsRequests(mounted.mock)).toHaveLength(7);

        await wrapper.get('.analysis-toolbar-refresh').trigger('click');
        await settle();
        expect(statisticsRequests(mounted.mock)).toHaveLength(14);

        window.dispatchEvent(new Event('focus'));
        await settle();
        expect(statisticsRequests(mounted.mock)).toHaveLength(15);
        expect(statisticsRequests(mounted.mock)[14]).toContain('/dns?');

        await wrapper.get('.analysis-toolbar-reset').trigger('click');
        await settle();
        const query = queryOfLocation();
        expect(query.get('preset')).toBe('1h');
        expect(query.get('compare')).toBe('previous');
        expect(query.get('unit')).toBe('auto');
        expect(query.get('deviceId')).toBeNull();
        expect(query.get('metric')).toBeNull();
        expect(query.get('tab')).toBe('statistics');
        expect(query.get('view')).toBe('dns');
        expect((wrapper.get('#analysis-toolbar-range').element as HTMLSelectElement).value).toBe('1h');
        expect((wrapper.get('#analysis-toolbar-compare').element as HTMLSelectElement).value).toBe('previous');
        expect((wrapper.get('#analysis-toolbar-unit').element as HTMLSelectElement).value).toBe('auto');
        expect((wrapper.get('#analysis-toolbar-device').element as HTMLSelectElement).value).toBe('all');
        const latest = statisticsRequests(mounted.mock).slice(-7).find((url) => url.includes('/dns?'))!;
        const params = new URLSearchParams(latest.split('?')[1]);
        expect(params.get('preset')).toBe('1h');
        expect(params.get('compare')).toBe('previous');
        expect(params.get('unit')).toBe('auto');
        expect(params.get('deviceId')).toBeNull();
        expect(statisticsRequests(mounted.mock)).toHaveLength(22);
    });

    it('renders all seven subtabs without raw i18n keys and supports keyboard navigation', async () => {
        setLocation('/settings/#!/developer?tab=statistics&view=overview');
        const mounted = mountPage();
        wrapper = mounted.wrapper;
        await settle();

        const views = ['overview', 'devices', 'dns', 'firewall', 'https', 'vpn-tor', 'system'];
        for (const view of views) {
            await wrapper.get('#statistics-subtab-' + view).trigger('click');
            await nextTick();
            expect(wrapper.find('#statistics-panel-' + view).exists()).toBe(true);
            const text = wrapper.text();
            expect(text).not.toMatch(/ADMINCONSOLE\.DEVELOPER\.STATISTICS\.[A-Z_]/);
            expect(text).not.toContain('undefined');
            expect(queryOfLocation().get('view')).toBe(view);
        }
        await wrapper.get('#statistics-subtab-overview').trigger('keydown', { key: 'ArrowRight' });
        await nextTick();
        expect(wrapper.get('#statistics-subtab-devices').attributes('aria-selected')).toBe('true');
        expect(queryOfLocation().get('view')).toBe('devices');
        await wrapper.get('#statistics-subtab-devices').trigger('keydown', { key: 'End' });
        await nextTick();
        expect(wrapper.get('#statistics-subtab-system').attributes('aria-selected')).toBe('true');
    });

    it('disables the device selector on DNS and System views while sending the context device', async () => {
        setLocation('/settings/#!/developer?tab=statistics&view=dns&deviceId=device:1');
        const mounted = mountPage();
        wrapper = mounted.wrapper;
        await settle();
        expect(wrapper.get('#analysis-toolbar-device').attributes('disabled')).toBeDefined();
        expect(wrapper.get('#analysis-toolbar-device').attributes('title')).toBe('Device filter unsupported in this view');
        const dnsRequest = statisticsRequests(mounted.mock).find((url) => url.includes('/dns?'))!;
        expect(new URLSearchParams(dnsRequest.split('?')[1]).get('deviceId')).toBe('device:1');

        await wrapper.get('#statistics-subtab-firewall').trigger('click');
        await nextTick();
        expect(wrapper.get('#analysis-toolbar-device').attributes('disabled')).toBeUndefined();
        expect((wrapper.get('#analysis-toolbar-device').element as HTMLSelectElement).value).toBe('device:1');
        await wrapper.get('#statistics-subtab-system').trigger('click');
        await nextTick();
        expect(wrapper.get('#analysis-toolbar-device').attributes('disabled')).toBeDefined();
    });
});

function mountPageData(api: AdminApiClient, mock: ReturnType<typeof createMockFetch>) {
    const testCtx = makeStatisticsTestContext({});
    testCtx.ctx.api = api;
    testCtx.ctx.statistics = new StatisticsService(api, testCtx.logger as any);
    const wrapper = mount(DeveloperPage, {
        global: provideSettings(testCtx.ctx),
        attachTo: document.body
    });
    return { wrapper, ...testCtx, mock };
}
