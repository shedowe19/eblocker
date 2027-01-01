<!--
  Copyright 2026 eBlocker Open Source GmbH
  Licensed under the EUPL, Version 1.2
-->
<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import type { RecordedUrl } from '../../services/filters';
import { createDefaultAnalysisContext, relativeCurrentRoute, isSafeReturnTo, openInDoctor } from '../../services/analysisContext';
import { openInDoctorLabel } from '../doctor/doctorContext';
import type { DeviceData, TrustedAppModule } from '../../types';
import HelpIcon from '../HelpIcon.vue';

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

const devices = ref<Array<DeviceData & { displayName: string }>>([]);
const selectedDevice = ref<DeviceData | undefined>(undefined);
const timeLimit = ref(5);
const sizeLimit = ref(100);
const recordingStatus = ref(false);
const initializing = ref(true);
const updating = ref(false);
const loading = ref(false);
const tableData = ref<RecordedUrl[]>([]);
const filteredTableData = ref<RecordedUrl[]>([]);
const searchTerm = ref('');
const editMode = ref(false);
const appModules = ref<TrustedAppModule[]>([]);
const testingRuleSet = ref<Record<string, any>>({ id: 0, enabled: false });
let whitelistedDomainsIps: Record<string, string[]> = {};

const doctorLink = computed(() => {
    const context = createDefaultAnalysisContext();
    const deviceId = selectedDevice.value && selectedDevice.value.id !== undefined && selectedDevice.value.id !== null
        ? String(selectedDevice.value.id)
        : undefined;
    if (deviceId) {
        context.deviceId = deviceId;
    }
    const returnTo = relativeCurrentRoute();
    return openInDoctor('MANUAL_RECORDING', context, {
        returnTo: isSafeReturnTo(returnTo) ? returnTo : undefined
    });
});

const filteredRows = computed(() => {
    const term = searchTerm.value.trim().toLowerCase();
    if (!term) {
        return filteredTableData.value;
    }
    return filteredTableData.value.filter((entry) =>
        [entry.recordedDomain, entry.recordedIp].some((value) => String(value || '').toLowerCase().includes(term)));
});

function recordingAvailable(): boolean {
    return filteredTableData.value.length > 0;
}

function hasDisabledRule(): boolean {
    return filteredTableData.value.some((entry) => entry.testingConfig === 'ALLOW');
}

function getWhitelistedByAsString(whitelistedBy: Array<string[] | string> | undefined): string {
    if (!Array.isArray(whitelistedBy) || whitelistedBy.length === 0) {
        return '';
    }
    return whitelistedBy.map((item) => {
        if (Array.isArray(item) && item.length > 0 && item[0] === 'INTERNAL_USE_ONLY_SINGLE_ENTRIES_USERDEFINED') {
            return i18n.t('ADMINCONSOLE.SERVICE.MANUAL_RECORDING.USER_DEFINED_APP');
        }
        return Array.isArray(item) ? item.join(', ') : String(item);
    }).join(',');
}

function formatIpWithMask(ip: string, mask: number | undefined): string {
    if (!ip) {
        return 'N/A';
    }
    if (mask === undefined || mask === null || Number(mask) === 32) {
        return ip;
    }
    return ip + '/' + mask;
}

function getDisplayDomainIP(recordedUrl: RecordedUrl | undefined): string {
    if (!recordedUrl) {
        return '(null)';
    }
    const domain = typeof recordedUrl.recordedDomain === 'string' ? recordedUrl.recordedDomain.trim() : '';
    const ip = recordedUrl.recordedIp !== undefined && recordedUrl.recordedIp !== null
        ? String(recordedUrl.recordedIp)
        : '';
    if (domain !== '') {
        return domain + (ip !== '' ? ' (' + ip + ')' : '');
    }
    return ip !== '' ? ip : '(unknown)';
}

function getDisplaySelectedDomainIP(recordedUrl: RecordedUrl): string {
    if (!recordedUrl.flag) {
        return 'N/A';
    }
    if (recordedUrl.flag === 'domain') {
        return recordedUrl.selectedDomain || 'N/A';
    }
    if (recordedUrl.flag === 'iprange') {
        const ip = recordedUrl.selectedIp || recordedUrl.recordedIp;
        return ip ? formatIpWithMask(String(ip), recordedUrl.iprangemask) : 'N/A';
    }
    return 'N/A';
}

