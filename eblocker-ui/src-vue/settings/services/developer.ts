import { reactive } from 'vue';
import { ApiError, type ApiResponse } from '../../shared/api/http';
import type { AdminApiClient } from './AdminApi';
import type { Logger } from '../logger';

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
export const DEVELOPER_WIREGUARD_RESET_PATH = DEVELOPER_WIREGUARD_BASE_PATH + '/reset';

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
    deviceId?: string | null;
    allowLanAccess?: boolean;
    tunnelMode?: string;
    customAllowedIps?: string[];
    resolvedAllowedIps?: string[];
}

export interface WireGuardPeerRoutingRequest {
    tunnelMode: WireGuardTunnelMode;
    customAllowedIps: string[];
}

export interface WireGuardClientConfiguration {
    peerId?: number;
    configuration: string;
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
    wireguardinvalidmode: 'WIREGUARD_INVALID_MODE',
    wireguardinvalidendpoint: 'WIREGUARD_INVALID_ENDPOINT',
    wireguardinvalidpeername: 'WIREGUARD_INVALID_PEER_NAME',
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
    wireguardmodeswitchfailed: 'WIREGUARD_MODE_SWITCH_FAILED'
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
    'endpoint_invalid'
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
    | 'ipv4Required';

export interface WireGuardRouteValidationResult {
    ok: boolean;
    entries: string[];
    reason?: WireGuardRouteValidationReason;
    params?: Record<string, unknown>;
}

/*
 * UX mirror of WireGuardCustomRouteValidator.validateAndNormalize for
 * CUSTOM routing: mixed IPv4/IPv6 CIDRs, canonical network form,
 * stable-order deduplication, at most 64 entries and 4096 input characters,
 * and at least one IPv4 CIDR in Phase 2a. The backend remains authoritative.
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
    let hasIpv4 = false;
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
        if (normalized.indexOf('.') >= 0) {
            hasIpv4 = true;
        }
        if (canonical.indexOf(normalized) === -1) {
            canonical.push(normalized);
        }
    }
    if (canonical.length === 0) {
        return { ok: false, entries: [], reason: 'empty' };
    }
    if (!hasIpv4) {
        return { ok: false, entries: [], reason: 'ipv4Required' };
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

export function isValidWireGuardEndpointHost(host: unknown): boolean {
    if (typeof host !== 'string') {
        return false;
    }
    const value = host.trim();
    if (value.length === 0 || value !== host || value.length > 253) {
        return false;
    }
    if (/[\s:/\\%@?#\[\]]/.test(value)) {
        return false;
    }
    const ipv4 = /^(?:(?:25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(?:25[0-5]|2[0-4]\d|1?\d?\d)$/;
    if (ipv4.test(value)) {
        return true;
    }
    if (/^[\d.]+$/.test(value)) {
        return false;
    }
    const labels = value.split('.');
    return labels.every((label) =>
        label.length >= 1 && label.length <= 63
        && /^[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?$/.test(label));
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
    if (typeof error === 'string' && error.indexOf(DEVELOPER_ERROR_PREFIX) === 0) {
        return error;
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

    createWireGuardPeer(name: string): Promise<ApiResponse<WireGuardPeer>> {
        if (!isValidWireGuardPeerName(name)) {
            return Promise.reject(DEVELOPER_ERROR_PREFIX + 'WIREGUARD_INVALID_PEER_NAME');
        }
        return this.api.post<WireGuardPeer>(
            DEVELOPER_WIREGUARD_PEERS_PATH,
            { name: name.trim() },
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
