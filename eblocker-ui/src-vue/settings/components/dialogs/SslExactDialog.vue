<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import type { DialogEntry } from '../../dialog';
import {
    previewWarningText,
    sslExceptionErrorText,
    type SslExceptionPreview
} from '../../services/sslExceptions';
import DialogFrame from './DialogFrame.vue';
import { useDialog } from './useDialog';

const props = defineProps<{ entry: DialogEntry }>();
const { ctx, i18n, resolve, cancel } = useDialog();

const host = computed(() => String(props.entry.props.host || ''));
const deviceNames = computed<Record<string, string>>(() => {
    const result: Record<string, string> = {};
    const raw = props.entry.props.devices;
    if (Array.isArray(raw)) {
        raw.forEach((device: Record<string, unknown>) => {
            if (device && device.id !== undefined) {
                result[String(device.id)] = String(device.name || device.id);
            }
        });
    }
    return result;
});
const label = ref('');
const preview = ref<SslExceptionPreview | null>(null);
const previewLoading = ref(false);
const previewError = ref('');
const submitting = ref(false);
const submitError = ref('');
let previewSeq = 0;

const warningTexts = computed(() => {
    if (!preview.value) {
        return [];
    }
    return preview.value.warnings.map((warning) => previewWarningText(i18n, warning, deviceNames.value));
});
const hasExistingExactConflict = computed(() => {
    if (!preview.value) {
        return false;
    }
    return preview.value.conflicts.some((conflict) => conflict && conflict.type === 'EXISTING_EXACT');
});
const labelError = computed(() => (label.value.trim().length > 60
    ? i18n.t('ADMINCONSOLE.SSL_FAILS.ERROR.LABEL_TOO_LONG') : ''));
const canSubmit = computed(() => !previewLoading.value && !submitting.value && !!preview.value
    && !previewError.value && !preview.value.blocked && !hasExistingExactConflict.value
    && labelError.value === '');

async function runPreview(): Promise<void> {
    const seq = ++previewSeq;
    previewLoading.value = true;
    previewError.value = '';
    submitError.value = '';
    try {
        const result = await ctx.sslExceptions.preview({ action: 'EXACT', host: host.value });
        if (seq !== previewSeq) {
            return;
        }
        preview.value = result;
    } catch (error) {
        if (seq !== previewSeq) {
            return;
        }
        preview.value = null;
        previewError.value = sslExceptionErrorText(i18n, error, 'ADMINCONSOLE.SSL_FAILS.ERROR.PREVIEW');
    } finally {
        if (seq === previewSeq) {
            previewLoading.value = false;
        }
    }
}

onMounted(() => {
    void runPreview();
});

async function submit(): Promise<void> {
    if (!canSubmit.value || submitting.value) {
        return;
    }
    submitting.value = true;
    submitError.value = '';
    try {
        const result = await ctx.sslExceptions.createExact({
            host: host.value,
            label: label.value.trim().length > 0 ? label.value.trim() : undefined
        });
        resolve(props.entry, result);
    } catch (error) {
        submitError.value = sslExceptionErrorText(i18n, error, 'ADMINCONSOLE.SSL_FAILS.ERROR.EXACT_FAILED');
    } finally {
        submitting.value = false;
    }
}
</script>

<template>
    <DialogFrame
        :dialog-label="i18n.t('ADMINCONSOLE.SSL_FAILS.EXACT.DIALOG_ARIA')"
        dialog-class="settings-ssl-exact-dialog"
        :dismissible="!submitting"
        @dismiss="cancel(entry)"
    >
        <form class="settings-dialog-form" @submit.prevent="submit">
            <h2 class="settings-dialog-title">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXACT.TITLE', { host }) }}</h2>
            <div class="settings-dialog-content">
                <p class="ssl-exact-copy">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXACT.COPY_EXACT') }}</p>
                <label class="settings-field">
                    <span class="settings-field-label">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXACT.LABEL_OPTIONAL') }}</span>
                    <input
                        v-model="label"
                        class="settings-input ssl-exact-label"
                        type="text"
                        maxlength="60"
                        :disabled="submitting"
                        :placeholder="i18n.t('ADMINCONSOLE.SSL_FAILS.EXACT.LABEL_PLACEHOLDER')"
                    >
                </label>
                <p v-if="labelError" class="settings-field-error" role="alert">{{ labelError }}</p>

                <div v-if="previewLoading" class="ssl-test-preview-state" role="status">
                    <span class="eb-spinner eb-spinner-small" aria-hidden="true"></span>
                    {{ i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.PREVIEW_LOADING') }}
                </div>
                <div v-else-if="previewError" class="ssl-test-preview-state ssl-test-preview-error" role="alert">
                    <p class="settings-field-error">{{ previewError }}</p>
                    <button type="button" class="eb-button eb-button-flat ssl-exact-preview-retry" :disabled="previewLoading" @click="runPreview">
                        {{ i18n.t('ADMINCONSOLE.SSL_FAILS.ACTION.RETRY') }}
                    </button>
                </div>
                <div v-else-if="preview" class="ssl-test-preview-panel" data-ssl-exact-preview>
                    <h3 class="ssl-test-subheading">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.EFFECT_HEADING') }}</h3>
                    <p class="ssl-test-effect">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXACT.EFFECT_SUMMARY', { host }) }}</p>
                    <p class="settings-muted ssl-test-effect-extra">{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.EFFECT_STAYS') }}</p>
                    <details v-if="preview.effect" class="ssl-test-server-details">
                        <summary>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.SERVER_DETAILS') }}</summary>
                        <p class="settings-muted ssl-test-server-effect">{{ preview.effect }}</p>
                    </details>
                    <p v-if="preview.blocked" class="settings-field-error ssl-exact-blocked" role="alert">
                        {{ i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.BLOCKED') }}
                    </p>
                    <div v-if="warningTexts.length > 0" class="settings-warning-banner ssl-test-warnings" role="status">
                        <div>
                            <strong>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.TEST.WARNINGS_HEADING') }}</strong>
                            <ul class="ssl-test-warning-list">
                                <li v-for="(warning, index) in warningTexts" :key="index">{{ warning }}</li>
                            </ul>
                        </div>
                    </div>
                    <p v-if="hasExistingExactConflict" class="settings-warning-text ssl-exact-conflict" role="alert">
                        {{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXACT.EXISTING_CONFLICT') }}
                    </p>
                    <div v-if="preview.affectedDevices.length > 0" class="ssl-exact-devices">
                        <strong>{{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXACT.AFFECTED_DEVICES') }}</strong>
                        <span>{{ preview.affectedDevices.map((device) => device.name || device.id).join(', ') }}</span>
                    </div>
                </div>
                <p v-if="submitError" class="settings-field-error ssl-exact-submit-error" role="alert">{{ submitError }}</p>
            </div>
            <div class="settings-dialog-actions">
                <button type="button" class="eb-button eb-button-secondary" :disabled="submitting" @click="cancel(entry)">
                    {{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXACT.ACTION.CANCEL') }}
                </button>
                <button type="submit" class="eb-button eb-button-primary ssl-exact-confirm" :disabled="!canSubmit">
                    {{ i18n.t('ADMINCONSOLE.SSL_FAILS.EXACT.ACTION.CONFIRM') }}
                </button>
            </div>
        </form>
    </DialogFrame>
</template>
