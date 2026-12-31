import { computed, ref, type ComputedRef, type Ref } from 'vue';

export interface TableSortState<K extends string> {
    key: K;
    reverse: boolean;
}

export function compareSortValues(a: unknown, b: unknown, reverse: boolean = false): number {
    const aEmpty = a === undefined || a === null || a === '';
    const bEmpty = b === undefined || b === null || b === '';
    if (aEmpty || bEmpty) {
        if (aEmpty && bEmpty) {
            return 0;
        }
        return aEmpty ? 1 : -1;
    }
    let comparison: number;
    if (typeof a === 'number' && typeof b === 'number') {
        comparison = a - b;
    } else if (typeof a === 'boolean' && typeof b === 'boolean') {
        comparison = Number(a) - Number(b);
    } else {
        comparison = String(a).localeCompare(String(b), undefined, { numeric: true, sensitivity: 'base' });
    }
    return reverse ? -comparison : comparison;
}

export interface TableSortControls<K extends string> {
    sortState: Ref<TableSortState<K> | undefined>;
    changeOrder: (key: K) => void;
    ariaSort: (key: K) => 'ascending' | 'descending' | 'none';
    sortIndicator: (key: K) => string;
    sortRows: <T>(rows: T[], valueOf: (row: T, key: K) => unknown) => T[];
}

export function useTableSort<K extends string>(
    initialKey?: K,
    initialReverse: boolean = false
): TableSortControls<K> {
    const sortState = ref<TableSortState<K> | undefined>(
        initialKey ? { key: initialKey, reverse: initialReverse } : undefined
    ) as Ref<TableSortState<K> | undefined>;

    function changeOrder(key: K): void {
        const current = sortState.value;
        if (current && current.key === key) {
            sortState.value = { key, reverse: !current.reverse };
        } else {
            sortState.value = { key, reverse: false };
        }
    }

    function ariaSort(key: K): 'ascending' | 'descending' | 'none' {
        if (!sortState.value || sortState.value.key !== key) {
            return 'none';
        }
        return sortState.value.reverse ? 'descending' : 'ascending';
    }

    function sortIndicator(key: K): string {
        if (!sortState.value || sortState.value.key !== key) {
            return '';
        }
        return sortState.value.reverse ? '▼' : '▲';
    }

    function sortRows<T>(rows: T[], valueOf: (row: T, key: K) => unknown): T[] {
        const state = sortState.value;
        if (!state) {
            return rows.slice();
        }
        return rows.slice().sort((a, b) => compareSortValues(valueOf(a, state.key), valueOf(b, state.key), state.reverse));
    }

    return { sortState, changeOrder, ariaSort, sortIndicator, sortRows };
}

export function useSortedRows<T, K extends string>(
    rows: ComputedRef<T[]> | Ref<T[]>,
    sort: TableSortControls<K>,
    valueOf: (row: T, key: K) => unknown
): ComputedRef<T[]> {
    return computed(() => sort.sortRows(rows.value, valueOf));
}
