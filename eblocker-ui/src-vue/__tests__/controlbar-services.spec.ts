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
import { ApiClient } from '../shared/api/http';
import { createApiAndSession } from '../shared/api/session';
import { controlbarMessages, createI18n, translateMessage } from '../shared/i18n';
import { parseControlbarHash } from '../shared/routing/hash';
import {
    consumePauseHandoff,
    PAUSE_HANDOFF_KEY,
    PAUSE_HANDOFF_REQUEST_TYPE,
    PAUSE_HANDOFF_RESPONSE_TYPE,
    PAUSE_HANDOFF_TTL_MS,
    writePauseHandoff
} from '../shared/utils/pause-handoff';
import { FILTER_TYPE } from '../shared/constants/filterTypes';
import { NotificationStore } from '../shared/notifications/NotificationStore';
import { createLogger } from '../controlbar/logger';
import { AccessContingentService } from '../controlbar/services/AccessContingentService';
import { sortByPropertyName } from '../controlbar/services/ArrayUtils';
import { ConsoleService } from '../controlbar/services/ConsoleService';
import { ControlbarService } from '../controlbar/services/ControlbarService';
import { DeviceService } from '../controlbar/services/DeviceService';
import { DnsStatisticsService } from '../controlbar/services/DnsStatisticsService';
import { FilterService } from '../controlbar/services/FilterService';
import { MessageService } from '../controlbar/services/MessageService';
import { PageContextService } from '../controlbar/services/PageContextService';
import { RegistrationService } from '../controlbar/services/RegistrationService';
import { SslService } from '../controlbar/services/SslService';
import { UserService } from '../controlbar/services/UserService';
import { WhitelistService } from '../controlbar/services/WhitelistService';
import { buildEntries } from '../controlbar/utils/mainEntries';
import { sortMessagesForDisplay } from '../controlbar/utils/messages';
import { durationSeconds, getRemainingTime, sortContingents, withinContingent } from '../controlbar/utils/onlineTime';
import {
    doesElementFit,
    getAllPages,
    getCurrentPageNumber,
    getOverallWidth,
    getSinglePage,
    shouldPaginate
} from '../controlbar/utils/pagination';
import { createMockFetch, settle } from './helpers';
import { defaultDevice, defaultMessages, defaultUsers, makeControlbarRoutes } from './controlbar-helpers';
import controlbarEn from '../../src/locale/lang-controlbar-en.json';
import controlbarDe from '../../src/locale/lang-controlbar-de.json';

function flattenLocaleKeys(tree: Record<string, unknown>, prefix: string = ''): string[] {
    const keys: string[] = [];
    Object.keys(tree).forEach((key) => {
        const value = tree[key];
        const path = prefix ? prefix + '.' + key : key;
        if (value !== null && typeof value === 'object' && !Array.isArray(value)) {
            keys.push(...flattenLocaleKeys(value as Record<string, unknown>, path));
        } else {
            keys.push(path);
        }
    });
    return keys;
}

