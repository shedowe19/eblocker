import { describe, expect, it } from 'vitest';
import { existsSync, readFileSync, readdirSync, statSync } from 'node:fs';
import { join, resolve } from 'node:path';
import enSettings from '../../src/locale/lang-settings-en.json';
import deSettings from '../../src/locale/lang-settings-de.json';

function lookup(tree: unknown, key: string): unknown {
    let current: unknown = tree;
    for (const part of key.split('.')) {
        if (current === null || typeof current !== 'object') {
            return undefined;
        }
        current = (current as Record<string, unknown>)[part];
    }
    return current;
}

function flatten(tree: Record<string, unknown>, prefix: string = '', result: Record<string, string> = {}): Record<string, string> {
    Object.keys(tree).forEach((key) => {
        const value = tree[key];
        const path = prefix ? prefix + '.' + key : key;
        if (value !== null && typeof value === 'object' && !Array.isArray(value)) {
            flatten(value as Record<string, unknown>, path, result);
        } else {
            result[path] = String(value);
        }
    });
    return result;
}

function placeholders(value: string): string[] {
    return Array.from(value.matchAll(/\{[A-Za-z0-9_]+\}/g)).map((match) => match[0]).sort();
}

function sourceFiles(dir: string): string[] {
    const files: string[] = [];
    readdirSync(dir).forEach((entry) => {
        const full = join(dir, entry);
        const info = statSync(full);
        if (info.isDirectory()) {
            files.push(...sourceFiles(full));
        } else if (full.endsWith('.vue') || full.endsWith('.ts')) {
            files.push(full);
        }
    });
    return files;
}

const diagnosticsComponentsDir = resolve(process.cwd(), 'src-vue/settings/components/doctor');
const analysisComponentsDir = join(diagnosticsComponentsDir, 'device-analysis');

