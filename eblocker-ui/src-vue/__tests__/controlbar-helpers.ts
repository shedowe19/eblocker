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
import type { MockHandler, MockResponseSpec } from './helpers';
import type {
    ControlbarDevice,
    ControlbarMessage,
    ControlbarUser,
    VpnProfile,
    VpnStatus
} from '../controlbar/types';

export interface ControlbarRouteOptions {
    language?: string;
    device?: Record<string, unknown>;
    users?: Record<string, ControlbarUser>;
    registration?: Record<string, unknown>;
    productFeatures?: string[];
    messages?: ControlbarMessage[];
    consoleUrl?: string;
    sslStatus?: boolean | Record<string, unknown>;
    filterMode?: string;
    blockedAds?: string[];
    blockedTrackers?: string[];
    filterStats?: { trackingsBlockedOnPage?: number; adsBlockedOnPage?: number };
    filterConfig?: { blockTrackings?: boolean; blockAds?: boolean };
    whitelist?: { trackers?: boolean; ads?: boolean };
    dnsStats?: unknown;
    torConfig?: { sessionUseTor?: boolean };
    vpnProfiles?: VpnProfile[];
    vpnStatus?: VpnStatus | null;
    userAgents?: string[];
    cloakedUserAgent?: Record<string, unknown>;
    pauseStatus?: Record<string, unknown>;
    showPauseDialog?: boolean;
    doNotShowAgain?: boolean;
    omit?: string[];
    override?: Record<string, MockHandler | MockResponseSpec>;
}

export function defaultDevice(): Record<string, unknown> {
    return {
        id: 'device-1',
        sslEnabled: true,
        filterMode: 'AUTOMATIC',
        filterAdsEnabled: true,
        filterTrackersEnabled: true,
        operatingUser: 1,
        assignedUser: 1,
        effectiveUserProfile: {
            name: 'Default profile',
            hidden: false,
            controlmodeTime: true,
            controlmodeMaxUsage: true,
            internetAccessContingents: [
                { onDay: 8, fromMinutes: 480, tillMinutes: 1320 },
                { onDay: 1, fromMinutes: 60, tillMinutes: 1380 }
            ]
        }
    };
}

export function defaultUsers(): Record<string, ControlbarUser> {
    return {
        '1': { id: 1, name: 'Alice', system: false, containsPin: true, userRole: 'PARENT' },
        '2': { id: 2, name: 'System', system: true, containsPin: false },
        '3': { id: 3, name: 'Bob', system: false, containsPin: true, userRole: 'PARENT' }
    };
}

export function defaultMessages(): ControlbarMessage[] {
    return [
        {
            id: 42,
            titleKey: 'MESSAGE_RELEASE_NOTES_TITLE',
            contentKey: 'MESSAGE_RELEASE_NOTES_CONTENT',
            actionButtonLabelKey: 'MESSAGE_RELEASE_NOTES_LABEL',
            actionButtonUrlKey: 'MESSAGE_RELEASE_NOTES_URL',
            titles: {},
            contents: {},
            context: { versionMajorMinor: '4-6', version: '4.6.13' },
            date: '2026-12-11T09:39:51.667Z',
            showDoNotShowAgain: true,
            messageSeverity: 'INFO'
        },
        {
            id: 1002,
            titleKey: 'MESSAGE_ALERT_EVENT_TITLE',
            contentKey: 'MESSAGE_ALERT_EVENT_CONTENT',
            actionButtonLabelKey: 'MESSAGE_ALERT_EVENT_LABEL',
            actionButtonUrlKey: 'MESSAGE_ALERT_EVENT_URL',
            titles: {},
            contents: {},
            context: {},
            date: '2026-12-15T14:16:10.872Z',
            showDoNotShowAgain: false,
            messageSeverity: 'ALERT'
        },
        {
            id: 99,
            titleKey: 'MESSAGE_RELEASE_NOTES_TITLE',
            contentKey: 'MESSAGE_RELEASE_NOTES_CONTENT',
            actionButtonLabelKey: 'MESSAGE_RELEASE_NOTES_LABEL',
            actionButtonUrlKey: 'MESSAGE_RELEASE_NOTES_URL',
            titles: {},
            contents: {},
            context: {},
            date: '2026-12-09T09:39:51.667Z',
            showDoNotShowAgain: true,
            messageSeverity: 'INFO'
        }
    ];
}

