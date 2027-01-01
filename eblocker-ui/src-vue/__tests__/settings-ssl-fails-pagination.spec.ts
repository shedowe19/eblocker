import { readFileSync } from 'node:fs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick } from 'vue';
import SettingsApp from '../settings/App.vue';
import { createMockFetch, setLocation, setWindowWidth, type MockHandler, type MockResponseSpec } from './helpers';
import { makeSettingsRoutes, settingsFallback, settleSettings } from './settings-helpers';

function read(relativePath: string): string {
    return readFileSync(new URL(relativePath, import.meta.url), 'utf8');
}

function pad(value: number, length: number = 4): string {
    return String(value).padStart(length, '0');
}

function makeFixture(
    appCount: number,
    domainCount: number,
    options: { reverseApps?: boolean; reverseDomains?: boolean; enabledIds?: number[] } = {}
) {
    const devices = [{ id: 1, name: 'Laptop', ipAddresses: ['192.168.3.50'], displayName: 'Laptop (192.168.3.50)' }];
    const apps: Array<Record<string, any>> = [];
    const modules: Record<string, any> = {};
    for (let i = 1; i <= appCount; i++) {
        const number = options.reverseApps ? appCount - i + 1 : i;
        const name = 'App ' + pad(number);
        const enabled = (options.enabledIds || []).indexOf(i) > -1;
        apps.push({
            id: i, name, description: { en: name }, builtin: false, enabled, hidden: false,
            whitelistedDomainsIps: [], source: 'CUSTOM', modified: true
        });
        modules[String(i)] = {
            deviceIds: [1],
            domains: ['app-' + pad(i) + '.example'],
            lastOccurrence: 1766000000 + i
        };
    }
    const domains: Record<string, any> = {};
    const order: number[] = [];
    for (let i = 1; i <= domainCount; i++) {
        order.push(i);
    }
    if (options.reverseDomains) {
        order.reverse();
    }
    order.forEach((i) => {
        domains['domain-' + pad(i) + '.example'] = {
            deviceIds: [1],
            lastOccurrence: 1766000000 + i
        };
    });
    return { devices, apps, modules, domains };
}

