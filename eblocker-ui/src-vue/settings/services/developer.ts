import { reactive } from 'vue';
import { ApiError, type ApiResponse } from '../../shared/api/http';
import type { AdminApiClient } from './AdminApi';
import type { Logger } from '../logger';
import { extractFilename } from './FileDownloadService';

export const DEVELOPER_STATUS_PATH = '/api/adminconsole/developer/status';
export const DEVELOPER_ACTIVATE_PATH = '/api/adminconsole/developer/activate';
export const DEVELOPER_DEACTIVATE_PATH = '/api/adminconsole/developer/deactivate';
export const DEVELOPER_ROOT_PASSWORD_PATH = '/api/adminconsole/developer/root-password';
export const DEVELOPER_SSH_PATH = '/api/adminconsole/developer/ssh';
export const DEVELOPER_SSH_KEYS_PATH = '/api/adminconsole/developer/ssh-keys';
export const DEVELOPER_LOGS_PATH = '/api/adminconsole/developer/logs';
export const DEVELOPER_DEBUG_LOGGING_PATH = '/api/adminconsole/developer/debug-logging';
export const DEVELOPER_SERVICES_PATH = '/api/adminconsole/developer/services';
export const DEVELOPER_CERTIFICATES_PATH = '/api/adminconsole/developer/certificates';
export const DEVELOPER_CERTIFICATES_CA_PATH = '/api/adminconsole/developer/certificates/ca';
export const DEVELOPER_CERTIFICATES_CACHE_PATH = '/api/adminconsole/developer/certificates/cache/clear';
export const DEVELOPER_TOOLS_PING_PATH = '/api/adminconsole/developer/tools/ping';
export const DEVELOPER_TOOLS_TRACEROUTE_PATH = '/api/adminconsole/developer/tools/traceroute';
export const DEVELOPER_TOOLS_DNS_PATH = '/api/adminconsole/developer/tools/dns';
export const DEVELOPER_SYSTEM_PATH = '/api/adminconsole/developer/system';
export const DEVELOPER_CONSOLE_TICKET_PATH = '/api/adminconsole/developer/console/ticket';
export const DEVELOPER_CONSOLE_WS_PATH = '/api/adminconsole/developer/console';
export const DEVELOPER_CONSOLE_WIDTH = 100;
export const DEVELOPER_CONSOLE_HEIGHT = 30;

export const DEVELOPER_WIREGUARD_BASE_PATH = '/api/adminconsole/developer/wireguard';
export const DEVELOPER_WIREGUARD_STATUS_PATH = DEVELOPER_WIREGUARD_BASE_PATH + '/status';
export const DEVELOPER_WIREGUARD_MODE_PATH = DEVELOPER_WIREGUARD_BASE_PATH + '/mode';
export const DEVELOPER_WIREGUARD_PREFLIGHT_PATH = DEVELOPER_WIREGUARD_BASE_PATH + '/preflight';
export const DEVELOPER_WIREGUARD_ENDPOINT_PATH = DEVELOPER_WIREGUARD_BASE_PATH + '/endpoint';
export const DEVELOPER_WIREGUARD_PEERS_PATH = DEVELOPER_WIREGUARD_BASE_PATH + '/peers';
export const DEVELOPER_WIREGUARD_AUTHORIZATION_PATH = DEVELOPER_WIREGUARD_BASE_PATH + '/authorization';
export const DEVELOPER_WIREGUARD_AUTHORIZATION_DEVICES_PATH = DEVELOPER_WIREGUARD_AUTHORIZATION_PATH + '/devices';
export const DEVELOPER_WIREGUARD_AUTHORIZATION_USERS_PATH = DEVELOPER_WIREGUARD_AUTHORIZATION_PATH + '/users';
export const DEVELOPER_WIREGUARD_RESET_PATH = DEVELOPER_WIREGUARD_BASE_PATH + '/reset';

export const DEVELOPER_WIREGUARD_PROVIDER_BASE_PATH = DEVELOPER_WIREGUARD_BASE_PATH + '/provider';
export const DEVELOPER_WIREGUARD_PROVIDER_STATUS_PATH = DEVELOPER_WIREGUARD_PROVIDER_BASE_PATH + '/status';
export const DEVELOPER_WIREGUARD_PROVIDER_PROFILES_PATH = DEVELOPER_WIREGUARD_PROVIDER_BASE_PATH + '/profiles';
export const DEVELOPER_WIREGUARD_PROVIDER_IMPORT_PATH = DEVELOPER_WIREGUARD_PROVIDER_PROFILES_PATH + '/import';
export const DEVELOPER_WIREGUARD_PROVIDER_PREFLIGHT_PATH = DEVELOPER_WIREGUARD_PROVIDER_BASE_PATH + '/preflight';
export const DEVELOPER_WIREGUARD_PROVIDER_RESET_PATH = DEVELOPER_WIREGUARD_PROVIDER_BASE_PATH + '/reset';

export const SSL_CA_DOWNLOAD_PATH = '/api/ssl/caCertificate.crt';
export const SSL_CA_FIREFOX_DOWNLOAD_PATH = '/api/ssl/firefox/caCertificate.crt';

export const DEVELOPER_LOG_SOURCES = [
    'system',
    'squid',
    'coredns',
    'unbound',
    'icapserver',
    'tls-forwarder',
    'quic-proxy',
    'certvalidator',
    'journal'
] as const;

export type DeveloperLogSource = typeof DEVELOPER_LOG_SOURCES[number];

export const DEVELOPER_LOG_LINE_OPTIONS = [50, 100, 200, 500] as const;

export const DEVELOPER_DEBUG_SERVICES = [
    'icapserver',
    'squid',
    'unbound',
    'tlsForwarder',
    'quicProxy'
] as const;

export type DeveloperDebugService = typeof DEVELOPER_DEBUG_SERVICES[number];
export type DeveloperDebugFlags = Record<DeveloperDebugService, boolean>;
export type DeveloperDebugUpdate = Partial<DeveloperDebugFlags>;

export const DEVELOPER_SSH_KEY_TYPES = [
    'ssh-ed25519',
    'ssh-rsa',
    'ecdsa-sha2-nistp256',
    'ecdsa-sha2-nistp384',
    'ecdsa-sha2-nistp521'
] as const;

export const DEVELOPER_ERROR_PREFIX = 'ADMINCONSOLE.DEVELOPER.ERROR.';

export interface DeveloperStatus {
    active: boolean;
    activatedAt?: number | null;
    deviceId?: string;
    serverUrl?: string;
    sshEnabled?: boolean;
    sshRunning?: boolean;
    rootPasswordSet?: boolean;
    sshKeyCount?: number;
}

export interface DeveloperSshState {
    enabled: boolean;
}

export interface DeveloperSshKey {
    type: string;
    comment: string;
    fingerprint: string;
    key: string;
}

export interface DeveloperLogsResponse {
    source: string;
    lines: number;
    text: string;
}

export interface DeveloperServiceStatus {
    unit: string;
    activeState: string;
    subState: string;
    restarts: number;
}

export interface DeveloperCertificateInfo {
    subject: string;
    sha256Fingerprint: string;
    serial: string;
    notBefore: number;
    notAfter: number;
    pemAvailable: boolean;
}

export interface DeveloperSystemInterface {
    name: string;
    displayName?: string;
    up: boolean;
    loopback: boolean;
    addresses: string[];
}

export interface DeveloperSystemRoute {
    interfaceName: string;
    destination: string;
    gateway: string;
    mask: string;
    flags: number;
    metric: number;
}

export interface DeveloperSystemInfo {
    uptimeSeconds: number;
    loadAverage: number;
    processors: number;
    memoryTotalBytes: number;
    memoryAvailableBytes: number;
    memoryFreeBytes: number;
    diskPath: string;
    diskTotalBytes: number;
    diskUsableBytes: number;
    interfaces: DeveloperSystemInterface[];
    routes: DeveloperSystemRoute[];
}

export interface DeveloperConsoleTicket {
    ticket: string;
    expiresInSeconds: number;
}

export type WireGuardMode = 'AUS' | 'LITE' | 'FULL';
export type WireGuardTunnelMode = 'FULL_TUNNEL' | 'LAN_ONLY' | 'CUSTOM';
export type WireGuardEndpointType = 'FIXED_IP' | 'DYN_DNS' | 'EBLOCKER_DYN_DNS';
export type WireGuardPreflightCheckStatus = 'PASS' | 'WARN' | 'FAIL';

export const WIREGUARD_TUNNEL_MODES: WireGuardTunnelMode[] = ['FULL_TUNNEL', 'LAN_ONLY', 'CUSTOM'];
export const WIREGUARD_CUSTOM_ROUTE_MAX_ENTRIES = 64;
export const WIREGUARD_CUSTOM_ROUTE_MAX_CHARS = 4096;

export interface WireGuardPeerTelemetry {
    publicKey?: string;
    latestHandshakeEpochSeconds?: number;
    rxBytes?: number;
    txBytes?: number;
}

export interface WireGuardStatus {
    iface?: string;
    service?: string;
    wg?: string;
    peers?: number;
    error?: string | null;
    moduleAvailable?: boolean;
    toolsAvailable?: boolean;
    peerTelemetry?: WireGuardPeerTelemetry[];
}

export interface WireGuardIpv6Status {
    available?: boolean;
    featureEnabled?: boolean;
    globalAddressPresent?: boolean;
    forwardingEnabled?: boolean;
    natAvailable?: boolean;
    prefix?: string | null;
    dnsPushed?: boolean;
    routingApi?: boolean;
    leakWarning?: boolean;
}

export interface WireGuardCapabilities {
    routingApi?: boolean;
    ipv6Tunnel?: boolean;
    dnsPush?: boolean;
    phase?: number;
}

export interface WireGuardServerStatus {
    enabled?: boolean;
    mode?: string;
    runtime?: WireGuardStatus | null;
    serverPublicKey?: string | null;
    peerCount?: number;
    authorizedPeerCount?: number;
    deniedPeerCount?: number;
    lastError?: string | null;
    ipv6?: WireGuardIpv6Status;
    capabilities?: WireGuardCapabilities;
    mtu?: number;
    dnsPushed?: boolean;
    dnsServers?: string[];
}

export interface WireGuardPreflightCheck {
    id: string;
    status: string;
    messageKey?: string;
    value?: string;
}

export interface WireGuardPreflightReport {
    targetMode?: string;
    currentMode?: string;
    passed?: boolean;
    blocked?: boolean;
    requiresConfirmation?: boolean;
    warnings?: number;
    error?: string | null;
    checks?: WireGuardPreflightCheck[];
}

export interface WireGuardEndpointConfig {
    type?: WireGuardEndpointType | string | null;
    host?: string | null;
}

export interface WireGuardPeer {
    id: number;
    name?: string;
    publicKey?: string;
    allowedIp?: string;
    allowedIp6?: string | null;
    deviceId?: string | null;
    allowLanAccess?: boolean;
    tunnelMode?: string;
    customAllowedIps?: string[];
    resolvedAllowedIps?: string[];
    authorized?: boolean;
    authorizationReason?: string | null;
    assignedUserId?: number | null;
}

export const WIREGUARD_AUTHORIZATION_REASONS = [
    'UNBOUND',
    'ALLOWED',
    'ALLOWED_NO_ASSIGNED_USER',
    'GLOBAL_DISABLED',
    'DEVICE_DISABLED',
    'DEVICE_NOT_FOUND',
    'USER_NOT_FOUND',
    'USER_INCONSISTENT',
    'USER_DISABLED'
] as const;

export interface WireGuardDeviceAuthorization {
    deviceId: string;
    globalEnabled: boolean;
    deviceEnabled: boolean;
    deviceWireGuardEnabled: boolean;
    assignedUserId: number | null;
    userPermissionRequired: boolean;
    userEnabled: boolean | null;
    allowed: boolean;
    reason: string;
}

export interface WireGuardAuthorizationOverview {
    globalEnabled: boolean;
    devices: WireGuardDeviceAuthorization[];
}

export interface WireGuardAuthorizationCheckValue {
    allowed: number;
    unbound: number;
    denied: number;
}

export interface WireGuardPeerRoutingRequest {
    tunnelMode: WireGuardTunnelMode;
    customAllowedIps: string[];
}

export interface WireGuardClientConfiguration {
    peerId?: number;
    configuration: string;
}

export type WireGuardProviderState =
    | 'DISABLED'
    | 'STARTING'
    | 'CONNECTED'
    | 'DEGRADED'
    | 'SWITCHING'
    | 'ERROR'
    | 'STOPPING';

export type WireGuardProviderRoutingMode = 'FULL_TUNNEL' | 'LAN_ONLY' | 'CUSTOM';
export type WireGuardProviderDnsMode = 'PROFILE' | 'DEFAULT';

export const WIREGUARD_PROVIDER_STATES: WireGuardProviderState[] = [
    'DISABLED', 'STARTING', 'CONNECTED', 'DEGRADED', 'SWITCHING', 'ERROR', 'STOPPING'
];
export const WIREGUARD_PROVIDER_ROUTING_MODES: WireGuardProviderRoutingMode[] = ['FULL_TUNNEL', 'LAN_ONLY', 'CUSTOM'];
export const WIREGUARD_PROVIDER_DNS_MODES: WireGuardProviderDnsMode[] = ['PROFILE', 'DEFAULT'];

export const WIREGUARD_PROVIDER_SECRET_MASK = '************';
export const WIREGUARD_PROVIDER_MAX_BODY_BYTES = 64 * 1024;
export const WIREGUARD_PROVIDER_MAX_NAME_LENGTH = 64;
export const WIREGUARD_PROVIDER_MAX_DESCRIPTION_LENGTH = 256;
export const WIREGUARD_PROVIDER_MAX_ADDRESSES = 8;
export const WIREGUARD_PROVIDER_MAX_DNS_SERVERS = 4;
export const WIREGUARD_PROVIDER_MAX_PEERS = 8;
export const WIREGUARD_PROVIDER_MIN_MTU = 1280;
export const WIREGUARD_PROVIDER_MAX_MTU = 1500;
export const WIREGUARD_PROVIDER_DEFAULT_MTU_IPV4 = 1420;
export const WIREGUARD_PROVIDER_DEFAULT_MTU_IPV6 = 1280;
export const WIREGUARD_PROVIDER_LAN_ONLY_IPV4 = ['10.0.0.0/8', '172.16.0.0/12', '192.168.0.0/16', '169.254.0.0/16'];
export const WIREGUARD_PROVIDER_LAN_ONLY_IPV6 = ['fc00::/7', 'fe80::/10'];
export const WIREGUARD_PROVIDER_KEY_PATTERN = /^[A-Za-z0-9+/]{43}=$/;

export const WIREGUARD_PROVIDER_CHECK_IDS = [
    'developer_mode', 'server_mode_exclusion', 'profile_validation', 'endpoint_resolution',
    'wireguard_helper', 'wireguard_module', 'wireguard_tools', 'ipv4_runtime', 'mtu',
    'dns_mode', 'dns_runtime', 'dns_leak_risk', 'device_conflicts', 'ipv6_feature',
    'ipv6_forwarding', 'ipv6_nat66', 'ipv6_dns', 'ipv6_readiness', 'openvpn_mobile',
    'fwmark_available', 'stale_wg1'
];

export interface WireGuardProviderCapabilities {
    phase?: string;
    ipv4Tunnel?: boolean;
    ipv6Tunnel?: boolean;
    dnsResolver?: boolean;
    dnsLeakValidation?: boolean;
    killSwitchPolicy?: boolean;
    degradedRetry?: boolean;
    profileSwitching?: boolean;
    deviceAssignment?: boolean;
    clientConfigExport?: boolean;
    deferred?: string[];
}

