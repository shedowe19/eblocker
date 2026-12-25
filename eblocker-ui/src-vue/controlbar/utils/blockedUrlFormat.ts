/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */

export const MASKED_VALUE = '••••';
export const MAX_DISPLAY_VALUE_LENGTH = 120;
export const MAX_NESTED_LEVELS = 2;

export interface BlockedUrlParam {
    name: string;
    hasValue: boolean;
    value: string;
    fullValue: string;
    masked: boolean;
    truncated: boolean;
    nested?: BlockedUrlStructure;
}

export interface BlockedUrlFragment {
    text: string;
    fullText: string;
    truncated: boolean;
    params: BlockedUrlParam[];
}

export interface BlockedUrlStructure {
    scheme: string;
    host: string;
    port: string;
    origin: string;
    path: string;
    fullPath: string;
    pathTruncated: boolean;
    query: BlockedUrlParam[];
    fragment?: BlockedUrlFragment;
}

const SENSITIVE_NAME_EXACT = new Set([
    'key',
    'apikey',
    'token',
    'auth',
    'authorization',
    'session',
    'sessionid',
    'sid',
    'jsessionid',
    'phpsessid',
    'secret',
    'clientsecret',
    'password',
    'passwd',
    'pwd',
    'pass',
    'passphrase',
    'passcode',
    'signature',
    'sig',
    'jwt',
    'bearer',
    'code',
    'authcode',
    'accesscode',
    'verificationcode',
    'codeverifier',
    'pin',
    'otp',
    'cookie',
    'cookies',
    'csrf',
    'xsrf',
    'nonce',
    'credential',
    'credentials',
    'accesstoken',
    'refreshtoken',
    'idtoken',
    'ddapikey',
    'xapikey'
]);

const JWT_GLOBAL_PATTERN = /eyJ[A-Za-z0-9_-]*\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+={0,2}/g;

function normalizeParamName(name: string): string {
    return name.trim().toLowerCase().replace(/[^a-z0-9]/g, '');
}

export function isSensitiveParamName(name: string): boolean {
    const normalized = normalizeParamName(name);
    if (!normalized) {
        return false;
    }
    if (SENSITIVE_NAME_EXACT.has(normalized)) {
        return true;
    }
    if (normalized.includes('token') ||
        normalized.includes('secret') ||
        normalized.includes('password') ||
        normalized.includes('passwd') ||
        normalized.includes('apikey') ||
        normalized.includes('authorization') ||
        normalized.includes('signature') ||
        normalized.includes('credential') ||
        normalized.includes('cookie') ||
        normalized.includes('sessionid') ||
        normalized.includes('jwt') ||
        normalized.includes('bearer') ||
        normalized.includes('nonce') ||
        normalized.includes('authcode') ||
        normalized.startsWith('pwd') ||
        normalized.endsWith('sid') ||
        normalized.endsWith('auth')) {
        return true;
    }
    if (normalized.endsWith('key')) {
        return ['api', 'secret', 'private', 'access', 'signing', 'encrypt', 'auth', 'session', 'client']
            .some((part) => normalized.includes(part));
    }
    return false;
}

export function decodeComponent(value: string): string {
    if (!value.includes('%')) {
        return value;
    }
    try {
        return decodeURIComponent(value);
    } catch {
        return value;
    }
}

function isJwtLike(value: string): boolean {
    const trimmed = value.trim();
    return /^eyJ[A-Za-z0-9_-]*\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+={0,2}$/.test(trimmed);
}

function isLongOpaqueToken(value: string): boolean {
    const candidate = value.trim();
    if (candidate.length < 40) {
        return false;
    }
    if (/^[0-9a-fA-F]+$/.test(candidate)) {
        return true;
    }
    if (/^[A-Za-z0-9+/]+={0,2}$/.test(candidate)) {
        return true;
    }
    if (/^[A-Za-z0-9_-]+={0,2}$/.test(candidate)) {
        return /[A-Z0-9_]/.test(candidate);
    }
    return false;
}

function sanitizeLeafText(value: string): { value: string; masked: boolean } {
    if (isLongOpaqueToken(value)) {
        return { value: MASKED_VALUE, masked: true };
    }
    let result = value;
    let masked = false;
    const bearer = /^(\s*bearer\s+)(\S.*)$/i.exec(result);
    if (bearer && bearer[2].trim().length > 0) {
        result = bearer[1] + MASKED_VALUE;
        masked = true;
    }
    const withoutJwt = result.replace(JWT_GLOBAL_PATTERN, MASKED_VALUE);
    if (withoutJwt !== result) {
        result = withoutJwt;
        masked = true;
    }
    const withoutOpaqueRuns = result.replace(/[A-Za-z0-9+/_=-]{40,}={0,2}/g, (match) => {
        return isLongOpaqueToken(match) ? MASKED_VALUE : match;
    });
    if (withoutOpaqueRuns !== result) {
        result = withoutOpaqueRuns;
        masked = true;
    }
    return { value: result, masked };
}

