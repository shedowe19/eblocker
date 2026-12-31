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
import { computed, inject, useSlots } from 'vue';
import { dashboardContextKey } from '../context';

const props = withDefaults(defineProps<{
    cardId: string;
    icon?: string;
    cardTitle: string;
    collapsedTitle?: string;
    tooltip?: string;
    status?: string;
    hideTopDivider?: boolean | string;
    hideBottomDivider?: boolean | string;
    noPadding?: boolean | string;
    betaFeature?: boolean | string;
}>(), {
    icon: '',
    collapsedTitle: undefined,
    tooltip: undefined,
    status: '',
    hideTopDivider: false,
    hideBottomDivider: false,
    noPadding: false,
    betaFeature: false
});

const ctx = inject(dashboardContextKey)!;
const slots = useSlots();
const t = ctx.i18n.t;
const hasCollapsedTitle = computed(() => props.collapsedTitle !== undefined);
const isExpanded = computed(() => ctx.cards.isExpanded(props.cardId));
const hasContent = computed(() => !!slots.content);
const hasActions = computed(() => !!slots.actions);

function toggleCollapse(): void {
    ctx.cards.isExpanded(props.cardId, !isExpanded.value);
}

function hideTop(): boolean {
    return props.hideTopDivider === true || props.hideTopDivider === 'true';
}

function hideBottom(): boolean {
    return props.hideBottomDivider === true || props.hideBottomDivider === 'true';
}

function isNoPadding(): boolean {
    return hideTop() || props.noPadding === true || props.noPadding === 'true';
}

function isBeta(): boolean {
    return props.betaFeature === true || props.betaFeature === 'true' || (typeof props.betaFeature === 'string' && props.betaFeature !== '' && props.betaFeature !== 'false');
}

const tooltipText = computed(() => props.tooltip ? t(props.tooltip) : '');
const statusIcon = computed(() => {
    if (props.status === 'ERROR') {
        return '/img/icons/ic_error.svg';
    }
    if (props.status === 'WARN') {
        return '/img/icons/ic_warning.svg';
    }
    if (props.status === 'OK') {
        return '/img/icons/ic_check_circle.svg';
    }
    return undefined;
});
</script>

<template>
    <div class="dashboard-card-template md-card">
        <div class="dashboard-card-title">
            <button
                type="button"
                class="dashboard-card-title-toggle unselectable"
                :aria-expanded="isExpanded ? 'true' : 'false'"
                :title="tooltipText || undefined"
                @click="toggleCollapse"
            >
                <img v-if="icon" class="card-icon" :src="icon" alt="" aria-hidden="true">
                <img
                    v-if="statusIcon"
                    class="card-status-icon"
                    :class="'card-status-' + status.toLowerCase()"
                    :src="statusIcon"
                    alt=""
                    aria-hidden="true"
                >
                <h2 v-if="!hasCollapsedTitle || isExpanded" class="md-title">{{ cardTitle }}</h2>
                <h2 v-else class="md-title">{{ collapsedTitle }}</h2>
            </button>
            <div class="dashboard-card-title-actions">
                <button
                    type="button"
                    class="dashboard-card-collapse-button unselectable icon-pointer"
                    :aria-label="isExpanded ? t('APP.CARD.COLLAPSE') : t('APP.CARD.EXPAND')"
                    @click="toggleCollapse"
                >
                    <img
                        :src="isExpanded ? '/img/icons/unfold_less.svg' : '/img/icons/unfold_more.svg'"
                        alt=""
                        aria-hidden="true"
                    >
                </button>
                <div class="cardHandle cardHandleCursorMove unselectable" :title="t('APP.DRAG_DROP.TOOLTIP')">
                    <img src="/img/icons/drag_handle.svg" alt="" aria-hidden="true">
                </div>
            </div>
        </div>

        <div v-show="isExpanded">
            <hr v-if="hasContent && !hideTop()">
            <div
                v-if="hasContent"
                class="dashboard-card-content"
                :class="{ 'no-padding': isNoPadding(), 'dashboard-beta-background': isBeta() }"
            >
                <slot name="content" />
            </div>
            <hr v-if="hasActions && !hideBottom()">
            <div v-if="hasActions" class="dashboard-card-actions">
                <slot name="actions" />
            </div>
        </div>
    </div>
</template>
