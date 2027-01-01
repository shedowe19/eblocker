import type { I18n } from '../../shared/i18n';
import type { AdminApiClient } from './AdminApi';
import type {
    LocalDnsZone,
    LocalDnsZoneRouterSuggestion,
    LocalDnsZoneStats,
    LocalDnsZoneTestRequest,
    LocalDnsZoneTestResult
} from '../types';

export const LOCAL_DNS_ZONES_PATH = '/api/adminconsole/dns/config/local-zones';
export const LOCAL_DNS_ZONES_TEST_PATH = LOCAL_DNS_ZONES_PATH + '/test';
export const LOCAL_DNS_ZONES_STATS_PATH = LOCAL_DNS_ZONES_PATH + '/stats';
export const LOCAL_DNS_ZONES_ROUTER_PATH = LOCAL_DNS_ZONES_PATH + '/router';

export const LOCAL_DNS_ZONE_QUERY_TYPES = [
    'A', 'AAAA', 'SOA', 'SRV', 'TXT', 'CNAME', 'MX', 'NS', 'PTR', 'CAA', 'SVCB', 'HTTPS', 'ANY'
] as const;

export type LocalDnsZoneQueryType = typeof LOCAL_DNS_ZONE_QUERY_TYPES[number];

export interface LocalDnsZoneDraft {
    enabled: boolean;
    zone: string;
    targetAddress: string;
    port: string;
    description: string;
    interfaceName: string;
    allowTor: boolean;
    allowVpn: boolean;
}

export type LocalDnsZoneField = 'zone' | 'targetAddress' | 'port' | 'interfaceName' | 'description' | 'rule';

export interface LocalDnsZoneValidationError {
    index: number;
    field: LocalDnsZoneField;
    code: string;
}

export const LOCAL_DNS_ZONE_RESERVED_LOOPBACK_PORTS = new Set<number>([
    53, 80, 443, 1194, 1344, 3000, 3001, 3002, 3003, 3004,
    3128, 3130, 3132, 3140, 3443, 5300, 5354, 5355, 6379, 7443,
    7777, 9000, 9051, 9053, 12346, 12347
]);

export const LOCAL_DNS_ZONE_ERROR_CODES = [
    'LOCAL_ZONE_INVALID_ZONE',
    'LOCAL_ZONE_DUPLICATE',
    'LOCAL_ZONE_INVALID_TARGET',
    'LOCAL_ZONE_TARGET_NOT_ALLOWED',
    'LOCAL_ZONE_TARGET_OWN_ADDRESS',
    'LOCAL_ZONE_TARGET_LOOPBACK_SERVICE',
    'LOCAL_ZONE_INTERFACE_REQUIRED',
    'LOCAL_ZONE_INTERFACE_NOT_ALLOWED',
    'LOCAL_ZONE_INVALID_INTERFACE',
    'LOCAL_ZONE_INVALID_PORT',
    'LOCAL_ZONE_INVALID_DESCRIPTION',
    'LOCAL_ZONE_INVALID_RULE',
    'LOCAL_ZONE_NOT_FOUND',
    'LOCAL_ZONE_INVALID_QUERY_NAME',
    'LOCAL_ZONE_INVALID_QUERY_TYPE',
    'LOCAL_ZONE_INVALID_REQUEST',
    'LOCAL_ZONE_ROUTER_UNAVAILABLE'
] as const;

const INTERFACE_PATTERN = /^[A-Za-z0-9_.-]{1,15}$/;
const MAX_DESCRIPTION_LENGTH = 200;

interface TargetClassification {
    version: 4 | 6;
    kind: 'private' | 'loopback' | 'ula' | 'link-local';
}

function parseIpv4Octets(value: string): number[] | null {
    if (!/^\d{1,3}(\.\d{1,3}){3}$/.test(value)) {
        return null;
    }
    const parts = value.split('.').map((part) => Number(part));
    if (parts.some((part) => !Number.isInteger(part) || part < 0 || part > 255)) {
        return null;
    }
    return parts;
}

