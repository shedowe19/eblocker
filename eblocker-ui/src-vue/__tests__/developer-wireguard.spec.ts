import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick, reactive } from 'vue';
import { ApiError } from '../shared/api/http';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { settingsContextKey, type SettingsContext } from '../settings/context';
import { AdminApiClient } from '../settings/services/AdminApi';
import {
    DEVELOPER_WIREGUARD_BASE_PATH,
    DeveloperService,
    developerErrorKey,
    isValidWireGuardEndpointHost,
    isValidWireGuardPeerName,
    normalizeWireGuardMode,
    wireGuardCheckLabelKey,
    wireGuardConflictReport,
    wireGuardErrorKey,
    wireGuardGatedErrorKey,
    wireGuardModeErrorKey,
    WIREGUARD_LITE_REQUIRED_ERROR_KEY
} from '../settings/services/developer';
import DeveloperWireGuardTab from '../settings/components/developer/DeveloperWireGuardTab.vue';
import { createMockFetch, makeResponse, settle, type MockFetch } from './helpers';

const BASE = DEVELOPER_WIREGUARD_BASE_PATH;
const PUBLIC_KEY = 'server-public-key-synthetic';
const PEER_1 = {
    id: 1,
    name: 'laptop-alice',
    publicKey: 'peer-key-1',
    allowedIp: '10.13.13.2/32',
    deviceId: null,
    allowLanAccess: false,
    tunnelMode: 'FULL_TUNNEL',
    customAllowedIps: []
};
const PEER_2 = {
    id: 2,
    name: 'tablet-bob',
    publicKey: 'peer-key-2',
    allowedIp: '10.13.13.3/32',
    deviceId: null,
    allowLanAccess: false,
    tunnelMode: 'FULL_TUNNEL',
    customAllowedIps: []
};
const SECRET_CONFIG = '[Interface]\nPrivateKey = SYNTHETIC-PRIVATE-KEY\n\n[Peer]\nPublicKey = SERVER-PUBLIC\n';
const HANDSHAKE_EPOCH = 1798622400;

function makeStatus(overrides: Record<string, any> = {}): Record<string, any> {
    const runtime = overrides.runtime || {};
    const ipv6 = overrides.ipv6 || {};
    const capabilities = overrides.capabilities || {};
    const body: Record<string, any> = {
        mode: 'AUS',
        enabled: false,
        serverPublicKey: null,
        peerCount: 0,
        lastError: null,
        runtime: {
            iface: 'wg0',
            service: 'inactive',
            wg: 'down',
            peers: 0,
            error: null,
            moduleAvailable: true,
            toolsAvailable: true,
            peerTelemetry: [],
            ...runtime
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
            leakWarning: false,
            ...ipv6
        },
        capabilities: {
            routingApi: false,
            ipv6Tunnel: false,
            dnsPush: false,
            phase: 1,
            ...capabilities
        },
        ...overrides
    };
    return body;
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
            },
            {
                id: 'openvpn_server',
                status: 'PASS',
                messageKey: 'adminconsole.developer.wireguard.check.openvpn_server',
                value: 'off'
            },
            {
                id: 'ipv6_lite_leak',
                status: 'WARN',
                messageKey: 'adminconsole.developer.wireguard.check.ipv6_lite_leak',
                value: 'feature=true,global=true'
            }
        ],
        ...overrides
    };
}

function makeDeveloperStub(state: { active: boolean }, overrides: Record<string, any> = {}): Record<string, any> {
    return {
        state,
        isActive: () => state.active === true,
        getWireGuardStatus: vi.fn(async () => ({ data: makeStatus() })),
        setWireGuardMode: vi.fn(async (mode: string) => ({
            data: makeStatus({
                mode,
                enabled: mode === 'LITE',
                runtime: { service: mode === 'LITE' ? 'active' : 'inactive', wg: mode === 'LITE' ? 'up' : 'down' }
            })
        })),
        getWireGuardPreflight: vi.fn(async (targetMode: string) => ({ data: makeReport({ targetMode }) })),
        getWireGuardEndpoint: vi.fn(async () => ({ data: { type: 'FIXED_IP', host: 'vpn.example.com' } })),
        setWireGuardEndpoint: vi.fn(async (config: any) => ({ data: config })),
        getWireGuardPeers: vi.fn(async () => ({ data: [] as any[] })),
        createWireGuardPeer: vi.fn(async (name: string) => ({ data: { ...PEER_2, name } })),
        deleteWireGuardPeer: vi.fn(async () => ({ data: true })),
        setWireGuardPeerLanAccess: vi.fn(async (id: number, allowLanAccess: boolean) => ({
            data: { ...(id === 1 ? PEER_1 : PEER_2), allowLanAccess }
        })),
        getWireGuardClientConfig: vi.fn(async (peerId: number) => ({
            data: { peerId, configuration: SECRET_CONFIG }
        })),
        getWireGuardPeerQrCode: vi.fn(async () => new Blob(['synthetic-qr-bytes'], { type: 'image/png' })),
        resetWireGuard: vi.fn(async () => ({ data: makeStatus({ mode: 'AUS', enabled: false }) })),
        clearError: vi.fn(),
        ...overrides
    };
}

interface SetupOptions {
    language?: 'en' | 'de';
    active?: boolean;
    mode?: 'AUS' | 'LITE';
    developerOverrides?: Record<string, any>;
    confirm?: (options?: Record<string, any>) => Promise<true>;
    triggerDownload?: (blob: Blob, contentType: string, filename: string) => boolean;
}

const wrappers: VueWrapper[] = [];

