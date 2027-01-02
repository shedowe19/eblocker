<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, provide, ref, watch, type Component, type Ref } from 'vue';
import './styles/settings.css';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import type { I18n } from '../shared/i18n';
import { NotificationStore } from '../shared/notifications/NotificationStore';
import { IdleWatcher } from '../shared/idle/IdleWatcher';
import { IDLE_TIMES } from '../shared/constants/idleTimes';
import { SystemService, type SystemStatus } from '../shared/services/system';
import { createLogger } from './logger';
import { settingsContextKey, type SettingsContext } from './context';
import { STATES, getParentChain, getStateByName, isStateUnder, type StateDef } from './states';
import { NavigationController, resolveHash } from './router';
import { DialogController, DialogService } from './dialog';
import { AdminApiClient } from './services/AdminApi';
import { AdminSecurityService } from './services/SecurityService';
import { PasswordService } from './services/PasswordService';
import { SettingsService } from './services/SettingsService';
import { ConsoleService } from './services/ConsoleService';
import { SplashService } from './services/SplashService';
import { FileDownloadService } from './services/FileDownloadService';
import {
    CustomerInfoService,
    RegistrationService,
    SetupService,
    TosService,
    UpsellService
} from './services/registration';
import { UpdateService } from './services/update';
import { DeveloperService } from './services/developer';
import { StatisticsService } from './services/statistics';
import { DiagnosticToolsService } from './services/diagnosticTools';
import {
    ConfigBackupService,
    DiagnosticsService,
    EventService,
    FactoryResetService,
    FeatureToggleService,
    RestoreFromBackupService,
    TasksService,
    TimezoneService
} from './services/system';
import { CloakingService, DeviceRecorderService, DeviceService, PauseService } from './services/devices';
import { FilterService, UserProfileService, UserService } from './services/parentalControl';
import {
    AnalysisToolService,
    BlockerService,
    CaptivePortalService,
    CompressionService,
    DnsStatisticsService,
    DoNotTrackService,
    ManualRecordingService,
    ReferrerService,
    WebRtcService
} from './services/filters';
import {
    SslService,
    SslSuggestionsService,
    TrustedAppsService,
    TrustedDomainsService
} from './services/ssl';
import { SslExceptionsService } from './services/sslExceptions';
import { HttpsShieldService } from './services/httpsShield';
import { DnsService, NetworkService } from './services/network';
import { LocalDnsZonesService } from './services/localDnsZones';
import { CentralDomainRulesService } from './services/centralDomainRules';
import {
    DoctorService,
    TorService,
    UpnpService,
    VpnHomeService,
    VpnService
} from './services/anonymization';
import Toolbar from './components/Toolbar.vue';
import MainView from './components/MainView.vue';
import ViewChain from './components/ViewChain.vue';
import DialogHost from './components/DialogHost.vue';
import HelpOverlay from './components/HelpOverlay.vue';
import NotificationHost from './components/NotificationHost.vue';
import { helpContextLabelKey, resolveHelpTopic } from './helpContext';
import { getHelpTopic } from './helpTopics';
import TabContainer from './components/TabContainer.vue';
import AuthView from './components/pages/AuthView.vue';
import LoginView from './components/pages/LoginView.vue';
import LogoutView from './components/pages/LogoutView.vue';
import ResetPasswordView from './components/pages/ResetPasswordView.vue';
import ExpiredView from './components/pages/ExpiredView.vue';
import SplashView from './components/pages/SplashView.vue';
import ActivationView from './components/pages/ActivationView.vue';
import ActivationFinishView from './components/pages/ActivationFinishView.vue';
import NotLicensedView from './components/pages/NotLicensedView.vue';
import RestoreFromBackupView from './components/pages/RestoreFromBackupView.vue';
import SystemPendingView from './components/pages/SystemPendingView.vue';
import StandByView from './components/pages/StandByView.vue';
import BootingView from './components/pages/BootingView.vue';
import UpdatingView from './components/pages/UpdatingView.vue';
import ShutdownView from './components/pages/ShutdownView.vue';
import FactoryResetScreenView from './components/pages/FactoryResetScreenView.vue';
import PrintView from './components/pages/PrintView.vue';
import LicensePage from './components/pages/LicensePage.vue';
import UpdatePage from './components/pages/UpdatePage.vue';
import AboutPage from './components/pages/AboutPage.vue';
import LegalPage from './components/pages/LegalPage.vue';
import AdminPasswordPage from './components/pages/AdminPasswordPage.vue';
import DiagnosticsPage from './components/pages/DiagnosticsPage.vue';
import EventsPage from './components/pages/EventsPage.vue';
import BackupPage from './components/pages/BackupPage.vue';
import ResetPage from './components/pages/ResetPage.vue';
import StatusPage from './components/pages/StatusPage.vue';
import TasksPage from './components/pages/TasksPage.vue';
import TimeLanguagePage from './components/pages/TimeLanguagePage.vue';
import DevicesListPage from './components/pages/DevicesListPage.vue';
import DevicesDiscoveryPage from './components/pages/DevicesDiscoveryPage.vue';
import DevicesDetailsPage from './components/pages/DevicesDetailsPage.vue';
import UsersPage from './components/pages/UsersPage.vue';
import UserDetailsPage from './components/pages/UserDetailsPage.vue';
import FilterListsPage from './components/pages/FilterListsPage.vue';
import FilterListDetailsPage from './components/pages/FilterListDetailsPage.vue';
import FilterOverviewPage from './components/pages/FilterOverviewPage.vue';
import FilterDetailsPage from './components/pages/FilterDetailsPage.vue';
import AdvancedSettingsPage from './components/pages/AdvancedSettingsPage.vue';
import FilterAnalysisPage from './components/pages/FilterAnalysisPage.vue';
import AnalysisDetailsPage from './components/pages/AnalysisDetailsPage.vue';
import SslStatusPage from './components/pages/SslStatusPage.vue';
import SslCertificatePage from './components/pages/SslCertificatePage.vue';
import SslFailsPage from './components/pages/SslFailsPage.vue';
import SslExceptionsPage from './components/pages/SslExceptionsPage.vue';
import TrustedAppsPage from './components/pages/TrustedAppsPage.vue';
import TrustedAppsDetailsPage from './components/pages/TrustedAppsDetailsPage.vue';
import TrustedDomainsPage from './components/pages/TrustedDomainsPage.vue';
import ManualRecordingPage from './components/pages/ManualRecordingPage.vue';
import HttpsShieldPage from './components/pages/HttpsShieldPage.vue';
import DnsStatusPage from './components/pages/DnsStatusPage.vue';
import DnsServerPage from './components/pages/DnsServerPage.vue';
import DnsLocalPage from './components/pages/DnsLocalPage.vue';
import DnsLocalZonesPage from './components/pages/DnsLocalZonesPage.vue';
import TorPage from './components/pages/TorPage.vue';
import VpnConnectPage from './components/pages/VpnConnectPage.vue';
import VpnConnectDetailsPage from './components/pages/VpnConnectDetailsPage.vue';
import NetworkSettingsPage from './components/pages/NetworkSettingsPage.vue';
import NetworkWizardPage from './components/pages/NetworkWizardPage.vue';
import MobileStatusPage from './components/pages/MobileStatusPage.vue';
import MobileWizardPage from './components/pages/MobileWizardPage.vue';
import DoctorPage from './components/pages/DoctorPage.vue';
import DeveloperPage from './components/pages/DeveloperPage.vue';
import DeveloperConsole from './components/developer/DeveloperConsole.vue';
import OpenSourceLicensesView from './components/pages/OpenSourceLicensesView.vue';
import LibsView from './components/pages/LibsView.vue';

