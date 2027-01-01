import { nextTick, onBeforeUnmount, watch, type Ref } from 'vue';

const FOCUSABLE_SELECTOR = 'button:not([disabled]), a[href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';

export interface DoctorDialogFocusOptions {
    open: () => boolean;
    dialogRef: Ref<HTMLElement | null>;
    initialFocusRef?: Ref<HTMLElement | null>;
    onEscape: () => void;
}

export function useDoctorDialogFocus(options: DoctorDialogFocusOptions): {
    onKeydown: (event: KeyboardEvent) => void;
    focusable: () => HTMLElement[];
} {
    let previousFocus: HTMLElement | null = null;

    function focusable(): HTMLElement[] {
        const root = options.dialogRef.value;
        if (!root) {
            return [];
        }
        return Array.from(root.querySelectorAll<HTMLElement>(FOCUSABLE_SELECTOR));
    }

    function onKeydown(event: KeyboardEvent): void {
        if (event.key === 'Escape') {
            event.preventDefault();
            options.onEscape();
            return;
        }
        if (event.key !== 'Tab') {
            return;
        }
        const items = focusable();
        if (items.length === 0) {
            event.preventDefault();
            return;
        }
        const first = items[0];
        const last = items[items.length - 1];
        const active = typeof document !== 'undefined' ? document.activeElement as HTMLElement | null : null;
        if (event.shiftKey) {
            if (active === first || !options.dialogRef.value?.contains(active)) {
                event.preventDefault();
                last.focus();
            }
        } else if (active === last) {
            event.preventDefault();
            first.focus();
        }
    }

    watch(options.open, (open) => {
        if (typeof document === 'undefined') {
            return;
        }
        if (open) {
            previousFocus = document.activeElement instanceof HTMLElement ? document.activeElement : null;
            void nextTick(() => {
                const initial = options.initialFocusRef?.value
                    || focusable()[0]
                    || options.dialogRef.value;
                initial?.focus();
            });
        } else if (previousFocus) {
            const target = previousFocus;
            previousFocus = null;
            void nextTick(() => {
                if (target.isConnected) {
                    target.focus();
                }
            });
        }
    });

    onBeforeUnmount(() => {
        if (previousFocus && previousFocus.isConnected) {
            previousFocus.focus();
        }
        previousFocus = null;
    });

    return { onKeydown, focusable };
}
