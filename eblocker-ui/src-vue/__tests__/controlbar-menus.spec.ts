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
import { mount, type VueWrapper } from '@vue/test-utils';
import ControlbarApp from '../controlbar/App.vue';
import { createMockFetch, setLocation, setWindowWidth, settle, type MockHandler, type MockResponseSpec } from './helpers';
import { makeControlbarRoutes, type ControlbarRouteOptions } from './controlbar-helpers';

async function flush(times: number = 100): Promise<void> {
    await settle(times);
}

function buttonByLabel(wrapper: VueWrapper, label: string) {
    const button = wrapper.findAll('.controlbar-entry-button').find((candidate) => candidate.text().includes(label));
    if (!button) {
        throw new Error('Button not found: ' + label);
    }
    return button;
}

function isShown(element: { attributes(key: string): string | undefined; element: Element }): boolean {
    return (element.element as HTMLElement).style.display !== 'none';
}

function formattedUrlBlocks(container: { findAll: (selector: string) => any[] }) {
    return container.findAll('.filters-blocked-url').map((block) => ({
        origin: block.find('.filters-blocked-url-origin').exists()
            ? block.get('.filters-blocked-url-origin').text()
            : '',
        path: block.find('.filters-blocked-url-path').exists()
            ? block.get('.filters-blocked-url-path').text()
            : '',
        params: block.findAll('.filters-blocked-url-param-line').map((line: any) => {
            const value = line.find('.filters-blocked-url-param-value');
            return {
                name: line.get('.filters-blocked-url-param-name').text(),
                value: value.exists() ? value.text() : '',
                title: value.exists() ? value.attributes('title') : undefined,
                masked: value.exists() && value.classes().includes('is-masked')
            };
        })
    }));
}

