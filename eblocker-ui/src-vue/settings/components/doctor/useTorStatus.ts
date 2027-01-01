import { inject, onBeforeUnmount, onMounted, ref, watch, type Ref } from 'vue';
import { settingsContextKey } from '../../context';
import {
    TorStatusService,
    isTorStatusAborted,
    isTorStatusInactiveError,
    torStatusErrorKey,
    type TorStatusResponseDto
} from '../../services/torStatus';

export interface UseTorStatusOptions {
    enabled?: () => boolean;
    onInactive?: () => void;
}

/*
 * Loads per-device Tor status on demand: no polling, manual refresh, refresh
 * on window focus / visibility change once the server cache TTL has elapsed,
 * stale data cleared on device switch and late responses discarded.
 */
export function useTorStatus(deviceId: Ref<string | undefined>, options: UseTorStatusOptions = {}) {
    const ctx = inject(settingsContextKey)!;
    const service = (ctx as unknown as { torStatus?: TorStatusService }).torStatus
        || new TorStatusService(ctx.api, ctx.logger);

    const status = ref<TorStatusResponseDto | null>(null);
    const loading = ref(false);
    const errorKey = ref<string | null>(null);
    const activeDeviceId = ref<string | null>(null);
    let controller: AbortController | null = null;
    let requestSeq = 0;
    let loadedAt = 0;

    const enabled = () => (options.enabled ? options.enabled() : true);

    function cancelPending(): void {
        if (controller) {
            try {
                controller.abort();
            } catch (e) {
                // ignore abort errors
            }
            controller = null;
        }
    }

    function clear(): void {
        requestSeq += 1;
        cancelPending();
        status.value = null;
        errorKey.value = null;
        activeDeviceId.value = null;
        loadedAt = 0;
        loading.value = false;
    }

    async function refresh(force: boolean = true): Promise<void> {
        const id = typeof deviceId.value === 'string' ? deviceId.value.trim() : '';
        if (!id || !enabled()) {
            clear();
            return;
        }
        if (loading.value && !force && activeDeviceId.value === id) {
            return;
        }
        requestSeq += 1;
        const seq = requestSeq;
        cancelPending();
        const abortController = typeof AbortController !== 'undefined' ? new AbortController() : null;
        controller = abortController;
        if (status.value && activeDeviceId.value !== id) {
            status.value = null;
            loadedAt = 0;
        }
        activeDeviceId.value = id;
        loading.value = true;
        errorKey.value = null;
        try {
            const response = await service.getStatus(id, abortController ? abortController.signal : undefined);
            if (seq !== requestSeq || deviceId.value !== id) {
                return;
            }
            status.value = response?.data && typeof response.data === 'object' ? response.data : null;
            loadedAt = Date.now();
        } catch (error) {
            if (seq !== requestSeq || isTorStatusAborted(error)) {
                return;
            }
            if (isTorStatusInactiveError(error) && options.onInactive) {
                options.onInactive();
            }
            errorKey.value = torStatusErrorKey(error);
        } finally {
            if (seq === requestSeq) {
                loading.value = false;
                controller = null;
            }
        }
    }

    function cacheTtlMs(): number {
        const ttl = status.value?.cacheTtlSeconds;
        const seconds = typeof ttl === 'number' && Number.isFinite(ttl) && ttl > 0 ? ttl : 3;
        return Math.max(seconds * 1000, 3000);
    }

    function refreshIfStale(): void {
        const id = typeof deviceId.value === 'string' ? deviceId.value.trim() : '';
        if (!id || !enabled() || loading.value) {
            return;
        }
        if (status.value && activeDeviceId.value === id && Date.now() - loadedAt < cacheTtlMs()) {
            return;
        }
        void refresh(true);
    }

    function onFocus(): void {
        refreshIfStale();
    }

    function onVisibilityChange(): void {
        if (typeof document !== 'undefined' && document.visibilityState === 'hidden') {
            return;
        }
        refreshIfStale();
    }

    watch(
        () => [deviceId.value, enabled()] as const,
        ([id, isEnabled]) => {
            if (!id || !isEnabled) {
                clear();
                return;
            }
            if (activeDeviceId.value !== id || status.value === null) {
                status.value = null;
                errorKey.value = null;
                loadedAt = 0;
            }
            void refresh(true);
        },
        { immediate: true }
    );

    onMounted(() => {
        if (typeof window !== 'undefined') {
            window.addEventListener('focus', onFocus);
        }
        if (typeof document !== 'undefined') {
            document.addEventListener('visibilitychange', onVisibilityChange);
        }
    });

    onBeforeUnmount(() => {
        if (typeof window !== 'undefined') {
            window.removeEventListener('focus', onFocus);
        }
        if (typeof document !== 'undefined') {
            document.removeEventListener('visibilitychange', onVisibilityChange);
        }
        requestSeq += 1;
        cancelPending();
    });

    return {
        status,
        loading,
        errorKey,
        refresh
    };
}
