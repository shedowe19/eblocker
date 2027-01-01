<script setup lang="ts">
import { computed, inject } from 'vue';
import { settingsContextKey } from '../../../context';
import type {
    DeviceAnalysisEvent,
    DeviceAnalysisOperationGroup,
    DeviceAnalysisRuleResolution,
    DeviceAnalysisSource,
    DeviceAnalysisTimelineEntry,
    DiagnosticRunMarker
} from '../../../services/diagnosticTools';
import {
    availabilityText,
    decisionLabelKey,
    eventInWindow,
    eventSourceText,
    formatClockTime,
    formatClockWindowTime,
    groupOverlapsWindow,
    isOperationGroup,
    isStandaloneEntry,
    markerAtMs,
    markerDisplayLabel,
    resolutionCanLinkList,
    resolutionListId,
    resolutionProfileId,
    resolutionRuleId,
    ruleResolutionTextKey,
    sortSources,
    sortedGroupEvents,
    sourceReasonLabelKey,
    stageLabelKey
} from './deviceAnalysisFormat';
import { openFilterListJump } from '../../../services/ruleJump';

const props = defineProps<{
    timeline: DeviceAnalysisTimelineEntry[];
    sources: DeviceAnalysisSource[];
    markers: DiagnosticRunMarker[];
    referenceMarkerId?: string | null;
    focusMarkerId?: string | null;
    focusMode: 'window' | 'full';
    focusBeforeSec: number;
    focusAfterSec: number;
    active: boolean;
    preparing?: boolean;
    dropped?: number;
    noMeasurement?: boolean;
    noMeasurementKey?: string | null;
}>();

const emit = defineEmits<{
    (e: 'allow', event: DeviceAnalysisEvent): void;
    (e: 'update:focusMode', value: 'window' | 'full'): void;
    (e: 'update:focusBeforeSec', value: number): void;
    (e: 'update:focusAfterSec', value: number): void;
}>();

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const locale = computed(() => (i18n.locale.value === 'de' ? 'de' : 'en'));

const referenceMarker = computed<DiagnosticRunMarker | null>(() => {
    const markers = Array.isArray(props.markers) ? props.markers : [];
    if (props.referenceMarkerId) {
        const byId = markers.find((marker) => marker.id === props.referenceMarkerId);
        if (byId) {
            return byId;
        }
    }
    const flagged = markers.find((marker) => marker.reference === true);
    return flagged || markers[0] || null;
});

const focusMarker = computed<DiagnosticRunMarker | null>(() => {
    const markers = Array.isArray(props.markers) ? props.markers : [];
    if (props.focusMarkerId) {
        const explicit = markers.find((marker) => marker.id === props.focusMarkerId);
        if (explicit) {
            return explicit;
        }
    }
    return referenceMarker.value;
});

const focusCenterMs = computed(() => markerAtMs(focusMarker.value));
const hasWindow = computed(() => props.focusMode === 'window' && focusCenterMs.value !== null);
const windowFromMs = computed(() => (focusCenterMs.value !== null
    ? focusCenterMs.value - Math.max(0, props.focusBeforeSec) * 1000
    : 0));
const windowToMs = computed(() => (focusCenterMs.value !== null
    ? focusCenterMs.value + Math.max(0, props.focusAfterSec) * 1000
    : 0));
const windowFromText = computed(() => (hasWindow.value ? formatClockWindowTime(new Date(windowFromMs.value).toISOString(), locale.value) : ''));
const windowToText = computed(() => (hasWindow.value ? formatClockWindowTime(new Date(windowToMs.value).toISOString(), locale.value) : ''));

