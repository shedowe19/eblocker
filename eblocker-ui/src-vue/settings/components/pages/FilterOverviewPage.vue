<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, nextTick, onMounted, reactive, ref } from 'vue';
import { settingsContextKey } from '../../context';
import { BLOCKER_CATEGORY, BLOCKER_TYPE } from '../../services/filters';
import {
    filterCategoryQuery,
    filterCategoryTranslationKey,
    filterListJumpQuery,
    normalizeBlockerListId,
    normalizeFilterCategory,
    normalizeFilterType,
    readRouteQuery
} from '../../services/ruleJump';
import type { BlockerData, DeviceData } from '../../types';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const domainTableData = ref<Array<Record<string, any>>>([]);
const patternTableData = ref<Array<Record<string, any>>>([]);
const devices = ref<DeviceData[]>([]);
const dnsEnabled = ref(false);
const sslEnabled = ref(false);
const numberOfBlockedAds = ref<number | string>('-');
const numberOfBlockedTrackers = ref<number | string>('-');
const numberOfBlockedMalwareReqs = ref<number | string>('-');
const numberOfBlockedPatternAds = ref<number | string>('-');
const numberOfBlockedPatternTrackers = ref<number | string>('-');
const numberOfBlockedPatternMalwareReqs = ref<number | string>('-');
const numberOfBlockedPatternContentReqs = ref<number | string>('-');

interface OverviewDeepLink {
    active: boolean;
    loading: boolean;
    listId: string;
    q: string;
    highlight: string;
    term: string;
    matched: BlockerData | null;
    row: Record<string, any> | null;
    missing: boolean;
    invalid: boolean;
    error: boolean;
}

const deepLink = reactive<OverviewDeepLink>({
    active: false,
    loading: false,
    listId: '',
    q: '',
    highlight: '',
    term: '',
    matched: null,
    row: null,
    missing: false,
    invalid: false,
    error: false
});

const visibleDomainRows = computed(() => {
    if (deepLink.active && deepLink.row) {
        return deepLink.row.type === BLOCKER_TYPE.DOMAIN ? [deepLink.row] : [];
    }
    return domainTableData.value;
});

const visiblePatternRows = computed(() => {
    if (deepLink.active && deepLink.row) {
        return deepLink.row.type === BLOCKER_TYPE.PATTERN ? [deepLink.row] : [];
    }
    return patternTableData.value;
});

function blockerDisplayName(entry: BlockerData | null | undefined): string {
    if (!entry) {
        return '';
    }
    const name = entry.name;
    if (name && typeof name === 'object') {
        const lang = i18n.locale.value;
        const localized = name[lang] || name.en
            || Object.keys(name).map((key) => name[key]).find((value) => typeof value === 'string' && value.length > 0);
        if (typeof localized === 'string' && localized.length > 0) {
            return localized;
        }
    } else if (typeof name === 'string' && name.length > 0) {
        return name;
    }
    return i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.DEEPLINK.NAME_FALLBACK', { id: entry.id ?? '' });
}

function isDeepLinkRow(row: Record<string, any>): boolean {
    return deepLink.active && !!deepLink.row
        && row.type === deepLink.row.type && row.category === deepLink.row.category;
}

function activeDeepLinkQuery(list: BlockerData | null | undefined): Record<string, string> | null {
    if (!deepLink.active || !list) {
        return null;
    }
    return filterListJumpQuery({
        listId: deepLink.listId,
        highlight: deepLink.highlight || deepLink.term,
        q: deepLink.q || deepLink.term,
        type: list.type,
        category: list.category
    });
}

function deepLinkQueryForRow(row: Record<string, any> | null | undefined): Record<string, string> | null {
    if (!deepLink.active || !row || !deepLink.row) {
        return null;
    }
    if (row.type !== deepLink.row.type || row.category !== deepLink.row.category) {
        return null;
    }
    return activeDeepLinkQuery(deepLink.matched);
}

