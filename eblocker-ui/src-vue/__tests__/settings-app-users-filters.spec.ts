/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 - as soon they will be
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
import { nextTick } from 'vue';
import SettingsApp from '../settings/App.vue';
import { createMockFetch, setLocation, setWindowWidth, settle, type MockHandler, type MockResponseSpec } from './helpers';
import { makeSettingsRoutes, settingsFallback, settleSettings } from './settings-helpers';

function blobResponse(blob: Blob, headers: Record<string, string> = {}): Response {
    return {
        ok: true,
        status: 200,
        statusText: 'OK',
        headers: new Headers(headers),
        blob: async () => blob,
        arrayBuffer: async () => new ArrayBuffer(0),
        text: async () => ''
    } as unknown as Response;
}

function makeUsers() {
    return [
        { id: 1, name: 'Alice', userRole: 'PARENT', nameKey: 'PARENTAL_CONTROL_USER_NAME', associatedProfileId: 1, system: false, containsPin: false, birthday: new Date(1985, 4, 10).getTime() },
        { id: 2, name: 'Standard', userRole: 'OTHER', nameKey: 'SHARED.USER.NAME.STANDARD_USER', associatedProfileId: 1, system: true }
    ];
}

function makeProfiles() {
    return [
        {
            id: 1,
            name: 'PROFILE_FOR_USER_1',
            description: '',
            builtin: false,
            controlmodeUrls: true,
            internetAccessRestrictionMode: 1,
            inaccessibleSitesPackages: [10],
            accessibleSitesPackages: [],
            controlmodeTime: true,
            controlmodeMaxUsage: true,
            internetAccessContingents: [{ id: 0, onDay: 1, fromMinutes: 480, tillMinutes: 1200 }],
            maxUsageTimeByDay: { MONDAY: 60, TUESDAY: 60, WEDNESDAY: 60, THURSDAY: 60, FRIDAY: 60, SATURDAY: 60, SUNDAY: 60 }
        }
    ];
}

function makeDevices() {
    return [
        {
            id: 1, name: 'Laptop', ipAddresses: ['192.168.3.50'], isOnline: true, isCurrentDevice: true,
            enabled: true, paused: false, assignedUser: 1, operatingUser: 1,
            defaultSystemUser: 2, isEblocker: false, isGateway: false
        },
        {
            id: 3, name: 'Tablet', ipAddresses: ['192.168.3.52'], isOnline: false,
            enabled: true, paused: false, assignedUser: 2, operatingUser: 2,
            defaultSystemUser: 2, isEblocker: false, isGateway: false
        }
    ];
}

