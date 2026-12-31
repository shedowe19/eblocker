<!--
  Copyright 2026 eBlocker Open Source GmbH

  Licensed under the EUPL, Version 1.2 or - as soon they will be
  approved by the European Commission - subsequent versions of the EUPL
  (the "License"); You may not use this work except in compliance with
  the License. You may obtain a copy of the License at:

    https://joinup.ec.europa.eu/page/eupl-text-11-12

  Unless required by applicable law or agreed to in writing, software
  distributed under the License is distributed on an "AS IS" BASIS,
  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
  implied. See the License for the specific language governing
  permissions and limitations under the License.
-->
<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { dashboardContextKey } from '../../context';
import { EVENTS } from '../../services/EventBus';
import type { CustomDomainFilter, DashboardDevice, RecordedDomainEntry } from '../../types';
import { ebFilter } from '../../utils/arrayUtils';
import DashboardCard from '../DashboardCard.vue';
import FilterInput from '../FilterInput.vue';

const props = defineProps<{ cardId: string }>();
const ctx = inject(dashboardContextKey)!;
const t = ctx.i18n.t;

type StatusFilter = 'all' | 'allowed' | 'partial' | 'blocked';
type DomainStatus = Exclude<StatusFilter, 'all'>;

const recordedDomains = ref<RecordedDomainEntry[]>([]);
const device = ref<DashboardDevice>({});
const patternFiltered = ref<Record<string, boolean>>({});
const expandedDomains = ref<Record<string, boolean>>({});
const showLegend = ref(false);
const customDomainFilter = ref<CustomDomainFilter>(ctx.customDomainFilter.emptyFilter());
const selectedAction = ref('block');
const searchProps = ['domain'];
const searchTerm = ref('');
const statusFilter = ref<StatusFilter>('all');
const actionError = ref('');
let deviceRequestId = 0;
let filterRequestId = 0;
let scrollTimer: ReturnType<typeof setTimeout> | undefined;
let unsubSelected: (() => void) | undefined;
let unsubUpdated: (() => void) | undefined;
let unsubCustomFilter: (() => void) | undefined;

function getDomainStatus(entry: RecordedDomainEntry): DomainStatus {
    if (entry.blocked) {
        return 'blocked';
    }
    if (entry.patternFiltered) {
        return 'partial';
    }
    return 'allowed';
}

function getStatusLabel(entry: RecordedDomainEntry): string {
    const status = getDomainStatus(entry);
    if (status === 'blocked') {
        return t('DEVICE_FIREWALL.CARD.LEGEND.BLOCK');
    }
    if (status === 'partial') {
        return t('DEVICE_FIREWALL.CARD.LEGEND.FILTER');
    }
    return t('DEVICE_FIREWALL.CARD.LEGEND.PASS');
}

function hasPatternCounts(entry: RecordedDomainEntry): boolean {
    return entry.hasPatternData === true && ((entry.patternBlocked || 0) > 0 || (entry.patternPassed || 0) > 0);
}

function hasLastDnsStatus(entry: RecordedDomainEntry): boolean {
    return entry.hasDnsData === true && (entry.count || 0) > 0;
}

function lastDnsStatusLabel(entry: RecordedDomainEntry): string {
    if (!hasLastDnsStatus(entry)) {
        return '';
    }
    return t('DEVICE_FIREWALL.CARD.ROW.LAST_DNS_STATUS', {
        status: t(entry.blocked ? 'DEVICE_FIREWALL.CARD.ROW.LAST_DNS_BLOCKED' : 'DEVICE_FIREWALL.CARD.ROW.LAST_DNS_ALLOWED')
    });
}

function patternCountsLabel(entry: RecordedDomainEntry): string {
    if (!hasPatternCounts(entry)) {
        return '';
    }
    return t('DEVICE_FIREWALL.CARD.ROW.PATTERN_COUNTS', {
        blocked: entry.patternBlocked || 0,
        passed: entry.patternPassed || 0
    });
}

