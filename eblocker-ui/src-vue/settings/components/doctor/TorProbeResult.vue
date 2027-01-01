<script setup lang="ts">
import { computed, inject } from 'vue';
import { settingsContextKey } from '../../context';
import { formatDiagnosticDateTime } from '../../services/diagnosticTools';
import { returnToHashTarget } from '../../services/analysisContext';
import {
    asTorProbeResult,
    parseTorProbePathDecision,
    torBackendKeyToUi,
    torCapabilityKey,
    torDeviceStateKey,
    torNoteKey,
    torOutcomeKey,
    torProbeDetailKey,
    torProbeErrorKey,
    torProbeMethodKey,
    torProbePhaseKey,
    torProbeScopeKey,
    torProbeStrictReasonKey,
    torProbeStrictResultKey,
    torStrictStateKey,
    torFamilyKey,
    type TorProbeResultDto,
    type TorProbeRowDto
} from '../../services/torStatus';

const props = defineProps<{
    result: Record<string, unknown>;
    runState?: string;
    resultLinks?: Record<string, string> | null;
    compact?: boolean;
}>();

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const locale = computed(() => (i18n.locale.value === 'de' ? 'de' : 'en'));
const UNKNOWN_KEY = 'ADMINCONSOLE.DOCTOR.TOR.COMMON.UNKNOWN';

const result = computed<TorProbeResultDto>(() => asTorProbeResult(props.result));

function keyOr(key: string | null | undefined, fallback: string = UNKNOWN_KEY): string {
    if (key && i18n.has(key)) {
        return key;
    }
    return i18n.has(fallback) ? fallback : UNKNOWN_KEY;
}

function text(key: string | null | undefined, fallback: string = UNKNOWN_KEY, params?: Record<string, unknown>): string {
    return i18n.t(keyOr(key, fallback), params);
}

function bool(value: boolean | null | undefined): string {
    if (value === true) {
        return i18n.t('ADMINCONSOLE.DOCTOR.TOR.COMMON.YES');
    }
    if (value === false) {
        return i18n.t('ADMINCONSOLE.DOCTOR.TOR.COMMON.NO');
    }
    return i18n.t(UNKNOWN_KEY);
}

function formatTime(iso: string | null | undefined): string {
    const formatted = formatDiagnosticDateTime(iso, locale.value);
    return formatted || '—';
}

const mode = computed(() => (typeof result.value.mode === 'string' ? result.value.mode : ''));
const modeLabel = computed(() => {
    if (mode.value === 'strict-abort') {
        return i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.MODE.STRICT_ABORT');
    }
    if (mode.value === 'path') {
        return i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.MODE.PATH');
    }
    return i18n.t(UNKNOWN_KEY);
});
const isStrictAbort = computed(() => mode.value === 'strict-abort' || !!result.value.strictAbort);
const device = computed(() => result.value.device || {});
const rows = computed<TorProbeRowDto[]>(() => (Array.isArray(result.value.rows) ? result.value.rows! : []));
const notes = computed<string[]>(() => (Array.isArray(result.value.notes) ? result.value.notes! : []));
const strictAbort = computed(() => result.value.strictAbort || null);
const torEvent = computed(() => result.value.torEvent || null);
const latency = computed(() => result.value.latency || null);
const lastProbe = computed(() => latency.value?.lastProbe || null);

const deviceStateLabel = computed(() => text(torDeviceStateKey(device.value.state)));
const executionError = computed(() => {
    const error = result.value.error;
    if (!error) {
        return '';
    }
    return text(torProbeErrorKey(error), 'ADMINCONSOLE.DOCTOR.TOR.PROBE.ERROR.UNKNOWN');
});
const tlsQuicNote = computed(() => {
    const mapped = torBackendKeyToUi(result.value.tlsQuicBypassNoteKey);
    return text(mapped, 'ADMINCONSOLE.DOCTOR.TOR.NOTE.TLS_QUIC_BYPASS');
});

function rowDetail(row: TorProbeRowDto): string {
    return text(torProbeDetailKey(row.detailKey, row.reason), 'ADMINCONSOLE.DOCTOR.TOR.PROBE.DETAIL.UNKNOWN');
}

function outcomeTone(outcome: string | undefined): string {
    switch (outcome) {
        case 'over_tor':
            return 'ok';
        case 'direct':
            return 'error';
        case 'blocked':
            return 'warn';
        case 'unsupported':
            return 'neutral';
        case 'failed':
            return 'error';
        default:
            return 'neutral';
    }
}

