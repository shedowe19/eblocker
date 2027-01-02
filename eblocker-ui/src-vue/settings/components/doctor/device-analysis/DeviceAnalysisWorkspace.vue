<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { settingsContextKey } from '../../../context';
import { ApiError } from '../../../../shared/api/http';
import {
    createAnalysisContextStore,
    isSafeReturnTo
} from '../../../services/analysisContext';
import {
    DiagnosticToolsService,
    diagnosticActionError,
    diagnosticErrorKey,
    diagnosticRemainingSeconds,
    diagnosticRunStateKeyForTool,
    formatDiagnosticCountdown,
    formatDiagnosticDateTime,
    formatDiagnosticTime,
    isDiagnosticActiveState,
    isDiagnosticInactiveError,
    type DeviceAnalysisComparisonResponse,
    type DeviceAnalysisEvent,
    type DeviceAnalysisException,
    type DeviceAnalysisTimelineResponse,
    type DiagnosticRunMarker,
    type DiagnosticToolDescriptor,
    type DiagnosticUserActionError
} from '../../../services/diagnosticTools';
import { doctorDeviceLabel, doctorLocationQuery, originLabelForReturnTo, type DoctorDevice } from '../doctorContext';
import DeviceAnalysisMarkers from './DeviceAnalysisMarkers.vue';
import DeviceAnalysisTimeline from './DeviceAnalysisTimeline.vue';
import DeviceAnalysisSummaryPanel from './DeviceAnalysisSummaryPanel.vue';
import DeviceAnalysisComparisonPanel from './DeviceAnalysisComparisonPanel.vue';
import DeviceAnalysisExceptionDialog from './DeviceAnalysisExceptionDialog.vue';
import DeviceAnalysisDeleteDialog from './DeviceAnalysisDeleteDialog.vue';

const props = defineProps<{
    runId: string;
    devices?: DoctorDevice[];
    deviceId?: string;
    returnTo?: string | null;
    descriptor?: DiagnosticToolDescriptor | null;
}>();

const emit = defineEmits<{
    (e: 'inactive'): void;
    (e: 'deleted', runId: string): void;
    (e: 'back'): void;
    (e: 'changed'): void;
}>();

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const locale = computed(() => (i18n.locale.value === 'de' ? 'de' : 'en'));

const service = computed<DiagnosticToolsService>(() => {
    const injected = (ctx as unknown as { diagnosticTools?: DiagnosticToolsService }).diagnosticTools;
    return injected || new DiagnosticToolsService(ctx.api, ctx.logger);
});

const contextStore = createAnalysisContextStore({ scope: 'device-analysis' });

const timeline = ref<DeviceAnalysisTimelineResponse | null>(null);
const comparison = ref<DeviceAnalysisComparisonResponse | null>(null);
const markers = ref<DiagnosticRunMarker[]>([]);
const referenceMarkerId = ref<string | null>(null);
const exception = ref<DeviceAnalysisException | null>(null);
const exceptionDeviceName = ref('');
const focusMarkerId = ref<string | null>(null);
const focusMode = ref<'window' | 'full'>('window');
const focusBeforeSec = ref(30);
const focusAfterSec = ref(90);
const comparisonSplit = ref<'auto' | 'exception' | 'marker'>('auto');
const comparisonBeforeSeconds = ref(60);
const comparisonLoading = ref(false);
const comparisonErrorKey = ref<string | null>(null);

const loading = ref(false);
const loaded = ref(false);
const timelineErrorKey = ref<string | null>(null);
const markerBusy = ref(false);
const markerErrorKey = ref<string | null>(null);
const exceptionDialogOpen = ref(false);
const exceptionTarget = ref('');
const exceptionEventSeq = ref<number | null>(null);
const exceptionBusy = ref(false);
const exceptionErrorKey = ref<string | null>(null);
const runActionBusy = ref<'end' | 'cancel' | null>(null);
const runActionErrorKey = ref<string | null>(null);
const notice = ref('');
const liveAnnouncement = ref('');
const downloadBusy = ref(false);
const downloadErrorKey = ref<string | null>(null);
const downloadTruncated = ref(false);
const deleteDialogOpen = ref(false);
const deleteBusy = ref(false);
const deleteErrorKey = ref<string | null>(null);

const nowMs = ref(Date.now());
let clockTimer: ReturnType<typeof setInterval> | undefined;
let pollTimer: ReturnType<typeof setInterval> | undefined;
let disposed = false;
let timelineInFlight = false;
let comparisonInFlight = false;
let timelineSeq = 0;
let comparisonSeq = 0;
let mutationEpoch = 0;
let pendingTimelineRefresh: { silent: boolean; refreshComparison: boolean } | null = null;
let pendingComparisonRefresh: { silent: boolean } | null = null;
let endedRefreshPending = false;
let expiryRefreshPending = false;
let lastRunState = '';
let lastMarkerKey = '';

const runState = computed(() => String(timeline.value?.state || timeline.value?.summary?.state || '').toUpperCase());
const isActive = computed(() => isDiagnosticActiveState(runState.value));
const isTerminal = computed(() => runState.value.length > 0 && !isActive.value);
const isPreparing = computed(() => runState.value === 'PENDING');
const summary = computed(() => timeline.value?.summary || null);
const endedBeforeRunning = computed(() => isTerminal.value
    && runState.value === 'COMPLETED'
    && !timeline.value?.startedAt
    && (summary.value?.eventCount ?? 0) === 0);
