/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 - as soon they will be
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
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from '../shared/api/http';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import { NotificationStore } from '../shared/notifications/NotificationStore';
import { PAUSE_HANDOFF_KEY, consumePauseHandoff } from '../shared/utils/pause-handoff';
import { AdminApiClient, TOKEN_INVALID_DATA } from '../settings/services/AdminApi';
import { AdminSecurityService } from '../settings/services/SecurityService';
import { SettingsService } from '../settings/services/SettingsService';
import { ConsoleService } from '../settings/services/ConsoleService';
import { SplashService } from '../settings/services/SplashService';
import {
    extractFilename,
    FileDownloadService
} from '../settings/services/FileDownloadService';
import {
    CustomerInfoService,
    RegistrationService,
    SetupService,
    TosService,
    UpsellService
} from '../settings/services/registration';
import { UpdateService } from '../settings/services/update';
import {
    ConfigBackupService,
    DiagnosticsService,
    EventService,
    FactoryResetService,
    FeatureToggleService,
    RestoreFromBackupService,
    TasksService,
    TimezoneService
} from '../settings/services/system';
import { PasswordService } from '../settings/services/PasswordService';
import {
    createMockFetch,
    makeResponse,
    type MockFetch
} from './helpers';

function makeLogger() {
    return {
        debug: vi.fn(),
        info: vi.fn(),
        warn: vi.fn(),
        error: vi.fn()
    };
}

function makeBlobResponse(blob: Blob, headers: Record<string, string> = {}, status: number = 200): Response {
    return {
        ok: status >= 200 && status < 300,
        status,
        statusText: status === 200 ? 'OK' : 'Error',
        headers: new Headers(headers),
        blob: async () => blob,
        arrayBuffer: async () => new ArrayBuffer(0),
        text: async () => '',
        json: async () => ({})
    } as unknown as Response;
}