function parseIpv6Groups(raw: string): number[] | null {
    if (!raw || !raw.includes(':') || /[\[\]%\s/]/.test(raw)) {
        return null;
    }
    let value = raw;
    if (value.includes('.')) {
        const lastColon = value.lastIndexOf(':');
        if (lastColon === -1) {
            return null;
        }
        const ipv4 = parseIpv4Octets(value.slice(lastColon + 1));
        if (!ipv4) {
            return null;
        }
        const first = ((ipv4[0] << 8) | ipv4[1]).toString(16);
        const second = ((ipv4[2] << 8) | ipv4[3]).toString(16);
        value = value.slice(0, lastColon) + ':' + first + ':' + second;
    }
    const doubleIndex = value.indexOf('::');
    if (doubleIndex !== -1 && value.indexOf('::', doubleIndex + 2) !== -1) {
        return null;
    }
    const parseGroups = (part: string): number[] | null => {
        if (part === '') {
            return [];
        }
        const groups: number[] = [];
        for (const group of part.split(':')) {
            if (!/^[0-9a-fA-F]{1,4}$/.test(group)) {
                return null;
            }
            groups.push(parseInt(group, 16));
        }
        return groups;
    };
    if (doubleIndex === -1) {
        const groups = parseGroups(value);
        return groups && groups.length === 8 ? groups : null;
    }
    const left = parseGroups(value.slice(0, doubleIndex));
    const right = parseGroups(value.slice(doubleIndex + 2));
    if (!left || !right || left.length + right.length >= 8) {
        // '::' must stand for at least one zero group.
        return null;
    }
    const missing = 8 - left.length - right.length;
    return [...left, ...new Array<number>(missing).fill(0), ...right];
}

function isIpv4MappedIpv6(groups: number[]): boolean {
    return groups.length === 8
        && groups[0] === 0 && groups[1] === 0 && groups[2] === 0
        && groups[3] === 0 && groups[4] === 0 && groups[5] === 0xffff;
}

function isIpv6Loopback(groups: number[]): boolean {
    return groups.length === 8
        && groups[0] === 0 && groups[1] === 0 && groups[2] === 0
        && groups[3] === 0 && groups[4] === 0 && groups[5] === 0
        && groups[6] === 0 && groups[7] === 1;
}

export function classifyLocalDnsZoneTarget(raw: string): { classification?: TargetClassification; errorCode?: string } {
    const target = String(raw ?? '').trim();
    if (!target || /[\[\]%\s]/.test(target)) {
        return { errorCode: 'LOCAL_ZONE_INVALID_TARGET' };
    }
    if (target.includes(':')) {
        const groups = parseIpv6Groups(target);
        if (!groups || isIpv4MappedIpv6(groups)) {
            return { errorCode: 'LOCAL_ZONE_INVALID_TARGET' };
        }
        if (isIpv6Loopback(groups)) {
            return { classification: { version: 6, kind: 'loopback' } };
        }
        if ((groups[0] & 0xffc0) === 0xfe80) {
            return { classification: { version: 6, kind: 'link-local' } };
        }
        if ((groups[0] & 0xfe00) === 0xfc00) {
            return { classification: { version: 6, kind: 'ula' } };
        }
        return { errorCode: 'LOCAL_ZONE_TARGET_NOT_ALLOWED' };
    }
    const octets = parseIpv4Octets(target);
    if (!octets) {
        return { errorCode: 'LOCAL_ZONE_INVALID_TARGET' };
    }
    if (octets[0] === 127) {
        return { classification: { version: 4, kind: 'loopback' } };
    }
    if (octets[0] === 10
        || (octets[0] === 172 && octets[1] >= 16 && octets[1] <= 31)
        || (octets[0] === 192 && octets[1] === 168)) {
        return { classification: { version: 4, kind: 'private' } };
    }
    return { errorCode: 'LOCAL_ZONE_TARGET_NOT_ALLOWED' };
}

export function isIpv6LinkLocalTarget(raw: string): boolean {
    const result = classifyLocalDnsZoneTarget(raw);
    return result.classification?.version === 6 && result.classification.kind === 'link-local';
}

export function normalizeLocalDnsZoneName(raw: string): string | null {
    if (typeof raw !== 'string') {
        return null;
    }
    const input = raw.trim();
    if (!input || input === '.' || input.includes('*') || /[\s\u0000-\u001f\u007f]/.test(input)) {
        return null;
    }
    let name = input.toLowerCase();
    if (name.startsWith('.')) {
        return null;
    }
    if (name.endsWith('.')) {
        name = name.slice(0, -1);
    }
    if (!name || name.endsWith('.')) {
        return null;
    }
    if (name.length > 253) {
        return null;
    }
    for (const label of name.split('.')) {
        if (label.length === 0 || label.length > 63) {
            return null;
        }
        if (!/^[a-z0-9]([a-z0-9-]*[a-z0-9])?$/.test(label)) {
            return null;
        }
    }
    return name + '.';
}

