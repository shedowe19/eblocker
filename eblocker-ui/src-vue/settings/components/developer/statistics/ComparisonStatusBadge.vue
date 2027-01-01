<script setup lang="ts">
import { computed, inject } from 'vue';
import { settingsContextKey } from '../../../context';
import { comparisonStatusKey, reasonKey } from '../../../services/statisticsFormat';

const props = defineProps<{
    status?: string | null;
    reason?: string | null;
}>();

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const status = computed(() => props.status || 'unavailable');
const reasonLabel = computed(() => props.reason
    ? i18n.t(reasonKey(props.reason) || 'ADMINCONSOLE.DEVELOPER.STATISTICS.REASONS.UNKNOWN')
    : '');
</script>

<template>
    <span class="settings-statistics-comparison" :data-comparison-status="status">
        <span class="settings-statistics-comparison-status">{{ i18n.t(comparisonStatusKey(status)) }}</span>
        <span v-if="reasonLabel" class="settings-statistics-comparison-reason"> · {{ reasonLabel }}</span>
    </span>
</template>
