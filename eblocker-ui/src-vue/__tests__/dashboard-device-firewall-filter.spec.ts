/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { nextTick } from 'vue';
import { mount, type DOMWrapper, type VueWrapper } from '@vue/test-utils';
import DashboardApp from '../dashboard/App.vue';
import { createMockFetch, setLocation, setWindowWidth, type MockHandler, type MockResponseSpec } from './helpers';
import { makeDashboardRoutes, settleDashboard, type DashboardRouteOptions } from './dashboard-helpers';

const RECORDER_URL = 'GET /api/dashboard/domain/recorder/1';
const RESET_URL = 'DELETE /api/dashboard/domain/recorder/1';
const FILTER_URL = 'PUT /api/dashboard/customdomainfilter/1';

const RECORDED_DOMAINS = {
    'www.example.com': { count: 8, blocked: false, patternBlocked: 0, patternPassed: 0 },
    'cdn.example.com': { count: 6, blocked: false, patternBlocked: 0, patternPassed: 3 },
    'tracker.example': { count: 5, blocked: false, patternBlocked: 2, patternPassed: 3 },
    // Backend reports not blocked, but every pattern request was blocked. The card
    // promotes this to "blocked", matching its existing row status semantics.
    'ads.example': { count: 4, blocked: false, patternBlocked: 3, patternPassed: 0 },
    'blocked.example': { count: 2, blocked: true, patternBlocked: 1, patternPassed: 1 },
    'zero.example.com': { count: 0, blocked: false, patternBlocked: 0, patternPassed: 0 }
};

const ALL_ROWS = [
    'www.example.com',
    'cdn.example.com',
    'tracker.example',
    'ads.example',
    'blocked.example',
    'zero.example.com'
];

function findButton(wrapper: VueWrapper | DOMWrapper<Element>, label: string): DOMWrapper<Element> {
    const button = wrapper.findAll('button, a').find((candidate) => candidate.text().trim().includes(label));
    if (!button) {
        throw new Error('Button not found: ' + label);
    }
    return button;
}

function statusOption(card: DOMWrapper<Element>, value: string): DOMWrapper<Element> {
    const option = card.find(`.firewall-status-option input[type="radio"][value="${value}"]`);
    if (!option.exists()) {
        throw new Error('Status filter option not found: ' + value);
    }
    return option;
}

function isChecked(card: DOMWrapper<Element>, value: string): boolean {
    return (statusOption(card, value).element as HTMLInputElement).checked;
}

async function selectStatus(card: DOMWrapper<Element>, value: string): Promise<void> {
    await statusOption(card, value).setValue(true);
    await nextTick();
}

function rowDomains(card: DOMWrapper<Element>): string[] {
    return card.findAll('.recorded-domain-row .domain-name').map((entry) => entry.text());
}

function rowFor(card: DOMWrapper<Element>, domain: string): DOMWrapper<Element> {
    const row = card.findAll('.recorded-domain-row').find((candidate) => candidate.text().includes(domain));
    if (!row) {
        throw new Error('Recorded domain row not found: ' + domain);
    }
    return row;
}

async function switchToDevice(wrapper: VueWrapper, deviceName: string): Promise<void> {
    const toggles = wrapper.findAll('.dashboard-dropdown-toggle');
    await toggles[0].trigger('click');
    await nextTick();
    const other = wrapper.findAll('.eblocker-dropdown-item')
        .find((item) => item.text().trim().includes('Other devices...'));
    if (other) {
        await other.trigger('click');
        await vi.advanceTimersByTimeAsync(0);
        await settleDashboard();
        await wrapper.find('#admin-password').setValue('admin-pass');
        await wrapper.find('.admin-login-dialog form').trigger('submit');
        await settleDashboard();
    }
    const deviceItem = wrapper.findAll('.admin-device-item')
        .find((item) => item.text().trim().includes(deviceName));
    if (!deviceItem) {
        throw new Error('Device not found: ' + deviceName);
    }
    await deviceItem.trigger('click');
    await vi.advanceTimersByTimeAsync(0);
    await settleDashboard();
}