export function localDnsZoneLookupKey(zone: string | null | undefined): string {
    const raw = String(zone ?? '');
    const normalized = normalizeLocalDnsZoneName(raw);
    if (normalized) {
        return normalized;
    }
    return raw.trim().toLowerCase().replace(/\.$/, '');
}

export function displayLocalDnsZoneName(zone: string | null | undefined): string {
    const text = String(zone ?? '').trim();
    if (text.length > 1 && text.endsWith('.')) {
        return text.slice(0, -1);
    }
    return text;
}

export function parseLocalDnsZonePort(value: string | number | null | undefined): number | null {
    const text = typeof value === 'number' ? String(value) : String(value ?? '').trim();
    if (!/^\d+$/.test(text)) {
        return null;
    }
    const port = Number(text);
    if (!Number.isInteger(port) || port < 1 || port > 65535) {
        return null;
    }
    return port;
}

export function validateLocalDnsZoneRules(rules: LocalDnsZoneDraft[]): LocalDnsZoneValidationError[] {
    const errors: LocalDnsZoneValidationError[] = [];
    const normalizedZones: Array<{ index: number; zone: string }> = [];

    rules.forEach((rule, index) => {
        const normalizedZone = normalizeLocalDnsZoneName(rule.zone);
        if (!normalizedZone) {
            errors.push({ index, field: 'zone', code: 'LOCAL_ZONE_INVALID_ZONE' });
        } else {
            normalizedZones.push({ index, zone: normalizedZone });
        }

        const port = parseLocalDnsZonePort(rule.port);
        if (port === null) {
            errors.push({ index, field: 'port', code: 'LOCAL_ZONE_INVALID_PORT' });
        }

        const target = classifyLocalDnsZoneTarget(rule.targetAddress);
        if (target.errorCode) {
            errors.push({ index, field: 'targetAddress', code: target.errorCode });
        } else if (target.classification) {
            if (target.classification.kind === 'loopback'
                && port !== null
                && LOCAL_DNS_ZONE_RESERVED_LOOPBACK_PORTS.has(port)) {
                errors.push({ index, field: 'targetAddress', code: 'LOCAL_ZONE_TARGET_LOOPBACK_SERVICE' });
            }
            const linkLocal = target.classification.version === 6 && target.classification.kind === 'link-local';
            const interfaceName = String(rule.interfaceName ?? '').trim();
            if (linkLocal) {
                if (!interfaceName) {
                    errors.push({ index, field: 'interfaceName', code: 'LOCAL_ZONE_INTERFACE_REQUIRED' });
                } else if (!INTERFACE_PATTERN.test(interfaceName)) {
                    errors.push({ index, field: 'interfaceName', code: 'LOCAL_ZONE_INVALID_INTERFACE' });
                }
            } else if (interfaceName) {
                errors.push({ index, field: 'interfaceName', code: 'LOCAL_ZONE_INTERFACE_NOT_ALLOWED' });
            }
        }

        const description = String(rule.description ?? '');
        if (description.length > 0
            && (description.length > MAX_DESCRIPTION_LENGTH || /[\u0000-\u001f\u007f]/.test(description))) {
            errors.push({ index, field: 'description', code: 'LOCAL_ZONE_INVALID_DESCRIPTION' });
        }
    });

    const counts = new Map<string, number>();
    normalizedZones.forEach(({ zone }) => {
        counts.set(zone, (counts.get(zone) ?? 0) + 1);
    });
    normalizedZones.forEach(({ index, zone }) => {
        if ((counts.get(zone) ?? 0) > 1) {
            errors.push({ index, field: 'zone', code: 'LOCAL_ZONE_DUPLICATE' });
        }
    });

    return errors;
}

export function buildLocalDnsZonePayload(rules: LocalDnsZoneDraft[]): LocalDnsZone[] {
    return rules.map((rule) => {
        const rawDescription = String(rule.description ?? '');
        const description = rawDescription.trim().length > 0 ? rawDescription : null;
        const rawInterface = String(rule.interfaceName ?? '').trim();
        const interfaceName = rawInterface && isIpv6LinkLocalTarget(rule.targetAddress) ? rawInterface : null;
        return {
            enabled: rule.enabled === true,
            zone: normalizeLocalDnsZoneName(String(rule.zone ?? '')) ?? String(rule.zone ?? '').trim(),
            targetAddress: String(rule.targetAddress ?? '').trim(),
            port: parseLocalDnsZonePort(rule.port) ?? 0,
            description,
            interfaceName,
            allowTor: rule.allowTor === true,
            allowVpn: rule.allowVpn === true
        };
    });
}

