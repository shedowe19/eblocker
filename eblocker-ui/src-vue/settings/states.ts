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

/*
 * Route/state table migrated from src/settings/app/_bootstrap/_configs/routeConfig.js.
 * State names, hash URLs, query parameters, navigation metadata, license
 * requirements and redirects mirror the AngularJS UI-Router configuration.
 */
export const STATES = {
    ACTIVATION: 'activation',
    ACTIVATION_FINISH: 'activationfinish',
    AUTH: 'auth',
    BLACKLIST: 'blacklists',
    BOOTING: 'booting',
    DEFAULT: 'default',
    DEVELOPER: 'developer',
    DEVELOPER_CONSOLE: 'developerconsole',
    DEVICES: 'devices',
    DEVICES_STATE: 'devicesstate',
    DNS: 'dns',
    DNS_SERVER_LIST: 'dnsserver',
    DNS_SECURE_LIST: 'dnssecserver',
    DNS_DOT_LIST: 'dnsdotserver',
    DNS_DOH_LIST: 'dnsdohserver',
    DOCTOR: 'doctor',
    EXPIRED: 'expired',
    FACTORY_RESET_SCREEN: 'factoryResetScreen',
    FILTER: 'filterstate',
    FILTER_DETAILS: 'filterdetails',
    FILTER_OVERVIEW: 'filteroverview',
    FILTER_ANALYSIS: 'filteranalysis',
    HOME: 'home',
    HTTPS: 'https',
    HTTPS_SHIELD: 'httpsShield',
    LEGAL: 'legal',
    LICENSE: 'license',
    LOGIN: 'login',
    LOGOUT: 'logout',
    MAIN: 'main',
    NETWORK: 'network',
    NETWORK_WIZARD: 'networkassistent',
    NOT_LICENSED: 'nolicense',
    OPEN_SOURCE_LICENSES: 'openSourceLicenses',
    OPEN_SOURCE_LICENSES_CCPP: 'openSourceLicensesCCPP',
    OPEN_SOURCE_LICENSES_DEBIAN: 'openSourceLicensesDebian',
    OPEN_SOURCE_LICENSES_JAVA: 'openSourceLicensesJava',
    OPEN_SOURCE_LICENSES_JAVASCRIPT: 'openSourceLicensesJavascript',
    OPEN_SOURCE_LICENSES_RUBY: 'openSourceLicensesRuby',
    PARENT: 'app',
    PRINT: 'print',
    RESET_PASSWORD: 'resetpassword',
    RESTORE_FROM_BACKUP: 'restoreFromBackup',
    SET_PASSWORD: 'adminpassword',
    SHUTDOWN: 'shutdown',
    SPLASH: 'splashscreen',
    SSL_ERROR_RECORDING: 'sslfails',
    SSL_EXCEPTIONS: 'sslexceptions',
    STAND_BY: 'standby',
    SYSTEM_PENDING: 'systempending',
    TRUSTED_APPS: 'trustedapps',
    TRUSTED_DOMAIN: 'trusteddomains',
    UPDATING: 'updating',
    USERS: 'users',
    USER_DETAILS: 'userdetails',
    USER_PROFILES: 'userprofiles',
    VPN_CONNECT: 'vpnconnect',
    VPN_HOME: 'mobile',
    VPN_HOME_STATE: 'mobilestate',
    VPN_HOME_WIZARD: 'vpnhomeassistent',
    WHITELIST: 'whitelists'
} as const;

export type LicenseKey = 'WOL' | 'BAS' | 'PRO' | 'FAM';

export interface StateDef {
    name: string;
    parent?: string;
    url?: string;
    redirectTo?: string;
    component?: string;
    translationKey?: string;
    requiredLicense?: LicenseKey;
    showInNavbar?: boolean;
    iconUrl?: string;
    navbarOrder?: number;
    separator?: boolean;
    tabOrder?: number;
    ignoreTab?: boolean;
    hide?: boolean;
    allowActive?: boolean;
    ignoreHook?: boolean;
    disableWhenNoSsl?: boolean;
    disabledWhenNoDns?: boolean;
    disabledWhenNotCustom?: boolean;
    showWarningWhenSuggestions?: boolean;
    abstract?: boolean;
}

function req(license: LicenseKey): LicenseKey {
    return license;
}

