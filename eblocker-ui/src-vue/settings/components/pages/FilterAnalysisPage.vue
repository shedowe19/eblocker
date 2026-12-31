<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, reactive, ref } from 'vue';
import { settingsContextKey } from '../../context';
import { formatLocaleDate } from '../../services/utils';
import type { DeviceData } from '../../types';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const devices = ref<Array<DeviceData & { displayName: string }>>([]);
const selectedDevice = ref<DeviceData | undefined>(undefined);
const timeLimitSeconds = ref(300);
const sizeLimitBytes = ref(104857600);
const whatIfMode = ref(false);
const recordedTransactions = ref<Array<Record<string, any>>>([]);
const filteredTableData = ref<Array<Record<string, any>>>([]);
const transactionRecorderInfo = reactive<Record<string, any>>({
    deviceId: undefined,
    timeLimitSeconds: 300,
    sizeLimitBytes: 104857600,
    active: false,
    runningTime: 0,
    gatheredBytes: 0
});
const searchTerm = ref('');
const editMode = ref(false);
const initializing = ref(true);
const updating = ref(false);
const actionSelect = ref('');

const filteredData = computed(() => {
    const term = searchTerm.value.trim().toLowerCase();
    if (!term) {
        return filteredTableData.value;
    }
    return filteredTableData.value.filter((entry) =>
        ['id', 'domain', 'method', 'url', 'decision', 'decider']
            .some((prop) => String(entry[prop] || '').toLowerCase().includes(term)));
});

function updateTable(): void {
    updating.value = true;
    ctx.analysisTool.getAll().then((list) => {
        recordedTransactions.value = list;
        filteredTableData.value = JSON.parse(JSON.stringify(list));
    }).finally(() => {
        updating.value = false;
    });
}

function applyRecorderInfo(info: Record<string, any>): void {
    if (!info) {
        return;
    }
    Object.assign(transactionRecorderInfo, info);
    if (info.active) {
        if (info.deviceId !== undefined) {
            const matchingDevice = devices.value.find((device) => String(device.id) === String(info.deviceId));
            if (matchingDevice) {
                selectedDevice.value = matchingDevice;
            }
        }
        if (typeof info.timeLimitSeconds === 'number' && info.timeLimitSeconds > 0) {
            timeLimitSeconds.value = info.timeLimitSeconds;
        }
        if (typeof info.sizeLimitBytes === 'number' && info.sizeLimitBytes > 0) {
            sizeLimitBytes.value = info.sizeLimitBytes;
        }
    }
}

function start(): void {
    if (!selectedDevice.value) {
        return;
    }
    const request = {
        deviceId: selectedDevice.value.id,
        timeLimitSeconds: timeLimitSeconds.value,
        sizeLimitBytes: sizeLimitBytes.value
    };
    ctx.analysisTool.start(request).then((started) => {
        if (started) {
            transactionRecorderInfo.deviceId = request.deviceId;
            transactionRecorderInfo.timeLimitSeconds = request.timeLimitSeconds;
            transactionRecorderInfo.sizeLimitBytes = request.sizeLimitBytes;
            transactionRecorderInfo.active = true;
        } else {
            // Keep the settings of a recording that is already running unchanged.
            ctx.analysisTool.checkStatus(applyRecorderInfo);
        }
    });
}

function stop(): void {
    ctx.analysisTool.stop().then((stopped) => {
        updateTable();
        transactionRecorderInfo.active = !stopped;
    });
}

function clearTable(): void {
    ctx.dialogService.confirm({
        titleKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_RECORDINGS_CONFIRM.TITLE',
        textKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_RECORDINGS_CONFIRM.TEXT',
        okKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_RECORDINGS_CONFIRM.ACTION.OK',
        cancelKey: 'ADMINCONSOLE.DIALOG.DELETE_ALL_RECORDINGS_CONFIRM.ACTION.CANCEL',
        danger: true
    }).then(() => {
        recordedTransactions.value = [];
        filteredTableData.value = [];
    }).catch(() => undefined);
}

function removeEntry(id: unknown): void {
    recordedTransactions.value = recordedTransactions.value.filter((entry) => entry.id !== id);
    filteredTableData.value = JSON.parse(JSON.stringify(recordedTransactions.value));
}

