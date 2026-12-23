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
import { computed, onBeforeUnmount, onMounted, provide, ref, watch } from 'vue';
import { createApiAndSession } from '../shared/api/session';
import { controlbarMessages, createI18n } from '../shared/i18n';
import { IdleWatcher } from '../shared/idle/IdleWatcher';
import { NotificationStore } from '../shared/notifications/NotificationStore';
import { parseControlbarHash } from '../shared/routing/hash';
import { useHashRoute } from '../shared/routing/useHashRoute';
import { APP_CONTEXT } from './constants';
import { controlbarContextKey, type ControlbarContext } from './context';
import { ControlbarDialogController } from './dialog';
import { createLogger } from './logger';
import type { ControlbarDevice, ControlbarEntryDescriptor, ControlbarSettings } from './types';
import { buildEntries } from './utils/mainEntries';
import { AccessContingentService } from './services/AccessContingentService';
import { AccessUsageService } from './services/AccessUsageService';
import { ConsoleService } from './services/ConsoleService';
import { ControlbarService } from './services/ControlbarService';
import { DeviceService } from './services/DeviceService';
import { DnsStatisticsService } from './services/DnsStatisticsService';
import { FilterService } from './services/FilterService';
import { MessageService } from './services/MessageService';
import { PageContextService } from './services/PageContextService';
import { RegistrationService } from './services/RegistrationService';
import { SettingsService } from './services/SettingsService';
import { SslService } from './services/SslService';
import { TimeService } from './services/TimeService';
import { TorService } from './services/TorService';
import { UserAgentService } from './services/UserAgentService';
import { UserService } from './services/UserService';
import { VpnService } from './services/VpnService';
import { WhitelistService } from './services/WhitelistService';
import ControlbarToolbar from './components/ControlbarToolbar.vue';
import PickerSaveView from './components/PickerSaveView.vue';
import DialogHost from './components/dialogs/DialogHost.vue';
import NotificationHost from './components/NotificationHost.vue';

const props = withDefaults(defineProps<{ reloadWindow?: () => void }>(), {
    reloadWindow: undefined
});

const { api, session } = createApiAndSession();
const i18n = createI18n(controlbarMessages, 'en');
const notifications = new NotificationStore();
const logger = createLogger();
const pageContext = new PageContextService();
const controlbar = new ControlbarService();
const settings = new SettingsService(api, logger);
const device = new DeviceService(api, logger);
const user = new UserService(api, notifications);
const consoleService = new ConsoleService(api, session, logger);
const registration = new RegistrationService(api, logger);
const filter = new FilterService(api, logger, pageContext);
const whitelist = new WhitelistService(api, logger, pageContext);
const dnsStatistics = new DnsStatisticsService(api, logger);
const vpn = new VpnService(api, logger);
const tor = new TorService(api, logger);
const userAgent = new UserAgentService(api, logger);
const time = new TimeService(api, logger);
const accessUsage = new AccessUsageService(api, logger);
const ssl = new SslService(api, logger);
const messages = new MessageService(api, i18n, logger);
const accessContingent = new AccessContingentService();
const dialog = new ControlbarDialogController();

const ctx: ControlbarContext = {
    api,
    session,
    i18n,
    notifications,
    logger,
    pageContext,
    controlbar,
    settings,
    device,
    user,
    console: consoleService,
    registration,
    filter,
    whitelist,
    dnsStatistics,
    vpn,
    tor,
    userAgent,
    time,
    accessUsage,
    ssl,
    messages,
    accessContingent,
    dialog,
    reloadWindow: props.reloadWindow || (() => window.location.reload())
};
provide(controlbarContextKey, ctx);

const idle = new IdleWatcher({
    onIdleStart: () => logger.info('IdleStart'),
    onIdleEnd: () => logger.info('IdleEnd'),
    onTimeout: () => {
        logger.info('IdleTimeout');
        controlbar.closeControlbar();
    },
    onKeepalive: () => {
        logger.info('Keepalive');
        void session.requestToken(APP_CONTEXT).catch(() => undefined);
    }
});

const { route } = useHashRoute(parseControlbarHash);
const isPickerSave = computed(() => route.value.view === 'picker-save');
const loading = ref(true);
const ready = ref(false);
const entries = ref<ControlbarEntryDescriptor[]>([]);
let bootstrapGeneration = 0;
let mounted = false;