const globalInterruptNote = computed(() => {
    if (!isStrictAbort.value) {
        return false;
    }
    return strictAbort.value?.interruptScope === 'global'
        || notes.value.includes('strict_abort_interrupts_tor_globally');
});

const strictResultLabel = computed(() => {
    if (!strictAbort.value) {
        return '';
    }
    return text(torProbeStrictResultKey(strictAbort.value.result), 'ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_RESULT.UNKNOWN');
});
const strictReasonLabel = computed(() => {
    const reason = strictAbort.value?.reason;
    if (!reason) {
        return '';
    }
    return text(torProbeStrictReasonKey(reason), 'ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_REASON.UNKNOWN');
});
const strictResultTone = computed(() => {
    switch (strictAbort.value?.result) {
        case 'passed':
            return 'ok';
        case 'restore_failed':
        case 'failed':
            return 'error';
        case 'restore_unverified':
        case 'strict_mode_not_enforced':
        case 'strict_mode_not_enabled':
        case 'strict_enforcement_not_applied':
        case 'device_probe_unavailable':
        case 'aborted':
        case 'timeout':
        case 'unsupported':
            return 'warn';
        default:
            return 'neutral';
    }
});
const strictPreconditionRequired = computed(() => {
    const result = strictAbort.value?.result;
    return result === 'strict_mode_not_enforced'
        || result === 'strict_mode_not_enabled'
        || result === 'strict_enforcement_not_applied';
});
const strictDeviceProbeUnavailable = computed(() => strictAbort.value?.result === 'device_probe_unavailable');
const strictNotEnforced = computed(() => {
    const strict = strictAbort.value;
    if (!strict) {
        return false;
    }
    if (strictPreconditionRequired.value) {
        return true;
    }
    return strict.strictModeEnforced === false && !strictDeviceProbeUnavailable.value;
});
const strictBannerText = computed(() => {
    const result = strictAbort.value?.result;
    if (result === 'strict_mode_not_enabled') {
        return i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_MODE_NOT_ENABLED_BANNER');
    }
    if (result === 'strict_enforcement_not_applied') {
        return i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_ENFORCEMENT_NOT_APPLIED_BANNER');
    }
    return i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_NOT_ENFORCED_BANNER');
});
const strictPassed = computed(() => strictAbort.value?.passed === true && strictAbort.value?.result === 'passed');
const strictStateLabel = computed(() => {
    const state = strictAbort.value?.strictState;
    if (!state) {
        return '';
    }
    return text(torStrictStateKey(state), 'ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.STATE.UNKNOWN');
});
const strictDeviceBoundProbe = computed(() => {
    const explicit = strictAbort.value?.deviceBoundLeakProbe;
    if (typeof explicit === 'boolean') {
        return explicit;
    }
    return result.value.capabilities?.deviceBoundLeakProbe;
});
const PROBE_CAPABILITY_IDS: Array<{ id: keyof NonNullable<TorProbeResultDto['capabilities']>; key: string }> = [
    { id: 'pathProbe', key: 'pathProbe' },
    { id: 'strictAbortProbe', key: 'strictAbortProbe' },
    { id: 'localGeoIp', key: 'localGeoIp' },
    { id: 'controlProtocol', key: 'controlProtocol' },
    { id: 'deviceBoundLeakProbe', key: 'deviceBoundLeakProbe' },
    { id: 'torTcpEgressProbe', key: 'torTcpEgressProbe' },
    { id: 'strictModeEnforcement', key: 'strictModeEnforcement' }
];
const restoreState = computed(() => {
    const strict = strictAbort.value;
    if (!strict) {
        return '';
    }
    if (strict.restoreError) {
        return 'failed';
    }
    if (strict.interrupted !== true) {
        return 'not-executed';
    }
    if (strict.restored && strict.restoreVerified) {
        return 'verified';
    }
    if (strict.restored) {
        return 'unverified';
    }
    return 'failed';
});
const restoreLabel = computed(() => {
    switch (restoreState.value) {
        case 'verified':
            return i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.RESTORE_VERIFIED');
        case 'failed':
            return i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.RESTORE_FAILED');
        case 'unverified':
            return i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.RESTORE_UNVERIFIED');
        case 'not-executed':
            return i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.RESTORE_NOT_NEEDED');
        default:
            return '';
    }
});
const restoreErrorLabel = computed(() => {
    const error = strictAbort.value?.restoreError;
    if (!error) {
        return '';
    }
    return text(torProbeStrictReasonKey(error), 'ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_REASON.UNKNOWN');
});

