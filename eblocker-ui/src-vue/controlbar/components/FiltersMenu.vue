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
import { computed, inject, onMounted, reactive, ref } from 'vue';
import { controlbarContextKey } from '../context';
import { useDropdown } from '../composables/useDropdown';
import type { FilterMode } from '../services/DeviceService';
import type {
    ControlbarDevice,
    DnsBlockings,
    FilterBlockedDomain,
    FilterConfig
} from '../types';
import { formatBlockedUrl, type BlockedUrlStructure } from '../utils/blockedUrlFormat';
import BlockedUrlParams from './BlockedUrlParams.vue';
import ControlbarButton from './ControlbarButton.vue';

const props = defineProps<{ kind: 'trackers' | 'ads' }>();

const ctx = inject(controlbarContextKey)!;
const t = ctx.i18n.t;

const dropdownLabel = computed(() => props.kind === 'trackers'
    ? 'CONTROLBAR.MENU.TRACKERS.MENU.LABEL_BLOCK_GLOBAL'
    : 'CONTROLBAR.MENU.ADS.MENU.LABEL_BLOCK_GLOBAL');
const { rootRef, isOpen, toggleSelect } = useDropdown(dropdownLabel.value);

const blockingVars = reactive({
    blockGlobally: true,
    allowLocally: false
});
const filterMode = ref<FilterMode | undefined>(undefined);
const filterConfig = ref<FilterConfig | undefined>(undefined);
const whitelistConfig = ref<unknown>(undefined);
const numBlocked = ref<number | null | undefined>(0);
const blockedList = ref<FilterBlockedDomain[]>([]);
const dnsBlockings = ref<DnsBlockings | undefined>(undefined);
const device = ref<ControlbarDevice | undefined>(undefined);
const globalSslStatus = ref<boolean | undefined>(undefined);

const imageLabelKey = computed(() => props.kind === 'trackers'
    ? 'CONTROLBAR.MENU.TRACKERS.LABEL'
    : 'CONTROLBAR.MENU.ADS.LABEL');
const imageUrl = computed(() => props.kind === 'trackers'
    ? '/img/icons/ic_visibility_on.svg'
    : '/img/icons/ic_view_quilt_black.svg');
const labelBlockGlobalKey = computed(() => props.kind === 'trackers'
    ? 'CONTROLBAR.MENU.TRACKERS.MENU.LABEL_BLOCK_GLOBAL'
    : 'CONTROLBAR.MENU.ADS.MENU.LABEL_BLOCK_GLOBAL');
const labelAllowLocalKey = computed(() => props.kind === 'trackers'
    ? 'CONTROLBAR.MENU.TRACKERS.MENU.LABEL_ALLOW_LOCAL'
    : 'CONTROLBAR.MENU.ADS.MENU.LABEL_ALLOW_LOCAL');
const labelBlockedKey = computed(() => props.kind === 'trackers'
    ? 'CONTROLBAR.MENU.TRACKERS.MENU.LABEL_BLOCKED'
    : 'CONTROLBAR.MENU.ADS.MENU.LABEL_BLOCKED');

const badgeNumberForButton = computed(() =>
    filterMode.value === 'ADVANCED' || filterMode.value === 'PLUG_AND_PLAY'
        ? numBlocked.value
        : undefined);

const isButtonDisabled = computed(() => Boolean(blockingVars.allowLocally) ||
    !blockingVars.blockGlobally ||
    filterMode.value === 'NONE');