const stateDefs: StateDef[] = [
    {
        name: STATES.PARENT,
        url: '/',
        component: 'shell',
        ignoreHook: true
    },
    {
        name: STATES.MAIN,
        parent: STATES.PARENT,
        component: 'main',
        abstract: true
    },
    {
        name: STATES.DEFAULT,
        parent: STATES.MAIN,
        requiredLicense: req('WOL')
    },

    // Home
    {
        name: STATES.HOME,
        parent: STATES.MAIN,
        redirectTo: 'license',
        url: 'home',
        showInNavbar: true,
        iconUrl: '/img/icons/eblocker.svg',
        navbarOrder: 1,
        requiredLicense: req('WOL'),
        translationKey: 'ADMINCONSOLE.HOME.LABEL',
        component: 'home'
    },
    {
        name: 'license',
        url: '/license',
        parent: STATES.HOME,
        tabOrder: 1,
        requiredLicense: req('WOL'),
        translationKey: 'ADMINCONSOLE.LICENSE.LABEL',
        component: 'license'
    },
    {
        name: 'update',
        url: '/update',
        parent: STATES.HOME,
        tabOrder: 2,
        requiredLicense: req('WOL'),
        translationKey: 'ADMINCONSOLE.UPDATE.LABEL',
        component: 'update'
    },
    {
        name: 'about',
        url: '/about',
        parent: STATES.HOME,
        tabOrder: 3,
        requiredLicense: req('WOL'),
        translationKey: 'ADMINCONSOLE.ABOUT.LABEL',
        component: 'about'
    },
    {
        name: 'legal',
        url: '/legal',
        parent: STATES.HOME,
        tabOrder: 4,
        requiredLicense: req('WOL'),
        translationKey: 'ADMINCONSOLE.LEGAL.LABEL',
        component: 'legal'
    },

    // Parental control
    {
        name: 'parentalcontrol',
        parent: STATES.MAIN,
        redirectTo: 'parentalcontrolstate',
        url: 'parentalcontrol',
        showInNavbar: true,
        iconUrl: '/img/icons/icons8-teddy-bear.svg',
        navbarOrder: 3,
        requiredLicense: req('FAM'),
        translationKey: 'ADMINCONSOLE.PARENTAL_CONTROL.LABEL'
    },
    {
        name: 'parentalcontrolstate',
        parent: 'parentalcontrol',
        redirectTo: 'users',
        requiredLicense: req('FAM'),
        component: 'parentalControlTabs'
    },
    {
        name: 'users',
        url: '/users/:id',
        parent: 'parentalcontrolstate',
        tabOrder: 1,
        requiredLicense: req('FAM'),
        translationKey: 'ADMINCONSOLE.USERS.LABEL',
        component: 'users'
    },
    {
        name: STATES.USER_DETAILS,
        url: '/users/details',
        parent: 'parentalcontrol',
        ignoreTab: true,
        requiredLicense: req('FAM'),
        component: 'userDetails'
    },
    {
        name: 'blacklists',
        url: '/blacklists/:id',
        parent: 'parentalcontrolstate',
        tabOrder: 3,
        requiredLicense: req('FAM'),
        translationKey: 'ADMINCONSOLE.BLACKLISTS.LABEL',
        component: 'blacklists'
    },
    {
        name: 'whitelists',
        url: '/whitelists/:id',
        parent: 'parentalcontrolstate',
        tabOrder: 4,
        requiredLicense: req('FAM'),
        translationKey: 'ADMINCONSOLE.WHITELISTS.LABEL',
        component: 'whitelists'
    },
    {
        name: 'blacklistdetails',
        url: '/blacklists/details',
        parent: 'parentalcontrol',
        ignoreTab: true,
        requiredLicense: req('FAM'),
        component: 'blacklistDetails'
    },
    {
        name: 'whitelistdetails',
        url: '/whitelists/details',
        parent: 'parentalcontrol',
        ignoreTab: true,
        requiredLicense: req('FAM'),
        component: 'whitelistDetails'
    },

    // Devices
    {
        name: 'devices',
        parent: STATES.MAIN,
        url: 'devices',
        redirectTo: 'devicesstate',
        showInNavbar: true,
        iconUrl: '/img/icons/ic_devices_black.svg',
        navbarOrder: 2,
        separator: true,
        requiredLicense: req('WOL'),
        translationKey: 'ADMINCONSOLE.DEVICES.LABEL'
    },
    {
        name: 'devicesstate',
        parent: 'devices',
        redirectTo: 'deviceslist',
        requiredLicense: req('WOL'),
        component: 'devicesTabs'
    },
    {
        name: 'deviceslist',
        url: '/list/:id',
        parent: 'devicesstate',
        tabOrder: 1,
        requiredLicense: req('WOL'),
        translationKey: 'ADMINCONSOLE.DEVICES_LIST.LABEL',
        component: 'devicesList'
    },
    {
        name: 'devicesdiscovery',
        url: '/discovery',
        parent: 'devicesstate',
        tabOrder: 2,
        requiredLicense: req('WOL'),
        translationKey: 'ADMINCONSOLE.DEVICES_DISCOVERY.LABEL',
        component: 'devicesDiscovery'
    },
    {
        name: 'devicedetails',
        url: '/details',
        parent: 'devices',
        requiredLicense: req('WOL'),
        component: 'devicesDetails'
    },

    // HTTPS / SSL
    {
        name: STATES.HTTPS,
        parent: STATES.MAIN,
        redirectTo: 'sslstate',
        url: 'https',
        showInNavbar: true,
        iconUrl: '/img/icons/ic_lock_outline_black.svg',
        navbarOrder: 8,
        requiredLicense: req('PRO'),
        translationKey: 'ADMINCONSOLE.SSL.LABEL'
    },
    {
        name: 'sslstate',
        parent: STATES.HTTPS,
        redirectTo: 'sslstatus',
        requiredLicense: req('PRO'),
        component: 'sslTabs'
    },
    {
        name: 'sslstatus',
        url: '/status',
        parent: 'sslstate',
        tabOrder: 1,
        requiredLicense: req('PRO'),
        translationKey: 'ADMINCONSOLE.SSL_STATUS.LABEL',
        component: 'sslStatus'
    },
    {
        name: 'sslcertificate',
        url: '/certificate',
        parent: 'sslstate',
        tabOrder: 2,
        disableWhenNoSsl: true,
        requiredLicense: req('PRO'),
        translationKey: 'ADMINCONSOLE.SSL_CERTIFICATE.LABEL',
        component: 'sslCertificate'
    },
    {
        name: 'sslfails',
        url: '/fails',
        parent: 'sslstate',
        tabOrder: 3,
        disableWhenNoSsl: true,
        showWarningWhenSuggestions: true,
        requiredLicense: req('PRO'),
        translationKey: 'ADMINCONSOLE.SSL_FAILS.LABEL',
        component: 'sslFails'
    },
    {
        name: STATES.SSL_EXCEPTIONS,
        url: '/exceptions',
        parent: 'sslstate',
        tabOrder: 4,
        disableWhenNoSsl: true,
        requiredLicense: req('PRO'),
        translationKey: 'ADMINCONSOLE.SSL_EXCEPTIONS.LABEL',
        component: 'sslExceptions'
    },
    {
        name: 'trustedapps',
        url: '/trustedapps/:id',
        parent: 'sslstate',
        tabOrder: 5,
        disableWhenNoSsl: true,
        requiredLicense: req('PRO'),
        translationKey: 'ADMINCONSOLE.TRUSTED_APPS.LABEL',
        component: 'trustedApps'
    },
    {
        name: 'trustedappsdetails',
        url: '/details',
        parent: STATES.HTTPS,
        requiredLicense: req('PRO'),
        component: 'trustedAppsDetails'
    },
    {
        name: 'trusteddomains',
        url: '/trusteddomains',
        parent: 'sslstate',
        tabOrder: 6,
        disableWhenNoSsl: true,
        requiredLicense: req('PRO'),
        translationKey: 'ADMINCONSOLE.TRUSTED_DOMAINS.LABEL',
        component: 'trustedDomains'
    },
    {
        name: 'manualrecording',
        url: '/manualrecording',
        parent: 'sslstate',
        tabOrder: 7,
        disableWhenNoSsl: true,
        requiredLicense: req('PRO'),
        translationKey: 'ADMINCONSOLE.MANUAL_RECORDING.LABEL',
        component: 'manualRecording'
    },
    {
        name: STATES.HTTPS_SHIELD,
        url: '/shield',
        parent: 'sslstate',
        tabOrder: 8,
        requiredLicense: req('PRO'),
        translationKey: 'ADMINCONSOLE.HTTPS_SHIELD.LABEL',
        component: 'httpsShield'
    },

    // Anonymization
    {
        name: 'anonymization',
        parent: STATES.MAIN,
        redirectTo: 'anonymizationstate',
        url: 'anonymization',
        showInNavbar: true,
        iconUrl: '/img/icons/ic_security.svg',
        navbarOrder: 4,
        requiredLicense: req('BAS'),
        translationKey: 'ADMINCONSOLE.IP_ANON.LABEL'
    },
    {
        name: 'anonymizationstate',
        parent: 'anonymization',
        redirectTo: 'tor',
        requiredLicense: req('BAS'),
        component: 'ipAnonTabs'
    },
    {
        name: 'tor',
        url: '/tor',
        parent: 'anonymizationstate',
        tabOrder: 1,
        requiredLicense: req('BAS'),
        translationKey: 'ADMINCONSOLE.TOR.LABEL',
        component: 'tor'
    },
    {
        name: 'vpnconnect',
        url: '/vpn/:id',
        parent: 'anonymizationstate',
        tabOrder: 2,
        requiredLicense: req('BAS'),
        translationKey: 'ADMINCONSOLE.VPN_CONNECT.LABEL',
        component: 'vpnConnect'
    },
    {
        name: 'vpnconnectdetails',
        url: '/vpn/details',
        parent: 'anonymization',
        requiredLicense: req('BAS'),
        component: 'vpnConnectDetails'
    },

    // DNS
    {
        name: 'dns',
        parent: STATES.MAIN,
        redirectTo: 'dnsstate',
        url: 'dns',
        showInNavbar: true,
        iconUrl: '/img/icons/ic_dns_black.svg',
        navbarOrder: 7,
        requiredLicense: req('BAS'),
        translationKey: 'ADMINCONSOLE.DNS.LABEL'
    },
    {
        name: 'dnsstate',
        parent: 'dns',
        redirectTo: 'dnsstatus',
        requiredLicense: req('BAS'),
        component: 'dnsTabs'
    },
    {
        name: 'dnsstatus',
        url: '/status',
        parent: 'dnsstate',
        tabOrder: 1,
        requiredLicense: req('BAS'),
        translationKey: 'ADMINCONSOLE.DNS_STATUS.LABEL',
        component: 'dnsStatus'
    },
    {
        name: 'dnsserver',
        url: '/server',
        parent: 'dnsstate',
        disabledWhenNoDns: true,
        disabledWhenNotCustom: true,
        tabOrder: 2,
        requiredLicense: req('BAS'),
        translationKey: 'ADMINCONSOLE.DNS_SERVER.LABEL',
        component: 'dnsServer'
    },
    {
        name: STATES.DNS_SECURE_LIST,
        url: '/dnssecserver',
        parent: 'dnsstate',
        disabledWhenNoDns: true,
        tabOrder: 3,
        requiredLicense: req('BAS'),
        translationKey: 'ADMINCONSOLE.DNS_SERVER.LABEL_DNSSEC',
        component: 'dnsServer'
    },
    {
        name: STATES.DNS_DOT_LIST,
        url: '/dotserver',
        parent: 'dnsstate',
        disabledWhenNoDns: true,
        tabOrder: 4,
        requiredLicense: req('BAS'),
        translationKey: 'ADMINCONSOLE.DNS_SERVER.LABEL_DOT',
        component: 'dnsServer'
    },
    {
        name: STATES.DNS_DOH_LIST,
        url: '/dohserver',
        parent: 'dnsstate',
        disabledWhenNoDns: true,
        tabOrder: 5,
        requiredLicense: req('BAS'),
        translationKey: 'ADMINCONSOLE.DNS_SERVER.LABEL_DOH',
        component: 'dnsServer'
    },
    {
        name: 'dnslocal',
        url: '/local',
        parent: 'dnsstate',
        disabledWhenNoDns: true,
        tabOrder: 6,
        requiredLicense: req('BAS'),
        translationKey: 'ADMINCONSOLE.DNS_LOCAL.LABEL',
        component: 'dnsLocal'
    },
    {
        name: 'dnslocalzones',
        url: '/localzones',
        parent: 'dnsstate',
        disabledWhenNoDns: true,
        tabOrder: 7,
        requiredLicense: req('BAS'),
        translationKey: 'ADMINCONSOLE.DNS_LOCAL_ZONES.LABEL',
        component: 'dnsLocalZones'
    },

    // Filter
    {
        name: 'filter',
        parent: STATES.MAIN,
        redirectTo: 'filterstate',
        url: 'filter',
        showInNavbar: true,
        iconUrl: '/img/icons/eblocker-blocked-24px-2.svg',
        navbarOrder: 6,
        requiredLicense: req('PRO'),
        translationKey: 'ADMINCONSOLE.FILTER.LABEL'
    },
    {
        name: 'filterstate',
        parent: 'filter',
        redirectTo: 'filteroverview',
        requiredLicense: req('PRO'),
        component: 'filterTabs'
    },
    {
        name: 'filteroverview',
        url: '/overview/:id',
        parent: 'filterstate',
        tabOrder: 1,
        requiredLicense: req('PRO'),
        translationKey: 'ADMINCONSOLE.FILTER_OVERVIEW.LABEL',
        component: 'filterOverview'
    },
    {
        name: STATES.FILTER_DETAILS,
        url: '/details',
        parent: 'filter',
        ignoreTab: true,
        requiredLicense: req('PRO'),
        component: 'filterDetails'
    },
    {
        name: 'advancedsettings',
        url: '/advanced',
        parent: 'filterstate',
        tabOrder: 2,
        requiredLicense: req('PRO'),
        translationKey: 'ADMINCONSOLE.ADVANCED_FILTER_SETTINGS.LABEL',
        component: 'advancedSettings'
    },
    {
        name: 'filteranalysis',
        url: '/analysis',
        parent: 'filterstate',
        tabOrder: 3,
        requiredLicense: req('PRO'),
        translationKey: 'ADMINCONSOLE.FILTER_ANALYSIS.LABEL',
        component: 'filterAnalysis'
    },
    {
        name: 'analysisdetails',
        url: '/analysis/details',
        parent: 'filter',
        ignoreTab: true,
        requiredLicense: req('PRO'),
        component: 'analysisDetails'
    },

    // System
    {
        name: 'system',
        parent: STATES.MAIN,
        redirectTo: 'timeandlanguage',
        url: 'system',
        showInNavbar: true,
        iconUrl: '/img/icons/ic_settings.svg',
        navbarOrder: 9,
        requiredLicense: req('WOL'),
        translationKey: 'ADMINCONSOLE.SYSTEM.LABEL',
        component: 'systemTabs'
    },
    {
        name: 'adminpassword',
        url: '/adminpassword',
        parent: 'system',
        tabOrder: 2,
        requiredLicense: req('WOL'),
        translationKey: 'ADMINCONSOLE.ADMIN_PASSWORD.LABEL',
        component: 'adminPassword'
    },
    {
        name: 'diagnostics',
        url: '/diagnostics',
        parent: 'system',
        tabOrder: 6,
        requiredLicense: req('WOL'),
        translationKey: 'ADMINCONSOLE.DIAGNOSTICS.LABEL',
        component: 'diagnostics'
    },
    {
        name: 'events',
        url: '/events',
        parent: 'system',
        tabOrder: 4,
        requiredLicense: req('WOL'),
        translationKey: 'ADMINCONSOLE.EVENTS.LABEL',
        component: 'events'
    },
    {
        name: 'backup',
        url: '/backup',
        parent: 'system',
        tabOrder: 7,
        requiredLicense: req('WOL'),
        translationKey: 'ADMINCONSOLE.BACKUP.LABEL',
        component: 'backup'
    },
    {
        name: 'reset',
        url: '/reset',
        parent: 'system',
        tabOrder: 8,
        requiredLicense: req('WOL'),
        translationKey: 'ADMINCONSOLE.RESET.LABEL',
        component: 'reset'
    },
    {
        name: 'status',
        url: '/status',
        parent: 'system',
        tabOrder: 2,
        requiredLicense: req('WOL'),
        translationKey: 'ADMINCONSOLE.STATUS.LABEL',
        component: 'status'
    },
    {
        name: 'tasks',
        url: '/tasks',
        parent: 'system',
        tabOrder: 5,
        requiredLicense: req('WOL'),
        translationKey: 'ADMINCONSOLE.TASKS.LABEL',
        component: 'tasks',
        hide: true
    },
    {
        name: 'timeandlanguage',
        url: '/locale',
        parent: 'system',
        tabOrder: 1,
        requiredLicense: req('WOL'),
        translationKey: 'ADMINCONSOLE.TIME_LANGUAGE.LABEL',
        component: 'timeLanguage'
    },

    // Network
    {
        name: 'network',
        parent: STATES.MAIN,
        redirectTo: 'networksettings',
        url: 'network',
        showInNavbar: true,
        iconUrl: '/img/icons/ic_settings_ethernet_black.svg',
        navbarOrder: 10,
        requiredLicense: req('WOL'),
        translationKey: 'ADMINCONSOLE.NETWORK_SETTINGS.LABEL',
        component: 'networkTabs'
    },
    {
        name: 'networksettings',
        url: '/networksettings',
        parent: 'network',
        tabOrder: 1,
        requiredLicense: req('WOL'),
        translationKey: 'ADMINCONSOLE.NETWORK_SETTINGS.LABEL',
        component: 'networkSettings'
    },
    {
        name: 'networksettingsip6',
        url: '/networksettingsip6',
        parent: 'network',
        ignoreTab: true, // Keep old IPv6 bookmarks on the combined network page.
        requiredLicense: req('WOL'),
        translationKey: 'ADMINCONSOLE.NETWORK_SETTINGS_IP6.LABEL',
        component: 'networkSettings'
    },
    {
        name: STATES.NETWORK_WIZARD,
        parent: STATES.PARENT,
        url: 'network/assistent',
        requiredLicense: req('WOL'),
        allowActive: true,
        translationKey: 'ADMINCONSOLE.NETWORK_WIZARD.TOOLBAR.TITLE',
        component: 'networkWizard'
    },

    // Doctor
    {
        name: STATES.DOCTOR,
        parent: STATES.MAIN,
        url: 'doctor',
        showInNavbar: true,
        iconUrl: '/img/icons/ic_doctor.svg',
        navbarOrder: 11,
        requiredLicense: req('BAS'),
        translationKey: 'ADMINCONSOLE.DOCTOR.LABEL',
        component: 'doctor'
    },

    // Developer Mode (navigation entry is shown dynamically while active)
    {
        name: STATES.DEVELOPER,
        parent: STATES.MAIN,
        url: 'developer',
        component: 'developer',
        translationKey: 'ADMINCONSOLE.DEVELOPER.LABEL',
        requiredLicense: req('WOL'),
        showInNavbar: false,
        allowActive: true,
        iconUrl: '/img/icons/ic_build_black.svg',
        navbarOrder: 12
    },
    {
        name: STATES.DEVELOPER_CONSOLE,
        parent: STATES.MAIN,
        url: 'developer/console',
        component: 'developerConsole',
        translationKey: 'ADMINCONSOLE.DEVELOPER.CONSOLE.TITLE',
        requiredLicense: req('WOL'),
        showInNavbar: false,
        allowActive: true
    },

    // eBlocker Mobile
    {
        name: 'mobile',
        url: 'mobile',
        parent: STATES.MAIN,
        showInNavbar: true,
        iconUrl: '/img/icons/ic_smartphone_black.svg',
        navbarOrder: 5,
        requiredLicense: req('BAS'),
        translationKey: 'ADMINCONSOLE.VPN_HOME.LABEL',
        component: 'mobile'
    },
    {
        name: STATES.VPN_HOME_WIZARD,
        parent: STATES.PARENT,
        url: 'mobile/assistent',
        requiredLicense: req('BAS'),
        allowActive: true,
        translationKey: 'ADMINCONSOLE.VPN_HOME_WIZARD.TOOLBAR.TITLE',
        component: 'mobileWizard'
    },

    // Not licensed (parent main, no url)
    {
        name: STATES.NOT_LICENSED,
        parent: STATES.MAIN,
        requiredLicense: req('WOL'),
        component: 'notLicensed'
    },

    // Out-of-app / pending states
    {
        name: STATES.SYSTEM_PENDING,
        parent: STATES.PARENT,
        ignoreHook: true,
        allowActive: true,
        translationKey: 'ADMINCONSOLE.STAND_BY.TOOLBAR.TITLE',
        component: 'systemPending'
    },
    {
        name: STATES.STAND_BY,
        parent: STATES.SYSTEM_PENDING,
        url: 'standby?origin',
        ignoreHook: true,
        allowActive: true,
        translationKey: 'ADMINCONSOLE.STAND_BY.TOOLBAR.TITLE',
        component: 'standBy'
    },
    {
        name: STATES.FACTORY_RESET_SCREEN,
        parent: STATES.SYSTEM_PENDING,
        url: 'factoryreset',
        ignoreHook: true,
        allowActive: true,
        translationKey: 'ADMINCONSOLE.FACTORY_RESET_SCREEN.TOOLBAR.TITLE',
        component: 'factoryResetScreen'
    },
    {
        name: STATES.BOOTING,
        parent: STATES.SYSTEM_PENDING,
        url: 'booting',
        ignoreHook: true,
        allowActive: true,
        translationKey: 'ADMINCONSOLE.BOOTING.TOOLBAR.TITLE',
        component: 'booting'
    },
    {
        name: STATES.UPDATING,
        parent: STATES.SYSTEM_PENDING,
        url: 'updating',
        ignoreHook: true,
        allowActive: true,
        translationKey: 'ADMINCONSOLE.UPDATING.TOOLBAR.TITLE',
        component: 'updating'
    },
    {
        name: STATES.SHUTDOWN,
        parent: STATES.SYSTEM_PENDING,
        url: 'shutdown',
        ignoreHook: true,
        allowActive: true,
        translationKey: 'ADMINCONSOLE.SHUTDOWN.TOOLBAR.TITLE',
        component: 'shutdown'
    },
    {
        name: STATES.PRINT,
        parent: STATES.PARENT,
        url: 'print',
        ignoreHook: true,
        translationKey: 'ADMINCONSOLE.PRINT.TOOLBAR.TITLE',
        component: 'print'
    },

    // Activation
    {
        name: STATES.ACTIVATION,
        parent: STATES.PARENT,
        ignoreHook: true,
        allowActive: true,
        translationKey: 'ADMINCONSOLE.ACTIVATION.TOOLBAR.TITLE',
        component: 'activation'
    },
    {
        name: STATES.ACTIVATION_FINISH,
        parent: STATES.PARENT,
        ignoreHook: true,
        allowActive: true,
        translationKey: 'ADMINCONSOLE.ACTIVATION_FINISH.TOOLBAR.TITLE',
        component: 'activationFinish'
    },

    // Authentication
    {
        name: STATES.LOGIN,
        parent: STATES.PARENT,
        url: 'login',
        allowActive: true,
        ignoreHook: true,
        translationKey: 'ADMINCONSOLE.LOGIN.TOOLBAR.TITLE',
        component: 'login'
    },
    {
        name: STATES.LOGOUT,
        parent: STATES.PARENT,
        ignoreHook: true,
        component: 'logout'
    },
    {
        name: STATES.RESET_PASSWORD,
        parent: STATES.PARENT,
        url: 'resetpassword',
        allowActive: true,
        ignoreHook: true,
        component: 'resetPassword'
    },
    {
        name: STATES.AUTH,
        parent: STATES.PARENT,
        url: 'auth',
        ignoreHook: true,
        component: 'auth'
    },
    {
        name: STATES.SPLASH,
        parent: STATES.PARENT,
        ignoreHook: true,
        allowActive: true,
        translationKey: 'ADMINCONSOLE.SPLASH_SCREEN.TOOLBAR.TITLE',
        component: 'splashScreen'
    },
    {
        name: STATES.RESTORE_FROM_BACKUP,
        parent: STATES.PARENT,
        url: 'restoreFromBackup',
        ignoreHook: true,
        allowActive: true,
        translationKey: 'ADMINCONSOLE.RESTORE_FROM_BACKUP.TOOLBAR.TITLE',
        component: 'restoreFromBackup'
    },

    // Expired
    {
        name: STATES.EXPIRED,
        parent: STATES.PARENT,
        translationKey: 'ADMINCONSOLE.EXPIRED.TOOLBAR.TITLE',
        ignoreHook: true,
        component: 'expired'
    },

    // Open source licenses
    {
        name: STATES.OPEN_SOURCE_LICENSES,
        parent: STATES.PARENT,
        url: 'licenses',
        requiredLicense: req('BAS'),
        ignoreHook: true,
        allowActive: true,
        translationKey: 'ADMINCONSOLE.OPEN_SOURCE_LICENSES.TOOLBAR.TITLE',
        component: 'openSourceLicenses'
    },
    {
        name: STATES.OPEN_SOURCE_LICENSES_JAVA,
        parent: STATES.PARENT,
        url: 'licenses/java',
        requiredLicense: req('BAS'),
        ignoreHook: true,
        allowActive: true,
        translationKey: 'ADMINCONSOLE.OPEN_SOURCE_LICENSES.TOOLBAR.TITLE',
        component: 'libsJava'
    },
    {
        name: STATES.OPEN_SOURCE_LICENSES_CCPP,
        parent: STATES.PARENT,
        url: 'licenses/ccpp',
        requiredLicense: req('BAS'),
        ignoreHook: true,
        allowActive: true,
        translationKey: 'ADMINCONSOLE.OPEN_SOURCE_LICENSES.TOOLBAR.TITLE',
        component: 'libsCCpp'
    },
    {
        name: STATES.OPEN_SOURCE_LICENSES_JAVASCRIPT,
        parent: STATES.PARENT,
        url: 'licenses/javascript',
        requiredLicense: req('BAS'),
        ignoreHook: true,
        allowActive: true,
        translationKey: 'ADMINCONSOLE.OPEN_SOURCE_LICENSES.TOOLBAR.TITLE',
        component: 'libsJavascript'
    },
    {
        name: STATES.OPEN_SOURCE_LICENSES_RUBY,
        parent: STATES.PARENT,
        url: 'licenses/ruby',
        requiredLicense: req('BAS'),
        ignoreHook: true,
        allowActive: true,
        translationKey: 'ADMINCONSOLE.OPEN_SOURCE_LICENSES.TOOLBAR.TITLE',
        component: 'libsRuby'
    },
    {
        name: STATES.OPEN_SOURCE_LICENSES_DEBIAN,
        parent: STATES.PARENT,
        url: 'licenses/debian',
        requiredLicense: req('BAS'),
        ignoreHook: true,
        allowActive: true,
        translationKey: 'ADMINCONSOLE.OPEN_SOURCE_LICENSES.TOOLBAR.TITLE',
        component: 'libsDebian'
    }
];

