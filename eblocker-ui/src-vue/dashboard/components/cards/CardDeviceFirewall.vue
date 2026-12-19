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

const recordedDomains = ref<RecordedDomainEntry[]>([]);
const device = ref<DashboardDevice>({});
const patternFiltered = ref<Record<string, boolean>>({});
const showLegend = ref(false);
const customDomainFilter = ref<CustomDomainFilter>(ctx.customDomainFilter.emptyFilter());
const selectedAction = ref('block');
const searchProps = ['domain'];
const searchTerm = ref('');
let scrollTimer: ReturnType<typeof setTimeout> | undefined;
let unsubSelected: (() => void) | undefined;
let unsubUpdated: (() => void) | undefined;
let unsubCustomFilter: (() => void) | undefined;

const recordedDomainsFiltered = computed(() => ebFilter(recordedDomains.value, searchTerm.value, searchProps));
const anyDomainSelected = computed(() => recordedDomains.value.some((entry) => entry.selected === true));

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
        copy.count = Math.max(copy.count, (copy.patternBlocked || 0) + (copy.patternPassed || 0));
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
}

async function loadCustomDomainFilter(): Promise<CustomDomainFilter | undefined> {
    try {
        const response = await ctx.customDomainFilter.getCustomDomainFilter(true);
        customDomainFilter.value = response.data || ctx.customDomainFilter.emptyFilter();
        return customDomainFilter.value;
    } catch (reason) {
        ctx.logger.error('Could not get custom domain filter', reason);
        return undefined;
    }
}

async function loadDevice(): Promise<void> {
    const selected = ctx.deviceSelector.getSelectedDevice();
    device.value = selected ? { ...selected } : {};
    if (!device.value.id) {
        return;
    }
    try {
        const response = await ctx.domainRecorder.getRecordedDomains(device.value.id);
        const data = response.data || {};
        const list: RecordedDomainEntry[] = [];
        Object.keys(data).forEach((domain) => {
            const elem = data[domain];
            list.push({
                domain,
                count: elem.count || 0,
                blocked: elem.blocked,
                patternBlocked: elem.patternBlocked || 0,
                patternPassed: elem.patternPassed || 0
            });
        });
        recordedDomains.value = list;
    } catch (reason) {
        ctx.logger.error('Could not get recorded domains', reason);
    }
}

async function loadData(): Promise<void> {
    const results = await Promise.allSettled([loadDevice(), loadCustomDomainFilter()]);
    if (results[0].status === 'fulfilled') {
        processRecordedDomains();
    }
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

async function applyChanges(): Promise<void> {
    const selectedDomains = recordedDomainsFiltered.value.filter((entry) => entry.selected === true);
    const domains = selectedDomains.map((entry) => entry.domain);
    let toastKey = 'DEVICE_FIREWALL.CARD.MESSAGE.';
    if (selectedAction.value === 'block') {
        const list = (customDomainFilter.value.blacklistedDomains || []).slice();
        appendDomains(list, domains);
        toastKey += 'BLOCK';
        try {
            await ctx.customDomainFilter.updateBlocklist(list);
            customDomainFilter.value.blacklistedDomains = list;
            ctx.events.emit(EVENTS.CUSTOM_DOMAIN_FILTER_UPDATED);
            deselectDomains();
            notifyUser(toastKey, domains.length);
        } catch (reason) {
            ctx.logger.error('Failed to apply changes:block: ' + domains, reason);
        }
    } else if (selectedAction.value === 'allow') {
        const list = (customDomainFilter.value.whitelistedDomains || []).slice();
        appendDomains(list, domains);
        toastKey += 'ALLOW';
        try {
            await ctx.customDomainFilter.updatePasslist(list);
            customDomainFilter.value.whitelistedDomains = list;
            ctx.events.emit(EVENTS.CUSTOM_DOMAIN_FILTER_UPDATED);
            deselectDomains();
            notifyUser(toastKey, domains.length);
        } catch (reason) {
            ctx.logger.error('Failed to apply changes:allow: ' + domains, reason);
        }
    } else {
        ctx.logger.error('Unexpected action to apply to domains: ' + selectedAction.value);
    }
}

function onCustomDomainFilterUpdated(): void {
    void loadCustomDomainFilter();
}

onMounted(() => {
    void loadData();
    unsubSelected = ctx.events.on(EVENTS.DEVICE_SELECTED, () => { void loadData(); });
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

                <template v-if="recordedDomains.length > 0">
                    <FilterInput
                        v-model="searchTerm"
                        :placeholder="t('SHARED.FILTER.LABEL')"
                        icon-path="/img/icons/ic_search_black.svg"
                        :aria-label="t('SHARED.FILTER.LABEL')"
                    />
                    <div class="recorded-domain-list">
                        <div v-for="entry in recordedDomainsFiltered" :key="entry.domain" class="recorded-domain-row">
                            <input
                                v-model="entry.selected"
                                type="checkbox"
                                aria-label="Select entry"
                            >
                            <span
                                class="truncate domain-name"
                                :class="{ 'recorded-domain-deselected': entry.deselected }"
                                :title="entry.domain"
                            >{{ entry.domain }}</span>
                            <span class="domain-count">{{ entry.count }}</span>
                            <img
                                v-if="!entry.blocked && !entry.patternFiltered"
                                class="content-ok"
                                src="/img/icons/ic_check_black.svg"
                                alt=""
                                aria-hidden="true"
                            >
                            <img
                                v-else-if="!entry.blocked && entry.patternFiltered"
                                class="orange"
                                src="/img/icons/icons8-filter.svg"
                                alt=""
                                aria-hidden="true"
                            >
                            <img
                                v-else
                                class="content-error"
                                src="/img/icons/ic_block_black.svg"
                                alt=""
                                aria-hidden="true"
                            >
                        </div>
                    </div>
                    <div class="firewall-actions">
                        <select v-model="selectedAction" class="dashboard-select" aria-label="Select action">
                            <option value="allow">{{ t('DEVICE_FIREWALL.CARD.ACTION.ALLOW') }}</option>
                            <option value="block">{{ t('DEVICE_FIREWALL.CARD.ACTION.BLOCK') }}</option>
                        </select>
                        <button
                            type="button"
                            class="eb-button eb-button-flat"
                            :disabled="!anyDomainSelected"
                            @click="applyChanges"
                        >{{ t('DEVICE_FIREWALL.CARD.ACTION.APPLY') }}</button>
                    </div>
                </template>

                <div v-if="showLegend" class="firewall-legend">
                    <div><img class="content-ok" src="/img/icons/ic_check_black.svg" alt=""><span>{{ t('DEVICE_FIREWALL.CARD.LEGEND.PASS') }}</span></div>
                    <div><img class="orange" src="/img/icons/icons8-filter.svg" alt=""><span>{{ t('DEVICE_FIREWALL.CARD.LEGEND.FILTER') }}</span></div>
                    <div><img class="content-error" src="/img/icons/ic_block_black.svg" alt=""><span>{{ t('DEVICE_FIREWALL.CARD.LEGEND.BLOCK') }}</span></div>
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
