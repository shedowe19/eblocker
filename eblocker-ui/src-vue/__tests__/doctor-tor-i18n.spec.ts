import { describe, expect, it } from 'vitest';
import { existsSync, readFileSync, readdirSync } from 'node:fs';
import { join, resolve } from 'node:path';
import enSettings from '../../src/locale/lang-settings-en.json';
import deSettings from '../../src/locale/lang-settings-de.json';
import {
    diagnosticBackendErrorKeyToUi,
    diagnosticConflictReasonKey
} from '../settings/services/diagnosticTools';
import {
    torBackendKeyToUi,
    torBootstrapReasonKey,
    torCapabilityKey,
    torControlErrorKey,
    torDeviceStateKey,
    torDisturbanceLevelKey,
    torExitReasonKey,
    torFamilyKey,
    torNoteKey,
    torOutcomeKey,
    torProbeDetailKey,
    torProbeErrorKey,
    torProbeMethodKey,
    torProbePhaseKey,
    torProbeScopeKey,
    torProbeStrictReasonKey,
    torProbeStrictResultKey,
    torSinceLabelKey,
    torStrictBlockKey,
    torStrictEndpointErrorKey,
    torStrictModeReasonKey,
    torStrictStateKey,
    torWarningKey
} from '../settings/services/torStatus';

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

const enFlat = flatten(enSettings as any);
const deFlat = flatten(deSettings as any);

function expectKey(key: string): void {
    const en = lookup(enSettings, key);
    const de = lookup(deSettings, key);
    expect(typeof en, 'EN ' + key).toBe('string');
    expect(typeof de, 'DE ' + key).toBe('string');
    expect(String(en).trim().length, 'EN non-empty ' + key).toBeGreaterThan(0);
    expect(String(de).trim().length, 'DE non-empty ' + key).toBeGreaterThan(0);
    expect(String(en), 'EN not raw key ' + key).not.toBe(key);
    expect(String(de), 'DE not raw key ' + key).not.toBe(key);
    expect(placeholders(String(de)), 'placeholders ' + key).toEqual(placeholders(String(en)));
}

function backendRoot(relative: string): string {
    const candidates = [
        resolve(process.cwd(), '../eblocker-icapserver/src/main/java/org/eblocker/server/common/' + relative),
        resolve(process.cwd(), 'eblocker-icapserver/src/main/java/org/eblocker/server/common/' + relative)
    ];
    const dir = candidates.find((candidate) => existsSync(candidate));
    expect(dir, 'backend directory ' + relative + ' must exist').toBeDefined();
    return dir!;
}

function readBackendTree(relative: string): string {
    const dir = backendRoot(relative);
    return readdirSync(dir)
        .filter((file) => file.endsWith('.java'))
        .map((file) => readFileSync(join(dir, file), 'utf8'))
        .join('\n');
}

const torBackendSource = readBackendTree('tor');
const diagnosticsBackendSource = readBackendTree('diagnostics');
const allBackendSource = torBackendSource + '\n' + diagnosticsBackendSource;

