import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick, reactive } from 'vue';
import { ApiError } from '../shared/api/http';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { settingsContextKey, type SettingsContext } from '../settings/context';
import { AdminApiClient } from '../settings/services/AdminApi';
import {
    canonicalizeWireGuardProviderAddress,
    canonicalizeWireGuardProviderDnsServer,
    DEVELOPER_WIREGUARD_PROVIDER_BASE_PATH,
    DeveloperService,
    isValidWireGuardProviderKey,
    normalizeWireGuardProviderDnsMode,
    normalizeWireGuardProviderImportResult,
    normalizeWireGuardProviderPreflightReport,
    normalizeWireGuardProviderProfile,
    normalizeWireGuardProviderState,
    normalizeWireGuardProviderStatus,
    validateWireGuardProviderCustomRoutes,
    WIREGUARD_PROVIDER_SECRET_MASK,
    wireGuardProviderCheckLabelKey,
    wireGuardProviderEffectiveAllowedIps,
    wireGuardProviderEffectiveMtu,
    wireGuardProviderErrorInfo,
    wireGuardProviderFieldErrorKey,
    wireGuardProviderImportWarningKey,
    wireGuardProviderReasonDetail,
    wireGuardModeErrorKey
} from '../settings/services/developer';
import DeveloperWireGuardProviderTab from '../settings/components/developer/DeveloperWireGuardProviderTab.vue';
import DeveloperWireGuardTab from '../settings/components/developer/DeveloperWireGuardTab.vue';
import { createMockFetch, makeResponse, settle, type MockFetch } from './helpers';

const BASE = DEVELOPER_WIREGUARD_PROVIDER_BASE_PATH;
const KEY_A = 'A'.repeat(43) + '=';
const KEY_B = 'B'.repeat(43) + '=';
const KEY_C = 'C'.repeat(43) + '=';
const KEY_PSK = 'D'.repeat(43) + '=';
const KEY_RAW_PRIVATE = 'E'.repeat(43) + '=';
const SECRET_PRIVATE = 'SYNTHETIC-PRIVATE-KEY-NEVER-RENDER';
const SECRET_PSK = 'SYNTHETIC-PSK-NEVER-RENDER';
const SECRET_CONFIG = '[Interface]\nPrivateKey = SYNTHETIC-PRIVATE-KEY\nAddress = 10.20.0.2/32\n\n[Peer]\nPublicKey = ' + KEY_B + '\nEndpoint = vpn.example.com:51820\n';

function makeStatus(overrides: Record<string, any> = {}): Record<string, any> {
    return {
        state: 'DISABLED',
        enabled: false,
        activeProfileId: null,
        activeProfileName: null,
        interfaceName: 'wg1',
        route: null,
        addresses: [],
        endpointHost: null,
        endpointResolvedIp: null,
        endpointPort: null,
        latestHandshakeEpochSeconds: null,
        latestHandshakeAgeSeconds: null,
        rxBytes: 0,
        txBytes: 0,
        guardActive: false,
        killSwitchActive: false,
        killSwitchConfigured: false,
        ipv6Blocked: false,
        assignedDeviceIds: [],
        dnsMode: null,
        dnsResolverAttached: false,
        lastError: null,
        serverMode: 'AUS',
        retryAttempt: 0,
        retryInSeconds: null,
        helper: {
            iface: 'wg1',
            wg: 'down',
            peers: 0,
            error: null,
            moduleAvailable: true,
            toolsAvailable: true,
            peerTelemetry: []
        },
        capabilities: {
            phase: '3b',
            ipv4Tunnel: true,
            ipv6Tunnel: true,
            dnsResolver: true,
            dnsLeakValidation: true,
            killSwitchPolicy: true,
            degradedRetry: true,
            profileSwitching: true,
            deviceAssignment: true,
            clientConfigExport: true,
            deferred: []
        },
        ...overrides
    };
}

function makePeer(overrides: Record<string, any> = {}): Record<string, any> {
    return {
        publicKey: KEY_B,
        hasPresharedKey: true,
        endpoint: 'vpn.example.com',
        port: 51820,
        persistentKeepalive: 25,
        ...overrides
    };
}

function makeProfile(overrides: Record<string, any> = {}): Record<string, any> {
    return {
        id: 1,
        name: 'office-vpn',
        description: 'Synthetic office profile',
        enabled: false,
        hasPrivateKey: true,
        hasPresharedKey: true,
        publicKey: KEY_A,
        addresses: ['10.20.0.2/32', 'fd00:1234::2/128'],
        dnsServers: ['1.1.1.1', '2606:4700:4700::1111'],
        dnsMode: 'PROFILE',
        mtu: null,
        effectiveMtu: 1280,
        routingMode: 'FULL_TUNNEL',
        customAllowedIps: [],
        effectiveAllowedIps: ['0.0.0.0/0', '::/0'],
        killSwitch: true,
        acceptDnsLeak: false,
        deviceIds: [] as string[],
        peers: [makePeer()],
        ...overrides
    };
}

function makeCheck(id: string, status: string, value: string): Record<string, any> {
    return {
        id,
        status,
        messageKey: 'adminconsole.developer.wireguard.provider.check.' + id,
        value
    };
}

function makePreflight(overrides: Record<string, any> = {}): Record<string, any> {
    return {
        profileId: 1,
        passed: true,
        blocked: false,
        requiresConfirmation: false,
        warnings: 0,
        error: null,
        checks: [
            makeCheck('developer_mode', 'PASS', 'active'),
            makeCheck('server_mode_exclusion', 'PASS', 'AUS'),
            makeCheck('profile_validation', 'PASS', 'valid'),
            makeCheck('endpoint_resolution', 'PASS', 'vpn.example.com->203.0.113.10'),
            makeCheck('dns_leak_risk', 'PASS', 'profile_dns_via_tunnel'),
            makeCheck('ipv6_readiness', 'PASS', 'dual_stack')
        ],
        ...overrides
    };
}

function makeImportPreview(overrides: Record<string, any> = {}): Record<string, any> {
    return makeProfile({
        id: 0,
        name: 'imported-profile',
        enabled: false,
        deviceIds: [],
        ...overrides
    });
}

function makeDeveloperStub(state: { active: boolean }, overrides: Record<string, any> = {}): Record<string, any> {
    return {
        state,
        isActive: () => state.active === true,
        getWireGuardProviderStatus: vi.fn(async () => ({ data: makeStatus() })),
        getWireGuardProviderProfiles: vi.fn(async () => ({ data: [makeProfile()] })),
        getWireGuardProviderProfile: vi.fn(async (id: number) => ({ data: makeProfile({ id }) })),
        createWireGuardProviderProfile: vi.fn(async (input: any) => ({
            data: makeProfile({ id: 9, name: input.name, enabled: false, ...input, peers: (input.peers || []).map((p: any) => ({ ...p, hasPresharedKey: Boolean(p.presharedKey) })) })
        })),
        updateWireGuardProviderProfile: vi.fn(async (id: number, input: any) => ({
            data: makeProfile({ id, ...input, peers: (input.peers || []).map((p: any) => ({ ...p, hasPresharedKey: Boolean(p.presharedKey) || true })) })
        })),
        deleteWireGuardProviderProfile: vi.fn(async () => ({ data: true })),
        getWireGuardProviderRouting: vi.fn(async (id: number) => ({
            data: { profileId: id, routingMode: 'FULL_TUNNEL', customAllowedIps: [], effectiveAllowedIps: ['0.0.0.0/0', '::/0'], effectiveMtu: 1280 }
        })),
        updateWireGuardProviderRouting: vi.fn(async (id: number, routingMode: string, customAllowedIps: string[]) => ({
            data: { profileId: id, routingMode, customAllowedIps, effectiveAllowedIps: customAllowedIps, effectiveMtu: 1280 }
        })),
        setWireGuardProviderDevices: vi.fn(async (id: number, deviceIds: string[]) => ({
            data: makeProfile({ id, deviceIds })
        })),
        setWireGuardProviderEnabled: vi.fn(async (id: number, enabled: boolean) => ({
            data: makeStatus({ state: enabled ? 'CONNECTED' : 'DISABLED', enabled, activeProfileId: enabled ? id : null, activeProfileName: enabled ? 'office-vpn' : null })
        })),
        getWireGuardProviderPreflight: vi.fn(async () => ({ data: makePreflight() })),
        importWireGuardProviderConf: vi.fn(async (_conf: string, _name: string, commit: boolean) => ({
            data: commit
                ? { valid: true, committed: true, errors: [], warnings: [], preview: makeImportPreview(), profile: makeImportPreview({ id: 5 }) }
                : { valid: true, committed: false, errors: [], warnings: [], preview: makeImportPreview(), profile: null }
        })),
        generateWireGuardProviderKeypair: vi.fn(async (id: number) => ({ data: { profileId: id, publicKey: KEY_C } })),
        resetWireGuardProvider: vi.fn(async () => ({ data: makeStatus() })),
        getWireGuardProviderClientConfig: vi.fn(async (id: number) => ({ data: { profileId: id, configuration: SECRET_CONFIG } })),
        getWireGuardProviderQrCode: vi.fn(async (id: number) => ({
            blob: new Blob(['synthetic-qr-bytes'], { type: 'image/png' }),
            filename: 'wireguard-provider-' + id + '.png',
            contentType: 'image/png'
        })),
        ...overrides
    };
}

interface SetupOptions {
    language?: 'en' | 'de';
    active?: boolean;
    profiles?: Record<string, any>[];
    status?: Record<string, any>;
    devices?: Array<{ id: string; name: string; ipAddresses?: string[]; displayIpAddresses?: string }>;
    developerOverrides?: Record<string, any>;
    confirm?: (options?: Record<string, any>) => Promise<unknown>;
    triggerDownload?: (blob: Blob, contentType: string, filename: string) => boolean;
}

const wrappers: VueWrapper[] = [];

function setup(options: SetupOptions = {}) {
    const state = reactive({ active: options.active !== false });
    const overrides: Record<string, any> = { ...(options.developerOverrides || {}) };
    if (options.profiles && !overrides.getWireGuardProviderProfiles) {
        overrides.getWireGuardProviderProfiles = vi.fn(async () => ({ data: options.profiles }));
    }
    if (options.status && !overrides.getWireGuardProviderStatus) {
        overrides.getWireGuardProviderStatus = vi.fn(async () => ({ data: options.status }));
    }
    const developer = makeDeveloperStub(state, overrides);
    const i18n = createI18n(settingsMessages, options.language || 'en');
    const notifications = { info: vi.fn(), warning: vi.fn(), error: vi.fn() };
    const confirm = vi.fn(options.confirm || (async () => true));
    const triggerDownload = vi.fn(options.triggerDownload || (() => true));
    const fileDownload = { triggerDownload, download: vi.fn() };
    const device = {
        getAll: vi.fn(async () => ({ data: options.devices || [] }))
    };
    const logger = { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
    const ctx = {
        i18n,
        notifications,
        dialogService: { confirm },
        fileDownload,
        device,
        logger,
        developer
    } as unknown as SettingsContext;
    const wrapper = mount(DeveloperWireGuardProviderTab, {
        attachTo: document.body,
        global: { provide: { [settingsContextKey]: ctx } }
    });
    wrappers.push(wrapper);
    return { wrapper, developer, state, i18n, notifications, confirm, triggerDownload, fileDownload, device, logger, ctx };
}

async function flush(): Promise<void> {
    await settle(200);
    await nextTick();
    await settle(60);
}

function deferred<T>() {
    let resolve!: (value: T) => void;
    let reject!: (reason?: unknown) => void;
    const promise = new Promise<T>((res, rej) => {
        resolve = res;
        reject = rej;
    });
    return { promise, resolve, reject };
}

function buttonByTestId(wrapper: any, testId: string) {
    const element = wrapper.find('[data-testid="' + testId + '"]');
    if (!element.exists()) {
        throw new Error('Element not found: ' + testId);
    }
    return element;
}

let createObjectURL: ReturnType<typeof vi.fn>;
let revokeObjectURL: ReturnType<typeof vi.fn>;

beforeEach(() => {
    createObjectURL = vi.fn(() => 'blob:provider-qr');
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
            // already unmounted
        }
    });
    vi.useRealTimers();
    vi.restoreAllMocks();
    document.body.innerHTML = '';
});