function synthesizedEntryForList(list: BlockerData): Record<string, any> {
    return {
        type: normalizeFilterType(list.type),
        category: normalizeFilterCategory(list.category),
        name: filterCategoryTranslationKey(list.type, list.category) || blockerDisplayName(list)
    };
}

function scrollToDeepLinkRow(row: Record<string, any>): void {
    if (typeof document === 'undefined') {
        return;
    }
    const element = document.querySelector(`[data-filter-row="${row.type}:${row.category}"]`) as HTMLElement | null;
    if (element && typeof element.scrollIntoView === 'function') {
        element.scrollIntoView({ block: 'center' });
    }
}

async function resolveDeepLink(): Promise<void> {
    const query = readRouteQuery(ctx.router);
    const listId = normalizeBlockerListId(query.listId);
    if (listId === '') {
        return;
    }
    deepLink.active = true;
    deepLink.loading = true;
    deepLink.listId = listId;
    deepLink.q = (query.q || '').trim();
    deepLink.highlight = (query.highlight || '').trim();
    deepLink.term = deepLink.highlight || deepLink.q;
    deepLink.matched = null;
    deepLink.row = null;
    deepLink.missing = false;
    deepLink.invalid = false;
    deepLink.error = false;
    try {
        const response = await ctx.blockers.getBlockers(true, { params: { includeContent: 'false' } });
        const list = (Array.isArray(response?.data) ? response.data : [])
            .find((entry) => String(entry.id) === listId);
        if (!list) {
            deepLink.missing = true;
            return;
        }
        if (!filterCategoryQuery(list.type, list.category)) {
            deepLink.invalid = true;
            return;
        }
        const row = [...domainTableData.value, ...patternTableData.value]
            .find((entry) => String(entry.type) === String(list.type)
                && String(entry.category) === String(list.category)) || null;
        deepLink.matched = list;
        deepLink.row = row;
        if (row) {
            await nextTick();
            scrollToDeepLinkRow(row);
        }
    } catch (error) {
        deepLink.error = true;
    } finally {
        deepLink.loading = false;
    }
}

function openDeepLinkDetails(): void {
    if (!deepLink.active || !deepLink.matched) {
        return;
    }
    if (deepLink.row) {
        openBlocker(deepLink.row);
        return;
    }
    const query = activeDeepLinkQuery(deepLink.matched);
    if (!query) {
        return;
    }
    ctx.router.goToState('filterdetails', {
        entry: synthesizedEntryForList(deepLink.matched),
        query
    });
}

function getDnsStatistics(): void {
    ctx.dnsStatistics.getTotalStatistics('dns').then((response: any) => {
        const blocked = response && response.summary && response.summary.blockedQueriesByReason;
        if (blocked) {
            numberOfBlockedAds.value = blocked.ADS || '-';
            numberOfBlockedTrackers.value = blocked.TRACKERS || '-';
            numberOfBlockedMalwareReqs.value = blocked.MALWARE || '-';
        }
    }).catch(() => undefined);
}

function getPatternStatistics(): void {
    ctx.dnsStatistics.getTotalStatistics('pattern').then((response: any) => {
        const blocked = response && response.summary && response.summary.blockedQueriesByReason;
        if (blocked) {
            numberOfBlockedPatternAds.value = blocked.ADS || '-';
            numberOfBlockedPatternTrackers.value = blocked.TRACKERS || '-';
            numberOfBlockedPatternMalwareReqs.value = blocked.MALWARE || '-';
            numberOfBlockedPatternContentReqs.value = blocked.CONTENT || '-';
        }
    }).catch(() => undefined);
}

interface BlockerStatus {
    names: Record<string, any>;
    counter: Record<string, any>;
}

