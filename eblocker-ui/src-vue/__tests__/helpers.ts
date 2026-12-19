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
import { nextTick } from 'vue';
import { vi, type Mock } from 'vitest';

export interface MockRequest {
    url: string;
    method: string;
    headers: Headers;
    body: unknown;
}

export interface MockResponseSpec {
    status?: number;
    statusText?: string;
    body?: unknown;
    blob?: Blob;
    headers?: Record<string, string>;
}

export type MockResult = MockResponseSpec | Response | Promise<MockResponseSpec | Response>;
export type MockHandler = (request: MockRequest) => MockResult;

export interface MockFetch {
    fetchFn: Mock;
    requests: MockRequest[];
    route(method: string, url: string, handler: MockHandler | MockResponseSpec): void;
    find(method: string, url: string): MockRequest[];
    count(method: string, url: string): number;
}

export function makeResponse(spec: MockResponseSpec = {}): Response {
    const status = spec.status !== undefined ? spec.status : 200;
    const statusText = spec.statusText !== undefined
        ? spec.statusText
        : status === 200 ? 'OK' : '';
    let text: string;
    if (spec.body === undefined) {
        text = '';
    } else if (typeof spec.body === 'string') {
        text = spec.body;
    } else {
        text = JSON.stringify(spec.body);
    }
    const headers = new Headers({
        'Content-Type': spec.blob ? 'application/octet-stream' : (typeof spec.body === 'string' ? 'text/plain' : 'application/json'),
        ...(spec.headers || {})
    });
    return {
        ok: status >= 200 && status < 300,
        status,
        statusText,
        headers,
        text: async () => text,
        json: async () => JSON.parse(text),
        ...(spec.blob ? {
            blob: async () => spec.blob,
            arrayBuffer: async () => new ArrayBuffer(0)
        } : {})
    } as unknown as Response;
}

function isResponseLike(value: unknown): value is Response {
    return value !== null && typeof value === 'object' && typeof (value as Response).text === 'function';
}

export function createMockFetch(
    initialRoutes: Record<string, MockHandler | MockResponseSpec> = {},
    fallback?: MockHandler | MockResponseSpec
): MockFetch {
    const routes: Record<string, MockHandler | MockResponseSpec> = { ...initialRoutes };
    const requests: MockRequest[] = [];

    const fetchFn = vi.fn(async (input: string | URL | Request, init?: RequestInit): Promise<Response> => {
        const url = typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url;
        const method = (init && init.method ? init.method : 'GET').toUpperCase();
        const headers = new Headers(init && init.headers ? init.headers : undefined);
        let body: unknown = init ? init.body : undefined;
        if (typeof body === 'string' && body.length > 0) {
            try {
                body = JSON.parse(body);
            } catch (e) {
                // Keep raw text body.
            }
        }
        const request: MockRequest = { url, method, headers, body };
        requests.push(request);
        const candidate = routes[method + ' ' + url] !== undefined
            ? routes[method + ' ' + url]
            : routes[url] !== undefined
                ? routes[url]
                : fallback;
        if (candidate === undefined) {
            return makeResponse({
                status: 404,
                statusText: 'Not Found',
                body: { error: 'No mock configured for ' + method + ' ' + url }
            });
        }
        const result = await (typeof candidate === 'function'
            ? (candidate as MockHandler)(request)
            : candidate);
        return isResponseLike(result) ? result : makeResponse(result);
    });

    return {
        fetchFn,
        requests,
        route(method: string, url: string, handler: MockHandler | MockResponseSpec): void {
            routes[method.toUpperCase() + ' ' + url] = handler;
        },
        find(method: string, url: string): MockRequest[] {
            const upper = method.toUpperCase();
            return requests.filter((request) => request.method === upper && request.url === url);
        },
        count(method: string, url: string): number {
            return this.find(method, url).length;
        }
    };
}

export async function settle(times: number = 30): Promise<void> {
    for (let i = 0; i < times; i++) {
        await Promise.resolve();
        if (i % 5 === 4) {
            await nextTick();
        }
    }
    await nextTick();
}

export function setWindowWidth(width: number): void {
    Object.defineProperty(window, 'innerWidth', {
        configurable: true,
        writable: true,
        value: width
    });
}

export function setLocation(pathWithHash: string): void {
    window.history.replaceState(null, '', pathWithHash);
}
