<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, ref, watch } from 'vue';
import { settingsContextKey } from '../../context';
import { formatLocaleDate } from '../../services/utils';
import { useTableSort } from '../../utils/tableSort';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const events = ref<Array<Record<string, any>>>([]);
const loading = ref(false);
const editMode = ref(false);
const deleteEventsMode = ref<'WEEK' | 'ALL'>('WEEK');
const query = ref('');
const pageSize = ref(15);
const page = ref(1);
type EventSortKey = 'timestamp' | 'message';
const tableSort = useTableSort<EventSortKey>();
const search = computed(() => query.value.trim().toLowerCase());
const matches = computed(() => search.value
    ? events.value.filter((event) => event.searchText.includes(search.value))
    : events.value);
const sortedEvents = computed(() => tableSort.sortRows(matches.value, (event, key) =>
    key === 'timestamp' ? event.sortTimestamp : event.message));
const offset = computed(() => (page.value - 1) * pageSize.value);
const visibleEvents = computed(() => sortedEvents.value.slice(offset.value, offset.value + pageSize.value));
watch([query, pageSize], () => { page.value = 1; });

function mapEvent(event: Record<string, any>): Record<string, any> {
    const timestamp = Number(event.timestamp) * 1000;
    const details = event.eventDetails || {};
    const row = {
        ...event,
        sortTimestamp: Number(event.timestamp) || 0,
        eventDate: formatLocaleDate(timestamp, 'ADMINCONSOLE.EVENTS.DATE_FORMAT', i18n),
        eventTime: formatLocaleDate(timestamp, 'ADMINCONSOLE.EVENTS.TIME_FORMAT', i18n),
        message: i18n.t('ADMINCONSOLE.EVENTS.EVENT.' + event.type, {
            deviceName: details.deviceName,
            ipAddress: details.ipAddress,
            userName: details.userName,
            clientFileName: details.clientFileName
        })
    };
    return { ...row, searchText: [row.eventDate, row.eventTime, row.message].join(' ').toLowerCase() };
}

function reloadEvents(): void {
    if (loading.value) return;
    loading.value = true;
    ctx.events.getEvents().then((response) => {
        events.value = (response.data || []).map(mapEvent);
        page.value = 1;
    }).catch((response) => {
        ctx.logger.error('Could not load events: ', response);
    }).finally(() => {
        loading.value = false;
    });
}

function toggleEditMode(): void {
    editMode.value = !editMode.value;
}

function deleteEvents(): void {
    if (search.value || loading.value || !events.value.length) return;
    const mode = deleteEventsMode.value;
    ctx.dialogService.confirm({
        titleKey: 'ADMINCONSOLE.DIALOG.DELETE_EVENTS_CONFIRM.TITLE',
        textKey: 'ADMINCONSOLE.DIALOG.DELETE_EVENTS_CONFIRM.TEXT.' + mode,
        okKey: 'ADMINCONSOLE.DIALOG.DELETE_EVENTS_CONFIRM.ACTION.OK',
        cancelKey: 'ADMINCONSOLE.DIALOG.DELETE_EVENTS_CONFIRM.ACTION.CANCEL'
    }).then(() => {
        ctx.events.deleteEvents(mode).then(() => {
            ctx.notifications.info('ADMINCONSOLE.EVENTS.NOTIFICATION.' + mode);
            reloadEvents();
        }).catch((response) => {
            ctx.notifications.error('ADMINCONSOLE.EVENTS.NOTIFICATION.ERROR_DELETE', response);
        });
    }).catch(() => undefined);
}

onMounted(reloadEvents);
</script>

