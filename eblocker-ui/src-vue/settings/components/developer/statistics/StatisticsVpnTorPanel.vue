<script setup lang="ts">
import { computed, inject } from 'vue';
import { settingsContextKey } from '../../../context';
import type { AnalysisContext } from '../../../services/analysisContext';
import type {
    StatisticsLinkHintDto,
    VpnTorMissingFieldDto,
    VpnTorResponseDto
} from '../../../services/statistics';
import {
    formatStatisticsNumber,
    reasonKey,
    sinceBootLabelKey,
    torStateKey
} from '../../../services/statisticsFormat';
import ComparisonValue from './ComparisonValue.vue';
import EnvelopeNotices from './EnvelopeNotices.vue';
import { doctorHrefForStatistics, doctorTorHrefForStatistics, openInDoctorLabel } from '../../doctor/doctorContext';
import StatisticsTorStatusCard from './StatisticsTorStatusCard.vue';
import SinceBootStrip from './SinceBootStrip.vue';
import StatisticsPanelShell from './StatisticsPanelShell.vue';
import StatisticsStatusBadge from './StatisticsStatusBadge.vue';

const props = defineProps<{
    data: VpnTorResponseDto | null;
    requestedContext: AnalysisContext;
    loading?: boolean;
    error?: string | null;
    liveTorStatus?: boolean;
    developerActive?: boolean;
}>();

const emit = defineEmits<{ (e: 'retry'): void }>();
const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const locale = computed(() => i18n.locale.value);
const timezone = computed(() => props.data?.context?.timezone || undefined);

const tor = computed(() => props.data?.tor || null);
const routedDevices = computed(() => (Array.isArray(props.data?.routedDevices) ? props.data!.routedDevices! : []));
const vpnProfiles = computed(() => (Array.isArray(props.data?.vpnProfiles) ? props.data!.vpnProfiles! : []));
const activeVpnRouting = computed(() => (Array.isArray(props.data?.activeVpnRouting) ? props.data!.activeVpnRouting! : []));
const vpnServer = computed(() => props.data?.vpnServer || null);
const links = computed<StatisticsLinkHintDto[]>(() => (Array.isArray(props.data?.links) ? props.data!.links! : []));
const missingData = computed<VpnTorMissingFieldDto[]>(() => (Array.isArray(props.data?.missingData) ? props.data!.missingData! : []));
const torMissing = computed<VpnTorMissingFieldDto[]>(() => (Array.isArray(tor.value?.missing) ? tor.value!.missing! : []));
const torMissingIds = computed(() => new Set(torMissing.value
    .map((entry) => entry.id)
    .filter((id): id is string => typeof id === 'string' && id.length > 0)));
const extraMissingData = computed(() => missingData.value.filter((entry) => !entry.id || !torMissingIds.value.has(entry.id)));
const sinceBoot = computed(() => (Array.isArray(props.data?.sinceBoot) ? props.data!.sinceBoot! : []));

