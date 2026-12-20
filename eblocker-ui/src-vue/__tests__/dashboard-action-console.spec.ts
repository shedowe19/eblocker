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
import { nextTick } from 'vue';
import { mount, type DOMWrapper, type VueWrapper } from '@vue/test-utils';
import DashboardApp from '../dashboard/App.vue';
import {
    PAUSE_HANDOFF_HANDSHAKE_TIMEOUT_MS,
    PAUSE_HANDOFF_KEY,
    PAUSE_HANDOFF_REQUEST_TYPE,
    PAUSE_HANDOFF_RESPONSE_TYPE,
    writePauseHandoff
} from '../shared/utils/pause-handoff';
import { RedirectService } from '../dashboard/services/RedirectService';
import { browserNavigation } from '../dashboard/utils/navigation';
import { createMockFetch, setLocation, setWindowWidth, type MockHandler, type MockResponseSpec } from './helpers';
import { makeDashboardRoutes, settleDashboard, type DashboardRouteOptions } from './dashboard-helpers';

function findButton(wrapper: VueWrapper | DOMWrapper<Element>, label: string) {
    const button = wrapper.findAll('button, a').find((candidate) => candidate.text().trim().includes(label));
    if (!button) {
        throw new Error('Button not found: ' + label);
    }
    return button;
}