export const states: StateDef[] = stateDefs;
const stateByName = new Map<string, StateDef>();
stateDefs.forEach((state) => stateByName.set(state.name, state));

export function getStateByName(name: string | undefined | null): StateDef | undefined {
    return name ? stateByName.get(name) : undefined;
}

export function getParentChain(state: StateDef | string | undefined | null): StateDef[] {
    const result: StateDef[] = [];
    let current = typeof state === 'string' ? getStateByName(state) : state;
    let guard = 0;
    while (current && guard++ < 20) {
        result.unshift(current);
        current = current.parent ? getStateByName(current.parent) : undefined;
    }
    return result;
}

export function isStateUnder(stateName: string | undefined | null, ancestorName: string): boolean {
    return isDescendantOf(stateName, ancestorName, true);
}

export function isDescendantOf(stateName: string | undefined | null, ancestorName: string, includeSelf: boolean = true): boolean {
    let current = getStateByName(stateName);
    let guard = 0;
    while (current && guard++ < 20) {
        if (current.name === ancestorName) {
            return includeSelf || current.name !== stateName;
        }
        current = current.parent ? getStateByName(current.parent) : undefined;
    }
    return false;
}

export function getSubStates(stateName: string, license?: LicenseKey): StateDef[] {
    return stateDefs
        .filter((state) => state.parent === stateName && !state.ignoreTab &&
            (license === undefined || state.requiredLicense === license))
        .sort((a, b) => (a.tabOrder || 0) - (b.tabOrder || 0));
}

