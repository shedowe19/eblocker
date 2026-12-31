<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, reactive, ref } from 'vue';
import { settingsContextKey } from '../../context';
import { formatLocaleDate } from '../../services/utils';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const dnsSwitch = ref(false);
const configuration = reactive<Record<string, any>>({
    dnsModeListStrategy: 'default',
    secureDns: {
        transport: 'plain',
        provider: 'quad9',
        validateDnssec: false,
        plainServers: [],
        plainMode: 'default',
        dotServers: [],
        dotMode: 'default',
        dohServers: [],
        dohMode: 'default'
    }
});
const networkConfig = reactive<Record<string, any>>({});
const isAutoMode = ref(false);
const gatewayIp = ref<string | undefined>(undefined);
const loading = ref(true);
const savingDns = ref(false);
const flushingCache = ref(false);
const defaultMore = ref(false);
const torMore = ref(false);
const cacheInfo = ref<Record<string, any> | null>(null);
const resolverStats = ref<Record<string, Record<string, any>>>({});
const cacheInfoLoading = ref(false);
const resolverStatsSection = ref<HTMLElement | null>(null);
const resolverStatsHeading = ref<HTMLElement | null>(null);

const isSecureMode = computed(() => ['secure', 'dot', 'doh'].includes(String(configuration.selectedDnsMode || '')));

const transportLabelKey = computed(() => {
    if (configuration.selectedDnsMode === 'dot') {
        return 'ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_DOT';
    }
    if (configuration.selectedDnsMode === 'doh') {
        return 'ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_DOH';
    }
    return 'ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.TRANSPORT_PLAIN';
});

const dnssecValidationEnabled = computed(() => configuration.secureDns?.validateDnssec === true);

function ensureSecureDns(): Record<string, any> {
    if (!configuration.secureDns || typeof configuration.secureDns !== 'object') {
        configuration.secureDns = {
            transport: 'plain',
            provider: 'quad9',
            validateDnssec: false,
            plainServers: [],
            plainMode: 'default',
            dotServers: [],
            dotMode: 'default',
            dohServers: [],
            dohMode: 'default'
        };
    }
    return configuration.secureDns;
}

function setGatewayIp(config: Record<string, any>): void {
    if (config.selectedDnsMode === 'dhcp' && Array.isArray(config.nameServers) && config.nameServers.length === 1) {
        gatewayIp.value = config.nameServers[0];
    } else {
        gatewayIp.value = undefined;
    }
}

function updateFlags(): void {
    ctx.router.setDynamicFlags({
        dnsEnabled: dnsSwitch.value,
        dnsCustom: configuration.selectedDnsMode === 'custom'
    });
}

function loadStatus(reload: boolean = false): Promise<void> {
    return ctx.dns.loadDnsStatus(reload).then((response) => {
        dnsSwitch.value = response.data === true;
        updateFlags();
    }).catch(() => undefined);
}

function loadConfiguration(): Promise<void> {
    return ctx.dns.loadDnsConfiguration().then((config) => {
        Object.keys(configuration).forEach((key) => delete configuration[key]);
        Object.assign(configuration, config);
        ensureSecureDns();
        setGatewayIp(configuration);
        updateFlags();
    }).catch(() => undefined);
}

function loadNetworkConfiguration(): Promise<void> {
    return ctx.network.getNetworkConfig().then((response) => {
        Object.assign(networkConfig, response.data || {});
        isAutoMode.value = networkConfig.automatic === true;
    }).catch(() => undefined);
}

function dnsStatusFlagChanged(): void {
    if (!dnsSwitch.value) {
        ctx.dns.setDnsStatusLocally(false);
        updateFlags();
    }
    ctx.dns.saveDnsStatus(dnsSwitch.value).then((status) => {
        dnsSwitch.value = status;
        return loadStatus(true).then(() => {
            if (configuration.selectedDnsMode === undefined) {
                loadConfiguration();
            }
        });
    }).catch((error) => {
        ctx.notifications.error('ADMINCONSOLE.SERVICE.NETWORK.NOTIFICATION.ERROR.UPLOAD_CONFIG', error);
        loadStatus(true);
    });
}

