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
import { computed, onBeforeUnmount, onMounted, provide, ref, watch, type Component } from 'vue';
import { consumePauseHandoff, requestPauseHandoffFromOpener } from '../shared/utils/pause-handoff';
import { IDLE_TIMES } from '../shared/constants/idleTimes';
import { dashboardMessages, createI18n } from '../shared/i18n';
import { IdleWatcher } from '../shared/idle/IdleWatcher';
import { NotificationStore } from '../shared/notifications/NotificationStore';
import { useHashRoute } from '../shared/routing/useHashRoute';
import { SystemService } from '../shared/services/system';
import type { ProductInfo } from '../shared/types';
import { dashboardContextKey, type DashboardContext } from './context';
import { DashboardDialogController } from './dialog';
import { createLogger } from './logger';
import {
    isAppRoute as isDashboardAppRoute,
    parseDashboardHash,
    routeTitleKind
} from './router';
import { CardAvailabilityService } from './services/CardAvailabilityService';
import { CardService } from './services/CardService';
import { CloakingService } from './services/CloakingService';
import { ConnectionTestService } from './services/ConnectionTestService';
import { CustomDomainFilterService } from './services/CustomDomainFilterService';
import { DataService } from './services/DataService';
import { DeviceSelectorService } from './services/DeviceSelectorService';
import { DeviceService } from './services/DeviceService';
import { DialogService } from './services/DialogService';
import { DnsService } from './services/DnsService';
import { DomainRecorderService } from './services/DomainRecorderService';
import { EventBus, EVENTS } from './services/EventBus';
import { FilterService } from './services/FilterService';
import { FilterStatisticsService } from './services/FilterStatisticsService';
import { IconService } from './services/IconService';
import { LocalTimestampService } from './services/LocalTimestampService';
import { MessageService } from './services/MessageService';
import { NetworkService } from './services/NetworkService';
import { OnlineTimeService } from './services/OnlineTimeService';
import { PauseService } from './services/PauseService';
import { RedirectService } from './services/RedirectService';
import { RegistrationService } from './services/RegistrationService';
import {
    APP_CONTEXT,
    DashboardApiClient,
    DashboardSecurityService
} from './services/SecurityService';
import { SettingsService } from './services/SettingsService';
import { SslService } from './services/SslService';
import { TorService } from './services/TorService';
import { UserProfileService } from './services/UserProfileService';
import { UserService } from './services/UserService';
import { VpnHomeService } from './services/VpnHomeService';
import { VpnService } from './services/VpnService';
import { WhitelistService } from './services/WhitelistService';
import type { ActionRoute, DashboardDevice, DashboardRoute } from './types';
import { getScreenSize } from './utils/resolution';
import BlockedAdsTrackers from './components/blocker/BlockedAdsTrackers.vue';
import BlockedMalware from './components/blocker/BlockedMalware.vue';
import BlockedSslWhitelisted from './components/blocker/BlockedSslWhitelisted.vue';
import BlockedWhitelisted from './components/blocker/BlockedWhitelisted.vue';
import BlockerSquidError from './components/blocker/BlockerSquidError.vue';
import AccessDenied from './components/blocker/AccessDenied.vue';
import DashboardToolbar from './components/DashboardToolbar.vue';
import DialogHost from './components/DialogHost.vue';
import LogoutView from './components/LogoutView.vue';
import MainDashboard from './components/MainDashboard.vue';
import NotificationHost from './components/NotificationHost.vue';
import BlockOptions from './components/redirect/BlockOptions.vue';
import RedirectOptions from './components/redirect/RedirectOptions.vue';
import HttpsWizard from './components/wizard/HttpsWizard.vue';
import MobileWizard from './components/wizard/MobileWizard.vue';

const { route, navigate } = useHashRoute(parseDashboardHash);
const logger = createLogger();
const i18n = createI18n(dashboardMessages, 'en');
const notifications = new NotificationStore();
const events = new EventBus();

let securityInstance: DashboardSecurityService | undefined;
const api = new DashboardApiClient(() => securityInstance ? securityInstance.getToken() : undefined);
const security = new DashboardSecurityService(api, logger);
securityInstance = security;
api.onTokenInvalid(() => {
    if (route.value.name !== 'logout') {
        navigate('logout');
    }
});

