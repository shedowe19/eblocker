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
import type { InjectionKey, Ref } from 'vue';
import type { ApiClient } from '../shared/api/http';
import type { I18n } from '../shared/i18n';
import type { NotificationStore } from '../shared/notifications/NotificationStore';
import type { SystemService } from '../shared/services/system';
import type { ProductInfo } from '../shared/types';
import type { DashboardDialogController } from './dialog';
import type { Logger } from './logger';
import type { DashboardRoute } from './types';
import type { CardAvailabilityService } from './services/CardAvailabilityService';
import type { CardService } from './services/CardService';
import type { CloakingService } from './services/CloakingService';
import type { ConnectionTestService } from './services/ConnectionTestService';
import type { CustomDomainFilterService } from './services/CustomDomainFilterService';
import type { DashboardApiClient, DashboardSecurityService } from './services/SecurityService';
import type { DataService } from './services/DataService';
import type { DomainRecorderService } from './services/DomainRecorderService';
import type { DeviceSelectorService } from './services/DeviceSelectorService';
import type { DeviceService } from './services/DeviceService';
import type { DialogService } from './services/DialogService';
import type { DnsService } from './services/DnsService';
import type { EventBus } from './services/EventBus';
import type { FilterService } from './services/FilterService';
import type { FilterStatisticsService } from './services/FilterStatisticsService';
import type { IconService } from './services/IconService';
import type { LocalTimestampService } from './services/LocalTimestampService';
import type { MessageService } from './services/MessageService';
import type { NetworkService } from './services/NetworkService';
import type { OnlineTimeService } from './services/OnlineTimeService';
import type { PauseService } from './services/PauseService';
import type { RedirectService } from './services/RedirectService';
import type { RegistrationService } from './services/RegistrationService';
import type { SettingsService } from './services/SettingsService';
import type { SslService } from './services/SslService';
import type { TorService } from './services/TorService';
import type { UserProfileService } from './services/UserProfileService';
import type { UserService } from './services/UserService';
import type { VpnHomeService } from './services/VpnHomeService';
import type { VpnService } from './services/VpnService';
import type { WhitelistService } from './services/WhitelistService';

export interface DashboardContext {
    api: DashboardApiClient;
    security: DashboardSecurityService;
    i18n: I18n;
    notifications: NotificationStore;
    logger: Logger;
    events: EventBus;
    settings: SettingsService;
    redirect: RedirectService;
    registration: RegistrationService;
    deviceService: DeviceService;
    userService: UserService;
    deviceSelector: DeviceSelectorService;
    availability: CardAvailabilityService;
    cards: CardService;
    dataService: DataService;
    pause: PauseService;
    ssl: SslService;
    tor: TorService;
    vpn: VpnService;
    vpnHome: VpnHomeService;
    cloaking: CloakingService;
    whitelist: WhitelistService;
    messages: MessageService;
    userProfile: UserProfileService;
    onlineTime: OnlineTimeService;
    localTimestamp: LocalTimestampService;
    dns: DnsService;
    network: NetworkService;
    customDomainFilter: CustomDomainFilterService;
    domainRecorder: DomainRecorderService;
    filterService: FilterService;
    filterStatistics: FilterStatisticsService;
    icon: IconService;
    connectionTest: ConnectionTestService;
    dialog: DialogService;
    dialogController: DashboardDialogController;
    system: SystemService;
    productInfo: Ref<ProductInfo>;
    route: Ref<DashboardRoute>;
    navigate(path: string): void;
    reloadWindow(): void;
}

export const dashboardContextKey: InjectionKey<DashboardContext> = Symbol('dashboardContext');