function startIdle(): void {
    if (idle.isRunning()) {
        idle.reset();
    } else {
        idle.start();
    }
}

async function bootstrap(): Promise<void> {
    const generation = ++bootstrapGeneration;
    loading.value = true;
    ready.value = false;
    entries.value = [];
    if (route.value.view === 'picker-save') {
        loading.value = false;
        idle.stop();
        return;
    }
    pageContext.setPageContext(route.value.pageContextId);
    user.reset();
    messages.reset();

    try {
        try {
            await session.requestToken(APP_CONTEXT);
        } catch (error) {
            // Login failure is already logged; keep close icons and overlay usable.
            return;
        }
        if (generation !== bootstrapGeneration) {
            return;
        }
        startIdle();

        let locale: ControlbarSettings;
        try {
            locale = await settings.load();
        } catch (error) {
            locale = settings.locale();
        }
        if (generation !== bootstrapGeneration) {
            return;
        }
        i18n.setLanguage(locale.language);

        const [deviceResult, , , messagesResult] = await Promise.allSettled([
            device.getCurrentDevice(),
            consoleService.init(),
            registration.getProductInfo(),
            messages.getMessages(),
            ssl.getSslStatus()
        ]);
        if (generation !== bootstrapGeneration) {
            return;
        }

        let deviceData: ControlbarDevice = {};
        if (deviceResult.status === 'fulfilled') {
            const data = deviceResult.value.data;
            if (data && typeof data === 'object' && !Array.isArray(data)) {
                deviceData = data;
            }
        } else {
            logger.error('Unable to get device: ', deviceResult.reason);
        }

        // allUsers depends on the device and is resolved after it, like in the legacy router.
        try {
            await user.initializeUserService(deviceData);
        } catch (error) {
            // Notification is shown by the UserService.
        }
        if (generation !== bootstrapGeneration) {
            return;
        }

        const messagesCount = messagesResult.status === 'fulfilled'
            ? messages.messages.value.length
            : 0;

        entries.value = buildEntries({
            userProfile: deviceData.effectiveUserProfile,
            operatingUser: user.getOperatingUser(),
            assignedUser: user.getAssignedUser(),
            registrationInfo: registration.getRegistrationInfo(),
            hasProductKey: (key: string) => registration.hasProductKey(key),
            messagesCount
        });
        ready.value = true;
    } finally {
        if (generation === bootstrapGeneration) {
            loading.value = false;
        }
    }
}

function handleBackgroundClick(): void {
    if (controlbar.isDropdownOpen()) {
        // open dropdown should be closed first. Next click will close controlbar.
        controlbar.isDropdownOpen(false);
        return;
    }
    controlbar.closeControlbar();
}

watch(() => [route.value.view, route.value.pageContextId], (newRoute, oldRoute) => {
    if (mounted && (newRoute[0] !== oldRoute[0] || newRoute[1] !== oldRoute[1])) {
        void bootstrap();
    }
});

onMounted(() => {
    mounted = true;
    void bootstrap();
});

onBeforeUnmount(() => {
    mounted = false;
    bootstrapGeneration++;
    idle.stop();
    notifications.clear();
    dialog.cancelAll();
    consoleService.dispose();
});
</script>

<template>
    <PickerSaveView v-if="isPickerSave" />
    <div v-else class="eblocker-controlbar">
        <button
            type="button"
            class="controlbar-eblocker-icon-right unselectable"
            aria-label="Close eBlocker control bar"
            @click="controlbar.closeControlbar('right')"
        >
            <img src="/img/eblocker-icon-50x50.png" alt="Close eBlocker control bar">
        </button>
        <button
            type="button"
            class="controlbar-eblocker-icon-left unselectable"
            aria-label="Close eBlocker control bar"
            @click="controlbar.closeControlbar('left')"
        >
            <img src="/img/eblocker-icon-50x50.png" alt="Close eBlocker control bar">
        </button>

        <div v-if="loading" class="loading-container loading" role="status" aria-live="polite">
            <span class="eb-spinner loading-spinner" aria-hidden="true"></span>
            <span class="sr-only">Loading</span>
        </div>
        <ControlbarToolbar v-else-if="ready" :entries="entries" />

        <div class="overlay" @click="handleBackgroundClick"></div>

        <DialogHost />
        <NotificationHost :store="notifications" />
    </div>
</template>
