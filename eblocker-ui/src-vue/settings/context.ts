/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
import type { Component, InjectionKey, Ref } from 'vue';
import type { I18n } from '../shared/i18n';
import type { NotificationStore } from '../shared/notifications/NotificationStore';
import type { SystemService } from '../shared/services/system';
import type { Logger } from './logger';
import type { DialogController, DialogService } from './dialog';
import type { NavigationController } from './router';
import type { AdminApiClient } from './services/AdminApi';
import type { AdminSecurityService } from './services/SecurityService';
import type { PasswordService } from './services/PasswordService';
import type { SettingsService } from './services/SettingsService';
import type { ConsoleService } from './services/ConsoleService';
import type { SplashService } from './services/SplashService';
import type { FileDownloadService } from './services/FileDownloadService';
import type {
    CustomerInfoService,
    RegistrationService,
    SetupService,
    TosService,
    UpsellService
} from './services/registration';
import type { UpdateService } from './services/update';
import type { DeveloperService } from './services/developer';
import type { StatisticsService } from './services/statistics';
import type { DiagnosticToolsService } from './services/diagnosticTools';
import type {
    ConfigBackupService,
    DiagnosticsService,
    EventService,
    FactoryResetService,
    FeatureToggleService,
    RestoreFromBackupService,
    TasksService,
    TimezoneService
} from './services/system';
import type { CloakingService, DeviceRecorderService, DeviceService, PauseService } from './services/devices';
import type { FilterService, UserProfileService, UserService } from './services/parentalControl';
import type {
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
import type {
    SslService,
    SslSuggestionsService,
    TrustedAppsService,
    TrustedDomainsService
} from './services/ssl';
import type { HttpsShieldService } from './services/httpsShield';
import type { DnsService, NetworkService } from './services/network';
import type { LocalDnsZonesService } from './services/localDnsZones';
import type { CentralDomainRulesService } from './services/centralDomainRules';
import type { SslExceptionsService } from './services/sslExceptions';
import type {
    DoctorService,
    TorService,
    UpnpService,
    VpnHomeService,
    VpnService
} from './services/anonymization';

export interface SettingsContext {
    api: AdminApiClient;
    security: AdminSecurityService;
    i18n: I18n;
    logger: Logger;
    notifications: NotificationStore;
    dialog: DialogController;
    dialogService: DialogService;
    router: NavigationController;
    settings: SettingsService;
    console: ConsoleService;
    splash: SplashService;
    system: SystemService;
    fileDownload: FileDownloadService;
    password: PasswordService;
    registration: RegistrationService;
    setup: SetupService;
    tos: TosService;
    customerInfo: CustomerInfoService;
    upsell: UpsellService;
    update: UpdateService;
    events: EventService;
    tasks: TasksService;
    diagnostics: DiagnosticsService;
    factoryReset: FactoryResetService;
    configBackup: ConfigBackupService;
    restoreFromBackup: RestoreFromBackupService;
    featureToggle: FeatureToggleService;
    timezone: TimezoneService;
    device: DeviceService;
    deviceRecorder: DeviceRecorderService;
    cloaking: CloakingService;
    pause: PauseService;
    users: UserService;
    profiles: UserProfileService;
    filterService: FilterService;
    blockers: BlockerService;
    captivePortal: CaptivePortalService;
    compression: CompressionService;
    doNotTrack: DoNotTrackService;
    referrer: ReferrerService;
    webRtc: WebRtcService;
    analysisTool: AnalysisToolService;
    manualRecording: ManualRecordingService;
    dnsStatistics: DnsStatisticsService;
    ssl: SslService;
    sslSuggestions: SslSuggestionsService;
    sslExceptions: SslExceptionsService;
    trustedApps: TrustedAppsService;
    trustedDomains: TrustedDomainsService;
    httpsShield: HttpsShieldService;
    dns: DnsService;
    localDnsZones: LocalDnsZonesService;
    centralDomainRules: CentralDomainRulesService;
    network: NetworkService;
    tor: TorService;
    vpn: VpnService;
    vpnHome: VpnHomeService;
    upnp: UpnpService;
    doctor: DoctorService;
    developer: DeveloperService;
    statistics?: StatisticsService;
    diagnosticTools?: DiagnosticToolsService;
    pageComponents: Record<string, Component>;
    navOpen: Ref<boolean>;
    activeViewState: Ref<string | undefined>;
    idleDialogVisible: Ref<boolean>;
    idleCountdown: Ref<number>;
    dismissIdleDialog(): void;
    startIdle(): void;
    stopIdle(): void;
    openHelp(options?: { topic?: string }): void;
    goToState(name: string, params?: Record<string, unknown> | unknown): void;
}

export const settingsContextKey: InjectionKey<SettingsContext> = Symbol('settingsContext');