function setup(options: SetupOptions = {}) {
    const state = reactive({ active: options.active !== false });
    const overrides = { ...(options.developerOverrides || {}) };
    const developer = makeDeveloperStub(state, overrides);
    if (options.mode === 'LITE' && !overrides.getWireGuardStatus) {
        developer.getWireGuardStatus = vi.fn(async () => ({
            data: makeStatus({
                mode: 'LITE',
                enabled: true,
                serverPublicKey: PUBLIC_KEY,
                runtime: { service: 'active', wg: 'up' }
            })
        }));
    }
    const i18n = createI18n(settingsMessages, options.language || 'en');
    const notifications = { info: vi.fn(), warning: vi.fn(), error: vi.fn() };
    const confirm = vi.fn(options.confirm || (async () => true as const));
    const triggerDownload = vi.fn(options.triggerDownload || (() => true));
    const fileDownload = { triggerDownload, download: vi.fn() };
    const logger = { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
    const ctx = {
        i18n,
        notifications,
        dialogService: { confirm },
        fileDownload,
        logger,
        developer
    } as unknown as SettingsContext;
    const wrapper = mount(DeveloperWireGuardTab, {
        attachTo: document.body,
        global: { provide: { [settingsContextKey]: ctx } }
    });
    wrappers.push(wrapper);
    return { wrapper, developer, state, i18n, notifications, confirm, triggerDownload, fileDownload, logger, ctx };
}

async function flush(): Promise<void> {
    await settle(60);
    await nextTick();
}

function buttonByText(wrapper: { findAll(selector: string): any[] }, text: string) {
    const button = wrapper.findAll('button').find((candidate) => candidate.text().trim() === text);
    if (!button) {
        throw new Error('Button not found: ' + text);
    }
    return button;
}

let createObjectURL: ReturnType<typeof vi.fn>;
let revokeObjectURL: ReturnType<typeof vi.fn>;

beforeEach(() => {
    createObjectURL = vi.fn(() => 'blob:wireguard-qr');
    revokeObjectURL = vi.fn();
    Object.defineProperty(window.URL, 'createObjectURL', { value: createObjectURL, configurable: true, writable: true });
    Object.defineProperty(window.URL, 'revokeObjectURL', { value: revokeObjectURL, configurable: true, writable: true });
    document.body.innerHTML = '';
});

afterEach(() => {
    wrappers.splice(0).forEach((wrapper) => {
        try {
            wrapper.unmount();
        } catch (error) {
            // already unmounted by the test
        }
    });
    vi.restoreAllMocks();
    document.body.innerHTML = '';
});

describe('DeveloperService WireGuard API', () => {
    function makeService(mock: MockFetch) {
        const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
        const logger = { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
        return { service: new DeveloperService(api, logger), logger };
    }

    it('calls all WireGuard endpoints with the expected method, path, body and Authorization header', async () => {
        let mode = 'AUS';
        const mock = createMockFetch({
            ['GET ' + BASE + '/status']: () => ({ body: makeStatus({ mode, enabled: mode === 'LITE' }) }),
            ['PUT ' + BASE + '/mode']: (request: any) => {
                mode = request.body.mode;
                return { body: makeStatus({ mode, enabled: mode === 'LITE' }) };
            },
            ['GET ' + BASE + '/preflight?targetMode=LITE']: { body: makeReport() },
            ['GET ' + BASE + '/endpoint']: { body: { type: 'FIXED_IP', host: 'vpn.example.com' } },
            ['PUT ' + BASE + '/endpoint']: (request: any) => ({ body: request.body }),
            ['GET ' + BASE + '/peers']: { body: [PEER_1] },
            ['POST ' + BASE + '/peers']: (request: any) => ({
                status: 201,
                body: { ...PEER_2, name: request.body.name }
            }),
            ['DELETE ' + BASE + '/peers/1']: { body: true },
            ['PUT ' + BASE + '/peers/1/lan-access']: (request: any) => ({
                body: { ...PEER_1, allowLanAccess: request.body }
            }),
            ['GET ' + BASE + '/peers/1/client-config']: {
                body: { peerId: 1, configuration: SECRET_CONFIG }
            },
            ['GET ' + BASE + '/peers/1/qrcode']: () => makeResponse({
                blob: new Blob(['png-bytes'], { type: 'image/png' }),
                headers: { 'Content-Type': 'image/png', 'Cache-Control': 'no-store' }
            }),
            ['POST ' + BASE + '/reset']: { body: makeStatus({ mode: 'AUS', enabled: false }) }
        });
        const { service, logger } = makeService(mock);

        const status = await service.getWireGuardStatus();
        expect(status.data.mode).toBe('AUS');
        expect(mock.find('GET', BASE + '/status')[0].headers.get('Authorization')).toBe('Bearer admin-jwt');

        const applied = await service.setWireGuardMode('LITE', true);
        expect(applied.data.mode).toBe('LITE');
        expect(mock.find('PUT', BASE + '/mode')[0].body).toEqual({ mode: 'LITE', confirmWarnings: true });

        const preflight = await service.getWireGuardPreflight('LITE');
        expect(preflight.data.targetMode).toBe('LITE');
        expect(preflight.data.checks).toHaveLength(3);

        const endpoint = await service.getWireGuardEndpoint();
        expect(endpoint.data).toEqual({ type: 'FIXED_IP', host: 'vpn.example.com' });
        const saved = await service.setWireGuardEndpoint({ type: 'DYN_DNS', host: '  vpn.example.com  ' });
        expect(saved.data).toEqual({ type: 'DYN_DNS', host: 'vpn.example.com' });
        expect(mock.find('PUT', BASE + '/endpoint')[0].body).toEqual({ type: 'DYN_DNS', host: 'vpn.example.com' });
        const dynDns = await service.setWireGuardEndpoint({ type: 'EBLOCKER_DYN_DNS', host: 'ignored.example' });
        expect(dynDns.data).toEqual({ type: 'EBLOCKER_DYN_DNS', host: null });
        expect(mock.find('PUT', BASE + '/endpoint')[1].body).toEqual({ type: 'EBLOCKER_DYN_DNS', host: null });

        const peers = await service.getWireGuardPeers();
        expect(peers.data).toEqual([PEER_1]);
        const created = await service.createWireGuardPeer('  tablet  ');
        expect(created.status).toBe(201);
        expect(mock.find('POST', BASE + '/peers')[0].body).toEqual({ name: 'tablet' });
        const lan = await service.setWireGuardPeerLanAccess(1, true);
        expect(lan.data.allowLanAccess).toBe(true);
        expect(mock.find('PUT', BASE + '/peers/1/lan-access')[0].body).toBe(true);
        await service.deleteWireGuardPeer(1);
        expect(mock.count('DELETE', BASE + '/peers/1')).toBe(1);

        const config = await service.getWireGuardClientConfig(1);
        expect(config.data).toEqual({ peerId: 1, configuration: SECRET_CONFIG });
        const configRequest = mock.find('GET', BASE + '/peers/1/client-config')[0];
        expect(configRequest.headers.get('Authorization')).toBe('Bearer admin-jwt');
        expect(configRequest.url).not.toContain('admin-jwt');

        const qr = await service.getWireGuardPeerQrCode(1);
        expect(qr).toBeInstanceOf(Blob);
        expect(qr.size).toBeGreaterThan(0);
        expect(mock.count('GET', BASE + '/peers/1/qrcode')).toBe(1);

        const reset = await service.resetWireGuard();
        expect(reset.data.mode).toBe('AUS');
        expect(mock.find('POST', BASE + '/reset')[0].body).toEqual({});

        // Secrets from the client configuration must never appear in logs.
        const logCalls = Object.values(logger).flatMap((fn: any) => fn.mock.calls);
        expect(JSON.stringify(logCalls)).not.toContain('SYNTHETIC-PRIVATE-KEY');
        expect(JSON.stringify(logCalls)).not.toContain('SERVER-PUBLIC');
    });

    it('validates inputs locally and maps backend and network errors to localized keys', async () => {
        const mock = createMockFetch({
            ['GET ' + BASE + '/status']: { status: 403, body: 'adminconsole.developer.error.inactive' },
            ['PUT ' + BASE + '/endpoint']: { status: 400, body: 'adminconsole.developer.error.wireguardInvalidEndpoint' },
            ['POST ' + BASE + '/peers']: { status: 409, body: 'adminconsole.developer.error.wireguardPeerCreateFailed' },
            ['DELETE ' + BASE + '/peers/1']: { status: 404, body: 'adminconsole.developer.error.wireguardPeerNotFound' },
            ['GET ' + BASE + '/peers/1/qrcode']: { status: 403, body: 'adminconsole.developer.error.inactive' }
        });
        const { service } = makeService(mock);

        await expect(service.getWireGuardStatus()).rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.INACTIVE');
        await expect(service.setWireGuardEndpoint({ type: 'FIXED_IP', host: 'http://bad' }))
            .rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_INVALID_ENDPOINT');
        expect(mock.count('PUT', BASE + '/endpoint')).toBe(0);
        mock.route('PUT', BASE + '/endpoint', { status: 400, body: 'adminconsole.developer.error.wireguardInvalidEndpoint' });
        await expect(service.setWireGuardEndpoint({ type: 'FIXED_IP', host: 'vpn.example.com' }))
            .rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_INVALID_ENDPOINT');
        mock.route('PUT', BASE + '/endpoint', { status: 500, body: 'adminconsole.developer.error.wireguardEndpointSaveFailed' });
        await expect(service.setWireGuardEndpoint({ type: 'FIXED_IP', host: 'vpn.example.com' }))
            .rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_ENDPOINT_SAVE_FAILED');
        await expect(service.createWireGuardPeer('bad\u0007name'))
            .rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_INVALID_PEER_NAME');
        expect(mock.count('POST', BASE + '/peers')).toBe(0);
        await expect(service.createWireGuardPeer('laptop'))
            .rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_PEER_CREATE_FAILED');
        await expect(service.deleteWireGuardPeer(1))
            .rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_PEER_NOT_FOUND');
        await expect(service.getWireGuardPeerQrCode(1))
            .rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.INACTIVE');

        mock.route('GET', BASE + '/peers/1/qrcode', () => makeResponse({
            body: { error: 'not an image' },
            headers: { 'Content-Type': 'application/json' }
        }));
        await expect(service.getWireGuardPeerQrCode(1))
            .rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_CLIENT_CONFIG_UNAVAILABLE');

        const failing = createMockFetch({}, () => {
            throw new Error('network down');
        });
        const failingService = makeService(failing).service;
        await expect(failingService.getWireGuardStatus()).rejects.toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.ERROR.OFFLINE');

        // 409 mode conflicts preserve the ApiError with the preflight report.
        const conflict = createMockFetch({
            ['PUT ' + BASE + '/mode']: {
                status: 409,
                body: { ...makeReport({ blocked: true, warnings: 1 }), error: 'openvpn_server_active' }
            }
        });
        const { service: conflictService, logger: conflictLogger } = makeService(conflict);
        let caught: unknown;
        try {
            await conflictService.setWireGuardMode('LITE', false);
        } catch (error) {
            caught = error;
        }
        expect(caught).toBeInstanceOf(ApiError);
        expect(wireGuardConflictReport(caught)?.error).toBe('openvpn_server_active');
        expect(wireGuardModeErrorKey(caught)).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.CONFLICT.OPENVPN_SERVER_ACTIVE');
        expect(wireGuardModeErrorKey(new ApiError(403, 'Forbidden', 'adminconsole.developer.error.inactive')))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.INACTIVE');
        expect(JSON.stringify(conflictLogger.warn.mock.calls)).not.toContain('openvpn_server');
    });

    it('validates endpoint hosts, peer names, modes and check label keys', () => {
        expect(isValidWireGuardEndpointHost('192.168.3.10')).toBe(true);
        expect(isValidWireGuardEndpointHost('vpn.example.com')).toBe(true);
        expect(isValidWireGuardEndpointHost('host-name.example.org')).toBe(true);
        expect(isValidWireGuardEndpointHost('')).toBe(false);
        expect(isValidWireGuardEndpointHost(' vpn.example.com')).toBe(false);
        expect(isValidWireGuardEndpointHost('http://vpn.example.com')).toBe(false);
        expect(isValidWireGuardEndpointHost('vpn.example.com:51820')).toBe(false);
        expect(isValidWireGuardEndpointHost('2001:db8::1')).toBe(false);
        expect(isValidWireGuardEndpointHost('bad host')).toBe(false);
        expect(isValidWireGuardEndpointHost('999.1.1.1')).toBe(false);
        expect(isValidWireGuardEndpointHost('a'.repeat(254))).toBe(false);

        expect(isValidWireGuardPeerName('laptop')).toBe(true);
        expect(isValidWireGuardPeerName('  laptop  ')).toBe(true);
        expect(isValidWireGuardPeerName('a'.repeat(64))).toBe(true);
        expect(isValidWireGuardPeerName('a'.repeat(65))).toBe(false);
        expect(isValidWireGuardPeerName('')).toBe(false);
        expect(isValidWireGuardPeerName('   ')).toBe(false);
        expect(isValidWireGuardPeerName('bad\u0007name')).toBe(false);

        expect(normalizeWireGuardMode('lite')).toBe('LITE');
        expect(normalizeWireGuardMode('AUS')).toBe('AUS');
        expect(normalizeWireGuardMode('FULL')).toBe('AUS');
        expect(normalizeWireGuardMode(undefined)).toBe('AUS');

        expect(wireGuardCheckLabelKey({
            id: 'ipv6_lite_leak',
            status: 'WARN',
            messageKey: 'adminconsole.developer.wireguard.check.ipv6_lite_leak'
        })).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.CHECK.IPV6_LITE_LEAK');
        expect(wireGuardCheckLabelKey({ id: 'custom check', status: 'PASS' }))
            .toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.CHECK.CUSTOM_CHECK');

        expect(developerErrorKey(new ApiError(400, 'Bad Request', 'adminconsole.developer.error.wireguardInvalidMode')))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_INVALID_MODE');
        expect(developerErrorKey(new ApiError(409, 'Conflict', 'adminconsole.developer.error.wireguardPeerUpdateFailed')))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_PEER_UPDATE_FAILED');
        expect(wireGuardErrorKey(new ApiError(0, 'timeout', undefined)))
            .toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.ERROR.OFFLINE');
        expect(wireGuardErrorKey(new ApiError(503, 'Service Unavailable', null)))
            .toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.ERROR.OFFLINE');
        expect(wireGuardErrorKey('ADMINCONSOLE.DEVELOPER.ERROR.INACTIVE'))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.INACTIVE');

        // Mode errors use the same offline mapping as every other WireGuard call.
        expect(wireGuardModeErrorKey(new ApiError(0, 'timeout', undefined)))
            .toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.ERROR.OFFLINE');
        expect(wireGuardModeErrorKey(new ApiError(503, 'Service Unavailable', null)))
            .toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.ERROR.OFFLINE');
        expect(wireGuardModeErrorKey(new ApiError(403, 'Forbidden', 'adminconsole.developer.error.inactive')))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.INACTIVE');
        expect(wireGuardModeErrorKey(new ApiError(500, 'Internal Server Error', null)))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.UNKNOWN');

        // Only a 409 mode conflict carrying a preflight report (checks array) is a conflict report.
        const report = makeReport({ error: 'openvpn_server_active' });
        expect(wireGuardConflictReport(new ApiError(409, 'Conflict', report))).toMatchObject({
            error: 'openvpn_server_active'
        });
        expect(wireGuardConflictReport(new ApiError(500, 'Internal Server Error', report))).toBeUndefined();
        expect(wireGuardConflictReport(new ApiError(409, 'Conflict', { error: 'not a report' }))).toBeUndefined();
        expect(wireGuardConflictReport({ data: report })).toBeUndefined();

        // Stale Lite-required 409s map to the backend WIREGUARD_MODE_INACTIVE key while known keys keep their mapping.
        expect(WIREGUARD_LITE_REQUIRED_ERROR_KEY).toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_MODE_INACTIVE');
        expect(developerErrorKey(new ApiError(409, 'Conflict', 'adminconsole.developer.error.wireguardModeInactive')))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_MODE_INACTIVE');
        expect(wireGuardGatedErrorKey(new ApiError(409, 'Conflict', 'adminconsole.developer.error.wireguardModeInactive')))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_MODE_INACTIVE');
        expect(wireGuardErrorKey(new ApiError(409, 'Conflict', 'adminconsole.developer.error.wireguardModeInactive')))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_MODE_INACTIVE');
        expect(wireGuardGatedErrorKey(new ApiError(409, 'Conflict', 'adminconsole.developer.error.wireguardPeerCreateFailed')))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_PEER_CREATE_FAILED');
        expect(wireGuardGatedErrorKey(new ApiError(409, 'Conflict', 'adminconsole.developer.error.wireguardLiteRequired')))
            .toBe(WIREGUARD_LITE_REQUIRED_ERROR_KEY);
        expect(wireGuardGatedErrorKey(new ApiError(409, 'Conflict', { error: 'lite required' })))
            .toBe(WIREGUARD_LITE_REQUIRED_ERROR_KEY);
        expect(wireGuardGatedErrorKey(new ApiError(0, 'timeout', undefined)))
            .toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.ERROR.OFFLINE');

        // C1 control characters are rejected like Character.isISOControl on the backend.
        expect(isValidWireGuardPeerName('bad\u0085name')).toBe(false);
        expect(isValidWireGuardPeerName('bad\u009fname')).toBe(false);
        expect(isValidWireGuardPeerName('normal-name')).toBe(true);
    });
});

describe('DeveloperWireGuardTab gating and initial status', () => {
    it('shows a gating alert and performs no API calls while Developer Mode is inactive', async () => {
        const h = setup({ active: false });
        await flush();

        expect(h.wrapper.get('.settings-wireguard-gating [role="alert"]').text())
            .toContain('WireGuard is only available while Developer Mode is active');
        expect(h.wrapper.find('.settings-wireguard-status').exists()).toBe(false);
        expect(h.wrapper.find('.settings-wireguard-peers').exists()).toBe(false);
        expect(h.developer.getWireGuardStatus).not.toHaveBeenCalled();
        expect(h.developer.getWireGuardPeers).not.toHaveBeenCalled();
        expect(h.developer.getWireGuardEndpoint).not.toHaveBeenCalled();
        expect(h.developer.getWireGuardPreflight).not.toHaveBeenCalled();

        h.state.active = true;
        await flush();
        expect(h.developer.getWireGuardStatus).toHaveBeenCalledTimes(1);
        expect(h.developer.getWireGuardPreflight).toHaveBeenCalledTimes(1);
        expect(h.developer.getWireGuardPeers).not.toHaveBeenCalled();
        expect(h.developer.getWireGuardEndpoint).not.toHaveBeenCalled();
        expect(h.wrapper.find('.settings-wireguard-gating').exists()).toBe(false);
        expect(h.wrapper.find('.settings-wireguard-status').exists()).toBe(true);
    });

    it('switches to the gating alert on a 403 inactive response and clears sensitive state', async () => {
        const h = setup({
            developerOverrides: {
                getWireGuardStatus: vi.fn()
                    .mockResolvedValueOnce({
                        data: makeStatus({
                            mode: 'LITE',
                            enabled: true,
                            serverPublicKey: PUBLIC_KEY,
                            runtime: { iface: 'wg0', service: 'active', wg: 'up', peers: 1, peerTelemetry: [] },
                            peerCount: 1
                        })
                    })
                    .mockRejectedValueOnce(new ApiError(403, 'Forbidden', 'adminconsole.developer.error.inactive')),
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_1] }))
            }
        });
        await flush();
        expect(h.wrapper.find('.settings-wireguard-status').exists()).toBe(true);

        await buttonByText(h.wrapper, 'Refresh status').trigger('click');
        await flush();
        expect(h.wrapper.find('.settings-wireguard-gating [role="alert"]').text())
            .toContain('WireGuard is only available while Developer Mode is active');
        expect(h.wrapper.find('.settings-wireguard-status').exists()).toBe(false);
        expect(h.wrapper.find('.settings-wireguard-peers').exists()).toBe(false);
    });

    it('renders status, read-only IPv6 facts, leak warning, preflight checks, endpoint and peers with telemetry', async () => {
        const telemetry = [{
            publicKey: PEER_1.publicKey,
            latestHandshakeEpochSeconds: HANDSHAKE_EPOCH,
            rxBytes: 2048,
            txBytes: 4096
        }];
        const h = setup({
            developerOverrides: {
                getWireGuardStatus: vi.fn(async () => ({
                    data: makeStatus({
                        mode: 'LITE',
                        enabled: true,
                        serverPublicKey: PUBLIC_KEY,
                        peerCount: 1,
                        lastError: 'apply_failed',
                        runtime: {
                            iface: 'wg0',
                            service: 'active',
                            wg: 'up',
                            peers: 1,
                            error: 'status-unavailable',
                            moduleAvailable: true,
                            toolsAvailable: false,
                            peerTelemetry: telemetry
                        },
                        ipv6: {
                            available: true,
                            featureEnabled: true,
                            globalAddressPresent: true,
                            forwardingEnabled: true,
                            natAvailable: false,
                            prefix: null,
                            dnsPushed: false,
                            leakWarning: true
                        }
                    })
                })),
                getWireGuardPreflight: vi.fn(async () => ({
                    data: makeReport({
                        warnings: 1,
                        requiresConfirmation: true,
                        checks: [
                            {
                                id: 'openvpn_server',
                                status: 'FAIL',
                                messageKey: 'adminconsole.developer.wireguard.check.openvpn_server',
                                value: 'active'
                            },
                            {
                                id: 'ipv6_lite_leak',
                                status: 'WARN',
                                messageKey: 'adminconsole.developer.wireguard.check.ipv6_lite_leak',
                                value: 'feature=true,global=true'
                            },
                            {
                                id: 'developer_mode',
                                status: 'PASS',
                                messageKey: 'adminconsole.developer.wireguard.check.developer_mode',
                                value: 'active'
                            }
                        ]
                    })
                })),
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_1] }))
            }
        });
        await flush();

        const statusText = h.wrapper.get('.settings-wireguard-status').text();
        expect(statusText).toContain('WireGuard server experiment');
        expect(statusText).toContain('Lite (IPv4)');
        expect(statusText).toContain('Enabled');
        expect(statusText).toContain('Yes');
        expect(statusText).toContain('active');
        expect(statusText).toContain('wg0');
        expect(statusText).toContain('up');
        expect(statusText).toContain(PUBLIC_KEY);
        expect(statusText).toContain('Starting WireGuard Lite failed; the previous state was restored.');
        expect(statusText).toContain('WireGuard runtime status is currently unavailable.');
        expect(statusText).toContain('IPv6 (read-only)');
        expect(statusText).toContain('IPv6 forwarding');
        expect(statusText).toContain('DNS pushed');
        const leak = h.wrapper.get('.settings-wireguard-status .settings-wireguard-leak-warning');
        expect(leak.attributes('role')).toBe('alert');
        expect(leak.text()).toContain('IPv6 leak warning');
        expect(leak.text()).toContain('not tunneled');

        const preflight = h.wrapper.get('.settings-wireguard-preflight');
        expect(preflight.get('table caption').text()).toBe('Preflight checks for target mode Lite');
        const headers = preflight.findAll('thead th');
        expect(headers.map((header) => header.text())).toEqual(['Status', 'Check', 'Measured value']);
        expect(headers.every((header) => header.attributes('scope') === 'col')).toBe(true);
        const rows = preflight.findAll('tbody tr');
        expect(rows).toHaveLength(3);
        expect(rows[0].text()).toContain('Failed');
        expect(rows[0].text()).toContain('The eBlocker Mobile OpenVPN server must be disabled before WireGuard Lite can start.');
        expect(rows[0].text()).toContain('active');
        expect(rows[1].text()).toContain('Warning');
        expect(rows[1].text()).toContain('Lite is IPv4-only');
        expect(rows[2].text()).toContain('Passed');
        expect(preflight.get('.settings-wireguard-preflight-summary').text())
            .toContain('Preflight passed with 1 warning(s) that require confirmation.');

        const endpoint = h.wrapper.get('.settings-wireguard-endpoint');
        expect((endpoint.get('input[name="wireguardEndpointHost"]').element as HTMLInputElement).value).toBe('vpn.example.com');
        expect((endpoint.get('select[name="wireguardEndpointType"]').element as HTMLSelectElement).value).toBe('FIXED_IP');
        expect(endpoint.text()).toContain('51820 / UDP (fixed)');

        const peers = h.wrapper.get('.settings-wireguard-peers');
        expect(peers.get('table caption').text()).toBe('WireGuard peers (1)');
        const peerHeaders = peers.findAll('thead th');
        expect(peerHeaders.map((header) => header.text())).toEqual([
            'Name', 'IPv4 address', 'Public key', 'Latest handshake', 'RX / TX', 'LAN access', 'Actions'
        ]);
        expect(peerHeaders.every((header) => header.attributes('scope') === 'col')).toBe(true);
        const peerRow = peers.get('tbody tr');
        expect(peerRow.text()).toContain('laptop-alice');
        expect(peerRow.text()).toContain('10.13.13.2/32');
        expect(peerRow.text()).toContain('peer-key-1');
        expect(peerRow.text()).toContain('2026');
        expect(peerRow.text()).toContain('2.0 KiB / 4.0 KiB');
        const lanToggle = peerRow.get('input[type="checkbox"]');
        expect(lanToggle.attributes('aria-label')).toBe('Allow LAN access for laptop-alice');
        expect((lanToggle.element as HTMLInputElement).checked).toBe(false);
        expect(buttonByText(peers, 'Download config').attributes('disabled')).toBeUndefined();

        expect(h.wrapper.get('[data-testid="wireguard-apply-mode"]').attributes('disabled')).toBeDefined();

        await h.wrapper.get('[data-testid="wireguard-run-preflight"]').trigger('click');
        await flush();
        expect(h.developer.getWireGuardPreflight).toHaveBeenCalledTimes(2);
        expect(document.activeElement).toBe(h.wrapper.get('.settings-wireguard-preflight-summary').element);

        await buttonByText(h.wrapper, 'Refresh status').trigger('click');
        await flush();
        expect(h.developer.getWireGuardStatus).toHaveBeenCalledTimes(2);
        expect(h.developer.getWireGuardPeers).toHaveBeenCalledTimes(2);
    });

    it('shows offline errors with retry and hides a failed endpoint load until retry succeeds', async () => {
        const statusMock = vi.fn()
            .mockRejectedValueOnce(new ApiError(0, 'timeout', undefined))
            .mockResolvedValueOnce({ data: makeStatus({ mode: 'LITE', enabled: true, runtime: { service: 'active', wg: 'up' } }) });
        const endpointMock = vi.fn()
            .mockRejectedValueOnce('ADMINCONSOLE.DEVELOPER.ERROR.UNKNOWN')
            .mockResolvedValueOnce({ data: { type: 'DYN_DNS', host: 'retry.example.com' } });
        const peersMock = vi.fn()
            .mockRejectedValueOnce(new ApiError(500, 'Internal Server Error', null))
            .mockResolvedValueOnce({ data: [] });
        const h = setup({
            developerOverrides: {
                getWireGuardStatus: statusMock,
                getWireGuardEndpoint: endpointMock,
                getWireGuardPeers: peersMock
            }
        });
        await flush();

        expect(h.wrapper.get('.settings-wireguard-status [role="alert"]').text())
            .toContain('The request failed. The eBlocker may be unreachable or the request timed out.');
        await buttonByText(h.wrapper.get('.settings-wireguard-status'), 'Try again').trigger('click');
        await flush();
        expect(h.wrapper.get('.settings-wireguard-status').text()).toContain('Lite (IPv4)');
        expect(h.wrapper.find('.settings-wireguard-status .settings-wireguard-alert').exists()).toBe(false);

        const endpoint = h.wrapper.get('.settings-wireguard-endpoint');
        expect(endpoint.get('[role="alert"]').text()).toContain('Developer Mode request failed');
        expect(endpoint.find('form').exists()).toBe(false);
        await buttonByText(endpoint, 'Try again').trigger('click');
        await flush();
        expect(endpoint.find('form').exists()).toBe(true);
        expect((endpoint.get('input[name="wireguardEndpointHost"]').element as HTMLInputElement).value).toBe('retry.example.com');

        const peers = h.wrapper.get('.settings-wireguard-peers');
        expect(peers.get('[role="alert"]').text()).toContain('Developer Mode request failed');
        await buttonByText(peers, 'Try again').trigger('click');
        await flush();
        expect(peers.text()).toContain('No peers yet');
        expect(h.developer.getWireGuardStatus).toHaveBeenCalledTimes(2);
        expect(h.developer.getWireGuardEndpoint).toHaveBeenCalledTimes(2);
        expect(h.developer.getWireGuardPeers).toHaveBeenCalledTimes(2);
    });
});

