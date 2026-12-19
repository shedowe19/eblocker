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
import { onBeforeUnmount, onMounted, ref, watch, type Ref } from 'vue';
import type { ControlbarEntryDescriptor } from '../types';
import {
    getAllPages,
    getCurrentPageNumber,
    shouldPaginate
} from '../utils/pagination';

export function useControlbarPagination(entries: Ref<ControlbarEntryDescriptor[]>) {
    const allPages = ref<ControlbarEntryDescriptor[][]>([]);
    const currentPage = ref(0);

    let inProgress = false;
    // e.g. Firefox on iOS sometimes calls resize event when width differs
    let oldWidth = -51;
    let resizeTimer: ReturnType<typeof setTimeout> | undefined;

    function getFirstElement(pageIndex: number): ControlbarEntryDescriptor | undefined {
        const page = allPages.value[pageIndex];
        return Array.isArray(page) && page.length > 0 ? page[0] : undefined;
    }

    function calculatePagination(): void {
        const list = entries.value;
        if (list.length === 0) {
            allPages.value = [];
            currentPage.value = 0;
            inProgress = false;
            return;
        }
        const farMostLeftItem = getFirstElement(currentPage.value) || list[0];
        const currentWidth = window.innerWidth;
        if (shouldPaginate(list, currentWidth)) {
            allPages.value = getAllPages(list, currentWidth);
        } else {
            allPages.value = [list.slice()];
        }
        currentPage.value = getCurrentPageNumber(farMostLeftItem, allPages.value);
        inProgress = false;
    }

    function resizeWrapper(): void {
        if (!inProgress && Math.abs(window.innerWidth - oldWidth) > 50) {
            oldWidth = window.innerWidth;
            inProgress = true;
            resizeTimer = setTimeout(calculatePagination, 0);
        }
    }

    function getCurrentPage(): ControlbarEntryDescriptor[] {
        return allPages.value[currentPage.value] || [];
    }

    function isPaginationActive(): boolean {
        return allPages.value.length > 1;
    }

    function showPaginatorRight(): boolean {
        return isPaginationActive() && currentPage.value !== allPages.value.length - 1;
    }

    function showPaginatorLeft(): boolean {
        return isPaginationActive() && currentPage.value !== 0;
    }

    function nextPage(): void {
        if (currentPage.value < allPages.value.length - 1) {
            currentPage.value++;
        }
    }

    function previousPage(): void {
        if (currentPage.value > 0) {
            currentPage.value--;
        }
    }

    watch(entries, () => {
        calculatePagination();
    }, { immediate: true });

    onMounted(() => {
        window.addEventListener('resize', resizeWrapper);
    });

    onBeforeUnmount(() => {
        window.removeEventListener('resize', resizeWrapper);
        if (resizeTimer !== undefined) {
            clearTimeout(resizeTimer);
            resizeTimer = undefined;
        }
    });

    return {
        allPages,
        currentPage,
        calculatePagination,
        getCurrentPage,
        isPaginationActive,
        showPaginatorLeft,
        showPaginatorRight,
        nextPage,
        previousPage
    };
}