function downloadCSV(): void {
    ctx.fileDownload.download('/api/adminconsole/recorder/results/csv', 'recordedTransactions.csv').catch(() => undefined);
}

function setWhatIfMode(): void {
    ctx.analysisTool.setWhatIfMode(whatIfMode.value);
}

function formatTimestamp(entry: Record<string, any>): string {
    if (!entry.timestamp) {
        return '';
    }
    const value = typeof entry.timestamp === 'number' && entry.timestamp < 100000000000 ? entry.timestamp * 1000 : entry.timestamp;
    return formatLocaleDate(value, 'ADMINCONSOLE.FILTER_ANALYSIS.DATE_TIME_FORMAT', i18n);
}

function showDetails(entry: Record<string, any>): void {
    let header = '';
    if (entry.headers) {
        Object.keys(entry.headers).forEach((name) => {
            const values = entry.headers[name];
            if (Array.isArray(values)) {
                values.forEach((value) => {
                    header += name + ': ' + value + '\n';
                });
            }
        });
    }
    ctx.dialogService.openAnalysisDetails(entry, header).catch(() => undefined);
}

function analysisAction(): void {
    if (actionSelect.value === 'CLEAR') {
        clearTable();
    } else if (actionSelect.value === 'CVS') {
        downloadCSV();
    }
    actionSelect.value = '';
}

function toggleEditMode(): void {
    editMode.value = !editMode.value;
    if (!editMode.value) {
        filteredTableData.value.forEach((entry) => {
            entry._checked = false;
        });
    }
}

function removeSelected(): void {
    const ids = filteredTableData.value.filter((entry) => entry._checked).map((entry) => entry.id);
    if (ids.length === 0) {
        return;
    }
    ids.forEach((id) => removeEntry(id));
}

onMounted(() => {
    initializing.value = true;
    ctx.device.getAll().then((response) => {
        const list: Array<DeviceData & { displayName: string }> = [];
        (response.data || []).forEach((device) => {
            if (device.name === undefined && (!Array.isArray(device.ipAddresses) || device.ipAddresses.length === 0)) {
                return;
            }
            const displayName = device.name && device.name !== ''
                ? device.name + ' (' + (device.ipAddresses && device.ipAddresses[0]) + ')'
                : (device.ipAddresses && device.ipAddresses[0]) || '';
            if (device.isCurrentDevice) {
                selectedDevice.value = device;
            }
            list.push({ ...device, displayName });
        });
        devices.value = list;
    }).catch(() => undefined).then(() => {
        ctx.analysisTool.activateStatusCheck(applyRecorderInfo);
        initializing.value = false;
    });
    ctx.analysisTool.getWhatIfMode().then((mode) => {
        whatIfMode.value = mode;
    });
});

onBeforeUnmount(() => {
    ctx.analysisTool.deactivateStatusCheck();
    if (whatIfMode.value) {
        whatIfMode.value = false;
        ctx.analysisTool.setWhatIfMode(false);
    }
});

const timeOptions = [60, 300, 600, 1800];
const sizeOptions = [10, 50, 100, 500];
</script>

