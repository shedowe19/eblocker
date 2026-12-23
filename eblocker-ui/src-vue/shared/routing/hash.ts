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

export interface SetupMainRoute {
    name: 'main';
    lang?: string;
}

export interface SetupExpiredRoute {
    name: 'expired';
}

export type SetupRoute = SetupMainRoute | SetupExpiredRoute;

export interface AdviceRoute {
    view: 'welcome' | 'reminder';
    pageContextId?: string;
}

function stripHashbang(hash: string): string {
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
    const queryIndex = value.indexOf('?');
    if (queryIndex !== -1) {
        value = value.slice(0, queryIndex);
    }
    return value;
}

function safeDecode(value: string): string {
    try {
        return decodeURIComponent(value);
    } catch (e) {
        return value;
    }
}

export function parseSetupHash(hash: string): SetupRoute {
    const path = stripHashbang(hash).replace(/\/+$/, '');
    if (path === '') {
        return { name: 'main' };
    }
    if (path === 'expired') {
        return { name: 'expired' };
    }
    if (path.indexOf('/') === -1) {
        return { name: 'main', lang: safeDecode(path) };
    }
    return { name: 'main' };
}

export function parseAdviceHash(hash: string): AdviceRoute {
    const path = stripHashbang(hash).replace(/\/+$/, '');
    const segments = path.split('/').filter((segment) => segment.length > 0);
    const viewSegment = segments.length > 0 ? segments[0] : '';
    const pageContextId = segments.length > 1 ? safeDecode(segments[1]) : undefined;
    if (viewSegment === 'reminder') {
        return { view: 'reminder', pageContextId };
    }
    if (viewSegment === 'welcome') {
        return { view: 'welcome', pageContextId };
    }
    // Equivalent to $urlRouterProvider.otherwise('/welcome').
    return { view: 'welcome' };
}

export interface ControlbarRoute {
    view: 'main' | 'picker-save';
    pageContextId?: string;
}

export function parseControlbarHash(hash: string): ControlbarRoute {
    const path = stripHashbang(hash);
    if (path === '') {
        return { view: 'main', pageContextId: undefined };
    }
    const segments = path.split('/');
    const firstSegment = segments[0];
    if (firstSegment === 'picker-save') {
        return { view: 'picker-save' };
    }
    if (firstSegment === '') {
        return { view: 'main', pageContextId: undefined };
    }
    return { view: 'main', pageContextId: safeDecode(firstSegment) };
}
