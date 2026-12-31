import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick } from 'vue';
import SettingsApp from '../settings/App.vue';
import { createMockFetch, setLocation, setWindowWidth, settle, type MockHandler, type MockResponseSpec } from './helpers';
import { makeSettingsRoutes, settleSettings, type SettingsRouteOptions } from './settings-helpers';

const USERS = [
    { id: 1, name: 'Alice', userRole: 'PARENT', associatedProfileId: 1, system: false, nameKey: 'PARENTAL_CONTROL_USER_NAME' },
    { id: 2, name: 'Standard', userRole: 'OTHER', associatedProfileId: 1, system: true, nameKey: 'SHARED.USER.NAME.STANDARD_USER' }
];

const PROFILES = [
    {
        id: 1,
        name: 'Profile 1',
        controlmodeUrls: true,
        internetAccessRestrictionMode: 1,
        inaccessibleSitesPackages: [],
        accessibleSitesPackages: [],
        controlmodeTime: true,
        controlmodeMaxUsage: true,
        internetAccessContingents: [],
        maxUsageTimeByDay: {}
    }
];

function makeDevices() {
    return [
        {
            id: 1, name: 'Laptop', vendor: 'Acme', hardwareAddress: 'aa:bb:cc:dd:ee:01',
            ipAddresses: ['192.168.3.50'], isOnline: true, enabled: true, paused: false,
            assignedUser: 1, operatingUser: 1, defaultSystemUser: 2, isCurrentDevice: true,
            sslEnabled: true, sslRecordErrorsEnabled: true, filterMode: 'AUTOMATIC',
            filterAdsEnabled: true, filterTrackersEnabled: true, malwareFilterEnabled: true,
            controlBarAutoMode: false, iconMode: 'ON', messageShowInfo: true, messageShowAlert: false,
            useAnonymizationService: false, routeThroughTor: false, mobileState: true,
            mobilePrivateNetworkAccess: false, isEblocker: false, isGateway: false
        },
        {
            id: 2, name: 'Phone', vendor: 'PhoneCo', hardwareAddress: 'aa:bb:cc:dd:ee:02',
            ipAddresses: ['192.168.3.51'], isOnline: false, enabled: true, paused: false,
            assignedUser: 1, operatingUser: 1, defaultSystemUser: 2,
            sslEnabled: false, sslRecordErrorsEnabled: false, filterMode: 'AUTOMATIC',
            filterAdsEnabled: true, filterTrackersEnabled: true, malwareFilterEnabled: true,
            controlBarAutoMode: false, iconMode: 'OFF', messageShowInfo: true, messageShowAlert: false,
            useAnonymizationService: false, routeThroughTor: false, mobileState: false,
            mobilePrivateNetworkAccess: false, isEblocker: false, isGateway: false
        }
    ];
}

function preview(overrides: Record<string, any> = {}) {
    return {
        domain: 'example.com',
        action: 'ALLOW',
        includeSubdomains: true,
        scope: 'USER',
        userId: 1,
        affectedDevices: [
            { id: '1', name: 'Laptop', matchedBy: ['OPERATING_USER'], operatingUser: 1, assignedUser: 1, enabled: true, paused: false, sslEnabled: true },
            { id: '2', name: 'Phone', matchedBy: ['OPERATING_USER', 'ASSIGNED_USER'], operatingUser: 1, assignedUser: 1, enabled: true, paused: false, sslEnabled: false }
        ],
        conflicts: [
            {
                type: 'LOCAL_BLOCK', domain: 'example.com', action: 'BLOCK', localUserId: 1, localUserName: 'Alice',
                requiresConfirmation: true, blocking: false, deviceIds: ['1', '2']
            }
        ],
        protectionRequirements: [
            { code: 'CENTRAL_OVERRIDES_LOCAL' },
            { code: 'MALWARE_PARENTAL_UNCHANGED' },
            { code: 'HTTPS_NOT_ENABLED', deviceId: '2', deviceName: 'Phone' }
        ],
        requiresConfirmation: true,
        blocked: false,
        ...overrides
    };
}