describe('Settings Vue app - users, parental controls and filters', () => {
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

    async function start(hash: string, routes: Record<string, MockHandler | MockResponseSpec>) {
        setLocation('/settings/' + hash);
        const mock = createMockFetch(routes, settingsFallback);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp, { attachTo: document.body });
        await settleSettings();
        return mock;
    }

    function userRoutes(users: Array<Record<string, any>>, profiles: Array<Record<string, any>>, devices: Array<Record<string, any>>, extra: Record<string, MockHandler | MockResponseSpec> = {}) {
        return {
            ...makeSettingsRoutes({ users, profiles, devices }),
            'GET /api/adminconsole/users': () => ({ body: users }),
            'GET /api/adminconsole/userprofiles': () => ({ body: profiles }),
            'GET /api/adminconsole/devices': () => ({ body: devices }),
            'GET /api/adminconsole/devices/scan': { body: true },
            'GET /api/adminconsole/userprofiles/scan': { body: true },
            'GET /api/adminconsole/filterlists': {
                body: [
                    { id: 10, name: { en: 'Forbidden Category' }, description: { en: 'Bad sites' }, category: 'PARENTAL_CONTROL', filterType: 'blacklist', builtin: true },
                    { id: 11, name: { en: 'Allowed Category' }, description: { en: 'Good sites' }, category: 'PARENTAL_CONTROL', filterType: 'whitelist', builtin: true }
                ]
            },
            'GET /api/adminconsole/ssl/status': { body: true },
            'GET /api/adminconsole/dns/status': { body: true },
            'GET /api/adminconsole/filterlists/meta': { body: {} },
            ...extra
        };
    }

    it('manages users and user details including name, role, PIN, restrictions, usage limits and device assignment', async () => {
        const users = makeUsers();
        const profiles = makeProfiles();
        const devices = makeDevices();
        const putRequests: Array<{ url: string; body: any }> = [];
        const routes = userRoutes(users, profiles, devices, {
            'PUT /api/adminconsole/users': (request: any) => {
                putRequests.push({ url: request.url, body: request.body });
                const user = users.find((entry) => entry.id === request.body.id);
                if (user) {
                    Object.assign(user, request.body);
                }
                return { body: request.body };
            },
            'POST /api/adminconsole/users/1/pin': { body: {} },
            'PUT /api/adminconsole/userprofiles': (request: any) => {
                putRequests.push({ url: request.url, body: request.body });
                Object.assign(profiles[0], request.body);
                return { body: profiles[0] };
            },
            'PUT /api/adminconsole/devices/3': (request: any) => {
                putRequests.push({ url: request.url, body: request.body });
                Object.assign(devices[1], request.body);
                return { body: request.body };
            }
        });
        const mock = await start('#!/parentalcontrol/users', routes);
        expect(wrapper!.find('.settings-toolbar-title').text()).toBe('Parental Controls');
        expect(wrapper!.text()).toContain('Alice');
        expect(wrapper!.text()).toContain('Standard');
        expect(wrapper!.findAll('.settings-table tbody tr')).toHaveLength(2);
        expect(wrapper!.text()).toContain('Yes');

        await wrapper!.findAll('.settings-table tbody tr').find((row) => row.text().includes('Alice'))!.trigger('click');
        await settleSettings();
        expect(wrapper!.find('.settings-user-details').exists()).toBe(true);
        expect(wrapper!.find('.settings-user-details').text()).toContain('Alice');

        // Edit user name
        await wrapper!.get('.settings-user-name-row button').trigger('click');
        await nextTick();
        await wrapper!.get('.settings-dialog input').setValue('Alicia');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(putRequests.some((entry) => entry.url === '/api/adminconsole/users' && entry.body.name === 'Alicia')).toBe(true);
        expect(wrapper!.find('.settings-user-name-row').text()).toContain('Alicia');

        // Edit role to child
        const roleValue = wrapper!.findAll('.settings-user-details .settings-label-value')
            .find((entry) => entry.text().trim().startsWith('Role'));
        await roleValue!.get('button.settings-icon-button').trigger('click');
        await nextTick();
        await wrapper!.get('.settings-dialog select').setValue('CHILD');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(putRequests.some((entry) => entry.url === '/api/adminconsole/users' && entry.body.userRole === 'CHILD')).toBe(true);
        expect(wrapper!.find('.settings-user-details').text()).toContain('Child');

        // Set PIN
        const pinValue = wrapper!.findAll('.settings-user-details .settings-label-value')
            .find((entry) => entry.text().includes('PIN'));
        await pinValue!.get('button.settings-icon-button').trigger('click');
        await nextTick();
        await wrapper!.get('.settings-dialog input[type="password"]').setValue('1234');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(mock.count('POST', '/api/adminconsole/users/1/pin')).toBe(1);
        expect(wrapper!.find('.settings-user-details').text()).toContain('****');

        // Edit access restrictions
        const restrictionsFrame = wrapper!.findAll('.config-frame')
            .find((frame) => frame.text().includes('Access to the following categories is restricted'));
        expect(restrictionsFrame).toBeDefined();
        await restrictionsFrame!.findAll('button').find((button) => button.text().trim() === 'Edit')!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Define Access Restrictions');
        const filterCheckboxes = wrapper!.findAll('.settings-dialog input[type="checkbox"]');
        await filterCheckboxes[0].setValue(false);
        await wrapper!.find('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(putRequests.some((entry) => entry.url === '/api/adminconsole/userprofiles' && Array.isArray(entry.body.inaccessibleSitesPackages) && entry.body.inaccessibleSitesPackages.length === 0)).toBe(true);

        // Add access contingent
        const timeFrame = wrapper!.findAll('.config-frame')
            .find((frame) => frame.text().includes('Restrict internet access to the following time slots'));
        expect(timeFrame).toBeDefined();
        await timeFrame!.findAll('button').find((button) => button.text().trim() === 'Add')!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('New access time slot');
        await wrapper!.get('.settings-dialog #contingent-from').setValue('10:00');
        await wrapper!.get('.settings-dialog #contingent-till').setValue('12:00');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(putRequests.some((entry) => entry.url === '/api/adminconsole/userprofiles' && entry.body.internetAccessContingents.length === 2)).toBe(true);
        expect(wrapper!.find('.settings-user-details').text()).toContain('10:00');

        // Edit daily usage limits
        const usageFrame = wrapper!.findAll('.config-frame')
            .find((frame) => frame.text().includes('Restrictions on daily Internet usage'));
        expect(usageFrame).toBeDefined();
        await usageFrame!.findAll('button').find((button) => button.text().trim() === 'Edit')!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Edit daily maximal usage times');
        const hourSelect = wrapper!.get('.settings-dialog select');
        await hourSelect.setValue('2');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(putRequests.some((entry) => entry.url === '/api/adminconsole/userprofiles' && entry.body.maxUsageTimeByDay.MONDAY === 120)).toBe(true);

        // Assign unused device to user
        await wrapper!.findAll('.settings-user-details button')
            .find((button) => button.text().trim() === 'Add device')!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Add device');
        await wrapper!.get('.settings-dialog input[type="checkbox"]').setValue(true);
        await wrapper!.find('.settings-dialog .settings-dialog-actions .eb-button-primary').trigger('click');
        await settleSettings();
        expect(putRequests.some((entry) => entry.url === '/api/adminconsole/devices/3' && entry.body.assignedUser === 1 && entry.body.operatingUser === 1)).toBe(true);
        await vi.advanceTimersByTimeAsync(100);
        await settleSettings();
        expect(wrapper!.find('.settings-user-details').text()).toContain('Tablet');
    });

    it('adds users with profile creation and deletes users after confirmation and reassigning devices', async () => {
        const users = makeUsers();
        const profiles = makeProfiles();
        const devices = makeDevices();
        const createdRequests: Array<{ method: string; url: string; body: any }> = [];
        const routes = userRoutes(users, profiles, devices, {
            'GET /api/adminconsole/users/unique?name=Bob': { body: {} },
            'POST /api/adminconsole/users': (request: any) => {
                createdRequests.push({ method: 'POST', url: request.url, body: request.body });
                return { body: { id: 10, ...request.body } };
            },
            'POST /api/adminconsole/userprofiles': (request: any) => {
                createdRequests.push({ method: 'POST', url: request.url, body: request.body });
                return { body: { id: 20, ...request.body } };
            },
            'PUT /api/adminconsole/users': (request: any) => {
                createdRequests.push({ method: 'PUT', url: request.url, body: request.body });
                return { body: request.body };
            },
            'POST /api/adminconsole/users/all': (request: any) => {
                createdRequests.push({ method: 'POST', url: request.url, body: request.body });
                return { body: {} };
            },
            'POST /api/adminconsole/userprofiles/all': (request: any) => {
                createdRequests.push({ method: 'POST', url: request.url, body: request.body });
                return { body: {} };
            },
            'PUT /api/adminconsole/devices/1': (request: any) => {
                createdRequests.push({ method: 'PUT', url: request.url, body: request.body });
                return { body: request.body };
            }
        });
        await start('#!/parentalcontrol/users', routes);

        // Add a new user
        await wrapper!.findAll('.settings-action-bar button').find((button) => button.text().includes('New user'))!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Add a new user');
        await wrapper!.get('.settings-dialog input[type="text"]').setValue('Bob');
        await wrapper!.get('.settings-dialog select').setValue('CHILD');
        await wrapper!.find('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(createdRequests.some((entry) => entry.method === 'POST' && entry.url === '/api/adminconsole/users' && entry.body.name === 'Bob')).toBe(true);
        expect(createdRequests.some((entry) => entry.method === 'POST' && entry.url === '/api/adminconsole/userprofiles')).toBe(true);
        expect(createdRequests.some((entry) => entry.method === 'PUT' && entry.url === '/api/adminconsole/users' && entry.body.id === 10 && entry.body.associatedProfileId === 20)).toBe(true);
        expect(wrapper!.find('.settings-dialog').exists()).toBe(false);

        // Switch to edit mode and delete Alice
        await wrapper!.findAll('.settings-action-bar .eb-button-flat').find((button) => button.text().trim() === 'Edit')!.trigger('click');
        await nextTick();
        const deletableRow = wrapper!.findAll('.settings-table tbody tr').find((row) => {
            const checkbox = row.find('input[type="checkbox"]');
            return checkbox.exists() && checkbox.attributes('disabled') === undefined;
        });
        expect(deletableRow).toBeDefined();
        await deletableRow!.get('input[type="checkbox"]').setValue(true);
        await wrapper!.findAll('.settings-action-bar button').find((button) => button.text().includes('Remove'))!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('still connected to a device');
        await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Remove Users');
        await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
        await settleSettings();
        expect(createdRequests.some((entry) => entry.method === 'PUT' && entry.url === '/api/adminconsole/devices/1' && entry.body.assignedUser === 2)).toBe(true);
        expect(createdRequests.some((entry) => entry.method === 'POST' && entry.url === '/api/adminconsole/users/all' && Array.isArray(entry.body) && entry.body[0] === 1)).toBe(true);
        expect(createdRequests.some((entry) => entry.method === 'POST' && entry.url === '/api/adminconsole/userprofiles/all')).toBe(true);
    });

    it('lists, edits, deletes and creates blacklists and shows whitelists separately', async () => {
        const blockers: Array<Record<string, any>> = [
            {
                id: 1, name: { en: 'Builtin Blacklist' }, description: { en: 'Builtin' }, category: 'PARENTAL_CONTROL',
                filterType: 'blacklist', providedByEblocker: true, enabled: true, format: 'DOMAINS', lastUpdate: '2026-12-17T10:00:00Z'
            },
            {
                id: 5, name: { en: 'Custom List' }, description: { en: 'My custom list' }, category: 'PARENTAL_CONTROL',
                filterType: 'blacklist', providedByEblocker: false, enabled: true, url: 'https://example.org/list.txt',
                format: 'EASYLIST', lastUpdate: '2026-12-18T10:00:00Z', updateInterval: 'NEVER'
            },
            {
                id: 6, name: { en: 'Allowed List' }, description: { en: 'Allowed' }, category: 'PARENTAL_CONTROL',
                filterType: 'whitelist', providedByEblocker: false, enabled: true, content: 'good.com', format: 'DOMAINS'
            },
            {
                id: 8, name: { en: 'Second List' }, description: { en: 'Second' }, category: 'PARENTAL_CONTROL',
                filterType: 'blacklist', providedByEblocker: false, enabled: true, content: 'second.example', format: 'DOMAINS'
            }
        ];
        const requests: Array<{ method: string; url: string; body: any }> = [];
        const routes = userRoutes(makeUsers(), makeProfiles(), makeDevices(), {
            'GET /api/adminconsole/userprofiles': { body: makeProfiles() },
            'GET /api/blockers/?type=DOMAIN&category=PARENTAL_CONTROL': () => ({ body: blockers }),
            'GET /api/adminconsole/filterlists/unique?name=Renamed%20List&id=5&filterType=blacklist': { body: {} },
            'GET /api/adminconsole/filterlists/unique?name=Second%20List&id=5&filterType=blacklist': { status: 409, body: 'conflict' },
            'GET /api/adminconsole/filterlists/unique?name=Custom%20List&filterType=blacklist': { status: 409, body: 'conflict' },
            'GET /api/adminconsole/filterlists/unique?name=My%20New%20List&filterType=blacklist': { body: {} },
            'POST /api/blockers/': (request: any) => {
                requests.push({ method: 'POST', url: request.url, body: request.body });
                const entry = { id: 7, ...request.body };
                blockers.push(entry);
                return { body: entry };
            },
            'PUT /api/blockers/5': (request: any) => {
                requests.push({ method: 'PUT', url: request.url, body: request.body });
                const index = blockers.findIndex((entry) => entry.id === 5);
                if (index > -1) {
                    blockers[index] = { ...blockers[index], ...request.body };
                }
                return { body: request.body };
            },
            'DELETE /api/blockers/5': (request: any) => {
                requests.push({ method: 'DELETE', url: request.url, body: request.body });
                const index = blockers.findIndex((entry) => entry.id === 5);
                if (index > -1) {
                    blockers.splice(index, 1);
                }
                return { body: {} };
            }
        });
        const mock = await start('#!/parentalcontrol/blacklists', routes);
        expect(wrapper!.text()).toContain('Builtin Blacklist');
        expect(wrapper!.text()).toContain('Custom List');
        expect(wrapper!.text()).not.toContain('Allowed List');
        await vi.advanceTimersByTimeAsync(3000);
        await settleSettings();
        expect(mock.requests.some((request) => request.url
            === '/api/blockers/?type=DOMAIN&category=PARENTAL_CONTROL&includeContent=false')).toBe(true);

        await wrapper!.get('.settings-action-bar input[type="search"]').setValue('custom');
        await nextTick();
        expect(wrapper!.find('.settings-table').text()).toContain('Custom List');
        expect(wrapper!.find('.settings-table').text()).not.toContain('Builtin Blacklist');
        await wrapper!.get('.settings-action-bar input[type="search"]').setValue('');
        await nextTick();

        await wrapper!.findAll('.settings-table tbody tr').find((row) => row.text().includes('Custom List'))!.trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/parentalcontrol/blacklists/details');
        expect(wrapper!.find('.settings-child-view').text()).toContain('Details for blacklist');

        const values = wrapper!.findAll('.settings-definition-grid .settings-label-value');
        expect(values).toHaveLength(4);
        await values[0].get('button').trigger('click');
        await nextTick();
        await wrapper!.get('.settings-dialog input').setValue('Second List');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Input has already been used.');
        expect(requests.some((request) => request.method === 'PUT' && request.url === '/api/blockers/5')).toBe(false);
        await wrapper!.get('.settings-dialog input').setValue('Renamed List');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(requests.some((request) => request.method === 'PUT' && request.url === '/api/blockers/5' && request.body.name.en === 'Renamed List')).toBe(true);

        await values[3].get('button').trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog select').exists()).toBe(true);
        const formatOptions = wrapper!.get('.settings-dialog select').findAll('option').map((option) => option.attributes('value'));
        expect(formatOptions).toEqual(['AUTO', 'EASYLIST', 'DOMAINS', 'SQUID_ACL', 'ETC_HOSTS', 'REGEX', 'DNSMASQ', 'UNBOUND', 'RPZ']);
        await wrapper!.get('.settings-dialog select').setValue('DOMAINS');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(requests.some((request) => request.method === 'PUT' && request.url === '/api/blockers/5' && request.body.format === 'DOMAINS')).toBe(true);

        await wrapper!.findAll('.settings-child-view > button').find((button) => button.text().includes('Back to overview'))!.trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe('#!/parentalcontrol/blacklists');

        await wrapper!.findAll('.settings-action-bar .eb-button-flat').find((button) => button.text().trim() === 'Edit')!.trigger('click');
        await nextTick();
        const customRow = wrapper!.findAll('.settings-table tbody tr').find((row) => row.text().includes('Renamed List'))!;
        await customRow.get('input[type="checkbox"]').setValue(true);
        await wrapper!.findAll('.settings-action-bar button').find((button) => button.text().includes('Remove'))!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Remove Blacklists');
        await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
        await settleSettings();
        expect(requests.some((request) => request.method === 'DELETE' && request.url === '/api/blockers/5')).toBe(true);
        expect(wrapper!.find('.settings-table').text()).not.toContain('Renamed List');

        // Leave edit mode and create a new blacklist
        await wrapper!.findAll('.settings-action-bar .eb-button-flat').find((button) => button.text().trim() === 'Done')!.trigger('click');
        await nextTick();
        await wrapper!.findAll('.settings-action-bar button.eb-button-primary')[0].trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('New Blacklist Category');
        await wrapper!.findAll('.settings-dialog input[type="text"]')[0].setValue('Custom List');
        await wrapper!.find('.settings-dialog textarea').setValue('blocked.example\nbad.example');
        await wrapper!.find('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').text()).toContain('The name is not unique');
        expect(requests.some((request) => request.method === 'POST' && request.url === '/api/blockers/')).toBe(false);
        await wrapper!.findAll('.settings-dialog input[type="text"]')[0].setValue('My New List');
        await wrapper!.findAll('.settings-dialog input[type="text"]')[1].setValue('New description');
        await wrapper!.find('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(requests.some((request) => request.method === 'POST' && request.url === '/api/blockers/'
            && request.body.category === 'PARENTAL_CONTROL' && request.body.filterType === 'blacklist' && request.body.content.includes('blocked.example'))).toBe(true);
        expect(wrapper!.find('.settings-table').text()).toContain('My New List');

        // Whitelists page displays only whitelists
        wrapper!.unmount();
        wrapper = undefined;
        await start('#!/parentalcontrol/whitelists', userRoutes(makeUsers(), makeProfiles(), makeDevices(), {
            'GET /api/blockers/?type=DOMAIN&category=PARENTAL_CONTROL': { body: blockers }
        }));
        expect(wrapper!.find('.settings-table').text()).toContain('Allowed List');
        expect(wrapper!.find('.settings-table').text()).not.toContain('Builtin Blacklist');
    });

    it('renders filter overview, filter details and custom blocker list creation', async () => {
        const devices = makeDevices();
        const overviewBlockers: Array<Record<string, any>> = [
            {
                id: 9, name: 'Custom Ads', description: 'My ads', url: 'https://example.org/ads.txt', format: 'EASYLIST',
                providedByEblocker: false, enabled: true, updateStatus: 'READY', lastUpdate: '2026-12-18T10:00:00Z'
            }
        ];
        const routes = {
            ...makeSettingsRoutes({ devices, users: makeUsers(), profiles: makeProfiles() }),
            'GET /api/adminconsole/devices': { body: devices },
            'GET /api/adminconsole/stats/total?type=dns': {
                body: { summary: { blockedQueriesByReason: { ADS: 11, TRACKERS: 22, MALWARE: 33, CONTENT: 44 } } }
            },
            'GET /api/adminconsole/stats/total?type=pattern': {
                body: { summary: { blockedQueriesByReason: { ADS: 55, TRACKERS: 66, MALWARE: 77, CONTENT: 88 } } }
            },
            'GET /api/adminconsole/dns/status': { body: true },
            'GET /api/adminconsole/ssl/status': { body: true },
            'GET /api/blockers/?type=DOMAIN&category=ADS': { body: overviewBlockers },
            'PUT /api/blockers/9': (request: any) => ({ body: request.body }),
            'POST /api/blockers/': (request: any) => ({ body: { id: 12, ...request.body } })
        };
        const mock = await start('#!/filter', routes);
        expect(wrapper!.find('.settings-filter-overview').exists()).toBe(true);
        expect(wrapper!.findAll('.settings-filter-table tbody tr').length).toBe(7);
        expect(wrapper!.text()).toContain('11');
        expect(wrapper!.text()).toContain('55');

        // Open first domain blocker details
        await wrapper!.findAll('.settings-filter-table')[0].findAll('tbody tr')[0].trigger('click');
        await settleSettings();
        expect(wrapper!.find('.settings-filter-details').exists()).toBe(true);
        expect(wrapper!.text()).toContain('Custom Ads');
        expect(wrapper!.find('.settings-filter-details tbody').text()).toContain('easylist / Adblock');
        const enableCheckbox = wrapper!.get('.settings-filter-details tbody input[type="checkbox"]');
        await enableCheckbox.setValue(false);
        await settleSettings();
        expect(mock.find('PUT', '/api/blockers/9')[0].body).toMatchObject({ enabled: false });

        // Add a custom blocker list from details page
        await wrapper!.findAll('.settings-filter-details .settings-action-bar button')
            .find((button) => button.text().trim() === 'Add')!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('New Domain Ad Blocker List');
        await wrapper!.find('.settings-dialog input[type="text"]').setValue('New Custom List');
        await wrapper!.get('.settings-dialog textarea').setValue('x.com');
        await wrapper!.find('.settings-dialog form').trigger('submit');
        await settleSettings();
        const createRequest = mock.find('POST', '/api/blockers/')[0];
        expect(createRequest.body).toMatchObject({
            category: 'ADS', type: 'DOMAIN', providedByEblocker: false, content: 'x.com', format: 'DOMAINS'
        });
        await vi.advanceTimersByTimeAsync(5000);
        await settleSettings();
        expect(mock.requests.some((request) => request.url
            === '/api/blockers/?type=DOMAIN&category=ADS&includeContent=false')).toBe(true);
    });

    it('manages content blocker lists and custom element hiding rules in filter details', async () => {
        const devices = makeDevices();
        let contentLists: Array<Record<string, any>> = [
            {
                id: 1, name: { en: 'uBlock Filters' }, description: {}, category: 'CONTENT', type: 'PATTERN',
                providedByEblocker: true, enabled: true, format: 'EASYLIST', updateStatus: 'READY',
                lastUpdate: '2026-12-18T10:00:00Z'
            },
            {
                id: 20, name: { en: 'My Content List' }, description: {}, category: 'CONTENT', type: 'PATTERN',
                providedByEblocker: false, enabled: true, content: 'example.org##.old-ad', format: 'EASYLIST',
                updateStatus: 'READY', lastUpdate: '2026-12-18T10:00:00Z'
            }
        ];
        const routes = {
            ...makeSettingsRoutes({ devices, users: makeUsers(), profiles: makeProfiles() }),
            'GET /api/adminconsole/devices': { body: devices },
            'GET /api/adminconsole/stats/total?type=dns': { body: { summary: { blockedQueriesByReason: {} } } },
            'GET /api/adminconsole/stats/total?type=pattern': { body: { summary: { blockedQueriesByReason: {} } } },
            'GET /api/adminconsole/dns/status': { body: true },
            'GET /api/adminconsole/ssl/status': { body: true },
            'GET /api/blockers/?type=PATTERN&category=CONTENT': () => ({ body: contentLists }),
            'GET /api/blockers/?type=PATTERN&category=CONTENT&includeContent=false': () => ({ body: contentLists }),
            'GET /api/blockers/element-hiding/status': { body: { enabled: true } },
            'PUT /api/blockers/element-hiding/status': (request: any) => ({ body: { enabled: request.body === true } }),
            'GET /api/blockers/element-hiding/': { body: ['example.org##.existing'] },
            'PUT /api/blockers/element-hiding/': (request: any) => ({ body: request.body }),
            'PUT /api/blockers/20': (request: any) => {
                contentLists = contentLists.map((entry) => entry.id === 20 ? { ...entry, ...request.body } : entry);
                return { body: contentLists.find((entry) => entry.id === 20) };
            },
            'POST /api/blockers/': (request: any) => {
                const entry = { id: 21, ...request.body, updateStatus: 'READY' };
                contentLists = [...contentLists, entry];
                return { body: entry };
            },
            'DELETE /api/blockers/20': () => {
                contentLists = contentLists.filter((entry) => entry.id !== 20);
                return { body: {} };
            }
        };
        const mock = await start('#!/filter', routes);
        await wrapper!.findAll('.settings-filter-table')[1].findAll('tbody tr')[3].trigger('click');
        await settleSettings();
        expect(wrapper!.find('.settings-filter-details').exists()).toBe(true);
        expect(wrapper!.text()).toContain('Video Ads & Content Blocker');
        expect(wrapper!.text()).toContain('My Content List');
        expect(wrapper!.find('.settings-filter-details tbody').text()).toContain('easylist / Adblock');

        // Custom element hiding rules toggle and dialog
        const elementHiding = wrapper!.get('.settings-element-hiding');
        expect(elementHiding.text()).toContain('Custom element hiding rules');
        const statusCheckbox = elementHiding.get('input[type="checkbox"]');
        expect((statusCheckbox.element as HTMLInputElement).checked).toBe(true);
        await statusCheckbox.setValue(false);
        await settleSettings();
        expect(mock.find('PUT', '/api/blockers/element-hiding/status')[0].body).toBe(false);
        expect((elementHiding.get('input[type="checkbox"]').element as HTMLInputElement).checked).toBe(false);

        await elementHiding.findAll('button').find((button) => button.text() === 'Edit')!.trigger('click');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Custom element hiding rules');
        const rulesArea = wrapper!.get('.settings-dialog textarea');
        await settleSettings();
        expect((rulesArea.element as HTMLTextAreaElement).value).toBe('example.org##.existing');
        await rulesArea.setValue('example.org##.existing\nbroken-line');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').text()).toContain('Line 2: Expected domain##CSS-selector');
        await rulesArea.setValue('example.org##.existing\nwww.example.org##.new-ad');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog').exists()).toBe(false);
        expect(mock.find('PUT', '/api/blockers/element-hiding/')[0].body)
            .toEqual(['example.org##.existing', 'www.example.org##.new-ad']);

        // Failed status update reverts the toggle and shows the status error
        mock.route('PUT', '/api/blockers/element-hiding/status', { status: 500, body: 'failed' });
        const beforeFailure = elementHiding.get('input[type="checkbox"]');
        await beforeFailure.setValue(true);
        await settleSettings();
        expect((wrapper!.get('.settings-element-hiding input[type="checkbox"]').element as HTMLInputElement).checked).toBe(false);
        expect(wrapper!.get('.settings-element-hiding').text()).toContain('Could not save the status.');

        // Toggle content list
        const customRow = wrapper!.findAll('.settings-filter-details tbody tr')
            .find((row) => row.text().includes('My Content List'))!;
        await customRow.get('input[type="checkbox"]').setValue(false);
        await settleSettings();
        expect(mock.find('PUT', '/api/blockers/20')[0].body).toMatchObject({ enabled: false });

        // Edit content list: format fixed to EasyList, update sent
        await customRow.findAll('button')[0].trigger('click');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog select').exists()).toBe(false);
        expect(wrapper!.find('.settings-dialog').text()).toContain('easylist / Adblock');
        expect(wrapper!.find('.settings-dialog').text()).toContain('cosmetic ## rules');
        const dialogArea = wrapper!.get('.settings-dialog textarea');
        expect((dialogArea.element as HTMLTextAreaElement).value).toBe('example.org##.old-ad');
        await dialogArea.setValue('example.org##.new-ad');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(mock.find('PUT', '/api/blockers/20').some((request) => {
            const body = request.body as Record<string, unknown>;
            return body.format === 'EASYLIST' && body.content === 'example.org##.new-ad';
        })).toBe(true);

        // Add a new content list with fixed EasyList format
        await wrapper!.findAll('.settings-filter-details .settings-action-bar button')
            .find((button) => button.text().trim() === 'Add')!.trigger('click');
        await settleSettings();
        expect(wrapper!.find('.settings-dialog select').exists()).toBe(false);
        await wrapper!.find('.settings-dialog input[type="text"]').setValue('Second Content List');
        await wrapper!.find('.settings-dialog textarea').setValue('www.example.org##.banner');
        await wrapper!.get('.settings-dialog form').trigger('submit');
        await settleSettings();
        const createRequest = mock.find('POST', '/api/blockers/')[0];
        expect(createRequest.body).toMatchObject({
            category: 'CONTENT', type: 'PATTERN', providedByEblocker: false,
            format: 'EASYLIST', content: 'www.example.org##.banner'
        });

        // Delete content list
        await wrapper!.findAll('.settings-filter-details .settings-action-bar .eb-button-flat')
            .find((button) => button.text().trim() === 'Edit')!.trigger('click');
        await nextTick();
        const deleteRow = wrapper!.findAll('.settings-filter-details tbody tr')
            .find((row) => row.text().includes('My Content List'))!;
        await deleteRow.get('input[type="checkbox"]').setValue(true);
        await wrapper!.findAll('.settings-filter-details .settings-action-bar button')
            .find((button) => button.text().trim() === 'Remove')!.trigger('click');
        await nextTick();
        await wrapper!.find('.settings-dialog button[type="submit"]').trigger('click');
        await settleSettings();
        expect(mock.count('DELETE', '/api/blockers/20')).toBe(1);
        expect(wrapper!.find('.settings-filter-details tbody').text()).not.toContain('My Content List');
    });

    it('updates advanced filter settings and errors when saving fails', async () => {
        const routes = {
            ...makeSettingsRoutes(),
            'GET /api/adminconsole/captiveportal': { body: { captivePortalResponderEnabled: true } },
            'PUT /api/adminconsole/captiveportal': (request: any) => ({ body: request.body }),
            'GET /api/adminconsole/compressionmode': { body: 'ALWAYS' },
            'PUT /api/adminconsole/compressionmode': (request: any) => ({ body: request.body }),
            'GET /api/adminconsole/webrtc': { body: { webRTCBlockEnabled: true } },
            'PUT /api/adminconsole/webrtc': (request: any) => ({ body: request.body }),
            'GET /api/adminconsole/referrer': { body: { httpRemovingEnabled: false } },
            'PUT /api/adminconsole/referrer': (request: any) => ({ body: request.body }),
            'GET /api/adminconsole/dnt': { body: { dntHeaderEnabled: true } },
            'PUT /api/adminconsole/dnt': (request: any) => ({ body: request.body }),
            'GET /api/adminconsole/ssl/status': { body: false }
        };
        const mock = await start('#!/filter/advanced', routes);
        expect(wrapper!.find('.settings-advanced-filter').exists()).toBe(true);
        expect(wrapper!.findAll('.settings-advanced-filter tbody tr')).toHaveLength(5);
        expect(wrapper!.findAll('.settings-advanced-filter img.settings-status-warn').length).toBeGreaterThanOrEqual(4);
        const selects = wrapper!.findAll('.settings-advanced-filter select');
        await selects[1].setValue('OFF');
        await settleSettings();
        expect(mock.find('PUT', '/api/adminconsole/compressionmode')[0].body).toBe('OFF');
        await selects[4].setValue(false);
        await settleSettings();
        expect(mock.find('PUT', '/api/adminconsole/dnt')[0].body).toEqual({ dntHeaderEnabled: false });

        // Saving error is shown as notification and logged
        mock.route('PUT', '/api/adminconsole/captiveportal', { status: 500, body: 'failed' });
        await selects[0].setValue(false);
        await settleSettings();
        expect(wrapper!.find('.settings-notification').text()).toContain('An error occurred');
    });

    it('runs filter analysis with recording controls, details dialog and authenticated CSV download', async () => {
        const devices = makeDevices();
        const createObjectURL = vi.fn(() => 'blob:csv');
        const revokeObjectURL = vi.fn();
        Object.defineProperty(window.URL, 'createObjectURL', { value: createObjectURL, configurable: true, writable: true });
        Object.defineProperty(window.URL, 'revokeObjectURL', { value: revokeObjectURL, configurable: true, writable: true });
        vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
        const results = [
            {
                id: 1, timestamp: 1766000000, domain: 'example.com', method: 'GET',
                url: 'https://example.com/', decision: 'BLOCK', decider: 'filter',
                headers: { Host: ['example.com'] }
            }
        ];
        let active = false;
        const routes = {
            ...makeSettingsRoutes({ devices }),
            'GET /api/adminconsole/devices': { body: devices },
            'GET /api/adminconsole/recorder': () => ({ body: { active, runningTime: 5, gatheredBytes: 42 } }),
            'POST /api/adminconsole/recorder': (request: any) => {
                active = true;
                return { body: request.body };
            },
            'DELETE /api/adminconsole/recorder': () => {
                active = false;
                return { body: {} };
            },
            'GET /api/adminconsole/recorder/results': { body: results },
            'GET /api/adminconsole/recorder/whatifmode': { body: { mode: false } },
            'PUT /api/adminconsole/recorder/whatifmode': (request: any) => ({ body: request.body }),
            'GET /api/adminconsole/recorder/results/csv': () => blobResponse(new Blob(['id,domain\n1,example.com']), {
                'Content-Type': 'text/csv',
                'Content-Disposition': 'attachment; filename="recordedTransactions.csv"'
            })
        };
        const mock = await start('#!/filter/analysis', routes);
        expect(wrapper!.find('.settings-analysis-view').exists()).toBe(true);
        await wrapper!.findAll('.settings-analysis-view button').find((button) => button.text().trim() === 'Refresh')!.trigger('click');
        await settleSettings();
        expect(wrapper!.text()).toContain('example.com');
        expect(wrapper!.text()).toContain('BLOCK');

        const whatIf = wrapper!.findAll('.settings-analysis-view input[type="checkbox"]')[0];
        await whatIf.setValue(true);
        await settleSettings();
        expect(mock.find('PUT', '/api/adminconsole/recorder/whatifmode')[0].body).toEqual({ mode: true });

        await wrapper!.findAll('.settings-analysis-view button').find((button) => button.text().trim() === 'Record')!.trigger('click');
        await settleSettings();
        const startRequest = mock.find('POST', '/api/adminconsole/recorder')[0];
        expect(startRequest.body).toMatchObject({ deviceId: 1, timeLimitSeconds: 300, sizeLimitBytes: 104857600 });
        expect(wrapper!.findAll('.settings-analysis-view button').find((button) => button.text().trim() === 'Stop')).toBeDefined();

        // Details dialog
        await wrapper!.findAll('.settings-analysis-view button').find((button) => button.text().trim() === 'Details')!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('example.com');
        expect(wrapper!.find('.settings-dialog').text()).toContain('Host: example.com');
        await wrapper!.find('.settings-dialog .eb-button-primary').trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').exists()).toBe(false);

        // CSV download with Authorization header
        await wrapper!.findAll('.settings-analysis-view button').find((button) => button.text().trim() === 'CSV Download')!.trigger('click');
        await settleSettings();
        const csvRequest = mock.find('GET', '/api/adminconsole/recorder/results/csv')[0];
        expect(csvRequest.headers.get('Authorization')).toBe('Bearer admin-jwt');
        expect(csvRequest.url).not.toContain('admin-jwt');
        expect(createObjectURL).toHaveBeenCalled();

        // Stop recording
        await wrapper!.findAll('.settings-analysis-view button').find((button) => button.text().trim() === 'Stop')!.trigger('click');
        await settleSettings();
        expect(mock.count('DELETE', '/api/adminconsole/recorder')).toBe(1);
        expect(wrapper!.findAll('.settings-analysis-view button').find((button) => button.text().trim() === 'Record')).toBeDefined();

        // Edit mode remove entry
        await wrapper!.findAll('.settings-analysis-view .settings-action-bar .eb-button-flat').find((button) => button.text().trim() === 'Edit')!.trigger('click');
        await nextTick();
        await wrapper!.get('.settings-analysis-view tbody input[type="checkbox"]').setValue(true);
        await wrapper!.findAll('.settings-analysis-view .settings-action-bar button').find((button) => button.text().includes('Remove'))!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-analysis-view table').text()).not.toContain('example.com');
    });

    it('keeps the running filter analysis device and limits when a second start is rejected', async () => {
        const devices = makeDevices();
        let conflict = false;
        let recorderInfo: Record<string, any> = {
            deviceId: 1, timeLimitSeconds: 300, sizeLimitBytes: 104857600,
            active: false, runningTime: 0, gatheredBytes: 0
        };
        const routes = {
            ...makeSettingsRoutes({ devices }),
            'GET /api/adminconsole/devices': { body: devices },
            'GET /api/adminconsole/recorder': () => ({ body: { ...recorderInfo } }),
            'POST /api/adminconsole/recorder': () => {
                conflict = true;
                recorderInfo = {
                    deviceId: 1, timeLimitSeconds: 300, sizeLimitBytes: 104857600,
                    active: true, runningTime: 12, gatheredBytes: 42
                };
                return { status: 409, statusText: 'Conflict', body: 'error.recorder.active' };
            },
            'GET /api/adminconsole/recorder/results': { body: [] },
            'GET /api/adminconsole/recorder/whatifmode': { body: { mode: false } }
        };
        await start('#!/filter/analysis', routes);
        const selects = () => wrapper!.findAll('.settings-analysis-view select');
        expect((selects()[0].element as HTMLSelectElement).selectedOptions[0].text).toContain('Laptop');
        await selects()[0].setValue(devices[1]);
        await selects()[1].setValue(60);
        await selects()[2].setValue(10485760);
        await nextTick();
        await wrapper!.findAll('.settings-analysis-view button').find((button) => button.text().trim() === 'Record')!.trigger('click');
        await settleSettings();
        expect(conflict).toBe(true);
        const recordButton = wrapper!.findAll('.settings-analysis-view button').find((button) => button.text().trim() === 'Record');
        expect(recordButton).toBeUndefined();
        expect(wrapper!.findAll('.settings-analysis-view button').find((button) => button.text().trim() === 'Stop')).toBeDefined();
        expect((selects()[0].element as HTMLSelectElement).selectedOptions[0].text).toContain('Laptop');
        expect((selects()[1].element as HTMLSelectElement).value).toBe('300');
        expect((selects()[2].element as HTMLSelectElement).value).toBe('104857600');
    });

    it('drives manual recording workflow including TrustedApp definition saving', async () => {
        const devices = makeDevices();
        let recording = false;
        const recordedUrls: Array<Record<string, any>> = [];
        const routes = {
            ...makeSettingsRoutes({ devices }),
            'GET /api/adminconsole/devices': { body: devices },
            'GET /api/adminconsole/trustedapps/id/0': {
                body: { id: 0, name: '', description: {}, whitelistedDomainsIps: [], enabled: false }
            },
            'PUT /api/adminconsole/trustedapps/id/0': (request: any) => ({ body: request.body }),
            'POST /api/adminconsole/trustedapps/id': (request: any) => ({ body: { id: 9, ...request.body } }),
            'PUT /api/adminconsole/trustedapps/enable': (request: any) => ({ body: request.body }),
            'GET /api/adminconsole/trustedapps/all': {
                body: [{ id: 3, name: 'Existing App', description: {}, whitelistedDomainsIps: [], hidden: false }]
            },
            'GET /api/adminconsole/openvpn/certificates/downloadClientConf/1?deviceType=OTHER': { body: {} },
            'GET /api/adminconsole/recording/status': () => ({ body: recording }),
            'POST /api/adminconsole/recording/toggle': (request: any) => {
                recording = request.body.recordingStatus === 'start';
                return { body: request.body };
            },
            'GET /api/adminconsole/recording/result': () => ({ body: [{ recordedDomain: 'tracker.example.com' }] })
        };
        const mock = await start('#!/https/manualrecording', routes);
        expect(wrapper!.find('.settings-manual-recording').exists()).toBe(true);
        const trustedSaves = () => mock.requests.filter((request) => request.url === '/api/adminconsole/trustedapps/id/0' && request.method === 'PUT');
        expect(trustedSaves()[0].body).toMatchObject({
            id: 0,
            whitelistedDomainsIps: [],
            blacklistedDomains: [],
            domainsIps: ''
        });
        const primaryButtons = () => wrapper!.findAll('.settings-manual-recording button');
        await primaryButtons().find((button) => button.text().trim() === 'Record')!.trigger('click');
        await settleSettings();
        const startRequest = mock.find('POST', '/api/adminconsole/recording/toggle')[0];
        expect(startRequest.body).toMatchObject({ recordingStatus: 'start', targetID: 1, timeLimit: 300, sizeLimit: 100 });

        await primaryButtons().find((button) => button.text().trim() === 'Stop')!.trigger('click');
        await settleSettings();
        expect(mock.find('POST', '/api/adminconsole/recording/toggle')[1].body).toEqual({ recordingStatus: 'stop' });
        expect(wrapper!.text()).toContain('tracker.example.com');
        expect(wrapper!.text()).toContain('eBlocker enabled');

        // Mark as temporary FILTER and save temporary rule set
        const tempSelect = wrapper!.get('.settings-manual-recording tbody select');
        await tempSelect.setValue('FILTER');
        await settleSettings();
        expect(trustedSaves()[trustedSaves().length - 1].body).toMatchObject({
            id: 0,
            whitelistedDomainsIps: [],
            blacklistedDomains: ['tracker.example.com']
        });

        // Mark as temporary ALLOW and save temporary rule set
        await tempSelect.setValue('ALLOW');
        await settleSettings();
        expect(trustedSaves()[trustedSaves().length - 1].body).toMatchObject({
            id: 0,
            whitelistedDomainsIps: ['tracker.example.com'],
            blacklistedDomains: []
        });

        // Save as new TrustedApp
        await primaryButtons().find((button) => button.text().trim() === 'Create new')!.trigger('click');
        await nextTick();
        expect(wrapper!.find('.settings-dialog').text()).toContain('New Trusted App Definition');
        await wrapper!.findAll('.settings-dialog input[type="text"]')[0].setValue('Recorded App');
        await wrapper!.find('.settings-dialog form').trigger('submit');
        await settleSettings();
        expect(mock.count('POST', '/api/adminconsole/trustedapps/id')).toBe(1);
        expect(wrapper!.find('.settings-notification-region').text()).toContain('Recorded App');
    });
});
