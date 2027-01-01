import { afterEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import type { AnalysisContext } from '../settings/services/analysisContext';
import { buildHashForState } from '../settings/router';
import StatisticsOverviewPanel from '../settings/components/developer/statistics/StatisticsOverviewPanel.vue';
import StatisticsDevicesPanel from '../settings/components/developer/statistics/StatisticsDevicesPanel.vue';
import StatisticsDnsPanel from '../settings/components/developer/statistics/StatisticsDnsPanel.vue';
import StatisticsFirewallPanel from '../settings/components/developer/statistics/StatisticsFirewallPanel.vue';
import StatisticsHttpsPanel from '../settings/components/developer/statistics/StatisticsHttpsPanel.vue';
import StatisticsVpnTorPanel from '../settings/components/developer/statistics/StatisticsVpnTorPanel.vue';
import StatisticsSystemPanel from '../settings/components/developer/statistics/StatisticsSystemPanel.vue';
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

const DEFAULT_CONTEXT: AnalysisContext = {
    range: { preset: '1h' },
    compare: 'previous',
    unit: 'auto'
};

let wrapper: VueWrapper | undefined;
afterEach(() => {
    wrapper?.unmount();
    wrapper = undefined;
});

function mountPanel(component: any, props: Record<string, any>, language: 'en' | 'de' = 'en') {
    const testCtx = makeStatisticsTestContext({ language });
    wrapper = mount(component, {
        props: {
            requestedContext: DEFAULT_CONTEXT,
            loading: false,
            error: null,
            ...props
        },
        global: provideSettings(testCtx.ctx)
    });
    return { wrapper, ...testCtx };
}

function flatText(w: { text(): string }): string {
    return w.text().replace(/\s+/g, ' ').trim();
}

describe('Statistics panel loading/error states', () => {
    it('shows loading, error with retry and keeps stale data on refresh error', async () => {
        const loading = mountPanel(StatisticsOverviewPanel, { data: null, loading: true });
        expect(flatText(loading.wrapper)).toContain('Loading statistics...');

        wrapper!.unmount();
        const failed = mountPanel(StatisticsOverviewPanel, { data: null, loading: false, error: 'ADMINCONSOLE.DEVELOPER.STATISTICS.ERROR.NETWORK' });
        expect(flatText(failed.wrapper)).toContain('The statistics request failed.');
        await failed.wrapper.get('.settings-statistics-retry').trigger('click');
        expect(failed.wrapper.emitted('retry')).toHaveLength(1);

        wrapper!.unmount();
        const stale = mountPanel(StatisticsOverviewPanel, {
            data: overviewResponse(),
            loading: false,
            error: 'ADMINCONSOLE.DEVELOPER.STATISTICS.ERROR.UNKNOWN'
        });
        expect(flatText(stale.wrapper)).toContain('The statistics request failed.');
        expect(stale.wrapper.find('[data-kpi-id="dns.queries"]').exists()).toBe(true);
    });
});

describe('StatisticsOverviewPanel', () => {
    it('renders KPI values, comparisons, units, capture start, links and a separate since-boot strip', async () => {
        const mounted = mountPanel(StatisticsOverviewPanel, { data: overviewResponse() });
        const text = flatText(mounted.wrapper);
        const queries = mounted.wrapper.get('[data-kpi-id="dns.queries"]');
        expect(queries.text()).toContain('DNS queries');
        expect(queries.text()).toContain('120');
        expect(queries.text()).toContain('count');
        expect(queries.text()).toContain('+20 (+20 %)');
        expect(queries.text()).toContain('Capture from');
        const compareWindow = mounted.wrapper.get('[data-statistics-compare-window]').text();
        expect(compareWindow).toContain('Comparison window:');
        expect(compareWindow).toContain('09:00');
        const blocked = mounted.wrapper.get('[data-kpi-id="filter.blocked"]');
        expect(blocked.text()).toContain('too little data');
        const tor = mounted.wrapper.get('[data-kpi-id="tor.state"]');
        expect(tor.text()).toContain('active');
        expect(tor.text()).toContain('not available');
        expect(tor.text()).toContain('snapshot only');
        expect(tor.text()).toContain('Snapshot');

        const sinceBoot = mounted.wrapper.get('.settings-statistics-since-boot');
        expect(sinceBoot.text()).toContain('Since boot');
        expect(sinceBoot.text()).toContain('Uptime');
        expect(sinceBoot.text()).toContain('16m 40s');
        expect(sinceBoot.text()).toContain('999');
        expect(sinceBoot.text()).toContain('Firewall queries (total)');
        expect(queries.text()).not.toContain('999');
        expect(queries.text()).not.toContain('500');
        expect(text).not.toContain('undefined');

        await queries.get('.settings-statistics-kpi-link').trigger('click');
        expect(mounted.wrapper.emitted('navigate')?.[0]).toEqual(['dns']);
    });

    it('shows clear comparison-window labels when comparison is disabled or unavailable', () => {
        const disabled = mountPanel(StatisticsOverviewPanel, {
            data: overviewResponse({ context: { compareFrom: null, compareTo: null } }),
            requestedContext: { range: { preset: '1h' }, compare: 'none', unit: 'auto' }
        });
        expect(disabled.wrapper.get('[data-statistics-compare-window]').text()).toBe('No comparison selected');
        wrapper!.unmount();
        const unavailable = mountPanel(StatisticsOverviewPanel, {
            data: overviewResponse({ context: { compareFrom: null, compareTo: null } }),
            requestedContext: { range: { preset: '1h' }, compare: 'previous', unit: 'auto' }
        });
        expect(unavailable.wrapper.get('[data-statistics-compare-window]').text()).toBe('Comparison window: not available');
    });

    it('shows partial device filter and unfiltered fields', () => {
        const mounted = mountPanel(StatisticsOverviewPanel, {
            data: overviewResponse({
                deviceFilter: {
                    requested: 'device:1', supported: true, applied: true, partial: true,
                    precision: 'partial', reason: 'device_filter_partial',
                    unfilteredFields: ['sinceBoot:firewall.total.queries']
                },
                sources: [
                    { id: 'dns.resolver', status: 'partial', reason: 'unsupported_device_filter' },
                    { id: 'filter.total', status: 'partial', reason: 'device_filter_partial' }
                ]
            })
        });
        const text = flatText(mounted.wrapper);
        expect(text).toContain('Device filter is only partially applied');
        expect(text).toContain('sinceBoot:firewall.total.queries');
        expect(mounted.wrapper.get('[data-source-id="dns.resolver"]').text()).toContain('unsupported');
        expect(mounted.wrapper.find('.settings-statistics-clamped').exists()).toBe(false);
    });

    it('shows server clamping and before-capture explanation for custom ranges', () => {
        const mounted = mountPanel(StatisticsOverviewPanel, {
            data: overviewResponse({
                context: {
                    from: '2026-12-25T10:00:00Z',
                    to: '2027-01-01T10:00:00Z',
                    captureStart: '2026-12-25T10:00:00Z'
                }
            }),
            requestedContext: {
                range: { from: '2026-12-01T00:00:00Z', to: '2027-01-01T10:00:00Z' },
                compare: 'previous',
                unit: 'auto'
            }
        });
        const text = flatText(mounted.wrapper);
        expect(text).toContain('adjusted by the server');
        expect(text).toContain('No data before');
    });
});

describe('StatisticsDevicesPanel', () => {
    it('renders device rows, recording, routing, markers and route links', async () => {
        const mounted = mountPanel(StatisticsDevicesPanel, {
            data: devicesResponse({
                deviceFilter: { requested: 'device:1', supported: true, applied: true, partial: true, precision: 'partial', reason: 'device_filter_partial' }
            })
        });
        const text = flatText(mounted.wrapper);
        expect(text).toContain('Living Room');
        expect(text).toContain('No IP device');
        expect(text).toContain('25');
        expect(text).toContain('+15 (+150 %)');
        expect(text).toContain('Tor active');
        expect(text).toContain('VPN #7 configured');
        expect(text).toContain('20 allowed');
        expect(text).toContain('not available');
        expect(text).toContain('Device filter is only partially applied');
        expect(text).toContain('Temporary device analysis is available in the Doctor (Developer Mode).');
        const row = mounted.wrapper.get('[data-device-id="device:1"]');
        const buttons = row.findAll('.settings-statistics-row-action');
        expect(buttons.map((b) => b.text())).toEqual(['Device details', 'PF recording']);
        await buttons[0].trigger('click');
        expect(mounted.router.goToState).toHaveBeenCalledWith('devicedetails', { query: { deviceId: 'device:1' } });
        await buttons[1].trigger('click');
        expect(mounted.router.goToState).toHaveBeenCalledWith('devicedetails', {
            initialTab: 'personalFirewall',
            query: { deviceId: 'device:1', tab: 'personalFirewall' }
        });
        expect(mounted.wrapper.get('[data-device-id="device:2"]').text()).toContain('missing');
    });

    it('shows truncation and empty states', () => {
        const truncated = mountPanel(StatisticsDevicesPanel, { data: devicesResponse({ truncated: true }) });
        expect(flatText(truncated.wrapper)).toContain('Device list truncated');
        wrapper!.unmount();
        const empty = mountPanel(StatisticsDevicesPanel, { data: devicesResponse({ devices: [] }) });
        expect(flatText(empty.wrapper)).toContain('No devices found.');
    });
});

describe('StatisticsDnsPanel', () => {
    it('renders resolvers, nameserver comparison, partial markers, cache snapshot, series chart/table and local zones', () => {
        const mounted = mountPanel(StatisticsDnsPanel, { data: dnsResponse() });
        const text = flatText(mounted.wrapper);
        expect(text).toContain('unbound');
        expect(text).toContain('9.9.9.9');
        expect(text).not.toContain('DNS comparison follows with #96');
        expect(text).toContain('partial');
        expect(text).toContain('no time resolution');
        expect(text).toContain('Cache counters are a snapshot');
        expect(text).toContain('75 %');
        expect(text).toContain('not window-scoped');
        expect(text).toContain('1 of 3 buckets without samples');
        expect(text).toContain('Comparison total: 6');
        expect(text).toContain('lan');
        expect(text).toContain('10 ms');
        const chart = mounted.wrapper.get('svg[role="img"]');
        expect(chart.attributes('aria-label')).toContain('DNS counts');
        expect(chart.attributes('aria-label')).toContain('Valid: total');
        expect(mounted.wrapper.findAll('.settings-statistics-table-details').length).toBeGreaterThanOrEqual(2);
        const sinceBoot = mounted.wrapper.get('.settings-statistics-since-boot');
        expect(sinceBoot.text()).toContain('DNS cache restarts');
        expect(sinceBoot.text()).toContain('3');
    });

    it('renders missing cache/no denominator and unsupported device filter markers', () => {
        const mounted = mountPanel(StatisticsDnsPanel, {
            data: dnsResponse({
                cache: {
                    status: 'missing', reason: 'source_unavailable', available: false,
                    hitRateStatus: 'missing', hitRateReason: 'no_denominator',
                    comparison: { status: 'unavailable', reason: 'source_unavailable' }
                },
                deviceFilter: { requested: 'device:1', supported: false, applied: false, reason: 'unsupported_device_filter' },
                resolvers: [],
                series: [],
                localZones: [],
                localZonesTruncated: true,
                sources: [
                    { id: 'dns.resolver', status: 'missing', reason: 'no_data' },
                    { id: 'deviceFilter', status: 'missing', reason: 'unsupported_device_filter' }
                ]
            })
        });
        const text = flatText(mounted.wrapper);
        expect(text).toContain('device filter');
        expect(text).toContain('not supported by this view');
        expect(text).toContain('No resolver data available.');
        expect(text).toContain('No DNS time series available.');
        expect(text).toContain('Display truncated.');
        expect(mounted.wrapper.get('[data-dns-cache]').text()).toContain('not available');
        expect(mounted.wrapper.get('[data-dns-cache]').text()).toContain('no denominator');
    });
});

describe('StatisticsFirewallPanel', () => {
    it('renders totals, domains, top domains, chart, since-boot strip, partial filter notes and recording link', async () => {
        const mounted = mountPanel(StatisticsFirewallPanel, {
            data: firewallResponse({
                deviceFilter: {
                    requested: 'device:1', supported: true, applied: true, partial: true,
                    precision: 'partial', reason: 'device_filter_partial',
                    unfilteredFields: ['sinceBoot:firewall.total.queries', 'sinceBoot:firewall.total.blocked']
                }
            }),
            requestedContext: { range: { preset: '1h' }, compare: 'previous', unit: 'auto', deviceId: 'device:1' }
        });
        const text = flatText(mounted.wrapper);
        expect(text).toContain('Window totals');
        expect(text).toContain('100');
        expect(text).toContain('+50 (+100 %)');
        expect(text).toContain('No time resolution');
        expect(text).toContain('not window-scoped');
        expect(text).toContain('blocked.example');
        expect(text).toContain('mixed.example');
        expect(text).toContain('partially blocked');
        expect(text).toContain('Device filter is only partially applied');
        expect(text).toContain('sinceBoot:firewall.total.blocked');
        expect(text).toContain('Firewall queries over time');
        expect(mounted.wrapper.get('svg[role="img"]').attributes('aria-label')).toContain('Queries: total 20');
        const sinceBoot = mounted.wrapper.get('.settings-statistics-since-boot');
        expect(sinceBoot.text()).toContain('500');
        expect(sinceBoot.text()).toContain('Recorded DNS requests');
        expect(sinceBoot.text()).toContain('recording start');
        expect(text).toContain('PF recording');
        const link = mounted.wrapper.get('.settings-statistics-recording-link');
        expect(link.text()).toBe('Open PF recording');
        await link.trigger('click');
        expect(mounted.router.goToState).toHaveBeenCalledWith('devicedetails', {
            initialTab: 'personalFirewall',
            query: { deviceId: 'device:1', tab: 'personalFirewall' }
        });
    });

    it('without device filter routes the recording link to the device list and shows empty series/top domains', async () => {
        const mounted = mountPanel(StatisticsFirewallPanel, {
            data: firewallResponse({ series: [], topDomains: [], topDomainsTruncated: true, totalDomains: 0 })
        });
        const text = flatText(mounted.wrapper);
        expect(text).toContain('No firewall time series available.');
        expect(text).toContain('No domain recordings available.');
        expect(text).toContain('Display truncated.');
        const link = mounted.wrapper.get('.settings-statistics-recording-link');
        expect(link.text()).toBe('Choose device for PF recording');
        await link.trigger('click');
        expect(mounted.router.goToState).toHaveBeenCalledWith('devices');
    });

    it('shows missing totals and short-window markers', () => {
        const mounted = mountPanel(StatisticsFirewallPanel, {
            data: firewallResponse({
                totals: { status: 'missing', reason: 'window_too_short' },
                comparison: { status: 'unavailable', reason: 'window_too_short' }
            })
        });
        const text = flatText(mounted.wrapper);
        expect(text).toContain('window too short');
        expect(text).toContain('not available');
    });
});

describe('StatisticsHttpsPanel', () => {
    it('renders recording snapshot, categories, failures/apps, snapshot fields and links existing routes', async () => {
        expect(buildHashForState('sslexceptions')).toBe('#!/https/exceptions');
        expect(buildHashForState('sslfails')).toBe('#!/https/fails');
        const mounted = mountPanel(StatisticsHttpsPanel, {
            data: httpsResponse({
                failuresTruncated: true,
                deviceFilter: { requested: 'device:1', supported: true, applied: true, partial: true, precision: 'partial', reason: 'device_filter_partial' }
            })
        });
        const text = flatText(mounted.wrapper);
        expect(text).toContain('SSL recording');
        expect(text).toContain('Snapshot');
        expect(text).toContain('Certificate error');
        expect(text).toContain('TLS reset');
        expect(text).toContain('Other');
        expect(text).toContain('cert.example');
        expect(text).toContain('2 stored of 3 known');
        expect(text).toContain('occurrences truncated');
        expect(text).toContain('SSL failures without timestamp');
        expect(text).toContain('Connections without timestamp');
        expect(text).toContain('Music App');
        expect(text).toContain('Display truncated.');
        expect(text).toContain('Device filter is only partially applied');
        const links = mounted.wrapper.findAll('.settings-statistics-link-button');
        expect(links.map((l) => l.text())).toEqual(['Open SSL failures', 'Open HTTPS exceptions']);
        await links[0].trigger('click');
        expect(mounted.router.goToState).toHaveBeenCalledWith('sslfails');
        await links[1].trigger('click');
        expect(mounted.router.goToState).toHaveBeenCalledWith('sslexceptions');
    });

    it('shows empty failures and unavailable recording', () => {
        const mounted = mountPanel(StatisticsHttpsPanel, {
            data: httpsResponse({
                failures: [],
                apps: [],
                recording: { status: 'missing', reason: 'source_unavailable', snapshotOnly: true }
            })
        });
        const text = flatText(mounted.wrapper);
        expect(text).toContain('No SSL failures in this range.');
        expect(text).toContain('No affected apps found.');
        expect(text).toContain('not available');
        expect(text).toContain('source unavailable');
    });
});

describe('StatisticsVpnTorPanel', () => {
    it('renders Tor state, missing telemetry markers, routed devices, profiles, active routing and server', async () => {
        const mounted = mountPanel(StatisticsVpnTorPanel, {
            data: vpnTorResponse({
                routedDevicesTruncated: true,
                vpnProfilesTruncated: true,
                missingData: [
                    { id: 'tor.bootstrap', status: 'missing', reason: 'not_instrumented' },
                    { id: 'tor.exit', status: 'missing', reason: 'not_instrumented' },
                    { id: 'tor.latency', status: 'missing', reason: 'not_instrumented' }
                ],
                deviceFilter: { requested: 'device:1', supported: true, applied: true, partial: true, precision: 'partial', reason: 'device_filter_partial' }
            })
        });
        const text = flatText(mounted.wrapper);
        expect(text).toContain('Tor status');
        expect(text).toContain('active');
        expect(text).toContain('DE, FR');
        expect(text).toContain('Tor bootstrap');
        expect(text).toContain('Tor exit');
        expect(text).toContain('Not instrumented yet');
        expect(text).toContain('Work VPN');
        expect(text).toContain('vpn.example.test');
        expect(text).toContain('1,194');
        expect(text).toContain('Exit status: 0');
        expect(mounted.wrapper.findAll('[data-missing-field="tor.bootstrap"]')).toHaveLength(1);
        expect(mounted.wrapper.findAll('[data-missing-data="tor.bootstrap"]')).toHaveLength(0);
        expect(mounted.wrapper.findAll('[data-missing-data="tor.latency"]')).toHaveLength(1);
        expect(text).toContain('snapshot only');
        expect(text).toContain('Device filter is only partially applied');
        expect(text).toContain('Display truncated.');
        expect(text).toContain('The Tor Doctor shows live per-device Tor status');
        const links = mounted.wrapper.findAll('.settings-statistics-link-button');
        expect(links.map((l) => l.text())).toEqual(['Open Tor', 'Open VPN profiles']);
        await links[0].trigger('click');
        expect(mounted.router.goToState).toHaveBeenCalledWith('tor');
        await links[1].trigger('click');
        expect(mounted.router.goToState).toHaveBeenCalledWith('vpnconnect');
    });

    it('shows empty routing/profiles and missing Tor source', () => {
        const mounted = mountPanel(StatisticsVpnTorPanel, {
            data: vpnTorResponse({
                tor: { state: 'unknown', status: 'missing', reason: 'source_unavailable', missing: [] },
                routedDevices: [],
                vpnProfiles: [],
                activeVpnRouting: [],
                links: [],
                missingData: []
            })
        });
        const text = flatText(mounted.wrapper);
        expect(text).toContain('unknown');
        expect(text).toContain('source unavailable');
        expect(text).toContain('No devices routed through Tor or VPN.');
        expect(text).toContain('No VPN profiles available.');
        expect(text).toContain('No active VPN routing.');
    });
});

describe('StatisticsSystemPanel', () => {
    it('renders snapshot, interfaces, routes, services, update, events, comparison unavailable and since-boot strip', () => {
        const mounted = mountPanel(StatisticsSystemPanel, {
            data: systemResponse({
                deviceFilter: { requested: 'device:1', supported: false, applied: false, reason: 'unsupported_device_filter' },
                servicesTruncated: true,
                eventsTruncated: true,
                update: {
                    status: 'measured', snapshotOnly: true, state: 'idle', updatesAvailable: true, disabled: false,
                    projectVersion: '4.6.14', listsPacketVersion: '2027.01', lastUpdateTime: '2027-01-01T08:00:00Z',
                    updateablePackages: ['pkg-a'], updateablePackagesTruncated: true
                }
            })
        });
        const text = flatText(mounted.wrapper);
        expect(text).toContain('no time series');
        expect(text).toContain('not available');
        expect(text).toContain('System and update values are snapshots');
        expect(text).toContain('16m 40s');
        expect(text).toContain('0.25');
        expect(text).toContain('eth0');
        expect(text).toContain('eblocker-icapserver.service');
        expect(text).toContain('4.6.14');
        expect(text).toContain('pkg-a');
        expect(text).toContain('POWER_FAILURE');
        expect(text).toContain('The device filter is not supported by this view');
        expect(text).toContain('Display truncated.');
        const sinceBoot = mounted.wrapper.get('.settings-statistics-since-boot');
        expect(sinceBoot.text()).toContain('Uptime');
        expect(sinceBoot.text()).toContain('16m 40s');
    });

    it('marks missing system/services data honestly and shows empty lists', () => {
        const mounted = mountPanel(StatisticsSystemPanel, {
            data: systemResponse({
                system: { status: 'missing', reason: 'source_unavailable', snapshotOnly: true },
                services: [],
                servicesStatus: 'missing',
                servicesReason: 'source_unavailable',
                update: { status: 'missing', reason: 'source_unavailable', state: 'unknown', updateablePackages: [] },
                events: [],
                comparison: { status: 'unavailable', reason: 'no_time_series' }
            })
        });
        const text = flatText(mounted.wrapper);
        expect(text).toContain('System snapshot is not available.');
        expect(text).toContain('source unavailable');
        expect(text).toContain('No recent events.');
        expect(text).toContain('unknown');
        expect(text).toContain('No interfaces reported.');
        expect(text).toContain('No routes reported.');
    });
});
