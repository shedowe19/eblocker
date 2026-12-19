<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { inject, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import { BLOCKER_CATEGORY, BLOCKER_TYPE } from '../../services/filters';
import type { DeviceData } from '../../types';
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
    ctx.router.goToState('filterdetails', {
        entry: row,
        getTableData: () => row.type === BLOCKER_TYPE.PATTERN ? patternTableData.value : domainTableData.value
    });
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
});
</script>

<template>
    <div class="settings-child-view settings-filter-overview">
        <HelpIcon template="app/components/filters/overview/help-filters-status.template.html" />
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
                    <tr v-for="row in domainTableData" :key="row.id" class="settings-clickable-row" @click="openBlocker(row)">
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
                    <tr v-for="row in patternTableData" :key="row.id" class="settings-clickable-row" @click="openBlocker(row)">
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
    </div>
</template>
