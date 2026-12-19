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
import { settle, type MockHandler, type MockResponseSpec } from './helpers';

export async function settleDashboard(): Promise<void> {
    await settle(180);
}

export const ALL_CARD_NAMES = [
    'ANONYMIZATION',
    'BLOCKER_STATISTICS_TOTAL',
    'CONNECTION_TEST',
    'CONSOLE',
    'DEVICE_FIREWALL',
    'DEVICE_STATUS',
    'DNS_STATISTICS',
    'DOMAIN_BLOCKLIST',
    'DOMAIN_PASSLIST',
    'FILTER',
    'FRAG_FINN',
    'ICON',
    'MESSAGE',
    'MOBILE',
    'ONLINE_TIME',
    'PAUSE',
    'PARENTAL_CONTROL',
    'SSL',
    'USER',
    'WHITELIST'
] as const;

export interface DashboardRouteOptions {
    cards?: string[] | Array<Record<string, unknown>>;
    language?: string;
    productFeatures?: string[];
    device?: Record<string, unknown>;
    users?: Array<Record<string, unknown>>;
    profile?: Record<string, unknown>;
    messages?: Array<Record<string, unknown>>;
    sslStatus?: Record<string, unknown>;
    tokenResponse?: Record<string, unknown>;
    passwordRequired?: boolean;
    adminLoginResponse?: MockResponseSpec | MockHandler;
    columns?: Record<string, unknown>;
    extraRoutes?: Record<string, MockHandler | MockResponseSpec>;
}

export const DEFAULT_USERS = [
    {
        id: 1,
        name: 'Alice',
        system: false,
        containsPin: true,
        userRole: 'PARENT',
        associatedProfileId: 2
    },
    {
        id: 2,
        name: 'SHARED.USER.NAME.STANDARD_USER',
        nameKey: 'SHARED.USER.NAME.STANDARD_USER',
        system: true,
        containsPin: false,
        userRole: 'OTHER',
        associatedProfileId: 2
    }
];

export const DEFAULT_DEVICE = {
    id: 1,
    name: 'Laptop',
    enabled: true,
    paused: false,
    assignedUser: 1,
    operatingUser: 1,
    defaultSystemUser: 2,
    filterMode: 'AUTOMATIC',
    sslEnabled: true,
    controlBarAutoMode: false,
    mobileState: true,
    domainRecordingEnabled: true,
    malwareFilterEnabled: true,
    filterAdsEnabled: true,
    filterTrackersEnabled: true,
    iconMode: 'ON',
    displayIconOn: true,
    ipAddresses: ['192.168.3.50', 'fe80::1'],
    showBookmarkDialog: false,
    showWelcomePage: false,
    showDnsFilterInfoDialog: false,
    isEblocker: false
};

export const DEFAULT_PROFILE = {
    id: 2,
    controlmodeTime: true,
    controlmodeMaxUsage: true,
    controlmodeUrls: true,
    internetAccessRestrictionMode: 1,
    inaccessibleSitesPackages: [10],
    accessibleSitesPackages: [11],
    internetBlocked: false,
    internetAccessContingents: [
        { fromMinutes: 0, tillMinutes: 1440, onDay: 5 }
    ],
    bonusTimeUsage: {
        dateTime: [2026, 12, 18],
        bonusMinutes: 10
    }
};

export const DEFAULT_MESSAGES = [
    {
        id: 101,
        titleKey: 'MESSAGE_SSL_SUPPORT_INSTALL_TITLE',
        contentKey: 'MESSAGE_SSL_SUPPORT_INSTALL_CONTENT',
        actionButtonLabelKey: 'MESSAGE_SSL_SUPPORT_INSTALL_LABEL',
        actionButtonUrlKey: 'MESSAGE_SSL_SUPPORT_INSTALL_URL',
        titles: {},
        contents: {},
        context: {},
        date: '2026-12-17T08:00:00.000Z',
        showDoNotShowAgain: true,
        messageSeverity: 'INFO'
    },
    {
        id: 102,
        title: 'Release notes',
        content: 'Important fixes',
        date: '2026-12-18T09:00:00.000Z',
        showDoNotShowAgain: false,
        messageSeverity: 'ALERT'
    }
];