function view(overrides: Record<string, any> = {}) {
    return {
        rule: {
            id: 5, domain: 'example.com', action: 'ALLOW', includeSubdomains: true,
            scope: 'USER', userId: 1, deviceId: null, createdAt: '2026-12-31T10:00:00Z', replacedRules: []
        },
        affectedDevices: [
            { id: '1', name: 'Laptop', matchedBy: ['OPERATING_USER'], operatingUser: 1, assignedUser: 1 },
            { id: '2', name: 'Phone', matchedBy: ['OPERATING_USER', 'ASSIGNED_USER'], operatingUser: 1, assignedUser: 1 }
        ],
        conflicts: [],
        canUndo: false,
        ...overrides
    };
}

describe('Settings Vue app - device central rules', () => {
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

    function baseDeviceRoutes(devices: Array<Record<string, any>>, extra: Record<string, MockHandler | MockResponseSpec> = {}) {
        return {
            ...makeSettingsRoutes({ devices, users: USERS, profiles: PROFILES } as SettingsRouteOptions),
            'GET /api/adminconsole/devices': () => ({ body: devices }),
            'GET /api/adminconsole/devices/1': () => ({ body: devices[0] }),
            'GET /api/adminconsole/devices/2': () => ({ body: devices[1] }),
            'GET /api/adminconsole/network/dhcpstate': { body: true },
            'GET /api/adminconsole/useragent/cloaked?deviceId=1&userId=1': { body: { agentName: 'Off' } },
            'GET /api/adminconsole/useragent/list': { body: ['Firefox', 'Chrome'] },
            'GET /api/adminconsole/tor/config/1': { body: { sessionUseTor: false } },
            'GET /api/adminconsole/vpn/profile/status/1': { body: { up: false } },
            'GET /api/adminconsole/openvpn/status': { body: { isRunning: false, isFirstStart: false, host: null } },
            'GET /api/adminconsole/openvpn/certificates': { body: [] },
            'GET /api/adminconsole/device/pause?deviceId=1': { body: { pausing: 0, pausingAllowed: true } },
            ...extra
        };
    }

    async function openCentralRules(extra: Record<string, MockHandler | MockResponseSpec> = {}, devices = makeDevices()) {
        setLocation('/settings/#!/devices/list');
        const mock = createMockFetch(baseDeviceRoutes(devices, {
            'GET /api/adminconsole/centraldomainrules': { body: [] },
            ...extra
        }));
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp, { attachTo: document.body });
        await settleSettings();
        const row = wrapper.findAll('.settings-devices-table tbody tr').find((entry) => entry.text().includes('Laptop'));
        await row!.trigger('click');
        await settleSettings();
        const tab = wrapper.findAll('.settings-tabs .settings-tab').find((entry) => entry.text().includes('Central rules'));
        expect(tab).toBeTruthy();
        await tab!.trigger('click');
        await settleSettings();
        return mock;
    }

    it('previews domain, subdomains, user-list devices, conflicts and protection, applies and undoes', async () => {
        let rules: any[] = [];
        const mock = await openCentralRules({
            'GET /api/adminconsole/centraldomainrules': () => ({ body: rules }),
            'POST /api/adminconsole/centraldomainrules/preview': () => ({ body: preview() }),
            'POST /api/adminconsole/centraldomainrules': () => {
                const created = view();
                rules = [created];
                return { body: created };
            },
            'POST /api/adminconsole/centraldomainrules/5/undo': () => {
                rules = [];
                return { body: { removedRuleId: 5, restoredRules: [] } };
            }
        });

        expect(wrapper!.find('.settings-central-rules').text()).toContain('Precedence: central rules override local allow/block lists');
        expect(wrapper!.find('.central-rules-empty').text()).toContain('No central rules defined yet');

        // empty domain validation
        await wrapper!.get('.central-rules-preview').trigger('click');
        await nextTick();
        expect(wrapper!.get('.central-rules-error').text()).toContain('Please enter a domain');
        expect(mock.count('POST', '/api/adminconsole/centraldomainrules/preview')).toBe(0);

        await wrapper!.get('#central-rule-domain').setValue('Example.com');
        const allowRadio = wrapper!.findAll('.settings-central-rules input[type="radio"]')
            .find((radio) => (radio.element as HTMLInputElement).value === 'ALLOW');
        await allowRadio!.setValue(true);
        await wrapper!.get('#central-rule-subdomains').setValue(true);
        const scopeRadios = wrapper!.findAll('.settings-central-rules input[type="radio"]')
            .filter((radio) => ['DEVICE', 'USER'].includes((radio.element as HTMLInputElement).value));
        await scopeRadios.find((radio) => (radio.element as HTMLInputElement).value === 'USER')!.setValue(true);
        await nextTick();
        expect(wrapper!.find('#central-rule-user').exists()).toBe(true);

        await wrapper!.get('.central-rules-preview').trigger('click');
        await settleSettings();

        const previewRequest = mock.find('POST', '/api/adminconsole/centraldomainrules/preview')[0].body as Record<string, any>;
        expect(previewRequest).toMatchObject({
            domain: 'Example.com', action: 'ALLOW', includeSubdomains: true,
            scope: 'USER', deviceId: '1', userId: 1, confirmConflict: false
        });

        const panel = wrapper!.get('.central-rules-preview-panel');
        expect(panel.get('.central-rules-preview-domain').text()).toBe('example.com');
        expect(panel.get('.central-rules-preview-action').text()).toContain('Allow');
        expect(panel.get('.central-rules-preview-subdomains').text()).toContain('Included');
        expect(panel.text()).toContain('Laptop');
        expect(panel.text()).toContain('Phone');
        expect(panel.text()).toContain('operating user');
        expect(panel.text()).toContain('assigned user');
        expect(panel.get('.central-rules-conflicts').text()).toContain('Local block list of Alice contains example.com');
        expect(panel.get('.central-rules-protection').text()).toContain('Central rules take precedence over local allow/block lists.');
        expect(panel.get('.central-rules-protection').text()).toContain('Malware and parental-control protection remain active.');
        expect(panel.get('.central-rules-protection').text()).toContain('HTTPS inspection is disabled');
        expect(panel.get('.central-rules-confirm-warning').text()).toContain('Conflicts were found');
        expect(panel.get('.central-rules-confirm').attributes('disabled')).toBeUndefined();

        // cancel closes preview without writing
        await panel.get('.central-rules-cancel').trigger('click');
        await nextTick();
        expect(wrapper!.find('.central-rules-preview-panel').exists()).toBe(false);
        expect(mock.count('POST', '/api/adminconsole/centraldomainrules')).toBe(0);

        // preview again and confirm
        await wrapper!.get('.central-rules-preview').trigger('click');
        await settleSettings();
        await wrapper!.get('.central-rules-confirm').trigger('click');
        await settleSettings();

        const applyRequest = mock.find('POST', '/api/adminconsole/centraldomainrules')[0].body as Record<string, any>;
        expect(applyRequest).toMatchObject({
            domain: 'Example.com', action: 'ALLOW', includeSubdomains: true,
            scope: 'USER', deviceId: '1', userId: 1, confirmConflict: true
        });
        expect(wrapper!.find('.central-rules-preview-panel').exists()).toBe(false);
        expect((wrapper!.get('#central-rule-domain').element as HTMLInputElement).value).toBe('');
        expect(wrapper!.get('.central-rules-notice').text()).toContain('Central rule for example.com was saved.');
        expect(wrapper!.find('.central-rules-list').text()).toContain('example.com');
        expect(wrapper!.find('.central-rules-list').text()).toContain('User list: Alice');
        expect(wrapper!.find('.central-rules-list').text()).toContain('Laptop, Phone');

        // undo last applied rule
        await wrapper!.get('.central-rules-undo-last').trigger('click');
        await settleSettings();
        expect(mock.count('POST', '/api/adminconsole/centraldomainrules/5/undo')).toBe(1);
        expect(wrapper!.get('.central-rules-notice').text()).toContain('Central rule was undone.');
        expect(wrapper!.find('.central-rules-empty').exists()).toBe(true);
    });

    it('handles duplicate blocking, preview errors and failed apply without stale success state', async () => {
        let applyFail = true;
        const mock = await openCentralRules({
            'POST /api/adminconsole/centraldomainrules/preview': () => ({
                body: preview({ blocked: true, requiresConfirmation: false, conflicts: [{ type: 'DUPLICATE', domain: 'example.com', blocking: true }] })
            }),
            'POST /api/adminconsole/centraldomainrules': () => {
                if (applyFail) {
                    return { status: 500, statusText: 'Internal Server Error', body: { message: 'boom' } };
                }
                return { body: view() };
            }
        });

        await wrapper!.get('#central-rule-domain').setValue('example.com');
        await wrapper!.get('.central-rules-preview').trigger('click');
        await settleSettings();
        expect(wrapper!.get('.central-rules-blocked').text()).toContain('identical central rule already exists');
        expect(wrapper!.get('.central-rules-confirm').attributes('disabled')).toBeDefined();
        expect(mock.count('POST', '/api/adminconsole/centraldomainrules')).toBe(0);

        // cancel, then preview returns retryable conflict error
        await wrapper!.get('.central-rules-cancel').trigger('click');
        mock.route('POST', '/api/adminconsole/centraldomainrules/preview', () => ({ body: preview({ requiresConfirmation: true }) }));
        await wrapper!.get('.central-rules-preview').trigger('click');
        await settleSettings();
        expect(wrapper!.find('.central-rules-preview-panel').exists()).toBe(true);
        expect(mock.find('POST', '/api/adminconsole/centraldomainrules/preview').length).toBe(2);

        // failed apply shows error, clears preview and does not show success notice
        await wrapper!.get('.central-rules-confirm').trigger('click');
        await settleSettings();
        expect(wrapper!.get('.central-rules-error').text()).toContain('could not be saved');
        expect(wrapper!.find('.central-rules-notice').exists()).toBe(false);
        expect(wrapper!.find('.central-rules-preview-panel').exists()).toBe(false);
        // form value preserved for retry, list reloaded (not stale)
        expect((wrapper!.get('#central-rule-domain').element as HTMLInputElement).value).toBe('example.com');
        expect(mock.count('GET', '/api/adminconsole/centraldomainrules')).toBeGreaterThanOrEqual(2);

        // preview failure shows error
        mock.route('POST', '/api/adminconsole/centraldomainrules/preview', () => ({ status: 409, body: { message: 'CONFLICT' } }));
        await wrapper!.get('.central-rules-preview').trigger('click');
        await settleSettings();
        expect(wrapper!.get('.central-rules-error').text()).toContain('conflicts with an existing rule');
        expect(wrapper!.find('.central-rules-preview-panel').exists()).toBe(false);
    });

    it('lists own rules, restores replaced rules via undo and removes with error handling', async () => {
        const undoable = view({
            canUndo: true,
            conflicts: [{
                type: 'LOCAL_ALLOW', domain: 'example.com', action: 'BLOCK', localUserId: 1, localUserName: 'Alice',
                requiresConfirmation: true, blocking: false, deviceIds: ['1']
            }]
        });
        const deviceRule = view({
            rule: {
                ...view().rule,
                id: 6, domain: 'other.example', action: 'BLOCK', includeSubdomains: false,
                scope: 'DEVICE', userId: null, deviceId: '1', replacedRules: []
            },
            canUndo: false,
            conflicts: []
        });
        let rules: any[] = [undoable, deviceRule];
        let failDelete = true;
        const mock = await openCentralRules({
            'GET /api/adminconsole/centraldomainrules': () => ({ body: rules }),
            'POST /api/adminconsole/centraldomainrules/5/undo': () => {
                rules = rules.filter((entry) => entry.rule.id !== 5);
                return { body: { removedRuleId: 5, restoredRules: [] } };
            },
            'DELETE /api/adminconsole/centraldomainrules/6': () => {
                if (failDelete) {
                    return { status: 500, body: {} };
                }
                rules = rules.filter((entry) => entry.rule.id !== 6);
                return { body: deviceRule };
            }
        });

        expect(wrapper!.findAll('.central-rules-item')).toHaveLength(2);
        const listText = wrapper!.find('.central-rules-list').text();
        expect(listText).toContain('example.com');
        expect(listText).toContain('(incl. subdomains)');
        expect(listText).toContain('Local allow list of Alice contains example.com');
        expect(wrapper!.find('.central-rules-item-undo').text()).toContain('Undo and restore previous rule');

        await wrapper!.find('.central-rules-item-undo').trigger('click');
        await settleSettings();
        expect(mock.count('POST', '/api/adminconsole/centraldomainrules/5/undo')).toBe(1);
        expect(wrapper!.get('.central-rules-notice').text()).toContain('Central rule was undone.');
        expect(wrapper!.findAll('.central-rules-item')).toHaveLength(1);
        expect(wrapper!.find('.central-rules-list').text()).toContain('other.example');

        // failed remove shows error and reloads list (rule still present)
        await wrapper!.find('.central-rules-item-remove').trigger('click');
        await settleSettings();
        expect(mock.count('DELETE', '/api/adminconsole/centraldomainrules/6')).toBe(1);
        expect(wrapper!.get('.central-rules-error').text()).toContain('could not be removed');
        expect(wrapper!.findAll('.central-rules-item')).toHaveLength(1);
        expect(wrapper!.find('.central-rules-list').text()).toContain('other.example');

        // successful remove clears list
        failDelete = false;
        await wrapper!.find('.central-rules-item-remove').trigger('click');
        await settleSettings();
        expect(mock.count('DELETE', '/api/adminconsole/centraldomainrules/6')).toBe(2);
        expect(wrapper!.get('.central-rules-notice').text()).toContain('Central rule was removed.');
        expect(wrapper!.find('.central-rules-empty').exists()).toBe(true);
    });

    it('resets stale preview and form when switching device while preview is pending', async () => {
        let resolvePreview: ((value: any) => void) | undefined;
        const pending = new Promise<any>((resolve) => {
            resolvePreview = resolve;
        });
        const mock = await openCentralRules({
            'POST /api/adminconsole/centraldomainrules/preview': () => pending.then((body) => ({ body }))
        });

        await wrapper!.get('#central-rule-domain').setValue('slow.example');
        await wrapper!.get('.central-rules-preview').trigger('click');
        await nextTick();
        expect(wrapper!.get('.central-rules-preview').attributes('disabled')).toBeDefined();

        // switch to Phone via paginator next button
        await wrapper!.find('.settings-details-paginator button:last-child').trigger('click');
        await settleSettings();
        expect(wrapper!.find('.settings-details-paginator').text()).toContain('Phone');
        expect((wrapper!.get('#central-rule-domain').element as HTMLInputElement).value).toBe('');

        // late preview response must be ignored for the new device
        resolvePreview!(preview());
        await settleSettings();
        expect(wrapper!.find('.central-rules-preview-panel').exists()).toBe(false);
        expect(wrapper!.find('.central-rules-error').exists()).toBe(false);
        expect(mock.count('POST', '/api/adminconsole/centraldomainrules/preview')).toBe(1);
    });
});