describe('controlbar shared helpers', () => {
    it('parses controlbar hash routes with defaults and fallbacks', () => {
        expect(parseControlbarHash('')).toEqual({ view: 'main', pageContextId: undefined });
        expect(parseControlbarHash('#')).toEqual({ view: 'main', pageContextId: undefined });
        expect(parseControlbarHash('#!/')).toEqual({ view: 'main', pageContextId: undefined });
        expect(parseControlbarHash('#!/null')).toEqual({ view: 'main', pageContextId: 'null' });
        expect(parseControlbarHash('#!/ctx-123')).toEqual({ view: 'main', pageContextId: 'ctx-123' });
        expect(parseControlbarHash('#!/ctx%20123?x=1')).toEqual({ view: 'main', pageContextId: 'ctx 123' });
        expect(parseControlbarHash('#/ctx-456/extra')).toEqual({ view: 'main', pageContextId: 'ctx-456' });
        expect(parseControlbarHash('#!/picker-save')).toEqual({ view: 'picker-save' });
        expect(parseControlbarHash('#!/picker-save/')).toEqual({ view: 'picker-save' });
        expect(parseControlbarHash('#/picker-save?x=1')).toEqual({ view: 'picker-save' });
    });

    it('provides English and German controlbar translations including MessageFormat selects', () => {
        expect(translateMessage(controlbarMessages, 'en', 'CONTROLBAR.MENU.PAUSE.LABEL')).toBe('Pause');
        expect(translateMessage(controlbarMessages, 'de', 'CONTROLBAR.MENU.PAUSE.LABEL')).toBe('Pause');
        expect(translateMessage(controlbarMessages, 'en', 'CONTROLBAR.MENU.MESSAGES.TOOLTIP', { param: 0 }))
            .toBe('You have no messages');
        expect(translateMessage(controlbarMessages, 'en', 'CONTROLBAR.MENU.MESSAGES.TOOLTIP', { param: 1 }))
            .toBe('You have 1 message');
        expect(translateMessage(controlbarMessages, 'en', 'CONTROLBAR.MENU.MESSAGES.TOOLTIP', { param: 3 }))
            .toBe('You have 3 messages');
        expect(translateMessage(controlbarMessages, 'en', 'CONTROLBAR.MENU.ADS.TOOLTIP_BLOCK', { param: 0 }))
            .toBe('No ads found on this page');
        expect(translateMessage(controlbarMessages, 'en', 'CONTROLBAR.MENU.ADS.TOOLTIP_BLOCK', { param: 1 }))
            .toBe('One ad is blocked');
        expect(translateMessage(controlbarMessages, 'en', 'CONTROLBAR.MENU.ADS.TOOLTIP_BLOCK', { param: 7 }))
            .toBe('7 ads are blocked');
        expect(translateMessage(controlbarMessages, 'en', 'CONTROLBAR.MENU.ONLINE_TIME.MENU.REMAINING_TIME.INFIX', {
            hours: 1
        })).toBe(' one hour and ');
        expect(translateMessage(controlbarMessages, 'en', 'CONTROLBAR.MENU.ONLINE_TIME.MENU.REMAINING_TIME.INFIX', {
            hours: 2
        })).toBe(' 2 hours and ');
        expect(translateMessage(controlbarMessages, 'de', 'CONTROLBAR.DIALOGS.VPN.ACTIVATION.TITLE', { name: 'Office' }))
            .toBe('Verbindung zu VPN Office herstellen');
        expect(translateMessage(controlbarMessages, 'en', 'CONTROLBAR.MENU.ANON.NOTIFICATION.CONNECTION_DOWN', {
            name: 'Office'
        })).toBe('VPN Office is no longer in use.');
        expect(translateMessage(controlbarMessages, 'en', 'SHARED.HELP.URL')).toBe('https://eblocker.org/docs');
        expect(translateMessage(controlbarMessages, 'en', 'CONTROLBAR.DROPDOWN_FILTERS.BLOCKED_REQUESTS'))
            .toBe('Blocked requests');
        expect(translateMessage(controlbarMessages, 'de', 'CONTROLBAR.DROPDOWN_FILTERS.BLOCKED_REQUESTS'))
            .toBe('Blockierte Aufrufe');
        expect(translateMessage(controlbarMessages, 'en', 'CONTROLBAR.DROPDOWN_FILTERS.SHOW_BLOCKED_REQUESTS', {
            domain: 'ads.example.com'
        })).toBe('Show blocked requests for ads.example.com');
        expect(translateMessage(controlbarMessages, 'de', 'CONTROLBAR.DROPDOWN_FILTERS.SHOW_BLOCKED_REQUESTS', {
            domain: 'ads.example.com'
        })).toBe('Blockierte Aufrufe für ads.example.com anzeigen');
    });

    it('keeps the controlbar locale keys in parity between English and German', () => {
        const enKeys = flattenLocaleKeys(controlbarEn as Record<string, unknown>).sort();
        const deKeys = flattenLocaleKeys(controlbarDe as Record<string, unknown>).sort();
        expect(deKeys).toEqual(enKeys);
    });

    it('handles the short-lived pause handoff like the legacy dashboard helper', () => {
        const store: Record<string, string> = {};
        const win = {
            localStorage: {
                getItem: (key: string) => (Object.prototype.hasOwnProperty.call(store, key) ? store[key] : null),
                setItem: (key: string, value: string) => { store[key] = value; },
                removeItem: (key: string) => { delete store[key]; }
            }
        };
        expect(writePauseHandoff(win, 'test-token')).toBe(true);
        expect(store[PAUSE_HANDOFF_KEY]).toBeDefined();
        expect(consumePauseHandoff(win)).toBe('test-token');
        expect(store[PAUSE_HANDOFF_KEY]).toBeUndefined();
        expect(consumePauseHandoff(win)).toBeNull();
        expect(writePauseHandoff(win, undefined)).toBe(false);
        expect(writePauseHandoff(win, '')).toBe(false);
        expect(writePauseHandoff(null, 'token')).toBe(false);

        store[PAUSE_HANDOFF_KEY] = JSON.stringify({ token: 'old', expiresAt: Date.now() - 1 });
        expect(consumePauseHandoff(win)).toBeNull();
        store[PAUSE_HANDOFF_KEY] = 'not-json';
        expect(consumePauseHandoff(win)).toBeNull();
        const throwing = {
            localStorage: {
                getItem: () => { throw new Error('denied'); },
                setItem: () => { throw new Error('denied'); },
                removeItem: () => { throw new Error('denied'); }
            }
        };
        expect(writePauseHandoff(throwing, 'token')).toBe(false);
        expect(consumePauseHandoff(throwing)).toBeNull();
    });
});

describe('pagination helpers', () => {
    it('sums widths and checks fit like the legacy MainController', () => {
        expect(getOverallWidth([{ maxWidth: 1 }, { maxWidth: 2 }, { maxWidth: 3 }, { maxWidth: 6 }], 'maxWidth'))
            .toBe(12);
        const arr = [{ maxWidth: 100 }, { maxWidth: 50 }, { maxWidth: 50 }, { maxWidth: 80 }];
        expect(doesElementFit(arr, { maxWidth: 30 }, 300)).toBe(false);
        expect(doesElementFit(arr, { maxWidth: 30 }, 500)).toBe(true);
        expect(doesElementFit(arr, { maxWidth: 20 }, 300)).toBe(true);
    });

    it('computes single pages, all pages and current page numbers', () => {
        const array = [
            { maxWidth: 100 },
            { maxWidth: 100 },
            { maxWidth: 100 },
            { maxWidth: 100 },
            { maxWidth: 100 },
            { maxWidth: 100 }
        ];
        expect(getSinglePage(array, 1000)).toHaveLength(6);
        expect(getSinglePage(array, 100)).toHaveLength(1);
        expect(getAllPages(array, 1000)).toHaveLength(1);
        expect(getAllPages(array, 1000)[0]).toHaveLength(6);
        expect(getAllPages(array, 100)).toHaveLength(6);
        expect(getAllPages(array, 100)[0]).toHaveLength(1);
        const twoPages = getAllPages(array, 600);
        expect(twoPages).toHaveLength(2);
        expect(twoPages[0]).toHaveLength(3);
        expect(twoPages[1]).toHaveLength(3);

        const named = [[{ name: 'A' }, { name: 'B' }], [{ name: 'C' }, { name: 'D' }]];
        expect(getCurrentPageNumber({ name: 'C' }, named)).toBe(1);
        expect(getCurrentPageNumber({ name: 'A' }, named)).toBe(0);
        expect(getCurrentPageNumber({ name: 'missing' }, named)).toBe(0);
        expect(shouldPaginate(array, 1000)).toBe(false);
        expect(shouldPaginate(array, 600)).toBe(true);
    });
});

