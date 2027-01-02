import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick } from 'vue';
import SettingsApp from '../settings/App.vue';
import { createMockFetch, setLocation, setWindowWidth, type MockHandler, type MockResponseSpec } from './helpers';
import { findButton, makeSettingsRoutes, settingsFallback, settleSettings, type SettingsRouteOptions } from './settings-helpers';
import { decisionItem, decisionResponse } from './decision-test-helpers';

const USERS = [
    { id: 1, name: 'Alice', userRole: 'PARENT', associatedProfileId: 1, system: false, nameKey: 'PARENTAL_CONTROL_USER_NAME' },
    { id: 2, name: 'Standard', userRole: 'OTHER', associatedProfileId: 1, system: true, nameKey: 'SHARED.USER.NAME.STANDARD_USER' }
];

const PROFILES = [
    {
        id: 1, name: 'Profile 1', controlmodeUrls: true, internetAccessRestrictionMode: 1,
        inaccessibleSitesPackages: [], accessibleSitesPackages: [], controlmodeTime: true,
        controlmodeMaxUsage: true, internetAccessContingents: [], maxUsageTimeByDay: {}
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
            mobilePrivateNetworkAccess: false, isEblocker: false, isGateway: false,
            domainRecordingEnabled: true
        },
        {
            id: 2, name: 'Phone', vendor: 'PhoneCo', hardwareAddress: 'aa:bb:cc:dd:ee:02',
            ipAddresses: ['192.168.3.51'], isOnline: false, enabled: true, paused: false,
            assignedUser: 1, operatingUser: 1, defaultSystemUser: 2,
            sslEnabled: false, sslRecordErrorsEnabled: false, filterMode: 'AUTOMATIC',
            filterAdsEnabled: true, filterTrackersEnabled: true, malwareFilterEnabled: true,
            controlBarAutoMode: false, iconMode: 'OFF', messageShowInfo: true, messageShowAlert: false,
            useAnonymizationService: false, routeThroughTor: false, mobileState: true,
            mobilePrivateNetworkAccess: false, isEblocker: false, isGateway: false,
            domainRecordingEnabled: true
        }
    ];
}

function decisionsFixture(): Record<string, any> {
    return decisionResponse({
        items: [
            decisionItem({
                id: '1:1044',
                ts: '2030-01-01T09:43:10.412Z',
                device: { id: '1', name: 'Laptop' },
                target: 'blocked.example',
                layer: 'DNS',
                decision: 'blocked',
                rule: {
                    type: 'list', ruleId: null, listId: 7, listName: 'Domain list',
                    ruleDefinition: null, profileId: 3, scope: null
                },
                ruleState: 'active',
                targetClass: 'blocked',
                partialReasons: [],
                stageMix: false,
                jump: { kind: 'filterList', listId: 7, highlight: 'blocked.example' }
            }),
            decisionItem({
                id: '1:1043',
                ts: '2030-01-01T09:42:50.000Z',
                device: { id: '1', name: 'Laptop' },
                target: 'allowed.example',
                layer: 'DNS',
                decision: 'allowed',
                rule: {
                    type: 'none', ruleId: null, listId: null, listName: null,
                    ruleDefinition: null, profileId: null, scope: null
                },
                ruleState: 'no_rule',
                targetClass: 'allowed',
                partialReasons: [],
                stageMix: false,
                jump: { kind: 'none' }
            })
        ]
    });
}

function previewFor(body: Record<string, any>): Record<string, any> {
    const userScope = body.scope === 'USER';
    return {
        domain: body.domain,
        action: body.action,
        includeSubdomains: body.includeSubdomains === true,
        scope: body.scope,
        deviceId: body.deviceId,
        userId: userScope ? (body.userId ?? 1) : undefined,
        affectedDevices: userScope
            ? [
                {
                    id: '1', name: 'Laptop', matchedBy: ['OPERATING_USER'], operatingUser: 1,
                    assignedUser: 1, enabled: true, paused: false, sslEnabled: true
                },
                {
                    id: '2', name: 'Phone', matchedBy: ['OPERATING_USER'], operatingUser: 1,
                    assignedUser: 1, enabled: true, paused: false, sslEnabled: false
                }
            ]
            : [
                {
                    id: '1', name: 'Laptop', matchedBy: ['DEVICE'], operatingUser: 1,
                    assignedUser: 1, enabled: true, paused: false, sslEnabled: true
                }
            ],
        conflicts: [
            {
                type: 'LOCAL_BLOCK', domain: body.domain, action: body.action,
                localUserId: 1, localUserName: 'Alice',
                requiresConfirmation: true, blocking: false, deviceIds: ['1']
            }
        ],
        protectionRequirements: [
            { code: 'CENTRAL_OVERRIDES_LOCAL' },
            { code: 'MALWARE_PARENTAL_UNCHANGED' }
        ],
        requiresConfirmation: true,
        blocked: false
    };
}