describe('Settings HTTPS communication failure tables pagination, sorting and selection', () => {
    let wrapper: VueWrapper | undefined;

    beforeEach(() => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(2026, 11, 18, 12, 0, 0));
        setWindowWidth(1300);
        vi.spyOn(console, 'info').mockImplementation(() => undefined);
        vi.spyOn(console, 'warn').mockImplementation(() => undefined);
        vi.spyOn(console, 'error').mockImplementation(() => undefined);
        vi.spyOn(console, 'debug').mockImplementation(() => undefined);
    });

    afterEach(() => {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        vi.useRealTimers();
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
        localStorage.clear();
        sessionStorage.clear();
        setLocation('/settings/');
        document.body.innerHTML = '';
    });

    async function start(
        appCount: number,
        domainCount: number,
        options: { reverseApps?: boolean; reverseDomains?: boolean; enabledIds?: number[] } = {}
    ) {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        const fixture = makeFixture(appCount, domainCount, options);
        setLocation('/settings/#!/https/fails');
        const routes: Record<string, MockHandler | MockResponseSpec> = {
            'GET /api/adminconsole/ssl/errors/recording': { body: { enabled: true } },
            'GET /api/adminconsole/ssl/errors': { body: { modules: fixture.modules, domains: fixture.domains } },
            'DELETE /api/adminconsole/ssl/errors': { body: {} },
            'GET /api/adminconsole/trustedapps/all': { body: fixture.apps },
            'PUT /api/adminconsole/trustedapps/enable': (request: any) => ({ body: request.body }),
            'POST /api/adminconsole/ssl/whitelist': (request: any) => ({ body: request.body })
        };
        const mock = createMockFetch({ ...makeSettingsRoutes({ devices: fixture.devices }), ...routes }, settingsFallback);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp, { attachTo: document.body });
        await settleSettings();
        return mock;
    }

    function tableRows(scope: 'apps' | 'domains') {
        const table = wrapper!.find(`.ssl-fails-${scope}-table`);
        if (!table.exists()) {
            return [];
        }
        return table.findAll('tbody tr').filter((row) => !row.find('.settings-empty').exists());
    }

    function tableText(scope: 'apps' | 'domains'): string {
        const table = wrapper!.find(`.ssl-fails-${scope}-table`);
        return table.exists() ? table.text() : '';
    }

    const control = (scope: 'apps' | 'domains', selector: string) => wrapper!.get(`.ssl-fails-${scope}-controls ${selector}`);

    it('paginates both tables with 15 default, 15/30/50/100 choices, hit counts, pager and filter reset', async () => {
        await start(16, 16);

        expect(control('apps', '.ssl-fails-range').text()).toBe('1\u201315 of 16');
        expect(control('domains', '.ssl-fails-range').text()).toBe('1\u201315 of 16');
        expect(tableRows('apps')).toHaveLength(15);
        expect(tableRows('domains')).toHaveLength(15);
        const appSizes = wrapper!.get('#ssl-fails-apps-page-size');
        const domainSizes = wrapper!.get('#ssl-fails-domains-page-size');
        expect((appSizes.element as HTMLSelectElement).value).toBe('15');
        expect(appSizes.findAll('option').map((option) => option.attributes('value'))).toEqual(['15', '30', '50', '100']);
        expect(domainSizes.findAll('option').map((option) => option.attributes('value'))).toEqual(['15', '30', '50', '100']);
        expect(control('apps', '.ssl-fails-prev').attributes('disabled')).toBeDefined();
        expect(control('apps', '.ssl-fails-next').attributes('disabled')).toBeUndefined();
        expect(control('domains', '.ssl-fails-prev').attributes('disabled')).toBeDefined();
        expect(control('domains', '.ssl-fails-next').attributes('disabled')).toBeUndefined();

        // App pager does not move the domain table.
        await control('apps', '.ssl-fails-next').trigger('click');
        await nextTick();
        expect(control('apps', '.ssl-fails-range').text()).toBe('16\u201316 of 16');
        expect(tableRows('apps')).toHaveLength(1);
        expect(tableText('apps')).toContain('App 0016');
        expect(tableText('apps')).not.toContain('App 0001');
        expect(control('apps', '.ssl-fails-next').attributes('disabled')).toBeDefined();
        expect(control('apps', '.ssl-fails-prev').attributes('disabled')).toBeUndefined();
        expect(control('domains', '.ssl-fails-range').text()).toBe('1\u201315 of 16');
        expect(tableRows('domains')).toHaveLength(15);

        await control('apps', '.ssl-fails-prev').trigger('click');
        await nextTick();
        expect(control('apps', '.ssl-fails-range').text()).toBe('1\u201315 of 16');

        // Page size changes reset to page 1 and allow 30/50/100 rows.
        await control('apps', '.ssl-fails-next').trigger('click');
        await nextTick();
        await appSizes.setValue('30');
        await nextTick();
        expect(control('apps', '.ssl-fails-range').text()).toBe('1\u201316 of 16');
        expect(tableRows('apps')).toHaveLength(16);
        expect(control('apps', '.ssl-fails-next').attributes('disabled')).toBeDefined();
        await appSizes.setValue('50');
        await nextTick();
        expect(tableRows('apps')).toHaveLength(16);
        await appSizes.setValue('100');
        await nextTick();
        expect(tableRows('apps')).toHaveLength(16);
        await appSizes.setValue('15');
        await nextTick();
        expect(tableRows('apps')).toHaveLength(15);

        // Changing a search resets the page to 1; both searches stay independent.
        await control('apps', '.ssl-fails-next').trigger('click');
        await nextTick();
        expect(control('apps', '.ssl-fails-range').text()).toBe('16\u201316 of 16');
        const appSearch = wrapper!.get('#ssl-fails-app-search');
        const domainSearch = wrapper!.get('#ssl-fails-domain-search');
        await appSearch.setValue('App 0016');
        await nextTick();
        expect(control('apps', '.ssl-fails-range').text()).toBe('1\u20131 of 1');
        expect(tableRows('apps')).toHaveLength(1);
        expect(tableText('apps')).toContain('App 0016');
        expect(control('domains', '.ssl-fails-range').text()).toBe('1\u201315 of 16');
        expect(tableRows('domains')).toHaveLength(15);

        await appSearch.setValue('');
        await nextTick();
        expect(control('apps', '.ssl-fails-range').text()).toBe('1\u201315 of 16');

        await control('domains', '.ssl-fails-next').trigger('click');
        await nextTick();
        expect(control('domains', '.ssl-fails-range').text()).toBe('16\u201316 of 16');
        expect(tableRows('domains')).toHaveLength(1);
        expect(tableText('domains')).toContain('domain-0016.example');

        await domainSearch.setValue('domain-0015.example');
        await nextTick();
        expect(control('domains', '.ssl-fails-range').text()).toBe('1\u20131 of 1');
        expect(tableRows('domains')).toHaveLength(1);
        expect(tableText('domains')).toContain('domain-0015.example');
        expect(control('apps', '.ssl-fails-range').text()).toBe('1\u201315 of 16');

        await domainSizes.setValue('30');
        await domainSearch.setValue('');
        await nextTick();
        expect(tableRows('domains')).toHaveLength(16);
        expect(control('domains', '.ssl-fails-range').text()).toBe('1\u201316 of 16');
    });

    it('filters and sorts across all rows before slicing each page', async () => {
        await start(20, 20, { reverseApps: true, reverseDomains: true });
        const appRows = () => tableRows('apps');
        const domainRows = () => tableRows('domains');
        const headerButton = (scope: 'apps' | 'domains', label: string) =>
            wrapper!.findAll(`.ssl-fails-${scope}-table thead button`)
                .find((button) => button.text().includes(label))!;
        const headerCell = (scope: 'apps' | 'domains', label: string) =>
            wrapper!.findAll(`.ssl-fails-${scope}-table thead th`)
                .find((th) => th.text().includes(label))!;

        expect(appRows()[0].text()).toContain('App 0020');
        expect(domainRows()[0].text()).toContain('domain-0020.example');

        await headerButton('apps', 'App').trigger('click');
        await nextTick();
        expect(appRows()[0].text()).toContain('App 0001');
        expect(headerCell('apps', 'App').attributes('aria-sort')).toBe('ascending');
        expect(headerCell('apps', 'App').text()).toContain('▲');
        await headerButton('apps', 'App').trigger('click');
        await nextTick();
        expect(appRows()[0].text()).toContain('App 0020');
        expect(headerCell('apps', 'App').attributes('aria-sort')).toBe('descending');
        expect(headerCell('apps', 'App').text()).toContain('▼');

        // Sorting by last seen uses the raw timestamp across all rows.
        await headerButton('apps', 'Last Seen').trigger('click');
        await nextTick();
        expect(headerCell('apps', 'Last Seen').attributes('aria-sort')).toBe('ascending');
        await headerButton('apps', 'Last Seen').trigger('click');
        await nextTick();
        expect(headerCell('apps', 'Last Seen').attributes('aria-sort')).toBe('descending');
        expect(appRows()[0].text()).toContain('App 0001');

        // On page 2, sorting resets to page 1 and shows the global top row.
        await control('apps', '.ssl-fails-next').trigger('click');
        await nextTick();
        expect(control('apps', '.ssl-fails-range').text()).toBe('16\u201320 of 20');
        await headerButton('apps', 'App').trigger('click');
        await nextTick();
        expect(control('apps', '.ssl-fails-range').text()).toBe('1\u201315 of 20');
        expect(appRows()[0].text()).toContain('App 0001');

        // Filtering searches every page, not only the visible slice.
        await control('apps', '.ssl-fails-next').trigger('click');
        await nextTick();
        await wrapper!.get('#ssl-fails-app-search').setValue('App 0001');
        await nextTick();
        expect(control('apps', '.ssl-fails-range').text()).toBe('1\u20131 of 1');
        expect(appRows()).toHaveLength(1);
        expect(appRows()[0].text()).toContain('App 0001');

        // Domain table sorts globally as well.
        await headerButton('domains', 'Domain').trigger('click');
        await nextTick();
        expect(domainRows()[0].text()).toContain('domain-0001.example');
        expect(headerCell('domains', 'Domain').attributes('aria-sort')).toBe('ascending');
        await control('domains', '.ssl-fails-next').trigger('click');
        await nextTick();
        expect(control('domains', '.ssl-fails-range').text()).toBe('16\u201320 of 20');
        await headerButton('domains', 'Domain').trigger('click');
        await nextTick();
        expect(control('domains', '.ssl-fails-range').text()).toBe('1\u201315 of 20');
        expect(domainRows()[0].text()).toContain('domain-0020.example');
        expect(headerCell('domains', 'Domain').attributes('aria-sort')).toBe('descending');

        // The table scroll container keeps a sticky header within a bounded height.
        const source = read('../settings/components/pages/SslFailsPage.vue');
        expect(source).toMatch(/\.settings-ssl-fails-table-scroll\s*\{[^}]*max-height:[^}]*overflow:\s*auto;/s);
        expect(source).toMatch(/\.settings-ssl-fails-table-scroll thead th\s*\{[^}]*position:\s*sticky;[^}]*top:\s*0;/s);
    });

    it('handles 0, 1, 15, 16 and 1000 rows including empty filter results', async () => {
        // No recorded failures at all: no tables, informational text only.
        await start(0, 0);
        expect(wrapper!.find('.settings-ssl-fails-table-scroll').exists()).toBe(false);
        expect(wrapper!.find('.settings-ssl-fails').text()).toContain('No HTTPS communication failures recorded so far.');

        // 1 row: single page, both pager buttons disabled.
        await start(1, 1);
        expect(tableRows('apps')).toHaveLength(1);
        expect(tableRows('domains')).toHaveLength(1);
        expect(control('apps', '.ssl-fails-range').text()).toBe('1\u20131 of 1');
        expect(control('domains', '.ssl-fails-range').text()).toBe('1\u20131 of 1');
        expect(control('apps', '.ssl-fails-prev').attributes('disabled')).toBeDefined();
        expect(control('apps', '.ssl-fails-next').attributes('disabled')).toBeDefined();
        expect(control('domains', '.ssl-fails-prev').attributes('disabled')).toBeDefined();
        expect(control('domains', '.ssl-fails-next').attributes('disabled')).toBeDefined();

        // 0 filtered rows: empty row, zero hit count and disabled pager.
        await wrapper!.get('#ssl-fails-app-search').setValue('no-such-app');
        await wrapper!.get('#ssl-fails-domain-search').setValue('no-such-domain');
        await nextTick();
        expect(tableRows('apps')).toHaveLength(0);
        expect(tableRows('domains')).toHaveLength(0);
        expect(wrapper!.find('.ssl-fails-apps-table .settings-empty').exists()).toBe(true);
        expect(wrapper!.find('.ssl-fails-domains-table .settings-empty').exists()).toBe(true);
        expect(control('apps', '.ssl-fails-range').text()).toBe('0\u20130 of 0');
        expect(control('domains', '.ssl-fails-range').text()).toBe('0\u20130 of 0');
        expect(control('apps', '.ssl-fails-prev').attributes('disabled')).toBeDefined();
        expect(control('apps', '.ssl-fails-next').attributes('disabled')).toBeDefined();
        expect(control('domains', '.ssl-fails-prev').attributes('disabled')).toBeDefined();
        expect(control('domains', '.ssl-fails-next').attributes('disabled')).toBeDefined();

        // Exactly 15 rows: one full page, next disabled.
        await start(15, 15);
        expect(tableRows('apps')).toHaveLength(15);
        expect(tableRows('domains')).toHaveLength(15);
        expect(control('apps', '.ssl-fails-range').text()).toBe('1\u201315 of 15');
        expect(control('apps', '.ssl-fails-next').attributes('disabled')).toBeDefined();
        expect(control('domains', '.ssl-fails-range').text()).toBe('1\u201315 of 15');
        expect(control('domains', '.ssl-fails-next').attributes('disabled')).toBeDefined();

        // 16 rows: second page holds the single remaining row.
        await start(16, 16);
        expect(tableRows('apps')).toHaveLength(15);
        await control('apps', '.ssl-fails-next').trigger('click');
        await control('domains', '.ssl-fails-next').trigger('click');
        await nextTick();
        expect(tableRows('apps')).toHaveLength(1);
        expect(tableRows('domains')).toHaveLength(1);
        expect(control('apps', '.ssl-fails-range').text()).toBe('16\u201316 of 16');
        expect(control('domains', '.ssl-fails-range').text()).toBe('16\u201316 of 16');

        // 1000 rows: filter and sort cover all rows before pagination.
        await start(1000, 1000);
        expect(tableRows('apps')).toHaveLength(15);
        expect(tableRows('domains')).toHaveLength(15);
        expect(control('apps', '.ssl-fails-range').text()).toBe('1\u201315 of 1000');
        expect(control('domains', '.ssl-fails-range').text()).toBe('1\u201315 of 1000');
        await control('apps', '.ssl-fails-next').trigger('click');
        await nextTick();
        expect(control('apps', '.ssl-fails-range').text()).toBe('16\u201330 of 1000');
        expect(tableRows('apps')[0].text()).toContain('App 0016');

        const appSort = wrapper!.findAll('.ssl-fails-apps-table thead button').find((button) => button.text().includes('App'))!;
        await appSort.trigger('click');
        await appSort.trigger('click');
        await nextTick();
        expect(control('apps', '.ssl-fails-range').text()).toBe('1\u201315 of 1000');
        expect(tableRows('apps')[0].text()).toContain('App 1000');

        await wrapper!.get('#ssl-fails-apps-page-size').setValue('100');
        await nextTick();
        expect(tableRows('apps')).toHaveLength(100);
        expect(control('apps', '.ssl-fails-range').text()).toBe('1\u2013100 of 1000');
        expect(control('apps', '.ssl-fails-next').attributes('disabled')).toBeUndefined();

        await wrapper!.get('#ssl-fails-domain-search').setValue('domain-1000.example');
        await nextTick();
        expect(tableRows('domains')).toHaveLength(1);
        expect(tableText('domains')).toContain('domain-1000.example');
        expect(control('domains', '.ssl-fails-range').text()).toBe('1\u20131 of 1');
        expect(control('apps', '.ssl-fails-range').text()).toBe('1\u2013100 of 1000');
    });

    it('limits app and domain bulk selection to targets visible on the current page', async () => {
        const mock = await start(20, 20);

        // Apps: select a row on page 1, move to page 2 -> nothing visible selected.
        const appActionBar = () => wrapper!.findAll('.settings-action-bar')[0];
        await appActionBar().findAll('.eb-button-flat').find((button) => button.text().trim() === 'Edit')!.trigger('click');
        await nextTick();
        const appCheckboxes = () => wrapper!.findAll('.ssl-fails-apps-table tbody input[type="checkbox"]');
        const saveApps = () => appActionBar().findAll('button').find((button) => button.text().includes('Mark as trusted'))!;
        await appCheckboxes()[0].setValue(true);
        await nextTick();
        expect(saveApps().attributes('disabled')).toBeUndefined();

        await control('apps', '.ssl-fails-next').trigger('click');
        await nextTick();
        expect(tableRows('apps')).toHaveLength(5);
        expect(saveApps().attributes('disabled')).toBeDefined();
        await appCheckboxes()[0].setValue(true);
        await nextTick();
        expect(saveApps().attributes('disabled')).toBeUndefined();
        await saveApps().trigger('click');
        await settleSettings();
        const appPuts = mock.find('PUT', '/api/adminconsole/trustedapps/enable');
        expect(appPuts).toHaveLength(1);
        expect(appPuts[0].body).toEqual({ setEnabled: 'true', id: '16' });
        expect(saveApps().attributes('disabled')).toBeDefined();

        // Back on page 1 the earlier row is visible again and can be submitted then.
        await control('apps', '.ssl-fails-prev').trigger('click');
        await nextTick();
        expect(appCheckboxes()[0].element as HTMLInputElement).toHaveProperty('checked', true);

        // Domains: off-page checked domain is ignored by the bulk action.
        const domainActionBar = () => wrapper!.findAll('.settings-action-bar')[1];
        await domainActionBar().findAll('.eb-button-flat').find((button) => button.text().trim() === 'Edit')!.trigger('click');
        await nextTick();
        const domainCheckboxes = () => wrapper!.findAll('.ssl-fails-domains-table tbody input[type="checkbox"]');
        await domainCheckboxes()[0].setValue(true);
        await nextTick();
        expect((wrapper!.get('.settings-action-bar select').element as HTMLSelectElement).disabled).toBe(false);

        await control('domains', '.ssl-fails-next').trigger('click');
        await nextTick();
        expect(tableRows('domains')).toHaveLength(5);
        expect((wrapper!.get('.settings-action-bar select').element as HTMLSelectElement).disabled).toBe(true);
        await domainCheckboxes()[0].setValue(true);
        await nextTick();
        expect((wrapper!.get('.settings-action-bar select').element as HTMLSelectElement).disabled).toBe(false);
        await wrapper!.get('.settings-action-bar select').setValue('WHITELIST');
        await settleSettings();
        const legacyWarning = wrapper!.find('.settings-confirm-dialog');
        expect(legacyWarning.exists()).toBe(true);
        expect(legacyWarning.text()).toContain('Apps and trusted websites are legacy exceptions');
        expect(legacyWarning.text()).toContain('cover domain-0016.example and all subdomains');
        await legacyWarning.get('form').trigger('submit');
        await settleSettings();
        const dialog = wrapper!.find('.settings-trusted-domain-dialog');
        expect(dialog.exists()).toBe(true);
        const textarea = dialog.get('textarea');
        expect((textarea.element as HTMLTextAreaElement).value).toBe('domain-0016.example');
        await dialog.get('.eb-button-secondary').trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-trusted-domain-dialog').exists()).toBe(false);
    });
});
