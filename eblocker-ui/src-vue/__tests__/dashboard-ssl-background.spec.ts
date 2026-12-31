import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mount, type VueWrapper } from '@vue/test-utils';
import DashboardApp from '../dashboard/App.vue';
import { createMockFetch, setLocation, setWindowWidth, type MockFetch } from './helpers';
import { makeDashboardRoutes, settleDashboard, type DashboardRouteOptions } from './dashboard-helpers';

class RecordingXhr {
    static calls: string[] = [];
    static status = 500;
    readyState = 0;
    status = 0;
    onreadystatechange: (() => void) | null = null;
    url = '';

    open(_method: string, url: string): void {
        this.url = url;
        RecordingXhr.calls.push(url);
    }

    send(): void {
        this.readyState = 4;
        this.status = RecordingXhr.status;
        if (this.onreadystatechange) {
            this.onreadystatechange();
        }
    }
}

describe('SSL card background certificate check', () => {
    let wrapper: VueWrapper | undefined;

    beforeEach(() => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date(2026, 11, 18, 12, 0, 0));
        setLocation('/dashboard/#!/main');
        setWindowWidth(1300);
        RecordingXhr.calls = [];
        RecordingXhr.status = 500;
        vi.spyOn(console, 'error').mockImplementation(() => undefined);
        vi.spyOn(console, 'warn').mockImplementation(() => undefined);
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
    });

    async function start(options: DashboardRouteOptions = {}): Promise<MockFetch> {
        vi.stubGlobal('XMLHttpRequest', RecordingXhr as unknown as typeof XMLHttpRequest);
        const mock = createMockFetch(makeDashboardRoutes({
            cards: ['SSL'],
            profile: { controlmodeTime: false, controlmodeMaxUsage: false, controlmodeUrls: false },
            ...options
        }));
        vi.stubGlobal('fetch', mock.fetchFn);
        wrapper = mount(DashboardApp);
        await settleDashboard();
        return mock;
    }

    it('does not run the background test or post /ssl/test/undefined without a CA', async () => {
        const mock = await start({
            sslStatus: {
                executeSslBackgroundCheck: true,
                currentCertificateAvailable: false,
                renewalCertificateAvailable: false,
                rootCertSerialNumber: undefined,
                renewalCertSerialNumber: undefined
            }
        });

        expect(RecordingXhr.calls).toEqual([]);
        expect(mock.requests.filter((request) => request.url.includes('/ssl/test/'))).toEqual([]);
        expect(mock.count('POST', '/ssl/test/undefined')).toBe(0);
    });

    it('checks only the current CA when one valid CA exists', async () => {
        const mock = await start({
            sslStatus: {
                executeSslBackgroundCheck: true,
                currentCertificateAvailable: true,
                rootCertSerialNumber: '111',
                renewalCertificateAvailable: false,
                renewalCertSerialNumber: undefined
            }
        });

        expect(RecordingXhr.calls).toEqual(['https://localhost:3001/1']);
        expect(mock.find('POST', '/ssl/test/111')).toHaveLength(1);
        expect(mock.requests.some((request) => request.url.includes('undefined'))).toBe(false);
    });

    it('checks current and renewal CA separately when two valid CAs exist', async () => {
        const mock = await start({
            sslStatus: {
                executeSslBackgroundCheck: true,
                currentCertificateAvailable: true,
                rootCertSerialNumber: '111',
                renewalCertificateAvailable: true,
                renewalCertificateInstalled: false,
                renewalCertificate: { distinguishedName: { commonName: 'eBlocker Renewal CA' } },
                renewalCertificateEndDate: { year: 2027, month: 2, day: 1, daysTill: 400 },
                renewalCertSerialNumber: '222'
            }
        });

        expect(RecordingXhr.calls).toEqual(['https://localhost:3001/1', 'https://localhost:3002/1']);
        expect(mock.find('POST', '/ssl/test/111')).toHaveLength(1);
        expect(mock.find('POST', '/ssl/test/222')).toHaveLength(1);
        expect(mock.requests.some((request) => request.url.includes('undefined'))).toBe(false);
    });

    it('skips a renewal CA without a valid serial instead of sending undefined', async () => {
        const mock = await start({
            sslStatus: {
                executeSslBackgroundCheck: true,
                currentCertificateAvailable: true,
                rootCertSerialNumber: '111',
                renewalCertificateAvailable: true,
                renewalCertSerialNumber: 'undefined'
            }
        });

        expect(RecordingXhr.calls).toEqual(['https://localhost:3001/1']);
        expect(mock.find('POST', '/ssl/test/111')).toHaveLength(1);
        expect(mock.requests.some((request) => request.url.includes('/ssl/test/undefined'))).toBe(false);
    });
});
