import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick } from 'vue';
import StatisticsVpnTorPanel from '../settings/components/developer/statistics/StatisticsVpnTorPanel.vue';
import DeveloperPage from '../settings/components/pages/DeveloperPage.vue';
import type { AnalysisContext } from '../settings/services/analysisContext';
import {
    makeStatisticsTestContext,
    provideSettings,
    vpnTorResponse
} from './statistics-test-helpers';
import { setLocation, settle, type MockHandler, type MockRequest, type MockResponseSpec } from './helpers';

function contextAt(overrides: Partial<AnalysisContext> = {}): AnalysisContext {
    return {
        range: { preset: '6h' },
        compare: 'none',
        unit: 'hour',
        deviceId: 'device:1',
        ...overrides
    };
}

function makeStatus(deviceId = 'device:1', overrides: Record<string, any> = {}): Record<string, any> {
    return {
        deviceId,
        checkedAt: '2027-01-01T10:00:00Z',
        cacheTtlSeconds: 3,
        device: {
            id: deviceId, name: 'Living Room', enabled: true, useAnonymizationService: true,
            routedThroughTor: true, usesTor: true, state: 'routed'
        },
        status: 'ready',
        statusMessageKey: 'adminconsole.doctor.tor.status.ready',
        bootstrap: { available: true, tag: 'done', percentage: 100, summary: 'Done', phase: '100/100' },
        circuitEstablished: true,
        control: { available: true, requestConnected: true, eventConnected: true },
        exitNodes: {
            configuredCountries: ['de'], configuredSource: 'tor-controller', exitNodesRaw: '{de}', strictNodes: true,
            actual: { circuitId: '42', exitNickname: 'relay', exitCountry: 'de', country: 'de', countrySource: 'local_geoip' },
            mismatch: false, warnings: []
        },
        latency: { measured: false, lastProbe: null, messageKey: 'adminconsole.doctor.tor.latency.notMeasured' },
        disturbance: {
            hasDisturbance: false, last: null, lastReconnectFailure: null,
            since: '2027-01-01T09:00:00Z', sinceLabel: 'sinceRestart',
            messageKey: 'adminconsole.doctor.tor.disturbance.none'
        },
        dnsPath: {
            resolver: 'tor', defaultResolver: 'tor', assignedResolver: null, resolverSource: 'default',
            usesTorResolver: true, deviceRoutedThroughTor: true, overTor: true,
            steps: [
                { id: 'device', status: 'routed', labelKey: 'adminconsole.doctor.tor.dns.step.device.routed' },
                { id: 'eblocker_dns', status: 'enabled', labelKey: 'adminconsole.doctor.tor.dns.step.eblockerDns.enabled' },
                { id: 'resolver', status: 'tor', labelKey: 'adminconsole.doctor.tor.dns.step.resolver.tor', resolver: 'tor' },
                { id: 'tor_dns_port', status: 'used', labelKey: 'adminconsole.doctor.tor.dns.step.torDnsPort.used', port: 9053 },
                { id: 'tor_exit', status: 'ready', labelKey: 'adminconsole.doctor.tor.dns.step.torExit.ready' }
            ],
            mismatch: false, warnings: [], strictFlags: { strictNodes: true }
        },
        strictMode: {
            deviceId, supported: true, available: true, enabled: false, enforced: false, failClosed: false,
            reason: 'strict_disabled', noteKey: 'adminconsole.doctor.tor.strictMode.disabled',
            state: 'disabled', generation: 0,
            torStrictNodes: true, exitNodesRestricted: true,
            blocks: { ipv4: false, ipv6: false, quic: false, lan: false },
            plannedBlocks: []
        },
        capabilities: {
            pathProbe: true, strictAbortProbe: true, localGeoIp: true, controlProtocol: true,
            deviceBoundLeakProbe: false, torTcpEgressProbe: false, strictModeEnforcement: true
        },
        notes: ['tls_quic_bypass_not_inspected', 'strict_mode_enforced'],
        warnings: [],
        ...overrides
    };
}

