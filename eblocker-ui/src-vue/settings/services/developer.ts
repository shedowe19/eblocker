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
    cagenerationfailed: 'CA_GENERATION_FAILED',
    cacheclearfailed: 'CACHE_CLEAR_FAILED'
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

const STATUS_TIMEOUT_MS = 5000;
const ACTIVATE_TIMEOUT_MS = 20000;
const DEACTIVATE_TIMEOUT_MS = 15000;
const ACTION_TIMEOUT_MS = 10000;
const LOGS_TIMEOUT_MS = 15000;
const RESTART_TIMEOUT_MS = 30000;
const TOOLS_TIMEOUT_MS = 30000;
const CERTIFICATE_TIMEOUT_MS = 30000;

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
