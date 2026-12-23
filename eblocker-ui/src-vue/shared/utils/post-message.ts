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

export interface OriginLike {
    origin?: string;
    protocol?: string;
    host?: string;
}

export interface AnchorLike extends OriginLike {
    href?: string;
}

export interface DocumentLike {
    referrer?: string;
    createElement(tagName: string): AnchorLike;
}

export interface WindowLike {
    location?: OriginLike;
    parent?: unknown;
    document?: DocumentLike;
}

export interface ParentWindowLike extends WindowLike {
    parent: {
        postMessage(message: unknown, targetOrigin: string): void;
    };
}

export function isObject(value: unknown): value is Record<string, unknown> {
    return value !== null && typeof value === 'object';
}

export function getOrigin(location: OriginLike | null | undefined): string | null {
    if (!location) {
        return null;
    }
    if (location.origin && location.origin !== 'null') {
        return location.origin;
    }
    if (location.protocol && location.host) {
        return location.protocol + '//' + location.host;
    }
    return null;
}

function getOriginOfUrl(document: DocumentLike | undefined, url: unknown): string | null {
    if (!document || typeof url !== 'string' || url.length === 0 || url === 'null') {
        return null;
    }
    const anchor = document.createElement('a');
    anchor.href = url;
    if (anchor.protocol === 'about:' || anchor.protocol === 'data:') {
        return null;
    }
    return getOrigin(anchor);
}

export function getParentMessageTargetOrigin(win: WindowLike | null | undefined): string {
    if (!win) {
        return '*';
    }
    const parent = win.parent as WindowLike | null | undefined;
    if (!parent || parent === win) {
        return getOrigin(win.location) || '*';
    }
    let parentOrigin: string | null = null;
    try {
        parentOrigin = getOrigin(parent.location);
    } catch (e) {
        // Accessing location of a cross-origin parent is not allowed.
        parentOrigin = null;
    }
    if (parentOrigin) {
        return parentOrigin;
    }
    const referrerOrigin = getOriginOfUrl(win.document, win.document && win.document.referrer);
    if (referrerOrigin) {
        return referrerOrigin;
    }
    // The controlbar and advice pages can be embedded into arbitrary third-party pages.
    // If the embedding page strips the referrer (for example with Referrer-Policy: no-referrer),
    // the parent origin cannot be determined here. Fall back to '*' because the message only
    // contains non-sensitive overlay close commands.
    return '*';
}

export function shouldAcceptControlbarMessage(
    event: unknown,
    iframe: unknown,
    win: WindowLike
): boolean {
    if (!isObject(event)) {
        return false;
    }
    const data = (event as { data?: unknown }).data;
    if (!isObject(data)) {
        return false;
    }
    const type = (data as { type?: unknown }).type;
    if (typeof type !== 'string' || !type.startsWith('close-eblocker-overlay')) {
        return false;
    }
    const expectedOrigin = getOrigin(win.location);
    if (!expectedOrigin || (event as { origin?: unknown }).origin !== expectedOrigin) {
        return false;
    }
    if (!isObject(iframe)) {
        return false;
    }
    if ((event as { source?: unknown }).source !== (iframe as { contentWindow?: unknown }).contentWindow) {
        return false;
    }
    return true;
}

export function postParentMessage(
    win: ParentWindowLike,
    message: unknown,
    targetOrigin?: string
): void {
    const target = targetOrigin && targetOrigin !== 'null'
        ? targetOrigin
        : getParentMessageTargetOrigin(win);
    win.parent.postMessage(message, target);
}

export function postOverlayClose(win: ParentWindowLike, icon?: 'left' | 'right'): void {
    let type = 'close-eblocker-overlay';
    if (icon === 'right') {
        type = 'close-eblocker-overlay-right';
    } else if (icon === 'left') {
        type = 'close-eblocker-overlay-left';
    }
    postParentMessage(win, { type });
}