const limitations = computed<string[]>(() => {
    const caps = result.value.capabilities;
    if (!caps) {
        return [];
    }
    const list: string[] = [];
    if (caps.deviceBoundLeakProbe === false) {
        list.push(i18n.t(torCapabilityKey('deviceBoundLeakProbe')));
    }
    if (caps.torTcpEgressProbe === false) {
        list.push(i18n.t(torCapabilityKey('torTcpEgressProbe')));
    }
    if (caps.strictModeEnforcement === false) {
        list.push(i18n.t(torCapabilityKey('strictModeEnforcement')));
    }
    return list;
});

const torEventText = computed(() => {
    const decision = torEvent.value?.decision;
    if (!decision) {
        return '';
    }
    const path = parseTorProbePathDecision(decision);
    if (path) {
        const ipv4 = text(torOutcomeKey(path.ipv4), 'ADMINCONSOLE.DOCTOR.TOR.PROBE.OUTCOME.UNKNOWN');
        const ipv6 = text(torOutcomeKey(path.ipv6), 'ADMINCONSOLE.DOCTOR.TOR.PROBE.OUTCOME.UNKNOWN');
        return i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.TOR_EVENT.PATH_DECISION', { ipv4, ipv6 });
    }
    if (decision === 'probe_device_unavailable') {
        return i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.TOR_EVENT.DECISION_DEVICE_UNAVAILABLE');
    }
    if (decision === 'strict_abort_unavailable') {
        return i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.TOR_EVENT.DECISION_STRICT_ABORT_UNAVAILABLE');
    }
    if (decision.startsWith('strict_abort_')) {
        const token = decision.slice('strict_abort_'.length);
        const resultLabel = text(torProbeStrictResultKey(token), 'ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_RESULT.UNKNOWN');
        return i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.TOR_EVENT.DECISION_STRICT_ABORT', { result: resultLabel });
    }
    return i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.TOR_EVENT.DECISION_GENERIC');
});

const latencyOutcomeLabel = computed(() => {
    const outcome = lastProbe.value?.outcome;
    return outcome ? text(torOutcomeKey(outcome), 'ADMINCONSOLE.DOCTOR.TOR.PROBE.OUTCOME.UNKNOWN') : '';
});

const safeTorLink = computed(() => {
    const raw = props.resultLinks && typeof props.resultLinks === 'object' ? props.resultLinks.tor : undefined;
    if (typeof raw !== 'string' || !raw.startsWith('/settings/#!/doctor')) {
        return null;
    }
    return returnToHashTarget(raw);
});
</script>

