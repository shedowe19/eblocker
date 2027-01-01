<script setup lang="ts">
import { computed, inject, watch } from 'vue';
import { settingsContextKey } from '../../context';
import type { AnalysisContext } from '../../services/analysisContext';
import {
    DiagnosticToolsService,
    formatDiagnosticDateTime,
    type DiagnosticRun,
    type DiagnosticToolDescriptor,
    type DiagnosticUserActionError
} from '../../services/diagnosticTools';
import { torBackendKeyToUi } from '../../services/torStatus';
import { useTorStatus } from './useTorStatus';
import TorStatusDetails from './TorStatusDetails.vue';
import DoctorTorProbePanel from './DoctorTorProbePanel.vue';
import { doctorDeviceLabel, type DoctorDevice } from './doctorContext';

const props = defineProps<{
    context: AnalysisContext;
    devices: DoctorDevice[];
    developerActive: boolean;
    descriptor: DiagnosticToolDescriptor | null;
    activeRuns: DiagnosticRun[];
    recentRuns: DiagnosticRun[];
    nowMs: number;
    returnTo?: string | null;
}>();

const emit = defineEmits<{
    (e: 'update:deviceId', deviceId: string | undefined): void;
    (e: 'started', run: DiagnosticRun): void;
    (e: 'ended', run: DiagnosticRun): void;
    (e: 'inactive'): void;
    (e: 'conflict', error: DiagnosticUserActionError): void;
    (e: 'showRun', runId: string): void;
}>();

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const locale = computed(() => (i18n.locale.value === 'de' ? 'de' : 'en'));
const service = computed<DiagnosticToolsService>(() => {
    const injected = (ctx as unknown as { diagnosticTools?: DiagnosticToolsService }).diagnosticTools;
    return injected || new DiagnosticToolsService(ctx.api, ctx.logger);
});

const deviceId = computed<string | undefined>(() => (typeof props.context.deviceId === 'string' && props.context.deviceId.length > 0
    ? props.context.deviceId
    : undefined));
const deviceOptions = computed<DoctorDevice[]>(() => {
    const list = props.devices.slice();
    const selected = deviceId.value;
    if (selected && !list.some((device) => device.id === selected)) {
        list.push({ id: selected, name: selected });
    }
    return list;
});
const deviceLabel = computed(() => doctorDeviceLabel(deviceOptions.value, deviceId.value, i18n));

const { status, loading, errorKey, refresh } = useTorStatus(deviceId);

const checkedAtText = computed(() => {
    if (!status.value?.checkedAt) {
        return '';
    }
    return formatDiagnosticDateTime(status.value.checkedAt, locale.value);
});

const statusAnnouncement = computed(() => {
    if (!deviceId.value) {
        return '';
    }
    if (loading.value && !status.value) {
        return i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.STATUS.LOADING');
    }
    if (status.value) {
        const key = torBackendKeyToUi(status.value.statusMessageKey);
        const message = key && i18n.has(key)
            ? i18n.t(key)
            : i18n.t('ADMINCONSOLE.DOCTOR.TOR.STATUS.UNKNOWN');
        return i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.STATUS.LOADED_LIVE', { device: deviceLabel.value, status: message });
    }
    if (errorKey.value) {
        return i18n.t(errorKey.value);
    }
    return '';
});

function onDeviceChange(event: Event): void {
    const value = (event.target as HTMLSelectElement).value;
    emit('update:deviceId', value === 'all' ? undefined : value);
}

function selectDevice(id: string): void {
    emit('update:deviceId', id);
}

function refreshStatus(): void {
    void refresh(true);
}

function runDeviceId(run: DiagnosticRun): string {
    if (typeof run.deviceId === 'string' && run.deviceId.length > 0) {
        return run.deviceId;
    }
    const result = run.result as { device?: { id?: string }; deviceId?: string } | null | undefined;
    if (result && result.device && typeof result.device.id === 'string') {
        return result.device.id;
    }
    return result && typeof result.deviceId === 'string' ? result.deviceId : '';
}

const latestProbeSignature = computed(() => {
    const selected = deviceId.value;
    if (!selected) {
        return '';
    }
    const runs = [...props.activeRuns, ...props.recentRuns]
        .filter((run) => run.tool === 'TOR_PROBE' && runDeviceId(run) === selected)
        .sort((a, b) => {
            const left = a.startedAt ? Date.parse(a.startedAt) : 0;
            const right = b.startedAt ? Date.parse(b.startedAt) : 0;
            return (Number.isNaN(right) ? 0 : right) - (Number.isNaN(left) ? 0 : left);
        });
    const newest = runs[0];
    return newest ? newest.id + ':' + newest.state : '';
});

