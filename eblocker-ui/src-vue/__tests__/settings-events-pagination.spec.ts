import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick } from 'vue';
import SettingsApp from '../settings/App.vue';
import { createMockFetch, setLocation, setWindowWidth, type MockHandler, type MockResponseSpec } from './helpers';
import { makeSettingsRoutes, settingsFallback, settleSettings } from './settings-helpers';

function makeEvents(count: number) {
    const events: Array<Record<string, any>> = [];
    for (let i = 0; i < count; i++) {
        const timestamp = 1766000000 + i * 60;
        if (i % 3 === 0) {
            events.push({
                timestamp,
                type: 'CONFIGURATION_BACKUP_RESTORED',
                eventDetails: { clientFileName: 'backup-' + i + '.eblcfg' }
            });
        } else {
            events.push({ timestamp, type: 'ICAP_SERVER_STARTED', eventDetails: {} });
        }
    }
    return events;
}

describe('Settings system events pagination and local filtering', () => {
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

    async function start(routes: Record<string, MockHandler | MockResponseSpec>) {
        setLocation('/settings/#!/system/events');
        const mock = createMockFetch({ ...makeSettingsRoutes(), ...routes }, settingsFallback);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp, { attachTo: document.body });
        await settleSettings();
        return mock;
    }

    function rows() {
        return wrapper!.findAll('.settings-events-view tbody tr').filter((row) => !row.find('.settings-empty').exists());
    }

    it('defaults to 15 rows, offers 10/15/25/50/100, paginates and shows hit counts', async () => {
        await start({ 'GET /api/adminconsole/events': { body: makeEvents(30) } });
        expect(rows()).toHaveLength(15);
        const pageSize = wrapper!.get('#events-page-size');
        expect((pageSize.element as HTMLSelectElement).value).toBe('15');
        expect(pageSize.findAll('option').map((option) => option.attributes('value'))).toEqual(['10', '15', '25', '50', '100']);
        expect(wrapper!.get('.events-range').text()).toBe('1–15 of 30');

        const next = () => wrapper!.findAll('.events-pager button').find((button) => button.text().trim() === 'Next')!;
        const prev = () => wrapper!.findAll('.events-pager button').find((button) => button.text().trim() === 'Previous')!;
        expect(next().attributes('disabled')).toBeUndefined();
        expect(prev().attributes('disabled')).toBeDefined();
        await next().trigger('click');
        await nextTick();
        expect(rows()).toHaveLength(15);
        expect(wrapper!.get('.events-range').text()).toBe('16–30 of 30');
        expect(next().attributes('disabled')).toBeDefined();
        expect(prev().attributes('disabled')).toBeUndefined();
        await prev().trigger('click');
        await nextTick();
        expect(wrapper!.get('.events-range').text()).toBe('1–15 of 30');

        await pageSize.setValue('10');
        await nextTick();
        expect(rows()).toHaveLength(10);
        expect(wrapper!.get('.events-range').text()).toBe('1–10 of 30');
        await next().trigger('click');
        await nextTick();
        expect(wrapper!.get('.events-range').text()).toBe('11–20 of 30');
    });

    it('filters date, time and message live across all loaded rows with hit count and page reset', async () => {
        await start({ 'GET /api/adminconsole/events': { body: makeEvents(30) } });
        const next = () => wrapper!.findAll('.events-pager button').find((button) => button.text().trim() === 'Next')!;
        await next().trigger('click');
        await nextTick();
        expect(wrapper!.get('.events-range').text()).toBe('16–30 of 30');

        const search = wrapper!.get('#events-search');
        await search.setValue('backup-18.eblcfg');
        await nextTick();
        expect(rows()).toHaveLength(1);
        expect(rows()[0].text()).toContain('backup-18.eblcfg');
        expect(wrapper!.get('.events-range').text()).toBe('1–1 of 1');

        // Message filtering finds rows on every page, not just the visible page.
        await search.setValue('started');
        await nextTick();
        expect(rows()).toHaveLength(15);
        expect(wrapper!.get('.events-range').text()).toBe('1–15 of 20');
        await next().trigger('click');
        await nextTick();
        expect(rows()).toHaveLength(5);
        expect(wrapper!.get('.events-range').text()).toBe('16–20 of 20');
        expect(wrapper!.find('#events-page-size').exists()).toBe(true);

        // Date and time are searchable as displayed.
        const firstDate = rows()[0].findAll('td')[0].text();
        const firstTime = rows()[0].findAll('td')[1].text();
        await search.setValue(firstDate + ' ' + firstTime);
        await nextTick();
        expect(rows().length).toBeGreaterThanOrEqual(1);

        await search.setValue('does-not-match-anything');
        await nextTick();
        expect(rows()).toHaveLength(0);
        expect(wrapper!.find('.settings-events-view .settings-empty').text()).toBe('No matching events.');
        expect(wrapper!.get('.events-range').text()).toBe('0–0 of 0');
    });

    it('removes ineffective checkboxes, explains the delete scope and disables removal while searching', async () => {
        let events = makeEvents(6);
        const mock = await start({
            'GET /api/adminconsole/events': () => ({ body: events }),
            'DELETE /api/adminconsole/events/WEEK': () => {
                events = events.slice(2);
                return { body: {} };
            }
        });
        await wrapper!.findAll('.settings-action-bar .eb-button-flat').find((button) => button.text().trim() === 'Edit')!.trigger('click');
        await nextTick();
        expect(wrapper!.findAll('.settings-events-view input[type="checkbox"]')).toHaveLength(0);
        expect(wrapper!.get('.settings-events-remove-scope').text()).toContain('all pages in the selected period');
        const remove = () => wrapper!.findAll('.settings-action-bar button').find((button) => button.text().trim() === 'Remove')!;
        expect(remove().attributes('disabled')).toBeUndefined();

        await wrapper!.get('#events-search').setValue('backup');
        await nextTick();
        expect(remove().attributes('disabled')).toBeDefined();
        expect(rows().length).toBeGreaterThan(0);

        await wrapper!.get('#events-search').setValue('');
        await nextTick();
        expect(remove().attributes('disabled')).toBeUndefined();
        await remove().trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Remove events');
        await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
        await settleSettings();
        expect(mock.count('DELETE', '/api/adminconsole/events/WEEK')).toBe(1);
        expect(rows()).toHaveLength(4);
    });
});