const logger = createLogger();
const i18n: I18n = createI18n(settingsMessages, 'en');
const notifications = new NotificationStore();
let security: AdminSecurityService | undefined;
const api = new AdminApiClient(() => security?.getToken());
security = new AdminSecurityService(api, logger);
const activeSecurity: AdminSecurityService = security;
const settings = new SettingsService(api, i18n, logger);
const consoleService = new ConsoleService(api, logger);
const dialogController = new DialogController();
const dialogService = new DialogService(dialogController);
const registration = new RegistrationService(api, notifications, logger);
const router = new NavigationController({
    security: activeSecurity,
    registration,
    console: consoleService
});
const splash = new SplashService(api, logger);
const system = new SystemService(api, {
    logger: (...args: unknown[]) => logger.warn(...args),
    path: '/api/adminconsole/systemstatus'
});
const fileDownload = new FileDownloadService(api, logger);
const password = new PasswordService(api, notifications, logger);
const setup = new SetupService(api);
const tos = new TosService(api);
const customerInfo = new CustomerInfoService(api);
const upsell = new UpsellService(api);
const update = new UpdateService(api, i18n);
const events = new EventService(api, logger);
const tasks = new TasksService(api, logger);
const diagnostics = new DiagnosticsService(api, logger, fileDownload);
const factoryReset = new FactoryResetService(api, notifications, logger);
const configBackup = new ConfigBackupService(api, logger);
const restoreFromBackup = new RestoreFromBackupService(api, logger);
const featureToggle = new FeatureToggleService(api, logger);
const timezone = new TimezoneService(api, logger);
const device = new DeviceService(api, i18n, logger);
const deviceRecorder = new DeviceRecorderService(api, logger);
const cloaking = new CloakingService(api, logger);
const pause = new PauseService(api, logger);
const profiles = new UserProfileService(api, i18n, registration, logger);
const users = new UserService(api, i18n, notifications, profiles, logger);
const filterService = new FilterService(api, i18n, notifications, logger);
const blockers = new BlockerService(api, logger);
const captivePortal = new CaptivePortalService(api, logger);
const compression = new CompressionService(api, logger);
const doNotTrack = new DoNotTrackService(api, logger);
const referrer = new ReferrerService(api, logger);
const webRtc = new WebRtcService(api, logger);
const analysisTool = new AnalysisToolService(api, notifications, logger);
const manualRecording = new ManualRecordingService(api, notifications, logger);
const dnsStatistics = new DnsStatisticsService(api, logger);
const ssl = new SslService(api, i18n, notifications, logger);
const trustedApps = new TrustedAppsService(api, i18n, logger);
const trustedDomains = new TrustedDomainsService(api);
const httpsShield = new HttpsShieldService(api, logger);
const sslSuggestions = new SslSuggestionsService(trustedApps, device, ssl);
const sslExceptions = new SslExceptionsService(api);
const dns = new DnsService(api, i18n, logger);
const localDnsZones = new LocalDnsZonesService(api);
const centralDomainRules = new CentralDomainRulesService(api);
const network = new NetworkService(api, i18n);
const tor = new TorService(api, logger);
const vpn = new VpnService(api, logger);
const vpnHome = new VpnHomeService(api, notifications, logger, fileDownload);
const upnp = new UpnpService(api, logger);
const doctor = new DoctorService(api, logger);
const developer = new DeveloperService(api, logger);
const statistics = new StatisticsService(api, logger);
const diagnosticTools = new DiagnosticToolsService(api, logger);

