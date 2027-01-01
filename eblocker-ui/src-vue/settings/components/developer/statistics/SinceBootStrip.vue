<script setup lang="ts">
import { computed, inject } from 'vue';
import { settingsContextKey } from '../../../context';
import type { SinceBootItemDto } from '../../../services/statistics';
import {
    formatStatisticsNumber,
    formatStatisticsTimestamp,
    sinceBootLabelKey,
    sinceBootReferenceKindKey
} from '../../../services/statisticsFormat';
import { formatDeveloperUptime } from '../../../services/developer';
import StatisticsStatusBadge from './StatisticsStatusBadge.vue';

const props = defineProps<{
    items: SinceBootItemDto[];
    timezone?: string;
}>();

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

const visibleItems = computed(() => (Array.isArray(props.items) ? props.items.filter((item) => item && item.id) : []));

function itemLabel(id: string): string {
    const key = sinceBootLabelKey(id);
    return i18n.has(key) ? i18n.t(key) : id;
}

function itemValue(item: SinceBootItemDto): string {
    if (item.value === undefined || item.value === null) {
        return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.NOT_AVAILABLE');
    }
    if (item.id === 'system.uptimeSeconds') {
        const seconds = Number(item.value);
        return Number.isFinite(seconds)
            ? formatDeveloperUptime(seconds)
            : String(item.value);
    }
    if (item.unit === 'timestamp') {
        return formatStatisticsTimestamp(String(item.value), props.timezone, i18n.locale.value, true);
    }
    if (typeof item.value === 'number') {
        return formatStatisticsNumber(item.value, i18n.locale.value);
    }
    return String(item.value);
}

function referenceLabel(item: SinceBootItemDto): string {
    const kind = i18n.t(sinceBootReferenceKindKey(item.referenceKind));
    const time = formatStatisticsTimestamp(item.reference || undefined, props.timezone, i18n.locale.value);
    if (!time) {
        return kind;
    }
    return i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SINCE_BOOT.REFERENCE', { time, kind });
}
</script>

<template>
    <section v-if="visibleItems.length > 0" class="settings-statistics-since-boot" aria-labelledby="statistics-since-boot-title">
        <h4 id="statistics-since-boot-title">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SINCE_BOOT.TITLE') }}</h4>
        <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.SINCE_BOOT.HINT') }}</p>
        <div class="settings-statistics-since-boot-grid">
            <div
                v-for="item in visibleItems"
                :key="item.id"
                class="settings-statistics-since-boot-item"
                :data-since-boot-id="item.id"
            >
                <div class="settings-statistics-since-boot-label">{{ itemLabel(item.id) }}</div>
                <div class="settings-statistics-since-boot-value">{{ itemValue(item) }}</div>
                <div class="settings-statistics-since-boot-reference">{{ referenceLabel(item) }}</div>
                <StatisticsStatusBadge :status="item.status" :reason="item.reason" subtle />
            </div>
        </div>
    </section>
</template>
