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
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { dashboardContextKey } from '../context';
import type { DashboardCardModel } from '../types';
import type { DropdownItem } from './dropdownTypes';
import RichText from './RichText.vue';

const props = defineProps<{ content: DropdownItem[] }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;
const root = ref<HTMLDivElement | null>(null);
const open = ref(false);
let listenerAttached = false;
let usesTouch = false;

function isInside(target: EventTarget | null): boolean {
    return !!(root.value && target instanceof Node && root.value.contains(target));
}

function eventHandler(event: Event): void {
    if (isInside(event.target)) {
        return;
    }
    open.value = false;
    removeEventListeners();
}

function addEventListeners(): void {
    if (listenerAttached) {
        return;
    }
    usesTouch = typeof window !== 'undefined' && 'ontouchstart' in window;
    if (usesTouch) {
        window.addEventListener('touchstart', eventHandler);
    } else {
        window.addEventListener('click', eventHandler);
    }
    listenerAttached = true;
}

function removeEventListeners(): void {
    if (!listenerAttached) {
        return;
    }
    if (usesTouch) {
        window.removeEventListener('touchstart', eventHandler);
    } else {
        window.removeEventListener('click', eventHandler);
    }
    listenerAttached = false;
}

function toggleDropdown(): void {
    open.value = !open.value;
    if (open.value) {
        addEventListeners();
    } else {
        removeEventListeners();
    }
}

function handleClick(item: DropdownItem, param?: unknown): void {
    window.setTimeout(() => {
        if (item.closeOnClick) {
            open.value = false;
            removeEventListeners();
        }
        if (item.action) {
            item.action(param);
        }
    }, 0);
}

function visible(item: DropdownItem): boolean {
    if (item.isList) {
        return !item.hide || !item.hide();
    }
    return !item.hide || !item.hide();
}

function listOf(item: DropdownItem): DashboardCardModel[] {
    if (!item.getList) {
        return [];
    }
    return item.getList().slice().sort((a, b) => {
        const aKey = String(a.sortingString || '');
        const bKey = String(b.sortingString || '');
        return aKey < bKey ? -1 : aKey > bKey ? 1 : 0;
    });
}

function cardLabel(card: DashboardCardModel): string {
    return t(card.sortingString || '', card.titleParam !== undefined ? { param: card.titleParam } : undefined);
}

onMounted(() => undefined);
onBeforeUnmount(removeEventListeners);
</script>

<template>
    <div ref="root" class="eblocker-dropdown-component dashboard-dropdown">
        <button
            type="button"
            class="dashboard-dropdown-toggle icon-pointer"
            :title="t('SHARED.DROP_DOWN.TOOLTIP')"
            :aria-label="t('SHARED.DROP_DOWN.TOOLTIP')"
            :aria-expanded="open ? 'true' : 'false'"
            aria-haspopup="menu"
            @click="toggleDropdown"
        >
            <img src="/img/icons/baseline-arrow_drop_down.svg" alt="" aria-hidden="true">
        </button>

        <div v-show="open" class="eblocker-dropdown-content" role="menu">
            <template v-for="(item, index) in content" :key="index">
                <template v-if="visible(item)">
                    <template v-if="!item.isList && item.action">
                        <button
                            type="button"
                            class="eblocker-dropdown-item icon-pointer"
                            role="menuitem"
                            @click="handleClick(item)"
                        >
                            <img v-if="item.image" :src="item.image" alt="" aria-hidden="true">
                            <RichText :text="t(item.label || '')" />
                        </button>
                        <hr v-if="index < content.length">
                    </template>

                    <a
                        v-if="!item.isList && item.url"
                        class="eblocker-dropdown-item icon-pointer"
                        target="_blank"
                        rel="noopener noreferrer"
                        :href="t(item.url)"
                        role="menuitem"
                    >
                        <img v-if="item.image" :src="item.image" alt="" aria-hidden="true">
                        <span>{{ t(item.label || '') }}</span>
                    </a>
                    <hr v-if="!item.isList && item.url && index < content.length">

                    <template v-if="item.isList">
                        <button
                            v-for="card in listOf(item)"
                            :key="card.id"
                            type="button"
                            class="eblocker-dropdown-item icon-pointer"
                            role="menuitemcheckbox"
                            :aria-checked="card.visible ? 'true' : 'false'"
                            :title="card.tooltip ? t(card.tooltip) : undefined"
                            @click="handleClick(item, card)"
                        >
                            <img
                                :src="card.visible ? '/img/icons/ic_visibility_on.svg' : '/img/icons/ic_visibility_off.svg'"
                                alt=""
                                aria-hidden="true"
                            >
                            <span>{{ cardLabel(card) }}</span>
                        </button>
                        <hr v-if="index < content.length">
                    </template>
                </template>
            </template>
        </div>
    </div>
</template>
