import { describe, expect, it } from 'vitest';
import { existsSync, readFileSync, readdirSync } from 'node:fs';
import { join, resolve } from 'node:path';
import enSettings from '../../src/locale/lang-settings-en.json';
import deSettings from '../../src/locale/lang-settings-de.json';
import {
    DIAGNOSTIC_TOOL_IDS,
    diagnosticBackendErrorKeyToUi,
    diagnosticDeviceAnalysisTextKey,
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

function backendDiagnosticControllerFiles(): string[] {
    const candidates = [
        resolve(process.cwd(), '../eblocker-icapserver/src/main/java/org/eblocker/server/http/controller'),
        resolve(process.cwd(), 'eblocker-icapserver/src/main/java/org/eblocker/server/http/controller')
    ];
    const dir = candidates.find((candidate) => existsSync(candidate));
    expect(dir, 'diagnostic tools controller directory must exist').toBeDefined();
    const files = [
        join(dir!, 'DiagnosticToolsController.java'),
        join(dir!, 'impl/DiagnosticToolsControllerImpl.java')
    ];
    files.forEach((file) => expect(existsSync(file), file).toBe(true));
    return files;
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
        expect(lookup(enSettings, 'ADMINCONSOLE.DIAGNOSTICS.RUNS.NOTIFICATION_PREPARING')).toBe(
            'Preparing capture: {tool}. The run starts automatically and ends {time}.'
        );
        expect(lookup(deSettings, 'ADMINCONSOLE.DIAGNOSTICS.RUNS.NOTIFICATION_PREPARING')).toBe(
            'Aufzeichnung wird vorbereitet: {tool}. Der Lauf startet automatisch und endet {time}.'
        );
        expect(lookup(enSettings, 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.PRE_ROLL_SUMMARY_NOTE')).toContain(
            'merged events captured while preparing: {events}'
        );
        expect(lookup(deSettings, 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.PRE_ROLL_SUMMARY_NOTE')).toContain(
            'zusammengeführte Ereignisse aus der Vorbereitung: {events}'
        );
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

    it('translates every DEVICE_ANALYSIS start-confirmation and note key from the backend registry', () => {
        const registry = readFileSync(join(backendDiagnosticsDir(), 'DiagnosticToolRegistry.java'), 'utf8');
        const found: string[] = [];
        for (const match of registry.matchAll(/KEY_PREFIX\s*\+\s*"(deviceAnalysis\.(?:privacyNote|notRecordedNote|visibilityNote|retentionNote))"/g)) {
            found.push('adminconsole.diagnostics.tools.' + match[1]);
        }
        expect(found.sort()).toEqual([
            'adminconsole.diagnostics.tools.deviceAnalysis.notRecordedNote',
            'adminconsole.diagnostics.tools.deviceAnalysis.privacyNote',
            'adminconsole.diagnostics.tools.deviceAnalysis.retentionNote',
            'adminconsole.diagnostics.tools.deviceAnalysis.visibilityNote'
        ]);
        for (const backendKey of found) {
            const localeKey = diagnosticToolLocaleKey(backendKey);
            expect(localeKey).toMatch(/^ADMINCONSOLE\.DIAGNOSTICS\.TOOLS\.DEVICE_ANALYSIS\.(PRIVACY|NOT_RECORDED|VISIBILITY|RETENTION)_NOTE$/);
            const en = lookup(enSettings, localeKey);
            const de = lookup(deSettings, localeKey);
            expect(typeof en, 'EN ' + localeKey).toBe('string');
            expect(typeof de, 'DE ' + localeKey).toBe('string');
            expect(String(en).trim().length).toBeGreaterThan(0);
            expect(String(de).trim().length).toBeGreaterThan(0);
        }
        expect(lookup(enSettings, 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.PRE_ROLL_NOTE')).toContain('not a guaranteed {seconds}-second pre-start capture');
        expect(lookup(deSettings, 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.PRE_ROLL_NOTE')).toContain('keine garantierte Erfassung über {seconds} Sekunden vor dem Start');
        expect(lookup(enSettings, 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.STATE_PREPARING')).toBe('Preparing');
        expect(lookup(deSettings, 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.STATE_PREPARING')).toBe('Wird vorbereitet');
        expect(lookup(enSettings, 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.LAYER_PF')).toContain('Personal Firewall (PF)');
        expect(lookup(deSettings, 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.LAYER_PF')).toContain('Persönliche Firewall (PF)');
        expect(lookup(enSettings, 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.DEVICE_ANALYSIS.PRIVACY_NOTE')).toBe(
            'Domains, IP addresses, resolvers, decisions, timestamps — no content, no URL paths, no headers, no packet captures'
        );
        expect(lookup(deSettings, 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.DEVICE_ANALYSIS.PRIVACY_NOTE')).toBe(
            'Domains, IP-Adressen, Resolver, Entscheidungen, Zeitpunkte — keine Inhalte, keine URL-Pfade, keine Header, keine Paketmitschnitte'
        );
        for (const staleKey of [
            'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.PRE_ROLL_UNSUPPORTED',
            'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.PRE_ROLL_SYNC_START',
            'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.PRE_ROLL_UNKNOWN'
        ]) {
            expect(lookup(enSettings, staleKey), 'stale EN ' + staleKey).toBeUndefined();
            expect(lookup(deSettings, staleKey), 'stale DE ' + staleKey).toBeUndefined();
        }
        for (const key of [
            'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.PRE_ROLL_NOTE',
            'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.PRE_ROLL_SUMMARY_NOTE',
            'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.PRE_ROLL_NOT_SUPPORTED',
            'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.STATE_PREPARING',
            'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.PREPARING_BANNER',
            'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.BANNER_ENDED_BEFORE_RUNNING',
            'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SUMMARY.PREPARING',
            'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.LAYER_PF',
            'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.DIALOG_CAVEAT_LAG',
            'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.NO_MEASUREMENT',
            'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.LIST_REMOVED',
            'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.RULE_REMOVED',
            'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.INSUFFICIENT_DATA',
            'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.DESCRIPTIVE_ONLY',
            'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.COMPARISON.NO_REFERENCE',
            'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXPORT.NOT_INCLUDED_IN_REPORT'
        ]) {
            expect(typeof lookup(enSettings, key), 'EN ' + key).toBe('string');
            expect(typeof lookup(deSettings, key), 'DE ' + key).toBe('string');
        }
    });

    it('maps every backend diagnostic error key to a translated UI key', () => {
        const dir = backendDiagnosticsDir();
        const found = new Set<string>();
        const scanSource = (source: string): void => {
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
        };
        readdirSync(dir).filter((file) => file.endsWith('.java')).forEach((file) => {
            scanSource(readFileSync(join(dir, file), 'utf8'));
        });
        backendDiagnosticControllerFiles().forEach((file) => {
            scanSource(readFileSync(file, 'utf8'));
        });
        const expectedBackendKeys = [
            'adminconsole.developer.error.inactive',
            'adminconsole.diagnostics.abortUnavailable',
            'adminconsole.diagnostics.error.bodyTooLarge',
            'adminconsole.diagnostics.error.conflictActiveDevice',
            'adminconsole.diagnostics.error.conflictActiveDiagnosticsReport',
            'adminconsole.diagnostics.error.conflictActiveException',
            'adminconsole.diagnostics.error.conflictActiveManualRecording',
            'adminconsole.diagnostics.error.conflictActiveTorProbe',
            'adminconsole.diagnostics.error.conflictMaxConcurrent',
            'adminconsole.diagnostics.error.deviceRequired',
            'adminconsole.diagnostics.error.exceptionLimit',
            'adminconsole.diagnostics.error.interrupted',
            'adminconsole.diagnostics.error.invalidDevice',
            'adminconsole.diagnostics.error.invalidException',
            'adminconsole.diagnostics.error.invalidMarker',
            'adminconsole.diagnostics.error.invalidOrigin',
            'adminconsole.diagnostics.error.invalidParams',
            'adminconsole.diagnostics.error.invalidRequest',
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
        const errorKeys = Array.from(found).filter((key) => key.startsWith('adminconsole.diagnostics.error.')
            || key === 'adminconsole.diagnostics.abortUnavailable'
            || key === 'adminconsole.developer.error.inactive');
        const labelKeys = Array.from(found).filter((key) => key.startsWith('adminconsole.diagnostics.deviceAnalysis.'));
        expect(errorKeys.length + labelKeys.length, 'all backend keys classified').toBe(found.size);
        const uiKeys = new Set<string>();
        for (const backendKey of errorKeys.sort()) {
            const uiKey = diagnosticBackendErrorKeyToUi(backendKey);
            expect(uiKey, backendKey).toMatch(/^ADMINCONSOLE\.DIAGNOSTICS\.ERRORS\.[A-Z_]+$/);
            expect(uiKey, 'non-vacuous error mapping for ' + backendKey).not.toBe('ADMINCONSOLE.DIAGNOSTICS.ERRORS.UNKNOWN');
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
        expect(uiKeys.has('ADMINCONSOLE.DIAGNOSTICS.ERRORS.INVALID_EXCEPTION')).toBe(true);
        expect(uiKeys.has('ADMINCONSOLE.DIAGNOSTICS.ERRORS.CONFLICT_ACTIVE_EXCEPTION')).toBe(true);
        expect(uiKeys.has('ADMINCONSOLE.DIAGNOSTICS.ERRORS.EXCEPTION_LIMIT')).toBe(true);
        expect(uiKeys.has('ADMINCONSOLE.DIAGNOSTICS.ERRORS.CONFLICT_ACTIVE_TOR_PROBE')).toBe(true);

        const expectedLabelKeys = [
            'adminconsole.diagnostics.deviceAnalysis.comparison.descriptiveOnly',
            'adminconsole.diagnostics.deviceAnalysis.comparison.insufficientData',
            'adminconsole.diagnostics.deviceAnalysis.comparison.noReference',
            'adminconsole.diagnostics.deviceAnalysis.export.notIncludedInReport',
            'adminconsole.diagnostics.deviceAnalysis.listRemoved',
            'adminconsole.diagnostics.deviceAnalysis.noMeasurement',
            'adminconsole.diagnostics.deviceAnalysis.ruleRemoved'
        ];
        expect(labelKeys.sort()).toEqual(expectedLabelKeys);
        for (const backendKey of labelKeys) {
            const textKey = diagnosticDeviceAnalysisTextKey(backendKey);
            expect(textKey, backendKey).toMatch(/^ADMINCONSOLE\.DIAGNOSTICS\.DEVICE_ANALYSIS\.[A-Z_.]+$/);
            expect(textKey).not.toBe('');
            const en = lookup(enSettings, textKey);
            const de = lookup(deSettings, textKey);
            expect(typeof en, 'EN ' + textKey + ' (' + backendKey + ')').toBe('string');
            expect(typeof de, 'DE ' + textKey + ' (' + backendKey + ')').toBe('string');
            expect(String(en).trim().length).toBeGreaterThan(0);
            expect(String(de).trim().length).toBeGreaterThan(0);
            expect(String(en)).not.toBe(textKey);
        }
        const extraKeys = [
            'INVALID_REQUEST', 'INVALID_CONTEXT', 'RANGE_UNAVAILABLE', 'BODY_TOO_LARGE',
            'NETWORK', 'UNKNOWN', 'CONFLICT_TITLE', 'CONFLICT_OPEN_RUN', 'CONFLICT_ACTIVE_RUN',
            'CONFLICT_REASON_DEVICE', 'CONFLICT_REASON_MANUAL_RECORDING',
            'CONFLICT_REASON_DIAGNOSTICS_REPORT', 'CONFLICT_REASON_MAX_CONCURRENT',
            'INVALID_EXCEPTION', 'CONFLICT_ACTIVE_EXCEPTION', 'EXCEPTION_LIMIT', 'CONFLICT_ACTIVE_TOR_PROBE'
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