watch(latestProbeSignature, (next, previous) => {
    if (!next || next === previous || loading.value) {
        return;
    }
    if (/:(COMPLETED|FAILED|CANCELLED|EXPIRED|INTERRUPTED)$/.test(next)) {
        void refresh(true);
    }
});
</script>

<template>
    <div class="doctor-tor-view" data-doctor-tor-view>
        <div class="doctor-section-header">
            <h3>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.TITLE') }}</h3>
            <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.SUBTITLE') }}</p>
        </div>

        <div class="config-frame tor-device-bar" role="group" :aria-label="i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.DEVICE_CONTEXT_ARIA')">
            <label class="settings-field doctor-context-field" for="doctor-tor-device-select">
                <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.DEVICE_LABEL') }}</span>
                <select
                    id="doctor-tor-device-select"
                    class="settings-select doctor-device-select"
                    :value="deviceId || 'all'"
                    data-tor-device-select
                    @change="onDeviceChange"
                >
                    <option value="all">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.DEVICE_ALL') }}</option>
                    <option v-for="device in deviceOptions" :key="device.id" :value="device.id">
                        {{ device.name }}{{ device.ips && device.ips.length > 0 ? ' (' + device.ips.join(', ') + ')' : '' }}
                    </option>
                </select>
            </label>
            <span class="tor-device-context-label" data-tor-device-context>
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.DEVICE_CONTEXT', { device: deviceLabel }) }}
            </span>
            <button
                type="button"
                class="eb-button eb-button-secondary"
                :disabled="!deviceId || loading"
                data-tor-refresh
                @click="refreshStatus"
            >
                {{ loading ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.REFRESHING') : i18n.t('ADMINCONSOLE.DIAGNOSTICS.REFRESH') }}
            </button>
            <span v-if="checkedAtText" class="settings-info-text" data-tor-checked-at>
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.CHECKED_AT', { time: checkedAtText }) }}
            </span>
        </div>

        <div class="sr-only" role="status" aria-live="polite" data-tor-live-region>{{ statusAnnouncement }}</div>

        <div v-if="!deviceId" class="config-frame tor-select-device" role="status" data-tor-select-device>
            <h4>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.SELECT_DEVICE_TITLE') }}</h4>
            <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.SELECT_DEVICE_TEXT') }}</p>
            <div v-if="deviceOptions.length > 0" class="settings-inline-actions">
                <button
                    v-for="device in deviceOptions"
                    :key="'tor-quick-' + device.id"
                    type="button"
                    class="eb-button eb-button-secondary"
                    :data-tor-quick-device="device.id"
                    @click="selectDevice(device.id)"
                >
                    {{ device.name }}
                </button>
            </div>
        </div>

        <template v-else>
            <div v-if="loading && !status" class="settings-info-text" role="status" data-tor-loading>
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOR.STATUS.LOADING') }}
            </div>
            <div v-else-if="errorKey && !status" class="settings-warning-banner tor-status-error" role="alert" data-tor-error>
                <p class="settings-field-error" data-tor-error-message>{{ i18n.t(errorKey) }}</p>
                <button type="button" class="eb-button eb-button-secondary" data-tor-retry @click="refreshStatus">
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RETRY') }}
                </button>
            </div>
            <template v-else-if="status">
                <div v-if="errorKey" class="settings-warning-banner tor-status-error" role="alert" data-tor-refresh-error>
                    <p class="settings-field-error">{{ i18n.t(errorKey) }}</p>
                    <button type="button" class="eb-button eb-button-secondary" data-tor-refresh-retry @click="refreshStatus">
                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RETRY') }}
                    </button>
                </div>
                <TorStatusDetails :status="status" />
            </template>

            <DoctorTorProbePanel
                :context="props.context"
                :devices="deviceOptions"
                :descriptor="props.descriptor"
                :developer-active="props.developerActive"
                :active-runs="props.activeRuns"
                :recent-runs="props.recentRuns"
                :now-ms="props.nowMs"
                :return-to="props.returnTo"
                @started="emit('started', $event)"
                @ended="emit('ended', $event)"
                @inactive="emit('inactive')"
                @conflict="emit('conflict', $event)"
                @show-run="emit('showRun', $event)"
            />
        </template>
    </div>
</template>
