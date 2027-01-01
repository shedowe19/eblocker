<script setup lang="ts">
import { inject, nextTick, ref } from 'vue';
import { settingsContextKey } from '../../context';
import DeveloperWireGuardProviderTab from './DeveloperWireGuardProviderTab.vue';
import DeveloperWireGuardServerTab from './DeveloperWireGuardServerTab.vue';

const SUBTABS = ['server', 'provider'] as const;
type WireGuardSubTab = typeof SUBTABS[number];

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

const selectedSubTab = ref<WireGuardSubTab>('server');

function selectSubTab(tab: WireGuardSubTab): void {
    selectedSubTab.value = tab;
}

function onSubTabKeydown(event: KeyboardEvent, tab: WireGuardSubTab): void {
    const index = SUBTABS.indexOf(tab);
    let nextIndex = index;
    if (event.key === 'ArrowRight') {
        nextIndex = (index + 1) % SUBTABS.length;
    } else if (event.key === 'ArrowLeft') {
        nextIndex = (index - 1 + SUBTABS.length) % SUBTABS.length;
    } else if (event.key === 'Home') {
        nextIndex = 0;
    } else if (event.key === 'End') {
        nextIndex = SUBTABS.length - 1;
    } else {
        return;
    }
    event.preventDefault();
    selectedSubTab.value = SUBTABS[nextIndex];
    void nextTick(() => {
        const element = document.getElementById('wireguard-subtab-' + SUBTABS[nextIndex]);
        if (element instanceof HTMLElement) {
            element.focus();
        }
    });
}
</script>

<template>
    <div class="settings-developer-wireguard-tab">
        <div
            class="settings-tabs settings-wireguard-subtabs"
            role="tablist"
            :aria-label="i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.SUBTAB.ARIA_LABEL')"
        >
            <button
                v-for="tab in SUBTABS"
                :id="'wireguard-subtab-' + tab"
                :key="tab"
                type="button"
                role="tab"
                class="settings-tab"
                :class="{ 'is-active': selectedSubTab === tab }"
                :aria-selected="selectedSubTab === tab"
                :aria-controls="'wireguard-subpanel-' + tab"
                :tabindex="selectedSubTab === tab ? 0 : -1"
                :data-testid="'wireguard-subtab-' + tab"
                @click="selectSubTab(tab)"
                @keydown="onSubTabKeydown($event, tab)"
            >
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.WIREGUARD.SUBTAB.' + tab.toUpperCase()) }}
            </button>
        </div>
        <div
            v-if="selectedSubTab === 'server'"
            id="wireguard-subpanel-server"
            role="tabpanel"
            aria-labelledby="wireguard-subtab-server"
            tabindex="0"
        >
            <DeveloperWireGuardServerTab />
        </div>
        <div
            v-else
            id="wireguard-subpanel-provider"
            role="tabpanel"
            aria-labelledby="wireguard-subtab-provider"
            tabindex="0"
        >
            <DeveloperWireGuardProviderTab />
        </div>
    </div>
</template>

<style scoped>
.settings-developer-wireguard-tab {
    display: flex;
    flex-direction: column;
    gap: 12px;
    min-width: 0;
}

.settings-wireguard-subtabs {
    margin-bottom: 0;
}

.settings-wireguard-subtabs .settings-tab {
    min-height: 44px;
}
</style>