describe('DeveloperWireGuardTab mode switch and preflight', () => {
    it('requires preflight and confirmation before applying LITE and keeps AUS on cancel', async () => {
        const h = setup({
            developerOverrides: {
                getWireGuardStatus: vi.fn(async () => ({ data: makeStatus({ mode: 'AUS', enabled: false }) })),
                getWireGuardPreflight: vi.fn(async () => ({
                    data: makeReport({ warnings: 1, requiresConfirmation: true })
                }))
            },
            confirm: vi.fn()
                .mockRejectedValueOnce('cancel')
                .mockResolvedValueOnce(true as const)
        });
        await flush();
        expect(h.developer.getWireGuardPreflight).toHaveBeenCalledTimes(1);

        const applyButton = h.wrapper.get('[data-testid="wireguard-apply-mode"]');
        expect(applyButton.attributes('disabled')).toBeDefined();
        await h.wrapper.get('input[name="wireguardMode"][value="LITE"]').setValue();
        await settle();
        expect(h.wrapper.get('[data-testid="wireguard-apply-mode"]').attributes('disabled')).toBeUndefined();
        expect(h.wrapper.get('.settings-wireguard-mode .settings-wireguard-leak-warning').attributes('role')).toBe('alert');
        expect(h.wrapper.get('.settings-wireguard-mode .settings-wireguard-leak-warning').text())
            .toContain('IPv6 leak warning');

        await h.wrapper.get('[data-testid="wireguard-apply-mode"]').trigger('click');
        await flush();
        expect(h.developer.getWireGuardPreflight).toHaveBeenCalledTimes(2);
        expect(h.confirm).toHaveBeenCalledTimes(1);
        expect(h.confirm.mock.calls[0][0]).toMatchObject({
            titleKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.CONFIRM.LITE_TITLE',
            textKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.CONFIRM.LITE_TEXT',
            textParams: { count: 1 },
            additionalTextKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.IPV6_WARNING',
            okKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.CONFIRM.OK',
            cancelKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.CONFIRM.CANCEL'
        });
        expect(h.developer.setWireGuardMode).not.toHaveBeenCalled();
        expect((h.wrapper.get('input[name="wireguardMode"][value="LITE"]').element as HTMLInputElement).checked).toBe(true);
        expect(h.wrapper.get('.settings-wireguard-status').text()).toContain('Off (AUS)');
        expect(h.developer.getWireGuardStatus).toHaveBeenCalledTimes(1);

        await h.wrapper.get('[data-testid="wireguard-apply-mode"]').trigger('click');
        await flush();
        expect(h.developer.setWireGuardMode).toHaveBeenCalledTimes(1);
        expect(h.developer.setWireGuardMode).toHaveBeenCalledWith('LITE', true);
        expect(h.wrapper.get('.settings-wireguard-status').text()).toContain('Lite (IPv4)');
        expect(h.wrapper.get('.settings-wireguard-status').text()).toContain('Enabled');
        expect(h.wrapper.get('.settings-wireguard-status').text()).toContain('Yes');
        expect(h.wrapper.get('.settings-wireguard-status [role="status"]').text()).toContain('Mode set to Lite (IPv4).');
        expect(h.notifications.info).toHaveBeenCalledWith(
            'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.APPLIED',
            { mode: 'Lite (IPv4)' }
        );
        expect((h.wrapper.get('input[name="wireguardMode"][value="LITE"]').element as HTMLInputElement).checked).toBe(true);
        expect(h.wrapper.get('[data-testid="wireguard-apply-mode"]').attributes('disabled')).toBeDefined();
        expect(document.activeElement).toBe(h.wrapper.get('#wireguard-status-title').element);
    });

    it('blocks LITE apply without dialog when the preflight report is blocked', async () => {
        const h = setup({
            developerOverrides: {
                getWireGuardPreflight: vi.fn(async () => ({
                    data: makeReport({
                        blocked: true,
                        passed: false,
                        warnings: 1,
                        checks: [
                            {
                                id: 'openvpn_server',
                                status: 'FAIL',
                                messageKey: 'adminconsole.developer.wireguard.check.openvpn_server',
                                value: 'active'
                            }
                        ]
                    })
                }))
            }
        });
        await flush();
        await h.wrapper.get('input[name="wireguardMode"][value="LITE"]').setValue();
        await settle();
        await h.wrapper.get('[data-testid="wireguard-apply-mode"]').trigger('click');
        await flush();

        expect(h.confirm).not.toHaveBeenCalled();
        expect(h.developer.setWireGuardMode).not.toHaveBeenCalled();
        const alert = h.wrapper.get('.settings-wireguard-mode [role="alert"]');
        expect(alert.text()).toContain('Preflight blocked the change');
        expect(document.activeElement).toBe(alert.element);
        expect(h.wrapper.get('.settings-wireguard-status').text()).toContain('Off (AUS)');
        expect(h.notifications.error).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.WIREGUARD.CONFLICT.PREFLIGHT_FAILED');
    });

    it('maps a 409 mode conflict to a clear error, updates the preflight checks and never shows a false state', async () => {
        const conflictReport = makeReport({
            blocked: true,
            passed: false,
            warnings: 1,
            error: 'openvpn_server_active',
            checks: [
                {
                    id: 'openvpn_server',
                    status: 'FAIL',
                    messageKey: 'adminconsole.developer.wireguard.check.openvpn_server',
                    value: 'active'
                }
            ]
        });
        const h = setup({
            developerOverrides: {
                getWireGuardPreflight: vi.fn()
                    .mockResolvedValueOnce({ data: makeReport({ warnings: 0 }) })
                    .mockResolvedValueOnce({ data: makeReport({ warnings: 0, checks: [] }) }),
                setWireGuardMode: vi.fn(async () => {
                    throw new ApiError(409, 'Conflict', conflictReport);
                })
            }
        });
        await flush();
        await h.wrapper.get('input[name="wireguardMode"][value="LITE"]').setValue();
        await settle();
        await h.wrapper.get('[data-testid="wireguard-apply-mode"]').trigger('click');
        await flush();

        expect(h.confirm).toHaveBeenCalledTimes(1);
        expect(h.developer.setWireGuardMode).toHaveBeenCalledWith('LITE', true);
        const alert = h.wrapper.get('.settings-wireguard-mode [role="alert"]');
        expect(alert.text()).toContain('The eBlocker Mobile OpenVPN server is active');
        expect(document.activeElement).toBe(alert.element);
        expect(h.wrapper.get('.settings-wireguard-status').text()).toContain('Off (AUS)');
        expect((h.wrapper.get('input[name="wireguardMode"][value="LITE"]').element as HTMLInputElement).checked).toBe(true);
        await flush();
        expect(h.wrapper.get('.settings-wireguard-preflight').text()).toContain('The eBlocker Mobile OpenVPN server must be disabled');
        expect(h.notifications.error).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.WIREGUARD.CONFLICT.OPENVPN_SERVER_ACTIVE');
    });

    it('confirms switching LITE back to AUS with a danger dialog and does not fetch preflight', async () => {
        const h = setup({
            developerOverrides: {
                getWireGuardStatus: vi.fn(async () => ({
                    data: makeStatus({
                        mode: 'LITE',
                        enabled: true,
                        runtime: { service: 'active', wg: 'up' }
                    })
                })),
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_1] }))
            }
        });
        await flush();
        const initialPreflightCalls = h.developer.getWireGuardPreflight.mock.calls.length;
        await h.wrapper.get('input[name="wireguardMode"][value="AUS"]').setValue();
        await settle();
        await h.wrapper.get('[data-testid="wireguard-apply-mode"]').trigger('click');
        await flush();

        expect(h.developer.getWireGuardPreflight).toHaveBeenCalledTimes(initialPreflightCalls);
        expect(h.confirm).toHaveBeenCalledWith(expect.objectContaining({
            titleKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.CONFIRM.AUS_TITLE',
            textKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.CONFIRM.AUS_TEXT',
            danger: true
        }));
        expect(h.developer.setWireGuardMode).toHaveBeenCalledWith('AUS', false);
        expect(h.wrapper.get('.settings-wireguard-status').text()).toContain('Off (AUS)');
        expect(h.wrapper.get('.settings-wireguard-status').text()).toContain('No');
        expect(h.wrapper.find('.settings-wireguard-endpoint input[name="wireguardEndpointHost"]').exists()).toBe(false);
        expect(h.wrapper.get('.settings-wireguard-endpoint [data-testid="wireguard-endpoint-gated"]').text())
            .toContain('Enable WireGuard Lite to manage the server endpoint and peers.');
        expect(h.wrapper.find('.settings-wireguard-peers tbody').exists()).toBe(false);
        expect(h.wrapper.find('.settings-wireguard-peers [data-testid="wireguard-peers-gated"]').exists()).toBe(true);
    });

    it('shows the gating state when mode apply fails with 403 inactive', async () => {
        const h = setup({
            developerOverrides: {
                setWireGuardMode: vi.fn(async () => {
                    throw new ApiError(403, 'Forbidden', 'adminconsole.developer.error.inactive');
                })
            }
        });
        await flush();
        await h.wrapper.get('input[name="wireguardMode"][value="LITE"]').setValue();
        await settle();
        await h.wrapper.get('[data-testid="wireguard-apply-mode"]').trigger('click');
        await flush();
        expect(h.wrapper.find('.settings-wireguard-gating [role="alert"]').exists()).toBe(true);
        expect(h.wrapper.find('.settings-wireguard-status').exists()).toBe(false);
    });
});

