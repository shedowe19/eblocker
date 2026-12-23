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
import { postParentMessage, type ParentWindowLike } from '../../shared/utils/post-message';
import ControlbarButton from './ControlbarButton.vue';

const ctx = inject(controlbarContextKey)!;
const t = ctx.i18n.t;

const label = computed(() => t('CONTROLBAR.MENU.PICKER.LABEL'));
const tooltip = computed(() => t('CONTROLBAR.MENU.PICKER.TOOLTIP'));

function startPicker(): void {
    if (typeof window === 'undefined') {
        return;
    }
    const win = window as unknown as ParentWindowLike;
    // Only the command type is sent. When the embedding page origin cannot be
    // determined (cross-origin parent without referrer), the helper falls back
    // to '*' for this non-sensitive message, matching the controlbar overlay close path.
    postParentMessage(win, { type: 'start-eblocker-element-picker' });
}
</script>

<template>
    <ControlbarButton
        :label="label"
        image-url="/img/icons/ic_element_picker.svg"
        :tooltip="tooltip"
        @click="startPicker"
    />
</template>