function dnsModeChanged(): void {
    const secure = ensureSecureDns();
    if (configuration.selectedDnsMode === 'secure') {
        secure.transport = 'plain';
        secure.provider = secure.provider || 'quad9';
        secure.validateDnssec = true;
    }
    saveDnsConfiguration();
}

function saveDnsConfiguration(): Promise<void> {
    savingDns.value = true;
    ensureSecureDns();
    return ctx.dns.saveDnsConfiguration(configuration).then((config) => {
        Object.keys(configuration).forEach((key) => delete configuration[key]);
        Object.assign(configuration, config);
        ensureSecureDns();
        setGatewayIp(configuration);
        updateFlags();
        ctx.notifications.info('ADMINCONSOLE.DNS_STATUS.NOTIFICATION.INFO_SAVED_DNS_CONFIGURATION');
    }).catch((error) => {
        ctx.logger.error('Could not save DNS configuration', error);
        ctx.notifications.error('ADMINCONSOLE.DNS_STATUS.NOTIFICATION.ERROR_SAVED_DNS_CONFIGURATION');
        return loadConfiguration();
    }).finally(() => {
        savingDns.value = false;
    });
}

function isDefaultGatewayDefined(): boolean {
    return typeof gatewayIp.value === 'string';
}

function goToServerList(state: string): void {
    ctx.router.goToState(state);
}

function goToCustomList(): void {
    goToServerList('dnsserver');
}

function prefersReducedMotion(): boolean {
    return typeof window !== 'undefined'
        && typeof window.matchMedia === 'function'
        && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
}

function focusResolverStats(): void {
    const section = resolverStatsSection.value;
    const heading = resolverStatsHeading.value;
    if (section && typeof section.scrollIntoView === 'function') {
        section.scrollIntoView({
            behavior: prefersReducedMotion() ? 'auto' : 'smooth',
            block: 'start'
        });
    }
    if (heading) {
        heading.focus({ preventScroll: true });
    }
}

function loadCacheInfo(): Promise<void> {
    cacheInfoLoading.value = true;
    return Promise.all([
        ctx.dns.loadDnsCacheInfo().catch(() => null),
        ctx.dns.loadDnsStats(24).catch(() => ({}))
    ]).then(([info, stats]) => {
        cacheInfo.value = info;
        resolverStats.value = stats || {};
    }).finally(() => {
        cacheInfoLoading.value = false;
    });
}

function flushCache(): void {
    if (flushingCache.value) {
        return;
    }
    flushingCache.value = true;
    ctx.dns.flushDnsCache().then((response) => {
        if (ctx.dns.isDnsCacheFlushConfirmed(response)) {
            ctx.notifications.info('ADMINCONSOLE.DNS_STATUS.NOTIFICATION.INFO_CACHE_FLUSHED');
        } else {
            ctx.notifications.info('ADMINCONSOLE.DNS_STATUS.NOTIFICATION.INFO_CACHE_FLUSH_REQUESTED');
        }
    }).catch((response) => {
        ctx.logger.error('error flushing DNS cache ', response);
        ctx.notifications.error('ADMINCONSOLE.DNS_STATUS.NOTIFICATION.ERROR_CACHE_FLUSHED', response);
    }).finally(() => {
        flushingCache.value = false;
        void loadCacheInfo();
    });
}

const totalCacheLookups = computed(() => Number(cacheInfo.value?.totalLookups || 0));
const hasCacheLookups = computed(() => totalCacheLookups.value > 0);
const cacheHits = computed(() => Number(cacheInfo.value?.hits || 0));
const cacheMisses = computed(() => Number(cacheInfo.value?.misses || 0));
const hitRateText = computed(() => {
    if (!hasCacheLookups.value) {
        return '';
    }
    const rate = cacheInfo.value?.hitRate;
    if (typeof rate !== 'number' || Number.isNaN(rate)) {
        return '';
    }
    const formatted = rate.toFixed(1);
    return (i18n.locale.value === 'de' ? formatted.replace('.', ',') : formatted) + ' %';
});