function toggleDomainExpanded(domain: string): void {
    expandedDomains.value = { ...expandedDomains.value, [domain]: !expandedDomains.value[domain] };
}

function isDomainExpanded(domain: string): boolean {
    return expandedDomains.value[domain] === true;
}

const statusCounts = computed(() => {
    const counts: Record<DomainStatus, number> = { allowed: 0, partial: 0, blocked: 0 };
    recordedDomains.value.forEach((entry) => {
        counts[getDomainStatus(entry)]++;
    });
    return counts;
});

const statusFilterOptions = computed(() => [
    {
        value: 'all' as StatusFilter,
        label: t('DEVICE_FIREWALL.CARD.STATUS_FILTER.ALL'),
        icon: '/img/icons/ic_list_black.svg',
        iconClass: 'firewall-status-icon-all',
        count: recordedDomains.value.length
    },
    {
        value: 'allowed' as StatusFilter,
        label: t('DEVICE_FIREWALL.CARD.STATUS_FILTER.ALLOWED'),
        icon: '/img/icons/ic_check_black.svg',
        iconClass: 'content-ok',
        count: statusCounts.value.allowed
    },
    {
        value: 'partial' as StatusFilter,
        label: t('DEVICE_FIREWALL.CARD.STATUS_FILTER.PARTIAL'),
        icon: '/img/icons/icons8-filter.svg',
        iconClass: 'orange',
        count: statusCounts.value.partial
    },
    {
        value: 'blocked' as StatusFilter,
        label: t('DEVICE_FIREWALL.CARD.STATUS_FILTER.BLOCKED'),
        icon: '/img/icons/ic_block_black.svg',
        iconClass: 'content-error',
        count: statusCounts.value.blocked
    }
]);

const recordedDomainsFiltered = computed(() => {
    const searchFiltered = ebFilter(recordedDomains.value, searchTerm.value, searchProps);
    if (statusFilter.value === 'all') {
        return searchFiltered;
    }
    return searchFiltered.filter((entry) => getDomainStatus(entry) === statusFilter.value);
});
const selectedDomainCount = computed(() => recordedDomains.value.filter((entry) => entry.selected === true).length);

function processRecordedDomains(): void {
    recordedDomains.value = recordedDomains.value.map((entry) => {
        const copy: RecordedDomainEntry = { ...entry };
        if (!copy.blocked) {
            if (copy.patternBlocked > 0 && copy.patternPassed === 0) {
                copy.blocked = true;
            } else if (copy.patternBlocked > 0 && copy.patternPassed > 0) {
                copy.patternFiltered = true;
            }
        }
        // DNS query count and pattern decisions are separate metrics and must not be added.
        return copy;
    });
    const sorted = recordedDomains.value.slice().sort((a, b) => {
        if (b.count !== a.count) {
            return b.count - a.count;
        }
        return a.domain < b.domain ? -1 : a.domain > b.domain ? 1 : 0;
    });
    recordedDomains.value = sorted;
    patternFiltered.value = {};
    searchTerm.value = '';
    statusFilter.value = 'all';
}

function selectedDeviceId(): unknown {
    const selected = ctx.deviceSelector.getSelectedDevice();
    return selected ? selected.id : undefined;
}

function isCurrentDeviceRequest(requestId: number, requestedDeviceId: unknown): boolean {
    return requestId === deviceRequestId &&
        selectedDeviceId() !== undefined &&
        String(selectedDeviceId()) === String(requestedDeviceId) &&
        String(device.value.id) === String(requestedDeviceId);
}

async function loadCustomDomainFilter(): Promise<CustomDomainFilter | undefined> {
    const requestId = ++filterRequestId;
    const requestedDeviceId = selectedDeviceId();
    try {
        const response = await ctx.customDomainFilter.getCustomDomainFilter(true);
        if (requestId !== filterRequestId || String(selectedDeviceId()) !== String(requestedDeviceId)) {
            return undefined;
        }
        const data = response.data || ctx.customDomainFilter.emptyFilter();
        customDomainFilter.value = {
            blacklistedDomains: (data.blacklistedDomains || []).slice(),
            whitelistedDomains: (data.whitelistedDomains || []).slice()
        };
        return customDomainFilter.value;
    } catch (reason) {
        if (requestId === filterRequestId) {
            ctx.logger.error('Could not get custom domain filter', reason);
        }
        return undefined;
    }
}

