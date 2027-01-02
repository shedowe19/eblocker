import { afterEach, describe, expect, it, vi } from 'vitest';
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils';
import { nextTick, ref } from 'vue';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { settingsContextKey } from '../settings/context';
import FilterOverviewPage from '../settings/components/pages/FilterOverviewPage.vue';
import FilterDetailsPage from '../settings/components/pages/FilterDetailsPage.vue';

let wrapper: VueWrapper | undefined;

afterEach(() => {
    wrapper?.unmount();
    wrapper = undefined;
    document.body.innerHTML = '';
    delete (window as any).Element?.prototype?.scrollIntoView;
    delete (globalThis as any).HTMLElement?.prototype?.scrollIntoView;
});

const DEVICES = [
    {
        id: 1, name: 'Laptop', enabled: true, paused: false, isEblocker: false, isGateway: false,
        filterMode: 'AUTOMATIC', filterAdsEnabled: true, filterTrackersEnabled: true,
        malwareFilterEnabled: true, sslEnabled: true
    }
];

const LISTS = [
    {
        id: 13,
        name: { en: 'Ad Blocker', de: 'Werbe-Blocker' },
        type: 'PATTERN',
        category: 'ADS',
        url: 'https://lists.example/ads.txt',
        content: '||ads.example^\n||telemetry.001-studio.com^\n||other.example^\n',
        enabled: true,
        updateStatus: 'READY',
        providedByEblocker: true
    },
    {
        id: 14,
        name: { en: 'Other pattern list' },
        type: 'PATTERN',
        category: 'ADS',
        url: 'https://lists.example/other.txt',
        content: '||unrelated.example^\n',
        enabled: true,
        updateStatus: 'READY',
        providedByEblocker: false
    },
    {
        id: 3,
        name: { en: 'User custom domains', de: 'Eigene Domains' },
        type: 'DOMAIN',
        category: 'CUSTOM',
        url: 'https://lists.example/custom.txt',
        content: 'list-alpha.example\nother-custom.example\n',
        enabled: true,
        updateStatus: 'READY',
        providedByEblocker: false
    },
    {
        id: 0,
        name: { en: 'Domain Ad Blocker', de: 'Domain Werbe-Blocker' },
        type: 'DOMAIN',
        category: 'ADS',
        url: 'https://lists.example/domain-ads.txt',
        content: 'zero-domain.example\n',
        enabled: true,
        updateStatus: 'READY',
        providedByEblocker: true
    }
];