const timelineEntries = computed(() => Array.isArray(timeline.value?.timeline) ? timeline.value!.timeline! : []);
const sources = computed(() => {
    const list = timeline.value?.summary?.sources;
    return Array.isArray(list) ? list : [];
});
const deviceIdResolved = computed(() => timeline.value?.deviceId || timeline.value?.summary?.deviceId || props.deviceId || contextStore.context.deviceId || '');
const deviceLabel = computed(() => {
    if (exceptionDeviceName.value) {
        return exceptionDeviceName.value;
    }
    if (exception.value?.deviceId) {
        return doctorDeviceLabel(props.devices || [], exception.value.deviceId, i18n);
    }
    return doctorDeviceLabel(props.devices || [], deviceIdResolved.value, i18n);
});
const deviceNameOnly = computed(() => {
    if (exceptionDeviceName.value) {
        return exceptionDeviceName.value;
    }
    const id = exception.value?.deviceId || deviceIdResolved.value;
    const device = (props.devices || []).find((entry) => entry.id === id);
    if (device && device.name) {
        return device.name;
    }
    if (id) {
        return id;
    }
    return doctorDeviceLabel(props.devices || [], id, i18n);
});
const exceptionActive = computed(() => !!exception.value && exception.value.status === 'ACTIVE');
const exceptionRemaining = computed(() => {
    const value = exception.value;
    if (!value || value.status !== 'ACTIVE' || !value.endsAt) {
        return 0;
    }
    const end = Date.parse(value.endsAt);
    if (Number.isNaN(end)) {
        return 0;
    }
    return Math.max(0, Math.ceil((end - nowMs.value) / 1000));
});
const exceptionRemainingText = computed(() => formatDiagnosticCountdown(exceptionRemaining.value));
const exceptionEndTime = computed(() => formatDiagnosticTime(exception.value?.endsAt, locale.value));
const exceptionStatusText = computed(() => {
    const value = exception.value;
    if (!value) {
        return '';
    }
    if (value.status === 'EXPIRED') {
        return i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.BANNER_EXPIRED', {
            target: value.target,
            device: deviceNameOnly.value
        });
    }
    if (value.status === 'ENDED') {
        const reasonKey = value.endReason
            ? 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.END_REASON_' + String(value.endReason).toUpperCase()
            : '';
        const reason = reasonKey && i18n.has(reasonKey) ? i18n.t(reasonKey) : '';
        return i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.BANNER_ENDED', {
            target: value.target,
            device: deviceNameOnly.value,
            reason
        });
    }
    return '';
});

