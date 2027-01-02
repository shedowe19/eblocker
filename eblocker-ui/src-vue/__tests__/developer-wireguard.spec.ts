import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick, reactive } from 'vue';
import { ApiError } from '../shared/api/http';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { settingsContextKey, type SettingsContext } from '../settings/context';
import { AdminApiClient } from '../settings/services/AdminApi';
import {
    canonicalizeWireGuardCidr,
    DEVELOPER_WIREGUARD_BASE_PATH,
    DeveloperService,
    developerErrorKey,
    isValidWireGuardEndpointHost,
    isValidWireGuardPeerName,
    normalizeWireGuardEndpointHost,
    normalizeWireGuardMode,
    normalizeWireGuardTunnelMode,
    parseWireGuardTunnelMode,
    validateWireGuardCustomRoutes,
    wireGuardCheckLabelKey,
    wireGuardConflictReport,
    wireGuardErrorKey,
    wireGuardGatedErrorKey,
    wireGuardModeErrorKey,
    wireGuardRoutingErrorKey,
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
    customAllowedIps: [],
    resolvedAllowedIps: ['0.0.0.0/0']
};
const PEER_2 = {
    id: 2,
    name: 'tablet-bob',
    publicKey: 'peer-key-2',
    allowedIp: '10.13.13.3/32',
    deviceId: null,
    allowLanAccess: false,
    tunnelMode: 'FULL_TUNNEL',
    customAllowedIps: [],
    resolvedAllowedIps: ['0.0.0.0/0']
};
const PEER_LAN = {
    id: 3,
    name: 'phone-carol',
    publicKey: 'peer-key-3',
    allowedIp: '10.13.13.4/32',
    deviceId: null,
    allowLanAccess: false,
    tunnelMode: 'LAN_ONLY',
    customAllowedIps: [],
    resolvedAllowedIps: ['192.168.0.0/16', '172.16.0.0/12', '10.0.0.0/8', '169.254.0.0/16']
};
const ULA_PREFIX = 'fd12:3456:789a:1::/64';
const ULA_SERVER = 'fd12:3456:789a:1::1';
const PEER_FULL_1 = {
    ...PEER_1,
    allowedIp6: 'fd12:3456:789a:1::2/128',
    resolvedAllowedIps: ['0.0.0.0/0', '::/0']
};
const PEER_FULL_LAN = {
    ...PEER_LAN,
    allowedIp6: 'fd12:3456:789a:1::4/128',
    resolvedAllowedIps: ['192.168.0.0/16', '172.16.0.0/12', '10.0.0.0/8', '169.254.0.0/16', 'fc00::/7', 'fe80::/10']
};
const SECRET_CONFIG = '[Interface]\nPrivateKey = SYNTHETIC-PRIVATE-KEY\n\n[Peer]\nPublicKey = SERVER-PUBLIC\n';
const HANDSHAKE_EPOCH = 1798622400;