function truncateValue(value: string, maxLength: number = MAX_DISPLAY_VALUE_LENGTH): { value: string; full: string; truncated: boolean } {
    if (value.length <= maxLength) {
        return { value, full: value, truncated: false };
    }
    return {
        value: value.slice(0, Math.max(0, maxLength - 1)).trimEnd() + '…',
        full: value,
        truncated: true
    };
}

function sanitizePath(decodedPath: string): string {
    if (!decodedPath) {
        return '';
    }
    return decodedPath
        .split('/')
        .map((segment) => segment ? sanitizeLeafText(segment).value : segment)
        .join('/');
}

function splitQueryAndFragment(value: string): { base: string; query: string; fragment: string } {
    let base = value;
    let fragment = '';
    const hashIndex = base.indexOf('#');
    if (hashIndex !== -1) {
        fragment = base.slice(hashIndex + 1);
        base = base.slice(0, hashIndex);
    }
    let query = '';
    const queryIndex = base.indexOf('?');
    if (queryIndex !== -1) {
        query = base.slice(queryIndex + 1);
        base = base.slice(0, queryIndex);
    }
    return { base, query, fragment };
}

function looksLikeNestedUrl(value: string): boolean {
    const trimmed = value.trim();
    if (!trimmed) {
        return false;
    }
    if (/^(?:https?:\/\/|\/\/)/i.test(trimmed)) {
        return true;
    }
    if (trimmed.startsWith('/') && trimmed.length > 1) {
        return true;
    }
    const queryIndex = trimmed.indexOf('?');
    if (queryIndex !== -1) {
        const before = trimmed.slice(0, queryIndex);
        const after = trimmed.slice(queryIndex + 1);
        if (after && after.includes('=') && (before === '' || before.length <= 300)) {
            return true;
        }
    }
    return false;
}

function formatFragmentText(decodedText: string): { text: string; fullText: string; truncated: boolean } {
    const sanitized = sanitizeLeafText(decodedText);
    const truncated = truncateValue(sanitized.value);
    return { text: truncated.value, fullText: truncated.full, truncated: truncated.truncated };
}

function parseFragment(rawFragment: string, depth: number): BlockedUrlFragment | undefined {
    if (!rawFragment) {
        return undefined;
    }
    const decoded = decodeComponent(rawFragment);
    if (!decoded) {
        return undefined;
    }
    if (!isJwtLike(decoded) && !isLongOpaqueToken(decoded) && !/^bearer\s+/i.test(decoded.trim())) {
        const queryMarker = decoded.indexOf('?');
        const textPart = queryMarker !== -1 ? decoded.slice(0, queryMarker) : '';
        const paramPart = queryMarker !== -1 ? decoded.slice(queryMarker + 1) : decoded;
        if (decoded.includes('=') && /^[^=&\s]+=/.test(paramPart)) {
            const params = parseQueryParams(paramPart, depth);
            if (params.length > 0) {
                const safeText = textPart ? formatFragmentText(textPart) : { text: '', fullText: '', truncated: false };
                return { ...safeText, params };
            }
        }
    }
    return { ...formatFragmentText(decoded), params: [] };
}

function splitAuthority(rawAuthority: string): { host: string; port: string; hasCredentials: boolean } {
    let value = rawAuthority;
    let hasCredentials = false;
    const atIndex = value.lastIndexOf('@');
    if (atIndex !== -1) {
        hasCredentials = true;
        value = value.slice(atIndex + 1);
    }
    let host = value;
    let port = '';
    if (value.startsWith('[')) {
        const end = value.indexOf(']');
        if (end !== -1) {
            host = value.slice(0, end + 1);
            if (value[end + 1] === ':') {
                port = value.slice(end + 2);
            }
        }
    } else {
        const colonIndex = value.lastIndexOf(':');
        if (colonIndex !== -1 && value.indexOf(':') === colonIndex) {
            host = value.slice(0, colonIndex);
            port = value.slice(colonIndex + 1);
        }
    }
    return { host, port, hasCredentials };
}

