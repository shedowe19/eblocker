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
import {
    DEFAULT_DEVICE,
    DEFAULT_PROFILE,
    DEFAULT_USERS,
    makeDashboardRoutes,
    settleDashboard,
    type DashboardRouteOptions
} from './dashboard-helpers';

function findButton(wrapper: VueWrapper | DOMWrapper<Element>, label: string) {
    const button = wrapper.findAll('button, a').find((candidate) => candidate.text().trim().includes(label));
    if (!button) {
        throw new Error('Button not found: ' + label);
    }
    return button;
}

describe('Dashboard cards', () => {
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
        const base = makeDashboardRoutes(options);
        const routes = route ? route(base) : base;
        const mock = createMockFetch(routes);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(DashboardApp);
        await settleDashboard();
        return mock;
    }

    it('pauses, extends, shrinks and stops pauses with backend sync', async () => {
        const mock = await start({ cards: ['PAUSE'] });
        const card = wrapper!.find('.dashboard-card-wrapper#PAUSE');
        expect(card.text()).toContain('Pause eBlocker for this device');
        await findButton(card, 'Pause eBlocker for this device').trigger('click');
        await settleDashboard();
        const putStart = mock.find('PUT', '/api/device/pause/1')[0];
        expect(putStart.body).toEqual({ pausing: 300 });
        expect(card.text()).toContain('5:00');
        expect(card.text()).toContain('Stop Pause');

        await vi.advanceTimersByTimeAsync(1000);
        await settleDashboard();
        expect(card.text()).toContain('4:59');

        await findButton(card, '+ 5 min').trigger('click');
        await settleDashboard();
        expect(mock.find('PUT', '/api/device/pause/1').slice(-1)[0].body).toEqual({ pausing: 599 });
        expect(card.text()).toContain('9:59');

        await findButton(card, '- 5 min').trigger('click');
        await settleDashboard();
        expect(mock.find('PUT', '/api/device/pause/1').slice(-1)[0].body).toEqual({ pausing: 299 });

        const getBefore = mock.count('GET', '/api/device/pause/1');
        await vi.advanceTimersByTimeAsync(10000);
        await settleDashboard();
        expect(mock.count('GET', '/api/device/pause/1')).toBeGreaterThan(getBefore);

        await findButton(card, 'Stop Pause').trigger('click');
        await settleDashboard();
        expect(mock.find('PUT', '/api/device/pause/1').slice(-1)[0].body).toEqual({ pausing: 0 });
        expect(card.text()).toContain('Pause eBlocker for this device');
    });

    it('starts and stops online time and renders remaining time and contingents', async () => {
        let active = true;
        const mock = await start(
            { cards: ['ONLINE_TIME'] },
            (routes) => ({
                ...routes,
                'GET /api/parentalcontrol/usage': () => ({
                    body: { maxUsageTime: 7200, usedTime: 600, active, allowed: true }
                }),
                'POST /api/parentalcontrol/usage': () => {
                    active = true;
                    return { body: {} };
                },
                'DELETE /api/parentalcontrol/usage': () => {
                    active = false;
                    return { body: {} };
                }
            })
        );
        const card = wrapper!.find('.dashboard-card-wrapper#ONLINE_TIME');
        expect(card.text()).toContain('Online');
        expect(card.text()).toContain('Total:');
        expect(card.text()).toContain('Remaining:');
        expect(card.text()).toContain('Your online times today:');
        expect(card.text()).toContain('00:00 am - 12:00 am');
        expect(card.text()).toContain('Stop');

        await findButton(card, 'Stop').trigger('click');
        await settleDashboard();
        expect(mock.count('DELETE', '/api/parentalcontrol/usage')).toBe(1);
        expect(card.text()).toContain('Offline');
        expect(findButton(card, 'Start').exists()).toBe(true);

        await findButton(card, 'Start').trigger('click');
        await settleDashboard();
        expect(mock.count('POST', '/api/parentalcontrol/usage')).toBe(1);
        expect(card.text()).toContain('Online');
    });

    it('shows device status and persists enable/tracker/ads changes', async () => {
        const mock = await start({ cards: ['DEVICE_STATUS'] });
        const card = wrapper!.find('.dashboard-card-wrapper#DEVICE_STATUS');
        expect(card.text()).toContain('eBlocker enabled for this device');
        const boxes = card.findAll('input[type="checkbox"]');
        expect(boxes).toHaveLength(3);
        await boxes[2].setValue(false);
        await settleDashboard();
        const update = mock.find('PUT', '/api/device/1')[0];
        expect(update.body).toMatchObject({ enabled: true, filterAdsEnabled: false, filterTrackersEnabled: true });
    });

    it('shows filter warnings and persists mode changes / actions', async () => {
        const openSpy = vi.spyOn(window, 'open').mockImplementation(() => null);
        const mock = await start({
            cards: ['FILTER'],
            device: { filterMode: 'ADVANCED', sslEnabled: false },
            sslStatus: { globalSslStatus: false },
            extraRoutes: { 'GET /api/dashboard/dns/status': { body: false } }
        });
        const card = wrapper!.find('.dashboard-card-wrapper#FILTER');
        expect(card.text()).toContain('HTTPS support is disabled for this device.');
        expect(card.text()).toContain('Pattern Blockers are not active on HTTPS websites.');
        expect(card.text()).toContain('HTTPS support is disabled.');
        await findButton(card, 'Activate HTTPS support').trigger('click');
        await settleDashboard();
        expect(mock.find('POST', '/api/ssl/device/status')[0].body).toBe(true);

        await findButton(card, 'Go to Settings/HTTPS').trigger('click');
        expect(openSpy).toHaveBeenCalledWith(
            'https://192.168.3.10:3443/#!/ssl/status',
            'eblocker.console',
            'noopener,noreferrer'
        );
        const plugAndPlayRadio = card.findAll('input[type="radio"]')
            .find((input) => input.attributes('value') === 'PLUG_AND_PLAY')!;
        await plugAndPlayRadio.setValue(true);
        await settleDashboard();
        expect(card.text()).toContain('The DNS server is deactivated.');
        await findButton(card, 'Go to Settings/DNS').trigger('click');
        expect(openSpy).toHaveBeenCalledWith(
            'https://192.168.3.10:3443/#!/dns/status',
            'eblocker.console',
            'noopener,noreferrer'
        );

        const noneRadio = card.findAll('input[type="radio"]').find((input) => input.attributes('value') === 'NONE')!;
        await noneRadio.setValue(true);
        await settleDashboard();
        expect(mock.find('PUT', '/api/device/1').slice(-1)[0].body).toMatchObject({ filterMode: 'NONE' });
        expect(card.text()).toContain('Activate the tracker and ad blockers to protect this device!');
    });

    it('updates and resets icon settings and shows HTTPS warning', async () => {
        const mock = await start({
            cards: ['ICON'],
            device: { sslEnabled: false, controlBarAutoMode: false, iconMode: 'ON' }
        });
        const card = wrapper!.find('.dashboard-card-wrapper#ICON');
        expect(card.text()).toContain('Without HTTPS support, the eBlocker Icon cannot be inserted into HTTPS websites.');
        const mainCheckbox = card.findAll('input[type="checkbox"]')[0];
        await mainCheckbox.setValue(false);
        await settleDashboard();
        expect(mock.find('POST', '/api/device/icon')[0].body).toEqual({
            enabled: false,
            fiveSeconds: false,
            browserOnly: false,
            iconPosition: 'RIGHT'
        });
        await findButton(card, 'Reset to defaults').trigger('click');
        await settleDashboard();
        expect(mock.count('DELETE', '/api/device/icon')).toBe(1);
    });

    it('shows messages, actions, hide and do-not-show-again', async () => {
        const mock = await start({ cards: ['MESSAGE'] });
        const card = wrapper!.find('.dashboard-card-wrapper#MESSAGE');
        expect(card.text()).toContain('You have 1 alert message.');
        expect(card.text()).toContain('You have 1 info message.');
        await findButton(card, 'Show messages').trigger('click');
        await settleDashboard();
        const details = wrapper!.find('.dashboard-message-details');
        expect(details.exists()).toBe(true);
        expect(details.text()).toContain('Release notes');
        expect(details.text()).toContain('Important fixes');
        const entries = details.findAll('.dashboard-message-entry');
        expect(entries).toHaveLength(2);
        expect(entries[0].find('.message-close-button').exists()).toBe(false);
        expect(entries[1].find('.message-close-button').exists()).toBe(true);

        await entries[1].trigger('mouseenter');
        await entries[1].find('.message-close-button').trigger('click');
        await settleDashboard();
        expect(mock.count('POST', '/messages/hide')).toBe(1);
        expect(mock.find('POST', '/messages/hide')[0].body).toEqual({ messageId: 101 });

        await details.findAll('.dashboard-message-entry')[1].find('.message-donotshow input').setValue(true);
        await settleDashboard();
        expect(mock.find('PUT', '/messages/donotshowagain')[0].body).toEqual({
            messageId: 101,
            doNotShowAgain: false
        });
        const actionLink = details.find('.message-entry-actions a');
        expect(actionLink.attributes('target')).toBe('_blank');
        expect(actionLink.attributes('rel')).toBe('noopener noreferrer');
        await actionLink.trigger('click');
        await settleDashboard();
        expect(mock.count('POST', '/messages/action')).toBe(1);

        const beforeRefresh = mock.count('GET', '/messages');
        await findButton(card, 'Refresh').trigger('click');
        await settleDashboard();
        expect(mock.count('GET', '/messages')).toBeGreaterThan(beforeRefresh);
        await findButton(card, 'Hide messages').trigger('click');
        await nextTick();
        expect(wrapper!.find('.dashboard-message-details').exists()).toBe(false);
    });

    it('manages whitelist entries, global config, search and add', async () => {
        const mock = await start({ cards: ['WHITELIST'] });
        const card = wrapper!.find('.dashboard-card-wrapper#WHITELIST');
        expect(card.text()).toContain('example.com');
        expect(card.text()).toContain('other.org');
        const rows = card.findAll('.whitelist-row');
        expect(rows).toHaveLength(2);
        expect(rows[0].text()).toContain('example.com');
        expect(rows[1].text()).toContain('other.org');
        const exampleTrackers = rows[0].findAll('input[type="checkbox"]')[0];
        await exampleTrackers.setValue(false);
        await settleDashboard();
        expect(mock.find('PUT', '/summary/whitelist/update')[0].body).toEqual({
            domain: 'example.com',
            ads: true,
            trackers: false
        });

        const globalCheckboxes = card.findAll('.whitelist-all input[type="checkbox"]');
        await globalCheckboxes[0].setValue(true);
        await settleDashboard();
        expect(mock.find('PUT', '/summary/whitelist/config')[0].body).toEqual({
            blockTrackings: false,
            blockAds: true
        });

        const search = card.find('.dashboard-filter-input input');
        await search.setValue('new.test');
        await nextTick();
        const addButton = findButton(card, 'Add');
        expect(addButton.attributes('disabled')).toBeUndefined();
        await addButton.trigger('click');
        await settleDashboard();
        expect(mock.find('PUT', '/summary/whitelist/update').slice(-1)[0].body).toEqual({
            domain: 'new.test',
            ads: true,
            trackers: true
        });
    });

    it('manages domain blocklist and passlist tables independently', async () => {
        const mock = await start({ cards: ['DOMAIN_BLOCKLIST', 'DOMAIN_PASSLIST'] });
        const blockCard = wrapper!.find('.dashboard-card-wrapper#DOMAIN_BLOCKLIST');
        const passCard = wrapper!.find('.dashboard-card-wrapper#DOMAIN_PASSLIST');
        expect(blockCard.text()).toContain('blocked.example');
        expect(blockCard.text()).toContain('Alice');
        expect(passCard.text()).toContain('allowed.example');

        const blockInput = blockCard.find('.dashboard-filter-input input');
        await blockInput.setValue('new-block.example');
        await nextTick();
        await findButton(blockCard, 'Add').trigger('click');
        await settleDashboard();
        let put = mock.find('PUT', '/api/dashboard/customdomainfilter/1').slice(-1)[0];
        expect((put.body as { blacklistedDomains: string[] }).blacklistedDomains)
            .toEqual(['blocked.example', 'new-block.example']);
        expect((put.body as { whitelistedDomains: string[] }).whitelistedDomains)
            .toEqual(['allowed.example']);

        const blockCheckboxes = blockCard.findAll('.whitelist-entry input[type="checkbox"]');
        const newEntryRow = blockCard.findAll('.whitelist-entry')
            .find((row) => row.text().includes('new-block.example'))!;
        await newEntryRow.find('input[type="checkbox"]').setValue(false);
        await settleDashboard();
        put = mock.find('PUT', '/api/dashboard/customdomainfilter/1').slice(-1)[0];
        expect((put.body as { blacklistedDomains: string[] }).blacklistedDomains).toEqual(['blocked.example']);

        const passInput = passCard.find('.dashboard-filter-input input');
        await passInput.setValue('new-pass.example');
        await nextTick();
        await findButton(passCard, 'Add').trigger('click');
        await settleDashboard();
        put = mock.find('PUT', '/api/dashboard/customdomainfilter/1').slice(-1)[0];
        expect((put.body as { whitelistedDomains: string[] }).whitelistedDomains)
            .toEqual(['allowed.example', 'new-pass.example']);
        expect(blockCheckboxes.length).toBeGreaterThan(0);
    });

    it('applies device firewall actions, toggles recording, resets and shows legend', async () => {
        const mock = await start({ cards: ['DEVICE_FIREWALL'] });
        const card = wrapper!.find('.dashboard-card-wrapper#DEVICE_FIREWALL');
        expect(card.text()).toContain('example.com');
        expect(card.text()).toContain('ads.example');
        const rows = card.findAll('.recorded-domain-row');
        expect(rows[0].text()).toContain('example.com');
        expect(rows[1].text()).toContain('ads.example');

        const recordingCheckbox = card.find('.firewall-record-toggle input');
        await recordingCheckbox.setValue(false);
        await settleDashboard();
        expect(mock.find('PUT', '/api/device/1')[0].body).toMatchObject({ domainRecordingEnabled: false });

        await rows[0].find('input[type="checkbox"]').setValue(true);
        await nextTick();
        await findButton(card, 'Apply').trigger('click');
        await settleDashboard();
        const putFilter = mock.find('PUT', '/api/dashboard/customdomainfilter/1')[0];
        expect((putFilter.body as { blacklistedDomains: string[] }).blacklistedDomains).toEqual([
            'blocked.example', 'example.com'
        ]);
        expect(wrapper!.text()).toContain('Added 1 domain(s) to the blocker list of Alice');

        await findButton(card, 'Show legend').trigger('click');
        await nextTick();
        expect(card.text()).toContain('All requests to this domain were allowed.');
        await findButton(card, 'Hide legend').trigger('click');
        await nextTick();
        expect(card.text()).not.toContain('All requests to this domain were allowed.');

        await findButton(card, 'Clear display only').trigger('click');
        await settleDashboard();
        expect(mock.count('DELETE', '/api/dashboard/domain/recorder/1')).toBe(1);
    });

    it('shows user card and changes PIN / locks device / changes user with PIN validation', async () => {
        let operatingUserCalls = 0;
        const users = [
            ...DEFAULT_USERS,
            { id: 3, name: 'Bob', system: false, containsPin: true, userRole: 'CHILD', associatedProfileId: 2 }
        ];
        const mock = await start(
            { cards: ['USER'], users },
            (routes) => ({
                ...routes,
                'PUT /api/dashboard/users/operatinguser': (request) => {
                    operatingUserCalls++;
                    if (operatingUserCalls === 1) {
                        return { status: 401, body: 'invalid pin' };
                    }
                    return { body: request.body };
                }
            })
        );
        const card = wrapper!.find('.dashboard-card-wrapper#USER');
        expect(card.text()).toContain('Alice');
        expect(card.text()).toContain('Change PIN');

        await findButton(card, 'Change PIN').trigger('click');
        await settleDashboard();
        const pinDialog = wrapper!.find('#change-pin-dialog');
        expect(pinDialog.exists()).toBe(true);
        await pinDialog.find('#old-pin').setValue('1234');
        await pinDialog.find('#new-pin').setValue('12');
        await pinDialog.find('#repeat-pin').setValue('12');
        await pinDialog.find('form').trigger('submit');
        await nextTick();
        expect(pinDialog.text()).toContain('PIN must have at least 4 characters.');
        await pinDialog.find('#new-pin').setValue('5678');
        await pinDialog.find('#repeat-pin').setValue('9999');
        await pinDialog.find('form').trigger('submit');
        await nextTick();
        expect(pinDialog.text()).toContain('PINs do not match.');
        await pinDialog.find('#repeat-pin').setValue('5678');
        await pinDialog.find('form').trigger('submit');
        await settleDashboard();
        const changePin = mock.find('POST', '/api/dashboard/users/1/changepin')[0];
        expect(changePin.body).toMatchObject({ oldPin: '1234', newPin: '5678', newPinAgain: '5678' });
        expect(wrapper!.find('#change-pin-dialog').exists()).toBe(false);

        const select = card.find('select');
        await select.setValue('3');
        await settleDashboard();
        const providePin = wrapper!.find('#pin-dialog');
        expect(providePin.exists()).toBe(true);
        expect(providePin.text()).toContain('PIN entry required');
        expect(providePin.text()).toContain('Bob');
        await providePin.find('#pin-input').setValue('0000');
        await providePin.find('form').trigger('submit');
        await settleDashboard();
        expect(wrapper!.find('#pin-dialog').text()).toContain('PIN is invalid.');
        await wrapper!.find('#pin-dialog #pin-input').setValue('4242');
        await wrapper!.find('#pin-dialog form').trigger('submit');
        await settleDashboard();
        expect(wrapper!.find('#pin-dialog').exists()).toBe(false);
        expect(mock.find('PUT', '/api/dashboard/users/operatinguser')[1].body).toEqual({ id: 3, pin: '4242' });

        await findButton(card, 'Lock device').trigger('click');
        await settleDashboard();
        const lockDialog = wrapper!.find('#pin-dialog');
        expect(lockDialog.text()).toContain('Lock Internet access');
        expect(lockDialog.text()).toContain('Do you really want to lock Internet access for this device?');
        await lockDialog.find('form').trigger('submit');
        await settleDashboard();
        expect(mock.find('PUT', '/api/dashboard/users/operatinguser').slice(-1)[0].body).toMatchObject({ id: 2 });
    });

    it('keeps dashboard usable when card endpoints fail', async () => {
        await start(
            { cards: ['PAUSE', 'MESSAGE'] },
            (routes) => ({
                ...routes,
                'GET /messages': { status: 500, body: 'broken' },
                'GET /api/device/pause/1': { status: 500, body: 'broken' },
                'GET /api/device': { body: DEFAULT_DEVICE },
                'GET /api/userprofile': { body: DEFAULT_PROFILE }
            })
        );
        expect(wrapper!.text()).toContain('Dashboard for');
        expect(wrapper!.find('.dashboard-card-wrapper#PAUSE').text()).toContain('Pause eBlocker for this device');
        expect(wrapper!.find('.dashboard-card-wrapper#MESSAGE').text()).toContain('No system messages');
    });
});