function makeStatus(overrides: Record<string, any> = {}): Record<string, any> {
    const runtime = overrides.runtime || {};
    const ipv6 = overrides.ipv6 || {};
    const capabilities = overrides.capabilities || {};
    const full = overrides.mode === 'FULL';
    const dnsPushed = full && ipv6.dnsPushed !== false && overrides.dnsPushed !== false;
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
            available: full,
            featureEnabled: full,
            globalAddressPresent: full,
            forwardingEnabled: full,
            natAvailable: full,
            prefix: full ? ULA_PREFIX : null,
            dnsPushed,
            routingApi: full,
            leakWarning: false,
            ...ipv6
        },
        capabilities: {
            routingApi: full,
            ipv6Tunnel: full,
            dnsPush: full,
            phase: 2,
            ...capabilities
        },
        mtu: full ? 1280 : 1420,
        dnsPushed,
        dnsServers: dnsPushed ? [ULA_SERVER, '10.13.13.1'] : [],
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
                enabled: mode !== 'AUS',
                runtime: { service: mode !== 'AUS' ? 'active' : 'inactive', wg: mode !== 'AUS' ? 'up' : 'down' }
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
        setWireGuardPeerRouting: vi.fn(async (id: number, tunnelMode: string, customAllowedIps: string[]) => ({
            data: {
                ...(id === 1 ? PEER_1 : PEER_2),
                tunnelMode,
                customAllowedIps,
                resolvedAllowedIps: tunnelMode === 'LAN_ONLY'
                    ? ['192.168.0.0/16', '172.16.0.0/12', '10.0.0.0/8', '169.254.0.0/16', 'fc00::/7', 'fe80::/10']
                    : tunnelMode === 'CUSTOM'
                        ? customAllowedIps
                        : ['0.0.0.0/0', '::/0']
            }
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
    mode?: 'AUS' | 'LITE' | 'FULL';
    developerOverrides?: Record<string, any>;
    confirm?: (options?: Record<string, any>) => Promise<true>;
    triggerDownload?: (blob: Blob, contentType: string, filename: string) => boolean;
}

const wrappers: VueWrapper[] = [];

function setup(options: SetupOptions = {}) {
    const state = reactive({ active: options.active !== false });
    const overrides = { ...(options.developerOverrides || {}) };
    const developer = makeDeveloperStub(state, overrides);
    if ((options.mode === 'LITE' || options.mode === 'FULL') && !overrides.getWireGuardStatus) {
        developer.getWireGuardStatus = vi.fn(async () => ({
            data: makeStatus({
                mode: options.mode,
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
        expect(isValidWireGuardEndpointHost('2001:db8::1')).toBe(true);
        expect(isValidWireGuardEndpointHost('[2001:0db8:0:0:0:0:0:42]')).toBe(true);
        expect(isValidWireGuardEndpointHost('2001:DB8::1')).toBe(true);
        expect(isValidWireGuardEndpointHost('::1')).toBe(true);
        expect(isValidWireGuardEndpointHost('[fd00::42]')).toBe(true);
        expect(isValidWireGuardEndpointHost('[2001:db8::1')).toBe(false);
        expect(isValidWireGuardEndpointHost('2001:db8::1]')).toBe(false);
        expect(isValidWireGuardEndpointHost('[[2001:db8::1]]')).toBe(false);
        expect(isValidWireGuardEndpointHost('fe80::1%eth0')).toBe(false);
        expect(isValidWireGuardEndpointHost('2001:db8::zz')).toBe(false);
        expect(isValidWireGuardEndpointHost('[1.2.3.4]')).toBe(false);
        expect(isValidWireGuardEndpointHost('[vpn.example.com]')).toBe(false);
        expect(isValidWireGuardEndpointHost('https://2001:db8::1')).toBe(false);
        expect(isValidWireGuardEndpointHost('2001:db8::1/path')).toBe(false);
        expect(isValidWireGuardEndpointHost('bad host')).toBe(false);
        expect(isValidWireGuardEndpointHost('999.1.1.1')).toBe(false);
        expect(isValidWireGuardEndpointHost('a'.repeat(254))).toBe(false);

        // Endpoint host normalization mirrors WireGuardEndpointValidator.
        expect(normalizeWireGuardEndpointHost('2001:DB8::1')).toBe('2001:db8::1');
        expect(normalizeWireGuardEndpointHost('[2001:0db8:0:0:0:0:0:42]')).toBe('2001:db8::42');
        expect(normalizeWireGuardEndpointHost('[fd00::42]')).toBe('fd00::42');
        expect(normalizeWireGuardEndpointHost('VPN.Example.org')).toBe('vpn.example.org');
        expect(normalizeWireGuardEndpointHost('203.0.113.42')).toBe('203.0.113.42');
        expect(normalizeWireGuardEndpointHost('[2001:db8::1')).toBeNull();
        expect(normalizeWireGuardEndpointHost('fe80::1%eth0')).toBeNull();
        expect(normalizeWireGuardEndpointHost('vpn.example.org:51820')).toBeNull();
        expect(normalizeWireGuardEndpointHost('https://vpn.example.org')).toBeNull();
        expect(normalizeWireGuardEndpointHost('vpn.example.org/path')).toBeNull();
        expect(normalizeWireGuardEndpointHost('bad host!')).toBeNull();

        expect(isValidWireGuardPeerName('laptop')).toBe(true);
        expect(isValidWireGuardPeerName('  laptop  ')).toBe(true);
        expect(isValidWireGuardPeerName('a'.repeat(64))).toBe(true);
        expect(isValidWireGuardPeerName('a'.repeat(65))).toBe(false);
        expect(isValidWireGuardPeerName('')).toBe(false);
        expect(isValidWireGuardPeerName('   ')).toBe(false);
        expect(isValidWireGuardPeerName('bad\u0007name')).toBe(false);

        expect(normalizeWireGuardMode('lite')).toBe('LITE');
        expect(normalizeWireGuardMode('AUS')).toBe('AUS');
        expect(normalizeWireGuardMode('FULL')).toBe('FULL');
        expect(normalizeWireGuardMode('full')).toBe('FULL');
        expect(normalizeWireGuardMode('bogus')).toBe('AUS');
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
        expect(developerErrorKey(new ApiError(409, 'Conflict', 'adminconsole.developer.error.wireguardIpv6PrerequisitesMissing')))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_IPV6_PREREQUISITES_MISSING');
        expect(developerErrorKey(new ApiError(400, 'Bad Request', 'adminconsole.developer.error.wireguardIpv6PrerequisitesMissing')))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_IPV6_PREREQUISITES_MISSING');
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

    it('calls Full mode, FULL preflight and the per-peer routing endpoint with canonical CIDRs', async () => {
        const routingBodies: any[] = [];
        const mock = createMockFetch({
            ['GET ' + BASE + '/preflight?targetMode=FULL']: {
                body: makeReport({ targetMode: 'FULL', warnings: 2, requiresConfirmation: true })
            },
            ['PUT ' + BASE + '/mode']: (request: any) => ({
                body: makeStatus({ mode: request.body.mode, enabled: request.body.mode !== 'AUS' })
            }),
            ['PUT ' + BASE + '/peers/1/routing']: (request: any) => {
                routingBodies.push(request.body);
                return {
                    body: {
                        ...PEER_1,
                        tunnelMode: request.body.tunnelMode,
                        customAllowedIps: request.body.customAllowedIps,
                        resolvedAllowedIps: ['10.0.0.0/8']
                    }
                };
            }
        });
        const { service } = makeService(mock);

        const applied = await service.setWireGuardMode('FULL', true);
        expect(applied.data.mode).toBe('FULL');
        expect(mock.find('PUT', BASE + '/mode')[0].body).toEqual({ mode: 'FULL', confirmWarnings: true });

        const preflight = await service.getWireGuardPreflight('FULL');
        expect(mock.find('GET', BASE + '/preflight?targetMode=FULL')).toHaveLength(1);
        expect(preflight.data.targetMode).toBe('FULL');

        const saved = await service.setWireGuardPeerRouting(1, 'CUSTOM', ['10.0.0.1/8', 'FD00:0:0:0::1/64', '10.0.0.0/8']);
        expect(routingBodies[0]).toEqual({ tunnelMode: 'CUSTOM', customAllowedIps: ['10.0.0.0/8', 'fd00::/64'] });
        expect(saved.data.tunnelMode).toBe('CUSTOM');
        expect(saved.data.resolvedAllowedIps).toEqual(['10.0.0.0/8']);
        const routingRequest = mock.find('PUT', BASE + '/peers/1/routing')[0];
        expect(routingRequest.headers.get('Authorization')).toBe('Bearer admin-jwt');
        expect(routingRequest.url).not.toContain('admin-jwt');

        // Non-CUSTOM modes always clear the custom list; invalid input never reaches the backend.
        await service.setWireGuardPeerRouting(1, 'FULL_TUNNEL', []);
        expect(routingBodies[1]).toEqual({ tunnelMode: 'FULL_TUNNEL', customAllowedIps: [] });
        await expect(service.setWireGuardPeerRouting(1, 'FULL_TUNNEL', ['10.0.0.0/8']))
            .rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_INVALID_CUSTOM_ROUTES');
        await expect(service.setWireGuardPeerRouting(1, 'BOGUS', []))
            .rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_INVALID_TUNNEL_MODE');
        await expect(service.setWireGuardPeerRouting(1, 'CUSTOM', ['not-a-cidr']))
            .rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_INVALID_CUSTOM_ROUTES');
        await expect(service.setWireGuardPeerRouting(0, 'CUSTOM', ['10.0.0.0/8']))
            .rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.INVALID_REQUEST');
        expect(routingBodies).toHaveLength(2);

        // Phase 2b: IPv6-only CUSTOM lists are valid (including ::/0) and are canonicalized.
        const ipv6Only = await service.setWireGuardPeerRouting(1, 'CUSTOM', ['FD00:0:0:0::1/64', '2001:0db8::/32', '::/0']);
        expect(routingBodies[2]).toEqual({
            tunnelMode: 'CUSTOM',
            customAllowedIps: ['fd00::/64', '2001:db8::/32', '::/0']
        });
        expect(ipv6Only.data.tunnelMode).toBe('CUSTOM');
        expect(routingBodies).toHaveLength(3);
    });

    it('maps routing backend errors (400/404/409/500/offline) to localized keys', async () => {
        const mock = createMockFetch({
            ['PUT ' + BASE + '/peers/1/routing']: {
                status: 400,
                body: 'adminconsole.developer.error.wireguardInvalidTunnelMode'
            }
        });
        const { service } = makeService(mock);
        await expect(service.setWireGuardPeerRouting(1, 'FULL_TUNNEL', []))
            .rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_INVALID_TUNNEL_MODE');
        mock.route('PUT', BASE + '/peers/1/routing', {
            status: 400,
            body: 'adminconsole.developer.error.wireguardInvalidCustomRoutes'
        });
        await expect(service.setWireGuardPeerRouting(1, 'CUSTOM', ['10.0.0.0/8']))
            .rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_INVALID_CUSTOM_ROUTES');
        mock.route('PUT', BASE + '/peers/1/routing', {
            status: 404,
            body: 'adminconsole.developer.error.wireguardRoutingUnavailable'
        });
        await expect(service.setWireGuardPeerRouting(1, 'FULL_TUNNEL', []))
            .rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_ROUTING_UNAVAILABLE');
        mock.route('PUT', BASE + '/peers/1/routing', {
            status: 404,
            body: 'adminconsole.developer.error.wireguardPeerNotFound'
        });
        await expect(service.setWireGuardPeerRouting(1, 'FULL_TUNNEL', []))
            .rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_PEER_NOT_FOUND');
        mock.route('PUT', BASE + '/peers/1/routing', {
            status: 409,
            body: 'adminconsole.developer.error.wireguardPeerUpdateFailed'
        });
        await expect(service.setWireGuardPeerRouting(1, 'FULL_TUNNEL', []))
            .rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_PEER_UPDATE_FAILED');
        mock.route('PUT', BASE + '/peers/1/routing', {
            status: 500,
            body: 'adminconsole.developer.error.wireguardModeSwitchFailed'
        });
        await expect(service.setWireGuardPeerRouting(1, 'FULL_TUNNEL', []))
            .rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_MODE_SWITCH_FAILED');

        const failing = createMockFetch({}, () => {
            throw new Error('network down');
        });
        const failingService = makeService(failing).service;
        await expect(failingService.setWireGuardPeerRouting(1, 'FULL_TUNNEL', []))
            .rejects.toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.ERROR.OFFLINE');
    });

    it('validates tunnel modes and custom CIDRs like the backend validator', () => {
        expect(parseWireGuardTunnelMode('custom')).toBe('CUSTOM');
        expect(parseWireGuardTunnelMode('  lan_only ')).toBe('LAN_ONLY');
        expect(parseWireGuardTunnelMode('FULL_TUNNEL')).toBe('FULL_TUNNEL');
        expect(parseWireGuardTunnelMode('bogus')).toBeNull();
        expect(parseWireGuardTunnelMode(undefined)).toBeNull();
        expect(normalizeWireGuardTunnelMode('lan_only')).toBe('LAN_ONLY');
        expect(normalizeWireGuardTunnelMode('legacy-invalid')).toBe('FULL_TUNNEL');
        expect(normalizeWireGuardTunnelMode(null)).toBe('FULL_TUNNEL');

        expect(canonicalizeWireGuardCidr('10.0.0.1/8')).toBe('10.0.0.0/8');
        expect(canonicalizeWireGuardCidr('192.168.1.5/24')).toBe('192.168.1.0/24');
        expect(canonicalizeWireGuardCidr('0.0.0.0/0')).toBe('0.0.0.0/0');
        expect(canonicalizeWireGuardCidr(' 10.0.0.0/8 ')).toBe('10.0.0.0/8');
        expect(canonicalizeWireGuardCidr('10.1.2.3/32')).toBe('10.1.2.3/32');
        expect(canonicalizeWireGuardCidr('10.1.2.3/33')).toBeNull();
        expect(canonicalizeWireGuardCidr('10.01.2.3/8')).toBeNull();
        expect(canonicalizeWireGuardCidr('10.0.0.0')).toBeNull();
        expect(canonicalizeWireGuardCidr('10.0.0.0/08')).toBeNull();
        expect(canonicalizeWireGuardCidr('10.0.0.0/8/9')).toBeNull();
        expect(canonicalizeWireGuardCidr('fd00::1/64')).toBe('fd00::/64');
        expect(canonicalizeWireGuardCidr('fd12:3456:789a:0000:0000:0000:0000:0001/64'))
            .toBe('fd12:3456:789a::/64');
        expect(canonicalizeWireGuardCidr('2001:0db8:0000:0000:0001:0000:0000:0001/128'))
            .toBe('2001:db8::1:0:0:1/128');
        expect(canonicalizeWireGuardCidr('::1/128')).toBe('::1/128');
        expect(canonicalizeWireGuardCidr('::/0')).toBe('::/0');
        expect(canonicalizeWireGuardCidr('::ffff:192.0.2.1/128')).toBe('::ffff:c000:201/128');
        expect(canonicalizeWireGuardCidr('fe80::1%eth0/64')).toBeNull();
        expect(canonicalizeWireGuardCidr('[fd00::1]/64')).toBeNull();
        expect(canonicalizeWireGuardCidr('fd00::1')).toBeNull();
        expect(canonicalizeWireGuardCidr('fd00::1/129')).toBeNull();
        expect(canonicalizeWireGuardCidr('12345::/64')).toBeNull();
        expect(canonicalizeWireGuardCidr('1::2::3/64')).toBeNull();
        expect(canonicalizeWireGuardCidr('10.0.0.0/8\u0007')).toBeNull();

        const empty = validateWireGuardCustomRoutes([]);
        expect(empty.ok).toBe(false);
        expect(empty.reason).toBe('empty');
        const blank = validateWireGuardCustomRoutes(['   ']);
        expect(blank.ok).toBe(false);
        expect(blank.reason).toBe('emptyEntry');
        const tooMany = validateWireGuardCustomRoutes(
            Array.from({ length: 65 }, (_, index) => '10.0.' + (index + 1) + '.0/24'));
        expect(tooMany.ok).toBe(false);
        expect(tooMany.reason).toBe('tooMany');
        expect(tooMany.params).toEqual({ max: 64 });
        const tooLong = validateWireGuardCustomRoutes(['a'.repeat(4097)]);
        expect(tooLong.ok).toBe(false);
        expect(tooLong.reason).toBe('tooLong');
        expect(tooLong.params).toEqual({ max: 4096 });
        const invalid = validateWireGuardCustomRoutes(['10.0.0.0/8', 'not-a-cidr']);
        expect(invalid.ok).toBe(false);
        expect(invalid.reason).toBe('invalidEntry');
        expect(invalid.params).toEqual({ entry: 'not-a-cidr' });
        const control = validateWireGuardCustomRoutes(['10.0.0.0/8\u0007']);
        expect(control.ok).toBe(false);
        expect(control.reason).toBe('controlCharacter');
        // Phase 2b: IPv6-only, mixed and ::/0 CUSTOM lists are valid.
        const ipv6Only = validateWireGuardCustomRoutes(['fd00:0:0:0::1/8', '2001:0db8::/32', 'fd00::/8']);
        expect(ipv6Only).toEqual({ ok: true, entries: ['fd00::/8', '2001:db8::/32'] });
        const defaultV6 = validateWireGuardCustomRoutes(['::/0']);
        expect(defaultV6).toEqual({ ok: true, entries: ['::/0'] });
        const mixed = validateWireGuardCustomRoutes(['10.0.0.1/8', 'FD00:0:0:0::1/64', '10.0.0.0/8', '::/0']);
        expect(mixed).toEqual({ ok: true, entries: ['10.0.0.0/8', 'fd00::/64', '::/0'] });
        const maxEntries = validateWireGuardCustomRoutes(
            Array.from({ length: 64 }, (_, index) => '10.0.' + (index + 1) + '.0/24'));
        expect(maxEntries.ok).toBe(true);
        expect(maxEntries.entries).toHaveLength(64);

        expect(developerErrorKey(new ApiError(400, 'Bad Request', 'adminconsole.developer.error.wireguardInvalidTunnelMode')))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_INVALID_TUNNEL_MODE');
        expect(developerErrorKey(new ApiError(400, 'Bad Request', 'adminconsole.developer.error.wireguardInvalidCustomRoutes')))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_INVALID_CUSTOM_ROUTES');
        expect(developerErrorKey(new ApiError(500, 'Internal Server Error', 'adminconsole.developer.error.wireguardModeSwitchFailed')))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_MODE_SWITCH_FAILED');
        expect(wireGuardModeErrorKey(new ApiError(500, 'Internal Server Error', 'adminconsole.developer.error.wireguardModeSwitchFailed')))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_MODE_SWITCH_FAILED');
        expect(wireGuardRoutingErrorKey(new ApiError(404, 'Not Found', 'adminconsole.developer.error.wireguardPeerNotFound')))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_PEER_NOT_FOUND');
        expect(wireGuardRoutingErrorKey(new ApiError(404, 'Not Found', 'adminconsole.developer.error.wireguardRoutingUnavailable')))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_ROUTING_UNAVAILABLE');
        expect(wireGuardRoutingErrorKey(new ApiError(404, 'Not Found', 'something-else')))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_ROUTING_UNAVAILABLE');
        expect(wireGuardRoutingErrorKey(new ApiError(400, 'Bad Request', 'adminconsole.developer.error.wireguardInvalidCustomRoutes')))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_INVALID_CUSTOM_ROUTES');
        expect(wireGuardRoutingErrorKey(new ApiError(0, 'timeout', undefined)))
            .toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.ERROR.OFFLINE');
        expect(wireGuardRoutingErrorKey('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_PEER_UPDATE_FAILED'))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_PEER_UPDATE_FAILED');
        expect(wireGuardCheckLabelKey({
            id: 'ipv6_ula',
            status: 'PASS',
            messageKey: 'adminconsole.developer.wireguard.check.ipv6_ula'
        })).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.CHECK.IPV6_ULA');
        expect(wireGuardCheckLabelKey({
            id: 'ipv6_mtu',
            status: 'PASS',
            messageKey: 'adminconsole.developer.wireguard.check.ipv6_mtu'
        })).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.CHECK.IPV6_MTU');
        expect(wireGuardCheckLabelKey({
            id: 'dns_resolver',
            status: 'FAIL',
            messageKey: 'adminconsole.developer.wireguard.check.dns_resolver'
        })).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.CHECK.DNS_RESOLVER');
        // Legacy Phase 2a check ids still map to a deterministic label key; the UI
        // falls back gracefully when the obsolete locale key is absent.
        expect(wireGuardCheckLabelKey({
            id: 'ipv6_tunnel_deferred',
            status: 'WARN',
            messageKey: 'adminconsole.developer.wireguard.check.ipv6_tunnel_deferred'
        })).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.CHECK.IPV6_TUNNEL_DEFERRED');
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
        expect(statusText).toContain('Starting WireGuard failed; the previous state was restored.');
        expect(statusText).toContain('WireGuard runtime status is currently unavailable.');
        expect(statusText).toContain('IPv6 and tunnel DNS');
        expect(statusText).toContain('IPv6/DNS prerequisites');
        expect(statusText).toContain('IPv6 forwarding');
        expect(statusText).toContain('DNS pushed');
        const leak = h.wrapper.get('.settings-wireguard-status .settings-wireguard-leak-warning');
        expect(leak.attributes('role')).toBe('alert');
        expect(leak.text()).toContain('IPv6 leak warning');
        expect(leak.text()).toContain('Lite is IPv4-only');
        expect(leak.text()).toContain('not tunneled');
        expect(leak.text()).toContain('Full provides the IPv6 tunnel');
        // LITE stays IPv4-only: MTU 1420, no DNS push/servers, no IPv6 tunnel/DNS push capability.
        const status = h.wrapper.get('.settings-wireguard-status');
        expect(status.get('[data-testid="wireguard-mtu"]').text()).toBe('1420');
        expect(status.get('[data-testid="wireguard-dns-pushed"]').text()).toBe('No');
        expect(status.get('[data-testid="wireguard-dns-servers"]').text()).toBe('None');
        expect(status.get('[data-testid="wireguard-cap-routing-api"]').text()).toBe('No');
        expect(status.get('[data-testid="wireguard-cap-ipv6-tunnel"]').text()).toBe('No');
        expect(status.get('[data-testid="wireguard-cap-dns-push"]').text()).toBe('No');
        expect(status.find('[data-testid="wireguard-ipv6-dns-note"]').exists()).toBe(false);
        expect(status.get('[data-testid="wireguard-phase2b-note"]').text())
            .toContain('Lite stays IPv4-only without DNS push or IPv6 tunnel');

        const preflight = h.wrapper.get('.settings-wireguard-preflight');
        expect(preflight.get('table caption').text()).toBe('Preflight checks for target mode Lite (IPv4)');
        const headers = preflight.findAll('thead th');
        expect(headers.map((header) => header.text())).toEqual(['Status', 'Check', 'Measured value']);
        expect(headers.every((header) => header.attributes('scope') === 'col')).toBe(true);
        const rows = preflight.findAll('tbody tr');
        expect(rows).toHaveLength(3);
        expect(rows[0].text()).toContain('Failed');
        expect(rows[0].text()).toContain('The eBlocker Mobile OpenVPN server must be disabled before WireGuard can start.');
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
            'Name', 'IPv4 address', 'Public key', 'Latest handshake', 'RX / TX',
            'Bound device', 'Authorization', 'LAN access', 'Actions'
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
        let mode: 'AUS' | 'LITE' = 'AUS';
        const h = setup({
            developerOverrides: {
                getWireGuardStatus: vi.fn(async () => ({
                    data: makeStatus({ mode, enabled: mode === 'LITE' })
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
                }),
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
        let mode: 'LITE' | 'AUS' = 'LITE';
        const h = setup({
            developerOverrides: {
                getWireGuardStatus: vi.fn(async () => ({
                    data: makeStatus({
                        mode,
                        enabled: mode === 'LITE',
                        runtime: { service: mode === 'LITE' ? 'active' : 'inactive', wg: mode === 'LITE' ? 'up' : 'down' }
                    })
                })),
                setWireGuardMode: vi.fn(async (target: string) => {
                    mode = target === 'AUS' ? 'AUS' : 'LITE';
                    return {
                        data: makeStatus({
                            mode,
                            enabled: mode === 'LITE',
                            runtime: { service: mode === 'LITE' ? 'active' : 'inactive', wg: mode === 'LITE' ? 'up' : 'down' }
                        })
                    };
                }),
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
            .toContain('Enable WireGuard Lite or Full to manage the server endpoint, peers and client configuration.');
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
        expect(endpoint.get('[role="alert"]').text())
            .toContain('Enter a valid IPv4 address, IPv6 literal (bare or [bracketed]) or bare DNS name');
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

    it('accepts IPv6 endpoints (bare and bracketed), shows the normalized host and rejects invalid IPv6 literals locally', async () => {
        const setEndpoint = vi.fn(async (config: any) => ({
            data: { type: config.type, host: config.host === '[2001:0db8:0:0:0:0:0:42]' ? '2001:db8::42' : config.host }
        }));
        const h = setup({
            mode: 'FULL',
            developerOverrides: { setWireGuardEndpoint: setEndpoint }
        });
        await flush();
        const endpoint = h.wrapper.get('.settings-wireguard-endpoint');
        expect(endpoint.get('[data-testid="wireguard-endpoint-ipv6-hint"]').text())
            .toContain('IPv6 endpoints are accepted as bare or [bracketed] literals');
        expect(endpoint.text()).toContain('Host (IPv4 address, IPv6 address or DNS name)');
        const input = endpoint.get('input[name="wireguardEndpointHost"]');
        const submit = () => endpoint.get('form').trigger('submit');

        for (const invalid of ['fe80::1%eth0', '[2001:db8::1', '2001:db8::1]', '2001:db8::zz', '[1.2.3.4]', 'vpn.example.com:51820']) {
            await input.setValue(invalid);
            await submit();
            await flush();
            expect(setEndpoint, invalid).not.toHaveBeenCalled();
            expect(endpoint.get('[role="alert"]').text()).toContain('IPv6 literal');
            expect(input.attributes('aria-invalid')).toBe('true');
        }

        await input.setValue('[2001:0db8:0:0:0:0:0:42]');
        await submit();
        await flush();
        expect(setEndpoint).toHaveBeenCalledTimes(1);
        expect(setEndpoint).toHaveBeenCalledWith({ type: 'FIXED_IP', host: '[2001:0db8:0:0:0:0:0:42]' });
        expect((input.element as HTMLInputElement).value).toBe('2001:db8::42');
        expect(endpoint.get('.settings-success-text').text()).toBe('Endpoint saved.');
        expect(input.attributes('aria-invalid')).toBe('false');

        await input.setValue('2001:db8::99');
        await submit();
        await flush();
        expect(setEndpoint).toHaveBeenLastCalledWith({ type: 'FIXED_IP', host: '2001:db8::99' });
        expect((input.element as HTMLInputElement).value).toBe('2001:db8::99');
    });
});

describe('DeveloperWireGuardTab peers, client config and QR', () => {
    it('validates peer names, creates a peer and refreshes status without logging secrets', async () => {
        const peerList: any[] = [];
        const h = setup({
            mode: 'LITE',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: peerList.map((peer) => ({ ...peer })) })),
                createWireGuardPeer: vi.fn(async (name: string) => {
                    const created = { ...PEER_2, name };
                    peerList.push(created);
                    return { data: { ...created } };
                })
            }
        });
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

    it('shows peer allowedIp6 in Full and announces the dual-stack IPv6 address on creation', async () => {
        const createdPeer = {
            ...PEER_FULL_1,
            id: 4,
            name: 'laptop-dave',
            publicKey: 'peer-key-4',
            allowedIp: '10.13.13.5/32',
            allowedIp6: 'fd12:3456:789a:1::5/128',
            resolvedAllowedIps: ['0.0.0.0/0', '::/0']
        };
        const peerList: any[] = [PEER_FULL_1, PEER_FULL_LAN];
        const h = setup({
            mode: 'FULL',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: peerList.map((peer) => ({ ...peer })) })),
                createWireGuardPeer: vi.fn(async () => {
                    peerList.push(createdPeer);
                    return { data: createdPeer };
                })
            }
        });
        await flush();
        const peers = h.wrapper.get('.settings-wireguard-peers');
        expect(peers.text()).toContain('dual-stack with IPv6 address');
        expect(peers.findAll('thead th').map((header) => header.text())).toEqual([
            'Name', 'IPv4 address', 'IPv6 address', 'Public key', 'Latest handshake', 'RX / TX',
            'Bound device', 'Authorization', 'LAN access', 'Actions'
        ]);
        const rows = peers.findAll('tbody tr');
        expect(rows[0].get('[data-testid="wireguard-peer-ipv6-1"]').text()).toBe('fd12:3456:789a:1::2/128');
        expect(rows[0].text()).toContain('10.13.13.2/32');
        expect(rows[1].get('[data-testid="wireguard-peer-ipv6-3"]').text()).toBe('fd12:3456:789a:1::4/128');
        expect(peers.text()).toContain('IPv4 RFC1918 + IPv6 fc00::/7 and fe80::/10');

        await peers.get('input[name="wireguardPeerName"]').setValue('  laptop-dave  ');
        await peers.get('form').trigger('submit');
        await flush();
        expect(h.developer.createWireGuardPeer).toHaveBeenCalledWith('laptop-dave');
        expect(peers.get('[role="status"]').text())
            .toContain('Peer "laptop-dave" created with addresses 10.13.13.5/32 and fd12:3456:789a:1::5/128.');
        expect(h.notifications.info).toHaveBeenCalledWith(
            'ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.CREATED_DUAL',
            { name: 'laptop-dave', ip: '10.13.13.5/32', ip6: 'fd12:3456:789a:1::5/128' }
        );
        expect(peers.findAll('tbody tr')).toHaveLength(3);
        expect(peers.get('[data-testid="wireguard-peer-ipv6-4"]').text()).toBe('fd12:3456:789a:1::5/128');
    });

    it('deletes a peer only after confirmation and keeps the row on failure', async () => {
        const peerList: any[] = [{ ...PEER_1 }];
        const h = setup({
            mode: 'LITE',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: peerList.map((peer) => ({ ...peer })) })),
                deleteWireGuardPeer: vi.fn(async (id: number) => {
                    const index = peerList.findIndex((entry) => entry.id === id);
                    if (index >= 0) {
                        peerList.splice(index, 1);
                    }
                    return { data: true };
                })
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
        const lanPeer: any = { ...PEER_1 };
        const h = setup({
            mode: 'LITE',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: [{ ...lanPeer }] })),
                setWireGuardPeerLanAccess: vi.fn(async (id: number, allowLanAccess: boolean) => {
                    lanPeer.allowLanAccess = allowLanAccess;
                    return { data: { ...lanPeer } };
                })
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
        let mode: 'LITE' | 'AUS' = 'LITE';
        const h = setup({
            mode: 'LITE',
            developerOverrides: {
                getWireGuardStatus: vi.fn(async () => ({
                    data: makeStatus({
                        mode,
                        enabled: mode === 'LITE',
                        runtime: { service: mode === 'LITE' ? 'active' : 'inactive', wg: mode === 'LITE' ? 'up' : 'down', peers: mode === 'LITE' ? 1 : 0 },
                        peerCount: mode === 'LITE' ? 1 : 0
                    })
                })),
                resetWireGuard: vi.fn(async () => {
                    mode = 'AUS';
                    return { data: makeStatus({ mode: 'AUS', enabled: false }) };
                }),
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
            .toContain('Enable WireGuard Lite or Full to manage the server endpoint, peers and client configuration.');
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
        expect(root.get('.settings-wireguard-status').text()).toContain('IPv6 und Tunnel-DNS');
        expect(root.get('.settings-wireguard-status').text()).toContain('Funktionen in Phase 2b');
        expect(root.get('#wireguard-mode-title').text()).toBe('Modus und Vorprüfung');
        const legend = root.get('.settings-wireguard-mode-fieldset legend').text();
        expect(legend).toBe('Experimentmodus');
        const modeOptions = root.findAll('.settings-wireguard-mode-option');
        expect(modeOptions[0].text()).toContain('Aus (AUS)');
        expect(modeOptions[1].text()).toContain('Lite (nur IPv4)');
        expect(root.get('.settings-wireguard-mode').text()).toContain('Full (Dual-Stack IPv6, DNS-Push)');
        expect(root.get('.settings-wireguard-mode').text()).toContain('Dual-Stack-wg0-Laufzeit');
        expect(root.get('.settings-wireguard-status').text()).toContain('MTU');
        expect(root.get('.settings-wireguard-status [data-testid="wireguard-mtu"]').text()).toBe('1420');

        const leak = root.get('.settings-wireguard-mode .settings-wireguard-leak-warning');
        expect(leak.attributes('role')).toBe('alert');
        expect(leak.text()).toContain('Warnung vor IPv6-Leck');
        expect(leak.text()).toContain('den Tunnel');
        expect(leak.text()).not.toContain('das Tunnel');
        expect(root.get('.settings-wireguard-preflight').text())
            .toContain('Nur lesende Prüfungen für den Zielmodus Lite (IPv4)');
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
            .toBe('Enable WireGuard Lite or Full to manage the server endpoint, peers and client configuration.');
        expect(h.wrapper.find('.settings-wireguard-endpoint form').exists()).toBe(false);
        expect(h.wrapper.find('[data-testid="wireguard-save-endpoint"]').exists()).toBe(false);
        expect(h.wrapper.get('.settings-wireguard-peers [data-testid="wireguard-peers-gated"]').text())
            .toBe('Enable WireGuard Lite or Full to manage the server endpoint, peers and client configuration.');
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

    it('reloads endpoint and peers after leaving and re-entering gated mode while an old load is still pending', async () => {
        let resolveStaleEndpoint: (value: any) => void = () => undefined;
        const staleEndpoint = new Promise<any>((resolve) => {
            resolveStaleEndpoint = resolve;
        });
        let mode: 'AUS' | 'LITE' = 'LITE';
        const endpointMock = vi.fn()
            .mockImplementationOnce(() => staleEndpoint)
            .mockResolvedValueOnce({ data: { type: 'FIXED_IP', host: 'fresh.example.com' } });
        const peersMock = vi.fn(async () => ({ data: [] as any[] }));
        const h = setup({
            mode: 'LITE',
            developerOverrides: {
                getWireGuardEndpoint: endpointMock,
                getWireGuardPeers: peersMock,
                getWireGuardStatus: vi.fn(async () => ({
                    data: makeStatus({
                        mode,
                        enabled: mode === 'LITE',
                        runtime: { service: mode === 'LITE' ? 'active' : 'inactive', wg: mode === 'LITE' ? 'up' : 'down' }
                    })
                }))
            }
        });
        await flush();
        expect(endpointMock).toHaveBeenCalledTimes(1);
        expect(peersMock).toHaveBeenCalledTimes(1);
        expect(h.wrapper.find('.settings-wireguard-endpoint [role="status"]').exists()).toBe(true);

        mode = 'AUS';
        await h.wrapper.get('.settings-wireguard-refresh').trigger('click');
        await flush();
        expect(h.wrapper.find('[data-testid="wireguard-peers-gated"]').exists()).toBe(true);

        mode = 'LITE';
        await h.wrapper.get('.settings-wireguard-refresh').trigger('click');
        await flush();
        expect(endpointMock).toHaveBeenCalledTimes(2);
        expect(peersMock).toHaveBeenCalledTimes(2);
        expect((h.wrapper.get('.settings-wireguard-endpoint input[name="wireguardEndpointHost"]').element as HTMLInputElement).value)
            .toBe('fresh.example.com');
        expect(h.wrapper.find('.settings-wireguard-endpoint [role="status"]').exists()).toBe(false);

        resolveStaleEndpoint({ data: { type: 'FIXED_IP', host: 'stale.example.com' } });
        await flush();
        expect((h.wrapper.get('.settings-wireguard-endpoint input[name="wireguardEndpointHost"]').element as HTMLInputElement).value)
            .toBe('fresh.example.com');
        expect(peersMock).toHaveBeenCalledTimes(2);
    });

    it('keeps gated loading locked until the newest load settles when an older load resolves late', async () => {
        let resolveOldEndpoint: (value: any) => void = () => undefined;
        const oldEndpoint = new Promise<any>((resolve) => {
            resolveOldEndpoint = resolve;
        });
        let resolveNewEndpoint: (value: any) => void = () => undefined;
        const newEndpoint = new Promise<any>((resolve) => {
            resolveNewEndpoint = resolve;
        });
        let mode: 'AUS' | 'LITE' = 'LITE';
        const endpointMock = vi.fn()
            .mockImplementationOnce(() => oldEndpoint)
            .mockImplementationOnce(() => newEndpoint)
            .mockResolvedValueOnce({ data: { type: 'FIXED_IP', host: 'after.example.com' } });
        const peersMock = vi.fn(async () => ({ data: [] as any[] }));
        const h = setup({
            mode: 'LITE',
            developerOverrides: {
                getWireGuardEndpoint: endpointMock,
                getWireGuardPeers: peersMock,
                getWireGuardStatus: vi.fn(async () => ({
                    data: makeStatus({
                        mode,
                        enabled: mode === 'LITE',
                        runtime: { service: mode === 'LITE' ? 'active' : 'inactive', wg: mode === 'LITE' ? 'up' : 'down' }
                    })
                }))
            }
        });
        await flush();
        expect(endpointMock).toHaveBeenCalledTimes(1);

        mode = 'AUS';
        await h.wrapper.get('.settings-wireguard-refresh').trigger('click');
        await flush();
        mode = 'LITE';
        await h.wrapper.get('.settings-wireguard-refresh').trigger('click');
        await flush();
        expect(endpointMock).toHaveBeenCalledTimes(2);
        expect(peersMock).toHaveBeenCalledTimes(2);

        // The stale first load settles while the second load is still pending:
        // it must not clear gatedDataLoading and allow overlapping refreshes.
        resolveOldEndpoint({ data: { type: 'FIXED_IP', host: 'stale.example.com' } });
        await flush();
        await h.wrapper.get('.settings-wireguard-refresh').trigger('click');
        await flush();
        expect(endpointMock).toHaveBeenCalledTimes(2);
        expect(peersMock).toHaveBeenCalledTimes(2);

        resolveNewEndpoint({ data: { type: 'FIXED_IP', host: 'fresh.example.com' } });
        await flush();
        expect((h.wrapper.get('.settings-wireguard-endpoint input[name="wireguardEndpointHost"]').element as HTMLInputElement).value)
            .toBe('fresh.example.com');

        // Once the newest load settles, the loading lock is released again.
        await h.wrapper.get('.settings-wireguard-refresh').trigger('click');
        await flush();
        expect(endpointMock).toHaveBeenCalledTimes(3);
        expect(peersMock).toHaveBeenCalledTimes(3);
        expect((h.wrapper.get('.settings-wireguard-endpoint input[name="wireguardEndpointHost"]').element as HTMLInputElement).value)
            .toBe('after.example.com');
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
            .toBe('WireGuard is off. Switch the experiment to Lite or Full before managing its endpoint, peers, routing or client configuration.');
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
        expect(statusText).toContain('Full mode is not supported by the installed backend; WireGuard was reset to Off (AUS).');
        expect(statusText).not.toContain('mode_full_not_supported');
        expect(h.wrapper.get('.settings-wireguard-status h4').text()).toBe('WireGuard server experiment');
        expect(h.wrapper.get('.settings-wireguard-status h5').text()).toBe('Runtime status');
        expect(h.wrapper.get('#wireguard-mode-title').text()).toBe('Mode and preflight');
        expect(h.wrapper.get('.settings-wireguard-mode-fieldset legend').text()).toBe('Experiment mode');
    });
});

describe('DeveloperWireGuardTab Full mode and routing editor', () => {
    it('shows Full mode distinctly with Phase 2b dual-stack, DNS, MTU 1280 and capability facts', async () => {
        const check = (id: string, status: string, value: string) => ({
            id,
            status,
            messageKey: 'adminconsole.developer.wireguard.check.' + id,
            value
        });
        const h = setup({
            mode: 'FULL',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_FULL_1, PEER_FULL_LAN] })),
                getWireGuardPreflight: vi.fn(async (target: string) => ({
                    data: makeReport({
                        targetMode: target,
                        warnings: 0,
                        requiresConfirmation: false,
                        checks: [
                            check('developer_mode', 'PASS', 'active'),
                            check('dns', 'PASS', 'enabled'),
                            check('dns_resolver', 'PASS', 'reachable'),
                            check('ipv6_feature', 'PASS', 'enabled'),
                            check('ipv6_global_address', 'PASS', 'present'),
                            check('ipv6_forwarding', 'PASS', 'enabled'),
                            check('ipv6_nat', 'PASS', 'available'),
                            check('ipv6_ula', 'PASS', 'present'),
                            check('ipv6_mtu', 'PASS', '1280')
                        ]
                    })
                }))
            }
        });
        await flush();

        expect(h.wrapper.findAll('.settings-wireguard-mode-option')).toHaveLength(3);
        expect(h.wrapper.find('input[name="wireguardMode"][value="FULL"]').exists()).toBe(true);
        expect(h.developer.getWireGuardPreflight).toHaveBeenCalledWith('FULL');

        const status = h.wrapper.get('.settings-wireguard-status');
        expect(status.attributes('data-mode')).toBe('FULL');
        expect(status.classes()).toContain('is-full-mode');
        expect(status.get('[data-testid="wireguard-status-mode"]').text()).toBe('Full (dual-stack IPv6 + DNS)');
        const activeNote = status.get('[data-testid="wireguard-full-active-note"]').text();
        expect(activeNote).toContain('Full mode active (Phase 2b)');
        expect(activeNote).toContain('dual-stack');
        expect(activeNote).toContain('MTU 1280');
        expect(activeNote).toContain('DNS push');
        expect(activeNote).toContain('no client-side kill switch');
        expect(activeNote).not.toContain('Phase 2a');
        expect(status.find('[data-testid="wireguard-phase2a-note"]').exists()).toBe(false);
        const phaseNote = status.get('[data-testid="wireguard-phase2b-note"]').text();
        expect(phaseNote).toContain('Full runs the dual-stack tunnel');
        expect(phaseNote).toContain('MTU 1280');
        expect(phaseNote).toContain('DNS push');
        expect(phaseNote).toContain('Lite stays IPv4-only');
        expect(status.text()).not.toContain('Phase 2a');
        expect(status.text()).not.toContain('deferred to Phase 2b');
        expect(status.text()).not.toContain('Not yet (Phase 2b)');

        const ipv6Panel = status.get('[data-testid="wireguard-ipv6-status"]');
        expect(ipv6Panel.text()).toContain('IPv6/DNS prerequisites');
        expect(status.get('[data-testid="wireguard-ipv6-prefix"]').text()).toBe('fd12:3456:789a:1::/64');
        expect(status.get('[data-testid="wireguard-ipv6-server"]').text()).toBe('fd12:3456:789a:1::1');
        expect(ipv6Panel.text()).toContain('DNS pushed');
        const dnsNote = status.get('[data-testid="wireguard-ipv6-dns-note"]').text();
        expect(dnsNote).toContain('FULL_TUNNEL client configs receive DNS push');
        expect(dnsNote).toContain('No RDNSS, DHCPv6 or RA');

        const capabilities = status.get('[data-testid="wireguard-capabilities"]');
        expect(capabilities.findAll('dt').map((entry) => entry.text())).toEqual([
            'API phase', 'MTU', 'DNS pushed', 'DNS servers', 'Per-peer routing API', 'IPv6 tunnel', 'DNS push'
        ]);
        expect(capabilities.findAll('dd').map((entry) => entry.text())).toEqual([
            '2', '1280', 'Yes', 'fd12:3456:789a:1::1, 10.13.13.1', 'Yes', 'Yes', 'Yes'
        ]);
        expect(status.text()).toContain('Phase 2b capabilities');

        const fullOption = h.wrapper.get('.settings-wireguard-mode-option[data-mode="FULL"]');
        expect(fullOption.text()).toContain('Full (dual-stack IPv6, DNS push)');
        expect(fullOption.text()).toContain('Dual-stack wg0 runtime');
        expect(fullOption.text()).toContain('MTU 1280');
        expect(h.wrapper.get('.settings-wireguard-mode').text()).toContain('preflight blocks activation when any hard gate fails');
        const fullWarning = h.wrapper.get('[data-testid="wireguard-full-warning"]');
        expect(fullWarning.attributes('role')).toBe('alert');
        expect(fullWarning.text()).toContain('dual-stack IPv6 tunnel');
        expect(fullWarning.text()).toContain('no client-side kill switch');
        expect(fullWarning.text()).toContain('do not restart wg0');
        expect(fullWarning.text()).not.toContain('IPv4-only');

        const preflight = h.wrapper.get('.settings-wireguard-preflight');
        expect(preflight.get('table caption').text()).toBe('Preflight checks for target mode Full (dual-stack IPv6 + DNS)');
        expect(preflight.text()).toContain('including IPv6/DNS gates in Full');
        expect(preflight.text()).toContain('IPv6 feature must be enabled for Full (IPv6 tunnel)');
        expect(preflight.text()).toContain('Persisted WireGuard ULA /64 prefix');
        expect(preflight.text()).toContain('Dual-stack WireGuard MTU (1280, IPv6 minimum)');
        expect(preflight.text()).toContain('Local eBlocker DNS listener on port 5300 is reachable for tunnel DNS');
        expect(preflight.text()).toContain('1280');
        expect(preflight.text()).toContain('reachable');
        expect(preflight.text()).not.toContain('ipv6_tunnel_deferred');
        expect(preflight.text()).not.toContain('Phase 2a');
        const preflightRows = preflight.findAll('tbody tr');
        expect(preflightRows).toHaveLength(9);
        expect(preflightRows.every((row) => row.text().includes('Passed'))).toBe(true);
        expect(preflight.get('.settings-wireguard-preflight-summary').text()).toBe('Preflight passed.');

        expect(h.wrapper.find('.settings-wireguard-endpoint form').exists()).toBe(true);
        expect(h.wrapper.get('[data-testid="wireguard-endpoint-ipv6-hint"]').text()).toContain('[addr]:51820');
        expect(h.wrapper.find('.settings-wireguard-peers table').exists()).toBe(true);
        expect(h.wrapper.find('[data-testid="wireguard-routing-lite-hint"]').exists()).toBe(false);
        const peersSection = h.wrapper.get('.settings-wireguard-peers');
        expect(peersSection.get('thead').text()).toContain('IPv6 address');
        expect(peersSection.text()).toContain('dual-stack with IPv6 address, AllowedIPs, MTU 1280');
        expect(peersSection.text()).not.toContain('IPv4-only client configuration');
        expect(peersSection.text()).not.toContain('Phase 2a');
        expect(h.wrapper.get('[data-testid="wireguard-peer-ipv6-1"]').text()).toBe('fd12:3456:789a:1::2/128');
        expect(h.wrapper.get('[data-testid="wireguard-peer-ipv6-3"]').text()).toBe('fd12:3456:789a:1::4/128');

        const routing = h.wrapper.get('[data-testid="wireguard-routing"]');
        expect(routing.text()).toContain('Per-peer routing (Full)');
        expect(routing.text()).toContain('Routing changes do not restart wg0');
        expect(routing.text()).toContain('IPv6 entries (including ::/0) are active in Full');
        expect(routing.text()).not.toContain('IPv6-only lists are rejected');
        expect(routing.text()).not.toContain('Phase 2b until');
        expect(routing.text()).not.toContain('stay inert');
        expect(routing.findAll('.settings-wireguard-routing-card')).toHaveLength(2);
        expect(routing.get('[data-testid="wireguard-resolved-allowed-ips-1"]').text()).toBe('0.0.0.0/0, ::/0');
        expect(routing.get('[data-testid="wireguard-resolved-allowed-ips-3"]').text())
            .toBe('192.168.0.0/16, 172.16.0.0/12, 10.0.0.0/8, 169.254.0.0/16, fc00::/7, fe80::/10');
        expect(routing.get('[data-routing-peer-id="1"] h5').text()).toContain('fd12:3456:789a:1::2/128');
        expect(routing.get('[data-routing-peer-id="3"] h5').text()).toContain('fd12:3456:789a:1::4/128');
        expect(routing.get('[data-testid="wireguard-routing-lan-warning-3"]').text())
            .toContain('LAN_ONLY without LAN access');
        expect(routing.find('[data-testid="wireguard-routing-lan-warning-1"]').exists()).toBe(false);
        expect(h.developer.setWireGuardPeerRouting).not.toHaveBeenCalled();
    });

    it('localizes the new Phase 2b preflight check IDs and falls back gracefully for a legacy ipv6_tunnel_deferred check', async () => {
        const check = (id: string, status: string, value: string) => ({
            id,
            status,
            messageKey: 'adminconsole.developer.wireguard.check.' + id,
            value
        });
        const legacyReport = makeReport({
            targetMode: 'FULL',
            warnings: 1,
            requiresConfirmation: true,
            checks: [
                check('ipv6_ula', 'FAIL', 'overlap'),
                check('ipv6_mtu', 'PASS', '1280'),
                check('dns_resolver', 'FAIL', 'unreachable'),
                check('ipv6_tunnel_deferred', 'WARN', 'ipv4RoutingOnly')
            ]
        });
        const h = setup({
            mode: 'AUS',
            language: 'de',
            developerOverrides: {
                getWireGuardPreflight: vi.fn(async () => ({ data: legacyReport }))
            }
        });
        await flush();
        const preflight = h.wrapper.get('.settings-wireguard-preflight');
        const rows = preflight.findAll('tbody tr');
        expect(rows).toHaveLength(4);
        expect(rows[0].text()).toContain('Fehlgeschlagen');
        expect(rows[0].text()).toContain('Gespeichertes WireGuard-ULA-/64-Präfix');
        expect(rows[0].text()).toContain('overlap');
        expect(rows[1].text()).toContain('Bestanden');
        expect(rows[1].text()).toContain('Dual-Stack-WireGuard-MTU (1280, IPv6-Minimum)');
        expect(rows[1].text()).toContain('1280');
        expect(rows[2].text()).toContain('Fehlgeschlagen');
        expect(rows[2].text()).toContain('Lokaler eBlocker-DNS-Listener auf Port 5300 ist für Tunnel-DNS erreichbar');
        expect(rows[2].text()).toContain('unreachable');
        // Obsolete Phase 2a check renders gracefully through the generic messageKey fallback
        // instead of showing a stale "deferred to Phase 2b" claim.
        expect(rows[3].text()).toContain('Warnung');
        expect(rows[3].text()).toContain('adminconsole.developer.wireguard.check.ipv6_tunnel_deferred');
        expect(rows[3].text()).not.toContain('Phase 2a');
        expect(rows[3].text()).not.toContain('Phase 2b');
        expect(h.wrapper.find('[data-testid="wireguard-full-warning"]').exists()).toBe(false);
    });

    it('requires FULL preflight, warning confirmation and sends confirmWarnings for AUS → FULL', async () => {
        let mode = 'AUS';
        const fullReport = makeReport({
            targetMode: 'FULL',
            warnings: 2,
            requiresConfirmation: true,
            checks: [
                {
                    id: 'developer_mode',
                    status: 'PASS',
                    messageKey: 'adminconsole.developer.wireguard.check.developer_mode',
                    value: 'active'
                },
                {
                    id: 'endpoint',
                    status: 'WARN',
                    messageKey: 'adminconsole.developer.wireguard.check.endpoint',
                    value: 'not configured'
                },
                {
                    id: 'vpn_connect',
                    status: 'WARN',
                    messageKey: 'adminconsole.developer.wireguard.check.vpn_connect',
                    value: '1'
                }
            ]
        });
        const h = setup({
            developerOverrides: {
                getWireGuardStatus: vi.fn(async () => ({
                    data: makeStatus({
                        mode,
                        enabled: mode !== 'AUS',
                        runtime: {
                            service: mode !== 'AUS' ? 'active' : 'inactive',
                            wg: mode !== 'AUS' ? 'up' : 'down'
                        }
                    })
                })),
                getWireGuardPreflight: vi.fn(async (target: string) => ({
                    data: target === 'FULL' ? fullReport : makeReport({ targetMode: target, warnings: 0 })
                })),
                setWireGuardMode: vi.fn(async (target: string) => {
                    mode = target;
                    return {
                        data: makeStatus({
                            mode,
                            enabled: mode !== 'AUS',
                            serverPublicKey: PUBLIC_KEY,
                            runtime: { service: 'active', wg: 'up' }
                        })
                    };
                }),
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_1] }))
            }
        });
        await flush();
        await h.wrapper.get('input[name="wireguardMode"][value="FULL"]').setValue();
        await settle();

        const fullWarning = h.wrapper.get('[data-testid="wireguard-full-warning"]');
        expect(fullWarning.attributes('role')).toBe('alert');
        expect(fullWarning.text()).toContain('dual-stack IPv6 tunnel');
        expect(fullWarning.text()).toContain('no client-side kill switch');
        expect(fullWarning.text()).not.toContain('IPv4-only');

        await h.wrapper.get('[data-testid="wireguard-apply-mode"]').trigger('click');
        await flush();

        expect(h.developer.getWireGuardPreflight).toHaveBeenLastCalledWith('FULL');
        expect(h.confirm).toHaveBeenCalledWith(expect.objectContaining({
            titleKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.CONFIRM.FULL_TITLE',
            textKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.CONFIRM.FULL_TEXT',
            textParams: { count: 2 },
            additionalTextKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.FULL_WARNING',
            okKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.CONFIRM.OK',
            cancelKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.CONFIRM.CANCEL'
        }));
        expect(h.developer.setWireGuardMode).toHaveBeenCalledWith('FULL', true);
        expect(h.wrapper.get('.settings-wireguard-status').attributes('data-mode')).toBe('FULL');
        expect(h.wrapper.get('.settings-wireguard-status [data-testid="wireguard-status-mode"]').text())
            .toBe('Full (dual-stack IPv6 + DNS)');
        expect(h.wrapper.find('[data-testid="wireguard-routing"]').exists()).toBe(true);
        expect(h.developer.getWireGuardEndpoint).toHaveBeenCalledTimes(1);
        expect(h.developer.getWireGuardPeers).toHaveBeenCalledTimes(1);
        expect(h.wrapper.get('.settings-wireguard-preflight tbody').text())
            .toContain('WireGuard server endpoint configuration.');
        expect(h.wrapper.get('.settings-wireguard-preflight tbody').text())
            .toContain('Active VPN Connect profiles are not affected by WireGuard.');
        expect(h.wrapper.get('.settings-wireguard-preflight-summary').text())
            .toContain('Preflight passed with 2 warning(s) that require confirmation.');
        expect(h.notifications.info).toHaveBeenCalledWith(
            'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.APPLIED',
            { mode: 'Full (dual-stack IPv6 + DNS)' }
        );
        expect(document.activeElement).toBe(h.wrapper.get('#wireguard-status-title').element);
    });

    it('blocks FULL apply without dialog when the FULL preflight is blocked', async () => {
        const blockedReport = makeReport({
            targetMode: 'FULL',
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
        });
        const h = setup({
            developerOverrides: {
                getWireGuardPreflight: vi.fn(async (target: string) => ({
                    data: target === 'FULL' ? blockedReport : makeReport({ targetMode: target, warnings: 0 })
                }))
            }
        });
        await flush();
        await h.wrapper.get('input[name="wireguardMode"][value="FULL"]').setValue();
        await settle();
        await h.wrapper.get('[data-testid="wireguard-apply-mode"]').trigger('click');
        await flush();

        expect(h.developer.getWireGuardPreflight).toHaveBeenLastCalledWith('FULL');
        expect(h.confirm).not.toHaveBeenCalled();
        expect(h.developer.setWireGuardMode).not.toHaveBeenCalled();
        const alert = h.wrapper.get('.settings-wireguard-mode .settings-wireguard-alert[role="alert"]');
        expect(alert.text()).toContain('Preflight blocked the change');
        expect(document.activeElement).toBe(alert.element);
        expect(h.wrapper.get('.settings-wireguard-status').attributes('data-mode')).toBe('AUS');
        expect(h.notifications.error).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.WIREGUARD.CONFLICT.PREFLIGHT_FAILED');
    });

    it('blocks FULL apply when the hard IPv6/DNS gates fail and localizes ipv6_ula, ipv6_mtu and dns_resolver', async () => {
        const blockedReport = makeReport({
            targetMode: 'FULL',
            blocked: true,
            passed: false,
            warnings: 0,
            checks: [
                {
                    id: 'ipv6_feature',
                    status: 'FAIL',
                    messageKey: 'adminconsole.developer.wireguard.check.ipv6_feature',
                    value: 'disabled'
                },
                {
                    id: 'ipv6_global_address',
                    status: 'FAIL',
                    messageKey: 'adminconsole.developer.wireguard.check.ipv6_global_address',
                    value: 'absent'
                },
                {
                    id: 'dns_resolver',
                    status: 'FAIL',
                    messageKey: 'adminconsole.developer.wireguard.check.dns_resolver',
                    value: 'unreachable'
                },
                {
                    id: 'ipv6_ula',
                    status: 'FAIL',
                    messageKey: 'adminconsole.developer.wireguard.check.ipv6_ula',
                    value: 'overlap'
                },
                {
                    id: 'ipv6_mtu',
                    status: 'PASS',
                    messageKey: 'adminconsole.developer.wireguard.check.ipv6_mtu',
                    value: '1280'
                }
            ]
        });
        const h = setup({
            developerOverrides: {
                getWireGuardPreflight: vi.fn(async (target: string) => ({
                    data: target === 'FULL' ? blockedReport : makeReport({ targetMode: target, warnings: 0 })
                }))
            }
        });
        await flush();
        await h.wrapper.get('input[name="wireguardMode"][value="FULL"]').setValue();
        await settle();
        await h.wrapper.get('[data-testid="wireguard-apply-mode"]').trigger('click');
        await flush();

        expect(h.developer.getWireGuardPreflight).toHaveBeenLastCalledWith('FULL');
        expect(h.confirm).not.toHaveBeenCalled();
        expect(h.developer.setWireGuardMode).not.toHaveBeenCalled();
        expect(h.wrapper.get('.settings-wireguard-status').attributes('data-mode')).toBe('AUS');
        const alert = h.wrapper.get('.settings-wireguard-mode [role="alert"]');
        expect(alert.text()).toContain('Preflight blocked the change');
        expect(document.activeElement).toBe(alert.element);
        const preflight = h.wrapper.get('.settings-wireguard-preflight');
        expect(preflight.text()).toContain('Failed checks block the mode change');
        const rows = preflight.findAll('tbody tr');
        expect(rows.map((row) => row.attributes('data-status'))).toEqual(['FAIL', 'FAIL', 'FAIL', 'FAIL', 'PASS']);
        expect(rows[2].text()).toContain('Local eBlocker DNS listener on port 5300 is reachable for tunnel DNS');
        expect(rows[2].text()).toContain('unreachable');
        expect(rows[3].text()).toContain('Persisted WireGuard ULA /64 prefix');
        expect(rows[3].text()).toContain('overlap');
        expect(rows[4].text()).toContain('Dual-stack WireGuard MTU (1280, IPv6 minimum)');
        expect(rows[4].text()).toContain('1280');
        expect(h.notifications.error).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.WIREGUARD.CONFLICT.PREFLIGHT_FAILED');
    });

    it('switches LITE → FULL, reloads peers so resolved AllowedIPs reflect FULL and shows the routing editor', async () => {
        let mode = 'LITE';
        let peers = [{
            ...PEER_1,
            allowedIp6: 'fd12:3456:789a:1::2/128',
            allowLanAccess: true,
            tunnelMode: 'LAN_ONLY',
            resolvedAllowedIps: ['0.0.0.0/0']
        }];
        const h = setup({
            mode: 'LITE',
            developerOverrides: {
                getWireGuardStatus: vi.fn(async () => ({
                    data: makeStatus({
                        mode,
                        enabled: true,
                        serverPublicKey: PUBLIC_KEY,
                        runtime: { service: 'active', wg: 'up' }
                    })
                })),
                getWireGuardPeers: vi.fn(async () => ({ data: peers })),
                setWireGuardMode: vi.fn(async (target: string) => {
                    mode = target;
                    if (target === 'FULL') {
                        peers = [{
                            ...peers[0],
                            resolvedAllowedIps: [
                                '192.168.0.0/16', '172.16.0.0/12', '10.0.0.0/8', '169.254.0.0/16',
                                'fc00::/7', 'fe80::/10'
                            ]
                        }];
                    }
                    return {
                        data: makeStatus({
                            mode,
                            enabled: true,
                            runtime: { service: 'active', wg: 'up' }
                        })
                    };
                })
            }
        });
        await flush();
        expect(h.wrapper.find('[data-testid="wireguard-routing"]').exists()).toBe(false);
        expect(h.wrapper.get('[data-testid="wireguard-routing-lite-hint"]').text())
            .toContain('available only in Full mode');
        expect(h.wrapper.find('[data-testid="wireguard-resolved-allowed-ips-1"]').exists()).toBe(false);
        expect(h.wrapper.find('[data-testid="wireguard-full-active-note"]').exists()).toBe(false);
        expect(h.wrapper.find('[data-testid="wireguard-peer-ipv6-1"]').exists()).toBe(false);
        expect(h.wrapper.get('[data-testid="wireguard-routing-lite-hint"]').text())
            .toContain('without IPv6, DNS push or MTU 1280');

        await h.wrapper.get('input[name="wireguardMode"][value="FULL"]').setValue();
        await settle();
        await h.wrapper.get('[data-testid="wireguard-apply-mode"]').trigger('click');
        await flush();

        expect(h.developer.setWireGuardMode).toHaveBeenCalledWith('FULL', true);
        expect(h.developer.getWireGuardPeers).toHaveBeenCalledTimes(2);
        expect(h.wrapper.find('[data-testid="wireguard-routing"]').exists()).toBe(true);
        expect(h.wrapper.find('[data-testid="wireguard-routing-lite-hint"]').exists()).toBe(false);
        expect(h.wrapper.get('[data-testid="wireguard-peer-ipv6-1"]').text()).toBe('fd12:3456:789a:1::2/128');
        expect(h.wrapper.get('[data-testid="wireguard-resolved-allowed-ips-1"]').text())
            .toBe('192.168.0.0/16, 172.16.0.0/12, 10.0.0.0/8, 169.254.0.0/16, fc00::/7, fe80::/10');
        const select = h.wrapper.get('select[name="wireguardRoutingMode-1"]');
        expect((select.element as HTMLSelectElement).value).toBe('LAN_ONLY');
        expect(h.wrapper.get('.settings-wireguard-status [data-testid="wireguard-status-mode"]').text())
            .toBe('Full (dual-stack IPv6 + DNS)');
    });

    it('downgrades FULL → LITE with a danger confirmation, skips preflight and hides routing', async () => {
        let mode = 'FULL';
        let peers = [{
            ...PEER_1,
            tunnelMode: 'CUSTOM',
            customAllowedIps: ['10.0.0.0/8'],
            resolvedAllowedIps: ['10.0.0.0/8']
        }];
        const h = setup({
            mode: 'FULL',
            developerOverrides: {
                getWireGuardStatus: vi.fn(async () => ({
                    data: makeStatus({
                        mode,
                        enabled: true,
                        serverPublicKey: PUBLIC_KEY,
                        runtime: { service: 'active', wg: 'up' }
                    })
                })),
                getWireGuardPeers: vi.fn(async () => ({ data: peers })),
                setWireGuardMode: vi.fn(async (target: string) => {
                    mode = target;
                    peers = [{ ...peers[0], resolvedAllowedIps: ['0.0.0.0/0'] }];
                    return {
                        data: makeStatus({
                            mode,
                            enabled: true,
                            runtime: { service: 'active', wg: 'up' }
                        })
                    };
                })
            }
        });
        await flush();
        const preflightsBefore = h.developer.getWireGuardPreflight.mock.calls.length;
        expect(h.developer.getWireGuardPreflight).toHaveBeenCalledWith('FULL');
        expect(h.wrapper.find('[data-testid="wireguard-routing"]').exists()).toBe(true);
        expect(h.wrapper.get('[data-testid="wireguard-resolved-allowed-ips-1"]').text()).toBe('10.0.0.0/8');

        await h.wrapper.get('input[name="wireguardMode"][value="LITE"]').setValue();
        await settle();
        await h.wrapper.get('[data-testid="wireguard-apply-mode"]').trigger('click');
        await flush();

        expect(h.developer.getWireGuardPreflight).toHaveBeenCalledTimes(preflightsBefore);
        expect(h.confirm).toHaveBeenCalledWith(expect.objectContaining({
            titleKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.CONFIRM.DOWNGRADE_TITLE',
            textKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.CONFIRM.DOWNGRADE_TEXT',
            okKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.CONFIRM.OK',
            cancelKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.CONFIRM.CANCEL',
            danger: true
        }));
        expect(h.developer.setWireGuardMode).toHaveBeenCalledWith('LITE', false);
        expect(h.wrapper.find('[data-testid="wireguard-routing"]').exists()).toBe(false);
        expect(h.wrapper.find('[data-testid="wireguard-routing-lite-hint"]').exists()).toBe(true);
        expect(h.wrapper.find('[data-testid="wireguard-full-active-note"]').exists()).toBe(false);
        expect(h.developer.getWireGuardPeers).toHaveBeenCalledTimes(2);
        expect(h.wrapper.get('.settings-wireguard-status').attributes('data-mode')).toBe('LITE');
        expect(h.notifications.info).toHaveBeenCalledWith(
            'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.APPLIED',
            { mode: 'Lite (IPv4)' }
        );
    });

    it('confirms FULL → AUS with a Full-specific danger dialog and clears gated state', async () => {
        let mode = 'FULL';
        const h = setup({
            mode: 'FULL',
            developerOverrides: {
                getWireGuardStatus: vi.fn(async () => ({
                    data: makeStatus({
                        mode,
                        enabled: mode !== 'AUS',
                        runtime: {
                            service: mode !== 'AUS' ? 'active' : 'inactive',
                            wg: mode !== 'AUS' ? 'up' : 'down'
                        }
                    })
                })),
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_1] })),
                setWireGuardMode: vi.fn(async (target: string) => {
                    mode = target;
                    return { data: makeStatus({ mode, enabled: false }) };
                })
            }
        });
        await flush();
        const preflightsBefore = h.developer.getWireGuardPreflight.mock.calls.length;
        await h.wrapper.get('input[name="wireguardMode"][value="AUS"]').setValue();
        await settle();
        await h.wrapper.get('[data-testid="wireguard-apply-mode"]').trigger('click');
        await flush();

        expect(h.developer.getWireGuardPreflight).toHaveBeenCalledTimes(preflightsBefore);
        expect(h.confirm).toHaveBeenCalledWith(expect.objectContaining({
            titleKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.CONFIRM.FULL_TO_AUS_TITLE',
            textKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.CONFIRM.FULL_TO_AUS_TEXT',
            danger: true
        }));
        expect(h.developer.setWireGuardMode).toHaveBeenCalledWith('AUS', false);
        expect(h.wrapper.get('.settings-wireguard-status').attributes('data-mode')).toBe('AUS');
        expect(h.wrapper.get('.settings-wireguard-status [data-testid="wireguard-status-mode"]').text())
            .toBe('Off (AUS)');
        expect(h.wrapper.find('[data-testid="wireguard-routing"]').exists()).toBe(false);
        expect(h.wrapper.find('[data-testid="wireguard-routing-unavailable"]').exists()).toBe(false);
        expect(h.wrapper.find('.settings-wireguard-endpoint form').exists()).toBe(false);
        expect(h.wrapper.find('.settings-wireguard-peers table').exists()).toBe(false);
        expect(h.wrapper.get('.settings-wireguard-endpoint [data-testid="wireguard-endpoint-gated"]').text())
            .toContain('Enable WireGuard Lite or Full');
        expect(h.developer.getWireGuardEndpoint).toHaveBeenCalledTimes(1);
        expect(h.developer.getWireGuardPeers).toHaveBeenCalledTimes(1);
        expect(h.developer.setWireGuardPeerRouting).not.toHaveBeenCalled();
    });

    it('keeps the previous mode and reconciles status when the mode switch fails with wireguardModeSwitchFailed', async () => {
        const h = setup({
            mode: 'FULL',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_1] })),
                setWireGuardMode: vi.fn(async () => {
                    throw new ApiError(500, 'Internal Server Error', 'adminconsole.developer.error.wireguardModeSwitchFailed');
                })
            }
        });
        await flush();
        await h.wrapper.get('input[name="wireguardMode"][value="LITE"]').setValue();
        await settle();
        await h.wrapper.get('[data-testid="wireguard-apply-mode"]').trigger('click');
        await flush();

        const alert = h.wrapper.get('.settings-wireguard-mode .settings-wireguard-alert[role="alert"]');
        expect(alert.text()).toBe('The WireGuard mode could not be switched. The previous mode was restored.');
        expect(h.notifications.error).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_MODE_SWITCH_FAILED');
        expect(h.wrapper.get('.settings-wireguard-status').attributes('data-mode')).toBe('FULL');
        expect(h.wrapper.find('[data-testid="wireguard-routing"]').exists()).toBe(true);
        expect((h.wrapper.get('input[name="wireguardMode"][value="FULL"]').element as HTMLInputElement).checked).toBe(true);
        expect(h.developer.getWireGuardStatus).toHaveBeenCalledTimes(2);
        expect(document.activeElement).toBe(alert.element);
    });

    it('maps invalid mode backend errors and reconciles to the server mode', async () => {
        const h = setup({
            developerOverrides: {
                setWireGuardMode: vi.fn(async () => {
                    throw new ApiError(400, 'Bad Request', 'adminconsole.developer.error.wireguardInvalidMode');
                })
            }
        });
        await flush();
        await h.wrapper.get('input[name="wireguardMode"][value="LITE"]').setValue();
        await settle();
        await h.wrapper.get('[data-testid="wireguard-apply-mode"]').trigger('click');
        await flush();

        const alert = h.wrapper.get('.settings-wireguard-mode .settings-wireguard-alert[role="alert"]');
        expect(alert.text()).toBe('Invalid WireGuard mode.');
        expect(h.notifications.error).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_INVALID_MODE');
        expect(h.wrapper.get('.settings-wireguard-status').attributes('data-mode')).toBe('AUS');
        expect((h.wrapper.get('input[name="wireguardMode"][value="AUS"]').element as HTMLInputElement).checked).toBe(true);
        expect(h.wrapper.find('[data-testid="wireguard-routing"]').exists()).toBe(false);
    });

    it('validates CUSTOM routing locally without calling the API', async () => {
        const h = setup({
            mode: 'FULL',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_1] }))
            }
        });
        await flush();
        const routing = h.wrapper.get('[data-testid="wireguard-routing"]');
        expect(routing.find('textarea[name="wireguardRoutingCustom-1"]').exists()).toBe(false);
        expect((routing.get('select[name="wireguardRoutingMode-1"]').element as HTMLSelectElement).value)
            .toBe('FULL_TUNNEL');
        expect(routing.get('[data-testid="wireguard-resolved-allowed-ips-1"]').text()).toBe('0.0.0.0/0');

        await routing.get('select[name="wireguardRoutingMode-1"]').setValue('CUSTOM');
        const textarea = routing.get('textarea[name="wireguardRoutingCustom-1"]');
        expect(textarea.attributes('aria-describedby')).toContain('wireguard-routing-custom-hint-1');
        const save = () => routing.get('[data-testid="wireguard-save-routing-1"]').trigger('click');

        // Empty list.
        await save();
        await flush();
        expect(h.developer.setWireGuardPeerRouting).not.toHaveBeenCalled();
        expect(routing.get('#wireguard-routing-error-1').text()).toContain('Enter at least one CIDR');
        expect(document.activeElement).toBe(routing.get('#wireguard-routing-error-1').element);
        expect(textarea.attributes('aria-invalid')).toBe('true');

        // Phase 2b: IPv6-only lists are no longer rejected client-side; an invalid mixed entry
        // reports the invalid CIDR rather than an IPv4-required error.
        await textarea.setValue('fd00::/8\n2001:db8::/32\nnot-a-cidr');
        await save();
        await flush();
        expect(h.developer.setWireGuardPeerRouting).not.toHaveBeenCalled();
        expect(routing.get('#wireguard-routing-error-1').text()).toContain('Invalid CIDR "not-a-cidr"');
        expect(routing.get('#wireguard-routing-error-1').text()).not.toContain('IPv4 CIDR');
        expect(routing.find('[data-testid="wireguard-routing-retry-1"]').exists()).toBe(false);

        // Malformed CIDR.
        await textarea.setValue('10.0.0.0/8\nnot-a-cidr');
        await save();
        await flush();
        expect(h.developer.setWireGuardPeerRouting).not.toHaveBeenCalled();
        expect(routing.get('#wireguard-routing-error-1').text()).toContain('Invalid CIDR "not-a-cidr"');

        // More than 64 entries.
        await textarea.setValue(Array.from({ length: 65 }, (_, index) => '10.0.' + (index + 1) + '.0/24').join('\n'));
        await save();
        await flush();
        expect(h.developer.setWireGuardPeerRouting).not.toHaveBeenCalled();
        expect(routing.get('#wireguard-routing-error-1').text()).toContain('at most 64 entries');

        // More than 4096 characters.
        await textarea.setValue('a'.repeat(4097));
        await save();
        await flush();
        expect(h.developer.setWireGuardPeerRouting).not.toHaveBeenCalled();
        expect(routing.get('#wireguard-routing-error-1').text()).toContain('exceeds 4096 input characters');
        expect(h.wrapper.findAll('.settings-wireguard-routing-card')).toHaveLength(1);
    });

    it('saves CUSTOM routing with canonical deduplicated CIDRs and updates effective AllowedIPs', async () => {
        let peer: any = {
            ...PEER_FULL_1,
            tunnelMode: 'FULL_TUNNEL',
            customAllowedIps: [],
            resolvedAllowedIps: ['0.0.0.0/0', '::/0']
        };
        const h = setup({
            mode: 'FULL',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: [peer] })),
                setWireGuardPeerRouting: vi.fn(async (id: number, mode: string, entries: string[]) => {
                    peer = {
                        ...peer,
                        tunnelMode: mode,
                        customAllowedIps: entries,
                        resolvedAllowedIps: entries
                    };
                    return { data: peer };
                })
            }
        });
        await flush();
        const routing = h.wrapper.get('[data-testid="wireguard-routing"]');
        expect(routing.get('[data-testid="wireguard-resolved-allowed-ips-1"]').text()).toBe('0.0.0.0/0, ::/0');
        await routing.get('select[name="wireguardRoutingMode-1"]').setValue('CUSTOM');
        const textarea = routing.get('textarea[name="wireguardRoutingCustom-1"]');
        await textarea.setValue('10.0.0.1/8\n  FD00:0:0:0::1/64  \n10.0.0.0/8');
        await routing.get('[data-testid="wireguard-save-routing-1"]').trigger('click');
        await flush();

        expect(h.developer.setWireGuardPeerRouting).toHaveBeenCalledTimes(1);
        expect(h.developer.setWireGuardPeerRouting).toHaveBeenCalledWith(1, 'CUSTOM', ['10.0.0.0/8', 'fd00::/64']);
        expect(routing.get('[data-testid="wireguard-resolved-allowed-ips-1"]').text()).toBe('10.0.0.0/8, fd00::/64');
        const notice = routing.get('#wireguard-routing-notice-1');
        expect(notice.text()).toContain('Routing updated for "laptop-alice"');
        expect(notice.text()).toContain('wg0 was not restarted');
        expect(document.activeElement).toBe(notice.element);
        expect((textarea.element as HTMLTextAreaElement).value).toBe('10.0.0.0/8\nfd00::/64');
        expect(h.notifications.info).toHaveBeenCalledWith(
            'ADMINCONSOLE.DEVELOPER.WIREGUARD.ROUTING.SAVED',
            { name: 'laptop-alice' }
        );
    });

    it('saves IPv6-only and mixed CUSTOM routing including ::/0 with dual-stack resolved AllowedIPs', async () => {
        let peer: any = {
            ...PEER_FULL_1,
            tunnelMode: 'FULL_TUNNEL',
            customAllowedIps: [],
            resolvedAllowedIps: ['0.0.0.0/0', '::/0']
        };
        const h = setup({
            mode: 'FULL',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: [peer] })),
                setWireGuardPeerRouting: vi.fn(async (id: number, mode: string, entries: string[]) => {
                    peer = {
                        ...peer,
                        tunnelMode: mode,
                        customAllowedIps: entries,
                        resolvedAllowedIps: entries
                    };
                    return { data: peer };
                })
            }
        });
        await flush();
        const routing = h.wrapper.get('[data-testid="wireguard-routing"]');
        const modeSelect = routing.get('select[name="wireguardRoutingMode-1"]');
        const textarea = () => routing.get('textarea[name="wireguardRoutingCustom-1"]');
        const save = () => routing.get('[data-testid="wireguard-save-routing-1"]').trigger('click');

        await modeSelect.setValue('CUSTOM');
        await textarea().setValue('FD00:0:0:0::1/8\n2001:0db8::/32\n::/0\nfd00::/8');
        await save();
        await flush();
        expect(h.developer.setWireGuardPeerRouting).toHaveBeenNthCalledWith(
            1, 1, 'CUSTOM', ['fd00::/8', '2001:db8::/32', '::/0']
        );
        expect(routing.get('[data-testid="wireguard-resolved-allowed-ips-1"]').text())
            .toBe('fd00::/8, 2001:db8::/32, ::/0');
        expect((textarea().element as HTMLTextAreaElement).value).toBe('fd00::/8\n2001:db8::/32\n::/0');
        expect(routing.find('[data-testid="wireguard-routing-lan-warning-1"]').exists()).toBe(false);

        await textarea().setValue('10.0.0.1/8\n2001:db8::/32');
        await save();
        await flush();
        expect(h.developer.setWireGuardPeerRouting).toHaveBeenNthCalledWith(
            2, 1, 'CUSTOM', ['10.0.0.0/8', '2001:db8::/32']
        );
        expect(routing.get('[data-testid="wireguard-resolved-allowed-ips-1"]').text())
            .toBe('10.0.0.0/8, 2001:db8::/32');
    });

    it('falls back to dual-stack static AllowedIPs when resolvedAllowedIps is empty', async () => {
        const peers = [
            { ...PEER_FULL_1, resolvedAllowedIps: [] },
            {
                ...PEER_FULL_LAN,
                tunnelMode: 'LAN_ONLY',
                resolvedAllowedIps: []
            },
            {
                ...PEER_FULL_1,
                id: 5,
                name: 'custom-v6',
                tunnelMode: 'CUSTOM',
                customAllowedIps: ['fd00::/8', '2001:db8::/32'],
                resolvedAllowedIps: []
            }
        ];
        const h = setup({
            mode: 'FULL',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: peers }))
            }
        });
        await flush();
        const routing = h.wrapper.get('[data-testid="wireguard-routing"]');
        expect(routing.get('[data-testid="wireguard-resolved-allowed-ips-1"]').text()).toBe('0.0.0.0/0, ::/0');
        expect(routing.get('[data-testid="wireguard-resolved-allowed-ips-3"]').text())
            .toBe('192.168.0.0/16, 172.16.0.0/12, 10.0.0.0/8, 169.254.0.0/16, fc00::/7, fe80::/10');
        expect(routing.get('[data-testid="wireguard-resolved-allowed-ips-5"]').text())
            .toBe('fd00::/8, 2001:db8::/32');
    });

    it('warns for LAN_ONLY without LAN access, saves LAN_ONLY with an empty list and clears the warning after enabling LAN access', async () => {
        let peer: any = {
            ...PEER_1,
            allowLanAccess: false,
            tunnelMode: 'LAN_ONLY',
            customAllowedIps: [],
            resolvedAllowedIps: [
                '192.168.0.0/16', '172.16.0.0/12', '10.0.0.0/8', '169.254.0.0/16', 'fc00::/7', 'fe80::/10'
            ]
        };
        const h = setup({
            mode: 'FULL',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: [peer] })),
                setWireGuardPeerLanAccess: vi.fn(async (id: number, allowLanAccess: boolean) => {
                    peer = { ...peer, allowLanAccess };
                    return { data: peer };
                }),
                setWireGuardPeerRouting: vi.fn(async (id: number, mode: string, entries: string[]) => {
                    peer = {
                        ...peer,
                        tunnelMode: mode,
                        customAllowedIps: entries,
                        resolvedAllowedIps: [
                            '192.168.0.0/16', '172.16.0.0/12', '10.0.0.0/8', '169.254.0.0/16', 'fc00::/7', 'fe80::/10'
                        ]
                    };
                    return { data: peer };
                })
            }
        });
        await flush();
        const routing = h.wrapper.get('[data-testid="wireguard-routing"]');
        const warning = () => routing.find('[data-testid="wireguard-routing-lan-warning-1"]');
        expect(warning().exists()).toBe(true);
        expect(warning().attributes('role')).toBe('alert');
        expect(warning().text()).toContain('firewall blocks traffic to the LAN');

        await routing.get('select[name="wireguardRoutingMode-1"]').setValue('CUSTOM');
        await settle();
        expect(warning().exists()).toBe(false);
        await routing.get('select[name="wireguardRoutingMode-1"]').setValue('LAN_ONLY');
        await settle();
        expect(warning().exists()).toBe(true);

        await routing.get('[data-testid="wireguard-save-routing-1"]').trigger('click');
        await flush();
        expect(h.developer.setWireGuardPeerRouting).toHaveBeenCalledWith(1, 'LAN_ONLY', []);
        expect(routing.get('[data-testid="wireguard-resolved-allowed-ips-1"]').text())
            .toBe('192.168.0.0/16, 172.16.0.0/12, 10.0.0.0/8, 169.254.0.0/16, fc00::/7, fe80::/10');

        const peersSection = h.wrapper.get('.settings-wireguard-peers');
        const toggle = peersSection.get('input[type="checkbox"]');
        await toggle.setValue(true);
        await flush();
        expect(h.developer.setWireGuardPeerLanAccess).toHaveBeenCalledWith(1, true);
        expect(warning().exists()).toBe(false);
    });

    it('surfaces backend routing errors without optimistic state and allows retry', async () => {
        let peer: any = {
            ...PEER_FULL_1,
            tunnelMode: 'FULL_TUNNEL',
            customAllowedIps: [],
            resolvedAllowedIps: ['0.0.0.0/0', '::/0']
        };
        let calls = 0;
        const h = setup({
            mode: 'FULL',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: [peer] })),
                setWireGuardPeerRouting: vi.fn(async (id: number, mode: string, entries: string[]) => {
                    calls += 1;
                    if (calls === 1) {
                        throw new ApiError(400, 'Bad Request', 'adminconsole.developer.error.wireguardInvalidCustomRoutes');
                    }
                    peer = {
                        ...peer,
                        tunnelMode: mode,
                        customAllowedIps: entries,
                        resolvedAllowedIps: entries
                    };
                    return { data: peer };
                })
            }
        });
        await flush();
        const routing = h.wrapper.get('[data-testid="wireguard-routing"]');
        await routing.get('select[name="wireguardRoutingMode-1"]').setValue('CUSTOM');
        await routing.get('textarea[name="wireguardRoutingCustom-1"]').setValue('10.0.0.0/8');
        await routing.get('[data-testid="wireguard-save-routing-1"]').trigger('click');
        await flush();

        const error = routing.get('#wireguard-routing-error-1');
        expect(error.text()).toContain('Invalid custom routing CIDRs. Use canonical IPv4/IPv6 CIDRs');
        expect(error.text()).toContain('IPv4-only, IPv6-only and mixed lists are allowed');
        expect(error.text()).not.toContain('until Phase 2b');
        expect(document.activeElement).toBe(error.element);
        expect(h.notifications.error).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_INVALID_CUSTOM_ROUTES');
        // No optimistic state: server-resolved AllowedIPs stay unchanged, the draft keeps the input.
        expect(routing.get('[data-testid="wireguard-resolved-allowed-ips-1"]').text()).toBe('0.0.0.0/0, ::/0');
        expect((routing.get('select[name="wireguardRoutingMode-1"]').element as HTMLSelectElement).value).toBe('CUSTOM');
        expect((routing.get('textarea[name="wireguardRoutingCustom-1"]').element as HTMLTextAreaElement).value)
            .toBe('10.0.0.0/8');

        const retry = routing.find('[data-testid="wireguard-routing-retry-1"]');
        expect(retry.exists()).toBe(true);
        await retry.trigger('click');
        await flush();
        expect(h.developer.setWireGuardPeerRouting).toHaveBeenCalledTimes(2);
        expect(routing.find('#wireguard-routing-error-1').exists()).toBe(false);
        expect(routing.get('[data-testid="wireguard-resolved-allowed-ips-1"]').text()).toBe('10.0.0.0/8');
        expect(routing.find('#wireguard-routing-notice-1').exists()).toBe(true);
    });

    it('maps routing network errors to the offline message', async () => {
        const h = setup({
            mode: 'FULL',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_1] })),
                setWireGuardPeerRouting: vi.fn(async () => {
                    throw new ApiError(0, 'timeout', undefined);
                })
            }
        });
        await flush();
        const routing = h.wrapper.get('[data-testid="wireguard-routing"]');
        await routing.get('select[name="wireguardRoutingMode-1"]').setValue('LAN_ONLY');
        await routing.get('[data-testid="wireguard-save-routing-1"]').trigger('click');
        await flush();
        expect(routing.get('#wireguard-routing-error-1').text())
            .toContain('The request failed. The eBlocker may be unreachable or the request timed out.');
        expect(routing.find('[data-testid="wireguard-routing-retry-1"]').exists()).toBe(true);
        expect(h.notifications.error).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.WIREGUARD.ERROR.OFFLINE');
    });

    it('reconciles and hides the routing editor when the backend returns 404 routing unavailable', async () => {
        let routingAvailable = true;
        const h = setup({
            mode: 'FULL',
            developerOverrides: {
                getWireGuardStatus: vi.fn(async () => ({
                    data: makeStatus({
                        mode: 'FULL',
                        enabled: true,
                        capabilities: { routingApi: routingAvailable, phase: 2 }
                    })
                })),
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_1] })),
                setWireGuardPeerRouting: vi.fn(async () => {
                    routingAvailable = false;
                    throw new ApiError(404, 'Not Found', 'adminconsole.developer.error.wireguardRoutingUnavailable');
                })
            }
        });
        await flush();
        const routing = h.wrapper.get('[data-testid="wireguard-routing"]');
        await routing.get('select[name="wireguardRoutingMode-1"]').setValue('LAN_ONLY');
        await routing.get('[data-testid="wireguard-save-routing-1"]').trigger('click');
        await flush();

        expect(h.notifications.error).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_ROUTING_UNAVAILABLE');
        expect(h.wrapper.find('[data-testid="wireguard-routing"]').exists()).toBe(false);
        expect(h.wrapper.get('[data-testid="wireguard-routing-unavailable"]').text())
            .toContain('does not expose the per-peer routing API');
        expect(h.wrapper.get('.settings-wireguard-status').attributes('data-mode')).toBe('FULL');
        expect(h.developer.getWireGuardStatus).toHaveBeenCalledTimes(2);
    });

    it('hides the routing editor when FULL lacks capabilities.routingApi', async () => {
        const h = setup({
            mode: 'AUS',
            developerOverrides: {
                getWireGuardStatus: vi.fn(async () => ({
                    data: makeStatus({
                        mode: 'FULL',
                        enabled: true,
                        capabilities: { routingApi: false, phase: 2 }
                    })
                })),
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_1] }))
            }
        });
        await flush();
        expect(h.wrapper.get('.settings-wireguard-status').attributes('data-mode')).toBe('FULL');
        expect(h.wrapper.find('[data-testid="wireguard-routing"]').exists()).toBe(false);
        expect(h.wrapper.get('[data-testid="wireguard-routing-unavailable"]').text())
            .toContain('does not expose the per-peer routing API');
        expect(h.wrapper.find('.settings-wireguard-peers table').exists()).toBe(true);
        expect(h.developer.setWireGuardPeerRouting).not.toHaveBeenCalled();
    });

    it('keeps AUS gating unchanged and makes no routing API calls in AUS', async () => {
        const h = setup();
        await flush();
        expect(h.developer.getWireGuardStatus).toHaveBeenCalledTimes(1);
        expect(h.developer.getWireGuardPreflight).toHaveBeenCalledTimes(1);
        expect(h.developer.getWireGuardEndpoint).not.toHaveBeenCalled();
        expect(h.developer.getWireGuardPeers).not.toHaveBeenCalled();
        expect(h.developer.setWireGuardPeerRouting).not.toHaveBeenCalled();
        expect(h.wrapper.find('[data-testid="wireguard-routing"]').exists()).toBe(false);
        expect(h.wrapper.find('[data-testid="wireguard-routing-unavailable"]').exists()).toBe(false);
        expect(h.wrapper.find('[data-testid="wireguard-routing-lite-hint"]').exists()).toBe(false);
        expect(h.wrapper.find('[data-testid="wireguard-endpoint-gated"]').exists()).toBe(true);
        expect(h.wrapper.find('[data-testid="wireguard-peers-gated"]').exists()).toBe(true);
    });

    it('renders German Full mode and routing editor strings with parity', async () => {
        const h = setup({
            language: 'de',
            mode: 'FULL',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_FULL_LAN] }))
            }
        });
        await flush();
        const status = h.wrapper.get('.settings-wireguard-status');
        expect(status.text()).toContain('Full (Dual-Stack IPv6 + DNS)');
        expect(status.text()).toContain('Full-Modus aktiv (Phase 2b)');
        expect(status.text()).toContain('Funktionen in Phase 2b');
        expect(status.text()).toContain('IPv6 und Tunnel-DNS');
        expect(status.text()).toContain('Server-IPv6-Adresse');
        expect(status.text()).toContain('Dual-Stack-wg0-Laufzeit');
        expect(status.text()).not.toContain('Phase 2a');
        expect(status.text()).not.toContain('Noch nicht (Phase 2b)');
        expect(status.get('[data-testid="wireguard-mtu"]').text()).toBe('1280');
        expect(status.get('[data-testid="wireguard-dns-pushed"]').text()).toBe('Ja');
        expect(status.get('[data-testid="wireguard-dns-servers"]').text()).toBe('fd12:3456:789a:1::1, 10.13.13.1');
        expect(status.get('[data-testid="wireguard-ipv6-server"]').text()).toBe('fd12:3456:789a:1::1');
        expect(status.get('[data-testid="wireguard-cap-ipv6-tunnel"]').text()).toBe('Ja');
        expect(status.get('[data-testid="wireguard-cap-dns-push"]').text()).toBe('Ja');
        expect(status.get('[data-testid="wireguard-ipv6-dns-note"]').text()).toContain('DNS-Push (<ula>::1, 10.13.13.1)');
        const fullOption = h.wrapper.get('.settings-wireguard-mode-option[data-mode="FULL"]');
        expect(fullOption.text()).toContain('Full (Dual-Stack IPv6, DNS-Push)');
        expect(fullOption.text()).toContain('Dual-Stack-wg0-Laufzeit');
        const fullWarning = h.wrapper.get('[data-testid="wireguard-full-warning"]');
        expect(fullWarning.text()).toContain('Dual-Stack-IPv6-Tunnel');
        expect(fullWarning.text()).toContain('keinen clientseitigen Kill-Switch');
        expect(fullWarning.text()).toContain('den Tunnel');
        expect(fullWarning.text()).not.toContain('das Tunnel');
        expect(fullWarning.text()).not.toContain('Phase 2a');
        const routing = h.wrapper.get('[data-testid="wireguard-routing"]');
        expect(routing.text()).toContain('Routing pro Peer (Full)');
        expect(routing.text()).toContain('Routing-Änderungen starten wg0 nicht neu');
        expect(routing.text()).toContain('IPv6-Einträge (einschließlich ::/0) sind in Full aktiv');
        expect(routing.text()).not.toContain('reine IPv6-Listen werden abgelehnt');
        expect(routing.text()).not.toContain('Phase 2b');
        expect(routing.text()).toContain('LAN_ONLY ohne LAN-Zugriff');
        expect(routing.text()).toContain('Effektive Client-AllowedIPs (IPv4 + IPv6)');
        expect(routing.get('[data-testid="wireguard-resolved-allowed-ips-3"]').text())
            .toBe('192.168.0.0/16, 172.16.0.0/12, 10.0.0.0/8, 169.254.0.0/16, fc00::/7, fe80::/10');
        expect(routing.get('[data-testid="wireguard-save-routing-3"]').text()).toBe('Routing speichern');
        expect(h.wrapper.get('.settings-wireguard-preflight table caption').text())
            .toBe('Vorprüfungs-Checks für Zielmodus Full (Dual-Stack IPv6 + DNS)');
        expect(h.wrapper.get('.settings-wireguard-peers thead').text()).toContain('IPv6-Adresse');
        expect(h.wrapper.get('[data-testid="wireguard-peer-ipv6-3"]').text()).toBe('fd12:3456:789a:1::4/128');
    });

    it('localizes the Phase 2b boot failure ipv6_prerequisites_missing in English and German', async () => {
        const status = (lastError: string) => makeStatus({
            mode: 'FULL',
            enabled: false,
            lastError,
            runtime: { service: 'inactive', wg: 'down' }
        });
        const en = setup({
            mode: 'AUS',
            developerOverrides: {
                getWireGuardStatus: vi.fn(async () => ({ data: status('ipv6_prerequisites_missing') }))
            }
        });
        await flush();
        const enText = en.wrapper.get('.settings-wireguard-status').text();
        expect(enText).toContain('WireGuard Full was not started at boot because IPv6 or DNS prerequisites are missing');
        expect(enText).toContain('Fix the prerequisites and apply Full again.');
        expect(enText).not.toContain('ipv6_prerequisites_missing');
        expect(en.wrapper.get('[data-testid="wireguard-full-not-running-note"]').text())
            .toContain('Full mode is selected (Phase 2b), but the WireGuard server is not running');

        const de = setup({
            language: 'de',
            mode: 'AUS',
            developerOverrides: {
                getWireGuardStatus: vi.fn(async () => ({ data: status('ipv6_prerequisites_missing') }))
            }
        });
        await flush();
        const deText = de.wrapper.get('.settings-wireguard-status').text();
        expect(deText).toContain('WireGuard Full wurde beim Systemstart nicht gestartet, weil IPv6- oder DNS-Voraussetzungen fehlen');
        expect(deText).toContain('Beheben Sie die Voraussetzungen und wenden Sie Full erneut an.');
        expect(deText).not.toContain('ipv6_prerequisites_missing');
    });
});

