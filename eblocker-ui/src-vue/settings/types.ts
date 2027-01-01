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

export interface LocaleSettings {
    name?: string;
    country?: string;
    language: string;
    timezone: string;
    clock24?: boolean;
}

export interface SupportedLanguage {
    id: string;
    name: string;
    languageName?: string;
    translationKey: string;
}

export interface RegistrationData {
    deviceId?: string;
    deviceName?: string;
    registrationState?: string;
    licenseType?: string;
    deviceRegisteredBy?: string;
    productInfo?: ProductInfo;
    deviceRegisteredAt?: string | number;
    licenseNotValidAfter?: string | number;
    licenseLifetime?: boolean;
    licenseAboutToExpire?: boolean;
    postRegistrationInformation?: PostRegistrationInformation;
    [key: string]: unknown;
}

export interface ProductInfo {
    productId?: string;
    productName?: string;
    productFeatures?: string[];
    [key: string]: unknown;
}

export interface RegistrationInfo {
    deviceId?: string;
    deviceName?: string;
    registrationState?: string;
    licenseType?: string;
    deviceRegisteredBy?: string;
    productInfo?: ProductInfo;
    deviceRegisteredAt?: Date;
    licenseNotValidAfter?: Date;
    licenseExpired?: boolean;
    isRegistered?: boolean;
    licenseLifetime?: boolean;
    licenseAboutToExpire?: boolean;
    postRegistrationInformation?: PostRegistrationInformation;
    [key: string]: unknown;
}

export interface PostRegistrationInformation {
    TITLE?: { TEXT?: string };
    MENU?: { LABEL?: string };
    TEXT?: Record<string, { PRE?: string; EM?: string; POST?: string }>;
    OK?: { LABEL?: string; LINK?: string };
    CANCEL?: { LABEL?: string };
    content?: PostRegistrationInformation;
    [key: string]: unknown;
}

export interface DeviceData {
    id?: string;
    name?: string;
    vendor?: string;
    hardwareAddress?: string;
    ipAddresses?: string[];
    ipAddressFixed?: boolean;
    staticIpAddress?: string | null;
    staticIpV6Address?: string | null;
    enabled?: boolean;
    paused?: boolean;
    pausedOrEnabled?: boolean;
    isOnline?: boolean;
    isEblocker?: boolean;
    isGateway?: boolean;
    isCurrentDevice?: boolean;
    assignedUser?: number;
    operatingUser?: number;
    defaultSystemUser?: number;
    assignedUserEntity?: UserData;
    operatingUserEntity?: UserData;
    filterMode?: string;
    malwareFilterEnabled?: boolean;
    sslEnabled?: boolean;
    sslRecordErrorsEnabled?: boolean;
    domainRecordingEnabled?: boolean;
    mobileState?: boolean;
    mobilePrivateNetworkAccess?: boolean;
    iconMode?: string;
    controlBarAutoMode?: boolean;
    messageShowInfo?: boolean;
    messageShowAlert?: boolean;
    useAnonymizationService?: boolean;
    routeThroughTor?: boolean;
    torStrictMode?: boolean;
    vpnPending?: boolean;
    vpnIsActuallyUp?: boolean;
    lastSeen?: number;
    lastSeenString?: string;
    displayIpAddresses?: string;
    displayIpAddress?: string;
    displayMacAddress?: string;
    displayVendor?: string;
    displayName?: string;
    sortingKeyIpAddress?: number;
    sortingIpAddress?: string;
    isVpnClient?: boolean;
    [key: string]: unknown;
}

export interface UserData {
    id?: number;
    system?: boolean;
    name?: string;
    nameKey?: string;
    userRole?: string;
    birthday?: number;
    containsPin?: boolean;
    newPin?: string;
    associatedProfileId?: number;
    assignedToDevices?: DeviceData[];
    operatingDevices?: DeviceData[];
    isOnline?: number;
    numDevices?: number;
    hasContentRestrictions?: number;
    hasTimeRestrictions?: number;
    showSslDnsWarningMessage?: boolean;
    type?: string;
    [key: string]: unknown;
}

export interface UserProfileData {
    id?: number;
    name?: string;
    description?: string;
    nameKey?: string;
    descriptionKey?: string;
    builtin?: boolean;
    hidden?: boolean;
    standard?: boolean;
    forSingleUser?: boolean;
    controlmodeUrls?: boolean;
    controlmodeTime?: boolean;
    controlmodeMaxUsage?: boolean;
    internetAccessRestrictionMode?: number;
    accessibleSitesPackages?: number[];
    inaccessibleSitesPackages?: number[];
    internetAccessContingents?: AccessContingent[];
    maxUsageTimeByDay?: Record<string, number>;
    normalizedMaxUsageTimeByDay?: UsageByDay[];
    parentalControlSettingValidated?: boolean;
    assignedToUsers?: UserData[];
    bonusTimeUsage?: { dateTime?: number[]; bonusMinutes?: number };
    [key: string]: unknown;
}

export interface AccessContingent {
    id?: number;
    onDay: number;
    fromMinutes: number;
    tillMinutes: number;
    [key: string]: unknown;
}

export interface UsageByDay {
    day: string;
    label: string;
    index: number;
    minutes: number;
    displayHours?: number;
    displayMinutes?: number;
    [key: string]: unknown;
}

