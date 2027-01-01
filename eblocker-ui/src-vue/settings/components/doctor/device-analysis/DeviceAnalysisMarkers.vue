<script setup lang="ts">
import { computed, inject, ref } from 'vue';
import { settingsContextKey } from '../../../context';
import type { DiagnosticRunMarker } from '../../../services/diagnosticTools';
import { formatDiagnosticDateTime } from '../../../services/diagnosticTools';
import { formatClockTime, markerDisplayLabel } from './deviceAnalysisFormat';

const props = defineProps<{
    markers: DiagnosticRunMarker[];
    referenceMarkerId?: string | null;
    focusMarkerId?: string | null;
    active: boolean;
    busy?: boolean;
    errorKey?: string | null;
}>();

const emit = defineEmits<{
    (e: 'add', payload: { at?: string; label?: string }): void;
    (e: 'rename', markerId: string, label: string): void;
    (e: 'remove', markerId: string): void;
    (e: 'reference', markerId: string): void;
    (e: 'focus', markerId: string): void;
}>();

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const locale = computed(() => (i18n.locale.value === 'de' ? 'de' : 'en'));

const addAt = ref('');
const addLabel = ref('');
const addFormError = ref('');
const editingId = ref<string | null>(null);
const editLabel = ref('');

const sortedMarkers = computed<DiagnosticRunMarker[]>(() => {
    const list = Array.isArray(props.markers) ? props.markers.slice() : [];
    return list.sort((a, b) => {
        const aAt = a.at ? Date.parse(a.at) : Number.NaN;
        const bAt = b.at ? Date.parse(b.at) : Number.NaN;
        const aVal = Number.isNaN(aAt) ? Number.MAX_SAFE_INTEGER : aAt;
        const bVal = Number.isNaN(bAt) ? Number.MAX_SAFE_INTEGER : bAt;
        if (aVal !== bVal) {
            return aVal - bVal;
        }
        return String(a.id).localeCompare(String(b.id));
    });
});