function viewFor(body: Record<string, any>): Record<string, any> {
    return {
        rule: {
            id: 5, domain: body.domain, action: body.action,
            includeSubdomains: body.includeSubdomains === true,
            scope: body.scope, userId: body.scope === 'USER' ? (body.userId ?? 1) : undefined,
            deviceId: body.scope === 'DEVICE' ? body.deviceId : undefined,
            createdAt: '2030-01-01T10:00:00Z', replacedRules: []
        },
        affectedDevices: body.scope === 'USER'
            ? [{ id: '1', name: 'Laptop' }, { id: '2', name: 'Phone' }]
            : [{ id: '1', name: 'Laptop' }],
        conflicts: [],
        canUndo: false
    };
}

describe('Devices rules tab prefill and scope-confirmed handoff from PF decisions', () => {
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

    async function start(hash = '#!/devices/details?deviceId=1&tab=personalFirewall', options: SettingsRouteOptions = {}) {
        setLocation('/settings/' + hash);
        const devices = makeDevices();
        const state = {
            previewBodies: [] as Record<string, any>[],
            applyBodies: [] as Record<string, any>[],
            rules: [] as Record<string, any>[]
        };
        const routes: Record<string, MockHandler | MockResponseSpec> = {
            ...makeSettingsRoutes({ devices, users: USERS, profiles: PROFILES, ...options } as any),
            'GET /api/adminconsole/devices': () => ({ body: devices }),
            'GET /api/adminconsole/devices/1': () => ({ body: devices[0] }),
            'GET /api/adminconsole/devices/2': () => ({ body: devices[1] }),
            'GET /api/adminconsole/network/dhcpstate': { body: true },
            'GET /api/adminconsole/useragent/cloaked?deviceId=1&userId=1': { body: { agentName: 'Off' } },
            'GET /api/adminconsole/useragent/list': { body: ['Chrome'] },
            'GET /api/adminconsole/tor/config/1': { body: { sessionUseTor: false } },
            'GET /api/adminconsole/vpn/profile/status/1': { body: { up: false } },
            'GET /api/adminconsole/openvpn/status': { body: { isRunning: false, isFirstStart: false, host: null } },
            'GET /api/adminconsole/openvpn/certificates': { body: [] },
            'GET /api/adminconsole/device/pause?deviceId=1': { body: { pausing: 0, pausingAllowed: true } },
            'GET /api/adminconsole/device-recorder/1': {
                body: {
                    deviceId: '1', enabled: true, from: 1766000000000, to: 1766003600000,
                    domains: { 'blocked.example': { count: 3, blocked: true, patternBlocked: 0, patternPassed: 0 } }
                }
            },
            'GET /api/adminconsole/device-recorder/1/decisions?preset=1h&view=all': {
                body: decisionsFixture()
            },
            'GET /api/adminconsole/centraldomainrules': () => ({ body: state.rules }),
            'POST /api/adminconsole/centraldomainrules/preview': (request: any) => {
                const body = (request.body || {}) as Record<string, any>;
                state.previewBodies.push(body);
                return { body: previewFor(body) };
            },
            'POST /api/adminconsole/centraldomainrules': (request: any) => {
                const body = (request.body || {}) as Record<string, any>;
                state.applyBodies.push(body);
                const created = viewFor(body);
                state.rules = [created];
                return { body: created };
            }
        };
        const mock = createMockFetch(routes, settingsFallback);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(SettingsApp, { attachTo: document.body });
        await settleSettings();
        return { mock, state };
    }

    it('hands off a blocked decision with inverse ALLOW prefill, previews scope/conflicts and requires explicit scope confirmation', async () => {
        const { mock, state } = await start();
        const pf = wrapper!.get('.settings-personal-firewall');
        expect(pf.find('table.pf-decisions-table').exists()).toBe(true);
        expect(mock.count('POST', '/api/adminconsole/centraldomainrules/preview')).toBe(0);
        expect(mock.count('POST', '/api/adminconsole/centraldomainrules')).toBe(0);

        await pf.get('table.pf-decisions-table tbody tr[data-decision-target="blocked.example"] [data-action="handoff"]').trigger('click');
        await settleSettings();

        expect(window.location.hash).toBe('#!/devices/details?deviceId=1&tab=rules&domain=blocked.example&action=ALLOW&includeSubdomains=false&source=decisions');
        expect(wrapper!.find('.settings-device-details').exists()).toBe(true);
        expect(wrapper!.find('.settings-tab.is-active').text()).toBe('Central rules');
        expect((wrapper!.get('#central-rule-domain').element as HTMLInputElement).value).toBe('blocked.example');
        const radios = wrapper!.findAll('.settings-central-rules input[type="radio"]');
        const allowRadio = radios.find((radio) => (radio.element as HTMLInputElement).value === 'ALLOW')!;
        expect((allowRadio.element as HTMLInputElement).checked).toBe(true);
        const blockRadio = radios.find((radio) => (radio.element as HTMLInputElement).value === 'BLOCK')!;
        expect((blockRadio.element as HTMLInputElement).checked).toBe(false);
        expect((wrapper!.get('#central-rule-subdomains').element as HTMLInputElement).checked).toBe(false);
        const scopeRadios = radios.filter((radio) => ['DEVICE', 'USER'].includes((radio.element as HTMLInputElement).value));
        expect((scopeRadios.find((radio) => (radio.element as HTMLInputElement).value === 'DEVICE')!.element as HTMLInputElement).checked).toBe(true);
        expect(wrapper!.get('.central-rules-prefill-note').text()).toContain('Prefilled from a Personal Firewall decision');
        expect(wrapper!.get('.central-rules-prefill-note').text()).not.toContain('HTTPS failure page');
        // No preview or apply request happens on navigation; nothing is applied without preview.
        expect(wrapper!.find('.central-rules-preview-panel').exists()).toBe(false);
        expect(mock.count('POST', '/api/adminconsole/centraldomainrules/preview')).toBe(0);
        expect(mock.count('POST', '/api/adminconsole/centraldomainrules')).toBe(0);

        // Preview with DEVICE scope.
        await wrapper!.get('.central-rules-preview').trigger('click');
        await settleSettings();
        expect(state.previewBodies).toHaveLength(1);
        expect(state.previewBodies[0]).toMatchObject({
            domain: 'blocked.example', action: 'ALLOW', includeSubdomains: false,
            scope: 'DEVICE', deviceId: '1', confirmConflict: false
        });
        expect(state.applyBodies).toHaveLength(0);
        let panel = wrapper!.get('.central-rules-preview-panel');
        expect(panel.get('.central-rules-preview-scope').text()).toContain('Only this device – Laptop');
        expect(panel.get('.central-rules-preview-action').text()).toContain('Allow');
        expect(panel.text()).toContain('Laptop');
        expect(panel.text()).toContain('Local block list of Alice contains blocked.example');
        expect(panel.text()).toContain('Central rules take precedence over local allow/block lists.');
        expect(panel.get('.central-rules-confirm-warning').text()).toContain('Conflicts were found');
        const deviceConfirm = panel.get('.central-rules-confirm');
        expect(deviceConfirm.text()).toBe('Confirm as device rule for Laptop');
        expect(deviceConfirm.attributes('data-confirm-scope')).toBe('DEVICE');
        expect(mock.count('POST', '/api/adminconsole/centraldomainrules')).toBe(0);

        // Switch scope to USER: preview shows user-list scope and confirm label names the user.
        await scopeRadios.find((radio) => (radio.element as HTMLInputElement).value === 'USER')!.setValue(true);
        await nextTick();
        expect(wrapper!.find('#central-rule-user').exists()).toBe(true);
        await wrapper!.get('.central-rules-preview').trigger('click');
        await settleSettings();
        expect(state.previewBodies).toHaveLength(2);
        expect(state.previewBodies[1]).toMatchObject({
            domain: 'blocked.example', action: 'ALLOW', includeSubdomains: false,
            scope: 'USER', deviceId: '1', userId: 1, confirmConflict: false
        });
        panel = wrapper!.get('.central-rules-preview-panel');
        expect(panel.get('.central-rules-preview-scope').text()).toContain('All devices of the selected user (user list) – Alice');
        expect(panel.text()).toContain('Laptop');
        expect(panel.text()).toContain('Phone');
        const userConfirm = panel.get('.central-rules-confirm');
        expect(userConfirm.text()).toBe('Confirm as user rule for Alice');
        expect(userConfirm.attributes('data-confirm-scope')).toBe('USER');
        expect(mock.count('POST', '/api/adminconsole/centraldomainrules')).toBe(0);

        // Explicit confirmation repeats the scope and sets confirmConflict from preview.requiresConfirmation.
        await userConfirm.trigger('click');
        await settleSettings();
        expect(state.applyBodies).toHaveLength(1);
        expect(state.applyBodies[0]).toMatchObject({
            domain: 'blocked.example', action: 'ALLOW', includeSubdomains: false,
            scope: 'USER', deviceId: '1', userId: 1, confirmConflict: true
        });
        expect(wrapper!.find('.central-rules-preview-panel').exists()).toBe(false);
        expect(wrapper!.get('.central-rules-notice').text()).toContain('Central rule for blocked.example was saved.');
        expect(wrapper!.find('.central-rules-prefill-note').exists()).toBe(false);
    });

    it('suggests BLOCK for an allowed decision and never applies without preview', async () => {
        const { mock, state } = await start();
        const pf = wrapper!.get('.settings-personal-firewall');
        await pf.get('table.pf-decisions-table tbody tr[data-decision-target="allowed.example"] [data-action="handoff"]').trigger('click');
        await settleSettings();

        expect(window.location.hash).toBe('#!/devices/details?deviceId=1&tab=rules&domain=allowed.example&action=BLOCK&includeSubdomains=false&source=decisions');
        expect((wrapper!.get('#central-rule-domain').element as HTMLInputElement).value).toBe('allowed.example');
        const radios = wrapper!.findAll('.settings-central-rules input[type="radio"]');
        expect((radios.find((radio) => (radio.element as HTMLInputElement).value === 'BLOCK')!.element as HTMLInputElement).checked).toBe(true);
        expect(wrapper!.get('.central-rules-prefill-note').text()).toContain('Prefilled from a Personal Firewall decision');
        expect(wrapper!.find('.central-rules-preview-panel').exists()).toBe(false);
        expect(state.previewBodies).toHaveLength(0);
        expect(state.applyBodies).toHaveLength(0);
        expect(mock.count('POST', '/api/adminconsole/centraldomainrules')).toBe(0);

        // Changing action back to ALLOW is still possible before preview.
        await radios.find((radio) => (radio.element as HTMLInputElement).value === 'ALLOW')!.setValue(true);
        await nextTick();
        await wrapper!.get('.central-rules-preview').trigger('click');
        await settleSettings();
        expect(state.previewBodies[0]).toMatchObject({ domain: 'allowed.example', action: 'ALLOW', scope: 'DEVICE', deviceId: '1' });
        expect(state.applyBodies).toHaveLength(0);
    });

    it('keeps the decision prefill source when the handoff URL is reloaded without the in-memory prefill param', async () => {
        const { state } = await start('#!/devices/details?deviceId=1&tab=rules&domain=blocked.example&action=ALLOW&includeSubdomains=false&source=decisions');

        expect(wrapper!.find('.settings-device-details').exists()).toBe(true);
        expect(wrapper!.find('.settings-tab.is-active').text()).toBe('Central rules');
        expect((wrapper!.get('#central-rule-domain').element as HTMLInputElement).value).toBe('blocked.example');
        const radios = wrapper!.findAll('.settings-central-rules input[type="radio"]');
        expect((radios.find((radio) => (radio.element as HTMLInputElement).value === 'ALLOW')!.element as HTMLInputElement).checked).toBe(true);
        expect((radios.find((radio) => (radio.element as HTMLInputElement).value === 'BLOCK')!.element as HTMLInputElement).checked).toBe(false);
        expect((wrapper!.get('#central-rule-subdomains').element as HTMLInputElement).checked).toBe(false);
        const note = wrapper!.get('.central-rules-prefill-note').text();
        expect(note).toContain('Prefilled from a Personal Firewall decision');
        expect(note).not.toContain('HTTPS failure page');
        expect(wrapper!.find('.central-rules-preview-panel').exists()).toBe(false);
        expect(state.previewBodies).toHaveLength(0);
        expect(state.applyBodies).toHaveLength(0);
    });

    it('keeps the handoff query and decision source through a full reload with splash enabled', async () => {
        const hash = '#!/devices/details?deviceId=1&tab=rules&domain=blocked.example&action=ALLOW&includeSubdomains=false&source=decisions';
        const { mock, state } = await start(hash, { splash: true });
        expect(wrapper!.find('.settings-wizard-panel').exists()).toBe(true);
        expect(window.location.hash).toBe(hash);

        await findButton(wrapper!, 'OK').trigger('click');
        await settleSettings();
        expect(window.location.hash).toBe(hash);
        expect(wrapper!.find('.settings-device-details').exists()).toBe(true);
        expect(wrapper!.find('.settings-tab.is-active').text()).toBe('Central rules');
        expect((wrapper!.get('#central-rule-domain').element as HTMLInputElement).value).toBe('blocked.example');
        const radios = wrapper!.findAll('.settings-central-rules input[type="radio"]');
        expect((radios.find((radio) => (radio.element as HTMLInputElement).value === 'ALLOW')!.element as HTMLInputElement).checked).toBe(true);
        expect((wrapper!.get('#central-rule-subdomains').element as HTMLInputElement).checked).toBe(false);
        const note = wrapper!.get('.central-rules-prefill-note').text();
        expect(note).toContain('Prefilled from a Personal Firewall decision');
        expect(note).not.toContain('HTTPS failure page');
        expect(wrapper!.find('.central-rules-preview-panel').exists()).toBe(false);
        expect(state.previewBodies).toHaveLength(0);
        expect(state.applyBodies).toHaveLength(0);
        expect(mock.count('POST', '/api/adminconsole/centraldomainrules')).toBe(0);
    });

    it('invalidates preview and confirm state when form fields change after preview', async () => {
        const { mock, state } = await start('#!/devices/details?deviceId=1&tab=rules&domain=blocked.example&action=ALLOW&includeSubdomains=false&source=decisions');
        const preview = async () => {
            await wrapper!.get('.central-rules-preview').trigger('click');
            await settleSettings();
        };
        const assertPreviewGone = () => {
            expect(wrapper!.find('.central-rules-preview-panel').exists()).toBe(false);
            expect(wrapper!.find('.central-rules-confirm').exists()).toBe(false);
        };
        const setRadio = async (value: string) => {
            const radio = wrapper!.findAll('.settings-central-rules input[type="radio"]')
                .find((entry) => (entry.element as HTMLInputElement).value === value)!;
            await radio.setValue(true);
            await nextTick();
        };

        await preview();
        expect(state.previewBodies).toHaveLength(1);
        expect(state.previewBodies[0]).toMatchObject({ domain: 'blocked.example', action: 'ALLOW', scope: 'DEVICE' });
        expect(wrapper!.find('.central-rules-preview-panel').exists()).toBe(true);

        await setRadio('BLOCK');
        assertPreviewGone();
        expect(state.previewBodies).toHaveLength(1);
        await preview();
        expect(state.previewBodies[1]).toMatchObject({ domain: 'blocked.example', action: 'BLOCK' });
        expect(wrapper!.find('.central-rules-preview-panel').exists()).toBe(true);

        await wrapper!.get('#central-rule-subdomains').setValue(true);
        await nextTick();
        assertPreviewGone();
        await preview();
        expect(state.previewBodies[2]).toMatchObject({ includeSubdomains: true });

        await wrapper!.get('#central-rule-domain').setValue('changed.example');
        await nextTick();
        assertPreviewGone();
        await preview();
        expect(state.previewBodies[3]).toMatchObject({ domain: 'changed.example' });

        await setRadio('USER');
        assertPreviewGone();
        expect(wrapper!.find('#central-rule-user').exists()).toBe(true);
        await preview();
        expect(state.previewBodies[4]).toMatchObject({ scope: 'USER', userId: 1 });
        expect(wrapper!.find('.central-rules-preview-panel').exists()).toBe(true);

        await wrapper!.get('#central-rule-user').setValue('2');
        await nextTick();
        assertPreviewGone();
        await preview();
        expect(state.previewBodies[5]).toMatchObject({ scope: 'USER', userId: 2 });

        expect(state.applyBodies).toHaveLength(0);
        expect(mock.count('POST', '/api/adminconsole/centraldomainrules')).toBe(0);
        expect(wrapper!.find('.central-rules-preview-panel').exists()).toBe(true);
    });
});
