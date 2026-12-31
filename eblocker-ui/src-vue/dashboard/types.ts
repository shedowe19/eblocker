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
import type { Device, ProductInfo, RegistrationInfo, Settings } from '../shared/types';

export interface DashboardUser {
    id?: number;
    name?: string;
    nameKey?: string;
    system?: boolean;
    containsPin?: boolean;
    userRole?: string;
    associatedProfileId?: number;
    [key: string]: unknown;
}

export interface DashboardDevice extends Device {
    id?: number;
    name?: string;
    assignedUser?: number;
    operatingUser?: number;
    filterMode?: string;
    sslEnabled?: boolean;
    controlBarAutoMode?: boolean;
    displayIconOn?: boolean;
    iconMode?: string;
    domainRecordingEnabled?: boolean;
    malwareFilterEnabled?: boolean;
    filterAdsEnabled?: boolean;
    filterTrackersEnabled?: boolean;
    mobileState?: boolean;
    paused?: boolean;
    showBookmarkDialog?: boolean;
    showWelcomePage?: boolean;
    showDnsFilterInfoDialog?: boolean;
    defaultSystemUser?: number;
    ipAddresses?: string[];
    [key: string]: unknown;
}

export interface DashboardProfile {
    id?: number;
    name?: string;
    controlmodeTime?: boolean;
    controlmodeMaxUsage?: boolean;
    controlmodeUrls?: boolean;
    internetAccessRestrictionMode?: number;
    internetBlocked?: boolean;
    inaccessibleSitesPackages?: number[];
    accessibleSitesPackages?: number[];
    internetAccessContingents?: Contingent[];
    bonusTimeUsage?: BonusTimeUsage;
    [key: string]: unknown;
}

export interface BonusTimeUsage {
    dateTime?: number[];
    bonusMinutes?: number;
    [key: string]: unknown;
}

export interface Contingent {
    fromMinutes: number;
    tillMinutes: number;
    onDay: number;
    [key: string]: unknown;
}

export interface LocalTimestamp {
    dayOfWeek: number;
    hour: number;
    minute: number;
    second: number;
}

export interface UsageAccount {
    maxUsageTime?: number;
    usedTime?: number;
    active?: boolean;
    allowed?: boolean;
    accountedTime?: number;
    [key: string]: unknown;
}

export interface HourMinuteDuration {
    hours: number;
    minutes: string;
}

export interface RemainingOnlineTime {
    totalTimeSeconds: number;
    remainingTimeSeconds: number;
    totalTime: HourMinuteDuration;
    remainingTime: HourMinuteDuration;
    usedTime: HourMinuteDuration;
    percentageUsed: number;
}

export interface DailyTime {
    times: {
        total: number;
        remaining: number;
    };
    usage: {
        online: boolean;
        isDailyTimeLeft: boolean;
    };
    timesDisplay?: RemainingOnlineTime;
    hasDailyTime?: boolean;
}

export interface ContingentView {
    fromMinutes: number;
    tillMinutes: number;
    start: HourMinuteDuration;
    end: HourMinuteDuration;
    when: 'past' | 'present' | 'future';
    whenSortProperty?: number;
    [key: string]: unknown;
}

export interface ContingentsResult {
    inContingent: boolean;
    nextContingentThisDay: boolean;
    contingentEndsInMinutes?: string;
    contingentEndsInHours?: number;
    nextContingentInMinutes?: string;
    nextContingentInHours?: number;
    contingents: ContingentView[];
}

export interface DashboardCardModel {
    id: number;
    name: string;
    requiredFeature?: string;
    referencingUserId?: number;
    titleParam?: string;
    sortingString?: string;
    displayGlobally?: boolean;
    showInMenuButDisable?: boolean;
    tooltip?: string;
    visible?: boolean;
    [key: string]: unknown;
}

export interface ColumnCardPosition {
    id: number;
    column: number;
    index: number;
    visible: boolean;
    expanded?: boolean;
}

export interface CardColumnsView {
    oneColumn: ColumnCardPosition[];
    twoColumn: ColumnCardPosition[];
    threeColumn: ColumnCardPosition[];
}

export interface PauseStatus {
    pausing?: number;
    pausingAllowed?: boolean;
}

export interface SslStatus {
    globalSslStatus?: boolean;
    deviceSslStatus?: boolean;
    executeSslBackgroundCheck?: boolean;
    currentCertificateAvailable?: boolean;
    currentCertificateInstalled?: boolean;
    currentCertificate?: { distinguishedName?: { commonName?: string } };
    currentCertificateEndDate?: CertificateEndDate;
    rootCertSerialNumber?: string;
    renewalCertificateAvailable?: boolean;
    renewalCertificateInstalled?: boolean;
    renewalCertificate?: { distinguishedName?: { commonName?: string } };
    renewalCertificateEndDate?: CertificateEndDate;
    renewalCertSerialNumber?: string;
    [key: string]: unknown;
}

export interface CertificateEndDate {
    year: number;
    month: number;
    day: number;
    daysTill?: number;
}

export interface TorConfig {
    sessionUseTor?: boolean;
    [key: string]: unknown;
}

export interface VpnProfile {
    id: number | string;
    name?: string;
    temporary?: boolean;
    enabled?: boolean;
    [key: string]: unknown;
}

