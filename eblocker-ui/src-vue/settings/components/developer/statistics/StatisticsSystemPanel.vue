<script setup lang="ts">
import { computed, inject } from 'vue';
import { settingsContextKey } from '../../../context';
import type { AnalysisContext } from '../../../services/analysisContext';
import type { SystemResponseDto } from '../../../services/statistics';
import { formatDeveloperBytes, formatDeveloperUptime } from '../../../services/developer';
import {
    formatStatisticsNumber,
    formatStatisticsTimestamp,
    updateStateKey
} from '../../../services/statisticsFormat';
import ComparisonValue from './ComparisonValue.vue';
import EnvelopeNotices from './EnvelopeNotices.vue';
import { doctorHrefForStatistics, openInDoctorLabel } from '../../doctor/doctorContext';
import SinceBootStrip from './SinceBootStrip.vue';
import StatisticsPanelShell from './StatisticsPanelShell.vue';
import StatisticsStatusBadge from './StatisticsStatusBadge.vue';

const props = defineProps<{
    data: SystemResponseDto | null;
    requestedContext: AnalysisContext;
    loading?: boolean;
    error?: string | null;
}>();

const emit = defineEmits<{ (e: 'retry'): void }>();
const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const locale = computed(() => i18n.locale.value);
const timezone = computed(() => props.data?.context?.timezone || undefined);

const system = computed(() => props.data?.system || null);
const services = computed(() => (Array.isArray(props.data?.services) ? props.data!.services! : []));
const update = computed(() => props.data?.update || null);
const events = computed(() => (Array.isArray(props.data?.events) ? props.data!.events! : []));
const sinceBoot = computed(() => (Array.isArray(props.data?.sinceBoot) ? props.data!.sinceBoot! : []));

function numberText(value: number | null | undefined): string {
    if (value === undefined || value === null) {
        return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE');
    }
    return formatStatisticsNumber(value, locale.value);
}

function bytesText(value: number | null | undefined): string {
    if (value === undefined || value === null) {
        return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE');
    }
    return formatDeveloperBytes(value);
}

function booleanText(value: boolean | null | undefined): string {
    if (value === true) {
        return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.YES');
    }
    if (value === false) {
        return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NO');
    }
    return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE');
}

function timestamp(value: string | null | undefined): string {
    return formatStatisticsTimestamp(value || undefined, timezone.value, locale.value, true)
        || i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE');
}

