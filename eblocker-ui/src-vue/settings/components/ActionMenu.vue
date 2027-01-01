<script setup lang="ts">
import { nextTick, onBeforeUnmount, onMounted, ref } from 'vue';

export interface ActionMenuItem {
    id: string;
    label: string;
    disabled?: boolean;
    danger?: boolean;
    title?: string;
}

const props = withDefaults(defineProps<{
    label: string;
    menuId: string;
    items: ActionMenuItem[];
    disabled?: boolean;
    triggerClass?: string;
    menuClass?: string;
    ariaLabel?: string;
}>(), {
    disabled: false,
    triggerClass: '',
    menuClass: '',
    ariaLabel: ''
});

const emit = defineEmits<{
    (e: 'select', id: string): void;
}>();

const open = ref(false);
const root = ref<HTMLElement | null>(null);
const trigger = ref<HTMLButtonElement | null>(null);
const menu = ref<HTMLElement | null>(null);

function focusItem(index: number): void {
    const rootEl = menu.value;
    if (!rootEl) {
        return;
    }
    const buttons = Array.from(rootEl.querySelectorAll<HTMLButtonElement>('button[role="menuitem"]:not([disabled])'));
    if (buttons.length === 0) {
        return;
    }
    const target = buttons[(index + buttons.length) % buttons.length];
    target.focus();
}

function openMenu(focusFirst: boolean = true): void {
    if (props.disabled) {
        return;
    }
    open.value = true;
    if (focusFirst) {
        void nextTick(() => focusItem(0));
    }
}

function closeMenu(restoreFocus: boolean = false): void {
    if (!open.value) {
        return;
    }
    open.value = false;
    if (restoreFocus && trigger.value) {
        trigger.value.focus();
    }
}

function toggle(): void {
    if (open.value) {
        closeMenu(false);
    } else {
        openMenu(true);
    }
}

function onTriggerKeydown(event: KeyboardEvent): void {
    if (props.disabled) {
        return;
    }
    if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
        event.preventDefault();
        openMenu(true);
    } else if (event.key === 'Escape' && open.value) {
        event.preventDefault();
        closeMenu(true);
    } else if (event.key === 'Tab' && open.value) {
        closeMenu(false);
    }
}

function onFocusOut(event: FocusEvent): void {
    if (!open.value) {
        return;
    }
    const next = event.relatedTarget as Node | null;
    if (!next || !root.value || !root.value.contains(next)) {
        closeMenu(false);
    }
}

function onMenuKeydown(event: KeyboardEvent): void {
    if (!open.value) {
        return;
    }
    if (event.key === 'Escape') {
        event.preventDefault();
        event.stopPropagation();
        closeMenu(true);
        return;
    }
    if (event.key === 'Tab') {
        closeMenu(false);
        return;
    }
    const rootEl = menu.value;
    if (!rootEl) {
        return;
    }
    const buttons = Array.from(rootEl.querySelectorAll<HTMLButtonElement>('button[role="menuitem"]:not([disabled])'));
    if (buttons.length === 0) {
        return;
    }
    const activeIndex = buttons.indexOf(document.activeElement as HTMLButtonElement);
    if (event.key === 'ArrowDown') {
        event.preventDefault();
        focusItem(activeIndex === -1 ? 0 : activeIndex + 1);
    } else if (event.key === 'ArrowUp') {
        event.preventDefault();
        focusItem(activeIndex === -1 ? buttons.length - 1 : activeIndex - 1);
    } else if (event.key === 'Home') {
        event.preventDefault();
        focusItem(0);
    } else if (event.key === 'End') {
        event.preventDefault();
        focusItem(buttons.length - 1);
    }
}

function choose(item: ActionMenuItem): void {
    if (item.disabled) {
        return;
    }
    open.value = false;
    emit('select', item.id);
}

function onDocumentClick(event: MouseEvent): void {
    if (!open.value) {
        return;
    }
    if (root.value && !root.value.contains(event.target as Node)) {
        closeMenu(false);
    }
}

function onDocumentKeydown(event: KeyboardEvent): void {
    if (open.value && event.key === 'Escape') {
        event.preventDefault();
        closeMenu(true);
    }
}

onMounted(() => {
    document.addEventListener('click', onDocumentClick);
    document.addEventListener('keydown', onDocumentKeydown);
});

onBeforeUnmount(() => {
    document.removeEventListener('click', onDocumentClick);
    document.removeEventListener('keydown', onDocumentKeydown);
});
</script>

<template>
    <span ref="root" class="settings-action-menu-root" @focusout="onFocusOut">
        <button
            ref="trigger"
            type="button"
            class="eb-button eb-button-flat settings-action-menu-trigger"
            :class="triggerClass"
            :disabled="disabled"
            aria-haspopup="menu"
            :aria-expanded="open ? 'true' : 'false'"
            :aria-controls="menuId"
            :aria-label="ariaLabel || label"
            @click="toggle"
            @keydown="onTriggerKeydown"
        >
            {{ label }}
            <span class="settings-action-menu-caret" aria-hidden="true">▾</span>
        </button>
        <ul
            v-if="open"
            :id="menuId"
            ref="menu"
            role="menu"
            class="settings-action-menu"
            :class="menuClass"
            :aria-label="ariaLabel || label"
            @keydown="onMenuKeydown"
        >
            <li v-for="item in items" :key="item.id" role="none">
                <button
                    type="button"
                    role="menuitem"
                    tabindex="-1"
                    class="settings-action-menu-item"
                    :class="{ 'is-danger': item.danger }"
                    :disabled="item.disabled"
                    :title="item.title"
                    @click="choose(item)"
                >
                    {{ item.label }}
                </button>
            </li>
        </ul>
    </span>
</template>
