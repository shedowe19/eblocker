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
    'UNKNOWN'
];

const WIREGUARD_CHECK_KEYS = [
    'DEVELOPER_MODE', 'MODE_SUPPORTED', 'OPENVPN_SERVER', 'WIREGUARD_HELPER', 'WIREGUARD_MODULE',
    'WIREGUARD_TOOLS', 'IPV4_DEFAULT_ROUTE', 'WIREGUARD_CONFIG_DIR', 'STALE_WIREGUARD_INTERFACE', 'ENDPOINT',
    'DNS', 'VPN_CONNECT', 'IPV6_FEATURE', 'IPV6_GLOBAL_ADDRESS', 'IPV6_FORWARDING', 'IPV6_NAT', 'IPV6_LITE_LEAK'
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
            ['MODE', 'PREFLIGHT', 'ENDPOINT', 'PEERS', 'RESET', 'GATING', 'STATUS', 'ERROR', 'CONFLICT'].forEach((section) => {
                expect(typeof dev.WIREGUARD[section], 'WIREGUARD.' + section).toBe('object');
            });
        }
    });
});
