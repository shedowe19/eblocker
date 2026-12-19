<!--
  Copyright 2026 eBlocker Open Source GmbH

  Licensed under the EUPL, Version 1.2 or - as soon they will be
  approved by the European Commission - subsequent versions of the EUPL
  (the "License"); You may not use this work except in compliance with
  the License. You may obtain a copy of the License at:

    https://joinup.ec.europa.eu/page/eupl-text-11-12

  Unless required by applicable law or agreed to in writing, software
  distributed under the License is distributed on an "AS IS" basis,
  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
  implied. See the License for the specific language governing
  permissions and limitations under the License.
-->
<script setup lang="ts">
import { inject, nextTick, onBeforeUnmount, ref, useId, watch } from 'vue';
import { adviceContextKey } from '../context';

const props = withDefaults(defineProps<{
    open: boolean;
    titleKey: string;
    textKey: string;
    okKey: string;
    cancelKey: string;
    inProgress?: boolean;
}>(), {
    inProgress: false
});

const emit = defineEmits<{
    (e: 'ok'): void;
    (e: 'cancel'): void;
}>();

const ctx = inject(adviceContextKey)!;
const t = ctx.i18n.t;
const titleId = useId();
const textId = useId();
const cancelButton = ref<HTMLButtonElement | null>(null);

function onCancel(): void {
    emit('cancel');
}

function onKeydown(event: KeyboardEvent): void {
    if (event.key === 'Escape' && props.open) {
        onCancel();
    }
}

watch(() => props.open, (open) => {
    if (open) {
        window.addEventListener('keydown', onKeydown);
        void nextTick(() => {
            if (cancelButton.value) {
                cancelButton.value.focus();
            }
        });
    } else {
        window.removeEventListener('keydown', onKeydown);
    }
});

onBeforeUnmount(() => {
    window.removeEventListener('keydown', onKeydown);
});
</script>

<template>
    <div v-if="open" class="advice-modal-backdrop">
        <div
            class="advice-modal"
            role="dialog"
            aria-modal="true"
            :aria-labelledby="titleId"
            :aria-describedby="textId"
        >
            <h2 :id="titleId">{{ t(titleKey) }}</h2>
            <p :id="textId">{{ t(textKey) }}</p>
            <div class="advice-modal-actions">
                <button
                    ref="cancelButton"
                    type="button"
                    class="eb-button eb-button-secondary"
                    @click="onCancel"
                >
                    {{ t(cancelKey) }}
                </button>
                <button
                    type="button"
                    class="eb-button eb-button-primary"
                    :disabled="inProgress"
                    @click="emit('ok')"
                >
                    {{ t(okKey) }}
                </button>
            </div>
        </div>
    </div>
</template>