function getBlockerDeviceStatus(deviceList: DeviceData[]): BlockerStatus {
    const names: Record<string, any> = {
        PLUG_AND_PLAY: { ADS: [], TRACKERS: [] },
        ADVANCED: [],
        NONE: [],
        MALWARE_PATTERN: [],
        MALWARE_DOMAIN: [],
        CONTENT: []
    };
    const counter: Record<string, any> = {
        PLUG_AND_PLAY: { ADS: 0, TRACKERS: 0 },
        ADVANCED: 0,
        NONE: 0,
        MALWARE_PATTERN: 0,
        MALWARE_DOMAIN: 0,
        CONTENT: 0
    };
    deviceList.forEach((device) => {
        if (!device.isEblocker && !device.isGateway && (device.enabled || device.paused)) {
            if (device.filterMode === 'PLUG_AND_PLAY') {
                if (device.filterAdsEnabled) {
                    names.PLUG_AND_PLAY.ADS.push(device);
                    counter.PLUG_AND_PLAY.ADS++;
                }
                if (device.filterTrackersEnabled) {
                    names.PLUG_AND_PLAY.TRACKERS.push(device);
                    counter.PLUG_AND_PLAY.TRACKERS++;
                }
                if (device.malwareFilterEnabled) {
                    names.MALWARE_DOMAIN.push(device);
                    counter.MALWARE_DOMAIN++;
                }
            } else if (device.filterMode === 'AUTOMATIC') {
                if (!sslEnabled.value || !device.sslEnabled) {
                    if (device.filterAdsEnabled) {
                        names.PLUG_AND_PLAY.ADS.push(device);
                        counter.PLUG_AND_PLAY.ADS++;
                    }
                    if (device.filterTrackersEnabled) {
                        names.PLUG_AND_PLAY.TRACKERS.push(device);
                        counter.PLUG_AND_PLAY.TRACKERS++;
                    }
                    if (device.malwareFilterEnabled) {
                        names.MALWARE_DOMAIN.push(device);
                        counter.MALWARE_DOMAIN++;
                    }
                } else {
                    names.ADVANCED.push(device);
                    counter.ADVANCED++;
                    if (device.malwareFilterEnabled) {
                        names.MALWARE_PATTERN.push(device);
                        counter.MALWARE_PATTERN++;
                    }
                    names.CONTENT.push(device);
                    counter.CONTENT++;
                }
            } else if (device.filterMode === 'ADVANCED') {
                names.ADVANCED.push(device);
                counter.ADVANCED++;
                if (device.malwareFilterEnabled) {
                    names.MALWARE_PATTERN.push(device);
                    counter.MALWARE_PATTERN++;
                }
                names.CONTENT.push(device);
                counter.CONTENT++;
            }
        }
    });
    return { names, counter };
}

function sslDisabledDevices(deviceList: DeviceData[]): DeviceData[] {
    return deviceList.filter((device) => !device.sslEnabled && device.filterMode === 'ADVANCED' &&
        !device.isEblocker && !device.isGateway && (device.enabled || device.paused));
}

function buildDomainTable(deviceList: DeviceData[]): Array<Record<string, any>> {
    const status = getBlockerDeviceStatus(deviceList);
    return [
        {
            id: 1,
            name: 'ADMINCONSOLE.FILTER_OVERVIEW.FILTER.DOMAIN_ADS',
            type: BLOCKER_TYPE.DOMAIN,
            category: BLOCKER_CATEGORY.ADS,
            usedBy: status.counter.PLUG_AND_PLAY.ADS,
            devices: status.names.PLUG_AND_PLAY.ADS,
            numBlocked: () => numberOfBlockedAds.value,
            isLicensed: ctx.registration.hasProductKey('PRO'),
            dnsEnabled: dnsEnabled.value,
            needsDns: true,
            helpTemplate: 'app/components/filters/overview/help-filters-plug-and-play.template.html'
        },
        {
            id: 2,
            name: 'ADMINCONSOLE.FILTER_OVERVIEW.FILTER.DOMAIN_TRACKERS',
            type: BLOCKER_TYPE.DOMAIN,
            category: BLOCKER_CATEGORY.TRACKER,
            usedBy: status.counter.PLUG_AND_PLAY.TRACKERS,
            devices: status.names.PLUG_AND_PLAY.TRACKERS,
            numBlocked: () => numberOfBlockedTrackers.value,
            isLicensed: ctx.registration.hasProductKey('PRO'),
            dnsEnabled: dnsEnabled.value,
            needsDns: true,
            helpTemplate: 'app/components/filters/overview/help-filters-plug-and-play.template.html'
        },
        {
            id: 3,
            name: 'ADMINCONSOLE.FILTER_OVERVIEW.FILTER.DOMAIN_MALWARE',
            type: BLOCKER_TYPE.DOMAIN,
            category: BLOCKER_CATEGORY.MALWARE,
            usedBy: status.counter.MALWARE_DOMAIN,
            devices: status.names.MALWARE_DOMAIN,
            numBlocked: () => numberOfBlockedMalwareReqs.value,
            isLicensed: ctx.registration.hasProductKey('PRO'),
            dnsEnabled: dnsEnabled.value,
            needsDns: true,
            helpTemplate: 'app/components/filters/overview/help-filters-malware.template.html'
        }
    ];
}