const settings = new SettingsService(api, i18n, logger);
const redirect = new RedirectService(api, logger);
const registration = new RegistrationService(api, logger);
const deviceService = new DeviceService(api, logger);
const userService = new UserService(api);
const deviceSelector = new DeviceSelectorService(
    logger,
    deviceService,
    security,
    events,
    () => route.value,
    (path) => navigate(path)
);
const dialogController = new DashboardDialogController();
const dialog = new DialogService(dialogController);
const pause = new PauseService(api, logger, deviceSelector);
const ssl = new SslService(api, logger);
const tor = new TorService(api, logger);
const vpn = new VpnService(api, logger);
const vpnHome = new VpnHomeService(api, logger);
const cloaking = new CloakingService(api, logger);
const whitelist = new WhitelistService(api, logger);
const messages = new MessageService(api, i18n, logger);
const userProfile = new UserProfileService(api, logger);
const onlineTime = new OnlineTimeService(api, logger);
const localTimestamp = new LocalTimestampService(api, logger);
const dns = new DnsService(api, logger);
const network = new NetworkService(api, logger);
const customDomainFilter = new CustomDomainFilterService(
    api, logger, deviceService, deviceSelector, userService, dialog
);
const domainRecorder = new DomainRecorderService(api, logger);
const filterService = new FilterService(api, logger);
const filterStatistics = new FilterStatisticsService(api, logger);
const icon = new IconService(api, logger);
const connectionTest = new ConnectionTestService();
const availability = new CardAvailabilityService(
    deviceService, ssl, userProfile, pause, vpnHome, deviceSelector
);
const cards = new CardService(api, logger, availability, userService);
const system = new SystemService(api, {
    logger: (...args: unknown[]) => logger.warn(args.map((arg) => String(arg)).join(' '))
});
const dataService = new DataService(logger, {
    UserService: { service: userService, alwaysRunning: true, interval: 10000 },
    UserProfileService: { service: userProfile, alwaysRunning: true, interval: 10000 },
    SslService: { service: ssl, alwaysRunning: true, interval: 10000 },
    CardService: { service: cards, alwaysRunning: true, interval: 10000 },
    DnsService: { service: dns, interval: 10000 },
    DeviceService: { service: deviceService, alwaysRunning: true, interval: 10000 },
    LocalTimestampService: { service: localTimestamp, interval: 10000 },
    PauseService: { service: pause, alwaysRunning: true, interval: 10000 },
    MessageService: { service: messages, interval: 10000 },
    TorService: { service: tor, interval: 2000 },
    VpnService: { service: vpn, interval: 2000 },
    CloakingService: { service: cloaking, interval: 2000 },
    SystemService: { service: system, alwaysRunning: true, interval: 4000 },
    WhitelistService: { service: whitelist, interval: 10000 },
    onlineTime: { service: onlineTime, interval: 32000 }
});

const productInfo = ref<ProductInfo>({ productFeatures: [] });
const ready = ref(false);
const appBootstrapped = ref(false);
const mainInitialized = ref(false);
const deviceUnresolved = ref(false);
const shellScreenSize = ref(getScreenSize(window.innerWidth));
const isRemoteBackground = ref(false);
const isShutDown = ref(false);
let remoteWarningShown = false;
let routeSequence = 0;
let bootstrapSeq = 0;

const appRoute = computed(() => isDashboardAppRoute(route.value));

const idle = new IdleWatcher({
    idleSeconds: IDLE_TIMES.IDLE / 2,
    timeoutSeconds: 0,
    keepAliveSeconds: IDLE_TIMES.KEEP_ALIVE,
    events: IDLE_TIMES.EVENTS,
    onIdleStart: () => {
        logger.debug('IdleStart');
        if (dataService.isRunning()) {
            window.dispatchEvent(new Event('blur'));
        }
    },
    onIdleEnd: () => {
        logger.debug('IdleEnd');
        window.dispatchEvent(new Event('focus'));
    },
    onTimeout: () => {
        logger.debug('IdleTimeout');
    },
    onKeepalive: () => {
        logger.warn('Keepalive');
        void security.renewToken().catch((error) => logger.warn('Could not renew token', error));
    }
});

const ctx: DashboardContext = {
    api,
    security,
    i18n,
    notifications,
    logger,
    events,
    settings,
    redirect,
    registration,
    deviceService,
    userService,
    deviceSelector,
    availability,
    cards,
    dataService,
    pause,
    ssl,
    tor,
    vpn,
    vpnHome,
    cloaking,
    whitelist,
    messages,
    userProfile,
    onlineTime,
    localTimestamp,
    dns,
    network,
    customDomainFilter,
    domainRecorder,
    filterService,
    filterStatistics,
    icon,
    connectionTest,
    dialog,
    dialogController,
    system,
    productInfo,
    route,
    navigate,
    reloadWindow: () => window.location.reload()
};
provide(dashboardContextKey, ctx);