export function toLocalDnsZoneDraft(zone: LocalDnsZone): LocalDnsZoneDraft {
    return {
        enabled: zone.enabled === true,
        zone: displayLocalDnsZoneName(zone.zone),
        targetAddress: zone.targetAddress ?? '',
        port: typeof zone.port === 'number' && Number.isFinite(zone.port) ? String(zone.port) : '53',
        description: zone.description ?? '',
        interfaceName: zone.interfaceName ?? '',
        allowTor: zone.allowTor === true,
        allowVpn: zone.allowVpn === true
    };
}

export function defaultTestQueryName(zone: string): string {
    const normalized = normalizeLocalDnsZoneName(zone);
    if (normalized) {
        return 'testgeraet.' + normalized.slice(0, -1);
    }
    const raw = String(zone ?? '').trim().toLowerCase().replace(/\.$/, '');
    return raw ? 'testgeraet.' + raw : '';
}

export function localDnsZoneErrorKey(code: string): string | null {
    return (LOCAL_DNS_ZONE_ERROR_CODES as readonly string[]).includes(code)
        ? 'ADMINCONSOLE.DNS_LOCAL_ZONES.ERROR.' + code
        : null;
}

function extractRawError(error: unknown): string {
    if (typeof error === 'string') {
        return error;
    }
    if (error && typeof error === 'object') {
        const record = error as Record<string, unknown>;
        if (record.data !== undefined) {
            const fromData = extractRawError(record.data);
            if (fromData) {
                return fromData;
            }
        }
        for (const key of ['message', 'error', 'detail']) {
            if (typeof record[key] === 'string' && record[key]) {
                return record[key] as string;
            }
        }
    }
    return '';
}

export function parseLocalDnsZoneError(error: unknown): { code: string; detail: string } {
    const text = extractRawError(error).trim();
    if (!text) {
        return { code: '', detail: '' };
    }
    const match = /^([A-Z][A-Z0-9_]+)(?::\s*([\s\S]*))?$/.exec(text);
    if (match) {
        return { code: match[1], detail: (match[2] || '').trim() };
    }
    return { code: '', detail: text };
}

export function localDnsZoneErrorText(i18n: I18n, error: unknown, fallbackKey?: string): string {
    const { code, detail } = parseLocalDnsZoneError(error);
    const key = code ? localDnsZoneErrorKey(code) : null;
    if (key && i18n.has(key)) {
        return i18n.t(key);
    }
    if (code) {
        const base = i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.ERROR.UNKNOWN', { code });
        return detail ? base + ': ' + detail : base;
    }
    if (fallbackKey && i18n.has(fallbackKey)) {
        const base = i18n.t(fallbackKey);
        return detail ? base + ': ' + detail : base;
    }
    return detail || i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.ERROR.UNKNOWN', { code: '?' });
}

export function localDnsZoneErrorTextFromCode(i18n: I18n, code: string, detail: string = ''): string {
    const key = localDnsZoneErrorKey(code);
    if (key && i18n.has(key)) {
        return i18n.t(key);
    }
    const base = i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.ERROR.UNKNOWN', { code: code || '?' });
    return detail ? base + ': ' + detail : base;
}

const TEST_ERROR_KEYS: Record<string, string> = {
    timeout: 'ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ERROR_CODES.TIMEOUT',
    unreachable: 'ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ERROR_CODES.UNREACHABLE',
    invalid_response: 'ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ERROR_CODES.INVALID_RESPONSE',
    'invalid response': 'ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ERROR_CODES.INVALID_RESPONSE',
    interface_not_found: 'ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ERROR_CODES.INTERFACE_NOT_FOUND',
    servfail: 'ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ERROR_CODES.SERVFAIL',
    refused: 'ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ERROR_CODES.REFUSED',
    'upstream failure': 'ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ERROR_CODES.UPSTREAM_FAILURE',
    'filter failure': 'ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ERROR_CODES.FILTER_FAILURE',
    'concurrency limit exceeded': 'ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ERROR_CODES.CONCURRENCY_LIMIT_EXCEEDED',
    'response write failed': 'ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ERROR_CODES.RESPONSE_WRITE_FAILED',
    'cname chain too long': 'ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ERROR_CODES.CNAME_CHAIN_TOO_LONG',
    'cname loop detected': 'ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ERROR_CODES.CNAME_LOOP_DETECTED',
    'cname target denied in current profile': 'ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ERROR_CODES.CNAME_TARGET_DENIED',
    'domain filter unavailable': 'ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ERROR_CODES.DOMAIN_FILTER_UNAVAILABLE',
    'no downstream resolver configured': 'ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ERROR_CODES.NO_DOWNSTREAM_RESOLVER',
    'downstream resolver produced no response': 'ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ERROR_CODES.DOWNSTREAM_RESOLVER_NO_RESPONSE'
};

