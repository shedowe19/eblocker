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
import { computed, inject, onMounted, reactive } from 'vue';
import { controlbarContextKey } from '../../context';
import type { ControlbarMessage } from '../../types';
import { formatDate } from '../../../shared/utils/dates';
import { sortMessagesForDisplay } from '../../utils/messages';
import DialogFrame from './DialogFrame.vue';

const ctx = inject(controlbarContextKey)!;
const t = ctx.i18n.t;

const showCloseOption = reactive<Record<number, boolean>>({});

const hasAlert = computed(() => ctx.messages.hasAlertMessage());
const sortedMessages = computed(() => sortMessagesForDisplay(
    ctx.messages.messages.value,
    hasAlert.value
));

const titleText = computed(() =>
    t('CONTROLBAR.DIALOGS.MESSAGE.CENTER.TITLE') + ': ' + sortedMessages.value.length);

function messageTitle(message: ControlbarMessage): string {
    return message.title
        ? message.title
        : t('SHARED.MESSAGES.' + String(message.titleKey), message.context);
}

function messageContent(message: ControlbarMessage): string {
    return message.content
        ? message.content
        : t('SHARED.MESSAGES.' + String(message.contentKey), message.context);
}

function actionUrl(message: ControlbarMessage): string {
    return t('SHARED.MESSAGES.' + String(message.actionButtonUrlKey), message.context);
}

function actionLabel(message: ControlbarMessage): string {
    return t('SHARED.MESSAGES.' + String(message.actionButtonLabelKey));
}

function displayDate(message: ControlbarMessage): string {
    return formatDate(
        message.date,
        t('CONTROLBAR.DIALOGS.MESSAGE.CENTER.DATE_FORMAT'),
        ctx.i18n.locale.value
    );
}

function setCloseOption(message: ControlbarMessage, visible: boolean): void {
    showCloseOption[message.id] = visible;
}

function close(): void {
    ctx.dialog.reject();
}

function updateDoNotShowAgain(message: ControlbarMessage, event: Event): void {
    const checked = (event.target as HTMLInputElement).checked;
    message.doNotShowAgain = checked;
    void ctx.messages.updateDoNotShowAgain(message.id, checked).catch(() => undefined);
}

function clickedHideButton(message: ControlbarMessage): void {
    void ctx.messages.hideMessage(message.id).catch(() => undefined);
}

function clickedActionButton(message: ControlbarMessage): void {
    void ctx.messages.executeAction(message.id).catch(() => undefined);
}

function onDismiss(): void {
    close();
}

onMounted(() => {
    void ctx.messages.getMessages().catch(() => undefined);
});
</script>

<template>
    <DialogFrame
        :dialog-label="t('CONTROLBAR.DIALOGS.MESSAGE.CENTER.TITLE')"
        dialog-class="message-dialog"
        @dismiss="onDismiss"
    >
        <div class="controlbar-dialog-content message-dialog-content">
            <div class="messages-custom-toolbar">
                <h2 class="messages-toolbar-title">{{ titleText }}</h2>
                <button
                    type="button"
                    class="message-toolbar-close no-frame"
                    :dialog-label="t('CONTROLBAR.DIALOGS.MESSAGE.CENTER.TOOLTIP_CLOSE')"
                    @click="close"
                >
                    <img src="/img/icons/ic_close_black_24px.svg" alt="" aria-hidden="true">
                </button>
            </div>

            <div v-if="sortedMessages.length > 0" class="message-list">
                <div
                    v-for="(message, index) in sortedMessages"
                    :key="message.id"
                    class="message-row"
                    @mouseenter="setCloseOption(message, true)"
                    @mouseleave="setCloseOption(message, false)"
                    @focusin="setCloseOption(message, true)"
                    @focusout="setCloseOption(message, false)"
                >
                    <div class="message-meta">
                        <span class="message-date">{{ displayDate(message) }}</span>
                        <span class="message-close-wrapper">
                            <button
                                v-if="message.messageSeverity !== 'ALERT' && showCloseOption[message.id]"
                                type="button"
                                class="message-close-button no-frame"
                                :dialog-label="t('CONTROLBAR.DIALOGS.MESSAGE.CENTER.TOOLTIP_CLOSE')"
                                :title="t('CONTROLBAR.DIALOGS.MESSAGE.CENTER.TOOLTIP_CLOSE')"
                                @click="clickedHideButton(message)"
                            >
                                <img src="/img/icons/ic_close_black_24px.svg" alt="" aria-hidden="true">
                            </button>
                        </span>
                    </div>

                    <div class="message-title">
                        <img
                            v-if="message.messageSeverity === 'ALERT'"
                            class="icon-messages-alert"
                            src="/img/icons/ic_error.svg"
                            alt=""
                            aria-hidden="true"
                        >
                        <span>{{ messageTitle(message) }}</span>
                    </div>

                    <div class="message-content">
                        {{ messageContent(message) }}
                    </div>

                    <div class="message-actions">
                        <div class="message-action-cell">
                            <a
                                v-if="message.actionButtonUrlKey !== undefined"
                                :href="actionUrl(message)"
                                target="_blank"
                                rel="noopener noreferrer"
                            >
                                <button
                                    type="button"
                                    class="eb-button eb-button-secondary"
                                    @click="clickedActionButton(message)"
                                >{{ actionLabel(message) }}</button>
                            </a>
                            <button
                                v-else
                                type="button"
                                class="eb-button eb-button-secondary"
                                @click="clickedActionButton(message)"
                            >{{ actionLabel(message) }}</button>
                        </div>

                        <div v-if="message.showDoNotShowAgain" class="message-do-not-show-cell">
                            <label class="controlbar-checkbox-label message-do-not-show">
                                <input
                                    type="checkbox"
                                    :checked="Boolean(message.doNotShowAgain)"
                                    @change="updateDoNotShowAgain(message, $event)"
                                >
                                <span>{{ t('CONTROLBAR.DIALOGS.MESSAGE.CENTER.DO_NOT_SHOW_AGAIN') }}</span>
                            </label>
                        </div>
                    </div>

                    <div
                        v-if="index < sortedMessages.length - 1"
                        class="controlbar-divider message-divider"
                    ></div>
                </div>
            </div>

            <div v-else class="message-empty">
                <div class="message-empty-title">
                    {{ t('CONTROLBAR.DIALOGS.MESSAGE.CENTER.MESSAGE_NO_NEW') }}
                </div>
            </div>
        </div>
    </DialogFrame>
</template>
