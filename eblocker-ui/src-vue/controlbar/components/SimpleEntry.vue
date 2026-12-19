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
import { controlbarContextKey } from '../context';
import ControlbarButton from './ControlbarButton.vue';

const props = defineProps<{
    id: 'dashboard' | 'settings' | 'help' | 'activation' | 'renew';
}>();

const ctx = inject(controlbarContextKey)!;
const t = ctx.i18n.t;

interface SimpleConfig {
    labelKey: string;
    imageUrl: string;
    tooltipKey?: string;
}

const configs: Record<string, SimpleConfig> = {
    dashboard: {
        labelKey: 'CONTROLBAR.MENU.DASHBOARD.LABEL',
        imageUrl: '/img/icons/ic_dashboard.svg',
        tooltipKey: 'CONTROLBAR.MENU.DASHBOARD.TOOLTIP'
    },
    settings: {
        labelKey: 'CONTROLBAR.MENU.SETTINGS.LABEL',
        imageUrl: '/img/icons/ic_settings.svg',
        tooltipKey: 'CONTROLBAR.MENU.SETTINGS.TOOLTIP'
    },
    help: {
        labelKey: 'CONTROLBAR.MENU.HELP.LABEL',
        imageUrl: '/img/icons/ic_help_outline.svg',
        tooltipKey: 'CONTROLBAR.MENU.HELP.TOOLTIP'
    },
    activation: {
        labelKey: 'CONTROLBAR.MENU.ACTIVATION.LABEL_REGISTER',
        imageUrl: '/img/icons/ic_new_releases_black.svg'
    },
    renew: {
        labelKey: 'CONTROLBAR.MENU.ACTIVATION.LABEL_RENEW',
        imageUrl: '/img/icons/ic_shopping_cart_black.svg'
    }
};

const config = computed(() => configs[props.id]);
const label = computed(() => t(config.value.labelKey));
const tooltip = computed(() => config.value.tooltipKey ? t(config.value.tooltipKey) : undefined);

function handleClick(): void {
    switch (props.id) {
        case 'dashboard':
            ctx.console.goToDashboard(false);
            break;
        case 'settings':
        case 'activation':
        case 'renew':
            ctx.console.goToConsole(false);
            break;
        case 'help':
            window.open(t('SHARED.HELP.URL'), '_blank');
            break;
    }
}
</script>

<template>
    <ControlbarButton
        :label="label"
        :image-url="config.imageUrl"
        :tooltip="tooltip"
        @click="handleClick"
    />
</template>
