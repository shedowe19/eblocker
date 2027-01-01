<script setup lang="ts">
import { computed, inject } from 'vue';
import { settingsContextKey } from '../../../context';
import type { AnalysisContext } from '../../../services/analysisContext';
import type { DeviceRowDto, DevicesResponseDto } from '../../../services/statistics';
import {
    formatStatisticsNumber,
    formatStatisticsTimestamp
} from '../../../services/statisticsFormat';
import ComparisonValue from './ComparisonValue.vue';
import EnvelopeNotices from './EnvelopeNotices.vue';
import SinceBootStrip from './SinceBootStrip.vue';
import StatisticsPanelShell from './StatisticsPanelShell.vue';
import StatisticsStatusBadge from './StatisticsStatusBadge.vue';
import { doctorHrefForStatistics, openInDoctorLabel } from '../../doctor/doctorContext';

const props = defineProps<{
    data: DevicesResponseDto | null;
    requestedContext: AnalysisContext;
    loading?: boolean;
    error?: string | null;
}>();

const emit = defineEmits<{ (e: 'retry'): void }>();
const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const locale = computed(() => i18n.locale.value);
const timezone = computed(() => props.data?.context?.timezone || undefined);

const devices = computed<DeviceRowDto[]>(() => (Array.isArray(props.data?.devices) ? props.data!.devices! : []));
const sinceBoot = computed(() => (Array.isArray(props.data?.sinceBoot) ? props.data!.sinceBoot! : []));

function displayNumber(value: number | null | undefined): string {
    if (value === undefined || value === null) {
        return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE');
    }
    return formatStatisticsNumber(value, locale.value);
}

function timestamp(value: string | null | undefined): string {
    const formatted = formatStatisticsTimestamp(value || undefined, timezone.value, locale.value);
    return formatted || i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE');
}

function routingLabel(row: DeviceRowDto): string[] {
    const routing = row.routing || {};
    const labels: string[] = [];
    if (routing.torEffective) {
        labels.push(i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DEVICES.ROUTING_TOR_ACTIVE'));
    } else if (routing.tor) {
        labels.push(i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DEVICES.ROUTING_TOR_CONFIGURED'));
    }
    if (routing.vpnEffective) {
        labels.push(i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DEVICES.ROUTING_VPN_ACTIVE', {
            profileId: routing.vpnProfileId !== undefined && routing.vpnProfileId !== null ? String(routing.vpnProfileId) : '?'
        }));
    } else if (routing.vpn) {
        labels.push(i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DEVICES.ROUTING_VPN_CONFIGURED', {
            profileId: routing.vpnProfileId !== undefined && routing.vpnProfileId !== null ? String(routing.vpnProfileId) : '?'
        }));
    }
    if (labels.length === 0) {
        labels.push(i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DEVICES.ROUTING_DIRECT'));
    }
    return labels;
}

function openDetails(row: DeviceRowDto): void {
    const deviceId = row.deviceId || row.link?.deviceId;
    if (!deviceId || !ctx.router || typeof ctx.router.goToState !== 'function') {
        return;
    }
    ctx.router.goToState('devicedetails', { query: { deviceId } });
}

function openRecording(row: DeviceRowDto): void {
    const deviceId = row.deviceId || row.link?.deviceId;
    if (!deviceId || !ctx.router || typeof ctx.router.goToState !== 'function') {
        return;
    }
    ctx.router.goToState('devicedetails', {
        initialTab: 'personalFirewall',
        query: { deviceId, tab: 'personalFirewall' }
    });
}

function doctorHrefForRow(row: DeviceRowDto): string {
    const deviceId = row.deviceId || row.link?.deviceId || props.requestedContext.deviceId;
    return doctorHrefForStatistics('DEVICE_ANALYSIS', {
        ...props.requestedContext,
        range: { ...props.requestedContext.range },
        deviceId
    });
}

function panelDoctorHref(): string {
    return doctorHrefForStatistics('DEVICE_ANALYSIS', {
        ...props.requestedContext,
        range: { ...props.requestedContext.range }
    });
}
</script>