function formatCacheTimestamp(value: unknown): string {
    if (value === undefined || value === null || value === '') {
        return '';
    }
    let timestamp: string | number = value as string | number;
    if (typeof value === 'number' && value > 0 && value < 100000000000) {
        timestamp = value * 1000;
    }
    return formatLocaleDate(timestamp, 'YYYY-MM-DD HH:mm:ss', i18n) || String(value);
}

const cacheWindowText = computed(() => {
    const start = formatCacheTimestamp(cacheInfo.value?.windowStart);
    const end = formatCacheTimestamp(cacheInfo.value?.windowEnd);
    if (!start && !end) {
        return '';
    }
    return (start || '–') + ' – ' + (end || formatCacheTimestamp(Date.now()));
});

const lastConfirmedFlushText = computed(() => formatCacheTimestamp(cacheInfo.value?.lastFlush));
const lastRestartText = computed(() => formatCacheTimestamp(cacheInfo.value?.lastRestart));
const restartsCount = computed(() => Number(cacheInfo.value?.restarts || 0));

const resolverEntries = computed<Array<Record<string, any>>>(() => {
    const fromCache = cacheInfo.value?.upstream?.nameServerStats;
    if (Array.isArray(fromCache) && fromCache.length > 0) {
        return fromCache;
    }
    return Object.keys(resolverStats.value || {}).map((key) => resolverStats.value[key]);
});

const resolverSummary = computed(() => {
    const entries = resolverEntries.value;
    if (entries.length === 0) {
        return null;
    }
    let errors = 0;
    let timeouts = 0;
    let valid = 0;
    let total = 0;
    const medians: number[] = [];
    const ratings = new Set<string>();
    entries.forEach((entry) => {
        total++;
        valid += Number(entry.valid || 0);
        errors += Number(entry.error || 0);
        timeouts += Number(entry.timeout || 0);
        const median = Number(entry.responseTimeMedian);
        if (Number.isFinite(median) && median >= 0) {
            medians.push(median);
        }
        if (entry.reliabilityRating) {
            ratings.add(String(entry.reliabilityRating));
        }
    });
    const median = medians.length > 0
        ? Math.round(medians.reduce((sum, value) => sum + value, 0) / medians.length)
        : null;
    let reliability = '';
    if (ratings.size === 1) {
        reliability = Array.from(ratings)[0];
    } else if (ratings.size > 1) {
        reliability = Array.from(ratings).sort().join(', ');
    }
    return {
        count: total,
        valid,
        errors,
        timeouts,
        median,
        reliability
    };
});

function reliabilityLabel(value: string): string {
    if (!value) {
        return '';
    }
    const key = 'ADMINCONSOLE.DNS_SERVER.TABLE.KEYS.SERVERS_RATING_RELIABILITY_' + value.toUpperCase();
    return i18n.has(key) ? i18n.t(key) : value;
}

const localZonesSummary = computed(() => {
    const zones = Array.isArray(cacheInfo.value?.localZones) ? cacheInfo.value.localZones : [];
    let hits = 0;
    let errors = 0;
    zones.forEach((zone: Record<string, any>) => {
        hits += Number(zone.hits || 0);
        errors += Number(zone.errors || 0);
    });
    return { zones: zones.length, hits, errors, hasData: zones.length > 0 && hits + errors > 0 };
});

function goToLocalZones(): void {
    ctx.router.goToState('dnslocalzones');
}

onMounted(() => {
    loading.value = true;
    Promise.all([
        loadStatus(true),
        loadConfiguration(),
        loadNetworkConfiguration(),
        loadCacheInfo()
    ]).finally(() => {
        loading.value = false;
    });
});
</script>

