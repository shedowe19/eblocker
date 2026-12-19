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
import {
    MAX_PIXEL_WHEN_TO_BREAK_PAGE,
    MAX_PIXEL_WHEN_TO_PAGINATE_CONTROLBAR
} from '../constants';
import type { ControlbarEntryDescriptor } from '../types';

export interface WidthEntry {
    maxWidth: number;
}

export interface ControlbarPagination {
    allPages: ControlbarEntryDescriptor[][];
    getCurrentPage(): ControlbarEntryDescriptor[] | undefined;
    isPaginationActive(): boolean;
    showPaginatorLeft(): boolean;
    showPaginatorRight(): boolean;
    nextPage(): void;
    previousPage(): void;
    currentPageIndex(): number;
}

export function getOverallWidth(array: WidthEntry[], property: keyof WidthEntry): number {
    let width = 0;
    array.forEach((entry) => {
        width = width + Number(entry[property] || 0);
    });
    return width;
}

export function doesElementFit(array: WidthEntry[], element: WidthEntry, availableWidth: number): boolean {
    const overallWidth = getOverallWidth(array, 'maxWidth');
    return (overallWidth + element.maxWidth) <= availableWidth;
}

export function getSinglePage<T extends WidthEntry>(array: T[], widthPerPage: number): T[] {
    const page: T[] = [];
    let full = false;
    array.forEach((item, index) => {
        if (index === 0) {
            page.push(item);
        } else if (!full && doesElementFit(page, item, widthPerPage - MAX_PIXEL_WHEN_TO_BREAK_PAGE)) {
            // minus maxPixelWhenToBreakPage to account for eBlocker icons and margin/paginator
            page.push(item);
        } else {
            // keep order: don't add any more elements after this one, even if it fits
            full = true;
        }
    });
    return page;
}

export function getAllPages<T extends WidthEntry>(array: T[], width: number): T[][] {
    const allPages: T[][] = [];
    const page = getSinglePage(array, width);
    allPages.push(page);
    if (page.length === array.length) {
        return allPages;
    }
    const tmp = getAllPages(array.slice(page.length, array.length), width);
    tmp.forEach((item) => {
        allPages.push(item);
    });
    return allPages;
}

export function getCurrentPageNumber<T extends { name?: string }>(
    firstItem: T | undefined,
    allPages: T[][]
): number {
    let newPageNum = 0;
    const firstName = firstItem ? firstItem.name : undefined;
    allPages.forEach((page, index) => {
        page.forEach((item) => {
            if (item.name === firstName) {
                newPageNum = index;
            }
        });
    });
    return newPageNum;
}

export function shouldPaginate(entries: WidthEntry[], currentWidth: number): boolean {
    return (getOverallWidth(entries, 'maxWidth') + MAX_PIXEL_WHEN_TO_PAGINATE_CONTROLBAR) > currentWidth;
}