describe('Dashboard device firewall status filter', () => {
    let wrapper: VueWrapper | undefined;

    beforeEach(() => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(2026, 11, 18, 12, 0, 0));
        setLocation('/dashboard/#!/main');
        setWindowWidth(1300);
        vi.stubGlobal('fetch', createMockFetch(makeDashboardRoutes()).fetchFn);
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

    async function start(
        options: DashboardRouteOptions = {},
        route?: (routes: ReturnType<typeof makeDashboardRoutes>) => Record<string, MockHandler | MockResponseSpec>
    ): Promise<ReturnType<typeof createMockFetch>> {
        const base = makeDashboardRoutes({
            cards: ['DEVICE_FIREWALL'],
            ...options,
            extraRoutes: {
                [RECORDER_URL]: { body: RECORDED_DOMAINS },
                ...(options.extraRoutes || {})
            }
        });
        const routes = route ? route(base) : base;
        const mock = createMockFetch(routes);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(DashboardApp);
        await settleDashboard();
        return mock;
    }

    it('shows all domains by default and exposes the localized status options with counts and icons', async () => {
        await start();
        const card = wrapper!.find('.dashboard-card-wrapper#DEVICE_FIREWALL');

        expect(rowDomains(card)).toEqual(ALL_ROWS);
        const filter = card.find('fieldset.firewall-status-filter');
        expect(filter.exists()).toBe(true);
        expect(filter.find('legend').text()).toBe('Status');

        const labels = card.findAll('.firewall-status-option').map((option) => option.text().replace(/\s+/g, ' ').trim());
        expect(labels).toEqual([
            'All (6)',
            'Allowed (3)',
            'Partially blocked (1)',
            'Blocked (2)'
        ]);
        expect(isChecked(card, 'all')).toBe(true);
        expect(isChecked(card, 'allowed')).toBe(false);
        expect(isChecked(card, 'partial')).toBe(false);
        expect(isChecked(card, 'blocked')).toBe(false);

        const inputs = card.findAll('.firewall-status-option input[type="radio"]');
        expect(inputs).toHaveLength(4);
        expect(inputs.every((input) => input.attributes('name') === 'firewall-status-filter')).toBe(true);
        expect(card.findAll('.firewall-status-option img').every((icon) => icon.attributes('aria-hidden') === 'true')).toBe(true);
        expect(rowFor(card, 'www.example.com').find('img').classes()).toContain('content-ok');
        expect(rowFor(card, 'tracker.example').find('img').classes()).toContain('orange');
        expect(rowFor(card, 'ads.example').find('img').classes()).toContain('content-error');
        expect(findButton(card, 'Apply').attributes('disabled')).toBeDefined();
    });

    it('filters allowed domains using the existing allowed-status semantics', async () => {
        await start();
        const card = wrapper!.find('.dashboard-card-wrapper#DEVICE_FIREWALL');

        await selectStatus(card, 'allowed');

        expect(isChecked(card, 'allowed')).toBe(true);
        expect(rowDomains(card)).toEqual(['www.example.com', 'cdn.example.com', 'zero.example.com']);
        expect(rowFor(card, 'zero.example.com').find('img').classes()).toContain('content-ok');
    });

    it('filters domains with some requests blocked by the pattern blocker', async () => {
        await start();
        const card = wrapper!.find('.dashboard-card-wrapper#DEVICE_FIREWALL');

        await selectStatus(card, 'partial');

        expect(rowDomains(card)).toEqual(['tracker.example']);
        expect(rowFor(card, 'tracker.example').find('img').classes()).toContain('orange');
    });

    it('filters blocked domains including domains whose pattern requests were all blocked', async () => {
        await start();
        const card = wrapper!.find('.dashboard-card-wrapper#DEVICE_FIREWALL');

        await selectStatus(card, 'blocked');

        expect(rowDomains(card)).toEqual(['ads.example', 'blocked.example']);
    });

    it('shows all domains again when switching back to all', async () => {
        await start();
        const card = wrapper!.find('.dashboard-card-wrapper#DEVICE_FIREWALL');

        await selectStatus(card, 'blocked');
        expect(rowDomains(card)).toEqual(['ads.example', 'blocked.example']);
        await selectStatus(card, 'all');

        expect(rowDomains(card)).toEqual(ALL_ROWS);
    });

    it('combines the status filter and text search with AND and shows the empty state', async () => {
        await start();
        const card = wrapper!.find('.dashboard-card-wrapper#DEVICE_FIREWALL');
        const search = card.find('.dashboard-filter-input input[type="search"]');

        await selectStatus(card, 'allowed');
        await search.setValue('cdn');
        await nextTick();
        expect(rowDomains(card)).toEqual(['cdn.example.com']);

        await search.setValue('tracker');
        await nextTick();
        expect(rowDomains(card)).toEqual([]);
        const empty = card.find('.recorded-domain-empty');
        expect(empty.exists()).toBe(true);
        expect(empty.text()).toBe('No domains for this filter');
        expect(empty.attributes('role')).toBe('status');
        expect(card.text()).not.toContain('No recorded domains yet');

        await selectStatus(card, 'partial');
        expect(rowDomains(card)).toEqual(['tracker.example']);
        expect(card.find('.recorded-domain-empty').exists()).toBe(false);

        await selectStatus(card, 'blocked');
        expect(rowDomains(card)).toEqual([]);
        expect(card.find('.recorded-domain-empty').text()).toBe('No domains for this filter');
    });

    it('resets the status filter and search on refresh and recalculates counts', async () => {
        const responses = [
            RECORDED_DOMAINS,
            {
                'fresh.example': { count: 3, blocked: false, patternBlocked: 0, patternPassed: 0 },
                'fresh-blocked.example': { count: 1, blocked: true, patternBlocked: 0, patternPassed: 0 }
            }
        ];
        let reads = 0;
        const mock = await start({}, (routes) => ({
            ...routes,
            [RECORDER_URL]: () => ({ body: responses[Math.min(reads++, responses.length - 1)] })
        }));
        const card = wrapper!.find('.dashboard-card-wrapper#DEVICE_FIREWALL');

        await selectStatus(card, 'partial');
        await card.find('.dashboard-filter-input input[type="search"]').setValue('tracker');
        await nextTick();
        expect(rowDomains(card)).toEqual(['tracker.example']);

        await findButton(card, 'Refresh').trigger('click');
        await settleDashboard();

        expect(reads).toBe(2);
        expect(rowDomains(card)).toEqual(['fresh.example', 'fresh-blocked.example']);
        expect(isChecked(card, 'all')).toBe(true);
        expect((card.find('.dashboard-filter-input input[type="search"]').element as HTMLInputElement).value).toBe('');
        const labels = card.findAll('.firewall-status-option').map((option) => option.text().replace(/\s+/g, ' ').trim());
        expect(labels).toEqual([
            'All (2)',
            'Allowed (1)',
            'Partially blocked (0)',
            'Blocked (1)'
        ]);
    });

    it('resets the status filter when clearing the dashboard view and hides the empty list controls', async () => {
        let cleared = false;
        const mock = await start({}, (routes) => ({
            ...routes,
            [RECORDER_URL]: () => ({ body: cleared ? {} : RECORDED_DOMAINS }),
            [RESET_URL]: () => {
                cleared = true;
                return { body: {} };
            }
        }));
        const card = wrapper!.find('.dashboard-card-wrapper#DEVICE_FIREWALL');

        await selectStatus(card, 'blocked');
        await findButton(card, 'Clear display only').trigger('click');
        await settleDashboard();

        expect(mock.count('DELETE', '/api/dashboard/domain/recorder/1')).toBe(1);
        expect(card.findAll('.recorded-domain-row')).toHaveLength(0);
        expect(card.find('.firewall-status-filter').exists()).toBe(false);
        expect(card.find('.recorded-domain-empty').exists()).toBe(false);
    });

    it('keeps hidden selections visible in the count and applies all selected domains', async () => {
        const mock = await start();
        const card = wrapper!.find('.dashboard-card-wrapper#DEVICE_FIREWALL');

        await selectStatus(card, 'allowed');
        await rowFor(card, 'www.example.com').find('input[type="checkbox"]').setValue(true);
        await nextTick();
        expect(card.find('.firewall-selection-summary').text()).toBe('1 domain(s) selected');

        await selectStatus(card, 'blocked');
        expect(rowDomains(card)).toEqual(['ads.example', 'blocked.example']);
        expect(card.find('.firewall-selection-summary').text()).toBe('1 domain(s) selected');
        expect(findButton(card, 'Apply').attributes('disabled')).toBeUndefined();

        await rowFor(card, 'ads.example').find('input[type="checkbox"]').setValue(true);
        await nextTick();
        expect(card.find('.firewall-selection-summary').text()).toBe('2 domain(s) selected');

        await card.find('.dashboard-filter-input input[type="search"]').setValue('does-not-exist');
        await nextTick();
        expect(card.find('.recorded-domain-empty').exists()).toBe(true);
        expect(card.find('.firewall-selection-summary').text()).toBe('2 domain(s) selected');

        await findButton(card, 'Apply').trigger('click');
        await settleDashboard();

        const put = mock.find('PUT', '/api/dashboard/customdomainfilter/1');
        expect(put).toHaveLength(1);
        expect((put[0].body as { blacklistedDomains: string[] }).blacklistedDomains).toEqual([
            'blocked.example',
            'www.example.com',
            'ads.example'
        ]);
        expect(wrapper!.text()).toContain('Added 2 domain(s) to the blocker list of Alice');
        expect(card.find('.firewall-selection-summary').exists()).toBe(false);
        expect(findButton(card, 'Apply').attributes('disabled')).toBeDefined();
    });

    it('applies the allow action to a domain selected in a filtered view', async () => {
        const mock = await start();
        const card = wrapper!.find('.dashboard-card-wrapper#DEVICE_FIREWALL');

        await selectStatus(card, 'partial');
        await rowFor(card, 'tracker.example').find('input[type="checkbox"]').setValue(true);
        await nextTick();
        await card.find('.firewall-actions select').setValue('allow');
        await findButton(card, 'Apply').trigger('click');
        await settleDashboard();

        const put = mock.find('PUT', '/api/dashboard/customdomainfilter/1');
        expect(put).toHaveLength(1);
        expect((put[0].body as { whitelistedDomains: string[] }).whitelistedDomains).toEqual([
            'allowed.example',
            'tracker.example'
        ]);
        expect((put[0].body as { blacklistedDomains: string[] }).blacklistedDomains).toEqual(['blocked.example']);
        expect(wrapper!.text()).toContain('Added 1 domain(s) to the exception list of Alice');
        expect(card.find('.firewall-selection-summary').exists()).toBe(false);
    });

    it('keeps selection state intact while switching status filters', async () => {
        await start();
        const card = wrapper!.find('.dashboard-card-wrapper#DEVICE_FIREWALL');

        await rowFor(card, 'cdn.example.com').find('input[type="checkbox"]').setValue(true);
        await nextTick();
        await selectStatus(card, 'blocked');
        await selectStatus(card, 'allowed');

        expect((rowFor(card, 'cdn.example.com').find('input[type="checkbox"]').element as HTMLInputElement).checked).toBe(true);
        expect(card.find('.firewall-selection-summary').text()).toBe('1 domain(s) selected');
    });

    it('renders German status labels, empty state, accessible names and selection summary', async () => {
        await start({ language: 'de' });
        const card = wrapper!.find('.dashboard-card-wrapper#DEVICE_FIREWALL');

        const labels = card.findAll('.firewall-status-option').map((option) => option.text().replace(/\s+/g, ' ').trim());
        expect(labels).toEqual([
            'Alle (6)',
            'Erlaubt (3)',
            'Teilweise blockiert (1)',
            'Blockiert (2)'
        ]);
        expect(card.find('.dashboard-filter-input input').attributes('placeholder')).toBe('Suche...');
        expect(card.find('.filter-clear').attributes('aria-label')).toBe('Suche löschen');
        expect(card.find('.firewall-actions select').attributes('aria-label')).toBe('Aktion auswählen');
        expect(rowFor(card, 'www.example.com').find('input[type="checkbox"]').attributes('aria-label'))
            .toBe('www.example.com auswählen');
        expect(rowFor(card, 'www.example.com').find('img').attributes('alt')).toBe('Alle Anfragen an diese Domain wurden erlaubt.');

        await selectStatus(card, 'allowed');
        await card.find('.dashboard-filter-input input[type="search"]').setValue('www');
        await nextTick();
        expect(rowDomains(card)).toEqual(['www.example.com']);

        await selectStatus(card, 'blocked');
        expect(card.find('.recorded-domain-empty').text()).toBe('Keine Domains für diesen Filter');

        await selectStatus(card, 'all');
        await rowFor(card, 'www.example.com').find('input[type="checkbox"]').setValue(true);
        await nextTick();
        expect(card.find('.firewall-selection-summary').text()).toBe('1 Domain(s) ausgewählt');
    });

    it('ignores a late response from the previous device and clears selection on device switch', async () => {
        let resolveA!: (spec: MockResponseSpec) => void;
        let resolveB!: (spec: MockResponseSpec) => void;
        const aDeferred = new Promise<MockResponseSpec>((resolve) => { resolveA = resolve; });
        const bDeferred = new Promise<MockResponseSpec>((resolve) => { resolveB = resolve; });
        let aCalls = 0;
        await start({}, (routes) => ({
            ...routes,
            [RECORDER_URL]: () => {
                aCalls++;
                if (aCalls === 1) {
                    return { body: { 'a-device.example': { count: 4, blocked: false, patternBlocked: 0, patternPassed: 0 } } };
                }
                return aDeferred;
            },
            'GET /api/dashboard/domain/recorder/2': () => bDeferred
        }));
        const card = wrapper!.find('.dashboard-card-wrapper#DEVICE_FIREWALL');
        expect(rowDomains(card)).toEqual(['a-device.example']);
        await rowFor(card, 'a-device.example').find('input[type="checkbox"]').setValue(true);
        await nextTick();
        expect(card.find('.firewall-selection-summary').text()).toBe('1 domain(s) selected');

        await findButton(card, 'Refresh').trigger('click');
        await settleDashboard();
        expect(aCalls).toBe(2);

        await switchToDevice(wrapper!, 'Phone');
        // Device A's rows and selection must disappear immediately while device B is loading.
        expect(rowDomains(card)).toEqual([]);
        expect(card.find('.firewall-selection-summary').exists()).toBe(false);

        resolveB({ body: { 'b-device.example': { count: 2, blocked: false, patternBlocked: 0, patternPassed: 0 } } });
        await settleDashboard();
        expect(rowDomains(card)).toEqual(['b-device.example']);
        expect((rowFor(card, 'b-device.example').find('input[type="checkbox"]').element as HTMLInputElement).checked).toBe(false);

        resolveA({ body: { 'stale-a.example': { count: 9, blocked: false, patternBlocked: 0, patternPassed: 0 } } });
        await settleDashboard();
        expect(rowDomains(card)).toEqual(['b-device.example']);
        expect(card.text()).not.toContain('stale-a.example');
        expect(card.text()).not.toContain('a-device.example');
        expect(card.find('.firewall-selection-summary').exists()).toBe(false);
    });

    it('does not keep a rejected block rule in the next allow request and shows the error', async () => {
        let filter = { blacklistedDomains: ['blocked.example'], whitelistedDomains: ['allowed.example'] };
        let putCalls = 0;
        const mock = await start({}, (routes) => ({
            ...routes,
            [RECORDER_URL]: {
                body: {
                    'a.test': { count: 2, blocked: false, patternBlocked: 0, patternPassed: 0 },
                    'b.test': { count: 1, blocked: false, patternBlocked: 0, patternPassed: 0 }
                }
            },
            'GET /api/dashboard/customdomainfilter/1': () => ({ body: filter }),
            [FILTER_URL]: (request) => {
                putCalls++;
                if (putCalls === 1) {
                    return { status: 500, statusText: 'Internal Server Error', body: 'block failed' };
                }
                filter = request.body as typeof filter;
                return { body: filter };
            }
        }));
        const card = wrapper!.find('.dashboard-card-wrapper#DEVICE_FIREWALL');
        await rowFor(card, 'a.test').find('input[type="checkbox"]').setValue(true);
        await nextTick();
        await findButton(card, 'Apply').trigger('click');
        await settleDashboard();

        expect(putCalls).toBe(1);
        expect(card.find('.firewall-error').exists()).toBe(true);
        expect(card.find('.firewall-error').attributes('role')).toBe('alert');
        expect(card.find('.firewall-error').text()).toBe('Could not save the changes.');
        expect(card.find('.firewall-selection-summary').text()).toBe('1 domain(s) selected');
        expect(wrapper!.text()).not.toContain('Added 1 domain(s) to the blocker list');

        await rowFor(card, 'a.test').find('input[type="checkbox"]').setValue(false);
        await rowFor(card, 'b.test').find('input[type="checkbox"]').setValue(true);
        await nextTick();
        await card.find('.firewall-actions select').setValue('allow');
        await findButton(card, 'Apply').trigger('click');
        await settleDashboard();

        expect(putCalls).toBe(2);
        const put = mock.find('PUT', '/api/dashboard/customdomainfilter/1');
        expect(put).toHaveLength(2);
        const second = put[1].body as { blacklistedDomains: string[]; whitelistedDomains: string[] };
        expect(second.blacklistedDomains).not.toContain('a.test');
        expect(second.blacklistedDomains).toEqual(['blocked.example']);
        expect(second.whitelistedDomains).toEqual(['allowed.example', 'b.test']);
        expect(card.find('.firewall-error').exists()).toBe(false);
        expect(wrapper!.text()).toContain('Added 1 domain(s) to the exception list of Alice');
    });

    it('moves an already allowed domain atomically to the blocklist after confirmation', async () => {
        let filter = { blacklistedDomains: ['blocked.example'], whitelistedDomains: ['allowed.example', 'a.test'] };
        const mock = await start({}, (routes) => ({
            ...routes,
            [RECORDER_URL]: {
                body: { 'a.test': { count: 1, blocked: false, patternBlocked: 0, patternPassed: 0 } }
            },
            'GET /api/dashboard/customdomainfilter/1': () => ({ body: filter }),
            [FILTER_URL]: (request) => {
                filter = request.body as typeof filter;
                return { body: filter };
            }
        }));
        const card = wrapper!.find('.dashboard-card-wrapper#DEVICE_FIREWALL');
        await rowFor(card, 'a.test').find('input[type="checkbox"]').setValue(true);
        await nextTick();
        await findButton(card, 'Apply').trigger('click');
        await settleDashboard();

        expect(mock.count('PUT', '/api/dashboard/customdomainfilter/1')).toBe(0);
        let dialog = wrapper!.find('.dashboard-dialog');
        expect(dialog.exists()).toBe(true);
        expect(dialog.text()).toContain('Switch rule?');
        await dialog.findAll('button').find((button) => button.text().trim() === 'Cancel')!.trigger('click');
        await settleDashboard();
        expect(mock.count('PUT', '/api/dashboard/customdomainfilter/1')).toBe(0);
        expect(card.find('.firewall-selection-summary').text()).toBe('1 domain(s) selected');

        await findButton(card, 'Apply').trigger('click');
        await settleDashboard();
        dialog = wrapper!.find('.dashboard-dialog');
        await dialog.find('form').trigger('submit');
        await settleDashboard();

        const put = mock.find('PUT', '/api/dashboard/customdomainfilter/1');
        expect(put).toHaveLength(1);
        expect(put[0].body).toEqual({
            blacklistedDomains: ['blocked.example', 'a.test'],
            whitelistedDomains: ['allowed.example']
        });
        expect(wrapper!.text()).toContain('Added 1 domain(s) to the blocker list of Alice');
        expect(card.find('.firewall-selection-summary').exists()).toBe(false);
    });

    it('moves an already blocked domain atomically to the passlist after confirmation', async () => {
        let filter = { blacklistedDomains: ['blocked.example', 'a.test'], whitelistedDomains: ['allowed.example'] };
        const mock = await start({}, (routes) => ({
            ...routes,
            [RECORDER_URL]: {
                body: { 'a.test': { count: 1, blocked: true, patternBlocked: 0, patternPassed: 0 } }
            },
            'GET /api/dashboard/customdomainfilter/1': () => ({ body: filter }),
            [FILTER_URL]: (request) => {
                filter = request.body as typeof filter;
                return { body: filter };
            }
        }));
        const card = wrapper!.find('.dashboard-card-wrapper#DEVICE_FIREWALL');
        await rowFor(card, 'a.test').find('input[type="checkbox"]').setValue(true);
        await nextTick();
        await card.find('.firewall-actions select').setValue('allow');
        await findButton(card, 'Apply').trigger('click');
        await settleDashboard();

        expect(mock.count('PUT', '/api/dashboard/customdomainfilter/1')).toBe(0);
        const dialog = wrapper!.find('.dashboard-dialog');
        expect(dialog.exists()).toBe(true);
        await dialog.find('form').trigger('submit');
        await settleDashboard();

        const put = mock.find('PUT', '/api/dashboard/customdomainfilter/1');
        expect(put).toHaveLength(1);
        expect(put[0].body).toEqual({
            blacklistedDomains: ['blocked.example'],
            whitelistedDomains: ['allowed.example', 'a.test']
        });
        expect(wrapper!.text()).toContain('Added 1 domain(s) to the exception list of Alice');
        expect(card.find('.firewall-selection-summary').exists()).toBe(false);
    });
});
