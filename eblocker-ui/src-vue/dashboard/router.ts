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
import type { BlockerView, DashboardRoute } from './types';

const BLOCKER_VIEWS: BlockerView[] = [
    'access-denied',
    'blocked-ads-trackers',
    'blocked-malware',
    'blocked-whitelisted',
    'squid-error',
    'blocked-ssl-whitelisted'
];

function safeDecode(value: string): string {
    try {
        return decodeURIComponent(value);
    } catch (e) {
        return value;
    }
}

function parseQuery(query: string): Record<string, string> {
    const result: Record<string, string> = {};
    if (!query) {
        return result;
    }
    query.split('&').forEach((pair) => {
        if (pair.length === 0) {
            return;
        }
        const index = pair.indexOf('=');
        const rawKey = index === -1 ? pair : pair.slice(0, index);
        const rawValue = index === -1 ? '' : pair.slice(index + 1);
        let key: string;
        let value: string;
        try {
            key = decodeURIComponent(rawKey.replace(/\+/g, ' '));
            value = decodeURIComponent(rawValue.replace(/\+/g, ' '));
        } catch (e) {
            key = rawKey;
            value = rawValue;
        }
        result[key] = value;
    });
    return result;
}

export function parseDashboardHash(hash: string): DashboardRoute {
    let value = hash || '';
    if (value.startsWith('#')) {
        value = value.slice(1);
    }
    if (value.startsWith('!')) {
        value = value.slice(1);
    }
    while (value.startsWith('/')) {
        value = value.slice(1);
    }

    let query = '';
    const queryIndex = value.indexOf('?');
    if (queryIndex !== -1) {
        query = value.slice(queryIndex + 1);
        value = value.slice(0, queryIndex);
    }

    let fragmentAnchor: string | undefined;
    const fragmentIndex = value.indexOf('#');
    if (fragmentIndex !== -1) {
        fragmentAnchor = safeDecode(value.slice(fragmentIndex + 1));
        value = value.slice(0, fragmentIndex);
    }

    const path = value.replace(/\/+$/, '');
    const segments = path.length === 0 ? [] : path.split('/').map((segment) => safeDecode(segment));
    const queryParams = parseQuery(query);

    if (segments.length === 0 || segments[0] === 'main') {
        const deviceId = segments.length > 1 && segments[1] !== '' ? segments[1] : undefined;
        const anchor = queryParams.anchor || fragmentAnchor || undefined;
        return { name: 'main', deviceId, anchor };
    }

    if (segments[0] === 'console' && segments.length === 1) {
        return { name: 'console' };
    }

    if (segments[0] === 'logout' && segments.length === 1) {
        return { name: 'logout' };
    }

    if (segments[0] === 'mobileSetup') {
        return { name: 'mobile' };
    }

    if (segments[0] === 'httpsguide') {
        return { name: 'https' };
    }

    if (segments[0] === 'action' && segments.length >= 2) {
        return {
            name: 'action',
            action: segments[1],
            urlToken: segments.length > 2 ? segments[2] : undefined
        };
    }

    if (segments[0] === 'redirect' && segments.length >= 3) {
        const listName = queryParams.listName ? { listName: queryParams.listName } : {};
        if (segments.length >= 4) {
            return {
                name: 'redirect-options',
                txid: segments[1],
                originalDomain: segments[2],
                targetDomain: segments[3],
                ...listName
            };
        }
        return {
            name: 'block-options',
            txid: segments[1],
            originalDomain: segments[2],
            ...listName
        };
    }

    if (segments[0] === 'blocked') {
        let type = '';
        let subview: string | undefined;
        if (segments.length >= 2) {
            if (segments.length === 2 && (BLOCKER_VIEWS as string[]).includes(segments[1])) {
                subview = segments[1];
                type = queryParams.type || '';
            } else {
                type = segments[1];
                subview = segments.length >= 3 ? segments[2] : undefined;
            }
        }
        const view = resolveBlockerView(type, subview);
        return { name: 'blocked', type, view, subview, params: queryParams };
    }

    // $urlRouterProvider.otherwise('/main')
    return { name: 'main' };
}

export function resolveBlockerView(type: string, subview?: string): BlockerView {
    if (subview && (BLOCKER_VIEWS as string[]).includes(subview)) {
        return subview as BlockerView;
    }
    if (subview === 'logoutAdmin') {
        return 'access-denied';
    }
    switch (type) {
        case 'ERR_SECURE_CONNECT_FAIL':
            return 'blocked-ssl-whitelisted';
        case 'EBLKR_ACCESS_DENIED':
        case 'ERR_ACCESS_DENIED':
            return 'access-denied';
        case 'EBLKR_BLOCKED_MALWARE':
            return 'blocked-malware';
        case 'EBLKR_BLOCKED_ADS_TRACKERS':
            return 'blocked-ads-trackers';
        case 'EBLKR_BLOCKED_WHITELISTED':
            return 'blocked-whitelisted';
        default:
            return 'squid-error';
    }
}

export function isAppRoute(route: DashboardRoute): boolean {
    return route.name !== 'action' && route.name !== 'console' && route.name !== 'logout';
}

export function isMainRoute(route: DashboardRoute): boolean {
    return route.name === 'main';
}

export function routeTitleKind(route: DashboardRoute): 'main' | 'blocker' | 'redirect' {
    if (route.name === 'blocked') {
        return 'blocker';
    }
    if (route.name === 'redirect-options' || route.name === 'block-options') {
        return 'redirect';
    }
    return 'main';
}
