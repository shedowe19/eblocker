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
import { ref, type Ref } from 'vue';
import { ApiError, type ApiClient, type ApiResponse } from '../../shared/api/http';
import type { ProductInfo } from '../../shared/types';
import type { Logger } from '../logger';
import type {
    CardColumnsView,
    ColumnCardPosition,
    DashboardCardModel
} from '../types';
import { getItemBy, sortByProperty } from '../utils/arrayUtils';
import { getScreenSize as defaultGetScreenSize, isOneColumnSize } from '../utils/resolution';
import type { CardAvailabilityService } from './CardAvailabilityService';
import { DataCache } from './DataCaching';
import type { UserService } from './UserService';

const PATH = '/api/dashboardcard';
const PATH_COLUMNS = '/api/dashboardcard/columns';

function emptyColumns(): CardColumnsView {
    return { oneColumn: [], twoColumn: [], threeColumn: [] };
}

function cloneColumns(value: CardColumnsView | undefined): CardColumnsView {
    if (!value) {
        return emptyColumns();
    }
    return {
        oneColumn: (value.oneColumn || []).map((entry) => ({ ...entry })),
        twoColumn: (value.twoColumn || []).map((entry) => ({ ...entry })),
        threeColumn: (value.threeColumn || []).map((entry) => ({ ...entry }))
    };
}

export class CardService {
    private readonly cardCache = new DataCache();
    private readonly cardColumnsCache = new DataCache();
    private forceReload = false;
    private syncTimer: ReturnType<typeof setInterval> | undefined;
    private isReloadDashboard = false;
    private anchorScrollString: string | undefined;
    private visibilityCallback: (() => void) | undefined;
    readonly allCards: Ref<DashboardCardModel[]> = ref([]);
    readonly cardsColumns: Ref<CardColumnsView> = ref(emptyColumns());
    private readonly getScreenSize: () => string;

    constructor(
        private readonly api: ApiClient,
        private readonly logger: Logger,
        private readonly availability: CardAvailabilityService,
        private readonly userService: UserService,
        getScreenSize?: () => string
    ) {
        this.getScreenSize = getScreenSize || (() => defaultGetScreenSize());
    }

    getCards(reload?: boolean): Promise<ApiResponse<DashboardCardModel[]>> {
        return this.cardCache.load(reload, async () => {
            const response = await this.api.get<DashboardCardModel[]>(PATH);
            const cards = Array.isArray(response.data) ? response.data : [];
            if (!Array.isArray(response.data)) {
                this.logger.error('Unable to get dashboard cards', response);
            }
            cards.forEach((card) => {
                card.sortingString = card.name + '.CARD.TITLE';
            });
            return this.updateCardsTitleParam(cards);
        }, (error) => {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Failed to call getCards: ', status + ' - ' + String(data));
        });
    }

    private async updateCardsTitleParam(cards: DashboardCardModel[]): Promise<ApiResponse<DashboardCardModel[]>> {
        await this.userService.getUsers(false).catch(() => undefined);
        cards.forEach((card) => {
            if (card.referencingUserId !== undefined) {
                const user = this.userService.getUserById(card.referencingUserId);
                if (user) {
                    card.titleParam = user.name;
                } else {
                    this.forceReload = true;
                }
            }
        });
        return { data: cards, status: 200, statusText: 'OK', headers: new Headers() };
    }

    getCardColumns(reload?: boolean): Promise<ApiResponse<CardColumnsView>> {
        return this.cardColumnsCache.load(reload, () => this.api.get<CardColumnsView>(PATH_COLUMNS), (error) => {
            const status = error instanceof ApiError ? error.status : 0;
            const data = error instanceof ApiError ? error.data : undefined;
            this.logger.error('Failed to call getCardColumns: ', status + ' - ' + String(data));
        });
    }

    async getDashboardData(reload: boolean | undefined, productInfo: ProductInfo | undefined): Promise<boolean> {
        const reloadAll = this.forceReload || reload === true;
        this.forceReload = false;
        const [cardsResponse, columnsResponse] = await Promise.all([
            this.getCards(reloadAll),
            this.getCardColumns(reloadAll),
            this.availability.updateData()
        ]);
        const cards = Array.isArray(cardsResponse.data) ? cardsResponse.data : [];
        if (this.allCards.value.length > 0 && cards.length === this.allCards.value.length) {
            const temporary = this.setGlobalDisplayProperties(this.allCards.value, productInfo);
            const changed = this.hasAnyGlobalDisplayPropertyChanged(this.allCards.value, temporary);
            if (changed) {
                this.allCards.value = temporary.map((card) => ({ ...card }));
            }
            return changed;
        }
        this.allCards.value = this.setGlobalDisplayProperties(
            cards.map((card) => ({ ...card })),
            productInfo
        );
        this.cardsColumns.value = cloneColumns(columnsResponse.data);
        return true;
    }