function mountPanel(options: {
    data?: Record<string, any>;
    context?: AnalysisContext;
    liveTorStatus?: boolean;
    developerActive?: boolean;
    statusHandler?: MockHandler;
    statusBody?: Record<string, any>;
} = {}) {
    const statusRequests: MockRequest[] = [];
    const control = { handler: options.statusHandler };
    const testCtx = makeStatisticsTestContext({
        fallback: async (request: MockRequest): Promise<MockResponseSpec> => {
            const path = request.url.split('?')[0];
            if (path === '/api/adminconsole/doctor/tor/status') {
                statusRequests.push(request);
                if (control.handler) {
                    return (await control.handler(request)) as MockResponseSpec;
                }
                return { body: options.statusBody || makeStatus() };
            }
            return { status: 404, body: 'not found' };
        }
    });
    const wrapper = mount(StatisticsVpnTorPanel, {
        props: {
            data: options.data || vpnTorResponse(),
            requestedContext: options.context || contextAt(),
            liveTorStatus: options.liveTorStatus === true,
            developerActive: options.developerActive !== false
        },
        global: provideSettings(testCtx.ctx),
        attachTo: document.body
    });
    return { wrapper, statusRequests, statusControl: control, ...testCtx };
}

let wrapper: VueWrapper | undefined;

function hrefParams(href: string | undefined): { path: string; params: URLSearchParams } {
    const value = String(href || '');
    const index = value.indexOf('?');
    return {
        path: index === -1 ? value : value.slice(0, index),
        params: new URLSearchParams(index === -1 ? '' : value.slice(index + 1))
    };
}

beforeEach(() => {
    sessionStorage.clear();
    setLocation('/settings/#!/developer?tab=statistics&view=vpn-tor&preset=6h&compare=none&unit=hour&deviceId=device:1');
});

afterEach(() => {
    wrapper?.unmount();
    wrapper = undefined;
    vi.restoreAllMocks();
    document.body.innerHTML = '';
    sessionStorage.clear();
    setLocation('/settings/');
});

