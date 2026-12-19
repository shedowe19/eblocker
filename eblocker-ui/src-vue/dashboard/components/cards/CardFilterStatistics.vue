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
import { inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { dashboardContextKey } from '../../context';
import DashboardCard from '../DashboardCard.vue';
import CardFilterStatisticsDiagram from './CardFilterStatisticsDiagram.vue';

const props = defineProps<{ cardId: string }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

const chartRanges = [
    { numberOfBins: 31, binSizeMinutes: 2, label: 'LAST_HOUR' },
    { numberOfBins: 25, binSizeMinutes: 60, label: 'DAY' },
    { numberOfBins: 31, binSizeMinutes: 360, label: 'WEEK' }
];
const statsSelectedTabIndex = ref(0);
const filterMode = ref<string | undefined>(undefined);
let updateTimer: ReturnType<typeof setInterval> | undefined;
let scrollTimer: ReturnType<typeof setTimeout> | undefined;

function checkConfigChange(): void {
    void ctx.deviceService.getDevice().then((response) => {
        const mode = response.data?.filterMode;
        if (mode !== filterMode.value) {
            filterMode.value = mode;
        }
    }).catch(() => undefined);
}

onMounted(() => {
    checkConfigChange();
    updateTimer = setInterval(checkConfigChange, 2000);
    ctx.dataService.registerComponentAsServiceListener('DNS_STATISTICS', 'DeviceService');
    scrollTimer = setTimeout(() => {
        scrollTimer = undefined;
        ctx.cards.scrollToCard('DNS_STATISTICS');
    }, 300);
});

onBeforeUnmount(() => {
    if (updateTimer !== undefined) {
        clearInterval(updateTimer);
    }
    if (scrollTimer !== undefined) {
        clearTimeout(scrollTimer);
    }
    ctx.dataService.unregisterComponentAsServiceListener('DNS_STATISTICS', 'DeviceService');
});
</script>

<template>
    <DashboardCard
        icon="/img/icons/baseline-insert_chart_outlined.svg"
        :card-title="t('DNS_STATISTICS.CARD.TITLE')"
        :card-id="cardId"
        tooltip="DNS_STATISTICS.CARD.TOOLTIP"
    >
        <template #content>
            <div class="filter-statistics-card">
                <div class="statistics-tabs" role="tablist">
                    <button
                        v-for="(range, index) in chartRanges"
                        :key="range.label"
                        type="button"
                        role="tab"
                        class="statistics-tab"
                        :class="{ active: statsSelectedTabIndex === index }"
                        :aria-selected="statsSelectedTabIndex === index ? 'true' : 'false'"
                        @click="statsSelectedTabIndex = index"
                    >{{ t('DNS_STATISTICS.CARD.CHART.LABELS.' + range.label) }}</button>
                </div>
                <div class="statistics-tab-body" role="tabpanel">
                    <CardFilterStatisticsDiagram
                        v-if="chartRanges[statsSelectedTabIndex]"
                        :key="statsSelectedTabIndex"
                        :bin-size-minutes="chartRanges[statsSelectedTabIndex].binSizeMinutes"
                        :number-of-bins="chartRanges[statsSelectedTabIndex].numberOfBins"
                    />
                </div>
            </div>
        </template>
    </DashboardCard>
</template>
