<script setup lang="ts">
import { inject, nextTick, onMounted, ref, watch } from 'vue';
import { settingsContextKey } from '../../context';
import { STATES } from '../../states';
import DeveloperAccessTab from '../developer/DeveloperAccessTab.vue';
import DeveloperCertificatesTab from '../developer/DeveloperCertificatesTab.vue';
import DeveloperLogsTab from '../developer/DeveloperLogsTab.vue';
import DeveloperServicesTab from '../developer/DeveloperServicesTab.vue';
import DeveloperToolsTab from '../developer/DeveloperToolsTab.vue';
import DeveloperWireGuardTab from '../developer/DeveloperWireGuardTab.vue';
import StatisticsHubTab from '../developer/StatisticsHubTab.vue';
import { isStatisticsView } from '../../services/statistics';

const TABS = ['access', 'logs', 'services', 'certificates', 'tools', 'wireguard', 'statistics'] as const;
type DeveloperTab = typeof TABS[number];

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const emit = defineEmits<{ (e: 'openDeveloperConsole'): void }>();

function parseHashQuery(): Record<string, string> {
    if (typeof window === 'undefined' || !window.location.hash) {
        return {};
    }
    const hash = window.location.hash;
    const index = hash.indexOf('?');
    if (index === -1) {
        return {};
    }
    const result: Record<string, string> = {};
    hash.slice(index + 1).split('&').forEach((pair) => {
        if (!pair) {
            return;
        }
        const eq = pair.indexOf('=');
        const key = eq === -1 ? pair : pair.slice(0, eq);
        const value = eq === -1 ? '' : pair.slice(eq + 1);
        try {
            result[decodeURIComponent(key.replace(/\+/g, ' '))] = decodeURIComponent(value.replace(/\+/g, ' '));
        } catch (e) {
            result[key] = value;
        }
    });
    return result;
}

function hashOwnsDeveloperQuery(): boolean {
    if (typeof window === 'undefined') {
        return false;
    }
    const hash = window.location.hash || '';
    return hash.length > 0 && /^#!?\/developer(?:\/)?(?:\?|$)/.test(hash);
}

function currentRouteQuery(): Record<string, string> {
    // The hash is updated via history.replaceState, which does not update
    // router.current. Prefer the current hash as the single source of truth
    // on the developer route instead of merging a stale boot query.
    if (hashOwnsDeveloperQuery()) {
        return parseHashQuery();
    }
    const current = ctx.router?.current?.value;
    const paramsQuery = current && current.params && typeof current.params.query === 'object'
        ? current.params.query as Record<string, string>
        : {};
    const directQuery = current && current.query && typeof current.query === 'object'
        ? current.query as Record<string, string>
        : {};
    return { ...paramsQuery, ...directQuery };
}

function requestedStatisticsTab(): boolean {
    const query = currentRouteQuery();
    return query.tab === 'statistics' || isStatisticsView(query.view);
}

const selectedTab = ref<DeveloperTab>(requestedStatisticsTab() ? 'statistics' : 'access');

function updateDeveloperUrlQuery(patch: Record<string, string | null>): void {
    if (typeof window === 'undefined') {
        return;
    }
    const location = window.location;
    const hash = location.hash || '';
    if (!hash || !hash.includes('developer')) {
        return;
    }
    const queryIndex = hash.indexOf('?');
    const hashPath = queryIndex === -1 ? hash : hash.slice(0, queryIndex);
    const query = parseHashQuery();
    Object.keys(patch).forEach((key) => {
        const value = patch[key];
        if (value === null || value === undefined || value === '') {
            delete query[key];
        } else {
            query[key] = String(value);
        }
    });
    const qs = Object.keys(query)
        .map((key) => encodeURIComponent(key) + '=' + encodeURIComponent(query[key]))
        .join('&');
    window.history.replaceState(null, '', location.pathname + location.search + hashPath + (qs ? '?' + qs : ''));
}

function selectTab(tab: DeveloperTab): void {
    selectedTab.value = tab;
    if (tab === 'statistics') {
        updateDeveloperUrlQuery({ tab: 'statistics' });
    } else {
        updateDeveloperUrlQuery({ tab: null, view: null });
    }
}

watch(() => ctx.router?.current?.value?.query, () => {
    if (requestedStatisticsTab()) {
        selectedTab.value = 'statistics';
    }
});