<template>
    <div class="settings-child-view settings-events-view">
        <HelpIcon template="app/components/system/events/help-events.template.html" />
        <div class="settings-action-bar">
            <div class="settings-action-bar-left">
                <template v-if="!editMode">
                    <button type="button" class="eb-button eb-button-secondary" :disabled="loading" @click="reloadEvents">
                        {{ i18n.t('ADMINCONSOLE.EVENTS.ACTION.RELOAD') }}
                    </button>
                    <span v-if="loading" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                </template>
                <template v-else>
                    <label class="sr-only" for="events-delete-mode">{{ i18n.t('ADMINCONSOLE.EVENTS.ARIA_REMOVE') }}</label>
                    <select id="events-delete-mode" v-model="deleteEventsMode" class="settings-select settings-select-inline">
                        <option value="WEEK">{{ i18n.t('ADMINCONSOLE.EVENTS.OPTION.WEEK') }}</option>
                        <option value="ALL">{{ i18n.t('ADMINCONSOLE.EVENTS.OPTION.ALL') }}</option>
                    </select>
                    <button type="button" class="eb-button eb-button-danger-outline" :disabled="loading || !!search || !events.length" @click="deleteEvents">
                        {{ i18n.t('ADMINCONSOLE.EVENTS.ACTION.REMOVE') }}
                    </button>
                </template>
            </div>
            <button type="button" class="eb-button eb-button-flat" @click="toggleEditMode">
                {{ i18n.t(editMode ? 'ADMINCONSOLE.TABLE.ACTION.CANCEL' : 'ADMINCONSOLE.TABLE.ACTION.EDIT') }}
            </button>
        </div>
        <p v-if="editMode" class="settings-warning-text settings-events-remove-scope">{{ i18n.t('ADMINCONSOLE.EVENTS.REMOVE_SCOPE') }}</p>
        <div class="events-controls">
            <label>
                {{ i18n.t('ADMINCONSOLE.EVENTS.SEARCH') }}
                <input id="events-search" v-model="query" class="settings-input settings-input-search" type="search"
                       :placeholder="i18n.t('ADMINCONSOLE.TABLE.SEARCH_LABEL')">
            </label>
            <label>
                {{ i18n.t('ADMINCONSOLE.EVENTS.PAGE_SIZE') }}
                <select id="events-page-size" v-model.number="pageSize" class="settings-select settings-select-inline">
                    <option v-for="size in [10, 15, 25, 50, 100]" :key="size" :value="size">{{ size }}</option>
                </select>
            </label>
            <div class="events-pager">
                <button type="button" class="eb-button eb-button-flat" :disabled="page === 1" @click="page--">
                    {{ i18n.t('ADMINCONSOLE.EVENTS.PREV') }}
                </button>
                <span class="events-range" role="status">{{ i18n.t('ADMINCONSOLE.EVENTS.RANGE', {
                    start: sortedEvents.length ? offset + 1 : 0,
                    end: offset + visibleEvents.length,
                    count: sortedEvents.length
                }) }}</span>
                <button type="button" class="eb-button eb-button-flat" :disabled="offset + pageSize >= sortedEvents.length" @click="page++">
                    {{ i18n.t('ADMINCONSOLE.EVENTS.NEXT') }}
                </button>
            </div>
        </div>
        <div class="settings-table-scroll">
            <table class="settings-table">
                <thead>
                    <tr>
                        <th @click.self="tableSort.changeOrder('timestamp')" class="settings-sort-header" :aria-sort="tableSort.ariaSort('timestamp')">
                            <button type="button" class="settings-sort-button" @click="tableSort.changeOrder('timestamp')">
                                {{ i18n.t('ADMINCONSOLE.EVENTS.TABLE.COLUMN.DATE') }}
                                <span class="settings-sort-indicator" aria-hidden="true">{{ tableSort.sortIndicator('timestamp') }}</span>
                            </button>
                        </th>
                        <th @click.self="tableSort.changeOrder('timestamp')" class="settings-sort-header" :aria-sort="tableSort.ariaSort('timestamp')">
                            <button type="button" class="settings-sort-button" @click="tableSort.changeOrder('timestamp')">
                                {{ i18n.t('ADMINCONSOLE.EVENTS.TABLE.COLUMN.TIME') }}
                                <span class="settings-sort-indicator" aria-hidden="true">{{ tableSort.sortIndicator('timestamp') }}</span>
                            </button>
                        </th>
                        <th @click.self="tableSort.changeOrder('message')" class="settings-sort-header" :aria-sort="tableSort.ariaSort('message')">
                            <button type="button" class="settings-sort-button" @click="tableSort.changeOrder('message')">
                                {{ i18n.t('ADMINCONSOLE.EVENTS.TABLE.COLUMN.EVENT') }}
                                <span class="settings-sort-indicator" aria-hidden="true">{{ tableSort.sortIndicator('message') }}</span>
                            </button>
                        </th>
                    </tr>
                </thead>
                <tbody>
                    <tr v-if="!loading && !sortedEvents.length">
                        <td colspan="3" class="settings-empty">
                            {{ i18n.t(events.length ? 'ADMINCONSOLE.EVENTS.NO_MATCH' : 'ADMINCONSOLE.TABLE.EMPTY') }}
                        </td>
                    </tr>
                    <tr v-for="(event, index) in visibleEvents" :key="offset + index">
                        <td>{{ event.eventDate }}</td>
                        <td>{{ event.eventTime }}</td>
                        <td>{{ event.message }}</td>
                    </tr>
                </tbody>
            </table>
        </div>
    </div>
</template>

<style scoped>
.events-controls, .events-pager, .events-controls label {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 8px;
    min-width: 0;
}
.events-controls {
    gap: 12px 20px;
    margin-block: 12px;
}
.events-controls input {
    width: 18rem;
    max-width: 100%;
}
.events-pager {
    margin-inline-start: auto;
}
</style>
