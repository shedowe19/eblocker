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
import { computed, inject, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { dashboardContextKey } from '../context';
import { detectDevice } from '../utils/deviceDetector';
import { getScreenSize } from '../utils/resolution';
import type { DashboardCardModel } from '../types';
import CardView from './CardView.vue';

const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const initFinished = ref(false);
const columns = ref<DashboardCardModel[][]>([]);
const screenRes = ref(getScreenSize(window.innerWidth));
const classScreen = computed(() => 'custom-column-' + screenRes.value);
let visibleInterval: ReturnType<typeof setInterval> | undefined;
let resizeTimer: ReturnType<typeof setTimeout> | undefined;
let idleTimeout: ReturnType<typeof setTimeout> | undefined;
let dragCard: DashboardCardModel | undefined;
let dragSourceColumn = -1;
let dragSourceIndex = -1;
let mounted = false;

const cardClass = computed(() => 'screen-size-' + screenRes.value);

function setDashboardScreenClass(): void {
    // kept for parity: MainDashboard root has screen-size-* class
    screenRes.value = getScreenSize(window.innerWidth);
}

async function getDashboardData(reload: boolean): Promise<void> {
    const doReload = ctx.cards.scheduleDashboardReload() || reload;
    ctx.cards.scheduleDashboardReload(false);
    try {
        const hasChanged = await ctx.cards.getDashboardData(doReload, ctx.productInfo.value);
        if (hasChanged || !Array.isArray(columns.value) || columns.value.length === 0) {
            columns.value = ctx.cards.getCardsByColumns();
        }
        if (columns.value.length === 0) {
            columns.value = ctx.cards.getCardsByColumns();
        }
    } catch (error) {
        ctx.logger.error('Could not load dashboard data', error);
        if (columns.value.length === 0) {
            columns.value = ctx.cards.getCardsByColumns();
        }
    }
}

async function finishInit(): Promise<void> {
    await getDashboardData(false);
    initFinished.value = true;
    ctx.dataService.on();
    startVisibleInterval();
}

function startVisibleInterval(): void {
    if (visibleInterval === undefined) {
        visibleInterval = setInterval(() => {
            void getDashboardData(false);
        }, 3000);
    }
}

function stopVisibleInterval(): void {
    if (visibleInterval !== undefined) {
        clearInterval(visibleInterval);
        visibleInterval = undefined;
    }
}

function updateVisibility(): void {
    columns.value = ctx.cards.getCardsByColumns();
}

function resizeWrapper(): void {
    if (resizeTimer !== undefined) {
        return;
    }
    resizeTimer = setTimeout(() => {
        resizeTimer = undefined;
        const oldScreenRes = screenRes.value;
        const newRes = getScreenSize(window.innerWidth);
        if (oldScreenRes !== newRes) {
            screenRes.value = newRes;
            columns.value = ctx.cards.getCardsByColumns();
            setDashboardScreenClass();
        }
    }, 300);
}

function onBlurHandler(): void {
    const sec = 1200 / 2;
    if (idleTimeout === undefined && ctx.dataService.isRunning()) {
        ctx.logger.debug('Dashboard not active. Shutting services off in ' + sec + ' seconds. ');
        idleTimeout = setTimeout(() => {
            idleTimeout = undefined;
            ctx.dataService.off();
        }, sec * 1000);
    }
}

function onFocusHandler(): void {
    if (idleTimeout !== undefined) {
        ctx.logger.debug('Dashboard active. Timer canceled ');
        clearTimeout(idleTimeout);
        idleTimeout = undefined;
    } else if (!ctx.dataService.isRunning()) {
        ctx.logger.debug('Dashboard active. Starting services.');
        ctx.dataService.on();
    }
}

function onDragStart(card: DashboardCardModel, columnIndex: number, event: DragEvent): void {
    dragCard = card;
    dragSourceColumn = columnIndex;
    dragSourceIndex = columns.value[columnIndex] ? columns.value[columnIndex].findIndex((c) => String(c.id) === String(card.id)) : -1;
    if (event.dataTransfer) {
        event.dataTransfer.effectAllowed = 'move';
        try {
            event.dataTransfer.setData('text/plain', String(card.id));
        } catch (e) {
            // ignore
        }
    }
}

function removeDragged(columnsCopy: DashboardCardModel[][]): void {
    if (!dragCard) {
        return;
    }
    columnsCopy.forEach((column) => {
        const index = column.findIndex((card) => String(card.id) === String(dragCard!.id));
        if (index !== -1) {
            column.splice(index, 1);
        }
    });
}

function finishDrop(columnsCopy: DashboardCardModel[][]): void {
    dragCard = undefined;
    dragSourceColumn = -1;
    columns.value = columnsCopy.map((column) => column.slice());
    void ctx.cards.saveOrderFromColumns(columns.value);
}

function dropOnColumn(columnIndex: number, event: DragEvent): void {
    if (!dragCard) {
        return;
    }
    event.preventDefault();
    const copy = columns.value.map((column) => column.slice());
    removeDragged(copy);
    if (!copy[columnIndex]) {
        copy[columnIndex] = [];
    }
    copy[columnIndex].push(dragCard);
    finishDrop(copy);
}

function dropOnCard(targetColumnIndex: number, targetCard: DashboardCardModel, event: DragEvent): void {
    if (!dragCard) {
        return;
    }
    event.preventDefault();
    event.stopPropagation();
    if (String(dragCard.id) === String(targetCard.id)) {
        dragCard = undefined;
        dragSourceColumn = -1;
        return;
    }
    const copy = columns.value.map((column) => column.slice());
    const dragged = dragCard;
    const targetOriginalIndex = copy[targetColumnIndex].findIndex((card) => String(card.id) === String(targetCard.id));
    const movingDown = dragSourceColumn === targetColumnIndex && dragSourceIndex !== -1 &&
        dragSourceIndex < targetOriginalIndex;
    removeDragged(copy);
    const targetIndex = copy[targetColumnIndex].findIndex((card) => String(card.id) === String(targetCard.id));
    if (targetIndex === -1) {
        copy[targetColumnIndex].push(dragged);
    } else {
        copy[targetColumnIndex].splice(targetIndex + (movingDown ? 1 : 0), 0, dragged);
    }
    dragSourceIndex = -1;
    finishDrop(copy);
}

function dragEnd(): void {
    dragCard = undefined;
    dragSourceColumn = -1;
    dragSourceIndex = -1;
}

void dragSourceColumn;

onMounted(() => {
    mounted = true;
    ctx.cards.registerUpdateListener(updateVisibility);
    window.addEventListener('resize', resizeWrapper);
    window.addEventListener('blur', onBlurHandler);
    window.addEventListener('focus', onFocusHandler);
    setDashboardScreenClass();
    if (ctx.route.value.name === 'main' && ctx.route.value.anchor) {
        ctx.cards.anchorScroll(ctx.route.value.anchor);
    }
    const device = ctx.deviceSelector.getLocalDevice() || ctx.deviceSelector.getSelectedDevice();
    if (device && device.showBookmarkDialog) {
        const detector = detectDevice();
        ctx.dialog.welcome(detector.os, detector.browser).then((neverAgain) => {
            if (neverAgain && device) {
                device.showBookmarkDialog = false;
                device.showWelcomePage = false;
                void ctx.deviceService.updateShowWelcomeFlags({
                    showBookmarkDialog: false,
                    showWelcomePage: false
                }).catch(() => undefined);
            }
            void finishInit();
        }, () => {
            void finishInit();
        });
    } else {
        void finishInit();
    }
    // Ensure anchor scrolling works when the route anchor changes while mounted.
    watch(() => ctx.route.value.name === 'main' ? ctx.route.value.anchor : undefined, (anchor) => {
        if (anchor) {
            ctx.cards.anchorScroll(anchor);
            void nextTick(() => {
                setTimeout(() => ctx.cards.scrollToCard(anchor), 300);
            });
        }
    }, { immediate: false });
});

onBeforeUnmount(() => {
    mounted = false;
    ctx.cards.unregisterUpdateListener();
    window.removeEventListener('resize', resizeWrapper);
    window.removeEventListener('blur', onBlurHandler);
    window.removeEventListener('focus', onFocusHandler);
    if (resizeTimer !== undefined) {
        clearTimeout(resizeTimer);
    }
    if (idleTimeout !== undefined) {
        clearTimeout(idleTimeout);
    }
    stopVisibleInterval();
    ctx.dataService.off();
});

void mounted;
void cardClass;
</script>

<template>
    <div class="dashboard-main-wrapper">
        <div v-if="!initFinished" class="dashboard-spinner" role="status" aria-live="polite">
            <span class="eb-spinner" aria-hidden="true"></span>
            <span class="sr-only">{{ t('APP.LOADING') }}</span>
        </div>
        <div
            v-else
            class="dashboard-main-screen"
            :class="classScreen"
        >
            <div
                v-for="(column, columnIndex) in columns"
                :key="columnIndex"
                class="cards-container"
                :id="String(columnIndex)"
                @dragover.prevent
                @drop="dropOnColumn(columnIndex, $event)"
            >
                <div
                    v-for="card in column"
                    :key="card.id"
                    v-show="card.visible && card.displayGlobally && card.showInMenuButDisable !== true"
                    :id="card.name"
                    class="dashboard-card-wrapper"
                    draggable="true"
                    @dragstart="onDragStart(card, columnIndex, $event)"
                    @dragend="dragEnd"
                    @dragover.prevent
                    @drop="dropOnCard(columnIndex, card, $event)"
                >
                    <CardView :card="card" />
                </div>
            </div>
        </div>
    </div>
</template>
