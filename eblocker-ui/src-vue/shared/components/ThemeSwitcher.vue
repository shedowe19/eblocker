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
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch, type ComponentPublicInstance } from 'vue';
import type { I18n } from '../i18n';
import { useTheme, type ThemePreference } from '../theme';

const props = defineProps<{ i18n: I18n }>();

const { preference, setPreference } = useTheme();
const rootEl = ref<HTMLElement | null>(null);
const triggerEl = ref<HTMLButtonElement | null>(null);
const optionEls = ref<HTMLButtonElement[]>([]);
const open = ref(false);
const activeIndex = ref(0);

const options: { value: ThemePreference; icon: 'light' | 'dark' | 'system' }[] = [
    { value: 'light', icon: 'light' },
    { value: 'dark', icon: 'dark' },
    { value: 'system', icon: 'system' }
];

const t = (key: string, params?: Record<string, unknown>): string => props.i18n.t(key, params);

function optionLabel(value: ThemePreference): string {
    return t('THEME.OPTIONS.' + value.toUpperCase());
}

const currentLabel = computed(() => optionLabel(preference.value));
const triggerLabel = computed(() => t('THEME.TRIGGER', { theme: currentLabel.value }));

function setOptionRef(el: Element | ComponentPublicInstance | null, index: number): void {
    if (el instanceof HTMLButtonElement) {
        optionEls.value[index] = el;
    }
}

function selectedIndex(): number {
    const index = options.findIndex((option) => option.value === preference.value);
    return index === -1 ? 2 : index;
}

function focusOption(index: number): void {
    const count = options.length;
    const next = ((index % count) + count) % count;
    activeIndex.value = next;
    const element = optionEls.value[next];
    if (element) {
        element.focus();
    }
}

function closeAndFocusTrigger(): void {
    open.value = false;
    nextTick(() => triggerEl.value?.focus());
}

function toggleMenu(): void {
    if (!open.value) {
        activeIndex.value = selectedIndex();
    }
    open.value = !open.value;
}

function openWithFocus(position: 'selected' | 'first' | 'last'): void {
    open.value = true;
    activeIndex.value = position === 'first' ? 0 : position === 'last' ? options.length - 1 : selectedIndex();
}

function selectOption(value: ThemePreference): void {
    setPreference(value);
    closeAndFocusTrigger();
}

function onTriggerKeydown(event: KeyboardEvent): void {
    if (event.key === 'ArrowDown') {
        event.preventDefault();
        openWithFocus('first');
    } else if (event.key === 'ArrowUp') {
        event.preventDefault();
        openWithFocus('last');
    }
}

function onMenuKeydown(event: KeyboardEvent): void {
    if (event.key === 'Escape') {
        event.preventDefault();
        event.stopPropagation();
        closeAndFocusTrigger();
    } else if (event.key === 'ArrowDown') {
        event.preventDefault();
        focusOption(activeIndex.value + 1);
    } else if (event.key === 'ArrowUp') {
        event.preventDefault();
        focusOption(activeIndex.value - 1);
    } else if (event.key === 'Home') {
        event.preventDefault();
        focusOption(0);
    } else if (event.key === 'End') {
        event.preventDefault();
        focusOption(options.length - 1);
    }
}

function onDocumentClick(event: MouseEvent): void {
    if (open.value && rootEl.value && !rootEl.value.contains(event.target as Node)) {
        open.value = false;
    }
}

function onRootFocusout(event: FocusEvent): void {
    const next = event.relatedTarget as Node | null;
    if (open.value && rootEl.value && next && !rootEl.value.contains(next)) {
        open.value = false;
    }
}

watch(open, (isOpen) => {
    if (isOpen) {
        nextTick(() => focusOption(activeIndex.value));
    }
});

onMounted(() => {
    document.addEventListener('click', onDocumentClick);
});

onBeforeUnmount(() => {
    document.removeEventListener('click', onDocumentClick);
});
</script>