function numberText(value: number | null | undefined): string {
    if (value === undefined || value === null) {
        return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE');
    }
    return formatStatisticsNumber(value, locale.value);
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

function missingFieldLabel(id: string | undefined): string {
    const key = sinceBootLabelKey(String(id || ''));
    return i18n.has(key) ? i18n.t(key) : String(id || '');
}

function missingReason(reason: string | null | undefined): string {
    return reason
        ? i18n.t(reasonKey(reason) || 'ADMINCONSOLE.DEVELOPER.STATISTICS.REASONS.UNKNOWN')
        : i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE');
}

function linkState(link: StatisticsLinkHintDto): string | undefined {
    const target = String(link.target || '');
    const view = String(link.view || '');
    if (target === 'tor' || view === 'tor') {
        return 'tor';
    }
    if (target === 'vpnProfiles' || view === 'vpn') {
        return 'vpnconnect';
    }
    return undefined;
}

function linkLabel(link: StatisticsLinkHintDto): string {
    if (link.labelKey && i18n.has(link.labelKey)) {
        return i18n.t(link.labelKey);
    }
    const state = linkState(link);
    if (state === 'tor') {
        return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.LINK.TOR');
    }
    if (state === 'vpnconnect') {
        return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.LINK.VPN');
    }
    return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.LINK.TOR_DOCTOR');
}

function navigateLink(link: StatisticsLinkHintDto): void {
    const state = linkState(link);
    if (state && ctx.router && typeof ctx.router.goToState === 'function') {
        ctx.router.goToState(state);
    }
}

const torDoctorLink = computed<StatisticsLinkHintDto | null>(() => links.value.find((link) =>
    (link.target || '') === 'torDoctor' || (link.view || '') === 'torDoctor') || null);
const hasTorDoctorLink = computed(() => !!torDoctorLink.value);
const torDoctorHref = computed(() => doctorTorHrefForStatistics(props.requestedContext));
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
                    :href="doctorHrefForStatistics('TOR_PROBE', props.requestedContext)"
                    data-open-doctor="TOR_PROBE"
                >
                    {{ openInDoctorLabel(i18n) }}
                </a>
            </div>
            <p class="settings-statistics-note settings-statistics-snapshot-limit" role="note">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.SNAPSHOT_LIMIT') }}
            </p>

            <div class="settings-statistics-card-grid">
                <article v-if="tor" class="config-frame settings-statistics-card" data-vpn-tor-tor>
                    <header class="settings-statistics-card-header">
                        <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.TOR_TITLE') }}</h4>
                        <StatisticsStatusBadge :status="tor.status" :reason="tor.reason" />
                    </header>
                    <dl class="settings-statistics-dl">
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.TOR_STATE') }}</dt>
                            <dd><strong>{{ i18n.t(torStateKey(tor.state)) }}</strong></dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.TOR_ENABLED') }}</dt>
                            <dd>{{ booleanText(tor.enabled) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.TOR_CONTROL_CONNECTION') }}</dt>
                            <dd>{{ booleanText(tor.controlConnectionAvailable) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.TOR_ROUTED_DEVICES') }}</dt>
                            <dd>{{ numberText(tor.routedDeviceCount) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.TOR_EXIT_COUNTRIES') }}</dt>
                            <dd>{{ (tor.exitNodeCountries || []).join(', ') || i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NONE') }}</dd>
                        </div>
                    </dl>
                    <div v-if="torMissing.length > 0" class="settings-statistics-missing-list">
                        <h6>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.MISSING_TITLE') }}</h6>
                        <ul>
                            <li v-for="missing in torMissing" :key="missing.id" :data-missing-field="missing.id">
                                {{ missingFieldLabel(missing.id) }}: {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE') }}
                                ({{ missingReason(missing.reason) }})
                            </li>
                        </ul>
                    </div>
                </article>

                <article v-if="vpnServer" class="config-frame settings-statistics-card" data-vpn-tor-server>
                    <header class="settings-statistics-card-header">
                        <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.VPN_SERVER_TITLE') }}</h4>
                        <StatisticsStatusBadge :status="vpnServer.status" :reason="vpnServer.reason" />
                    </header>
                    <dl class="settings-statistics-dl">
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.VPN_SERVER_RUNNING') }}</dt>
                            <dd>{{ booleanText(vpnServer.running) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.VPN_SERVER_HOST') }}</dt>
                            <dd>{{ vpnServer.host || i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE') }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.VPN_SERVER_PORT') }}</dt>
                            <dd>{{ numberText(vpnServer.mappedPort) }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.VPN_SERVER_EXTERNAL_TYPE') }}</dt>
                            <dd>{{ vpnServer.externalAddressType || i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE') }}</dd>
                        </div>
                        <div class="settings-statistics-dl-item">
                            <dt>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.VPN_SERVER_PORT_FORWARDING') }}</dt>
                            <dd>{{ vpnServer.portForwardingMode || i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE') }}</dd>
                        </div>
                    </dl>
                </article>

                <StatisticsTorStatusCard
                    v-if="props.liveTorStatus === true"
                    :requested-context="props.requestedContext"
                    :device-filter="props.data.deviceFilter || null"
                    :enabled="props.developerActive !== false"
                />
            </div>

            <ComparisonValue
                :comparison="props.data.comparison"
                :label="i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMPARISON.LABEL')"
            />

            <section class="settings-statistics-section" aria-labelledby="statistics-vpn-tor-routed-title">
                <h4 id="statistics-vpn-tor-routed-title">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.ROUTED_TITLE') }}</h4>
                <p v-if="props.data.routedDevicesTruncated" class="settings-statistics-note" role="note">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.TRUNCATED') }}
                </p>
                <div v-if="routedDevices.length === 0" class="settings-statistics-state settings-empty">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.ROUTED_EMPTY') }}
                </div>
                <div v-else class="settings-table-scroll">
                    <table class="settings-table settings-statistics-table">
                        <thead>
                            <tr>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.COL_DEVICE') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.COL_ENABLED') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.COL_TOR') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.COL_VPN') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.COL_DNS_PATH') }}</th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr v-for="device in routedDevices" :key="device.deviceId" :data-routed-device="device.deviceId">
                                <td>
                                    <div class="settings-statistics-device-name">{{ device.name || device.deviceId }}</div>
                                    <div class="settings-statistics-device-meta">{{ device.deviceId }}</div>
                                </td>
                                <td>{{ booleanText(device.enabled) }}</td>
                                <td>
                                    {{ device.torEffective
                                        ? i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.ACTIVE')
                                        : device.tor
                                            ? i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.CONFIGURED')
                                            : i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NO') }}
                                </td>
                                <td>
                                    {{ device.vpnEffective
                                        ? i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.ACTIVE')
                                        : device.vpn
                                            ? i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.CONFIGURED')
                                            : i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NO') }}
                                    <span v-if="device.vpnProfileId !== undefined && device.vpnProfileId !== null" class="settings-statistics-cell-meta">
                                        #{{ device.vpnProfileId }}
                                    </span>
                                </td>
                                <td><code>{{ device.dnsPath || i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE') }}</code></td>
                            </tr>
                        </tbody>
                    </table>
                </div>
            </section>

            <section class="settings-statistics-section" aria-labelledby="statistics-vpn-tor-profiles-title">
                <h4 id="statistics-vpn-tor-profiles-title">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.PROFILES_TITLE') }}</h4>
                <p v-if="props.data.vpnProfilesTruncated" class="settings-statistics-note" role="note">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.TRUNCATED') }}
                </p>
                <div v-if="vpnProfiles.length === 0" class="settings-statistics-state settings-empty">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.PROFILES_EMPTY') }}
                </div>
                <div v-else class="settings-table-scroll">
                    <table class="settings-table settings-statistics-table">
                        <thead>
                            <tr>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.COL_ID') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.COL_NAME') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.COL_ENABLED') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.COL_TEMPORARY') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.COL_RUNTIME') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.COL_STATUS') }}</th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr v-for="profile in vpnProfiles" :key="String(profile.id ?? profile.name ?? '')" :data-vpn-profile="profile.id ?? undefined">
                                <td>{{ profile.id }}</td>
                                <td>{{ profile.name || '—' }}</td>
                                <td>{{ booleanText(profile.enabled) }}</td>
                                <td>{{ booleanText(profile.temporary) }}</td>
                                <td>
                                    <div>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.RUNTIME_ACTIVE') }}: {{ booleanText(profile.runtime?.active) }}</div>
                                    <div>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.RUNTIME_UP') }}: {{ booleanText(profile.runtime?.up) }}</div>
                                    <div v-if="profile.runtime?.exitStatus !== undefined && profile.runtime?.exitStatus !== null" class="settings-statistics-cell-meta">
                                        {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.RUNTIME_EXIT') }}: {{ profile.runtime.exitStatus }}
                                    </div>
                                    <div v-if="profile.runtime?.devices && profile.runtime.devices.length > 0" class="settings-statistics-cell-meta">
                                        {{ profile.runtime.devices.join(', ') }}
                                    </div>
                                </td>
                                <td><StatisticsStatusBadge :status="profile.status" :reason="profile.reason" /></td>
                            </tr>
                        </tbody>
                    </table>
                </div>
            </section>

            <section class="settings-statistics-section" aria-labelledby="statistics-vpn-tor-active-title">
                <h4 id="statistics-vpn-tor-active-title">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.ACTIVE_ROUTING_TITLE') }}</h4>
                <div v-if="activeVpnRouting.length === 0" class="settings-statistics-state settings-empty">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.ACTIVE_ROUTING_EMPTY') }}
                </div>
                <div v-else class="settings-table-scroll">
                    <table class="settings-table settings-statistics-table">
                        <thead>
                            <tr>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.COL_PROFILE_ID') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.COL_NAME') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.RUNTIME_UP') }}</th>
                                <th scope="col">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.COL_DEVICES') }}</th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr v-for="route in activeVpnRouting" :key="String(route.profileId ?? route.name ?? '')" :data-active-vpn-profile="route.profileId ?? undefined">
                                <td>{{ route.profileId }}</td>
                                <td>{{ route.name || '—' }}</td>
                                <td>{{ booleanText(route.up) }}</td>
                                <td class="settings-statistics-device-ids">{{ (route.devices || []).join(', ') || '—' }}</td>
                            </tr>
                        </tbody>
                    </table>
                </div>
            </section>

            <div v-if="extraMissingData.length > 0" class="settings-statistics-missing-list settings-statistics-missing-data" role="note">
                <h5>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.MISSING_DATA_TITLE') }}</h5>
                <ul>
                    <li v-for="missing in extraMissingData" :key="missing.id" :data-missing-data="missing.id">
                        {{ missingFieldLabel(missing.id) }}: {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE') }}
                        ({{ missingReason(missing.reason) }})
                    </li>
                </ul>
            </div>

            <div v-if="links.length > 0" class="settings-statistics-link-row">
                <a
                    v-if="torDoctorLink"
                    class="settings-orange-link"
                    :href="torDoctorHref"
                    data-tor-doctor-link
                >
                    {{ linkLabel(torDoctorLink) }}
                </a>
                <template v-for="link in links" :key="link.target || link.view">
                    <button
                        v-if="linkState(link)"
                        type="button"
                        class="eb-button eb-button-secondary settings-statistics-link-button"
                        :data-link-target="link.target"
                        @click="navigateLink(link)"
                    >
                        {{ linkLabel(link) }}
                    </button>
                </template>
            </div>
            <p v-if="hasTorDoctorLink" class="settings-statistics-note" role="note">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.VPN_TOR.TOR_DOCTOR_NOTE') }}
            </p>

            <SinceBootStrip :items="sinceBoot" :timezone="timezone" />
        </template>
        <template #empty>
            <p class="settings-statistics-state settings-empty">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NO_DATA') }}</p>
        </template>
    </StatisticsPanelShell>
</template>