export interface VpnStatus {
    active?: boolean;
    up?: boolean;
    profileId?: number | string;
    exitStatus?: unknown;
    [key: string]: unknown;
}

export interface VpnHomeStatus {
    isRunning?: boolean;
    isFirstStart?: boolean;
    host?: string;
    [key: string]: unknown;
}

export interface CloakedUserAgent {
    agentName?: string;
    agentSpec?: string;
    [key: string]: unknown;
}

export interface WhitelistEntry {
    domain: string;
    ads: boolean;
    trackers: boolean;
    _checked?: boolean;
    [key: string]: unknown;
}

export interface WhitelistConfig {
    blockTrackings?: boolean;
    blockAds?: boolean;
}

export interface DashboardMessage {
    id: number;
    titleKey?: string;
    contentKey?: string;
    actionButtonLabelKey?: string;
    actionButtonUrlKey?: string;
    titles?: Record<string, string>;
    contents?: Record<string, string>;
    context?: Record<string, unknown>;
    date?: string;
    showDoNotShowAgain?: boolean;
    messageSeverity?: string;
    title?: string;
    content?: string;
    displayDate?: string;
    doNotShowAgain?: boolean;
    showCloseOption?: boolean;
    [key: string]: unknown;
}

export interface FilterList {
    id: number;
    name?: Record<string, string>;
    description?: Record<string, string>;
    customerCreatedName?: string;
    builtin?: boolean;
    category?: string;
    filterType?: string;
    [key: string]: unknown;
}

export interface SearchEngineConfig {
    title?: string;
    text?: string;
    iframe?: string;
    [key: string]: unknown;
}

export interface ConnectionTestResult {
    checkType: string;
    checkStatus: 'passed' | 'failed';
    checkDetails: {
        content?: unknown;
        status: string;
        httpcode: number;
        httpdesc: string;
    };
}

export interface ConnectionTestEvaluation {
    ok: boolean;
    expected: boolean;
    expl: string[];
    warning?: boolean;
}

export interface StatisticsReasonMap {
    ADS?: number;
    CUSTOM?: number;
    TRACKERS?: number;
    PARENTAL_CONTROL?: number;
    [key: string]: number | undefined;
}

export interface StatisticsBin {
    end: number;
    queries?: number;
    blockedQueries?: number;
    blockedQueriesByReason: StatisticsReasonMap;
    [key: string]: unknown;
}

export interface StatisticsResponse {
    bins: StatisticsBin[];
    summary: StatisticsBin;
    [key: string]: unknown;
}

export interface TotalStatisticsResponse {
    begin: number;
    summary: {
        queries: number;
        blockedQueries?: number;
        blockedQueriesByReason?: StatisticsReasonMap;
    };
}

export interface BlockedDomainsStatistic {
    stats: Record<string, Array<{ domain: string; count: number }>>;
}

export interface RecordedDomainEntry {
    domain: string;
    count: number;
    blocked?: boolean;
    patternBlocked: number;
    patternPassed: number;
    patternFiltered?: boolean;
    hasDnsData?: boolean;
    hasPatternData?: boolean;
    selected?: boolean;
    deselected?: boolean;
}

export interface CustomDomainFilter {
    blacklistedDomains: string[];
    whitelistedDomains: string[];
}

export interface NetworkStatus {
    automatic?: boolean;
    ipAddress?: string;
    gateway?: string;
    userIpAddress?: string;
    globalIp6AddressAvailable?: boolean;
}

export interface IconSettings {
    enabled?: boolean;
    fiveSeconds?: boolean;
    browserOnly?: boolean;
    iconPosition?: string;
}

export interface DashboardSettings extends Settings {
    name?: string;
    language?: string;
}

export interface DashboardRegistrationInfo extends RegistrationInfo {
    productInfo?: ProductInfo;
}

export type BlockerView =
    | 'access-denied'
    | 'blocked-ads-trackers'
    | 'blocked-malware'
    | 'blocked-whitelisted'
    | 'squid-error'
    | 'blocked-ssl-whitelisted';

export interface MainRoute {
    name: 'main';
    deviceId?: string;
    anchor?: string;
}

export interface ConsoleRoute {
    name: 'console';
}

export interface ActionRoute {
    name: 'action';
    action: string;
    urlToken?: string;
}

export interface MobileRoute {
    name: 'mobile';
}

export interface HttpsRoute {
    name: 'https';
}

export interface BlockerRoute {
    name: 'blocked';
    type: string;
    view: BlockerView;
    subview?: string;
    params: Record<string, string>;
}

export interface RedirectOptionsRoute {
    name: 'redirect-options';
    txid: string;
    originalDomain: string;
    targetDomain: string;
    listName?: string;
}

export interface BlockOptionsRoute {
    name: 'block-options';
    txid: string;
    originalDomain: string;
    listName?: string;
}

export interface LogoutRoute {
    name: 'logout';
}

export type DashboardRoute =
    | MainRoute
    | ConsoleRoute
    | ActionRoute
    | MobileRoute
    | HttpsRoute
    | BlockerRoute
    | RedirectOptionsRoute
    | BlockOptionsRoute
    | LogoutRoute;