describe('Device analysis i18n coverage', () => {
    it('provides identical DEVICE_ANALYSIS keys and placeholders in English and German', () => {
        const en = flatten((enSettings as any).ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS || {});
        const de = flatten((deSettings as any).ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS || {});
        const enKeys = Object.keys(en).sort();
        const deKeys = Object.keys(de).sort();
        expect(enKeys.length).toBeGreaterThan(120);
        expect(deKeys).toEqual(enKeys);
        for (const key of enKeys) {
            expect(en[key].trim(), 'EN ' + key).not.toBe('');
            expect(de[key].trim(), 'DE ' + key).not.toBe('');
            expect(placeholders(de[key]), 'DE placeholders ' + key).toEqual(placeholders(en[key]));
        }
        expect(en['STAGE.QUIC']).toBe('QUIC');
        expect(de['STAGE.QUIC']).toBe('QUIC');
        expect(de['EXCEPTION.BANNER_ACTIVE']).toBe('Ausnahme aktiv für {target} auf {device}, endet {time}');
        expect(en['EXCEPTION.BANNER_ACTIVE']).toBe('Exception active for {target} on {device}, ends {time}');
    });

    it('translates every dynamic stage, decision, source reason, verification, status and end reason key', () => {
        const dynamicKeys: string[] = [];
        ['DNS_QUERY', 'DNS_CNAME', 'DNS_ANSWER', 'FILTER_DECISION', 'CONNECT_TCP', 'TLS_HANDSHAKE',
            'QUIC', 'ABORT', 'TOR', 'PLAYBACK_MARKER', 'EXCEPTION', 'SYSTEM'].forEach((stage) => {
            dynamicKeys.push('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.STAGE.' + stage);
        });
        ['BLOCKED', 'ALLOWED', 'PASSED', 'TIMEOUT', 'RESET', 'ERROR', 'EXCEPTION', 'EXCEPTION_CREATED',
            'EXCEPTION_ENDED', 'EXCEPTION_EXPIRED', 'NONE', 'UNKNOWN', 'FALLBACK', 'ABORT'].forEach((decision) => {
            dynamicKeys.push('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.DECISION.' + decision);
        });
        ['NOT_INSTRUMENTED', 'DEVICE_NOT_ROUTED', 'NO_DATA', 'DROPPED', 'EXPIRED', 'PRIVACY_DISABLED', 'UNKNOWN'].forEach((reason) => {
            dynamicKeys.push('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SOURCE_REASON.' + reason);
        });
        ['VERIFIED_PRESENT', 'VERIFIED_ABSENT', 'NOT_VERIFIABLE_INDEXED', 'LIST_DISABLED', 'LIST_NOT_LOADED',
            'NOT_VERIFIABLE_EMPTY_STORE', 'NOT_VERIFIABLE', 'NO_RULE_ID', 'NO_LIST_ID', 'NOT_AVAILABLE', 'LOOKUP_FAILED'].forEach((state) => {
            dynamicKeys.push('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.RULE.VERIFICATION_' + state);
        });
        ['ACTIVE', 'ENDED', 'EXPIRED', 'UNKNOWN'].forEach((status) => {
            dynamicKeys.push('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.STATUS_' + status);
        });
        ['MANUAL', 'EXPIRED', 'RUN_END', 'RUN_CANCEL', 'RUN_EXPIRE', 'RESTART', 'RUN_FAILED'].forEach((reason) => {
            dynamicKeys.push('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.END_REASON_' + reason);
        });
        ['MEASURED', 'NOT_INSTRUMENTED', 'NO_DATA', 'DROPPED', 'EXPIRED', 'PRIVACY_DISABLED', 'UNKNOWN_VALUE'].forEach((state) => {
            dynamicKeys.push('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.AVAILABILITY.' + state);
        });
        ['REQUEST_HANDLER', 'PATTERN', 'ICAP', 'TOR_PROBE', 'RUN_API', 'UNKNOWN_VALUE'].forEach((source) => {
            dynamicKeys.push('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SOURCE.' + source);
        });
        for (const key of dynamicKeys) {
            const en = lookup(enSettings, key);
            const de = lookup(deSettings, key);
            expect(typeof en, 'EN ' + key).toBe('string');
            expect(typeof de, 'DE ' + key).toBe('string');
            expect(String(en).trim().length, 'EN ' + key).toBeGreaterThan(0);
            expect(String(de).trim().length, 'DE ' + key).toBeGreaterThan(0);
        }
    });

    it('translates every literal ADMINCONSOLE.DIAGNOSTICS key used in the device-analysis components', () => {
        expect(existsSync(analysisComponentsDir), 'device-analysis component directory must exist').toBe(true);
        const files = [
            ...sourceFiles(analysisComponentsDir),
            join(diagnosticsComponentsDir, 'DoctorToolCard.vue'),
            join(diagnosticsComponentsDir, 'DoctorRunCard.vue'),
            join(diagnosticsComponentsDir, 'DoctorStartDialog.vue'),
            join(process.cwd(), 'src-vue/settings/components/pages/DoctorPage.vue')
        ];
        const keys = new Set<string>();
        files.forEach((file) => {
            const source = readFileSync(file, 'utf8');
            for (const match of source.matchAll(/'((?:ADMINCONSOLE)\.[A-Z0-9_.]+)'/g)) {
                const key = match[1];
                if (!key.startsWith('ADMINCONSOLE.DIAGNOSTICS')) {
                    continue;
                }
                // Skip dynamic key prefixes ending in '.' or '_'.
                if (key.endsWith('.') || key.endsWith('_')) {
                    continue;
                }
                keys.add(key);
            }
        });
        expect(keys.size).toBeGreaterThan(40);
        for (const key of Array.from(keys).sort()) {
            const en = lookup(enSettings, key);
            const de = lookup(deSettings, key);
            expect(typeof en, 'EN ' + key).toBe('string');
            expect(typeof de, 'DE ' + key).toBe('string');
            expect(String(en).trim().length, 'EN ' + key).toBeGreaterThan(0);
            expect(String(de).trim().length, 'DE ' + key).toBeGreaterThan(0);
            expect(String(en), 'EN raw key ' + key).not.toBe(key);
            expect(placeholders(String(de)), 'DE placeholders ' + key).toEqual(placeholders(String(en)));
        }
    });
});