const playbackLabel = computed(() => i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.MARKER.DEFAULT_LABEL'));

function labelFor(marker: DiagnosticRunMarker): string {
    return markerDisplayLabel(marker, playbackLabel.value);
}

function isReference(marker: DiagnosticRunMarker): boolean {
    if (typeof marker.reference === 'boolean') {
        return marker.reference;
    }
    return !!props.referenceMarkerId && marker.id === props.referenceMarkerId;
}

function markerTime(marker: DiagnosticRunMarker): string {
    const clock = formatClockTime(marker.at, locale.value);
    return clock || '—';
}

function markerDateTime(marker: DiagnosticRunMarker): string {
    return formatDiagnosticDateTime(marker.at, locale.value);
}

function markPlaybackStart(): void {
    if (props.busy === true) {
        return;
    }
    addFormError.value = '';
    emit('add', {});
}

function submitRetroactive(): void {
    if (props.busy === true) {
        return;
    }
    addFormError.value = '';
    let at: string | undefined;
    if (addAt.value.trim().length > 0) {
        const parsed = new Date(addAt.value);
        if (Number.isNaN(parsed.getTime())) {
            addFormError.value = 'ADMINCONSOLE.DIAGNOSTICS.ERRORS.INVALID_MARKER';
            return;
        }
        at = parsed.toISOString();
    }
    const payload: { at?: string; label?: string } = {};
    if (at) {
        payload.at = at;
    }
    if (addLabel.value.trim().length > 0) {
        payload.label = addLabel.value.trim();
    }
    emit('add', payload);
    addAt.value = '';
    addLabel.value = '';
}

function startRename(marker: DiagnosticRunMarker): void {
    editingId.value = marker.id;
    editLabel.value = typeof marker.label === 'string' ? marker.label : '';
}

function cancelRename(): void {
    editingId.value = null;
    editLabel.value = '';
}

function saveRename(markerId: string): void {
    emit('rename', markerId, editLabel.value.trim());
    editingId.value = null;
    editLabel.value = '';
}

function removeMarker(markerId: string): void {
    if (editingId.value === markerId) {
        cancelRename();
    }
    emit('remove', markerId);
}
</script>

<template>
    <section
        class="config-frame device-analysis-markers"
        aria-labelledby="device-analysis-markers-title"
        data-analysis-markers
    >
        <header class="device-analysis-section-header">
            <h4 id="device-analysis-markers-title">
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.MARKER.TITLE') }}
            </h4>
            <p class="settings-info-text">
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.MARKER.HELP') }}
            </p>
        </header>

        <div class="device-analysis-marker-primary">
            <button
                type="button"
                class="eb-button eb-button-primary device-analysis-mark-playback"
                :disabled="props.busy === true || !props.active"
                data-marker-playback
                @click="markPlaybackStart"
            >
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.MARKER.MARK_PLAYBACK') }}
            </button>
            <p v-if="!props.active" class="settings-info-text" data-marker-inactive-hint>
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.MARKER.INACTIVE_HINT') }}
            </p>
        </div>

        <form
            class="device-analysis-marker-add-form"
            novalidate
            :aria-label="i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.MARKER.ADD_ARIA')"
            data-marker-add-form
            @submit.prevent="submitRetroactive"
        >
            <label class="settings-field" for="device-analysis-marker-at">
                <span class="settings-field-label">
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.MARKER.ADD_TIME_LABEL') }}
                </span>
                <input
                    id="device-analysis-marker-at"
                    v-model="addAt"
                    class="settings-input"
                    type="datetime-local"
                    step="1"
                    :disabled="props.busy === true"
                    data-marker-at-input
                >
            </label>
            <label class="settings-field" for="device-analysis-marker-label">
                <span class="settings-field-label">
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.MARKER.ADD_LABEL_LABEL') }}
                </span>
                <input
                    id="device-analysis-marker-label"
                    v-model="addLabel"
                    class="settings-input"
                    type="text"
                    maxlength="200"
                    autocomplete="off"
                    :disabled="props.busy === true"
                    data-marker-label-input
                >
            </label>
            <div class="settings-inline-actions">
                <button
                    type="submit"
                    class="eb-button eb-button-secondary"
                    :disabled="props.busy === true"
                    data-marker-add
                >
                    {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.MARKER.ADD_BUTTON') }}
                </button>
            </div>
            <p v-if="addFormError" class="settings-field-error" role="alert" data-marker-form-error>
                {{ i18n.t(addFormError) }}
            </p>
        </form>

        <p
            v-if="props.errorKey"
            class="settings-field-error"
            role="alert"
            data-marker-error
        >
            {{ i18n.t(props.errorKey) }}
        </p>

        <p v-if="sortedMarkers.length === 0" class="settings-empty" data-marker-empty>
            {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.MARKER.EMPTY') }}
        </p>
        <ul v-else class="device-analysis-marker-list" data-marker-list>
            <li
                v-for="marker in sortedMarkers"
                :key="marker.id"
                class="device-analysis-marker-row"
                :class="{ 'is-reference': isReference(marker), 'is-focus': props.focusMarkerId === marker.id }"
                :data-marker-id="marker.id"
                :data-marker-reference="isReference(marker) ? 'true' : 'false'"
            >
                <div class="device-analysis-marker-main">
                    <span class="device-analysis-marker-time" :title="markerDateTime(marker)">
                        {{ markerTime(marker) }}
                    </span>
                    <template v-if="editingId === marker.id">
                        <label class="settings-field device-analysis-marker-rename" :for="'marker-rename-' + marker.id">
                            <span class="settings-field-label">
                                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.MARKER.RENAME_LABEL') }}
                            </span>
                            <input
                                :id="'marker-rename-' + marker.id"
                                v-model="editLabel"
                                class="settings-input"
                                type="text"
                                maxlength="200"
                                autocomplete="off"
                                :data-marker-rename-input="marker.id"
                            >
                        </label>
                        <div class="settings-inline-actions">
                            <button
                                type="button"
                                class="eb-button eb-button-primary"
                                :disabled="props.busy === true"
                                :data-marker-rename-save="marker.id"
                                @click="saveRename(marker.id)"
                            >
                                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.MARKER.SAVE') }}
                            </button>
                            <button
                                type="button"
                                class="eb-button eb-button-secondary"
                                :data-marker-rename-cancel="marker.id"
                                @click="cancelRename"
                            >
                                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.MARKER.CANCEL') }}
                            </button>
                        </div>
                    </template>
                    <template v-else>
                        <span class="device-analysis-marker-label" :data-marker-label="marker.id">
                            {{ labelFor(marker) }}
                        </span>
                        <span
                            v-if="isReference(marker)"
                            class="doctor-badge doctor-badge-available"
                            data-marker-reference-badge
                        >
                            {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.MARKER.REFERENCE_BADGE') }}
                        </span>
                    </template>
                </div>
                <div v-if="editingId !== marker.id" class="settings-inline-actions device-analysis-marker-actions">
                    <button
                        type="button"
                        class="settings-orange-link"
                        :disabled="props.busy === true"
                        :data-marker-focus="marker.id"
                        @click="emit('focus', marker.id)"
                    >
                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.MARKER.FOCUS') }}
                    </button>
                    <button
                        v-if="!isReference(marker)"
                        type="button"
                        class="settings-orange-link"
                        :disabled="props.busy === true"
                        :data-marker-set-reference="marker.id"
                        @click="emit('reference', marker.id)"
                    >
                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.MARKER.SET_REFERENCE') }}
                    </button>
                    <button
                        type="button"
                        class="settings-orange-link"
                        :disabled="props.busy === true"
                        :data-marker-rename="marker.id"
                        @click="startRename(marker)"
                    >
                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.MARKER.RENAME') }}
                    </button>
                    <button
                        type="button"
                        class="settings-orange-link"
                        :disabled="props.busy === true"
                        :data-marker-remove="marker.id"
                        @click="removeMarker(marker.id)"
                    >
                        {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.DEVICE_ANALYSIS.MARKER.REMOVE') }}
                    </button>
                </div>
            </li>
        </ul>
    </section>
</template>
