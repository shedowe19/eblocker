<script setup lang="ts">
import { computed, inject } from 'vue';
import { settingsContextKey } from '../../../context';
import { reasonKey, statusKey } from '../../../services/statisticsFormat';

const props = defineProps<{
    status?: string | null;
    reason?: string | null;
    subtle?: boolean;
}>();

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

const statusClass = computed(() => {
    switch (props.status) {
        case 'measured':
            return 'is-measured';
        case 'partial':
            return 'is-partial';
        case 'missing':
            return 'is-missing';
        default:
            return 'is-unknown';
    }
});
const label = computed(() => i18n.t(statusKey(props.status)) + (props.reason ? ' · ' + i18n.t(reasonKey(props.reason) || reasonKey('')!) : ''));
</script>

<template>
    <span
        v-if="props.status || props.reason"
        class="settings-statistics-badge"
        :class="[statusClass, { 'is-subtle': props.subtle }]"
        :title="props.reason ? i18n.t(reasonKey(props.reason) || reasonKey('')!) : undefined"
    >
        <span class="settings-statistics-badge-status">{{ i18n.t(statusKey(props.status)) }}</span>
        <span v-if="props.reason" class="settings-statistics-badge-reason">{{ i18n.t(reasonKey(props.reason) || reasonKey('')!) }}</span>
    </span>
</template>