describe('Controlbar filters menus', () => {
    let wrapper: VueWrapper | undefined;
    let openSpy: ReturnType<typeof vi.spyOn>;

    beforeEach(() => {
        vi.useFakeTimers();
        setLocation('/controlbar/#!/ctx-123');
        setWindowWidth(1300);
        vi.stubGlobal('fetch', createMockFetch().fetchFn);
        vi.spyOn(window.parent, 'postMessage').mockImplementation(() => undefined);
        openSpy = vi.spyOn(window, 'open').mockImplementation(() => null);
    });

    afterEach(() => {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        vi.useRealTimers();
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
        setLocation('/controlbar/');
        setWindowWidth(1024);
        document.body.innerHTML = '';
        localStorage.clear();
        sessionStorage.clear();
    });

    async function start(options: ControlbarRouteOptions = {}): Promise<ReturnType<typeof createMockFetch>> {
        const mock = createMockFetch(makeControlbarRoutes(options));
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(ControlbarApp);
        await flush();
        return mock;
    }

    it('shows advanced tracker/ad filters with counts, domains and tooltips and saves global and local changes', async () => {
        const mock = await start();

        expect(mock.count('GET', '/api/filter/stats/ctx-123')).toBe(1);
        expect(mock.count('GET', '/api/filter/config')).toBe(1);
        expect(mock.count('GET', '/api/whitelist/ctx-123')).toBe(1);

        const trackersEntry = wrapper!.findAll('.controlbar-entry')
            .find((entry) => entry.text().includes('Trackers'))!;
        const adsEntry = wrapper!.findAll('.controlbar-entry')
            .find((entry) => entry.text().includes('Ads'))!;
        expect(trackersEntry.find('.controlbar-tooltip').text()).toBe('2 trackers are blocked');
        expect(adsEntry.find('.controlbar-tooltip').text()).toBe('3 ads are blocked');

        await buttonByLabel(wrapper!, 'Trackers').trigger('click');
        const trackersMenu = trackersEntry.get('.filters-menu');
        expect(isShown(trackersMenu)).toBe(true);
        expect(trackersMenu.text()).toContain('Block trackers');
        expect(trackersMenu.text()).toContain('Allow trackers...');
        expect(trackersMenu.text()).toContain('on this website');
        expect(trackersMenu.text()).toContain('Trackers blocked:');
        expect(trackersMenu.text()).toContain('On this website');
        expect(trackersMenu.text()).toContain('2');
        expect(trackersMenu.text()).toContain('tracker.example.net');
        expect(trackersMenu.findAll('.filters-domain-row')).toHaveLength(1);

        const checkboxes = trackersMenu.findAll('input[type="checkbox"]');
        expect((checkboxes[0].element as HTMLInputElement).checked).toBe(true);
        expect((checkboxes[1].element as HTMLInputElement).checked).toBe(false);
        expect(trackersEntry.find('.eblocker-base-badge').exists()).toBe(true);

        // Allow locally -> whitelist PUT
        await checkboxes[1].setValue(true);
        await flush();
        expect(mock.find('PUT', '/api/whitelist/ctx-123')[0].body).toEqual({ trackers: true, ads: false });
        expect(trackersEntry.find('.eblocker-base-badge').exists()).toBe(false);

        // Block globally off -> filter config PUT
        await checkboxes[0].setValue(false);
        await flush();
        expect(mock.find('PUT', '/api/filter/config')[0].body).toEqual({
            blockTrackings: false,
            blockAds: true
        });
        expect(trackersMenu.find('.filters-allow-local').exists()).toBe(false);

        // Close menu to see updated tooltip
        await buttonByLabel(wrapper!, 'Trackers').trigger('click');
        expect(trackersEntry.find('.controlbar-tooltip').text()).toBe('Trackers are globally allowed');

        // Reopen, enable blocking again and disable local whitelist
        await buttonByLabel(wrapper!, 'Trackers').trigger('click');
        const reopenedMenu = trackersEntry.get('.filters-menu');
        await reopenedMenu.findAll('input[type="checkbox"]')[0].setValue(true);
        await flush();
        expect(mock.find('PUT', '/api/filter/config')[1].body).toEqual({
            blockTrackings: true,
            blockAds: true
        });
        const reopenedCheckboxes = reopenedMenu.findAll('input[type="checkbox"]');
        expect((reopenedCheckboxes[1].element as HTMLInputElement).checked).toBe(true);
        await reopenedCheckboxes[1].setValue(false);
        await flush();
        expect(mock.find('PUT', '/api/whitelist/ctx-123')[1].body).toEqual({ trackers: false, ads: false });
        await buttonByLabel(wrapper!, 'Trackers').trigger('click');
        expect(trackersEntry.find('.controlbar-tooltip').text()).toBe('2 trackers are blocked');

        // Ads menu
        await buttonByLabel(wrapper!, 'Ads').trigger('click');
        await flush();
        const adsMenu = adsEntry.get('.filters-menu');
        expect(isShown(adsMenu)).toBe(true);
        expect(adsMenu.text()).toContain('Block ads');
        expect(adsMenu.text()).toContain('Ads blocked:');
        expect(adsMenu.text()).toContain('3');
        const domains = adsMenu.findAll('.filters-domain-row');
        expect(domains.map((row) => row.text())).toEqual([
            'ads.example.com2',
            'tracker.example.net1'
        ]);

        const adsCheckboxes = adsMenu.findAll('input[type="checkbox"]');
        await adsCheckboxes[1].setValue(true);
        await flush();
        expect(mock.find('PUT', '/api/whitelist/ctx-123')[2].body).toEqual({ trackers: false, ads: true });
        await adsCheckboxes[0].setValue(false);
        await flush();
        expect(mock.find('PUT', '/api/filter/config')[2].body).toEqual({
            blockTrackings: true,
            blockAds: false
        });
        await buttonByLabel(wrapper!, 'Ads').trigger('click');
        expect(adsEntry.find('.controlbar-tooltip').text()).toBe('Ads are globally allowed');
    });

    it('handles disabled filters and links to the console', async () => {
        await start({ filterMode: 'NONE' });
        const trackersEntry = wrapper!.findAll('.controlbar-entry')
            .find((entry) => entry.text().includes('Trackers'))!;
        expect(trackersEntry.find('.controlbar-tooltip').text())
            .toBe('Blockers are disabled. Enable blockers to protect this device.');
        expect(trackersEntry.find('.eblocker-base-badge').exists()).toBe(false);
        await buttonByLabel(wrapper!, 'Trackers').trigger('click');
        const menu = trackersEntry.get('.filters-menu');
        expect(menu.text()).toContain('Blockers are disabled.');
        expect(menu.text()).toContain('Go to settings');
        expect(menu.find('.controlbar-tooltip').exists()).toBe(false);

        await menu.get('.controlbar-text-button').trigger('click');
        expect(openSpy).toHaveBeenCalledWith('https://192.168.3.10:3443', 'eblocker.console');
    });

    it('uses plug-and-play toggles and DNS statistics in NO_SSL mode', async () => {
        const mock = await start({
            filterMode: 'PLUG_AND_PLAY',
            device: { sslEnabled: true },
            sslStatus: false
        });
        await flush();
        // both Tracker and Ads components load DNS statistics on mount
        expect(mock.count('GET', '/api/controlbar/stats/filter?numberOfBins=21&binSizeMinutes=1&type=dns')).toBe(2);
        const trackersEntry = wrapper!.findAll('.controlbar-entry')
            .find((entry) => entry.text().includes('Trackers'))!;
        expect(trackersEntry.find('.controlbar-tooltip').exists()).toBe(false);
        expect(trackersEntry.find('.eblocker-base-badge').exists()).toBe(false);

        await buttonByLabel(wrapper!, 'Trackers').trigger('click');
        const menu = trackersEntry.get('.filters-menu');
        expect(isShown(menu)).toBe(true);
        expect(menu.text()).toContain('Trackers blocked:');
        expect(menu.text()).toContain('Last minute:');
        expect(menu.text()).toContain('Last 10 minutes:');
        expect(menu.findAll('.filters-blocked-row .filters-col-label').map((node) => node.text()))
            .toEqual(['Last minute:', 'Last 10 minutes:']);
        expect(menu.findAll('.filters-blocked-row .filters-col-value').map((node) => node.text()))
            .toEqual(['2', '3']);
        expect(mock.count('GET', '/api/controlbar/stats/filter?numberOfBins=21&binSizeMinutes=1&type=dns')).toBe(2);
        expect(mock.count('GET', '/api/filter/stats/ctx-123')).toBe(0);
        expect(mock.count('GET', '/api/filter/config')).toBe(0);
        expect(mock.count('GET', '/api/whitelist/ctx-123')).toBe(0);
        expect(mock.count('GET', '/api/filter/blockedTrackings/ctx-123')).toBe(0);

        await menu.findAll('input[type="checkbox"]')[0].setValue(false);
        await flush();
        expect(mock.find('PUT', '/api/controlbar/device/trackers/device-1')[0].body).toBe(false);
    });

    it('uses DNS stats in NO_SSL mode for ads and saves plug-and-play ad state', async () => {
        const mock = await start({
            filterMode: 'PLUG_AND_PLAY',
            device: { sslEnabled: true },
            sslStatus: false
        });
        await flush();
        const adsEntry = wrapper!.findAll('.controlbar-entry')
            .find((entry) => entry.text().includes('Ads'))!;
        await buttonByLabel(wrapper!, 'Ads').trigger('click');
        const menu = adsEntry.get('.filters-menu');
        expect(menu.findAll('.filters-blocked-row .filters-col-label').map((node) => node.text()))
            .toEqual(['Last minute:', 'Last 10 minutes:']);
        expect(menu.findAll('.filters-blocked-row .filters-col-value').map((node) => node.text()))
            .toEqual(['2', '4']);
        await menu.findAll('input[type="checkbox"]')[0].setValue(false);
        await flush();
        expect(mock.find('PUT', '/api/controlbar/device/ads/device-1')[0].body).toBe(false);
    });

    it('uses plug-and-play toggle for trackers when SSL is enabled globally', async () => {
        const mock = await start({
            filterMode: 'AUTOMATIC',
            sslStatus: false
        });
        // getFilterMode returns PLUG_AND_PLAY for AUTOMATIC without SSL
        await flush();
        const trackersEntry = wrapper!.findAll('.controlbar-entry')
            .find((entry) => entry.text().includes('Trackers'))!;
        expect(trackersEntry.find('.controlbar-tooltip').text()).toBe('Domain blocker is active');
        await buttonByLabel(wrapper!, 'Trackers').trigger('click');
        const menu = trackersEntry.get('.filters-menu');
        expect(menu.find('.filters-allow-local').exists()).toBe(false);
        expect(menu.text()).toContain('Trackers blocked:');
        expect(menu.text()).toContain('tracker.example.net');
        await menu.findAll('input[type="checkbox"]')[0].setValue(false);
        await flush();
        expect(mock.find('PUT', '/api/controlbar/device/trackers/device-1')[0].body).toBe(false);
    });

    it('expands domain rows to show the exact blocked URLs and keeps domains independent', async () => {
        const longUrl = 'https://music.youtube.com/youtubei/v1/player/ad_break?key=abc&prettyPrint=false&alt=json';
        await start({
            filterStats: { trackingsBlockedOnPage: 4, adsBlockedOnPage: 0 },
            blockedTrackers: [
                'https://music.youtube.com/pagead/adview?ai=1&url=https%3A%2F%2Fexample.org%2F%3Fx%3D1',
                longUrl,
                'https://music.youtube.com/static/ad.js',
                'https://www.googletagmanager.com/gtag/js?id=G-ABC123&l=dataLayer'
            ],
            blockedAds: []
        });
        const trackersEntry = wrapper!.findAll('.controlbar-entry')
            .find((entry) => entry.text().includes('Trackers'))!;
        await buttonByLabel(wrapper!, 'Trackers').trigger('click');
        const menu = trackersEntry.get('.filters-menu');
        const rows = menu.findAll('.filters-domain-row');
        expect(rows.map((row) => row.text())).toEqual(['music.youtube.com3', 'www.googletagmanager.com1']);

        expect(rows[0].element.tagName).toBe('BUTTON');
        expect(rows[0].attributes('type')).toBe('button');
        expect(rows[0].findAll('button, a, input').length).toBe(0);
        expect(rows[0].attributes('aria-expanded')).toBe('false');
        expect(rows[0].attributes('title')).toBe('Show blocked requests for music.youtube.com');
        const detailsId = rows[0].attributes('aria-controls');
        expect(detailsId).toBeTruthy();
        const details = menu.get('#' + detailsId);
        expect(details.attributes('role')).toBe('region');
        expect(details.attributes('aria-label')).toBe('Blocked requests');
        expect((details.element as HTMLElement).style.display).toBe('none');

        await rows[0].trigger('click');
        expect(rows[0].attributes('aria-expanded')).toBe('true');
        expect((details.element as HTMLElement).style.display).not.toBe('none');
        const firstUrls = details.findAll('.filters-blocked-url');
        expect(firstUrls).toHaveLength(3);
        const firstBlocks = formattedUrlBlocks(details);
        expect(firstBlocks[0]).toEqual({
            origin: 'https://music.youtube.com',
            path: '/pagead/adview',
            params: [
                { name: 'ai', value: '1', title: '1', masked: false },
                { name: 'url', value: 'https://example.org', title: 'https://example.org', masked: false },
                { name: 'x', value: '1', title: '1', masked: false }
            ]
        });
        expect(firstBlocks[1]).toEqual({
            origin: 'https://music.youtube.com',
            path: '/youtubei/v1/player/ad_break',
            params: [
                { name: 'key', value: '••••', title: '••••', masked: true },
                { name: 'prettyPrint', value: 'false', title: 'false', masked: false },
                { name: 'alt', value: 'json', title: 'json', masked: false }
            ]
        });
        expect(firstBlocks[2]).toEqual({
            origin: 'https://music.youtube.com',
            path: '/static/ad.js',
            params: []
        });
        expect(details.html()).not.toContain('key=abc');

        // The second domain stays collapsed until it is toggled itself.
        expect(rows[1].attributes('aria-expanded')).toBe('false');
        const secondDetails = menu.get('#' + rows[1].attributes('aria-controls'));
        expect((secondDetails.element as HTMLElement).style.display).toBe('none');
        await rows[1].trigger('click');
        expect(rows[1].attributes('aria-expanded')).toBe('true');
        expect(rows[0].attributes('aria-expanded')).toBe('true');
        expect(formattedUrlBlocks(secondDetails)).toEqual([
            {
                origin: 'https://www.googletagmanager.com',
                path: '/gtag/js',
                params: [
                    { name: 'id', value: 'G-ABC123', title: 'G-ABC123', masked: false },
                    { name: 'l', value: 'dataLayer', title: 'dataLayer', masked: false }
                ]
            }
        ]);

        await rows[0].trigger('click');
        expect(rows[0].attributes('aria-expanded')).toBe('false');
        expect((details.element as HTMLElement).style.display).toBe('none');
        expect(rows[1].attributes('aria-expanded')).toBe('true');
    });

    it('toggles blocked URL details with Enter and Space on domain buttons', async () => {
        await start();
        const trackersEntry = wrapper!.findAll('.controlbar-entry')
            .find((entry) => entry.text().includes('Trackers'))!;
        await buttonByLabel(wrapper!, 'Trackers').trigger('click');
        const menu = trackersEntry.get('.filters-menu');
        const row = menu.get('.filters-domain-row');
        const details = menu.get('#' + row.attributes('aria-controls'));

        await row.trigger('keydown', { key: 'Enter' });
        expect(row.attributes('aria-expanded')).toBe('true');
        expect((details.element as HTMLElement).style.display).not.toBe('none');
        expect(formattedUrlBlocks(details)).toEqual([
            { origin: 'http://tracker.example.net', path: '/x', params: [] },
            { origin: 'http://tracker.example.net', path: '/y', params: [] }
        ]);

        await row.trigger('keydown', { key: ' ' });
        expect(row.attributes('aria-expanded')).toBe('false');
        expect((details.element as HTMLElement).style.display).toBe('none');

        await row.trigger('keydown', { key: 'Spacebar' });
        expect(row.attributes('aria-expanded')).toBe('true');

        await row.trigger('keydown', { key: 'Tab' });
        await row.trigger('keydown', { key: 'Enter', repeat: true });
        await row.trigger('keydown', { key: 'Enter', ctrlKey: true });
        expect(row.attributes('aria-expanded')).toBe('true');
    });

    it('shows exact blocked ad URLs when expanding ad domains', async () => {
        await start({
            blockedAds: [
                'https://ads.example.com/slot?zone=header&id=7',
                'https://ads.example.com/slot?zone=footer&id=8',
                'https://tracker.example.net/collect?v=1'
            ],
            filterStats: { trackingsBlockedOnPage: 0, adsBlockedOnPage: 3 }
        });
        const adsEntry = wrapper!.findAll('.controlbar-entry')
            .find((entry) => entry.text().includes('Ads'))!;
        await buttonByLabel(wrapper!, 'Ads').trigger('click');
        const menu = adsEntry.get('.filters-menu');
        const rows = menu.findAll('.filters-domain-row');
        expect(rows.map((row) => row.text())).toEqual(['ads.example.com2', 'tracker.example.net1']);

        await rows[0].trigger('click');
        const details = menu.get('#' + rows[0].attributes('aria-controls'));
        expect(formattedUrlBlocks(details)).toEqual([
            {
                origin: 'https://ads.example.com',
                path: '/slot',
                params: [
                    { name: 'zone', value: 'header', title: 'header', masked: false },
                    { name: 'id', value: '7', title: '7', masked: false }
                ]
            },
            {
                origin: 'https://ads.example.com',
                path: '/slot',
                params: [
                    { name: 'zone', value: 'footer', title: 'footer', masked: false },
                    { name: 'id', value: '8', title: '8', masked: false }
                ]
            }
        ]);

        await rows[1].trigger('click');
        const secondDetails = menu.get('#' + rows[1].attributes('aria-controls'));
        expect(formattedUrlBlocks(secondDetails)).toEqual([
            {
                origin: 'https://tracker.example.net',
                path: '/collect',
                params: [
                    { name: 'v', value: '1', title: '1', masked: false }
                ]
            }
        ]);
    });

    it('handles empty and malformed blocked URL lists gracefully', async () => {
        await start({
            filterStats: { trackingsBlockedOnPage: 2, adsBlockedOnPage: 0 },
            blockedTrackers: ['', '   ', 'https://valid.example/ad.js?x=1&y=2', '/relative/path?z=3']
        });
        const trackersEntry = wrapper!.findAll('.controlbar-entry')
            .find((entry) => entry.text().includes('Trackers'))!;
        await buttonByLabel(wrapper!, 'Trackers').trigger('click');
        const menu = trackersEntry.get('.filters-menu');
        const rows = menu.findAll('.filters-domain-row');
        expect(rows).toHaveLength(2);
        const validRow = rows.find((row) => row.text().includes('valid.example'))!;
        await validRow.trigger('click');
        const details = menu.get('#' + validRow.attributes('aria-controls'));
        expect(formattedUrlBlocks(details)).toEqual([
            {
                origin: 'https://valid.example',
                path: '/ad.js',
                params: [
                    { name: 'x', value: '1', title: '1', masked: false },
                    { name: 'y', value: '2', title: '2', masked: false }
                ]
            }
        ]);
        const relativeRow = rows.find((row) => row.text().includes('/relative/path'))!;
        await relativeRow.trigger('click');
        const relativeDetails = menu.get('#' + relativeRow.attributes('aria-controls'));
        expect(formattedUrlBlocks(relativeDetails)).toEqual([
            {
                origin: '',
                path: '/relative/path',
                params: [
                    { name: 'z', value: '3', title: '3', masked: false }
                ]
            }
        ]);
    });

    it('renders no domain rows when no requests are blocked', async () => {
        const mock = await start({
            filterStats: { trackingsBlockedOnPage: 0, adsBlockedOnPage: 0 },
            blockedTrackers: [],
            blockedAds: []
        });
        const trackersEntry = wrapper!.findAll('.controlbar-entry')
            .find((entry) => entry.text().includes('Trackers'))!;
        await buttonByLabel(wrapper!, 'Trackers').trigger('click');
        const menu = trackersEntry.get('.filters-menu');
        expect(menu.text()).toContain('Trackers blocked:');
        expect(menu.findAll('.filters-domain-row')).toHaveLength(0);
        expect(menu.find('.filters-domain-details').exists()).toBe(false);
        expect(mock.count('GET', '/api/filter/blockedTrackings/ctx-123')).toBe(1);
    });

    it('uses German i18n labels for blocked request details', async () => {
        await start({ language: 'de' });
        const trackersEntry = wrapper!.findAll('.controlbar-entry')
            .find((entry) => entry.text().includes('Tracker'))!;
        await buttonByLabel(wrapper!, 'Tracker').trigger('click');
        const menu = trackersEntry.get('.filters-menu');
        const row = menu.get('.filters-domain-row');
        expect(row.attributes('title')).toBe('Blockierte Aufrufe für tracker.example.net anzeigen');
        await row.trigger('click');
        const details = menu.get('#' + row.attributes('aria-controls'));
        expect(details.attributes('aria-label')).toBe('Blockierte Aufrufe');
        expect(formattedUrlBlocks(details)).toEqual([
            { origin: 'http://tracker.example.net', path: '/x', params: [] },
            { origin: 'http://tracker.example.net', path: '/y', params: [] }
        ]);
    });

    it('formats nested RUM requests and never exposes masked tokens in the DOM', async () => {
        const jwt = 'eyJhbGciOiJub25lIn0.eyJzdWIiOiJydW0tdGVzdCJ9.c2ln';
        const longHexFixture = '0123456789abcdef0123456789abcdef0123456789abcdef';
        const longNote = 'Lorem ipsum dolor sit amet, consectetur adipiscing elit. '.repeat(4).trim();
        const ddforward = `/api/v2/rum?ddsource=browser&dd-api-key=${jwt}`;
        const rumUrl = `https://api.github.com/_private/browser/rum?ddforward=${encodeURIComponent(ddforward)}`
            + `&dd-api-key=${jwt}&opaque=${longHexFixture}`;
        const longUrl = `https://api.github.com/_private/browser/rum/notes?note=${encodeURIComponent(longNote)}`;
        await start({
            filterStats: { trackingsBlockedOnPage: 2, adsBlockedOnPage: 0 },
            blockedTrackers: [rumUrl, longUrl],
            blockedAds: []
        });
        const trackersEntry = wrapper!.findAll('.controlbar-entry')
            .find((entry) => entry.text().includes('Trackers'))!;
        await buttonByLabel(wrapper!, 'Trackers').trigger('click');
        const menu = trackersEntry.get('.filters-menu');
        const row = menu.findAll('.filters-domain-row')
            .find((candidate) => candidate.text().includes('api.github.com'))!;
        await row.trigger('click');
        const details = menu.get('#' + row.attributes('aria-controls'));

        const blocks = formattedUrlBlocks(details);
        expect(blocks[0]).toEqual({
            origin: 'https://api.github.com',
            path: '/_private/browser/rum',
            params: [
                { name: 'ddforward', value: '/api/v2/rum', title: '/api/v2/rum', masked: false },
                { name: 'ddsource', value: 'browser', title: 'browser', masked: false },
                { name: 'dd-api-key', value: '••••', title: '••••', masked: true },
                { name: 'dd-api-key', value: '••••', title: '••••', masked: true },
                { name: 'opaque', value: '••••', title: '••••', masked: true }
            ]
        });
        const noteParam = blocks[1].params[0];
        expect(blocks[1].origin).toBe('https://api.github.com');
        expect(blocks[1].path).toBe('/_private/browser/rum/notes');
        expect(noteParam.name).toBe('note');
        expect(noteParam.masked).toBe(false);
        expect(noteParam.value.endsWith('…')).toBe(true);
        expect(noteParam.value.length).toBeLessThanOrEqual(120);
        expect(noteParam.title).toBe(longNote);

        const html = wrapper!.html();
        for (const sensitive of [jwt, encodeURIComponent(jwt), longHexFixture]) {
            expect(html).not.toContain(sensitive);
            expect(details.text()).not.toContain(sensitive);
        }
        const attributes = details.findAll('.filters-blocked-url-param-value')
            .map((node) => node.attributes('title') || '');
        expect(attributes).toContain('••••');
        expect(attributes.join(' ')).not.toContain(jwt);
    });
});