describe('DeveloperWireGuardTab endpoint', () => {
    it('saves valid hosts, supports EBLOCKER_DYN_DNS and blocks invalid input locally', async () => {
        const h = setup({ mode: 'LITE' });
        await flush();
        const endpoint = h.wrapper.get('.settings-wireguard-endpoint');

        await endpoint.get('input[name="wireguardEndpointHost"]').setValue('http://vpn.example.com');
        await endpoint.get('form').trigger('submit');
        await flush();
        expect(h.developer.setWireGuardEndpoint).not.toHaveBeenCalled();
        expect(endpoint.get('[role="alert"]').text()).toContain('Enter a valid IPv4 address or bare DNS name');
        expect(endpoint.get('input[name="wireguardEndpointHost"]').attributes('aria-invalid')).toBe('true');
        expect(document.activeElement).toBe(endpoint.get('#wireguard-endpoint-host-error').element);

        await endpoint.get('input[name="wireguardEndpointHost"]').setValue('vpn2.example.com');
        await endpoint.get('select[name="wireguardEndpointType"]').setValue('DYN_DNS');
        await endpoint.get('form').trigger('submit');
        await flush();
        expect(h.developer.setWireGuardEndpoint).toHaveBeenCalledWith({ type: 'DYN_DNS', host: 'vpn2.example.com' });
        expect(endpoint.get('.settings-success-text').text()).toBe('Endpoint saved.');
        expect(endpoint.get('.settings-success-text').attributes('role')).toBe('status');
        expect(h.notifications.info).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.WIREGUARD.ENDPOINT.SAVED');

        await endpoint.get('select[name="wireguardEndpointType"]').setValue('EBLOCKER_DYN_DNS');
        await settle();
        expect(endpoint.find('input[name="wireguardEndpointHost"]').exists()).toBe(false);
        expect(endpoint.text()).toContain('The eBlocker DynDNS hostname is used automatically');
        await endpoint.get('form').trigger('submit');
        await flush();
        expect(h.developer.setWireGuardEndpoint).toHaveBeenLastCalledWith({ type: 'EBLOCKER_DYN_DNS', host: null });
    });

    it('shows the mapped backend error and notification when saving the endpoint fails', async () => {
        const h = setup({
            mode: 'LITE',
            developerOverrides: {
                setWireGuardEndpoint: vi.fn(async () => {
                    throw 'ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_INVALID_ENDPOINT';
                })
            }
        });
        await flush();
        const endpoint = h.wrapper.get('.settings-wireguard-endpoint');
        await endpoint.get('input[name="wireguardEndpointHost"]').setValue('valid.example.com');
        await endpoint.get('form').trigger('submit');
        await flush();
        const alert = endpoint.get('[role="alert"]');
        expect(alert.text()).toContain('Invalid WireGuard endpoint.');
        expect(document.activeElement).toBe(alert.element);
        expect(h.notifications.error).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_INVALID_ENDPOINT');
    });
});

