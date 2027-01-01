<script setup lang="ts">
import { computed, inject } from 'vue';
import { settingsContextKey } from '../../../context';
import { formatStatisticsNumber } from '../../../services/statisticsFormat';

export interface StatisticsChartSeries {
    key: string;
    label: string;
    values: Array<number | null>;
    color: string;
    dashed?: boolean;
}

const props = defineProps<{
    title: string;
    series: StatisticsChartSeries[];
    xLabels?: string[];
}>();

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const locale = computed(() => i18n.locale.value);

const WIDTH = 600;
const HEIGHT = 180;
const PAD_LEFT = 42;
const PAD_RIGHT = 12;
const PAD_TOP = 12;
const PAD_BOTTOM = 24;

const pointCount = computed(() => props.series.reduce((max, entry) => Math.max(max, entry.values.length), 0));
const maxValue = computed(() => {
    let max = 0;
    props.series.forEach((entry) => {
        entry.values.forEach((value) => {
            if (typeof value === 'number' && Number.isFinite(value) && value > max) {
                max = value;
            }
        });
    });
    return max > 0 ? max : 1;
});
const hasData = computed(() => props.series.some((entry) => entry.values.some((value) => typeof value === 'number' && Number.isFinite(value))));

const plotWidth = WIDTH - PAD_LEFT - PAD_RIGHT;
const plotHeight = HEIGHT - PAD_TOP - PAD_BOTTOM;

function xFor(index: number): number {
    const count = pointCount.value;
    if (count <= 1) {
        return PAD_LEFT + plotWidth / 2;
    }
    return PAD_LEFT + (index / (count - 1)) * plotWidth;
}

function yFor(value: number): number {
    const ratio = Math.max(0, Math.min(1, value / maxValue.value));
    return PAD_TOP + plotHeight - ratio * plotHeight;
}

interface PlottedSegment {
    points: string;
    circles: Array<{ x: number; y: number }>;
}

function segmentsFor(entry: StatisticsChartSeries): PlottedSegment[] {
    const segments: PlottedSegment[] = [];
    let current: Array<{ x: number; y: number }> = [];
    const flush = (): void => {
        if (current.length > 0) {
            segments.push({
                points: current.map((point) => point.x.toFixed(1) + ',' + point.y.toFixed(1)).join(' '),
                circles: current.slice()
            });
        }
        current = [];
    };
    entry.values.forEach((value, index) => {
        if (typeof value === 'number' && Number.isFinite(value)) {
            current.push({ x: xFor(index), y: yFor(value) });
        } else {
            flush();
        }
    });
    flush();
    return segments;
}

const plotted = computed(() => props.series.map((entry) => ({
    ...entry,
    segments: segmentsFor(entry)
})));

const summaryItems = computed(() => props.series.map((entry) => {
    const finite = entry.values.filter((value): value is number => typeof value === 'number' && Number.isFinite(value));
    const total = finite.reduce((sum, value) => sum + value, 0);
    const max = finite.length > 0 ? Math.max(...finite) : 0;
    return {
        key: entry.key,
        label: entry.label,
        text: finite.length === 0
            ? i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.CHART_SUMMARY_EMPTY', { label: entry.label })
            : i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.CHART_SUMMARY_ITEM', {
                label: entry.label,
                total: formatStatisticsNumber(total, locale.value),
                max: formatStatisticsNumber(max, locale.value)
            })
    };
}));
const summaryText = computed(() => summaryItems.value.map((item) => item.text).join('; '));

const firstLabel = computed(() => (props.xLabels && props.xLabels.length > 0 ? props.xLabels[0] : ''));
const lastLabel = computed(() => (props.xLabels && props.xLabels.length > 1 ? props.xLabels[props.xLabels.length - 1] : ''));
const gridValues = computed(() => [maxValue.value, maxValue.value / 2, 0]);
</script>

<template>
    <figure class="settings-statistics-chart">
        <figcaption class="settings-statistics-chart-title">{{ props.title }}</figcaption>
        <p v-if="!hasData" class="settings-statistics-empty settings-statistics-chart-empty">
            {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NO_CHART_POINTS') }}
        </p>
        <template v-else>
            <div class="settings-statistics-chart-canvas">
                <svg
                    :viewBox="`0 0 ${WIDTH} ${HEIGHT}`"
                    role="img"
                    :aria-label="props.title + ': ' + summaryText"
                    preserveAspectRatio="xMidYMid meet"
                    class="settings-statistics-chart-svg"
                >
                    <g class="settings-statistics-chart-grid" aria-hidden="true">
                        <template v-for="(gridValue, index) in gridValues" :key="index">
                            <line
                                :x1="PAD_LEFT"
                                :x2="WIDTH - PAD_RIGHT"
                                :y1="yFor(gridValue)"
                                :y2="yFor(gridValue)"
                            />
                            <text :x="PAD_LEFT - 6" :y="yFor(gridValue) + 4" text-anchor="end">
                                {{ formatStatisticsNumber(gridValue, locale, 1) }}
                            </text>
                        </template>
                    </g>
                    <g
                        v-for="seriesEntry in plotted"
                        :key="seriesEntry.key"
                        :data-chart-series="seriesEntry.key"
                        :class="{ 'is-dashed': seriesEntry.dashed }"
                    >
                        <template v-for="(segment, segmentIndex) in seriesEntry.segments" :key="segmentIndex">
                            <polyline
                                v-if="segment.circles.length > 1"
                                :points="segment.points"
                                fill="none"
                                :stroke="seriesEntry.color"
                                stroke-width="2"
                                :stroke-dasharray="seriesEntry.dashed ? '5 4' : undefined"
                                vector-effect="non-scaling-stroke"
                            />
                            <circle
                                v-for="(point, pointIndex) in segment.circles"
                                :key="pointIndex"
                                :cx="point.x"
                                :cy="point.y"
                                r="2.5"
                                :fill="seriesEntry.color"
                            />
                        </template>
                    </g>
                </svg>
            </div>
            <div v-if="firstLabel || lastLabel" class="settings-statistics-chart-axis" aria-hidden="true">
                <span>{{ firstLabel }}</span>
                <span>{{ lastLabel }}</span>
            </div>
            <ul class="settings-statistics-chart-legend">
                <li v-for="entry in props.series" :key="entry.key">
                    <span class="settings-statistics-chart-swatch" :style="{ backgroundColor: entry.color }" aria-hidden="true"></span>
                    {{ entry.label }}
                </li>
            </ul>
            <p class="settings-statistics-chart-summary">{{ summaryText }}</p>
        </template>
    </figure>
</template>
