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
import { dashboardContextKey } from '../../context';
import type { DashboardMessage } from '../../types';
import { formatDateLocal } from '../../utils/format';
import DashboardCard from '../DashboardCard.vue';

const props = defineProps<{ cardId: string }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const messages = ref<DashboardMessage[]>([]);
const alerts = ref(0);
const info = ref(0);
const isLoading = ref(false);
const showDetails = ref(false);
let updateInterval: ReturnType<typeof setInterval> | undefined;
let scrollTimer: ReturnType<typeof setTimeout> | undefined;

const hasMessages = computed(() => alerts.value > 0 || info.value > 0);
const cardStatus = computed(() => alerts.value > 0 ? 'ERROR' : '');

function refreshCounts(): void {
    alerts.value = ctx.messages.getNumberOfAlerts();
    info.value = ctx.messages.getNumberOfInfo();
}

function getMessages(reload?: boolean): void {
    isLoading.value = true;
    messages.value = [];
    ctx.messages.getMessages(reload).then((response) => {
        refreshCounts();
        const sorted = ctx.messages.sortMessagesByDate((response.data || []).slice());
        const bySeverity = ctx.messages.sortMessagesBySeverity(sorted);
        bySeverity.reverse();
        const language = ctx.settings.locale().language || 'en';
        const format = t('MESSAGE.CARD.FORMAT_DATE');
        messages.value = bySeverity.map((message) => ({
            ...message,
            displayDate: formatDateLocal(message.date, format, language),
            showCloseOption: false
        }));
    }).catch(() => {
        refreshCounts();
    }).finally(() => {
        isLoading.value = false;
    });
}

function startInterval(): void {
    if (updateInterval === undefined) {
        updateInterval = setInterval(() => {
            getMessages(false);
        }, 2000);
    }
}

function stopInterval(): void {
    if (updateInterval !== undefined) {
        clearInterval(updateInterval);
        updateInterval = undefined;
    }
}

function setShowDetails(show: boolean): void {
    showDetails.value = show;
    if (show) {
        stopInterval();
    } else {
        startInterval();
    }
}

function clickedActionButton(message: DashboardMessage): void {
    void ctx.messages.executeAction(message.id).then(() => getMessages(true), () => undefined);
}

function clickedHideButton(message: DashboardMessage): void {
    void ctx.messages.hideMessage(message.id).then(() => getMessages(true), () => undefined);
}

function updateDoNotShowAgain(message: DashboardMessage): void {
    void ctx.messages.updateDoNotShowAgain(message.id, message.doNotShowAgain);
}

function messageTitle(message: DashboardMessage): string {
    if (message.title) {
        return message.title;
    }
    if (message.titleKey) {
        return t('SHARED.MESSAGES.' + message.titleKey, message.context);
    }
    return '';
}

function messageContent(message: DashboardMessage): string {
    if (message.content) {
        return message.content;
    }
    if (message.contentKey) {
        return t('SHARED.MESSAGES.' + message.contentKey, message.context);
    }
    return '';
}

function actionLabel(message: DashboardMessage): string {
    return message.actionButtonLabelKey ? t('SHARED.MESSAGES.' + message.actionButtonLabelKey, message.context) : '';
}

function actionUrl(message: DashboardMessage): string {
    return message.actionButtonUrlKey ? t('SHARED.MESSAGES.' + message.actionButtonUrlKey, message.context) : '';
}

onMounted(() => {
    ctx.dataService.registerComponentAsServiceListener('MESSAGE', 'MessageService');
    getMessages(false);
    startInterval();
    scrollTimer = setTimeout(() => {
        scrollTimer = undefined;
        ctx.cards.scrollToCard('MESSAGE');
    }, 300);
});

onBeforeUnmount(() => {
    stopInterval();
    if (scrollTimer !== undefined) {
        clearTimeout(scrollTimer);
    }
    ctx.dataService.unregisterComponentAsServiceListener('MESSAGE', 'MessageService');
});
</script>

