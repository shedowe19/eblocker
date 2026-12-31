<script setup lang="ts">
import type { I18n } from '../../shared/i18n';
import HelpContent from './HelpContent.vue';
import SideOverlay from './SideOverlay.vue';

withDefaults(defineProps<{
    i18n: I18n;
    initialTopic?: string;
    contextLabel?: string;
}>(), {
    initialTopic: 'overview',
    contextLabel: ''
});

const emit = defineEmits<{ (e: 'close'): void }>();

const titleId = 'help-overlay-title';
</script>

<template>
    <SideOverlay
        :labelledby="titleId"
        panel-class="help-overlay-panel"
        fallback-focus-selector="[data-help-toolbar-button]"
        @close="emit('close')"
    >
        <HelpContent
            :i18n="i18n"
            :initial-topic="initialTopic"
            :context-label="contextLabel"
            :title-id="titleId"
            show-close
            @close="emit('close')"
        />
    </SideOverlay>
</template>
