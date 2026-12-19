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
import { computed } from 'vue';

const props = withDefaults(defineProps<{
    label: string;
    imageUrl: string;
    ariaLabel?: string;
    badgeNumber?: number | null;
    badgeBlack?: boolean;
    isDisabled?: boolean;
    tooltip?: string;
    tooltipDisabled?: boolean;
    hasPopup?: boolean;
    expanded?: boolean;
}>(), {
    ariaLabel: undefined,
    badgeNumber: undefined,
    badgeBlack: false,
    isDisabled: false,
    tooltip: undefined,
    tooltipDisabled: false,
    hasPopup: false,
    expanded: false
});

const emit = defineEmits<{ (e: 'click', event: MouseEvent): void }>();

const showBadge = computed(() => props.badgeNumber !== undefined &&
    props.badgeNumber !== null &&
    !props.isDisabled &&
    props.badgeNumber > -1);
const showTooltip = computed(() => Boolean(props.tooltip) && !props.tooltipDisabled);

function onClick(event: MouseEvent): void {
    emit('click', event);
}
</script>

<template>
    <div class="entry-directive unselectable" :class="{ 'has-tooltip': showTooltip }">
        <button
            type="button"
            class="controlbar-entry-button"
            :aria-label="ariaLabel || label"
            :aria-haspopup="hasPopup ? 'menu' : undefined"
            :aria-expanded="hasPopup ? expanded : undefined"
            @click="onClick"
        >
            <span class="controlbar-button-content">
                <span class="controlbar-icon">
                    <span
                        v-if="showBadge"
                        class="eblocker-base-badge"
                        :class="{ 'badge-black': badgeBlack }"
                    >{{ badgeNumber }}</span>
                    <span :class="{ 'controlbar-image-container': showBadge }">
                        <img :src="imageUrl" alt="" aria-hidden="true" :class="{ isDisabled }">
                    </span>
                </span>
                <span class="controlbar-label truncate" :class="{ isDisabled }">{{ label }}</span>
            </span>
        </button>
        <span v-if="showTooltip" class="controlbar-tooltip" role="tooltip">{{ tooltip }}</span>
    </div>
</template>
