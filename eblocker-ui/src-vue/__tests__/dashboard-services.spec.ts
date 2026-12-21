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
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { createI18n, dashboardMessages } from '../shared/i18n';
import { createLogger } from '../dashboard/logger';
import {
    isAppRoute,
    parseDashboardHash,
    resolveBlockerView,
    routeTitleKind
} from '../dashboard/router';
import {
    DashboardApiClient,
    DashboardSecurityService
} from '../dashboard/services/SecurityService';
import { ConnectionTestService } from '../dashboard/services/ConnectionTestService';
import { MessageService } from '../dashboard/services/MessageService';
import { MessageService as SharedMessageServiceTest } from '../dashboard/services/MessageService';
import {
    convertToStringWithSeparator,
    convertTimeToStringByLanguage,
    extractSafeIframeUrl,
    formatDateLocal,
    formatDuration,
    formatNumberForDisplay,
    getHourMinuteDurationFromMinutes,
    getHourMinuteDurationFromSeconds,
    truncateDomain
} from '../dashboard/utils/format';
import {
    getHourMinuteDurationFromMinutes as hourMinuteFromMinutes
} from '../dashboard/utils/format';
import {
    ebFilter,
    getItemBy,
    removeByProperty,
    sortByProperty,
    sortByPropertyName,
    sortByPropertyWithFallback
} from '../dashboard/utils/arrayUtils';
import { sortingKey, sortByVersion } from '../dashboard/utils/ipUtils';
import {
    computeDailyTime,
    computeRemainingContingents,
    computeRemainingOnlineTime,
    getContingentsOfToday,
    getLatestEndTimeForToday,
    getLongestRemainingContingentChain,
    getNextStartTimeForToday,
    hasContingentsToday,
    isInContingent,
    isOnline
} from '../dashboard/utils/onlineTime';
import { detectDevice } from '../dashboard/utils/deviceDetector';
import { getScreenSize } from '../dashboard/utils/resolution';
import type { DashboardMessage } from '../dashboard/types';
import { createMockFetch, makeResponse } from './helpers';