const tooltipKey = computed<string | undefined>(() => {
    if (filterMode.value === 'NONE') {
        // Legacy trackers component uses the ADS key here; both texts are nearly identical.
        return props.kind === 'trackers'
            ? 'CONTROLBAR.MENU.ADS.TOOLTIP_NO_FILTER'
            : 'CONTROLBAR.MENU.ADS.TOOLTIP_NO_FILTER';
    }
    if (!blockingVars.blockGlobally) {
        return props.kind === 'trackers'
            ? 'CONTROLBAR.MENU.TRACKERS.TOOLTIP_ALLOW_GLOBAL'
            : 'CONTROLBAR.MENU.ADS.TOOLTIP_ALLOW_GLOBAL';
    }
    if (filterMode.value === 'ADVANCED') {
        if (blockingVars.allowLocally) {
            return props.kind === 'trackers'
                ? 'CONTROLBAR.MENU.TRACKERS.TOOLTIP_ALLOW_LOCAL'
                : 'CONTROLBAR.MENU.ADS.TOOLTIP_ALLOW_LOCAL';
        }
        return props.kind === 'trackers'
            ? 'CONTROLBAR.MENU.TRACKERS.TOOLTIP_BLOCK'
            : 'CONTROLBAR.MENU.ADS.TOOLTIP_BLOCK';
    }
    if (filterMode.value === 'PLUG_AND_PLAY') {
        return 'CONTROLBAR.MENU.TRACKERS.TOOLTIP_BLOCK_DNS';
    }
    return undefined;
});

const tooltip = computed<string | undefined>(() =>
    tooltipKey.value ? t(tooltipKey.value, { param: numBlocked.value }) : undefined);

const sortedBlockedList = computed(() => blockedList.value.slice().sort((a, b) => {
    return String(a.url).localeCompare(String(b.url));
}));

const expandedDomains = ref<Record<string, boolean>>({});

function isDomainExpanded(domainUrl: string): boolean {
    return Boolean(expandedDomains.value[domainUrl]);
}

function toggleDomain(domainUrl: string): void {
    expandedDomains.value = {
        ...expandedDomains.value,
        [domainUrl]: !expandedDomains.value[domainUrl]
    };
}

function onDomainRowKeydown(event: KeyboardEvent, domainUrl: string): void {
    if (event.altKey || event.ctrlKey || event.metaKey) {
        return;
    }
    if (event.key !== 'Enter' && event.key !== ' ' && event.key !== 'Spacebar') {
        return;
    }
    event.preventDefault();
    if (!event.repeat) {
        toggleDomain(domainUrl);
    }
}

function domainDetailsId(index: number): string {
    return `filters-domain-details-${props.kind}-${index}`;
}

function domainUrls(domain: FilterBlockedDomain): string[] {
    return Array.isArray(domain.urls) ? domain.urls : [];
}

const formattedBlockedUrls = computed(() => {
    const formatted = new Map<FilterBlockedDomain, BlockedUrlStructure[]>();
    sortedBlockedList.value.forEach((domain) => {
        formatted.set(domain, domainUrls(domain).map((url) => formatBlockedUrl(url)));
    });
    return formatted;
});

function formattedUrls(domain: FilterBlockedDomain): BlockedUrlStructure[] {
    return formattedBlockedUrls.value.get(domain) ?? [];
}

function domainToggleTitle(domain: FilterBlockedDomain): string {
    return t('CONTROLBAR.DROPDOWN_FILTERS.SHOW_BLOCKED_REQUESTS', { domain: domain.url });
}

function getTooltip(): string | undefined {
    return tooltipKey.value;
}

async function blockGloballyFn(value: boolean): Promise<void> {
    blockingVars.blockGlobally = value;
    if (filterMode.value === 'PLUG_AND_PLAY' || filterMode.value === 'PLUG_AND_PLAY_NO_SSL') {
        if (props.kind === 'trackers') {
            await ctx.device.updatePlugAndPlayTrackersEnabledStatus(device.value?.id, value);
        } else {
            await ctx.device.updatePlugAndPlayAdsEnabledStatus(device.value?.id, value);
        }
    } else if (filterMode.value === 'ADVANCED') {
        if (props.kind === 'trackers') {
            ctx.filter.setFilterConfigBlockTracker(value);
        } else {
            ctx.filter.setFilterConfigBlockAds(value);
        }
        try {
            await ctx.filter.saveFilterConfig();
            blockingVars.blockGlobally = value;
        } catch (error) {
            ctx.logger.error('Not updating global filter config due to server error: ', error);
        }
    }
}