    private setGlobalDisplayProperties(
        cards: DashboardCardModel[],
        productInfo: ProductInfo | undefined
    ): DashboardCardModel[] {
        return cards.map((card) => {
            const copy: DashboardCardModel = { ...card };
            copy.displayGlobally = this.availability.isCardAvailable(copy, productInfo);
            copy.showInMenuButDisable = this.availability.onlyShowInDropdown(copy);
            copy.tooltip = this.availability.getTooltipForDisableState(copy);
            return copy;
        });
    }

    private hasAnyGlobalDisplayPropertyChanged(
        list1: DashboardCardModel[],
        list2: DashboardCardModel[]
    ): boolean {
        if (list1.length !== list2.length) {
            throw new Error('Dashboard card list do not have the same size.');
        }
        let changeDetected = false;
        list1.forEach((item) => {
            const other = getItemBy(list2 as unknown as Array<Record<string, unknown>>, 'id', item.id) as unknown as DashboardCardModel | undefined;
            if (other && other.displayGlobally !== item.displayGlobally) {
                changeDetected = true;
            }
        });
        return changeDetected;
    }

    getAllCards(): DashboardCardModel[] {
        return this.allCards.value;
    }

    async saveNewDashboardOrder(columns: CardColumnsView): Promise<unknown> {
        try {
            return await this.api.put<unknown>(PATH_COLUMNS, columns);
        } catch (error) {
            this.logger.error('Error while updating dashboard card columns: ', error);
            return error;
        }
    }

    getRepresentationOfCard(columnsOfCards: DashboardCardModel[][]): CardColumnsView {
        if (columnsOfCards.length === 1) {
            this.cardsColumns.value.oneColumn = this.setCardsNewColumn(columnsOfCards);
        } else if (columnsOfCards.length === 2) {
            this.cardsColumns.value.twoColumn = this.setCardsNewColumn(columnsOfCards);
        } else if (columnsOfCards.length === 3) {
            this.cardsColumns.value.threeColumn = this.setCardsNewColumn(columnsOfCards);
        }
        return this.cardsColumns.value;
    }

    private setCardsNewColumn(columnsOfCards: DashboardCardModel[][]): ColumnCardPosition[] {
        const result: ColumnCardPosition[] = [];
        columnsOfCards.forEach((column, columnIndex) => {
            column.forEach((card, order) => {
                result.push({
                    id: card.id,
                    column: columnIndex + 1,
                    index: order,
                    visible: card.visible !== false,
                    expanded: this.getCardRepresentationById(card.id, this.cardsColumns.value)?.expanded
                });
            });
        });
        return result;
    }

    getCardsByColumns(): DashboardCardModel[][] {
        const columns: DashboardCardModel[][] = [];
        const view = this.cardsColumns.value;
        const screenSize = this.getScreenSize();
        if (isOneColumnSize(screenSize as never)) {
            columns.push(this.getSortedListForColumn(view.oneColumn || [], this.allCards.value, 1));
        } else if (screenSize === 'md') {
            columns.push(this.getSortedListForColumn(view.twoColumn || [], this.allCards.value, 1));
            columns.push(this.getSortedListForColumn(view.twoColumn || [], this.allCards.value, 2));
        } else {
            columns.push(this.getSortedListForColumn(view.threeColumn || [], this.allCards.value, 1));
            columns.push(this.getSortedListForColumn(view.threeColumn || [], this.allCards.value, 2));
            columns.push(this.getSortedListForColumn(view.threeColumn || [], this.allCards.value, 3));
        }
        return columns;
    }

    private getSortedListForColumn(
        cardRepresentations: ColumnCardPosition[],
        allCards: DashboardCardModel[],
        column: number
    ): DashboardCardModel[] {
        const filteredList = sortByProperty(
            cardRepresentations.filter((entry) => entry.column === column) as unknown as Array<Record<string, unknown>>,
            'index'
        ) as unknown as ColumnCardPosition[];
        const cardList: DashboardCardModel[] = [];
        filteredList.forEach((rep) => {
            const card = getItemBy(allCards as unknown as Array<Record<string, unknown>>, 'id', rep.id) as unknown as DashboardCardModel | undefined;
            if (card) {
                card.visible = rep.visible;
                cardList.push(card);
            } else {
                this.logger.warn('Unable to find card with ID ' + rep.id);
            }
        });
        return cardList;
    }

    scheduleDashboardReload(value?: boolean): boolean {
        if (value === true || value === false) {
            this.isReloadDashboard = value;
        }
        return this.isReloadDashboard;
    }

    anchorScroll(value?: string): string | undefined {
        if (typeof value === 'string') {
            this.anchorScrollString = value;
        }
        return this.anchorScrollString;
    }

