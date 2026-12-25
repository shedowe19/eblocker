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
import type { RegistrationInfo } from '../shared/types';

export interface ControlbarSettings {
    language?: string;
    country?: string;
    timezone?: string;
    clock24?: boolean;
    [key: string]: unknown;
}

export interface ControlbarUser {
    id?: number;
    name?: string;
    nameKey?: string;
    system?: boolean;
    containsPin?: boolean;
    userRole?: string;
    oldPin?: string;
    newPin?: string;
    newPinAgain?: string;
    [key: string]: unknown;
}

export interface AccessContingent {
    onDay?: number;
    fromMinutes?: number;
    tillMinutes?: number;
    [key: string]: unknown;
}

export interface EffectiveUserProfile {
    name?: string;
    hidden?: boolean;
    controlmodeTime?: boolean;
    controlmodeMaxUsage?: boolean;
    internetAccessContingents?: AccessContingent[];
    [key: string]: unknown;
}

export interface ControlbarDevice {
    id?: number | string;
    sslEnabled?: boolean;
    filterMode?: string;
    filterAdsEnabled?: boolean;
    filterTrackersEnabled?: boolean;
    operatingUser?: number;
    assignedUser?: number;
    effectiveUserProfile?: EffectiveUserProfile;
    [key: string]: unknown;
}

export interface VpnProfile {
    id: number;
    name: string;
    enabled?: boolean;
    temporary?: boolean;
    deleted?: boolean;
    [key: string]: unknown;
}

export interface VpnStatus {
    profileId?: number;
    active?: boolean;
    up?: boolean;
    exitStatus?: unknown;
    errors?: string[] | null;
    [key: string]: unknown;
}

export interface TorConfig {
    sessionUseTor?: boolean;
    [key: string]: unknown;
}

export interface UserAgentInfo {
    agentName?: string;
    agentSpec?: string;
    isCustomUserAgent?: boolean;
    [key: string]: unknown;
}

export interface FilterStats {
    trackingsBlockedOnPage?: number;
    adsBlockedOnPage?: number;
    [key: string]: unknown;
}

export interface FilterConfig {
    blockTrackings?: boolean;
    blockAds?: boolean;
    [key: string]: unknown;
}

export interface Whitelist {
    trackers?: boolean;
    ads?: boolean;
    [key: string]: unknown;
}

export interface DnsStatisticBin {
    blockedQueriesByReason: Record<string, number>;
}

export interface DnsStatistics {
    summary?: {
        blockedQueriesByReason?: Record<string, number>;
    };
    bins?: DnsStatisticBin[];
    [key: string]: unknown;
}

export interface LocalTimestamp {
    hour: number;
    minute: number;
    dayOfWeek: number;
    [key: string]: unknown;
}

export type DurationValue = number | { seconds?: number; nanos?: number } | undefined;

export interface UsageAccount {
    active?: boolean;
    allowed?: boolean;
    usedTime?: DurationValue;
    accountedTime?: DurationValue;
    maxUsageTime?: DurationValue;
    [key: string]: unknown;
}

export interface ControlbarMessage {
    id: number;
    titleKey?: string;
    contentKey?: string;
    titles?: Record<string, string>;
    contents?: Record<string, string>;
    title?: string;
    content?: string;
    actionButtonLabelKey?: string;
    actionButtonUrlKey?: string;
    context?: Record<string, unknown>;
    date?: string;
    showDoNotShowAgain?: boolean;
    messageSeverity?: string;
    doNotShowAgain?: boolean;
    displayDate?: string;
    [key: string]: unknown;
}

export interface ControlbarRegistrationInfo extends RegistrationInfo {
    isRegistered?: boolean;
    licenseAboutToExpire?: boolean;
}

export type ControlbarEntryId =
    | 'dashboard'
    | 'user'
    | 'trackers'
    | 'ads'
    | 'picker'
    | 'ipAnon'
    | 'cloaking'
    | 'onlineTime'
    | 'pause'
    | 'messages'
    | 'settings'
    | 'help'
    | 'activation'
    | 'renew';

export interface ControlbarEntryDescriptor {
    id: ControlbarEntryId;
    name: string;
    maxWidth: number;
    noTruncation?: boolean;
}

export interface PauseStatus {
    pausing?: number;
    pausingAllowed?: boolean;
    [key: string]: unknown;
}

export interface FilterBlockedDomain {
    url: string;
    countBlocked: number;
    urls: string[];
}

export interface DnsBlockings {
    twenty: number;
    ten: number;
    one: number;
}

export interface RemainingTime {
    hours: number;
    minutes: number;
}
