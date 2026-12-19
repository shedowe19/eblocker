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
 * implied. See the License for the specific language governing rights and
 * limitations under the License.
 */

/*
 * One-time, short-lived handoff of the in-memory JWT to the dashboard when the
 * user starts/opens a pause.
 *
 * The localStorage handoff is the fast path for same-window and same-site
 * popups. When the Controlbar is embedded as a cross-site iframe, Chromium's
 * storage partitioning makes the iframe localStorage unavailable to the
 * top-level dashboard popup; in that case the dashboard requests the token
 * from its opener via a same-origin postMessage handshake.
 */
export const PAUSE_HANDOFF_KEY = 'eblocker.dashboard.pauseHandoff';
export const PAUSE_HANDOFF_TTL_MS = 60000;
export const PAUSE_HANDOFF_HANDSHAKE_TIMEOUT_MS = 2000;
export const PAUSE_HANDOFF_REQUEST_TYPE = 'eblocker-pause-handoff-request';
export const PAUSE_HANDOFF_RESPONSE_TYPE = 'eblocker-pause-handoff';
const MAX_REQUEST_ID_LENGTH = 128;

export interface PauseHandoffStorage {
    localStorage: {
        setItem(key: string, value: string): void;
        getItem(key: string): string | null;
        removeItem(key: string): void;
    };
}

export interface PauseHandoff {
    token: string;
    expiresAt: number;
}

export interface PauseHandoffRequestMessage {
    type: typeof PAUSE_HANDOFF_REQUEST_TYPE;
    requestId: string;
}

export interface PauseHandoffResponseMessage extends PauseHandoff {
    type: typeof PAUSE_HANDOFF_RESPONSE_TYPE;
    requestId: string;
}

export interface PauseHandoffEventLike {
    origin?: unknown;
    source?: unknown;
    data?: unknown;
}

function isRecord(value: unknown): value is Record<string, unknown> {
    return value !== null && typeof value === 'object';
}

function isUsableOrigin(origin: unknown): origin is string {
    return typeof origin === 'string' && origin.length > 0 && origin !== 'null';
}

export function createPauseHandoff(token: unknown, now: number = Date.now()): PauseHandoff | null {
    if (typeof token !== 'string' || token.length === 0) {
        return null;
    }
    return {
        token,
        expiresAt: now + PAUSE_HANDOFF_TTL_MS
    };
}

export function isPauseHandoffValid(handoff: unknown, now: number = Date.now()): handoff is PauseHandoff {
    if (!isRecord(handoff)) {
        return false;
    }
    return typeof handoff.token === 'string' &&
        handoff.token.length > 0 &&
        typeof handoff.expiresAt === 'number' &&
        Number.isFinite(handoff.expiresAt) &&
        handoff.expiresAt >= now;
}

export function writePauseHandoff(win: PauseHandoffStorage | undefined | null, token: unknown): boolean {
    if (!win) {
        return false;
    }
    const handoff = createPauseHandoff(token);
    if (!handoff) {
        return false;
    }
    try {
        win.localStorage.setItem(PAUSE_HANDOFF_KEY, JSON.stringify(handoff));
        return true;
    } catch (e) {
        return false;
    }
}

export function consumePauseHandoff(win: PauseHandoffStorage | undefined | null): string | null {
    if (!win) {
        return null;
    }
    let raw: string | null = null;
    try {
        raw = win.localStorage.getItem(PAUSE_HANDOFF_KEY);
        win.localStorage.removeItem(PAUSE_HANDOFF_KEY);
    } catch (e) {
        return null;
    }
    if (typeof raw !== 'string' || raw.length === 0) {
        return null;
    }
    try {
        const handoff = JSON.parse(raw) as unknown;
        return isPauseHandoffValid(handoff) ? handoff.token : null;
    } catch (e) {
        return null;
    }
}

export function createPauseHandoffRequestId(): string {
    try {
        if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
            return crypto.randomUUID();
        }
    } catch (e) {
        // Fall back to a timestamp/random identifier below.
    }
    return 'pause-' + Date.now().toString(36) + '-' + Math.random().toString(36).slice(2, 10);
}

export function parsePauseHandoffRequest(
    event: PauseHandoffEventLike | null | undefined,
    expectedSource: unknown,
    ownOrigin: string | undefined
): string | null {
    if (!event || !isUsableOrigin(ownOrigin) || event.origin !== ownOrigin) {
        return null;
    }
    if (!expectedSource || !event.source || event.source !== expectedSource) {
        return null;
    }
    if (!isRecord(event.data) || event.data.type !== PAUSE_HANDOFF_REQUEST_TYPE) {
        return null;
    }
    const requestId = event.data.requestId;
    if (typeof requestId !== 'string' || requestId.length === 0 || requestId.length > MAX_REQUEST_ID_LENGTH) {
        return null;
    }
    return requestId;
}

export function parsePauseHandoffResponse(
    event: PauseHandoffEventLike | null | undefined,
    expectedSource: unknown,
    ownOrigin: string | undefined,
    expectedRequestId: string,
    now: number = Date.now()
): PauseHandoff | null {
    if (!event || !isUsableOrigin(ownOrigin) || event.origin !== ownOrigin) {
        return null;
    }
    if (!expectedSource || !event.source || event.source !== expectedSource) {
        return null;
    }
    if (!isRecord(event.data) || event.data.type !== PAUSE_HANDOFF_RESPONSE_TYPE) {
        return null;
    }
    if (event.data.requestId !== expectedRequestId) {
        return null;
    }
    const handoff = {
        token: event.data.token,
        expiresAt: event.data.expiresAt
    };
    return isPauseHandoffValid(handoff, now) ? handoff : null;
}

/*
 * Waits for the pause handoff token from the opener window (the Controlbar or
 * Settings page that opened this dashboard popup). Returns null when there is
 * no opener, the response is ignored (wrong origin/source, expired or wrong
 * request id), or the handshake times out.
 */
export function requestPauseHandoffFromOpener(
    win: Window | undefined | null,
    timeoutMs: number = PAUSE_HANDOFF_HANDSHAKE_TIMEOUT_MS
): Promise<string | null> {
    if (!win) {
        return Promise.resolve(null);
    }
    const opener = win.opener as { postMessage?: (message: unknown, targetOrigin: string) => void } | null;
    if (!opener || typeof opener.postMessage !== 'function') {
        return Promise.resolve(null);
    }
    const openPostMessage = opener.postMessage.bind(opener);
    const ownOrigin = win.location && win.location.origin;
    if (!isUsableOrigin(ownOrigin)) {
        return Promise.resolve(null);
    }
    const requestId = createPauseHandoffRequestId();
    return new Promise<string | null>((resolve) => {
        let settled = false;
        let timer: ReturnType<typeof setTimeout> | undefined;

        const cleanup = (): void => {
            win.removeEventListener('message', onMessage);
            if (timer !== undefined) {
                clearTimeout(timer);
                timer = undefined;
            }
        };
        const finish = (token: string | null): void => {
            if (settled) {
                return;
            }
            settled = true;
            cleanup();
            resolve(token);
        };
        function onMessage(event: MessageEvent): void {
            const handoff = parsePauseHandoffResponse(event, opener, ownOrigin, requestId);
            if (handoff) {
                finish(handoff.token);
            }
        }

        win.addEventListener('message', onMessage);
        timer = setTimeout(() => finish(null), timeoutMs);
        try {
            openPostMessage({
                type: PAUSE_HANDOFF_REQUEST_TYPE,
                requestId
            } satisfies PauseHandoffRequestMessage, ownOrigin);
        } catch (e) {
            finish(null);
        }
    });
}