watch(() => developer.state.active, (active) => {
    router.setDynamicFlags({ developerModeActive: active === true });
});

const pageComponents: Record<string, Component> = {
    home: TabContainer,
    systemTabs: TabContainer,
    parentalControlTabs: TabContainer,
    devicesTabs: TabContainer,
    sslTabs: TabContainer,
    ipAnonTabs: TabContainer,
    dnsTabs: TabContainer,
    filterTabs: TabContainer,
    networkTabs: TabContainer,
    license: LicensePage,
    update: UpdatePage,
    about: AboutPage,
    legal: LegalPage,
    adminPassword: AdminPasswordPage,
    diagnostics: DiagnosticsPage,
    events: EventsPage,
    backup: BackupPage,
    reset: ResetPage,
    status: StatusPage,
    tasks: TasksPage,
    timeLanguage: TimeLanguagePage,
    users: UsersPage,
    userDetails: UserDetailsPage,
    blacklists: FilterListsPage,
    whitelists: FilterListsPage,
    blacklistDetails: FilterListDetailsPage,
    whitelistDetails: FilterListDetailsPage,
    devicesList: DevicesListPage,
    devicesDiscovery: DevicesDiscoveryPage,
    devicesDetails: DevicesDetailsPage,
    sslStatus: SslStatusPage,
    sslCertificate: SslCertificatePage,
    sslFails: SslFailsPage,
    sslExceptions: SslExceptionsPage,
    trustedApps: TrustedAppsPage,
    trustedAppsDetails: TrustedAppsDetailsPage,
    trustedDomains: TrustedDomainsPage,
    manualRecording: ManualRecordingPage,
    httpsShield: HttpsShieldPage,
    filterOverview: FilterOverviewPage,
    filterDetails: FilterDetailsPage,
    advancedSettings: AdvancedSettingsPage,
    filterAnalysis: FilterAnalysisPage,
    analysisDetails: AnalysisDetailsPage,
    dnsStatus: DnsStatusPage,
    dnsServer: DnsServerPage,
    dnsLocal: DnsLocalPage,
    dnsLocalZones: DnsLocalZonesPage,
    tor: TorPage,
    vpnConnect: VpnConnectPage,
    vpnConnectDetails: VpnConnectDetailsPage,
    networkSettings: NetworkSettingsPage,
    networkWizard: NetworkWizardPage,
    doctor: DoctorPage,
    developer: DeveloperPage,
    developerConsole: DeveloperConsole,
    mobile: MobileStatusPage,
    mobileWizard: MobileWizardPage,
    notLicensed: NotLicensedView,
    systemPending: SystemPendingView,
    standBy: StandByView,
    factoryResetScreen: FactoryResetScreenView,
    booting: BootingView,
    updating: UpdatingView,
    shutdown: ShutdownView,
    print: PrintView,
    activation: ActivationView,
    activationFinish: ActivationFinishView,
    login: LoginView,
    logout: LogoutView,
    resetPassword: ResetPasswordView,
    auth: AuthView,
    splashScreen: SplashView,
    restoreFromBackup: RestoreFromBackupView,
    expired: ExpiredView,
    openSourceLicenses: OpenSourceLicensesView,
    libsJava: LibsView,
    libsCCpp: LibsView,
    libsJavascript: LibsView,
    libsRuby: LibsView,
    libsDebian: LibsView
};