export interface WireGuardProviderHelperStatus {
    iface?: string;
    wg?: string;
    peers?: number;
    error?: string | null;
    moduleAvailable?: boolean;
    toolsAvailable?: boolean;
    peerTelemetry?: Array<{
        publicKey?: string;
        latestHandshakeEpochSeconds?: number;
        rxBytes?: number;
        txBytes?: number;
    }>;
}

export interface WireGuardProviderStatus {
    state: string;
    enabled?: boolean;
    activeProfileId?: number | null;
    activeProfileName?: string | null;
    interfaceName?: string | null;
    route?: number | null;
    addresses: string[];
    endpointHost?: string | null;
    endpointResolvedIp?: string | null;
    endpointPort?: number | null;
    latestHandshakeEpochSeconds?: number | null;
    latestHandshakeAgeSeconds?: number | null;
    rxBytes?: number;
    txBytes?: number;
    guardActive?: boolean;
    killSwitchActive?: boolean;
    killSwitchConfigured?: boolean;
    ipv6Blocked?: boolean;
    assignedDeviceIds: string[];
    dnsMode?: string | null;
    dnsResolverAttached?: boolean;
    lastError?: string | null;
    serverMode?: string | null;
    retryAttempt?: number;
    retryInSeconds?: number | null;
    helper?: WireGuardProviderHelperStatus | null;
    capabilities?: WireGuardProviderCapabilities;
}

export interface WireGuardProviderPeerView {
    publicKey?: string;
    hasPresharedKey?: boolean;
    endpoint?: string;
    port?: number;
    persistentKeepalive?: number;
}

export interface WireGuardProviderPeerInput {
    publicKey: string;
    presharedKey?: string;
    clearPresharedKey?: boolean;
    endpoint: string;
    port: number;
    persistentKeepalive: number;
}

export interface WireGuardProviderProfile {
    id: number;
    name?: string;
    description?: string;
    enabled?: boolean;
    hasPrivateKey?: boolean;
    hasPresharedKey?: boolean;
    publicKey?: string | null;
    addresses: string[];
    dnsServers: string[];
    dnsMode?: string | null;
    mtu?: number | null;
    effectiveMtu?: number | null;
    routingMode?: string | null;
    customAllowedIps: string[];
    effectiveAllowedIps: string[];
    killSwitch?: boolean;
    acceptDnsLeak?: boolean;
    deviceIds: string[];
    peers: WireGuardProviderPeerView[];
}

export interface WireGuardProviderProfileInput {
    name: string;
    description: string;
    privateKey?: string;
    addresses: string[];
    dnsServers: string[];
    dnsMode?: WireGuardProviderDnsMode;
    mtu?: number | null;
    routingMode: WireGuardProviderRoutingMode;
    customAllowedIps: string[];
    killSwitch: boolean;
    acceptDnsLeak: boolean;
    deviceIds: string[];
    peers: WireGuardProviderPeerInput[];
    clearPresharedKey?: boolean;
    force?: boolean;
}

export interface WireGuardProviderFieldError {
    field?: string | null;
    line?: number | null;
    code?: string | null;
    message?: string | null;
}

export interface WireGuardProviderImportWarning {
    code?: string | null;
    line?: number | null;
    field?: string | null;
    message?: string | null;
}

export interface WireGuardProviderImportResult {
    valid: boolean;
    committed: boolean;
    errors: WireGuardProviderFieldError[];
    warnings: WireGuardProviderImportWarning[];
    preview?: WireGuardProviderProfile | null;
    profile?: WireGuardProviderProfile | null;
}

export interface WireGuardProviderDeviceConflict {
    deviceId?: string;
    deviceName?: string;
    reason?: string;
}

export interface WireGuardProviderPreflightReport {
    profileId?: number | null;
    passed?: boolean;
    blocked?: boolean;
    requiresConfirmation?: boolean;
    warnings?: number;
    error?: string | null;
    checks: WireGuardPreflightCheck[];
}

export interface WireGuardProviderKeypairResponse {
    profileId: number;
    publicKey: string;
}

export interface WireGuardProviderRoutingView {
    profileId: number;
    routingMode?: string | null;
    customAllowedIps: string[];
    effectiveAllowedIps: string[];
    effectiveMtu?: number | null;
}

export interface WireGuardProviderClientConfigView {
    profileId: number;
    configuration: string;
}

export interface WireGuardProviderErrorInfo {
    key: string;
    params: Record<string, unknown>;
    status?: number;
    errorCode?: string;
    reason?: string;
    reasonDetail?: { key: string; params?: Record<string, unknown>; checkKey?: string };
    errors: WireGuardProviderFieldError[];
    conflicts: WireGuardProviderDeviceConflict[];
    preflight?: WireGuardProviderPreflightReport;
    profileId?: number;
}

export interface DeveloperState {
    active: boolean;
    activatedAt: number | null;
    statusLoaded: boolean;
    error: string | undefined;
    readonly developerModeActive: boolean;
    readonly statusError: string | undefined;
    deviceId: string | null;
    serverUrl: string | null;
    sshEnabled: boolean;
    sshRunning: boolean;
    rootPasswordSet: boolean;
    sshKeyCount: number;
}

const ERROR_SUFFIX_BY_CODE: Record<string, string> = {
    invalidkey: 'INVALID_KEY',
    ratelimited: 'RATE_LIMITED',
    serverunreachable: 'SERVER_UNREACHABLE',
    servererror: 'SERVER_ERROR',
    invalidresponse: 'INVALID_RESPONSE',
    invalidtoken: 'INVALID_TOKEN',
    inactive: 'INACTIVE',
    invalidrequest: 'INVALID_REQUEST',
    invalidpassword: 'INVALID_PASSWORD',
    invalidsshkey: 'INVALID_SSH_KEY',
    passwordtooshort: 'PASSWORD_TOO_SHORT',
    credentialsrequired: 'CREDENTIALS_REQUIRED',
    adminpasswordrequired: 'ADMIN_PASSWORD_REQUIRED',
    cagenerationfailed: 'CA_GENERATION_FAILED',
    cacheclearfailed: 'CACHE_CLEAR_FAILED',
    historyunavailable: 'HISTORY_UNAVAILABLE',
    historyprotected: 'HISTORY_PROTECTED',
    wireguardinvalidmode: 'WIREGUARD_INVALID_MODE',
    wireguardinvalidendpoint: 'WIREGUARD_INVALID_ENDPOINT',
    wireguardinvalidpeername: 'WIREGUARD_INVALID_PEER_NAME',
    wireguardinvaliddevice: 'WIREGUARD_INVALID_DEVICE',
    wireguarddevicenotfound: 'WIREGUARD_DEVICE_NOT_FOUND',
    wireguardinvalidauthorization: 'WIREGUARD_INVALID_AUTHORIZATION',
    wireguardusernotfound: 'WIREGUARD_USER_NOT_FOUND',
    wireguardusersystemnotallowed: 'WIREGUARD_USER_SYSTEM_NOT_ALLOWED',
    wireguardauthorizationfailed: 'WIREGUARD_AUTHORIZATION_FAILED',
    wireguardpeercreatefailed: 'WIREGUARD_PEER_CREATE_FAILED',
    wireguardpeerdeletefailed: 'WIREGUARD_PEER_DELETE_FAILED',
    wireguardpeerupdatefailed: 'WIREGUARD_PEER_UPDATE_FAILED',
    wireguardpeernotfound: 'WIREGUARD_PEER_NOT_FOUND',
    wireguardroutingunavailable: 'WIREGUARD_ROUTING_UNAVAILABLE',
    wireguardclientconfigunavailable: 'WIREGUARD_CLIENT_CONFIG_UNAVAILABLE',
    wireguardenablefailed: 'WIREGUARD_ENABLE_FAILED',
    wireguarddisablefailed: 'WIREGUARD_DISABLE_FAILED',
    wireguardmodeinactive: 'WIREGUARD_MODE_INACTIVE',
    wireguardendpointsavefailed: 'WIREGUARD_ENDPOINT_SAVE_FAILED',
    wireguardinvalidtunnelmode: 'WIREGUARD_INVALID_TUNNEL_MODE',
    wireguardinvalidcustomroutes: 'WIREGUARD_INVALID_CUSTOM_ROUTES',
    wireguardmodeswitchfailed: 'WIREGUARD_MODE_SWITCH_FAILED',
    wireguardipv6prerequisitesmissing: 'WIREGUARD_IPV6_PREREQUISITES_MISSING',
    wireguardproviderinvalidprofile: 'WIREGUARD_PROVIDER_INVALID_PROFILE',
    wireguardprovidernotfound: 'WIREGUARD_PROVIDER_NOT_FOUND',
    wireguardproviderserveractive: 'WIREGUARD_PROVIDER_SERVER_ACTIVE',
    wireguardproviderprofileinvalid: 'WIREGUARD_PROVIDER_PROFILE_INVALID',
    wireguardproviderhandshakefailed: 'WIREGUARD_PROVIDER_HANDSHAKE_FAILED',
    wireguardproviderenablefailed: 'WIREGUARD_PROVIDER_ENABLE_FAILED',
    wireguardproviderdisablefailed: 'WIREGUARD_PROVIDER_DISABLE_FAILED',
    wireguardproviderkeypairfailed: 'WIREGUARD_PROVIDER_KEYPAIR_FAILED',
    wireguardproviderdeviceconflict: 'WIREGUARD_PROVIDER_DEVICE_CONFLICT',
    wireguardproviderprofileactive: 'WIREGUARD_PROVIDER_PROFILE_ACTIVE',
    wireguardproviderconfirmationrequired: 'WIREGUARD_PROVIDER_CONFIRMATION_REQUIRED',
    wireguardproviderdeviceinvalid: 'WIREGUARD_PROVIDER_DEVICE_INVALID',
    wireguardproviderinvalidrequest: 'WIREGUARD_PROVIDER_INVALID_REQUEST',
    wireguardproviderimportfailed: 'WIREGUARD_PROVIDER_IMPORT_FAILED',
    wireguardprovidersavefailed: 'WIREGUARD_PROVIDER_SAVE_FAILED',
    wireguardproviderclientconfigunavailable: 'WIREGUARD_PROVIDER_CLIENT_CONFIG_UNAVAILABLE'
};

function normalizeErrorCode(value: string): string {
    let code = value.trim();
    const errorSegment = code.lastIndexOf('.error.');
    if (errorSegment !== -1) {
        code = code.slice(errorSegment + '.error.'.length);
    } else if (code.indexOf('.') !== -1) {
        code = code.slice(code.lastIndexOf('.') + 1);
    }
    return code.replace(/[_\-\s]/g, '').toLowerCase();
}

function errorKeyForCode(value: string): string | undefined {
    const suffix = ERROR_SUFFIX_BY_CODE[normalizeErrorCode(value)];
    return suffix ? DEVELOPER_ERROR_PREFIX + suffix : undefined;
}

/*
 * Maps backend error message keys (for example
 * 'adminconsole.developer.error.invalidKey') and license-server error codes to
 * the translated ADMINCONSOLE.DEVELOPER.ERROR.* keys used by the UI.
 */
export function developerErrorKey(error: unknown): string {
    let raw: unknown = error;
    if (error instanceof ApiError) {
        raw = error.data;
    } else if (error && typeof error === 'object' && 'data' in error) {
        const data = (error as { data?: unknown }).data;
        if (data !== undefined) {
            raw = data;
        }
    }
    if (raw && typeof raw === 'object') {
        const record = raw as Record<string, unknown>;
        raw = record.error !== undefined
            ? record.error
            : record.message !== undefined
                ? record.message
                : record.code;
    }
    if (typeof raw === 'string') {
        const trimmed = raw.trim();
        if (trimmed.indexOf(DEVELOPER_ERROR_PREFIX) === 0) {
            const known = errorKeyForCode(trimmed);
            return known || trimmed;
        }
        const mapped = errorKeyForCode(trimmed);
        if (mapped) {
            return mapped;
        }
    }
    return DEVELOPER_ERROR_PREFIX + 'UNKNOWN';
}

const SSH_KEY_LINE_PATTERN = /^(ssh-ed25519|ssh-rsa|ecdsa-sha2-nistp256|ecdsa-sha2-nistp384|ecdsa-sha2-nistp521)\s+[A-Za-z0-9+/]+=*\s*(.*)$/;
const DNS_LABEL_PATTERN = /^[A-Za-z0-9_](?:[A-Za-z0-9_-]{0,61}[A-Za-z0-9_])?$/;

export function isValidSshKeyLine(line: string): boolean {
    if (typeof line !== 'string') {
        return false;
    }
    if (line.indexOf('\n') !== -1 || line.indexOf('\r') !== -1) {
        return false;
    }
    const trimmed = line.trim();
    if (trimmed.length === 0 || trimmed.length > 4096) {
        return false;
    }
    return SSH_KEY_LINE_PATTERN.test(trimmed);
}

export function isValidDeveloperHost(host: string): boolean {
    return typeof host === 'string'
        && host.length > 0
        && host[0] !== '-'
        && /^[A-Za-z0-9.-]{1,253}$/.test(host);
}

export function isValidDnsQueryName(name: string): boolean {
    if (typeof name !== 'string') {
        return false;
    }
    const normalized = name.endsWith('.') ? name.slice(0, -1) : name;
    if (normalized.length === 0 || normalized.length > 253) {
        return false;
    }
    return normalized.split('.').every((label) =>
        label.length > 0 && label.length <= 63 && DNS_LABEL_PATTERN.test(label));
}

export function toDeveloperDebugFlags(value: unknown): DeveloperDebugFlags {
    const record = value && typeof value === 'object' ? value as Record<string, unknown> : {};
    const flags = {} as DeveloperDebugFlags;
    DEVELOPER_DEBUG_SERVICES.forEach((service) => {
        flags[service] = record[service] === true;
    });
    return flags;
}

export function formatDeveloperUptime(seconds: number): string {
    if (!Number.isFinite(seconds) || seconds <= 0) {
        return '0s';
    }
    let remaining = Math.floor(seconds);
    const days = Math.floor(remaining / 86400);
    remaining -= days * 86400;
    const hours = Math.floor(remaining / 3600);
    remaining -= hours * 3600;
    const minutes = Math.floor(remaining / 60);
    remaining -= minutes * 60;
    const parts: string[] = [];
    if (days > 0) {
        parts.push(days + 'd');
    }
    if (hours > 0) {
        parts.push(hours + 'h');
    }
    if (minutes > 0) {
        parts.push(minutes + 'm');
    }
    if (remaining > 0 || parts.length === 0) {
        parts.push(remaining + 's');
    }
    return parts.join(' ');
}

export function formatDeveloperBytes(bytes: number): string {
    if (!Number.isFinite(bytes) || bytes <= 0) {
        return '0 B';
    }
    if (bytes < 1024) {
        return Math.round(bytes) + ' B';
    }
    const units = ['KiB', 'MiB', 'GiB', 'TiB'];
    let value = bytes;
    let unitIndex = -1;
    while (value >= 1024 && unitIndex < units.length - 1) {
        value /= 1024;
        unitIndex += 1;
    }
    return value.toFixed(1) + ' ' + units[unitIndex];
}

/*
 * Builds the WebSocket URL for the developer console on the same origin.
 * The ticket is only ever placed in the URL query, never in logs.
 */
export function buildDeveloperConsoleWebSocketUrl(
    ticket: string,
    locationLike: { protocol: string; host: string } = window.location
): string {
    const protocol = locationLike.protocol === 'https:' ? 'wss' : 'ws';
    return protocol + '://' + locationLike.host + DEVELOPER_CONSOLE_WS_PATH
        + '?ticket=' + encodeURIComponent(ticket);
}

const WIREGUARD_CONFLICT_CODES = [
    'openvpn_server_active',
    'mode_full_not_supported',
    'warnings_require_confirmation',
    'preflight_failed',
    'endpoint_invalid',
    'wireguard_provider_active'
];

