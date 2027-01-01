<script setup lang="ts">
import { inject } from 'vue';
import { settingsContextKey } from '../../../context';

const props = defineProps<{
    loading?: boolean;
    error?: string | null;
    hasData?: boolean;
}>();

const emit = defineEmits<{ (e: 'retry'): void }>();
const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
</script>

<template>
    <div class="settings-statistics-panel">
        <div v-if="props.loading && !props.hasData" class="settings-statistics-state settings-statistics-loading" role="status" aria-live="polite">
            <span class="eb-spinner" aria-hidden="true"></span>
            <span>{{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.LOADING') }}</span>
        </div>
        <div v-else-if="props.error && !props.hasData" class="settings-statistics-state settings-statistics-error" role="alert">
            <p>{{ i18n.t(props.error) }}</p>
            <button type="button" class="eb-button eb-button-secondary settings-statistics-retry" @click="emit('retry')">
                {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.RETRY') }}
            </button>
        </div>
        <template v-else>
            <div v-if="props.error" class="settings-statistics-error-banner" role="alert">
                <span>{{ i18n.t(props.error) }}</span>
                <button type="button" class="eb-button eb-button-secondary settings-statistics-retry" @click="emit('retry')">
                    {{ i18n.t('ADMINCONSOLE.DEVELOPER.STATISTICS.COMMON.RETRY') }}
                </button>
            </div>
            <slot v-if="props.hasData !== false" />
            <slot v-else name="empty" />
        </template>
    </div>
</template>