function startIdle(): void {
    if (idle.isRunning()) {
        idle.reset();
    } else {
        idle.start();
    }
}

function stopAppServices(): void {
    dataService.off();
    system.stopTokenWatcher();
}

async function initializeMainCards(seq: number): Promise<void> {
    if (mainInitialized.value) {
        return;
    }
    try {
        await registration.loadProductInfo();
    } catch (e) {
        // Registration failure is logged by the service; fall through with defaults.
    }
    if (seq !== routeSequence) {
        return;
    }
    const info = registration.getRegistrationInfo()?.productInfo ||
        registration.getProductInfo() ||
        { productFeatures: [] };
    productInfo.value = info;
    try {
        await cards.getDashboardData(true, info);
    } catch (error) {
        logger.error('Could not load dashboard cards', error);
    }
    mainInitialized.value = true;
}

async function syncRouteToDevice(current: DashboardRoute): Promise<void> {
    if (current.name !== 'main') {
        return;
    }
    if (current.deviceId) {
        const selected = deviceSelector.getSelectedDevice();
        if (!selected || String(selected.id) !== String(current.deviceId)) {
            await deviceSelector.goToDevice(current.deviceId);
        }
    } else {
        const local = deviceSelector.getLocalDevice();
        const selected = deviceSelector.getSelectedDevice();
        if (local && selected && String(selected.id) !== String(local.id)) {
            deviceSelector.goToLocalDevice();
        }
    }
}

async function bootstrapApp(seq: number): Promise<void> {
    const tokenGeneration = ++bootstrapSeq;
    ready.value = false;
    appBootstrapped.value = false;
    mainInitialized.value = false;
    deviceUnresolved.value = false;
    try {
        await security.requestInitialToken();
    } catch (error) {
        if (seq === routeSequence) {
            ready.value = true;
        }
        return;
    }
    if (seq !== routeSequence || tokenGeneration !== bootstrapSeq) {
        return;
    }
    startIdle();

    const settingsPromise = settings.load().catch((error) => {
        logger.error('Cannot load settings: ', error);
        return settings.locale();
    });
    const redirectPromise = redirect.prepare();
    const registrationPromise = registration.loadProductInfo().catch((error) => {
        logger.error('Could not load registration info', error);
        return undefined;
    });
    const devicePromise = deviceService.getDevice().catch((error) => {
        logger.error('Could not load device', error);
        return undefined;
    });
    const usersPromise = userService.getUsers(true).catch((error) => {
        logger.error('Could not load users', error);
        return undefined;
    });

    const [, , deviceResponse] = await Promise.all([
        redirectPromise,
        registrationPromise,
        devicePromise,
        usersPromise,
        settingsPromise
    ]);
    if (seq !== routeSequence || tokenGeneration !== bootstrapSeq) {
        return;
    }

    const rawDevice = deviceResponse && deviceResponse.data ? deviceResponse.data : undefined;
    const device = (rawDevice || {}) as DashboardDevice;
    const deviceId = device.id;
    const unresolved = !rawDevice || deviceId === undefined || deviceId === null || (deviceId as unknown) === '';
    deviceUnresolved.value = unresolved;
    deviceSelector.initSelectedDevice(device);
    productInfo.value = registration.getProductInfo() || { productFeatures: [] };
    settings.setHeaderTitle(routeTitleKind(route.value));
    system.startTokenWatcher((contextName) => security.requestToken(contextName), APP_CONTEXT);
    void system.loadSystemStatus().catch(() => undefined);

    if (route.value.name === 'main' && !unresolved) {
        await initializeMainCards(seq);
        if (seq !== routeSequence || tokenGeneration !== bootstrapSeq) {
            return;
        }
    }
    appBootstrapped.value = true;
    ready.value = true;
    if (!(route.value.name === 'main' && unresolved)) {
        await syncRouteToDevice(route.value);
    }
}