<template>
    <div
        ref="rootEl"
        class="theme-switcher"
        :class="{ 'is-open': open }"
        @focusout="onRootFocusout"
    >
        <button
            ref="triggerEl"
            type="button"
            class="theme-switcher-trigger"
            :aria-label="triggerLabel"
            :title="triggerLabel"
            aria-haspopup="menu"
            :aria-expanded="open ? 'true' : 'false'"
            @click="toggleMenu"
            @keydown="onTriggerKeydown"
        >
            <svg
                v-if="preference === 'light'"
                class="theme-switcher-icon"
                viewBox="0 0 24 24"
                aria-hidden="true"
                focusable="false"
            >
                <circle cx="12" cy="12" r="4" fill="currentColor"/>
                <path d="M11 1h2v4h-2zm0 18h2v4h-2zM1 11h4v2H1zm18 0h4v2h-4zM4.22 2.81l2.83 2.83-1.41 1.41-2.83-2.83zm12.73 12.73l2.83 2.83-1.41 1.41-2.83-2.83zM19.78 2.81l-2.83 2.83 1.41 1.41 2.83-2.83zM7.05 15.54l-2.83 2.83 1.41 1.41 2.83-2.83z" fill="currentColor"/>
            </svg>
            <svg
                v-else-if="preference === 'dark'"
                class="theme-switcher-icon"
                viewBox="0 0 24 24"
                aria-hidden="true"
                focusable="false"
            >
                <path d="M12.3 2a9.9 9.9 0 0 0-1.9.2A10 10 0 1 0 21.8 13a8 8 0 0 1-9.5-11z" fill="currentColor"/>
            </svg>
            <svg
                v-else
                class="theme-switcher-icon"
                viewBox="0 0 24 24"
                aria-hidden="true"
                focusable="false"
            >
                <path d="M3 4h18v12H3zm-1 2v10h2v2h16v-2h2V6zm6 14h8v2H8z" fill="currentColor" fill-rule="evenodd"/>
            </svg>
            <span class="theme-switcher-current" aria-hidden="true">{{ currentLabel }}</span>
        </button>

        <div
            v-if="open"
            class="theme-switcher-menu"
            role="menu"
            :aria-label="t('THEME.LABEL')"
            @keydown="onMenuKeydown"
        >
            <button
                v-for="(option, index) in options"
                :key="option.value"
                :ref="(el) => setOptionRef(el, index)"
                type="button"
                role="menuitemradio"
                class="theme-switcher-option"
                :class="{ 'is-selected': preference === option.value }"
                :aria-checked="preference === option.value ? 'true' : 'false'"
                :tabindex="preference === option.value ? 0 : -1"
                @click="selectOption(option.value)"
            >
                <svg
                    v-if="option.icon === 'light'"
                    class="theme-switcher-option-icon"
                    viewBox="0 0 24 24"
                    aria-hidden="true"
                    focusable="false"
                >
                    <circle cx="12" cy="12" r="4" fill="currentColor"/>
                    <path d="M11 1h2v4h-2zm0 18h2v4h-2zM1 11h4v2H1zm18 0h4v2h-4zM4.22 2.81l2.83 2.83-1.41 1.41-2.83-2.83zm12.73 12.73l2.83 2.83-1.41 1.41-2.83-2.83zM19.78 2.81l-2.83 2.83 1.41 1.41 2.83-2.83zM7.05 15.54l-2.83 2.83 1.41 1.41 2.83-2.83z" fill="currentColor"/>
                </svg>
                <svg
                    v-else-if="option.icon === 'dark'"
                    class="theme-switcher-option-icon"
                    viewBox="0 0 24 24"
                    aria-hidden="true"
                    focusable="false"
                >
                    <path d="M12.3 2a9.9 9.9 0 0 0-1.9.2A10 10 0 1 0 21.8 13a8 8 0 0 1-9.5-11z" fill="currentColor"/>
                </svg>
                <svg
                    v-else
                    class="theme-switcher-option-icon"
                    viewBox="0 0 24 24"
                    aria-hidden="true"
                    focusable="false"
                >
                    <path d="M3 4h18v12H3zm-1 2v10h2v2h16v-2h2V6zm6 14h8v2H8z" fill="currentColor" fill-rule="evenodd"/>
                </svg>
                <span class="theme-switcher-option-text">
                    <span class="theme-switcher-option-label">{{ optionLabel(option.value) }}</span>
                    <span class="theme-switcher-option-description">{{ t('THEME.DESCRIPTIONS.' + option.value.toUpperCase()) }}</span>
                </span>
                <svg
                    v-if="preference === option.value"
                    class="theme-switcher-check"
                    viewBox="0 0 24 24"
                    aria-hidden="true"
                    focusable="false"
                >
                    <path d="M9 16.17L4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z" fill="currentColor"/>
                </svg>
            </button>
        </div>
    </div>
</template>