const navOpen = ref(false);
const helpOpen = ref(false);
const helpTopic = ref('overview');
const helpOpenKey = ref(0);
const helpContextState = ref<string | undefined>(undefined);
const helpOpenedHash = ref('');
const helpContextLabel = computed(() => {
    const stateName = helpContextState.value;
    const labelKey = helpContextLabelKey(stateName);
    if (labelKey && i18n.has(labelKey)) {
        return i18n.t(labelKey);
    }
    const topic = getHelpTopic(resolveHelpTopic(stateName) || 'overview');
    return topic ? topic.title[i18n.locale.value] : '';
});
const idleDialogVisible = ref(false);
const idleCountdown = ref(IDLE_TIMES.TIMEOUT);
let idleCountdownTimer: ReturnType<typeof setInterval> | undefined;
let booted = false;

const currentStateName = computed(() => router.current.value.name);
const visibleChain = computed<StateDef[]>(() => {
    const name = router.current.value.name;
    if (!name || name === STATES.PARENT || name === STATES.MAIN) {
        return [];
    }
    return getParentChain(name).filter((state) =>
        state.name !== STATES.PARENT && state.name !== STATES.MAIN && !!state.component);
});
const underMain = computed(() => isStateUnder(currentStateName.value, STATES.MAIN));
const hasShell = computed(() => currentStateName.value !== '');
const currentTitle = computed(() => {
    const state = getStateByName(router.activeStateName.value);
    const key = router.getStateTranslationKey(state);
    return key ? i18n.t(key) : '';
});

function clearIdleCountdown(): void {
    if (idleCountdownTimer !== undefined) {
        clearInterval(idleCountdownTimer);
        idleCountdownTimer = undefined;
    }
}

function hideIdleDialog(): void {
    idleDialogVisible.value = false;
    clearIdleCountdown();
}

function startIdleCountdown(): void {
    clearIdleCountdown();
    idleCountdown.value = IDLE_TIMES.TIMEOUT;
    idleCountdownTimer = setInterval(() => {
        if (idleCountdown.value > 0) {
            idleCountdown.value -= 1;
        }
    }, 1000);
}