async function loadDevice(): Promise<boolean> {
    const selected = ctx.deviceSelector.getSelectedDevice();
    const requestId = ++deviceRequestId;
    const requestedDeviceId = selected ? selected.id : undefined;
    device.value = selected ? { ...selected } : {};
    if (requestedDeviceId === undefined || requestedDeviceId === null || String(requestedDeviceId) === '') {
        recordedDomains.value = [];
        return false;
    }
    try {
        const response = await ctx.domainRecorder.getRecordedDomains(requestedDeviceId);
        if (!isCurrentDeviceRequest(requestId, requestedDeviceId)) {
            return false;
        }
        const data = response.data || {};
        const list: RecordedDomainEntry[] = [];
        Object.keys(data).forEach((domain) => {
            const elem = data[domain];
            list.push({
                domain,
                count: typeof elem.count === 'number' ? elem.count : 0,
                blocked: elem.blocked === true,
                patternBlocked: typeof elem.patternBlocked === 'number' ? elem.patternBlocked : 0,
                patternPassed: typeof elem.patternPassed === 'number' ? elem.patternPassed : 0,
                hasDnsData: typeof elem.count === 'number',
                hasPatternData: typeof elem.patternBlocked === 'number' || typeof elem.patternPassed === 'number'
            });
        });
        recordedDomains.value = list;
        processRecordedDomains();
        return true;
    } catch (reason) {
        if (isCurrentDeviceRequest(requestId, requestedDeviceId)) {
            ctx.logger.error('Could not get recorded domains', reason);
        }
        return false;
    }
}

async function loadData(): Promise<void> {
    actionError.value = '';
    await Promise.allSettled([loadDevice(), loadCustomDomainFilter()]);
}

function clearRecordedDomainsOnSwitch(): void {
    recordedDomains.value = [];
    patternFiltered.value = {};
    searchTerm.value = '';
    statusFilter.value = 'all';
    actionError.value = '';
}

function onChangeRecordingEnabled(): void {
    void ctx.deviceService.update(device.value).then((response) => {
        ctx.logger.info('Updated device', response);
    }, (reason) => {
        ctx.logger.error('Could not update device', reason);
    });
}

function resetRecording(): void {
    if (!device.value.id) {
        return;
    }
    void ctx.domainRecorder.resetRecording(device.value.id).then(() => {
        void loadData();
    }, (reason) => {
        ctx.logger.error('Could not reset recording', reason);
    });
}

function setShowLegend(show: boolean): void {
    showLegend.value = show;
}

function notifyUser(toastKey: string, numberOfDomains: number): void {
    const userName = ctx.customDomainFilter.getUserName();
    const params: Record<string, unknown> = { numberOfDomains };
    if (userName !== undefined) {
        toastKey += '_USER';
        params.userName = userName;
    }
    ctx.notifications.info(toastKey, params);
}

function deselectDomains(): void {
    recordedDomains.value = recordedDomains.value.map((entry) => {
        if (entry.selected) {
            const copy = { ...entry };
            delete copy.selected;
            copy.deselected = true;
            return copy;
        }
        return entry;
    });
}

function appendDomains(list: string[], domains: string[]): string[] {
    const exists: Record<string, boolean> = {};
    list.forEach((d) => { exists[d] = true; });
    domains.forEach((d) => {
        if (!exists[d]) {
            list.push(d);
        }
    });
    return list;
}

function syncCustomDomainFilterFromService(): void {
    customDomainFilter.value = {
        blacklistedDomains: (ctx.customDomainFilter.customDomainFilter.blacklistedDomains || []).slice(),
        whitelistedDomains: (ctx.customDomainFilter.customDomainFilter.whitelistedDomains || []).slice()
    };
}