function buildPatternTable(deviceList: DeviceData[]): Array<Record<string, any>> {
    const status = getBlockerDeviceStatus(deviceList);
    const noSslDevices = sslDisabledDevices(deviceList);
    const sslStatus = noSslDevices.length === 0;
    const base = {
        isLicensed: ctx.registration.hasProductKey('PRO'),
        dnsEnabled: dnsEnabled.value,
        sslStatus,
        sslDisabledDevices: noSslDevices,
        sslGloballyDisabled: !sslEnabled.value,
        needsSsl: true
    };
    return [
        {
            ...base,
            id: 1,
            name: 'ADMINCONSOLE.FILTER_OVERVIEW.FILTER.PATTERN_ADS',
            type: BLOCKER_TYPE.PATTERN,
            category: BLOCKER_CATEGORY.ADS,
            usedBy: status.counter.ADVANCED,
            devices: status.names.ADVANCED,
            numBlocked: () => numberOfBlockedPatternAds.value,
            helpTemplate: 'app/components/filters/overview/help-filters-pattern.template.html'
        },
        {
            ...base,
            id: 2,
            name: 'ADMINCONSOLE.FILTER_OVERVIEW.FILTER.PATTERN_TRACKERS',
            type: BLOCKER_TYPE.PATTERN,
            category: BLOCKER_CATEGORY.TRACKER,
            usedBy: status.counter.ADVANCED,
            devices: status.names.ADVANCED,
            numBlocked: () => numberOfBlockedPatternTrackers.value,
            helpTemplate: 'app/components/filters/overview/help-filters-pattern.template.html'
        },
        {
            ...base,
            id: 3,
            name: 'ADMINCONSOLE.FILTER_OVERVIEW.FILTER.PATTERN_MALWARE',
            type: BLOCKER_TYPE.PATTERN,
            category: BLOCKER_CATEGORY.MALWARE,
            usedBy: status.counter.MALWARE_PATTERN,
            devices: status.names.MALWARE_PATTERN,
            numBlocked: () => numberOfBlockedPatternMalwareReqs.value,
            helpTemplate: 'app/components/filters/overview/help-filters-malware.template.html'
        },
        {
            ...base,
            id: 4,
            name: 'ADMINCONSOLE.FILTER_OVERVIEW.FILTER.PATTERN_CONTENT',
            type: BLOCKER_TYPE.PATTERN,
            category: BLOCKER_CATEGORY.CONTENT,
            usedBy: status.counter.CONTENT,
            devices: status.names.CONTENT,
            numBlocked: () => numberOfBlockedPatternContentReqs.value,
            helpTemplate: 'app/components/filters/overview/help-filters-content.template.html'
        }
    ];
}

function isActive(row: Record<string, any>): boolean {
    return row.usedBy > 0 && (!row.needsDns || dnsEnabled.value) && row.isLicensed;
}

function deviceNames(row: Record<string, any>): string {
    return (row.devices || []).map((device: DeviceData) => device.displayName || device.name || '').join(', ');
}

