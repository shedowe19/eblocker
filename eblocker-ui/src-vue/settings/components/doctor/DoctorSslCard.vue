<script setup lang="ts">
import { computed, inject, onBeforeUnmount, onMounted, ref } from 'vue';
import { settingsContextKey } from '../../context';
import {
    DiagnosticToolsService,
    diagnosticErrorKey,
    diagnosticToolDescriptionKey,
    diagnosticToolNameKey,
    type DiagnosticToolDescriptor
} from '../../services/diagnosticTools';

const props = defineProps<{
    descriptor: DiagnosticToolDescriptor;
    highlighted?: boolean;
}>();

const emit = defineEmits<{
    (e: 'inactive'): void;
}>();

const ctx = inject(settingsContextKey)!;
const i18n = ctx.i18n;
const service = computed<DiagnosticToolsService>(() => {
    const injected = (ctx as unknown as { diagnosticTools?: DiagnosticToolsService }).diagnosticTools;
    return injected || new DiagnosticToolsService(ctx.api, ctx.logger);
});

const enabled = ref<boolean | null>(null);
const loading = ref(true);
const saving = ref(false);
const error = ref('');
const notice = ref('');
let disposed = false;
let requestSeq = 0;

const toolName = computed(() => {
    const key = diagnosticToolNameKey(props.descriptor);
    return i18n.has(key) ? i18n.t(key) : props.descriptor.id;
});
const description = computed(() => {
    const key = diagnosticToolDescriptionKey(props.descriptor);
    return i18n.has(key) ? i18n.t(key) : '';
});

async function load(): Promise<void> {
    const seq = ++requestSeq;
    loading.value = true;
    error.value = '';
    try {
        const response = await service.value.getSslErrorRecordingEnabled();
        if (disposed || seq !== requestSeq) {
            return;
        }
        enabled.value = response.data ? response.data.enabled === true : false;
    } catch (err) {
        if (disposed || seq !== requestSeq) {
            return;
        }
        error.value = 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.SSL_LOAD_ERROR';
        if (err instanceof Error && (err as { status?: number }).status === 403) {
            emit('inactive');
        }
    } finally {
        if (!disposed && seq === requestSeq) {
            loading.value = false;
        }
    }
}

async function toggle(): Promise<void> {
    if (saving.value || enabled.value === null) {
        return;
    }
    const target = !enabled.value;
    saving.value = true;
    error.value = '';
    notice.value = '';
    const seq = ++requestSeq;
    try {
        const response = await service.value.setSslErrorRecordingEnabled(target);
        if (disposed || seq !== requestSeq) {
            return;
        }
        enabled.value = response.data && typeof response.data.enabled === 'boolean'
            ? response.data.enabled === true
            : target;
        notice.value = i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.SSL_TOGGLE_SAVED', {
            state: i18n.t(enabled.value
                ? 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.SSL_STATE_SAVED_ON'
                : 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.SSL_STATE_SAVED_OFF')
        });
        const sslService = (ctx as unknown as { ssl?: { getSslSettings?: () => Record<string, unknown>; state?: { recordingEnabled?: boolean } } }).ssl;
        if (sslService) {
            if (sslService.state && 'recordingEnabled' in sslService.state) {
                sslService.state.recordingEnabled = enabled.value;
            }
        }
    } catch (err) {
        if (disposed || seq !== requestSeq) {
            return;
        }
        error.value = 'ADMINCONSOLE.DIAGNOSTICS.TOOLS.SSL_TOGGLE_ERROR';
        if (err && typeof err === 'object' && (err as { status?: number }).status === 403) {
            emit('inactive');
        }
        ctx.logger.warn('Unable to toggle SSL error recording', diagnosticErrorKey(err));
    } finally {
        if (!disposed && seq === requestSeq) {
            saving.value = false;
        }
    }
}

function openSslPage(): void {
    if (ctx.router && typeof ctx.router.goToState === 'function') {
        ctx.router.goToState('sslfails');
    }
}

onMounted(() => {
    void load();
});

onBeforeUnmount(() => {
    disposed = true;
});
</script>

<template>
    <article
        class="config-frame doctor-tool-card doctor-ssl-card"
        :class="{ 'is-highlighted': props.highlighted === true }"
        data-tool-card="SSL_ERROR_RECORDING"
        :data-tool-availability="props.descriptor.availability || 'available'"
    >
        <header class="doctor-tool-card-header">
            <div>
                <h4 id="doctor-tool-title-SSL_ERROR_RECORDING">{{ toolName }}</h4>
                <p v-if="description" class="settings-info-text">{{ description }}</p>
            </div>
            <div class="doctor-tool-badges">
                <span class="doctor-badge doctor-badge-available">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.AVAILABLE') }}</span>
                <span class="doctor-badge doctor-badge-warning">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.RUNS_UNTIL_DISABLED') }}</span>
            </div>
        </header>

        <p class="settings-info-text" data-ssl-readonly-note>{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.SSL_READONLY_NOTE') }}</p>

        <div class="doctor-ssl-state">
            <span class="settings-label">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.SSL_STATE_LABEL') }}:</span>
            <span v-if="loading" class="settings-info-text" role="status">{{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.LOADING') }}</span>
            <strong v-else-if="enabled !== null" data-ssl-state :data-ssl-enabled="enabled ? 'true' : 'false'">
                {{ enabled
                    ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.SSL_STATE_ON')
                    : i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.SSL_STATE_OFF') }}
            </strong>
        </div>

        <p v-if="error" class="settings-field-error" role="alert" data-ssl-error>{{ i18n.t(error) }}</p>
        <p v-if="notice" class="settings-success-text" role="status" data-ssl-notice>{{ notice }}</p>

        <div class="settings-inline-actions doctor-tool-actions">
            <button
                v-if="enabled !== null"
                type="button"
                class="eb-button eb-button-primary"
                :disabled="saving || loading"
                data-ssl-toggle
                @click="toggle"
            >
                {{ enabled
                    ? i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.SSL_TOGGLE_OFF')
                    : i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.SSL_TOGGLE_ON') }}
            </button>
            <button type="button" class="eb-button eb-button-secondary" :disabled="loading || saving" data-ssl-refresh @click="load">
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.TOOLS.SSL_CHECK_STATE') }}
            </button>
            <button type="button" class="eb-button eb-button-secondary" data-ssl-open-page @click="openSslPage">
                {{ i18n.t('ADMINCONSOLE.DIAGNOSTICS.RUNS.RESULT_MANAGE_SSL') }}
            </button>
        </div>
    </article>
</template>