describe('DeveloperWireGuardTab peers, client config and QR', () => {
    it('validates peer names, creates a peer and refreshes status without logging secrets', async () => {
        const h = setup({ mode: 'LITE' });
        await flush();
        const peers = h.wrapper.get('.settings-wireguard-peers');
        expect(peers.text()).toContain('No peers yet');

        await peers.get('form').trigger('submit');
        await flush();
        expect(h.developer.createWireGuardPeer).not.toHaveBeenCalled();
        expect(h.wrapper.get('#wireguard-peer-name-error').text()).toBe('Enter a peer name.');

        await peers.get('input[name="wireguardPeerName"]').setValue('bad\u0007name');
        await peers.get('form').trigger('submit');
        await flush();
        expect(h.developer.createWireGuardPeer).not.toHaveBeenCalled();
        expect(h.wrapper.get('#wireguard-peer-name-error').text()).toContain('at most 64 characters');

        await peers.get('input[name="wireguardPeerName"]').setValue('  tablet-bob  ');
        await peers.get('form').trigger('submit');
        await flush();
        expect(h.developer.createWireGuardPeer).toHaveBeenCalledWith('tablet-bob');
        expect(peers.get('table caption').text()).toBe('WireGuard peers (1)');
        expect(peers.get('tbody tr').text()).toContain('tablet-bob');
        expect(peers.get('tbody tr').text()).toContain('10.13.13.3/32');
        expect((peers.get('input[name="wireguardPeerName"]').element as HTMLInputElement).value).toBe('');
        expect(peers.get('[role="status"]').text()).toContain('Peer "tablet-bob" created with address 10.13.13.3/32.');
        expect(h.notifications.info).toHaveBeenCalledWith(
            'ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.CREATED',
            { name: 'tablet-bob', ip: '10.13.13.3/32' }
        );
        expect(h.developer.getWireGuardStatus).toHaveBeenCalledTimes(2);

        h.developer.createWireGuardPeer.mockRejectedValueOnce('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_PEER_CREATE_FAILED');
        await peers.get('input[name="wireguardPeerName"]').setValue('second');
        await peers.get('form').trigger('submit');
        await flush();
        expect(peers.get('.settings-wireguard-alert[role="alert"]').text())
            .toContain('The WireGuard peer could not be created.');
        expect(h.notifications.error).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_PEER_CREATE_FAILED');
    });

    it('deletes a peer only after confirmation and keeps the row on failure', async () => {
        const h = setup({
            mode: 'LITE',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_1] }))
            },
            confirm: vi.fn()
                .mockRejectedValueOnce('cancel')
                .mockResolvedValueOnce(true as const)
                .mockResolvedValueOnce(true as const)
        });
        await flush();
        const peers = h.wrapper.get('.settings-wireguard-peers');

        await buttonByText(peers, 'Delete').trigger('click');
        await flush();
        expect(h.confirm).toHaveBeenCalledWith(expect.objectContaining({
            titleKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.DELETE_CONFIRM.TITLE',
            textKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.DELETE_CONFIRM.TEXT',
            textParams: { name: 'laptop-alice' },
            okKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.DELETE_CONFIRM.OK',
            cancelKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.DELETE_CONFIRM.CANCEL',
            danger: true
        }));
        expect(h.developer.deleteWireGuardPeer).not.toHaveBeenCalled();
        expect(peers.find('tbody tr').exists()).toBe(true);

        await buttonByText(peers, 'Delete').trigger('click');
        await flush();
        expect(h.developer.deleteWireGuardPeer).toHaveBeenCalledWith(1);
        expect(peers.find('tbody tr').exists()).toBe(false);
        expect(peers.text()).toContain('No peers yet');
        expect(h.notifications.info).toHaveBeenCalledWith(
            'ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.DELETED',
            { name: 'laptop-alice' }
        );

        h.developer.getWireGuardPeers.mockResolvedValueOnce({ data: [PEER_1] });
        await buttonByText(h.wrapper, 'Refresh status').trigger('click');
        await flush();
        h.developer.deleteWireGuardPeer.mockRejectedValueOnce('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_PEER_DELETE_FAILED');
        await buttonByText(h.wrapper.get('.settings-wireguard-peers'), 'Delete').trigger('click');
        await flush();
        expect(h.wrapper.get('.settings-wireguard-peers .settings-wireguard-alert[role="alert"]').text())
            .toContain('The WireGuard peer could not be deleted.');
        expect(h.wrapper.find('.settings-wireguard-peers tbody tr').exists()).toBe(true);
    });

    it('toggles LAN access through the API and reverts the checkbox on failure', async () => {
        const h = setup({
            mode: 'LITE',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_1] }))
            }
        });
        await flush();
        const toggle = () => h.wrapper.get('.settings-wireguard-peers input[type="checkbox"]');
        expect((toggle().element as HTMLInputElement).checked).toBe(false);

        await toggle().setValue(true);
        await flush();
        expect(h.developer.setWireGuardPeerLanAccess).toHaveBeenCalledWith(1, true);
        expect((toggle().element as HTMLInputElement).checked).toBe(true);
        expect(h.notifications.info).toHaveBeenCalledWith(
            'ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.LAN_ACCESS_SAVED',
            { name: 'laptop-alice' }
        );
        expect(h.wrapper.get('.settings-wireguard-peers [role="status"]').text())
            .toContain('LAN access updated for "laptop-alice".');

        h.developer.setWireGuardPeerLanAccess.mockRejectedValueOnce('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_PEER_UPDATE_FAILED');
        await toggle().setValue(false);
        await flush();
        expect(h.developer.setWireGuardPeerLanAccess).toHaveBeenLastCalledWith(1, false);
        expect((toggle().element as HTMLInputElement).checked).toBe(true);
        expect(h.wrapper.get('.settings-wireguard-peers .settings-wireguard-alert[role="alert"]').text())
            .toContain('The WireGuard peer could not be updated.');
        expect(h.notifications.error).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_PEER_UPDATE_FAILED');
    });

    it('downloads the client config as a blob without keeping the secret in the DOM or logs', async () => {
        let resolveConfig: ((value: { data: { peerId: number; configuration: string } }) => void) | undefined;
        const deferred = new Promise<{ data: { peerId: number; configuration: string } }>((resolve) => {
            resolveConfig = resolve;
        });
        const h = setup({
            mode: 'LITE',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_1] })),
                getWireGuardClientConfig: vi.fn(() => deferred)
            }
        });
        await flush();
        const downloadButton = buttonByText(h.wrapper.get('.settings-wireguard-peers'), 'Download config');
        await downloadButton.trigger('click');
        await settle();
        expect(h.developer.getWireGuardClientConfig).toHaveBeenCalledWith(1);
        expect(downloadButton.text()).toBe('Preparing config...');
        expect(downloadButton.attributes('disabled')).toBeDefined();
        expect(h.triggerDownload).not.toHaveBeenCalled();

        resolveConfig!({ data: { peerId: 1, configuration: SECRET_CONFIG } });
        await flush();
        expect(h.triggerDownload).toHaveBeenCalledTimes(1);
        const [blob, contentType, filename] = h.triggerDownload.mock.calls[0];
        expect(blob).toBeInstanceOf(Blob);
        expect(await (blob as Blob).text()).toBe(SECRET_CONFIG);
        expect(contentType).toBe('text/plain');
        expect(filename).toBe('wireguard-1.conf');
        expect(h.wrapper.text()).not.toContain('SYNTHETIC-PRIVATE-KEY');
        expect(h.wrapper.html()).not.toContain('SYNTHETIC-PRIVATE-KEY');
        expect(JSON.stringify(h.logger.warn.mock.calls)).not.toContain('SYNTHETIC-PRIVATE-KEY');
        expect(h.notifications.info).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.CONFIG_DOWNLOADED');
        expect(h.wrapper.get('.settings-wireguard-peers [role="status"]').text())
            .toContain('Client configuration downloaded');

        h.developer.getWireGuardClientConfig.mockResolvedValueOnce({ data: { peerId: 1, configuration: '' } });
        await buttonByText(h.wrapper.get('.settings-wireguard-peers'), 'Download config').trigger('click');
        await flush();
        expect(h.wrapper.get('.settings-wireguard-peers .settings-wireguard-alert[role="alert"]').text())
            .toContain('The WireGuard client configuration is not available.');
    });

    it('shows the QR code only on demand, focuses its heading, revokes the URL on close and unmount', async () => {
        createObjectURL
            .mockReturnValueOnce('blob:wireguard-qr-1')
            .mockReturnValueOnce('blob:wireguard-qr-2');
        const h = setup({
            mode: 'LITE',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_1, PEER_2] }))
            }
        });
        await flush();
        const peers = h.wrapper.get('.settings-wireguard-peers');
        expect(h.wrapper.find('.settings-wireguard-qr').exists()).toBe(false);
        expect(h.developer.getWireGuardPeerQrCode).not.toHaveBeenCalled();

        const qrButtons = peers.findAll('tbody tr').map((row) => buttonByText(row, 'Show QR code'));
        await qrButtons[0].trigger('click');
        await flush();
        expect(h.developer.getWireGuardPeerQrCode).toHaveBeenCalledWith(1);
        expect(createObjectURL).toHaveBeenCalledTimes(1);
        const qrBox = h.wrapper.get('.settings-wireguard-qr');
        expect(qrBox.get('[role="alert"]').text()).toContain('QR code contains the peer private key');
        const image = qrBox.get('img');
        expect(image.attributes('src')).toBe('blob:wireguard-qr-1');
        expect(image.attributes('alt')).toBe('WireGuard client configuration QR code for laptop-alice');
        expect(qrBox.get('h5').attributes('tabindex')).toBe('-1');
        expect(document.activeElement).toBe(qrBox.get('h5').element);

        await buttonByText(qrBox, 'Hide QR code').trigger('click');
        await settle();
        expect(revokeObjectURL).toHaveBeenCalledWith('blob:wireguard-qr-1');
        expect(h.wrapper.find('.settings-wireguard-qr').exists()).toBe(false);

        await qrButtons[1].trigger('click');
        await flush();
        expect(h.wrapper.get('.settings-wireguard-qr img').attributes('src')).toBe('blob:wireguard-qr-2');
        h.wrapper.unmount();
        await settle();
        expect(revokeObjectURL).toHaveBeenCalledWith('blob:wireguard-qr-2');

        const failing = setup({
            mode: 'LITE',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_1] })),
                getWireGuardPeerQrCode: vi.fn(async () => {
                    throw 'ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_CLIENT_CONFIG_UNAVAILABLE';
                })
            }
        });
        await flush();
        await buttonByText(failing.wrapper.get('.settings-wireguard-peers'), 'Show QR code').trigger('click');
        await flush();
        expect(failing.wrapper.find('.settings-wireguard-qr').exists()).toBe(false);
        expect(failing.wrapper.get('.settings-wireguard-peers .settings-wireguard-alert[role="alert"]').text())
            .toContain('The WireGuard client configuration is not available.');
        expect(failing.notifications.error).toHaveBeenCalledWith(
            'ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_CLIENT_CONFIG_UNAVAILABLE'
        );
    });
});