    scrollToCard(name: string): void {
        const scrollConst = this.anchorScroll();
        if (typeof scrollConst === 'string' && scrollConst === name) {
            if (typeof document !== 'undefined') {
                const element = document.getElementById(name);
                if (element && typeof element.scrollIntoView === 'function') {
                    element.scrollIntoView();
                }
            }
        }
    }

    updateVisibility(card: DashboardCardModel): void {
        if (typeof this.visibilityCallback === 'function') {
            card.visible = !card.visible;
            const prop = this.getColumnPropNameByNumColumns();
            this.cardsColumns.value[prop] = this.updateColumn(this.cardsColumns.value[prop], card);
            void this.saveNewDashboardOrder(this.cardsColumns.value);
            this.visibilityCallback();
        }
    }

    private updateColumn(column: ColumnCardPosition[], card: DashboardCardModel): ColumnCardPosition[] {
        return (column || []).map((entry) => {
            if (String(entry.id) === String(card.id)) {
                return { ...entry, visible: card.visible !== false };
            }
            return { ...entry };
        });
    }

    registerUpdateListener(fn: () => void): void {
        this.visibilityCallback = fn;
    }

    unregisterUpdateListener(): void {
        this.visibilityCallback = undefined;
    }

    isExpanded(cardId: string | number, value?: boolean): boolean {
        if (value !== undefined) {
            if (this.isOneColumn()) {
                this.allCards.value.forEach((card) => {
                    this.setCardRepresentationById(card.id, false, this.cardsColumns.value);
                });
            }
            this.setCardRepresentationById(cardId, value, this.cardsColumns.value);
            void this.saveNewDashboardOrder(this.cardsColumns.value);
            return value;
        }
        const rep = this.getCardRepresentationById(cardId, this.cardsColumns.value);
        return rep !== undefined && rep.expanded !== undefined ? rep.expanded : !this.isOneColumn();
    }

    private isOneColumn(): boolean {
        return isOneColumnSize(this.getScreenSize() as never);
    }

    private getColumnPropNameByNumColumns(): 'oneColumn' | 'twoColumn' | 'threeColumn' {
        const screenSize = this.getScreenSize();
        if (isOneColumnSize(screenSize as never)) {
            return 'oneColumn';
        }
        if (screenSize === 'md') {
            return 'twoColumn';
        }
        return 'threeColumn';
    }

    private getCardRepresentationById(id: string | number, columns: CardColumnsView): ColumnCardPosition | undefined {
        if (!columns) {
            return undefined;
        }
        const prop = this.getColumnPropNameByNumColumns();
        const list = columns[prop] || [];
        return list.find((entry) => String(entry.id) === String(id));
    }

    private setCardRepresentationById(id: string | number, value: boolean, columns: CardColumnsView): void {
        if (!columns) {
            return;
        }
        const prop = this.getColumnPropNameByNumColumns();
        if (Object.prototype.hasOwnProperty.call(columns, prop)) {
            (columns[prop] || []).forEach((rep) => {
                if (String(rep.id) === String(id)) {
                    rep.expanded = value;
                }
            });
        }
    }

    toggleExpandCollapseAll(): void {
        const value = this.isAtLeastOneCollapsed();
        this.allCards.value.forEach((card) => {
            this.setCardRepresentationById(card.id, value, this.cardsColumns.value);
        });
        void this.saveNewDashboardOrder(this.cardsColumns.value);
    }

    isAtLeastOneCollapsed(): boolean {
        const prop = this.getColumnPropNameByNumColumns();
        return Object.prototype.hasOwnProperty.call(this.cardsColumns.value, prop)
            ? this.checkForCollapsedCard(this.cardsColumns.value[prop] || [])
            : false;
    }

    checkForCollapsedCard(columns: Array<{ expanded?: boolean }>): boolean {
        if (!columns || columns.length === 0) {
            return false;
        }
        return columns.some((column) => !column.expanded);
    }

    start(interval?: number): void {
        if (this.syncTimer === undefined && typeof interval === 'number') {
            this.syncTimer = setInterval(() => {
                void this.getCards(true).catch(() => undefined);
                void this.getCardColumns(true).catch(() => undefined);
            }, interval);
        } else if (typeof interval !== 'number') {
            this.logger.warn('Cannot start synch timer with interval ', interval);
        }
    }

    stop(): void {
        if (this.syncTimer !== undefined) {
            clearInterval(this.syncTimer);
            this.syncTimer = undefined;
        }
    }

    async saveOrderFromColumns(columns: DashboardCardModel[][]): Promise<void> {
        const representation = this.getRepresentationOfCard(columns);
        await this.saveNewDashboardOrder(representation);
    }
}