export function normalizeWireGuardMode(value: unknown): WireGuardMode {
    if (typeof value === 'string') {
        const normalized = value.trim().toUpperCase();
        if (normalized === 'LITE' || normalized === 'FULL') {
            return normalized;
        }
    }
    return 'AUS';
}

export function parseWireGuardTunnelMode(value: unknown): WireGuardTunnelMode | null {
    if (typeof value !== 'string') {
        return null;
    }
    const normalized = value.trim().toUpperCase();
    if (normalized === 'FULL_TUNNEL' || normalized === 'LAN_ONLY' || normalized === 'CUSTOM') {
        return normalized;
    }
    return null;
}

/*
 * Mirrors the backend migration rule: missing or legacy-invalid tunnel
 * modes are read as FULL_TUNNEL.
 */
export function normalizeWireGuardTunnelMode(value: unknown): WireGuardTunnelMode {
    return parseWireGuardTunnelMode(value) || 'FULL_TUNNEL';
}

const IPV4_OCTET_PATTERN = /^(0|[1-9][0-9]{0,2})$/;
const IPV4_PREFIX_PATTERN = /^(0|[1-9][0-9]?)$/;
const IPV6_PREFIX_PATTERN = /^(0|[1-9][0-9]{0,2})$/;

function parseIpv4Address(value: string): number | null {
    const parts = value.split('.');
    if (parts.length !== 4) {
        return null;
    }
    let result = 0;
    for (const part of parts) {
        if (!IPV4_OCTET_PATTERN.test(part)) {
            return null;
        }
        const octet = Number(part);
        if (octet > 255) {
            return null;
        }
        result = ((result << 8) | octet) >>> 0;
    }
    return result;
}

function formatIpv4Address(value: number): string {
    return [
        (value >>> 24) & 0xff,
        (value >>> 16) & 0xff,
        (value >>> 8) & 0xff,
        value & 0xff
    ].join('.');
}

function canonicalizeIpv4Cidr(value: string): string | null {
    for (const char of value) {
        if (/\s/.test(char) || /[\u0000-\u001f\u007f-\u009f]/.test(char)) {
            return null;
        }
    }
    const slash = value.indexOf('/');
    if (slash <= 0 || slash !== value.lastIndexOf('/') || slash === value.length - 1) {
        return null;
    }
    const addressPart = value.slice(0, slash);
    const prefixPart = value.slice(slash + 1);
    if (!IPV4_PREFIX_PATTERN.test(prefixPart)) {
        return null;
    }
    const prefix = Number(prefixPart);
    if (prefix < 0 || prefix > 32) {
        return null;
    }
    const address = parseIpv4Address(addressPart);
    if (address === null) {
        return null;
    }
    const mask = prefix === 0 ? 0 : (0xffffffff << (32 - prefix)) >>> 0;
    return formatIpv4Address((address & mask) >>> 0) + '/' + prefix;
}

function parseIpv6Address(value: string): number[] | null {
    if (value.indexOf(':') < 0 || value.indexOf('%') >= 0 || value.indexOf('[') >= 0 || value.indexOf(']') >= 0) {
        return null;
    }
    const compressed = value.indexOf('::');
    if (compressed !== -1 && compressed !== value.lastIndexOf('::')) {
        return null;
    }
    let head = value;
    let tail = '';
    if (compressed !== -1) {
        head = value.slice(0, compressed);
        tail = value.slice(compressed + 2);
    }
    const parseGroups = (part: string): number[] | null => {
        if (part.length === 0) {
            return [];
        }
        const tokens = part.split(':');
        const groups: number[] = [];
        for (let index = 0; index < tokens.length; index++) {
            const token = tokens[index];
            if (index === tokens.length - 1 && token.indexOf('.') >= 0) {
                const ipv4 = parseIpv4Address(token);
                if (ipv4 === null) {
                    return null;
                }
                groups.push((ipv4 >>> 16) & 0xffff, ipv4 & 0xffff);
                continue;
            }
            if (!/^[0-9a-fA-F]{1,4}$/.test(token)) {
                return null;
            }
            groups.push(parseInt(token, 16));
        }
        return groups;
    };
    const headGroups = parseGroups(head);
    const tailGroups = parseGroups(tail);
    if (headGroups === null || tailGroups === null) {
        return null;
    }
    if (compressed === -1) {
        return headGroups.length === 8 ? headGroups : null;
    }
    const total = headGroups.length + tailGroups.length;
    if (total >= 8) {
        return null;
    }
    return [
        ...headGroups,
        ...new Array<number>(8 - total).fill(0),
        ...tailGroups
    ];
}

function formatIpv6Groups(groups: number[]): string {
    let bestStart = -1;
    let bestLength = 0;
    let currentStart = -1;
    let currentLength = 0;
    for (let index = 0; index < groups.length; index++) {
        if (groups[index] === 0) {
            if (currentStart < 0) {
                currentStart = index;
                currentLength = 1;
            } else {
                currentLength += 1;
            }
            if (currentLength > bestLength) {
                bestStart = currentStart;
                bestLength = currentLength;
            }
        } else {
            currentStart = -1;
            currentLength = 0;
        }
    }
    if (bestLength < 2) {
        bestStart = -1;
        bestLength = 0;
    }
    let out = '';
    for (let index = 0; index < groups.length; index++) {
        if (index === bestStart) {
            out += '::';
            index += bestLength - 1;
        } else {
            if (index > 0 && out.length > 0 && out.charAt(out.length - 1) !== ':') {
                out += ':';
            }
            out += groups[index].toString(16);
        }
    }
    return out;
}

function canonicalizeIpv6Cidr(value: string): string | null {
    for (const char of value) {
        if (/\s/.test(char) || /[\u0000-\u001f\u007f-\u009f]/.test(char)) {
            return null;
        }
    }
    const slash = value.indexOf('/');
    if (slash <= 0 || slash !== value.lastIndexOf('/') || slash === value.length - 1) {
        return null;
    }
    const addressPart = value.slice(0, slash);
    const prefixPart = value.slice(slash + 1);
    if (!IPV6_PREFIX_PATTERN.test(prefixPart)) {
        return null;
    }
    const prefix = Number(prefixPart);
    if (prefix < 0 || prefix > 128) {
        return null;
    }
    const groups = parseIpv6Address(addressPart);
    if (groups === null) {
        return null;
    }
    for (let index = 0; index < 8; index++) {
        const bitsConsumed = index * 16;
        if (bitsConsumed >= prefix) {
            groups[index] = 0;
            continue;
        }
        if (bitsConsumed + 16 <= prefix) {
            continue;
        }
        const keepBits = prefix - bitsConsumed;
        const mask = (0xffff << (16 - keepBits)) & 0xffff;
        groups[index] &= mask;
    }
    return formatIpv6Groups(groups) + '/' + prefix;
}

/*
 * Canonicalizes a single IPv4 or IPv6 CIDR using the same strict rules as
 * the backend (Ipv4Cidr / Ipv6Cidr): no whitespace, exactly one prefix
 * length, host bits cleared, RFC 5952 IPv6 form. Returns null when invalid.
 */
export function canonicalizeWireGuardCidr(value: unknown): string | null {
    if (typeof value !== 'string') {
        return null;
    }
    const trimmed = value.trim();
    if (trimmed.length === 0) {
        return null;
    }
    for (const char of trimmed) {
        if (/[\u0000-\u001f\u007f-\u009f]/.test(char)) {
            return null;
        }
    }
    return trimmed.indexOf(':') >= 0
        ? canonicalizeIpv6Cidr(trimmed)
        : canonicalizeIpv4Cidr(trimmed);
}

export type WireGuardRouteValidationReason =
    | 'empty'
    | 'tooMany'
    | 'tooLong'
    | 'controlCharacter'
    | 'emptyEntry'
    | 'invalidEntry'
    | 'ambiguousFullTunnel';

export interface WireGuardRouteValidationResult {
    ok: boolean;
    entries: string[];
    reason?: WireGuardRouteValidationReason;
    params?: Record<string, unknown>;
}

/*
 * UX mirror of WireGuardCustomRouteValidator.validateAndNormalize for
 * CUSTOM routing in Phase 2b: IPv4-only, IPv6-only and mixed CIDRs are
 * valid (including ::/0), canonical network form, stable-order
 * deduplication, at most 64 entries and 4096 input characters. The backend
 * remains authoritative.
 */
export function validateWireGuardCustomRoutes(entries: unknown): WireGuardRouteValidationResult {
    const input = Array.isArray(entries) ? entries : [];
    if (input.length === 0) {
        return { ok: false, entries: [], reason: 'empty' };
    }
    if (input.length > WIREGUARD_CUSTOM_ROUTE_MAX_ENTRIES) {
        return {
            ok: false,
            entries: [],
            reason: 'tooMany',
            params: { max: WIREGUARD_CUSTOM_ROUTE_MAX_ENTRIES }
        };
    }
    let totalChars = 0;
    const canonical: string[] = [];
    for (const raw of input) {
        if (typeof raw !== 'string') {
            return { ok: false, entries: [], reason: 'invalidEntry', params: { entry: String(raw) } };
        }
        totalChars += raw.length;
        if (totalChars > WIREGUARD_CUSTOM_ROUTE_MAX_CHARS) {
            return {
                ok: false,
                entries: [],
                reason: 'tooLong',
                params: { max: WIREGUARD_CUSTOM_ROUTE_MAX_CHARS }
            };
        }
        if (/[\u0000-\u001f\u007f-\u009f]/.test(raw)) {
            return { ok: false, entries: [], reason: 'controlCharacter' };
        }
        const trimmed = raw.trim();
        if (trimmed.length === 0) {
            return { ok: false, entries: [], reason: 'emptyEntry' };
        }
        const normalized = canonicalizeWireGuardCidr(trimmed);
        if (normalized === null) {
            return {
                ok: false,
                entries: [],
                reason: 'invalidEntry',
                params: { entry: trimmed.length > 80 ? trimmed.slice(0, 77) + '...' : trimmed }
            };
        }
        if (canonical.indexOf(normalized) === -1) {
            canonical.push(normalized);
        }
    }
    if (canonical.length === 0) {
        return { ok: false, entries: [], reason: 'empty' };
    }
    return { ok: true, entries: canonical };
}

export function normalizeWireGuardEndpointType(value: unknown): WireGuardEndpointType {
    if (typeof value === 'string') {
        const normalized = value.trim().toUpperCase();
        if (normalized === 'DYN_DNS' || normalized === 'EBLOCKER_DYN_DNS' || normalized === 'FIXED_IP') {
            return normalized;
        }
    }
    return 'FIXED_IP';
}

/*
 * Mirrors WireGuardEndpointValidator: accepts a canonicalizable IPv4 literal,
 * an IPv6 literal (bare or [bracketed], normalized to the bare RFC 5952 form)
 * or a bare DNS name; rejects schemes, ports, paths, whitespace, zone
 * identifiers and mismatched brackets. Returns null when invalid.
 */
