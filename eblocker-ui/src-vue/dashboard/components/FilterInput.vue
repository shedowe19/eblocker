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
import { ref, watch } from 'vue';

const props = withDefaults(defineProps<{
    modelValue: string;
    placeholder?: string;
    iconPath?: string;
    ariaLabel?: string;
    clearAriaLabel?: string;
    clearOnEnter?: boolean;
}>(), {
    placeholder: '',
    iconPath: '/img/icons/ic_search_black.svg',
    ariaLabel: 'Search',
    clearAriaLabel: 'Clear',
    clearOnEnter: false
});

const emit = defineEmits<{
    (e: 'update:modelValue', value: string): void;
    (e: 'enter', value: string): void;
}>();

const term = ref(props.modelValue);

watch(() => props.modelValue, (value) => {
    term.value = value;
});

function onInput(event: Event): void {
    term.value = (event.target as HTMLInputElement).value;
    emit('update:modelValue', term.value);
}

function clear(): void {
    term.value = '';
    emit('update:modelValue', '');
}

function onKeyup(event: KeyboardEvent): void {
    if (event.key === 'Enter') {
        const value = (event.target as HTMLInputElement).value;
        if (props.clearOnEnter) {
            term.value = '';
            emit('update:modelValue', '');
            emit('enter', value);
        } else {
            emit('enter', value);
        }
    }
}
</script>

<template>
    <div class="eb-filter-component dashboard-filter-input">
        <img class="filter-icon" :src="iconPath" alt="" aria-hidden="true">
        <input
            :value="term"
            type="search"
            :placeholder="placeholder"
            :aria-label="ariaLabel"
            @input="onInput"
            @keyup="onKeyup"
        >
        <button type="button" class="filter-clear icon-pointer" :aria-label="clearAriaLabel" @click="clear">
            <img src="/img/icons/ic_close_black_24px.svg" alt="" aria-hidden="true">
        </button>
    </div>
</template>
