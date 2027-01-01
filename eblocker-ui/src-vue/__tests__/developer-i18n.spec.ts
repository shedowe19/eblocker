import { describe, expect, it } from 'vitest';
import enSettings from '../../src/locale/lang-settings-en.json';
import deSettings from '../../src/locale/lang-settings-de.json';

function flattenKeys(tree: Record<string, unknown>, prefix: string = '', result: Record<string, unknown> = {}): Record<string, unknown> {
    Object.keys(tree).forEach((key) => {
        const value = tree[key];
        const path = prefix ? prefix + '.' + key : key;
        if (value !== null && typeof value === 'object' && !Array.isArray(value)) {
            flattenKeys(value as Record<string, unknown>, path, result);
        } else {
            result[path] = value;
        }
    });
    return result;
}

function developerTree(messages: unknown): Record<string, any> {
    const adminconsole = (messages as Record<string, any>).ADMINCONSOLE || {};
    return adminconsole.DEVELOPER || {};
}

const REQUIRED_ERROR_KEYS = [
    'INVALID_KEY',
    'RATE_LIMITED',
    'SERVER_UNREACHABLE',
    'SERVER_ERROR',
    'INVALID_RESPONSE',
    'INVALID_TOKEN',
    'INACTIVE',
    'INVALID_REQUEST',
    'INVALID_PASSWORD',
    'INVALID_SSH_KEY',
    'PASSWORD_TOO_SHORT',
    'CREDENTIALS_REQUIRED',
    'CA_GENERATION_FAILED',
    'CACHE_CLEAR_FAILED',
    'HISTORY_UNAVAILABLE',
    'HISTORY_PROTECTED',
    'WIREGUARD_INVALID_MODE',
    'WIREGUARD_INVALID_ENDPOINT',
    'WIREGUARD_INVALID_PEER_NAME',
    'WIREGUARD_INVALID_DEVICE',
    'WIREGUARD_DEVICE_NOT_FOUND',
    'WIREGUARD_INVALID_AUTHORIZATION',
    'WIREGUARD_USER_NOT_FOUND',
    'WIREGUARD_USER_SYSTEM_NOT_ALLOWED',
    'WIREGUARD_AUTHORIZATION_FAILED',
    'WIREGUARD_PEER_CREATE_FAILED',
    'WIREGUARD_PEER_DELETE_FAILED',
    'WIREGUARD_PEER_UPDATE_FAILED',
    'WIREGUARD_PEER_NOT_FOUND',
    'WIREGUARD_ROUTING_UNAVAILABLE',
    'WIREGUARD_CLIENT_CONFIG_UNAVAILABLE',
    'WIREGUARD_ENABLE_FAILED',
    'WIREGUARD_DISABLE_FAILED',
    'WIREGUARD_MODE_INACTIVE',
    'WIREGUARD_ENDPOINT_SAVE_FAILED',
    'WIREGUARD_INVALID_TUNNEL_MODE',
    'WIREGUARD_INVALID_CUSTOM_ROUTES',
    'WIREGUARD_MODE_SWITCH_FAILED',
    'WIREGUARD_IPV6_PREREQUISITES_MISSING',
    'UNKNOWN'
];

const WIREGUARD_CHECK_KEYS = [
    'DEVELOPER_MODE', 'MODE_SUPPORTED', 'OPENVPN_SERVER', 'WIREGUARD_HELPER', 'WIREGUARD_MODULE',
    'WIREGUARD_TOOLS', 'IPV4_DEFAULT_ROUTE', 'WIREGUARD_CONFIG_DIR', 'STALE_WIREGUARD_INTERFACE', 'ENDPOINT',
    'DNS', 'DNS_RESOLVER', 'VPN_CONNECT', 'IPV6_FEATURE', 'IPV6_GLOBAL_ADDRESS', 'IPV6_FORWARDING', 'IPV6_NAT',
    'IPV6_ULA', 'IPV6_MTU', 'IPV6_LITE_LEAK', 'AUTHORIZATION'
];