export function makeControlbarRoutes(
    options: ControlbarRouteOptions = {}
): Record<string, MockHandler | MockResponseSpec> {
    const features = options.productFeatures || ['FAM', 'PRO', 'BAS'];
    const device: ControlbarDevice = {
        ...defaultDevice(),
        ...(options.device || {})
    } as ControlbarDevice;
    if (options.filterMode !== undefined) {
        device.filterMode = options.filterMode;
    }
    const ssl = options.sslStatus !== undefined
        ? (typeof options.sslStatus === 'object'
            ? options.sslStatus
            : { globalSslStatus: options.sslStatus })
        : { globalSslStatus: true };
    const routes: Record<string, MockHandler | MockResponseSpec> = {
        'GET /api/token/CONTROLBAR': {
            body: {
                token: 'jwt-controlbar',
                appContext: 'CONTROLBAR',
                expiresOn: 9999999999,
                passwordRequired: false
            }
        },
        'GET /api/settings': { body: { language: options.language || 'en' } },
        'GET /api/controlbar/device': { body: device },
        'GET /api/controlbar/users': { body: options.users || defaultUsers() },
        'GET /api/controlbar/console/ip': { body: options.consoleUrl || 'https://192.168.3.10:3443' },
        'GET /api/controlbar/registration': {
            body: {
                registrationState: 'OK',
                licenseLifetime: false,
                licenseAboutToExpire: false,
                licenseNotValidAfter: new Date(2027, 0, 1).getTime(),
                productInfo: {
                    productName: 'eBlocker Pro (Test Edition)',
                    productFeatures: features
                },
                ...(options.registration || {})
            }
        },
        'GET /api/messages': { body: options.messages || defaultMessages() },
        'GET /api/controlbar/ssl/status': { body: ssl },
        'GET /api/filter/stats/ctx-123': {
            body: options.filterStats || { trackingsBlockedOnPage: 2, adsBlockedOnPage: 3 }
        },
        'GET /api/filter/config': {
            body: options.filterConfig || { blockTrackings: true, blockAds: true }
        },
        'GET /api/filter/meta': { body: {} },
        'PUT /api/filter/config': { body: {} },
        'GET /api/whitelist/ctx-123': {
            body: options.whitelist || { trackers: false, ads: false }
        },
        'PUT /api/whitelist/ctx-123': { body: {} },
        'GET /api/filter/blockedAds/ctx-123': {
            body: options.blockedAds || [
                'http://ads.example.com/a',
                'http://ads.example.com/b',
                'http://tracker.example.net/x'
            ]
        },
        'GET /api/filter/blockedTrackings/ctx-123': {
            body: options.blockedTrackers || [
                'http://tracker.example.net/x',
                'http://tracker.example.net/y'
            ]
        },
        'GET /api/controlbar/stats/filter?numberOfBins=21&binSizeMinutes=1&type=dns': {
            body: options.dnsStats || {
                summary: { blockedQueriesByReason: { TRACKERS: 3, ADS: 4 } },
                bins: [
                    { blockedQueriesByReason: { TRACKERS: 1, ADS: 2 } },
                    { blockedQueriesByReason: { TRACKERS: 2, ADS: 2 } }
                ]
            }
        },
        'GET /api/tor/config': { body: options.torConfig || { sessionUseTor: false } },
        'GET /api/vpn/profiles': {
            body: options.vpnProfiles || [
                { id: 1, name: 'Office VPN', enabled: true, temporary: false },
                { id: 2, name: 'Temporary VPN', enabled: true, temporary: true },
                { id: 3, name: 'Disabled VPN', enabled: false, temporary: false }
            ]
        },
        'GET /api/vpn/profiles/status/me': options.vpnStatus === null
            ? { status: 204, body: undefined }
            : { body: options.vpnStatus || { profileId: 1, active: false, up: false } },
        'GET /api/useragent/list': {
            body: options.userAgents || ['Off', 'iPhone', 'PC (Linux)', 'iPad', 'PC (Windows)', 'Mac', 'Android']
        },
        'GET /api/useragent/cloaked': {
            body: options.cloakedUserAgent || {
                agentName: 'Off',
                agentSpec: 'Mozilla/5.0 default',
                isCustomUserAgent: false
            }
        },
        'PUT /api/useragent/cloaked': { body: {} },
        'PUT /api/tor/config': { body: {} },
        'GET /api/tor/device/showwarnings': { body: true },
        'POST /api/tor/device/showwarnings': { body: {} },
        'PUT /api/tor/newidentity': { body: {} },
        'PUT /api/vpn/profiles/1/status/me': { body: {} },
        'GET /api/vpn/profiles/1/status': { body: { profileId: 1, active: true, up: true } },
        'PUT /api/controlbar/device/ads/device-1': { body: {} },
        'PUT /api/controlbar/device/trackers/device-1': { body: {} },
        'POST /api/device/dialogStatus': { body: {} },
        'POST /api/device/dialogStatusDoNotShowAgain': { body: {} },
        'POST /api/messages/hide': { body: null },
        'POST /api/messages/action': { body: null },
        'PUT /api/messages/donotshowagain': { body: {} },
        'PUT /api/controlbar/users/operatinguser': { body: {} },
        'POST /api/controlbar/users/1/changepin': { body: {} },
        'POST /api/controlbar/parentalcontrol/usage': { body: {} },
        'DELETE /api/controlbar/parentalcontrol/usage': { body: {} },
        'GET /api/controlbar/parentalcontrol/usage': {
            body: {
                active: false,
                allowed: true,
                usedTime: 1200,
                maxUsageTime: 7200
            }
        },
        'GET /api/controlbar/localtimestamp': {
            body: { hour: 15, minute: 47, dayOfWeek: 1 }
        },
        'GET /api/device/dialogStatus': { body: options.showPauseDialog ?? false },
        'GET /api/device/dialogStatusDoNotShowAgain': { body: options.doNotShowAgain ?? false },
        'GET /api/device/pauseStatus': { body: options.pauseStatus || { pausing: 0, pausingAllowed: true } }
    };
    (options.omit || []).forEach((key) => {
        delete routes[key];
    });
    if (options.override) {
        Object.keys(options.override).forEach((key) => {
            routes[key] = options.override![key];
        });
    }
    return routes;
}