const idle = new IdleWatcher({
    idleSeconds: IDLE_TIMES.IDLE,
    timeoutSeconds: IDLE_TIMES.TIMEOUT,
    keepAliveSeconds: IDLE_TIMES.KEEP_ALIVE,
    events: IDLE_TIMES.EVENTS,
    onIdleStart: () => {
        logger.info('No user interaction for a while. Idle started...');
        if (activeSecurity.isPasswordRequired()) {
            idleDialogVisible.value = true;
            startIdleCountdown();
        }
    },
    onIdleEnd: () => {
        logger.info('Idle circle finished.');
        hideIdleDialog();
    },
    onTimeout: () => {
        hideIdleDialog();
        if (activeSecurity.isPasswordRequired()) {
            logger.info('... idle timed out. Logging out...');
            router.goToState(STATES.LOGOUT);
        } else {
            logger.info('... idle timed out. Restarting idle...');
            idle.reset();
        }
    },
    onKeepalive: () => {
        logger.info('Keepalive');
        activeSecurity.renewToken().then((data) => {
            logger.info('Successfully renewed security context.');
            activeSecurity.storeSecurityContext({ ...data, isLoggedIn: true });
        }).catch(() => undefined);
    }
});

function dismissIdleDialog(): void {
    hideIdleDialog();
    idle.reset();
}

function startIdle(): void {
    if (!idle.isRunning()) {
        idle.start();
    }
}

function stopIdle(): void {
    idle.stop();
    hideIdleDialog();
}

function openHelp(options?: { topic?: string }): void {
    const activeState = router.current.value.name || router.activeStateName.value;
    const routeTopic = resolveHelpTopic(activeState) || 'overview';
    const requestedTopic = options && typeof options.topic === 'string' && getHelpTopic(options.topic)
        ? options.topic
        : undefined;
    helpTopic.value = requestedTopic || routeTopic;
    helpContextState.value = activeState;
    helpOpenedHash.value = window.location.hash;
    helpOpen.value = true;
    helpOpenKey.value += 1;
}

function closeHelp(): void {
    helpOpen.value = false;
}

const ctx: SettingsContext = {
    api,
    security: activeSecurity,
    i18n,
    logger,
    notifications,
    dialog: dialogController,
    dialogService,
    router,
    settings,
    console: consoleService,
    splash,
    system,
    fileDownload,
    password,
    registration,
    setup,
    tos,
    customerInfo,
    upsell,
    update,
    events,
    tasks,
    diagnostics,
    factoryReset,
    configBackup,
    restoreFromBackup,
    featureToggle,
    timezone,
    device,
    deviceRecorder,
    cloaking,
    pause,
    users,
    profiles,
    filterService,
    blockers,
    captivePortal,
    compression,
    doNotTrack,
    referrer,
    webRtc,
    analysisTool,
    manualRecording,
    dnsStatistics,
    ssl,
    sslSuggestions,
    sslExceptions,
    trustedApps,
    trustedDomains,
    httpsShield,
    dns,
    localDnsZones,
    centralDomainRules,
    network,
    tor,
    vpn,
    vpnHome,
    upnp,
    doctor,
    developer,
    statistics,
    diagnosticTools,
    pageComponents,
    navOpen,
    activeViewState: router.activeStateName,
    idleDialogVisible,
    idleCountdown,
    dismissIdleDialog,
    startIdle,
    stopIdle,
    openHelp,
    goToState(name: string, params?: Record<string, unknown> | unknown): void {
        router.goToState(name, params);
    }
};

provide(settingsContextKey, ctx);

