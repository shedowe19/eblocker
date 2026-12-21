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
import { SystemService } from '../shared/services/system';
import { createMockFetch, settle } from './helpers';

const PATH = '/api/adminconsole/systemstatus';

describe('SystemService', () => {
    afterEach(() => {
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    it('polls system status on the configured interval and updates state', async () => {
        vi.useFakeTimers();
        const mock = createMockFetch({
            ['GET ' + PATH]: { body: { executionState: 'RUNNING' } }
        });
        const api = new ApiClient(() => 'jwt', mock.fetchFn);
        const service = new SystemService(api);
        expect(service.getCurrentStatus()).toBe('DOWN');
        expect(service.isServerRunning()).toBeUndefined();

        service.start(3000);
        expect(service.isScanningForStatus()).toBe(true);
        expect(service.scanning.value).toBe(true);
        expect(mock.count('GET', PATH)).toBe(0);
        await vi.advanceTimersByTimeAsync(3000);
        await settle();
        expect(mock.count('GET', PATH)).toBe(1);
        expect(mock.find('GET', PATH)[0].headers.get('Authorization')).toBe('Bearer jwt');
        expect(service.getCurrentStatus()).toBe('RUNNING');
        expect(service.isServerRunning()).toBe(true);

        await vi.advanceTimersByTimeAsync(3000);
        await settle();
        expect(mock.count('GET', PATH)).toBe(2);

        service.stop();
        expect(service.isScanningForStatus()).toBe(false);
        expect(service.scanning.value).toBe(false);
        await vi.advanceTimersByTimeAsync(9000);
        expect(mock.count('GET', PATH)).toBe(2);
    });

    it('uses the threshold before marking the server as not running', async () => {
        vi.useFakeTimers();
        const mock = createMockFetch({
            ['GET ' + PATH]: () => {
                throw new Error('network down');
            }
        });
        const api = new ApiClient(undefined, mock.fetchFn);
        const service = new SystemService(api, { logger: () => undefined });
        await expect(service.loadSystemStatus()).resolves.toEqual({ executionState: 'DOWN' });
        expect(service.isServerRunning()).toBe(true);
        expect(service.getCurrentStatus()).toBe('DOWN');
        await service.loadSystemStatus();
        expect(service.isServerRunning()).toBe(true);
        await service.loadSystemStatus();
        expect(service.isServerRunning()).toBe(false);
    });

    it('rejects client errors but resolves server errors as DOWN', async () => {
        const mock = createMockFetch({
            ['GET ' + PATH]: { status: 401, statusText: 'Unauthorized', body: { error: 'unauthorized' } }
        });
        const api = new ApiClient(undefined, mock.fetchFn);
        const service = new SystemService(api, { logger: () => undefined });
        await expect(service.loadSystemStatus()).rejects.toEqual({ error: 'unauthorized' });
        expect(service.getCurrentStatus()).toBe('DOWN');

        mock.route('GET', PATH, { status: 502, statusText: 'Bad Gateway', body: 'down' });
        await expect(service.loadSystemStatus()).resolves.toEqual({ executionState: 'DOWN' });
        expect(service.getCurrentStatus()).toBe('DOWN');
    });

    it('renews the token after a reboot once the server is running again', async () => {
        vi.useFakeTimers();
        let state = 'BOOTING';
        const mock = createMockFetch({
            ['GET ' + PATH]: () => ({ body: { executionState: state } })
        });
        const api = new ApiClient(undefined, mock.fetchFn);
        const service = new SystemService(api, { logger: () => undefined });
        const getToken = vi.fn().mockResolvedValue('new-token');
        service.startTokenWatcher(getToken, 'SETUP');

        await service.loadSystemStatus();
        expect(service.getCurrentStatus()).toBe('BOOTING');
        expect(getToken).not.toHaveBeenCalled();
        await vi.advanceTimersByTimeAsync(5000);
        expect(getToken).not.toHaveBeenCalled();

        state = 'RUNNING';
        await service.loadSystemStatus();
        await settle();
        expect(service.getCurrentStatus()).toBe('RUNNING');
        expect(getToken).toHaveBeenCalledTimes(1);
        expect(getToken).toHaveBeenCalledWith('SETUP');

        await service.loadSystemStatus();
        await vi.advanceTimersByTimeAsync(10000);
        await settle();
        expect(getToken).toHaveBeenCalledTimes(1);
        service.stopTokenWatcher();
    });

    it('loads system parameters with authorization and falls back to an empty object', async () => {
        const mock = createMockFetch({
            ['GET ' + PATH + '/parameters']: {
                body: { cpuTemperatureCelsius: 52.4, architecture: 'aarch64' }
            }
        });
        const api = new ApiClient(() => 'jwt', mock.fetchFn);
        const service = new SystemService(api);
        const parameters = await service.loadSystemParameters();
        expect(parameters).toEqual({ cpuTemperatureCelsius: 52.4, architecture: 'aarch64' });
        const request = mock.find('GET', PATH + '/parameters')[0];
        expect(request.headers.get('Authorization')).toBe('Bearer jwt');

        mock.route('GET', PATH + '/parameters', { body: undefined });
        await expect(service.loadSystemParameters()).resolves.toEqual({});
    });

    it('tracks restart and reload flags', () => {
        const service = new SystemService(new ApiClient(undefined, createMockFetch().fetchFn));
        expect(service.isRestarting()).toBe(false);
        service.setCurrentProcess('RESTART');
        expect(service.isRestarting()).toBe(true);
        expect(service.reloadAfterBoot()).toBe(false);
        expect(service.reloadAfterBoot(true)).toBe(true);
        expect(service.reloadAfterBoot()).toBe(true);
    });
});
