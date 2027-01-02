import { afterEach, describe, expect, it } from 'vitest';
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils';
import { nextTick } from 'vue';
import StatisticsFirewallPanel from '../settings/components/developer/statistics/StatisticsFirewallPanel.vue';
import type { AnalysisContext } from '../settings/services/analysisContext';
import {
    makeStatisticsTestContext,
    provideSettings,
    firewallResponse
} from './statistics-test-helpers';
import { connectionDecisionItem, decisionItem, decisionResponse } from './decision-test-helpers';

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

function mountFirewall(options: {
    context?: AnalysisContext;
    language?: 'en' | 'de';
    decisionsStatus?: number;
    decisionsBody?: unknown;
} = {}) {
    const testCtx = makeStatisticsTestContext({
        language: options.language || 'en',
        fallback: (request: any) => {
            const url = new URL(request.url, 'http://localhost');
            if (url.pathname === '/api/adminconsole/developer/statistics/firewall/decisions') {
                if (options.decisionsStatus && options.decisionsStatus !== 200) {
                    return { status: options.decisionsStatus, body: options.decisionsBody || { error: 'error' } };
                }
                return { body: options.decisionsBody || decisionResponse() };
            }
            return { status: 404, body: { error: 'not found' } };
        }
    });
    wrapper = mount(StatisticsFirewallPanel, {
        props: {
            data: firewallResponse({
                windowDomains: {
                    domains: {
                        allowed: 1, partiallyBlocked: 1, blocked: 2, total: 4,
                        dnsRequests: 4, patternDecisions: 2, status: 'partial', reason: 'bin_resolution'
                    },
                    topDomains: [
                        {
                            domain: 'mixed.example', status: 'partiallyBlocked', requests: 2, dnsRequests: 2,
                            patternDecisions: 1, blockedRequests: 1, allowedRequests: 1,
                            patternBlocked: 1, patternPassed: 1, deviceIds: ['device:1']
                        }
                    ],
                    totalDomains: 4,
                    status: 'partial',
                    reason: 'bin_resolution',
                    resolutionSeconds: 3600,
                    from: '2030-01-01T09:00:00Z',
                    to: '2030-01-01T10:00:00Z',
                    coveredFrom: '2030-01-01T09:00:00Z',
                    coveredTo: '2030-01-01T10:00:00Z',
                    binsIncluded: 1,
                    boundaryBins: 0,
                    boundaryPartial: false
                }
            }),
            requestedContext: options.context || DEFAULT_CONTEXT,
            loading: false,
            error: null
        },
        global: provideSettings(testCtx.ctx)
    });
    const decisionRequests = () => testCtx.mock.requests
        .filter((request) => request.url.includes('/firewall/decisions'));
    const lastDecisionUrl = () => {
        const requests = decisionRequests();
        return new URL(requests[requests.length - 1].url, 'http://localhost');
    };
    return { wrapper, testCtx, decisionRequests, lastDecisionUrl };
}

