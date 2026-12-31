import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiClient } from '../shared/api/http';
import { SslService } from '../dashboard/services/SslService';
import { makeResponse } from './helpers';

class FailingXhr {
    static urls: string[] = [];
    static status = 0;
    readyState = 0;
    status = 0;
    onreadystatechange: (() => void) | null = null;
    url = '';

    open(_method: string, url: string): void {
        this.url = url;
        FailingXhr.urls.push(url);
    }

    send(): void {
        this.readyState = 4;
        this.status = FailingXhr.status;
        if (this.onreadystatechange) {
            this.onreadystatechange();
        }
    }
}

function createService() {
    const posted: string[] = [];
    const fetchFn = vi.fn(async (input: unknown, init?: { method?: string }) => {
        posted.push(String(init?.method || 'GET') + ' ' + String(input));
        return makeResponse({ status: 204 });
    });
    const api = new ApiClient(undefined, fetchFn as never);
    const logger = {
        error: vi.fn(),
        warning: vi.fn(),
        warn: vi.fn(),
        info: vi.fn(),
        debug: vi.fn(),
        success: vi.fn()
    };
    return { service: new SslService(api, logger), posted, logger };
}

describe('dashboard SslService background certificate test', () => {
    afterEach(() => {
        vi.unstubAllGlobals();
        FailingXhr.urls = [];
        FailingXhr.status = 0;
    });

    it('marks a certificate as not installed with its valid serial on TLS test failure', async () => {
        FailingXhr.status = 0;
        vi.stubGlobal('XMLHttpRequest', FailingXhr as unknown as typeof XMLHttpRequest);
        const { service, posted } = createService();

        await expect(service.testSsl(1, '123456', 3001, true)).rejects.toBeDefined();

        expect(FailingXhr.urls).toEqual(['https://localhost:3001/1']);
        expect(posted).toEqual(['POST /ssl/test/123456']);
    });

    it('never probes or posts an undefined or invalid certificate serial', async () => {
        vi.stubGlobal('XMLHttpRequest', FailingXhr as unknown as typeof XMLHttpRequest);
        const { service, posted, logger } = createService();

        for (const serial of [undefined, '', '   ', 'undefined', 'UNDEFINED', 'null', 'abc', '0']) {
            await expect(service.testSsl(1, serial as string | undefined, 3001, true)).rejects.toBeDefined();
        }

        expect(FailingXhr.urls).toEqual([]);
        expect(posted).toEqual([]);
        expect(logger.warning).toHaveBeenCalled();
    });

    it('does not post a fail state when setFailState is false', async () => {
        FailingXhr.status = 500;
        vi.stubGlobal('XMLHttpRequest', FailingXhr as unknown as typeof XMLHttpRequest);
        const { service, posted } = createService();

        await expect(service.testSsl(1, '42', 3001, false)).rejects.toBeDefined();

        expect(FailingXhr.urls).toEqual(['https://localhost:3001/1']);
        expect(posted).toEqual([]);
    });

    it('does not post a fail state when the TLS probe succeeds', async () => {
        FailingXhr.status = 200;
        vi.stubGlobal('XMLHttpRequest', FailingXhr as unknown as typeof XMLHttpRequest);
        const { service, posted } = createService();

        await expect(service.testSsl(1, '42', 3002, true)).resolves.toBeDefined();

        expect(FailingXhr.urls).toEqual(['https://localhost:3002/1']);
        expect(posted).toEqual([]);
    });

    it('rejects without a device id', async () => {
        vi.stubGlobal('XMLHttpRequest', FailingXhr as unknown as typeof XMLHttpRequest);
        const { service, posted } = createService();

        await expect(service.testSsl('', '42', 3001, true)).rejects.toBeDefined();

        expect(FailingXhr.urls).toEqual([]);
        expect(posted).toEqual([]);
    });
});