describe('Dashboard router', () => {
    it('parses default, main and remote dashboard routes', () => {
        expect(parseDashboardHash('')).toEqual({ name: 'main', deviceId: undefined, anchor: undefined });
        expect(parseDashboardHash('#!/main')).toEqual({ name: 'main', deviceId: undefined, anchor: undefined });
        expect(parseDashboardHash('#!/main/2')).toEqual({ name: 'main', deviceId: '2', anchor: undefined });
        expect(parseDashboardHash('#!/main?anchor=PAUSE')).toEqual({ name: 'main', deviceId: undefined, anchor: 'PAUSE' });
        expect(parseDashboardHash('#!/main#MOBILE')).toEqual({ name: 'main', deviceId: undefined, anchor: 'MOBILE' });
        expect(parseDashboardHash('#!/unknown/path')).toEqual({ name: 'main', deviceId: undefined, anchor: undefined });
    });

    it('parses console, action, wizard, logout and redirect routes', () => {
        expect(parseDashboardHash('#!/console')).toEqual({ name: 'console' });
        expect(parseDashboardHash('#!/logout')).toEqual({ name: 'logout' });
        expect(parseDashboardHash('#!/mobileSetup')).toEqual({ name: 'mobile' });
        expect(parseDashboardHash('#!/httpsguide')).toEqual({ name: 'https' });
        expect(parseDashboardHash('#!/action/pause')).toEqual({ name: 'action', action: 'pause', urlToken: undefined });
        expect(parseDashboardHash('#!/action/scroll/PAUSE')).toEqual({ name: 'action', action: 'scroll', urlToken: 'PAUSE' });
        expect(parseDashboardHash('#!/redirect/tx-1/tracker.com')).toEqual({
            name: 'block-options', txid: 'tx-1', originalDomain: 'tracker.com'
        });
        expect(parseDashboardHash('#!/redirect/tx-1/tracker.com/target.com')).toEqual({
            name: 'redirect-options', txid: 'tx-1', originalDomain: 'tracker.com', targetDomain: 'target.com'
        });
        expect(parseDashboardHash('#!/redirect/tx-1/tracker.com?listName=Tracker+%26+Ads')).toEqual({
            name: 'block-options', txid: 'tx-1', originalDomain: 'tracker.com', listName: 'Tracker & Ads'
        });
        expect(parseDashboardHash('#!/redirect/tx-1/tracker.com/target.com?listName=Custom%20List')).toEqual({
            name: 'redirect-options', txid: 'tx-1', originalDomain: 'tracker.com', targetDomain: 'target.com',
            listName: 'Custom List'
        });
    });

    it('parses blocked routes, query parameters and dispatches views', () => {
        const route = parseDashboardHash('#!/blocked/EBLKR_ACCESS_DENIED?target=https%3A%2F%2Fexample.com%2Fa%3Fb%3D1&profileId=5&userId=1&restrictions=TIME_FRAME');
        expect(route.name).toBe('blocked');
        if (route.name === 'blocked') {
            expect(route.type).toBe('EBLKR_ACCESS_DENIED');
            expect(route.view).toBe('access-denied');
            expect(route.params.target).toBe('https://example.com/a?b=1');
            expect(route.params.profileId).toBe('5');
            expect(route.params.restrictions).toBe('TIME_FRAME');
        }
        const malware = parseDashboardHash('#!/blocked/EBLKR_BLOCKED_MALWARE?malware=a%2Cb&target=x');
        if (malware.name === 'blocked') {
            expect(malware.view).toBe('blocked-malware');
            expect(malware.params.malware).toBe('a,b');
        }
        const subview = parseDashboardHash('#!/blocked/EBLKR_ACCESS_DENIED/blocked-whitelisted?target=x');
        if (subview.name === 'blocked') {
            expect(subview.view).toBe('blocked-whitelisted');
        }
        expect(parseDashboardHash('#!/blocked/access-denied?profileId=1').name).toBe('blocked');
        expect(parseDashboardHash('#!/blocked/EBLKR_BLOCKED_ADS_TRACKERS').name).toBe('blocked');
        expect(resolveBlockerView('ERR_SECURE_CONNECT_FAIL')).toBe('blocked-ssl-whitelisted');
        expect(resolveBlockerView('ERR_ACCESS_DENIED')).toBe('access-denied');
        expect(resolveBlockerView('EBLKR_BLOCKED_WHITELISTED')).toBe('blocked-whitelisted');
        expect(resolveBlockerView('SOMETHING_ELSE')).toBe('squid-error');
    });

    it('classifies routes for app shell and title', () => {
        expect(isAppRoute(parseDashboardHash('#!/main'))).toBe(true);
        expect(isAppRoute(parseDashboardHash('#!/action/pause'))).toBe(false);
        expect(isAppRoute(parseDashboardHash('#!/console'))).toBe(false);
        expect(isAppRoute(parseDashboardHash('#!/logout'))).toBe(false);
        expect(routeTitleKind(parseDashboardHash('#!/blocked/x'))).toBe('blocker');
        expect(routeTitleKind(parseDashboardHash('#!/redirect/a/b'))).toBe('redirect');
        expect(routeTitleKind(parseDashboardHash('#!/main'))).toBe('main');
    });
});

