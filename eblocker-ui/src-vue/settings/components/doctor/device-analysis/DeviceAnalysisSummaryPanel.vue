<script setup lang="ts">
import { computed, inject } from 'vue';
import { settingsContextKey } from '../../../context';
import {
    DEVICE_ANALYSIS_STAGES,
    formatDiagnosticDateTime,
    formatDiagnosticTime,
    type DeviceAnalysisIssue,
    type DeviceAnalysisSource,
    type DeviceAnalysisSummary
} from '../../../services/diagnosticTools';
import {
    decisionLabelKey,
    formatClockTime,
    markerDisplayLabel,
    sourceReasonLabelKey,
    stageLabelKey
} from './deviceAnalysisFormat';

const props = defineProps<{
    summary: DeviceAnalysisSummary | null;
    markers?: import('../../../services/diagnosticTools').DiagnosticRunMarker[];
    preparing?: boolean;
}>();

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const locale = computed(() => (i18n.locale.value === 'de' ? 'de' : 'en'));

const summarySafe = computed<DeviceAnalysisSummary>(() => props.summary || {});
const countsByStage = computed<Record<string, number>>(() => {
    const counts = summarySafe.value.countsByStage;
    return counts && typeof counts === 'object' ? counts : {};
});
const stageRows = computed(() => {
    const sources = Array.isArray(summarySafe.value.sources) ? summarySafe.value.sources : [];
    const byStage = new Map<string, DeviceAnalysisSource>();
    sources.forEach((source) => {
        if (source && typeof source.stage === 'string') {
            byStage.set(source.stage.toUpperCase(), source);
        }
    });
    return DEVICE_ANALYSIS_STAGES.map((stage) => {
        const source = byStage.get(stage) || null;
        const count = typeof countsByStage.value[stage] === 'number'
            ? countsByStage.value[stage]
            : (source && typeof source.count === 'number' ? source.count : 0);
        const measured = !source || source.status !== 'missing';
        return {
            stage,
            label: stageLabel(stage),
            count,
            measured,
            reason: source && source.status === 'missing' ? reasonLabel(source.reason) : ''
        };
    });
});

function stageLabel(stage: string): string {
    const key = stageLabelKey(stage);
    return key && i18n.has(key) ? i18n.t(key) : stage;
}

function reasonLabel(reason: string | null | undefined): string {
    const key = sourceReasonLabelKey(reason);
    return i18n.has(key) ? i18n.t(key) : String(reason || '');
}