const remaining = computed(() => diagnosticRemainingSeconds(timeline.value?.endsAt, nowMs.value));
const countdownText = computed(() => formatDiagnosticCountdown(remaining.value));
const endsAtTime = computed(() => formatDiagnosticTime(timeline.value?.endsAt, locale.value));
const startedAtText = computed(() => formatDiagnosticDateTime(timeline.value?.startedAt, locale.value));
const finishedAtText = computed(() => formatDiagnosticDateTime(timeline.value?.finishedAt, locale.value));
const expiresAtText = computed(() => formatDiagnosticDateTime(summary.value?.expiresAt, locale.value));
const stateLabel = computed(() => i18n.t(diagnosticRunStateKeyForTool('DEVICE_ANALYSIS', runState.value)));
const originLabel = computed(() => {
    if (props.returnTo && isSafeReturnTo(props.returnTo)) {
        return originLabelForReturnTo(props.returnTo, i18n);
    }
    return '';
});
const backLabel = computed(() => (originLabel.value
    ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.BACK_TO_ORIGIN', { origin: originLabel.value })
    : i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.BACK_TO_RUNS')));

const exceptionDialogTitleDefaults = computed(() => ({
    defaultDurationSeconds: props.descriptor?.exceptionDefaultDurationSeconds
        ?? summary.value?.exception?.requestedDurationSeconds
        ?? null,
    maxDurationSeconds: props.descriptor?.exceptionMaxDurationSeconds
        ?? (props.descriptor?.exceptionSupported === false ? null : 1800)
}));

const terminalBanner = computed(() => {
    if (!isTerminal.value) {
        return null;
    }
    if (runState.value === 'CANCELLED') {
        return {
            key: 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.BANNER_CANCELLED',
            tone: 'warning'
        };
    }
    if (runState.value === 'EXPIRED') {
        return {
            key: 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.BANNER_EXPIRED',
            tone: 'warning'
        };
    }
    if (runState.value === 'INTERRUPTED') {
        return {
            key: 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.BANNER_INTERRUPTED',
            tone: 'error'
        };
    }
    if (runState.value === 'FAILED') {
        return {
            key: 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.BANNER_FAILED',
            tone: 'error'
        };
    }
    if (endedBeforeRunning.value) {
        return {
            key: 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.BANNER_ENDED_BEFORE_RUNNING',
            tone: 'info'
        };
    }
    return null;
});

function markerStateKey(): string {
    const ids = markers.value.map((marker) => marker.id + ':' + String(marker.label || '')).join(',');
    const ex = exception.value ? exception.value.id + ':' + String(exception.value.status || '') : '';
    return ids + '|' + String(referenceMarkerId.value || '') + '|' + ex;
}

function announce(key: string, params?: Record<string, unknown>): void {
    notice.value = i18n.t(key, params);
    liveAnnouncement.value = notice.value;
}

function applyMarkers(list: DiagnosticRunMarker[] | null | undefined, refId?: string | null): void {
    markers.value = Array.isArray(list) ? list.slice() : [];
    if (refId !== undefined) {
        referenceMarkerId.value = refId;
    } else if (!referenceMarkerId.value || !markers.value.some((marker) => marker.id === referenceMarkerId.value)) {
        const flagged = markers.value.find((marker) => marker.reference === true);
        referenceMarkerId.value = flagged ? flagged.id : (markers.value[0]?.id || null);
    }
    if (focusMarkerId.value && !markers.value.some((marker) => marker.id === focusMarkerId.value)) {
        focusMarkerId.value = referenceMarkerId.value;
    }
}

function syncContextMarker(): void {
    const marker = markers.value.find((entry) => entry.id === referenceMarkerId.value)
        || markers.value.find((entry) => entry.reference === true)
        || markers.value[0]
        || null;
    const current = contextStore.context.marker;
    if (!marker) {
        if (current) {
            contextStore.update({ marker: null });
        }
        return;
    }
    if (!marker.at) {
        return;
    }
    const label = typeof marker.label === 'string' ? marker.label : '';
    if (current && current.at === marker.at && (current.label || '') === label) {
        return;
    }
    contextStore.update({ marker: { at: marker.at, label } });
}

function applyTimeline(data: DeviceAnalysisTimelineResponse): void {
    const previousState = lastRunState;
    timeline.value = data;
    const list = Array.isArray(data.markers) ? data.markers : (Array.isArray(data.summary?.markers) ? data.summary!.markers! : []);
    applyMarkers(list, data.referenceMarkerId !== undefined ? data.referenceMarkerId : null);
    if (referenceMarkerId.value === null) {
        const fallback = markers.value.find((marker) => marker.reference === true) || markers.value[0];
        referenceMarkerId.value = fallback ? fallback.id : null;
    }
    if (!focusMarkerId.value) {
        focusMarkerId.value = referenceMarkerId.value;
    }
    exception.value = data.exception || data.summary?.exception || null;
    lastRunState = String(data.state || data.summary?.state || '').toUpperCase();
    syncContextMarker();
    if (!previousState && isActive.value) {
        announce(isPreparing.value
            ? 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.LIVE_PREPARING'
            : 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.LIVE_RUNNING');
    } else if (previousState === 'PENDING' && runState.value === 'RUNNING') {
        announce('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.LIVE_STARTED');
    } else if (previousState && isDiagnosticActiveState(previousState) && isTerminal.value) {
        announce('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.LIVE_ENDED', { state: stateLabel.value });
        emit('changed');
        endedRefreshPending = false;
    }
    ensureTimers();
}

/*
 * Any successful mutation advances the epoch so responses from requests that
 * started before the mutation are discarded instead of overwriting fresh
 * markers, focus, exception or run state. Requests issued while another
 * request is in flight are coalesced and replayed once it settles.
 */
function markStateMutated(): void {
    mutationEpoch += 1;
}

function queueTimelineRefresh(options: { silent?: boolean; refreshComparison?: boolean }): void {
    const next = {
        silent: options.silent === true,
        refreshComparison: options.refreshComparison === true
    };
    if (pendingTimelineRefresh) {
        pendingTimelineRefresh.silent = pendingTimelineRefresh.silent && next.silent;
        pendingTimelineRefresh.refreshComparison = pendingTimelineRefresh.refreshComparison || next.refreshComparison;
    } else {
        pendingTimelineRefresh = next;
    }
}

function queueComparisonRefresh(silent: boolean): void {
    if (pendingComparisonRefresh) {
        pendingComparisonRefresh.silent = pendingComparisonRefresh.silent && silent;
    } else {
        pendingComparisonRefresh = { silent };
    }
}

async function loadComparison(silent: boolean = false): Promise<void> {
    if (disposed) {
        return;
    }
    if (comparisonInFlight) {
        queueComparisonRefresh(silent);
        return;
    }
    comparisonInFlight = true;
    const seq = ++comparisonSeq;
    const epochAtStart = mutationEpoch;
    if (!silent) {
        comparisonLoading.value = true;
    }
    comparisonErrorKey.value = null;
    try {
        const response = await service.value.getDeviceAnalysisComparison(props.runId, {
            split: comparisonSplit.value,
            beforeSeconds: comparisonBeforeSeconds.value
        });
        if (disposed || seq !== comparisonSeq) {
            return;
        }
        if (epochAtStart !== mutationEpoch) {
            // Stale response started before a mutation: discard it.
            comparisonLoading.value = false;
            return;
        }
        comparison.value = response.data || null;
        comparisonLoading.value = false;
    } catch (error) {
        if (disposed || seq !== comparisonSeq) {
            return;
        }
        if (epochAtStart !== mutationEpoch) {
            comparisonLoading.value = false;
            return;
        }
        if (isDiagnosticInactiveError(error)) {
            handleInactive();
        }
        comparisonErrorKey.value = diagnosticErrorKey(error);
        comparisonLoading.value = false;
    } finally {
        if (seq === comparisonSeq) {
            comparisonInFlight = false;
            if (!disposed && pendingComparisonRefresh) {
                const next = pendingComparisonRefresh;
                pendingComparisonRefresh = null;
                void loadComparison(next.silent);
            }
        }
    }
}

async function loadTimeline(options: { silent?: boolean; refreshComparison?: boolean } = {}): Promise<void> {
    if (disposed) {
        return;
    }
    if (timelineInFlight) {
        queueTimelineRefresh(options);
        return;
    }
    timelineInFlight = true;
    const seq = ++timelineSeq;
    const epochAtStart = mutationEpoch;
    if (!options.silent && !timeline.value) {
        loading.value = true;
    }
    const previousMarkerKey = markerStateKey();
    try {
        const response = await service.value.getDeviceAnalysisTimeline(props.runId);
        if (disposed || seq !== timelineSeq) {
            return;
        }
        if (epochAtStart !== mutationEpoch) {
            // Stale response started before a mutation: discard it.
            loading.value = false;
            return;
        }
        timelineErrorKey.value = null;
        loading.value = false;
        loaded.value = true;
        applyTimeline(response.data || {});
        const nextMarkerKey = markerStateKey();
        if (options.refreshComparison === true || previousMarkerKey !== nextMarkerKey || comparison.value === null) {
            if (nextMarkerKey !== previousMarkerKey) {
                syncContextMarker();
            }
            void loadComparison(true);
        }
    } catch (error) {
        if (disposed || seq !== timelineSeq) {
            return;
        }
        if (epochAtStart !== mutationEpoch) {
            loading.value = false;
            return;
        }
        if (isDiagnosticAborted(error)) {
            return;
        }
        loading.value = false;
        loaded.value = true;
        if (isDiagnosticInactiveError(error)) {
            handleInactive();
            return;
        }
        timelineErrorKey.value = diagnosticErrorKey(error);
    } finally {
        if (seq === timelineSeq) {
            timelineInFlight = false;
            if (!disposed && pendingTimelineRefresh) {
                const next = pendingTimelineRefresh;
                pendingTimelineRefresh = null;
                void loadTimeline(next);
            }
        }
    }
}

function isDiagnosticAborted(error: unknown): boolean {
    if (error instanceof ApiError) {
        return error.status === 0 && error.statusText === 'aborted';
    }
    return !!error && typeof error === 'object' && (error as { name?: string }).name === 'AbortError';
}

function handleInactive(): void {
    emit('inactive');
}

async function refreshAll(silent: boolean = false): Promise<void> {
    await loadTimeline({ silent, refreshComparison: true });
}

function applyExceptionResponse(response: { exception?: DeviceAnalysisException | null; deviceName?: string | null } | null | undefined): void {
    if (response && Object.prototype.hasOwnProperty.call(response, 'exception')) {
        exception.value = response.exception || null;
    }
    if (response && typeof response.deviceName === 'string' && response.deviceName.length > 0) {
        exceptionDeviceName.value = response.deviceName;
    }
}

async function addMarker(payload: { at?: string; label?: string }): Promise<void> {
    if (markerBusy.value) {
        return;
    }
    markerBusy.value = true;
    markerErrorKey.value = null;
    const previousIds = new Set(markers.value.map((marker) => marker.id));
    try {
        const response = await service.value.addMarker(props.runId, payload);
        markStateMutated();
        const data = response.data || {};
        const nextMarkers = Array.isArray(data.markers) ? data.markers : [];
        const fresh = nextMarkers.find((marker) => !previousIds.has(marker.id)) || nextMarkers[nextMarkers.length - 1] || null;
        applyMarkers(nextMarkers, data.run?.referenceMarkerId !== undefined ? data.run.referenceMarkerId : undefined);
        if (fresh) {
            focusMarkerId.value = fresh.id;
        } else if (referenceMarkerId.value) {
            focusMarkerId.value = referenceMarkerId.value;
        }
        focusMode.value = 'window';
        announce('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.MARKER.ADDED');
        await refreshAll(true);
    } catch (error) {
        if (isDiagnosticInactiveError(error)) {
            handleInactive();
        }
        markerErrorKey.value = diagnosticErrorKey(error);
    } finally {
        markerBusy.value = false;
    }
}

async function renameMarker(markerId: string, label: string): Promise<void> {
    if (markerBusy.value) {
        return;
    }
    markerBusy.value = true;
    markerErrorKey.value = null;
    try {
        const response = await service.value.renameMarker(props.runId, markerId, label.length > 0 ? label : null);
        markStateMutated();
        const data = response.data || {};
        applyMarkers(Array.isArray(data.markers) ? data.markers : markers.value,
            data.run?.referenceMarkerId !== undefined ? data.run.referenceMarkerId : undefined);
        syncContextMarker();
        announce('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.MARKER.RENAMED');
        await refreshAll(true);
    } catch (error) {
        if (isDiagnosticInactiveError(error)) {
            handleInactive();
        }
        markerErrorKey.value = diagnosticErrorKey(error);
    } finally {
        markerBusy.value = false;
    }
}

async function removeMarker(markerId: string): Promise<void> {
    if (markerBusy.value) {
        return;
    }
    markerBusy.value = true;
    markerErrorKey.value = null;
    try {
        const response = await service.value.removeMarker(props.runId, markerId);
        markStateMutated();
        const data = response.data || {};
        applyMarkers(Array.isArray(data.markers) ? data.markers : markers.value.filter((marker) => marker.id !== markerId),
            data.run?.referenceMarkerId !== undefined ? data.run.referenceMarkerId : undefined);
        if (focusMarkerId.value === markerId) {
            focusMarkerId.value = referenceMarkerId.value;
        }
        announce('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.MARKER.REMOVED');
        await refreshAll(true);
    } catch (error) {
        if (isDiagnosticInactiveError(error)) {
            handleInactive();
        }
        markerErrorKey.value = diagnosticErrorKey(error);
    } finally {
        markerBusy.value = false;
    }
}

async function setReferenceMarker(markerId: string): Promise<void> {
    if (markerBusy.value) {
        return;
    }
    markerBusy.value = true;
    markerErrorKey.value = null;
    try {
        const response = await service.value.setReferenceMarker(props.runId, markerId);
        markStateMutated();
        const data = response.data || {};
        applyMarkers(Array.isArray(data.markers) ? data.markers : markers.value,
            data.run?.referenceMarkerId !== undefined ? data.run.referenceMarkerId : markerId);
        referenceMarkerId.value = markerId;
        focusMarkerId.value = markerId;
        focusMode.value = 'window';
        syncContextMarker();
        announce('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.MARKER.REFERENCE_CHANGED');
        await refreshAll(true);
    } catch (error) {
        if (isDiagnosticInactiveError(error)) {
            handleInactive();
        }
        markerErrorKey.value = diagnosticErrorKey(error);
    } finally {
        markerBusy.value = false;
    }
}

function focusMarker(markerId: string): void {
    focusMarkerId.value = markerId;
    focusMode.value = 'window';
}

function openExceptionDialog(event: DeviceAnalysisEvent): void {
    if (!event.domain || typeof event.seq !== 'number') {
        return;
    }
    exceptionTarget.value = event.domain;
    exceptionEventSeq.value = event.seq;
    exceptionErrorKey.value = null;
    exceptionDialogOpen.value = true;
}

function closeExceptionDialog(): void {
    if (exceptionBusy.value) {
        return;
    }
    exceptionDialogOpen.value = false;
    exceptionErrorKey.value = null;
}

async function confirmException(durationSeconds: number): Promise<void> {
    if (exceptionBusy.value || !exceptionTarget.value || exceptionEventSeq.value === null) {
        return;
    }
    exceptionBusy.value = true;
    exceptionErrorKey.value = null;
    try {
        const response = await service.value.createException(props.runId, {
            target: exceptionTarget.value,
            eventSeq: exceptionEventSeq.value,
            durationSeconds
        });
        markStateMutated();
        applyExceptionResponse(response.data);
        exceptionDialogOpen.value = false;
        announce('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.CREATED', {
            target: exceptionTarget.value,
            device: deviceNameOnly.value
        });
        emit('changed');
        await refreshAll(true);
    } catch (error) {
        if (isDiagnosticInactiveError(error)) {
            handleInactive();
        }
        const mapped = diagnosticActionError(error);
        exceptionErrorKey.value = mapped.key;
    } finally {
        exceptionBusy.value = false;
    }
}

async function endException(): Promise<void> {
    if (exceptionBusy.value || !exception.value || !exceptionActive.value) {
        return;
    }
    exceptionBusy.value = true;
    exceptionErrorKey.value = null;
    try {
        const response = await service.value.endException(props.runId, exception.value.id);
        markStateMutated();
        applyExceptionResponse(response.data);
        announce('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.ENDED', {
            target: exception.value?.target || exceptionTarget.value
        });
        emit('changed');
        await refreshAll(true);
    } catch (error) {
        if (isDiagnosticInactiveError(error)) {
            handleInactive();
        }
        exceptionErrorKey.value = diagnosticErrorKey(error);
        if (error instanceof ApiError && error.status === 404) {
            await refreshAll(true);
        }
    } finally {
        exceptionBusy.value = false;
    }
}

async function endRun(): Promise<void> {
    if (runActionBusy.value) {
        return;
    }
    runActionBusy.value = 'end';
    runActionErrorKey.value = null;
    try {
        await service.value.endRun(props.runId);
        markStateMutated();
        announce('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.ENDED_NOTICE');
        emit('changed');
        await refreshAll(true);
    } catch (error) {
        if (isDiagnosticInactiveError(error)) {
            handleInactive();
        }
        runActionErrorKey.value = diagnosticErrorKey(error);
    } finally {
        runActionBusy.value = null;
    }
}

async function cancelRun(): Promise<void> {
    if (runActionBusy.value) {
        return;
    }
    runActionBusy.value = 'cancel';
    runActionErrorKey.value = null;
    try {
        await service.value.cancelRun(props.runId);
        markStateMutated();
        announce('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.CANCELLED_NOTICE');
        emit('changed');
        await refreshAll(true);
    } catch (error) {
        if (isDiagnosticInactiveError(error)) {
            handleInactive();
        }
        runActionErrorKey.value = diagnosticErrorKey(error);
    } finally {
        runActionBusy.value = null;
    }
}

function triggerDownload(blob: Blob, contentType: string, filename: string): boolean {
    const fileDownload = (ctx as unknown as {
        fileDownload?: { triggerDownload?: (blob: Blob, contentType: string, filename: string) => boolean };
    }).fileDownload;
    if (fileDownload && typeof fileDownload.triggerDownload === 'function') {
        return fileDownload.triggerDownload(blob, contentType, filename);
    }
    if (typeof window === 'undefined' || !window.URL || typeof window.URL.createObjectURL !== 'function'
        || !window.document || typeof window.document.createElement !== 'function') {
        return false;
    }
    const typed = blob.type ? blob : new Blob([blob], { type: contentType || 'application/json' });
    const url = window.URL.createObjectURL(typed);
    const anchor = window.document.createElement('a');
    anchor.href = url;
    anchor.download = filename;
    anchor.style.display = 'none';
    window.document.body.appendChild(anchor);
    try {
        anchor.click();
    } finally {
        window.document.body.removeChild(anchor);
        window.setTimeout(() => {
            if (typeof window.URL.revokeObjectURL === 'function') {
                window.URL.revokeObjectURL(url);
            }
        }, 1000);
    }
    return true;
}

async function downloadJson(): Promise<void> {
    if (downloadBusy.value) {
        return;
    }
    downloadBusy.value = true;
    downloadErrorKey.value = null;
    downloadTruncated.value = false;
    try {
        const result = await service.value.downloadDeviceAnalysis(props.runId);
        if (!triggerDownload(result.blob, result.contentType, result.filename)) {
            downloadErrorKey.value = 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.DOWNLOAD.UNAVAILABLE';
            return;
        }
        downloadTruncated.value = result.truncated;
        announce(result.truncated
            ? 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.DOWNLOAD.STARTED_TRUNCATED'
            : 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.DOWNLOAD.STARTED', { filename: result.filename });
    } catch (error) {
        if (isDiagnosticInactiveError(error)) {
            handleInactive();
        }
        if (error instanceof Error && error.message === 'device-analysis-download-too-large') {
            downloadErrorKey.value = 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.DOWNLOAD.ERROR_TOO_LARGE';
        } else {
            downloadErrorKey.value = diagnosticErrorKey(error);
        }
    } finally {
        downloadBusy.value = false;
    }
}

function openDeleteDialog(): void {
    deleteErrorKey.value = null;
    deleteDialogOpen.value = true;
}

function closeDeleteDialog(): void {
    if (deleteBusy.value) {
        return;
    }
    deleteDialogOpen.value = false;
    deleteErrorKey.value = null;
}

function deleteErrorFor(error: unknown): string {
    if (error instanceof ApiError) {
        if (error.status === 403) {
            return 'ADMINCONSOLE.DIAGNOSTICS.ERRORS.INACTIVE';
        }
        if (error.status === 404) {
            return 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.DELETE.ERROR_NOT_FOUND';
        }
        if (error.status === 409) {
            return 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.DELETE.ERROR_CONFLICT';
        }
        if (error.status === 400 && diagnosticActionError(error).key.endsWith('.INVALID_TOOL')) {
            return 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.DELETE.ERROR_INVALID_TOOL';
        }
        if (error.status === 400) {
            return diagnosticErrorKey(error);
        }
    }
    return diagnosticErrorKey(error);
}

async function confirmDelete(): Promise<void> {
    if (deleteBusy.value) {
        return;
    }
    deleteBusy.value = true;
    deleteErrorKey.value = null;
    try {
        await service.value.deleteRun(props.runId);
        deleteDialogOpen.value = false;
        emit('deleted', props.runId);
    } catch (error) {
        if (isDiagnosticInactiveError(error)) {
            handleInactive();
        }
        deleteErrorKey.value = deleteErrorFor(error);
    } finally {
        deleteBusy.value = false;
    }
}

function updateNow(): void {
    nowMs.value = Date.now();
    if (isActive.value && !endedRefreshPending) {
        const endMs = timeline.value?.endsAt ? Date.parse(timeline.value.endsAt) : Number.NaN;
        if (!Number.isNaN(endMs) && endMs <= nowMs.value) {
            endedRefreshPending = true;
            void loadTimeline({ silent: true, refreshComparison: true });
        }
    }
    if (exceptionActive.value && !expiryRefreshPending) {
        const exEnd = exception.value?.endsAt ? Date.parse(exception.value.endsAt) : Number.NaN;
        if (!Number.isNaN(exEnd) && exEnd <= nowMs.value) {
            expiryRefreshPending = true;
            void loadTimeline({ silent: true, refreshComparison: true }).finally(() => {
                window.setTimeout(() => {
                    expiryRefreshPending = false;
                }, 1500);
            });
        }
    }
}

function pollTick(): void {
    if (disposed || document.hidden) {
        return;
    }
    if (!isActive.value) {
        return;
    }
    if (timelineInFlight) {
        return;
    }
    void loadTimeline({ silent: true, refreshComparison: true });
}

function ensureTimers(): void {
    if (disposed) {
        return;
    }
    const needClock = isActive.value || exceptionActive.value;
    if (needClock && clockTimer === undefined) {
        clockTimer = setInterval(updateNow, 1000);
    } else if (!needClock && clockTimer !== undefined) {
        clearInterval(clockTimer);
        clockTimer = undefined;
    }
    if (isActive.value && pollTimer === undefined) {
        pollTimer = setInterval(pollTick, 2000);
    } else if (!isActive.value && pollTimer !== undefined) {
        clearInterval(pollTimer);
        pollTimer = undefined;
    }
}

function onVisibilityChange(): void {
    if (disposed || document.hidden) {
        return;
    }
    if (isActive.value || exceptionActive.value) {
        updateNow();
        void loadTimeline({ silent: true, refreshComparison: true });
    }
}

watch(comparisonSplit, () => {
    if (loaded.value) {
        void loadComparison();
    }
});
watch(comparisonBeforeSeconds, () => {
    if (loaded.value) {
        void loadComparison();
    }
});
watch(exceptionActive, (active) => {
    ensureTimers();
    if (active && exception.value) {
        announce('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.LIVE_ACTIVE', {
            target: exception.value.target,
            device: deviceNameOnly.value
        });
    } else if (!active && exception.value && exception.value.status === 'EXPIRED') {
        announce('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.LIVE_EXPIRED', {
            target: exception.value.target
        });
    }
});

onMounted(() => {
    contextStore.hydrateFromQuery(doctorLocationQuery(), 'device-analysis');
    if (props.deviceId && !contextStore.context.deviceId) {
        contextStore.update({ deviceId: props.deviceId });
    }
    updateNow();
    ensureTimers();
    if (typeof document !== 'undefined') {
        document.addEventListener('visibilitychange', onVisibilityChange);
    }
    void loadTimeline({ refreshComparison: true });
    void loadComparison();
});

onBeforeUnmount(() => {
    disposed = true;
    if (clockTimer !== undefined) {
        clearInterval(clockTimer);
        clockTimer = undefined;
    }
    if (pollTimer !== undefined) {
        clearInterval(pollTimer);
        pollTimer = undefined;
    }
    if (typeof document !== 'undefined') {
        document.removeEventListener('visibilitychange', onVisibilityChange);
    }
});
</script>

<template>
    <div class="device-analysis-workspace" data-device-analysis-workspace :data-analysis-run-id="props.runId">
        <div class="sr-only" role="status" aria-live="polite" data-analysis-live>{{ liveAnnouncement }}</div>

        <header class="config-frame device-analysis-header">
            <div class="device-analysis-header-main">
                <div>
                    <h3>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.TITLE') }}</h3>
                    <p class="device-analysis-header-meta" data-analysis-device>
                        {{ deviceLabel }}
                        <span v-if="runState" class="doctor-badge" :class="'doctor-run-state-' + runState.toLowerCase()" data-analysis-state>
                            {{ stateLabel }}
                        </span>
                        <span v-if="startedAtText" class="settings-info-text">
                            · {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.STARTED_AT', { time: startedAtText }) }}
                        </span>
                    </p>
                </div>
                <div class="settings-inline-actions device-analysis-header-actions">
                    <button
                        type="button"
                        class="eb-button eb-button-secondary"
                        :disabled="loading"
                        data-analysis-refresh
                        @click="refreshAll()"
                    >
                        {{ loading ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.REFRESHING') : i18n.t('ADMINCONSOLE.DIAGNOSTICS.REFRESH') }}
                    </button>
                    <button
                        type="button"
                        class="eb-button eb-button-secondary"
                        :disabled="downloadBusy"
                        data-analysis-download
                        @click="downloadJson"
                    >
                        {{ downloadBusy
                            ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.DOWNLOADING')
                            : i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.DOWNLOAD_JSON') }}
                    </button>
                    <button
                        type="button"
                        class="eb-button eb-button-secondary"
                        data-analysis-delete
                        @click="openDeleteDialog"
                    >
                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.DELETE') }}
                    </button>
                    <button
                        type="button"
                        class="eb-button eb-button-secondary"
                        data-analysis-back
                        @click="emit('back')"
                    >
                        {{ backLabel }}
                    </button>
                </div>
            </div>

            <div v-if="isActive" class="device-analysis-timing">
                <span class="doctor-run-countdown" aria-hidden="true" data-analysis-countdown>
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.COUNTDOWN', { time: countdownText }) }}
                </span>
                <span class="settings-statistics-sr-only" data-analysis-ends-at>
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.COUNTDOWN_ARIA', { time: endsAtTime }) }}
                </span>
                <span v-if="timeline?.endsAt" class="doctor-run-ends-text">
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.ENDS_AT', { time: endsAtTime }) }}
                </span>
                <span v-if="timeline?.progress && isPreparing" class="doctor-run-progress" data-analysis-progress>
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.PREPARING_PROGRESS', {
                        events: timeline.progress.events || 0,
                        dropped: timeline.progress.dropped || 0
                    }) }}
                </span>
                <span v-else-if="timeline?.progress" class="doctor-run-progress" data-analysis-progress>
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.PROGRESS') }}:
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.PROGRESS_EVENTS', { events: timeline.progress.events || 0 }) }}
                    <template v-if="(timeline.progress.dropped || 0) > 0">
                        · {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.PROGRESS_DROPPED', { dropped: timeline.progress.dropped }) }}
                    </template>
                </span>
                <div class="settings-inline-actions device-analysis-run-actions">
                    <button
                        type="button"
                        class="eb-button eb-button-primary"
                        :disabled="runActionBusy !== null"
                        data-analysis-end
                        @click="endRun"
                    >
                        {{ runActionBusy === 'end'
                            ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.ENDING')
                            : i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.END') }}
                    </button>
                    <button
                        type="button"
                        class="eb-button eb-button-secondary"
                        :disabled="runActionBusy !== null"
                        data-analysis-cancel
                        @click="cancelRun"
                    >
                        {{ runActionBusy === 'cancel'
                            ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.CANCELLING')
                            : i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.CANCEL') }}
                    </button>
                </div>
            </div>
            <div v-else-if="isTerminal" class="device-analysis-timing device-analysis-retention">
                <span v-if="finishedAtText" data-analysis-finished>
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.FINISHED_AT', { time: finishedAtText }) }}
                </span>
                <span v-if="expiresAtText" data-analysis-expires>
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.EXPIRES_AT', { time: expiresAtText }) }}
                </span>
            </div>

            <div
                v-if="isPreparing"
                class="doctor-run-banner doctor-run-banner-info"
                role="note"
                data-analysis-preparing
            >
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.PREPARING_BANNER') }}
            </div>
            <div
                v-if="terminalBanner"
                class="doctor-run-banner"
                :class="'doctor-run-banner-' + terminalBanner.tone"
                role="note"
                data-analysis-terminal-banner
            >
                {{ i18n.t(terminalBanner.key) }}
            </div>
            <div v-if="runActionErrorKey" class="settings-warning-banner" role="alert" data-analysis-action-error>
                {{ i18n.t(runActionErrorKey) }}
            </div>
            <p v-if="downloadErrorKey" class="settings-field-error" role="alert" data-analysis-download-error>
                {{ i18n.t(downloadErrorKey) }}
            </p>
            <p v-if="downloadTruncated" class="settings-info-text" role="note" data-analysis-download-truncated>
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.DOWNLOAD.TRUNCATED_NOTE') }}
            </p>
            <p v-if="notice" class="settings-success-text" role="note" data-analysis-notice>
                {{ notice }}
            </p>
        </header>

        <div
            v-if="exception && exceptionActive"
            class="settings-warning-banner device-analysis-exception-banner"
            role="status"
            data-exception-banner
        >
            <p>
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.BANNER_ACTIVE', {
                    target: exception.target,
                    device: deviceNameOnly,
                    time: exceptionEndTime
                }) }}
                <span aria-hidden="true" data-exception-countdown>
                    · {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.REMAINING', {
                        time: exceptionRemainingText
                    }) }}
                </span>
                <span class="settings-statistics-sr-only" data-exception-ends-at>
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.BANNER_ARIA', {
                        time: exceptionEndTime
                    }) }}
                </span>
            </p>
            <div class="settings-inline-actions">
                <button
                    type="button"
                    class="eb-button eb-button-secondary"
                    :disabled="exceptionBusy"
                    data-exception-end
                    @click="endException"
                >
                    {{ exceptionBusy
                        ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.ENDING')
                        : i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.END_BUTTON') }}
                </button>
            </div>
        </div>
        <div
            v-else-if="exception && exceptionStatusText"
            class="doctor-run-banner doctor-run-banner-info"
            role="note"
            data-exception-status-banner
            :data-exception-status="exception.status"
        >
            {{ exceptionStatusText }}
        </div>
        <div v-if="exceptionErrorKey && !exceptionDialogOpen" class="settings-warning-banner" role="alert" data-exception-error>
            {{ i18n.t(exceptionErrorKey) }}
        </div>

        <div v-if="timelineErrorKey" class="settings-warning-banner device-analysis-load-error" role="alert" data-analysis-load-error>
            <p class="settings-field-error">{{ i18n.t(timelineErrorKey) }}</p>
            <button type="button" class="eb-button eb-button-secondary" data-analysis-retry @click="refreshAll()">
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RETRY') }}
            </button>
        </div>
        <div v-else-if="loading && !timeline" class="settings-info-text" role="status" data-analysis-loading>
            {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.LOADING') }}
        </div>

        <template v-else-if="timeline">
            <div
                v-if="summary && summary.noMeasurement && !isPreparing"
                class="settings-warning-banner device-analysis-no-measurement"
                role="note"
                data-analysis-no-measurement
            >
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.NO_MEASUREMENT') }}
            </div>

            <div
                v-if="!isPreparing && typeof summary?.dropped === 'number' && summary!.dropped! > 0"
                class="settings-warning-banner"
                role="note"
                data-analysis-dropped-banner
            >
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.TIMELINE.DROPPED', { count: summary!.dropped }) }}
            </div>

            <DeviceAnalysisMarkers
                :markers="markers"
                :reference-marker-id="referenceMarkerId"
                :focus-marker-id="focusMarkerId"
                :active="isActive"
                :busy="markerBusy"
                :error-key="markerErrorKey"
                @add="addMarker"
                @rename="renameMarker"
                @remove="removeMarker"
                @reference="setReferenceMarker"
                @focus="focusMarker"
            />

            <DeviceAnalysisTimeline
                :timeline="timelineEntries"
                :sources="sources"
                :markers="markers"
                :reference-marker-id="referenceMarkerId"
                :focus-marker-id="focusMarkerId"
                :focus-mode="focusMode"
                :focus-before-sec="focusBeforeSec"
                :focus-after-sec="focusAfterSec"
                :active="isActive"
                :preparing="isPreparing"
                :dropped="isPreparing ? 0 : (summary?.dropped || 0)"
                :no-measurement="summary?.noMeasurement === true && !isPreparing"
                :no-measurement-key="summary?.noMeasurementKey || null"
                @allow="openExceptionDialog"
                @update:focusMode="focusMode = $event"
                @update:focusBeforeSec="focusBeforeSec = $event"
                @update:focusAfterSec="focusAfterSec = $event"
            />

            <DeviceAnalysisSummaryPanel :summary="summary" :markers="markers" :preparing="isPreparing" />

            <DeviceAnalysisComparisonPanel
                v-if="!isPreparing"
                :comparison="comparison"
                :loading="comparisonLoading"
                :error-key="comparisonErrorKey"
                :split="comparisonSplit"
                :before-seconds="comparisonBeforeSeconds"
                @retry="loadComparison()"
                @update:split="comparisonSplit = $event"
                @update:beforeSeconds="comparisonBeforeSeconds = $event"
            />
        </template>

        <div v-else-if="timelineErrorKey" class="settings-info-text" data-analysis-unavailable>
            {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.UNAVAILABLE') }}
        </div>

        <DeviceAnalysisExceptionDialog
            :open="exceptionDialogOpen"
            :target="exceptionTarget"
            :device-name="deviceNameOnly"
            :run-ends-at="timeline?.endsAt || null"
            :now-ms="nowMs"
            :default-duration-seconds="exceptionDialogTitleDefaults.defaultDurationSeconds"
            :max-duration-seconds="exceptionDialogTitleDefaults.maxDurationSeconds"
            :exception-layers="props.descriptor?.exceptionLayers || []"
            :exception-deferred-layers="props.descriptor?.exceptionDeferredLayers || []"
            :submitting="exceptionBusy"
            :error-key="exceptionErrorKey"
            @confirm="confirmException"
            @cancel="closeExceptionDialog"
        />

        <DeviceAnalysisDeleteDialog
            :open="deleteDialogOpen"
            :busy="deleteBusy"
            :error-key="deleteErrorKey"
            @confirm="confirmDelete"
            @cancel="closeDeleteDialog"
        />
    </div>
</template>
