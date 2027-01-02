import { computed, onBeforeUnmount, ref, watch, type Ref } from 'vue';
import type { I18n } from '../shared/i18n';
import type { DrainState } from './services/update';

export const REBOOT_REQUEST_CONFIRMATION_TIMEOUT_MS = 20000;

export interface RebootActionResponse {
    data?: unknown;
}

export interface UseRebootActionOptions {
    i18n: I18n;
    pending: Ref<boolean>;
    drainState: Ref<DrainState>;
    blocked: Ref<boolean>;
    confirm: () => Promise<unknown>;
    request: () => Promise<RebootActionResponse | undefined>;
    refresh: () => void | Promise<unknown>;
}

function isProgressDrain(state: DrainState): boolean {
    return state === 'draining' || state === 'restarting' || state === 'rebooting';
}

export function useRebootAction(options: UseRebootActionOptions) {
    const inFlight = ref(false);
    const requested = ref(false);
    const error = ref('');
    const inProgress = computed(() => isProgressDrain(options.drainState.value));
    const busy = computed(() => inFlight.value || requested.value || inProgress.value || options.blocked.value);
    let confirmationTimer: ReturnType<typeof setTimeout> | undefined;
    let sawProgress = false;
    let disposed = false;

    function clearConfirmationTimer(): void {
        if (confirmationTimer !== undefined) {
            clearTimeout(confirmationTimer);
            confirmationTimer = undefined;
        }
    }

    function startConfirmationTimer(): void {
        clearConfirmationTimer();
        if (disposed) {
            return;
        }
        confirmationTimer = setTimeout(() => {
            confirmationTimer = undefined;
            if (disposed || !requested.value || !options.pending.value || isProgressDrain(options.drainState.value)) {
                return;
            }
            requested.value = false;
            error.value = options.i18n.t('ADMINCONSOLE.UPDATE.REBOOT.ACTION_NOT_CONFIRMED');
        }, REBOOT_REQUEST_CONFIRMATION_TIMEOUT_MS);
    }

    watch(options.pending, (pending) => {
        if (!pending) {
            requested.value = false;
            error.value = '';
            sawProgress = false;
            clearConfirmationTimer();
        }
    });

    watch(options.drainState, (state) => {
        if (isProgressDrain(state)) {
            sawProgress = true;
            clearConfirmationTimer();
            error.value = '';
        } else if (sawProgress) {
            sawProgress = false;
            if (options.pending.value) {
                requested.value = false;
            }
        }
    });

    watch(options.blocked, (blocked) => {
        if (blocked && requested.value) {
            requested.value = false;
            clearConfirmationTimer();
            error.value = options.i18n.t('ADMINCONSOLE.UPDATE.REBOOT.ACTION_NOT_CONFIRMED');
        }
    });

    onBeforeUnmount(() => {
        disposed = true;
        clearConfirmationTimer();
    });

    const label = computed(() => {
        if (inFlight.value) {
            return options.i18n.t('ADMINCONSOLE.UPDATE.REBOOT.ACTION_PENDING');
        }
        if (inProgress.value) {
            return options.i18n.t('ADMINCONSOLE.UPDATE.REBOOT.ACTION_IN_PROGRESS');
        }
        if (requested.value) {
            return options.i18n.t('ADMINCONSOLE.UPDATE.REBOOT.ACTION_REQUESTED');
        }
        return options.i18n.t('ADMINCONSOLE.UPDATE.REBOOT.REBOOT_NOW');
    });

    async function submit(): Promise<void> {
        if (disposed || inFlight.value || requested.value || inProgress.value || options.blocked.value) {
            return;
        }
        inFlight.value = true;
        error.value = '';
        try {
            const response = await options.request();
            if (disposed) {
                return;
            }
            if (!response || !response.data) {
                throw new Error('Reboot request was not accepted');
            }
            if (options.blocked.value) {
                error.value = options.i18n.t('ADMINCONSOLE.UPDATE.REBOOT.ACTION_NOT_CONFIRMED');
                return;
            }
            if (!options.pending.value) {
                return;
            }
            requested.value = true;
            void Promise.resolve(options.refresh()).catch(() => undefined);
            startConfirmationTimer();
        } catch (e) {
            if (!disposed) {
                error.value = options.i18n.t('ADMINCONSOLE.UPDATE.REBOOT.ACTION_ERROR');
            }
        } finally {
            if (!disposed) {
                inFlight.value = false;
            }
        }
    }

    function requestNow(): void {
        if (busy.value) {
            return;
        }
        let confirmed: Promise<unknown>;
        try {
            confirmed = options.confirm();
        } catch (e) {
            return;
        }
        Promise.resolve(confirmed).then(() => submit()).catch(() => undefined);
    }

    return { inFlight, requested, error, busy, label, requestNow };
}