const playbackLabel = computed(() => i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.MARKER.DEFAULT_LABEL'));
const focusMarkerLabel = computed(() => (focusMarker.value ? markerDisplayLabel(focusMarker.value, playbackLabel.value) : ''));

const allEntries = computed<DeviceAnalysisTimelineEntry[]>(() => {
    const list = Array.isArray(props.timeline) ? props.timeline.slice() : [];
    return list.filter((entry) => isOperationGroup(entry) || isStandaloneEntry(entry));
});

const visibleEntries = computed<DeviceAnalysisTimelineEntry[]>(() => {
    if (!hasWindow.value) {
        return allEntries.value;
    }
    const from = windowFromMs.value;
    const to = windowToMs.value;
    return allEntries.value.filter((entry) => {
        if (isOperationGroup(entry)) {
            return groupOverlapsWindow(entry, from, to);
        }
        return isStandaloneEntry(entry) && eventInWindow(entry.event, from, to);
    });
});

const hiddenCount = computed(() => allEntries.value.length - visibleEntries.value.length);

const missingSources = computed(() => sortSources(props.sources).filter((source) => source.status === 'missing'));
const measuredSources = computed(() => sortSources(props.sources).filter((source) => source.status !== 'missing'));

function stageLabel(stage: string | null | undefined): string {
    const key = stageLabelKey(stage);
    if (key && i18n.has(key)) {
        return i18n.t(key);
    }
    return stage ? String(stage) : '—';
}

function decisionLabel(decision: string | null | undefined): string {
    if (!decision) {
        return '';
    }
    const key = decisionLabelKey(decision);
    if (key && i18n.has(key)) {
        return i18n.t(key);
    }
    return String(decision);
}

function reasonLabel(reason: string | null | undefined): string {
    const key = sourceReasonLabelKey(reason);
    return i18n.has(key) ? i18n.t(key) : String(reason || '');
}

function missingRowText(source: DeviceAnalysisSource): string {
    const stage = stageLabel(source.stage);
    if (source.reason === 'dropped' && typeof source.count === 'number') {
        return i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.TIMELINE.MISSING_DROPPED_ROW', {
            stage,
            count: source.count
        });
    }
    return i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.TIMELINE.MISSING_ROW', {
        stage,
        reason: reasonLabel(source.reason)
    });
}

function groupTimeRange(group: DeviceAnalysisOperationGroup): string {
    const from = formatClockWindowTime(group.startedAt, locale.value);
    const to = formatClockWindowTime(group.endedAt, locale.value);
    if (!group.startedAt && !group.endedAt) {
        return '—';
    }
    if (from === to) {
        return from;
    }
    return from + ' – ' + to;
}

function groupEvents(group: DeviceAnalysisOperationGroup): DeviceAnalysisEvent[] {
    return sortedGroupEvents(group);
}

function groupStageChips(group: DeviceAnalysisOperationGroup): Array<{ stage: string; count: number; label: string }> {
    const counts = group.stageCounts || {};
    return Object.keys(counts)
        .map((stage) => ({ stage, count: counts[stage], label: stageLabel(stage) }))
        .sort((a, b) => a.label.localeCompare(b.label));
}

function eventTime(event: DeviceAnalysisEvent): string {
    return formatClockTime(event.ts, locale.value, true) || '—';
}

function eventDomain(event: DeviceAnalysisEvent): string {
    return event.domain || event.cname || '—';
}

function eventResolverText(event: DeviceAnalysisEvent): string {
    if (!event.resolver) {
        return '';
    }
    const parts = [event.resolver.id, event.resolver.proto].filter((part) => typeof part === 'string' && part.length > 0);
    return parts.join(' / ');
}

function eventAnswersText(event: DeviceAnalysisEvent): string {
    if (!Array.isArray(event.answers) || event.answers.length === 0) {
        return '';
    }
    return event.answers.join(', ');
}