const EXTERNAL_CNAME_RESOLUTION_PATTERN = /^external cname target resolution returned\s+(.+)$/i;
const DOWNSTREAM_RESOLVER_RETURNED_PATTERN = /^downstream resolver returned\s+(.+)$/i;

export function localDnsZoneTestErrorText(i18n: I18n, code: string | null | undefined): string {
    const value = String(code ?? '').trim();
    if (!value) {
        return '';
    }
    const normalized = value.toLowerCase();
    const key = TEST_ERROR_KEYS[normalized];
    if (key && i18n.has(key)) {
        return i18n.t(key);
    }
    const externalCname = EXTERNAL_CNAME_RESOLUTION_PATTERN.exec(value);
    if (externalCname) {
        return i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ERROR_CODES.EXTERNAL_CNAME_RESOLUTION', {
            rcode: externalCname[1].trim()
        });
    }
    const downstream = DOWNSTREAM_RESOLVER_RETURNED_PATTERN.exec(value);
    if (downstream) {
        return i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ERROR_CODES.DOWNSTREAM_RESOLVER_RETURNED', {
            rcode: downstream[1].trim()
        });
    }
    return i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.ERROR_CODES.UNKNOWN', { code: value });
}

const TEST_STATUS_NAMES = ['ok', 'nodata', 'nxdomain', 'servfail', 'refused', 'error', 'timeout', 'unreachable'];

export function localDnsZoneTestStatusText(i18n: I18n, status: string | null | undefined): string {
    const normalized = String(status ?? '').trim().toLowerCase();
    if (normalized && TEST_STATUS_NAMES.includes(normalized)) {
        return i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.STATUS_VALUES.' + normalized.toUpperCase());
    }
    return i18n.t('ADMINCONSOLE.DNS_LOCAL_ZONES.TEST.STATUS_VALUES.UNKNOWN', { status: status || '?' });
}

export function formatLocalDnsZoneLatency(latencyMs: number, locale: string): string {
    if (!Number.isFinite(latencyMs)) {
        return '-';
    }
    const rounded = Math.round(latencyMs * 10) / 10;
    const text = locale === 'de' ? String(rounded).replace('.', ',') : String(rounded);
    return text + ' ms';
}

export class LocalDnsZonesService {
    constructor(private readonly api: AdminApiClient) {}

    loadLocalDnsZones(): Promise<LocalDnsZone[]> {
        return this.api.get<LocalDnsZone[]>(LOCAL_DNS_ZONES_PATH).then((response) => {
            return Array.isArray(response.data) ? response.data : [];
        });
    }

    saveLocalDnsZones(zones: LocalDnsZone[]): Promise<LocalDnsZone[]> {
        return this.api.put<LocalDnsZone[]>(LOCAL_DNS_ZONES_PATH, zones).then((response) => {
            return Array.isArray(response.data) ? response.data : [];
        });
    }

    testLocalDnsZone(request: LocalDnsZoneTestRequest): Promise<LocalDnsZoneTestResult> {
        return this.api.post<LocalDnsZoneTestResult>(LOCAL_DNS_ZONES_TEST_PATH, request).then((response) => {
            return response.data || { success: false, status: 'error', error: 'invalid_response' };
        });
    }

    loadLocalDnsZoneStats(): Promise<LocalDnsZoneStats[]> {
        return this.api.get<LocalDnsZoneStats[]>(LOCAL_DNS_ZONES_STATS_PATH).then((response) => {
            return Array.isArray(response.data) ? response.data : [];
        });
    }

    loadLocalDnsZoneRouter(): Promise<LocalDnsZoneRouterSuggestion> {
        return this.api.get<LocalDnsZoneRouterSuggestion>(LOCAL_DNS_ZONES_ROUTER_PATH).then((response) => {
            return response.data || { available: false, address: null, port: 53, error: null };
        });
    }
}
