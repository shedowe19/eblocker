import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick, reactive } from 'vue';
import { ApiError } from '../shared/api/http';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { settingsContextKey, type SettingsContext } from '../settings/context';
import { AdminApiClient } from '../settings/services/AdminApi';
import {
    DEVELOPER_WIREGUARD_AUTHORIZATION_DEVICES_PATH,
    DEVELOPER_WIREGUARD_BASE_PATH,
    DeveloperService,
    developerErrorKey,
    normalizeWireGuardAuthorizationOverview,
    parseWireGuardAuthorizationCheckValue,
    wireGuardAuthorizationReasonKey,
    wireGuardCheckLabelKey,
    wireGuardErrorKey,
    WIREGUARD_AUTHORIZATION_REASONS
} from '../settings/services/developer';
import DeveloperWireGuardTab from '../settings/components/developer/DeveloperWireGuardTab.vue';
import { createMockFetch, settle, type MockFetch } from './helpers';

const BASE = DEVELOPER_WIREGUARD_BASE_PATH;
const AUTH_DEVICES = BASE + '/authorization/devices';
const AUTH_USERS = BASE + '/authorization/users';
const ERROR_PREFIX = 'ADMINCONSOLE.DEVELOPER.ERROR.';
const WG_PREFIX = 'ADMINCONSOLE.DEVELOPER.WIREGUARD.';

const DEVICES = [
    { id: 'device:1', name: 'Living Room TV', ipAddresses: ['192.168.1.20'], enabled: true },
    { id: 'device:2', name: 'Laptop', ipAddresses: ['192.168.1.30'], enabled: true },
    { id: 'device:3', name: 'Tablet', ipAddresses: ['192.168.1.40'], enabled: false }
];

const USERS = [
    { id: 10, name: 'Alice', system: false, wireGuardEnabled: false },
    { id: 11, name: 'Bob', system: false, wireGuardEnabled: true },
    { id: 1, name: 'Standard user', system: true, wireGuardEnabled: false }
];

const PEER_AUTHORIZED = {
    id: 1,
    name: 'laptop-alice',
    publicKey: 'peer-key-1',
    allowedIp: '10.13.13.2/32',
    deviceId: 'device:1',
    allowLanAccess: false,
    tunnelMode: 'FULL_TUNNEL',
    customAllowedIps: [],
    resolvedAllowedIps: ['0.0.0.0/0'],
    authorized: true,
    authorizationReason: 'ALLOWED',
    assignedUserId: 10
};
const PEER_DENIED = {
    id: 2,
    name: 'tablet-bob',
    publicKey: 'peer-key-2',
    allowedIp: '10.13.13.3/32',
    deviceId: 'device:2',
    allowLanAccess: false,
    tunnelMode: 'FULL_TUNNEL',
    customAllowedIps: [],
    resolvedAllowedIps: ['0.0.0.0/0'],
    authorized: false,
    authorizationReason: 'DEVICE_DISABLED',
    assignedUserId: 1
};
const PEER_UNBOUND = {
    id: 3,
    name: 'admin-peer',
    publicKey: 'peer-key-3',
    allowedIp: '10.13.13.4/32',
    deviceId: null,
    allowLanAccess: false,
    tunnelMode: 'FULL_TUNNEL',
    customAllowedIps: [],
    resolvedAllowedIps: ['0.0.0.0/0'],
    authorized: true,
    authorizationReason: 'UNBOUND',
    assignedUserId: null
};

function makeDeviceView(overrides: Record<string, any> = {}): Record<string, any> {
    return {
        deviceId: 'device:1',
        globalEnabled: true,
        deviceEnabled: true,
        deviceWireGuardEnabled: true,
        assignedUserId: 10,
        userPermissionRequired: true,
        userEnabled: false,
        allowed: true,
        reason: 'ALLOWED',
        ...overrides
    };
}

function makeOverview(overrides: Record<string, any> = {}): Record<string, any> {
    return {
        globalEnabled: true,
        devices: [
            makeDeviceView(),
            makeDeviceView({
                deviceId: 'device:2',
                deviceWireGuardEnabled: false,
                assignedUserId: 1,
                userPermissionRequired: false,
                userEnabled: null,
                allowed: false,
                reason: 'DEVICE_DISABLED'
            }),
            makeDeviceView({
                deviceId: 'device:3',
                deviceEnabled: false,
                deviceWireGuardEnabled: false,
                assignedUserId: 11,
                userPermissionRequired: true,
                userEnabled: true,
                allowed: true,
                reason: 'ALLOWED'
            })
        ],
        ...overrides
    };
}

function makeStatus(overrides: Record<string, any> = {}): Record<string, any> {
    return {
        mode: 'LITE',
        enabled: true,
        serverPublicKey: 'synthetic-server-key',
        peerCount: 3,
        authorizedPeerCount: 2,
        deniedPeerCount: 1,
        lastError: null,
        runtime: {
            iface: 'wg0',
            service: 'active',
            wg: 'up',
            peers: 3,
            error: null,
            moduleAvailable: true,
            toolsAvailable: true,
            peerTelemetry: []
        },
        ipv6: {
            available: false,
            featureEnabled: false,
            globalAddressPresent: false,
            forwardingEnabled: false,
            natAvailable: false,
            prefix: null,
            dnsPushed: false,
            routingApi: false,
            leakWarning: false
        },
        capabilities: { routingApi: false, ipv6Tunnel: false, dnsPush: false, phase: 2 },
        mtu: 1420,
        dnsPushed: false,
        dnsServers: [],
        ...overrides
    };
}

function makeReport(overrides: Record<string, any> = {}): Record<string, any> {
    return {
        targetMode: 'LITE',
        currentMode: 'AUS',
        passed: true,
        blocked: false,
        requiresConfirmation: false,
        warnings: 0,
        error: null,
        checks: [
            {
                id: 'developer_mode',
                status: 'PASS',
                messageKey: 'adminconsole.developer.wireguard.check.developer_mode',
                value: 'active'
            }
        ],
        ...overrides
    };
}

function makeAuthorizationCheck(status: string, value: string): Record<string, any> {
    return {
        id: 'authorization',
        status,
        messageKey: 'adminconsole.developer.wireguard.check.authorization',
        value
    };
}

interface SetupOptions {
    language?: 'en' | 'de';
    active?: boolean;
    mode?: 'AUS' | 'LITE' | 'FULL';
    status?: Record<string, any>;
    peers?: Record<string, any>[];
    devices?: Record<string, any>[];
    users?: Record<string, any>[];
    overview?: Record<string, any>;
    report?: Record<string, any>;
    developerOverrides?: Record<string, any>;
    deviceOverrides?: Record<string, any>;
    userOverrides?: Record<string, any>;
    confirm?: (options?: Record<string, any>) => Promise<true>;
}

const wrappers: VueWrapper[] = [];

function deferred<T>() {
    let resolve!: (value: T) => void;
    let reject!: (reason?: unknown) => void;
    const promise = new Promise<T>((res, rej) => {
        resolve = res;
        reject = rej;
    });
    return { promise, resolve, reject };
}