describe('Dashboard utilities', () => {
    it('formats durations like the legacy Angular filter', () => {
        expect(formatDuration(0)).toBe('0:00');
        expect(formatDuration(65)).toBe('1:05');
        expect(formatDuration(300)).toBe('5:00');
        expect(formatDuration(3661)).toBe('1:01:01');
    });

    it('truncates long domains and formats numbers with separators', () => {
        expect(truncateDomain('short.example')).toBe('short.example');
        expect(truncateDomain('a'.repeat(120) + 'b'.repeat(120), 200, 100, 100))
            .toBe('a'.repeat(100) + '...' + 'b'.repeat(100));
        expect(truncateDomain(undefined)).toBeUndefined();
        expect(convertToStringWithSeparator(10000009, '\u2008')).toBe('10\u2008000\u2008009');
        expect(formatNumberForDisplay(1000)).toBe('1\u2008000');
        expect(formatNumberForDisplay(0)).toBe('0');
    });

    it('converts times and formats dates by locale', () => {
        expect(convertTimeToStringByLanguage(0, '05', 'en')).toBe('00:05 am');
        expect(convertTimeToStringByLanguage(12, '30', 'en')).toBe('12:30 pm');
        expect(convertTimeToStringByLanguage(13, '05', 'en')).toBe('01:05 pm');
        expect(convertTimeToStringByLanguage(24, '00', 'en')).toBe('12:00 am');
        expect(convertTimeToStringByLanguage(9, '05', 'de')).toBe('09:05 Uhr');
        expect(formatDateLocal(new Date(2026, 11, 18, 12, 0, 0), 'MMM D, YYYY', 'en')).toBe('Dec 18, 2026');
        expect(formatDateLocal(new Date(2026, 11, 18, 12, 0, 0), 'D. MMM YYYY', 'de')).toBe('18. Dez. 2026');
        expect(getHourMinuteDurationFromSeconds(3665, false)).toEqual({ hours: 1, minutes: '01' });
        expect(getHourMinuteDurationFromSeconds(3660, true)).toEqual({ hours: 1, minutes: '01' });
        expect(getHourMinuteDurationFromSeconds(0, false)).toEqual({ hours: 0, minutes: '00' });
        expect(getHourMinuteDurationFromMinutes(90)).toEqual({ hours: 1, minutes: '30' });
        expect(getHourMinuteDurationFromMinutes(60)).toEqual({ hours: 1, minutes: '00' });
        expect(getHourMinuteDurationFromMinutes(9)).toEqual({ hours: 0, minutes: '09' });
        expect(hourMinuteFromMinutes(61)).toEqual({ hours: 1, minutes: '01' });
    });

    it('extracts only safe iframe URLs', () => {
        expect(extractSafeIframeUrl('<iframe src="https://search.example/embed" width="100"></iframe>'))
            .toBe('https://search.example/embed');
        expect(extractSafeIframeUrl('<iframe src="/relative"></iframe>')).toBe('/relative');
        expect(extractSafeIframeUrl('<iframe src="javascript:alert(1)"></iframe>')).toBeUndefined();
        expect(extractSafeIframeUrl('<iframe src="data:text/html,evil"></iframe>')).toBeUndefined();
        expect(extractSafeIframeUrl('<div>no iframe</div>')).toBeUndefined();
        expect(extractSafeIframeUrl(undefined)).toBeUndefined();
    });

    it('handles array utilities and filtering', () => {
        const list = [{ name: 'camel', id: 1 }, { name: 'Ape', id: 2 }, { name: 'Beaver', id: 3 }];
        expect(sortByPropertyName(list).map((item) => item.name)).toEqual(['Ape', 'Beaver', 'camel']);
        expect(sortByProperty(list, 'name').map((item) => item.id)).toEqual([2, 3, 1]);
        expect(sortByPropertyWithFallback([
            { a: 'x', b: 'b' }, { a: 'x', b: 'a' }
        ], 'a', 'b')[0].b).toBe('a');
        expect(getItemBy(list, 'id', 2)?.name).toBe('Ape');
        expect(getItemBy(list, 'id', 9)).toBeUndefined();
        expect(getItemBy(undefined, 'id', 2)).toBeUndefined();
        expect(removeByProperty(list, { name: 'Ape', id: 2 }, 'id').map((item) => item.id)).toEqual([1, 3]);
        expect(ebFilter(list, 'ap', ['name']).map((item) => item.name)).toEqual(['Ape']);
        expect(ebFilter(list, '', ['name'])).toHaveLength(3);
        expect(ebFilter(null, 'x', ['name'])).toEqual([]);
    });

    it('sorts IP addresses by version and value', () => {
        expect(sortingKey('123.45.6.7')).toBe('ipv4_123.045.006.007');
        expect(sortingKey('2a04:5432::1:2:3:4')).toBe('ipv6_2a04:5432:0000:0000:0001:0002:0003:0004');
        expect(sortByVersion(['fe80::1', '192.168.0.100', '::1', '2::', '192.168.0.23']))
            .toEqual(['192.168.0.23', '192.168.0.100', '::1', '2::', 'fe80::1']);
        expect(sortByVersion(undefined)).toEqual([]);
    });

    it('computes online time, daily time and contingents', () => {
        const daily = computeDailyTime({ maxUsageTime: 7200, usedTime: 600, active: true, allowed: true });
        expect(daily.times).toEqual({ total: 7200, remaining: 6600 });
        expect(daily.usage.online).toBe(true);
        const remaining = computeRemainingOnlineTime({ total: 7200, remaining: 6600 });
        expect(remaining.totalTime).toEqual({ hours: 2, minutes: '00' });
        expect(remaining.remainingTime).toEqual({ hours: 1, minutes: '50' });
        expect(remaining.percentageUsed).toBe(9);
        expect(computeRemainingOnlineTime({ total: 0, remaining: 0 }).percentageUsed).toBe(100);

        const timestamp = { dayOfWeek: 5, hour: 12, minute: 0, second: 0 };
        const contingents = [
            { fromMinutes: 8 * 60, tillMinutes: 13 * 60, onDay: 5 },
            { fromMinutes: 13 * 60, tillMinutes: 14 * 60, onDay: 5 },
            { fromMinutes: 15 * 60, tillMinutes: 16 * 60, onDay: 5 },
            { fromMinutes: 0, tillMinutes: 60, onDay: 8 }
        ];
        expect(hasContingentsToday(contingents, timestamp)).toBe(true);
        expect(getContingentsOfToday(contingents, timestamp)).toHaveLength(4);
        expect(getContingentsOfToday(contingents, timestamp)[0].when).toBe('present');
        expect(getLatestEndTimeForToday(contingents, timestamp)?.tillMinutes).toBe(16 * 60);
        expect(getNextStartTimeForToday(contingents, timestamp)?.fromMinutes).toBe(8 * 60);
        expect(getLongestRemainingContingentChain(contingents, timestamp)).toBe(14 * 60);
        const result = computeRemainingContingents(contingents, timestamp, daily);
        expect(result.inContingent).toBe(true);
        expect(result.contingentEndsInHours).toBe(1);
        expect(result.contingentEndsInMinutes).toBe('50');
        const after = { dayOfWeek: 5, hour: 16, minute: 30, second: 0 };
        const future = computeRemainingContingents(contingents, after, daily);
        expect(future.inContingent).toBe(false);
        expect(future.nextContingentThisDay).toBe(false);
        const before = { dayOfWeek: 5, hour: 7, minute: 0, second: 0 };
        const next = computeRemainingContingents(contingents, before, daily);
        expect(next.nextContingentThisDay).toBe(true);
        expect(next.nextContingentInHours).toBe(1);
        expect(isOnline({ ...daily, hasDailyTime: true })).toBe(true);
        expect(isOnline({ ...daily, hasDailyTime: true, usage: { online: false, isDailyTimeLeft: true } })).toBe(false);
        expect(isOnline(undefined)).toBe(true);
        expect(isInContingent({ hasContingent: true, statusDisplay: result })).toBe(true);
        expect(isInContingent({ hasContingent: true, statusDisplay: future })).toBe(false);
        expect(isInContingent(undefined)).toBe(true);
    });

    it('detects OS/browser and screen sizes', () => {
        expect(detectDevice('Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/120.0', 'Win32', 0))
            .toEqual({ os: 'windows', browser: 'chrome' });
        expect(detectDevice('Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) Firefox/121.0', 'MacIntel', 0))
            .toEqual({ os: 'mac', browser: 'firefox' });
        expect(detectDevice('Mozilla/5.0 (iPhone; CPU iPhone OS 17_0) Version/17.0 Mobile Safari/604.1', 'iPhone', 5))
            .toEqual({ os: 'ios', browser: 'safari' });
        expect(detectDevice('Mozilla/5.0 (Linux; Android 14) Chrome/120.0', 'Linux armv8l', 5))
            .toEqual({ os: 'android', browser: 'chrome' });
        expect(detectDevice('Mozilla/5.0 (Windows Phone 10.0) IEMobile/11', 'Win32', 0))
            .toEqual({ os: 'windows-phone', browser: 'other' });
        expect(detectDevice('something', '', 0).os).toBe('other');
        expect(getScreenSize(500)).toBe('xs');
        expect(getScreenSize(600)).toBe('sm');
        expect(getScreenSize(800)).toBe('mdsm');
        expect(getScreenSize(1000)).toBe('md');
        expect(getScreenSize(1300)).toBe('lg');
    });
});