async function loadMainStateData(): Promise<void> {
    const developerStatusPromise = developer.getStatus().catch((error) => {
        logger.error('Unable to load developer status', error);
    });
    try {
        await registration.loadRegistrationInfo();
    } catch (error) {
        logger.error('Unable to load registration info', error);
    }
    try {
        const config = await tasks.getConfig();
        router.setDynamicFlags({ tasksEnabled: config.enabled === true });
    } catch (error) {
        logger.error('Unable to load tasks config', error);
        router.setDynamicFlags({ tasksEnabled: false });
    }
    try {
        await splash.get();
    } catch (error) {
        logger.error('Unable to load splash setting', error);
    }
    await developerStatusPromise;
    router.setDynamicFlags({ developerModeActive: developer.isActive() });
    /*
     * Load route-guard flags before entering the workflow state so that deep
     * links to conditional tabs (DNS server/local, SSL sub-tabs) are allowed
     * or rejected based on the real backend state, like the legacy route
     * resolves did.
     */
    try {
        const [dnsStatusResponse, sslStatusResponse] = await Promise.all([
            dns.loadDnsStatus(true).catch(() => undefined),
            ssl.getStatus(true).catch(() => undefined)
        ]);
        const dnsEnabled = dnsStatusResponse !== undefined && dnsStatusResponse.data === true;
        let dnsCustom = false;
        if (dnsEnabled) {
            try {
                const dnsConfiguration = await dns.loadDnsConfiguration();
                dnsCustom = dnsConfiguration.selectedDnsMode === 'custom';
            } catch (error) {
                logger.error('Unable to load DNS configuration for route flags', error);
            }
        }
        router.setDynamicFlags({
            dnsEnabled,
            dnsCustom,
            sslEnabled: sslStatusResponse !== undefined ? sslStatusResponse.data === true : router.dynamic.sslEnabled
        });
    } catch (error) {
        logger.error('Unable to load DNS/SSL route flags', error);
    }
}

let authFlowRunning = false;
let authFlowCounter = 0;

async function continueWorkflow(): Promise<void> {
    const nextState = router.getWorkflowState();
    let param = router.getWorkflowParam();
    const validWorkflow = router.isStateValid(nextState);
    const transTo = validWorkflow ? nextState! : STATES.DEFAULT;
    param = validWorkflow ? param : { openNavbar: true };
    logger.info('Continuing workflow with state ' + transTo + '...');
    await loadMainStateData();
    const showSplash = splash.getValue() === true && !splash.hasBeenShown() && registration.isRegistered();
    startIdle();
    if (showSplash) {
        /*
         * Keep the pending workflow and, for a deep link, its hash while the
         * one-time splash screen is shown so it is restored after "OK".
         */
        router.goToState(STATES.SPLASH, undefined, validWorkflow ? { updateHash: false } : {});
        return;
    }
    if (nextState !== undefined && !router.isWorkflowStatePersistent()) {
        router.clearWorkflow();
    } else {
        router.isWorkflowStatePersistent(false);
    }
    const result = router.goToState(transTo, param);
    if (result.cancelled && transTo !== STATES.DEFAULT) {
        router.goToState(STATES.DEFAULT);
    }
}

async function handleAuthEntry(): Promise<void> {
    if (authFlowRunning) {
        return;
    }
    const flow = ++authFlowCounter;
    authFlowRunning = true;
    try {
        if (activeSecurity.isAuthenticated()) {
            logger.info('Successfully authenticated.');
            await continueWorkflow();
            return;
        }
        logger.info('Not authenticated. Loading token from server...');
        try {
            const initSecurityContext = await activeSecurity.requestInitToken();
            if (flow !== authFlowCounter) {
                return;
            }
            activeSecurity.storeSecurityContext(initSecurityContext);
            if (initSecurityContext.passwordRequired && router.getWorkflowState() !== STATES.RESET_PASSWORD) {
                logger.info('Password required. Going to login state...');
                router.goToState(STATES.LOGIN);
            } else {
                logger.info('No Password required.');
                activeSecurity.storeSecurityContext({ ...initSecurityContext, isLoggedIn: true });
                await continueWorkflow();
            }
        } catch (error) {
            logger.error('AuthService failed to request initToken ', error);
        }
    } finally {
        authFlowRunning = false;
    }
}

function onVisibilityChange(): void {
    if (idle.isRunning()) {
        idle.reset();
    }
    hideIdleDialog();
}

function onHashChange(): void {
    if (!booted || router.isApplyingHash()) {
        return;
    }
    router.handleHashChange(window.location.hash);
}

