<script setup lang="ts">
import { onBeforeUnmount, watch } from 'vue';

export interface UndoToastData {
    id: number;
    message: string;
    actionLabel?: string;
}

const props = withDefaults(defineProps<{
    toast: UndoToastData | null;
    duration?: number;
}>(), {
    duration: 8000
});

const emit = defineEmits<{
    (e: 'action'): void;
    (e: 'dismiss'): void;
}>();

let timer: ReturnType<typeof setTimeout> | undefined;

function clearTimer(): void {
    if (timer !== undefined) {
        clearTimeout(timer);
        timer = undefined;
    }
}

watch(() => props.toast ? props.toast.id : null, (id) => {
    clearTimer();
    if (id !== null) {
        timer = setTimeout(() => {
            timer = undefined;
            emit('dismiss');
        }, props.duration);
    }
}, { immediate: true });

onBeforeUnmount(clearTimer);
</script>

<template>
    <div v-if="toast" class="settings-undo-toast" role="status" aria-live="polite" data-undo-toast>
        <span class="settings-undo-toast-message">{{ toast.message }}</span>
        <button
            v-if="toast.actionLabel"
            type="button"
            class="eb-button eb-button-flat settings-undo-toast-action"
            @click="emit('action')"
        >
            {{ toast.actionLabel }}
        </button>
    </div>
</template>