describe('DashboardSecurityService', () => {
    let mock: ReturnType<typeof createMockFetch>;
    let security: DashboardSecurityService;
    let api: DashboardApiClient;
    let logger: ReturnType<typeof createLogger>;

    beforeEach(() => {
        logger = createLogger();
        api = new DashboardApiClient(() => security.getToken());
        security = new DashboardSecurityService(api, logger);
        mock = createMockFetch({
            'GET /api/token/DASHBOARD': { body: { token: 'dash-token', appContext: 'DASHBOARD', expiresOn: 999 } },
            'GET /api/token/CONTROLBAR': { body: { token: 'cb-token', appContext: 'CONTROLBAR' } },
            'GET /api/adminconsole/authentication/token/ADMINDASHBOARD': { body: { passwordRequired: true } },
            'POST /api/adminconsole/authentication/login/ADMINDASHBOARD': {
                body: { token: 'admin-token', appContext: 'ADMINDASHBOARD', expiresOn: 999 }
            },
            'GET /api/admindashboard/authentication/renew/ADMINDASHBOARD': {
                body: { token: 'admin-renewed', appContext: 'ADMINDASHBOARD', expiresOn: 1000 }
            },
            'GET /api/adminconsole/authentication/token/OTHER': { status: 500, body: 'fail' },
            'GET /api/token/OTHER': { status: 500, body: 'bad-login' },
            'POST /api/adminconsole/authentication/login/ADMINDASHBOARD/403': { status: 403 }
        });
        vi.stubGlobal('fetch', mock.fetchFn);
        vi.spyOn(console, 'error').mockImplementation(() => undefined);
    });

    afterEach(() => {
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
    });

    it('requests and renews normal dashboard tokens in memory only', async () => {
        expect(await security.requestInitialToken()).toBe('dash-token');
        expect(security.getToken()).toBe('dash-token');
        expect(security.isLoggedInAsAdmin()).toBe(false);
        expect(localStorage.length).toBe(0);
        expect(sessionStorage.length).toBe(0);
        expect(mock.find('GET', '/api/token/DASHBOARD')[0].headers.get('Authorization')).toBeNull();

        api.onTokenInvalid(() => undefined);
        mock.route('GET', '/api/test', { body: { ok: true } });
        const response = await api.get('/api/test');
        expect(response.data).toEqual({ ok: true });
    });

    it('handles admin token flow, password requirement and renewal', async () => {
        await security.requestToken('DASHBOARD');
        expect(await security.isPasswordRequired('ADMINDASHBOARD')).toBe(true);
        expect(await security.requestAdminToken('ADMINDASHBOARD', 'secret')).toBe('admin-token');
        expect(security.isLoggedInAsAdmin()).toBe(true);
        const loginRequest = mock.find('POST', '/api/adminconsole/authentication/login/ADMINDASHBOARD')[0];
        expect(loginRequest.body).toEqual({ currentPassword: 'secret' });

        expect(await security.renewToken()).toBe('admin-renewed');
        const renewRequest = mock.find('GET', '/api/admindashboard/authentication/renew/ADMINDASHBOARD')[0];
        expect(renewRequest.headers.get('Authorization')).toBe('Bearer admin-token');
        expect(security.getToken()).toBe('admin-renewed');

        expect(await security.logoutAdmin()).toBe('dash-token');
        expect(security.isLoggedInAsAdmin()).toBe(false);

        mock.route('GET', '/api/token/DASHBOARD', { body: { token: 'dash-2', appContext: 'DASHBOARD' } });
        expect(await security.renewToken()).toBe('dash-2');
    });

    it('rejects login errors with backend payload and logs failures', async () => {
        await expect(security.requestToken('OTHER')).rejects.toBe('bad-login');
        await expect(security.isPasswordRequired('OTHER')).rejects.toBe('fail');
        await expect(security.requestAdminToken('ADMINDASHBOARD', 'x')).resolves.toBe('admin-token');
        mock.route('POST', '/api/adminconsole/authentication/login/ADMINDASHBOARD', {
            status: 401,
            body: 'error.credentials.invalid'
        });
        await expect(security.requestAdminToken('ADMINDASHBOARD', 'wrong')).rejects.toBe('error.credentials.invalid');
    });

    it('notifies token invalid handlers only for error.token.invalid 401 responses', async () => {
        const handler = vi.fn();
        api.onTokenInvalid(handler);
        mock.route('GET', '/api/trigger', { status: 401, body: 'error.token.invalid' });
        mock.route('GET', '/api/other401', { status: 401, body: 'other' });
        await expect(api.get('/api/trigger')).rejects.toThrow();
        expect(handler).toHaveBeenCalledTimes(1);
        await expect(api.get('/api/other401')).rejects.toThrow();
        expect(handler).toHaveBeenCalledTimes(1);
        mock.route('GET', '/api/trigger2', { status: 401, body: 'error.token.invalid' });
        await expect(api.get('/api/trigger2', { auth: false })).rejects.toThrow();
        expect(handler).toHaveBeenCalledTimes(1);
        security.setTemporaryToken('handoff');
        expect(security.getToken()).toBe('handoff');
        expect(security.isLoggedInAsAdmin()).toBe(false);
        security.clearContext();
        expect(security.getToken()).toBeUndefined();
    });
});

