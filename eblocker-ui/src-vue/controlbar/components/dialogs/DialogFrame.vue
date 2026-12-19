<!--
  Copyright 2026 eBlocker Open Source GmbH

  Licensed under the EUPL, Version 1.2 or - as soon they will be
  approved by the European Commission - subsequent versions of the EUPL
  (the "License"); You may not use this work except in compliance with
  the License. You may obtain a copy of the License at:

    https://joinup.ec.europa.eu/page/eupl-text-11-12

  Unless required by applicable law or agreed to in writing, software
  distributed under the License is distributed on an "AS IS" BASIS,
  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
  implied. See the License for the specific language governing
  permissions and limitations under the License.
-->
<script setup lang="ts">
import { nextTick, onBeforeUnmount, onMounted, ref } from 'vue';

const props = withDefaults(defineProps<{
    dialogLabel: string;
    clickOutsideToClose?: boolean;
    dialogClass?: string;
    panelId?: string;
}>(), {
    clickOutsideToClose: false,
    dialogClass: '',
    panelId: undefined
});

const emit = defineEmits<{ (e: 'dismiss', reason: 'escape' | 'backdrop'): void }>();

const backdrop = ref<HTMLDivElement | null>(null);
const panel = ref<HTMLDivElement | null>(null);
let previouslyFocused: HTMLElement | null = null;

function onBackdropClick(): void {
    if (props.clickOutsideToClose) {
        emit('dismiss', 'backdrop');
    }
}

function getFocusableElements(): HTMLElement[] {
    const root = panel.value;
    if (!root) {
        return [];
    }
    return Array.from(root.querySelectorAll<HTMLElement>(
        'input:not([disabled]), select:not([disabled]), textarea:not([disabled]), button:not([disabled]), a[href]'
    ));
}

function onKeydown(event: KeyboardEvent): void {
    if (event.key === 'Escape') {
        event.preventDefault();
        emit('dismiss', 'escape');
        return;
    }
    if (event.key === 'Tab') {
        const focusable = getFocusableElements();
        if (focusable.length === 0) {
            event.preventDefault();
            return;
        }
        const first = focusable[0];
        const last = focusable[focusable.length - 1];
        const active = document.activeElement;
        if (event.shiftKey) {
            if (active === first || !panel.value || !panel.value.contains(active)) {
                event.preventDefault();
                last.focus();
            }
        } else if (active === last || !panel.value || !panel.value.contains(active)) {
            event.preventDefault();
            first.focus();
        }
    }
}

function focusInitial(): void {
    const candidates = getFocusableElements();
    if (candidates.length > 0) {
        candidates[0].focus();
    } else if (panel.value) {
        panel.value.focus();
    }
}

onMounted(() => {
    previouslyFocused = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    window.addEventListener('keydown', onKeydown);
    void nextTick(focusInitial);
});

onBeforeUnmount(() => {
    window.removeEventListener('keydown', onKeydown);
    if (previouslyFocused && document.contains(previouslyFocused)) {
        previouslyFocused.focus();
    }
});
</script>

<template>
    <div ref="backdrop" class="controlbar-dialog-backdrop" @click.self="onBackdropClick">
        <div
            ref="panel"
            :id="panelId"
            class="controlbar-dialog"
            :class="dialogClass"
            role="dialog"
            aria-modal="true"
            :aria-label="dialogLabel"
            tabindex="-1"
        >
            <slot />
        </div>
    </div>
</template>
