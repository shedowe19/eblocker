<script setup lang="ts">
import { computed, inject } from 'vue';
import { settingsContextKey } from '../../context';
import { formatDiagnosticDateTime } from '../../services/diagnosticTools';
import {
    torBackendKeyToUi,
    torBootstrapReasonKey,
    torCapabilityKey,
    torControlErrorKey,
    torDeviceStateKey,
    torDisturbanceLevelKey,
    torExitReasonKey,
    torNoteKey,
    torOutcomeKey,
    torProbeMethodKey,
    torSinceLabelKey,
    torStrictBlockKey,
    torStrictModeReasonKey,
    torStrictStateKey,
    torWarningKey,
    type TorStatusDnsStepDto,
    type TorStatusResponseDto
} from '../../services/torStatus';

const props = defineProps<{
    status: TorStatusResponseDto;
    compact?: boolean;
}>();

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const locale = computed(() => (i18n.locale.value === 'de' ? 'de' : 'en'));

const UNKNOWN_KEY = 'ADMINCONSOLE.DOCTOR.TOR.COMMON.UNKNOWN';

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

const device = computed(() => props.status.device || {});
const bootstrap = computed(() => props.status.bootstrap || {});
const control = computed(() => props.status.control || {});
const exitNodes = computed(() => props.status.exitNodes || {});
const actualExit = computed(() => exitNodes.value.actual || {});
const latency = computed(() => props.status.latency || {});
const lastProbe = computed(() => latency.value.lastProbe || null);
const disturbance = computed(() => props.status.disturbance || {});
const dnsPath = computed(() => props.status.dnsPath || {});
const strictMode = computed(() => props.status.strictMode || {});
const capabilities = computed(() => props.status.capabilities || {});
const notes = computed(() => (Array.isArray(props.status.notes) ? props.status.notes! : []));
const warnings = computed(() => (Array.isArray(props.status.warnings) ? props.status.warnings! : []));
const dnsSteps = computed<TorStatusDnsStepDto[]>(() => (Array.isArray(dnsPath.value.steps) ? dnsPath.value.steps! : []));
const usesTor = computed(() => device.value.usesTor === true);

const statusMessage = computed(() => {
    const mapped = torBackendKeyToUi(props.status.statusMessageKey);
    return text(mapped, 'ADMINCONSOLE.DOCTOR.TOR.STATUS.UNKNOWN');
});

const statusTone = computed(() => {
    switch (props.status.status) {
        case 'ready':
            return 'ok';
        case 'bootstrapping':
            return 'info';
        case 'circuit_not_established':
            return 'warn';
        case 'control_unavailable':
            return 'error';
        default:
            return 'neutral';
    }
});

const deviceStateLabel = computed(() => text(torDeviceStateKey(device.value.state)));
const bootstrapPercentage = computed<number | null>(() => {
    const value = bootstrap.value.percentage;
    if (typeof value !== 'number' || !Number.isFinite(value)) {
        return null;
    }
    return Math.max(0, Math.min(100, Math.round(value)));
});
const bootstrapReason = computed(() => {
    const reason = bootstrap.value.reason;
    if (!reason) {
        return text('ADMINCONSOLE.DOCTOR.TOR.BOOTSTRAP_REASON.UNKNOWN');
    }
    return text(torBootstrapReasonKey(reason), 'ADMINCONSOLE.DOCTOR.TOR.BOOTSTRAP_REASON.UNKNOWN');
});
const circuitLabel = computed(() => {
    if (props.status.circuitEstablished === true) {
        return i18n.t('ADMINCONSOLE.DOCTOR.TOR.CIRCUIT.ESTABLISHED');
    }
    if (props.status.circuitEstablished === false) {
        return i18n.t('ADMINCONSOLE.DOCTOR.TOR.CIRCUIT.NOT_ESTABLISHED');
    }
    return i18n.t('ADMINCONSOLE.DOCTOR.TOR.CIRCUIT.UNKNOWN');
});
const circuitState = computed(() => (props.status.circuitEstablished === true
    ? 'established'
    : props.status.circuitEstablished === false ? 'not-established' : 'unknown'));

