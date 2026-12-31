<script setup lang="ts">
import { inject, nextTick, ref } from 'vue';
import { settingsContextKey } from '../../context';
import { STATES } from '../../states';
import DeveloperAccessTab from '../developer/DeveloperAccessTab.vue';
import DeveloperCertificatesTab from '../developer/DeveloperCertificatesTab.vue';
import DeveloperLogsTab from '../developer/DeveloperLogsTab.vue';
import DeveloperServicesTab from '../developer/DeveloperServicesTab.vue';
import DeveloperToolsTab from '../developer/DeveloperToolsTab.vue';
import DeveloperWireGuardTab from '../developer/DeveloperWireGuardTab.vue';

const TABS = ['access', 'logs', 'services', 'certificates', 'tools', 'wireguard'] as const;
type DeveloperTab = typeof TABS[number];

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const emit = defineEmits<{ (e: 'openDeveloperConsole'): void }>();

const selectedTab = ref<DeveloperTab>('access');

function selectTab(tab: DeveloperTab): void {
    selectedTab.value = tab;
}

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
                    v-else
                    id="developer-panel-wireguard"
                    role="tabpanel"
                    aria-labelledby="developer-tab-wireguard"
                    tabindex="0"
                >
                    <DeveloperWireGuardTab />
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
