import { afterEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import { nextTick, reactive, ref } from 'vue';
import { ApiError } from '../shared/api/http';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { settingsContextKey, type SettingsContext } from '../settings/context';
import { AdminApiClient } from '../settings/services/AdminApi';
import {
    DEVELOPER_DEBUG_SERVICES,
    DEVELOPER_LOG_LINE_OPTIONS,
    DEVELOPER_LOG_SOURCES,
    DeveloperService,
    developerErrorKey,
    formatDeveloperBytes,
    formatDeveloperUptime,
    isValidDeveloperHost,
    isValidDnsQueryName,
    isValidSshKeyLine,
    toDeveloperDebugFlags,
    type DeveloperCertificateInfo,
    type DeveloperDebugFlags,
    type DeveloperServiceStatus,
    type DeveloperSshKey,
    type DeveloperSystemInfo
} from '../settings/services/developer';
import DeveloperPage from '../settings/components/pages/DeveloperPage.vue';
import { createMockFetch, settle } from './helpers';

function makeLogger() {
    return {
        debug: vi.fn(),
        info: vi.fn(),
        warn: vi.fn(),
        error: vi.fn()
    };
}

const ACTIVATED_AT = Date.UTC(2026, 11, 30, 12, 0, 0);
const EXISTING_KEY_LINE = 'ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIExampleKeyBlob dev@host';
const NEW_KEY_LINE = 'ssh-rsa AAAAB3NzaC1yc2EAAAADAQABAAABAQNewKeyBlob test@host';
const CERT_INFO: DeveloperCertificateInfo = {
    subject: 'CN=eBlocker CA,O=eBlocker',
    sha256Fingerprint: 'AA:BB:CC:DD:EE:FF',
    serial: '1a2b3c',
    notBefore: Date.UTC(2026, 0, 1, 10, 0, 0),
    notAfter: Date.UTC(2027, 0, 1, 10, 0, 0),
    pemAvailable: true
};
const SYSTEM_INFO: DeveloperSystemInfo = {
    uptimeSeconds: 90061,
    loadAverage: 0.42,
    processors: 4,
    memoryTotalBytes: 4 * 1024 * 1024 * 1024,
    memoryAvailableBytes: 1024 * 1024 * 1024,
    memoryFreeBytes: 512 * 1024 * 1024,
    diskPath: '/',
    diskTotalBytes: 8 * 1024 * 1024 * 1024,
    diskUsableBytes: 4 * 1024 * 1024 * 1024,
    interfaces: [
        { name: 'eth0', displayName: 'eth0', up: true, loopback: false, addresses: ['192.168.3.10', 'fe80::1'] }
    ],
    routes: [
        { interfaceName: 'eth0', destination: '0.0.0.0', gateway: '192.168.3.1', mask: '0.0.0.0', flags: 3, metric: 0 }
    ]
};

function makeKey(line: string): DeveloperSshKey {
    const parts = line.split(/\s+/, 3);
    return {
        type: parts[0],
        comment: parts[2] || '',
        fingerprint: 'SHA256:test-' + parts[0],
        key: line
    };
}

function makeDeveloperStub(overrides: Record<string, any> = {}) {
    const state = reactive({
        active: true,
        activatedAt: ACTIVATED_AT as number | null,
        statusLoaded: true,
        error: undefined as string | undefined,
        deviceId: 'eb-1',
        serverUrl: 'https://license.example',
        sshEnabled: false,
        sshRunning: false,
        rootPasswordSet: false,
        sshKeyCount: 0
    });
    const developer: Record<string, any> = {
        state,
        getStatus: vi.fn(async () => ({
            data: {
                active: true,
                activatedAt: state.activatedAt,
                sshEnabled: state.sshEnabled,
                sshRunning: state.sshRunning,
                rootPasswordSet: state.rootPasswordSet,
                sshKeyCount: state.sshKeyCount
            }
        })),
        setRootPassword: vi.fn(async (password: string) => {
            void password;
            state.rootPasswordSet = true;
            return { data: null };
        }),
        getSshState: vi.fn(async () => ({ data: { enabled: state.sshEnabled } })),
        setSshState: vi.fn(async (enabled: boolean) => {
            state.sshEnabled = enabled;
            return { data: { enabled } };
        }),
        getSshKeys: vi.fn(async () => ({ data: [] as DeveloperSshKey[] })),
        setSshKeys: vi.fn(async (keys: string[]) => {
            const list = keys.map(makeKey);
            state.sshKeyCount = list.length;
            return { data: list };
        }),
        getLogs: vi.fn(async (source: string, lines: number) => ({
            data: { source, lines, text: 'line one from ' + source + '\nline two' }
        })),
        getDebugLogging: vi.fn(async () => ({
            data: { icapserver: false, squid: false, unbound: true, tlsForwarder: false, quicProxy: false } as DeveloperDebugFlags
        })),
        setDebugLogging: vi.fn(async (flags: Partial<DeveloperDebugFlags>) => ({
            data: {
                icapserver: false,
                squid: false,
                unbound: true,
                tlsForwarder: false,
                quicProxy: false,
                ...flags
            } as DeveloperDebugFlags
        })),
        getServices: vi.fn(async () => ({
            data: [
                { unit: 'icapserver', activeState: 'active', subState: 'running', restarts: 2 },
                { unit: 'squid', activeState: 'inactive', subState: 'dead', restarts: 0 }
            ] as DeveloperServiceStatus[]
        })),
        restartService: vi.fn(async (unit: string) => {
            void unit;
            return { data: null };
        }),
        getCertificates: vi.fn(async () => ({ data: CERT_INFO as DeveloperCertificateInfo | null })),
        regenerateCa: vi.fn(async () => ({ data: { ...CERT_INFO, serial: 'updated-serial' } })),
        clearCertificateCache: vi.fn(async () => ({ data: null })),
        ping: vi.fn(async (host: string) => ({ data: 'PING ' + host + '\n64 bytes from ' + host })),
        traceroute: vi.fn(async (host: string) => ({ data: 'traceroute to ' + host + ', 16 hops max' })),
        dnsQuery: vi.fn(async (name: string, type: string) => ({
            data: name + '. 60 IN ' + type + ' 192.0.2.1'
        })),
        historySettings: vi.fn(async (settings?: Record<string, number>) => ({
            data: {
                settings: settings ?? { firewall: 24, dns: 24, filter: 24, events: 24, https: 24, usage: 24, reserveMiB: 1024 },
                warning: true, freeMiB: 1200,
                statistics: {
                    local: Object.fromEntries(['requests','patterns','resolver','hits','misses','filter','events','https','usage'].map(k => [k, 2])),
                    restored: Object.fromEntries(['requests','patterns','resolver','hits','misses','filter','events','https','usage'].map(k => [k, 5])),
                    total: Object.fromEntries(['requests','patterns','resolver','hits','misses','filter','events','https','usage'].map(k => [k, 7])),
                    sources: 1, legacy: 0
                },
                volumes: { capture: { freeMiB: 70, warning: true }, redis: { freeMiB: 3700, warning: false } },
                groupBytes: { capture: 123, redis: -1 }, measuredAt: 1700000000, checkedAt: 1700000001
            }
        })),
        purgeFirewallHistory: vi.fn(async () => ({ data: null })),
        purgeHistory: vi.fn(async () => ({ data: null })),
        getSystemInfo: vi.fn(async () => ({ data: SYSTEM_INFO })),
        getWireGuardStatus: vi.fn(async () => ({
            data: {
                mode: 'AUS',
                enabled: false,
                runtime: { iface: 'wg0', service: 'inactive', wg: 'down', peers: 0, peerTelemetry: [] },
                serverPublicKey: null,
                peerCount: 0,
                lastError: null,
                ipv6: { featureEnabled: false, globalAddressPresent: false, forwardingEnabled: false, natAvailable: false, leakWarning: false },
                capabilities: { routingApi: false, ipv6Tunnel: false, dnsPush: false, phase: 1 }
            }
        })),
        setWireGuardMode: vi.fn(async (mode: string) => ({
            data: {
                mode,
                enabled: mode === 'LITE',
                runtime: { iface: 'wg0', service: mode === 'LITE' ? 'active' : 'inactive', wg: mode === 'LITE' ? 'up' : 'down', peers: 0, peerTelemetry: [] },
                serverPublicKey: null,
                peerCount: 0,
                lastError: null,
                ipv6: { featureEnabled: false, globalAddressPresent: false, forwardingEnabled: false, natAvailable: false, leakWarning: false },
                capabilities: { routingApi: false, ipv6Tunnel: false, dnsPush: false, phase: 1 }
            }
        })),
        getWireGuardPreflight: vi.fn(async (targetMode: string) => ({
            data: { targetMode, currentMode: 'AUS', passed: true, blocked: false, requiresConfirmation: false, warnings: 0, checks: [] }
        })),
        getWireGuardEndpoint: vi.fn(async () => ({ data: { type: 'FIXED_IP', host: '' } })),
        setWireGuardEndpoint: vi.fn(async (config: any) => ({ data: config })),
        getWireGuardPeers: vi.fn(async () => ({ data: [] as any[] })),
        createWireGuardPeer: vi.fn(async (name: string) => ({
            data: { id: 1, name, publicKey: 'peer-public-key', allowedIp: '10.13.13.2/32', allowLanAccess: false }
        })),
        deleteWireGuardPeer: vi.fn(async () => ({ data: true })),
        setWireGuardPeerLanAccess: vi.fn(async (id: number, allowLanAccess: boolean) => ({
            data: { id, name: 'peer', publicKey: 'peer-public-key', allowedIp: '10.13.13.2/32', allowLanAccess }
        })),
        getWireGuardClientConfig: vi.fn(async (peerId: number) => ({
            data: { peerId, configuration: '[Interface]\nPrivateKey = synthetic-test-key\n' }
        })),
        getWireGuardPeerQrCode: vi.fn(async () => new Blob(['png-bytes'], { type: 'image/png' })),
        resetWireGuard: vi.fn(async () => ({
            data: {
                mode: 'AUS',
                enabled: false,
                runtime: { iface: 'wg0', service: 'inactive', wg: 'down', peers: 0, peerTelemetry: [] },
                serverPublicKey: null,
                peerCount: 0,
                lastError: null,
                ipv6: { featureEnabled: false, globalAddressPresent: false, forwardingEnabled: false, natAvailable: false, leakWarning: false },
                capabilities: { routingApi: false, ipv6Tunnel: false, dnsPush: false, phase: 1 }
            }
        })),
        clearError: vi.fn(),
        isActive: () => state.active === true,
        ...overrides
    };
    return developer;
}

function makeSettingsContext(developer: Record<string, any>, options: {
    language?: 'en' | 'de';
    dialogConfirm?: (options: Record<string, any>) => Promise<true>;
} = {}) {
    const i18n = createI18n(settingsMessages, options.language || 'en');
    const notifications = { info: vi.fn(), warning: vi.fn(), error: vi.fn() };
    const dialogService = {
        confirm: vi.fn(options.dialogConfirm || (async () => true))
    };
    const fileDownload = {
        download: vi.fn(async (path: string, filename?: string) => {
            void filename;
            return path.split('/').pop() || 'download.crt';
        }),
        triggerDownload: vi.fn((blob: Blob, contentType: string, filename: string) => {
            void blob;
            void contentType;
            void filename;
            return true;
        })
    };
    const logger = makeLogger();
    const ctx = {
        i18n,
        notifications,
        dialogService,
        device: { getAll: vi.fn(async () => ({ data: [{ id: 'device:001122334455', name: 'Lab' }] })) },
        fileDownload,
        logger,
        developer,
        router: {
            current: ref({ name: 'developer', params: {}, query: {}, path: '#!/developer' }),
            goToState: vi.fn(),
            setWorkflowState: vi.fn(),
            clearWorkflow: vi.fn(),
            setDynamicFlags: vi.fn()
        }
    } as unknown as SettingsContext & Record<string, any>;
    return { ctx, i18n, notifications, dialogService, fileDownload, logger };
}

function mountPage(ctx: SettingsContext): VueWrapper {
    return mount(DeveloperPage, {
        global: { provide: { [settingsContextKey]: ctx } },
        attachTo: document.body
    });
}

async function clickTab(wrapper: VueWrapper, label: string): Promise<void> {
    const tab = wrapper.findAll('[role="tab"]').find((candidate) => candidate.text().trim() === label);
    if (!tab) {
        throw new Error('Tab not found: ' + label);
    }
    await tab.trigger('click');
    await settle();
}

function textOf(wrapper: { text(): string }): string {
    return wrapper.text().replace(/\s+/g, ' ');
}

let wrapper: VueWrapper | undefined;

afterEach(() => {
    if (wrapper) {
        wrapper.unmount();
        wrapper = undefined;
    }
    vi.useRealTimers();
    vi.restoreAllMocks();
    document.body.innerHTML = '';
});

describe('DeveloperService API methods', () => {
    function makeService(mock: ReturnType<typeof createMockFetch>) {
        const api = new AdminApiClient(() => 'admin-jwt', mock.fetchFn);
        const logger = makeLogger();
        return { service: new DeveloperService(api, logger), logger };
    }

    it('sets the root password, validates length locally and never logs the password', async () => {
        const mock = createMockFetch({
            'POST /api/adminconsole/developer/root-password': { status: 204 }
        });
        const { service, logger } = makeService(mock);

        await expect(service.setRootPassword('short')).rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.PASSWORD_TOO_SHORT');
        expect(mock.requests).toHaveLength(0);

        const response = await service.setRootPassword('S3cretPass!');
        expect(response.status).toBe(204);
        const request = mock.find('POST', '/api/adminconsole/developer/root-password')[0];
        expect(request.body).toEqual({ password: 'S3cretPass!' });
        expect(request.headers.get('Authorization')).toBe('Bearer admin-jwt');
        expect(JSON.stringify(service.state)).not.toContain('S3cretPass!');
        Object.values(logger).forEach((logFn) => {
            expect(JSON.stringify((logFn as any).mock.calls)).not.toContain('S3cretPass!');
        });
    });

    it('maps root password and SSH errors to translated keys', async () => {
        const mock = createMockFetch({
            'POST /api/adminconsole/developer/root-password': {
                status: 400,
                body: 'adminconsole.developer.error.invalidPassword'
            },
            'PUT /api/adminconsole/developer/ssh': {
                status: 409,
                body: 'adminconsole.developer.error.credentialsRequired'
            },
            'PUT /api/adminconsole/developer/ssh-keys': {
                status: 400,
                body: 'adminconsole.developer.error.invalidSshKey'
            }
        });
        const { service } = makeService(mock);

        await expect(service.setRootPassword('S3cretPass!')).rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.INVALID_PASSWORD');
        await expect(service.setSshState(true)).rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.CREDENTIALS_REQUIRED');
        await expect(service.setSshKeys(['bad'])).rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.INVALID_SSH_KEY');
    });

    it('loads and updates SSH state and keys without logging key material', async () => {
        const mock = createMockFetch({
            'GET /api/adminconsole/developer/ssh': { body: { enabled: false } },
            'PUT /api/adminconsole/developer/ssh': (request) => ({ body: request.body }),
            'GET /api/adminconsole/developer/ssh-keys': { body: [makeKey(EXISTING_KEY_LINE)] },
            'PUT /api/adminconsole/developer/ssh-keys': (request) => {
                const body = request.body as { keys: string[] };
                return { body: body.keys.map(makeKey) };
            }
        });
        const { service, logger } = makeService(mock);

        const ssh = await service.getSshState();
        expect(ssh.data.enabled).toBe(false);
        const updated = await service.setSshState(true);
        expect(updated.data.enabled).toBe(true);
        expect(mock.find('PUT', '/api/adminconsole/developer/ssh')[0].body).toEqual({ enabled: true });

        const keys = await service.getSshKeys();
        expect(keys.data).toHaveLength(1);
        expect(keys.data[0].fingerprint).toBe('SHA256:test-ssh-ed25519');

        const saved = await service.setSshKeys([EXISTING_KEY_LINE, NEW_KEY_LINE]);
        expect(saved.data).toHaveLength(2);
        expect(mock.find('PUT', '/api/adminconsole/developer/ssh-keys')[0].body)
            .toEqual({ keys: [EXISTING_KEY_LINE, NEW_KEY_LINE] });
        expect(JSON.stringify(service.state)).not.toContain('AAAAC3NzaC1lZDI1NTE5');
        Object.values(logger).forEach((logFn) => {
            expect(JSON.stringify((logFn as any).mock.calls)).not.toContain('AAAAC3NzaC1lZDI1NTE5');
            expect(JSON.stringify((logFn as any).mock.calls)).not.toContain('AAAAB3NzaC1yc2E');
        });
    });

    it('fetches logs with query parameters and debug flags, services and restarts', async () => {
        const mock = createMockFetch({
            'GET /api/adminconsole/developer/logs?source=squid&lines=500': {
                body: { source: 'squid', lines: 500, text: 'squid log line' }
            },
            'GET /api/adminconsole/developer/debug-logging': {
                body: { icapserver: true, squid: false, unbound: true, tlsForwarder: false, quicProxy: false }
            },
            'PUT /api/adminconsole/developer/debug-logging': (request) => ({ body: request.body }),
            'GET /api/adminconsole/developer/services': {
                body: [{ unit: 'icapserver', activeState: 'active', subState: 'running', restarts: 1 }]
            },
            'POST /api/adminconsole/developer/services/icapserver/restart': { status: 204 }
        });
        const { service } = makeService(mock);

        const logs = await service.getLogs('squid', 500);
        expect(logs.data).toEqual({ source: 'squid', lines: 500, text: 'squid log line' });

        const debug = await service.getDebugLogging();
        expect(debug.data.icapserver).toBe(true);
        const debugSet = await service.setDebugLogging({ squid: true });
        expect(debugSet.data).toEqual({ squid: true });
        expect(mock.find('PUT', '/api/adminconsole/developer/debug-logging')[0].body).toEqual({ squid: true });

        const services = await service.getServices();
        expect(services.data).toHaveLength(1);
        expect(services.data[0].unit).toBe('icapserver');

        const restart = await service.restartService('icapserver');
        expect(restart.status).toBe(204);
        expect(mock.count('POST', '/api/adminconsole/developer/services/icapserver/restart')).toBe(1);
    });

    it('fetches, regenerates and clears certificates and maps failures', async () => {
        const mock = createMockFetch({
            'GET /api/adminconsole/developer/certificates': { body: CERT_INFO },
            'POST /api/adminconsole/developer/certificates/ca': { body: { ...CERT_INFO, serial: 'new' } },
            'POST /api/adminconsole/developer/certificates/cache/clear': { status: 204 },
            'GET /api/adminconsole/developer/services': { body: [] }
        });
        const { service } = makeService(mock);

        const info = await service.getCertificates();
        expect(info.data).toEqual(CERT_INFO);
        const regenerated = await service.regenerateCa();
        expect(regenerated.data?.serial).toBe('new');
        const cleared = await service.clearCertificateCache();
        expect(cleared.status).toBe(204);

        mock.route('POST', '/api/adminconsole/developer/certificates/ca', {
            status: 409,
            body: 'adminconsole.developer.error.caGenerationFailed'
        });
        await expect(service.regenerateCa()).rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.CA_GENERATION_FAILED');

        mock.route('POST', '/api/adminconsole/developer/certificates/cache/clear', {
            status: 409,
            body: 'adminconsole.developer.error.cacheClearFailed'
        });
        await expect(service.clearCertificateCache()).rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.CACHE_CLEAR_FAILED');
    });

    it('posts the confirmed identifier and reports missing administrator protection', async () => {
        const path = '/api/adminconsole/developer/firewall-history/purge';
        const mock = createMockFetch({ ['POST ' + path]: { status: 204 } });
        const { service } = makeService(mock);
        const deviceId = 'device:001122334455';
        await service.purgeFirewallHistory(deviceId);
        expect(mock.find('POST', path)[0].body).toEqual({ deviceId, confirmedDeviceId: deviceId });
        mock.route('POST', path, { status: 403, body: 'adminconsole.developer.error.adminPasswordRequired' });
        await expect(service.purgeFirewallHistory(deviceId)).rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.ADMIN_PASSWORD_REQUIRED');
    });

    it('posts the selected scope and confirms its device only when applicable', async () => {
        const path = '/api/adminconsole/developer/history/purge';
        const mock = createMockFetch({ ['POST ' + path]: { status: 204 } });
        const { service } = makeService(mock);
        const deviceId = 'device:001122334455';
        await service.purgeHistory('DEVICE', deviceId);
        await service.purgeHistory('EVENTS');
        expect(mock.find('POST', path).map((request) => request.body)).toEqual([
            { scope: 'DEVICE', confirmedScope: 'DEVICE', deviceId, confirmedDeviceId: deviceId },
            { scope: 'EVENTS', confirmedScope: 'EVENTS' }
        ]);
    });

    it('runs ping, traceroute, DNS and system info calls with plain-text results', async () => {
        const mock = createMockFetch({
            'POST /api/adminconsole/developer/tools/ping': { body: 'PING 192.168.3.1: 3 packets' },
            'POST /api/adminconsole/developer/tools/traceroute': { body: 'traceroute to example.com' },
            'POST /api/adminconsole/developer/tools/dns': { body: 'example.com. 60 IN A 192.0.2.1' },
            'GET /api/adminconsole/developer/system': { body: SYSTEM_INFO }
        });
        const { service } = makeService(mock);

        const ping = await service.ping('192.168.3.1');
        expect(ping.data).toBe('PING 192.168.3.1: 3 packets');
        expect(mock.find('POST', '/api/adminconsole/developer/tools/ping')[0].body).toEqual({ host: '192.168.3.1' });

        const traceroute = await service.traceroute('example.com');
        expect(traceroute.data).toBe('traceroute to example.com');
        expect(mock.find('POST', '/api/adminconsole/developer/tools/traceroute')[0].body).toEqual({ host: 'example.com' });

        const dns = await service.dnsQuery('example.com', 'A');
        expect(dns.data).toBe('example.com. 60 IN A 192.0.2.1');
        expect(mock.find('POST', '/api/adminconsole/developer/tools/dns')[0].body)
            .toEqual({ name: 'example.com', type: 'A' });

        const system = await service.getSystemInfo();
        expect(system.data).toEqual(SYSTEM_INFO);

        mock.route('POST', '/api/adminconsole/developer/tools/ping', {
            status: 400,
            body: 'adminconsole.developer.error.invalidRequest'
        });
        await expect(service.ping('bad host')).rejects.toBe('ADMINCONSOLE.DEVELOPER.ERROR.INVALID_REQUEST');
    });

    it('maps backend error keys through developerErrorKey', () => {
        expect(developerErrorKey(new ApiError(409, 'Conflict', 'adminconsole.developer.error.credentialsRequired')))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.CREDENTIALS_REQUIRED');
        expect(developerErrorKey('adminconsole.developer.error.invalidSshKey'))
            .toBe('ADMINCONSOLE.DEVELOPER.ERROR.INVALID_SSH_KEY');
    });
});

describe('Developer validation and formatting helpers', () => {
    it('validates SSH key lines, hosts and DNS names', () => {
        expect(isValidSshKeyLine(EXISTING_KEY_LINE)).toBe(true);
        expect(isValidSshKeyLine(NEW_KEY_LINE)).toBe(true);
        expect(isValidSshKeyLine('not-a-key')).toBe(false);
        expect(isValidSshKeyLine('ssh-dss AAAAB3NzaC1kc3MAAACB')).toBe(false);
        expect(isValidSshKeyLine('ssh-ed25519')).toBe(false);
        expect(isValidSshKeyLine('ssh-ed25519 AAAA\nssh-rsa AAAA')).toBe(false);

        expect(isValidDeveloperHost('192.168.3.1')).toBe(true);
        expect(isValidDeveloperHost('example.com')).toBe(true);
        expect(isValidDeveloperHost('bad host')).toBe(false);
        expect(isValidDeveloperHost('http://example.com')).toBe(false);
        expect(isValidDeveloperHost('')).toBe(false);
        expect(isValidDeveloperHost('-f')).toBe(false);
        expect(isValidDeveloperHost('-example.com')).toBe(false);

        expect(isValidDnsQueryName('example.com')).toBe(true);
        expect(isValidDnsQueryName('example.com.')).toBe(true);
        expect(isValidDnsQueryName('_dmarc.example.com')).toBe(true);
        expect(isValidDnsQueryName('bad name')).toBe(false);
        expect(isValidDnsQueryName('example..com')).toBe(false);
        expect(isValidDnsQueryName('')).toBe(false);
    });

    it('exposes fixed option lists and normalizes debug flags', () => {
        expect(DEVELOPER_LOG_SOURCES).toContain('system');
        expect(DEVELOPER_LOG_SOURCES).toContain('journal');
        expect(DEVELOPER_LOG_SOURCES).toContain('tls-forwarder');
        expect(DEVELOPER_LOG_LINE_OPTIONS).toEqual([50, 100, 200, 500]);
        expect(DEVELOPER_DEBUG_SERVICES).toEqual(['icapserver', 'squid', 'unbound', 'tlsForwarder', 'quicProxy']);

        expect(toDeveloperDebugFlags(null)).toEqual({
            icapserver: false, squid: false, unbound: false, tlsForwarder: false, quicProxy: false
        });
        expect(toDeveloperDebugFlags({ squid: true, unbound: 'yes' })).toEqual({
            icapserver: false, squid: true, unbound: false, tlsForwarder: false, quicProxy: false
        });
    });

    it('formats developer uptime and byte sizes', () => {
        expect(formatDeveloperUptime(90061)).toBe('1d 1h 1m 1s');
        expect(formatDeveloperUptime(0)).toBe('0s');
        expect(formatDeveloperUptime(3661)).toBe('1h 1m 1s');
        expect(formatDeveloperBytes(4 * 1024 * 1024 * 1024)).toBe('4.0 GiB');
        expect(formatDeveloperBytes(512)).toBe('512 B');
    });
});

describe('DeveloperPage tabs and Access tab', () => {
    it('renders all seven tabs and mounts the selected tab panel', async () => {
        const developer = makeDeveloperStub();
        const { ctx } = makeSettingsContext(developer);
        wrapper = mountPage(ctx);
        await settle();

        const tabs = wrapper.findAll('[role="tab"]');
        expect(tabs.map((tab) => tab.text().trim())).toEqual([
            'Access', 'Logs & Debug', 'Services', 'Certificates', 'Tools', 'WireGuard', 'Statistics'
        ]);
        expect(wrapper.find('.settings-developer-view').exists()).toBe(true);
        expect(wrapper.find('.settings-developer-access').exists()).toBe(true);
        expect(tabs[0].attributes('aria-selected')).toBe('true');
        expect(tabs[0].attributes('aria-controls')).toBe('developer-panel-access');
        expect(wrapper.find('#developer-panel-access').attributes('role')).toBe('tabpanel');

        await clickTab(wrapper, 'Logs & Debug');
        expect(wrapper.find('.settings-developer-logs').exists()).toBe(true);
        expect(wrapper.find('.settings-developer-access').exists()).toBe(false);
        expect(developer.getLogs).toHaveBeenCalled();
        expect(developer.getDebugLogging).toHaveBeenCalled();

        await clickTab(wrapper, 'Services');
        expect(wrapper.find('.settings-developer-services').exists()).toBe(true);
        expect(developer.getServices).toHaveBeenCalled();

        await clickTab(wrapper, 'Certificates');
        expect(wrapper.find('.settings-developer-certificates').exists()).toBe(true);
        expect(developer.getCertificates).toHaveBeenCalled();

        await clickTab(wrapper, 'Tools');
        expect(wrapper.find('.settings-developer-tools').exists()).toBe(true);
        expect(developer.getSystemInfo).toHaveBeenCalled();

        await clickTab(wrapper, 'WireGuard');
        expect(wrapper.find('.settings-developer-wireguard').exists()).toBe(true);
        expect(wrapper.find('#developer-panel-wireguard').attributes('role')).toBe('tabpanel');
        expect(developer.getWireGuardStatus).toHaveBeenCalled();
        expect(developer.getWireGuardPreflight).toHaveBeenCalledWith('LITE');

        await clickTab(wrapper, 'Access');
        expect(wrapper.find('.settings-developer-access').exists()).toBe(true);
    });

    it('blocks a mismatched or too short root password on the client', async () => {
        const developer = makeDeveloperStub();
        const { ctx, i18n } = makeSettingsContext(developer);
        wrapper = mountPage(ctx);
        await settle();

        await wrapper.get('input[name="rootPassword"]').setValue('password-one');
        await wrapper.get('input[name="rootPasswordConfirm"]').setValue('password-two');
        await wrapper.get('form.settings-developer-password-form').trigger('submit');
        await settle();

        expect(developer.setRootPassword).not.toHaveBeenCalled();
        expect(wrapper.get('.settings-developer-access [role="alert"]').text())
            .toBe(i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.PASSWORD_MISMATCH'));

        await wrapper.get('input[name="rootPassword"]').setValue('short');
        await wrapper.get('input[name="rootPasswordConfirm"]').setValue('short');
        await wrapper.get('form.settings-developer-password-form').trigger('submit');
        await settle();

        expect(developer.setRootPassword).not.toHaveBeenCalled();
        expect(wrapper.get('.settings-developer-access [role="alert"]').text())
            .toBe(i18n.t('ADMINCONSOLE.DEVELOPER.ERROR.PASSWORD_TOO_SHORT'));
    });

    it('submits a valid root password, clears the fields and never logs the password', async () => {
        const developer = makeDeveloperStub();
        const { ctx, notifications, logger } = makeSettingsContext(developer);
        wrapper = mountPage(ctx);
        await settle();

        const secret = 'S3cretPass!';
        await wrapper.get('input[name="rootPassword"]').setValue(secret);
        await wrapper.get('input[name="rootPasswordConfirm"]').setValue(secret);
        expect((wrapper.get('input[name="rootPassword"]').element as HTMLInputElement).type).toBe('password');
        expect((wrapper.get('input[name="rootPasswordConfirm"]').element as HTMLInputElement).type).toBe('password');
        await wrapper.get('form.settings-developer-password-form').trigger('submit');
        await settle();

        expect(developer.setRootPassword).toHaveBeenCalledTimes(1);
        expect(developer.setRootPassword).toHaveBeenCalledWith(secret);
        expect((wrapper.get('input[name="rootPassword"]').element as HTMLInputElement).value).toBe('');
        expect((wrapper.get('input[name="rootPasswordConfirm"]').element as HTMLInputElement).value).toBe('');
        expect(notifications.info).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.ACCESS.PASSWORD_SAVED');
        expect(wrapper.find('.settings-developer-access [role="alert"]').exists()).toBe(false);
        expect(wrapper.get('.settings-developer-access').text()).toContain('A root password is set.');
        Object.values(logger).forEach((logFn) => {
            expect(JSON.stringify((logFn as any).mock.calls)).not.toContain(secret);
        });
        expect(JSON.stringify(developer.state)).not.toContain(secret);
    });

    it('shows a translated error notification when saving the root password fails', async () => {
        const developer = makeDeveloperStub({
            setRootPassword: vi.fn(async () => {
                throw 'ADMINCONSOLE.DEVELOPER.ERROR.INVALID_PASSWORD';
            })
        });
        const { ctx, notifications } = makeSettingsContext(developer);
        wrapper = mountPage(ctx);
        await settle();

        await wrapper.get('input[name="rootPassword"]').setValue('S3cretPass!');
        await wrapper.get('input[name="rootPasswordConfirm"]').setValue('S3cretPass!');
        await wrapper.get('form.settings-developer-password-form').trigger('submit');
        await settle();

        expect(wrapper.get('.settings-developer-access [role="alert"]').text()).toBe('The root password is invalid.');
        expect(notifications.error).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.ERROR.INVALID_PASSWORD');
        expect((wrapper.get('input[name="rootPassword"]').element as HTMLInputElement).value).toBe('');
    });

    it('disables the SSH toggle without credentials and shows the hint', async () => {
        const developer = makeDeveloperStub();
        const { ctx, i18n } = makeSettingsContext(developer);
        wrapper = mountPage(ctx);
        await settle();

        const toggle = wrapper.get('input[name="sshEnabled"]');
        expect(toggle.attributes('disabled')).toBeDefined();
        expect(wrapper.get('.settings-developer-access').text())
            .toContain(i18n.t('ADMINCONSOLE.DEVELOPER.ACCESS.SSH_CREDENTIALS_HINT'));
        expect(wrapper.get('.settings-developer-access').text()).toContain('SSH is disabled.');

        wrapper.unmount();
        wrapper = undefined;

        const developerWithPassword = makeDeveloperStub();
        developerWithPassword.state.rootPasswordSet = true;
        const second = makeSettingsContext(developerWithPassword);
        wrapper = mountPage(second.ctx);
        await settle();
        expect(wrapper.get('input[name="sshEnabled"]').attributes('disabled')).toBeUndefined();
    });

    it('enables SSH through the toggle and handles failures', async () => {
        const developer = makeDeveloperStub();
        developer.state.rootPasswordSet = true;
        const { ctx, notifications } = makeSettingsContext(developer);
        wrapper = mountPage(ctx);
        await settle();

        const toggle = wrapper.get('input[name="sshEnabled"]');
        await toggle.setValue(true);
        await settle();
        expect(developer.setSshState).toHaveBeenCalledWith(true);
        expect(notifications.info).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.ACCESS.SSH_ENABLED_NOTIFICATION');
        expect((wrapper.get('input[name="sshEnabled"]').element as HTMLInputElement).checked).toBe(true);

        developer.setSshState.mockRejectedValueOnce('ADMINCONSOLE.DEVELOPER.ERROR.INVALID_REQUEST');
        await wrapper.get('input[name="sshEnabled"]').setValue(false);
        await settle();

        expect(wrapper.get('.settings-developer-access [role="alert"]').text()).toBe('The request is invalid.');
        expect(notifications.error).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.ERROR.INVALID_REQUEST');
        expect((wrapper.get('input[name="sshEnabled"]').element as HTMLInputElement).checked).toBe(true);
    });

    it('adds and removes SSH keys through setSshKeys with client validation', async () => {
        const developer = makeDeveloperStub({
            getSshKeys: vi.fn(async () => ({ data: [makeKey(EXISTING_KEY_LINE)] }))
        });
        const { ctx, notifications } = makeSettingsContext(developer);
        wrapper = mountPage(ctx);
        await settle();

        let rows = wrapper.findAll('.settings-developer-keys-table tbody tr');
        expect(rows).toHaveLength(1);
        expect(rows[0].text()).toContain('dev@host');
        expect(rows[0].text()).toContain('SHA256:test-ssh-ed25519');

        await wrapper.get('textarea[name="sshKey"]').setValue('invalid key');
        await wrapper.get('form.settings-developer-key-form').trigger('submit');
        await settle();
        expect(developer.setSshKeys).not.toHaveBeenCalled();
        expect(wrapper.get('.settings-developer-access [role="alert"]').text()).toBe('The SSH key is invalid.');

        await wrapper.get('textarea[name="sshKey"]').setValue(NEW_KEY_LINE);
        await wrapper.get('form.settings-developer-key-form').trigger('submit');
        await settle();
        expect(developer.setSshKeys).toHaveBeenNthCalledWith(1, [EXISTING_KEY_LINE, NEW_KEY_LINE]);
        expect(notifications.info).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.ACCESS.SSH_KEY_ADDED');
        expect((wrapper.get('textarea[name="sshKey"]').element as HTMLTextAreaElement).value).toBe('');
        rows = wrapper.findAll('.settings-developer-keys-table tbody tr');
        expect(rows).toHaveLength(2);
        expect(rows[1].text()).toContain('test@host');

        const removeButtons = wrapper.findAll('.settings-developer-keys-table tbody tr button');
        await removeButtons[1].trigger('click');
        await settle();
        expect(developer.setSshKeys).toHaveBeenNthCalledWith(2, [EXISTING_KEY_LINE]);
        expect(notifications.info).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.ACCESS.SSH_KEY_REMOVED');
        expect(wrapper.findAll('.settings-developer-keys-table tbody tr')).toHaveLength(1);
    });

    it('disables SSH key changes when the key list failed to load or is still loading', async () => {
        const failedDeveloper = makeDeveloperStub({
            getSshKeys: vi.fn(async () => {
                throw 'ADMINCONSOLE.DEVELOPER.ERROR.UNKNOWN';
            })
        });
        const failed = makeSettingsContext(failedDeveloper);
        wrapper = mountPage(failed.ctx);
        await settle();

        const textarea = wrapper.get('textarea[name="sshKey"]');
        expect(textarea.attributes('disabled')).toBeDefined();
        const addButton = wrapper.findAll('button')
            .find((candidate) => candidate.text().trim() === 'Add SSH key')!;
        expect(addButton.attributes('disabled')).toBeDefined();
        expect(wrapper.find('.settings-developer-access [role="alert"]').exists()).toBe(true);

        await wrapper.get('form.settings-developer-key-form').trigger('submit');
        await settle();
        expect(failedDeveloper.setSshKeys).not.toHaveBeenCalled();

        wrapper.unmount();
        wrapper = undefined;

        const loadingDeveloper = makeDeveloperStub({
            getSshKeys: vi.fn(() => new Promise(() => undefined))
        });
        const loading = makeSettingsContext(loadingDeveloper);
        wrapper = mountPage(loading.ctx);
        await nextTick();
        expect(wrapper.get('textarea[name="sshKey"]').attributes('disabled')).toBeDefined();
        const loadingAdd = wrapper.findAll('button')
            .find((candidate) => candidate.text().trim() === 'Add SSH key')!;
        expect(loadingAdd.attributes('disabled')).toBeDefined();
        await wrapper.get('form.settings-developer-key-form').trigger('submit');
        await settle();
        expect(loadingDeveloper.setSshKeys).not.toHaveBeenCalled();
    });

    it('emits openDeveloperConsole when the web console button is clicked', async () => {
        const developer = makeDeveloperStub();
        const { ctx } = makeSettingsContext(developer);
        wrapper = mountPage(ctx);
        await settle();

        const button = wrapper.findAll('button').find((candidate) => candidate.text().trim() === 'Open web console');
        expect(button).toBeDefined();
        await button!.trigger('click');
        expect(wrapper.emitted('openDeveloperConsole')).toHaveLength(1);
    });
});

describe('DeveloperPage Logs & Debug tab', () => {
    async function openLogsTab() {
        const developer = makeDeveloperStub();
        const settings = makeSettingsContext(developer);
        wrapper = mountPage(settings.ctx);
        await settle();
        await clickTab(wrapper, 'Logs & Debug');
        return { developer, ...settings };
    }

    it('loads logs with source and lines selectors and renders monospace output', async () => {
        const { developer } = await openLogsTab();

        expect(developer.getLogs).toHaveBeenCalledWith('system', 200);
        const sourceOptions = wrapper!.findAll('select[name="logSource"] option').map((option) => option.attributes('value'));
        expect(sourceOptions).toEqual([...DEVELOPER_LOG_SOURCES]);
        const lineOptions = wrapper!.findAll('select[name="logLines"] option').map((option) => option.text().trim());
        expect(lineOptions).toEqual(['50', '100', '200', '500']);
        expect(wrapper!.get('.settings-developer-log-pane').text()).toContain('line one from system');

        await wrapper!.get('select[name="logSource"]').setValue('squid');
        await settle();
        expect(developer.getLogs).toHaveBeenLastCalledWith('squid', 200);

        await wrapper!.get('select[name="logLines"]').setValue('500');
        await settle();
        expect(developer.getLogs).toHaveBeenLastCalledWith('squid', 500);
        expect(wrapper!.get('.settings-developer-log-pane').text()).toContain('line one from squid');
    });

    it('polls live logs every two seconds while enabled and stops on unmount', async () => {
        vi.useFakeTimers();
        const { developer } = await openLogsTab();
        const baseline = developer.getLogs.mock.calls.length;

        vi.advanceTimersByTime(4000);
        await settle();
        expect(developer.getLogs.mock.calls.length).toBe(baseline);

        await wrapper!.get('input[name="liveRefresh"]').setValue(true);
        await vi.advanceTimersByTimeAsync(2000);
        await settle();
        expect(developer.getLogs.mock.calls.length).toBe(baseline + 1);

        await vi.advanceTimersByTimeAsync(2000);
        await settle();
        expect(developer.getLogs.mock.calls.length).toBe(baseline + 2);

        await wrapper!.get('input[name="liveRefresh"]').setValue(false);
        await vi.advanceTimersByTimeAsync(6000);
        await settle();
        expect(developer.getLogs.mock.calls.length).toBe(baseline + 2);

        await wrapper!.get('input[name="liveRefresh"]').setValue(true);
        await vi.advanceTimersByTimeAsync(2000);
        await settle();
        expect(developer.getLogs.mock.calls.length).toBe(baseline + 3);

        wrapper!.unmount();
        wrapper = undefined;
        await vi.advanceTimersByTimeAsync(6000);
        await settle();
        expect(developer.getLogs.mock.calls.length).toBe(baseline + 3);
    });

    it('copies and downloads the log output', async () => {
        const writeText = vi.fn(async () => undefined);
        Object.defineProperty(navigator, 'clipboard', {
            value: { writeText },
            configurable: true
        });
        const { fileDownload, notifications } = await openLogsTab();

        const findButton = (label: string) => wrapper!.findAll('button')
            .find((candidate) => candidate.text().trim() === label)!;
        await findButton('Copy').trigger('click');
        await settle();
        expect(writeText).toHaveBeenCalledWith('line one from system\nline two');
        expect(notifications.info).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.LOGS.COPIED');

        await findButton('Download').trigger('click');
        expect(fileDownload.triggerDownload).toHaveBeenCalledTimes(1);
        const [blob, contentType, filename] = fileDownload.triggerDownload.mock.calls[0];
        expect(contentType).toBe('text/plain');
        expect(filename).toBe('eblocker-system-logs.txt');
        expect(blob).toBeInstanceOf(Blob);
        expect(await (blob as Blob).text()).toBe('line one from system\nline two');
    });

    it('shows the debug warning and toggles debug logging per service', async () => {
        const { developer, notifications } = await openLogsTab();

        expect(developer.getDebugLogging).toHaveBeenCalledTimes(1);
        const warning = wrapper!.get('.settings-developer-debug-warning').text();
        expect(warning).toContain('URLs');
        expect(warning).toContain('hostnames');
        const unbound = wrapper!.get('input[name="debug-unbound"]');
        expect((unbound.element as HTMLInputElement).checked).toBe(true);
        const squid = wrapper!.get('input[name="debug-squid"]');
        expect((squid.element as HTMLInputElement).checked).toBe(false);

        await squid.setValue(true);
        await settle();
        expect(developer.setDebugLogging).toHaveBeenCalledWith({ squid: true });
        expect((wrapper!.get('input[name="debug-squid"]').element as HTMLInputElement).checked).toBe(true);
        expect(notifications.info).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.LOGS.DEBUG_SAVED');
    });

    it('reverts a debug toggle and notifies when the update fails', async () => {
        const developer = makeDeveloperStub({
            setDebugLogging: vi.fn(async () => {
                throw 'ADMINCONSOLE.DEVELOPER.ERROR.INVALID_REQUEST';
            })
        });
        const settings = makeSettingsContext(developer);
        wrapper = mountPage(settings.ctx);
        await settle();
        await clickTab(wrapper, 'Logs & Debug');

        await wrapper.get('input[name="debug-squid"]').setValue(true);
        await settle();

        expect(settings.notifications.error).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.ERROR.INVALID_REQUEST');
        expect(wrapper.get('.settings-developer-logs [role="alert"]').text()).toBe('The request is invalid.');
        expect((wrapper.get('input[name="debug-squid"]').element as HTMLInputElement).checked).toBe(false);
    });
});

describe('DeveloperPage Services tab', () => {
    async function openServicesTab(developer?: Record<string, any>) {
        const dev = developer || makeDeveloperStub();
        const settings = makeSettingsContext(dev);
        wrapper = mountPage(settings.ctx);
        await settle();
        await clickTab(wrapper, 'Services');
        return { developer: dev, ...settings };
    }

    function rowFor(unit: string) {
        return wrapper!.findAll('.settings-developer-services-table tbody tr')
            .find((row) => row.text().includes(unit))!;
    }

    it('renders service states and only restarts after confirmation', async () => {
        const developer = makeDeveloperStub();
        const settings = makeSettingsContext(developer);
        settings.dialogService.confirm.mockRejectedValueOnce('cancel');
        wrapper = mountPage(settings.ctx);
        await settle();
        await clickTab(wrapper!, 'Services');

        const rows = wrapper.findAll('.settings-developer-services-table tbody tr');
        expect(rows).toHaveLength(2);
        expect(rows[0].text()).toContain('icapserver');
        expect(rows[0].text()).toContain('active');
        expect(rows[0].text()).toContain('running');
        expect(rows[0].text()).toContain('2');

        await rowFor('squid').find('button').trigger('click');
        await settle();
        expect(settings.dialogService.confirm).toHaveBeenCalledWith(expect.objectContaining({
            titleKey: 'ADMINCONSOLE.DEVELOPER.SERVICES.RESTART_CONFIRM.TITLE',
            textKey: 'ADMINCONSOLE.DEVELOPER.SERVICES.RESTART_CONFIRM.TEXT',
            okKey: 'ADMINCONSOLE.DEVELOPER.SERVICES.RESTART_CONFIRM.OK',
            cancelKey: 'ADMINCONSOLE.DEVELOPER.SERVICES.RESTART_CONFIRM.CANCEL',
            danger: true
        }));
        expect(settings.dialogService.confirm.mock.calls[0]?.[0]?.textParams).toEqual({ unit: 'squid' });
        expect(developer.restartService).not.toHaveBeenCalled();

        settings.dialogService.confirm.mockResolvedValueOnce(true);
        await rowFor('squid').find('button').trigger('click');
        await settle();
        expect(developer.restartService).toHaveBeenCalledWith('squid');
        expect(developer.getServices.mock.calls.length).toBeGreaterThanOrEqual(2);
        expect(settings.notifications.info).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.SERVICES.RESTARTED', { unit: 'squid' });
    });

    it('polls service status after an icapserver restart and stops when it is running again', async () => {
        vi.useFakeTimers();
        let calls = 0;
        const developer = makeDeveloperStub({
            restartService: vi.fn(async () => {
                throw 'ADMINCONSOLE.DEVELOPER.ERROR.UNKNOWN';
            }),
            getServices: vi.fn(async () => {
                calls += 1;
                if (calls === 1) {
                    return {
                        data: [{ unit: 'icapserver', activeState: 'active', subState: 'running', restarts: 0 }]
                    };
                }
                if (calls === 2) {
                    return {
                        data: [{ unit: 'icapserver', activeState: 'activating', subState: 'start', restarts: 0 }]
                    };
                }
                return {
                    data: [{ unit: 'icapserver', activeState: 'active', subState: 'running', restarts: 1 }]
                };
            })
        });
        const { notifications, dialogService } = await openServicesTab(developer);
        expect(developer.getServices).toHaveBeenCalledTimes(1);

        await rowFor('icapserver').find('button').trigger('click');
        await settle();
        expect(dialogService.confirm).toHaveBeenCalledTimes(1);
        expect(developer.restartService).toHaveBeenCalledWith('icapserver');
        expect(wrapper!.get('.settings-developer-services').text()).toContain('Restarting icapserver...');
        expect(rowFor('icapserver').find('button').attributes('disabled')).toBeDefined();

        await vi.advanceTimersByTimeAsync(1000);
        await settle();
        expect(developer.getServices).toHaveBeenCalledTimes(2);
        expect(wrapper!.get('.settings-developer-services').text()).toContain('Waiting for icapserver');
        expect(notifications.info).not.toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.SERVICES.RESTARTED', { unit: 'icapserver' });

        await vi.advanceTimersByTimeAsync(1000);
        await settle();
        expect(developer.getServices).toHaveBeenCalledTimes(3);
        expect(notifications.info).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.SERVICES.RESTARTED', { unit: 'icapserver' });
        expect(wrapper!.get('.settings-developer-services').text()).not.toContain('Restarting icapserver...');
        expect(rowFor('icapserver').find('button').attributes('disabled')).toBeUndefined();
        expect(rowFor('icapserver').text()).toContain('1');

        await vi.advanceTimersByTimeAsync(5000);
        await settle();
        expect(developer.getServices).toHaveBeenCalledTimes(3);
    });

    it('waits up to the restart budget and succeeds when icapserver returns after more than 20 polls', async () => {
        vi.useFakeTimers();
        let calls = 0;
        const developer = makeDeveloperStub({
            restartService: vi.fn(async () => ({ data: null })),
            getServices: vi.fn(async () => {
                calls += 1;
                if (calls === 1) {
                    return {
                        data: [{ unit: 'icapserver', activeState: 'active', subState: 'running', restarts: 0 }]
                    };
                }
                if (calls < 26) {
                    return {
                        data: [{ unit: 'icapserver', activeState: 'activating', subState: 'start', restarts: 0 }]
                    };
                }
                return {
                    data: [{ unit: 'icapserver', activeState: 'active', subState: 'running', restarts: 1 }]
                };
            })
        });
        const { notifications } = await openServicesTab(developer);

        await rowFor('icapserver').find('button').trigger('click');
        await settle();
        expect(developer.restartService).toHaveBeenCalledWith('icapserver');

        for (let second = 1; second <= 24; second += 1) {
            await vi.advanceTimersByTimeAsync(1000);
            await settle();
        }
        expect(notifications.info).not.toHaveBeenCalledWith(
            'ADMINCONSOLE.DEVELOPER.SERVICES.RESTARTED', { unit: 'icapserver' });
        expect(notifications.error).not.toHaveBeenCalled();

        await vi.advanceTimersByTimeAsync(1000);
        await settle();
        expect(notifications.info).toHaveBeenCalledWith(
            'ADMINCONSOLE.DEVELOPER.SERVICES.RESTARTED', { unit: 'icapserver' });
        expect(notifications.error).not.toHaveBeenCalled();
        expect(rowFor('icapserver').text()).toContain('1');
    });

    it('fails after the restart budget and refreshes the service table', async () => {
        vi.useFakeTimers();
        let calls = 0;
        const developer = makeDeveloperStub({
            restartService: vi.fn(async () => {
                throw 'ADMINCONSOLE.DEVELOPER.ERROR.UNKNOWN';
            }),
            getServices: vi.fn(async () => {
                calls += 1;
                if (calls === 1) {
                    return {
                        data: [{ unit: 'icapserver', activeState: 'active', subState: 'running', restarts: 0 }]
                    };
                }
                return {
                    data: [{ unit: 'icapserver', activeState: 'failed', subState: 'failed', restarts: 1 }]
                };
            })
        });
        const { notifications } = await openServicesTab(developer);

        await rowFor('icapserver').find('button').trigger('click');
        await settle();
        expect(notifications.error).not.toHaveBeenCalled();

        for (let second = 1; second <= 90; second += 1) {
            await vi.advanceTimersByTimeAsync(1000);
            await settle();
        }
        expect(notifications.error).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.SERVICES.RESTART_FAILED');
        expect(developer.getServices.mock.calls.length).toBeGreaterThanOrEqual(92);
        expect(rowFor('icapserver').find('button').attributes('disabled')).toBeUndefined();
        expect(rowFor('icapserver').text()).toContain('failed');
    });

    it('notifies when restarting another service fails', async () => {
        const developer = makeDeveloperStub({
            restartService: vi.fn(async () => {
                throw 'ADMINCONSOLE.DEVELOPER.ERROR.INVALID_REQUEST';
            })
        });
        const { notifications } = await openServicesTab(developer);

        await rowFor('squid').find('button').trigger('click');
        await settle();

        expect(notifications.error).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.ERROR.INVALID_REQUEST');
        expect(wrapper!.get('.settings-developer-services [role="alert"]').text()).toBe('The request is invalid.');
        expect(rowFor('squid').find('button').attributes('disabled')).toBeUndefined();
    });
});

describe('DeveloperPage Certificates tab', () => {
    async function openCertificatesTab(developer?: Record<string, any>) {
        const dev = developer || makeDeveloperStub();
        const settings = makeSettingsContext(dev);
        wrapper = mountPage(settings.ctx);
        await settle();
        await clickTab(wrapper, 'Certificates');
        return { developer: dev, ...settings };
    }

    it('shows CA details and downloads PEM and Firefox certificates via existing endpoints', async () => {
        const { fileDownload, i18n } = await openCertificatesTab();
        const text = textOf(wrapper!);
        expect(text).toContain('CN=eBlocker CA,O=eBlocker');
        expect(text).toContain('AA:BB:CC:DD:EE:FF');
        expect(text).toContain('1a2b3c');
        expect(text).toContain('2026');
        expect(text).toContain('2027');

        const findButton = (label: string) => wrapper!.findAll('button')
            .find((candidate) => candidate.text().trim() === label)!;
        await findButton(i18n.t('ADMINCONSOLE.DEVELOPER.CERTIFICATES.DOWNLOAD_PEM')).trigger('click');
        await settle();
        expect(fileDownload.download).toHaveBeenCalledWith('/api/ssl/caCertificate.crt', 'eblocker-ca.crt');

        await findButton(i18n.t('ADMINCONSOLE.DEVELOPER.CERTIFICATES.DOWNLOAD_FIREFOX')).trigger('click');
        await settle();
        expect(fileDownload.download).toHaveBeenCalledWith('/api/ssl/firefox/caCertificate.crt', 'eblocker-ca-firefox.crt');
    });

    it('regenerates the CA only after confirmation and shows the updated certificate', async () => {
        const { dialogService, notifications, developer } = await openCertificatesTab();
        dialogService.confirm.mockRejectedValueOnce('cancel');
        const findButton = (label: string) => wrapper!.findAll('button')
            .find((candidate) => candidate.text().trim() === label)!;
        await findButton('Regenerate CA certificate').trigger('click');
        await settle();
        expect(dialogService.confirm).toHaveBeenCalledWith(expect.objectContaining({
            titleKey: 'ADMINCONSOLE.DEVELOPER.CERTIFICATES.REGENERATE_CONFIRM.TITLE',
            textKey: 'ADMINCONSOLE.DEVELOPER.CERTIFICATES.REGENERATE_CONFIRM.TEXT',
            okKey: 'ADMINCONSOLE.DEVELOPER.CERTIFICATES.REGENERATE_CONFIRM.OK',
            cancelKey: 'ADMINCONSOLE.DEVELOPER.CERTIFICATES.REGENERATE_CONFIRM.CANCEL',
            danger: true
        }));
        expect(developer.regenerateCa).not.toHaveBeenCalled();

        dialogService.confirm.mockResolvedValueOnce(true);
        await findButton('Regenerate CA certificate').trigger('click');
        await settle();
        expect(developer.regenerateCa).toHaveBeenCalledTimes(1);
        expect(notifications.info).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.CERTIFICATES.REGENERATED');
        expect(textOf(wrapper!)).toContain('updated-serial');
    });

    it('recovers from a dropped regenerate response by refetching the new certificate', async () => {
        vi.useFakeTimers();
        let getCalls = 0;
        const developer = makeDeveloperStub({
            regenerateCa: vi.fn(async () => {
                throw new Error('connection reset');
            }),
            getCertificates: vi.fn(async () => {
                getCalls += 1;
                if (getCalls === 1) {
                    return { data: CERT_INFO };
                }
                return {
                    data: {
                        ...CERT_INFO,
                        sha256Fingerprint: '11:22:33:44:55:66',
                        serial: 'recovered-serial'
                    }
                };
            })
        });
        const { notifications } = await openCertificatesTab(developer);
        const findButton = (label: string) => wrapper!.findAll('button')
            .find((candidate) => candidate.text().trim() === label)!;

        await findButton('Regenerate CA certificate').trigger('click');
        await settle();
        expect(notifications.error).not.toHaveBeenCalled();

        await vi.advanceTimersByTimeAsync(1000);
        await settle();
        expect(developer.getCertificates).toHaveBeenCalledTimes(2);
        expect(notifications.info).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.CERTIFICATES.REGENERATED');
        expect(notifications.error).not.toHaveBeenCalled();
        expect(textOf(wrapper!)).toContain('11:22:33:44:55:66');
        expect(textOf(wrapper!)).toContain('recovered-serial');
        expect(wrapper!.find('.settings-developer-certificates [role="alert"]').exists()).toBe(false);
    });

    it('shows the regenerate error when the certificate fingerprint does not change', async () => {
        vi.useFakeTimers();
        const developer = makeDeveloperStub({
            regenerateCa: vi.fn(async () => {
                throw 'ADMINCONSOLE.DEVELOPER.ERROR.CA_GENERATION_FAILED';
            })
        });
        const { notifications } = await openCertificatesTab(developer);
        const findButton = (label: string) => wrapper!.findAll('button')
            .find((candidate) => candidate.text().trim() === label)!;

        await findButton('Regenerate CA certificate').trigger('click');
        await settle();
        for (let attempt = 1; attempt <= 3; attempt += 1) {
            await vi.advanceTimersByTimeAsync(1000);
            await settle();
        }
        expect(notifications.error).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.ERROR.CA_GENERATION_FAILED');
        expect(notifications.info).not.toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.CERTIFICATES.REGENERATED');
        expect(wrapper!.get('.settings-developer-certificates [role="alert"]').text())
            .toBe('The eBlocker CA could not be generated.');
    });

    it('clears the certificate cache and notifies on success and failure', async () => {
        const first = await openCertificatesTab();
        const findButton = (label: string) => wrapper!.findAll('button')
            .find((candidate) => candidate.text().trim() === label)!;
        await findButton('Clear certificate cache').trigger('click');
        await settle();
        expect(first.developer.clearCertificateCache).toHaveBeenCalledTimes(1);
        expect(first.notifications.info).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.CERTIFICATES.CACHE_CLEARED');

        wrapper!.unmount();
        wrapper = undefined;

        const failingDeveloper = makeDeveloperStub({
            clearCertificateCache: vi.fn(async () => {
                throw 'ADMINCONSOLE.DEVELOPER.ERROR.CACHE_CLEAR_FAILED';
            })
        });
        const second = await openCertificatesTab(failingDeveloper);
        const findSecondButton = (label: string) => wrapper!.findAll('button')
            .find((candidate) => candidate.text().trim() === label)!;
        await findSecondButton('Clear certificate cache').trigger('click');
        await settle();
        expect(second.notifications.error).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.ERROR.CACHE_CLEAR_FAILED');
        expect(wrapper!.get('.settings-developer-certificates [role="alert"]').text())
            .toBe('The certificate cache could not be cleared.');
    });

    it('shows a message and disables downloads when no CA certificate exists', async () => {
        const developer = makeDeveloperStub({
            getCertificates: vi.fn(async () => ({ data: null }))
        });
        const { i18n } = await openCertificatesTab(developer);
        expect(wrapper!.get('.settings-developer-certificates').text())
            .toContain(i18n.t('ADMINCONSOLE.DEVELOPER.CERTIFICATES.NO_CA'));
        const downloadButton = wrapper!.findAll('button')
            .find((candidate) => candidate.text().trim() === i18n.t('ADMINCONSOLE.DEVELOPER.CERTIFICATES.DOWNLOAD_PEM'))!;
        expect(downloadButton.attributes('disabled')).toBeDefined();
    });
});

describe('DeveloperPage Tools tab', () => {
    async function openToolsTab(developer?: Record<string, any>) {
        const dev = developer || makeDeveloperStub();
        const settings = makeSettingsContext(dev);
        wrapper = mountPage(settings.ctx);
        await settle();
        await clickTab(wrapper, 'Tools');
        return { developer: dev, ...settings };
    }

    it('changes archive rotation without purging history and shows the USB warning', async () => {
        const { developer } = await openToolsTab();
        const section = wrapper!.get('.settings-developer-rotation');
        expect(section.get('[role="alert"]').text()).toContain('USB');
        expect(wrapper!.findAll('.history-totals tbody tr')).toHaveLength(9);
        expect(wrapper!.get('.history-totals tbody tr strong').text()).toBe('7');
        expect(section.get('.history-storage').text()).toContain('123 B');
        expect(section.get('.history-storage').text()).toContain('70 MiB');
        expect(section.get('.history-storage').text()).toContain('?');
        expect(section.get('.history-storage').text()).not.toContain('-1 B');
        expect(section.findAll('select')).toHaveLength(7);
        await section.get('select').setValue('6');
        await section.get('.eb-button-primary').trigger('click');
        await settle();
        expect(developer.historySettings).toHaveBeenLastCalledWith({
            firewall: 6, dns: 24, filter: 24, events: 24, https: 24, usage: 24, reserveMiB: 1024
        });
        expect(developer.purgeFirewallHistory).not.toHaveBeenCalled();
        expect(developer.purgeHistory).not.toHaveBeenCalled();
    });

    it('requires a selected device and explicit confirmation before purging history', async () => {
        const { developer, dialogService, notifications } = await openToolsTab();
        const button = wrapper!.get<HTMLButtonElement>('.settings-developer-history button');
        expect(button.element.disabled).toBe(true);
        await wrapper!.get('#developer-firewall-device').setValue('device:001122334455');
        dialogService.confirm.mockRejectedValueOnce(new Error('cancelled'));
        await button.trigger('click');
        await settle();
        expect(developer.purgeFirewallHistory).not.toHaveBeenCalled();
        expect(dialogService.confirm).toHaveBeenCalledWith(expect.objectContaining({
            danger: true, textParams: { device: 'Lab · device:001122334455' }
        }));
        await button.trigger('click');
        await settle();
        expect(developer.purgeFirewallHistory).toHaveBeenCalledWith('device:001122334455');
        expect(developer.purgeFirewallHistory).toHaveBeenCalledTimes(1);
        expect(button.element.disabled).toBe(true);
        expect(notifications.info).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.HISTORY.DELETED');
    });

    it('requires explicit scope and never reuses a stale device selection for a global operation', async () => {
        const { developer, dialogService } = await openToolsTab();
        const button = wrapper!.get<HTMLButtonElement>('.settings-developer-cleanup button');
        expect(button.element.disabled).toBe(true);
        const scope = wrapper!.get('#developer-cleanup-scope');
        await scope.setValue('DEVICE');
        expect(button.element.disabled).toBe(true);
        await wrapper!.get('#developer-statistics-device').setValue('device:001122334455');
        dialogService.confirm.mockRejectedValueOnce(new Error('cancelled'));
        await button.trigger('click');
        await settle();
        expect(developer.purgeHistory).not.toHaveBeenCalled();
        await button.trigger('click');
        await settle();
        expect(developer.purgeHistory).toHaveBeenCalledWith('DEVICE', 'device:001122334455');
        await scope.setValue('TOTALS');
        await button.trigger('click');
        await settle();
        expect(developer.purgeHistory).toHaveBeenLastCalledWith('TOTALS', undefined);
        expect(button.element.disabled).toBe(true);
    });

    it('maps history action failures to localized messages instead of UNKNOWN', async () => {
        const unavailable = new ApiError(409, 'Conflict', 'adminconsole.developer.error.historyUnavailable');
        const protectedError = new ApiError(403, 'Forbidden', 'adminconsole.developer.error.historyProtected');
        const developer = makeDeveloperStub({
            purgeHistory: vi.fn(async () => { throw unavailable; }),
            purgeFirewallHistory: vi.fn(async () => { throw protectedError; })
        });
        const { i18n, notifications, dialogService } = await openToolsTab(developer);

        await wrapper!.get('#developer-cleanup-scope').setValue('TOTALS');
        await wrapper!.get('.settings-developer-cleanup button').trigger('click');
        await settle();
        expect(dialogService.confirm).toHaveBeenCalled();
        expect(developer.purgeHistory).toHaveBeenCalledWith('TOTALS', undefined);
        const unavailableKey = developerErrorKey(unavailable);
        expect(unavailableKey).toBe('ADMINCONSOLE.DEVELOPER.ERROR.HISTORY_UNAVAILABLE');
        expect(notifications.error).toHaveBeenLastCalledWith(unavailableKey);
        expect(i18n.t(unavailableKey)).toBe('The stored history is currently unavailable. Please try again later.');
        expect(i18n.t(unavailableKey)).not.toBe(i18n.t('ADMINCONSOLE.DEVELOPER.ERROR.UNKNOWN'));

        await wrapper!.get('#developer-firewall-device').setValue('device:001122334455');
        await wrapper!.get('.settings-developer-history button').trigger('click');
        await settle();
        expect(developer.purgeFirewallHistory).toHaveBeenCalledWith('device:001122334455');
        const protectedKey = developerErrorKey(protectedError);
        expect(protectedKey).toBe('ADMINCONSOLE.DEVELOPER.ERROR.HISTORY_PROTECTED');
        expect(notifications.error).toHaveBeenLastCalledWith(protectedKey);
        expect(i18n.t(protectedKey))
            .toBe('This history data is protected from direct deletion. Clear selected records in Developer Mode under Tools or use the verified factory reset.');
        expect(i18n.t(protectedKey)).not.toBe(i18n.t('ADMINCONSOLE.DEVELOPER.ERROR.UNKNOWN'));
    });

    it('validates and runs ping and traceroute, rendering their output', async () => {
        const { developer, notifications } = await openToolsTab();

        await wrapper!.get('input[name="pingHost"]').setValue('bad host!');
        await wrapper!.get('form.settings-developer-ping-form').trigger('submit');
        await settle();
        expect(developer.ping).not.toHaveBeenCalled();
        expect(wrapper!.get('.settings-developer-ping-form [role="alert"]').text())
            .toBe('Enter a valid hostname or IP address.');

        await wrapper!.get('input[name="pingHost"]').setValue('192.168.3.1');
        await wrapper!.get('form.settings-developer-ping-form').trigger('submit');
        await settle();
        expect(developer.ping).toHaveBeenCalledWith('192.168.3.1');
        expect(wrapper!.get('.settings-developer-tool-output').text()).toContain('PING 192.168.3.1');

        await wrapper!.get('form.settings-developer-traceroute-form').trigger('submit');
        await settle();
        expect(developer.traceroute).not.toHaveBeenCalled();
        expect(wrapper!.get('.settings-developer-traceroute-form [role="alert"]').text())
            .toBe('Enter a valid hostname or IP address.');

        await wrapper!.get('input[name="tracerouteHost"]').setValue('example.com');
        await wrapper!.get('form.settings-developer-traceroute-form').trigger('submit');
        await settle();
        expect(developer.traceroute).toHaveBeenCalledWith('example.com');
        expect(wrapper!.get('.settings-developer-tool-output').text()).toContain('traceroute to example.com');

        developer.ping.mockRejectedValueOnce('ADMINCONSOLE.DEVELOPER.ERROR.INACTIVE');
        await wrapper!.get('input[name="pingHost"]').setValue('192.168.3.1');
        await wrapper!.get('form.settings-developer-ping-form').trigger('submit');
        await settle();
        expect(wrapper!.get('.settings-developer-ping-form [role="alert"]').text()).toBe('Developer Mode is not active.');
        expect(notifications.error).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.ERROR.INACTIVE');
    });

    it('validates and runs DNS lookups with the selected record type', async () => {
        const { developer } = await openToolsTab();

        const typeOptions = wrapper!.findAll('select[name="dnsType"] option').map((option) => option.attributes('value'));
        expect(typeOptions).toEqual(['A', 'AAAA', 'CNAME', 'MX', 'TXT', 'NS']);
        expect((wrapper!.get('select[name="dnsType"]').element as HTMLSelectElement).value).toBe('A');

        await wrapper!.get('input[name="dnsName"]').setValue('bad name');
        await wrapper!.get('form.settings-developer-dns-form').trigger('submit');
        await settle();
        expect(developer.dnsQuery).not.toHaveBeenCalled();
        expect(wrapper!.get('.settings-developer-dns-form [role="alert"]').text()).toBe('Enter a valid domain name.');

        await wrapper!.get('input[name="dnsName"]').setValue('example.com');
        await wrapper!.get('select[name="dnsType"]').setValue('AAAA');
        await wrapper!.get('form.settings-developer-dns-form').trigger('submit');
        await settle();
        expect(developer.dnsQuery).toHaveBeenCalledWith('example.com', 'AAAA');
        expect(wrapper!.get('.settings-developer-tool-output').text()).toContain('example.com. 60 IN AAAA 192.0.2.1');
    });

    it('renders the system status summary and refreshes it on demand', async () => {
        const { developer } = await openToolsTab();

        expect(developer.getSystemInfo).toHaveBeenCalledTimes(1);
        const text = textOf(wrapper!.find('.settings-developer-system'));
        expect(text).toContain('1d 1h 1m 1s');
        expect(text).toContain('0.42');
        expect(text).toContain('4');
        expect(text).toContain('3.0 GiB / 4.0 GiB');
        expect(text).toContain('4.0 GiB free of 8.0 GiB');
        expect(text).toContain('eth0');
        expect(text).toContain('192.168.3.10');
        expect(text).toContain('192.168.3.1');
        expect(text).toContain('0.0.0.0');

        const refresh = wrapper!.findAll('.settings-developer-system button')
            .find((candidate) => candidate.text().trim() === 'Refresh system status')!;
        await refresh.trigger('click');
        await settle();
        expect(developer.getSystemInfo).toHaveBeenCalledTimes(2);
    });

    it('shows a translated error when the system status cannot be loaded', async () => {
        const developer = makeDeveloperStub({
            getSystemInfo: vi.fn(async () => {
                throw 'ADMINCONSOLE.DEVELOPER.ERROR.INACTIVE';
            })
        });
        const { notifications } = await openToolsTab(developer);
        expect(wrapper!.get('.settings-developer-system [role="alert"]').text()).toBe('Developer Mode is not active.');
        expect(notifications.error).toHaveBeenCalledWith('ADMINCONSOLE.DEVELOPER.ERROR.INACTIVE');
    });
});

describe('DeveloperPage localization', () => {
    it('renders German tab labels and access texts', async () => {
        const developer = makeDeveloperStub();
        const { ctx } = makeSettingsContext(developer, { language: 'de' });
        wrapper = mountPage(ctx);
        await settle();

        expect(wrapper.findAll('[role="tab"]').map((tab) => tab.text().trim()))
            .toEqual(['Zugriff', 'Protokolle & Debug', 'Dienste', 'Zertifikate', 'Werkzeuge', 'WireGuard', 'Statistik']);
        expect(wrapper.get('.settings-developer-access').text()).toContain('Root-Passwort');
        expect(wrapper.get('.settings-developer-access').text()).toContain('SSH-Zugriff');
    });
});
