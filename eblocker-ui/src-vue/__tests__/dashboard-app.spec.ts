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
import { mount, type VueWrapper } from '@vue/test-utils';
import DashboardApp from '../dashboard/App.vue';
import {
    createMockFetch,
    setLocation,
    setWindowWidth,
    type MockHandler,
    type MockResponseSpec
} from './helpers';
import {
    ALL_CARD_NAMES,
    DEFAULT_DEVICE,
    buildDefaultColumns,
    makeDashboardRoutes,
    settleDashboard as settle,
    type DashboardRouteOptions
} from './dashboard-helpers';

function findButton(wrapper: VueWrapper, label: string) {
    const button = wrapper.findAll('button, a').find((candidate) => candidate.text().trim().includes(label));
    if (!button) {
        throw new Error('Button not found: ' + label);
    }
    return button;
}

async function openDropdown(wrapper: VueWrapper, index: number): Promise<void> {
    const toggles = wrapper.findAll('.dashboard-dropdown-toggle');
    await toggles[index].trigger('click');
    await nextTick();
}

async function clickDropdownItem(wrapper: VueWrapper, label: string): Promise<void> {
    const item = wrapper.findAll('.eblocker-dropdown-item')
        .find((candidate) => candidate.text().trim().includes(label));
    if (!item) {
        throw new Error('Dropdown item not found: ' + label);
    }
    await item.trigger('click');
    await vi.advanceTimersByTimeAsync(0);
    await settle();
}

