<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted } from 'vue';
import { settingsContextKey } from '../../context';
import {
    DiagnosticToolsService,
    formatDiagnosticTime,
    isDeviceAnalysisPreparing,
    isDiagnosticActiveState,
    type DiagnosticRun
} from '../../services/diagnosticTools';
import { useDiagnosticRunsPoller } from './useDiagnosticRunsPoller';
import { doctorRunsLink } from './doctorContext';

const props = defineProps<{
    activeRuns?: DiagnosticRun[];
}>();

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const locale = computed(() => (i18n.locale.value === 'de' ? 'de' : 'en'));

const service = computed<DiagnosticToolsService>(() => {
    const injected = (ctx as unknown as { diagnosticTools?: DiagnosticToolsService }).diagnosticTools;
    return injected || new DiagnosticToolsService(ctx.api, ctx.logger);
});

const external = computed(() => Array.isArray(props.activeRuns));
const poller = external.value
    ? null
    : useDiagnosticRunsPoller(service.value, {
        activeOnly: true,
        limit: 20,
        hideWhenDocumentHidden: true
    });

onMounted(() => {
    poller?.start();
});

onBeforeUnmount(() => {
    poller?.stop();
});

const runs = computed<DiagnosticRun[]>(() => {
    const list = external.value ? (props.activeRuns || []) : (poller ? poller.active.value : []);
    return list.filter((run) => isDiagnosticActiveState(run.state));
});

const firstEndsAt = computed(() => {
    const times = runs.value
        .map((run) => (run.endsAt ? Date.parse(run.endsAt) : Number.NaN))
        .filter((value) => !Number.isNaN(value));
    if (times.length === 0) {
        return '';
    }
    return new Date(Math.min(...times)).toISOString();
});

const indicatorText = computed(() => {
    if (runs.value.length === 0) {
        return '';
    }
    const time = formatDiagnosticTime(firstEndsAt.value, locale.value);
    if (runs.value.length === 1) {
        if (isDeviceAnalysisPreparing(runs.value[0].tool, runs.value[0].state)) {
            return i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.ACTIVE_PREPARING', { time });
        }
        return i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.ACTIVE_RUNS', { time });
    }
    return i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.ACTIVE_RUNS_COUNT', {
        count: runs.value.length,
        time
    });
});

const link = computed(() => doctorRunsLink());
</script>

<template>
    <div
        v-if="runs.length > 0"
        class="doctor-active-indicator"
        role="status"
        aria-live="polite"
        data-doctor-active-indicator
    >
        <span class="doctor-active-dot" aria-hidden="true"></span>
        <span data-doctor-active-text>{{ indicatorText }}</span>
        <a class="settings-orange-link doctor-active-link" :href="link" data-doctor-active-link>
            {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.HEADER.ACTIVE_RUNS_LINK') }}
        </a>
    </div>
</template>
