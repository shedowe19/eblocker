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
import { inject, type Component } from 'vue';
import { settingsContextKey } from '../context';
import type { StateDef } from '../states';
import FallbackView from './pages/FallbackView.vue';

const props = defineProps<{ chain: StateDef[] }>();
const ctx = inject(settingsContextKey)!;

function componentFor(state: StateDef): Component {
    const key = state.component || '';
    return ctx.pageComponents[key] || FallbackView;
}
</script>

<template>
    <component v-if="props.chain.length > 0" :is="componentFor(props.chain[0])" :key="props.chain[0].name" :state="props.chain[0]">
        <ViewChain v-if="props.chain.length > 1" :chain="props.chain.slice(1)" />
    </component>
</template>
