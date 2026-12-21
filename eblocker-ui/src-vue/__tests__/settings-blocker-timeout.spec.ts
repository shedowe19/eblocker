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
import { AdminApiClient } from '../settings/services/AdminApi';
import { BLOCKER_MUTATION_TIMEOUT_MS, BlockerService } from '../settings/services/filters';
import { makeResponse } from './helpers';

function makeLogger() {
    return { debug: vi.fn(), info: vi.fn(), warn: vi.fn(), error: vi.fn() };
}

function makeApiMock() {
    const api = {
        get: vi.fn(async () => ({ data: [] })),
        post: vi.fn(async () => ({ data: {} })),
        put: vi.fn(async () => ({ data: {} })),
        delete: vi.fn(async () => ({ data: {} }))
    };
    return api;
}

describe('BlockerService request timeouts', () => {
    afterEach(() => {
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    it('passes the extended timeout to create, update and delete requests', async () => {
        const api = makeApiMock();
        const service = new BlockerService(api as unknown as AdminApiClient, makeLogger());

        await service.createBlocker({ name: 'new' });
        expect(api.post).toHaveBeenCalledWith(
            '/api/blockers/',
            { name: 'new' },
            { timeoutMs: BLOCKER_MUTATION_TIMEOUT_MS }
        );

        await service.updateBlocker({ id: 7, name: 'edit' });
        expect(api.put).toHaveBeenCalledWith(
            '/api/blockers/7',
            { id: 7, name: 'edit' },
            { timeoutMs: BLOCKER_MUTATION_TIMEOUT_MS }
        );

        await service.deleteBlocker(7);
        expect(api.delete).toHaveBeenCalledWith(
            '/api/blockers/7',
            { timeoutMs: BLOCKER_MUTATION_TIMEOUT_MS }
        );
        expect(BLOCKER_MUTATION_TIMEOUT_MS).toBeGreaterThanOrEqual(180000);
    });

    it('passes the extended timeout when reloading blocker lists, but keeps the default for cached reads', async () => {
        const api = makeApiMock();
        const service = new BlockerService(api as unknown as AdminApiClient, makeLogger());
        const config = { params: { type: 'PATTERN', category: 'TRACKER' } };

        await service.getBlockers(false, config);
        expect(api.get).toHaveBeenLastCalledWith('/api/blockers/?type=PATTERN&category=TRACKER');

        await service.getBlockers(true, config);
        expect(api.get).toHaveBeenLastCalledWith(
            '/api/blockers/?type=PATTERN&category=TRACKER',
            { timeoutMs: BLOCKER_MUTATION_TIMEOUT_MS }
        );
    });

    it('does not abort a slow blocker update after 10 seconds', async () => {
        vi.useFakeTimers();
        let resolveRequest: ((response: Response) => void) | undefined;
        const fetchFn = vi.fn(() => new Promise<Response>((resolve) => {
            resolveRequest = resolve;
        }));
        const api = new AdminApiClient(() => 'jwt', fetchFn);
        const service = new BlockerService(api, makeLogger());

        const update = service.updateBlocker({ id: 1, name: 'Tracker Radar', enabled: true });
        expect(fetchFn).toHaveBeenCalledTimes(1);

        // The old default timeout aborted the request after 10 s while the Pi
        // was still applying large filter lists synchronously.
        await vi.advanceTimersByTimeAsync(10000);
        expect(resolveRequest).toBeDefined();

        resolveRequest!(makeResponse({ body: { id: 1, name: 'Tracker Radar', enabled: true } }));
        await expect(update).resolves.toMatchObject({
            data: { id: 1, name: 'Tracker Radar', enabled: true }
        });
    });
});
