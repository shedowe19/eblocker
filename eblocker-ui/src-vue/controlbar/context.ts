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
import type { InjectionKey } from 'vue';
import type { ApiClient } from '../shared/api/http';
import type { SecurityService } from '../shared/api/session';
import type { I18n } from '../shared/i18n';
import type { NotificationStore } from '../shared/notifications/NotificationStore';
import type { ControlbarDialogController } from './dialog';
import type { Logger } from './logger';
import type { AccessContingentService } from './services/AccessContingentService';
import type { AccessUsageService } from './services/AccessUsageService';
import type { ConsoleService } from './services/ConsoleService';
import type { ControlbarService } from './services/ControlbarService';
import type { DeviceService } from './services/DeviceService';
import type { DnsStatisticsService } from './services/DnsStatisticsService';
import type { FilterService } from './services/FilterService';
import type { MessageService } from './services/MessageService';
import type { PageContextService } from './services/PageContextService';
import type { RegistrationService } from './services/RegistrationService';
import type { SettingsService } from './services/SettingsService';
import type { SslService } from './services/SslService';
import type { TimeService } from './services/TimeService';
import type { TorService } from './services/TorService';
import type { UserAgentService } from './services/UserAgentService';
import type { UserService } from './services/UserService';
import type { VpnService } from './services/VpnService';
import type { WhitelistService } from './services/WhitelistService';

export interface ControlbarContext {
    api: ApiClient;
    session: SecurityService;
    i18n: I18n;
    notifications: NotificationStore;
    logger: Logger;
    pageContext: PageContextService;
    controlbar: ControlbarService;
    settings: SettingsService;
    device: DeviceService;
    user: UserService;
    console: ConsoleService;
    registration: RegistrationService;
    filter: FilterService;
    whitelist: WhitelistService;
    dnsStatistics: DnsStatisticsService;
    vpn: VpnService;
    tor: TorService;
    userAgent: UserAgentService;
    time: TimeService;
    accessUsage: AccessUsageService;
    ssl: SslService;
    messages: MessageService;
    accessContingent: AccessContingentService;
    dialog: ControlbarDialogController;
    reloadWindow(): void;
}

export const controlbarContextKey: InjectionKey<ControlbarContext> = Symbol('controlbarContext');