async function allowLocallyFn(value: boolean): Promise<void> {
    blockingVars.allowLocally = value;
    if (props.kind === 'trackers') {
        ctx.whitelist.setWhitelistTracker(value);
    } else {
        ctx.whitelist.setWhitelistAds(value);
    }
    try {
        await ctx.whitelist.setWhitelist();
        blockingVars.allowLocally = value;
    } catch (error) {
        ctx.logger.error('Not updating local whitelist setting due to server error: ', error);
    }
}

function onBlockGloballyChange(event: Event): void {
    const checked = (event.target as HTMLInputElement).checked;
    void blockGloballyFn(checked);
}

function onAllowLocallyChange(event: Event): void {
    const checked = (event.target as HTMLInputElement).checked;
    void allowLocallyFn(checked);
}

function navigateToConsole(): void {
    ctx.console.goToConsole(false);
}

function getBlockedList(): Promise<void> {
    const request = props.kind === 'trackers'
        ? ctx.filter.getBlockedTrackers()
        : ctx.filter.getBlockedAds();
    return request.then((response) => {
        blockedList.value = ctx.filter.processUrls(Array.isArray(response.data) ? response.data : []);
        expandedDomains.value = {};
    }, () => undefined);
}

function getFilterStats(): Promise<void> {
    return ctx.filter.getFilterStats().then((response) => {
        const stats = response.data;
        numBlocked.value = stats !== undefined && stats !== null
            ? (props.kind === 'trackers' ? stats.trackingsBlockedOnPage : stats.adsBlockedOnPage)
            : null;
    }, () => undefined);
}

function getFilterConfig(): Promise<void> {
    return ctx.filter.getFilterConfig().then((response) => {
        if (response !== undefined && response.data !== undefined && response.data !== null) {
            filterConfig.value = response.data;
            blockingVars.blockGlobally = props.kind === 'trackers'
                ? Boolean(filterConfig.value.blockTrackings)
                : Boolean(filterConfig.value.blockAds);
        } else {
            ctx.logger.error('Unable to get filter config, response is undefined.');
        }
    }, (error) => {
        ctx.logger.error('Error loading filters config: ', error);
    });
}

function getWhitelist(): Promise<void> {
    return ctx.whitelist.getWhitelist().then((response) => {
        whitelistConfig.value = response.data;
        blockingVars.allowLocally = props.kind === 'trackers'
            ? Boolean(response.data ? response.data.trackers : undefined)
            : Boolean(response.data ? response.data.ads : undefined);
    }, (error) => {
        if (props.kind === 'trackers') {
            ctx.logger.error('Unable to get whitelist: ', error);
        }
    });
}

async function getFilterStatistics(): Promise<void> {
    try {
        const response = await ctx.device.getDevice();
        device.value = response.data || {};
        filterMode.value = ctx.device.getFilterMode(
            device.value.filterMode,
            globalSslStatus.value,
            device.value
        );
        if (filterMode.value === 'PLUG_AND_PLAY_NO_SSL') {
            blockingVars.blockGlobally = props.kind === 'trackers'
                ? Boolean(device.value.filterTrackersEnabled)
                : Boolean(device.value.filterAdsEnabled);
            try {
                const statistics = await ctx.dnsStatistics.getStatistics(21, 1, 'dns');
                const bins = Array.isArray(statistics.bins) ? statistics.bins : [];
                if (statistics.summary && typeof statistics.summary === 'object') {
                    const listType = props.kind === 'trackers' ? 'TRACKERS' : 'ADS';
                    const lastTwenty = ctx.dnsStatistics.getBlockedInLastMinutes(bins, 20, listType);
                    const lastTen = ctx.dnsStatistics.getBlockedInLastMinutes(bins, 10, listType);
                    const lastMin = ctx.dnsStatistics.getBlockedInLastMinutes(bins, 1, listType);
                    dnsBlockings.value = { twenty: lastTwenty, ten: lastTen, one: lastMin };
                }
            } catch (error) {
                ctx.logger.error('No DNS summary found.', error);
            }
        } else {
            await Promise.all([
                getWhitelist(),
                getFilterConfig(),
                getFilterStats(),
                getBlockedList()
            ]);
        }
    } catch (error) {
        // Error is logged by the service.
    }
}