function showActionError(reason: unknown): void {
    const key = 'DEVICE_FIREWALL.CARD.MESSAGE.ERROR';
    actionError.value = t(key);
    ctx.notifications.error(key, reason);
}

async function applyAction(domains: string[], action: 'block' | 'allow'): Promise<void> {
    actionError.value = '';
    let toastKey = 'DEVICE_FIREWALL.CARD.MESSAGE.';
    const requestDeviceId = selectedDeviceId();
    try {
        if (action === 'block') {
            const list = (customDomainFilter.value.blacklistedDomains || []).slice();
            appendDomains(list, domains);
            toastKey += 'BLOCK';
            await ctx.customDomainFilter.updateBlocklist(list);
        } else {
            const list = (customDomainFilter.value.whitelistedDomains || []).slice();
            appendDomains(list, domains);
            toastKey += 'ALLOW';
            await ctx.customDomainFilter.updatePasslist(list);
        }
        if (String(selectedDeviceId()) !== String(requestDeviceId)) {
            return;
        }
        syncCustomDomainFilterFromService();
        ctx.events.emit(EVENTS.CUSTOM_DOMAIN_FILTER_UPDATED);
        deselectDomains();
        notifyUser(toastKey, domains.length);
    } catch (reason) {
        ctx.logger.error('Failed to apply changes:' + action + ': ' + domains, reason);
        if (String(selectedDeviceId()) === String(requestDeviceId)) {
            showActionError(reason);
        }
    }
}

async function applyChanges(): Promise<void> {
    const selectedDomains = recordedDomains.value.filter((entry) => entry.selected === true);
    const domains = selectedDomains.map((entry) => entry.domain);
    if (domains.length === 0) {
        return;
    }
    actionError.value = '';
    const action = selectedAction.value;
    if (action !== 'block' && action !== 'allow') {
        ctx.logger.error('Unexpected action to apply to domains: ' + selectedAction.value);
        return;
    }
    const opposite = action === 'block'
        ? (customDomainFilter.value.whitelistedDomains || [])
        : (customDomainFilter.value.blacklistedDomains || []);
    const switchesRule = domains.some((domain) => opposite.indexOf(domain) !== -1);
    if (switchesRule) {
        await ctx.dialog.confirmationDialog(
            undefined,
            'DEVICE_FIREWALL.CARD.CONFIRM_SWITCH.TITLE',
            'DEVICE_FIREWALL.CARD.CONFIRM_SWITCH.TEXT',
            'DEVICE_FIREWALL.CARD.CONFIRM_SWITCH.ACTION.OK',
            'DEVICE_FIREWALL.CARD.CONFIRM_SWITCH.ACTION.CANCEL',
            undefined,
            async () => {
                await applyAction(domains, action);
            }
        );
        return;
    }
    await applyAction(domains, action);
}

function onCustomDomainFilterUpdated(): void {
    void loadCustomDomainFilter();
}

onMounted(() => {
    void loadData();
    unsubSelected = ctx.events.on(EVENTS.DEVICE_SELECTED, () => {
        clearRecordedDomainsOnSwitch();
        void loadData();
    });
    unsubUpdated = ctx.events.on(EVENTS.DEVICE_UPDATED, () => { void loadData(); });
    unsubCustomFilter = ctx.events.on(EVENTS.CUSTOM_DOMAIN_FILTER_UPDATED, onCustomDomainFilterUpdated);
    scrollTimer = setTimeout(() => {
        scrollTimer = undefined;
        ctx.cards.scrollToCard('DEVICE_FIREWALL');
    }, 300);
});

onBeforeUnmount(() => {
    if (scrollTimer !== undefined) {
        clearTimeout(scrollTimer);
    }
    if (unsubSelected) {
        unsubSelected();
    }
    if (unsubUpdated) {
        unsubUpdated();
    }
    if (unsubCustomFilter) {
        unsubCustomFilter();
    }
});
</script>