export function normalizeWireGuardEndpointHost(host: unknown): string | null {
    if (typeof host !== 'string') {
        return null;
    }
    if (host.length === 0 || host.length > 253 || host !== host.trim()) {
        return null;
    }
    if (/[\s/\\%@?#]/.test(host)) {
        return null;
    }
    const bracketed = host.indexOf('[') >= 0 || host.indexOf(']') >= 0;
    let candidate = host;
    if (bracketed) {
        if (!host.startsWith('[') || !host.endsWith(']')) {
            return null;
        }
        candidate = host.slice(1, -1);
        if (candidate.length === 0 || candidate.indexOf('[') >= 0 || candidate.indexOf(']') >= 0) {
            return null;
        }
    }
    if (candidate.indexOf(':') >= 0) {
        const groups = parseIpv6Address(candidate);
        return groups === null ? null : formatIpv6Groups(groups);
    }
    if (bracketed || host.indexOf(':') >= 0) {
        return null;
    }
    const ipv4 = parseIpv4Address(host);
    if (ipv4 !== null) {
        return formatIpv4Address(ipv4);
    }
    if (/^[\d.]+$/.test(host)) {
        return null;
    }
    const labels = host.split('.');
    const valid = labels.every((label) =>
        label.length >= 1 && label.length <= 63
        && /^[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?$/.test(label));
    return valid ? host.toLowerCase() : null;
}

export function isValidWireGuardEndpointHost(host: unknown): boolean {
    return normalizeWireGuardEndpointHost(host) !== null;
}

export function isValidWireGuardPeerName(name: unknown): boolean {
    if (typeof name !== 'string') {
        return false;
    }
    const normalized = name.trim();
    if (normalized.length === 0 || normalized.length > 64) {
        return false;
    }
    // Mirrors Java Character.isISOControl: C0, DEL and C1 control characters.
    return !/[\u0000-\u001f\u007f-\u009f]/.test(normalized);
}

export function wireGuardConflictReport(error: unknown): WireGuardPreflightReport | undefined {
    // Only a 409 mode conflict with a preflight report body may replace the preflight state.
    if (!(error instanceof ApiError) || error.status !== 409) {
        return undefined;
    }
    const candidate = error.data;
    if (!candidate || typeof candidate !== 'object' || Array.isArray(candidate)) {
        return undefined;
    }
    const record = candidate as Record<string, unknown>;
    if (!Array.isArray(record.checks)) {
        return undefined;
    }
    return record as unknown as WireGuardPreflightReport;
}

export function wireGuardModeErrorKey(error: unknown): string {
    const report = wireGuardConflictReport(error);
    const code = report && typeof report.error === 'string' ? report.error.trim().toLowerCase() : '';
    if (code === 'developer_inactive') {
        return DEVELOPER_ERROR_PREFIX + 'INACTIVE';
    }
    if (code && WIREGUARD_CONFLICT_CODES.indexOf(code) !== -1) {
        return 'ADMINCONSOLE.DEVELOPER.WIREGUARD.CONFLICT.' + code.toUpperCase();
    }
    if (error instanceof ApiError && error.status === 409 && report) {
        return 'ADMINCONSOLE.DEVELOPER.WIREGUARD.CONFLICT.UNKNOWN';
    }
    return wireGuardErrorKey(error);
}

// Canonical backend key for gated calls in AUS (409 adminconsole.developer.error.wireguardModeInactive).
export const WIREGUARD_LITE_REQUIRED_ERROR_KEY = 'ADMINCONSOLE.DEVELOPER.ERROR.WIREGUARD_MODE_INACTIVE';

export function wireGuardGatedErrorKey(error: unknown): string {
    if (error instanceof ApiError && error.status === 409) {
        if (typeof error.data === 'string') {
            const mapped = developerErrorKey(error.data);
            if (mapped !== DEVELOPER_ERROR_PREFIX + 'UNKNOWN') {
                return mapped;
            }
        }
        return WIREGUARD_LITE_REQUIRED_ERROR_KEY;
    }
    return wireGuardErrorKey(error);
}

export function wireGuardRoutingErrorKey(error: unknown): string {
    if (error instanceof ApiError && error.status === 404) {
        const mapped = developerErrorKey(error);
        if (mapped !== DEVELOPER_ERROR_PREFIX + 'UNKNOWN') {
            return mapped;
        }
        return DEVELOPER_ERROR_PREFIX + 'WIREGUARD_ROUTING_UNAVAILABLE';
    }
    return wireGuardErrorKey(error);
}

export function wireGuardErrorKey(error: unknown): string {
    if (typeof error === 'string') {
        const key = error.trim();
        if (key.indexOf(DEVELOPER_ERROR_PREFIX) === 0
            || key.indexOf('ADMINCONSOLE.DEVELOPER.WIREGUARD.') === 0) {
            return key;
        }
    }
    if (error instanceof ApiError && (error.status === 0 || error.status === 503)) {
        return 'ADMINCONSOLE.DEVELOPER.WIREGUARD.ERROR.OFFLINE';
    }
    return developerErrorKey(error);
}

export function wireGuardCheckLabelKey(check: WireGuardPreflightCheck): string | undefined {
    let suffix: string | undefined;
    if (typeof check.messageKey === 'string' && check.messageKey.indexOf('.check.') !== -1) {
        suffix = check.messageKey.slice(check.messageKey.lastIndexOf('.check.') + '.check.'.length);
    } else if (check.messageKey) {
        suffix = check.messageKey;
    } else if (check.id) {
        suffix = check.id;
    }
    if (!suffix) {
        return undefined;
    }
    return 'ADMINCONSOLE.DEVELOPER.WIREGUARD.CHECK.' + suffix.replace(/[^A-Za-z0-9]+/g, '_').toUpperCase();
}

const AUTHORIZATION_KEY_PREFIX = 'ADMINCONSOLE.DEVELOPER.WIREGUARD.AUTHORIZATION.';

export function normalizeWireGuardDeviceAuthorization(value: unknown): WireGuardDeviceAuthorization | null {
    const raw = value && typeof value === 'object' && !Array.isArray(value)
        ? value as Record<string, unknown>
        : null;
    if (!raw || typeof raw.deviceId !== 'string' || raw.deviceId.trim().length === 0) {
        return null;
    }
    const assignedUserId = typeof raw.assignedUserId === 'number' && Number.isFinite(raw.assignedUserId)
        ? Math.trunc(raw.assignedUserId)
        : null;
    const userEnabled = typeof raw.userEnabled === 'boolean' ? raw.userEnabled : null;
    const reason = typeof raw.reason === 'string' && raw.reason.trim().length > 0
        ? raw.reason.trim().toUpperCase()
        : '';
    return {
        deviceId: raw.deviceId.trim(),
        globalEnabled: raw.globalEnabled === true,
        deviceEnabled: raw.deviceEnabled === true,
        deviceWireGuardEnabled: raw.deviceWireGuardEnabled === true,
        assignedUserId,
        userPermissionRequired: raw.userPermissionRequired === true,
        userEnabled,
        allowed: raw.allowed === true,
        reason
    };
}

export function normalizeWireGuardAuthorizationOverview(value: unknown): WireGuardAuthorizationOverview {
    const raw = value && typeof value === 'object' && !Array.isArray(value)
        ? value as Record<string, unknown>
        : {};
    const list = Array.isArray(raw.devices) ? raw.devices : [];
    const devices: WireGuardDeviceAuthorization[] = [];
    list.forEach((entry) => {
        const normalized = normalizeWireGuardDeviceAuthorization(entry);
        if (normalized) {
            devices.push(normalized);
        }
    });
    return {
        globalEnabled: raw.globalEnabled === true,
        devices
    };
}

export function wireGuardAuthorizationReasonKey(reason: unknown): string {
    const normalized = typeof reason === 'string' ? reason.trim().toUpperCase() : '';
    if ((WIREGUARD_AUTHORIZATION_REASONS as readonly string[]).indexOf(normalized) !== -1) {
        return AUTHORIZATION_KEY_PREFIX + 'REASON.' + normalized;
    }
    return AUTHORIZATION_KEY_PREFIX + 'REASON.UNKNOWN';
}

export function parseWireGuardAuthorizationCheckValue(value: unknown): WireGuardAuthorizationCheckValue | null {
    if (typeof value !== 'string') {
        return null;
    }
    const match = /(?:^|,)\s*allowed=(\d+)\s*,\s*unbound=(\d+)\s*,\s*denied=(\d+)\s*(?:,|$)/.exec(value.trim());
    if (!match) {
        return null;
    }
    return {
        allowed: Number(match[1]),
        unbound: Number(match[2]),
        denied: Number(match[3])
    };
}

const PROVIDER_KEY_PREFIX = 'ADMINCONSOLE.DEVELOPER.WIREGUARD.PROVIDER.';

function providerStringArray(value: unknown): string[] {
    return Array.isArray(value) ? value.filter((entry): entry is string => typeof entry === 'string') : [];
}

function providerRecord(value: unknown): Record<string, unknown> {
    return value && typeof value === 'object' && !Array.isArray(value) ? value as Record<string, unknown> : {};
}

function providerNumberOrNull(value: unknown): number | null {
    return typeof value === 'number' && Number.isFinite(value) ? value : null;
}

function providerBoolean(value: unknown): boolean | undefined {
    return typeof value === 'boolean' ? value : undefined;
}

export function normalizeWireGuardProviderState(value: unknown): string {
    if (typeof value === 'string') {
        const normalized = value.trim().toUpperCase();
        if (normalized.length > 0) {
            return normalized;
        }
    }
    return 'DISABLED';
}

export function normalizeWireGuardProviderDnsMode(value: unknown): WireGuardProviderDnsMode {
    return typeof value === 'string' && value.trim().toUpperCase() === 'DEFAULT' ? 'DEFAULT' : 'PROFILE';
}

export function parseWireGuardProviderRoutingMode(value: unknown): WireGuardProviderRoutingMode | null {
    if (typeof value !== 'string') {
        return null;
    }
    const normalized = value.trim().toUpperCase();
    if (normalized === 'FULL_TUNNEL' || normalized === 'LAN_ONLY' || normalized === 'CUSTOM') {
        return normalized;
    }
    return null;
}

export function normalizeWireGuardProviderRoutingMode(value: unknown): WireGuardProviderRoutingMode {
    return parseWireGuardProviderRoutingMode(value) || 'FULL_TUNNEL';
}

export function isValidWireGuardProviderKey(value: unknown): boolean {
    return typeof value === 'string' && WIREGUARD_PROVIDER_KEY_PATTERN.test(value);
}

/*
 * Mirrors WireGuardProviderValidator.canonicalizeTunnelAddress: host prefixes
 * only (/32 or /128), canonical network form, no unsupported hosts.
 */
export function canonicalizeWireGuardProviderAddress(value: unknown): string | null {
    if (typeof value !== 'string') {
        return null;
    }
    const trimmed = value.trim();
    if (trimmed.length === 0 || /[\s\u0000-\u001f\u007f-\u009f]/.test(trimmed)) {
        return null;
    }
    const canonical = canonicalizeWireGuardCidr(trimmed);
    if (canonical === null) {
        return null;
    }
    if (canonical.indexOf(':') >= 0) {
        if (!canonical.endsWith('/128')) {
            return null;
        }
        const address = canonical.slice(0, -4);
        if (address === '::' || address === '::1' || /^fe[89ab]/.test(address) || address.startsWith('ff')) {
            return null;
        }
        return canonical;
    }
    if (!canonical.endsWith('/32')) {
        return null;
    }
    const address = canonical.slice(0, -3);
    const parsed = parseIpv4Address(address);
    if (parsed === null) {
        return null;
    }
    const first = (parsed >>> 24) & 0xff;
    if (address === '0.0.0.0' || address.startsWith('127.') || address.startsWith('169.254.')
        || address === '255.255.255.255' || first >= 224) {
        return null;
    }
    return canonical;
}

/*
 * Mirrors WireGuardProviderValidator.canonicalizeDnsServer: IPv4 or IPv6
 * literal only, no prefix, brackets, zone id or whitespace.
 */
export function canonicalizeWireGuardProviderDnsServer(value: unknown): string | null {
    if (typeof value !== 'string') {
        return null;
    }
    const trimmed = value.trim();
    if (trimmed.length === 0 || /[\s/%\[\]\u0000-\u001f\u007f-\u009f]/.test(trimmed)) {
        return null;
    }
    if (trimmed.indexOf(':') >= 0) {
        const groups = parseIpv6Address(trimmed);
        return groups === null ? null : formatIpv6Groups(groups);
    }
    const ipv4 = parseIpv4Address(trimmed);
    return ipv4 === null ? null : formatIpv4Address(ipv4);
}

export function validateWireGuardProviderCustomRoutes(entries: unknown): WireGuardRouteValidationResult {
    const base = validateWireGuardCustomRoutes(entries);
    if (!base.ok) {
        return base;
    }
    if (base.entries.indexOf('0.0.0.0/0') !== -1) {
        return { ok: false, entries: [], reason: 'ambiguousFullTunnel' };
    }
    return base;
}

export function wireGuardProviderHasIpv6Address(addresses: unknown): boolean {
    return Array.isArray(addresses)
        && addresses.some((entry) => typeof entry === 'string' && entry.indexOf(':') >= 0);
}

export function wireGuardProviderEffectiveAllowedIps(
    addresses: unknown,
    routingMode: WireGuardProviderRoutingMode,
    customAllowedIps: unknown
): string[] {
    const ipv6 = wireGuardProviderHasIpv6Address(addresses);
    if (routingMode === 'LAN_ONLY') {
        return [
            ...WIREGUARD_PROVIDER_LAN_ONLY_IPV4,
            ...(ipv6 ? WIREGUARD_PROVIDER_LAN_ONLY_IPV6 : [])
        ];
    }
    if (routingMode === 'CUSTOM') {
        return Array.isArray(customAllowedIps)
            ? customAllowedIps.filter((entry): entry is string => typeof entry === 'string')
            : [];
    }
    return ipv6 ? ['0.0.0.0/0', '::/0'] : ['0.0.0.0/0'];
}

export function wireGuardProviderEffectiveMtu(
    addresses: unknown,
    mtu: unknown,
    routingMode: WireGuardProviderRoutingMode,
    customAllowedIps: unknown
): number {
    if (typeof mtu === 'number' && Number.isFinite(mtu)) {
        return mtu;
    }
    const ipv6Route = routingMode === 'CUSTOM' && Array.isArray(customAllowedIps)
        && customAllowedIps.indexOf('::/0') !== -1;
    return wireGuardProviderHasIpv6Address(addresses) || ipv6Route
        ? WIREGUARD_PROVIDER_DEFAULT_MTU_IPV6
        : WIREGUARD_PROVIDER_DEFAULT_MTU_IPV4;
}

export function normalizeWireGuardProviderPeer(raw: unknown): WireGuardProviderPeerView {
    const record = providerRecord(raw);
    return {
        publicKey: typeof record.publicKey === 'string' ? record.publicKey : '',
        hasPresharedKey: record.hasPresharedKey === true,
        endpoint: typeof record.endpoint === 'string' ? record.endpoint : '',
        port: typeof record.port === 'number' && Number.isFinite(record.port) ? record.port : 0,
        persistentKeepalive: typeof record.persistentKeepalive === 'number'
            && Number.isFinite(record.persistentKeepalive) ? record.persistentKeepalive : 0
    };
}

export function normalizeWireGuardProviderProfile(raw: unknown): WireGuardProviderProfile {
    const record = providerRecord(raw);
    const id = typeof record.id === 'number' && Number.isFinite(record.id) ? record.id : 0;
    return {
        id,
        name: typeof record.name === 'string' ? record.name : '',
        description: typeof record.description === 'string' ? record.description : '',
        enabled: record.enabled === true,
        hasPrivateKey: record.hasPrivateKey === true,
        hasPresharedKey: record.hasPresharedKey === true,
        publicKey: typeof record.publicKey === 'string' ? record.publicKey : null,
        addresses: providerStringArray(record.addresses),
        dnsServers: providerStringArray(record.dnsServers),
        dnsMode: typeof record.dnsMode === 'string' ? record.dnsMode : null,
        mtu: providerNumberOrNull(record.mtu),
        effectiveMtu: providerNumberOrNull(record.effectiveMtu),
        routingMode: typeof record.routingMode === 'string' ? record.routingMode : null,
        customAllowedIps: providerStringArray(record.customAllowedIps),
        effectiveAllowedIps: providerStringArray(record.effectiveAllowedIps),
        killSwitch: providerBoolean(record.killSwitch),
        acceptDnsLeak: record.acceptDnsLeak === true,
        deviceIds: providerStringArray(record.deviceIds),
        peers: Array.isArray(record.peers) ? record.peers.map(normalizeWireGuardProviderPeer) : []
    };
}

export function normalizeWireGuardProviderCapabilities(raw: unknown): WireGuardProviderCapabilities {
    const record = providerRecord(raw);
    return {
        phase: typeof record.phase === 'string' ? record.phase : undefined,
        ipv4Tunnel: providerBoolean(record.ipv4Tunnel),
        ipv6Tunnel: providerBoolean(record.ipv6Tunnel),
        dnsResolver: providerBoolean(record.dnsResolver),
        dnsLeakValidation: providerBoolean(record.dnsLeakValidation),
        killSwitchPolicy: providerBoolean(record.killSwitchPolicy),
        degradedRetry: providerBoolean(record.degradedRetry),
        profileSwitching: providerBoolean(record.profileSwitching),
        deviceAssignment: providerBoolean(record.deviceAssignment),
        clientConfigExport: providerBoolean(record.clientConfigExport),
        deferred: providerStringArray(record.deferred)
    };
}

export function normalizeWireGuardProviderHelper(raw: unknown): WireGuardProviderHelperStatus | null {
    if (!raw || typeof raw !== 'object' || Array.isArray(raw)) {
        return null;
    }
    const record = raw as Record<string, unknown>;
    return {
        iface: typeof record.iface === 'string' ? record.iface : undefined,
        wg: typeof record.wg === 'string' ? record.wg : undefined,
        peers: typeof record.peers === 'number' && Number.isFinite(record.peers) ? record.peers : undefined,
        error: typeof record.error === 'string' ? record.error : null,
        moduleAvailable: providerBoolean(record.moduleAvailable),
        toolsAvailable: providerBoolean(record.toolsAvailable),
        peerTelemetry: Array.isArray(record.peerTelemetry)
            ? record.peerTelemetry.map((entry) => {
                const telemetry = providerRecord(entry);
                return {
                    publicKey: typeof telemetry.publicKey === 'string' ? telemetry.publicKey : undefined,
                    latestHandshakeEpochSeconds: providerNumberOrNull(telemetry.latestHandshakeEpochSeconds) ?? undefined,
                    rxBytes: providerNumberOrNull(telemetry.rxBytes) ?? undefined,
                    txBytes: providerNumberOrNull(telemetry.txBytes) ?? undefined
                };
            })
            : []
    };
}

export function normalizeWireGuardProviderStatus(raw: unknown): WireGuardProviderStatus {
    const record = providerRecord(raw);
    return {
        state: normalizeWireGuardProviderState(record.state),
        enabled: providerBoolean(record.enabled),
        activeProfileId: providerNumberOrNull(record.activeProfileId),
        activeProfileName: typeof record.activeProfileName === 'string' ? record.activeProfileName : null,
        interfaceName: typeof record.interfaceName === 'string' ? record.interfaceName : null,
        route: providerNumberOrNull(record.route),
        addresses: providerStringArray(record.addresses),
        endpointHost: typeof record.endpointHost === 'string' ? record.endpointHost : null,
        endpointResolvedIp: typeof record.endpointResolvedIp === 'string' ? record.endpointResolvedIp : null,
        endpointPort: providerNumberOrNull(record.endpointPort),
        latestHandshakeEpochSeconds: providerNumberOrNull(record.latestHandshakeEpochSeconds),
        latestHandshakeAgeSeconds: providerNumberOrNull(record.latestHandshakeAgeSeconds),
        rxBytes: providerNumberOrNull(record.rxBytes) ?? undefined,
        txBytes: providerNumberOrNull(record.txBytes) ?? undefined,
        guardActive: providerBoolean(record.guardActive),
        killSwitchActive: providerBoolean(record.killSwitchActive),
        killSwitchConfigured: providerBoolean(record.killSwitchConfigured),
        ipv6Blocked: providerBoolean(record.ipv6Blocked),
        assignedDeviceIds: providerStringArray(record.assignedDeviceIds),
        dnsMode: typeof record.dnsMode === 'string' ? record.dnsMode : null,
        dnsResolverAttached: providerBoolean(record.dnsResolverAttached),
        lastError: typeof record.lastError === 'string' ? record.lastError : null,
        serverMode: typeof record.serverMode === 'string' ? record.serverMode : null,
        retryAttempt: typeof record.retryAttempt === 'number' && Number.isFinite(record.retryAttempt)
            ? record.retryAttempt : 0,
        retryInSeconds: providerNumberOrNull(record.retryInSeconds),
        helper: normalizeWireGuardProviderHelper(record.helper),
        capabilities: normalizeWireGuardProviderCapabilities(record.capabilities)
    };
}

export function normalizeWireGuardProviderFieldError(raw: unknown): WireGuardProviderFieldError {
    const record = providerRecord(raw);
    return {
        field: typeof record.field === 'string' ? record.field : null,
        line: providerNumberOrNull(record.line),
        code: typeof record.code === 'string' ? record.code : null,
        message: typeof record.message === 'string' ? record.message : null
    };
}

export function normalizeWireGuardProviderPreflightReport(raw: unknown): WireGuardProviderPreflightReport {
    const record = providerRecord(raw);
    const checks = Array.isArray(record.checks) ? record.checks.map((entry) => {
        const check = providerRecord(entry);
        return {
            id: typeof check.id === 'string' ? check.id : '',
            status: typeof check.status === 'string' ? check.status.trim().toUpperCase() : '',
            messageKey: typeof check.messageKey === 'string' ? check.messageKey : undefined,
            value: typeof check.value === 'string' ? check.value : ''
        } as WireGuardPreflightCheck;
    }) : [];
    return {
        profileId: providerNumberOrNull(record.profileId),
        passed: record.passed === true,
        blocked: record.blocked === true,
        requiresConfirmation: record.requiresConfirmation === true,
        warnings: typeof record.warnings === 'number' && Number.isFinite(record.warnings) ? record.warnings : 0,
        error: typeof record.error === 'string' ? record.error : null,
        checks
    };
}

export function normalizeWireGuardProviderImportResult(raw: unknown): WireGuardProviderImportResult {
    const record = providerRecord(raw);
    return {
        valid: record.valid === true,
        committed: record.committed === true,
        errors: Array.isArray(record.errors) ? record.errors.map(normalizeWireGuardProviderFieldError) : [],
        warnings: Array.isArray(record.warnings) ? record.warnings.map((entry) => {
            const warning = providerRecord(entry);
            return {
                code: typeof warning.code === 'string' ? warning.code : null,
                line: providerNumberOrNull(warning.line),
                field: typeof warning.field === 'string' ? warning.field : null,
                message: typeof warning.message === 'string' ? warning.message : null
            };
        }) : [],
        preview: record.preview && typeof record.preview === 'object' && !Array.isArray(record.preview)
            ? normalizeWireGuardProviderProfile(record.preview) : null,
        profile: record.profile && typeof record.profile === 'object' && !Array.isArray(record.profile)
            ? normalizeWireGuardProviderProfile(record.profile) : null
    };
}

export function normalizeWireGuardProviderKeypairResponse(raw: unknown, fallbackProfileId: number): WireGuardProviderKeypairResponse {
    const record = providerRecord(raw);
    return {
        profileId: providerNumberOrNull(record.profileId) ?? fallbackProfileId,
        publicKey: typeof record.publicKey === 'string' ? record.publicKey : ''
    };
}

export function normalizeWireGuardProviderRoutingView(raw: unknown, fallbackProfileId: number): WireGuardProviderRoutingView {
    const record = providerRecord(raw);
    return {
        profileId: providerNumberOrNull(record.profileId) ?? fallbackProfileId,
        routingMode: typeof record.routingMode === 'string' ? record.routingMode : null,
        customAllowedIps: providerStringArray(record.customAllowedIps),
        effectiveAllowedIps: providerStringArray(record.effectiveAllowedIps),
        effectiveMtu: providerNumberOrNull(record.effectiveMtu)
    };
}

export function normalizeWireGuardProviderClientConfig(raw: unknown, fallbackProfileId: number): WireGuardProviderClientConfigView {
    const record = providerRecord(raw);
    return {
        profileId: providerNumberOrNull(record.profileId) ?? fallbackProfileId,
        configuration: typeof record.configuration === 'string' ? record.configuration : ''
    };
}

export function wireGuardProviderCheckLabelKey(check: WireGuardPreflightCheck | string): string {
    const rawId = typeof check === 'string' ? check : (check && check.id) || '';
    const normalized = rawId.trim().toLowerCase().replace(/[^a-z0-9]+/g, '_');
    if (WIREGUARD_PROVIDER_CHECK_IDS.indexOf(normalized) !== -1) {
        return PROVIDER_KEY_PREFIX + 'CHECK.' + normalized.toUpperCase();
    }
    return PROVIDER_KEY_PREFIX + 'CHECK.UNKNOWN';
}

export function wireGuardProviderFieldErrorKey(code: unknown): string {
    if (typeof code === 'string' && /^[a-z0-9_]+$/.test(code.trim())) {
        return PROVIDER_KEY_PREFIX + 'FIELD_ERRORS.' + code.trim().toUpperCase();
    }
    return PROVIDER_KEY_PREFIX + 'FIELD_ERRORS.GENERIC';
}

export function wireGuardProviderImportWarningKey(code: unknown): string {
    const normalized = typeof code === 'string' ? code.trim().toLowerCase() : '';
    if (normalized === 'listen_port_ignored') {
        return PROVIDER_KEY_PREFIX + 'IMPORT.WARNING_LISTEN_PORT_IGNORED';
    }
    if (normalized === 'persistent_keepalive_zero') {
        return PROVIDER_KEY_PREFIX + 'IMPORT.WARNING_KEEPALIVE_ZERO';
    }
    return PROVIDER_KEY_PREFIX + 'IMPORT.WARNING_GENERIC';
}

export interface WireGuardProviderReasonDetail {
    key: string;
    params?: Record<string, unknown>;
    checkKey?: string;
}

const PROVIDER_REASON_KEYS: Record<string, string> = {
    ipv6_address_required: 'IPV6_ADDRESS_REQUIRED',
    stored_profile_invalid: 'STORED_PROFILE_INVALID',
    fwmark_exhausted: 'FWMARK_EXHAUSTED',
    profile_switch_failed: 'PROFILE_SWITCH_FAILED',
    enable_failed: 'ENABLE_FAILED',
    handshake_timeout: 'HANDSHAKE_TIMEOUT',
    firewall_failed: 'FIREWALL_FAILED',
    helper_up_failed: 'HELPER_UP_FAILED',
    route_failed: 'ROUTE_FAILED',
    squid_failed: 'SQUID_FAILED',
    probe_failed: 'PROBE_FAILED',
    dns_failed: 'DNS_FAILED',
    interrupted: 'INTERRUPTED',
    server_mode_LITE: 'SERVER_MODE_LITE',
    server_mode_FULL: 'SERVER_MODE_FULL',
    server_transition_active: 'SERVER_TRANSITION',
    profile_restart_failed: 'PROFILE_RESTART_FAILED',
    wireguard_server_active: 'WIREGUARD_SERVER_ACTIVE',
    preflight_failed: 'PREFLIGHT_FAILED'
};

export function wireGuardProviderReasonDetail(reason: unknown): WireGuardProviderReasonDetail | undefined {
    if (typeof reason !== 'string') {
        return undefined;
    }
    const trimmed = reason.trim();
    if (trimmed.length === 0) {
        return undefined;
    }
    if (trimmed === 'dns_leak_risk:dns_leak_requires_profile_or_accept') {
        return { key: PROVIDER_KEY_PREFIX + 'REASON.DNS_LEAK_REQUIRED' };
    }
    const known = PROVIDER_REASON_KEYS[trimmed];
    if (known) {
        return { key: PROVIDER_KEY_PREFIX + 'REASON.' + known };
    }
    const separator = trimmed.indexOf(':');
    if (separator > 0) {
        const checkId = trimmed.slice(0, separator).trim().toLowerCase();
        const value = trimmed.slice(separator + 1).trim();
        if (WIREGUARD_PROVIDER_CHECK_IDS.indexOf(checkId) !== -1) {
            return {
                key: PROVIDER_KEY_PREFIX + 'REASON.CHECK_FAILED',
                params: { value },
                checkKey: PROVIDER_KEY_PREFIX + 'CHECK.' + checkId.toUpperCase()
            };
        }
    }
    return undefined;
}

const PROVIDER_ERROR_CODE_KEYS: Record<string, string> = {
    wireguard_server_active: 'WIREGUARD_SERVER_ACTIVE',
    wireguard_provider_active: 'WIREGUARD_PROVIDER_ACTIVE',
    device_conflict: 'DEVICE_CONFLICT',
    confirmation_required: 'CONFIRMATION_REQUIRED',
    body_too_large: 'BODY_TOO_LARGE',
    masked_secret_without_existing: 'MASKED_SECRET_WITHOUT_EXISTING',
    profile_active: 'PROFILE_ACTIVE_LEGACY'
};

function providerProfileInvalidKey(reason: string, errors: WireGuardProviderFieldError[]): string {
    if (reason === 'ipv6_address_required') {
        return PROVIDER_KEY_PREFIX + 'ERROR.IPV6_ADDRESS_REQUIRED';
    }
    if (reason === 'dns_leak_risk:dns_leak_requires_profile_or_accept') {
        return PROVIDER_KEY_PREFIX + 'ERROR.DNS_LEAK_REQUIRED';
    }
    if (reason === 'fwmark_exhausted') {
        return PROVIDER_KEY_PREFIX + 'ERROR.FWMARK_EXHAUSTED';
    }
    if (reason === 'stored_profile_invalid') {
        return PROVIDER_KEY_PREFIX + 'ERROR.STORED_PROFILE_INVALID';
    }
    if (reason === 'wireguard_server_active') {
        return PROVIDER_KEY_PREFIX + 'ERROR.WIREGUARD_SERVER_ACTIVE';
    }
    if (reason === 'preflight_failed') {
        return PROVIDER_KEY_PREFIX + 'ERROR.PREFLIGHT_BLOCKED';
    }
    if (errors.some((entry) => entry.code === 'masked_secret_without_existing')) {
        return PROVIDER_KEY_PREFIX + 'ERROR.MASKED_SECRET_WITHOUT_EXISTING';
    }
    if (reason.indexOf(':') > 0) {
        return PROVIDER_KEY_PREFIX + 'ERROR.PREFLIGHT_BLOCKED';
    }
    return PROVIDER_KEY_PREFIX + 'ERROR.PROFILE_INVALID';
}

function providerHandshakeFailedKey(reason: string): string {
    switch (reason) {
    case 'profile_switch_failed':
        return PROVIDER_KEY_PREFIX + 'ERROR.SWITCH_FAILED';
    case 'profile_restart_failed':
        return PROVIDER_KEY_PREFIX + 'ERROR.RESTART_FAILED';
    case 'enable_failed':
        return PROVIDER_KEY_PREFIX + 'ERROR.ENABLE_FAILED';
    case 'handshake_timeout':
        return PROVIDER_KEY_PREFIX + 'ERROR.HANDSHAKE_TIMEOUT';
    case 'fwmark_exhausted':
        return PROVIDER_KEY_PREFIX + 'ERROR.FWMARK_EXHAUSTED';
    case 'firewall_failed':
        return PROVIDER_KEY_PREFIX + 'ERROR.FIREWALL_FAILED';
    case 'helper_up_failed':
        return PROVIDER_KEY_PREFIX + 'ERROR.HELPER_UP_FAILED';
    case 'route_failed':
        return PROVIDER_KEY_PREFIX + 'ERROR.ROUTE_FAILED';
    case 'squid_failed':
        return PROVIDER_KEY_PREFIX + 'ERROR.SQUID_FAILED';
    case 'probe_failed':
        return PROVIDER_KEY_PREFIX + 'ERROR.PROBE_FAILED';
    case 'dns_failed':
        return PROVIDER_KEY_PREFIX + 'ERROR.DNS_FAILED';
    case 'interrupted':
        return PROVIDER_KEY_PREFIX + 'ERROR.INTERRUPTED';
    default:
        return PROVIDER_KEY_PREFIX + 'ERROR.HANDSHAKE_FAILED';
    }
}

/*
 * Maps a provider API error (structured 400/409 error envelope, plain
 * developer error key, BadRequest/NotFound message key or network failure)
 * to a localized UI key plus structured field errors, device conflicts,
 * preflight report and reason detail. Never leaks raw backend keys.
 */
export function wireGuardProviderErrorInfo(error: unknown): WireGuardProviderErrorInfo {
    const info: WireGuardProviderErrorInfo = {
        key: PROVIDER_KEY_PREFIX + 'ERROR.UNKNOWN',
        params: {},
        errors: [],
        conflicts: []
    };
    if (typeof error === 'string') {
        const trimmed = error.trim();
        if (trimmed.indexOf(PROVIDER_KEY_PREFIX) === 0 || trimmed.indexOf(DEVELOPER_ERROR_PREFIX) === 0) {
            info.key = trimmed;
            return info;
        }
        if (trimmed.toLowerCase() === 'invalidrequest') {
            info.key = PROVIDER_KEY_PREFIX + 'ERROR.INVALID_REQUEST';
            return info;
        }
        const mapped = errorKeyForCode(trimmed);
        if (mapped) {
            info.key = mapped === DEVELOPER_ERROR_PREFIX + 'INVALID_REQUEST'
                ? PROVIDER_KEY_PREFIX + 'ERROR.INVALID_REQUEST'
                : mapped;
            return info;
        }
        return info;
    }
    if (!error || typeof error !== 'object') {
        return info;
    }
    const record = error as Record<string, unknown>;
    const status = typeof record.status === 'number' ? record.status : undefined;
    info.status = status;
    const data = 'data' in record ? record.data : record;
    let envelope: Record<string, unknown> = {};
    let messageKey: string | undefined;
    if (typeof data === 'string') {
        messageKey = data.trim();
    } else if (data && typeof data === 'object' && !Array.isArray(data)) {
        envelope = data as Record<string, unknown>;
        if (typeof envelope.messageKey === 'string') {
            messageKey = envelope.messageKey.trim();
        }
        info.errors = Array.isArray(envelope.errors)
            ? envelope.errors.map(normalizeWireGuardProviderFieldError) : [];
        info.conflicts = Array.isArray(envelope.conflicts)
            ? envelope.conflicts.map((entry) => {
                const conflict = providerRecord(entry);
                return {
                    deviceId: typeof conflict.deviceId === 'string' ? conflict.deviceId : '',
                    deviceName: typeof conflict.deviceName === 'string' ? conflict.deviceName : '',
                    reason: typeof conflict.reason === 'string' ? conflict.reason : ''
                };
            })
            : [];
        if (envelope.preflight && typeof envelope.preflight === 'object' && !Array.isArray(envelope.preflight)) {
            info.preflight = normalizeWireGuardProviderPreflightReport(envelope.preflight);
        }
        const profileId = providerNumberOrNull(envelope.profileId);
        if (profileId !== null) {
            info.profileId = profileId;
        }
        if (typeof envelope.reason === 'string' && envelope.reason.trim().length > 0) {
            info.reason = envelope.reason.trim();
            info.reasonDetail = wireGuardProviderReasonDetail(info.reason);
            if (info.reason === 'preflight_failed' && info.preflight) {
                const failed = info.preflight.checks.find((check) => check.status === 'FAIL');
                if (failed) {
                    info.reasonDetail = {
                        key: PROVIDER_KEY_PREFIX + 'REASON.CHECK_FAILED',
                        params: { value: failed.value || '' },
                        checkKey: wireGuardProviderCheckLabelKey(failed)
                    };
                }
            }
        }
    }
    const rawCode = envelope.error;
    let errorCode = typeof rawCode === 'string' ? rawCode.trim() : '';
    if (messageKey === undefined && errorCode.indexOf('.error.') !== -1) {
        messageKey = errorCode;
    }
    if (!messageKey && typeof envelope.message === 'string' && envelope.message.trim().length > 0) {
        messageKey = envelope.message.trim();
    }
    info.errorCode = errorCode || undefined;
    info.reason = info.reason || (typeof envelope.reason === 'string' ? envelope.reason : undefined);

    let key: string | undefined;
    if (status === 0 || status === 503) {
        key = PROVIDER_KEY_PREFIX + 'ERROR.OFFLINE';
    } else if (status === 403) {
        key = DEVELOPER_ERROR_PREFIX + 'INACTIVE';
    }
    if (!key && errorCode) {
        const lower = errorCode.toLowerCase();
        const reason = info.reason || '';
        if (lower === 'profile_invalid') {
            key = providerProfileInvalidKey(reason, info.errors);
        } else if (lower === 'handshake_failed') {
            key = providerHandshakeFailedKey(reason);
        } else if (lower === 'invalid_request' || lower === 'invalidrequest') {
            key = PROVIDER_KEY_PREFIX + 'ERROR.INVALID_REQUEST';
        } else if (lower === 'not_found') {
            key = PROVIDER_KEY_PREFIX + 'ERROR.NOT_FOUND';
        } else if (PROVIDER_ERROR_CODE_KEYS[lower]) {
            key = PROVIDER_KEY_PREFIX + 'ERROR.' + PROVIDER_ERROR_CODE_KEYS[lower];
        }
    }
    if (!key && messageKey) {
        const normalizedMessage = normalizeErrorCode(messageKey);
        if (normalizedMessage === 'invalidrequest') {
            key = PROVIDER_KEY_PREFIX + 'ERROR.INVALID_REQUEST';
        } else {
            const mapped = developerErrorKey(messageKey);
            if (mapped !== DEVELOPER_ERROR_PREFIX + 'UNKNOWN') {
                key = mapped;
            }
        }
    }
    if (!key && info.errors.length > 0) {
        key = providerProfileInvalidKey(info.reason || '', info.errors);
    }
    if (!key) {
        const mapped = developerErrorKey(error);
        if (mapped !== DEVELOPER_ERROR_PREFIX + 'UNKNOWN') {
            key = mapped;
        }
    }
    info.key = key || PROVIDER_KEY_PREFIX + 'ERROR.UNKNOWN';
    return info;
}

export function wireGuardProviderErrorKey(error: unknown): string {
    return wireGuardProviderErrorInfo(error).key;
}

export function wireGuardProviderTextBytes(text: string): number {
    if (typeof TextEncoder !== 'undefined') {
        return new TextEncoder().encode(text).length;
    }
    return text.length;
}

const STATUS_TIMEOUT_MS = 5000;
const ACTIVATE_TIMEOUT_MS = 20000;
const DEACTIVATE_TIMEOUT_MS = 15000;
const ACTION_TIMEOUT_MS = 10000;
const LOGS_TIMEOUT_MS = 15000;
const RESTART_TIMEOUT_MS = 30000;
const TOOLS_TIMEOUT_MS = 30000;
const CERTIFICATE_TIMEOUT_MS = 30000;
const WIREGUARD_STATUS_TIMEOUT_MS = 15000;
const WIREGUARD_ACTION_TIMEOUT_MS = 30000;
const WIREGUARD_MODE_TIMEOUT_MS = 45000;
const WIREGUARD_PREFLIGHT_TIMEOUT_MS = 30000;
const WIREGUARD_QR_TIMEOUT_MS = 20000;
const WIREGUARD_PROVIDER_STATUS_TIMEOUT_MS = 15000;
const WIREGUARD_PROVIDER_ACTION_TIMEOUT_MS = 30000;
const WIREGUARD_PROVIDER_SWITCH_TIMEOUT_MS = 90000;
const WIREGUARD_PROVIDER_PREFLIGHT_TIMEOUT_MS = 30000;
const WIREGUARD_PROVIDER_EXPORT_TIMEOUT_MS = 20000;

function createInitialState(): DeveloperState {
    return {
        active: false,
        activatedAt: null,
        statusLoaded: false,
        error: undefined,
        get developerModeActive(): boolean {
            return this.active === true;
        },
        get statusError(): string | undefined {
            return this.error;
        },
        deviceId: null,
        serverUrl: null,
        sshEnabled: false,
        sshRunning: false,
        rootPasswordSet: false,
        sshKeyCount: 0
    };
}

export class DeveloperService {
    readonly state = reactive<DeveloperState>(createInitialState());

    constructor(
        private readonly api: AdminApiClient,
        private readonly logger: Logger
    ) {}

    get developerModeActive(): boolean {
        return this.state.active === true;
    }

    get statusError(): string | undefined {
        return this.state.error;
    }

    isActive(): boolean {
        return this.state.active === true;
    }

    clearError(): void {
        this.state.error = undefined;
    }

    getStatus(): Promise<ApiResponse<DeveloperStatus>> {
        return this.api.get<DeveloperStatus>(DEVELOPER_STATUS_PATH, { timeoutMs: STATUS_TIMEOUT_MS })
            .then((response) => {
                this.applyStatus(response.data);
                this.state.statusLoaded = true;
                this.state.error = undefined;
                return response;
            })
            .catch((error) => {
                const errorKey = developerErrorKey(error);
                this.state.statusLoaded = false;
                this.state.error = errorKey;
                this.logger.warn('Unable to load Developer Mode status', errorKey);
                throw errorKey;
            });
    }

    status(): Promise<ApiResponse<DeveloperStatus>> {
        return this.getStatus();
    }

    activate(key: string): Promise<ApiResponse<DeveloperStatus>> {
        const normalizedKey = (key || '').trim().toUpperCase();
        if (normalizedKey.length === 0) {
            this.state.error = developerErrorKey('adminconsole.developer.error.invalidKey');
            return Promise.reject(this.state.error);
        }
        return this.api.post<DeveloperStatus>(
            DEVELOPER_ACTIVATE_PATH,
            { key: normalizedKey },
            { timeoutMs: ACTIVATE_TIMEOUT_MS }
        ).then((response) => {
            this.applyStatus(response.data);
            this.state.statusLoaded = true;
            this.state.error = undefined;
            return response;
        }).catch((error) => {
            const errorKey = developerErrorKey(error);
            this.state.error = errorKey;
            throw errorKey;
        });
    }

    deactivate(): Promise<ApiResponse<DeveloperStatus>> {
        return this.api.post<DeveloperStatus>(
            DEVELOPER_DEACTIVATE_PATH,
            {},
            { timeoutMs: DEACTIVATE_TIMEOUT_MS }
        ).then((response) => {
            this.applyStatus(response.data);
            this.state.statusLoaded = true;
            this.state.error = undefined;
            return response;
        }).catch((error) => {
            const errorKey = developerErrorKey(error);
            this.state.error = errorKey;
            throw errorKey;
        });
    }

    setRootPassword(password: string): Promise<ApiResponse<void>> {
        if (typeof password !== 'string' || password.length < 8) {
            return Promise.reject(DEVELOPER_ERROR_PREFIX + 'PASSWORD_TOO_SHORT');
        }
        return this.api.post<void>(
            DEVELOPER_ROOT_PASSWORD_PATH,
            { password },
            { timeoutMs: ACTION_TIMEOUT_MS }
        ).catch((error) => this.fail(error, 'Unable to set root password'));
    }

    getSshState(): Promise<ApiResponse<DeveloperSshState>> {
        return this.api.get<DeveloperSshState>(DEVELOPER_SSH_PATH, { timeoutMs: ACTION_TIMEOUT_MS })
            .then((response) => {
                const enabled = response.data ? response.data.enabled === true : false;
                this.state.sshEnabled = enabled;
                return { ...response, data: { enabled } };
            })
            .catch((error) => this.fail(error, 'Unable to load SSH state'));
    }

    setSshState(enabled: boolean): Promise<ApiResponse<DeveloperSshState>> {
        return this.api.put<DeveloperSshState>(
            DEVELOPER_SSH_PATH,
            { enabled: enabled === true },
            { timeoutMs: ACTION_TIMEOUT_MS }
        ).then((response) => {
            const next = response.data && typeof response.data.enabled === 'boolean'
                ? response.data.enabled
                : enabled === true;
            this.state.sshEnabled = next;
            return { ...response, data: { enabled: next } };
        }).catch((error) => this.fail(error, 'Unable to update SSH state'));
    }

    getSshKeys(): Promise<ApiResponse<DeveloperSshKey[]>> {
        return this.api.get<DeveloperSshKey[]>(DEVELOPER_SSH_KEYS_PATH, { timeoutMs: ACTION_TIMEOUT_MS })
            .then((response) => {
                const keys = Array.isArray(response.data) ? response.data : [];
                this.state.sshKeyCount = keys.length;
                return { ...response, data: keys };
            })
            .catch((error) => this.fail(error, 'Unable to load SSH keys'));
    }

    setSshKeys(keys: string[]): Promise<ApiResponse<DeveloperSshKey[]>> {
        if (!Array.isArray(keys)) {
            return Promise.reject(DEVELOPER_ERROR_PREFIX + 'INVALID_REQUEST');
        }
        return this.api.put<DeveloperSshKey[]>(
            DEVELOPER_SSH_KEYS_PATH,
            { keys },
            { timeoutMs: ACTION_TIMEOUT_MS }
        ).then((response) => {
            const saved = Array.isArray(response.data) ? response.data : [];
            this.state.sshKeyCount = saved.length;
            return { ...response, data: saved };
        }).catch((error) => this.fail(error, 'Unable to save SSH keys'));
    }

    getLogs(source: string, lines: number): Promise<ApiResponse<DeveloperLogsResponse>> {
        if (typeof source !== 'string' || source.trim().length === 0) {
            return Promise.reject(DEVELOPER_ERROR_PREFIX + 'INVALID_REQUEST');
        }
        const normalizedLines = typeof lines === 'number' && Number.isFinite(lines) ? Math.trunc(lines) : 200;
        const path = DEVELOPER_LOGS_PATH
            + '?source=' + encodeURIComponent(source)
            + '&lines=' + normalizedLines;
        return this.api.get<DeveloperLogsResponse>(path, { timeoutMs: LOGS_TIMEOUT_MS })
            .catch((error) => this.fail(error, 'Unable to load logs'));
    }

    getDebugLogging(): Promise<ApiResponse<DeveloperDebugFlags>> {
        return this.api.get<DeveloperDebugFlags>(DEVELOPER_DEBUG_LOGGING_PATH, { timeoutMs: ACTION_TIMEOUT_MS })
            .catch((error) => this.fail(error, 'Unable to load debug logging settings'));
    }

    setDebugLogging(flags: DeveloperDebugUpdate): Promise<ApiResponse<DeveloperDebugFlags>> {
        return this.api.put<DeveloperDebugFlags>(
            DEVELOPER_DEBUG_LOGGING_PATH,
            flags,
            { timeoutMs: ACTION_TIMEOUT_MS }
        ).catch((error) => this.fail(error, 'Unable to update debug logging settings'));
    }

    getServices(): Promise<ApiResponse<DeveloperServiceStatus[]>> {
        return this.api.get<DeveloperServiceStatus[]>(DEVELOPER_SERVICES_PATH, { timeoutMs: ACTION_TIMEOUT_MS })
            .then((response) => ({
                ...response,
                data: Array.isArray(response.data) ? response.data : []
            }))
            .catch((error) => this.fail(error, 'Unable to load service status'));
    }

    restartService(unit: string): Promise<ApiResponse<void>> {
        if (typeof unit !== 'string' || unit.trim().length === 0) {
            return Promise.reject(DEVELOPER_ERROR_PREFIX + 'INVALID_REQUEST');
        }
        const path = DEVELOPER_SERVICES_PATH + '/' + encodeURIComponent(unit) + '/restart';
        return this.api.post<void>(path, {}, { timeoutMs: RESTART_TIMEOUT_MS })
            .catch((error) => this.fail(error, 'Unable to restart service'));
    }

    getCertificates(): Promise<ApiResponse<DeveloperCertificateInfo | null>> {
        return this.api.get<DeveloperCertificateInfo | null>(
            DEVELOPER_CERTIFICATES_PATH,
            { timeoutMs: ACTION_TIMEOUT_MS }
        ).then((response) => ({
            ...response,
            data: response.data === undefined ? null : response.data
        })).catch((error) => this.fail(error, 'Unable to load certificate information'));
    }

    regenerateCa(): Promise<ApiResponse<DeveloperCertificateInfo | null>> {
        return this.api.post<DeveloperCertificateInfo | null>(
            DEVELOPER_CERTIFICATES_CA_PATH,
            {},
            { timeoutMs: CERTIFICATE_TIMEOUT_MS }
        ).then((response) => ({
            ...response,
            data: response.data === undefined ? null : response.data
        })).catch((error) => this.fail(error, 'Unable to regenerate eBlocker CA'));
    }

    historySettings(settings?: Record<string, number>) {
        const path = '/api/adminconsole/developer/history/settings';
        type Result = {
            settings: Record<string, number>; warning: boolean; freeMiB: number;
            volumes?: Record<string, { freeMiB: number; warning: boolean }>;
            statistics?: HistoryTotals;
            statisticsUnavailable?: boolean;
            groupBytes?: Record<string, number>; measuredAt?: number; checkedAt?: number;
        };
        return settings ? this.api.post<Result>(path, settings) : this.api.get<Result>(path);
    }

    purgeFirewallHistory(deviceId: string): Promise<ApiResponse<void>> {
        return this.api.post<void>(
            '/api/adminconsole/developer/firewall-history/purge',
            { deviceId, confirmedDeviceId: deviceId },
            { timeoutMs: ACTION_TIMEOUT_MS }
        ).catch((error) => this.fail(error, 'Unable to purge firewall history'));
    }

    purgeHistory(scope: 'EVENTS' | 'HTTPS' | 'TOTALS' | 'DEVICE', deviceId?: string): Promise<ApiResponse<void>> {
        return this.api.post<void>(
            '/api/adminconsole/developer/history/purge',
            { scope, confirmedScope: scope, ...(deviceId ? { deviceId, confirmedDeviceId: deviceId } : {}) },
            { timeoutMs: ACTION_TIMEOUT_MS }
        ).catch((error) => this.fail(error, 'Unable to purge the selected records'));
    }

    clearCertificateCache(): Promise<ApiResponse<void>> {
        return this.api.post<void>(
            DEVELOPER_CERTIFICATES_CACHE_PATH,
            {},
            { timeoutMs: CERTIFICATE_TIMEOUT_MS }
        ).catch((error) => this.fail(error, 'Unable to clear certificate cache'));
    }

    ping(host: string): Promise<ApiResponse<string>> {
        return this.runTool(DEVELOPER_TOOLS_PING_PATH, { host }, 'Unable to run ping');
    }

    traceroute(host: string): Promise<ApiResponse<string>> {
        return this.runTool(DEVELOPER_TOOLS_TRACEROUTE_PATH, { host }, 'Unable to run traceroute');
    }

    dnsQuery(name: string, type: string = 'A'): Promise<ApiResponse<string>> {
        return this.runTool(DEVELOPER_TOOLS_DNS_PATH, { name, type }, 'Unable to run DNS lookup');
    }

    getSystemInfo(): Promise<ApiResponse<DeveloperSystemInfo>> {
        return this.api.get<DeveloperSystemInfo>(DEVELOPER_SYSTEM_PATH, { timeoutMs: ACTION_TIMEOUT_MS })
            .catch((error) => this.fail(error, 'Unable to load system information'));
    }

    getWireGuardStatus(): Promise<ApiResponse<WireGuardServerStatus>> {
        return this.api.get<WireGuardServerStatus>(
            DEVELOPER_WIREGUARD_STATUS_PATH,
            { timeoutMs: WIREGUARD_STATUS_TIMEOUT_MS }
        ).then((response) => ({
            ...response,
            data: response.data && typeof response.data === 'object'
                ? response.data
                : {} as WireGuardServerStatus
        })).catch((error) => this.wireGuardFail(error, 'Unable to load WireGuard status'));
    }

    setWireGuardMode(mode: WireGuardMode, confirmWarnings: boolean = false): Promise<ApiResponse<WireGuardServerStatus>> {
        const target = normalizeWireGuardMode(mode);
        return this.api.put<WireGuardServerStatus>(
            DEVELOPER_WIREGUARD_MODE_PATH,
            { mode: target, confirmWarnings: confirmWarnings === true },
            { timeoutMs: WIREGUARD_MODE_TIMEOUT_MS }
        ).catch((error) => {
            // Keep the original ApiError so the UI can read a 409 preflight report
            // (error code and check results); never log response bodies or reports.
            const key = wireGuardModeErrorKey(error);
            this.logger.warn('Unable to change WireGuard mode', key);
            throw error;
        });
    }

    getWireGuardPreflight(targetMode: WireGuardMode): Promise<ApiResponse<WireGuardPreflightReport>> {
        const path = DEVELOPER_WIREGUARD_PREFLIGHT_PATH
            + '?targetMode=' + encodeURIComponent(normalizeWireGuardMode(targetMode));
        return this.api.get<WireGuardPreflightReport>(path, { timeoutMs: WIREGUARD_PREFLIGHT_TIMEOUT_MS })
            .then((response) => {
                const raw = response.data && typeof response.data === 'object'
                    ? response.data as WireGuardPreflightReport
                    : {} as WireGuardPreflightReport;
                return {
                    ...response,
                    data: {
                        ...raw,
                        checks: Array.isArray(raw.checks) ? raw.checks : []
                    }
                };
            })
            .catch((error) => this.wireGuardFail(error, 'Unable to run WireGuard preflight'));
    }

    getWireGuardEndpoint(): Promise<ApiResponse<WireGuardEndpointConfig>> {
        return this.api.get<WireGuardEndpointConfig>(
            DEVELOPER_WIREGUARD_ENDPOINT_PATH,
            { timeoutMs: ACTION_TIMEOUT_MS }
        ).then((response) => ({
            ...response,
            data: response.data && typeof response.data === 'object'
                ? response.data
                : {} as WireGuardEndpointConfig
        })).catch((error) => this.wireGuardFail(error, 'Unable to load WireGuard endpoint'));
    }

    setWireGuardEndpoint(config: WireGuardEndpointConfig): Promise<ApiResponse<WireGuardEndpointConfig>> {
        const type = normalizeWireGuardEndpointType(config && config.type);
        const host = type === 'EBLOCKER_DYN_DNS'
            ? null
            : (typeof config?.host === 'string' ? config.host.trim() : null);
        if (type !== 'EBLOCKER_DYN_DNS' && !isValidWireGuardEndpointHost(host)) {
            return Promise.reject(DEVELOPER_ERROR_PREFIX + 'WIREGUARD_INVALID_ENDPOINT');
        }
        return this.api.put<WireGuardEndpointConfig>(
            DEVELOPER_WIREGUARD_ENDPOINT_PATH,
            { type, host },
            { timeoutMs: ACTION_TIMEOUT_MS }
        ).then((response) => ({
            ...response,
            data: response.data && typeof response.data === 'object'
                ? response.data
                : { type, host }
        })).catch((error) => this.wireGuardFail(error, 'Unable to save WireGuard endpoint'));
    }

    getWireGuardPeers(): Promise<ApiResponse<WireGuardPeer[]>> {
        return this.api.get<WireGuardPeer[]>(
            DEVELOPER_WIREGUARD_PEERS_PATH,
            { timeoutMs: WIREGUARD_STATUS_TIMEOUT_MS }
        ).then((response) => ({
            ...response,
            data: Array.isArray(response.data) ? response.data : []
        })).catch((error) => this.wireGuardFail(error, 'Unable to load WireGuard peers'));
    }

    createWireGuardPeer(name: string, deviceId?: string | null): Promise<ApiResponse<WireGuardPeer>> {
        if (!isValidWireGuardPeerName(name)) {
            return Promise.reject(DEVELOPER_ERROR_PREFIX + 'WIREGUARD_INVALID_PEER_NAME');
        }
        const normalizedDeviceId = typeof deviceId === 'string' && deviceId.trim().length > 0
            ? deviceId.trim()
            : null;
        const body: Record<string, unknown> = { name: name.trim() };
        if (normalizedDeviceId) {
            body.deviceId = normalizedDeviceId;
        }
        return this.api.post<WireGuardPeer>(
            DEVELOPER_WIREGUARD_PEERS_PATH,
            body,
            { timeoutMs: WIREGUARD_ACTION_TIMEOUT_MS }
        ).catch((error) => this.wireGuardFail(error, 'Unable to create WireGuard peer'));
    }

    deleteWireGuardPeer(peerId: number): Promise<ApiResponse<unknown>> {
        if (!Number.isInteger(peerId) || peerId <= 0) {
            return Promise.reject(DEVELOPER_ERROR_PREFIX + 'INVALID_REQUEST');
        }
        return this.api.delete<unknown>(
            DEVELOPER_WIREGUARD_PEERS_PATH + '/' + peerId,
            { timeoutMs: WIREGUARD_ACTION_TIMEOUT_MS }
        ).catch((error) => this.wireGuardFail(error, 'Unable to delete WireGuard peer'));
    }

    setWireGuardPeerLanAccess(peerId: number, allowLanAccess: boolean): Promise<ApiResponse<WireGuardPeer>> {
        if (!Number.isInteger(peerId) || peerId <= 0) {
            return Promise.reject(DEVELOPER_ERROR_PREFIX + 'INVALID_REQUEST');
        }
        return this.api.put<WireGuardPeer>(
            DEVELOPER_WIREGUARD_PEERS_PATH + '/' + peerId + '/lan-access',
            allowLanAccess === true,
            { timeoutMs: WIREGUARD_ACTION_TIMEOUT_MS }
        ).catch((error) => this.wireGuardFail(error, 'Unable to update WireGuard LAN access'));
    }

    setWireGuardPeerDevice(peerId: number, deviceId: string | null): Promise<ApiResponse<WireGuardPeer>> {
        if (!Number.isInteger(peerId) || peerId <= 0) {
            return Promise.reject(DEVELOPER_ERROR_PREFIX + 'INVALID_REQUEST');
        }
        if (deviceId !== null && typeof deviceId !== 'string') {
            return Promise.reject(DEVELOPER_ERROR_PREFIX + 'WIREGUARD_INVALID_DEVICE');
        }
        const normalizedDeviceId = typeof deviceId === 'string' && deviceId.trim().length > 0
            ? deviceId.trim()
            : null;
        return this.api.put<WireGuardPeer>(
            DEVELOPER_WIREGUARD_PEERS_PATH + '/' + peerId + '/device',
            { deviceId: normalizedDeviceId },
            { timeoutMs: WIREGUARD_ACTION_TIMEOUT_MS }
        ).then((response) => ({
            ...response,
            data: response.data && typeof response.data === 'object'
                ? response.data
                : ({} as WireGuardPeer)
        })).catch((error) => this.wireGuardFail(error, 'Unable to update WireGuard peer device binding'));
    }

    getWireGuardAuthorization(): Promise<ApiResponse<WireGuardAuthorizationOverview>> {
        return this.api.get<unknown>(
            DEVELOPER_WIREGUARD_AUTHORIZATION_DEVICES_PATH,
            { timeoutMs: WIREGUARD_STATUS_TIMEOUT_MS }
        ).then((response) => ({
            ...response,
            data: normalizeWireGuardAuthorizationOverview(response.data)
        })).catch((error) => this.wireGuardFail(error, 'Unable to load WireGuard device authorizations'));
    }

    setWireGuardDeviceAuthorization(deviceId: string, enabled: boolean): Promise<ApiResponse<WireGuardDeviceAuthorization>> {
        if (typeof deviceId !== 'string' || deviceId.trim().length === 0) {
            return Promise.reject(DEVELOPER_ERROR_PREFIX + 'WIREGUARD_INVALID_DEVICE');
        }
        const normalizedDeviceId = deviceId.trim();
        return this.api.put<unknown>(
            DEVELOPER_WIREGUARD_AUTHORIZATION_DEVICES_PATH + '/' + encodeURIComponent(normalizedDeviceId),
            enabled === true,
            { timeoutMs: WIREGUARD_ACTION_TIMEOUT_MS }
        ).then((response) => {
            const view = normalizeWireGuardDeviceAuthorization(response.data);
            if (!view) {
                throw DEVELOPER_ERROR_PREFIX + 'INVALID_RESPONSE';
            }
            return { ...response, data: view };
        }).catch((error) => this.wireGuardFail(error, 'Unable to update WireGuard device authorization'));
    }

    setWireGuardUserAuthorization(userId: number, enabled: boolean): Promise<ApiResponse<boolean>> {
        if (!Number.isInteger(userId) || userId < 0) {
            return Promise.reject(DEVELOPER_ERROR_PREFIX + 'WIREGUARD_INVALID_AUTHORIZATION');
        }
        return this.api.put<unknown>(
            DEVELOPER_WIREGUARD_AUTHORIZATION_USERS_PATH + '/' + userId,
            enabled === true,
            { timeoutMs: WIREGUARD_ACTION_TIMEOUT_MS }
        ).then((response) => ({
            ...response,
            data: response.data === true
        })).catch((error) => this.wireGuardFail(error, 'Unable to update WireGuard user authorization'));
    }

    setWireGuardPeerRouting(
        peerId: number,
        tunnelMode: WireGuardTunnelMode | string,
        customAllowedIps: string[] = []
    ): Promise<ApiResponse<WireGuardPeer>> {
        if (!Number.isInteger(peerId) || peerId <= 0) {
            return Promise.reject(DEVELOPER_ERROR_PREFIX + 'INVALID_REQUEST');
        }
        const parsedMode = parseWireGuardTunnelMode(tunnelMode);
        if (!parsedMode) {
            return Promise.reject(DEVELOPER_ERROR_PREFIX + 'WIREGUARD_INVALID_TUNNEL_MODE');
        }
        let normalizedEntries: string[] = [];
        if (parsedMode === 'CUSTOM') {
            const validation = validateWireGuardCustomRoutes(customAllowedIps);
            if (!validation.ok) {
                return Promise.reject(DEVELOPER_ERROR_PREFIX + 'WIREGUARD_INVALID_CUSTOM_ROUTES');
            }
            normalizedEntries = validation.entries;
        } else if (Array.isArray(customAllowedIps) && customAllowedIps.length > 0) {
            return Promise.reject(DEVELOPER_ERROR_PREFIX + 'WIREGUARD_INVALID_CUSTOM_ROUTES');
        }
        return this.api.put<WireGuardPeer>(
            DEVELOPER_WIREGUARD_PEERS_PATH + '/' + peerId + '/routing',
            { tunnelMode: parsedMode, customAllowedIps: normalizedEntries },
            { timeoutMs: WIREGUARD_ACTION_TIMEOUT_MS }
        ).then((response) => ({
            ...response,
            data: response.data && typeof response.data === 'object'
                ? response.data
                : ({} as WireGuardPeer)
        })).catch((error) => this.wireGuardFail(error, 'Unable to update WireGuard peer routing'));
    }

    getWireGuardClientConfig(peerId: number): Promise<ApiResponse<WireGuardClientConfiguration>> {
        if (!Number.isInteger(peerId) || peerId <= 0) {
            return Promise.reject(DEVELOPER_ERROR_PREFIX + 'INVALID_REQUEST');
        }
        return this.api.get<WireGuardClientConfiguration>(
            DEVELOPER_WIREGUARD_PEERS_PATH + '/' + peerId + '/client-config',
            { timeoutMs: WIREGUARD_QR_TIMEOUT_MS }
        ).then((response) => {
            const raw = response.data && typeof response.data === 'object'
                ? response.data as WireGuardClientConfiguration
                : ({} as WireGuardClientConfiguration);
            return {
                ...response,
                data: {
                    peerId: typeof raw.peerId === 'number' && Number.isFinite(raw.peerId) ? raw.peerId : peerId,
                    configuration: typeof raw.configuration === 'string' ? raw.configuration : ''
                }
            };
        }).catch((error) => this.wireGuardFail(error, 'Unable to load WireGuard client configuration'));
    }

    async getWireGuardPeerQrCode(peerId: number): Promise<Blob> {
        if (!Number.isInteger(peerId) || peerId <= 0) {
            throw DEVELOPER_ERROR_PREFIX + 'INVALID_REQUEST';
        }
        const path = DEVELOPER_WIREGUARD_PEERS_PATH + '/' + peerId + '/qrcode';
        try {
            const result = await this.api.downloadBlob(path, WIREGUARD_QR_TIMEOUT_MS);
            const contentType = (result.contentType || '').toLowerCase();
            if (!contentType.startsWith('image/png') || !result.blob || result.blob.size === 0) {
                const key = DEVELOPER_ERROR_PREFIX + 'WIREGUARD_CLIENT_CONFIG_UNAVAILABLE';
                this.logger.warn('Unable to load WireGuard QR code', key);
                throw key;
            }
            return result.blob;
        } catch (error) {
            if (typeof error === 'string' && error.indexOf(DEVELOPER_ERROR_PREFIX) === 0) {
                throw error;
            }
            const key = wireGuardErrorKey(error);
            this.logger.warn('Unable to load WireGuard QR code', key);
            throw key;
        }
    }

    resetWireGuard(): Promise<ApiResponse<WireGuardServerStatus>> {
        return this.api.post<WireGuardServerStatus>(
            DEVELOPER_WIREGUARD_RESET_PATH,
            {},
            { timeoutMs: WIREGUARD_MODE_TIMEOUT_MS }
        ).then((response) => ({
            ...response,
            data: response.data && typeof response.data === 'object'
                ? response.data
                : {} as WireGuardServerStatus
        })).catch((error) => this.wireGuardFail(error, 'Unable to reset WireGuard data'));
    }

    getWireGuardProviderStatus(): Promise<ApiResponse<WireGuardProviderStatus>> {
        return this.api.get<unknown>(
            DEVELOPER_WIREGUARD_PROVIDER_STATUS_PATH,
            { timeoutMs: WIREGUARD_PROVIDER_STATUS_TIMEOUT_MS }
        ).then((response) => ({
            ...response,
            data: normalizeWireGuardProviderStatus(response.data)
        })).catch((error) => this.wireGuardProviderFail(error, 'Unable to load WireGuard provider status'));
    }

    getWireGuardProviderProfiles(): Promise<ApiResponse<WireGuardProviderProfile[]>> {
        return this.api.get<unknown>(
            DEVELOPER_WIREGUARD_PROVIDER_PROFILES_PATH,
            { timeoutMs: WIREGUARD_PROVIDER_STATUS_TIMEOUT_MS }
        ).then((response) => ({
            ...response,
            data: Array.isArray(response.data)
                ? response.data.map(normalizeWireGuardProviderProfile)
                : []
        })).catch((error) => this.wireGuardProviderFail(error, 'Unable to load WireGuard provider profiles'));
    }

    getWireGuardProviderProfile(profileId: number): Promise<ApiResponse<WireGuardProviderProfile>> {
        if (!Number.isInteger(profileId) || profileId <= 0) {
            return Promise.reject(PROVIDER_KEY_PREFIX + 'ERROR.INVALID_REQUEST');
        }
        return this.api.get<unknown>(
            this.wireGuardProviderProfilePath(profileId),
            { timeoutMs: WIREGUARD_PROVIDER_STATUS_TIMEOUT_MS }
        ).then((response) => ({
            ...response,
            data: normalizeWireGuardProviderProfile(response.data)
        })).catch((error) => this.wireGuardProviderFail(error, 'Unable to load WireGuard provider profile'));
    }

    createWireGuardProviderProfile(
        input: WireGuardProviderProfileInput
    ): Promise<ApiResponse<WireGuardProviderProfile>> {
        return this.api.post<unknown>(
            DEVELOPER_WIREGUARD_PROVIDER_PROFILES_PATH,
            input,
            { timeoutMs: WIREGUARD_PROVIDER_SWITCH_TIMEOUT_MS }
        ).then((response) => ({
            ...response,
            data: normalizeWireGuardProviderProfile(response.data)
        })).catch((error) => this.wireGuardProviderFail(error, 'Unable to create WireGuard provider profile'));
    }

    updateWireGuardProviderProfile(
        profileId: number,
        input: WireGuardProviderProfileInput
    ): Promise<ApiResponse<WireGuardProviderProfile>> {
        if (!Number.isInteger(profileId) || profileId <= 0) {
            return Promise.reject(PROVIDER_KEY_PREFIX + 'ERROR.INVALID_REQUEST');
        }
        return this.api.put<unknown>(
            this.wireGuardProviderProfilePath(profileId),
            input,
            { timeoutMs: WIREGUARD_PROVIDER_SWITCH_TIMEOUT_MS }
        ).then((response) => ({
            ...response,
            data: normalizeWireGuardProviderProfile(response.data)
        })).catch((error) => this.wireGuardProviderFail(error, 'Unable to update WireGuard provider profile'));
    }

    deleteWireGuardProviderProfile(profileId: number): Promise<ApiResponse<unknown>> {
        if (!Number.isInteger(profileId) || profileId <= 0) {
            return Promise.reject(PROVIDER_KEY_PREFIX + 'ERROR.INVALID_REQUEST');
        }
        return this.api.delete<unknown>(
            this.wireGuardProviderProfilePath(profileId),
            { timeoutMs: WIREGUARD_PROVIDER_ACTION_TIMEOUT_MS }
        ).catch((error) => this.wireGuardProviderFail(error, 'Unable to delete WireGuard provider profile'));
    }

    getWireGuardProviderRouting(profileId: number): Promise<ApiResponse<WireGuardProviderRoutingView>> {
        if (!Number.isInteger(profileId) || profileId <= 0) {
            return Promise.reject(PROVIDER_KEY_PREFIX + 'ERROR.INVALID_REQUEST');
        }
        return this.api.get<unknown>(
            this.wireGuardProviderProfilePath(profileId) + '/routing',
            { timeoutMs: WIREGUARD_PROVIDER_STATUS_TIMEOUT_MS }
        ).then((response) => ({
            ...response,
            data: normalizeWireGuardProviderRoutingView(response.data, profileId)
        })).catch((error) => this.wireGuardProviderFail(error, 'Unable to load WireGuard provider routing'));
    }

    updateWireGuardProviderRouting(
        profileId: number,
        routingMode: WireGuardProviderRoutingMode | string,
        customAllowedIps: string[] = []
    ): Promise<ApiResponse<WireGuardProviderRoutingView>> {
        if (!Number.isInteger(profileId) || profileId <= 0) {
            return Promise.reject(PROVIDER_KEY_PREFIX + 'ERROR.INVALID_REQUEST');
        }
        const mode = parseWireGuardProviderRoutingMode(routingMode);
        if (!mode) {
            return Promise.reject(PROVIDER_KEY_PREFIX + 'ERROR.INVALID_ROUTING');
        }
        let normalizedEntries: string[] = [];
        if (mode === 'CUSTOM') {
            const validation = validateWireGuardProviderCustomRoutes(customAllowedIps);
            if (!validation.ok) {
                return Promise.reject(PROVIDER_KEY_PREFIX + 'ERROR.INVALID_ROUTING');
            }
            normalizedEntries = validation.entries;
        } else if (Array.isArray(customAllowedIps) && customAllowedIps.length > 0) {
            return Promise.reject(PROVIDER_KEY_PREFIX + 'ERROR.INVALID_ROUTING');
        }
        return this.api.put<unknown>(
            this.wireGuardProviderProfilePath(profileId) + '/routing',
            { routingMode: mode, customAllowedIps: normalizedEntries },
            { timeoutMs: WIREGUARD_PROVIDER_SWITCH_TIMEOUT_MS }
        ).then((response) => ({
            ...response,
            data: normalizeWireGuardProviderRoutingView(response.data, profileId)
        })).catch((error) => this.wireGuardProviderFail(error, 'Unable to update WireGuard provider routing'));
    }

    setWireGuardProviderDevices(
        profileId: number,
        deviceIds: string[],
        force: boolean = false
    ): Promise<ApiResponse<WireGuardProviderProfile>> {
        if (!Number.isInteger(profileId) || profileId <= 0) {
            return Promise.reject(PROVIDER_KEY_PREFIX + 'ERROR.INVALID_REQUEST');
        }
        const ids = Array.isArray(deviceIds)
            ? deviceIds.filter((entry): entry is string => typeof entry === 'string')
            : [];
        return this.api.put<unknown>(
            this.wireGuardProviderProfilePath(profileId) + '/devices',
            { deviceIds: ids, force: force === true },
            { timeoutMs: WIREGUARD_PROVIDER_ACTION_TIMEOUT_MS }
        ).then((response) => ({
            ...response,
            data: normalizeWireGuardProviderProfile(response.data)
        })).catch((error) => this.wireGuardProviderFail(error, 'Unable to update WireGuard provider devices'));
    }

    setWireGuardProviderEnabled(
        profileId: number,
        enabled: boolean
    ): Promise<ApiResponse<WireGuardProviderStatus>> {
        if (!Number.isInteger(profileId) || profileId <= 0) {
            return Promise.reject(PROVIDER_KEY_PREFIX + 'ERROR.INVALID_REQUEST');
        }
        return this.api.put<unknown>(
            this.wireGuardProviderProfilePath(profileId) + '/enabled',
            { enabled: enabled === true },
            { timeoutMs: enabled === true
                ? WIREGUARD_PROVIDER_SWITCH_TIMEOUT_MS
                : WIREGUARD_PROVIDER_ACTION_TIMEOUT_MS }
        ).then((response) => ({
            ...response,
            data: normalizeWireGuardProviderStatus(response.data)
        })).catch((error) => this.wireGuardProviderFail(error, 'Unable to update WireGuard provider state'));
    }

    getWireGuardProviderPreflight(profileId?: number | null): Promise<ApiResponse<WireGuardProviderPreflightReport>> {
        let path = DEVELOPER_WIREGUARD_PROVIDER_PREFLIGHT_PATH;
        if (typeof profileId === 'number' && Number.isInteger(profileId) && profileId > 0) {
            path += '?profileId=' + profileId;
        }
        return this.api.get<unknown>(path, { timeoutMs: WIREGUARD_PROVIDER_PREFLIGHT_TIMEOUT_MS })
            .then((response) => ({
                ...response,
                data: normalizeWireGuardProviderPreflightReport(response.data)
            })).catch((error) => this.wireGuardProviderFail(error, 'Unable to run WireGuard provider preflight'));
    }

    importWireGuardProviderConf(
        conf: string,
        name: string,
        commit: boolean
    ): Promise<ApiResponse<WireGuardProviderImportResult>> {
        if (typeof conf !== 'string' || conf.length === 0) {
            return Promise.reject(PROVIDER_KEY_PREFIX + 'ERROR.INVALID_REQUEST');
        }
        if (wireGuardProviderTextBytes(conf) > WIREGUARD_PROVIDER_MAX_BODY_BYTES) {
            return Promise.reject(PROVIDER_KEY_PREFIX + 'ERROR.BODY_TOO_LARGE');
        }
        const query: string[] = [];
        if (commit === true) {
            query.push('commit=true');
        }
        if (typeof name === 'string' && name.trim().length > 0) {
            query.push('name=' + encodeURIComponent(name.trim()));
        }
        const path = DEVELOPER_WIREGUARD_PROVIDER_IMPORT_PATH + (query.length > 0 ? '?' + query.join('&') : '');
        return this.api.post<unknown>(
            path,
            conf,
            {
                headers: { 'Content-Type': 'text/plain; charset=utf-8' },
                timeoutMs: commit === true
                    ? WIREGUARD_PROVIDER_SWITCH_TIMEOUT_MS
                    : WIREGUARD_PROVIDER_PREFLIGHT_TIMEOUT_MS
            }
        ).then((response) => ({
            ...response,
            data: normalizeWireGuardProviderImportResult(response.data)
        })).catch((error) => {
            // Invalid /conf previews are returned as HTTP 400 with the import
            // result envelope (valid=false, errors, warnings, preview).
            if (error instanceof ApiError && error.status === 400 && error.data
                && typeof error.data === 'object' && !Array.isArray(error.data)) {
                const record = error.data as Record<string, unknown>;
                if ('valid' in record || Array.isArray(record.errors)) {
                    return {
                        data: normalizeWireGuardProviderImportResult(record),
                        status: 400,
                        statusText: error.statusText || 'Bad Request',
                        headers: new Headers()
                    };
                }
            }
            return this.wireGuardProviderFail(error, 'Unable to import WireGuard provider configuration');
        });
    }

    generateWireGuardProviderKeypair(
        profileId: number,
        confirm: boolean = false
    ): Promise<ApiResponse<WireGuardProviderKeypairResponse>> {
        if (!Number.isInteger(profileId) || profileId <= 0) {
            return Promise.reject(PROVIDER_KEY_PREFIX + 'ERROR.INVALID_REQUEST');
        }
        const path = this.wireGuardProviderProfilePath(profileId) + '/keypair'
            + (confirm === true ? '?confirm=true' : '');
        return this.api.post<unknown>(path, {}, { timeoutMs: WIREGUARD_PROVIDER_ACTION_TIMEOUT_MS })
            .then((response) => ({
                ...response,
                data: normalizeWireGuardProviderKeypairResponse(response.data, profileId)
            })).catch((error) => this.wireGuardProviderFail(error, 'Unable to generate WireGuard provider key pair'));
    }

    resetWireGuardProvider(): Promise<ApiResponse<WireGuardProviderStatus>> {
        return this.api.post<unknown>(
            DEVELOPER_WIREGUARD_PROVIDER_RESET_PATH,
            {},
            { timeoutMs: WIREGUARD_PROVIDER_SWITCH_TIMEOUT_MS }
        ).then((response) => ({
            ...response,
            data: normalizeWireGuardProviderStatus(response.data)
        })).catch((error) => this.wireGuardProviderFail(error, 'Unable to reset WireGuard provider data'));
    }

    getWireGuardProviderClientConfig(profileId: number): Promise<ApiResponse<WireGuardProviderClientConfigView>> {
        if (!Number.isInteger(profileId) || profileId <= 0) {
            return Promise.reject(PROVIDER_KEY_PREFIX + 'ERROR.INVALID_REQUEST');
        }
        return this.api.get<unknown>(
            this.wireGuardProviderProfilePath(profileId) + '/client-config',
            { timeoutMs: WIREGUARD_PROVIDER_EXPORT_TIMEOUT_MS }
        ).then((response) => ({
            ...response,
            data: normalizeWireGuardProviderClientConfig(response.data, profileId)
        })).catch((error) => this.wireGuardProviderFail(error, 'Unable to load WireGuard provider client configuration'));
    }

    async getWireGuardProviderQrCode(
        profileId: number
    ): Promise<{ blob: Blob; filename: string; contentType: string }> {
        if (!Number.isInteger(profileId) || profileId <= 0) {
            throw PROVIDER_KEY_PREFIX + 'ERROR.INVALID_REQUEST';
        }
        const path = this.wireGuardProviderProfilePath(profileId) + '/qrcode';
        try {
            const result = await this.api.downloadBlob(path, WIREGUARD_PROVIDER_EXPORT_TIMEOUT_MS);
            const contentType = (result.contentType || '').toLowerCase();
            if (!contentType.startsWith('image/png') || !result.blob || result.blob.size === 0) {
                const key = DEVELOPER_ERROR_PREFIX + 'WIREGUARD_PROVIDER_CLIENT_CONFIG_UNAVAILABLE';
                this.logger.warn('Unable to load WireGuard provider QR code', key);
                throw key;
            }
            const disposition = result.response && result.response.headers
                && typeof result.response.headers.get === 'function'
                ? result.response.headers.get('Content-Disposition')
                : null;
            const filename = extractFilename(disposition, 'wireguard-provider-' + profileId + '.png');
            return { blob: result.blob, filename, contentType: result.contentType };
        } catch (error) {
            if (typeof error === 'string' && error.indexOf(DEVELOPER_ERROR_PREFIX) === 0) {
                throw error;
            }
            if (typeof error === 'string' && error.indexOf(PROVIDER_KEY_PREFIX) === 0) {
                throw error;
            }
            const key = wireGuardProviderErrorKey(error);
            this.logger.warn('Unable to load WireGuard provider QR code', key);
            throw key;
        }
    }

    private wireGuardProviderProfilePath(profileId: number): string {
        return DEVELOPER_WIREGUARD_PROVIDER_PROFILES_PATH + '/' + profileId;
    }

    private wireGuardProviderFail(error: unknown, message: string): never {
        const key = wireGuardProviderErrorKey(error);
        this.logger.warn(message, key);
        throw error;
    }

    getConsoleTicket(): Promise<ApiResponse<DeveloperConsoleTicket>> {
        return this.api.post<DeveloperConsoleTicket>(
            DEVELOPER_CONSOLE_TICKET_PATH,
            {},
            { timeoutMs: ACTION_TIMEOUT_MS }
        ).then((response) => {
            const raw = response.data;
            const ticket = raw && typeof raw.ticket === 'string' ? raw.ticket : '';
            if (ticket.length === 0) {
                return Promise.reject(DEVELOPER_ERROR_PREFIX + 'INVALID_RESPONSE');
            }
            return {
                ...response,
                data: {
                    ticket,
                    expiresInSeconds: typeof raw.expiresInSeconds === 'number' && Number.isFinite(raw.expiresInSeconds)
                        ? raw.expiresInSeconds
                        : 30
                }
            };
        }).catch((error) => this.fail(error, 'Unable to request console ticket'));
    }

    private wireGuardFail(error: unknown, message: string): never {
        const key = wireGuardErrorKey(error);
        this.logger.warn(message, key);
        throw key;
    }

    private runTool(path: string, body: Record<string, string>, message: string): Promise<ApiResponse<string>> {
        return this.api.post<unknown>(path, body, { timeoutMs: TOOLS_TIMEOUT_MS })
            .then((response) => ({
                ...response,
                data: typeof response.data === 'string'
                    ? response.data
                    : response.data === undefined || response.data === null
                        ? ''
                        : String(response.data)
            }))
            .catch((error) => this.fail(error, message));
    }

    private fail(error: unknown, message: string): never {
        const errorKey = developerErrorKey(error);
        this.logger.warn(message, errorKey);
        throw errorKey;
    }

    private applyStatus(status: DeveloperStatus | null | undefined): void {
        const next = status && typeof status === 'object' ? status : {} as DeveloperStatus;
        this.state.active = next.active === true;
        this.state.activatedAt = typeof next.activatedAt === 'number' && Number.isFinite(next.activatedAt)
            ? next.activatedAt
            : null;
        this.state.deviceId = typeof next.deviceId === 'string' ? next.deviceId : null;
        this.state.serverUrl = typeof next.serverUrl === 'string' ? next.serverUrl : null;
        this.state.sshEnabled = next.sshEnabled === true;
        this.state.sshRunning = next.sshRunning === true;
        this.state.rootPasswordSet = next.rootPasswordSet === true;
        this.state.sshKeyCount = typeof next.sshKeyCount === 'number' && Number.isFinite(next.sshKeyCount)
            ? next.sshKeyCount
            : 0;
    }
}

export interface HistoryTotals {
    local: Record<string, number>;
    restored: Record<string, number>;
    total: Record<string, number>;
    sources: number;
    legacy: number;
}
