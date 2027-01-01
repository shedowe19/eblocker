import { describe, expect, it } from 'vitest';
import { existsSync, readFileSync, readdirSync, statSync } from 'node:fs';
import { join, resolve } from 'node:path';
import enSettings from '../../src/locale/lang-settings-en.json';
import deSettings from '../../src/locale/lang-settings-de.json';
import { createI18n } from '../shared/i18n';
import { settingsMessages } from '../shared/i18n/locales';
import {
    availabilityLabelKey,
    availabilityText,
    eventSourceLabelKey,
    eventSourceText
} from '../settings/components/doctor/device-analysis/deviceAnalysisFormat';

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

function repoPath(rel: string): string {
    const candidates = [
        resolve(process.cwd(), '..', rel),
        resolve(process.cwd(), rel)
    ];
    const found = candidates.find((candidate) => existsSync(candidate));
    expect(found, 'backend repository file ' + rel).toBeDefined();
    return found!;
}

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
        ['DNS', 'PATTERN', 'HTTPS', 'PF', 'UNKNOWN'].forEach((layer) => {
            dynamicKeys.push('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.LAYER_' + layer);
        });
        ['MANUAL', 'EXPIRED', 'RUN_END', 'RUN_CANCEL', 'RUN_EXPIRE', 'RESTART', 'RUN_FAILED'].forEach((reason) => {
            dynamicKeys.push('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.END_REASON_' + reason);
        });
        ['MEASURED', 'NOT_INSTRUMENTED', 'NO_DATA', 'DROPPED', 'EXPIRED', 'PRIVACY_DISABLED', 'UNKNOWN_VALUE'].forEach((state) => {
            dynamicKeys.push('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.AVAILABILITY.' + state);
        });
        ['REQUEST_HANDLER', 'PATTERN', 'ICAP', 'TOR_PROBE', 'RUN_API', 'TLS_FORWARDER', 'QUIC_PROXY', 'UNKNOWN_VALUE'].forEach((source) => {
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

    it('maps every real backend event source literal to a localized label and keeps unknown fallback', () => {
        const sources = new Set<string>();
        const collect = (rel: string, pattern: RegExp): void => {
            const source = readFileSync(repoPath(rel), 'utf8');
            let matched = 0;
            for (const match of source.matchAll(pattern)) {
                if (match[1]) {
                    sources.add(match[1]);
                    matched += 1;
                }
            }
            expect(matched, 'backend source literals in ' + rel).toBeGreaterThan(0);
        };
        collect(
            'eblocker-icapserver/src/main/java/org/eblocker/server/common/recorder/DeviceEventInstrumentationRegistry.java',
            /SOURCE_[A-Z_]+\s*=\s*"([^"]+)"/g
        );
        collect('eblocker-tls-forwarder/main.go', /newDeviceEventSink\("([^"]+)"/g);
        collect('eblocker-quic-proxy/main.go', /newDeviceEventSink\("([^"]+)"/g);
        collect(
            'eblocker-icapserver/src/main/java/org/eblocker/server/common/blacklist/RequestHandler.java',
            /record(?:DnsQuery|FilterDecision|Abort)\([^;]*?"([a-z-]+)"\s*\)/g
        );
        collect(
            'eblocker-icapserver/src/main/java/org/eblocker/server/icap/transaction/processor/filter/PatternBlockerUtils.java',
            /record(?:FilterDecision|Abort)\([^;]*?"([a-z-]+)"\s*\)/g
        );
        collect(
            'eblocker-icapserver/src/main/java/org/eblocker/server/icap/transaction/TransactionHandler.java',
            /record(?:Abort|ConnectTcp)\([^;]*?"([a-z-]+)"\s*\)/g
        );
        collect(
            'eblocker-icapserver/src/main/java/org/eblocker/server/common/diagnostics/TorProbeToolRunner.java',
            /SOURCE\s*=\s*"([^"]+)"/g
        );
        collect(
            'eblocker-icapserver/src/main/java/org/eblocker/server/common/recorder/DeviceEventRecorder.java',
            /fields\.source\s*=\s*"([^"]+)"/g
        );

        const expectedSources = [
            'icap', 'pattern', 'quic-proxy', 'request-handler', 'run-api', 'tls-forwarder', 'tor-probe'
        ];
        expect(Array.from(sources).sort()).toEqual(expectedSources);

        const enI18n = createI18n(settingsMessages, 'en');
        const deI18n = createI18n(settingsMessages, 'de');
        const expectedKeys: Record<string, string> = {
            'request-handler': 'REQUEST_HANDLER',
            'pattern': 'PATTERN',
            'icap': 'ICAP',
            'tor-probe': 'TOR_PROBE',
            'run-api': 'RUN_API',
            'tls-forwarder': 'TLS_FORWARDER',
            'quic-proxy': 'QUIC_PROXY'
        };
        for (const source of expectedSources) {
            const key = eventSourceLabelKey(source);
            expect(key, source).toBe('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SOURCE.' + expectedKeys[source]);
            expect(typeof lookup(enSettings, key), 'EN ' + key).toBe('string');
            expect(typeof lookup(deSettings, key), 'DE ' + key).toBe('string');
            const enLabel = eventSourceText(source, enI18n);
            const deLabel = eventSourceText(source, deI18n);
            expect(enLabel, source).not.toContain('unknown (');
            expect(deLabel, source).not.toContain('unbekannt (');
            expect(enLabel, source).not.toContain('ADMINCONSOLE.');
            expect(deLabel, source).not.toContain('ADMINCONSOLE.');
        }
        expect(eventSourceLabelKey('TLS-FORWARDER')).toBe('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SOURCE.TLS_FORWARDER');
        expect(eventSourceText('tls-forwarder', enI18n)).toBe('TLS forwarder');
        expect(eventSourceText('tls-forwarder', deI18n)).toBe('TLS-Forwarder');
        expect(eventSourceText('quic-proxy', enI18n)).toBe('QUIC proxy');
        expect(eventSourceText('quic-proxy', deI18n)).toBe('QUIC-Proxy');

        expect(eventSourceLabelKey('brand-new-source')).toBe('');
        expect(eventSourceText('brand-new-source', enI18n)).toBe('unknown (brand-new-source)');
        expect(eventSourceText('brand-new-source', deI18n)).toBe('unbekannt (brand-new-source)');

        expect(availabilityLabelKey('measured')).toBe('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.AVAILABILITY.MEASURED');
        expect(availabilityText('measured', enI18n)).toBe('measured');
        expect(availabilityText('measured', deI18n)).toBe('gemessen');
        expect(availabilityText('brand-new-availability', enI18n)).toBe('unknown (brand-new-availability)');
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
