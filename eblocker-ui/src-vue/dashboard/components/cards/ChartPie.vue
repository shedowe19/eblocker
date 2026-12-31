<!--
  Copyright 2026 eBlocker Open Source GmbH

  Licensed under the EUPL, Version 1.2 or - as soon they will be
  approved by the European Commission - alternatively,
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
    data: number[];
    labels: string[];
    colors: string[];
    width?: number;
    height?: number;
    ariaLabel?: string;
}>(), {
    width: 200,
    height: 64,
    ariaLabel: ''
});

interface Slice {
    path: string;
    color: string;
    label: string;
    value: number;
}

const CX = 32;
const CY = 32;
const R = 28;

const slices = computed<Slice[]>(() => {
    const values = (props.data || []).map((value) => {
        const num = typeof value === 'number' ? value : Number(value);
        return Number.isFinite(num) && num > 0 ? num : 0;
    });
    const total = values.reduce((sum, value) => sum + value, 0);
    if (total <= 0) {
        return [];
    }
    let angle = -Math.PI / 2;
    const result: Slice[] = [];
    values.forEach((value, index) => {
        if (value <= 0) {
            return;
        }
        const fraction = value / total;
        const nextAngle = angle + fraction * Math.PI * 2;
        const x1 = CX + R * Math.cos(angle);
        const y1 = CY + R * Math.sin(angle);
        const x2 = CX + R * Math.cos(nextAngle);
        const y2 = CY + R * Math.sin(nextAngle);
        const largeArc = fraction > 0.5 ? 1 : 0;
        let path: string;
        if (values.filter((v) => v > 0).length === 1) {
            path = `M ${CX} ${CY - R} A ${R} ${R} 0 1 1 ${CX - 0.01} ${CY - R} Z`;
        } else {
            path = `M ${CX} ${CY} L ${x1} ${y1} A ${R} ${R} 0 ${largeArc} 1 ${x2} ${y2} Z`;
        }
        result.push({
            path,
            color: props.colors ? props.colors[index] || '#888' : '#888',
            label: props.labels ? props.labels[index] || '' : '',
            value
        });
        angle = nextAngle;
    });
    return result;
});
</script>

<template>
    <svg
        class="chart-pie-svg"
        :width="width"
        :height="height"
        :viewBox="'0 0 ' + width + ' ' + height"
        role="img"
        :aria-label="ariaLabel"
    >
        <template v-if="slices.length === 0">
            <circle :cx="CX" :cy="CY" :r="R" fill="#e0e0e0"></circle>
        </template>
        <template v-else>
            <path
                v-for="(slice, index) in slices"
                :key="index"
                :d="slice.path"
                :fill="slice.color"
            >
                <title>{{ slice.label }}</title>
            </path>
        </template>
    </svg>
</template>