describe('Developer Mode i18n', () => {
    it('provides identical ADMINCONSOLE.DEVELOPER keys in English and German', () => {
        const enDev = flattenKeys(developerTree(enSettings));
        const deDev = flattenKeys(developerTree(deSettings));
        expect(Object.keys(enDev).length).toBeGreaterThan(20);
        expect(Object.keys(deDev).sort()).toEqual(Object.keys(enDev).sort());
        Object.keys(enDev).forEach((key) => {
            expect(typeof enDev[key]).toBe('string');
            expect(typeof deDev[key]).toBe('string');
            expect(String(enDev[key]).trim()).not.toBe('');
            expect(String(deDev[key]).trim()).not.toBe('');
        });
    });

    it('translates every developer error key in English and German', () => {
        const enErrors = developerTree(enSettings).ERROR || {};
        const deErrors = developerTree(deSettings).ERROR || {};
        REQUIRED_ERROR_KEYS.forEach((key) => {
            expect(typeof enErrors[key], 'EN ADMINCONSOLE.DEVELOPER.ERROR.' + key).toBe('string');
            expect(enErrors[key].trim()).not.toBe('');
            expect(typeof deErrors[key], 'DE ADMINCONSOLE.DEVELOPER.ERROR.' + key).toBe('string');
            expect(deErrors[key].trim()).not.toBe('');
        });
    });

    it('localizes history error keys instead of falling back to UNKNOWN in English and German', () => {
        const enErrors = developerTree(enSettings).ERROR || {};
        const deErrors = developerTree(deSettings).ERROR || {};
        const placeholderPattern = /\{[A-Za-z0-9_]+\}/g;
        ['HISTORY_UNAVAILABLE', 'HISTORY_PROTECTED'].forEach((key) => {
            for (const errors of [enErrors, deErrors]) {
                expect(typeof errors[key], key).toBe('string');
                expect(errors[key].trim().length, key).toBeGreaterThan(20);
                expect(errors[key], key).not.toBe(errors.UNKNOWN);
                expect(errors[key].match(placeholderPattern) || [], key).toEqual([]);
            }
            expect(deErrors[key], key).not.toBe(enErrors[key]);
        });
        expect(enErrors.HISTORY_UNAVAILABLE).toContain('stored history');
        expect(enErrors.HISTORY_PROTECTED).toContain('protected');
        expect(deErrors.HISTORY_UNAVAILABLE).toContain('Verlauf');
        expect(deErrors.HISTORY_PROTECTED).toContain('geschützt');
        expect(Object.keys(enErrors).sort()).toEqual(Object.keys(deErrors).sort());
    });

    it('ships localized activation card, navigation label and developer page texts', () => {
        const enDev = developerTree(enSettings);
        const deDev = developerTree(deSettings);
        expect(enDev.LABEL).toBe('Developer Mode');
        expect(deDev.LABEL).toBe('Entwicklermodus');
        for (const dev of [enDev, deDev]) {
            expect(typeof dev.CARD.TITLE).toBe('string');
            expect(dev.CARD.EXPLANATION.length).toBeGreaterThan(40);
            expect(typeof dev.CARD.KEY_LABEL).toBe('string');
            expect(typeof dev.CARD.ACTIVATE).toBe('string');
            expect(typeof dev.CARD.ACTIVATING).toBe('string');
            expect(dev.CARD.ACTIVE_SINCE).toContain('{date}');
            expect(typeof dev.CARD.DATE_FORMAT).toBe('string');
            expect(typeof dev.CARD.OPEN).toBe('string');
            expect(typeof dev.CARD.DEACTIVATE).toBe('string');
            expect(typeof dev.CARD.DEACTIVATING).toBe('string');
            expect(typeof dev.CARD.DEACTIVATE_CONFIRM.TITLE).toBe('string');
            expect(typeof dev.CARD.DEACTIVATE_CONFIRM.TEXT).toBe('string');
            expect(typeof dev.CARD.DEACTIVATE_CONFIRM.OK).toBe('string');
            expect(typeof dev.CARD.DEACTIVATE_CONFIRM.CANCEL).toBe('string');
            expect(typeof dev.PAGE.TITLE).toBe('string');
            expect(typeof dev.PAGE.PLACEHOLDER).toBe('string');
            expect(dev.TABS.WIREGUARD).toBe('WireGuard');
            WIREGUARD_CHECK_KEYS.forEach((key) => {
                expect(typeof dev.WIREGUARD.CHECK[key], 'ADMINCONSOLE.DEVELOPER.WIREGUARD.CHECK.' + key).toBe('string');
                expect(dev.WIREGUARD.CHECK[key].trim()).not.toBe('');
            });
            ['MODE', 'PREFLIGHT', 'ENDPOINT', 'PEERS', 'AUTHORIZATION', 'ROUTING', 'RESET', 'GATING', 'STATUS', 'ERROR', 'CONFLICT'].forEach((section) => {
                expect(typeof dev.WIREGUARD[section], 'WIREGUARD.' + section).toBe('object');
            });
        }
    });

    it('keeps placeholders and Phase 2b routing keys consistent between English and German', () => {
        const enDev = flattenKeys(developerTree(enSettings));
        const deDev = flattenKeys(developerTree(deSettings));
        const placeholderPattern = /\{[A-Za-z0-9_]+\}/g;
        Object.keys(enDev).forEach((key) => {
            if (typeof enDev[key] !== 'string') {
                return;
            }
            const enPlaceholders = (String(enDev[key]).match(placeholderPattern) || []).sort();
            const dePlaceholders = (String(deDev[key]).match(placeholderPattern) || []).sort();
            expect(dePlaceholders, key + ' placeholders').toEqual(enPlaceholders);
        });
        const enWg = developerTree(enSettings).WIREGUARD;
        const deWg = developerTree(deSettings).WIREGUARD;
        ['TITLE', 'HINT', 'NO_RESTART_HINT', 'IPV6_ACTIVE_HINT', 'LAN_ONLY_WARNING', 'UNAVAILABLE_HINT',
            'ERROR_EMPTY', 'ERROR_TOO_MANY', 'ERROR_TOO_LONG', 'ERROR_INVALID_ENTRY',
            'ERROR_CONTROL', 'SAVE', 'SAVING', 'SAVED'].forEach((key) => {
            expect(typeof enWg.ROUTING[key], 'EN ROUTING.' + key).toBe('string');
            expect(enWg.ROUTING[key].trim().length, 'EN ROUTING.' + key).toBeGreaterThan(0);
            expect(typeof deWg.ROUTING[key], 'DE ROUTING.' + key).toBe('string');
            expect(deWg.ROUTING[key].trim().length, 'DE ROUTING.' + key).toBeGreaterThan(0);
        });
        ['FULL_ACTIVE', 'FULL_NOT_RUNNING', 'CAPABILITIES_TITLE', 'PHASE', 'MTU', 'DNS_PUSHED', 'DNS_SERVERS', 'NONE',
            'ROUTING_API', 'IPV6_TUNNEL', 'DNS_PUSH_CAPABILITY', 'PHASE2B_NOTE', 'IPV6_AVAILABLE', 'IPV6_SERVER',
            'IPV6_DNS_NOTE', 'LAST_ERROR_IPV6_PREREQUISITES'].forEach((key) => {
            expect(typeof enWg.STATUS[key], 'EN STATUS.' + key).toBe('string');
            expect(deWg.STATUS[key], 'DE STATUS.' + key).toBeTruthy();
            expect(String(enWg.STATUS[key]).trim().length, 'EN STATUS.' + key).toBeGreaterThan(0);
            expect(String(deWg.STATUS[key]).trim().length, 'DE STATUS.' + key).toBeGreaterThan(0);
        });
        expect(enWg.MODE.FULL_TITLE).toBe('Full (dual-stack IPv6, DNS push)');
        expect(deWg.MODE.FULL_TITLE).toBe('Full (Dual-Stack IPv6, DNS-Push)');
        ['FULL_SUMMARY', 'PHASE2B_HINT', 'FULL_WARNING'].forEach((key) => {
            expect(enWg.MODE[key].trim().length, 'EN MODE.' + key).toBeGreaterThan(20);
            expect(deWg.MODE[key].trim().length, 'DE MODE.' + key).toBeGreaterThan(20);
        });
        ['FULL_TITLE', 'FULL_TEXT', 'DOWNGRADE_TITLE', 'DOWNGRADE_TEXT', 'FULL_TO_AUS_TITLE', 'FULL_TO_AUS_TEXT']
            .forEach((key) => {
                expect(typeof enWg.MODE.CONFIRM[key], 'EN CONFIRM.' + key).toBe('string');
                expect(typeof deWg.MODE.CONFIRM[key], 'DE CONFIRM.' + key).toBe('string');
            });
        expect(deWg.MODE.FULL_WARNING).toContain('den Tunnel');
        expect(deWg.MODE.IPV6_WARNING).toContain('den Tunnel');
        expect(deWg.MODE.FULL_WARNING).not.toContain('das Tunnel');
    });

    it('contains no obsolete Phase 2a deferral copy and states the Phase 2b IPv6/DNS facts', () => {
        const enWg = developerTree(enSettings).WIREGUARD;
        const deWg = developerTree(deSettings).WIREGUARD;
        const enFlat = flattenKeys(enWg);
        const deFlat = flattenKeys(deWg);
        const obsolete = /Phase 2a|deferred to Phase 2b|until Phase 2b|follows? in Phase 2b|Not yet \(Phase 2b\)/i;
        Object.keys(enFlat).forEach((key) => {
            expect(String(enFlat[key]), 'EN ' + key).not.toMatch(obsolete);
        });
        Object.keys(deFlat).forEach((key) => {
            expect(String(deFlat[key]), 'DE ' + key).not.toMatch(obsolete);
        });
        expect(enWg.CHECK.IPV6_TUNNEL_DEFERRED).toBeUndefined();
        expect(deWg.CHECK.IPV6_TUNNEL_DEFERRED).toBeUndefined();
        expect(enWg.STATUS.DEFERRED_PHASE_2B).toBeUndefined();
        expect(deWg.STATUS.DEFERRED_PHASE_2B).toBeUndefined();
        expect(enWg.ROUTING.ERROR_IPV4_REQUIRED).toBeUndefined();
        expect(deWg.ROUTING.ERROR_IPV4_REQUIRED).toBeUndefined();
        const enErrors = developerTree(enSettings).ERROR;
        const deErrors = developerTree(deSettings).ERROR;
        expect(enWg.ROUTING.ERROR_INVALID_ENTRY).toContain('fd00::/8');
        expect(enErrors.WIREGUARD_INVALID_CUSTOM_ROUTES).not.toContain('until Phase 2b');
        expect(enErrors.WIREGUARD_INVALID_CUSTOM_ROUTES).toContain('IPv6-only');
        expect(deErrors.WIREGUARD_INVALID_CUSTOM_ROUTES).toContain('IPv6');
        expect(enErrors.WIREGUARD_IPV6_PREREQUISITES_MISSING).toContain('IPv6');
        expect(deErrors.WIREGUARD_IPV6_PREREQUISITES_MISSING).toContain('IPv6');
        expect(enWg.STATUS.LAST_ERROR_IPV6_PREREQUISITES).toContain('IPv6');
        expect(deWg.STATUS.LAST_ERROR_IPV6_PREREQUISITES).toContain('IPv6');
        expect(enWg.MODE.FULL_WARNING).toContain('dual-stack IPv6 tunnel');
        expect(enWg.MODE.FULL_WARNING).toContain('kill switch');
        expect(enWg.MODE.IPV6_WARNING).toContain('Lite is IPv4-only');
        expect(enWg.MODE.IPV6_WARNING).not.toContain('Lite and Full');
        expect(enWg.PEERS.HINT).toContain('dual-stack');
        expect(deWg.PEERS.HINT).toContain('Dual-Stack');
        expect(enWg.PEERS.HINT).not.toContain('IPv4-only client configuration');
        expect(enWg.ROUTING.CUSTOM_HINT).toContain('IPv6-only');
        expect(enWg.ROUTING.IPV6_ACTIVE_HINT).toContain('::/0');
        expect(enWg.STATUS.PHASE2B_NOTE).toContain('MTU 1280');
        expect(enWg.STATUS.PHASE2B_NOTE).toContain('DNS push');
        expect(enWg.STATUS.IPV6_DNS_NOTE).toContain('RDNSS');
        expect(enWg.ENDPOINT.HOST).toContain('IPv6');
        expect(enWg.ENDPOINT.INVALID_HOST).toContain('IPv6');
        expect(enWg.PEERS.CREATED_DUAL).toContain('{ip6}');
        expect(enWg.PEERS.LAN_ACCESS_HINT).toContain('fc00::/7');
        expect(deWg.PEERS.LAN_ACCESS_HINT).toContain('fc00::/7');
    });

    it('provides complete provider UI copy, check labels, field errors and error keys in English and German', () => {
        const enWg = developerTree(enSettings).WIREGUARD;
        const deWg = developerTree(deSettings).WIREGUARD;
        expect(enWg.SUBTAB.SERVER).toBe('Server (incoming)');
        expect(deWg.SUBTAB.SERVER).toBe('Server (eingehend)');
        expect(enWg.SUBTAB.PROVIDER).toBe('Provider (outgoing)');
        expect(deWg.SUBTAB.PROVIDER).toBe('Provider (ausgehend)');
        expect(typeof enWg.CONFLICT.WIREGUARD_PROVIDER_ACTIVE).toBe('string');
        expect(typeof deWg.CONFLICT.WIREGUARD_PROVIDER_ACTIVE).toBe('string');
        expect(enWg.CONFLICT.WIREGUARD_PROVIDER_ACTIVE).toContain('provider profile');
        expect(deWg.CONFLICT.WIREGUARD_PROVIDER_ACTIVE).toContain('Provider-Profil');

        const PROVIDER_CHECK_KEYS = [
            'DEVELOPER_MODE', 'SERVER_MODE_EXCLUSION', 'PROFILE_VALIDATION', 'ENDPOINT_RESOLUTION',
            'WIREGUARD_HELPER', 'WIREGUARD_MODULE', 'WIREGUARD_TOOLS', 'IPV4_RUNTIME', 'MTU',
            'DNS_MODE', 'DNS_RUNTIME', 'DNS_LEAK_RISK', 'DEVICE_CONFLICTS', 'IPV6_FEATURE',
            'IPV6_FORWARDING', 'IPV6_NAT66', 'IPV6_DNS', 'IPV6_READINESS', 'OPENVPN_MOBILE',
            'FWMARK_AVAILABLE', 'STALE_WG1', 'UNKNOWN'
        ];
        PROVIDER_CHECK_KEYS.forEach((key) => {
            expect(typeof enWg.PROVIDER.CHECK[key], 'EN PROVIDER.CHECK.' + key).toBe('string');
            expect(typeof deWg.PROVIDER.CHECK[key], 'DE PROVIDER.CHECK.' + key).toBe('string');
            expect(enWg.PROVIDER.CHECK[key].trim().length, 'EN PROVIDER.CHECK.' + key).toBeGreaterThan(0);
            expect(deWg.PROVIDER.CHECK[key].trim().length, 'DE PROVIDER.CHECK.' + key).toBeGreaterThan(0);
        });

        const providerErrorKeys = [
            'OFFLINE', 'UNKNOWN', 'INVALID_REQUEST', 'NOT_FOUND', 'WIREGUARD_SERVER_ACTIVE',
            'WIREGUARD_PROVIDER_ACTIVE', 'DEVICE_CONFLICT', 'CONFIRMATION_REQUIRED', 'BODY_TOO_LARGE',
            'MASKED_SECRET_WITHOUT_EXISTING', 'PROFILE_ACTIVE_LEGACY', 'IPV6_ADDRESS_REQUIRED',
            'DNS_LEAK_REQUIRED', 'FWMARK_EXHAUSTED', 'STORED_PROFILE_INVALID', 'PREFLIGHT_BLOCKED',
            'PREFLIGHT_FAILED', 'PROFILE_INVALID', 'SWITCH_FAILED', 'ENABLE_FAILED', 'RESTART_FAILED',
            'HANDSHAKE_FAILED', 'HANDSHAKE_TIMEOUT', 'FIREWALL_FAILED', 'HELPER_UP_FAILED',
            'ROUTE_FAILED', 'SQUID_FAILED', 'PROBE_FAILED', 'DNS_FAILED', 'INTERRUPTED', 'INVALID_ROUTING'
        ];
        providerErrorKeys.forEach((key) => {
            expect(typeof enWg.PROVIDER.ERROR[key], 'EN PROVIDER.ERROR.' + key).toBe('string');
            expect(typeof deWg.PROVIDER.ERROR[key], 'DE PROVIDER.ERROR.' + key).toBe('string');
            expect(enWg.PROVIDER.ERROR[key].trim().length).toBeGreaterThan(0);
            expect(deWg.PROVIDER.ERROR[key].trim().length).toBeGreaterThan(0);
        });

        const fieldErrorCodes = [
            'ADDRESSES_REQUIRED', 'ADDRESSES_TOO_MANY', 'ALLOWED_IPS_REQUIRED', 'AMBIGUOUS_FULL_TUNNEL',
            'BODY_EMPTY', 'BODY_TOO_LARGE', 'CONFLICTING_SECRET_CLEAR', 'CONTROL_CHARACTER',
            'CUSTOM_ROUTES_NOT_ALLOWED', 'CUSTOM_ROUTES_REQUIRED', 'CUSTOM_ROUTES_TOO_LONG',
            'CUSTOM_ROUTES_TOO_MANY', 'DESCRIPTION_INVALID', 'DESCRIPTION_TOO_LONG',
            'DNS_MODE_INCONSISTENT', 'DNS_SERVERS_REQUIRED', 'DNS_SERVERS_TOO_MANY', 'DUPLICATE_KEY',
            'DUPLICATE_PUBLIC_KEY', 'DUPLICATE_SECTION', 'ENDPOINT_REQUIRED', 'HOST_PREFIX_REQUIRED',
            'INCONSISTENT_ALLOWED_IPS', 'INTERFACE_REQUIRED', 'INVALID_ADDRESS', 'INVALID_ALLOWED_IPS',
            'INVALID_CIDR', 'INVALID_DEVICE_ID', 'INVALID_DNS_MODE', 'INVALID_DNS_SERVER',
            'INVALID_ENCODING', 'INVALID_ENDPOINT', 'INVALID_JSON', 'INVALID_KEEPALIVE', 'INVALID_KEY',
            'INVALID_LINE', 'INVALID_LISTEN_PORT', 'INVALID_MTU', 'INVALID_PORT', 'INVALID_ROUTING_MODE',
            'INVALID_TYPE', 'IPV6_ADDRESS_REQUIRED', 'MASKED_SECRET_WITHOUT_EXISTING', 'MISSING_SECTION',
            'MTU_OUT_OF_RANGE', 'NAME_INVALID', 'NAME_REQUIRED', 'NAME_TOO_LONG', 'PEER_COUNT_INVALID',
            'PEER_REQUIRED', 'PEERS_REQUIRED', 'PRIVATE_KEY_REQUIRED', 'PROFILE_REQUIRED',
            'PUBLIC_KEY_REQUIRED', 'TOO_MANY_LINES', 'UNKNOWN_DEVICE', 'UNKNOWN_FIELD', 'UNKNOWN_SECTION',
            'UNSUPPORTED_ADDRESS', 'UNSUPPORTED_KEY', 'GENERIC', 'LINE_PREFIX'
        ];
        fieldErrorCodes.forEach((key) => {
            expect(typeof enWg.PROVIDER.FIELD_ERRORS[key], 'EN FIELD_ERRORS.' + key).toBe('string');
            expect(typeof deWg.PROVIDER.FIELD_ERRORS[key], 'DE FIELD_ERRORS.' + key).toBe('string');
            expect(enWg.PROVIDER.FIELD_ERRORS[key].trim().length).toBeGreaterThan(0);
            expect(deWg.PROVIDER.FIELD_ERRORS[key].trim().length).toBeGreaterThan(0);
        });

        ['DEGRADED', 'SWITCHING', 'ERROR', 'IPV6_BLOCKED', 'KILLSWITCH_OFF', 'RETRY', 'SERVER_MODE'].forEach((key) => {
            expect(typeof enWg.PROVIDER.WARN[key], 'EN WARN.' + key).toBe('string');
            expect(typeof deWg.PROVIDER.WARN[key], 'DE WARN.' + key).toBe('string');
            expect(enWg.PROVIDER.WARN[key].trim().length, 'EN WARN.' + key).toBeGreaterThan(20);
            expect(deWg.PROVIDER.WARN[key].trim().length, 'DE WARN.' + key).toBeGreaterThan(20);
        });
        expect(enWg.PROVIDER.WARN.IPV6_BLOCKED).toContain('fail-closed');
        expect(deWg.PROVIDER.WARN.IPV6_BLOCKED).toContain('fail-closed');
        expect(enWg.PROVIDER.WARN.KILLSWITCH_OFF).toContain('fail-open');
        expect(deWg.PROVIDER.WARN.KILLSWITCH_OFF).toContain('fail-open');
        expect(enWg.PROVIDER.FORM.ACCEPT_DNS_LEAK).toContain('DNS leak');
        expect(deWg.PROVIDER.FORM.ACCEPT_DNS_LEAK).toContain('DNS-Leak');
        expect(enWg.PROVIDER.EXPORT.QR_WARNING).toContain('private key');
        expect(deWg.PROVIDER.EXPORT.QR_WARNING).toContain('privaten Schlüssel');
        expect(enWg.PROVIDER.RESET.CONFIRM_TEXT).toContain('cannot be undone');
        expect(deWg.PROVIDER.RESET.CONFIRM_TEXT).toContain('nicht rückgängig');
        expect(enWg.PROVIDER.STATE.DEGRADED).toBe('Degraded');
        expect(deWg.PROVIDER.STATE.DEGRADED).toBe('Beeinträchtigt');
        expect(enWg.PROVIDER.PROFILES.RETRY_ENABLE).toBe('Retry enable');
        expect(deWg.PROVIDER.PROFILES.RETRY_ENABLE).toBe('Aktivierung wiederholen');
        expect(enWg.PROVIDER.CONFIRM.RETRY_TITLE).toContain('{name}');
        expect(enWg.PROVIDER.CONFIRM.RETRY_TEXT).toContain('held route');
        expect(enWg.PROVIDER.CONFIRM.SWITCH_TEXT).not.toContain('{count}');
        expect(enWg.PROVIDER.CONFIRM.SWITCH_TEXT).not.toContain('warning');
        expect(enWg.PROVIDER.CONFIRM.SWITCH_TEXT_WARNINGS).toContain('{count}');
        expect(deWg.PROVIDER.CONFIRM.SWITCH_TEXT).not.toContain('{count}');
        expect(deWg.PROVIDER.CONFIRM.SWITCH_TEXT_WARNINGS).toContain('{count}');
        expect(enWg.PROVIDER.FORM.CUSTOM_ROUTE_ENTRY_PREFIX).toContain('{index}');
        expect(deWg.PROVIDER.FORM.CUSTOM_ROUTE_ENTRY_PREFIX).toContain('{index}');
        expect(enWg.PROVIDER.IMPORT.PREVIEW_REGION_ARIA).toBe('Import preview');
        expect(deWg.PROVIDER.IMPORT.PREVIEW_REGION_ARIA).toBe('Importvorschau');
        expect(enWg.PROVIDER.REASON.WIREGUARD_SERVER_ACTIVE).toContain('server experiment');
        expect(deWg.PROVIDER.REASON.WIREGUARD_SERVER_ACTIVE).toContain('Server-Experiment');
        expect(typeof enWg.PROVIDER.REASON.PREFLIGHT_FAILED).toBe('string');
        expect(typeof deWg.PROVIDER.REASON.PREFLIGHT_FAILED).toBe('string');
        expect(enWg.PROVIDER.WARN.ERROR).toContain('Retry enable');
        expect(deWg.PROVIDER.WARN.ERROR).toContain('Aktivierung wiederholen');
    });

    it('provides complete authorization, peer binding and fail-closed copy in English and German', () => {
        const enWg = developerTree(enSettings).WIREGUARD;
        const deWg = developerTree(deSettings).WIREGUARD;
        const enErrors = developerTree(enSettings).ERROR;
        const deErrors = developerTree(deSettings).ERROR;

        const authorizationKeys = [
            'TITLE', 'HINT', 'GLOBAL_LABEL', 'GLOBAL_ON', 'GLOBAL_OFF', 'GLOBAL_PREREQUISITE',
            'GLOBAL_OFF_WARNING', 'LOADING', 'REFRESH', 'REFRESHING', 'RETRY', 'RETRY_ACTION', 'RELOAD',
            'EMPTY_DEVICES', 'EMPTY_USERS', 'DEVICES_TITLE', 'DEVICES_HINT', 'USERS_TITLE', 'USERS_HINT',
            'COL_DEVICE', 'COL_DEVICE_GRANT', 'COL_ASSIGNED_USER', 'COL_EFFECTIVE', 'COL_REASON',
            'COL_USER', 'COL_USER_GRANT', 'COL_TYPE', 'DEVICE_GRANT_LABEL', 'USER_GRANT_LABEL',
            'DEVICE_UNKNOWN', 'USER_LABEL', 'USER_UNKNOWN', 'NO_ASSIGNED_USER', 'SYSTEM_USER',
            'SYSTEM_USER_NOTE', 'ALLOWED', 'DENIED', 'GRANT_ON', 'GRANT_OFF', 'NOT_REQUIRED',
            'SAVED_DEVICE', 'SAVED_USER', 'ACTION_FAILED_RELOAD', 'DEVICES_LOAD_ERROR', 'USERS_LOAD_ERROR',
            'DEVICES_TABLE_CAPTION', 'USERS_TABLE_CAPTION', 'REAL_USER'
        ];
        const reasonKeys = [
            'ALLOWED', 'ALLOWED_NO_ASSIGNED_USER', 'GLOBAL_DISABLED', 'DEVICE_DISABLED', 'DEVICE_NOT_FOUND',
            'USER_NOT_FOUND', 'USER_INCONSISTENT', 'USER_DISABLED', 'UNBOUND', 'UNKNOWN'
        ];
        const peerKeys = [
            'COL_DEVICE', 'COL_AUTHORIZATION', 'DEVICE_UNBOUND', 'DEVICE_UNKNOWN', 'DEVICE_BOUND_TO_OTHER',
            'ASSIGNED_USER', 'AUTHORIZED', 'DENIED', 'DENIED_EXPLANATION', 'BIND_ACTION', 'REBIND_ACTION',
            'UNBIND_ACTION', 'BIND_SAVING', 'BIND_SELECT_LABEL', 'BIND_SELECT_UNBOUND', 'BIND_SAVED',
            'CREATE_DEVICE_LABEL', 'CREATE_DEVICE_HINT', 'CREATE_DEVICE_UNBOUND', 'DEVICES_LOADING',
            'DEVICES_LOAD_FAILED', 'DEVICES_RETRY'
        ];
        const bindConfirmKeys = ['TITLE_BIND', 'TEXT_BIND', 'TITLE_REBIND', 'TEXT_REBIND', 'TITLE_UNBIND', 'TEXT_UNBIND', 'OK', 'CANCEL'];
        const statusKeys = ['AUTHORIZED_PEERS', 'DENIED_PEERS', 'DENIED_PEERS_WARNING', 'LAST_ERROR_AUTHORIZATION_RECONCILE_FAILED', 'AUTHORIZATION_FAILCLOSED_WARNING'];
        const preflightKeys = ['AUTHORIZATION_DETAILS', 'AUTHORIZATION_WARN_DETAIL'];
        const errorKeys = [
            'WIREGUARD_INVALID_DEVICE', 'WIREGUARD_DEVICE_NOT_FOUND', 'WIREGUARD_INVALID_AUTHORIZATION',
            'WIREGUARD_USER_NOT_FOUND', 'WIREGUARD_USER_SYSTEM_NOT_ALLOWED', 'WIREGUARD_AUTHORIZATION_FAILED'
        ];

        for (const [section, keys] of [['AUTHORIZATION', authorizationKeys], ['PEERS', peerKeys], ['STATUS', statusKeys], ['PREFLIGHT', preflightKeys]] as Array<[string, string[]]>) {
            keys.forEach((key) => {
                expect(typeof enWg[section][key], 'EN ' + section + '.' + key).toBe('string');
                expect(typeof deWg[section][key], 'DE ' + section + '.' + key).toBe('string');
                expect(enWg[section][key].trim().length, 'EN ' + section + '.' + key).toBeGreaterThan(0);
                expect(deWg[section][key].trim().length, 'DE ' + section + '.' + key).toBeGreaterThan(0);
            });
        }
        reasonKeys.forEach((key) => {
            expect(typeof enWg.AUTHORIZATION.REASON[key], 'EN REASON.' + key).toBe('string');
            expect(typeof deWg.AUTHORIZATION.REASON[key], 'DE REASON.' + key).toBe('string');
            expect(enWg.AUTHORIZATION.REASON[key].trim().length, 'EN REASON.' + key).toBeGreaterThan(0);
            expect(deWg.AUTHORIZATION.REASON[key].trim().length, 'DE REASON.' + key).toBeGreaterThan(0);
        });
        bindConfirmKeys.forEach((key) => {
            expect(typeof enWg.PEERS.BIND_CONFIRM[key], 'EN BIND_CONFIRM.' + key).toBe('string');
            expect(typeof deWg.PEERS.BIND_CONFIRM[key], 'DE BIND_CONFIRM.' + key).toBe('string');
            expect(enWg.PEERS.BIND_CONFIRM[key].trim().length).toBeGreaterThan(0);
            expect(deWg.PEERS.BIND_CONFIRM[key].trim().length).toBeGreaterThan(0);
        });
        errorKeys.forEach((key) => {
            expect(typeof enErrors[key], 'EN ERROR.' + key).toBe('string');
            expect(typeof deErrors[key], 'DE ERROR.' + key).toBe('string');
            expect(enErrors[key].trim().length).toBeGreaterThan(0);
            expect(deErrors[key].trim().length).toBeGreaterThan(0);
        });

        expect(enWg.CHECK.AUTHORIZATION).toContain('unbound admin peers remain eligible');
        expect(deWg.CHECK.AUTHORIZATION).toContain('ungebundene Admin-Peers bleiben zulässig');
        expect(enWg.PREFLIGHT.AUTHORIZATION_DETAILS).toContain('{allowed}');
        expect(enWg.PREFLIGHT.AUTHORIZATION_DETAILS).toContain('{unbound}');
        expect(enWg.PREFLIGHT.AUTHORIZATION_DETAILS).toContain('{denied}');
        expect(deWg.PREFLIGHT.AUTHORIZATION_DETAILS).toContain('{denied}');
        expect(enWg.PREFLIGHT.AUTHORIZATION_WARN_DETAIL).toContain('{denied}');
        expect(deWg.PREFLIGHT.AUTHORIZATION_WARN_DETAIL).toContain('{denied}');
        expect(enWg.STATUS.DENIED_PEERS_WARNING).toContain('{count}');
        expect(deWg.STATUS.DENIED_PEERS_WARNING).toContain('{count}');
        expect(enWg.STATUS.AUTHORIZATION_FAILCLOSED_WARNING).toContain('Lite or Full');
        expect(deWg.STATUS.AUTHORIZATION_FAILCLOSED_WARNING).toContain('Lite oder Full');
        expect(enWg.STATUS.LAST_ERROR_AUTHORIZATION_RECONCILE_FAILED).toContain('fail-closed');
        expect(deWg.STATUS.LAST_ERROR_AUTHORIZATION_RECONCILE_FAILED).toContain('ausfallsicher');
        expect(enErrors.WIREGUARD_AUTHORIZATION_FAILED).toContain('fail-closed');
        expect(deErrors.WIREGUARD_AUTHORIZATION_FAILED).toContain('ausfallsicher');
        expect(enWg.PEERS.BIND_CONFIRM.TEXT_UNBIND).toContain('admin peer');
        expect(deWg.PEERS.BIND_CONFIRM.TEXT_UNBIND).toContain('Admin-Peer');
        expect(enWg.PEERS.BIND_CONFIRM.TEXT_BIND).toContain('{device}');
        expect(deWg.PEERS.BIND_CONFIRM.TEXT_REBIND).toContain('{newDevice}');
        expect(enWg.AUTHORIZATION.GLOBAL_PREREQUISITE).toContain('prerequisite');
        expect(deWg.AUTHORIZATION.GLOBAL_PREREQUISITE).toContain('Voraussetzung');
        expect(enWg.AUTHORIZATION.REASON.GLOBAL_DISABLED).toContain('runtime is off');
        expect(deWg.AUTHORIZATION.REASON.GLOBAL_DISABLED).toContain('Laufzeit ist aus');
        expect(deWg.AUTHORIZATION.SYSTEM_USER_NOTE).toContain('Systembenutzern');
    });
});