describe('DeveloperWireGuardTab reset and German localization', () => {
    it('resets WireGuard data only after confirmation, clears QR and resets local state', async () => {
        const h = setup({
            mode: 'LITE',
            developerOverrides: {
                getWireGuardStatus: vi.fn(async () => ({
                    data: makeStatus({
                        mode: 'LITE',
                        enabled: true,
                        runtime: { service: 'active', wg: 'up', peers: 1 },
                        peerCount: 1
                    })
                })),
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_1] }))
            },
            confirm: vi.fn()
                .mockRejectedValueOnce('cancel')
                .mockResolvedValueOnce(true as const)
        });
        await flush();
        await buttonByText(h.wrapper.get('.settings-wireguard-peers'), 'Show QR code').trigger('click');
        await flush();
        expect(h.wrapper.find('.settings-wireguard-qr').exists()).toBe(true);

        await h.wrapper.get('[data-testid="wireguard-reset"]').trigger('click');
        await flush();
        expect(h.confirm).toHaveBeenCalledWith(expect.objectContaining({
            titleKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.RESET.CONFIRM.TITLE',
            textKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.RESET.CONFIRM.TEXT',
            okKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.RESET.CONFIRM.OK',
            cancelKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.RESET.CONFIRM.CANCEL',
            danger: true
        }));
        expect(h.developer.resetWireGuard).not.toHaveBeenCalled();
        expect(h.wrapper.find('.settings-wireguard-qr').exists()).toBe(true);

        await h.wrapper.get('[data-testid="wireguard-reset"]').trigger('click');
        await flush();
        expect(h.developer.resetWireGuard).toHaveBeenCalledTimes(1);
        expect(revokeObjectURL).toHaveBeenCalledWith('blob:wireguard-qr');
        expect(h.wrapper.find('.settings-wireguard-qr').exists()).toBe(false);
        expect(h.wrapper.get('.settings-wireguard-status').text()).toContain('Off (AUS)');
        expect(h.wrapper.get('.settings-wireguard-peers [data-testid="wireguard-peers-gated"]').text())
            .toContain('Enable WireGuard Lite to manage the server endpoint and peers.');
        expect(h.wrapper.find('.settings-wireguard-endpoint [data-testid="wireguard-endpoint-gated"]').exists()).toBe(true);
        expect(h.wrapper.find('.settings-wireguard-peers tbody').exists()).toBe(false);
        expect(h.wrapper.find('.settings-wireguard-endpoint input[name="wireguardEndpointHost"]').exists()).toBe(false);
        const notice = h.wrapper.get('.settings-wireguard-reset [role="status"]');
        expect(notice.text()).toBe('WireGuard data was reset.');
        expect(document.activeElement).toBe(notice.element);
        expect(h.notifications.info).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.WIREGUARD.RESET.DONE');

        const failing = setup({
            mode: 'LITE',
            developerOverrides: {
                resetWireGuard: vi.fn(async () => {
                    throw new ApiError(500, 'Internal Server Error', null);
                })
            }
        });
        await flush();
        await failing.wrapper.get('[data-testid="wireguard-reset"]').trigger('click');
        await flush();
        const alert = failing.wrapper.get('.settings-wireguard-reset [role="alert"]');
        expect(alert.text()).toContain('Developer Mode request failed');
        expect(document.activeElement).toBe(alert.element);
        expect(failing.wrapper.find('.settings-wireguard-reset [role="status"]').exists()).toBe(false);
    });

    it('renders German strings, labels, headings and warnings with parity', async () => {
        const h = setup({
            language: 'de',
            mode: 'LITE',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_1] }))
            }
        });
        await flush();
        const root = h.wrapper;
        expect(root.get('.settings-wireguard-status h4').text()).toBe('WireGuard-Server-Experiment');
        expect(root.get('.settings-wireguard-status h5').text()).toBe('Laufzeitstatus');
        expect(root.get('.settings-wireguard-status').text()).toContain('Lite (IPv4)');
        expect(root.get('.settings-wireguard-status').text()).toContain('Ja');
        expect(root.get('.settings-wireguard-status').text()).toContain('IPv6 (nur lesend)');
        expect(root.get('#wireguard-mode-title').text()).toBe('Modus und Vorprüfung');
        const legend = root.get('.settings-wireguard-mode-fieldset legend').text();
        expect(legend).toBe('Experimentmodus');
        const modeOptions = root.findAll('.settings-wireguard-mode-option');
        expect(modeOptions[0].text()).toContain('Aus (AUS)');
        expect(modeOptions[1].text()).toContain('Lite (nur IPv4)');
        expect(root.get('.settings-wireguard-mode').text()).toContain('Der Full-Modus');

        const leak = root.get('.settings-wireguard-mode .settings-wireguard-leak-warning');
        expect(leak.attributes('role')).toBe('alert');
        expect(leak.text()).toContain('Warnung vor IPv6-Leck');
        expect(leak.text()).toContain('den Tunnel');
        expect(leak.text()).not.toContain('das Tunnel');
        expect(root.get('.settings-wireguard-preflight').text())
            .toContain('Nur lesende Prüfungen für den Start von WireGuard Lite');
        expect(root.get('.settings-wireguard-preflight tbody tr').text()).toContain('Bestanden');
        expect(root.get('.settings-wireguard-endpoint').text()).toContain('Server-Endpunkt');
        expect(buttonByText(root, 'Endpunkt speichern').text()).toBe('Endpunkt speichern');
        expect(root.get('.settings-wireguard-peers').text()).toContain('WireGuard-Peers (1)');
        expect(root.get('.settings-wireguard-peers input[type="checkbox"]').attributes('aria-label'))
            .toBe('LAN-Zugriff für laptop-alice erlauben');
        expect(root.get('.settings-wireguard-reset').text()).toContain('Gefahrenbereich');
        expect(buttonByText(root, 'WireGuard-Daten zurücksetzen')).toBeDefined();
    });
});

