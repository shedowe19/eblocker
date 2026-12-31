<script setup lang="ts">
import { computed, inject, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { settingsContextKey } from '../../context';
import {
    DEVELOPER_ERROR_PREFIX,
    developerErrorKey,
    formatDeveloperBytes,
    isValidWireGuardEndpointHost,
    isValidWireGuardPeerName,
    normalizeWireGuardEndpointType,
    normalizeWireGuardMode,
    wireGuardCheckLabelKey,
    wireGuardConflictReport,
    wireGuardErrorKey,
    wireGuardGatedErrorKey,
    wireGuardModeErrorKey,
    WIREGUARD_LITE_REQUIRED_ERROR_KEY,
    type WireGuardEndpointConfig,
    type WireGuardEndpointType,
    type WireGuardMode,
    type WireGuardPeer,
    type WireGuardPeerTelemetry,
    type WireGuardPreflightCheck,
    type WireGuardPreflightReport,
    type WireGuardServerStatus
} from '../../services/developer';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

const INACTIVE_KEY = DEVELOPER_ERROR_PREFIX + 'INACTIVE';
const WIREGUARD_KEY_PREFIX = 'ADMINCONSOLE.DEVELOPER.WIREGUARD.';
const MODE_OPTIONS: WireGuardMode[] = ['AUS', 'LITE'];
const ENDPOINT_TYPES: WireGuardEndpointType[] = ['FIXED_IP', 'DYN_DNS', 'EBLOCKER_DYN_DNS'];

const gated = ref(false);
const initialized = ref(false);
const gatedDataLoaded = ref(false);
let initializing = false;
let gatedDataLoading = false;
let disposed = false;

const developerActive = computed(() => {
    const developer = ctx.developer;
    if (typeof developer.isActive === 'function') {
        return developer.isActive();
    }
    const state = developer.state;
    return !state || state.active !== false;
});
const isDeveloperInactive = computed(() => !developerActive.value || gated.value);

const gatingAlert = ref<HTMLElement | null>(null);
const statusHeading = ref<HTMLElement | null>(null);
const statusAlert = ref<HTMLElement | null>(null);
const modeAlert = ref<HTMLElement | null>(null);
const modeNoticeRef = ref<HTMLElement | null>(null);
const preflightSummaryRef = ref<HTMLElement | null>(null);
const preflightAlert = ref<HTMLElement | null>(null);
const endpointAlert = ref<HTMLElement | null>(null);
const endpointHostErrorRef = ref<HTMLElement | null>(null);
const endpointNoticeRef = ref<HTMLElement | null>(null);
const peerNameErrorRef = ref<HTMLElement | null>(null);
const peersAlert = ref<HTMLElement | null>(null);
const peerAlert = ref<HTMLElement | null>(null);
const peerNoticeRef = ref<HTMLElement | null>(null);
const qrHeading = ref<HTMLElement | null>(null);
const resetAlert = ref<HTMLElement | null>(null);
const resetNoticeRef = ref<HTMLElement | null>(null);

const status = ref<WireGuardServerStatus | null>(null);
const statusLoading = ref(false);
const statusError = ref('');

const selectedMode = ref<WireGuardMode>('AUS');
const modeBusy = ref(false);
const modeError = ref('');
const modeNotice = ref('');
const modeNoticeParams = ref<Record<string, unknown>>({});

const preflightReport = ref<WireGuardPreflightReport | null>(null);
const preflightLoading = ref(false);
const preflightError = ref('');

const endpoint = ref<WireGuardEndpointConfig>({ type: 'FIXED_IP', host: '' });
const endpointLoaded = ref(false);
const endpointLoading = ref(false);
const endpointError = ref('');
const endpointType = ref<WireGuardEndpointType>('FIXED_IP');
const endpointHost = ref('');
const endpointHostError = ref('');
const endpointSaving = ref(false);
const endpointSaved = ref(false);

const peers = ref<WireGuardPeer[]>([]);
const peersLoading = ref(false);
const peersError = ref('');
const peerName = ref('');
const peerNameError = ref('');
const peerCreating = ref(false);
const peerActionError = ref('');
const peerActionNotice = ref('');
const peerActionNoticeParams = ref<Record<string, unknown>>({});
const peerBusy = ref<Record<number, string>>({});
const qr = ref<{ peerId: number; peerName: string; url: string } | null>(null);

const resetBusy = ref(false);
const resetError = ref('');
const resetNotice = ref('');

function focusRef(target: { value: HTMLElement | null }): void {
    void nextTick(() => {
        if (target.value) {
            target.value.focus();
        }
    });
}

function currentModeRaw(): string {
    const mode = status.value && typeof status.value.mode === 'string' ? status.value.mode.trim().toUpperCase() : '';
    return mode;
}

function modeLabel(mode: string): string {
    const key = WIREGUARD_KEY_PREFIX + 'SCOPE.' + (mode || 'AUS') + '_LABEL';
    if (i18n.has(key)) {
        return i18n.t(key);
    }
    return mode || i18n.t(WIREGUARD_KEY_PREFIX + 'SCOPE.AUS_LABEL');
}

const currentMode = computed<WireGuardMode>(() => normalizeWireGuardMode(currentModeRaw()));
const isLite = computed(() => currentMode.value === 'LITE');
const isLiteMode = computed(() => currentMode.value === 'LITE');
const canApplyMode = computed(() =>
    status.value !== null
    && !statusLoading.value
    && !modeBusy.value
    && !isDeveloperInactive.value
    && selectedMode.value !== currentMode.value);

const modeLabelText = computed(() => modeLabel(currentModeRaw()));
const serverPublicKey = computed(() => {
    const key = status.value && typeof status.value.serverPublicKey === 'string' ? status.value.serverPublicKey.trim() : '';
    return key.length > 0 ? key : '';
});
const peerCount = computed(() => {
    const count = status.value ? status.value.peerCount : undefined;
    if (typeof count === 'number' && Number.isFinite(count)) {
        return count;
    }
    const runtimePeers = status.value && status.value.runtime ? status.value.runtime.peers : undefined;
    return typeof runtimePeers === 'number' && Number.isFinite(runtimePeers) ? runtimePeers : 0;
});

function yesNo(value: unknown): string {
    if (value === true) {
        return i18n.t(WIREGUARD_KEY_PREFIX + 'STATUS.YES');
    }
    if (value === false) {
        return i18n.t(WIREGUARD_KEY_PREFIX + 'STATUS.NO');
    }
    return '—';
}

const lastErrorText = computed(() => {
    const raw = status.value && typeof status.value.lastError === 'string' ? status.value.lastError.trim() : '';
    if (raw.length === 0) {
        return '';
    }
    if (raw === 'apply_failed') {
        return i18n.t(WIREGUARD_KEY_PREFIX + 'STATUS.LAST_ERROR_APPLY_FAILED');
    }
    if (raw === 'disable_failed') {
        return i18n.t(WIREGUARD_KEY_PREFIX + 'STATUS.LAST_ERROR_DISABLE_FAILED');
    }
    if (raw === 'boot_start_failed') {
        return i18n.t(WIREGUARD_KEY_PREFIX + 'STATUS.LAST_ERROR_BOOT_FAILED');
    }
    if (raw === 'mode_full_not_supported') {
        return i18n.t(WIREGUARD_KEY_PREFIX + 'STATUS.LAST_ERROR_MODE_FULL_NOT_SUPPORTED');
    }
    return raw;
});

const runtimeErrorText = computed(() => {
    const raw = status.value && status.value.runtime && typeof status.value.runtime.error === 'string'
        ? status.value.runtime.error.trim()
        : '';
    if (raw.length === 0) {
        return '';
    }
    if (raw === 'status-unavailable') {
        return i18n.t(WIREGUARD_KEY_PREFIX + 'STATUS.RUNTIME_STATUS_UNAVAILABLE');
    }
    return raw;
});

const ipv6 = computed(() => (status.value && status.value.ipv6) || {});
const showLeakWarning = computed(() => isLite.value || ipv6.value.leakWarning === true);

const preflightChecks = computed(() => {
    const report = preflightReport.value;
    const checks: WireGuardPreflightCheck[] = report && Array.isArray(report.checks) ? report.checks : [];
    return checks.map((check, index) => {
        const statusValue = typeof check.status === 'string' ? check.status.trim().toUpperCase() : '';
        const statusKey = WIREGUARD_KEY_PREFIX + 'PREFLIGHT.STATUS.' + statusValue;
        const labelKey = wireGuardCheckLabelKey(check);
        let label = check.id || ('check-' + index);
        if (labelKey && i18n.has(labelKey)) {
            label = i18n.t(labelKey);
        } else if (typeof check.messageKey === 'string' && check.messageKey.trim().length > 0) {
            label = check.messageKey.trim();
        }
        return {
            key: (check.id || 'check') + '-' + index,
            id: check.id || '',
            status: statusValue,
            statusLabel: i18n.has(statusKey) ? i18n.t(statusKey) : (statusValue || '—'),
            label,
            value: typeof check.value === 'string' && check.value.trim().length > 0 ? check.value : '—'
        };
    });
});

const preflightWarnings = computed(() => {
    const report = preflightReport.value;
    const count = report ? report.warnings : undefined;
    return typeof count === 'number' && Number.isFinite(count) ? count : 0;
});

const preflightSummaryText = computed(() => {
    const report = preflightReport.value;
    if (!report) {
        return '';
    }
    if (report.blocked === true) {
        return i18n.t(WIREGUARD_KEY_PREFIX + 'PREFLIGHT.RESULT_BLOCKED');
    }
    if (preflightWarnings.value > 0 || report.requiresConfirmation === true) {
        return i18n.t(WIREGUARD_KEY_PREFIX + 'PREFLIGHT.RESULT_WARNINGS', { count: preflightWarnings.value });
    }
    return i18n.t(WIREGUARD_KEY_PREFIX + 'PREFLIGHT.RESULT_PASSED');
});

const preflightSummaryClass = computed(() => {
    const report = preflightReport.value;
    if (!report) {
        return 'settings-info-text';
    }
    if (report.blocked === true) {
        return 'settings-field-error';
    }
    if (preflightWarnings.value > 0 || report.requiresConfirmation === true) {
        return 'settings-warning-text';
    }
    return 'settings-success-text';
});

const telemetryByPublicKey = computed(() => {
    const map = new Map<string, WireGuardPeerTelemetry>();
    const list = status.value && status.value.runtime && Array.isArray(status.value.runtime.peerTelemetry)
        ? status.value.runtime.peerTelemetry
        : [];
    list.forEach((entry) => {
        if (entry && typeof entry.publicKey === 'string' && entry.publicKey.length > 0) {
            map.set(entry.publicKey, entry);
        }
    });
    return map;
});

function telemetryFor(peer: WireGuardPeer): WireGuardPeerTelemetry | null {
    if (!peer || typeof peer.publicKey !== 'string') {
        return null;
    }
    return telemetryByPublicKey.value.get(peer.publicKey) || null;
}

function handshakeText(peer: WireGuardPeer): string {
    const telemetry = telemetryFor(peer);
    if (!telemetry) {
        return i18n.t(WIREGUARD_KEY_PREFIX + 'PEERS.TELEMETRY_UNAVAILABLE');
    }
    const epoch = telemetry.latestHandshakeEpochSeconds;
    if (typeof epoch !== 'number' || !Number.isFinite(epoch) || epoch <= 0) {
        return i18n.t(WIREGUARD_KEY_PREFIX + 'PEERS.HANDSHAKE_NEVER');
    }
    const date = new Date(epoch * 1000);
    if (Number.isNaN(date.getTime())) {
        return i18n.t(WIREGUARD_KEY_PREFIX + 'PEERS.HANDSHAKE_NEVER');
    }
    try {
        return date.toLocaleString(i18n.locale.value === 'de' ? 'de-DE' : 'en-US', {
            dateStyle: 'medium',
            timeStyle: 'short'
        });
    } catch (error) {
        return date.toLocaleString();
    }
}

function rxTxText(peer: WireGuardPeer): string {
    const telemetry = telemetryFor(peer);
    if (!telemetry) {
        return i18n.t(WIREGUARD_KEY_PREFIX + 'PEERS.TELEMETRY_UNAVAILABLE');
    }
    const rx = typeof telemetry.rxBytes === 'number' && Number.isFinite(telemetry.rxBytes)
        ? telemetry.rxBytes
        : 0;
    const tx = typeof telemetry.txBytes === 'number' && Number.isFinite(telemetry.txBytes)
        ? telemetry.txBytes
        : 0;
    return formatDeveloperBytes(rx) + ' / ' + formatDeveloperBytes(tx);
}

function peerDisplayName(peer: WireGuardPeer): string {
    if (peer && typeof peer.name === 'string' && peer.name.trim().length > 0) {
        return peer.name.trim();
    }
    return peer && typeof peer.id === 'number' ? '#' + peer.id : '';
}

function peerBusyAction(peerId: number): string {
    return (peerBusy.value && peerBusy.value[peerId]) || '';
}

function setPeerBusy(peerId: number, action: string): void {
    peerBusy.value = { ...peerBusy.value, [peerId]: action };
}

function clearPeerBusy(peerId: number): void {
    const next = { ...peerBusy.value };
    delete next[peerId];
    peerBusy.value = next;
}

function clearQr(): void {
    const current = qr.value;
    qr.value = null;
    if (current && typeof window !== 'undefined' && window.URL && typeof window.URL.revokeObjectURL === 'function') {
        window.URL.revokeObjectURL(current.url);
    }
}

function handleInactiveKey(key: string): boolean {
    if (key === INACTIVE_KEY) {
        setInactive();
        return true;
    }
    return false;
}

function setInactive(): void {
    gated.value = true;
    clearQr();
    status.value = null;
    peers.value = [];
    peerBusy.value = {};
    preflightReport.value = null;
    preflightError.value = '';
    endpoint.value = { type: 'FIXED_IP', host: '' };
    endpointType.value = 'FIXED_IP';
    endpointHost.value = '';
    endpointLoaded.value = false;
    endpointError.value = '';
    endpointHostError.value = '';
    endpointSaved.value = false;
    peerName.value = '';
    peerNameError.value = '';
    peerActionError.value = '';
    peerActionNotice.value = '';
    modeError.value = '';
    modeNotice.value = '';
    statusError.value = '';
    peersError.value = '';
    resetError.value = '';
    resetNotice.value = '';
    gatedDataLoaded.value = false;
    focusRef(gatingAlert);
}

function clearGatedState(): void {
    clearQr();
    peers.value = [];
    peerBusy.value = {};
    peerName.value = '';
    peerNameError.value = '';
    peersError.value = '';
    peerActionError.value = '';
    peerActionNotice.value = '';
    endpoint.value = { type: 'FIXED_IP', host: '' };
    endpointType.value = 'FIXED_IP';
    endpointHost.value = '';
    endpointHostError.value = '';
    endpointError.value = '';
    endpointSaved.value = false;
    endpointLoaded.value = false;
    gatedDataLoaded.value = false;
}

function applyStatus(data: WireGuardServerStatus | null | undefined, syncSelection: boolean = true): void {
    status.value = data && typeof data === 'object' ? data : {};
    const mode = normalizeWireGuardMode(status.value.mode);
    if (syncSelection) {
        selectedMode.value = mode;
    }
    if (mode !== 'LITE') {
        // Endpoint/peers/LAN/config/QR endpoints are only available while Lite is active.
        clearGatedState();
    }
}

async function loadGatedData(): Promise<void> {
    if (isDeveloperInactive.value || !isLiteMode.value || gatedDataLoading) {
        return;
    }
    gatedDataLoading = true;
    gatedDataLoaded.value = true;
    try {
        await Promise.allSettled([loadEndpoint(), loadPeers()]);
    } finally {
        gatedDataLoading = false;
    }
}

function applyEndpoint(data: WireGuardEndpointConfig | null | undefined): void {
    const type = normalizeWireGuardEndpointType(data ? data.type : undefined);
    const host = data && typeof data.host === 'string' ? data.host : '';
    endpoint.value = { type, host };
    endpointType.value = type;
    endpointHost.value = host;
    endpointLoaded.value = true;
    endpointHostError.value = '';
}

async function loadStatus(): Promise<void> {
    if (isDeveloperInactive.value || statusLoading.value) {
        return;
    }
    statusLoading.value = true;
    statusError.value = '';
    let shouldLoadGated = false;
    try {
        const response = await ctx.developer.getWireGuardStatus();
        if (isDeveloperInactive.value) {
            return;
        }
        applyStatus(response.data, true);
        shouldLoadGated = isLiteMode.value && !gatedDataLoaded.value && !gatedDataLoading;
    } catch (error) {
        const key = wireGuardErrorKey(error);
        if (handleInactiveKey(key)) {
            return;
        }
        statusError.value = key;
        focusRef(statusAlert);
    } finally {
        statusLoading.value = false;
    }
    if (shouldLoadGated) {
        await loadGatedData();
    }
}

async function loadStatusSilently(): Promise<void> {
    if (isDeveloperInactive.value) {
        return;
    }
    try {
        const response = await ctx.developer.getWireGuardStatus();
        if (isDeveloperInactive.value) {
            return;
        }
        applyStatus(response.data, false);
    } catch (error) {
        const key = wireGuardErrorKey(error);
        handleInactiveKey(key);
        // Keep the last known status when a background refresh fails.
    }
}

async function fetchPreflightReport(target: WireGuardMode): Promise<WireGuardPreflightReport | null> {
    if (isDeveloperInactive.value) {
        return null;
    }
    preflightLoading.value = true;
    preflightError.value = '';
    try {
        const response = await ctx.developer.getWireGuardPreflight(target);
        if (isDeveloperInactive.value) {
            return null;
        }
        const data = response.data && typeof response.data === 'object' ? response.data : null;
        if (!data) {
            throw DEVELOPER_ERROR_PREFIX + 'INVALID_RESPONSE';
        }
        preflightReport.value = data;
        return data;
    } catch (error) {
        const key = wireGuardErrorKey(error);
        if (handleInactiveKey(key)) {
            return null;
        }
        preflightError.value = key;
        return null;
    } finally {
        preflightLoading.value = false;
    }
}

async function runPreflight(): Promise<void> {
    if (preflightLoading.value || modeBusy.value || isDeveloperInactive.value) {
        return;
    }
    const report = await fetchPreflightReport('LITE');
    if (isDeveloperInactive.value) {
        return;
    }
    if (report) {
        focusRef(preflightSummaryRef);
    } else {
        if (preflightError.value) {
            ctx.notifications.error(preflightError.value);
        }
        focusRef(preflightAlert);
    }
}

async function confirmModeChange(target: WireGuardMode, report: WireGuardPreflightReport | null): Promise<boolean> {
    const warnings = report && typeof report.warnings === 'number' && Number.isFinite(report.warnings)
        ? report.warnings
        : 0;
    try {
        if (target === 'LITE') {
            await ctx.dialogService.confirm({
                titleKey: WIREGUARD_KEY_PREFIX + 'MODE.CONFIRM.LITE_TITLE',
                textKey: WIREGUARD_KEY_PREFIX + 'MODE.CONFIRM.LITE_TEXT',
                textParams: { count: warnings },
                additionalTextKey: WIREGUARD_KEY_PREFIX + 'MODE.IPV6_WARNING',
                okKey: WIREGUARD_KEY_PREFIX + 'MODE.CONFIRM.OK',
                cancelKey: WIREGUARD_KEY_PREFIX + 'MODE.CONFIRM.CANCEL'
            });
        } else {
            await ctx.dialogService.confirm({
                titleKey: WIREGUARD_KEY_PREFIX + 'MODE.CONFIRM.AUS_TITLE',
                textKey: WIREGUARD_KEY_PREFIX + 'MODE.CONFIRM.AUS_TEXT',
                okKey: WIREGUARD_KEY_PREFIX + 'MODE.CONFIRM.OK',
                cancelKey: WIREGUARD_KEY_PREFIX + 'MODE.CONFIRM.CANCEL',
                danger: true
            });
        }
        return true;
    } catch (cancelled) {
        return false;
    }
}

async function applyMode(): Promise<void> {
    if (!canApplyMode.value) {
        return;
    }
    const target = selectedMode.value;
    modeError.value = '';
    modeNotice.value = '';
    modeBusy.value = true;
    try {
        let report: WireGuardPreflightReport | null = null;
        if (target === 'LITE') {
            report = await fetchPreflightReport('LITE');
            if (isDeveloperInactive.value) {
                return;
            }
            if (!report) {
                const key = preflightError.value || (WIREGUARD_KEY_PREFIX + 'ERROR.ACTION_FAILED');
                modeError.value = key;
                if (key !== INACTIVE_KEY) {
                    ctx.notifications.error(key);
                }
                focusRef(modeAlert);
                return;
            }
            if (report.blocked === true) {
                modeError.value = WIREGUARD_KEY_PREFIX + 'CONFLICT.PREFLIGHT_FAILED';
                ctx.notifications.error(modeError.value);
                focusRef(modeAlert);
                return;
            }
        }
        if (disposed || isDeveloperInactive.value) {
            return;
        }
        const confirmed = await confirmModeChange(target, report);
        if (!confirmed || disposed || isDeveloperInactive.value) {
            return;
        }
        try {
            const response = await ctx.developer.setWireGuardMode(target, target === 'LITE');
            if (isDeveloperInactive.value) {
                return;
            }
            clearQr();
            applyStatus(response.data, true);
            if (isLiteMode.value) {
                await loadGatedData();
            } else {
                clearGatedState();
            }
            modeNotice.value = WIREGUARD_KEY_PREFIX + 'MODE.APPLIED';
            modeNoticeParams.value = { mode: modeLabelText.value };
            ctx.notifications.info(modeNotice.value, modeNoticeParams.value);
            focusRef(statusHeading);
        } catch (error) {
            const key = wireGuardModeErrorKey(error);
            if (handleInactiveKey(key)) {
                return;
            }
            const conflictReport = wireGuardConflictReport(error);
            if (conflictReport) {
                preflightReport.value = conflictReport;
                preflightError.value = '';
            }
            modeError.value = key;
            ctx.notifications.error(key);
            focusRef(modeAlert);
        }
    } finally {
        modeBusy.value = false;
    }
}

async function loadEndpoint(): Promise<void> {
    if (isDeveloperInactive.value || !isLiteMode.value || endpointLoading.value) {
        return;
    }
    endpointLoading.value = true;
    endpointError.value = '';
    try {
        const response = await ctx.developer.getWireGuardEndpoint();
        if (isDeveloperInactive.value) {
            return;
        }
        applyEndpoint(response.data);
        endpointSaved.value = false;
    } catch (error) {
        const key = wireGuardGatedErrorKey(error);
        if (handleInactiveKey(key)) {
            return;
        }
        if (key === WIREGUARD_LITE_REQUIRED_ERROR_KEY) {
            ctx.notifications.error(key);
            await loadStatus();
            if (!isDeveloperInactive.value && isLiteMode.value) {
                endpointError.value = key;
                focusRef(endpointAlert);
            }
            return;
        }
        endpointError.value = key;
        focusRef(endpointAlert);
    } finally {
        endpointLoading.value = false;
    }
}

async function saveEndpoint(): Promise<void> {
    if (endpointSaving.value || endpointLoading.value || !endpointLoaded.value || isDeveloperInactive.value || !isLiteMode.value) {
        return;
    }
    endpointError.value = '';
    endpointHostError.value = '';
    endpointSaved.value = false;
    const type = normalizeWireGuardEndpointType(endpointType.value);
    const host = endpointHost.value.trim();
    if (type !== 'EBLOCKER_DYN_DNS' && !isValidWireGuardEndpointHost(host)) {
        endpointHostError.value = WIREGUARD_KEY_PREFIX + 'ENDPOINT.INVALID_HOST';
        focusRef(endpointHostErrorRef);
        return;
    }
    endpointSaving.value = true;
    try {
        const response = await ctx.developer.setWireGuardEndpoint({
            type,
            host: type === 'EBLOCKER_DYN_DNS' ? null : host
        });
        if (isDeveloperInactive.value) {
            return;
        }
        applyEndpoint(response.data && typeof response.data === 'object'
            ? response.data
            : { type, host: type === 'EBLOCKER_DYN_DNS' ? null : host });
        endpointSaved.value = true;
        ctx.notifications.info(WIREGUARD_KEY_PREFIX + 'ENDPOINT.SAVED');
        focusRef(endpointNoticeRef);
    } catch (error) {
        const key = wireGuardGatedErrorKey(error);
        if (handleInactiveKey(key)) {
            return;
        }
        endpointError.value = key;
        ctx.notifications.error(key);
        focusRef(endpointAlert);
        if (key === WIREGUARD_LITE_REQUIRED_ERROR_KEY) {
            void loadStatus();
        }
    } finally {
        endpointSaving.value = false;
    }
}

async function loadPeers(): Promise<void> {
    if (isDeveloperInactive.value || !isLiteMode.value || peersLoading.value) {
        return;
    }
    peersLoading.value = true;
    peersError.value = '';
    try {
        const response = await ctx.developer.getWireGuardPeers();
        if (isDeveloperInactive.value) {
            return;
        }
        peers.value = Array.isArray(response.data) ? response.data : [];
        if (qr.value && !peers.value.some((peer) => peer.id === qr.value!.peerId)) {
            clearQr();
        }
    } catch (error) {
        const key = wireGuardGatedErrorKey(error);
        if (handleInactiveKey(key)) {
            return;
        }
        if (key === WIREGUARD_LITE_REQUIRED_ERROR_KEY) {
            ctx.notifications.error(key);
            await loadStatus();
            if (!isDeveloperInactive.value && isLiteMode.value) {
                peersError.value = key;
                focusRef(peersAlert);
            }
            return;
        }
        peersError.value = key;
        focusRef(peersAlert);
    } finally {
        peersLoading.value = false;
    }
}

async function createPeer(): Promise<void> {
    if (peerCreating.value || isDeveloperInactive.value || !isLiteMode.value) {
        return;
    }
    peerNameError.value = '';
    peerActionError.value = '';
    peerActionNotice.value = '';
    const name = peerName.value.trim();
    if (name.length === 0) {
        peerNameError.value = WIREGUARD_KEY_PREFIX + 'PEERS.NAME_REQUIRED';
        focusRef(peerNameErrorRef);
        return;
    }
    if (!isValidWireGuardPeerName(name)) {
        peerNameError.value = WIREGUARD_KEY_PREFIX + 'PEERS.NAME_INVALID';
        focusRef(peerNameErrorRef);
        return;
    }
    peerCreating.value = true;
    try {
        const response = await ctx.developer.createWireGuardPeer(name);
        if (isDeveloperInactive.value) {
            return;
        }
        const created = response.data && typeof response.data === 'object'
            ? response.data as WireGuardPeer
            : null;
        if (created && typeof created.id === 'number') {
            peers.value = [...peers.value.filter((peer) => peer.id !== created.id), created]
                .sort((left, right) => left.id - right.id);
        } else {
            const listResponse = await ctx.developer.getWireGuardPeers();
            peers.value = Array.isArray(listResponse.data) ? listResponse.data : peers.value;
        }
        peerName.value = '';
        peerActionNotice.value = WIREGUARD_KEY_PREFIX + 'PEERS.CREATED';
        peerActionNoticeParams.value = {
            name: created && created.name ? created.name : name,
            ip: created && created.allowedIp ? created.allowedIp : '—'
        };
        ctx.notifications.info(peerActionNotice.value, peerActionNoticeParams.value);
        focusRef(peerNoticeRef);
        await loadStatusSilently();
    } catch (error) {
        const key = wireGuardGatedErrorKey(error);
        if (handleInactiveKey(key)) {
            return;
        }
        peerActionError.value = key;
        ctx.notifications.error(key);
        focusRef(peerAlert);
        if (key === WIREGUARD_LITE_REQUIRED_ERROR_KEY) {
            void loadStatus();
        }
    } finally {
        peerCreating.value = false;
    }
}

async function deletePeer(peer: WireGuardPeer): Promise<void> {
    if (peerBusyAction(peer.id) !== '' || isDeveloperInactive.value || !isLiteMode.value) {
        return;
    }
    const name = peerDisplayName(peer);
    peerActionError.value = '';
    peerActionNotice.value = '';
    try {
        await ctx.dialogService.confirm({
            titleKey: WIREGUARD_KEY_PREFIX + 'PEERS.DELETE_CONFIRM.TITLE',
            textKey: WIREGUARD_KEY_PREFIX + 'PEERS.DELETE_CONFIRM.TEXT',
            textParams: { name },
            okKey: WIREGUARD_KEY_PREFIX + 'PEERS.DELETE_CONFIRM.OK',
            cancelKey: WIREGUARD_KEY_PREFIX + 'PEERS.DELETE_CONFIRM.CANCEL',
            danger: true
        });
    } catch (cancelled) {
        return;
    }
    if (disposed || isDeveloperInactive.value || !isLiteMode.value) {
        return;
    }
    setPeerBusy(peer.id, 'delete');
    try {
        await ctx.developer.deleteWireGuardPeer(peer.id);
        if (isDeveloperInactive.value) {
            return;
        }
        peers.value = peers.value.filter((candidate) => candidate.id !== peer.id);
        if (qr.value && qr.value.peerId === peer.id) {
            clearQr();
        }
        peerActionNotice.value = WIREGUARD_KEY_PREFIX + 'PEERS.DELETED';
        peerActionNoticeParams.value = { name };
        ctx.notifications.info(peerActionNotice.value, peerActionNoticeParams.value);
        focusRef(peerNoticeRef);
        await loadStatusSilently();
    } catch (error) {
        const key = wireGuardGatedErrorKey(error);
        if (handleInactiveKey(key)) {
            return;
        }
        peerActionError.value = key;
        ctx.notifications.error(key);
        focusRef(peerAlert);
        if (key === WIREGUARD_LITE_REQUIRED_ERROR_KEY) {
            void loadStatus();
        }
    } finally {
        clearPeerBusy(peer.id);
    }
}

async function onLanAccessChange(peer: WireGuardPeer, event: Event): Promise<void> {
    const input = event.target as HTMLInputElement | null;
    const requested = input ? input.checked === true : false;
    if (peerBusyAction(peer.id) !== '' || isDeveloperInactive.value || !isLiteMode.value) {
        if (input) {
            input.checked = peer.allowLanAccess === true;
        }
        return;
    }
    if (requested === (peer.allowLanAccess === true)) {
        return;
    }
    peerActionError.value = '';
    peerActionNotice.value = '';
    setPeerBusy(peer.id, 'lan');
    try {
        const response = await ctx.developer.setWireGuardPeerLanAccess(peer.id, requested);
        if (isDeveloperInactive.value) {
            return;
        }
        const updated = response.data && typeof response.data === 'object'
            ? response.data
            : { ...peer, allowLanAccess: requested };
        peers.value = peers.value.map((candidate) =>
            candidate.id === peer.id ? { ...candidate, ...updated, allowLanAccess: updated.allowLanAccess === true } : candidate);
        if (input) {
            input.checked = updated.allowLanAccess === true;
        }
        const name = peerDisplayName(peer);
        peerActionNotice.value = WIREGUARD_KEY_PREFIX + 'PEERS.LAN_ACCESS_SAVED';
        peerActionNoticeParams.value = { name };
        ctx.notifications.info(peerActionNotice.value, peerActionNoticeParams.value);
    } catch (error) {
        if (input) {
            input.checked = peer.allowLanAccess === true;
        }
        const key = wireGuardGatedErrorKey(error);
        if (handleInactiveKey(key)) {
            return;
        }
        peerActionError.value = key;
        ctx.notifications.error(key);
        focusRef(peerAlert);
        if (key === WIREGUARD_LITE_REQUIRED_ERROR_KEY) {
            void loadStatus();
        }
    } finally {
        clearPeerBusy(peer.id);
    }
}

async function downloadClientConfig(peer: WireGuardPeer): Promise<void> {
    if (peerBusyAction(peer.id) !== '' || isDeveloperInactive.value || !isLiteMode.value) {
        return;
    }
    peerActionError.value = '';
    peerActionNotice.value = '';
    setPeerBusy(peer.id, 'config');
    try {
        const response = await ctx.developer.getWireGuardClientConfig(peer.id);
        if (disposed || isDeveloperInactive.value || !isLiteMode.value) {
            return;
        }
        const configuration = response.data && typeof response.data.configuration === 'string'
            ? response.data.configuration
            : '';
        if (configuration.length === 0) {
            throw DEVELOPER_ERROR_PREFIX + 'WIREGUARD_CLIENT_CONFIG_UNAVAILABLE';
        }
        // The configuration contains the peer private key: hand it straight to the
        // browser download and never keep it in component state or logs.
        const blob = new Blob([configuration], { type: 'text/plain;charset=utf-8' });
        const saved = ctx.fileDownload.triggerDownload(blob, 'text/plain', 'wireguard-' + peer.id + '.conf');
        if (!saved) {
            throw DEVELOPER_ERROR_PREFIX + 'UNKNOWN';
        }
        peerActionNotice.value = WIREGUARD_KEY_PREFIX + 'PEERS.CONFIG_DOWNLOADED';
        ctx.notifications.info(peerActionNotice.value);
        focusRef(peerNoticeRef);
    } catch (error) {
        if (disposed) {
            return;
        }
        const key = wireGuardGatedErrorKey(error);
        if (handleInactiveKey(key)) {
            return;
        }
        peerActionError.value = key;
        ctx.notifications.error(key);
        focusRef(peerAlert);
        if (key === WIREGUARD_LITE_REQUIRED_ERROR_KEY) {
            void loadStatus();
        }
    } finally {
        clearPeerBusy(peer.id);
    }
}

async function showQr(peer: WireGuardPeer): Promise<void> {
    if (peerBusyAction(peer.id) !== '' || isDeveloperInactive.value || !isLiteMode.value) {
        return;
    }
    peerActionError.value = '';
    peerActionNotice.value = '';
    clearQr();
    setPeerBusy(peer.id, 'qr');
    try {
        const blob = await ctx.developer.getWireGuardPeerQrCode(peer.id);
        if (disposed || isDeveloperInactive.value || !isLiteMode.value) {
            return;
        }
        if (!blob || typeof blob.size !== 'number' || blob.size === 0) {
            throw DEVELOPER_ERROR_PREFIX + 'WIREGUARD_CLIENT_CONFIG_UNAVAILABLE';
        }
        if (typeof window === 'undefined' || !window.URL || typeof window.URL.createObjectURL !== 'function') {
            throw DEVELOPER_ERROR_PREFIX + 'UNKNOWN';
        }
        const url = window.URL.createObjectURL(blob);
        qr.value = { peerId: peer.id, peerName: peerDisplayName(peer), url };
        focusRef(qrHeading);
    } catch (error) {
        if (disposed) {
            return;
        }
        const key = wireGuardGatedErrorKey(error);
        if (handleInactiveKey(key)) {
            return;
        }
        peerActionError.value = key;
        ctx.notifications.error(key);
        focusRef(peerAlert);
        if (key === WIREGUARD_LITE_REQUIRED_ERROR_KEY) {
            void loadStatus();
        }
    } finally {
        clearPeerBusy(peer.id);
    }
}

async function resetWireGuard(): Promise<void> {
    if (resetBusy.value || isDeveloperInactive.value) {
        return;
    }
    resetError.value = '';
    resetNotice.value = '';
    try {
        await ctx.dialogService.confirm({
            titleKey: WIREGUARD_KEY_PREFIX + 'RESET.CONFIRM.TITLE',
            textKey: WIREGUARD_KEY_PREFIX + 'RESET.CONFIRM.TEXT',
            okKey: WIREGUARD_KEY_PREFIX + 'RESET.CONFIRM.OK',
            cancelKey: WIREGUARD_KEY_PREFIX + 'RESET.CONFIRM.CANCEL',
            danger: true
        });
    } catch (cancelled) {
        return;
    }
    if (disposed || isDeveloperInactive.value) {
        return;
    }
    resetBusy.value = true;
    try {
        const response = await ctx.developer.resetWireGuard();
        if (isDeveloperInactive.value) {
            return;
        }
        clearQr();
        peers.value = [];
        peerBusy.value = {};
        peerName.value = '';
        peerNameError.value = '';
        peerActionError.value = '';
        peerActionNotice.value = '';
        preflightReport.value = null;
        preflightError.value = '';
        modeError.value = '';
        modeNotice.value = '';
        endpoint.value = { type: 'FIXED_IP', host: '' };
        endpointType.value = 'FIXED_IP';
        endpointHost.value = '';
        endpointHostError.value = '';
        endpointError.value = '';
        endpointSaved.value = false;
        applyStatus(response.data, true);
        resetNotice.value = WIREGUARD_KEY_PREFIX + 'RESET.DONE';
        ctx.notifications.info(resetNotice.value);
        focusRef(resetNoticeRef);
    } catch (error) {
        const key = wireGuardErrorKey(error);
        if (handleInactiveKey(key)) {
            return;
        }
        resetError.value = key;
        ctx.notifications.error(key);
        focusRef(resetAlert);
    } finally {
        resetBusy.value = false;
    }
}

async function refreshAll(): Promise<void> {
    if (isDeveloperInactive.value || statusLoading.value) {
        return;
    }
    const hadGatedData = gatedDataLoaded.value;
    await loadStatus();
    if (!isDeveloperInactive.value && isLiteMode.value && hadGatedData && !gatedDataLoading) {
        await Promise.allSettled([loadEndpoint(), loadPeers()]);
    }
}

async function loadInitial(): Promise<void> {
    if (isDeveloperInactive.value || initializing) {
        return;
    }
    initializing = true;
    initialized.value = true;
    try {
        const preflightPromise = fetchPreflightReport('LITE');
        await loadStatus();
        await preflightPromise;
    } finally {
        initializing = false;
    }
}

watch(developerActive, (active) => {
    if (!active) {
        setInactive();
        return;
    }
    if (gated.value || !initialized.value) {
        gated.value = false;
        void loadInitial();
    }
});

onMounted(() => {
    if (!isDeveloperInactive.value) {
        void loadInitial();
    }
});

onBeforeUnmount(() => {
    disposed = true;
    clearQr();
});
</script>

<template>
    <div class="settings-developer-wireguard settings-developer-tab">
        <div v-if="isDeveloperInactive" class="config-frame settings-wireguard-gating">
            <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.GATING.TITLE') }}</h4>
            <div
                ref="gatingAlert"
                class="settings-warning-banner settings-wireguard-gating-alert"
                role="alert"
                tabindex="-1"
            >
                <p>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.GATING.INACTIVE') }}</p>
            </div>
        </div>

        <template v-else>
            <section class="config-frame settings-wireguard-status" aria-labelledby="wireguard-status-title">
                <div class="settings-config-header">
                    <h4 id="wireguard-status-title" ref="statusHeading" tabindex="-1">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.TITLE') }}
                    </h4>
                    <button
                        type="button"
                        class="eb-button eb-button-secondary settings-wireguard-refresh"
                        :disabled="statusLoading"
                        @click="refreshAll"
                    >
                        {{ statusLoading
                            ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.REFRESHING')
                            : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.REFRESH') }}
                    </button>
                </div>
                <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.SUBTITLE') }}</p>
                <p class="settings-info-text settings-wireguard-phase-note">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.PHASE_NOTE') }}
                </p>
                <p v-if="statusLoading && !status" class="settings-info-text" role="status">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.LOADING') }}
                </p>
                <div
                    v-if="statusError"
                    ref="statusAlert"
                    class="settings-field-error settings-wireguard-alert"
                    role="alert"
                    tabindex="-1"
                >
                    <p>{{ i18n.t(statusError) }}</p>
                    <button
                        type="button"
                        class="eb-button eb-button-secondary"
                        :disabled="statusLoading"
                        @click="loadStatus"
                    >
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.ERROR.RETRY') }}
                    </button>
                </div>
                <p
                    v-if="modeNotice"
                    ref="modeNoticeRef"
                    class="settings-success-text"
                    role="status"
                    aria-live="polite"
                    tabindex="-1"
                >
                    {{ i18n.t(modeNotice, modeNoticeParams) }}
                </p>

                <template v-if="status">
                    <h5>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.RUNTIME_TITLE') }}</h5>
                    <dl class="settings-definition-grid settings-wireguard-status-grid">
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.MODE') }}</dt>
                            <dd class="settings-value">{{ modeLabelText }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.ENABLED') }}</dt>
                            <dd class="settings-value">{{ yesNo(status.enabled) }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.SERVICE') }}</dt>
                            <dd class="settings-value settings-break">{{ status.runtime?.service || '—' }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.INTERFACE') }}</dt>
                            <dd class="settings-value settings-break">{{ status.runtime?.iface || '—' }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.WG_STATE') }}</dt>
                            <dd class="settings-value settings-break">{{ status.runtime?.wg || '—' }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.PEERS') }}</dt>
                            <dd class="settings-value">{{ peerCount }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.MODULE') }}</dt>
                            <dd class="settings-value">{{ yesNo(status.runtime?.moduleAvailable) }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.TOOLS') }}</dt>
                            <dd class="settings-value">{{ yesNo(status.runtime?.toolsAvailable) }}</dd>
                        </div>
                        <div class="settings-label-value settings-wireguard-wide">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.SERVER_PUBLIC_KEY') }}</dt>
                            <dd class="settings-value settings-break">
                                <code v-if="serverPublicKey" class="settings-wireguard-key">{{ serverPublicKey }}</code>
                                <span v-else>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.NO_PUBLIC_KEY') }}</span>
                            </dd>
                        </div>
                        <div v-if="lastErrorText" class="settings-label-value settings-wireguard-wide">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.LAST_ERROR') }}</dt>
                            <dd class="settings-value settings-break settings-field-error">{{ lastErrorText }}</dd>
                        </div>
                        <div v-if="runtimeErrorText" class="settings-label-value settings-wireguard-wide">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.RUNTIME_ERROR') }}</dt>
                            <dd class="settings-value settings-break settings-field-error">{{ runtimeErrorText }}</dd>
                        </div>
                    </dl>

                    <div
                        v-if="showLeakWarning"
                        class="settings-warning-banner settings-wireguard-leak-warning"
                        role="alert"
                    >
                        <p>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.IPV6_WARNING') }}</p>
                    </div>

                    <h5>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.IPV6_TITLE') }}</h5>
                    <dl class="settings-definition-grid settings-wireguard-status-grid">
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.IPV6_FEATURE') }}</dt>
                            <dd class="settings-value">{{ yesNo(ipv6.featureEnabled) }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.IPV6_GLOBAL') }}</dt>
                            <dd class="settings-value">{{ yesNo(ipv6.globalAddressPresent) }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.IPV6_FORWARDING') }}</dt>
                            <dd class="settings-value">{{ yesNo(ipv6.forwardingEnabled) }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.IPV6_NAT') }}</dt>
                            <dd class="settings-value">{{ yesNo(ipv6.natAvailable) }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.IPV6_PREFIX') }}</dt>
                            <dd class="settings-value settings-break">{{ ipv6.prefix || '—' }}</dd>
                        </div>
                        <div class="settings-label-value">
                            <dt class="settings-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.STATUS.IPV6_DNS_PUSHED') }}</dt>
                            <dd class="settings-value">{{ yesNo(ipv6.dnsPushed) }}</dd>
                        </div>
                    </dl>
                </template>
            </section>

            <section class="config-frame settings-wireguard-mode" aria-labelledby="wireguard-mode-title">
                <h4 id="wireguard-mode-title">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.TITLE') }}</h4>
                <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.HINT') }}</p>
                <div
                    v-if="modeError"
                    ref="modeAlert"
                    class="settings-field-error settings-wireguard-alert"
                    role="alert"
                    tabindex="-1"
                >
                    {{ i18n.t(modeError) }}
                </div>
                <fieldset class="settings-wireguard-mode-fieldset">
                    <legend>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.LEGEND') }}</legend>
                    <label
                        v-for="option in MODE_OPTIONS"
                        :key="option"
                        class="settings-wireguard-mode-option"
                        :class="{ 'is-selected': selectedMode === option }"
                        :data-mode="option"
                    >
                        <input
                            v-model="selectedMode"
                            type="radio"
                            name="wireguardMode"
                            :value="option"
                            :disabled="modeBusy || !status"
                        >
                        <span class="settings-wireguard-mode-body">
                            <span class="settings-wireguard-mode-title">
                                {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.' + option + '_TITLE') }}
                            </span>
                            <span class="settings-wireguard-mode-summary">
                                {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.' + option + '_SUMMARY') }}
                            </span>
                        </span>
                    </label>
                    <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.FULL_UNAVAILABLE') }}</p>
                </fieldset>
                <p class="settings-info-text">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.CURRENT') }}: {{ modeLabelText }}
                    · {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.SELECTED') }}: {{ modeLabel(selectedMode) }}
                </p>
                <div
                    v-if="selectedMode === 'LITE'"
                    class="settings-warning-banner settings-wireguard-leak-warning"
                    role="alert"
                >
                    <p>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.IPV6_WARNING') }}</p>
                </div>
                <div class="settings-inline-actions">
                    <button
                        type="button"
                        class="eb-button eb-button-primary"
                        data-testid="wireguard-apply-mode"
                        :disabled="!canApplyMode"
                        @click="applyMode"
                    >
                        {{ modeBusy
                            ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.APPLYING')
                            : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.MODE.APPLY') }}
                    </button>
                </div>

                <section class="settings-wireguard-preflight" aria-labelledby="wireguard-preflight-title">
                    <div class="settings-config-header">
                        <h5 id="wireguard-preflight-title">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PREFLIGHT.TITLE') }}</h5>
                        <button
                            type="button"
                            class="eb-button eb-button-secondary"
                            data-testid="wireguard-run-preflight"
                            :disabled="preflightLoading || modeBusy"
                            @click="runPreflight"
                        >
                            {{ preflightLoading
                                ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PREFLIGHT.LOADING')
                                : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PREFLIGHT.RERUN') }}
                        </button>
                    </div>
                    <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PREFLIGHT.TARGET_NOTE') }}</p>
                    <p v-if="preflightError" ref="preflightAlert" class="settings-field-error" role="alert" tabindex="-1">
                        {{ i18n.t(preflightError) }}
                    </p>
                    <p v-if="preflightLoading" class="settings-info-text" role="status">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PREFLIGHT.LOADING') }}
                    </p>
                    <template v-if="preflightReport">
                        <p
                            ref="preflightSummaryRef"
                            :class="[preflightSummaryClass, 'settings-wireguard-preflight-summary']"
                            role="status"
                            aria-live="polite"
                            tabindex="-1"
                        >
                            {{ preflightSummaryText }}
                        </p>
                        <p v-if="preflightReport.blocked === true" class="settings-warning-text">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PREFLIGHT.BLOCKED_HINT') }}
                        </p>
                        <div class="settings-table-scroll settings-wireguard-table-scroll">
                            <table class="settings-table settings-table-compact settings-wireguard-preflight-table">
                                <caption>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PREFLIGHT.CAPTION') }}</caption>
                                <thead>
                                    <tr>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PREFLIGHT.COL_STATUS') }}</th>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PREFLIGHT.COL_CHECK') }}</th>
                                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PREFLIGHT.COL_VALUE') }}</th>
                                    </tr>
                                </thead>
                                <tbody>
                                    <tr v-for="check in preflightChecks" :key="check.key" :data-status="check.status">
                                        <td>
                                            <span class="settings-wireguard-check-status">{{ check.statusLabel }}</span>
                                        </td>
                                        <td>{{ check.label }}</td>
                                        <td class="settings-break">{{ check.value }}</td>
                                    </tr>
                                    <tr v-if="preflightChecks.length === 0">
                                        <td colspan="3" class="settings-empty">
                                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PREFLIGHT.NOT_RUN') }}
                                        </td>
                                    </tr>
                                </tbody>
                            </table>
                        </div>
                    </template>
                    <p v-else-if="!preflightLoading && !preflightError" class="settings-info-text">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PREFLIGHT.NOT_RUN') }}
                    </p>
                </section>
            </section>

            <section class="config-frame settings-wireguard-endpoint" aria-labelledby="wireguard-endpoint-title">
                <h4 id="wireguard-endpoint-title">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.ENDPOINT.TITLE') }}</h4>
                <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.ENDPOINT.HINT') }}</p>
                <p
                    v-if="!isLiteMode"
                    class="settings-info-text settings-wireguard-lite-hint"
                    data-testid="wireguard-endpoint-gated"
                >
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.GATED_HINT') }}
                </p>
                <template v-if="isLiteMode">
                <p v-if="endpointLoading && !endpointLoaded" class="settings-info-text" role="status">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.ENDPOINT.LOADING') }}
                </p>
                <div
                    v-if="endpointError"
                    ref="endpointAlert"
                    class="settings-field-error settings-wireguard-alert"
                    role="alert"
                    tabindex="-1"
                >
                    <p>{{ i18n.t(endpointError) }}</p>
                    <button
                        v-if="!endpointLoaded"
                        type="button"
                        class="eb-button eb-button-secondary"
                        :disabled="endpointLoading"
                        @click="loadEndpoint"
                    >
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.ENDPOINT.RETRY') }}
                    </button>
                </div>
                <p
                    v-if="endpointSaved"
                    ref="endpointNoticeRef"
                    class="settings-success-text"
                    role="status"
                    aria-live="polite"
                    tabindex="-1"
                >
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.ENDPOINT.SAVED') }}
                </p>
                <form
                    v-if="endpointLoaded"
                    class="settings-developer-form settings-wireguard-endpoint-form"
                    novalidate
                    @submit.prevent="saveEndpoint"
                >
                    <label class="settings-field" for="wireguard-endpoint-type">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.ENDPOINT.TYPE') }}</span>
                        <select
                            id="wireguard-endpoint-type"
                            v-model="endpointType"
                            name="wireguardEndpointType"
                            class="settings-select"
                            :disabled="endpointSaving"
                        >
                            <option v-for="type in ENDPOINT_TYPES" :key="type" :value="type">
                                {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.ENDPOINT.TYPE_' + type) }}
                            </option>
                        </select>
                    </label>
                    <label v-if="endpointType !== 'EBLOCKER_DYN_DNS'" class="settings-field" for="wireguard-endpoint-host">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.ENDPOINT.HOST') }}</span>
                        <input
                            id="wireguard-endpoint-host"
                            v-model="endpointHost"
                            name="wireguardEndpointHost"
                            class="settings-input"
                            type="text"
                            autocomplete="off"
                            spellcheck="false"
                            :placeholder="i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.ENDPOINT.HOST_PLACEHOLDER')"
                            :disabled="endpointSaving"
                            :aria-invalid="endpointHostError !== ''"
                            aria-describedby="wireguard-endpoint-host-error"
                        >
                    </label>
                    <p v-else class="settings-info-text settings-wireguard-dyndns-hint">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.ENDPOINT.EBLOCKER_DYN_DNS_HINT') }}
                    </p>
                    <p
                        v-if="endpointHostError"
                        id="wireguard-endpoint-host-error"
                        ref="endpointHostErrorRef"
                        class="settings-field-error"
                        role="alert"
                        tabindex="-1"
                    >
                        {{ i18n.t(endpointHostError) }}
                    </p>
                    <p class="settings-info-text settings-wireguard-port">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.ENDPOINT.PORT') }}:
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.ENDPOINT.PORT_FIXED') }}
                    </p>
                    <div class="settings-inline-actions">
                        <button
                            type="submit"
                            class="eb-button eb-button-primary"
                            data-testid="wireguard-save-endpoint"
                            :disabled="endpointSaving || isDeveloperInactive"
                        >
                            {{ endpointSaving
                                ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.ENDPOINT.SAVING')
                                : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.ENDPOINT.SAVE') }}
                        </button>
                    </div>
                </form>
                </template>
            </section>

            <section class="config-frame settings-wireguard-peers" aria-labelledby="wireguard-peers-title">
                <h4 id="wireguard-peers-title">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.TITLE') }}</h4>
                <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.HINT') }}</p>
                <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.LAN_ACCESS_HINT') }}</p>
                <p
                    v-if="!isLiteMode"
                    class="settings-info-text settings-wireguard-lite-hint"
                    data-testid="wireguard-peers-gated"
                >
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.GATED_HINT') }}
                </p>
                <template v-if="isLiteMode">

                <div
                    v-if="peersError"
                    ref="peersAlert"
                    class="settings-field-error settings-wireguard-alert"
                    role="alert"
                    tabindex="-1"
                >
                    <p>{{ i18n.t(peersError) }}</p>
                    <button
                        type="button"
                        class="eb-button eb-button-secondary"
                        :disabled="peersLoading"
                        @click="loadPeers"
                    >
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.RETRY') }}
                    </button>
                </div>
                <p v-if="peersLoading && peers.length === 0" class="settings-info-text" role="status">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.LOADING') }}
                </p>

                <form
                    class="settings-developer-form settings-wireguard-peer-form"
                    novalidate
                    @submit.prevent="createPeer"
                >
                    <h5>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.CREATE_TITLE') }}</h5>
                    <label class="settings-field" for="wireguard-peer-name">
                        <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.NAME_LABEL') }}</span>
                        <input
                            id="wireguard-peer-name"
                            v-model="peerName"
                            name="wireguardPeerName"
                            class="settings-input"
                            type="text"
                            maxlength="64"
                            autocomplete="off"
                            spellcheck="false"
                            :placeholder="i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.NAME_PLACEHOLDER')"
                            :disabled="peerCreating"
                            :aria-invalid="peerNameError !== ''"
                            aria-describedby="wireguard-peer-name-error"
                        >
                    </label>
                    <p
                        v-if="peerNameError"
                        id="wireguard-peer-name-error"
                        ref="peerNameErrorRef"
                        class="settings-field-error"
                        role="alert"
                        tabindex="-1"
                    >
                        {{ i18n.t(peerNameError) }}
                    </p>
                    <div class="settings-inline-actions">
                        <button
                            type="submit"
                            class="eb-button eb-button-primary"
                            data-testid="wireguard-create-peer"
                            :disabled="peerCreating || isDeveloperInactive"
                        >
                            {{ peerCreating
                                ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.CREATING')
                                : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.CREATE') }}
                        </button>
                    </div>
                </form>

                <div
                    v-if="peerActionError"
                    ref="peerAlert"
                    class="settings-field-error settings-wireguard-alert"
                    role="alert"
                    tabindex="-1"
                >
                    {{ i18n.t(peerActionError) }}
                </div>
                <p
                    v-if="peerActionNotice"
                    ref="peerNoticeRef"
                    class="settings-success-text"
                    role="status"
                    aria-live="polite"
                    tabindex="-1"
                >
                    {{ i18n.t(peerActionNotice, peerActionNoticeParams) }}
                </p>

                <div v-if="qr" class="settings-wireguard-qr" role="region" aria-labelledby="wireguard-qr-title">
                    <div class="settings-config-header">
                        <h5 id="wireguard-qr-title" ref="qrHeading" tabindex="-1">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.QR_TITLE', { name: qr.peerName }) }}
                        </h5>
                        <button type="button" class="eb-button eb-button-secondary" @click="clearQr">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.QR_CLOSE') }}
                        </button>
                    </div>
                    <div class="settings-warning-banner settings-wireguard-qr-warning" role="alert">
                        <p>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.QR_SECRET_WARNING') }}</p>
                    </div>
                    <img
                        :src="qr.url"
                        :alt="i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.QR_ALT', { name: qr.peerName })"
                        class="settings-wireguard-qr-image"
                    >
                </div>

                <p v-if="!peersLoading && !peersError && peers.length === 0" class="settings-info-text settings-wireguard-empty">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.EMPTY') }}
                </p>
                <div v-if="peers.length > 0" class="settings-table-scroll settings-wireguard-table-scroll">
                    <table class="settings-table settings-table-compact settings-wireguard-peers-table">
                        <caption>{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.TABLE_CAPTION', { count: peers.length }) }}</caption>
                        <thead>
                            <tr>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.COL_NAME') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.COL_IPV4') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.COL_PUBLIC_KEY') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.COL_HANDSHAKE') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.COL_RX_TX') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.COL_LAN_ACCESS') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.COL_ACTIONS') }}</th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr v-for="peer in peers" :key="peer.id" :data-peer-id="peer.id">
                                <td>{{ peer.name || ('#' + peer.id) }}</td>
                                <td><code class="settings-wireguard-ip">{{ peer.allowedIp || '—' }}</code></td>
                                <td><code class="settings-wireguard-peer-key settings-break">{{ peer.publicKey || '—' }}</code></td>
                                <td>{{ handshakeText(peer) }}</td>
                                <td>{{ rxTxText(peer) }}</td>
                                <td>
                                    <label class="settings-wireguard-lan-toggle-wrap">
                                        <input
                                            type="checkbox"
                                            class="settings-wireguard-lan-toggle"
                                            :checked="peer.allowLanAccess === true"
                                            :disabled="peerBusyAction(peer.id) !== '' || isDeveloperInactive"
                                            :aria-label="i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.LAN_ACCESS_LABEL', { name: peer.name || ('#' + peer.id) })"
                                            @change="onLanAccessChange(peer, $event)"
                                        >
                                    </label>
                                </td>
                                <td>
                                    <div class="settings-wireguard-peer-actions">
                                        <button
                                            type="button"
                                            class="eb-button eb-button-secondary"
                                            :disabled="peerBusyAction(peer.id) !== '' || isDeveloperInactive"
                                            @click="downloadClientConfig(peer)"
                                        >
                                            {{ peerBusyAction(peer.id) === 'config'
                                                ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.DOWNLOADING_CONFIG')
                                                : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.DOWNLOAD_CONFIG') }}
                                        </button>
                                        <button
                                            type="button"
                                            class="eb-button eb-button-secondary"
                                            :disabled="peerBusyAction(peer.id) !== '' || isDeveloperInactive"
                                            @click="showQr(peer)"
                                        >
                                            {{ peerBusyAction(peer.id) === 'qr'
                                                ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.QR_LOADING')
                                                : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.SHOW_QR') }}
                                        </button>
                                        <button
                                            type="button"
                                            class="eb-button eb-button-danger-outline"
                                            :disabled="peerBusyAction(peer.id) !== '' || isDeveloperInactive"
                                            @click="deletePeer(peer)"
                                        >
                                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.PEERS.DELETE') }}
                                        </button>
                                    </div>
                                </td>
                            </tr>
                        </tbody>
                    </table>
                </div>
                </template>
            </section>

            <section class="config-frame settings-wireguard-reset" aria-labelledby="wireguard-reset-title">
                <h4 id="wireguard-reset-title">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.RESET.TITLE') }}</h4>
                <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.RESET.HINT') }}</p>
                <div
                    v-if="resetError"
                    ref="resetAlert"
                    class="settings-field-error settings-wireguard-alert"
                    role="alert"
                    tabindex="-1"
                >
                    {{ i18n.t(resetError) }}
                </div>
                <p
                    v-if="resetNotice"
                    ref="resetNoticeRef"
                    class="settings-success-text"
                    role="status"
                    aria-live="polite"
                    tabindex="-1"
                >
                    {{ i18n.t(resetNotice) }}
                </p>
                <div class="settings-inline-actions">
                    <button
                        type="button"
                        class="eb-button eb-button-danger-outline"
                        data-testid="wireguard-reset"
                        :disabled="resetBusy || isDeveloperInactive"
                        @click="resetWireGuard"
                    >
                        {{ resetBusy
                            ? i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.RESET.BUSY')
                            : i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.RESET.ACTION') }}
                    </button>
                </div>
            </section>
        </template>
    </div>
</template>

<style scoped>
.settings-developer-tab {
    display: flex;
    flex-direction: column;
    gap: 16px;
    min-width: 0;
}

.settings-wireguard-status h4:focus,
.settings-wireguard-status h4:focus-visible,
.settings-wireguard-qr h5:focus,
.settings-wireguard-qr h5:focus-visible,
.settings-wireguard-preflight-summary:focus,
.settings-wireguard-preflight-summary:focus-visible {
    outline: 2px solid var(--settings-orange);
    outline-offset: 2px;
}

.settings-wireguard-status h5,
.settings-wireguard-peer-form h5 {
    margin: 14px 0 8px;
}

.settings-wireguard-status-grid {
    margin: 0;
}

.settings-wireguard-status-grid dt,
.settings-wireguard-status-grid dd {
    margin: 0;
}

.settings-wireguard-wide {
    grid-column: 1 / -1;
}

.settings-wireguard-key,
.settings-wireguard-peer-key,
.settings-wireguard-ip {
    font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
    font-size: 0.82rem;
    overflow-wrap: anywhere;
}

.settings-wireguard-alert {
    display: flex;
    flex-direction: column;
    align-items: flex-start;
    gap: 8px;
    margin: 8px 0;
}

.settings-wireguard-alert p {
    margin: 0;
}

.settings-wireguard-mode-fieldset {
    display: flex;
    flex-direction: column;
    gap: 10px;
    margin: 12px 0 0;
    padding: 0;
    border: 0;
    min-width: 0;
}

.settings-wireguard-mode-fieldset legend {
    margin-bottom: 6px;
    padding: 0;
    font-weight: 600;
}

.settings-wireguard-mode-option {
    display: flex;
    align-items: flex-start;
    gap: 12px;
    padding: 12px 14px;
    border: 1px solid var(--settings-border, rgba(31, 35, 40, 0.16));
    border-radius: 4px;
    background: var(--eb-bg-subtle, #f8f9fb);
    cursor: pointer;
}

.settings-wireguard-mode-option.is-selected {
    border-color: var(--settings-orange);
    box-shadow: 0 0 0 1px var(--settings-orange);
}

.settings-wireguard-mode-option input[type="radio"] {
    flex: 0 0 auto;
    width: 18px;
    height: 18px;
    margin-top: 2px;
    accent-color: var(--settings-orange);
}

.settings-wireguard-mode-body {
    display: flex;
    flex-direction: column;
    gap: 4px;
    min-width: 0;
}

.settings-wireguard-mode-title {
    font-weight: 600;
}

.settings-wireguard-mode-summary {
    color: var(--eb-text-secondary, #57606a);
    font-size: 0.88rem;
    overflow-wrap: anywhere;
}

.settings-wireguard-leak-warning {
    margin-top: 10px;
}

.settings-wireguard-leak-warning p {
    margin: 0;
}

.settings-wireguard-preflight {
    margin-top: 18px;
    padding-top: 12px;
    border-top: 1px solid var(--settings-border);
    min-width: 0;
}

.settings-wireguard-preflight h5 {
    margin: 0;
}

.settings-wireguard-preflight-summary {
    margin: 8px 0;
    font-weight: 600;
}

.settings-wireguard-table-scroll {
    max-width: 100%;
    min-width: 0;
    overflow-x: auto;
}

.settings-wireguard-preflight-table,
.settings-wireguard-peers-table {
    width: 100%;
}

.settings-wireguard-preflight-table caption,
.settings-wireguard-peers-table caption {
    padding: 8px 10px;
    color: var(--eb-text-primary, #1f2328);
    font-weight: 600;
    text-align: left;
}

.settings-wireguard-preflight-table th,
.settings-wireguard-preflight-table td,
.settings-wireguard-peers-table th,
.settings-wireguard-peers-table td {
    padding: 7px 8px;
    vertical-align: top;
    overflow-wrap: anywhere;
    word-break: break-word;
}

.settings-wireguard-peers-table th {
    overflow-wrap: normal;
    word-break: normal;
}

.settings-wireguard-check-status {
    font-weight: 600;
}

.settings-wireguard-endpoint-form,
.settings-wireguard-peer-form {
    display: flex;
    flex-direction: column;
    gap: 8px;
    margin-top: 8px;
    min-width: 0;
}

.settings-wireguard-endpoint-form .settings-field,
.settings-wireguard-peer-form .settings-field {
    margin-bottom: 0;
}

.settings-wireguard-peer-form {
    padding: 12px;
    border: 1px solid var(--settings-border);
    border-radius: 4px;
    background: var(--eb-bg-subtle, #f8f9fb);
}

.settings-wireguard-port,
.settings-wireguard-dyndns-hint {
    margin: 0;
}

.settings-wireguard-qr {
    display: flex;
    flex-direction: column;
    gap: 8px;
    margin: 14px 0;
    padding: 12px;
    border: 1px solid var(--settings-border);
    border-radius: 4px;
    min-width: 0;
}

.settings-wireguard-qr h5 {
    margin: 0;
}

.settings-wireguard-qr-warning p {
    margin: 0;
}

.settings-wireguard-qr-image {
    display: block;
    width: 100%;
    max-width: 260px;
    height: auto;
    image-rendering: pixelated;
}

.settings-wireguard-peer-actions {
    display: flex;
    flex-wrap: wrap;
    gap: 6px;
}

.settings-wireguard-peer-actions .eb-button {
    white-space: normal;
}

.settings-wireguard-lan-toggle-wrap {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    min-width: 44px;
    min-height: 44px;
    cursor: pointer;
}

.settings-wireguard-lan-toggle {
    width: 18px;
    height: 18px;
    accent-color: var(--settings-orange);
}

.settings-wireguard-empty {
    margin: 12px 0;
}

.settings-wireguard-gating-alert p {
    margin: 0;
}

@media (max-width: 599px) {
    .settings-wireguard-status-grid {
        grid-template-columns: 1fr;
    }

    .settings-wireguard-refresh,
    .settings-wireguard-mode .eb-button,
    .settings-wireguard-reset .eb-button,
    .settings-wireguard-preflight .eb-button,
    .settings-wireguard-endpoint-form .eb-button,
    .settings-wireguard-peer-form .eb-button,
    .settings-wireguard-qr .eb-button {
        min-height: 44px;
    }

    .settings-wireguard-peer-actions .eb-button {
        flex: 1 1 auto;
        min-height: 44px;
    }

    .settings-wireguard-mode-option input[type="radio"],
    .settings-wireguard-lan-toggle {
        width: 20px;
        height: 20px;
    }

    .settings-wireguard-preflight-table {
        min-width: 460px;
    }

    .settings-wireguard-peers-table {
        min-width: 960px;
    }

    .settings-wireguard-preflight-table th,
    .settings-wireguard-preflight-table td,
    .settings-wireguard-peers-table th,
    .settings-wireguard-peers-table td {
        padding: 6px 8px;
        font-size: 0.78rem;
    }

    .settings-wireguard-qr-image {
        max-width: 100%;
    }
}

@media (pointer: coarse) {
    .settings-wireguard-refresh,
    .settings-wireguard-mode .eb-button,
    .settings-wireguard-reset .eb-button,
    .settings-wireguard-preflight .eb-button,
    .settings-wireguard-endpoint-form .eb-button,
    .settings-wireguard-peer-form .eb-button,
    .settings-wireguard-qr .eb-button,
    .settings-wireguard-peer-actions .eb-button {
        min-height: 44px;
    }

    .settings-wireguard-lan-toggle {
        width: 20px;
        height: 20px;
    }
}
</style>