const controlIssue = computed(() => {
    if (!usesTor.value) {
        return '';
    }
    if (control.value.available === false) {
        const code = control.value.reason || control.value.lastError;
        const mapped = code ? torControlErrorKey(code) : null;
        return mapped && i18n.has(mapped)
            ? i18n.t(mapped)
            : i18n.t('ADMINCONSOLE.DOCTOR.TOR.CONTROL.UNAVAILABLE');
    }
    if (control.value.lastError) {
        const mapped = torControlErrorKey(control.value.lastError);
        return i18n.has(mapped)
            ? i18n.t(mapped)
            : i18n.t('ADMINCONSOLE.DOCTOR.TOR.CONTROL.UNAVAILABLE');
    }
    return '';
});

const configuredCountries = computed<string[]>(() => (Array.isArray(exitNodes.value.configuredCountries)
    ? exitNodes.value.configuredCountries!.filter((entry) => typeof entry === 'string' && entry.trim().length > 0)
    : []));
const configuredText = computed(() => configuredCountries.value.length > 0
    ? configuredCountries.value.map((code) => code.toUpperCase()).join(', ')
    : i18n.t('ADMINCONSOLE.DOCTOR.TOR.EXIT.NO_RESTRICTION'));
const actualCountryText = computed(() => {
    const country = actualExit.value.country;
    if (typeof country === 'string' && country.trim().length > 0) {
        return country.trim().toUpperCase();
    }
    return i18n.t('ADMINCONSOLE.DOCTOR.TOR.EXIT.COUNTRY_UNKNOWN');
});
const actualReasonText = computed(() => {
    const reason = actualExit.value.reason;
    if (!reason) {
        return '';
    }
    return text(torExitReasonKey(reason), 'ADMINCONSOLE.DOCTOR.TOR.EXIT_REASON.UNKNOWN');
});
const exitMismatchState = computed(() => {
    if (exitNodes.value.mismatch === true) {
        return 'mismatch';
    }
    if (exitNodes.value.mismatch === false) {
        return 'match';
    }
    return 'unknown';
});
const exitWarnings = computed(() => (Array.isArray(exitNodes.value.warnings) ? exitNodes.value.warnings! : []));

const latencyMessage = computed(() => {
    const mapped = torBackendKeyToUi(latency.value.messageKey);
    return text(mapped, 'ADMINCONSOLE.DOCTOR.TOR.LATENCY.NOT_MEASURED');
});
const latencyOutcome = computed(() => {
    const outcome = lastProbe.value?.outcome;
    return outcome ? text(torOutcomeKey(outcome)) : '';
});

const disturbanceSince = computed(() => formatTime(disturbance.value.since || undefined));
const sinceLabelText = computed(() => {
    const label = disturbance.value.sinceLabel;
    if (!label) {
        return '';
    }
    const key = torSinceLabelKey(label);
    return i18n.has(key) ? i18n.t(key) : '';
});
const disturbanceMessage = computed(() => {
    const mapped = torBackendKeyToUi(disturbance.value.messageKey);
    return text(mapped, 'ADMINCONSOLE.DOCTOR.TOR.DISTURBANCE.NONE');
});

const resolverSourceText = computed(() => {
    const source = dnsPath.value.resolverSource;
    if (source === 'device_override') {
        return i18n.t('ADMINCONSOLE.DOCTOR.TOR.DNS.RESOLVER_SOURCE.DEVICE_OVERRIDE');
    }
    if (source === 'default') {
        return i18n.t('ADMINCONSOLE.DOCTOR.TOR.DNS.RESOLVER_SOURCE.DEFAULT');
    }
    return i18n.t(UNKNOWN_KEY);
});
const dnsWarnings = computed(() => (Array.isArray(dnsPath.value.warnings) ? dnsPath.value.warnings! : []));
const stepLabel = (step: TorStatusDnsStepDto): string => {
    const mapped = torBackendKeyToUi(step.labelKey);
    return text(mapped, 'ADMINCONSOLE.DOCTOR.TOR.DNS.STEP.UNKNOWN');
};

