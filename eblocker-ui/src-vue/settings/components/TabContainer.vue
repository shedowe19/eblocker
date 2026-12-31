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
import { computed, inject } from 'vue';
import { settingsContextKey } from '../context';
import type { LicenseKey, StateDef } from '../states';

const props = defineProps<{ state?: StateDef }>();
const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;

const stateName = computed(() => props.state ? props.state.name : ctx.router.current.value.name);

function childrenConfig(name: string): { parent: string; license?: LicenseKey } {
    switch (name) {
        case 'home':
            return { parent: 'home' };
        case 'system':
            return { parent: 'system' };
        case 'parentalcontrolstate':
            return { parent: 'parentalcontrolstate' };
        case 'devicesstate':
            return { parent: 'devicesstate' };
        case 'sslstate':
            return { parent: 'sslstate' };
        case 'anonymizationstate':
            return { parent: 'anonymizationstate' };
        case 'dnsstate':
            return { parent: 'dnsstate' };
        case 'filterstate':
            return { parent: 'filterstate', license: 'PRO' };
        case 'network':
            return { parent: 'network' };
        default:
            return { parent: name };
    }
}

const tabs = computed<StateDef[]>(() => {
    const config = childrenConfig(stateName.value);
    return ctx.router.getSubStates(config.parent, config.license).filter((state) => !ctx.router.isStateHidden(state));
});

const activeTabName = computed(() => {
    const current = ctx.router.current.value.name;
    if (stateName.value === 'network' && current === 'networksettingsip6') {
        return 'networksettings';
    }
    return tabs.value.some((tab) => tab.name === current) ? current : '';
});

function tabDisabled(tab: StateDef): boolean {
    return ctx.router.isStateDisabled(tab);
}

function tabLabel(tab: StateDef): string {
    const key = ctx.router.getStateTranslationKey(tab);
    return key ? i18n.t(key) : tab.name;
}

function showWarning(tab: StateDef): boolean {
    return tab.showWarningWhenSuggestions === true && ctx.router.dynamic.sslSuggestions === true &&
        !ctx.router.isStateDisabled(tab);
}

function selectTab(tab: StateDef): void {
    if (tabDisabled(tab)) {
        return;
    }
    ctx.router.goToState(tab.name);
}
</script>

<template>
    <div class="settings-tab-container">
        <div class="settings-tabs" role="tablist">
            <button
                v-for="tab in tabs"
                :key="tab.name"
                type="button"
                role="tab"
                class="settings-tab"
                :class="{ 'is-active': activeTabName === tab.name, 'is-disabled': tabDisabled(tab) }"
                :aria-selected="activeTabName === tab.name"
                :disabled="tabDisabled(tab)"
                @click="selectTab(tab)"
            >
                <span>{{ tabLabel(tab) }}</span>
                <span v-if="showWarning(tab)" class="settings-tab-warning" aria-hidden="true">!</span>
            </button>
        </div>
        <div class="settings-tab-body">
            <slot />
        </div>
    </div>
</template>