function parseFallbackBase(base: string): { scheme: string; host: string; port: string; origin: string; path: string } {
    let scheme = '';
    let host = '';
    let port = '';
    let origin = '';
    let pathRaw = '';
    const schemeMatch = /^([a-zA-Z][a-zA-Z0-9+.-]*):\/\/([^/?#]*)(.*)$/.exec(base);
    if (schemeMatch) {
        scheme = schemeMatch[1];
        const authority = splitAuthority(schemeMatch[2]);
        host = authority.host;
        port = authority.port;
        const credentials = authority.hasCredentials ? '••••@' : '';
        origin = `${scheme}://${credentials}${host}${port ? ':' + port : ''}`;
        pathRaw = schemeMatch[3] || '/';
    } else if (base.startsWith('//')) {
        const afterSlashes = base.slice(2);
        const slashIndex = afterSlashes.search(/[/?#]/);
        const authorityRaw = slashIndex === -1 ? afterSlashes : afterSlashes.slice(0, slashIndex);
        const authority = splitAuthority(authorityRaw);
        host = authority.host;
        port = authority.port;
        const credentials = authority.hasCredentials ? '••••@' : '';
        origin = `//${credentials}${host}${port ? ':' + port : ''}`;
        const rest = slashIndex === -1 ? '/' : afterSlashes.slice(slashIndex);
        pathRaw = rest.startsWith('/') ? rest : '/' + rest;
    } else if (!base.startsWith('/')) {
        const slashIndex = base.search(/[/?#]/);
        const first = slashIndex === -1 ? base : base.slice(0, slashIndex);
        if (first && (first.includes('.') || first.includes(':') || first === 'localhost')) {
            const authority = splitAuthority(first);
            host = authority.host;
            port = authority.port;
            const credentials = authority.hasCredentials ? '••••@' : '';
            origin = `${credentials}${host}${port ? ':' + port : ''}`;
            const rest = slashIndex === -1 ? '/' : base.slice(slashIndex);
            pathRaw = rest.startsWith('/') ? rest : '/' + rest;
        } else {
            pathRaw = base;
        }
    } else {
        pathRaw = base;
    }
    return { scheme, host, port, origin, path: decodeComponent(pathRaw) };
}

function buildParam(name: string, rawValue: string, hasValue: boolean, depth: number): BlockedUrlParam {
    if (isSensitiveParamName(name)) {
        return {
            name,
            hasValue,
            value: MASKED_VALUE,
            fullValue: MASKED_VALUE,
            masked: true,
            truncated: false
        };
    }
    const decodedValue = decodeComponent(rawValue);
    if (hasValue && depth < MAX_NESTED_LEVELS && looksLikeNestedUrl(decodedValue)) {
        return {
            name,
            hasValue: true,
            value: '',
            fullValue: '',
            masked: false,
            truncated: false,
            nested: parseUrlStructure(decodedValue, depth + 1)
        };
    }
    const sanitized = sanitizeLeafText(decodedValue);
    const truncated = truncateValue(sanitized.value);
    return {
        name,
        hasValue,
        value: truncated.value,
        fullValue: truncated.full,
        masked: sanitized.masked,
        truncated: truncated.truncated
    };
}

function parseQueryParams(rawQuery: string, depth: number): BlockedUrlParam[] {
    if (!rawQuery) {
        return [];
    }
    const params: BlockedUrlParam[] = [];
    rawQuery.split('&').forEach((pair) => {
        if (!pair) {
            return;
        }
        const equalsIndex = pair.indexOf('=');
        const rawName = equalsIndex === -1 ? pair : pair.slice(0, equalsIndex);
        const rawValue = equalsIndex === -1 ? '' : pair.slice(equalsIndex + 1);
        const name = decodeComponent(rawName);
        if (!name && equalsIndex === -1) {
            return;
        }
        params.push(buildParam(name, rawValue, equalsIndex !== -1, depth));
    });
    return params;
}

function parseUrlStructure(raw: string, depth: number): BlockedUrlStructure {
    const trimmed = raw.trim();
    if (!trimmed) {
        return {
            scheme: '',
            host: '',
            port: '',
            origin: '',
            path: '',
            fullPath: '',
            pathTruncated: false,
            query: []
        };
    }
    const rawParts = splitQueryAndFragment(trimmed);
    let scheme = '';
    let host = '';
    let port = '';
    let origin = '';
    let decodedPath = '';
    let parsedByUrl = false;
    try {
        const parsed = new URL(trimmed);
        if (parsed.hostname) {
            parsedByUrl = true;
            scheme = parsed.protocol.replace(/:$/, '');
            host = parsed.hostname;
            port = parsed.port || '';
            const credentials = parsed.username || parsed.password ? '••••@' : '';
            origin = `${scheme}://${credentials}${parsed.host}`;
            decodedPath = decodeComponent(parsed.pathname || '/');
        }
    } catch {
        // Not an absolute URL; fall back to the tolerant splitter below.
    }
    if (!parsedByUrl) {
        const fallback = parseFallbackBase(rawParts.base);
        scheme = fallback.scheme;
        host = fallback.host;
        port = fallback.port;
        origin = fallback.origin;
        decodedPath = fallback.path;
    }
    const sanitizedPath = sanitizePath(decodedPath);
    const truncatedPath = truncateValue(sanitizedPath);
    const result: BlockedUrlStructure = {
        scheme,
        host,
        port,
        origin,
        path: truncatedPath.value,
        fullPath: truncatedPath.full,
        pathTruncated: truncatedPath.truncated,
        query: parseQueryParams(rawParts.query, depth)
    };
    const fragment = parseFragment(rawParts.fragment, depth);
    if (fragment) {
        result.fragment = fragment;
    }
    return result;
}

export function formatBlockedUrl(rawUrl: string): BlockedUrlStructure {
    return parseUrlStructure(rawUrl, 0);
}