describe('Controlbar cloaking menu', () => {
    let wrapper: VueWrapper | undefined;

    beforeEach(() => {
        vi.useFakeTimers();
        setLocation('/controlbar/#!/ctx-123');
        setWindowWidth(1300);
        vi.stubGlobal('fetch', createMockFetch().fetchFn);
        vi.spyOn(window.parent, 'postMessage').mockImplementation(() => undefined);
        vi.spyOn(window, 'open').mockImplementation(() => null);
    });

    afterEach(() => {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        vi.useRealTimers();
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
        setLocation('/controlbar/');
        setWindowWidth(1024);
        document.body.innerHTML = '';
        localStorage.clear();
        sessionStorage.clear();
    });

    async function start(options: ControlbarRouteOptions = {}): Promise<ReturnType<typeof createMockFetch>> {
        const mock = createMockFetch(makeControlbarRoutes(options));
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(ControlbarApp);
        await flush();
        return mock;
    }

    it('sorts user agents, selects/toggles agents and shows SSL warnings', async () => {
        const mock = await start({
            filterMode: 'NONE',
            sslStatus: false
        });
        await flush();
        await buttonByLabel(wrapper!, 'Cloaking').trigger('click');
        const menu = wrapper!.get('.cloaking-menu');
        expect(isShown(menu)).toBe(true);
        expect(menu.text()).toContain('HTTPS deactivated');
        expect(menu.text()).toContain('Cloak as...');
        expect(menu.findAll('.cloaking-option .cloaking-label').map((node) => node.text())).toEqual([
            'Android', 'iPad', 'iPhone', 'Mac', 'PC (Linux)', 'PC (Windows)'
        ]);
        expect(menu.findAll('.cloaking-option .cloaking-label').map((node) => {
            const row = node.element.closest('.cloaking-option') as HTMLElement;
            const img = row.querySelector('.cloaking-image');
            return img ? img.getAttribute('src') : null;
        })).toEqual([
            '/img/icons/ic_phone_android_black.svg',
            '/img/icons/ic_tablet_mac_black.svg',
            '/img/icons/ic_phone_iphone_black.svg',
            '/img/icons/ic_desktop_mac_black.svg',
            '/img/icons/ic_desktop_windows_black.svg',
            '/img/icons/ic_desktop_windows_black.svg'
        ]);
        expect(menu.text()).toContain('Not cloaked');
        expect(menu.text()).toContain('Custom device');

        // select Android
        await menu.findAll('.cloaking-option')[0].trigger('click');
        await flush();
        expect(mock.find('PUT', '/api/useragent/cloaked')[0].body).toEqual({ userAgentName: 'Android' });
        expect(buttonByLabel(wrapper!, 'Android').exists()).toBe(true);
        expect(isShown(wrapper!.get('.cloaking-menu'))).toBe(false);

        // open again: Android checked; clicking active agent toggles Off
        await buttonByLabel(wrapper!, 'Android').trigger('click');
        const reopened = wrapper!.get('.cloaking-menu');
        expect(reopened.findAll('.cloaking-option')[0].find('.cloaking-check').attributes('src'))
            .toBe('/img/icons/ic_check_box_black.svg');
        await reopened.findAll('.cloaking-option')[0].trigger('click');
        await flush();
        expect(mock.find('PUT', '/api/useragent/cloaked')[1].body).toEqual({ userAgentName: 'Off' });
        expect(buttonByLabel(wrapper!, 'Cloaking').exists()).toBe(true);
    });

    it('opens the custom user agent dialog, validates input and saves the custom agent', async () => {
        const mock = await start({ filterMode: 'NONE' });
        await flush();
        await buttonByLabel(wrapper!, 'Cloaking').trigger('click');
        const customRow = wrapper!.get('.cloaking-menu').findAll('.cloaking-option')
            .find((row) => row.text().includes('Custom device'))!;
        await customRow.trigger('click');
        await flush();
        expect(isShown(wrapper!.get('.cloaking-menu'))).toBe(false);
        const dialog = wrapper!.get('.custom-user-agent-dialog');
        expect(dialog.text()).toContain('Custom device identification');
        expect(dialog.text()).toContain('To avoid, for example, dynamic price discrimination');
        const input = dialog.get('#custom-user-agent-input');
        expect((input.element as HTMLInputElement).value).toBe('Mozilla/5.0 default');

        await input.setValue('');
        await input.trigger('blur');
        await flush();
        expect(dialog.text()).toContain('Please enter a user agent string.');
        expect(dialog.get('button[type="submit"]').attributes('disabled')).toBeDefined();
        await dialog.get('form').trigger('submit');
        await flush();
        expect(dialog.text()).toContain('Please enter a user agent string.');
        expect(mock.count('PUT', '/api/useragent/cloaked')).toBe(0);

        await input.setValue('Custom UA/1.0');
        await flush();
        expect(dialog.get('button[type="submit"]').attributes('disabled')).toBeUndefined();
        await dialog.get('form').trigger('submit');
        await flush();
        expect(mock.find('PUT', '/api/useragent/cloaked')[0].body).toEqual({
            userAgentName: 'Custom',
            userAgentValue: 'Custom UA/1.0'
        });
        expect(wrapper!.find('.custom-user-agent-dialog').exists()).toBe(false);
        expect(buttonByLabel(wrapper!, 'Custom').exists()).toBe(true);

        // cancel path
        await buttonByLabel(wrapper!, 'Custom').trigger('click');
        // clicking active custom opens dialog again (legacy setCustomUserAgent always opens dialog)
        const customRowAgain = wrapper!.get('.cloaking-menu').findAll('.cloaking-option')
            .find((row) => row.text().includes('Custom device'))!;
        await customRowAgain.trigger('click');
        await flush();
        expect(wrapper!.find('.custom-user-agent-dialog').exists()).toBe(true);
        await wrapper!.get('.custom-user-agent-dialog').findAll('.controlbar-dialog-actions button')[0].trigger('click');
        await flush();
        expect(wrapper!.find('.custom-user-agent-dialog').exists()).toBe(false);
        expect(mock.count('PUT', '/api/useragent/cloaked')).toBe(1);
    });

    it('shows no SSL warning when SSL is active globally and on the device', async () => {
        await start({ filterMode: 'NONE' });
        await flush();
        await buttonByLabel(wrapper!, 'Cloaking').trigger('click');
        expect(wrapper!.get('.cloaking-menu').find('.cloaking-ssl-warning').exists()).toBe(false);
    });
});
