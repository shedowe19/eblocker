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
import { computed } from 'vue';

const props = withDefaults(defineProps<{
    labels: string[];
    series: string[];
    data: number[][];
    colors: string[];
    width?: number;
    height?: number;
    ariaLabel?: string;
}>(), {
    width: 400,
    height: 230,
    ariaLabel: ''
});

const emit = defineEmits<{ (e: 'select', index: number): void }>();

const PADDING = { left: 42, right: 12, top: 12, bottom: 34 };

const chartWidth = computed(() => props.width);
const chartHeight = computed(() => props.height);
const plotWidth = computed(() => Math.max(1, chartWidth.value - PADDING.left - PADDING.right));
const plotHeight = computed(() => Math.max(1, chartHeight.value - PADDING.top - PADDING.bottom));
const count = computed(() => props.labels ? props.labels.length : 0);

const maxValue = computed(() => {
    let max = 0;
    (props.data || []).forEach((series) => {
        (series || []).forEach((value) => {
            if (typeof value === 'number' && value > max) {
                max = value;
            }
        });
    });
    if (max <= 0) {
        return 4;
    }
    const magnitude = Math.pow(10, Math.floor(Math.log10(max)));
    return Math.ceil(max / magnitude) * magnitude;
});

const yTicks = computed(() => {
    const ticks: Array<{ value: number; y: number; label: string }> = [];
    const steps = 4;
    for (let i = 0; i <= steps; i++) {
        const value = (maxValue.value / steps) * i;
        const y = PADDING.top + plotHeight.value - (plotHeight.value * value / maxValue.value);
        ticks.push({ value, y, label: formatTick(value) });
    }
    return ticks;
});

function formatTick(value: number): string {
    if (value >= 1000000) {
        return (value / 1000000).toFixed(1) + 'M';
    }
    if (value >= 1000) {
        return (value / 1000).toFixed(1) + 'k';
    }
    return String(Math.round(value));
}

function xForIndex(index: number): number {
    if (count.value <= 1) {
        return PADDING.left + plotWidth.value / 2;
    }
    return PADDING.left + (plotWidth.value * index) / (count.value - 1);
}

function yForValue(value: number): number {
    const clamped = Math.max(0, value || 0);
    return PADDING.top + plotHeight.value - (plotHeight.value * clamped / maxValue.value);
}

const lines = computed(() => {
    const result: Array<{ color: string; points: string; circles: Array<{ x: number; y: number }> }> = [];
    (props.data || []).forEach((values, seriesIndex) => {
        const seriesValues = values || [];
        const points: string[] = [];
        const circles: Array<{ x: number; y: number }> = [];
        for (let i = 0; i < count.value; i++) {
            const x = xForIndex(i);
            const y = yForValue(seriesValues[i] || 0);
            points.push(x + ',' + y);
            circles.push({ x, y });
        }
        result.push({
            color: props.colors ? props.colors[seriesIndex] || '#888' : '#888',
            points: points.join(' '),
            circles
        });
    });
    return result;
});

const xLabels = computed(() => {
    const labels = props.labels || [];
    if (labels.length === 0) {
        return [];
    }
    const maxLabels = 5;
    const step = labels.length <= maxLabels ? 1 : Math.ceil((labels.length - 1) / (maxLabels - 1));
    const result: Array<{ x: number; label: string }> = [];
    for (let i = 0; i < labels.length; i += step) {
        result.push({ x: xForIndex(i), label: labels[i] });
    }
    if (result.length > 0 && result[result.length - 1].x !== xForIndex(labels.length - 1)) {
        result.push({ x: xForIndex(labels.length - 1), label: labels[labels.length - 1] });
    }
    return result;
});
</script>

<template>
    <svg
        class="chart-line-svg"
        :width="chartWidth"
        :height="chartHeight"
        :viewBox="'0 0 ' + chartWidth + ' ' + chartHeight"
        role="img"
        :aria-label="ariaLabel"
    >
        <g class="chart-grid">
            <template v-for="tick in yTicks" :key="tick.value">
                <line :x1="PADDING.left" :y1="tick.y" :x2="chartWidth - PADDING.right" :y2="tick.y"></line>
                <text :x="PADDING.left - 6" :y="tick.y + 4" text-anchor="end">{{ tick.label }}</text>
            </template>
        </g>
        <g class="chart-x-labels">
            <text
                v-for="(item, index) in xLabels"
                :key="index"
                :x="item.x"
                :y="chartHeight - 10"
                text-anchor="middle"
            >{{ item.label }}</text>
        </g>
        <g v-for="(line, lineIndex) in lines" :key="lineIndex" class="chart-series">
            <polyline
                :points="line.points"
                fill="none"
                :stroke="line.color"
                stroke-width="2"
                stroke-linejoin="round"
                stroke-linecap="round"
            ></polyline>
            <circle
                v-for="(circle, pointIndex) in line.circles"
                :key="pointIndex"
                :cx="circle.x"
                :cy="circle.y"
                r="2"
                :fill="line.color"
            ></circle>
        </g>
        <g v-if="series.length > 0" class="chart-series-labels">
            <text
                v-for="(name, index) in series"
                :key="name"
                :x="PADDING.left + 4"
                :y="PADDING.top + 12 + index * 14"
                :fill="colors[index]"
            >{{ name }}</text>
        </g>
        <g class="chart-x-hits">
            <rect
                v-for="(_, index) in labels"
                :key="index"
                :x="count > 1 ? xForIndex(index) - plotWidth / (2 * Math.max(1, count - 1)) : PADDING.left"
                :y="PADDING.top"
                :width="count > 1 ? plotWidth / Math.max(1, count - 1) : plotWidth"
                :height="plotHeight"
                fill="transparent"
                class="chart-hit-area"
                @click="emit('select', index)"
            ></rect>
        </g>
    </svg>
</template>