<template>
    <div class="settings-child-view settings-dns-status">
        <HelpIcon template="app/components/dns/status/help-dns-status.template.html" />
        <div class="config-frame">
            <label class="settings-switch-row">
                <input v-model="dnsSwitch" type="checkbox" :disabled="loading" @change="dnsStatusFlagChanged">
                <span>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.SWITCH_LABEL') }}</span>
            </label>
            <p v-if="dnsSwitch" class="settings-info-text settings-dns-status-bypass-hint">
                {{ i18n.t('ADMINCONSOLE.DNS_STATUS.BYPASS_HINT') }}
            </p>
        </div>
        <template v-if="dnsSwitch">
            <div class="config-frame">
                <h4>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.TITLE') }}</h4>
                <div class="settings-field">
                    <label class="settings-radio-single">
                        <input v-model="configuration.selectedDnsMode" type="radio" value="dhcp" :disabled="!isAutoMode"
                               @change="saveDnsConfiguration">
                        <span>
                            <span>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_STANDARD') }}</span>
                            <button v-if="!isAutoMode" type="button" class="settings-link-button" @click="defaultMore = !defaultMore">
                                {{ i18n.t(defaultMore ? 'ADMINCONSOLE.DNS_STATUS.ACTION.LESS' : 'ADMINCONSOLE.DNS_STATUS.ACTION.MORE') }}
                            </button>
                            <span v-if="defaultMore && !isAutoMode" class="settings-radio-text">
                                {{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_STANDARD_NOT_AVAILABLE') }}
                            </span>
                            <span v-if="defaultMore && isAutoMode && isDefaultGatewayDefined()" class="settings-radio-text">
                                {{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_STANDARD_FORWARD', { name: gatewayIp }) }}
                                {{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_STANDARD_DISCLAIMER') }}
                            </span>
                            <span v-if="defaultMore && isAutoMode && !isDefaultGatewayDefined()" class="settings-radio-text">
                                {{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_STANDARD_NO_GATEWAY') }}
                            </span>
                        </span>
                    </label>
                    <label class="settings-radio-single">
                        <input v-model="configuration.selectedDnsMode" type="radio" value="tor" @change="saveDnsConfiguration">
                        <span>
                            <span>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_TOR') }}</span>
                            <button type="button" class="settings-link-button" @click="torMore = !torMore">
                                {{ i18n.t(torMore ? 'ADMINCONSOLE.DNS_STATUS.ACTION.LESS' : 'ADMINCONSOLE.DNS_STATUS.ACTION.MORE') }}
                            </button>
                            <span v-if="torMore" class="settings-radio-text">
                                {{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_TOR_FORWARD') }}
                                {{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_TOR_DISCLAIMER') }}
                            </span>
                        </span>
                    </label>
                    <label class="settings-radio-single">
                        <input v-model="configuration.selectedDnsMode" type="radio" value="secure" @change="dnsModeChanged">
                        <span>
                            <span>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_DNSSEC_PLAIN') }}</span>
                            <button type="button" class="settings-link-button" :disabled="configuration.selectedDnsMode !== 'secure'" @click="goToServerList('dnssecserver')">
                                {{ i18n.t('ADMINCONSOLE.DNS_STATUS.ACTION.GO_DNSSEC') }}
                            </button>
                        </span>
                    </label>
                    <label class="settings-radio-single">
                        <input v-model="configuration.selectedDnsMode" type="radio" value="dot" @change="dnsModeChanged">
                        <span>
                            <span>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_DOT') }}</span>
                            <button type="button" class="settings-link-button" :disabled="configuration.selectedDnsMode !== 'dot'" @click="goToServerList('dnsdotserver')">
                                {{ i18n.t('ADMINCONSOLE.DNS_STATUS.ACTION.GO_DOT') }}
                            </button>
                        </span>
                    </label>
                    <label class="settings-radio-single">
                        <input v-model="configuration.selectedDnsMode" type="radio" value="doh" @change="dnsModeChanged">
                        <span>
                            <span>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_DOH') }}</span>
                            <button type="button" class="settings-link-button" :disabled="configuration.selectedDnsMode !== 'doh'" @click="goToServerList('dnsdohserver')">
                                {{ i18n.t('ADMINCONSOLE.DNS_STATUS.ACTION.GO_DOH') }}
                            </button>
                        </span>
                    </label>
                    <div v-if="configuration.selectedDnsMode === 'dot' || configuration.selectedDnsMode === 'doh'" class="settings-dns-status-dnssec">
                        <label class="settings-checkbox">
                            <input v-model="configuration.secureDns.validateDnssec" type="checkbox" :disabled="savingDns" @change="saveDnsConfiguration">
                            <span>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.VALIDATE_DNSSEC') }}</span>
                        </label>
                    </div>
                    <p v-if="isSecureMode" class="settings-info-text settings-dns-status-secure-note">
                        {{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.SECURE_NOTE') }}
                    </p>
                    <label class="settings-radio-single">
                        <input v-model="configuration.selectedDnsMode" type="radio" value="custom" @change="saveDnsConfiguration">
                        <span>
                            <span>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.MODE_CUSTOM_LIST') }}</span>
                            <button type="button" class="settings-link-button" :disabled="configuration.selectedDnsMode !== 'custom'" @click="goToCustomList">
                                {{ i18n.t('ADMINCONSOLE.DNS_STATUS.ACTION.GO_CUSTOM') }}
                            </button>
                        </span>
                    </label>
                </div>
            </div>
            <div v-if="isSecureMode" class="config-frame settings-dns-status-summary">
                <h4>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.SUMMARY.TITLE') }}</h4>
                <div class="settings-definition-grid">
                    <div class="settings-label-value">
                        <span class="settings-muted">{{ i18n.t('ADMINCONSOLE.DNS_STATUS.EDIT_DNS_MODE.SECURE_TRANSPORT') }}</span>
                        <span class="settings-value">{{ i18n.t(transportLabelKey) }}</span>
                    </div>
                    <div class="settings-label-value">
                        <span class="settings-muted">{{ i18n.t('ADMINCONSOLE.DNS_STATUS.SUMMARY.DNSSEC_VALIDATION') }}</span>
                        <span class="settings-value">
                            {{ i18n.t(dnssecValidationEnabled ? 'ADMINCONSOLE.DNS_STATUS.SUMMARY.ENABLED' : 'ADMINCONSOLE.DNS_STATUS.SUMMARY.DISABLED') }}
                        </span>
                    </div>
                </div>
            </div>
            <div class="config-frame settings-dns-cache">
                <div class="settings-config-header">
                    <h4>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.TITLE') }}</h4>
                </div>
                <span>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.LABEL_EMPTY_CACHE') }}</span>
                <div class="settings-inline-actions settings-dns-cache-actions">
                    <button type="button" class="eb-button eb-button-secondary" :disabled="flushingCache" @click="flushCache">
                        {{ i18n.t('ADMINCONSOLE.DNS_STATUS.ACTION.EMPTY_CACHE') }}
                    </button>
                    <button type="button" class="settings-link-button dns-cache-open-resolver"
                            aria-controls="dns-cache-resolver-stats" @click="focusResolverStats">
                        {{ i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.OPEN_RESOLVER_STATS') }}
                    </button>
                    <button type="button" class="settings-link-button dns-cache-open-local-zones" @click="goToLocalZones">
                        {{ i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.OPEN_LOCAL_ZONES') }}
                    </button>
                </div>
                <div class="settings-definition-grid settings-dns-cache-grid">
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.HITS') }}</span>
                        <span class="settings-value dns-cache-hits">{{ hasCacheLookups ? cacheHits : i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.NO_DATA') }}</span>
                    </div>
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.MISSES') }}</span>
                        <span class="settings-value dns-cache-misses">{{ hasCacheLookups ? cacheMisses : i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.NO_DATA') }}</span>
                    </div>
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.HIT_RATE') }}</span>
                        <span class="settings-value dns-cache-hit-rate">{{ hitRateText || i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.NO_DATA') }}</span>
                    </div>
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.WINDOW') }}</span>
                        <span class="settings-value dns-cache-window">{{ cacheWindowText || i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.NO_DATA') }}</span>
                    </div>
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.LAST_FLUSH') }}</span>
                        <span class="settings-value dns-cache-last-flush">{{ lastConfirmedFlushText || i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.NO_DATA') }}</span>
                    </div>
                    <div class="settings-label-value">
                        <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.RESTARTS') }}</span>
                        <span class="settings-value dns-cache-restarts">
                            {{ i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.RESTARTS_VALUE', {
                                count: restartsCount,
                                last: lastRestartText || i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.NO_DATA')
                            }) }}
                        </span>
                    </div>
                </div>
                <div id="dns-cache-resolver-stats" ref="resolverStatsSection" class="settings-dns-cache-section settings-dns-cache-resolver">
                    <h5 ref="resolverStatsHeading" class="dns-cache-resolver-heading" tabindex="-1">{{ i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.RESOLVER_STATS') }}</h5>
                    <div class="settings-definition-grid">
                        <div class="settings-label-value">
                            <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.RESPONSE_TIMES') }}</span>
                            <span class="settings-value dns-cache-resolver-response">
                                {{ resolverSummary && resolverSummary.median !== null
                                    ? resolverSummary.median + ' ' + i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.TIME_UNIT')
                                    : i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.NO_DATA') }}
                            </span>
                        </div>
                        <div class="settings-label-value">
                            <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.RELIABILITY') }}</span>
                            <span class="settings-value dns-cache-resolver-reliability">
                                {{ resolverSummary && resolverSummary.reliability
                                    ? reliabilityLabel(resolverSummary.reliability)
                                    : i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.NO_DATA') }}
                            </span>
                        </div>
                        <div class="settings-label-value">
                            <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.ERRORS') }}</span>
                            <span class="settings-value dns-cache-resolver-errors">
                                {{ resolverSummary ? resolverSummary.errors : i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.NO_DATA') }}
                            </span>
                        </div>
                        <div class="settings-label-value">
                            <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.TIMEOUTS') }}</span>
                            <span class="settings-value dns-cache-resolver-timeouts">
                                {{ resolverSummary ? resolverSummary.timeouts : i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.NO_DATA') }}
                            </span>
                        </div>
                    </div>
                </div>
                <div class="settings-dns-cache-section settings-dns-cache-local-zones">
                    <h5>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.LOCAL_ZONES') }}</h5>
                    <p v-if="localZonesSummary.hasData" class="settings-muted">
                        {{ i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.LOCAL_ZONES_VALUE', {
                            zones: localZonesSummary.zones,
                            hits: localZonesSummary.hits,
                            errors: localZonesSummary.errors
                        }) }}
                    </p>
                    <p v-else class="settings-muted">{{ i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.NO_DATA') }}</p>
                </div>
                <div class="settings-dns-cache-section settings-dns-cache-upstream">
                    <h5>{{ i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.UPSTREAM') }}</h5>
                    <p v-if="resolverSummary" class="settings-muted settings-dns-cache-upstream-value">
                        {{ i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.UPSTREAM_VALUE', {
                            count: resolverSummary.count,
                            valid: resolverSummary.valid
                        }) }}
                    </p>
                    <p v-else class="settings-muted">{{ i18n.t('ADMINCONSOLE.DNS_STATUS.CACHE.NO_DATA') }}</p>
                </div>
            </div>
        </template>
    </div>
</template>