describe('main entries', () => {
    const baseModel = () => ({
        userProfile: { hidden: false, controlmodeTime: true, controlmodeMaxUsage: false },
        operatingUser: { id: 1, name: 'Alice', userRole: 'PARENT' },
        assignedUser: { id: 1, name: 'Alice' },
        registrationInfo: { isRegistered: true, licenseAboutToExpire: false },
        hasProductKey: () => true,
        messagesCount: 1
    });

    it('lists all entries in legacy order and flags untruncated renew', () => {
        const model = { ...baseModel(), hasProductKey: () => true };
        const entries = buildEntries(model);
        expect(entries.map((entry) => entry.id)).toEqual([
            'dashboard', 'user', 'trackers', 'ads', 'picker', 'ipAnon', 'cloaking', 'onlineTime',
            'pause', 'messages', 'settings', 'help'
        ]);
        const expiring = buildEntries({
            ...model,
            registrationInfo: { isRegistered: false, licenseAboutToExpire: true }
        });
        expect(expiring.map((entry) => entry.id)).toEqual([
            'dashboard', 'user', 'trackers', 'ads', 'picker', 'ipAnon', 'cloaking', 'onlineTime',
            'pause', 'messages', 'settings', 'help', 'activation', 'renew'
        ]);
        expect(expiring.find((entry) => entry.id === 'renew')?.noTruncation).toBe(true);
        expect(entries.find((entry) => entry.id === 'ipAnon')?.maxWidth).toBe(143);
    });

    it('applies license, restriction, message, online time and registration flags', () => {
        expect(buildEntries({
            ...baseModel(),
            hasProductKey: (key: string) => key === 'BAS'
        }).map((entry) => entry.id)).toEqual([
            'dashboard', 'ipAnon', 'pause', 'messages', 'settings', 'help'
        ]);

        const restricted = buildEntries({
            ...baseModel(),
            userProfile: { hidden: true },
            hasProductKey: (key: string) => key !== 'FAM'
        }).map((entry) => entry.id);
        expect(restricted).toEqual(['dashboard', 'help']);

        const child = buildEntries({
            ...baseModel(),
            operatingUser: { id: 3, userRole: 'CHILD' },
            hasProductKey: () => true
        }).map((entry) => entry.id);
        expect(child).toEqual(['dashboard', 'user', 'onlineTime', 'help']);

        expect(buildEntries({
            ...baseModel(),
            messagesCount: 0,
            registrationInfo: { isRegistered: false, licenseAboutToExpire: true }
        }).map((entry) => entry.id)).toEqual([
            'dashboard', 'user', 'trackers', 'ads', 'picker', 'ipAnon', 'cloaking', 'onlineTime',
            'pause', 'settings', 'help', 'activation', 'renew'
        ]);

        expect(buildEntries({
            ...baseModel(),
            assignedUser: { id: 2, system: true },
            userProfile: { hidden: false, controlmodeTime: true, controlmodeMaxUsage: true }
        }).map((entry) => entry.id)).not.toContain('user');
    });
});

