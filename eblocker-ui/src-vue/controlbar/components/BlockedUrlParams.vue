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
import type { BlockedUrlParam } from '../utils/blockedUrlFormat';

defineOptions({ name: 'BlockedUrlParams' });

defineProps<{ params: BlockedUrlParam[] }>();
</script>

<template>
    <ul class="filters-blocked-url-params">
        <li v-for="(param, index) in params" :key="index" class="filters-blocked-url-param">
            <div class="filters-blocked-url-param-line">
                <span class="filters-blocked-url-param-name">{{ param.name }}</span>
                <template v-if="param.nested">
                    <span class="filters-blocked-url-param-sep" aria-hidden="true">→</span>
                    <span
                        v-if="param.nested.origin"
                        class="filters-blocked-url-param-value filters-blocked-url-param-origin"
                        :title="param.nested.origin"
                    >{{ param.nested.origin }}</span>
                    <span
                        v-if="param.nested.path"
                        class="filters-blocked-url-param-value filters-blocked-url-param-path"
                        :title="param.nested.fullPath"
                    >{{ param.nested.path }}</span>
                    <span
                        v-if="!param.nested.origin && !param.nested.path"
                        class="filters-blocked-url-param-value"
                    >?</span>
                </template>
                <template v-else-if="param.hasValue">
                    <span class="filters-blocked-url-param-sep" aria-hidden="true">=</span>
                    <span
                        class="filters-blocked-url-param-value"
                        :class="{ 'is-masked': param.masked }"
                        :title="param.fullValue"
                    >{{ param.value }}</span>
                </template>
            </div>
            <template v-if="param.nested">
                <BlockedUrlParams v-if="param.nested.query.length" :params="param.nested.query" />
                <template v-if="param.nested.fragment">
                    <div class="filters-blocked-url-fragment">
                        <span class="filters-blocked-url-fragment-label">#</span>
                        <span
                            v-if="param.nested.fragment.text"
                            class="filters-blocked-url-fragment-text"
                            :title="param.nested.fragment.fullText"
                        >{{ param.nested.fragment.text }}</span>
                    </div>
                    <BlockedUrlParams
                        v-if="param.nested.fragment.params.length"
                        :params="param.nested.fragment.params"
                    />
                </template>
            </template>
        </li>
    </ul>
</template>
