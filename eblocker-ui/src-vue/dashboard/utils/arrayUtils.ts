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

type Indexable = Record<string, unknown>;

function normalize(value: unknown): unknown {
    return typeof value === 'string' ? value.toUpperCase() : value;
}

function compare(a: unknown, b: unknown): number {
    if (a === undefined || a === null) {
        return b === undefined || b === null ? 0 : -1;
    }
    if (b === undefined || b === null) {
        return 1;
    }
    if (a < b) {
        return -1;
    }
    if (a > b) {
        return 1;
    }
    return 0;
}

export function sortByPropertyName<T extends Indexable>(unsorted: T[]): T[] {
    return unsorted.slice().sort((a, b) => compare(normalize(a.name), normalize(b.name)));
}

export function sortByProperty<T extends Indexable>(unsorted: T[], property: string): T[] {
    return unsorted.slice().sort((a, b) => {
        const aNorm = normalize(a[property]);
        const bNorm = normalize(b[property]);
        return compare(aNorm, bNorm);
    });
}

export function sortByPropertyWithFallback<T extends Indexable>(
    unsorted: T[],
    property: string,
    fallback?: string
): T[] {
    const fallbackProperty = fallback || property;
    return unsorted.slice().sort((a, b) => {
        const aNorm = normalize(a[property]);
        const bNorm = normalize(b[property]);
        const first = compare(aNorm, bNorm);
        if (first !== 0 || property === fallbackProperty) {
            return first;
        }
        return compare(normalize(a[fallbackProperty]), normalize(b[fallbackProperty]));
    });
}

export function containsByProperty(list: unknown[], property: string, value: unknown): boolean {
    return list.some((entry) => entry !== null && typeof entry === 'object' &&
        (entry as Indexable)[property] === value);
}

export function contains(list: unknown[], value: unknown): boolean {
    return list.some((entry) => entry === value);
}

export function getIndexOf<T extends Indexable>(list: T[], entry: T, property: string): number {
    let index = -1;
    list.forEach((item, i) => {
        if (entry[property] === item[property]) {
            index = i;
        }
    });
    return index;
}

export function getItemBy<T extends Indexable>(
    list: T[] | undefined | null,
    property: string,
    value: unknown
): T | undefined {
    if (!Array.isArray(list)) {
        return undefined;
    }
    return list.find((item) => item !== null && typeof item === 'object' && item[property] === value);
}

export function removeByProperty<T extends Indexable>(list: T[], entry: T, property: string): T[] {
    return list.filter((item) => item[property] !== entry[property]);
}

export function ebFilter<T extends Indexable>(
    array: T[] | undefined | null,
    term: string | undefined | null,
    props: string[]
): T[] {
    if (!array) {
        return [];
    }
    if (!term) {
        return array;
    }
    const lowerTerm = term.toLowerCase();
    return array.filter((item) => props.some((prop) => {
        if (!Object.prototype.hasOwnProperty.call(item, prop)) {
            return false;
        }
        const value = item[prop];
        if (value === undefined || value === null) {
            return false;
        }
        return String(value).toLowerCase().indexOf(lowerTerm) > -1;
    }));
}