describe('Dashboard ConnectionTestService', () => {
    afterEach(() => {
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
    });

    it('evaluates HTTP status codes and network failures', async () => {
        const fetchFn = vi.fn(async (url: string) => {
            if (url.includes('working')) {
                return makeResponse({ status: 200, body: 'ok' });
            }
            if (url.includes('not-found')) {
                return makeResponse({ status: 404, statusText: 'Not Found', body: 'missing' });
            }
            throw new Error('network down');
        });
        const service = new ConnectionTestService(fetchFn);
        await expect(service.makeTestRequest('http', 'working')).resolves.toEqual({
            content: 'ok', status: 'success', httpcode: 200, httpdesc: 'OK'
        });
        await expect(service.makeTestRequest('http', 'not-found')).resolves.toMatchObject({
            status: 'error', httpcode: 404, httpdesc: 'Not Found'
        });
        await expect(service.makeTestRequest('http', 'offline')).resolves.toEqual({
            content: undefined, status: 'error', httpcode: 0, httpdesc: ''
        });
        await expect(service.makeTestRequest('ftp', 'working'))
            .rejects.toBe("Unsupported protocol specified, expected 'http' or 'https'");
    });

    it('runs all connection tests and marks passed/failed checks', async () => {
        const fetchFn = vi.fn(async (url: string) => {
            if (url.includes('pattern-blocker')) {
                return makeResponse({ status: 204 });
            }
            if (url.includes('ads.domainblockercheck')) {
                return makeResponse({ status: 200, body: '{}' });
            }
            return makeResponse({ status: 404, statusText: 'Not Found' });
        });
        const service = new ConnectionTestService(fetchFn);
        expect(await service.makePatternBlockerTestRequest()).toMatchObject({
            checkType: 'patternBlockerTest', checkStatus: 'passed'
        });
        expect(await service.makeHttpRoutingTestRequest('https')).toMatchObject({
            checkType: 'httpsRoutingTest', checkStatus: 'failed'
        });
        expect(await service.makeAdsDomainBlockerTestRequest()).toMatchObject({
            checkType: 'adsDomainBlockerTest', checkStatus: 'passed'
        });
        const results = await service.makeConnectionTests();
        expect(Object.keys(results).sort()).toEqual([
            'adsDomainBlockerTest', 'dnsFirewallTest', 'httpRoutingTest', 'httpsRoutingTest',
            'ipv6RoutingTest', 'patternBlockerTest', 'routingTest', 'trackerDomainBlockerTest'
        ]);
        expect(results.patternBlockerTest.checkStatus).toBe('passed');
        expect(results.trackerDomainBlockerTest.checkStatus).toBe('failed');
    });

    it('marks the DNS firewall test as failed for a redirect instead of 204', async () => {
        const fetchFn = vi.fn(async (url: string, init?: RequestInit) => {
            if (url === 'http://dnscheck.eblocker.org/api/check/route') {
                return makeResponse({ status: 204 });
            }
            return makeResponse({ status: 301, statusText: 'Moved Permanently' });
        });
        const service = new ConnectionTestService(fetchFn);
        expect(await service.makeDnsFirewallTestRequest()).toMatchObject({
            checkType: 'dnsFirewallTest', checkStatus: 'passed'
        });
        expect(fetchFn).toHaveBeenCalledWith(
            'http://dnscheck.eblocker.org/api/check/route',
            expect.objectContaining({ method: 'GET', headers: { Accept: 'application/json' } })
        );

        const redirectedService = new ConnectionTestService(vi.fn(async () => makeResponse({
            status: 301, statusText: 'Moved Permanently'
        })));
        const result = await redirectedService.makeDnsFirewallTestRequest();
        expect(result).toMatchObject({
            checkType: 'dnsFirewallTest',
            checkStatus: 'failed',
            checkDetails: { httpcode: 301, httpdesc: 'Moved Permanently' }
        });
    });
});