onMounted(() => {
    if (requestedStatisticsTab()) {
        selectedTab.value = 'statistics';
        updateDeveloperUrlQuery({ tab: 'statistics' });
    }
});

function onTabKeydown(event: KeyboardEvent, tab: DeveloperTab): void {
    const index = TABS.indexOf(tab);
    let nextIndex = index;
    if (event.key === 'ArrowRight') {
        nextIndex = (index + 1) % TABS.length;
    } else if (event.key === 'ArrowLeft') {
        nextIndex = (index - 1 + TABS.length) % TABS.length;
    } else if (event.key === 'Home') {
        nextIndex = 0;
    } else if (event.key === 'End') {
        nextIndex = TABS.length - 1;
    } else {
        return;
    }
    event.preventDefault();
    selectedTab.value = TABS[nextIndex];
    void nextTick(() => {
        const element = document.getElementById('developer-tab-' + TABS[nextIndex]);
        if (element instanceof HTMLElement) {
            element.focus();
        }
    });
}

function onOpenConsole(): void {
    emit('openDeveloperConsole');
    ctx.router.goToState(STATES.DEVELOPER_CONSOLE);
}
</script>

<template>
    <div class="settings-child-view settings-developer-view">
        <div class="settings-developer-header">
            <h3>{{ i18n.t('ADMINCONSOLE.DEVELOPER.PAGE.TITLE') }}</h3>
            <p class="settings-info-text">{{ i18n.t('ADMINCONSOLE.DEVELOPER.PAGE.SUBTITLE') }}</p>
        </div>
        <div class="settings-tab-container">
            <div class="settings-tabs" role="tablist" :aria-label="i18n.t('ADMINCONSOLE.DEVELOPER.PAGE.TITLE')">
                <button
                    v-for="tab in TABS"
                    :id="'developer-tab-' + tab"
                    :key="tab"
                    type="button"
                    role="tab"
                    class="settings-tab"
                    :class="{ 'is-active': selectedTab === tab }"
                    :aria-selected="selectedTab === tab"
                    :aria-controls="'developer-panel-' + tab"
                    :tabindex="selectedTab === tab ? 0 : -1"
                    @click="selectTab(tab)"
                    @keydown="onTabKeydown($event, tab)"
                >
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.TABS.' + tab.toUpperCase()) }}
                </button>
            </div>
            <div class="settings-tab-body">
                <div
                    v-if="selectedTab === 'access'"
                    id="developer-panel-access"
                    role="tabpanel"
                    aria-labelledby="developer-tab-access"
                    tabindex="0"
                >
                    <DeveloperAccessTab @open-console="onOpenConsole" />
                </div>
                <div
                    v-else-if="selectedTab === 'logs'"
                    id="developer-panel-logs"
                    role="tabpanel"
                    aria-labelledby="developer-tab-logs"
                    tabindex="0"
                >
                    <DeveloperLogsTab />
                </div>
                <div
                    v-else-if="selectedTab === 'services'"
                    id="developer-panel-services"
                    role="tabpanel"
                    aria-labelledby="developer-tab-services"
                    tabindex="0"
                >
                    <DeveloperServicesTab />
                </div>
                <div
                    v-else-if="selectedTab === 'certificates'"
                    id="developer-panel-certificates"
                    role="tabpanel"
                    aria-labelledby="developer-tab-certificates"
                    tabindex="0"
                >
                    <DeveloperCertificatesTab />
                </div>
                <div
                    v-else-if="selectedTab === 'tools'"
                    id="developer-panel-tools"
                    role="tabpanel"
                    aria-labelledby="developer-tab-tools"
                    tabindex="0"
                >
                    <DeveloperToolsTab />
                </div>
                <div
                    v-else-if="selectedTab === 'wireguard'"
                    id="developer-panel-wireguard"
                    role="tabpanel"
                    aria-labelledby="developer-tab-wireguard"
                    tabindex="0"
                >
                    <DeveloperWireGuardTab />
                </div>
                <div
                    v-else
                    id="developer-panel-statistics"
                    role="tabpanel"
                    aria-labelledby="developer-tab-statistics"
                    tabindex="0"
                >
                    <StatisticsHubTab />
                </div>
            </div>
        </div>
    </div>
</template>

<style scoped>
.settings-developer-header p {
    margin: 4px 0 0;
}
</style>