const referenceMarker = computed(() => {
    if (summarySafe.value.referenceMarker) {
        return summarySafe.value.referenceMarker;
    }
    const markers = Array.isArray(props.markers) ? props.markers : (Array.isArray(summarySafe.value.markers) ? summarySafe.value.markers! : []);
    if (summarySafe.value.referenceMarkerId) {
        const found = markers.find((marker) => marker.id === summarySafe.value.referenceMarkerId);
        if (found) {
            return found;
        }
    }
    return markers.find((marker) => marker.reference === true) || markers[0] || null;
});
const referenceMarkerText = computed(() => {
    const marker = referenceMarker.value;
    if (!marker) {
        return i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SUMMARY.NONE');
    }
    const label = markerDisplayLabel(marker, i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.MARKER.DEFAULT_LABEL'));
    const time = formatClockTime(marker.at, locale.value);
    const date = formatDiagnosticDateTime(marker.at, locale.value);
    return time ? label + ' · ' + time + ' (' + date + ')' : label;
});

function issueText(issue: DeviceAnalysisIssue | null | undefined): string {
    if (!issue) {
        return i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SUMMARY.NONE_AFTER_MARKER');
    }
    const stageKey = stageLabelKey(issue.stage);
    const stage = stageKey && i18n.has(stageKey) ? i18n.t(stageKey) : String(issue.stage || '—');
    const parts = [
        formatClockTime(issue.ts, locale.value) || '—',
        stage
    ];
    if (issue.domain) {
        parts.push(issue.domain);
    }
    if (issue.decision) {
        const key = decisionLabelKey(issue.decision);
        parts.push(key && i18n.has(key) ? i18n.t(key) : String(issue.decision));
    }
    if (issue.seq !== undefined && issue.seq !== null) {
        parts.push('#' + issue.seq);
    }
    return parts.join(' · ');
}

const preRollSupported = computed(() => summarySafe.value.preRollSupported === true);
const preRollUnsupported = computed(() => summarySafe.value.preRollSupported === false);
const preRollSeconds = computed(() => (typeof summarySafe.value.preRollSeconds === 'number' && summarySafe.value.preRollSeconds > 0
    ? summarySafe.value.preRollSeconds
    : 120));
const preRollMaxEvents = computed(() => (typeof summarySafe.value.preRollMaxEvents === 'number' && summarySafe.value.preRollMaxEvents > 0
    ? summarySafe.value.preRollMaxEvents
    : 500));
const preRollEventCount = computed(() => (typeof summarySafe.value.preRollEventCount === 'number' ? summarySafe.value.preRollEventCount : null));
const preRollDropped = computed(() => (typeof summarySafe.value.preRollDropped === 'number' ? summarySafe.value.preRollDropped : null));
const expiresText = computed(() => (summarySafe.value.expiresAt
    ? formatDiagnosticDateTime(summarySafe.value.expiresAt, locale.value)
    : ''));
const droppedCount = computed(() => (typeof summarySafe.value.dropped === 'number' ? summarySafe.value.dropped : 0));
const eventCount = computed(() => (typeof summarySafe.value.eventCount === 'number' ? summarySafe.value.eventCount : 0));
</script>

<template>
    <section
        class="config-frame device-analysis-summary"
        aria-labelledby="device-analysis-summary-title"
        data-analysis-summary
    >
        <header class="device-analysis-section-header">
            <h4 id="device-analysis-summary-title">
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SUMMARY.TITLE') }}
            </h4>
        </header>

        <div
            v-if="props.preparing"
            class="settings-info-text"
            role="status"
            data-summary-preparing
        >
            {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SUMMARY.PREPARING') }}
        </div>
        <div
            v-if="!props.preparing && summarySafe.noMeasurement"
            class="settings-warning-banner device-analysis-no-measurement"
            role="note"
            data-summary-no-measurement
        >
            {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.NO_MEASUREMENT') }}
        </div>

        <dl v-if="!props.preparing" class="settings-statistics-dl device-analysis-summary-dl">
            <div class="settings-statistics-dl-item">
                <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SUMMARY.EVENTS') }}</dt>
                <dd data-summary-event-count>{{ eventCount }}</dd>
            </div>
            <div class="settings-statistics-dl-item">
                <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SUMMARY.DROPPED') }}</dt>
                <dd data-summary-dropped>{{ droppedCount }}</dd>
            </div>
            <div class="settings-statistics-dl-item">
                <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SUMMARY.REFERENCE_MARKER') }}</dt>
                <dd data-summary-reference>{{ referenceMarkerText }}</dd>
            </div>
            <div v-if="expiresText" class="settings-statistics-dl-item">
                <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SUMMARY.RETAINED_UNTIL') }}</dt>
                <dd data-summary-expires>{{ expiresText }}</dd>
            </div>
            <div v-if="preRollEventCount !== null" class="settings-statistics-dl-item">
                <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SUMMARY.PRE_ROLL_EVENTS') }}</dt>
                <dd data-summary-preroll-events>{{ preRollEventCount }}</dd>
            </div>
            <div v-if="preRollDropped !== null" class="settings-statistics-dl-item">
                <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SUMMARY.PRE_ROLL_DROPPED') }}</dt>
                <dd data-summary-preroll-dropped>{{ preRollDropped }}</dd>
            </div>
        </dl>

        <template v-if="!props.preparing">
        <p
            v-if="preRollSupported"
            class="settings-info-text device-analysis-preroll-note"
            role="note"
            data-summary-preroll="supported"
        >
            {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.PRE_ROLL_SUMMARY_NOTE', {
                events: preRollEventCount ?? 0,
                dropped: preRollDropped ?? 0,
                seconds: preRollSeconds,
                maxEvents: preRollMaxEvents
            }) }}
        </p>
        <p
            v-else-if="preRollUnsupported"
            class="settings-info-text device-analysis-preroll-note"
            role="note"
            data-summary-preroll="unsupported"
        >
            {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.PRE_ROLL_NOT_SUPPORTED') }}
        </p>

        <div class="settings-table-scroll">
            <table class="settings-table device-analysis-stage-table" data-summary-stage-table>
                <caption class="settings-statistics-sr-only">
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SUMMARY.COUNTS_CAPTION') }}
                </caption>
                <thead>
                    <tr>
                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SUMMARY.COL_STAGE') }}</th>
                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SUMMARY.COL_COUNT') }}</th>
                        <th scope="col">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SUMMARY.COL_STATUS') }}</th>
                    </tr>
                </thead>
                <tbody>
                    <tr
                        v-for="row in stageRows"
                        :key="row.stage"
                        :data-summary-stage="row.stage"
                        :data-summary-stage-status="row.measured ? 'measured' : 'missing'"
                    >
                        <th scope="row">{{ row.label }}</th>
                        <td>{{ row.count }}</td>
                        <td>
                            <span v-if="row.measured" class="doctor-badge doctor-badge-available">
                                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SUMMARY.STATUS_MEASURED') }}
                            </span>
                            <span v-else class="doctor-badge doctor-badge-warning">
                                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.TIMELINE.MISSING_ROW', {
                                    stage: row.label,
                                    reason: row.reason
                                }) }}
                            </span>
                        </td>
                    </tr>
                </tbody>
            </table>
        </div>

        <section class="device-analysis-first-issues" aria-labelledby="device-analysis-first-issues-title">
            <h5 id="device-analysis-first-issues-title">
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SUMMARY.FIRST_ISSUES_TITLE') }}
            </h5>
            <dl class="settings-statistics-dl">
                <div class="settings-statistics-dl-item">
                    <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SUMMARY.FIRST_ISSUE') }}</dt>
                    <dd data-summary-first-issue>{{ issueText(summarySafe.firstIssueAfterMarker) }}</dd>
                </div>
                <div class="settings-statistics-dl-item">
                    <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SUMMARY.FIRST_ERROR') }}</dt>
                    <dd data-summary-first-error>{{ issueText(summarySafe.firstErrorAfterMarker) }}</dd>
                </div>
                <div class="settings-statistics-dl-item">
                    <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SUMMARY.FIRST_BLOCK') }}</dt>
                    <dd data-summary-first-block>{{ issueText(summarySafe.firstBlockAfterMarker) }}</dd>
                </div>
            </dl>
            <p v-if="!referenceMarker" class="settings-info-text" data-summary-no-reference>
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.SUMMARY.FIRST_ISSUES_NEED_MARKER') }}
            </p>
        </section>
        </template>
    </section>
</template>
