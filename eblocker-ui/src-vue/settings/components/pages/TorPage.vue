<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import type { TorCountry } from '../../types';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const torCountries = ref<TorCountry[]>([]);
const selectedTorCountries = ref<string[]>([]);
const torMode = ref<'AUTO' | 'MAN'>('AUTO');
const tableData = ref<Array<TorCountry & { _checked?: boolean }>>([]);
const searchTerm = ref('');
const editMode = ref(false);

const filteredTableData = computed(() => {
    const term = searchTerm.value.trim().toLowerCase();
    if (!term) {
        return tableData.value;
    }
    return tableData.value.filter((entry) => entry.name.toLowerCase().includes(term));
});

function getCountryByCode(code: string): TorCountry | undefined {
    const matches = torCountries.value.filter((entry) => entry.code === code);
    return matches.length >= 1 ? matches[0] : undefined;
}

function setTorMode(): void {
    torMode.value = filteredTableData.value.length === 0 ? 'AUTO' : 'MAN';
}

function setTableDataAndTorMode(): void {
    setTableData(selectedTorCountries.value);
    setTorMode();
}

function setTableData(codes: string[]): void {
    const rows: Array<TorCountry & { _checked?: boolean }> = [];
    codes.forEach((code) => {
        const entry = getCountryByCode(code);
        if (entry) {
            rows.push({ ...entry, _checked: false });
        } else {
            ctx.logger.error('Too many country matches for code ' + code);
        }
    });
    tableData.value = rows;
}

function updateTorExitNodes(codes: string[]): Promise<void> {
    return ctx.tor.updateSelectedTorExitNodes(codes).then(() => undefined).catch((response) => {
        ctx.logger.error('Error updating Tor exit nodes ', response);
        ctx.notifications.error('ADMINCONSOLE.DIALOG.EDIT_TOR_COUNTRIES.NOTIFICATION.SAVE_ERROR', response);
        throw response;
    });
}

function torModeChange(): void {
    if (torMode.value === 'MAN') {
        editCountries();
    } else {
        selectedTorCountries.value = [];
        updateTorExitNodes([]).then(() => setTableDataAndTorMode()).catch(() => setTableDataAndTorMode());
    }
}

function editCountries(): void {
    ctx.dialogService.openTorCountries(torCountries.value, selectedTorCountries.value).then((newList) => {
        selectedTorCountries.value = newList;
        setTableDataAndTorMode();
    }).catch(() => {
        setTorMode();
    });
}

function toggleEditMode(): void {
    editMode.value = !editMode.value;
    if (!editMode.value) {
        tableData.value.forEach((entry) => {
            entry._checked = false;
        });
    }
}

function deleteSelected(): void {
    const selected = filteredTableData.value.filter((entry) => entry._checked);
    if (selected.length === 0) {
        return;
    }
    const codes = selected.map((entry) => entry.code);
    selectedTorCountries.value = selectedTorCountries.value.filter((code) => codes.indexOf(code) === -1);
    updateTorExitNodes(selectedTorCountries.value).then(() => {
        editMode.value = false;
        setTableDataAndTorMode();
    }).catch(() => setTableDataAndTorMode());
}

onMounted(() => {
    Promise.all([
        ctx.tor.getAllTorCountries(),
        ctx.tor.getSelectedTorExitNodes()
    ]).then(([countriesResponse, selectedResponse]) => {
        torCountries.value = countriesResponse.data || [];
        selectedTorCountries.value = selectedResponse.data || [];
        setTableDataAndTorMode();
    }).catch(() => setTableDataAndTorMode());
});
</script>

<template>
    <div class="settings-child-view settings-tor-view">
        <HelpIcon template="app/components/ipAnon/tor/help-tor.template.html" />
        <div class="config-frame">
            <div class="settings-field">
                <label class="settings-radio-single">
                    <input v-model="torMode" type="radio" value="AUTO" @change="torModeChange">
                    <span>{{ i18n.t('ADMINCONSOLE.TOR.OPTION.AUTO') }}</span>
                </label>
                <label class="settings-radio-single">
                    <input v-model="torMode" type="radio" value="MAN" @change="torModeChange">
                    <span>{{ i18n.t('ADMINCONSOLE.TOR.OPTION.MAN') }}</span>
                </label>
            </div>
        </div>
        <template v-if="torMode === 'MAN' && tableData.length > 0">
            <div class="settings-action-bar">
                <div class="settings-action-bar-left">
                    <button v-if="!editMode" type="button" class="eb-button eb-button-primary" @click="editCountries">
                        {{ i18n.t('ADMINCONSOLE.TOR.ACTION.ADD_BUTTON') }}
                    </button>
                    <button v-else type="button" class="eb-button eb-button-danger-outline" :disabled="filteredTableData.filter(e => e._checked).length === 0" @click="deleteSelected">
                        {{ i18n.t('ADMINCONSOLE.TOR.ACTION.REMOVE', { num: filteredTableData.filter(e => e._checked).length }) }}
                    </button>
                </div>
                <div class="settings-action-bar-search">
                    <input v-model="searchTerm" class="settings-input settings-input-search" type="search" :placeholder="i18n.t('ADMINCONSOLE.TABLE.SEARCH_LABEL')">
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
                            <th>{{ i18n.t('ADMINCONSOLE.TOR.TABLE.COLUMN.NAME') }}</th>
                        </tr>
                    </thead>
                    <tbody>
                        <tr v-if="filteredTableData.length === 0">
                            <td :colspan="editMode ? 2 : 1" class="settings-empty">{{ i18n.t('ADMINCONSOLE.TOR.TABLE.EMPTY') }}</td>
                        </tr>
                        <tr v-for="entry in filteredTableData" :key="entry.code">
                            <td v-if="editMode" class="settings-col-check">
                                <input v-model="entry._checked" type="checkbox" :aria-label="entry.name">
                            </td>
                            <td>{{ entry.name }}</td>
                        </tr>
                    </tbody>
                </table>
            </div>
        </template>
        <p v-else-if="torMode === 'AUTO'" class="settings-muted">{{ i18n.t('ADMINCONSOLE.TOR.OPTION.AUTO') }}</p>
    </div>
</template>