describe('DeveloperWireGuardTab review-130 edge states', () => {
    it('uses the normal LITE preflight flow when FULL is persisted but not running', async () => {
        const fullNotRunning = makeStatus({
            mode: 'FULL',
            enabled: false,
            lastError: 'boot_start_failed',
            runtime: { service: 'inactive', wg: 'down' }
        });
        let mode: 'FULL' | 'LITE' = 'FULL';
        const h = setup({
            mode: 'AUS',
            developerOverrides: {
                getWireGuardStatus: vi.fn(async () => ({
                    data: mode === 'FULL'
                        ? fullNotRunning
                        : makeStatus({
                            mode: 'LITE',
                            enabled: true,
                            serverPublicKey: PUBLIC_KEY,
                            runtime: { service: 'active', wg: 'up' }
                        })
                })),
                getWireGuardPreflight: vi.fn(async (target: string) => ({
                    data: target === 'FULL'
                        ? makeReport({
                            targetMode: 'FULL',
                            warnings: 2,
                            requiresConfirmation: true,
                            checks: [
                                {
                                    id: 'developer_mode',
                                    status: 'PASS',
                                    messageKey: 'adminconsole.developer.wireguard.check.developer_mode',
                                    value: 'active'
                                },
                                {
                                    id: 'endpoint',
                                    status: 'WARN',
                                    messageKey: 'adminconsole.developer.wireguard.check.endpoint',
                                    value: 'not configured'
                                },
                                {
                                    id: 'vpn_connect',
                                    status: 'WARN',
                                    messageKey: 'adminconsole.developer.wireguard.check.vpn_connect',
                                    value: '1'
                                }
                            ]
                        })
                        : makeReport({
                            targetMode: 'LITE',
                            warnings: 1,
                            requiresConfirmation: true,
                            checks: [{
                                id: 'ipv6_lite_leak',
                                status: 'WARN',
                                messageKey: 'adminconsole.developer.wireguard.check.ipv6_lite_leak',
                                value: 'feature=true,global=true'
                            }]
                        })
                })),
                setWireGuardMode: vi.fn(async (target: string) => {
                    mode = target === 'LITE' ? 'LITE' : 'FULL';
                    return {
                        data: makeStatus({
                            mode,
                            enabled: true,
                            runtime: { service: 'active', wg: 'up' }
                        })
                    };
                }),
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_1] }))
            }
        });
        await flush();

        const status = h.wrapper.get('.settings-wireguard-status');
        expect(status.attributes('data-mode')).toBe('FULL');
        expect(status.get('[data-testid="wireguard-status-mode"]').text()).toBe('Full (dual-stack IPv6 + DNS)');
        expect(status.find('[data-testid="wireguard-full-active-note"]').exists()).toBe(false);
        const notRunning = status.get('[data-testid="wireguard-full-not-running-note"]');
        expect(notRunning.text()).toContain('Full mode is selected (Phase 2b), but the WireGuard server is not running');
        expect(notRunning.text()).toContain('switching to Lite uses the normal preflight flow and starts wg0');
        expect(notRunning.text()).not.toContain('Phase 2a');
        const initialPreflight = h.wrapper.get('.settings-wireguard-preflight');
        expect(initialPreflight.text()).toContain('WireGuard server endpoint configuration.');
        expect(initialPreflight.text()).toContain('Active VPN Connect profiles are not affected by WireGuard.');
        expect(initialPreflight.text()).not.toContain('ipv6_tunnel_deferred');
        expect(status.text()).toContain('WireGuard could not be started at boot.');
        const preflight = () => h.wrapper.get('.settings-wireguard-preflight');
        expect(preflight().text()).toContain('Read-only checks for target mode Full (dual-stack IPv6 + DNS)');
        expect(preflight().get('table caption').text()).toBe('Preflight checks for target mode Full (dual-stack IPv6 + DNS)');

        // Selecting LITE keeps the loaded FULL report labelled consistently until the apply preflight runs.
        await h.wrapper.get('input[name="wireguardMode"][value="LITE"]').setValue();
        await settle();
        expect(preflight().text()).toContain('Read-only checks for target mode Full (dual-stack IPv6 + DNS)');
        expect(preflight().get('table caption').text()).toBe('Preflight checks for target mode Full (dual-stack IPv6 + DNS)');

        await h.wrapper.get('[data-testid="wireguard-apply-mode"]').trigger('click');
        await flush();

        expect(h.developer.getWireGuardPreflight).toHaveBeenLastCalledWith('LITE');
        expect(h.confirm).toHaveBeenCalledTimes(1);
        expect(h.confirm.mock.calls[0][0]).toMatchObject({
            titleKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.CONFIRM.LITE_TITLE',
            textKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.CONFIRM.LITE_TEXT',
            textParams: { count: 1 },
            additionalTextKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.IPV6_WARNING',
            okKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.CONFIRM.OK',
            cancelKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.CONFIRM.CANCEL'
        });
        expect(h.confirm.mock.calls[0][0]?.titleKey)
            .not.toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.CONFIRM.DOWNGRADE_TITLE');
        expect(h.developer.setWireGuardMode).toHaveBeenCalledWith('LITE', true);
        expect(h.wrapper.get('.settings-wireguard-status').attributes('data-mode')).toBe('LITE');
        expect(h.wrapper.find('[data-testid="wireguard-full-not-running-note"]').exists()).toBe(false);
        expect(h.wrapper.find('[data-testid="wireguard-full-active-note"]').exists()).toBe(false);
        expect(h.wrapper.get('.settings-wireguard-preflight table caption').text())
            .toBe('Preflight checks for target mode Lite (IPv4)');
        expect(h.wrapper.get('.settings-wireguard-preflight').text())
            .toContain('Read-only checks for target mode Lite (IPv4)');
        expect(h.confirm).toHaveBeenCalledTimes(1);
    });

    it('uses the generic AUS confirmation when persisted FULL is not running', async () => {
        let mode: 'FULL' | 'AUS' = 'FULL';
        const h = setup({
            mode: 'AUS',
            developerOverrides: {
                getWireGuardStatus: vi.fn(async () => ({
                    data: makeStatus({ mode, enabled: false, runtime: { service: 'inactive', wg: 'down' } })
                })),
                getWireGuardPeers: vi.fn(async () => ({ data: [] })),
                setWireGuardMode: vi.fn(async (target: string) => {
                    mode = target === 'AUS' ? 'AUS' : 'FULL';
                    return { data: makeStatus({ mode, enabled: false }) };
                })
            }
        });
        await flush();
        await h.wrapper.get('input[name="wireguardMode"][value="AUS"]').setValue();
        await settle();
        await h.wrapper.get('[data-testid="wireguard-apply-mode"]').trigger('click');
        await flush();

        expect(h.confirm).toHaveBeenCalledTimes(1);
        expect(h.confirm.mock.calls[0][0]).toMatchObject({
            titleKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.CONFIRM.AUS_TITLE',
            textKey: 'ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.CONFIRM.AUS_TEXT',
            danger: true
        });
        expect(h.confirm.mock.calls[0][0]?.titleKey)
            .not.toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.CONFIRM.FULL_TO_AUS_TITLE');
        expect(h.developer.setWireGuardMode).toHaveBeenCalledWith('AUS', false);
    });

    it('ignores a late routing save success after the mode changes away from FULL', async () => {
        let mode: 'FULL' | 'LITE' = 'FULL';
        let peer: any = { ...PEER_1 };
        let resolveRouting: ((value: any) => void) | undefined;
        const deferred = new Promise((resolve) => {
            resolveRouting = resolve;
        });
        const h = setup({
            mode: 'FULL',
            developerOverrides: {
                getWireGuardStatus: vi.fn(async () => ({
                    data: makeStatus({
                        mode,
                        enabled: true,
                        serverPublicKey: PUBLIC_KEY,
                        runtime: { service: 'active', wg: 'up' }
                    })
                })),
                getWireGuardPeers: vi.fn(async () => ({ data: [peer] })),
                setWireGuardPeerRouting: vi.fn(() => deferred)
            }
        });
        await flush();
        const routing = h.wrapper.get('[data-testid="wireguard-routing"]');
        await routing.get('select[name="wireguardRoutingMode-1"]').setValue('LAN_ONLY');
        await routing.get('[data-testid="wireguard-save-routing-1"]').trigger('click');
        await flush();
        expect(h.developer.setWireGuardPeerRouting).toHaveBeenCalledTimes(1);
        // While a routing save is in flight, mode controls are locked.
        expect(h.wrapper.get('input[name="wireguardMode"][value="LITE"]').attributes('disabled')).toBeDefined();
        expect((routing.get('[data-testid="wireguard-save-routing-1"]').element as HTMLButtonElement).disabled).toBe(true);

        // Simulate an external mode change through Refresh status while the request is pending.
        mode = 'LITE';
        await buttonByText(h.wrapper, 'Refresh status').trigger('click');
        await flush();
        expect(h.wrapper.get('.settings-wireguard-status').attributes('data-mode')).toBe('LITE');
        expect(h.wrapper.find('[data-testid="wireguard-routing"]').exists()).toBe(false);

        peer = {
            ...PEER_1,
            tunnelMode: 'LAN_ONLY',
            customAllowedIps: [],
            resolvedAllowedIps: ['192.168.0.0/16', '172.16.0.0/12', '10.0.0.0/8', '169.254.0.0/16']
        };
        resolveRouting!({ data: peer });
        await flush();
        expect(h.notifications.info).not.toHaveBeenCalledWith(
            'ADMINCONSOLE.DEVELOPER.WIREGUARD.ROUTING.SAVED',
            expect.anything()
        );
        expect(h.wrapper.find('[id^="wireguard-routing-notice-"]').exists()).toBe(false);
        expect(h.wrapper.find('[data-testid="wireguard-routing"]').exists()).toBe(false);

        // Re-entering FULL rebuilds the draft from the server peer without a stale notice.
        mode = 'FULL';
        await buttonByText(h.wrapper, 'Refresh status').trigger('click');
        await flush();
        expect(h.wrapper.find('[data-testid="wireguard-routing"]').exists()).toBe(true);
        expect(h.wrapper.find('[id^="wireguard-routing-notice-"]').exists()).toBe(false);
        expect((h.wrapper.get('select[name="wireguardRoutingMode-1"]').element as HTMLSelectElement).value)
            .toBe('LAN_ONLY');
        expect(h.wrapper.get('[data-testid="wireguard-resolved-allowed-ips-1"]').text())
            .toBe('192.168.0.0/16, 172.16.0.0/12, 10.0.0.0/8, 169.254.0.0/16');
    });

    it('ignores a late routing save failure after the mode changes away from FULL', async () => {
        let mode: 'FULL' | 'LITE' = 'FULL';
        let rejectRouting: ((reason?: any) => void) | undefined;
        const deferred = new Promise((_, reject) => {
            rejectRouting = reject;
        });
        const h = setup({
            mode: 'FULL',
            developerOverrides: {
                getWireGuardStatus: vi.fn(async () => ({
                    data: makeStatus({
                        mode,
                        enabled: true,
                        runtime: { service: 'active', wg: 'up' }
                    })
                })),
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_1] })),
                setWireGuardPeerRouting: vi.fn(() => deferred)
            }
        });
        await flush();
        const routing = h.wrapper.get('[data-testid="wireguard-routing"]');
        await routing.get('select[name="wireguardRoutingMode-1"]').setValue('LAN_ONLY');
        await routing.get('[data-testid="wireguard-save-routing-1"]').trigger('click');
        await flush();
        expect(h.developer.setWireGuardPeerRouting).toHaveBeenCalledTimes(1);

        mode = 'LITE';
        await buttonByText(h.wrapper, 'Refresh status').trigger('click');
        await flush();
        expect(h.wrapper.get('.settings-wireguard-status').attributes('data-mode')).toBe('LITE');

        rejectRouting!(new ApiError(400, 'Bad Request', 'adminconsole.developer.error.wireguardInvalidCustomRoutes'));
        await flush();
        expect(h.notifications.error).not.toHaveBeenCalled();
        expect(h.wrapper.find('[id^="wireguard-routing-error-"]').exists()).toBe(false);
        expect(h.wrapper.find('[data-testid="wireguard-routing"]').exists()).toBe(false);
    });

    it('keeps the preflight target note consistent with the displayed report until re-run', async () => {
        const h = setup({
            mode: 'LITE',
            developerOverrides: {
                getWireGuardPeers: vi.fn(async () => ({ data: [PEER_1] })),
                getWireGuardPreflight: vi.fn(async (target: string) => ({
                    data: makeReport({
                        targetMode: target,
                        warnings: 1,
                        requiresConfirmation: true,
                        checks: target === 'FULL'
                            ? [
                                {
                                    id: 'developer_mode',
                                    status: 'PASS',
                                    messageKey: 'adminconsole.developer.wireguard.check.developer_mode',
                                    value: 'active'
                                },
                                {
                                    id: 'ipv6_ula',
                                    status: 'PASS',
                                    messageKey: 'adminconsole.developer.wireguard.check.ipv6_ula',
                                    value: 'present'
                                },
                                {
                                    id: 'ipv6_mtu',
                                    status: 'PASS',
                                    messageKey: 'adminconsole.developer.wireguard.check.ipv6_mtu',
                                    value: '1280'
                                },
                                {
                                    id: 'dns_resolver',
                                    status: 'PASS',
                                    messageKey: 'adminconsole.developer.wireguard.check.dns_resolver',
                                    value: 'reachable'
                                }
                            ]
                            : [
                                {
                                    id: 'developer_mode',
                                    status: 'PASS',
                                    messageKey: 'adminconsole.developer.wireguard.check.developer_mode',
                                    value: 'active'
                                },
                                {
                                    id: 'ipv6_lite_leak',
                                    status: 'WARN',
                                    messageKey: 'adminconsole.developer.wireguard.check.ipv6_lite_leak',
                                    value: 'feature=true,global=true'
                                }
                            ]
                    })
                }))
            }
        });
        await flush();
        const preflight = () => h.wrapper.get('.settings-wireguard-preflight');
        const caption = () => preflight().get('table caption').text();

        expect(preflight().text()).toContain('Read-only checks for target mode Lite (IPv4)');
        expect(caption()).toBe('Preflight checks for target mode Lite (IPv4)');

        await h.wrapper.get('input[name="wireguardMode"][value="FULL"]').setValue();
        await settle();
        expect(preflight().text()).toContain('Read-only checks for target mode Lite (IPv4)');
        expect(caption()).toBe('Preflight checks for target mode Lite (IPv4)');
        expect(preflight().text()).not.toContain('Persisted WireGuard ULA /64 prefix');

        await h.wrapper.get('[data-testid="wireguard-run-preflight"]').trigger('click');
        await flush();
        expect(h.developer.getWireGuardPreflight).toHaveBeenLastCalledWith('FULL');
        expect(preflight().text()).toContain('Read-only checks for target mode Full (dual-stack IPv6 + DNS)');
        expect(caption()).toBe('Preflight checks for target mode Full (dual-stack IPv6 + DNS)');
        expect(preflight().text()).toContain('Dual-stack WireGuard MTU (1280, IPv6 minimum)');
        expect(preflight().text()).toContain('Persisted WireGuard ULA /64 prefix');
        expect(preflight().text()).toContain('Local eBlocker DNS listener on port 5300 is reachable for tunnel DNS');
        expect(preflight().text()).not.toContain('ipv6_tunnel_deferred');

        await h.wrapper.get('input[name="wireguardMode"][value="LITE"]').setValue();
        await settle();
        expect(preflight().text()).toContain('Read-only checks for target mode Full (dual-stack IPv6 + DNS)');
        expect(caption()).toBe('Preflight checks for target mode Full (dual-stack IPv6 + DNS)');
        expect(preflight().text()).toContain('Persisted WireGuard ULA /64 prefix');

        await h.wrapper.get('[data-testid="wireguard-run-preflight"]').trigger('click');
        await flush();
        expect(h.developer.getWireGuardPreflight).toHaveBeenLastCalledWith('LITE');
        expect(preflight().text()).toContain('Read-only checks for target mode Lite (IPv4)');
        expect(caption()).toBe('Preflight checks for target mode Lite (IPv4)');
        expect(preflight().text()).not.toContain('Persisted WireGuard ULA /64 prefix');
        expect(preflight().text()).toContain('Lite is IPv4-only');
    });
});
