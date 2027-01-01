<script setup lang="ts">
import { computed, inject } from 'vue';
import { settingsContextKey } from '../../../context';
import type { ComparisonDto } from '../../../services/statistics';
import { comparisonStatusKey, formatStatisticsDelta, reasonKey } from '../../../services/statisticsFormat';

const props = defineProps<{
    comparison?: ComparisonDto | null;
    label?: string;
}>();

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

const locale = computed(() => i18n.locale.value);
const status = computed(() => props.comparison?.status || 'unavailable');
const reasonLabel = computed(() => {
    const reason = props.comparison?.reason;
    return reason ? i18n.t(reasonKey(reason) || 'ADMINCONSOLE.DEVELOPER.STATISTICS.REASONS.UNKNOWN') : '';
});
const delta = computed(() => formatStatisticsDelta(props.comparison, locale.value));
</script>

<template>
    <span class="settings-statistics-comparison" :data-comparison-status="status">
        <span v-if="props.label" class="settings-statistics-comparison-label">{{ props.label }}: </span>
        <template v-if="status === 'ok'">
            <span class="settings-statistics-comparison-ok">
                {{ delta.delta }}<template v-if="delta.percent"> ({{ delta.percent }})</template>
            </span>
        </template>
        <template v-else>
            <span class="settings-statistics-comparison-status">{{ i18n.t(comparisonStatusKey(status)) }}</span>
            <span v-if="reasonLabel" class="settings-statistics-comparison-reason"> · {{ reasonLabel }}</span>
        </template>
    </span>
</template>