function statusTitle(row: Record<string, any>): string {
    if (!row.isLicensed) {
        return i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.TOOLTIP.FILTER_UNLICENSED');
    }
    if (row.needsDns && !dnsEnabled.value) {
        return i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.TOOLTIP.DNS_DISABLED');
    }
    if (row.needsSsl && row.sslGloballyDisabled) {
        return i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.TOOLTIP.SSL_DISABLED_GLOBALLY');
    }
    if (row.needsSsl && !row.sslStatus) {
        return i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.TOOLTIP.SSL_DISABLED_DEVICE');
    }
    return i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.TOOLTIP.FILTER_ACTIVE', { num: row.usedBy });
}

function openBlocker(row: Record<string, any>): void {
    const params: Record<string, any> = {
        entry: row,
        getTableData: () => row.type === BLOCKER_TYPE.PATTERN ? patternTableData.value : domainTableData.value
    };
    const query = deepLinkQueryForRow(row) || filterCategoryQuery(row.type, row.category);
    if (query) {
        params.query = query;
    }
    ctx.router.goToState('filterdetails', params);
}

onMounted(async () => {
    getDnsStatistics();
    getPatternStatistics();
    try {
        const [deviceResponse, dnsResponse, sslResponse] = await Promise.all([
            ctx.device.getAll(true),
            ctx.dns.loadDnsStatus(),
            ctx.ssl.getStatus()
        ]);
        devices.value = deviceResponse.data;
        dnsEnabled.value = dnsResponse.data === true;
        sslEnabled.value = sslResponse.data === true;
    } catch (e) {
        // defaults
    }
    domainTableData.value = buildDomainTable(devices.value);
    patternTableData.value = buildPatternTable(devices.value);
    await resolveDeepLink();
});
</script>