async function handleAction(actionRoute: ActionRoute): Promise<void> {
    if (actionRoute.action === 'pause') {
        let pauseToken = consumePauseHandoff(window);
        if (typeof pauseToken !== 'string') {
            // Cross-site iframe Controlbars cannot share partitioned localStorage
            // with this top-level popup; ask the opener window via postMessage.
            pauseToken = await requestPauseHandoffFromOpener(window);
        }
        if (route.value.name !== 'action' || route.value.action !== 'pause') {
            return;
        }
        if (typeof pauseToken === 'string') {
            security.setTemporaryToken(pauseToken);
            try {
                await api.post('/api/device/pause', { pausing: 300 });
            } catch (error) {
                logger.error('Server call failed: response ', error);
            } finally {
                security.clearContext();
            }
            navigate('main?anchor=PAUSE');
        } else {
            logger.warn('Pause handoff token missing or expired. Opening dashboard.');
            navigate('main');
        }
    } else if (actionRoute.action === 'scroll') {
        if (actionRoute.urlToken) {
            navigate('main?anchor=' + encodeURIComponent(actionRoute.urlToken));
        } else {
            navigate('main');
        }
    } else if (actionRoute.action === 'wizard') {
        if (actionRoute.urlToken === 'eblockerMobile') {
            navigate('mobileSetup');
        } else {
            logger.warn('Unknown wizard ', actionRoute);
            navigate('main');
        }
    } else if (actionRoute.action === 'app' && actionRoute.urlToken === 'main') {
        logger.debug('Old link detected ', actionRoute);
        navigate('main');
    } else {
        logger.warn('Unknown action ', actionRoute);
        navigate('main');
    }
}

async function handleConsole(): Promise<void> {
    await redirect.prepare();
    redirect.toConsole(true);
}

async function handleAppRoute(current: DashboardRoute, seq: number): Promise<void> {
    if (seq !== routeSequence) {
        return;
    }
    settings.setHeaderTitle(routeTitleKind(current));
    if (current.name === 'main') {
        if (deviceUnresolved.value) {
            return;
        }
        if (!mainInitialized.value) {
            await initializeMainCards(seq);
        }
        if (seq !== routeSequence) {
            return;
        }
        await syncRouteToDevice(current);
    }
}

function leaveAppRoute(): void {
    ready.value = false;
    if (appBootstrapped.value) {
        appBootstrapped.value = false;
        mainInitialized.value = false;
        stopAppServices();
    }
}

async function processRoute(): Promise<void> {
    const seq = ++routeSequence;
    const current = route.value;
    if (current.name === 'action') {
        leaveAppRoute();
        await handleAction(current);
        return;
    }
    if (current.name === 'console') {
        leaveAppRoute();
        await handleConsole();
        return;
    }
    if (current.name === 'logout') {
        leaveAppRoute();
        return;
    }
    if (!isDashboardAppRoute(current)) {
        return;
    }
    if (!appBootstrapped.value) {
        await bootstrapApp(seq);
        return;
    }
    ready.value = true;
    await handleAppRoute(current, seq);
}

const blockerComponent = computed<Component | undefined>(() => {
    const current = route.value;
    if (current.name !== 'blocked') {
        return undefined;
    }
    switch (current.view) {
        case 'access-denied': return AccessDenied;
        case 'blocked-ads-trackers': return BlockedAdsTrackers;
        case 'blocked-malware': return BlockedMalware;
        case 'blocked-whitelisted': return BlockedWhitelisted;
        case 'blocked-ssl-whitelisted': return BlockedSslWhitelisted;
        default: return BlockerSquidError;
    }
});

const routeViewKey = computed(() => {
    const current = route.value;
    if (current.name === 'blocked') {
        return JSON.stringify([current.type, current.view, current.params]);
    }
    if (current.name === 'redirect-options') {
        return [current.name, current.txid, current.originalDomain, current.targetDomain, current.listName || ''].join('|');
    }
    if (current.name === 'block-options') {
        return [current.name, current.txid, current.originalDomain, current.listName || ''].join('|');
    }
    return current.name;
});

const isDashboardPaused = computed(() => !deviceUnresolved.value && !dataService.isRunning() && route.value.name === 'main');
const isServerNotRunning = computed(() => system.serverIsRunning.value === false);
const showDashboardOverlay = computed(() => isDashboardPaused.value || isServerNotRunning.value);
const currentStatus = computed(() => system.currentStatus.value || 'DOWN');
const canShowServerStatusText = computed(() => system.serverIsRunning.value === false);

watch(currentStatus, (status) => {
    if (status === 'SHUTTING_DOWN') {
        isShutDown.value = true;
    }
});

events.on(EVENTS.DEVICE_SELECTED, () => {
    if (deviceSelector.isRemoteDevice()) {
        isRemoteBackground.value = true;
        if (!remoteWarningShown) {
            notifications.info('APP.REMOTE_WARNING.LABEL');
            remoteWarningShown = true;
        }
    } else {
        isRemoteBackground.value = false;
    }
});