<template>
    <DashboardCard
        icon="/img/icons/ic_messages_black.svg"
        :card-title="t('MESSAGE.CARD.TITLE')"
        tooltip="MESSAGE.CARD.TOOLTIP"
        :card-id="cardId"
        :status="cardStatus"
    >
        <template #content>
            <div class="message-summary">
                <div class="message-summary-labels">
                    <div v-if="alerts > 0" class="message-count-row">
                        <img src="/img/icons/ic_error.svg" class="content-error" alt="" aria-hidden="true">
                        <span>{{ t('MESSAGE.CARD.TEXT.HAS_ALERT', { count: alerts }) }}</span>
                    </div>
                    <div v-if="info > 0" class="message-count-row">
                        <img src="/img/icons/ic_info_black.svg" class="content-info" alt="" aria-hidden="true">
                        <span>{{ t('MESSAGE.CARD.TEXT.HAS_INFO', { count: info }) }}</span>
                    </div>
                    <div v-if="!hasMessages" class="message-count-row">
                        <span>{{ t('MESSAGE.CARD.TEXT.NO_MESSAGES') }}</span>
                    </div>
                </div>
                <button
                    type="button"
                    class="eb-button eb-button-flat"
                    :disabled="isLoading"
                    @click="getMessages(true)"
                >{{ t('MESSAGE.CARD.BUTTON.REFRESH') }}</button>
            </div>
        </template>

        <template #actions>
            <button
                v-if="!(showDetails && hasMessages)"
                type="button"
                class="eb-button eb-button-flat"
                :disabled="!hasMessages"
                @click="setShowDetails(true)"
            >{{ t('MESSAGE.CARD.BUTTON.SHOW_DETAILS') }}</button>
            <button
                v-if="showDetails && hasMessages"
                type="button"
                class="eb-button eb-button-flat"
                @click="setShowDetails(false)"
            >{{ t('MESSAGE.CARD.BUTTON.HIDE_DETAILS') }}</button>
        </template>
    </DashboardCard>

    <div v-if="showDetails && hasMessages" class="dashboard-message-details card-details-panel">
        <div class="dashboard-message-scrollable-list">
            <div
                v-for="(message, index) in messages"
                :key="message.id"
                class="dashboard-message-entry"
                @mouseenter="message.showCloseOption = true"
                @mouseleave="message.showCloseOption = false"
            >
                <div class="message-entry-header">
                    <span>{{ message.displayDate }}</span>
                    <button
                        v-if="message.messageSeverity !== 'ALERT'"
                        type="button"
                        class="message-close-button icon-pointer"
                        :class="{ 'hide-element': !message.showCloseOption }"
                        :title="t('MESSAGE.CARD.MESSAGES_NOTIFY_CLOSE_TOOLTIP')"
                        :aria-label="t('MESSAGE.CARD.MESSAGES_NOTIFY_CLOSE_TOOLTIP')"
                        @click="clickedHideButton(message)"
                    >
                        <img src="/img/icons/ic_close_black_24px.svg" alt="" aria-hidden="true">
                    </button>
                </div>
                <div class="md-title message-entry-title">
                    <img
                        v-if="message.messageSeverity === 'ALERT'"
                        src="/img/icons/ic_error.svg"
                        class="content-error"
                        alt=""
                        aria-hidden="true"
                    >
                    <span>{{ messageTitle(message) }}</span>
                </div>
                <p class="message-entry-content">{{ messageContent(message) }}</p>
                <div class="message-entry-actions">
                    <template v-if="message.actionButtonUrlKey !== undefined">
                        <a
                            :href="actionUrl(message)"
                            target="_blank"
                            rel="noopener noreferrer"
                            class="eb-button eb-button-secondary"
                            @click="clickedActionButton(message)"
                        >{{ actionLabel(message) }}</a>
                    </template>
                    <button
                        v-else-if="message.actionButtonLabelKey"
                        type="button"
                        class="eb-button eb-button-flat"
                        @click="clickedActionButton(message)"
                    >{{ actionLabel(message) }}</button>
                    <label v-if="message.showDoNotShowAgain" class="dashboard-checkbox-label message-donotshow">
                        <input
                            v-model="message.doNotShowAgain"
                            type="checkbox"
                            @change="updateDoNotShowAgain(message)"
                        >
                        <span>{{ t('MESSAGE.CARD.BUTTON.DO_NOT_SHOW_AGAIN') }}</span>
                    </label>
                </div>
                <hr v-if="index < messages.length - 1">
            </div>
        </div>
    </div>
</template>
