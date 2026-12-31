<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, ref } from 'vue';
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
const searchTerm = ref('');
type EventSortKey = 'timestamp' | 'message';
const tableSort = useTableSort<EventSortKey>();

function mapEvent(event: Record<string, any>): Record<string, any> {
    const timestamp = Number(event.timestamp) * 1000;
    const details = event.eventDetails || {};
    return {
        ...event,
        sortTimestamp: Number(event.timestamp) || 0,
        eventDate: formatLocaleDate(timestamp, 'ADMINCONSOLE.EVENTS.DATE_FORMAT', i18n),
        eventTime: formatLocaleDate(timestamp, 'ADMINCONSOLE.EVENTS.TIME_FORMAT', i18n),
        message: i18n.t('ADMINCONSOLE.EVENTS.EVENT.' + event.type, {
            deviceName: details.deviceName,
            ipAddress: details.ipAddress,
            userName: details.userName,
            clientFileName: details.clientFileName
        }),
        _checked: false
    };
}


const filteredEvents = computed(() => {
    const term = searchTerm.value.trim().toLowerCase();
    if (!term) {
        return events.value;
    }
    return events.value.filter((event) =>
        [event.eventDate, event.eventTime, event.message]
            .some((value) => String(value || '').toLowerCase().includes(term)));
});
const sortedEvents = computed(() => tableSort.sortRows(filteredEvents.value, (event, key) =>
    key === 'timestamp' ? event.sortTimestamp : event.message));

function reloadEvents(): void {
    loading.value = true;
    ctx.events.getEvents().then((response) => {
        events.value = (response.data || []).map(mapEvent);
    }).catch((response) => {
        ctx.logger.error('Could not load events: ', response);
    }).finally(() => {
        loading.value = false;
    });
}

function toggleEditMode(): void {
    editMode.value = !editMode.value;
    if (!editMode.value) {
        events.value.forEach((event) => {
            event._checked = false;
        });
    }
}

function deleteEvents(): void {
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
    <div class="settings-child-view">
        <HelpIcon template="app/components/system/events/help-events.template.html" />
        <div class="settings-action-bar">
            <div class="settings-action-bar-left">
                <template v-if="!editMode">
                    <button type="button" class="eb-button eb-button-secondary" @click="reloadEvents">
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
                    <button type="button" class="eb-button eb-button-danger-outline" :disabled="events.length === 0" @click="deleteEvents">
                        {{ i18n.t('ADMINCONSOLE.EVENTS.ACTION.REMOVE') }}
                    </button>
                </template>
            </div>
            <div class="settings-action-bar-search">
                <label class="sr-only" for="events-search">{{ i18n.t('ADMINCONSOLE.TABLE.SEARCH_LABEL') }}</label>
                <input id="events-search" v-model="searchTerm" class="settings-input settings-input-search" type="search"
                       :placeholder="i18n.t('ADMINCONSOLE.TABLE.SEARCH_LABEL')">
            </div>
            <button type="button" class="eb-button eb-button-flat" @click="toggleEditMode">
                {{ i18n.t(editMode ? 'ADMINCONSOLE.TABLE.ACTION.CANCEL' : 'ADMINCONSOLE.TABLE.ACTION.EDIT') }}
            </button>
        </div>
        <div class="settings-table-scroll">
            <table class="settings-table">
                <thead>
                    <tr>
                        <th v-if="editMode" class="settings-col-check"></th>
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
                    <tr v-if="sortedEvents.length === 0">
                        <td :colspan="editMode ? 4 : 3" class="settings-empty">{{ i18n.t('ADMINCONSOLE.TABLE.EMPTY') }}</td>
                    </tr>
                    <tr v-for="(event, index) in sortedEvents" :key="index">
                        <td v-if="editMode" class="settings-col-check">
                            <input v-model="event._checked" type="checkbox" :aria-label="event.message">
                        </td>
                        <td>{{ event.eventDate }}</td>
                        <td>{{ event.eventTime }}</td>
                        <td>{{ event.message }}</td>
                    </tr>
                </tbody>
            </table>
        </div>
    </div>
</template>
