import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useDiagnosticRunsPoller } from '../settings/components/doctor/useDiagnosticRunsPoller';
import type { DiagnosticRun, DiagnosticToolsService } from '../settings/services/diagnosticTools';
import { settle } from './helpers';

const activeRun: DiagnosticRun = {
    id: 'run-1',
    tool: 'PING',
    state: 'RUNNING',
    endsAt: '2027-01-01T10:01:00Z'
};

function ok(active: DiagnosticRun[], recent: DiagnosticRun[] = []) {
    return { data: { active, recent } } as any;
}

function makeService(impl: (options: { active?: boolean; limit?: number }) => Promise<any>) {
    const getRuns = vi.fn(impl);
    return { service: { getRuns } as unknown as DiagnosticToolsService, getRuns };
}

function setHidden(hidden: boolean): void {
    Object.defineProperty(document, 'hidden', { configurable: true, value: hidden });
    document.dispatchEvent(new Event('visibilitychange'));
}

beforeEach(() => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date('2027-01-01T10:00:00Z'));
    Object.defineProperty(document, 'hidden', { configurable: true, value: false });
});

afterEach(() => {
    vi.useRealTimers();
    vi.restoreAllMocks();
    Object.defineProperty(document, 'hidden', { configurable: true, value: false });
});