<template>
    <StatisticsPanelShell :loading="props.loading" :error="props.error" :has-data="!!props.data" @retry="emit('retry')">
        <template v-if="props.data">
            <EnvelopeNotices
                :echo="props.data.context"
                :sources="props.data.sources"
                :device-filter="props.data.deviceFilter"
                :requested-context="props.requestedContext"
            />
            <div class="settings-statistics-open-doctor-row">
                <a
                    class="settings-orange-link settings-statistics-open-doctor"
                    :href="panelDoctorHref()"
                    data-open-doctor="DEVICE_ANALYSIS"
                    data-panel-doctor="DEVICE_ANALYSIS"
                >
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.DEVICE_ANALYSIS_ACTION') }}
                </a>
            </div>
            <p v-if="props.data.truncated" class="settings-statistics-note" role="note">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DEVICES.TRUNCATED') }}
            </p>
            <div v-if="devices.length === 0" class="settings-statistics-state settings-empty">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DEVICES.EMPTY') }}
            </div>
            <div v-else class="settings-table-scroll settings-statistics-table-scroll">
                <table class="settings-table settings-statistics-table">
                    <caption class="settings-statistics-sr-only">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SUBTABS.DEVICES') }}</caption>
                    <thead>
                        <tr>
                            <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DEVICES.COL_DEVICE') }}</th>
                            <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DEVICES.COL_REQUESTS') }}</th>
                            <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DEVICES.COL_BLOCKED') }}</th>
                            <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DEVICES.COL_PARTIALLY_BLOCKED') }}</th>
                            <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DEVICES.COL_LAST_SEEN') }}</th>
                            <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DEVICES.COL_RECORDING') }}</th>
                            <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DEVICES.COL_ROUTING') }}</th>
                            <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DEVICES.COL_ACTIONS') }}</th>
                        </tr>
                    </thead>
                    <tbody>
                        <tr v-for="row in devices" :key="row.deviceId" :data-device-id="row.deviceId">
                            <td>
                                <div class="settings-statistics-device-name">{{ row.name || row.deviceId }}</div>
                                <div class="settings-statistics-device-meta">{{ row.deviceId }}</div>
                                <div v-if="row.ips && row.ips.length > 0" class="settings-statistics-device-meta">{{ row.ips.join(', ') }}</div>
                                <div class="settings-statistics-device-flags">
                                    <span>{{ row.enabled ? i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.ENABLED') : i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.DISABLED') }}</span>
                                    <span>{{ row.online ? i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DEVICES.ONLINE') : i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DEVICES.OFFLINE') }}</span>
                                </div>
                            </td>
                            <td>
                                <div>{{ displayNumber(row.requests) }}</div>
                                <div v-if="row.requests !== null && row.requests !== undefined" class="settings-statistics-cell-meta">
                                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DEVICES.ALLOWED_COUNT', { count: displayNumber(row.allowed) }) }}
                                </div>
                                <ComparisonValue :comparison="row.comparison" :label="i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMPARISON.LABEL')" />
                                <StatisticsStatusBadge :status="row.windowStatus" :reason="row.windowReason" />
                            </td>
                            <td>
                                <div>{{ displayNumber(row.blocked) }}</div>
                            </td>
                            <td>
                                <div>{{ displayNumber(row.partiallyBlocked) }}</div>
                                <StatisticsStatusBadge :status="row.partiallyBlockedStatus" :reason="row.partiallyBlockedReason" />
                            </td>
                            <td>
                                <div>{{ timestamp(row.lastSeen) }}</div>
                                <StatisticsStatusBadge :status="row.lastSeenStatus" :reason="row.lastSeenReason" />
                            </td>
                            <td>
                                <div v-if="row.recording">
                                    <div>
                                        {{ row.recording.enabled === true
                                            ? i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.ENABLED')
                                            : row.recording.enabled === false
                                                ? i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.DISABLED')
                                                : i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE') }}
                                    </div>
                                    <div v-if="row.recording.start || row.recording.end" class="settings-statistics-cell-meta">
                                        {{ timestamp(row.recording.start) }} – {{ timestamp(row.recording.end) }}
                                    </div>
                                    <StatisticsStatusBadge :status="row.recording.status" :reason="row.recording.reason" />
                                </div>
                                <span v-else>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE') }}</span>
                                <div v-if="row.domains" class="settings-statistics-cell-meta">
                                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DEVICES.DOMAINS_COUNTS', {
                                        total: displayNumber(row.domains.total),
                                        blocked: displayNumber(row.domains.blocked),
                                        partial: displayNumber(row.domains.partiallyBlocked)
                                    }) }}
                                    <StatisticsStatusBadge :status="row.domains.status" :reason="row.domains.reason" />
                                </div>
                            </td>
                            <td>
                                <ul class="settings-statistics-routing-list">
                                    <li v-for="(label, index) in routingLabel(row)" :key="index">{{ label }}</li>
                                </ul>
                            </td>
                            <td>
                                <div class="settings-statistics-row-actions">
                                    <button type="button" class="settings-orange-link settings-statistics-row-action" @click="openDetails(row)">
                                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DEVICES.ACTION_DETAILS') }}
                                    </button>
                                    <button type="button" class="settings-orange-link settings-statistics-row-action" @click="openRecording(row)">
                                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DEVICES.ACTION_RECORDING') }}
                                    </button>
                                    <a
                                        class="settings-orange-link settings-statistics-row-doctor"
                                        :href="doctorHrefForRow(row)"
                                        data-open-doctor="DEVICE_ANALYSIS"
                                        :data-row-doctor="row.deviceId"
                                    >
                                        {{ openInDoctorLabel(i18n) }}
                                    </a>
                                </div>
                            </td>
                        </tr>
                    </tbody>
                </table>
            </div>
            <p class="settings-statistics-note" role="note">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DEVICES.ANALYSIS_NOTE') }}
            </p>
            <SinceBootStrip :items="sinceBoot" :timezone="timezone" />
        </template>
        <template #empty>
            <p class="settings-statistics-state settings-empty">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.DEVICES.EMPTY') }}</p>
        </template>
    </StatisticsPanelShell>
</template>
