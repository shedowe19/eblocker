import { getStateByName } from './states';

export const HELP_STATE_TOPICS: Readonly<Record<string, string>> = {
    home: 'overview',
    license: 'license',
    update: 'updates',
    about: 'edition',
    legal: 'edition',

    parentalcontrol: 'parental',
    parentalcontrolstate: 'parental',
    users: 'parental',
    userdetails: 'parental',
    blacklists: 'parental',
    whitelists: 'parental',
    blacklistdetails: 'parental',
    whitelistdetails: 'parental',

    devices: 'devices',
    devicesstate: 'devices',
    deviceslist: 'devices',
    devicesdiscovery: 'devices',
    devicedetails: 'devices',

    https: 'https',
    sslstate: 'https',
    sslstatus: 'https',
    sslcertificate: 'https',
    sslfails: 'https',
    sslexceptions: 'https',
    manualrecording: 'https',
    httpsShield: 'https',

    trustedapps: 'trusted',
    trustedappsdetails: 'trusted',
    trusteddomains: 'trusted',

    anonymization: 'tor',
    anonymizationstate: 'tor',
    tor: 'tor',
    vpnconnect: 'tor',
    vpnconnectdetails: 'tor',

    dns: 'dns',
    dnsstate: 'dns',
    dnsstatus: 'dns',
    dnsserver: 'dns',
    dnssecserver: 'dns',
    dnsdotserver: 'dns',
    dnsdohserver: 'dns',
    dnslocal: 'dns',
    dnslocalzones: 'dns',

    filter: 'blocker',
    filterstate: 'blocker',
    filteroverview: 'blocker',
    filterdetails: 'blocker',
    advancedsettings: 'blocker',
    filteranalysis: 'blocker',
    analysisdetails: 'blocker',

    system: 'backup',
    backup: 'backup',
    reset: 'backup',

    adminpassword: 'overview',
    timeandlanguage: 'overview',

    diagnostics: 'troubleshooting',
    events: 'troubleshooting',
    status: 'troubleshooting',
    tasks: 'troubleshooting',
    doctor: 'troubleshooting',
    developer: 'troubleshooting',
    developerconsole: 'troubleshooting',

    network: 'troubleshooting',
    networksettings: 'troubleshooting',
    networksettingsip6: 'troubleshooting',
    networkassistent: 'troubleshooting',

    mobile: 'mobile',
    vpnhomeassistent: 'mobile'
};

export const NO_HELP_STATES: ReadonlyArray<string> = [
    'app',
    'main',
    'auth',
    'login',
    'logout',
    'resetpassword',
    'activation',
    'activationfinish',
    'splashscreen',
    'booting',
    'updating',
    'shutdown',
    'print',
    'standby',
    'factoryResetScreen',
    'restoreFromBackup',
    'nolicense',
    'systempending',
    'expired'
];

export const NO_HELP_STATE_PREFIXES: ReadonlyArray<string> = [
    'openSourceLicenses'
];

export const HELP_TEMPLATE_TOPICS: Readonly<Record<string, string>> = {
    'devices/discovery/help-device-search.template.html': 'devices',
    'devices/list/help-devices-list.template.html': 'devices',

    'dns/local/help-dns-local.template.html': 'dns',
    'dns/server/help-dns-server.template.html': 'dns',
    'dns/status/help-dns-status.template.html': 'dns',

    'doctor/diagnosis/help-doctor.template.html': 'troubleshooting',

    'filters/advanced/help-filters-advanced.template.html': 'blocker',
    'filters/advanced/help-filters-captive-portal.template.html': 'blocker',
    'filters/advanced/help-filters-do-not-track.html': 'blocker',
    'filters/advanced/help-filters-referrer.html': 'blocker',
    'filters/advanced/help-filters-web-compression.template.html': 'blocker',
    'filters/advanced/help-filters-web-rtc.template.html': 'blocker',
    'filters/overview/help-filters-content.template.html': 'blocker',
    'filters/overview/help-filters-malware.template.html': 'blocker',
    'filters/overview/help-filters-pattern.template.html': 'blocker',
    'filters/overview/help-filters-plug-and-play.template.html': 'blocker',
    'filters/overview/help-filters-status.template.html': 'blocker',

    'home/license/help-license-local.template.html': 'license',
    'home/license/help-license.template.html': 'license',
    'home/update/help-update.template.html': 'updates',

    'ipAnon/tor/help-tor.template.html': 'tor',
    'ipAnon/vpn/help-keep-alive.template.html': 'tor',
    'ipAnon/vpn/help-vpn.template.html': 'tor',

    'network/settings/help-network.template.html': 'troubleshooting',
    'network/settingsIp6/help-network-ipv6.template.html': 'troubleshooting',

    'parentalControl/blacklists/help-blacklist.template.html': 'parental',
    'parentalControl/users/help-user.template.html': 'parental',
    'parentalControl/whitelists/help-whitelist.template.html': 'parental',

    'ssl/certificate/help-ssl-cert.template.html': 'https',
    'ssl/fails/help-ssl-fails.template.html': 'https',
    'ssl/manualRecording/help-ssl-record.template.html': 'https',
    'ssl/status/help-ssl-status.template.html': 'https',
    'ssl/trustedApps/help-ssl-apps.template.html': 'trusted',
    'ssl/trustedDomains/help-ssl-domains.template.html': 'trusted',

    'system/adminPassword/help-admin-password.template.html': 'overview',
    'system/configBackup/help-backup.template.html': 'backup',
    'system/diagnostics/help-diagnostics.template.html': 'troubleshooting',
    'system/events/help-events.template.html': 'troubleshooting',
    'system/reset/help-reset.template.html': 'backup',
    'system/status/help-status.template.html': 'troubleshooting',
    'system/timeLang/help-time-language.template.html': 'overview',

    'vpnHome/status/help-vpn-home.template.html': 'mobile',
    'vpnHome/wizard/help-port-forwarding-auto.template.html': 'mobile',
    'vpnHome/wizard/help-port-forwarding-manual.template.html': 'mobile'
};

function isNoHelpState(stateName: string): boolean {
    if (NO_HELP_STATES.indexOf(stateName) > -1) {
        return true;
    }
    return NO_HELP_STATE_PREFIXES.some((prefix) => stateName.startsWith(prefix));
}

export function resolveHelpTopic(stateName: unknown): string | null {
    if (typeof stateName !== 'string' || stateName.length === 0) {
        return null;
    }
    if (isNoHelpState(stateName)) {
        return null;
    }
    const mapped = HELP_STATE_TOPICS[stateName];
    if (mapped) {
        return mapped;
    }
    return 'overview';
}

function normalizeTemplateKey(templateKey: string): string {
    let normalized = templateKey.trim();
    while (normalized.startsWith('/')) {
        normalized = normalized.slice(1);
    }
    if (normalized.startsWith('app/components/')) {
        normalized = normalized.slice('app/components/'.length);
    }
    return normalized;
}

export function resolveHelpTopicForTemplate(templateKey: unknown): string | null {
    if (typeof templateKey !== 'string' || templateKey.trim().length === 0) {
        return null;
    }
    const mapped = HELP_TEMPLATE_TOPICS[normalizeTemplateKey(templateKey)];
    return mapped || null;
}

export function helpContextLabelKey(stateName: unknown): string | null {
    if (typeof stateName !== 'string' || stateName.length === 0 || isNoHelpState(stateName)) {
        return null;
    }
    let state = getStateByName(stateName);
    while (state) {
        if (state.translationKey) {
            return state.translationKey;
        }
        state = state.parent ? getStateByName(state.parent) : undefined;
    }
    return null;
}
