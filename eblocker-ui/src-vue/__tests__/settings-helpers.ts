/*
 * Copyright 2026 eBlocker Open Source GmbH
 *
 * Licensed under the EUPL, Version 1.2 - as soon they will be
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
import { nextTick } from 'vue';
import type { VueWrapper } from '@vue/test-utils';
import {
    createMockFetch,
    settle,
    type MockFetch,
    type MockHandler,
    type MockResponseSpec
} from './helpers';

export const DEFAULT_FEATURES = ['BAS', 'PRO', 'FAM', 'WOL'];

export interface SettingsRouteOptions {
    passwordRequired?: boolean;
    tokenResponse?: Record<string, unknown>;
    loginResponse?: MockResponseSpec | MockHandler;
    localeLanguage?: 'en' | 'de';
    systemState?: string;
    productFeatures?: string[];
    registrationState?: string;
    licenseType?: string;
    licenseLifetime?: boolean;
    licenseAboutToExpire?: boolean;
    licenseNotValidAfter?: string | null;
    setupRequired?: boolean;
    registrationAvailable?: boolean;
    localMode?: boolean;
    splash?: boolean;
    backupAvailable?: boolean;
    developerActive?: boolean;
    developerActivatedAt?: number;
    devices?: Array<Record<string, unknown>>;
    users?: Array<Record<string, unknown>>;
    profiles?: Array<Record<string, unknown>>;
    extraRoutes?: Record<string, MockHandler | MockResponseSpec>;
}

export function defaultLocale(language: 'en' | 'de' = 'en'): Record<string, unknown> {
    return {
        name: language === 'de' ? 'Deutsch' : 'English',
        country: language === 'de' ? 'DE' : 'US',
        language,
        timezone: 'Europe/Berlin',
        clock24: true
    };
}

export function defaultToken(passwordRequired: boolean = false, token: string = 'admin-jwt'): Record<string, unknown> {
    return {
        token,
        appContext: 'ADMINCONSOLE',
        expiresOn: 9999999999,
        passwordRequired
    };
}

export function makeRegistrationData(options: SettingsRouteOptions = {}): Record<string, unknown> {
    const features = options.productFeatures || DEFAULT_FEATURES;
    return {
        deviceId: 'eb-admin-1',
        deviceName: 'Test eBlocker',
        registrationState: options.registrationState || 'OK',
        licenseType: options.licenseType || 'lifetime',
        deviceRegisteredBy: 'tester@example.org',
        deviceRegisteredAt: '2026-01-01T10:00:00Z',
        licenseLifetime: options.licenseLifetime !== undefined ? options.licenseLifetime : true,
        licenseAboutToExpire: options.licenseAboutToExpire === true,
        licenseNotValidAfter: options.licenseNotValidAfter !== undefined
            ? options.licenseNotValidAfter
            : (options.licenseLifetime === false ? '2027-01-01T10:00:00Z' : null),
        productInfo: {
            productId: features.includes('PRO') ? 'PRO' : 'WOL',
            productName: 'eBlocker',
            productFeatures: features
        },
        localMode: options.localMode === true
    };
}

export function makeSettingsRoutes(options: SettingsRouteOptions = {}): Record<string, MockHandler | MockResponseSpec> {
    const language = options.localeLanguage || 'en';
    const passwordRequired = options.passwordRequired === true;
    const token = {
        ...defaultToken(passwordRequired, passwordRequired ? 'admin-init-jwt' : 'admin-jwt'),
        ...(options.tokenResponse || {})
    };
    const loginToken = {
        ...defaultToken(true, 'admin-login-jwt'),
        ...(options.tokenResponse || {}),
        passwordRequired: true
    };
    const registration = makeRegistrationData(options);
    const splash = options.splash === true;
    const setupRequired = options.setupRequired === true;
    const registrationAvailable = options.registrationAvailable !== false;
    const tos = {
        text: { en: 'Terms of use eBlocker', de: 'Nutzungsbedingungen eBlocker' },
        date: '2026-01-01',
        version: '1.0'
    };
    const routes: Record<string, MockHandler | MockResponseSpec> = {
        'GET /api/adminconsole/settings': { body: defaultLocale(language) },
        'PUT /api/adminconsole/settings': (request) => ({ body: request.body }),
        'GET /api/adminconsole/console/ip': { body: 'https://192.168.3.10:3443' },
        'GET /api/adminconsole/systemstatus': { body: { executionState: options.systemState || 'RUNNING' } },
        'GET /api/adminconsole/systemstatus/parameters': { body: {} },
        'POST /api/adminconsole/systemstatus/reboot': { body: {} },
        'POST /api/adminconsole/systemstatus/shutdown': { body: {} },
        'POST /api/adminconsole/systemstatus/reboot/onerror': { body: {} },
        'POST /api/adminconsole/systemstatus/shutdown/onerror': { body: {} },
        'GET /api/adminconsole/authentication/token/ADMINCONSOLE': { body: token },
        'POST /api/adminconsole/authentication/login/ADMINCONSOLE': options.loginResponse || { body: loginToken },
        'GET /api/adminconsole/authentication/renew/ADMINCONSOLE': {
            body: { ...defaultToken(passwordRequired, 'admin-renewed-jwt') }
        },
        'GET /api/adminconsole/authentication/wait': { body: 0 },
        'POST /api/adminconsole/authentication/enable': { body: {} },
        'POST /api/adminconsole/authentication/disable': { body: {} },
        'POST /api/adminconsole/authentication/initiateReset': {
            body: { resetToken: 'reset-token-1', shutdownGracePeriod: 5 }
        },
        'POST /api/adminconsole/authentication/executeReset': { body: {} },
        'POST /api/adminconsole/authentication/cancelReset': { body: {} },
        'GET /api/adminconsole/registration': { body: registration },
        'POST /api/adminconsole/registration': { body: registration },
        'DELETE /api/adminconsole/registration': { body: {} },
        'GET /api/adminconsole/tasks/viewConfig': { body: { enabled: true, hiddenColumns: [] } },
        'PUT /api/adminconsole/tasks/viewConfig': (request) => ({ body: request.body }),
        'GET /api/adminconsole/splash': { body: splash },
        'POST /api/adminconsole/splash': { body: {} },
        'GET /api/adminconsole/developer/status': {
            body: options.developerActive === true
                ? {
                    active: true,
                    activatedAt: options.developerActivatedAt !== undefined ? options.developerActivatedAt : 1798622400000,
                    deviceId: registration.deviceId,
                    serverUrl: 'https://license.example',
                    sshEnabled: false,
                    sshRunning: false,
                    rootPasswordSet: false,
                    sshKeyCount: 0
                }
                : { active: false }
        },
        'GET /api/adminconsole/setup/info': {
            body: {
                setupRequired,
                registrationAvailable,
                localMode: options.localMode === true,
                tosContainer: tos
            }
        },
        'GET /api/adminconsole/tos': { body: tos },
        'GET /api/adminconsole/customerInfo': { body: {} },
        'POST /api/adminconsole/customerInfo': { body: {} },
        'DELETE /api/adminconsole/customerInfo': { body: {} },
        'GET /api/adminconsole/restore/isBackupAvailable': { body: options.backupAvailable === true },
        'GET /api/adminconsole/devices': { body: options.devices || [] },
        'GET /api/adminconsole/users': { body: options.users || [] },
        'GET /api/adminconsole/userprofiles': { body: options.profiles || [] },
        'GET /api/adminconsole/trustedapps/all': { body: [] },
        'GET /api/adminconsole/trustedapps/id/0': {
            body: {
                id: 0,
                name: '',
                description: {},
                whitelistedDomainsIps: [],
                enabledPerDefault: false,
                hidden: false,
                enabled: false,
                modified: false
            }
        },
        'POST /api/adminconsole/trustedapps/id': { body: { id: 0, name: '', whitelistedDomainsIps: [] } },
        'PUT /api/adminconsole/trustedapps/id/0': { body: { id: 0, name: '', whitelistedDomainsIps: [] } },
        'PUT /api/adminconsole/trustedapps/enable': { body: {} },
        'GET /api/adminconsole/trusteddomains/onlyenabled': { body: [] },
        'GET /api/adminconsole/events': { body: [] },
        'GET /api/adminconsole/tasks/log': { body: {} },
        'GET /api/adminconsole/tasks/stats': { body: {} },
        'GET /api/adminconsole/diagnostics/report': {
            body: { jobId: null, profile: null, state: 'NOT_RUNNING' }
        },
        'POST /api/adminconsole/diagnostics/report': {
            status: 202,
            body: { jobId: 'job-default', profile: 'SHORT', state: 'RUNNING' }
        },
        'DELETE /api/adminconsole/diagnostics/report': { status: 204, body: undefined },
        'GET /api/adminconsole/dns/status': { body: true },
        'PUT /api/adminconsole/dns/status': (request) => ({ body: request.body }),
        'GET /api/adminconsole/dns/config/resolvers': {
            body: {
                defaultResolver: 'dhcp',
                dhcpNameServers: ['192.168.3.1'],
                customNameServers: []
            }
        },
        'PUT /api/adminconsole/dns/config/resolvers': (request) => ({ body: request.body }),
        'POST /api/adminconsole/dns/config/resolvers/test': { body: { reachable: true, responseTimeMs: 1 } },
        'GET /api/adminconsole/dns/config/records': { body: [] },
        'PUT /api/adminconsole/dns/config/records': (request) => ({ body: request.body }),
        'GET /api/adminconsole/dns/config/local-zones': { body: [] },
        'PUT /api/adminconsole/dns/config/local-zones': (request) => ({ body: request.body }),
        'POST /api/adminconsole/dns/config/local-zones/test': {
            body: {
                success: true,
                zone: 'fritz.box.',
                name: 'testgeraet.fritz.box.',
                type: 'A',
                rcode: 'NOERROR',
                rcodeValue: 0,
                status: 'ok',
                answers: [],
                latencyMs: 1,
                target: '192.168.1.1:53',
                protocol: 'udp',
                error: null
            }
        },
        'GET /api/adminconsole/dns/config/local-zones/stats': { body: [] },
        'GET /api/adminconsole/dns/config/local-zones/router': {
            body: {
                available: false,
                address: null,
                port: 53,
                error: 'LOCAL_ZONE_ROUTER_UNAVAILABLE: no DHCP router address is known'
            }
        },
        'GET /api/adminconsole/dns/stats?hours=24': { body: { nameServerStats: [] } },
        'GET /api/adminconsole/dns/cache/info': { body: {} },
        'DELETE /api/adminconsole/dns/cache': { body: {} },
        'GET /api/adminconsole/network': {
            body: {
                automatic: false,
                expertMode: true,
                ipAddress: '192.168.3.10',
                networkMask: '255.255.255.0',
                gateway: '192.168.3.1',
                dhcp: true,
                dhcpRangeFirst: '192.168.3.100',
                dhcpRangeLast: '192.168.3.200',
                dhcpLeaseTime: 86400
            }
        },
        'PUT /api/adminconsole/network': (request) => ({ body: request.body }),
        'GET /api/adminconsole/network/ip6': {
            body: {
                localAddresses: ['fe80::1'],
                globalAddresses: ['2001:db8::1'],
                routerAdvertisementsEnabled: false
            }
        },
        'PUT /api/adminconsole/network/ip6': (request) => ({ body: request.body }),
        'GET /api/adminconsole/network/dhcpservers': { body: ['192.168.3.1'] },
        'GET /api/adminconsole/network/dhcpstate': { body: false },
        'GET /api/featuretoggle/ip6': { body: false },
        'GET /api/adminconsole/ssl/status': { body: true },
        'POST /api/adminconsole/ssl/status': { body: {} },
        'GET /api/adminconsole/ssl/status/renewal': {
            body: {
                renewalCertificateAvailable: false,
                caRenewWeeks: 4,
                currentCertificate: {
                    distinguishedName: { commonName: 'eBlocker CA' },
                    notBefore: '2026-01-01T00:00:00Z',
                    notAfter: '2027-01-01T00:00:00Z'
                }
            }
        },
        'GET /api/adminconsole/ssl/certs/status': { body: true },
        'GET /api/adminconsole/ssl/rootca': {
            body: { distinguishedName: { commonName: 'eBlocker CA' }, notBefore: '2026-01-01T00:00:00Z', notAfter: '2027-01-01T00:00:00Z' }
        },
        'GET /api/adminconsole/ssl/rootca/options': { body: { keyLength: 4096, validDays: 365, signatureAlgorithm: 'SHA256withRSA' } },
        'GET /api/adminconsole/ssl/errors': { body: { domains: {}, modules: {} } },
        'DELETE /api/adminconsole/ssl/errors': { body: {} },
        'GET /api/adminconsole/ssl/errors/recording': { body: { enabled: false } },
        'PUT /api/adminconsole/ssl/errors/recording': (request) => ({ body: request.body }),
        'GET /api/adminconsole/ssl/whitelist': { body: [] },
        'POST /api/adminconsole/ssl/whitelist': (request) => ({ body: request.body }),
        'GET /api/adminconsole/ata/status': { body: false },
        'POST /api/adminconsole/ata/status': (request) => ({ body: request.body }),
        'GET /api/adminconsole/openvpn/status': {
            body: { isRunning: false, isFirstStart: false, host: 'test.eblocker.org', mappedPort: 1194, portForwardingMode: 'AUTO', externalAddressType: 'EBLOCKER_DYN_DNS' }
        },
        'POST /api/adminconsole/openvpn/status': (request) => ({ body: request.body }),
        'DELETE /api/adminconsole/openvpn/status': { body: {} },
        'GET /api/adminconsole/openvpn/certificates': { body: [] },
        'GET /api/adminconsole/openvpn/test': { body: { state: 'SUCCESS' } },
        'POST /api/adminconsole/openvpn/test': { body: {} },
        'DELETE /api/adminconsole/openvpn/test': { body: {} },
        'POST /api/adminconsole/openvpn/dns': { body: true },
        'PUT /api/adminconsole/openvpn/privateNetworkAccess/1': (request) => ({ body: request.body }),
        'GET /api/adminconsole/updates/status': {
            body: {
                updating: false,
                recovering: false,
                checking: false,
                updatesAvailable: false,
                automaticUpdatesActivated: true,
                automaticUpdatesAllowed: true,
                projectVersion: '4.1.2',
                listsPacketVersion: '20261218000000',
                updateablePackages: [],
                updateProgress: [],
                lastAutomaticUpdate: '2026-12-18T03:00:00Z',
                nextAutomaticUpdate: '2026-12-19T03:00:00Z',
                beginHour: 3,
                beginMin: 0,
                endHour: 5,
                endMin: 0
            }
        },
        'POST /api/adminconsole/updates/status': (request) => ({ body: request.body }),
        'GET /api/adminconsole/updates/autoupdate': { body: {} },
        'POST /api/adminconsole/updates/automaticUpdatesStatus': { body: {} },
        'POST /api/adminconsole/updates/automaticUpdatesConfig': { body: {} },
        'GET /api/adminconsole/updates/check': { body: {} },
        'GET /api/adminconsole/doctor/diagnosis': { body: [] },
        'GET /api/adminconsole/tor/countries': { body: [] },
        'GET /api/adminconsole/tor/countries/selected': { body: [] },
        'PUT /api/adminconsole/tor/countries/selected': { body: {} },
        'GET /api/adminconsole/tor/config/1': { body: {} },
        'PUT /api/adminconsole/tor/config/1': { body: {} },
        'GET /api/adminconsole/tor/device/showwarnings': { body: false },
        'POST /api/adminconsole/tor/device/showwarnings': { body: {} },
        'PUT /api/adminconsole/tor/newidentity': { body: {} },
        'GET /api/adminconsole/vpn/profiles': { body: [] },
        'POST /api/adminconsole/vpn/profile': (request) => ({ body: { id: 1, ...(request.body as object || {}) } }),
        'GET /api/adminconsole/vpn/profile/1': { body: { id: 1, name: 'Test VPN', description: 'VPN' } },
        'PUT /api/adminconsole/vpn/profile/1': (request) => ({ body: request.body }),
        'DELETE /api/adminconsole/vpn/profile/1': { body: {} },
        'GET /api/adminconsole/vpn/profile/1/config': { body: {} },
        'GET /api/adminconsole/vpn/profile/1/status': { body: { active: false } },
        'PUT /api/adminconsole/vpn/profile/1/status': { body: {} },
        'GET /api/adminconsole/vpn/profile/1/status/1': { body: { active: false } },
        'PUT /api/adminconsole/vpn/profile/1/status/1': { body: {} },
        'GET /api/adminconsole/vpn/profile/status/1': { body: { up: false } },
        'GET /api/adminconsole/vpn/profile/status/device/1': { body: { up: false } },
        'GET /api/adminconsole/devices/1': { body: { id: 1, name: 'Laptop', ipAddresses: ['192.168.3.50'] } },
        'GET /api/adminconsole/device/pause?deviceId=1': { body: { pausing: 0, pausingAllowed: true } },
        'PUT /api/adminconsole/device/pause?deviceId=1': (request) => ({ body: request.body }),
        'GET /api/adminconsole/useragent/list': { body: ['Off', 'Chrome'] },
        'GET /api/adminconsole/useragent/cloaked?deviceId=1&userId=1': { body: { agentName: 'Off' } },
        'GET /api/adminconsole/captiveportal': { body: { captivePortalResponderEnabled: false } },
        'PUT /api/adminconsole/captiveportal': { body: {} },
        'GET /api/adminconsole/compressionmode': { body: 'OFF' },
        'PUT /api/adminconsole/compressionmode': { body: {} },
        'GET /api/adminconsole/dnt': { body: { dntHeaderEnabled: false } },
        'PUT /api/adminconsole/dnt': { body: {} },
        'GET /api/adminconsole/referrer': { body: { httpRemovingEnabled: false } },
        'PUT /api/adminconsole/referrer': { body: {} },
        'GET /api/adminconsole/webrtc': { body: { webRTCBlockEnabled: false } },
        'PUT /api/adminconsole/webrtc': { body: {} },
        'GET /api/adminconsole/https-shield/content-blocker': { body: { mode: 'OFF' } },
        'PUT /api/adminconsole/https-shield/content-blocker': (request) => ({ body: request.body }),
        'GET /api/adminconsole/https-shield/media-adblock': { body: { enabled: false } },
        'PUT /api/adminconsole/https-shield/media-adblock': (request) => ({ body: request.body }),
        'GET /api/adminconsole/https-shield/download-protection': { body: { mode: 'OFF' } },
        'PUT /api/adminconsole/https-shield/download-protection': (request) => ({ body: request.body }),
        'GET /api/adminconsole/https-shield/virustotal-key': { body: { configured: false, source: 'NONE' } },
        'PUT /api/adminconsole/https-shield/virustotal-key': { body: { configured: true, source: 'UI' } },
        'DELETE /api/adminconsole/https-shield/virustotal-key': { body: { configured: false, source: 'NONE' } },
        'GET /api/blockers/': { body: [] },
        'GET /api/adminconsole/filterlists': { body: [] },
        'GET /api/adminconsole/filterlists/meta': { body: {} },
        'GET /api/adminconsole/recorder': { body: {} },
        'POST /api/adminconsole/recorder': { body: {} },
        'DELETE /api/adminconsole/recorder': { body: {} },
        'GET /api/adminconsole/recorder/results': { body: [] },
        'GET /api/adminconsole/recorder/whatifmode': { body: { mode: false } },
        'PUT /api/adminconsole/recorder/whatifmode': { body: {} },
        'GET /api/adminconsole/recording/status': { body: false },
        'GET /api/adminconsole/recording/result': { body: [] },
        'GET /api/adminconsole/stats/total?type=dns': { body: {} },
        'GET /api/adminconsole/stats/total?type=pattern': { body: {} },
        'GET /api/adminconsole/timezone/continents': { body: ['Europe'] },
        'PUT /api/adminconsole/timezone/continent/countries': { body: ['Berlin'] },
        'GET /api/configbackup/mountedPartition': { body: null },
        'POST /api/configbackup/export': { body: { fileReference: 'backup-1' } },
        'POST /api/configbackup/verify': { body: { warnings: [] } },
        'POST /api/configbackup/import': { body: {} },
        'POST /api/configbackup/partitionStatus': { body: { attached: false } },
        'POST /api/configbackup/writeToDisk': { body: {} },
        'PUT /api/configbackup/upload': { body: {} }
    };
    return { ...routes, ...(options.extraRoutes || {}) };
}

const ARRAY_PATHS = [
    '/api/adminconsole/devices',
    '/api/adminconsole/users',
    '/api/adminconsole/userprofiles',
    '/api/adminconsole/events',
    '/api/adminconsole/filterlists',
    '/api/adminconsole/trustedapps/all',
    '/api/adminconsole/trusteddomains/onlyenabled',
    '/api/adminconsole/events',
    '/api/adminconsole/openvpn/certificates',
    '/api/adminconsole/recorder/results',
    '/api/adminconsole/tor/countries',
    '/api/adminconsole/tor/countries/selected',
    '/api/adminconsole/vpn/profiles',
    '/api/adminconsole/dns/config/records',
    '/api/adminconsole/dns/config/local-zones',
    '/api/adminconsole/dns/config/local-zones/stats',
    '/api/adminconsole/useragent/list',
    '/api/adminconsole/doctor/diagnosis',
    '/api/adminconsole/ssl/whitelist'
];

export function settingsFallback(request: { method: string; url: string }): MockResponseSpec {
    const path = request.url.split('?')[0];
    if (request.method === 'POST' && path === '/api/adminconsole/dns/config/resolvers/test') {
        return { body: { reachable: true, responseTimeMs: 1 } };
    }
    if (request.method === 'POST' && path === '/api/adminconsole/dns/config/local-zones/test') {
        return {
            body: {
                success: true,
                zone: 'fritz.box.',
                name: 'testgeraet.fritz.box.',
                type: 'A',
                rcode: 'NOERROR',
                rcodeValue: 0,
                status: 'ok',
                answers: [],
                latencyMs: 1,
                target: '192.168.1.1:53',
                protocol: 'udp',
                error: null
            }
        };
    }
    if (path === '/api/adminconsole/dns/config/local-zones/router') {
        return {
            body: {
                available: false,
                address: null,
                port: 53,
                error: 'LOCAL_ZONE_ROUTER_UNAVAILABLE: no DHCP router address is known'
            }
        };
    }
    if (request.method !== 'GET' && request.method !== 'HEAD') {
        return { body: {} };
    }
    if (ARRAY_PATHS.indexOf(path) > -1 || path.startsWith('/api/blockers/')) {
        return { body: [] };
    }
    if (path.startsWith('/api/adminconsole/filterlists/') && path.endsWith('/domains')) {
        return { body: [] };
    }
    if (path === '/api/adminconsole/ssl/errors') {
        return { body: { domains: {}, modules: {} } };
    }
    if (path === '/api/adminconsole/ssl/status') {
        return { body: true };
    }
    if (path === '/api/adminconsole/systemstatus/parameters') {
        return { body: {} };
    }
    if (path === '/api/adminconsole/dns/status') {
        return { body: true };
    }
    if (path === '/api/adminconsole/dns/config/resolvers') {
        return { body: { defaultResolver: 'dhcp', dhcpNameServers: ['192.168.3.1'], customNameServers: [] } };
    }
    if (path === '/api/adminconsole/network') {
        return {
            body: {
                automatic: false,
                expertMode: true,
                ipAddress: '192.168.3.10',
                networkMask: '255.255.255.0',
                gateway: '192.168.3.1',
                dhcp: true,
                dhcpRangeFirst: '192.168.3.100',
                dhcpRangeLast: '192.168.3.200',
                dhcpLeaseTime: 86400
            }
        };
    }
    if (path === '/api/adminconsole/network/ip6') {
        return {
            body: {
                localAddresses: ['fe80::1'],
                globalAddresses: ['2001:db8::1'],
                routerAdvertisementsEnabled: false
            }
        };
    }
    if (path === '/api/adminconsole/network/dhcpservers') {
        return { body: ['192.168.3.1'] };
    }
    if (path === '/api/adminconsole/network/dhcpstate') {
        return { body: false };
    }
    if (path === '/api/adminconsole/openvpn/status') {
        return {
            body: {
                isRunning: false,
                isFirstStart: false,
                host: 'test.eblocker.org',
                mappedPort: 1194,
                portForwardingMode: 'AUTO',
                externalAddressType: 'EBLOCKER_DYN_DNS'
            }
        };
    }
    if (path === '/api/adminconsole/updates/status') {
        return {
            body: {
                updating: false,
                recovering: false,
                checking: false,
                updatesAvailable: false,
                automaticUpdatesActivated: true,
                automaticUpdatesAllowed: true,
                projectVersion: '4.1.2',
                listsPacketVersion: '20261218000000',
                updateablePackages: [],
                updateProgress: [],
                beginHour: 3,
                beginMin: 0,
                endHour: 5,
                endMin: 0
            }
        };
    }
    if (path === '/api/adminconsole/tasks/viewConfig') {
        return { body: { enabled: true, hiddenColumns: [] } };
    }
    if (path === '/api/adminconsole/tasks/log' || path === '/api/adminconsole/tasks/stats') {
        return { body: {} };
    }
    if (path === '/api/adminconsole/ssl/status/renewal') {
        return {
            body: {
                renewalCertificateAvailable: false,
                caRenewWeeks: 4,
                currentCertificate: {
                    distinguishedName: { commonName: 'eBlocker CA' },
                    notBefore: '2026-01-01T00:00:00Z',
                    notAfter: '2027-01-01T00:00:00Z'
                }
            }
        };
    }
    if (path === '/api/adminconsole/ssl/certs/status') {
        return { body: true };
    }
    if (path === '/api/adminconsole/ssl/rootca') {
        return { body: { distinguishedName: { commonName: 'eBlocker CA' }, notBefore: '2026-01-01T00:00:00Z', notAfter: '2027-01-01T00:00:00Z' } };
    }
    if (path === '/api/adminconsole/ssl/rootca/options') {
        return { body: { keyLength: 4096, validDays: 365, signatureAlgorithm: 'SHA256withRSA' } };
    }
    if (path === '/api/adminconsole/ssl/errors/recording') {
        return { body: { enabled: false } };
    }
    if (path === '/api/adminconsole/ata/status') {
        return { body: false };
    }
    if (path === '/api/adminconsole/dns/stats') {
        return { body: { nameServerStats: [] } };
    }
    if (path === '/api/featuretoggle/ip6') {
        return { body: false };
    }
    if (path === '/api/adminconsole/timezone/continents') {
        return { body: ['Europe'] };
    }
    if (path === '/api/adminconsole/diagnostics/report') {
        return { body: 'NOT_RUNNING' };
    }
    if (path === '/api/adminconsole/device/pause') {
        return { body: { pausing: 0, pausingAllowed: true } };
    }
    if (path === '/api/adminconsole/recorder/whatifmode') {
        return { body: { mode: false } };
    }
    if (path === '/api/adminconsole/recording/status') {
        return { body: false };
    }
    if (path === '/api/adminconsole/recorder/results') {
        return { body: [] };
    }
    if (path === '/api/adminconsole/captiveportal') {
        return { body: { captivePortalResponderEnabled: false } };
    }
    if (path === '/api/adminconsole/compressionmode') {
        return { body: 'OFF' };
    }
    if (path === '/api/adminconsole/dnt') {
        return { body: { dntHeaderEnabled: false } };
    }
    if (path === '/api/adminconsole/referrer') {
        return { body: { httpRemovingEnabled: false } };
    }
    if (path === '/api/adminconsole/webrtc') {
        return { body: { webRTCBlockEnabled: false } };
    }
    if (path === '/api/adminconsole/https-shield/content-blocker') {
        return { body: { mode: 'OFF' } };
    }
    if (path === '/api/adminconsole/https-shield/media-adblock') {
        return { body: { enabled: false } };
    }
    if (path === '/api/adminconsole/https-shield/download-protection') {
        return { body: { mode: 'OFF' } };
    }
    if (path === '/api/adminconsole/https-shield/virustotal-key') {
        return { body: { configured: false, source: 'NONE' } };
    }
    if (path === '/api/configbackup/mountedPartition') {
        return { body: null };
    }
    if (path === '/api/adminconsole/vpn/profiles' || path.startsWith('/api/adminconsole/vpn/profile/status')) {
        return { body: [] };
    }
    return { body: {} };
}

export function makeSettingsMock(options: SettingsRouteOptions = {}): MockFetch {
    return createMockFetch(makeSettingsRoutes(options), settingsFallback);
}

export async function settleSettings(rounds: number = 160): Promise<void> {
    await settle(rounds);
    await nextTick();
}

export function findButton(wrapper: VueWrapper, label: string) {
    const button = wrapper.findAll('button, a').find((candidate) => candidate.text().trim().includes(label));
    if (!button) {
        throw new Error('Button not found: ' + label);
    }
    return button;
}

export function findButtonExact(wrapper: VueWrapper, label: string) {
    const button = wrapper.findAll('button, a').find((candidate) => candidate.text().trim() === label);
    if (!button) {
        throw new Error('Button not found (exact): ' + label);
    }
    return button;
}