<template>
    <div class="settings-child-view settings-analysis-view">
        <div class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.TITLE_RECORD') }}</h3>
            <div class="settings-inline-fields">
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.LABEL_SELECT_DEVICE') }}</span>
                    <select v-model="selectedDevice" class="settings-select" :disabled="transactionRecorderInfo.active">
                        <option v-for="device in devices" :key="String(device.id)" :value="device">
                            {{ device.displayName }}{{ device.isCurrentDevice ? i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.LABEL_CURRENT_DEVICE') : '' }}
                        </option>
                    </select>
                </label>
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.LABEL_SELECT_ABORT') }}</span>
                    <select v-model.number="timeLimitSeconds" class="settings-select settings-select-small" :disabled="transactionRecorderInfo.active">
                        <option v-for="seconds in timeOptions" :key="seconds" :value="seconds">{{ seconds / 60 }} {{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.TIME_UNIT_MINUTE') }}</option>
                    </select>
                </label>
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.LABEL_SIZE') }}</span>
                    <select v-model.number="sizeLimitBytes" class="settings-select settings-select-small" :disabled="transactionRecorderInfo.active">
                        <option v-for="mb in sizeOptions" :key="mb" :value="mb * 1048576">{{ mb }} {{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.SIZE_UNIT_MB') }}</option>
                    </select>
                </label>
                <label class="settings-checkbox" :title="i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.TOOLTIP.WHAT_IF_MODE')">
                    <input v-model="whatIfMode" type="checkbox" @change="setWhatIfMode">
                    <span>{{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.SIMULATE_FILTERING_LABEL') }}</span>
                </label>
            </div>
            <div class="settings-inline-actions">
                <button v-if="!transactionRecorderInfo.active" type="button" class="eb-button eb-button-primary" :disabled="initializing || !selectedDevice" @click="start">
                    {{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.ACTION.START_RECORDING') }}
                </button>
                <button v-else type="button" class="eb-button eb-button-danger-outline" @click="stop">
                    {{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.ACTION.STOP_RECORDING') }}
                </button>
                <button type="button" class="eb-button eb-button-secondary" :disabled="updating" @click="updateTable">
                    {{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.ACTION.REFRESH_TABLE') }}
                </button>
                <span v-if="transactionRecorderInfo.active" class="settings-info-text">
                    {{ transactionRecorderInfo.runningTime }}s / {{ transactionRecorderInfo.gatheredBytes }} bytes
                </span>
            </div>
        </div>

        <div class="settings-action-bar">
            <div class="settings-action-bar-left">
                <button v-if="!editMode" type="button" class="eb-button eb-button-danger-outline"
                        :title="i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.LOCAL_CLEAR_HINT')" @click="clearTable">
                    {{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.ACTION.CLEAR_TABLE') }}
                </button>
                <button v-else type="button" class="eb-button eb-button-danger-outline" :disabled="filteredData.filter(e => e._checked).length === 0" @click="removeSelected">
                    {{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.ACTION.REMOVE', { num: filteredData.filter(e => e._checked).length }) }}
                </button>
                <button type="button" class="eb-button eb-button-secondary" @click="downloadCSV">
                    {{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.ACTION.CSV_DOWNLOAD') }}
                </button>
            </div>
            <div class="settings-action-bar-search">
                <label class="sr-only" for="analysis-search">{{ i18n.t('ADMINCONSOLE.TABLE.SEARCH_LABEL') }}</label>
                <input id="analysis-search" v-model="searchTerm" class="settings-input settings-input-search" type="search"
                       :placeholder="i18n.t('ADMINCONSOLE.TABLE.SEARCH_LABEL')">
                <span v-if="searchTerm.trim()" class="settings-search-count" role="status" aria-live="polite">
                    {{ i18n.t('ADMINCONSOLE.TABLE.SEARCH_RESULTS', { shown: filteredData.length, total: filteredTableData.length }) }}
                </span>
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
                        <th>{{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.TABLE.COLUMN.TS') }}</th>
                        <th>{{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.TABLE.COLUMN.DOMAIN') }}</th>
                        <th>{{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.TABLE.COLUMN.METHOD') }}</th>
                        <th>{{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.TABLE.COLUMN.URL') }}</th>
                        <th>{{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.TABLE.COLUMN.DECISION') }}</th>
                        <th>{{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.TABLE.COLUMN.DECIDER') }}</th>
                        <th>{{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.TABLE.COLUMN.HEADERS') }}</th>
                    </tr>
                </thead>
                <tbody>
                    <tr v-if="filteredData.length === 0">
                        <td :colspan="editMode ? 8 : 7" class="settings-empty">{{ i18n.t('ADMINCONSOLE.TABLE.EMPTY') }}</td>
                    </tr>
                    <tr v-for="entry in filteredData" :key="String(entry.id)">
                        <td v-if="editMode" class="settings-col-check">
                            <input v-model="entry._checked" type="checkbox" :aria-label="String(entry.id)">
                        </td>
                        <td>{{ formatTimestamp(entry) }}</td>
                        <td>{{ entry.domain }}</td>
                        <td>{{ entry.method }}</td>
                        <td>{{ entry.url }}</td>
                        <td>{{ entry.decision }}</td>
                        <td>{{ entry.decider }}</td>
                        <td>
                            <button type="button" class="settings-link-button" @click="showDetails(entry)">
                                {{ i18n.t('ADMINCONSOLE.FILTER_ANALYSIS.TABLE.DETAILS') }}
                            </button>
                        </td>
                    </tr>
                </tbody>
            </table>
        </div>
    </div>
</template>
