import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick, ref } from 'vue';
import StatisticsOverviewPanel from '../settings/components/developer/statistics/StatisticsOverviewPanel.vue';
import StatisticsDevicesPanel from '../settings/components/developer/statistics/StatisticsDevicesPanel.vue';
import StatisticsDnsPanel from '../settings/components/developer/statistics/StatisticsDnsPanel.vue';
import StatisticsFirewallPanel from '../settings/components/developer/statistics/StatisticsFirewallPanel.vue';
import StatisticsHttpsPanel from '../settings/components/developer/statistics/StatisticsHttpsPanel.vue';
import StatisticsVpnTorPanel from '../settings/components/developer/statistics/StatisticsVpnTorPanel.vue';
import StatisticsSystemPanel from '../settings/components/developer/statistics/StatisticsSystemPanel.vue';
import DoctorActiveIndicator from '../settings/components/doctor/DoctorActiveIndicator.vue';
import DoctorPage from '../settings/components/pages/DoctorPage.vue';
import DeveloperPage from '../settings/components/pages/DeveloperPage.vue';
import { doctorLinkWithCurrentLocation, doctorRunsLink } from '../settings/components/doctor/doctorContext';
import type { AnalysisContext } from '../settings/services/analysisContext';
import { formatDiagnosticTime } from '../settings/services/diagnosticTools';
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
import { setLocation, settle } from './helpers';

function contextAt(overrides: Partial<AnalysisContext> = {}): AnalysisContext {
    return {
        range: { preset: '6h' },
        compare: 'none',
        unit: 'hour',
        deviceId: 'device:1',
        ...overrides
    };
}

function mountPanel(component: any, data: any, context = contextAt()) {
    const testCtx = makeStatisticsTestContext();
    const wrapper = mount(component, {
        props: { data, requestedContext: context },
        global: provideSettings(testCtx.ctx),
        attachTo: document.body
    });
    return { wrapper, ...testCtx };
}

function hrefParams(href: string | undefined): { path: string; params: URLSearchParams } {
    expect(href, 'href must be present').toBeTruthy();
    const value = String(href);
    const index = value.indexOf('?');
    return {
        path: index === -1 ? value : value.slice(0, index),
        params: new URLSearchParams(index === -1 ? '' : value.slice(index + 1))
    };
}

function routeAt(): string {
    return window.location.pathname + window.location.search + window.location.hash;
}

let wrapper: VueWrapper | undefined;

beforeEach(() => {
    sessionStorage.clear();
    setLocation('/settings/#!/developer?tab=statistics&view=overview&preset=6h&compare=none&unit=hour&deviceId=device:1');
});

afterEach(() => {
    wrapper?.unmount();
    wrapper = undefined;
    vi.useRealTimers();
    vi.restoreAllMocks();
    document.body.innerHTML = '';
    sessionStorage.clear();
    setLocation('/settings/');
});