<template>
    <div class="tor-probe-result" :class="{ 'is-compact': props.compact === true }" data-tor-probe-result :data-tor-probe-mode="mode">
        <p v-if="executionError" class="settings-field-error" role="alert" data-tor-probe-error>{{ executionError }}</p>
        <div
            v-if="strictAbort && (strictAbort.result || strictAbort.reason || strictAbort.restoreError)"
            class="tor-probe-strict-banner"
            :class="'tor-probe-tone-' + strictResultTone"
            role="status"
            data-tor-strict-result
            :data-tor-strict-result-value="strictAbort.result || 'unknown'"
        >
            <p class="tor-probe-strict-result-line">
                <strong>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_RESULT_LABEL') }}:</strong>
                <span data-tor-strict-result-label>{{ strictResultLabel }}</span>
                <template v-if="strictReasonLabel">
                    <span> · {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_REASON_LABEL') }}: </span>
                    <span data-tor-strict-reason>{{ strictReasonLabel }}</span>
                </template>
            </p>
        </div>
        <div
            v-if="strictNotEnforced"
            class="doctor-run-banner doctor-run-banner-warning"
            role="note"
            data-tor-strict-not-enforced
        >
            {{ strictBannerText }}
        </div>
        <div
            v-if="strictDeviceProbeUnavailable"
            class="doctor-run-banner doctor-run-banner-warning"
            role="note"
            data-tor-strict-device-probe-unavailable
        >
            {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_DEVICE_PROBE_UNAVAILABLE_BANNER') }}
        </div>
        <div v-if="globalInterruptNote" class="doctor-run-banner doctor-run-banner-warning" role="note" data-tor-strict-global-note>
            {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.NOTES.STRICT_ABORT_INTERRUPTS_TOR_GLOBALLY') }}
        </div>

        <dl class="doctor-run-dl">
            <div class="doctor-run-dl-row">
                <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.MODE_LABEL') }}</dt>
                <dd data-tor-probe-mode-label>{{ modeLabel }}</dd>
            </div>
            <div class="doctor-run-dl-row">
                <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.DEVICE_LABEL') }}</dt>
                <dd data-tor-probe-device :data-tor-probe-uses-tor="device.usesTor === true ? 'true' : 'false'">
                    {{ device.id || result.deviceId || '—' }}
                    · {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.DEVICE_USES_TOR') }}: {{ bool(device.usesTor) }}
                    · {{ deviceStateLabel }}
                </dd>
            </div>
            <div v-if="result.startedAt" class="doctor-run-dl-row">
                <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STARTED') }}</dt>
                <dd>{{ formatTime(result.startedAt) }}</dd>
            </div>
            <div v-if="result.finishedAt" class="doctor-run-dl-row">
                <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.FINISHED') }}</dt>
                <dd>{{ formatTime(result.finishedAt) }}</dd>
            </div>
            <div v-if="typeof result.durationMs === 'number'" class="doctor-run-dl-row">
                <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.DURATION') }}</dt>
                <dd>{{ result.durationMs }} ms</dd>
            </div>
            <div v-if="result.timedOut === true || result.aborted === true" class="doctor-run-dl-row">
                <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.ABORT_STATE') }}</dt>
                <dd>
                    <span v-if="result.timedOut === true" data-tor-probe-timed-out>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.TIMED_OUT') }}</span>
                    <span v-if="result.aborted === true" data-tor-probe-aborted>
                        {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.ABORTED') }}
                        <template v-if="result.abortReason"> ({{ result.abortReason }})</template>
                    </span>
                </dd>
            </div>
        </dl>

        <div v-if="strictAbort" class="tor-probe-strict" data-tor-strict-summary>
            <h6>
                {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_TITLE') }}
                <span v-if="strictPassed" class="doctor-badge tor-outcome-ok tor-probe-passed-badge" data-tor-strict-passed-badge>
                    {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_PASSED') }}
                </span>
            </h6>
            <div
                class="tor-probe-restore"
                :class="'tor-probe-tone-' + (restoreState === 'verified' || restoreState === 'not-executed' ? 'ok' : restoreState === 'unverified' ? 'warn' : 'error')"
                role="status"
                data-tor-strict-restore
                :data-tor-strict-restore-state="restoreState"
            >
                <p>{{ restoreLabel }}</p>
                <p v-if="restoreErrorLabel" data-tor-restore-error>
                    {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.RESTORE_ERROR_LABEL', { reason: restoreErrorLabel }) }}
                </p>
            </div>
            <dl class="doctor-run-dl">
                <div class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_EXECUTED') }}</dt>
                    <dd>{{ bool(strictAbort.executed) }}</dd>
                </div>
                <div class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_INTERRUPTED') }}</dt>
                    <dd>{{ bool(strictAbort.interrupted) }}</dd>
                </div>
                <div class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_RESTORED') }}</dt>
                    <dd data-tor-strict-restored>{{ bool(strictAbort.restored) }}</dd>
                </div>
                <div class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_RESTORE_VERIFIED') }}</dt>
                    <dd data-tor-strict-restore-verified>{{ bool(strictAbort.restoreVerified) }}</dd>
                </div>
                <div class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_PREVIOUS_DISABLE_NETWORK') }}</dt>
                    <dd data-tor-strict-previous>
                        {{ strictAbort.previousDisableNetwork === null || strictAbort.previousDisableNetwork === undefined
                            ? i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_PREVIOUS_UNSET')
                            : strictAbort.previousDisableNetwork }}
                    </dd>
                </div>
                <div v-if="strictAbort.interruptMethod" class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_INTERRUPT_METHOD') }}</dt>
                    <dd><code>{{ strictAbort.interruptMethod }}</code></dd>
                </div>
                <div v-if="strictAbort.interruptScope" class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_INTERRUPT_SCOPE') }}</dt>
                    <dd data-tor-strict-scope :data-tor-strict-scope-value="strictAbort.interruptScope">
                        {{ strictAbort.interruptScope === 'global'
                            ? i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_SCOPE_GLOBAL')
                            : strictAbort.interruptScope }}
                    </dd>
                </div>
                <div class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_IPV4_NO_DIRECT') }}</dt>
                    <dd data-tor-strict-ipv4>{{ bool(strictAbort.ipv4NoDirectAnswer) }}</dd>
                </div>
                <div class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_IPV6_NO_DIRECT') }}</dt>
                    <dd data-tor-strict-ipv6>{{ bool(strictAbort.ipv6NoDirectAnswer) }}</dd>
                </div>
                <div class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_DIRECT_DETECTED') }}</dt>
                    <dd data-tor-strict-direct-detected>{{ bool(strictAbort.directAnswerDetected) }}</dd>
                </div>
                <div class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_HOST_DIRECT') }}</dt>
                    <dd data-tor-strict-host-direct>{{ bool(strictAbort.hostDirectEgressDetected) }}</dd>
                </div>
                <div class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_ENFORCED') }}</dt>
                    <dd data-tor-strict-mode-enforced>{{ bool(strictAbort.strictModeEnforced) }}</dd>
                </div>
                <div v-if="strictStateLabel" class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_STATE') }}</dt>
                    <dd data-tor-strict-state :data-tor-strict-state-value="strictAbort.strictState">{{ strictStateLabel }}</dd>
                </div>
                <div v-if="typeof strictAbort.strictRestoreVerified === 'boolean'" class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_APPLIED_RESTORE_VERIFIED') }}</dt>
                    <dd data-tor-strict-applied-restore-verified>{{ bool(strictAbort.strictRestoreVerified) }}</dd>
                </div>
                <div v-if="typeof strictAbort.ipv6Unsupported === 'boolean'" class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_IPV6_UNSUPPORTED') }}</dt>
                    <dd data-tor-strict-ipv6-unsupported>{{ bool(strictAbort.ipv6Unsupported) }}</dd>
                </div>
                <div v-if="typeof strictDeviceBoundProbe === 'boolean'" class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_DEVICE_BOUND_PROBE') }}</dt>
                    <dd data-tor-strict-device-bound-probe>{{ bool(strictDeviceBoundProbe) }}</dd>
                </div>
                <div class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.STRICT_PASSED') }}</dt>
                    <dd data-tor-strict-passed>{{ bool(strictAbort.passed) }}</dd>
                </div>
            </dl>
        </div>

        <div class="tor-probe-rows-wrap">
            <h6>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.ROWS_TITLE') }}</h6>
            <div v-if="rows.length === 0" class="settings-info-text" role="note" data-tor-probe-rows-empty>
                {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.ROWS_EMPTY') }}
            </div>
            <div v-else class="settings-table-scroll">
                <table class="settings-table tor-probe-table" data-tor-probe-rows>
                    <caption class="settings-statistics-sr-only">{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.ROWS_TITLE') }}</caption>
                    <thead>
                        <tr>
                            <th scope="col" class="hide-sm">{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.COL_PHASE') }}</th>
                            <th scope="col">{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.COL_FAMILY') }}</th>
                            <th scope="col" class="hide-sm">{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.COL_TARGET') }}</th>
                            <th scope="col" class="hide-sm">{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.COL_METHOD') }}</th>
                            <th scope="col">{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.COL_OUTCOME') }}</th>
                            <th scope="col">{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.COL_DETAIL') }}</th>
                        </tr>
                    </thead>
                    <tbody>
                        <tr
                            v-for="(row, index) in rows"
                            :key="index"
                            data-tor-probe-row
                            :data-tor-probe-row-index="index"
                            :data-tor-probe-phase="row.phase || ''"
                            :data-tor-probe-family="row.family || ''"
                            :data-tor-probe-method="row.method || ''"
                            :data-tor-probe-outcome="row.outcome || ''"
                        >
                            <td class="hide-sm">{{ text(torProbePhaseKey(row.phase), 'ADMINCONSOLE.DOCTOR.TOR.PROBE.PHASE.UNKNOWN') }}</td>
                            <td data-tor-row-family>{{ text(torFamilyKey(row.family), 'ADMINCONSOLE.DOCTOR.TOR.PROBE.FAMILY.UNKNOWN') }}</td>
                            <td class="hide-sm">
                                <code>{{ row.target || '—' }}</code>
                                <div class="settings-statistics-cell-meta">{{ formatTime(row.at) }}</div>
                            </td>
                            <td class="hide-sm">
                                <div>{{ text(torProbeMethodKey(row.method), 'ADMINCONSOLE.DOCTOR.TOR.PROBE.METHOD.UNKNOWN') }}</div>
                                <div class="settings-statistics-cell-meta">{{ text(torProbeScopeKey(row.scope), 'ADMINCONSOLE.DOCTOR.TOR.PROBE.SCOPE.UNKNOWN') }}</div>
                            </td>
                            <td>
                                <span class="doctor-badge tor-outcome-badge" :class="'tor-outcome-' + outcomeTone(row.outcome)" data-tor-row-outcome>
                                    {{ text(torOutcomeKey(row.outcome), 'ADMINCONSOLE.DOCTOR.TOR.PROBE.OUTCOME.UNKNOWN') }}
                                </span>
                                <div v-if="typeof row.latencyMs === 'number'" class="settings-statistics-cell-meta" data-tor-row-latency>
                                    {{ row.latencyMs }} ms
                                </div>
                            </td>
                            <td data-tor-row-detail>
                                <span>{{ rowDetail(row) }}</span>
                                <div v-if="row.directAnswer === true" class="tor-inline-warning" data-tor-row-direct-answer>
                                    {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.UNEXPECTED_DIRECT_ANSWER') }}
                                </div>
                                <div v-else-if="row.directAnswer === false" class="settings-statistics-cell-meta" data-tor-row-no-direct-answer>
                                    {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.NO_DIRECT_ANSWER') }}
                                </div>
                                <div v-if="row.addresses && row.addresses.length > 0" class="settings-statistics-cell-meta" data-tor-row-addresses>
                                    {{ row.addresses.join(', ') }}
                                </div>
                            </td>
                        </tr>
                    </tbody>
                </table>
            </div>
        </div>

        <p class="settings-info-text tor-probe-tls-note" role="note" data-tor-probe-tls-quic-note>{{ tlsQuicNote }}</p>

        <div v-if="latency" class="tor-probe-latency" data-tor-probe-latency>
            <template v-if="latency.measured === true && lastProbe">
                {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.LATENCY_RESULT', {
                    latency: typeof lastProbe.latencyMs === 'number' ? lastProbe.latencyMs + ' ms' : '—',
                    target: lastProbe.target || '—',
                    at: formatTime(lastProbe.at),
                    outcome: latencyOutcomeLabel
                }) }}
            </template>
            <template v-else>
                {{ text(torBackendKeyToUi(latency.messageKey), 'ADMINCONSOLE.DOCTOR.TOR.LATENCY.NOT_MEASURED') }}
            </template>
        </div>

        <ul v-if="notes.length > 0" class="tor-token-list" data-tor-probe-notes>
            <li v-for="token in notes" :key="token" :data-tor-probe-note="token">
                {{ text(torNoteKey(token), 'ADMINCONSOLE.DOCTOR.TOR.NOTES.UNKNOWN') }}
            </li>
        </ul>

        <div v-if="result.capabilities" class="tor-probe-capabilities" data-tor-probe-capabilities>
            <h6>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.CAPABILITIES.TITLE') }}</h6>
            <ul class="tor-token-list">
                <li v-for="capability in PROBE_CAPABILITY_IDS" :key="capability.id" :data-tor-probe-capability="capability.id">
                    {{ text(torCapabilityKey(capability.key)) }}: {{ bool(result.capabilities?.[capability.id]) }}
                </li>
            </ul>
        </div>

        <p v-if="limitations.length > 0" class="settings-info-text" role="note" data-tor-probe-limitations>
            {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.LIMITATIONS', { items: limitations.join(', ') }) }}
        </p>

        <p v-if="torEventText" class="settings-info-text tor-probe-tor-event" data-tor-probe-tor-event>
            {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.TOR_EVENT_LABEL') }}: {{ torEventText }}
            <template v-if="torEvent && typeof torEvent.latencyMs === 'number'"> ({{ torEvent.latencyMs }} ms)</template>
        </p>

        <div v-if="safeTorLink" class="settings-inline-actions">
            <a class="settings-orange-link" :href="safeTorLink" data-tor-probe-open-tor>
                {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.PROBE.OPEN_TOR_VIEW') }}
            </a>
        </div>
    </div>
</template>