function configLabel(value: string | undefined): string {
    return i18n.t('ADMINCONSOLE.MANUAL_RECORDING.CONFIG.' + (value || 'NONE'));
}

function currentRuleLabel(entry: RecordedUrl): string {
    if (entry.currentConfig === 'ALLOW') {
        return i18n.t('ADMINCONSOLE.MANUAL_RECORDING.TEST_CONFIG.ALLOW');
    }
    if (entry.currentConfig === 'FILTER') {
        return i18n.t('ADMINCONSOLE.MANUAL_RECORDING.TEST_CONFIG.FILTER');
    }
    return configLabel(entry.currentConfig);
}

function recommendedRuleLabel(entry: RecordedUrl): string {
    return configLabel(entry.recommendedConfig);
}

function updateTesting(): void {
    updating.value = true;
    const testing: Record<string, any> = JSON.parse(JSON.stringify(testingRuleSet.value || {}));
    const allowedDomains: string[] = [];
    const allowedIPs: string[] = [];
    const filteredDomains: string[] = [];
    filteredTableData.value.forEach((recordedUrl) => {
        if (recordedUrl.testingConfig === 'FILTER') {
            if (recordedUrl.flag === 'domain') {
                const domain = recordedUrl.selectedDomain || recordedUrl.recordedDomain;
                if (domain) {
                    filteredDomains.push(domain);
                }
            }
        } else if (recordedUrl.testingConfig === 'ALLOW') {
            if (recordedUrl.flag === 'domain') {
                const domain = recordedUrl.selectedDomain || recordedUrl.recordedDomain;
                if (domain) {
                    allowedDomains.push(domain);
                }
            } else if (recordedUrl.flag === 'iprange') {
                const ip = recordedUrl.selectedIp || recordedUrl.recordedIp;
                allowedIPs.push(ip + '/' + (recordedUrl.iprangemask || 32));
            }
        }
    });
    testing.whitelistedDomainsIps = [...allowedDomains, ...allowedIPs];
    testing.blacklistedDomains = filteredDomains;
    ctx.trustedApps.save(testing).catch(() => undefined).finally(() => {
        updating.value = false;
    });
}

function toggleTesting(): void {
    ctx.trustedApps.toggleAppModule(testingRuleSet.value as TrustedAppModule).catch(() => {
        testingRuleSet.value.enabled = !testingRuleSet.value.enabled;
    });
}

function activatePolling(): void {
    ctx.manualRecording.activateStatusCheck((status) => {
        if (!status && recordingStatus.value) {
            recordingStatus.value = false;
            getRecordedUrls();
            ctx.manualRecording.deactivateStatusCheck();
        } else {
            recordingStatus.value = status;
        }
    });
}

function startRecording(): void {
    const recordingContext = {
        deviceId: selectedDevice.value ? selectedDevice.value.id : null,
        timeLimit: timeLimit.value * 60,
        sizeLimit: sizeLimit.value
    };
    activatePolling();
    ctx.manualRecording.start(recordingContext).then((started) => {
        recordingStatus.value = started;
    });
}

function stopRecording(): void {
    ctx.manualRecording.stop().then((stopped) => {
        recordingStatus.value = !stopped;
        getRecordedUrls();
    });
}

function getRecordedUrls(): Promise<void> {
    updating.value = true;
    loading.value = true;
    return ctx.manualRecording.getResult(filteredTableData.value, whitelistedDomainsIps).then((recordedUrls) => {
        tableData.value = recordedUrls;
        filteredTableData.value = JSON.parse(JSON.stringify(recordedUrls));
    }).catch(() => undefined).finally(() => {
        updating.value = false;
        loading.value = false;
    });
}

function clearList(): void {
    filteredTableData.value = [];
    tableData.value = [];
    updateTesting();
}

function removeUrlFromRecordedList(domain: string | undefined): void {
    if (domain === undefined) {
        return;
    }
    tableData.value = tableData.value.filter((entry) => entry.recordedDomain !== domain);
    filteredTableData.value = filteredTableData.value.filter((entry) => entry.recordedDomain !== domain);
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
    const selected = filteredRows.value.filter((entry) => entry._checked);
    selected.forEach((entry) => removeUrlFromRecordedList(entry.recordedDomain));
    editMode.value = false;
    updateTesting();
}