describe('useDiagnosticRunsPoller error recovery and timer hygiene', () => {
    it('retries after an initial load failure with backoff, recovers and resumes 2 s polling', async () => {
        let calls = 0;
        const { service, getRuns } = makeService(async () => {
            calls += 1;
            if (calls === 1) {
                throw new Error('offline');
            }
            return ok([activeRun]);
        });
        const poller = useDiagnosticRunsPoller(service, { intervalMs: 2000, retryMaxIntervalMs: 8000 });
        poller.start();
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(1);
        expect(poller.error.value).toBe('ADMINCONSOLE.DIAGNOSTICS.RUNS.LOAD_ERROR');
        expect(poller.loaded.value).toBe(false);
        expect(poller.isPolling()).toBe(false);
        expect(poller.isRetrying()).toBe(true);

        await vi.advanceTimersByTimeAsync(1999);
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(1);
        await vi.advanceTimersByTimeAsync(1);
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(2);
        expect(poller.error.value).toBeNull();
        expect(poller.loaded.value).toBe(true);
        expect(poller.active.value).toHaveLength(1);
        expect(poller.isPolling()).toBe(true);
        expect(poller.isRetrying()).toBe(false);

        await vi.advanceTimersByTimeAsync(2000);
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(3);

        poller.stop();
        await vi.advanceTimersByTimeAsync(6000);
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(3);
        expect(vi.getTimerCount()).toBe(0);
    });

    it('bounds retry backoff and never creates a tight retry loop', async () => {
        const { service, getRuns } = makeService(async () => {
            throw new Error('offline');
        });
        const poller = useDiagnosticRunsPoller(service, { intervalMs: 2000, retryMaxIntervalMs: 8000 });
        poller.start();
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(1);
        expect(poller.isRetrying()).toBe(true);

        await vi.advanceTimersByTimeAsync(100);
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(1);

        await vi.advanceTimersByTimeAsync(1900);
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(2);

        await vi.advanceTimersByTimeAsync(3999);
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(2);
        await vi.advanceTimersByTimeAsync(1);
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(3);

        await vi.advanceTimersByTimeAsync(8000);
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(4);

        await vi.advanceTimersByTimeAsync(8000);
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(5);

        await vi.advanceTimersByTimeAsync(8000);
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(6);
        expect(poller.error.value).toBe('ADMINCONSOLE.DIAGNOSTICS.RUNS.LOAD_ERROR');
        poller.stop();
        expect(vi.getTimerCount()).toBe(0);
    });

    it('re-arms polling when the visibility resume refresh fails while active runs are known', async () => {
        let failNext = false;
        let active: DiagnosticRun[] = [activeRun];
        const { service, getRuns } = makeService(async () => {
            if (failNext) {
                failNext = false;
                throw new Error('offline');
            }
            return ok(active);
        });
        const poller = useDiagnosticRunsPoller(service, { intervalMs: 2000, retryMaxIntervalMs: 8000 });
        poller.start();
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(1);
        expect(poller.isPolling()).toBe(true);

        setHidden(true);
        expect(poller.isPolling()).toBe(false);
        await vi.advanceTimersByTimeAsync(4000);
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(1);

        failNext = true;
        setHidden(false);
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(2);
        expect(poller.error.value).toBe('ADMINCONSOLE.DIAGNOSTICS.RUNS.LOAD_ERROR');
        expect(poller.active.value).toHaveLength(1);
        expect(poller.isPolling()).toBe(true);

        active = [];
        await vi.advanceTimersByTimeAsync(2000);
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(3);
        expect(poller.error.value).toBeNull();
        expect(poller.active.value).toHaveLength(0);
        expect(poller.isPolling()).toBe(false);

        await vi.advanceTimersByTimeAsync(6000);
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(3);
        poller.stop();
        expect(vi.getTimerCount()).toBe(0);
    });

    it('retries with backoff when the visibility resume refresh fails with no known active runs', async () => {
        let fail = true;
        const { service, getRuns } = makeService(async () => {
            if (fail) {
                throw new Error('offline');
            }
            return ok([]);
        });
        const poller = useDiagnosticRunsPoller(service, { intervalMs: 2000, retryMaxIntervalMs: 8000 });
        poller.start();
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(1);
        expect(poller.isRetrying()).toBe(true);

        setHidden(true);
        expect(poller.isRetrying()).toBe(false);
        setHidden(false);
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(2);
        expect(poller.error.value).toBe('ADMINCONSOLE.DIAGNOSTICS.RUNS.LOAD_ERROR');
        expect(poller.isRetrying()).toBe(true);

        fail = false;
        await vi.advanceTimersByTimeAsync(2000);
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(3);
        expect(poller.error.value).toBeNull();
        expect(poller.loaded.value).toBe(true);
        expect(poller.isRetrying()).toBe(false);
        expect(poller.isPolling()).toBe(false);

        await vi.advanceTimersByTimeAsync(6000);
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(3);
        poller.stop();
        expect(vi.getTimerCount()).toBe(0);
    });

    it('keeps polling PENDING device analysis runs across the PENDING->RUNNING transition and reports completion', async () => {
        const pending: DiagnosticRun = {
            id: 'run-pending',
            tool: 'DEVICE_ANALYSIS',
            state: 'PENDING',
            createdAt: '2027-01-01T09:59:50Z',
            startedAt: null,
            endsAt: '2027-01-01T10:09:50Z'
        };
        const running: DiagnosticRun = { ...pending, state: 'RUNNING', startedAt: '2027-01-01T09:59:51Z' };
        const finished: DiagnosticRun = { ...running, state: 'COMPLETED', finishedAt: '2027-01-01T10:00:00Z', resultAvailable: true };
        let active: DiagnosticRun[] = [pending];
        let recent: DiagnosticRun[] = [];
        const { service, getRuns } = makeService(async () => ok(active, recent));
        const onCompleted = vi.fn();
        const poller = useDiagnosticRunsPoller(service, { intervalMs: 2000, onCompleted });
        poller.start();
        await settle();
        expect(poller.active.value[0].state).toBe('PENDING');
        expect(poller.isPolling()).toBe(true);

        active = [running];
        await vi.advanceTimersByTimeAsync(2000);
        await settle();
        expect(poller.active.value[0].state).toBe('RUNNING');
        expect(poller.isPolling()).toBe(true);

        active = [];
        recent = [finished];
        await vi.advanceTimersByTimeAsync(2000);
        await settle();
        expect(poller.active.value).toHaveLength(0);
        expect(onCompleted).toHaveBeenCalledWith(expect.objectContaining({ id: 'run-pending', state: 'COMPLETED' }));
        expect(poller.isPolling()).toBe(false);
        poller.stop();
        expect(vi.getTimerCount()).toBe(0);
    });

    it('leaves no timers armed for empty results or after stop', async () => {
        const { service, getRuns } = makeService(async () => ok([]));
        const poller = useDiagnosticRunsPoller(service, { intervalMs: 2000 });
        poller.start();
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(1);
        expect(poller.isPolling()).toBe(false);
        expect(poller.isRetrying()).toBe(false);
        expect(vi.getTimerCount()).toBe(0);
        await vi.advanceTimersByTimeAsync(10000);
        await settle();
        expect(getRuns).toHaveBeenCalledTimes(1);

        poller.stop();
        poller.stop();
        expect(vi.getTimerCount()).toBe(0);
    });
});