describe('Dashboard Vue app', () => {
    let wrapper: VueWrapper | undefined;

    beforeEach(() => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(2026, 11, 18, 12, 0, 0));
        setLocation('/dashboard/#!/main');
        setWindowWidth(1300);
        vi.stubGlobal('fetch', createMockFetch(makeDashboardRoutes()).fetchFn);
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
        await settle();
        return mock;
    }

    it('bootstraps token, settings, registration, device, users and renders main dashboard', async () => {
        const mock = await start();
        expect(mock.count('GET', '/api/token/DASHBOARD')).toBe(1);
        expect(mock.count('GET', '/api/settings')).toBe(1);
        expect(mock.count('GET', '/api/registrationdata')).toBe(1);
        expect(mock.count('GET', '/api/device')).toBe(1);
        expect(mock.count('GET', '/api/dashboard/users')).toBe(1);
        expect(mock.count('GET', '/api/dashboardcard')).toBe(1);
        expect(mock.count('GET', '/api/dashboardcard/columns')).toBe(1);
        expect(mock.find('GET', '/api/settings')[0].headers.get('Authorization')).toBe('Bearer dashboard-jwt');
        expect(mock.find('GET', '/api/settings')[0].headers.get('Authorization')).not.toContain('undefined');
        expect(localStorage.length).toBe(0);
        expect(sessionStorage.length).toBe(0);
        expect(wrapper!.find('.dashboard-toolbar').exists()).toBe(true);
        expect(wrapper!.text()).toContain('Dashboard for');
        expect(wrapper!.text()).toContain('Laptop');
        expect(wrapper!.text()).toContain('Alice');
        expect(wrapper!.text()).toContain('Pause');
        expect(document.title).toBe('eBlocker Dashboard');
    });

    it('renders all dashboard cards including parental control and charts', async () => {
        const cards: Array<Record<string, unknown>> = ALL_CARD_NAMES.map((name, index) => ({
            id: index + 1,
            name,
            requiredFeature: 'BAS',
            ...(name === 'PARENTAL_CONTROL' ? { referencingUserId: 1 } : {})
        }));
        await start({ cards });
        const text = wrapper!.text();
        expect(text).toContain('Pause');
        expect(text).toContain('Online Time');
        expect(text).toContain('HTTPS support');
        expect(text).toContain('Messages');
        expect(text).toContain('Trackers and Ads');
        expect(text).toContain('Settings');
        expect(text).toContain('ControlBar');
        expect(text).toContain('Blocker Statistics (total)');
        expect(text).toContain('Blocker Statistics (device)');
        expect(text).toContain('eBlocker Mobile');
        expect(text).toContain('User');
        expect(text).toContain('Anonymization');
        expect(text).toContain('Function test');
        expect(text).toContain('Status');
        expect(text).toContain('Personal Device Firewall');
        expect(text).toContain('Block Domains');
        expect(text).toContain('Allow Domains');
        expect(text).toContain('Parental Controls');
        expect(text).toContain('Search with FragFINN');
    });

    it('uses German locale from settings and translates toolbar/title', async () => {
        await start({ language: 'de', cards: ['PAUSE', 'MESSAGE'] });
        expect(wrapper!.text()).toContain('Dashboard für');
        expect(wrapper!.text()).toContain('Nachrichten');
        expect(wrapper!.find('.toolbar-settings').attributes('title')).toBe('Einstellungen öffnen');
    });

    it('supports responsive columns and screen classes on resize', async () => {
        setWindowWidth(1000);
        const cards = [
            { id: 1, name: 'PAUSE', requiredFeature: 'BAS' },
            { id: 2, name: 'MESSAGE', requiredFeature: 'BAS' },
            { id: 3, name: 'ONLINE_TIME', requiredFeature: 'BAS' }
        ];
        const columns = {
            oneColumn: [
                { id: 1, column: 1, index: 1, visible: true, expanded: false },
                { id: 2, column: 1, index: 2, visible: true, expanded: true },
                { id: 3, column: 1, index: 3, visible: true, expanded: false }
            ],
            twoColumn: [
                { id: 1, column: 1, index: 1, visible: true, expanded: true },
                { id: 2, column: 1, index: 2, visible: true, expanded: true },
                { id: 3, column: 2, index: 1, visible: true, expanded: true }
            ],
            threeColumn: [
                { id: 1, column: 1, index: 1, visible: true, expanded: true },
                { id: 2, column: 2, index: 1, visible: true, expanded: true },
                { id: 3, column: 3, index: 1, visible: true, expanded: true }
            ]
        };
        await start({ cards, columns });
        expect(wrapper!.find('.dashboard-app-shell').classes()).toContain('screen-size-md');
        expect(wrapper!.findAll('.cards-container')).toHaveLength(2);
        expect(wrapper!.findAll('.cards-container')[0].findAll('.dashboard-card-wrapper')).toHaveLength(2);
        expect(wrapper!.findAll('.cards-container')[1].findAll('.dashboard-card-wrapper')).toHaveLength(1);

        setWindowWidth(500);
        window.dispatchEvent(new Event('resize'));
        await vi.advanceTimersByTimeAsync(300);
        await nextTick();
        expect(wrapper!.find('.dashboard-app-shell').classes()).toContain('screen-size-xs');
        expect(wrapper!.findAll('.cards-container')).toHaveLength(1);
        expect(wrapper!.findAll('.cards-container')[0].findAll('.dashboard-card-wrapper')).toHaveLength(3);

        setWindowWidth(1400);
        window.dispatchEvent(new Event('resize'));
        await vi.advanceTimersByTimeAsync(300);
        await nextTick();
        expect(wrapper!.find('.dashboard-app-shell').classes()).toContain('screen-size-lg');
        expect(wrapper!.findAll('.cards-container')).toHaveLength(3);
    });

    it('folds and unfolds cards, expands/collapses all and persists column state', async () => {
        setWindowWidth(1300);
        const cards = [
            { id: 1, name: 'PAUSE', requiredFeature: 'BAS' },
            { id: 2, name: 'MESSAGE', requiredFeature: 'BAS' }
        ];
        const mock = await start({ cards });
        const firstCard = wrapper!.find('#PAUSE .dashboard-card-template');
        const contentHolder = firstCard.find('.dashboard-card-content').element.parentElement as HTMLElement;
        expect(contentHolder.style.display).toBe('');
        await firstCard.find('.dashboard-card-title-toggle').trigger('click');
        await nextTick();
        expect(contentHolder.style.display).toBe('none');
        expect(firstCard.find('.dashboard-card-title-toggle').attributes('aria-expanded')).toBe('false');
        expect(mock.count('PUT', '/api/dashboardcard/columns')).toBeGreaterThanOrEqual(1);
        const saved = mock.find('PUT', '/api/dashboardcard/columns').slice(-1)[0].body as Record<string, Array<{ id: number; expanded?: boolean }>>;
        expect(saved.threeColumn.find((entry) => entry.id === 1)?.expanded).toBe(false);

        await openDropdown(wrapper!, 1);
        await clickDropdownItem(wrapper!, 'Expand all');
        const expandBody = mock.find('PUT', '/api/dashboardcard/columns').slice(-1)[0].body as Record<string, Array<{ expanded?: boolean }>>;
        expect(expandBody.threeColumn.every((entry) => entry.expanded === true)).toBe(true);

        await openDropdown(wrapper!, 1);
        await clickDropdownItem(wrapper!, 'Collapse all');
        const collapseBody = mock.find('PUT', '/api/dashboardcard/columns').slice(-1)[0].body as Record<string, Array<{ expanded?: boolean }>>;
        expect(collapseBody.threeColumn.every((entry) => entry.expanded === false)).toBe(true);
    });

    it('on one-column screens only keeps one card expanded', async () => {
        setWindowWidth(500);
        const cards = [
            { id: 1, name: 'PAUSE', requiredFeature: 'BAS' },
            { id: 2, name: 'MESSAGE', requiredFeature: 'BAS' }
        ];
        const columns = buildDefaultColumns(cards);
        const mock = await start({ cards, columns });
        const cardsEls = wrapper!.findAll('#PAUSE, #MESSAGE').map((el) => el.attributes('id'));
        expect(cardsEls).toEqual(['PAUSE', 'MESSAGE']);
        const messageCard = wrapper!.find('#MESSAGE');
        expect(messageCard.find('.dashboard-card-title-toggle').attributes('aria-expanded')).toBe('false');
        expect(wrapper!.find('#PAUSE .dashboard-card-title-toggle').attributes('aria-expanded')).toBe('true');

        await messageCard.find('.dashboard-card-title-toggle').trigger('click');
        await nextTick();
        expect(wrapper!.find('#PAUSE .dashboard-card-title-toggle').attributes('aria-expanded')).toBe('false');
        expect(wrapper!.find('#MESSAGE .dashboard-card-title-toggle').attributes('aria-expanded')).toBe('true');
        const saved = mock.find('PUT', '/api/dashboardcard/columns').slice(-1)[0].body as Record<string, Array<{ id: number; expanded?: boolean }>>;
        expect(saved.oneColumn.find((entry) => entry.id === 1)?.expanded).toBe(false);
        expect(saved.oneColumn.find((entry) => entry.id === 2)?.expanded).toBe(true);
    });

    it('toggles card visibility in the main dropdown and applies disabled card tooltip', async () => {
        const cards = [
            { id: 1, name: 'PAUSE', requiredFeature: 'BAS' },
            { id: 2, name: 'MESSAGE', requiredFeature: 'BAS' }
        ];
        const mock = await start({
            cards,
            extraRoutes: {
                'GET /api/device/pause/1': { body: { pausing: 0, pausingAllowed: false } }
            }
        });
        const pausedWrapper = wrapper!.find('.dashboard-card-wrapper#PAUSE');
        expect((pausedWrapper.element as HTMLElement).style.display).toBe('none');
        await openDropdown(wrapper!, 1);
        const listItems = wrapper!.findAll('.eblocker-dropdown-item');
        const pauseItem = listItems.find((item) => item.text().includes('Pause'));
        expect(pauseItem).toBeDefined();
        expect(pauseItem!.attributes('title')).toBe('This card is unavailable due to parental controls settings.');
        const messageItem = listItems.find((item) => item.text().includes('Messages'))!;
        await messageItem.trigger('click');
        await vi.advanceTimersByTimeAsync(0);
        await settle();
        await nextTick();
        expect((wrapper!.find('.dashboard-card-wrapper#MESSAGE').element as HTMLElement).style.display).toBe('none');
        const saved = mock.find('PUT', '/api/dashboardcard/columns').slice(-1)[0].body as Record<string, Array<{ id: number; visible: boolean }>>;
        expect(saved.threeColumn.find((entry) => entry.id === 2)?.visible).toBe(false);
    });

    it('reorders cards via drag and drop and persists the new representation', async () => {
        const cards = [
            { id: 1, name: 'PAUSE', requiredFeature: 'BAS' },
            { id: 2, name: 'MESSAGE', requiredFeature: 'BAS' }
        ];
        const mock = await start({ cards });
        const source = wrapper!.find('.dashboard-card-wrapper#PAUSE');
        const target = wrapper!.find('.dashboard-card-wrapper#MESSAGE');
        const dragStart = new Event('dragstart', { bubbles: true, cancelable: true });
        Object.defineProperty(dragStart, 'dataTransfer', {
            value: { effectAllowed: '', setData: vi.fn() }
        });
        source.element.dispatchEvent(dragStart);
        const drop = new Event('drop', { bubbles: true, cancelable: true });
        target.element.dispatchEvent(drop);
        await settle();
        const saved = mock.find('PUT', '/api/dashboardcard/columns').slice(-1)[0].body as {
            threeColumn: Array<{ id: number; column: number; index: number }>;
        };
        const ids = saved.threeColumn.slice().sort((a, b) => a.index - b.index).map((entry) => entry.id);
        expect(ids).toEqual([2, 1]);
    });

    it('selects a remote device from /main/:deviceId and switches back to the local device', async () => {
        setLocation('/dashboard/#!/main/2');
        const mock = await start({ cards: ['PAUSE'] });
        await settle();
        expect(wrapper!.find('.dashboard-app-shell').classes()).toContain('dashboard-remote-device');
        expect(wrapper!.text()).toContain('Phone');
        expect(wrapper!.text()).toContain('Remote device: not all dashboard cards are available.');
        expect(mock.count('GET', '/api/dashboard/operatinguser/devices')).toBeGreaterThanOrEqual(1);

        await openDropdown(wrapper!, 0);
        await clickDropdownItem(wrapper!, 'This device');
        await settle();
        expect(wrapper!.text()).toContain('Laptop');
        expect(wrapper!.find('.dashboard-app-shell').classes()).not.toContain('dashboard-remote-device');
    });

    it('logs in as admin, selects another device and logs out again', async () => {
        const mock = await start({ cards: ['PAUSE'] });
        expect(wrapper!.text()).toContain('Laptop');

        await openDropdown(wrapper!, 0);
        await clickDropdownItem(wrapper!, 'Other devices...');
        await settle();
        expect(wrapper!.find('#admin-password').exists()).toBe(true);
        await wrapper!.find('#admin-password').setValue('admin-pass');
        await wrapper!.find('.admin-login-dialog form').trigger('submit');
        await settle();
        const login = mock.find('POST', '/api/adminconsole/authentication/login/ADMINDASHBOARD')[0];
        expect(login.body).toEqual({ currentPassword: 'admin-pass' });
        expect(mock.count('GET', '/api/admindashboard/devices')).toBeGreaterThanOrEqual(1);
        expect(wrapper!.findAll('.admin-device-item').map((item) => item.text().trim())).toEqual(['Laptop', 'Phone']);

        await wrapper!.findAll('.admin-device-item')[1].trigger('click');
        await settle();
        expect(wrapper!.text()).toContain('Phone');
        expect(wrapper!.find('.dashboard-app-shell').classes()).toContain('dashboard-remote-device');

        await openDropdown(wrapper!, 0);
        await clickDropdownItem(wrapper!, 'Log out');
        await settle();
        expect(wrapper!.text()).toContain('Laptop');
        const tokens = mock.find('GET', '/api/token/DASHBOARD');
        expect(tokens[tokens.length - 1].headers.get('Authorization')).toBe('Bearer admin-jwt');
    });

    it('shows backend error for wrong admin password and can cancel the dialog', async () => {
        const mock = await start({
            cards: ['PAUSE'],
            extraRoutes: {
                'POST /api/adminconsole/authentication/login/ADMINDASHBOARD': {
                    status: 401,
                    statusText: 'Unauthorized',
                    body: 'error.credentials.invalid'
                }
            }
        });
        await openDropdown(wrapper!, 0);
        await clickDropdownItem(wrapper!, 'Other devices...');
        await settle();
        await wrapper!.find('#admin-password').setValue('wrong');
        await wrapper!.find('.admin-login-dialog form').trigger('submit');
        await settle();
        expect(wrapper!.find('.admin-login-dialog').text()).toContain('Password is incorrect.');
        await findButton(wrapper!, 'Cancel').trigger('click');
        await settle();
        expect(wrapper!.find('.admin-login-dialog').exists()).toBe(false);
        expect(mock.count('GET', '/api/admindashboard/devices')).toBe(0);
    });

    it('offers setting the admin password when no password is configured', async () => {
        const openSpy = vi.spyOn(window, 'open').mockImplementation(() => null);
        await start({ cards: ['PAUSE'], passwordRequired: false });
        await openDropdown(wrapper!, 0);
        await clickDropdownItem(wrapper!, 'Other devices...');
        await settle();
        expect(wrapper!.find('.admin-login-dialog').text()).toContain('No administrator password is set');
        await findButton(wrapper!, 'Set administrator password').trigger('click');
        await vi.advanceTimersByTimeAsync(0);
        expect(openSpy).toHaveBeenCalledWith(
            'https://192.168.3.10:3443/#!/system/adminpassword',
            'eblocker.console',
            'noopener,noreferrer'
        );
    });

    it('shows the welcome bookmark dialog and stores never-again flags', async () => {
        const mock = await start({
            cards: ['PAUSE'],
            device: { showBookmarkDialog: true, showWelcomePage: true }
        });
        await settle();
        expect(wrapper!.find('.welcome-dialog').exists()).toBe(true);
        expect(wrapper!.find('.welcome-dialog').text()).toContain('Welcome to the eBlocker Dashboard');
        await wrapper!.find('.welcome-dialog input[type="checkbox"]').setValue(true);
        await findButton(wrapper!, 'Continue').trigger('click');
        await settle();
        expect(wrapper!.find('.welcome-dialog').exists()).toBe(false);
        const flagsRequest = mock.find('PUT', '/api/device/showWelcomeFlags')[0];
        expect(flagsRequest.body).toEqual({ showBookmarkDialog: false, showWelcomePage: false });
    });

    it('handles window blur/focus pause overlay and idle keepalive token renewal', async () => {
        const mock = await start({ cards: [] });
        expect(mock.count('GET', '/api/dashboardcard')).toBe(1);
        window.dispatchEvent(new Event('blur'));
        await vi.advanceTimersByTimeAsync(600000);
        await settle();
        expect(wrapper!.find('.dashboard-paused-overlay-visible').exists()).toBe(true);
        expect(wrapper!.find('.dashboard-paused-overlay').text()).toContain('PAUSED');
        window.dispatchEvent(new Event('focus'));
        await settle();
        expect(wrapper!.find('.dashboard-paused-overlay-visible').exists()).toBe(false);

        const before = mock.count('GET', '/api/token/DASHBOARD');
        await vi.advanceTimersByTimeAsync(300000);
        await settle();
        expect(mock.count('GET', '/api/token/DASHBOARD')).toBeGreaterThan(before);
    });

    it('shows server unavailable overlay when system status is not running', async () => {
        await start({
            cards: [],
            extraRoutes: {
                'GET /api/adminconsole/systemstatus': { body: { executionState: 'DOWN' } }
            }
        });
        // SystemService needs more than the threshold (2) failed/non-running polls
        await vi.advanceTimersByTimeAsync(16000);
        await settle();
        expect(wrapper!.find('.dashboard-paused-overlay-visible').exists()).toBe(true);
        expect(wrapper!.text()).toContain('UNAVAILABLE');
        expect(wrapper!.text()).toContain('EBLOCKER');
    });

    it('handles token invalid responses by logging out admin and returning to the dashboard', async () => {
        let deviceUpdates = 0;
        const mock = await start({
            cards: ['DEVICE_STATUS'],
            extraRoutes: {
                'PUT /api/device/1': (request) => {
                    deviceUpdates++;
                    if (deviceUpdates === 1) {
                        return { status: 401, body: 'error.token.invalid' };
                    }
                    return { body: request.body };
                }
            }
        });
        const deviceCard = wrapper!.find('#DEVICE_STATUS');
        await deviceCard.find('input[type="checkbox"]').trigger('change');
        await settle();
        expect(wrapper!.find('.logout-view').exists() || wrapper!.text().includes('Dashboard for')).toBe(true);
        await settle();
        expect(wrapper!.text()).toContain('Dashboard for');
        expect(mock.count('GET', '/api/token/DASHBOARD')).toBeGreaterThanOrEqual(2);
        expect(window.location.hash).toBe('#!/main');
    });

    it('retries admin logout after failure and renders the dashboard on success', async () => {
        setLocation('/dashboard/#!/logout');
        let tokenAttempts = 0;
        const mock = await start({}, (routes) => ({
            ...routes,
            'GET /api/token/DASHBOARD': () => {
                tokenAttempts++;
                if (tokenAttempts === 1) {
                    return { status: 500, body: 'temporarily down' };
                }
                return { body: { token: 'dash-after-logout', appContext: 'DASHBOARD' } };
            }
        }));
        await settle();
        expect(wrapper!.find('.logout-view').exists()).toBe(true);
        expect(mock.count('GET', '/api/token/DASHBOARD')).toBe(1);
        await vi.advanceTimersByTimeAsync(3000);
        await settle();
        await settle();
        expect(wrapper!.text()).toContain('Dashboard for');
        expect(window.location.hash).toBe('#!/main');
    });

    it('fails open when token acquisition fails but still renders the shell', async () => {
        await start({}, (routes) => ({
            ...routes,
            'GET /api/token/DASHBOARD': { status: 500, body: 'login broken' }
        }));
        expect(wrapper!.find('.dashboard-app-shell').exists()).toBe(true);
        expect(wrapper!.text()).toContain('Dashboard for');
    });

    it('shows an accessible device error instead of loading dashboard cards when GET /api/device returns 404', async () => {
        const mock = await start({ cards: ['PAUSE'] }, (routes) => ({
            ...routes,
            'GET /api/device': { status: 404, statusText: 'Not Found', body: 'error.device.notfound' }
        }));
        const error = wrapper!.find('.dashboard-error-screen');
        expect(error.exists()).toBe(true);
        expect(error.attributes('role')).toBe('alert');
        expect(error.text()).toContain('This device is not known to eBlocker.');
        expect(error.text()).toContain('The dashboard cannot be loaded');
        expect(wrapper!.find('.dashboard-toolbar').exists()).toBe(true);
        expect(mock.count('GET', '/api/dashboardcard')).toBe(0);
        expect(mock.count('GET', '/api/dashboardcard/columns')).toBe(0);
        expect(wrapper!.find('.dashboard-loading-screen').exists()).toBe(false);
        expect(wrapper!.find('.dashboard-paused-overlay-visible').exists()).toBe(false);
    });

    it.each([
        ['null body', { body: null }],
        ['device without id', { body: { name: 'Unknown device' } }]
    ])('shows device error when GET /api/device returns %s', async (_label, response) => {
        const mock = await start({ cards: ['PAUSE'] }, (routes) => ({
            ...routes,
            'GET /api/device': response as MockResponseSpec
        }));
        expect(wrapper!.find('.dashboard-error-screen').exists()).toBe(true);
        expect(wrapper!.find('.dashboard-error-screen').text()).toContain('This device is not known to eBlocker.');
        expect(mock.count('GET', '/api/dashboardcard')).toBe(0);
        expect(wrapper!.find('.dashboard-loading-screen').exists()).toBe(false);
        expect(wrapper!.find('.dashboard-paused-overlay-visible').exists()).toBe(false);
    });

    it('still renders non-main routes when the device cannot be resolved', async () => {
        setLocation('/dashboard/#!/mobileSetup');
        const mock = await start({}, (routes) => ({
            ...routes,
            'GET /api/device': { status: 404, statusText: 'Not Found', body: 'error.device.notfound' }
        }));
        expect(wrapper!.find('.dashboard-error-screen').exists()).toBe(false);
        expect(wrapper!.text()).toContain('eBlocker Mobile Assistant');
        expect(mock.count('GET', '/api/dashboardcard')).toBe(0);
    });
});
