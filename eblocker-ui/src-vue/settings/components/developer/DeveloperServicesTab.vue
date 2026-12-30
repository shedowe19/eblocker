<script setup lang="ts">
import { inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import {
    developerErrorKey,
    type DeveloperServiceStatus
} from '../../services/developer';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const POLL_INTERVAL_MS = 1000;
const RESTART_POLL_TIMEOUT_MS = 90000;

const services = ref<DeveloperServiceStatus[]>([]);
const loading = ref(false);
const error = ref('');
const restartError = ref('');
const restartNotice = ref('');
const restartingUnit = ref('');
let pollTimer: ReturnType<typeof setTimeout> | undefined;
let disposed = false;

async function fetchServices(): Promise<DeveloperServiceStatus[]> {
    const response = await ctx.developer.getServices();
    const list = response && Array.isArray(response.data) ? response.data : [];
    services.value = list;
    return list;
}

async function loadServices(): Promise<void> {
    loading.value = true;
    error.value = '';
    try {
        await fetchServices();
    } catch (err) {
        error.value = developerErrorKey(err);
    } finally {
        loading.value = false;
    }
}

async function loadServicesQuietly(): Promise<void> {
    try {
        await fetchServices();
    } catch (err) {
        // Keep the last known table when a background refresh fails.
    }
}

function clearPollTimer(): void {
    if (pollTimer !== undefined) {
        clearTimeout(pollTimer);
        pollTimer = undefined;
    }
}

function isServiceRunning(status: DeveloperServiceStatus | undefined): boolean {
    return !!status && status.activeState === 'active' && status.subState === 'running';
}

function finishRestartSuccess(unit: string): void {
    clearPollTimer();
    restartingUnit.value = '';
    restartError.value = '';
    restartNotice.value = unit;
    ctx.notifications.info('ADMINCONSOLE.DEVELOPER.SERVICES.RESTARTED', { unit });
}

function finishRestartFailure(): void {
    clearPollTimer();
    restartingUnit.value = '';
    restartError.value = 'ADMINCONSOLE.DEVELOPER.SERVICES.RESTART_FAILED';
    ctx.notifications.error('ADMINCONSOLE.DEVELOPER.SERVICES.RESTART_FAILED');
    void loadServicesQuietly();
}

function schedulePoll(unit: string, startedAt: number): void {
    clearPollTimer();
    pollTimer = setTimeout(async () => {
        pollTimer = undefined;
        if (disposed) {
            return;
        }
        let list: DeveloperServiceStatus[] = [];
        try {
            const response = await ctx.developer.getServices();
            if (disposed) {
                return;
            }
            list = response && Array.isArray(response.data) ? response.data : [];
            services.value = list;
        } catch (err) {
            if (Date.now() - startedAt >= RESTART_POLL_TIMEOUT_MS) {
                finishRestartFailure();
                return;
            }
            schedulePoll(unit, startedAt);
            return;
        }
        if (isServiceRunning(list.find((entry) => entry.unit === unit))) {
            finishRestartSuccess(unit);
            return;
        }
        if (Date.now() - startedAt >= RESTART_POLL_TIMEOUT_MS) {
            finishRestartFailure();
            return;
        }
        schedulePoll(unit, startedAt);
    }, POLL_INTERVAL_MS);
}

async function restartService(unit: string): Promise<void> {
    if (restartingUnit.value !== '') {
        return;
    }
    restartError.value = '';
    restartNotice.value = '';
    try {
        await ctx.dialogService.confirm({
            titleKey: 'ADMINCONSOLE.DEVELOPER.SERVICES.RESTART_CONFIRM.TITLE',
            textKey: 'ADMINCONSOLE.DEVELOPER.SERVICES.RESTART_CONFIRM.TEXT',
            textParams: { unit },
            okKey: 'ADMINCONSOLE.DEVELOPER.SERVICES.RESTART_CONFIRM.OK',
            cancelKey: 'ADMINCONSOLE.DEVELOPER.SERVICES.RESTART_CONFIRM.CANCEL',
            danger: true
        });
    } catch (cancelled) {
        return;
    }
    restartingUnit.value = unit;
    try {
        await ctx.developer.restartService(unit);
        if (unit === 'icapserver') {
            // Restarting the ICAP server cuts its own HTTP response; poll status.
            schedulePoll(unit, Date.now());
            return;
        }
        finishRestartSuccess(unit);
        await loadServicesQuietly();
    } catch (err) {
        if (unit === 'icapserver') {
            // The response may be cut off before it arrives; poll for the service state.
            schedulePoll(unit, Date.now());
            return;
        }
        const key = developerErrorKey(err);
        restartError.value = key;
        restartingUnit.value = '';
        ctx.notifications.error(key);
    }
}

onMounted(() => {
    void loadServices();
});

onBeforeUnmount(() => {
    disposed = true;
    clearPollTimer();
});
</script>

<template>
    <div class="settings-developer-services settings-developer-tab">
        <div class="config-frame">
            <div class="settings-config-header">
                <h4>{{ i18n.t('ADMINCONSOLE.DEVELOPER.SERVICES.TITLE') }}</h4>
                <button type="button" class="eb-button eb-button-secondary" :disabled="loading" @click="loadServices">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.SERVICES.REFRESH') }}
                </button>
            </div>
            <p v-if="loading && services.length === 0" class="settings-info-text" role="status">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.COMMON.LOADING') }}
            </p>
            <p v-if="error" class="settings-field-error" role="alert">{{ i18n.t(error) }}</p>
            <p v-if="restartError" class="settings-field-error" role="alert">{{ i18n.t(restartError) }}</p>
            <p v-if="restartingUnit !== ''" class="settings-info-text settings-developer-restart-status" role="status">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.SERVICES.RESTARTING', { unit: restartingUnit }) }}
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.SERVICES.RESTART_WAITING', { unit: restartingUnit }) }}
            </p>
            <p v-else-if="restartNotice !== ''" class="settings-success-text" role="status">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.SERVICES.RESTARTED', { unit: restartNotice }) }}
            </p>
            <p v-if="!loading && services.length === 0" class="settings-info-text">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.SERVICES.EMPTY') }}
            </p>
            <div v-if="services.length > 0" class="settings-table-scroll">
                <table class="settings-table settings-table-compact settings-developer-services-table">
                    <thead>
                        <tr>
                            <th>{{ i18n.t('ADMINCONSOLE.DEVELOPER.SERVICES.UNIT') }}</th>
                            <th>{{ i18n.t('ADMINCONSOLE.DEVELOPER.SERVICES.STATE') }}</th>
                            <th>{{ i18n.t('ADMINCONSOLE.DEVELOPER.SERVICES.SUB_STATE') }}</th>
                            <th>{{ i18n.t('ADMINCONSOLE.DEVELOPER.SERVICES.RESTARTS') }}</th>
                            <th>{{ i18n.t('ADMINCONSOLE.DEVELOPER.SERVICES.ACTIONS') }}</th>
                        </tr>
                    </thead>
                    <tbody>
                        <tr v-for="service in services" :key="service.unit">
                            <td><code>{{ service.unit }}</code></td>
                            <td>{{ service.activeState }}</td>
                            <td>{{ service.subState }}</td>
                            <td>{{ service.restarts }}</td>
                            <td>
                                <button
                                    type="button"
                                    class="eb-button eb-button-danger-outline"
                                    :disabled="restartingUnit !== ''"
                                    @click="restartService(service.unit)"
                                >
                                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.SERVICES.RESTART') }}
                                </button>
                            </td>
                        </tr>
                    </tbody>
                </table>
            </div>
        </div>
    </div>
</template>

<style scoped>
.settings-developer-tab {
    display: flex;
    flex-direction: column;
    gap: 16px;
}

.settings-developer-services-table code {
    font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
    font-size: 0.85rem;
}

.settings-developer-restart-status {
    margin: 8px 0;
}
</style>