async function editDomainIPRangeDialog(entry: RecordedUrl, event?: Event): Promise<void> {
    if (entry.recordedDomain) {
        const parentDomains: string[] = [entry.recordedDomain];
        let remainingDomain = entry.recordedDomain;
        let dotpos = remainingDomain.search('\\.');
        while (dotpos > 0) {
            const parentDomain = remainingDomain.substring(dotpos + 1, remainingDomain.length);
            parentDomains.push(parentDomain);
            remainingDomain = parentDomain;
            dotpos = remainingDomain.search('\\.');
        }
        if (parentDomains.length > 1) {
            parentDomains.pop();
        }
        entry.parentDomains = parentDomains;
    } else {
        entry.parentDomains = [];
    }
    try {
        await ctx.dialogService.openDomainIpRange(entry);
        updateTesting();
    } catch (e) {
        // cancelled
    }
}

async function saveNewApp(): Promise<void> {
    const domainUrls: string[] = [];
    const ipList: string[] = [];
    filteredTableData.value.forEach((recordedUrl) => {
        if (recordedUrl.testingConfig === 'ALLOW') {
            if (recordedUrl.flag === 'iprange') {
                ipList.push((recordedUrl.selectedIp || recordedUrl.recordedIp) + '/' + (recordedUrl.iprangemask || 32));
            } else if (recordedUrl.flag === 'domain') {
                domainUrls.push(recordedUrl.selectedDomain || recordedUrl.recordedDomain || '');
            }
        }
    });
    const module: Record<string, any> = {
        builtin: false,
        enabledPerDefault: false,
        hidden: false,
        enabled: false,
        modified: true,
        domainsIps: domainUrls.join('\n') + '\n' + ipList.join('\n')
    };
    try {
        const response: any = await ctx.dialogService.openTrustedAppAdd(module);
        const saved = response && response.data ? response.data : module;
        ctx.notifications.info('ADMINCONSOLE.MANUAL_RECORDING.NOTIFICATION.INFO_SAVED_APP', { name: saved.name || module.name || '' });
        loadTrustedApps();
    } catch (e) {
        // cancelled
    }
}

async function addToExistingApp(): Promise<void> {
    const domainUrls: Array<Record<string, any>> = [];
    filteredTableData.value.forEach((recordedUrl) => {
        if (recordedUrl.testingConfig === 'ALLOW' && recordedUrl.flag === 'domain') {
            domainUrls.push({ domainIp: recordedUrl.selectedDomain });
        }
    });
    await ctx.dialogService.openAddDomainToApp(appModules.value, null, domainUrls).then(() => {
        loadTrustedApps();
    }).catch(() => undefined);
}

function loadTrustedApps(): Promise<void> {
    return ctx.trustedApps.getAll(true).then((response) => {
        appModules.value = response.data;
    }).catch(() => undefined);
}

async function initialize(): Promise<void> {
    initializing.value = true;
    try {
        loadTrustedApps();
        const response = await ctx.trustedApps.get(0);
        const module: Record<string, any> = { ...(response.data || {}) };
        module.whitelistedDomainsIps = [];
        module.blacklistedDomains = [];
        module.domainsIps = '';
        testingRuleSet.value = module;
        await ctx.trustedApps.save(module as TrustedAppModule);
        testingRuleSet.value.enabled = true;
        await ctx.trustedApps.toggleAppModule(testingRuleSet.value as TrustedAppModule);
    } catch (e) {
        ctx.logger.error('Unable to initialize manual recording', e);
    } finally {
        initializing.value = false;
    }
}

onMounted(async () => {
    initialize();
    activatePolling();
    ctx.ssl.getAllWhitelistedDomains().then((result) => {
        whitelistedDomainsIps = result;
    }).catch(() => undefined);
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
    }).catch(() => undefined);
});

onBeforeUnmount(() => {
    if (testingRuleSet.value && testingRuleSet.value.id !== undefined) {
        testingRuleSet.value.enabled = false;
        ctx.trustedApps.toggleAppModule(testingRuleSet.value as TrustedAppModule).catch(() => undefined);
    }
    ctx.manualRecording.deactivateStatusCheck();
});
</script>

