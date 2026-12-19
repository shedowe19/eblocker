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
import { computed, inject, onMounted } from 'vue';
import { controlbarContextKey } from '../context';
import ControlbarButton from './ControlbarButton.vue';

const ctx = inject(controlbarContextKey)!;
const t = ctx.i18n.t;

const messageCount = computed(() => ctx.messages.messages.value.length);
const numberOfMessages = computed(() => messageCount.value > 0 ? messageCount.value : -1);
const hasAlert = computed(() => ctx.messages.hasAlertMessage());
const badgeNumber = computed(() => messageCount.value > 0 ? messageCount.value : -1);
const tooltipParam = computed(() => messageCount.value < 0 ? 0 : messageCount.value);
const tooltip = computed(() => t('CONTROLBAR.MENU.MESSAGES.TOOLTIP', { param: tooltipParam.value }));

async function loadMessages(): Promise<void> {
    try {
        await ctx.messages.getMessages();
    } catch (error) {
        return;
    }
    if (ctx.messages.hasAlertMessage() && ctx.controlbar.showAlertMessagesNotification()) {
        ctx.notifications.warning('CONTROLBAR.MENU.MESSAGES.NOTIFICATION.HAS_ALERT');
        ctx.controlbar.showAlertMessagesNotification(false);
    }
}

function handleClick(): void {
    ctx.dialog.open({ kind: 'messages' }).catch(() => undefined);
}

onMounted(() => {
    void loadMessages();
});

/* Keep these helpers available for parity with the legacy controller. */
defineExpose({
    getNumberOfMessages: () => numberOfMessages.value,
    hasAlertMessage: () => hasAlert.value
});
</script>

<template>
    <ControlbarButton
        :label="t('CONTROLBAR.MENU.MESSAGES.LABEL')"
        image-url="/img/icons/ic_messages_black.svg"
        :badge-number="badgeNumber"
        :badge-black="!hasAlert"
        :tooltip="tooltip"
        @click="handleClick"
    />
</template>
