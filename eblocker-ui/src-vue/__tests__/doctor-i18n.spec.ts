import { describe, expect, it } from 'vitest';
import { existsSync, readFileSync, readdirSync } from 'node:fs';
import { join, resolve } from 'node:path';
import enSettings from '../../src/locale/lang-settings-en.json';
import deSettings from '../../src/locale/lang-settings-de.json';
import {
    DIAGNOSTIC_TOOL_IDS,
    diagnosticBackendErrorKeyToUi,
    diagnosticToolLocaleKey
} from '../settings/services/diagnosticTools';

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

function backendDiagnosticsDir(): string {
    const candidates = [
        resolve(process.cwd(), '../eblocker-icapserver/src/main/java/org/eblocker/server/common/diagnostics'),
        resolve(process.cwd(), 'eblocker-icapserver/src/main/java/org/eblocker/server/common/diagnostics')
    ];
    const dir = candidates.find((candidate) => existsSync(candidate));
    expect(dir, 'diagnostics backend source directory must exist').toBeDefined();
    return dir!;
}

describe('Doctor diagnostics i18n', () => {
    it('provides identical ADMINCONSOLE.DIAGNOSTICS keys and placeholders in English and German', () => {
        const en = flatten((enSettings as any).ADMINCONSOLE.DIAGNOSTICS || {});
        const de = flatten((deSettings as any).ADMINCONSOLE.DIAGNOSTICS || {});
        const enKeys = Object.keys(en).sort();
        const deKeys = Object.keys(de).sort();
        expect(enKeys.length).toBeGreaterThan(150);
        expect(deKeys).toEqual(enKeys);
        for (const key of enKeys) {
            expect(en[key].trim(), 'EN ' + key).not.toBe('');
            expect(de[key].trim(), 'DE ' + key).not.toBe('');
            expect(placeholders(de[key]), 'DE placeholders ' + key).toEqual(placeholders(en[key]));
        }
        expect(lookup(enSettings, 'ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.OPEN_IN_DOCTOR')).toBe('Open in Doctor');
        expect(lookup(deSettings, 'ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.OPEN_IN_DOCTOR')).toBe('Im Doktor öffnen');
        expect(lookup(enSettings, 'ADMINCONSOLE.DIAGNOSTICS.HEADER.ACTIVE_RUNS')).toBe('Recording running · ends {time}');
        expect(lookup(deSettings, 'ADMINCONSOLE.DIAGNOSTICS.HEADER.ACTIVE_RUNS')).toBe('Aufzeichnung läuft · endet {time}');
    });

    it('translates every backend tool descriptor key in both languages', () => {
        const dir = backendDiagnosticsDir();
        const registry = readFileSync(join(dir, 'DiagnosticToolRegistry.java'), 'utf8');
        const backendKeys: string[] = [];
        for (const match of registry.matchAll(/KEY_PREFIX\s*\+\s*"([A-Za-z0-9]+)\.(name|description)"/g)) {
            backendKeys.push('adminconsole.diagnostics.tools.' + match[1] + '.' + match[2]);
        }
        expect(backendKeys.length).toBe(DIAGNOSTIC_TOOL_IDS.length * 2);
        const expectedTools = [
            'doctorDiagnosis', 'ping', 'traceroute', 'dnsQuery', 'systemInfo', 'diagnosticsReport',
            'manualRecording', 'pfDomainRecording', 'sslErrorRecording', 'torProbe', 'deviceAnalysis'
        ];
        for (const camel of expectedTools) {
            expect(backendKeys).toContain('adminconsole.diagnostics.tools.' + camel + '.name');
            expect(backendKeys).toContain('adminconsole.diagnostics.tools.' + camel + '.description');
        }
        for (const backendKey of backendKeys) {
            const localeKey = diagnosticToolLocaleKey(backendKey);
            const en = lookup(enSettings, localeKey);
            const de = lookup(deSettings, localeKey);
            expect(typeof en, 'EN ' + localeKey).toBe('string');
            expect(typeof de, 'DE ' + localeKey).toBe('string');
            expect(String(en).trim().length, 'EN ' + localeKey).toBeGreaterThan(0);
            expect(String(de).trim().length, 'DE ' + localeKey).toBeGreaterThan(0);
            expect(String(en)).not.toBe(localeKey);
        }
        for (const toolId of DIAGNOSTIC_TOOL_IDS) {
            expect(typeof lookup(enSettings, 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.' + toolId + '.NAME')).toBe('string');
            expect(typeof lookup(deSettings, 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.' + toolId + '.NAME')).toBe('string');
            expect(typeof lookup(enSettings, 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.' + toolId + '.DESCRIPTION')).toBe('string');
            expect(typeof lookup(deSettings, 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.' + toolId + '.DESCRIPTION')).toBe('string');
        }
    });

    it('maps every backend diagnostic error key to a translated UI key', () => {
        const dir = backendDiagnosticsDir();
        const found = new Set<string>();
        readdirSync(dir).filter((file) => file.endsWith('.java')).forEach((file) => {
            const source = readFileSync(join(dir, file), 'utf8');
            for (const match of source.matchAll(/adminconsole\.diagnostics\.[A-Za-z0-9_.]*/g)) {
                const key = match[0].replace(/\.+$/, '');
                if (key === 'adminconsole.diagnostics.tools' || key.startsWith('adminconsole.diagnostics.tools.')) {
                    continue;
                }
                if (key === 'adminconsole.diagnostics.' || key === 'adminconsole.diagnostics') {
                    continue;
                }
                found.add(key);
            }
            for (const match of source.matchAll(/adminconsole\.developer\.error\.inactive/g)) {
                found.add(match[0]);
            }
        });
        const expectedBackendKeys = [
            'adminconsole.developer.error.inactive',
            'adminconsole.diagnostics.abortUnavailable',
            'adminconsole.diagnostics.error.conflictActiveDevice',
            'adminconsole.diagnostics.error.conflictActiveDiagnosticsReport',
            'adminconsole.diagnostics.error.conflictActiveManualRecording',
            'adminconsole.diagnostics.error.conflictMaxConcurrent',
            'adminconsole.diagnostics.error.deviceRequired',
            'adminconsole.diagnostics.error.interrupted',
            'adminconsole.diagnostics.error.invalidDevice',
            'adminconsole.diagnostics.error.invalidMarker',
            'adminconsole.diagnostics.error.invalidOrigin',
            'adminconsole.diagnostics.error.invalidParams',
            'adminconsole.diagnostics.error.invalidState',
            'adminconsole.diagnostics.error.invalidTool',
            'adminconsole.diagnostics.error.markerLimit',
            'adminconsole.diagnostics.error.notFound',
            'adminconsole.diagnostics.error.runFailed',
            'adminconsole.diagnostics.error.timeout',
            'adminconsole.diagnostics.error.toolNotFound'
        ];
        for (const expected of expectedBackendKeys) {
            expect(Array.from(found), 'scanned backend error key ' + expected).toContain(expected);
        }
        const uiKeys = new Set<string>();
        for (const backendKey of Array.from(found).sort()) {
            const uiKey = diagnosticBackendErrorKeyToUi(backendKey);
            expect(uiKey, backendKey).toMatch(/^ADMINCONSOLE\.DIAGNOSTICS\.ERRORS\.[A-Z_]+$/);
            uiKeys.add(uiKey);
            const en = lookup(enSettings, uiKey);
            const de = lookup(deSettings, uiKey);
            expect(typeof en, 'EN ' + uiKey + ' (' + backendKey + ')').toBe('string');
            expect(typeof de, 'DE ' + uiKey + ' (' + backendKey + ')').toBe('string');
            expect(String(en).trim().length).toBeGreaterThan(0);
            expect(String(de).trim().length).toBeGreaterThan(0);
            expect(String(en)).not.toBe(uiKey);
        }
        expect(uiKeys.size).toBeGreaterThanOrEqual(expectedBackendKeys.length);
        const extraKeys = [
            'INVALID_REQUEST', 'INVALID_CONTEXT', 'RANGE_UNAVAILABLE', 'BODY_TOO_LARGE',
            'NETWORK', 'UNKNOWN', 'CONFLICT_TITLE', 'CONFLICT_OPEN_RUN', 'CONFLICT_ACTIVE_RUN',
            'CONFLICT_REASON_DEVICE', 'CONFLICT_REASON_MANUAL_RECORDING',
            'CONFLICT_REASON_DIAGNOSTICS_REPORT', 'CONFLICT_REASON_MAX_CONCURRENT'
        ];
        for (const suffix of extraKeys) {
            const key = 'ADMINCONSOLE.DIAGNOSTICS.ERRORS.' + suffix;
            expect(typeof lookup(enSettings, key), 'EN ' + key).toBe('string');
            expect(typeof lookup(deSettings, key), 'DE ' + key).toBe('string');
        }
    });

    it('keeps all run state, stop reason and placeholder reason translations in both languages', () => {
        const states = ['PENDING', 'RUNNING', 'COMPLETED', 'FAILED', 'CANCELLED', 'EXPIRED', 'INTERRUPTED'];
        const stopReasons = ['END', 'CANCEL', 'EXPIRE', 'INTERRUPT', 'EXTERNAL', 'LIMIT'];
        const skipReasons = ['ALREADY_STOPPED', 'OWNERSHIP_MISMATCH', 'OWNERSHIP_UNKNOWN', 'STOP_FAILED'];
        const placeholders = ['ISSUE_92_TOR_DOKTOR_PENDING', 'ISSUE_99_DEVICE_ANALYSIS_PENDING', 'UNKNOWN'];
        for (const suffix of states) {
            for (const key of ['ADMINCONSOLE.DIAGNOSTICS.RUNS.STATE_' + suffix]) {
                expect(typeof lookup(enSettings, key), 'EN ' + key).toBe('string');
                expect(typeof lookup(deSettings, key), 'DE ' + key).toBe('string');
            }
        }
        for (const suffix of stopReasons) {
            const key = 'ADMINCONSOLE.DIAGNOSTICS.RUNS.STOP_REASON_' + suffix;
            expect(typeof lookup(enSettings, key), 'EN ' + key).toBe('string');
            expect(typeof lookup(deSettings, key), 'DE ' + key).toBe('string');
        }
        for (const suffix of skipReasons) {
            const key = 'ADMINCONSOLE.DIAGNOSTICS.RUNS.STOP_SKIPPED_' + suffix;
            expect(typeof lookup(enSettings, key), 'EN ' + key).toBe('string');
            expect(typeof lookup(deSettings, key), 'DE ' + key).toBe('string');
        }
        for (const suffix of placeholders) {
            const key = 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.PLACEHOLDER_REASON_' + suffix;
            expect(typeof lookup(enSettings, key), 'EN ' + key).toBe('string');
            expect(typeof lookup(deSettings, key), 'DE ' + key).toBe('string');
        }
        expect(lookup(enSettings, 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.PLACEHOLDER_REASON_ISSUE_92_TOR_DOKTOR_PENDING')).toContain('#92');
        expect(lookup(deSettings, 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.PLACEHOLDER_REASON_ISSUE_99_DEVICE_ANALYSIS_PENDING')).toContain('#99');
    });
});