<template>
    <div class="settings-child-view settings-manual-recording">
        <HelpIcon template="app/components/ssl/manualRecording/help-ssl-record.template.html" />
        <div class="config-frame">
            <h3>{{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.TITLE_RECORD') }}</h3>
            <p class="settings-info-text manual-recording-doctor-link">
                <a class="settings-orange-link" :href="doctorLink" data-open-doctor="MANUAL_RECORDING">
                    {{ openInDoctorLabel(i18n) }}
                </a>
            </p>
            <div class="settings-inline-fields">
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.LABEL_SELECT_DEVICE') }}</span>
                    <select v-model="selectedDevice" class="settings-select" :disabled="recordingStatus">
                        <option v-for="device in devices" :key="String(device.id)" :value="device">
                            {{ device.displayName }}{{ device.isCurrentDevice ? i18n.t('ADMINCONSOLE.MANUAL_RECORDING.LABEL_CURRENT_DEVICE') : '' }}
                        </option>
                    </select>
                </label>
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.LABEL_SELECT_ABORT') }} / {{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.LABEL_TIME') }}</span>
                    <select v-model.number="timeLimit" class="settings-select settings-select-small" :disabled="recordingStatus">
                        <option :value="1">1 {{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.TIME_UNIT_MINUTE') }}</option>
                        <option :value="5">5 {{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.TIME_UNIT_MINUTE') }}</option>
                        <option :value="10">10 {{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.TIME_UNIT_MINUTE') }}</option>
                        <option :value="15">15 {{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.TIME_UNIT_MINUTE') }}</option>
                    </select>
                </label>
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.LABEL_SIZE') }}</span>
                    <select v-model.number="sizeLimit" class="settings-select settings-select-small" :disabled="recordingStatus">
                        <option :value="50">50 {{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.SIZE_UNIT_MB') }}</option>
                        <option :value="100">100 {{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.SIZE_UNIT_MB') }}</option>
                        <option :value="200">200 {{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.SIZE_UNIT_MB') }}</option>
                        <option :value="500">500 {{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.SIZE_UNIT_MB') }}</option>
                    </select>
                </label>
            </div>
            <h4>{{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.LABEL_RECORDING_CONTROLS') }}</h4>
            <div class="settings-inline-actions">
                <button type="button" class="eb-button eb-button-primary" :disabled="recordingStatus || loading || initializing" @click="startRecording">
                    {{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.ACTION.START_RECORDING') }}
                </button>
                <button type="button" class="eb-button eb-button-secondary" :disabled="!recordingStatus || loading" @click="stopRecording">
                    {{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.ACTION.STOP_RECORDING') }}
                </button>
                <button type="button" class="eb-button eb-button-secondary" :disabled="initializing || recordingStatus || loading" @click="getRecordedUrls">
                    {{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.ACTION.REFRESH_TABLE') }}
                </button>
                <span v-if="initializing || recordingStatus || loading" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                <span v-if="loading">{{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.LABEL_RECORDING_DONE') }}</span>
            </div>
        </div>

        <template v-if="recordingAvailable()">
            <div class="config-frame">
                <h3>{{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.TITLE_ANALYSIS') }}</h3>
                <div class="settings-action-bar">
                    <div class="settings-action-bar-left">
                        <button v-if="!editMode" type="button" class="eb-button eb-button-secondary" @click="toggleEditMode">
                            {{ i18n.t('ADMINCONSOLE.TABLE.ACTION.EDIT') }}
                        </button>
                        <template v-else>
                            <button type="button" class="eb-button eb-button-danger-outline" :disabled="filteredRows.filter(r => r._checked).length === 0" @click="removeSelected">
                                {{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.ACTION.REMOVE', { num: filteredRows.filter(r => r._checked).length }) }}
                            </button>
                            <button type="button" class="eb-button eb-button-primary" :disabled="filteredTableData.length <= 0" @click="clearList">
                                {{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.ACTION.CLEAR_TABLE') }}
                            </button>
                        </template>
                    </div>
                    <div class="settings-action-bar-search">
                        <input v-model="searchTerm" class="settings-input settings-input-search" type="search" :placeholder="i18n.t('ADMINCONSOLE.TABLE.SEARCH_LABEL')">
                    </div>
                </div>
                <div class="settings-table-scroll">
                    <table class="settings-table">
                        <thead>
                            <tr>
                                <th v-if="editMode" class="settings-col-check"></th>
                                <th>{{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.TABLE.COLUMN.DOMAIN') }}</th>
                                <th>{{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.TABLE.COLUMN.IP') }}</th>
                                <th class="hide-sm">{{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.TABLE.COLUMN.PROTOCOL') }}</th>
                                <th>{{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.TABLE.COLUMN.CURRENT_RULE') }}</th>
                                <th class="hide-sm">{{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.TABLE.COLUMN.RECOMMENDED_RULE') }}</th>
                                <th>{{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.TABLE.COLUMN.TEMP_RULE') }}</th>
                                <th>{{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.TABLE.COLUMN.APPLY_RULE') }}</th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr v-for="(entry, index) in filteredRows" :key="index">
                                <td v-if="editMode" class="settings-col-check">
                                    <input v-model="entry._checked" type="checkbox" :aria-label="getDisplayDomainIP(entry)">
                                </td>
                                <td>
                                    {{ getDisplayDomainIP(entry) }}
                                    <span v-if="entry.whitelistedBy" class="settings-muted">({{ getWhitelistedByAsString(entry.whitelistedBy) }})</span>
                                </td>
                                <td>{{ entry.recordedIp || '-' }}</td>
                                <td class="hide-sm">{{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.LABEL_PROTOCOL_PORT') }}</td>
                                <td :title="currentRuleLabel(entry)">
                                    <span class="settings-rule" :class="'rule-' + (entry.currentConfig || '').toLowerCase()">{{ currentRuleLabel(entry) }}</span>
                                </td>
                                <td class="hide-sm" :title="recommendedRuleLabel(entry)">
                                    <span class="settings-rule" :class="'rule-' + (entry.recommendedConfig || '').toLowerCase()">{{ recommendedRuleLabel(entry) }}</span>
                                </td>
                                <td>
                                    <label class="sr-only" :for="'temp-rule-' + index">{{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.ARIA_TEMP_RULE') }}</label>
                                    <select :id="'temp-rule-' + index" v-model="entry.testingConfig" class="settings-select settings-select-small" @change="updateTesting">
                                        <option value="NO_CHANGE">{{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.TEST_CONFIG.NO_CHANGE') }}</option>
                                        <option value="FILTER">{{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.TEST_CONFIG.FILTER') }}</option>
                                        <option value="ALLOW">{{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.TEST_CONFIG.ALLOW') }}</option>
                                    </select>
                                </td>
                                <td>
                                    {{ getDisplaySelectedDomainIP(entry) }}
                                    <button type="button" class="settings-icon-button" :aria-label="i18n.t('SHARED.LABEL_CONTAINER.EDIT_TOOLTIP')" @click="editDomainIPRangeDialog(entry, $event)">
                                        <img src="/img/icons/ic_edit_black.svg" alt="" aria-hidden="true" class="settings-table-icon settings-icon-orange">
                                    </button>
                                </td>
                            </tr>
                        </tbody>
                    </table>
                </div>
            </div>

            <div class="config-frame">
                <h3>{{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.TITLE_TEMP_RULE') }}</h3>
                <label class="settings-switch-row">
                    <input v-model="testingRuleSet.enabled" type="checkbox" :disabled="initializing" @change="toggleTesting">
                    <span>{{ i18n.t(testingRuleSet.enabled
                        ? 'ADMINCONSOLE.MANUAL_RECORDING.LABEL_TESTING_RULE_SET_ENABLED'
                        : 'ADMINCONSOLE.MANUAL_RECORDING.LABEL_TESTING_RULE_SET_DISABLED') }}</span>
                </label>
                <p>{{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.LABEL_TRUSTED_APP_DEFINITION') }}</p>
                <div class="settings-inline-actions">
                    <button type="button" class="eb-button eb-button-primary" :disabled="initializing || !hasDisabledRule()" @click="saveNewApp">
                        {{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.ACTION.SAVE_APP') }}
                    </button>
                    <button type="button" class="eb-button eb-button-secondary" :disabled="initializing || !hasDisabledRule()" @click="addToExistingApp">
                        {{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.ACTION.SAVE_TO_EXISTING_APP') }}
                    </button>
                    <span v-if="!hasDisabledRule()" class="settings-muted">
                        {{ i18n.t('ADMINCONSOLE.MANUAL_RECORDING.TOOLTIP.SAVE_APP_DISABLED') }}
                    </span>
                    <span v-if="updating" class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                </div>
            </div>
        </template>
    </div>
</template>