const strictState = computed(() => {
    const mode = strictMode.value;
    if (typeof mode.state === 'string' && mode.state.trim().length > 0) {
        return mode.state.trim();
    }
    if (mode.enabled !== true) {
        return 'disabled';
    }
    return mode.enforced === true ? 'active' : 'unknown';
});
const strictStateLabel = computed(() => {
    const key = torStrictStateKey(strictState.value);
    return text(key, 'ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.STATE.UNKNOWN');
});
const strictStateTone = computed(() => {
    switch (strictState.value) {
        case 'active':
            return 'ok';
        case 'outage':
            return 'error';
        case 'unknown':
            return 'warn';
        default:
            return 'neutral';
    }
});
const strictModeNote = computed(() => {
    const mapped = torBackendKeyToUi(strictMode.value.noteKey);
    if (mapped && i18n.has(mapped)) {
        return i18n.t(mapped);
    }
    return i18n.t(strictMode.value.supported === true
        ? 'ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.NOT_ENFORCED'
        : 'ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.UNSUPPORTED');
});
const strictModeReason = computed(() => {
    const reason = strictMode.value.reason;
    if (!reason) {
        return '';
    }
    return text(torStrictModeReasonKey(reason), 'ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE_REASON.UNKNOWN');
});
const plannedBlocks = computed<string[]>(() => (Array.isArray(strictMode.value.plannedBlocks)
    ? strictMode.value.plannedBlocks!.filter((entry) => typeof entry === 'string')
    : []));
const strictOutageSince = computed(() => {
    const value = strictMode.value.outageSince;
    return value ? formatTime(value) : '';
});
const strictLastTransition = computed(() => {
    const value = strictMode.value.lastTransitionAt;
    return value ? formatTime(value) : '';
});
const strictAppliedAt = computed(() => {
    const value = strictMode.value.appliedAt;
    return value ? formatTime(value) : '';
});
const strictGeneration = computed<number | null>(() => {
    const value = strictMode.value.generation;
    return typeof value === 'number' && Number.isFinite(value) ? value : null;
});
const strictBlockValue = (block: string): boolean | null | undefined => {
    const blocks = strictMode.value.blocks;
    if (!blocks || typeof blocks !== 'object') {
        return undefined;
    }
    return (blocks as Record<string, boolean | undefined>)[block];
};

const CAPABILITY_KEYS: Array<{ id: keyof NonNullable<TorStatusResponseDto['capabilities']>; key: string }> = [
    { id: 'pathProbe', key: 'pathProbe' },
    { id: 'strictAbortProbe', key: 'strictAbortProbe' },
    { id: 'localGeoIp', key: 'localGeoIp' },
    { id: 'controlProtocol', key: 'controlProtocol' },
    { id: 'deviceBoundLeakProbe', key: 'deviceBoundLeakProbe' },
    { id: 'torTcpEgressProbe', key: 'torTcpEgressProbe' },
    { id: 'strictModeEnforcement', key: 'strictModeEnforcement' }
];

function openTorPage(): void {
    if (ctx.router && typeof ctx.router.goToState === 'function') {
        ctx.router.goToState('tor');
    }
}
</script>

