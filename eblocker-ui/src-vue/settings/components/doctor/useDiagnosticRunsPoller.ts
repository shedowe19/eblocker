import { ref, type Ref } from 'vue';
import {
    DIAGNOSTIC_POLL_INTERVAL_MS,
    isDiagnosticActiveState,
    type DiagnosticRun,
    type DiagnosticToolsService
} from '../../services/diagnosticTools';

export interface DiagnosticRunsPollerOptions {
    intervalMs?: number;
    limit?: number;
    activeOnly?: boolean;
    hideWhenDocumentHidden?: boolean;
    onCompleted?: (run: DiagnosticRun) => void;
}

export interface DiagnosticRunsPoller {
    readonly active: Ref<DiagnosticRun[]>;
    readonly recent: Ref<DiagnosticRun[]>;
    readonly loading: Ref<boolean>;
    readonly loaded: Ref<boolean>;
    readonly error: Ref<string | null>;
    refresh(): Promise<void>;
    start(): void;
    stop(): void;
    isPolling(): boolean;
    seed(runs: { active?: DiagnosticRun[]; recent?: DiagnosticRun[] }): void;
}

/*
 * Polls GET /runs every 2 s only while at least one active run exists.
 * The timer stops when no active run is left or the document is hidden,
 * never overlaps two requests and ignores stale responses.
 */
export function useDiagnosticRunsPoller(
    service: DiagnosticToolsService,
    options: DiagnosticRunsPollerOptions = {}
): DiagnosticRunsPoller {
    const intervalMs = options.intervalMs ?? DIAGNOSTIC_POLL_INTERVAL_MS;
    const limit = options.limit ?? 20;
    const activeOnly = options.activeOnly === true;
    const hideWhenDocumentHidden = options.hideWhenDocumentHidden !== false;

    const active = ref<DiagnosticRun[]>([]);
    const recent = ref<DiagnosticRun[]>([]);
    const loading = ref(false);
    const loaded = ref(false);
    const error = ref<string | null>(null);

    let timer: ReturnType<typeof setInterval> | undefined;
    let disposed = false;
    let started = false;
    let inFlight = false;
    let pendingRefresh = false;
    let requestSeq = 0;
    let lastActiveStates = new Map<string, string>();
    let visibilityBound = false;

    function documentHidden(): boolean {
        return hideWhenDocumentHidden && typeof document !== 'undefined' && document.hidden === true;
    }

    function clearTimer(): void {
        if (timer !== undefined) {
            clearInterval(timer);
            timer = undefined;
        }
    }

    function schedule(): void {
        if (disposed || !started || documentHidden()) {
            clearTimer();
            return;
        }
        if (active.value.length > 0) {
            if (timer === undefined) {
                timer = setInterval(() => {
                    void refresh();
                }, intervalMs);
            }
        } else {
            clearTimer();
        }
    }

    function notifyCompleted(previousStates: Map<string, string>): void {
        if (!options.onCompleted) {
            return;
        }
        const stillActive = new Map<string, string>();
        active.value.forEach((run) => stillActive.set(run.id, run.state));
        previousStates.forEach((state, id) => {
            if (isDiagnosticActiveState(state) && !stillActive.has(id)) {
                const finished = [...recent.value, ...active.value].find((entry) => entry.id === id);
                if (finished && !isDiagnosticActiveState(finished.state)) {
                    options.onCompleted!(finished);
                }
            }
        });
    }

    function rememberStates(): Map<string, string> {
        const map = new Map<string, string>();
        active.value.forEach((run) => map.set(run.id, run.state));
        return map;
    }

    function seed(runs: { active?: DiagnosticRun[]; recent?: DiagnosticRun[] }): void {
        if (disposed) {
            return;
        }
        active.value = Array.isArray(runs.active) ? runs.active : [];
        recent.value = Array.isArray(runs.recent) ? runs.recent : [];
        lastActiveStates = rememberStates();
        loaded.value = true;
        schedule();
    }

    async function refresh(): Promise<void> {
        if (disposed) {
            return;
        }
        if (inFlight) {
            pendingRefresh = true;
            return;
        }
        inFlight = true;
        loading.value = true;
        const seq = ++requestSeq;
        const previousStates = lastActiveStates.size > 0 ? new Map(lastActiveStates) : rememberStates();
        try {
            const response = await service.getRuns(activeOnly ? { active: true, limit } : { limit });
            if (disposed || seq !== requestSeq) {
                return;
            }
            const data = response.data || {};
            const nextActive = Array.isArray(data.active) ? data.active : [];
            const nextRecent = activeOnly
                ? (recent.value.length > 0 && active.value.length === 0 ? recent.value : [])
                : (Array.isArray(data.recent) ? data.recent : []);
            active.value = nextActive;
            if (!activeOnly) {
                recent.value = nextRecent;
            } else if (nextRecent.length > 0) {
                recent.value = nextRecent;
            }
            error.value = null;
            loaded.value = true;
            notifyCompleted(previousStates);
            lastActiveStates = rememberStates();
            schedule();
        } catch (err) {
            if (disposed || seq !== requestSeq) {
                return;
            }
            if (!isDiagnosticAbortedError(err)) {
                error.value = 'ADMINCONSOLE.DIAGNOSTICS.RUNS.LOAD_ERROR';
            }
        } finally {
            if (seq === requestSeq) {
                inFlight = false;
                loading.value = false;
                if (pendingRefresh && !disposed) {
                    pendingRefresh = false;
                    void refresh();
                }
            }
        }
    }

    function isDiagnosticAbortedError(err: unknown): boolean {
        if (err && typeof err === 'object') {
            const record = err as { status?: number; statusText?: string; name?: string };
            if (record.name === 'AbortError') {
                return true;
            }
            if (record.status === 0 && record.statusText === 'aborted') {
                return true;
            }
        }
        return false;
    }

    function onVisibilityChange(): void {
        if (disposed || !started) {
            return;
        }
        if (documentHidden()) {
            clearTimer();
            return;
        }
        void refresh();
    }

    function start(): void {
        if (started || disposed) {
            return;
        }
        started = true;
        if (!visibilityBound && hideWhenDocumentHidden && typeof document !== 'undefined') {
            document.addEventListener('visibilitychange', onVisibilityChange);
            visibilityBound = true;
        }
        if (!documentHidden()) {
            void refresh();
        }
    }

    function stop(): void {
        disposed = true;
        started = false;
        clearTimer();
        if (visibilityBound && typeof document !== 'undefined') {
            document.removeEventListener('visibilitychange', onVisibilityChange);
            visibilityBound = false;
        }
    }

    return {
        active,
        recent,
        loading,
        loaded,
        error,
        refresh,
        start,
        stop,
        isPolling: () => timer !== undefined,
        seed
    };
}