describe('controlbar services', () => {
    afterEach(() => {
        vi.useRealTimers();
        vi.restoreAllMocks();
        localStorage.clear();
        sessionStorage.clear();
    });

    it('tracks dropdown state, alert notification flag and posts hardened close messages', () => {
        const service = new ControlbarService();
        const postSpy = vi.spyOn(window.parent, 'postMessage').mockImplementation(() => undefined);
        expect(service.isDropdownOpen()).toBe(false);
        service.isDropdownOpen(true, 'a');
        expect(service.isDropdownOpen()).toBe(true);
        expect(service.isDropdownLabelOpen('a')).toBe(true);
        service.isDropdownOpen(false, 'a');
        expect(service.isDropdownOpen()).toBe(false);
        service.isDropdownOpen(true, 'a');
        service.isDropdownOpen(true, 'b');
        service.isDropdownOpen(false);
        expect(service.isDropdownOpen()).toBe(false);

        expect(service.showAlertMessagesNotification()).toBe(true);
        service.showAlertMessagesNotification(false);
        expect(service.showAlertMessagesNotification()).toBe(false);

        service.closeControlbar();
        expect(postSpy).toHaveBeenLastCalledWith({ type: 'close-eblocker-overlay' }, window.location.origin);
        service.closeControlbar('right');
        expect(postSpy).toHaveBeenLastCalledWith({ type: 'close-eblocker-overlay-right' }, window.location.origin);
        service.closeControlbar('left');
        expect(postSpy).toHaveBeenLastCalledWith({ type: 'close-eblocker-overlay-left' }, window.location.origin);
    });

    it('implements filter mode resolution and retries failed device requests', async () => {
        const logger = createLogger();
        let fail = true;
        const mock = createMockFetch({
            'GET /api/controlbar/device': () => {
                if (fail) {
                    return { status: 500, statusText: 'Error', body: 'fail' };
                }
                return { body: { id: 'device-1' } };
            }
        });
        const api = new ApiClient(() => 'jwt', mock.fetchFn);
        const service = new DeviceService(api, logger);
        expect(service.getFilterMode(FILTER_TYPE.AUTOMATIC, true, { sslEnabled: true })).toBe('ADVANCED');
        expect(service.getFilterMode(FILTER_TYPE.AUTOMATIC, false, { sslEnabled: true })).toBe('PLUG_AND_PLAY');
        expect(service.getFilterMode(FILTER_TYPE.DNS, false, { sslEnabled: true })).toBe('PLUG_AND_PLAY_NO_SSL');
        expect(service.getFilterMode(FILTER_TYPE.DNS, true, { sslEnabled: false })).toBe('PLUG_AND_PLAY_NO_SSL');
        expect(service.getFilterMode(FILTER_TYPE.DNS, true, { sslEnabled: true })).toBe('PLUG_AND_PLAY');
        expect(service.getFilterMode(FILTER_TYPE.PATTERN, true, { sslEnabled: true })).toBe('ADVANCED');
        expect(service.getFilterMode(FILTER_TYPE.PATTERN, false, { sslEnabled: true })).toBe('PLUG_AND_PLAY');
        expect(service.getFilterMode(FILTER_TYPE.NONE, true, { sslEnabled: true })).toBe('NONE');
        expect(service.getFilterMode(FILTER_TYPE.NONE, false, { sslEnabled: true })).toBe('PLUG_AND_PLAY');

        const errorSpy = vi.spyOn(console, 'error').mockImplementation(() => undefined);
        await expect(service.getDevice()).rejects.toBeDefined();
        fail = false;
        const response = await service.getDevice();
        expect(response.data).toEqual({ id: 'device-1' });
        expect(mock.count('GET', '/api/controlbar/device')).toBe(2);
        const cached = await service.getCurrentDevice();
        expect(cached.data).toEqual({ id: 'device-1' });
        expect(mock.count('GET', '/api/controlbar/device')).toBe(2);
        errorSpy.mockRestore();
    });

    it('caches SSL status, logs errors and retries after rejection', async () => {
        const logger = createLogger();
        let fail = true;
        const mock = createMockFetch({
            'GET /api/controlbar/ssl/status': () => fail
                ? { status: 500, statusText: 'Error', body: 'fail' }
                : { body: { globalSslStatus: true } }
        });
        const api = new ApiClient(() => 'jwt', mock.fetchFn);
        const service = new SslService(api, logger);
        const errorSpy = vi.spyOn(console, 'error').mockImplementation(() => undefined);
        await expect(service.getSslStatus()).rejects.toBeDefined();
        fail = false;
        const response = await service.getSslStatus();
        expect(response.data).toEqual({ globalSslStatus: true });
        const second = await service.getSslStatus();
        expect(second.data).toEqual({ globalSslStatus: true });
        expect(mock.count('GET', '/api/controlbar/ssl/status')).toBe(2);
        await service.getSslStatus(true);
        expect(mock.count('GET', '/api/controlbar/ssl/status')).toBe(3);
        expect(errorSpy).toHaveBeenCalled();
    });

    it('uses the expected console/dashboard URLs, scheme header and pause handoff', async () => {
        const mock = createMockFetch({
            'GET /api/token/CONTROLBAR': {
                body: {
                    token: 'jwt-controlbar',
                    appContext: 'CONTROLBAR',
                    expiresOn: 9999999999,
                    passwordRequired: false
                }
            },
            'GET /api/controlbar/console/ip': {
                body: 'https://192.168.3.10:3443'
            }
        });
        const { api, session } = createApiAndSession(mock.fetchFn);
        const logger = createLogger();
        const consoleService = new ConsoleService(api, session, logger);
        vi.spyOn(window.parent, 'postMessage');
        await session.requestToken('CONTROLBAR');
        expect(await consoleService.init()).toBe('https://192.168.3.10:3443');
        expect(mock.find('GET', '/api/controlbar/console/ip')[0].headers.get('Scheme'))
            .toBe(window.location.protocol);
        expect(consoleService.getDashboardUrl()).toBe('https://192.168.3.10:3443/dashboard/');
        expect(consoleService.getDashboardPausedUrl()).toBe('/dashboard/#!/action/pause');

        const openSpy = vi.spyOn(window, 'open').mockImplementation(() => null);
        consoleService.goToConsole(false);
        expect(openSpy).toHaveBeenLastCalledWith('https://192.168.3.10:3443', 'eblocker.console');
        consoleService.goToConsoleAnon(false);
        expect(openSpy).toHaveBeenLastCalledWith('https://192.168.3.10:3443/#!/anonymization', 'eblocker.console.anon');
        consoleService.goToDashboard(false);
        expect(openSpy).toHaveBeenLastCalledWith('https://192.168.3.10:3443/dashboard/', 'eblocker.dashboard');

        const handoff = consoleService.preparePauseNavigation();
        expect(handoff).toBe('/dashboard/#!/action/pause');
        expect(consumePauseHandoff(window)).toBe(session.getToken());
        consoleService.goToPausedDashboard(false);
        expect(openSpy).toHaveBeenLastCalledWith('/dashboard/#!/action/pause', 'eblocker.dashboard.paused');
        expect(consoleService.preparePauseNavigation()).toBe('/dashboard/#!/action/pause');
    });

    it('delivers the pause handoff to the opened popup only from the matching origin and window source', async () => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(2026, 11, 18, 12, 0, 0));
        const mock = createMockFetch({
            'GET /api/token/CONTROLBAR': {
                body: {
                    token: 'jwt-controlbar',
                    appContext: 'CONTROLBAR',
                    expiresOn: 9999999999,
                    passwordRequired: false
                }
            }
        });
        const { api, session } = createApiAndSession(mock.fetchFn);
        const logger = createLogger();
        const consoleService = new ConsoleService(api, session, logger);
        await session.requestToken('CONTROLBAR');

        const popup = { postMessage: vi.fn() };
        const openSpy = vi.spyOn(window, 'open').mockReturnValue(popup as unknown as Window);
        expect(consoleService.preparePauseNavigation()).toBe('/dashboard/#!/action/pause');
        expect(consoleService.openPausePopup('eblocker.dashboard', '/dashboard/#!/action/pause')).toBe(popup);
        expect(openSpy).toHaveBeenCalledWith('/dashboard/#!/action/pause', 'eblocker.dashboard');

        // Wrong origin and wrong source are ignored without consuming the handoff.
        window.dispatchEvent(new MessageEvent('message', {
            data: { type: PAUSE_HANDOFF_REQUEST_TYPE, requestId: 'req-1' },
            origin: 'https://evil.example',
            source: popup as unknown as MessageEventSource
        }));
        window.dispatchEvent(new MessageEvent('message', {
            data: { type: PAUSE_HANDOFF_REQUEST_TYPE, requestId: 'req-1' },
            origin: window.location.origin,
            source: {} as MessageEventSource
        }));
        expect(popup.postMessage).not.toHaveBeenCalled();

        window.dispatchEvent(new MessageEvent('message', {
            data: { type: PAUSE_HANDOFF_REQUEST_TYPE, requestId: 'req-1' },
            origin: window.location.origin,
            source: popup as unknown as MessageEventSource
        }));
        expect(popup.postMessage).toHaveBeenCalledTimes(1);
        expect(popup.postMessage).toHaveBeenCalledWith({
            type: PAUSE_HANDOFF_RESPONSE_TYPE,
            requestId: 'req-1',
            token: 'jwt-controlbar',
            expiresAt: Date.now() + PAUSE_HANDOFF_TTL_MS
        }, window.location.origin);

        // One-time consumption: a second request from the same popup gets no token.
        window.dispatchEvent(new MessageEvent('message', {
            data: { type: PAUSE_HANDOFF_REQUEST_TYPE, requestId: 'req-2' },
            origin: window.location.origin,
            source: popup as unknown as MessageEventSource
        }));
        expect(popup.postMessage).toHaveBeenCalledTimes(1);
        consoleService.dispose();
    });

    it('does not deliver an expired pause handoff and removes listeners on dispose', async () => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(2026, 11, 18, 12, 0, 0));
        const mock = createMockFetch({
            'GET /api/token/CONTROLBAR': {
                body: { token: 'jwt-controlbar', appContext: 'CONTROLBAR', expiresOn: 9999999999, passwordRequired: false }
            }
        });
        const { api, session } = createApiAndSession(mock.fetchFn);
        const consoleService = new ConsoleService(api, session, createLogger());
        await session.requestToken('CONTROLBAR');
        const popup = { postMessage: vi.fn() };
        vi.spyOn(window, 'open').mockReturnValue(popup as unknown as Window);
        consoleService.preparePauseNavigation();
        consoleService.openPausePopup('eblocker.dashboard', '/dashboard/#!/action/pause');

        vi.advanceTimersByTime(PAUSE_HANDOFF_TTL_MS + 1);
        window.dispatchEvent(new MessageEvent('message', {
            data: { type: PAUSE_HANDOFF_REQUEST_TYPE, requestId: 'req-expired' },
            origin: window.location.origin,
            source: popup as unknown as MessageEventSource
        }));
        expect(popup.postMessage).not.toHaveBeenCalled();

        // A disposed service does not answer even for a fresh handoff.
        consoleService.preparePauseNavigation();
        consoleService.dispose();
        window.dispatchEvent(new MessageEvent('message', {
            data: { type: PAUSE_HANDOFF_REQUEST_TYPE, requestId: 'req-disposed' },
            origin: window.location.origin,
            source: popup as unknown as MessageEventSource
        }));
        expect(popup.postMessage).not.toHaveBeenCalled();
    });

    it('handles missing console IP gracefully with fallback navigation targets', async () => {
        const mock = createMockFetch({
            'GET /api/controlbar/console/ip': { status: 500, statusText: 'Error', body: 'failed' }
        });
        const { api, session } = createApiAndSession(mock.fetchFn);
        const logger = createLogger();
        const errorSpy = vi.spyOn(console, 'error').mockImplementation(() => undefined);
        const consoleService = new ConsoleService(api, session, logger);
        expect(await consoleService.init()).toBeUndefined();
        expect(errorSpy).toHaveBeenCalled();
        const openSpy = vi.spyOn(window, 'open').mockImplementation(() => null);
        consoleService.goToDashboard(false);
        expect(openSpy).toHaveBeenCalledWith('/dashboard/', 'eblocker.dashboard');
        consoleService.goToConsole(false);
        expect(openSpy).toHaveBeenCalledWith('/', 'eblocker.console');
    });

    it('parses registration info and product keys', async () => {
        const mock = createMockFetch({
            'GET /api/controlbar/registration': {
                body: {
                    deviceId: 'device-1',
                    registrationState: 'OK',
                    licenseLifeTime: false,
                    licenseLifetime: false,
                    licenseNotValidAfter: new Date(2030, 0, 1).getTime(),
                    licenseAboutToExpire: true,
                    productInfo: { productFeatures: ['FAM', 'PRO'] }
                }
            }
        });
        const logger = createLogger();
        const api = new ApiClient(() => 'jwt', mock.fetchFn);
        const service = new RegistrationService(api, logger);
        const productInfo = await service.getProductInfo();
        expect(productInfo.productFeatures).toEqual(['FAM', 'PRO']);
        expect(service.hasProductKey('FAM')).toBe(true);
        expect(service.hasProductKey('PRO')).toBe(true);
        expect(service.hasProductKey('BAS')).toBe(false);
        expect(service.hasProductKey('WOL')).toBe(true);
        const info = service.getRegistrationInfo();
        expect(info?.isRegistered).toBe(true);
        expect(info?.licenseAboutToExpire).toBe(true);
        expect(info?.licenseExpired).toBe(false);
        expect(info?.deviceRegisteredAt).toBeUndefined();

        mock.route('GET', '/api/controlbar/registration', { status: 500, statusText: 'Error', body: 'failed' });
        const errorSpy = vi.spyOn(console, 'error').mockImplementation(() => undefined);
        await expect(service.getProductInfo()).rejects.toBe('failed');
        expect(errorSpy).toHaveBeenCalled();
    });

    it('fetches and caches filter config, stats, blocked URLs and whitelist', async () => {
        const logger = createLogger();
        const mock = createMockFetch(makeControlbarRoutes());
        const api = new ApiClient(() => 'jwt', mock.fetchFn);
        const pageContext = new PageContextService();
        pageContext.setPageContext('ctx-123');
        const filter = new FilterService(api, logger, pageContext);
        const whitelist = new WhitelistService(api, logger, pageContext);

        const stats = await filter.getFilterStats();
        expect(stats.data).toEqual({ trackingsBlockedOnPage: 2, adsBlockedOnPage: 3 });
        await filter.getFilterStats();
        expect(mock.count('GET', '/api/filter/stats/ctx-123')).toBe(1);
        expect(mock.find('GET', '/api/filter/stats/ctx-123')[0].headers.get('Authorization')).toBe('Bearer jwt');

        const blocked = await filter.getBlockedAds();
        expect(filter.processUrls(blocked.data)).toEqual([
            {
                url: 'ads.example.com',
                countBlocked: 2,
                urls: ['http://ads.example.com/a', 'http://ads.example.com/b']
            },
            {
                url: 'tracker.example.net',
                countBlocked: 1,
                urls: ['http://tracker.example.net/x']
            }
        ]);

        const config = await filter.getFilterConfig();
        expect(config.data).toEqual({ blockTrackings: true, blockAds: true });
        await filter.getFilterConfig();
        expect(mock.count('GET', '/api/filter/config')).toBe(1);
        filter.setFilterConfigBlockTracker(false);
        filter.setFilterConfigBlockAds(false);
        await filter.saveFilterConfig();
        expect(mock.find('PUT', '/api/filter/config')[0].body).toEqual({ blockTrackings: false, blockAds: false });

        const wl = await whitelist.getWhitelist();
        expect(wl.data).toEqual({ trackers: false, ads: false });
        await whitelist.getWhitelist();
        expect(mock.count('GET', '/api/whitelist/ctx-123')).toBe(1);
        whitelist.setWhitelistTracker(true);
        whitelist.setWhitelistAds(true);
        await whitelist.setWhitelist();
        expect(mock.find('PUT', '/api/whitelist/ctx-123')[0].body).toEqual({ trackers: true, ads: true });

        const meta = await filter.getFilterMetaData();
        expect(meta.status).toBe(200);
    });

    it('groups blocked URLs per domain, preserves full URLs and handles malformed entries', () => {
        const logger = createLogger();
        const mock = createMockFetch(makeControlbarRoutes());
        const api = new ApiClient(() => 'jwt', mock.fetchFn);
        const pageContext = new PageContextService();
        pageContext.setPageContext('ctx-123');
        const filter = new FilterService(api, logger, pageContext);

        const longUrl = 'https://cdn.example.com:8443/ads/very/long/path.js?slot=header&id=123%204&redirect=https%3A%2F%2Fexample.org%2F%3Fa%3D1%26b%3D2#frag';
        const result = filter.processUrls([
            'https://cdn.example.com:8443/ads/banner.js?slot=top&id=1',
            longUrl,
            '  https://cdn.example.com:8443/ads/trimmed.js  ',
            '//protocol-relative.example.org/beacon?x=1',
            'tracker.example.net/pixel.gif?uid=abc',
            '/relative/path.js?x=1',
            '',
            '   ',
            null,
            undefined,
            42
        ] as unknown as string[]);

        expect(result).toEqual([
            {
                url: 'cdn.example.com:8443',
                countBlocked: 3,
                urls: [
                    'https://cdn.example.com:8443/ads/banner.js?slot=top&id=1',
                    longUrl,
                    'https://cdn.example.com:8443/ads/trimmed.js'
                ]
            },
            {
                url: 'protocol-relative.example.org',
                countBlocked: 1,
                urls: ['//protocol-relative.example.org/beacon?x=1']
            },
            {
                url: 'tracker.example.net',
                countBlocked: 1,
                urls: ['tracker.example.net/pixel.gif?uid=abc']
            },
            {
                url: '/relative/path.js?x=1',
                countBlocked: 1,
                urls: ['/relative/path.js?x=1']
            }
        ]);
        expect(result.reduce((sum, domain) => sum + domain.countBlocked, 0))
            .toBe(result.reduce((sum, domain) => sum + domain.urls.length, 0));
        expect(filter.processUrls([])).toEqual([]);
        expect(filter.processUrls(undefined as unknown as string[])).toEqual([]);
    });

    it('surfaces filter/whitelist errors and retries after failure', async () => {
        const logger = createLogger();
        let fail = true;
        const mock = createMockFetch({
            'GET /api/filter/stats/ctx-123': () => fail
                ? { status: 500, statusText: 'Error', body: 'fail' }
                : { body: { trackingsBlockedOnPage: 1, adsBlockedOnPage: 1 } },
            'GET /api/whitelist/ctx-123': () => fail
                ? { status: 500, statusText: 'Error', body: 'fail' }
                : { body: { trackers: false, ads: false } }
        });
        const api = new ApiClient(() => 'jwt', mock.fetchFn);
        const pageContext = new PageContextService();
        pageContext.setPageContext('ctx-123');
        const errorSpy = vi.spyOn(console, 'error').mockImplementation(() => undefined);
        const filter = new FilterService(api, logger, pageContext);
        const whitelist = new WhitelistService(api, logger, pageContext);
        await expect(filter.getFilterStats()).rejects.toBeDefined();
        fail = false;
        await expect(filter.getFilterStats()).resolves.toMatchObject({
            data: { trackingsBlockedOnPage: 1 }
        });
        fail = true;
        await expect(whitelist.getWhitelist()).rejects.toBeDefined();
        fail = false;
        await expect(whitelist.getWhitelist()).resolves.toMatchObject({ data: { trackers: false } });
        expect(errorSpy).toHaveBeenCalled();

        // Missing config prevents saving and logs like the legacy service.
        await expect(filter.saveFilterConfig()).rejects.toBe('Filter config is not defined.');
        filter.setFilterConfigBlockAds(true);
        expect(errorSpy).toHaveBeenCalled();
    });

    it('queries DNS statistics with legacy params and sums bins', async () => {
        const logger = createLogger();
        const mock = createMockFetch(makeControlbarRoutes());
        const api = new ApiClient(() => 'jwt', mock.fetchFn);
        const service = new DnsStatisticsService(api, logger);
        const stats = await service.getStatistics(21, 1, 'dns');
        expect(stats).toBeDefined();
        expect(mock.find('GET', '/api/controlbar/stats/filter?numberOfBins=21&binSizeMinutes=1&type=dns'))
            .toHaveLength(1);

        const bins = [
            { blockedQueriesByReason: { TRACKERS: 13, ADS: 7 } },
            { blockedQueriesByReason: { TRACKERS: 0, ADS: 0 } },
            { blockedQueriesByReason: { TRACKERS: 0, ADS: 0 } },
            { blockedQueriesByReason: { TRACKERS: 2, ADS: 3 } },
            { blockedQueriesByReason: { TRACKERS: 0, ADS: 0 } },
            { blockedQueriesByReason: { TRACKERS: 0, ADS: 0 } },
            { blockedQueriesByReason: { TRACKERS: 1, ADS: 1 } }
        ];
        expect(service.getBlockedInLastMinutes(bins, 7, 'ADS')).toBe(11);
        expect(service.getBlockedInLastMinutes(bins, 1, 'ADS')).toBe(1);
        expect(service.getBlockedInLastMinutes(bins, 3, 'ADS')).toBe(1);
        expect(service.getBlockedInLastMinutes(bins, 4, 'ADS')).toBe(4);
    });

    it('manages messages: loading, locale fallbacks, sorting, actions and errors', async () => {
        const logger = createLogger();
        const i18n = createI18n(controlbarMessages, 'en');
        const mock = createMockFetch({
            'GET /api/messages': { body: defaultMessages() },
            'PUT /api/messages/donotshowagain': { body: {} },
            'POST /api/messages/hide': { body: null },
            'POST /api/messages/action': { body: null }
        });
        const api = new ApiClient(() => 'jwt', mock.fetchFn);
        const service = new MessageService(api, i18n, logger);
        const messages = await service.getMessages();
        expect(messages).toHaveLength(3);
        expect(service.hasAlertMessage()).toBe(true);
        expect(service.messages.value).toHaveLength(3);
        await service.getMessages();
        expect(mock.count('GET', '/api/messages')).toBe(1);

        const display = sortMessagesForDisplay(service.messages.value, true);
        expect(display.map((message) => message.id)).toEqual([1002, 42, 99]);
        expect(service.sortMessagesByDate(defaultMessages().slice()).map((m) => m.id)).toEqual([99, 42, 1002]);
        expect(service.sortMessagesBySeverity(defaultMessages().slice())[2].id).toBe(1002);

        await service.updateDoNotShowAgain(42, true);
        expect(mock.find('PUT', '/api/messages/donotshowagain')[0].body).toEqual({
            messageId: 42,
            doNotShowAgain: true
        });
        await service.hideMessage(42);
        expect(mock.find('POST', '/api/messages/hide')[0].body).toEqual({ messageId: 42 });
        expect(service.messages.value.map((m) => m.id)).toEqual([1002, 99]);
        expect(service.hasAlertMessage()).toBe(true);
        await service.executeAction(1002);
        expect(mock.find('POST', '/api/messages/action')[0].body).toEqual({ messageId: 1002 });
        expect(service.messages.value.map((m) => m.id)).toEqual([99]);
        expect(service.hasAlertMessage()).toBe(false);

        // Locale-dependent titles/contents for messages without keys.
        i18n.setLanguage('de');
        service.reset();
        mock.route('GET', '/api/messages', {
            body: [{
                id: 1,
                titles: { en: 'Hello', de: 'Hallo' },
                contents: { en: 'Body', de: 'Text' },
                messageSeverity: 'INFO',
                date: '2026-01-01T00:00:00Z'
            }]
        });
        await service.getMessages(true);
        expect(service.messages.value[0].title).toBe('Hallo');
        expect(service.messages.value[0].content).toBe('Text');

        // Failing fetch rejects and allows retry.
        mock.route('GET', '/api/messages', { status: 500, statusText: 'Error', body: 'failed' });
        service.reset();
        const errorSpy = vi.spyOn(console, 'error').mockImplementation(() => undefined);
        await expect(service.getMessages()).rejects.toBeDefined();
        expect(errorSpy).toHaveBeenCalled();
        mock.route('GET', '/api/messages', { body: [] });
        await expect(service.getMessages()).resolves.toEqual([]);
    });

    it('initializes users, filters available users, saves pins and maps operating user errors', async () => {
        const notifications = new NotificationStore();
        const mock = createMockFetch({
            'GET /api/controlbar/users': { body: defaultUsers() },
            'POST /api/controlbar/users/1/changepin': { body: {} },
            'PUT /api/controlbar/users/operatinguser': { body: { ok: true } }
        });
        const api = new ApiClient(() => 'jwt', mock.fetchFn);
        const service = new UserService(api, notifications);
        const users = await service.initializeUserService(defaultDevice() as never);
        expect(users.map((user) => user.id)).toEqual([3]);
        expect(service.getOperatingUser()?.name).toBe('Alice');
        expect(service.getAssignedUser()?.name).toBe('Alice');
        expect(service.getAllUsers()).toHaveLength(1);

        await service.savePin({ id: 1, name: 'Alice', oldPin: '0000', newPin: '1234', newPinAgain: '1234' });
        expect(mock.find('POST', '/api/controlbar/users/1/changepin')[0].body).toMatchObject({
            id: 1, oldPin: '0000', newPin: '1234', newPinAgain: '1234'
        });
        expect(notifications.items.map((item) => item.messageKey))
            .toContain('CONTROLBAR.SERVICE.USER.NOTIFICATION.SUCCESS.CHANGE_PIN');

        await expect(service.setOperatingUser({ id: 3 }, '1111')).resolves.toEqual({ ok: true });
        expect(mock.find('PUT', '/api/controlbar/users/operatinguser')[0].body).toEqual({ id: 3, pin: '1111' });

        mock.route('PUT', '/api/controlbar/users/operatinguser', {
            status: 401, statusText: 'Unauthorized', body: 'nope'
        });
        await expect(service.setOperatingUser({ id: 3 }, '0000')).rejects.toBe('pinInvalid');
        mock.route('PUT', '/api/controlbar/users/operatinguser', {
            status: 403, statusText: 'Forbidden', body: 'nope'
        });
        await expect(service.setOperatingUser({ id: 3 }, '0000')).rejects.toBe('notPermitted');
        mock.route('PUT', '/api/controlbar/users/operatinguser', {
            status: 500, statusText: 'Error', body: 'oops'
        });
        await expect(service.setOperatingUser({ id: 3 }, '0000')).rejects.toBe('otherError');
        expect(notifications.items.map((item) => item.messageKey)).toEqual(expect.arrayContaining([
            'CONTROLBAR.SERVICE.USER.NOTIFICATION.ERROR.PIN_INVALID',
            'CONTROLBAR.SERVICE.USER.NOTIFICATION.ERROR.NOT_PERMITTED',
            'CONTROLBAR.SERVICE.USER.NOTIFICATION.ERROR.OTHER_ERROR'
        ]));
    });

    it('calculates remaining online time and contingents', () => {
        const profile = {
            controlmodeTime: false,
            controlmodeMaxUsage: true,
            internetAccessContingents: []
        };
        expect(getRemainingTime(2, 400, profile, { maxUsageTime: 3000, usedTime: 1000 }))
            .toEqual({ hours: 0, minutes: 33 });
        expect(durationSeconds({ seconds: 3000, nanos: 0 })).toBe(3000);
        expect(durationSeconds(undefined)).toBe(0);
        expect(getRemainingTime(2, 400, {
            controlmodeTime: false,
            controlmodeMaxUsage: true
        }, {
            maxUsageTime: { seconds: 3000, nanos: 0 },
            usedTime: { seconds: 1000, nanos: 0 }
        })).toEqual({ hours: 0, minutes: 33 });

        const contingent = { onDay: 8, fromMinutes: 480, tillMinutes: 1320 };
        expect(withinContingent(contingent, 1, 500)).toBe(true);
        expect(withinContingent(contingent, 5, 1320)).toBe(true);
        expect(withinContingent(contingent, 6, 500)).toBe(false);
        expect(withinContingent({ onDay: 9, fromMinutes: 0, tillMinutes: 100 }, 7, 50)).toBe(true);
        expect(withinContingent(contingent, 1, 479)).toBe(false);

        const sorted = sortContingents([
            { onDay: 8, fromMinutes: 480, tillMinutes: 1320 },
            { onDay: 1, fromMinutes: 60, tillMinutes: 1380 },
            { onDay: 9, fromMinutes: 0, tillMinutes: 100 }
        ]);
        expect(sorted.map((c) => c.onDay)).toEqual([1, 8, 9]);

        const service = new AccessContingentService();
        expect(service.getContingentDay({ onDay: 8 }))
            .toBe('SHARED.PARENTAL_CONTROL.ACCESS_CONTINGENTS.PARENTAL_CONTROL_DAY_8');
        expect(service.getContingentDisplayTime(480, 'en')).toBe('8:00 am');
        expect(service.getContingentDisplayTime(720, 'en')).toBe('12:00 pm');
        expect(service.getContingentDisplayTime(1320, 'en')).toBe('10:00 pm');
        expect(service.getContingentDisplayTime(480, 'de')).toBe('8:00');
        expect(service.getContingentDisplayTime(65, 'de')).toBe('1:05');
    });

    it('sorts named items and accesses the APIClient/session end to end', async () => {
        const sorted = sortByPropertyName([{ name: 'iPad' }, { name: 'Android' }, { name: 'mac' }]);
        expect(sorted.map((item) => item.name)).toEqual(['Android', 'iPad', 'mac']);
        const mock = createMockFetch(makeControlbarRoutes());
        const { api, session } = createApiAndSession(mock.fetchFn);
        expect(await session.requestToken('CONTROLBAR')).toBe('jwt-controlbar');
        expect(session.getSecurityContext().appContext).toBe('CONTROLBAR');
        const device = await api.get<{ id: string }>('/api/controlbar/device');
        expect(device.data.id).toBe('device-1');
        expect(localStorage.length).toBe(0);
        expect(sessionStorage.length).toBe(0);
        await settle();
    });
});