export function getNavbarStates(developerModeActive: boolean = false): StateDef[] {
    return stateDefs
        .filter((state) => state.showInNavbar || (developerModeActive && state.name === STATES.DEVELOPER))
        .sort((a, b) => (a.navbarOrder || 0) - (b.navbarOrder || 0));
}

/*
 * Full URL pattern of a state including inherited parent URL segments.
 * Examples: 'app' -> '/', 'license' -> '/home/license', 'deviceslist' ->
 * '/devices/list/:id', 'standby' -> '/standby?origin'.
 */
export function getFullUrlPattern(stateOrName: StateDef | string): string {
    const state = typeof stateOrName === 'string' ? getStateByName(stateOrName) : stateOrName;
    if (!state) {
        return '';
    }
    const chain = getParentChain(state);
    let path = '';
    let query = '';
    chain.forEach((item) => {
        if (!item.url) {
            return;
        }
        let ownPath = item.url;
        const queryIndex = ownPath.indexOf('?');
        if (queryIndex !== -1) {
            query = ownPath.slice(queryIndex + 1);
            ownPath = ownPath.slice(0, queryIndex);
        }
        ownPath = ownPath.replace(/^\/+/, '');
        if (ownPath.length > 0) {
            path = (path + '/' + ownPath).replace(/\/+/g, '/');
        }
    });
    if (path.length === 0) {
        path = '/';
    }
    if (!path.startsWith('/')) {
        path = '/' + path;
    }
    return query ? path + '?' + query : path;
}

export function getNearestUrlState(stateOrName: StateDef | string): StateDef | undefined {
    let current = typeof stateOrName === 'string' ? getStateByName(stateOrName) : stateOrName;
    while (current) {
        if (current.url) {
            return current;
        }
        current = current.parent ? getStateByName(current.parent) : undefined;
    }
    return undefined;
}

export function getNavDescription(state: StateDef): string {
    return state.translationKey || '';
}