describe('StatisticsFirewallPanel decision breakdown integration', () => {
    it('keeps legacy aggregate blocks and labels separate while loading decisions only on expand', async () => {
        const mounted = mountFirewall();
        const root = mounted.wrapper;
        expect(root.get('[data-firewall-domains]').text()).toContain('Domains (full recording)');
        expect(root.get('[data-firewall-domains]').text()).toContain('Domain counters come from the domain recorder');
        expect(root.get('[data-firewall-window-domains]').text()).toContain('Window domains (recording bins)');
        const decisions = root.get('[data-firewall-decisions]');
        expect(decisions.text()).toContain('Decisions (time window)');
        expect(decisions.text()).toContain('The blocks above (domains, window domains) are recording aggregates');
        expect(decisions.text()).toContain('the counts are not mixed');
        expect(root.findAll('thead th').some((th) => th.text() === 'Decisions')).toBe(true);
        expect(mounted.decisionRequests()).toHaveLength(0);
        expect(root.find('[data-firewall-decisions-panel]').exists()).toBe(false);
        // Existing links remain unchanged.
        expect(root.find('[data-open-doctor="PF_DOMAIN_RECORDING"]').exists()).toBe(true);
        expect(root.find('[data-open-doctor="MANUAL_RECORDING"]').exists()).toBe(true);
        expect(root.find('[data-open-doctor="DEVICE_ANALYSIS"]').exists()).toBe(true);

        await root.get('[data-decisions-toggle]').trigger('click');
        await flushPromises();
        expect(root.get('[data-decisions-toggle]').attributes('aria-expanded')).toBe('true');
        expect(mounted.decisionRequests()).toHaveLength(1);
        const url = mounted.lastDecisionUrl();
        expect(Array.from(url.searchParams.keys()).sort()).toEqual(['preset', 'view']);
        expect(url.searchParams.get('preset')).toBe('1h');
        expect(url.searchParams.get('view')).toBe('all');
        const panel = root.get('[data-firewall-decisions-panel]');
        expect(panel.text()).toContain('mix.example');
        expect(panel.text()).toContain('Partially blocked');
        expect(panel.text()).toContain('Test domain list');
        // Rule-jump and scope-handoff actions are wired to fixed routes and do not apply rules directly.
        const jumpButton = panel.get('table.pf-decisions-table [data-action="jump"]');
        expect(jumpButton.text()).toBe('Jump to rule');
        await jumpButton.trigger('click');
        expect(mounted.testCtx.router.goToState).toHaveBeenCalledWith('filteroverview', {
            query: { listId: '7', highlight: 'mix.example', q: 'mix.example' }
        });
        const handoffButton = panel.get('table.pf-decisions-table [data-action="handoff"]');
        expect(handoffButton.text()).toBe('Take over into central list');
        await handoffButton.trigger('click');
        expect(mounted.testCtx.router.goToState).toHaveBeenCalledWith('devicedetails', expect.objectContaining({
            initialTab: 'rules',
            query: {
                deviceId: 'device:1', tab: 'rules', domain: 'mix.example',
                action: 'ALLOW', includeSubdomains: 'false', source: 'decisions'
            }
        }));
        expect(mounted.testCtx.mock.requests.filter((request) =>
            request.method === 'POST' && request.url.includes('centraldomainrules'))).toHaveLength(0);
        // Legacy counts stay untouched by decision rows.
        expect(root.get('[data-firewall-domains]').text()).toContain('Partially blocked');
        expect(root.get('[data-firewall-window-domains]').text()).toContain('mixed.example');

        await root.get('[data-decisions-toggle]').trigger('click');
        await nextTick();
        expect(root.find('[data-firewall-decisions-panel]').exists()).toBe(false);
        expect(root.get('[data-decisions-toggle]').attributes('aria-expanded')).toBe('false');
    });

    it('uses the current statistics toolbar range and device filter, reloads on context change and hides device column for a fixed device', async () => {
        const context: AnalysisContext = {
            range: { from: '2030-01-01T09:00:00Z', to: '2030-01-01T10:00:00Z' },
            compare: 'previous',
            unit: 'auto',
            deviceId: 'device:1'
        };
        const mounted = mountFirewall({ context });
        await mounted.wrapper.get('[data-decisions-toggle]').trigger('click');
        await flushPromises();
        expect(mounted.decisionRequests()).toHaveLength(1);
        let url = mounted.lastDecisionUrl();
        expect(url.searchParams.get('from')).toBe('2030-01-01T09:00:00Z');
        expect(url.searchParams.get('to')).toBe('2030-01-01T10:00:00Z');
        expect(url.searchParams.get('deviceId')).toBe('device:1');
        expect(url.searchParams.get('view')).toBe('all');
        expect(url.searchParams.has('compare')).toBe(false);
        expect(url.searchParams.has('unit')).toBe(false);
        const headers = mounted.wrapper.findAll('[data-firewall-decisions-panel] table.pf-decisions-table thead th')
            .map((th) => th.text());
        expect(headers).not.toContain('Device');

        await mounted.wrapper.setProps({
            requestedContext: { ...context, range: { preset: '6h' } }
        });
        await flushPromises();
        expect(mounted.decisionRequests()).toHaveLength(2);
        url = mounted.lastDecisionUrl();
        expect(url.searchParams.get('preset')).toBe('6h');
        expect(url.searchParams.get('from')).toBeNull();
        expect(url.searchParams.get('deviceId')).toBe('device:1');
    });

    it('opens the inline panel filtered to a target from aggregate domain rows', async () => {
        const mounted = mountFirewall();
        const rowButton = mounted.wrapper.get('[data-window-domain="mixed.example"] [data-decisions-target]');
        expect(rowButton.text()).toBe('Show decisions');
        await rowButton.trigger('click');
        await flushPromises();
        expect(mounted.wrapper.get('[data-decisions-toggle]').attributes('aria-expanded')).toBe('true');
        expect(mounted.decisionRequests()).toHaveLength(1);
        let url = mounted.lastDecisionUrl();
        expect(url.searchParams.get('target')).toBe('mixed.example');
        expect(url.searchParams.get('view')).toBe('all');
        expect(mounted.wrapper.get('[data-decisions-active-target]').text()).toContain('mixed.example');

        const otherButton = mounted.wrapper.get('[data-domain="blocked.example"] [data-decisions-target]');
        await otherButton.trigger('click');
        await flushPromises();
        expect(mounted.decisionRequests()).toHaveLength(2);
        url = mounted.lastDecisionUrl();
        expect(url.searchParams.get('target')).toBe('blocked.example');
        expect(mounted.wrapper.get('[data-decisions-active-target]').text()).toContain('blocked.example');
    });

    it('shows the existing statistics inactive error when the decisions endpoint returns 403', async () => {
        const mounted = mountFirewall({
            context: { ...DEFAULT_CONTEXT, deviceId: 'device:1' },
            decisionsStatus: 403,
            decisionsBody: { error: 'adminconsole.developer.error.inactive' }
        });
        await mounted.wrapper.get('[data-decisions-toggle]').trigger('click');
        await flushPromises();
        const panel = mounted.wrapper.get('[data-firewall-decisions-panel]');
        expect(panel.get('[data-decisions-error]').text()).toContain('Developer Mode is not active.');
        expect(panel.get('[data-decisions-error] button').text()).toContain('Try again');
    });

    it('renders TLS/QUIC connection context rows without changing decision summary or legacy counts', async () => {
        const body = decisionResponse({
            items: [
                decisionItem({ id: 'device:1:1044', target: 'mix.example', layer: 'DNS' }),
                connectionDecisionItem({
                    id: 'device:1:2001', target: 'mix.example', layer: 'TLS',
                    source: 'sink-tls', decision: 'allowed'
                }),
                connectionDecisionItem({
                    id: 'device:1:2002', target: 'mix.example', layer: 'QUIC',
                    source: 'sink-quic', decision: 'blocked'
                })
            ],
            summary: { attempts: 4, allowed: 1, blocked: 3, targets: 2, partialTargets: 1, stageMixTargets: 1, scanTruncated: false }
        });
        const mounted = mountFirewall({ decisionsBody: body });
        await mounted.wrapper.get('[data-decisions-toggle]').trigger('click');
        await flushPromises();
        const panel = mounted.wrapper.get('[data-firewall-decisions-panel]');
        expect(panel.get('[data-summary="attempts"]').text()).toBe('4');
        expect(panel.get('[data-summary="allowed"]').text()).toBe('1');
        expect(panel.get('[data-summary="blocked"]').text()).toBe('3');
        expect(panel.get('[data-summary="targets"]').text()).toBe('2');
        expect(panel.get('[data-summary="partialTargets"]').text()).toBe('1');
        expect(panel.find('[data-decisions-connection-note]').exists()).toBe(true);
        const allowedRow = panel.get('tr[data-decision-id="device:1:2001"]');
        expect(allowedRow.attributes('data-item-kind')).toBe('connection');
        expect(allowedRow.get('[data-kind-chip="connection"]').text()).toBe('Connection');
        expect(allowedRow.get('.pf-decisions-badge').findAll('span')[1].text()).toBe('Connection allowed');
        expect(allowedRow.find('[data-action="jump"]').exists()).toBe(false);
        expect(allowedRow.find('[data-action="handoff"]').exists()).toBe(false);
        const blockedRow = panel.get('tr[data-decision-id="device:1:2002"]');
        expect(blockedRow.get('.pf-decisions-badge').findAll('span')[1].text()).toBe('Connection blocked or failed');
        expect(blockedRow.get('[data-decision-actions]').findAll('button')).toHaveLength(0);
        // Legacy aggregate blocks remain separate and unchanged.
        expect(mounted.wrapper.get('[data-firewall-domains]').text()).toContain('Partially blocked');
        expect(mounted.wrapper.get('[data-firewall-window-domains]').text()).toContain('mixed.example');
    });

    it('renders German statistics labels and shared decision controls', async () => {
        const mounted = mountFirewall({
            language: 'de',
            decisionsBody: decisionResponse({ page: { limit: 50, hasMore: true, nextCursor: 'next', scanned: 4 } })
        });
        expect(mounted.wrapper.get('[data-firewall-decisions]').text()).toContain('Entscheidungen (Zeitfenster)');
        expect(mounted.wrapper.get('[data-firewall-decisions]').text()).toContain('Die Blöcke oben');
        await mounted.wrapper.get('[data-decisions-toggle]').trigger('click');
        await flushPromises();
        const sectionText = mounted.wrapper.get('[data-firewall-decisions]').text();
        expect(sectionText).toContain('Aufschlüsselung ausblenden');
        const text = mounted.wrapper.get('[data-firewall-decisions-panel]').text();
        expect(text).toContain('Teilweise blockiert');
        expect(text).toContain('Mehr laden');
        expect(text).toContain('Aktualisieren');
        expect(sectionText).not.toContain('ADMINCONSOLE.');
    });
});
