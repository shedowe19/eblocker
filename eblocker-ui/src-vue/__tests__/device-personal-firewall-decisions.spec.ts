import { afterEach, describe, expect, it, vi } from 'vitest';
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils';
import { nextTick, reactive, ref } from 'vue';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { AdminApiClient } from '../settings/services/AdminApi';
import { DeviceRecorderService } from '../settings/services/devices';
import { settingsContextKey, type SettingsContext } from '../settings/context';
import DevicePersonalFirewall from '../settings/components/DevicePersonalFirewall.vue';
import { createMockFetch } from './helpers';
import { connectionDecisionItem, decisionItem, decisionResponse } from './decision-test-helpers';

interface DeviceFirewallState {
    language: 'en' | 'de';
    recordingEnabled: boolean;
    decisionUrls: URL[];
    decisions: unknown | ((url: URL) => unknown);
    decisionsStatus: number;
    decisionsBody: unknown;
    recordingBody: Record<string, unknown> | null;
    updatedDevice: Record<string, unknown> | null;
}

let wrapper: VueWrapper | undefined;
afterEach(() => {
    wrapper?.unmount();
    wrapper = undefined;
    if (typeof document !== 'undefined') {
        document.body.innerHTML = '';
    }
});

function makeHarness(options: {
    language?: 'en' | 'de';
    recordingEnabled?: boolean;
    decisions?: unknown | ((url: URL) => unknown);
} = {}) {
    const state: DeviceFirewallState = {
        language: options.language || 'en',
        recordingEnabled: options.recordingEnabled !== false,
        decisionUrls: [],
        decisions: options.decisions !== undefined ? options.decisions : decisionResponse(),
        decisionsStatus: 200,
        decisionsBody: null,
        recordingBody: null,
        updatedDevice: null
    };
    const mock = createMockFetch({}, async (request: any) => {
        const url = new URL(request.url, 'http://localhost');
        const pathname = url.pathname;
        if (request.method === 'GET' && pathname.startsWith('/api/adminconsole/device-recorder/') && pathname.endsWith('/decisions')) {
            state.decisionUrls.push(url);
            if (state.decisionsStatus !== 200) {
                return {
                    status: state.decisionsStatus,
                    body: state.decisionsBody !== null ? state.decisionsBody : { error: 'error' }
                };
            }
            const body = typeof state.decisions === 'function'
                ? (state.decisions as (u: URL) => unknown)(url)
                : state.decisions;
            return { body: body as Record<string, unknown> };
        }
        if (request.method === 'GET' && pathname.startsWith('/api/adminconsole/device-recorder/')) {
            if (state.recordingBody) {
                return { body: state.recordingBody };
            }
            if (!state.recordingEnabled) {
                return { body: { deviceId: 'device:1', enabled: false, domains: {} } };
            }
            return {
                body: {
                    deviceId: 'device:1',
                    enabled: true,
                    from: 1766000000000,
                    to: 1766003600000,
                    domains: {
                        'tracker.example': { count: 10, blocked: false, patternBlocked: 3, patternPassed: 5 },
                        'ads.example': { count: 4, blocked: true, patternBlocked: 0, patternPassed: 0 }
                    }
                }
            };
        }
        if (request.method === 'PUT' && pathname.startsWith('/api/adminconsole/devices/')) {
            state.updatedDevice = (request.body || {}) as Record<string, unknown>;
            return { body: { ...(request.body as Record<string, unknown>) } };
        }
        return { status: 404, body: { error: 'not found' } };
    });
    const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
    const logger = { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
    const i18n = createI18n(settingsMessages, state.language);
    const deviceRecorder = new DeviceRecorderService(api, logger as any);
    const deviceService = {
        update: vi.fn(async (_id: unknown, device: Record<string, unknown>) => {
            state.updatedDevice = device;
            if (typeof device.domainRecordingEnabled === 'boolean') {
                state.recordingEnabled = device.domainRecordingEnabled;
            }
            return { data: { ...device } };
        })
    };
    const ctx = {
        api,
        i18n,
        logger,
        router: {
            current: ref({ name: 'devicesDetails', params: {}, query: {}, path: '#!/devices/details' }),
            goToState: vi.fn()
        },
        device: deviceService,
        deviceRecorder,
        notifications: { info: vi.fn(), warning: vi.fn(), error: vi.fn() },
        developer: { state: reactive({ active: false }), isActive: () => false }
    } as unknown as SettingsContext & Record<string, any>;
    return { state, mock, ctx, i18n, logger, deviceService };
}

function mountFirewall(options: {
    language?: 'en' | 'de';
    recordingEnabled?: boolean;
    decisions?: unknown | ((url: URL) => unknown);
    deviceId?: string;
} = {}) {
    const harness = makeHarness(options);
    const device = reactive({
        id: options.deviceId || 'device:1',
        name: 'Living Room',
        enabled: true,
        domainRecordingEnabled: options.recordingEnabled !== false
    });
    wrapper = mount(DevicePersonalFirewall, {
        props: { device: device as any },
        global: { provide: { [settingsContextKey]: harness.ctx } }
    });
    return { wrapper, device, ...harness };
}

function flatText(w: { text(): string }): string {
    return w.text().replace(/\s+/g, ' ').trim();
}

describe('DevicePersonalFirewall decision breakdown integration', () => {
    it('loads the admin device decisions endpoint without Developer Mode, keeps legacy controls and separates recording counts', async () => {
        const mounted = mountFirewall();
        await flushPromises();
        expect(mounted.state.decisionUrls).toHaveLength(1);
        const url = mounted.state.decisionUrls[0];
        expect(decodeURIComponent(url.pathname)).toBe('/api/adminconsole/device-recorder/device:1/decisions');
        expect(Array.from(url.searchParams.keys()).sort()).toEqual(['preset', 'view']);
        expect(url.searchParams.get('preset')).toBe('1h');
        expect(url.searchParams.get('view')).toBe('all');
        expect(url.searchParams.has('deviceId')).toBe(false);

        const root = mounted.wrapper;
        // Existing recording toggle, refresh/search/filter controls and legacy table remain.
        expect((root.get('.pf-recording-toggle').element as HTMLInputElement).checked).toBe(true);
        expect(root.find('.pf-refresh').exists()).toBe(true);
        expect(root.find('.pf-search').exists()).toBe(true);
        expect(root.find('.pf-status-filter').exists()).toBe(true);
        const legacyRows = root.findAll('.pf-domain-row');
        expect(legacyRows).toHaveLength(2);
        expect(root.text()).toContain('2025-12-17');
        // Legacy summary counts are labelled as full recording and offer drill-downs.
        const summary = root.get('[data-pf-summary-actions]');
        expect(summary.text()).toContain('Counts from the full recording; the breakdown opens windowed decisions.');
        expect(summary.get('[data-pf-drilldown-view="allowed"]').text()).toContain('Allowed');
        expect(summary.get('[data-pf-drilldown-view="partial"]').text()).toContain('Partially blocked');
        expect(summary.get('[data-pf-drilldown-view="blocked"]').text()).toContain('Blocked');
        // Domain rows have a break-down action.
        expect(root.get('[data-pf-drilldown-target="tracker.example"]').text()).toBe('Break down');
        // Decisions panel shows the shared list with rule-jump and scope-handoff actions.
        const decisions = root.get('[data-pf-decisions]');
        expect(decisions.text()).toContain('Decisions (time window)');
        expect(decisions.text()).toContain('The table above is the full recording');
        expect(decisions.text()).toContain('mix.example');
        expect(decisions.text()).toContain('Partially blocked');
        const jumpButton = decisions.get('table.pf-decisions-table [data-action="jump"]');
        expect(jumpButton.text()).toBe('Jump to rule');
        await jumpButton.trigger('click');
        expect(mounted.ctx.router.goToState).toHaveBeenCalledWith('filteroverview', {
            query: { listId: '7', highlight: 'mix.example', q: 'mix.example' }
        });
        const handoffButton = decisions.find('table.pf-decisions-table [data-action="handoff"]');
        expect(handoffButton.exists()).toBe(true);
        await handoffButton!.trigger('click');
        expect(mounted.ctx.router.goToState).toHaveBeenCalledWith('devicedetails', expect.objectContaining({
            initialTab: 'rules',
            query: {
                deviceId: 'device:1', tab: 'rules', domain: 'mix.example',
                action: 'ALLOW', includeSubdomains: 'false', source: 'decisions'
            }
        }));
        // Developer Mode is off in this context, yet the device endpoint loaded normally.
        expect(root.find('[data-decisions-error]').exists()).toBe(false);
    });

    it('reloads decisions when the window changes and validates custom ranges', async () => {
        const mounted = mountFirewall();
        await flushPromises();
        const root = mounted.wrapper;
        const select = root.get('[data-pf-decisions-window]');
        expect((select.element as HTMLSelectElement).value).toBe('1h');

        await select.setValue('24h');
        await flushPromises();
        expect(mounted.state.decisionUrls).toHaveLength(2);
        let url = mounted.state.decisionUrls[1];
        expect(url.searchParams.get('preset')).toBe('24h');
        expect(url.searchParams.get('view')).toBe('all');

        await select.setValue('custom');
        await nextTick();
        expect(root.find('[data-pf-decisions-from]').exists()).toBe(true);
        expect(root.find('[data-pf-decisions-to]').exists()).toBe(true);
        await root.get('[data-pf-decisions-from]').setValue('2030-01-01T12:00');
        await root.get('[data-pf-decisions-to]').setValue('2030-01-01T10:00');
        await root.findAll('button').find((button) => button.text() === 'Apply window')!.trigger('click');
        await nextTick();
        expect(root.get('[data-pf-decisions-window-error]').text()).toContain('Enter a valid window with start before end.');
        expect(mounted.state.decisionUrls).toHaveLength(2);

        await root.get('[data-pf-decisions-from]').setValue('2030-01-01T09:00');
        await root.get('[data-pf-decisions-to]').setValue('2030-01-01T10:00');
        await root.findAll('button').find((button) => button.text() === 'Apply window')!.trigger('click');
        await flushPromises();
        expect(mounted.state.decisionUrls).toHaveLength(3);
        url = mounted.state.decisionUrls[2];
        expect(url.searchParams.get('from')).toBe(new Date('2030-01-01T09:00').toISOString());
        expect(url.searchParams.get('to')).toBe(new Date('2030-01-01T10:00').toISOString());
        expect(url.searchParams.has('preset')).toBe(false);
        expect(root.find('[data-pf-decisions-window-error]').exists()).toBe(false);
        expect(root.text()).toContain('mix.example');

        await select.setValue('6h');
        await flushPromises();
        expect(mounted.state.decisionUrls).toHaveLength(4);
        expect(mounted.state.decisionUrls[3].searchParams.get('preset')).toBe('6h');
    });

    it('drills down from legacy summary buttons and domain rows with view and target filters', async () => {
        const mounted = mountFirewall();
        await flushPromises();
        const root = mounted.wrapper;
        await root.get('[data-pf-drilldown-view="partial"]').trigger('click');
        await flushPromises();
        expect(mounted.state.decisionUrls).toHaveLength(2);
        expect(mounted.state.decisionUrls[1].searchParams.get('view')).toBe('partial');
        expect(root.get('[data-decisions-panel] [data-view="partial"]').attributes('aria-pressed')).toBe('true');

        await root.get('[data-pf-drilldown-view="blocked"]').trigger('click');
        await flushPromises();
        expect(mounted.state.decisionUrls).toHaveLength(3);
        expect(mounted.state.decisionUrls[2].searchParams.get('view')).toBe('blocked');

        await root.get('[data-pf-drilldown-target="tracker.example"]').trigger('click');
        await flushPromises();
        expect(mounted.state.decisionUrls).toHaveLength(4);
        const url = mounted.state.decisionUrls[3];
        expect(url.searchParams.get('target')).toBe('tracker.example');
        expect(url.searchParams.get('view')).toBe('all');
        expect(root.get('[data-decisions-active-target]').text()).toContain('tracker.example');
    });

    it('does not fetch decisions while recording is off and shows the recording-off state; toggling on loads decisions', async () => {
        const mounted = mountFirewall({ recordingEnabled: false });
        await flushPromises();
        const root = mounted.wrapper;
        expect(mounted.state.decisionUrls).toHaveLength(0);
        expect(root.find('.pf-state-off').exists()).toBe(true);
        expect(root.find('[data-pf-decisions-recording-off]').exists()).toBe(true);
        expect(root.get('[data-pf-decisions-recording-off]').text()).toContain('Recording is currently off.');
        expect(root.find('[data-decisions-panel]').exists()).toBe(false);
        const toggle = root.get('.pf-recording-toggle');
        expect((toggle.element as HTMLInputElement).checked).toBe(false);

        await toggle.setValue(true);
        await flushPromises();
        expect(mounted.deviceService.update).toHaveBeenCalledTimes(1);
        expect(mounted.state.updatedDevice).toMatchObject({ domainRecordingEnabled: true });
        expect(root.find('[data-pf-decisions-recording-off]').exists()).toBe(false);
        expect(mounted.state.decisionUrls).toHaveLength(1);
        const url = mounted.state.decisionUrls[0];
        expect(decodeURIComponent(url.pathname)).toBe('/api/adminconsole/device-recorder/device:1/decisions');
        expect(url.searchParams.get('preset')).toBe('1h');
        expect(root.get('[data-pf-decisions]').text()).toContain('mix.example');
    });

    it('renders TLS/QUIC connection context rows distinctly and keeps legacy drilldowns and counts', async () => {
        const mounted = mountFirewall({
            decisions: decisionResponse({
                items: [
                    decisionItem({ id: 'device:1:1044', target: 'mix.example', layer: 'DNS' }),
                    connectionDecisionItem({
                        id: 'device:1:2001', target: 'mix.example', layer: 'TLS',
                        source: 'sink-tls', decision: 'allowed'
                    }),
                    connectionDecisionItem({
                        id: 'device:1:2002', target: 'video.example', layer: 'QUIC',
                        source: 'sink-quic', decision: 'blocked'
                    })
                ],
                summary: { attempts: 4, allowed: 1, blocked: 3, targets: 2, partialTargets: 1, stageMixTargets: 1, scanTruncated: false }
            })
        });
        await flushPromises();
        const root = mounted.wrapper;
        const panel = root.get('[data-decisions-panel]');
        expect(panel.get('[data-summary="attempts"]').text()).toBe('4');
        expect(panel.get('[data-summary="blocked"]').text()).toBe('3');
        expect(panel.find('[data-decisions-connection-note]').exists()).toBe(true);
        const allowedRow = panel.get('tr[data-decision-id="device:1:2001"]');
        expect(allowedRow.attributes('data-item-kind')).toBe('connection');
        expect(allowedRow.get('[data-kind-chip="connection"]').text()).toBe('Connection');
        expect(allowedRow.get('.pf-decisions-badge').findAll('span')[1].text()).toBe('Connection allowed');
        expect(allowedRow.get('.pf-decisions-rule').text()).toBe('Connection outcome, no blocking rule');
        expect(allowedRow.find('[data-action="jump"]').exists()).toBe(false);
        expect(allowedRow.find('[data-action="handoff"]').exists()).toBe(false);
        const blockedRow = panel.get('tr[data-decision-id="device:1:2002"]');
        expect(blockedRow.get('.pf-decisions-badge').findAll('span')[1].text()).toBe('Connection blocked or failed');
        expect(blockedRow.get('[data-decision-actions]').findAll('button')).toHaveLength(0);
        // Legacy recording controls, summary drilldowns and domain rows stay intact.
        expect(root.find('.pf-recording-toggle').exists()).toBe(true);
        expect(root.find('[data-pf-drilldown-view="partial"]').exists()).toBe(true);
        expect(root.find('[data-pf-drilldown-target="tracker.example"]').exists()).toBe(true);
    });

    it('shows the labelled recording-off notice with retained rows when coverage reports recording disabled', async () => {
        const mounted = mountFirewall({
            decisions: decisionResponse({
                coverage: {
                    recordingEnabled: false,
                    sources: [{ id: 'pf.decisions', status: 'partial', reason: 'recording_disabled', captureStart: null }]
                }
            })
        });
        await flushPromises();
        const panel = mounted.wrapper.get('[data-decisions-panel]');
        expect(panel.get('[data-decisions-recording-off]').text()).toContain('Retained decisions are shown until retention expires');
        expect(panel.findAll('table.pf-decisions-table tbody tr')).toHaveLength(3);
    });

    it('handles device endpoint 403/404/500 errors gracefully and preserves rows on failed refresh', async () => {
        const modes = [
            { status: 403, body: 'forbidden', expected: 'You do not have permission' },
            { status: 404, body: 'Device not found', expected: 'not found' },
            { status: 500, body: 'error', expected: 'server error' }
        ];
        for (const mode of modes) {
            const mounted = mountFirewall();
            await flushPromises();
            const root = mounted.wrapper;
            mounted.state.decisionsStatus = mode.status;
            mounted.state.decisionsBody = mode.body;
            await root.get('.pf-decisions-refresh').trigger('click');
            await flushPromises();
            // A refresh error preserves the already loaded rows.
            expect(root.findAll('table.pf-decisions-table tbody tr').length).toBe(3);
            expect(root.get('[data-decisions-error]').text()).toContain(mode.expected);
            root.unmount();
            wrapper = undefined;
        }

        // Initial load failure shows an error state with retry; retry succeeds.
        const mounted = mountFirewall();
        await flushPromises();
        mounted.wrapper.unmount();
        wrapper = undefined;
        const failing = makeHarness();
        failing.state.decisionsStatus = 500;
        const device = reactive({
            id: 'device:1', name: 'Living Room', enabled: true, domainRecordingEnabled: true
        });
        wrapper = mount(DevicePersonalFirewall, {
            props: { device: device as any },
            global: { provide: { [settingsContextKey]: failing.ctx } }
        });
        await flushPromises();
        expect(wrapper.get('[data-decisions-error]').text()).toContain('server error');
        failing.state.decisionsStatus = 200;
        await wrapper.get('[data-decisions-error] button').trigger('click');
        await flushPromises();
        expect(wrapper.findAll('table.pf-decisions-table tbody tr')).toHaveLength(3);
    });

    it('renders German device labels and preserves the legacy personal firewall texts', async () => {
        const mounted = mountFirewall({ language: 'de' });
        await flushPromises();
        const text = flatText(mounted.wrapper);
        expect(text).toContain('Aufzeichnung der persönlichen Firewall');
        expect(text).toContain('Entscheidungen (Zeitfenster)');
        expect(text).toContain('Zeitraum');
        expect(text).toContain('Teilweise blockiert');
        expect(text).toContain('Die Tabelle oben ist die gesamte Aufzeichnung');
        expect(text).toContain('mix.example');
        expect(text).not.toContain('ADMINCONSOLE.');
    });
});