export interface BlockerData {
    id?: number;
    name?: Record<string, string> | string;
    description?: Record<string, string> | string;
    category?: string;
    type?: string;
    filterType?: string;
    format?: string;
    url?: string;
    content?: string;
    enabled?: boolean;
    providedByEblocker?: boolean;
    builtin?: boolean;
    updateStatus?: string;
    updateInterval?: string;
    lastUpdate?: number | string;
    localizedName?: string;
    localizedDescription?: string;
    assignedToProfile?: UserProfileData[];
    lastUpdateDisplay?: string;
    [key: string]: unknown;
}

export interface TrustedAppModule {
    id?: number;
    name?: string;
    description?: Record<string, string>;
    localizedDescription?: string;
    domainsIps?: string;
    whitelistedDomainsIps?: string[];
    blacklistedDomains?: string[];
    labels?: Record<string, string>;
    builtin?: boolean;
    hidden?: boolean;
    enabled?: boolean;
    modified?: boolean;
    enabledPerDefault?: boolean;
    updatedVersionAvailable?: boolean;
    [key: string]: unknown;
}

export interface DnsRecord {
    name?: string;
    ipAddress?: string;
    ip6Address?: string;
    builtin?: boolean;
    [key: string]: unknown;
}

export interface LocalDnsZone {
    enabled: boolean;
    zone: string;
    targetAddress: string;
    port: number;
    description?: string | null;
    interfaceName?: string | null;
    allowTor: boolean;
    allowVpn: boolean;
}

export interface LocalDnsZoneAnswer {
    name?: string;
    type?: string;
    ttl?: number;
    data?: string;
}

export interface LocalDnsZoneTestRequest {
    zone: string;
    targetAddress?: string;
    port?: number;
    interfaceName?: string | null;
    name: string;
    type: string;
}

export interface LocalDnsZoneTestResult {
    success: boolean;
    zone?: string;
    name?: string;
    type?: string;
    rcode?: string | null;
    rcodeValue?: number | null;
    status?: string;
    answers?: LocalDnsZoneAnswer[];
    latencyMs?: number;
    target?: string | null;
    protocol?: string | null;
    error?: string | null;
}

export interface LocalDnsZoneStats {
    zone: string;
    hits: number;
    errors: number;
    latencyCount: number;
    latencyMsSum: number;
    latencyMsAvg: number;
    lastError?: string | null;
    lastErrorUnix?: number;
}

export interface LocalDnsZoneRouterSuggestion {
    available: boolean;
    address?: string | null;
    port?: number;
    error?: string | null;
}

export interface SecureDnsConfiguration {
    transport?: string;
    provider?: string;
    validateDnssec?: boolean;
    plainServers?: string[];
    plainMode?: string;
    dotServers?: string[];
    dotMode?: string;
    dohServers?: string[];
    dohMode?: string;
    [key: string]: unknown;
}

export interface DnsConfiguration {
    selectedDnsMode?: string;
    dnsModeListStrategy?: string;
    secureDns?: SecureDnsConfiguration;
    customNameServers?: string[];
    dhcpNameServers?: string[];
    nameServers?: string[];
    ips?: string;
    modeDisplay?: string;
    localDnsRecords?: DnsRecord[];
    [key: string]: unknown;
}

export interface NetworkConfig {
    automatic?: boolean;
    expertMode?: boolean;
    ipAddress?: string;
    networkMask?: string;
    gateway?: string;
    dhcp?: boolean;
    dhcpRangeFirst?: string;
    dhcpRangeLast?: string;
    dhcpLeaseTime?: number;
    rebootNecessary?: boolean;
    [key: string]: unknown;
}

export interface VpnProfile {
    id?: number;
    name?: string;
    description?: string;
    enabled?: boolean;
    temporary?: boolean;
    keepAliveMode?: string;
    keepAlivePingTarget?: string;
    nameServersEnabled?: boolean;
    loginCredentials?: { username?: string; password?: string };
    configurationFileVersion?: string;
    [key: string]: unknown;
}

export interface VpnHomeStatus {
    isRunning?: boolean;
    isFirstStart?: boolean;
    host?: string | null;
    externalAddressType?: string;
    mappedPort?: number;
    portForwardingMode?: string;
    [key: string]: unknown;
}

export interface SslSettings {
    enabled: boolean;
    step: number;
    generateCa: boolean;
    renew: boolean;
    certificatesReady: boolean;
    waitingForCertificates: boolean;
    rootCertificate: Record<string, unknown>;
    renewalCertificateReady: boolean;
    recordingEnabled: boolean;
    caRenewWeeks?: number;
    display: {
        cn?: string;
        validityNotBefore?: string;
        validityNotAfter?: string;
        renewalCn?: string;
        renewalValidityNotBefore?: string;
        renewalValidityNotAfter?: string;
        [key: string]: unknown;
    };
    [key: string]: unknown;
}

export interface TorCountry {
    code: string;
    name: string;
    _checked?: boolean;
}

export interface SystemStatusDetails {
    executionState?: string;
    warnings?: unknown[];
    projectVersion?: string;
    subSystemDetails?: Array<{ order?: number; status?: string; msgKey?: string; msgContext?: Record<string, unknown> }>;
    updatingStatus?: Record<string, unknown>;
    [key: string]: unknown;
}

export interface PauseStatus {
    pausing: number;
    pausingAllowed?: boolean;
}

export interface RouteParams {
    id?: string | number | null;
    origin?: string | null;
    param?: Record<string, unknown> | null;
    [key: string]: unknown;
}

export interface RouteLocation {
    name: string;
    params: RouteParams;
    query: Record<string, string>;
    path: string;
}
