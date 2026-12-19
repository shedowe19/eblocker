<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { inject, onMounted, reactive, ref } from 'vue';
import { settingsContextKey } from '../../context';
import { formatLocaleDate } from '../../services/utils';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const config = reactive<{ enabled?: boolean; columns: Record<string, boolean> }>({ enabled: true, columns: {} });
const taskRows = ref<Array<Record<string, any>>>([]);
const schedulerRows = ref<Array<Record<string, any>>>([]);
const loading = ref(false);

const taskHeaders = [
    { label: 'ADMINCONSOLE.TASKS.TABLES.TASKS.HEADERS.NAME', _tasksViewKey: 'NAME', sortingKey: 'name' },
    { label: 'ADMINCONSOLE.TASKS.TABLES.TASKS.HEADERS.EXECUTOR', _tasksViewKey: 'EXECUTOR', sortingKey: 'executor' },
    { label: 'ADMINCONSOLE.TASKS.TABLES.TASKS.HEADERS.STATUS', _tasksViewKey: 'STATUS', sortingKey: 'status' },
    { label: 'ADMINCONSOLE.TASKS.TABLES.TASKS.HEADERS.TYPE', _tasksViewKey: 'TYPE', sortingKey: 'type' },
    { label: 'ADMINCONSOLE.TASKS.TABLES.TASKS.HEADERS.EXECUTIONS', _tasksViewKey: 'EXECUTIONS', sortingKey: 'executions' },
    { label: 'ADMINCONSOLE.TASKS.TABLES.TASKS.HEADERS.STARTED', _tasksViewKey: 'STARTED', sortingKey: 'started' },
    { label: 'ADMINCONSOLE.TASKS.TABLES.TASKS.HEADERS.FINISHED', _tasksViewKey: 'FINISHED', sortingKey: 'finished' },
    { label: 'ADMINCONSOLE.TASKS.TABLES.TASKS.HEADERS.RUNTIME.TOTAL', _tasksViewKey: 'TOTAL', sortingKey: 'totalRuntime' },
    { label: 'ADMINCONSOLE.TASKS.TABLES.TASKS.HEADERS.RUNTIME.AVG', _tasksViewKey: 'AVG', sortingKey: 'avgRuntime' },
    { label: 'ADMINCONSOLE.TASKS.TABLES.TASKS.HEADERS.RUNTIME.MIN', _tasksViewKey: 'MIN', sortingKey: 'minRuntime' },
    { label: 'ADMINCONSOLE.TASKS.TABLES.TASKS.HEADERS.RUNTIME.MAX', _tasksViewKey: 'MAX', sortingKey: 'maxRuntime' }
];
const schedulerHeaders = [
    { label: 'ADMINCONSOLE.TASKS.TABLES.SCHEDULERS.HEADERS.NAME', sortingKey: 'name' },
    { label: 'ADMINCONSOLE.TASKS.TABLES.SCHEDULERS.HEADERS.ACTIVE_COUNT', sortingKey: 'activeCount' },
    { label: 'ADMINCONSOLE.TASKS.TABLES.SCHEDULERS.HEADERS.COMPLETED_TASK_COUNT', sortingKey: 'completedTaskCount' },
    { label: 'ADMINCONSOLE.TASKS.TABLES.SCHEDULERS.HEADERS.CORE_POOL_SIZE', sortingKey: 'corePoolSize' },
    { label: 'ADMINCONSOLE.TASKS.TABLES.SCHEDULERS.HEADERS.KEEP_ALIVE_TIME', sortingKey: 'keepAliveTime' },
    { label: 'ADMINCONSOLE.TASKS.TABLES.SCHEDULERS.HEADERS.LARGEST_POOL_SIZE', sortingKey: 'largestPoolSize' },
    { label: 'ADMINCONSOLE.TASKS.TABLES.SCHEDULERS.HEADERS.POOL_SIZE', sortingKey: 'poolSize' },
    { label: 'ADMINCONSOLE.TASKS.TABLES.SCHEDULERS.HEADERS.QUEUE_LENGTH', sortingKey: 'queueLength' },
    { label: 'ADMINCONSOLE.TASKS.TABLES.SCHEDULERS.HEADERS.TASK_COUNT', sortingKey: 'taskCount' }
];

function updateConfig(newConfig: Record<string, any>): void {
    config.enabled = newConfig.enabled === true;
    config.columns = {};
    taskHeaders.forEach((header) => {
        config.columns[header._tasksViewKey] = true;
    });
    (Array.isArray(newConfig.hiddenColumns) ? newConfig.hiddenColumns as string[] : []).forEach((column) => {
        if (column in config.columns) {
            config.columns[column] = false;
        }
    });
}

function loadConfig(): Promise<void> {
    return ctx.tasks.getConfig().then((data) => {
        ctx.router.setDynamicFlags({ tasksEnabled: data.enabled === true });
        updateConfig(data);
    }).catch((error) => {
        ctx.logger.error('Could not load config', error);
    });
}

function mapDateTime(dt: unknown, formatKey: string): string {
    if (dt === undefined || dt === null || dt === '') {
        return '';
    }
    return formatLocaleDate(dt, formatKey, i18n);
}