<template>
    <div
        class="tor-status-details"
        :class="{ 'is-compact': props.compact === true }"
        data-tor-status-details
        :data-tor-status="props.status.status || 'unknown'"
        :data-tor-device-state="device.state || 'unknown'"
    >
        <div class="tor-status-summary" data-tor-status-summary>
            <div class="tor-status-summary-main">
                <span class="doctor-badge tor-status-badge" :class="'tor-status-badge-' + statusTone" data-tor-status-badge>
                    {{ statusMessage }}
                </span>
                <span class="settings-info-text" data-tor-device-state-label>{{ deviceStateLabel }}</span>
            </div>
            <p v-if="device.usesTor !== true" class="settings-info-text tor-not-using-tor" role="note" data-tor-not-using-tor>
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.STATUS.DEVICE_NOT_USING_TOR') }}
            </p>
        </div>

        <div v-if="warnings.length > 0" class="settings-warning-banner tor-warning-banner" role="note" data-tor-warnings>
            <h5>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.WARNINGS_TITLE') }}</h5>
            <ul class="tor-token-list">
                <li v-for="token in warnings" :key="token" :data-tor-warning="token">
                    {{ text(torWarningKey(token), 'ADMINCONSOLE.DOCTOR.TOR.UNKNOWN_WARNING') }}
                </li>
            </ul>
        </div>

        <section class="tor-status-section config-frame" aria-labelledby="tor-bootstrap-heading" data-tor-section="bootstrap">
            <h5 id="tor-bootstrap-heading">{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.BOOTSTRAP.TITLE') }}</h5>
            <template v-if="usesTor">
                <template v-if="bootstrap.available">
                    <dl class="doctor-run-dl">
                        <div class="doctor-run-dl-row">
                            <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.BOOTSTRAP.TAG') }}</dt>
                            <dd data-tor-bootstrap-tag>{{ bootstrap.tag || '—' }}</dd>
                        </div>
                        <div v-if="bootstrapPercentage !== null" class="doctor-run-dl-row">
                            <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.BOOTSTRAP.PERCENTAGE') }}</dt>
                            <dd>
                                <div
                                    class="tor-progress"
                                    role="progressbar"
                                    :aria-valuenow="bootstrapPercentage"
                                    aria-valuemin="0"
                                    aria-valuemax="100"
                                    :aria-label="i18n.t('ADMINCONSOLE.DOCTOR.TOR.BOOTSTRAP.PROGRESS_ARIA')"
                                    data-tor-bootstrap-progress
                                >
                                    <span class="tor-progress-bar" :style="{ width: bootstrapPercentage + '%' }"></span>
                                </div>
                                <span class="tor-progress-value" data-tor-bootstrap-percentage>{{ bootstrapPercentage }} %</span>
                            </dd>
                        </div>
                        <div v-if="bootstrap.summary || bootstrap.phase" class="doctor-run-dl-row">
                            <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.BOOTSTRAP.PHASE') }}</dt>
                            <dd data-tor-bootstrap-phase>{{ bootstrap.phase || bootstrap.summary }}</dd>
                        </div>
                    </dl>
                    <p v-if="bootstrap.summary" class="settings-info-text" data-tor-bootstrap-summary>{{ bootstrap.summary }}</p>
                </template>
                <p v-else class="settings-info-text" role="note" data-tor-bootstrap-unavailable>
                    {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.BOOTSTRAP.UNAVAILABLE', { reason: bootstrapReason }) }}
                </p>
                <p class="tor-circuit-line">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.CIRCUIT.LABEL') }}:</span>
                    <span data-tor-circuit :data-tor-circuit-state="circuitState">{{ circuitLabel }}</span>
                </p>
                <div v-if="controlIssue" class="tor-control-note" role="note" data-tor-control>
                    <p>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.CONTROL.ISSUE') }}: {{ controlIssue }}</p>
                    <p v-if="control.lastErrorAt" class="settings-info-text">
                        {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.CONTROL.LAST_ERROR_AT', { time: formatTime(control.lastErrorAt) }) }}
                    </p>
                    <p v-if="control.lastReconnectFailureAt" class="settings-info-text" data-tor-control-reconnect>
                        {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.CONTROL.RECONNECT_FAILURE', {
                            time: formatTime(control.lastReconnectFailureAt),
                            reason: text(torControlErrorKey(control.lastReconnectFailureReason), 'ADMINCONSOLE.DOCTOR.TOR.CONTROL.UNKNOWN')
                        }) }}
                    </p>
                </div>
                <dl v-if="!props.compact" class="doctor-run-dl">
                    <div class="doctor-run-dl-row">
                        <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.CONTROL.REQUEST_CONNECTED') }}</dt>
                        <dd>{{ bool(control.requestConnected) }}</dd>
                    </div>
                    <div class="doctor-run-dl-row">
                        <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.CONTROL.EVENT_CONNECTED') }}</dt>
                        <dd>{{ bool(control.eventConnected) }}</dd>
                    </div>
                    <div v-if="control.lastConnectedAt" class="doctor-run-dl-row">
                        <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.CONTROL.LAST_CONNECTED') }}</dt>
                        <dd>{{ formatTime(control.lastConnectedAt) }}</dd>
                    </div>
                </dl>
            </template>
            <p v-else class="settings-info-text" role="note" data-tor-bootstrap-not-applicable>
                {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.BOOTSTRAP.NOT_APPLICABLE') }}
            </p>
        </section>

        <section class="tor-status-section config-frame" aria-labelledby="tor-exit-heading" data-tor-section="exit">
            <h5 id="tor-exit-heading">{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.EXIT.TITLE') }}</h5>
            <dl class="doctor-run-dl">
                <div class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.EXIT.CONFIGURED_COUNTRIES') }}</dt>
                    <dd data-tor-exit-configured>{{ configuredText }}</dd>
                </div>
                <div class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.EXIT.CONFIGURED_STRICT_NODES') }}</dt>
                    <dd data-tor-exit-strict-nodes>
                        {{ bool(exitNodes.strictNodes) }}
                        <span class="settings-info-text">({{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.EXIT.STRICT_NODES_HINT') }})</span>
                    </dd>
                </div>
                <div v-if="!props.compact && exitNodes.exitNodesRaw" class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.EXIT.RAW') }}</dt>
                    <dd><code data-tor-exit-raw>{{ exitNodes.exitNodesRaw }}</code></dd>
                </div>
                <div class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.EXIT.ACTUAL_COUNTRY') }}</dt>
                    <dd data-tor-exit-country>{{ actualCountryText }}</dd>
                </div>
                <div v-if="!props.compact" class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.EXIT.ACTUAL_CIRCUIT') }}</dt>
                    <dd data-tor-exit-circuit>{{ actualExit.circuitId || '—' }}</dd>
                </div>
                <div v-if="!props.compact" class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.EXIT.ACTUAL_RELAY') }}</dt>
                    <dd data-tor-exit-relay>
                        <template v-if="actualExit.exitNickname || actualExit.exitAddress">
                            {{ actualExit.exitNickname || '—' }}
                            <span v-if="actualExit.exitAddress"> · {{ actualExit.exitAddress }}</span>
                        </template>
                        <template v-else>—</template>
                    </dd>
                </div>
                <div v-if="!props.compact && actualExit.exitFingerprint" class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.EXIT.ACTUAL_FINGERPRINT') }}</dt>
                    <dd><code data-tor-exit-fingerprint>{{ actualExit.exitFingerprint }}</code></dd>
                </div>
                <div v-if="actualExit.countrySource" class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.EXIT.COUNTRY_SOURCE') }}</dt>
                    <dd data-tor-exit-country-source>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.EXIT.COUNTRY_SOURCE_LOCAL_GEOIP') }}</dd>
                </div>
            </dl>
            <p v-if="actualReasonText" class="settings-info-text" data-tor-exit-reason>
                {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.EXIT.ACTUAL_REASON', { reason: actualReasonText }) }}
            </p>
            <p
                v-if="exitMismatchState === 'mismatch'"
                class="tor-inline-warning"
                role="alert"
                data-tor-exit-mismatch="mismatch"
            >
                {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.EXIT.MISMATCH') }}
            </p>
            <p
                v-else-if="exitMismatchState === 'unknown'"
                class="settings-info-text"
                role="note"
                data-tor-exit-mismatch="unknown"
            >
                {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.EXIT.MISMATCH_UNKNOWN') }}
            </p>
            <p v-else class="settings-info-text" data-tor-exit-mismatch="match">
                {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.EXIT.MATCH') }}
            </p>
            <ul v-if="exitWarnings.length > 0" class="tor-token-list" data-tor-exit-warnings>
                <li v-for="token in exitWarnings" :key="token" :data-tor-exit-warning="token">
                    {{ text(torWarningKey(token), 'ADMINCONSOLE.DOCTOR.TOR.UNKNOWN_WARNING') }}
                </li>
            </ul>
            <div class="settings-inline-actions">
                <button type="button" class="settings-orange-link" data-tor-open-tor-page @click="openTorPage">
                    {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.EXIT.CHANGE_LINK') }}
                </button>
            </div>
        </section>

        <section class="tor-status-section config-frame" aria-labelledby="tor-latency-heading" data-tor-section="latency">
            <h5 id="tor-latency-heading">{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.LATENCY.TITLE') }}</h5>
            <template v-if="latency.measured === true && lastProbe">
                <dl class="doctor-run-dl" data-tor-latency="measured">
                    <div class="doctor-run-dl-row">
                        <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.LATENCY.VALUE') }}</dt>
                        <dd>
                            <span v-if="typeof lastProbe.latencyMs === 'number'" data-tor-latency-ms>{{ lastProbe.latencyMs }} ms</span>
                            <span v-else>—</span>
                        </dd>
                    </div>
                    <div class="doctor-run-dl-row">
                        <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.LATENCY.TARGET') }}</dt>
                        <dd>
                            {{ lastProbe.target || '—' }}
                            <span v-if="lastProbe.family" class="settings-info-text">({{ text('ADMINCONSOLE.DOCTOR.TOR.PROBE.FAMILY.' + String(lastProbe.family).toUpperCase(), 'ADMINCONSOLE.DOCTOR.TOR.PROBE.FAMILY.UNKNOWN') }})</span>
                        </dd>
                    </div>
                    <div class="doctor-run-dl-row">
                        <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.LATENCY.AT') }}</dt>
                        <dd data-tor-latency-at>{{ formatTime(lastProbe.at) }}</dd>
                    </div>
                    <div v-if="lastProbe.method" class="doctor-run-dl-row">
                        <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.LATENCY.METHOD') }}</dt>
                        <dd>{{ text(torProbeMethodKey(lastProbe.method)) }}</dd>
                    </div>
                    <div v-if="latencyOutcome" class="doctor-run-dl-row">
                        <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.LATENCY.OUTCOME') }}</dt>
                        <dd data-tor-latency-outcome>{{ latencyOutcome }}</dd>
                    </div>
                </dl>
            </template>
            <p v-else class="settings-info-text" role="note" data-tor-latency="not-measured">
                {{ latencyMessage }}
            </p>
        </section>

        <section class="tor-status-section config-frame" aria-labelledby="tor-disturbance-heading" data-tor-section="disturbance">
            <h5 id="tor-disturbance-heading">{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.DISTURBANCE.TITLE') }}</h5>
            <div :data-tor-disturbance="disturbance.hasDisturbance === true ? 'present' : 'none'">
                <template v-if="disturbance.hasDisturbance === true">
                    <p class="tor-inline-warning" role="note" data-tor-disturbance-present>{{ disturbanceMessage }}</p>
                    <div v-if="disturbance.last" class="tor-disturbance-event" data-tor-disturbance-last>
                        <p>
                            <strong>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.DISTURBANCE.LEVEL_LABEL') }}:</strong>
                            {{ text(torDisturbanceLevelKey(disturbance.last.level), 'ADMINCONSOLE.DOCTOR.TOR.DISTURBANCE.LEVEL.UNKNOWN') }}
                            · <code>{{ disturbance.last.event || '—' }}</code>
                            · {{ formatTime(disturbance.last.at) }}
                        </p>
                        <p v-if="disturbance.last.message" data-tor-disturbance-message>{{ disturbance.last.message }}</p>
                    </div>
                    <p v-if="disturbance.lastReconnectFailure" class="settings-info-text" data-tor-disturbance-reconnect>
                        {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.DISTURBANCE.RECONNECT_FAILURE', {
                            time: formatTime(disturbance.lastReconnectFailure.at),
                            reason: text(torControlErrorKey(disturbance.lastReconnectFailure.reason), 'ADMINCONSOLE.DOCTOR.TOR.CONTROL.UNKNOWN')
                        }) }}
                    </p>
                </template>
                <p v-else class="settings-info-text" role="note" data-tor-disturbance-none>
                    {{ i18n.t(keyOr(torBackendKeyToUi(disturbance.messageKey), 'ADMINCONSOLE.DOCTOR.TOR.DISTURBANCE.NONE'), { since: disturbanceSince }) }}
                </p>
                <p v-if="disturbance.since" class="settings-info-text" data-tor-disturbance-since>
                    {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.DISTURBANCE.SINCE', { since: disturbanceSince }) }}
                    <template v-if="sinceLabelText"> · {{ sinceLabelText }}</template>
                </p>
            </div>
        </section>

        <section class="tor-status-section config-frame" aria-labelledby="tor-dns-path-heading" data-tor-section="dns-path">
            <h5 id="tor-dns-path-heading">{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.DNS.TITLE') }}</h5>
            <dl class="doctor-run-dl">
                <div class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.DNS.EFFECTIVE_RESOLVER') }}</dt>
                    <dd data-tor-dns-resolver>
                        <code>{{ dnsPath.resolver || '—' }}</code>
                        <span class="settings-info-text">({{ resolverSourceText }})</span>
                    </dd>
                </div>
                <div class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.DNS.DEFAULT_RESOLVER') }}</dt>
                    <dd data-tor-dns-default-resolver>{{ dnsPath.defaultResolver || '—' }}</dd>
                </div>
                <div class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.DNS.ASSIGNED_RESOLVER') }}</dt>
                    <dd data-tor-dns-assigned-resolver>{{ dnsPath.assignedResolver || '—' }}</dd>
                </div>
                <div class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.DNS.FLAGS') }}</dt>
                    <dd>
                        <span data-tor-dns-uses-tor-resolver>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.DNS.USES_TOR_RESOLVER') }}: {{ bool(dnsPath.usesTorResolver) }}</span>
                        · <span>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.DNS.OVER_TOR') }}: {{ bool(dnsPath.overTor) }}</span>
                        · <span>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.DNS.STRICT_NODES') }}: {{ bool(dnsPath.strictFlags?.strictNodes) }}</span>
                    </dd>
                </div>
            </dl>
            <ol class="tor-dns-chain" data-tor-dns-chain>
                <li
                    v-for="step in dnsSteps"
                    :key="step.id || step.labelKey"
                    class="tor-dns-step"
                    :data-tor-dns-step="step.id || ''"
                    :data-tor-dns-step-status="step.status || ''"
                >
                    <span class="tor-dns-step-label">{{ stepLabel(step) }}</span>
                    <span v-if="step.resolver" class="settings-info-text"> · <code>{{ step.resolver }}</code></span>
                    <span v-if="typeof step.port === 'number'" class="settings-info-text"> · Port {{ step.port }}</span>
                </li>
            </ol>
            <p v-if="dnsPath.mismatch === true" class="tor-inline-warning" role="alert" data-tor-dns-mismatch="true">
                {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.DNS.MISMATCH') }}
            </p>
            <p v-else class="settings-info-text" data-tor-dns-mismatch="false">
                {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.DNS.MATCH') }}
            </p>
            <ul v-if="dnsWarnings.length > 0" class="tor-token-list" data-tor-dns-warnings>
                <li v-for="token in dnsWarnings" :key="token" :data-tor-dns-warning="token">
                    {{ text(torWarningKey(token), 'ADMINCONSOLE.DOCTOR.TOR.UNKNOWN_WARNING') }}
                </li>
            </ul>
        </section>

        <section
            class="tor-status-section config-frame"
            aria-labelledby="tor-strict-heading"
            data-tor-section="strict-mode"
            :data-tor-strict-state="strictState"
        >
            <h5 id="tor-strict-heading">{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.TITLE') }}</h5>
            <div class="tor-strict-badge-row" data-tor-strict-badge-row>
                <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.STATE_LABEL') }}:</span>
                <span
                    class="doctor-badge tor-status-badge"
                    :class="'tor-status-badge-' + strictStateTone"
                    data-tor-strict-state-badge
                    :data-tor-strict-state-value="strictState"
                >{{ strictStateLabel }}</span>
            </div>
            <p
                class="tor-inline-warning"
                :class="{ 'tor-inline-ok': strictMode.enforced === true }"
                role="note"
                data-tor-strict-enforced
                :data-tor-strict-enforced-state="strictMode.enforced === true ? 'enforced' : 'not-enforced'"
            >
                {{ strictMode.enforced === true
                    ? i18n.t('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.ENFORCED')
                    : i18n.t('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.NOT_ENFORCED') }}
            </p>
            <p v-if="strictState === 'outage'" class="tor-inline-warning" role="alert" data-tor-strict-outage>
                {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.OUTAGE_WARNING') }}
                <template v-if="strictOutageSince"> · {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.OUTAGE_SINCE', { time: strictOutageSince }) }}</template>
            </p>
            <p v-else-if="strictState === 'unknown' && strictMode.enabled === true" class="tor-inline-warning" role="alert" data-tor-strict-unknown>
                {{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.UNKNOWN_WARNING') }}
            </p>
            <p class="settings-info-text" data-tor-strict-note>{{ strictModeNote }}</p>
            <dl class="doctor-run-dl">
                <div class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.SUPPORTED') }}</dt>
                    <dd data-tor-strict-supported>{{ bool(strictMode.supported) }}</dd>
                </div>
                <div class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.STATE_LABEL') }}</dt>
                    <dd data-tor-strict-state-row>{{ strictStateLabel }}</dd>
                </div>
                <div class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.AVAILABLE') }}</dt>
                    <dd data-tor-strict-available>{{ bool(strictMode.available) }}</dd>
                </div>
                <div class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.ENABLED') }}</dt>
                    <dd data-tor-strict-enabled>{{ bool(strictMode.enabled) }}</dd>
                </div>
                <div class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.FAIL_CLOSED') }}</dt>
                    <dd data-tor-strict-fail-closed>{{ bool(strictMode.failClosed) }}</dd>
                </div>
                <div v-if="strictModeReason" class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.REASON') }}</dt>
                    <dd data-tor-strict-reason>{{ strictModeReason }}</dd>
                </div>
                <div v-if="strictOutageSince" class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.OUTAGE_SINCE_LABEL') }}</dt>
                    <dd data-tor-strict-outage-since>{{ strictOutageSince }}</dd>
                </div>
                <div v-if="strictLastTransition" class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.LAST_TRANSITION') }}</dt>
                    <dd data-tor-strict-last-transition>{{ strictLastTransition }}</dd>
                </div>
                <div v-if="strictAppliedAt" class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.APPLIED_AT') }}</dt>
                    <dd data-tor-strict-applied-at>{{ strictAppliedAt }}</dd>
                </div>
                <div v-if="strictGeneration !== null" class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.GENERATION') }}</dt>
                    <dd data-tor-strict-generation>{{ strictGeneration }}</dd>
                </div>
                <div class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.TOR_STRICT_NODES') }}</dt>
                    <dd>
                        {{ bool(strictMode.torStrictNodes) }}
                        <span class="settings-info-text">({{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.TOR_STRICT_NODES_HINT') }})</span>
                    </dd>
                </div>
                <div class="doctor-run-dl-row">
                    <dt>{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.EXIT_RESTRICTED') }}</dt>
                    <dd>{{ bool(strictMode.exitNodesRestricted) }}</dd>
                </div>
            </dl>
            <div class="tor-block-grid" data-tor-strict-blocks>
                <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.ACTIVE_BLOCKS') }}:</span>
                <ul class="tor-token-list">
                    <li
                        v-for="block in ['ipv4', 'ipv6', 'quic', 'lan']"
                        :key="block"
                        :data-tor-strict-block="block"
                        :data-tor-strict-block-active="strictBlockValue(block) === true ? 'true' : strictBlockValue(block) === false ? 'false' : 'unknown'"
                    >
                        {{ text(torStrictBlockKey(block)) }}: {{ bool(strictBlockValue(block)) }}
                    </li>
                </ul>
            </div>
            <div v-if="plannedBlocks.length > 0" class="tor-block-grid" data-tor-strict-planned>
                <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.STRICT_MODE.PLANNED_BLOCKS') }}:</span>
                <ul class="tor-token-list">
                    <li v-for="block in plannedBlocks" :key="block">{{ text(torStrictBlockKey(block)) }}</li>
                </ul>
            </div>
        </section>

        <section v-if="!props.compact" class="tor-status-section config-frame" aria-labelledby="tor-capabilities-heading" data-tor-section="capabilities">
            <h5 id="tor-capabilities-heading">{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.CAPABILITIES.TITLE') }}</h5>
            <ul class="tor-token-list">
                <li v-for="capability in CAPABILITY_KEYS" :key="capability.id" :data-tor-capability="capability.id">
                    {{ text(torCapabilityKey(capability.key)) }}: {{ bool(capabilities[capability.id]) }}
                </li>
            </ul>
        </section>

        <section v-if="notes.length > 0" class="tor-status-section config-frame" aria-labelledby="tor-notes-heading" data-tor-section="notes">
            <h5 id="tor-notes-heading">{{ i18n.t('ADMINCONSOLE.DOCTOR.TOR.NOTES_TITLE') }}</h5>
            <ul class="tor-token-list" data-tor-notes>
                <li v-for="token in notes" :key="token" :data-tor-note="token">
                    {{ text(torNoteKey(token), 'ADMINCONSOLE.DOCTOR.TOR.UNKNOWN_NOTE') }}
                </li>
            </ul>
        </section>
    </div>
</template>