function makeContext(options: {
    query?: Record<string, string>;
    entry?: Record<string, any> | null;
    getTableData?: (() => any[]) | undefined;
    blockers?: Record<string, any>;
    getBlockers?: any;
    getById?: any;
} = {}) {
    const i18n = createI18n(settingsMessages, 'en');
    const logger = { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
    const scrollSpy = vi.fn();
    const elementPrototype = (window as any).Element?.prototype || (globalThis as any).HTMLElement?.prototype;
    if (elementPrototype) {
        elementPrototype.scrollIntoView = scrollSpy;
    }
    const blockers = options.blockers || {
        getBlockers: options.getBlockers || vi.fn(async (_reload: boolean, config?: any) => {
            const type = config?.params?.type;
            const category = config?.params?.category;
            if (type && category) {
                return { data: LISTS.filter((list) => list.type === type && list.category === category) };
            }
            return { data: LISTS };
        }),
        getFormatList: vi.fn(() => []),
        updateBlocker: vi.fn(async (entry: any) => ({ data: entry })),
        createBlocker: vi.fn(async (entry: any) => ({ data: entry })),
        deleteBlocker: vi.fn(async () => ({ data: {} }))
    };
    const router = {
        current: ref({
            name: 'filteroverview',
            params: options.entry
                ? {
                    param: {
                        entry: options.entry,
                        ...(options.getTableData ? { getTableData: options.getTableData } : {})
                    },
                    query: options.query || {}
                }
                : { query: options.query || {} },
            query: options.query || {},
            path: '#!/filter/overview'
        }),
        goToState: vi.fn()
    };
    const ctx: any = {
        api: {},
        i18n,
        logger,
        router,
        blockers,
        device: {
            getAll: vi.fn(async () => ({ data: DEVICES })),
            getById: options.getById || vi.fn(async (id: string) => ({ data: DEVICES.find((device) => String(device.id) === id) }))
        },
        dns: { loadDnsStatus: vi.fn(async () => ({ data: true })) },
        ssl: { getStatus: vi.fn(async () => ({ data: true })) },
        dnsStatistics: { getTotalStatistics: vi.fn(async () => ({ data: { summary: {} } })) },
        registration: { hasProductKey: vi.fn(() => true) },
        dialogService: {},
        notifications: { error: vi.fn(), info: vi.fn(), warning: vi.fn() }
    };
    return { ctx, i18n, router, blockers, scrollSpy, logger };
}

async function mountOverview(options: Parameters<typeof makeContext>[0] = {}) {
    const harness = makeContext(options);
    wrapper = mount(FilterOverviewPage, {
        global: { provide: { [settingsContextKey]: harness.ctx } },
        attachTo: document.body
    });
    await flushPromises();
    await nextTick();
    await flushPromises();
    await nextTick();
    await new Promise((resolve) => setTimeout(resolve, 0));
    await nextTick();
    return harness;
}

describe('FilterOverviewPage filter-list deep link', () => {
    it('resolves Ad Blocker blocker API id 13, highlights and scrolls the matching category row, and opens filter details with query prefill', async () => {
        const harness = await mountOverview({
            query: { listId: '13', highlight: '||telemetry.001-studio.com^', q: '||telemetry.001-studio.com^' }
        });
        const root = wrapper!;
        expect(harness.blockers.getBlockers).toHaveBeenCalledWith(true, { params: { includeContent: 'false' } });
        const deeplink = root.get('[data-filter-deeplink]');
        expect(deeplink.attributes('data-filter-deeplink')).toBe('matched');
        expect(deeplink.get('[data-filter-deeplink-matched]').text()).toContain('Matched list: Ad Blocker');
        expect(deeplink.get('[data-filter-deeplink-term]').text()).toContain('||telemetry.001-studio.com^');
        expect(deeplink.find('[data-filter-deeplink-direct]').exists()).toBe(false);
        const openButton = deeplink.get('[data-filter-deeplink-open]');
        expect(openButton.text()).toBe('Open filter details');
        expect(openButton.attributes('data-filter-deeplink-mode')).toBe('overview');
        const rows = root.findAll('tr[data-filter-row]');
        expect(rows).toHaveLength(1);
        expect(rows[0].attributes('data-filter-row')).toBe('PATTERN:ADS');
        expect(rows[0].classes()).toContain('ssl-rule-highlight');
        expect(rows[0].attributes('data-highlighted')).toBe('true');
        expect(harness.scrollSpy).toHaveBeenCalled();

        await openButton.trigger('click');
        expect(harness.router.goToState).toHaveBeenCalledTimes(1);
        const [state, params] = harness.router.goToState.mock.calls[0];
        expect(state).toBe('filterdetails');
        expect(params.query).toEqual({
            listId: '13', highlight: '||telemetry.001-studio.com^', q: '||telemetry.001-studio.com^',
            type: 'PATTERN', category: 'ADS'
        });
        expect(params.entry.type).toBe('PATTERN');
        expect(params.entry.category).toBe('ADS');
        expect(typeof params.getTableData).toBe('function');
        expect(params.getTableData().length).toBeGreaterThanOrEqual(1);

        // Clicking the highlighted category row also opens details with the same search/list/category query.
        await rows[0].trigger('click');
        expect(harness.router.goToState).toHaveBeenCalledTimes(2);
        expect(harness.router.goToState.mock.calls[1][1].query).toEqual({
            listId: '13', highlight: '||telemetry.001-studio.com^', q: '||telemetry.001-studio.com^',
            type: 'PATTERN', category: 'ADS'
        });
        expect(harness.logger.error).not.toHaveBeenCalled();
    });

    it('opens a custom DOMAIN/CUSTOM list (blocker API id 3) directly in filter details with synthesized entry and full query', async () => {
        const harness = await mountOverview({
            query: { listId: '3', highlight: 'list-alpha.example', q: 'list-alpha.example' }
        });
        const root = wrapper!;
        const deeplink = root.get('[data-filter-deeplink]');
        expect(deeplink.attributes('data-filter-deeplink')).toBe('direct');
        expect(deeplink.get('[data-filter-deeplink-matched]').text()).toContain('Matched list: User custom domains');
        expect(deeplink.get('[data-filter-deeplink-term]').text()).toContain('list-alpha.example');
        const directHint = deeplink.get('[data-filter-deeplink-direct]');
        expect(directHint.text()).toContain('not shown in the overview tables');
        const openButton = deeplink.get('[data-filter-deeplink-open]');
        expect(openButton.text()).toBe('Open list');
        expect(openButton.attributes('data-filter-deeplink-mode')).toBe('direct');
        expect(deeplink.find('[data-filter-deeplink-missing]').exists()).toBe(false);
        expect(root.findAll('tr[data-filter-row]')).toHaveLength(7);
        expect(root.find('[data-highlighted="true"]').exists()).toBe(false);
        expect(harness.scrollSpy).not.toHaveBeenCalled();

        await openButton.trigger('click');
        expect(harness.router.goToState).toHaveBeenCalledTimes(1);
        const [state, params] = harness.router.goToState.mock.calls[0];
        expect(state).toBe('filterdetails');
        expect(params.query).toEqual({
            listId: '3', highlight: 'list-alpha.example', q: 'list-alpha.example',
            type: 'DOMAIN', category: 'CUSTOM'
        });
        expect(params.entry).toEqual({ type: 'DOMAIN', category: 'CUSTOM', name: 'User custom domains' });
        expect(params.getTableData).toBeUndefined();
        expect(harness.logger.error).not.toHaveBeenCalled();
    });

    it('opens any other non-overview category (e.g. DOMAIN/PARENTAL_CONTROL) directly and localizes its name', async () => {
        const parentalLists = [
            {
                id: 5,
                name: { en: 'Social media', de: 'Soziale Medien' },
                type: 'DOMAIN',
                category: 'PARENTAL_CONTROL',
                url: 'https://lists.example/parental.txt',
                content: 'social.example\n',
                enabled: true,
                updateStatus: 'READY',
                providedByEblocker: true
            }
        ];
        const harness = await mountOverview({
            query: { listId: '5', highlight: 'social.example' },
            blockers: {
                getBlockers: vi.fn(async () => ({ data: parentalLists })),
                getFormatList: vi.fn(() => []),
                updateBlocker: vi.fn(async (entry: any) => ({ data: entry })),
                createBlocker: vi.fn(async (entry: any) => ({ data: entry })),
                deleteBlocker: vi.fn(async () => ({ data: {} }))
            }
        });
        const deeplink = wrapper!.get('[data-filter-deeplink]');
        expect(deeplink.attributes('data-filter-deeplink')).toBe('direct');
        expect(deeplink.get('[data-filter-deeplink-matched]').text()).toContain('Matched list: Social media');
        expect(deeplink.get('[data-filter-deeplink-term]').text()).toContain('social.example');
        await deeplink.get('[data-filter-deeplink-open]').trigger('click');
        const [, params] = harness.router.goToState.mock.calls[0];
        expect(params).toMatchObject({
            entry: { type: 'DOMAIN', category: 'PARENTAL_CONTROL', name: 'Social media' },
            query: { listId: '5', highlight: 'social.example', q: 'social.example', type: 'DOMAIN', category: 'PARENTAL_CONTROL' }
        });
    });

    it('resolves blocker API id 0 (first built-in list) in overview matched state and passes listId 0 to details', async () => {
        const harness = await mountOverview({
            query: { listId: '0', highlight: 'zero-domain.example', q: 'zero-domain.example' }
        });
        const root = wrapper!;
        expect(harness.blockers.getBlockers).toHaveBeenCalledWith(true, { params: { includeContent: 'false' } });
        const deeplink = root.get('[data-filter-deeplink]');
        expect(deeplink.attributes('data-filter-deeplink')).toBe('matched');
        expect(deeplink.get('[data-filter-deeplink-matched]').text()).toContain('Matched list: Domain Ad Blocker');
        expect(deeplink.get('[data-filter-deeplink-term]').text()).toContain('zero-domain.example');
        expect(deeplink.find('[data-filter-deeplink-missing]').exists()).toBe(false);
        const row = root.get('tr[data-filter-row="DOMAIN:ADS"]');
        expect(row.attributes('data-highlighted')).toBe('true');
        expect(row.classes()).toContain('ssl-rule-highlight');
        expect(harness.scrollSpy).toHaveBeenCalled();

        await deeplink.get('[data-filter-deeplink-open]').trigger('click');
        expect(harness.router.goToState).toHaveBeenCalledWith('filterdetails', expect.objectContaining({
            entry: expect.objectContaining({ type: 'DOMAIN', category: 'ADS' }),
            query: {
                listId: '0', highlight: 'zero-domain.example', q: 'zero-domain.example',
                type: 'DOMAIN', category: 'ADS'
            }
        }));
        await row.trigger('click');
        expect(harness.router.goToState).toHaveBeenLastCalledWith('filterdetails', expect.objectContaining({
            query: {
                listId: '0', highlight: 'zero-domain.example', q: 'zero-domain.example',
                type: 'DOMAIN', category: 'ADS'
            }
        }));
        expect(harness.logger.error).not.toHaveBeenCalled();
    });

    it('opens a direct custom list with blocker API id 0 and keeps listId 0 in the details query', async () => {
        const zeroCustom = [
            {
                id: 0,
                name: { en: 'Zero custom list' },
                type: 'DOMAIN',
                category: 'CUSTOM',
                url: 'https://lists.example/zero-custom.txt',
                content: 'zero-custom.example\n',
                enabled: true,
                updateStatus: 'READY',
                providedByEblocker: false
            }
        ];
        const harness = await mountOverview({
            query: { listId: '0', highlight: 'zero-custom.example' },
            blockers: {
                getBlockers: vi.fn(async () => ({ data: zeroCustom })),
                getFormatList: vi.fn(() => []),
                updateBlocker: vi.fn(async (entry: any) => ({ data: entry })),
                createBlocker: vi.fn(async (entry: any) => ({ data: entry })),
                deleteBlocker: vi.fn(async () => ({ data: {} }))
            }
        });
        const deeplink = wrapper!.get('[data-filter-deeplink]');
        expect(deeplink.attributes('data-filter-deeplink')).toBe('direct');
        expect(deeplink.get('[data-filter-deeplink-matched]').text()).toContain('Matched list: Zero custom list');
        expect(deeplink.find('[data-filter-deeplink-missing]').exists()).toBe(false);
        await deeplink.get('[data-filter-deeplink-open]').trigger('click');
        const [, params] = harness.router.goToState.mock.calls[0];
        expect(params).toMatchObject({
            entry: { type: 'DOMAIN', category: 'CUSTOM', name: 'Zero custom list' },
            query: { listId: '0', highlight: 'zero-custom.example', q: 'zero-custom.example', type: 'DOMAIN', category: 'CUSTOM' }
        });
    });

    it('treats empty, negative and malformed listId queries as absent on the overview', async () => {
        const getBlockers = vi.fn(async () => ({ data: LISTS }));
        for (const listId of ['', '-1', 'abc', '1.5', '00']) {
            wrapper?.unmount();
            wrapper = undefined;
            const harness = await mountOverview({ query: { listId }, getBlockers });
            expect(wrapper!.find('[data-filter-deeplink]').exists(), 'listId=' + JSON.stringify(listId)).toBe(false);
            expect(harness.router.goToState).not.toHaveBeenCalled();
            expect(harness.logger.error).not.toHaveBeenCalled();
        }
        expect(getBlockers).not.toHaveBeenCalled();
    });

    it('shows an honest missing notice for an unknown listId and does not navigate', async () => {
        const harness = await mountOverview({ query: { listId: '99', highlight: 'gone.example' } });
        const root = wrapper!;
        const deeplink = root.get('[data-filter-deeplink]');
        expect(deeplink.attributes('data-filter-deeplink')).toBe('missing');
        expect(deeplink.get('[data-filter-deeplink-missing]').attributes('role')).toBe('alert');
        expect(deeplink.get('[data-filter-deeplink-missing]').text()).toContain('#99');
        expect(deeplink.find('[data-filter-deeplink-open]').exists()).toBe(false);
        expect(root.findAll('tr[data-filter-row]').length).toBe(7);
        expect(harness.router.goToState).not.toHaveBeenCalled();
    });

    it('reports an existing list with malformed type or category honestly instead of as missing', async () => {
        const malformed = [
            {
                id: 7,
                name: { en: 'Weird list' },
                type: 'UNKNOWN',
                category: 'ADS',
                content: 'weird.example\n',
                enabled: true,
                updateStatus: 'READY',
                providedByEblocker: true
            }
        ];
        const harness = await mountOverview({
            query: { listId: '7', highlight: 'weird.example', q: 'weird.example' },
            blockers: {
                getBlockers: vi.fn(async () => ({ data: malformed })),
                getFormatList: vi.fn(() => []),
                updateBlocker: vi.fn(async (entry: any) => ({ data: entry })),
                createBlocker: vi.fn(async (entry: any) => ({ data: entry })),
                deleteBlocker: vi.fn(async () => ({ data: {} }))
            }
        });
        const deeplink = wrapper!.get('[data-filter-deeplink]');
        expect(deeplink.attributes('data-filter-deeplink')).toBe('invalid');
        const invalid = deeplink.get('[data-filter-deeplink-invalid]');
        expect(invalid.attributes('role')).toBe('alert');
        expect(invalid.text()).toContain('#7');
        expect(invalid.text()).toContain('type or category is not supported');
        expect(deeplink.find('[data-filter-deeplink-missing]').exists()).toBe(false);
        expect(deeplink.find('[data-filter-deeplink-open]').exists()).toBe(false);
        expect(deeplink.find('[data-filter-deeplink-matched]').exists()).toBe(false);
        expect(wrapper!.findAll('tr[data-filter-row]').length).toBe(7);
        expect(harness.router.goToState).not.toHaveBeenCalled();
        expect(harness.logger.error).not.toHaveBeenCalled();
    });

    it('shows a load error when filter lists cannot be fetched and keeps the normal overview without a deep link', async () => {
        const failing = await mountOverview({
            query: { listId: '7' },
            blockers: undefined,
            getBlockers: vi.fn(async () => { throw new Error('boom'); })
        });
        expect(wrapper!.get('[data-filter-deeplink]').attributes('data-filter-deeplink')).toBe('error');
        expect(wrapper!.get('[data-filter-deeplink-error]').attributes('role')).toBe('alert');
        expect(wrapper!.get('[data-filter-deeplink-error]').text()).toContain('could not be loaded');
        expect(failing.router.goToState).not.toHaveBeenCalled();

        wrapper!.unmount();
        wrapper = undefined;
        const normal = await mountOverview();
        expect(wrapper!.find('[data-filter-deeplink]').exists()).toBe(false);
        expect(wrapper!.findAll('tr[data-filter-row]').length).toBe(7);
        expect(normal.router.goToState).not.toHaveBeenCalled();
    });
});

describe('FilterDetailsPage deep link search and list highlight', () => {
    const entry = {
        id: 2,
        name: 'ADMINCONSOLE.FILTER_OVERVIEW.FILTER.PATTERN_ADS',
        type: 'PATTERN',
        category: 'ADS',
        usedBy: 1,
        devices: DEVICES,
        numBlocked: () => 0,
        isLicensed: true,
        dnsEnabled: true,
        sslStatus: true,
        sslDisabledDevices: [],
        sslGloballyDisabled: false,
        needsSsl: true
    };

    async function mountDetails(options: Parameters<typeof makeContext>[0] = {}) {
        const harness = makeContext({
            entry,
            query: { listId: '13', highlight: '||telemetry.001-studio.com^', q: '||telemetry.001-studio.com^' },
            ...options
        });
        wrapper = mount(FilterDetailsPage, {
            global: { provide: { [settingsContextKey]: harness.ctx } },
            attachTo: document.body
        });
        await flushPromises();
        await nextTick();
        await flushPromises();
        await nextTick();
        await new Promise((resolve) => setTimeout(resolve, 0));
        await nextTick();
        return harness;
    }

    it('prefills the search, highlights the referenced list, shows matching content entries and keeps the list visible', async () => {
        const harness = await mountDetails();
        const root = wrapper!;
        const search = root.get('[data-filter-search]');
        expect((search.element as HTMLInputElement).value).toBe('||telemetry.001-studio.com^');
        expect(root.get('[data-filter-details-deeplink]').attributes('data-deeplink-state')).toBe('found');
        expect(root.get('[data-filter-search-prefill]').text()).toContain('||telemetry.001-studio.com^');
        expect(harness.blockers.getBlockers).toHaveBeenCalledWith(true, { params: { type: 'PATTERN', category: 'ADS' } });
        const highlighted = root.get('tr[data-filter-list-id="13"]');
        expect(highlighted.classes()).toContain('ssl-rule-highlight');
        expect(highlighted.classes()).toContain('filter-list-highlight');
        expect(highlighted.attributes('data-highlighted')).toBe('true');
        expect(root.find('tr[data-filter-list-id="14"]').exists()).toBe(false);
        expect(root.get('[data-filter-content-matches]').text()).toContain('||telemetry.001-studio.com^');
        expect(harness.scrollSpy).toHaveBeenCalled();

        // Clearing the search shows all lists and removes match row.
        await search.setValue('');
        await nextTick();
        expect(root.findAll('tr[data-filter-list-id]').length).toBe(2);
        expect(root.get('[data-filter-content-matches]').text()).toContain('||telemetry.001-studio.com^');
        expect(root.get('tr[data-filter-list-id="13"]').classes()).toContain('ssl-rule-highlight');
    });

    it('shows an honest missing notice when the referenced list is not in the category', async () => {
        const harness = await mountDetails({
            query: { listId: '99', highlight: 'missing.example', q: 'missing.example' }
        });
        const root = wrapper!;
        expect(root.get('[data-filter-details-deeplink]').attributes('data-deeplink-state')).toBe('missing');
        expect(root.get('[data-filter-list-missing]').attributes('role')).toBe('alert');
        expect(root.get('[data-filter-list-missing]').text()).toContain('#99');
        expect(root.findAll('tr[data-filter-list-id]').length).toBe(0);
        expect(root.find('[data-highlighted="true"]').exists()).toBe(false);
        expect(harness.scrollSpy).not.toHaveBeenCalled();
    });

    it('explains honestly when the captured entry is not in the visible list content', async () => {
        const lists = [
            {
                id: 13,
                name: { en: 'Indexed pattern list' },
                type: 'PATTERN',
                category: 'ADS',
                url: 'https://lists.example/indexed.txt',
                content: '||other.example^\n',
                enabled: true,
                updateStatus: 'READY'
            }
        ];
        const harness = await mountDetails({
            blockers: {
                getBlockers: vi.fn(async () => ({ data: lists })),
                getFormatList: vi.fn(() => []),
                updateBlocker: vi.fn(async (value: any) => ({ data: value })),
                createBlocker: vi.fn(async (value: any) => ({ data: value })),
                deleteBlocker: vi.fn(async () => ({ data: {} }))
            }
        });
        const root = wrapper!;
        expect(root.get('tr[data-filter-list-id="13"]').attributes('data-highlighted')).toBe('true');
        expect(root.find('[data-filter-content-matches]').exists()).toBe(false);
        expect(root.get('[data-filter-no-content-match]').text()).toContain('||telemetry.001-studio.com^');
        expect(root.get('[data-filter-no-content-match]').text()).toContain('not found in the list content shown');
        expect(harness.scrollSpy).toHaveBeenCalled();
    });

    it('shows a deep-link load error with retry instead of staying in loading', async () => {
        let attempts = 0;
        const getBlockers = vi.fn(async () => {
            attempts += 1;
            if (attempts === 1) {
                throw new Error('boom');
            }
            return {
                data: LISTS.filter((list) => list.type === 'PATTERN' && list.category === 'ADS')
            };
        });
        const harness = await mountDetails({
            blockers: {
                getBlockers,
                getFormatList: vi.fn(() => []),
                updateBlocker: vi.fn(async (value: any) => ({ data: value })),
                createBlocker: vi.fn(async (value: any) => ({ data: value })),
                deleteBlocker: vi.fn(async () => ({ data: {} }))
            }
        });
        const root = wrapper!;
        expect(harness.logger.error).toHaveBeenCalled();
        const deeplink = root.get('[data-filter-details-deeplink]');
        expect(deeplink.attributes('data-deeplink-state')).toBe('error');
        const error = root.get('[data-filter-deeplink-error]');
        expect(error.attributes('role')).toBe('alert');
        expect(error.text()).toContain('could not be loaded');
        expect(root.find('[data-filter-list-missing]').exists()).toBe(false);
        expect(root.find('[data-filter-search-prefill]').exists()).toBe(false);

        await root.get('[data-filter-deeplink-retry]').trigger('click');
        await flushPromises();
        await nextTick();
        await flushPromises();
        await nextTick();
        expect(attempts).toBe(2);
        expect(root.get('[data-filter-details-deeplink]').attributes('data-deeplink-state')).toBe('found');
        expect(root.find('[data-filter-deeplink-error]').exists()).toBe(false);
        expect(root.get('tr[data-filter-list-id="13"]').attributes('data-highlighted')).toBe('true');
        expect(root.get('[data-filter-content-matches]').text()).toContain('||telemetry.001-studio.com^');
    });

    it('keeps case-insensitive search matching across name, description, url and content with cached haystacks', async () => {
        const lists = [
            {
                ...LISTS[0],
                content: '||Ads.Example^\n||ADS.example/path^\n||ads.EXAMPLE^\n||Other.Example^\n',
                description: { en: 'Tracker rules', de: 'Tracker-Regeln' }
            },
            {
                ...LISTS[1],
                description: { en: 'Other description', de: 'Andere Beschreibung' }
            },
            LISTS[2]
        ];
        const harness = await mountDetails({
            query: { listId: '13', highlight: 'ads.example', q: 'ads.example' },
            blockers: {
                getBlockers: vi.fn(async () => ({ data: lists })),
                getFormatList: vi.fn(() => []),
                updateBlocker: vi.fn(async (value: any) => ({ data: value })),
                createBlocker: vi.fn(async (value: any) => ({ data: value })),
                deleteBlocker: vi.fn(async () => ({ data: {} }))
            }
        });
        const root = wrapper!;
        expect(root.get('[data-filter-content-matches]').text()).toContain('||Ads.Example^');
        expect(root.findAll('[data-filter-content-matches] li')).toHaveLength(3);
        expect(harness.logger.error).not.toHaveBeenCalled();

        const visibleIds = () => root.findAll('tr[data-filter-list-id]')
            .map((row) => row.attributes('data-filter-list-id'));
        const search = root.get('[data-filter-search]');
        await search.setValue('TRACKER RULES');
        await nextTick();
        expect(visibleIds()).toEqual(['13']);
        await search.setValue('OTHER DESCRIPTION');
        await nextTick();
        expect(visibleIds()).toEqual(['13', '14']);
        await search.setValue('OTHER PATTERN LIST');
        await nextTick();
        expect(visibleIds()).toEqual(['13', '14']);
        await search.setValue('LISTS.EXAMPLE/OTHER');
        await nextTick();
        expect(visibleIds()).toEqual(['13', '14']);
        await search.setValue('UNRELATED.EXAMPLE');
        await nextTick();
        expect(visibleIds()).toEqual(['13', '14']);
        await search.setValue('NO-MATCH-ANYWHERE');
        await nextTick();
        expect(visibleIds()).toEqual(['13']);
    });

    it('preserves the jump query and table data when going back from a static-row deep link', async () => {
        const tableData = [{ type: 'PATTERN', category: 'ADS' }];
        const harness = await mountDetails({
            getTableData: () => tableData,
            query: {
                listId: '13', highlight: '||telemetry.001-studio.com^', q: '||telemetry.001-studio.com^',
                type: 'PATTERN', category: 'ADS'
            }
        });
        await wrapper!.findAll('button').find((button) => button.text().includes('Back'))!.trigger('click');
        expect(harness.router.goToState).toHaveBeenCalledWith('filteroverview', {
            getTableData: expect.any(Function),
            query: {
                listId: '13', highlight: '||telemetry.001-studio.com^', q: '||telemetry.001-studio.com^',
                type: 'PATTERN', category: 'ADS'
            }
        });
        const params = harness.router.goToState.mock.calls[0][1];
        expect(params.getTableData()).toBe(tableData);
    });

    it('shows an honest content-unavailable notice when the blocker list API returns no content', async () => {
        const cases: Array<{
            entry: Record<string, any> | null;
            query: Record<string, string>;
            lists: Array<Record<string, any>>;
        }> = [
            {
                entry,
                query: { listId: '13', highlight: '||telemetry.001-studio.com^', q: '||telemetry.001-studio.com^' },
                lists: [{ ...LISTS[0], content: null }, LISTS[1]]
            },
            {
                entry: null,
                query: {
                    listId: '3', type: 'DOMAIN', category: 'CUSTOM',
                    highlight: 'list-alpha.example', q: 'list-alpha.example'
                },
                lists: [{ ...LISTS[2], content: null }]
            }
        ];
        for (const testCase of cases) {
            wrapper?.unmount();
            wrapper = undefined;
            const harness = await mountDetails({
                entry: testCase.entry,
                query: testCase.query,
                blockers: {
                    getBlockers: vi.fn(async () => ({ data: testCase.lists })),
                    getFormatList: vi.fn(() => []),
                    updateBlocker: vi.fn(async (value: any) => ({ data: value })),
                    createBlocker: vi.fn(async (value: any) => ({ data: value })),
                    deleteBlocker: vi.fn(async () => ({ data: {} }))
                }
            });
            const root = wrapper!;
            expect(root.get('[data-filter-details-deeplink]').attributes('data-deeplink-state')).toBe('found');
            const note = root.get('[data-filter-content-unavailable]');
            expect(note.text()).toContain('Content matching is not available for this list');
            expect(root.find('[data-filter-no-content-match]').exists()).toBe(false);
            expect(root.find('[data-filter-content-matches]').exists()).toBe(false);
            expect(harness.logger.error).not.toHaveBeenCalled();
        }
    });

    it('loads and resolves a direct/hash-refreshed custom list deep link without a router entry param', async () => {
        const consoleError = vi.spyOn(console, 'error');
        try {
            const harness = await mountDetails({
                entry: null,
                query: {
                    listId: '3', type: 'DOMAIN', category: 'CUSTOM',
                    highlight: 'list-alpha.example', q: 'list-alpha.example'
                }
            });
            const root = wrapper!;
            expect(harness.blockers.getBlockers).toHaveBeenCalledWith(true, {
                params: { type: 'DOMAIN', category: 'CUSTOM' }
            });
            const search = root.get('[data-filter-search]');
            expect((search.element as HTMLInputElement).value).toBe('list-alpha.example');
            expect((search.element as HTMLInputElement).value.startsWith('.')).toBe(false);
            const deeplink = root.get('[data-filter-details-deeplink]');
            expect(deeplink.attributes('data-deeplink-state')).toBe('found');
            expect(root.get('[data-filter-search-prefill]').text()).toContain('list-alpha.example');
            expect(root.find('[data-filter-list-missing]').exists()).toBe(false);
            const highlighted = root.get('tr[data-filter-list-id="3"]');
            expect(highlighted.classes()).toContain('ssl-rule-highlight');
            expect(highlighted.classes()).toContain('filter-list-highlight');
            expect(highlighted.attributes('data-highlighted')).toBe('true');
            expect(root.get('[data-filter-content-matches]').text()).toContain('list-alpha.example');
            expect(root.get('.settings-filter-details-summary').text()).toContain('User custom domains');
            expect(harness.scrollSpy).toHaveBeenCalled();
            expect(harness.logger.error).not.toHaveBeenCalled();
            expect(consoleError).not.toHaveBeenCalled();
        } finally {
            consoleError.mockRestore();
        }
    });

    it('resolves a hash-refreshed static category deep link (Ad Blocker id 13) without a router entry param', async () => {
        const harness = await mountDetails({
            entry: null,
            query: {
                listId: '13', type: 'PATTERN', category: 'ADS',
                highlight: '||telemetry.001-studio.com^', q: '||telemetry.001-studio.com^'
            }
        });
        const root = wrapper!;
        expect(harness.blockers.getBlockers).toHaveBeenCalledWith(true, {
            params: { type: 'PATTERN', category: 'ADS' }
        });
        expect(root.get('[data-filter-details-deeplink]').attributes('data-deeplink-state')).toBe('found');
        expect((root.get('[data-filter-search]').element as HTMLInputElement).value)
            .toBe('||telemetry.001-studio.com^');
        expect(root.get('tr[data-filter-list-id="13"]').attributes('data-highlighted')).toBe('true');
        expect(root.get('[data-filter-content-matches]').text()).toContain('||telemetry.001-studio.com^');
        expect(root.get('.settings-filter-details-summary').text()).toContain('Pattern Ad Blocker');
        expect(harness.logger.error).not.toHaveBeenCalled();
    });

    it('shows an honest missing notice for a removed custom list on a direct hash-refreshed deep link', async () => {
        const harness = await mountDetails({
            entry: null,
            query: {
                listId: '3', type: 'DOMAIN', category: 'CUSTOM',
                highlight: 'list-alpha.example', q: 'list-alpha.example'
            },
            blockers: {
                getBlockers: vi.fn(async () => ({ data: [] })),
                getFormatList: vi.fn(() => []),
                updateBlocker: vi.fn(async (value: any) => ({ data: value })),
                createBlocker: vi.fn(async (value: any) => ({ data: value })),
                deleteBlocker: vi.fn(async () => ({ data: {} }))
            }
        });
        const root = wrapper!;
        expect(root.get('[data-filter-details-deeplink]').attributes('data-deeplink-state')).toBe('missing');
        const missing = root.get('[data-filter-list-missing]');
        expect(missing.attributes('role')).toBe('alert');
        expect(missing.text()).toContain('#3');
        expect(root.findAll('tr[data-filter-list-id]').length).toBe(0);
        expect(root.find('[data-highlighted="true"]').exists()).toBe(false);
        expect(root.get('.settings-filter-details-summary').text()).toContain('List #3');
        expect(harness.scrollSpy).not.toHaveBeenCalled();
    });

    it('finds and highlights blocker API id 0 on a direct/hash-refreshed details deep link', async () => {
        const harness = await mountDetails({
            entry: null,
            query: {
                listId: '0', type: 'DOMAIN', category: 'ADS',
                highlight: 'zero-domain.example', q: 'zero-domain.example'
            }
        });
        const root = wrapper!;
        expect(harness.blockers.getBlockers).toHaveBeenCalledWith(true, {
            params: { type: 'DOMAIN', category: 'ADS' }
        });
        expect(root.get('[data-filter-details-deeplink]').attributes('data-deeplink-state')).toBe('found');
        expect((root.get('[data-filter-search]').element as HTMLInputElement).value).toBe('zero-domain.example');
        expect(root.get('[data-filter-search-prefill]').text()).toContain('zero-domain.example');
        const highlighted = root.get('tr[data-filter-list-id="0"]');
        expect(highlighted.classes()).toContain('ssl-rule-highlight');
        expect(highlighted.classes()).toContain('filter-list-highlight');
        expect(highlighted.attributes('data-highlighted')).toBe('true');
        expect(root.get('[data-filter-content-matches]').text()).toContain('zero-domain.example');
        expect(root.get('.settings-filter-details-summary').text()).toContain('Domain Ad Blocker');
        expect(root.find('[data-filter-list-missing]').exists()).toBe(false);
        expect(harness.scrollSpy).toHaveBeenCalled();
        expect(harness.logger.error).not.toHaveBeenCalled();
    });

    it('shows the honest missing notice for listId 0 only when the blocker API does not contain id 0', async () => {
        const harness = await mountDetails({
            entry: null,
            query: {
                listId: '0', type: 'DOMAIN', category: 'ADS',
                highlight: 'zero-domain.example', q: 'zero-domain.example'
            },
            blockers: {
                getBlockers: vi.fn(async () => ({ data: [LISTS[0]] })),
                getFormatList: vi.fn(() => []),
                updateBlocker: vi.fn(async (value: any) => ({ data: value })),
                createBlocker: vi.fn(async (value: any) => ({ data: value })),
                deleteBlocker: vi.fn(async () => ({ data: {} }))
            }
        });
        const root = wrapper!;
        expect(root.get('[data-filter-details-deeplink]').attributes('data-deeplink-state')).toBe('missing');
        const missing = root.get('[data-filter-list-missing]');
        expect(missing.attributes('role')).toBe('alert');
        expect(missing.text()).toContain('#0');
        expect(root.findAll('tr[data-filter-list-id]').length).toBe(0);
        expect(root.find('[data-highlighted="true"]').exists()).toBe(false);
        expect(root.get('.settings-filter-details-summary').text()).toContain('Domain Ad Blocker');
        expect(harness.scrollSpy).not.toHaveBeenCalled();
    });

    it('routes a legacy details deep link with listId 0 back to the overview preserving listId 0', async () => {
        const harness = await mountDetails({
            entry: null,
            query: { listId: '0', highlight: 'zero-domain.example', q: 'zero-domain.example' }
        });
        expect(harness.router.goToState).toHaveBeenCalledWith('filteroverview', {
            query: { listId: '0', highlight: 'zero-domain.example', q: 'zero-domain.example' }
        });
        expect(harness.blockers.getBlockers).not.toHaveBeenCalled();
    });

    it('treats negative/malformed listId query values as no deep link on filter details', async () => {
        const harness = await mountDetails({
            entry: null,
            query: { listId: '-1', type: 'DOMAIN', category: 'ADS' }
        });
        const root = wrapper!;
        expect(harness.blockers.getBlockers).toHaveBeenCalledWith(true, {
            params: { type: 'DOMAIN', category: 'ADS' }
        });
        expect(root.find('[data-filter-details-deeplink]').exists()).toBe(false);
        expect(root.find('[data-filter-list-missing]').exists()).toBe(false);
        expect(harness.router.goToState).not.toHaveBeenCalled();
        expect(harness.logger.error).not.toHaveBeenCalled();
    });

    it('routes a legacy details deep link without type/category back to the overview with its jump query preserved', async () => {
        const harness = await mountDetails({
            entry: null,
            query: { listId: '3', highlight: 'list-alpha.example', q: 'list-alpha.example' }
        });
        expect(harness.router.goToState).toHaveBeenCalledWith('filteroverview', {
            query: { listId: '3', highlight: 'list-alpha.example', q: 'list-alpha.example' }
        });
        expect(harness.blockers.getBlockers).not.toHaveBeenCalled();
    });
});