function loadLog(): void {
    loading.value = true;
    ctx.tasks.getLog().then((response) => {
        const rows: Array<Record<string, any>> = [];
        Object.keys(response || {}).forEach((executor) => {
            (response[executor] || []).forEach((task: Record<string, any>) => {
                const executed = (task.executions || 0) - (task.running || 0);
                let status = 'OK';
                if (task.running > 0) {
                    status = 'RUNNING';
                } else if (task.exception) {
                    status = 'ERROR';
                }
                rows.push({
                    name: task.name,
                    executor,
                    status,
                    type: task.schedule ? String(task.schedule.type).toUpperCase() : 'ONCE',
                    exception: task.exception,
                    running: task.running || 0,
                    executions: task.executions,
                    lastStart: mapDateTime(task.lastStart, 'ADMINCONSOLE.TASKS.TABLES.TASKS.TIME_FORMAT'),
                    lastStop: mapDateTime(task.lastStop, 'ADMINCONSOLE.TASKS.TABLES.TASKS.TIME_FORMAT'),
                    lastStartTooltip: mapDateTime(task.lastStart, 'ADMINCONSOLE.TASKS.TABLES.TASKS.TIME_FORMAT_TOOLTIP'),
                    lastStopTooltip: mapDateTime(task.lastStop, 'ADMINCONSOLE.TASKS.TABLES.TASKS.TIME_FORMAT_TOOLTIP'),
                    totalRuntime: executed ? task.totalRuntime : null,
                    avgRuntime: executed ? task.totalRuntime / executed : null,
                    minRuntime: executed ? task.minRuntime : null,
                    maxRuntime: executed ? task.maxRuntime : null,
                    schedule: task.schedule
                });
            });
        });
        taskRows.value = rows;
    }).catch((response) => {
        ctx.logger.error('Could not load tasks: ', response);
    }).finally(() => {
        loading.value = false;
    });
}

function loadStats(): void {
    ctx.tasks.getStats().then((stats) => {
        schedulerRows.value = Object.keys(stats || {}).map((key) => {
            const stat = stats[key] as Record<string, any>;
            return { ...stat, name: key };
        });
    }).catch((response) => {
        ctx.logger.error('Could not load task stats', response);
    });
}

function refresh(): void {
    loadLog();
    loadStats();
}

function editConfig(): void {
    ctx.dialogService.openTasksConfig({ ...config, columns: { ...config.columns } }, taskHeaders).then((newConfig: any) => {
        const save = { enabled: newConfig.enabled === true, hiddenColumns: [] as string[] };
        Object.entries(newConfig.columns || {}).forEach(([key, value]) => {
            if (!value) {
                save.hiddenColumns.push(key);
            }
        });
        ctx.tasks.setConfig(save).then((saved) => {
            updateConfig(saved);
        }).catch((error) => {
            ctx.logger.error('Could not save config', error);
        });
    }).catch(() => undefined);
}

function taskTypeLabel(row: Record<string, any>): string {
    return i18n.t('ADMINCONSOLE.TASKS.TABLES.TASKS.TYPE.' + row.type);
}

onMounted(() => {
    loadConfig().then(() => loadLog());
    loadStats();
});
</script>

<template>
    <div class="settings-child-view settings-tasks-view">
        <div class="settings-table-scroll">
            <table class="settings-table">
                <thead>
                    <tr>
                        <th v-for="header in taskHeaders" v-show="config.columns[header._tasksViewKey]" :key="header._tasksViewKey">
                            {{ i18n.t(header.label) }}
                        </th>
                    </tr>
                </thead>
                <tbody>
                    <tr v-if="taskRows.length === 0 && !loading">
                        <td :colspan="taskHeaders.length" class="settings-empty">{{ i18n.t('ADMINCONSOLE.TABLE.EMPTY') }}</td>
                    </tr>
                    <tr v-for="(row, index) in taskRows" :key="index">
                        <td v-show="config.columns.NAME">{{ row.name }}</td>
                        <td v-show="config.columns.EXECUTOR">{{ row.executor }}</td>
                        <td v-show="config.columns.STATUS" :title="row.exception || ''">
                            {{ i18n.t('ADMINCONSOLE.TASKS.TABLES.TASKS.STATUS.' + row.status, { n: row.running }) }}
                        </td>
                        <td v-show="config.columns.TYPE" :title="row.type !== 'ONCE' ? i18n.t('ADMINCONSOLE.TASKS.TABLES.TASKS.TYPE.' + row.type + '_TOOLTIP', row.schedule || {}) : ''">
                            {{ taskTypeLabel(row) }}
                        </td>
                        <td v-show="config.columns.EXECUTIONS">{{ row.executions }}</td>
                        <td v-show="config.columns.STARTED" :title="row.lastStartTooltip">{{ row.lastStart }}</td>
                        <td v-show="config.columns.FINISHED" :title="row.lastStopTooltip">{{ row.lastStop }}</td>
                        <td v-show="config.columns.TOTAL">{{ row.totalRuntime }}</td>
                        <td v-show="config.columns.AVG">{{ row.avgRuntime !== null ? Number(row.avgRuntime).toFixed(1) : '' }}</td>
                        <td v-show="config.columns.MIN">{{ row.minRuntime }}</td>
                        <td v-show="config.columns.MAX">{{ row.maxRuntime }}</td>
                    </tr>
                </tbody>
            </table>
        </div>
        <div class="settings-inline-actions">
            <button type="button" class="eb-button eb-button-flat" @click="refresh">{{ i18n.t('ADMINCONSOLE.TASKS.BUTTONS.REFRESH') }}</button>
            <button type="button" class="eb-button eb-button-secondary" @click="editConfig">{{ i18n.t('ADMINCONSOLE.TASKS.BUTTONS.EDIT_CONFIG') }}</button>
        </div>
        <div class="settings-table-scroll">
            <table class="settings-table">
                <thead>
                    <tr>
                        <th v-for="header in schedulerHeaders" :key="header.sortingKey">{{ i18n.t(header.label) }}</th>
                    </tr>
                </thead>
                <tbody>
                    <tr v-for="(row, index) in schedulerRows" :key="index">
                        <td v-for="header in schedulerHeaders" :key="header.sortingKey">{{ row[header.sortingKey] }}</td>
                    </tr>
                </tbody>
            </table>
        </div>
    </div>
</template>