describe('Tor Doctor i18n parity', () => {
    it('keeps complete DE/EN parity and placeholders in the new Tor namespaces', () => {
        const enKeys = Object.keys(enFlat).sort();
        const deKeys = Object.keys(deFlat).sort();
        expect(enKeys).toEqual(deKeys);
        expect(enKeys.length).toBeGreaterThan(5400);

        const prefixes = [
            'ADMINCONSOLE.DOCTOR.TOR.',
            'ADMINCONSOLE.DIAGNOSTICS.TOR.',
            'ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.'
        ];
        const counts: Record<string, number> = {};
        for (const prefix of prefixes) {
            const keys = enKeys.filter((key) => key.startsWith(prefix));
            const deOnly = deKeys.filter((key) => key.startsWith(prefix));
            counts[prefix] = keys.length;
            expect(keys.length, prefix).toBeGreaterThan(30);
            expect(deOnly).toEqual(keys);
            for (const key of keys) {
                expect(enFlat[key].trim(), 'EN ' + key).not.toBe('');
                expect(deFlat[key].trim(), 'DE ' + key).not.toBe('');
                expect(placeholders(deFlat[key]), 'DE placeholders ' + key).toEqual(placeholders(enFlat[key]));
                expect(enFlat[key], 'EN not key ' + key).not.toBe(key);
                expect(deFlat[key], 'DE not key ' + key).not.toBe(key);
            }
        }
        expect(counts['ADMINCONSOLE.DOCTOR.TOR.']).toBeGreaterThanOrEqual(280);
        expect(lookup(enSettings, 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.TOR_PROBE.DESCRIPTION')).not.toContain('#92');
        expect(lookup(deSettings, 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.TOR_PROBE.DESCRIPTION')).not.toContain('#92');
        expect(lookup(enSettings, 'ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.TOR_DOCTOR_NOTE')).toContain('Tor Doctor');
        expect(lookup(deSettings, 'ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.TOR_DOCTOR_NOTE')).toContain('Tor-Doktor');
    });
});

describe('Tor Doctor backend key and token scan', () => {
    it('maps every backend Tor label/message key found in source to a translated DE/EN key', () => {
        const found = new Set<string>();
        for (const match of torBackendSource.matchAll(/adminconsole\.doctor\.tor\.[A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)*/g)) {
            found.add(match[0]);
        }
        expect(found.size).toBeGreaterThan(20);
        const dynamicPrefixes = [
            'adminconsole.doctor.tor.dns.step.device',
            'adminconsole.doctor.tor.dns.step.eblockerDns',
            'adminconsole.doctor.tor.dns.step.resolver',
            'adminconsole.doctor.tor.dns.step.torDnsPort',
            'adminconsole.doctor.tor.dns.step.torExit',
            'adminconsole.doctor.tor.probe.detail'
        ];
        const expanded: string[] = [
            'adminconsole.doctor.tor.dns.step.device.routed',
            'adminconsole.doctor.tor.dns.step.device.tor_disabled',
            'adminconsole.doctor.tor.dns.step.device.not_routed',
            'adminconsole.doctor.tor.dns.step.device.device_disabled',
            'adminconsole.doctor.tor.dns.step.eblockerDns.enabled',
            'adminconsole.doctor.tor.dns.step.eblockerDns.disabled',
            'adminconsole.doctor.tor.dns.step.resolver.tor',
            'adminconsole.doctor.tor.dns.step.resolver.upstream',
            'adminconsole.doctor.tor.dns.step.torDnsPort.used',
            'adminconsole.doctor.tor.dns.step.torDnsPort.not_used',
            'adminconsole.doctor.tor.dns.step.torExit.not_used',
            'adminconsole.doctor.tor.dns.step.torExit.unknown',
            'adminconsole.doctor.tor.dns.step.torExit.ready',
            'adminconsole.doctor.tor.dns.step.torExit.circuit_missing'
        ];
        for (const prefix of dynamicPrefixes) {
            expect(torBackendSource, 'backend prefix ' + prefix).toContain(prefix + '.');
            if (prefix.endsWith('probe.detail')) {
                for (const reason of ['timeout', 'aborted', 'unexpected_answer', 'unreachable', 'servfail', 'refused', 'nxdomain', 'invalid_response', 'no_addresses', 'probe_error', 'ipv6_unavailable', 'no_route', 'no_address', 'dns_lookup_failed', 'connection_error']) {
                    expanded.push(prefix + '.' + reason);
                }
            }
        }
        const statusKeys = [
            'ready', 'bootstrapping', 'circuitNotEstablished', 'controlUnavailable',
            'torDisabled', 'notRouted', 'deviceDisabled', 'unknown'
        ].map((suffix) => 'adminconsole.doctor.tor.status.' + suffix);
        const fullKeys = [
            'adminconsole.doctor.tor.latency.notMeasured',
            'adminconsole.doctor.tor.disturbance.none',
            'adminconsole.doctor.tor.disturbance.present',
            'adminconsole.doctor.tor.note.tlsQuicBypass',
            'adminconsole.doctor.tor.strictMode.deferred',
            ...statusKeys,
            ...expanded
        ];
        for (const key of fullKeys) {
            const uiKey = torBackendKeyToUi(key);
            expect(uiKey, key).toBeTruthy();
            expectKey(uiKey!);
        }
        // Status query error keys use the dedicated Tor error namespace in the UI.
        expect(torBackendSource).toContain('adminconsole.doctor.tor.error.invalidRequest');
        expect(torBackendSource).toContain('adminconsole.doctor.tor.error.requestTooLarge');
        expectKey('ADMINCONSOLE.DIAGNOSTICS.TOR.ERROR.INVALID_REQUEST');
        expectKey('ADMINCONSOLE.DIAGNOSTICS.TOR.ERROR.REQUEST_TOO_LARGE');
    });

    it('translates every backend Tor warning, note, state, reason and probe token', () => {
        const warnings = [
            'tor_control_unavailable', 'device_not_routed_through_tor', 'tor_disabled', 'device_disabled',
            'exit_country_mismatch', 'exit_country_unknown', 'no_local_geoip', 'no_circuit',
            'dns_not_over_tor', 'dns_tor_without_tor_routing'
        ];
        for (const token of warnings) {
            expect(torBackendSource, 'warning token ' + token).toContain(token);
            expectKey(torWarningKey(token));
        }
        const notes = [
            'tls_quic_bypass_not_inspected', 'ipv6_not_carried_by_tor', 'probes_host_scope_only',
            'strict_mode_enforcement_deferred', 'strict_mode_enforced', 'device_not_using_tor',
            'strict_abort_interrupts_tor_globally'
        ];
        for (const token of notes) {
            expect(allBackendSource, 'note token ' + token).toContain(token);
            expectKey(torNoteKey(token));
        }
        for (const token of ['routed', 'tor_disabled', 'not_routed', 'device_disabled']) {
            expect(torBackendSource, 'device state ' + token).toContain(token);
            expectKey(torDeviceStateKey(token));
        }
        for (const token of ['control_unavailable', 'bootstrap_phase_unavailable', 'tor_disabled', 'not_routed', 'device_disabled']) {
            expect(torBackendSource, 'bootstrap reason ' + token).toContain(token);
            expectKey(torBootstrapReasonKey(token));
        }
        for (const token of ['control_unavailable', 'cookie_unavailable', 'auth_failed', 'timeout', 'eof', 'protocol_error', 'setevents_failed']) {
            expect(torBackendSource, 'control error ' + token).toContain(token);
            expectKey(torControlErrorKey(token));
        }
        for (const token of ['no_built_circuit', 'relay_lookup_failed', 'no_local_geoip', 'country_unknown', 'control_unavailable', 'tor_disabled', 'not_routed', 'device_disabled']) {
            expect(torBackendSource, 'exit reason ' + token).toContain(token);
            expectKey(torExitReasonKey(token));
        }
        for (const token of ['over_tor', 'direct', 'blocked', 'unsupported', 'failed']) {
            expect(torBackendSource, 'outcome ' + token).toContain(token);
            expectKey(torOutcomeKey(token));
        }
        for (const token of ['tor_dns', 'direct_host']) {
            expect(torBackendSource, 'method ' + token).toContain(token);
            expectKey(torProbeMethodKey(token));
        }
        for (const token of ['device_dns', 'device_tcp', 'tor_transport']) {
            expectKey(torProbeMethodKey(token));
        }
        for (const token of ['tor_path', 'host']) {
            expect(torBackendSource, 'scope ' + token).toContain(token);
            expectKey(torProbeScopeKey(token));
        }
        expectKey(torProbeScopeKey('device'));
        for (const token of ['path', 'strict_abort']) {
            expect(torBackendSource, 'phase ' + token).toContain(token);
            expectKey(torProbePhaseKey(token));
        }
        for (const token of ['ipv4', 'ipv6']) {
            expect(torBackendSource, 'family ' + token).toContain(token);
            expectKey(torFamilyKey(token));
        }
        for (const reason of ['timeout', 'aborted', 'unexpected_answer', 'unreachable', 'servfail', 'refused', 'nxdomain', 'invalid_response', 'no_addresses', 'probe_error', 'ipv6_unavailable', 'no_route', 'no_address', 'dns_lookup_failed', 'connection_error']) {
            expectKey(torProbeDetailKey(null, reason));
            expectKey(torProbeDetailKey('adminconsole.doctor.tor.probe.detail.' + reason, null));
        }
        for (const reason of ['probe_helper_unavailable', 'helper_timeout', 'probe_helper_failed', 'invalid_output', 'unexpected_connection', 'trans_port_rejected']) {
            expectKey(torProbeDetailKey(null, reason));
            expectKey(torProbeDetailKey('adminconsole.doctor.tor.probe.detail.' + reason, null));
        }
        expect(torProbeDetailKey('adminconsole.doctor.tor.probe.detail.unknown_token', null)).toBe('ADMINCONSOLE.DOCTOR.TOR.PROBE.DETAIL.UNKNOWN_TOKEN');
        for (const token of ['restore_failed', 'aborted', 'timeout', 'unsupported', 'strict_mode_not_enforced', 'strict_mode_not_enabled', 'strict_enforcement_not_applied', 'restore_unverified', 'failed', 'passed']) {
            expect(torBackendSource, 'strict result ' + token).toContain(token);
            expectKey(torProbeStrictResultKey(token));
        }
        expectKey(torProbeStrictResultKey('device_probe_unavailable'));
        expectKey(torNoteKey('device_bound_probe_unavailable'));
        for (const token of ['control_unavailable', 'tor_already_disabled', 'interrupt_failed', 'probe_error', 'restore_failed', 'direct_answer_detected', 'probe_incomplete', 'strict_mode_not_enforced', 'strict_mode_not_enabled', 'strict_enforcement_not_applied', 'restore_unverified', 'aborted', 'timeout']) {
            expect(torBackendSource, 'strict reason ' + token).toContain(token);
            expectKey(torProbeStrictReasonKey(token));
        }
        expect(torBackendSource).toContain('strict_mode_enforcement_deferred');
        expectKey(torStrictModeReasonKey('strict_mode_enforcement_deferred'));
        for (const reason of ['strict_disabled', 'device_disabled', 'device_not_using_tor', 'enforcement_pending', 'enforcement_failed']) {
            expectKey(torStrictModeReasonKey(reason));
        }
        expectKey(torProbeStrictReasonKey('device_probe_unavailable'));
        for (const state of ['disabled', 'unknown', 'active', 'outage']) {
            expectKey(torStrictStateKey(state));
        }
        for (const noteKey of ['adminconsole.doctor.tor.strictMode.enforced', 'adminconsole.doctor.tor.strictMode.disabled', 'adminconsole.doctor.tor.strictMode.deviceDisabled', 'adminconsole.doctor.tor.strictMode.notRouted', 'adminconsole.doctor.tor.strictMode.enforcementPending', 'adminconsole.doctor.tor.strictMode.enforcementFailed']) {
            const mapped = torBackendKeyToUi(noteKey);
            expect(mapped, noteKey).toBeTruthy();
            expect(mapped).not.toBe('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.DEFERRED');
            expectKey(mapped!);
        }
        expectKey('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.UNSUPPORTED');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.OUTAGE_WARNING');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.UNKNOWN_WARNING');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_NOT_ENFORCED_BANNER');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_MODE_NOT_ENABLED_BANNER');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_ENFORCEMENT_NOT_APPLIED_BANNER');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_DEVICE_PROBE_UNAVAILABLE_BANNER');
        expectKey('ADMINCONSOLE.DIAGNOSTICS.TOR.DIALOG_STRICT_RISK_PRECONDITION');
        expectKey('ADMINCONSOLE.DIAGNOSTICS.TOR.DIALOG_STRICT_RISK_DEVICE_BLOCK');
        for (const block of ['ipv4', 'ipv6', 'quic', 'lan']) {
            expect(torBackendSource, 'block ' + block).toContain('"' + block + '"');
            expectKey(torStrictBlockKey(block));
        }
        for (const capability of ['pathProbe', 'strictAbortProbe', 'localGeoIp', 'controlProtocol', 'deviceBoundLeakProbe', 'torTcpEgressProbe', 'strictModeEnforcement']) {
            expect(torBackendSource, 'capability ' + capability).toContain(capability);
            expectKey(torCapabilityKey(capability));
        }
        for (const level of ['notice', 'warn', 'err']) {
            expectKey(torDisturbanceLevelKey(level));
        }
        expectKey(torSinceLabelKey('sinceRestart'));
        expectKey(torSinceLabelKey('retained'));
        for (const error of ['device_unavailable', 'strict_abort_unavailable', 'execution_unavailable']) {
            expectKey(torProbeErrorKey(error));
        }
    });

    it('translates TOR_PROBE conflict/error keys and every literal Tor key referenced by the UI components', () => {
        expect(diagnosticBackendErrorKeyToUi('adminconsole.diagnostics.error.conflictActiveTorProbe'))
            .toBe('ADMINCONSOLE.DIAGNOSTICS.ERRORS.CONFLICT_ACTIVE_TOR_PROBE');
        expectKey('ADMINCONSOLE.DIAGNOSTICS.ERRORS.CONFLICT_ACTIVE_TOR_PROBE');
        const reasonKey = diagnosticConflictReasonKey('torProbe');
        expect(reasonKey).toBe('ADMINCONSOLE.DIAGNOSTICS.ERRORS.CONFLICT_REASON_TOR_PROBE');
        expectKey(reasonKey);
        expectKey('ADMINCONSOLE.DIAGNOSTICS.TOR.ERROR.INVALID_REQUEST');
        expectKey('ADMINCONSOLE.DIAGNOSTICS.TOR.ERROR.REQUEST_TOO_LARGE');
        expectKey('ADMINCONSOLE.DIAGNOSTICS.TOR.ERROR.INVALID_DEVICE');
        expectKey('ADMINCONSOLE.DIAGNOSTICS.TOR.ERROR.INACTIVE');
        expectKey('ADMINCONSOLE.DIAGNOSTICS.TOR.ERROR.SESSION_EXPIRED');
        expectKey('ADMINCONSOLE.DIAGNOSTICS.TOR.ERROR.FORBIDDEN');
        expectKey('ADMINCONSOLE.DIAGNOSTICS.TOR.ERROR.NETWORK');
        expectKey('ADMINCONSOLE.DIAGNOSTICS.TOR.ERROR.UNAVAILABLE');
        expectKey('ADMINCONSOLE.DIAGNOSTICS.TOR.ERROR.UNKNOWN');

        const uiFiles = [
            'components/doctor/DoctorTorView.vue',
            'components/doctor/TorStatusDetails.vue',
            'components/doctor/TorProbeResult.vue',
            'components/doctor/DoctorTorProbePanel.vue',
            'components/doctor/DoctorToolCard.vue',
            'components/doctor/DoctorStartDialog.vue',
            'components/doctor/DoctorRunCard.vue',
            'components/doctor/doctorContext.ts',
            'components/developer/statistics/StatisticsTorStatusCard.vue',
            'components/developer/statistics/StatisticsVpnTorPanel.vue',
            'components/pages/DoctorPage.vue'
        ];
        const dir = resolve(process.cwd(), 'src-vue/settings');
        const literalKeys = new Set<string>();
        for (const file of uiFiles) {
            const source = readFileSync(join(dir, file), 'utf8');
            for (const match of source.matchAll(/ADMINCONSOLE\.[A-Z0-9_]+(?:\.[A-Z0-9_]+)+/g)) {
                if (!match[0].endsWith('_')) {
                    literalKeys.add(match[0]);
                }
            }
        }
        expect(literalKeys.size).toBeGreaterThan(80);
        for (const key of Array.from(literalKeys).sort()) {
            if (typeof lookup(enSettings, key) === 'object') {
                // Namespace prefix captured from a concatenated dynamic key.
                expect(typeof lookup(deSettings, key), 'DE namespace ' + key).toBe('object');
                continue;
            }
            expectKey(key);
        }
        // Dynamic key families used by the Tor components resolve for every backend token.
        expectKey('ADMINCONSOLE.DOCTOR.TOR.DNS.STEP.UNKNOWN');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.PROBE.FAMILY.UNKNOWN');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.PROBE.OUTCOME.UNKNOWN');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.PROBE.PHASE.UNKNOWN');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.PROBE.METHOD.UNKNOWN');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.PROBE.SCOPE.UNKNOWN');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_RESULT.UNKNOWN');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_REASON.UNKNOWN');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.PROBE.ERROR.UNKNOWN');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.PROBE.DETAIL.UNKNOWN');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.PROBE.TOR_EVENT.DECISION_GENERIC');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.BOOTSTRAP_REASON.UNKNOWN');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.EXIT_REASON.UNKNOWN');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.CONTROL_ERROR.UNKNOWN');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE_REASON.UNKNOWN');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.DISTURBANCE.LEVEL.UNKNOWN');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.DISTURBANCE.SINCE_LABEL.UNKNOWN');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.DEVICE_STATE.UNKNOWN');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.CAPABILITY.UNKNOWN');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE_BLOCK.UNKNOWN');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.UNKNOWN_WARNING');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.UNKNOWN_NOTE');
        expectKey('ADMINCONSOLE.DOCTOR.TOR.COMMON.UNKNOWN');
    });
});