function eventDetails(event: DeviceAnalysisEvent): string[] {
    const details: string[] = [];
    if (event.qtype) {
        details.push(i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EVENT_QTYPE', { qtype: event.qtype }));
    }
    const resolver = eventResolverText(event);
    if (resolver) {
        details.push(i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EVENT_RESOLVER', { resolver }));
    }
    if (event.cname) {
        details.push(i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EVENT_CNAME', { cname: event.cname }));
    }
    if (typeof event.ipVersion === 'number') {
        details.push('IPv' + event.ipVersion);
    }
    const answers = eventAnswersText(event);
    if (answers) {
        details.push(i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EVENT_ANSWERS', { answers }));
    }
    if (typeof event.port === 'number') {
        details.push(i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EVENT_PORT', { port: event.port }));
    }
    if (event.transport) {
        details.push(i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EVENT_TRANSPORT', { transport: event.transport }));
    }
    if (typeof event.latencyMs === 'number') {
        details.push(i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EVENT_LATENCY', { latency: event.latencyMs }));
    }
    if (event.source) {
        details.push(i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EVENT_SOURCE', {
            source: eventSourceText(event.source, i18n)
        }));
    }
    if (event.availability) {
        details.push(i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EVENT_AVAILABILITY', {
            availability: availabilityText(event.availability, i18n)
        }));
    }
    return details;
}

function resolutionOf(event: DeviceAnalysisEvent): DeviceAnalysisRuleResolution | null {
    return event.ruleResolution || (event.rule ? {
        type: event.rule.type,
        ruleId: event.rule.ruleId,
        listId: event.rule.listId,
        profileId: event.rule.profileId,
        listName: event.rule.listName
    } : null);
}

function resolutionText(resolution: DeviceAnalysisRuleResolution | null): string {
    const key = ruleResolutionTextKey(resolution);
    return key && i18n.has(key) ? i18n.t(key) : '';
}

function resolutionListName(resolution: DeviceAnalysisRuleResolution | null): string {
    const name = resolution && typeof resolution.listName === 'string' ? resolution.listName.trim() : '';
    return name.length > 0 ? name : '';
}

function rulesSummary(event: DeviceAnalysisEvent): string {
    const resolution = resolutionOf(event);
    if (!resolution) {
        return '';
    }
    const parts: string[] = [];
    if (resolution.type) {
        const typeKey = 'ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.RULE.TYPE_' + String(resolution.type).toUpperCase();
        parts.push(i18n.has(typeKey)
            ? i18n.t(typeKey, { type: resolution.type })
            : i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.RULE.TYPE_VALUE', { type: resolution.type }));
    }
    const listName = resolutionListName(resolution);
    if (listName) {
        parts.push(i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.RULE.LIST_NAME', { name: listName }));
    }
    const listId = resolutionListId(resolution);
    if (listId) {
        parts.push(i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.RULE.LIST_ID', { id: listId }));
    }
    const ruleId = resolutionRuleId(resolution);
    if (ruleId) {
        parts.push(i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.RULE.RULE_ID', { id: ruleId }));
    }
    const profileId = resolutionProfileId(resolution);
    if (profileId) {
        parts.push(i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.RULE.PROFILE_ID', { id: profileId }));
    }
    return parts.join(' · ');
}

function canAllow(event: DeviceAnalysisEvent): boolean {
    if (!props.active || !event.domain || typeof event.seq !== 'number') {
        return false;
    }
    if (event.stage === 'FILTER_DECISION' && event.decision === 'blocked') {
        return true;
    }
    return event.stage === 'ABORT' && !!event.decision && event.decision !== 'allowed';
}

function openList(resolution: DeviceAnalysisRuleResolution | null): void {
    if (!resolution || !resolutionCanLinkList(resolution)) {
        return;
    }
    const listId = resolutionListId(resolution);
    if (!listId) {
        return;
    }
    const highlight = resolutionRuleId(resolution);
    openFilterListJump(ctx.router, {
        listId,
        ...(highlight ? { highlight } : {})
    });
}

function setBefore(event: Event): void {
    const value = Number((event.target as HTMLInputElement).value);
    if (Number.isFinite(value)) {
        emit('update:focusBeforeSec', Math.max(0, Math.min(300, Math.round(value))));
    }
}

function setAfter(event: Event): void {
    const value = Number((event.target as HTMLInputElement).value);
    if (Number.isFinite(value)) {
        emit('update:focusAfterSec', Math.max(0, Math.min(300, Math.round(value))));
    }
}

function toggleFull(event: Event): void {
    const checked = (event.target as HTMLInputElement).checked;
    emit('update:focusMode', checked ? 'full' : 'window');
}

function showFull(): void {
    emit('update:focusMode', 'full');
}

function standaloneEvent(entry: DeviceAnalysisTimelineEntry): DeviceAnalysisEvent | null {
    return isStandaloneEntry(entry) ? entry.event : null;
}
</script>

<template>
    <section
        class="config-frame device-analysis-timeline-section"
        aria-labelledby="device-analysis-timeline-title"
        data-analysis-timeline
    >
        <header class="device-analysis-section-header">
            <h4 id="device-analysis-timeline-title">
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.TIMELINE.TITLE') }}
            </h4>
            <p class="settings-info-text">
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.TIMELINE.FACTS_ONLY') }}
            </p>
        </header>

        <div
            v-if="!props.preparing && typeof props.dropped === 'number' && props.dropped > 0"
            class="settings-warning-banner"
            role="note"
            data-timeline-dropped
        >
            {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.TIMELINE.DROPPED', { count: props.dropped }) }}
        </div>

        <ul v-if="!props.preparing && missingSources.length > 0" class="device-analysis-missing-list" data-missing-sources>
            <li
                v-for="source in missingSources"
                :key="'missing-' + String(source.stage)"
                class="device-analysis-missing-row"
                :data-missing-source="source.stage"
            >
                <strong>{{ missingRowText(source) }}</strong>
            </li>
        </ul>
        <ul v-if="!props.preparing && measuredSources.length > 0" class="device-analysis-measured-list" data-measured-sources>
            <li
                v-for="source in measuredSources"
                :key="'measured-' + String(source.stage)"
                class="device-analysis-measured-row"
                :data-measured-source="source.stage"
            >
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.TIMELINE.MEASURED_ROW', {
                    stage: stageLabel(source.stage),
                    count: typeof source.count === 'number' ? source.count : 0
                }) }}
            </li>
        </ul>

        <div class="device-analysis-focus-controls" role="group" :aria-label="i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.TIMELINE.FOCUS_ARIA')">
            <template v-if="focusMarker">
                <span class="settings-info-text" data-timeline-focus-marker>
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.TIMELINE.FOCUS_AROUND', {
                        label: focusMarkerLabel,
                        time: formatClockWindowTime(focusMarker.at, locale)
                    }) }}
                </span>
                <label class="device-analysis-focus-field" for="device-analysis-focus-before">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.TIMELINE.FOCUS_BEFORE') }}</span>
                    <input
                        id="device-analysis-focus-before"
                        class="settings-input device-analysis-focus-input"
                        type="number"
                        min="0"
                        max="300"
                        step="5"
                        :value="props.focusBeforeSec"
                        :disabled="props.focusMode === 'full'"
                        data-timeline-before
                        @change="setBefore"
                    >
                </label>
                <label class="device-analysis-focus-field" for="device-analysis-focus-after">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.TIMELINE.FOCUS_AFTER') }}</span>
                    <input
                        id="device-analysis-focus-after"
                        class="settings-input device-analysis-focus-input"
                        type="number"
                        min="0"
                        max="300"
                        step="5"
                        :value="props.focusAfterSec"
                        :disabled="props.focusMode === 'full'"
                        data-timeline-after
                        @change="setAfter"
                    >
                </label>
                <label class="device-analysis-focus-full" for="device-analysis-focus-full">
                    <input
                        id="device-analysis-focus-full"
                        type="checkbox"
                        :checked="props.focusMode === 'full'"
                        data-timeline-full
                        @change="toggleFull"
                    >
                    <span>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.TIMELINE.SHOW_FULL') }}</span>
                </label>
                <span v-if="hasWindow" class="settings-info-text" data-timeline-window>
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.TIMELINE.WINDOW_RANGE', {
                        from: windowFromText,
                        to: windowToText
                    }) }}
                </span>
            </template>
            <span v-else class="settings-info-text" data-timeline-no-marker>
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.TIMELINE.NO_MARKER_WINDOW') }}
            </span>
        </div>

        <p
            v-if="hiddenCount > 0"
            class="settings-info-text"
            role="status"
            data-timeline-hidden-count
        >
            {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.TIMELINE.HIDDEN_COUNT', { count: hiddenCount }) }}
            <button type="button" class="settings-orange-link" data-timeline-show-full @click="showFull">
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.TIMELINE.SHOW_ALL') }}
            </button>
        </p>

        <div
            v-if="allEntries.length === 0"
            class="settings-empty"
            data-timeline-empty
        >
            {{ props.preparing
                ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.WORKSPACE.PREPARING_EMPTY')
                : (props.noMeasurement
                    ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.NO_MEASUREMENT')
                    : i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.TIMELINE.EMPTY')) }}
        </div>
        <div
            v-else-if="visibleEntries.length === 0"
            class="settings-empty"
            data-timeline-window-empty
        >
            {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.TIMELINE.WINDOW_EMPTY') }}
        </div>
        <ol v-else class="device-analysis-timeline-list" data-timeline-list>
            <li
                v-for="(entry, index) in visibleEntries"
                :key="isOperationGroup(entry) ? (entry.id || 'op-' + index) : 'event-' + String(standaloneEvent(entry)?.seq ?? index)"
                class="device-analysis-timeline-entry"
                :class="isOperationGroup(entry) ? 'is-operation' : 'is-event'"
                :data-timeline-kind="isOperationGroup(entry) ? 'operation' : 'event'"
                :data-operation-id="isOperationGroup(entry) ? entry.id : undefined"
                :data-standalone-stage="standaloneEvent(entry)?.stage"
            >
                <template v-if="isOperationGroup(entry)">
                    <header class="device-analysis-operation-header">
                        <span class="device-analysis-operation-time" data-operation-time>{{ groupTimeRange(entry) }}</span>
                        <strong class="device-analysis-operation-domain" data-operation-domain>{{ entry.domain || '—' }}</strong>
                        <span class="settings-statistics-cell-meta">
                            {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.TIMELINE.OPERATION_COUNTS', {
                                events: typeof entry.eventCount === 'number' ? entry.eventCount : groupEvents(entry).length,
                                stages: Object.keys(entry.stageCounts || {}).length
                            }) }}
                        </span>
                        <span class="device-analysis-stage-chips">
                            <span
                                v-for="chip in groupStageChips(entry)"
                                :key="chip.stage"
                                class="doctor-badge doctor-badge-neutral"
                                :data-stage-chip="chip.stage"
                            >
                                {{ chip.label }}: {{ chip.count }}
                            </span>
                        </span>
                    </header>

                    <dl class="device-analysis-correlation">
                        <div v-if="Array.isArray(entry.cnameChain) && entry.cnameChain.length > 0" class="device-analysis-correlation-row" data-correlation-cname>
                            <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.TIMELINE.CNAME_CHAIN') }}</dt>
                            <dd>
                                <ul>
                                    <li v-for="(cname, cnameIndex) in entry.cnameChain" :key="'cname-' + cnameIndex">
                                        {{ cname.from || '—' }} → {{ cname.to || '—' }}
                                        <span class="settings-statistics-cell-meta">#{{ cname.eventSeq }} · {{ formatClockTime(cname.ts, locale) }}</span>
                                    </li>
                                </ul>
                            </dd>
                        </div>
                        <div v-if="Array.isArray(entry.answers) && entry.answers.length > 0" class="device-analysis-correlation-row" data-correlation-answers>
                            <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.TIMELINE.ANSWERS') }}</dt>
                            <dd>
                                <ul>
                                    <li v-for="(answer, answerIndex) in entry.answers" :key="'answer-' + answerIndex">
                                        <span v-if="answer.ipVersion">IPv{{ answer.ipVersion }}</span>
                                        {{ (answer.answers || []).join(', ') || '—' }}
                                        <span v-if="answer.resolver" class="settings-statistics-cell-meta">
                                            {{ [answer.resolver.id, answer.resolver.proto].filter(Boolean).join(' / ') }}
                                        </span>
                                        <span class="settings-statistics-cell-meta">#{{ answer.eventSeq }} · {{ formatClockTime(answer.ts, locale) }}</span>
                                    </li>
                                </ul>
                            </dd>
                        </div>
                        <div v-if="Array.isArray(entry.connections) && entry.connections.length > 0" class="device-analysis-correlation-row" data-correlation-connections>
                            <dt>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.TIMELINE.CONNECTIONS') }}</dt>
                            <dd>
                                <ul>
                                    <li v-for="(connection, connectionIndex) in entry.connections" :key="'conn-' + connectionIndex">
                                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EVENT_PORT', { port: connection.port ?? '—' }) }}
                                        · {{ connection.transport || '—' }}
                                        <span class="settings-statistics-cell-meta">#{{ connection.eventSeq }} · {{ formatClockTime(connection.ts, locale) }}</span>
                                    </li>
                                </ul>
                            </dd>
                        </div>
                    </dl>

                    <ol class="device-analysis-event-list">
                        <li
                            v-for="event in groupEvents(entry)"
                            :key="'event-' + event.seq"
                            class="device-analysis-event-row"
                            :class="{ 'is-marker': event.stage === 'PLAYBACK_MARKER', 'is-blocked': event.decision === 'blocked' }"
                            :data-timeline-event="event.seq"
                            :data-event-stage="event.stage"
                        >
                            <div class="device-analysis-event-head">
                                <span class="device-analysis-event-time">{{ eventTime(event) }}</span>
                                <span class="doctor-badge doctor-badge-neutral" data-event-stage-label>{{ stageLabel(event.stage) }}</span>
                                <span class="device-analysis-event-domain">{{ eventDomain(event) }}</span>
                                <span v-if="event.decision" class="device-analysis-event-decision" data-event-decision>
                                    {{ decisionLabel(event.decision) }}
                                </span>
                            </div>
                            <div v-if="eventDetails(event).length > 0" class="device-analysis-event-details">
                                <span v-for="(detail, detailIndex) in eventDetails(event)" :key="detailIndex">{{ detail }}</span>
                            </div>
                            <div
                                v-if="resolutionOf(event)"
                                class="device-analysis-event-rule"
                                data-event-rule
                            >
                                <span>{{ rulesSummary(event) || i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.RULE.IDS_ONLY') }}</span>
                                <span
                                    v-if="resolutionText(resolutionOf(event))"
                                    class="device-analysis-rule-state"
                                    data-event-rule-state
                                >
                                    {{ resolutionText(resolutionOf(event)) }}
                                </span>
                                <button
                                    v-if="resolutionCanLinkList(resolutionOf(event))"
                                    type="button"
                                    class="settings-orange-link"
                                    data-rule-list-link
                                    @click="openList(resolutionOf(event))"
                                >
                                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.RULE.OPEN_LIST') }}
                                </button>
                            </div>
                            <div v-if="canAllow(event)" class="device-analysis-event-actions">
                                <button
                                    type="button"
                                    class="eb-button eb-button-secondary"
                                    :data-event-allow="event.seq"
                                    @click="emit('allow', event)"
                                >
                                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.EXCEPTION.FROM_EVENT') }}
                                </button>
                            </div>
                        </li>
                    </ol>
                </template>
                <template v-else>
                    <div class="device-analysis-standalone-event" :data-timeline-event="standaloneEvent(entry)?.seq ?? ''">
                        <span class="device-analysis-event-time">{{ formatClockTime(standaloneEvent(entry)?.ts, locale, true) || '—' }}</span>
                        <span class="doctor-badge doctor-badge-neutral">{{ stageLabel(standaloneEvent(entry)?.stage) }}</span>
                        <span
                            v-if="standaloneEvent(entry)?.stage === 'PLAYBACK_MARKER'"
                            class="device-analysis-marker-flag"
                        >
                            ★ {{ playbackLabel }}
                        </span>
                        <span v-else class="device-analysis-event-domain">
                            {{ standaloneEvent(entry)?.domain || decisionLabel(standaloneEvent(entry)?.decision) || '—' }}
                        </span>
                        <span v-if="standaloneEvent(entry)?.decision" class="settings-statistics-cell-meta">
                            {{ decisionLabel(standaloneEvent(entry)?.decision) }}
                        </span>
                    </div>
                </template>
            </li>
        </ol>
    </section>
</template>