function setup(options: SetupOptions = {}) {
    const state = reactive({ active: options.active !== false });
    const mode = options.mode || 'LITE';
    const peersState = (options.peers || [PEER_AUTHORIZED, PEER_DENIED, PEER_UNBOUND]).map((peer) => ({ ...peer }));
    const usersState = options.users ? options.users.map((user) => ({ ...user })) : USERS.map((user) => ({ ...user }));
    const overviewState = options.overview ? JSON.parse(JSON.stringify(options.overview)) : makeOverview();
    let statusState: Record<string, any> = options.status
        ? { ...options.status }
        : makeStatus({
            mode,
            enabled: mode !== 'AUS',
            peerCount: peersState.length,
            authorizedPeerCount: peersState.filter((peer) => peer.authorized !== false).length,
            deniedPeerCount: peersState.filter((peer) => peer.authorized === false).length
        });
    let reportState: Record<string, any> = options.report || makeReport({ targetMode: mode === 'FULL' ? 'FULL' : 'LITE', currentMode: mode });

    const developer: Record<string, any> = {
        state,
        isActive: () => state.active === true,
        getWireGuardStatus: vi.fn(async () => ({ data: { ...statusState } })),
        setWireGuardMode: vi.fn(async (target: string) => {
            statusState = makeStatus({
                mode: target,
                enabled: target !== 'AUS',
                peerCount: peersState.length,
                authorizedPeerCount: peersState.filter((peer) => peer.authorized !== false).length,
                deniedPeerCount: peersState.filter((peer) => peer.authorized === false).length
            });
            return { data: { ...statusState } };
        }),
        getWireGuardPreflight: vi.fn(async (targetMode: string) => ({ data: { ...reportState, targetMode } })),
        getWireGuardEndpoint: vi.fn(async () => ({ data: { type: 'FIXED_IP', host: 'vpn.example.com' } })),
        setWireGuardEndpoint: vi.fn(async (config: any) => ({ data: config })),
        getWireGuardPeers: vi.fn(async () => ({ data: peersState.map((peer) => ({ ...peer })) })),
        createWireGuardPeer: vi.fn(async (name: string, deviceId?: string) => {
            const created = {
                ...PEER_UNBOUND,
                id: 100 + peersState.length,
                name,
                deviceId: deviceId || null,
                authorized: true,
                authorizationReason: deviceId ? 'ALLOWED' : 'UNBOUND',
                assignedUserId: deviceId ? 10 : null
            };
            peersState.push(created);
            return { data: { ...created } };
        }),
        deleteWireGuardPeer: vi.fn(async (id: number) => {
            const index = peersState.findIndex((peer) => peer.id === id);
            if (index >= 0) {
                peersState.splice(index, 1);
            }
            return { data: true };
        }),
        setWireGuardPeerLanAccess: vi.fn(async (id: number, allowLanAccess: boolean) => {
            const peer = peersState.find((entry) => entry.id === id) || PEER_UNBOUND;
            peer.allowLanAccess = allowLanAccess;
            return { data: { ...peer, allowLanAccess } };
        }),
        setWireGuardPeerDevice: vi.fn(async (peerId: number, deviceId: string | null) => {
            const peer = peersState.find((entry) => entry.id === peerId);
            if (!peer) {
                throw new ApiError(404, 'Not Found', 'adminconsole.developer.error.wireguardPeerNotFound');
            }
            peer.deviceId = deviceId;
            peer.authorized = deviceId === null ? true : deviceId !== 'device:2';
            peer.authorizationReason = deviceId === null ? 'UNBOUND' : (deviceId === 'device:2' ? 'DEVICE_DISABLED' : 'ALLOWED');
            peer.assignedUserId = deviceId === null ? null : (deviceId === 'device:2' ? 1 : 10);
            return { data: { ...peer } };
        }),
        setWireGuardPeerRouting: vi.fn(async (id: number, tunnelMode: string, customAllowedIps: string[]) => {
            const peer = peersState.find((entry) => entry.id === id) || PEER_UNBOUND;
            peer.tunnelMode = tunnelMode;
            peer.customAllowedIps = customAllowedIps.slice();
            peer.resolvedAllowedIps = tunnelMode === 'CUSTOM'
                ? customAllowedIps.slice()
                : tunnelMode === 'LAN_ONLY'
                    ? ['192.168.0.0/16', '172.16.0.0/12', '10.0.0.0/8', '169.254.0.0/16', 'fc00::/7', 'fe80::/10']
                    : ['0.0.0.0/0', '::/0'];
            return { data: { ...peer } };
        }),
        getWireGuardClientConfig: vi.fn(async (peerId: number) => ({ data: { peerId, configuration: 'synthetic-config' } })),
        getWireGuardPeerQrCode: vi.fn(async () => new Blob(['qr'], { type: 'image/png' })),
        getWireGuardAuthorization: vi.fn(async () => ({ data: JSON.parse(JSON.stringify(overviewState)) })),
        setWireGuardDeviceAuthorization: vi.fn(async (deviceId: string, enabled: boolean) => {
            const view = overviewState.devices.find((entry: any) => entry.deviceId === deviceId);
            if (!view) {
                throw new ApiError(404, 'Not Found', 'adminconsole.developer.error.wireguardDeviceNotFound');
            }
            view.deviceWireGuardEnabled = enabled;
            const deviceAllowed = enabled || (view.userPermissionRequired === true && view.userEnabled === true);
            view.allowed = overviewState.globalEnabled === true && deviceAllowed;
            view.reason = overviewState.globalEnabled !== true
                ? 'GLOBAL_DISABLED'
                : (deviceAllowed ? (view.userPermissionRequired ? 'ALLOWED' : 'ALLOWED_NO_ASSIGNED_USER') : 'DEVICE_DISABLED');
            return { data: { ...view } };
        }),
        setWireGuardUserAuthorization: vi.fn(async (userId: number, enabled: boolean) => {
            const user = usersState.find((entry) => entry.id === userId);
            if (!user) {
                throw new ApiError(400, 'Bad Request', 'adminconsole.developer.error.wireguardUserNotFound');
            }
            if (user.system === true) {
                throw new ApiError(400, 'Bad Request', 'adminconsole.developer.error.wireguardUserSystemNotAllowed');
            }
            user.wireGuardEnabled = enabled;
            overviewState.devices.forEach((entry: any) => {
                if (entry.assignedUserId === userId) {
                    entry.userEnabled = enabled;
                    const deviceAllowed = entry.deviceWireGuardEnabled === true || enabled;
                    entry.allowed = overviewState.globalEnabled === true && deviceAllowed;
                    entry.reason = overviewState.globalEnabled !== true
                        ? 'GLOBAL_DISABLED'
                        : (deviceAllowed ? 'ALLOWED' : 'DEVICE_DISABLED');
                }
            });
            return { data: enabled };
        }),
        resetWireGuard: vi.fn(async () => {
            peersState.length = 0;
            statusState = makeStatus({ mode: 'AUS', enabled: false, peerCount: 0, authorizedPeerCount: 0, deniedPeerCount: 0 });
            overviewState.globalEnabled = false;
            overviewState.devices.forEach((entry: any) => {
                entry.globalEnabled = false;
                entry.allowed = false;
                entry.reason = 'GLOBAL_DISABLED';
            });
            return { data: { ...statusState } };
        }),
        clearError: vi.fn(),
        ...(options.developerOverrides || {})
    };

    const device = {
        getAll: vi.fn(async () => ({ data: (options.devices || DEVICES).map((entry) => ({ ...entry })) })),
        ...(options.deviceOverrides || {})
    };
    const userService = {
        getAll: vi.fn(async () => ({ data: usersState.map((entry) => ({ ...entry })) })),
        ...(options.userOverrides || {})
    };

    const i18n = createI18n(settingsMessages, options.language || 'en');
    const notifications = { info: vi.fn(), warning: vi.fn(), error: vi.fn() };
    const confirm = vi.fn(options.confirm || (async () => true as const));
    const fileDownload = { triggerDownload: vi.fn(() => true), download: vi.fn() };
    const logger = { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
    const ctx = {
        i18n,
        notifications,
        dialogService: { confirm },
        fileDownload,
        device,
        users: userService,
        logger,
        developer
    } as unknown as SettingsContext;

    const wrapper = mount(DeveloperWireGuardTab, {
        attachTo: document.body,
        global: { provide: { [settingsContextKey]: ctx } }
    });
    wrappers.push(wrapper);
    return {
        wrapper, developer, device, users: userService, state, i18n, notifications, confirm, logger, ctx,
        peersState, usersState, overviewState, setStatus: (next: Record<string, any>) => { statusState = next; }
    };
}

async function flush(): Promise<void> {
    await settle(160);
    await nextTick();
    await settle(80);
    await nextTick();
}

function buttonByText(wrapper: { findAll(selector: string): any[] }, text: string) {
    const button = wrapper.findAll('button').find((candidate) => candidate.text().trim() === text);
    if (!button) {
        throw new Error('Button not found: ' + text);
    }
    return button;
}

beforeEach(() => {
    document.body.innerHTML = '';
});

afterEach(() => {
    wrappers.splice(0).forEach((wrapper) => {
        try {
            wrapper.unmount();
        } catch (error) {
            // already unmounted
        }
    });
    vi.useRealTimers();
    vi.restoreAllMocks();
    document.body.innerHTML = '';
});

describe('DeveloperService WireGuard authorization API', () => {
    function makeService(mock: MockFetch) {
        const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
        const logger = { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
        return { service: new DeveloperService(api, logger), logger };
    }

    it('normalizes authorization overviews, reasons and preflight authorization details', () => {
        const overview = normalizeWireGuardAuthorizationOverview({
            globalEnabled: true,
            devices: [
                {
                    deviceId: ' device:1 ',
                    globalEnabled: true,
                    deviceEnabled: true,
                    deviceWireGuardEnabled: true,
                    assignedUserId: 10,
                    userPermissionRequired: true,
                    userEnabled: false,
                    allowed: true,
                    reason: 'allowed'
                },
                { deviceId: '', allowed: true },
                null,
                { deviceId: 'device:2', reason: null, assignedUserId: 'x', allowed: 'yes' }
            ]
        });
        expect(overview.globalEnabled).toBe(true);
        expect(overview.devices).toHaveLength(2);
        expect(overview.devices[0]).toEqual({
            deviceId: 'device:1',
            globalEnabled: true,
            deviceEnabled: true,
            deviceWireGuardEnabled: true,
            assignedUserId: 10,
            userPermissionRequired: true,
            userEnabled: false,
            allowed: true,
            reason: 'ALLOWED'
        });
        expect(overview.devices[1]).toEqual({
            deviceId: 'device:2',
            globalEnabled: false,
            deviceEnabled: false,
            deviceWireGuardEnabled: false,
            assignedUserId: null,
            userPermissionRequired: false,
            userEnabled: null,
            allowed: false,
            reason: ''
        });
        expect(normalizeWireGuardAuthorizationOverview(null)).toEqual({ globalEnabled: false, devices: [] });
        expect(normalizeWireGuardAuthorizationOverview({ devices: 'bad' })).toEqual({ globalEnabled: false, devices: [] });

        WIREGUARD_AUTHORIZATION_REASONS.forEach((reason) => {
            expect(wireGuardAuthorizationReasonKey(reason)).toBe(WG_PREFIX + 'AUTHORIZATION.REASON.' + reason);
        });
        expect(wireGuardAuthorizationReasonKey('allowed')).toBe(WG_PREFIX + 'AUTHORIZATION.REASON.ALLOWED');
        expect(wireGuardAuthorizationReasonKey('bogus')).toBe(WG_PREFIX + 'AUTHORIZATION.REASON.UNKNOWN');
        expect(wireGuardAuthorizationReasonKey(undefined)).toBe(WG_PREFIX + 'AUTHORIZATION.REASON.UNKNOWN');

        expect(parseWireGuardAuthorizationCheckValue('allowed=1,unbound=2,denied=3')).toEqual({ allowed: 1, unbound: 2, denied: 3 });
        expect(parseWireGuardAuthorizationCheckValue('allowed=0, unbound=0, denied=0')).toEqual({ allowed: 0, unbound: 0, denied: 0 });
        expect(parseWireGuardAuthorizationCheckValue('weird')).toBeNull();
        expect(parseWireGuardAuthorizationCheckValue(undefined)).toBeNull();

        expect(wireGuardCheckLabelKey({ id: 'authorization', status: 'WARN' })).toBe(WG_PREFIX + 'CHECK.AUTHORIZATION');
        expect(wireGuardCheckLabelKey({
            id: 'authorization',
            status: 'WARN',
            messageKey: 'adminconsole.developer.wireguard.check.authorization'
        })).toBe(WG_PREFIX + 'CHECK.AUTHORIZATION');
    });

    it('calls device/user authorization, peer binding and peer create endpoints with expected method, path and body', async () => {
        const overview = makeOverview();
        const mock = createMockFetch({
            ['GET ' + AUTH_DEVICES]: { body: overview },
            ['PUT ' + AUTH_DEVICES + '/' + encodeURIComponent('device:1')]: (request: any) => {
                expect(request.body).toBe(true);
                return { body: makeDeviceView({ deviceWireGuardEnabled: true }) };
            },
            ['PUT ' + AUTH_DEVICES + '/' + encodeURIComponent('device:2')]: (request: any) => {
                expect(request.body).toBe(false);
                return { body: makeDeviceView({ deviceId: 'device:2', deviceWireGuardEnabled: false, allowed: false, reason: 'DEVICE_DISABLED' }) };
            },
            ['PUT ' + AUTH_USERS + '/10']: (request: any) => {
                expect(request.body).toBe(true);
                return { body: true };
            },
            ['PUT ' + AUTH_USERS + '/11']: (request: any) => {
                expect(request.body).toBe(false);
                return { body: false };
            },
            ['PUT ' + BASE + '/peers/7/device']: (request: any) => {
                const deviceId = request.body.deviceId;
                return { body: { ...PEER_UNBOUND, id: 7, deviceId, authorized: deviceId !== null, authorizationReason: deviceId ? 'ALLOWED' : 'UNBOUND' } };
            },
            ['POST ' + BASE + '/peers']: (request: any) => ({ status: 201, body: { ...PEER_UNBOUND, id: 8, name: request.body.name, deviceId: request.body.deviceId || null } })
        });
        const { service } = makeService(mock);

        const loaded = await service.getWireGuardAuthorization();
        expect(loaded.data.globalEnabled).toBe(true);
        expect(loaded.data.devices).toHaveLength(3);
        expect(mock.find('GET', AUTH_DEVICES)).toHaveLength(1);
        expect(mock.find('GET', AUTH_DEVICES)[0].headers.get('Authorization')).toBe('Bearer admin-jwt');

        const enabled = await service.setWireGuardDeviceAuthorization('device:1', true);
        expect(enabled.data.deviceId).toBe('device:1');
        expect(enabled.data.deviceWireGuardEnabled).toBe(true);
        expect(mock.count('PUT', AUTH_DEVICES + '/' + encodeURIComponent('device:1'))).toBe(1);

        const disabled = await service.setWireGuardDeviceAuthorization('device:2', false);
        expect(disabled.data.allowed).toBe(false);
        expect(disabled.data.reason).toBe('DEVICE_DISABLED');

        const userOn = await service.setWireGuardUserAuthorization(10, true);
        expect(userOn.data).toBe(true);
        const userOff = await service.setWireGuardUserAuthorization(11, false);
        expect(userOff.data).toBe(false);
        expect(mock.find('PUT', AUTH_USERS + '/10')[0].body).toBe(true);
        expect(mock.find('PUT', AUTH_USERS + '/11')[0].body).toBe(false);

        const bound = await service.setWireGuardPeerDevice(7, ' device:2 ');
        expect(bound.data.deviceId).toBe('device:2');
        expect(mock.find('PUT', BASE + '/peers/7/device')[0].body).toEqual({ deviceId: 'device:2' });
        const unbound = await service.setWireGuardPeerDevice(7, null);
        expect(unbound.data.deviceId).toBeNull();
        expect(mock.find('PUT', BASE + '/peers/7/device')[1].body).toEqual({ deviceId: null });
        const blankUnbind = await service.setWireGuardPeerDevice(7, '   ');
        expect(mock.find('PUT', BASE + '/peers/7/device')[2].body).toEqual({ deviceId: null });

        await service.createWireGuardPeer('bound-peer', 'device:1');
        await service.createWireGuardPeer('unbound-peer');
        await service.createWireGuardPeer('blank-peer', '  ');
        const creates = mock.find('POST', BASE + '/peers');
        expect(creates[0].body).toEqual({ name: 'bound-peer', deviceId: 'device:1' });
        expect(creates[1].body).toEqual({ name: 'unbound-peer' });
        expect(creates[2].body).toEqual({ name: 'blank-peer' });
    });

    it('maps authorization and binding backend errors and rejects invalid input without network calls', async () => {
        const cases: Array<[string, string]> = [
            ['adminconsole.developer.error.wireguardInvalidDevice', ERROR_PREFIX + 'WIREGUARD_INVALID_DEVICE'],
            ['adminconsole.developer.error.wireguardDeviceNotFound', ERROR_PREFIX + 'WIREGUARD_DEVICE_NOT_FOUND'],
            ['adminconsole.developer.error.wireguardInvalidAuthorization', ERROR_PREFIX + 'WIREGUARD_INVALID_AUTHORIZATION'],
            ['adminconsole.developer.error.wireguardUserNotFound', ERROR_PREFIX + 'WIREGUARD_USER_NOT_FOUND'],
            ['adminconsole.developer.error.wireguardUserSystemNotAllowed', ERROR_PREFIX + 'WIREGUARD_USER_SYSTEM_NOT_ALLOWED'],
            ['adminconsole.developer.error.wireguardAuthorizationFailed', ERROR_PREFIX + 'WIREGUARD_AUTHORIZATION_FAILED']
        ];
        cases.forEach(([backendKey, expected]) => {
            expect(developerErrorKey(new ApiError(400, 'Bad Request', backendKey))).toBe(expected);
            expect(wireGuardErrorKey(new ApiError(400, 'Bad Request', backendKey))).toBe(expected);
        });
        expect(wireGuardErrorKey(new ApiError(0, 'timeout', undefined))).toBe(WG_PREFIX + 'ERROR.OFFLINE');
        expect(wireGuardErrorKey(new ApiError(503, 'Unavailable', undefined))).toBe(WG_PREFIX + 'ERROR.OFFLINE');
        // The service throws mapped WireGuard keys as strings; keep them intact on re-mapping.
        expect(wireGuardErrorKey(WG_PREFIX + 'ERROR.OFFLINE')).toBe(WG_PREFIX + 'ERROR.OFFLINE');
        expect(wireGuardErrorKey(' ' + ERROR_PREFIX + 'WIREGUARD_INVALID_DEVICE ')).toBe(ERROR_PREFIX + 'WIREGUARD_INVALID_DEVICE');

        const mock = createMockFetch({
            ['PUT ' + AUTH_DEVICES + '/' + encodeURIComponent('device:1')]: () => ({
                status: 409,
                body: 'adminconsole.developer.error.wireguardAuthorizationFailed'
            }),
            ['PUT ' + AUTH_USERS + '/1']: () => ({
                status: 400,
                body: 'adminconsole.developer.error.wireguardUserSystemNotAllowed'
            })
        });
        const { service } = makeService(mock);
        await expect(service.setWireGuardDeviceAuthorization('device:1', true))
            .rejects.toBe(ERROR_PREFIX + 'WIREGUARD_AUTHORIZATION_FAILED');
        await expect(service.setWireGuardUserAuthorization(1, true))
            .rejects.toBe(ERROR_PREFIX + 'WIREGUARD_USER_SYSTEM_NOT_ALLOWED');

        const before = mock.requests.length;
        await expect(service.setWireGuardDeviceAuthorization('  ', true)).rejects.toBe(ERROR_PREFIX + 'WIREGUARD_INVALID_DEVICE');
        await expect(service.setWireGuardUserAuthorization(-1, true)).rejects.toBe(ERROR_PREFIX + 'WIREGUARD_INVALID_AUTHORIZATION');
        await expect(service.setWireGuardUserAuthorization(1.5, true)).rejects.toBe(ERROR_PREFIX + 'WIREGUARD_INVALID_AUTHORIZATION');
        await expect(service.setWireGuardPeerDevice(0, 'device:1')).rejects.toBe(ERROR_PREFIX + 'INVALID_REQUEST');
        await expect(service.setWireGuardPeerDevice(1, 123 as unknown as string)).rejects.toBe(ERROR_PREFIX + 'WIREGUARD_INVALID_DEVICE');
        await expect(service.createWireGuardPeer('bad\u0007name', 'device:1')).rejects.toBe(ERROR_PREFIX + 'WIREGUARD_INVALID_PEER_NAME');
        expect(mock.requests.length).toBe(before);
    });
});

describe('DeveloperWireGuardServerTab peer device binding and authorization display', () => {
    it('shows bound device, assigned user, authorization reason and denied explanation in the peer table', async () => {
        const h = setup({ mode: 'LITE' });
        await flush();

        const status = h.wrapper.get('.settings-wireguard-status');
        expect(status.get('[data-testid="wireguard-authorized-peer-count"]').text()).toBe('2');
        expect(status.get('[data-testid="wireguard-denied-peer-count"]').text()).toBe('1');
        expect(status.get('[data-testid="wireguard-denied-peers-warning"]').text())
            .toContain('1 bound peer(s) are denied by device/user authorization');

        const peers = h.wrapper.get('.settings-wireguard-peers');
        const headers = peers.findAll('thead th').map((header) => header.text());
        expect(headers).toEqual([
            'Name', 'IPv4 address', 'Public key', 'Latest handshake', 'RX / TX',
            'Bound device', 'Authorization', 'LAN access', 'Actions'
        ]);
        const rows = peers.findAll('tbody tr');
        expect(rows).toHaveLength(3);

        expect(rows[0].attributes('data-authorized')).toBe('true');
        expect(rows[0].attributes('data-authorization-reason')).toBe('ALLOWED');
        const deviceCell = rows[0].get('[data-testid="wireguard-peer-device-cell-1"]');
        expect(deviceCell.text()).toContain('Living Room TV');
        expect(deviceCell.text()).toContain('device:1');
        const authCell = rows[0].get('[data-testid="wireguard-peer-auth-cell-1"]');
        expect(authCell.text()).toContain('Authorized');
        expect(authCell.text()).toContain('✓');
        expect(authCell.text()).toContain('Device or assigned user is authorized');
        expect(authCell.text()).toContain('Assigned user: Alice (#10)');
        expect(authCell.text()).not.toContain('Denied:');

        expect(rows[1].classes()).toContain('is-denied');
        expect(rows[1].attributes('data-authorized')).toBe('false');
        const deniedCell = rows[1].get('[data-testid="wireguard-peer-auth-cell-2"]');
        expect(deniedCell.text()).toContain('Denied');
        expect(deniedCell.text()).toContain('✕');
        expect(deniedCell.text()).toContain('Device grant is off');
        expect(deniedCell.text()).toContain('Assigned user: Standard user (#1) · System user');
        expect(deniedCell.text()).toContain('Denied: this peer is bound to a device without a valid WireGuard grant');
        expect(rows[1].get('[data-testid="wireguard-peer-device-cell-2"]').text()).toContain('Laptop');

        expect(rows[2].attributes('data-authorized')).toBe('true');
        expect(rows[2].attributes('data-authorization-reason')).toBe('UNBOUND');
        expect(rows[2].get('[data-testid="wireguard-peer-device-cell-3"]').text()).toContain('Not bound (admin peer)');
        const unboundAuth = rows[2].get('[data-testid="wireguard-peer-auth-cell-3"]');
        expect(unboundAuth.text()).toContain('Authorized');
        expect(unboundAuth.text()).toContain('Peer is not bound to a device (admin peer) and remains eligible.');
        expect(unboundAuth.text()).not.toContain('Assigned user:');

        // Binding action is disabled until the selection differs from the server state.
        expect(rows[0].get('[data-testid="wireguard-peer-bind-1"]').attributes('disabled')).toBeDefined();
    });

    it('creates a peer bound to a selected device, disables devices bound to other peers and resets the selection', async () => {
        const h = setup({ mode: 'LITE', peers: [PEER_AUTHORIZED], devices: DEVICES });
        await flush();
        const peers = h.wrapper.get('.settings-wireguard-peers');
        const select = peers.get('select[name="wireguardPeerCreateDevice"]');
        expect(select.text()).toContain('No device (unbound admin peer)');
        expect(select.text()).toContain('Living Room TV (device:1) (bound to laptop-alice)');
        expect(select.findAll('option').find((option) => option.attributes('value') === 'device:1')?.attributes('disabled')).toBeDefined();
        expect(select.findAll('option').find((option) => option.attributes('value') === 'device:2')?.attributes('disabled')).toBeUndefined();

        await peers.get('input[name="wireguardPeerName"]').setValue('phone-carol');
        await select.setValue('device:2');
        await peers.get('form').trigger('submit');
        await flush();
        expect(h.developer.createWireGuardPeer).toHaveBeenCalledTimes(1);
        expect(h.developer.createWireGuardPeer).toHaveBeenCalledWith('phone-carol', 'device:2');
        expect((peers.get('select[name="wireguardPeerCreateDevice"]').element as HTMLSelectElement).value).toBe('');
        expect((peers.get('input[name="wireguardPeerName"]').element as HTMLInputElement).value).toBe('');
        expect(peers.get('[role="status"]').text()).toContain('Peer "phone-carol" created with address 10.13.13.4/32.');

        // Unbound create keeps the single-argument call (existing contract).
        await peers.get('input[name="wireguardPeerName"]').setValue('admin-two');
        await peers.get('form').trigger('submit');
        await flush();
        expect(h.developer.createWireGuardPeer).toHaveBeenLastCalledWith('admin-two');

        // Backend maps device validation on create to wireguardInvalidPeerName; UI attributes it to the device.
        h.developer.createWireGuardPeer.mockRejectedValueOnce(
            new ApiError(400, 'Bad Request', 'adminconsole.developer.error.wireguardInvalidPeerName')
        );
        await peers.get('select[name="wireguardPeerCreateDevice"]').setValue('device:2');
        await peers.get('input[name="wireguardPeerName"]').setValue('phone-dave');
        await peers.get('form').trigger('submit');
        await flush();
        expect(peers.get('.settings-wireguard-alert[role="alert"]').text())
            .toContain('Invalid WireGuard device assignment.');
        expect(h.notifications.error).toHaveBeenCalledWith(ERROR_PREFIX + 'WIREGUARD_INVALID_DEVICE');
    });

    it('shows a devices load error with retry and falls back to unbound peer creation until retry succeeds', async () => {
        const deviceGetAll = vi.fn()
            .mockRejectedValueOnce(new ApiError(0, 'timeout', undefined))
            .mockResolvedValueOnce({ data: DEVICES });
        const h = setup({
            mode: 'LITE',
            peers: [],
            deviceOverrides: { getAll: deviceGetAll }
        });
        await flush();
        const peers = h.wrapper.get('.settings-wireguard-peers');
        const alert = peers.get('[data-testid="wireguard-peers-devices-alert"]');
        expect(alert.text()).toContain('Devices could not be loaded for peer binding.');
        expect(alert.text()).toContain('The request failed. The eBlocker may be unreachable or the request timed out.');
        const select = peers.get('select[name="wireguardPeerCreateDevice"]');
        expect(select.findAll('option')).toHaveLength(1);

        await peers.get('[data-testid="wireguard-peers-devices-retry"]').trigger('click');
        await flush();
        expect(deviceGetAll).toHaveBeenCalledTimes(2);
        expect(peers.find('[data-testid="wireguard-peers-devices-alert"]').exists()).toBe(false);
        expect(peers.get('select[name="wireguardPeerCreateDevice"]').text()).toContain('Laptop (device:2)');
    });

    it('binds, rebinds and unbinds peers with confirmation and reconciles peers and status from the API', async () => {
        const h = setup({ mode: 'LITE' });
        await flush();
        const peers = () => h.wrapper.get('.settings-wireguard-peers');

        // Bind unbound peer 3 to device:2 (denied device) -> confirm -> reconcile from API.
        const select3 = () => peers().get('select[name="wireguardPeerDevice-3"]');
        expect(select3().findAll('option').find((option) => option.attributes('value') === 'device:1')?.attributes('disabled')).toBeDefined();
        const bindButton = () => peers().get('[data-testid="wireguard-peer-bind-3"]');
        expect(bindButton().attributes('disabled')).toBeDefined();
        await select3().setValue('device:2');
        expect(bindButton().text()).toBe('Bind device');
        expect(bindButton().attributes('disabled')).toBeUndefined();
        await bindButton().trigger('click');
        await flush();
        expect(h.confirm).toHaveBeenLastCalledWith(expect.objectContaining({
            titleKey: WG_PREFIX + 'PEERS.BIND_CONFIRM.TITLE_BIND',
            textKey: WG_PREFIX + 'PEERS.BIND_CONFIRM.TEXT_BIND',
            textParams: { name: 'admin-peer', device: 'Laptop' },
            okKey: WG_PREFIX + 'PEERS.BIND_CONFIRM.OK',
            cancelKey: WG_PREFIX + 'PEERS.BIND_CONFIRM.CANCEL'
        }));
        expect(h.developer.setWireGuardPeerDevice).toHaveBeenCalledWith(3, 'device:2');
        expect(h.peersState.find((peer) => peer.id === 3)?.deviceId).toBe('device:2');
        const row3 = peers().get('tr[data-peer-id="3"]');
        expect(row3.attributes('data-authorized')).toBe('false');
        expect(row3.text()).toContain('Laptop');
        expect(row3.text()).toContain('Denied');
        expect(peers().get('[role="status"]').text()).toContain('Device binding updated for "admin-peer".');
        const peerLoadsAfterBind = h.developer.getWireGuardPeers.mock.calls.length;
        const statusLoadsAfterBind = h.developer.getWireGuardStatus.mock.calls.length;
        expect(peerLoadsAfterBind).toBeGreaterThan(1);
        expect(statusLoadsAfterBind).toBeGreaterThan(1);

        // Rebind peer 1 from device:1 to device:3.
        const select1 = () => peers().get('select[name="wireguardPeerDevice-1"]');
        expect(select1().findAll('option').find((option) => option.attributes('value') === 'device:2')?.attributes('disabled')).toBeDefined();
        await select1().setValue('device:3');
        expect(peers().get('[data-testid="wireguard-peer-bind-1"]').text()).toBe('Change binding');
        await peers().get('[data-testid="wireguard-peer-bind-1"]').trigger('click');
        await flush();
        expect(h.confirm).toHaveBeenLastCalledWith(expect.objectContaining({
            titleKey: WG_PREFIX + 'PEERS.BIND_CONFIRM.TITLE_REBIND',
            textKey: WG_PREFIX + 'PEERS.BIND_CONFIRM.TEXT_REBIND',
            textParams: { name: 'laptop-alice', device: 'Living Room TV', newDevice: 'Tablet' },
            danger: true
        }));
        expect(h.developer.setWireGuardPeerDevice).toHaveBeenLastCalledWith(1, 'device:3');
        expect(peers().get('tr[data-peer-id="1"]').text()).toContain('Tablet');

        // Unbind peer 2.
        const select2 = () => peers().get('select[name="wireguardPeerDevice-2"]');
        await select2().setValue('');
        expect(peers().get('[data-testid="wireguard-peer-bind-2"]').text()).toBe('Unbind');
        await peers().get('[data-testid="wireguard-peer-bind-2"]').trigger('click');
        await flush();
        expect(h.confirm).toHaveBeenLastCalledWith(expect.objectContaining({
            titleKey: WG_PREFIX + 'PEERS.BIND_CONFIRM.TITLE_UNBIND',
            textKey: WG_PREFIX + 'PEERS.BIND_CONFIRM.TEXT_UNBIND',
            textParams: { name: 'tablet-bob', device: 'Laptop' },
            danger: true
        }));
        expect(h.developer.setWireGuardPeerDevice).toHaveBeenLastCalledWith(2, null);
        const row2 = peers().get('tr[data-peer-id="2"]');
        expect(row2.attributes('data-authorized')).toBe('true');
        expect(row2.attributes('data-authorization-reason')).toBe('UNBOUND');
        expect(row2.text()).toContain('Not bound (admin peer)');
        expect((select2().element as HTMLSelectElement).value).toBe('');

        // Cancel confirmation sends no request and keeps the previous server state.
        h.confirm.mockRejectedValueOnce('cancel');
        const callsBefore = h.developer.setWireGuardPeerDevice.mock.calls.length;
        await select1().setValue('device:2');
        await peers().get('[data-testid="wireguard-peer-bind-1"]').trigger('click');
        await flush();
        expect(h.developer.setWireGuardPeerDevice.mock.calls.length).toBe(callsBefore);
        expect(peers().get('tr[data-peer-id="1"]').text()).toContain('Tablet');
    });

    it('maps binding errors, reverts the draft and shows the fail-closed status warning with re-apply path', async () => {
        const h = setup({ mode: 'LITE', peers: [PEER_UNBOUND] });
        await flush();
        const peers = () => h.wrapper.get('.settings-wireguard-peers');
        const select = () => peers().get('select[name="wireguardPeerDevice-3"]');
        const bindButton = () => peers().get('[data-testid="wireguard-peer-bind-3"]');

        h.developer.setWireGuardPeerDevice.mockRejectedValueOnce(
            new ApiError(400, 'Bad Request', 'adminconsole.developer.error.wireguardInvalidDevice')
        );
        await select().setValue('device:2');
        await bindButton().trigger('click');
        await flush();
        expect(peers().get('.settings-wireguard-alert[role="alert"]').text())
            .toContain('Invalid WireGuard device assignment.');
        expect(h.notifications.error).toHaveBeenCalledWith(ERROR_PREFIX + 'WIREGUARD_INVALID_DEVICE');
        expect((select().element as HTMLSelectElement).value).toBe('');
        expect(peers().get('tr[data-peer-id="3"]').text()).toContain('Not bound (admin peer)');

        h.developer.setWireGuardPeerDevice.mockRejectedValueOnce(
            new ApiError(404, 'Not Found', 'adminconsole.developer.error.wireguardDeviceNotFound')
        );
        await select().setValue('device:2');
        await bindButton().trigger('click');
        await flush();
        expect(peers().get('.settings-wireguard-alert[role="alert"]').text())
            .toContain('WireGuard device not found.');

        // Fail-closed reconciliation failure during a peer binding change: backend returns 409 peer update failure
        // and the server transitions to AUS with lastError=authorization_reconcile_failed.
        h.developer.setWireGuardPeerDevice.mockRejectedValueOnce(
            new ApiError(409, 'Conflict', 'adminconsole.developer.error.wireguardPeerUpdateFailed')
        );
        h.developer.getWireGuardStatus.mockResolvedValueOnce({
            data: makeStatus({ mode: 'AUS', enabled: false, lastError: 'authorization_reconcile_failed', authorizedPeerCount: 0, deniedPeerCount: 0 })
        });
        await select().setValue('device:2');
        await bindButton().trigger('click');
        await flush();
        expect(h.notifications.error).toHaveBeenCalledWith(ERROR_PREFIX + 'WIREGUARD_PEER_UPDATE_FAILED');
        const status = h.wrapper.get('.settings-wireguard-status');
        expect(status.attributes('data-mode')).toBe('AUS');
        expect(status.text()).toContain('WireGuard was stopped fail-closed because a device/user authorization or peer-binding change could not be applied');
        expect(status.get('[data-testid="wireguard-failclosed-warning"]').text())
            .toContain('Fail-closed: the WireGuard runtime and its firewall/DNS rules are off');
        expect(status.get('[data-testid="wireguard-failclosed-warning"]').attributes('role')).toBe('alert');
        expect(h.wrapper.find('.settings-wireguard-peers table').exists()).toBe(false);

        // Retry enable path consistent with the server tab: choose Lite, preflight, confirm, apply.
        const preflightCalls = h.developer.getWireGuardPreflight.mock.calls.length;
        await h.wrapper.get('input[name="wireguardMode"][value="LITE"]').setValue();
        await flush();
        await h.wrapper.get('[data-testid="wireguard-apply-mode"]').trigger('click');
        await flush();
        expect(h.developer.getWireGuardPreflight.mock.calls.length).toBe(preflightCalls + 1);
        expect(h.confirm).toHaveBeenCalledWith(expect.objectContaining({
            titleKey: WG_PREFIX + 'MODE.CONFIRM.LITE_TITLE'
        }));
        expect(h.developer.setWireGuardMode).toHaveBeenCalledWith('LITE', true);
        expect(h.wrapper.get('.settings-wireguard-status').attributes('data-mode')).toBe('LITE');
        expect(h.wrapper.find('[data-testid="wireguard-failclosed-warning"]').exists()).toBe(false);
    });
});

describe('DeveloperWireGuardServerTab authorization panel', () => {
    it('renders global state, device/user grants, assigned users and localized reasons', async () => {
        const h = setup({ mode: 'LITE' });
        await flush();
        const panel = h.wrapper.get('.settings-wireguard-authorization');

        expect(panel.get('h4').text()).toBe('Device and user authorization');
        expect(panel.get('[data-testid="wireguard-auth-global-state"]').text()).toBe('On');
        expect(panel.find('[data-testid="wireguard-auth-global-warning"]').exists()).toBe(false);
        expect(panel.get('[data-testid="wireguard-auth-prerequisite"]').text())
            .toContain('The global WireGuard runtime is a prerequisite for every device grant');
        expect(panel.get('[data-testid="wireguard-auth-devices-table"] caption').text())
            .toBe('Device authorizations (3)');
        const deviceRows = panel.get('[data-testid="wireguard-auth-devices-table"]').findAll('tbody tr');
        expect(deviceRows).toHaveLength(3);

        expect(deviceRows[0].attributes('data-device-id')).toBe('device:1');
        expect(deviceRows[0].attributes('data-allowed')).toBe('true');
        expect(deviceRows[0].text()).toContain('Living Room TV');
        expect(deviceRows[0].text()).toContain('Alice (#10)');
        expect(deviceRows[0].text()).toContain('Not granted');
        expect(deviceRows[0].text()).toContain('Allowed');
        expect(deviceRows[0].text()).toContain('Device or assigned user is authorized; global WireGuard runtime is active.');

        expect(deviceRows[1].attributes('data-allowed')).toBe('false');
        expect(deviceRows[1].attributes('data-reason')).toBe('DEVICE_DISABLED');
        expect(deviceRows[1].text()).toContain('Laptop');
        expect(deviceRows[1].text()).toContain('Standard user (#1) · System user');
        expect(deviceRows[1].text()).toContain('Not required');
        expect(deviceRows[1].text()).toContain('Denied');
        expect(deviceRows[1].text()).toContain('Device grant is off and the assigned user has no grant (or is a system user).');
        const toggle1 = panel.get('[data-testid="wireguard-auth-device-toggle-device:2"]');
        expect((toggle1.element as HTMLInputElement).checked).toBe(false);
        expect(toggle1.attributes('aria-label')).toBe('Allow WireGuard for device Laptop');

        expect(deviceRows[2].text()).toContain('Tablet');
        expect(deviceRows[2].text()).toContain('Bob (#11)');
        expect(deviceRows[2].text()).toContain('Granted');
        expect(deviceRows[2].text()).toContain('Allowed');
        expect((panel.get('[data-testid="wireguard-auth-device-toggle-device:1"]').element as HTMLInputElement).checked).toBe(true);

        expect(panel.get('[data-testid="wireguard-auth-users-table"] caption').text()).toBe('User authorizations (3)');
        const userRows = panel.get('[data-testid="wireguard-auth-users-table"]').findAll('tbody tr');
        expect(userRows).toHaveLength(3);
        expect(userRows[0].text()).toContain('Alice (#10)');
        expect(userRows[0].text()).toContain('Real user');
        expect((panel.get('[data-testid="wireguard-auth-user-toggle-10"]').element as HTMLInputElement).checked).toBe(false);
        expect(panel.get('[data-testid="wireguard-auth-user-toggle-10"]').attributes('aria-label'))
            .toBe('Allow WireGuard for user Alice (#10)');
        expect((panel.get('[data-testid="wireguard-auth-user-toggle-11"]').element as HTMLInputElement).checked).toBe(true);

        const systemRow = userRows[2];
        expect(systemRow.attributes('data-system')).toBe('true');
        expect(systemRow.text()).toContain('System user');
        expect(systemRow.text()).toContain('Built-in system users cannot be granted; device grant only.');
        const systemToggle = panel.get('[data-testid="wireguard-auth-user-toggle-1"]');
        expect(systemToggle.attributes('disabled')).toBeDefined();
        expect(systemToggle.attributes('aria-describedby')).toBe('wireguard-auth-system-note-1');
        expect(panel.get('#wireguard-auth-system-note-1').text()).toBe('Built-in system users cannot be granted; device grant only.');
        expect((systemToggle.element as HTMLInputElement).checked).toBe(false);
    });

    it('toggles device and user grants without optimistic state and reconciles from the API', async () => {
        const h = setup({ mode: 'LITE' });
        await flush();
        const panel = () => h.wrapper.get('.settings-wireguard-authorization');
        const initialDeviceLoads = h.developer.getWireGuardAuthorization.mock.calls.length;
        const initialStatusLoads = h.developer.getWireGuardStatus.mock.calls.length;
        const initialPeerLoads = h.developer.getWireGuardPeers.mock.calls.length;
        const initialUserLoads = h.users.getAll.mock.calls.length;

        const pending = deferred<any>();
        h.developer.setWireGuardDeviceAuthorization.mockImplementationOnce(() => pending.promise);
        const deviceToggle = () => panel().get('[data-testid="wireguard-auth-device-toggle-device:2"]');
        await deviceToggle().setValue(true);
        await nextTick();
        // Request is pending: checkbox must stay at confirmed backend state (no optimistic toggle).
        expect(h.developer.setWireGuardDeviceAuthorization).toHaveBeenCalledWith('device:2', true);
        expect((deviceToggle().element as HTMLInputElement).checked).toBe(false);
        expect((deviceToggle().element as HTMLInputElement).disabled).toBe(true);

        // Resolve with the updated view from the API and update the backend overview for the follow-up GET.
        h.overviewState.devices[1].deviceWireGuardEnabled = true;
        h.overviewState.devices[1].allowed = true;
        h.overviewState.devices[1].reason = 'ALLOWED';
        h.peersState[1].authorized = true;
        h.peersState[1].authorizationReason = 'ALLOWED';
        pending.resolve({ data: { ...h.overviewState.devices[1] } });
        await flush();

        expect((deviceToggle().element as HTMLInputElement).checked).toBe(true);
        expect(panel().get('[data-testid="wireguard-auth-device-effective-device:2"]').text()).toContain('Allowed');
        expect(panel().get('[data-testid="wireguard-auth-device-reason-device:2"]').text())
            .toContain('Device or assigned user is authorized');
        expect(panel().get('[role="status"]').text()).toContain('WireGuard grant for device "Laptop" updated.');
        expect(h.notifications.info).toHaveBeenCalledWith(
            WG_PREFIX + 'AUTHORIZATION.SAVED_DEVICE',
            { name: 'Laptop' }
        );
        expect(h.developer.getWireGuardAuthorization.mock.calls.length).toBe(initialDeviceLoads + 1);
        expect(h.developer.getWireGuardStatus.mock.calls.length).toBe(initialStatusLoads + 1);
        expect(h.developer.getWireGuardPeers.mock.calls.length).toBe(initialPeerLoads + 1);
        // Peer table reflects the refreshed authorization state from the API.
        expect(h.wrapper.get('.settings-wireguard-peers tr[data-peer-id="2"]').attributes('data-authorized')).toBe('true');
        // Device toggle does not reload users.
        expect(h.users.getAll.mock.calls.length).toBe(initialUserLoads);

        // User toggle: PUT -> boolean, then refresh users + auth overview + status/peers.
        const userLoadsBefore = h.users.getAll.mock.calls.length;
        const statusLoadsBefore = h.developer.getWireGuardStatus.mock.calls.length;
        const authLoadsBefore = h.developer.getWireGuardAuthorization.mock.calls.length;
        const pendingUser = deferred<any>();
        h.developer.setWireGuardUserAuthorization.mockImplementationOnce(() => pendingUser.promise);
        const userToggle = () => panel().get('[data-testid="wireguard-auth-user-toggle-10"]');
        expect((userToggle().element as HTMLInputElement).checked).toBe(false);
        await userToggle().setValue(true);
        await nextTick();
        // Reverted until the API responds.
        expect((userToggle().element as HTMLInputElement).checked).toBe(false);
        expect((userToggle().element as HTMLInputElement).disabled).toBe(true);
        h.usersState[0].wireGuardEnabled = true;
        h.overviewState.devices[0].userEnabled = true;
        pendingUser.resolve({ data: true });
        await flush();
        expect(h.developer.setWireGuardUserAuthorization).toHaveBeenCalledWith(10, true);
        expect((userToggle().element as HTMLInputElement).checked).toBe(true);
        expect(panel().get('[role="status"]').text()).toContain('WireGuard grant for user "Alice (#10)" updated.');
        expect(h.users.getAll.mock.calls.length).toBe(userLoadsBefore + 1);
        expect(h.users.getAll).toHaveBeenLastCalledWith(true);
        expect(h.developer.getWireGuardAuthorization.mock.calls.length).toBe(authLoadsBefore + 1);
        expect(h.developer.getWireGuardStatus.mock.calls.length).toBe(statusLoadsBefore + 1);
        expect(panel().get('[data-testid="wireguard-auth-device-reason-device:1"]').text())
            .toContain('Device or assigned user is authorized');
    });

    it('handles authorization offline/load errors with retry, action errors with retry and empty states', async () => {
        // Initial authorization load offline -> load alert + retry.
        const h = setup({
            mode: 'LITE',
            developerOverrides: {
                getWireGuardAuthorization: vi.fn()
                    .mockRejectedValueOnce(new ApiError(0, 'timeout', undefined))
                    .mockResolvedValue({ data: makeOverview() })
            }
        });
        await flush();
        const panel = () => h.wrapper.get('.settings-wireguard-authorization');
        const loadAlert = panel().get('[data-testid="wireguard-auth-load-alert"]');
        expect(loadAlert.text()).toContain('The request failed. The eBlocker may be unreachable or the request timed out.');
        expect(panel().find('[data-testid="wireguard-auth-devices-table"]').exists()).toBe(false);
        // Never show a misleading "Off" global runtime state while the overview is unavailable.
        expect(panel().get('[data-testid="wireguard-auth-global-state"]').text()).toBe('—');
        expect(panel().find('[data-testid="wireguard-auth-global-warning"]').exists()).toBe(false);
        expect((panel().get('[data-testid="wireguard-auth-retry-load"]').element as HTMLButtonElement).disabled).toBe(false);
        await panel().get('[data-testid="wireguard-auth-retry-load"]').trigger('click');
        await flush();
        expect(h.developer.getWireGuardAuthorization).toHaveBeenCalledTimes(2);
        expect(panel().find('[data-testid="wireguard-auth-load-alert"]').exists()).toBe(false);
        expect(panel().find('[data-testid="wireguard-auth-devices-table"]').exists()).toBe(true);
        // Use the mutable test overview state for the remaining GET refreshes.
        h.developer.getWireGuardAuthorization.mockImplementation(async () => ({
            data: JSON.parse(JSON.stringify(h.overviewState))
        }));

        // Device toggle fails with wireguardAuthorizationFailed (409): persisted + fail-closed -> status warning.
        h.developer.setWireGuardDeviceAuthorization.mockRejectedValueOnce(
            new ApiError(409, 'Conflict', 'adminconsole.developer.error.wireguardAuthorizationFailed')
        );
        h.developer.getWireGuardStatus.mockResolvedValueOnce({
            data: makeStatus({ mode: 'AUS', enabled: false, lastError: 'authorization_reconcile_failed', authorizedPeerCount: 0, deniedPeerCount: 0 })
        });
        const deviceToggle = () => panel().get('[data-testid="wireguard-auth-device-toggle-device:2"]');
        await deviceToggle().setValue(true);
        await flush();
        const actionAlert = panel().get('[data-testid="wireguard-auth-action-alert"]');
        expect(actionAlert.text()).toContain('WireGuard authorization was changed, but the runtime could not be updated. WireGuard was stopped fail-closed.');
        expect(actionAlert.text()).toContain('The displayed state was reconciled from the backend.');
        expect(panel().get('[data-testid="wireguard-auth-retry-action"]').text()).toBe('Retry action');
        expect((deviceToggle().element as HTMLInputElement).checked).toBe(false);
        expect(h.wrapper.get('.settings-wireguard-status').attributes('data-mode')).toBe('AUS');
        expect(h.wrapper.find('[data-testid="wireguard-failclosed-warning"]').exists()).toBe(true);
        expect(h.wrapper.get('.settings-wireguard-status').text())
            .toContain('WireGuard was stopped fail-closed because a device/user authorization or peer-binding change could not be applied');

        // Retry action re-sends PUT and reconciles (server now AUS; global state off + GLOBAL_DISABLED reason).
        h.developer.getWireGuardStatus.mockResolvedValue({
            data: makeStatus({ mode: 'AUS', enabled: false, lastError: 'authorization_reconcile_failed', authorizedPeerCount: 0, deniedPeerCount: 0 })
        });
        h.overviewState.globalEnabled = false;
        h.overviewState.devices.forEach((entry: any) => {
            entry.globalEnabled = false;
            entry.allowed = false;
            entry.reason = 'GLOBAL_DISABLED';
        });
        await panel().get('[data-testid="wireguard-auth-retry-action"]').trigger('click');
        await flush();
        expect(h.developer.setWireGuardDeviceAuthorization).toHaveBeenCalledTimes(2);
        expect(panel().find('[data-testid="wireguard-auth-action-alert"]').exists()).toBe(false);
        expect(panel().get('[data-testid="wireguard-auth-global-state"]').text()).toBe('Off');
        expect(panel().get('[data-testid="wireguard-auth-global-warning"]').text())
            .toContain('The global WireGuard runtime is currently off.');
        expect(panel().get('[data-testid="wireguard-auth-device-reason-device:2"]').text())
            .toContain('Global WireGuard runtime is off.');

        // Device not found -> Reload retry (no action retry).
        h.developer.setWireGuardDeviceAuthorization.mockRejectedValueOnce(
            new ApiError(404, 'Not Found', 'adminconsole.developer.error.wireguardDeviceNotFound')
        );
        const device1Toggle = () => panel().get('[data-testid="wireguard-auth-device-toggle-device:1"]');
        expect((device1Toggle().element as HTMLInputElement).checked).toBe(true);
        await device1Toggle().setValue(false);
        await flush();
        expect(panel().get('[data-testid="wireguard-auth-action-alert"]').text())
            .toContain('WireGuard device not found.');
        expect(panel().get('[data-testid="wireguard-auth-retry-action"]').text()).toBe('Reload');
        expect((device1Toggle().element as HTMLInputElement).checked).toBe(true);

        // User system rejection (backend race) -> localized wireguardUserSystemNotAllowed and reload.
        h.developer.setWireGuardUserAuthorization.mockRejectedValueOnce(
            new ApiError(400, 'Bad Request', 'adminconsole.developer.error.wireguardUserSystemNotAllowed')
        );
        const aliceToggle = () => panel().get('[data-testid="wireguard-auth-user-toggle-10"]');
        await aliceToggle().setValue(true);
        await flush();
        expect(panel().get('[data-testid="wireguard-auth-action-alert"]').text())
            .toContain('WireGuard authorization cannot be changed for built-in system users.');
        expect(panel().get('[data-testid="wireguard-auth-retry-action"]').text()).toBe('Reload');

        // Offline action error on user toggle -> offline message + retry action.
        h.developer.setWireGuardUserAuthorization.mockRejectedValueOnce(new ApiError(503, 'Unavailable', undefined));
        await aliceToggle().setValue(true);
        await flush();
        expect(panel().get('[data-testid="wireguard-auth-action-alert"]').text())
            .toContain('The request failed. The eBlocker may be unreachable or the request timed out.');
        expect(panel().get('[data-testid="wireguard-auth-retry-action"]').text()).toBe('Retry action');
    });

    it('clears the action error and reconciles when a retried change was already persisted before fail-closed', async () => {
        const h = setup({ mode: 'LITE' });
        await flush();
        const panel = () => h.wrapper.get('.settings-wireguard-authorization');
        // Backend persists the grant, then returns 409 fail-closed; overview now shows the persisted
        // grant (checked) while the global runtime is off and the device is denied (GLOBAL_DISABLED).
        h.overviewState.devices[1].deviceWireGuardEnabled = true;
        h.developer.setWireGuardDeviceAuthorization.mockRejectedValueOnce(
            new ApiError(409, 'Conflict', 'adminconsole.developer.error.wireguardAuthorizationFailed')
        );
        const deviceToggle = () => panel().get('[data-testid="wireguard-auth-device-toggle-device:2"]');
        await deviceToggle().setValue(true);
        // While the request is in flight the checkbox is not optimistic (starts false).
        await flush();
        expect(panel().get('[data-testid="wireguard-auth-action-alert"]').text())
            .toContain('WireGuard was stopped fail-closed.');
        expect((deviceToggle().element as HTMLInputElement).checked).toBe(true);
        const putsBeforeRetry = h.developer.setWireGuardDeviceAuthorization.mock.calls.length;
        const loadsBeforeRetry = h.developer.getWireGuardAuthorization.mock.calls.length;
        await panel().get('[data-testid="wireguard-auth-retry-action"]').trigger('click');
        await flush();
        // Already persisted: retry reconciles from the API instead of sending another PUT.
        expect(h.developer.setWireGuardDeviceAuthorization.mock.calls.length).toBe(putsBeforeRetry);
        expect(h.developer.getWireGuardAuthorization.mock.calls.length).toBeGreaterThan(loadsBeforeRetry);
        expect(panel().find('[data-testid="wireguard-auth-action-alert"]').exists()).toBe(false);
        expect((deviceToggle().element as HTMLInputElement).checked).toBe(true);
    });

    it('shows empty device/user states and a users load error with retry', async () => {
        const empty = setup({
            mode: 'AUS',
            status: makeStatus({ mode: 'AUS', enabled: false, peerCount: 0, authorizedPeerCount: 0, deniedPeerCount: 0 }),
            peers: [],
            devices: [],
            users: [],
            overview: { globalEnabled: false, devices: [] }
        });
        await flush();
        const panel = empty.wrapper.get('.settings-wireguard-authorization');
        expect(panel.get('[data-testid="wireguard-auth-global-state"]').text()).toBe('Off');
        expect(panel.find('[data-testid="wireguard-auth-global-warning"]').exists()).toBe(true);
        expect(panel.get('[data-testid="wireguard-auth-devices-empty"]').text())
            .toBe('No tracked devices found. Add devices first to grant WireGuard access.');
        expect(panel.get('[data-testid="wireguard-auth-users-empty"]').text()).toBe('No users found.');
        // Authorization panel is available in AUS; peer endpoints stay gated.
        expect(empty.developer.getWireGuardPeers).not.toHaveBeenCalled();
        expect(empty.wrapper.find('.settings-wireguard-peers table').exists()).toBe(false);

        const usersGetAll = vi.fn()
            .mockRejectedValueOnce(new ApiError(0, 'timeout', undefined))
            .mockResolvedValue({ data: USERS });
        const failing = setup({
            mode: 'LITE',
            userOverrides: { getAll: usersGetAll }
        });
        await flush();
        const failPanel = failing.wrapper.get('.settings-wireguard-authorization');
        expect(failPanel.get('[data-testid="wireguard-auth-load-alert"]').text())
            .toContain('Users could not be loaded:');
        expect(failPanel.get('[data-testid="wireguard-auth-load-alert"]').text())
            .toContain('The request failed. The eBlocker may be unreachable or the request timed out.');
        await failPanel.get('[data-testid="wireguard-auth-retry-load"]').trigger('click');
        await flush();
        expect(usersGetAll).toHaveBeenCalledTimes(2);
        expect(failPanel.find('[data-testid="wireguard-auth-load-alert"]').exists()).toBe(false);
        expect(failPanel.find('[data-testid="wireguard-auth-users-table"]').exists()).toBe(true);
    });

    it('renders German authorization and peer binding copy in the German locale', async () => {
        const h = setup({ language: 'de', mode: 'LITE' });
        await flush();
        const panel = h.wrapper.get('.settings-wireguard-authorization');
        expect(panel.get('h4').text()).toBe('Geräte- und Benutzerautorisierung');
        expect(panel.get('[data-testid="wireguard-auth-global-state"]').text()).toBe('Ein');
        expect(panel.get('[data-testid="wireguard-auth-device-reason-device:1"]').text())
            .toContain('Gerät oder zugewiesener Benutzer ist autorisiert');
        expect(panel.get('[data-testid="wireguard-auth-device-toggle-device:2"]').attributes('aria-label'))
            .toBe('WireGuard für Gerät Laptop erlauben');
        expect(panel.get('[data-testid="wireguard-auth-users-table"]').text()).toContain('Systembenutzer');
        expect(panel.get('[data-testid="wireguard-auth-users-table"]').text())
            .toContain('Integrierten Systembenutzern kann keine Freigabe erteilt werden; nur Gerätefreigabe.');
        const peers = h.wrapper.get('.settings-wireguard-peers');
        expect(peers.text()).toContain('Gebundenes Gerät');
        expect(peers.text()).toContain('Nicht gebunden (Admin-Peer)');
        expect(peers.get('[data-testid="wireguard-peer-bind-3"]').text()).toBe('Gerät binden');
        expect(peers.get('tr[data-peer-id="2"]').text()).toContain('Abgelehnt: Dieser Peer ist an ein Gerät ohne gültige WireGuard-Freigabe gebunden');
        expect(h.wrapper.get('.settings-wireguard-status').text()).toContain('Autorisierte Peers');
    });

    it('does not call authorization, device or user endpoints when Developer Mode is inactive', async () => {
        const h = setup({ active: false });
        await flush();
        expect(h.wrapper.text()).toContain('Developer Mode required');
        expect(h.wrapper.find('[data-testid="wireguard-authorization"]').exists()).toBe(false);
        expect(h.developer.getWireGuardAuthorization).not.toHaveBeenCalled();
        expect(h.developer.getWireGuardStatus).not.toHaveBeenCalled();
        expect(h.device.getAll).not.toHaveBeenCalled();
        expect(h.users.getAll).not.toHaveBeenCalled();
    });
});

describe('DeveloperWireGuardServerTab authorization preflight and fail-closed status', () => {
    it('localizes the authorization preflight check with details, warning text and confirmable warning flow', async () => {
        const report = makeReport({
            targetMode: 'LITE',
            currentMode: 'AUS',
            passed: true,
            blocked: false,
            requiresConfirmation: true,
            warnings: 1,
            checks: [
                { id: 'developer_mode', status: 'PASS', messageKey: 'adminconsole.developer.wireguard.check.developer_mode', value: 'active' },
                makeAuthorizationCheck('WARN', 'allowed=1,unbound=1,denied=2')
            ]
        });
        const h = setup({
            mode: 'AUS',
            status: makeStatus({ mode: 'AUS', enabled: false }),
            peers: [],
            report
        });
        await flush();
        const preflight = h.wrapper.get('.settings-wireguard-preflight');
        const rows = preflight.findAll('tbody tr');
        expect(rows).toHaveLength(2);
        const authRow = rows[1];
        expect(authRow.attributes('data-status')).toBe('WARN');
        expect(authRow.text()).toContain('Warning');
        expect(authRow.text()).toContain('WireGuard server peers bound to devices follow the device/user authorization grants');
        expect(authRow.text()).toContain('Allowed: 1, unbound: 1, denied: 2');
        expect(preflight.get('[data-testid="wireguard-preflight-authorization-warning"]').text())
            .toContain('2 bound peer(s) are denied by device/user authorization and will stay excluded from wg0, firewall and DNS');
        expect(preflight.get('.settings-wireguard-preflight-summary').text())
            .toContain('Preflight passed with 1 warning(s) that require confirmation.');

        h.developer.getWireGuardPreflight.mockResolvedValue({
            data: { ...report, targetMode: 'LITE' }
        });
        await h.wrapper.get('input[name="wireguardMode"][value="LITE"]').setValue();
        await flush();
        await h.wrapper.get('[data-testid="wireguard-apply-mode"]').trigger('click');
        await flush();
        expect(h.confirm).toHaveBeenCalledWith(expect.objectContaining({
            titleKey: WG_PREFIX + 'MODE.CONFIRM.LITE_TITLE',
            textKey: WG_PREFIX + 'MODE.CONFIRM.LITE_TEXT',
            textParams: { count: 1 }
        }));
        expect(h.developer.setWireGuardMode).toHaveBeenCalledWith('LITE', true);
    });

    it('shows PASS authorization details without warning text and keeps raw values for malformed details', async () => {
        const passReport = makeReport({
            checks: [makeAuthorizationCheck('PASS', 'allowed=2,unbound=1,denied=0')]
        });
        const h = setup({ mode: 'LITE', report: passReport });
        await flush();
        let preflight = h.wrapper.get('.settings-wireguard-preflight');
        expect(preflight.find('tbody tr').text()).toContain('Passed');
        expect(preflight.find('tbody tr').text()).toContain('Allowed: 2, unbound: 1, denied: 0');
        expect(preflight.find('[data-testid="wireguard-preflight-authorization-warning"]').exists()).toBe(false);

        const malformed = setup({
            mode: 'LITE',
            report: makeReport({ checks: [makeAuthorizationCheck('PASS', 'raw-details')] })
        });
        await flush();
        preflight = malformed.wrapper.get('.settings-wireguard-preflight');
        expect(preflight.find('tbody tr').text()).toContain('raw-details');
    });

    it('localizes fail-closed lastError status, counts and warnings and supports re-apply recovery', async () => {
        const h = setup({
            mode: 'AUS',
            status: makeStatus({
                mode: 'AUS',
                enabled: false,
                peerCount: 3,
                authorizedPeerCount: 0,
                deniedPeerCount: 3,
                lastError: 'authorization_reconcile_failed'
            }),
            peers: []
        });
        await flush();
        const status = h.wrapper.get('.settings-wireguard-status');
        expect(status.get('[data-testid="wireguard-authorized-peer-count"]').text()).toBe('0');
        expect(status.get('[data-testid="wireguard-denied-peer-count"]').text()).toBe('3');
        expect(status.get('[data-testid="wireguard-denied-peers-warning"]').text())
            .toContain('3 bound peer(s) are denied');
        expect(status.text()).toContain('WireGuard was stopped fail-closed because a device/user authorization or peer-binding change could not be applied');
        expect(status.text()).not.toContain('authorization_reconcile_failed');
        const failClosed = status.get('[data-testid="wireguard-failclosed-warning"]');
        expect(failClosed.attributes('role')).toBe('alert');
        expect(failClosed.text()).toContain('select Lite or Full and apply the mode again to retry');
        expect((h.wrapper.get('input[name="wireguardMode"][value="AUS"]').element as HTMLInputElement).checked).toBe(true);

        h.developer.getWireGuardStatus.mockResolvedValueOnce({
            data: makeStatus({ mode: 'LITE', enabled: true, peerCount: 1, authorizedPeerCount: 1, deniedPeerCount: 0 })
        });
        await h.wrapper.get('input[name="wireguardMode"][value="LITE"]').setValue();
        await flush();
        await h.wrapper.get('[data-testid="wireguard-apply-mode"]').trigger('click');
        await flush();
        expect(h.developer.setWireGuardMode).toHaveBeenCalledWith('LITE', true);
        expect(h.wrapper.get('.settings-wireguard-status').attributes('data-mode')).toBe('LITE');
        expect(h.wrapper.find('[data-testid="wireguard-failclosed-warning"]').exists()).toBe(false);
        expect(h.wrapper.get('.settings-wireguard-status').text()).not.toContain('authorization_reconcile_failed');
    });
});

describe('DeveloperWireGuardServerTab stale refresh race protection', () => {
    it('ignores a stale in-flight authorization refresh after a device grant toggle and awaits a fresh post-action load', async () => {
        const h = setup({ mode: 'LITE' });
        await flush();
        const panel = () => h.wrapper.get('.settings-wireguard-authorization');
        const staleOverview = JSON.parse(JSON.stringify(h.overviewState));
        const pendingStaleRefresh = deferred<any>();
        const pendingFreshRefresh = deferred<any>();
        // 2nd GET = manual refresh (stale pre-action snapshot), 3rd GET = fresh post-action load.
        h.developer.getWireGuardAuthorization
            .mockImplementationOnce(() => pendingStaleRefresh.promise)
            .mockImplementationOnce(() => pendingFreshRefresh.promise);

        await panel().get('[data-testid="wireguard-authorization-refresh"]').trigger('click');
        await nextTick();
        expect(h.developer.getWireGuardAuthorization).toHaveBeenCalledTimes(2);
        const toggle = () => panel().get('[data-testid="wireguard-auth-device-toggle-device:2"]');
        expect((toggle().element as HTMLInputElement).checked).toBe(false);

        // Toggle while the older refresh GET is still pending; the PUT succeeds and a fresh GET is started.
        await toggle().setValue(true);
        await flush();
        expect(h.developer.setWireGuardDeviceAuthorization).toHaveBeenCalledWith('device:2', true);
        expect(h.developer.getWireGuardAuthorization).toHaveBeenCalledTimes(3);
        // The PUT response view is applied, but success waits for the fresh GET (no notice yet).
        expect((toggle().element as HTMLInputElement).checked).toBe(true);
        expect(panel().find('.settings-success-text').exists()).toBe(false);

        // Fresh post-action GET resolves with the updated overview.
        const freshOverview = JSON.parse(JSON.stringify(h.overviewState));
        expect(freshOverview.devices[1].deviceWireGuardEnabled).toBe(true);
        pendingFreshRefresh.resolve({ data: freshOverview });
        await flush();
        expect((toggle().element as HTMLInputElement).checked).toBe(true);
        expect(panel().get('[data-testid="wireguard-auth-device-effective-device:2"]').text()).toContain('Allowed');
        expect(panel().get('.settings-success-text').text()).toContain('WireGuard grant for device "Laptop" updated.');
        expect(h.developer.getWireGuardAuthorization).toHaveBeenCalledTimes(3);
        // Loading state belongs to the latest request only.
        expect(panel().get('[data-testid="wireguard-authorization-refresh"]').attributes('disabled')).toBeUndefined();

        // Stale refresh snapshot resolves last and must be ignored (no state overwrite).
        pendingStaleRefresh.resolve({ data: staleOverview });
        await flush();
        expect((toggle().element as HTMLInputElement).checked).toBe(true);
        expect(panel().get('[data-testid="wireguard-auth-device-effective-device:2"]').text()).toContain('Allowed');
        expect(panel().get('.settings-success-text').text()).toContain('WireGuard grant for device "Laptop" updated.');
        expect(h.developer.getWireGuardAuthorization).toHaveBeenCalledTimes(3);
    });

    it('ignores a stale in-flight users refresh after a user grant toggle and applies the fresh users load', async () => {
        const h = setup({ mode: 'LITE' });
        await flush();
        const panel = () => h.wrapper.get('.settings-wireguard-authorization');
        const staleUsers = h.usersState.map((user) => ({ ...user }));
        const pendingStaleUsers = deferred<any>();
        const pendingFreshUsers = deferred<any>();
        h.users.getAll
            .mockImplementationOnce(() => pendingStaleUsers.promise)
            .mockImplementationOnce(() => pendingFreshUsers.promise);

        await panel().get('[data-testid="wireguard-authorization-refresh"]').trigger('click');
        await nextTick();
        expect(h.users.getAll).toHaveBeenCalledTimes(2);
        const toggle = () => panel().get('[data-testid="wireguard-auth-user-toggle-10"]');
        expect((toggle().element as HTMLInputElement).checked).toBe(false);

        await toggle().setValue(true);
        await flush();
        expect(h.developer.setWireGuardUserAuthorization).toHaveBeenCalledWith(10, true);
        expect(h.users.getAll).toHaveBeenCalledTimes(3);
        // Confirmed PUT boolean applied; success notice waits for the fresh users/overview/status/peers reconciliation.
        expect((toggle().element as HTMLInputElement).checked).toBe(true);
        expect(panel().find('.settings-success-text').exists()).toBe(false);

        const freshUsers = h.usersState.map((user) => ({ ...user }));
        expect(freshUsers[0].wireGuardEnabled).toBe(true);
        pendingFreshUsers.resolve({ data: freshUsers });
        await flush();
        expect((toggle().element as HTMLInputElement).checked).toBe(true);
        expect(panel().get('.settings-success-text').text()).toContain('WireGuard grant for user "Alice (#10)" updated.');

        // Stale users snapshot (Alice still not granted) resolves last and must be ignored.
        pendingStaleUsers.resolve({ data: staleUsers });
        await flush();
        expect((toggle().element as HTMLInputElement).checked).toBe(true);
        expect(panel().get('.settings-success-text').text()).toContain('WireGuard grant for user "Alice (#10)" updated.');
        expect(h.users.getAll).toHaveBeenCalledTimes(3);
        expect(panel().get('[data-testid="wireguard-authorization-refresh"]').attributes('disabled')).toBeUndefined();
    });

    it('ignores a stale in-flight peers refresh after a peer binding change and applies the fresh peers load', async () => {
        const h = setup({ mode: 'LITE' });
        await flush();
        const peers = () => h.wrapper.get('.settings-wireguard-peers');
        const stalePeers = h.peersState.map((peer) => ({ ...peer }));
        const pendingStalePeers = deferred<any>();
        const pendingFreshPeers = deferred<any>();
        h.developer.getWireGuardPeers
            .mockImplementationOnce(() => pendingStalePeers.promise)
            .mockImplementationOnce(() => pendingFreshPeers.promise);

        await h.wrapper.get('.settings-wireguard-status .settings-wireguard-refresh').trigger('click');
        await flush();
        expect(h.developer.getWireGuardPeers).toHaveBeenCalledTimes(2);

        await peers().get('select[name="wireguardPeerDevice-3"]').setValue('device:3');
        await peers().get('[data-testid="wireguard-peer-bind-3"]').trigger('click');
        await flush();
        expect(h.developer.setWireGuardPeerDevice).toHaveBeenCalledWith(3, 'device:3');
        expect(h.developer.getWireGuardPeers).toHaveBeenCalledTimes(3);
        // Success waits for the fresh peers load to resolve.
        expect(peers().find('.settings-success-text').exists()).toBe(false);

        const freshPeers = h.peersState.map((peer) => ({ ...peer }));
        expect(freshPeers.find((peer) => peer.id === 3)?.deviceId).toBe('device:3');
        pendingFreshPeers.resolve({ data: freshPeers });
        await flush();
        const row3 = () => peers().get('tr[data-peer-id="3"]');
        expect(row3().attributes('data-authorized')).toBe('true');
        expect(row3().attributes('data-authorization-reason')).toBe('ALLOWED');
        expect(row3().text()).toContain('Tablet');
        expect((peers().get('select[name="wireguardPeerDevice-3"]').element as HTMLSelectElement).value).toBe('device:3');
        expect(peers().get('.settings-success-text').text()).toContain('Device binding updated for "admin-peer".');

        // Stale peers snapshot (admin-peer unbound) resolves last and must be ignored.
        pendingStalePeers.resolve({ data: stalePeers });
        await flush();
        expect(row3().attributes('data-authorized')).toBe('true');
        expect(row3().attributes('data-authorization-reason')).toBe('ALLOWED');
        expect(row3().text()).toContain('Tablet');
        expect((peers().get('select[name="wireguardPeerDevice-3"]').element as HTMLSelectElement).value).toBe('device:3');
        expect(peers().get('.settings-success-text').text()).toContain('Device binding updated for "admin-peer".');
        expect(h.developer.getWireGuardPeers).toHaveBeenCalledTimes(3);
    });

    it('ignores a stale in-flight status refresh after fail-closed authorization reconciliation', async () => {
        const h = setup({ mode: 'LITE' });
        await flush();
        const pendingStaleStatus = deferred<any>();
        h.developer.getWireGuardStatus.mockImplementationOnce(() => pendingStaleStatus.promise);

        await h.wrapper.get('.settings-wireguard-status .settings-wireguard-refresh').trigger('click');
        await nextTick();
        expect(h.developer.getWireGuardStatus).toHaveBeenCalledTimes(2);

        // Fail-closed toggle while the manual status refresh is still pending.
        h.developer.setWireGuardDeviceAuthorization.mockRejectedValueOnce(
            new ApiError(409, 'Conflict', 'adminconsole.developer.error.wireguardAuthorizationFailed')
        );
        h.developer.getWireGuardStatus.mockResolvedValueOnce({
            data: makeStatus({ mode: 'AUS', enabled: false, lastError: 'authorization_reconcile_failed', authorizedPeerCount: 0, deniedPeerCount: 0 })
        });
        await h.wrapper.get('[data-testid="wireguard-auth-device-toggle-device:3"]').setValue(true);
        await flush();
        expect(h.wrapper.get('.settings-wireguard-status').attributes('data-mode')).toBe('AUS');
        expect(h.wrapper.find('[data-testid="wireguard-failclosed-warning"]').exists()).toBe(true);

        // The older refresh returns a LITE snapshot and must not overwrite the fail-closed state.
        pendingStaleStatus.resolve({ data: makeStatus({ mode: 'LITE', enabled: true }) });
        await flush();
        expect(h.wrapper.get('.settings-wireguard-status').attributes('data-mode')).toBe('AUS');
        expect(h.wrapper.find('[data-testid="wireguard-failclosed-warning"]').exists()).toBe(true);
        expect(h.wrapper.get('.settings-wireguard-status').text())
            .toContain('WireGuard was stopped fail-closed because a device/user authorization or peer-binding change could not be applied');
    });

    it('shows a loading placeholder and no misleading Off state before the first authorization overview resolves', async () => {
        const pending = deferred<any>();
        const h = setup({
            mode: 'LITE',
            developerOverrides: {
                getWireGuardAuthorization: vi.fn(() => pending.promise)
            }
        });
        await flush();
        const panel = () => h.wrapper.get('.settings-wireguard-authorization');
        expect(panel().get('[data-testid="wireguard-auth-global-state"]').text()).toBe('Loading...');
        expect(panel().find('[data-testid="wireguard-auth-global-warning"]').exists()).toBe(false);
        expect(panel().find('[data-testid="wireguard-auth-devices-table"]').exists()).toBe(false);
        expect(panel().text()).toContain('Loading authorizations...');

        const offlineOverview = makeOverview();
        offlineOverview.globalEnabled = false;
        offlineOverview.devices.forEach((entry: any) => {
            entry.globalEnabled = false;
            entry.allowed = false;
            entry.reason = 'GLOBAL_DISABLED';
        });
        pending.resolve({ data: offlineOverview });
        await flush();
        expect(panel().get('[data-testid="wireguard-auth-global-state"]').text()).toBe('Off');
        expect(panel().find('[data-testid="wireguard-auth-global-warning"]').exists()).toBe(true);
        expect(panel().get('[data-testid="wireguard-auth-device-reason-device:2"]').text())
            .toContain('Global WireGuard runtime is off.');
    });

    it('reconciles a committed peer binding after an ambiguous offline binding failure', async () => {
        const h = setup({ mode: 'LITE' });
        await flush();
        const peers = () => h.wrapper.get('.settings-wireguard-peers');
        // Backend commits the binding, then the response is lost (timeout/offline).
        h.developer.setWireGuardPeerDevice.mockImplementationOnce(async (peerId: number, deviceId: string | null) => {
            const peer = h.peersState.find((entry) => entry.id === peerId);
            if (peer) {
                peer.deviceId = deviceId;
                peer.authorized = true;
                peer.authorizationReason = 'ALLOWED';
                peer.assignedUserId = 10;
            }
            throw new ApiError(0, 'timeout', undefined);
        });
        await peers().get('select[name="wireguardPeerDevice-3"]').setValue('device:3');
        await peers().get('[data-testid="wireguard-peer-bind-3"]').trigger('click');
        await flush();
        expect(peers().get('.settings-wireguard-alert[role="alert"]').text())
            .toContain('The request failed. The eBlocker may be unreachable or the request timed out.');
        expect(h.notifications.error).toHaveBeenCalledWith(WG_PREFIX + 'ERROR.OFFLINE');
        // Reconcile from the API instead of keeping the pre-request draft: the committed binding is shown.
        const row = peers().get('tr[data-peer-id="3"]');
        expect(row.attributes('data-authorized')).toBe('true');
        expect(row.attributes('data-authorization-reason')).toBe('ALLOWED');
        expect(row.text()).toContain('Tablet');
        expect((peers().get('select[name="wireguardPeerDevice-3"]').element as HTMLSelectElement).value).toBe('device:3');
        expect(h.developer.getWireGuardPeers.mock.calls.length).toBeGreaterThan(1);
    });
});

describe('DeveloperWireGuardServerTab mutation epoch protection (create/delete/reset/mode/LAN/routing)', () => {
    it('ignores a stale in-flight peers refresh after creating a peer and reconciles the created row fresh', async () => {
        const h = setup({ mode: 'LITE' });
        await flush();
        const peers = () => h.wrapper.get('.settings-wireguard-peers');
        const stalePeers = h.peersState.map((peer) => ({ ...peer }));
        const pendingStalePeers = deferred<any>();
        h.developer.getWireGuardPeers.mockImplementationOnce(() => pendingStalePeers.promise);

        await h.wrapper.get('.settings-wireguard-status .settings-wireguard-refresh').trigger('click');
        await flush();
        expect(h.developer.getWireGuardPeers).toHaveBeenCalledTimes(2);

        await peers().get('input[name="wireguardPeerName"]').setValue('new-peer');
        await peers().get('form').trigger('submit');
        await flush();
        expect(h.developer.createWireGuardPeer).toHaveBeenCalledWith('new-peer');
        // Fresh post-create peers load (3rd GET) returned the created peer.
        expect(h.developer.getWireGuardPeers).toHaveBeenCalledTimes(3);
        expect(peers().findAll('tbody tr')).toHaveLength(4);
        expect(peers().text()).toContain('new-peer');
        expect(peers().find('.settings-success-text').text()).toContain('Peer "new-peer" created');

        // Stale refresh snapshot (3 peers) resolves last and must be ignored.
        pendingStalePeers.resolve({ data: stalePeers });
        await flush();
        expect(peers().findAll('tbody tr')).toHaveLength(4);
        expect(peers().text()).toContain('new-peer');
        expect(peers().find('.settings-success-text').text()).toContain('Peer "new-peer" created');
        expect(h.developer.getWireGuardPeers).toHaveBeenCalledTimes(3);
    });

    it('ignores a stale in-flight peers refresh after deleting a peer and keeps the deleted row gone', async () => {
        const h = setup({ mode: 'LITE' });
        await flush();
        const peers = () => h.wrapper.get('.settings-wireguard-peers');
        const stalePeers = h.peersState.map((peer) => ({ ...peer }));
        const pendingStalePeers = deferred<any>();
        h.developer.getWireGuardPeers.mockImplementationOnce(() => pendingStalePeers.promise);

        await h.wrapper.get('.settings-wireguard-status .settings-wireguard-refresh').trigger('click');
        await flush();
        expect(h.developer.getWireGuardPeers).toHaveBeenCalledTimes(2);

        const row3 = peers().get('tr[data-peer-id="3"]');
        await row3.findAll('button').find((button) => button.text().trim() === 'Delete')!.trigger('click');
        await flush();
        expect(h.developer.deleteWireGuardPeer).toHaveBeenCalledWith(3);
        expect(h.developer.getWireGuardPeers).toHaveBeenCalledTimes(3);
        expect(peers().findAll('tbody tr')).toHaveLength(2);
        expect(peers().find('tr[data-peer-id="3"]').exists()).toBe(false);
        expect(peers().find('.settings-success-text').text()).toContain('Peer "admin-peer" deleted.');

        // Stale refresh snapshot (with admin-peer) resolves last and must not resurrect the row.
        pendingStalePeers.resolve({ data: stalePeers });
        await flush();
        expect(peers().findAll('tbody tr')).toHaveLength(2);
        expect(peers().find('tr[data-peer-id="3"]').exists()).toBe(false);
        expect(peers().find('.settings-success-text').text()).toContain('Peer "admin-peer" deleted.');
        expect(h.developer.getWireGuardPeers).toHaveBeenCalledTimes(3);
    });

    it('ignores a stale in-flight status refresh after reset and keeps the AUS reset state', async () => {
        const h = setup({ mode: 'LITE' });
        await flush();
        const staleStatus = makeStatus({ mode: 'LITE', enabled: true });
        const pendingStaleStatus = deferred<any>();
        h.developer.getWireGuardStatus.mockImplementationOnce(() => pendingStaleStatus.promise);

        await h.wrapper.get('.settings-wireguard-status .settings-wireguard-refresh').trigger('click');
        await nextTick();
        expect(h.developer.getWireGuardStatus).toHaveBeenCalledTimes(2);

        await h.wrapper.get('[data-testid="wireguard-reset"]').trigger('click');
        await flush();
        expect(h.developer.resetWireGuard).toHaveBeenCalledTimes(1);
        // Fresh post-reset status load (3rd GET) returned AUS.
        expect(h.developer.getWireGuardStatus).toHaveBeenCalledTimes(3);
        expect(h.wrapper.get('.settings-wireguard-status').attributes('data-mode')).toBe('AUS');
        expect(h.wrapper.get('.settings-wireguard-reset [role="status"]').text()).toBe('WireGuard data was reset.');
        expect(h.wrapper.find('.settings-wireguard-peers table').exists()).toBe(false);

        // Stale LITE refresh snapshot resolves last and must not overwrite reset AUS state/notice.
        pendingStaleStatus.resolve({ data: staleStatus });
        await flush();
        expect(h.wrapper.get('.settings-wireguard-status').attributes('data-mode')).toBe('AUS');
        expect(h.wrapper.get('.settings-wireguard-reset [role="status"]').text()).toBe('WireGuard data was reset.');
        expect(h.wrapper.find('.settings-wireguard-peers table').exists()).toBe(false);
        expect(h.wrapper.get('.settings-wireguard-status').text()).not.toContain('Lite (IPv4)');
    });

    it('ignores a stale in-flight silent status refresh after applying a mode and applies the fresh mode state', async () => {
        const h = setup({ mode: 'LITE' });
        await flush();
        const staleStatus = makeStatus({ mode: 'LITE', enabled: true });
        const pendingStaleStatus = deferred<any>();
        h.developer.getWireGuardStatus.mockImplementationOnce(() => pendingStaleStatus.promise);

        // Peer create triggers a silent status reconcile that stays in flight (no statusLoading lock).
        const peers = h.wrapper.get('.settings-wireguard-peers');
        await peers.get('input[name="wireguardPeerName"]').setValue('trigger-peer');
        await peers.get('form').trigger('submit');
        await flush();
        expect(h.developer.getWireGuardStatus).toHaveBeenCalledTimes(2);
        expect(h.wrapper.get('.settings-wireguard-status').attributes('data-mode')).toBe('LITE');

        // Apply AUS while the older silent status GET is still pending; a fresh status GET is awaited.
        await h.wrapper.get('input[name="wireguardMode"][value="AUS"]').setValue();
        await flush();
        await h.wrapper.get('[data-testid="wireguard-apply-mode"]').trigger('click');
        await flush();
        expect(h.developer.setWireGuardMode).toHaveBeenCalledWith('AUS', false);
        expect(h.developer.getWireGuardStatus).toHaveBeenCalledTimes(3);
        expect(h.wrapper.get('.settings-wireguard-status').attributes('data-mode')).toBe('AUS');
        expect(h.wrapper.get('.settings-wireguard-status [role="status"]').text()).toContain('Mode set to Off (AUS).');
        expect(h.wrapper.find('.settings-wireguard-peers table').exists()).toBe(false);

        // Stale LITE silent-status snapshot resolves last and must not revert the applied AUS mode/notice.
        pendingStaleStatus.resolve({ data: staleStatus });
        await flush();
        expect(h.wrapper.get('.settings-wireguard-status').attributes('data-mode')).toBe('AUS');
        expect(h.wrapper.get('.settings-wireguard-status [role="status"]').text()).toContain('Mode set to Off (AUS).');
        expect(h.wrapper.find('.settings-wireguard-peers table').exists()).toBe(false);
        expect(h.wrapper.get('.settings-wireguard-status').text()).not.toContain('Lite (IPv4)');
        expect(h.developer.getWireGuardStatus).toHaveBeenCalledTimes(3);
    });

    it('ignores a stale in-flight peers refresh after toggling LAN access and applies the fresh peer state', async () => {
        const h = setup({ mode: 'LITE' });
        await flush();
        const peers = () => h.wrapper.get('.settings-wireguard-peers');
        const stalePeers = h.peersState.map((peer) => ({ ...peer }));
        const pendingStalePeers = deferred<any>();
        h.developer.getWireGuardPeers.mockImplementationOnce(() => pendingStalePeers.promise);

        await h.wrapper.get('.settings-wireguard-status .settings-wireguard-refresh').trigger('click');
        await flush();
        expect(h.developer.getWireGuardPeers).toHaveBeenCalledTimes(2);

        const toggle = () => peers().get('input[type="checkbox"]');
        expect((toggle().element as HTMLInputElement).checked).toBe(false);
        await toggle().setValue(true);
        await flush();
        expect(h.developer.setWireGuardPeerLanAccess).toHaveBeenCalledWith(1, true);
        expect(h.developer.getWireGuardPeers).toHaveBeenCalledTimes(3);
        expect((toggle().element as HTMLInputElement).checked).toBe(true);
        expect(peers().get('.settings-success-text').text()).toContain('LAN access updated for "laptop-alice".');

        // Stale refresh snapshot (LAN access off) resolves last and must be ignored.
        pendingStalePeers.resolve({ data: stalePeers });
        await flush();
        expect((toggle().element as HTMLInputElement).checked).toBe(true);
        expect(peers().get('.settings-success-text').text()).toContain('LAN access updated for "laptop-alice".');
        expect(h.developer.getWireGuardPeers).toHaveBeenCalledTimes(3);
    });

    it('ignores a stale in-flight peers refresh after saving routing and keeps the fresh routing state', async () => {
        const fullStatus = makeStatus({
            mode: 'FULL',
            enabled: true,
            capabilities: { routingApi: true, ipv6Tunnel: true, dnsPush: true, phase: 2 }
        });
        const fullReport = makeReport({ targetMode: 'FULL', currentMode: 'FULL' });
        const h = setup({ mode: 'FULL', status: fullStatus, report: fullReport });
        await flush();
        const peers = () => h.wrapper.get('.settings-wireguard-peers');
        const routing = () => h.wrapper.get('[data-testid="wireguard-routing"]');
        const stalePeers = h.peersState.map((peer) => ({ ...peer }));
        const pendingStalePeers = deferred<any>();
        h.developer.getWireGuardPeers.mockImplementationOnce(() => pendingStalePeers.promise);

        await h.wrapper.get('.settings-wireguard-status .settings-wireguard-refresh').trigger('click');
        await flush();
        expect(h.developer.getWireGuardPeers).toHaveBeenCalledTimes(2);

        await routing().get('select[name="wireguardRoutingMode-1"]').setValue('LAN_ONLY');
        await routing().get('[data-testid="wireguard-save-routing-1"]').trigger('click');
        await flush();
        expect(h.developer.setWireGuardPeerRouting).toHaveBeenCalledWith(1, 'LAN_ONLY', []);
        expect(h.developer.getWireGuardPeers).toHaveBeenCalledTimes(3);
        const lanResolved = '192.168.0.0/16, 172.16.0.0/12, 10.0.0.0/8, 169.254.0.0/16, fc00::/7, fe80::/10';
        expect(routing().get('[data-testid="wireguard-resolved-allowed-ips-1"]').text()).toBe(lanResolved);
        expect((routing().get('select[name="wireguardRoutingMode-1"]').element as HTMLSelectElement).value).toBe('LAN_ONLY');
        expect(routing().get('#wireguard-routing-notice-1').text()).toContain('Routing updated for "laptop-alice"');

        // Stale refresh snapshot (FULL_TUNNEL peer) resolves last and must not revert routing state/draft/notice.
        pendingStalePeers.resolve({ data: stalePeers });
        await flush();
        expect(routing().get('[data-testid="wireguard-resolved-allowed-ips-1"]').text()).toBe(lanResolved);
        expect((routing().get('select[name="wireguardRoutingMode-1"]').element as HTMLSelectElement).value).toBe('LAN_ONLY');
        expect(routing().get('#wireguard-routing-notice-1').text()).toContain('Routing updated for "laptop-alice"');
        expect(h.developer.getWireGuardPeers).toHaveBeenCalledTimes(3);
        // Peer table state also reflects the fresh peer data.
        expect(peers().text()).toContain('laptop-alice');
    });
});