describe('Tor strict mode device settings i18n', () => {
    it('maps every strict endpoint error token and status to a translated DE/EN key', () => {
        const cases: Array<[unknown, string]> = [
            [{ status: 400, data: 'adminconsole.tor.strict.error.confirmationRequired' }, 'CONFIRMATION_REQUIRED'],
            [{ status: 400, data: 'adminconsole.tor.strict.error.notRouted' }, 'NOT_ROUTED'],
            [{ status: 400, data: 'adminconsole.tor.strict.error.deviceDisabled' }, 'DEVICE_DISABLED'],
            [{ status: 400, data: 'adminconsole.tor.strict.error.invalidRequest' }, 'INVALID_REQUEST'],
            [{ status: 404, data: 'adminconsole.tor.strict.error.deviceNotFound' }, 'DEVICE_NOT_FOUND'],
            [{ status: 413, data: 'adminconsole.tor.strict.error.requestTooLarge' }, 'REQUEST_TOO_LARGE'],
            [{ status: 403, data: 'forbidden' }, 'FORBIDDEN'],
            [{ status: 401, data: 'error.token.none' }, 'SESSION_EXPIRED'],
            [{ status: 404, data: 'not found' }, 'DEVICE_NOT_FOUND'],
            [{ status: 400, data: { error: 'adminconsole.tor.strict.error.confirmationRequired' } }, 'CONFIRMATION_REQUIRED'],
            [{ status: 0, data: null }, 'NETWORK'],
            [{ status: 500, data: 'boom' }, 'UNKNOWN']
        ];
        for (const [error, suffix] of cases) {
            const key = torStrictEndpointErrorKey(error);
            expect(key).toBe('ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.ERROR.' + suffix);
            expectKey(key);
        }
    });

    it('keeps strict Tor device toggle, confirmation dialog and state labels translated with Q1 warning content', () => {
        const required = [
            'TITLE', 'FLAG_ON', 'FLAG_OFF', 'LABEL_ON', 'LABEL_OFF',
            'HINT_ELIGIBLE', 'HINT_ENABLED', 'HINT_ENFORCED', 'HINT_PENDING', 'HINT_FAILED',
            'HINT_UNAVAILABLE', 'HINT_STATUS_UNAVAILABLE', 'HINT_NOT_ELIGIBLE',
            'STATE_LABEL', 'STATE_ENFORCED', 'STATE_PENDING', 'STATE_DISABLED', 'STATE_UNSUPPORTED',
            'STATE_UNAVAILABLE', 'STATE_UNAVAILABLE_DETAIL',
            'OUTAGE_WARNING', 'UNKNOWN_WARNING', 'NOTICE_ENABLED', 'NOTICE_DISABLED',
            'CLEARED_BY_TOR_OFF', 'CLEARED_BY_VPN_ON',
            'CONFIRM.TITLE', 'CONFIRM.TEXT', 'CONFIRM.WARN_BLOCKS', 'CONFIRM.WARN_LOCKOUT_CLEAR', 'CONFIRM.OK', 'CONFIRM.CANCEL'
        ];
        for (const key of required) {
            expectKey('ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT.' + key);
        }
        for (const lang of ['en', 'de']) {
            const tree = lang === 'en' ? enSettings : deSettings;
            const strict = lookup(tree, 'ADMINCONSOLE.DEVICES_LIST.DETAILS.ANON.STRICT') as Record<string, any>;
            const confirmText = [strict.CONFIRM.TEXT, strict.CONFIRM.WARN_BLOCKS, strict.CONFIRM.WARN_LOCKOUT_CLEAR].join(' ');
            expect(confirmText.toLowerCase()).toContain('ipv6');
            expect(confirmText.toLowerCase()).toContain('quic');
            expect(confirmText.toLowerCase()).toContain('lan');
            expect(confirmText.toLowerCase()).toContain('admin');
            expect(confirmText.toLowerCase()).toContain('dns');
            expect(confirmText.toLowerCase()).toContain('eblocker');
            expect(confirmText.toLowerCase()).toContain(lang === 'en' ? 'strict mode' : 'strikten modus');
            expect(strict.HINT_ELIGIBLE.toLowerCase()).toContain(lang === 'en' ? 'fail' : 'fail-closed');
        }
    });
});
