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
    'WIREGUARD_INVALID_MODE',
    'WIREGUARD_INVALID_ENDPOINT',
    'WIREGUARD_INVALID_PEER_NAME',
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
    'IPV6_ULA', 'IPV6_MTU', 'IPV6_LITE_LEAK'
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
            ['MODE', 'PREFLIGHT', 'ENDPOINT', 'PEERS', 'ROUTING', 'RESET', 'GATING', 'STATUS', 'ERROR', 'CONFLICT'].forEach((section) => {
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
});