<template>
    <DashboardCard
        icon="/img/icons/baseline-insert_chart_outlined.svg"
        :card-title="t('DEVICE_FIREWALL.CARD.TITLE')"
        tooltip="DEVICE_FIREWALL.CARD.TOOLTIP"
        :card-id="cardId"
    >
        <template #content>
            <div class="device-firewall-card">
                <div class="firewall-record-toggle">
                    <label class="switch-row">
                        <input
                            v-model="device.domainRecordingEnabled"
                            type="checkbox"
                            class="switch-input"
                            :disabled="!device.enabled"
                            @change="onChangeRecordingEnabled"
                        >
                        <span class="switch-label">
                            {{ device.domainRecordingEnabled && device.enabled
                                ? t('DEVICE_FIREWALL.CARD.RECORDING.ENABLED')
                                : t('DEVICE_FIREWALL.CARD.RECORDING.DISABLED') }}
                        </span>
                    </label>
                </div>
                <div class="firewall-action-row">
                    <button type="button" class="eb-button eb-button-flat" @click="loadData">
                        {{ t('DEVICE_FIREWALL.CARD.ACTION.REFRESH') }}
                    </button>
                    <button
                        v-if="recordedDomains.length > 0"
                        type="button"
                        class="eb-button eb-button-flat"
                        @click="resetRecording"
                    >{{ t('DEVICE_FIREWALL.CARD.ACTION.RESET') }}</button>
                </div>

                <details class="firewall-partial-explanation">
                    <summary>{{ t('DEVICE_FIREWALL.CARD.PARTIAL_HELP.TITLE') }}</summary>
                    <p>{{ t('DEVICE_FIREWALL.CARD.PARTIAL_HELP.TEXT') }}</p>
                </details>

                <template v-if="recordedDomains.length > 0">
                    <fieldset class="firewall-status-filter">
                        <legend class="firewall-status-filter-label">{{ t('DEVICE_FIREWALL.CARD.STATUS_FILTER.LABEL') }}</legend>
                        <div class="firewall-status-options">
                            <label
                                v-for="option in statusFilterOptions"
                                :key="option.value"
                                class="firewall-status-option"
                                :class="{ active: statusFilter === option.value }"
                            >
                                <input
                                    v-model="statusFilter"
                                    class="visually-hidden"
                                    type="radio"
                                    name="firewall-status-filter"
                                    :value="option.value"
                                >
                                <img :class="option.iconClass" :src="option.icon" alt="" aria-hidden="true">
                                <span class="firewall-status-option-label">{{ option.label }}&nbsp;<span class="firewall-status-option-count">({{ option.count }})</span></span>
                            </label>
                        </div>
                    </fieldset>
                    <FilterInput
                        v-model="searchTerm"
                        :placeholder="t('SHARED.FILTER.LABEL')"
                        icon-path="/img/icons/ic_search_black.svg"
                        :aria-label="t('SHARED.FILTER.LABEL')"
                        :clear-aria-label="t('DEVICE_FIREWALL.CARD.ARIA.CLEAR_SEARCH')"
                    />
                    <div class="recorded-domain-list">
                        <div v-for="entry in recordedDomainsFiltered" :key="entry.domain" class="recorded-domain-row">
                            <input
                                v-model="entry.selected"
                                type="checkbox"
                                :aria-label="t('DEVICE_FIREWALL.CARD.ARIA.SELECT_DOMAIN', { domain: entry.domain })"
                            >
                            <button
                                type="button"
                                class="truncate domain-name domain-toggle"
                                :class="{
                                    'recorded-domain-deselected': entry.deselected,
                                    'domain-expanded': isDomainExpanded(entry.domain)
                                }"
                                :aria-expanded="isDomainExpanded(entry.domain)"
                                :title="entry.domain"
                                @click="toggleDomainExpanded(entry.domain)"
                            >{{ entry.domain }}</button>
                            <span class="domain-counters">
                                <span v-if="entry.hasDnsData" class="domain-count" :title="t('DEVICE_FIREWALL.CARD.ROW.DNS_COUNT')">{{ entry.count }} DNS</span>
                                <small v-if="hasPatternCounts(entry)" class="domain-pattern-counts">{{ patternCountsLabel(entry) }}</small>
                                <small v-if="hasLastDnsStatus(entry)" class="domain-last-dns">{{ lastDnsStatusLabel(entry) }}</small>
                            </span>
                            <img
                                v-if="!entry.blocked && !entry.patternFiltered"
                                class="content-ok"
                                src="/img/icons/ic_check_black.svg"
                                :alt="getStatusLabel(entry)"
                                :title="getStatusLabel(entry)"
                            >
                            <img
                                v-else-if="!entry.blocked && entry.patternFiltered"
                                class="orange"
                                src="/img/icons/icons8-filter.svg"
                                :alt="getStatusLabel(entry)"
                                :title="getStatusLabel(entry)"
                            >
                            <img
                                v-else
                                class="content-error"
                                src="/img/icons/ic_block_black.svg"
                                :alt="getStatusLabel(entry)"
                                :title="getStatusLabel(entry)"
                            >
                        </div>
                        <div
                            v-if="recordedDomainsFiltered.length === 0"
                            class="recorded-domain-empty"
                            role="status"
                        >{{ t('DEVICE_FIREWALL.CARD.STATUS_FILTER.EMPTY') }}</div>
                    </div>
                    <div class="firewall-actions">
                        <select
                            v-model="selectedAction"
                            class="dashboard-select"
                            :aria-label="t('DEVICE_FIREWALL.CARD.ARIA.SELECT_ACTION')"
                        >
                            <option value="allow">{{ t('DEVICE_FIREWALL.CARD.ACTION.ALLOW') }}</option>
                            <option value="block">{{ t('DEVICE_FIREWALL.CARD.ACTION.BLOCK') }}</option>
                        </select>
                        <button
                            type="button"
                            class="eb-button eb-button-flat"
                            :disabled="selectedDomainCount === 0"
                            @click="applyChanges"
                        >{{ t('DEVICE_FIREWALL.CARD.ACTION.APPLY') }}</button>
                        <span
                            v-if="selectedDomainCount > 0"
                            class="firewall-selection-summary"
                            aria-live="polite"
                        >{{ t('DEVICE_FIREWALL.CARD.SELECTION.COUNT', { numberOfDomains: selectedDomainCount }) }}</span>
                    </div>
                    <p v-if="actionError" class="firewall-error" role="alert">{{ actionError }}</p>
                </template>

                <div v-if="showLegend" class="firewall-legend">
                    <div><img class="content-ok" src="/img/icons/ic_check_black.svg" alt=""><span>{{ t('DEVICE_FIREWALL.CARD.LEGEND.PASS') }}</span></div>
                    <div><img class="orange" src="/img/icons/icons8-filter.svg" alt=""><span>{{ t('DEVICE_FIREWALL.CARD.LEGEND.FILTER') }}</span></div>
                    <div><img class="content-error" src="/img/icons/ic_block_black.svg" alt=""><span>{{ t('DEVICE_FIREWALL.CARD.LEGEND.BLOCK') }}</span></div>
                    <p class="firewall-legend-partial-hint">{{ t('DEVICE_FIREWALL.CARD.LEGEND.PARTIAL_HINT') }}</p>
                </div>
            </div>
        </template>
        <template #actions>
            <button
                v-if="!showLegend"
                type="button"
                class="eb-button eb-button-flat"
                @click="setShowLegend(true)"
            >{{ t('DEVICE_FIREWALL.CARD.ACTION.LEGEND_SHOW') }}</button>
            <button
                v-else
                type="button"
                class="eb-button eb-button-flat"
                @click="setShowLegend(false)"
            >{{ t('DEVICE_FIREWALL.CARD.ACTION.LEGEND_HIDE') }}</button>
        </template>
    </DashboardCard>
</template>