describe('DeveloperService WireGuard provider API', () => {
    function makeService(mock: MockFetch) {
        const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
        const logger = { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
        return { service: new DeveloperService(api, logger), logger };
    }

    it('calls all provider endpoints with expected method, path, headers and normalized data', async () => {
        const statusView = makeStatus({
            state: 'CONNECTED', enabled: true, activeProfileId: 1, activeProfileName: 'office-vpn',
            addresses: ['10.20.0.2/32'], endpointHost: 'vpn.example.com', endpointResolvedIp: '203.0.113.10',
            endpointPort: 51820, latestHandshakeEpochSeconds: 1798622400, latestHandshakeAgeSeconds: 12,
            rxBytes: 2048, txBytes: 4096, guardActive: false, killSwitchActive: false, killSwitchConfigured: true,
            ipv6Blocked: false, assignedDeviceIds: ['dev-1'], dnsMode: 'PROFILE', dnsResolverAttached: true,
            retryAttempt: 0, retryInSeconds: null
        });
        const profile = makeProfile({ id: 1 });
        const mock = createMockFetch({
            ['GET ' + BASE + '/status']: { body: statusView },
            ['GET ' + BASE + '/profiles']: { body: [profile] },
            ['GET ' + BASE + '/profiles/1']: { body: profile },
            ['POST ' + BASE + '/profiles']: (request: any) => ({ status: 201, body: { ...profile, id: 2, ...request.body } }),
            ['PUT ' + BASE + '/profiles/1']: (request: any) => ({ body: { ...profile, ...request.body } }),
            ['DELETE ' + BASE + '/profiles/1']: { body: true },
            ['PUT ' + BASE + '/profiles/1/devices']: (request: any) => ({ body: { ...profile, deviceIds: request.body.deviceIds } }),
            ['PUT ' + BASE + '/profiles/1/enabled']: { body: makeStatus({ state: 'CONNECTED', enabled: true, activeProfileId: 1 }) },
            ['PUT ' + BASE + '/profiles/1/routing']: (request: any) => ({ body: { profileId: 1, ...request.body, effectiveAllowedIps: request.body.customAllowedIps, effectiveMtu: 1280 } }),
            ['GET ' + BASE + '/profiles/1/routing']: { body: { profileId: 1, routingMode: 'CUSTOM', customAllowedIps: ['10.20.0.0/16'], effectiveAllowedIps: ['10.20.0.0/16'], effectiveMtu: 1280 } },
            ['POST ' + BASE + '/profiles/1/keypair?confirm=true']: { body: { profileId: 1, publicKey: KEY_C } },
            ['GET ' + BASE + '/preflight?profileId=1']: { body: makePreflight() },
            ['GET ' + BASE + '/preflight']: { body: makePreflight({ profileId: null }) },
            ['POST ' + BASE + '/reset']: { body: makeStatus() },
            ['GET ' + BASE + '/profiles/1/client-config']: { body: { profileId: 1, configuration: SECRET_CONFIG } },
            ['GET ' + BASE + '/profiles/1/qrcode']: () => makeResponse({
                blob: new Blob(['png-bytes'], { type: 'image/png' }),
                headers: { 'Content-Type': 'image/png', 'Cache-Control': 'no-store', 'Content-Disposition': 'inline; filename="wireguard-provider-1.png"' }
            }),
            ['POST ' + BASE + '/profiles/import?commit=true&name=imported']: (request: any) => ({
                status: 201,
                body: { valid: true, committed: true, errors: [], warnings: [], preview: makeImportPreview(), profile: makeImportPreview({ id: 5, name: request.body && request.body.includes('lab') ? 'lab' : 'imported' }) }
            }),
            ['POST ' + BASE + '/profiles/import']: { body: { valid: true, committed: false, errors: [], warnings: [], preview: makeImportPreview(), profile: null } }
        });
        const { service, logger } = makeService(mock);

        const status = await service.getWireGuardProviderStatus();
        expect(status.data.state).toBe('CONNECTED');
        expect(status.data.activeProfileId).toBe(1);
        expect(status.data.guardActive).toBe(false);
        expect(status.data.dnsResolverAttached).toBe(true);
        expect(status.data.capabilities?.phase).toBe('3b');
        expect(mock.find('GET', BASE + '/status')[0].headers.get('Authorization')).toBe('Bearer admin-jwt');

        const profiles = await service.getWireGuardProviderProfiles();
        expect(profiles.data).toHaveLength(1);
        expect(profiles.data[0].name).toBe('office-vpn');
        const loadedProfile = await service.getWireGuardProviderProfile(1);
        expect(loadedProfile.data.publicKey).toBe(KEY_A);

        const created = await service.createWireGuardProviderProfile({
            name: 'new-profile', description: '', addresses: ['10.20.0.3/32'],
            dnsServers: [], dnsMode: 'DEFAULT', mtu: null, routingMode: 'FULL_TUNNEL',
            customAllowedIps: [], killSwitch: true, acceptDnsLeak: false, deviceIds: [],
            peers: [{ publicKey: KEY_B, endpoint: 'vpn.example.com', port: 51820, persistentKeepalive: 25 }]
        });
        expect(created.status).toBe(201);
        expect(mock.find('POST', BASE + '/profiles')[0].body).toMatchObject({ name: 'new-profile', dnsMode: 'DEFAULT' });

        const updated = await service.updateWireGuardProviderProfile(1, {
            name: 'office-vpn', description: '', privateKey: WIREGUARD_PROVIDER_SECRET_MASK,
            addresses: ['10.20.0.2/32'], dnsServers: ['1.1.1.1'], dnsMode: 'PROFILE', mtu: 1400,
            routingMode: 'FULL_TUNNEL', customAllowedIps: [], killSwitch: true, acceptDnsLeak: false,
            deviceIds: ['dev-1'], peers: [{ publicKey: KEY_B, presharedKey: WIREGUARD_PROVIDER_SECRET_MASK, endpoint: 'vpn.example.com', port: 51820, persistentKeepalive: 25 }]
        });
        expect(updated.data.id).toBe(1);
        expect(mock.find('PUT', BASE + '/profiles/1')[0].body).toMatchObject({ privateKey: WIREGUARD_PROVIDER_SECRET_MASK });

        const devices = await service.setWireGuardProviderDevices(1, ['dev-1', 'dev-2'], true);
        expect(devices.data.deviceIds).toEqual(['dev-1', 'dev-2']);
        expect(mock.find('PUT', BASE + '/profiles/1/devices')[0].body).toEqual({ deviceIds: ['dev-1', 'dev-2'], force: true });

        const enabled = await service.setWireGuardProviderEnabled(1, true);
        expect(enabled.data.state).toBe('CONNECTED');
        expect(mock.find('PUT', BASE + '/profiles/1/enabled')[0].body).toEqual({ enabled: true });

        const routing = await service.updateWireGuardProviderRouting(1, 'CUSTOM', ['10.20.0.0/16']);
        expect(routing.data.effectiveAllowedIps).toEqual(['10.20.0.0/16']);
        expect(mock.find('PUT', BASE + '/profiles/1/routing')[0].body).toEqual({ routingMode: 'CUSTOM', customAllowedIps: ['10.20.0.0/16'] });
        const loadedRouting = await service.getWireGuardProviderRouting(1);
        expect(loadedRouting.data.routingMode).toBe('CUSTOM');

        const keypair = await service.generateWireGuardProviderKeypair(1, true);
        expect(keypair.data.publicKey).toBe(KEY_C);
        expect(mock.count('POST', BASE + '/profiles/1/keypair?confirm=true')).toBe(1);

        const preflight = await service.getWireGuardProviderPreflight(1);
        expect(preflight.data.checks.length).toBeGreaterThan(0);
        expect(preflight.data.blocked).toBe(false);
        const generalPreflight = await service.getWireGuardProviderPreflight(null);
        expect(generalPreflight.data.profileId).toBeNull();

        const importedPreview = await service.importWireGuardProviderConf('[Interface]\n', '', false);
        expect(importedPreview.data.valid).toBe(true);
        expect(importedPreview.data.committed).toBe(false);
        expect(mock.find('POST', BASE + '/profiles/import')[0].headers.get('Content-Type')).toContain('text/plain');
        expect(mock.find('POST', BASE + '/profiles/import')[0].body).toBe('[Interface]\n');

        const committed = await service.importWireGuardProviderConf('[Interface]\nAddress = 10.20.0.2/32\n', 'imported', true);
        expect(committed.status).toBe(201);
        expect(committed.data.committed).toBe(true);
        const importRequest = mock.find('POST', BASE + '/profiles/import?commit=true&name=imported')[0];
        expect(importRequest.headers.get('Content-Type')).toContain('text/plain');
        expect(importRequest.body).toContain('[Interface]');

        const config = await service.getWireGuardProviderClientConfig(1);
        expect(config.data).toEqual({ profileId: 1, configuration: SECRET_CONFIG });

        const qr = await service.getWireGuardProviderQrCode(1);
        expect(qr.blob).toBeInstanceOf(Blob);
        expect(qr.filename).toBe('wireguard-provider-1.png');
        expect(qr.contentType).toBe('image/png');

        const reset = await service.resetWireGuardProvider();
        expect(reset.data.state).toBe('DISABLED');
        expect(mock.find('POST', BASE + '/reset')[0].body).toEqual({});

        const deleted = await service.deleteWireGuardProviderProfile(1);
        expect(deleted.data).toBe(true);

        const logCalls = Object.values(logger).flatMap((fn: any) => fn.mock.calls);
        expect(JSON.stringify(logCalls)).not.toContain('SYNTHETIC-PRIVATE-KEY');
        expect(JSON.stringify(logCalls)).not.toContain(KEY_B);
    });

    it('returns the import result envelope for HTTP 400 invalid configurations and rejects oversize bodies locally', async () => {
        const invalidResult = {
            valid: false,
            committed: false,
            errors: [{ field: 'interface.PrivateKey', line: 2, code: 'private_key_required', message: 'Private key is required.' }],
            warnings: [{ code: 'listen_port_ignored', line: 4, field: 'interface.ListenPort', message: 'ignored' }],
            preview: null,
            profile: null
        };
        const mock = createMockFetch({
            ['POST ' + BASE + '/profiles/import']: { status: 400, body: invalidResult }
        });
        const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
        const logger = { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
        const service = new DeveloperService(api, logger);

        const result = await service.importWireGuardProviderConf('[Interface]\n', '', false);
        expect(result.status).toBe(400);
        expect(result.data.valid).toBe(false);
        expect(result.data.errors[0].code).toBe('private_key_required');
        expect(result.data.errors[0].line).toBe(2);
        expect(result.data.warnings[0].code).toBe('listen_port_ignored');

        const oversize = 'x'.repeat(64 * 1024 + 1);
        await expect(service.importWireGuardProviderConf(oversize, '', false)).rejects.toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.ERROR.BODY_TOO_LARGE');
        expect(mock.count('POST', BASE + '/profiles/import')).toBe(1);
    });

    it('normalizes malformed or partial rows without inventing fields or leaking secrets', () => {
        const rawProfile = {
            id: 7,
            name: 'raw',
            privateKey: SECRET_PRIVATE,
            presharedKey: SECRET_PSK,
            addresses: ['10.0.0.2/32', null, 42],
            dnsServers: 'not-an-array',
            peers: [{ publicKey: KEY_B, presharedKey: SECRET_PSK, hasPresharedKey: true, endpoint: 'vpn.example.com', port: 51820, persistentKeepalive: 25 }],
            extraUnknown: true
        };
        const normalizedProfile = normalizeWireGuardProviderProfile(rawProfile);
        expect(JSON.stringify(normalizedProfile)).not.toContain(SECRET_PRIVATE);
        expect(JSON.stringify(normalizedProfile)).not.toContain(SECRET_PSK);
        expect((normalizedProfile as any).privateKey).toBeUndefined();
        expect(normalizedProfile.addresses).toEqual(['10.0.0.2/32']);
        expect(normalizedProfile.dnsServers).toEqual([]);
        expect(normalizedProfile.enabled).toBe(false);
        expect(normalizedProfile.peers[0].hasPresharedKey).toBe(true);
        expect((normalizedProfile.peers[0] as any).presharedKey).toBeUndefined();

        const status = normalizeWireGuardProviderStatus({
            state: 'weird_state',
            enabled: 'yes',
            activeProfileId: '2',
            addresses: null,
            guardActive: true,
            retryAttempt: '3',
            retryInSeconds: 5,
            capabilities: { phase: '3b', ipv4Tunnel: true, deferred: null }
        });
        expect(status.state).toBe('WEIRD_STATE');
        expect(status.enabled).toBeUndefined();
        expect(status.activeProfileId).toBeNull();
        expect(status.addresses).toEqual([]);
        expect(status.guardActive).toBe(true);
        expect(status.retryAttempt).toBe(0);
        expect(status.retryInSeconds).toBe(5);
        expect(status.capabilities?.ipv4Tunnel).toBe(true);
        expect(status.capabilities?.ipv6Tunnel).toBeUndefined();
        expect(status.capabilities?.deferred).toEqual([]);

        expect(normalizeWireGuardProviderState(null)).toBe('DISABLED');
        expect(normalizeWireGuardProviderState(' degraded ')).toBe('DEGRADED');
        expect(normalizeWireGuardProviderDnsMode('default')).toBe('DEFAULT');
        expect(normalizeWireGuardProviderDnsMode('PROFILE')).toBe('PROFILE');
        expect(normalizeWireGuardProviderDnsMode(undefined)).toBe('PROFILE');

        const preflight = normalizeWireGuardProviderPreflightReport({ checks: [{ id: 'mtu', status: 'pass', value: 1280 }, null] });
        expect(preflight.checks).toHaveLength(2);
        expect(preflight.checks[0].status).toBe('PASS');
        expect(preflight.checks[0].value).toBe('');
        expect(preflight.blocked).toBe(false);

        const importResult = normalizeWireGuardProviderImportResult({ valid: true, errors: null, warnings: [{ code: 'persistent_keepalive_zero' }] });
        expect(importResult.valid).toBe(true);
        expect(importResult.committed).toBe(false);
        expect(importResult.errors).toEqual([]);
        expect(importResult.warnings[0].code).toBe('persistent_keepalive_zero');
        expect(importResult.preview).toBeNull();
    });

    it('mirrors backend validation: tunnel addresses, DNS literals, keys, custom routes, MTU and effective policy', () => {
        expect(isValidWireGuardProviderKey(KEY_A)).toBe(true);
        expect(isValidWireGuardProviderKey('short')).toBe(false);
        expect(isValidWireGuardProviderKey('A'.repeat(44))).toBe(false);

        expect(canonicalizeWireGuardProviderAddress(' 10.0.0.2/32 ')).toBe('10.0.0.2/32');
        expect(canonicalizeWireGuardProviderAddress('fd00:0:0:0:0:0:0:2/128')).toBe('fd00::2/128');
        expect(canonicalizeWireGuardProviderAddress('10.0.0.2/24')).toBeNull();
        expect(canonicalizeWireGuardProviderAddress('fd00::2/64')).toBeNull();
        expect(canonicalizeWireGuardProviderAddress('0.0.0.0/32')).toBeNull();
        expect(canonicalizeWireGuardProviderAddress('127.0.0.1/32')).toBeNull();
        expect(canonicalizeWireGuardProviderAddress('169.254.1.1/32')).toBeNull();
        expect(canonicalizeWireGuardProviderAddress('224.0.0.1/32')).toBeNull();
        expect(canonicalizeWireGuardProviderAddress('255.255.255.255/32')).toBeNull();
        expect(canonicalizeWireGuardProviderAddress('::/128')).toBeNull();
        expect(canonicalizeWireGuardProviderAddress('::1/128')).toBeNull();
        expect(canonicalizeWireGuardProviderAddress('fe80::1/128')).toBeNull();
        expect(canonicalizeWireGuardProviderAddress('ff02::1/128')).toBeNull();
        expect(canonicalizeWireGuardProviderAddress('10.0.0.2')).toBeNull();
        expect(canonicalizeWireGuardProviderAddress('10.0.0.2/32 extra')).toBeNull();

        expect(canonicalizeWireGuardProviderDnsServer('1.1.1.1')).toBe('1.1.1.1');
        expect(canonicalizeWireGuardProviderDnsServer('2606:4700:0:0:0:0:0:1111')).toBe('2606:4700::1111');
        expect(canonicalizeWireGuardProviderDnsServer('1.1.1.1/32')).toBeNull();
        expect(canonicalizeWireGuardProviderDnsServer('[2606:4700::1111]')).toBeNull();
        expect(canonicalizeWireGuardProviderDnsServer('fe80::1%eth0')).toBeNull();
        expect(canonicalizeWireGuardProviderDnsServer('dns.example.com')).toBeNull();

        const customOk = validateWireGuardProviderCustomRoutes(['10.20.0.1/16', 'FD00:0:0:0::1/32', '10.20.0.0/16']);
        expect(customOk.ok).toBe(true);
        expect(customOk.entries).toEqual(['10.20.0.0/16', 'fd00::/32']);
        expect(validateWireGuardProviderCustomRoutes([]).reason).toBe('empty');
        expect(validateWireGuardProviderCustomRoutes(['0.0.0.0/0']).reason).toBe('ambiguousFullTunnel');
        expect(validateWireGuardProviderCustomRoutes(['::/0']).ok).toBe(true);
        expect(validateWireGuardProviderCustomRoutes(['not-a-cidr']).reason).toBe('invalidEntry');
        expect(validateWireGuardProviderCustomRoutes(new Array(65).fill('10.0.0.0/8')).reason).toBe('tooMany');

        expect(wireGuardProviderEffectiveAllowedIps(['10.0.0.2/32'], 'FULL_TUNNEL', [])).toEqual(['0.0.0.0/0']);
        expect(wireGuardProviderEffectiveAllowedIps(['10.0.0.2/32', 'fd00::2/128'], 'FULL_TUNNEL', [])).toEqual(['0.0.0.0/0', '::/0']);
        expect(wireGuardProviderEffectiveAllowedIps(['10.0.0.2/32'], 'LAN_ONLY', [])).toEqual(['10.0.0.0/8', '172.16.0.0/12', '192.168.0.0/16', '169.254.0.0/16']);
        expect(wireGuardProviderEffectiveAllowedIps(['10.0.0.2/32', 'fd00::2/128'], 'LAN_ONLY', [])).toContain('fc00::/7');
        expect(wireGuardProviderEffectiveAllowedIps(['10.0.0.2/32'], 'CUSTOM', ['10.20.0.0/16'])).toEqual(['10.20.0.0/16']);

        expect(wireGuardProviderEffectiveMtu(['10.0.0.2/32'], null, 'FULL_TUNNEL', [])).toBe(1420);
        expect(wireGuardProviderEffectiveMtu(['10.0.0.2/32', 'fd00::2/128'], null, 'FULL_TUNNEL', [])).toBe(1280);
        expect(wireGuardProviderEffectiveMtu(['10.0.0.2/32'], null, 'CUSTOM', ['::/0'])).toBe(1280);
        expect(wireGuardProviderEffectiveMtu(['10.0.0.2/32'], 1380, 'FULL_TUNNEL', [])).toBe(1380);

        expect(wireGuardProviderCheckLabelKey('dns_leak_risk')).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.CHECK.DNS_LEAK_RISK');
        expect(wireGuardProviderCheckLabelKey({ id: 'unknown_check', status: 'PASS' })).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.CHECK.UNKNOWN');
        expect(wireGuardProviderFieldErrorKey('invalid_endpoint')).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FIELD_ERRORS.INVALID_ENDPOINT');
        expect(wireGuardProviderFieldErrorKey('weird code!')).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FIELD_ERRORS.GENERIC');
        expect(wireGuardProviderImportWarningKey('listen_port_ignored')).toContain('WARNING_LISTEN_PORT_IGNORED');
        expect(wireGuardProviderImportWarningKey('persistent_keepalive_zero')).toContain('WARNING_KEEPALIVE_ZERO');
        expect(wireGuardProviderImportWarningKey('other')).toContain('WARNING_GENERIC');

        const detail = wireGuardProviderReasonDetail('ipv6_feature:disabled');
        expect(detail?.key).toContain('REASON.CHECK_FAILED');
        expect(detail?.params).toEqual({ value: 'disabled' });
        expect(detail?.checkKey).toContain('CHECK.IPV6_FEATURE');
        expect(wireGuardProviderReasonDetail('profile_switch_failed')?.key).toContain('REASON.PROFILE_SWITCH_FAILED');
        expect(wireGuardProviderReasonDetail('dns_leak_risk:dns_leak_requires_profile_or_accept')?.key).toContain('REASON.DNS_LEAK_REQUIRED');
        expect(wireGuardProviderReasonDetail('totally_unknown')).toBeUndefined();
    });

    it('maps provider error envelopes, reasons, conflicts, field errors and network failures to localized keys', () => {
        const P = 'ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.';
        const conflict = { deviceId: 'dev-1', deviceName: 'Laptop', reason: 'TOR' };
        const preflight = makePreflight({ blocked: true, passed: false, warnings: 1 });

        const serverActive = wireGuardProviderErrorInfo(new ApiError(409, 'Conflict', {
            error: 'wireguard_server_active', messageKey: 'adminconsole.developer.error.wireguardProviderServerActive',
            profileId: 2, reason: 'server_mode_LITE'
        }));
        expect(serverActive.key).toBe(P + 'ERROR.WIREGUARD_SERVER_ACTIVE');
        expect(serverActive.reasonDetail?.key).toBe(P + 'REASON.SERVER_MODE_LITE');
        expect(serverActive.profileId).toBe(2);

        const switchFailed = wireGuardProviderErrorInfo(new ApiError(409, 'Conflict', {
            error: 'handshake_failed', reason: 'profile_switch_failed', profileId: 2
        }));
        expect(switchFailed.key).toBe(P + 'ERROR.SWITCH_FAILED');
        expect(switchFailed.reasonDetail?.key).toBe(P + 'REASON.PROFILE_SWITCH_FAILED');
        const serverConflict = wireGuardModeErrorKey(new ApiError(409, 'Conflict', { error: 'wireguard_provider_active', checks: [] }));
        expect(serverConflict).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.CONFLICT.WIREGUARD_PROVIDER_ACTIVE');

        expect(wireGuardProviderErrorInfo(new ApiError(409, '', { error: 'handshake_failed', reason: 'handshake_timeout' })).key)
            .toBe(P + 'ERROR.HANDSHAKE_TIMEOUT');
        expect(wireGuardProviderErrorInfo(new ApiError(409, '', { error: 'handshake_failed', reason: 'firewall_failed' })).key)
            .toBe(P + 'ERROR.FIREWALL_FAILED');
        expect(wireGuardProviderErrorInfo(new ApiError(409, '', { error: 'handshake_failed', reason: 'dns_failed' })).key)
            .toBe(P + 'ERROR.DNS_FAILED');
        expect(wireGuardProviderErrorInfo(new ApiError(409, '', { error: 'handshake_failed', reason: 'enable_failed' })).key)
            .toBe(P + 'ERROR.ENABLE_FAILED');
        expect(wireGuardProviderErrorInfo(new ApiError(409, '', { error: 'handshake_failed', reason: 'profile_restart_failed' })).key)
            .toBe(P + 'ERROR.RESTART_FAILED');
        expect(wireGuardProviderErrorInfo(new ApiError(409, '', { error: 'handshake_failed', reason: 'other' })).key)
            .toBe(P + 'ERROR.HANDSHAKE_FAILED');

        const ipv6Required = wireGuardProviderErrorInfo(new ApiError(409, '', {
            error: 'profile_invalid', reason: 'ipv6_address_required', profileId: 1,
            errors: [{ field: 'addresses', code: 'ipv6_address_required', message: 'IPv6 AllowedIPs require an IPv6 tunnel address.' }]
        }));
        expect(ipv6Required.key).toBe(P + 'ERROR.IPV6_ADDRESS_REQUIRED');
        expect(ipv6Required.errors[0].code).toBe('ipv6_address_required');

        const dnsLeak = wireGuardProviderErrorInfo(new ApiError(409, '', {
            error: 'profile_invalid', reason: 'dns_leak_risk:dns_leak_requires_profile_or_accept', preflight
        }));
        expect(dnsLeak.key).toBe(P + 'ERROR.DNS_LEAK_REQUIRED');
        expect(dnsLeak.reasonDetail?.key).toBe(P + 'REASON.DNS_LEAK_REQUIRED');
        expect(dnsLeak.preflight?.blocked).toBe(true);

        const preflightBlocked = wireGuardProviderErrorInfo(new ApiError(409, '', {
            error: 'profile_invalid', reason: 'ipv6_feature:disabled', preflight
        }));
        expect(preflightBlocked.key).toBe(P + 'ERROR.PREFLIGHT_BLOCKED');
        expect(preflightBlocked.reasonDetail?.key).toBe(P + 'REASON.CHECK_FAILED');
        expect(preflightBlocked.reasonDetail?.checkKey).toContain('CHECK.IPV6_FEATURE');

        expect(wireGuardProviderErrorInfo(new ApiError(409, '', { error: 'profile_invalid', reason: 'fwmark_exhausted' })).key)
            .toBe(P + 'ERROR.FWMARK_EXHAUSTED');
        expect(wireGuardProviderErrorInfo(new ApiError(409, '', { error: 'profile_invalid', reason: 'stored_profile_invalid' })).key)
            .toBe(P + 'ERROR.STORED_PROFILE_INVALID');
        expect(wireGuardProviderErrorInfo(new ApiError(409, '', { error: 'profile_invalid', reason: 'other' })).key)
            .toBe(P + 'ERROR.PROFILE_INVALID');

        const serverActiveReason = wireGuardProviderErrorInfo(new ApiError(409, '', {
            error: 'profile_invalid', reason: 'wireguard_server_active', profileId: 1,
            preflight: makePreflight({
                blocked: true, passed: false,
                checks: [makeCheck('server_mode_exclusion', 'FAIL', 'FULL')]
            })
        }));
        expect(serverActiveReason.key).toBe(P + 'ERROR.WIREGUARD_SERVER_ACTIVE');
        expect(serverActiveReason.reasonDetail?.key).toBe(P + 'REASON.WIREGUARD_SERVER_ACTIVE');
        expect(serverActiveReason.preflight?.blocked).toBe(true);

        const preflightReason = wireGuardProviderErrorInfo(new ApiError(409, '', {
            error: 'profile_invalid', reason: 'preflight_failed', profileId: 1,
            preflight: makePreflight({
                blocked: true, passed: false,
                checks: [makeCheck('ipv6_feature', 'FAIL', 'disabled')]
            })
        }));
        expect(preflightReason.key).toBe(P + 'ERROR.PREFLIGHT_BLOCKED');
        expect(preflightReason.reasonDetail?.key).toBe(P + 'REASON.CHECK_FAILED');
        expect(preflightReason.reasonDetail?.params).toEqual({ value: 'disabled' });
        expect(preflightReason.reasonDetail?.checkKey).toContain('CHECK.IPV6_FEATURE');

        const preflightReasonNoReport = wireGuardProviderErrorInfo(new ApiError(409, '', {
            error: 'profile_invalid', reason: 'preflight_failed'
        }));
        expect(preflightReasonNoReport.key).toBe(P + 'ERROR.PREFLIGHT_BLOCKED');
        expect(preflightReasonNoReport.reasonDetail?.key).toBe(P + 'REASON.PREFLIGHT_FAILED');
        expect(wireGuardProviderReasonDetail('wireguard_server_active')?.key).toBe(P + 'REASON.WIREGUARD_SERVER_ACTIVE');
        expect(wireGuardProviderReasonDetail('preflight_failed')?.key).toBe(P + 'REASON.PREFLIGHT_FAILED');

        const masked = wireGuardProviderErrorInfo(new ApiError(400, '', {
            error: 'profile_invalid', messageKey: 'adminconsole.developer.error.wireguardProviderInvalidProfile',
            errors: [{ field: 'peers[0].presharedKey', code: 'masked_secret_without_existing', message: 'mask' }]
        }));
        expect(masked.key).toBe(P + 'ERROR.MASKED_SECRET_WITHOUT_EXISTING');
        expect(masked.errors[0].field).toBe('peers[0].presharedKey');

        const deviceConflict = wireGuardProviderErrorInfo(new ApiError(409, '', {
            error: 'device_conflict', messageKey: 'adminconsole.developer.error.wireguardProviderDeviceConflict',
            profileId: 1, conflicts: [conflict]
        }));
        expect(deviceConflict.key).toBe(P + 'ERROR.DEVICE_CONFLICT');
        expect(deviceConflict.conflicts).toEqual([conflict]);
        expect(deviceConflict.profileId).toBe(1);

        expect(wireGuardProviderErrorInfo(new ApiError(409, '', { error: 'confirmation_required' })).key)
            .toBe(P + 'ERROR.CONFIRMATION_REQUIRED');
        expect(wireGuardProviderErrorInfo(new ApiError(413, '', { error: 'body_too_large' })).key)
            .toBe(P + 'ERROR.BODY_TOO_LARGE');
        expect(wireGuardProviderErrorInfo(new ApiError(409, '', { error: 'wireguard_provider_active' })).key)
            .toBe(P + 'ERROR.WIREGUARD_PROVIDER_ACTIVE');
        expect(wireGuardProviderErrorInfo(new ApiError(409, '', { error: 'profile_active' })).key)
            .toBe(P + 'ERROR.PROFILE_ACTIVE_LEGACY');
        expect(wireGuardProviderErrorInfo(new ApiError(400, '', 'adminconsole.developer.error.invalidRequest')).key)
            .toBe(P + 'ERROR.INVALID_REQUEST');
        expect(wireGuardProviderErrorInfo(new ApiError(404, '', 'adminconsole.developer.error.wireguardProviderNotFound')).key)
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_PROVIDER_NOT_FOUND');
        expect(wireGuardProviderErrorInfo(new ApiError(403, '', 'adminconsole.developer.error.inactive')).key)
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.INACTIVE');
        expect(wireGuardProviderErrorInfo(new ApiError(0, 'offline', undefined)).key).toBe(P + 'ERROR.OFFLINE');
        expect(wireGuardProviderErrorInfo(new ApiError(503, '', null)).key).toBe(P + 'ERROR.OFFLINE');
        expect(wireGuardProviderErrorInfo('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.ERROR.PREFLIGHT_FAILED').key)
            .toBe(P + 'ERROR.PREFLIGHT_FAILED');
        expect(wireGuardProviderErrorInfo(new ApiError(500, '', { message: 'boom' })).key).toBe(P + 'ERROR.UNKNOWN');
    });
});

describe('DeveloperWireGuardProviderTab', () => {
    it('shows gating and issues no provider calls while Developer Mode is inactive', async () => {
        const { wrapper, developer, device } = setup({ active: false });
        await flush();
        expect(wrapper.find('[data-testid="wg-provider-gating"]').exists()).toBe(true);
        expect(wrapper.find('[data-testid="wg-provider-status"]').exists()).toBe(false);
        expect(developer.getWireGuardProviderStatus).not.toHaveBeenCalled();
        expect(developer.getWireGuardProviderProfiles).not.toHaveBeenCalled();
        expect(developer.getWireGuardProviderPreflight).not.toHaveBeenCalled();
        expect(device.getAll).not.toHaveBeenCalled();
    });

    it('renders the live provider status truthfully with all backend fields', async () => {
        const status = makeStatus({
            state: 'CONNECTED', enabled: true, activeProfileId: 1, activeProfileName: 'office-vpn',
            interfaceName: 'wg1', route: 7, addresses: ['10.20.0.2/32', 'fd00:1234::2/128'],
            endpointHost: 'vpn.example.com', endpointResolvedIp: '2001:db8::10', endpointPort: 51820,
            latestHandshakeEpochSeconds: 1798622400, latestHandshakeAgeSeconds: 95,
            rxBytes: 2048, txBytes: 4096, guardActive: true, killSwitchActive: true, killSwitchConfigured: true,
            ipv6Blocked: false, assignedDeviceIds: ['dev-1'], dnsMode: 'PROFILE', dnsResolverAttached: true,
            lastError: null, serverMode: 'AUS', retryAttempt: 2, retryInSeconds: 10,
            helper: { iface: 'wg1', wg: 'up', peers: 1, moduleAvailable: true, toolsAvailable: true, error: null, peerTelemetry: [] }
        });
        const { wrapper, developer } = setup({
            status,
            profiles: [makeProfile({ id: 1, deviceIds: ['dev-1'] })],
            devices: [{ id: 'dev-1', name: 'Living Room TV', ipAddresses: ['192.168.1.20'] }]
        });
        await flush();
        expect(developer.getWireGuardProviderStatus).toHaveBeenCalledTimes(1);
        expect(developer.getWireGuardProviderProfiles).toHaveBeenCalledTimes(1);
        expect(wrapper.find('[data-testid="wg-provider-state"]').text()).toContain('Connected');
        expect(wrapper.find('[data-testid="wg-provider-state"]').text()).toContain('●');
        expect(wrapper.find('[data-testid="wg-provider-enabled"]').text()).toBe('Yes');
        expect(wrapper.find('[data-testid="wg-provider-active-profile"]').text()).toBe('office-vpn (#1)');
        expect(wrapper.find('[data-testid="wg-provider-addresses"]').text()).toContain('10.20.0.2/32');
        expect(wrapper.find('[data-testid="wg-provider-addresses"]').text()).toContain('fd00:1234::2/128');
        expect(wrapper.find('[data-testid="wg-provider-endpoint-host"]').text()).toBe('vpn.example.com');
        expect(wrapper.find('[data-testid="wg-provider-endpoint-resolved"]').text()).toBe('[2001:db8::10]:51820');
        expect(wrapper.find('[data-testid="wg-provider-handshake-age"]').text()).toBe('1m 35s');
        expect(wrapper.find('[data-testid="wg-provider-rx"]').text()).toBe('2.0 KiB');
        expect(wrapper.find('[data-testid="wg-provider-tx"]').text()).toBe('4.0 KiB');
        expect(wrapper.find('[data-testid="wg-provider-guard-active-value"]').text()).toBe('Yes');
        expect(wrapper.find('[data-testid="wg-provider-kill-switch-active"]').text()).toBe('Yes');
        expect(wrapper.find('[data-testid="wg-provider-kill-switch-configured"]').text()).toBe('Yes');
        expect(wrapper.find('[data-testid="wg-provider-ipv6-blocked"]').text()).toBe('No');
        expect(wrapper.find('[data-testid="wg-provider-dns-mode"]').text()).toBe('Profile DNS via tunnel');
        expect(wrapper.find('[data-testid="wg-provider-dns-resolver-attached"]').text()).toBe('Yes');
        expect(wrapper.find('[data-testid="wg-provider-assigned-devices"]').text()).toContain('Living Room TV');
        expect(wrapper.find('[data-testid="wg-provider-retry-attempt"]').text()).toBe('2');
        expect(wrapper.find('[data-testid="wg-provider-retry-in"]').text()).toBe('in 10 s');
        expect(wrapper.find('[data-testid="wg-provider-last-error"]').text()).toBe('—');
        expect(wrapper.find('[data-testid="wg-provider-capabilities-phase"]').text()).toBe('3b');
        expect(wrapper.find('[data-testid="wg-provider-capabilities"]').text()).toContain('IPv6 tunnel');
        expect(wrapper.find('[data-testid="wg-provider-helper"]').text()).toContain('wg1: up');
        expect(wrapper.find('[data-testid="wg-provider-warning-degraded"]').exists()).toBe(false);
        expect(wrapper.find('[data-testid="wg-provider-guard-active"]').exists()).toBe(true);
        expect(wrapper.find('[data-testid="wg-provider-warning-retry"]').exists()).toBe(true);
    });

    it('renders DEGRADED, SWITCHING, ERROR, IPv6-blocked and kill-switch-off warnings with localized errors and retry info', async () => {
        const degraded = setup({
            status: makeStatus({
                state: 'DEGRADED', enabled: true, activeProfileId: 1, activeProfileName: 'office-vpn',
                lastError: 'handshake_stale', retryAttempt: 3, retryInSeconds: 40,
                guardActive: true, killSwitchActive: true, killSwitchConfigured: true
            }),
            profiles: [makeProfile({ id: 1, enabled: true })]
        });
        await flush();
        expect(degraded.wrapper.find('[data-testid="wg-provider-state"]').text()).toContain('Degraded');
        expect(degraded.wrapper.find('[data-testid="wg-provider-warning-degraded"]').text()).toContain('no fresh handshake');
        expect(degraded.wrapper.find('[data-testid="wg-provider-warning-degraded"]').text()).toContain('stale');
        const retry = degraded.wrapper.find('[data-testid="wg-provider-warning-retry"]').text();
        expect(retry).toContain('3');
        expect(retry).toContain('40');
        expect(degraded.wrapper.find('[data-testid="wg-provider-last-error"]').text()).toContain('stale');
        expect(degraded.wrapper.text()).not.toContain('handshake_stale');
        degraded.wrapper.unmount();

        const switching = setup({
            status: makeStatus({ state: 'SWITCHING', enabled: true, activeProfileId: 1, activeProfileName: 'office-vpn', guardActive: true, killSwitchConfigured: true }),
            profiles: [makeProfile({ id: 1, enabled: true }), makeProfile({ id: 2, enabled: false })]
        });
        await flush();
        expect(switching.wrapper.find('[data-testid="wg-provider-warning-switching"]').text()).toContain('Switching to another profile');
        expect((switching.wrapper.find('[data-testid="wg-provider-enable-2"]').element as HTMLButtonElement).disabled).toBe(true);
        expect((switching.wrapper.find('[data-testid="wg-provider-disable-1"]').element as HTMLButtonElement).disabled).toBe(true);
        expect((switching.wrapper.find('[data-testid="wg-provider-edit-1"]').element as HTMLButtonElement).disabled).toBe(true);
        expect((switching.wrapper.find('[data-testid="wg-provider-delete-1"]').element as HTMLButtonElement).disabled).toBe(true);
        expect((switching.wrapper.find('[data-testid="wg-provider-reset"]').element as HTMLButtonElement).disabled).toBe(true);
        switching.wrapper.unmount();

        const errored = setup({
            status: makeStatus({
                state: 'ERROR', enabled: false, activeProfileId: 1, activeProfileName: 'office-vpn',
                lastError: 'interface_missing', retryAttempt: 1, retryInSeconds: 5
            }),
            profiles: [makeProfile({ id: 1, enabled: false })]
        });
        await flush();
        expect(errored.wrapper.find('[data-testid="wg-provider-warning-error"]').text()).toContain('wg1 interface is missing');
        errored.wrapper.unmount();

        const blocked = setup({
            status: makeStatus({
                state: 'CONNECTED', enabled: true, activeProfileId: 1, activeProfileName: 'office-vpn',
                ipv6Blocked: true, killSwitchConfigured: false, killSwitchActive: false, guardActive: false, dnsMode: 'DEFAULT'
            }),
            profiles: [makeProfile({ id: 1, enabled: true, killSwitch: false })]
        });
        await flush();
        expect(blocked.wrapper.find('[data-testid="wg-provider-warning-ipv6-blocked"]').text()).toContain('IPv6 blocked');
        expect(blocked.wrapper.find('[data-testid="wg-provider-warning-killswitch-off"]').text()).toContain('fail-open');
        expect(blocked.wrapper.find('[data-testid="wg-provider-ipv6-blocked"]').text()).toBe('Yes');
        expect(blocked.wrapper.find('[data-testid="wg-provider-warning-retry"]').exists()).toBe(false);
        blocked.wrapper.unmount();

        const serverBanner = setup({ status: makeStatus({ serverMode: 'FULL' }) });
        await flush();
        expect(serverBanner.wrapper.find('[data-testid="wg-provider-server-mode-banner"]').text()).toContain('FULL');
        expect(serverBanner.wrapper.find('[data-testid="wg-provider-server-mode"]').text()).toBe('FULL');
    });

    it('shows status loading, offline error with retry and truthful placeholders for missing fields', async () => {
        let resolveStatus!: (value: any) => void;
        const pending = new Promise((resolve) => { resolveStatus = resolve; });
        const { wrapper, developer } = setup({
            developerOverrides: {
                getWireGuardProviderStatus: vi.fn()
                    .mockImplementationOnce(() => pending)
                    .mockResolvedValueOnce({ data: makeStatus({ state: 'DISABLED' }) })
            }
        });
        await nextTick();
        expect(wrapper.text()).toContain('Loading provider status...');
        expect(wrapper.find('[data-testid="wg-provider-state"]').exists()).toBe(false);
        resolveStatus({ data: makeStatus({ state: 'DISABLED', enabled: false, addresses: [], serverMode: null }) });
        await flush();
        expect(wrapper.find('[data-testid="wg-provider-state"]').text()).toContain('Disabled');
        expect(wrapper.find('[data-testid="wg-provider-addresses"]').text()).toBe('—');
        expect(wrapper.find('[data-testid="wg-provider-handshake-age"]').text()).toBe('No handshake yet');
        expect(wrapper.find('[data-testid="wg-provider-server-mode"]').text()).toBe('—');
        expect(wrapper.find('[data-testid="wg-provider-capabilities-phase"]').text()).toBe('3b');
        wrapper.unmount();

        const offlineSetup = setup({
            developerOverrides: {
                getWireGuardProviderStatus: vi.fn()
                    .mockRejectedValueOnce(new ApiError(0, 'offline', undefined))
                    .mockResolvedValueOnce({ data: makeStatus({ state: 'DISABLED' }) })
            }
        });
        await flush();
        expect(offlineSetup.wrapper.find('[data-testid="wg-provider-status"]').text()).toContain('unreachable');
        const retry = offlineSetup.wrapper.find('[data-testid="wg-provider-status-retry"]');
        expect(retry.exists()).toBe(true);
        await retry.trigger('click');
        await flush();
        expect(offlineSetup.developer.getWireGuardProviderStatus).toHaveBeenCalledTimes(2);
        expect(offlineSetup.wrapper.find('[data-testid="wg-provider-state"]').text()).toContain('Disabled');
        expect(offlineSetup.wrapper.find('[data-testid="wg-provider-status-retry"]').exists()).toBe(false);
    });

    it('gates on 403 inactive during initial load and clears data', async () => {
        const { wrapper, developer } = setup({
            developerOverrides: {
                getWireGuardProviderStatus: vi.fn(async () => { throw new ApiError(403, 'Forbidden', 'adminconsole.developer.error.inactive'); }),
                getWireGuardProviderProfiles: vi.fn(async () => ({ data: [makeProfile()] }))
            }
        });
        await flush();
        expect(wrapper.find('[data-testid="wg-provider-gating"]').exists()).toBe(true);
        expect(wrapper.find('[data-testid="wg-provider-profiles"]').exists()).toBe(false);
        expect(wrapper.find('[data-testid="wg-provider-status"]').exists()).toBe(false);
        expect(developer.getWireGuardProviderStatus).toHaveBeenCalledTimes(1);
    });

    it('lists secret-free profiles with all fields, peers, warnings and empty/error states', async () => {
        const empty = setup({ profiles: [] });
        await flush();
        expect(empty.wrapper.find('[data-testid="wg-provider-profiles-empty"]').text()).toContain('No provider profiles yet');
        empty.wrapper.unmount();

        const failing = setup({
            developerOverrides: {
                getWireGuardProviderProfiles: vi.fn()
                    .mockRejectedValueOnce(new ApiError(503, 'unavailable', null))
                    .mockResolvedValueOnce({ data: [makeProfile()] })
            }
        });
        await flush();
        expect(failing.wrapper.find('[data-testid="wg-provider-profiles-retry"]').exists()).toBe(true);
        expect(failing.wrapper.find('[data-testid="wg-provider-profiles"]').text()).toContain('unreachable');
        await failing.wrapper.find('[data-testid="wg-provider-profiles-retry"]').trigger('click');
        await flush();
        expect(failing.wrapper.find('[data-testid="wg-provider-profile-1"]').exists()).toBe(true);
        failing.wrapper.unmount();

        const profile = makeProfile({
            id: 1, enabled: true, killSwitch: false, acceptDnsLeak: true, deviceIds: ['dev-1'],
            routingMode: 'CUSTOM', customAllowedIps: ['10.30.0.0/16'],
            effectiveAllowedIps: ['10.30.0.0/16'], mtu: 1380, effectiveMtu: 1380,
            peers: [makePeer(), makePeer({ publicKey: KEY_C, endpoint: '2001:db8::99', port: 51821, persistentKeepalive: 0, hasPresharedKey: false })],
            privateKey: SECRET_PRIVATE
        });
        const list = setup({
            profiles: [profile],
            status: makeStatus({ state: 'CONNECTED', enabled: true, activeProfileId: 1, activeProfileName: 'office-vpn', killSwitchConfigured: false }),
            devices: [{ id: 'dev-1', name: 'Living Room TV' }]
        });
        await flush();
        const card = list.wrapper.find('[data-testid="wg-provider-profile-1"]');
        expect(card.text()).toContain('office-vpn');
        expect(card.text()).toContain('Synthetic office profile');
        expect(card.text()).toContain(KEY_A);
        expect(card.text()).toContain('Private key: Yes, preshared key: Yes');
        expect(card.text()).toContain('10.20.0.2/32, fd00:1234::2/128');
        expect(card.text()).toContain('1.1.1.1, 2606:4700:4700::1111');
        expect(card.text()).toContain('Profile DNS via tunnel');
        expect(card.text()).toContain('Configured: 1380, effective: 1380');
        expect(card.text()).toContain('Custom CIDRs');
        expect(card.text()).toContain('10.30.0.0/16');
        expect(card.find('[data-testid="wg-provider-profile-kill-switch-1"]').text()).toBe('No');
        expect(card.find('[data-testid="wg-provider-profile-accept-dns-leak-1"]').text()).toBe('Yes');
        expect(card.text()).toContain('Living Room TV');
        expect(card.find('[data-testid="wg-provider-profile-peer-key-1-0"]').text()).toBe(KEY_B);
        expect(card.find('[data-testid="wg-provider-profile-peer-key-1-1"]').text()).toBe(KEY_C);
        expect(card.find('[data-testid="wg-provider-profile-peer-psk-1-0"]').text()).toBe('Yes');
        expect(card.find('[data-testid="wg-provider-profile-peer-psk-1-1"]').text()).toBe('No');
        expect(card.find('[data-testid="wg-provider-profile-killswitch-off-warning-1"]').exists()).toBe(true);
        expect(card.find('[data-testid="wg-provider-profile-dns-leak-warning-1"]').exists()).toBe(true);
        expect(card.find('[data-testid="wg-provider-profile-state-1"]').text()).toContain('Connected');
        expect(wrapperText(list.wrapper)).not.toContain(SECRET_PRIVATE);
        expect(wrapperText(list.wrapper)).not.toContain(KEY_PSK);
        expect(list.wrapper.find('[data-testid="wg-provider-enable-1"]').exists()).toBe(false);
        expect(list.wrapper.find('[data-testid="wg-provider-disable-1"]').exists()).toBe(true);
        list.wrapper.unmount();

        const noKey = setup({ profiles: [makeProfile({ hasPrivateKey: false, publicKey: null, peers: [] })] });
        await flush();
        expect(noKey.wrapper.find('[data-testid="wg-provider-profile-no-key-1"]').exists()).toBe(true);
        expect(noKey.wrapper.find('[data-testid="wg-provider-profile-1"]').text()).toContain('No public key yet');
        expect(noKey.wrapper.find('[data-testid="wg-provider-profile-1"]').text()).toContain('No peers configured.');
    });

    it('runs preflight before enabling, does not optimistically toggle and reconciles from backend status', async () => {
        let resolveConfirm: ((value: unknown) => void) | undefined;
        const confirmPromise = new Promise((resolve) => { resolveConfirm = resolve; });
        const confirm = vi.fn((_options?: Record<string, any>) => confirmPromise);
        const status = makeStatus({ state: 'DISABLED', enabled: false });
        const { wrapper, developer, notifications } = setup({
            profiles: [makeProfile({ id: 1, enabled: false })],
            status,
            confirm
        });
        await flush();
        await buttonByTestId(wrapper, 'wg-provider-enable-1').trigger('click');
        await flush();
        expect(developer.getWireGuardProviderPreflight).toHaveBeenCalledWith(1);
        expect(confirm).toHaveBeenCalledTimes(1);
        const confirmOptions = confirm.mock.calls[0][0] as Record<string, any>;
        expect(confirmOptions.titleKey).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.CONFIRM.ENABLE_TITLE');
        expect(confirmOptions.titleText).toBe('Enable provider profile "office-vpn"?');
        expect(confirmOptions.textKey).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.CONFIRM.ENABLE_TEXT');
        expect(confirmOptions.textParams).toMatchObject({ name: 'office-vpn', count: 0 });
        expect(developer.setWireGuardProviderEnabled).not.toHaveBeenCalled();
        expect(wrapper.find('[data-testid="wg-provider-profile-enabled-1"]').text()).toBe('Disabled');
        resolveConfirm!(true);
        await flush();
        expect(developer.setWireGuardProviderEnabled).toHaveBeenCalledWith(1, true);
        expect(wrapper.find('[data-testid="wg-provider-profile-enabled-1"]').text()).toBe('Disabled');
        expect(wrapper.find('[data-testid="wg-provider-profile-notice"]').text()).toContain('enabled');
        expect(notifications.info).toHaveBeenCalled();
        expect(developer.getWireGuardProviderProfiles).toHaveBeenCalledTimes(2);
    });

    it('blocks enable when preflight fails without PUT and renders the preflight checks', async () => {
        const blockedReport = makePreflight({
            blocked: true, passed: false, warnings: 1,
            checks: [
                makeCheck('developer_mode', 'PASS', 'active'),
                makeCheck('server_mode_exclusion', 'FAIL', 'LITE'),
                makeCheck('dns_leak_risk', 'FAIL', 'dns_leak_requires_profile_or_accept'),
                makeCheck('ipv6_readiness', 'WARN', 'ipv6_blocked'),
                makeCheck('mystery_check', 'FAIL', 'boom')
            ]
        });
        const { wrapper, developer, confirm } = setup({
            profiles: [makeProfile({ id: 1 })],
            confirm: vi.fn(async () => { throw new Error('test abort'); }),
            developerOverrides: {
                getWireGuardProviderPreflight: vi.fn(async () => ({ data: blockedReport }))
            }
        });
        await flush();
        await buttonByTestId(wrapper, 'wg-provider-enable-1').trigger('click');
        await flush();
        expect(developer.getWireGuardProviderPreflight).toHaveBeenCalledWith(1);
        expect(confirm).not.toHaveBeenCalled();
        expect(developer.setWireGuardProviderEnabled).not.toHaveBeenCalled();
        const error = wrapper.find('[data-testid="wg-provider-profile-error"]').text();
        expect(error).toContain('Preflight blocked enabling this profile');
        expect(error).toContain('WireGuard server experiment must be off (AUS)');
        expect(error).toContain('(LITE)');
        expect(error).not.toContain('SERVER_MODE_EXCLUSION');
        expect(error).not.toContain('dns_leak_requires_profile_or_accept');
        const panel = wrapper.find('[data-testid="wg-provider-preflight-panel"]');
        expect(panel.exists()).toBe(true);
        expect(panel.text()).toContain('Provider preflight');
        expect(panel.find('[data-testid="wg-provider-preflight-check-server_mode_exclusion"]').text()).toContain('Failed');
        expect(panel.find('[data-testid="wg-provider-preflight-check-server_mode_exclusion"]').text()).toContain('✕');
        expect(panel.find('[data-testid="wg-provider-preflight-check-dns_leak_risk"]').text()).toContain('DNS leak validation');
        expect(panel.find('[data-testid="wg-provider-preflight-check-ipv6_readiness"]').text()).toContain('Warning');
        expect(panel.find('[data-testid="wg-provider-preflight-check-mystery_check"]').text()).toContain('Provider check');
        expect(panel.find('[data-testid="wg-provider-preflight-summary"]').text()).toContain('blocked');
        expect(wrapper.text()).not.toContain('mystery_check');
    });

    it('confirms warnings, switches from an active profile and surfaces rollback errors from 409 handshake_failed', async () => {
        const profileA = makeProfile({ id: 1, name: 'primary-vpn', enabled: true });
        const profileB = makeProfile({ id: 2, name: 'backup-vpn', enabled: false, publicKey: KEY_C });
        const statusA = makeStatus({
            state: 'CONNECTED', enabled: true, activeProfileId: 1, activeProfileName: 'primary-vpn',
            killSwitchConfigured: true
        });
        const warningsReport = makePreflight({ profileId: 2, warnings: 1, requiresConfirmation: true });
        const { wrapper, developer, confirm } = setup({
            profiles: [profileA, profileB],
            status: statusA,
            confirm: vi.fn(async () => true),
            developerOverrides: {
                getWireGuardProviderPreflight: vi.fn(async () => ({ data: warningsReport })),
                setWireGuardProviderEnabled: vi.fn(async () => ({
                    data: makeStatus({
                        state: 'CONNECTED', enabled: true, activeProfileId: 2, activeProfileName: 'backup-vpn',
                        killSwitchConfigured: true, addresses: profileB.addresses, endpointHost: 'vpn.example.com', endpointPort: 51820
                    })
                }))
            }
        });
        await flush();
        expect(wrapper.find('[data-testid="wg-provider-profile-enabled-1"]').text()).toBe('Enabled');
        await buttonByTestId(wrapper, 'wg-provider-enable-2').trigger('click');
        await flush();
        expect(confirm).toHaveBeenCalledTimes(1);
        const options = confirm.mock.calls[0][0] as Record<string, any>;
        expect(options.titleKey).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.CONFIRM.SWITCH_TITLE');
        expect(options.titleText).toBe('Switch provider to "backup-vpn"?');
        expect(options.textKey).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.CONFIRM.SWITCH_TEXT_WARNINGS');
        expect(options.textParams).toMatchObject({ from: 'primary-vpn', to: 'backup-vpn', count: 1 });
        expect(developer.setWireGuardProviderEnabled).toHaveBeenCalledWith(2, true);
        expect(wrapper.find('[data-testid="wg-provider-profile-notice"]').text()).toContain('Switched from "primary-vpn" to "backup-vpn"');
        wrapper.unmount();

        const rollback = setup({
            profiles: [profileA, profileB],
            status: statusA,
            developerOverrides: {
                setWireGuardProviderEnabled: vi.fn(async () => {
                    throw new ApiError(409, 'Conflict', {
                        error: 'handshake_failed', reason: 'profile_switch_failed', profileId: 2
                    });
                })
            }
        });
        await flush();
        await buttonByTestId(rollback.wrapper, 'wg-provider-enable-2').trigger('click');
        await flush();
        const error = rollback.wrapper.find('[data-testid="wg-provider-profile-error"]').text();
        expect(error).toContain('Switching profiles failed');
        expect(error).toContain('previous profile was restored');
        expect(rollback.wrapper.text()).not.toContain('profile_switch_failed');
        expect(rollback.developer.getWireGuardProviderStatus).toHaveBeenCalledTimes(2);
        expect(rollback.wrapper.find('[data-testid="wg-provider-active-profile"]').text()).toBe('primary-vpn (#1)');
    });

    it('maps enable conflicts (server active, ipv6 address required, dns leak) to localized messages with details', async () => {
        const serverActive = setup({
            profiles: [makeProfile({ id: 1 })],
            status: makeStatus({ serverMode: 'FULL' }),
            developerOverrides: {
                setWireGuardProviderEnabled: vi.fn(async () => {
                    throw new ApiError(409, 'Conflict', {
                        error: 'wireguard_server_active', reason: 'server_mode_FULL', profileId: 1
                    });
                })
            }
        });
        await flush();
        await buttonByTestId(serverActive.wrapper, 'wg-provider-enable-1').trigger('click');
        await flush();
        const serverError = serverActive.wrapper.find('[data-testid="wg-provider-profile-error"]').text();
        expect(serverError).toContain('must be off (AUS)');
        expect(serverError).toContain('set to Full');
        serverActive.wrapper.unmount();

        const preflightConflict = makePreflight({
            blocked: true, passed: false,
            checks: [makeCheck('dns_leak_risk', 'FAIL', 'dns_leak_requires_profile_or_accept')]
        });
        const dnsLeak = setup({
            profiles: [makeProfile({ id: 1 })],
            developerOverrides: {
                setWireGuardProviderEnabled: vi.fn(async () => {
                    throw new ApiError(409, 'Conflict', {
                        error: 'profile_invalid', reason: 'dns_leak_risk:dns_leak_requires_profile_or_accept',
                        profileId: 1, preflight: preflightConflict
                    });
                })
            }
        });
        await flush();
        await buttonByTestId(dnsLeak.wrapper, 'wg-provider-enable-1').trigger('click');
        await flush();
        const leakError = dnsLeak.wrapper.find('[data-testid="wg-provider-profile-error"]').text();
        expect(leakError).toContain('needs profile DNS or explicit DNS leak acceptance');
        expect(leakError).toContain('requires profile DNS or explicit DNS leak acceptance');
        expect(dnsLeak.wrapper.find('[data-testid="wg-provider-preflight-panel"]').exists()).toBe(true);
        dnsLeak.wrapper.unmount();

        const ipv6Required = setup({
            profiles: [makeProfile({ id: 1 })],
            developerOverrides: {
                setWireGuardProviderEnabled: vi.fn(async () => {
                    throw new ApiError(409, 'Conflict', {
                        error: 'profile_invalid', reason: 'ipv6_address_required', profileId: 1
                    });
                })
            }
        });
        await flush();
        await buttonByTestId(ipv6Required.wrapper, 'wg-provider-enable-1').trigger('click');
        await flush();
        expect(ipv6Required.wrapper.find('[data-testid="wg-provider-profile-error"]').text())
            .toContain('IPv6 AllowedIPs require an IPv6 tunnel address');
        ipv6Required.wrapper.unmount();

        const serverReason = setup({
            profiles: [makeProfile({ id: 1 })],
            developerOverrides: {
                setWireGuardProviderEnabled: vi.fn(async () => {
                    throw new ApiError(409, 'Conflict', {
                        error: 'profile_invalid', reason: 'wireguard_server_active', profileId: 1,
                        preflight: makePreflight({
                            blocked: true, passed: false,
                            checks: [makeCheck('server_mode_exclusion', 'FAIL', 'FULL')]
                        })
                    });
                })
            }
        });
        await flush();
        await buttonByTestId(serverReason.wrapper, 'wg-provider-enable-1').trigger('click');
        await flush();
        const serverReasonError = serverReason.wrapper.find('[data-testid="wg-provider-profile-error"]').text();
        expect(serverReasonError).toContain('server experiment (Lite or Full) must be off (AUS)');
        expect(serverReasonError).toContain('WireGuard server experiment is active');
        expect(serverReason.wrapper.find('[data-testid="wg-provider-preflight-panel"]').exists()).toBe(true);
    });

    it('confirms disable (fail-open) and delete, and cancels without backend calls', async () => {
        const profile = makeProfile({ id: 1, enabled: true });
        const status = makeStatus({ state: 'CONNECTED', enabled: true, activeProfileId: 1, activeProfileName: 'office-vpn' });
        let confirmResult: (options?: Record<string, any>) => Promise<unknown> = async () => { throw new Error('cancel'); };
        const { wrapper, developer, confirm } = setup({
            profiles: [profile],
            status,
            confirm: (options?: Record<string, any>) => confirmResult(options)
        });
        await flush();
        await buttonByTestId(wrapper, 'wg-provider-disable-1').trigger('click');
        await flush();
        expect(confirm).toHaveBeenCalledTimes(1);
        expect(developer.setWireGuardProviderEnabled).not.toHaveBeenCalled();
        confirmResult = async () => true;
        await buttonByTestId(wrapper, 'wg-provider-disable-1').trigger('click');
        await flush();
        const options = confirm.mock.calls[1][0] as Record<string, any>;
        expect(options.titleKey).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.CONFIRM.DISABLE_TITLE');
        expect(options.titleText).toBe('Disable provider profile "office-vpn"?');
        expect(options.textKey).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.CONFIRM.DISABLE_TEXT');
        expect(options.danger).toBe(true);
        expect(developer.setWireGuardProviderEnabled).toHaveBeenCalledWith(1, false);
        expect(wrapper.find('[data-testid="wg-provider-profile-notice"]').text()).toContain('disabled');
        wrapper.unmount();

        confirmResult = async () => { throw new Error('cancel'); };
        const del = setup({
            profiles: [makeProfile({ id: 1 })],
            confirm: (options?: Record<string, any>) => confirmResult(options)
        });
        await flush();
        await buttonByTestId(del.wrapper, 'wg-provider-delete-1').trigger('click');
        await flush();
        expect(del.developer.deleteWireGuardProviderProfile).not.toHaveBeenCalled();
        confirmResult = async () => true;
        await buttonByTestId(del.wrapper, 'wg-provider-delete-1').trigger('click');
        await flush();
        const deleteOptions = del.confirm.mock.calls[1][0] as Record<string, any>;
        expect(deleteOptions.titleKey).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.CONFIRM.DELETE_TITLE');
        expect(deleteOptions.titleText).toBe('Delete provider profile "office-vpn"?');
        expect(deleteOptions.textKey).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.CONFIRM.DELETE_TEXT');
        expect(del.developer.deleteWireGuardProviderProfile).toHaveBeenCalledWith(1);
        expect(del.wrapper.find('[data-testid="wg-provider-profile-notice"]').text()).toContain('deleted');
    });

    it('validates profile form client-side, mirrors CIDR/address rules and never calls the backend on invalid input', async () => {
        const { wrapper, developer } = setup({ profiles: [] });
        await flush();
        await buttonByTestId(wrapper, 'wg-provider-new-profile').trigger('click');
        await flush();
        expect(wrapper.find('[data-testid="wg-provider-form"]').exists()).toBe(true);

        // Empty form submit -> validation errors.
        await buttonByTestId(wrapper, 'wg-provider-form-save').trigger('click');
        await flush();
        expect(developer.createWireGuardProviderProfile).not.toHaveBeenCalled();
        expect(wrapper.text()).toContain('Profile name is required');
        expect(wrapper.text()).toContain('At least one tunnel address is required');
        expect(wrapper.text()).toContain('PROFILE DNS mode requires at least one DNS server');
        expect(wrapper.text()).toContain('Invalid WireGuard key');

        // Fill invalid values across all fields.
        await buttonByTestId(wrapper, 'wg-provider-form-name').setValue('x'.repeat(65));
        await buttonByTestId(wrapper, 'wg-provider-form-addresses').setValue('10.0.0.2/24\n127.0.0.1/32\nfd00::2/64');
        await buttonByTestId(wrapper, 'wg-provider-form-dns-servers').setValue('1.1.1.1/32\nnot-an-ip');
        await buttonByTestId(wrapper, 'wg-provider-form-mtu').setValue('1200');
        await buttonByTestId(wrapper, 'wg-provider-form-routing-mode').setValue('CUSTOM');
        await buttonByTestId(wrapper, 'wg-provider-form-custom-routes').setValue('0.0.0.0/0');
        await buttonByTestId(wrapper, 'wg-provider-form-peer-key-0').setValue('bad-key');
        await buttonByTestId(wrapper, 'wg-provider-form-peer-endpoint-0').setValue('http://vpn.example.com');
        await buttonByTestId(wrapper, 'wg-provider-form-peer-port-0').setValue('70000');
        await buttonByTestId(wrapper, 'wg-provider-form-peer-keepalive-0').setValue('70000');
        await buttonByTestId(wrapper, 'wg-provider-form-peer-psk-0').setValue(WIREGUARD_PROVIDER_SECRET_MASK);
        await buttonByTestId(wrapper, 'wg-provider-form-save').trigger('click');
        await flush();
        expect(developer.createWireGuardProviderProfile).not.toHaveBeenCalled();
        const text = wrapper.text();
        expect(text).toContain('Profile name exceeds 64 characters');
        expect(text).toContain('Invalid tunnel address');
        expect(text).toContain('Invalid DNS server');
        expect(text).toContain('MTU must be between 1280 and 1500');
        expect(text).toContain('0.0.0.0/0 is only valid in FULL_TUNNEL');
        expect(text).toContain('Invalid WireGuard key');
        expect(text).toContain('Invalid endpoint host');
        expect(text).toContain('Endpoint port must be between 1 and 65535');
        expect(text).toContain('PersistentKeepalive must be between 0 and 65535');
        expect(text).toContain('mask placeholder');
    });

    it('creates a profile with canonicalized values, default kill switch, generated keypair and no secret echo', async () => {
        const saved = makeProfile({ id: 9, name: 'new-vpn', enabled: false, publicKey: KEY_C, peers: [] });
        const { wrapper, developer } = setup({
            profiles: [],
            developerOverrides: {
                createWireGuardProviderProfile: vi.fn(async (input: any) => ({
                    data: makeProfile({
                        id: 9, name: input.name, description: input.description,
                        hasPrivateKey: true, publicKey: KEY_C, addresses: input.addresses,
                        dnsServers: input.dnsServers, dnsMode: input.dnsMode, mtu: input.mtu,
                        routingMode: input.routingMode, customAllowedIps: input.customAllowedIps,
                        killSwitch: input.killSwitch, acceptDnsLeak: input.acceptDnsLeak,
                        deviceIds: input.deviceIds,
                        peers: input.peers.map((peer: any) => ({
                            publicKey: peer.publicKey, hasPresharedKey: Boolean(peer.presharedKey),
                            endpoint: peer.endpoint, port: peer.port, persistentKeepalive: peer.persistentKeepalive
                        }))
                    })
                }))
            }
        });
        await flush();
        await buttonByTestId(wrapper, 'wg-provider-new-profile').trigger('click');
        await flush();
        await buttonByTestId(wrapper, 'wg-provider-form-name').setValue('  new-vpn  ');
        await buttonByTestId(wrapper, 'wg-provider-form-description').setValue('Lab profile');
        await buttonByTestId(wrapper, 'wg-provider-form-addresses').setValue('10.30.0.2/32, FD00:0000:0000:0000::2/128');
        await buttonByTestId(wrapper, 'wg-provider-form-dns-servers').setValue('9.9.9.9\n2620:fe::fe');
        await buttonByTestId(wrapper, 'wg-provider-form-mtu').setValue('1400');
        await buttonByTestId(wrapper, 'wg-provider-form-routing-mode').setValue('CUSTOM');
        await buttonByTestId(wrapper, 'wg-provider-form-custom-routes').setValue('10.40.0.1/16\nfd00:abcd::1/32');
        await buttonByTestId(wrapper, 'wg-provider-form-peer-key-0').setValue(KEY_B);
        await buttonByTestId(wrapper, 'wg-provider-form-peer-endpoint-0').setValue('[2001:0db8:0:0:0:0:0:42]');
        await buttonByTestId(wrapper, 'wg-provider-form-peer-port-0').setValue('51820');
        await buttonByTestId(wrapper, 'wg-provider-form-peer-keepalive-0').setValue('30');
        await buttonByTestId(wrapper, 'wg-provider-form-peer-psk-0').setValue(KEY_PSK);
        expect(wrapper.find('[data-testid="wg-provider-form-resolved-allowed-ips"]').text()).toBe('10.40.0.0/16, fd00:abcd::/32');
        expect(wrapper.find('[data-testid="wg-provider-form"]').text()).toContain('effective preview: 1400');
        await buttonByTestId(wrapper, 'wg-provider-form-add-peer').trigger('click');
        await buttonByTestId(wrapper, 'wg-provider-form-peer-remove-1').trigger('click');
        await buttonByTestId(wrapper, 'wg-provider-form-save').trigger('click');
        await flush();
        expect(developer.createWireGuardProviderProfile).toHaveBeenCalledTimes(1);
        const input = developer.createWireGuardProviderProfile.mock.calls[0][0];
        expect(input).toEqual({
            name: 'new-vpn',
            description: 'Lab profile',
            addresses: ['10.30.0.2/32', 'fd00::2/128'],
            dnsServers: ['9.9.9.9', '2620:fe::fe'],
            dnsMode: 'PROFILE',
            mtu: 1400,
            routingMode: 'CUSTOM',
            customAllowedIps: ['10.40.0.0/16', 'fd00:abcd::/32'],
            killSwitch: true,
            acceptDnsLeak: false,
            deviceIds: [],
            peers: [{
                publicKey: KEY_B,
                presharedKey: KEY_PSK,
                endpoint: '2001:db8::42',
                port: 51820,
                persistentKeepalive: 30
            }]
        });
        expect(input.privateKey).toBeUndefined();
        expect(wrapper.find('[data-testid="wg-provider-form"]').exists()).toBe(false);
        expect(wrapper.find('[data-testid="wg-provider-profile-notice"]').text()).toContain('created');
        expect(wrapperText(wrapper)).not.toContain(KEY_PSK);
        expect(saved.publicKey).toBe(KEY_C);
    });

    it('edits profiles keeping secrets unless replaced/cleared and includes existing device ids', async () => {
        const profile = makeProfile({ id: 1, deviceIds: ['dev-1'], peers: [makePeer()] });
        const { wrapper, developer } = setup({
            profiles: [profile],
            status: makeStatus({ state: 'DISABLED' })
        });
        await flush();
        await buttonByTestId(wrapper, 'wg-provider-edit-1').trigger('click');
        await flush();
        expect(wrapper.find('[data-testid="wg-provider-form"]').text()).toContain(KEY_A);
        expect((wrapper.find('#wg-provider-form-private-key').element as HTMLInputElement).value).toBe('');
        expect((wrapper.find('[data-testid="wg-provider-form-peer-psk-0"]').element as HTMLInputElement).value).toBe('');

        // Keep secrets: private key and preshared key omitted.
        await buttonByTestId(wrapper, 'wg-provider-form-save').trigger('click');
        await flush();
        expect(developer.updateWireGuardProviderProfile).toHaveBeenCalledTimes(1);
        const keepInput = developer.updateWireGuardProviderProfile.mock.calls[0][1];
        expect(keepInput.privateKey).toBeUndefined();
        expect(keepInput.peers[0].presharedKey).toBeUndefined();
        expect(keepInput.peers[0].clearPresharedKey).toBeUndefined();
        expect(keepInput.deviceIds).toEqual(['dev-1']);
        expect(keepInput.addresses).toEqual(['10.20.0.2/32', 'fd00:1234::2/128']);

        // Clear PSK: explicit clearPresharedKey, no psk value.
        await buttonByTestId(wrapper, 'wg-provider-edit-1').trigger('click');
        await flush();
        await buttonByTestId(wrapper, 'wg-provider-form-peer-clear-psk-0').setValue(true);
        await buttonByTestId(wrapper, 'wg-provider-form-peer-psk-0').setValue('');
        await buttonByTestId(wrapper, 'wg-provider-form-save').trigger('click');
        await flush();
        const clearInput = developer.updateWireGuardProviderProfile.mock.calls[1][1];
        expect(clearInput.peers[0].clearPresharedKey).toBe(true);
        expect(clearInput.peers[0].presharedKey).toBeUndefined();

        // Mask placeholder keeps existing secrets; typing new key replaces.
        await buttonByTestId(wrapper, 'wg-provider-edit-1').trigger('click');
        await flush();
        await buttonByTestId(wrapper, 'wg-provider-form-private-key').setValue(WIREGUARD_PROVIDER_SECRET_MASK);
        await buttonByTestId(wrapper, 'wg-provider-form-peer-psk-0').setValue(WIREGUARD_PROVIDER_SECRET_MASK);
        await buttonByTestId(wrapper, 'wg-provider-form-save').trigger('click');
        await flush();
        const maskInput = developer.updateWireGuardProviderProfile.mock.calls[2][1];
        expect(maskInput.privateKey).toBe(WIREGUARD_PROVIDER_SECRET_MASK);
        expect(maskInput.peers[0].presharedKey).toBe(WIREGUARD_PROVIDER_SECRET_MASK);

        await buttonByTestId(wrapper, 'wg-provider-edit-1').trigger('click');
        await flush();
        await buttonByTestId(wrapper, 'wg-provider-form-private-key').setValue(KEY_C);
        await buttonByTestId(wrapper, 'wg-provider-form-peer-psk-0').setValue(WIREGUARD_PROVIDER_SECRET_MASK);
        await buttonByTestId(wrapper, 'wg-provider-form-peer-clear-psk-0').setValue(true);
        await buttonByTestId(wrapper, 'wg-provider-form-save').trigger('click');
        await flush();
        // clear + mask is valid (backend clears) -> sends clearPresharedKey, not the mask.
        const lastInput = developer.updateWireGuardProviderProfile.mock.calls.at(-1)![1];
        expect(lastInput.privateKey).toBe(KEY_C);
        expect(lastInput.peers[0].clearPresharedKey).toBe(true);
        expect(lastInput.peers[0].presharedKey).toBeUndefined();
        expect(wrapperText(wrapper)).not.toContain(KEY_C);
    });

    it('requires explicit confirmation for acceptDnsLeak and warns about DNS leak risk', async () => {
        let confirmResult = async (_options?: Record<string, any>): Promise<unknown> => { throw new Error('cancel'); };
        const { wrapper, confirm } = setup({
            profiles: [],
            confirm: (options?: Record<string, any>) => confirmResult(options)
        });
        await flush();
        await buttonByTestId(wrapper, 'wg-provider-new-profile').trigger('click');
        await flush();
        await buttonByTestId(wrapper, 'wg-provider-form-dns-mode').setValue('DEFAULT');
        expect(wrapper.find('[data-testid="wg-provider-form-dns-leak-risk"]').exists()).toBe(true);
        const checkbox = wrapper.find('[data-testid="wg-provider-form-accept-dns-leak"]');
        expect((checkbox.element as HTMLInputElement).checked).toBe(false);
        await checkbox.setValue(true);
        await flush();
        expect(confirm).toHaveBeenCalledTimes(1);
        const options = confirm.mock.calls[0][0] as Record<string, any>;
        expect(options.titleKey).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.DNS_LEAK_CONFIRM.TITLE');
        expect(options.textKey).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.FORM.DNS_LEAK_CONFIRM.TEXT');
        expect(options.danger).toBe(true);
        expect((wrapper.find('[data-testid="wg-provider-form-accept-dns-leak"]').element as HTMLInputElement).checked).toBe(false);
        expect(wrapper.find('[data-testid="wg-provider-form-dns-leak-risk"]').exists()).toBe(true);
        confirmResult = async () => true;
        await wrapper.find('[data-testid="wg-provider-form-accept-dns-leak"]').setValue(true);
        await flush();
        expect((wrapper.find('[data-testid="wg-provider-form-accept-dns-leak"]').element as HTMLInputElement).checked).toBe(true);
        expect(wrapper.find('[data-testid="wg-provider-form-dns-leak-accepted"]').exists()).toBe(true);
        expect(wrapper.find('[data-testid="wg-provider-form-dns-leak-risk"]').exists()).toBe(false);

        await buttonByTestId(wrapper, 'wg-provider-form-name').setValue('leaky');
        await buttonByTestId(wrapper, 'wg-provider-form-addresses').setValue('10.50.0.2/32');
        await buttonByTestId(wrapper, 'wg-provider-form-peer-key-0').setValue(KEY_B);
        await buttonByTestId(wrapper, 'wg-provider-form-peer-endpoint-0').setValue('vpn.example.com');
        await buttonByTestId(wrapper, 'wg-provider-form-save').trigger('click');
        await flush();
        const setupResult = wrapper;
        expect(setupResult.find('[data-testid="wg-provider-form"]').exists()).toBe(false);
    });

    it('shows backend field errors on the form and handles device conflict force on update', async () => {
        const conflicts = [{ deviceId: 'dev-1', deviceName: 'Laptop', reason: 'VPN_CONNECT' }];
        let updateCalls = 0;
        const { wrapper, developer, confirm } = setup({
            profiles: [makeProfile({ id: 1 })],
            confirm: vi.fn(async () => true),
            developerOverrides: {
                updateWireGuardProviderProfile: vi.fn(async (id: number, input: any) => {
                    updateCalls += 1;
                    if (updateCalls === 1) {
                        throw new ApiError(400, 'Bad Request', {
                            error: 'profile_invalid',
                            messageKey: 'adminconsole.developer.error.wireguardProviderInvalidProfile',
                            errors: [
                                { field: 'peers[0].presharedKey', code: 'masked_secret_without_existing', message: 'mask' },
                                { field: 'addresses[0]', code: 'host_prefix_required', message: 'host prefix' }
                            ]
                        });
                    }
                    if (updateCalls === 2) {
                        throw new ApiError(409, 'Conflict', {
                            error: 'device_conflict',
                            messageKey: 'adminconsole.developer.error.wireguardProviderDeviceConflict',
                            profileId: id, conflicts
                        });
                    }
                    expect(input.force).toBe(true);
                    return { data: makeProfile({ id }) };
                })
            }
        });
        await flush();
        await buttonByTestId(wrapper, 'wg-provider-edit-1').trigger('click');
        await flush();
        await buttonByTestId(wrapper, 'wg-provider-form-save').trigger('click');
        await flush();
        expect(updateCalls).toBe(1);
        expect(wrapper.find('[data-testid="wg-provider-form"]').text()).toContain('mask placeholder');
        expect(wrapper.find('[data-testid="wg-provider-form"]').text()).toContain('host prefix');
        expect(wrapper.find('[data-testid="wg-provider-form-error"]').text()).toContain('The mask placeholder');

        await buttonByTestId(wrapper, 'wg-provider-form-save').trigger('click');
        await flush();
        expect(confirm).toHaveBeenCalledTimes(1);
        expect((confirm.mock.calls[0][0] as any).titleKey).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.DEVICES.CONFLICT_CONFIRM.TITLE');
        expect(updateCalls).toBe(3);
        expect(wrapper.find('[data-testid="wg-provider-form"]').exists()).toBe(false);
    });

    it('previews imports secret-free, gates commit on a valid preview and clears the raw config after commit', async () => {
        const rawConf = '[Interface]\nPrivateKey = ' + KEY_RAW_PRIVATE + '\nAddress = 10.20.0.2/32\n\n[Peer]\nPublicKey = ' + KEY_B + '\nEndpoint = vpn.example.com:51820\nAllowedIPs = 0.0.0.0/0\n';
        const previewResult = {
            valid: true, committed: false, errors: [],
            warnings: [
                { code: 'listen_port_ignored', line: 4, field: 'interface.ListenPort', message: 'ignored' },
                { code: 'persistent_keepalive_zero', line: 10, field: 'peer.PersistentKeepalive', message: 'zero' }
            ],
            preview: makeImportPreview({ name: 'imported-profile', hasPresharedKey: true, peers: [makePeer()] }),
            profile: null
        };
        const committedResult = {
            valid: true, committed: true, errors: [], warnings: [],
            preview: previewResult.preview, profile: makeImportPreview({ id: 5, name: 'imported-profile' })
        };
        const { wrapper, developer } = setup({
            profiles: [],
            developerOverrides: {
                importWireGuardProviderConf: vi.fn(async (_conf: string, _name: string, commit: boolean) => ({
                    data: commit ? committedResult : previewResult
                }))
            }
        });
        await flush();
        await buttonByTestId(wrapper, 'wg-provider-import-toggle').trigger('click');
        await flush();
        const commitButton = wrapper.find('[data-testid="wg-provider-import-commit"]');
        expect((commitButton.element as HTMLButtonElement).disabled).toBe(true);

        await buttonByTestId(wrapper, 'wg-provider-import-text').setValue(rawConf);
        await buttonByTestId(wrapper, 'wg-provider-import-name').setValue('imported-profile');
        await buttonByTestId(wrapper, 'wg-provider-import-preview').trigger('click');
        await flush();
        expect(developer.importWireGuardProviderConf).toHaveBeenCalledWith(rawConf, 'imported-profile', false);
        const previewText = wrapper.find('[data-testid="wg-provider-import-preview"]').text();
        expect(previewText).toContain('imported-profile');
        expect(previewText).toContain(KEY_A);
        expect(previewText).toContain(KEY_B);
        expect(previewText).toContain('vpn.example.com');
        expect(previewText).not.toContain(KEY_RAW_PRIVATE);
        expect(previewText).not.toContain('PrivateKey');
        const warnings = wrapper.find('[data-testid="wg-provider-import-warnings"]').text();
        expect(warnings).toContain('ListenPort is ignored');
        expect(warnings).toContain('Line 4:');
        expect(warnings).toContain('PersistentKeepalive is 0 or missing');
        expect(wrapper.find('[data-testid="wg-provider-import-status"]').text()).toContain('valid');

        // Editing the config invalidates the preview and disables commit.
        await buttonByTestId(wrapper, 'wg-provider-import-text').setValue(rawConf + '\n');
        await flush();
        expect(wrapper.find('[data-testid="wg-provider-import-result"]').exists()).toBe(false);
        expect((wrapper.find('[data-testid="wg-provider-import-commit"]').element as HTMLButtonElement).disabled).toBe(true);
        await buttonByTestId(wrapper, 'wg-provider-import-text').setValue(rawConf);
        await buttonByTestId(wrapper, 'wg-provider-import-preview').trigger('click');
        await flush();
        expect((wrapper.find('[data-testid="wg-provider-import-commit"]').element as HTMLButtonElement).disabled).toBe(false);
        await buttonByTestId(wrapper, 'wg-provider-import-commit').trigger('click');
        await flush();
        expect(developer.importWireGuardProviderConf).toHaveBeenLastCalledWith(rawConf, 'imported-profile', true);
        expect(wrapper.find('[data-testid="wg-provider-import"]').exists()).toBe(false);
        expect(wrapper.find('[data-testid="wg-provider-profile-notice"]').text()).toContain('Imported profile "imported-profile" (#5)');
        expect(wrapperText(wrapper)).not.toContain(KEY_A);
    });

    it('renders invalid import results and errors with localized line-numbered messages, and rejects oversized files', async () => {
        const invalidResult = {
            valid: false, committed: false,
            errors: [
                { field: 'interface.PrivateKey', line: 2, code: 'private_key_required', message: 'Private key is required.' },
                { field: 'peer.Endpoint', line: 8, code: 'invalid_endpoint', message: 'bad' }
            ],
            warnings: [], preview: null, profile: null
        };
        const { wrapper, developer } = setup({
            profiles: [],
            developerOverrides: {
                importWireGuardProviderConf: vi.fn(async () => ({ status: 400, data: invalidResult }))
            }
        });
        await flush();
        await buttonByTestId(wrapper, 'wg-provider-import-toggle').trigger('click');
        await flush();
        await buttonByTestId(wrapper, 'wg-provider-import-preview').trigger('click');
        await flush();
        expect(wrapper.find('[data-testid="wg-provider-import-error"]').text()).toContain('Paste a configuration');
        expect(developer.importWireGuardProviderConf).not.toHaveBeenCalled();

        await buttonByTestId(wrapper, 'wg-provider-import-text').setValue('[Interface]\nAddress = 10.0.0.2/32\n');
        await buttonByTestId(wrapper, 'wg-provider-import-preview').trigger('click');
        await flush();
        const result = wrapper.find('[data-testid="wg-provider-import-result"]');
        expect(result.text()).toContain('invalid');
        const errors = result.find('[data-testid="wg-provider-import-errors"]').text();
        expect(errors).toContain('Line 2: Private key is required');
        expect(errors).toContain('Line 8: Invalid endpoint host');
        expect(errors).not.toContain('private_key_required');
        expect((wrapper.find('[data-testid="wg-provider-import-commit"]').element as HTMLButtonElement).disabled).toBe(true);

        const fileInput = wrapper.find('[data-testid="wg-provider-import-file"]');
        Object.defineProperty(fileInput.element, 'files', {
            value: [{ size: 64 * 1024 + 1, text: async () => 'x' }],
            configurable: true
        });
        await fileInput.trigger('change');
        await flush();
        expect(wrapper.find('[data-testid="wg-provider-import-file-error"]').text()).toContain('64 KiB');
        expect(wrapper.find('[data-testid="wg-provider-import-text"]').element).toHaveProperty('value', '[Interface]\nAddress = 10.0.0.2/32\n');

        Object.defineProperty(fileInput.element, 'files', {
            value: [{ size: 12, text: async () => '[Interface]\n' }],
            configurable: true
        });
        await fileInput.trigger('change');
        await flush();
        expect(wrapper.find('[data-testid="wg-provider-import-text"]').element).toHaveProperty('value', '[Interface]\n');
    });

    it('manages devices per profile with 409 conflict list and explicit force confirmation', async () => {
        const profile = makeProfile({ id: 1, deviceIds: ['dev-1'] });
        const devices = [
            { id: 'dev-1', name: 'Living Room TV', displayIpAddresses: '192.168.1.20' },
            { id: 'dev-2', name: 'Laptop', ipAddresses: ['192.168.1.30'] }
        ];
        const conflicts = [
            { deviceId: 'dev-2', deviceName: 'Laptop', reason: 'TOR' },
            { deviceId: 'dev-3', deviceName: 'Tablet', reason: 'VPN_CONNECT' }
        ];
        let saveCalls = 0;
        let confirmResult = async (_options?: Record<string, any>): Promise<unknown> => true;
        const { wrapper, developer, confirm } = setup({
            profiles: [profile],
            devices,
            confirm: (options?: Record<string, any>) => confirmResult(options),
            developerOverrides: {
                setWireGuardProviderDevices: vi.fn(async (id: number, deviceIds: string[], force: boolean) => {
                    saveCalls += 1;
                    if (saveCalls === 1) {
                        throw new ApiError(409, 'Conflict', {
                            error: 'device_conflict',
                            messageKey: 'adminconsole.developer.error.wireguardProviderDeviceConflict',
                            profileId: id, conflicts
                        });
                    }
                    expect(force).toBe(true);
                    return { data: makeProfile({ id, deviceIds }) };
                })
            }
        });
        await flush();
        await buttonByTestId(wrapper, 'wg-provider-devices-toggle-1').trigger('click');
        await flush();
        const panel = wrapper.find('[data-testid="wg-provider-devices-1"]');
        expect(panel.exists()).toBe(true);
        expect(panel.attributes('aria-labelledby')).toBe('wg-provider-devices-title-1');
        const panelTitle = wrapper.find('#wg-provider-devices-title-1');
        expect(panelTitle.exists()).toBe(true);
        expect(panelTitle.text()).toContain('Devices for office-vpn');
        expect(document.getElementById(panel.attributes('aria-labelledby') || '')?.textContent).toContain('Devices for office-vpn');
        expect(panel.text()).toContain('Living Room TV');
        expect(panel.text()).toContain('Laptop');
        expect((panel.find('[data-testid="wg-provider-device-1-dev-1"]').element as HTMLInputElement).checked).toBe(true);
        expect((panel.find('[data-testid="wg-provider-device-1-dev-2"]').element as HTMLInputElement).checked).toBe(false);
        await panel.find('[data-testid="wg-provider-device-1-dev-2"]').setValue(true);
        await panel.find('[data-testid="wg-provider-devices-save-1"]').trigger('click');
        await flush();
        expect(developer.setWireGuardProviderDevices).toHaveBeenCalledWith(1, ['dev-1', 'dev-2'], false);
        const conflictBlock = wrapper.find('[data-testid="wg-provider-devices-conflict-1"]');
        expect(conflictBlock.exists()).toBe(true);
        expect(conflictBlock.text()).toContain('Laptop');
        expect(conflictBlock.text()).toContain('Routed through Tor');
        expect(conflictBlock.text()).toContain('Tablet');
        expect(conflictBlock.text()).toContain('VPN Connect');
        expect(conflictBlock.text()).not.toContain('TOR');
        expect(saveCalls).toBe(1);

        confirmResult = async () => { throw new Error('cancel'); };
        await wrapper.find('[data-testid="wg-provider-devices-force-1"]').trigger('click');
        await flush();
        expect(confirm).toHaveBeenCalledTimes(1);
        expect(saveCalls).toBe(1);
        expect(wrapper.find('[data-testid="wg-provider-devices-conflict-1"]').exists()).toBe(true);

        confirmResult = async () => true;
        await wrapper.find('[data-testid="wg-provider-devices-force-1"]').trigger('click');
        await flush();
        expect(confirm).toHaveBeenCalledTimes(2);
        const options = confirm.mock.calls[1][0] as Record<string, any>;
        expect(options.titleKey).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.DEVICES.CONFLICT_CONFIRM.TITLE');
        expect(options.textParams).toEqual({ count: 2 });
        expect(saveCalls).toBe(2);
        expect(developer.setWireGuardProviderDevices).toHaveBeenLastCalledWith(1, ['dev-1', 'dev-2'], true);
        expect(wrapper.find('[data-testid="wg-provider-devices-conflict-1"]').exists()).toBe(false);
        expect(wrapper.find('[data-testid="wg-provider-devices-notice-1"]').text()).toContain('saved');
    });

    it('handles devices loading errors, empty lists and retry', async () => {
        const failing = setup({
            profiles: [makeProfile({ id: 1 })],
            devices: []
        });
        await flush();
        failing.device.getAll.mockRejectedValueOnce(new ApiError(0, 'offline', undefined));
        await buttonByTestId(failing.wrapper, 'wg-provider-devices-toggle-1').trigger('click');
        await flush();
        expect(failing.wrapper.find('[data-testid="wg-provider-devices-1"]').text()).toContain('unreachable');
        failing.device.getAll.mockResolvedValueOnce({ data: [] });
        await failing.wrapper.find('[data-testid="wg-provider-devices-retry"]').trigger('click');
        await flush();
        expect(failing.wrapper.find('[data-testid="wg-provider-devices-empty-1"]').text()).toContain('No tracked devices');
    });

    it('runs preflight on demand, renders localized check labels, retries errors and resets cleanly', async () => {
        const { wrapper, developer } = setup({
            profiles: [makeProfile({ id: 1 })],
            developerOverrides: {
                getWireGuardProviderPreflight: vi.fn(async () => ({ data: makePreflight({ warnings: 1, requiresConfirmation: true, checks: [makeCheck('dns_runtime', 'WARN', 'resolver_ready'), makeCheck('ipv6_nat66', 'PASS', 'available')] }) }))
            }
        });
        await flush();
        await buttonByTestId(wrapper, 'wg-provider-preflight-1').trigger('click');
        await flush();
        expect(developer.getWireGuardProviderPreflight).toHaveBeenCalledWith(1);
        const panel = wrapper.find('[data-testid="wg-provider-preflight-panel"]');
        expect(panel.text()).toContain('office-vpn');
        expect(panel.find('[data-testid="wg-provider-preflight-summary"]').text()).toContain('1 warning');
        expect(panel.find('[data-testid="wg-provider-preflight-check-dns_runtime"]').text()).toContain('Provider DNS resolver readiness');
        expect(panel.find('[data-testid="wg-provider-preflight-check-dns_runtime"]').text()).toContain('resolver_ready');
        expect(panel.find('[data-testid="wg-provider-preflight-check-ipv6_nat66"]').text()).toContain('ip6tables NAT66');
        expect(panel.text()).toContain('Warnings must be confirmed explicitly');
        wrapper.unmount();

        const failing = setup({
            profiles: [makeProfile({ id: 1 })],
            developerOverrides: {
                getWireGuardProviderPreflight: vi.fn()
                    .mockRejectedValueOnce(new ApiError(0, 'offline', undefined))
                    .mockResolvedValueOnce({ data: makePreflight() })
            }
        });
        await flush();
        await buttonByTestId(failing.wrapper, 'wg-provider-preflight-1').trigger('click');
        await flush();
        expect(failing.wrapper.find('[data-testid="wg-provider-preflight-panel"]').text()).toContain('unreachable');
        await failing.wrapper.find('[data-testid="wg-provider-preflight-retry"]').trigger('click');
        await flush();
        expect(failing.wrapper.find('[data-testid="wg-provider-preflight-summary"]').text()).toContain('Preflight passed');
    });

    it('downloads client config after warning, never renders secrets and handles unavailable config', async () => {
        const { wrapper, developer, confirm, triggerDownload } = setup({
            profiles: [makeProfile({ id: 1 })]
        });
        await flush();
        const download = wrapper.find('[data-testid="wg-provider-config-1"]');
        await download.trigger('click');
        await flush();
        expect(confirm).toHaveBeenCalledTimes(1);
        const options = confirm.mock.calls[0][0] as Record<string, any>;
        expect(options.titleKey).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.EXPORT.CONFIRM_TITLE');
        expect(options.textKey).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.EXPORT.CONFIRM_TEXT');
        expect(options.danger).toBe(true);
        expect(developer.getWireGuardProviderClientConfig).toHaveBeenCalledWith(1);
        expect(triggerDownload).toHaveBeenCalledTimes(1);
        const [blob, contentType, filename] = triggerDownload.mock.calls[0];
        expect(contentType).toBe('text/plain');
        expect(filename).toBe('wireguard-provider-1.conf');
        expect(await (blob as Blob).text()).toBe(SECRET_CONFIG);
        expect(wrapper.find('[data-testid="wg-provider-profile-notice"]').text()).toContain('wireguard-provider-1.conf');
        expect(wrapperText(wrapper)).not.toContain('SYNTHETIC-PRIVATE-KEY');
        wrapper.unmount();

        const empty = setup({
            profiles: [makeProfile({ id: 1 })],
            developerOverrides: {
                getWireGuardProviderClientConfig: vi.fn(async (id: number) => ({ data: { profileId: id, configuration: '' } }))
            }
        });
        await flush();
        await buttonByTestId(empty.wrapper, 'wg-provider-config-1').trigger('click');
        await flush();
        expect(empty.wrapper.find('[data-testid="wg-provider-profile-error"]').text()).toContain('client configuration is not available');
        expect(empty.triggerDownload).not.toHaveBeenCalled();
    });

    it('shows QR modal with focus/close/revoke and filename, and regenerates keypairs with peer confirmation', async () => {
        const { wrapper, developer, confirm } = setup({
            profiles: [makeProfile({ id: 1 })],
            developerOverrides: {
                generateWireGuardProviderKeypair: vi.fn(async (id: number) => ({ data: { profileId: id, publicKey: KEY_C } }))
            }
        });
        await flush();
        await buttonByTestId(wrapper, 'wg-provider-qr-btn-1').trigger('click');
        await flush();
        expect(confirm).toHaveBeenCalledTimes(1);
        expect((confirm.mock.calls[0][0] as any).titleKey).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.EXPORT.CONFIRM_TITLE');
        expect(developer.getWireGuardProviderQrCode).toHaveBeenCalledWith(1);
        expect(createObjectURL).toHaveBeenCalledTimes(1);
        const modal = wrapper.find('[data-testid="wg-provider-qr-modal"]');
        expect(modal.exists()).toBe(true);
        expect(modal.find('[role="dialog"]').attributes('aria-modal')).toBe('true');
        expect(modal.find('img').attributes('src')).toBe('blob:provider-qr');
        expect(modal.find('[data-testid="wg-provider-qr-filename"]').text()).toBe('wireguard-provider-1.png');
        expect(modal.text()).toContain('contains the profile\'s private key');
        await buttonByTestId(wrapper, 'wg-provider-qr-close').trigger('click');
        await flush();
        expect(revokeObjectURL).toHaveBeenCalledWith('blob:provider-qr');
        expect(wrapper.find('[data-testid="wg-provider-qr-modal"]').exists()).toBe(false);

        await buttonByTestId(wrapper, 'wg-provider-keypair-1').trigger('click');
        await flush();
        const keypairOptions = confirm.mock.calls[1][0] as Record<string, any>;
        expect(keypairOptions.titleKey).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.KEYPAIR.CONFIRM_TITLE');
        expect(keypairOptions.textKey).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.KEYPAIR.CONFIRM_TEXT_PEERS');
        expect(developer.generateWireGuardProviderKeypair).toHaveBeenCalledWith(1, true);
        expect(wrapper.find('[data-testid="wg-provider-profile-notice"]').text()).toContain(KEY_C);
        wrapper.unmount();

        const noPeers = setup({
            profiles: [makeProfile({ id: 3, peers: [] })],
            developerOverrides: {
                generateWireGuardProviderKeypair: vi.fn(async (id: number) => ({ data: { profileId: id, publicKey: KEY_C } }))
            }
        });
        await flush();
        await buttonByTestId(noPeers.wrapper, 'wg-provider-keypair-3').trigger('click');
        await flush();
        expect((noPeers.confirm.mock.calls[0][0] as any).textKey).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.KEYPAIR.CONFIRM_TEXT');
        expect(noPeers.developer.generateWireGuardProviderKeypair).toHaveBeenCalledWith(3, false);
        noPeers.wrapper.unmount();

        const confirmation = setup({
            profiles: [makeProfile({ id: 1 })],
            developerOverrides: {
                generateWireGuardProviderKeypair: vi.fn(async () => {
                    throw new ApiError(409, 'Conflict', { error: 'confirmation_required', messageKey: 'adminconsole.developer.error.wireguardProviderConfirmationRequired', profileId: 1 });
                })
            }
        });
        await flush();
        await buttonByTestId(confirmation.wrapper, 'wg-provider-keypair-1').trigger('click');
        await flush();
        expect(confirmation.wrapper.find('[data-testid="wg-provider-profile-error"]').text()).toContain('requires explicit confirmation');
    });

    it('resets provider data only after confirmation and clears profiles, notices and sensitive state', async () => {
        let confirmResult = async (_options?: Record<string, any>): Promise<unknown> => { throw new Error('cancel'); };
        const { wrapper, developer, confirm } = setup({
            profiles: [makeProfile({ id: 1 })],
            confirm: (options?: Record<string, any>) => confirmResult(options),
            developerOverrides: {
                getWireGuardProviderProfiles: vi.fn()
                    .mockResolvedValueOnce({ data: [makeProfile({ id: 1 })] })
                    .mockResolvedValue({ data: [] })
            }
        });
        await flush();
        await buttonByTestId(wrapper, 'wg-provider-reset').trigger('click');
        await flush();
        expect(developer.resetWireGuardProvider).not.toHaveBeenCalled();
        confirmResult = async () => true;
        await buttonByTestId(wrapper, 'wg-provider-reset').trigger('click');
        await flush();
        const options = confirm.mock.calls[1][0] as Record<string, any>;
        expect(options.titleKey).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.RESET.CONFIRM_TITLE');
        expect(options.textKey).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.RESET.CONFIRM_TEXT');
        expect(options.danger).toBe(true);
        expect(developer.resetWireGuardProvider).toHaveBeenCalledTimes(1);
        expect(wrapper.find('[data-testid="wg-provider-reset-notice"]').text()).toContain('reset');
        expect(wrapper.find('[data-testid="wg-provider-profiles-empty"]').exists()).toBe(true);
    });

    it('offers Retry enable for the active profile in double-failure ERROR state and retries via PUT enabled=true', async () => {
        const erroredProfile = makeProfile({ id: 1, enabled: true, name: 'office-vpn' });
        const otherProfile = makeProfile({ id: 2, enabled: false, name: 'lab-vpn' });
        const statusError = makeStatus({
            state: 'ERROR', enabled: false, activeProfileId: 1, activeProfileName: 'office-vpn',
            lastError: 'profile_restart_failed', killSwitchConfigured: true, guardActive: true, killSwitchActive: true
        });
        let confirmResult: (options?: Record<string, any>) => Promise<unknown> = async () => { throw new Error('cancel'); };
        const { wrapper, developer, confirm } = setup({
            profiles: [erroredProfile, otherProfile],
            status: statusError,
            confirm: (options?: Record<string, any>) => confirmResult(options),
            developerOverrides: {
                setWireGuardProviderEnabled: vi.fn(async (id: number, enabled: boolean) => ({
                    data: makeStatus({
                        state: enabled ? 'CONNECTED' : 'DISABLED', enabled,
                        activeProfileId: enabled ? id : null,
                        activeProfileName: enabled ? 'office-vpn' : null,
                        killSwitchConfigured: true
                    })
                }))
            }
        });
        await flush();
        const errorWarning = wrapper.find('[data-testid="wg-provider-warning-error"]').text();
        expect(errorWarning).toContain('Retry enable');
        expect(errorWarning).toContain('release the guard (fail-open)');
        const retry = wrapper.find('[data-testid="wg-provider-enable-1"]');
        expect(retry.exists()).toBe(true);
        expect(retry.text()).toBe('Retry enable');
        expect(wrapper.find('[data-testid="wg-provider-disable-1"]').exists()).toBe(true);
        const otherEnable = wrapper.find('[data-testid="wg-provider-enable-2"]');
        expect(otherEnable.exists()).toBe(true);
        expect(otherEnable.text()).toBe('Enable');

        // Cancelling the retry confirmation sends no PUT.
        await retry.trigger('click');
        await flush();
        expect(confirm).toHaveBeenCalledTimes(1);
        expect(developer.setWireGuardProviderEnabled).not.toHaveBeenCalled();
        confirmResult = async () => true;
        await buttonByTestId(wrapper, 'wg-provider-enable-1').trigger('click');
        await flush();
        expect(developer.getWireGuardProviderPreflight).toHaveBeenCalledWith(1);
        expect(confirm).toHaveBeenCalledTimes(2);
        const options = confirm.mock.calls[1][0] as Record<string, any>;
        expect(options.titleKey).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.CONFIRM.RETRY_TITLE');
        expect(options.titleText).toBe('Retry enabling provider profile "office-vpn"?');
        expect(options.textKey).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.CONFIRM.RETRY_TEXT');
        expect(options.okKey).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.CONFIRM.RETRY_OK');
        expect(options.danger).toBe(true);
        expect(developer.setWireGuardProviderEnabled).toHaveBeenCalledWith(1, true);
        expect(wrapper.find('[data-testid="wg-provider-profile-notice"]').text()).toContain('enabled');
        expect(wrapper.find('[data-testid="wg-provider-state"]').text()).toContain('Connected');
        expect(developer.getWireGuardProviderProfiles).toHaveBeenCalledTimes(2);
    });

    it('uses warning-free switch confirmation copy when preflight has no warnings', async () => {
        const profileA = makeProfile({ id: 1, name: 'primary-vpn', enabled: true });
        const profileB = makeProfile({ id: 2, name: 'backup-vpn', enabled: false });
        const statusA = makeStatus({
            state: 'CONNECTED', enabled: true, activeProfileId: 1, activeProfileName: 'primary-vpn'
        });
        const { wrapper, confirm, i18n } = setup({
            profiles: [profileA, profileB],
            status: statusA,
            confirm: vi.fn(async () => true)
        });
        await flush();
        await buttonByTestId(wrapper, 'wg-provider-enable-2').trigger('click');
        await flush();
        const options = confirm.mock.calls[0][0] as Record<string, any>;
        expect(options.titleKey).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.CONFIRM.SWITCH_TITLE');
        expect(options.textKey).toBe('ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.CONFIRM.SWITCH_TEXT');
        expect(options.textKey).not.toContain('WARNINGS');
        expect(options.textParams).toMatchObject({ from: 'primary-vpn', to: 'backup-vpn', count: 0 });
        const text = i18n.t(options.textKey, options.textParams);
        expect(text).toContain('previous profile is restored on failure');
        expect(text).not.toContain('warning');
        expect(text).not.toContain('0 warning');
    });

    it('renders backend per-entry customAllowedIps errors next to the CIDR field with accessible linkage', async () => {
        const { wrapper, developer } = setup({
            profiles: [],
            developerOverrides: {
                createWireGuardProviderProfile: vi.fn(async () => {
                    throw new ApiError(400, 'Bad Request', {
                        error: 'profile_invalid',
                        messageKey: 'adminconsole.developer.error.wireguardProviderInvalidProfile',
                        errors: [
                            { field: 'customAllowedIps[1]', code: 'invalid_cidr', message: 'Invalid IPv4 or IPv6 CIDR.' },
                            { field: 'customAllowedIps[0]', code: 'invalid_cidr', message: 'Invalid IPv4 or IPv6 CIDR.' }
                        ]
                    });
                })
            }
        });
        await flush();
        await buttonByTestId(wrapper, 'wg-provider-new-profile').trigger('click');
        await flush();
        await buttonByTestId(wrapper, 'wg-provider-form-name').setValue('route-errors');
        await buttonByTestId(wrapper, 'wg-provider-form-addresses').setValue('10.20.0.2/32');
        await buttonByTestId(wrapper, 'wg-provider-form-dns-servers').setValue('1.1.1.1');
        await buttonByTestId(wrapper, 'wg-provider-form-routing-mode').setValue('CUSTOM');
        await buttonByTestId(wrapper, 'wg-provider-form-custom-routes').setValue('10.30.0.0/16\n10.40.0.0/16');
        await buttonByTestId(wrapper, 'wg-provider-form-peer-key-0').setValue(KEY_B);
        await buttonByTestId(wrapper, 'wg-provider-form-peer-endpoint-0').setValue('vpn.example.com');
        await buttonByTestId(wrapper, 'wg-provider-form-save').trigger('click');
        await flush();
        expect(developer.createWireGuardProviderProfile).toHaveBeenCalledTimes(1);
        expect(wrapper.find('[data-testid="wg-provider-form"]').exists()).toBe(true);
        const textarea = wrapper.find('[data-testid="wg-provider-form-custom-routes"]');
        expect(textarea.attributes('aria-invalid')).toBe('true');
        const describedBy = textarea.attributes('aria-describedby') || '';
        expect(describedBy).toContain('wg-provider-form-custom-routes-error');
        expect(describedBy).toContain('wg-provider-form-custom-routes-entry-errors');
        const errorBox = wrapper.find('#wg-provider-form-custom-routes-error');
        expect(errorBox.exists()).toBe(true);
        expect(errorBox.attributes('role')).toBe('alert');
        const entry0 = wrapper.find('[data-testid="wg-provider-form-custom-routes-entry-error-0"]');
        const entry1 = wrapper.find('[data-testid="wg-provider-form-custom-routes-entry-error-1"]');
        expect(entry0.text()).toBe('Entry 1: Invalid IPv4 or IPv6 CIDR.');
        expect(entry1.text()).toBe('Entry 2: Invalid IPv4 or IPv6 CIDR.');
        expect(errorBox.text().indexOf('Entry 1:')).toBeLessThan(errorBox.text().indexOf('Entry 2:'));
        expect(wrapper.find('[data-testid="wg-provider-form-error"]').exists()).toBe(true);
        expect(wrapper.find('[data-testid="wg-provider-form-custom-routes-entry-errors"]').attributes('id')).toBe('wg-provider-form-custom-routes-entry-errors');
    });

    it('ignores a stale in-flight status response that resolves after an action result', async () => {
        const oldStatus = deferred<{ data: any }>();
        const getStatus = vi.fn()
            .mockResolvedValueOnce({ data: makeStatus({ state: 'DISABLED', enabled: false }) })
            .mockImplementationOnce(() => oldStatus.promise)
            .mockResolvedValueOnce({ data: makeStatus({ state: 'DISABLED', enabled: false }) });
        const { wrapper, developer } = setup({
            profiles: [makeProfile({ id: 1, enabled: false })],
            developerOverrides: { getWireGuardProviderStatus: getStatus }
        });
        await flush();
        expect(getStatus).toHaveBeenCalledTimes(1);
        await buttonByTestId(wrapper, 'wg-provider-refresh').trigger('click');
        await nextTick();
        expect(getStatus).toHaveBeenCalledTimes(2);
        await buttonByTestId(wrapper, 'wg-provider-enable-1').trigger('click');
        await flush();
        expect(developer.setWireGuardProviderEnabled).toHaveBeenCalledWith(1, true);
        expect(wrapper.find('[data-testid="wg-provider-state"]').text()).toContain('Connected');
        expect(wrapper.find('[data-testid="wg-provider-active-profile"]').text()).toBe('office-vpn (#1)');
        oldStatus.resolve({ data: makeStatus({ state: 'DISABLED', enabled: false }) });
        await flush();
        expect(wrapper.find('[data-testid="wg-provider-state"]').text()).toContain('Connected');
        expect(wrapper.find('[data-testid="wg-provider-active-profile"]').text()).toBe('office-vpn (#1)');
        expect(getStatus).toHaveBeenCalledTimes(2);
    });

    it('queues a post-action status refresh when a read is in flight and applies only the fresh response', async () => {
        const oldRead = deferred<{ data: any }>();
        const freshRead = deferred<{ data: any }>();
        const getStatus = vi.fn()
            .mockResolvedValueOnce({
                data: makeStatus({ state: 'CONNECTED', enabled: true, activeProfileId: 1, activeProfileName: 'office-vpn' })
            })
            .mockImplementationOnce(() => oldRead.promise)
            .mockImplementationOnce(() => freshRead.promise);
        const { wrapper, developer } = setup({
            profiles: [makeProfile({ id: 1, enabled: true })],
            developerOverrides: { getWireGuardProviderStatus: getStatus }
        });
        await flush();
        expect(getStatus).toHaveBeenCalledTimes(1);
        await buttonByTestId(wrapper, 'wg-provider-refresh').trigger('click');
        await nextTick();
        expect(getStatus).toHaveBeenCalledTimes(2);
        await buttonByTestId(wrapper, 'wg-provider-disable-1').trigger('click');
        await flush();
        expect(developer.setWireGuardProviderEnabled).toHaveBeenCalledWith(1, false);
        expect(wrapper.find('[data-testid="wg-provider-state"]').text()).toContain('Disabled');
        expect(getStatus).toHaveBeenCalledTimes(2);
        oldRead.resolve({
            data: makeStatus({ state: 'CONNECTED', enabled: true, activeProfileId: 1, activeProfileName: 'office-vpn' })
        });
        await flush();
        // The stale read is ignored; the queued post-action refresh starts and awaits its own response.
        expect(getStatus).toHaveBeenCalledTimes(3);
        expect(wrapper.find('[data-testid="wg-provider-state"]').text()).toContain('Disabled');
        freshRead.resolve({ data: makeStatus({ state: 'DISABLED', enabled: false, serverMode: 'LITE' }) });
        await flush();
        expect(wrapper.find('[data-testid="wg-provider-server-mode"]').text()).toBe('LITE');
        expect(wrapper.find('[data-testid="wg-provider-state"]').text()).toContain('Disabled');
        expect((wrapper.find('[data-testid="wg-provider-refresh"]').element as HTMLButtonElement).disabled).toBe(false);
    });

    it('queues a post-action profiles reload when a list read is in flight and ignores the stale list', async () => {
        const oldProfiles = deferred<{ data: any }>();
        const freshProfiles = deferred<{ data: any }>();
        const getProfiles = vi.fn()
            .mockResolvedValueOnce({ data: [makeProfile({ id: 1, enabled: false })] })
            .mockImplementationOnce(() => oldProfiles.promise)
            .mockImplementationOnce(() => freshProfiles.promise);
        const { wrapper, developer } = setup({
            profiles: [makeProfile({ id: 1, enabled: false })],
            developerOverrides: { getWireGuardProviderProfiles: getProfiles }
        });
        await flush();
        expect(getProfiles).toHaveBeenCalledTimes(1);
        await buttonByTestId(wrapper, 'wg-provider-refresh').trigger('click');
        await nextTick();
        expect(getProfiles).toHaveBeenCalledTimes(2);
        await buttonByTestId(wrapper, 'wg-provider-enable-1').trigger('click');
        await flush();
        expect(developer.setWireGuardProviderEnabled).toHaveBeenCalledWith(1, true);
        expect(getProfiles).toHaveBeenCalledTimes(2);
        oldProfiles.resolve({ data: [makeProfile({ id: 1, enabled: false })] });
        await flush();
        // The stale list was ignored while the queued fresh read is pending.
        expect(getProfiles).toHaveBeenCalledTimes(3);
        expect(wrapper.find('[data-testid="wg-provider-profile-enabled-1"]').text()).toBe('Disabled');
        freshProfiles.resolve({ data: [makeProfile({ id: 1, enabled: true, publicKey: KEY_C })] });
        await flush();
        expect(wrapper.find('[data-testid="wg-provider-profile-enabled-1"]').text()).toBe('Enabled');
        expect(wrapper.find('[data-testid="wg-provider-profile-public-key-1"]').text()).toBe(KEY_C);
    });

    it('polls provider status while active and stops polling on unmount', async () => {
        vi.useFakeTimers();
        const { wrapper, developer } = setup({ profiles: [makeProfile({ id: 1 })] });
        await flush();
        expect(developer.getWireGuardProviderStatus).toHaveBeenCalledTimes(1);
        await vi.advanceTimersByTimeAsync(5000);
        await flush();
        expect(developer.getWireGuardProviderStatus).toHaveBeenCalledTimes(2);
        wrapper.unmount();
        await vi.advanceTimersByTimeAsync(10000);
        await flush();
        expect(developer.getWireGuardProviderStatus).toHaveBeenCalledTimes(2);
    });
});

describe('DeveloperWireGuardTab sub-tabs', () => {
    it('defaults to the server tab, lazily mounts the provider tab and supports keyboard navigation', async () => {
        const state = reactive({ active: true });
        const developer: Record<string, any> = {
            ...makeDeveloperStub(state),
            getWireGuardStatus: vi.fn(async () => ({ data: { mode: 'AUS', enabled: false, runtime: {}, ipv6: {}, capabilities: {} } })),
            getWireGuardPreflight: vi.fn(async () => ({ data: { targetMode: 'LITE', checks: [] } }))
        };
        const i18n = createI18n(settingsMessages, 'en');
        const ctx = {
            i18n,
            notifications: { info: vi.fn(), warning: vi.fn(), error: vi.fn() },
            dialogService: { confirm: vi.fn(async () => true) },
            fileDownload: { triggerDownload: vi.fn(() => true), download: vi.fn() },
            device: { getAll: vi.fn(async () => ({ data: [] })) },
            logger: { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() },
            developer
        } as unknown as SettingsContext;
        const wrapper = mount(DeveloperWireGuardTab, {
            attachTo: document.body,
            global: { provide: { [settingsContextKey]: ctx } }
        });
        wrappers.push(wrapper);
        await flush();
        expect(wrapper.find('#wireguard-subpanel-server').exists()).toBe(true);
        expect(wrapper.find('#wireguard-subpanel-provider').exists()).toBe(false);
        expect(developer.getWireGuardProviderStatus).not.toHaveBeenCalled();
        expect(developer.getWireGuardProviderProfiles).not.toHaveBeenCalled();
        const serverTab = wrapper.find('[data-testid="wireguard-subtab-server"]');
        const providerTab = wrapper.find('[data-testid="wireguard-subtab-provider"]');
        expect(serverTab.text()).toBe('Server (incoming)');
        expect(providerTab.text()).toBe('Provider (outgoing)');
        expect(serverTab.attributes('aria-selected')).toBe('true');
        expect(serverTab.attributes('tabindex')).toBe('0');
        expect(providerTab.attributes('tabindex')).toBe('-1');

        await serverTab.trigger('keydown', { key: 'ArrowRight' });
        await flush();
        expect(wrapper.find('[data-testid="wireguard-subtab-provider"]').attributes('aria-selected')).toBe('true');
        expect(wrapper.find('#wireguard-subpanel-provider').exists()).toBe(true);
        expect(wrapper.find('#wireguard-subpanel-server').exists()).toBe(false);
        expect(developer.getWireGuardProviderStatus).toHaveBeenCalledTimes(1);
        expect(developer.getWireGuardProviderProfiles).toHaveBeenCalledTimes(1);

        await wrapper.find('[data-testid="wireguard-subtab-provider"]').trigger('keydown', { key: 'ArrowLeft' });
        await flush();
        expect(wrapper.find('[data-testid="wireguard-subtab-server"]').attributes('aria-selected')).toBe('true');
        await wrapper.find('[data-testid="wireguard-subtab-server"]').trigger('keydown', { key: 'End' });
        await flush();
        expect(wrapper.find('[data-testid="wireguard-subtab-provider"]').attributes('aria-selected')).toBe('true');
        await wrapper.find('[data-testid="wireguard-subtab-provider"]').trigger('keydown', { key: 'Home' });
        await flush();
        expect(wrapper.find('[data-testid="wireguard-subtab-server"]').attributes('aria-selected')).toBe('true');
    });
});

function wrapperText(wrapper: VueWrapper): string {
    return wrapper.text();
}