describe('Dashboard action, console and redirect routes', () => {
    let wrapper: VueWrapper | undefined;
    let replaceSpy: ReturnType<typeof vi.spyOn>;

    beforeEach(() => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(2026, 11, 18, 12, 0, 0));
        setLocation('/dashboard/#!/main');
        setWindowWidth(1300);
        vi.stubGlobal('fetch', createMockFetch(makeDashboardRoutes()).fetchFn);
        vi.spyOn(console, 'error').mockImplementation(() => undefined);
        vi.spyOn(console, 'warn').mockImplementation(() => undefined);
        replaceSpy = vi.spyOn(browserNavigation, 'replace').mockImplementation(() => undefined);
    });

    afterEach(() => {
        if (wrapper) {
            wrapper.unmount();
            wrapper = undefined;
        }
        vi.useRealTimers();
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
        setLocation('/dashboard/');
        setWindowWidth(1024);
        document.body.innerHTML = '';
        localStorage.clear();
        sessionStorage.clear();
        delete (window as unknown as { opener?: unknown }).opener;
    });

    function setOpener(opener: unknown): void {
        Object.defineProperty(window, 'opener', { value: opener, configurable: true, writable: true });
    }

    async function start(
        path: string,
        options: DashboardRouteOptions = {},
        route?: (routes: ReturnType<typeof makeDashboardRoutes>) => Record<string, MockHandler | MockResponseSpec>
    ): Promise<ReturnType<typeof createMockFetch>> {
        setLocation(path);
        const base = makeDashboardRoutes(options);
        const routes = route ? route(base) : base;
        const mock = createMockFetch(routes);
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(DashboardApp);
        await settleDashboard();
        await settleDashboard();
        return mock;
    }

    it('consumes a pause handoff token, pauses the current device and opens the PAUSE card', async () => {
        expect(writePauseHandoff(window, 'handoff-token')).toBe(true);
        const mock = await start('/dashboard/#!/action/pause', { cards: ['PAUSE'] });
        const pauseRequest = mock.find('POST', '/api/device/pause')[0];
        expect(pauseRequest.headers.get('Authorization')).toBe('Bearer handoff-token');
        expect(pauseRequest.body).toEqual({ pausing: 300 });
        expect(localStorage.getItem(PAUSE_HANDOFF_KEY)).toBeNull();
        expect(localStorage.length).toBe(0);
        expect(window.location.hash).toBe('#!/main?anchor=PAUSE');
        expect(wrapper!.text()).toContain('Pause eBlocker for this device');
        const tokenRequest = mock.find('GET', '/api/token/DASHBOARD')[0];
        expect(tokenRequest).toBeDefined();
        expect(tokenRequest.headers.get('Authorization')).toBeNull();
        expect(mock.count('GET', '/api/dashboardcard')).toBe(1);
    });

    it('does not pause when handoff token is missing or expired and still opens dashboard', async () => {
        const mock = await start('/dashboard/#!/action/pause', { cards: ['PAUSE'] });
        expect(mock.count('POST', '/api/device/pause')).toBe(0);
        expect(window.location.hash).toBe('#!/main');
        expect(wrapper!.text()).toContain('Dashboard for');

        wrapper!.unmount();
        wrapper = undefined;
        localStorage.setItem(PAUSE_HANDOFF_KEY, JSON.stringify({
            token: 'expired-token',
            expiresAt: Date.now() - 1000
        }));
        const mockExpired = await start('/dashboard/#!/action/pause', { cards: ['PAUSE'] });
        expect(mockExpired.count('POST', '/api/device/pause')).toBe(0);
        expect(localStorage.getItem(PAUSE_HANDOFF_KEY)).toBeNull();
        expect(window.location.hash).toBe('#!/main');
    });

    it('requests a pause handoff from the opener popup and ignores wrong origin or source responses', async () => {
        const opener = { postMessage: vi.fn() };
        setOpener(opener);
        const mock = await start('/dashboard/#!/action/pause', { cards: ['PAUSE'] });
        expect(mock.count('POST', '/api/device/pause')).toBe(0);
        expect(opener.postMessage).toHaveBeenCalledTimes(1);
        const [request, targetOrigin] = opener.postMessage.mock.calls[0];
        expect(request).toEqual({ type: PAUSE_HANDOFF_REQUEST_TYPE, requestId: expect.any(String) });
        expect(targetOrigin).toBe(window.location.origin);
        const requestId = (request as { requestId: string }).requestId;
        const validData = {
            type: PAUSE_HANDOFF_RESPONSE_TYPE,
            requestId,
            token: 'handshake-token',
            expiresAt: Date.now() + 60000
        };

        window.dispatchEvent(new MessageEvent('message', {
            data: validData,
            origin: 'https://evil.example',
            source: opener as unknown as MessageEventSource
        }));
        window.dispatchEvent(new MessageEvent('message', {
            data: validData,
            origin: window.location.origin,
            source: {} as MessageEventSource
        }));
        await settleDashboard();
        expect(mock.count('POST', '/api/device/pause')).toBe(0);

        window.dispatchEvent(new MessageEvent('message', {
            data: validData,
            origin: window.location.origin,
            source: opener as unknown as MessageEventSource
        }));
        await settleDashboard();
        const pauseRequest = mock.find('POST', '/api/device/pause')[0];
        expect(pauseRequest.headers.get('Authorization')).toBe('Bearer handshake-token');
        expect(pauseRequest.body).toEqual({ pausing: 300 });
        expect(window.location.hash).toBe('#!/main?anchor=PAUSE');
    });

    it('does not pause for an expired handshake response and falls back to the dashboard on timeout', async () => {
        const opener = { postMessage: vi.fn() };
        setOpener(opener);
        const mock = await start('/dashboard/#!/action/pause', { cards: ['PAUSE'] });
        const request = opener.postMessage.mock.calls[0][0] as { requestId: string };
        window.dispatchEvent(new MessageEvent('message', {
            data: {
                type: PAUSE_HANDOFF_RESPONSE_TYPE,
                requestId: request.requestId,
                token: 'expired-handshake-token',
                expiresAt: Date.now() - 1
            },
            origin: window.location.origin,
            source: opener as unknown as MessageEventSource
        }));
        await settleDashboard();
        expect(mock.count('POST', '/api/device/pause')).toBe(0);
        expect(window.location.hash).toBe('#!/action/pause');

        await vi.advanceTimersByTimeAsync(PAUSE_HANDOFF_HANDSHAKE_TIMEOUT_MS + 10);
        await settleDashboard();
        expect(mock.count('POST', '/api/device/pause')).toBe(0);
        expect(window.location.hash).toBe('#!/main');
    });

    it('still handles scroll, wizard, old app main and unknown actions', async () => {
        await start('/dashboard/#!/action/scroll/PAUSE', { cards: ['PAUSE'] });
        expect(window.location.hash).toBe('#!/main?anchor=PAUSE');
        expect(wrapper!.text()).toContain('Dashboard for');

        wrapper!.unmount();
        wrapper = undefined;
        await start('/dashboard/#!/action/wizard/eblockerMobile');
        expect(window.location.hash).toBe('#!/mobileSetup');
        expect(wrapper!.text()).toContain('eBlocker Mobile Assistant');

        wrapper!.unmount();
        wrapper = undefined;
        await start('/dashboard/#!/action/app/main', { cards: ['PAUSE'] });
        expect(window.location.hash).toBe('#!/main');
        expect(wrapper!.text()).toContain('Dashboard for');

        wrapper!.unmount();
        wrapper = undefined;
        await start('/dashboard/#!/action/unknown/xyz', { cards: ['PAUSE'] });
        expect(window.location.hash).toBe('#!/main');
        expect(wrapper!.text()).toContain('Dashboard for');
    });

    it('console route resolves console URL and redirects without loading the dashboard app', async () => {
        const toConsoleSpy = vi.spyOn(RedirectService.prototype, 'toConsole').mockImplementation(() => undefined);
        const mock = await start('/dashboard/#!/console');
        const request = mock.find('GET', '/controlbar/console/ip')[0];
        expect(request).toBeDefined();
        expect(request.headers.get('Scheme')).toBe(window.location.protocol);
        expect(toConsoleSpy).toHaveBeenCalledWith(true);
        expect(mock.count('GET', '/api/token/DASHBOARD')).toBe(0);
        expect(mock.count('GET', '/api/dashboardcard')).toBe(0);
        expect(wrapper!.find('.dashboard-loading-screen').exists()).toBe(true);
    });

    it('shows blocking list on redirect and block option pages when listName is present', async () => {
        await start('/dashboard/#!/redirect/tx-1/tracker.com/target.com?listName=Tracker+%26+Ads');
        expect(wrapper!.text()).toContain('Blocking list: Tracker & Ads');
        expect(wrapper!.find('.redirect-source-list strong').text()).toBe('Tracker & Ads');

        wrapper!.unmount();
        wrapper = undefined;
        await start('/dashboard/#!/redirect/tx-2/tracker.org?listName=Custom%20List');
        expect(wrapper!.text()).toContain('Blocking list: Custom List');
        expect(wrapper!.find('.redirect-source-list strong').text()).toBe('Custom List');
    });

    it('handles redirect options with remember decision and fallback navigation', async () => {
        const mock = await start('/dashboard/#!/redirect/tx-1/tracker.com/target.com');
        expect(wrapper!.text()).toContain('Tracking Link Detected');
        expect(wrapper!.text()).toContain('tracker.com');
        expect(wrapper!.text()).toContain('target.com');
        expect(wrapper!.text()).not.toContain('Blocking list');
        expect(wrapper!.find('.dashboard-toolbar .toolbar-logo-block').exists()).toBe(true);
        expect(document.title).toBe('Website blocked');

        const remember = wrapper!.find('.redirect-remember input');
        await remember.setValue(true);
        const shortcut = wrapper!.find('.redirect-shortcut');
        expect(shortcut.text()).toContain('target.com');
        await shortcut.trigger('click');
        await settleDashboard();
        expect(mock.find('PUT', '/redirect/REDIRECT/tx-1')[0]).toBeDefined();
        expect(replaceSpy).toHaveBeenCalledWith('/redirect/REDIRECT/tx-1');

        await findButton(wrapper!, 'Allow data collection').trigger('click');
        await settleDashboard();
        expect(mock.find('PUT', '/redirect/PASS/tx-1')[0]).toBeDefined();
        expect(replaceSpy).toHaveBeenCalledWith('/redirect/PASS/tx-1');
    });

    it('handles redirect block options and history back availability', async () => {
        await start('/dashboard/#!/redirect/tx-2/tracker.org');
        expect(wrapper!.text()).toContain('Tracking Link Detected');
        expect(wrapper!.text()).toContain('tracker.org');
        expect(wrapper!.text()).toContain('Unfortunately, eBlocker could not determine the target website');
        expect(wrapper!.text()).not.toContain('Blocking list');
        const continueButton = findButton(wrapper!, 'Continue and allow data collection');
        await continueButton.trigger('click');
        expect(replaceSpy).toHaveBeenCalledWith('/redirect/PASS/tx-2');
        const backButton = findButton(wrapper!, 'Back to previous page');
        expect((backButton.element as HTMLButtonElement).disabled).toBe(window.history.length <= 1);
    });
});