describe('Dashboard MessageService', () => {
    afterEach(() => {
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
    });

    it('localizes, counts, sorts and updates messages', async () => {
        const i18n = createI18n(dashboardMessages, 'en');
        const mock = createMockFetch({
            'GET /messages': {
                body: [
                    { id: 1, titleKey: 'MESSAGE_ALERT_EVENT_TITLE', contentKey: 'MESSAGE_ALERT_EVENT_CONTENT', date: '2026-01-02', messageSeverity: 'INFO' },
                    { id: 2, titles: { en: 'English title', de: 'Deutscher Titel' }, contents: { en: 'English body' }, date: '2026-01-01', messageSeverity: 'ALERT' },
                    { id: 3, titles: { en: 'Third' }, contents: { en: 'Third body' }, date: '2026-01-03', messageSeverity: 'INFO' }
                ]
            },
            'PUT /messages/donotshowagain': { body: {} },
            'POST /messages/hide': { body: {} },
            'POST /messages/action': { body: {} }
        });
        vi.stubGlobal('fetch', mock.fetchFn);
        const service = new MessageService(new (await import('../dashboard/services/SecurityService')).DashboardApiClient(() => undefined), i18n, createLogger());
        const response = await service.getMessages();
        expect(service.getNumberOfAlerts()).toBe(1);
        expect(service.getNumberOfInfo()).toBe(2);
        expect(response.data[1].title).toBe('English title');
        i18n.setLanguage('de');
        const german = await service.getMessages(true);
        expect(german.data[1].title).toBe('Deutscher Titel');
        const sorted = service.sortMessagesByDate(response.data.map((m) => ({ ...m })));
        expect(sorted.map((m) => m.id)).toEqual([2, 1, 3]);
        const bySeverity = service.sortMessagesBySeverity(sorted);
        expect(bySeverity[bySeverity.length - 1].id).toBe(2);
        await service.updateDoNotShowAgain(1, false);
        expect(mock.find('PUT', '/messages/donotshowagain')[0].body).toEqual({ messageId: 1, doNotShowAgain: true });
        await service.updateDoNotShowAgain(1, true);
        expect(mock.find('PUT', '/messages/donotshowagain')[1].body).toEqual({ messageId: 1, doNotShowAgain: false });
        await service.hideMessage(1);
        expect(mock.count('POST', '/messages/hide')).toBe(1);
        await service.executeAction(1);
        expect(mock.count('POST', '/messages/action')).toBe(1);
        vi.spyOn(console, 'error').mockImplementation(() => undefined);
        mock.route('GET', '/messages', { status: 500, body: 'fail' });
        await service.getMessages(true).catch(() => undefined);
        await service.updateDoNotShowAgain(1, true).catch(() => undefined);
        await service.hideMessage(1);
        await service.executeAction(1).catch(() => undefined);
        void SharedMessageServiceTest;
        void ({} as DashboardMessage);
    });
});
