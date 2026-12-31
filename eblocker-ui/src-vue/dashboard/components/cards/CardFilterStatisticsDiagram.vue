<!--
  Copyright 2026 eBlocker Open Source GmbH

  Licensed under the EUPL, Version 1.2 or - as soon they will be
  approved by the European Commission - subsequent versions of the EUPL
  (the "License"); You may not use this work except in compliance with
  the License. You may obtain a copy of the License at:

    https://joinup.ec.europa.eu/page/eupl-text-11-12

  Unless required by applicable law or agreed to in writing, software
  distributed under the License is distributed on an "AS IS" BASIS,
  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
  implied. See the License for the specific language governing
  permissions and limitations under the License.
-->
<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { dashboardContextKey } from '../../context';
import { EVENTS } from '../../services/EventBus';
import type { StatisticsBin, StatisticsResponse } from '../../types';
import { formatDateLocal } from '../../utils/format';
import ChartLine from './ChartLine.vue';
import ChartPie from './ChartPie.vue';

const props = defineProps<{
    binSizeMinutes: number;
    numberOfBins: number;
}>();

const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const reasons = ['TRACKERS', 'ADS', 'CUSTOM'];
// Series colors are chosen to keep at least 3:1 contrast against both the
// light card surface (#ffffff) and the dark card surface (#1b2027).
const colorsByReason: Record<string, string> = {
    ADS: '#9b59b6',
    CUSTOM: '#1e9b92',
    TRACKERS: '#1f8fd0'
};

const retrievedStatistics = ref<StatisticsResponse>({
    bins: [],
    summary: { end: 0, blockedQueriesByReason: {} }
});
const selectedBin = ref<StatisticsBin | undefined>(undefined);
let unsubDeviceSelected: (() => void) | undefined;

const lineColors = computed(() => {
    const map: Record<string, string> = {};
    reasons.forEach((reason) => {
        map[reason] = colorsByReason[reason];
    });
    return map;
});

const labelFormat = computed(() => {
    const diagramWidth = props.numberOfBins * props.binSizeMinutes;
    if (diagramWidth >= 60 * 24 * 15) {
        return t('DNS_STATISTICS.CARD.CHART.L18N.LONG');
    }
    if (diagramWidth >= 60 * 36) {
        return t('DNS_STATISTICS.CARD.CHART.L18N.MIDDLE');
    }
    return t('DNS_STATISTICS.CARD.CHART.L18N.SHORT');
});

const chart = computed(() => {
    const bins = retrievedStatistics.value.bins || [];
    const language = ctx.settings.locale().language || 'en';
    const labels = bins.map((bin) => formatDateLocal(bin.end * 1000, labelFormat.value, language));
    const series = reasons.map((reason) => t('DNS_STATISTICS.CARD.CHART.SERIES.' + reason));
    const data = reasons.map((reason) => bins.map((bin) => {
        const map = bin.blockedQueriesByReason || {};
        return map[reason] || 0;
    }));
    return {
        labels,
        series,
        data,
        colors: reasons.map((reason) => colorsByReason[reason])
    };
});

const currentBin = computed<StatisticsBin>(() => {
    return selectedBin.value || retrievedStatistics.value.summary ||
        { end: 0, blockedQueriesByReason: {} };
});

const displayBin = computed(() => {
    const bin = currentBin.value;
    const map = bin.blockedQueriesByReason || {};
    const blockedAds = map.ADS || 0;
    const blockedTrackers = map.TRACKERS || 0;
    const blockedCustom = map.CUSTOM || 0;
    return {
        blockedAds,
        blockedTrackers,
        blockedCustom,
        blockedQueries: blockedAds + blockedTrackers + blockedCustom
    };
});

const pie = computed(() => {
    const bin = currentBin.value;
    const map = bin.blockedQueriesByReason || {};
    const values = reasons.map((reason) => map[reason] || 0);
    const sum = values.reduce((total, value) => total + value, 0);
    const data = values.map((value) => sum > 0 ? Number((value / sum * 100).toFixed(2)) : 0);
    return {
        data,
        labels: reasons.map((reason) => t('DNS_STATISTICS.CARD.CHART.SERIES.' + reason)),
        colors: reasons.map((reason) => colorsByReason[reason])
    };
});

function chartClick(index: number): void {
    const bins = retrievedStatistics.value.bins || [];
    const bin = index >= 0 && index < bins.length ? bins[index] : retrievedStatistics.value.summary;
    if (bin) {
        selectedBin.value = bin;
    }
    if (bin) {
        // reactivity already recalculates the display bin and pie chart
    }
}

async function loadData(): Promise<void> {
    const device = ctx.deviceSelector.getSelectedDevice();
    if (!device) {
        return;
    }
    try {
        const response = await ctx.filterStatistics.getStatistics(
            device.id,
            props.numberOfBins,
            props.binSizeMinutes
        );
        retrievedStatistics.value = response || {
            bins: [],
            summary: { end: 0, blockedQueriesByReason: {} }
        };
        selectedBin.value = undefined;
    } catch (e) {
        // service already logs
    }
}

onMounted(() => {
    void loadData();
    unsubDeviceSelected = ctx.events.on(EVENTS.DEVICE_SELECTED, () => { void loadData(); });
});

onBeforeUnmount(() => {
    if (unsubDeviceSelected) {
        unsubDeviceSelected();
    }
});
</script>

<template>
    <div class="filter-statistics-diagram">
        <div class="line-chart-container">
            <ChartLine
                :labels="chart.labels"
                :series="chart.series"
                :data="chart.data"
                :colors="chart.colors"
                :aria-label="t('APP.CHART.LINE')"
                @select="chartClick"
            />
        </div>

        <div class="pie-chart-container">
            <ChartPie
                :data="pie.data"
                :labels="pie.labels"
                :colors="pie.colors"
                :aria-label="t('APP.CHART.PIE')"
            />
        </div>

        <div class="statistics-legend">
            <div class="legend-colors">
                <div>&nbsp;</div>
                <div :style="{ backgroundColor: lineColors.TRACKERS }">&nbsp;</div>
                <div :style="{ backgroundColor: lineColors.ADS }">&nbsp;</div>
                <div :style="{ backgroundColor: lineColors.CUSTOM }">&nbsp;</div>
            </div>
            <div class="legend-labels">
                <div>{{ t('DNS_STATISTICS.CARD.BIN.QUERIES.BLOCKED_TOTAL') }}</div>
                <div>{{ t('DNS_STATISTICS.CARD.BIN.QUERIES.BLOCKED_TRACKERS') }}</div>
                <div>{{ t('DNS_STATISTICS.CARD.BIN.QUERIES.BLOCKED_ADS') }}</div>
                <div>{{ t('DNS_STATISTICS.CARD.BIN.QUERIES.BLOCKED_CUSTOM') }}</div>
            </div>
            <div class="legend-values">
                <div>{{ displayBin.blockedQueries }}</div>
                <div>{{ displayBin.blockedTrackers }}</div>
                <div>{{ displayBin.blockedAds }}</div>
                <div>{{ displayBin.blockedCustom }}</div>
            </div>
        </div>
    </div>
</template>