describe('Statistics VPN/Tor live Tor status card', () => {
    it('is not rendered and makes no request when the hub does not enable live status', async () => {
        const mounted = mountPanel({});
        wrapper = mounted.wrapper;
        await settle();
        expect(mounted.wrapper.find('[data-tor-status-card]').exists()).toBe(false);
        expect(mounted.statusRequests).toHaveLength(0);
    });

    it('loads the live Tor status for the selected device, renders details and keeps Tor/Tor-Doctor links', async () => {
        const mounted = mountPanel({ liveTorStatus: true });
        wrapper = mounted.wrapper;
        await settle();
        expect(mounted.statusRequests).toHaveLength(1);
        const requestUrl = new URL(mounted.statusRequests[0].url, 'http://localhost');
        expect(requestUrl.pathname).toBe('/api/adminconsole/doctor/tor/status');
        expect(requestUrl.searchParams.get('deviceId')).toBe('device:1');

        const card = wrapper.get('[data-tor-status-card]');
        expect(card.text()).toContain('Tor status (live)');
        expect(card.get('[data-tor-status-details]').attributes('data-tor-status')).toBe('ready');
        expect(card.get('[data-tor-bootstrap-tag]').text()).toBe('done');
        expect(card.get('[data-tor-exit-configured]').text()).toBe('DE');
        expect(card.get('[data-tor-latency="not-measured"]').text()).toBe('Not measured yet');
        expect(card.get('[data-tor-disturbance="none"]').text()).toContain('No disturbance since');
        expect(card.find('[data-tor-dns-step]').exists()).toBe(true);
        expect(card.get('[data-tor-strict-enforced]').attributes('data-tor-strict-enforced-state')).toBe('not-enforced');

        const doctorLink = card.get('[data-tor-status-open-doctor]');
        expect(doctorLink.text()).toBe('Open Tor Doctor');
        const parsed = hrefParams(doctorLink.attributes('href'));
        expect(parsed.path).toBe('/settings/#!/doctor');
        expect(parsed.params.get('view')).toBe('tor');
        expect(parsed.params.get('deviceId')).toBe('device:1');
        expect(parsed.params.get('preset')).toBe('6h');
        expect(parsed.params.get('returnTo')).toContain('view=vpn-tor');

        // Panel-level Tor Doctor link and existing buttons stay intact.
        const panelDoctorLink = wrapper.get('[data-tor-doctor-link]');
        expect(panelDoctorLink.attributes('href')).toBe(doctorLink.attributes('href'));
        const buttons = wrapper.findAll('.settings-statistics-link-button');
        expect(buttons.map((button) => button.text())).toEqual(['Open Tor', 'Open VPN profiles']);
        expect(wrapper.find('[data-open-doctor="TOR_PROBE"]').exists()).toBe(true);
    });

    it('shows an honest select-device hint without fetching when no single device is selected', async () => {
        const mounted = mountPanel({ liveTorStatus: true, context: contextAt({ deviceId: undefined }) });
        wrapper = mounted.wrapper;
        await settle();
        expect(mounted.statusRequests).toHaveLength(0);
        expect(wrapper.get('[data-tor-status-select-device]').text()).toContain('Select a single device');
        expect(wrapper.find('[data-tor-status-details]').exists()).toBe(false);
    });

    it('shows unsupported filter and developer-inactive states without fetching', async () => {
        const unsupported = mountPanel({
            liveTorStatus: true,
            data: vpnTorResponse({ deviceFilter: { requested: 'device:1', supported: false, applied: false, reason: 'unsupported_device_filter' } })
        });
        wrapper = unsupported.wrapper;
        await settle();
        expect(unsupported.statusRequests).toHaveLength(0);
        expect(wrapper.get('[data-tor-status-unsupported]').text()).toContain('not available for this device filter');
        wrapper.unmount();
        wrapper = undefined;

        const gated = mountPanel({ liveTorStatus: true, developerActive: false });
        wrapper = gated.wrapper;
        await settle();
        expect(gated.statusRequests).toHaveLength(0);
        expect(wrapper.get('[data-tor-status-gated]').text()).toContain('Developer mode is not active');
    });

    it('renders loading, error with retry, 403/401 and refresh states', async () => {
        let resolvePending: (value: MockResponseSpec) => void = () => undefined;
        let first = true;
        const mounted = mountPanel({
            liveTorStatus: true,
            statusHandler: async () => {
                if (first) {
                    first = false;
                    return new Promise<MockResponseSpec>((resolve) => {
                        resolvePending = resolve;
                    });
                }
                return { body: makeStatus() };
            }
        });
        wrapper = mounted.wrapper;
        await settle(10);
        expect(wrapper.get('[data-tor-status-loading]').text()).toBe('Loading Tor status…');
        resolvePending({ status: 500, body: { error: 'boom' } });
        await settle();
        expect(wrapper.get('[data-tor-status-error]').text()).toContain('Tor status is currently unavailable.');
        await wrapper.get('[data-tor-status-retry]').trigger('click');
        await settle();
        expect(wrapper.find('[data-tor-status-details]').exists()).toBe(true);
        expect(mounted.statusRequests).toHaveLength(2);

        await wrapper.get('[data-tor-status-refresh]').trigger('click');
        await settle();
        expect(mounted.statusRequests).toHaveLength(3);

        const cases: Array<{ status: number; body: unknown; expected: string }> = [
            { status: 403, body: { error: 'forbidden' }, expected: 'You do not have permission' },
            { status: 403, body: 'adminconsole.developer.error.inactive', expected: 'Developer mode is not active.' },
            { status: 401, body: 'error.token.none', expected: 'session has expired' },
            { status: 400, body: { error: 'adminconsole.diagnostics.error.invalidDevice' }, expected: 'selected device is invalid or unknown' }
        ];
        for (const entry of cases) {
            mounted.statusControl.handler = async () => ({ status: entry.status, body: entry.body });
            await wrapper.get('[data-tor-status-refresh]').trigger('click');
            await settle();
            expect(wrapper.get('[data-tor-status-refresh-error]').text()).toContain(entry.expected);
            // Stale details remain visible with the refresh error.
            expect(wrapper.find('[data-tor-status-details]').exists()).toBe(true);
        }
    });

    it('adds a partial filter note when the statistics device filter is only partially applied', async () => {
        const mounted = mountPanel({
            liveTorStatus: true,
            data: vpnTorResponse({ deviceFilter: { requested: 'device:1', supported: true, applied: true, partial: true, reason: 'device_filter_partial' } })
        });
        wrapper = mounted.wrapper;
        await settle();
        expect(wrapper.get('[data-tor-status-filter-note]').text()).toContain('only partially applied');
    });

    it('reflects active and outage strict states read-only in the statistics Tor card', async () => {
        const activeStatus = makeStatus('device:1', {
            strictMode: {
                deviceId: 'device:1', supported: true, available: true, enabled: true, enforced: true,
                failClosed: true, reason: null, noteKey: 'adminconsole.doctor.tor.strictMode.enforced',
                state: 'active', generation: 5, appliedAt: '2027-01-01T09:55:00Z',
                torStrictNodes: true, exitNodesRestricted: true,
                blocks: { ipv4: false, ipv6: true, quic: true, lan: false }, plannedBlocks: []
            }
        });
        const mounted = mountPanel({ liveTorStatus: true, statusBody: activeStatus });
        wrapper = mounted.wrapper;
        await settle();
        const card = wrapper.get('[data-tor-status-card]');
        expect(card.get('[data-tor-section="strict-mode"]').attributes('data-tor-strict-state')).toBe('active');
        expect(card.get('[data-tor-strict-state-badge]').text()).toBe('Active (fail-closed)');
        expect(card.get('[data-tor-strict-enforced]').attributes('data-tor-strict-enforced-state')).toBe('enforced');
        expect(card.get('[data-tor-strict-block="ipv6"]').attributes('data-tor-strict-block-active')).toBe('true');
        expect(card.find('input[type="checkbox"]').exists()).toBe(false);
        expect(card.find('[data-device-strict-toggle]').exists()).toBe(false);
        wrapper.unmount();
        wrapper = undefined;

        const outageStatus = makeStatus('device:1', {
            strictMode: {
                deviceId: 'device:1', supported: true, available: true, enabled: true, enforced: true,
                failClosed: true, reason: null, noteKey: 'adminconsole.doctor.tor.strictMode.enforced',
                state: 'outage', outageSince: '2027-01-01T09:50:00Z', generation: 6,
                torStrictNodes: true, exitNodesRestricted: true,
                blocks: { ipv4: true, ipv6: true, quic: true, lan: true }, plannedBlocks: []
            }
        });
        const outage = mountPanel({ liveTorStatus: true, statusBody: outageStatus });
        wrapper = outage.wrapper;
        await settle();
        const outageCard = wrapper.get('[data-tor-status-card]');
        expect(outageCard.get('[data-tor-section="strict-mode"]').attributes('data-tor-strict-state')).toBe('outage');
        expect(outageCard.get('[data-tor-strict-state-badge]').text()).toBe('Outage (fail-closed)');
        expect(outageCard.get('[data-tor-strict-outage]').text()).toContain('Tor outage');
        expect(outageCard.get('[data-tor-strict-outage-since]').text()).toContain('2027');
        expect(outageCard.find('input[type="checkbox"]').exists()).toBe(false);
    });

    it('connects the mounted statistics hub VPN/Tor subtab to the live Tor status card and skips fetching when inactive', async () => {
        const statusRequests: MockRequest[] = [];
        const fallback = (request: MockRequest): MockResponseSpec => {
            const path = request.url.split('?')[0];
            if (path === '/api/adminconsole/developer/statistics/vpn-tor') {
                return { body: vpnTorResponse() };
            }
            if (path === '/api/adminconsole/doctor/tor/status') {
                statusRequests.push(request);
                return { body: makeStatus() };
            }
            if (path === '/api/adminconsole/diagnostic-tools/runs') {
                return { body: { active: [], recent: [] } };
            }
            return { status: 404, body: 'not found' };
        };
        setLocation('/settings/#!/developer?tab=statistics&view=vpn-tor&preset=6h&compare=none&unit=hour&deviceId=device:1');
        const testCtx = makeStatisticsTestContext({
            routerQuery: { tab: 'statistics', view: 'vpn-tor', preset: '6h', compare: 'none', unit: 'hour', deviceId: 'device:1' },
            fallback
        });
        wrapper = mount(DeveloperPage, {
            global: provideSettings(testCtx.ctx),
            attachTo: document.body
        });
        await settle();
        await nextTick();
        expect(wrapper.find('[data-tor-status-card]').exists()).toBe(true);
        expect(statusRequests).toHaveLength(1);
        expect(new URL(statusRequests[0].url, 'http://localhost').searchParams.get('deviceId')).toBe('device:1');
        wrapper.unmount();
        wrapper = undefined;

        const inactiveCtx = makeStatisticsTestContext({
            routerQuery: { tab: 'statistics', view: 'vpn-tor', preset: '6h', compare: 'none', unit: 'hour', deviceId: 'device:1' },
            developerActive: false,
            fallback
        });
        wrapper = mount(DeveloperPage, {
            global: provideSettings(inactiveCtx.ctx),
            attachTo: document.body
        });
        await settle();
        await nextTick();
        expect(wrapper.find('[data-statistics-inactive]').exists()).toBe(true);
        expect(statusRequests).toHaveLength(1);
    });
});