describe('DeveloperWireGuardTab review fixes and AUS gating alignment', () => {
    it('maps mode-apply network/timeout errors to the offline message', async () => {
        const h = setup({
            developerOverrides: {
                setWireGuardMode: vi.fn(async () => {
                    throw new ApiError(0, 'timeout', undefined);
                })
            }
        });
        await flush();
        await h.wrapper.get('input[name="wireguardMode"][value="LITE"]').setValue();
        await settle();
        await h.wrapper.get('[data-testid="wireguard-apply-mode"]').trigger('click');
        await flush();

        const alert = h.wrapper.get('.settings-wireguard-mode [role="alert"]');
        expect(alert.text()).toBe('The request failed. The eBlocker may be unreachable or the request timed out.');
        expect(h.notifications.error).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.WIREGUARD.ERROR.OFFLINE');
        expect(h.wrapper.get('.settings-wireguard-status').text()).toContain('Off (AUS)');
        expect(document.activeElement).toBe(alert.element);
    });

    it('does not create or leak a QR object URL or download when the request resolves after unmount', async () => {
        let resolveQr: ((value: Blob) => void) | undefined;
        const qrDeferred = new Promise<Blob>((resolve) => {
            resolveQr = resolve;
        });
        const qrSetup = setup({
            mode: 'LITE',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_1] })),
                getWireGuardPeerQrCode: vi.fn(() => qrDeferred)
            }
        });
        await flush();
        await buttonByText(qrSetup.wrapper.get('.settings-wireguard-peers'), 'Show QR code').trigger('click');
        await settle();
        expect(qrSetup.developer.getWireGuardPeerQrCode).toHaveBeenCalledWith(1);
        qrSetup.wrapper.unmount();
        await settle();
        resolveQr!(new Blob(['late-qr'], { type: 'image/png' }));
        await flush();
        expect(createObjectURL).not.toHaveBeenCalled();
        expect(revokeObjectURL).not.toHaveBeenCalled();
        expect(qrSetup.wrapper.find('.settings-wireguard-qr').exists()).toBe(false);

        let resolveConfig: ((value: { data: { peerId: number; configuration: string } }) => void) | undefined;
        const configDeferred = new Promise<{ data: { peerId: number; configuration: string } }>((resolve) => {
            resolveConfig = resolve;
        });
        const configSetup = setup({
            mode: 'LITE',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_1] })),
                getWireGuardClientConfig: vi.fn(() => configDeferred)
            }
        });
        await flush();
        await buttonByText(configSetup.wrapper.get('.settings-wireguard-peers'), 'Download config').trigger('click');
        await settle();
        expect(configSetup.developer.getWireGuardClientConfig).toHaveBeenCalledWith(1);
        configSetup.wrapper.unmount();
        await settle();
        resolveConfig!({ data: { peerId: 1, configuration: SECRET_CONFIG } });
        await flush();
        expect(configSetup.triggerDownload).not.toHaveBeenCalled();
        expect(configSetup.notifications.error).not.toHaveBeenCalled();
    });

    it('does not overwrite the preflight report with a non-conflict object error', async () => {
        const h = setup({
            developerOverrides: {
                getWireGuardPreflight: vi.fn(async () => ({ data: makeReport({ warnings: 0 }) })),
                setWireGuardMode: vi.fn(async () => {
                    throw new ApiError(500, 'Internal Server Error', { error: 'boom' });
                })
            }
        });
        await flush();
        expect(h.wrapper.get('.settings-wireguard-preflight tbody').findAll('tr')).toHaveLength(3);
        await h.wrapper.get('input[name="wireguardMode"][value="LITE"]').setValue();
        await settle();
        await h.wrapper.get('[data-testid="wireguard-apply-mode"]').trigger('click');
        await flush();

        expect(h.wrapper.get('.settings-wireguard-mode [role="alert"]').text())
            .toContain('Developer Mode request failed');
        expect(h.wrapper.get('.settings-wireguard-preflight tbody').findAll('tr')).toHaveLength(3);
        expect(h.wrapper.get('.settings-wireguard-preflight-summary').text()).toBe('Preflight passed.');
        expect(h.wrapper.get('.settings-wireguard-status').text()).toContain('Off (AUS)');
    });

    it('re-checks Developer Mode after confirmation dialogs before sending requests', async () => {
        const modeSetup = setup({
            developerOverrides: {
                getWireGuardStatus: vi.fn(async () => ({ data: makeStatus({ mode: 'AUS' }) })),
                setWireGuardMode: vi.fn(async (mode: string) => ({ data: makeStatus({ mode }) }))
            }
        });
        // Deactivate Developer Mode while the confirmation dialog is open.
        modeSetup.confirm.mockImplementationOnce(async () => {
            modeSetup.state.active = false;
            return true as const;
        });
        await flush();
        await modeSetup.wrapper.get('input[name="wireguardMode"][value="LITE"]').setValue();
        await settle();
        await modeSetup.wrapper.get('[data-testid="wireguard-apply-mode"]').trigger('click');
        await flush();
        expect(modeSetup.developer.setWireGuardMode).not.toHaveBeenCalled();
        expect(modeSetup.wrapper.find('.settings-wireguard-gating [role="alert"]').exists()).toBe(true);

        const deleteSetup = setup({
            mode: 'LITE',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_1] }))
            }
        });
        deleteSetup.confirm.mockImplementationOnce(async () => {
            deleteSetup.state.active = false;
            return true as const;
        });
        await flush();
        await buttonByText(deleteSetup.wrapper.get('.settings-wireguard-peers'), 'Delete').trigger('click');
        await flush();
        expect(deleteSetup.developer.deleteWireGuardPeer).not.toHaveBeenCalled();
        expect(deleteSetup.wrapper.find('.settings-wireguard-gating [role="alert"]').exists()).toBe(true);

        const resetSetup = setup({
            mode: 'LITE',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_1] }))
            }
        });
        resetSetup.confirm.mockImplementationOnce(async () => {
            resetSetup.state.active = false;
            return true as const;
        });
        await flush();
        await resetSetup.wrapper.get('[data-testid="wireguard-reset"]').trigger('click');
        await flush();
        expect(resetSetup.developer.resetWireGuard).not.toHaveBeenCalled();
        expect(resetSetup.wrapper.find('.settings-wireguard-gating [role="alert"]').exists()).toBe(true);
    });

    it('skips all gated endpoints in AUS and shows the Lite-required hint', async () => {
        const h = setup();
        await flush();

        expect(h.developer.getWireGuardStatus).toHaveBeenCalledTimes(1);
        expect(h.developer.getWireGuardPreflight).toHaveBeenCalledTimes(1);
        expect(h.developer.getWireGuardEndpoint).not.toHaveBeenCalled();
        expect(h.developer.getWireGuardPeers).not.toHaveBeenCalled();
        expect(h.developer.getWireGuardClientConfig).not.toHaveBeenCalled();
        expect(h.developer.getWireGuardPeerQrCode).not.toHaveBeenCalled();
        const status = h.wrapper.get('.settings-wireguard-status').text();
        expect(status).toContain('Off (AUS)');
        expect(h.wrapper.get('.settings-wireguard-endpoint [data-testid="wireguard-endpoint-gated"]').text())
            .toBe('Enable WireGuard Lite to manage the server endpoint and peers.');
        expect(h.wrapper.find('.settings-wireguard-endpoint form').exists()).toBe(false);
        expect(h.wrapper.find('[data-testid="wireguard-save-endpoint"]').exists()).toBe(false);
        expect(h.wrapper.get('.settings-wireguard-peers [data-testid="wireguard-peers-gated"]').text())
            .toBe('Enable WireGuard Lite to manage the server endpoint and peers.');
        expect(h.wrapper.find('.settings-wireguard-peer-form').exists()).toBe(false);
        expect(h.wrapper.find('[data-testid="wireguard-create-peer"]').exists()).toBe(false);
        expect(h.wrapper.find('.settings-wireguard-peers table').exists()).toBe(false);
        // Mode switch, preflight, status refresh and reset remain available in AUS.
        expect(h.wrapper.find('[data-testid="wireguard-apply-mode"]').exists()).toBe(true);
        expect(h.wrapper.find('[data-testid="wireguard-run-preflight"]').exists()).toBe(true);
        expect(h.wrapper.find('[data-testid="wireguard-reset"]').exists()).toBe(true);
        expect(h.wrapper.find('input[name="wireguardMode"][value="LITE"]').attributes('disabled')).toBeUndefined();
    });

    it('loads endpoint and peers only after AUS → LITE and hides them again on LITE → AUS', async () => {
        let mode: 'AUS' | 'LITE' = 'AUS';
        const h = setup({
            mode: 'AUS',
            developerOverrides: {
                getWireGuardStatus: vi.fn(async () => ({
                    data: makeStatus({
                        mode,
                        enabled: mode === 'LITE',
                        runtime: { service: mode === 'LITE' ? 'active' : 'inactive', wg: mode === 'LITE' ? 'up' : 'down' }
                    })
                })),
                setWireGuardMode: vi.fn(async (target: string) => {
                    mode = target === 'LITE' ? 'LITE' : 'AUS';
                    return {
                        data: makeStatus({
                            mode,
                            enabled: mode === 'LITE',
                            runtime: { service: mode === 'LITE' ? 'active' : 'inactive', wg: mode === 'LITE' ? 'up' : 'down' }
                        })
                    };
                })
            }
        });
        await flush();
        expect(h.developer.getWireGuardEndpoint).not.toHaveBeenCalled();
        expect(h.developer.getWireGuardPeers).not.toHaveBeenCalled();

        await h.wrapper.get('input[name="wireguardMode"][value="LITE"]').setValue();
        await settle();
        await h.wrapper.get('[data-testid="wireguard-apply-mode"]').trigger('click');
        await flush();
        expect(h.developer.setWireGuardMode).toHaveBeenCalledWith('LITE', true);
        expect(h.developer.getWireGuardEndpoint).toHaveBeenCalledTimes(1);
        expect(h.developer.getWireGuardPeers).toHaveBeenCalledTimes(1);
        expect((h.wrapper.get('.settings-wireguard-endpoint input[name="wireguardEndpointHost"]').element as HTMLInputElement).value)
            .toBe('vpn.example.com');
        expect(h.wrapper.get('.settings-wireguard-peers').text()).toContain('No peers yet');
        expect(h.wrapper.find('[data-testid="wireguard-peers-gated"]').exists()).toBe(false);

        await h.wrapper.get('input[name="wireguardMode"][value="AUS"]').setValue();
        await settle();
        await h.wrapper.get('[data-testid="wireguard-apply-mode"]').trigger('click');
        await flush();
        expect(h.developer.setWireGuardMode).toHaveBeenLastCalledWith('AUS', false);
        expect(h.wrapper.get('.settings-wireguard-status').text()).toContain('Off (AUS)');
        expect(h.wrapper.find('.settings-wireguard-endpoint input[name="wireguardEndpointHost"]').exists()).toBe(false);
        expect(h.wrapper.find('[data-testid="wireguard-peers-gated"]').exists()).toBe(true);
        expect(h.developer.getWireGuardEndpoint).toHaveBeenCalledTimes(1);
        expect(h.developer.getWireGuardPeers).toHaveBeenCalledTimes(1);
    });

    it('handles stale 409 Lite-required responses gracefully and reconciles status', async () => {
        const h = setup({
            mode: 'LITE',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_1] }))
            }
        });
        await flush();
        expect(h.wrapper.find('.settings-wireguard-peers table').exists()).toBe(true);
        h.developer.getWireGuardStatus.mockResolvedValueOnce({ data: makeStatus({ mode: 'AUS' }) });
        h.developer.createWireGuardPeer.mockRejectedValueOnce(
            new ApiError(409, 'Conflict', 'adminconsole.developer.error.wireguardModeInactive')
        );
        await h.wrapper.get('.settings-wireguard-peers input[name="wireguardPeerName"]').setValue('stale-peer');
        await h.wrapper.get('.settings-wireguard-peers form').trigger('submit');
        await flush();

        expect(h.developer.createWireGuardPeer).toHaveBeenCalledWith('stale-peer');
        expect(h.notifications.error).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_MODE_INACTIVE');
        expect(h.i18n.t(WIREGUARD_LITE_REQUIRED_ERROR_KEY))
            .toBe('WireGuard is off. Switch the experiment to Lite before managing its endpoint, peers or client configuration.');
        expect(h.wrapper.text()).not.toContain('adminconsole.developer.error.wireguardModeInactive');
        expect(h.wrapper.get('.settings-wireguard-status').text()).toContain('Off (AUS)');
        expect(h.wrapper.find('.settings-wireguard-peers table').exists()).toBe(false);
        expect(h.wrapper.find('[data-testid="wireguard-peers-gated"]').exists()).toBe(true);
        expect(h.wrapper.find('.settings-wireguard-endpoint form').exists()).toBe(false);

        const loadStale = setup({
            mode: 'LITE',
            developerOverrides: {
                getWireGuardStatus: vi.fn()
                    .mockResolvedValueOnce({
                        data: makeStatus({ mode: 'LITE', enabled: true, runtime: { service: 'active', wg: 'up' } })
                    })
                    .mockResolvedValueOnce({ data: makeStatus({ mode: 'AUS' }) }),
                getWireGuardEndpoint: vi.fn(async () => {
                    throw new ApiError(409, 'Conflict', 'adminconsole.developer.error.wireguardModeInactive');
                })
            }
        });
        await flush();
        expect(loadStale.notifications.error).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_MODE_INACTIVE');
        expect(loadStale.wrapper.get('.settings-wireguard-status').text()).toContain('Off (AUS)');
        expect(loadStale.wrapper.find('[data-testid="wireguard-endpoint-gated"]').exists()).toBe(true);
        expect(loadStale.wrapper.find('.settings-wireguard-endpoint form').exists()).toBe(false);
    });

    it('localizes mode_full_not_supported and uses distinct status/mode headings', async () => {
        const h = setup({
            developerOverrides: {
                getWireGuardStatus: vi.fn(async () => ({
                    data: makeStatus({ mode: 'AUS', lastError: 'mode_full_not_supported' })
                }))
            }
        });
        await flush();
        const statusText = h.wrapper.get('.settings-wireguard-status').text();
        expect(statusText).toContain('Full mode is not supported in Phase 1; WireGuard was reset to Off (AUS).');
        expect(statusText).not.toContain('mode_full_not_supported');
        expect(h.wrapper.get('.settings-wireguard-status h4').text()).toBe('WireGuard server experiment');
        expect(h.wrapper.get('.settings-wireguard-status h5').text()).toBe('Runtime status');
        expect(h.wrapper.get('#wireguard-mode-title').text()).toBe('Mode and preflight');
        expect(h.wrapper.get('.settings-wireguard-mode-fieldset legend').text()).toBe('Experiment mode');
    });
});