function uptimeText(value: number | null | undefined): string {
    if (value === undefined || value === null) {
        return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE');
    }
    return formatDeveloperUptime(value);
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
                    :href="doctorHrefForStatistics('SYSTEM_INFO', props.requestedContext)"
                    data-open-doctor="SYSTEM_INFO"
                >
                    {{ openInDoctorLabel(i18n) }}
                </a>
            </div>
            <div class="settings-statistics-card-row">
                <ComparisonValue
                    :comparison="props.data.comparison"
                    :label="i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMPARISON.LABEL')"
                />
                <span class="settings-statistics-snapshot-marker">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.SNAPSHOT_NOTE') }}
                </span>
            </div>

            <section class="settings-statistics-section" aria-labelledby="statistics-system-info-title">
                <div class="settings-statistics-card-header">
                    <h4 id="statistics-system-info-title">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.INFO_TITLE') }}</h4>
                    <StatisticsStatusBadge :status="system?.status" :reason="system?.reason" />
                </div>
                <div v-if="!system" class="settings-statistics-state settings-empty">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE') }}
                </div>
                <div v-else class="config-frame settings-statistics-card" data-system-info>
                    <p v-if="system.status === 'missing'" class="settings-statistics-note" role="note">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.INFO_UNAVAILABLE') }}
                    </p>
                    <dl class="settings-statistics-dl">
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.UPTIME') }}</dt>
                            <dd>{{ uptimeText(system.uptimeSeconds) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.LOAD_AVERAGE') }}</dt>
                            <dd>{{ numberText(system.loadAverage) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.PROCESSORS') }}</dt>
                            <dd>{{ numberText(system.processors) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.MEMORY_TOTAL') }}</dt>
                            <dd>{{ bytesText(system.memoryTotalBytes) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.MEMORY_AVAILABLE') }}</dt>
                            <dd>{{ bytesText(system.memoryAvailableBytes) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.MEMORY_FREE') }}</dt>
                            <dd>{{ bytesText(system.memoryFreeBytes) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.DISK_PATH') }}</dt>
                            <dd>{{ system.diskPath || i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE') }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.DISK_TOTAL') }}</dt>
                            <dd>{{ bytesText(system.diskTotalBytes) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.DISK_USABLE') }}</dt>
                            <dd>{{ bytesText(system.diskUsableBytes) }}</dd>
                        </div>
                    </dl>
                    <p v-if="system.snapshotOnly" class="settings-statistics-cell-meta">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.SNAPSHOT_ONLY') }}
                        <template v-if="system.captureStart">
                            · {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.CAPTURE_START_VALUE', { time: timestamp(system.captureStart) }) }}
                        </template>
                    </p>
                </div>
            </section>

            <section v-if="system" class="settings-statistics-section" aria-labelledby="statistics-system-interfaces-title">
                <h4 id="statistics-system-interfaces-title">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.INTERFACES_TITLE') }}</h4>
                <p v-if="system.interfacesTruncated" class="settings-statistics-note" role="note">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.TRUNCATED') }}
                </p>
                <div v-if="!system.interfaces || system.interfaces.length === 0" class="settings-statistics-state settings-empty">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.INTERFACES_EMPTY') }}
                </div>
                <div v-else class="settings-table-scroll">
                    <table class="settings-table settings-statistics-table">
                        <thead>
                            <tr>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.COL_NAME') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.COL_STATE') }}</th>
                                <th scope="col" class="hide-sm">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.COL_LOOPBACK') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.COL_ADDRESSES') }}</th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr v-for="iface in system.interfaces" :key="iface.name">
                                <td>
                                    <div>{{ iface.displayName || iface.name }}</div>
                                    <div class="settings-statistics-device-meta">{{ iface.name }}</div>
                                </td>
                                <td>{{ iface.up ? i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.UP') : i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.DOWN') }}</td>
                                <td class="hide-sm">{{ booleanText(iface.loopback) }}</td>
                                <td class="settings-statistics-device-ids">{{ (iface.addresses || []).join(', ') || '—' }}</td>
                            </tr>
                        </tbody>
                    </table>
                </div>
            </section>

            <section v-if="system" class="settings-statistics-section" aria-labelledby="statistics-system-routes-title">
                <h4 id="statistics-system-routes-title">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.ROUTES_TITLE') }}</h4>
                <p v-if="system.routesTruncated" class="settings-statistics-note" role="note">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.TRUNCATED') }}
                </p>
                <div v-if="!system.routes || system.routes.length === 0" class="settings-statistics-state settings-empty">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.ROUTES_EMPTY') }}
                </div>
                <div v-else class="settings-table-scroll">
                    <table class="settings-table settings-statistics-table">
                        <thead>
                            <tr>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.COL_INTERFACE') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.COL_DESTINATION') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.COL_GATEWAY') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.COL_MASK') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.COL_FLAGS') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.COL_METRIC') }}</th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr v-for="(route, index) in system.routes" :key="index">
                                <td>{{ route.interfaceName }}</td>
                                <td><code>{{ route.destination }}</code></td>
                                <td><code>{{ route.gateway }}</code></td>
                                <td><code>{{ route.mask }}</code></td>
                                <td>{{ route.flags }}</td>
                                <td>{{ route.metric }}</td>
                            </tr>
                        </tbody>
                    </table>
                </div>
            </section>

            <section class="settings-statistics-section" aria-labelledby="statistics-system-services-title">
                <div class="settings-statistics-card-header">
                    <h4 id="statistics-system-services-title">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.SERVICES_TITLE') }}</h4>
                    <StatisticsStatusBadge :status="props.data.servicesStatus" :reason="props.data.servicesReason" />
                </div>
                <p v-if="props.data.servicesTruncated" class="settings-statistics-note" role="note">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.TRUNCATED') }}
                </p>
                <div v-if="services.length === 0" class="settings-statistics-state settings-empty">
                    {{ props.data.servicesStatus === 'missing'
                        ? i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE')
                        : i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.SERVICES_EMPTY') }}
                </div>
                <div v-else class="settings-table-scroll">
                    <table class="settings-table settings-statistics-table">
                        <thead>
                            <tr>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.COL_UNIT') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.COL_ACTIVE_STATE') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.COL_SUB_STATE') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.COL_RESTARTS') }}</th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr v-for="service in services" :key="service.unit" :data-service-unit="service.unit">
                                <td><code>{{ service.unit }}</code></td>
                                <td>
                                    <span class="settings-statistics-service-state" :class="service.activeState === 'active' ? 'is-ok' : 'is-warn'">
                                        {{ service.activeState || i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE') }}
                                    </span>
                                </td>
                                <td>{{ service.subState || i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE') }}</td>
                                <td>{{ numberText(service.restarts) }}</td>
                            </tr>
                        </tbody>
                    </table>
                </div>
            </section>

            <section class="settings-statistics-section" aria-labelledby="statistics-system-update-title">
                <div class="settings-statistics-card-header">
                    <h4 id="statistics-system-update-title">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.UPDATE_TITLE') }}</h4>
                    <StatisticsStatusBadge :status="update?.status" :reason="update?.reason" />
                </div>
                <div v-if="!update" class="settings-statistics-state settings-empty">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE') }}
                </div>
                <div v-else class="config-frame settings-statistics-card" data-system-update>
                    <dl class="settings-statistics-dl">
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.UPDATE_STATE') }}</dt>
                            <dd><strong>{{ i18n.t(updateStateKey(update.state)) }}</strong></dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.UPDATES_AVAILABLE') }}</dt>
                            <dd>{{ booleanText(update.updatesAvailable) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.UPDATE_DISABLED') }}</dt>
                            <dd>{{ booleanText(update.disabled) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.PROJECT_VERSION') }}</dt>
                            <dd>{{ update.projectVersion || i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE') }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.LISTS_PACKET_VERSION') }}</dt>
                            <dd>{{ update.listsPacketVersion || i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE') }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.LAST_UPDATE_TIME') }}</dt>
                            <dd>{{ timestamp(update.lastUpdateTime) }}</dd>
                        </div>
                        <div v-if="update.lastAutomaticUpdate" class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.LAST_AUTOMATIC_UPDATE') }}</dt>
                            <dd>{{ timestamp(update.lastAutomaticUpdate) }}</dd>
                        </div>
                        <div v-if="update.nextAutomaticUpdate" class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.NEXT_AUTOMATIC_UPDATE') }}</dt>
                            <dd>{{ timestamp(update.nextAutomaticUpdate) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.LAST_UPDATE_FAILED') }}</dt>
                            <dd>{{ booleanText(update.lastUpdateAttemptFailed) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.AUTOMATIC_UPDATES') }}</dt>
                            <dd>
                                {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.AUTOMATIC_ACTIVATED') }}: {{ booleanText(update.automaticUpdatesActivated) }},
                                {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.AUTOMATIC_ALLOWED') }}: {{ booleanText(update.automaticUpdatesAllowed) }}
                            </dd>
                        </div>
                    </dl>
                    <div v-if="update.updateablePackages && update.updateablePackages.length > 0" class="settings-statistics-packages">
                        <h6>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.UPDATEABLE_PACKAGES') }}</h6>
                        <p class="settings-statistics-device-ids">{{ update.updateablePackages.join(', ') }}</p>
                        <p v-if="update.updateablePackagesTruncated" class="settings-statistics-note" role="note">
                            {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.TRUNCATED') }}
                        </p>
                    </div>
                    <p v-if="update.snapshotOnly" class="settings-statistics-cell-meta">
                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.SNAPSHOT_ONLY') }}
                    </p>
                </div>
            </section>

            <section class="settings-statistics-section" aria-labelledby="statistics-system-events-title">
                <h4 id="statistics-system-events-title">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.EVENTS_TITLE') }}</h4>
                <p v-if="props.data.eventsTruncated" class="settings-statistics-note" role="note">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.TRUNCATED') }}
                </p>
                <div v-if="events.length === 0" class="settings-statistics-state settings-empty">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.EVENTS_EMPTY') }}
                </div>
                <div v-else class="settings-table-scroll">
                    <table class="settings-table settings-statistics-table">
                        <thead>
                            <tr>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.COL_EVENT_TYPE') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SYSTEM.COL_TIMESTAMP') }}</th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr v-for="(event, index) in events" :key="index">
                                <td><code>{{ event.type }}</code></td>
                                <td>{{ timestamp(event.timestamp) }}</td>
                            </tr>
                        </tbody>
                    </table>
                </div>
            </section>

            <SinceBootStrip :items="sinceBoot" :timezone="timezone" />
        </template>
        <template #empty>
            <p class="settings-statistics-state settings-empty">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NO_DATA') }}</p>
        </template>
    </StatisticsPanelShell>
</template>