const removeTokenInvalidHandler = api.onTokenInvalid(() => {
    logger.warn('Invalid token. Redirecting to logout state.');
    router.goToState(STATES.LOGOUT);
});
const removeServiceUnavailableHandler = api.onServiceUnavailable(() => {
    logger.warn('Status 503. Redirecting to standby state.');
    router.goToState(STATES.STAND_BY);
});

watch(currentStateName, (name) => {
    if (name === STATES.AUTH) {
        void handleAuthEntry();
    }
});

watch(() => router.current.value, () => {
    if (helpOpen.value && window.location.hash !== helpOpenedHash.value) {
        helpOpen.value = false;
    }
});

onMounted(async () => {
    document.addEventListener('visibilitychange', onVisibilityChange);
    window.addEventListener('hashchange', onHashChange);

    const initial = resolveHash(window.location.hash);
    if (initial.name !== STATES.AUTH && initial.name !== STATES.LOGIN &&
        initial.name !== STATES.LOGOUT && initial.name !== STATES.PARENT) {
        router.setWorkflowState(initial.name, initial.params);
    }

    logger.info('Loading settings...');
    try {
        await settings.load();
    } catch (error) {
        logger.error('Cannot load settings, falling back to default locale.', error);
        const defaultLocale = settings.getDefaultLocale();
        i18n.setLanguage(defaultLocale.language);
        settings.updateDocumentTitle();
    }
    try {
        await consoleService.init();
    } catch (error) {
        logger.error('Unable to initialize console', error);
    }
    let status: SystemStatus;
    try {
        status = await system.loadSystemStatus();
    } catch (error) {
        logger.error('Unable to load system status', error);
        status = { executionState: system.getCurrentStatus() };
    }
    router.bootToShell();
    booted = true;
    logger.info('Overall execution states of eBlocker OS: ' + status.executionState);
    if (status.executionState !== 'OK' && status.executionState !== 'RUNNING') {
        router.goToState(STATES.STAND_BY);
    } else if (router.getWorkflowState() !== undefined) {
        router.goToState(STATES.AUTH, undefined, { updateHash: false });
    } else {
        router.goToState(STATES.AUTH);
    }
});

onBeforeUnmount(() => {
    document.removeEventListener('visibilitychange', onVisibilityChange);
    window.removeEventListener('hashchange', onHashChange);
    stopIdle();
    removeTokenInvalidHandler();
    removeServiceUnavailableHandler();
});
</script>

<template>
    <div class="settings-app-frame">
        <Toolbar v-if="hasShell" />
        <div v-if="!hasShell" class="settings-global-spinner" role="status">
            <span class="eb-spinner" aria-hidden="true"></span>
        </div>
        <template v-else>
            <div v-show="!ctx.console.globalSpinner.value" class="settings-content-app-container">
                <MainView v-if="underMain">
                    <ViewChain :chain="visibleChain" />
                </MainView>
                <ViewChain v-else :chain="visibleChain" />
            </div>
            <div v-if="ctx.console.globalSpinner.value" class="settings-global-spinner" role="status">
                <span class="eb-spinner" aria-hidden="true"></span>
            </div>
        </template>

        <DialogHost />
        <HelpOverlay
            v-if="helpOpen"
            :key="helpOpenKey"
            :i18n="i18n"
            :initial-topic="helpTopic"
            :context-label="helpContextLabel"
            @close="closeHelp"
        />

        <div v-if="idleDialogVisible" class="settings-dialog-backdrop">
            <div class="settings-dialog settings-idle-dialog" role="dialog" aria-modal="true" aria-labelledby="settings-idle-title">
                <header class="settings-dialog-title">
                    <h2 id="settings-idle-title">{{ i18n.t('IDLE.DIALOG.TITLE') }}</h2>
                </header>
                <div class="settings-dialog-content">
                    <p>{{ i18n.t('IDLE.DIALOG.TEXT', { countdown: idleCountdown }) }}</p>
                </div>
                <footer class="settings-dialog-actions">
                    <button type="button" class="eb-button eb-button-primary" @click="dismissIdleDialog">
                        {{ i18n.t('IDLE.DIALOG.BUTTON.RESUME') }}
                    </button>
                </footer>
            </div>
        </div>

        <NotificationHost />
    </div>
</template>
