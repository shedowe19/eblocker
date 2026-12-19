/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import type { ComputedRef, Ref } from 'vue';
import { controlbarContextKey } from '../context';

export interface DropdownHandle {
    rootRef: Ref<HTMLElement | null>;
    isOpen: ComputedRef<boolean>;
    toggleSelect(): void;
    closeDropdown: { now(): void };
}

/*
 * Shared behavior of the legacy dropdown directives: only one menu is open at
 * a time, a click outside closes it, and the dropdown state is registered in
 * ControlbarService so the overlay click can close the menu first.
 */
export function useDropdown(label: string): DropdownHandle {
    const ctx = inject(controlbarContextKey)!;
    const rootRef = ref<HTMLElement | null>(null);
    const isOpen = computed(() => ctx.controlbar.isDropdownLabelOpen(label));

    function closeDropdownNow(): void {
        ctx.controlbar.isDropdownOpen(false, label);
    }

    function toggleSelect(): void {
        if (isOpen.value) {
            ctx.controlbar.isDropdownOpen(false, label);
        } else {
            ctx.controlbar.isDropdownOpen(false);
            ctx.controlbar.isDropdownOpen(true, label);
        }
    }

    function onDocumentClick(event: MouseEvent): void {
        if (!isOpen.value) {
            return;
        }
        const root = rootRef.value;
        if (root && event.target instanceof Node && root.contains(event.target)) {
            return;
        }
        ctx.controlbar.isDropdownOpen(false, label);
    }

    onMounted(() => {
        document.addEventListener('click', onDocumentClick);
    });

    onBeforeUnmount(() => {
        document.removeEventListener('click', onDocumentClick);
        ctx.controlbar.isDropdownOpen(false, label);
    });

    return {
        rootRef,
        isOpen,
        toggleSelect,
        closeDropdown: { now: closeDropdownNow }
    };
}
