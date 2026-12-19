<!--
  Copyright 2026 eBlocker Open Source GmbH

  Licensed under the EUPL, Version 1.2 or - as soon they will be
  approved by the European Commission - subsequent versions of the EUPL
  (the "License"); You may not use this work except in compliance with
  the License. You may obtain a copy of the License at:

    https://joinup.ec.europa.eu/page/eupl-text-11-12

  Unless required by applicable law or agreed to in writing, software
  distributed under the License is distributed on an "AS IS" basis,
  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
  implied. See the License for the specific language governing
  permissions and limitations under the License.
-->
<script setup lang="ts">
import { onBeforeUnmount, onMounted, provide, ref, watch } from 'vue';
import { createApiAndSession } from '../shared/api/session';
import { createI18n, adviceMessages } from '../shared/i18n';
import { IdleWatcher } from '../shared/idle/IdleWatcher';
import { NotificationStore } from '../shared/notifications/NotificationStore';
import { parseAdviceHash } from '../shared/routing/hash';
import { useHashRoute } from '../shared/routing/useHashRoute';
import type { AdviceDevice, Settings } from '../shared/types';
import { adviceContextKey } from './context';
import { ConsoleService } from './services/ConsoleService';
import { DeviceService } from './services/DeviceService';
import { RegistrationService } from './services/RegistrationService';
import NotificationHost from './components/NotificationHost.vue';
import ReminderView from './components/ReminderView.vue';
import WelcomeView from './components/WelcomeView.vue';

const { api, session } = createApiAndSession();
const i18n = createI18n(adviceMessages, 'en');
const notifications = new NotificationStore();
const consoleService = new ConsoleService(api);
const registrationService = new RegistrationService(api);
const deviceService = new DeviceService(api);

provide(adviceContextKey, {
    api,
    session,
    i18n,
    notifications,
    consoleService,
    registrationService,
    deviceService
});

const { route } = useHashRoute(parseAdviceHash);
const ready = ref(false);
const device = ref<AdviceDevice>({});
let routeGeneration = 0;

const idle = new IdleWatcher({
    onIdleStart: () => console.info('IdleStart'),
    onIdleEnd: () => console.info('IdleEnd'),
    onTimeout: () => console.info('IdleTimeout'),
    onKeepalive: () => {
        console.info('Keepalive');
        void session.requestToken('ADVICE').catch(() => undefined);
    }
});

async function resolveRoute(): Promise<void> {
    const generation = ++routeGeneration;
    ready.value = false;
    let tokenAcquired = false;
    try {
        try {
            await session.requestToken('ADVICE');
            tokenAcquired = true;
        } catch (error) {
            // Login failure is already logged; keep rendering with fallbacks.
        }
        if (generation !== routeGeneration) {
            return;
        }

        try {
            const response = await api.get<Settings>('/api/settings');
            const settings = response.data;
            if (settings && settings.language) {
                i18n.setLanguage(settings.language);
            }
        } catch (error) {
            console.error('Cannot load settings: ', error);
        }
        if (generation !== routeGeneration) {
            return;
        }

        if (tokenAcquired) {
            if (idle.isRunning()) {
                idle.reset();
            } else {
                idle.start();
            }
        }

        const results = await Promise.all([
            consoleService.init(),
            registrationService.getProductInfo().catch(() => undefined),
            deviceService.get().then((response) => response && response.data ? response.data : {})
                .catch(() => ({}))
        ]);
        if (generation !== routeGeneration) {
            return;
        }
        device.value = (results[2] as AdviceDevice) || {};
        ready.value = true;
    } finally {
        if (generation === routeGeneration) {
            ready.value = true;
        }
    }
}

watch(() => route.value, () => {
    void resolveRoute();
});

onMounted(() => {
    void resolveRoute();
});

onBeforeUnmount(() => {
    idle.stop();
    notifications.clear();
});
</script>

<template>
    <div class="eblocker-advice">
        <div class="overlay" aria-hidden="true"></div>
        <div class="advice-view" :class="{ loading: !ready }" :aria-busy="!ready">
            <div v-if="!ready" class="advice-loading" role="status" aria-live="polite">
                <span class="eb-spinner" aria-hidden="true"></span>
                <span class="sr-only">Loading</span>
            </div>
            <template v-else>
                <WelcomeView v-if="route.view === 'welcome'" :device="device" />
                <ReminderView v-else />
            </template>
        </div>
        <NotificationHost :store="notifications" />
    </div>
</template>