describe('Statistics "Open in Doctor" links with context and returnTo', () => {
    it('builds KPI doctor links on the overview panel for the current device/range context', async () => {
        const mounted = mountPanel(StatisticsOverviewPanel, overviewResponse());
        wrapper = mounted.wrapper;
        await nextTick();
        const expectedReturn = routeAt();

        const dnsLink = mounted.wrapper.get('[data-kpi-doctor="dns.queries"]');
        const dns = hrefParams(dnsLink.attributes('href'));
        expect(dns.path).toBe('/settings/#!/doctor');
        expect(dns.params.get('view')).toBe('tools');
        expect(dns.params.get('tool')).toBe('DNS_QUERY');
        expect(dns.params.get('preset')).toBe('6h');
        expect(dns.params.get('compare')).toBe('none');
        expect(dns.params.get('unit')).toBe('hour');
        expect(dns.params.get('deviceId')).toBe('device:1');
        expect(dns.params.get('returnTo')).toBe(expectedReturn);
        expect(dnsLink.text()).toBe('Open in Doctor');

        const filter = hrefParams(mounted.wrapper.get('[data-kpi-doctor="filter.blocked"]').attributes('href'));
        expect(filter.params.get('tool')).toBe('PF_DOMAIN_RECORDING');
        expect(filter.params.get('returnTo')).toBe(expectedReturn);

        const tor = hrefParams(mounted.wrapper.get('[data-kpi-doctor="tor.state"]').attributes('href'));
        expect(tor.params.get('tool')).toBe('TOR_PROBE');
        expect(tor.params.get('deviceId')).toBe('device:1');

        if (mounted.wrapper.find('[data-kpi-doctor="https.errors"]').exists()) {
            const https = hrefParams(mounted.wrapper.get('[data-kpi-doctor="https.errors"]').attributes('href'));
            expect(https.params.get('tool')).toBe('SSL_ERROR_RECORDING');
        }
    });

    it('builds per-device doctor links on the devices panel and opens the placeholder honestly', async () => {
        const mounted = mountPanel(StatisticsDevicesPanel, devicesResponse());
        wrapper = mounted.wrapper;
        await nextTick();
        const expectedReturn = routeAt();

        const first = hrefParams(mounted.wrapper.get('[data-row-doctor="device:1"]').attributes('href'));
        expect(first.path).toBe('/settings/#!/doctor');
        expect(first.params.get('view')).toBe('tools');
        expect(first.params.get('tool')).toBe('DEVICE_ANALYSIS');
        expect(first.params.get('deviceId')).toBe('device:1');
        expect(first.params.get('preset')).toBe('6h');
        expect(first.params.get('compare')).toBe('none');
        expect(first.params.get('unit')).toBe('hour');
        expect(first.params.get('returnTo')).toBe(expectedReturn);

        const second = hrefParams(mounted.wrapper.get('[data-row-doctor="device:2"]').attributes('href'));
        expect(second.params.get('deviceId')).toBe('device:2');
        expect(second.params.get('tool')).toBe('DEVICE_ANALYSIS');
    });

    it('adds panel-level doctor entries for DNS, firewall, HTTPS, VPN/Tor and system with full context', async () => {
        setLocation('/settings/#!/developer?tab=statistics&view=firewall&preset=6h&compare=none&unit=hour&deviceId=device:1');
        const cases: Array<{ component: any; data: any; tools: string[] }> = [
            { component: StatisticsDnsPanel, data: dnsResponse(), tools: ['DNS_QUERY'] },
            { component: StatisticsFirewallPanel, data: firewallResponse(), tools: ['PF_DOMAIN_RECORDING', 'MANUAL_RECORDING'] },
            { component: StatisticsHttpsPanel, data: httpsResponse(), tools: ['SSL_ERROR_RECORDING'] },
            { component: StatisticsVpnTorPanel, data: vpnTorResponse(), tools: ['TOR_PROBE'] },
            { component: StatisticsSystemPanel, data: systemResponse(), tools: ['SYSTEM_INFO'] }
        ];
        const expectedReturn = routeAt();
        for (const entry of cases) {
            const mounted = mountPanel(entry.component, entry.data);
            await nextTick();
            for (const tool of entry.tools) {
                const link = mounted.wrapper.get('[data-open-doctor="' + tool + '"]');
                const parsed = hrefParams(link.attributes('href'));
                expect(parsed.path, tool).toBe('/settings/#!/doctor');
                expect(parsed.params.get('view')).toBe('tools');
                expect(parsed.params.get('tool')).toBe(tool);
                expect(parsed.params.get('preset')).toBe('6h');
                expect(parsed.params.get('compare')).toBe('none');
                expect(parsed.params.get('unit')).toBe('hour');
                expect(parsed.params.get('deviceId')).toBe('device:1');
                expect(parsed.params.get('returnTo'), tool).toBe(expectedReturn);
            }
            mounted.wrapper.unmount();
        }
    });

    it('adds device analysis panel entries on overview, devices and firewall with device, context and returnTo', async () => {
        const cases: Array<{ component: any; data: any }> = [
            { component: StatisticsOverviewPanel, data: overviewResponse() },
            { component: StatisticsDevicesPanel, data: devicesResponse() },
            { component: StatisticsFirewallPanel, data: firewallResponse() }
        ];
        const expectedReturn = routeAt();
        for (const entry of cases) {
            const mounted = mountPanel(entry.component, entry.data);
            await nextTick();
            const link = mounted.wrapper.get('[data-panel-doctor="DEVICE_ANALYSIS"]');
            expect(link.text()).toBe('Device analysis');
            const parsed = hrefParams(link.attributes('href'));
            expect(parsed.path).toBe('/settings/#!/doctor');
            expect(parsed.params.get('view')).toBe('tools');
            expect(parsed.params.get('tool')).toBe('DEVICE_ANALYSIS');
            expect(parsed.params.get('deviceId')).toBe('device:1');
            expect(parsed.params.get('preset')).toBe('6h');
            expect(parsed.params.get('compare')).toBe('none');
            expect(parsed.params.get('unit')).toBe('hour');
            expect(parsed.params.get('returnTo')).toBe(expectedReturn);
            mounted.wrapper.unmount();
        }
    });

    it('propagates context and returnTo from the mounted statistics hub (DeveloperPage)', async () => {
        setLocation('/settings/#!/developer?tab=statistics&view=devices&preset=6h&compare=none&unit=hour&deviceId=device:1');
        const testCtx = makeStatisticsTestContext({
            routerQuery: { tab: 'statistics', view: 'devices', preset: '6h', compare: 'none', unit: 'hour', deviceId: 'device:1' },
            fallback: (request: any) => {
                const path = request.url.split('?')[0];
                switch (path) {
                    case '/api/adminconsole/developer/statistics/overview': return { body: overviewResponse() };
                    case '/api/adminconsole/developer/statistics/devices': return { body: devicesResponse() };
                    case '/api/adminconsole/developer/statistics/dns': return { body: dnsResponse() };
                    case '/api/adminconsole/developer/statistics/firewall': return { body: firewallResponse() };
                    case '/api/adminconsole/developer/statistics/https': return { body: httpsResponse() };
                    case '/api/adminconsole/developer/statistics/vpn-tor': return { body: vpnTorResponse() };
                    case '/api/adminconsole/developer/statistics/system': return { body: systemResponse() };
                    case '/api/adminconsole/diagnostic-tools/runs': return { body: { active: [], recent: [] } };
                    default: return { status: 404, body: 'not found' };
                }
            }
        });
        wrapper = mount(DeveloperPage, {
            global: provideSettings(testCtx.ctx),
            attachTo: document.body
        });
        await settle();
        await nextTick();
        const link = wrapper.get('[data-row-doctor="device:1"]');
        const parsed = hrefParams(link.attributes('href'));
        expect(parsed.params.get('tool')).toBe('DEVICE_ANALYSIS');
        expect(parsed.params.get('deviceId')).toBe('device:1');
        expect(parsed.params.get('preset')).toBe('6h');
        expect(parsed.params.get('compare')).toBe('none');
        expect(parsed.params.get('unit')).toBe('hour');
        expect(parsed.params.get('returnTo')).toBe(routeAt());
        expect(routeAt()).toContain('tab=statistics');
        expect(routeAt()).toContain('view=devices');
        expect(routeAt()).toContain('preset=6h');
    });
});