<template>
    <div class="settings-child-view settings-filter-overview">
        <HelpIcon template="app/components/filters/overview/help-filters-status.template.html" />
        <section
            v-if="deepLink.active"
            class="settings-filter-deeplink"
            :data-filter-deeplink="deepLink.loading ? 'loading' : (deepLink.error ? 'error' : (deepLink.missing ? 'missing' : (deepLink.invalid ? 'invalid' : (deepLink.matched && !deepLink.row ? 'direct' : 'matched'))))"
            aria-labelledby="filter-overview-deeplink-title"
        >
            <h4 id="filter-overview-deeplink-title">{{ i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.DEEPLINK.TITLE') }}</h4>
            <p v-if="deepLink.loading" class="settings-info-text" role="status">
                <span class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                {{ i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.DEEPLINK.LOADING') }}
            </p>
            <p v-else-if="deepLink.error" class="settings-field-error" role="alert" data-filter-deeplink-error>
                {{ i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.DEEPLINK.LOAD_ERROR') }}
            </p>
            <p v-else-if="deepLink.missing" class="settings-field-error" role="alert" data-filter-deeplink-missing>
                {{ i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.DEEPLINK.MISSING', { id: deepLink.listId }) }}
            </p>
            <p v-else-if="deepLink.invalid" class="settings-field-error" role="alert" data-filter-deeplink-invalid>
                {{ i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.DEEPLINK.INVALID', { id: deepLink.listId }) }}
            </p>
            <template v-else-if="deepLink.matched">
                <p class="settings-info-text" data-filter-deeplink-matched>
                    {{ i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.DEEPLINK.MATCHED', { name: blockerDisplayName(deepLink.matched) }) }}
                </p>
                <p v-if="deepLink.term" class="settings-muted" data-filter-deeplink-term>
                    {{ i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.DEEPLINK.SEARCH_HINT', { term: deepLink.term }) }}
                </p>
                <p v-if="!deepLink.row" class="settings-muted" data-filter-deeplink-direct>
                    {{ i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.DEEPLINK.DIRECT_HINT') }}
                </p>
                <button
                    type="button"
                    class="eb-button eb-button-primary settings-filter-deeplink-open"
                    data-filter-deeplink-open
                    :data-filter-deeplink-mode="deepLink.row ? 'overview' : 'direct'"
                    @click="openDeepLinkDetails"
                >{{ i18n.t(deepLink.row ? 'ADMINCONSOLE.FILTER_OVERVIEW.DEEPLINK.OPEN_DETAILS' : 'ADMINCONSOLE.FILTER_OVERVIEW.DEEPLINK.OPEN_LIST') }}</button>
            </template>
        </section>
        <template v-if="visibleDomainRows.length > 0">
            <h3>{{ i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.TABLE.HEADER.DOMAIN') }}</h3>
            <div class="settings-table-scroll">
                <table class="settings-table settings-filter-table">
                    <thead>
                        <tr>
                            <th>{{ i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.TABLE.COLUMN.STATUS') }}</th>
                            <th>{{ i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.TABLE.COLUMN.FILTER_TYPE') }}</th>
                            <th class="hide-sm">{{ i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.TABLE.COLUMN.DEVICES') }}</th>
                            <th>{{ i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.TABLE.COLUMN.NUM_BLOCKED') }}</th>
                        </tr>
                    </thead>
                    <tbody>
                        <tr
                            v-for="row in visibleDomainRows"
                            :key="row.id"
                            class="settings-clickable-row"
                            :class="{ 'ssl-rule-highlight': isDeepLinkRow(row) }"
                            :data-filter-row="row.type + ':' + row.category"
                            :data-highlighted="isDeepLinkRow(row) ? 'true' : undefined"
                            @click="openBlocker(row)"
                        >
                            <td :title="statusTitle(row)">
                                <span class="settings-status-dot" :class="{ active: isActive(row), warning: row.needsDns && !dnsEnabled }"></span>
                            </td>
                            <td>
                                {{ i18n.t(row.name) }}
                                <HelpIcon :template="row.helpTemplate" />
                            </td>
                            <td class="hide-sm" :title="deviceNames(row)">
                                {{ deviceNames(row) || '-' }}
                            </td>
                            <td>{{ row.numBlocked() }}</td>
                        </tr>
                    </tbody>
                </table>
            </div>
        </template>
        <template v-if="visiblePatternRows.length > 0">
            <h3>{{ i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.TABLE.HEADER.PATTERN') }}</h3>
            <div class="settings-table-scroll">
                <table class="settings-table settings-filter-table">
                    <thead>
                        <tr>
                            <th>{{ i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.TABLE.COLUMN.STATUS') }}</th>
                            <th>{{ i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.TABLE.COLUMN.FILTER_TYPE') }}</th>
                            <th class="hide-sm">{{ i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.TABLE.COLUMN.DEVICES') }}</th>
                            <th>{{ i18n.t('ADMINCONSOLE.FILTER_OVERVIEW.TABLE.COLUMN.NUM_BLOCKED') }}</th>
                        </tr>
                    </thead>
                    <tbody>
                        <tr
                            v-for="row in visiblePatternRows"
                            :key="row.id"
                            class="settings-clickable-row"
                            :class="{ 'ssl-rule-highlight': isDeepLinkRow(row) }"
                            :data-filter-row="row.type + ':' + row.category"
                            :data-highlighted="isDeepLinkRow(row) ? 'true' : undefined"
                            @click="openBlocker(row)"
                        >
                            <td :title="statusTitle(row)">
                                <span class="settings-status-dot" :class="{ active: isActive(row), warning: row.needsSsl && (!row.sslStatus || row.sslGloballyDisabled) }"></span>
                            </td>
                            <td>
                                {{ i18n.t(row.name) }}
                                <HelpIcon :template="row.helpTemplate" />
                            </td>
                            <td class="hide-sm" :title="deviceNames(row)">
                                {{ deviceNames(row) || '-' }}
                            </td>
                            <td>{{ row.numBlocked() }}</td>
                        </tr>
                    </tbody>
                </table>
            </div>
        </template>
    </div>
</template>
