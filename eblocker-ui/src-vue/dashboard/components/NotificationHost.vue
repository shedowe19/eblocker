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
import { dashboardContextKey } from '../context';
import RichText from './RichText.vue';

const ctx = inject(dashboardContextKey)!;
const i18n = ctx.i18n;
</script>

<template>
    <div v-if="ctx.notifications.items.length > 0" class="dashboard-notification-region" aria-live="polite">
        <div
            v-for="item in ctx.notifications.items"
            :key="item.id"
            class="eblocker-notification DASHBOARD-NOTIFICATION"
            :class="'notification-' + item.kind"
            :role="item.kind === 'error' ? 'alert' : 'status'"
        >
            <RichText class="notification-text" :title="item.title" :text="i18n.t(item.messageKey, item.params)" />
            <button
                type="button"
                class="notification-close"
                :aria-label="i18n.t('SHARED.BUTTON.CLOSE')"
                @click="ctx.notifications.remove(item.id)"
            >
                <img src="/img/icons/ic_close_black_24px.svg" alt="" aria-hidden="true">
            </button>
        </div>
    </div>
</template>