describe('Settings core services', () => {
    afterEach(() => {
        vi.useRealTimers();
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
    });

    describe('AdminApiClient', () => {
        it('adds the bearer token, appContext headers and JSON body', async () => {
            const mock = createMockFetch({
                'POST /api/test': (request) => ({ body: { ok: true, received: request.body } })
            });
            const api = new AdminApiClient(() => 'jwt-1', mock.fetchFn);
            const response = await api.post('/api/test', { name: 'value' }, {
                headers: { appContext: 'ADMINCONSOLE' }
            });
            expect(response.data).toEqual({ ok: true, received: { name: 'value' } });
            const request = mock.requests[0];
            expect(request.headers.get('Authorization')).toBe('Bearer jwt-1');
            expect(request.headers.get('appContext')).toBe('ADMINCONSOLE');
            expect(request.headers.get('Content-Type')).toBe('application/json');
        });

        it('omits the Authorization header on public requests and when no token exists', async () => {
            const mock = createMockFetch({
                'GET /api/public': { body: {} },
                'POST /api/public': { body: {} }
            });
            const api = new AdminApiClient(() => 'jwt-1', mock.fetchFn);
            await api.get('/api/public', { auth: false });
            expect(mock.requests[0].headers.get('Authorization')).toBeNull();
            await api.post('/api/public', { a: 1 }, { auth: false });
            expect(mock.requests[1].headers.get('Authorization')).toBeNull();
            const noTokenApi = new AdminApiClient(() => undefined, mock.fetchFn);
            await noTokenApi.get('/api/public');
            expect(mock.requests[2].headers.get('Authorization')).toBeNull();
        });

        it('passes string bodies unchanged and leaves Content-Type to the caller', async () => {
            const mock = createMockFetch({
                'PUT /api/raw': (request) => ({ body: { received: request.body } })
            });
            const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
            await api.put('/api/raw', 'raw-body', { headers: { 'Content-Type': 'text/plain' } });
            const request = mock.requests[0];
            expect(request.body).toBe('raw-body');
            expect(request.headers.get('Content-Type')).toBe('text/plain');
        });

        it('notifies token-invalid handlers on 401 error.token.invalid and service handlers on 503', async () => {
            const mock = createMockFetch({
                'GET /api/invalid': { status: 401, body: TOKEN_INVALID_DATA },
                'GET /api/other401': { status: 401, body: 'other' },
                'GET /api/down': { status: 503, body: 'unavailable' },
                'GET /api/public401': { status: 401, body: TOKEN_INVALID_DATA }
            });
            const invalid = vi.fn();
            const unavailable = vi.fn();
            const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
            const offInvalid = api.onTokenInvalid(invalid);
            const offUnavailable = api.onServiceUnavailable(unavailable);
            await expect(api.get('/api/invalid')).rejects.toMatchObject({ status: 401 });
            await expect(api.get('/api/other401')).rejects.toMatchObject({ status: 401 });
            await expect(api.get('/api/down')).rejects.toMatchObject({ status: 503 });
            await expect(api.get('/api/public401', { auth: false })).rejects.toMatchObject({ status: 401 });
            expect(invalid).toHaveBeenCalledTimes(1);
            expect(unavailable).toHaveBeenCalledTimes(1);
            offInvalid();
            offUnavailable();
            await expect(api.get('/api/invalid')).rejects.toBeInstanceOf(ApiError);
            expect(invalid).toHaveBeenCalledTimes(1);
            expect(unavailable).toHaveBeenCalledTimes(1);
        });

        it('uses a default 10s timeout for regular API requests and emits ApiError timeout', async () => {
            vi.useFakeTimers();
            let aborted = false;
            const fetchFn = vi.fn((_input: string, init?: RequestInit) => new Promise<Response>(() => {
                init?.signal?.addEventListener('abort', () => {
                    aborted = true;
                });
            }));
            const api = new AdminApiClient(() => 'jwt', fetchFn);
            const promise = api.get('/api/slow');
            const expectation = expect(promise).rejects.toMatchObject({ status: 0, statusText: 'timeout' });
            await vi.advanceTimersByTimeAsync(10001);
            await expectation;
            expect(aborted).toBe(true);
        });

        it('downloads authenticated blobs without putting the token in the URL', async () => {
            const blob = new Blob(['binary-content'], { type: 'application/pdf' });
            const mock = createMockFetch({
                'GET /api/download': () => makeBlobResponse(blob, {
                    'Content-Type': 'application/pdf',
                    'Content-Disposition': 'attachment; filename="report.pdf"'
                })
            });
            const api = new AdminApiClient(() => 'secret-jwt', mock.fetchFn);
            const result = await api.downloadBlob('/api/download');
            expect(result.blob).toBe(blob);
            expect(result.contentType).toBe('application/pdf');
            expect(result.response.headers.get('Content-Disposition')).toContain('report.pdf');
            expect(mock.requests[0].headers.get('Authorization')).toBe('Bearer secret-jwt');
            expect(mock.requests[0].url).not.toContain('secret-jwt');
        });

        it('falls back to arrayBuffer or text when a response has no blob method', async () => {
            const arrayResponse = {
                ok: true,
                status: 200,
                statusText: 'OK',
                headers: new Headers({ 'Content-Type': 'application/octet-stream' }),
                arrayBuffer: async () => new TextEncoder().encode('data').buffer,
                text: async () => ''
            } as unknown as Response;
            const textResponse = {
                ok: true,
                status: 200,
                statusText: 'OK',
                headers: new Headers(),
                text: async () => 'text-data'
            } as unknown as Response;
            const fetchFn = vi.fn()
                .mockResolvedValueOnce(arrayResponse)
                .mockResolvedValueOnce(textResponse);
            const api = new AdminApiClient(() => 'jwt', fetchFn);
            const first = await api.downloadBlob('/api/a');
            expect(first.blob.size).toBe(4);
            const second = await api.downloadBlob('/api/b');
            expect(await second.blob.text()).toBe('text-data');
        });

        it('throws ApiError with parsed body for failed blob requests and handles timeouts', async () => {
            vi.useFakeTimers();
            const mock = createMockFetch({
                'GET /api/error': { status: 404, body: 'not-found' }
            });
            const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
            await expect(api.downloadBlob('/api/error')).rejects.toMatchObject({ status: 404, data: 'not-found' });

            let signal: AbortSignal | undefined;
            const slowFetch = vi.fn((_input: string, init?: RequestInit) => {
                signal = init?.signal || undefined;
                return new Promise<Response>(() => undefined);
            });
            const slowApi = new AdminApiClient(() => 'jwt', slowFetch);
            const promise = slowApi.downloadBlob('/api/slow', 100);
            const expectation = expect(promise).rejects.toMatchObject({ statusText: 'timeout' });
            await vi.advanceTimersByTimeAsync(150);
            await expectation;
            expect(signal?.aborted).toBe(true);
        });

        it('uploads binaries with Authorization, Content-Type and parses response text', async () => {
            const mock = createMockFetch({
                'PUT /api/binary': (request) => ({
                    body: { received: request.headers.get('Content-Type') }
                })
            });
            const api = new AdminApiClient(() => 'jwt-up', mock.fetchFn);
            const response = await api.putBinary<Record<string, unknown>>('/api/binary', new Blob(['abc']), 'application/octet-stream');
            expect(response.data).toEqual({ received: 'application/octet-stream' });
            const request = mock.requests[0];
            expect(request.headers.get('Authorization')).toBe('Bearer jwt-up');
            expect(request.headers.get('Content-Type')).toBe('application/octet-stream');
        });
    });

    describe('AdminSecurityService', () => {
        it('requests, stores and clears the admin console context in memory only', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/authentication/token/ADMINCONSOLE': {
                    body: {
                        token: 'init-jwt',
                        appContext: 'ADMINCONSOLE',
                        expiresOn: 1234,
                        passwordRequired: true
                    }
                }
            });
            const logger = makeLogger();
            let security: AdminSecurityService;
            const api = new AdminApiClient(() => security.getToken(), mock.fetchFn);
            security = new AdminSecurityService(api, logger);
            expect(security.isAuthenticated()).toBe(false);
            expect(security.getToken()).toBeUndefined();

            const context = await security.requestInitToken();
            expect(context.token).toBe('init-jwt');
            const request = mock.requests[0];
            expect(request.headers.get('appContext')).toBe('ADMINCONSOLE');
            expect(request.headers.get('Authorization')).toBeNull();

            security.storeSecurityContext(context);
            expect(security.getToken()).toBe('init-jwt');
            expect(security.isPasswordRequired()).toBe(true);
            expect(security.isAuthenticated()).toBe(false);

            security.storeSecurityContext({ ...context, isLoggedIn: true });
            expect(security.isAuthenticated()).toBe(true);
            security.isPasswordRequired(false);
            expect(security.isPasswordRequired()).toBe(false);
            security.logout();
            expect(security.getToken()).toBeUndefined();
            expect(security.isAuthenticated()).toBe(false);
            expect(security.getSecurityContext()).toEqual({});
            expect(localStorage.length).toBe(0);
            expect(sessionStorage.length).toBe(0);
        });

        it('logs in, renews with Authorization/appContext and reports login countdown', async () => {
            const mock = createMockFetch({
                'POST /api/adminconsole/authentication/login/ADMINCONSOLE': {
                    body: { token: 'login-jwt', appContext: 'ADMINCONSOLE', passwordRequired: true }
                },
                'GET /api/adminconsole/authentication/renew/ADMINCONSOLE': {
                    body: { token: 'renewed-jwt', appContext: 'ADMINCONSOLE', passwordRequired: true }
                },
                'GET /api/adminconsole/authentication/wait': { body: 15 }
            });
            const logger = makeLogger();
            let token: string | undefined = 'old-jwt';
            const api = new AdminApiClient(() => token, mock.fetchFn);
            const security = new AdminSecurityService(api, logger);
            const login = await security.login('secret');
            expect(login.token).toBe('login-jwt');
            expect(mock.requests[0].body).toEqual({ currentPassword: 'secret' });
            expect(mock.requests[0].headers.get('appContext')).toBe('ADMINCONSOLE');
            expect(mock.requests[0].headers.get('Authorization')).toBeNull();

            token = 'old-jwt';
            const renewed = await security.renewToken();
            expect(renewed.token).toBe('renewed-jwt');
            expect(mock.requests[1].headers.get('Authorization')).toBe('Bearer old-jwt');
            expect(mock.requests[1].headers.get('appContext')).toBe('ADMINCONSOLE');

            expect(await security.isLoginAvailable()).toBe(15);
            expect(mock.requests[2].headers.get('Authorization')).toBeNull();
        });

        it('reports login, renew and countdown errors and rejects initial token failure with backend data', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/authentication/token/ADMINCONSOLE': { status: 503, body: { reason: 'down' } },
                'POST /api/adminconsole/authentication/login/ADMINCONSOLE': { status: 401, body: 'error.credentials.invalid' },
                'GET /api/adminconsole/authentication/renew/ADMINCONSOLE': { status: 401, body: 'error.token.invalid' },
                'GET /api/adminconsole/authentication/wait': { status: 500, body: 'failed' }
            });
            const logger = makeLogger();
            const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
            const security = new AdminSecurityService(api, logger);
            await expect(security.requestInitToken()).rejects.toEqual({ reason: 'down' });
            await expect(security.login('bad')).rejects.toMatchObject({ status: 401 });
            await expect(security.renewToken()).rejects.toMatchObject({ status: 401 });
            expect(await security.isLoginAvailable()).toBe(0);
            expect(logger.error).toHaveBeenCalled();
        });
    });

    describe('SettingsService', () => {
        it('loads locale settings, applies language and document title, and saves locale', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/settings': {
                    body: { name: 'Deutsch', country: 'DE', language: 'de', timezone: 'Europe/Berlin', clock24: true }
                },
                'PUT /api/adminconsole/settings': (request) => ({ body: request.body })
            });
            const i18n = createI18n(settingsMessages, 'en');
            const logger = makeLogger();
            const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
            const settings = new SettingsService(api, i18n, logger);
            expect(settings.getLocale().language).toBe('de');
            expect(settings.getSupportedLanguageList()).toEqual([
                { id: 'en', name: 'en_US', languageName: 'English', translationKey: 'EN' },
                { id: 'de', name: 'de_DE', languageName: 'Deutsch', translationKey: 'DE' }
            ]);
            const loaded = await settings.load();
            expect(loaded.language).toBe('de');
            expect(i18n.locale.value).toBe('de');
            expect(document.title).toBe('eBlocker Einstellungen');
            expect(mock.requests[0].headers.get('Authorization')).toBe('Bearer jwt');

            const saved = await settings.setLocale({ language: 'en', timezone: 'UTC', country: 'US', name: 'English' });
            expect(saved.language).toBe('en');
            expect(i18n.locale.value).toBe('en');
            expect(document.title).toBe('eBlocker Settings');
            expect(mock.requests[1].body).toMatchObject({ language: 'en', timezone: 'UTC' });
            expect(settings.getDefaultLocale()).toMatchObject({ language: 'en', country: 'US' });
        });

        it('rejects and logs when settings cannot be loaded', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/settings': { status: 500, body: 'failed' }
            });
            const i18n = createI18n(settingsMessages, 'en');
            const logger = makeLogger();
            const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
            const settings = new SettingsService(api, i18n, logger);
            await expect(settings.load()).rejects.toBeInstanceOf(ApiError);
            expect(logger.error).toHaveBeenCalledWith('Cannot load settings: ', expect.anything());
        });
    });

    describe('ConsoleService', () => {
        it('loads console url, exposes navigation helpers and stores pause handoff token', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/console/ip': { body: 'https://192.168.3.10:3443' }
            });
            const i18n = createI18n(settingsMessages, 'en');
            const logger = makeLogger();
            const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
            const consoleService = new ConsoleService(api, logger);
            expect(consoleService.isInitialized()).toBe(false);
            expect(consoleService.showDashboardButton()).toBe(false);
            const url = await consoleService.init();
            expect(url).toBe('https://192.168.3.10:3443');
            expect(consoleService.isInitialized()).toBe(true);
            expect(consoleService.showDashboardButton()).toBe(true);
            expect(consoleService.getDashboardUrl()).toBe('https://192.168.3.10:3443/dashboard/');
            expect(mock.requests[0].headers.get('Scheme')).toBe(window.location.protocol);
            expect(mock.requests[0].headers.get('Authorization')).toBe('Bearer jwt');

            {
                const openSpy = vi.spyOn(window, 'open').mockImplementation(() => null);
                consoleService.goToDashboard(false);
                expect(openSpy).toHaveBeenCalledWith('https://192.168.3.10:3443/dashboard/', 'eblocker.dashboard');
                consoleService.goToDashboard(false, 'paused');
                expect(openSpy).toHaveBeenCalledWith('https://192.168.3.10:3443/dashboard/#!/action/scroll/paused', 'eblocker.dashboard');
                consoleService.goToSetup(false);
                expect(openSpy).toHaveBeenCalledWith('https://192.168.3.10:3443/setup/', 'eblocker.setup');
                consoleService.goToDashboardMobileWizard(false);
                expect(openSpy).toHaveBeenCalledWith('https://192.168.3.10:3443/dashboard/#!/wizard/eblockerMobile', 'eblocker.dashboard');
                expect((consoleService as unknown as { goToStaticHelp?: unknown }).goToStaticHelp).toBeUndefined();
                consoleService.goToConsoleAnon(false);
                expect(openSpy).toHaveBeenCalledWith('https://192.168.3.10:3443/#/anonymization', 'eblocker.console.anon');
                consoleService.goToPausedDashboard(false, { getToken: () => 'pause-jwt' });
                expect(openSpy).toHaveBeenCalledWith('/dashboard/#!/action/pause', 'eblocker.dashboard.paused');
                const raw = localStorage.getItem(PAUSE_HANDOFF_KEY);
                expect(raw).toContain('pause-jwt');
                const stored = JSON.parse(raw as string);
                expect(stored.expiresAt).toBeGreaterThan(Date.now());
                expect(stored.expiresAt).toBeLessThanOrEqual(Date.now() + 60000);
                expect(consumePauseHandoff(window)).toBe('pause-jwt');
                expect(consoleService.getDashboardPausedUrl()).toBe('/dashboard/#!/action/pause');
                expect(consoleService.preparePauseNavigation({ getToken: () => undefined })).toBe('/dashboard/#!/action/pause');
                expect(localStorage.getItem(PAUSE_HANDOFF_KEY)).toBeNull();
            }

            expect(consoleService.isPageSpinner()).toBe(false);
            expect(consoleService.isPageSpinner(true)).toBe(true);
            expect(consoleService.isGlobalSpinner(true)).toBe(true);
            expect(consoleService.initiallyShowNavBar()).toBe(false);
            expect(consoleService.initiallyShowNavBar(true)).toBe(true);
        });

        it('handles console URL errors without rejecting and ignores navigation without URL', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/console/ip': { status: 500, body: 'failed' }
            });
            const i18n = createI18n(settingsMessages, 'en');
            const logger = makeLogger();
            const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
            const consoleService = new ConsoleService(api, logger);
            const openSpy = vi.spyOn(window, 'open').mockImplementation(() => null);
            expect(await consoleService.init()).toBeUndefined();
            expect(consoleService.isInitialized()).toBe(false);
            consoleService.goToDashboard(false);
            consoleService.goToSetup(false);
            consoleService.goToDashboardMobileWizard(false);
            consoleService.goToConsoleAnon(false);
            expect(openSpy).not.toHaveBeenCalled();
            expect(logger.error).toHaveBeenCalled();
        });
    });

    describe('SplashService', () => {
        it('loads, saves and tracks splash screen state', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/splash': { body: true },
                'POST /api/adminconsole/splash': { body: {} }
            });
            const logger = makeLogger();
            const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
            const splash = new SplashService(api, logger);
            expect(splash.getValue()).toBeUndefined();
            expect(splash.hasBeenShown()).toBe(false);
            expect((await splash.get()).data).toBe(true);
            expect(splash.getValue()).toBe(true);
            expect(splash.hasBeenShown(true)).toBe(true);
            await splash.set(false);
            expect(splash.getValue()).toBe(false);
            expect(mock.requests[1].body).toBe(false);
        });

        it('logs and rejects splash errors', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/splash': { status: 500, body: 'failed' }
            });
            const logger = makeLogger();
            const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
            const splash = new SplashService(api, logger);
            await expect(splash.get()).rejects.toBeInstanceOf(ApiError);
            expect(splash.getValue()).toBeUndefined();
            expect(logger.error).toHaveBeenCalled();
        });
    });

    describe('FileDownloadService', () => {
        it('extracts filenames from Content-Disposition headers', () => {
            expect(extractFilename(undefined, 'fallback.bin')).toBe('fallback.bin');
            expect(extractFilename('attachment; filename="report.pdf"', 'fallback.bin')).toBe('report.pdf');
            expect(extractFilename('attachment; filename=plain.txt', 'fallback.bin')).toBe('plain.txt');
            expect(extractFilename("attachment; filename*=UTF-8''hello%20world.txt", 'fallback.bin')).toBe('hello world.txt');
            expect(extractFilename('attachment; filename="%E0%A4%A"', 'fallback.bin')).toBe('%E0%A4%A');
            expect(extractFilename('inline', 'fallback.bin')).toBe('fallback.bin');
        });

        it('downloads via Authorization header, triggers blob download and revokes the URL', async () => {
            vi.useFakeTimers();
            const blob = new Blob(['csv-data'], { type: 'text/csv' });
            const mock = createMockFetch({
                'GET /api/adminconsole/recorder/results/csv': () => makeBlobResponse(blob, {
                    'Content-Type': 'text/csv; charset=utf-8',
                    'Content-Disposition': "attachment; filename*=UTF-8''transactions.csv"
                })
            });
            const createObjectURL = vi.fn(() => 'blob:mock-url');
            const revokeObjectURL = vi.fn();
            Object.defineProperty(window.URL, 'createObjectURL', { value: createObjectURL, configurable: true, writable: true });
            Object.defineProperty(window.URL, 'revokeObjectURL', { value: revokeObjectURL, configurable: true, writable: true });
            const clickSpy = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
            const logger = makeLogger();
            const api = new AdminApiClient(() => 'csv-jwt', mock.fetchFn);
            const service = new FileDownloadService(api, logger);

            const filename = await service.download('/api/adminconsole/recorder/results/csv', 'fallback.csv', {
                contentType: 'text/csv'
            });
            expect(filename).toBe('transactions.csv');
            expect(clickSpy).toHaveBeenCalledTimes(1);
            expect(createObjectURL).toHaveBeenCalledTimes(1);
            expect(mock.requests[0].headers.get('Authorization')).toBe('Bearer csv-jwt');
            expect(mock.requests[0].url).toBe('/api/adminconsole/recorder/results/csv');
            expect(mock.requests[0].url).not.toContain('csv-jwt');
            await vi.advanceTimersByTimeAsync(1001);
            expect(revokeObjectURL).toHaveBeenCalledWith('blob:mock-url');
        });

        it('returns blob metadata through fetchBlob and rejects when browser downloads are unsupported', async () => {
            const blob = new Blob(['abc'], { type: 'application/octet-stream' });
            const mock = createMockFetch({
                'GET /api/file': () => makeBlobResponse(blob, {
                    'Content-Type': 'application/octet-stream',
                    'Content-Disposition': 'attachment; filename="file.bin"'
                })
            });
            const logger = makeLogger();
            const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
            const service = new FileDownloadService(api, logger);
            const result = await service.fetchBlob('/api/file', 'default.bin');
            expect(result.filename).toBe('file.bin');
            expect(result.contentType).toBe('application/octet-stream');
            expect(result.blob).toBe(blob);

            Object.defineProperty(window.URL, 'createObjectURL', { value: undefined, configurable: true, writable: true });
            await expect(service.download('/api/file', 'default.bin')).rejects.toBe('download-not-supported');
            expect(logger.error).toHaveBeenCalled();
        });
    });

    describe('Registration, setup, Tos, customer info and upsell services', () => {
        it('loads and caches registration info, evaluates licenses and resets', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/registration': {
                    body: {
                        deviceId: 'eb-1',
                        deviceName: 'Test',
                        registrationState: 'OK',
                        licenseType: 'lifetime',
                        deviceRegisteredBy: 'user@example.org',
                        deviceRegisteredAt: '2026-01-01T10:00:00Z',
                        licenseLifetime: false,
                        licenseNotValidAfter: '2020-01-01T10:00:00Z',
                        productInfo: { productName: 'eBlocker', productFeatures: ['BAS', 'PRO', 'EVL_FAM'] }
                    }
                },
                'DELETE /api/adminconsole/registration': { body: {} }
            });
            const notifications = new NotificationStore();
            const logger = makeLogger();
            const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
            const service = new RegistrationService(api, notifications, logger);
            const response = await service.loadRegistrationInfo();
            expect(response.data.productInfo?.productFeatures).toEqual(['BAS', 'PRO', 'EVL_FAM']);
            expect(service.getProductInfo()?.productName).toBe('eBlocker');
            const info = service.getRegistrationInfo();
            expect(info?.isRegistered).toBe(true);
            expect(info?.licenseExpired).toBe(true);
            expect(info?.deviceRegisteredAt).toBeInstanceOf(Date);
            expect(info?.licenseNotValidAfter).toBeInstanceOf(Date);
            expect(service.hasProductKey('WOL')).toBe(true);
            expect(service.hasProductKey('PRO')).toBe(true);
            expect(service.hasProductKey('FAM')).toBe(false);
            expect(service.isEvaluationLicense()).toBe(true);
            expect(service.isRegistered()).toBe(true);
            await service.loadRegistrationInfo();
            expect(mock.count('GET', '/api/adminconsole/registration')).toBe(1);
            await service.loadRegistrationInfo(true);
            expect(mock.count('GET', '/api/adminconsole/registration')).toBe(2);

            await service.reset();
            expect(mock.count('DELETE', '/api/adminconsole/registration')).toBe(1);
            service.invalidateCache();
            expect(mock.count('GET', '/api/adminconsole/registration')).toBe(2);
        });

        it('registers, handles confirmation, maps backend errors and notifies on reset failure', async () => {
            let responseBody: Record<string, unknown> = {
                deviceId: 'eb-2',
                registrationState: 'OK',
                productInfo: { productFeatures: ['BAS'] }
            };
            let status = 200;
            const mock = createMockFetch({
                'POST /api/adminconsole/registration': () => ({ status, body: responseBody }),
                'DELETE /api/adminconsole/registration': { status: 500, body: 'failed' },
                'GET /api/adminconsole/registration': { status: 500, body: 'failed' }
            });
            const notifications = new NotificationStore();
            const logger = makeLogger();
            const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
            const service = new RegistrationService(api, notifications, logger);

            const registered = await service.register({ emailAddress: 'user@example.org' });
            expect(registered).toMatchObject({ deviceId: 'eb-2', isRegistered: true });

            responseBody = { needsConfirmation: true };
            const confirmation = await service.register({ emailAddress: 'user@example.org' });
            expect(confirmation).toMatchObject({ data: { needsConfirmation: true } });

            status = 400;
            responseBody = { error: 'x' };
            // responseBody is returned directly as text unless stringified; use string body below.
            mock.route('POST', '/api/adminconsole/registration', { status: 400, body: 'error.email.invalid' });
            await expect(service.register({})).rejects.toBe('ERROR_EMAIL_INVALID');

            mock.route('POST', '/api/adminconsole/registration', { status: 400, body: '' });
            await expect(service.register({})).rejects.toBe('FILL_IN_ALL_FIELDS');

            mock.route('POST', '/api/adminconsole/registration', { status: 500, body: 'failed' });
            await expect(service.register({})).rejects.toBe('REGISTRATION_NOT_POSSIBLE');
            expect(notifications.items.length).toBeGreaterThan(0);

            await expect(service.reset()).rejects.toBeInstanceOf(ApiError);
            await expect(service.loadRegistrationInfo()).rejects.toBe('failed');
        });

        it('maps the local license mode from registration and setup responses', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/registration': {
                    body: {
                        deviceId: 'eb-local-1',
                        deviceName: 'My eBlocker',
                        registrationState: 'OK_UNREGISTERED',
                        licenseType: 'NONE',
                        localMode: true,
                        productInfo: { productId: 'FAMLFT', productName: 'eBlocker Family Lifetime (Cube)', productFeatures: ['WOL', 'BAS', 'PRO', 'FAM'] }
                    }
                },
                'GET /api/adminconsole/setup/info': {
                    body: { setupRequired: false, registrationAvailable: false, localMode: true }
                }
            });
            const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
            const notifications = new NotificationStore();
            const service = new RegistrationService(api, notifications, makeLogger());
            expect(service.isLocalMode()).toBe(false);
            await service.loadRegistrationInfo();
            expect(service.isLocalMode()).toBe(true);
            expect(service.getRegistrationInfo()?.localMode).toBe(true);
            expect(service.isRegistered()).toBe(true);
            const setup = new SetupService(api);
            expect((await setup.getInfo()).data.localMode).toBe(true);
        });

        it('provides setup info cache, TOS extraction and setup execution flag', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/setup/info': {
                    body: {
                        setupRequired: true,
                        registrationAvailable: true,
                        tosContainer: {
                            text: { en: 'English TOS', de: 'Deutsche AGB' },
                            date: '2026-01-02',
                            version: '3'
                        }
                    }
                }
            });
            const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
            const setup = new SetupService(api);
            const info = await setup.getInfo();
            expect(info.data.setupRequired).toBe(true);
            await setup.getInfo();
            expect(mock.count('GET', '/api/adminconsole/setup/info')).toBe(1);
            const tos = await setup.getTos('de');
            expect(tos.licenseText).toBe('Deutsche AGB');
            expect(tos.licenseVersion).toBe('3');
            expect(tos.licenseDate).toBe(Date.parse('2026-01-02'));
            expect((await setup.getTosHtml('fr')).licenseText).toBeUndefined();
            expect(setup.hasSetupBeenExecuted()).toBe(false);
            expect(setup.hasSetupBeenExecuted(true)).toBe(true);
            expect(setup.hasSetupBeenExecuted()).toBe(true);
        });

        it('loads and caches TOS, resets cache on error, and maps language text', async () => {
            let fail = true;
            const mock = createMockFetch({
                'GET /api/adminconsole/tos': () => fail
                    ? { status: 500, body: 'failed' }
                    : { body: { text: { en: 'Terms EN', de: 'Terms DE' }, date: '2026-02-03', version: '1.1' } }
            });
            const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
            const tos = new TosService(api);
            await expect(tos.loadTos()).rejects.toBeInstanceOf(ApiError);
            fail = false;
            const view = await tos.getTos('de');
            expect(view.licenseText).toBe('Terms DE');
            expect(view.licenseVersion).toBe('1.1');
            expect(view.licenseDate).toBe(Date.parse('2026-02-03'));
            await tos.getTosHtml('en');
            expect(mock.count('GET', '/api/adminconsole/tos')).toBe(2);
        });

        it('reads, saves and removes customer info and encodes upsell features', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/customerInfo': { body: { content: { MENU: { LABEL: 'Donate' } } } },
                'POST /api/adminconsole/customerInfo': (request) => ({ body: request.body }),
                'DELETE /api/adminconsole/customerInfo': { body: {} },
                'GET /api/adminconsole/upsellInfo/PRO%20FAM': { body: { upsellInfoList: [] } }
            });
            const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
            const customerInfo = new CustomerInfoService(api);
            expect((await customerInfo.getCustomerInfo()).data).toMatchObject({ content: { MENU: { LABEL: 'Donate' } } });
            await customerInfo.save({ content: {} });
            expect(mock.requests[1].body).toEqual({ content: {} });
            await customerInfo.remove();
            expect(mock.count('DELETE', '/api/adminconsole/customerInfo')).toBe(1);
            const upsell = new UpsellService(api);
            expect((await upsell.getUpsellInfo('PRO FAM')).data).toEqual({ upsellInfoList: [] });
        });
    });

    describe('UpdateService', () => {
        it('loads and saves update status, automation configuration and check', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/updates/status': { body: { updatesAvailable: true } },
                'POST /api/adminconsole/updates/status': (request) => ({ body: request.body }),
                'GET /api/adminconsole/updates/autoupdate': { body: { automaticUpdatesActivated: true } },
                'POST /api/adminconsole/updates/automaticUpdatesStatus': (request) => ({ body: request.body }),
                'POST /api/adminconsole/updates/automaticUpdatesConfig': (request) => ({ body: request.body }),
                'GET /api/adminconsole/updates/check': { body: {} }
            });
            const i18n = createI18n(settingsMessages, 'en');
            const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
            const update = new UpdateService(api, i18n);
            expect((await update.getStatus()).data.updatesAvailable).toBe(true);
            await update.setStatus({ updating: true });
            expect(mock.requests[1].body).toEqual({ updating: true });
            await update.getAutoUpdateInfo();
            await update.setAutoUpdateStatus(true);
            expect(mock.requests[3].body).toEqual({ automaticUpdatesActivated: true });
            await update.setAutoUpdateConfig({ beginHour: 1, beginMin: 0, endHour: 2, endMin: 0 });
            await update.checkForUpdates();
            expect(mock.requests[5].url).toBe('/api/adminconsole/updates/check');
        });

        it('builds updating status display data and progress', () => {
            const i18n = createI18n(settingsMessages, 'en');
            const api = new AdminApiClient(() => 'jwt', vi.fn());
            const update = new UpdateService(api, i18n);
            expect(update.getUpdatingStatus(undefined)).toBeUndefined();
            expect(update.getUpdatingStatus({})).toBeUndefined();
            const status = update.getUpdatingStatus({
                updatingStatus: {
                    projectVersion: '4.1.2',
                    listsPacketVersion: '20261218010203',
                    lastAutomaticUpdate: '2026-12-18T03:00:00Z',
                    nextAutomaticUpdate: 'not-a-date',
                    updateablePackages: ['a', 'b'],
                    updateProgress: ['x', 'y']
                }
            });
            expect(status).toBeDefined();
            expect(status?.displayDeviceVersion).toBe('4.1.2');
            expect(status?.displayFilterVersion).toBe('2026-12-18-01-02-03');
            expect(status?.displayLastUpdate).not.toBe('-');
            expect(status?.displayNextUpdate).toBe('-');
            expect(status?.progress).toBe(22);
            expect(update.getUpdatingStatus({
                updatingStatus: { updateablePackages: ['a'], updateProgress: ['1', '2', '3', '4', '5', '6'] }
            })?.progress).toBe(100);
            expect(update.getUpdatingStatus({ updatingStatus: { lastAutomaticUpdate: '', nextAutomaticUpdate: '' } }))
                .toMatchObject({ displayLastUpdate: '-', displayNextUpdate: '-', progress: 0 });
            const waitLine = 'Update: waiting for quiet network: active traffic, deferring automatic installation for up to 900 seconds';
            const waitingStatus = update.getUpdatingStatus({
                updatingStatus: { updateablePackages: ['a'], updateProgress: [waitLine] }
            });
            expect(waitingStatus?.waitingForQuietNetwork).toBe(true);
            expect(waitingStatus?.progress).toBe(0);

            for (const resumeLine of [
                'Update: waiting for quiet network: network quiet, proceeding after 30 seconds',
                'Update: waiting for quiet network: deferral limit reached, proceeding after 900 seconds',
                'Update: waiting for quiet network: manual update requested, proceeding after 5 seconds'
            ]) {
                const resumed = update.getUpdatingStatus({
                    updatingStatus: {
                        updateablePackages: ['a'],
                        updateProgress: [waitLine, resumeLine, 'Preparing to unpack .../eblocker-lists_1.0.0_all.deb ...']
                    }
                });
                expect(resumed?.waitingForQuietNetwork, resumeLine).toBe(false);
                expect(resumed?.progress, resumeLine).toBe(20);
            }

            const installOutputResumes = update.getUpdatingStatus({
                updatingStatus: {
                    updateablePackages: ['a'],
                    updateProgress: [waitLine, 'Get:1 http://example.invalid eblocker-icapserver 4.6.14 all [1 kB]']
                }
            });
            expect(installOutputResumes?.waitingForQuietNetwork).toBe(false);
            expect(installOutputResumes?.progress).toBe(20);

            const counterCancelStatus = update.getUpdatingStatus({
                updatingStatus: {
                    updateablePackages: ['a'],
                    updateProgress: [waitLine, 'Update: traffic counters unavailable, proceeding']
                }
            });
            expect(counterCancelStatus?.waitingForQuietNetwork).toBe(false);
            expect(counterCancelStatus?.progress).toBe(0);

            const manualSkipStatus = update.getUpdatingStatus({
                updatingStatus: {
                    updateablePackages: ['a'],
                    updateProgress: ['Update: manual update, skipping quiet-network deferral', 'Setting up a ...']
                }
            });
            expect(manualSkipStatus?.waitingForQuietNetwork).toBe(false);
            expect(manualSkipStatus?.progress).toBe(20);

            const noWaitStatus = update.getUpdatingStatus({
                updatingStatus: {
                    updateablePackages: ['a'],
                    updateProgress: ['Preparing to unpack .../a.deb ...', 'Unpacking a ...', 'Setting up a ...']
                }
            });
            expect(noWaitStatus?.waitingForQuietNetwork).toBe(false);
            expect(noWaitStatus?.progress).toBe(60);

            const listOnlyStatus = update.getUpdatingStatus({
                updatingStatus: { updateablePackages: [], updateProgress: [] }
            });
            expect(listOnlyStatus?.waitingForQuietNetwork).toBe(false);
            expect(listOnlyStatus?.progress).toBe(0);

            const runningStatus = update.getUpdatingStatus({
                updatingStatus: { updateablePackages: ['a'], updateProgress: ['x'] }
            });
            expect(runningStatus?.waitingForQuietNetwork).toBe(false);
        });
    });

    describe('System services', () => {
        it('handles events, tasks, diagnostics, factory reset, feature toggles and timezones', async () => {
            const mock = createMockFetch({
                'GET /api/adminconsole/events': { body: [{ id: 1 }] },
                'DELETE /api/adminconsole/events/ALL': { body: {} },
                'GET /api/adminconsole/tasks/log': { body: { task: [{ id: 1 }] } },
                'GET /api/adminconsole/tasks/viewConfig': { body: { enabled: true, hiddenColumns: ['a'] } },
                'PUT /api/adminconsole/tasks/viewConfig': (request) => ({ body: request.body }),
                'GET /api/adminconsole/tasks/stats': { body: { task: { ok: 1 } } },
                'POST /api/adminconsole/diagnostics/report': (request) => ({
                    status: 202,
                    body: { jobId: 'job-1', profile: (request.body as any).profile, state: 'RUNNING' }
                }),
                'GET /api/adminconsole/diagnostics/report': {
                    body: { jobId: 'job-1', profile: 'SUPPORT', state: 'FINISHED' }
                },
                'GET /api/adminconsole/diagnostics/preview': {
                    body: {
                        jobId: 'job-1',
                        profile: 'SUPPORT',
                        state: 'FINISHED',
                        sizeBytes: 1024,
                        fileCount: 1,
                        manifest: {
                            schemaVersion: 1,
                            reportId: 'report-1',
                            profile: 'SUPPORT',
                            scope: 'EXTENDED',
                            anonymization: 'PSEUDONYMIZE',
                            generatedAt: '2026-12-31T10:00:00Z',
                            manifestSha256: 'abc123',
                            sections: [],
                            redactionCounts: {},
                            withheld: []
                        },
                        snippets: [],
                        warnings: []
                    }
                },
                'GET /api/adminconsole/diagnostics/download?jobId=job-1': () => makeBlobResponse(
                    new Blob(['zip-bytes'], { type: 'application/zip' }),
                    {
                        'Content-Type': 'application/zip',
                        'Content-Disposition': 'attachment; filename="diagnostics-report.zip"'
                    }
                ),
                'DELETE /api/adminconsole/diagnostics/report': { status: 204 },
                'POST /api/adminconsole/factoryreset/verify': { body: { token: 'reset-token', expiresAt: 12345 } },
                'POST /api/adminconsole/factoryreset': { body: {} },
                'POST /api/adminconsole/factoryreset/cancel': { body: {} },
                'GET /api/featuretoggle/ip6': { body: true },
                'GET /api/adminconsole/timezone/continents': { body: ['Europe', 'America'] },
                'PUT /api/adminconsole/timezone/continent/countries': (request) => ({ body: ['Berlin', 'Paris'] })
            });
            const logger = makeLogger();
            const notifications = new NotificationStore();
            const api = new AdminApiClient(() => 'jwt', mock.fetchFn);

            const events = new EventService(api, logger);
            expect((await events.getEvents()).data).toEqual([{ id: 1 }]);
            await events.deleteEvents('ALL');

            const tasks = new TasksService(api, logger);
            expect(await tasks.getLog()).toEqual({ task: [{ id: 1 }] });
            expect(await tasks.getConfig()).toMatchObject({ enabled: true });
            expect(await tasks.setConfig({ enabled: false })).toEqual({ enabled: false });
            expect(await tasks.getStats()).toEqual({ task: { ok: 1 } });

            const fileDownload = { download: vi.fn(async () => 'eblocker-diagnostics-report.zip') };
            const diagnostics = new DiagnosticsService(api, logger, fileDownload as any);
            expect(diagnostics.downloadPath).toBe('/api/adminconsole/diagnostics/download');
            const started = await diagnostics.startReportGeneration('SUPPORT');
            expect(started.status).toBe(202);
            expect(started.data).toEqual({ jobId: 'job-1', profile: 'SUPPORT', state: 'RUNNING' });
            expect(mock.find('POST', '/api/adminconsole/diagnostics/report')[0].body).toEqual({ profile: 'SUPPORT' });
            expect((await diagnostics.getReportStatus()).data).toEqual({
                jobId: 'job-1',
                profile: 'SUPPORT',
                state: 'FINISHED'
            });
            expect((await diagnostics.getPreview()).data).toMatchObject({
                jobId: 'job-1',
                profile: 'SUPPORT',
                state: 'FINISHED',
                sizeBytes: 1024,
                fileCount: 1
            });
            expect(diagnostics.downloadReportUrl('job-1')).toBe('/api/adminconsole/diagnostics/download?jobId=job-1');
            expect(diagnostics.downloadReportUrl('job 1/x')).toBe('/api/adminconsole/diagnostics/download?jobId=job%201%2Fx');
            await expect(diagnostics.downloadReport('job-1')).resolves.toBe('eblocker-diagnostics-report.zip');
            expect(fileDownload.download).toHaveBeenCalledWith(
                '/api/adminconsole/diagnostics/download?jobId=job-1',
                'eblocker-diagnostics-report.zip',
                { timeoutMs: 120000 }
            );
            await diagnostics.cancelReport();
            expect(mock.count('DELETE', '/api/adminconsole/diagnostics/report')).toBe(1);
            expect(mock.find('DELETE', '/api/adminconsole/diagnostics/report')[0].headers.get('Authorization')).toBe('Bearer jwt');

            // Legacy string status responses are normalized to the status object shape.
            mock.route('GET', '/api/adminconsole/diagnostics/report', { body: 'RUNNING' });
            expect((await diagnostics.getReportStatus()).data).toEqual({ state: 'RUNNING' });

            const reset = new FactoryResetService(api, notifications, logger);
            expect(await reset.verifyBackup('ref-1', 'pw')).toEqual({ token: 'reset-token', expiresAt: 12345 });
            await reset.cancelVerification('reset-token');
            await reset.factoryReset('reset-token');

            const features = new FeatureToggleService(api, logger);
            expect((await features.isFeatureEnabled('ip6')).data).toBe(true);

            const tz = new TimezoneService(api, logger);
            expect((await tz.getRegions()).data).toEqual(['Europe', 'America']);
            expect((await tz.setRegionAndGetCities('Europe')).data).toEqual(['Berlin', 'Paris']);
            expect(tz.splitTimezone('Europe/Berlin')).toEqual(['Europe', 'Berlin']);
            expect(tz.splitTimezone('Europe/Kiev')).toEqual(['Europe', 'Kiev']);
            expect(tz.splitTimezone('UTC')).toEqual(['UTC']);
        });

        it('logs service errors for events, tasks, diagnostics and feature toggles', async () => {
            const mock = createMockFetch({}, { status: 500, body: 'failed' });
            const logger = makeLogger();
            const notifications = new NotificationStore();
            const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
            await expect(new EventService(api, logger).getEvents()).rejects.toBeInstanceOf(ApiError);
            await expect(new EventService(api, logger).deleteEvents('ALL')).rejects.toBeInstanceOf(ApiError);
            await expect(new TasksService(api, logger).getLog()).rejects.toBeInstanceOf(ApiError);
            await expect(new TasksService(api, logger).getConfig()).rejects.toBeInstanceOf(ApiError);
            await expect(new TasksService(api, logger).setConfig({})).rejects.toBeInstanceOf(ApiError);
            await expect(new TasksService(api, logger).getStats()).rejects.toBeInstanceOf(ApiError);
            const failingDiagnostics = new DiagnosticsService(api, logger, {
                download: vi.fn(async () => {
                    throw new ApiError(409, 'Conflict', 'expired');
                })
            } as any);
            await expect(failingDiagnostics.startReportGeneration()).rejects.toBeInstanceOf(ApiError);
            await expect(failingDiagnostics.getReportStatus()).rejects.toBeInstanceOf(ApiError);
            await expect(failingDiagnostics.getPreview()).rejects.toBeInstanceOf(ApiError);
            await expect(failingDiagnostics.cancelReport()).rejects.toBeInstanceOf(ApiError);
            await expect(failingDiagnostics.downloadReport('job-1')).rejects.toBeInstanceOf(ApiError);
            expect(mock.find('POST', '/api/adminconsole/diagnostics/report').length).toBeGreaterThan(0);
            expect(mock.find('POST', '/api/adminconsole/diagnostics/report')[0].body).toEqual({ profile: 'SHORT' });
            await expect(new FactoryResetService(api, notifications, logger).verifyBackup('ref-1', 'pw')).rejects.toBe('FAILED');
            await expect(new FactoryResetService(api, notifications, logger).factoryReset('token')).rejects.toBe('FAILED');
            await expect(new FactoryResetService(api, notifications, logger).cancelVerification('token')).resolves.toBeUndefined();
            await expect(new FeatureToggleService(api, logger).isFeatureEnabled('x')).rejects.toBeInstanceOf(ApiError);
            await expect(new TimezoneService(api, logger).getRegions()).rejects.toBeInstanceOf(ApiError);
            expect(logger.error).toHaveBeenCalled();
            expect(notifications.items.length).toBe(1);
        });

        it('exports, verifies, imports, uploads, downloads and writes configuration backups', async () => {
            const blob = new Blob(['backup-bytes'], { type: 'application/octet-stream' });
            const mock = createMockFetch({
                'POST /api/configbackup/export': (request) => ({
                    body: {
                        configBackupReference: { fileReference: 'ref-1', passwordRequired: true, signed: true },
                        echo: request.body
                    }
                }),
                'POST /api/configbackup/verify': (request) => ({ body: { warnings: [], echo: request.body } }),
                'POST /api/configbackup/import': (request) => ({ body: { imported: true, echo: request.body } }),
                'PUT /api/configbackup/upload': (request) => ({
                    body: {
                        fileReference: 'ref-1',
                        passwordRequired: true,
                        signed: true,
                        uploaded: true,
                        contentType: request.headers.get('Content-Type')
                    }
                }),
                'GET /api/configbackup/download/ref%201': () => makeBlobResponse(blob, {
                    'Content-Type': 'application/octet-stream',
                    'Content-Disposition': 'attachment; filename="backup.eb"'
                }),
                'GET /api/adminconsole/restore/isBackupAvailable': { body: true },
                'POST /api/adminconsole/restore/verify': (request) => ({ body: { echo: request.body } }),
                'POST /api/adminconsole/restore/import': (request) => ({ body: { echo: request.body } }),
                'POST /api/adminconsole/restore/cancel': { body: {} }
            });
            const logger = makeLogger();
            const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
            const backup = new ConfigBackupService(api, logger);
            expect(await backup.exportConfig('pw')).toMatchObject({
                configBackupReference: { fileReference: 'ref-1', passwordRequired: true, signed: true },
                echo: { passwordRequired: true, password: 'pw' }
            });
            await expect(backup.exportConfig('   ')).rejects.toBe('ADMINCONSOLE.CONFIG_BACKUP.ERROR.PASSWORD_REQUIRED');
            expect(backup.downloadConfigUrl('ref 1')).toBe('/api/configbackup/download/ref%201');
            expect(backup.extractFilename('attachment; filename="backup.eb"')).toBe('backup.eb');
            expect(backup.extractFilename('attachment; filename=plain.eb')).toBe('plain.eb');
            expect(backup.extractFilename('inline')).toBeUndefined();
            expect(backup.extractFilename(undefined)).toBeUndefined();
            const download = await backup.downloadConfig('ref 1');
            expect(download.filename).toBe('backup.eb');
            expect(await download.data.text()).toBe('backup-bytes');
            expect(mock.find('GET', '/api/configbackup/download/ref%201')[0].headers.get('Authorization')).toBe('Bearer jwt');

            expect(await backup.uploadConfig(blob)).toEqual({
                fileReference: 'ref-1',
                passwordRequired: true,
                signed: true,
                uploaded: true,
                contentType: 'application/octet-stream'
            });
            const verifyRequest = {
                fileReference: 'ref-1',
                password: 'pw',
                includeKeys: true,
                allowUnsigned: false,
                clientFileName: 'backup.eb'
            };
            expect(await backup.verifyConfig(verifyRequest)).toEqual({ warnings: [], echo: verifyRequest });
            const importRequest = {
                fileReference: 'ref-1',
                password: 'pw',
                includeKeys: false,
                allowUnsigned: true,
                clientFileName: 'backup.eb'
            };
            expect(await backup.importConfig(importRequest)).toMatchObject({ imported: true, echo: importRequest });

            const restore = new RestoreFromBackupService(api, logger);
            expect((await restore.backupAvailable()).data).toBe(true);
            const restoreVerify = { password: 'pw', includeKeys: true, allowUnsigned: false };
            expect(await restore.verifyConfig(restoreVerify)).toEqual({ echo: restoreVerify });
            const restoreImport = { includeKeys: false, allowUnsigned: true };
            expect(await restore.importConfig(restoreImport)).toEqual({ echo: restoreImport });
            await restore.cancelImport();
        });

        it('maps backup errors including timeout, content-type, 413 and backend error data', async () => {
            const blob = new Blob(['html'], { type: 'text/html' });
            const mock = createMockFetch({
                'POST /api/configbackup/export': { status: 400, body: 'error.backup.invalid' },
                'POST /api/configbackup/verify': { status: 0, statusText: 'timeout', body: '' },
                'PUT /api/configbackup/upload': { status: 413, body: 'too large' },
                'GET /api/configbackup/download/bad': () => makeBlobResponse(blob, { 'Content-Type': 'text/html' }),
                'GET /api/adminconsole/restore/isBackupAvailable': { status: 500, body: 'failed' }
            });
            const logger = makeLogger();
            const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
            const backup = new ConfigBackupService(api, logger);
            await expect(backup.exportConfig('pw')).rejects.toBe('ERROR.BACKUP.INVALID');
            await expect(backup.verifyConfig({
                fileReference: 'ref',
                includeKeys: true,
                allowUnsigned: false
            })).rejects.toBe('ADMINCONSOLE.CONFIG_BACKUP.ERROR.TIMEOUT');
            await expect(backup.uploadConfig(new Blob(['x']))).rejects.toBe('ADMINCONSOLE.CONFIG_BACKUP.ERROR.UPLOAD_TOO_LARGE');
            await expect(backup.downloadConfig('bad')).rejects.toBe('bad content-type');
            await expect(new RestoreFromBackupService(api, logger).backupAvailable()).rejects.toBeInstanceOf(ApiError);
            expect(logger.error).toHaveBeenCalled();
        });

        it('maps the backup v6 contract error codes to upper-case UI locale keys', async () => {
            const mock = createMockFetch({
                'POST /api/configbackup/export': { status: 400, body: 'adminconsole.config_backup.error.password_required' },
                'POST /api/configbackup/verify': { status: 400, body: 'adminconsole.config_backup.error.integrity_failed' },
                'POST /api/configbackup/import': { status: 400, body: 'adminconsole.config_backup.error.unsigned_backup' },
                'POST /api/adminconsole/restore/verify': { status: 400, body: 'adminconsole.config_backup.error.invalid_password' }
            });
            const logger = makeLogger();
            const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
            const backup = new ConfigBackupService(api, logger);
            await expect(backup.exportConfig('pw')).rejects.toBe('ADMINCONSOLE.CONFIG_BACKUP.ERROR.PASSWORD_REQUIRED');
            await expect(backup.verifyConfig({
                fileReference: 'ref',
                password: 'pw',
                includeKeys: true,
                allowUnsigned: true
            })).rejects.toBe('ADMINCONSOLE.CONFIG_BACKUP.ERROR.INTEGRITY_FAILED');
            await expect(backup.importConfig({
                fileReference: 'ref',
                password: 'pw',
                includeKeys: true,
                allowUnsigned: false
            })).rejects.toBe('ADMINCONSOLE.CONFIG_BACKUP.ERROR.UNSIGNED_BACKUP');
            const restore = new RestoreFromBackupService(api, logger);
            await expect(restore.verifyConfig({ password: 'pw', includeKeys: false, allowUnsigned: false }))
                .rejects.toBe('ADMINCONSOLE.CONFIG_BACKUP.ERROR.INVALID_PASSWORD');
        });
    });

    describe('PasswordService', () => {
        it('enables, disables, initiates, executes and cancels password changes and resets', async () => {
            const mock = createMockFetch({
                'POST /api/adminconsole/authentication/enable': (request) => ({ body: request.body }),
                'POST /api/adminconsole/authentication/disable': (request) => ({ body: request.body }),
                'POST /api/adminconsole/authentication/initiateReset': {
                    body: { resetToken: 'token-1', shutdownGracePeriod: 120 }
                },
                'POST /api/adminconsole/authentication/executeReset': { body: {} },
                'POST /api/adminconsole/authentication/cancelReset': { body: {} }
            });
            const notifications = new NotificationStore();
            const logger = makeLogger();
            const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
            const password = new PasswordService(api, notifications, logger);
            await password.enable({ currentPassword: 'old', newPassword: 'new' });
            expect(mock.requests[0].body).toEqual({ currentPassword: 'old', newPassword: 'new' });
            await password.disable({ currentPassword: 'new' });
            expect(await password.initiateReset()).toEqual({ resetToken: 'token-1', shutdownGracePeriod: 120 });
            await password.executeReset('token-1');
            expect(mock.find('POST', '/api/adminconsole/authentication/executeReset')[0].body)
                .toEqual({ resetToken: 'token-1' });
            await password.cancelReset('token-1');
            expect(mock.find('POST', '/api/adminconsole/authentication/cancelReset')[0].body)
                .toEqual({ resetToken: 'token-1' });
        });

        it('maps 401 to passwordInvalid and other failures to notifications or error keys', async () => {
            const mock = createMockFetch({
                'POST /api/adminconsole/authentication/enable': { status: 401, body: 'invalid' },
                'POST /api/adminconsole/authentication/disable': { status: 500, body: 'failed' },
                'POST /api/adminconsole/authentication/initiateReset': { status: 400, body: 'error.password.reset' },
                'POST /api/adminconsole/authentication/executeReset': { status: 500, body: {} },
                'POST /api/adminconsole/authentication/cancelReset': { status: 500, body: {} }
            });
            const notifications = new NotificationStore();
            const logger = makeLogger();
            const api = new AdminApiClient(() => 'jwt', mock.fetchFn);
            const password = new PasswordService(api, notifications, logger);
            await expect(password.enable({ currentPassword: 'x' })).rejects.toBe('passwordInvalid');
            await expect(password.disable({ currentPassword: 'x' })).rejects.toBeInstanceOf(ApiError);
            expect(notifications.items.length).toBe(1);
            await expect(password.initiateReset()).rejects.toBe('ERROR_PASSWORD_RESET');
            await expect(password.executeReset('x')).rejects.toBe('ADMINCONSOLE.PASSWORD_SERVICE.NOTIFICATION.ERROR_SERVICE_PASSWORD_EXECUTE_RESET');
            await expect(password.cancelReset('x')).rejects.toBe('ADMINCONSOLE.PASSWORD_SERVICE.NOTIFICATION.ERROR_SERVICE_PASSWORD_CANCEL_RESET');
            expect(logger.error).toHaveBeenCalled();
        });
    });
});
