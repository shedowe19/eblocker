import { readdirSync, readFileSync, statSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { helpTopics } from '../settings/helpTopics';
import { helpContent } from '../settings/helpContent';
import { isStateUnder, states } from '../settings/states';
import {
    HELP_STATE_TOPICS,
    HELP_TEMPLATE_TOPICS,
    NO_HELP_STATES,
    NO_HELP_STATE_PREFIXES,
    helpContextLabelKey,
    resolveHelpTopic,
    resolveHelpTopicForTemplate
} from '../settings/helpContext';
import enSettings from '../../src/locale/lang-settings-en.json';
import deSettings from '../../src/locale/lang-settings-de.json';

const TOPIC_IDS = new Set(helpTopics.map((topic) => topic.id));
const STATE_NAMES = new Set(states.map((state) => state.name));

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

const EN_KEYS = new Set(Object.keys(flattenKeys(enSettings as Record<string, unknown>)));
const DE_KEYS = new Set(Object.keys(flattenKeys(deSettings as Record<string, unknown>)));

function collectSourceFiles(dir: string, result: string[] = []): string[] {
    for (const entry of readdirSync(dir)) {
        const full = join(dir, entry);
        if (statSync(full).isDirectory()) {
            collectSourceFiles(full, result);
        } else if (full.endsWith('.vue') || full.endsWith('.ts')) {
            result.push(full);
        }
    }
    return result;
}

describe('Help context mapping', () => {
    it('maps every explicit state to an existing help topic and every no-help state to null (fails on renames)', () => {
        expect(Object.keys(HELP_STATE_TOPICS).length).toBeGreaterThan(50);
        for (const [stateName, topic] of Object.entries(HELP_STATE_TOPICS)) {
            expect(STATE_NAMES.has(stateName), `unknown state in HELP_STATE_TOPICS: ${stateName}`).toBe(true);
            expect(TOPIC_IDS.has(topic), `missing help topic ${topic} for state ${stateName}`).toBe(true);
            expect(resolveHelpTopic(stateName)).toBe(topic);
        }
        for (const stateName of NO_HELP_STATES) {
            expect(STATE_NAMES.has(stateName), `unknown state in NO_HELP_STATES: ${stateName}`).toBe(true);
            expect(resolveHelpTopic(stateName)).toBeNull();
            expect(helpContextLabelKey(stateName)).toBeNull();
        }
        for (const prefix of NO_HELP_STATE_PREFIXES) {
            const matching = states.filter((state) => state.name.startsWith(prefix)).map((state) => state.name);
            expect(matching.length, `no state matches prefix ${prefix}`).toBeGreaterThan(0);
            for (const stateName of matching) {
                expect(resolveHelpTopic(stateName)).toBeNull();
                expect(helpContextLabelKey(stateName)).toBeNull();
            }
        }

        // Every declared state resolves to a valid topic or an explicit null.
        for (const state of states) {
            const topic = resolveHelpTopic(state.name);
            if (topic !== null) {
                expect(TOPIC_IDS.has(topic), `state ${state.name} resolved to missing topic ${topic}`).toBe(true);
            } else {
                const explicitNull = NO_HELP_STATES.includes(state.name)
                    || NO_HELP_STATE_PREFIXES.some((prefix) => state.name.startsWith(prefix));
                expect(explicitNull, `state ${state.name} unexpectedly resolved to null`).toBe(true);
            }
            if (!NO_HELP_STATES.includes(state.name) && !NO_HELP_STATE_PREFIXES.some((prefix) => state.name.startsWith(prefix))) {
                if (isStateUnder(state.name, 'main')) {
                    const mapped = HELP_STATE_TOPICS[state.name];
                    expect(topic).toBe(mapped || 'overview');
                }
            }
        }
    });

    it('provides an existing label key for every content state and no label for system states', () => {
        for (const state of states) {
            const key = helpContextLabelKey(state.name);
            if (key !== null) {
                expect(EN_KEYS.has(key), `missing English label key ${key} for state ${state.name}`).toBe(true);
                expect(DE_KEYS.has(key), `missing German label key ${key} for state ${state.name}`).toBe(true);
            }
            if (isStateUnder(state.name, 'main') && state.name !== 'main' && state.component
                && !NO_HELP_STATES.includes(state.name) && !NO_HELP_STATE_PREFIXES.some((prefix) => state.name.startsWith(prefix))) {
                expect(key, `content state ${state.name} has no context label key`).not.toBeNull();
            }
        }
        expect(helpContextLabelKey('deviceslist')).toBe('ADMINCONSOLE.DEVICES_LIST.LABEL');
        expect(helpContextLabelKey('devicedetails')).not.toBeNull();
        expect(helpContextLabelKey('auth')).toBeNull();
        expect(helpContextLabelKey('unknown-route')).toBeNull();
    });

    it('falls back to overview for unknown content routes and hides help for auth and system flows', () => {
        expect(resolveHelpTopic('some-unknown-content-route')).toBe('overview');
        expect(resolveHelpTopicForTemplate('unknown/template.html')).toBeNull();
        for (const flow of ['auth', 'login', 'logout', 'resetpassword', 'activation', 'activationfinish',
            'splashscreen', 'booting', 'updating', 'shutdown', 'print', 'standby', 'factoryResetScreen',
            'restoreFromBackup', 'nolicense', 'systempending', 'expired']) {
            expect(resolveHelpTopic(flow), flow).toBeNull();
        }
        for (const licenses of ['openSourceLicenses', 'openSourceLicensesDebian', 'openSourceLicensesJava',
            'openSourceLicensesJavascript', 'openSourceLicensesRuby', 'openSourceLicensesCCPP']) {
            expect(resolveHelpTopic(licenses), licenses).toBeNull();
        }
        expect(resolveHelpTopic('openSourceLicensesFuture')).toBeNull();
        expect(resolveHelpTopic('')).toBeNull();
        expect(resolveHelpTopic(undefined)).toBeNull();
        expect(resolveHelpTopic(null)).toBeNull();
    });

    it('maps the full route table from the design including the updated backup and mobile topics', () => {
        const expected: Record<string, string> = {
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
        for (const [stateName, topic] of Object.entries(expected)) {
            expect(HELP_STATE_TOPICS[stateName], stateName).toBe(topic);
            expect(resolveHelpTopic(stateName), stateName).toBe(topic);
        }
        expect(helpTopics.find((topic) => topic.id === 'backup')).toBeDefined();
        expect(resolveHelpTopic('backup')).toBe('backup');
    });

    it('maps every template used by inline help components to an existing topic', () => {
        const settingsRoot = join(process.cwd(), 'src-vue', 'settings');
        const files = collectSourceFiles(settingsRoot).filter((file) =>
            !file.endsWith('helpContext.ts') && !file.endsWith('.spec.ts'));
        const templates = new Set<string>();
        for (const file of files) {
            const source = readFileSync(file, 'utf8');
            for (const match of source.matchAll(/app\/components\/[A-Za-z0-9_./-]+\.(?:template\.html|html)/g)) {
                templates.add(match[0]);
            }
        }
        // Dynamic FilterListsPage template combinations.
        templates.add('app/components/parentalControl/blacklists/help-blacklist.template.html');
        templates.add('app/components/parentalControl/whitelists/help-whitelist.template.html');
        expect(templates.size).toBeGreaterThanOrEqual(30);
        for (const template of templates) {
            const topic = resolveHelpTopicForTemplate(template);
            expect(topic, `unmapped inline help template ${template}`).not.toBeNull();
            expect(TOPIC_IDS.has(topic!), `template ${template} maps to missing topic ${topic}`).toBe(true);
        }
        for (const [template, topic] of Object.entries(HELP_TEMPLATE_TOPICS)) {
            expect(TOPIC_IDS.has(topic), `missing topic ${topic} for template ${template}`).toBe(true);
            expect(resolveHelpTopicForTemplate(template)).toBe(topic);
            expect(resolveHelpTopicForTemplate('app/components/' + template)).toBe(topic);
        }
        for (const key of Object.keys(helpContent)) {
            if (key.startsWith('help/')) {
                expect(resolveHelpTopicForTemplate(key), `generic ${key}`).toBeNull();
            } else {
                expect(resolveHelpTopicForTemplate(key), `help content ${key}`).not.toBeNull();
            }
        }
        expect(resolveHelpTopicForTemplate('app/components/system/configBackup/help-backup.template.html')).toBe('backup');
        expect(resolveHelpTopicForTemplate('/app/components/devices/list/help-devices-list.template.html')).toBe('devices');
        expect(resolveHelpTopicForTemplate('  ')).toBeNull();
        expect(resolveHelpTopicForTemplate(undefined)).toBeNull();
    });
});