export function buildCards(cardsOption: string[] | Array<Record<string, unknown>>): Array<Record<string, unknown>> {
    if (cardsOption.length > 0 && typeof cardsOption[0] === 'object') {
        return cardsOption.map((card, index) => ({
            id: index + 1,
            requiredFeature: 'BAS',
            ...(card as Record<string, unknown>)
        }));
    }
    return (cardsOption as string[]).map((name, index) => ({
        id: index + 1,
        name,
        requiredFeature: 'BAS',
        ...(name === 'PARENTAL_CONTROL' ? { referencingUserId: 1 } : {})
    }));
}

export function buildDefaultColumns(cards: Array<Record<string, unknown>>): Record<string, unknown> {
    const positions = cards.map((card, index) => ({
        id: card.id,
        column: 1,
        index: index + 1,
        visible: true,
        expanded: true
    }));
    const one = cards.map((card, index) => ({
        id: card.id,
        column: 1,
        index: index + 1,
        visible: true,
        expanded: index === 0
    }));
    return {
        oneColumn: one,
        twoColumn: positions.map((p) => ({ ...p })),
        threeColumn: positions.map((p) => ({ ...p }))
    };
}

export function makeDashboardRoutes(options: DashboardRouteOptions = {}): Record<string, MockHandler | MockResponseSpec> {
    const productFeatures = options.productFeatures || ['BAS', 'PRO', 'FAM', 'WOL'];
    const cards = buildCards(options.cards || ['PAUSE']);
    const columns = options.columns || buildDefaultColumns(cards);
    const device = { ...DEFAULT_DEVICE, ...(options.device || {}) };
    const users = options.users || DEFAULT_USERS;
    const profile = { ...DEFAULT_PROFILE, ...(options.profile || {}) };
    const messages = options.messages || DEFAULT_MESSAGES;
    const sslStatus = {
        globalSslStatus: true,
        deviceSslStatus: true,
        executeSslBackgroundCheck: false,
        currentCertificateAvailable: true,
        currentCertificateInstalled: true,
        currentCertificate: { distinguishedName: { commonName: 'eBlocker CA' } },
        currentCertificateEndDate: { year: 2027, month: 1, day: 15, daysTill: 365 },
        rootCertSerialNumber: 'serial-1',
        renewalCertificateAvailable: false,
        renewalCertificateInstalled: false,
        ...(options.sslStatus || {})
    };
    const token = options.tokenResponse || {
        token: 'dashboard-jwt',
        appContext: 'DASHBOARD',
        expiresOn: 9999999999,
        passwordRequired: false
    };
    const adminToken = {
        token: 'admin-jwt',
        appContext: 'ADMINDASHBOARD',
        expiresOn: 9999999999,
        passwordRequired: true
    };
    const cloakedPath = '/api/dashboard/useragent/cloaked?deviceId=' + (device.id ?? 1) + '&userId=' + (device.assignedUser ?? 1);
    const pausePath = '/api/device/pause/' + (device.id ?? 1);
    const customFilterPath = '/api/dashboard/customdomainfilter/' + (device.operatingUser ?? 1);
    const iconSettings = { enabled: true, fiveSeconds: false, browserOnly: false, iconPosition: 'RIGHT' };
    let pauseSeconds = 0;

    const routes: Record<string, MockHandler | MockResponseSpec> = {
        'GET /api/token/DASHBOARD': { body: token },
        'GET /api/token/ADMINDASHBOARD': { body: adminToken },
        'GET /api/adminconsole/authentication/token/ADMINDASHBOARD': {
            body: { passwordRequired: options.passwordRequired !== undefined ? options.passwordRequired : true }
        },
        'POST /api/adminconsole/authentication/login/ADMINDASHBOARD': options.adminLoginResponse || { body: adminToken },
        'GET /api/admindashboard/authentication/renew/ADMINDASHBOARD': { body: adminToken },
        'GET /api/settings': {
            body: {
                name: options.language === 'de' ? 'Deutsch' : 'English',
                country: options.language === 'de' ? 'DE' : 'US',
                language: options.language || 'en',
                timezone: 'Europe/Berlin',
                clock24: true
            }
        },
        'PUT /api/settings': (request) => ({ body: request.body }),
        'GET /controlbar/console/ip': { body: 'https://192.168.3.10:3443' },
        'GET /api/registrationdata': {
            body: {
                deviceId: 'eb-1',
                deviceName: 'Test eBlocker',
                registrationState: 'OK',
                licenseType: 'lifetime',
                licenseLifetime: true,
                productInfo: {
                    productName: 'eBlocker',
                    productFeatures
                }
            }
        },
        'GET /api/device': { body: device },
        ['PUT /api/device/' + (device.id ?? 1)]: (request) => ({ body: request.body }),
        'PUT /api/device/showWelcomeFlags': { body: {} },
        'GET /api/dashboard/users': { body: users },
        'PUT /api/dashboard/users/operatinguser': (request) => ({ body: request.body }),
        'POST /api/dashboard/users/1/changepin': { body: {} },
        'GET /api/dashboard/operatinguser/devices': { body: [device, { ...device, id: 2, name: 'Phone', assignedUser: 1, operatingUser: 1 }] },
        'GET /api/admindashboard/devices': { body: [device, { ...device, id: 2, name: 'Phone', assignedUser: 1, operatingUser: 1 }] },
        'GET /api/dashboardcard': { body: cards },
        'GET /api/dashboardcard/columns': { body: columns },
        'PUT /api/dashboardcard/columns': (request) => ({ body: request.body }),
        'GET /api/adminconsole/systemstatus': { body: { executionState: 'RUNNING' } },
        'GET /api/ssl/status': { body: sslStatus },
        'POST /api/ssl/device/status': (request) => ({ body: request.body }),
        'POST /api/dashboard/ssl/whitelist': { body: {} },
        'GET /api/userprofile': { body: profile },
        'GET /api/dashboard/userprofiles': { body: [profile] },
        'GET /api/dashboard/searchEngineConfig': {
            body: {
                en: { title: 'Search safely', text: 'Protected search', iframe: '<iframe src="https://search.example/embed"></iframe>' },
                de: { title: 'Sicher suchen', text: 'Geschützte Suche', iframe: '<iframe src="https://search.example/embed"></iframe>' }
            }
        },
        ['GET ' + pausePath]: () => ({ body: { pausing: pauseSeconds, pausingAllowed: true } }),
        ['PUT ' + pausePath]: (request) => {
            const body = (request.body || {}) as { pausing?: number };
            pauseSeconds = body.pausing ?? 0;
            return { body: { pausing: pauseSeconds, pausingAllowed: true } };
        },
        'GET /api/dashboard/openvpn/status': { body: { isRunning: true, isFirstStart: false, host: 'vpn.example' } },
        'GET /api/dashboard/openvpn/certificates': { body: [] },
        'GET /api/dashboard/openvpn/filename/1/WINDOWS': { body: 'eblocker.ovpn' },
        'GET /api/dashboard/openvpn/filename/1/MAC': { body: 'eblocker.ovpn' },
        'GET /api/dashboard/openvpn/filename/1/IOS': { body: 'eblocker.ovpn' },
        'GET /api/dashboard/openvpn/filename/1/ANDROID': { body: 'eblocker.ovpn' },
        'GET /api/dashboard/openvpn/certificates/downloadClientConf/1?deviceType=WINDOWS': {
            blob: new Blob(['client-config'], { type: 'application/octet-stream' }),
            headers: {
                'Content-Type': 'application/octet-stream',
                'Content-Disposition': 'attachment; filename="eblocker-mobile.ovpn"'
            }
        },
        'GET /api/dashboard/openvpn/certificates/downloadClientConf/1?deviceType=ANDROID': {
            blob: new Blob(['client-config'], { type: 'application/octet-stream' }),
            headers: {
                'Content-Type': 'application/octet-stream',
                'Content-Disposition': 'attachment; filename="eblocker-mobile.ovpn"'
            }
        },
        'GET /api/localtimestamp': { body: { dayOfWeek: 5, hour: 12, minute: 0, second: 0 } },
        'GET /api/parentalcontrol/usage': { body: { maxUsageTime: 7200, usedTime: 600, active: true, allowed: true } },
        'POST /api/parentalcontrol/usage': { body: {} },
        'DELETE /api/parentalcontrol/usage': { body: {} },
        'GET /api/parentalcontrol/usage/1': { body: { maxUsageTime: 7200, usedTime: 600, active: true, allowed: true } },
        'GET /api/dashboard/filterlists': {
            body: [
                { id: 10, name: { en: 'Ads', de: 'Werbung' }, description: { en: '', de: '' }, filterType: 'blacklist', builtin: true },
                { id: 11, name: { en: 'News', de: 'Nachrichten' }, description: { en: '', de: '' }, filterType: 'whitelist', builtin: true }
            ]
        },
        'GET /api/filter/stats/device/1?numberOfBins=31&binSizeMinutes=2': {
            body: {
                summary: { end: 1766050000, blockedQueriesByReason: { ADS: 20, TRACKERS: 30, CUSTOM: 5, PARENTAL_CONTROL: 2 } },
                bins: [
                    { end: 1766049600, blockedQueriesByReason: { ADS: 2, TRACKERS: 3, CUSTOM: 1 } },
                    { end: 1766049720, blockedQueriesByReason: { ADS: 1, TRACKERS: 4, CUSTOM: 0 } }
                ]
            }
        },
        'GET /api/filter/stats/device/1?numberOfBins=25&binSizeMinutes=60': {
            body: {
                summary: { end: 1766050000, blockedQueriesByReason: { ADS: 10, TRACKERS: 20, CUSTOM: 5 } },
                bins: [{ end: 1766049600, blockedQueriesByReason: { ADS: 10, TRACKERS: 20, CUSTOM: 5 } }]
            }
        },
        'GET /api/filter/stats/device/1?numberOfBins=31&binSizeMinutes=360': {
            body: {
                summary: { end: 1766050000, blockedQueriesByReason: { ADS: 40, TRACKERS: 50, CUSTOM: 15 } },
                bins: [{ end: 1766049600, blockedQueriesByReason: { ADS: 40, TRACKERS: 50, CUSTOM: 15 } }]
            }
        },
        'GET /api/filter/totalStats': {
            body: {
                begin: 1765000000,
                summary: {
                    queries: 1000,
                    blockedQueriesByReason: { ADS: 100, TRACKERS: 200, CUSTOM: 10, PARENTAL_CONTROL: 5 }
                }
            }
        },
        'GET /api/filter/blockeddomains/1': {
            body: {
                stats: {
                    TRACKERS: [{ domain: 'tracker.example', count: 5 }],
                    ADS: [{ domain: 'ads.example', count: 3 }]
                }
            }
        },
        'DELETE /api/filter/blockeddomains/1': { body: { stats: {} } },
        'GET /api/dashboard/domain/recorder/1': {
            body: {
                'example.com': { count: 5, blocked: false, patternBlocked: 0, patternPassed: 0 },
                'ads.example': { count: 2, blocked: true, patternBlocked: 2, patternPassed: 0 }
            }
        },
        'DELETE /api/dashboard/domain/recorder/1': { body: {} },
        ['GET ' + customFilterPath]: {
            body: { blacklistedDomains: ['blocked.example'], whitelistedDomains: ['allowed.example'] }
        },
        ['PUT ' + customFilterPath]: (request) => ({ body: request.body }),
        'GET /api/device/icon': { body: iconSettings },
        'POST /api/device/icon': (request) => ({ body: request.body }),
        'DELETE /api/device/icon': { body: iconSettings },
        'GET /api/dashboard/network/info': {
            body: {
                automatic: true,
                ipAddress: '192.168.3.10',
                gateway: '192.168.3.1',
                userIpAddress: '192.168.3.50',
                globalIp6AddressAvailable: false
            }
        },
        'GET /api/dashboard/dns/status': { body: true },
        'GET /api/dashboard/tor/config': { body: { sessionUseTor: false } },
        'PUT /api/dashboard/tor/config': (request) => ({ body: request.body }),
        'GET /api/dashboard/tor/device/showwarnings': { body: true },
        'POST /api/dashboard/tor/device/showwarnings': (request) => ({ body: request.body }),
        'PUT /api/dashboard/tor/newidentity': { body: {} },
        'GET /api/dashboard/vpn/profiles': { body: [{ id: 10, name: 'VPN Home', temporary: false, enabled: true }] },
        'GET /api/dashboard/vpn/profiles/status/me': { body: { active: false, up: false } },
        'GET /api/dashboard/vpn/profiles/10/status': { body: { active: true, up: true } },
        'PUT /api/dashboard/vpn/profiles/10/status/me': (request) => ({ body: request.body }),
        'PUT /api/dashboard/vpn/profiles/10/status-this': { body: {} },
        'GET /api/dashboard/useragent/list': { body: ['Off', 'Android', 'iPhone', 'Mac', 'Windows'] },
        ['GET ' + cloakedPath]: { body: { agentName: 'Mac', agentSpec: 'Mozilla/5.0' } },
        'PUT /api/dashboard/useragent/cloaked': (request) => ({ body: request.body }),
        'GET /summary/whitelist/all': {
            body: {
                'example.com': { ads: true, trackers: true },
                'other.org': { ads: true, trackers: false }
            }
        },
        'PUT /summary/whitelist/all': { body: {} },
        'PUT /summary/whitelist/update': { body: {} },
        'GET /summary/whitelist/config': { body: { blockTrackings: true, blockAds: true } },
        'PUT /summary/whitelist/config': { body: {} },
        'GET /messages': { body: messages },
        'POST /messages/hide': { body: {} },
        'POST /messages/action': { body: {} },
        'PUT /messages/donotshowagain': { body: {} },
        'POST /api/dashboard/userprofile/maxusage/2': { body: {} },
        'POST /api/dashboard/userprofile/contentfilter/2': { body: {} },
        'POST /api/dashboard/userprofile/inetnetaccess/2': { body: {} },
        'POST /api/dashboard/userprofile/bonustime/2': { body: {} },
        'DELETE /api/dashboard/userprofile/bonustime/2': { body: {} },
        'POST /api/device/pause': (request) => ({ body: { pausing: 300, ...(request.body as object || {}) } }),
        'GET http://setup.eblocker.org/_check_/pattern-blocker': { status: 204, body: undefined },
        'GET http://setup.eblocker.org/_check_/routing': { status: 204, body: undefined },
        'GET https://setup.eblocker.org/_check_/routing': { status: 204, body: undefined },
        'GET http://ipv6.eblocker.org/_check_/routing': { status: 204, body: undefined },
        'GET http://ads.domainblockercheck.eblocker.org/_check_/domain-blocker': { status: 200, body: {} },
        'GET http://tracker.domainblockercheck.eblocker.org/_check_/domain-blocker': { status: 200, body: {} },
        'GET http://dnscheck.eblocker.org/api/check/route': { status: 204, body: undefined },
        'GET http://controlbar.eblocker.org/api/check/route': { status: 204, body: undefined }
    };
    return { ...routes, ...(options.extraRoutes || {}) };
}
