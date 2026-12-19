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
import { inject } from 'vue';
import type { NotificationStore } from '../../shared/notifications/NotificationStore';
import { controlbarContextKey } from '../context';

defineProps<{ store: NotificationStore }>();

const ctx = inject(controlbarContextKey)!;
const i18n = ctx.i18n;
</script>

<template>
    <div v-if="store.items.length > 0" class="notification-region" aria-live="polite">
        <div
            v-for="item in store.items"
            :key="item.id"
            class="eblocker-notification CONTROLBAR-NOTIFICATION"
            :class="'notification-' + item.kind"
            :role="item.kind === 'error' ? 'alert' : 'status'"
        >
            <span class="notification-text" :title="item.title">{{ i18n.t(item.messageKey, item.params) }}</span>
            <button
                type="button"
                class="notification-close"
                aria-label="Close"
                @click="store.remove(item.id)"
            >
                <img src="/img/icons/ic_close_black_24px.svg" alt="" aria-hidden="true">
            </button>
        </div>
    </div>
</template>