function onWindowResize(): void {
    shellScreenSize.value = getScreenSize(window.innerWidth);
}

watch(route, () => {
    void processRoute();
});

onMounted(() => {
    window.addEventListener('resize', onWindowResize);
    void processRoute();
});

onBeforeUnmount(() => {
    window.removeEventListener('resize', onWindowResize);
    idle.stop();
    system.stop();
    system.stopTokenWatcher();
    dataService.off();
    dialogController.cancelAll();
    notifications.clear();
});
</script>

<template>
    <div
        class="dashboard-app-shell"
        :class="[
            'screen-size-' + shellScreenSize,
            { 'dashboard-remote-device': isRemoteBackground }
        ]"
    >
        <template v-if="appRoute">
            <template v-if="ready">
                <DashboardToolbar />
                <div class="dashboard-app-screen">
                    <div v-if="route.name === 'main' && deviceUnresolved" class="dashboard-error-screen" role="alert">
                        <h1 class="dashboard-error-title">{{ i18n.t('APP.ERROR.DEVICE_NOT_FOUND.TITLE') }}</h1>
                        <p class="dashboard-error-text">{{ i18n.t('APP.ERROR.DEVICE_NOT_FOUND.TEXT') }}</p>
                    </div>
                    <MainDashboard v-else-if="route.name === 'main'" />
                    <component
                        v-else-if="route.name === 'blocked' && blockerComponent"
                        :is="blockerComponent"
                        :key="routeViewKey"
                    />
                    <RedirectOptions
                        v-else-if="route.name === 'redirect-options'"
                        :key="routeViewKey"
                    />
                    <BlockOptions
                        v-else-if="route.name === 'block-options'"
                        :key="routeViewKey"
                    />
                    <MobileWizard
                        v-else-if="route.name === 'mobile'"
                        :key="routeViewKey"
                    />
                    <HttpsWizard
                        v-else-if="route.name === 'https'"
                        :key="routeViewKey"
                    />
                </div>
            </template>
            <div v-else class="dashboard-loading-screen" role="status" aria-live="polite">
                <span class="eb-spinner" aria-hidden="true"></span>
                <span class="sr-only">{{ i18n.t('APP.LOADING') }}</span>
            </div>

            <div v-if="ready && showDashboardOverlay" class="dashboard-paused-overlay-visible">
                <div class="dashboard-paused-overlay">
                    <div v-if="isDashboardPaused && !isServerNotRunning" class="overlay-message">
                        <span class="overlay-title">{{ i18n.t('APP.PAUSED.LABEL_TOP') }}</span>
                        <img src="/img/icons/ic_play_circle_outline_black.svg" alt="" aria-hidden="true">
                        <span class="overlay-title">{{ i18n.t('APP.PAUSED.LABEL_BOTTOM') }}</span>
                    </div>
                    <div v-if="isServerNotRunning && canShowServerStatusText" class="overlay-message">
                        <span class="overlay-title">{{ i18n.t('APP.SERVER_UNAVAILABLE.LABEL_TOP') }}</span>
                        <span
                            v-if="!isShutDown && currentStatus !== 'UPDATING' && currentStatus !== 'SHUTTING_DOWN'"
                            class="eb-spinner"
                            role="status"
                        ></span>
                        <img
                            v-if="currentStatus === 'UPDATING'"
                            src="/img/icons/baseline-update-24px.svg"
                            alt=""
                            aria-hidden="true"
                        >
                        <img
                            v-if="isShutDown || currentStatus === 'SHUTTING_DOWN'"
                            src="/img/icons/baseline-power_settings_new.svg"
                            alt=""
                            aria-hidden="true"
                        >
                        <span v-if="!isShutDown || currentStatus !== 'DOWN'" class="overlay-title">
                            {{ i18n.t('APP.SERVER_UNAVAILABLE.' + currentStatus) }}
                        </span>
                        <span v-else class="overlay-title">
                            {{ i18n.t('APP.SERVER_UNAVAILABLE.DOWN') }}
                        </span>
                    </div>
                </div>
            </div>
        </template>
        <template v-else>
            <LogoutView v-if="route.name === 'logout'" />
            <div v-else class="dashboard-loading-screen" role="status" aria-live="polite">
                <span class="eb-spinner" aria-hidden="true"></span>
                <span class="sr-only">{{ i18n.t('APP.LOADING') }}</span>
            </div>
        </template>

        <DialogHost />
        <NotificationHost />
    </div>
</template>
