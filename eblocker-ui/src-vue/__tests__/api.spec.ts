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
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiClient, ApiError } from '../shared/api/http';
import { createApiAndSession } from '../shared/api/session';
import { createMockFetch, makeResponse } from './helpers';

describe('ApiClient', () => {
    afterEach(() => {
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    it('attaches the bearer token from memory when available', async () => {
        const mock = createMockFetch({
            'GET /api/data': { body: { ok: true } }
        });
        let token: string | undefined = 'jwt-token';
        const api = new ApiClient(() => token, mock.fetchFn);
        const response = await api.get<{ ok: boolean }>('/api/data');
        expect(response.data).toEqual({ ok: true });
        expect(mock.find('GET', '/api/data')[0].headers.get('Authorization'))
            .toBe('Bearer jwt-token');

        token = undefined;
        await api.get('/api/data');
        expect(mock.find('GET', '/api/data')[1].headers.get('Authorization')).toBeNull();
    });

    it('serializes JSON bodies and headers for PUT and POST', async () => {
        const mock = createMockFetch({
            'PUT /api/advice/device/showWelcomeFlags': { body: { ok: true } },
            'POST /api/advice/reminder': { body: null }
        });
        const api = new ApiClient(() => 'abc', mock.fetchFn);
        await api.put('/api/advice/device/showWelcomeFlags', {
            showWelcomePage: false,
            showBookmarkDialog: true
        });
        const put = mock.find('PUT', '/api/advice/device/showWelcomeFlags')[0];
        expect(put.body).toEqual({ showWelcomePage: false, showBookmarkDialog: true });
        expect(put.headers.get('Content-Type')).toBe('application/json');
        expect(put.headers.get('Authorization')).toBe('Bearer abc');

        const posted = await api.post<unknown>('/api/advice/reminder', {
            selection: 'week',
            doNotShowAgain: true
        });
        expect(posted.data).toBeNull();
        expect(mock.find('POST', '/api/advice/reminder')[0].body).toEqual({
            selection: 'week',
            doNotShowAgain: true
        });
    });

    it('parses plain text responses and custom headers', async () => {
        const mock = createMockFetch({
            'GET /api/advice/console/ip': (request) => ({
                body: request.headers.get('Scheme') === 'http:' ? 'https://192.168.3.1:3443' : ''
            })
        });
        const api = new ApiClient(undefined, mock.fetchFn);
        const response = await api.get<string>('/api/advice/console/ip', {
            headers: { Scheme: 'http:' }
        });
        expect(response.data).toBe('https://192.168.3.1:3443');
    });

    it('wraps HTTP errors in ApiError with status and data', async () => {
        const mock = createMockFetch({
            'GET /api/fail': { status: 401, statusText: 'Unauthorized', body: { error: 'nope' } }
        });
        const api = new ApiClient(undefined, mock.fetchFn);
        await expect(api.get('/api/fail')).rejects.toMatchObject({
            name: 'ApiError',
            status: 401,
            statusText: 'Unauthorized',
            data: { error: 'nope' }
        });
    });

    it('wraps network errors and timeouts in ApiError with status 0', async () => {
        const api = new ApiClient(undefined, async () => {
            throw new TypeError('network down');
        });
        await expect(api.get('/api/down')).rejects.toMatchObject({ status: 0 });

        vi.useFakeTimers();
        const hangingFetch = vi.fn(() => new Promise<Response>(() => undefined));
        const timeoutApi = new ApiClient(undefined, hangingFetch as never);
        const promise = timeoutApi.get('/api/slow', { timeoutMs: 50 });
        const rejection = expect(promise).rejects.toMatchObject({ status: 0, statusText: 'timeout' });
        await vi.advanceTimersByTimeAsync(50);
        await rejection;
        expect(ApiError).toBeDefined();
    });
});

describe('session token handling', () => {
    afterEach(() => {
        vi.restoreAllMocks();
        localStorage.clear();
        sessionStorage.clear();
    });

    it('keeps the JWT in memory only and uses it for subsequent calls', async () => {
        const mock = createMockFetch({
            'GET /api/token/SETUP': {
                body: {
                    token: 'setup-token',
                    appContext: 'SETUP',
                    expiresOn: 1234,
                    passwordRequired: false
                }
            },
            'GET /api/settings': { body: { language: 'de' } }
        });
        const setItemLocal = vi.spyOn(Storage.prototype, 'setItem');
        const { api, session } = createApiAndSession(mock.fetchFn);
        const token = await session.requestToken('SETUP');
        expect(token).toBe('setup-token');
        expect(session.getToken()).toBe('setup-token');
        expect(session.getSecurityContext().appContext).toBe('SETUP');
        expect(localStorage.length).toBe(0);
        expect(sessionStorage.length).toBe(0);
        expect(setItemLocal).not.toHaveBeenCalled();
        expect(window.location.href).not.toContain('setup-token');

        const settings = await api.get<{ language: string }>('/api/settings');
        expect(settings.data.language).toBe('de');
        expect(mock.find('GET', '/api/settings')[0].headers.get('Authorization'))
            .toBe('Bearer setup-token');
    });

    it('replaces the in-memory token on renewal', async () => {
        let tokenValue = 'first';
        const mock = createMockFetch({
            'GET /api/token/SETUP': () => ({
                body: { token: tokenValue, appContext: 'SETUP', expiresOn: 1, passwordRequired: false }
            })
        });
        const { session } = createApiAndSession(mock.fetchFn);
        await session.requestToken('SETUP');
        expect(session.getToken()).toBe('first');
        tokenValue = 'second';
        await session.requestToken('SETUP');
        expect(session.getToken()).toBe('second');
        expect(mock.find('GET', '/api/token/SETUP')[1].headers.get('Authorization'))
            .toBe('Bearer first');
    });

    it('rejects and logs failed token requests', async () => {
        const mock = createMockFetch({
            'GET /api/token/ADVICE': { status: 500, statusText: 'Error', body: 'failure' }
        });
        const errorSpy = vi.spyOn(console, 'error').mockImplementation(() => undefined);
        const { session } = createApiAndSession(mock.fetchFn);
        await expect(session.requestToken('ADVICE')).rejects.toBeDefined();
        expect(errorSpy).toHaveBeenCalled();
        expect(session.getToken()).toBeUndefined();
    });

    it('creates a response with parsed body', async () => {
        const response = makeResponse({ body: { test: 1 } });
        expect(await response.text()).toBe('{"test":1}');
    });
});