onMounted(async () => {
    try {
        const response = await ctx.ssl.getSslStatus();
        globalSslStatus.value = response.data ? response.data.globalSslStatus : undefined;
    } catch (error) {
        globalSslStatus.value = false;
    }
    await getFilterStatistics();
});

defineExpose({
    getTooltip,
    getBlockedAds: getBlockedList,
    getBlockedTrackers: getBlockedList,
    blockGloballyFn,
    allowLocallyFn,
    blockingVars,
    filterMode,
    numBlocked,
    blockedList,
    dnsBlockings
});
</script>

<template>
    <div ref="rootRef" class="controlbar-dropdown-root">
        <ControlbarButton
            :label="t(imageLabelKey)"
            :image-url="imageUrl"
            :badge-number="badgeNumberForButton"
            :is-disabled="isButtonDisabled"
            :tooltip="tooltip"
            :tooltip-disabled="isOpen"
            has-popup
            :expanded="isOpen"
            @click="toggleSelect"
        />

        <div v-show="isOpen" class="controlbar-dropdown-menu filters-menu" role="menu">
            <!-- FILTERS ARE DISABLED -->
            <div v-if="filterMode === 'NONE'" class="controlbar-dropdown-all-options filters-disabled">
                <div class="filters-disabled-text">
                    <span>{{ t('CONTROLBAR.DROPDOWN_FILTERS.LABEL_FILTERS_DISABLED') }}</span>
                </div>
                <div class="controlbar-divider"></div>
                <div class="filters-disabled-action">
                    <button type="button" class="controlbar-text-button" @click="navigateToConsole">
                        {{ t('CONTROLBAR.DROPDOWN_FILTERS.LABEL_ENABLE_FILTERS') }}
                    </button>
                </div>
            </div>

            <!-- FILTERS ARE ENABLED -->
            <div v-else class="controlbar-dropdown-all-options">
                <div class="filters-global-row">
                    <label class="controlbar-checkbox-label">
                        <input
                            type="checkbox"
                            :checked="Boolean(blockingVars.blockGlobally)"
                            @change="onBlockGloballyChange"
                        >
                        <span>{{ t(labelBlockGlobalKey) }}</span>
                    </label>
                </div>

                <template
                    v-if="(blockingVars.blockGlobally && filterMode === 'ADVANCED') || filterMode === 'PLUG_AND_PLAY'"
                >
                    <div class="controlbar-divider"></div>

                    <div v-if="filterMode === 'ADVANCED'" class="filters-allow-local">
                        <div>
                            <span>{{ t(labelAllowLocalKey) }}</span>
                        </div>
                        <div class="filters-allow-local-checkbox">
                            <label class="controlbar-checkbox-label">
                                <input
                                    type="checkbox"
                                    :checked="Boolean(blockingVars.allowLocally)"
                                    @change="onAllowLocallyChange"
                                >
                                <span>{{ t('CONTROLBAR.DROPDOWN_FILTERS.ALLOW_ON_THIS_WEBSITE') }}</span>
                            </label>
                        </div>
                    </div>

                    <div v-if="filterMode === 'ADVANCED'" class="controlbar-divider"></div>

                    <div class="filters-blocked">
                        <div class="filters-blocked-label">
                            <span>{{ t(labelBlockedKey) }}</span>
                        </div>
                        <div class="filters-blocked-row">
                            <span class="filters-col-spacer"></span>
                            <span class="filters-col-label">
                                {{ t('CONTROLBAR.DROPDOWN_FILTERS.FOUND_ON_THIS_PAGE') }}
                            </span>
                            <span class="filters-col-value">{{ badgeNumberForButton }}</span>
                        </div>
                    </div>

                    <div v-if="(badgeNumberForButton ?? 0) > 0" class="controlbar-divider"></div>

                    <div v-if="(badgeNumberForButton ?? 0) > 0" class="filters-domain-list">
                        <div
                            v-for="(domain, index) in sortedBlockedList"
                            :key="domain.url"
                            class="filters-domain-item"
                        >
                            <button
                                type="button"
                                class="filters-domain-row filters-domain-toggle"
                                :title="domainToggleTitle(domain)"
                                :aria-expanded="isDomainExpanded(domain.url)"
                                :aria-controls="domainDetailsId(index)"
                                @click="toggleDomain(domain.url)"
                                @keydown="onDomainRowKeydown($event, domain.url)"
                            >
                                <span class="filters-col-spacer"></span>
                                <span class="filters-col-domain">
                                    <span class="truncate filter-domain">{{ domain.url }}</span>
                                </span>
                                <span class="filters-col-count">{{ domain.countBlocked }}</span>
                                <span class="filters-domain-chevron" aria-hidden="true"></span>
                            </button>
                            <div
                                v-show="isDomainExpanded(domain.url)"
                                :id="domainDetailsId(index)"
                                class="filters-domain-details"
                                role="region"
                                :aria-label="t('CONTROLBAR.DROPDOWN_FILTERS.BLOCKED_REQUESTS')"
                            >
                                <ul class="filters-blocked-url-list">
                                    <li
                                        v-for="(blockedUrl, urlIndex) in formattedUrls(domain)"
                                        :key="urlIndex"
                                        class="filters-blocked-url"
                                    >
                                        <div
                                            v-if="blockedUrl.origin"
                                            class="filters-blocked-url-origin"
                                            :title="blockedUrl.origin"
                                        >{{ blockedUrl.origin }}</div>
                                        <div
                                            v-if="blockedUrl.path"
                                            class="filters-blocked-url-path"
                                            :title="blockedUrl.fullPath"
                                        >{{ blockedUrl.path }}</div>
                                        <BlockedUrlParams v-if="blockedUrl.query.length" :params="blockedUrl.query" />
                                        <template v-if="blockedUrl.fragment">
                                            <div class="filters-blocked-url-fragment">
                                                <span class="filters-blocked-url-fragment-label">#</span>
                                                <span
                                                    v-if="blockedUrl.fragment.text"
                                                    class="filters-blocked-url-fragment-text"
                                                    :title="blockedUrl.fragment.fullText"
                                                >{{ blockedUrl.fragment.text }}</span>
                                            </div>
                                            <BlockedUrlParams
                                                v-if="blockedUrl.fragment.params.length"
                                                :params="blockedUrl.fragment.params"
                                            />
                                        </template>
                                    </li>
                                </ul>
                            </div>
                        </div>
                    </div>
                </template>

                <template v-if="blockingVars.blockGlobally && filterMode === 'PLUG_AND_PLAY_NO_SSL'">
                    <div class="controlbar-divider"></div>
                    <div class="filters-blocked">
                        <div class="filters-blocked-label">
                            <span>{{ t(labelBlockedKey) }}</span>
                        </div>
                        <div class="filters-blocked-row">
                            <span class="filters-col-spacer"></span>
                            <span class="filters-col-label">
                                {{ t('CONTROLBAR.DROPDOWN_FILTERS.LABEL_LAST_MINUTE') }}
                            </span>
                            <span class="filters-col-value">{{ dnsBlockings ? dnsBlockings.one : '' }}</span>
                        </div>
                        <div class="filters-blocked-row">
                            <span class="filters-col-spacer"></span>
                            <span class="filters-col-label">
                                {{ t('CONTROLBAR.DROPDOWN_FILTERS.LABEL_TEN_MINUTE') }}
                            </span>
                            <span class="filters-col-value">{{ dnsBlockings ? dnsBlockings.ten : '' }}</span>
                        </div>
                    </div>
                </template>
            </div>
        </div>
    </div>
</template>