describe('Statistics active-run indicator and recording page links', () => {
    function activeRun() {
        return {
            id: 'run-live', tool: 'PING', state: 'RUNNING', deviceId: 'device:1',
            startedAt: '2027-01-01T09:59:00Z', endsAt: '2027-01-01T10:14:32Z',
            progress: { events: 0, dropped: 0 }, origin: { view: 'statistics:devices', url: '/settings/#!/developer?tab=statistics&view=devices' }
        };
    }

    it('shows the compact indicator on statistics pages and links to Doctor recordings', async () => {
        const getRuns = vi.fn(async () => ({ data: { active: [activeRun()], recent: [] } }));
        const testCtx = makeStatisticsTestContext({
            routerQuery: { tab: 'statistics', view: 'overview' },
            fallback: (request: any) => {
                const path = request.url.split('?')[0];
                switch (path) {
                    case '/api/adminconsole/developer/statistics/overview': return { body: overviewResponse() };
                    case '/api/adminconsole/developer/statistics/devices': return { body: devicesResponse() };
                    case '/api/adminconsole/developer/statistics/dns': return { body: dnsResponse() };
                    case '/api/adminconsole/developer/statistics/firewall': return { body: firewallResponse() };
                    case '/api/adminconsole/developer/statistics/https': return { body: httpsResponse() };
                    case '/api/adminconsole/developer/statistics/vpn-tor': return { body: vpnTorResponse() };
                    case '/api/adminconsole/developer/statistics/system': return { body: systemResponse() };
                    default: return { status: 404, body: 'not found' };
                }
            }
        });
        testCtx.ctx.diagnosticTools = { getRuns } as any;
        wrapper = mount(DeveloperPage, {
            global: provideSettings(testCtx.ctx),
            attachTo: document.body
        });
        await settle();
        await nextTick();
        const indicator = wrapper.get('[data-doctor-active-indicator]');
        expect(indicator.text()).toContain('Recording running · ends ' + formatDiagnosticTime('2027-01-01T10:14:32Z', 'en'));
        const link = indicator.get('[data-doctor-active-link]');
        expect(link.attributes('href')).toBe('/settings/#!/doctor?view=runs');
        expect(getRuns).toHaveBeenCalledWith({ active: true, limit: 20 });
    });

    it('polls the active indicator every 2s only while runs are active', async () => {
        vi.useFakeTimers();
        let active: any[] = [activeRun()];
        const getRuns = vi.fn(async () => ({ data: { active, recent: [] } }));
        const testCtx = makeStatisticsTestContext();
        testCtx.ctx.diagnosticTools = { getRuns } as any;
        wrapper = mount(DoctorActiveIndicator, {
            global: provideSettings(testCtx.ctx),
            attachTo: document.body
        });
        await settle();
        await nextTick();
        expect(wrapper.find('[data-doctor-active-indicator]').exists()).toBe(true);
        expect(getRuns).toHaveBeenCalledTimes(1);

        await vi.advanceTimersByTimeAsync(2000);
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(2);

        active = [];
        await vi.advanceTimersByTimeAsync(2000);
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(3);
        expect(wrapper.find('[data-doctor-active-indicator]').exists()).toBe(false);

        await vi.advanceTimersByTimeAsync(8000);
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(3);
    });

    it('builds doctor deep links for existing recording and diagnostics pages', () => {
        setLocation('/settings/#!/system/diagnostics');
        const diagnosticsLink = doctorLinkWithCurrentLocation('DIAGNOSTICS_REPORT');
        const parsed = hrefParams(diagnosticsLink);
        expect(parsed.params.get('tool')).toBe('DIAGNOSTICS_REPORT');
        expect(parsed.params.get('returnTo')).toBe('/settings/#!/system/diagnostics');

        setLocation('/settings/#!/https/fails');
        const sslLink = doctorLinkWithCurrentLocation('SSL_ERROR_RECORDING');
        expect(hrefParams(sslLink).params.get('returnTo')).toBe('/settings/#!/https/fails');

        setLocation('/settings/#!/https/manualrecording');
        const manualLink = doctorLinkWithCurrentLocation('MANUAL_RECORDING');
        expect(hrefParams(manualLink).params.get('tool')).toBe('MANUAL_RECORDING');
        expect(hrefParams(manualLink).params.get('returnTo')).toBe('/settings/#!/https/manualrecording');

        expect(doctorRunsLink()).toBe('/settings/#!/doctor?view=runs');
    });

    it('opens a statistics deep link on the Doctor without auto-starting the tool', async () => {
        setLocation('/settings/#!/developer?tab=statistics&view=devices&preset=6h&compare=none&unit=hour&deviceId=device:1');
        const link = doctorLinkWithCurrentLocation('DEVICE_ANALYSIS', contextAt());
        const parsed = hrefParams(link);
        expect(parsed.path).toBe('/settings/#!/doctor');
        setLocation(link);

        const getTools = vi.fn(async () => ({
            data: [{
                id: 'DEVICE_ANALYSIS', nameKey: 'adminconsole.diagnostics.tools.deviceAnalysis.name',
                descriptionKey: 'adminconsole.diagnostics.tools.deviceAnalysis.description',
                deviceRequired: true, contextFields: ['range', 'compare', 'unit', 'deviceId'],
                gating: 'DEVELOPER_MODE', maxDurationSeconds: 1800, defaultDurationSeconds: 600,
                resultType: 'EVENT_TIMELINE', cancelSupported: true, endSupported: true, abortSupported: false,
                availability: 'placeholder', availabilityReason: 'issue_99_device_analysis_pending',
                runsUntilDisabled: false, paramFields: []
            }, {
                id: 'PING', nameKey: 'adminconsole.diagnostics.tools.ping.name',
                descriptionKey: 'adminconsole.diagnostics.tools.ping.description',
                deviceRequired: false, contextFields: ['deviceId'], gating: 'DEVELOPER_MODE',
                maxDurationSeconds: 15, defaultDurationSeconds: 15, resultType: 'TOOL_OUTPUT',
                cancelSupported: true, endSupported: true, abortSupported: true,
                availability: 'available', availabilityReason: null, runsUntilDisabled: false, paramFields: ['host']
            }]
        }));
        const startRun = vi.fn();
        const testCtx = makeStatisticsTestContext({
            routerQuery: {
                view: 'tools', tool: 'DEVICE_ANALYSIS', preset: '6h', compare: 'none', unit: 'hour',
                deviceId: 'device:1', returnTo: '/settings/#!/developer?tab=statistics&view=devices&preset=6h'
            }
        });
        testCtx.ctx.diagnosticTools = {
            getTools,
            getRuns: vi.fn(async () => ({ data: { active: [], recent: [] } })),
            startRun
        } as any;
        testCtx.ctx.doctor = { runDiagnosis: vi.fn(async () => ({ data: [] })) } as any;
        wrapper = mount(DoctorPage, {
            global: provideSettings(testCtx.ctx),
            attachTo: document.body
        });
        await settle();
        await nextTick();
        expect(wrapper.get('[data-doctor-tab="tools"]').attributes('aria-selected')).toBe('true');
        const card = wrapper.get('[data-tool-card="DEVICE_ANALYSIS"]');
        expect(card.classes()).toContain('is-highlighted');
        expect(card.attributes('data-tool-availability')).toBe('placeholder');
        expect(card.text()).toContain('Device analysis follows with #99');
        expect(card.find('[data-tool-start="DEVICE_ANALYSIS"]').exists()).toBe(false);
        expect(startRun).not.toHaveBeenCalled();
        expect(wrapper.get('[data-doctor-device-select]').element).toBeTruthy();
        expect((wrapper.get('[data-doctor-device-select]').element as HTMLSelectElement).value).toBe('device:1');
        expect(wrapper.get('[data-doctor-range-text]').text()).toBe('Last 6 hours');
        expect(wrapper.get('[data-doctor-back-button]').text()).toBe('Back to Statistics · Devices');
    });
});
