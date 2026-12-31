<script setup lang="ts">
import { nextTick, onBeforeUnmount, onMounted, ref } from 'vue';

const props = withDefaults(defineProps<{
    labelledby: string;
    panelClass?: string;
    fallbackFocusSelector?: string;
    dismissible?: boolean;
}>(), {
    panelClass: '',
    fallbackFocusSelector: '',
    dismissible: true
});

const emit = defineEmits<{ (e: 'close'): void }>();

const panel = ref<HTMLElement | null>(null);
const reducedMotion = ref(false);
let previouslyFocused: HTMLElement | null = null;
let savedScrollY = 0;
let savedOverflow = '';
let savedScrollbarGutter = '';
let initialHash = '';
let hashChanged = false;

function prefersReducedMotion(): boolean {
    try {
        return typeof window !== 'undefined'
            && typeof window.matchMedia === 'function'
            && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    } catch (e) {
        return false;
    }
}

function getFocusableElements(): HTMLElement[] {
    const root = panel.value;
    if (!root) {
        return [];
    }
    return Array.from(root.querySelectorAll<HTMLElement>(
        'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])'
    )).filter((element) => !element.hasAttribute('hidden'));
}

function onKeydown(event: KeyboardEvent): void {
    if (event.key === 'Escape') {
        if (props.dismissible) {
            event.preventDefault();
            event.stopPropagation();
            emit('close');
        }
        return;
    }
    if (event.key !== 'Tab') {
        return;
    }
    const focusable = getFocusableElements();
    if (focusable.length === 0) {
        event.preventDefault();
        panel.value?.focus();
        return;
    }
    const first = focusable[0];
    const last = focusable[focusable.length - 1];
    const active = document.activeElement;
    if (event.shiftKey) {
        if (active === first || active === panel.value || !panel.value || !panel.value.contains(active)) {
            event.preventDefault();
            last.focus();
        }
    } else if (active === last || !panel.value || !panel.value.contains(active)) {
        event.preventDefault();
        first.focus();
    }
}

function onHashChange(): void {
    if (initialHash && window.location.hash !== initialHash) {
        hashChanged = true;
    }
}

function requestClose(): void {
    if (props.dismissible) {
        emit('close');
    }
}

onMounted(() => {
    previouslyFocused = document.activeElement instanceof HTMLElement && document.activeElement !== document.body
        ? document.activeElement
        : null;
    savedScrollY = typeof window !== 'undefined' ? (window.scrollY || 0) : 0;
    initialHash = typeof window !== 'undefined' ? window.location.hash : '';
    const root = document.documentElement;
    savedOverflow = root.style.overflow;
    savedScrollbarGutter = root.style.scrollbarGutter;
    root.style.overflow = 'hidden';
    root.style.scrollbarGutter = 'stable';
    reducedMotion.value = prefersReducedMotion();
    window.addEventListener('keydown', onKeydown);
    window.addEventListener('hashchange', onHashChange);
    void nextTick(() => {
        const rootPanel = panel.value;
        if (!rootPanel) {
            return;
        }
        const initial = rootPanel.querySelector<HTMLElement>('[data-overlay-initial-focus]');
        if (initial) {
            initial.focus();
        } else {
            rootPanel.focus();
        }
    });
});

onBeforeUnmount(() => {
    window.removeEventListener('keydown', onKeydown);
    window.removeEventListener('hashchange', onHashChange);
    const root = document.documentElement;
    root.style.overflow = savedOverflow;
    root.style.scrollbarGutter = savedScrollbarGutter;
    const sameRoute = !hashChanged && (typeof window === 'undefined' || window.location.hash === initialHash);
    if (sameRoute && savedScrollY > 0) {
        try {
            window.scrollTo(0, savedScrollY);
        } catch (e) {
            // Scrolling may be unavailable in tests or embedded environments.
        }
    }
    if (previouslyFocused && document.contains(previouslyFocused)) {
        previouslyFocused.focus();
    } else if (props.fallbackFocusSelector) {
        const fallback = document.querySelector<HTMLElement>(props.fallbackFocusSelector);
        if (fallback) {
            fallback.focus();
        }
    }
});
</script>

<template>
    <div class="side-overlay" :class="{ 'is-reduced-motion': reducedMotion }">
        <div class="side-overlay-backdrop" aria-hidden="true" @click="requestClose"></div>
        <section
            ref="panel"
            class="side-overlay-panel"
            :class="panelClass"
            role="dialog"
            aria-modal="true"
            :aria-labelledby="labelledby"
            tabindex="-1"
        >
            <slot />
        </section>
    </div>
</template>
